package dev.heartline.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random
import kotlin.test.fail

/**
 * Inputs for the Robust* tests: packets cut short, longer than they should be, or filled with random bytes. Every
 * random packet comes from a fixed seed, so a failure names the packet and comes back on the next run.
 */
internal object RobustPackets {
    /** Epoch seconds in 2026, as the watch sends them. */
    const val T0 = 1_793_600_000L

    fun le(size: Int, fill: ByteBuffer.() -> Unit): ByteArray =
        ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(fill).array()

    /** Every shorter version of [packet], from nothing to one byte missing, and [packet] itself. */
    fun cuts(packet: ByteArray): List<ByteArray> = (0..packet.size).map { packet.copyOf(it) }

    /**
     * [count] packets of 0 to [maxSize] random bytes. Half of them start with one of [headers], so they get past the
     * first check and into the parser instead of being turned away at the door.
     */
    fun random(seed: Int, count: Int, maxSize: Int, headers: List<ByteArray> = emptyList()): Sequence<ByteArray> {
        val rnd = Random(seed)
        return (0 until count).asSequence().map { i ->
            val body = rnd.nextBytes(rnd.nextInt(maxSize + 1))
            if (headers.isEmpty() || i % 2 == 0) body else headers[rnd.nextInt(headers.size)] + body
        }
    }

    /** [packet] with [flips] random bits turned over. */
    fun damaged(packet: ByteArray, rnd: Random, flips: Int): ByteArray = packet.copyOf().also { p ->
        repeat(flips) { val at = rnd.nextInt(p.size); p[at] = (p[at].toInt() xor (1 shl rnd.nextInt(8))).toByte() }
    }

    /** Runs [parse] on [packet]; anything it throws, except [allowed], fails with the packet's bytes. */
    fun <T> survives(name: String, packet: ByteArray, allowed: (Exception) -> Boolean = { false }, parse: (ByteArray) -> T): T? =
        try { parse(packet) } catch (e: Exception) {
            if (!allowed(e)) fail("$name threw $e for ${packet.size} bytes: ${packet.copyOf(minOf(packet.size, 80)).hex()}")
            null
        }

    /** A refusal the parser makes on purpose. */
    val refusal: (Exception) -> Boolean = { it is IllegalArgumentException }

    /** An NMEA sentence with its checksum and line end. */
    fun nmea(body: String): String = "\$$body*%02X\r\n".format(body.fold(0) { v, c -> v xor c.code })

    /** One six-byte SpO2 record, as the GTR 2e sends them: time, percent, seconds measured. */
    fun spo2(ts: Long, value: Int, seconds: Int = 40): ByteArray = le(6) { putInt(ts.toInt()); put(value.toByte()); put(seconds.toByte()) }

    /** A frame of the watch's event log around [body], with the length it claims. */
    fun logFrame(body: ByteArray, length: Int = body.size): ByteArray = bytes(0xFE, 0xEF, length and 255, length shr 8) + body

    /** One event (field 5 of a frame): [id] at [ts], with param [key] = [value]. Values up to 16,383 except the times. */
    fun logEvent(id: Int, ts: Long, key: Int, value: Int): ByteArray {
        fun varint(v: Long): ByteArray { val out = ArrayList<Byte>(); var x = v
            do { val b = (x and 0x7F).toInt(); x = x ushr 7; out += (if (x != 0L) b or 0x80 else b).toByte() } while (x != 0L)
            return out.toByteArray() }
        val param = bytes(0x08) + varint(key.toLong()) + bytes(0x10) + varint(value.toLong())
        val event = bytes(0x08) + varint(id.toLong()) + bytes(0x10) + varint(ts) + bytes(0x18) + varint(ts) + bytes(0x2A) + varint(param.size.toLong()) + param
        return bytes(0x2A) + varint(event.size.toLong()) + event
    }
}
