package dev.heartline.ui.components.scenes

import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import dev.heartline.ui.theme.Palette
import java.util.Random
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * Today's calm sea and Heart's ridgelines (2026-12-18). The sea shows how rested you are: glassy under a clear sky
 * when readiness is high, choppy under haze when it's low. The ridgelines are the picked day's heart rate, one line
 * per hour. Like the line scenes, each fades out before the page's big number.
 */

/** Which scene Heart opens on. */
enum class HeartScene { LINES, RIDGES }

/** The sky's colours at [hour], top and horizon: deep blue at night, peach at dawn and dusk, pale blue by day. */
private fun Palette.sky(hour: Float): Pair<Color, Color> {
    val night = nightness(hour)
    val dawnDusk = (1f - abs(((hour - 6.6f) / 1.6f)).coerceIn(0f, 1f)) + (1f - abs(((hour - 17.8f) / 1.8f)).coerceIn(0f, 1f))
    val dayTop = lerp(oxygen, paper, if (isDark) 0.55f else 0.25f)
    val dayLow = lerp(oxygen, Color.White, if (isDark) 0.1f else 0.45f)
    val nightTop = lerp(stageDeep, paper, if (isDark) 0.35f else 0.1f)
    val nightLow = lerp(stageRem, stageDeep, 0.5f)
    var top = lerp(dayTop, nightTop, night)
    var low = lerp(dayLow, nightLow, night)
    val warm = lerp(warn, pulse, 0.35f)
    top = lerp(top, lerp(stageRem, warn, 0.4f), dawnDusk.coerceIn(0f, 1f) * 0.45f)
    low = lerp(low, warm, dawnDusk.coerceIn(0f, 1f) * 0.8f)
    return top to low
}

/** The sky as a band that fades into the page: [strength] of the colour at the top, the horizon colour lower down. */
private fun CacheDrawScope.skyBand(c: Palette, hour: Float, bottom: Float, strength: Float): DrawScope.() -> Unit {
    val (top, low) = c.sky(hour)
    val k = (if (c.isDark) 0.55f else 0.42f) * strength
    val sky = Brush.verticalGradient(
        0f to lerp(c.paper, top, k), 0.72f to lerp(c.paper, low, k * 0.9f), 1f to c.paper.copy(alpha = 0f),
        startY = 0f, endY = bottom,
    )
    return { drawRect(sky, size = Size(size.width, bottom)) }
}

/**
 * Today's calm sea: a low sun on the horizon (to the east in the morning, the west after noon), its light laid on the
 * water in a column, and swell lines opening out toward you. Readiness sets the sea: at 85 and above it is glassy and
 * the column of light is long and unbroken; toward 40 the swell rises into crests, the light breaks up and spreads,
 * and a haze dulls the sky.
 */
