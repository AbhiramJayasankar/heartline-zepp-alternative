package dev.heartline.ui.components.faces

import dev.heartline.ui.components.charts.label
import dev.heartline.ui.components.scenes.rememberNow
import android.graphics.Bitmap
import android.graphics.Paint
import android.text.format.DateFormat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.service.faces.FaceDesign
import dev.heartline.service.faces.FaceDesigns
import dev.heartline.service.faces.FaceStyle
import dev.heartline.service.faces.FaceTemplate
import dev.heartline.service.faces.GlassFaces
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The watch's screen in its own pixels, the unit of every place on a face. */
private const val WATCH = 454f

/**
 * What a face's numbers show on the page: the phone's latest readings by [FaceComplications.valueKey] (heart, steps,
 * battery, calories, temp, day, weekday). A missing one falls back to the complication's sample.
 */
@Composable
fun rememberFaceValues(controller: HeartlineController): Map<String, String> {
    val liveHr by controller.liveHr.collectAsStateWithLifecycle()
    val lastHr by controller.lastHeartRate.collectAsStateWithLifecycle()
    val steps by controller.steps.collectAsStateWithLifecycle()
    val battery by controller.battery.collectAsStateWithLifecycle()
    val weather by controller.weather.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    return buildMap {
        (liveHr.bpm ?: lastHr)?.let { put("heart", "$it") }
        steps?.let { put("steps", "${it.steps}"); it.calories?.let { k -> put("calories", "$k") } }
        battery?.level?.let { put("battery", "$it") }
        weather.tempC?.let { put("temp", "$it") }
        put("day", "%02d".format(today.dayOfMonth))
        put("weekday", today.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).uppercase())
    }
}

/** The phone's own drawing of a face: the still picture for a design, rebuilt when the design changes. */
class PhoneFace(val template: FaceTemplate?, val still: Bitmap?, val cyber: FaceLayers?, val glass: GlassFaces.Art? = null, val live: GlassFaces.Live? = null)

/** Faces already drawn, by what they depend on: going back to a page shows its face at once instead of a stand-in. */
private val phoneFaces = object : LinkedHashMap<List<Any?>, PhoneFace>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<Any?>, PhoneFace>?) = size > 12
}

private fun FaceDesign.drawnBy(): List<Any?> = listOf(style, colours, glow, layout, palette, live, moves)

/** Loads what [design] needs to be drawn (off the main thread); keeps the last one while a new one is made. */
@Composable
fun rememberPhoneFace(design: FaceDesign): PhoneFace? {
    val context = LocalContext.current
    val key = design.drawnBy()
    val template by produceState<FaceTemplate?>(design.style.template?.let { FaceTemplate.cached(it) }, design.style) {
        value = design.style.template?.let { withContext(Dispatchers.Default) { FaceTemplate.load(context, it) } }
    }
    val face by produceState(synchronized(phoneFaces) { phoneFaces[key] }, template, key) {
        synchronized(phoneFaces) { phoneFaces[key] }?.let { value = it; return@produceState }
        // While a colour is dragged the design changes many times a second: wait a moment, so only the one it
        // settles on is drawn (a newer design cancels this wait)
        if (value != null) delay(40)
        val made = withContext(Dispatchers.Default) {
            if (design.style == FaceStyle.CYBER) PhoneFace(null, null, loadFaceLayers(context, "telemetry-${design.palette}"))
            else if (design.style == FaceStyle.GLASS && design.live) GlassFaces.loadLive(context, design.palette, design.moves)?.let { PhoneFace(null, null, null, live = it) }
            else if (design.style == FaceStyle.GLASS) GlassFaces.load(context, design.palette)?.let { PhoneFace(null, null, null, it) }
            else template?.let { PhoneFace(it, it.still(design), null) }
        } ?: return@produceState
        synchronized(phoneFaces) { phoneFaces[key] = made }
        value = made
    }
    return face
}

private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

/**
 * Draws [face] for [design] at [time] inside the circle of radius [radius] round [center]: the still picture, then
 * the numbers ([values]) and the time as the watch moves them. With [aod], the always-on screen instead.
 */
fun DrawScope.drawPhoneFace(face: PhoneFace, design: FaceDesign, time: LocalTime, center: Offset, radius: Float, values: Map<String, String>, use24h: Boolean, aod: Boolean = false) {
    face.cyber?.let { drawFaceLayers(it, time, center, radius, values, use24h); return }
    val glass = face.glass
    val live = face.live
    val t = face.template
    val still = face.still
    if (glass == null && live == null && (t == null || still == null)) return
    clipPath(Path().apply { addOval(Rect(center, radius)) }) {
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            nc.save()
            nc.translate(center.x - radius, center.y - radius)
            nc.scale(2 * radius / WATCH, 2 * radius / WATCH)
            if (live != null) nc.drawBitmap(live.at(time, use24h, aod, design.nightScene, design.nightDigits), 0f, 0f, bitmapPaint)
            else if (glass != null) nc.drawBitmap(glass.at(time, use24h), 0f, 0f, bitmapPaint)
            else if (aod) t!!.drawAod(nc, design, time, use24h)
            else { nc.drawBitmap(still!!, 0f, 0f, bitmapPaint); t!!.drawLive(nc, design, time, values, use24h) }
            nc.restore()
        }
    }
}

