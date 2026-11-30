package dev.heartline.analytics

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Health age: the age whose typical long-term risk matches yours, from what the watch measures. Research and sources:
 * research/health-age.md.
 *
 * Each measure's published all-cause hazard ratio, against a typical value for your age, becomes years with the
 * Gompertz rate of 0.087 a year (risk of death doubling about every 8 years; Spiegelhalter 2016, "effective age"):
 * years = ln(HR) / 0.087. Measures are grouped into three systems, each capped so no single one runs away with the
 * total, and the sum is shrunk by 0.85 because the studies behind each hazard ratio did not adjust for the others.
 *
 * - **Fitness**: VO2max against the FRIEND registry's median for your age and sex (Kaminsky 2015; 0.87 per MET,
 *   Kodama 2009), and weekly strength training (Momma 2022: 30 to 60 min a week, 10 to 17% lower risk).
 * - **Heart**: sleeping resting heart rate (1.09 per 10 bpm, Zhang 2016, CMAJ) and how far heart rate falls at night
 *   (under 10% is "non-dipping", Ben-Dov 2007).
 * - **Daily rhythm**: steps (Paluch 2022), sleep regularity (Windred 2024) and hours asleep (Cappuccio 2010).
 *
 * When VO2max only comes from heart rates (Uth: max over resting), it is resting heart rate again, so fitness drops it
 * and resting heart rate counts in full. With a measured VO2max, steps and resting heart rate count for less: fitness
 * explains part of what they predict.
 */
object HealthAgeModel {
    /** All-cause Gompertz rate per year: ln(2) / 8. */
    const val GOMPERTZ = 0.087
    const val SHRINK = 0.85
    const val CAP_FITNESS = 5.0
    const val CAP_HEART = 3.0
    const val CAP_RHYTHM = 3.5

    /** FRIEND registry, measured treadmill VO2max, 50th percentile by decade (Kaminsky 2015, Mayo Clin Proc, Table 3). */
    private val FRIEND_MEN = doubleArrayOf(48.0, 42.4, 37.8, 32.6, 28.2, 24.4)
    private val FRIEND_WOMEN = doubleArrayOf(37.6, 30.2, 26.7, 23.4, 20.0, 18.3)
    /** Decade midpoints the medians stand for: 20s at 25, ... 70s at 75. */
    private val MIDS = doubleArrayOf(25.0, 35.0, 45.0, 55.0, 65.0, 75.0)

    private fun table(sex: String?): DoubleArray = when (sex) {
        "male" -> FRIEND_MEN; "female" -> FRIEND_WOMEN
        else -> DoubleArray(6) { (FRIEND_MEN[it] + FRIEND_WOMEN[it]) / 2 }
    }

    /** The median VO2max for [age] and [sex], straight between decade midpoints and flat beyond the ends. */
    fun typicalVo2(age: Double, sex: String?): Double {
        val t = table(sex)
        if (age <= MIDS.first()) return t.first()
        if (age >= MIDS.last()) return t.last()
        val i = MIDS.indexOfLast { it <= age }
        return t[i] + (t[i + 1] - t[i]) * (age - MIDS[i]) / (MIDS[i + 1] - MIDS[i])
    }

    /** Fitness age: the age whose median VO2max equals [vo2], 20 to 85 (the ends' slopes carry on past 25 and 75). */
    fun fitnessAge(vo2: Double, sex: String?): Double {
        val t = table(sex)
        val age = when {
            vo2 >= t.first() -> MIDS[0] - (vo2 - t[0]) / ((t[0] - t[1]) / 10)
            vo2 <= t.last() -> MIDS[5] + (t[5] - vo2) / ((t[4] - t[5]) / 10)
            else -> { val i = (0 until 5).first { vo2 <= t[it] && vo2 >= t[it + 1] }; MIDS[i] + 10 * (t[i] - vo2) / (t[i] - t[i + 1]) }
        }
        return age.coerceIn(20.0, 85.0)
    }

    fun years(lnHr: Double) = lnHr / GOMPERTZ

    /** VO2max: 0.87 per MET (3.5 ml/kg/min) above or below the typical value (Kodama 2009). */
    fun vo2Years(vo2: Double, age: Double, sex: String?) = years(ln(0.87) * (vo2 - typicalVo2(age, sex)) / 3.5)

