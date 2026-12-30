package dev.heartline.analytics

import dev.heartline.analytics.RobustData.DAY
import dev.heartline.analytics.RobustData.INDIA
import dev.heartline.analytics.RobustData.PROFILE
import dev.heartline.analytics.RobustData.at
import dev.heartline.analytics.RobustData.loop
import dev.heartline.analytics.RobustData.span
import kotlin.test.*

/** Nothing recorded, or next to nothing: every figure should be missing, never a zero that reads as a measurement. */
class RobustEmptyDataTest {
    private val nothing = makeRecording(doubleArrayOf(), doubleArrayOf())

    @Test fun aDayWithNoDataHasNoFigures() {
        for (profile in listOf(Profile(), PROFILE)) for (days in listOf(1, 7, 28, 400)) {
            val r = computeDaily(emptyList(), emptyList(), emptyList(), profile, days, at(DAY, "20:00"))
            assertTrue(r.days.size in 1..2)
            for (d in r.days) assertEquals(DayResult(d.date, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null), d)
            assertNull(r.today.readiness); assertNull(r.today.bodyBattery); assertNull(r.today.sleepScore); assertNull(r.today.lastReadiness)
            assertNull(r.trends.restingHr7d); assertNull(r.trends.vo2maxEstimate); assertNull(r.trends.acuteChronicRatio); assertNull(r.trends.sleepRegularity)
            assertEquals(if (profile == PROFILE) emptyList() else listOf("Complete your profile"), r.alerts.map { it.title })
        }
        assertFailsWith<IllegalArgumentException> { computeDaily(emptyList(), emptyList(), emptyList(), PROFILE, 0, at(DAY, "20:00")) }
    }

    @Test fun oneMinuteOfDataIsNotANight() {
        for (state in listOf("sleep_light", "idle", "not_worn", "unknown", "charging")) {
            val r = computeDaily(span(at(DAY, "03:00"), at(DAY, "03:01"), state), emptyList(), emptyList(), PROFILE, 3, at(DAY, "20:00"))
            val d = r.days.last()
            assertNull(d.sleepMinutes, state); assertNull(d.readiness, state); assertNull(d.restingHr, state)
            assertEquals(if (state in noDataStates) 0 else 1, d.wornMinutes, state)
            assertTrue(d.naps.isEmpty(), state)
        }
    }

    @Test fun aDayWithTheWatchOffIsWornForZeroMinutes() {
        val m = span(at(DAY, "00:00"), at(DAY, "20:00"), "not_worn", hr = 0)
        val d = computeDaily(m, emptyList(), emptyList(), PROFILE, 1, at(DAY, "20:00")).days.single()
        assertEquals(0, d.wornMinutes); assertEquals(0, d.activeMinutes); assertNull(d.strain); assertNull(d.hrZones)
        assertNull(nightDip(m, INDIA)); assertNull(sleepRegularity(m)); assertEquals(SleepHabit.DEFAULT, sleepHabitOf(m, INDIA))
    }

    @Test fun emptySeriesGiveEmptyResults() {
        assertTrue(healthByDay(emptyList()).isEmpty())
        assertTrue(hrvByDay(emptyList()).isEmpty())
        assertNull(nightDip(emptyList(), INDIA))
        assertEquals(Spo2Cleaned(emptyList(), emptyList(), emptyList()), cleanSpo2(emptyList(), emptySet()))
        assertTrue(movedMinutes(emptyList()).isEmpty())
        assertEquals(HrvResult(null, null, null, null, null, null, null, null, null, null), hrvFromIntervals(emptyList()))
        assertNull(vo2max(emptyList(), 0, null, null, null).value)
        assertNull(captureLoad(emptyMap(), 60.0, 190, "male"))
        assertNull(gravityOf(emptyArray(), 0)); assertNull(stillGravityOf(emptyArray(), 0))
        assertNull(healthAge(HealthAgeInput(23, "male", null, Vo2Source.NONE, 0, null, null, null, null, null, null, 28)))
        val still = sleepMovement(emptyList(), 0, 0, emptyList())
        assertTrue(still.stretches.isEmpty() && still.moves.isEmpty() && !still.measured)
        assertEquals(0, still.longestStillMin); assertEquals(0, still.turns)
    }

