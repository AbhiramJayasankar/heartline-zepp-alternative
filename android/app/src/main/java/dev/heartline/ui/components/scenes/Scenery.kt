package dev.heartline.ui.components.scenes

import android.provider.Settings
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.Palette
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.delay

/*
 * The scenes behind the top of each page. The tabs each open on fine lines in the manner of a contour map, about
 * something from their own world (lines curling round the sun on Today, slow waves of sleep, a heartbeat running through
 * the lines on Heart, the terrain on Activity, calm waves behind the watch). All are drawn in code from the theme's colours, so they suit every theme, and fade into the page below.
 *
 * Kept light: they're still pictures, drawn once for each size and theme, so nothing redraws while the page scrolls.
 */

/** Extra room at the top of each tab, above its first line, so the scene shows before the content starts. */
val SkyRoom = 96.dp

/** What a page opens on. */
enum class Scene {
    /** Today: fine lines round the sun, coloured by the hour (or one of the skies chosen in Look and units). */
    DAY,
    /** Sleep: slow waves under a crescent moon and a few stars. */
    NIGHT,
    /** Heart: a heart drawn in rings at the upper right, swelling a little on each beat. */
    PULSE,
    /** Activity: contour lines, drifting slowly. */
    TERRAIN,
    /** Watch: rings round the watch, turning slowly. */
    WATCH,
}


/** The time now (epoch milliseconds), moving on every [everyMs] while its page is on screen and [running]. */
@Composable
fun rememberNow(everyMs: Long = 1000, running: Boolean = true): LongState {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(everyMs, running, owner) {
        if (running) owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { now.longValue = System.currentTimeMillis(); delay(everyMs - System.currentTimeMillis() % everyMs) }
        }
    }
    return now
}

/** The hour the scenes show, moving on every ten minutes while the app is open (or the one pinned for pictures). */
@Composable
fun rememberSceneHour(): Float {
    LocalSceneHour.current?.let { return it }
    return Instant.ofEpochMilli(rememberNow(600_000).longValue).atZone(ZoneId.systemDefault()).let { it.hour + it.minute / 60f }
}

/** The page's scroll position, set by the scrolling page, so a scene stops moving once it has scrolled away. */
val LocalPageScroll = staticCompositionLocalOf<ScrollState?> { null }

/**
 * False when the phone's animations are off (Settings, Accessibility, Remove animations sets the animator scale to 0),
 * the reduced-motion choice Android offers; the scenes then hold still.
 */
@Composable
fun rememberMotionAllowed(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        runCatching { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) != 0f
    }
}

/** The Today look from Preferences, read from the phone the first time it's needed. */
@Composable
fun rememberTodayLook(): TodayLook {
    val context = LocalContext.current
    return remember(context) { TodayLook.apply { load(context) } }
}

/** The moment (seconds) each scene is drawn at, chosen to look settled. Still pictures: nothing redraws while scrolling. */
private const val STILL = 2.4f

/**
 * Draws [scene] behind this element (the page's top block, status bar included). [bpm] (else the latest of
 * [hr]) sets how rugged the heart's ridges are.
 */