    /** Sleeping resting heart rate: 1.09 per 10 bpm against 60 (Zhang 2016); lower than 52 adds nothing more. */
    fun rhrYears(bpm: Double) = years(ln(1.09) * (max(bpm, 52.0) - 60.0) / 10.0)

    /** Night-time dip (share heart rate falls asleep vs awake): none below 10%, up to 1.3 with no dip (Ben-Dov 2007). */
    fun dipYears(dip: Double) = if (dip >= 0.10) 0.0 else years(ln(1.3) * (0.10 - max(dip, -0.05)) / 0.10)

    /**
     * Steps a day, Paluch 2022 (under 60s): against 3,553 steps, 0.60 at 5,801, 0.55 at 7,842, 0.47 at 10,901, easing
     * to 0.45 by 14,000. Compared with 7,000 a day, a typical adult. Below 3,553 the first slope carries on to 1,500.
     */
    private val STEP_KNOTS = doubleArrayOf(1500.0, 3553.0, 5801.0, 7842.0, 10901.0, 14000.0)
    private val STEP_LN = doubleArrayOf(-ln(0.60) * (3553 - 1500) / (5801 - 3553), 0.0, ln(0.60), ln(0.55), ln(0.47), ln(0.45))
    private fun stepsLn(steps: Double) = interp(steps, STEP_KNOTS, STEP_LN)
    fun stepsYears(steps: Double) = years(stepsLn(steps) - stepsLn(7000.0))

    /**
     * Sleep regularity index (-100 to 100): against a typical 61, 1.53 at 41 and 0.90 at 75 (Windred 2024, UK Biobank),
     * carried on past both ends up to 25 and 85.
     */
    private val SRI_KNOTS = doubleArrayOf(25.0, 41.0, 61.0, 75.0, 85.0)
    private val SRI_LN = doubleArrayOf(ln(1.53) * 36 / 20, ln(1.53), 0.0, ln(0.90), ln(0.90) * 24 / 14)
    fun sriYears(sri: Double) = years(interp(sri, SRI_KNOTS, SRI_LN))

    /**
     * Hours asleep, measured by the watch: short sleep 1.12 (Cappuccio 2010) per hour under 5.5 h (surveys overstate
     * sleep by 30 to 60 min, so their 6 h is about 5.5 h measured), long sleep 1.15 per hour over 9 h.
     */
    fun sleepYears(hours: Double) = when {
        hours < 5.5 -> years(ln(1.12) * min(5.5 - hours, 2.0))
        hours > 9.0 -> years(ln(1.15) * min(hours - 9.0, 2.0))
        else -> 0.0
    }

    /** Strength training, minutes a week (Momma 2022): up to 0.85 at 30 to 60, back to 0.90 by 140 and beyond. */
    private val STRENGTH_KNOTS = doubleArrayOf(0.0, 30.0, 60.0, 140.0)
    private val STRENGTH_LN = doubleArrayOf(0.0, ln(0.85), ln(0.85), ln(0.90))
    fun strengthYears(minWeek: Double) = years(interp(minWeek, STRENGTH_KNOTS, STRENGTH_LN))

    private fun interp(x: Double, xs: DoubleArray, ys: DoubleArray): Double {
        if (x <= xs.first()) return ys.first()
        if (x >= xs.last()) return ys.last()
        val i = xs.indexOfLast { it <= x }
        return ys[i] + (ys[i + 1] - ys[i]) * (x - xs[i]) / (xs[i + 1] - xs[i])
    }
}

/** Where VO2max came from: measured on runs, walks and treadmill sessions, only from heart rates, or not at all. */
enum class Vo2Source { MEASURED, HEART_RATES, NONE }

/** What health age is worked out from: the last four weeks, as averages. Null where there isn't enough. */
data class HealthAgeInput(
    val age: Int, val sex: String?,
    val vo2max: Double?, val vo2Source: Vo2Source, val vo2Sessions: Int,
    val sleepingRhr: Double?, val nightDip: Double?,
    val steps: Double?, val sleepHours: Double?, val sleepRegularity: Double?,
    val strengthMinWeek: Double?,
    /** Days the watch was worn most of the day in the window. */
    val days: Int,
)

/**
 * One measure's part: its [value], the [years] it adds (negative: younger) after its [weight], and, when changing it
 * would take years off, the [target] that would and the years it would win back ([gain], after caps and shrinking).
 */
