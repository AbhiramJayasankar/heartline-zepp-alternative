package dev.heartline.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.R
import dev.heartline.app.DayPoint
import dev.heartline.app.HeartlineController
import dev.heartline.app.HourStatUi
import dev.heartline.app.MinuteState
import dev.heartline.app.MinuteUi
import dev.heartline.app.SeriesPoint
import dev.heartline.app.SleepNightUi
import dev.heartline.app.WorkoutUi
import dev.heartline.ui.components.fmtInt
import dev.heartline.ui.components.hm
import dev.heartline.ui.components.rememberMotionAllowed
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.Palette
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Three directions for the Today page, drawn side by side so one can be chosen before it is rolled out:
 *  - Cockpit: readiness as a sweeping instrument dial, the drivers as gauges, the heart on a scope, steps on a ruler.
 *  - Day ribbon: the day as one vertical ribbon from last night to now, coloured by what you were doing, with the
 *    moments that mattered pinned beside it.
 *  - Poster: an enormous cropped readiness number, a serif headline, and full-bleed colour bands for sleep, heart and
 *    movement, each with its own picture.
 * None is wired into the app's navigation yet; the screenshot test renders them.
 */

/** A soft, chunky display serif used only by the Poster direction. */
val PosterSerif = FontFamily(Font(R.font.young_serif, FontWeight.Normal))

/** Everything the directions show, gathered once. */
class TodayData(
    val date: LocalDate,
    val readiness: Int?,
    val recommendation: String,
    val sleepScore: Int?,
    val strain: Double?,
    val battery: Int?,
    val night: SleepNightUi?,
    val nightMinutes: List<MinuteUi>,
    val restingHr: Int?,
    val liveBpm: Int?,
    val steps: Int?,
    val goal: Int,
    val activeMin: Int?,
    val dayStart: Long,
    val hr: List<SeriesPoint>,
    val stepsByHour: List<HourStatUi>,
    val minutes: List<MinuteUi>,
    val workouts: List<WorkoutUi>,
    val headline: String?,
    val weekSleep: List<DayPoint>,
    val weekSteps: List<DayPoint>,
    val weekRhr: List<DayPoint>,
)

@Composable
fun rememberTodayData(controller: HeartlineController): TodayData {
    val today by controller.today.collectAsStateWithLifecycle()
    val trends by controller.trends.collectAsStateWithLifecycle()
    val live by controller.liveHr.collectAsStateWithLifecycle()
    val steps by controller.steps.collectAsStateWithLifecycle()
    val insights by controller.insights.collectAsStateWithLifecycle()
    val date = remember { LocalDate.now() }
    val day by remember(date) { controller.healthDay(date) }.collectAsState(initial = null)
    val yday by remember(date) { controller.healthDay(date.minusDays(1)) }.collectAsState(initial = null)
    val goal = stepGoal(controller)
    val t = today
    val night = t?.lastNight
    val all = (yday?.minutes.orEmpty() + day?.minutes.orEmpty())
    val nightMinutes = if (night == null) emptyList() else all.filter { it.ts in night.start until night.end }
    fun week(key: String) = trends.seriesOf(key)?.points?.takeLast(7).orEmpty()
    return TodayData(
        date = date,
        readiness = t?.readiness,
        recommendation = t?.recommendation ?: "Wear the watch tonight and take a heart check in the morning; readiness learns your baseline from both.",
        sleepScore = t?.sleepScore ?: trends.latestOf("sleep_score")?.first?.roundToInt(),
        strain = t?.strain ?: trends.latestOf("strain")?.first,
        battery = t?.bodyBattery,
        night = night,
        nightMinutes = nightMinutes,
        restingHr = t?.restingHr ?: day?.restingHr,
        liveBpm = live.bpm,
        steps = steps?.steps ?: t?.stepsToday ?: day?.stepsTotal,
        goal = goal,
        activeMin = t?.activeMinutes ?: day?.activeMinutes,
        dayStart = day?.dayStart ?: date.atStartOfDay(java.time.ZoneId.systemDefault()).toEpochSecond(),
        hr = day?.hr.orEmpty(),
        stepsByHour = day?.stepsByHour.orEmpty(),
        minutes = all,
        workouts = day?.workouts.orEmpty(),
        headline = insights.report?.let { r -> r.headline.ifEmpty { r.insights.firstOrNull()?.title.orEmpty() } }?.takeIf { it.isNotBlank() },
        weekSleep = week("sleep_score"),
        weekSteps = week("steps"),
        weekRhr = week("rhr"),
    )
}

private val dateLine = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)