    @Test fun emptyTracksGiveNoLapsRideOrDistance() {
        assertNull(findLapLine(emptyList())); assertNull(gpsWander(emptyList()))
        assertEquals(0.0, speedDistance(emptyList()))
        assertTrue(trackMetresPerSecond(emptyList(), 100).all { it.isNaN() }); assertTrue(trackMetresPerSecond(loop(1), 100).all { it.isNaN() })
        assertEquals(0, trackMetresPerSecond(loop(100), 0).size)
        assertNull(gaitSummary(emptyArray(), intArrayOf())); assertEquals(0, gaitFromCadence(doubleArrayOf()).size)
        assertNull(rideSummary(0, doubleArrayOf(), intArrayOf()))
        assertNull(rideSummary(600, DoubleArray(600) { 5.0 }, IntArray(600), mask = BooleanArray(600)))
        assertNull(checkGpsDistance(5000, emptyList(), emptyList(), null, StepLengths(), null))
        assertEquals(StepLengths(), learnStepLengths(emptyList()))
        assertTrue(perSecond(emptyList(), 5).all { it.isNaN() })
    }

    @Test fun lapsWithNothingKnownInThemHaveNoDistanceOrPace() {
        val line = findLapLine(loop(1530))!!
        val s = lapSummary(line, 1530, DoubleArray(1530) { Double.NaN }, Array(1530) { Gait.NONE }, DoubleArray(1530) { Double.NaN }, IntArray(1530))
        assertEquals(5, s.laps.size)
        for (l in s.laps) { assertNull(l.distanceM); assertNull(l.paceSPerKm); assertNull(l.avgHr); assertNull(l.steps); assertNull(l.bestPaceSPerKm); assertNull(l.metresPerBeat) }
    }

    @Test fun recordingsOfAnyShortLengthAnalyseWithoutAResult() {
        val whole = SyntheticPpg(seconds = 12.0).recording()
        for (n in (0..60) + listOf(100, 150, 180, 199)) {
            val r = Recording(0.0, whole.ppgT.copyOf(n), whole.ppg.copyOf(n), whole.accT.copyOf(n), Array(n) { whole.acc[it] }, watchClock = true)
            val s = analyzeSession(r, "short")
            assertNull(s.hrBpm, "$n samples"); assertNull(s.hrv.rmssdMs); assertNull(s.respiratoryRate)
            assertEquals("insufficient_data", s.rhythm.status)
            // Four clean gaps are enough for a live heart rate, but never for HRV this early.
            liveCheck(r)?.let { live -> assertNull(live.rmssdMs); if (n <= 60) assertNull(live.hrBpm) }
            analyzeCapture(r, emptyList(), PROFILE, "short").let { c -> assertNull(c.avgHr); assertTrue(c.sets.isEmpty()) }
        }
        assertNull(liveCheck(nothing)); assertNull(liveCheck(LiveCheckSamples().recording()))
    }

    @Test fun aCaptureWithOnlyHeartRateStillHasItsHeartRate() {
        // The watch's sensors never started, but its heart rate did: the capture keeps its length, average and load.
        val rec = Recording(1_793_600_000.0, doubleArrayOf(), doubleArrayOf(), doubleArrayOf(), emptyArray(), captureDurationS = 600.0)
        val c = analyzeCapture(rec, (0 until 600).map { rec.start + it to 120 }, PROFILE, "hr", hrRest = 60.0)
        assertEquals(120, c.avgHr); assertEquals(600.0, c.durationS); assertTrue(c.load!! > 0)
        assertNull(c.steps); assertNull(c.workS); assertTrue(c.segments.all { it.kind == "other" })
        val none = analyzeCapture(rec, emptyList(), PROFILE, "none")
        assertNull(none.avgHr); assertNull(none.load); assertNull(none.calories); assertTrue(none.zones.all { it.seconds == 0 })
    }

    @Test fun recordingFilesWithNoSamplesRead() {
        for (text in listOf("", "\n", "ts,kind,ppg,ax,ay,az,wts", "ts,kind,ppg,ax,ay,az,wts\r\n", "ts,kind,ppg,ax,ay,az\n\n\n", "\uFEFFts,kind,ppg,ax,ay,az,wts\n", "ts,ki")) {
            val r = readRecordingCsv(text.reader())
            assertEquals(0, r.ppg.size); assertEquals(0, r.acc.size); assertEquals(0.0, r.durationS)
            assertNull(analyzeSession(r, "empty").hrBpm)
        }
    }
}
