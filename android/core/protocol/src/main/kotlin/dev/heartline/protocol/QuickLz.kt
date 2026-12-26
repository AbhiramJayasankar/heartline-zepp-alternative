package dev.heartline.protocol

/**
 * QuickLZ 1.5 level 3, the compression the GTR 2 family expects in a watch face. The watch takes an uncompressed face
 * all the way through the transfer and then refuses it at the unpacking step (`10 d6 56`, seen 2026-12-09); the same
 * face compressed is accepted. A face goes as its first 40 bytes unchanged, then each full 4096-byte block of the
 * rest compressed on its own, then the last partial block unchanged (as WatchDrip builds GTR 2 faces).
 *
 * The same algorithm as `watchfaces/quicklz.py`, which is checked against the reference QuickLZ decoder; the two give
 * byte-identical output.
 *
 * Block: a 9-byte header (4F compressed level 3, 4E stored; u32 block length including the header; u32 4096), then
 * groups of a u32 control word and up to 31 items. Bit i of the control word marks item i a match (1) or one literal
 * byte (0); bit 31 is always set. No match starts in the last 11 bytes and the last 4 are always literals: near the
 * end the decoder copies literals without looking at the control bits.
 */
object QuickLz {
    const val BLOCK = 4096
    private const val HEAD = 40
    private const val CHAIN = 16

    private fun key(src: ByteArray, p: Int) = src.u16(p) or (src.u8(p + 2) shl 16)
    private fun bucket(key: Int) = key * -1640531527 ushr 20

    fun isCompressedFace(face: ByteArray): Boolean = face.size > HEAD + 9 && (face[HEAD].toInt() and 0xFF) in setOf(0x4E, 0x4F)

    /** The face as the watch wants it: compressed, unless it already is. [smallest] packs it with [packBlock]. */
    fun compressFace(face: ByteArray, smallest: Boolean = false): ByteArray {
        if (isCompressedFace(face)) return face
        val out = java.io.ByteArrayOutputStream(face.size / 2)
        out.write(face, 0, HEAD)
        val blocks = (face.size - HEAD) / BLOCK
        fun block(i: Int) = face.copyOfRange(HEAD + i * BLOCK, HEAD + (i + 1) * BLOCK).let { if (smallest) packBlock(it) else compressBlock(it) }
        // Each block stands alone, so the phone's cores share them.
        val done = arrayOfNulls<ByteArray>(blocks)
        java.util.stream.IntStream.range(0, blocks).parallel().forEach { done[it] = block(it) }
        done.forEach { out.write(it!!) }
        val at = HEAD + blocks * BLOCK
        out.write(face, at, face.size - at)
        return out.toByteArray()
    }

    /** Bytes a match of [len] at [off] takes, as [Bytes.putMatch] writes it. */
    private fun matchBytes(len: Int, off: Int) = when {
        len == 3 && off < 64 -> 1
        len == 3 && off < 16384 || len <= 18 && off < 1024 -> 2
        len <= 33 -> 3
        else -> 4
    }

    /**
     * [compressBlock] in the fewest bytes the format allows for the matches found: it works back from the end, so at each
     * byte it knows what the rest costs whichever step it takes. Where the other takes the longest match it sees, this
     * makes phone screens 8 to 13% smaller. The watch reads both the same way.
     */
    fun packBlock(src: ByteArray): ByteArray {
        val n = src.size
        val lastStart = n - 6 - 4 - 1
        if (lastStart < 3) return compressBlock(src)
        val head = IntArray(4096) { -1 }; val prev = IntArray(n) { -1 }
        // For each start, its matches from the nearest back, each longer than the one before.
        val from = IntArray(n + 1); var lens = IntArray(n * 4); var offs = IntArray(n * 4); var found = 0
        for (p in 0 until n) {
            from[p] = found
            if (p + 3 > n) continue
            val k = bucket(key(src, p))
            if (p <= lastStart) {
                val limit = minOf(255, n - 4 - p); var best = 2; var c = head[k]; var tries = 0
                while (c >= 0 && best < limit && tries < 64) {
                    val off = p - c
                    if (off >= 3 && src[c + best] == src[p + best]) {
                        var m = 0
                        while (m < limit && src[c + m] == src[p + m]) m++
                        if (m > best) {
                            if (found == lens.size) { lens = lens.copyOf(found * 2); offs = offs.copyOf(found * 2) }
                            lens[found] = m; offs[found++] = off; best = m
                        }
                    }
                    tries++; c = prev[c]
                }
            }
            prev[p] = head[k]; head[k] = p
        }
        from[n] = found
        // In 1/31 bytes: every item also takes a bit of the four-byte control word that 31 of them share.
        val cost = IntArray(n + 1); val step = IntArray(n) { 1 }; val back = IntArray(n)
        for (p in n - 1 downTo 0) {
            var best = cost[p + 1] + 35
            var shorter = 2
            for (i in from[p] until from[p + 1]) {
                val m = lens[i]; val off = offs[i]
                var l = shorter + 1
                while (l <= m) {
                    val t = cost[p + l] + matchBytes(l, off) * 31 + 4
                    if (t < best) { best = t; step[p] = l; back[p] = off }
                    // Every short length, then only the ends of the longer codes: in between, longer is never dearer.
                    l = if (l < 18) l + 1 else if (l < 33 && m > 33) 33 else if (l < m) m else m + 1
                }
                shorter = m
            }
            cost[p] = best
        }
        val w = Writer(n)
        var p = 0
        while (p < n) { if (step[p] > 1) w.match(step[p], back[p]) else w.literal(src[p].toInt() and 255); p += step[p] }
        return w.finish(src)
    }

