package dev.heartline.service

import android.content.Context
import android.net.Uri
import dev.heartline.ble.ConnectionState
import dev.heartline.ble.WatchConnection
import dev.heartline.data.HeartlineDatabase
import dev.heartline.protocol.QuickLz
import dev.heartline.protocol.WatchFaceFile
import dev.heartline.protocol.WatchFaceList
import dev.heartline.protocol.WatchFaceListFull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * A watch face that ships with the app: `assets/faces/<file>.bin`, `<file>.png` to show it, and `live/<file>/` to
 * draw it with the time moving on the Watch page. [id] is the face id in the file (`watchfaces/build.py`).
 */
data class BuiltInFace(val file: String, val id: Long, val name: String, val about: String)

/** Where sending a watch face stands: which one is going, how far, and how the last one ended. */
data class WatchFaceStatus(
    val sending: String? = null,
    val progress: Int? = null,
    val message: String? = null,
    val failed: Boolean = false,
)

/**
 * Sends watch faces to the watch: the ones built into the app ([BUILT_IN], made by `watchfaces/build.py`) or a
 * GTR 2 / GTR 2e face file the person picks. The watch keeps the face and switches to it; its own face list (long
 * press on the face) switches back.
 */
class WatchFaceSender(private val context: Context, private val db: HeartlineDatabase, private val watch: WatchConnection) {
    private val state = MutableStateFlow(WatchFaceStatus())
    val status: StateFlow<WatchFaceStatus> = state
    private val lock = Mutex()

    suspend fun sendBuiltIn(file: String) {
        val face = BUILT_IN.first { it.file == file }
        send(face.name, withContext(Dispatchers.IO) { context.assets.open("faces/${face.file}.bin").use { it.readBytes() } })
    }

    /** Builds [design] on the phone and sends it to its face's place on the watch; keeps it as what the watch shows. */
    suspend fun sendDesign(design: FaceDesign) {
        val bytes = withContext(Dispatchers.Default) { build(context, design) }
        send(design.style.title, bytes)
        db.meta.set(SENT_KEY + design.style.key, design.encode())
    }

    /** The design kept for [style], or its own. */
    suspend fun design(style: FaceStyle): FaceDesign = FaceDesign.decode(style, db.meta.get(DESIGN_KEY + style.key)) ?: FaceDesigns.default(style)

    /** Keeps [design] (null: back to its face's own) for the page and the next send. */
    suspend fun setDesign(style: FaceStyle, design: FaceDesign?) {
        if (design == null) db.meta.delete(DESIGN_KEY + style.key) else db.meta.set(DESIGN_KEY + style.key, design.encode())
    }

