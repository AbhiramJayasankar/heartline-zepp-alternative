package dev.heartline.protocol

import dev.heartline.protocol.RobustPackets.T0
import dev.heartline.protocol.RobustPackets.logEvent
import dev.heartline.protocol.RobustPackets.logFrame
import dev.heartline.protocol.RobustPackets.spo2
import org.junit.Ignore
import kotlin.test.*

/**
 * Bugs the Robust* tests found, each as a test that fails today. Remove its @Ignore when fixing one.
 */
class RobustKnownBugsTest {
    @Ignore("One missing byte loses every SpO2 reading in the transfer")
    @Test fun aCutOffLastSpo2RecordDoesNotLoseTheNight() {
        val night = (0 until 400).map { spo2(T0 + it * 60L + 1, 97) }.reduce(ByteArray::plus)
        assertEquals(400, parseSpo2Sleep(night).size)
        assertEquals(399, parseSpo2Sleep(night.copyOf(night.size - 1)).size)
    }

    @Ignore("11 readings lost and one made up, for some start times")
    @Test fun elevenSpo2RecordsAreNotReadAsAnotherWatchsFormat() {
        val first = T0 - T0 % 256 + 2 // its lowest byte, the buffer's first, is 02
        val records = (0 until 11).map { spo2(first + it * 60L, 97, 60) }.reduce(ByteArray::plus)
        val rows = parseSpo2Sleep(records)
        assertEquals((0 until 11).map { first + it * 60L }, rows.map { it.ts })
    }

    @Ignore("A dot or dash in the log's header loses the frame's events")
    @Test fun eventLogHeaderFieldsAreSkippedNotReadAsEvents() {
        val event = logEvent(0x0801, T0, 80, 52)
        val version = "1.2.46".toByteArray()
        assertEquals(1, parseStatisticsEvents(logFrame(bytes(0x22, version.size) + version + event)).size)
    }

    @Ignore("A message with a piece missing is given out as whole")
    @Test fun aLostChunkDoesNotPassAsAWholeMessage() {
        val payload = ByteArray(60) { it.toByte() }
        val frames = chunked2021Frames(Endpoint2021.ALEXA, payload, handle = 5)
        val d = Chunked2021Decoder()
        val out = frames.filterIndexed { i, _ -> i != 2 }.mapNotNull { d.feed(it).message }
        assertTrue(out.isEmpty(), "got ${out.firstOrNull()?.payload?.size} of ${payload.size} bytes")
    }

    @Ignore("Integer overflow drops the voice packets")
    @Test fun aVoiceLengthNearTheIntLimitStillReadsWhatArrived() {
        val packet = bytes(3, 8, 1, 2)
        assertEquals(1, Alexa.voicePackets(bytes(5) + le32(0x7FFFFFF0) + packet).size)
        assertEquals(1, Alexa.voicePackets(bytes(5) + le32(0x7FFFFFFF) + packet).size)
    }

    @Ignore("Loops until memory runs out")
    @org.junit.Test(timeout = 5_000) fun aNegativeBlockLengthInAFaceIsRefused() {
        // Key 1 as a block of -16 bytes: the reader steps back 16 bytes and reads the same block for ever.
        val face = ByteArray(16) { 0 } + bytes(0x0A, 0xF0, 0xFF, 0xFF, 0xFF, 0x0F)
        val e = assertFails { FaceParams.decode(face, 16) }
        assertTrue(e is IllegalArgumentException || e is IndexOutOfBoundsException, "ended with $e")
    }
}
