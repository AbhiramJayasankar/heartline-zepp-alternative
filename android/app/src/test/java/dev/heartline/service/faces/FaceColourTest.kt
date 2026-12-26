package dev.heartline.service.faces

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Faces saved before the dashes followed how dark their colour is keep the look they had. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class FaceColourTest {
    @Test fun facesSavedBeforeKeepTheirLook() {
        val old = """{"top":"#c9d3de","bottom":"#8fa3b8","digits":"#1cbb67","glow":1.15}"""
        val d = FaceDesign.decode(FaceStyle.WEAVE_ANALOG, old)!!
        assertEquals(1.15f, d.glow * (0xDE + 0xB8) / 2 / 255f, 0.001f)
        assertEquals(FaceDesigns.default(FaceStyle.WEAVE_ANALOG).glow, d.glow)   // still the set it came from
        assertEquals(d, FaceDesign.decode(FaceStyle.WEAVE_ANALOG, d.encode()))
    }
}
