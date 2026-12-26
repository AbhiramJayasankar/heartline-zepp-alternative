package dev.heartline.service.faces

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import dev.heartline.protocol.FaceContainer
import dev.heartline.protocol.FaceParams
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import org.json.JSONObject

/** How a complication is drawn. */
enum class ComplicationStyle(val label: String, /** The name on the edit page's toggle. */ val short: String) {
    /** A dark circle glowing at its edge, the icon over the number (or a large icon alone). */
    GLOW("Glow circle", "Glow"),
    /** A ring open at the bottom with a dot in a gap of its own, the icon in the opening. */
    DOT_RING("Ring with a dot", "Dot"),
    /** A ring open at the bottom that the watch fills as the value grows, the icon in the opening. */
    FILL_RING("Fill ring", "Ring"),
    /** A wide chip: an icon in a dot, then the number. */
    PILL("Pill", "Pill"),
}

/**
 * A complication Heartline can put in a face: a live number the watch keeps up to date itself, a fixed picture, or
 * the date. Nothing here is drawn in from the phone's data, so the face never needs sending again to stay current.
 *
 * [type] is the watch's data type (watchfaces/build.py; 6, 9 and 11 from watchface-js UIHH_GT2). [sample] is what
 * the page's preview shows. [maxDigits] is the longest value: the watch centres a number inside a box that wide
 * (photos of the watch, 2026-12-10), so the box is set from it. [point], [delimiter], [minus] and [suffix] are the
 * extra pictures a value can need. The temperature's box is three digits: with two, "18°" sat ~9 px right of the
 * middle (photo of the watch, 2026-12-11).
 */
data class ComplicationKind(
    val id: String,
    val name: String,
    val icon: String?,
    val type: Int?,
    val sample: String,
    val maxDigits: Int,
    val styles: List<ComplicationStyle>,
    val point: Boolean = false,
    val delimiter: Boolean = false,
    val minus: Boolean = false,
    val suffix: String? = null,
    val date: Boolean = false,
    val group: String,
)

/** One place filled: what, how, in which colour (the number's and icon's; the rings and glow are shaded from it). */
data class Complication(val kind: String, val style: ComplicationStyle, val colour: Int)

/** What fills each place of a face; a place missing from [slots] is empty. */
data class FaceLayout(val slots: Map<String, Complication>, /** Numbers without "%" and "bpm" after them, as a tappable face shows them. */ val bare: Boolean = false) {
    fun encode(): String = JSONObject().apply {
        slots.forEach { (slot, c) -> put(slot, JSONObject().put("kind", c.kind).put("style", c.style.name).put("colour", hex(c.colour))) }
    }.toString()

    fun with(slot: String, c: Complication?): FaceLayout = FaceLayout(if (c == null) slots - slot else slots + (slot to c))

    companion object {
        fun decode(s: String?): FaceLayout? = s?.let {
            runCatching {
                val o = JSONObject(it)
                FaceLayout(o.keys().asSequence().mapNotNull { slot ->
                    val c = o.getJSONObject(slot)
                    val kind = FaceComplications.kind(c.getString("kind")) ?: return@mapNotNull null
                    val style = runCatching { ComplicationStyle.valueOf(c.getString("style")) }.getOrNull()?.takeIf { s -> s in kind.styles } ?: kind.styles.first()
                    slot to Complication(kind.id, style, FaceColours.parse(c.getString("colour")))
                }.toMap())
            }.getOrNull()
        }
    }
}

/** Where a complication sits on the face: its middle, in the watch's pixels, and its size (1: the Ripple sheet's). */
data class Spot(val x: Float, val y: Float, val z: Float = 1f)

