package dev.heartline.service.faces

import android.content.Context
import android.net.Uri
import dev.heartline.ble.ConnectionState
import dev.heartline.ble.WatchConnection
import dev.heartline.ble.rethrowIfCancelled
import dev.heartline.data.HeartlineDatabase
import dev.heartline.protocol.QuickLz
import dev.heartline.protocol.WatchFaceFile
import dev.heartline.protocol.WatchFaceList
import dev.heartline.protocol.WatchFaceListFull
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * A watch face earlier versions shipped and sent (`watchfaces/build.py`): kept so a face still on the watch shows by
 * name. [id] is the face id in the file.
 */
data class BuiltInFace(val file: String, val id: Long, val name: String, val about: String)

/**
 * A face on the watch that isn't one of Heartline's: from Zepp's store, or one the watch came with ([own]). The watch gives
 * only its [id]; [picture] is the store's, and [name] the wearer's or else the store's.
 */
data class OtherFace(val id: Long, val name: String? = null, val picture: String? = null, val own: Boolean = false,
    /** The store knows it: [name] is the store's, or for one that came with the watch ([own], which the store has no name for) the wearer's. */
    val known: Boolean = false) {
    val title: String get() = name ?: if (own) "Came with the watch" else "Face $id"

    companion object {
        const val NAME_LENGTH = 24
        fun encodeAll(all: List<OtherFace>): String = JSONArray().apply {
            all.forEach { f -> put(JSONObject().put("id", f.id).put("own", f.own).put("known", f.known)
                .apply { f.name?.let { put("name", it) }; f.picture?.let { put("picture", it) } }) }
        }.toString()
        fun decodeAll(s: String?): List<OtherFace> = s?.let {
            runCatching { JSONArray(it).let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { o ->
                OtherFace(o.getLong("id"), o.optString("name").ifBlank { null }, o.optString("picture").ifBlank { null }, o.optBoolean("own"), o.optBoolean("known")) } } } }.getOrNull()
        }.orEmpty()
    }
}

/** Where sending a watch face stands: which one is going, how far, and how the last one ended. */
data class WatchFaceStatus(
    val sending: String? = null,
    val progress: Int? = null,
    val message: String? = null,
    val failed: Boolean = false,
    /** The last one was refused for want of room. */
    val full: Boolean = false,
)

/**
 * Sends watch faces to the watch: a design built on the phone ([sendDesign]) or a GTR 2 / GTR 2e face file
 * ([sendFile]). The watch keeps the face and switches to it; its own face list (long press on the face) switches back.
 */
class WatchFaceSender(private val context: Context, private val db: HeartlineDatabase, private val watch: WatchConnection, private val store: FaceStore) {
    private val state = MutableStateFlow(WatchFaceStatus())
    val status: StateFlow<WatchFaceStatus> = state
    private val lock = Mutex()

    /** Builds [design] on the phone and sends it to its face's place on the watch; keeps it as what the watch shows. */
    suspend fun sendDesign(design: FaceDesign) {
        val bytes = withContext(Dispatchers.Default) { build(context, design) }
        send(design.style.title, bytes)
        db.meta.set(SENT_KEY + design.style.key, design.encode())
        // Weave's two looks share a place: the other one is gone from it.
        if (design.style.weave) db.meta.delete(SENT_KEY + (if (design.style == FaceStyle.WEAVE) FaceStyle.WEAVE_ANALOG else FaceStyle.WEAVE).key)
    }

    /** The design kept for [style], or its own. */
    suspend fun design(style: FaceStyle): FaceDesign = FaceDesign.decode(style, db.meta.get(DESIGN_KEY + style.key)) ?: FaceDesigns.default(style)

    /** Keeps [design] (null: back to its face's own) for the page and the next send. */
    suspend fun setDesign(style: FaceStyle, design: FaceDesign?) {
        if (design == null) db.meta.delete(DESIGN_KEY + style.key) else db.meta.set(DESIGN_KEY + style.key, design.encode())
    }

