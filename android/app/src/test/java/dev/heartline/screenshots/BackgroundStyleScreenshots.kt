package dev.heartline.screenshots

import android.app.Application
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.heartline.app.demo.DemoController
import dev.heartline.ui.AppRoot
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.Tab
import dev.heartline.ui.components.scenes.LocalSceneHour
import dev.heartline.ui.components.scenes.LocalSceneStyle
import dev.heartline.ui.components.scenes.SceneStyle
import dev.heartline.ui.screens.today.LocalReadinessDial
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

/** The four scene tabs and one inner page in each background style (smooth, dithered, ASCII). Runs only with -Pscreenshots. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h760dp-xhdpi")
class BackgroundStyleScreenshots(private val theme: ThemeMode) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<Array<Any>> = listOf(ThemeMode.LIGHT, ThemeMode.DARK).map { arrayOf(it) }
    }

    @get:Rule val rule = createComposeRule()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before fun holdScenesStill() {
        val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    @After fun stop() = scope.cancel()

    private fun settle() {
        Snapshot.sendApplyNotifications()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        Snapshot.sendApplyNotifications()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_500)
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            rule.waitForIdle()
        }
        rule.onRoot().captureRoboImage("build/screenshots/styles/${theme.name.lowercase()}-$name.png")
    }

    private fun tab(t: Tab) = rule.onNodeWithTag("tab-${t.name}").performSemanticsAction(SemanticsActions.OnClick)

    @Test fun styles() {
        val demo = DemoController(scope).apply { prefs.update { it.copy(theme = theme) } }
        val nav = Navigator()
        var style by mutableStateOf(SceneStyle.SMOOTH)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            HeartlineTheme(theme) {
                CompositionLocalProvider(LocalSceneStyle provides style, LocalSceneHour provides 6.9f, LocalReadinessDial provides false) {
                    AppRoot(demo, nav)
                }
            }
        }
        SceneStyle.entries.forEachIndexed { i, s ->
            rule.runOnIdle { style = s }
            settle()
            val tag = "${i + 1}-${s.name.lowercase()}"
            tab(Tab.TODAY); shot("$tag-a-today")
            tab(Tab.SLEEP); shot("$tag-b-sleep")
            tab(Tab.HEART); shot("$tag-c-heart")
            tab(Tab.ACTIVITY); shot("$tag-d-activity")
            tab(Tab.TODAY)
            rule.runOnIdle { nav.push(Route.Readiness()) }
            shot("$tag-e-inner")
            rule.runOnIdle { nav.pop() }
            settle()
        }
    }
}
