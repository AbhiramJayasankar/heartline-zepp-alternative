package dev.heartline.protocol

import dev.heartline.protocol.RobustPackets.T0
import dev.heartline.protocol.RobustPackets.le
import dev.heartline.protocol.RobustPackets.logEvent
import dev.heartline.protocol.RobustPackets.logFrame
import dev.heartline.protocol.RobustPackets.spo2
import dev.heartline.protocol.RobustPackets.survives
import org.junit.Rule
import org.junit.rules.Timeout
import kotlin.test.*

/** Packets longer than they should be, lengths that claim more than arrived, and the largest value every field can hold. */
class RobustOversizedPacketsTest {
    @get:Rule val limit: Timeout = Timeout.seconds(30)

    /** Two months of minutes in one buffer: more than the watch can hold. */
    private val many = 90_000

    @Test fun hugeRecordBuffersReadToTheEnd() {
        val activity = parseActivity(ByteArray(many * 8) { 1 }, T0)
        assertEquals(many, activity.size)
        assertEquals(60L * (many - 1), activity.last().ts - activity.first().ts)
        assertEquals(many, activityStates(activity).size)
        assertEquals(many, parseStress(ByteArray(many) { 40 }, T0).size)
        assertEquals(many, parseManualHr(ByteArray(many * 6) { 60 }).size)
        assertEquals(many, parseTemperature(le(many * 8) { repeat(many) { putShort(3100); putShort(3300); putInt(0) } }, null, T0).size)
        assertEquals(many, parseSpo2(le(many * 6) { repeat(many) { putInt((T0 + it * 60L + 1).toInt()); put(97); put(40) } }).size)
        assertEquals(many, parseWorkoutDetails(ByteArray(many * 8) { i -> if (i % 8 < 3) 1 else 0 }).size)
    }

    @Test fun aWorkoutTrackOfManyHoursKeepsCountingPastTheOneByteOffset() {
        // One heart rate every 200 s for 20 days: the one-byte offset wraps over and over and time only moves on.
        val track = parseWorkoutDetails(le(8 * 8640) { repeat(8640) { put(1); put((it * 200 and 255).toByte()); put(90); put(ByteArray(5)) } })
        assertEquals(8640, track.size)
        assertTrue(track.zipWithNext().all { (a, b) -> b.t >= a.t })
    }

    @Test fun trailingBytesAfterAWholeAnswerAreIgnored() {
        val extra = ByteArray(500) { 0xA5.toByte() }
        val steps = hex("0c180200008501000025000000")
        assertEquals(parseRealtimeSteps(steps), parseRealtimeSteps(steps + extra))
        assertEquals(parseCurrentTime(hex("ea070b01023815")), parseCurrentTime(hex("ea070b01023815") + extra))
        val alarms = hex("100d0100000000021011")
        assertEquals(parseAlarmSwitches(alarms), parseAlarmSwitches(alarms + extra))
        assertEquals(parseWorkoutSummary(blob("workout_summary")), parseWorkoutSummary(blob("workout_summary") + extra))
        assertEquals(WatchFaceFile.parseCurrent(hex("10fe00010178563412")), WatchFaceFile.parseCurrent(hex("10fe00010178563412") + extra))
        assertEquals(72, parseHeartRate(bytes(0, 72) + extra))
        assertEquals(RawPacket.Timestamp(1, 5, 77), parseRaw(bytes(7, 5, 1, 77, 0, 0, 0) + extra))
        assertTrue(Auth.isSuccess(hex("108301") + extra))
        val frame = logFrame(logEvent(0x0801, T0, 80, 52))
        assertEquals(parseStatisticsEvents(frame), parseStatisticsEvents(frame + extra))
    }