    /** Sends a [PictureFaces] face. [quiet] for one of a run of them: no line in the event log for each. */
    suspend fun sendPicture(name: String, face: ByteArray, quiet: Boolean = false) = send(name, face, quiet)
    /** After the last of a run of quiet pictures. */
    suspend fun endPictures() = watch.endFaces()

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
    private suspend fun send(name: String, file: ByteArray, quiet: Boolean = false) = lock.withLock {
        WatchFaceFile.problem(file)?.let { error(it) }
        val id = WatchFaceFile.faceId(file)
        val list = onWatch()
        // The watch refuses an uncompressed face after taking all of it, so compress one first (a 1.3 MB face is ~350 KB).
        val bytes = withContext(Dispatchers.Default) { QuickLz.compressFace(file) }
        check(watch.connection.value.state == ConnectionState.CONNECTED) { "Connect the watch first" }
        state.value = WatchFaceStatus(sending = name, progress = 0, message = "Sending to the watch")
        try {
            watch.installWatchFace(bytes, more = quiet) { p ->
                state.value = state.value.copy(progress = p, message = if (p >= 100) "The watch is saving it" else "Sending to the watch")
            }
            state.value = WatchFaceStatus(message = "$name is on the watch")
            if (!ours(id)) changeOthers { all -> if (all.any { it.id == id }) all else all + OtherFace(id, name.take(OtherFace.NAME_LENGTH)) }
            else if (id !in list.ids) db.meta.set(LIST_KEY, onWatch().added(id).encode())
            db.meta.set(CURRENT_KEY, id.toString())  // the watch switches to it
            // Glass and pictures share a place: what was there is gone ([sendDesign] says so again when this was Glass).
            if (id == FaceStyle.GLASS.id && db.meta.get(SENT_KEY + FaceStyle.GLASS.key) != null) db.meta.delete(SENT_KEY + FaceStyle.GLASS.key)
            if (!quiet) db.events.add("info", "Watch face $name sent to the watch (${bytes.size / 1024} KB)")
        } catch (e: Exception) {
            rethrowIfCancelled(e)
            if (e is WatchFaceListFull) {
                if (ours(id)) db.meta.set(LIST_KEY, onWatch().refused(id).encode())
                val msg = "The watch has no room for $name. Remove a face from it first."
                state.value = WatchFaceStatus(message = msg, failed = true, full = true)
                db.events.add("warn", "Watch face $name not sent: the watch refused it (103903), no room")
                throw IllegalStateException(msg)
            }
            state.value = WatchFaceStatus(message = e.message ?: "Sending the watch face failed", failed = true)
            db.events.add("warn", "Watch face $name not sent: ${e.message}")
            throw e
        }
    }

    /**
     * Shows [id], a face the watch already has, without sending anything. One deleted on the watch is refused: it leaves
     * the list, and the page offers to send it.
     */
    suspend fun switchTo(id: Long, name: String) = lock.withLock {
        fun fail(message: String): Nothing { state.value = WatchFaceStatus(message = message, failed = true); throw IllegalStateException(message) }
        check(watch.connection.value.state == ConnectionState.CONNECTED) { "Connect the watch first" }
        state.value = WatchFaceStatus()
        when (watch.switchWatchFace(id)) {
            WatchFaceFile.SWITCHED -> {
                db.meta.set(CURRENT_KEY, id.toString())
                state.value = WatchFaceStatus(message = "$name is on your wrist")
                db.events.add("info", "Switched the watch to $name")
                // For up to half a second after saying it switched, the watch still names the old face when asked
                // (0.16 to 0.33 s measured, 2026-12-22), so keep [refreshCurrent] from asking until that is over.
                delay(1500)
            }
            WatchFaceFile.NOT_THERE -> {
                db.meta.set(LIST_KEY, onWatch().removed(id).encode())
                changeOthers { all -> all.filter { it.id != id } }
                fail("The watch doesn't have $name any more." + if (FaceStyle.byId(id) != null) " Send it to put it back." else "")
            }
            null -> fail("The watch didn't answer. Try again.")
            else -> fail("The watch didn't switch to $name. Try again.")
        }
    }

