package dev.heartline.protocol

/**
 * A face in the first Amazfit GTR's layout, which the GTR 2e also reads and whose tap boxes (block 16) open apps, as those
 * of its own layout don't (tried on the watch, 2026-12-24; docs/face-tap-and-edit.md). The blocks are those of watchface-js
 * `HMDIAL_GT.json`: 2 background, 3 time, 4 activity, 5 date, 6 weather, 7 steps ring, 9 battery, 16 tap boxes. Pictures
 * count from 0. The same bytes as `pack_old` in `watchfaces/tap_edit.py`.
 */
object OldFace {
    fun pack(id: Long, params: java.util.TreeMap<Int, FaceParams>, images: List<ByteArray>): ByteArray {
        val blocks = params.map { (k, v) -> k to v.encode() }
        val index = FaceParams.of(1 to FaceParams.of(1 to blocks.sumOf { it.second.size }, 2 to images.size))
        var at = 0
        for ((k, b) in blocks) { index.add(k, FaceParams.of(1 to at, 2 to b.size)); at += b.size }
        val indexBlob = index.encode()
        val out = java.io.ByteArrayOutputStream()
        out.write(HEAD); out.write(indexBlob); blocks.forEach { out.write(it.second) }
        var off = 3   // three FF bytes come before the first picture, and the places count from them
        for (i in images) { out.write(le32(off.toLong())); off += i.size }
        repeat(3) { out.write(0xFF) }
        images.forEach { out.write(it) }
        val face = out.toByteArray()
        le32(id).copyInto(face, 18)
        le32((face.size - 40).toLong()).copyInto(face, 32)
        le32(blocks.maxOf { it.second.size }.toLong()).copyInto(face, 76); le32(indexBlob.size.toLong()).copyInto(face, 80)
        return face
    }

    /** Whether [plain] is in this layout: byte 75 is 0 here and 1 in the watch's own. */
    fun isOne(plain: ByteArray) = plain.size > FaceContainer.HEADER_SIZE && plain[75] == 0.toByte()

    private val HEAD = ("5549484802" + "00ffffffffff01" + "76400000" + "3b00" + "00000000" + "28f50100" + "ffffffffffff" + "00000000").chunked(2)
        .map { it.toInt(16).toByte() }.toByteArray() + ByteArray(39) { -1 } + ByteArray(9) + byteArrayOf(0x30, 0, 0, 0)
}
