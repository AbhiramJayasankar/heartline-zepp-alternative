package dev.heartline.ui.components.faces

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.time.LocalTime
import kotlin.math.roundToInt
import org.json.JSONObject

/** A live number on a face: what it shows, where (x and baseline, in the face's own pixels) and how. */
data class FaceText(val value: String, val x: Float, val baseline: Float, val size: Float, val colour: Color)

/**
 * One of Heartline's own faces in layers (`assets/faces/live/<file>/`, written by `watchfaces/build.py`): the dial
 * with its discs and icons, then either three hands drawn at 12 o'clock on the whole dial, or the digits 0-9 and
 * where the hours and minutes rows start. [size] is the watch's screen in pixels (454), the unit of every position.
 */
class FaceLayers(
    val analog: Boolean,
    val size: Int,
    val dial: ImageBitmap,
    val layers: Map<String, ImageBitmap>,
    val rows: List<Pair<Int, Int>>,
    val step: Int,
    val texts: List<FaceText>,
    /** The face's main colour, for the glow behind the watch on the Watch page. */
    val accent: Color?,
)

/** Reads a face's layers from the app's assets; null when the face has none or they can't be read. */
fun loadFaceLayers(context: Context, file: String): FaceLayers? = runCatching {
    val dir = "faces/live/$file"
    fun image(name: String) = context.assets.open("$dir/$name").use { BitmapFactory.decodeStream(it) }.asImageBitmap()
    val spec = JSONObject(context.assets.open("$dir/face.json").bufferedReader().use { it.readText() })
    val analog = spec.getString("kind") == "analog"
    val texts = spec.optJSONArray("texts")?.let { a ->
        (0 until a.length()).map { i ->
            val t = a.getJSONObject(i)
            FaceText(t.getString("value"), t.getDouble("x").toFloat(), t.getDouble("baseline").toFloat(), t.getDouble("size").toFloat(),
                Color(android.graphics.Color.parseColor(t.getString("colour"))))
        }
    }.orEmpty()
    val rows = spec.optJSONArray("rows")?.let { a -> (0 until a.length()).map { a.getJSONArray(it).let { r -> r.getInt(0) to r.getInt(1) } } }.orEmpty()
    FaceLayers(
        analog = analog,
        size = spec.getInt("size"),
        dial = image("dial.jpg"),
        layers = (if (analog) listOf("hour", "minute", "second") else (0..9).map { "$it" }).associateWith { image("$it.png") },
        rows = rows,
        step = spec.optInt("step"),
        texts = texts,
        accent = spec.optString("accent").takeIf { it.startsWith("#") }?.let { Color(android.graphics.Color.parseColor(it)) },
    )
}.getOrNull()

private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL) }

/**
 * Draws [face] as the watch shows it at [time], in the circle of radius [radius] around [center]. [values] fills the
 * live numbers by name (heart, steps, battery, day); a missing one is left blank, as the watch does before it knows.
 */
fun DrawScope.drawFaceLayers(face: FaceLayers, time: LocalTime, center: Offset, radius: Float, values: Map<String, String>, use24h: Boolean) {
    val d = 2 * radius
    val origin = Offset(center.x - radius, center.y - radius)
    val unit = d / face.size  // screen pixels per watch pixel
    val layerScale = face.dial.width.toFloat() / face.size  // the layers are stored smaller than the watch's screen
    fun place(x: Float, y: Float) = IntOffset((origin.x + x * unit).roundToInt(), (origin.y + y * unit).roundToInt())
    // A layer that covers the whole screen (the dial, the hands) goes at its exact fractional place: rounded to whole
    // pixels, the dial's ticks sat up to 3/4 px off the circle around [center] that the Watch page's bezel uses.
    fun whole(img: ImageBitmap) = withTransform({ translate(origin.x, origin.y); scale(d / img.width, d / img.height, Offset.Zero) }) {
        drawImage(img, IntOffset.Zero, IntSize(img.width, img.height), IntOffset.Zero, IntSize(img.width, img.height))
    }
    clipPath(Path().apply { addOval(Rect(center, radius)) }) {
        whole(face.dial)
        for (t in face.texts) {
            val text = values[t.value] ?: continue
            facePaint.textSize = t.size * unit
            facePaint.color = t.colour.toArgb()
            drawContext.canvas.nativeCanvas.drawText(text, origin.x + t.x * unit, origin.y + t.baseline * unit, facePaint)
        }
        if (face.analog) {
            val hands = listOf(
                "hour" to (time.hour % 12 + time.minute / 60f) * 30f,
                "minute" to (time.minute + time.second / 60f) * 6f,
                "second" to time.second * 6f,
            )
            for ((key, angle) in hands) {
                val img = face.layers[key] ?: continue
                rotate(angle, center) { whole(img) }
            }
        } else {
            val hour = if (use24h) time.hour else (time.hour + 11) % 12 + 1
            face.rows.zip(listOf(hour, time.minute)).forEach { (row, value) ->
                "%02d".format(value).forEachIndexed { k, ch ->
                    val img = face.layers["$ch"] ?: return@forEachIndexed
                    val w = img.width / layerScale; val h = img.height / layerScale
                    drawImage(img, dstOffset = place(row.first + k * face.step.toFloat(), row.second.toFloat()),
                        dstSize = IntSize((w * unit).roundToInt(), (h * unit).roundToInt()))
                }
            }
        }
    }
}
