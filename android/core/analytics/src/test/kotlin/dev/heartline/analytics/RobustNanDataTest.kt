package dev.heartline.analytics

import dev.heartline.analytics.RobustData.DAY
import dev.heartline.analytics.RobustData.PROFILE
import dev.heartline.analytics.RobustData.at
import dev.heartline.analytics.RobustData.sleeper
import kotlin.random.Random
import kotlin.test.*

/**
 * NaN and infinite values. A bad value should be left out or make its own figure missing; it must not throw or turn
 * into a believable number. Where it does today, the test is in [RobustKnownBugsTest].
 */
class RobustNanDataTest {
    private val nan = Double.NaN
    private val rec = SyntheticPpg(seconds = 60.0).recording()

    @Test fun brokenPulseSamplesGiveNoHeartRateRatherThanAWrongOne() {
        assertEquals(64.0, analyzeSession(rec, "whole").hrBpm!!, 1.0)
        for (bad in listOf(nan, Double.POSITIVE_INFINITY)) {
            val s = analyzeSession(rec.copy(ppg = rec.ppg.copyOf().also { it[700] = bad }), "bad")
            assertNull(s.hrBpm); assertNull(s.hrv.rmssdMs); assertEquals("insufficient_data", s.rhythm.status)
        }
        assertNull(analyzeSession(rec.copy(ppg = DoubleArray(rec.ppg.size) { nan }), "all").hrBpm)
        assertNull(analyzeSession(rec.copy(ppg = DoubleArray(rec.ppg.size) { 27_000.0 }), "flat").hrBpm)
    }

    @Test fun brokenMotionSamplesDoNotMoveTheHeartRate() {
        val rnd = Random(1)
        val acc = Array(rec.acc.size) { rec.acc[it].copyOf() }.also { a -> repeat(20) { a[rnd.nextInt(a.size)][rnd.nextInt(3)] = Float.NaN } }
        val s = analyzeSession(rec.copy(acc = acc), "bad motion")
        assertEquals(analyzeSession(rec, "whole").hrBpm!!, s.hrBpm!!, 1.0)
    }

    @Test fun capturesLeaveOutBrokenMotionPulseAndHeartRateSamples() {
        val s = SyntheticPpg(seconds = 300.0, moving = listOf(100.0..200.0), swingG = .5).recording()
        val hr = (0 until 300).map { s.start + it to 100 + it % 20 }
        val gyro = Array(s.acc.size) { floatArrayOf(s.acc[it][0] * 100, s.acc[it][1] * 100, 1f) }
        val whole = s.copy(gyroT = s.accT, gyro = gyro)
        val good = analyzeCapture(whole, hr, PROFILE, "good", hrRest = 60.0)
        val rnd = Random(2)
        fun broken(x: Array<FloatArray>) = Array(x.size) { x[it].copyOf() }.also { a -> repeat(50) { a[rnd.nextInt(a.size)][rnd.nextInt(3)] = if (rnd.nextBoolean()) Float.NaN else Float.NEGATIVE_INFINITY } }
        val bad = analyzeCapture(whole.copy(acc = broken(s.acc), gyro = broken(gyro), ppg = s.ppg.copyOf().also { p -> repeat(50) { p[rnd.nextInt(p.size)] = nan } }),
            hr + listOf(nan to 100, Double.POSITIVE_INFINITY to 100, s.start + 5.5 to 0, s.start + 6.5 to 255, s.start - 100 to 180), PROFILE, "bad", hrRest = 60.0)
        assertEquals(good.avgHr, bad.avgHr); assertEquals(good.maxHr, bad.maxHr); assertEquals(good.durationS, bad.durationS)
        assertEquals(good.load!!, bad.load!!, 1e-9); assertEquals(good.zones, bad.zones)
        assertTrue(bad.motion.all { it.v.isFinite() } && bad.hr.all { it.v.isFinite() })
        assertEquals(good.steps!!.toDouble(), bad.steps!!.toDouble(), 20.0)
        // Every motion sample broken: no steps, not zero steps.
        val none = analyzeCapture(whole.copy(acc = Array(s.acc.size) { FloatArray(3) { Float.NaN } }), hr, PROFILE, "none")
        assertNull(none.steps); assertEquals(good.avgHr, none.avgHr)
        assertFailsWith<IllegalArgumentException> { analyzeCapture(whole.copy(captureDurationS = nan), hr, PROFILE, "no length") }
    }

