package dev.heartline.ui.components

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import dev.heartline.ui.theme.Palette
import kotlin.math.PI
import kotlin.math.sin

/*
 * Skies for the top of Today, drawn in code from the theme's colours. Each follows the hour: a deep blue night, a
 * peach and rose dawn, a clear day, a coral dusk. They differ in what sits under the sky:
 *  - HORIZON: rolling hills in three layers, the sun rising behind them.
 *  - RADIANT: a big sun low on the horizon, with slow turning rays and banded light.
 *  - CLOUDS: long soft clouds lit from below by the sun.
 * CLASSIC is the earlier, quieter sky: a light tint with the sun on a dotted arc.
 */
enum class DaySky { CLASSIC, HORIZON, RADIANT, CLOUDS }

/** Which sky Today draws. */
val LocalDaySky = compositionLocalOf { DaySky.CLASSIC }

/** Pins the hour the sky shows (0 to 24), for pictures; null follows the clock. */
val LocalSceneHour = compositionLocalOf<Float?> { null }

/** The sky's colours at [hour]: (top, horizon). */
private fun Palette.skyPair(hour: Float): Pair<Color, Color> {
    val dawnTop = lerp(stageDeep, oxygen, 0.45f); val dawnLow = lerp(warn, pulse, 0.35f)
    val dayTop = oxygen; val dayLow = lerp(oxygen, Color.White, 0.55f)
    val duskTop = lerp(stageDeep, pulse, 0.25f); val duskLow = lerp(pulse, warn, 0.45f)
    val nightTop = stageDeep; val nightLow = lerp(stageDeep, oxygen, 0.3f)
    val keys = listOf(
        0f to (nightTop to nightLow), 5f to (nightTop to nightLow), 6.5f to (dawnTop to dawnLow), 8.5f to (dawnTop to dawnLow),
        10.5f to (dayTop to dayLow), 16f to (dayTop to dayLow), 18f to (duskTop to duskLow), 19.5f to (duskTop to duskLow),
        21f to (nightTop to nightLow), 24f to (nightTop to nightLow),
    )
    val i = keys.indexOfLast { it.first <= hour }.coerceIn(0, keys.size - 2)
    val (h0, a) = keys[i]; val (h1, b) = keys[i + 1]
    val f = ((hour - h0) / (h1 - h0)).coerceIn(0f, 1f)
    return lerp(a.first, b.first, f) to lerp(a.second, b.second, f)
}

/** How strongly a sky colour shows over the page: more on dark themes, where the page is already dim. */
private fun Palette.mix(k: Float) = (if (isDark) 0.55f else 0.42f) * k

private fun sunUp(hour: Float) = hour in 6f..18.5f

/** Where the sun (or moon) is: x across the width, and its height above the horizon from 0 to 1. */
private fun sunPath(hour: Float): Pair<Float, Float> {
    val day = sunUp(hour)
    val f = if (day) ((hour - 6f) / 12.5f) else (((hour - 18.5f + 24f) % 24f) / 11.5f)
    return (0.1f + 0.8f * f) to sin(PI.toFloat() * f.coerceIn(0f, 1f))
}

/** The sky from the top down to [horizon] (a fraction of the height), then fading into the page. */
private fun DrawScope.gradientSky(c: Palette, hour: Float, horizon: Float, k: Float = 1f) {
    val (top, low) = c.skyPair(hour)
    val m = c.mix(k)
    val t = lerp(c.paper, top, m); val l = lerp(c.paper, low, m * 1.1f)
    drawRect(Brush.verticalGradient(0f to t, horizon * 0.55f to lerp(t, l, 0.5f), horizon to l, (horizon + (1f - horizon) * 0.75f) to c.paper.copy(alpha = 0.6f), 1f to Color.Transparent))
}

private fun DrawScope.sunGlow(c: Palette, at: Offset, hour: Float, radius: Float, breathe: Float) {
    val day = sunUp(hour)
    val warm = if (day) lerp(c.warn, Color(0xFFFFD27A), 0.5f) else Color(0xFFE8ECFF)
    val r = radius * breathe
    drawCircle(Brush.radialGradient(listOf(warm.copy(alpha = if (c.isDark) 0.42f else 0.5f), warm.copy(alpha = 0.12f), Color.Transparent), at, r), r, at)
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = if (day) 0.95f else 0.85f), warm.copy(alpha = 0.95f)), at, 13.dp.toPx()), 12.dp.toPx(), at)
}

/** A gently rolling skyline, the sum of three slow waves, drifting by [drift]. */
private fun hill(w: Float, h: Float, base: Float, amp: Float, seed: Float, drift: Float): Path = Path().apply {
    moveTo(0f, h)
    val n = 64
    for (k in 0..n) {
        val x = w * k / n
        val u = x / w * 2f * PI.toFloat()
        val y = base - amp * (0.55f * sin(u * 1.1f + seed + drift) + 0.3f * sin(u * 2.3f + seed * 1.7f - drift * 0.6f) + 0.15f * sin(u * 4.1f + seed * 0.4f))
        lineTo(x, y)
    }
    lineTo(w, h); close()
}

