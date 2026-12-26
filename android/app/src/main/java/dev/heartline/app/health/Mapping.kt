package dev.heartline.app.health

import dev.heartline.app.AlertUi
import dev.heartline.app.DayPoint
import dev.heartline.app.Factor
import dev.heartline.app.Impact
import dev.heartline.app.MinuteState
import dev.heartline.app.MinuteUi
import dev.heartline.app.NightSpan
import dev.heartline.app.RhythmStatus
import dev.heartline.app.RrUi
import dev.heartline.app.SessionUi
import dev.heartline.app.SleepHrvUi
import dev.heartline.app.SleepNightUi
import dev.heartline.app.TodayUi
import dev.heartline.app.TrendSeries
import dev.heartline.app.TrendsUi
import dev.heartline.analytics.*
import dev.heartline.data.model.ActivityRow
import dev.heartline.protocol.ActivityState
import dev.heartline.protocol.activityState
import dev.heartline.protocol.validHr
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** The minutes as the pages draw them. */
fun mappedMinutes(rows: List<ActivityRow>, prevKind: Int? = null): List<MinuteUi> = rows.withStates(prevKind) { r, state ->
    MinuteUi(r.ts, STATES[state.ordinal], r.steps ?: 0, r.hr.takeIf { validHr(it) }, r.intensity ?: 0)
}
/** The minutes as the calculations take them. */
fun analyticsMinutes(rows: List<ActivityRow>, prevKind: Int? = null): List<MinuteSample> = rows.withStates(prevKind) { r, state ->
    MinuteSample(r.ts, r.kind ?: 0, r.intensity ?: 0, r.steps ?: 0, r.hr.takeIf { validHr(it) }, r.sleep ?: 0, r.deep ?: 0, r.rem ?: 0, STATE_NAMES[state.ordinal])
}
/** In one pass, as 40 days are some 57,000 minutes. */
private inline fun <T> List<ActivityRow>.withStates(prevKind: Int?, each: (ActivityRow, ActivityState) -> T): List<T> {
    var last = prevKind
    return map { r ->
        var kind: Int? = (r.kind ?: 0) and 15
        if (kind == 0 || kind == 10) kind = last else last = kind
        each(r, activityState(kind, r.hr, r.rem ?: 0))
    }
}
private val STATES = ActivityState.entries.map { MinuteState.valueOf(it.name) }
private val STATE_NAMES = ActivityState.entries.map { it.name.lowercase() }
fun rhythmStatus(value: String?): RhythmStatus = when (value) {
    "regular" -> RhythmStatus.REGULAR
    "irregular" -> RhythmStatus.IRREGULAR
    "possible_af" -> RhythmStatus.POSSIBLE_AF
    else -> RhythmStatus.INSUFFICIENT
}
fun DayResult.sleepUi(): SleepNightUi? = sleepStart?.let { start -> sleepEnd?.let { end ->
    SleepNightUi(start, end, deepMin ?: 0, lightMin ?: 0, remMin ?: 0, awakeMin ?: 0, sleepOngoing,
        sleepHrv?.let { SleepHrvUi(it.value, it.usual, it.z, it.nights, it.points, it.possible) })
} }
fun DailyResult.todayUi(date: LocalDate): TodayUi {
    val day = days.lastOrNull { it.date == date.toString() }
    val last = days.lastOrNull { it.sleepStart != null }
    val readiness = today.lastReadiness
    return TodayUi(today.readiness ?: readiness?.value,
        if (today.readiness == null && readiness != null) "Readiness, ${LocalDate.parse(readiness.date).format(DateTimeFormatter.ofPattern("d MMM"))}" else "Readiness",
        today.recommendation, today.strain, today.sleepScore, today.bodyBattery, day?.restingHr?.roundToInt(),
        // The analytics call it resting heart rate; it is measured asleep, so the app says so.
        // Until today's readiness is in, the number shown is an earlier day's, and so are the factors that add up to it.
        (if (today.readiness == null && readiness != null) readiness.factors else today.readinessFactors).map { Factor(if (it.name == "Resting heart rate") "Sleeping heart rate" else it.name, when (it.impact) { "positive" -> Impact.POSITIVE; "negative" -> Impact.NEGATIVE; else -> Impact.NEUTRAL }, it.detail,
            it.z, it.weight, it.points, it.value, it.usual, it.unit) },
        alerts.map { AlertUi(it.level == "warn" || it.level == "warning", it.title, it.detail) }, last?.sleepUi(), day?.steps, day?.activeMinutes,
        day?.awakeRestingHr?.roundToInt(), day?.naps.orEmpty())
}
fun DailyResult.trendsUi(health: Map<String, Map<LocalDate, Double>>): TrendsUi {
    fun series(key: String, title: String, unit: String = "", baseline: Double? = null, bars: Boolean = false, accent: Boolean = false, value: (DayResult) -> Double?) =
        TrendSeries(key, title, unit, days.map { DayPoint(LocalDate.parse(it.date), value(it)) }, baseline, bars, accent)
    return TrendsUi(trends.vo2maxEstimate, trends.fitnessAge, trends.sleepRegularity?.roundToInt(), trends.cardioLoad7d, trends.acuteChronicRatio, listOf(
        series("readiness", "Readiness") { it.readiness?.toDouble() },
        series("rhr", "Sleeping heart rate", "bpm", trends.restingHr28d) { it.restingHr },
        series("awake_rhr", "Awake resting heart rate", "bpm", days.takeLast(28).mapNotNull { it.awakeRestingHr }.takeIf { it.isNotEmpty() }?.average()) { it.awakeRestingHr },
        series("hrv", "HRV", "ms", trends.hrv28d) { it.hrvRmssd },
        series("hrv_sleep", "Overnight HRV", "ms", days.takeLast(28).mapNotNull { it.hrvSleep }.takeIf { it.isNotEmpty() }?.average()) { it.hrvSleep },
        series("sleep", "Sleep", "h", bars = true) { it.sleepMinutes?.div(60.0) },
        series("sleep_score", "Sleep score") { it.sleepScore?.toDouble() },
        series("steps", "Steps", bars = true) { it.steps?.toDouble() },
        series("strain", "Strain", accent = true) { it.strain },
        series("active", "Active time", "min", bars = true, accent = true) { it.activeMinutes?.toDouble() },
        // The GTR 2e's SpO2 is mostly overnight (spo2_sleep); manual readings are rare.
        series("spo2", "Blood oxygen", "%") { it.spo2Avg ?: health["spo2_sleep"]?.get(LocalDate.parse(it.date)) },
        series("stress", "Stress", accent = true) { it.stressAvg },
        series("pai", "PAI", bars = true) { health["pai"]?.get(LocalDate.parse(it.date)) },
        series("temp", "Skin temperature", "°C") { health["temperature"]?.get(LocalDate.parse(it.date)) },
    ), days.map { NightSpan(LocalDate.parse(it.date), it.sleepStart, it.sleepEnd, it.sleepMinutes, it.sleepOngoing, it.naps.sumOf { n -> n.asleepMin }, it.naps.size) })
}
fun SessionResult.sessionUi(id: String = file) = SessionUi(id, start.toLong(), durationS, signalQuality, hrBpm,
    hrv.rmssdMs, hrv.sdnnMs, hrv.pnn50, hrv.stressIndex, hrv.lfHf, respiratoryRate, rhythmStatus(rhythm.status),
    rhythm.ectopicBeats, rhythm.notes, rr.map { RrUi(it.t, it.rrMs, it.ectopic) }, ppgPreview.map { it.toFloat() }.toFloatArray(),
    previewFs ?: 25.0, beatTimes.toDoubleArray(), usableS, beatGood.toBooleanArray())

