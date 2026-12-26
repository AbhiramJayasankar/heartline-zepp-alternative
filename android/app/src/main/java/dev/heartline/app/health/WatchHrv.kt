package dev.heartline.app.health

import dev.heartline.app.rows
import dev.heartline.analytics.HrvCalibration
import dev.heartline.analytics.HrvReading
import dev.heartline.analytics.calibrateHrv
import dev.heartline.analytics.nightHrvOf
import dev.heartline.analytics.onSleepScale
import dev.heartline.analytics.rmssdFromStress
import dev.heartline.data.HeartlineDatabase
import dev.heartline.data.model.HealthPoint
import dev.heartline.protocol.LogKind
import dev.heartline.service.hrv.OvernightHrv
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * HRV from both places: Heartline's own recordings, and the watch's, which it takes about every five minutes and keeps
 * only as a stress score ([rmssdFromStress]), or, in the hours its diary covers, writes down as it is.
 */
class HrvSources(val own: List<HrvReading>, val watch: List<HrvReading>, val calibration: HrvCalibration)

private const val DAY = 86_400L
/** The wearer's level between the two sources is learnt from this long before. */
private const val LEARN_S = 45 * DAY

/** Everything between [from] and [to] (epoch seconds), with the calibration learnt from the weeks up to [to]. */
suspend fun hrvSources(db: HeartlineDatabase, from: Long, to: Long): HrvSources {
    val learnFrom = minOf(from, to - LEARN_S)
    val asleep = sleepMinutes(db, learnFrom.toDouble(), to.toDouble()).asleep
    val own = listOf(OvernightHrv.SAMPLE, OvernightHrv.DAY_SAMPLE).flatMap { db.health.values(it, learnFrom.toDouble(), to.toDouble()) }
        .filter { it.second > 0 }.map { (ts, ms) -> HrvReading(ts, ms, own = true, asleep = ts / 60 in asleep) }.sortedBy { it.ts }
    val usual = own.filter { it.asleep }.map { it.ms }.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }
    val live = liveSleep(db, learnFrom, to)
    val stress = db.health.values("stress", learnFrom.toDouble(), to.toDouble()).mapNotNull { (ts, v) ->
        if (v <= 0) return@mapNotNull null
        val labelled = ts / 60 in asleep
        rmssdFromStress(v, onSleepScale(v, labelled, live(ts), usual))?.let { HrvReading(ts, it, own = false, asleep = labelled) }
    }
    // The diary has the number itself, unrounded and with no scale to guess: it stands in for the scores it became.
    val exact = db.watchLog.rows(LogKind.HRV, learnFrom.toDouble(), to.toDouble())
        .mapNotNull { r -> r.value?.let { HrvReading(r.ts.toLong(), it, own = false, asleep = r.ts.toLong() / 60 in asleep) } }
    val written = exact.map { it.ts / 600 }.toHashSet()
    val watch = (stress.filter { it.ts / 600 !in written } + exact).sortedBy { it.ts }
    return HrvSources(own.filter { it.ts >= from }, watch.filter { it.ts >= from }, calibrateHrv(own, watch))
}

/** Whether the watch had announced sleep at a time; null when its announcements around then weren't kept. */
private suspend fun liveSleep(db: HeartlineDatabase, from: Long, to: Long): (Long) -> Boolean? {
    val marks = db.watchLog.rows(setOf(LogKind.SLEEP_IN, LogKind.SLEEP_OUT), (from - 2 * DAY).toDouble(), (to + DAY).toDouble())
    return { ts ->
        var lo = 0; var hi = marks.size
        while (lo < hi) { val m = (lo + hi) / 2; if (marks[m].ts <= ts) lo = m + 1 else hi = m }
        val before = marks.getOrNull(lo - 1); val after = marks.getOrNull(lo)
        when {
            // An announcement can be missed while the phone is away: asleep is only sure with both its ends, in one night.
            before?.kind == LogKind.SLEEP_IN -> if (after?.kind == LogKind.SLEEP_OUT && after.ts - before.ts < 16 * 3600 || after == null && ts - before.ts < 16 * 3600) true else null
            before == null || after?.kind == LogKind.SLEEP_OUT || ts - before.ts > 36 * 3600 -> null
            else -> false
        }
    }
}

/**
 * Works out a night's HRV from every reading in it and keeps it as that night's row, in place of the one before. The
 * night runs from 20:00 to 14:00; Heartline's readings are the ones it took as overnight samples, the watch's those made asleep.
 *
 * Until 23 December 2026 this deleted two days of rows before writing one, so each night erased the one before it: 11 of
 * 42 nights were left, and readiness compared new nights with those.
 */
suspend fun storeNightHrv(db: HeartlineDatabase, night: LocalDate, zone: ZoneId, sources: HrvSources? = null) {
    val day = night.atStartOfDay(zone).toEpochSecond()
    val from = day - 4 * 3600; val to = day + 14 * 3600
    val s = sources ?: hrvSources(db, from, to)
    val values = db.health.values(OvernightHrv.SAMPLE, (day - DAY).toDouble(), (day + DAY).toDouble()).toMap()
    val mine = db.health.extras(OvernightHrv.SAMPLE, (day - DAY).toDouble(), (day + DAY).toDouble()) { ts, extra -> ts.takeIf { "\"night\":\"$night\"" in extra } }
        .mapNotNull { ts -> values[ts]?.let { HrvReading(ts!!, it, own = true, asleep = true) } }
    val watch = s.watch.filter { it.asleep && it.ts in from until to }
    val ms = nightHrvOf(mine, watch, s.calibration)
    db.health.series(OvernightHrv.NIGHT, (day - DAY).toDouble(), (day + 2 * DAY).toDouble()).filter { nightOf(it) == night }
        .forEach { db.health.deleteTypeRange(OvernightHrv.NIGHT, it.ts, it.ts + 1) }
    if (ms == null) return
    // Stamped inside the morning it belongs to, which is how the daily figures find it.
    val at = (mine + watch).maxOf { it.ts }.coerceIn(day, day + DAY - 1)
    db.health.upsert(listOf(HealthPoint(OvernightHrv.NIGHT, at, Math.round(ms * 100) / 100.0,
        JSONObject().put("night", night.toString()).put("samples", mine.size).put("watch", watch.size).toString())))
}
private fun nightOf(p: HealthPoint): LocalDate? = runCatching { LocalDate.parse(JSONObject(p.extra ?: "{}").optString("night")) }.getOrNull()

/** Every night there is anything for, worked out again; returns how many have an HRV now. */
suspend fun rebuildNights(db: HeartlineDatabase, zone: ZoneId, since: LocalDate): Int {
    val today = LocalDate.now(zone)
    // Read once for all of them.
    val sources = hrvSources(db, since.minusDays(1).atStartOfDay(zone).toEpochSecond(), today.plusDays(1).atStartOfDay(zone).toEpochSecond())
    var d = since
    while (d <= today) { storeNightHrv(db, d, zone, sources); d = d.plusDays(1) }
    return db.health.series(OvernightHrv.NIGHT, since.atStartOfDay(zone).toEpochSecond().toDouble()).size
}

internal fun dayOfTs(ts: Double, zone: ZoneId): LocalDate = Instant.ofEpochSecond(ts.toLong()).atZone(zone).toLocalDate()
