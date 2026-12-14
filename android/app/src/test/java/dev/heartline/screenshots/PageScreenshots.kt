package dev.heartline.screenshots

import android.app.Application
import android.os.Looper
import android.provider.Settings
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import dev.heartline.ui.components.LocalHeroScenes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.heartline.app.DemoController
import dev.heartline.service.FaceStyle
import dev.heartline.ui.AppRoot
import dev.heartline.ui.Navigator
import dev.heartline.ui.Tab
import dev.heartline.ui.screens.WatchFaceEditScreen
import dev.heartline.ui.theme.HeartlineTheme
import dev.heartline.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.update
import java.time.Duration
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pictures of each tab, and the always-on editor, in every theme, over the demo data. Not a check: they only run with
 * -Pscreenshots (the on-demand Screenshots workflow) and land in app/build/screenshots/<theme>/. Scenes are held still, as
 * with the phone's animations turned off, so every run draws the same frame.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class PageScreenshots(private val theme: ThemeMode) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<Array<Any>> = ThemeMode.entries.filter { it != ThemeMode.SYSTEM }.map { arrayOf(it) }
    }

    @get:Rule val rule = createComposeRule()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before fun holdScenesStill() {
        val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    @After fun stop() = scope.cancel()

    private fun demo() = DemoController(scope).apply { prefs.update { it.copy(theme = theme) } }

    private fun shot(name: String) {
        // Hand the last change (a tab switched) to Compose before moving the clock; otherwise the frames run with
        // nothing to redraw and the picture shows the page before.
        Snapshot.sendApplyNotifications()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_500)
        // Let the window draw the new frame too (Robolectric's main looper is paused), or the picture is the one before.
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            rule.waitForIdle()
        }
        rule.onRoot().captureRoboImage("build/screenshots/${theme.name.lowercase()}/$name.png")
    }

    @Test fun tabs() {
        val demo = demo()
        rule.mainClock.autoAdvance = false
        rule.setContent { CompositionLocalProvider(LocalHeroScenes provides true) { HeartlineTheme(theme) { AppRoot(demo) } } }
        Tab.entries.forEachIndexed { i, tab ->
            // The tab's own click action, not a tap: a tap here only showed the press and left the old tab up.
            if (i > 0) rule.onNodeWithTag("tab-${tab.name}").performSemanticsAction(SemanticsActions.OnClick)
            shot("${i + 1}-${tab.name.lowercase()}")
        }
    }

    // A tall window, to see each tab's scene carried down the page.
    @Config(qualifiers = "w412dp-h2200dp-xhdpi")
    @Test fun tallTabs() {
        val demo = demo()
        rule.mainClock.autoAdvance = false
        rule.setContent { CompositionLocalProvider(LocalHeroScenes provides true) { HeartlineTheme(theme) { AppRoot(demo) } } }
        Tab.entries.forEachIndexed { i, tab ->
            if (i > 0) rule.onNodeWithTag("tab-${tab.name}").performSemanticsAction(SemanticsActions.OnClick)
            shot("${i + 1}-tall-${tab.name.lowercase()}")
        }
    }

    // A tall window, so the whole always-on panel, down to the new colour picker, is in one picture.
    @Config(qualifiers = "w412dp-h1500dp-xhdpi")
    @Test fun alwaysOnEditor() {
        val demo = demo()
        // Complications shown on the always-on screen, in one colour, so the new picker is open.
        demo.faceDesigns.update { all -> all.mapValues { (_, d) -> d.copy(aod = d.aod.copy(complications = true, complicationColour = 0xFF7FD1FF.toInt())) } }
        rule.mainClock.autoAdvance = false
        rule.setContent { HeartlineTheme(theme) { WatchFaceEditScreen(demo, Navigator(), FaceStyle.entries.first().key) } }
        rule.onAllNodesWithText("Always-on").onFirst().performSemanticsAction(SemanticsActions.OnClick)
        // The face preview is drawn off the main thread, in real time: give it a few seconds.
        repeat(20) {
            Thread.sleep(150)
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeBy(100)
        }
        shot("6-always-on")
    }

    // Each always-on complication in its own colour, one picked to change (the tall window shows the picker).
    @Config(qualifiers = "w412dp-h1500dp-xhdpi")
    @Test fun alwaysOnEachColour() {
        val demo = demo()
        val tints = listOf(0xFFFF7A59, 0xFF7FD1FF, 0xFF9BE15D, 0xFFF5C542, 0xFFC08CFF, 0xFFFF6FA8).map { it.toInt() }
        demo.faceDesigns.update { all -> all.mapValues { (_, d) ->
            val slots = d.slots.entries.mapIndexed { i, (k, v) -> k to v.copy(colour = tints[i % tints.size]) }.toMap()
            d.copy(aod = d.aod.copy(complications = true, own = true, sides = d.sides, pills = d.pills, slots = slots, complicationColour = null))
        } }
        rule.mainClock.autoAdvance = false
        rule.setContent { HeartlineTheme(theme) { WatchFaceEditScreen(demo, Navigator(), FaceStyle.entries.first().key) } }
        rule.onAllNodesWithText("Always-on").onFirst().performSemanticsAction(SemanticsActions.OnClick)
        repeat(20) {
            Thread.sleep(150)
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeBy(100)
        }
        shot("7-always-on-each-colour")
    }
}
