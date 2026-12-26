package dev.heartline.app.health

import dev.heartline.app.NightSpan
import dev.heartline.analytics.Nap
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class SleepTotalsTest {
    private val zone = ZoneOffset.UTC
    private val d0 = LocalDate.of(2026, 12, 1)
    private fun night(day: Int, asleep: Int?, napMin: Int = 0, naps: Int = if (napMin > 0) 1 else 0, bed: Double = -1.0) =
        d0.plusDays(day.toLong()).let { d -> NightSpan(d, asleep?.let { d.atStartOfDay(zone).toEpochSecond() + (bed * 3600).toLong() }, null, asleep, napMin = napMin, naps = naps) }

    @Test fun dayCountsNightAndNaps() {
        assertEquals(400 + 30, SleepTotals.dayMin(night(0, 400, 30)))
        assertEquals(45, SleepTotals.dayMin(night(0, null, 45)))
        assertNull(SleepTotals.dayMin(night(0, null)))
    }

    @Test fun balanceCountsNapsAndSkipsEmptyDays() {
        // 6 h, 6 h + 1 h nap, nothing recorded, 8 h: -60, 0, skipped, +60
        val b = SleepTotals.balance(listOf(night(0, 360), night(1, 360, 60), night(2, null), night(3, 480)))!!
        assertEquals(0, b.minutes); assertEquals(3, b.days); assertEquals(60, b.napMin)
        assertNull(SleepTotals.balance(listOf(night(0, 360), night(1, 360))))
    }

    @Test fun balanceTakesTheLastSevenDays() {
        val nights = (0 until 10).map { night(it, if (it < 3) 0 else 420) }
        assertEquals(0, SleepTotals.balance(nights)!!.minutes)
    }

    private fun nap(startH: Double, min: Int) = d0.atStartOfDay(zone).toEpochSecond().let { t ->
        Nap(t + (startH * 3600).toLong(), t + (startH * 3600).toLong() + min * 60, min, 0, min, 0, null, null) }

    @Test fun napNotes() {
        // usual bedtime 23:00 (-1.0)
        assertNull(SleepTotals.napNote(nap(14.0, 25), -1.0, zone))
        assertTrue(SleepTotals.napNote(nap(14.0, 75), -1.0, zone)!!.startsWith("Over an hour"))
        assertTrue(SleepTotals.napNote(nap(19.0, 30), -1.0, zone)!!.contains("3 h 30 min before your usual bedtime"))
        assertTrue(SleepTotals.napNote(nap(18.0, 70), -1.0, zone)!!.startsWith("A long nap this late"))
        // bedtime after midnight (00:30): a nap ending 19:30 is 5 h before, not late
        assertNull(SleepTotals.napNote(nap(19.0, 30), 0.5, zone))
    }

    @Test fun usualBedtimeIsTheMedian() {
        assertEquals(-1.0, SleepTotals.usualBedtime(listOf(night(0, 400, bed = -2.0), night(1, 400, bed = -1.0), night(2, 400, bed = 0.5)), zone)!!, 1e-9)
        assertNull(SleepTotals.usualBedtime(listOf(night(0, null)), zone))
    }
}
