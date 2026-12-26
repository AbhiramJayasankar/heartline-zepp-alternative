package dev.heartline.service.faces

import dev.heartline.service.phone.rows
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import dev.heartline.protocol.FaceContainer
import dev.heartline.protocol.OldFace
import dev.heartline.protocol.QuickLz
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import org.json.JSONObject

/** A face's three colours: the dashes at the top and the bottom of the screen, and the digits. */
data class FaceColours(val top: Int, val bottom: Int, val digits: Int) {
    fun encode(): String = listOf(top, bottom, digits).joinToString(",") { hex(it) }

    companion object {
        fun decode(s: String?): FaceColours? = s?.split(',')?.takeIf { it.size == 3 }?.let { p ->
            runCatching { FaceColours(parse(p[0]), parse(p[1]), parse(p[2])) }.getOrNull()
        }

        fun parse(hex: String): Int = 0xFF000000.toInt() or hex.trim().removePrefix("#").toInt(16)
    }
}

/**
 * A face the phone builds (`assets/faces/custom/<file>/`, written by `watchfaces/rebuild_swirl.local.py
 * weave-templates`): the face file without complications, the light under its dashes with no complication anywhere
 * (light.png, /2), which dash covers each pixel (dashes.png) and each dash's middle, and where its pictures sit in the
 * uncompressed file. The phone writes the background, the digits' or second hand's colour, the preview and the live
 * fields into that file; the face keeps its id.
 *
 * The background: each dash under a complication is left out, and the light round the complications is darkened as
 * the Pixel's is round its circles (field_lum: 1 - k * exp(-d / reach), d the distance to the nearest one in the
 * arrangement's pixels). The dashes take a gradient from [FaceColours.top] to [FaceColours.bottom] down the screen,
 * scaled so its average channel equals the light there, times the design's glow and the colour's own brightness.
 */
