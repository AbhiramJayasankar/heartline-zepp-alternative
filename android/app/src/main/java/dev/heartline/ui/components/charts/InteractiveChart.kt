package dev.heartline.ui.components.charts

import dev.heartline.ui.components.MutedText
import dev.heartline.ui.components.epochClock
import android.content.pm.ActivityInfo
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import dev.heartline.app.SeriesPoint
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.raised
import java.time.Instant
import java.time.ZoneId
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** The title of the panel a chart sits in, for its full-screen view. */
val LocalChartTitle = compositionLocalOf<String?> { null }

/** One plotted series. [format] renders a value for the readout; [gap] breaks the line across missing data (x units).
 * A zero [width] shows the series in the readout only. */
data class ChartLine(
    val points: List<SeriesPoint>, val color: Color, val label: String, val unit: String = "",
    val width: Dp = 2.dp, val fill: Boolean = false, val dashed: Boolean = false, val step: Boolean = false,
    val gap: Double = 600.0, val format: (Double) -> String = { "%.0f".format(it) }, val axis: Boolean = true,
    /** The normal time between readings (the median when null). Joins longer than 1.5x this, but within [gap], are drawn
     *  dashed and faded as assumed: the line only bridges the readings either side. */
    val spacing: Double? = null,
)

/** The usual time between this line's readings. */
internal fun ChartLine.usualStep(): Double = spacing ?: points.zipWithNext { p, q -> q.t - p.t }.filter { it > 0 }.sorted().let { if (it.isEmpty()) gap else it[it.size / 2] }

/** Whether any join in [a]..[b] bridges missing readings. */
internal fun ChartLine.bridges(a: Double, b: Double): Boolean {
    if (width.value <= 0f || dashed || step) return false
    val s = usualStep() * 1.5
    return points.zipWithNext().any { (p, q) -> q.t >= a && p.t <= b && q.t - p.t > s && q.t - p.t <= gap }
}
/** Bars from [SeriesPoint.t] to t + [width] (x units), e.g. steps per hour. */
data class ChartBars(val points: List<SeriesPoint>, val width: Double, val color: Color, val label: String, val unit: String = "",
    val format: (Double) -> String = { "%.0f".format(it) })
/** A vertical whisker at [t] from [low] to [high], e.g. an hour's lowest and highest reading. */
data class ChartRange(val t: Double, val low: Double, val high: Double, val color: Color)
/** A horizontal value band (heart-rate zone, stress band). */
data class ChartBand(val low: Double, val high: Double, val color: Color)
/**
 * A thin track under the plot on the chart's own time axis, so it lines up with the plot and zooms and scrubs with it.
 * [bars] draws a column chart of values from t to t + [barWidth] (scaled to the lane's largest value); [spans] draws
 * coloured stretches, with each span's label written inside it when it fits if [named]. [label] sits in the right
 * gutter beside the lane; touching the chart adds the lane's value to the readout ([readout], or the span's label).
 */
data class ChartLane(
    val label: String, val height: Dp, val bars: List<SeriesPoint> = emptyList(), val barWidth: Double = 5.0,
    val barColor: Color = Color.Gray, val spans: List<ChartSpan> = emptyList(), val named: Boolean = false,
    val readout: ((Double) -> String?)? = null, val inReadout: Boolean = true,
)
private val LANE_GAP = 5.dp

/** A shaded stretch of x (sleep, workout, set), optionally labelled in the readout when touched. */
data class ChartSpan(val start: Double, val end: Double, val color: Color, val label: String? = null)


/** Where a chart's times and values fall on the screen: the span shown ([a] to [b]) and the values that fill its height. */
private class Plot(val a: Double, val b: Double, val left: Float, val right: Float, val top: Float, val bottom: Float, val axisY: Float,
                   lines: List<ChartLine>, bars: List<ChartBars>, yMin: Double?, yMax: Double?) {
    val lo: Double; val hi: Double
    init {
        var low = Double.MAX_VALUE; var high = -Double.MAX_VALUE
        fun see(v: Double) { if (v < low) low = v; if (v > high) high = v }
        for (l in lines) if (l.axis) for (p in l.points) if (p.t in a..b) see(p.v)
        for (s in bars) for (p in s.points) if (p.t + s.width >= a && p.t <= b) see(p.v)
        if (low > high) { low = 0.0; high = 1.0 }
        yMin?.let { low = it }; yMax?.let { high = it }
        if (bars.isNotEmpty() && yMin == null) low = min(low, 0.0)
        if (high - low < 1e-9) { low -= 1; high += 1 }
        val pad = (high - low) * 0.08
        lo = if (yMin == null && bars.isEmpty()) low - pad else low; hi = if (yMax == null) high + pad else high
    }
    fun x(t: Double) = left + ((t - a) / (b - a)).toFloat() * (right - left)
    fun y(v: Double) = bottom - ((v - lo) / (hi - lo)).toFloat() * (bottom - top)
}