internal fun CacheDrawScope.drawCalmSea(c: Palette, hour: Float, top: Float, readiness: Int?): DrawScope.() -> Unit {
    val parts = mutableListOf<DrawScope.() -> Unit>()
    val d = 1.dp.toPx()
    val horizon = top + 76 * d
    val reach = top + 172 * d
    val night = nightness(hour)
    // 1 when rested (readiness 85 and above), 0 at 40 and below; unknown reads as middling.
    val calm = readiness?.let { ((it - 40) / 45f).coerceIn(0f, 1f) } ?: 0.6f
    val chop = 1f - calm
    val morning = hour in 3f..12f
    val sunX = size.width * (if (morning) 0.26f else 0.74f)
    // The sky at the hour of a low sun: deep blue overhead, through violet, to warm light along the horizon. At
    // night, the night sky.
    if (night > 0.5f) parts += skyBand(c, hour, horizon + 26 * d, 1f) else {
        val s = if (c.isDark) 1f else 0.7f
        val sky = Brush.verticalGradient(
            0f to lerp(c.paper, c.stageDeep, 0.22f * s), 0.45f to lerp(c.paper, lerp(c.stageRem, c.pulse, 0.3f), 0.2f * s),
            0.85f to lerp(c.paper, lerp(c.warn, c.pulse, if (morning) 0.1f else 0.3f), 0.42f * s), 1f to lerp(c.paper, c.warn, 0.5f * s),
            startY = 0f, endY = horizon)
        parts += { drawRect(sky, size = Size(size.width, horizon)) }
    }
    // Haze over the sky when the sea is rough.
    val haze = Brush.verticalGradient(0f to Color.Transparent, 1f to lerp(c.inkSoft, c.paper, 0.4f).copy(alpha = 0.3f * ((chop - 0.5f) * 2f).coerceIn(0f, 1f)),
        startY = top, endY = horizon)
    parts += { drawRect(haze, topLeft = Offset(0f, top), size = Size(size.width, horizon - top)) }
    val warm = lerp(c.warn, c.pulse, 0.22f)
    val sunColour = lerp(warm, if (c.isDark) Color(0xFFE8E4FF) else c.stageDeep, night)
    val bright = lerp(sunColour, Color.White, 0.35f)
    val k = if (c.isDark) 1f else 0.8f
    // The water, a shade of the sky reflected, darkening toward you.
    val water = lerp(c.oxygen, c.stageDeep, 0.35f + 0.45f * night)
    val sea = Brush.verticalGradient(0f to lerp(c.paper, lerp(water, sunColour, 0.25f), 0.32f * k), 1f to c.paper.copy(alpha = 0f),
        startY = horizon, endY = reach)
    parts += { drawRect(sea, topLeft = Offset(0f, horizon), size = Size(size.width, reach - horizon)) }
    // The sun half down behind the horizon, with its glow on the sky and a long glow on the water below it.
    val sun = Brush.radialGradient(listOf(bright, sunColour), Offset(sunX, horizon + 4 * d), 17 * d)
    parts += {
        glow(sunColour, Offset(sunX, horizon), 140 * d, (if (c.isDark) 0.34f else 0.26f) * (1f - 0.35f * chop))
        clipRect(bottom = horizon) {
            glow(bright, Offset(sunX, horizon), 34 * d, 0.45f * k * (1f - 0.4f * chop))
            drawCircle(sun, 17 * d, Offset(sunX, horizon + 4 * d),
                alpha = 0.95f - 0.25f * chop)
        }
        clipRect(top = horizon) {
            scale(0.22f + 0.3f * chop, 1f, Offset(sunX, horizon)) { glow(sunColour, Offset(sunX, horizon), 110 * d, 0.42f * k * (0.5f + 0.5f * calm)) }
        }
    }
    val ink = if (c.isDark) Color.White else c.ink
    val horizonBrush = Brush.horizontalGradient(0f to Color.Transparent, 0.15f to ink.copy(alpha = 0.4f), 0.85f to ink.copy(alpha = 0.4f), 1f to Color.Transparent)
    parts += { drawLine(horizonBrush, Offset(0f, horizon), Offset(size.width, horizon), 1f * d) }
    // A swell line: a long wave, a second at twice the rate that sharpens the crests as the sea roughens, and a short
    // ripple across both.
    fun swell(x: Float, row: Int, amp: Float, wl: Float): Float {
        val p = x / wl + row * 1.7f
        return amp * (sin(p) - 0.5f * chop * abs(sin(p * 0.5f + 0.4f)) + 0.3f * sin(x / (wl * 0.37f) - row))
    }
    var y = horizon; var gap = 3.6f * d; var row = 0
    while (y < reach) {
        y += gap; gap *= 1.2f; row++
        val depth = (y - horizon) / (reach - horizon)
        val fade = (1f - depth).coerceIn(0f, 1f)
        val amp = (0.5f + 3.6f * depth) * d * (0.2f + 1.8f * chop)
        val wl = (70 + 170 * depth) * d / (1f + 0.8f * chop)
        val path = Path()
        for (i in 0..96) {
            val x = size.width * i / 96f
            val yy = y + swell(x, row, amp, wl)
            if (i == 0) path.moveTo(x, yy) else path.lineTo(x, yy)
        }
        val wave = Brush.horizontalGradient(0f to water.copy(alpha = 0f), 0.12f to water.copy(alpha = fade * 0.5f * k),
            0.88f to water.copy(alpha = fade * 0.5f * k), 1f to water.copy(alpha = 0f))
        parts += { drawPath(path, wave, style = Stroke(1 * d)) }
        // The column of light: long unbroken strokes on a glassy sea, short scattered ones on a rough one, brightest
        // straight under the sun.
        val half = (10 + 56 * depth) * d * (0.75f + 0.9f * chop)
        val rnd = Random(row * 31L)
        var x = sunX - half
        while (x < sunX + half) {
            val len = (3 + rnd.nextFloat() * (6 + 12 * depth)) * d * (0.7f + 1.4f * calm)
            val centre = 1f - abs(x + len / 2 - sunX) / half
            if (rnd.nextFloat() > 0.12f + 0.4f * chop && centre > 0f) {
                val a = fade * centre.pow(0.7f) * (if (c.isDark) 0.9f else 0.75f)
                val yy = y + swell(x, row, amp, wl)
                val from = Offset(x, yy); val to = Offset(x + len, y + swell(x + len, row, amp, wl))
                parts += { drawLine(bright.copy(alpha = a), from, to, 1.5f * d) }
            }
            x += len + (1.5f + rnd.nextFloat() * (2 + 7 * chop)) * d
        }
    }
    return { parts.forEach { it() } }
}

