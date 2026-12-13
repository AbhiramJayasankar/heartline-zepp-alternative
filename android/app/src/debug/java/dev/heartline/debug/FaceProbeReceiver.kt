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
 * `--es style weave|weave-analog|cyber` builds and sends that face as the Watch faces page does (with `--es design
 * <json>`, a [dev.heartline.service.FaceDesign] saved for it first). `--es forget 61001,61012` instead marks those faces as deleted on the watch (the Watch faces page's "Deleted on the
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
        intent.getStringExtra("render")?.let { key ->
            // `--es render <style> [--es design <json>]`: builds the face file and draws the face, its always-on
            // screen and a row of picker tiles into render-<style>*.png (nothing is sent), to check them off the page
            val style = dev.heartline.service.FaceStyle.of(key) ?: run { Log.w(TAG, "no face $key"); return }
            val design = intent.getStringExtra("design")?.let { dev.heartline.service.FaceDesign.decode(style, it) } ?: dev.heartline.service.FaceDesigns.default(style)
            val out = context.getExternalFilesDir(null)
            val pending = goAsync()
            scope.launch {
                try {
                    val t = dev.heartline.service.FaceTemplate.load(context, style.template ?: error("no template")) ?: error("no template")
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
                        val kind = dev.heartline.service.FaceComplications.kind(k)!!
                        cv.drawBitmap(dev.heartline.service.FaceComplications.tile(k, kind.styles.first(), 0xFF8FE6FF.toInt(), t.parts), 150f * i, 0f, null)
                    }
                    cv.drawBitmap(dev.heartline.service.FaceComplications.tile("hr-pill", dev.heartline.service.ComplicationStyle.PILL, 0xFF8FE6FF.toInt(), t.parts, w = 168, h = 52), 0f, 150f, null)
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
            val style = dev.heartline.service.FaceStyle.of(key) ?: run { Log.w(TAG, "no face $key"); return }
            val given = intent.getStringExtra("design")
            val connection = object : ServiceConnection {
                override fun onServiceConnected(component: ComponentName?, binder: IBinder?) {
                    val service = (binder as? WatchService.LocalBinder)?.service ?: return
                    val self = this
                    scope.launch {
                        try {
                            val design = given?.let { dev.heartline.service.FaceDesign.decode(style, it) ?: error("bad design") }
                                ?: service.faces.design(style)
                            given?.let { service.faces.setDesign(style, design) }
                            service.faces.sendDesign(design)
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
        val connection = Sender(app, file)
        if (!app.bindService(Intent(app, WatchService::class.java), connection, 0)) Log.w(TAG, "watch service not running")
        else Log.i(TAG, "sending $name (${file.length()} bytes)")
    }

    private class Sender(private val app: Context, private val file: File) : ServiceConnection {
        override fun onServiceConnected(component: ComponentName?, binder: IBinder?) {
            val service = (binder as? WatchService.LocalBinder)?.service ?: return
            // Sending takes a minute or more, so it carries on in the app's process (kept alive by the service).
            scope.launch {
                try {
                    service.faces.sendFile(Uri.fromFile(file))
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
