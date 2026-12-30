package dev.heartline.analytics

import dev.heartline.analytics.RobustData.DAY
import dev.heartline.analytics.RobustData.INDIA
import dev.heartline.analytics.RobustData.PROFILE
import dev.heartline.analytics.RobustData.at
import dev.heartline.analytics.RobustData.chaos
import dev.heartline.analytics.RobustData.loop
import dev.heartline.analytics.RobustData.sleeper
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.*

/**
 * The same data in another order, twice over, or late. Only the minutes and a recording's own samples are promised in
 * time order (the database and the sensor clock see to it); everything else has to give the same answer in any order.
 */
class RobustOrderTest {
    @Test fun dailyFiguresDoNotDependOnTheOrderOfReadings() {
        val rnd = Random(1); val m = sleeper(DAY, 30); val now = at(DAY, "20:00"); val from = m.first().ts
        val types = listOf("spo2", "stress", "pai", "hrv_sleep", DAY_HRV_SAMPLE, "resting_hr")
        val health = (0 until 3000).map { HealthValue(types[rnd.nextInt(types.size)], from + it * 850L + rnd.nextInt(800), rnd.nextInt(40, 90).toDouble()) }
        val checks = (0 until 60).map { CheckSummary(from + it * 43_000.0, rnd.nextInt(20, 80).toDouble(), 60.0, rhythmStatus = if (it == 59) "possible_af" else "regular") }
        val expected = computeDaily(m, health, checks, PROFILE, 28, now)
        assertTrue(expected.alerts.any { it.title.startsWith("Irregular rhythm") })
        repeat(5) { assertEquals(expected, computeDaily(m, health.shuffled(rnd), checks.shuffled(rnd), PROFILE, 28, now)) }
        assertEquals(healthByDay(health, zone = INDIA), healthByDay(health.shuffled(rnd), zone = INDIA))
    }

    @Test fun minutesFromAnotherYearDoNotReachTodaysFigures() {
        // A watch that restarts can hand over minutes from 1970 or from a clock set wrong, before or after the real ones.
        val m = sleeper(DAY, 30); val now = at(DAY, "23:00")
        val expected = computeDaily(m, emptyList(), emptyList(), PROFILE, 28, now)
        val old = (0 until 300).map { m[0].copy(ts = 60L * it, state = "sleep_light") }
        val future = (0 until 300).map { m[0].copy(ts = now.toEpochSecond() + 400 * 86_400L + it * 60, state = "sleep_light") }
        assertEquals(expected.days, computeDaily(old + m, emptyList(), emptyList(), PROFILE, 28, now).days)
        assertEquals(expected.today, computeDaily(m + future, emptyList(), emptyList(), PROFILE, 28, now).today)
    }

    @Test fun overnightReadingsSortThemselves() {
        val rnd = Random(2); val t0 = at(DAY, "01:00").toEpochSecond()
        val readings = (0 until 300).map { Spo2Reading(t0 + it * 60, if (it in 100..130) 82.0 else 96.0 + it % 3, if (it % 9 == 0) 20 else 60) }
        val moved = setOf((t0 + 100 * 60) / 60, (t0 + 131 * 60) / 60)
        val c = cleanSpo2(readings, moved)
        assertEquals(31, c.shifted.size)
        assertEquals(c, cleanSpo2(readings.shuffled(rnd), moved))
        assertEquals(readings.size, c.kept.size + c.setAside.size)
        val night = chaos(3, at(DAY, "00:00"), 480)
        val poses = (0 until 30).map { WristPose(night.first().ts + it * 900L, if (it % 2 == 0) 1.0 else 0.0, 0.0, if (it % 2 == 0) 0.0 else 1.0) }
        val move = sleepMovement(night, night.first().ts, night.last().ts, poses)
        assertEquals(move, sleepMovement(night.shuffled(rnd), night.first().ts, night.last().ts, poses))
        assertEquals(movedMinutes(night), movedMinutes(night.shuffled(rnd)))
        assertEquals(sleepHabitOf(night, INDIA), sleepHabitOf(night.shuffled(rnd), INDIA))
        assertEquals(sleepRegularity(night), sleepRegularity(night.shuffled(rnd)))
    }

    @Test fun tracksWithFixesOutOfOrderOrTwiceGiveTheSameLaps() {
        val rnd = Random(4); val track = loop(1530); val line = assertNotNull(findLapLine(track))
        assertEquals(6, line.passes.size)
        assertEquals(line, findLapLine(track.shuffled(rnd)))
        assertEquals(line, findLapLine(track + track))
        val metres = trackMetresPerSecond(track, 1530)
        assertContentEquals(metres, trackMetresPerSecond((track + track).shuffled(rnd), 1530))
        assertEquals(1529 * 2.5, metres.filter { it.isFinite() }.sum(), 15.0)
        val speed = (0 until 1530).map { it to 2.5 }
        assertEquals(speedDistance(speed), speedDistance(speed.shuffled(rnd)))
        val points = (0 until 500).map { it * 3 to it.toDouble() }
        assertContentEquals(perSecond(points, 1500), perSecond(points.shuffled(rnd), 1500))
        assertEquals(10, perSecond(listOf(-20 to 1.0, 900 to 2.0, 4 to 3.0), 10).size)
    }

    @Test fun captureHeartRateSortsItselfAndCountsASecondOnce() {
        val rec = SyntheticPpg(seconds = 300.0).recording(); val rnd = Random(5)
        val hr = (0 until 300).map { rec.start + it to 90 + it % 50 }
        val c = analyzeCapture(rec, hr, PROFILE, "c", hrRest = 60.0)
        assertEquals(c.copy(notes = emptyList()), analyzeCapture(rec, hr.shuffled(rnd), PROFILE, "c", hrRest = 60.0).copy(notes = emptyList()))
        assertEquals(c.copy(notes = emptyList()), analyzeCapture(rec, hr + hr, PROFILE, "c", hrRest = 60.0).copy(notes = emptyList()))
        assertTrue(c.hrSeconds.values.sum() <= 300)
    }

    @Test fun packetsArrivingInBurstsAndOutOfOrderKeepAForwardClock() {
        val rnd = Random(6)
        repeat(300) { round ->
            val n = rnd.nextInt(4, 600)
            // 25 Hz samples delivered in bursts of ten with up to 0.6 s of delay, some bursts overtaking others.
            val arrival = DoubleArray(n) { 1000 + it * .04 + (it / 10 * 7919 % 13) * .05 }
            val t = retime(arrival)
            assertEquals(0.0, t.first())
            for (i in 1 until n) assertTrue(t[i] >= t[i - 1], "round $round: sample $i goes back in time")
            assertEquals(arrival.max() - arrival.first(), t.last(), 1e-6)
        }
    }

    @Test fun swappedMotionSamplesDoNotChangeAHeartCheck() {
        val rec = SyntheticPpg(seconds = 60.0).recording(); val rnd = Random(7)
        val swapped = rec.accT.copyOf().also { a -> repeat(100) { val i = rnd.nextInt(a.size - 1); val x = a[i]; a[i] = a[i + 1]; a[i + 1] = x } }
        val whole = analyzeSession(rec, "a"); val s = analyzeSession(rec.copy(accT = swapped), "a")
        assertEquals(whole.hrBpm, s.hrBpm); assertTrue(abs(whole.hrv.rmssdMs!! - s.hrv.rmssdMs!!) < 1)
    }
}