    /** Writes a block's items with their control words. */
    private class Writer(private val n: Int) {
        private val out = Bytes(n + 64).apply { skip(13) }
        private var cwordAt = 9
        private var bits = 0L
        private var count = 0
        private fun item(match: Boolean) {
            if (count == 31) { out.putU32(cwordAt, bits or 0x80000000L); cwordAt = out.size; bits = 0; count = 0; out.skip(4) }
            if (match) bits = bits or (1L shl count)
            count++
        }
        fun match(len: Int, off: Int) { item(true); out.putMatch(len, off) }
        fun literal(b: Int) { item(false); out.put(b) }
        fun finish(src: ByteArray): ByteArray {
            out.putU32(cwordAt, bits or 0x80000000L)
            if (out.size >= n + 9) return Bytes(n + 9).apply { put(0x4E); put32(n + 9L); put32(n.toLong()); putAll(src) }.toByteArray()
            out.set(0, 0x4F); out.putU32(1, out.size.toLong()); out.putU32(5, n.toLong())
            return out.toByteArray()
        }
    }

    /** The plain face from a compressed one (a plain one comes back unchanged). */
    fun decompressFace(face: ByteArray): ByteArray {
        if (!isCompressedFace(face)) return face
        val expected = face.u32(32)
        val out = java.io.ByteArrayOutputStream(expected.toInt() + HEAD)
        out.write(face, 0, HEAD)
        var at = HEAD
        while (out.size() - HEAD + BLOCK <= expected) {
            val total = face.u32(at + 1).toInt()
            require(face.u32(at + 5) == BLOCK.toLong()) { "QuickLZ blocks must hold 4096 bytes" }
            out.write(decompressBlock(face.copyOfRange(at, at + total)))
            at += total
        }
        out.write(face, at, face.size - at)
        require(out.size() - HEAD.toLong() == expected) { "decompressed length differs from the header" }
        return out.toByteArray()
    }

    fun compressBlock(src: ByteArray): ByteArray {
        val n = src.size
        val out = Bytes(n + 64)
        out.skip(9)
        var cwordAt = out.size
        var bits = 0L
        var count = 0
        out.skip(4)
        val head = IntArray(4096) { -1 }
        val prev = IntArray(n)
        val lastStart = n - 6 - 4 - 1
        fun remember(p: Int) {
            if (p + 3 > n) return
            val k = bucket(key(src, p))
            prev[p] = head[k]
            head[k] = p
        }
        fun item(match: Boolean) {
            if (count == 31) {
                out.putU32(cwordAt, bits or 0x80000000L)
                cwordAt = out.size; bits = 0; count = 0
                out.skip(4)
            }
            if (match) bits = bits or (1L shl count)
            count++
        }

        var pos = 0
        while (pos < n) {
            var best = 0
            var bestOff = 0
            if (pos <= lastStart) {
                val limit = minOf(255, n - 4 - pos)
                val target = key(src, pos)
                var candidate = head[bucket(target)]
                var left = CHAIN
                while (candidate >= 0 && left > 0) {
                    val p = candidate
                    candidate = prev[p]
                    // Hash collisions never consume one of the 16 exact matches.
                    if (key(src, p) != target) continue
                    left--
                    val off = pos - p
                    if (off < 3 || off >= 131072) continue
                    var m = 3
                    while (m < limit && src[p + m] == src[pos + m]) m++
                    if (m > best) {
                        best = m; bestOff = off
                        if (m == limit) break
                    }
                }
            }
            if (best >= 3) {
                for (k in pos until pos + best) remember(k)
                item(true)
                out.putMatch(best, bestOff)
                pos += best
            } else {
                remember(pos)
                item(false)
                out.put(src[pos].toInt() and 0xFF)
                pos++
            }
        }
        out.putU32(cwordAt, bits or 0x80000000L)
        if (out.size >= n + 9) {
            val stored = Bytes(n + 9)
            stored.put(0x4E); stored.put32(n + 9L); stored.put32(n.toLong())
            stored.putAll(src)
            return stored.toByteArray()
        }
        out.set(0, 0x4F); out.putU32(1, out.size.toLong()); out.putU32(5, n.toLong())
        return out.toByteArray()
    }

