package dev.heartline.ui.components.scenes

import dev.heartline.ui.components.paper
import android.graphics.Bitmap
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import dev.heartline.service.faces.BAYER
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/*
 * How the scenes behind the pages are drawn. SMOOTH is the plain drawing. The other two draw the same scene small and
 * then rebuild it from coarse pieces, like an old screen or a printout:
 *  - DITHER: 3 dp pixels, each colour stepped away from the page in small steps with an ordered (Bayer) pattern, so
 *    gradients become fine checks and stripes. Pure page colour stays exactly the page, so the scene still fades in.
 *  - ASCII: a grid of small characters, denser where the scene differs more from the page, each cell tinted with the
 *    scene's colour there.
 */
enum class SceneStyle { SMOOTH, DITHER, ASCII }

/** The style to draw scenes in when set (pictures); null uses the choice in Preferences. */
val LocalSceneStyle = compositionLocalOf<SceneStyle?> { null }

/** The 4×4 Bayer matrix, as thresholds from -0.5 to 0.5. */
private val thresholds = BAYER.map { (it + 0.5f) / 16f - 0.5f }.toFloatArray()

/** Characters from light to dense, 5 wide and 7 tall, drawn for this grid ('#' is a lit pixel). */
private val GLYPHS: List<BooleanArray> = listOf(
    listOf(".....", ".....", ".....", ".....", ".....", ".....", "....."), // space
    listOf(".....", ".....", ".....", ".....", ".....", "..#..", "....."), // .
    listOf(".....", ".....", "..#..", ".....", ".....", "..#..", "....."), // :
    listOf(".....", ".....", ".....", ".###.", ".....", ".....", "....."), // -
    listOf(".....", ".....", "#####", ".....", "#####", ".....", "....."), // =
    listOf(".....", "..#..", "..#..", "#####", "..#..", "..#..", "....."), // +
    listOf(".....", "#.#.#", ".###.", "#####", ".###.", "#.#.#", "....."), // *
    listOf(".#.#.", ".#.#.", "#####", ".#.#.", "#####", ".#.#.", ".#.#."), // #
    listOf("##..#", "##.#.", "..#..", ".#...", "#..##", "...##", "....."), // %
    listOf(".###.", "#...#", "#.###", "#.#.#", "#.###", "#....", ".###."), // @
).map { rows -> BooleanArray(35) { rows[it / 5][it % 5] == '#' } }

/**
 * The buffers for one stylised scene at one size: the scene drawn small (one pixel per cell), and the picture built
 * from it, which is drawn back at full size without smoothing so its pixels stay crisp.
 */
internal class Stylizer(private val style: SceneStyle, private val full: Size, dp: Float) {
    private val cellW = if (style == SceneStyle.ASCII) 6 * dp else 3 * dp
    private val cellH = if (style == SceneStyle.ASCII) 9 * dp else 3 * dp
    private val cols = ceil(full.width / cellW).toInt().coerceAtLeast(1)
    private val rows = ceil(full.height / cellH).toInt().coerceAtLeast(1)
    private val small = ImageBitmap(cols, rows)
    private val smallCanvas = Canvas(small)
    private val smallScope = CanvasDrawScope()
    private val samples = IntArray(cols * rows)
    // ASCII cells are 6 × 9 picture pixels: a 5 × 7 character with a pixel of space round it.
    private val outW = if (style == SceneStyle.ASCII) cols * 6 else cols
    private val outH = if (style == SceneStyle.ASCII) rows * 9 else rows
    private val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    private val outImage = out.asImageBitmap()
    private val outPixels = IntArray(outW * outH)

    fun draw(target: DrawScope, paper: Color, dark: Boolean, scene: DrawScope.() -> Unit) {
        smallScope.draw(target, target.layoutDirection, smallCanvas, full) {
            drawRect(paper)
            scale(1f / cellW, 1f / cellH, pivot = Offset.Zero) { scene() }
        }
        small.readPixels(samples)
        val p = paper.toArgb()
        if (style == SceneStyle.ASCII) ascii(p, dark) else dither(p)
        out.setPixels(outPixels, 0, outW, 0, 0, outW, outH)
        target.drawImage(outImage, IntOffset.Zero, IntSize(outW, outH), IntOffset.Zero,
            IntSize((cols * cellW).roundToInt(), (rows * cellH).roundToInt()), filterQuality = FilterQuality.None)
    }

    private fun dither(paper: Int) {
        val pr = paper shr 16 and 255; val pg = paper shr 8 and 255; val pb = paper and 255
        val step = 24f
        for (y in 0 until rows) for (x in 0 until cols) {
            val s = samples[y * cols + x]
            val t = thresholds[(y and 3) * 4 + (x and 3)]
            fun q(v: Int, base: Int): Int = (base + ((v - base) / step + t).roundToInt() * step).roundToInt().coerceIn(0, 255)
            outPixels[y * cols + x] = (255 shl 24) or (q(s shr 16 and 255, pr) shl 16) or (q(s shr 8 and 255, pg) shl 8) or q(s and 255, pb)
        }
    }

    private fun ascii(paper: Int, dark: Boolean) {
        val pr = paper shr 16 and 255; val pg = paper shr 8 and 255; val pb = paper and 255
        for (cy in 0 until rows) for (cx in 0 until cols) {
            val s = samples[cy * cols + cx]
            val r = s shr 16 and 255; val g = s shr 8 and 255; val b = s and 255
            // How far this cell is from the page picks the character; the cell keeps a soft wash of its colour.
            val d = (abs(r - pr) * 0.3f + abs(g - pg) * 0.45f + abs(b - pb) * 0.25f) / 255f
            val level = (d * (if (dark) 18f else 16f) + thresholds[(cy and 3) * 4 + (cx and 3)] * 0.6f).roundToInt().coerceIn(0, GLYPHS.size - 1)
            fun mix(base: Int, v: Int, k: Float) = (base + (v - base) * k).roundToInt().coerceIn(0, 255)
            val bg = (255 shl 24) or (mix(pr, r, 0.8f) shl 16) or (mix(pg, g, 0.8f) shl 8) or mix(pb, b, 0.8f)
            // Characters only a little stronger than the scene, so they read as texture and text on top stays clear.
            val fg = (255 shl 24) or (mix(pr, r, 1.2f) shl 16) or (mix(pg, g, 1.2f) shl 8) or mix(pb, b, 1.2f)
            val glyph = GLYPHS[level]
            for (gy in 0 until 9) {
                val row = (cy * 9 + gy) * outW + cx * 6
                for (gx in 0 until 6) {
                    val lit = gx in 0..4 && gy in 1..7 && glyph[(gy - 1) * 5 + gx]
                    outPixels[row + gx] = if (lit) fg else bg
                }
            }
        }
    }
}
