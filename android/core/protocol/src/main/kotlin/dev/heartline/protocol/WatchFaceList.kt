package dev.heartline.protocol

/**
 * The faces of Heartline's on the watch, by id. The watch takes fifty besides the two it came with, the store's included
 * (measured 2026-12-26), and refuses one more at the size-and-id step with `10 39 03`, before any data goes. A face sent
 * under an id it holds replaces that one and needs no new place.
 *
 * [limit] is how many it held when it last refused a new one, or null before it has refused any.
 */
data class WatchFaceList(val ids: List<Long> = emptyList(), val limit: Int? = null) {
    /** Whether sending a face with [id] can go ahead: it replaces one already there, or there is room as far as known. */
    fun allows(id: Long): Boolean = id in ids || limit == null || ids.size < limit

    val full: Boolean get() = limit != null && ids.size >= limit

    fun added(id: Long): WatchFaceList = if (id in ids) this else copy(ids = ids + id, limit = limit?.coerceAtLeast(ids.size + 1))

    /** The watch said its list is full while trying [id]: if [id] was thought to be there, it has gone (deleted on the watch). */
    fun refused(id: Long): WatchFaceList = (ids - id).let { left -> WatchFaceList(left, left.size) }

    /** The wearer deleted [id] on the watch: one place free. */
    fun removed(id: Long): WatchFaceList = copy(ids = ids - id, limit = limit)

    /** Forgets that it was full: a watch that has restarted since may have room again, and says so before any data goes. */
    fun unsure(): WatchFaceList = copy(limit = null)

    fun encode(): String = "${limit ?: ""};${ids.joinToString(",")}"

    companion object {
        /** `10 39 03`: the answer to the size-and-id command when the watch has no room for a new face. */
        fun isFullAnswer(answer: ByteArray?): Boolean =
            answer != null && answer.size >= 3 && answer[0] == 0x10.toByte() && answer[1] == 0x39.toByte() && answer[2] == 3.toByte()

        fun decode(s: String?): WatchFaceList? {
            if (s == null || ';' !in s) return null
            val (limit, ids) = s.split(';', limit = 2)
            return WatchFaceList(ids.split(',').mapNotNull { it.trim().toLongOrNull() }, limit.toIntOrNull())
        }

        /**
         * Rebuilds the list from the app's event log, oldest first, for installs from before it was kept:
         * "Installed a watch face, id N" adds N, and a refusal ("... (103903)") sets the limit to how many were known
         * then (the highest such count, as a face deleted on the watch can make a later refusal come at fewer).
         */
        fun fromEvents(messages: List<String>): WatchFaceList {
            val ids = mutableListOf<Long>()
            var limit: Int? = null
            val installed = Regex("""Installed a watch face, id (\d+)""")
            for (m in messages) {
                installed.find(m)?.let { r -> r.groupValues[1].toLong().let { if (it !in ids) ids += it } }
                if ("refused the watch face (103903)" in m) limit = maxOf(limit ?: 0, ids.size)
            }
            return WatchFaceList(ids, limit)
        }
    }
}

/** The watch has no room for another face (`10 39 03`). */
class WatchFaceListFull : IllegalStateException("The watch has no room for another face")
