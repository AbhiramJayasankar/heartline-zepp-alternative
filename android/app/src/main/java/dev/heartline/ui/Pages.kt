package dev.heartline.ui

import dev.heartline.ui.screens.activity.ActivityScreen
import dev.heartline.ui.screens.activity.CaptureResultScreen
import dev.heartline.ui.screens.activity.CaptureScreen
import dev.heartline.ui.screens.activity.GymLogScreen
import dev.heartline.ui.screens.activity.TrendsScreen
import dev.heartline.ui.screens.activity.WorkoutScreen
import dev.heartline.ui.screens.ai.AiModelsScreen
import dev.heartline.ui.screens.ai.AiPageScreen
import dev.heartline.ui.screens.ai.AlexaPageScreen
import dev.heartline.ui.screens.ai.AlexaScreen
import dev.heartline.ui.screens.ai.AlexaToolScreen
import dev.heartline.ui.screens.ai.AlexaTurnScreen
import dev.heartline.ui.screens.faces.FaceStoreScreen
import dev.heartline.ui.screens.faces.StoreFaceScreen
import dev.heartline.ui.screens.faces.WatchFaceEditScreen
import dev.heartline.ui.screens.faces.WatchFacesScreen
import dev.heartline.ui.screens.heart.DayMetric
import dev.heartline.ui.screens.heart.DayScreen
import dev.heartline.ui.screens.heart.HeartScreen
import dev.heartline.ui.screens.heart.TrendDetailScreen
import dev.heartline.ui.screens.sleep.SleepScreen
import dev.heartline.ui.screens.today.CheckResultScreen
import dev.heartline.ui.screens.today.CheckRunScreen
import dev.heartline.ui.screens.today.HealthAgeScreen
import dev.heartline.ui.screens.today.InsightsScreen
import dev.heartline.ui.screens.today.OverviewScreen
import dev.heartline.ui.screens.today.ReadinessScreen
import dev.heartline.ui.screens.watch.AgpsScreen
import dev.heartline.ui.screens.watch.AlarmsScreen
import dev.heartline.ui.screens.watch.BatteryScreen
import dev.heartline.ui.screens.watch.DataScreen
import dev.heartline.ui.screens.watch.DiaryScreen
import dev.heartline.ui.screens.watch.EventsScreen
import dev.heartline.ui.screens.watch.ForwardingScreen
import dev.heartline.ui.screens.watch.HealthConnectScreen
import dev.heartline.ui.screens.watch.KeepRunningScreen
import dev.heartline.ui.screens.watch.NotesScreen
import dev.heartline.ui.screens.watch.NumbersScreen
import dev.heartline.ui.screens.watch.PhoneLinkScreen
import dev.heartline.ui.screens.watch.PreferencesScreen
import dev.heartline.ui.screens.watch.ProfileScreen
import dev.heartline.ui.screens.watch.RemindersScreen
import dev.heartline.ui.screens.watch.ScreenUseScreen
import dev.heartline.ui.screens.watch.SendNotificationScreen
import dev.heartline.ui.screens.watch.SendToWatchScreen
import dev.heartline.ui.screens.watch.SensorsScreen
import dev.heartline.ui.screens.watch.VibrationScreen
import dev.heartline.ui.screens.watch.WatchHubScreen
import dev.heartline.ui.screens.watch.WatchMenuScreen
import dev.heartline.ui.screens.watch.WatchSettingsScreen
import dev.heartline.ui.screens.watch.WeatherScreen
import dev.heartline.ui.screens.watch.WhoWroteScreen
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.heartline.app.HeartlineController
import dev.heartline.ui.screens.*

/**
 * The tabs. One stays built once it has been opened, hidden and paused while another page shows, so going back to it only
 * has to show it: building one takes about a tenth of a second on a mid-range phone. [shown] is false under an inner page.
 */
@Composable
internal fun TabPages(tab: Tab, shown: Boolean, modifier: Modifier = Modifier, page: @Composable (Tab) -> Unit) {
    val opened = remember { mutableSetOf<Tab>() }
    val first = opened.isEmpty()
    opened += tab
    Box(modifier) {
        for (t in Tab.entries) if (t in opened) key(t) {
            val on = shown && t == tab
            val alpha = remember { Animatable(if (first) 1f else 0f) }
            LaunchedEffect(on) { alpha.animateTo(if (on) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow)) }
            val fading by remember { derivedStateOf { alpha.value > 0.005f } }
            // A hidden tab isn't placed at all, so it is neither drawn nor touched nor read out.
            Box(Modifier.fillMaxSize().layout { m, cs ->
                val pl = m.measure(cs)
                layout(pl.width, pl.height) { if (on || fading) pl.placeWithLayer(0, 0, if (on) 1f else 0f) { this.alpha = alpha.value } }
            }) { WhileShown(on) { page(t) } }
        }
    }
}