data class AgeFactor(
    val key: String, val name: String, val value: Double?, val unit: String, val years: Double, val weight: Double,
    val note: String, val target: Double? = null, val targetText: String? = null, val gain: Double = 0.0,
)

/** One system: its factors and the years they add together, within its cap. */
data class SystemAge(val key: String, val name: String, val years: Double, val cap: Double, val factors: List<AgeFactor>)

/**
 * Health age: [age] plus [offset] years (the systems' sum, shrunk), [band] either way for how sure it is.
 * [fitnessAge] is the age whose typical VO2max is yours. [levers] are the changes that would win back the most years.
 */
data class HealthAge(
    val age: Int, val healthAge: Double, val offset: Double, val band: Double,
    val systems: List<SystemAge>, val fitnessAge: Double?, val levers: List<AgeFactor>,
    /** What it couldn't use and why, in words. */
    val missing: List<String>,
)

/** Health age from [input], or null without an age or with under 7 days of data. */
fun healthAge(input: HealthAgeInput): HealthAge? {
    if (input.age < 18 || input.days < 7) return null
    val base = score(input) ?: return null
    // What each change would win back: the whole sum again with that one measure at its target.
    fun gain(changed: HealthAgeInput) = (base.offset - (score(changed)?.offset ?: base.offset)).coerceAtLeast(0.0)
    val levers = ArrayList<AgeFactor>()
    val systems = base.systems.map { s ->
        s.copy(factors = s.factors.map { f ->
            val target: Pair<Double, String>? = when (f.key) {
                "vo2" -> f.value?.let { v ->
                    val typical = HealthAgeModel.typicalVo2(input.age.toDouble(), input.sex)
                    val t = if (v < typical) typical else v + 3.5
                    rounded(t, 1) to "raise VO2max to ${"%.0f".format(t)}" }
                "strength" -> (f.value ?: 0.0).takeIf { it < 30 }?.let { 45.0 to "do 45 min of strength training a week" }
                "steps" -> f.value?.let { v -> when { v < 8000 -> 8000.0 to "walk 8,000 steps a day"; v < 10000 -> 10000.0 to "walk 10,000 steps a day"; else -> null } }
                "sri" -> f.value?.takeIf { it < 75 }?.let { 80.0 to "keep bedtime and wake time within half an hour" }
                "sleep" -> f.value?.takeIf { it < 6.5 }?.let { 7.0 to "sleep 7 hours a night" }
                else -> null
            }
            if (target == null) f else {
                val changed = when (f.key) {
                    "vo2" -> input.copy(vo2max = target.first)
                    "strength" -> input.copy(strengthMinWeek = target.first)
                    "steps" -> input.copy(steps = target.first)
                    "sri" -> input.copy(sleepRegularity = target.first)
                    else -> input.copy(sleepHours = target.first)
                }
                f.copy(target = target.first, targetText = target.second, gain = rounded(gain(changed), 1)).also { if (it.gain >= 0.3) levers.add(it) }
            }
        })
    }
    return base.copy(systems = systems, levers = levers.sortedByDescending { it.gain })
}

