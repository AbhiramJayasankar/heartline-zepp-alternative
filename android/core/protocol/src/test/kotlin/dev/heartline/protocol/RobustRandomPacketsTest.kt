package dev.heartline.protocol

import dev.heartline.protocol.RobustPackets.T0
import dev.heartline.protocol.RobustPackets.damaged
import dev.heartline.protocol.RobustPackets.logEvent
import dev.heartline.protocol.RobustPackets.logFrame
import dev.heartline.protocol.RobustPackets.nmea
import dev.heartline.protocol.RobustPackets.random
import dev.heartline.protocol.RobustPackets.refusal
import dev.heartline.protocol.RobustPackets.survives
import org.junit.Rule
import org.junit.rules.Timeout
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.random.Random
import kotlin.test.*

/**
 * Random bytes and randomly damaged packets, from fixed seeds. A bad packet must never throw out of the notification
 * handler (it would drop the link), hang it, or come out as a reading no watch could give.
 *
 * [FaceParams.decode] is not here: random bytes can make it loop for ever ([RobustKnownBugsTest]).
 */
class RobustRandomPacketsTest {
    @get:Rule val limit: Timeout = Timeout.seconds(60)

    @Test fun healthRecords() {
        for (p in random(1, 20_000, 220, listOf(bytes(2), bytes(5)))) {
            survives("activity", p) { parseActivity(it, T0) }!!.let { rows ->
                assertEquals(p.size / 8, rows.size)
                assertTrue(rows.all { r -> r.ts % 60 == 0L && r.steps in 0..255 })
                assertEquals(rows.size, activityStates(rows).size)
            }
            survives("manual heart rate", p, parse = ::parseManualHr)!!.forEach { assertTrue(it.value!! in 0.0..255.0 && it.ts in 0..0xFFFFFFFFL) }
            survives("stress", p) { parseStress(it, T0) }!!.forEach { assertTrue(it.value!! in 0.0..254.0) }
            survives("manual stress", p, parse = ::parseStressManual)
            survives("PAI", p, parse = ::parsePai)
            for (type in listOf("spo2", "spo2_sleep")) survives(type, p) { parseSpo2(it, type) }!!
                .forEach { assertTrue(it.value!! in 50.0..100.0 && it.ts in 0..0xFFFFFFFFL && it.type == type) }
            survives("temperature", p) { parseTemperature(it, T0, T0 + 3600) }!!.forEach { assertTrue(it.value!! in 10.0..45.0) }
            survives("resting heart rate", p, refusal, ::parseRestingHeartRate)?.forEach { assertTrue(it.value!! in 1.0..254.0) }
            for (type in FetchType.entries) if (type !in setOf(FetchType.ACTIVITY, FetchType.WORKOUTS, FetchType.WORKOUT_DETAILS))
                survives("parseHealth $type", p) { parseHealth(type, it, T0, T0 + 3600) }
        }
    }

    @Test fun workouts() {
        val headers = listOf(515, 516, 512, 519, 511).map { bytes(it and 255, it shr 8) } + listOf(bytes(0), bytes(1), bytes(4), bytes(6))
        for (p in random(2, 10_000, 400, headers)) {
            survives("summary", p, parse = ::parseWorkoutSummary)?.let { w ->
                assertTrue(w.start in 0..0xFFFFFFFFL && w.end in 0..0xFFFFFFFFL)
                assertTrue(w.avgSpeedMs?.isNaN() != true)
            }
            survives("extended summary", p, parse = ::parseWorkoutSummaryExt)
            val track = survives("details", p, parse = ::parseWorkoutDetails)!!
            assertTrue(track.all { it.hr in 1..255 && it.t >= 0 })
            survives("extended details", p) { parseWorkoutDetailsExt(it, p) }!!.let { d ->
                assertEquals(track, d.hr)
                assertTrue(d.speedMs.all { it.value in 0.0..17.0 } && d.cadence.all { it.value in 0.0..300.0 })
            }
            survives("route", p) { parseWorkoutRoute(it, p) }!!.forEach { assertTrue(it.lat in -90.0..90.0 && it.lon in -180.0..180.0) }
        }
    }

    @Test fun eventLog() {
        val headers = listOf(bytes(0xFE, 0xEF), bytes(0xFE, 0xEF, 40, 0), bytes(0xFE, 0xEF, 40, 0, 0x2A, 30, 0x08, 0x81, 0x10))
        for (p in random(3, 40_000, 120, headers)) {
            val events = survives("event log", p, parse = ::parseStatisticsEvents)!!
            for (zone in listOf("Asia/Kolkata", "America/New_York")) survives("workout marks", p) { watchWorkoutMarks(events, ZoneId.of(zone)) }
        }
        // A real frame with bits turned over: never throws, and the untouched frame after it still reads.
        val rnd = Random(4)
        val good = logFrame(logEvent(0x0901, T0, 32, 52))
        val frame = logFrame(logEvent(0x0801, T0, 80, 52) + logEvent(0x1800, T0, 320, 3))
        repeat(20_000) {
            val bad = damaged(frame.copyOfRange(4, frame.size), rnd, 1 + it % 6)
            val events = survives("damaged event log", frame.copyOf(4) + bad + good, parse = ::parseStatisticsEvents)!!
            assertEquals(parseStatisticsEvents(good).single(), events.lastOrNull(), "the frame after ${bad.hex()} was lost")
        }
    }

