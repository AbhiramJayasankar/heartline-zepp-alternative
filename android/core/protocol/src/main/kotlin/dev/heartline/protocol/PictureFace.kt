package dev.heartline.protocol

/** Live time on a [pictureFace]: ten digit images of [w] by [h] ARGB pixels, and where the hours and minutes start. */
class PictureDigits(val images: List<IntArray>, val w: Int, val h: Int, val hourX: Int, val minuteX: Int, val y: Int, val spacing: Int = 0)

/** An image reduced to 256 colours: a palette (RGB) and one index a pixel. */
class Indexed(val palette: IntArray, val pixels: ByteArray, val w: Int, val h: Int) {
    /** The colour the watch shows at a pixel. */
    fun at(i: Int): Int = palette[pixels[i].toInt() and 255] or (0xFF shl 24)

    /**
     * As a 16-bit image, or the part of it in rows [from] to [to] and columns [left] to [right]. The watch also takes
     * a face with 8-bit palette images (format 0x64) but draws their bytes as 32-bit colour, which shows as stripes
     * (photo of the watch, 2026-12-24).
     */
    fun blob(left: Int = 0, from: Int = 0, right: Int = w, to: Int = h): ByteArray =
        FaceContainer.image16(IntArray((right - left) * (to - from)) { at((from + it / (right - left)) * w + left + it % (right - left)) }, right - left, to - from)

    /** The colours in [box] that show on the round screen, most common first, as places in the palette. */
    fun common(box: IntArray = intArrayOf(0, 0, w, h)): List<Int> {
        val n = IntArray(256)
        for (y in box[1] until box[3]) for (x in box[0] until box[2]) if (onScreen(x, y)) n[pixels[y * w + x].toInt() and 255]++
        return n.indices.filter { n[it] > 0 }.sortedByDescending { n[it] }
    }

    /** Inside the round screen, but for its last two pixels: their softened edge would stretch every piece out to the rim. */
    private fun onScreen(x: Int, y: Int): Boolean { val dx = 2 * x - w + 1; val dy = 2 * y - h + 1; return dx * dx + dy * dy <= (w - 4) * (w - 4) }

    /**
     * At most [most] boxes (left, top, right, bottom) that hold every pixel on the round screen that isn't [ground], with
     * as little else as can be: the box that gains most from being cut in two, across or down, is cut, over and over.
     */
    fun pieces(ground: Int, most: Int, within: IntArray = intArrayOf(0, 0, w, h)): List<IntArray> {
        val g = ground.toByte()
        class Piece(val box: IntArray, val gain: Int, val parts: List<IntArray>)
        /** The box shrunk to what shows in it, and its best cut. */
        fun piece(l: Int, t: Int, r: Int, b: Int): Piece? {
            val rowL = IntArray(b - t) { w }; val rowR = IntArray(b - t); val colT = IntArray(r - l) { h }; val colB = IntArray(r - l)
            for (y in t until b) for (x in l until r) if (pixels[y * w + x] != g && onScreen(x, y)) {
                if (x < rowL[y - t]) rowL[y - t] = x; rowR[y - t] = x + 1
                if (y < colT[x - l]) colT[x - l] = y; colB[x - l] = y + 1
            }
            /** Along one side: the boxes before and after each cut, from the lines' extents ([lo], [hi]) counted from [from]. */
            fun cuts(lo: IntArray, hi: IntArray, from: Int): Pair<IntArray, List<IntArray>>? {
                val n = lo.size
                fun sweep(order: IntProgression): Array<IntArray?> {
                    val out = arrayOfNulls<IntArray>(n); var cur: IntArray? = null
                    for (i in order) {
                        if (hi[i] > 0) cur = cur?.let { intArrayOf(minOf(it[0], lo[i]), minOf(it[1], from + i), maxOf(it[2], hi[i]), maxOf(it[3], from + i + 1)) } ?: intArrayOf(lo[i], from + i, hi[i], from + i + 1)
                        out[i] = cur
                    }
                    return out
                }
                val before = sweep(0 until n); val after = sweep(n - 1 downTo 0)
                val whole = before[n - 1] ?: return null
                var best = area(whole); var parts = emptyList<IntArray>()
                for (i in 0 until n - 1) { val p = before[i]; val q = after[i + 1]; if (p != null && q != null && area(p) + area(q) < best) { best = area(p) + area(q); parts = listOf(p, q) } }
                return whole to parts
            }
            fun turned(b: IntArray) = intArrayOf(b[1], b[0], b[3], b[2])
            val across = cuts(rowL, rowR, t) ?: return null
            val down = cuts(colT, colB, l)!!.second.map(::turned)
            val best = listOf(across.second, down).filter { it.isNotEmpty() }.minByOrNull { it.sumOf(::area) } ?: emptyList()
            return Piece(across.first, if (best.isEmpty()) 0 else area(across.first) - best.sumOf(::area), best)
        }
        val out = mutableListOf(piece(within[0], within[1], within[2], within[3]) ?: return emptyList())
        while (out.size < most) {
            val p = out.maxBy { it.gain }
            if (p.gain < w) break   // under a line's worth: not worth another picture
            out.remove(p); p.parts.forEach { (l, t, r, b) -> piece(l, t, r, b)?.let(out::add) }
        }
        return out.map { it.box }
    }