/** Red at 0, amber at 50, green at 100: the colour a readiness-style score sits at. */
private fun Palette.scoreColour(f: Float): Color =
    if (f < 0.5f) lerp(pulse, warn, (f / 0.5f).coerceIn(0f, 1f)) else lerp(warn, ok, ((f - 0.5f) / 0.5f).coerceIn(0f, 1f))

/** Animates from 0 to [target] once, when first shown; holds at [target] when animations are off. */
@Composable
private fun sweepIn(target: Float, durationMs: Int = 1400): Float {
    val motion = rememberMotionAllowed()
    var started by remember { mutableStateOf(!motion) }
    LaunchedEffect(Unit) { started = true }
    val v by animateFloatAsState(if (started) target else 0f, tween(durationMs, easing = FastOutSlowInEasing), label = "sweep")
    return v
}

// =====================================================================================================================
// Direction A: Cockpit
// =====================================================================================================================

@Composable
fun TodayCockpit(controller: HeartlineController) {
    val d = rememberTodayData(controller)
    val c = HL.colors
    ScrollPage {
        Column(
            Modifier.fillMaxWidth()
                .drawBehind {
                    val glow = c.scoreColour((d.readiness ?: 50) / 100f).copy(alpha = if (c.isDark) 0.22f else 0.14f)
                    drawRect(Brush.radialGradient(listOf(glow, Color.Transparent), center = Offset(size.width / 2f, size.width * 0.6f), radius = size.width * 0.75f))
                }
                .statusBarsPadding().padding(horizontal = Gutter).padding(top = 18.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(d.date.format(dateLine), style = HL.type.label, color = c.inkSoft)
            Gap(6)
            ReadinessDial(d.readiness, Modifier.fillMaxWidth(0.92f).aspectRatio(1f))
            Text(d.recommendation, style = HL.type.lead, color = c.ink, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp))
            Gap(26)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SubGauge("Sleep", d.sleepScore?.toString() ?: "–", "of 100", (d.sleepScore ?: 0) / 100f, c.stageLight)
                SubGauge("Strain", d.strain?.let { "%.1f".format(it) } ?: "–", "of 21", ((d.strain ?: 0.0) / 21).toFloat(), c.pulse)
                SubGauge("Battery", d.battery?.toString() ?: "–", "of 100", (d.battery ?: 0) / 100f, c.ok)
            }
        }
        Column(Modifier.padding(horizontal = Gutter)) {
            Gap(22)
            Faceplate {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text((d.liveBpm ?: d.restingHr)?.toString() ?: "–", style = HL.type.score.copy(fontSize = 64.sp, lineHeight = 60.sp), color = c.pulse)
                    Column(Modifier.padding(start = 10.dp, bottom = 6.dp)) {
                        Text("bpm", style = HL.type.rowTitle, color = c.ink)
                        Text(if (d.liveBpm != null) "Heart right now" else "Sleeping heart rate", style = HL.type.caption, color = c.inkSoft)
                    }
                    Spacer(Modifier.weight(1f))
                    d.restingHr?.let { Text("Sleeping $it", style = HL.type.tag, color = c.inkSoft, modifier = Modifier.padding(bottom = 8.dp)) }
                }
                Gap(10)
                Scope(d.hr, d.dayStart, Modifier.fillMaxWidth().height(120.dp))
                Row(Modifier.fillMaxWidth()) {
                    listOf("00", "06", "12", "18", "24").forEachIndexed { i, s ->
                        Text(s, style = HL.type.micro, color = c.inkSoft, modifier = Modifier.weight(1f), textAlign = if (i == 4) TextAlign.End else TextAlign.Start)
                    }
                }
            }
            Gap(12)
            Faceplate {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(fmtInt(d.steps), style = HL.type.score.copy(fontSize = 52.sp, lineHeight = 50.sp), color = c.ink)
                    Text("steps", style = HL.type.rowTitle, color = c.ink, modifier = Modifier.padding(start = 8.dp, bottom = 6.dp))
                    Spacer(Modifier.weight(1f))
                    Text("Goal ${fmtInt(d.goal)}", style = HL.type.tag, color = c.inkSoft, modifier = Modifier.padding(bottom = 8.dp))
                }
                Gap(14)
                StepRuler(d.steps ?: 0, d.goal, Modifier.fillMaxWidth().height(54.dp))
            }
            Gap(12)
            Faceplate {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StageDonut(d.night, Modifier.size(112.dp))
                    Column(Modifier.padding(start = 18.dp)) {
                        Text(hm(d.night?.let { it.deepMin + it.lightMin + it.remMin }), style = HL.type.stat, color = c.ink)
                        Text("asleep last night", style = HL.type.caption, color = c.inkSoft)
                        Gap(10)
                        d.night?.let { n ->
                            Legend("Deep", hm(n.deepMin), c.stageDeep); Legend("Light", hm(n.lightMin), c.stageLight)
                            Legend("REM", hm(n.remMin), c.stageRem); Legend("Awake", hm(n.awakeMin), c.stageAwake)
                        }
                    }
                }
            }
            Gap(28)
        }
    }
}