    @Test fun liveNotifications() {
        val headers = listOf(bytes(0x10, 0x0d, 1), bytes(0x10, 0xFE, 0, 1, 1), bytes(0xFE), bytes(0x14), bytes(0x10, 0xD0, 1), bytes(0x10, 0xD4))
        for (p in random(5, 60_000, 40, headers)) {
            assertTrue(survives("heart rate", p, parse = ::parseHeartRate)!! in 0..65535)
            survives("steps", p, parse = ::parseRealtimeSteps)
            survives("clock", p, parse = ::parseCurrentTime)
            survives("event name", p, parse = ::deviceEventName)
            survives("phone event", p, parse = ::phoneEvent)
            survives("workout start", p, parse = ::watchWorkoutStart)?.name
            survives("workout status", p, parse = ::workoutStatusName)
            survives("device info", p, parse = ::decodeInfo)
            survives("alarms", p, parse = ::parseAlarmSwitches)?.forEach { assertTrue(it.slot in 0..15) }
            survives("face id", p, parse = WatchFaceFile::parseCurrent)?.let { assertTrue(it in 0..0xFFFFFFFFL) }
            survives("chunk length", p, parse = FirmwareTransfer::chunkLength)?.let { assertTrue(it in 0..65535) }
            survives("progress", p, parse = FirmwareTransfer::progress)?.let { assertTrue(it in 0..0xFFFFFFFFL) }
            survives("refusal", p, parse = FirmwareTransfer::refusal)
            survives("face list full", p, parse = WatchFaceList::isFullAnswer)
            survives("user info", p, parse = ::userInfo2021Accepted)
            // These two are wrapped by their callers and refuse on purpose: an impossible time zone, or too few bytes.
            survives("battery", p, { it is IllegalArgumentException || it is IndexOutOfBoundsException }, ::parseBattery)
            survives("fetch header", p, refusal) { parseFetchStart(it, ZoneOffset.UTC) }
        }
    }

    @Test fun rawSensorStream() {
        val splitter = OpusFrameSplitter()
        val gps = Nmea()
        for (p in random(6, 60_000, 60, (0..7).map { bytes(it) })) when (val r = survives("raw", p, parse = ::parseRaw)!!) {
            is RawPacket.Accel -> assertTrue(r.samples.all { v -> v.x in -8f..8f && v.y in -8f..8f && v.z in -8f..8f })
            is RawPacket.Ppg -> assertTrue(r.values.all { it in 0..65535 })
            is RawPacket.Mic -> survives("mic", p) { splitter.feed(r) }
            is RawPacket.GpsText -> survives("gps", p) { gps.feed(r.text) }
            is RawPacket.Timestamp -> assertTrue(r.watchMs in 0..0xFFFFFFFFL)
            else -> Unit
        }
    }

    @Test fun micFramesAccountForEveryByte() {
        val rnd = Random(7)
        repeat(20_000) {
            // Bytes 8 to 120 followed by 8 start a frame, so a small alphabet makes plenty of real and false starts.
            val buffer = ByteArray(rnd.nextInt(300)) { byteArrayOf(8, 8, 9, 12, 1, 0, 121)[rnd.nextInt(7)] }
            val s = splitFrames(buffer)
            assertEquals(buffer.size, s.frames.sumOf { f -> f.size + 1 } + s.skippedBytes + s.tail.size, buffer.hex())
            assertTrue(s.tail.size <= 121 && s.frames.all { f -> f.size in 8..120 })
        }
    }

    @Test fun micFramesComeBackAfterNoise() {
        val rnd = Random(8)
        repeat(2_000) {
            val noise = ByteArray(rnd.nextInt(40)) { 0 }
            val frames = List(6) { byteArrayOf(8) + ByteArray(20 + rnd.nextInt(20)) { 1 } }
            val s = splitFrames(noise + frames.fold(ByteArray(0)) { acc, f -> acc + bytes(f.size) + f })
            assertEquals(frames.map { f -> f.hex() }, s.frames.map { f -> f.hex() })
            assertEquals(noise.size, s.skippedBytes)
        }
    }

