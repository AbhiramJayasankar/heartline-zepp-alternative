package dev.heartline.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import dev.heartline.ui.theme.Palette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/*
 * The tabs' scenes as light in space: glowing horizons with a white-hot edge, a warm fringe on one side and a blue haze
 * on the other, a four-pointed star where the light is brightest, and a film grain over it all. Today looks over a
 * planet's rim at sunrise, Sleep has slow bands of light under a star, Heart two arcs of light that meet in a point that
 * flares with each beat, and Watch a halo round the watch.
 *
 * Every glow is a radial gradient round a circle or an ellipse, so the light falls off softly either side of its edge.
 * On dark themes the light is added to the page, as light is; on light themes it's laid over it in softer colours.
 * Each scene fades out before the page's first number, and draws in one layer, so it costs a few gradients a frame.
 */

/** One stop of a glowing edge: [s] dp from the edge (outward positive) and the colour there. */
private typealias Edge = List<Pair<Float, Color>>

private fun hex(v: Long, a: Float) = Color(v).copy(alpha = a)

/**
 * The glow of an ellipse's edge (centre [c], radii [rx] by [ry]) with the profile [edge], scaled by [k]. Stops are in
 * dp along the horizontal radius; the ellipse stretches them vertically.
 */
private fun DrawScope.glowEdge(c: Offset, rx: Float, ry: Float, edge: Edge, k: Float = 1f) {
    val d = 1.dp.toPx()
    val outer = rx + edge.last().first * d
    if (outer <= 0f) return
    val stops = edge.map { (s, col) -> ((rx + s * d) / outer).coerceIn(0f, 1f) to col.copy(alpha = (col.alpha * k).coerceIn(0f, 1f)) }.toTypedArray()
    scale(1f, ry / rx, c) { drawCircle(Brush.radialGradient(*stops, center = c, radius = outer), outer, c) }
}

/** A four-pointed star: a bright core, a soft halo in [halo], and thin arms. [r] is its reach in px. */
private fun DrawScope.sparkle(at: Offset, r: Float, core: Color, halo: Color, k: Float = 1f) {
    if (r <= 0f || k <= 0f) return
    val a = k.coerceIn(0f, 1f)
    drawCircle(Brush.radialGradient(listOf(halo.copy(alpha = halo.alpha * 0.45f * a), Color.Transparent), at, r * 1.3f), r * 1.3f, at)
    drawCircle(Brush.radialGradient(listOf(core.copy(alpha = a), core.copy(alpha = 0.5f * a), Color.Transparent), at, r * 0.28f), r * 0.28f, at)
    val t = 1.2.dp.toPx()
    val arm = Brush.horizontalGradient(listOf(Color.Transparent, core.copy(alpha = 0.95f * a), Color.Transparent), at.x - r * 1.6f, at.x + r * 1.6f)
    drawRect(arm, Offset(at.x - r * 1.6f, at.y - t / 2), Size(r * 3.2f, t))
    val up = Brush.verticalGradient(listOf(Color.Transparent, core.copy(alpha = 0.95f * a), Color.Transparent), at.y - r * 1.3f, at.y + r * 1.3f)
    drawRect(up, Offset(at.x - t / 2, at.y - r * 1.3f), Size(t, r * 2.6f))
}

/**
 * Draws [content] in a layer of its own: added to the page on dark themes, laid over it on light ones. [grain] (the
 * paper's grain tile) is then pressed into the light, and the layer fades out by [reach] px from the top.
 */
private inline fun DrawScope.lightLayer(c: Palette, reach: Float, grain: Brush?, content: DrawScope.() -> Unit) =
    lightLayer(c, Brush.verticalGradient(0f to Color.Black, 0.45f to Color.Black.copy(alpha = 0.5f), 1f to Color.Transparent, startY = 0f, endY = reach), grain, content)

/** As above, with the layer's own [mask] in place of the fade from the top. */
private inline fun DrawScope.lightLayer(c: Palette, mask: Brush, grain: Brush?, content: DrawScope.() -> Unit) {
    val paint = Paint().apply { if (c.isDark) blendMode = BlendMode.Plus }
    drawContext.canvas.saveLayer(Rect(Offset.Zero, size), paint)
    content()
    if (grain != null) drawRect(grain, alpha = if (c.isDark) 0.7f else 0.5f, blendMode = BlendMode.SrcAtop)
    drawRect(mask, blendMode = BlendMode.DstIn)
    drawContext.canvas.restore()
}

