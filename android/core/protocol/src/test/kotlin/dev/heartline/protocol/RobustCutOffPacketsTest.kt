package dev.heartline.protocol

import dev.heartline.protocol.RobustPackets.T0
import dev.heartline.protocol.RobustPackets.cuts
import dev.heartline.protocol.RobustPackets.le
import dev.heartline.protocol.RobustPackets.logEvent
import dev.heartline.protocol.RobustPackets.logFrame
import dev.heartline.protocol.RobustPackets.nmea
import dev.heartline.protocol.RobustPackets.survives
import java.time.ZoneOffset
import kotlin.test.*

/**
 * Packets that stop early, at every possible length. A cut-off packet may lose its last record, but what came before the
 * cut has to read the same as in the whole packet, and nothing may throw except where a parser refuses on purpose.
 */
class RobustCutOffPacketsTest {
    /** For a list of records: each cut gives the first whole records of the full list, [size] bytes each. */
    private fun <T> prefixes(name: String, packet: ByteArray, size: Int, parse: (ByteArray) -> List<T>) {
        val whole = parse(packet)
        assertEquals(packet.size / size, whole.size, "$name: the packet itself")
        for (cut in cuts(packet)) assertEquals(whole.take(cut.size / size), survives(name, cut, parse = parse), "$name cut to ${cut.size} bytes")
    }

    @Test fun recordStreamsKeepEveryWholeRecordBeforeTheCut() {
        prefixes("activity", ByteArray(8 * 12) { (it * 7).toByte() }, 8) { parseActivity(it, T0) }
        prefixes("manual heart rate", blob("manual_hr"), 6, ::parseManualHr)
        prefixes("stress", ByteArray(40) { (it + 1).toByte() }, 1) { parseStress(it, T0) }
        prefixes("manual stress", le(25) { repeat(5) { putInt((T0 + it * 60).toInt()); put(30) } }, 5, ::parseStressManual)
        prefixes("PAI", blob("pai") + blob("pai"), 102, ::parsePai)
        prefixes("temperature", le(8 * 10) { repeat(10) { putShort(3100); putShort((3200 + it).toShort()); putInt(0) } }, 8) {
            // From the header's own start: anchored to the end, a shorter buffer rightly moves every record.
            parseTemperature(it, T0, T0 + 600)
        }
    }

    @Test fun capturedWorkoutTrackKeepsEveryPointBeforeTheCut() {
        val details = blob("workout_details")
        val whole = parseWorkoutDetails(details)
        // Every length over the first 200 records, then every record: 4,056 bytes at each length would only repeat it.
        for (n in (0..1600) + (1600..details.size step 8)) {
            val cut = details.copyOf(n)
            val track = survives("workout details", cut, parse = ::parseWorkoutDetails)!!
            assertEquals(whole.take(track.size), track, "cut to $n bytes")
            assertEquals(track, parseWorkoutDetails(cut.copyOf(n / 8 * 8)), "a part record adds nothing, cut to $n bytes")
            val ext = survives("workout details, extended", cut) { parseWorkoutDetailsExt(it, null) }!!
            assertEquals(track, ext.hr)
            assertEquals(n % 8, ext.trailingBytes)
        }
        assertEquals(whole, parseWorkoutDetails(details))
    }

    @Test fun workoutSummaryGivesLessWhenCutAndNothingUnderItsHeader() {
        val summary = blob("workout_summary")
        val whole = parseWorkoutSummary(summary)!!
        for (cut in cuts(summary)) {
            val w = survives("workout summary", cut, parse = ::parseWorkoutSummary)
            when {
                cut.size < 24 -> assertNull(w, "cut to ${cut.size} bytes")
                cut.size < 140 -> {
                    assertEquals(listOf(whole.start, whole.end), listOf(w!!.start, w.end))
                    assertEquals(whole.type, w.type)
                    assertNull(w.avgHr, "a figure past the cut must stay empty, not zero")
                    assertNull(w.distanceM)
                }
                else -> assertEquals(whole, w)
            }
            val ext = survives("workout summary, extended", cut, parse = ::parseWorkoutSummaryExt)
            assertEquals(cut.size < 140, ext == null)
        }
    }

    @Test fun workoutRouteStopsAtTheCut() {
        val summary = le(24) { putShort(515); putShort(1); putInt(T0.toInt()); putInt((T0 + 100).toInt()); putInt(232_000_000); putInt(38_000_000); putInt(200) }
        val details = le(8 * 30) { repeat(30) { put(0); put((it * 2).toByte()); putShort(30); putShort(20); putShort(1) } }
        val whole = parseWorkoutRoute(details, summary)
        assertEquals(30, whole.size)
        for (cut in cuts(details)) {
            val route = survives("route", cut) { parseWorkoutRoute(it, summary) }!!
            assertEquals(cut.size / 8, route.size)
            // The first point's time depends on the one after it, so places are compared, not times.
            assertEquals(whole.take(route.size).map { it.lat to it.lon }, route.map { it.lat to it.lon })
        }
        for (cut in cuts(summary).dropLast(1)) assertTrue(survives("route summary", cut) { parseWorkoutRoute(details, it) }!!.isEmpty())
    }

