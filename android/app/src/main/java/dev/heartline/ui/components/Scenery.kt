package dev.heartline.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.dp
import dev.heartline.R
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.Palette
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * The scenes behind the top of each page. The tabs each open on fine lines in the manner of a contour map, about
 * something from their own world (lines curling round the sun on Today, slow waves of sleep, a heartbeat running through
 * the lines on Heart, the terrain on Activity, calm waves behind the watch), and every other page on a soft glow in its
 * own colour. All are drawn in code from the theme's colours, so they suit every theme, and fade into the page below.
 *
 * Kept light: they're still pictures, drawn once for each size and theme, so nothing redraws while the page scrolls.
 */

/** Extra room at the top of each tab, above its first line, so the scene shows before the content starts; inner pages get half. */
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
    /** Every other page: two soft glows in the page's colour. */
    GLOW,
    /** Watch: rings round the watch, turning slowly. */
    WATCH,
}


/** The colour of the tab a page was opened from, so a page's glow matches where it belongs; null outside the tabs. */
val LocalPageAccent = androidx.compose.runtime.compositionLocalOf<Color?> { null }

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
        runCatching { android.provider.Settings.Global.getFloat(resolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) != 0f
    }
}

/** Seconds since the scene started moving, ticking at most every [FRAME_NS] while [running]; it holds where it was otherwise. */
@Composable
private fun rememberSceneClock(running: Boolean, still: Float): FloatState {
    val t = remember { mutableFloatStateOf(still) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val from = t.floatValue
        var start = -1L
        var last = 0L
        while (true) withFrameNanos { now ->
            if (start < 0) { start = now; last = now }
            if (now - last >= FRAME_NS) { last = now; t.floatValue = from + (now - start) / 1e9f }
        }
    }
    return t
}

/** About 20 frames a second: the scenes move slowly, so more frames would only cost smoothness elsewhere and battery. */
private const val FRAME_NS = 50_000_000L

/** The Today look from Preferences, read from the phone the first time it's needed. */
@Composable
fun rememberTodayLook(): TodayLook {
    val context = LocalContext.current
    return remember(context) { TodayLook.apply { load(context) } }
}

/** Resolves the first bundled drawable from [pictures] that exists in this build, or null to fall back to drawn scenes. */
@Composable
fun rememberScenePicture(pictures: List<String>?): ImageBitmap? {
    if (pictures.isNullOrEmpty()) return null
    val ctx = LocalContext.current
    val res = ctx.resources
    val pkg = ctx.packageName
    val id = remember(pictures, res, pkg) {
        pictures.firstNotNullOfOrNull { name ->
            @Suppress("DiscouragedApi")
            res.getIdentifier(name, "drawable", pkg).takeIf { it != 0 }
        } ?: 0
    }
    return if (id != 0) ImageBitmap.imageResource(id) else null
}

/**
 * Dedicated full-width, original-aspect-ratio artwork region for Sleep, Heart, and Activity when a rendered picture
 * resolves: starts at the page top behind the status bar and any pinned top banner overlay, fits the entire image
 * without cropping, and leaves the artwork unmasked except for a gentle bottom-edge blend into [HL.colors.paper].
 */
@Composable
fun SceneArtworkHero(picture: ImageBitmap, modifier: Modifier = Modifier, testTag: String? = null) {
    val ratio = (picture.width.toFloat() / picture.height.toFloat()).coerceAtLeast(0.1f)
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(ratio)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
    ) {
        Image(
            bitmap = picture,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        val paper = HL.colors.paper
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.14f)
                .background(Brush.verticalGradient(listOf(Color.Transparent, paper))),
        )
    }
}

/**
 * Draws [scene] behind this element (the page's top block, status bar included), tinted by [tint] where the scene has
 * no colour of its own. [bpm] paces the heart monitor's beats.
 */
