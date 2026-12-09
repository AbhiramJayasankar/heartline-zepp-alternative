package dev.heartline.service

import android.content.Context
import android.net.Uri
import dev.heartline.ble.ConnectionState
import dev.heartline.ble.WatchConnection
import dev.heartline.data.HeartlineDatabase
import dev.heartline.protocol.QuickLz
import dev.heartline.protocol.WatchFaceFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A watch face that ships with the app: `assets/faces/<file>.bin`, and `<file>.png` to show it. */
data class BuiltInFace(val file: String, val name: String, val about: String)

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
        val bytes = withContext(Dispatchers.IO) { context.assets.open("faces/${face.file}.bin").use { it.readBytes() } }
        send(face.name, bytes)
    }

    suspend fun sendFile(uri: Uri) {
        val bytes = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Couldn't open that file")
        }
        val name = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Your watch face"
        send(name, bytes)
    }

    /** Throws with a readable message when it can't. */
    private suspend fun send(name: String, file: ByteArray) = lock.withLock {
        WatchFaceFile.problem(file)?.let { error(it) }
        // The watch refuses an uncompressed face after taking all of it, so compress one first (a 1.3 MB face is ~350 KB).
        val bytes = withContext(Dispatchers.Default) { QuickLz.compressFace(file) }
        check(watch.connection.value.state == ConnectionState.CONNECTED) { "Connect the watch first" }
        state.value = WatchFaceStatus(sending = name, progress = 0, message = "Sending to the watch")
        try {
            watch.installWatchFace(bytes) { p ->
                state.value = state.value.copy(progress = p, message = if (p >= 100) "The watch is saving it" else "Sending to the watch")
            }
            state.value = WatchFaceStatus(message = "$name is on the watch")
            db.events.add("info", "Watch face $name sent to the watch (${bytes.size / 1024} KB)")
        } catch (e: Exception) {
            dev.heartline.ble.rethrowIfCancelled(e)
            state.value = WatchFaceStatus(message = e.message ?: "Sending the watch face failed", failed = true)
            db.events.add("warn", "Watch face $name not sent: ${e.message}")
            throw e
        }
    }

    companion object {
        val BUILT_IN = listOf(
            BuiltInFace("vortex-rose", "Vortex rose", "Flowing pink dashes, outline hands, pulse, steps and date"),
            BuiltInFace("vortex-fern", "Vortex fern", "Flowing green dashes, outline hands, pulse, steps and date"),
            BuiltInFace("vortex-iris", "Vortex iris", "Flowing violet dashes, outline hands, pulse, steps and date"),
            BuiltInFace("vortex-tide", "Vortex tide", "Flowing blue dashes, outline hands, pulse, steps and date"),
            BuiltInFace("vortex-rose-digital", "Vortex rose digits", "Big leaning digits on pink dashes, pulse, steps, battery"),
            BuiltInFace("vortex-ember-digital", "Vortex ember digits", "Big leaning digits on amber dashes, pulse, steps, battery"),
        )
    }
}
