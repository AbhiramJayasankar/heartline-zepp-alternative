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

    /** The face's id (bytes 18-21). */
    fun faceId(face: ByteArray): Long = u32(face, 18)

    /** The device id the face was made for (bytes 16-17). */
    fun deviceId(face: ByteArray): Int = (face[16].toInt() and 0xFF) or ((face[17].toInt() and 0xFF) shl 8)

    /** `39 00 size32 id32`, sent on CONFIG before the file's description. */
    fun sizeCommand(face: ByteArray): ByteArray = byteArrayOf(0x39, 0) + Agps.u32(face.size.toLong()) + face.copyOfRange(18, 22)

    private fun u32(b: ByteArray, at: Int): Long = (0 until 4).fold(0L) { acc, i -> acc or ((b[at + i].toLong() and 0xFF) shl (8 * i)) }
}
