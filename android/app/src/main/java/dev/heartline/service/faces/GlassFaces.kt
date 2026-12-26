package dev.heartline.service.faces

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import dev.heartline.protocol.FaceContainer
import dev.heartline.protocol.FaceParams
import dev.heartline.protocol.OldFace
import dev.heartline.protocol.QuickLz
import dev.heartline.protocol.faceHeader
import java.time.LocalTime
import java.util.TreeMap
import kotlin.math.abs
import org.json.JSONObject

/** One thing to choose about a scene: what it is called, and its options by the word the scene's file has for them. */
data class GlassChoice(val label: String, val options: List<Pair<String, String>>)

/** A place the glass time can stand in, one of the app's own landscapes, with what can be chosen about it. */
data class GlassScene(val key: String, val name: String, val choices: List<GlassChoice> = emptyList(), private val first: List<String> = emptyList()) {
    /** The view for [picks], one option for each of [choices]: the name of its files. */
    fun view(picks: List<String> = first): String = (listOf(key) + picks).joinToString("_")

    /** Every view of the scene with the options that make it. */
    val views: Map<String, List<String>> get() =
        choices.fold(listOf(emptyList<String>())) { all, c -> all.flatMap { had -> c.options.map { had + it.first } } }.associateBy { view(it) }
}

/**
 * Faces with a tall time of clear glass standing in the app's landscapes: behind the hill, in the sea, behind the tree.
 * What is seen through a digit is bent as it would be at that very spot, so every place of the time has its own ten
 * pictures, painted beforehand (`data/moving-faces/export_faces.py`) and packed for the watch here.
 *
 * That takes the watch's older layout, which has no always-on screen and in which nothing moves. So each scene also comes in
 * the newer one ([FaceDesign.live], `live_face.py`): the hours' digits share ten see-through pictures, as do the minutes', bent
 * as the average of their two places, and what stands before them is laid over as a clear hand's cap.
 */
object GlassFaces {
    private const val DIR = "faces/custom/glass"
    /** How bright the always-on scene starts out, against the brightest painted. */
    const val NIGHT_SCENE = 0.3f
    /** The dimmest the always-on time can be set: at less it can't be read. */
    const val NIGHT_DIGITS_LEAST = 0.06f
    private const val SIZE = 454
    private const val W = 72
    /** The width of the colon's picture on the always-on sheets. */
    private const val COLON = 26
    private const val TOP = 53
    /** Where each digit starts, and how many each place needs (hours go to 2-, minutes to 5-). */
    private val X = intArrayOf(70, 143, 239, 312)
    private val COUNT = intArrayOf(3, 10, 6, 10)
    private const val LISTED = 306

    val SCENES = listOf(
        GlassScene("activity", "Hill", listOf(GlassChoice("Trail", listOf("low" to "None", "mid" to "Halfway", "goal" to "To the top"))), listOf("goal")),
        GlassScene("sea", "Sea", listOf(
            GlassChoice("Water", listOf("calm" to "Calm", "medium" to "Waves", "rough" to "Rough")),
            GlassChoice("Time of day", listOf("sunrise" to "Sunrise", "morning" to "Morning", "afternoon" to "Afternoon", "sunset" to "Sunset", "night_early" to "Moonrise", "night_late" to "Night"))),
            listOf("calm", "sunset")),
        GlassScene("tree", "Tree", listOf(GlassChoice("Season", listOf("young" to "Blossom", "steady" to "Green", "older" to "Autumn"))), listOf("steady")),
        GlassScene("lighthouse", "Lighthouse"),
        GlassScene("clouds", "Peak"),
        GlassScene("sleep", "Lake", listOf(GlassChoice("Night", listOf("deep" to "Mirror still", "ok" to "Ripples", "restless" to "Cloudy"))), listOf("deep")),
        GlassScene("stones", "Stones", listOf(GlassChoice("Stones", listOf("calm" to "Still", "medium" to "Leaning", "high" to "Falling"))), listOf("medium")),
        GlassScene("heart", "Ridges", listOf(GlassChoice("Ridges", listOf("calm" to "Smooth", "medium" to "Hilly", "rugged" to "Rugged"))), listOf("medium")),
        GlassScene("observatory", "Observatory"),
        GlassScene("gym", "Gym"),
    )
    private val VIEWS: Map<String, Pair<GlassScene, List<String>>> = SCENES.flatMap { s -> s.views.map { (v, picks) -> v to (s to picks) } }.toMap()
    val views: Set<String> get() = VIEWS.keys

