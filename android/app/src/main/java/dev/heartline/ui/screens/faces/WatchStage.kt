package dev.heartline.ui.screens.faces

import dev.heartline.ui.screens.Gutter
import dev.heartline.ui.screens.LocalFloatingBannerHeight
import dev.heartline.ui.screens.LocalStatusBarCovered
import dev.heartline.ui.screens.watch.BODY_CASE_R
import dev.heartline.ui.screens.watch.BODY_CX
import dev.heartline.ui.screens.watch.BODY_CY
import dev.heartline.ui.screens.watch.FACE_OF_CASE
import dev.heartline.ui.screens.watch.drawWatchBody
import dev.heartline.ui.screens.watch.rememberWatchBody
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.heartline.ui.Icons
import dev.heartline.ui.theme.HL
import kotlin.math.abs

/*
 * The watch shown on the Watch page, the Watch faces page and a face's edit page: the same real-size picture at the
 * same place on the screen under a header of one height, so moving between them only the things round it change.
 */

/** The header's height above the watch on all three pages. */
internal val WATCH_HEADER = 64.dp

/** The status bar's room (unless a banner covers it), then a header of [WATCH_HEADER] with the page's title. */
@Composable
internal fun WatchHeader(title: String, onBack: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    // On the Watch tab a running check's pill floats here: the title starts below it.
    val floating = LocalFloatingBannerHeight.current
    if (floating > 0.dp) Spacer(Modifier.height(floating + 10.dp))
    else if (!LocalStatusBarCovered.current) Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
    // On the Watch tab the title and the pill stand where the other tabs have theirs, in the same size.
    val tab = onBack == null
    Row(Modifier.fillMaxWidth().height(WATCH_HEADER).padding(top = if (tab) 6.dp else 0.dp, bottom = if (tab) 14.dp else 0.dp).padding(start = if (onBack != null) 6.dp else Gutter, end = Gutter),
        verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.back, contentDescription = "Back", tint = HL.colors.ink) }
        Text(title, style = if (tab) HL.type.title.copy(fontSize = 38.sp, lineHeight = 42.sp) else HL.type.title, color = HL.colors.ink, maxLines = 1, modifier = Modifier.weight(1f).semantics { heading() })
        trailing?.invoke()
    }
}

/** The GTR 2e's screen across: 1.39 in (35.3 mm, 454 px at 326 ppi). */
internal const val WATCH_SCREEN_INCHES = 1.39f
/** The face's share of the watch picture's width (its screen is 2 x case radius x face share of the case). */
internal const val FACE_OF_BODY = 2 * BODY_CASE_R * FACE_OF_CASE

/**
 * The watch's screen at its real size on this phone, from the display's own pixels per inch (the S24 Ultra says 508
 * across at 1440 px, 505 by its spec), so the preview matches the watch held next to it. A dpi far from the density
 * the system uses is taken as wrong (some phones report a made-up one) and the density is used instead.
 */
@Composable
internal fun realFaceSize(): Dp {
    val m = LocalContext.current.resources.displayMetrics
    val ppi = m.xdpi.takeIf { it > 0 && abs(it / m.densityDpi - 1) < 0.35f } ?: m.densityDpi.toFloat()
    return (WATCH_SCREEN_INCHES * ppi / m.density).dp
}

/** The whole watch picture's width when its screen is real size. */
@Composable
internal fun realWatchWidth(): Dp = realFaceSize() / FACE_OF_BODY

/**
 * The whole GTR 2e picture, as on the Watch page, at its real size, with [face] laid exactly over its screen: [face]
 * gets the modifier that sizes and places it. Without the picture (it is kept off the repository) the face alone,
 * still real size.
 */
@Composable
internal fun OnWatch(halo: Color, face: @Composable (Modifier) -> Unit) {
    val body = rememberWatchBody()
    val d = realFaceSize()
    if (body == null) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { face(Modifier.size(d)) }
        return
    }
    val w = d / FACE_OF_BODY
    val h = w * body.height.toFloat() / body.width
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(w, h)) {
            Canvas(Modifier.fillMaxSize()) {
                val center = Offset(BODY_CX * size.width, BODY_CY * size.height)
                val glow = size.width / 2
                drawCircle(Brush.radialGradient(listOf(halo.copy(alpha = 0.32f), halo.copy(alpha = 0.07f), Color.Transparent), center, glow), glow, center)
                drawWatchBody(body, center, BODY_CASE_R * size.width)
            }
            face(Modifier.offset(w * BODY_CX - d / 2, h * BODY_CY - d / 2).size(d))
        }
    }
}