/** How far into the night [hour] is: 0 by day (7 to 17), 1 by night (21 to 5), easing between. */
private fun night(hour: Float): Float = when {
    hour < 5f -> 1f
    hour < 7f -> 1f - (hour - 5f) / 2f
    hour < 17f -> 0f
    hour < 21f -> (hour - 17f) / 4f
    else -> 1f
}

// ---- Today: sunrise over a planet's rim ----

internal fun DrawScope.drawOrbitSky(c: Palette, t: Float, hour: Float, top: Float, grain: Brush?) {
    val d = 1.dp.toPx()
    val n = night(hour)
    val w = size.width
    val centre = Offset(w * 0.62f, top + 510 * d)
    val r = 480 * d
    val sun = Offset(w * 0.62f, top + 30 * d)
    val twinkle = 1f + 0.06f * sin(t * 1.3f) + 0.03f * sin(t * 3.1f)
    if (!c.isDark) {
        // A light page: the planet a warm blush, its rim a line of light between a peach glow and a blue sky.
        val blush = lerp(Color(0xFFFFC79D), Color(0xFFC9C3F2), n)
        lightLayer(c, top + 165 * d, grain) {
            glowEdge(centre, r, r, listOf(-1000f to blush.copy(alpha = 0.3f), -6f to blush.copy(alpha = 0.3f), 0f to blush.copy(alpha = 0f), 1f to Color.Transparent))
            glowEdge(centre, r, r, listOf(
                -90f to hex(0xFFE2572B, 0f), -30f to lerp(Color(0xFFE86A35), Color(0xFF8A7BE0), n).copy(alpha = 0.22f),
                -10f to lerp(Color(0xFFF2853C), Color(0xFF9C8CF0), n).copy(alpha = 0.45f), -2f to lerp(Color(0xFFFF9D4D), Color(0xFFA9B4FF), n).copy(alpha = 0.7f),
                0f to hex(0xFFFFFFFF, 0.9f), 4f to lerp(Color(0xFF7FB0F5), Color(0xFF8A86E8), n).copy(alpha = 0.55f),
                22f to lerp(Color(0xFF5B8EE8), Color(0xFF6F66D8), n).copy(alpha = 0.35f), 80f to lerp(Color(0xFF86AAF0), Color(0xFF9A90E6), n).copy(alpha = 0.16f),
                190f to hex(0xFFA9C2F2, 0f),
            ))
            sparkle(sun, 18 * d * twinkle, Color.White, lerp(Color(0xFFFF9D4D), Color(0xFF8A86E8), n))
        }
    } else {
        lightLayer(c, top + 165 * d, grain) {
            glowEdge(centre, r, r, listOf(
                -90f to hex(0xFFC2401F, 0f), -30f to lerp(Color(0xFFD9482A), Color(0xFF5B4FD6), n).copy(alpha = 0.30f),
                -10f to lerp(Color(0xFFFF8A3D), Color(0xFF8C7BFF), n).copy(alpha = 0.55f), -2f to lerp(Color(0xFFFFD2A6), Color(0xFFD2D6FF), n).copy(alpha = 0.85f),
                0f to hex(0xFFFFFFFF, 1f), 4f to hex(0xFFD8EBFF, 0.75f),
                22f to lerp(Color(0xFF5B97FF), Color(0xFF6A5BFF), n).copy(alpha = 0.45f), 80f to lerp(Color(0xFF3563D6), Color(0xFF3B2FA6), n).copy(alpha = 0.2f),
                190f to hex(0xFF22388A, 0f),
            ))
            sparkle(sun, 18 * d * twinkle, Color(0xFFFFF5E6), lerp(Color(0xFFFFB070), Color(0xFFB7C4FF), n))
        }
    }
}

// ---- Sleep: bands of light under a star ----

