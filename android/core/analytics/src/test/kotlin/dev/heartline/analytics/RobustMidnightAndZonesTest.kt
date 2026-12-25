package dev.heartline.analytics

import dev.heartline.analytics.RobustData.DAY
import dev.heartline.analytics.RobustData.INDIA
import dev.heartline.analytics.RobustData.NEW_YORK
import dev.heartline.analytics.RobustData.PROFILE
import dev.heartline.analytics.RobustData.at
import dev.heartline.analytics.RobustData.chaos
import dev.heartline.analytics.RobustData.sleeper
import dev.heartline.analytics.RobustData.span
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.*

/** Days that begin and end at midnight, in time zones that aren't India's, and on days the clocks change. */
class RobustMidnightAndZonesTest {
    private fun daily(m: List<MinuteSample>, days: Int, zone: ZoneId, health: List<HealthValue> = emptyList()) =
        computeDaily(m, health, emptyList(), PROFILE, days, Instant.ofEpochSecond(m.last().ts).atZone(zone))

    @Test fun theMinuteBeforeMidnightAndTheMinuteAfterAreDifferentDays() {
        val m = span(at(DAY, "23:50"), at(DAY.plusDays(1), "00:20"), "active", steps = 100)
        val days = daily(m, 2, INDIA).days
        assertEquals(listOf(1000, 2000), days.map { it.steps }); assertEquals(listOf(10, 20), days.map { it.wornMinutes })
        val midnight = DAY.plusDays(1).atStartOfDay(INDIA).toEpochSecond()
        val by = healthByDay(listOf(HealthValue("stress", midnight - 1, 20.0), HealthValue("stress", midnight, 60.0)), zone = INDIA)
        assertEquals(mapOf(DAY to 20.0, DAY.plusDays(1) to 60.0), by["stress"])
        // PAI is a running count: the last value before midnight is that day's, whatever came in after it.
        assertEquals(mapOf(DAY to 40.0, DAY.plusDays(1) to 1.0), healthByDay(listOf(HealthValue("pai", midnight, 1.0), HealthValue("pai", midnight - 1, 40.0), HealthValue("pai", midnight - 600, 38.0)), zone = INDIA)["pai"])
    }

    @Test fun todayRollsOverAtMidnightAndLastNightStaysLastNight() {
        val m = sleeper(DAY, 10)
        val before = computeDaily(m, emptyList(), emptyList(), PROFILE, 7, at(DAY, "23:59"))
        val after = computeDaily(m, emptyList(), emptyList(), PROFILE, 7, at(DAY.plusDays(1), "00:00"))
        assertEquals(DAY.toString(), before.days.last().date); assertEquals(480, before.days.last().sleepMinutes)
        assertEquals(DAY.plusDays(1).toString(), after.days.last().date)
        assertEquals(before.days.last(), after.days[after.days.size - 2])
        assertEquals(DAY.toString(), after.today.lastReadiness!!.date)
    }

    @Test fun aNightBelongsToTheMorningItEndsOnWhereverMidnightFalls() {
        // Eight hours asleep starting at each half hour from 18:30 to 05:30.
        for (half in 0..22) {
            val bed = at(DAY, "18:30").plusMinutes(30L * half); val wake = bed.plusHours(8)
            val m = span(bed.minusHours(3), bed, "idle") + span(bed, wake, "sleep_light") + span(wake, wake.plusHours(3), "idle")
            val days = daily(m, 3, INDIA).days
            val night = days.single { it.sleepMinutes != null }
            assertEquals(480, night.sleepMinutes, "bed at $bed"); assertEquals(DAY.plusDays(1).toString(), night.date, "bed at $bed")
            assertEquals(bed.toEpochSecond(), night.sleepStart); assertTrue(days.all { it.naps.isEmpty() }, "bed at $bed")
        }
    }