@Composable
private fun ReadinessDial(readiness: Int?, modifier: Modifier) {
    val c = HL.colors
    val value = sweepIn((readiness ?: 0) / 100f)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            val cx = size.width / 2f; val cy = size.height / 2f
            val ticks = 60
            for (i in 0..ticks) {
                val f = i / ticks.toFloat()
                val a = (135f + 270f * f) * PI.toFloat() / 180f
                val major = i % 6 == 0
                val outer = r * 0.98f
                val inner = r * (if (major) 0.84f else 0.89f)
                val lit = readiness != null && f <= value + 0.0001f
                val col = if (lit) c.scoreColour(f) else c.line
                drawLine(col, Offset(cx + inner * cos(a), cy + inner * sin(a)), Offset(cx + outer * cos(a), cy + outer * sin(a)),
                    strokeWidth = (if (major) 4.dp else 2.5.dp).toPx(), cap = StrokeCap.Round)
            }
            // An inner ring the needle rides on.
            drawArc(c.line.copy(alpha = 0.7f), 135f, 270f, false, topLeft = Offset(cx - r * 0.74f, cy - r * 0.74f), size = Size(r * 1.48f, r * 1.48f), style = Stroke(1.dp.toPx()))
            if (readiness != null) {
                drawArc(c.scoreColour(value).copy(alpha = 0.9f), 135f, 270f * value, false, topLeft = Offset(cx - r * 0.74f, cy - r * 0.74f), size = Size(r * 1.48f, r * 1.48f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                val a = (135f + 270f * value) * PI.toFloat() / 180f
                val tip = Offset(cx + r * 0.80f * cos(a), cy + r * 0.80f * sin(a))
                val tail = Offset(cx + r * 0.66f * cos(a), cy + r * 0.66f * sin(a))
                drawLine(c.ink, tail, tip, strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(c.scoreColour(value), radius = 5.dp.toPx(), center = tip)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Readiness", style = HL.type.label, color = c.inkSoft)
            Text(readiness?.let { (value * 100).roundToInt().toString() } ?: "–", style = HL.type.hero.copy(fontSize = 128.sp, lineHeight = 112.sp), color = c.ink)
            Text(readiness?.let { readinessWord(it) } ?: "Not yet", style = HL.type.section, color = c.scoreColour((readiness ?: 50) / 100f))
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth(0.62f).padding(bottom = 22.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("0", style = HL.type.micro, color = c.inkSoft)
            Text("100", style = HL.type.micro, color = c.inkSoft)
        }
    }
}

@Composable
private fun SubGauge(label: String, value: String, of: String, fraction: Float, colour: Color) {
    val c = HL.colors
    val f = sweepIn(fraction.coerceIn(0f, 1f), 1100)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(100.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = 7.dp.toPx(); val inset = w / 2
                val s = Size(size.width - w, size.height - w)
                drawArc(c.line, 135f, 270f, false, Offset(inset, inset), s, style = Stroke(w, cap = StrokeCap.Round))
                if (f > 0f) drawArc(colour, 135f, 270f * f, false, Offset(inset, inset), s, style = Stroke(w, cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(value, style = HL.type.stat, color = c.ink)
                Text(of, style = HL.type.micro, color = c.inkSoft)
            }
        }
        Text(label, style = HL.type.rowTitle, color = c.ink, modifier = Modifier.offset(y = (-6).dp))
    }
}

@Composable
private fun Faceplate(content: @Composable () -> Unit) {
    val c = HL.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(c.surface.copy(alpha = if (c.isDark) 0.9f else 1f), c.paper)))
            .border(1.dp, c.line, RoundedCornerShape(22.dp)).padding(18.dp),
    ) { content() }
}

/** The day's heart rate on oscilloscope paper. */
@Composable
private fun Scope(hr: List<SeriesPoint>, dayStart: Long, modifier: Modifier) {
    val c = HL.colors
    val reveal = sweepIn(1f, 1600)
    Canvas(modifier) {
        val grid = c.line.copy(alpha = 0.6f)
        for (i in 0..8) { val x = size.width * i / 8f; drawLine(grid, Offset(x, 0f), Offset(x, size.height), 1f) }
        for (i in 0..4) { val y = size.height * i / 4f; drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f) }
        if (hr.size < 2) return@Canvas
        val lo = 40.0; val hi = maxOf(150.0, hr.maxOf { it.v } + 5)
        val p = Path()
        var started = false
        val cut = dayStart + 86400 * reveal
        hr.forEach { s ->
            if (s.t > cut) return@forEach
            val x = ((s.t - dayStart) / 86400.0 * size.width).toFloat()
            val y = (size.height - (s.v - lo) / (hi - lo) * size.height).toFloat()
            if (!started) { p.moveTo(x, y); started = true } else p.lineTo(x, y)
        }
        drawPath(p, c.pulse.copy(alpha = 0.25f), style = Stroke(6.dp.toPx(), join = StrokeJoin.Round))
        drawPath(p, c.pulse, style = Stroke(1.6.dp.toPx(), join = StrokeJoin.Round))
    }
}

