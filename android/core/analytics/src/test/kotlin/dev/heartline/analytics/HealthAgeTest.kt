package dev.heartline.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class HealthAgeTest {
    private val typical = HealthAgeInput(age = 40, sex = "male", vo2max = HealthAgeModel.typicalVo2(40.0, "male"), vo2Source = Vo2Source.MEASURED,
        vo2Sessions = 4, sleepingRhr = 60.0, nightDip = 0.15, steps = 7000.0, sleepHours = 7.0, sleepRegularity = 61.0,
        strengthMinWeek = 0.0, days = 28)

    @Test fun typicalPersonIsTheirOwnAge() {
        val h = healthAge(typical)!!
        assertEquals(40.0, h.healthAge, 0.05)
        assertEquals(2.5, h.band, 0.0)
    }

    @Test fun friendMediansAndFitnessAge() {
        assertEquals(48.0, HealthAgeModel.typicalVo2(22.0, "male"), 0.0)
        assertEquals(40.1, HealthAgeModel.typicalVo2(40.0, "male"), 0.05)   // halfway between 42.4 (35) and 37.8 (45)
        assertEquals(26.7, HealthAgeModel.typicalVo2(45.0, "female"), 0.0)
        assertEquals(45.0, HealthAgeModel.fitnessAge(37.8, "male"), 0.05)
        assertEquals(20.0, HealthAgeModel.fitnessAge(70.0, "male"), 0.0)
        assertEquals(85.0, HealthAgeModel.fitnessAge(10.0, "male"), 0.0)
    }

    @Test fun oneMetBelowTypicalIsAboutOnePointSixYears() {
        val typicalVo2 = HealthAgeModel.typicalVo2(40.0, "male")
        assertEquals(1.60, HealthAgeModel.vo2Years(typicalVo2 - 3.5, 40.0, "male"), 0.01)
    }

    @Test fun eachMeasureMovesTheRightWay() {
        val m = HealthAgeModel
        assertTrue(m.stepsYears(4000.0) > 0 && m.stepsYears(11000.0) < 0)
        assertEquals(0.0, m.stepsYears(7000.0), 1e-9)
        assertTrue(m.sriYears(45.0) > 0 && m.sriYears(80.0) < 0)
        assertEquals(0.0, m.sleepYears(7.5), 0.0)
        assertTrue(m.sleepYears(4.5) > 0 && m.sleepYears(10.0) > 0)
        assertTrue(m.strengthYears(45.0) < 0)
        assertEquals(m.rhrYears(52.0), m.rhrYears(45.0), 1e-9)   // no extra credit below 52 bpm
        assertEquals(0.0, m.dipYears(0.12), 0.0)
        assertTrue(m.dipYears(0.04) > 0)
    }

    @Test fun systemsAreCappedAndShrunk() {
        val h = healthAge(typical.copy(vo2max = 20.0, steps = 1500.0, sleepRegularity = 20.0, sleepingRhr = 85.0, nightDip = 0.0))!!
        val fit = h.systems.first { it.key == "fitness" }
        assertEquals(5.0, fit.years, 0.0)
        assertEquals(0.85 * h.systems.sumOf { it.years }, h.offset, 1e-9)
        assertTrue(h.offset <= 0.85 * (5 + 3 + 3.5) + 1e-9)
    }

    @Test fun heartRateVo2maxIsLeftOutAndRestingCountsInFull() {
        val h = healthAge(typical.copy(vo2Source = Vo2Source.HEART_RATES, sleepingRhr = 70.0))!!
        assertNull(h.systems.flatMap { it.factors }.firstOrNull { it.key == "vo2" })
        assertEquals(1.0, h.systems.flatMap { it.factors }.first { it.key == "rhr" }.weight, 0.0)
        assertNull(h.fitnessAge)
        assertEquals(4.5, h.band, 0.0)
        assertTrue(h.missing.any { it.startsWith("VO2max") })
    }

    @Test fun leversWinBackYearsAndAreSorted() {
        // Roughly the owner's month in Nov 2026: 22, VO2max 37.6 from 4 treadmill walks, 4,300 steps, regularity 55.
        val h = healthAge(HealthAgeInput(22, "male", 37.6, Vo2Source.MEASURED, 4, 62.0, 0.18, 4300.0, 6.8, 55.0, 0.0, 28))!!
        assertTrue(h.healthAge > 22)
        assertTrue(h.levers.isNotEmpty())
        assertEquals(h.levers.sortedByDescending { it.gain }, h.levers)
        assertTrue(h.levers.all { it.gain >= 0.3 })
        assertTrue(h.levers.any { it.key == "vo2" } && h.levers.any { it.key == "steps" })
        assertEquals(45.0, h.fitnessAge!!, 3.0)
    }

    @Test fun needsAnAgeAndAWeek() {
        assertNull(healthAge(typical.copy(days = 5)))
        assertNull(healthAge(typical.copy(age = 15)))
        assertNotNull(healthAge(typical.copy(days = 7)))
    }

    @Test fun nightDipFromMinutes() {
        val zone = ZoneOffset.UTC
        val start = ZonedDateTime.of(2026, 11, 1, 0, 0, 0, 0, zone).toEpochSecond()
        val minutes = ArrayList<MinuteSample>()
        for (d in 0 until 7) {
            val day = start + d * 86_400L
            // Awake 9:00 to 21:00 at 80 bpm, asleep 23:00 to 7:00 at 60 bpm: a 25% dip.
            for (m in 9 * 60 until 21 * 60) minutes.add(MinuteSample(day + m * 60L, 0, 40, 10, 80, 0, 0, 0, "active"))
            for (m in 23 * 60 until 31 * 60) minutes.add(MinuteSample(day + m * 60L, 0, 0, 0, 60, 1, 0, 0, "sleep_light"))
        }
        assertEquals(0.25, nightDip(minutes.sortedBy { it.ts }, zone)!!, 0.001)
        assertNull(nightDip(minutes.take(100), zone))
    }
}
