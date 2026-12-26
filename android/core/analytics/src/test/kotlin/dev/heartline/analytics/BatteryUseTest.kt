package dev.heartline.analytics

import kotlin.random.Random
import kotlin.test.*

class BatteryUseTest {
    private fun share(vararg p: Pair<PowerUse, Double>) = DoubleArray(PowerUse.entries.size).also { a -> a[0] = 1.0; p.forEach { a[it.first.ordinal] = it.second } }

    @Test fun findsWhatEachUseCosts() {
        val r = Random(4)
        val samples = List(1500) { i ->
            val s = share(PowerUse.SCREEN to if (r.nextInt(5) == 0) r.nextDouble() else 0.0, PowerUse.SENSOR to r.nextDouble(), PowerUse.CHECK to if (i % 12 == 0) 1.0 else 0.0,
                PowerUse.WORKOUT to if (i in 300..400) 1.0 else 0.0)
            PowerSample(i * 60.0, (2.5 + 19 * s[1] + 1.4 * s[2] + 4 * s[3] + 9 * s[5] + r.nextDouble(-3.0, 3.0)).coerceAtLeast(0.0), s)
        }
        val m = fitPower(samples)
        assertEquals(19.0, m.mA(PowerUse.SCREEN), 1.0); assertEquals(4.0, m.mA(PowerUse.CHECK), 0.8); assertEquals(9.0, m.mA(PowerUse.WORKOUT), 1.0)
        assertTrue(m.sd[PowerUse.WORKOUT.ordinal] < 1 && m.minutes[PowerUse.WORKOUT.ordinal] == 101.0)
        // Never seen: stays where it started, and says it is unsure.
        assertEquals(PowerUse.CAPTURE.start, m.mA(PowerUse.CAPTURE), 0.01); assertEquals(PowerUse.CAPTURE.startSd, m.sd[PowerUse.CAPTURE.ordinal], 0.01)
    }

    @Test fun noMinutesIsTheStartingPoint() = PowerUse.entries.forEach { assertEquals(it.start, fitPower(emptyList()).mA(it), 1e-6) }

    @Test fun costsAreNeverNegative() {
        val m = fitPower(List(300) { PowerSample(it * 60.0, if (it % 2 == 0) 0.5 else 6.0, share(PowerUse.CHECK to if (it % 2 == 0) 1.0 else 0.0)) })
        assertTrue(PowerUse.entries.all { m.mA(it) >= 0 })
    }

    @Test fun theSplitAddsUpToWhatWasUsed() {
        val s = List(60) { PowerSample(it * 60.0, null, share(PowerUse.SCREEN to 0.5)) }
        val split = splitPower(fitPower(emptyList()), s, 12.0)
        assertEquals(12.0, split.values.sum(), 1e-9)
        assertEquals(7.5 / 10.5 * 12, split[PowerUse.SCREEN]!!, 1e-9)
    }

    private val h = 3600.0
    // Off the charger at 100, two days down to 20, up to 90 in two hours, down again.
    private val levels = listOf(BatteryLevel(0.0, 100.0, false), BatteryLevel(24 * h, 60.0, false), BatteryLevel(48 * h, 20.0, false),
        BatteryLevel(49 * h, 60.0, true), BatteryLevel(50 * h, 90.0, true), BatteryLevel(56 * h, 80.0, false))

    @Test fun runsOnAndOffTheCharger() {
        val runs = batteryRuns(levels)
        assertEquals(listOf(false, true, false), runs.map { it.charging })
        assertEquals(60.0, fullLifeHours(runs[0])!!, 1e-9); assertNull(fullLifeHours(runs[2]))
        assertEquals(20.0 to 90.0, runs[1].start to runs[1].end)
        assertEquals(48.0, hoursLeft(levels, runs)!!, 1e-6)
    }

    @Test fun aChargeNobodySaidWasOne() {
        val runs = batteryRuns(listOf(BatteryLevel(0.0, 30.0, false), BatteryLevel(h, 80.0, false), BatteryLevel(2 * h, 79.0, false)))
        assertEquals(listOf(true, false), runs.map { it.charging })
    }

    @Test fun aChargeReadBetweenStepsIsStillOne() {
        // 23 December 2026: 9% to 100%, with one reading that didn't say charging, then left on the charger.
        val l = listOf(BatteryLevel(0.0, 9.0, false), BatteryLevel(600.0, 20.0, true), BatteryLevel(1200.0, 27.0, true), BatteryLevel(1260.0, 27.0, false), BatteryLevel(1800.0, 36.0, true),
            BatteryLevel(8400.0, 100.0, true), BatteryLevel(20_000.0, 100.0, true), BatteryLevel(24_000.0, 97.0, false))
        val runs = batteryRuns(l)
        assertEquals(listOf(true, false), runs.map { it.charging })
        assertEquals(9.0 to 100.0, runs[0].start to runs[0].end); assertEquals(8400.0, runs[0].fullAt(l))
    }

    @Test fun levelBetweenReadings() {
        assertEquals(70.0, levelAt(levels, 49.25 * h, 2 * h)!!, 3.0)
        assertNull(levelAt(levels, 12 * h))
    }

    @Test fun drainByHourLeavesOutCharging() {
        val l = List(97) { BatteryLevel(it * h, 100.0 - it, false) }
        assertEquals(1.0, drainByHour(l) { ((it / h).toInt()) % 24 }[5]!!, 1e-9)
        assertNull(drainByHour(levels) { 0 }[5])
    }
}