/** The masks the face templates share for complications (`faces/custom/parts/`, written by export_parts). */
class ComplicationParts(
    val scale: Float,
    private val icons: Bitmap,
    private val iconNames: List<String>,
    private val iconCell: Int,
    private val glyphs: Map<Int, Glyphs>,
    private val words: Map<Int, Words>,
) {
    /** One size of number: ten equal digit cells, then the extras (".", ":", "-", "°", "%", "bpm"). */
    class Glyphs(val strip: Bitmap, val h: Int, val base: Int, val digitW: Int, val extras: Map<String, Pair<Int, Int>>) {
        fun digit(d: Int): Bitmap = Bitmap.createBitmap(strip, d * digitW, 0, digitW, h)
        fun extra(s: String): Bitmap = extras.getValue(s).let { (x, w) -> Bitmap.createBitmap(strip, x, 0, w, h) }
        fun width(s: String) = if (s.length == 1 && s[0].isDigit()) digitW else extras.getValue(s).second
    }

    /** One size of weekday: MON to SUN in equal cells. */
    class Words(val strip: Bitmap, val w: Int, val base: Int) {
        fun word(k: Int): Bitmap = Bitmap.createBitmap(strip, k * w, 0, w, strip.height)
    }

    fun glyphs(size: Int): Glyphs = glyphs[size] ?: glyphs.minBy { abs(it.key - size) }.value
    fun words(size: Int): Words = words[size] ?: words.minBy { abs(it.key - size) }.value

    /** The icon [name], white, [size] px: scaled down in halves first so its edges stay smooth. */
    fun icon(name: String, size: Int): Bitmap? {
        val k = iconNames.indexOf(name).takeIf { it >= 0 } ?: return null
        val b = Bitmap.createBitmap(icons, (k % 6) * iconCell, (k / 6) * iconCell, iconCell, iconCell)
            .halveWhile { width / 2 >= size }
        return Bitmap.createScaledBitmap(b, size, size, true)
    }

    companion object {
        fun load(spec: JSONObject, bitmap: (String) -> Bitmap): ComplicationParts {
            val nums = spec.getJSONObject("numbers")
            val glyphs = nums.keys().asSequence().associate { k ->
                val m = nums.getJSONObject(k)
                val ex = m.getJSONObject("extras")
                k.toInt() to Glyphs(bitmap("glyphs-$k.png"), m.getInt("h"), m.getInt("base"), m.getInt("digitW"),
                    ex.keys().asSequence().associateWith { e -> ex.getJSONArray(e).let { it.getInt(0) to it.getInt(1) } })
            }
            val words = spec.optJSONObject("weekdaySizes")?.let { o ->
                o.keys().asSequence().associate { k -> o.getJSONObject(k).let { m -> k.toInt() to Words(bitmap("weekdays-$k.png"), m.getInt("w"), m.getInt("base")) } }
            } ?: spec.getJSONObject("weekdays").let { m -> mapOf(25 to Words(bitmap("weekdays.png"), m.getInt("w"), m.getInt("base"))) }
            val names = spec.getJSONArray("icons").let { a -> (0 until a.length()).map { a.getString(it) } }
            return ComplicationParts(spec.getDouble("scale").toFloat(), bitmap("icons.png"), names, spec.getInt("iconCell"), glyphs, words)
        }
    }
}

/**
 * Draws complications into a face and writes the watch's live fields for them. The shapes and sizes are those of
 * `tools/complications.local.html` (its rings, glow circles and pills at the Ripple scale, 1.04), so what the sheet
 * shows is what the watch shows.
 */
object FaceComplications {
    private val ARCS = listOf(ComplicationStyle.GLOW, ComplicationStyle.DOT_RING)
    private val ALL = listOf(ComplicationStyle.FILL_RING, ComplicationStyle.DOT_RING, ComplicationStyle.GLOW)
    private val ONLY_GLOW = listOf(ComplicationStyle.GLOW)
    private const val LIVE = "Live from the watch"
    private const val PICTURE = "Pictures"
    private const val PILLS = "Pills"

    val KINDS = listOf(
        ComplicationKind("hr", "Heart rate", "heart", 4, "72", 3, ALL, group = LIVE),
        ComplicationKind("steps", "Steps", "steps", 2, "6420", 5, ALL, group = LIVE),
        ComplicationKind("battery", "Battery", "battery", 1, "64", 3, ALL, suffix = "%", group = LIVE),
        ComplicationKind("calories", "Calories", "flame", 3, "412", 4, ARCS, group = LIVE),
        ComplicationKind("temp", "Temperature", "cloud", 8, "28", 3, ARCS, minus = true, suffix = "°", group = LIVE),
        ComplicationKind("humidity", "Humidity", "drop", 11, "68", 3, ARCS, suffix = "%", group = LIVE),
        ComplicationKind("uv", "UV index", "sun", 9, "6", 2, ARCS, group = LIVE),
        ComplicationKind("sunset", "Sunrise and sunset", "sunrise", 12, "18:21", 4, ARCS, delimiter = true, group = LIVE),
        ComplicationKind("distance", "Distance", "route", 6, "4.2", 3, ARCS, point = true, group = LIVE),
        ComplicationKind("stress", "Stress", "stress", 16, "34", 3, ALL, group = LIVE),
        ComplicationKind("pai", "PAI", "pai", 5, "57", 3, ALL, group = LIVE),
        ComplicationKind("date", "Weekday and date", null, null, "10", 2, ONLY_GLOW, date = true, group = LIVE),
        ComplicationKind("steps-pill", "Steps", "steps", 2, "6420", 5, listOf(ComplicationStyle.PILL), group = PILLS),
        ComplicationKind("hr-pill", "Heart rate", "heart", 4, "72", 3, listOf(ComplicationStyle.PILL), suffix = "bpm", group = PILLS),
        ComplicationKind("battery-pill", "Battery", "battery", 1, "64", 3, listOf(ComplicationStyle.PILL), suffix = "%", group = PILLS),
        ComplicationKind("calories-pill", "Calories", "flame", 3, "412", 4, listOf(ComplicationStyle.PILL), group = PILLS),
        ComplicationKind("temp-pill", "Temperature", "cloud", 8, "28", 3, listOf(ComplicationStyle.PILL), minus = true, suffix = "°", group = PILLS),
        ComplicationKind("humidity-pill", "Humidity", "drop", 11, "68", 3, listOf(ComplicationStyle.PILL), suffix = "%", group = PILLS),
        ComplicationKind("uv-pill", "UV index", "sun", 9, "6", 2, listOf(ComplicationStyle.PILL), group = PILLS),
        ComplicationKind("sunset-pill", "Sunrise and sunset", "sunrise", 12, "18:21", 4, listOf(ComplicationStyle.PILL), delimiter = true, group = PILLS),
        ComplicationKind("distance-pill", "Distance", "route", 6, "4.2", 3, listOf(ComplicationStyle.PILL), point = true, group = PILLS),
        ComplicationKind("stress-pill", "Stress", "stress", 16, "34", 3, listOf(ComplicationStyle.PILL), group = PILLS),
        ComplicationKind("pai-pill", "PAI", "pai", 5, "57", 3, listOf(ComplicationStyle.PILL), group = PILLS),
        ComplicationKind("heart", "Heart", "heart", null, "", 0, ONLY_GLOW, group = PICTURE),
        ComplicationKind("sparkle", "Sparkle", "sparkle", null, "", 0, ONLY_GLOW, group = PICTURE),
        ComplicationKind("moon", "Moon", "moon", null, "", 0, ONLY_GLOW, group = PICTURE),
        ComplicationKind("run", "Runner", "run", null, "", 0, ONLY_GLOW, group = PICTURE),
        ComplicationKind("timer", "Timer", "hourglass", null, "", 0, ONLY_GLOW, group = PICTURE),
        ComplicationKind("calendar", "Calendar", "cal", null, "", 0, ONLY_GLOW, group = PICTURE),
    )
    val GROUPS = listOf(LIVE, PILLS, PICTURE)

