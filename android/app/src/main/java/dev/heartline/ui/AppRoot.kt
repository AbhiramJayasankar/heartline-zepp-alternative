package dev.heartline.ui


import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.ui.screens.ActivityScreen
import dev.heartline.ui.screens.CheckResultScreen
import dev.heartline.ui.screens.CheckRunScreen
import dev.heartline.ui.screens.DataScreen
import dev.heartline.ui.screens.EventsScreen
import dev.heartline.ui.screens.ForwardingScreen
import dev.heartline.ui.screens.HeartScreen
import dev.heartline.ui.screens.OnboardingScreen
import dev.heartline.ui.screens.PreferencesScreen
import dev.heartline.ui.screens.ProfileScreen
import dev.heartline.ui.screens.SensorsScreen
import dev.heartline.ui.screens.TrendsScreen
import dev.heartline.ui.screens.WatchSettingsScreen
import dev.heartline.ui.screens.WatchMenuScreen
import dev.heartline.ui.screens.VibrationScreen
import dev.heartline.ui.screens.WorkoutScreen
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.hue
import dev.heartline.ui.components.paperGrain

/** The colour each tab is marked in on the bar: its part of health's hue. */
@Composable
private fun Tab.hue(): androidx.compose.ui.graphics.Color = HL.colors.let { c ->
    when (this) {
        Tab.TODAY -> c.warn; Tab.SLEEP -> c.hue(dev.heartline.ui.theme.Area.SLEEP); Tab.HEART -> c.pulse
        Tab.ACTIVITY -> c.ok; Tab.WATCH -> c.oxygen
    }
}

enum class Tab(val label: String, val icon: ImageVector) {
    TODAY("Today", Icons.today), SLEEP("Sleep", Icons.sleep), HEART("Heart", Icons.heart), ACTIVITY("Activity", Icons.activity),
    WATCH("Watch", Icons.watch),
}

/** Screens pushed on top of a tab. */
sealed interface Route {
    /** A-GPS for the watch's GPS. */
    data object Agps : Route
    data object WatchFaces : Route
    /** One face's edit page, by [dev.heartline.service.FaceStyle.key]. */
    data class WatchFaceEdit(val style: String) : Route
    data object CheckRun : Route
    data class CheckResult(val id: String) : Route
    data class Workout(val start: Long, val epochDay: Long) : Route
    data object Sensors : Route
    data object WatchSettings : Route
    data object Notes : Route
    /** How readiness and the other Today scores are worked out; [focus] scrolls to one factor or score. */
    data class Readiness(val focus: String? = null) : Route
    data object WatchMenu : Route
    data object Vibration : Route
    data object Alexa : Route
    /** A page of the Alexa settings (AlexaPages). */
    data class AlexaPage(val page: String) : Route
    /** A question in the conversation log, by its time in epoch milliseconds. */
    data class AlexaTurn(val at: Long) : Route
    data class AlexaTool(val name: String) : Route
    data object Forwarding : Route
    data object Data : Route
    data object Profile : Route
    data object Preferences : Route
    data object Events : Route
    data object KeepRunning : Route
    data object Weather : Route
    data object Alarms : Route
    data object Reminders : Route
    data object PhoneLink : Route
    data object HealthConnect : Route
    data object Capture : Route
    /** A capture's analysis; [focus] is an exercise name to scroll to. */
    data class CaptureResult(val id: String, val focus: String? = null) : Route
    /** A day detail page; [metric] is a DayMetric name. */
    data class Day(val metric: String, val epochDay: Long) : Route
    data class Trend(val key: String) : Route
    data object Trends : Route
    data object HealthAge : Route
    data object Insights : Route
    /** Heartline's AI providers, keys, models and each feature's fallbacks. */
    data object AiModels : Route
    /** A page under AI models (AiPages). */
    data class AiPage(val page: String) : Route
    data object SendNotification : Route
    data object GymLog : Route
    /** The gym log opened on one session ("date|name"), scrolled to it: a link from a recording's exercise. */
    data class GymLogAt(val session: String) : Route
}

