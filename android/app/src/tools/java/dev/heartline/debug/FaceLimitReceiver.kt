package dev.heartline.debug

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import dev.heartline.ble.ConnectionState
import dev.heartline.data.HeartlineDatabase
import dev.heartline.protocol.QuickLz
import dev.heartline.protocol.WatchFaceFile
import dev.heartline.protocol.WatchFaceListFull
import dev.heartline.service.faces.FaceDesign
import dev.heartline.service.faces.FaceStyle
import dev.heartline.service.faces.PictureFaces
import dev.heartline.service.faces.WatchFaceSender
import dev.heartline.service.WatchService
import dev.heartline.service.phone.ZeppApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Debug builds only: how many faces the watch takes. It works on the watch directly, leaving Heartline's own records alone.
 * Steps, each its own broadcast (`--es step ...`), logged under "FaceLimit":
 *
 * - `backup`: a file for every face on the watch that can be sent again, checked, with the order and the one worn.
 * - `clear`: takes the backed-up faces off, only when the backup is whole.
 * - `fill --ei to 64`: number faces, ids from 62001, until the watch refuses one or there are this many faces in all.
 * - `unfill`: takes the number faces off.
 * - `room`: the watch's free space, which it writes in its own log each time a face comes: before and after a copy of Glass
 *   goes on, so also what a face takes. Both test faces come off again.
 * - `restore`: sends what is missing in the old order and switches to the one that was worn.
 */
class FaceLimitReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val step = intent.getStringExtra("step") ?: return
        val to = intent.getIntExtra("to", 64)
        val app = context.applicationContext
        val connection = object : ServiceConnection {
            override fun onServiceConnected(component: ComponentName?, binder: IBinder?) {
                val service = (binder as? WatchService.LocalBinder)?.service ?: return
                val self = this
                scope.launch {
                    if (!one.tryLock()) { Log.w(TAG, "$step not started: another step is running"); app.unbindService(self); return@launch }
                    try { run(app, service, step, to); Log.i(TAG, "$step DONE") }
                    catch (e: Exception) { Log.w(TAG, "$step FAILED: $e") }
                    finally { one.unlock(); app.unbindService(self) }
                }
            }
            override fun onServiceDisconnected(component: ComponentName?) {}
        }
        if (!app.bindService(Intent(app, WatchService::class.java), connection, 0)) Log.w(TAG, "watch service not running")
    }

    private suspend fun run(app: Context, service: WatchService, step: String, to: Int) {
        val watch = service.watch
        val dir = File(app.filesDir, "face-backup").apply { mkdirs() }
        val note = File(dir, "order.json")
        suspend fun list() = watch.watchFaces() ?: error("the watch didn't list its faces")
        suspend fun connected() { repeat(60) { if (watch.connection.value.state == ConnectionState.CONNECTED) return; delay(1000) }; error("not connected") }
        connected()
        when (step) {
            "backup" -> {
                check(!note.exists()) { "there is a backup already" }
                val order = list(); val worn = watch.currentWatchFace() ?: error("no answer about the face worn")
                val db = HeartlineDatabase.get(app)
                val keep = order.filter { it > 2 }
                val missing = mutableListOf<Long>()
                val session = service.agps.session() ?: error("not signed in to Zepp")
                val asked = mapOf("country" to "IN", "user_country" to "IN", "user_region" to "1")
                val theirs = keep.filter { FaceStyle.byId(it) == null }
                val known = JSONArray(ZeppApi.market(session, "$DEVICE/builtin?builtin_ids=${theirs.joinToString(",")}", asked))
                val storeIds = (0 until known.length()).map { known.getJSONObject(it) }.associate { it.optLong("builtin_id") to it.optLong("id") }
                for (id in keep) try {
                    val style = FaceStyle.byId(id)
                    val bytes = if (style != null) {
                        val sent = FaceDesign.decode(style, db.meta.get(WatchFaceSender.SENT_KEY + style.key)) ?: error("no design kept for it")
                        QuickLz.compressFace(WatchFaceSender.build(app, sent))
                    } else {
                        val o = find(JSONObject(ZeppApi.market(session, "$DEVICE/apps/${storeIds[id] ?: error("not in the store")}?recommend_count=0&styles=&id_type=1", asked)), id) ?: error("no file in the store's answer")
                        check(o.optBoolean("is_purchased") || o.optBoolean("is_free") && o.optDouble("price", 0.0) == 0.0) { "it is sold and not bought" }
                        ZeppApi.file(o.getString("download_url"))
                    }
                    check(WatchFaceFile.problem(bytes) == null && WatchFaceFile.faceId(bytes) == id) { "the file isn't this face" }
                    val plain = QuickLz.decompressFace(bytes).size
                    File(dir, "$id.bin").writeBytes(bytes)
                    Log.i(TAG, "backed up $id: ${bytes.size / 1024} KB, ${plain / 1024} KB unpacked")
                } catch (e: Exception) { missing += id; Log.w(TAG, "no backup of $id: ${e.message}") }
                note.writeText(JSONObject().put("order", JSONArray(order)).put("worn", worn).put("missing", JSONArray(missing)).toString())
                Log.i(TAG, "order $order, worn $worn, without a backup $missing")
            }
            "clear" -> {
                val o = JSONObject(note.readText()); val order = o.getJSONArray("order").longs()
                check(o.getJSONArray("missing").length() == 0) { "some faces have no backup" }
                val go = list().filter { it > 2 }
                check(go.all { it in order && File(dir, "$it.bin").length() > 88 }) { "a face on the watch isn't in the backup" }
                watch.switchWatchFace(1); delay(2000)
                for (id in go) { watch.removeWatchFace(id); delay(400) }
                Log.i(TAG, "left: ${list()}")
            }
            "fill" -> {
                var have = list()
                while (have.size < to) {
                    val n = (have.filter { it in FIRST..LAST }.maxOrNull() ?: (FIRST - 1)) - FIRST + 2
                    val id = FIRST + n - 1
                    val face = PictureFaces.build(app, PictureFaces.text(app, "$n")!!, photo = false)
                    for (k in 0 until 4) face[18 + k] = (id shr 8 * k).toByte()
                    if (n == 1L) Log.i(TAG, "a number face: ${face.size} bytes, ${QuickLz.decompressFace(face).size / 1024} KB unpacked")
                    val t0 = System.nanoTime()
                    try { watch.installWatchFace(face) }
                    catch (e: WatchFaceListFull) { Log.i(TAG, "REFUSED number $n with ${list().size} on the list"); return }
                    have = list()
                    check(id in have) { "number $n was taken but isn't listed: $have" }
                    Log.i(TAG, "number $n on, list ${have.size}, ${(System.nanoTime() - t0) / 1_000_000} ms")
                }
                Log.i(TAG, "stopped at ${have.size} without a refusal")
            }
            "unfill" -> {
                watch.switchWatchFace(1); delay(2000)
                for (id in list().filter { it in FIRST..LAST }) { watch.removeWatchFace(id); delay(300) }
                Log.i(TAG, "left: ${list()}")
            }
            "restore" -> {
                val o = JSONObject(note.readText()); val order = o.getJSONArray("order").longs()
                for (id in order) {
                    if (id in list()) continue
                    val face = File(dir, "$id.bin").readBytes()
                    for (attempt in 1..3) try { connected(); watch.installWatchFace(face); break }
                    catch (e: Exception) { Log.w(TAG, "restoring $id, try $attempt: ${e.message}"); if (attempt == 3) throw e; delay(4000) }
                    Log.i(TAG, "restored $id")
                }
                delay(2500)
                val now = list(); Log.i(TAG, "switch back: ${watch.switchWatchFace(o.getLong("worn"))}"); delay(1500)
                service.faces.refreshList(); service.faces.refreshCurrent()
                Log.i(TAG, "same order ${now == order}: $now, worn ${watch.currentWatchFace()}")
            }
            "room" -> {
                val worn = watch.currentWatchFace() ?: error("no answer about the face worn")
                val before = list()
                fun number(n: Long) = PictureFaces.build(app, PictureFaces.text(app, "$n")!!, photo = false).also { f -> for (k in 0 until 4) f[18 + k] = (FIRST + n - 1 shr 8 * k).toByte() }
                val glass = FaceDesign.decode(FaceStyle.GLASS, HeartlineDatabase.get(app).meta.get(WatchFaceSender.SENT_KEY + FaceStyle.GLASS.key)) ?: error("no Glass sent")
                val big = QuickLz.compressFace(WatchFaceSender.build(app, glass)).also { f -> for (k in 0 until 4) f[18 + k] = (FIRST + 1 shr 8 * k).toByte() }
                Log.i(TAG, "a big face: ${big.size} bytes, ${QuickLz.decompressFace(big).size} unpacked")
                try { watch.installWatchFace(number(1)); watch.installWatchFace(big); watch.installWatchFace(number(3)) }
                finally {
                    delay(2500); watch.switchWatchFace(worn); delay(2000)
                    for (id in list().filter { it in FIRST..LAST }) { watch.removeWatchFace(id); delay(500) }
                }
                Log.i(TAG, "back as it was: ${list() == before}")
                // Reading the log empties it on the watch, so the app's own collector gets it afterwards.
                val inbox = File(app.filesDir, "diary/inbox").apply { mkdirs() }
                val log = File(inbox, "${System.currentTimeMillis() / 1000}.txt")
                watch.saveHistory(0x07, System.currentTimeMillis() / 1000 - 86_400, log)
                log.readText().lineSequence().filter { l -> WANTED.any { it in l } }.toList().takeLast(60).forEach { Log.i(TAG, "log: ${it.take(200)}") }
                service.diary.readInbox()
            }
            else -> error("no such step")
        }
    }

    private fun JSONArray.longs() = (0 until length()).map { getLong(it) }

    /** The store's entry for the watch's face [id], wherever it is in [o]. */
    private fun find(o: Any?, id: Long): JSONObject? = when (o) {
        is JSONObject -> if (o.optJSONObject("metas")?.optLong("builtin_id") == id && o.optString("download_url").startsWith("https://")) o
            else o.keys().asSequence().firstNotNullOfOrNull { find(o.opt(it), id) }
        is JSONArray -> (0 until o.length()).firstNotNullOfOrNull { find(o.opt(it), id) }
        else -> null
    }

    private companion object {
        const val TAG = "FaceLimit"
        const val DEVICE = "market/devices/209/watch"
        const val FIRST = 62001L; const val LAST = 62255L
        val WANTED = listOf("vl:fz", "DIALCACHE", "Fatfs Room", "image_size", "freesectors", "free size")
        val one = Mutex()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