    /**
     * How to put the picture together in at most [most] draws: over the ground colour, [fills] of one other colour, and on
     * those the [pieces] that are sent as they are. A fill is one tile drawn [TILES] by [TILES] times, so a card or a black
     * bar costs a ninth of itself.
     */
    class Plan(val ground: Int, val fills: List<Pair<IntArray, Int>>, val pieces: List<IntArray>, val pixels: Int)

    fun plan(most: Int): Plan = common().take(2).map { ground ->
        val fills = mutableListOf<Pair<IntArray, Int>>(); val done = mutableListOf<IntArray>()
        val cut = pieces(ground, minOf(most, 28)).sortedByDescending(::area)
        var draws = cut.size
        for (b in cut) {
            val room = most - draws - TILES * TILES + 1
            if (area(b) < 6000 || room < 1) { done += b; continue }
            val colour = common(b).first()
            val parts = pieces(colour, minOf(room, 12), b)
            // A draw costs about 54 bytes of its own, 27 pixels' worth.
            if (tile(b).let { it.first * it.second } + parts.sumOf(::area) + 27 * (TILES * TILES + parts.size) < area(b) * 9 / 10) {
                fills += b to colour; done += parts; draws += TILES * TILES + parts.size - 1
            } else done += b
        }
        Plan(ground, fills, done, fills.sumOf { (b, _) -> tile(b).let { it.first * it.second } } + done.sumOf(::area))
    }.minBy { it.pixels }

    private fun area(b: IntArray) = (b[2] - b[0]) * (b[3] - b[1])

    companion object {
        /** A fill's tile goes this many times across and down. */
        const val TILES = 3
        fun tile(b: IntArray) = Pair((b[2] - b[0] + TILES - 1) / TILES, (b[3] - b[1] + TILES - 1) / TILES)
    }
}

/**
 * The [colours] (256 at most) that suit [argb] best (median cut over its colours, 6 bits a channel), and the picture in them.
 * [dither] spreads what each pixel is off by over its neighbours: right for photos, whose skies would band, but it
 * costs compression, so a screenshot goes without.
 */
