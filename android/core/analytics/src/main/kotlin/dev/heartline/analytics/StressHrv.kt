package dev.heartline.analytics

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/**
 * The HRV (RMSSD, ms) behind one of the watch's stress scores.
 *
 * The watch measures HRV about every five minutes and stores only a stress score made from it. Its own debug log
 * (history type 0x07, 22 December 2026, 22:33 to 02:52 IST) prints both: `hrv=26.500248,stress=57`. All 58 pairs fit
 * `stress = 166.24 - 33.35 ln(hrv)` to the rounding. While it thinks the wearer is asleep it stores
 * `(stress - 10) * 0.625` instead (4 pairs, exact). So a score turns back into the HRV it came from.
 *
 * Checked against Heartline's own RMSSD within 5 minutes, 11 November to 22 December 2026: asleep, 921 samples, median
 * 65.5 against 68.1 ms, rank correlation 0.61, and 0.73 between the medians of 39 nights; awake, 152 samples, median
 * 40.8 against 48.2 ms, 0.67. It follows RMSSD and not SDNN (0.19 asleep). A stored score is often the mean of two
 * readings, so treat one value as rough and a night or an hour as good.
 */
fun rmssdFromStress(stress: Double, asleep: Boolean): Double? {
    if (stress <= 0 || stress > 100) return null
    // Asleep the score can't pass 56; a higher one was made while the watch thought the wearer awake.
    val awake = if (asleep && stress <= SLEEP_MAX) stress / SLEEP_SCALE + SLEEP_FROM else stress
    return exp((STRESS_AT_1MS - awake) / STRESS_PER_LN)
}

/**
 * Whether a stress score was made on the watch's sleep scale. It uses that only between its own "fell asleep" and "woke
 * up" ([live] sleep), not whenever its minute labels later say sleep: on the evening of 24 November 2026 the labels had a
 * nap from 21:45, the watch announced sleep at 00:14, and the 25 scores before that read 26 ms on the sleep scale and
 * 61 ms on the other, with Heartline's own checks at 63. Of 877 pairs in live sleep the sleep scale is 11.5% off
 * (median) and the other 45%; awake by the labels but in live sleep, the ordinary scale fits (15 of 15).
 *
 * [live] is null when the watch's announcements for that time weren't kept; then the labels decide. When the labels
 * say sleep and the watch hadn't announced it, it is the scale nearer to [usual], the wearer's usual sleeping HRV.
 */
fun onSleepScale(stress: Double, labelledAsleep: Boolean, live: Boolean?, usual: Double?): Boolean = when {
    !labelledAsleep || stress > SLEEP_MAX -> false
    live == null || live -> true
    usual == null || usual <= 0 -> false
    else -> {
        fun off(asleep: Boolean) = rmssdFromStress(stress, asleep)?.let { abs(ln(it / usual)) } ?: Double.MAX_VALUE
        off(true) < off(false)
    }
}

private const val STRESS_AT_1MS = 166.238
private const val STRESS_PER_LN = 33.3504
private const val SLEEP_FROM = 10.0
private const val SLEEP_SCALE = 0.625
private const val SLEEP_MAX = (100 - SLEEP_FROM) * SLEEP_SCALE