/**
 * Heart's ridgelines: a mountain range drawn as level slices, far ridges at the top bunched small and faint, near ones
 * lower, larger and brighter, each slice a cut through the same landscape so neighbouring lines follow each other and
 * nearer lines hide the ones behind. The heart rate sets the land: rolling hills when it's low, steeper and more
 * jagged ridges as it rises. Three versions, so a reading or two doesn't reshape the range.
 */
internal class RidgeRange(val rows: List<Pair<Path, Path>>, val depths: FloatArray)

/** How rugged the range is for a heart rate: 0 below 70 bpm, 1 from 70 to 90, 2 above 90. */
internal fun ridgeLevel(bpm: Int?): Int = when { bpm == null || bpm < 70 -> 0; bpm < 90 -> 1; else -> 2 }

private fun hash(i: Int, j: Int): Float {
    var h = i * 374761393 + j * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0xffff) / 65535f
}

/** Smooth value noise, 0 to 1. */
private fun noise(x: Float, y: Float): Float {
    val i = floor(x).toInt(); val j = floor(y).toInt()
    val fx = x - i; val fy = y - j
    val u = fx * fx * (3 - 2 * fx); val v = fy * fy * (3 - 2 * fy)
    val a = hash(i, j) + (hash(i + 1, j) - hash(i, j)) * u
    val b = hash(i, j + 1) + (hash(i + 1, j + 1) - hash(i, j + 1)) * u
    return a + (b - a) * v
}

/** The land's height at (x, z): soft hills blended toward sharp-crested ridges as [rugged] goes from 0 to 1. */
private fun land(x: Float, z: Float, rugged: Float): Float {
    var hills = 0f; var ridges = 0f; var amp = 1f; var f = 1f; var total = 0f
    repeat(4) {
        hills += amp * noise(x * f, z * f)
        val n = 1f - abs(noise(x * f + 17.3f, z * f + 5.1f) * 2f - 1f)
        ridges += amp * n * n
        total += amp; amp *= 0.5f; f *= 2.03f
    }
    return (hills / total) * (1f - rugged) + (ridges / total) * rugged
}

internal fun CacheDrawScope.ridgeRange(top: Float, level: Int): RidgeRange {
    val d = 1.dp.toPx()
    val rugged = floatArrayOf(0.15f, 0.55f, 0.95f)[level]
    val height = floatArrayOf(44f, 62f, 82f)[level] * d
    // From the top of the page down past the day switch, as Activity's lines run, stopping above the big number.
    // Up behind the status bar to the very top of the page.
    val first = 14 * d
    val last = top + 222 * d
    val n = 15
    val cols = 110
    val rows = ArrayList<Pair<Path, Path>>(n)
    val depths = FloatArray(n)
    for (r in 0 until n) {
        val p = r / (n - 1f)
        // Perspective: rows bunch toward the back, and far land is smaller and wider in view.
        val base = first + (last - first) * p.pow(1.15f)
        val scale = 0.3f + 0.7f * p
        val z = (1f - p) * 5.5f
        val line = Path(); val shape = Path()
        for (i in 0..cols) {
            val sx = size.width * i / cols
            val wx = (sx / size.width - 0.5f) / scale * 1.9f + 3.7f
            // Land rises toward the sides and the back right, leaving a low pass toward the middle.
            val lift = land(wx, z, rugged) * (0.7f + 0.3f * abs(sx / size.width - 0.45f) * 2f)
            val y = base - height * scale * lift
            if (i == 0) { line.moveTo(sx, y); shape.moveTo(sx, y) } else { line.lineTo(sx, y); shape.lineTo(sx, y) }
        }
        shape.lineTo(size.width, base + 80 * d); shape.lineTo(0f, base + 80 * d); shape.close()
        rows += line to shape
        depths[r] = p
    }
    return RidgeRange(rows, depths)
}