    /** The scene of [view] and the options picked in it. One this version doesn't know shows the first scene. */
    fun of(view: String): Pair<GlassScene, List<String>> = VIEWS[view] ?: SCENES.first().let { it to VIEWS.getValue(it.view()).second }

    /** [design] showing [view], its glow behind the watch in the scene's own light. */
    fun with(design: FaceDesign, view: String): FaceDesign = design.copy(palette = view, colours = design.colours.copy(digits = light(view)))

    private fun light(view: String): Int = (0xFF000000 or when {
        view.startsWith("sea") -> when { view.endsWith("sunrise") -> 0xC79AD0L; view.endsWith("morning") -> 0x8DB9EDL; view.endsWith("afternoon") -> 0x7FC9D8L; view.endsWith("sunset") -> 0xC565C4L; else -> 0x6A8BC0L }
        else -> when (view.substringBefore('_')) {
            "activity" -> 0x7DB5EAL; "tree" -> 0xF0C877L; "lighthouse" -> 0x5F86F0L; "clouds" -> 0x8FB4DAL; "sleep" -> 0x7F7CF0L
            "stones" -> 0x7AD0B8L; "heart" -> 0xF06C93L; "observatory" -> 0xB07CEAL; else -> 0xE8904AL
        }
    }).toInt()

    /** What moves in [scene], in the version where something can; null for a scene that is still. */
    fun movement(scene: GlassScene): String? = when (scene.key) {
        "lighthouse" -> "The lighthouse beam sweeps over the waves"; "observatory" -> "The stars turn"
        "sea" -> "Waves roll and glitter"; "tree" -> "Branches sway in the wind"
        "sleep" -> "Water ripples and stars twinkle"; "heart" -> "Mist drifts between the ridges"
        "activity" -> "Cloud shadows move across the hill"; "clouds" -> "Clouds drift around the summit"
        "stones" -> "Ripples spread across the pool"; "gym" -> "Dust floats in the light"; else -> null
    }

    /** Whether this build has the pictures. They aren't in the repository: their digits are drawn with a font it may not hold. */
    fun available(context: Context): Boolean = has ?: runCatching { context.assets.open("$DIR/${SCENES.first().view()}.webp").close() }.isSuccess.also { has = it }
    private var has: Boolean? = null

    /** A view's pictures: [ground] is everything but the digits, [times] every digit in every place, 16 across. */
    class Art internal constructor(val ground: Bitmap, val times: Bitmap) {
        val height = times.height / 2
        internal fun from(place: Int, n: Int): Rect = (if (place % 2 == 0) n else COUNT[place - 1] + n).let { Rect(it * W, place / 2 * height, (it + 1) * W, (place / 2 + 1) * height) }

        private var whole: Bitmap? = null
        private var minute = -1

        /** The face at [time], in the watch's own pixels: scaled as one picture, so no seams show between the digits. */
        fun at(time: LocalTime, use24h: Boolean): Bitmap = synchronized(this) {
            val now = (time.hour * 60 + time.minute) * 2 + if (use24h) 1 else 0
            whole?.takeIf { minute == now } ?: ground.copy(Bitmap.Config.ARGB_8888, true).also { drawTime(Canvas(it), time, use24h); whole = it; minute = now }
        }

