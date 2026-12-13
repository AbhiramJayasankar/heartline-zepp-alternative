package dev.heartline.screenshots

import android.app.Application
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import dev.heartline.ui.screens.TodayCockpit
import dev.heartline.ui.screens.TodayPoster
import dev.heartline.ui.screens.TodayRibbon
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

/** The Today page directions (Cockpit, Day ribbon, Poster), whole, in a light and a dark theme. Runs only with -Pscreenshots. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h2000dp-xhdpi")
class TodayDirectionScreenshots(private val theme: ThemeMode) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<Array<Any>> = listOf(ThemeMode.LIGHT, ThemeMode.DARK).map { arrayOf(it) }
        val names = listOf("cockpit", "ribbon", "poster")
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
        rule.mainClock.advanceTimeBy(2_500)
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            rule.waitForIdle()
        }
        rule.onRoot().captureRoboImage("build/screenshots/today-directions/${theme.name.lowercase()}-$name.png")
    }

    @Test fun directions() {
        val demo = DemoController(scope)
        var which by mutableIntStateOf(0)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            HeartlineTheme(theme) {
                Box(Modifier.fillMaxSize().background(HL.colors.paper)) {
                    when (which) {
                        0 -> TodayCockpit(demo)
                        1 -> TodayRibbon(demo)
                        else -> TodayPoster(demo)
                    }
                }
            }
        }
        names.forEachIndexed { i, name ->
            rule.runOnIdle { which = i }
            shot(name)
        }
    }
}