/** [content] with a lifecycle that is only running while [shown]: what it watches and its clocks rest until then. */
@Composable
private fun WhileShown(shown: Boolean, content: @Composable () -> Unit) {
    val parent = LocalLifecycleOwner.current
    val own = remember { object : LifecycleOwner { override val lifecycle = LifecycleRegistry(this) } }
    DisposableEffect(parent, shown) {
        val follow = LifecycleEventObserver { _, _ ->
            own.lifecycle.currentState = minOf(parent.lifecycle.currentState, if (shown) Lifecycle.State.RESUMED else Lifecycle.State.CREATED).coerceAtLeast(Lifecycle.State.CREATED)
        }
        parent.lifecycle.addObserver(follow)
        onDispose { parent.lifecycle.removeObserver(follow) }
    }
    CompositionLocalProvider(LocalLifecycleOwner provides own, content = content)
}

/** The page [target] (a [Tab] or a [Route]) stands for. */
@Composable
internal fun PageOf(target: Any, controller: HeartlineController, nav: Navigator, onTab: (Tab) -> Unit) {
    when (target) {
        Tab.TODAY -> OverviewScreen(controller, nav, onTab)
        Tab.SLEEP -> SleepScreen(controller, nav)
        Tab.HEART -> HeartScreen(controller, nav)
        Tab.ACTIVITY -> ActivityScreen(controller, nav)
        Route.Trends -> TrendsScreen(controller, nav) { nav.pop() }
        Route.HealthAge -> HealthAgeScreen(controller, nav)
        Route.Insights -> InsightsScreen(controller, nav)
        Route.AiModels -> AiModelsScreen(controller, nav)
        is Route.AiPage -> AiPageScreen(controller, target.page, nav)
        Tab.WATCH -> WatchHubScreen(controller, nav)
        Route.SendNotification -> SendNotificationScreen(controller, nav)
        Route.CheckRun -> CheckRunScreen(controller, nav)
        is Route.CheckResult -> CheckResultScreen(controller, target.id, nav)
        is Route.Workout -> WorkoutScreen(controller, target, nav)
        Route.GymLog -> GymLogScreen(controller, nav)
        is Route.GymLogAt -> GymLogScreen(controller, nav, target.session)
        Route.Sensors -> SensorsScreen(controller, nav)
        Route.Agps -> AgpsScreen(controller, nav)
        Route.SendToWatch -> SendToWatchScreen(controller, nav)
        Route.WatchFaces -> WatchFacesScreen(controller, nav)
        Route.FaceStore -> FaceStoreScreen(controller, nav)
        is Route.StoreFace -> StoreFaceScreen(controller, nav, target.id)
        is Route.WatchFaceEdit -> WatchFaceEditScreen(controller, nav, target.style)
        Route.WatchSettings -> WatchSettingsScreen(controller, nav)
        Route.Notes -> NotesScreen(controller, nav)
        is Route.Readiness -> ReadinessScreen(controller, target.focus, nav)
        Route.WatchMenu -> WatchMenuScreen(controller, nav)
        Route.Vibration -> VibrationScreen(controller, nav)
        Route.Battery -> BatteryScreen(controller, nav)
        Route.ScreenUse -> ScreenUseScreen(controller, nav)
        Route.Diary -> DiaryScreen(controller, nav)
        Route.WhoWrote -> WhoWroteScreen(controller, nav)
        Route.Numbers -> NumbersScreen(controller, nav)
        Route.Alexa -> AlexaScreen(controller, nav)
        is Route.AlexaPage -> AlexaPageScreen(controller, target.page, nav)
        is Route.AlexaTurn -> AlexaTurnScreen(controller, target.at, nav)
        is Route.AlexaTool -> AlexaToolScreen(controller, target.name, nav)
        Route.Forwarding -> ForwardingScreen(controller, nav)
        Route.Data -> DataScreen(controller, nav)
        Route.Profile -> ProfileScreen(controller, nav)
        Route.Preferences -> PreferencesScreen(controller, nav)
        Route.Events -> EventsScreen(controller, nav)
        Route.KeepRunning -> KeepRunningScreen(controller, nav)
        Route.Weather -> WeatherScreen(controller, nav)
        Route.Alarms -> AlarmsScreen(controller, nav)
        Route.Reminders -> RemindersScreen(controller, nav)
        Route.PhoneLink -> PhoneLinkScreen(controller, nav)
        Route.HealthConnect -> HealthConnectScreen(controller, nav)
        Route.Capture -> CaptureScreen(controller, nav)
        is Route.CaptureResult -> CaptureResultScreen(controller, target.id, nav, target.focus)
        is Route.Trend -> TrendDetailScreen(controller, target.key, nav)
        is Route.Day -> DayScreen(controller, DayMetric.valueOf(target.metric), target.epochDay, nav)
    }
}
