package dev.heartline.service.assistant

import dev.heartline.app.HeartlineController
import dev.heartline.app.MinuteState
import dev.heartline.app.MinuteUi
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Read-only health lookups for the Alexa brain, from the same data the app's screens show. Each returns compact text,
 * one fact per line, times as HH:mm on the phone's clock; missing data is said, never guessed.
 */
class HealthTools(
    private val controller: HeartlineController,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val today: () -> LocalDate = { LocalDate.now(zone) },
) {
    private fun obj(vararg props: Pair<String, JSONObject>) =
        JSONObject().put("type", "object").put("properties", JSONObject().apply { props.forEach { (k, v) -> put(k, v) } }).put("required", JSONArray())
    private val date = "date" to JSONObject().put("type", "string").put("description", "YYYY-MM-DD, or today or yesterday; today if left out")

    /** The get_info topics Heartline's data answers, with what each gives. */
    val topics: List<Pair<String, String>> = TOPICS

    /**
     * One lookup tool for everything the brain can read (fewer tools keep the model's choice simple): [topics] plus
     * [extraTopics] that the assistant answers itself (weather, the phone).
     */
    fun tool(extraTopics: List<Pair<String, String>> = emptyList()): Tool {
        val all = topics + extraTopics
        return Tool(TOOL, "Look something up. Topics: " + all.joinToString("; ") { (t, d) -> "$t: $d" } +
            ". Call it several times for several topics.",
            JSONObject().put("type", "object").put("properties", JSONObject()
                .put("topic", JSONObject().put("type", "string").put("enum", JSONArray(all.map { it.first })))
                .put("date", JSONObject().put("type", "string").put("description", "For a day's topics: YYYY-MM-DD, today or yesterday; today if left out"))
                .put("days", JSONObject().put("type", "integer").put("description", "For trends: 7 to 28; 14 if left out"))
                .put("limit", JSONObject().put("type", "integer").put("description", "For workouts: 1 to 10; 5 if left out")))
                .put("required", JSONArray(listOf("topic"))))
    }

    val tools = listOf(tool())

    /** Answers get_info for one of [topics]; null for any other tool or topic. Bad arguments come back as an error line. */
    suspend fun run(name: String, args: JSONObject): String? {
        if (name != TOOL) return null
        val topic = args.optString("topic").trim().lowercase(Locale.ROOT)
        if (topics.none { it.first == topic }) return null
        val day = when (val d = args.optString("date").trim().lowercase(Locale.ROOT)) {
            "", "today", "null" -> today()
            "yesterday" -> today().minusDays(1)
            else -> runCatching { LocalDate.parse(d) }.getOrNull() ?: return "Error: date must be YYYY-MM-DD, today or yesterday"
        }
        if (day.isAfter(today())) return "Error: $day is in the future"
        return when (topic) {
            "heart_rate" -> heartRate(day)
            "stress" -> stress(day)
            "sleep" -> sleep(day)
            "activity" -> activity(day)
            "spo2_temperature" -> spo2AndTemperature(day)
            "readiness" -> readiness()
            "trends" -> trends(args.optInt("days", 14).coerceIn(7, 28))
            "health_age" -> healthAge()
            "hrv" -> hrv(day) + watchHrv(day)
            "watch_battery" -> watchBattery()
            "notes" -> controller.notes.value.trim().let { if (it.isEmpty()) "The quick notes are empty." else "Quick notes:\n$it" }
            "ai_insights" -> insights()
            else -> captures(args.optInt("limit", 5).coerceIn(1, 10))
        }
    }

    companion object {
        /** The one lookup tool's name. */
        const val TOOL = "get_info"
        val TOPICS = listOf(
            "readiness" to "today's readiness score, what drove it, strain, sleep score, body battery and the suggestion",
            "sleep" to "the night that ended on the morning of date: bed and wake time, stages, awakenings, timeline",
            "heart_rate" to "a day's resting, lowest, average and highest heart rate, zones and hour by hour",
            "hrv" to "heart rate variability: the night before date (each overnight sample, median, vs usual), daytime samples, heart checks, last 7 nights, and the watch's own readings by hour",
            "stress" to "a day's stress (0 to 100): average, highest, bands, hour by hour",
            "activity" to "a day's steps, distance, calories, active minutes, PAI and the watch's workouts",
            "spo2_temperature" to "a day's blood oxygen readings, the dips the watch recorded in sleep, skin temperature and the watch's body temperature estimates",
            "trends" to "daily values over recent days with the usual level, VO2max and training load",
            "health_age" to "health age: the age whose long-term risk matches theirs, by system (fitness, heart, daily rhythm), each measure's years and what would win years back",
            "watch_battery" to "the watch's battery: percent and time left, where it went over the last 7 days (screen, heart sensor, checks, workouts), what each costs an hour, and how often the screen lights",
            "workouts" to "the newest workout captures recorded with Heartline (sets, reps, heart rate)",
            "ai_insights" to "the latest AI insights report about their health",
            "notes" to "the quick notes they keep in the Heartline app",
        )
    }

    private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
    private val dayName = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    private fun at(epoch: Long) = Instant.ofEpochSecond(epoch).atZone(zone).format(clock)
    private fun hm(min: Int) = if (min >= 60) "${min / 60} h ${min % 60} min" else "$min min"
    private fun r(v: Double?, digits: Int = 0) = v?.let { if (digits == 0) it.roundToInt().toString() else "%.${digits}f".format(Locale.ROOT, it) } ?: "?"
    private fun label(d: LocalDate) = d.format(dayName) + if (d == today()) " (today)" else ""

    private suspend fun healthDay(d: LocalDate) = withTimeoutOrNull(8_000) { controller.healthDay(d).first() }
    private suspend fun activityDay(d: LocalDate) = withTimeoutOrNull(8_000) { controller.activityDay(d).first() }

    private suspend fun heartRate(d: LocalDate): String {
        val h = healthDay(d) ?: return "Heart rate for ${label(d)} isn't available."
        if (h.hr.isEmpty()) return "No heart rate recorded on ${label(d)}."
        val lines = arrayListOf("Heart rate on ${label(d)} (bpm): sleeping (lowest 30 min asleep) ${h.restingHr ?: "?"}, awake resting ${h.awakeRestingHr ?: "?"}, lowest ${h.hrMin ?: "?"}, average ${h.hrAvg ?: "?"}, highest ${h.hrMax ?: "?"}" +
            if (h.hrHighMinutes > 0) "; ${h.hrHighMinutes} min above the high threshold" else "")
        h.hr.maxByOrNull { it.t }?.let { lines += "Latest reading: ${r(it.v)} bpm at ${at(it.t.toLong())}" }
        h.hrZones.filter { it.seconds >= 60 }.takeIf { it.isNotEmpty() }?.let { z ->
            lines += "Time in zones: " + z.joinToString(", ") { "${it.name} (${it.lowBpm}${it.highBpm?.let { hi -> "-$hi" } ?: "+"}) ${hm(it.seconds / 60)}" }
        }
        lines += "By hour (min/avg/max):"
        h.hrByHour.filter { it.avg != null }.forEach { lines += "%02d:00 ${r(it.min)}/${r(it.avg)}/${r(it.max)}".format(it.hour) }
        return lines.joinToString("\n")
    }

    private suspend fun stress(d: LocalDate): String {
        val h = healthDay(d) ?: return "Stress for ${label(d)} isn't available."
        if (h.stress.isEmpty()) return "No stress readings on ${label(d)}."
        val lines = arrayListOf("Stress on ${label(d)} (0 to 100): average ${h.stressAvg ?: "?"}, highest ${h.stressMax ?: "?"}, ${h.stress.size} readings")
        h.stressBands.filter { it.minutes > 0 }.takeIf { it.isNotEmpty() }?.let { b -> lines += "Time in bands: " + b.joinToString(", ") { "${it.name} (${it.low}-${it.high}) ${hm(it.minutes)}" } }
        val hours = h.stressByHour.filter { it.avg != null }
        hours.sortedByDescending { it.avg }.take(3).takeIf { it.isNotEmpty() }?.let { top ->
            lines += "Most stressful hours: " + top.joinToString(", ") { "%02d:00 (average ${r(it.avg)})".format(it.hour) }
        }
        lines += "By hour (avg/max):"
        hours.forEach { lines += "%02d:00 ${r(it.avg)}/${r(it.max)}".format(it.hour) }
        return lines.joinToString("\n")
    }

    private suspend fun sleep(d: LocalDate): String {
        val day = activityDay(d) ?: return "Sleep for the night before ${label(d)} isn't available."
        // Naps are kept out of the night and its score, but they are sleep: say so, with the day's total.
        val naps = day.naps.joinToString("\n") { p -> "Nap ${at(p.start)} to ${at(p.end)}: ${hm(p.asleepMin)} asleep (deep ${hm(p.deepMin)}, light ${hm(p.lightMin)}, REM ${hm(p.remMin)})" +
            listOfNotNull(p.lowHr?.let { "lowest heart rate $it bpm" }, p.avgHr?.let { "average $it bpm" }).takeIf { it.isNotEmpty() }?.joinToString(", ", ", ").orEmpty() }
        val n = day.sleep ?: return "No sleep recorded for the night before ${label(d)}." + if (naps.isNotEmpty()) "\n$naps" else ""
        val asleep = n.deepMin + n.lightMin + n.remMin
        val lines = arrayListOf("Sleep ending ${label(d)}: in bed ${at(n.start)} to ${at(n.end)}, ${hm(asleep)} asleep" +
            " (deep ${hm(n.deepMin)}, light ${hm(n.lightMin)}, REM ${hm(n.remMin)}, awake ${hm(n.awakeMin)})")
        if (d == today()) controller.today.value?.sleepScore?.let { lines += "Sleep score: $it out of 100" }
        // The night can start the evening before, so take the minutes of both days.
        val minutes = ((activityDay(d.minusDays(1))?.minutes ?: emptyList()) + day.minutes).filter { it.ts in n.start until n.end }.sortedBy { it.ts }
        val segments = segments(minutes)
        lines += "Awakenings: ${segments.count { it.second == "awake" }}"
        if (segments.isNotEmpty()) {
            lines += "Timeline:"
            segments.filter { (it.third - it.first) >= 3 * 60 }.forEach { (from, stage, to) -> lines += "${at(from)}-${at(to)} $stage" }
        }
        if (naps.isNotEmpty()) {
            lines += naps
            lines += "Asleep including naps on ${label(d)}: ${hm(asleep + day.naps.sumOf { it.asleepMin })} (naps are not part of the night's hours or sleep score)"
            day.naps.forEach { p -> dev.heartline.app.health.SleepTotals.napNote(p, controller.trends.value?.nights?.takeLast(14)?.let { dev.heartline.app.health.SleepTotals.usualBedtime(it) })?.let { lines += "About the nap at ${at(p.start)}: $it" } }
        }
        if (d == today()) controller.trends.value?.nights?.let { dev.heartline.app.health.SleepTotals.balance(it) }?.let { b ->
            lines += "Sleep balance over the last ${b.days} days with sleep recorded, naps included: ${if (b.minutes < 0) "-" else "+"}${hm(kotlin.math.abs(b.minutes))} against 7 hours a day" +
                (if (b.napMin > 0) " (naps made up ${hm(b.napMin)})" else "")
        }
        return lines.joinToString("\n")
    }

    /** Consecutive minutes of the same stage as (start, stage, end). */
    private fun segments(minutes: List<MinuteUi>): List<Triple<Long, String, Long>> {
        fun stage(m: MinuteUi) = when (m.state) {
            MinuteState.SLEEP_DEEP -> "deep"; MinuteState.SLEEP_LIGHT -> "light"; MinuteState.SLEEP_REM -> "REM"
            MinuteState.NOT_WORN, MinuteState.CHARGING -> "watch off"; else -> "awake"
        }
        val out = ArrayList<Triple<Long, String, Long>>()
        for (m in minutes) {
            val s = stage(m)
            val last = out.lastOrNull()
            if (last != null && last.second == s && m.ts - last.third <= 120) out[out.size - 1] = Triple(last.first, s, m.ts + 60)
            else out += Triple(m.ts, s, m.ts + 60)
        }
        return out
    }

    private suspend fun activity(d: LocalDate): String {
        val h = healthDay(d) ?: return "Activity for ${label(d)} isn't available."
        val lines = arrayListOf("Activity on ${label(d)}: ${h.stepsTotal} steps" + listOfNotNull(h.distanceM?.let { "${r(it / 1000.0, 1)} km" },
            h.caloriesKcal?.let { "$it kcal" }, "${h.activeMinutes} active minutes", "watch worn ${hm(h.wornMinutes)}").joinToString(", ", ", "))
        if (h.paiToday != null || h.paiTotal != null) lines += "PAI: ${r(h.paiToday)} that day, ${r(h.paiTotal)} over the last 7 days"
        h.stepsByHour.filter { (it.total ?: 0.0) > 0 }.takeIf { it.isNotEmpty() }?.let { s -> lines += "Steps by hour: " + s.joinToString(", ") { "%02d:00 ${r(it.total)}".format(it.hour) } }
        // A friend's workouts on the watch aren't yours to talk about.
        val own = h.workouts.filter { !it.friend }
        if (own.isEmpty()) lines += "No workouts recorded by the watch."
        own.forEach { w ->
            lines += "Workout: ${w.type} at ${at(w.start)}, ${hm(w.durationS / 60)}" + listOfNotNull(w.avgHr?.let { "average heart rate $it" }, w.maxHr?.let { "max $it" },
                w.calories?.let { "$it kcal" }, w.distanceM?.let { "${r(it / 1000.0, 2)} km" }, w.steps?.let { "$it steps" }).joinToString(", ", ", ")
        }
        return lines.joinToString("\n")
    }

    private suspend fun spo2AndTemperature(d: LocalDate): String {
        val h = healthDay(d) ?: return "Blood oxygen and temperature for ${label(d)} aren't available."
        val lines = ArrayList<String>()
        if (h.spo2.isEmpty()) lines += "No SpO2 readings on ${label(d)}." else {
            lines += "SpO2 on ${label(d)}: average ${r(h.spo2Avg)}%, lowest ${r(h.spo2Min)}%, ${h.spo2.size} readings"
            if (h.spo2SetAside.isNotEmpty()) lines += "${h.spo2SetAside.size} more overnight readings (${r(h.spo2SetAside.minOf { it.v })}–${r(h.spo2SetAside.maxOf { it.v })}%) " +
                "were set aside and are not in the figures here: they stepped down when the wearer settled into a sleeping position and back up " +
                "at the next movement, the signature of the watch being pressed on, not of low blood oxygen. Don't treat them as oxygen dips. " +
                "Wrist SpO2 is a rough guide and can't diagnose breathing problems."
            h.spo2Bands.filter { it.minutes > 0 }.takeIf { it.isNotEmpty() }?.let { b -> lines += "Time in bands: " + b.joinToString(", ") { "${it.name} ${hm(it.minutes)}" } }
            val step = maxOf(1, h.spo2.size / 30)
            lines += "Readings: " + h.spo2.filterIndexed { i, _ -> i % step == 0 }.take(30).joinToString(", ") { "${at(it.t.toLong())} ${r(it.v)}%" }
        }
        if (h.breathingDips.isNotEmpty()) lines += "Falls in blood oxygen the watch recorded in sleep on ${label(d)}: " +
            h.breathingDips.joinToString("; ") { "${at(it.start)} by ${it.drop} points" + (it.lowest?.let { l -> ", lowest $l%" } ?: "") } +
            ". Lying on the watch can cause these too, so a few in a night don't say anything about breathing."
        if (h.bodyTemperature.isNotEmpty()) lines += "The watch's own body temperature estimates: " +
            h.bodyTemperature.joinToString(", ") { "${at(it.t.toLong())} ${r(it.v, 1)} °C" }
        if (h.temperature.isEmpty()) lines += "No skin temperature readings on ${label(d)}." else {
            lines += "Skin temperature: average ${r(h.tempAvg, 1)} °C, lowest ${r(h.tempMin, 1)}, highest ${r(h.tempMax, 1)}"
            lines += "By hour: " + h.temperature.groupBy { Instant.ofEpochSecond(it.t.toLong()).atZone(zone).hour }.toSortedMap()
                .entries.joinToString(", ") { (hour, v) -> "%02d:00 ${r(v.map { it.v }.average(), 1)}".format(hour) }
        }
        return lines.joinToString("\n")
    }

    private fun readiness(): String {
        val t = controller.today.value ?: return "Readiness isn't computed yet."
        val lines = ArrayList<String>()
        lines += "${t.readinessLabel}: ${t.readiness?.let { "$it out of 100" } ?: "not available"}"
        t.recommendation?.let { lines += "Suggestion: $it" }
        lines += listOfNotNull(t.sleepScore?.let { "sleep score $it" }, t.strain?.let { "strain ${r(it, 1)}" }, t.bodyBattery?.let { "body battery $it" },
            t.restingHr?.let { "sleeping heart rate $it bpm" }, t.awakeRestingHr?.let { "awake resting heart rate $it bpm" }, t.activeMinutes?.let { "$it active minutes today" }).joinToString(", ").ifEmpty { "No other scores yet." }
        t.factors.forEach { lines += "Factor: ${it.name} (${it.impact.name.lowercase()}): ${it.detail}" }
        t.alerts.forEach { lines += "Alert: ${it.title}. ${it.detail}" }
        return lines.joinToString("\n")
    }

    private fun healthAge(): String {
        val h = controller.trends.value?.healthAge ?: return "No health age yet: it needs an age in the profile and a week of wearing the watch."
        val lines = arrayListOf("Health age ${r(h.healthAge, 1)} against a calendar age of ${h.age} (${if (h.offset >= 0) "+" else "−"}${r(kotlin.math.abs(h.offset), 1)} years, ± ${r(h.band, 1)})." +
            (h.fitnessAge?.let { " Fitness age from VO2max: ${r(it)}." } ?: ""))
        h.systems.forEach { s ->
            lines += "${s.name}: ${if (s.years >= 0) "+" else "−"}${r(kotlin.math.abs(s.years), 1)} years (cap ${r(s.cap, 1)}). " +
                s.factors.joinToString("; ") { f -> "${f.name} ${r(f.value, if ((f.value ?: 0.0) >= 100) 0 else 1)} ${f.unit}: ${if (f.years >= 0) "+" else "−"}${r(kotlin.math.abs(f.years), 1)} years" }
        }
        h.levers.forEach { lines += "Would win back ${r(it.gain, 1)} years: ${it.targetText}" }
        h.missing.forEach { lines += "Not counted: $it" }
        controller.trends.value?.healthAgeWeeks?.takeIf { it.size > 1 }?.let { w -> lines += "Week by week: " + w.joinToString(", ") { "${it.week.format(dayName)} ${r(it.age, 1)}" } }
        return lines.joinToString("\n")
    }

    private fun trends(days: Int): String {
        val t = controller.trends.value ?: return "Trends aren't computed yet."
        val lines = ArrayList<String>()
        t.healthAge?.let { lines += "Health age ${r(it.healthAge, 1)} (calendar age ${it.age}); the health_age topic has the breakdown" }
        listOfNotNull(t.vo2max?.let { "VO2max ${r(it, 1)}" }, t.fitnessAge?.let { "fitness age $it" }, t.sleepRegularity?.let { "sleep regularity $it out of 100" },
            t.load7d?.let { "7-day training load ${r(it)}" }, t.acwr?.let { "acute to chronic load ratio ${r(it, 2)}" })
            .takeIf { it.isNotEmpty() }?.let { lines += it.joinToString(", ") }
        t.series.forEach { s ->
            val points = s.points.filter { !it.date.isBefore(today().minusDays(days - 1L)) && it.value != null }
            if (points.isEmpty()) return@forEach
            lines += "${s.title}${if (s.unit.isNotBlank()) " (${s.unit})" else ""}${s.baseline?.let { ", usual ${r(it, 1)}" } ?: ""}: " +
                points.joinToString(", ") { "${it.date.format(dayName)} ${r(it.value, if (kotlin.math.abs(it.value!!) >= 100) 0 else 1)}" }
        }
        return lines.joinToString("\n").ifEmpty { "No trend data yet." }
    }

    private fun captures(limit: Int): String {
        val c = controller.captures.value.filter { !it.friend }.sortedByDescending { it.start }.take(limit)
        if (c.isEmpty()) return "No workout captures recorded with Heartline yet."
        return c.joinToString("\n") { w ->
            "${w.label}: ${Instant.ofEpochSecond(w.start).atZone(zone).format(DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.ENGLISH))}, ${hm(w.durationS / 60)}" +
                listOfNotNull((if (w.ride) "with a bike ride" else "on foot").takeIf { w.onFoot }, w.avgHr?.let { "average heart rate $it" }, w.sets?.takeIf { !w.onFoot }?.let { "$it sets" }, w.load?.let { "load ${r(it)}" }).joinToString(", ", ", ")
        }
    }

    private fun median(v: List<Double>): Double? = v.sorted().takeIf { it.isNotEmpty() }?.let { if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2 }

    private suspend fun watchBattery(): String {
        val b = withTimeoutOrNull(15_000) { controller.watchLog.battery(7) } ?: return "The watch's battery figures aren't available."
        val s = withTimeoutOrNull(8_000) { controller.watchLog.screen(7) }
        fun p(v: Double) = "%.${if (v < 1) 2 else 1}f%%".format(Locale.ROOT, v)
        return listOfNotNull("Watch battery: ${b.level ?: "?"}%" + (if (b.charging) ", charging" else b.hoursLeft?.let { ", about ${it.roundToInt()} hours left at the last day's pace" } ?: ""),
            b.uses.takeIf { it.isNotEmpty() }?.let { u -> "Used over the last 7 days, ${p(b.usedPercent)} of a full battery: " + u.joinToString(", ") { "${it.use.title.lowercase()} ${p(it.percent)}" } },
            "Each costs, in percent of a full battery an hour while it runs: " + b.costs.joinToString(", ") { "${it.use.title.lowercase()} ${p(it.perHour)}" + if (it.measuredMin < 5) " (a guess)" else "" },
            b.lives.firstOrNull()?.let { "A full battery last lasted about ${it.fullHours.roundToInt()} hours" }, b.chargeLog.firstOrNull()?.let { "Last charged from ${it.start}% to ${it.end}%" },
            s?.takeIf { it.total > 0 }?.let { "The screen lights about ${it.typical} times a day, ${it.typicalLitMin} minutes lit" }).joinToString("\n")
    }

    /** The watch's HRV between Heartline's checks: rough one by one, so given by the hour. */
    private suspend fun watchHrv(d: LocalDate): String {
        val points = withTimeoutOrNull(8_000) { controller.watchLog.hrvDay(d) }?.filled.orEmpty()
        if (points.isEmpty()) return ""
        val hours = points.groupBy { Instant.ofEpochSecond(it.t.toLong()).atZone(zone).hour }.toSortedMap()
        return "\nThe watch's own HRV on ${label(d)}, where Heartline has no check of its own, brought to the same level (rough one by one: use it for the " +
            "shape of the day), median by hour: " + hours.entries.joinToString(", ") { (hour, v) -> "%02d:00 ${r(median(v.map { it.v }))} ms".format(hour) }
    }

    private fun hrv(d: LocalDate): String {
        val o = controller.overnight.value
        val lines = ArrayList<String>()
        fun sample(x: dev.heartline.app.OvernightSampleUi) = "${at(x.ts)} " + (x.rmssd?.let { "${r(it)} ms" + (x.hr?.let { h -> ", ${r(h)} bpm" } ?: "") } ?: "set aside (${x.reason ?: "unclear signal"})")
        val night = o.samples.filter { it.night == d }.sortedBy { it.ts }
        val nights = o.samples.filter { it.rmssd != null && it.night != null }.groupBy { it.night!! }.mapValues { (_, v) -> median(v.map { it.rmssd!! })!! }
        lines += "Overnight HRV checks: ${if (o.enabled) "on (every ${o.nightEvery} min, ${o.nightLen} min long), ${o.status}" else "off"}"
        if (night.isEmpty()) lines += "No overnight samples for the night before ${label(d)}."
        else {
            val clean = night.mapNotNull { it.rmssd }
            val earlier = nights.filterKeys { it < d && it >= d.minusDays(14) }.values.toList()
            val usual = earlier.takeIf { it.isNotEmpty() }?.let { v -> kotlin.math.exp(v.sumOf { kotlin.math.ln(it) } / v.size) }
            lines += "Night before ${label(d)}: ${clean.size} clean of ${night.size} samples" + (median(clean)?.let { m ->
                ", median ${r(m)} ms (range ${r(clean.min())} to ${r(clean.max())})" + (usual?.let { u -> "; usual ${r(u)} ms over ${earlier.size} earlier night(s), so ${r((m / u - 1) * 100)}%" } ?: "")
            } ?: "")
            lines += "Samples: " + night.takeLast(30).joinToString("; ") { sample(it) }
        }
        val day = o.daySamples.filter { Instant.ofEpochSecond(it.ts).atZone(zone).toLocalDate() == d }.sortedBy { it.ts }
        lines += "Daytime HRV checks: ${if (o.allDay) "on (every ${o.dayEvery} min, ${o.dayLen} min long), ${o.dayStatus}" else "off"}"
        val checks = controller.checks.value.filter { !it.friend }.filter { Instant.ofEpochSecond(it.start).atZone(zone).toLocalDate() == d }.sortedBy { it.start }
        if (day.isNotEmpty() || checks.any { it.rmssd != null }) {
            // Daytime HRV counts the heart checks you started too, as the app's "HRV through the day" chart does.
            val clean = day.mapNotNull { it.rmssd }
            val all = clean + checks.mapNotNull { it.rmssd }
            lines += "Daytime on ${label(d)}: ${clean.size} clean of ${day.size} automatic samples" +
                (if (checks.any { it.rmssd != null }) " plus ${checks.count { it.rmssd != null }} heart check(s) you started" else "") +
                (median(all)?.let { ", median ${r(it)} ms" } ?: "") + "." + (if (day.isNotEmpty()) " " + day.takeLast(30).joinToString("; ") { sample(it) } else "")
        }
        if (checks.isNotEmpty()) lines += "Heart checks on ${label(d)}: " + checks.joinToString("; ") { c ->
            "${at(c.start)} ${c.rmssd?.let { "${r(it)} ms" } ?: "HRV not measured"}, ${c.hr?.let { "${r(it)} bpm" } ?: "?"}, rhythm ${c.rhythm.name.lowercase(Locale.ROOT).replace('_', ' ')}"
        }
        nights.filterKeys { it <= d }.toSortedMap().entries.toList().takeLast(7).takeIf { it.isNotEmpty() }?.let { last ->
            lines += "Last nights (median RMSSD): " + last.joinToString(", ") { (n, v) -> "${n.format(DateTimeFormatter.ofPattern("EEE d", Locale.ENGLISH))} ${r(v)} ms" }
        }
        return lines.joinToString("\n")
    }

    private fun insights(): String {
        val u = controller.insights.value
        val rep = u.report ?: return if (u.running) "Heartline is writing the AI insights now; none are saved yet." else "No AI insights have been written yet."
        val lines = arrayListOf("AI insights from ${Instant.ofEpochSecond(rep.at).atZone(zone).format(DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.ENGLISH))}" +
            (if (u.running) " (a newer report is being written)" else "") + ": ${rep.headline}")
        rep.insights.forEach { i -> lines += "${i.area} (${i.tone}): ${i.title}. ${i.detail}" + (i.action?.takeIf { it.isNotBlank() }?.let { " Suggestion: $it" } ?: "") }
        return lines.joinToString("\n")
    }
}
