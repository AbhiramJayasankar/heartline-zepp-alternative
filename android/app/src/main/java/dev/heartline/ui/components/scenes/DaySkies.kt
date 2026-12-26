package dev.heartline.ui.components.scenes

import android.content.Context
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import dev.heartline.ui.theme.Palette
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * Skies for the top of Today, drawn in code from the theme's colours. Each follows the hour: a deep blue night, a
 * peach and rose dawn, a clear day, a coral dusk. They differ in what sits under the sky:
 *  - HORIZON: rolling hills in three layers, the sun rising behind them.
 *  - RADIANT: a big sun low on the horizon, with slow turning rays and banded light.
 *  - CLOUDS: long soft clouds lit from below by the sun.
 * CLASSIC is the earlier, quieter sky: a light tint with the sun on a dotted arc.
 * LINES, the default from 0.19.0, is drawn in LineScenes.kt, in the same fine lines as the other tabs. The choice is
 * kept in Preferences (Look and units).
 */
enum class DaySky { CLASSIC, HORIZON, RADIANT, CLOUDS, LINES, SEA }

/** How the backgrounds look, chosen in Look and units (Today's sky, the readiness dial, the drawing style), kept on the phone in its own small file. */
object TodayLook {
    private const val FILE = "heartline_look"
    var sky by mutableStateOf(DaySky.SEA)
        private set
    var dial by mutableStateOf(false)
        private set
    var style by mutableStateOf(SceneStyle.SMOOTH)
        private set
    var heart by mutableStateOf(HeartScene.RIDGES)
        private set
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        // Kept under a new name from 0.19.0, when the lines became the default, so the hills saved before don't carry over.
        sky = runCatching { DaySky.valueOf(p.getString("day_sky", null) ?: DaySky.SEA.name) }.getOrDefault(DaySky.SEA)
        dial = p.getBoolean("dial", false)
        // Kept under a new name from 0.18.3, when smooth became the default again, so the dithered start of 0.18.0 doesn't carry over.
        style = runCatching { SceneStyle.valueOf(p.getString("scene_style", null) ?: SceneStyle.SMOOTH.name) }.getOrDefault(SceneStyle.SMOOTH)
        heart = runCatching { HeartScene.valueOf(p.getString("heart_scene", null) ?: HeartScene.RIDGES.name) }.getOrDefault(HeartScene.RIDGES)
    }

    fun setHeart(context: Context, value: HeartScene) {
        heart = value
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString("heart_scene", value.name).apply()
    }

    fun setSky(context: Context, value: DaySky) {
        sky = value
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString("day_sky", value.name).apply()
    }

    fun setStyle(context: Context, value: SceneStyle) {
        style = value
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString("scene_style", value.name).apply()
    }

    fun setDial(context: Context, value: Boolean) {
        dial = value
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean("dial", value).apply()
    }
}

/** Which sky Today draws when set (pictures); null uses the choice in Preferences. */
val LocalDaySky = compositionLocalOf<DaySky?> { null }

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
private fun CacheDrawScope.gradientSky(c: Palette, hour: Float, horizon: Float, k: Float = 1f): DrawScope.() -> Unit {
    val (top, low) = c.skyPair(hour)
    val m = c.mix(k)
    val t = lerp(c.paper, top, m); val l = lerp(c.paper, low, m * 1.1f)
    val sky = Brush.verticalGradient(0f to t, horizon * 0.55f to lerp(t, l, 0.5f), horizon to l, (horizon + (1f - horizon) * 0.75f) to c.paper.copy(alpha = 0.6f), 1f to Color.Transparent)
    return { drawRect(sky) }
}

private fun CacheDrawScope.sunGlow(c: Palette, at: Offset, hour: Float, radius: Float, breathe: Float): DrawScope.() -> Unit {
    val day = sunUp(hour)
    val warm = if (day) lerp(c.warn, Color(0xFFFFD27A), 0.5f) else Color(0xFFE8ECFF)
    val r = radius * breathe
    val halo = Brush.radialGradient(listOf(warm.copy(alpha = if (c.isDark) 0.42f else 0.5f), warm.copy(alpha = 0.12f), Color.Transparent), at, r)
    val disc = Brush.radialGradient(listOf(Color.White.copy(alpha = if (day) 0.95f else 0.85f), warm.copy(alpha = 0.95f)), at, 13.dp.toPx())
    return { drawCircle(halo, r, at); drawCircle(disc, 12.dp.toPx(), at) }
}

// ---- Hills: the full landscape ----

/** One hour's light: sky from the top down, the sun's glow, the four hills from far to near, and how many stars show. */
private class SkySet(val zenith: Color, val mid: Color, val horizon: Color, val glow: Color, val hills: List<Color>, val stars: Float, val mist: Float, val rim: Float)