/** Steps on a ruler: a tick every thousand, the walked part filled, the goal marked. */
@Composable
private fun StepRuler(steps: Int, goal: Int, modifier: Modifier) {
    val c = HL.colors
    val top = maxOf(goal * 1.25, steps * 1.08, 1000.0)
    val f = sweepIn((steps / top).toFloat(), 1300)
    Canvas(modifier) {
        val barH = 14.dp.toPx(); val y0 = size.height - barH
        drawRoundRect(c.line.copy(alpha = 0.6f), Offset(0f, y0), Size(size.width, barH), CornerRadius(barH / 2))
        drawRoundRect(Brush.horizontalGradient(listOf(c.ok.copy(alpha = 0.55f), c.ok)), Offset(0f, y0), Size(size.width * f, barH), CornerRadius(barH / 2))
        val k = (top / 1000).toInt()
        for (i in 0..k) {
            val x = (i * 1000 / top * size.width).toFloat()
            val major = i % 5 == 0
            drawLine(c.inkSoft.copy(alpha = if (major) 0.8f else 0.4f), Offset(x, y0 - (if (major) 18.dp else 9.dp).toPx()), Offset(x, y0 - 3.dp.toPx()), 1.5.dp.toPx())
        }
        val gx = (goal / top * size.width).toFloat()
        val tri = Path().apply { moveTo(gx, y0 - 2.dp.toPx()); lineTo(gx - 7.dp.toPx(), y0 - 14.dp.toPx()); lineTo(gx + 7.dp.toPx(), y0 - 14.dp.toPx()); close() }
        drawPath(tri, c.ink)
        drawLine(c.ink, Offset(gx, y0 - 2.dp.toPx()), Offset(gx, size.height), 2.dp.toPx())
    }
}

/** Last night's stages as one ring. */
@Composable
private fun StageDonut(night: SleepNightUi?, modifier: Modifier) {
    val c = HL.colors
    val f = sweepIn(1f, 1200)
    Canvas(modifier) {
        val w = 16.dp.toPx(); val inset = w / 2; val s = Size(size.width - w, size.height - w)
        drawArc(c.line, 0f, 360f, false, Offset(inset, inset), s, style = Stroke(w))
        val n = night ?: return@Canvas
        val parts = listOf(n.deepMin to c.stageDeep, n.lightMin to c.stageLight, n.remMin to c.stageRem, n.awakeMin to c.stageAwake)
        val total = parts.sumOf { it.first }.toFloat().takeIf { it > 0 } ?: return@Canvas
        var start = -90f
        parts.forEach { (m, col) ->
            val sweep = 360f * m / total * f
            if (sweep > 1.5f) drawArc(col, start + 0.75f, sweep - 1.5f, false, Offset(inset, inset), s, style = Stroke(w))
            start += sweep
        }
    }
}

@Composable
private fun Legend(name: String, value: String, colour: Color) {
    val c = HL.colors
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 1.dp)) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(colour))
        Text(name, style = HL.type.caption, color = c.inkSoft, modifier = Modifier.padding(start = 6.dp).width(48.dp))
        Text(value, style = HL.type.tag, color = c.ink)
    }
}

// =====================================================================================================================
// Direction B: Day ribbon
// =====================================================================================================================

