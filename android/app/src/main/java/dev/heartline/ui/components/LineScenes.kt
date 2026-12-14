package dev.heartline.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.heartline.ui.theme.Palette
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * The tabs' scenes drawn as fine lines, in the manner of Activity's contour map: a light wash of the tab's colour, one
 * soft glow, and 1 dp lines that fade out downward and drift slowly. Each tab has its own subject: the sun's warmth on
 * Today, slow waves of sleep under the moon, a heart drawn in rings on Heart, and rings round the watch on Watch.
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
        // The sun's warmth: rings round the sun at the upper right that open out into broad curves across the sky.
        Scene.DAY -> {
            val sx = w * 0.80f; val sy = top + 62 * d
            lineGrid(w, reach, margin, 6f, List(9) { 0.15f + it * 0.23f }) { x, y ->
                val u = x / (412 * d); val v = y / (340 * d)
                val r = hypot(x - sx, y - sy) / d
                2.2f * exp(-(r / 150f).pow(1.4f)) + 0.35f * sin(u * 4.1f + v * 2.3f + 0.4f) + 0.25f * cos(u * 2.2f - v * 3.4f)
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
        // A heart at the upper right, drawn again and again a little larger each time, rounding out as it grows.
        Scene.PULSE -> {
            val cx = w * 0.82f; val cy = top + 66 * d
            val levels = generateSequence(0f) { it + 27f }.takeWhile { it < 900f }.toList()
            lineGrid(w, reach, margin, 5f, levels) { x, y ->
                val u0 = (x - cx) / d; val v0 = -(y - cy) / d
                val rot = -0.25f
                val u = cos(rot) * u0 - sin(rot) * v0; val v = sin(rot) * u0 + cos(rot) * v0
                hypot(u, v) - 2.4f * heartRadius(atan2(v, u)) + 3f * sin(x / d / 60f + y / d / 80f)
            }
        }
        // Rings round the watch, faintly scalloped like a guilloché dial, from just outside the case outward.
        Scene.WATCH -> {
            val box = focus ?: Rect(0f, 0f, w, h)
            val c = box.center
            val start = min(box.width, box.height) / d * 0.46f
            val levels = generateSequence(start) { it + 24f }.takeWhile { it < start + 420f }.toList()
            // A square round the watch reaching past every corner, so the turning rings never show an edge.
            val big = maxOf(hypot(c.x, c.y), hypot(w - c.x, c.y), hypot(c.x, h - c.y), hypot(w - c.x, h - c.y)) + margin
            val n = (2 * big / (6 * d)).toInt().coerceIn(16, 200)
            traceContours(c.x - big, c.y - big, 2 * big, 2 * big, n, n, levels, null, 0f) { x, y ->
                val r = hypot(x - c.x, y - c.y) / d
                r + 3f * sin(12f * atan2(y - c.y, x - c.x)) * ((r - start) / 60f).coerceIn(0f, 1f)
            }
        }
        else -> null
    }
}

/** The heart's outline (the classic parametric heart), as its distance from a point just above its middle at each angle, softened a little. */
private val heartTable: FloatArray by lazy {
    val n = 360
    val raw = FloatArray(n) { -1f }
    // Walk the curve finely and keep the farthest point in each degree.
    val steps = 4000
    for (s in 0 until steps) {
        val t = s * 2.0 * PI / steps
        val hx = 16 * sin(t).pow(3)
        val hy = 13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t) - 1.5
        val a = ((atan2(hy, hx) + PI) / (2 * PI) * n).toInt().coerceIn(0, n - 1)
        raw[a] = maxOf(raw[a], hypot(hx, hy).toFloat())
    }
    // Fill any empty degree from its neighbours, then soften toward the mean so the cleft doesn't pinch.
    for (i in 0 until n) if (raw[i] < 0) {
        var k = 1
        while (raw[(i + k) % n] < 0 && raw[(i - k + n) % n] < 0) k++
        raw[i] = maxOf(raw[(i + k) % n], raw[(i - k + n) % n])
    }
    val mean = raw.average().toFloat()
    FloatArray(n) { 0.75f * raw[it] + 0.25f * mean }
}

private fun heartRadius(angle: Float): Float {
    val n = heartTable.size
    val f = ((angle + PI.toFloat()) / (2 * PI.toFloat()) * n)
    val i = f.toInt().mod(n); val k = f - f.toInt()
    return heartTable[i] * (1 - k) + heartTable[(i + 1) % n] * k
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
    val at = Offset(size.width * 0.82f, top + 66.dp.toPx())
    // The heart breathes with the beat: a quick swell on each beat that settles over the rest of it.
    val phase = (t * bpm / 60f) % 1f
    val swell = exp(-phase * 7f)
    glow(c.pulse, at, min(size.width * 0.45f, 160.dp.toPx()) * (1f + 0.05f * swell), if (c.isDark) 0.24f else 0.18f)
    scale(1f + 0.012f * swell, at) { lines(c, contours, c.pulse, lineReach(Scene.PULSE, size.height, top), t, drift = false) }
}

internal fun DrawScope.drawWatchLines(c: Palette, t: Float, contours: LineSet, focus: Rect?) {
    wash(c, c.oxygen, 0.6f)
    val centre = focus?.center ?: Offset(size.width / 2, size.height / 2)
    glow(c.oxygen, centre, min(size.width * 0.6f, size.height * 0.6f), if (c.isDark) 0.16f else 0.12f)
    // The rings turn very slowly, a full turn in about ten minutes.
    rotate(t * 0.6f, centre) { lines(c, contours, c.oxygen, size.height * 0.98f, t, drift = false, k = 0.8f) }
}
