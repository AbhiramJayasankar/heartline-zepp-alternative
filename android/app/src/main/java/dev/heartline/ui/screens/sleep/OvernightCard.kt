package dev.heartline.ui.screens.sleep

import dev.heartline.ui.components.charts.ChartLine
import dev.heartline.ui.components.charts.ChartSpan
import dev.heartline.ui.components.charts.InteractiveChart
import dev.heartline.ui.components.charts.LiveCheckPanel
import dev.heartline.ui.components.charts.of
import dev.heartline.ui.components.scenes.rememberNow
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.Gutter
import dev.heartline.ui.screens.heart.TrendExtras
import dev.heartline.ui.screens.section
import dev.heartline.ui.screens.watch.ToggleRow
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.app.SeriesPoint
import dev.heartline.app.SleepNightUi
import dev.heartline.service.hrv.OvernightSettings
import dev.heartline.ui.Navigator
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.Area
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.hue
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Overnight HRV for the night ending on [date]: the switch, what the engine is doing, the night's HRV (median of clean
 * samples), its breathing and heart rate, every sample on a chart across the night, and why any were set aside.
 */
@Composable
fun OvernightCard(controller: HeartlineController, date: LocalDate, night: SleepNightUi?, nav: Navigator) {
    val c = HL.colors
    val o by controller.overnight.collectAsStateWithLifecycle()
    val samples = o.samples.filter { it.night == date }.sortedBy { it.ts }
    val clean = samples.filter { it.rmssd != null }
    fun med(v: List<Double>) = v.sorted().let { if (it.isEmpty()) null else if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2 }
    Gap(10)
    Card(Modifier.section(nav, "hrv_sleep"), padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Overnight HRV", style = HL.type.bodyStrong, color = c.ink)
                Text(if (o.enabled) o.status.takeIf { it != "Off" } ?: "Starting…" else "Off", style = HL.type.small, color = c.inkSoft)
            }
            Switch(o.enabled, { controller.setOvernight(it) },
                colors = switchColors())
        }
        if (o.enabled) Details("Every ${o.nightEvery} min, ${o.nightLen} min each", key = "night-schedule") { Schedule(o.nightEvery, o.nightLen, OvernightSettings.NIGHT_EVERY) { e, l -> controller.setHrvSchedule(true, e, l) } }
        if (samples.isEmpty()) {
            Gap(8)
            MutedText(if (o.enabled) "No samples for this night yet. Once the watch has labelled 15 minutes as sleep, a ${o.nightLen}-minute heart check runs every ${o.nightEvery} minutes until you wake. " +
                "One that isn't clean is retried twice, 2 minutes apart. Keep the phone near the watch." else
                "When on, Heartline takes short heart checks (3 minutes every 15, adjustable) while the watch says you're asleep, inside a window around your usual sleep times. " +
                    "A check that isn't clean is retried twice. It gives a nightly HRV and breathing rate, and once three nights have it, readiness uses overnight HRV. " +
                    "It costs some watch and phone battery; the event log records how much.")
            return@Card
        }
        Gap(10)
        Row(Modifier.fillMaxWidth()) {
            Fact("HRV, median", med(clean.map { it.rmssd!! })?.roundToInt()?.toString() ?: "–", Modifier.weight(1f), unit = "ms")
            Fact("Breathing", med(clean.mapNotNull { it.breathing })?.let { "%.1f".format(it) } ?: "–", Modifier.weight(1f), unit = "/min")
            Fact("Heart rate", med(clean.mapNotNull { it.hr })?.roundToInt()?.toString() ?: "–", Modifier.weight(1f), unit = "bpm")
        }
        Details("Samples through the night", key = "night-samples") {
        val retried = samples.count { it.attempt > 0 }
        MutedText("${clean.size} of ${samples.size} samples clean" + (if (retried > 0) " ($retried were retries)" else "") + if (samples.size > clean.size) {
            val reasons = samples.filter { it.rmssd == null }.groupingBy { it.reason ?: "unclear" }.eachCount()
            "; set aside: " + reasons.entries.joinToString(", ") { (r, n) -> if (n > 1) "$r ($n)" else r }
        } else ".")
        if (clean.size >= 2) {
            Gap(10)
            val from = (night?.start ?: samples.first().ts - 1800).toDouble().coerceAtMost(samples.first().ts.toDouble() - 600)
            val to = (night?.end ?: samples.last().ts + 1800).toDouble().coerceAtLeast(samples.last().ts.toDouble() + 600)
            InteractiveChart(
                listOf(
                    ChartLine(clean.map { SeriesPoint(it.ts.toDouble(), it.rmssd!!) }, c.hue(Area.SLEEP), "HRV", "ms", gap = 4 * 3600.0, spacing = 1800.0),
                    ChartLine(clean.mapNotNull { s -> s.hr?.let { SeriesPoint(s.ts.toDouble(), it) } }, c.pulse, "Heart rate", "bpm", width = 0.dp, axis = false, gap = 4 * 3600.0),
                    ChartLine(clean.mapNotNull { s -> s.breathing?.let { SeriesPoint(s.ts.toDouble(), it) } }, c.oxygen, "Breathing", "/min", width = 0.dp, axis = false, gap = 4 * 3600.0, format = { "%.1f".format(it) }),
                ),
                from, to, height = 150.dp,
                spans = listOfNotNull(night?.let { ChartSpan(it.start.toDouble(), it.end.toDouble(), c.hue(Area.SLEEP).copy(alpha = 0.08f), "Asleep") }),
                title = "HRV, one dot per clean sample",
            )
        }
        val trends by controller.trends.collectAsStateWithLifecycle()
        trends?.series?.firstOrNull { it.key == "hrv_sleep" }?.takeIf { s -> s.points.count { it.value != null } >= 2 }?.let { s ->
            Gap(12)
            Text("Night by night", style = HL.type.label, color = c.inkSoft)
            DayBars(s.points, c.hue(Area.SLEEP), line = true, height = 100.dp, reference = s.baseline, referenceLabel = s.baseline?.let { "your usual, ${it.roundToInt()} ms" }, unit = "ms")
            TrendExtras(s, showAbout = false)
        }
        Gap(8)
        Text("HRV asleep runs higher than in a daytime check, so it is only compared with other nights. It's usually highest in deep sleep, early in the night.",
            style = HL.type.caption, color = c.inkSoft)
        }
    }
}

