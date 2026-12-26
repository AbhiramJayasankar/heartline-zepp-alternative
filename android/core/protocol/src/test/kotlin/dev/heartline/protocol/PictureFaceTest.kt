package dev.heartline.protocol

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PictureFaceTest {
    private fun picture(w: Int, h: Int) = IntArray(w * h) { i -> val x = i % w; val y = i / w
        (0xFF shl 24) or ((x * 255 / w) shl 16) or ((y * 255 / h) shl 8) or ((x + y) * 255 / (w + h)) }

    @Test fun aFaceTheWatchTakesHasThisLayout() {
        val small = quantize(picture(20, 20), 20, 20, false)
        val digits = PictureDigits(List(10) { IntArray(6) { -1 } }, 2, 3, 100, 200, 380)
        val face = pictureFace(61031, small, small, digits)
        assertNull(WatchFaceFile.problem(face)); assertEquals(61031, WatchFaceFile.faceId(face))
        // The header of a face the watch took on 24 December 2026, but for its id and lengths.
        val taken = "554948480200ffffffffff014ada00003b0067ee000018720d00ffffffffffff".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertContentEquals(taken, face.copyOf(32))
        val back = FaceContainer.unpack(QuickLz.decompressFace(QuickLz.compressFace(face)))
        assertEquals(13, back.images.size)   // the last fills a small face up
        assertContentEquals(small.blob(), back.images[0])
        // 16-bit pictures and 32-bit digits, never palette ones: the watch draws those as stripes.
        back.images.forEachIndexed { i, b -> assertContentEquals(byteArrayOf('B'.code.toByte(), 'M'.code.toByte(), -1, -1), b.copyOf(4)); assertEquals(if (i in 1..10) 32 else 16, b[12].toInt()) }
        val background = back.params.getValue(3)
        assertEquals(1L, background[2]); assertEquals(12L, background.child(1)!!.child(2)!![1])
        assertEquals(listOf(100L, 200L), back.params.getValue(4).child(1)!!.all(1).map { (it as FaceParams).child(3)!!.child(1)!![1] })
        assertTrue(4 !in FaceContainer.unpack(pictureFace(61031, small, small)).params)
    }

    @Test fun aPictureWithoutTheTimeGoesAsPiecesOnItsMainColour() {
        val w = 120; val white = 0xFFFFFFFF.toInt(); val red = 0xFFFF0000.toInt(); val blue = 0xFF0000FF.toInt()
        // A light page with a line at the top, a block low on the left and one low on the right.
        val px = IntArray(w * w) { i -> val x = i % w; val y = i / w
            when { y in 20 until 24 && x in 30 until 90 -> red; y in 70 until 90 && x in 25 until 45 -> blue; y in 60 until 80 && x in 80 until 100 -> red; else -> white } }
        val back = FaceContainer.unpack(pictureFace(61031, quantize(px, w, w, false), null))
        assertEquals(4, back.images.size)
        assertEquals(0xFFFFL, back.params.getValue(3)[3])   // white, as 16-bit colour
        val shown = IntArray(w * w) { white }
        for (f in back.params.getValue(5).all(3).map { (it as FaceParams).child(7)!! }) {
            val x = (f.child(1)!![1] as Long).toInt(); val y = (f.child(1)!![2] as Long).toInt(); val b = back.images[(f[2] as Long).toInt() - 1]
            for (k in 0 until b[4] * b[8]) {
                val v = (b[24 + 2 * k].toInt() and 255) or (b[25 + 2 * k].toInt() and 255 shl 8)
                shown[(y + k / b[4]) * w + x + k % b[4]] = when (v) { 0xFFFF -> white; 0xF800 -> red; 0x1F -> blue; else -> 0 }
            }
        }
        assertContentEquals(px, shown)
        // One colour all over: nothing to cut, so the picture itself.
        val dark = quantize(IntArray(w * w) { 0xFF000000.toInt() }, w, w, false)
        assertEquals(2, FaceContainer.unpack(pictureFace(61031, dark, null)).images.size)
    }

    /** Draws a face's ground and pictures as the watch does; the pixels as 16-bit colours. */
    private fun drawn(face: ByteArray, w: Int): IntArray {
        val f = FaceContainer.unpack(face); val out = IntArray(w * w) { (f.params.getValue(3)[3] as Long).toInt() }
        for (d in f.params.getValue(5).all(3).map { (it as FaceParams).child(7)!! }) {
            val x = (d.child(1)!![1] as Long).toInt(); val y = (d.child(1)!![2] as Long).toInt(); val b = f.images[(d[2] as Long).toInt() - 1]
            val bw = b.u16(4); val bh = b.u16(8)
            for (k in 0 until bw * bh) out[(y + k / bw) * w + x + k % bw] = b.u16(24 + 2 * k)
        }
        return out
    }

    @Test fun aBigPlainAreaIsPaintedWithOneSmallTile() {
        // A dark page with a light card on it, and lines of text on the card.
        val w = 454; val dark = 0xFF101820.toInt(); val card = 0xFFF0F0F8.toInt(); val ink = 0xFF205080.toInt()
        val px = IntArray(w * w) { i -> val x = i % w; val y = i / w
            when { x !in 90 until 370 || y !in 100 until 341 -> dark; y % 60 in 20 until 34 && x in 120 until 300 -> ink; else -> card } }
        val q = quantize(px, w, w, false); val plan = q.plan(28)
        assertEquals(1, plan.fills.size); assertTrue(plan.pixels < 280 * 241 / 2, "${plan.pixels}")
        val face = pictureFace(61031, q, null, pieces = 28); val shown = drawn(face, w)
        assertTrue(FaceContainer.unpack(face).params.getValue(5).all(3).size <= 28)
        val c = 226.5; for (i in px.indices) if (Math.hypot(i % w - c, i / w - c) < 224) assertEquals(FaceContainer.rgb565(q.at(i)), shown[i], "${i % w} ${i / w}")
    }

    @Test fun thePiecesHoldEverythingThatShows() {
        val w = 90; val r = java.util.Random(7)
        val px = IntArray(w * w) { 0xFF000000.toInt() }.also { a -> repeat(40) { a[r.nextInt(a.size)] = 0xFFFFFFFF.toInt() } }
        val q = quantize(px, w, w, false); val pieces = q.pieces(q.common().first(), 12)
        assertTrue(pieces.size in 2..12)
        for (i in px.indices) if (px[i] == -1) { val x = i % w; val y = i / w; val dx = 2 * x - w + 1; val dy = 2 * y - w + 1
            if (dx * dx + dy * dy <= (w - 4) * (w - 4)) assertTrue(pieces.any { (l, t, rr, b) -> x in l until rr && y in t until b }, "$x $y") }
    }

    @Test fun aNearlyEmptyScreenIsStillAsBigAsTheWatchNeeds() {
        val dot = IntArray(454 * 454) { if (it == 227 * 454 + 227) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
        assertTrue(pictureFace(61031, quantize(dot, 454, 454, false), null).size in 80_000..81_000)
    }

    @Test fun fewColoursStayAsTheyAre() {
        val colours = intArrayOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        val px = IntArray(100) { colours[it % 5] }
        for (dither in listOf(false, true)) quantize(px, 10, 10, dither).let { q -> px.forEachIndexed { i, p -> assertEquals(p, q.at(i)) } }
    }

    @Test fun manyColoursStayClose() {
        val px = picture(120, 120)
        val q = quantize(px, 120, 120, false)
        val off = px.indices.map { i -> (0..16 step 8).maxOf { s -> kotlin.math.abs((px[i] shr s and 255) - (q.at(i) shr s and 255)) } }
        assertTrue(off.average() < 14, "mean ${off.average()}"); assertTrue(off.max() < 45, "worst ${off.max()}")
    }

    @Test fun longTextBreaksAtSpacesAndLosesNothing() {
        val text = (1..200).joinToString(" ") { "ಪದ$it word" }
        val parts = textPieces(text, 300)
        assertTrue(parts.all { it.toByteArray().size <= 300 }); assertEquals(text, parts.joinToString(" "))
        assertEquals(listOf("short"), textPieces(" short ", 300)); assertEquals(emptyList(), textPieces("  ", 300))
        assertEquals("a".repeat(700), textPieces("a".repeat(700), 300).joinToString(""))
    }
}