    @Test fun eventLogKeepsTheFramesBeforeTheCut() {
        val frames = (0 until 4).map { logFrame(bytes(0x0A, 3, 'a'.code, 'b'.code, 'c'.code) + logEvent(0x0801, T0 + it, 80, 52) + logEvent(0x0901, T0 + it, 32, 52)) }
        val log = frames.reduce(ByteArray::plus)
        val whole = parseStatisticsEvents(log)
        assertEquals(8, whole.size)
        for (cut in cuts(log)) {
            val events = survives("event log", cut, parse = ::parseStatisticsEvents)!!
            assertEquals(whole.take(events.size), events, "cut to ${cut.size} bytes")
            assertTrue(events.size >= cut.size / frames[0].size * 2, "whole frames lost, cut to ${cut.size} bytes")
            // The raw log is kept whatever could be read from it.
            if (cut.isNotEmpty()) assertEquals(cut.hex(), parseStatistics(cut, T0).first().extra["raw"])
        }
    }

    @Test fun rawSensorPacketsKeepWholeSamplesOnly() {
        val body = ByteArray(6 * 8) { (it * 5).toByte() }
        for (type in listOf(0, 1, 3, 4, 5, 6, 7)) {
            val packet = bytes(type, 9) + body
            for (cut in cuts(packet)) {
                val p = survives("raw type $type", cut, parse = ::parseRaw)!!
                val n = (cut.size - 2).coerceAtLeast(0)
                when (p) {
                    is RawPacket.Accel -> assertEquals((parseRaw(packet) as RawPacket.Accel).samples.take(n / 6), p.samples)
                    is RawPacket.Gyro -> assertEquals((parseRaw(packet) as RawPacket.Gyro).samples.take(n / 6), p.samples)
                    is RawPacket.Mag -> assertEquals((parseRaw(packet) as RawPacket.Mag).samples.take(n / 6), p.samples)
                    is RawPacket.Ppg -> assertEquals((parseRaw(packet) as RawPacket.Ppg).values.take(n / 2), p.values.toList())
                    is RawPacket.GpsText -> assertEquals(n, p.text.length)
                    is RawPacket.Mic -> assertContentEquals(body.copyOf(n), p.payload)
                    is RawPacket.Timestamp -> assertTrue(cut.size >= 7)
                    is RawPacket.Unknown -> { assertTrue(cut.size < if (type == 7) 7 else 2, "raw type $type cut to ${cut.size}"); assertEquals(cut.size, p.size) }
                }
            }
        }
    }

    @Test fun gpsTextGivesTheSameStateHoweverItIsSplit() {
        val text = nmea("GPGSV,1,1,02,05,45,120,38,12,10,300,") + nmea("GNRMC,215503.00,A,1255.3500,N,07739.9600,E,5.0,90.0,021126,,,A") +
            nmea("GPGGA,215503.00,1255.3500,N,07739.9600,E,1,07,1.2,915.0,M,,M,,")
        val whole = Nmea().also { assertTrue(it.feed(text)) }.state
        assertEquals(12.9225, whole.lat)
        for (at in 0..text.length) {
            val n = Nmea()
            assertTrue(n.feed(text.take(at)) or n.feed(text.drop(at)), "split at $at")
            assertEquals(whole, n.state, "split at $at")
        }
    }

    @Test fun aGpsSentenceCutShortChangesNothing() {
        val good = nmea("GPGGA,215503.00,1255.3500,N,07739.9600,E,1,07,1.2,915.0,M,,M,,")
        val before = Nmea().also { it.feed(good) }.state
        val next = nmea("GPGGA,215504.00,2830.0000,N,07700.0000,E,1,09,0.8,215.0,M,,M,,").trimEnd()
        // Lost bytes run one sentence into the next, so the joined line fails its checksum.
        for (at in 1 until next.length) {
            val n = Nmea().also { it.feed(good) }
            n.feed(next.take(at) + good.drop(1))
            assertEquals(before.lat, n.state.lat, "cut at $at")
            assertEquals(before.satsUsed, n.state.satsUsed, "cut at $at")
        }
    }