@Composable
fun Modifier.scenery(scene: Scene, bpm: Int? = null, focus: Rect? = null,
                     /** Today's readiness, for how calm the sea is. */ readiness: Int? = null,
                     /** Heart: the picked day's heart rate (epoch seconds, bpm); its latest sets how rugged the ridges are. */
                     hr: List<Pair<Long, Float>> = emptyList(),
                     /** Watch: the picture the watch lies on. */ fabric: ImageBitmap? = null): Modifier {
    val c = HL.colors
    val look = rememberTodayLook()
    val daySky = LocalDaySky.current ?: look.sky
    val style = LocalSceneStyle.current ?: look.style
    val pinnedHour = LocalSceneHour.current
    val inset = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    return this.drawWithCache {
        val heartScene = look.heart
        val lined = (scene != Scene.DAY || daySky == DaySky.LINES) && !(scene == Scene.PULSE && heartScene != HeartScene.LINES)
        val drawn = if (lined && size.width >= 1f && size.height >= 1f) lineScene(scene, size.width, size.height, inset, focus) else null
        val lineStars = if (drawn != null && scene == Scene.NIGHT) sleepStars(size.width, size.height, inset) else emptyList()
        val contours = if (scene == Scene.TERRAIN) contourPaths(size.width, size.height, 24.dp.toPx()) else null
        val ridgeRange = if (scene == Scene.PULSE && !lined && size.width >= 1f) ridgeRange(inset, ridgeLevel(bpm ?: hr.lastOrNull()?.second?.toInt())) else null
        val stylizer = if (style == SceneStyle.SMOOTH || size.width < 1f || size.height < 1f) null else Stylizer(style, size, 1.dp.toPx())
        val t = STILL
        val cloth = if (fabric != null && focus != null) drawFabric(c, fabric, focus) else null
        val mountains = ridgeRange?.let { drawRidges(c, inset, it) }
        // An unpinned sky still follows the clock on redraw, even without recomposition.
        var skyHour = Float.NaN
        var sky: DrawScope.() -> Unit = {}
        fun prepareSky(hour: Float) {
            if (hour == skyHour) return
            skyHour = hour
            sky = when (daySky) {
                DaySky.CLASSIC -> { { drawDay(c, t, hour) } }
                DaySky.HORIZON -> drawHorizonSky(c, hour, t)
                DaySky.RADIANT -> drawRadiantSky(c, hour, t)
                DaySky.CLOUDS -> drawCloudSky(c, hour, t)
                DaySky.SEA -> drawCalmSea(c, hour, inset, readiness)
                DaySky.LINES -> { {} }
            }
        }
        val drawScene: DrawScope.() -> Unit = {
            if (drawn != null) when (scene) {
                Scene.DAY -> drawTodayLines(c, t, pinnedHour ?: LocalTime.now().let { it.hour + it.minute / 60f }, inset, drawn)
                Scene.NIGHT -> drawSleepLines(c, t, inset, drawn, lineStars)
                Scene.PULSE -> drawHeartLines(c, t, inset, drawn)
                Scene.WATCH -> drawWatchLines(c, drawn, focus)
                else -> Unit
            } else when (scene) {
                Scene.DAY -> {
                    val hour = pinnedHour ?: LocalTime.now().let { it.hour + it.minute / 60f }
                    prepareSky(hour)
                    sky()
                }
                Scene.PULSE -> mountains?.invoke(this)
                Scene.TERRAIN -> drawTerrain(c, t, contours!!)
                else -> Unit
            }
        }
        onDrawBehind {
            if (cloth != null) cloth()
            else if (stylizer == null) drawScene() else stylizer.draw(this, c.paper, c.isDark, drawScene)
        }
    }
}

/** How much a scene's colour shows against the page at its top: more on dark themes, where it glows. */
private fun Palette.strength(k: Float = 1f) = (if (isDark) 0.30f else 0.17f) * k

/** The sky: [top] at the top, fading into the page by the scene's bottom edge. */
private fun DrawScope.sky(top: Color) =
    drawRect(Brush.verticalGradient(0f to top, 0.5f to top.copy(alpha = top.alpha * 0.55f), 1f to Color.Transparent))

// ---- Today ----

/** The sky's colour at [hour] (0 to 24): night indigo, a warm dawn, a clear blue day, a coral dusk. */
private fun Palette.skyAt(hour: Float): Color {
    val keys = listOf(0f to stageDeep, 5f to stageDeep, 7f to warn, 9f to oxygen, 16.5f to oxygen, 18.5f to pulse, 20.5f to stageDeep, 24f to stageDeep)
    val i = keys.indexOfLast { it.first <= hour }.coerceIn(0, keys.size - 2)
    val (h0, c0) = keys[i]; val (h1, c1) = keys[i + 1]
    return lerp(c0, c1, ((hour - h0) / (h1 - h0)).coerceIn(0f, 1f))
}

