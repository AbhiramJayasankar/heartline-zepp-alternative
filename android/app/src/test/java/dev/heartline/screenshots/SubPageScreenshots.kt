package dev.heartline.screenshots

import android.app.Application
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.heartline.app.demo.DemoController
import dev.heartline.ui.AppRoot
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.screens.ai.AlexaPages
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
 * Pictures of the inner pages (details, hubs and settings) in a light, a dark and the black theme, in a tall window so most
 * of each page is in one picture. Like [PageScreenshots], they run only with -Pscreenshots.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h1400dp-xhdpi")
class SubPageScreenshots(private val theme: ThemeMode) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<Array<Any>> = listOf(ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.BLACK).map { arrayOf(it) }

        val pages: List<Pair<String, Route>> = listOf(
            "readiness" to Route.Readiness(),
            "trends" to Route.Trends,
            "health-age" to Route.HealthAge,
            "insights" to Route.Insights,
            "gym-log" to Route.GymLog,
            "watch-faces" to Route.WatchFaces,
            "watch-settings" to Route.WatchSettings,
            "preferences" to Route.Preferences,
            "profile" to Route.Profile,
            "data" to Route.Data,
            "ai-models" to Route.AiModels,
            "alexa" to Route.Alexa,
            "battery" to Route.Battery,
            "screen-use" to Route.ScreenUse,
            "diary" to Route.Diary,
            "who-wrote" to Route.WhoWrote,
            "numbers" to Route.Numbers,
            "ask-claude" to Route.AlexaPage(AlexaPages.CLAUDE),
        )
    }

    @get:Rule val rule = createComposeRule()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before fun holdScenesStill() {
        val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    @After fun stop() = scope.cancel()

    private fun shot(name: String) {
        Snapshot.sendApplyNotifications()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_500)
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            rule.waitForIdle()
        }
        rule.onRoot().captureRoboImage("build/screenshots/pages-${theme.name.lowercase()}/$name.png")
    }

    @Test fun innerPages() {
        val demo = DemoController(scope).apply { prefs.update { it.copy(theme = theme) } }
        val nav = Navigator()
        rule.mainClock.autoAdvance = false
        rule.setContent { HeartlineTheme(theme) { AppRoot(demo, nav) } }
        pages.forEachIndexed { i, (name, route) ->
            rule.runOnIdle { nav.stack.clear(); nav.push(route) }
            shot("${(i + 1).toString().padStart(2, '0')}-$name")
        }
    }
}
