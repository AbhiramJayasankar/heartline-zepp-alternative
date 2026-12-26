package dev.heartline.ui


import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.ui.screens.activity.ActivityScreen
import dev.heartline.ui.screens.today.CheckResultScreen
import dev.heartline.ui.screens.today.CheckRunScreen
import dev.heartline.ui.screens.watch.DataScreen
import dev.heartline.ui.screens.watch.EventsScreen
import dev.heartline.ui.screens.watch.ForwardingScreen
import dev.heartline.ui.screens.heart.HeartScreen
import dev.heartline.ui.screens.OnboardingScreen
import dev.heartline.ui.screens.watch.PreferencesScreen
import dev.heartline.ui.screens.watch.ProfileScreen
import dev.heartline.ui.screens.watch.SensorsScreen
import dev.heartline.ui.screens.activity.TrendsScreen
import dev.heartline.ui.screens.watch.WatchSettingsScreen
import dev.heartline.ui.screens.watch.WatchMenuScreen
import dev.heartline.ui.screens.watch.VibrationScreen
import dev.heartline.ui.screens.activity.WorkoutScreen
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.hue
import dev.heartline.ui.components.GlassBackdrop
import dev.heartline.ui.components.glassBackdrop
import dev.heartline.ui.components.liquidGlass
import dev.heartline.ui.components.scenes.DaySky
import dev.heartline.ui.components.scenes.LocalDaySky
import dev.heartline.ui.components.scenes.LocalPageLook
import dev.heartline.ui.components.scenes.LocalSceneHour
import dev.heartline.ui.components.scenes.LocalLooks
import dev.heartline.ui.components.scenes.Looks
import dev.heartline.ui.components.scenes.PageLook
import dev.heartline.ui.components.scenes.Pictures
import dev.heartline.ui.components.scenes.rememberSceneHour
import dev.heartline.ui.components.scenes.rememberTodayLook
import dev.heartline.ui.screens.LocalStatusBarIcons
import dev.heartline.ui.screens.rememberStatusBarIcons
import dev.heartline.ui.theme.PaletteTheme
import dev.heartline.ui.theme.forPage
import dev.heartline.ui.components.rememberGlassBackdrop
import kotlin.math.abs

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
    /** Zepp's watch face store. */
    data object FaceStore : Route
    /** One face from the store or on the watch, by the number the watch knows it by. */
    data class StoreFace(val id: Long) : Route
    /** A picture, a text or the phone's screen for the watch. */
    data object SendToWatch : Route
    /** One face's edit page, by [dev.heartline.service.faces.FaceStyle.key]. */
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
    /** What the watch writes down about itself: its battery, screen, diary, notifications and totals. */
    data object Battery : Route
    data object ScreenUse : Route
    data object Diary : Route
    data object WhoWrote : Route
    data object Numbers : Route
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
    // Something shared from another app opens the page that sends it.
    val shared by dev.heartline.app.watch.SharedToWatch.item.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(shared) { if (shared != null && nav.stack.lastOrNull() != Route.SendToWatch) nav.push(Route.SendToWatch) }
    val top = nav.stack.lastOrNull()
    // Every page is drawn in the colours of its picture: the tab's own, or that of the tab an inner page belongs to.
    val theme = HL.colors
    val hour = rememberSceneHour()
    val todayUi by controller.today.collectAsStateWithLifecycle()
    val goal = dev.heartline.ui.screens.today.stepGoal(controller)
    val sea = (LocalDaySky.current ?: rememberTodayLook().sky) == DaySky.SEA
    val trendsUi by controller.trends.collectAsStateWithLifecycle()
    val stressNow = trendsUi?.series?.firstOrNull { it.key == "stress" }?.points?.lastOrNull { it.value != null }?.value?.toInt()
    val looks = Looks(
        today = PageLook(if (sea) Pictures.today(todayUi?.readiness, hour) else null, Pictures.seaHue(hour)),
        sleep = PageLook(Pictures.sleep(todayUi?.sleepScore), Pictures.SLEEP_HUE),
        heart = PageLook(Pictures.heart(todayUi?.awakeRestingHr ?: todayUi?.restingHr), Pictures.HEART_HUE),
        activity = PageLook(Pictures.activity(todayUi?.stepsToday ?: 0, goal), Pictures.ACTIVITY_HUE, lightSky = true),
        healthAge = PageLook(Pictures.healthAge(trendsUi?.healthAge?.let { Math.round(it.healthAge).toInt() - it.age }), Pictures.AGE_HUE),
        stress = PageLook(Pictures.stress(stressNow), Pictures.STRESS_HUE),
        body = PageLook(Pictures.body, Pictures.BODY_HUE),
        insights = PageLook(Pictures.insights, Pictures.INSIGHTS_HUE),
        trends = PageLook(Pictures.trends, Pictures.TRENDS_HUE),
        workout = PageLook(Pictures.workout, Pictures.WORKOUT_HUE),
        watch = PageLook(null, Pictures.WATCH_HUE),
    )
    fun lookOf(target: Any): PageLook = when (target) {
        Tab.TODAY, is Route.Readiness -> looks.today
        Tab.SLEEP -> looks.sleep
        Tab.HEART, Route.CheckRun, is Route.CheckResult -> looks.heart
        Tab.ACTIVITY, is Route.Workout -> looks.activity
        Route.HealthAge -> looks.healthAge
        Route.Trends -> looks.trends
        Route.Insights -> looks.insights
        // A run, walk or ride belongs on the hill; everything else among the weights.
        is Route.CaptureResult -> controller.captures.value.firstOrNull { it.id == target.id }.let { x -> if (x != null && (x.onFoot || x.ride || Regex("run|walk|hik|cycl|ride", RegexOption.IGNORE_CASE).containsMatchIn(x.label))) looks.activity else looks.workout }
        Route.Capture, Route.GymLog, is Route.GymLogAt -> looks.workout
        is Route.Day -> when (target.metric) { "STRESS" -> looks.stress; "BODY" -> looks.body; else -> looks.heart }
        is Route.Trend -> when (target.key) {
            "sleep", "sleep_score", "hrv_sleep" -> looks.sleep
            "rhr", "awake_rhr", "hrv" -> looks.heart
            "steps", "active", "strain", "pai" -> looks.activity
            "stress" -> looks.stress
            "spo2", "temp" -> looks.body
            else -> looks.today
        }
        else -> looks.watch
    }
    val hue = lookOf(top ?: tab).hue
    val c = remember(theme, hue) { theme.forPage(hue) }
    // The page's colour blends from one tab to the next while their contents cross-fade over it.
    val paper = animateColorAsState(c.paper, tween(320), label = "paper")
    val statusIcons = rememberStatusBarIcons(darkByDefault = !c.isDark)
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

    // The page's drawing, which the glass tab bar shows through itself.
    val backdrop = rememberGlassBackdrop()
    // The tab's colours are given to the bar and the banners here, and to each page by itself: round everything at once, a
    // change of tab would build every page again.
    Scaffold(
        containerColor = c.paper, contentColor = theme.ink,
        // Screens draw behind the status bar themselves (full-bleed headers), and main tabs scroll behind the floating capsule.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (top == null) {
                PaletteTheme(c) { FloatingTabBar(tab, backdrop) { t -> nav.forgetReturn(); tab = t } }
            }
        },
    ) { inner ->
        Box(Modifier.fillMaxSize()) {
            val ringing by controller.phoneLink.collectAsStateWithLifecycle()
            val capturing by controller.captureRun.collectAsStateWithLifecycle()
            val checking by controller.hrvCheck.collectAsStateWithLifecycle()
            val manualCheck by controller.checkRun.collectAsStateWithLifecycle()
            val showCapture = capturing != null && top != Route.Capture
            val showManualCheck = manualCheck?.let { it.result == null && it.error == null } == true && top != Route.CheckRun
            val hasFloatingBanner = showCapture || checking != null || showManualCheck
            // The banners are drawn over the page, outside the drawing their glass shows. Main tabs let them float over the
            // full-bleed hero, so the hero never shifts; detail routes and find-phone keep their height free at the top of
            // the page, so back buttons and titles are never covered.
            val inFlowBanners = ringing.findPhoneRinging || (top != null && hasFloatingBanner)
            val covered = ringing.findPhoneRinging || inFlowBanners
            val showFloatingOverlay = !inFlowBanners && hasFloatingBanner
            var floatingBannerHeightPx by remember { mutableIntStateOf(0) }
            val bannerHeight = with(LocalDensity.current) { floatingBannerHeightPx.toDp() }
            val floatingBannerHeight = if (showFloatingOverlay) bannerHeight else 0.dp

            @Composable
            fun ActiveBanners(modifier: Modifier = Modifier) {
                Column(modifier) {
                    dev.heartline.ui.screens.watch.FindPhoneBanner(controller)
                    val pills = @Composable {
                        if (showCapture) dev.heartline.ui.screens.activity.CaptureBanner(controller) { nav.push(Route.Capture) }
                        if (showManualCheck) dev.heartline.ui.screens.sleep.ManualCheckBanner(controller) {
                            if (top != Route.CheckRun) {
                                nav.stack.removeAll { it == Route.CheckRun }
                                nav.push(Route.CheckRun)
                            }
                        }
                        dev.heartline.ui.screens.sleep.HrvCheckBanner(controller) { night -> nav.stack.clear(); tab = if (night) Tab.SLEEP else Tab.HEART }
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

            Box(Modifier.fillMaxSize().glassBackdrop(backdrop).drawBehind { drawRect(paper.value) }.graphicsLayer {}) {
            Column(Modifier.fillMaxSize()) {
                if (inFlowBanners) Spacer(Modifier.height(bannerHeight))
                androidx.compose.runtime.CompositionLocalProvider(
                    dev.heartline.ui.screens.LocalStatusBarCovered provides covered,
                    dev.heartline.ui.screens.LocalFloatingBannerHeight provides floatingBannerHeight,
                    LocalSceneHour provides hour,
                    LocalLooks provides looks,
                    LocalStatusBarIcons provides statusIcons,
                ) {
                val barRoom = remember { mutableStateOf(0.dp) }
                if (top == null) barRoom.value = inner.calculateBottomPadding()
                @Composable fun page(target: Any) {
                val stateKey = if (target is Tab) "tab:${target.name}" else "route:${nav.stack.lastIndexOf(target).coerceAtLeast(0)}:$target"
                val look = lookOf(target)
                PaletteTheme(remember(theme, look.hue) { theme.forPage(look.hue) }) {
                androidx.compose.runtime.CompositionLocalProvider(LocalPageLook provides look,
                    // Tabs keep the bar's room while an inner page hides it, so opening one doesn't lay the tab under it out again.
                    dev.heartline.ui.screens.LocalBottomBarPadding provides if (target is Tab) barRoom.value else 0.dp) {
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
                    PageOf(target, controller, nav) { tab = it }
                    }
                }
                }
                }
                }
                }
                // No size animation: the area shrinks when the tab bar comes back, and while it animated, the page (taller than
                // its space) was centred in it, so going back started it half the bar's height too high and slid it down.
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    TabPages(tab, shown = top == null, Modifier.fillMaxSize()) { page(it) }
                    AnimatedContent(targetState = top, Modifier.navigationBarsPadding(), transitionSpec = { (fadeIn() togetherWith fadeOut()) using null }, label = "screen") { route -> if (route != null) page(route) }
                }
                }
            }
            }
            if (inFlowBanners || showFloatingOverlay) {
                PaletteTheme(c) { androidx.compose.runtime.CompositionLocalProvider(dev.heartline.ui.components.LocalGlassBackdrop provides backdrop) {
                    ActiveBanners(
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .onSizeChanged { floatingBannerHeightPx = it.height },
                    )
                } }
            }
        }
    }
}

