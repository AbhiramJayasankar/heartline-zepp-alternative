package dev.heartline.service.faces

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import dev.heartline.R
import dev.heartline.protocol.PICTURE_PIECES
import dev.heartline.protocol.PictureDigits
import dev.heartline.protocol.QuickLz
import dev.heartline.protocol.pictureFace
import dev.heartline.protocol.quantize
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Where the time goes on a picture. */
enum class PictureTime(val label: String) { NONE("No time"), TOP("At the top"), BOTTOM("At the bottom") }

/**
 * Which part of a picture fills the round screen: its point at ([cx], [cy]), as shares of its width and height, is in
 * the middle, and at [zoom] 1 its shorter side just reaches across.
 */
data class PictureCrop(val cx: Float = 0.5f, val cy: Float = 0.5f, val zoom: Float = 1f) {
    /** Screen pixels for one of the picture's, on a screen [size] across. */
    fun scale(w: Int, h: Int, size: Float) = zoom * size / min(w, h)

    /** Kept inside: no further out than the whole picture showing, and no gap at an edge the picture could fill. */
    fun within(w: Int, h: Int): PictureCrop {
        val z = zoom.coerceIn(min(w, h).toFloat() / max(w, h), 8f)
        fun side(c: Float, len: Int): Float { val half = min(w, h) / z / len / 2; return if (half >= 0.5f) 0.5f else c.coerceIn(half, 1 - half) }
        return PictureCrop(side(cx, w), side(cy, h), z)
    }
}

/**
 * Faces that are one picture: a photo, a piece of text or the phone's own screen. They share one place on the watch
 * ([ID]), so each replaces the one before.
 */
object PictureFaces {
    const val ID = 61031L
    const val TITLE = "Your picture"
    const val SIZE = 454
    /** The picture in the watch's own face list, which draws it as it is, from the top left, without fitting it. */
    private const val PREVIEW = 306
    private const val DIGIT_H = 46

    /** [picture] cut to the round screen, black outside it. */
    fun cut(picture: Bitmap, crop: PictureCrop): Bitmap {
        val c = crop.within(picture.width, picture.height)
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val src = picture.halveWhile { c.scale(width, height, SIZE.toFloat()) < 0.5f && min(width, height) > 2 }
        val left = c.scale(src.width, src.height, SIZE.toFloat())
        Canvas(out).apply {
            drawColor(Color.BLACK)
            clipPath(Path().apply { addCircle(SIZE / 2f, SIZE / 2f, SIZE / 2f, Path.Direction.CW) })
            drawBitmap(src, Matrix().apply { setTranslate(-c.cx * src.width, -c.cy * src.height); postScale(left, left); postTranslate(SIZE / 2f, SIZE / 2f) }, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
        return out
    }

    private fun timePaint(context: Context) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = runCatching { ResourcesCompat.getFont(context, R.font.display_700) }.getOrNull() ?: Typeface.DEFAULT_BOLD
        color = Color.WHITE; textAlign = Paint.Align.CENTER
        // Sized by its digits' height, so any font fills the same box.
        textSize = 100f; val b = Rect(); getTextBounds("0", 0, 1, b); textSize = 100f * (DIGIT_H - 6) / b.height()
    }

    /** The dark chip the time stands on, and where its two pairs of digits go. */
    private class TimePlace(paint: Paint, time: PictureTime) {
        val w = (0..9).maxOf { paint.measureText(it.toString()) }.toInt() + 2
        private val colon = w * 0.5f
        val y = if (time == PictureTime.TOP) 40 else SIZE - 40 - DIGIT_H
        val hour = ((SIZE - 4 * w - colon) / 2).toInt()
        val minute = (hour + 2 * w + colon).toInt()
        val chip = RectF(hour - 22f, y - 9f, minute + 2 * w + 22f, y + DIGIT_H + 9f)
        val colonX = (hour + 2 * w + minute) / 2f
    }

    /** Draws the time's chip and colon on [on]; [digits] adds the digits too, for a preview (the watch draws its own). */
    fun drawTime(context: Context, on: Canvas, time: PictureTime, digits: LocalTime? = null) {
        if (time == PictureTime.NONE) return
        val p = timePaint(context); val at = TimePlace(p, time)
        on.drawRoundRect(at.chip, at.chip.height() / 2, at.chip.height() / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB8000000.toInt() })
        for (dy in listOf(0.32f, 0.68f)) on.drawCircle(at.colonX, at.y + DIGIT_H * dy, 3.6f, p)
        digits?.let { t ->
            for ((x, n) in listOf(at.hour to t.hour, at.minute to t.minute)) for ((k, ch) in "%02d".format(n).withIndex())
                on.drawText(ch.toString(), x + at.w * (k + 0.5f), at.y + DIGIT_H - 3f, p)
        }
    }