private val NIGHT = SkySet(Color(0xFF0B1030), Color(0xFF18204A), Color(0xFF2B3566), Color(0xFFB4C2FF),
    listOf(Color(0xFF2A3263), Color(0xFF20284F), Color(0xFF181F40), Color(0xFF111631)), 1f, 0.35f, 0.25f)
private val DAWN = SkySet(Color(0xFF3C4A8E), Color(0xFFB08DC0), Color(0xFFFFB98A), Color(0xFFFFD49A),
    listOf(Color(0xFFC6A6C8), Color(0xFF9A86B8), Color(0xFF6B6299), Color(0xFF423F72)), 0.2f, 1f, 1f)
private val DAY = SkySet(Color(0xFF3F86D6), Color(0xFF86BCEB), Color(0xFFDDEFF9), Color(0xFFFFF1C4),
    listOf(Color(0xFFB5CCE0), Color(0xFF8CADC9), Color(0xFF6489A8), Color(0xFF44657F)), 0f, 0.45f, 0.45f)
private val DUSK = SkySet(Color(0xFF2E2A6B), Color(0xFFB35E86), Color(0xFFFF9466), Color(0xFFFFB27A),
    listOf(Color(0xFFC98FA6), Color(0xFF97668F), Color(0xFF654775), Color(0xFF3D2D55)), 0.12f, 0.8f, 1f)

private fun lerpSet(a: SkySet, b: SkySet, f: Float) = SkySet(
    lerp(a.zenith, b.zenith, f), lerp(a.mid, b.mid, f), lerp(a.horizon, b.horizon, f), lerp(a.glow, b.glow, f),
    a.hills.indices.map { lerp(a.hills[it], b.hills[it], f) },
    a.stars + (b.stars - a.stars) * f, a.mist + (b.mist - a.mist) * f, a.rim + (b.rim - a.rim) * f,
)

private fun skySetAt(hour: Float): SkySet {
    val keys = listOf(0f to NIGHT, 5f to NIGHT, 6.3f to DAWN, 8f to DAWN, 10f to DAY, 16.5f to DAY, 18.2f to DUSK, 19.3f to DUSK, 20.8f to NIGHT, 24f to NIGHT)
    val i = keys.indexOfLast { it.first <= hour }.coerceIn(0, keys.size - 2)
    val (h0, a) = keys[i]; val (h1, b) = keys[i + 1]
    return lerpSet(a, b, ((hour - h0) / (h1 - h0)).coerceIn(0f, 1f))
}

private class SkyStar(val x: Float, val y: Float, val r: Float, val a: Float, val speed: Float, val phase: Float)

/** The same stars every time, thicker toward the top. */
private val skyStars: List<SkyStar> = Random(2026).let { rnd ->
    List(70) {
        val bright = rnd.nextFloat() < 0.12f
        SkyStar(rnd.nextFloat(), rnd.nextFloat().let { it * it } * 0.5f, if (bright) 1.4f else 0.6f + rnd.nextFloat() * 0.5f,
            if (bright) 0.95f else 0.3f + rnd.nextFloat() * 0.45f, 0.5f + rnd.nextFloat(), rnd.nextFloat() * 6.3f)
    }
}

/** A ridge line: the sum of three slow waves, drifting by [drift]. */
private fun ridge(w: Float, base: Float, amp: Float, seed: Float, drift: Float, close: Float?): Path = Path().apply {
    val n = 72
    for (k in 0..n) {
        val x = w * k / n
        val u = x / w * 2f * PI.toFloat()
        val y = base - amp * (0.55f * sin(u * 1.05f + seed + drift) + 0.3f * sin(u * 2.2f + seed * 1.7f - drift * 0.6f) + 0.15f * sin(u * 4.3f + seed * 0.4f))
        if (k == 0) moveTo(x, y) else lineTo(x, y)
    }
    if (close != null) { lineTo(w, close); lineTo(0f, close); close() }
}

/**
 * Hills at the hour: a three-stop sky, stars at night, the sun (or moon) with its bloom rising behind four layers of
 * hills that pale with distance, their ridges lit from the sun's side, mist lying in the valleys, and slow light rays
 * when the sun is low. Everything fades into the page at the bottom.
 */
