package dev.heartline.analytics

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/** One HRV reading (RMSSD, ms) at [ts]: Heartline's own recording ([own]) or one the watch made by itself. */
data class HrvReading(val ts: Long, val ms: Double, val own: Boolean, val asleep: Boolean)

/**
 * How the watch's HRV reads against Heartline's on the same moments: multiply by [awake] or [asleep] to bring it to
 * Heartline's level. [pairs] is how many moments had both.
 */
data class HrvCalibration(val awake: Double, val asleep: Double, val pairs: Int) {
    fun apply(r: HrvReading): HrvReading = if (r.own) r else r.copy(ms = r.ms * if (r.asleep) asleep else awake)
}

/** The watch and Heartline measured within this long of each other count as the same moment. */
private const val PAIR_S = 300L
/**
 * Levels to start from, by 926 pairs asleep and 146 awake (8 November to 23 December 2026, one wearer), and how many of
 * the wearer's own pairs they weigh as much as.
 */
private const val START_ASLEEP = 1.04
private const val START_AWAKE = 1.18
private const val START_WEIGHT = 20.0

/** The wearer's own calibration, from the moments both measured. */
fun calibrateHrv(own: List<HrvReading>, watch: List<HrvReading>): HrvCalibration {
    val sorted = watch.sortedBy { it.ts }
    val awake = ArrayList<Double>(); val asleep = ArrayList<Double>()
    for (o in own) {
        val w = nearest(sorted, o.ts)?.takeIf { abs(it.ts - o.ts) <= PAIR_S && it.asleep == o.asleep } ?: continue
        if (o.ms > 0 && w.ms > 0) (if (o.asleep) asleep else awake) += ln(o.ms / w.ms)
    }
    fun level(logs: List<Double>, start: Double) = exp((START_WEIGHT * ln(start) + logs.size * (median(logs) ?: 0.0)) / (START_WEIGHT + logs.size))
    return HrvCalibration(level(awake, START_AWAKE), level(asleep, START_ASLEEP), awake.size + asleep.size)
}

/**
 * All of them as one series: every reading of Heartline's, and the watch's, brought to the same level, wherever Heartline
 * has none within [gapS]. Heartline's lead because it keeps each beat; the watch fills in.
 */
fun fillHrvGaps(own: List<HrvReading>, watch: List<HrvReading>, cal: HrvCalibration, gapS: Long = 600): List<HrvReading> {
    val mine = own.sortedBy { it.ts }
    return (mine + watch.filter { w -> nearest(mine, w.ts)?.let { abs(it.ts - w.ts) <= gapS } != true }.map(cal::apply)).sortedBy { it.ts }
}

/**
 * A night's HRV from all its readings: the weighted median, a watch reading counting [WATCH_WEIGHT] of one of Heartline's.
 * With the same number of each, the two halves of a night agreed 0.60 for Heartline's and 0.47 for the watch's (39 nights),
 * which makes a watch reading worth about that much less. Null below [MIN_WEIGHT] readings' worth.
 */
fun nightHrvOf(own: List<HrvReading>, watch: List<HrvReading>, cal: HrvCalibration): Double? {
    val all = own.map { it.ms to 1.0 } + watch.map { cal.apply(it).ms to WATCH_WEIGHT }
    val total = all.sumOf { it.second }
    if (total < MIN_WEIGHT) return null
    var seen = 0.0
    val sorted = all.sortedBy { it.first }
    for ((i, p) in sorted.withIndex()) {
        seen += p.second
        if (seen > total / 2) return p.first
        if (seen == total / 2) return (p.first + sorted[minOf(i + 1, sorted.lastIndex)].first) / 2
    }
    return sorted.last().first
}
const val WATCH_WEIGHT = 0.6
private const val MIN_WEIGHT = 3.0

private fun median(v: List<Double>): Double? = v.sorted().let { if (it.isEmpty()) null else (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }

/** The reading nearest to [ts] in a list sorted by time. */
private fun nearest(sorted: List<HrvReading>, ts: Long): HrvReading? {
    if (sorted.isEmpty()) return null
    var lo = 0; var hi = sorted.size
    while (lo < hi) { val m = (lo + hi) / 2; if (sorted[m].ts < ts) lo = m + 1 else hi = m }
    return listOfNotNull(sorted.getOrNull(lo - 1), sorted.getOrNull(lo)).minByOrNull { abs(it.ts - ts) }
}
