package dev.heartline.analytics

import dev.heartline.analytics.RobustData.DAY
import dev.heartline.analytics.RobustData.NEW_YORK
import dev.heartline.analytics.RobustData.PROFILE
import dev.heartline.analytics.RobustData.at
import dev.heartline.analytics.RobustData.loop
import dev.heartline.analytics.RobustData.sleeper
import dev.heartline.analytics.RobustData.span
import java.time.LocalDate
import org.junit.Ignore
import kotlin.test.*

/**
 * Bugs the Robust* tests found, each as a test that fails today. Remove its @Ignore when fixing one.
 */
class RobustKnownBugsTest {
    private val csv = SyntheticPpg(seconds = 60.0, moving = listOf(20.0..30.0)).csv().replace("\n", "\r\n")
    private fun upToLastMotionLine(): Pair<String, String> {
        val lines = csv.trimEnd().split("\r\n"); val last = lines.indexOfLast { ",accel," in it }
        return lines.take(last).joinToString("\r\n") + "\r\n" to lines[last]
    }

    // ---- Recording files ----

    @Ignore("A recording cut off mid-line can't be opened at all")
    @Test fun aRecordingCutInsideItsLastMotionLineStillOpens() {
        val (head, line) = upToLastMotionLine()
        val failed = (0..line.length).filter { n -> runCatching { readRecordingCsv((head + line.take(n)).reader()) }.isFailure }
        assertTrue(failed.isEmpty(), "can't be read when its last line is cut after ${failed.size} of ${line.length} characters, such as '${failed.firstOrNull()?.let(line::take)}'")
    }

    @Ignore("A half-written last time throws away good beats")
    @Test fun aRecordingCutInsideItsLastWatchTimeKeepsItsHeartRate() {
        val whole = analyzeSession(readRecordingCsv(csv.reader()), "whole")
        val (head, line) = upToLastMotionLine()
        for (n in line.lastIndexOf(',') + 2..line.length) {
            val s = analyzeSession(readRecordingCsv((head + line.take(n)).reader()), "cut")
            assertEquals(whole.hrBpm, s.hrBpm, "last line '${line.take(n)}': ${s.beatGood.count { it }} of ${s.beats} beats kept, ${whole.beatGood.count { it }} of ${whole.beats} in the whole file")
        }
    }

    // ---- Nights and naps ----

    @Ignore("Counted in the night and again as a nap")
    @Test fun aLateMorningNapIsNotAlsoPartOfTheNight() {
        // Asleep 01:00 to 08:10, again 09:30 to 10:20, and a nap 12:00 to 12:45: each gap is under two hours, so all three
        // chain into the night, but the nap is over two hours from the night proper and is listed as a nap as well.
        val m = span(at(DAY, "00:00"), at(DAY, "01:00"), "idle") + span(at(DAY, "01:00"), at(DAY, "08:10"), "sleep_light") +
            span(at(DAY, "08:10"), at(DAY, "09:30"), "idle") + span(at(DAY, "09:30"), at(DAY, "10:20"), "sleep_light") +
            span(at(DAY, "10:20"), at(DAY, "12:00"), "idle") + span(at(DAY, "12:00"), at(DAY, "12:45"), "sleep_light") + span(at(DAY, "12:45"), at(DAY, "20:00"), "idle")
        val d = computeDaily(m, emptyList(), emptyList(), PROFILE, 1, at(DAY, "20:00")).days.single()
        assertEquals(430 + 50 + 45, d.sleepMinutes!! + d.naps.sumOf { it.asleepMin }, "night ${d.sleepMinutes}, naps ${d.naps.map { it.asleepMin }}")
    }

    @Ignore("Shown as neither night nor nap")
    @Test fun anHourAsleepAfterALongAfternoonSleepIsNotLost() {
        // The night, 13:00 to 16:10 asleep (shown as a nap), and another hour from 17:00.
        val m = span(at(DAY, "00:00"), at(DAY, "07:00"), "sleep_light") + span(at(DAY, "07:00"), at(DAY, "13:00"), "idle") +
            span(at(DAY, "13:00"), at(DAY, "16:10"), "sleep_light") + span(at(DAY, "16:10"), at(DAY, "17:00"), "idle") +
            span(at(DAY, "17:00"), at(DAY, "18:00"), "sleep_light") + span(at(DAY, "18:00"), at(DAY, "23:00"), "idle")
        val d = computeDaily(m, emptyList(), emptyList(), PROFILE, 1, at(DAY, "23:00")).days.single()
        assertEquals(420 + 190 + 60, d.sleepMinutes!! + d.naps.sumOf { it.asleepMin }, "night ${d.sleepMinutes}, naps ${d.naps.map { it.asleepMin }}")
    }

