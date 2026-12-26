package dev.heartline.ui.screens.heart

import dev.heartline.ui.components.charts.HrTraceChart
import dev.heartline.ui.components.scenes.HeroNumber
import dev.heartline.ui.components.scenes.Pictures
import dev.heartline.ui.components.scenes.Scene
import dev.heartline.ui.components.scenes.rememberNow
import dev.heartline.ui.components.scenes.rememberScenePicture
import dev.heartline.ui.components.scenes.scenery
import dev.heartline.ui.screens.BelowFold
import dev.heartline.ui.screens.Fold
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.Gutter
import dev.heartline.ui.screens.ScrollPage
import dev.heartline.ui.screens.TabHeader
import dev.heartline.ui.screens.activity.ForFriendToggle
import dev.heartline.ui.screens.activity.FriendTag
import dev.heartline.ui.screens.activity.TrendTiles
import dev.heartline.ui.screens.agoOf
import dev.heartline.ui.screens.dateTimeOf
import dev.heartline.ui.screens.sleep.DayHrvCard
import dev.heartline.ui.screens.timeOf
import dev.heartline.ui.screens.today.rhythmColor
import dev.heartline.ui.screens.today.rhythmText
import dev.heartline.ui.screens.today.seriesOf
import dev.heartline.ui.screens.watch.AllDayHrvCard
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.CheckUi
import dev.heartline.app.HeartlineController
import dev.heartline.app.HrPoint
import dev.heartline.app.LinkState
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.HL
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Heart: the live reading on ECG paper, the picked day in full (resting, range, chart, zones, hour by hour), resting
 * heart rate and HRV over two weeks against your usual level, and the heart check with its history.
 */
