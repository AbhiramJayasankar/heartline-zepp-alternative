package dev.heartline.app.health

import dev.heartline.app.ActivityDayUi
import dev.heartline.app.BandTimeUi
import dev.heartline.app.BreathingDipUi
import dev.heartline.app.HealthDayUi
import dev.heartline.app.HourStatUi
import dev.heartline.app.HrPoint
import dev.heartline.app.MinuteState
import dev.heartline.app.SeriesPoint
import dev.heartline.app.ZoneTimeUi
import dev.heartline.app.capture.zoneName
import dev.heartline.app.kept
import dev.heartline.analytics.rmssdFromStress
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import org.json.JSONObject

/** One stored health reading (type, epoch seconds, value, extra JSON) as the day builder needs it. */
internal data class DayHealthValue(val type: String, val ts: Long, val value: Double, val extra: String?)

private val STRESS_BANDS = listOf(Triple("Relaxed", 1, 39), Triple("Normal", 40, 59), Triple("Medium", 60, 79), Triple("High", 80, 100))
private val SPO2_BANDS = listOf(Triple("Normal", 95, 100), Triple("Slightly low", 90, 94), Triple("Low", 70, 89))
private const val MAX_HR_POINTS = 6000

/**
 * Builds the day detail from what the database holds. Live HR readings replace the per-minute history inside the
 * minutes they cover; values are bucketed for display only when there are more than [MAX_HR_POINTS], keeping each
 * bucket's min and max so spikes survive.
 */