    @Test fun lengthsThatClaimMoreThanArrivedStopAtTheLastByte() {
        // The event log's frame says 65,535 bytes; one event is there.
        assertEquals(1, survives("event log", logFrame(logEvent(0x0801, T0, 80, 52), 0xFFFF), parse = ::parseStatisticsEvents)!!.size)
        // An event, and a param block, that claim more than the frame holds.
        assertTrue(survives("event length", logFrame(bytes(0x2A, 0x7F, 1, 2, 3)), parse = ::parseStatisticsEvents)!!.isEmpty())
        assertTrue(survives("event length", logFrame(bytes(0x2A, 0xFF, 0xFF, 0xFF, 0xFF, 0x0F, 1)), parse = ::parseStatisticsEvents)!!.isEmpty())
        // 255 alarms, two there.
        assertNull(survives("alarms", hex("100d01000000 00ff1011".replace(" ", "")), parse = ::parseAlarmSwitches))
        // A voice message of 100,000 bytes, one 3-byte packet there.
        val voice = survives("voice", bytes(5) + le32(100_000) + bytes(3, 8, 1, 2), parse = Alexa::voicePackets)!!
        assertEquals(1, voice.size)
        // A voice packet longer than the message.
        assertTrue(survives("voice packet", bytes(5) + le32(4) + bytes(200, 1, 2, 3), parse = Alexa::voicePackets)!!.isEmpty())
    }

    @Test fun everyFieldAtItsLargest() {
        val ff = ByteArray(600) { 0xFF.toByte() }
        assertEquals(255, parseActivity(ff.copyOf(8), T0).single().hr)
        assertFalse(validHr(parseActivity(ff.copyOf(8), T0).single().hr))
        assertEquals(0xFFFFFFFFL, parseManualHr(ff.copyOf(6)).single().ts)
        assertTrue(parseStress(ff, T0).isEmpty())
        assertTrue(parseSpo2(ff).isEmpty())
        assertTrue(parseTemperature(ff, T0, T0).isEmpty())
        assertTrue(parseRestingHeartRate(ff).isEmpty())
        assertNull(parseCurrentTime(ff))
        assertTrue(parseStatisticsEvents(ff).isEmpty())
        val w = survives("workout summary", ff, parse = ::parseWorkoutSummary)!!
        assertEquals(0, w.durationS)
        assertEquals("Type 65535", w.type)
        assertNull(parseWorkoutSummaryExt(ff))
        assertTrue(survives("route", ff) { parseWorkoutRoute(it, ff) }!!.isEmpty())
        assertEquals(RawPacket.Unknown(255, 600), parseRaw(ff))
    }

    @Test fun aVersion515SummaryOfNonNumbersLeavesItsFiguresEmpty() {
        // 0x7FC00000 is NaN as a float: every measured figure should be missing, not NaN on the workout's page.
        val s = parseWorkoutSummaryExt(le(200) { putShort(515); putShort(1); while (remaining() >= 4) putInt(0x7FC00000) })!!
        assertEquals(listOf<Any?>(null, null, null, null, null, null, null), listOf(s.caloriesKcal, s.distanceM, s.ascentM, s.maxSpeedMs, s.avgSpeedMs, s.avgPaceSPerM, s.maxAltitudeM))
        assertNull(s.maxCadence); assertNull(s.maxStrideCm)
    }

    @Test fun aLongRunOfTextWithNoLineEndDoesNotGrowForever() {
        val n = Nmea()
        repeat(200) { assertFalse(n.feed("$".repeat(1000))) }
        n.feed("\n")
        assertTrue(n.feed(RobustPackets.nmea("GPGGA,215503.00,1255.3500,N,07739.9600,E,1,07,1.2,915.0,M,,M,,")))
        assertEquals(12.9225, n.state.lat)
    }

    @Test fun micStreamWithNoFrameInItKeepsAtMostOneFrameWaiting() {
        val s = OpusFrameSplitter()
        repeat(256 * 4) { assertTrue(s.feed(RawPacket.Mic(it and 255, ByteArray(200) { 1 })).isEmpty()) }
        assertEquals(256 * 4, s.stats.packets)
        assertEquals(0, s.stats.gaps)
        // All but the last byte, which could still start a frame, has been given up on.
        assertEquals(256 * 4 * 200 - 1, s.stats.skippedBytes)
    }

    @Test fun aSixtyFourKilobyteMessageComesBackWhole() {
        val payload = ByteArray(65_536) { (it * 31).toByte() }
        for (mtu in listOf(23, 185, 247, 517)) {
            val d = Chunked2021Decoder()
            val out = chunked2021Frames(Endpoint2021.ALEXA, payload, 3, mtu).mapNotNull { d.feed(it).message }
            assertContentEquals(payload, out.single().payload, "MTU $mtu")
        }
    }

    @Test fun spo2TimesPastTwentyThirtyEightStayPositive() {
        assertEquals(0xF0000000L, parseSpo2(spo2(0xF0000000L, 97)).single().ts)
    }
}