@Composable
fun TodayRibbon(controller: HeartlineController) {
    val d = rememberTodayData(controller)
    val c = HL.colors
    ScrollPage {
        // Header: the number cropped off the right edge, the advice beside it.
        Box(Modifier.fillMaxWidth().clipToBounds().statusBarsPadding()) {
            Text(
                d.readiness?.toString() ?: "–",
                style = HL.type.hero.copy(fontSize = 230.sp, lineHeight = 200.sp),
                color = c.scoreColour((d.readiness ?: 50) / 100f).copy(alpha = 0.9f),
                softWrap = false, maxLines = 1,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = 28.dp, y = (-8).dp),
            )
            Column(Modifier.padding(start = Gutter, top = 22.dp).fillMaxWidth(0.56f)) {
                Text(d.date.format(dateLine), style = HL.type.label, color = c.inkSoft)
                Gap(18)
                Text(d.readiness?.let { readinessWord(it) } ?: "Readiness", style = HL.type.title, color = c.ink)
                Text("Readiness today", style = HL.type.caption, color = c.inkSoft)
                Gap(12)
                Text(d.recommendation, style = HL.type.bodySmall, color = c.ink)
            }
        }
        Gap(18)
        // Totals in a single typographic line, hairline above and below.
        Column(Modifier.padding(horizontal = Gutter)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                RibbonStat("Slept", hm(d.night?.let { it.deepMin + it.lightMin + it.remMin }), c.stageLight, Modifier.weight(1f))
                RibbonStat("Steps", fmtInt(d.steps), c.ok, Modifier.weight(1f))
                RibbonStat("Active", d.activeMin?.let { "${it}m" } ?: "–", c.warn, Modifier.weight(1f))
                RibbonStat("Sleeping HR", d.restingHr?.toString() ?: "–", c.pulse, Modifier.weight(1f))
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        }
        Gap(14)
        DayRibbon(d)
        Gap(30)
    }
}