    /**
     * The face file for [cut] (from [cut] or [text]), compressed as the watch wants it. A screen goes with 64 colours: 32 put
     * bands in its gradients and saved a tenth of a second (photo of the watch, 2026-12-24).
     */
    fun build(context: Context, cut: Bitmap, time: PictureTime = PictureTime.NONE, photo: Boolean = true, colours: Int = if (photo) 256 else 64, pieces: Int = PICTURE_PIECES): ByteArray {
        val ground = cut.copy(Bitmap.Config.ARGB_8888, true)
        drawTime(context, Canvas(ground), time)
        val shown = ground.copy(Bitmap.Config.ARGB_8888, true).also { drawTime(context, Canvas(it), time, LocalTime.of(10, 8)) }
        val digits = if (time == PictureTime.NONE) null else timePaint(context).let { p ->
            val at = TimePlace(p, time)
            PictureDigits((0..9).map { d ->
                val b = Bitmap.createBitmap(at.w, DIGIT_H, Bitmap.Config.ARGB_8888)
                Canvas(b).drawText(d.toString(), at.w / 2f, DIGIT_H - 3f, p)
                pixels(b)
            }, at.w, DIGIT_H, at.hour, at.minute, at.y)
        }
        // The phone's screen goes without: it is gone again in seconds, and the watch saves it a second sooner.
        val listed = if (!photo) null else quantize(pixels(Bitmap.createScaledBitmap(shown, PREVIEW, PREVIEW, true)), PREVIEW, PREVIEW, true, colours)
        return QuickLz.compressFace(smallest = true, face = pictureFace(ID, quantize(pixels(ground), SIZE, SIZE, photo, colours), listed, digits, pieces))
    }

    fun pixels(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    /** Whether two screens differ enough to be worth sending: a clock's minute or a blinking cursor alone is not. */
    fun changed(a: IntArray?, b: IntArray): Boolean {
        if (a == null || a.size != b.size) return true
        val n = b.indices.count { i -> (0..16 step 8).any { s -> abs((a[i] shr s and 255) - (b[i] shr s and 255)) > 24 } }
        return n > b.size / 400
    }

    /** [text] as a picture: white on black, as large as fits the round screen. Null when it is too long to read there. */
    fun text(context: Context, text: String): Bitmap? {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = runCatching { ResourcesCompat.getFont(context, R.font.text_600) }.getOrNull() ?: Typeface.DEFAULT_BOLD
        }
        val r = SIZE / 2f - 16
        for (size in 84 downTo 24 step 2) {
            paint.textSize = size.toFloat()
            for (width in listOf(400, 370, 340, 300, 260)) {
                val l = StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setIncludePad(false).setLineSpacing(0f, 1.08f).build()
                if (l.height > 2 * r) continue
                val top = -l.height / 2f
                val fits = (0 until l.lineCount).all { i ->
                    val y = max(abs(top + l.getLineTop(i)), abs(top + l.getLineBottom(i)))
                    y < r && l.getLineWidth(i) / 2 <= sqrt(r * r - y * y)
                }
                // A word cut in two is worse than smaller letters.
                val whole = (0 until l.lineCount - 1).all { i -> val e = l.getLineEnd(i); text[e - 1].isWhitespace() || !text[e - 1].isLetterOrDigit() || !text[e].isLetterOrDigit() }
                if (!fits || (!whole && size > 24)) continue
                return Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also { b ->
                    Canvas(b).apply { drawColor(Color.BLACK); translate(SIZE / 2f - width / 2f, SIZE / 2f - l.height / 2f); l.draw(this) }
                }
            }
        }
        return null
    }
}

// A single filtering pass skips pixels and breaks up small text.
internal inline fun Bitmap.halveWhile(large: Bitmap.() -> Boolean): Bitmap {
    var b = this
    while (b.large()) b = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
    return b
}
