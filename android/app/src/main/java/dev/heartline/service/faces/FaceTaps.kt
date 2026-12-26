package dev.heartline.service.faces

import android.graphics.Bitmap
import dev.heartline.protocol.FaceParams
import java.util.TreeMap
import kotlin.math.roundToInt

/**
 * A Weave face whose places open the watch's apps when tapped. It goes in the first GTR's layout ([dev.heartline.protocol.OldFace]):
 * the only one whose tap boxes do anything on this watch, and one without places to change or an always-on screen. That
 * layout knows fewer values, each once a face, so [layout] leaves out what it can't show and the page's preview is what goes.
 */
object FaceTaps {
    /** The values the layout has, by [FaceComplications.valueKey]. */
    private val KNOWN = setOf("heart", "steps", "battery", "calories", "temp", "distance", "date")
    /** The two it can fill a ring for. */
    private val FILLS = setOf("steps", "battery")

    /** Whether a tappable face can show [k] at all. */
    fun shows(k: ComplicationKind) = k.type == null && !k.date || FaceComplications.valueKey(k) in KNOWN

    /** Whether [k] can go beside [others]: a value goes once, so a second place with it would stay empty. */
    fun fits(k: ComplicationKind, others: Collection<Complication>) = shows(k) && (k.type == null && !k.date ||
        others.none { o -> FaceComplications.kind(o.kind)?.let { FaceComplications.valueKey(it) } == FaceComplications.valueKey(k) })

    /** What of [slots] a tappable face shows. A ring it can't fill becomes the ring with a dot. */
    fun layout(slots: Map<String, Complication>): FaceLayout {
        val out = LinkedHashMap<String, Complication>()
        for ((slot, c) in slots) {
            val k = FaceComplications.kind(c.kind) ?: continue
            if (!fits(k, out.values)) continue
            out[slot] = if (c.style == ComplicationStyle.FILL_RING && FaceComplications.valueKey(k) !in FILLS) c.copy(style = ComplicationStyle.DOT_RING) else c
        }
        return FaceLayout(out, bare = true)
    }

    /** The app a tap opens, as the wearer knows it; null for a place that opens none. */
    fun opens(k: ComplicationKind, layout: FaceLayout): String? = when (box(k, layout)) { 1 -> "Activity"; 2 -> "Heart rate"; 3 -> "Weather"; 4 -> "Power saving"; else -> null }

    /** The tap box a kind gets: there is one for activity, which steps have first claim to. */
    private fun box(k: ComplicationKind, layout: FaceLayout): Int? {
        val key = FaceComplications.valueKey(k)
        fun has(other: String) = layout.slots.values.any { c -> FaceComplications.kind(c.kind)?.let { FaceComplications.valueKey(it) } == other }
        return when (key) {
            "steps" -> 1
            "calories" -> 1.takeIf { !has("steps") }
            "distance" -> 1.takeIf { !has("steps") && !has("calories") }
            "heart" -> 2.takeIf { k.type != null }   // the picture of a heart is called that too
            "temp" -> 3
            "battery" -> 4
            else -> null
        }
    }

