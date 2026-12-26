package dev.heartline.service.faces

import dev.heartline.service.ScreenPart
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import dev.heartline.protocol.FaceContainer
import dev.heartline.protocol.QuickLz
import dev.heartline.protocol.WatchFaceFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures, texts and the phone's screen as watch faces. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35])
class PictureFacesTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private fun picture(w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
        b.setPixels(IntArray(w * h) { i -> if (i / w < h / 2) Color.RED else Color.BLUE }, 0, w, 0, 0, w, h) }

    @Test fun theCropStaysOnThePicture() {
        val top = PictureCrop(0.5f, -3f, 1f).within(1080, 2340)
        assertEquals(1080f / 2 / 2340, top.cy, 0.001f)
        assertEquals(PictureCrop(0.5f, 0.5f, 1080f / 2340), PictureCrop(0.9f, 0.1f, 0.01f).within(1080, 2340))
        assertEquals(8f, PictureCrop(zoom = 50f).within(500, 500).zoom, 0f)
    }

    @Test fun theCutIsRoundAndShowsThePartChosen() {
        val p = picture(1080, 2340)
        val upper = PictureFaces.cut(p, PictureCrop(0.5f, 0f)); val lower = PictureFaces.cut(p, PictureCrop(0.5f, 1f))
        assertEquals(Color.RED, upper.getPixel(227, 227)); assertEquals(Color.BLUE, lower.getPixel(227, 227))
        assertEquals(Color.BLACK, upper.getPixel(3, 3))
        // All of it: both ends show, and a tall screen's corners are inside the round edge.
        val whole = PictureFaces.cut(p, ScreenPart.WHOLE.crop(1080, 2340))
        assertEquals(Color.RED, whole.getPixel(227, 25)); assertEquals(Color.BLUE, whole.getPixel(227, 428)); assertEquals(Color.BLACK, whole.getPixel(60, 227))
    }

    @Test fun theFaceHoldsThePictureAndTheTime() {
        val cut = PictureFaces.cut(picture(600, 600), PictureCrop())
        val plain = PictureFaces.build(context, cut, photo = false)
        assertNull(WatchFaceFile.problem(plain)); assertEquals(PictureFaces.ID, WatchFaceFile.faceId(plain))
        // The phone's screen goes without a picture for the face list.
        val (screen, photo) = listOf(plain, PictureFaces.build(context, cut)).map { QuickLz.decompressFace(it).size }
        assertTrue("$screen and $photo bytes", screen >= 80_000 && photo - screen > 100_000)
        for (t in listOf(PictureTime.TOP, PictureTime.BOTTOM)) {
            val f = FaceContainer.unpack(QuickLz.decompressFace(PictureFaces.build(context, cut, t)))
            assertEquals(12, f.images.size); assertTrue(4 in f.params && 10 in f.params)
        }
    }

    @Test fun textFillsTheScreenUntilItIsTooLong() {
        fun ink(b: Bitmap) = PictureFaces.pixels(b).count { it and 0xFF > 128 }
        val short = PictureFaces.text(context, "Milk")!!
        assertTrue(ink(short) > 1000)
        assertEquals(Color.BLACK, short.getPixel(5, 5))
        assertTrue(PictureFaces.text(context, "Milk, eggs, bread, rice, onions and a lemon") != null)
        assertNull(PictureFaces.text(context, "word ".repeat(400)))
    }

    @Test fun onlyARealChangeCounts() {
        val a = IntArray(454 * 454) { Color.BLACK }
        assertTrue(PictureFaces.changed(null, a)); assertFalse(PictureFaces.changed(a, a.copyOf()))
        assertFalse(PictureFaces.changed(a, a.copyOf().also { it.fill(Color.WHITE, 0, 300) }))   // a minute on the status bar's clock
        assertTrue(PictureFaces.changed(a, a.copyOf().also { it.fill(Color.WHITE, 0, 3000) }))
    }
}
