package dev.heartline.service.faces

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The glass time in the app's landscapes. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class GlassFacesTest {
    @Test fun everySceneOpensOnOneOfItsViews() {
        assertEquals(37, GlassFaces.views.size)
        GlassFaces.SCENES.forEach { s -> assertTrue(s.key, s.view() in GlassFaces.views); assertEquals(s, GlassFaces.of(s.view()).first) }
        assertEquals("sea" to listOf("rough", "night_early"), GlassFaces.of("sea_rough_night_early").let { it.first.key to it.second })
        // A view from another version shows the first scene instead of nothing.
        assertEquals(GlassFaces.SCENES.first(), GlassFaces.of("volcano_loud").first)
    }

    @Test fun aSceneIsKept() {
        val d = GlassFaces.with(FaceDesigns.default(FaceStyle.GLASS), "tree_older")
        assertEquals(d, FaceDesign.decode(FaceStyle.GLASS, d.encode()))
    }

    /** The bytes a face from `data/moving-faces` carried, which the watch showed right on 25 December 2026. */
    @Test fun theTimesPlacesAreTheOnesTheWatchTook() {
        val p = GlassFaces.params()
        fun hex(k: Int) = p.getValue(k).encode().joinToString("") { "%02x".format(it) }
        assertEquals("0a060800100018001a06080010001801", hex(2))
        assertEquals("0a150a08084610351802200a1209088f0110351805200a12160a0908ef011035180f200a120908b80210351815200a", hex(3))
    }

    @Test fun picturesSharingItsPlaceArentTakenForIt() {
        assertEquals(PictureFaces.ID, FaceStyle.GLASS.id)
        assertNull(WatchFaceSender.styleOn(PictureFaces.ID, glass = false))
        assertEquals(FaceStyle.GLASS, WatchFaceSender.styleOn(PictureFaces.ID, glass = true))
        assertEquals(FaceStyle.WEAVE, WatchFaceSender.styleOn(FaceStyle.WEAVE.id, glass = false))
    }
}
