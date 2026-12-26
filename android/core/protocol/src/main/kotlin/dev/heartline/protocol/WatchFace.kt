package dev.heartline.protocol

/**
 * Watch face files for the GTR 2 family (GTR 2, GTR 2e, GTS 2e, T-Rex Pro): a "UIHH" version 2 container that starts
 * with an 88-byte header. Bytes 16-17 are the device id the face was made for (59 for GTR 2 faces, which the GTR 2e
 * runs) and bytes 18-21 the face's own id, which the watch lists it under; a face with the id of one already on the
 * watch replaces it. The layout is in `watchfaces/gt2face.py`, which builds Heartline's own faces.
 *
 * Sources: Gadgetbridge `AmazfitGTR2eFirmwareInfo` (UIHH with byte 4 = 1 or 2 is a watch face, type 08) and
 * `UpdateFirmwareOperation2020.sendFwInfo` (the `39 00 size32 id32` command before the file's description).
 */
object WatchFaceFile {
    /** HuamiFirmwareType.WATCHFACE. */
    const val TYPE = 0x08
    /** Bigger than any real face (official ones are 1 to 4 MB); a guard against sending some other file by mistake. */
    const val MAX_BYTES = 8 * 1024 * 1024

    /** Why [face] can't be sent, or null when it looks like a GTR 2 family face. */
    fun problem(face: ByteArray): String? = when {
        face.size < 88 || String(face, 0, 4, Charsets.US_ASCII) != "UIHH" -> "This isn't a watch face file for the GTR 2e"
        face[4] != 1.toByte() && face[4] != 2.toByte() -> "This file is for another watch or isn't a watch face"
        face.size > MAX_BYTES -> "This watch face is ${face.size / 1024 / 1024} MB; the watch takes up to ${MAX_BYTES / 1024 / 1024} MB"
        else -> null
    }

    /**
     * Asks which face the watch shows: Zepp's two-way read of setting 0 (`FE 00 01`). The watch answers
     * `10 FE 00 01 01` and the face id, little-endian (Vikas Tiwari's GTR 2e notes, `GTR2eWatchFaceUtil`).
     */
    val CURRENT_QUERY = byteArrayOf(0xFE.toByte(), 0, 1)

    /** The face id in an answer to [CURRENT_QUERY], or null when it isn't one or says the read failed. */
    fun parseCurrent(a: ByteArray?): Long? {
        if (a == null || a.size < 7 || a[0] != 0x10.toByte() || a[1] != 0xFE.toByte() || a[2] != 0.toByte() || a[4] != 1.toByte()) return null
        return (5 until minOf(a.size, 9)).fold(0L) { acc, i -> acc or ((a[i].toLong() and 0xFF) shl (8 * (i - 5))) }
    }

    /**
     * Switches to a face the watch already has: the write form of the same setting, `FE 00 00 id32`. It takes under half a
     * second and no file goes, so the face stays exactly as it is there. Answered `10 FE 00 00 01` (2026-12-22).
     */
    fun switchCommand(id: Long): ByteArray = byteArrayOf(0xFE.toByte(), 0, 0) + le32(id)

    /** The status in the answer to a [switchCommand]: [SWITCHED], [NOT_THERE] or another refusal; null when it isn't one. */
    fun switchStatus(answer: ByteArray?): Int? =
        if (answer == null || answer.size < 5 || !answer.starts(0x10, 0xFE, 0, 0)) null else answer.u8(4)
    const val SWITCHED = 1
    /** The watch has no face with that id and keeps the one it shows (`10 FE 00 00 03` for 61099, 2026-12-22). */
    const val NOT_THERE = 3

    /**
     * Asks for the ids of every face the watch has, in its own order: Zepp 10.11.4's generic command 3 (`FF 03 00 00 00` on
     * CONFIG). Answered in pieces, `80 module flags sequence` and then the data; the last piece has 0x80 in its flags
     * (0xC0: the only one). The data is the command again, `01`, a byte of 0, and the ids as 32-bit numbers
     * (seen on the owner's watch with 18 faces, 2026-12-26).
     */
    val LIST_QUERY = byteArrayOf(0xFF.toByte(), 3, 0, 0, 0)
    fun isListPiece(a: ByteArray): Boolean = a.size > 4 && a[0] == 0x80.toByte()
    fun isLastPiece(a: ByteArray): Boolean = a.u8(2) and 0x80 != 0

    /** The ids in the pieces of an answer to [LIST_QUERY], or null when it isn't one or the watch refused. */
    fun parseList(pieces: List<ByteArray>): List<Long>? {
        val d = pieces.fold(ByteArray(0)) { all, p -> all + p.copyOfRange(4, p.size) }
        if (d.size < 6 || !d.starts(3, 0, 0, 0, 1)) return null
        return (6..d.size - 4 step 4).map { d.u32(it) }
    }

    /** Takes faces off the watch: `3F count id32...` on CONFIG, as Zepp's "My watch faces" does. Answered `10 3F 01`. */
    fun removeCommand(ids: List<Long>): ByteArray = ids.fold(byteArrayOf(0x3F, ids.size.toByte())) { all, id -> all + le32(id) }

    /** The face's id (bytes 18-21). */
    fun faceId(face: ByteArray): Long = face.u32(18)

    /** The device id the face was made for (bytes 16-17). */
    fun deviceId(face: ByteArray): Int = face.u16(16)

    /** `39 00 size32 id32`, sent on CONFIG before the file's description. */
    fun sizeCommand(face: ByteArray): ByteArray = byteArrayOf(0x39, 0) + le32(face.size.toLong()) + face.copyOfRange(18, 22)
}
