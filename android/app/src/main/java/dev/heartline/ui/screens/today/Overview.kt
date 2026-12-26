package dev.heartline.ui.screens.today

import dev.heartline.ui.components.charts.of
import dev.heartline.ui.components.scenes.DaySky
import dev.heartline.ui.components.scenes.FadingPicture
import dev.heartline.ui.components.scenes.HeroNumber
import dev.heartline.ui.components.scenes.LocalDaySky
import dev.heartline.ui.components.scenes.LocalLooks
import dev.heartline.ui.components.scenes.LocalSceneHour
import dev.heartline.ui.components.scenes.PictureHeader
import dev.heartline.ui.components.scenes.Pictures
import dev.heartline.ui.components.scenes.Scene
import dev.heartline.ui.components.scenes.SkyRoom
import dev.heartline.ui.components.scenes.heroHours
import dev.heartline.ui.components.scenes.rememberScenePicture
import dev.heartline.ui.components.scenes.rememberTodayLook
import dev.heartline.ui.components.scenes.scenery
import dev.heartline.ui.screens.BelowFold
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.Gutter
import dev.heartline.ui.screens.NavGroup
import dev.heartline.ui.screens.ScrollPage
import dev.heartline.ui.screens.agoOf
import dev.heartline.ui.screens.heart.DayMetric
import dev.heartline.ui.screens.heart.dayRoute
import dev.heartline.ui.screens.heroFallbackTopPadding
import dev.heartline.ui.screens.timeOf
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.app.LinkState
import dev.heartline.app.TrendsUi
import dev.heartline.ui.Icons
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.Tab
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.Area
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.hue
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs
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
    val date = remember { LocalDate.now() }
    val day by remember(date) { controller.healthDay(date) }.collectAsStateWithLifecycle(initialValue = null)
    // Overnight readings (SpO2, temperature) often land on the day before; fall back to it.
    val yday by remember(date) { controller.healthDay(date.minusDays(1)) }.collectAsStateWithLifecycle(initialValue = null)
    val goal = stepGoal(controller)
    val t = today

    ScrollPage {
        // ---- Readiness hero ----
        val look = rememberTodayLook()
        val daySky = LocalDaySky.current ?: look.sky
        val sceneHour = LocalSceneHour.current ?: LocalTime.now().let { it.hour + it.minute / 60f }
        val seaPicture = if (daySky == DaySky.SEA) rememberScenePicture(Pictures.today(t?.readiness, sceneHour)) else null
        val onDial = LocalReadinessDial.current ?: look.dial
        val overSea = seaPicture != null
        // The watch's state, top right, where the other tabs have the day; below a running check's pill when one floats
        // there. Not beside the readiness word: a battery there reads as part of the score, which has a Battery of its own.
        val status: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth().heroFallbackTopPadding(6.dp).padding(horizontal = Gutter), horizontalArrangement = Arrangement.End) {
                WatchPill(conn.state, onPicture = overSea, Modifier.testTag("today-status-cluster"), "today-watch-status", onClick = { onTab(Tab.WATCH) }) { ink ->
                    battery?.let { BatteryGlyph(it.level, it.charging, colour = ink, style = HL.type.rowTitle) }
                        ?: Text(conn.state.words, style = HL.type.rowTitle, color = ink, maxLines = 1)
                }
            }
        }
        val hero: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth().padding(horizontal = Gutter).padding(bottom = 22.dp)) {
                val ready = t?.readiness
                val readyColor = when { ready == null -> c.inkSoft; ready >= 70 -> c.ok; ready < 45 -> c.pulse; else -> c.ink }
                val readyDescription = if (ready == null) "Readiness not yet available" else "${t.readinessLabel} $ready out of 100, ${readinessWord(ready)}"
                Box(Modifier.fillMaxWidth().testTag("today-hero-anchor")) {
                    if (onDial) {
                        ReadinessDial(ready,
                            Modifier.align(Alignment.Center).padding(top = 4.dp, bottom = 6.dp).clip(RoundedCornerShape(28.dp))
                                .clickable(onClickLabel = "How readiness is worked out", role = Role.Button) { nav.push(Route.Readiness()) }
                                .semantics(mergeDescendants = true) { contentDescription = readyDescription })
                    } else HeroNumber(AnnotatedString(ready?.toString() ?: "–"), if (ready == null) "Readiness" else readinessWord(ready),
                        Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "How readiness is worked out", role = Role.Button) { nav.push(Route.Readiness()) }
                            .semantics(mergeDescendants = true) { contentDescription = readyDescription }, colour = readyColor)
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
        // Over the sea the number stands at the picture's foot, where the water has thinned into the page. Higher up there
        // is no clear spot: the sun or moon, the horizon and the glare under it cross the picture at a different place
        // each hour. The dial has its own disc to read against, so it stays in the sky.
        if (seaPicture != null && !onDial) PictureHeader(seaPicture, "today-hero-art", status) { hero() }
        else Box(Modifier.fillMaxWidth().then(if (seaPicture == null) Modifier.scenery(Scene.DAY, readiness = t?.readiness) else Modifier)) {
            if (seaPicture != null) FadingPicture(seaPicture, Modifier.fillMaxWidth().aspectRatio(Pictures.RATIO).testTag("today-hero-art"))
            status()
            Column(Modifier.statusBarsPadding().padding(top = 14.dp + SkyRoom)) { hero() }
        }

        Column(Modifier.padding(horizontal = Gutter)) {
            // ---- Worth knowing first ----
            t?.alerts?.takeIf { it.isNotEmpty() }?.let { alerts ->
                alerts.forEach { a ->
                    Note(a.detail, Modifier.padding(bottom = 10.dp), color = if (a.warn) c.pulse else c.inkSoft, title = a.title)
                }
            }
            // ---- AI headline ----
            val report = insights.report
            Card(onClick = { nav.push(Route.Insights) }, onClickLabel = "Open AI insights") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("AI insights", style = HL.type.label, color = c.inkSoft, modifier = Modifier.weight(1f))
                    val watch = report?.insights?.count { it.tone == "watch" } ?: 0
                    if (report != null) Text(if (watch > 0) "$watch to watch" else agoOf(report.at), style = HL.type.label, color = if (watch > 0) c.pulse else c.inkSoft)
                }
                Gap(4)
                Text(
                    when {
                        insights.running -> "Reading your data…"
                        report != null -> report.headline.ifEmpty { report.insights.first().title }
                        else -> "Get a read on your last two weeks"
                    },
                    // Always shown whole, however long the AI writes it (the owner likes reading it here).
                    style = HL.type.section.copy(fontSize = 24.sp, lineHeight = 28.sp), color = c.ink,
                )
            }

            // ---- A door to each part of health, in that place's own picture ----
            Gap(12)
            val looks = LocalLooks.current
            val night = t?.lastNight
            PictureTile("Sleep", heroHours(night?.let { it.deepMin + it.lightMin + it.remMin }),
                night?.let { n -> "${timeOf(n.start)} to ${timeOf(n.end)}" + (if (n.ongoing) ", so far" else "") +
                    (t.napsToday.takeIf { it.isNotEmpty() }?.let { ", plus a nap of ${paddedHoursMinutes(it.sumOf { x -> x.asleepMin })}" } ?: "") } ?: "No night synced yet",
                looks.sleep, Modifier.fillMaxWidth(), height = 164.dp, bias = -0.25f) { onTab(Tab.SLEEP) }
            Gap(12)
            BelowFold {
                val restingNow = t?.restingHr?.toDouble()?.let { it to date } ?: trends.latestOf("rhr")
                val rhrUsual = trends.seriesOf("rhr")?.baseline
                val stepsNow = steps?.steps ?: t?.stepsToday ?: day?.stepsTotal
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PictureTile("Heart", AnnotatedString(restingNow?.first?.roundToInt()?.toString() ?: "–"),
                        if (restingNow != null && rhrUsual != null) (restingNow.first - rhrUsual).roundToInt().let { diff ->
                            if (diff == 0) "Asleep, at your usual" else "Asleep, ${abs(diff)} ${if (diff > 0) "above" else "below"} usual" }
                        else hr.bpm?.let { "Now $it bpm" } ?: "Asleep", looks.heart, Modifier.weight(1f), word = "bpm", bias = -0.2f) { onTab(Tab.HEART) }
                    PictureTile("Activity", AnnotatedString(fmtInt(stepsNow)), "${((stepsNow ?: 0) * 100 / goal)}% of ${fmtInt(goal)}", looks.activity, Modifier.weight(1f), word = "steps", bias = -0.1f) { onTab(Tab.ACTIVITY) }
                }
                Gap(12)
                val stress = day?.stressAvg?.toDouble()?.let { it to date } ?: trends.latestOf("stress")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HealthAgeTile(controller, nav, looks.healthAge, Modifier.weight(1f))
                    PictureTile("Stress", AnnotatedString(stress?.first?.roundToInt()?.toString() ?: "–"), stress?.first?.let { stressWord(it) } ?: "No readings yet",
                        looks.stress, Modifier.weight(1f)) { nav.push(dayRoute(DayMetric.STRESS, date.toEpochDay())) }
                }
                Gap(12)
                val spo2 = day?.spo2Avg?.let { it to date } ?: yday?.spo2Avg?.let { it to date.minusDays(1) } ?: trends.latestOf("spo2")
                val temp = day?.tempAvg?.let { it to date } ?: yday?.tempAvg?.let { it to date.minusDays(1) } ?: trends.latestOf("temp")
                PictureTile("Body", AnnotatedString(listOfNotNull(spo2?.first?.let { "%.0f%%".format(it) }, temp?.first?.let { "%.1f°".format(it) }).joinToString("   ").ifEmpty { "–" }),
                    (day?.spo2Min ?: yday?.spo2Min)?.let { "Blood oxygen, lowest ${"%.0f".format(it)}%, and skin temperature" } ?: "Blood oxygen and skin temperature", looks.body, Modifier.fillMaxWidth(), height = 172.dp, bias = -0.62f) { nav.push(dayRoute(DayMetric.BODY, date.toEpochDay())) }

                // ---- More ----
                Gap(18)
                NavGroup {
                    val top = t?.factors?.maxByOrNull { abs(it.points) }
                    IconRow(Icons.sparkle, "What shaped today", top?.let { "${it.name} ${if (it.points >= 0) "+" else "−"}${"%.1f".format(kotlin.math.abs(it.points))}" }) { nav.push(Route.Readiness()) }
                    HorizontalDivider(color = c.line)
                    IconRow(Icons.trends, "Trends", "Two weeks") { nav.push(Route.Trends) }
                }

                Gap(20)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MutedText(if (sync.running) sync.message ?: "Syncing…" else sync.lastActivity?.let { "Synced ${agoOf(it)}" } ?: "Not synced yet", Modifier.weight(1f))
                    PillButton(if (sync.running) "Syncing…" else "Sync now", { controller.syncNow() }, style = ButtonStyle.QUIET, enabled = !sync.running && conn.state == LinkState.CONNECTED)
                }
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
    }.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "How $label is worked out", role = Role.Button, onClick = onClick)
        .padding(6.dp).semantics(mergeDescendants = true) {}) {
        Text(label, style = HL.type.label, color = c.inkSoft)
        BigValue(value, unit, size = 26)
        Gap(6)
        DriverMeter(fraction.toFloat(), color)
        if (from != null || note != null) Text(note ?: shortDate(from!!), style = HL.type.micro, color = c.inkSoft, modifier = Modifier.padding(top = 3.dp))
    }
}