    @Test fun twentyTwentyOneMessageIsOnlyGivenOutWhole() {
        val payload = ByteArray(90) { it.toByte() }
        val frames = chunked2021Frames(Endpoint2021.ALEXA, payload, handle = 7)
        // The transfer stops after any frame, then a new message starts: the unfinished one never comes out.
        for (stop in 1 until frames.size) {
            val d = Chunked2021Decoder()
            for (f in frames.take(stop)) assertNull(d.feed(f).message)
            val second = chunked2021Frames(Endpoint2021.USER_INFO, bytes(2, 1), handle = 8).map(d::feed).last().message!!
            assertEquals(Endpoint2021.USER_INFO, second.endpoint)
            assertContentEquals(bytes(2, 1), second.payload)
        }
        for (cut in cuts(frames[0])) {
            val r = survives("2021 frame", cut) { Chunked2021Decoder().feed(it) }!!
            assertNull(r.message)
        }
    }

    @Test fun voicePacketsStopAtTheLastWholeOne() {
        val audio = (1..10).map { n -> ByteArray(10 + n) { n.toByte() } }
        val body = audio.fold(ByteArray(0)) { acc, a -> acc + bytes(a.size) + a }
        val message = bytes(Alexa.VOICE) + le32(body.size.toLong()) + body
        for (cut in cuts(message)) {
            val got = survives("voice", cut, parse = Alexa::voicePackets)!!
            assertTrue(got.size <= audio.size)
            got.zip(audio).forEach { (a, b) -> assertContentEquals(b, a) }
            val whole = audio.indices.count { i -> 5 + audio.take(i + 1).sumOf { it.size + 1 } <= cut.size }
            assertEquals(whole, got.size, "cut to ${cut.size} bytes")
        }
    }

    @Test fun shortAnswersReadAsNothingRatherThanThrowing() {
        for (cut in cuts(hex("0c180200008501000025000000"))) assertEquals(cut.size < 13, survives("steps", cut, parse = ::parseRealtimeSteps) == null)
        for (cut in cuts(hex("ea070b0102381507000016"))) assertEquals(cut.size < 7, survives("clock", cut, parse = ::parseCurrentTime) == null)
        for (cut in cuts(hex("100d0100000000021011"))) assertEquals(cut.size < 10, survives("alarms", cut, parse = ::parseAlarmSwitches) == null, "alarms cut to ${cut.size}")
        for (cut in cuts(hex("10fe00010178563412"))) assertEquals(cut.size < 7, survives("watch face", cut, parse = WatchFaceFile::parseCurrent) == null)
        for (cut in cuts(hex("10d001000001"))) assertEquals(cut.size < 6, survives("chunk length", cut, parse = FirmwareTransfer::chunkLength) == null)
        for (cut in cuts(hex("10d400100000"))) assertEquals(cut.size < 6, survives("progress", cut, parse = FirmwareTransfer::progress) == null)
        for (cut in cuts(hex("14000102"))) assertEquals(cut.size < 4, survives("workout start", cut, parse = ::watchWorkoutStart) == null)
        for (cut in cuts(hex("0190"))) assertTrue(survives("heart rate", cut, parse = ::parseHeartRate)!! >= 0)
        for (cut in cuts(hex("fe03"))) { survives("event name", cut, parse = ::deviceEventName); survives("phone event", cut, parse = ::phoneEvent) }
        for (cut in cuts(hex("1105"))) assertEquals(if (cut.size < 2) "unknown ${cut.hex()}" else "ended", survives("workout status", cut, parse = ::workoutStatusName))
        for (cut in cuts(ByteArray(120))) assertNotNull(survives("face file", cut, parse = WatchFaceFile::problem))
    }

    @Test fun fetchHeaderCutShortHasNoStartTime() {
        val header = hex("1001014a020000ea070a1f021c0016")
        for (cut in cuts(header)) {
            val s = survives("fetch header", cut) { parseFetchStart(it, ZoneOffset.UTC) }
            if (cut.size < 3) assertNull(s) else if (cut.size < 14) assertNull(s!!.startEpoch, "cut to ${cut.size} bytes")
        }
    }

    @Test fun aTransferThatStopsNeverReadsAsComplete() {
        val a = FetchAssembler()
        for (i in 0 until 300) { a.feedData(bytes(i and 255, i and 127)); assertFalse(a.complete) }
        assertEquals(300, a.payload.size)
        // A packet lost in the middle is noticed at the next one, and the transfer stays refused.
        val b = FetchAssembler().also { it.feedData(bytes(0, 1)); it.feedData(bytes(1, 1)) }
        assertFailsWith<IllegalArgumentException> { b.feedData(bytes(3, 1)) }
        assertFailsWith<IllegalStateException> { b.feedControl(hex("100201")) }
        assertFalse(b.complete)
    }
}