/**
 * Touch-readable chart. Touch or drag sideways to read exact values at a moment (vertical drags still scroll the
 * page), pinch to zoom into part of the range, double-tap to zoom back out. The readout above the chart shows the
 * selected time, every series' value there, and the label of any span under the finger.
 */
@Composable
fun InteractiveChart(
    lines: List<ChartLine>, xStart: Double, xEnd: Double, modifier: Modifier = Modifier,
    height: Dp = 200.dp, yMin: Double? = null, yMax: Double? = null,
    bars: List<ChartBars> = emptyList(), bands: List<ChartBand> = emptyList(), spans: List<ChartSpan> = emptyList(),
    xLabel: (Double) -> String = { epochClock(it) }, readoutX: (Double) -> String = { epochClock(it, seconds = true) },
    minSpan: Double = 600.0, idleHint: String? = "Touch the chart for exact values. Pinch to zoom.",
    summary: (@Composable () -> Unit)? = null,
    /** Shown on the full-screen view (the surrounding panel's title by default); null keeps the chart inline only. */
    title: String? = LocalChartTitle.current ?: "Chart",
    fullscreen: Boolean = false,
    ranges: List<ChartRange> = emptyList(),
    lanes: List<ChartLane> = emptyList(),
    /** A right gutter only as wide as the lane names and the numbers need (the unit once, under the lowest number), so
     * the plot runs as wide as it can without anything drawn over it. */
    axisInside: Boolean = false,
) {
    val c = HL.colors
    val tm = rememberTextMeasurer()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val lanesH = lanes.fold(0.dp) { acc, l -> acc + l.height + LANE_GAP }
    if (expanded) FullscreenChart(title ?: "Chart", { expanded = false }) { h ->
        InteractiveChart(lines, xStart, xEnd, Modifier, (h - lanesH).coerceAtLeast(160.dp), yMin, yMax, bars, bands, spans, xLabel, readoutX, minSpan,
            "Touch or drag for exact values. Pinch to zoom, double-tap to zoom out.", null, title, fullscreen = true, ranges = ranges, lanes = lanes, axisInside = axisInside)
    }
    var view by remember(xStart, xEnd) { mutableStateOf(xStart to xEnd) }
    var selected by remember(xStart, xEnd) { mutableStateOf<Double?>(null) }
    var area by remember { mutableStateOf(IntSize(1, 1)) }
    val density = LocalDensity.current
    val rightPad = remember(axisInside, lanes.map { it.label }, density) {
        if (!axisInside) with(density) { 42.dp.toPx() }
        else (lanes.map { it.label } + "000").maxOf { tm.measure(it, axisStyle).size.width } + with(density) { 8.dp.toPx() }
    }
    val leftPad = with(LocalDensity.current) { (if (axisInside) 1.dp else 6.dp).toPx() }
    fun toX(px: Float): Double { val (a, b) = view; return a + ((px - leftPad) / (area.width - rightPad - leftPad)).coerceIn(0f, 1f) * (b - a) }

    val plot by remember(lines, bars, xStart, xEnd, yMin, yMax, lanesH, leftPad, rightPad, density) { derivedStateOf {
        with(density) { Plot(view.first, view.second, leftPad, area.width - rightPad, 4.dp.toPx(), area.height - lanesH.toPx() - 18.dp.toPx(), area.height - 18.dp.toPx(), lines, bars, yMin, yMax) }
    } }

    Column(modifier.fillMaxWidth()) {
        // The chart's name at rest. The reading at the touched moment takes its place, growing down over the plot when it
        // needs more lines, so the chart never moves and no room is kept empty for it.
        Row(Modifier.fillMaxWidth().height(if (fullscreen) 62.dp else 36.dp).zIndex(1f), verticalAlignment = Alignment.Top) {
        Box(Modifier.weight(1f).wrapContentHeight(Alignment.Top, unbounded = true)) {
            val sel = selected
            if (sel == null) {
                if (summary != null) summary()
                else if (fullscreen) { if (idleHint != null) MutedText(idleHint) }
                else if (title != null && title != "Chart") Text(title, style = HL.type.label, color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Column(Modifier.clip(RoundedCornerShape(10.dp)).background(c.surface.copy(alpha = 0.92f)).padding(end = 6.dp, bottom = 4.dp)) {
                    Text(readoutX(sel), style = HL.type.label, color = c.inkSoft)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        lines.forEach { l -> nearest(l.points, sel, l.gap)?.let { p -> ReadoutValue(l.color, l.label, l.format(p.v) + if (l.unit.isEmpty()) "" else " ${l.unit}") } }
                        bars.forEach { b -> b.points.firstOrNull { sel >= it.t && sel < it.t + b.width }?.let { p -> ReadoutValue(b.color, b.label, b.format(p.v) + if (b.unit.isEmpty()) "" else " ${b.unit}") } }
                        spans.firstOrNull { sel >= it.start && sel < it.end && it.label != null }?.let { s -> ReadoutValue(s.color.copy(alpha = 1f), s.label!!, "") }
                        lanes.filter { it.inReadout }.forEach { lane ->
                            val span = lane.spans.firstOrNull { sel >= it.start && sel < it.end && it.label != null }
                            (lane.readout?.invoke(sel) ?: span?.label)?.let { v -> ReadoutValue((span?.color ?: lane.barColor).copy(alpha = 1f), lane.label, v) }
                        }
                    }
                }
            }
        }
        // An outlined 34 dp square on the readout's first line, its right edge on the chart's right edge. The 48 dp touch
        // target around it is shifted by the 7 dp difference so the drawn square, not the target, lines up.
        if (title != null && !fullscreen) Box(Modifier.padding(start = 4.dp).offset(x = 7.dp, y = (-7).dp).requiredSize(48.dp)
            .clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Open full screen", role = Role.Button) { expanded = true }
            .semantics { contentDescription = "Open $title full screen" }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(c.raised), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(14.dp)) {
                val w = size.width; val k = w * 0.38f; val st = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round)
                listOf(Offset(0f, 0f) to Offset(1f, 1f), Offset(w, 0f) to Offset(-1f, 1f), Offset(0f, w) to Offset(1f, -1f), Offset(w, w) to Offset(-1f, -1f)).forEach { (o, d) ->
                    drawPath(Path().apply { moveTo(o.x + d.x * k, o.y); lineTo(o.x, o.y); lineTo(o.x, o.y + d.y * k) }, c.ink, style = st)
                }
            }
            }
        }
        }
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier.fillMaxWidth().height(height + lanesH).onSizeChanged { area = it }
                .pointerInput(xStart, xEnd) {
                    detectTapGestures(
                        onDoubleTap = { view = xStart to xEnd; selected = null },
                        onTap = { selected = toX(it.x) },
                    )
                }
                .pointerInput(xStart, xEnd) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var pinching = false; var scrubbing = false; var travelX = 0f; var travelY = 0f
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size >= 2) {
                                pinching = true
                                val zoom = event.calculateZoom(); val centre = toX(event.calculateCentroid().x)
                                val (a, b) = view
                                val span = ((b - a) / zoom).coerceIn(minSpan, xEnd - xStart)
                                val frac = (centre - a) / (b - a)
                                var na = centre - frac * span; var nb = na + span
                                if (na < xStart) { na = xStart; nb = xStart + span }
                                if (nb > xEnd) { nb = xEnd; na = xEnd - span }
                                view = na to nb
                                event.changes.forEach { it.consume() }
                            } else if (!pinching) {
                                val ch = pressed.first(); val d = ch.positionChange()
                                travelX += abs(d.x); travelY += abs(d.y)
                                // Claim the gesture only once it is clearly sideways, so the page still scrolls.
                                if (!scrubbing && travelX > 12f && travelX > travelY * 1.3f) scrubbing = true
                                if (scrubbing) {
                                    val zoomed = view.second - view.first < xEnd - xStart - 1
                                    if (zoomed && pressed.size == 1 && selected == null) {
                                        // Zoomed with no readout: one-finger drag pans.
                                        val dx = -d.x / (area.width - rightPad) * (view.second - view.first)
                                        val span = view.second - view.first
                                        val na = (view.first + dx).coerceIn(xStart, xEnd - span); view = na to na + span
                                    } else selected = toX(ch.position.x)
                                    ch.consume()
                                }
                            }
                        }
                    }
                },
        ) {
        // In a layer of its own: a finger moving along the chart redraws only the crosshair over it.
        Canvas(Modifier.fillMaxSize().graphicsLayer {}) {
            // The plot, then the lanes on the same time axis, then the time labels under everything.
            val p = plot
            val a = p.a; val b = p.b; val lo = p.lo; val hi = p.hi; val right = p.right; val top = p.top; val bottom = p.bottom; val axisY = p.axisY
            fun x(t: Double) = p.x(t)
            fun y(v: Double) = p.y(v)

            bands.forEach { band ->
                val y1 = y(band.high.coerceAtMost(hi)); val y2 = y(band.low.coerceAtLeast(lo))
                if (y2 > top && y1 < bottom) drawRect(band.color, Offset(leftPad, y1.coerceAtLeast(top)), Size(right - leftPad, y2.coerceAtMost(bottom) - y1.coerceAtLeast(top)))
            }
            spans.forEach { s ->
                val x1 = x(s.start).coerceAtLeast(leftPad); val x2 = x(s.end).coerceAtMost(right)
                if (x2 > x1) drawRect(s.color, Offset(x1, top), Size(max(x2 - x1, 1.5f), bottom - top))
            }
            // Grid only where the axes are labelled: a line at each y value, and (below) at each x label.
            val yTicks = niceTicks(lo, hi, 5).filter { it in lo..hi }
            val unit = lines.firstOrNull { it.axis && it.unit.isNotEmpty() }?.unit ?: bars.firstOrNull { it.unit.isNotEmpty() }?.unit
            yTicks.forEachIndexed { i, v ->
                drawLine(c.line, Offset(leftPad, y(v)), Offset(right, y(v)), 1f)
                val text = formatTick(v) + if (i == yTicks.lastIndex && unit != null && unit.length <= 4) " $unit" else ""
                if (axisInside) {
                    label(tm, formatTick(v), right + 4.dp.toPx(), y(v).coerceAtLeast(7.dp.toPx()), c.inkSoft)
                    if (i == 0 && unit != null && unit.length <= 4 && y(v) + 20.dp.toPx() < bottom) label(tm, unit, right + 4.dp.toPx(), y(v) + 12.dp.toPx(), c.inkSoft)
                } else label(tm, text, right + 4.dp.toPx(), y(v).coerceAtLeast(7.dp.toPx()), c.inkSoft)
            }
            bars.forEach { s ->
                s.points.forEach { p ->
                    if (p.t + s.width < a || p.t > b) return@forEach
                    val x1 = x(p.t); val x2 = x(p.t + s.width)
                    val w = max((x2 - x1) * 0.8f, 1.5f)
                    val yv = y(p.v); val y0 = y(max(lo, 0.0))
                    drawRect(s.color.copy(alpha = 0.75f), Offset(x1 + (x2 - x1 - w) / 2, min(yv, y0)), Size(w, abs(y0 - yv)))
                }
            }
            ranges.forEach { r ->
                if (r.t < a || r.t > b) return@forEach
                val rx = x(r.t); val cap = 4.dp.toPx(); val sw = 1.4.dp.toPx()
                drawLine(r.color, Offset(rx, y(r.high)), Offset(rx, y(r.low)), sw)
                drawLine(r.color, Offset(rx - cap, y(r.high)), Offset(rx + cap, y(r.high)), sw)
                drawLine(r.color, Offset(rx - cap, y(r.low)), Offset(rx + cap, y(r.low)), sw)
            }
            lines.forEach { l ->
                if (l.width.value <= 0f) return@forEach // readout-only series
                val pts = l.points.filter { it.t >= a - l.gap && it.t <= b + l.gap }
                if (pts.isEmpty()) return@forEach
                val colPx = 3.dp.toPx()
                if (!l.step && !l.dashed && pts.size > (right - leftPad) / colPx) {
                    // More points than room: per column, the range as a faint bar and the average as a thin line.
                    val cols = TreeMap<Int, DoubleArray>()
                    pts.forEach { p ->
                        val k = ((x(p.t) - leftPad) / colPx).toInt()
                        val acc = cols.getOrPut(k) { doubleArrayOf(p.v, p.v, 0.0, 0.0, p.t, p.t) }
                        acc[0] = min(acc[0], p.v); acc[1] = max(acc[1], p.v); acc[2] += p.v; acc[3] += 1.0; acc[4] = p.t
                    }
                    val avgPath = Path(); val bridgePath = Path(); var lastT: Double? = null; var lastX = 0f; var lastY = 0f
                    val colSpan = (b - a) / ((right - leftPad) / colPx)
                    val assumed = max(l.usualStep() * 1.5, colSpan * 1.5)
                    cols.forEach { (k, acc) ->
                        val cx = leftPad + (k + 0.5f) * colPx
                        if (cx < leftPad || cx > right) return@forEach
                        drawLine(l.color.copy(alpha = 0.16f), Offset(cx, y(acc[1])), Offset(cx, y(acc[0])), colPx * 0.7f, cap = StrokeCap.Round)
                        val ay = y(acc[2] / acc[3])
                        val jump = lastT?.let { acc[5] - it }
                        when {
                            jump == null || jump > l.gap + colSpan -> avgPath.moveTo(cx, ay)
                            jump > assumed -> { bridgePath.moveTo(lastX, lastY); bridgePath.lineTo(cx, ay); avgPath.moveTo(cx, ay) }
                            else -> avgPath.lineTo(cx, ay)
                        }
                        lastT = acc[4]; lastX = cx; lastY = ay
                    }
                    drawPath(bridgePath, l.color.copy(alpha = 0.45f), style = Stroke(1.4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))))
                    if (l.fill) drawPath(Path().apply { addPath(avgPath) }, l.color.copy(alpha = 0f))
                    drawPath(avgPath, l.color, style = Stroke(1.6.dp.toPx(), join = StrokeJoin.Round))
                    return@forEach
                }
                // [path] is the whole line (for the fill); [solid] and [bridge] split it into measured and assumed joins.
                val path = Path(); val solid = Path(); val bridge = Path(); var started = false; var prev: SeriesPoint? = null
                val assumed = if (l.step || l.dashed) Double.MAX_VALUE else l.usualStep() * 1.5
                pts.forEach { p ->
                    val px = x(p.t); val py = y(p.v)
                    if (!started || (prev != null && p.t - prev!!.t > l.gap)) { path.moveTo(px, py); solid.moveTo(px, py); started = true }
                    else if (p.t - prev!!.t > assumed) {
                        path.lineTo(px, py); bridge.moveTo(x(prev!!.t), y(prev!!.v)); bridge.lineTo(px, py); solid.moveTo(px, py)
                    } else {
                        if (l.step) { path.lineTo(px, y(prev!!.v)); solid.lineTo(px, y(prev!!.v)) }
                        path.lineTo(px, py); solid.lineTo(px, py)
                    }
                    prev = p
                }
                if (l.fill && pts.size > 1) {
                    val area = Path().apply { addPath(path); lineTo(x(pts.last().t), bottom); lineTo(x(pts.first().t), bottom); close() }
                    drawPath(area, l.color.copy(alpha = 0.12f))
                }
                drawPath(solid, l.color, style = Stroke(min(l.width.toPx(), 2.dp.toPx()), join = StrokeJoin.Round,
                    pathEffect = if (l.dashed) PathEffect.dashPathEffect(floatArrayOf(10f, 7f)) else null))
                drawPath(bridge, l.color.copy(alpha = 0.45f), style = Stroke(1.4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))))
                // Measured readings get a dot when they are few enough to see, so it is clear where the data is.
                if (pts.size <= 40 && !l.dashed) pts.forEach { p -> drawCircle(l.color, 2.5.dp.toPx(), Offset(x(p.t), y(p.v))) }
                if (pts.size == 1) drawCircle(l.color, l.width.toPx() * 1.5f, Offset(x(pts[0].t), y(pts[0].v)))
            }
            // Lanes: each a track the plot's width, under it, on the same x.
            var laneTop = bottom + LANE_GAP.toPx()
            lanes.forEach { lane ->
                val lh = lane.height.toPx()
                drawRect(c.line.copy(alpha = 0.45f), Offset(leftPad, laneTop), Size(right - leftPad, lh))
                if (lane.bars.isNotEmpty()) {
                    val vis = lane.bars.filter { it.t + lane.barWidth >= a && it.t <= b }
                    // Scaled to the 95th percentile, so one jolt doesn't flatten the rest; taller values are clipped.
                    val maxV = vis.map { it.v }.sorted().let { v -> if (v.isEmpty()) 1.0 else v[((v.size - 1) * 0.95).toInt()] }.coerceAtLeast(1e-9)
                    vis.forEach { p ->
                        val x1 = x(p.t).coerceAtLeast(leftPad); val x2 = x(p.t + lane.barWidth).coerceAtMost(right)
                        val hh = (p.v / maxV).toFloat().coerceIn(0f, 1f) * lh
                        if (x2 > x1) drawRect(lane.barColor, Offset(x1, laneTop + lh - hh), Size(max(x2 - x1, 1f), hh))
                    }
                }
                lane.spans.forEach { s ->
                    val x1 = x(s.start).coerceAtLeast(leftPad); val x2 = x(s.end).coerceAtMost(right)
                    if (x2 <= x1) return@forEach
                    drawRect(s.color, Offset(x1, laneTop), Size(max(x2 - x1, 1.5f), lh))
                    if (lane.named && s.label != null) {
                        drawRect(s.color.copy(alpha = 1f), Offset(x1, laneTop), Size(1.5.dp.toPx(), lh))
                        // The whole name if it fits, else its first word, else that word cut short; the readout always has the whole one.
                        val word = s.label.substringBefore(' ')
                        (listOf(s.label, word) + (word.length - 1 downTo 3).map { word.take(it) + "…" }).distinct().firstOrNull { t ->
                            tm.measure(t, axisStyle).size.let { it.width < x2 - x1 - 6.dp.toPx() && it.height <= lh + 2.dp.toPx() }
                        }?.let { t -> label(tm, t, (x1 + 1.5.dp.toPx() + x2) / 2, laneTop + lh / 2, c.ink, center = true) }
                    }
                }
                val lr = tm.measure(lane.label, axisStyle)
                if (lr.size.width <= rightPad - 4.dp.toPx()) label(tm, lane.label, right + 4.dp.toPx(), laneTop + lh / 2, c.inkSoft)
                laneTop += lh + LANE_GAP.toPx()
            }
            // X labels at a round step for the visible span. Times of day round to the clock; a relative axis (seconds
            // into a recording, small numbers) rounds from zero.
            val span = b - a
            val maxTicks = ((right - leftPad) / 64.dp.toPx()).toInt().coerceIn(3, 14)
            val step = listOf(60.0, 300.0, 600.0, 900.0, 1800.0, 3600.0, 7200.0, 10800.0, 21600.0, 43200.0, 86400.0, 7 * 86400.0)
                .firstOrNull { span / it <= maxTicks } ?: (30 * 86400.0)
            val zoneOffset = if (xStart < 1e8) 0 else ZoneId.systemDefault().rules.getOffset(Instant.ofEpochSecond(a.toLong())).totalSeconds
            var t = ceil((a + zoneOffset) / step) * step - zoneOffset
            while (t <= b) {
                val px = x(t); val text = xLabel(t)
                val w = tm.measure(text, axisStyle).size.width
                // Keep edge labels inside the chart instead of half off it.
                val lx = (px - w / 2f).coerceIn(0f, right - w.toFloat())
                drawLine(c.line.copy(alpha = 0.7f), Offset(px, top), Offset(px, bottom), 1f)
                if (lanes.isNotEmpty()) drawLine(c.ink.copy(alpha = 0.18f), Offset(px, bottom), Offset(px, axisY), 1f)
                drawLine(c.line, Offset(px, axisY), Offset(px, axisY + 3.dp.toPx()), 1f)
                label(tm, text, lx, axisY + 9.dp.toPx(), c.inkSoft)
                t += step
            }
        }
        // The touched bar, then the crosshair (through the lanes too) and the value dots.
        Canvas(Modifier.fillMaxSize()) {
            val s = selected ?: return@Canvas
            val p = plot
            if (s !in p.a..p.b) return@Canvas
            bars.forEach { r -> r.points.firstOrNull { s >= it.t && s < it.t + r.width }?.let { q ->
                val x1 = p.x(q.t); val x2 = p.x(q.t + r.width); val w = max((x2 - x1) * 0.8f, 1.5f); val yv = p.y(q.v); val y0 = p.y(max(p.lo, 0.0))
                drawRect(r.color, Offset(x1 + (x2 - x1 - w) / 2, min(yv, y0)), Size(w, abs(y0 - yv)))
            } }
            drawLine(c.ink.copy(alpha = 0.55f), Offset(p.x(s), p.top), Offset(p.x(s), p.axisY), 1.2.dp.toPx())
            lines.filter { it.width.value > 0f }.forEach { l -> nearest(l.points, s, l.gap)?.let { q ->
                drawCircle(c.paper, 5.dp.toPx(), Offset(p.x(q.t), p.y(q.v))); drawCircle(l.color, 3.5.dp.toPx(), Offset(p.x(q.t), p.y(q.v)))
            } }
        }
        }
        if (view.second - view.first < xEnd - xStart - 1) {
            Spacer(Modifier.height(4.dp))
            MutedText("Zoomed to ${xLabel(view.first)}–${xLabel(view.second)}. Double-tap to zoom out.")
        }
        // Be open about filled-in stretches.
        if (lines.any { it.bridges(view.first, view.second) }) {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(width = 22.dp, height = 8.dp)) {
                    drawLine(c.inkSoft, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
                }
                Spacer(Modifier.width(6.dp))
                MutedText("Dashed: no readings there. The line only joins the readings either side.")
            }
        }
    }
}