@Composable
fun Modifier.scenery(scene: Scene, tint: Color = HL.colors.pulse, bpm: Int? = null, focus: Rect? = null,
                     /** Today's readiness, for how calm the sea is. */ readiness: Int? = null,
                     /** Heart: the picked day's heart rate (epoch seconds, bpm); its latest sets how rugged the ridges are. */
                     hr: List<Pair<Long, Float>> = emptyList(),
                     /** Rendered pictures this page would show, best first (see [Pictures]); the first the app has is drawn. */
                     pictures: List<String>? = null): Modifier {
    val c = HL.colors
    // Still pictures, each drawn once at a moment chosen to look settled: nothing redraws while scrolling.
    val clock = rememberSceneClock(false, still = 2.4f)
    val beats = (bpm ?: 62).coerceIn(35, 190)
    val look = rememberTodayLook()
    val daySky = LocalDaySky.current ?: look.sky
    val style = LocalSceneStyle.current ?: look.style
    val pinnedHour = LocalSceneHour.current
    val inset = WindowInsets.statusBars.getTop(androidx.compose.ui.platform.LocalDensity.current).toFloat()
    // A rendered picture for this page, when the page names one and the app has it.
    val picture = rememberScenePicture(pictures)
    return this.drawWithCache {
        val heartScene = look.heart
        val lined = (scene != Scene.DAY || daySky == DaySky.LINES) && !(scene == Scene.PULSE && heartScene != HeartScene.LINES)
        val drawn = if (lined && size.width >= 1f && size.height >= 1f) lineScene(scene, size.width, size.height, inset, focus) else null
        val lineStars = if (drawn != null && scene == Scene.NIGHT) sleepStars(size.width, size.height, inset) else emptyList()
        val contours = if (scene == Scene.TERRAIN) contourPaths(size.width, size.height, 24.dp.toPx()) else null
        val ridgeRange = if (scene == Scene.PULSE && !lined && size.width >= 1f) ridgeRange(inset, ridgeLevel(bpm ?: hr.lastOrNull()?.second?.toInt())) else null
        val stylizer = if (style == SceneStyle.SMOOTH || size.width < 1f || size.height < 1f) null else Stylizer(style, size, 1.dp.toPx())
        onDrawBehind {
            val t = clock.floatValue
            val drawScene: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = { if (drawn != null) when (scene) {
                Scene.DAY -> drawTodayLines(c, t, pinnedHour ?: LocalTime.now().let { it.hour + it.minute / 60f }, inset, drawn)
                Scene.NIGHT -> drawSleepLines(c, t, inset, drawn, lineStars)
                Scene.PULSE -> drawHeartLines(c, t, beats, inset, drawn)
                Scene.WATCH -> drawWatchLines(c, t, drawn, focus)
                else -> Unit
            } else when (scene) {
                Scene.DAY -> {
                    val hour = pinnedHour ?: LocalTime.now().let { it.hour + it.minute / 60f }
                    when (daySky) {
                        DaySky.CLASSIC -> drawDay(c, t, hour)
                        DaySky.HORIZON -> drawHorizonSky(c, hour, t)
                        DaySky.RADIANT -> drawRadiantSky(c, hour, t)
                        DaySky.CLOUDS -> drawCloudSky(c, hour, t)
                        DaySky.SEA -> drawCalmSea(c, hour, inset, readiness)
                        DaySky.LINES -> Unit
                    }
                }
                Scene.PULSE -> drawRidges(c, inset, ridgeRange!!)
                Scene.TERRAIN -> drawTerrain(c, t, contours!!)
                Scene.GLOW -> drawGlow(c, t, tint)
                else -> Unit
            } }
            if (picture != null) drawPicture(c, picture, inset + (if (scene == Scene.DAY) 214 else 250).dp.toPx(), focus.takeIf { scene == Scene.WATCH })
            else if (stylizer == null) drawScene() else stylizer.draw(this, c.paper, c.isDark, drawScene)
        }
    }
}

/**
 * A fine grain over the whole page, from a small tile drawn for Heartline (res/drawable-nodpi/grain.png), so the flat
 * colours read as paper rather than plastic. Off on OLED Black, whose page stays black with its pixels off.
 */
@Composable
fun Modifier.paperGrain(): Modifier {
    val c = HL.colors
    if (c.paper == Color.Black) return this.drawBehind { drawRect(c.paper) }
    val tile = androidx.compose.ui.graphics.ImageBitmap.imageResource(R.drawable.grain)
    val brush = remember(tile) { ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated)) }
    val alpha = if (c.isDark) 0.55f else 0.4f
    // Its own layer, so scrolling the page above doesn't redraw it.
    return this.graphicsLayer {}.drawBehind {
        drawRect(c.paper)
        drawRect(brush, alpha = alpha)
    }
}

/** How much a scene's colour shows against the page at its top: more on dark themes, where it glows. */
private fun Palette.strength(k: Float = 1f) = (if (isDark) 0.30f else 0.17f) * k

/** The sky: [top] at the top, fading into the page by the scene's bottom edge. */
private fun DrawScope.sky(top: Color) =
    drawRect(Brush.verticalGradient(0f to top, 0.5f to top.copy(alpha = top.alpha * 0.55f), 1f to Color.Transparent))

/** 1 at the top of the scene, 0 at its bottom: how much of a detail at [y] shows. */
private fun DrawScope.fall(y: Float) = (1f - y / size.height).coerceIn(0f, 1f).pow(1.3f)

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

// ---- Every other page ----

private fun DrawScope.drawGlow(c: Palette, t: Float, tint: Color) {
    val w = size.width; val h = size.height
    val tau = 2f * PI.toFloat()
    // Two glows wandering slowly on small loops: the page's colour at the upper left, a cooler one at the right.
    val a = Offset(w * (0.18f + 0.05f * sin(t * tau / 23f)), h * (0.12f + 0.05f * cos(t * tau / 29f)))
    val b = Offset(w * (0.86f + 0.04f * cos(t * tau / 31f)), h * (0.08f + 0.04f * sin(t * tau / 19f)))
    val second = if (tint == c.oxygen) c.stageLight else c.oxygen
    // Each radius stops short of the bottom edge, so no glow is cut off where the page begins.
    val ra = min(w * 0.75f, (h - a.y) * 0.98f); val rb = min(w * 0.6f, (h - b.y) * 0.98f)
    drawRect(Brush.verticalGradient(listOf(lerp(c.paper, tint, c.strength(0.45f)), Color.Transparent)))
    if (ra > 0) drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = c.strength(1.1f)), Color.Transparent), a, ra), ra, a)
    if (rb > 0) drawCircle(Brush.radialGradient(listOf(second.copy(alpha = c.strength(0.7f)), Color.Transparent), b, rb), rb, b)
}
