package dev.heartline.protocol

/**
 * A parameter block of a GTR 2 face: protobuf-like entries in file order. A value is a [Long], a [Float] or a child
 * [FaceParams]; a key can repeat (a list). Image references count from 1. The same reading as
 * `watchfaces/gt2face.py` (decode_params / encode_params).
 */
class FaceParams(val entries: MutableList<Pair<Int, Any>> = mutableListOf()) {
    operator fun get(key: Int): Any? = entries.firstOrNull { it.first == key }?.second
    fun all(key: Int): List<Any> = entries.filter { it.first == key }.map { it.second }
    fun child(key: Int): FaceParams? = get(key) as? FaceParams

    /** Sets [key] to one value, replacing every value it had (at the first one's place). */
    operator fun set(key: Int, value: Any) {
        val at = entries.indexOfFirst { it.first == key }
        entries.removeAll { it.first == key }
        if (at < 0) entries.add(key to norm(value)) else entries.add(at, key to norm(value))
    }

    /** Adds one more value for [key], after the others. */
    fun add(key: Int, value: Any): FaceParams = apply { entries.add(key to norm(value)) }
    fun remove(key: Int) { entries.removeAll { it.first == key } }

    fun encode(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        for ((key, value) in entries) when (value) {
            is FaceParams -> { val c = value.encode(); varint(out, (key shl 3 or 2).toLong()); varint(out, c.size.toLong()); out.write(c) }
            is Float -> { varint(out, (key shl 3 or 5).toLong()); val b = java.lang.Float.floatToIntBits(value); for (i in 0 until 4) out.write(b shr (8 * i) and 255) }
            else -> { varint(out, (key shl 3).toLong()); varint(out, value as Long) }
        }
        return out.toByteArray()
    }

    override fun equals(other: Any?) = other is FaceParams && other.entries == entries
    override fun hashCode() = entries.hashCode()
    override fun toString() = entries.joinToString(", ", "{", "}") { "${it.first}: ${it.second}" }

    companion object {
        private fun norm(v: Any): Any = when (v) { is Int -> v.toLong(); is Double -> v.toFloat(); else -> v }

        /** Builds a block from pairs; Int and Double values become Long and Float. */
        fun of(vararg pairs: Pair<Int, Any>) = FaceParams(pairs.map { it.first to norm(it.second) }.toMutableList())

        fun decode(buf: ByteArray, from: Int = 0, to: Int = buf.size): FaceParams {
            val out = FaceParams()
            var at = from
            while (at < to) {
                val (desc, a1) = readVarint(buf, at); at = a1
                val key = (desc ushr 3).toInt()
                if (desc and 5L != 0L) {
                    out.entries.add(key to java.lang.Float.intBitsToFloat(buf.i32(at))); at += 4
                } else {
                    val (v, a2) = readVarint(buf, at); at = a2
                    if (desc and 2L != 0L) { out.entries.add(key to decode(buf, at, at + v.toInt())); at += v.toInt() }
                    else out.entries.add(key to v)
                }
            }
            return out
        }

        private fun readVarint(buf: ByteArray, from: Int): Pair<Long, Int> {
            var v = 0L; var shift = 0; var at = from
            while (true) {
                val b = buf[at++].toInt() and 255
                v = v or ((b and 0x7F).toLong() shl shift); shift += 7
                if (b and 0x80 == 0) break
            }
            return v to at
        }

        private fun varint(out: java.io.ByteArrayOutputStream, value: Long) {
            var v = value
            while (true) {
                val b = (v and 0x7F).toInt(); v = v ushr 7
                if (v != 0L) out.write(b or 0x80) else { out.write(b); return }
            }
        }
    }
}

/**
 * The "UIHH" version 2 container of a GTR 2 / GTR 2e face (uncompressed): an 88-byte header, a parameter index and
 * blocks, then an image table and the images. See `watchfaces/gt2face.py` for the layout and its sources.
 */
class FaceContainer(val header: ByteArray, val params: java.util.TreeMap<Int, FaceParams>, val images: MutableList<ByteArray>) {

    /** Adds an image; returns its id as parameters refer to it (from 1). */
    fun addImage(blob: ByteArray): Int { images.add(blob); return images.size }

