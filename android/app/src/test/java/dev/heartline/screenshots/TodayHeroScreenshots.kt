package dev.heartline.screenshots

import android.app.Application
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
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
import dev.heartline.app.demo.DemoController
import dev.heartline.ui.Navigator
import dev.heartline.ui.components.scenes.DaySky
import dev.heartline.ui.components.scenes.LocalDaySky
import dev.heartline.ui.components.scenes.LocalSceneHour
import dev.heartline.ui.screens.today.LocalReadinessDial
import dev.heartline.ui.screens.today.OverviewScreen
import dev.heartline.ui.screens.watch.TodayLookOptions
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

/** The top of Today, hills and dial, at seven hours of the day, and the Look and units rows that choose them. Runs only with -Pscreenshots. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h760dp-xhdpi")
class TodayHeroScreenshots(private val theme: ThemeMode) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<Array<Any>> = listOf(ThemeMode.LIGHT, ThemeMode.DARK).map { arrayOf(it) }
        /** The hills and the dial through the day. */
        val hours: List<Pair<String, Float>> = listOf(
            "1-before-dawn" to 5.6f, "2-sunrise" to 6.8f, "3-morning" to 8.5f, "4-midday" to 13f,
            "5-sunset" to 18.2f, "6-dusk" to 19.2f, "7-night" to 22.5f,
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
            HeartlineTheme(theme) {
                if (which == hours.size) {
                    Box(Modifier.fillMaxSize().background(HL.colors.paper)) { Column(Modifier.padding(20.dp)) { TodayLookOptions() } }
                } else CompositionLocalProvider(LocalDaySky provides DaySky.HORIZON, LocalReadinessDial provides false, LocalSceneHour provides hours[which].second) {
                    Box(Modifier.fillMaxSize().background(HL.colors.paper)) { OverviewScreen(demo, Navigator()) {} }
                }
            }
        }
        (hours.map { it.first } + "8-look-and-units").forEachIndexed { i, name ->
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
