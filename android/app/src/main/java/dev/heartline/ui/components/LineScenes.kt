package dev.heartline.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * The tabs' scenes drawn as fine lines, in the manner of Activity's contour map: a light wash of the tab's colour, one
 * soft glow, and 1 dp lines that fade out downward. Each tab has its own subject: lines curling into rings round the
 * sun on Today, slow waves of sleep under the moon, a heartbeat running through the lines on Heart, and a few calm
 * grey waves behind the watch on Watch. They're still pictures, drawn once for each size.
 * Every set of lines fades out before the page's big number, so nothing behind it crosses a number or a control.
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
 * How far down each line scene reaches before it has faded out, [top] being the status bar's height: gone before the
 * readiness number on Today (about 170 dp below the status bar) and before the reading on Heart (about 240 dp).
 */
internal fun Density.lineReach(scene: Scene, h: Float, top: Float): Float = when (scene) {
    Scene.DAY -> min(h, top + 160.dp.toPx())
    Scene.PULSE -> min(h, top + 232.dp.toPx())
    else -> h * 0.92f
}

/** The lines of each scene, for a scene [w] wide and [h] high; [focus] is the watch's place on the Watch page. */
internal fun Density.lineScene(scene: Scene, w: Float, h: Float, top: Float, focus: Rect?): LineSet? {
    val d = 1.dp.toPx()
    val margin = 24.dp.toPx()
    val reach = lineReach(scene, h, top)
    return when (scene) {
        // The sun's pull: level lines across the sky that curl into rings round the sun at the upper right.
        Scene.DAY -> {
            val sx = w * 0.80f / d
            val levels = generateSequence(-40f) { it + 15f }.takeWhile { it < reach / d + 200f }.toList()
            lineGrid(w, reach, margin, 4f, levels) { x, y ->
                val X = x / d; val Y = (y - top) / d
                val r = hypot(X - sx, Y - 62f)
                Y + 150f * exp(-(r / 70f) * (r / 70f)) + 8f * sin(X / 95f + 0.5f * sin(Y / 80f))
            }
        }
        // Slow waves, as calm as breathing in deep sleep.
        Scene.NIGHT -> {
            val levels = generateSequence(-40f) { it + 24f }.takeWhile { it < reach / d + 60f }.toList()
            lineGrid(w, reach, margin, 6f, levels) { x, y ->
                val X = x / d; val Y = y / d
                Y + 16f * sin(X / 70f + 0.8f * sin(Y / 90f)) + 7f * sin(X / 31f - Y / 53f + 1f)
            }
        }
        // A heartbeat running through the lines: each carries one beat, a little further along than the line above.
        Scene.PULSE -> {
            val wd = w / d
            val levels = generateSequence(-40f) { it + 16f }.takeWhile { it < reach / d + 60f }.toList()
            lineGrid(w, reach, margin, 4f, levels) { x, y ->
                val X = x / d; val Y = (y - top) / d
                val u = X - (0.72f * wd + (Y - 60f) * 0.5f)
                val beat = exp(-(u / 14f) * (u / 14f)) - 0.38f * exp(-((u - 29f) / 12.6f).pow(2)) - 0.18f * exp(-((u + 28f) / 9.8f).pow(2))
                Y - 26f * exp(-maxOf(Y, 0f) / 300f) * beat + 4f * sin(X / 90f)
            }
        }
        // A few calm waves passing behind the watch, only as far down as the watch reaches.
        Scene.WATCH -> {
            val box = focus ?: Rect(0f, 0f, w, h * 0.5f)
            val deep = min(h, box.bottom + 40.dp.toPx())
            val levels = generateSequence(-40f) { it + 26f }.takeWhile { it < deep / d + 60f }.toList()
            lineGrid(w, deep, margin, 6f, levels) { x, y ->
                val X = x / d; val Y = y / d
                Y + 12f * sin(X / 110f + Y / 240f)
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
    // The glow sits in the middle of the rings, a little below where the lines are pulled from.
    val sun = Offset(size.width * 0.80f, top + 86.dp.toPx())
    glow(tone, sun, min(size.width * 0.4f, 120.dp.toPx()), if (c.isDark) 0.26f else 0.2f)
    glow(tone, sun, 14.dp.toPx(), if (c.isDark) 0.55f else 0.4f)
    lines(c, contours, tone, lineReach(Scene.DAY, size.height, top), t, drift = false)
}

internal fun DrawScope.drawSleepLines(c: Palette, t: Float, top: Float, contours: LineSet, stars: List<Offset>) {
    wash(c, c.stageDeep, 1.1f)
    lines(c, contours, if (c.isDark) c.stageRem else c.stageDeep, lineReach(Scene.NIGHT, size.height, top), t)
    // A few stars between the waves, and the crescent moon at the upper right in its halo.
    val star = if (c.isDark) Color.White else c.stageDeep
    stars.forEachIndexed { i, s ->
        val a = (0.55f + 0.35f * sin(t * (0.5f + i % 5 * 0.21f) + i)) * (1f - s.y / size.height).coerceIn(0f, 1f)
        drawCircle(star.copy(alpha = a * if (c.isDark) 0.8f else 0.45f), (if (i % 7 == 0) 1.4f else 0.9f).dp.toPx(), s)
    }
    val r = 14.dp.toPx()
    val at = Offset(size.width - 56.dp.toPx(), top + 52.dp.toPx())
    glow(c.stageRem, at, r * 6, if (c.isDark) 0.22f else 0.14f)
    val crescent = Path().apply {
        op(Path().apply { addOval(Rect(at, r)) }, Path().apply { addOval(Rect(at + Offset(r * 0.48f, -r * 0.22f), r * 0.9f)) }, PathOperation.Difference)
    }
    drawPath(crescent, (if (c.isDark) Color(0xFFF4F1FF) else c.stageDeep).copy(alpha = if (c.isDark) 0.9f else 0.5f))
}

/** A fixed scatter of stars in the top of the Sleep scene. */
internal fun Density.sleepStars(w: Float, h: Float, top: Float): List<Offset> {
    val rnd = java.util.Random(2027)
    val band = min(h, top + 150.dp.toPx())
    return List(26) { Offset(rnd.nextFloat() * w, rnd.nextFloat().pow(1.3f) * band) }
}

internal fun DrawScope.drawHeartLines(c: Palette, t: Float, bpm: Int, top: Float, contours: LineSet) {
    wash(c, c.pulse, 0.8f)
    glow(c.pulse, Offset(size.width * 0.80f, top + 70.dp.toPx()), min(size.width * 0.45f, 160.dp.toPx()), if (c.isDark) 0.22f else 0.16f)
    lines(c, contours, c.pulse, lineReach(Scene.PULSE, size.height, top), t, drift = false)
}

internal fun DrawScope.drawWatchLines(c: Palette, t: Float, contours: LineSet, focus: Rect?) {
    // In grey, not the page's colour: the watch face lets a little of its own colour onto the page, and that's the
    // only colour here.
    val tone = c.ink
    wash(c, c.inkSoft, 0.35f)
    val box = focus ?: Rect(0f, 0f, size.width, size.height * 0.5f)
    val centre = box.center
    val r = max(box.width, box.height) * 0.85f
    val a = if (c.isDark) 0.22f else 0.20f
    val fade = Brush.radialGradient(0f to tone.copy(alpha = a), 0.55f to tone.copy(alpha = a * 0.6f), 1f to Color.Transparent, center = centre, radius = r)
    // The lines go into a layer of their own, and the watch's outline is cut out of it, so none show through the
    // picture: its strap is see-through where it fades out at both ends, and the case's edge is soft.
    drawContext.canvas.saveLayer(Rect(Offset.Zero, size), Paint())
    drawPath(contours.lines, fade, style = Stroke(1.dp.toPx()))
    if (focus != null) {
        // The case circle (Hub.kt's BODY_* figures), a little wider, and a column for the strap and lugs that softens
        // away past the picture's top and bottom edges.
        val caseR = 0.41161f * box.width
        val at = Offset(box.left + 0.50048f * box.width, box.top + 0.50045f * box.height)
        drawCircle(Color.Black, caseR * 1.04f, at, blendMode = BlendMode.DstOut)
        val sw = box.width * 0.56f
        val soft = 28.dp.toPx()
        val col = Rect(at.x - sw / 2, box.top - soft, at.x + sw / 2, box.bottom + soft)
        val ends = Brush.verticalGradient(
            0f to Color.Transparent, soft / col.height to Color.Black, 1f - soft / col.height to Color.Black, 1f to Color.Transparent,
            startY = col.top, endY = col.bottom,
        )
        drawRoundRect(ends, col.topLeft, col.size, CornerRadius(sw * 0.18f), blendMode = BlendMode.DstOut)
    }
    drawContext.canvas.restore()
}