@Composable
private fun RibbonStat(label: String, value: String, colour: Color, modifier: Modifier) {
    val c = HL.colors
    Column(modifier) {
        Box(Modifier.width(18.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(colour))
        Gap(6)
        Text(value, style = HL.type.stat.copy(fontSize = 26.sp, lineHeight = 28.sp), color = c.ink, maxLines = 1)
        Text(label, style = HL.type.micro, color = c.inkSoft)
    }
}

private class Pin(val ts: Long, val title: String, val detail: String, val colour: Color)

@Composable
private fun DayRibbon(d: TodayData) {
    val c = HL.colors
    val now = System.currentTimeMillis() / 1000
    val first = d.night?.start?.takeIf { it >= d.dayStart - 12 * 3600 }?.coerceAtMost(d.dayStart) ?: d.dayStart
    val start = d.dayStart + Math.floorDiv(first - d.dayStart, 3600L) * 3600
    val lastData = d.minutes.filter { it.state != MinuteState.NOT_WORN }.maxOfOrNull { it.ts } ?: now
    val end = minOf(maxOf(lastData, start + 6 * 3600), d.dayStart + 86400)
    val hours = ((end - start + 3599) / 3600).toInt().coerceAtLeast(1)
    val hourDp = 30.dp
    val reveal = sweepIn(1f, 1800)

    // The moments worth naming, in time order.
    val pins = buildList {
        d.night?.let { n ->
            if (n.start >= start) add(Pin(n.start, "Fell asleep", timeOf(n.start), c.stageLight))
            add(Pin(n.end, "Woke up", "${timeOf(n.end)} · ${hm(n.deepMin + n.lightMin + n.remMin)} asleep", c.stageRem))
        }
        d.stepsByHour.filter { (it.total ?: 0.0) > 0 }.maxByOrNull { it.total ?: 0.0 }?.let { h ->
            add(Pin(d.dayStart + h.hour * 3600L + 1800, "Busiest hour", "${fmtInt(h.total?.roundToInt())} steps", c.ok))
        }
        d.workouts.forEach { w -> add(Pin(w.start, w.type.replaceFirstChar { it.uppercase() }, "${w.durationS / 60} min" + (w.avgHr?.let { " · avg $it bpm" } ?: ""), c.warn)) }
        d.hr.filter { it.t >= d.dayStart }.maxByOrNull { it.v }?.let { p -> add(Pin(p.t.toLong(), "Peak heart rate", "${p.v.roundToInt()} bpm at ${timeOf(p.t.toLong())}", c.pulse)) }
    }.filter { it.ts in start..end }.sortedBy { it.ts }

    BoxWithConstraints(Modifier.fillMaxWidth().height(hourDp * hours + 24.dp).padding(horizontal = Gutter)) {
        val axisW = 30.dp
        val ribbonX = 48.dp
        val ribbonMax = 34.dp
        val traceL = 92.dp
        val traceR = maxWidth * 0.5f
        val pinX = maxWidth * 0.56f
        Canvas(Modifier.fillMaxSize()) {
            val hPx = hourDp.toPx()
            fun y(ts: Long) = ((ts - start) / 3600f) * hPx
            // Hour lines.
            for (h in 0..hours) drawLine(c.line.copy(alpha = if ((start + h * 3600L - d.dayStart) % (3 * 3600L) == 0L) 0.9f else 0.35f),
                Offset(axisW.toPx(), h * hPx), Offset(size.width, h * hPx), 1f)
            val cut = start + ((end - start) * reveal).toLong()
            // The ribbon: one slice a minute, coloured by state, wider the more you moved.
            val rx = ribbonX.toPx(); val rMax = ribbonMax.toPx(); val base = rMax * 0.42f
            val slice = hPx / 60f + 0.6f
            d.minutes.forEach { m ->
                if (m.ts < start || m.ts > cut) return@forEach
                val col = when (m.state) {
                    MinuteState.SLEEP_DEEP -> c.stageDeep
                    MinuteState.SLEEP_LIGHT -> c.stageLight
                    MinuteState.SLEEP_REM -> c.stageRem
                    MinuteState.ACTIVE -> c.ok
                    MinuteState.IDLE -> c.inkSoft.copy(alpha = 0.28f)
                    MinuteState.CHARGING -> c.warn.copy(alpha = 0.5f)
                    else -> null
                } ?: return@forEach
                val w = if (m.state == MinuteState.ACTIVE) base + (rMax - base) * (m.steps / 140f).coerceIn(0f, 1f) else base
                drawRect(col, Offset(rx + (rMax - w) / 2f, y(m.ts)), Size(w, slice))
            }
            // Heart rate as a vertical trace beside it.
            val tl = traceL.toPx(); val tr = traceR.toPx()
            val pts = d.hr.filter { it.t >= start && it.t <= cut }
            if (pts.size > 1) {
                val p = Path()
                pts.forEachIndexed { i, s ->
                    val x = tl + ((s.v - 40) / 120.0).toFloat().coerceIn(0f, 1f) * (tr - tl)
                    val yy = ((s.t - start) / 3600.0 * hPx).toFloat()
                    if (i == 0) p.moveTo(x, yy) else p.lineTo(x, yy)
                }
                drawPath(p, c.pulse.copy(alpha = 0.85f), style = Stroke(1.3.dp.toPx(), join = StrokeJoin.Round))
            }
            // Leaders from the ribbon to each pin.
            pins.forEach { pin ->
                val yy = y(pin.ts)
                drawCircle(pin.colour, 4.dp.toPx(), Offset(rx + rMax / 2, yy))
                drawLine(pin.colour.copy(alpha = 0.55f), Offset(rx + rMax / 2, yy), Offset(pinX.toPx() - 6.dp.toPx(), yy), 1.dp.toPx())
            }
            // Now, at the foot of the ribbon.
            val ny = y(minOf(maxOf(now, start), end))
            drawCircle(c.pulse.copy(alpha = 0.25f), 10.dp.toPx(), Offset(rx + rMax / 2, ny))
            drawCircle(c.pulse, 5.dp.toPx(), Offset(rx + rMax / 2, ny))
        }
        // Hour labels every three hours.
        for (h in 0..hours) {
            val ts = start + h * 3600L
            if ((ts - d.dayStart) % (3 * 3600L) != 0L) continue
            Text(timeOf(ts).take(2), style = HL.type.micro, color = c.inkSoft, modifier = Modifier.offset(y = hourDp * h - 7.dp))
        }
        // Pins, nudged down so they never overlap.
        var lastY = -100.dp
        pins.forEach { pin ->
            val yy = maxOf(hourDp * ((pin.ts - start) / 3600f) - 10.dp, lastY + 42.dp)
            lastY = yy
            Column(Modifier.offset(x = pinX, y = yy)) {
                Text(pin.title, style = HL.type.rowTitle, color = c.ink, maxLines = 1)
                Text(pin.detail, style = HL.type.caption, color = c.inkSoft, maxLines = 1)
            }
        }
        Text("Heart", style = HL.type.micro, color = c.pulse, modifier = Modifier.offset(x = traceL, y = (-16).dp))
    }
}

// =====================================================================================================================
// Direction C: Poster
// =====================================================================================================================

@Composable
fun TodayPoster(controller: HeartlineController) {
    val d = rememberTodayData(controller)
    val c = HL.colors
    val serif = TextStyle(fontFamily = PosterSerif)
    ScrollPage {
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 18.dp)) {
            Text(d.date.format(dateLine), style = HL.type.label, color = c.inkSoft, modifier = Modifier.padding(horizontal = Gutter))
            // The number, cropped at its feet by the first band.
            Box(Modifier.fillMaxWidth().height(232.dp).clipToBounds()) {
                Text(
                    d.readiness?.toString() ?: "–",
                    style = HL.type.hero.copy(fontSize = 330.sp, lineHeight = 290.sp, letterSpacing = (-6).sp),
                    color = c.ink, softWrap = false, maxLines = 1,
                    modifier = Modifier.offset(x = 6.dp, y = (-28).dp),
                )
                Text(
                    d.readiness?.let { readinessWord(it) } ?: "Not yet",
                    style = serif.copy(fontSize = 30.sp, lineHeight = 34.sp),
                    color = c.scoreColour((d.readiness ?: 50) / 100f),
                    textAlign = TextAlign.End,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 26.dp, end = Gutter).width(124.dp),
                )
            }
        }
        val dim = if (c.isDark) 0.38f else 0.0f
        val sleepBand = lerp(c.stageDeep, Color.Black, dim + 0.08f)
        val heartBand = lerp(c.pulse, Color.Black, dim)
        val moveBand = lerp(c.ok, Color.Black, dim)
        Column(Modifier.fillMaxWidth().background(c.ink).padding(horizontal = Gutter, vertical = 22.dp)) {
            Text(d.recommendation, style = serif.copy(fontSize = 22.sp, lineHeight = 30.sp), color = c.paper)
        }
        // ---- Sleep ----
        Band(sleepBand, "Sleep", hm(d.night?.let { it.deepMin + it.lightMin + it.remMin }), d.sleepScore?.let { "Score $it of 100" } ?: "No night yet") {
            Hypnogram(d.nightMinutes, d.night, Modifier.fillMaxWidth().height(96.dp))
            d.night?.let { n ->
                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Text(timeOf(n.start), style = HL.type.micro, color = Color.White.copy(alpha = 0.7f))
                    Spacer(Modifier.weight(1f))
                    Text("Deep ${hm(n.deepMin)}   REM ${hm(n.remMin)}", style = HL.type.micro, color = Color.White.copy(alpha = 0.85f))
                    Spacer(Modifier.weight(1f))
                    Text(timeOf(n.end), style = HL.type.micro, color = Color.White.copy(alpha = 0.7f))
                }
            }
        }
        // ---- Heart ----
        Band(heartBand, "Heart", (d.restingHr ?: d.liveBpm)?.let { "$it bpm" } ?: "–", "Sleeping heart rate") {
            PosterTrace(d.hr, d.dayStart, Modifier.fillMaxWidth().height(100.dp))
            HourAxis()
        }
        // ---- Move ----
        Band(moveBand, "Move", fmtInt(d.steps), "steps of ${fmtInt(d.goal)}" + (d.activeMin?.let { " · $it active minutes" } ?: "")) {
            HourBars(d.stepsByHour, Modifier.fillMaxWidth().height(84.dp))
            HourAxis()
        }
        // ---- The week, as type ----
        Column(Modifier.padding(horizontal = Gutter).padding(top = 30.dp)) {
            Text("This week", style = serif.copy(fontSize = 30.sp, lineHeight = 34.sp), color = c.ink)
            Gap(10)
            WeekRow("Sleep score", d.weekSleep, c.stageLight) { it.roundToInt().toString() }
            WeekRow("Steps", d.weekSteps, c.ok) { fmtInt(it.roundToInt()) }
            WeekRow("Resting heart", d.weekRhr, c.pulse) { "${it.roundToInt()}" }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.ink))
            d.headline?.let { h ->
                Gap(28)
                Text("“", style = serif.copy(fontSize = 72.sp, lineHeight = 60.sp), color = c.pulse)
                Text(h, style = serif.copy(fontSize = 24.sp, lineHeight = 32.sp), color = c.ink)
                Gap(6)
                Text("From your AI read of the last two weeks", style = HL.type.caption, color = c.inkSoft)
            }
            Gap(32)
        }
    }
}