internal fun buildHealthDay(
    date: LocalDate, dayStart: Long, day: ActivityDayUi, live: List<HrPoint>, health: List<DayHealthValue>,
    maxHr: Int, restingHr: Int?, caloriesKcal: Int?, strideM: Double, distanceToday: Int?,
): HealthDayUi {
    val dayEnd = dayStart + 86_400
    val liveDay = live.filter { it.ts in dayStart until dayEnd }.sortedBy { it.ts }
    val liveMinutes = liveDay.map { it.ts / 60 }.toHashSet()
    val merged = (day.minutes.filter { it.hr != null && it.ts / 60 !in liveMinutes }.map { SeriesPoint(it.ts.toDouble(), it.hr!!.toDouble()) } +
        liveDay.distinctBy { it.ts }.map { SeriesPoint(it.ts.toDouble(), it.bpm.toDouble()) }).sortedBy { it.t }
    val hr = thin(merged, MAX_HR_POINTS)
    // Zones and hourly stats weight each value by the time it stands for (a minute row = 60 s, a live reading = until the next one, max 60 s).
    val weighted = merged.mapIndexed { i, p ->
        val next = merged.getOrNull(i + 1)?.t ?: (p.t + 60)
        p to (next - p.t).coerceIn(1.0, 60.0)
    }
    val zones = (1..5).map { z ->
        val lo = ceil(maxHr * (z + 4) / 10.0).toInt(); val hi = if (z == 5) null else ceil(maxHr * (z + 5) / 10.0).toInt()
        ZoneTimeUi(z, zoneName(z), lo, hi, weighted.filter { (p, _) -> p.v >= lo && (hi == null || p.v < hi) }.sumOf { it.second }.roundToInt())
    }
    val inWorkout = { t: Double -> day.workouts.any { t >= it.start && t < it.start + it.durationS } }
    val zone4 = zones[3].lowBpm
    val highMinutes = (weighted.filter { (p, _) -> p.v >= zone4 && !inWorkout(p.t) }.sumOf { it.second } / 60).roundToInt()

    fun series(type: String) = health.filter { it.type == type && it.ts in dayStart until dayEnd }.sortedBy { it.ts }
    val stressRows = series("stress").filter { it.value in 1.0..100.0 }
    val stress = stressRows.map { SeriesPoint(it.ts.toDouble(), it.value) }
    val spo2Rows = (series("spo2_sleep") + series("spo2")).filter { it.value in 70.0..100.0 }.sortedBy { it.ts }
    val spo2 = spo2Rows.map { SeriesPoint(it.ts.toDouble(), it.value) }
    val tempRows = series("temperature").filter { it.value in 15.0..45.0 }
    val skin = skinTemperatures(tempRows.map { TempReading(it.ts, it.value, sensor2(it.extra)) },
        day.minutes.filter { it.hr != null && it.hr in 30..220 }.map { it.ts / 60 }.toHashSet())
    val skinTs = skin.map { it.ts }.toHashSet()
    val temperature = skin.map { SeriesPoint(it.ts.toDouble(), it.value) }
    val setAside = tempRows.filter { it.ts !in skinTs }.map { SeriesPoint(it.ts.toDouble(), it.value) }
    val temperature2 = tempRows.mapNotNull { r -> sensor2(r.extra)?.takeIf { it in 5.0..45.0 }?.let { SeriesPoint(r.ts.toDouble(), it) } }
    val tempWorn = skin.map { it.value }
    val steps = day.minutes.filter { it.steps > 0 }.map { SeriesPoint(it.ts.toDouble(), it.steps.toDouble()) }
    val pai = series("pai").lastOrNull()
    val asleep = day.minutes.filter { it.state in SLEEP_STATES }.map { it.ts / 60 }.toHashSet()
    val watchHrv = stressRows.mapNotNull { r ->
        rmssdFromStress(r.value, r.ts / 60 in asleep)?.let { SeriesPoint(r.ts.toDouble(), it) }
    }

    return HealthDayUi(
        date, dayStart, hr, liveDay.size, restingHr,
        merged.minOfOrNull { it.v }?.roundToInt(), merged.takeIf { it.isNotEmpty() }?.map { it.v }?.average()?.roundToInt(), merged.maxOfOrNull { it.v }?.roundToInt(),
        zones, hourStats(merged, dayStart), highMinutes,
        stress, stress.takeIf { it.isNotEmpty() }?.map { it.v }?.average()?.roundToInt(), stress.maxOfOrNull { it.v }?.roundToInt(),
        bands(stress, STRESS_BANDS), hourStats(stress, dayStart),
        spo2, spo2.takeIf { it.isNotEmpty() }?.map { it.v }?.average(), spo2.minOfOrNull { it.v }, bands(spo2, SPO2_BANDS),
        temperature, temperature2, tempWorn.takeIf { it.isNotEmpty() }?.average(), tempWorn.minOrNull(), tempWorn.maxOrNull(),
        steps, day.steps, hourStats(steps, dayStart, sum = true), distanceToday ?: (day.steps * strideM).roundToInt().takeIf { day.steps > 0 }, caloriesKcal,
        day.activeMinutes, day.wornMinutes,
        pai?.value, pai?.extra?.let { extraNumber(it, "total") },
        day.minutes, day.sleep, day.workouts,
        temperatureSetAside = setAside, watchHrv = watchHrv,
        breathingDips = series("breathing_dip").mapNotNull(::breathingDip),
        bodyTemperature = series("body_temperature").map { SeriesPoint(it.ts.toDouble(), it.value) },
    )
}

private val SLEEP_STATES = setOf(MinuteState.SLEEP_LIGHT, MinuteState.SLEEP_DEEP, MinuteState.SLEEP_REM)

private fun breathingDip(v: DayHealthValue): BreathingDipUi? = runCatching {
    val o = JSONObject(v.extra ?: return null)
    fun trace(key: String) = o.optString(key).split(',').map { it.toIntOrNull()?.takeIf { x -> x > 0 } }
    BreathingDipUi(v.ts, v.value.roundToInt(), o.optString("lowest").toIntOrNull()?.takeIf { it > 0 }, trace("spo2"), trace("pulse"))
}.getOrNull()

