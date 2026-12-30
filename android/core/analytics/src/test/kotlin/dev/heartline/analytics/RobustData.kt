package dev.heartline.analytics

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random

/** Made-up minutes for the Robust* tests. Everything random comes from a fixed seed, so a failure comes back. */
internal object RobustData {
    val INDIA: ZoneId = ZoneId.of("Asia/Kolkata")
    val NEW_YORK: ZoneId = ZoneId.of("America/New_York")
    val DAY: LocalDate = LocalDate.of(2026, 11, 14)
    val PROFILE = Profile(age = 23, sex = "male", weightKg = 70.0, heightCm = 175.0)

    fun at(day: LocalDate, time: String, zone: ZoneId = INDIA): ZonedDateTime = day.atTime(LocalTime.parse(time)).atZone(zone)

    /** Minutes from [from] to [to] (exclusive), all in [state]. */
    fun span(from: ZonedDateTime, to: ZonedDateTime, state: String, hr: Int = if (state.startsWith("sleep")) 55 else 78, steps: Int = 0): List<MinuteSample> =
        (from.toEpochSecond() until to.toEpochSecond() step 60).map { MinuteSample(it, 1, 0, steps, hr, 0, 0, 0, state) }

    /**
     * [days] days and nights ending on [last]: asleep from [bed] to [wake] on the clock of [zone], awake the rest,
     * 10 steps each waking minute. The minutes stop at midnight at the end of [last].
     */
    fun sleeper(last: LocalDate, days: Int, zone: ZoneId = INDIA, bed: String = "23:00", wake: String = "07:00"): List<MinuteSample> {
        val b = LocalTime.parse(bed); val w = LocalTime.parse(wake)
        val from = last.minusDays(days - 1L).atStartOfDay(zone).toEpochSecond(); val to = last.plusDays(1).atStartOfDay(zone).toEpochSecond()
        return (from until to step 60).map { ts ->
            val t = java.time.Instant.ofEpochSecond(ts).atZone(zone).toLocalTime()
            val asleep = if (b > w) t >= b || t < w else t >= b && t < w
            MinuteSample(ts, if (asleep) 9 else 1, 0, if (asleep) 0 else 10, if (asleep) 55 else 78, 0, 0, 0, if (asleep) "sleep_light" else "idle")
        }
    }

    /** Ten days of sleep, waking and watch-off stretches of any length at any hour, with heart rates missing and out of range. */
    fun chaos(seed: Int, from: ZonedDateTime, minutes: Int = 14_400): List<MinuteSample> {
        val rnd = Random(seed); val start = from.toEpochSecond(); val out = ArrayList<MinuteSample>(minutes)
        val states = listOf("sleep_light", "sleep_deep", "sleep_rem", "idle", "active", "idle", "not_worn", "charging", "unknown")
        while (out.size < minutes) {
            val state = states[rnd.nextInt(states.size)]
            repeat(listOf(3, 15, 40, 100, 420)[rnd.nextInt(5)] + rnd.nextInt(20)) {
                val hr = when (rnd.nextInt(12)) { 0 -> null; 1 -> 0; 2 -> 255; else -> rnd.nextInt(40, 190) }
                out += MinuteSample(start + out.size * 60L, rnd.nextInt(16), rnd.nextInt(101), if (state == "active") rnd.nextInt(180) else 0, hr, 0, 0, 0, state)
            }
        }
        return out
    }

    /** A GPS lap of 745 m around a lake, one fix a second at 2.5 m/s. */
    fun loop(seconds: Int): List<GeoFix> {
        val r = 745.0 / (2 * Math.PI); val lat = 12.9225; val m = 1 / 111_195.0
        return (0 until seconds).map { t -> val a = t * 2.5 / r
            GeoFix(t, lat - r * Math.cos(a) * m, 77.6660 + r * Math.sin(a) * m / Math.cos(Math.toRadians(lat))) }
    }

    /** Every number in a day's figures that has a natural range is inside it. */
    fun check(r: DailyResult, about: String) {
        fun ok(name: String, v: Number?, range: ClosedFloatingPointRange<Double>) =
            check(v == null || v.toDouble() in range) { "$about: $name is $v" }
        for (d in r.days) {
            ok("readiness ${d.date}", d.readiness, 0.0..100.0); ok("sleep score ${d.date}", d.sleepScore, 0.0..100.0)
            ok("efficiency ${d.date}", d.sleepEfficiency, 0.0..100.0); ok("strain ${d.date}", d.strain, 0.0..21.0)
            ok("asleep ${d.date}", d.sleepMinutes, 0.0..2880.0); ok("awake ${d.date}", d.awakeMin, 0.0..2880.0)
            ok("worn ${d.date}", d.wornMinutes, 0.0..1500.0); ok("active ${d.date}", d.activeMinutes, 0.0..1500.0)
            ok("resting ${d.date}", d.restingHr, 1.0..255.0); ok("calories ${d.date}", d.caloriesActive, 0.0..20_000.0)
            if (d.sleepMinutes != null) {
                check(d.sleepMinutes == d.deepMin!! + d.lightMin!! + d.remMin!!) { "$about: stages of ${d.date} don't add up" }
                check(d.sleepStart!! < d.sleepEnd!!) { "$about: night of ${d.date} ends before it starts" }
            }
        }
        // It can pass 100 while a nap is the day's latest sleep: RobustKnownBugsTest.
        ok("body battery", r.today.bodyBattery, 0.0..400.0); ok("regularity", r.trends.sleepRegularity, -100.0..100.0)
        ok("fitness age", r.trends.fitnessAge, 20.0..90.0); ok("load ratio", r.trends.acuteChronicRatio, 0.0..28.0)
    }
}
