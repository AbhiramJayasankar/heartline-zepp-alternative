package dev.heartline.ui.screens

import dev.heartline.ui.components.DaySky
import dev.heartline.ui.components.LocalDaySky
import dev.heartline.ui.components.LocalSceneHour
import dev.heartline.ui.components.Pictures
import dev.heartline.ui.components.Scene
import dev.heartline.ui.components.SkyRoom
import dev.heartline.ui.components.rememberScenePicture
import dev.heartline.ui.components.rememberTodayLook
import dev.heartline.ui.components.scenery
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.app.Impact
import dev.heartline.app.LinkState
import dev.heartline.app.MinuteState
import dev.heartline.app.TrendsUi
import dev.heartline.ui.Icons
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.Tab
import dev.heartline.ui.components.AreaLabel
import dev.heartline.ui.components.BatteryGlyph
import dev.heartline.ui.components.BigValue
import dev.heartline.ui.components.ButtonStyle
import dev.heartline.ui.components.Card
import dev.heartline.ui.components.DayTimeline
import dev.heartline.ui.components.Delta
import dev.heartline.ui.components.Heading
import dev.heartline.ui.components.MutedText
import dev.heartline.ui.components.PillButton
import dev.heartline.ui.components.StagesBar
import dev.heartline.ui.components.avgOf
import dev.heartline.ui.components.fmtInt
import dev.heartline.ui.components.hm
import dev.heartline.ui.components.latest
import dev.heartline.ui.components.rememberDayStart
import dev.heartline.ui.components.shortDate
import dev.heartline.ui.components.stateColor
import dev.heartline.ui.theme.Area
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.hue
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

/** The step goal set on the watch (Watch settings), else Zepp's default. */
@Composable
fun stepGoal(controller: HeartlineController): Int {
    val settings by controller.watchSettings.collectAsStateWithLifecycle()
    return (settings.firstOrNull { it.key == "step_goal" }?.value as? Number)?.toInt()?.takeIf { it > 0 } ?: 8000
}

/** A trend series' value for [key]: today's if there is one, else the latest day with its date. */
fun TrendsUi?.latestOf(key: String): Pair<Double, LocalDate>? = this?.series?.firstOrNull { it.key == key }?.points?.latest()?.let { p -> p.value!! to p.date }
fun TrendsUi?.seriesOf(key: String) = this?.series?.firstOrNull { it.key == key }

// Same bands as the advice in DailyLoad.recommendation, so the word and the sentence under it agree.
fun readinessWord(r: Int): String = when { r >= 80 -> "Primed"; r >= 65 -> "Good to go"; r >= 50 -> "Steady"; else -> "Go easy" }

/**
 * Today: readiness up top with its three drivers, the AI's headline, a tile for each part of health (each opens its
 * page), the day minute by minute, and what shaped the score.
 */