/**
 * Daytime HRV on [date]: the switch, its status, the day's automatic samples taken while you were still, and the heart
 * checks you started yourself that day (from the app, the watch or the assistant), drawn as their own dots.
 */
@Composable
fun DayHrvCard(controller: HeartlineController, date: LocalDate) {
    val c = HL.colors
    val o by controller.overnight.collectAsStateWithLifecycle()
    val allChecks by controller.checks.collectAsStateWithLifecycle()
    val zone = ZoneId.systemDefault()
    val samples = o.daySamples.filter { it.night == date }.sortedBy { it.ts }
    val clean = samples.filter { it.rmssd != null }
    val manual = allChecks.filter { it.rmssd != null && !it.friend && Instant.ofEpochSecond(it.start).atZone(zone).toLocalDate() == date }.sortedBy { it.start }
    Card(padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("HRV through the day", style = HL.type.bodyStrong, color = c.ink)
                Text(if (o.allDay) o.dayStatus.takeIf { it != "Off" } ?: "Starting…" else "Off", style = HL.type.small, color = c.inkSoft)
            }
            Switch(o.allDay, { controller.setAllDayHrv(it) },
                colors = switchColors())
        }
        if (o.allDay) RunningCheck(controller)
        if (o.allDay) ToggleRow("Show a heart on the watch", "When a check gets going, so you know to keep still. It buzzes once.", o.dayAlert) { controller.setDayCheckAlert(it) }
        if (o.allDay) Details("${o.dayLen}-minute checks, then ${o.dayEvery} min apart", key = "day-schedule") { Schedule(o.dayEvery, o.dayLen, OvernightSettings.DAY_EVERY, day = true) { e, l -> controller.setHrvSchedule(false, e, l) } }
        if (samples.isEmpty() && manual.isEmpty()) {
            Gap(8)
            MutedText(if (o.allDay) "No samples this day yet. Once the watch has counted no steps for a minute, a ${o.dayLen}-minute heart check runs, and checks keep going back to back until one is clean. " +
                "Then it waits ${o.dayEvery} minutes, as it does after 7 checks without steps that weren't clean. A check you walk during waits 2, 4, 8, then 16 minutes before the next try." else
                "When on, Heartline takes a short heart check whenever you've stopped walking for a minute, trying until it gets a clean one, then waits (30 minutes by default), so you can see how HRV moves through the day. " +
                    "Daytime HRV changes a lot with posture, food, caffeine and stress, so it doesn't feed readiness. It costs some battery.")
            return@Card
        }
        Gap(10)
        val v = (clean.mapNotNull { it.rmssd } + manual.mapNotNull { it.rmssd }).sorted()
        Row(Modifier.fillMaxWidth()) {
            Fact("HRV, median", v.takeIf { it.isNotEmpty() }?.let { it[it.size / 2].roundToInt().toString() } ?: "–", Modifier.weight(1f), unit = "ms")
            Fact("Range", if (v.size >= 2) "${v.first().roundToInt()}–${v.last().roundToInt()}" else "–", Modifier.weight(1f), unit = "ms")
            if (samples.isNotEmpty()) Fact("Clean", "${clean.size}", Modifier.weight(1f), unit = "of ${samples.size} tries")
            else Fact("Heart checks", "${manual.size}", Modifier.weight(1f), unit = "by you")
        }
        if (manual.isNotEmpty() && samples.isNotEmpty()) {
            Gap(4)
            MutedText("Includes ${manual.size} heart check${if (manual.size == 1) "" else "s"} you started, shown as the separate dots.")
        }
        if (v.isNotEmpty()) {
            Gap(10)
            val start = date.atStartOfDay(zone).toEpochSecond().toDouble()
            InteractiveChart(
                listOf(
                    ChartLine(clean.map { SeriesPoint(it.ts.toDouble(), it.rmssd!!) }, c.pulse, "HRV", "ms", gap = 6 * 3600.0, spacing = 3600.0),
                    // Heart checks you started: dots only (no joins), so they stand apart from the automatic line.
                    ChartLine(manual.map { SeriesPoint(it.start.toDouble(), it.rmssd!!) }, c.ok, "Your heart check", "ms", gap = 1.0),
                    ChartLine(clean.mapNotNull { s -> s.hr?.let { SeriesPoint(s.ts.toDouble(), it) } } + manual.mapNotNull { m -> m.hr?.let { SeriesPoint(m.start.toDouble(), it) } }
                        .sortedBy { it.t }, c.ink, "Heart rate", "bpm", width = 0.dp, axis = false, gap = 6 * 3600.0),
                ),
                start, start + 86_400, height = 150.dp,
                title = if (manual.isEmpty()) "HRV, one dot per sample" else "HRV, your own checks in green",
            )
        }
        Gap(8)
        MutedText("Compare times of day with each other, not with overnight or morning checks. HRV is usually lowest in the afternoon and after meals or coffee.")
    }
}

