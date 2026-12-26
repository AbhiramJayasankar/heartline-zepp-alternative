package dev.heartline.screenshots

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.heartline.app.demo.DemoController
import dev.heartline.protocol.QuickLz
import dev.heartline.protocol.WatchFaceFile
import dev.heartline.service.faces.FaceDesigns
import dev.heartline.service.faces.FaceStyle
import dev.heartline.service.faces.GlassFaces
import dev.heartline.ui.Navigator
import dev.heartline.ui.screens.faces.WatchFaceEditScreen
import dev.heartline.ui.theme.HeartlineTheme
import dev.heartline.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Glass's page and its pictures. Runs with -Pscreenshots, which gives tests the app's files; skipped in a build without the pictures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class GlassPageTest {
    @get:Rule val rule = createComposeRule()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val context = ApplicationProvider.getApplicationContext<Application>()
    @After fun stop() = scope.cancel()

    private fun settle() = repeat(10) {
        Snapshot.sendApplyNotifications(); Thread.sleep(60)
        shadowOf(Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeBy(150)
    }

    @Test fun scenesAndTheirChoices() {
        assumeTrue(GlassFaces.available(context))
        val demo = DemoController(scope)
        rule.mainClock.autoAdvance = false
        rule.setContent { HeartlineTheme(ThemeMode.LIGHT) { WatchFaceEditScreen(demo, Navigator(), FaceStyle.GLASS.key) } }
        fun view() = demo.faceDesigns.value.getValue(FaceStyle.GLASS).palette
        fun press(text: String) { rule.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick); settle() }
        settle(); assertEquals("activity_goal", view())
        press("Halfway"); assertEquals("activity_mid", view())
        press("Sea"); assertEquals("sea_calm_sunset", view())
        rule.onRoot().captureRoboImage("build/screenshots/glass/sea.png")
        press("Rough")
        listOf("Sunrise" to "sunrise", "Morning" to "morning", "Afternoon" to "afternoon", "Sunset" to "sunset", "Moonrise" to "night_early", "Night" to "night_late").forEach { (name, key) -> press(name); assertEquals("sea_rough_$key", view()) }
        assertEquals("sea_rough_night_late", view())
        // Another scene and back: the sea is as it was left.
        press("Tree"); assertEquals("tree_steady", view())
        rule.onRoot().captureRoboImage("build/screenshots/glass/tree.png")
        press("Sea"); assertEquals("sea_rough_night_late", view())
    }

    @Test fun everyViewHasItsPicturesAndBuilds() {
        assumeTrue(GlassFaces.available(context))
        val files = context.assets.list("faces/custom/glass")!!.toSet()
        GlassFaces.views.forEach { v -> assertNotNull(v, GlassFaces.small(context, v)); assertTrue(v, "$v.webp" in files && "$v-time.webp" in files) }
        for (v in listOf("activity_goal", "sea_calm_sunset")) {   // the two heights of digit pictures
            val face = GlassFaces.build(context, GlassFaces.with(FaceDesigns.default(FaceStyle.GLASS), v))
            assertNull(WatchFaceFile.problem(face)); assertEquals(FaceStyle.GLASS.id, WatchFaceFile.faceId(face)); assertTrue(QuickLz.isCompressedFace(face))
            assertTrue("$v is ${face.size / 1024} KB", face.size < 1_200_000)
            java.io.File("build/screenshots/glass/$v.bin").apply { parentFile!!.mkdirs(); writeBytes(face) }
        }
    }
}