@Composable
fun OverviewScreen(controller: HeartlineController, nav: Navigator, onTab: (Tab) -> Unit) {
    val c = HL.colors
    val conn by controller.connection.collectAsStateWithLifecycle()
    val battery by controller.battery.collectAsStateWithLifecycle()
    val today by controller.today.collectAsStateWithLifecycle()
    val trends by controller.trends.collectAsStateWithLifecycle()
    val hr by controller.liveHr.collectAsStateWithLifecycle()
    val steps by controller.steps.collectAsStateWithLifecycle()
    val sync by controller.sync.collectAsStateWithLifecycle()
    val insights by controller.insights.collectAsStateWithLifecycle()
    val capturing by controller.captureRun.collectAsStateWithLifecycle()
    val checking by controller.hrvCheck.collectAsStateWithLifecycle()
    val manualCheck by controller.checkRun.collectAsStateWithLifecycle()
    val ringing by controller.phoneLink.collectAsStateWithLifecycle()
    val hasFloatingBanner = !ringing.findPhoneRinging &&
        (capturing != null || checking != null || manualCheck?.let { it.result == null && it.error == null } == true)
    val date = remember { LocalDate.now() }
    val day by remember(date) { controller.healthDay(date) }.collectAsState(initial = null)
    // Overnight readings (SpO2, temperature) often land on the day before; fall back to it.
    val yday by remember(date) { controller.healthDay(date.minusDays(1)) }.collectAsState(initial = null)
    val goal = stepGoal(controller)
    val t = today

    ScrollPage {
        // ---- Readiness hero ----
        val onSky = c.ink.copy(alpha = 0.8f)
        val look = rememberTodayLook()
        val daySky = LocalDaySky.current ?: look.sky
        val sceneHour = LocalSceneHour.current ?: LocalTime.now().let { it.hour + it.minute / 60f }
        val seaPicture = if (daySky == DaySky.SEA) rememberScenePicture(Pictures.today(t?.readiness, sceneHour)) else null
        Box(
            Modifier
                .fillMaxWidth()
                .then(if (seaPicture == null) Modifier.scenery(Scene.DAY, readiness = t?.readiness) else Modifier),
        ) {
            if (seaPicture != null) {
                // Today sea uses the full taller asset from page top with ContentScale.Fit (bypassing scenery's reach crop)
                // and blends into paper across its lower half so the readiness score and drivers stay readable.
                val ratio = (seaPicture.width.toFloat() / seaPicture.height.toFloat()).coerceAtLeast(0.1f)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(ratio)
                        .testTag("today-hero-art"),
                ) {
                    Image(
                        bitmap = seaPicture,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (c.isDark) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .fillMaxHeight(0.45f)
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        0.55f to c.paper.copy(alpha = 0.55f),
                                        1f to c.paper,
                                    ),
                                ),
                        )
                    } else {
                        // Light sea: start a smooth paper wash below the sky/status area so dark score and driver labels
                        // stay readable over deeper sea tones while leaving the upper sky and pill area untouched.
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .fillMaxHeight(0.68f)
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        0.28f to c.paper.copy(alpha = 0.45f),
                                        0.62f to c.paper.copy(alpha = 0.78f),
                                        1f to c.paper,
                                    ),
                                ),
                        )
                    }
                }
            }
            // Status cluster sits top-right under the status bar, and drops just below any active floating banner
            // within the sky strip so it never collides with the banner or shifts the hero anchor below.
            val lightSeaStatus = seaPicture != null && !c.isDark
            Row(
                Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(horizontal = Gutter)
                    .padding(top = if (hasFloatingBanner) 76.dp else 10.dp)
                    .then(
                        if (lightSeaStatus) {
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(c.paper.copy(alpha = 0.62f))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        } else {
                            Modifier
                        },
                    )
                    .testTag("today-status-cluster"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val connected = conn.state == LinkState.CONNECTED
                val watchDescription = when (conn.state) {
                    LinkState.CONNECTED -> "Watch connected"
                    LinkState.SCANNING -> "Watch disconnected, looking for watch"
                    LinkState.CONNECTING -> "Watch disconnected, connecting"
                    LinkState.AUTHENTICATING -> "Watch disconnected, unlocking"
                    LinkState.ERROR -> "Watch disconnected, not reachable"
                    LinkState.DISCONNECTED -> "Watch disconnected"
                }
                Icon(
                    imageVector = if (connected) Icons.watchConnected else Icons.watchDisconnected,
                    contentDescription = watchDescription,
                    tint = if (conn.state == LinkState.ERROR) c.pulse else onSky,
                    modifier = Modifier.size(18.dp).testTag("today-watch-status"),
                )
                battery?.let { BatteryGlyph(it.level, it.charging) }
            }

            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = Gutter).padding(top = 14.dp + SkyRoom, bottom = 22.dp)) {
                val ready = t?.readiness
                val readyColor = when { ready == null -> c.inkSoft; ready >= 70 -> c.ok; ready < 45 -> c.pulse; else -> c.ink }
                val readyDescription = if (ready == null) "Readiness not yet available" else "${t.readinessLabel} $ready out of 100, ${readinessWord(ready)}"
                val onDial = LocalReadinessDial.current ?: look.dial
                Box(Modifier.fillMaxWidth().testTag("today-hero-anchor")) {
                    if (onDial) {
                        ReadinessDial(ready,
                            Modifier.align(Alignment.Center).padding(top = 4.dp, bottom = 6.dp).clip(RoundedCornerShape(28.dp))
                                .clickable(onClickLabel = "How readiness is worked out", role = androidx.compose.ui.semantics.Role.Button) { nav.push(Route.Readiness()) }
                                .semantics(mergeDescendants = true) { contentDescription = readyDescription })
                    } else Row(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "How readiness is worked out", role = androidx.compose.ui.semantics.Role.Button) { nav.push(Route.Readiness()) }
                        .semantics(mergeDescendants = true) { contentDescription = readyDescription },
                        verticalAlignment = Alignment.Bottom) {
                        Text(ready?.toString() ?: "–", style = HL.type.hero, color = readyColor)
                        Column(Modifier.padding(start = 12.dp, bottom = 14.dp)) {
                            Text(if (ready == null) "Readiness" else readinessWord(ready), style = HL.type.section, color = c.ink)
                        }
                    }
                }
                if (!onDial) Gap(14)
                // The three drivers; with the dial they sit on a frosted sheet below it.
                Column(if (!onDial) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                    .background(c.paper.copy(alpha = if (c.isDark) 0.58f else 0.64f))
                    .padding(horizontal = 16.dp, vertical = 14.dp)) {
                val sleepScore = t?.sleepScore?.toDouble()?.let { it to date } ?: trends.latestOf("sleep_score")
                val strain = t?.strain?.let { it to date } ?: trends.latestOf("strain")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    // A night that may still be going on shows straight away, marked "so far" until it is settled.
                    val sleepSoFar = t?.lastNight?.ongoing == true && sleepScore?.second == date
                    Driver("Sleep", sleepScore?.first?.roundToInt()?.toString() ?: "–", "/100", (sleepScore?.first ?: 0.0) / 100, c.hue(Area.SLEEP), sleepScore?.second?.takeIf { it != date }, Modifier.weight(1f), if (sleepSoFar) "so far" else null) { nav.push(Route.Readiness("sleep_score")) }
                    Driver("Strain", strain?.first?.let { "%.1f".format(it) } ?: "–", "/21", (strain?.first ?: 0.0) / 21, c.pulse, strain?.second?.takeIf { it != date }, Modifier.weight(1f)) { nav.push(Route.Readiness("strain")) }
                    Driver("Battery", t?.bodyBattery?.toString() ?: "–", "/100", (t?.bodyBattery ?: 0) / 100.0, c.ok, null, Modifier.weight(1f), if (t?.bodyBattery == null) "after a night's sleep" else null) { nav.push(Route.Readiness("battery")) }
                }
                }
            }
        }

        Column(Modifier.padding(horizontal = Gutter)) {
            Gap(18)
            // ---- Health age ----
            HealthAgeCard(controller, nav)
            Gap(10)
            // ---- AI headline ----
            val report = insights.report
            Card(onClick = { nav.push(Route.Insights) }, onClickLabel = "Open AI insights", tint = c.surface) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AreaLabel("AI insights", c.pulse, Modifier.weight(1f))
                    if (report != null) Text(agoOf(report.at), style = HL.type.caption, color = c.inkSoft)
                }
                Gap(6)
                // The takeaway in the display face, as at the top of the AI insights page, so the two read as one.
                Text(
                    when {
                        insights.running -> "Reading your data…"
                        report != null -> report.headline.ifEmpty { report.insights.first().title }
                        else -> "Get a read on your last two weeks: patterns across sleep, heart, stress and activity, in plain words."
                    },
                    style = if (report != null || insights.running) HL.type.section.copy(fontSize = 24.sp, lineHeight = 28.sp)
                        else HL.type.bodyStrong.copy(fontSize = 17.sp, lineHeight = 24.sp),
                    color = c.ink,
                )
                if (report != null) {
                    Gap(4)
                    MutedText("${report.insights.size} insights · ${report.insights.count { it.tone == "watch" }} to watch")
                }
            }

            // ---- One tile per area ----
            Heading("Your health", action = "All trends", onAction = { nav.push(Route.Trends) })
            val night = t?.lastNight
            val restingNow = t?.restingHr?.toDouble()?.let { it to date } ?: trends.latestOf("rhr")
            val rhrUsual = trends.seriesOf("rhr")?.baseline
            val stepsNow = steps?.steps ?: t?.stepsToday ?: day?.stepsTotal
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile("Sleep", c.hue(Area.SLEEP), Modifier.weight(1f).fillMaxHeight(), { onTab(Tab.SLEEP) }) {
                    dev.heartline.ui.components.SleepLength(night?.let { it.deepMin + it.lightMin + it.remMin }, c.hue(Area.SLEEP), size = 28)
                    if (night != null) {
                        val ended = java.time.Instant.ofEpochSecond(night.end).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                        Text("${timeOf(night.start)} – ${timeOf(night.end)}" + (if (ended != date) ", ${shortDate(ended)}" else "") + (if (night.ongoing) ", so far" else ""), style = HL.type.small, color = c.inkSoft)
                        // The night's stages in small when its minutes are here (they span yesterday and today), else the shares bar.
                        val nightMinutes = remember(day, yday, night) { (yday?.minutes.orEmpty() + day?.minutes.orEmpty()).filter { it.ts in night.start until night.end } }
                        Gap(10)
                        if (nightMinutes.size >= 30) dev.heartline.ui.components.SleepStagesMini(nightMinutes, night.start, night.end, height = dev.heartline.ui.components.TILE_GRAPH_HEIGHT) else StagesBar(night)
                    } else MutedText("No night synced yet")
                    // Today's naps, kept apart from the night.
                    t?.napsToday?.takeIf { it.isNotEmpty() }?.let { naps ->
                        Gap(6)
                        Text("+ ${if (naps.size == 1) "nap" else "${naps.size} naps"} ${hm(naps.sumOf { it.asleepMin })}, ${timeOf(naps.last().start)}", style = HL.type.small, color = c.hue(Area.SLEEP))
                    }
                }
                Tile("Heart", c.pulse, Modifier.weight(1f).fillMaxHeight(), { onTab(Tab.HEART) }) {
                    BigValue(restingNow?.first?.roundToInt()?.toString() ?: "–", "bpm", size = 28)
                    Text("Sleeping" + (restingNow?.second?.takeIf { it != date }?.let { ", ${shortDate(it)}" } ?: "") + (t?.awakeRestingHr?.let { " · awake $it" } ?: ""), style = HL.type.small, color = c.inkSoft)
                    // The last 24 hours of heart rate, ten-minute means: the night's low and the day's rises.
                    val dayHr = remember(day, yday) { val now = System.currentTimeMillis() / 1000.0
                        dev.heartline.ui.components.bucketed((yday?.hr.orEmpty() + day?.hr.orEmpty()).filter { it.t >= now - 86_400 }, 600.0) }
                    if (dayHr.size >= 2) { Gap(10); dev.heartline.ui.components.TileLine(dayHr, dayHr.first().t, dayHr.last().t, c.pulse, description = "Heart rate over the last 24 hours") }
                    Gap(6)
                    if (restingNow != null && rhrUsual != null) {
                        val diff = (restingNow.first - rhrUsual).roundToInt()
                        Delta(if (diff == 0) "at your usual" else "${if (diff > 0) "▲" else "▼"} ${kotlin.math.abs(diff)} vs usual", if (diff == 0) null else diff < 0)
                    } else if (hr.bpm != null) MutedText("Now ${hr.bpm} bpm")
                }
            }
            Gap(10)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile("Steps", c.hue(Area.MOVE), Modifier.weight(1f).fillMaxHeight(), { onTab(Tab.ACTIVITY) }) {
                    BigValue(fmtInt(stepsNow), size = 28)
                    Text("of ${fmtInt(goal)} goal" + ((stepsNow ?: 0) * 100 / goal).takeIf { it > 0 }?.let { ", $it%" }.orEmpty(), style = HL.type.small, color = c.inkSoft)
                    Gap(10)
                    // Steps each hour of today, up to now.
                    val hourNow = remember { java.time.LocalTime.now().hour }
                    dev.heartline.ui.components.TileBars((0..23).map { h -> day?.stepsByHour?.firstOrNull { it.hour == h }?.let { it.total ?: it.avg } },
                        { c.hue(Area.MOVE) }, current = hourNow, description = "Steps each hour today")
                    Gap(6)
                    MutedText("${day?.distanceM?.let { "%.1f km".format(it / 1000.0) } ?: "– km"} · ${day?.caloriesKcal?.let { "$it kcal" } ?: "– kcal"}")
                }
                val stress = day?.stressAvg?.toDouble()?.let { it to date } ?: trends.latestOf("stress")
                Tile("Stress", c.hue(Area.STRESS), Modifier.weight(1f).fillMaxHeight(), { nav.push(dayRoute(DayMetric.STRESS, date.toEpochDay())) }) {
                    BigValue(stress?.first?.roundToInt()?.toString() ?: "–", "avg", size = 28)
                    Text(stress?.first?.let { stressWord(it) } ?: "No readings yet", style = HL.type.small, color = c.inkSoft)
                    Gap(10)
                    val stressHourNow = remember { java.time.LocalTime.now().hour }
                    dev.heartline.ui.components.TileBars((0..23).map { h -> day?.stressByHour?.firstOrNull { it.hour == h }?.avg },
                        { v -> stressColor(stressWord(v), c) }, current = stressHourNow, top = 100.0, description = "Stress each hour today")
                    day?.stressBands?.firstOrNull { it.name == "Relaxed" }?.minutes?.takeIf { it > 0 }?.let { Gap(6); MutedText("Relaxed ${hm(it)}") }
                }
            }
            Gap(10)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val spo2 = day?.spo2Avg?.let { it to date } ?: yday?.spo2Avg?.let { it to date.minusDays(1) } ?: trends.latestOf("spo2")
                Tile("Blood oxygen", c.hue(Area.BODY), Modifier.weight(1f).fillMaxHeight(), { nav.push(dayRoute(DayMetric.BODY, date.toEpochDay())) }) {
                    BigValue(spo2?.first?.let { "%.0f".format(it) } ?: "–", "%", size = 28)
                    Text(if (spo2 == null) "No readings yet" else "Average" + (spo2.second.takeIf { it != date }?.let { ", ${shortDate(it)}" } ?: ""), style = HL.type.small, color = c.inkSoft)
                    // The readings behind the average: today's, else yesterday's, as the number above.
                    val oxy = remember(day, yday) { val now = System.currentTimeMillis() / 1000.0; (yday?.spo2.orEmpty() + day?.spo2.orEmpty()).filter { it.t >= now - 86_400 } }
                    if (oxy.size >= 2) { Gap(10); dev.heartline.ui.components.TileSpo2(oxy, oxy.minOf { it.t }, oxy.maxOf { it.t }, c.hue(Area.BODY), c.pulse, description = "Blood oxygen readings from ${timeOf(oxy.minOf { it.t }.toLong())} to ${timeOf(oxy.maxOf { it.t }.toLong())}, lowest ${"%.0f".format(oxy.minOf { it.v })}%") }
                    (day?.spo2Min ?: yday?.spo2Min)?.let { Gap(6); MutedText("Lowest ${"%.0f".format(it)}%") }
                }
                val temp = day?.tempAvg?.let { it to date } ?: yday?.tempAvg?.let { it to date.minusDays(1) } ?: trends.latestOf("temp")
                Tile("Temperature", c.warn, Modifier.weight(1f).fillMaxHeight(), { nav.push(dayRoute(DayMetric.BODY, date.toEpochDay())) }) {
                    BigValue(temp?.first?.let { "%.1f".format(it) } ?: "–", "°C", size = 28)
                    Text(if (temp == null) "No readings yet" else "Skin, average" + (temp.second.takeIf { it != date }?.let { ", ${shortDate(it)}" } ?: ""), style = HL.type.small, color = c.inkSoft)
                    // The last 24 hours of skin temperature, half-hour means.
                    val temps = remember(day, yday) { val now = System.currentTimeMillis() / 1000.0
                        dev.heartline.ui.components.bucketed((yday?.temperature.orEmpty() + day?.temperature.orEmpty()).filter { it.t >= now - 86_400 }, 1800.0) }
                    if (temps.size >= 2) { Gap(10); dev.heartline.ui.components.TileLine(temps, temps.first().t, temps.last().t, c.warn, gap = 7200.0, description = "Skin temperature") }
                    if (day?.tempMin != null && day?.tempMax != null) { Gap(6); MutedText("${"%.1f".format(day!!.tempMin)}–${"%.1f".format(day!!.tempMax)} °C") }
                }
            }

            // ---- The day minute by minute ----
            val d = day
            if (d != null && d.minutes.isNotEmpty()) {
                Heading("Through the day", action = "Open", onAction = { onTab(Tab.ACTIVITY) })
                Card(padding = 12.dp) {
                    dev.heartline.ui.components.MinuteChart(d.minutes, rememberDayStart(date.toEpochDay()), height = 170.dp, title = "Today, minute by minute")
                    Gap(8)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("Asleep" to MinuteState.SLEEP_LIGHT, "Active" to MinuteState.ACTIVE, "Still" to MinuteState.IDLE, "Charging" to MinuteState.CHARGING).forEach { (l, s) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(9.dp).clip(RoundedCornerShape(2.dp)).background(stateColor(s, c) ?: Color.Transparent))
                                Spacer(Modifier.width(5.dp)); Text(l, style = HL.type.caption, color = c.inkSoft)
                            }
                        }
                    }
                }
            }

            // ---- What shaped readiness ----
            if (t != null && t.factors.isNotEmpty()) {
                Heading("What shaped today", action = "How it works", onAction = { nav.push(Route.Readiness()) })
                Card(padding = 6.dp) {
                    t.factors.forEachIndexed { i, f ->
                        if (i > 0) androidx.compose.material3.HorizontalDivider(color = c.line, modifier = Modifier.padding(horizontal = 8.dp))
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable(onClickLabel = "Explain ${f.name}", role = androidx.compose.ui.semantics.Role.Button) { nav.push(Route.Readiness(f.name)) }
                            .padding(horizontal = 8.dp, vertical = 10.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Top) {
                            val (mark, color) = when (f.impact) { Impact.POSITIVE -> "+" to c.ok; Impact.NEGATIVE -> "–" to c.pulse; Impact.NEUTRAL -> "·" to c.inkSoft }
                            Box(Modifier.size(24.dp).clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                                Text(mark, style = HL.type.bodyStrong, color = color)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.name, style = HL.type.bodyStrong, color = c.ink)
                                Text(f.detail, style = HL.type.small, color = c.inkSoft)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text((if (f.points >= 0) "+" else "−") + "%.1f".format(kotlin.math.abs(f.points)), style = HL.type.bodyStrong, color = color)
                                Text("points ›", style = HL.type.micro, color = c.inkSoft)
                            }
                        }
                    }
                }
            }
            t?.alerts?.takeIf { it.isNotEmpty() }?.let { alerts ->
                Heading("Worth a look")
                alerts.forEach { a ->
                    dev.heartline.ui.components.Note(a.detail, Modifier.padding(bottom = 8.dp), color = if (a.warn) c.pulse else c.inkSoft, title = a.title)
                }
            }

            // ---- Week at a glance ----
            // Whole days only: today's steps are still adding up.
            val weekSteps = trends.seriesOf("steps")?.points?.filter { it.date != date }?.avgOf(7)
            val weekSleep = trends.seriesOf("sleep")?.points?.avgOf(7)
            if (weekSteps != null || weekSleep != null) {
                Heading("Last 7 days", action = "Trends", onAction = { nav.push(Route.Trends) })
                Card(padding = 14.dp) {
                    Row(Modifier.fillMaxWidth()) {
                        dev.heartline.ui.components.Fact("Sleep, avg", weekSleep?.let { hm((it * 60).roundToInt()) } ?: "–", Modifier.weight(1f))
                        dev.heartline.ui.components.Fact("Steps, avg", fmtInt(weekSteps?.roundToInt()), Modifier.weight(1f))
                        dev.heartline.ui.components.Fact("Resting, avg", fmtInt(trends.seriesOf("rhr")?.points?.avgOf(7)?.roundToInt()), Modifier.weight(1f), unit = "bpm")
                    }
                }
            }

            Gap(20)
            Row(verticalAlignment = Alignment.CenterVertically) {
                MutedText(if (sync.running) sync.message ?: "Syncing…" else sync.lastActivity?.let { "Synced ${agoOf(it)}" } ?: "Not synced yet", Modifier.weight(1f))
                PillButton(if (sync.running) "Syncing…" else "Sync now", { controller.syncNow() }, style = ButtonStyle.QUIET, enabled = !sync.running && conn.state == LinkState.CONNECTED)
            }
            Gap(28)
        }
    }
}

