package dev.heartline.ui.components.charts

import dev.heartline.ui.components.fmtInt
import dev.heartline.ui.components.shortWeekdayEn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.heartline.analytics.PowerUse
import dev.heartline.app.watch.DayUseUi
import dev.heartline.app.watch.TouchUi
import dev.heartline.app.watch.UseUi
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.Palette
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Each use of the battery in one colour wherever it is shown; what the watch always draws stays grey. */
fun Palette.of(use: PowerUse): Color = when (use) {
    PowerUse.IDLE -> lerp(surface, inkSoft, 0.55f); PowerUse.SCREEN -> warn; PowerUse.SENSOR -> pulse; PowerUse.CHECK -> sleepDeep
    PowerUse.CAPTURE -> sleepRem; PowerUse.WORKOUT -> ok; PowerUse.TRANSFER -> oxygen; PowerUse.BUZZ -> ink
}

/** [uses] as one bar, in proportion. */
@Composable
fun UseBar(uses: List<UseUi>, modifier: Modifier = Modifier, height: Dp = 22.dp) {
    val c = HL.colors
    val total = uses.sumOf { it.percent }.coerceAtLeast(1e-9)
    Row(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(7.dp)).semantics { contentDescription = uses.joinToString { "${it.use.title} ${"%.0f".format(it.percent / total * 100)}%" } },
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        uses.filter { it.percent / total > 0.004 }.forEach { u -> Box(Modifier.weight((u.percent / total).toFloat()).fillMaxHeight().background(c.of(u.use))) }
    }
}

/** A column a day, stacked by what used the battery. Tap one to choose it. */
@Composable
fun UseDays(days: List<DayUseUi>, picked: LocalDate?, modifier: Modifier = Modifier, height: Dp = 170.dp, onPick: (LocalDate) -> Unit) {
    val c = HL.colors; val tm = rememberTextMeasurer()
    val top = days.maxOfOrNull { it.percent }?.coerceAtLeast(5.0) ?: return
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = "Battery used each day, up to ${"%.0f".format(top)}%" }
        .pointerInput(days) { detectTapGestures { o -> days.getOrNull((o.x / (size.width - 34.dp.toPx()) * days.size).toInt())?.let { onPick(it.date) } } }) {
        val axis = 34.dp.toPx(); val foot = 20.dp.toPx(); val plot = size.height - foot - 6.dp.toPx()
        val step = roundStep(top, 3)
        fun y(v: Double) = 6.dp.toPx() + plot * (1 - (v / top)).toFloat()
        generateSequence(0.0) { it + step }.takeWhile { it <= top }.forEach { v -> drawLine(c.line, Offset(0f, y(v)), Offset(size.width - axis, y(v)), 1f); label(tm, "%.0f%%".format(v), size.width - axis + 5.dp.toPx(), y(v) - 7.dp.toPx(), c.inkSoft) }
        val slot = (size.width - axis) / days.size; val w = min(slot * 0.72f, 34.dp.toPx()); val gap = 1.5.dp.toPx()
        days.forEachIndexed { i, d ->
            val x = slot * i + (slot - w) / 2; var base = y(0.0)
            val dim = if (picked == null || picked == d.date) 1f else 0.42f
            PowerUse.entries.forEach { u -> d.uses.firstOrNull { it.use == u }?.let { p ->
                val h = (p.percent / top * plot).toFloat()
                if (h > 0.5f) { drawRoundRect(c.of(u).copy(alpha = dim), Offset(x, base - h), Size(w, max(1f, h - gap)), CornerRadius(min(3.dp.toPx(), h / 3))); base -= h }
            } }
            val every = max(1, days.size / 7)
            if ((days.lastIndex - i) % every == 0) label(tm, if (days.size <= 8) d.date.format(shortWeekdayEn) else d.date.dayOfMonth.toString(), x + w / 2, size.height - foot / 2, if (picked == d.date) c.ink else c.inkSoft, center = true)
        }
    }
}