    @Test fun missingSecondsStayMissingInRunsAndRides() {
        val n = 1300
        val cadence = DoubleArray(n) { if (it % 7 == 0) nan else if (it / 200 % 2 == 0) 160.0 else 100.0 }
        val g = assertNotNull(gaitSummary(gaitFromCadence(cadence), IntArray(n) { 120 }, cadence, DoubleArray(n) { if (it % 5 == 0) nan else 2.0 }, DoubleArray(n) { nan }))
        assertEquals(7, g.bouts.size); assertEquals(160, g.runCadence); assertEquals(100, g.walkCadence)
        assertTrue(g.bouts.all { it.strideCm == null && it.distanceM!!.isFinite() })
        assertNull(gaitSummary(gaitFromCadence(DoubleArray(n) { nan }), IntArray(n)))
        val ride = assertNotNull(rideSummary(n, DoubleArray(n) { if (it in 600..620) nan else 5.0 }, IntArray(n), DoubleArray(n) { if (it % 3 == 0) nan else 900.0 }))
        assertEquals(5.0 * (n - 21), ride.distanceM, 1e-6); assertEquals(n - 21, ride.coveredS); assertNull(ride.ridingHr); assertNull(ride.metresPerBeat)
        assertEquals(0.0, ride.climbM)
        assertNull(rideSummary(n, DoubleArray(n) { nan }, IntArray(n)))
        assertEquals(5.0, speedDistance(listOf(0 to 2.5, 1 to nan, 2 to 2.5, 3 to -1.0, 4 to Double.POSITIVE_INFINITY, 5 to 1.0)))
        assertNull(checkGpsDistance(5000, (0 until 600).map { it to nan }, emptyList(), null, StepLengths(), null))
    }

    @Test fun vo2maxFromBrokenNumbersIsNoEstimate() {
        val run = WorkoutEffort(0, "Outdoor running", 1800, 5000, 150)
        assertNotNull(vo2maxFromWorkout(run, 60.0, 190).first)
        assertNull(vo2maxFromWorkout(run, nan, 190).first)
        for (t in listOf(TreadmillEffort(0, 1200.0, nan, 1.0, 150), TreadmillEffort(0, 1200.0, 9.0, nan, 150), TreadmillEffort(0, 1200.0, Double.POSITIVE_INFINITY, 1.0, 150)))
            assertNull(vo2maxFromTreadmill(t, 60.0, 190).first, "$t")
        assertNull(captureLoad(mapOf(150 to 600), nan, 190, "male"))
    }

    @Test fun oneBrokenHealthValueLeavesReadinessAlone() {
        val m = sleeper(DAY, 30); val now = at(DAY, "23:00")
        val before = computeDaily(m, emptyList(), emptyList(), PROFILE, 28, now)
        assertNotNull(before.today.readiness)
        for (type in listOf("hrv_sleep", DAY_HRV_SAMPLE, "spo2", "stress", "pai", "temperature")) for (daysAgo in listOf(0L, 5L)) {
            val r = computeDaily(m, listOf(HealthValue(type, at(DAY.minusDays(daysAgo), "06:00").toEpochSecond(), nan)), emptyList(), PROFILE, 28, now)
            assertEquals(before.today.readiness, r.today.readiness, "$type $daysAgo days ago")
            assertEquals(before.today.sleepScore, r.today.sleepScore, type)
        }
        val checks = listOf(CheckSummary(nan, 40.0, 60.0), CheckSummary(at(DAY, "10:00").toEpochSecond().toDouble(), 40.0, 60.0, signalQuality = nan))
        assertEquals(before.today, computeDaily(m, emptyList(), checks, PROFILE, 28, now).today)
    }

    @Test fun brokenGravityIsNoPosition() {
        assertNull(gravityOf(Array(60) { floatArrayOf(0f, Float.NaN, 1f) }, 0))
        assertNull(stillGravityOf(Array(60) { floatArrayOf(0f, Float.POSITIVE_INFINITY, 1f) }, 0))
        assertNotNull(stillGravityOf(Array(60) { floatArrayOf(0f, 0f, 1f) }, 0))
    }
}