    fun decompressBlock(blk: ByteArray): ByteArray {
        val total = blk.u32(1).toInt()
        val size = blk.u32(5).toInt()
        if (blk[0] == 0x4E.toByte()) return blk.copyOfRange(9, 9 + size)
        require(blk[0] == 0x4F.toByte()) { "not a QuickLZ level 3 block" }
        val dst = ByteArray(size)
        var d = 0
        var s = 9
        var cword = 1L
        val last = size - 1
        while (true) {
            if (cword == 1L) {
                cword = blk.u32(s) or 0x80000000L
                s += 4
            }
            if (cword and 1L == 1L) {
                var fetch = 0L
                for (i in 0 until 4) if (s + i < blk.size) fetch = fetch or ((blk[s + i].toLong() and 0xFF) shl (8 * i))
                cword = cword ushr 1
                val off: Int
                val len: Int
                when {
                    fetch and 3L == 0L -> { off = ((fetch and 0xFF) shr 2).toInt(); len = 3; s += 1 }
                    fetch and 2L == 0L -> { off = ((fetch and 0xFFFF) shr 2).toInt(); len = 3; s += 2 }
                    fetch and 1L == 0L -> { off = ((fetch and 0xFFFF) shr 6).toInt(); len = ((fetch shr 2) and 15).toInt() + 3; s += 2 }
                    fetch and 127L != 3L -> { off = ((fetch shr 7) and 0x1FFFF).toInt(); len = ((fetch shr 2) and 0x1F).toInt() + 2; s += 3 }
                    else -> { off = (fetch shr 15).toInt(); len = ((fetch shr 7) and 255).toInt() + 3; s += 4 }
                }
                require(off in 3..d) { "bad match offset" }
                for (i in 0 until len) { dst[d] = dst[d - off]; d++ }
            } else if (d < last - 10) {
                dst[d++] = blk[s++]
                cword = cword ushr 1
            } else {
                while (d <= last) {
                    if (cword == 1L) { s += 4; cword = 0x80000000L }
                    dst[d++] = blk[s++]
                    cword = cword ushr 1
                }
                require(s == total) { "block length does not match its header" }
                return dst
            }
        }
    }

    /** A growable byte buffer that can patch bytes already written. */
    private class Bytes(capacity: Int) {
        private var buf = ByteArray(capacity)
        var size = 0
            private set

        private fun room(extra: Int) {
            if (size + extra > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, size + extra))
        }

        fun put(b: Int) { room(1); buf[size++] = b.toByte() }
        fun putAll(b: ByteArray) { room(b.size); b.copyInto(buf, size); size += b.size }
        fun skip(n: Int) { room(n); size += n }
        fun set(at: Int, b: Int) { buf[at] = b.toByte() }
        fun put32(v: Long) { for (i in 0 until 4) put(((v shr (8 * i)) and 0xFF).toInt()) }
        fun putU32(at: Int, v: Long) { for (i in 0 until 4) buf[at + i] = ((v shr (8 * i)) and 0xFF).toByte() }
        private fun putLe(v: Long, bytes: Int) { for (i in 0 until bytes) put(((v shr (8 * i)) and 0xFF).toInt()) }

        fun putMatch(len: Int, off: Int) {
            val o = off.toLong()
            when {
                len == 3 && off < 64 -> put(off shl 2)
                len == 3 && off < 16384 -> putLe(o shl 2 or 1, 2)
                len <= 18 && off < 1024 -> putLe(((len - 3).toLong() shl 2) or (o shl 6) or 2, 2)
                len <= 33 -> putLe(((len - 2).toLong() shl 2) or (o shl 7) or 3, 3)
                else -> putLe(((len - 3).toLong() shl 7) or (o shl 15) or 3, 4)
            }
        }

        fun toByteArray(): ByteArray = buf.copyOf(size)
    }
}