    @Test fun gpsText() {
        val alphabet = "0123456789.,,,,-*ANSEWVM\r\n$"
        val kinds = listOf("GPGGA", "GNRMC", "GPGSV", "GPVTG", "GLGSV")
        val rnd = Random(9)
        val n = Nmea()
        repeat(60_000) {
            val body = kinds[rnd.nextInt(kinds.size)] + "," + String(CharArray(rnd.nextInt(70)) { alphabet[rnd.nextInt(alphabet.length)] })
            val text = if (it % 2 == 0) "\$$body\r\n" else nmea(body)
            try { n.feed(text) } catch (e: Exception) { fail("Nmea threw $e for $text") }
        }
        // One damaged byte in a checked sentence: turned away, so the position holds.
        val good = nmea("GPGGA,215503.00,1255.3500,N,07739.9600,E,1,07,1.2,915.0,M,,M,,")
        repeat(5_000) {
            val m = Nmea().also { x -> x.feed(good) }
            val at = 1 + rnd.nextInt(good.indexOf('*') - 1)
            val bad = StringBuilder(nmea("GPGGA,215504.00,2830.0000,N,07700.0000,E,1,07,1.2,215.0,M,,M,,")).also { s -> s.setCharAt(at, if (s[at] == '9') '8' else '9') }.toString()
            assertFalse(m.feed(bad), bad)
            assertEquals(12.9225, m.state.lat, bad)
        }
    }

    @Test fun messages2021() {
        val d = Chunked2021Decoder()
        val headers = (0..15).map { bytes(3, it) } + bytes(3, 7, 1, 0, 40, 0, 0, 0, 0x11, 0, 5)
        for (p in random(10, 60_000, 60, headers)) {
            val r = survives("2021", p, parse = d::feed)!!
            r.ack?.let { assertEquals(4, it.size) }
            r.message?.let { m -> assertTrue(m.endpoint in 0..65535); survives("voice", m.payload, parse = Alexa::voicePackets) }
        }
        // Whatever came before, a proper message still gets through.
        val payload = ByteArray(200) { it.toByte() }
        assertContentEquals(payload, chunked2021Frames(Endpoint2021.ALEXA, payload, 9).map(d::feed).last().message!!.payload)
        for (p in random(11, 60_000, 80, listOf(bytes(5), bytes(5, 60, 0, 0, 0)))) {
            val packets = survives("voice", p, parse = Alexa::voicePackets)!!
            assertTrue(packets.sumOf { it.size + 1 } <= (p.size - 5).coerceAtLeast(0) && packets.all { it.isNotEmpty() })
        }
    }

    @Test fun transfersArriveWholeHoweverTheyAreCutUp() {
        val rnd = Random(12)
        repeat(300) {
            val payload = rnd.nextBytes(rnd.nextInt(4000))
            val a = FetchAssembler()
            var at = 0; var counter = rnd.nextInt(256)
            while (at < payload.size) {
                val n = minOf(payload.size - at, rnd.nextInt(20))
                a.feedData(bytes(counter and 255) + payload.copyOfRange(at, at + n)); counter++; at += n
            }
            assertTrue(a.feedControl(bytes(0x10, 2, 1)))
            assertContentEquals(payload, a.payload)
        }
        // Random control packets end it or are refused, never anything else.
        for (p in random(13, 5_000, 12, listOf(bytes(0x10), bytes(0x10, 2), bytes(0x10, 2, 1))))
            survives("fetch control", p, refusal) { FetchAssembler().feedControl(it) }
    }

    @Test fun damagedCompressedFacesAreRefusedOrReadButNeverHang() {
        val rnd = Random(14)
        val plain = ByteArray(QuickLz.BLOCK) { i -> if (i % 97 < 60) (i / 64).toByte() else rnd.nextInt(256).toByte() }
        val block = QuickLz.compressBlock(plain)
        assertContentEquals(plain, QuickLz.decompressBlock(block))
        repeat(20_000) {
            // The nine header bytes are left alone: a damaged size there asks for that much memory.
            val bad = block.copyOf(9) + damaged(block.copyOfRange(9, block.size), rnd, 1 + it % 4)
            survives("QuickLZ", bad, { e -> e is IllegalArgumentException || e is IndexOutOfBoundsException }, QuickLz::decompressBlock)
                ?.let { out -> assertEquals(plain.size, out.size) }
        }
        for (n in 9 until block.size step 7) survives("QuickLZ cut to $n", block.copyOf(n),
            { e -> e is IllegalArgumentException || e is IndexOutOfBoundsException }, QuickLz::decompressBlock)
    }

    @Test fun speechEndpointerAlwaysStops() {
        val rnd = Random(15)
        repeat(200) {
            val e = SpeechEndpointer()
            var n = 0
            // Any loudness at all, silence and broken levels included.
            while (!e.feed(listOf(rnd.nextInt(-120, 1).toFloat(), Float.NEGATIVE_INFINITY, Float.NaN, 0f)[if (it % 4 == 0) rnd.nextInt(4) else 0])) {
                n++; assertTrue(n < 1500, "still listening after 30 s")
            }
        }
    }
}
