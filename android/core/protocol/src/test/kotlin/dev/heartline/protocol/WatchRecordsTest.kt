package dev.heartline.protocol

import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.*

/** The two history types found on 22 December 2026, in the watch's layout with made-up readings. */
class WatchRecordsTest {
    private fun dip(ts: Int, drop: Int, spo2: List<Int>, pulse: List<Int>) = ByteBuffer.allocate(485).order(ByteOrder.LITTLE_ENDIAN).apply {
        putInt(ts); put(drop.toByte())
        spo2.forEachIndexed { i, v -> put(5 + i, v.toByte()) }
        pulse.forEachIndexed { i, v -> put(245 + i, v.toByte()) }
    }.array()

    @Test fun breathingDipKeepsEachSecondAndLeavesOutSensorSlips() {
        val rows = parseBreathingDips(dip(1_797_000_000, 4, listOf(97, 96, 1, 45, 93, 94), listOf(60, 61, 1, 62, 63, 64)) + dip(1_797_000_900, 7, listOf(98), listOf(55)))
        assertEquals(listOf(1_797_000_000L, 1_797_000_900L), rows.map { it.ts })
        assertEquals(listOf(4.0, 7.0), rows.map { it.value })
        assertEquals("93", rows[0].extra["lowest"])
        assertEquals("6", rows[0].extra["seconds"])
        assertEquals("97,96,0,0,93,94", rows[0].extra["spo2"])
        assertEquals("60,61,0,62,63,64", rows[0].extra["pulse"])
    }
    @Test fun emptyOrCutOffDipsAreSkipped() {
        assertTrue(parseBreathingDips(ByteArray(485)).isEmpty())
        assertEquals(1, parseBreathingDips(dip(1_797_000_000, 4, listOf(97), listOf(60)) + ByteArray(100) { 9 }).size)
    }
    @Test fun bodyTemperatureComesWithItsSkinReadings() {
        val data = ByteBuffer.allocate(1292 * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(1); putShort(3615); putInt(1_797_000_000); putInt(-79)
            position(12 + 35 * 16); putShort(3008); putShort(2996); putShort(1786); putShort(3615); putInt(1); putInt(1_797_000_000)
        }.array()
        val row = parseBodyTemperature(data).single()
        assertEquals(36.15, row.value); assertEquals(1_797_000_000L, row.ts)
        assertEquals("30.08", row.extra["skin"]); assertEquals("29.96", row.extra["sensor2"])
    }
}