    fun kind(id: String): ComplicationKind? = KINDS.firstOrNull { it.id == id }

    /** Ripple rose's own complications: its rose pink (the sheet's text colour) on heart rate and steps rings. */
    const val ROSE = 0xFFF6B2E8.toInt()
    val DEFAULT = FaceLayout(mapOf(
        "left" to Complication("hr", ComplicationStyle.FILL_RING, ROSE),
        "right" to Complication("steps", ComplicationStyle.FILL_RING, ROSE),
    ))

    /** The shades of one complication, from its colour (the rose ones come back to within a few levels). */
    class Shades(colour: Int) {
        val main = colour or (0xFF shl 24)
        val fill = main
        private val hsv = FloatArray(3).also { Color.colorToHSV(main, it) }
        // A quarter of the way to a grey as bright as the colour, so a dark colour's icon doesn't turn pale.
        val icon = mix(main, Color.HSVToColor(floatArrayOf(0f, 0f, hsv[2])), 0.25f)
        /** Below half brightness the rings and edges dim with the colour, or they would outshine what they surround. */
        private val dim = (hsv[2] / 0.5f).coerceAtMost(1f)
        private val tinted = hsv[1] > 0.08f
        val track = Color.HSVToColor(floatArrayOf(hsv[0], if (tinted) 0.96f else 0f, 0.38f * dim))
        val mid = Color.HSVToColor(floatArrayOf(hsv[0], if (tinted) 0.9f else 0f, 0.06f))
        val edge = Color.HSVToColor(floatArrayOf(hsv[0], if (tinted) 0.48f else 0f, 0.44f * dim))
        val rim = Color.HSVToColor(floatArrayOf(hsv[0], if (tinted) 0.45f else 0f, 0.5f * dim))