/** What a tap on the preview picks, in colour mode: a complication's place, the digits (or second hand), or the dashes. */
object FacePart {
    const val TOP = "dash:top"
    const val BOTTOM = "dash:bottom"
    const val DIGITS = "digits"
    fun isDashes(p: String?) = p == TOP || p == BOTTOM
}

/**
 * The part of [design] under (x, y), in the watch's pixels: a complication within its reach, else the digits' box
 * (analogue: the middle, the second hand's), else the dashes in the half it falls in.
 */
fun facePartAt(design: FaceDesign, template: FaceTemplate?, x: Float, y: Float): String {
    design.spots.filterKeys { it in design.layout.slots }.minByOrNull { (_, s) -> hypot(s.x - x, s.y - y) }
        ?.takeIf { (_, s) -> hypot(s.x - x, s.y - y) < 80f * s.z }?.let { return it.key }
    val box = template?.digitBox
    if (box != null) { if (x in box[0] - 8..box[2] + 8 && y in box[1] - 8..box[3] + 8) return FacePart.DIGITS }
    else if (design.style == FaceStyle.WEAVE_ANALOG && hypot(x - WATCH / 2, y - WATCH / 2) < 70f) return FacePart.DIGITS
    return if (y < WATCH / 2) FacePart.TOP else FacePart.BOTTOM
}

/**
 * A face as the watch will show it, round, with the time moving and the phone's readings in its numbers. With
 * [onTap], a tap gives where it fell in the watch's pixels; [selected] (a place, or a [FacePart]) is outlined,
 * breathing, so it reads as chosen. With [aod], the always-on screen.
 */
@Composable
fun FacePreview(
    design: FaceDesign,
    values: Map<String, String>,
    modifier: Modifier = Modifier,
    selected: String? = null,
    onTap: ((Float, Float) -> Unit)? = null,
    aod: Boolean = false,
    description: String = "${design.style.title} as it will look on the watch",
) {
    val context = LocalContext.current
    val face = rememberPhoneFace(design)
    val now by rememberNow()
    val use24h = DateFormat.is24HourFormat(context)
    // Only while something is picked: left running, it redrew every preview at the screen's full rate.
    val breathe = if (selected == null) null else rememberInfiniteTransition(label = "pick").animateFloat(0.35f, 1f,
        infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pick")
    val spots = if (aod) design.aodView().spots else design.spots
    val tap = if (onTap == null) Modifier else Modifier.pointerInput(onTap) {
        detectTapGestures { p ->
            val r = minOf(size.width, size.height) / 2f
            val k = WATCH / (2 * r)
            onTap((p.x - (size.width / 2f - r)) * k, (p.y - (size.height / 2f - r)) * k)
        }
    }
    Canvas(modifier.then(tap).semantics { contentDescription = description }) {
        val r = minOf(size.width, size.height) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(Color.Black, r, center)
        val f = face ?: return@Canvas
        val time = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalTime()
        drawPhoneFace(f, design, time, center, r, values, use24h, aod)
        val sel = selected ?: return@Canvas
        // the chosen part: a dashed outline a little outside its own shape
        val unit = 2 * r / WATCH
        fun at(x: Float, y: Float) = Offset(center.x - r + x * unit, center.y - r + y * unit)
        val stroke = Stroke(2.5f * unit * 1.6f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f * unit, 7f * unit)))
        val col = Color.White.copy(alpha = breathe?.value ?: 1f)
        when {
            sel == FacePart.TOP || sel == FacePart.BOTTOM -> {
                val rr = 214f * unit
                drawArc(col, if (sel == FacePart.TOP) 200f else 20f, 140f, false, Offset(center.x - rr, center.y - rr),
                    Size(2 * rr, 2 * rr), style = stroke)
            }
            sel == FacePart.DIGITS -> {
                val box = f.template?.digitBox
                if (box != null) {
                    val o = at(box[0] - 10, box[1] - 10)
                    drawRoundRect(col, o, Size((box[2] - box[0] + 20) * unit, (box[3] - box[1] + 20) * unit),
                        CornerRadius(24f * unit), style = stroke)
                } else drawCircle(col, 40f * unit, center, style = stroke)
            }
            else -> {
                val s = spots[sel] ?: return@Canvas
                val o = at(s.x, s.y)
                if (FaceDesigns.isPill(sel)) {
                    val w = (150f * s.z + 16f) * unit; val h = (40f * s.z + 16f) * unit
                    drawRoundRect(col, Offset(o.x - w / 2, o.y - h / 2), Size(w, h),
                        CornerRadius(h / 2), style = stroke)
                } else drawCircle(col, (64f * s.z + 9f) * unit, o, style = stroke)
            }
        }
    }
}