    @Test fun everyMinuteCountsOnceInEveryZone() {
        val m = sleeper(DAY, 12)
        for (zone in listOf("Asia/Kolkata", "America/New_York", "Asia/Kathmandu", "Australia/Lord_Howe", "Pacific/Kiritimati", "Pacific/Pago_Pago", "UTC").map(ZoneId::of)) {
            val days = daily(m, 20, zone).days
            assertEquals(m.sumOf { it.steps }, days.sumOf { it.steps ?: 0 }, "$zone steps"); assertEquals(m.size, days.sumOf { it.wornMinutes ?: 0 }, "$zone worn")
            // Flown to another zone, last week's nights fall in the day there, but each is still shown once and whole.
            val shown = days.sumOf { (it.sleepMinutes ?: 0) + it.naps.sumOf { n -> n.asleepMin } }
            assertEquals(m.count { it.state in sleepStates }, shown, "$zone sleep")
        }
    }

    @Test fun nightsStayWholeWhenTheClocksChange() {
        // New York: 23-hour day on 8 March, 25-hour day on 1 November 2026. Asleep 23:00 to 07:00 on the clock.
        for ((change, asleep, length) in listOf(Triple(LocalDate.of(2026, 3, 8), 420, 1380), Triple(LocalDate.of(2026, 11, 1), 540, 1500))) {
            val days = daily(sleeper(change.plusDays(3), 10, NEW_YORK), 8, NEW_YORK).days.associateBy { it.date }
            for (i in -3L..2L) {
                val d = days.getValue(change.plusDays(i).toString())
                assertEquals(if (i == 0L) asleep else 480, d.sleepMinutes, d.date); assertEquals(100.0, d.sleepEfficiency)
                assertEquals(if (i == 0L) length else 1440, d.wornMinutes, d.date); assertTrue(d.naps.isEmpty())
            }
        }
        // Lord Howe's clocks move by half an hour.
        val zone = ZoneId.of("Australia/Lord_Howe"); val change = LocalDate.of(2026, 10, 4)
        assertEquals(listOf(480, 450, 480), daily(sleeper(change.plusDays(1), 6, zone), 3, zone).days.map { it.sleepMinutes })
    }

    @Test fun theNightTimeDipCrossesMidnight() {
        for (zone in listOf(INDIA, NEW_YORK, ZoneId.of("Asia/Kathmandu"))) {
            // 55 asleep against 78 awake, whether bed is before midnight or after it.
            assertEquals(1 - 55.0 / 78, nightDip(sleeper(DAY, 10, zone), zone)!!, .001); assertEquals(1 - 55.0 / 78, nightDip(sleeper(DAY, 10, zone, "01:30", "08:30"), zone)!!, .001)
        }
        assertNull(nightDip(sleeper(DAY, 4), INDIA))
    }

    @Test fun usualSleepHoursWrapPastMidnightAndFollowTheZone() {
        val m = sleeper(DAY, 14)
        assertTrue(sleepHabitOf(m, INDIA).let { it.covers(23 * 60) && it.covers(0) && it.covers(6 * 60 + 59) && !it.covers(15 * 60) })
        // 23:00 to 07:00 in India is 12:30 to 20:30 in New York in November.
        assertTrue(sleepHabitOf(m, NEW_YORK).let { it.covers(13 * 60) && it.covers(20 * 60) && !it.covers(3 * 60) })
        assertEquals(100.0, sleepRegularity(m))
    }

    @Test fun anySleepAtAnyHourGivesFiguresInRange() {
        for (seed in 1..150) for (zone in listOf(INDIA, NEW_YORK)) {
            val from = LocalDate.of(2026, if (seed % 2 == 0) 3 else 10, if (seed % 2 == 0) 2 else 26).atStartOfDay(zone)
            val m = chaos(seed, from)
            val r = computeDaily(m, emptyList(), emptyList(), PROFILE, 14, Instant.ofEpochSecond(m.last().ts).atZone(zone), workouts = listOf(m[100].ts to m[400].ts))
            RobustData.check(r, "seed $seed in $zone")
            assertEquals(m.sumOf { it.steps }, r.days.sumOf { it.steps ?: 0 }, "seed $seed")
        }
    }

    @Test fun aSleepIsNeverTwoNightsWithoutAClockChange() {
        for (seed in 1..150) {
            val m = chaos(seed, at(DAY, "00:00")); val blocks = sleepBlocks(m); val habit = sleepHabitOf(m, INDIA)
            val nights = (-1L..12L).flatMap { nightFor(blocks, DAY.plusDays(it), null, INDIA, habit).parts }
            assertEquals(nights.size, nights.map { it.start }.toSet().size, "seed $seed")
        }
    }
}