    suspend fun sendFile(uri: Uri) {
        val bytes = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Couldn't open that file")
        }
        val name = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Your watch face"
        send(name, bytes)
    }

    /** The faces Heartline has put on the watch; read from the event log the first time (see [WatchFaceList.fromEvents]). */
    suspend fun onWatch(): WatchFaceList = WatchFaceList.decode(db.meta.get(LIST_KEY)) ?: withContext(Dispatchers.IO) {
        WatchFaceList.fromEvents(db.events.recent(5000).reversed().map { it.msg })
    }.also { db.meta.set(LIST_KEY, it.encode()) }

    /** The wearer deleted [id] on the watch, so it no longer takes a place. */
    suspend fun forget(id: Long) = lock.withLock { db.meta.set(LIST_KEY, onWatch().removed(id).encode()) }

    /** Throws with a readable message when it can't. */
    private suspend fun send(name: String, file: ByteArray) = lock.withLock {
        WatchFaceFile.problem(file)?.let { error(it) }
        val id = WatchFaceFile.faceId(file)
        val list = onWatch()
        if (!list.allows(id)) {
            val msg = "The watch has no room for another face: it holds ${list.ids.size} of Heartline's. Send one of those " +
                "again to replace it, or delete one on the watch first."
            state.value = WatchFaceStatus(message = msg, failed = true)
            error(msg)
        }
        // The watch refuses an uncompressed face after taking all of it, so compress one first (a 1.3 MB face is ~350 KB).
        val bytes = withContext(Dispatchers.Default) { QuickLz.compressFace(file) }
        check(watch.connection.value.state == ConnectionState.CONNECTED) { "Connect the watch first" }
        state.value = WatchFaceStatus(sending = name, progress = 0, message = "Sending to the watch")
        try {
            watch.installWatchFace(bytes) { p ->
                state.value = state.value.copy(progress = p, message = if (p >= 100) "The watch is saving it" else "Sending to the watch")
            }
            state.value = WatchFaceStatus(message = "$name is on the watch")
            db.meta.set(LIST_KEY, onWatch().added(id).encode())
            db.meta.set(CURRENT_KEY, id.toString())  // the watch switches to it
            db.events.add("info", "Watch face $name sent to the watch (${bytes.size / 1024} KB)")
        } catch (e: Exception) {
            dev.heartline.ble.rethrowIfCancelled(e)
            if (e is WatchFaceListFull) {
                val left = onWatch().refused(id)
                db.meta.set(LIST_KEY, left.encode())
                val msg = "The watch has no room for another face (it holds ${left.ids.size} of Heartline's). Send one of those " +
                    "again to replace it, or delete one on the watch first."
                state.value = WatchFaceStatus(message = msg, failed = true)
                db.events.add("warn", "Watch face $name not sent: the watch refused it (103903), no room")
                throw IllegalStateException(msg)
            }
            state.value = WatchFaceStatus(message = e.message ?: "Sending the watch face failed", failed = true)
            db.events.add("warn", "Watch face $name not sent: ${e.message}")
            throw e
        }
    }

    /** Asks the watch which face it shows (it can be changed on the watch) and keeps the answer in [CURRENT_KEY]. */
    suspend fun refreshCurrent() {
        if (watch.connection.value.state != ConnectionState.CONNECTED || lock.isLocked) return
        watch.currentWatchFace()?.let { db.meta.set(CURRENT_KEY, it.toString()) }
    }

    companion object {
        /** The id of the face the watch showed when last asked or sent. */
        const val CURRENT_KEY = "watch_face_current"
        /** [WatchFaceList.encode] of the faces Heartline has put on the watch. */
        const val LIST_KEY = "watch_faces_on_watch"
        /** Followed by a [FaceStyle.key]: the wearer's [FaceDesign.encode] for it, as edited. */
        const val DESIGN_KEY = "watch_face_design_"
        /** Followed by a [FaceStyle.key]: the design last sent, which is what the watch has in that face's place. */
        const val SENT_KEY = "watch_face_sent_"

        /** The face file for [design]: a Weave face built from its template, or Cyber's palette with Cyber's id. */
        fun build(context: Context, design: FaceDesign): ByteArray {
            val template = design.style.template
            if (template != null) {
                val t = FaceTemplate.load(context, template) ?: error("This build has no ${design.style.title} template")
                return t.build(design)
            }
            val file = context.assets.open("faces/telemetry-${design.palette}.bin").use { it.readBytes() }
            // the three palettes were built with ids of their own; one place on the watch for all of them
            val id = design.style.id
            for (k in 0 until 4) file[18 + k] = (id shr (8 * k) and 0xFF).toByte()
            return file
        }
        fun builtIn(id: Long?): BuiltInFace? = BUILT_IN.firstOrNull { it.id == id }
        val BUILT_IN = listOf(
            BuiltInFace("vortex-rose", 61001, "Vortex rose", "Flowing pink dashes, outline hands, pulse, steps and date"),
            BuiltInFace("vortex-fern", 61002, "Vortex fern", "Flowing green dashes, outline hands, pulse, steps and date"),
            BuiltInFace("vortex-iris", 61003, "Vortex iris", "Flowing violet dashes, outline hands, pulse, steps and date"),
            BuiltInFace("vortex-tide", 61004, "Vortex tide", "Flowing blue dashes, outline hands, pulse, steps and date"),
            BuiltInFace("vortex-rose-digital", 61011, "Ripple rose", "Tall digits on rippled pink dashes, with complications you choose"),
            BuiltInFace("telemetry-cyborg", 61021, "Telemetry cyborg", "Cyan digits, violet ticks, pulse and step rings, weekday, battery, date, sunrise, temperature, calories"),
            BuiltInFace("telemetry-lime", 61022, "Telemetry lime", "The Telemetry layout in lime"),
            BuiltInFace("telemetry-coral", 61023, "Telemetry coral", "The Telemetry layout in coral"),
            BuiltInFace("vortex-ember-digital", 61012, "Ripple ember", "The Ripple layout in amber"),
        )
    }
}
