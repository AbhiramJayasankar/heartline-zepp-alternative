package dev.heartline.screenshots

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import dev.heartline.app.demo.DemoController
import dev.heartline.service.faces.FaceDesign
import dev.heartline.service.faces.FaceDesigns
import dev.heartline.service.faces.FaceStyle
import dev.heartline.service.faces.FaceTheme
import dev.heartline.ui.Navigator
import dev.heartline.ui.screens.faces.WatchFaceEditScreen
import dev.heartline.ui.theme.HeartlineTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Saving, renaming and deleting a colour set from the Colours tab. Runs with -Pscreenshots, like the other page tests. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h1500dp-xhdpi")
class FaceThemesTest {
    @get:Rule val rule = createComposeRule()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun stop() = scope.cancel()

    /** Weave with a colour of its own on every part. */
    private val mixed: FaceDesign = FaceDesigns.default(FaceStyle.WEAVE).let { d ->
        val tints = listOf(0xFFFF7A59, 0xFF7FD1FF, 0xFF9BE15D, 0xFFF5C542).map { it.toInt() }
        d.copy(colours = d.colours.copy(top = 0xFF123456.toInt(), digits = 0xFFABCDEF.toInt()), glow = 1.37f,
            slots = d.slots.entries.mapIndexed { i, (k, v) -> k to v.copy(colour = tints[i % tints.size]) }.toMap())
    }

    /** Lets state reach the page and moves the clock on; the demo's own flows run in real time. */
    private fun settle() = repeat(6) {
        Snapshot.sendApplyNotifications()
        Thread.sleep(30)
        shadowOf(Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeBy(150)
    }

    @Test fun savedRenamedAndDeletedFromTheColoursTab() {
        val demo = DemoController(scope)
        rule.mainClock.autoAdvance = false   // the page keeps animating, so it never goes idle
        rule.setContent { HeartlineTheme { WatchFaceEditScreen(demo, Navigator(), FaceStyle.WEAVE.key) } }
        fun press(text: String) { rule.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick); settle() }
        settle(); press("Colours")
        rule.onNodeWithText("Save these").assertDoesNotExist()   // the face's own set is on
        demo.setFaceDesign(mixed)
        settle()
        press("Save these")
        rule.onNode(hasSetTextAction()).performTextReplacement("Night run"); settle()
        press("Save")
        assertEquals(listOf(FaceTheme.of("Night run", mixed)), demo.faceThemes.value)
        rule.onNodeWithText("Save these").assertDoesNotExist()
        press("Rose")
        rule.onNodeWithText("Rename").assertDoesNotExist()
        press("Night run")
        assertEquals(mixed, demo.faceDesigns.value.getValue(FaceStyle.WEAVE))
        press("Rename")
        rule.onNode(hasSetTextAction()).performTextReplacement("Dusk run"); settle()
        press("Save")
        assertEquals(listOf("Dusk run"), demo.faceThemes.value.map { it.name })
        press("Delete Dusk run")
        assertTrue(demo.faceThemes.value.isEmpty())
        rule.onNodeWithText("Save these").assertExists()
    }
}