/** Twenty-four values, midnight first, with the touched hour read out above. */
@Composable
fun HourBars(values: List<Double?>, color: Color, format: (Double) -> String, modifier: Modifier = Modifier, height: Dp = 120.dp) {
    val c = HL.colors; val tm = rememberTextMeasurer()
    var picked by remember(values) { mutableStateOf<Int?>(null) }
    val top = values.filterNotNull().maxOrNull()?.takeIf { it > 0 } ?: return
    val busiest = values.indexOfFirst { it == top }
    Column(modifier.fillMaxWidth()) {
        val h = picked ?: busiest
        Row(Modifier.heightIn(min = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("%02d:00 to %02d:00".format(h, (h + 1) % 24), style = HL.type.label, color = c.inkSoft); Spacer(Modifier.width(8.dp))
            Text(values.getOrNull(h)?.let(format) ?: "nothing known", style = HL.type.bodyStrong, color = c.ink)
        }
        Canvas(Modifier.fillMaxWidth().height(height).semantics { contentDescription = "By hour of the day, most from $busiest to ${busiest + 1}: ${format(top)}" }
            .pointerInput(values) { detectTapGestures { o -> picked = (o.x / size.width * 24).toInt().coerceIn(0, 23) } }) {
            val foot = 18.dp.toPx(); val slot = size.width / 24
            values.forEachIndexed { i, v -> val hgt = ((v ?: 0.0) / top * (size.height - foot)).toFloat()
                drawRoundRect(color.copy(alpha = if (i == h) 1f else 0.5f), Offset(slot * i + slot * 0.14f, size.height - foot - hgt), Size(slot * 0.72f, max(if (v == null) 0f else 2f, hgt)), CornerRadius(slot * 0.2f)) }
            listOf(0, 6, 12, 18).forEach { label(tm, "%02d".format(it), slot * it + slot / 2, size.height - foot / 2, c.inkSoft, center = true) }
        }
    }
}

/** Labelled bars, the longest full width. [onPick] makes them buttons; [picked] marks the chosen one. */
@Composable
fun CountBars(items: List<Triple<String, Int, String?>>, color: Color, picked: String? = null, onPick: ((String) -> Unit)? = null) {
    val c = HL.colors; val top = items.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: return
    items.forEach { (name, n, note) ->
        Column(Modifier.fillMaxWidth().then(if (onPick != null) Modifier.clickable(role = Role.Button, onClickLabel = "Show $name") { onPick(name) } else Modifier)
            .heightIn(min = if (onPick != null) 48.dp else 40.dp).padding(vertical = 5.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = if (picked == name) HL.type.rowTitle else HL.type.bodySmall, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(fmtInt(n), style = HL.type.rowTitle, color = c.ink)
                if (note != null) Text("  $note", style = HL.type.small, color = c.inkSoft)
            }
            Spacer(Modifier.height(4.dp))
            Box(Modifier.fillMaxWidth(n / top.toFloat()).height(7.dp).clip(RoundedCornerShape(50)).background(if (picked == null || picked == name) color else color.copy(alpha = 0.35f)))
        }
    }
}

/**
 * The day round a watch face, midnight at the top: [quarters] as rays, or [moments] (hours from midnight, seconds lit) as
 * one tick each. It stays black in every theme, since it stands for the watch.
 */
@Composable
fun DayDial(quarters: List<Float>, moments: List<Pair<Double, Int>>, number: String, word: String, color: Color, modifier: Modifier = Modifier, asleep: List<Pair<Double, Double>> = emptyList()) {
    val tm = rememberTextMeasurer(); val white = Color(0xFFF4F5F7); val soft = Color(0xFFA9B0BA)
    Box(modifier.widthIn(max = 380.dp).fillMaxWidth().aspectRatio(1f).semantics(mergeDescendants = true) { contentDescription = "$number $word" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val r = size.minDimension / 2; val mid = center
            fun at(h: Double, d: Float) = (h / 24 * 2 * PI - PI / 2).let { Offset(mid.x + d * cos(it).toFloat(), mid.y + d * sin(it).toFloat()) }
            drawCircle(Color(0xFF07080A), r); drawCircle(Color(0xFF2B3036), r - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
            asleep.forEach { (a, b) -> drawArc(Color(0xFF7C88E8), (a / 24 * 360 - 90).toFloat(), ((b - a) / 24 * 360).toFloat(), false, Offset(mid.x - r * 0.42f, mid.y - r * 0.42f), Size(r * 0.84f, r * 0.84f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round)) }
            val inner = r * 0.46f; val reach = r * 0.36f
            if (moments.isNotEmpty()) moments.forEach { (h, s) -> drawLine(color.copy(alpha = 0.8f), at(h, inner), at(h, inner + reach * (0.18f + 0.82f * (min(s, 30) / 30f))), 1.6.dp.toPx(), StrokeCap.Round) }
            else quarters.maxOrNull()?.takeIf { it > 0 }?.let { top -> quarters.forEachIndexed { i, v ->
                drawLine(lerp(Color(0xFF3A414A), color, 0.35f + 0.65f * v / top), at((i + 0.5) / 4, inner), at((i + 0.5) / 4, inner + 2 + reach * v / top), (2 * PI * inner / 96 * 0.62).toFloat(), StrokeCap.Round) } }
            listOf(0, 6, 12, 18).forEach { h -> val p = at(h.toDouble(), r * 0.91f); label(tm, "%02d".format(h), p.x, p.y, soft, center = true) }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(number, style = HL.type.score, color = white); Text(word, style = HL.type.caption, color = soft)
        }
    }
}

/** Weekdays by hours, the busier the fuller. Tap a square for its number. */
@Composable
fun WeekHeat(week: List<List<Float>>, color: Color, unit: String) {
    val c = HL.colors; val tm = rememberTextMeasurer(); val names = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    val top = week.flatten().maxOrNull()?.takeIf { it > 0 } ?: return
    var picked by remember(week) { mutableStateOf(week.indices.flatMap { d -> (0..23).map { d to it } }.maxBy { (d, h) -> week[d][h] }) }
    val (pd, ph) = picked
    Row(Modifier.heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${names[pd]}, %02d:00 to %02d:00".format(ph, (ph + 1) % 24), style = HL.type.label, color = c.inkSoft); Spacer(Modifier.width(8.dp))
        Text("${"%.0f".format(week[pd][ph])} $unit", style = HL.type.bodyStrong, color = c.ink)
    }
    Canvas(Modifier.fillMaxWidth().height(188.dp).semantics { contentDescription = "By weekday and hour, most on ${names[pd]} at $ph" }.pointerInput(week) { detectTapGestures { o ->
        val left = 34.dp.toPx(); val h = ((o.x - left) / (size.width - left) * 24).toInt(); val d = (o.y / (size.height - 20.dp.toPx()) * 7).toInt(); if (h in 0..23 && d in 0..6) picked = d to h } }) {
        val left = 34.dp.toPx(); val foot = 20.dp.toPx(); val w = (size.width - left) / 24; val h = (size.height - foot) / 7; val g = 1.dp.toPx()
        week.forEachIndexed { d, row -> label(tm, names[d], 0f, h * d + h / 2 - 7.dp.toPx(), c.inkSoft)
            row.forEachIndexed { i, v -> drawRoundRect(lerp(c.line, color, v / top), Offset(left + w * i + g, h * d + g), Size(w - 2 * g, h - 2 * g), CornerRadius(3.dp.toPx()))
                if (picked == d to i) drawRoundRect(c.ink, Offset(left + w * i + g, h * d + g), Size(w - 2 * g, h - 2 * g), CornerRadius(3.dp.toPx()), style = Stroke(1.6.dp.toPx())) } }
        listOf(0, 6, 12, 18).forEach { label(tm, "%02d".format(it), left + w * it + w / 2, size.height - foot / 2, c.inkSoft, center = true) }
    }
}

/** Touches where they landed on the watch's round screen. [until] shows only those up to then, the newest ringed (a replay). */
@Composable
fun TouchFace(touches: List<TouchUi>, color: Color, modifier: Modifier = Modifier, until: Double? = null) {
    Canvas(modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(1f).semantics { contentDescription = "${touches.size} touches on the watch's screen" }) {
        val r = size.minDimension / 2; val k = size.minDimension / SCREEN_PX
        drawCircle(Color(0xFF07080A), r); drawCircle(Color(0xFF2B3036), r - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
        val alpha = when { touches.size > 600 -> 0.16f; touches.size > 150 -> 0.32f; else -> 0.6f }
        touches.forEach { t ->
            if (until != null && t.t > until) return@forEach
            val p = Offset(t.x * k, t.y * k); val age = until?.let { it - t.t } ?: 1e9
            if (age < REPLAY_RING_S) { val f = (age / REPLAY_RING_S).toFloat(); drawCircle(color.copy(alpha = 1 - f), (9 + 26 * f).dp.toPx(), p, style = Stroke(2.dp.toPx())); drawCircle(Color.White, 6.dp.toPx(), p) }
            else drawCircle(color.copy(alpha = alpha), 8.dp.toPx(), p)
        }
    }
}
private const val SCREEN_PX = 454f
/** How much of the day a touch's ring lasts in a replay. */
private const val REPLAY_RING_S = 2400.0

/** Rows of moments across one day, each with its name and count. */
@Composable
fun MomentRows(rows: List<Triple<String, List<Double>, Color>>, dayStart: Double, spans: List<Pair<Double, Double>> = emptyList()) {
    val c = HL.colors; val tm = rememberTextMeasurer()
    rows.forEach { (name, times, color) ->
        Column(Modifier.fillMaxWidth().padding(vertical = 5.dp).semantics(mergeDescendants = true) {}) {
            Row { Text(name, style = HL.type.bodySmall, color = c.ink, modifier = Modifier.weight(1f)); Text(fmtInt(times.size), style = HL.type.rowTitle, color = c.ink) }
            Canvas(Modifier.fillMaxWidth().height(20.dp)) {
                drawRoundRect(c.line.copy(alpha = 0.5f), Offset(0f, size.height * 0.2f), Size(size.width, size.height * 0.6f), CornerRadius(4.dp.toPx()))
                spans.forEach { (a, b) -> drawRect(c.line, Offset(((a - dayStart) / 86_400 * size.width).toFloat(), size.height * 0.2f), Size(((b - a) / 86_400 * size.width).toFloat(), size.height * 0.6f)) }
                times.forEach { t -> val x = ((t - dayStart) / 86_400 * size.width).toFloat(); drawLine(color.copy(alpha = if (times.size > 200) 0.55f else 0.9f), Offset(x, 1f), Offset(x, size.height - 1f), 1.5.dp.toPx()) }
            }
        }
    }
    Canvas(Modifier.fillMaxWidth().height(16.dp)) { listOf(0, 6, 12, 18).forEach { label(tm, "%02d".format(it), size.width * it / 24 + if (it == 0) 8.dp.toPx() else 0f, size.height / 2, c.inkSoft, center = true) } }
}

/** A coloured dot, a name with a line under it, and a value: the rows of a breakdown. */
@Composable
fun ValueRow(name: String, detail: String?, value: String, note: String? = null, color: Color? = null, onClick: (() -> Unit)? = null) {
    val c = HL.colors
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).heightIn(min = 48.dp).padding(vertical = 7.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        if (color != null) { Box(Modifier.size(11.dp).clip(CircleShape).background(color)); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) { Text(name, style = HL.type.rowTitle, color = c.ink); if (detail != null) Text(detail, style = HL.type.small, color = c.inkSoft) }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) { Text(value, style = HL.type.bodyStrong, color = c.ink); if (note != null) Text(note, style = HL.type.caption, color = c.inkSoft) }
    }
}