class Navigator {
    val stack = mutableStateListOf<Route>()
    fun push(r: Route) { stack.add(r) }
    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
    fun replace(r: Route) { pop(); push(r) }
    /** Set by [AppRoot]: switches the bottom tab. */
    internal var tabSwitch: (Tab) -> Unit = {}
    /** A section the shown tab should scroll to and outline (see [dev.heartline.ui.screens.section]); cleared once done. */
    var focus by androidx.compose.runtime.mutableStateOf<String?>(null)
    /** Set by [AppRoot]: the bottom tab showing now. */
    internal var currentTab: () -> Tab = { Tab.TODAY }
    /** Where Back goes after a returnable [toTab]: the screens that were open and the tab under them. */
    private var returnTo by androidx.compose.runtime.mutableStateOf<Pair<List<Route>, Tab>?>(null)
    val canReturn: Boolean get() = returnTo != null && stack.isEmpty()
    /** Kept here so the Trends page comes back where you left it. */
    val trendsScroll = androidx.compose.foundation.ScrollState(0)

    /**
     * Closes any pushed screens and shows [t], scrolled to [focus] if given. With [returnable], Back from that tab
     * reopens the screens that were open (a Trends card, say), instead of leaving the app.
     */
    fun toTab(t: Tab, focus: String? = null, returnable: Boolean = false) {
        returnTo = if (returnable && stack.isNotEmpty()) stack.toList() to currentTab() else null
        stack.clear(); this.focus = focus; tabSwitch(t)
    }
    fun returnBack() { val r = returnTo ?: return; returnTo = null; focus = null; tabSwitch(r.second); stack.addAll(r.first) }
    /** Choosing a tab yourself forgets the way back. */
    fun forgetReturn() { returnTo = null; focus = null }
}