@Composable
private fun Band(colour: Color, title: String, figure: String, note: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().background(colour).padding(horizontal = Gutter).padding(top = 22.dp, bottom = 20.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(title, style = TextStyle(fontFamily = PosterSerif, fontSize = 34.sp, lineHeight = 38.sp), color = Color.White, modifier = Modifier.weight(1f))
            Text(figure, style = HL.type.score.copy(fontSize = 54.sp, lineHeight = 50.sp), color = Color.White)
        }
        Text(note, style = HL.type.caption, color = Color.White.copy(alpha = 0.78f), modifier = Modifier.align(Alignment.End))
        Gap(14)
        content()
    }
}

/** The night as steps between stages, white on the band. */
@Composable
private fun Hypnogram(minutes: List<MinuteUi>, night: SleepNightUi?, modifier: Modifier) {
    val reveal = sweepIn(1f, 1500)
    Canvas(modifier) {
        val n = night ?: return@Canvas
        val span = (n.end - n.start).toFloat().takeIf { it > 0 } ?: return@Canvas
        val levels = 4
        for (i in 0 until levels) {
            val yy = size.height * (i + 0.5f) / levels
            drawLine(Color.White.copy(alpha = 0.12f), Offset(0f, yy), Offset(size.width, yy), 1f)
        }
        fun level(s: MinuteState) = when (s) { MinuteState.SLEEP_REM -> 1; MinuteState.SLEEP_LIGHT -> 2; MinuteState.SLEEP_DEEP -> 3; else -> 0 }
        if (minutes.isEmpty()) return@Canvas
        val line = Path(); val fill = Path()
        var prevY = 0f
        minutes.forEachIndexed { i, m ->
            val x = (m.ts - n.start) / span * size.width
            if (x > size.width * reveal) return@forEachIndexed
            val yy = size.height * (level(m.state) + 0.5f) / levels
            if (i == 0) { line.moveTo(x, yy); fill.moveTo(x, size.height); fill.lineTo(x, yy) } else { line.lineTo(x, prevY); line.lineTo(x, yy); fill.lineTo(x, prevY); fill.lineTo(x, yy) }
            prevY = yy
        }
        val lastX = ((minOf(minutes.last().ts, n.end) - n.start) / span * size.width).coerceAtMost(size.width * reveal)
        line.lineTo(lastX, prevY)
        fill.lineTo(lastX, prevY); fill.lineTo(lastX, size.height); fill.close()
        drawPath(fill, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.05f), Color.White.copy(alpha = 0.32f))))
        drawPath(line, Color.White, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
    }
}

