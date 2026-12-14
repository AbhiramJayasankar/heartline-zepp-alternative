package dev.heartline.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.heartline.ui.theme.Palette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * Today's "Lines" sky, drawn as fine lines in the manner of Activity's contour map: a light wash of the sun's colour, one
 * soft glow, and 1 dp lines round the sun that fade out before the readiness number and drift slowly.
 * (Sleep, Heart and Watch draw light scenes instead, in GlowScenes.kt.)
 */

/** Lines traced once per size: the ordinary ones and, optionally, one heavier line. */
internal class LineSet(val lines: Path, val main: Path, val margin: Float)

/**
 * Traces the [levels] of the field [f] over the rectangle from ([x0], [y0]), [w] by [h], on a grid of [nx] by [ny]
 * cells (marching squares). The level [mainLevel] goes into the heavier path.
 */
internal fun traceContours(x0: Float, y0: Float, w: Float, h: Float, nx: Int, ny: Int, levels: List<Float>, mainLevel: Float?,
                           margin: Float, f: (Float, Float) -> Float): LineSet {
    val cw = w / nx; val ch = h / ny
    val grid = Array(nx + 1) { i -> FloatArray(ny + 1) { j -> f(x0 + i * cw, y0 + j * ch) } }
    val lines = Path(); val main = Path()
    for (level in levels) {
        val p = if (mainLevel != null && kotlin.math.abs(level - mainLevel) < 0.001f) main else lines
        for (i in 0 until nx) for (j in 0 until ny) {
            val a = grid[i][j]; val b = grid[i + 1][j]; val cc = grid[i + 1][j + 1]; val d = grid[i][j + 1]
            val px = x0 + i * cw; val py = y0 + j * ch
            // Where the level crosses each edge of the cell: top, right, bottom, left.
            val hits = ArrayList<Offset>(4)
            fun cross(v0: Float, v1: Float, p0: Offset, p1: Offset) {
                if ((v0 < level) != (v1 < level)) { val k = (level - v0) / (v1 - v0); hits += p0 + (p1 - p0) * k }
            }
            val tl = Offset(px, py); val tr = Offset(px + cw, py); val br = Offset(px + cw, py + ch); val bl = Offset(px, py + ch)
            cross(a, b, tl, tr); cross(b, cc, tr, br); cross(cc, d, br, bl); cross(d, a, bl, tl)
            var k = 0
            while (k + 1 < hits.size) { p.moveTo(hits[k].x, hits[k].y); p.lineTo(hits[k + 1].x, hits[k + 1].y); k += 2 }
        }
    }
    return LineSet(lines, main, margin)
}

/** A grid about [cellDp] dp square over the scene's top [reach] px (and its margin), for the line scenes. */
private fun Density.lineGrid(w: Float, reach: Float, margin: Float, cellDp: Float, levels: List<Float>, f: (Float, Float) -> Float): LineSet {
    val cell = cellDp.dp.toPx()
    val gw = w + 2 * margin; val gh = reach + 2 * margin
    return traceContours(-margin, -margin, gw, gh, (gw / cell).toInt().coerceIn(8, 160), (gh / cell).toInt().coerceIn(8, 220), levels, null, margin, f)
}

/**
 * How far down Today's lines reach before they have faded out, [top] being the status bar's height: gone before the
 * readiness number (about 170 dp below the status bar).
 */
internal fun Density.lineReach(scene: Scene, h: Float, top: Float): Float = when (scene) {
    Scene.DAY -> min(h, top + 160.dp.toPx())
    else -> h * 0.92f
}

/** The lines of a scene [w] wide and [h] high (only Today draws in lines now); [focus] is unused. */
internal fun Density.lineScene(scene: Scene, w: Float, h: Float, top: Float, focus: Rect?): LineSet? {
    val d = 1.dp.toPx()
    val margin = 24.dp.toPx()
    val reach = lineReach(scene, h, top)
    return when (scene) {
        // The sun's warmth: rings round the sun at the upper right that open out into broad curves across the sky.
        Scene.DAY -> {
            val sx = w * 0.80f; val sy = top + 62 * d
            lineGrid(w, reach, margin, 6f, List(9) { 0.15f + it * 0.23f }) { x, y ->
                val u = x / (412 * d); val v = y / (340 * d)
                val r = hypot(x - sx, y - sy) / d
                2.2f * exp(-(r / 150f).pow(1.4f)) + 0.35f * sin(u * 4.1f + v * 2.3f + 0.4f) + 0.25f * cos(u * 2.2f - v * 3.4f)
            }
        }
        else -> null
    }
}

/** How much a scene's colour shows against the page: more on dark themes, where it glows. */
private fun Palette.lineStrength(k: Float = 1f) = (if (isDark) 0.30f else 0.17f) * k

private fun DrawScope.wash(c: Palette, colour: Color, k: Float) {
    val top = lerp(c.paper, colour, c.lineStrength(k))
    drawRect(Brush.verticalGradient(0f to top, 0.5f to top.copy(alpha = top.alpha * 0.55f), 1f to Color.Transparent))
}

private fun DrawScope.glow(colour: Color, at: Offset, r: Float, alpha: Float) {
    if (r > 0) drawCircle(Brush.radialGradient(listOf(colour.copy(alpha = alpha), Color.Transparent), at, r), r, at)
}

/** The lines in [colour], fading out by [reach], drifting slowly as Activity's do. */
private fun DrawScope.lines(c: Palette, contours: LineSet, colour: Color, reach: Float, t: Float, drift: Boolean = true, k: Float = 1f) {
    val fade = Brush.verticalGradient(listOf(colour.copy(alpha = (if (c.isDark) 0.42f else 0.34f) * k), Color.Transparent), 0f, reach)
    val dx = if (drift) sin(t * 2f * PI.toFloat() / 46f) * contours.margin * 0.6f else 0f
    val dy = if (drift) cos(t * 2f * PI.toFloat() / 63f) * contours.margin * 0.25f else 0f
    translate(dx, dy) { drawPath(contours.lines, fade, style = Stroke(1.dp.toPx())) }
}

/** How far into the night [hour] is: 0 by day (7 to 17), 1 by night (21 to 5), easing between. */
private fun nightness(hour: Float): Float = when {
    hour < 5f -> 1f
    hour < 7f -> 1f - (hour - 5f) / 2f
    hour < 17f -> 0f
    hour < 21f -> (hour - 17f) / 4f
    else -> 1f
}

internal fun DrawScope.drawTodayLines(c: Palette, t: Float, hour: Float, top: Float, contours: LineSet) {
    val night = nightness(hour)
    val tone = lerp(c.warn, if (c.isDark) c.stageRem else c.stageDeep, night)
    wash(c, lerp(c.warn, c.stageDeep, night), 0.75f)
    val sun = Offset(size.width * 0.80f, top + 62.dp.toPx())
    glow(tone, sun, min(size.width * 0.5f, 180.dp.toPx()), if (c.isDark) 0.20f else 0.16f)
    lines(c, contours, tone, lineReach(Scene.DAY, size.height, top), t)
}