/** Minutes in each band; each reading stands for the gap to the next one (at most 10 minutes). */
private fun bands(points: List<SeriesPoint>, defs: List<Triple<String, Int, Int>>): List<BandTimeUi> {
    val minutes = points.mapIndexed { i, p -> p to (((points.getOrNull(i + 1)?.t ?: (p.t + 60)) - p.t) / 60).coerceIn(1.0, 10.0) }
    return defs.map { (name, lo, hi) -> BandTimeUi(name, lo, hi, minutes.filter { (p, _) -> p.v >= lo && p.v < hi + 1 }.sumOf { it.second }.roundToInt()) }
}

private fun hourStats(points: List<SeriesPoint>, dayStart: Long, sum: Boolean = false): List<HourStatUi> {
    val byHour = points.groupBy { ((it.t - dayStart) / 3600).toInt() }
    return (0 until 24).map { h ->
        val v = byHour[h]?.map { it.v }
        if (v.isNullOrEmpty()) HourStatUi(h, null, null, null, if (sum) 0.0 else null)
        else HourStatUi(h, v.min(), v.average(), v.max(), if (sum) v.sum() else null)
    }
}

/** Keeps every point when few; otherwise each bucket's min and max (in time order) so spikes stay visible. */
internal fun thin(points: List<SeriesPoint>, limit: Int): List<SeriesPoint> {
    if (points.size <= limit) return points
    val buckets = limit / 2; val t0 = points.first().t; val span = (points.last().t - t0).coerceAtLeast(1.0)
    return points.groupBy { ((it.t - t0) / span * (buckets - 1)).toInt() }.toSortedMap().values.flatMap { b ->
        val lo = b.minBy { it.v }; val hi = b.maxBy { it.v }
        if (lo === hi) listOf(lo) else listOf(lo, hi).sortedBy { it.t }
    }
}

internal fun sensor2(extra: String?): Double? = extra?.let { extraNumber(it, "sensor2") }

/**
 * The number under [key] in a reading's extra JSON, quoted or not. Read straight from the text: the 40-day figures ask for
 * some 70,000 of these, and a pattern or a JSON object for each took seconds.
 */
internal fun extraNumber(extra: String, key: String): Double? {
    var at = extra.indexOf(key)
    while (at > 0 && !(extra[at - 1] == '"' && extra.getOrNull(at + key.length) == '"')) at = extra.indexOf(key, at + 1)
    if (at <= 0) return null
    var from = at + key.length + 1
    while (from < extra.length && (extra[from] == ' ' || extra[from] == ':' || extra[from] == '"')) from++
    var to = from
    while (to < extra.length && (extra[to].isDigit() || extra[to] == '.' || extra[to] == '-')) to++
    return extra.substring(from, to).toDoubleOrNull()
}

/** One per-minute temperature record: the skin sensor and, when present, the second sensor (°C). */
internal data class TempReading(val ts: Long, val value: Double, val sensor2: Double?)

/**
 * The readings that are skin temperature. On the wrist means a valid heart rate that minute, or the skin sensor at
 * 30 °C or more and at least 0.75 °C above the second sensor (worn, the two sit about 1.3 °C apart; off the wrist both
 * read the room). The first 10 minutes after the watch was off are dropped while the sensor warms, and so is any
 * reading more than 2 °C from the median of those within 10 minutes of it (a one-off spike).
 */
internal fun skinTemperatures(rows: List<TempReading>, hrMinutes: Set<Long>): List<TempReading> {
    fun onWrist(r: TempReading) = r.ts / 60 in hrMinutes || (r.sensor2 != null && r.value >= 30 && r.value - r.sensor2 >= 0.75)
    var lastOff = Long.MIN_VALUE / 2
    val kept = ArrayList<TempReading>()
    for (r in rows.sortedBy { it.ts }) {
        if (r.value !in 15.0..45.0) continue
        if (!onWrist(r)) { lastOff = r.ts; continue }
        if (r.ts - lastOff < 600) continue
        kept.add(r)
    }
    return kept.filterIndexed { i, r ->
        val near = kept.subList(maxOf(0, i - 10), minOf(kept.size, i + 11)).filter { abs(it.ts - r.ts) <= 600 }.map { it.value }.sorted()
        near.size < 5 || abs(r.value - near[near.size / 2]) <= 2.0
    }
}
