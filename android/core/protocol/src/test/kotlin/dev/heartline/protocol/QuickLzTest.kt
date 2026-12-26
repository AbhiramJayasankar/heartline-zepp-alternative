package dev.heartline.protocol

import java.util.zip.CRC32
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class QuickLzTest {
    private fun crc(b: ByteArray) = CRC32().apply { update(b) }.value

    /** The same blocks through `watchfaces/quicklz.py` (checked against the reference QuickLZ decoder) give these. */
    @Test
    fun matchesThePythonCompressorByteForByte() {
        val a = ByteArray(4096) { i -> (if (i % 5 != 0) ((i * i) % 7) * 37 else i).toByte() }
        val ca = QuickLz.compressBlock(a)
        assertEquals(2692, ca.size)
        assertEquals(1090097206L, crc(ca))
        val b = ByteArray(4096) { i -> ((i / 3) % 251).toByte() }
        val cb = QuickLz.compressBlock(b)
        assertEquals(921, cb.size)
        assertEquals(1254147956L, crc(cb))
    }

    @Test
    fun blocksRoundTrip() {
        val r = Random(3)
        val samples = listOf(
            ByteArray(4096),
            ByteArray(4096) { r.nextInt().toByte() },
            ByteArray(4096) { if (r.nextBoolean()) 'a'.code.toByte() else 'b'.code.toByte() },
            ByteArray(4096) { i -> i.toByte() },
        )
        for (s in samples) {
            val c = QuickLz.compressBlock(s)
            assertTrue(c[0] == 0x4F.toByte() || c[0] == 0x4E.toByte())
            assertContentEquals(s, QuickLz.decompressBlock(c))
        }
        // Random bytes don't compress: they go as a stored block.
        assertEquals(0x4E.toByte(), QuickLz.compressBlock(samples[1])[0])
    }

    @Test
    fun facesKeepTheirHeadAndTail() {
        val r = Random(7)
        val face = ByteArray(40 + 3 * 4096 + 777) { listOf<Byte>(0, 1, -1)[r.nextInt(3)] }
        "UIHH".toByteArray().copyInto(face)
        val body = (face.size - 40).toLong()
        for (i in 0 until 4) face[32 + i] = (body shr (8 * i)).toByte()
        assertFalse(QuickLz.isCompressedFace(face))
        val packed = QuickLz.compressFace(face)
        assertTrue(QuickLz.isCompressedFace(packed))
        assertTrue(packed.size < face.size)
        assertContentEquals(face.copyOfRange(0, 40), packed.copyOfRange(0, 40))
        assertContentEquals(face.copyOfRange(face.size - 777, face.size), packed.copyOfRange(packed.size - 777, packed.size))
        assertContentEquals(face, QuickLz.decompressFace(packed))
        assertContentEquals(packed, QuickLz.compressFace(packed)) // already compressed: sent as it is
    }

    @Test
    fun theSmallestPackingReadsBackAndIsNeverLarger() {
        val r = java.util.Random(3)
        val screen = ByteArray(4096) { i -> if (i / 2 % 200 < 150) (if (i % 2 == 0) 0x5F else 0x3A) else (i / 90 % 7 * 31).toByte() }
        val pixels = ByteArray(4096).also { b -> val shades = List(12) { r.nextInt(65536) }; for (i in 0 until 2048) shades[(r.nextGaussian() * 2 + i / 200).toInt().coerceIn(0, 11)].let { b[2 * i] = it.toByte(); b[2 * i + 1] = (it shr 8).toByte() } }
        val noise = ByteArray(4096).also { r.nextBytes(it) }
        val flat = ByteArray(4096)
        for ((name, b) in listOf("screen" to screen, "pixels" to pixels, "noise" to noise, "flat" to flat)) {
            val small = QuickLz.packBlock(b)
            assertContentEquals(b, QuickLz.decompressBlock(small), name)
            assertTrue(small.size <= QuickLz.compressBlock(b).size, "$name ${small.size} against ${QuickLz.compressBlock(b).size}")
        }
        assertTrue(QuickLz.packBlock(pixels).size < QuickLz.compressBlock(pixels).size * 0.97)
    }
}