@Composable
private fun ReadoutValue(color: Color, label: String, value: String) {
    // Every item is as tall as one with a value and sits on the same baseline, so items with and without a value line
    // up in a row; the swatch is centred on its label.
    Row {
        Row(Modifier.alignByBaseline(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(RoundedCornerShape(2.dp))) { Canvas(Modifier.size(9.dp)) { drawRect(color) } }
            Spacer(Modifier.width(5.dp))
            Text(label + if (value.isEmpty()) "" else " ", style = HL.type.small, color = HL.colors.inkSoft)
        }
        Text(value.ifEmpty { " " }, style = HL.type.bodyStrong, color = HL.colors.ink, modifier = Modifier.alignByBaseline())
    }
}

/** The data point closest to [t], or null when the nearest one is further than [gap] away. Points must be sorted. */
fun nearest(points: List<SeriesPoint>, t: Double, gap: Double): SeriesPoint? {
    if (points.isEmpty()) return null
    var lo = 0; var hi = points.lastIndex
    while (lo < hi) { val m = (lo + hi) / 2; if (points[m].t < t) lo = m + 1 else hi = m }
    val cands = listOfNotNull(points.getOrNull(lo), points.getOrNull(lo - 1))
    return cands.minByOrNull { abs(it.t - t) }?.takeIf { abs(it.t - t) <= gap }
}