internal fun CacheDrawScope.drawHorizonSky(c: Palette, hour: Float, t: Float): DrawScope.() -> Unit {
    val parts = mutableListOf<DrawScope.() -> Unit>()
    val s = skySetAt(hour)
    val dark = c.isDark
    val strength = if (dark) 0.8f else 0.62f
    // A light theme keeps its page light at night: the dark sky shows as a soft wash, so text stays readable.
    val nightEase = if (dark) 1f else 1f - 0.45f * s.stars
    fun mixc(col: Color, k: Float = 1f) = lerp(c.paper, col, (strength * k * nightEase).coerceAtMost(1f))
    val w = size.width; val h = size.height
    val horizonY = h * 0.47f

    // Sky.
    val sky = Brush.verticalGradient(0f to mixc(s.zenith), 0.26f to mixc(s.mid), 0.47f to mixc(s.horizon, 1.08f), 1f to mixc(s.horizon, 1.08f))
    parts += { drawRect(sky) }

    // Stars, fading in at night.
    if (s.stars > 0.02f) skyStars.forEach { st ->
        val a = st.a * s.stars * (0.65f + 0.35f * sin(t * st.speed + st.phase)) * (if (dark) 1f else 0.8f)
        parts += { drawCircle(Color.White.copy(alpha = a.coerceIn(0f, 1f)), st.r.dp.toPx(), Offset(st.x * w, st.y * h)) }
    }

    // The sun or the moon, with its bloom.
    val (fx, up) = sunPath(hour)
    val day = sunUp(hour)
    val at = Offset(w * fx, horizonY + h * 0.03f - h * 0.4f * up)
    val glow = s.glow
    val breathe = 1f + 0.04f * sin(t * 2f * PI.toFloat() / 9f)
    val bloom = w * 0.8f * breathe
    val bloomBrush = Brush.radialGradient(listOf(glow.copy(alpha = if (day) (if (dark) 0.4f else 0.55f) else 0.18f), glow.copy(alpha = if (day) 0.16f else 0.05f), Color.Transparent), at, bloom)
    parts += { drawCircle(bloomBrush, bloom, at) }
    // Slow rays fanning up from a low sun.
    val low = if (day) ((0.45f - up) / 0.45f).coerceIn(0f, 1f) else 0f
    if (low > 0f) {
        val reach = w * 1.1f
        val sway = 3f * sin(t * 2f * PI.toFloat() / 23f)
        val rays = Brush.radialGradient(listOf(glow.copy(alpha = 0.16f * low * (if (dark) 0.8f else 1f)), Color.Transparent), at, reach)
        for (i in 0 until 9) {
            val deg = -165f + i * 18.5f + sway
            val a0 = deg * PI.toFloat() / 180f; val a1 = (deg + 5f) * PI.toFloat() / 180f
            val ray = Path().apply { moveTo(at.x, at.y); lineTo(at.x + reach * cos(a0), at.y + reach * sin(a0)); lineTo(at.x + reach * cos(a1), at.y + reach * sin(a1)); close() }
            parts += { drawPath(ray, rays) }
        }
    }
    val halo = 46.dp.toPx() * breathe
    val haloBrush = Brush.radialGradient(listOf(Color.White.copy(alpha = if (day) (if (dark) 0.5f else 0.7f) else 0.35f), glow.copy(alpha = 0.35f), Color.Transparent), at, halo)
    parts += { drawCircle(haloBrush, halo, at) }
    val r = 15.dp.toPx()
    if (day) {
        val sun = Brush.radialGradient(listOf(Color.White, lerp(glow, Color.White, 0.35f)), at - Offset(r * 0.3f, r * 0.3f), r * 1.3f)
        parts += { drawCircle(sun, r, at) }
    } else {
        // A crescent: the moon's disc less a slightly smaller one set off to the upper right.
        val disc = Path().apply { addOval(Rect(at, r * 0.9f)) }
        val bite = Path().apply { addOval(Rect(at + Offset(r * 0.42f, -r * 0.24f), r * 0.82f)) }
        val moon = Path().apply { op(disc, bite, PathOperation.Difference) }
        parts += { drawPath(moon, Color(0xFFF1F3FF).copy(alpha = 0.95f)) }
    }

    // Four hills, far to near; distance pales them toward the horizon colour.
    val bases = listOf(0.45f, 0.52f, 0.6f, 0.7f)
    val amps = listOf(0.042f, 0.048f, 0.055f, 0.06f)
    val haze = listOf(0.4f, 0.24f, 0.1f, 0f)
    val layerK = if (dark) listOf(0.95f, 1f, 1.08f, 1.15f) else listOf(0.5f, 0.62f, 0.74f, 0.84f)
    val rimColour = lerp(glow, Color.White, 0.3f)
    for (i in 0 until 4) {
        val base = h * bases[i]; val amp = h * amps[i]
        val drift = t * 0.012f * (i + 1)
        val body = mixc(lerp(s.hills[i], s.horizon, haze[i]), layerK[i])
        val hill = Brush.verticalGradient(0f to body, 1f to lerp(body, mixc(s.hills[3], layerK[i]), 0.35f), startY = base - amp, endY = h)
        val slope = ridge(w, base, amp, i * 2.3f + 0.7f, drift, h)
        parts += { drawPath(slope, hill) }
        // Light catching the ridge on the sun's side.
        val rimA = s.rim * (0.6f - i * 0.1f) * (if (dark) 0.9f else 1f)
        val rim = Brush.horizontalGradient(listOf(Color.Transparent, rimColour.copy(alpha = rimA), Color.Transparent), startX = at.x - w * 0.55f, endX = at.x + w * 0.55f)
        val edge = ridge(w, base, amp, i * 2.3f + 0.7f, drift, null)
        parts += { drawPath(edge, rim, style = Stroke(1.6.dp.toPx(), join = StrokeJoin.Round)) }
        // Mist in the valley in front of this hill.
        if (i < 3 && s.mist > 0.02f) {
            val mistY = h * (bases[i] + 0.035f)
            val mistA = s.mist * (if (dark) 0.14f else 0.32f)
            for (k in 0 until 2) {
                val mw = w * (0.7f + 0.2f * k)
                val span = w + mw
                val mx = ((w * (0.25f + 0.5f * k + 0.17f * i) + t * 2.dp.toPx() * (1f + 0.4f * k)) % span + span) % span - mw / 2
                val mr = h * 0.03f
                val centre = Offset(mx, mistY)
                val mist = Brush.radialGradient(listOf(Color.White.copy(alpha = mistA), Color.Transparent), centre, mr)
                parts += { scale(scaleX = mw / (2 * mr), scaleY = 1f, pivot = centre) { drawCircle(mist, mr, centre) } }
            }
        }
    }
    // A light veil under the status bar and date so they read at any hour, and the fade into the page.
    val veil = Brush.verticalGradient(0f to c.paper.copy(alpha = if (dark) 0.55f else 0.35f), 0.16f to Color.Transparent, 0.7f to Color.Transparent, 1f to c.paper)
    parts += { drawRect(veil) }
    return { parts.forEach { it() } }
}