private fun DrawScope.drawDay(c: Palette, t: Float, hour: Float) {
    val skyColour = c.skyAt(hour)
    sky(lerp(c.paper, skyColour, c.strength(1.15f)))
    // The arc the sun crosses from 6 in the morning to 6 in the evening (the moon the other twelve hours).
    val left = size.width * 0.06f; val right = size.width * 0.94f
    val base = size.height * 0.44f; val rise = size.height * 0.34f
    val arc = Path().apply {
        moveTo(left, base)
        for (k in 1..48) { val f = k / 48f; lineTo(left + (right - left) * f, base - rise * sin(PI.toFloat() * f)) }
    }
    drawPath(arc, c.ink.copy(alpha = if (c.isDark) 0.16f else 0.12f),
        style = Stroke(1.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 6.dp.toPx()))))
    val day = hour in 6f..18f
    val f = if (day) (hour - 6f) / 12f else ((hour - 18f + 24f) % 24f) / 12f
    val at = Offset(left + (right - left) * f, base - rise * sin(PI.toFloat() * f))
    val breathe = 1f + 0.06f * sin(t * 2f * PI.toFloat() / 7f)
    val body = if (day) c.warn else c.ink
    val glow = 64.dp.toPx() * breathe
    drawCircle(Brush.radialGradient(listOf(body.copy(alpha = if (day) 0.38f else 0.16f), Color.Transparent), at, glow), glow, at)
    drawCircle(body.copy(alpha = if (day) 0.95f else 0.7f), 6.dp.toPx(), at)
}

// Sleep, Heart and Watch, and Today's Lines sky, are drawn in LineScenes.kt.

// ---- Activity ----

private class Contours(val lines: Path, val main: Path, val margin: Float)

/**
 * Contour lines of a made-up landscape (a few overlapping waves), traced once per size by marching squares, with a
 * [margin] all round so drifting never shows an edge. The middle height is drawn heavier, like an index contour.
 */
private fun contourPaths(w: Float, h: Float, margin: Float): Contours {
    val nx = 44; val ny = 30
    val x0 = -margin; val y0 = -margin
    val cw = (w + 2 * margin) / nx; val ch = (h + 2 * margin) / ny
    fun f(x: Float, y: Float): Float {
        val u = x / w * 3.2f; val v = y / h * 2.2f
        return sin(u * 1.3f + 0.7f) * cos(v * 1.6f) + 0.6f * sin(u * 0.7f - v * 1.1f + 1.9f) + 0.35f * cos(u * 2.3f + v * 0.6f)
    }
    val grid = Array(nx + 1) { i -> FloatArray(ny + 1) { j -> f(x0 + i * cw, y0 + j * ch) } }
    val lines = Path(); val main = Path()
    val levels = (-5..5).map { it * 0.26f }
    for (level in levels) {
        val p = if (abs(level) < 0.01f) main else lines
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
    return Contours(lines, main, margin)
}

private fun DrawScope.drawTerrain(c: Palette, t: Float, contours: Contours) {
    val move = c.ok
    sky(lerp(c.paper, move, c.strength(0.75f)))
    // Low sun at the upper right.
    val sun = Offset(size.width * 0.84f, size.height * 0.10f)
    val r = min(size.width * 0.42f, size.height * 0.85f)
    drawCircle(Brush.radialGradient(listOf(c.warn.copy(alpha = if (c.isDark) 0.16f else 0.12f), Color.Transparent), sun, r), r, sun)
    val dx = sin(t * 2f * PI.toFloat() / 46f) * contours.margin * 0.8f
    val dy = cos(t * 2f * PI.toFloat() / 63f) * contours.margin * 0.35f
    val fade = Brush.verticalGradient(listOf(move.copy(alpha = if (c.isDark) 0.42f else 0.34f), Color.Transparent), 0f, size.height * 0.92f)
    translate(dx, dy) {
        drawPath(contours.lines, fade, style = Stroke(1.dp.toPx()))
        drawPath(contours.main, fade, style = Stroke(1.8.dp.toPx()))
    }
}