private fun niceTicks(lo: Double, hi: Double, count: Int): List<Double> {
    val step = roundStep(hi - lo, count)
    var v = ceil(lo / step) * step
    val out = ArrayList<Double>()
    while (v <= hi + 1e-9) { out += v; v += step }
    return out
}

private fun formatTick(v0: Double): String = (v0 + 0.0).let { v -> if (abs(v) >= 100 || v == floor(v)) "%.0f".format(v) else "%.1f".format(v) }.let { if (it == "-0") "0" else it }


/** A chart on its own, full screen and turned to landscape, with a close button. [content] gets the height to fill. */
@Composable
fun FullscreenChart(title: String, onClose: () -> Unit, content: @Composable (Dp) -> Unit) {
    val activity = LocalActivity.current
    DisposableEffect(Unit) {
        val before = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { activity?.requestedOrientation = before ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    FullscreenDialog(onClose) {
        val c = HL.colors
        BoxWithConstraints(Modifier.fillMaxSize().background(c.paper).padding(WindowInsets.safeDrawing.asPaddingValues()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            val fill = maxHeight
            Column {
                FullscreenTitle(title, "Close", onClose)
                content((fill - 140.dp).coerceAtLeast(160.dp))
            }
        }
    }
}

@Composable
internal fun FullscreenDialog(onClose: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false), content = content)
}

@Composable
internal fun FullscreenTitle(title: String, description: String, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val c = HL.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = HL.type.section, color = c.ink, modifier = Modifier.weight(1f))
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Close", role = Role.Button, onClick = onClose)
            .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(16.dp)) {
                val st = 2.dp.toPx()
                drawLine(c.ink, Offset(0f, 0f), Offset(size.width, size.height), st, cap = StrokeCap.Round)
                drawLine(c.ink, Offset(size.width, 0f), Offset(0f, size.height), st, cap = StrokeCap.Round)
            }
        }
    }
}