internal fun CacheDrawScope.drawRadiantSky(c: Palette, hour: Float, t: Float): DrawScope.() -> Unit {
    val parts = mutableListOf<DrawScope.() -> Unit>()
    val horizon = 0.56f
    parts += gradientSky(c, hour, horizon, 1.1f)
    val (fx, up) = sunPath(hour)
    val at = Offset(size.width * fx, size.height * horizon - size.height * 0.34f * up)
    val day = sunUp(hour)
    val warm = if (day) lerp(c.warn, Color(0xFFFFD27A), 0.4f) else Color(0xFFE8ECFF)
    // Slow turning rays.
    val rays = 18
    val reach = size.width * 0.9f
    val light = Brush.radialGradient(listOf(warm.copy(alpha = if (c.isDark) 0.12f else 0.16f), Color.Transparent), at, reach)
    val paths = List(rays) { i ->
        val a0 = 2f * PI.toFloat() * i / rays
        val a1 = a0 + PI.toFloat() / rays * 0.55f
        Path().apply {
            moveTo(at.x, at.y)
            lineTo(at.x + reach * cos(a0), at.y + reach * sin(a0))
            lineTo(at.x + reach * cos(a1), at.y + reach * sin(a1))
            close()
        }
    }
    parts += { rotate(degrees = t * 1.2f, pivot = at) { paths.forEach { drawPath(it, light) } } }
    parts += sunGlow(c, at, hour, 170.dp.toPx(), 1f + 0.05f * sin(t * 2f * PI.toFloat() / 8f))
    // A thin bright line where the sky meets the page.
    val y = size.height * horizon
    val edge = Brush.horizontalGradient(listOf(Color.Transparent, warm.copy(alpha = 0.35f), Color.Transparent), startX = at.x - size.width * 0.6f, endX = at.x + size.width * 0.6f)
    parts += { drawRect(edge, topLeft = Offset(0f, y), size = Size(size.width, 1.5.dp.toPx())) }
    return { parts.forEach { it() } }
}

private class Cloud(val x: Float, val y: Float, val w: Float, val h: Float, val speed: Float)

internal fun CacheDrawScope.drawCloudSky(c: Palette, hour: Float, t: Float): DrawScope.() -> Unit {
    val parts = mutableListOf<DrawScope.() -> Unit>()
    val horizon = 0.55f
    parts += gradientSky(c, hour, horizon)
    val (fx, up) = sunPath(hour)
    val at = Offset(size.width * fx, size.height * horizon - size.height * 0.34f * up)
    parts += sunGlow(c, at, hour, 140.dp.toPx(), 1f + 0.05f * sin(t * 2f * PI.toFloat() / 8f))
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
        val body = Brush.radialGradient(listOf(lit.copy(alpha = if (c.isDark) 0.22f else 0.55f), Color.Transparent), centre + Offset(0f, r * 0.25f), r)
        parts += { scale(scaleX = w / (2 * r), scaleY = 1f, pivot = centre) { drawCircle(body, r, centre) } }
    }
    return { parts.forEach { it() } }
}
