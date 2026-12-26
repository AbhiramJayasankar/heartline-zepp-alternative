package dev.heartline.app.health

import dev.heartline.analytics.DailyResult
import dev.heartline.analytics.HealthAge
import dev.heartline.analytics.HealthAgeInput
import dev.heartline.analytics.MinuteSample
import dev.heartline.analytics.Profile
import dev.heartline.analytics.Vo2Source
import dev.heartline.analytics.Vo2maxResult
import dev.heartline.analytics.healthAge
import dev.heartline.analytics.nightDip
import dev.heartline.data.model.Workout
import java.io.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import org.json.JSONObject

/** One week's health age, kept so the page can draw how it moves: [week] is that week's Monday. */
data class HealthAgeWeek(val week: LocalDate, val age: Double) : Serializable

/** Where the weekly health ages are kept (meta), as {"2026-11-30": 28.4, ...}. */
const val HEALTH_AGE_WEEKS_KEY = "health_age_weeks"

/**
 * The inputs for health age from the last 28 days: [daily]'s days, the minutes behind them (for the night-time dip),
 * VO2max as the Trends page shows it, and strength time from the watch's strength workouts and timed gym-log sessions
 * ([strengthSpans], (start, end) seconds), a session counted once when both have it.
 */
fun healthAgeFrom(
    daily: DailyResult, minutes: List<MinuteSample>, vo2: Vo2maxResult, profile: Profile,
    strengthSpans: List<Pair<Long, Long>>, today: LocalDate, zone: ZoneId,
): HealthAge? {
    val age = profile.age ?: return null
    val days = daily.days.filter { LocalDate.parse(it.date) > today.minusDays(28) }
    // Whole days worn: today's steps are still adding up, and a day mostly off the wrist undercounts them.
    val worn = days.filter { it.date != today.toString() && (it.wornMinutes ?: 0) >= 720 }
    val steps = worn.mapNotNull { it.steps }.takeIf { it.size >= 5 }?.average()
    val nights = days.filter { !it.sleepOngoing }.mapNotNull { it.sleepMinutes?.takeIf { m -> m >= 120 } }
    val sleeping = days.mapNotNull { it.restingHr?.takeIf { v -> v > 0 } }.sorted()
    val since = today.minusDays(28).atStartOfDay(zone).toEpochSecond()
    val strength = mergedMinutes(strengthSpans.filter { it.first >= since }) / 4.0
    return healthAge(HealthAgeInput(
        age = age, sex = profile.sex,
        vo2max = vo2.value, vo2Source = when { vo2.fromWorkouts -> Vo2Source.MEASURED; vo2.value != null -> Vo2Source.HEART_RATES; else -> Vo2Source.NONE },
        vo2Sessions = vo2.used.size,
        sleepingRhr = sleeping.takeIf { it.size >= 5 }?.let { it[it.size / 2] },
        nightDip = nightDip(minutes.filter { it.ts >= since }, zone),
        steps = steps,
        sleepHours = nights.takeIf { it.size >= 5 }?.average()?.div(60),
        sleepRegularity = daily.trends.sleepRegularity,
        strengthMinWeek = strength,
        days = worn.size,
    ))
}

/** Minutes covered by [spans], overlaps counted once. */
private fun mergedMinutes(spans: List<Pair<Long, Long>>): Double {
    var total = 0L; var end = Long.MIN_VALUE
    for ((a, b) in spans.sortedBy { it.first }) {
        if (b <= end) continue
        total += b - maxOf(a, end); end = b
    }
    return total / 60.0
}

/** Strength sessions from the watch's workout rows ([Workout.data] JSON): start and end of each "Strength training". */
fun strengthSpansOf(rows: List<Workout>): List<Pair<Long, Long>> = rows.mapNotNull { w ->
    val j = runCatching { JSONObject(w.data) }.getOrNull() ?: return@mapNotNull null
    if (j.optString("type") != "Strength training") return@mapNotNull null
    val start = j.optLong("start", w.start)
    val end = j.optLong("end", 0).takeIf { it > start } ?: (start + j.optInt("duration_s", j.optInt("active_s"))).takeIf { it > start } ?: return@mapNotNull null
    start to end
}

/** The weekly health ages stored under [HEALTH_AGE_WEEKS_KEY], oldest first. */
fun healthAgeWeeks(json: String?): List<HealthAgeWeek> = runCatching {
    val j = JSONObject(json ?: return emptyList())
    j.keys().asSequence().mapNotNull { k -> runCatching { HealthAgeWeek(LocalDate.parse(k), j.getDouble(k)) }.getOrNull() }.sortedBy { it.week }.toList()
}.getOrDefault(emptyList())

/** [json] with this week's value set to [age] (one decimal), or null when it already says that. */
fun withThisWeek(json: String?, today: LocalDate, age: Double): String? {
    val j = runCatching { JSONObject(json ?: "{}") }.getOrDefault(JSONObject())
    val key = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
    val v = Math.round(age * 10) / 10.0
    if (j.has(key) && j.optDouble(key) == v) return null
    return j.put(key, v).toString()
}