    /** Asks the watch which face it shows (it can be changed on the watch) and keeps the answer in [CURRENT_KEY]. */
    /** On a new connection: whether the watch is full is for it to say again. */
    suspend fun askAgain() = lock.withLock { onWatch().let { if (it.limit != null) db.meta.set(LIST_KEY, it.unsure().encode()) } }

    suspend fun refreshCurrent() {
        if (watch.connection.value.state != ConnectionState.CONNECTED || lock.isLocked) return
        watch.currentWatchFace()?.let { id ->
            db.meta.set(CURRENT_KEY, id.toString())
            // One picked on the watch: now its number is known, it can be picked here. 0 is a face just deleted.
            if (id > 0 && !ours(id)) changeOthers { all -> if (all.any { it.id == id }) all else all + OtherFace(id) }
        }
    }

    private val othersLock = Mutex()
    private suspend fun changeOthers(change: (List<OtherFace>) -> List<OtherFace>) = othersLock.withLock {
        val was = OtherFace.decodeAll(db.meta.get(OTHERS_KEY)); val now = change(was)
        if (now != was) db.meta.set(OTHERS_KEY, OtherFace.encodeAll(now))
    }

    suspend fun name(id: Long, name: String?) = changeOthers { all -> all.map { if (it.id == id) it.copy(name = name?.trim()?.take(OtherFace.NAME_LENGTH)?.ifBlank { null }) else it } }

    /**
     * Reads which faces the watch has ([WatchConnection.watchFaces]) into both lists, then the store's pictures and names for
     * the ones without a picture. It takes under a second; the store part needs the internet and is left for next time without.
     */
    suspend fun refreshList() {
        if (watch.connection.value.state != ConnectionState.CONNECTED) return
        lock.withLock {
            val have = watch.watchFaces() ?: return
            // 0 is a place the watch keeps for itself: there is no face of that number in the store.
            db.meta.set(ORDER_KEY, have.joinToString(","))
            val was = onWatch(); val ours = have.filter { ours(it) }
            if (was.ids.toSet() != ours.toSet()) db.meta.set(LIST_KEY, WatchFaceList(ours, was.limit?.takeIf { ours.size >= it }).encode())
            changeOthers { all -> have.filter { it > 0 && !ours(it) }.map { id -> all.firstOrNull { it.id == id } ?: OtherFace(id) } }
        }
        val ask = OtherFace.decodeAll(db.meta.get(OTHERS_KEY)).filter { !it.known }.map { it.id }
        if (ask.isEmpty()) return
        val said = try { store.official(ask) } catch (e: Exception) { rethrowIfCancelled(e); return }
        if (said.isEmpty()) return
        changeOthers { all -> all.map { f -> if (f.id !in ask) f else said[f.id].let { o ->
            f.copy(name = o?.name?.ifBlank { null } ?: f.name, picture = o?.picture ?: f.picture, own = o?.own ?: f.own, known = o != null) } } }
    }

    /**
     * Downloads [face] from Zepp's store and sends it. The watch's own number for it stays, so Zepp knows it too. [replacing],
     * a face's number and name, comes off the watch first, once the download is safely here.
     */
    suspend fun sendStore(face: StoreFace, replacing: Pair<Long, String>? = null) {
        check(watch.connection.value.state == ConnectionState.CONNECTED) { "Connect the watch first" }
        state.value = WatchFaceStatus(sending = face.name, progress = 0, message = "Downloading from Zepp")
        val bytes = try { store.file(face) } catch (e: Exception) {
            state.value = WatchFaceStatus()
            rethrowIfCancelled(e)
            state.value = WatchFaceStatus(message = if (e is IOException) "Couldn't download ${face.name}. Check the phone's internet." else e.message, failed = true)
            throw e
        }
        replacing?.let { (id, name) -> remove(id, name) }
        send(face.name, bytes)
        changeOthers { all -> all.map { if (it.id == face.id) it.copy(picture = face.picture) else it } }
    }