fun quietNow(minute: Int, start: Int?, end: Int?): Boolean {
    if (start == null || end == null || start == end) return false
    return if (start < end) minute in start until end else minute >= start || minute < end
}

/** Reposts of one Android notification/message, not identical words from unrelated chats or apps. */
data class PhoneMessage(val title: String, val text: String, val at: Long)

class NotificationDeduplicator {
    private data class Key(val source: String, val messageAt: Long, val title: String, val text: String)
    private val seen = mutableMapOf<Key, Long>()
    private val snapshots = LinkedHashMap<String, List<PhoneMessage>>(200, 0.75f, true)

    /** MessagingStyle contains unread history. Seed it on first sight; on updates forward every new message, even
     * several added in one post, preserving repeated words (and even equal timestamps) by occurrence count. */
    fun newMessages(source: String, messages: List<PhoneMessage>): List<PhoneMessage> {
        val old = snapshots.put(source, messages.toList())
        if (snapshots.size > 200) snapshots.remove(snapshots.keys.first())
        if (old == null) return messages.takeLast(1)
        val remaining = old.groupingBy { it }.eachCount().toMutableMap()
        return messages.filter { m ->
            val count = remaining[m] ?: 0
            if (count > 0) { remaining[m] = count - 1; false } else true
        }
    }
    fun accept(source: String, messageAt: Long, title: String, text: String, elapsedMs: Long): Boolean {
        seen.entries.removeAll { elapsedMs - it.value >= 10_000 }
        val key = Key(source, messageAt, title, text)
        if (key in seen) return false
        seen[key] = elapsedMs
        return true
    }
}

/** The watch reports its last charge as an ISO timestamp; the UI shows "31 Oct, 04:10" in the phone's zone. */
fun chargedLabel(iso: String?, zone: ZoneId = ZoneId.systemDefault()): String? = iso?.let {
    runCatching { OffsetDateTime.parse(it).atZoneSameInstant(zone).format(DateTimeFormatter.ofPattern("d MMM, HH:mm")) }.getOrDefault(it)
}