        private fun drawTime(canvas: Canvas, time: LocalTime, use24h: Boolean) {
            val h = if (use24h) time.hour else (time.hour + 11) % 12 + 1
            intArrayOf(h / 10, h % 10, time.minute / 10, time.minute % 10).forEachIndexed { p, n ->
                canvas.drawBitmap(times, from(p, n), Rect(X[p], TOP, X[p] + W, TOP + height), PAINT)
            }
        }
    }
    private val PAINT = Paint(Paint.FILTER_BITMAP_FLAG)

    private val arts = object : LinkedHashMap<String, Art>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Art>?) = size > 3
    }
    private val smalls = HashMap<String, Bitmap>()

    private fun picture(context: Context, name: String): Bitmap? = runCatching {
        context.assets.open("$DIR/$name.webp").use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inMutable = true }) }
    }.getOrNull()

    /** [view] at 10:09, small, for the page's pickers. */
    fun small(context: Context, view: String): Bitmap? = synchronized(smalls) { smalls[view] } ?: picture(context, "$view-small")?.also { synchronized(smalls) { smalls[view] = it } }

    fun load(context: Context, view: String): Art? {
        synchronized(arts) { arts[view] }?.let { return it }
        val ground = picture(context, view) ?: return null
        val times = picture(context, "$view-time") ?: return null
        val art = Art(ground, times)
        // The files are lossy: where a digit's picture only differs from the ground by that, it takes the ground's own
        // pixel, so no digit shows the edge of its rectangle.
        val g = IntArray(SIZE * SIZE).also { ground.getPixels(it, 0, SIZE, 0, 0, SIZE, SIZE) }
        val cell = IntArray(W * art.height)
        for (p in 0..3) for (n in 0 until COUNT[p]) {
            val r = art.from(p, n)
            times.getPixels(cell, 0, W, r.left, r.top, W, art.height)
            for (i in cell.indices) {
                val x = i % W; val y = i / W; val b = g[(TOP + y) * SIZE + X[p] + x]
                // The outermost two pixels are always the ground's: the file's colour runs over there from the picture beside it.
                if (x < 2 || y < 2 || x >= W - 2 || y >= art.height - 2 || near(cell[i], b)) cell[i] = b
            }
            times.setPixels(cell, 0, W, r.left, r.top, W, art.height)
        }
        synchronized(arts) { arts[view] = art }
        return art
    }

    private fun near(a: Int, b: Int) = (0..16 step 8).all { s -> abs((a shr s and 255) - (b shr s and 255)) <= 5 }

    /** A view's pictures for the newer layout. [moving]: x, y, width, height, how many, and 1 when it is behind the digits, 0 before them, 2 before them with [front] already in it.
     *  How many is 1 in a still scene whose [front] is part of what would move. */
    class Live internal constructor(val ground: Bitmap, val digits: Bitmap, val front: Bitmap?, val frontAt: IntArray, val night: Bitmap, val moving: Bitmap?, val movingAt: IntArray) {
        val height = digits.height / 2
        val nightHeight = night.height - SIZE
        val frontMoves = movingAt.getOrElse(5) { 0 } == 2
        val moves = movingAt.getOrElse(4) { 0 } > 1
        private var whole: Bitmap? = null
        private var shown: List<Any>? = null

        /** The always-on screen's pictures: what is behind the digits, the ten of them in a row, and what of the scene stands before them. */
        internal class Night(val behind: Bitmap, val digits: Bitmap, val before: Bitmap?)
        private var lastNight: Pair<Pair<Float, Float>, Night>? = null

        /** The always-on screen with its scene and digits at these levels. At 0 there is no scene, and nothing before the digits. */
        internal fun night(scene: Float, digits: Float): Night = synchronized(this) {
            lastNight?.takeIf { it.first == scene to digits }?.second ?: run {
                fun level(l: Float) = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(l, l, l, 1f) }) }
                fun empty(w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val dim = level(scene); val lit = level(digits)
                val before = front?.takeIf { scene > 0f }?.let { f ->
                    val (x, y) = frontAt; val whole = Rect(0, 0, f.width, f.height)
                    empty(f.width, f.height).also { Canvas(it).run { drawBitmap(night, Rect(x, y, x + f.width, y + f.height), whole, dim); drawBitmap(f, whole, whole, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }) } }
                }
                val behind = empty(SIZE, SIZE).also { Canvas(it).run {
                    drawColor(0xFF000000.toInt()); val all = Rect(0, 0, SIZE, SIZE)
                    if (scene > 0f) drawBitmap(night, all, all, dim)
                    drawBitmap(night, Rect(SIZE, 0, SIZE + COLON, nightHeight), Rect((SIZE - COLON) / 2, TOP, (SIZE + COLON) / 2, TOP + nightHeight), lit)
                    before?.let { b -> drawBitmap(b, frontAt[0].toFloat(), frontAt[1].toFloat(), null) }
                } }
                val row = empty(10 * W, nightHeight).also { Canvas(it).drawBitmap(night, Rect(0, SIZE, 10 * W, night.height), Rect(0, 0, 10 * W, nightHeight), lit) }
                Night(behind, row, before).also { lastNight = (scene to digits) to it }
            }
        }

        /** The face at [time], or with [asleep] its always-on screen (its [scene] and [digits] at these levels), in the watch's own pixels. */
        fun at(time: LocalTime, use24h: Boolean, asleep: Boolean = false, scene: Float = NIGHT_SCENE, digits: Float = 1f): Bitmap = synchronized(this) {
            val now = listOf(time.hour, time.minute, if (moves && !asleep) time.second % 10 else 0, use24h) + if (asleep) listOf(scene, digits) else emptyList()
            whole?.takeIf { shown == now } ?: Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also { draw(Canvas(it), time, use24h, if (asleep) night(scene, digits) else null); whole = it; shown = now }
        }

        private fun draw(c: Canvas, time: LocalTime, use24h: Boolean, night: Night?) {
            val h = if (use24h) time.hour else (time.hour + 11) % 12 + 1
            val n = intArrayOf(h / 10, h % 10, time.minute / 10, time.minute % 10)
            if (night != null) {
                c.drawBitmap(night.behind, 0f, 0f, PAINT)
                for (p in 0..3) c.drawBitmap(night.digits, Rect(n[p] * W, 0, (n[p] + 1) * W, nightHeight), Rect(X[p], TOP, X[p] + W, TOP + nightHeight), PAINT)
                night.before?.let { c.drawBitmap(it, frontAt[0].toFloat(), frontAt[1].toFloat(), PAINT) }
                return
            }
            c.drawBitmap(ground, 0f, 0f, PAINT)
            fun move() = moving?.let { m -> val (x, y, w, hh) = movingAt; val k = time.second % 10 % movingAt[4]; c.drawBitmap(m, Rect(0, k * hh, w, (k + 1) * hh), Rect(x, y, x + w, y + hh), PAINT) }
            val behind = movingAt.getOrElse(5) { 0 } == 1
            if (behind) move()
            for (p in 0..3) c.drawBitmap(digits, Rect(n[p] * W, p / 2 * height, (n[p] + 1) * W, (p / 2 + 1) * height), Rect(X[p], TOP, X[p] + W, TOP + height), PAINT)
            if (!behind) move()
            if (!frontMoves) front?.let { c.drawBitmap(it, frontAt[0].toFloat(), frontAt[1].toFloat(), PAINT) }
        }
    }
    private val lives = object : LinkedHashMap<String, Live>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Live>?) = size > 3
    }

    /** A view's pictures for the newer layout, held still unless it [moves]. */
    fun loadLive(context: Context, view: String, moves: Boolean = true): Live? {
        val key = if (moves) view else "$view still"
        synchronized(lives) { lives[key] }?.let { return it }
        val at = runCatching { JSONObject(context.assets.open("$DIR/live.json").use { String(it.readBytes()) }).getJSONObject(view) }.getOrNull() ?: return null
        fun ints(key: String) = at.optJSONArray(key)?.let { a -> IntArray(a.length()) { a.getInt(it) } } ?: IntArray(0)
        var moving = ints("moving"); val front = ints("front")
        // A still scene is its own picture, unless what moves has the foreground in it: then one moment of that, as the
        // foreground alone was cut from the moving scene and would show an edge against the still one. The third is when the hill has the most sun.
        val one = !moves && moving.getOrElse(5) { 0 } == 2
        if (!moves && !one) moving = IntArray(0)
        fun held() = picture(context, "$view-moving")?.let { m -> if (one) Bitmap.createBitmap(m, 0, 2 * moving[3], moving[2], moving[3]).also { moving[4] = 1 } else m }
        return Live(picture(context, if (moving.isEmpty()) view else "$view-ground") ?: return null, picture(context, "$view-live") ?: return null,
            if (front.isEmpty()) null else picture(context, "$view-front"), front, picture(context, "$view-night") ?: return null,
            if (moving.isEmpty()) null else held() ?: return null, moving).also { synchronized(lives) { lives[key] = it } }
    }

    /** [design] in the GTR 2's layout: with an always-on screen, and ten pictures as the ones digit of the seconds for what moves. */
    private fun buildLive(context: Context, design: FaceDesign): ByteArray {
        val art = loadLive(context, design.palette, design.moves) ?: error("This build has no ${design.style.title} pictures")
        val listed = Bitmap.createScaledBitmap(art.at(LocalTime.of(10, 9), true), LISTED, LISTED, true)
        val images = mutableListOf(image(PictureFaces.pixels(art.ground), SIZE, 0, 0), image(PictureFaces.pixels(listed), LISTED, 0, 0))
        fun cut(b: Bitmap, x: Int, y: Int, w: Int, h: Int) = IntArray(w * h).also { b.getPixels(it, 0, w, x, y, w, h) }
        /** Adds pictures and gives the number of the first, counted from 1 as this layout does. */
        fun add(all: List<ByteArray>): Int { images += all; return images.size - all.size + 1 }
        val night = art.night(design.nightScene, design.nightDigits)
        val hours = add((0..9).map { FaceContainer.image(cut(art.digits, it * W, 0, W, art.height), W, art.height) })
        val minutes = add((0..9).map { FaceContainer.image(cut(art.digits, it * W, art.height, W, art.height), W, art.height) })
        val thin = add((0..9).map { FaceContainer.image(cut(night.digits, it * W, 0, W, art.nightHeight), W, art.nightHeight) })
        val dim = add(listOf(image(PictureFaces.pixels(night.behind), SIZE, 0, 0)))
        fun line(unit: Int, x: Int, y: Int, first: Int, gap: Int) = FaceParams.of(1 to unit, 2 to 1, 3 to FaceParams.of(
            1 to FaceParams.of(1 to x, 2 to y, 4 to FaceParams.of(1 to 2, 2 to FaceParams.of(1 to first, 2 to 10))), 4 to gap, 5 to 1))
        val gap = X[1] - X[0] - W
        val lines = mutableListOf(line(0, X[0], TOP, hours, gap), line(1, X[2], TOP, minutes, gap))
        art.moving?.takeIf { art.moves }?.let { m ->
            val (x, y, w, h) = art.movingAt; val behind = art.movingAt[5] == 1
            val first = add((0..9).map { k -> cut(m, 0, k % art.movingAt[4] * h, w, h).let { if (behind) image(it, w, x, y) else FaceContainer.image(it, w, h) } })
            // The tens of the seconds fall off the left edge; the ones are what is seen. Drawn first, they are behind the time.
            lines.add(if (behind) 0 else 2, line(2, x - w, y, first, 0))
        }
        fun digital(all: List<FaceParams>) = FaceParams.of(1 to FaceParams().apply { all.forEach { add(1, it) } })
        val params = TreeMap<Int, FaceParams>()
        params[3] = FaceParams.of(1 to FaceParams.of(1 to 2, 2 to FaceParams.of(1 to 2, 2 to 1)), 2 to 1)
        params[4] = digital(lines)
        val asleep = digital(listOf(line(0, X[0], TOP, thin, gap), line(1, X[2], TOP, thin, gap)))
        val clear by lazy { add(listOf(FaceContainer.image(IntArray(64), 8, 8))) }
        /** A clear hour hand that never turns: its cap, [b], is drawn over the digits. */
        fun before(b: Bitmap, x: Int = art.frontAt[0], y: Int = art.frontAt[1]): FaceParams { val hand = clear; val cap = add(listOf(FaceContainer.image(PictureFaces.pixels(b), b.width, b.height)))
            return FaceParams.of(1 to FaceParams.of(1 to SIZE / 2, 2 to SIZE / 2, 4 to FaceParams.of(1 to FaceParams.of(1 to 4, 2 to 4), 2 to hand),
                5 to FaceParams.of(1 to FaceParams.of(1 to x, 2 to y), 2 to cap), 6 to 0f, 7 to 360f)) }
        if (!art.frontMoves) art.front?.let { params.getValue(4).add(2, before(it)) }
        else if (!art.moves) art.moving?.let { params.getValue(4).add(2, before(it, art.movingAt[0], art.movingAt[1])) }
        night.before?.let { asleep.add(2, before(it)) }
        params[10] = FaceParams.of(1 to asleep, 4 to dim)
        return QuickLz.compressFace(FaceContainer(faceHeader(design.style.id), params, images).pack())
    }

    /** The face file for [design], in the first GTR's layout, where each place of the time can have pictures of its own. */
    fun build(context: Context, design: FaceDesign): ByteArray {
        if (design.live) return buildLive(context, design)
        val art = load(context, design.palette) ?: error("This build has no ${design.style.title} pictures")
        val listed = Bitmap.createScaledBitmap(art.at(LocalTime.of(10, 9), true), LISTED, LISTED, true)
        val images = ArrayList<ByteArray>()
        images += image(PictureFaces.pixels(art.ground), SIZE, 0, 0)
        images += image(PictureFaces.pixels(listed), LISTED, 0, 0)
        for (p in 0..3) for (n in 0 until COUNT[p]) {
            val r = art.from(p, n)
            images += image(IntArray(W * art.height).also { art.times.getPixels(it, 0, W, r.left, r.top, W, art.height) }, W, X[p], TOP)
        }
        return QuickLz.compressFace(OldFace.pack(design.style.id, params(), images))
    }

    /** The ground and the watch's list picture, then the hours' and minutes' places with where each one's pictures start. */
    internal fun params(): TreeMap<Int, FaceParams> {
        var first = 2
        val places = COUNT.mapIndexed { p, n -> FaceParams.of(1 to X[p], 2 to TOP, 3 to first, 4 to 10).also { first += n } }
        return TreeMap<Int, FaceParams>().apply {
            put(2, FaceParams.of(1 to FaceParams.of(1 to 0, 2 to 0, 3 to 0), 3 to FaceParams.of(1 to 0, 2 to 0, 3 to 1)))
            put(3, FaceParams.of(1 to FaceParams.of(1 to places[0], 2 to places[1]), 2 to FaceParams.of(1 to places[2], 2 to places[3])))
        }
    }

    /** 16-bit pixels with a small fixed pattern of light and dark, going on across pictures, so skies don't show steps. */
    private fun image(px: IntArray, w: Int, x0: Int, y0: Int): ByteArray {
        for (i in px.indices) {
            val p = px[i]
            if (p and 0xFFFFFF == 0) continue
            val t = BAYER[((i / w + y0) and 3) * 4 + ((i % w + x0) and 3)]
            fun ch(v: Int, step: Int) = (v + t * step / 16).coerceAtMost(255)
            px[i] = (0xFF shl 24) or (ch(p shr 16 and 255, 8) shl 16) or (ch(p shr 8 and 255, 4) shl 8) or ch(p and 255, 8)
        }
        return FaceContainer.image16(px, w, px.size / w)
    }
}

internal val BAYER = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)
