package dev.heartline.analytics

import kotlin.test.*

class HrvBlendTest {
    private fun own(t: Long, ms: Double, asleep: Boolean = true) = HrvReading(t, ms, true, asleep)
    private fun watch(t: Long, ms: Double, asleep: Boolean = true) = HrvReading(t, ms, false, asleep)

    @Test fun learnsTheWearersOwnLevel() {
        val o = List(200) { own(it * 900L, 60.0) }; val w = List(200) { watch(it * 900L + 60, 50.0) }
        val c = calibrateHrv(o, w)
        assertEquals(200, c.pairs)
        assertEquals(1.2, c.asleep, 0.02)
        assertEquals(1.18, c.awake, 1e-9) // nothing awake to learn from
    }

    @Test fun theWatchOnlyFillsGaps() {
        val c = HrvCalibration(1.0, 1.1, 0)
        val all = fillHrvGaps(listOf(own(1000, 60.0), own(9000, 62.0)), listOf(watch(1300, 40.0), watch(4000, 50.0)), c)
        assertEquals(listOf(1000L, 4000L, 9000L), all.map { it.ts })
        assertEquals(55.0, all[1].ms, 1e-9)
    }

    @Test fun aNightUsesEveryReading() {
        val c = HrvCalibration(1.0, 1.0, 0)
        assertNull(nightHrvOf(listOf(own(0, 60.0)), emptyList(), c))
        assertEquals(60.0, nightHrvOf(listOf(own(0, 50.0), own(1, 60.0), own(2, 70.0)), emptyList(), c)!!, 1e-9)
        // Six of the watch's stand in for a night Heartline recorded nothing.
        assertEquals(52.5, nightHrvOf(emptyList(), List(6) { watch(it.toLong(), 50.0 + it) }, c)!!, 0.51)
        assertEquals(80.0, nightHrvOf(List(4) { own(it.toLong(), 80.0) }, List(5) { watch(it.toLong(), 50.0) }, c)!!, 1e-9)
    }

    @Test fun theScaleFollowsWhatTheWatchAnnounced() {
        // 24 November 2026: a nap by the labels, not yet announced by the watch, with a usual night of 67 ms.
        assertFalse(onSleepScale(29.0, labelledAsleep = true, live = false, usual = 67.0))
        assertTrue(onSleepScale(12.0, labelledAsleep = true, live = false, usual = 67.0))
        assertTrue(onSleepScale(29.0, labelledAsleep = true, live = true, usual = 67.0))
        assertFalse(onSleepScale(29.0, labelledAsleep = false, live = true, usual = 67.0))
        assertTrue(onSleepScale(29.0, labelledAsleep = true, live = null, usual = null))
        assertFalse(onSleepScale(70.0, labelledAsleep = true, live = true, usual = 67.0))
    }
}