    @Ignore("Two nights become one, 25% efficient")
    @Test fun twoNightsWithADayOfNoMinutesBetweenThemStayTwoNights() {
        // Asleep from 23:00 until the battery runs out at 02:00. The next stored minute is 02:00 a day later, asleep.
        val m = span(at(DAY, "22:00"), at(DAY, "23:00"), "idle") + span(at(DAY, "23:00"), at(DAY.plusDays(1), "02:00"), "sleep_light") +
            span(at(DAY.plusDays(2), "02:00"), at(DAY.plusDays(2), "07:00"), "sleep_light") + span(at(DAY.plusDays(2), "07:00"), at(DAY.plusDays(2), "09:00"), "idle")
        val days = computeDaily(m, emptyList(), emptyList(), PROFILE, 3, at(DAY.plusDays(2), "09:00")).days
        assertEquals(listOf(null, 180, 300), days.map { it.sleepMinutes }, "efficiency ${days.map { it.sleepEfficiency }}")
    }

    @Ignore("One sleep counted as two nights where clocks change")
    @Test fun theDayAfterClocksGoForwardDoesNotShareItsSleepWithTheNextNight() {
        // New York, 9 March 2026: asleep 10:10 to 18:27 after a night shift. Not possible in India, where clocks don't change.
        val d = LocalDate.of(2026, 3, 9)
        val m = span(at(d, "00:00", NEW_YORK), at(d, "10:10", NEW_YORK), "idle") + span(at(d, "10:10", NEW_YORK), at(d, "18:27", NEW_YORK), "sleep_light") +
            span(at(d, "18:27", NEW_YORK), at(d.plusDays(1), "12:00", NEW_YORK), "idle")
        val days = computeDaily(m, emptyList(), emptyList(), PROFILE, 2, at(d.plusDays(1), "12:00", NEW_YORK)).days
        assertEquals(497, days.sumOf { (it.sleepMinutes ?: 0) + it.naps.sumOf { n -> n.asleepMin } }, "nights ${days.map { it.sleepMinutes }}")
    }

    @Ignore("Body battery goes past 100")
    @Test fun bodyBatteryStaysWithinAHundredDuringANap() {
        // Eight hours asleep to 07:00 with enough deep and REM sleep, then asleep again 11:00 to 14:00.
        val night = span(at(DAY.minusDays(1), "23:00"), at(DAY, "00:00"), "sleep_deep") + span(at(DAY, "00:00"), at(DAY, "02:00"), "sleep_rem") + span(at(DAY, "02:00"), at(DAY, "07:00"), "sleep_light")
        val m = night + span(at(DAY, "07:00"), at(DAY, "11:00"), "idle") + span(at(DAY, "11:00"), at(DAY, "14:00"), "sleep_light")
        val r = computeDaily(m, emptyList(), emptyList(), PROFILE, 1, at(DAY, "14:00"))
        assertTrue(r.today.bodyBattery!! in 0..100, "body battery ${r.today.bodyBattery} of 100 after a sleep score of ${r.today.sleepScore}")
    }

    // ---- NaN: nothing in the app is known to pass one in today (the database drops them) ----

    @Ignore("NaN resting heart rate makes readiness 0")
    @Test fun oneBrokenRestingHeartRateDoesNotMakeReadinessZero() {
        val m = sleeper(DAY, 30); val now = at(DAY, "23:00")
        val bad = HealthValue("resting_hr", at(DAY.minusDays(5), "06:00").toEpochSecond(), Double.NaN)
        val before = computeDaily(m, emptyList(), emptyList(), PROFILE, 28, now); val r = computeDaily(m, listOf(bad), emptyList(), PROFILE, 28, now)
        assertEquals(before.today.readiness, r.today.readiness, "7-day resting heart rate ${r.trends.restingHr7d}")
    }

    @Ignore("NaN measure crashes health age")
    @Test fun healthAgeWithABrokenMeasureDoesNotCrash() {
        val good = HealthAgeInput(30, "male", 45.0, Vo2Source.MEASURED, 3, 52.0, .15, 8000.0, 7.5, 70.0, 40.0, 25)
        assertNotNull(healthAge(good))
        val nan = Double.NaN
        val thrown = listOf("VO2max" to good.copy(vo2max = nan), "steps" to good.copy(steps = nan), "sleep regularity" to good.copy(sleepRegularity = nan),
            "strength" to good.copy(strengthMinWeek = nan)).mapNotNull { (name, input) -> runCatching { healthAge(input) }.exceptionOrNull()?.let { "$name: $it" } }
        assertTrue(thrown.isEmpty(), thrown.joinToString())
    }

    @Ignore("One NaN interval makes every HRV figure NaN")
    @Test fun oneBrokenIntervalDoesNotEraseASavedSamplesHrv() {
        val rr = (0 until 100).map { RrSample(it * .9, 900.0 + it % 7, false) }
        val h = hrvFromIntervals(rr.mapIndexed { i, r -> if (i == 50) r.copy(rrMs = Double.NaN) else r })
        assertEquals(hrvFromIntervals(rr).rmssdMs!!, h.rmssdMs ?: 0.0, 1.0)
    }

    @Ignore("One NaN fix loses the rest of the track")
    @Test fun oneBrokenGpsFixDoesNotLoseTheRestOfTheTrack() {
        val track = loop(1530); val bad = track.map { if (it.t == 700) it.copy(lat = Double.NaN) else it }
        val metres = trackMetresPerSecond(bad, 1530).filter { it.isFinite() }.sum()
        assertEquals(trackMetresPerSecond(track, 1530).filter { it.isFinite() }.sum(), metres, 50.0)
    }

}