@Composable
private fun PosterTrace(hr: List<SeriesPoint>, dayStart: Long, modifier: Modifier) {
    val reveal = sweepIn(1f, 1600)
    Canvas(modifier) {
        if (hr.size < 2) return@Canvas
        val lo = hr.minOf { it.v } - 4; val hi = hr.maxOf { it.v } + 4
        val line = Path(); val fill = Path()
        var lastX = 0f
        hr.forEachIndexed { i, s ->
            val x = ((s.t - dayStart) / 86400.0 * size.width).toFloat()
            if (x > size.width * reveal) return@forEachIndexed
            val yy = (size.height - (s.v - lo) / (hi - lo) * size.height).toFloat()
            if (i == 0) { line.moveTo(x, yy); fill.moveTo(x, size.height); fill.lineTo(x, yy) } else { line.lineTo(x, yy); fill.lineTo(x, yy) }
            lastX = x
        }
        fill.lineTo(lastX, size.height); fill.close()
        drawPath(fill, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.0f))))
        drawPath(line, Color.White, style = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round))
    }
}

@Composable
private fun HourBars(hours: List<HourStatUi>, modifier: Modifier) {
    val reveal = sweepIn(1f, 1200)
    Canvas(modifier) {
        val top = hours.maxOfOrNull { it.total ?: 0.0 }?.takeIf { it > 0 } ?: return@Canvas
        val slot = size.width / 24f; val w = slot * 0.62f
        hours.forEach { h ->
            val v = (h.total ?: 0.0) / top
            val bh = (v * size.height * reveal).toFloat().coerceAtLeast(2.dp.toPx())
            drawRoundRect(Color.White.copy(alpha = if (v > 0.15) 0.95f else 0.35f), Offset(h.hour * slot + (slot - w) / 2, size.height - bh), Size(w, bh), CornerRadius(w / 3))
        }
    }
}

@Composable
private fun HourAxis() {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        listOf("00", "06", "12", "18", "24").forEachIndexed { i, s ->
            Text(s, style = HL.type.micro, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.weight(1f), textAlign = if (i == 4) TextAlign.End else TextAlign.Start)
        }
    }
}

@Composable
private fun WeekRow(label: String, points: List<DayPoint>, colour: Color, fmt: (Double) -> String) {
    val c = HL.colors
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.ink))
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = HL.type.rowTitle, color = c.ink, modifier = Modifier.weight(1f))
        val vals = points.map { it.value }
        val top = vals.filterNotNull().maxOrNull()?.takeIf { it > 0 }
        val bottom = vals.filterNotNull().minOrNull()
        Canvas(Modifier.width(112.dp).height(28.dp)) {
            if (top == null || bottom == null) return@Canvas
            val slot = size.width / 7f
            vals.forEachIndexed { i, v ->
                if (v == null) return@forEachIndexed
                val f = if (top == bottom) 0.6f else (0.25f + 0.75f * ((v - bottom) / (top - bottom)).toFloat())
                val bh = size.height * f
                drawRoundRect(if (i == vals.lastIndex) colour else c.inkSoft.copy(alpha = 0.35f), Offset(i * slot + slot * 0.2f, size.height - bh), Size(slot * 0.6f, bh), CornerRadius(3f))
            }
        }
        Text(vals.lastOrNull { it != null }?.let(fmt) ?: "–", style = HL.type.stat.copy(fontSize = 26.sp), color = c.ink, textAlign = TextAlign.End, modifier = Modifier.width(80.dp))
    }
}