        private fun mix(a: Int, b: Int, t: Float): Int = Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * t).roundToInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * t).roundToInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).roundToInt())
    }

    /** Where a complication's number sits: its middle, its baseline and its size. */
    private data class NumberPlace(val mid: Float, val baseline: Float, val size: Int)

    /** A size times [z], rounded half to even, as the face builder does (16.5 is 16: the glyphs come in 16 and 18). */
    private fun sized(base: Int, z: Float) = Math.rint((base * z).toDouble()).toInt()

    private fun numberPlace(k: ComplicationKind, style: ComplicationStyle, at: Spot): NumberPlace {
        val z = at.z
        return when (style) {
            ComplicationStyle.PILL -> NumberPlace(at.x + 14f * z, at.y + 9f * z, sized(24, z))
            ComplicationStyle.GLOW -> NumberPlace(at.x, at.y + 27f * z, sized(27, z))
            else -> sized(if (k.sample.length > 4) 22 else 27, z).let { size -> NumberPlace(at.x, at.y + 0.3f * size, size) }
        }
    }

    /**
     * The outline each complication covers, in the watch's pixels, for the dashes' shadows: circles as (x, y, r),
     * pills as (x0, y0, x1, y1, radius). As design_shape in rebuild_swirl.local.py.
     */
    fun shapes(layout: FaceLayout, spots: Map<String, Spot>, scale: Float): List<FloatArray> = layout.slots.mapNotNull { (slot, c) ->
        val at = spots[slot] ?: return@mapNotNull null
        val z = at.z
        when (c.style) {
            ComplicationStyle.PILL -> floatArrayOf(at.x - 75 * z, at.y - 20 * z, at.x + 75 * z, at.y + 20 * z, 20 * z)
            ComplicationStyle.FILL_RING -> floatArrayOf(at.x, at.y, (52.5f + 8.5f) * scale * z)
            ComplicationStyle.DOT_RING -> floatArrayOf(at.x, at.y, (52.5f + 4.25f) * scale * z)
            ComplicationStyle.GLOW -> floatArrayOf(at.x, at.y, 54.5f * scale * z)
        }
    }

    // One per thread: faces are built off the main thread while the page draws numbers on it, and a shared paint's
    // colour or stroke could change under the other
    private val paints = ThreadLocal.withInitial { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    private val paint: Paint get() = paints.get()!!

    /**
     * One complication drawn on its own, as on the face, for the page's picker: [kind] in [style] and [colour], on
     * black, [w] by [h] watch pixels (a pill spans the width).
     */
    fun tile(kind: String, style: ComplicationStyle, colour: Int, parts: ComplicationParts, values: Map<String, String> = emptyMap(), w: Int = 150, h: Int = w): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val z = if (style == ComplicationStyle.PILL) (w - 8f) / 150f else 1f
        val spot = mapOf("tile" to Spot(w / 2f, h / 2f, z))
        draw(Canvas(b), FaceLayout(mapOf("tile" to Complication(kind, style, colour))), spot, parts, true, values)
        return b
    }
    private fun tinted(colour: Int) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { colorFilter = PorterDuffColorFilter(colour, PorterDuff.Mode.SRC_IN) }

    /** The key a complication's live value goes by in [draw]'s values (heart, steps, battery, temp, ...). */
    fun valueKey(k: ComplicationKind): String = when (val id = k.id.removeSuffix("-pill")) { "hr" -> "heart"; else -> id }

    /**
     * Draws what the face file keeps still: circles, rings' tracks, icons, pills. With [samples] it also draws the
     * numbers, as the watch will show them: [values] by [valueKey] when given (the date as "day" and "weekday",
     * MON..SUN), else each kind's sample. On the watch they are live fields.
     */
    fun draw(canvas: Canvas, layout: FaceLayout, spots: Map<String, Spot>, parts: ComplicationParts, samples: Boolean, values: Map<String, String> = emptyMap()) {
        drawStill(canvas, layout, spots, parts)
        if (samples) drawNumbers(canvas, layout, spots, parts, values)
    }

    /** [open]: places whose icon is left out, as the watch draws the chosen one's itself ([addSlots]). */
    fun drawStill(canvas: Canvas, layout: FaceLayout, spots: Map<String, Spot>, parts: ComplicationParts, open: Set<String> = emptySet()) {
        val s = parts.scale
        for ((slot, c) in layout.slots) {
            val k = kind(c.kind) ?: continue
            val at = spots[slot] ?: continue
            val z = at.z
            val cx = at.x; val cy = at.y
            val sh = Shades(c.colour)
            fun icon(name: String?, x: Float, y: Float, size: Int, colour: Int) {
                if (slot in open) return
                val b = name?.let { parts.icon(it, size) } ?: return
                canvas.drawBitmap(b, x - size / 2f, y - size / 2f, tinted(colour))
            }
            when (c.style) {
                ComplicationStyle.FILL_RING -> {
                    val r = 52.5f * s * z; val w = 8.5f * s * z
                    paint.style = Paint.Style.FILL; paint.color = Color.BLACK; paint.shader = null
                    canvas.drawCircle(cx, cy, r + w, paint)
                    stroke(w, sh.track)
                    canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), -230f, 280f, false, paint)
                    icon(k.icon, cx, cy + 44f * z, sized(30, z), sh.icon)
                }
                ComplicationStyle.DOT_RING -> {
                    val r = 52.5f * s * z; val w = 8.5f * s * z
                    stroke(w, sh.track)
                    val box = RectF(cx - r, cy - r, cx + r, cy + r)
                    // the sheet's gauge: angles counter-clockwise from 3 o'clock, gaps at -113..-63 and 27..47
                    for ((a0, a1) in listOf(-63f to 27f, 47f to 247f)) canvas.drawArc(box, -a1, a1 - a0, false, paint)
                    paint.style = Paint.Style.FILL; paint.color = sh.fill
                    val d = Math.toRadians(37.0)
                    canvas.drawCircle((cx + r * cos(d)).toFloat(), (cy - r * sin(d)).toFloat(), 5.2f * s * z, paint)
                    icon(k.icon, cx, cy + 44f * z, sized(30, z), sh.icon)
                }
                ComplicationStyle.GLOW -> {
                    glow(canvas, cx, cy, 54.5f * s * z, sh)
                    when {
                        k.date -> Unit   // the weekday is a live field too
                        k.type == null -> icon(k.icon, cx, cy, sized(54, z), sh.icon)
                        else -> icon(k.icon, cx, cy - 19f * z, sized(30, z), sh.icon)
                    }
                }
                ComplicationStyle.PILL -> {
                    val w = 150f * z; val h = 40f * z
                    val rect = RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
                    paint.shader = null; paint.style = Paint.Style.FILL; paint.color = sh.mid
                    canvas.drawRoundRect(rect, h / 2, h / 2, paint)
                    stroke(2f * z.coerceAtLeast(0.75f), sh.edge); canvas.drawRoundRect(rect, h / 2, h / 2, paint)
                    paint.style = Paint.Style.FILL; paint.color = sh.fill
                    canvas.drawCircle(cx - w / 2 + 20 * z, cy, 14f * z, paint)
                    icon(k.icon, cx - w / 2 + 20 * z, cy, sized(18, z), sh.mid)
                }
            }
        }
    }

    private val WEEKDAYS = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")

    /** The parts the watch keeps live: numbers, a fill ring's fill, the date. */
    fun drawNumbers(canvas: Canvas, layout: FaceLayout, spots: Map<String, Spot>, parts: ComplicationParts, values: Map<String, String> = emptyMap()) {
        val s = parts.scale
        for ((slot, c) in layout.slots) {
            val k = kind(c.kind) ?: continue
            val at = spots[slot] ?: continue
            val z = at.z
            val sh = Shades(c.colour)
            if (k.date) {
                val words = parts.words(sized(25, z))
                val day = WEEKDAYS.indexOf(values["weekday"]).takeIf { it >= 0 } ?: 3   // THU
                canvas.drawBitmap(words.word(day), at.x - words.w / 2f, at.y - 6f * z - words.base, tinted(sh.icon))
                val p = numberPlace(k, c.style, at)
                drawNumber(canvas, parts.glyphs(p.size), values["day"] ?: k.sample, p.mid, p.baseline, sh.main)
                continue
            }
            if (k.type == null) continue
            val value = values[valueKey(k)] ?: k.sample
            if (c.style == ComplicationStyle.FILL_RING) {   // the watch's own fill, as far as the value goes
                val r = 52.5f * s * z
                stroke(8.5f * s * z, sh.fill)
                val share = (value.filter { it.isDigit() }.toFloatOrNull() ?: 0f) / fillFull(k)
                canvas.drawArc(RectF(at.x - r, at.y - r, at.x + r, at.y + r), -230f, 280f * share.coerceIn(0.02f, 1f), false, paint)
            }
            val p = numberPlace(k, c.style, at)
            drawNumber(canvas, parts.glyphs(p.size), value + (k.suffix?.takeIf { !layout.bare || it == "°" } ?: ""), p.mid, p.baseline, sh.main)
        }
    }

    /** The value a fill ring reads as full, for the page's drawing of it (the watch's own scale is its business). */
    private fun fillFull(k: ComplicationKind) = when (valueKey(k)) { "steps" -> 8000f; "heart" -> 200f; "calories" -> 600f; else -> 100f }

    private fun stroke(width: Float, colour: Int) {
        paint.shader = null; paint.style = Paint.Style.STROKE; paint.strokeWidth = width; paint.strokeCap = Paint.Cap.ROUND; paint.color = colour
    }

    private fun glow(canvas: Canvas, cx: Float, cy: Float, r: Float, sh: Shades) {
        val g = Paint(Paint.ANTI_ALIAS_FLAG)
        g.shader = RadialGradient(cx, cy, r, intArrayOf(sh.mid, sh.mid, sh.edge, sh.rim), floatArrayOf(0f, 0.72f, 0.93f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, g)
    }

    /** Glyphs of [text] ("6420", "4.2", "-12°", "72bpm"), 1 px apart, the whole centred on [mid]. */
    private fun drawNumber(canvas: Canvas, g: ComplicationParts.Glyphs, text: String, mid: Float, baseline: Float, colour: Int) {
        // Only 0-9 have pictures: isDigit() also takes other scripts' digits ("%02d" gives ١٩ in Arabic), and their
        // offset from '0' reached far past the strip, so drawing the date threw.
        val pieces = split(text).filter { it[0] in '0'..'9' || it in g.extras }
        if (pieces.isEmpty()) return
        val width = pieces.sumOf { g.width(it) } + NUM_GAP * (pieces.size - 1)
        var x = mid - width / 2f
        val p = tinted(colour)
        for (piece in pieces) {
            val b = if (piece[0] in '0'..'9') g.digit(piece[0] - '0') else g.extra(piece)
            canvas.drawBitmap(b, x.roundToInt().toFloat(), baseline - g.base, p)
            x += b.width + NUM_GAP
        }
    }

    private fun split(text: String): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < text.length) {
            if (text.startsWith("bpm", i)) { out += "bpm"; i += 3 } else { out += text[i].toString(); i++ }
        }
        return out
    }

    /** px between a live number's pictures (the field's spacing). */
    private const val NUM_GAP = 1

    /** The pictures one face's numbers are made of, each strip put in the file once however many places use it. */
    private class Pictures(val face: FaceContainer, val parts: ComplicationParts) {
        private val known = HashMap<List<Any>, Int>()
        fun digits(size: Int, colour: Int): Int = known.getOrPut(listOf("digits", size, colour)) {
            parts.glyphs(size).let { g -> (0 until 10).map { face.addImage(image(g.digit(it), colour)) }.first() } }
        fun extra(what: String, size: Int, colour: Int): Int = known.getOrPut(listOf(what, size, colour)) { face.addImage(image(parts.glyphs(size).extra(what), colour)) }
        fun weekdays(size: Int, colour: Int): Int = known.getOrPut(listOf("weekdays", size, colour)) {
            parts.words(size).let { w -> (0 until 7).map { face.addImage(image(w.word(it), colour)) }.first() } }
        fun icon(name: String, size: Int, colour: Int): Int? = parts.icon(name, size)?.let { b -> known.getOrPut(listOf("icon", name, size, colour)) { face.addImage(image(b, colour)) } }
    }

    /** The date block's parameters: the day under the weekday. */
    private fun dateField(k: ComplicationKind, c: Complication, at: Spot, pics: Pictures): FaceParams {
        val z = at.z; val sh = Shades(c.colour)
        val p = numberPlace(k, c.style, at)
        val g = pics.parts.glyphs(p.size)
        val dayW = 2 * g.digitW + NUM_GAP
        val words = pics.parts.words(sized(25, z))
        return FaceParams.of(
            1 to FaceParams.of(1 to 2, 2 to 1, 3 to FaceParams.of(
                1 to FaceParams.of(1 to (p.mid - dayW / 2f).roundToInt(), 2 to (p.baseline - g.base).roundToInt(), 4 to range(pics.digits(p.size, sh.main), 10)),
                4 to NUM_GAP, 5 to 1)),
            2 to FaceParams.of(2 to 1, 3 to FaceParams.of(
                1 to FaceParams.of(1 to (at.x - words.w / 2f).roundToInt(), 2 to (at.y - 6f * z - words.base).roundToInt(), 4 to range(pics.weekdays(sized(25, z), sh.icon), 7)),
                5 to 0, 6 to 1)))
    }

    /** One live number's parameters: its pictures in its colour, centred in a box as wide as its longest value, and a fill ring's scale. */
    private fun numberField(k: ComplicationKind, type: Int, c: Complication, at: Spot, pics: Pictures): FaceParams {
        val z = at.z; val sh = Shades(c.colour)
        val p = numberPlace(k, c.style, at)
        val g = pics.parts.glyphs(p.size)
        fun pic(what: String) = pics.extra(what, p.size, sh.main)
        val img = FaceParams.of(1 to 0, 2 to (p.baseline - g.base).roundToInt(), 4 to range(pics.digits(p.size, sh.main), 10))
        var box = k.maxDigits * g.digitW + (k.maxDigits - 1) * NUM_GAP
        if (k.point) { img[5] = pic("."); box += g.width(".") + NUM_GAP }
        // A time's colon is the decimal point picture (5): in 7 the watch left "6:30" as "630", and in both it
        // drew one colon but centred as if there were two (photos of the watch, 2026-12-11)
        if (k.delimiter) { img[5] = pic(":"); box += g.width(":") + NUM_GAP }
        else if (k.minus) { img[7] = pic("-"); box += g.width("-") + NUM_GAP }
        k.suffix?.let { img[6] = range(pic(it), 1); box += g.width(it) + NUM_GAP }
        img[1] = (p.mid - box / 2f).roundToInt()
        val f = FaceParams.of(1 to type)
        if (c.style == ComplicationStyle.FILL_RING) {   // 0 at 12 o'clock, clockwise: the track's -140..140
            f[3] = FaceParams.of(1 to FaceParams.of(1 to at.x.roundToInt(), 2 to at.y.roundToInt(), 3 to 220f, 4 to 500f, 5 to 52.5f * pics.parts.scale * z),
                4 to (sh.fill.toLong() and 0xFFFFFFFFL), 5 to (8.5f * pics.parts.scale * z).roundToInt(), 6 to 0)
        }
        f[5] = FaceParams.of(2 to 1, 3 to FaceParams.of(1 to img, 3 to 1, 4 to NUM_GAP, 5 to 0))
        return f
    }

    /**
     * Adds the live fields for [layout] at [spots] to [face]: each number's pictures in its colour, the field centred
     * in a box as wide as its longest value, a fill ring's scale, and the date block. Replaces any fields it had.
     * [block] 5 is the face; 10 is the always-on screen, whose date (2) and data (3) take the same fields
     * (watchface-js UIHH_GT2: IdleScreen has Time, Date, Data with CircleScale, and a background image, no icons).
     */
    fun addFields(face: FaceContainer, layout: FaceLayout, spots: Map<String, Spot>, parts: ComplicationParts, block: Int = 5) {
        val pics = Pictures(face, parts)
        val fields = mutableListOf<FaceParams>()
        var date: FaceParams? = null
        for ((slot, c) in layout.slots) {
            val k = kind(c.kind) ?: continue
            val at = spots[slot] ?: continue
            if (k.date) { if (date == null) date = dateField(k, c, at, pics); continue }   // the watch has one date
            fields += numberField(k, k.type ?: continue, c, at, pics)
        }
        val system = face.params[block] ?: FaceParams()
        system.remove(2); system.remove(3)
        date?.let { system.add(2, it) }
        fields.forEach { system.add(3, it) }
        if (system.entries.isEmpty()) face.params.remove(block) else face.params[block] = system
    }

    /** What a place can be changed to on the watch, by how it is drawn. The first is what it shows without a choice made there. */
    private val OFFERED = mapOf(
        ComplicationStyle.FILL_RING to listOf("hr", "steps", "battery", "stress", "pai"),
        ComplicationStyle.DOT_RING to listOf("hr", "steps", "battery", "calories", "temp"),
        ComplicationStyle.GLOW to listOf("hr", "steps", "battery", "temp", "date"),
        ComplicationStyle.PILL to listOf("hr-pill", "steps-pill", "battery-pill", "temp-pill", "sunset-pill"),
    )

    /**
     * The choices the watch offers for a place showing [c], the app's pick first. The watch keeps the wearer's choice by
     * its number and across sends, so a new pick only trades places with the one that was first; the rest stay put.
     */
    fun choices(c: Complication): List<String> {
        val all = OFFERED.getValue(c.style)
        val at = all.indexOf(c.kind)
        return if (at < 0) listOf(c.kind) + all.drop(1) + all.first() else all.toMutableList().also { it[at] = all.first(); it[0] = c.kind }
    }

    /**
     * Makes every place of [layout] one the wearer can change on the watch: hold the face, tap edit (block 6,
     * docs/face-tap-and-edit.md). The circle, ring or pill stays in the background ([drawStill] with the places open);
     * the watch draws the chosen one's icon, number and fill. [screen] is the face's size; [plate] is where that page writes the choice's name.
     */
    fun addSlots(face: FaceContainer, layout: FaceLayout, spots: Map<String, Spot>, parts: ComplicationParts, screen: Int, plate: RectF) {
        val pics = Pictures(face, parts)
        val slots = FaceParams()
        val clear = face.addImage(FaceContainer.image(IntArray(64), 8, 8))
        val plateW = plate.width().toInt(); val plateH = plate.height().toInt()
        val name = face.addImage(FaceContainer.image(drawn(plateW, plateH) { cv ->
            paint.shader = null; paint.style = Paint.Style.FILL; paint.color = 0xF0202830.toInt()
            cv.drawRoundRect(RectF(0f, 0f, plate.width(), plate.height()), plateH / 2f, plateH / 2f, paint)
        }, plateW, plateH))
        val rings = HashMap<List<Any>, Int>()
        for ((slot, c) in layout.slots) {
            val at = spots[slot] ?: continue
            if (kind(c.kind) == null) continue
            val sh = shapes(FaceLayout(mapOf(slot to c)), spots, parts.scale).single()
            val round = sh.size == 3
            val box = if (round) RectF(sh[0] - sh[2], sh[1] - sh[2], sh[0] + sh[2], sh[1] + sh[2]) else RectF(sh[0], sh[1], sh[2], sh[3])
            val x = (box.left - SLOT_MARGIN).toInt().coerceAtLeast(0); val y = (box.top - SLOT_MARGIN).toInt().coerceAtLeast(0)
            val w = (box.right + SLOT_MARGIN).roundToInt().coerceAtMost(screen) - x; val h = (box.bottom + SLOT_MARGIN).roundToInt().coerceAtMost(screen) - y
            fun ring(on: Boolean) = rings.getOrPut(listOf(w, h, round, on)) {
                val line = if (on) 4f else 2f
                face.addImage(FaceContainer.image(drawn(w, h) { cv ->
                    stroke(line, if (on) Color.WHITE else 0xFF8A93A0.toInt())
                    val r = RectF(line / 2, line / 2, w - line / 2, h - line / 2)
                    if (round) cv.drawOval(r, paint) else cv.drawRoundRect(r, h / 2f, h / 2f, paint)
                }, w, h))
            }
            val made = FaceParams.of(1 to x, 2 to y, 3 to w, 4 to h)
            for (id in choices(c)) {
                val k = kind(id) ?: continue
                val one = c.copy(kind = id)
                // Only what the choice changes, on nothing: the edit page scrolls these pictures over the face, and with
                // the background drawn in, a square of it moved along with the circle (the wearer, 2026-12-24).
                val look = drawn(w, h) { cv ->
                    cv.translate(-x.toFloat(), -y.toFloat())
                    iconAt(k, c.style, at)?.let { (ix, iy, size) -> parts.icon(k.icon!!, size)?.let { b ->
                        cv.drawBitmap(b, ix - size / 2f, iy - size / 2f, tinted(Shades(c.colour).let { if (c.style == ComplicationStyle.PILL) it.mid else it.icon })) } }
                    drawNumbers(cv, FaceLayout(mapOf(slot to one)), spots, parts)
                }
                val option = FaceParams.of(1 to range(face.addImage(FaceContainer.image(look, w, h)), 1))
                if (k.date) option[2] = dateField(k, one, at, pics)
                else {
                    // A still picture has no number: any type will do for it, as only its icon is drawn.
                    val f = k.type?.let { numberField(k, it, one, at, pics) } ?: FaceParams.of(1 to 1)
                    iconAt(k, c.style, at)?.let { (ix, iy, size) ->
                        val shades = Shades(c.colour)
                        pics.icon(k.icon!!, size, if (c.style == ComplicationStyle.PILL) shades.mid else shades.icon)?.let { p ->
                            f[7] = FaceParams.of(1 to FaceParams.of(1 to (ix - size / 2f).roundToInt(), 2 to (iy - size / 2f).roundToInt()), 2 to p) }
                    }
                    option[3] = f
                }
                made.add(5, option)
            }
            made[6] = ring(true); made[7] = ring(false)
            made[8] = FaceParams.of(1 to FaceParams.of(1 to plate.left.roundToInt(), 2 to plate.top.roundToInt()), 2 to name)
            made[9] = plateW - 20
            slots.add(1, made)
        }
        if (slots.entries.isEmpty()) return
        slots[2] = clear; slots[3] = clear; slots[4] = 1
        face.params[6] = slots
        // With nothing else in it, block 5 made the watch log "malloc message fail" each time: a clear dot keeps it from being empty.
        if (face.params[5]?.entries.isNullOrEmpty()) face.params[5] = FaceParams.of(3 to FaceParams.of(1 to 1, 7 to FaceParams.of(1 to FaceParams.of(1 to 223, 2 to 0), 2 to clear)))
    }

    /** A ring's fill up to [share] on a see-through square [side] wide, as [drawNumbers] draws it. */
    internal fun fill(side: Int, r: Float, wide: Float, colour: Int, share: Float): ByteArray = FaceContainer.image(drawn(side, side) { cv ->
        stroke(wide, colour); cv.drawArc(RectF(side / 2f - r, side / 2f - r, side / 2f + r, side / 2f + r), -230f, 280f * share, false, paint)
    }, side, side)

    /** Where a kind's number and weekday go and in what, for [FaceTaps]: its middle, top, size and height, and the weekday's place. */
    internal class NumberAt(val mid: Float, val top: Int, val size: Int, val height: Int, val dayX: Int, val dayY: Int, val daySize: Int)
    internal fun numberAt(k: ComplicationKind, c: Complication, at: Spot, parts: ComplicationParts): NumberAt {
        val p = numberPlace(k, c.style, at); val g = parts.glyphs(p.size); val w = parts.words(sized(25, at.z))
        return NumberAt(p.mid, (p.baseline - g.base).roundToInt(), p.size, g.h, (at.x - w.w / 2f).roundToInt(), (at.y - 6f * at.z - w.base).roundToInt(), sized(25, at.z))
    }

    /** Room round a place for the edit page's ring. */
    private const val SLOT_MARGIN = 5f

    /** Where [drawStill] puts a kind's icon (its middle) and how large; null for one without. */
    private fun iconAt(k: ComplicationKind, style: ComplicationStyle, at: Spot): Triple<Float, Float, Int>? {
        val z = at.z
        if (k.icon == null) return null
        return when (style) {
            ComplicationStyle.FILL_RING, ComplicationStyle.DOT_RING -> Triple(at.x, at.y + 44f * z, sized(30, z))
            ComplicationStyle.GLOW -> if (k.type == null) Triple(at.x, at.y, sized(54, z)) else Triple(at.x, at.y - 19f * z, sized(30, z))
            ComplicationStyle.PILL -> Triple(at.x - 75f * z + 20 * z, at.y, sized(18, z))
        }
    }

    private fun drawn(w: Int, h: Int, art: (Canvas) -> Unit): IntArray {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); art(Canvas(b))
        return IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
    }

    private fun range(first: Int, count: Int) = FaceParams.of(1 to 2, 2 to FaceParams.of(1 to first, 2 to count))   // 2: all languages

    /** A white mask as a face image in [colour]. */
    internal fun image(mask: Bitmap, colour: Int): ByteArray {
        val px = IntArray(mask.width * mask.height)
        mask.getPixels(px, 0, mask.width, 0, 0, mask.width, mask.height)
        val rgb = colour and 0xFFFFFF
        for (i in px.indices) px[i] = (px[i] and 0xFF000000.toInt()) or rgb
        return FaceContainer.image(px, mask.width, mask.height)
    }
}
