package dev.heartline.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.heartline.ui.components.rememberMotionAllowed
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.Palette
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Whether Today shows readiness on the dial, when set (pictures); null uses the choice in Preferences. */
val LocalReadinessDial = compositionLocalOf<Boolean?> { null }

/** The dial's colour at a score: red when low, through amber, to green when ready. */
internal fun Palette.readinessColour(score: Float): Color {
    val s = score.coerceIn(0f, 100f)
    val stops = listOf(0f to pulse, 38f to lerp(pulse, warn, 0.55f), 55f to warn, 70f to lerp(warn, ok, 0.6f), 85f to ok, 100f to lerp(ok, Color.White, if (isDark) 0.18f else 0.05f))
    val i = stops.indexOfLast { it.first <= s }.coerceIn(0, stops.size - 2)
    val (a, ca) = stops[i]; val (b, cb) = stops[i + 1]
    return lerp(ca, cb, ((s - a) / (b - a)).coerceIn(0f, 1f))
}

// The arc runs 240° clockwise from lower left (150°) to lower right (30°), so 1 point is 2.4°.
private const val START = 150f
private const val SWEEP = 240f
private fun angleOf(score: Float) = START + SWEEP * score / 100f
private fun rad(deg: Float) = Math.toRadians(deg.toDouble()).toFloat()
private fun Offset.at(r: Float, deg: Float) = Offset(x + r * cos(rad(deg)), y + r * sin(rad(deg)))

/** The bands behind readinessWord, so the lit band and the word under the number always agree. */
private val BANDS = listOf(0f to 50f, 50f to 65f, 65f to 80f, 80f to 100f)

/**
 * Readiness as an instrument: an outer ring of the four bands (the one you're in lit), fine ticks every two points,
 * the score as a graded arc in a recessed groove with a glow and a bright knob at its end, and the number on a frosted
 * disc in the middle. The arc sweeps up and the number counts up when the page opens, unless motion is off.
 */