fun quantize(argb: IntArray, w: Int, h: Int, dither: Boolean, colours: Int = 256): Indexed {
    val n = IntArray(1 shl 18); val sr = LongArray(1 shl 18); val sg = LongArray(1 shl 18); val sb = LongArray(1 shl 18)
    for (p in argb) {
        val r = p shr 16 and 255; val g = p shr 8 and 255; val b = p and 255
        val k = (r shr 2 shl 12) or (g shr 2 shl 6) or (b shr 2)
        n[k]++; sr[k] += r.toLong(); sg[k] += g.toLong(); sb[k] += b.toLong()
    }
    val bins = IntArray(n.count { it > 0 })
    val rgb = IntArray(n.size)
    var at = 0
    for (k in n.indices) if (n[k] > 0) {
        bins[at++] = k
        rgb[k] = ((sr[k] / n[k]).toInt() shl 16) or ((sg[k] / n[k]).toInt() shl 8) or (sb[k] / n[k]).toInt()
    }
    class Box(val start: Int, val end: Int) {
        var count = 0L
        var shift = 16
        val weight: Double
        init {
            if (start == end) throw NoSuchElementException()
            var span = -1
            for (bits in 16 downTo 0 step 8) {
                var lo = 255
                var hi = 0
                for (i in start until end) {
                    val v = rgb[bins[i]] shr bits and 255
                    lo = minOf(lo, v)
                    hi = maxOf(hi, v)
                }
                if (hi - lo > span) { span = hi - lo; shift = bits }
            }
            for (i in start until end) count += n[bins[i]]
            weight = if (end - start < 2) -1.0 else span * Math.sqrt(count.toDouble())
        }
    }
    val boxes = java.util.PriorityQueue<Box>(colours, compareByDescending { it.weight })
    boxes += Box(0, bins.size)
    val scratch = IntArray(bins.size)
    val offsets = IntArray(256)
    while (boxes.size < colours && boxes.peek()!!.weight > 0) {
        val b = boxes.poll()!!
        // Stable counting sort preserves the previous axis's ordering for tied colours.
        offsets.fill(0)
        for (i in b.start until b.end) offsets[rgb[bins[i]] shr b.shift and 255]++
        var next = b.start
        for (i in offsets.indices) {
            val size = offsets[i]
            offsets[i] = next
            next += size
        }
        for (i in b.start until b.end) {
            val k = bins[i]
            scratch[offsets[rgb[k] shr b.shift and 255]++] = k
        }
        scratch.copyInto(bins, b.start, b.start, b.end)
        var seen = 0L
        var cut = b.start
        while (cut < b.end - 1) { seen += n[bins[cut++]]; if (seen * 2 >= b.count) break }
        boxes += Box(b.start, cut)
        boxes += Box(cut, b.end)
    }
    val palette = IntArray(256)
    boxes.forEachIndexed { i, box ->
        fun mean(bits: Int): Int {
            var sum = 0L
            for (j in box.start until box.end) {
                val k = bins[j]
                sum += (rgb[k] shr bits and 255).toLong() * n[k]
            }
            return (sum / box.count).toInt()
        }
        // As the watch shows it, in 16-bit colour, so dithering makes up for that too.
        fun step(v: Int, bits: Int) = (v shr (8 - bits)).let { (it shl (8 - bits)) or (it shr (2 * bits - 8)) }
        palette[i] = (step(mean(16), 5) shl 16) or (step(mean(8), 6) shl 8) or step(mean(0), 5)
    }
    val used = boxes.size
    val near = ShortArray(1 shl 18) { -1 }
    // Bound each palette colour's distance to a 16-wide RGB cube by its nearest and
    // farthest points. Only discard colours that cannot win, preserving ties in palette order.
    val all = IntArray(used) { it }
    val candidates = arrayOfNulls<IntArray>(4096)
    fun candidatesFor(r: Int, g: Int, b: Int): IntArray {
        // A small icon seldom visits the same cube twice.
        if (argb.size < 4096 || used <= 16) return all
        val cell = (r shr 4 shl 8) or (g shr 4 shl 4) or (b shr 4)
        candidates[cell]?.let { return it }
        var limit = Int.MAX_VALUE
        val lower = IntArray(used)
        fun delta(v: Int, channel: Int) = kotlin.math.abs(2 * v - (2 * (channel and 240) + 15))
        fun squared(v: Int) = v * v
        for (i in 0 until used) {
            val c = palette[i]
            val x = delta(c shr 16, r)
            val y = delta(c shr 8 and 255, g)
            val z = delta(c and 255, b)
            limit = minOf(limit, 3 * squared(x + 15) + 6 * squared(y + 15) + 2 * squared(z + 15))
            lower[i] = 3 * squared(maxOf(0, x - 15)) + 6 * squared(maxOf(0, y - 15)) + 2 * squared(maxOf(0, z - 15))
        }
        var count = 0
        for (i in lower.indices) if (lower[i] <= limit) lower[count++] = i
        return lower.copyOf(count).also { candidates[cell] = it }
    }
    fun nearest(r: Int, g: Int, b: Int): Int {
        val k = (r shr 2 shl 12) or (g shr 2 shl 6) or (b shr 2)
        if (near[k] >= 0) return near[k].toInt()
        var best = 0; var bestD = Int.MAX_VALUE
        for (i in candidatesFor(r, g, b)) {
            val c = palette[i]; val dr = (c shr 16) - r; val dg = (c shr 8 and 255) - g; val db = (c and 255) - b
            val d = 3 * dr * dr + 6 * dg * dg + 2 * db * db
            if (d < bestD) { bestD = d; best = i }
        }
        near[k] = best.toShort()
        return best
    }
    val out = ByteArray(w * h)
    if (!dither) {
        for (i in argb.indices) { val p = argb[i]; out[i] = nearest(p shr 16 and 255, p shr 8 and 255, p and 255).toByte() }
        return Indexed(palette, out, w, h)
    }
    // Floyd and Steinberg's spread: 7, 3, 5 and 1 sixteenths to the right and the row below.
    val want = IntArray(3)
    var row = Array(3) { FloatArray(w + 2) }; var next = Array(3) { FloatArray(w + 2) }
    for (y in 0 until h) {
        for (x in 0 until w) {
            val p = argb[y * w + x]
            // Black stays black, so the corners outside the round screen don't pick up specks.
            if (p and 0xFFFFFF == 0) { out[y * w + x] = nearest(0, 0, 0).toByte(); continue }
            for (c in 0..2) want[c] = ((p shr (16 - 8 * c) and 255) + row[c][x + 1]).toInt().coerceIn(0, 255)
            val i = nearest(want[0], want[1], want[2])
            out[y * w + x] = i.toByte()
            for (c in 0 until 3) {
                val off = (want[c] - (palette[i] shr (16 - 8 * c) and 255)).toFloat()
                row[c][x + 2] += off * 7 / 16; next[c][x] += off * 3 / 16; next[c][x + 1] += off * 5 / 16; next[c][x + 2] += off / 16
            }
        }
        val t = row; row = next; next = t.also { a -> a.forEach { it.fill(0f) } }
    }
    return Indexed(palette, out, w, h)
}

