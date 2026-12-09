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

    fun isCompressedFace(face: ByteArray): Boolean = face.size > HEAD + 9 && (face[HEAD].toInt() and 0xFF) in setOf(0x4E, 0x4F)

    /** The face as the watch wants it: compressed, unless it already is. */
    fun compressFace(face: ByteArray): ByteArray {
        if (isCompressedFace(face)) return face
        val out = java.io.ByteArrayOutputStream(face.size / 2)
        out.write(face, 0, HEAD)
        val full = (face.size - HEAD) / BLOCK * BLOCK
        var at = HEAD
        while (at < HEAD + full) {
            out.write(compressBlock(face.copyOfRange(at, at + BLOCK)))
            at += BLOCK
        }
        out.write(face, at, face.size - at)
        return out.toByteArray()
    }

    /** The plain face from a compressed one (a plain one comes back unchanged). */
    fun decompressFace(face: ByteArray): ByteArray {
        if (!isCompressedFace(face)) return face
        val expected = u32(face, 32)
        val out = java.io.ByteArrayOutputStream(expected.toInt() + HEAD)
        out.write(face, 0, HEAD)
        var at = HEAD
        while (out.size() - HEAD + BLOCK <= expected) {
            val total = u32(face, at + 1).toInt()
            require(u32(face, at + 5) == BLOCK.toLong()) { "QuickLZ blocks must hold 4096 bytes" }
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
        val chains = HashMap<Int, ArrayDeque<Int>>()
        val lastStart = n - 6 - 4 - 1
        fun key(p: Int) = (src[p].toInt() and 0xFF) or ((src[p + 1].toInt() and 0xFF) shl 8) or ((src[p + 2].toInt() and 0xFF) shl 16)
        fun remember(p: Int) {
            if (p + 3 > n) return
            val chain = chains.getOrPut(key(p)) { ArrayDeque() }
            chain.addLast(p)
            if (chain.size > CHAIN) chain.removeFirst()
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
                val chain = chains[key(pos)]
                if (chain != null) {
                    for (i in chain.indices.reversed()) {
                        val p = chain[i]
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
        val total = u32(blk, 1).toInt()
        val size = u32(blk, 5).toInt()
        if (blk[0] == 0x4E.toByte()) return blk.copyOfRange(9, 9 + size)
        require(blk[0] == 0x4F.toByte()) { "not a QuickLZ level 3 block" }
        val dst = ByteArray(size)
        var d = 0
        var s = 9
        var cword = 1L
        val last = size - 1
        while (true) {
            if (cword == 1L) {
                cword = u32(blk, s) or 0x80000000L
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

    private fun u32(b: ByteArray, at: Int): Long = (0 until 4).fold(0L) { acc, i -> acc or ((b[at + i].toLong() and 0xFF) shl (8 * i)) }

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