    /** The face as an uncompressed file. */
    fun pack(): ByteArray {
        val blocks = params.map { (k, v) -> k to v.encode() }
        val index = FaceParams.of(1 to FaceParams.of(1 to blocks.sumOf { it.second.size }, 2 to images.size + 1))
        var at = 0
        for ((k, b) in blocks) { index.add(k, FaceParams.of(1 to at, 2 to b.size)); at += b.size }
        val indexBlob = index.encode()
        val out = java.io.ByteArrayOutputStream()
        out.write(indexBlob)
        blocks.forEach { out.write(it.second) }
        var off = 1L   // offsets count from one FF byte before the first image
        for (img in images) { out.write(le32(off)); off += img.size }
        out.write(0xFF)
        images.forEach { out.write(it) }
        val body = out.toByteArray()
        val head = header.copyOf()
        putU32(head, 76, blocks.maxOf { it.second.size }.toLong())
        putU32(head, 80, indexBlob.size.toLong())
        putU32(head, 32, (HEADER_SIZE + body.size - 40).toLong())
        return head + body
    }

    companion object {
        const val HEADER_SIZE = 88

        /** Reads an uncompressed face ([QuickLz.decompressFace] first for a compressed one). */
        fun unpack(plain: ByteArray): FaceContainer {
            require(plain.size > HEADER_SIZE && String(plain, 0, 4) == "UIHH") { "not a GTR 2 face" }
            val infoLen = plain.u32(80).toInt()
            val index = FaceParams.decode(plain, HEADER_SIZE, HEADER_SIZE + infoLen)
            val head = index.child(1)!!
            val paramsLen = (head[1] as Long).toInt(); val stored = (head[2] as Long).toInt()
            val base = HEADER_SIZE + infoLen
            val params = java.util.TreeMap<Int, FaceParams>()
            for ((k, v) in index.entries) if (k != 1) {
                v as FaceParams
                val o = ((v[1] as? Long) ?: 0L).toInt(); val n = (v[2] as Long).toInt()
                params[k] = FaceParams.decode(plain, base + o, base + o + n)
            }
            var at = base + paramsLen
            val count = stored - 1
            val table = (0 until count).map { plain.u32(at + 4 * it).toInt() }
            at += 4 * count
            val images = table.map { off -> plain.copyOfRange(at + off, at + off + imageLength(plain, at + off)) }.toMutableList()
            return FaceContainer(plain.copyOf(HEADER_SIZE), params, images)
        }

        fun rgb565(p: Int) = (p shr 8 and 0xF800) or (p shr 5 and 0x7E0) or (p shr 3 and 0x1F)

        /**
         * A 16-bit image: the same header with 16 for the bits, then a pixel as R5 G6 B5, low byte first. Half the size of
         * [image], and the watch draws it right (photo of the watch, 2026-12-24). It has no transparency.
         */
        fun image16(argb: IntArray, width: Int, height: Int): ByteArray {
            val out = ByteArray(24 + 2 * width * height)
            image(IntArray(0), width, height, 16).copyInto(out)
            argb.forEachIndexed { i, p -> putU16(out, 24 + 2 * i, rgb565(p)) }
            return out
        }

        /** A 32-bit image (format FFFF) from ARGB pixels: stored B, G, R, A. */
        fun image(argb: IntArray, width: Int, height: Int): ByteArray = image(argb, width, height, 32)

        private fun image(argb: IntArray, width: Int, height: Int, bits: Int): ByteArray {
            val out = ByteArray(24 + 4 * argb.size)
            out[0] = 'B'.code.toByte(); out[1] = 'M'.code.toByte()
            putU16(out, 2, 0xFFFF); putU32(out, 4, width.toLong()); putU32(out, 8, height.toLong())
            putU32(out, 12, bits.toLong()); putU32(out, 16, 24); putU16(out, 20, 1); putU16(out, 22, 0)
            var at = 24
            for (p in argb) {
                out[at] = (p and 255).toByte(); out[at + 1] = (p shr 8 and 255).toByte()
                out[at + 2] = (p shr 16 and 255).toByte(); out[at + 3] = (p ushr 24).toByte(); at += 4
            }
            return out
        }

        /** Bytes an image takes, from its header (gt2face.image_info). */
        fun imageLength(b: ByteArray, at: Int): Int {
            require(b[at] == 'B'.code.toByte() && b[at + 1] == 'M'.code.toByte()) { "not a BM image" }
            return when (val fmt = b.u16(at + 2)) {
                0xFFFF -> 24 + b.u32(at + 12).toInt() / 8 * b.u32(at + 4).toInt() * b.u32(at + 8).toInt()
                0x65 -> 16 + b.u32(at + 12).toInt()
                else -> { check(fmt >= 0); 16 + b.u16(at + 12) * 4 + b.u16(at + 8) * b.u16(at + 6) }
            }
        }

        private fun putU32(b: ByteArray, at: Int, v: Long) { for (i in 0 until 4) b[at + i] = (v shr (8 * i) and 255).toByte() }
        private fun putU16(b: ByteArray, at: Int, v: Int) { b[at] = (v and 255).toByte(); b[at + 1] = (v shr 8 and 255).toByte() }
    }
}