private const val SMALLEST_FACE = 80_000

/** The start of a face file in the GTR 2's layout, for face [id]. */
fun faceHeader(id: Long): ByteArray {
    val header = ByteArray(FaceContainer.HEADER_SIZE) { 0xFF.toByte() }
    "55494848 0200 ffffffffff 01 4ada0000 3b00".replace(" ", "").chunked(2).forEachIndexed { i, s -> header[i] = s.toInt(16).toByte() }
    for (k in 0 until 4) header[18 + k] = (id shr (8 * k)).toByte()
    "18720d00ffffffffffff00000000".chunked(2).forEachIndexed { i, s -> header[22 + i] = s.toInt(16).toByte() }
    header[75] = 1
    for (k in 76 until 84) header[k] = 0
    "30000000".chunked(2).forEachIndexed { i, s -> header[84 + i] = s.toInt(16).toByte() }
    return header
}

/** The most pictures [pictureFace] has the watch draw. It loaded 60 of 60 faces of 23 and 44 draws (2026-12-24). */
const val PICTURE_PIECES = 48

/**
 * A face that is one picture, filling the screen, with the time over it when [time] is given. [preview] is what the
 * watch's own face list shows; without one the list shows a piece of the picture, which costs nothing to send.
 *
 * How long the watch takes to save a face goes by its unpacked size. So a picture without the time goes as its most
 * common colour for the ground and, on it, pieces cut to what isn't that colour, each placed as a data field's icon. With
 * the time it is one background, so the digits stay on top.
 */
