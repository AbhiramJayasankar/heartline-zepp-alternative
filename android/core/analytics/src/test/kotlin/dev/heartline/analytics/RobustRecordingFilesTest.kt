package dev.heartline.analytics

import dev.heartline.analytics.RobustData.PROFILE
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.*

/** Recording files as a phone can leave them: cut off, with parts missing, or with lines that aren't samples. */
class RobustRecordingFilesTest {
    private val csv = SyntheticPpg(seconds = 40.0).csv().replace("\n", "\r\n")
    private val whole = analyzeSession(readRecordingCsv(csv.reader()), "whole")

    private fun same(text: String, about: String) {
        val s = analyzeSession(readRecordingCsv(text.reader()), "cut")
        assertTrue(abs(whole.durationS - s.durationS) <= 1.5, "$about: ${s.durationS} s"); assertEquals(whole.hrBpm!!, s.hrBpm ?: 0.0, 1.0, about)
        assertTrue(abs(whole.beatGood.count { it } - s.beatGood.count { it }) <= 3, about)
    }

    @Test fun aFileCutBetweenLinesOrInsideAPulseLineStillReads() {
        val lines = csv.trimEnd().split("\r\n")
        for (n in 1..30) same(lines.dropLast(n).joinToString("\r\n"), "last $n lines missing")
        val last = lines.indexOfLast { ",ppg," in it }
        val head = lines.take(last).joinToString("\r\n") + "\r\n"
        for (n in 0..lines[last].length) same(head + lines[last].take(n), "pulse line cut to '${lines[last].take(n)}'")
    }

    @Test fun linesThatAreNotSamplesAreSkipped() {
        val lines = csv.trimEnd().split("\r\n").toMutableList()
        for (extra in listOf("", "   ", "1800000001.0", "1800000001.0,", "1800000001.0,light,5", "1800000001.0,ppg,,,,,", "\u0000\u0000\u0000", "1800000001.0,accel,,,,,501.0"))
            lines.add(200, extra)
        same(lines.joinToString("\n"), "odd lines")
    }

    @Test fun missingWatchTimesFallBackToTheirArrival() {
        val rnd = Random(1)
        val lines = csv.trimEnd().split("\r\n")
        same(lines.mapIndexed { i, l -> if (i > 0 && rnd.nextInt(10) == 0) l.substringBeforeLast(',') + "," else l }.joinToString("\n"), "a tenth without watch times")
        same(lines.mapIndexed { i, l -> if (i > 0) l.substringBeforeLast(',') + "," else l }.joinToString("\n"), "none with watch times")
    }

    @Test fun aReconnectGapIsNeverFilledWithBeats() {
        val lines = csv.trimEnd().split("\r\n")
        val gap = lines.filterIndexed { i, l -> i == 0 || (l.substringBefore(',').toDouble() - 1_800_000_000.0) !in 15.0..25.0 }
        val r = readRecordingCsv(gap.joinToString("\n").reader()); val s = analyzeSession(r, "gap")
        assertEquals(whole.durationS, s.durationS, 1.0)
        s.beatTimes.zip(s.beatGood).forEach { (t, good) -> assertFalse(good && t in 15.1..24.9, "a beat at $t s, inside the gap") }
        val c = analyzeCapture(r, emptyList(), PROFILE, "gap")
        assertTrue(c.motion.none { it.t in 15.0..19.9 }); assertTrue(c.notes.any { "Motion data is missing" in it })
    }
}