/** Inset floating capsule of glass holding the five main tabs, with system bottom inset. */
@Composable
private fun FloatingTabBar(tab: Tab, backdrop: GlassBackdrop, onSelect: (Tab) -> Unit) {
    val c = HL.colors
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(50)
    // The lens under the chosen tab slides to the next one, stretching a little while it moves fast.
    val slide = remember { Animatable(tab.ordinal.toFloat()) }
    LaunchedEffect(tab) { slide.animateTo(tab.ordinal.toFloat(), spring(dampingRatio = 0.8f, stiffness = 420f)) }
    Box(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .widthIn(max = 400.dp)
                .testTag("floating-tab-bar")
                .dropShadow(shape, Shadow(radius = 20.dp, color = androidx.compose.ui.graphics.Color.Black.copy(alpha = if (c.isDark) 0.45f else 0.16f), offset = DpOffset(0.dp, 6.dp)))
                .liquidGlass(backdrop) {
                    val side = BarSide.toPx(); val top = BarTop.toPx()
                    val each = (size.width - 2 * side) / Tab.entries.size
                    val stretch = (abs(slide.velocity) * 0.012f).coerceAtMost(0.14f) * each
                    val left = side + each * slide.value
                    Rect((left - stretch).coerceAtLeast(side), top, (left + each + stretch).coerceAtMost(size.width - side), size.height - top)
                }
                // Touches between the tabs stop here rather than reaching the page under the bar.
                .pointerInput(Unit) {}
                .padding(horizontal = BarSide, vertical = BarTop)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tab.entries.forEach { t ->
                val selected = tab == t
                Column(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(shape)
                        .selectable(
                            selected = selected,
                            // No press highlight: the lens sliding over is the answer to a tap.
                            interactionSource = null,
                            indication = null,
                            onClick = { onSelect(t) },
                            role = androidx.compose.ui.semantics.Role.Tab,
                        )
                        .testTag("tab-${t.name}")
                        .padding(horizontal = 2.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    // Full ink on every tab: the glass shows whatever is under it, and the softer ink got lost over pictures.
                    Icon(
                        t.icon,
                        contentDescription = null,
                        tint = if (selected) t.hue() else c.ink,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.height(1.dp))
                    Text(
                        t.label,
                        style = if (selected) HL.type.tag else HL.type.caption,
                        color = c.ink,
                        maxLines = 1,
                        softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** The glass bar's edge round its tabs. */
private val BarSide = 5.dp
private val BarTop = 4.dp