private fun score(input: HealthAgeInput): HealthAge? {
    val m = HealthAgeModel
    val age = input.age.toDouble()
    val measured = input.vo2Source == Vo2Source.MEASURED && input.vo2max != null
    val missing = ArrayList<String>()

    val fitness = ArrayList<AgeFactor>()
    if (measured) fitness.add(AgeFactor("vo2", "VO2max", input.vo2max, "ml/kg/min", m.vo2Years(input.vo2max!!, age, input.sex), 1.0,
        "Typical at your age: ${"%.1f".format(m.typicalVo2(age, input.sex))}"))
    else missing.add(if (input.vo2Source == Vo2Source.HEART_RATES)
        "VO2max: only the heart-rate estimate so far, which is resting heart rate again. A GPS run or walk, or a treadmill set with speed and incline in the gym log, measures it."
        else "VO2max: no runs, walks or treadmill sets to measure it from yet.")
    input.strengthMinWeek?.let { fitness.add(AgeFactor("strength", "Strength training", it, "min a week", m.strengthYears(it), 1.0,
        "30 to 60 min a week is linked with the lowest risk")) }

    val heart = ArrayList<AgeFactor>()
    input.sleepingRhr?.let { heart.add(AgeFactor("rhr", "Sleeping heart rate", it, "bpm", m.rhrYears(it) * (if (measured) 0.5 else 1.0),
        if (measured) 0.5 else 1.0, if (measured) "Counts half: your VO2max already says much of it" else "Typical: about 60")) }
        ?: missing.add("Sleeping heart rate: no nights recorded yet.")
    input.nightDip?.let { heart.add(AgeFactor("dip", "Night-time dip", it * 100, "%", m.dipYears(it), 1.0,
        "Heart rate asleep vs awake; under 10% is a warning sign")) }

    val rhythm = ArrayList<AgeFactor>()
    input.steps?.let { val w = if (measured) 0.55 else 0.75
        rhythm.add(AgeFactor("steps", "Steps", it, "a day", m.stepsYears(it) * w, w, "Against 7,000 a day, typical for adults")) }
    input.sleepRegularity?.let { rhythm.add(AgeFactor("sri", "Sleep regularity", it, "/100", m.sriYears(it) * 0.85, 0.85,
        "Asleep or awake at the same clock times each day; typical is about 61")) }
        ?: missing.add("Sleep regularity: needs a week or more of nights.")
    input.sleepHours?.let { rhythm.add(AgeFactor("sleep", "Sleep length", it, "h a night", m.sleepYears(it) * 0.4, 0.4,
        "5.5 to 9 hours measured adds nothing either way")) }

    fun system(key: String, name: String, cap: Double, fs: List<AgeFactor>) =
        SystemAge(key, name, fs.sumOf { it.years }.coerceIn(-cap, cap), cap, fs)
    val systems = listOf(
        system("fitness", "Fitness", m.CAP_FITNESS, fitness),
        system("heart", "Heart", m.CAP_HEART, heart),
        system("rhythm", "Daily rhythm", m.CAP_RHYTHM, rhythm),
    ).filter { it.factors.isNotEmpty() }
    if (systems.size < 2) return null
    val offset = m.SHRINK * systems.sumOf { it.years }
    // How sure: a measured VO2max from 3 or more sessions narrows it most; under 3 weeks of data widens it.
    val band = (when { measured && input.vo2Sessions >= 3 -> 2.5; measured -> 3.5; else -> 4.5 }) + (if (input.days < 21) 1.0 else 0.0)
    return HealthAge(input.age, max(18.0, age + offset), offset, band, systems,
        input.vo2max?.takeIf { measured }?.let { m.fitnessAge(it, input.sex) }, emptyList(), missing)
}

/**
 * How far heart rate falls at night: for each night with 3 h or more asleep, 1 - (mean asleep) / (mean awake and worn
 * between 9:00 and 21:00 the day before). The median over nights, or null with fewer than 5.
 */
fun nightDip(minutes: List<MinuteSample>, zone: ZoneId): Double? {
    val byDay = HashMap<LocalDate, Pair<DoubleArray, IntArray>>()
    val asleep = HashMap<LocalDate, Pair<DoubleArray, IntArray>>()
    for (m in minutes) {
        val hr = m.hr ?: continue
        if (hr !in 30..220) continue
        val t = java.time.Instant.ofEpochSecond(m.ts).atZone(zone)
        if (m.state in sleepStates) {
            // A night belongs to the day it started on: after noon, that day; before noon, the day before.
            val d = if (t.hour >= 12) t.toLocalDate() else t.toLocalDate().minusDays(1)
            val a = asleep.getOrPut(d) { DoubleArray(1) to IntArray(1) }; a.first[0] += hr; a.second[0]++
        } else if (m.state !in noDataStates && t.hour in 9..20) {
            val a = byDay.getOrPut(t.toLocalDate()) { DoubleArray(1) to IntArray(1) }; a.first[0] += hr; a.second[0]++
        }
    }
    val dips = asleep.mapNotNull { (d, s) ->
        val day = byDay[d] ?: return@mapNotNull null
        if (s.second[0] < 180 || day.second[0] < 240) return@mapNotNull null
        1 - (s.first[0] / s.second[0]) / (day.first[0] / day.second[0])
    }
    return if (dips.size < 5) null else rounded(median(dips.toDoubleArray()), 3)
}

/** [HealthAge] as a short line for logs and the AI: "health age 28.4 (22 + 6.4, ± 2.5)". */
fun HealthAge.summary(): String =
    "health age ${"%.1f".format(healthAge)} ($age ${if (offset >= 0) "+" else "−"} ${"%.1f".format(abs(offset))}, ± ${"%.1f".format(band)})"