@Composable
fun HeartScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val conn by controller.connection.collectAsStateWithLifecycle()
    val hr by controller.liveHr.collectAsStateWithLifecycle()
    val checks by controller.checks.collectAsStateWithLifecycle()
    val checkRun by controller.checkRun.collectAsStateWithLifecycle()
    val checkRunning = checkRun?.let { it.result == null && it.error == null } == true
    val trends by controller.trends.collectAsStateWithLifecycle()
    var window by rememberSaveable { mutableLongStateOf(3600L) }
    var length by rememberSaveable { mutableStateOf(120) }
    var forFriend by rememberSaveable { mutableStateOf(false) }
    val clock = rememberNow(5000)
    val connected = conn.state == LinkState.CONNECTED
    val today = remember { LocalDate.now() }
    var epochDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    val date = LocalDate.ofEpochDay(epochDay)
    val day by remember(epochDay) { controller.healthDay(date) }.collectAsStateWithLifecycle(initialValue = null)

    ScrollPage {
        // ---- Live ----
        val dayHr = remember(day) { day?.hr.orEmpty().map { it.t.toLong() to it.v.toFloat() } }
        val heroPicture = rememberScenePicture(Pictures.heart(hr.bpm.takeIf { hr.streaming } ?: dayHr.lastOrNull()?.second?.toInt()))
        TabHeader("Heart", "heart", heroPicture, Modifier.scenery(Scene.PULSE, bpm = hr.bpm.takeIf { hr.streaming }, hr = dayHr),
            // The day picked here is the one "Through the day" shows below.
            day = if (date == today) "Today" else if (date == today.minusDays(1)) "Yesterday" else date.format(weekdayDateEn),
            dayInFull = date.format(fullDateEn),
            onPrev = { epochDay-- }, onNext = { epochDay++ }, nextEnabled = date < today) {
            val todayDay by remember { controller.healthDay(LocalDate.now()) }.collectAsStateWithLifecycle(initialValue = null)
            val synced = todayDay?.hr?.lastOrNull()
            val shown = hr.bpm ?: synced?.v?.roundToInt()
            HeroNumber(AnnotatedString(shown?.toString() ?: "–"), "bpm",
                Modifier.semantics(mergeDescendants = true) { contentDescription = shown?.let { "Heart rate $it beats per minute" + if (hr.streaming) ", live" else "" } ?: "No heart rate reading" })
            Gap(8)
            MutedText(when {
                !connected -> "Connect to the watch to see your heart rate."
                hr.streaming && hr.bpm == null -> "Measuring. The watch takes a minute or two to settle on the first reading."
                hr.streaming -> "Live, updated ${hr.ts?.let { agoOf(it) } ?: ""}."
                hr.ts != null -> "Read ${agoOf(hr.ts!!)}"
                synced != null -> "Read at ${timeOf(synced.t.toLong())}"
                else -> "No reading yet"
            })
            Gap(12)
            PillButton(if (hr.streaming) "Stop live heart rate" else "Start live heart rate", { controller.setLiveHr(!hr.streaming) }, style = ButtonStyle.PULSE, pressed = hr.streaming, enabled = connected)
            // Live readings joined with what the watch synced, so the trace is never empty while there is data.
            val yDay by remember { controller.healthDay(LocalDate.now().minusDays(1)) }.collectAsStateWithLifecycle(initialValue = null)
            val trace = remember(hr.recent, todayDay, yDay) {
                val synced = (yDay?.hr.orEmpty() + todayDay?.hr.orEmpty()).map { HrPoint(it.t.toLong(), it.v.roundToInt()) }
                // Minutes that have live readings keep those (finer); the rest come from the synced record.
                val liveMinutes = hr.recent.mapTo(HashSet()) { it.ts / 60 }
                (synced.filter { it.ts / 60 !in liveMinutes } + hr.recent).sortedBy { it.ts }
            }
            if (trace.isNotEmpty()) {
                Gap(14)
                Card(padding = 14.dp) {
                    Segmented(listOf(600L to "10 min", 3600L to "1 hour", 86400L to "24 hours"), window, { window = it })
                    Gap(6)
                    HrTraceChart(trace, window, clock.longValue / 1000)
                }
            }
        }

        Column(Modifier.padding(horizontal = Gutter)) {
            // ---- The day ----
            Gap(12)
            day?.let { HeartDay(it, nav) } ?: MutedText("Loading…")
            BelowFold {
                Gap(10)
                AllDayHrvCard(controller, date)
                Gap(10)
                DayHrvCard(controller, date)
                // ---- Heart check ----
                Heading("Heart check")
                Card {
                    MutedText("Sit still with the watch snug. Heartline records your raw pulse, finds every beat and measures heart rate variability, rhythm regularity and breathing.")
                    Gap(12)
                    Segmented(listOf(60 to "1 min", 120 to "2 min", 300 to "5 min"), length, { length = it })
                    Gap(4)
                    ForFriendToggle("check", forFriend) { forFriend = it }
                    Gap(8)
                    PillButton(
                        when {
                            checkRunning -> "Heart check running, open"
                            forFriend -> "Start a friend's heart check"
                            else -> "Start heart check"
                        },
                        {
                            if (!checkRunning) {
                                controller.startCheck(length, forFriend)
                                forFriend = false
                            }
                            nav.push(Route.CheckRun)
                        },
                        Modifier.fillMaxWidth(),
                        enabled = connected || checkRunning,
                    )
                    if (!connected) { Gap(6); MutedText("Connect to the watch first.") }
                }
                Gap(8)
                if (checks.isEmpty()) Note("No checks yet. A 2-minute check each morning, before coffee, builds your HRV baseline and feeds readiness.")
                val rows = @Composable { list: List<CheckUi> -> list.forEach { ch -> CheckRow(ch, nav) } }
                rows(remember(checks) { checks.take(3) })
                if (checks.size > 3) { Gap(10); Fold("Earlier checks", status = "${checks.size - 3}") { rows(remember(checks) { checks.drop(3) }) } }
            }

            BelowFold(after = 2) {
                // ---- Two weeks ----
                Heading("Two weeks")
                TrendTiles(listOf(trends.seriesOf("rhr"), trends.seriesOf("hrv"), trends.seriesOf("awake_rhr"), trends.seriesOf("stress")), nav)
            }
            Gap(28)
        }
    }
}

/** One heart check in the list: when, its rhythm, and its HRV. */
@Composable
private fun CheckRow(ch: CheckUi, nav: Navigator) {
    val c = HL.colors
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open heart check", role = Role.Button) { nav.push(Route.CheckResult(ch.id)) }
        .semantics(mergeDescendants = true) {}.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(rhythmColor(ch.rhythm), 10.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(dateTimeOf(ch.start), style = HL.type.bodyStrong, color = c.ink)
                if (ch.friend) FriendTag(Modifier.padding(start = 8.dp))
            }
            MutedText(rhythmText(ch.rhythm))
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("${fmtInt(ch.rmssd?.roundToInt())} ms", style = HL.type.stat.copy(fontSize = 22.sp), color = c.ink)
            MutedText("HRV · ${fmtInt(ch.hr?.roundToInt())} bpm")
        }
    }
    HorizontalDivider(color = c.line)
}