    /**
     * The face's blocks and pictures. [still] is everything that doesn't change, [preview] the face list's picture. The time is
     * either [digits], ten of them, with [rows] where the hours and minutes start, [step] apart, or [hands]: hour, minute and
     * second, each pointing up, with its pivot. Pictures count from 0. What the layout draws was seen on the watch (2026-12-24).
     */
    fun build(layout: FaceLayout, spots: Map<String, Spot>, parts: ComplicationParts, still: ByteArray, preview: ByteArray,
              digits: List<ByteArray>, rows: List<Pair<Int, Int>>, step: Int, hands: List<Triple<ByteArray, Int, Int>> = emptyList()): Pair<TreeMap<Int, FaceParams>, List<ByteArray>> {
        val images = mutableListOf(still, preview)
        images += digits
        val firstHand = images.size
        images += hands.map { it.first }
        val known = HashMap<List<Any>, Int>()
        fun strip(key: List<Any>, make: () -> List<Bitmap>, colour: Int) = known.getOrPut(key + colour) { images.size.also { make().forEach { images += FaceComplications.image(it, colour) } } }
        fun numbers(size: Int, colour: Int) = strip(listOf("digits", size), { (0 until 10).map { parts.glyphs(size).digit(it) } }, colour)
        fun extra(what: String, size: Int, colour: Int) = strip(listOf(what, size), { listOf(parts.glyphs(size).extra(what)) }, colour)
        val out = TreeMap<Int, FaceParams>()
        fun block(n: Int) = out.getOrPut(n) { FaceParams() }
        block(2).add(1, picture(0, 0, 0)).add(3, picture(0, 0, 1))
        rows.forEachIndexed { r, (x, y) -> block(3).add(r + 1, FaceParams.of(1 to range(x, y, 2, 10), 2 to range(x + step, y, 2, 10))) }
        hands.forEachIndexed { n, (_, px, py) -> block(10).add(n + 1, FaceParams.of(1 to 0, 2 to 0, 3 to FaceParams.of(1 to 0, 2 to 0), 4 to FaceParams.of(1 to 0, 2 to 0),
            5 to picture(px, py, firstHand + n))) }
        val taps = TreeMap<Int, FaceParams>()
        for ((slot, c) in layout.slots) {
            val k = FaceComplications.kind(c.kind) ?: continue
            val at = spots[slot] ?: continue
            val sh = FaceComplications.Shades(c.colour)
            val key = FaceComplications.valueKey(k)
            box(k, layout)?.let { taps[it] = FaceParams.of(1 to zone(FaceComplications.shapes(FaceLayout(mapOf(slot to c)), spots, parts.scale).single())) }
            if (k.type == null && !k.date) continue   // a picture: it is in the still part
            val n = FaceComplications.numberAt(k, c, at, parts)
            val g = parts.glyphs(n.size)
            val ink = numbers(n.size, sh.main)
            // 72 centres it in its box, across and down.
            fun number(wide: Int) = FaceParams.of(1 to (n.mid - wide / 2f).roundToInt(), 2 to n.top, 3 to (n.mid + wide / 2f).roundToInt(), 4 to n.top + n.height, 5 to 72, 6 to 1, 7 to ink, 8 to 10)
            val room = (k.maxDigits + 1) * (g.digitW + 1)
            when (key) {
                "calories" -> block(4)[2] = number(room)
                "heart" -> block(4)[3] = number(room)
                "distance" -> block(4)[4] = FaceParams.of(1 to number(room + g.width(".")), 2 to strip(listOf("clear"), { listOf(clear()) }, 0), 3 to extra(".", n.size, sh.main))
                "steps" -> {
                    block(4)[5] = FaceParams.of(1 to number(room))
                    if (c.style == ComplicationStyle.FILL_RING) block(7)[3] = scale(at, parts.scale, sh.fill)
                }
                "battery" -> {
                    block(9)[1] = number(room)
                    // The layout's own battery ring (7) takes the number away, so the fill is one of ten pictures (2).
                    if (c.style == ComplicationStyle.FILL_RING) {
                        val r = 52.5f * parts.scale * at.z; val wide = 8.5f * parts.scale * at.z; val half = (r + wide / 2 + 1).roundToInt()
                        block(9)[2] = range(at.x.roundToInt() - half, at.y.roundToInt() - half, images.size, 10)
                        for (tenth in 0 until 10) images += FaceComplications.fill(half * 2, r, wide, sh.fill, if (tenth == 9) 1f else (tenth + 0.5f) / 10)
                    }
                }
                "temp" -> { val minus = extra("-", n.size, sh.main); val degree = extra("°", n.size, sh.main)
                    block(6)[2] = FaceParams.of(1 to number(room + g.width("°")), 3 to FaceParams.of(1 to 0, 2 to minus, 3 to degree, 4 to minus)) }
                "date" -> {
                    val days = strip(listOf("days", n.daySize), { (0 until 7).map { parts.words(n.daySize).word(it) } }, sh.icon)
                    block(5)[1] = FaceParams.of(1 to FaceParams.of(3 to number(room)), 3 to 1, 4 to 1)   // without 3 neither the day nor the weekday showed
                    block(5)[2] = range(n.dayX, n.dayY, days, 7)
                }
            }
        }
        // In the file a block's parts go by number.
        out.values.forEach { b -> b.entries.sortBy { it.first } }
        if (taps.isNotEmpty()) out[16] = FaceParams().also { t -> taps.forEach { (n, z) -> t.add(n, z) } }
        return out to images
    }

    private fun picture(x: Int, y: Int, image: Int) = FaceParams.of(1 to x, 2 to y, 3 to image)
    private fun range(x: Int, y: Int, first: Int, count: Int) = FaceParams.of(1 to x, 2 to y, 3 to first, 4 to count)
    private fun clear() = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)

    /** A ring the watch fills as the value grows, over the still part's track (0 at 12 o'clock, clockwise). */
    private fun scale(at: Spot, parts: Float, colour: Int) = (52.5f * parts * at.z).roundToInt().let { r ->
        FaceParams.of(1 to at.x.roundToInt(), 2 to at.y.roundToInt(), 3 to r, 4 to r, 5 to 220, 6 to 500, 7 to (8.5f * parts * at.z).roundToInt(), 8 to (colour.toLong() and 0xFFFFFFFFL), 9 to 0) }

    /** The box round a place: a little more than it covers, as a fingertip is wide. */
    private fun zone(s: FloatArray): FaceParams {
        val b = if (s.size == 3) floatArrayOf(s[0] - s[2], s[1] - s[2], s[0] + s[2], s[1] + s[2]) else s.copyOf(4)
        val x = (b[0] - 6).toInt().coerceAtLeast(0); val y = (b[1] - 6).toInt().coerceAtLeast(0)
        return FaceParams.of(1 to x, 2 to y, 3 to (b[2] + 6).toInt().coerceAtMost(454) - x, 4 to (b[3] + 6).toInt().coerceAtMost(454) - y)
    }
}
