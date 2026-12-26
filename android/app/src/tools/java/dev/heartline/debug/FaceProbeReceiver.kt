package dev.heartline.debug

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import android.util.Log
import dev.heartline.service.WatchService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Debug builds only: sends a face file from the app's external files folder to the watch, the way "Choose a face
 * file" does, so a test face can be tried while someone else is using the phone. Needs the watch service running.
 * Logs under "FaceProbe".
 *
 *     adb push x.bin /sdcard/Android/data/dev.heartline/files/x.bin
 *     adb shell am broadcast -n dev.heartline/dev.heartline.debug.FaceProbeReceiver --es file x.bin
 *
 * A .png is sent as a screenshot of the phone would be. `--es style weave|weave-analog|cyber` builds and sends that face as the Watch faces page does (with `--es design
 * <json>`, a [dev.heartline.service.faces.FaceDesign] saved for it first). `--es forget 61001,61012` instead marks those faces as deleted on the watch (the Watch faces page's "Deleted on the
 * watch").
 */
class FaceProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        intent.getStringExtra("forget")?.let { ids ->
            val app = context.applicationContext
            val forget = ids.split(',').mapNotNull { it.trim().toLongOrNull() }
            val connection = object : ServiceConnection {
                override fun onServiceConnected(component: ComponentName?, binder: IBinder?) {
                    val service = (binder as? WatchService.LocalBinder)?.service ?: return
                    val self = this
                    scope.launch {
                        forget.forEach { service.faces.forget(it) }
                        Log.i(TAG, "forgot $forget; on the watch: ${service.faces.onWatch().encode()}")
                        app.unbindService(self)
                    }
                }
                override fun onServiceDisconnected(component: ComponentName?) {}
            }
            app.bindService(Intent(app, WatchService::class.java), connection, 0)
            return
        }
        // `--es list 1`: the faces the watch has; `--es remove 6396`: takes one off; `--es store 6396`: sends one from Zepp's
        // store (its shelf of everything has to have been opened once); `--es wear 6396`: switches to it.
        listOf("list", "remove", "store", "wear").firstOrNull { intent.hasExtra(it) }?.let { what ->
            val app = context.applicationContext
            val id = intent.getStringExtra(what)?.toLongOrNull() ?: 0
            val connection = object : ServiceConnection {
                override fun onServiceConnected(component: ComponentName?, binder: IBinder?) {
                    val service = (binder as? WatchService.LocalBinder)?.service ?: return
                    val self = this
                    scope.launch {
                        val t0 = System.nanoTime()
                        try {
                            when (what) {
                                "remove" -> service.faces.remove(id, "Face $id")
                                "wear" -> service.faces.switchTo(id, "Face $id")
                                "store" -> service.faces.sendStore(service.faceStore.status.value.face(id) ?: error("not in the shelves opened"))
                                else -> { service.faces.refreshList(); Log.i(TAG, "faces: ${service.watch.watchFaces()}") }
                            }
                            Log.i(TAG, "$what done in ${(System.nanoTime() - t0) / 1_000_000} ms: ${service.faces.status.value.message}")
                        } catch (e: Exception) { Log.w(TAG, "$what failed: ${e.message}") } finally { app.unbindService(self) }
                    }
                }
                override fun onServiceDisconnected(component: ComponentName?) {}
            }
            app.bindService(Intent(app, WatchService::class.java), connection, 0)
            return
        }
        intent.getStringExtra("render")?.let { key ->
            // `--es render <style> [--es design <json>]`: builds the face file and draws the face, its always-on
            // screen and a row of picker tiles into render-<style>*.png (nothing is sent), to check them off the page
            val style = dev.heartline.service.faces.FaceStyle.of(key) ?: run { Log.w(TAG, "no face $key"); return }
            val design = intent.getStringExtra("design")?.let { dev.heartline.service.faces.FaceDesign.decode(style, it) } ?: dev.heartline.service.faces.FaceDesigns.default(style)
            val out = context.getExternalFilesDir(null)
            val pending = goAsync()
            scope.launch {
                try {
                    val t = dev.heartline.service.faces.FaceTemplate.load(context, style.template ?: error("no template")) ?: error("no template")
                    val bin = t.build(design)
                    fun save(b: android.graphics.Bitmap, name: String) = File(out, name).outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                    save(t.look(design), "render-$key.png")
                    val aod = android.graphics.Bitmap.createBitmap(454, 454, android.graphics.Bitmap.Config.ARGB_8888)
                    t.drawAod(android.graphics.Canvas(aod), design, java.time.LocalTime.of(10, 8, 36))
                    save(aod, "render-$key-aod.png")
                    val kinds = listOf("hr", "steps", "battery", "temp", "date", "moon")
                    val tiles = android.graphics.Bitmap.createBitmap(150 * kinds.size, 150 + 52, android.graphics.Bitmap.Config.ARGB_8888)
                    val cv = android.graphics.Canvas(tiles).apply { drawColor(android.graphics.Color.DKGRAY) }
                    kinds.forEachIndexed { i, k ->
                        val kind = dev.heartline.service.faces.FaceComplications.kind(k)!!
                        cv.drawBitmap(dev.heartline.service.faces.FaceComplications.tile(k, kind.styles.first(), 0xFF8FE6FF.toInt(), t.parts), 150f * i, 0f, null)
                    }
                    cv.drawBitmap(dev.heartline.service.faces.FaceComplications.tile("hr-pill", dev.heartline.service.faces.ComplicationStyle.PILL, 0xFF8FE6FF.toInt(), t.parts, w = 168, h = 52), 0f, 150f, null)
                    save(tiles, "render-$key-tiles.png")
                    Log.i(TAG, "rendered $key: face file ${bin.size} bytes, spots ${design.spots.keys}")
                } catch (e: Exception) {
                    Log.w(TAG, "render failed $key: $e")
                } finally { pending.finish() }
            }
            return
        }
        intent.getStringExtra("style")?.let { key ->
            val app = context.applicationContext
            val style = dev.heartline.service.faces.FaceStyle.of(key) ?: run { Log.w(TAG, "no face $key"); return }
            val given = intent.getStringExtra("design")
            val connection = object : ServiceConnection {
                override fun onServiceConnected(component: ComponentName?, binder: IBinder?) {
                    val service = (binder as? WatchService.LocalBinder)?.service ?: return
                    val self = this
                    scope.launch {
                        try {
                            val design = given?.let { dev.heartline.service.faces.FaceDesign.decode(style, it) ?: error("bad design") }
                                ?: service.faces.design(style)
                            if (!intent.hasExtra("as")) given?.let { service.faces.setDesign(style, design) }
                            // `--ei as 61031` sends the wearer's own design under a test id, leaving their face alone.
                            val id = intent.getIntExtra("as", 0)
                            if (id == 0) service.faces.sendDesign(design) else {
                                val t0 = System.nanoTime()
                                val bytes = dev.heartline.service.faces.FaceTemplate.load(context, style.template!!)!!.build(design)
                                for (k in 0 until 4) bytes[18 + k] = (id shr 8 * k).toByte()
                                val plain = dev.heartline.protocol.QuickLz.decompressFace(bytes)
                                Log.i(TAG, "built ${bytes.size} bytes in ${(System.nanoTime() - t0) / 1_000_000} ms, ${plain.size} unpacked")
                                File(context.getExternalFilesDir(null), "built.bin").writeBytes(plain)
                                service.faces.sendPicture(key, bytes)
                            }
                            Log.i(TAG, "sent $key")
                        } catch (e: Exception) {
                            Log.w(TAG, "failed $key: ${e.message}")
                        } finally { app.unbindService(self) }
                    }
                }
                override fun onServiceDisconnected(component: ComponentName?) {}
            }
            if (!app.bindService(Intent(app, WatchService::class.java), connection, 0)) Log.w(TAG, "watch service not running")
            return
        }
        val name = intent.getStringExtra("file")
        if (name == null) { Log.w(TAG, "no file extra"); return }
        val file = File(context.getExternalFilesDir(null), name)
        if (!file.isFile) { Log.w(TAG, "missing $file"); return }
        // A receiver can't bind, but the application context can; flags 0 binds only if the service already runs.
        val app = context.applicationContext
        val connection = Sender(app, file, intent.getIntExtra("colours", 64), intent.getIntExtra("pieces", dev.heartline.protocol.PICTURE_PIECES), intent.getIntExtra("times", 1), intent.getStringExtra("part") ?: "TOP", intent.getIntExtra("gap", 0))
        if (!app.bindService(Intent(app, WatchService::class.java), connection, 0)) Log.w(TAG, "watch service not running")
        else Log.i(TAG, "sending $name (${file.length()} bytes)")
    }

    private class Sender(private val app: Context, private val file: File, private val colours: Int, private val pieces: Int, private val times: Int, private val part: String, private val gap: Int) : ServiceConnection {
        override fun onServiceConnected(component: ComponentName?, binder: IBinder?) {
            val service = (binder as? WatchService.LocalBinder)?.service ?: return
            // Sending takes a minute or more, so it carries on in the app's process (kept alive by the service).
            scope.launch {
                try {
                    if (gap > 0) service.watch.faceSettleMs = gap.toLong()   // the pause between faces, for this run of the app
                    if (file.name.endsWith(".png")) {
                        repeat(times) {
                        // A screenshot, sent as the phone-screen option sends one.
                        val t0 = System.nanoTime()
                        val shot = android.graphics.BitmapFactory.decodeFile(file.path)
                        val part = dev.heartline.service.ScreenPart.valueOf(part).crop(shot.width, shot.height)
                        val face = dev.heartline.service.faces.PictureFaces.build(app, dev.heartline.service.faces.PictureFaces.cut(shot, part), photo = false, colours = colours, pieces = pieces)
                        val plain = dev.heartline.protocol.QuickLz.decompressFace(face)
                        Log.i(TAG, "built ${face.size} bytes in ${(System.nanoTime() - t0) / 1_000_000} ms, ${plain.size} unpacked, ${dev.heartline.protocol.FaceContainer.unpack(plain).let { f -> "${f.images.size} pictures, ${f.params[5]?.all(3)?.size} draws" }}")
                        service.faces.sendPicture(file.name, face, quiet = true)
                        }
                        service.faces.endPictures()
                    } else if (times > 1) {
                        // An endurance run: the same file over and over, as fast as the phone's screen would go.
                        val face = file.readBytes()
                        repeat(times) { n -> service.faces.sendPicture(file.name, face, quiet = true); Log.i(TAG, "run ${n + 1}") }
                        service.faces.endPictures()
                    } else service.faces.sendFile(Uri.fromFile(file))
                    Log.i(TAG, "sent ${file.name}")
                } catch (e: Exception) {
                    Log.w(TAG, "failed ${file.name}: ${e.message}")
                } finally {
                    app.unbindService(this@Sender)
                }
            }
        }
        override fun onServiceDisconnected(component: ComponentName?) {}
    }

    private companion object {
        const val TAG = "FaceProbe"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