class FaceTemplate private constructor(
    private val face: ByteArray,
    private val light: IntArray,
    private val dashOf: IntArray,
    private val centres: Array<FloatArray?>,
    private val spec: JSONObject,
    val defaults: FaceColours,
    val parts: ComplicationParts,
) {
    private val size = spec.getInt("size")
    val analog = spec.optString("kind") == "analog"
    private val shadowK = spec.getJSONObject("shadow").getDouble("k").toFloat()
    private val shadowReach = spec.getJSONObject("shadow").getDouble("reach").toFloat()
    private val shadowScale = spec.getJSONObject("shadow").getDouble("scale").toFloat()
    private val plain: ByteArray by lazy { QuickLz.decompressFace(face) }

    /** The face to send for [design], compressed. */
    fun build(design: FaceDesign): ByteArray {
        if (design.touch == FaceTouch.TAP) return buildTappable(design)
        val out = plain.copyOf()
        val open = if (design.touch == FaceTouch.EDIT) design.layout.slots.keys else emptySet()
        val bg = still(design, open)
        val colours = design.colours
        if (analog) {
            val hands = spec.getJSONObject("hands")
            hands.getJSONObject("second").let { h -> tintWhite(out, h.getInt("offset"), h.getInt("w") * h.getInt("h"), colours.digits) }
            if (design.aod != AodDesign()) for (key in AOD_HANDS) writePixels(out, hands.getJSONObject(key).getInt("offset"), aodHandPixels(key, design.aod))
        } else {
            val dw = spec.getInt("digitW"); val dh = spec.getInt("digitH")
            val digits = spec.getJSONArray("digits"); val hollow = spec.getJSONArray("hollow")
            for (k in 0 until 10) {
                tint(out, digits.getInt(k), dw * dh, colours.digits, 1f)
                writePixels(out, hollow.getInt(k), aodDigitPixels(k, design.aod, colours.digits))
            }
        }
        val n = spec.getInt("previewSize")
        val preview = Bitmap.createScaledBitmap(look(design), n, n, true)
        val file = FaceContainer.unpack(out)   // the live numbers, rings' fill and date are fields of their own
        // The background and the list's picture have nothing to see through, so they go as 16-bit: 0.6 MB less to save.
        val ground = file.params.getValue(3)
        file.images[(ground[2] as Long).toInt() - 1] = FaceContainer.image16(dithered(bg), size, size)
        file.images[(ground.child(1)!!.child(2)!![1] as Long).toInt() - 1] = FaceContainer.image16(dithered(preview), n, n)
        FaceComplications.addFields(file, if (design.touch == FaceTouch.EDIT) FaceLayout(emptyMap()) else design.layout, design.spots, parts)
        if (design.touch == FaceTouch.EDIT) FaceComplications.addSlots(file, design.layout, design.spots, parts, size, namePlate(design))
        // The dashes, dim, behind the always-on time: a background picture in the always-on block (key 4), as the
        // Telemetry face's always-on ring is (watchfaces/build.py)
        val aod = design.aod
        val view = design.aodView()
        val withComplications = view.layout.slots.isNotEmpty()
        if (aod.dashes || withComplications) file.params[10]?.set(4, file.addImage(FaceContainer.image(aodBackground(design), size, size)))
        if (withComplications && file.params[10] != null) FaceComplications.addFields(file, aodLayout(design), view.spots, parts, block = 10)
        return QuickLz.compressFace(file.pack())
    }

    /** The face as one whose places open apps ([FaceTaps]), under the same id. */
    private fun buildTappable(design: FaceDesign): ByteArray {
        val n = spec.getInt("previewSize")
        val ground = FaceContainer.image16(dithered(still(design)), size, size)
        val listed = FaceContainer.image16(dithered(Bitmap.createScaledBitmap(look(design), n, n, true)), n, n)
        if (analog) {
            val hands = listOf("hour", "minute", "second").map { key ->
                val (b, pivot) = hand(key, if (key == "second") design.colours.digits else null)
                Triple(FaceContainer.image(IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }, b.width, b.height), pivot.first.roundToInt(), pivot.second.roundToInt())
            }
            val (params, images) = FaceTaps.build(design.layout, design.spots, parts, ground, listed, emptyList(), emptyList(), 0, hands)
            return QuickLz.compressFace(OldFace.pack(design.style.id, params, images))
        }
        val dw = spec.getInt("digitW"); val dh = spec.getInt("digitH")
        val at = spec.getJSONArray("digits")
        val rows = spec.getJSONArray("rows").let { r -> (0..1).map { k -> r.getJSONArray(k).let { it.getInt(0) to it.getInt(1) } } }
        val rgb = design.colours.digits and 0xFFFFFF
        val digits = (0 until 10).map { k -> FaceContainer.image(IntArray(dw * dh) { i -> ((plain[at.getInt(k) + HEADER + 4 * i + 3].toInt() and 255) shl 24) or rgb }, dw, dh) }
        val (params, images) = FaceTaps.build(design.layout, design.spots, parts, ground, listed, digits, rows, spec.getInt("step"))
        return QuickLz.compressFace(OldFace.pack(design.style.id, params, images))
    }

    /** Where the watch's edit page writes a choice's name: under the digits, over them, or on their foot when pills have both; the middle of the dial with hands. */
    private fun namePlate(design: FaceDesign): RectF {
        val top = when { analog -> 211f; "pbottom" !in design.spots -> 386f; "ptop" !in design.spots -> 36f; else -> 356f }
        return RectF(147f, top, 307f, top + 32f)
    }

    /** [b]'s pixels with a small fixed pattern of light and dark added, so 16-bit colour doesn't show as steps in the dashes' shade. */
    private fun dithered(b: Bitmap): IntArray {
        val w = b.width
        val px = IntArray(w * b.height).also { b.getPixels(it, 0, w, 0, 0, w, b.height) }
        for (i in px.indices) {
            val p = px[i]
            if (p and 0xFFFFFF == 0) continue   // black stays black
            val t = BAYER[(i / w and 3) * 4 + (i % w and 3)]   // 0..15: how far up to the next step it takes to round up
            fun ch(v: Int, step: Int) = (v + t * step / 16).coerceAtMost(255)
            px[i] = (0xFF shl 24) or (ch(p shr 16 and 255, 8) shl 16) or (ch(p shr 8 and 255, 4) shl 8) or ch(p and 255, 8)
        }
        return px
    }

    /** One always-on digit's pixels: the solid digit's or the outline's shape, flat in the always-on colour at its level. */
    private fun aodDigitPixels(k: Int, aod: AodDesign, digitColour: Int): IntArray {
        val dw = spec.getInt("digitW"); val dh = spec.getInt("digitH")
        val at = spec.getJSONArray(if (aod.solid) "digits" else "hollow").getInt(k) + HEADER
        val c = scaled(aod.colour ?: digitColour, aod.level)
        return IntArray(dw * dh) { i -> ((plain[at + 4 * i + 3].toInt() and 255) shl 24) or c }
    }

    /**
     * An always-on hand's pixels: its outline's light kept, recoloured so its brightest part is the always-on colour
     * at its level (no colour chosen: the grey the hands come in, 150, 150, 156 at the 0.8 default).
     */
    private fun aodHandPixels(key: String, aod: AodDesign): IntArray {
        val h = spec.getJSONObject("hands").getJSONObject(key)
        val n = h.getInt("w") * h.getInt("h"); val at = h.getInt("offset") + HEADER
        var peak = 1
        for (i in 0 until n) for (j in 0..2) peak = max(peak, plain[at + 4 * i + j].toInt() and 255)
        val c = scaled(aod.colour ?: HAND_GREY, aod.level)
        val cr = c shr 16 and 255; val cg = c shr 8 and 255; val cb = c and 255
        return IntArray(n) { i ->
            val l = max(plain[at + 4 * i].toInt() and 255, max(plain[at + 4 * i + 1].toInt() and 255, plain[at + 4 * i + 2].toInt() and 255))
            ((plain[at + 4 * i + 3].toInt() and 255) shl 24) or (cr * l / peak shl 16) or (cg * l / peak shl 8) or (cb * l / peak)
        }
    }

    /** The always-on screen's complications: the face's, their colours at the always-on level. */
    private fun aodLayout(design: FaceDesign): FaceLayout {
        val f = design.aod.level * AodDesign.COMPLICATION_LEVEL
        return FaceLayout(design.aodView().layout.slots.mapValues { (_, c) -> c.copy(colour = scaled(c.colour, f) or (0xFF shl 24)) })
    }

    /**
     * The always-on screen's still picture: the dashes at [AodDesign.DASH_LEVEL] if on (cleared round the complications
     * when they show), and the complications' circles and icons dimmed to the always-on level; black elsewhere.
     */
    private fun aodBackground(design: FaceDesign): IntArray {
        val aod = design.aod
        val view = design.aodView()
        val layout = view.layout
        val shapes = FaceComplications.shapes(layout, view.spots, parts.scale)
        val out = if (aod.dashes) background(design.colours, design.glow * AodDesign.DASH_LEVEL, shapes) else IntArray(size * size) { BLACK }
        if (layout.slots.isEmpty()) return out
        val art = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        FaceComplications.drawStill(Canvas(art), layout, view.spots, parts)
        val px = IntArray(size * size).also { art.getPixels(it, 0, size, 0, 0, size, size) }
        val f = aod.level * AodDesign.COMPLICATION_LEVEL
        for (i in px.indices) {
            val a = (px[i] ushr 24) / 255f
            if (a == 0f) continue
            val o = out[i]
            fun mix(sh: Int) = ((px[i] shr sh and 255) * f * a + (o shr sh and 255) * (1 - a)).roundToInt().coerceIn(0, 255)
            out[i] = (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
        }
        return out
    }

    private val aodDashCache = HashMap<List<Any>, Bitmap>()

    /** The always-on screen for [design] at [time], on a canvas in the watch's pixels: black, the dim dashes if on, the time. */
    fun drawAod(canvas: Canvas, design: FaceDesign, time: LocalTime, use24h: Boolean = true) {
        canvas.drawColor(BLACK)
        val view = design.aodView()
        val withComplications = view.layout.slots.isNotEmpty()
        if (design.aod.dashes || withComplications) {
            val key = listOf(design.colours, design.glow, design.aod.dashes, design.aod.level, view.layout, view.spots.keys)
            val b = synchronized(aodDashCache) {
                if (aodDashCache.size > 8) aodDashCache.clear()
                aodDashCache.getOrPut(key) { Bitmap.createBitmap(aodBackground(design), size, size, Bitmap.Config.ARGB_8888) }
            }
            canvas.drawBitmap(b, 0f, 0f, paint)
        }
        if (withComplications) FaceComplications.drawNumbers(canvas, aodLayout(design), view.spots, parts)
        if (analog) {
            val c = size / 2f
            for ((key, angle) in listOf("hour_aod" to (time.hour % 12 + time.minute / 60f) * 30f, "minute_aod" to (time.minute + time.second / 60f) * 6f)) {
                val h = spec.getJSONObject("hands").getJSONObject(key)
                val bmp = Bitmap.createBitmap(aodHandPixels(key, design.aod), h.getInt("w"), h.getInt("h"), Bitmap.Config.ARGB_8888)
                canvas.save(); canvas.rotate(angle, c, c)
                canvas.drawBitmap(bmp, c - h.getInt("px"), c - h.getInt("py"), paint)
                canvas.restore()
            }
        } else {
            val dw = spec.getInt("digitW"); val dh = spec.getInt("digitH")
            val digit = (0 until 10).map { Bitmap.createBitmap(aodDigitPixels(it, design.aod, design.colours.digits), dw, dh, Bitmap.Config.ARGB_8888) }
            val rows = spec.getJSONArray("rows"); val step = spec.getInt("step")
            val hour = if (use24h) time.hour else (time.hour + 11) % 12 + 1
            listOf("%02d".format(hour), "%02d".format(time.minute)).forEachIndexed { r, text ->
                val row = rows.getJSONArray(r)
                text.forEachIndexed { k, ch -> canvas.drawBitmap(digit[ch - '0'], (row.getInt(0) + k * step).toFloat(), row.getInt(1).toFloat(), paint) }
            }
        }
    }

    /** Where the face's parts are on its screen, for telling what a tap on the preview means: the digits' box (digital). */
    val digitBox: FloatArray? get() = if (analog) null else spec.getJSONArray("rows").let { rows ->
        val step = spec.getInt("step"); val dw = spec.getInt("digitW"); val dh = spec.getInt("digitH")
        val a = rows.getJSONArray(0); val b = rows.getJSONArray(1)
        floatArrayOf(a.getInt(0).toFloat(), a.getInt(1).toFloat(), (a.getInt(0) + step + dw).toFloat(), (b.getInt(1) + dh).toFloat())
    }

    /** What the face file keeps still for [design]: the dashes, their shadows and the complications' circles and icons. */
    fun still(design: FaceDesign, open: Set<String> = emptySet()): Bitmap {
        val shapes = FaceComplications.shapes(design.layout, design.spots, parts.scale)
        val px = background(design.colours, design.glow, shapes)
        val b = Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true)
        FaceComplications.drawStill(Canvas(b), design.layout, design.spots, parts, open)
        return b
    }

    /**
     * Draws what the watch keeps moving over [still]'s picture: the numbers ([values] by [FaceComplications.valueKey],
     * samples where missing) and the time, on a canvas in the watch's pixels.
     */
    fun drawLive(canvas: Canvas, design: FaceDesign, time: LocalTime, values: Map<String, String> = emptyMap(), use24h: Boolean = true) {
        FaceComplications.drawNumbers(canvas, design.layout, design.spots, parts, values)
        if (analog) {
            val c = size / 2f
            for ((key, angle) in listOf(
                "hour" to (time.hour % 12 + time.minute / 60f) * 30f,
                "minute" to (time.minute + time.second / 60f) * 6f,
                "second" to time.second * 6f,
            )) {
                val (bmp, pivot) = hand(key, if (key == "second") design.colours.digits else null)
                canvas.save()
                canvas.rotate(angle, c, c)
                canvas.drawBitmap(bmp, c - pivot.first, c - pivot.second, paint)
                canvas.restore()
            }
        } else {
            val digit = digits(design.colours.digits)
            val rows = spec.getJSONArray("rows"); val step = spec.getInt("step")
            val hour = if (use24h) time.hour else (time.hour + 11) % 12 + 1
            listOf("%02d".format(hour), "%02d".format(time.minute)).forEachIndexed { r, text ->
                val row = rows.getJSONArray(r)
                text.forEachIndexed { k, ch -> canvas.drawBitmap(digit[ch - '0'], (row.getInt(0) + k * step).toFloat(), row.getInt(1).toFloat(), paint) }
            }
        }
    }

    /** How the face looks at [time] (10:08:36 by default) with sample numbers, at the watch's size. */
    fun look(design: FaceDesign, time: LocalTime = LocalTime.of(10, 8, 36), values: Map<String, String> = emptyMap()): Bitmap =
        still(design).also { drawLive(Canvas(it), design, time, values) }

    /** The background's pixels (ARGB) in [colours] times [glow], with the dashes under [shapes] left out and shaded round them. */
    fun background(colours: FaceColours, glow: Float, shapes: List<FloatArray>): IntArray {
        val out = IntArray(size * size)
        val hidden = BooleanArray(centres.size + 1)
        val margin = 2f * shadowScale
        for (i in centres.indices) {
            val c = centres[i] ?: continue
            hidden[i + 1] = shapes.any { distance(c[0], c[1], it) < margin }
        }
        val (g0, g1) = spec.getJSONArray("gradient").let { it.getDouble(0).toFloat() to it.getDouble(1).toFloat() }
        val tr = (colours.top shr 16 and 255).toFloat(); val tg = (colours.top shr 8 and 255).toFloat(); val tb = (colours.top and 255).toFloat()
        val br = (colours.bottom shr 16 and 255).toFloat(); val bgc = (colours.bottom shr 8 and 255).toFloat(); val bb = (colours.bottom and 255).toFloat()
        for (y in 0 until size) {
            val t = ((((y + 0.5f) / size) - g0) / (g1 - g0)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
            var r = tr + (br - tr) * t; var g = tg + (bgc - tg) * t; var b = tb + (bb - tb) * t
            val mean = ((r + g + b) / 3).coerceAtLeast(1f)
            // Evened out by the mean, so a blue and a yellow give the same light, then dimmed by how dark the colour is.
            val lit = glow * maxOf(r, g, b) / 255f / mean
            r *= lit; g *= lit; b *= lit
            for (x in 0 until size) {
                val i = y * size + x
                val l = light[i]
                if (l == 0 || hidden[dashOf[i]]) { out[i] = BLACK; continue }
                var d = Float.MAX_VALUE
                for (sh in shapes) d = min(d, distance(x + 0.5f, y + 0.5f, sh))
                val shade = if (shapes.isEmpty()) 1f else max(1e-3f, 1 - shadowK * exp(-max(0f, d) / shadowScale / shadowReach))
                val v = l * 2f * shade
                out[i] = (0xFF shl 24) or (ch(r * v) shl 16) or (ch(g * v) shl 8) or ch(b * v)
            }
        }
        return out
    }

    private fun ch(v: Float) = v.roundToInt().coerceIn(0, 255)

    /** The signed distance from (x, y) to a circle (x, y, r) or a rounded box (x0, y0, x1, y1, radius). */
    private fun distance(x: Float, y: Float, sh: FloatArray): Float = if (sh.size == 3) hypot(x - sh[0], y - sh[1]) - sh[2] else {
        val r = sh[4]
        val qx = abs(x - (sh[0] + sh[2]) / 2) - ((sh[2] - sh[0]) / 2 - r)
        val qy = abs(y - (sh[1] + sh[3]) / 2) - ((sh[3] - sh[1]) / 2 - r)
        hypot(max(qx, 0f), max(qy, 0f)) + min(max(qx, qy), 0f) - r
    }

    // The page draws on the main thread while [build] (sending a face) draws the same template's preview off it, so
    // these caches are locked as [aodDashCache] is: a HashMap written from two threads at once can lose or break entries.
    private val digitCache = HashMap<Int, List<Bitmap>>()
    private fun digits(colour: Int): List<Bitmap> = synchronized(digitCache) { digitCache.getOrPut(colour) {
        val dw = spec.getInt("digitW"); val dh = spec.getInt("digitH")
        val digits = spec.getJSONArray("digits")
        (0 until 10).map { k ->
            val at = digits.getInt(k) + HEADER
            IntArray(dw * dh) { i -> ((plain[at + 4 * i + 3].toInt() and 255) shl 24) or (colour and 0xFFFFFF) }
                .let { Bitmap.createBitmap(it, dw, dh, Bitmap.Config.ARGB_8888) }
        }
    } }

    private val handCache = HashMap<Pair<String, Int?>, Pair<Bitmap, Pair<Float, Float>>>()
    /** A hand as drawn at 12 o'clock and its pivot; [white] tints its white parts (the second hand). */
    private fun hand(key: String, white: Int?): Pair<Bitmap, Pair<Float, Float>> = synchronized(handCache) { handCache.getOrPut(key to white) {
        val h = spec.getJSONObject("hands").getJSONObject(key)
        val w = h.getInt("w"); val ht = h.getInt("h"); val at = h.getInt("offset") + HEADER
        val px = IntArray(w * ht) { i ->
            val b = plain[at + 4 * i].toInt() and 255; val g = plain[at + 4 * i + 1].toInt() and 255
            val r = plain[at + 4 * i + 2].toInt() and 255; val a = plain[at + 4 * i + 3].toInt() and 255
            if (white == null) (a shl 24) or (r shl 16) or (g shl 8) or b
            else (a shl 24) or ((white shr 16 and 255) * r / 255 shl 16) or ((white shr 8 and 255) * g / 255 shl 8) or ((white and 255) * b / 255)
        }
        Bitmap.createBitmap(px, w, ht, Bitmap.Config.ARGB_8888) to (h.getInt("px").toFloat() to h.getInt("py").toFloat())
    } }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    companion object {
        /** Bytes before an image's pixels (format FFFF: "BM", format, width, height, 32, 24, 1, 0). */
        private const val HEADER = 24
        private const val BLACK = 0xFF000000.toInt()
        private val BAYER = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)
        private val AOD_HANDS = listOf("hour_aod", "minute_aod")
        /** The analogue always-on hands' own grey, as a colour at full level (x 0.8 gives their 150, 150, 156). */
        private const val HAND_GREY = 0xFFBBBBC3.toInt()

        /** [colour] at [level] of its brightness, as RGB. */
        private fun scaled(colour: Int, level: Float): Int {
            fun ch(v: Int) = (v * level).roundToInt().coerceIn(0, 255)
            return (ch(colour shr 16 and 255) shl 16) or (ch(colour shr 8 and 255) shl 8) or ch(colour and 255)
        }

        private val cache = HashMap<String, FaceTemplate>()

        /** The template for [file] if it is loaded already. */
        fun cached(file: String): FaceTemplate? = synchronized(cache) { cache[file] }

        /** The template for [file] (cached), or null when this build has none. */
        fun load(context: Context, file: String): FaceTemplate? = synchronized(cache) { cache[file] } ?: runCatching {
            val dir = "faces/custom/$file"
            fun bytes(path: String) = context.assets.open(path).use { it.readBytes() }
            val spec = JSONObject(String(bytes("$dir/face.json")))
            val n = spec.getInt("size")
            fun pixels(name: String): IntArray {
                val raw = bytes("$dir/$name")
                val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inPremultiplied = false })
                return IntArray(n * n).also { bmp.getPixels(it, 0, n, 0, 0, n, n) }
            }
            val light = pixels("light.png").map { it and 255 }.toIntArray()
            val dashOf = pixels("dashes.png").map { (it shr 16 and 255) or ((it shr 8 and 255) shl 8) }.toIntArray()
            val centres = spec.getJSONArray("dashes").let { a ->
                Array(a.length()) { i -> a.optJSONArray(i)?.let { floatArrayOf(it.getDouble(0).toFloat(), it.getDouble(1).toFloat()) } }
            }
            val d = spec.getJSONObject("defaults")
            val partsDir = "faces/custom/${spec.optString("parts", file)}"
            // premultiplied (the default): a canvas draws only those
            val parts = ComplicationParts.load(spec.getJSONObject("complications")) { name -> bytes("$partsDir/$name").let { b -> BitmapFactory.decodeByteArray(b, 0, b.size) } }
            FaceTemplate(bytes("$dir/face.bin"), light, dashOf, centres, spec,
                FaceColours(FaceColours.parse(d.getString("top")), FaceColours.parse(d.getString("bottom")), FaceColours.parse(d.getString("digits"))), parts)
        }.getOrNull()?.also { synchronized(cache) { cache[file] = it } }

        /** Writes ARGB pixels into a 32-bit image at [offset] (pixels stored B, G, R, A). */
        private fun writePixels(plain: ByteArray, offset: Int, px: IntArray) {
            var at = offset + HEADER
            for (p in px) {
                plain[at] = (p and 255).toByte(); plain[at + 1] = (p shr 8 and 255).toByte()
                plain[at + 2] = (p shr 16 and 255).toByte(); plain[at + 3] = (p ushr 24).toByte()
                at += 4
            }
        }

        /** Sets every pixel of a flat-coloured image (the digits) to [colour] times [scale], keeping its alpha. */
        private fun tint(plain: ByteArray, offset: Int, count: Int, colour: Int, scale: Float) {
            val r = ((colour shr 16 and 255) * scale).roundToInt(); val g = ((colour shr 8 and 255) * scale).roundToInt()
            val b = ((colour and 255) * scale).roundToInt()
            var at = offset + HEADER
            repeat(count) {
                plain[at] = b.toByte(); plain[at + 1] = g.toByte(); plain[at + 2] = r.toByte()
                at += 4
            }
        }

        /** Turns an image's white into [colour], its black staying black (the second hand: a white line and ring, black inside). */
        private fun tintWhite(plain: ByteArray, offset: Int, count: Int, colour: Int) {
            val cr = colour shr 16 and 255; val cg = colour shr 8 and 255; val cb = colour and 255
            var at = offset + HEADER
            repeat(count) {
                plain[at] = ((plain[at].toInt() and 255) * cb / 255).toByte()
                plain[at + 1] = ((plain[at + 1].toInt() and 255) * cg / 255).toByte()
                plain[at + 2] = ((plain[at + 2].toInt() and 255) * cr / 255).toByte()
                at += 4
            }
        }
    }
}