fun pictureFace(id: Long, picture: Indexed, preview: Indexed?, time: PictureDigits? = null, pieces: Int = PICTURE_PIECES): ByteArray {
    val header = faceHeader(id)
    val plan = if (time != null) null else picture.plan(pieces).takeIf { it.fills.isNotEmpty() || it.pieces.isNotEmpty() }
    val images = mutableListOf<ByteArray>()
    val draws = mutableListOf<IntArray>()   // x, y and the image's number
    if (plan == null) images += picture.blob()
    plan?.fills?.forEach { (box, colour) ->
        val (tw, th) = Indexed.tile(box)
        images += FaceContainer.image16(IntArray(tw * th) { picture.palette[colour] }, tw, th)
        for (j in 0 until Indexed.TILES) for (i in 0 until Indexed.TILES) draws += intArrayOf(minOf(box[0] + i * tw, box[2] - tw), minOf(box[1] + j * th, box[3] - th), images.size)
    }
    plan?.pieces?.forEach { (l, t, r, b) -> images += picture.blob(l, t, r, b); draws += intArrayOf(l, t, images.size) }
    val params = java.util.TreeMap<Int, FaceParams>()
    if (time != null) {
        val first = images.size + 1
        time.images.forEach { images += FaceContainer.image(it, time.w, time.h) }
        fun digits() = FaceParams.of(1 to FaceParams().apply {
            for ((unit, x) in listOf(0 to time.hourX, 1 to time.minuteX)) add(1, FaceParams.of(1 to unit, 2 to 1, 3 to FaceParams.of(
                1 to FaceParams.of(1 to x, 2 to time.y, 4 to FaceParams.of(1 to 2, 2 to FaceParams.of(1 to first, 2 to 10))), 4 to time.spacing, 5 to 1)))
        })
        params[4] = digits()
        params[10] = FaceParams.of(1 to digits())   // the always-on screen: the time alone, on black
    }
    if (preview != null) images += preview.blob()
    val listImage = if (preview != null) images.size else 1
    // The watch could not map the file of a 10 KB face ("create link map failed 17" in its log, 7 of 7), then kept it locked and
    // then refused every face until it restarted; faces of 80 KB were fine. So a nearly empty screen gets a blank picture.
    val short = SMALLEST_FACE - images.sumOf { it.size }
    if (short > 0) images += FaceContainer.image16(IntArray(200 * (short / 400 + 1)), 200, short / 400 + 1)
    val listed = FaceParams.of(1 to 2, 2 to FaceParams.of(1 to listImage, 2 to 1))
    params[3] = if (plan == null) FaceParams.of(1 to listed, 2 to 1)
        else FaceParams.of(1 to listed, 3 to FaceContainer.rgb565(picture.palette[plan.ground]).toLong())  // the ground is a 16-bit colour too (photo, 2026-12-24)
    params[5] = FaceParams().apply {
        // The type (1, battery) only has to be one the watch knows: with an icon and no number, the icon is all it draws.
        draws.forEach { (x, y, image) -> add(3, FaceParams.of(1 to 1, 7 to FaceParams.of(1 to FaceParams.of(1 to x, 2 to y), 2 to image))) }
    }
    return FaceContainer(header, params, images).pack()
}

/** [text] in pieces of at most [maxBytes] UTF-8 bytes, broken at spaces or line ends where there are any. */
fun textPieces(text: String, maxBytes: Int): List<String> {
    val out = ArrayList<String>()
    var rest = text.trim()
    while (rest.toByteArray().size > maxBytes) {
        var end = 0; var bytes = 0
        while (end < rest.length) {
            val cp = rest.codePointAt(end); val n = String(Character.toChars(cp)).toByteArray().size
            if (bytes + n > maxBytes) break
            bytes += n; end += Character.charCount(cp)
        }
        val space = rest.substring(0, end).indexOfLast { it.isWhitespace() }
        val at = if (space > end / 2) space else end
        out += rest.substring(0, at).trim(); rest = rest.substring(at).trim()
    }
    if (rest.isNotEmpty()) out += rest
    return out
}