/** How often and how long the automatic samples run. Longer and more often gives steadier numbers at more battery. */
@Composable
private fun Schedule(every: Int, length: Int, everyOptions: List<Int>, day: Boolean = false, onChange: (Int, Int) -> Unit) {
    val c = HL.colors
    Gap(10)
    Text(if (day) "After a clean reading, wait" else "Every", style = HL.type.label, color = c.inkSoft)
    Gap(4)
    Segmented(everyOptions.map { it to if (it == 60) "1 h" else "$it min" }, every, { onChange(it, length) }, Modifier.fillMaxWidth())
    Gap(8)
    Text("Each sample lasts", style = HL.type.label, color = c.inkSoft)
    Gap(4)
    Segmented(OvernightSettings.LENGTHS.map { it to "$it min" }, length, { onChange(every, it) }, Modifier.fillMaxWidth())
    Gap(4)
    Text(if (day) "Checks of $length minutes run until one is clean, then wait $every minutes. After 3 in a row that aren't clean, or one you stop, they wait an hour. Longer checks give steadier HRV but are harder to get clean." else
        "Recording ${length} of every ${every} minutes (${(100.0 * length / every).roundToInt()}% of the time). Longer samples give steadier HRV; more often costs more battery.",
        style = HL.type.caption, color = c.inkSoft)
}

/** Seconds left and the share done of a running heart check, ticking each second. */
@Composable
private fun checkProgress(startedAt: Long, seconds: Int): Pair<Long, Float> {
    val now = rememberNow().longValue
    val elapsed = (now / 1000 - startedAt).coerceIn(0, seconds.toLong())
    val progress = if (seconds > 0) elapsed.toFloat() / seconds else 0f
    return (seconds - elapsed) to progress
}