@Composable
internal fun ReadinessDial(ready: Int?, label: String, modifier: Modifier) {
    val c = HL.colors
    val motion = rememberMotionAllowed()
    val target = (ready ?: 0).coerceIn(0, 100).toFloat()
    val shown = remember { Animatable(if (motion) 0f else target) }
    LaunchedEffect(target, motion) {
        if (motion) shown.animateTo(target, tween(1500, easing = FastOutSlowInEasing)) else shown.snapTo(target)
    }
    val score = shown.value
    val tone = if (ready == null) c.inkSoft else c.readinessColour(target)
    val measurer = rememberTextMeasurer()
    val endLabel = HL.type.micro.copy(color = c.inkSoft, fontSize = 11.sp)

    Box(modifier.size(width = 300.dp, height = 268.dp), contentAlignment = Alignment.TopCenter) {
        Canvas(Modifier.fillMaxSize()) {
            val centre = Offset(size.width / 2f, size.width / 2f)
            val outer = size.width / 2f - 3.dp.toPx()
            val groove = outer - 34.dp.toPx()
            val gw = 15.dp.toPx()

            // Frosted disc behind the number, so it reads over any sky.
            val disc = groove - gw / 2 - 10.dp.toPx()
            drawCircle(Brush.radialGradient(listOf(c.paper.copy(alpha = if (c.isDark) 0.62f else 0.72f), c.paper.copy(alpha = if (c.isDark) 0.38f else 0.5f)), centre, disc), disc, centre)
            drawCircle(Color.White.copy(alpha = if (c.isDark) 0.08f else 0.45f), disc, centre, style = Stroke(1.dp.toPx()))
            // A soft wash of the score's colour inside the disc.
            if (ready != null) drawCircle(Brush.radialGradient(listOf(tone.copy(alpha = 0.16f), Color.Transparent), centre + Offset(0f, disc * 0.25f), disc), disc, centre)

            // Band ring: four segments with small gaps; the current band lit and glowing.
            val bandR = outer - 2.dp.toPx()
            BANDS.forEach { (from, to) ->
                val inBand = ready != null && target >= from && (target < to || (to == 100f && target == 100f))
                val col = c.readinessColour((from + to) / 2f)
                val a0 = angleOf(from) + 1.4f; val sw = angleOf(to) - angleOf(from) - 2.8f
                if (inBand) drawArc(col.copy(alpha = 0.25f), a0, sw, false, centre - Offset(bandR, bandR), Size(2 * bandR, 2 * bandR), style = Stroke(10.dp.toPx(), cap = StrokeCap.Round))
                drawArc(col.copy(alpha = if (inBand) 1f else if (c.isDark) 0.3f else 0.35f), a0, sw, false, centre - Offset(bandR, bandR), Size(2 * bandR, 2 * bandR),
                    style = Stroke((if (inBand) 4.5.dp else 3.dp).toPx(), cap = StrokeCap.Round))
            }

            // Ticks every two points, longer every ten; lit up to the score in the colour of their place.
            val tickOut = outer - 11.dp.toPx()
            for (i in 0..50) {
                val s = i * 2f
                val major = i % 5 == 0
                val lit = ready != null && s <= score + 0.01f
                val col = if (lit) c.readinessColour(s).copy(alpha = 0.95f) else c.ink.copy(alpha = if (c.isDark) 0.2f else 0.15f)
                drawLine(col, centre.at(tickOut - (if (major) 10.dp else 5.dp).toPx(), angleOf(s)), centre.at(tickOut, angleOf(s)),
                    strokeWidth = (if (major) 2.dp else 1.2.dp).toPx(), cap = StrokeCap.Round)
            }

            // The groove: a dim track with a shade on its inner edge and a highlight on its outer edge.
            val tl = centre - Offset(groove, groove); val sz = Size(2 * groove, 2 * groove)
            drawArc(c.ink.copy(alpha = if (c.isDark) 0.16f else 0.08f), START, SWEEP, false, tl, sz, style = Stroke(gw, cap = StrokeCap.Round))
            arcAt(centre, groove - gw * 0.36f, Color.Black.copy(alpha = if (c.isDark) 0.3f else 0.07f), START, SWEEP, 1.5.dp.toPx())
            arcAt(centre, groove + gw * 0.42f, Color.White.copy(alpha = if (c.isDark) 0.06f else 0.55f), START, SWEEP, 1.dp.toPx())

            if (ready != null && score > 0.2f) {
                val sweep = SWEEP * score / 100f
                val grade = gradeBrush(c, centre)
                // Glow: wider, fainter passes under the arc.
                drawArc(grade, START, sweep, false, tl, sz, alpha = 0.1f, style = Stroke(gw * 2.6f, cap = StrokeCap.Round))
                drawArc(grade, START, sweep, false, tl, sz, alpha = 0.18f, style = Stroke(gw * 1.7f, cap = StrokeCap.Round))
                drawArc(grade, START, sweep, false, tl, sz, style = Stroke(gw * 0.82f, cap = StrokeCap.Round))
                // A thin shine along the top of the arc.
                arcAt(centre, groove + gw * 0.16f, Color.White.copy(alpha = if (c.isDark) 0.28f else 0.42f), START + 2f, (sweep - 4f).coerceAtLeast(0f), 1.6.dp.toPx())

                // The knob at the end of the arc.
                val end = centre.at(groove, angleOf(score))
                val col = c.readinessColour(score)
                drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.55f), col.copy(alpha = 0.12f), Color.Transparent), end, 24.dp.toPx()), 24.dp.toPx(), end)
                drawCircle(Color.Black.copy(alpha = 0.18f), 11.dp.toPx(), end + Offset(0f, 1.5.dp.toPx()))
                drawCircle(Brush.radialGradient(listOf(Color.White, lerp(Color.White, col, 0.12f)), end - Offset(3.dp.toPx(), 3.dp.toPx()), 14.dp.toPx()), 11.dp.toPx(), end)
                drawCircle(col, 11.dp.toPx(), end, style = Stroke(3.dp.toPx()))
                drawCircle(col, 3.dp.toPx(), end)
            }

            // 0 and 100 at the ends of the arc.
            val zero = measurer.measure("0", endLabel); val hundred = measurer.measure("100", endLabel)
            val p0 = centre.at(groove, START); val p1 = centre.at(groove, START + SWEEP)
            drawText(zero, topLeft = Offset(p0.x - zero.size.width / 2f, p0.y + gw * 0.9f))
            drawText(hundred, topLeft = Offset(p1.x - hundred.size.width / 2f, p1.y + gw * 0.9f))
        }
        Column(Modifier.padding(top = 66.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (ready == null) "–" else score.roundToInt().toString(), style = HL.type.hero.copy(fontSize = 108.sp, lineHeight = 96.sp), color = c.ink)
            Text(if (ready == null) "Readiness" else readinessWord(ready), style = HL.type.bodyStrong.copy(fontSize = 15.sp), color = if (ready == null) c.inkSoft else lerp(tone, c.ink, if (c.isDark) 0f else 0.25f),
                modifier = Modifier.clip(RoundedCornerShape(50)).background(tone.copy(alpha = if (c.isDark) 0.2f else 0.16f)).padding(horizontal = 12.dp, vertical = 3.dp))
            Text("$label of 100 ›", style = HL.type.caption, color = c.inkSoft, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

private fun DrawScope.arcAt(centre: Offset, r: Float, colour: Color, start: Float, sweep: Float, width: Float) =
    drawArc(colour, start, sweep, false, centre - Offset(r, r), Size(2 * r, 2 * r), style = Stroke(width, cap = StrokeCap.Round))

/**
 * A sweep gradient laid so each angle on the arc carries the colour of its score. A sweep gradient's 0 is 3 o'clock and
 * runs clockwise, so the arc (150° round to 390°) wraps past 0; the stops follow it round, and the gap at the bottom,
 * which is never drawn, takes up the jump from green back to red.
 */
private fun gradeBrush(c: Palette, centre: Offset): Brush {
    fun stopFor(score: Float): Pair<Float, Color> = ((angleOf(score) % 360f) / 360f) to c.readinessColour(score)
    val atZero = (360f - START) / SWEEP * 100f // the score that sits at 3 o'clock
    val after = listOf(87.5f, 90f, 95f, 100f).filter { it >= atZero }.map { stopFor(it) }
    val stops = buildList {
        add(0f to c.readinessColour(atZero))
        addAll(after.filter { it.first > 0f })
        addAll(listOf(0f, 10f, 20f, 30f, 40f, 50f, 60f, 70f, 80f).map { stopFor(it) })
        add(stopFor(85f))
        add(1f to c.readinessColour(atZero))
    }.sortedBy { it.first }
    return Brush.sweepGradient(*stops.toTypedArray(), center = centre)
}

/**
 * A driver's meter to match the dial: a recessed groove, the fill graded into [colour] with a soft glow, and a small
 * bright dot where it ends.
 */
@Composable
internal fun DriverMeter(fraction: Float, colour: Color, modifier: Modifier = Modifier) {
    val c = HL.colors
    val target = fraction.coerceIn(0f, 1f)
    val f by animateFloatAsState(target, tween(900, easing = FastOutSlowInEasing), label = "driver")
    Canvas(modifier.fillMaxWidth().height(12.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo(target, 0f..1f) }) {
        val h = 7.dp.toPx(); val y = (size.height - h) / 2
        val r = CornerRadius(h / 2, h / 2)
        drawRoundRect(c.ink.copy(alpha = if (c.isDark) 0.18f else 0.09f), Offset(0f, y), Size(size.width, h), r)
        drawRoundRect(Color.Black.copy(alpha = if (c.isDark) 0.25f else 0.06f), Offset(0f, y), Size(size.width, h * 0.45f), r)
        if (f > 0.005f) {
            val w = (size.width * f).coerceAtLeast(h)
            val fill = Brush.horizontalGradient(listOf(colour.copy(alpha = 0.45f), colour), startX = 0f, endX = w)
            drawRoundRect(colour.copy(alpha = 0.22f), Offset(0f, y - 2.dp.toPx()), Size(w, h + 4.dp.toPx()), CornerRadius(h, h))
            drawRoundRect(fill, Offset(0f, y), Size(w, h), r)
            drawRoundRect(Color.White.copy(alpha = if (c.isDark) 0.22f else 0.35f), Offset(h / 2, y + 1.dp.toPx()), Size((w - h).coerceAtLeast(0f), 1.2.dp.toPx()), CornerRadius(1f, 1f))
            val end = Offset(w - h / 2, size.height / 2)
            drawCircle(colour.copy(alpha = 0.35f), 6.dp.toPx(), end)
            drawCircle(Color.White, 3.6.dp.toPx(), end)
            drawCircle(colour, 3.6.dp.toPx(), end, style = Stroke(1.6.dp.toPx()))
        }
    }
}