@Composable
fun AppRoot(controller: HeartlineController, nav: Navigator = remember { Navigator() }) {
    val prefs by controller.prefs.collectAsStateWithLifecycle()
    if (!prefs.onboarded) {
        OnboardingScreen(controller)
        return
    }
    var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
    nav.tabSwitch = { tab = it }
    nav.currentTab = { tab }
    BackHandler(enabled = nav.stack.isNotEmpty()) { nav.pop() }
    BackHandler(enabled = nav.canReturn) { nav.returnBack() }
    // Back on any other tab goes to Today first, rather than leaving the app.
    BackHandler(enabled = nav.stack.isEmpty() && !nav.canReturn && tab != Tab.TODAY) { tab = Tab.TODAY }
    val c = HL.colors
    val top = nav.stack.lastOrNull()
    val tabScroll = remember { Tab.entries.associateWith { androidx.compose.foundation.ScrollState(0) } }
    // Each tab, and each screen in the back stack, keeps its own state (the day it shows, how far it is scrolled, what is
    // open) while another screen is on top; Back returns to it as it was. A screen's state goes when it is closed.
    val saved = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val routeKeys = remember { mutableSetOf<String>() }
    val liveKeys = nav.stack.mapIndexed { i, r -> "route:$i:$r" }.toSet()
    androidx.compose.runtime.SideEffect {
        (routeKeys - liveKeys).forEach { saved.removeState(it) }
        routeKeys.retainAll(liveKeys); routeKeys += liveKeys
    }

    Scaffold(
        containerColor = c.paper,
        // Screens draw behind the status bar themselves (full-bleed headers), and main tabs scroll behind the floating capsule.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (top == null) {
                FloatingTabBar(tab) { t -> nav.forgetReturn(); tab = t }
            }
        },
    ) { inner ->
        Box(Modifier.fillMaxSize().paperGrain().then(if (top != null) Modifier.navigationBarsPadding() else Modifier)) {
            val ringing by controller.phoneLink.collectAsStateWithLifecycle()
            val capturing by controller.captureRun.collectAsStateWithLifecycle()
            val checking by controller.hrvCheck.collectAsStateWithLifecycle()
            val manualCheck by controller.checkRun.collectAsStateWithLifecycle()
            val showCapture = capturing != null && top != Route.Capture
            val showManualCheck = manualCheck?.let { it.result == null && it.error == null } == true && top != Route.CheckRun
            val hasFloatingBanner = showCapture || checking != null || showManualCheck
            // Main tabs overlay floating pills over the full-bleed hero below the status bar so the hero never shifts;
            // detail routes and find-phone fall back to in-flow placement so back buttons and titles are never covered.
            val inFlowBanners = ringing.findPhoneRinging || (top != null && hasFloatingBanner)
            val covered = ringing.findPhoneRinging || inFlowBanners
            val showFloatingOverlay = !inFlowBanners && hasFloatingBanner
            var floatingBannerHeightPx by remember { mutableIntStateOf(0) }
            val floatingBannerHeight = if (showFloatingOverlay) with(LocalDensity.current) { floatingBannerHeightPx.toDp() } else 0.dp

            @Composable
            fun ActiveBanners(modifier: Modifier = Modifier) {
                Column(modifier) {
                    dev.heartline.ui.screens.FindPhoneBanner(controller)
                    val pills = @Composable {
                        if (showCapture) dev.heartline.ui.screens.CaptureBanner(controller) { nav.push(Route.Capture) }
                        if (showManualCheck) dev.heartline.ui.screens.ManualCheckBanner(controller) {
                            if (top != Route.CheckRun) {
                                nav.stack.removeAll { it == Route.CheckRun }
                                nav.push(Route.CheckRun)
                            }
                        }
                        dev.heartline.ui.screens.HrvCheckBanner(controller) { night -> nav.stack.clear(); tab = if (night) Tab.SLEEP else Tab.HEART }
                    }
                    if (!ringing.findPhoneRinging) {
                        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(top = 4.dp)) {
                            pills()
                        }
                    } else {
                        pills()
                    }
                }
            }

            Column(Modifier.fillMaxSize()) {
                if (inFlowBanners) ActiveBanners(Modifier.fillMaxWidth())
                androidx.compose.runtime.CompositionLocalProvider(
                    dev.heartline.ui.screens.LocalStatusBarCovered provides covered,
                    dev.heartline.ui.screens.LocalFloatingBannerHeight provides floatingBannerHeight,
                    dev.heartline.ui.screens.LocalBottomBarPadding provides inner.calculateBottomPadding(),
                    dev.heartline.ui.components.LocalPageAccent provides tab.hue(),
                ) {
                // No size animation: the area shrinks when the tab bar comes back, and while it animated, the page (taller than
                // its space) was centred in it, so going back started it half the bar's height too high and slid it down.
                AnimatedContent(targetState = top ?: tab, modifier = Modifier.weight(1f).fillMaxWidth(), transitionSpec = { (fadeIn() togetherWith fadeOut()) using null }, label = "screen") { target ->
                val stateKey = if (target is Tab) "tab:${target.name}" else "route:${nav.stack.lastIndexOf(target).coerceAtLeast(0)}:$target"
                saved.SaveableStateProvider(stateKey) {
                Column(Modifier.fillMaxSize()) {
                    val syncUi by controller.sync.collectAsStateWithLifecycle()
                    val link by controller.connection.collectAsStateWithLifecycle()
                    // Pulling down a tab syncs the watch, or reconnects it first when the link is down.
                    val pageRefresh = (target as? Tab)?.let { dev.heartline.ui.screens.PageRefresh(syncUi.running) {
                        if (link.state == dev.heartline.app.LinkState.CONNECTED) controller.syncNow() else controller.connect()
                    } }
                    androidx.compose.runtime.CompositionLocalProvider(dev.heartline.ui.screens.LocalTabScroll provides (target as? Tab)?.let { tabScroll[it] },
                        dev.heartline.ui.screens.LocalPageRefresh provides pageRefresh) {
                    when (target) {
                        Tab.TODAY -> dev.heartline.ui.screens.OverviewScreen(controller, nav) { tab = it }
                        Tab.SLEEP -> dev.heartline.ui.screens.SleepScreen(controller, nav)
                        Tab.HEART -> HeartScreen(controller, nav)
                        Tab.ACTIVITY -> ActivityScreen(controller, nav)
                        Route.Trends -> TrendsScreen(controller, nav) { nav.pop() }
                        Route.HealthAge -> dev.heartline.ui.screens.HealthAgeScreen(controller, nav)
                        Route.Insights -> dev.heartline.ui.screens.InsightsScreen(controller, nav)
                        Route.AiModels -> dev.heartline.ui.screens.AiModelsScreen(controller, nav)
                        is Route.AiPage -> dev.heartline.ui.screens.AiPageScreen(controller, target.page, nav)
                        Tab.WATCH -> dev.heartline.ui.screens.WatchHubScreen(controller, nav)
                        Route.SendNotification -> dev.heartline.ui.screens.SendNotificationScreen(controller, nav)
                        Route.CheckRun -> CheckRunScreen(controller, nav)
                        is Route.CheckResult -> CheckResultScreen(controller, target.id, nav)
                        is Route.Workout -> WorkoutScreen(controller, target, nav)
                        Route.GymLog -> dev.heartline.ui.screens.GymLogScreen(controller, nav)
                        is Route.GymLogAt -> dev.heartline.ui.screens.GymLogScreen(controller, nav, target.session)
                        Route.Sensors -> SensorsScreen(controller, nav)
                        Route.Agps -> dev.heartline.ui.screens.AgpsScreen(controller, nav)
                        Route.WatchFaces -> dev.heartline.ui.screens.WatchFacesScreen(controller, nav)
                        is Route.WatchFaceEdit -> dev.heartline.ui.screens.WatchFaceEditScreen(controller, nav, target.style)
                        Route.WatchSettings -> WatchSettingsScreen(controller, nav)
                        Route.Notes -> dev.heartline.ui.screens.NotesScreen(controller, nav)
                        is Route.Readiness -> dev.heartline.ui.screens.ReadinessScreen(controller, target.focus, nav)
                        Route.WatchMenu -> WatchMenuScreen(controller, nav)
                        Route.Vibration -> VibrationScreen(controller, nav)
                        Route.Alexa -> dev.heartline.ui.screens.AlexaScreen(controller, nav)
                        is Route.AlexaPage -> dev.heartline.ui.screens.AlexaPageScreen(controller, target.page, nav)
                        is Route.AlexaTurn -> dev.heartline.ui.screens.AlexaTurnScreen(controller, target.at, nav)
                        is Route.AlexaTool -> dev.heartline.ui.screens.AlexaToolScreen(controller, target.name, nav)
                        Route.Forwarding -> ForwardingScreen(controller, nav)
                        Route.Data -> DataScreen(controller, nav)
                        Route.Profile -> ProfileScreen(controller, nav)
                        Route.Preferences -> PreferencesScreen(controller, nav)
                        Route.Events -> EventsScreen(controller, nav)
                        Route.KeepRunning -> dev.heartline.ui.screens.KeepRunningScreen(controller, nav)
                        Route.Weather -> dev.heartline.ui.screens.WeatherScreen(controller, nav)
                        Route.Alarms -> dev.heartline.ui.screens.AlarmsScreen(controller, nav)
                        Route.Reminders -> dev.heartline.ui.screens.RemindersScreen(controller, nav)
                        Route.PhoneLink -> dev.heartline.ui.screens.PhoneLinkScreen(controller, nav)
                        Route.HealthConnect -> dev.heartline.ui.screens.HealthConnectScreen(controller, nav)
                        Route.Capture -> dev.heartline.ui.screens.CaptureScreen(controller, nav)
                        is Route.CaptureResult -> dev.heartline.ui.screens.CaptureResultScreen(controller, target.id, nav, target.focus)
                        is Route.Trend -> dev.heartline.ui.screens.TrendDetailScreen(controller, target.key, nav)
                        is Route.Day -> dev.heartline.ui.screens.DayScreen(controller, dev.heartline.ui.screens.DayMetric.valueOf(target.metric), target.epochDay, nav)
                        else -> Unit
                    }
                    }
                }
                }
                }
            }
            }
            if (showFloatingOverlay) {
                ActiveBanners(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .onSizeChanged { floatingBannerHeightPx = it.height },
                )
            }
        }
    }
}

