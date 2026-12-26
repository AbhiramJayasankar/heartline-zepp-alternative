package dev.heartline.app.health

import dev.heartline.app.NightSpan
import dev.heartline.analytics.Nap
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Sleep in a day, naps included. The night (and its score, stages and regularity) stays the night; what a body needs is
 * counted over the whole day, so a nap after a short night pays some of it back. The 7 hours are the least most adults
 * need (AASM/SRS consensus, Watson et al. 2015), the line the Sleep page already draws.
 */
object SleepTotals {
    const val NEED_MIN = 7 * 60

    /** Minutes asleep in [n]'s day: the night that ended that morning and the naps that started that day; null with neither. */
    fun dayMin(n: NightSpan): Int? = if (n.asleepMin == null && n.naps == 0) null else (n.asleepMin ?: 0) + n.napMin

    /** Over [days] days: minutes above (+) or below (-) [NEED_MIN] a day, naps included, and how much of it naps made up. */
    data class Balance(val minutes: Int, val days: Int, val napMin: Int)

    /**
     * The balance over the last [days] calendar days that have sleep recorded (days without any are left out rather
     * than counted as none: the watch may have been off). Null with fewer than three such days.
     */
    fun balance(nights: List<NightSpan>, days: Int = 7): Balance? {
        val recent = nights.sortedBy { it.date }.takeLast(days).filter { dayMin(it) != null && !it.ongoing }
        if (recent.size < 3) return null
        return Balance(recent.sumOf { dayMin(it)!! - NEED_MIN }, recent.size, recent.sumOf { it.napMin })
    }

    /**
     * What is worth saying about a nap: asleep an hour or more (deep sleep and a groggy wake become likely, and it eats
     * into the night's sleep pressure), or ending within 4 hours of the usual bedtime, which tends to push the night
     * later (Dhand & Sohal 2006; Mantua & Spencer 2017). [usualBed] is the usual bedtime in hours from midnight of the
     * next day (-1.5 = 22:30), as the Sleep page's chart measures it; null leaves the timing out.
     */
    fun napNote(nap: Nap, usualBed: Double?, zone: ZoneId = ZoneId.systemDefault()): String? {
        val end = Instant.ofEpochSecond(nap.end).atZone(zone)
        val endH = end.hour + end.minute / 60.0
        // the evening's bedtime on the nap's own clock: 22:30 is 22.5, 00:30 is 24.5
        val before = usualBed?.let { 24 + it - endH }
        val late = before != null && before in 0.0..4.0
        val long = nap.asleepMin >= 60
        return when {
            long && late -> "A long nap this late (${hm(nap.asleepMin)}, ending ${hoursText(before!!)} before your usual bedtime) can make it harder to fall asleep tonight."
            late -> "It ended ${hoursText(before!!)} before your usual bedtime; naps this late can push the night back."
            long -> "Over an hour asleep: it can leave you groggy for a while and make tonight's sleep come later. 20 to 30 minutes gives most of the lift."
            else -> null
        }
    }

    /** The usual (median) bedtime in hours from midnight of the morning after (-1.5 = 22:30); null without nights. */
    fun usualBedtime(nights: List<NightSpan>, zone: ZoneId = ZoneId.systemDefault()): Double? {
        val s = nights.mapNotNull { n -> n.start?.let { (it - n.date.atStartOfDay(zone).toEpochSecond()) / 3600.0 } }.sorted()
        if (s.isEmpty()) return null
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    private fun hm(min: Int) = if (min >= 60) "${min / 60} h ${min % 60} min" else "$min min"

    private fun hoursText(h: Double): String {
        val m = (h * 60).roundToInt()
        return if (m < 60) "$m min" else if (m % 60 == 0) "${m / 60} h" else "${m / 60} h ${m % 60} min"
    }
}