fun stressWord(v: Double): String = when { v < 40 -> "Relaxed"; v < 60 -> "Normal"; v < 80 -> "Medium"; else -> "High" }

/** One of readiness' three drivers: value, a meter, and the date when it isn't today's. */
@Composable
private fun Driver(label: String, value: String, unit: String, fraction: Double, color: Color, from: LocalDate?, modifier: Modifier, note: String? = null, onClick: () -> Unit) {
    val c = HL.colors
    // The rounded touch area reaches 6 dp past the content on every side, so its corners clip empty space, not the meter
    // or the date under it; the content itself stays where it was.
    Column(modifier.layout { m, cs ->
        val p = 6.dp.roundToPx()
        val pl = m.measure(cs.offset(2 * p, 2 * p))
        layout(pl.width - 2 * p, pl.height - 2 * p) { pl.place(-p, -p) }
    }.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "How $label is worked out", role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
        .padding(6.dp).semantics(mergeDescendants = true) {}) {
        Text(label, style = HL.type.label, color = c.inkSoft)
        BigValue(value, unit, size = 26)
        Gap(6)
        DriverMeter(fraction.toFloat(), color)
        if (from != null || note != null) Text(note ?: shortDate(from!!), style = HL.type.micro, color = c.inkSoft, modifier = Modifier.padding(top = 3.dp))
    }
}

/** A tappable tile for one area of health. */
@Composable
private fun Tile(title: String, color: Color, modifier: Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    Card(modifier, onClick = onClick, onClickLabel = "Open $title", padding = 14.dp) {
        AreaLabel(title, color)
        Gap(6)
        content()
    }
}