/** Inset floating rounded capsule holding the five main tabs, with system bottom inset. */
@Composable
private fun FloatingTabBar(tab: Tab, onSelect: (Tab) -> Unit) {
    val c = HL.colors
    val surfaceColor = if (c.isDark) c.surface.copy(alpha = 0.92f) else c.surface.copy(alpha = 0.94f)
    Box(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxWidth().widthIn(max = 400.dp).testTag("floating-tab-bar"),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
            color = surfaceColor,
            border = androidx.compose.foundation.BorderStroke(0.75.dp, c.line.copy(alpha = 0.7f)),
            shadowElevation = 10.dp,
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 5.dp, vertical = 4.dp)
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Tab.entries.forEach { t ->
                    val selected = tab == t
                    val hue = t.hue()
                    Column(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                            .background(if (selected) hue.copy(alpha = if (c.isDark) 0.22f else 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
                            .selectable(
                                selected = selected,
                                onClick = { onSelect(t) },
                                role = androidx.compose.ui.semantics.Role.Tab,
                            )
                            .testTag("tab-${t.name}")
                            .padding(horizontal = 2.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            t.icon,
                            contentDescription = null,
                            tint = if (selected) hue else c.inkSoft,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.height(1.dp))
                        Text(
                            t.label,
                            style = if (selected) HL.type.tag else HL.type.caption,
                            color = if (selected) c.ink else c.inkSoft,
                            maxLines = 1,
                            softWrap = false,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