internal fun DrawScope.drawHorizonSky(c: Palette, hour: Float, t: Float) {
    val horizon = 0.5f
    gradientSky(c, hour, horizon)
    val (fx, up) = sunPath(hour)
    val at = Offset(size.width * fx, size.height * (horizon + 0.04f) - size.height * 0.36f * up)
    sunGlow(c, at, hour, 120.dp.toPx(), 1f + 0.05f * sin(t * 2f * PI.toFloat() / 8f))
    // Three hills, the far one palest; each fades into the page toward the bottom.
    val ink = if (c.isDark) lerp(c.stageDeep, Color.Black, 0.3f) else lerp(c.stageDeep, c.oxygen, 0.3f)
    val layers = listOf(Triple(0.48f, 0.05f, 0.10f), Triple(0.56f, 0.06f, 0.17f), Triple(0.65f, 0.05f, 0.26f))
    layers.forEachIndexed { i, (base, amp, a) ->
        val p = hill(size.width, size.height, size.height * base, size.height * amp, i * 2.1f, t * 0.015f * (i + 1))
        val top = size.height * (base - amp)
        val alpha = a * (if (c.isDark) 1.25f else 0.9f)
        drawPath(p, Brush.verticalGradient(0f to ink.copy(alpha = alpha), 1f to ink.copy(alpha = 0f), startY = top, endY = size.height))
    }
}

internal fun DrawScope.drawRadiantSky(c: Palette, hour: Float, t: Float) {
    val horizon = 0.56f
    gradientSky(c, hour, horizon, 1.1f)
    val (fx, up) = sunPath(hour)
    val at = Offset(size.width * fx, size.height * horizon - size.height * 0.34f * up)
    val day = sunUp(hour)
    val warm = if (day) lerp(c.warn, Color(0xFFFFD27A), 0.4f) else Color(0xFFE8ECFF)
    // Slow turning rays.
    val rays = 18
    val reach = size.width * 0.9f
    rotate(degrees = t * 1.2f, pivot = at) {
        for (i in 0 until rays) {
            val a0 = 2f * PI.toFloat() * i / rays
            val a1 = a0 + PI.toFloat() / rays * 0.55f
            val ray = Path().apply {
                moveTo(at.x, at.y)
                lineTo(at.x + reach * kotlin.math.cos(a0), at.y + reach * sin(a0))
                lineTo(at.x + reach * kotlin.math.cos(a1), at.y + reach * sin(a1))
                close()
            }
            drawPath(ray, Brush.radialGradient(listOf(warm.copy(alpha = if (c.isDark) 0.12f else 0.16f), Color.Transparent), at, reach))
        }
    }
    sunGlow(c, at, hour, 170.dp.toPx(), 1f + 0.05f * sin(t * 2f * PI.toFloat() / 8f))
    // A thin bright line where the sky meets the page.
    val y = size.height * horizon
    drawRect(Brush.horizontalGradient(listOf(Color.Transparent, warm.copy(alpha = 0.35f), Color.Transparent), startX = at.x - size.width * 0.6f, endX = at.x + size.width * 0.6f),
        topLeft = Offset(0f, y), size = androidx.compose.ui.geometry.Size(size.width, 1.5.dp.toPx()))
}

private class Cloud(val x: Float, val y: Float, val w: Float, val h: Float, val speed: Float)

internal fun DrawScope.drawCloudSky(c: Palette, hour: Float, t: Float) {
    val horizon = 0.55f
    gradientSky(c, hour, horizon)
    val (fx, up) = sunPath(hour)
    val at = Offset(size.width * fx, size.height * horizon - size.height * 0.34f * up)
    sunGlow(c, at, hour, 140.dp.toPx(), 1f + 0.05f * sin(t * 2f * PI.toFloat() / 8f))
    val (_, low) = c.skyPair(hour)
    val lit = lerp(low, Color.White, if (c.isDark) 0.2f else 0.55f)
    val clouds = listOf(
        Cloud(0.18f, 0.16f, 0.42f, 0.035f, 1.0f), Cloud(0.72f, 0.10f, 0.36f, 0.028f, 0.7f), Cloud(0.55f, 0.27f, 0.55f, 0.04f, 1.3f),
        Cloud(0.12f, 0.36f, 0.4f, 0.03f, 0.9f), Cloud(0.85f, 0.40f, 0.5f, 0.035f, 1.1f),
    )
    clouds.forEach { cl ->
        val w = size.width * cl.w
        val span = size.width + w
        val x = ((cl.x * size.width + t * 3.dp.toPx() * cl.speed) % span + span) % span - w / 2
        val y = size.height * cl.y
        val r = size.height * cl.h * 2.2f
        val centre = Offset(x, y)
        // A long soft body, brighter on the side facing the sun.
        scale(scaleX = w / (2 * r), scaleY = 1f, pivot = centre) {
            drawCircle(Brush.radialGradient(listOf(lit.copy(alpha = if (c.isDark) 0.22f else 0.55f), Color.Transparent), centre + Offset(0f, r * 0.25f), r), r, centre)
        }
    }
}