    /** Takes [id] off the watch. One the watch came with stays: it can't be sent back. */
    suspend fun remove(id: Long, name: String) = lock.withLock {
        check(watch.connection.value.state == ConnectionState.CONNECTED) { "Connect the watch first" }
        val other = OtherFace.decodeAll(db.meta.get(OTHERS_KEY)).firstOrNull { it.id == id }
        check(id > 0 && other?.own != true) { "$name came with the watch and stays on it" }
        state.value = WatchFaceStatus(message = "Removing $name")
        try {
            watch.removeWatchFace(id)
            db.meta.set(LIST_KEY, onWatch().removed(id).unsure().encode())
            changeOthers { all -> all.filter { it.id != id } }
            state.value = WatchFaceStatus(message = "$name is off the watch")
            db.events.add("info", "Removed the watch face $name from the watch")
        } catch (e: Exception) {
            state.value = WatchFaceStatus()
            rethrowIfCancelled(e)
            state.value = WatchFaceStatus(message = "The watch didn't remove $name. Try again.", failed = true)
            throw e
        }
        // The one worn: the watch has gone to another.
        delay(700)
        watch.currentWatchFace()?.let { db.meta.set(CURRENT_KEY, it.toString()) }
    }

    companion object {
        /** The id of the face the watch showed when last asked or sent. */
        const val CURRENT_KEY = "watch_face_current"
        /** [WatchFaceList.encode] of the faces Heartline has put on the watch. */
        const val LIST_KEY = "watch_faces_on_watch"
        /** [OtherFace.encodeAll] of the faces on the watch that Heartline didn't send. */
        const val OTHERS_KEY = "watch_faces_others"
        /** Every face's number in the order the watch lists them, as it last did. */
        const val ORDER_KEY = "watch_faces_order"
        private fun ours(id: Long) = FaceStyle.byId(id) != null || builtIn(id) != null
        /** Followed by a [FaceStyle.key]: the wearer's [FaceDesign.encode] for it, as edited. */
        const val DESIGN_KEY = "watch_face_design_"
        /** The colour sets the wearer saved, shared by the Weave faces ([FaceTheme.encodeAll]). */
        const val THEMES_KEY = "watch_face_themes"
        /** Followed by a [FaceStyle.key]: the design last sent, which is what the watch has in that face's place. */
        const val SENT_KEY = "watch_face_sent_"
        /** The [FaceStyle.key] of the look Weave has. */
        const val LOOK_KEY = "watch_face_weave_look"
        /** What was last sent to [style]'s place: for Weave whichever look that was. */
        fun sentTo(style: FaceStyle, sent: Map<FaceStyle, FaceDesign>): FaceDesign? = if (style.weave) sent[FaceStyle.WEAVE] ?: sent[FaceStyle.WEAVE_ANALOG] else sent[style]

        /** The face file for [design]: a Weave face built from its template, or Cyber's palette with Cyber's id. */
        fun build(context: Context, design: FaceDesign): ByteArray {
            if (design.style == FaceStyle.GLASS) return GlassFaces.build(context, design)
            val template = design.style.template
            if (template != null) {
                val t = FaceTemplate.load(context, template) ?: error("This build has no ${design.style.title} template")
                // The two Weave templates carry ids of their own.
                return t.build(design).also { f -> for (k in 0 until 4) f[18 + k] = (design.style.id shr (8 * k) and 0xFF).toByte() }
            }
            val file = context.assets.open("faces/telemetry-${design.palette}.bin").use { it.readBytes() }
            // the three palettes were built with ids of their own; one place on the watch for all of them
            val id = design.style.id
            for (k in 0 until 4) file[18 + k] = (id shr (8 * k) and 0xFF).toByte()
            return file
        }
        /** The style in place [id]; [glass]: whether Glass was the last thing sent to the place it shares with pictures. */
        fun styleOn(id: Long?, glass: Boolean): FaceStyle? = FaceStyle.byId(id)?.takeIf { it != FaceStyle.GLASS || glass }
        fun builtIn(id: Long?): BuiltInFace? = BUILT_IN.firstOrNull { it.id == id }
        val BUILT_IN = listOf(
            BuiltInFace("picture", PictureFaces.ID, PictureFaces.TITLE, "A photo, a text or the phone's screen"),
            BuiltInFace("vortex-rose", 61001, "Weave analogue", "From before Weave had both looks: choose the hands when you edit Weave"),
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