internal fun CacheDrawScope.drawRidges(c: Palette, top: Float, range: RidgeRange): DrawScope.() -> Unit {
    val parts = mutableListOf<DrawScope.() -> Unit>()
    val d = 1.dp.toPx()
    parts += { wash(c, c.pulse, 0.7f) }
    val k = if (c.isDark) 1f else 0.85f
    // Light behind the far ridges.
    parts += {
        glow(c.pulse, Offset(size.width * 0.7f, top + 40 * d), 170 * d, (if (c.isDark) 0.22f else 0.16f))
        drawContext.canvas.saveLayer(Rect(Offset.Zero, size), Paint())
    }
    for (r in range.rows.indices) {
        val (line, shape) = range.rows[r]
        val p = range.depths[r]
        // The nearer line hides what's behind it.
        parts += { drawPath(shape, Color.Black, blendMode = BlendMode.Clear) }
        // Far ridges fade into haze, toward the page's own ink.
        val colour = lerp(c.pulse, c.inkSoft, 0.55f * (1f - p))
        val alpha = (0.18f + 0.72f * p.pow(1.2f)) * k
        val ink = Brush.horizontalGradient(0f to colour.copy(alpha = 0f), 0.1f to colour.copy(alpha = alpha),
            0.9f to colour.copy(alpha = alpha), 1f to colour.copy(alpha = 0f))
        parts += { drawPath(line, ink, style = Stroke((0.6f + 0.9f * p) * d)) }
    }
    parts += { drawContext.canvas.restore() }
    return { parts.forEach { it() } }
}

/** The fabric [picture] behind the watch on its page: its light pool, 40% down it, sits on the watch at [focus], and it fades into the page. */
internal fun CacheDrawScope.drawFabric(c: Palette, picture: ImageBitmap, focus: Rect): DrawScope.() -> Unit {
    val parts = mutableListOf<DrawScope.() -> Unit>()
    // The fabric render places a case 45% of its width at (50%, 40%). Kept at case scale, it can start below the top
    // of a tall header; there it fades out of the page. (Stretching its top row up to fill the gap drew that row's
    // slightly different pixels as faint blue streaks beside the title.)
    val width = max(size.width, focus.width / 0.45f)
    val zoom = width / picture.width
    val left = focus.center.x - width / 2f
    val top = focus.center.y - picture.height * zoom * 0.4f
    val end = min(size.height, top + picture.height * zoom)
    val start = max(0f, top)
    val area = Size(size.width, end - start)
    val shader = ShaderBrush(ImageShader(picture))
    parts += { translate(left, top) {
        scale(zoom, zoom, Offset.Zero) {
            drawRect(shader, topLeft = Offset(-left, start - top) / zoom,
                size = area / zoom, alpha = if (c.isDark) 1f else 0.32f)
        }
    } }
    val bottomFade = Brush.verticalGradient(listOf(c.paper.copy(alpha = 0f), c.paper),
        startY = focus.center.y, endY = end)
    parts += { drawRect(bottomFade, topLeft = Offset(0f, start), size = Size(size.width, end - start + 1f)) }
    if (top > 0f) {
        val fade = picture.height * zoom * 0.26f
        val topFade = Brush.verticalGradient(0f to c.paper, 0.35f to c.paper.copy(alpha = 0.72f), 0.7f to c.paper.copy(alpha = 0.2f), 1f to c.paper.copy(alpha = 0f),
            startY = top, endY = top + fade)
        parts += { drawRect(topFade, topLeft = Offset(0f, top - 1f), size = Size(size.width, fade + 1f)) }
    }
    return { parts.forEach { it() } }
}