/** A band of light: the edge of a wide ellipse, with the warm fringe on its inside when [upward]. */
private fun sleepEdge(dark: Boolean, k: Float, upward: Boolean): Edge {
    val e = if (dark) listOf(
        -110f to hex(0xFFFF6A2A, 0f), -40f to hex(0xFFFF7A3A, 0.30f), -16f to hex(0xFFFFA860, 0.5f), -8f to hex(0xFF8CE8B0, 0.4f),
        -3f to hex(0xFFE2F2FF, 0.9f), 1f to hex(0xFFFFFFFF, 1f), 6f to hex(0xFFBCD6FF, 0.7f), 26f to hex(0xFF6A86FF, 0.42f),
        70f to hex(0xFF4A4FC8, 0.18f), 160f to hex(0xFF2A2C80, 0f),
    ) else listOf(
        -110f to hex(0xFFF08A4A, 0f), -40f to hex(0xFFF39A5C, 0.3f), -16f to hex(0xFFF7A65F, 0.45f), -8f to hex(0xFF5CC68C, 0.3f),
        -3f to hex(0xFF8FB6F5, 0.65f), 1f to hex(0xFFFFFFFF, 0.9f), 6f to hex(0xFF8EA6F2, 0.55f), 26f to hex(0xFF6F7EE6, 0.34f),
        70f to hex(0xFF8A8FE0, 0.16f), 160f to hex(0xFFA9A9EA, 0f),
    )
    val scaled = e.map { (s, col) -> s to col.copy(alpha = col.alpha * k) }
    // A band seen from below, its centre above the page: the blue on its inside, the warm light below it.
    return if (upward) scaled else scaled.reversed().map { (s, col) -> -s to col }
}

internal fun DrawScope.drawSleepGlow(c: Palette, t: Float, top: Float, grain: Brush?) {
    val d = 1.dp.toPx()
    val w = size.width
    val tau = 2f * PI.toFloat()
    // The bands drift a little sideways, each at its own pace.
    val a = sin(t * tau / 37f) * 14 * d; val b = sin(t * tau / 53f + 1f) * 18 * d; val e = sin(t * tau / 44f + 2f) * 12 * d
    lightLayer(c, top + 140 * d, grain) {
        glowEdge(Offset(w * 0.35f + a, top + 300 * d), 560 * d, 230 * d, sleepEdge(c.isDark, 1f, true))
        glowEdge(Offset(w * 0.70f + b, top - 140 * d), 600 * d, 215 * d, sleepEdge(c.isDark, 0.75f, false))
        glowEdge(Offset(e, top + 320 * d), 520 * d, 240 * d, sleepEdge(c.isDark, 0.45f, true))
        val twinkle = 0.85f + 0.15f * sin(t * 1.7f)
        sparkle(Offset(w * 0.80f, top + 28 * d), 16 * d * twinkle, if (c.isDark) Color(0xFFFFF7EC) else Color.White, if (c.isDark) Color(0xFFB7C4FF) else c.stageDeep)
    }
}

// ---- Heart: two arcs of light meeting in a point ----

internal fun DrawScope.drawHeartGlow(c: Palette, t: Float, bpm: Int, top: Float, grain: Brush?) {
    val d = 1.dp.toPx()
    val w = size.width
    val p = Offset(w * 0.74f, top + 70 * d)
    val rr = 220 * d
    val ang = 28f * PI.toFloat() / 180f
    val u = Offset(sin(ang), cos(ang))
    // A quick flare on each beat that settles over the rest of it.
    val phase = (t * bpm / 60f) % 1f
    val beat = exp(-phase * 6f)
    val edge = if (c.isDark) listOf(
        -70f to hex(0xFFFF3D5A, 0f), -24f to hex(0xFFFF4D4D, 0.34f), -8f to hex(0xFFFF7A59, 0.6f), -2f to hex(0xFFFFC2A8, 0.9f),
        0f to hex(0xFFFFFFFF, 1f), 4f to hex(0xFFFFD0E0, 0.65f), 20f to hex(0xFFC86BFF, 0.3f), 70f to hex(0xFF5B5BD6, 0.14f), 160f to hex(0xFF2A2C80, 0f),
    ) else listOf(
        -70f to hex(0xFFE0303F, 0f), -24f to hex(0xFFE34646, 0.28f), -8f to hex(0xFFEE6A52, 0.5f), -2f to hex(0xFFF59A80, 0.7f),
        0f to hex(0xFFFFFFFF, 0.9f), 4f to hex(0xFFF2A1C0, 0.5f), 20f to hex(0xFFB77AE8, 0.22f), 70f to hex(0xFF9A9AE6, 0.1f), 160f to hex(0xFFB0B0EA, 0f),
    )
    lightLayer(c, top + 165 * d, grain) {
        val k = 0.9f + 0.1f * beat
        glowEdge(p + u * rr, rr, rr, edge, k)
        glowEdge(p - u * rr, rr, rr, edge, k)
        // Only the arcs near the point show: the rest of each circle fades away.
        drawRect(Brush.radialGradient(0f to Color.Black, 0.5f to Color.Black.copy(alpha = 0.75f), 1f to Color.Transparent, center = p, radius = 230 * d), blendMode = BlendMode.DstIn)
        sparkle(p, (14 + 10 * beat) * d, if (c.isDark) Color(0xFFFFF1EC) else Color.White, if (c.isDark) Color(0xFFFF8A7A) else c.pulse)
    }
}

