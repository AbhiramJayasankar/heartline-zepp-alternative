package dev.heartline.service.hrv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DayHrvPlanTest {
    private val every = 1800L

    @Test fun cleanReadingWaitsTheInterval() {
        val p = DayHrvPlan().afterFail(1000, walked = true, every).afterClean(2000, every)
        assertEquals(3800L, p.nextAt)
        assertEquals(0, p.tries); assertFalse(p.backingOff)
    }

    @Test fun walkingFailuresBackOffThenTheThirdFailureWaitsAnHour() {
        var p = DayHrvPlan()
        p = p.afterFail(0, walked = true, every); assertEquals(120L, p.nextAt); assertTrue(p.backingOff)
        p = p.afterFail(0, walked = true, every); assertEquals(240L, p.nextAt)
        p = p.afterFail(1000, walked = true, every)
        assertTrue(p.gaveUp); assertEquals(1000 + 3600L, p.nextAt)
    }

    @Test fun stillFailuresRetryAtOnceThenWaitAnHourAfterThree() {
        var p = DayHrvPlan()
        for (i in 1..2) {
            p = p.afterFail(i * 150L, walked = false, every)
            assertEquals(i * 150L, p.nextAt)
            assertFalse(p.backingOff); assertFalse(p.gaveUp)
        }
        p = p.afterFail(450, walked = false, every)
        assertTrue(p.gaveUp)
        assertEquals(450 + 3600L, p.nextAt)
        // The next round starts afresh: three more tries.
        p = p.afterFail(5000, walked = false, every)
        assertEquals(5000L, p.nextAt); assertEquals(1, p.tries)
    }

    @Test fun walkingAndStillTriesCountTogether() {
        var p = DayHrvPlan().afterFail(0, walked = false, every).afterFail(0, walked = true, every)
        assertTrue(p.backingOff)
        p = p.afterFail(500, walked = false, every)
        assertTrue(p.gaveUp); assertEquals(4100L, p.nextAt)
    }

    @Test fun aStoppedCheckWaitsAnHour() {
        val p = DayHrvPlan().afterFail(0, walked = false, every).afterStop(900)
        assertEquals(4500L, p.nextAt); assertTrue(p.gaveUp); assertEquals(0, p.tries)
    }

    @Test fun stayingPutAfterWalkingEndsTheBackOff() {
        val p = DayHrvPlan().afterFail(0, walked = true, every).afterFail(500, walked = false, every)
        assertEquals(500L, p.nextAt)
        assertFalse(p.backingOff)
    }

    @Test fun aMovingScoutWaitsTenMinutesAndIsNotATry() {
        var p = DayHrvPlan().afterFail(0, walked = false, every)
        p = p.afterMoving(100)
        assertEquals(700L, p.nextAt); assertEquals(1, p.tries); assertTrue(p.scouting); assertFalse(p.gaveUp)
        // Scouts all day never reach the hour's pause on their own.
        repeat(10) { p = p.afterMoving(1000L + it) }
        assertFalse(p.gaveUp); assertEquals(1, p.tries)
        p = p.afterClean(5000, every)
        assertFalse(p.scouting)
    }

    @Test fun aReconnectCarriesOnWithTheSamePlan() {
        val now = 1_800_000_000L
        val gaveUp = DayHrvPlan(tries = 2).afterFail(now, walked = false, every)
        assertEquals(gaveUp, DayHrvPlan.resume(gaveUp.encode(), null, every, now + 60))
        val walking = DayHrvPlan().afterFail(now, walked = true, every)
        assertEquals(walking, DayHrvPlan.resume(walking.encode(), now - 9000, every, now + 60))
        val scouting = DayHrvPlan().afterMoving(now)
        assertEquals(scouting, DayHrvPlan.resume(scouting.encode(), null, every, now + 60))
        val stopped = DayHrvPlan().afterStop(now)
        assertEquals(stopped, DayHrvPlan.resume(stopped.encode(), null, every, now + 60))
    }

    @Test fun withNothingPendingItGoesByTheLastCleanReading() {
        val now = 1_800_000_000L
        val clean = DayHrvPlan().afterClean(now - 100, every)
        // the interval as it is set now, not as it was when the reading was taken
        assertEquals(now - 100 + 900, DayHrvPlan.resume(clean.encode(), now - 100, 900, now).nextAt)
        assertEquals(DayHrvPlan(), DayHrvPlan.resume(null, null, every, now))
        assertEquals(DayHrvPlan(), DayHrvPlan.resume("nonsense", null, every, now))
        // tries from long ago, and a wait no failed check could have set
        assertEquals(DayHrvPlan(), DayHrvPlan.resume(DayHrvPlan(tries = 1).afterFail(now - 9000, walked = false, every).encode(), null, every, now))
        assertEquals(DayHrvPlan(), DayHrvPlan.resume(DayHrvPlan().afterStop(now + 90_000).encode(), null, every, now))
    }
}