@Composable
internal fun ActiveSessionPill(
    tag: String,
    title: String,
    statusText: String,
    progress: Float,
    onClickLabel: String,
    onStopLabel: String,
    onOpen: () -> Unit,
    onStop: () -> Unit,
    titleLines: Int = 1,
) {
    val c = HL.colors
    val titleStyle = HL.type.bodyStrong
    val ringSize = 22.dp
    val rowHeight = maxOf(56.dp, with(LocalDensity.current) { titleStyle.lineHeight.toDp() } * titleLines + 8.dp)
    // Place the ring at (height / 2, height / 2), concentric with the capsule's rounded end.
    val edgeInset = (rowHeight - ringSize) / 2
    val shape = RoundedCornerShape(percent = 50)
    // The tab bar's glass, softer behind: a whole line of text stands on it while the page's own text passes under.
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Gutter, vertical = 4.dp)
            .testTag(tag)
            .dropShadow(shape, Shadow(radius = 16.dp, color = Color.Black.copy(alpha = if (c.isDark) 0.4f else 0.14f), offset = DpOffset(0.dp, 4.dp)))
            .liquidGlass(LocalGlassBackdrop.current, blur = 9.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .height(rowHeight)
                .clickable(onClickLabel = onClickLabel) { onOpen() }
                .padding(horizontal = edgeInset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val trackColor = c.ink.copy(alpha = 0.24f)
            val clamped = progress.coerceIn(0f, 1f)
            Canvas(Modifier.size(ringSize).testTag("$tag-ring")) {
                val stroke = 2.5.dp.toPx()
                val radius = (size.minDimension - stroke) / 2f
                drawCircle(color = trackColor, radius = radius, style = Stroke(width = stroke))
                if (clamped > 0f) {
                    drawArc(
                        color = c.pulse,
                        startAngle = -90f,
                        sweepAngle = 360f * clamped,
                        useCenter = false,
                        topLeft = Offset(stroke / 2f, stroke / 2f),
                        size = Size(radius * 2f, radius * 2f),
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                title,
                modifier = Modifier.weight(1f),
                style = titleStyle,
                color = c.ink,
                maxLines = titleLines,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            // Full ink, as on the tab bar: the softer ink gets lost over pictures.
            Text(statusText, modifier = Modifier.testTag("$tag-status"), style = HL.type.label, color = c.ink, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(8.dp))
            // Keep the stop action distinct from opening the active session.
            Box(
                Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable(role = Role.Button, onClickLabel = onStopLabel) { onStop() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Stop",
                    style = HL.type.label,
                    color = c.paper,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp)
                        .testTag("$tag-stop-face")
                        .clip(RoundedCornerShape(50))
                        .background(c.ink)
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                )
            }
        }
    }
}

/**
 * Across the top of every screen while an automatic heart check records: a small determinate progress ring,
 * what it is, the time left, and Stop. Tapping it opens the page that shows the result.
 */
@Composable
fun HrvCheckBanner(controller: HeartlineController, onOpen: (night: Boolean) -> Unit) {
    val run by controller.hrvCheck.collectAsStateWithLifecycle()
    val r = run ?: return
    val (left, done) = checkProgress(r.startedAt, r.seconds)
    ActiveSessionPill(
        tag = "hrv-check-banner",
        title = "HRV Check running",
        statusText = "${minutesSeconds(left)} left",
        progress = done,
        onClickLabel = "Open heart checks",
        onStopLabel = "Stop the heart check",
        onOpen = { onOpen(r.night) },
        onStop = { controller.stopHrvCheck() },
    )
}

/**
 * Across the top of every screen (except [Route.CheckRun]) while a manual heart check is running or analysing:
 * tapping reopens the live check page, and Stop cancels it.
 */
@Composable
fun ManualCheckBanner(controller: HeartlineController, onOpen: () -> Unit) {
    val run by controller.checkRun.collectAsStateWithLifecycle()
    val r = run?.takeIf { it.result == null && it.error == null } ?: return
    val (left, done) = checkProgress(r.startedAt, r.seconds)
    ActiveSessionPill(
        tag = "manual-check-banner",
        title = "HRV Check running",
        statusText = if (r.analysing) "Analysing" else "${minutesSeconds(left)} left",
        progress = if (r.analysing) 1f else done,
        onClickLabel = "Open heart check",
        onStopLabel = "Stop the heart check",
        onOpen = onOpen,
        onStop = { controller.cancelCheck() },
    )
}

/** Inside the daytime HRV card while a check records: a bar filling over its length, and the seconds left. */
@Composable
internal fun RunningCheck(controller: HeartlineController) {
    val run by controller.hrvCheck.collectAsStateWithLifecycle()
    val r = run?.takeIf { !it.night } ?: return
    val c = HL.colors
    val (left, done) = checkProgress(r.startedAt, r.seconds)
    Gap(10)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Recording now" + if (r.attempt > 0) ", try ${r.attempt + 1}" else "", style = HL.type.bodyStrong, color = c.pulse, modifier = Modifier.weight(1f))
        Text("${minutesSeconds(left)} left", style = HL.type.label, color = c.ink)
        Spacer(Modifier.width(12.dp))
        Text("Stop", style = HL.type.label, color = c.paper, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(c.ink)
            .clickable(role = Role.Button, onClickLabel = "Stop the heart check") { controller.stopHrvCheck() }
            .padding(horizontal = 14.dp, vertical = 7.dp))
    }
    Gap(6)
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(c.gridMajor)) {
        Box(Modifier.fillMaxWidth(done).height(6.dp).background(c.pulse))
    }
    val live by controller.liveCheck.collectAsStateWithLifecycle()
    Gap(12)
    LiveCheckPanel(live)
}