// ---- Watch: a halo round the watch ----

internal fun DrawScope.drawWatchGlow(c: Palette, t: Float, focus: Rect?, grain: Brush?) {
    val d = 1.dp.toPx()
    val box = focus ?: Rect(Offset(size.width / 2 - 160 * d, 60 * d), Size(320 * d, 380 * d))
    val centre = box.center
    // The case's radius in the watch picture (see Hub.kt), and the halo just outside it.
    val case = 0.41161f * box.width
    val rx = case * 1.27f; val ry = case * 1.41f
    val blue = if (c.isDark) listOf(
        -40f to hex(0xFF5B97FF, 0f), -10f to hex(0xFF6AA8FF, 0.35f), -2f to hex(0xFFD8EBFF, 0.8f), 0f to hex(0xFFFFFFFF, 0.95f),
        5f to hex(0xFFA8CCFF, 0.55f), 24f to hex(0xFF4F86FF, 0.3f), 80f to hex(0xFF2F55C0, 0.14f), 200f to hex(0xFF1A2A70, 0f),
    ) else listOf(
        -40f to hex(0xFF5B8EE8, 0f), -10f to hex(0xFF6A9DF0, 0.3f), -2f to hex(0xFF8FB8F5, 0.6f), 0f to hex(0xFFFFFFFF, 0.8f),
        5f to hex(0xFF8FB4F2, 0.45f), 24f to hex(0xFF6F9BE8, 0.25f), 80f to hex(0xFF94B2EE, 0.1f), 200f to hex(0xFFB8CBF2, 0f),
    )
    val warm = if (c.isDark) listOf(
        -40f to hex(0xFFFF5A2A, 0f), -12f to hex(0xFFFF6A35, 0.5f), -4f to hex(0xFFFFA860, 0.6f), 0f to hex(0xFFFFF0D8, 0.5f),
        4f to hex(0xFF7BE3A4, 0.25f), 10f to hex(0xFF6A86FF, 0.1f), 40f to hex(0xFF000000, 0f),
    ) else listOf(
        -40f to hex(0xFFF06A3A, 0f), -12f to hex(0xFFF07A45, 0.4f), -4f to hex(0xFFF7A65F, 0.5f), 0f to hex(0xFFFFE6C8, 0.4f),
        4f to hex(0xFF5CC68C, 0.2f), 10f to hex(0xFF8EA6F2, 0.1f), 40f to hex(0xFFFFFFFF, 0f),
    )
    // The halo fades out below the watch, before its name.
    val below = Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = centre.y + ry * 0.45f, endY = centre.y + ry * 0.8f)
    lightLayer(c, below, grain) {
        glowEdge(centre, rx, ry, blue)
        // The warm side of the halo, low down, in a layer of its own so it can fade out towards the top.
        drawContext.canvas.saveLayer(Rect(Offset.Zero, size), Paint())
        glowEdge(centre, rx, ry, warm)
        drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = centre.y - ry * 0.35f, endY = centre.y + ry * 0.5f), blendMode = BlendMode.DstIn)
        drawContext.canvas.restore()
        // A star travelling slowly round the halo, once in about a minute.
        val a = -0.8f + t * 2f * PI.toFloat() / 64f
        sparkle(Offset(centre.x + rx * cos(a), centre.y + ry * sin(a)), 14 * d, Color.White, if (c.isDark) Color(0xFF9CC2FF) else c.oxygen)
    }
}
