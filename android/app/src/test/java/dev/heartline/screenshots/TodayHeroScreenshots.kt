package dev.heartline.screenshots

import android.app.Application
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.heartline.app.DemoController
import dev.heartline.ui.Navigator
import dev.heartline.ui.components.DaySky
import dev.heartline.ui.components.LocalDaySky
import dev.heartline.ui.components.LocalSceneHour
import dev.heartline.ui.screens.LocalReadinessDial
import dev.heartline.ui.screens.OverviewScreen
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.HeartlineTheme
import dev.heartline.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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

/** The top of Today with each sky, with the number and with the arc gauge, at sunrise. Runs only with -Pscreenshots. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h760dp-xhdpi")
class TodayHeroScreenshots(private val theme: ThemeMode) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<Array<Any>> = listOf(ThemeMode.LIGHT, ThemeMode.DARK).map { arrayOf(it) }
        val options: List<Triple<String, DaySky, Boolean>> = listOf(
            Triple("1-classic", DaySky.CLASSIC, false),
            Triple("2-horizon", DaySky.HORIZON, false),
            Triple("3-radiant", DaySky.RADIANT, false),
            Triple("4-clouds", DaySky.CLOUDS, false),
            Triple("5-horizon-dial", DaySky.HORIZON, true),
            Triple("6-radiant-dial", DaySky.RADIANT, true),
            Triple("7-clouds-dial", DaySky.CLOUDS, true),
        )
    }

    @get:Rule val rule = createComposeRule()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before fun holdScenesStill() {
        val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    @After fun stop() = scope.cancel()

    @Test fun heroes() {
        val demo = DemoController(scope)
        var which by mutableIntStateOf(0)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val (_, sky, dial) = options[which]
            HeartlineTheme(theme) {
                CompositionLocalProvider(LocalDaySky provides sky, LocalReadinessDial provides dial, LocalSceneHour provides 7.2f) {
                    Box(Modifier.fillMaxSize().background(HL.colors.paper)) { OverviewScreen(demo, Navigator()) {} }
                }
            }
        }
        options.forEachIndexed { i, (name, _, _) ->
            rule.runOnIdle { which = i }
            Snapshot.sendApplyNotifications()
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(1_500)
            repeat(3) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                rule.waitForIdle()
            }
            rule.onRoot().captureRoboImage("build/screenshots/today-hero/${theme.name.lowercase()}-$name.png")
        }
    }
}
