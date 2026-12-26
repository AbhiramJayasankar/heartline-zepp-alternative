package dev.heartline.service

import dev.heartline.service.faces.FaceDesign
import dev.heartline.service.faces.FaceStyle
import dev.heartline.service.faces.PictureCrop
import dev.heartline.service.faces.PictureFaces
import dev.heartline.service.faces.WatchFaceSender
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.WindowManager
import dev.heartline.HeartlineApp
import dev.heartline.MainActivity
import dev.heartline.R
import dev.heartline.ble.CrashGuard
import dev.heartline.ble.rethrowIfCancelled
import kotlin.math.hypot
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Which part of the phone's screen goes on the watch. */
enum class ScreenPart(val label: String) { TOP("Top"), MIDDLE("Middle"), BOTTOM("Bottom"), WHOLE("All of it");
    fun crop(w: Int, h: Int): PictureCrop = when (this) {
        TOP -> PictureCrop(0.5f, 0f); MIDDLE -> PictureCrop(); BOTTOM -> PictureCrop(0.5f, 1f)
        // Its corners just touch the round edge.
        WHOLE -> PictureCrop(zoom = minOf(w, h) / hypot(w.toFloat(), h.toFloat()))
    }
}

/** Where showing the phone's screen on the watch stands. */
data class ScreenShareState(
    val running: Boolean = false,
    val sent: Int = 0,
    /** Seconds from taking the last screenshot to the watch showing it. */
    val lastSeconds: Double? = null,
    /** Epoch milliseconds when it stops by itself. */
    val until: Long = 0,
    /** Why nothing is going out right now. */
    val waiting: String? = null,
    /** The last screenshot the watch got. */
    val picture: Bitmap? = null,
    /** How the last run ended. */
    val message: String? = null,
)

/**
 * Shows the phone's screen on the watch: a screenshot sent as the watch face, then the next as soon as the watch has
 * saved it, about every 8 seconds. The watch has no way to take live video. A screen that hasn't changed isn't sent again,
 * and it stops by itself after the time the wearer chose, because the watch writes each one to its storage.
 * Android asks for permission to see the screen each time.
 */
class ScreenToWatch : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CrashGuard.handler)
    private val app get() = application as HeartlineApp
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private val thread = HandlerThread("screen-to-watch").apply { start() }
    private val handler by lazy { Handler(thread.looper) }
    private var held: Image? = null
    private val imageLock = Any()
    private var job: Job? = null
    /** Set to end the run: what to tell the wearer. */
    @Volatile private var stopFor: String? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { if (job == null) stopSelf() else { stopFor = "Stopped"; say("Finishing the last one") }; return START_NOT_STICKY }
        val data = intent?.let { if (Build.VERSION.SDK_INT >= 33) it.getParcelableExtra(DATA, Intent::class.java) else @Suppress("DEPRECATION") it.getParcelableExtra(DATA) }
        if (data == null || job != null) { if (job == null) stopSelf(); return START_NOT_STICKY }
        val part = ScreenPart.entries[intent.getIntExtra(PART, 0)]
        val until = System.currentTimeMillis() + intent.getIntExtra(MINUTES, 5) * 60_000L
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Phone screen on the watch", NotificationManager.IMPORTANCE_LOW))
        startForeground(NOTE, notification("Starting"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        try { watchScreen(data) } catch (e: Exception) {
            state.value = ScreenShareState(message = "The phone didn't let Heartline see its screen: ${e.message}"); stopSelf(); return START_NOT_STICKY
        }
        state.value = ScreenShareState(running = true, until = until, waiting = "Taking the first screenshot")
        job = scope.launch { run(part, until) }
        return START_NOT_STICKY
    }

    private fun watchScreen(data: Intent) {
        val p = getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, data) ?: error("no permission")
        projection = p
        p.registerCallback(object : MediaProjection.Callback() {
            // The wearer ended it from the status bar, or the phone was locked.
            override fun onStop() { if (stopFor == null) stopFor = "The phone stopped sharing its screen" }
            override fun onCapturedContentResize(width: Int, height: Int) = resize(width, height)
        }, handler)
        val b = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        val r = open(b.width(), b.height())
        display = p.createVirtualDisplay("Heartline", r.width, r.height, resources.displayMetrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler)
    }

    /** A reader for a screen of [w] by [h], at up to 1,600 px: more than the watch can show, but the crop stays sharp. */
    private fun open(w: Int, h: Int): ImageReader {
        val s = (1600f / max(w, h)).coerceAtMost(1f)
        // One picture is held, one is being taken and one waits.
        return ImageReader.newInstance((w * s).toInt().coerceAtLeast(2), (h * s).toInt().coerceAtLeast(2), PixelFormat.RGBA_8888, 3).also { r ->
            // Taken as they come, or the oldest waiting ones would block the newest.
            r.setOnImageAvailableListener({ from ->
                synchronized(imageLock) { if (from === reader) runCatching { from.acquireLatestImage() }.getOrNull()?.let { held?.close(); held = it } }
            }, handler)
            synchronized(imageLock) { held?.close(); held = null; reader?.close(); reader = r }
        }
    }

    private fun resize(w: Int, h: Int) {
        val d = display ?: return
        val r = open(w, h)
        d.resize(r.width, r.height, resources.displayMetrics.densityDpi); d.surface = r.surface
    }

    /** The phone's screen as it is now; null until the first picture of it has come. */
    private fun screen(): Bitmap? = synchronized(imageLock) {
        val i = held ?: return null
        val plane = i.planes[0]
        val wide = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, i.height, Bitmap.Config.ARGB_8888)
        plane.buffer.rewind(); wide.copyPixelsFromBuffer(plane.buffer)
        Bitmap.createBitmap(wide, 0, 0, i.width, i.height)
    }

    /** The whole run, from the first screenshot to the wearer's own face being back. Asked to end by [stopFor]. */
    private suspend fun run(part: ScreenPart, until: Long) {
        val faces = app.realController.faces()
        val current = app.db.meta.get(WatchFaceSender.CURRENT_KEY)?.toLongOrNull()
        val before = current?.takeIf { it != PictureFaces.ID }
        // Glass is in the place these pictures go to, so it has to be sent again afterwards.
        val glass = if (current == FaceStyle.GLASS.id) FaceDesign.decode(FaceStyle.GLASS, app.db.meta.get(WatchFaceSender.SENT_KEY + FaceStyle.GLASS.key)) else null
        var last: IntArray? = null
        var failures = 0
        delay(600)   // the permission window closes first
        // A picture on its way always finishes: a transfer cut off half way leaves the watch waiting for the rest.
        while (stopFor == null) {
            if (System.currentTimeMillis() >= until) { stopFor = "Its time was up"; break }
            if ((app.realController.battery.value?.level ?: 100) <= LOW_BATTERY) { stopFor = "The watch's battery is low"; break }
            val wait = app.realController.watchBusy()
            if (wait != null) { say(wait); delay(1000); continue }
            val taken = System.nanoTime()
            val shot = screen()?.let { PictureFaces.cut(it, part.crop(it.width, it.height)) }
            if (shot == null) { delay(200); continue }
            val px = PictureFaces.pixels(shot)
            if (!PictureFaces.changed(last, px)) { say("Waiting for the phone's screen to change"); delay(300); continue }
            say(null)
            try {
                faces.sendPicture("The phone's screen", PictureFaces.build(this, shot, photo = false), quiet = true)
                last = px; failures = 0
                state.update { it.copy(sent = it.sent + 1, lastSeconds = (System.nanoTime() - taken) / 1e9, picture = shot) }
                note()
            } catch (e: Exception) {
                rethrowIfCancelled(e)
                if (++failures >= 4) { stopFor = e.message ?: "The watch didn't take it"; break }
                say("Trying again: ${e.message}"); delay(1500)
            }
        }
        release()
        val n = state.value.sent
        runCatching { faces.endPictures() }
        // Back to the face from before, which the watch still has.
        if (n > 0 && before != null) { say("Putting your watch face back"); runCatching { faces.switchTo(before, FaceStyle.byId(before)?.title ?: "Your face") } }
        else if (n > 0 && glass != null) { say("Putting Glass back on the watch"); runCatching { faces.sendDesign(glass) } }
        val why = stopFor ?: "Stopped"
        app.db.events.add("info", "Showed the phone's screen on the watch: $n sent. $why")
        state.update { it.copy(running = false, waiting = null, message = "$why. The watch got $n ${if (n == 1) "screenshot" else "screenshots"}.") }
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    private fun say(waiting: String?) { if (state.value.waiting != waiting) { state.update { it.copy(waiting = waiting) }; note() } }
    private fun note() = state.value.let { s -> getSystemService(NotificationManager::class.java).notify(NOTE, notification(s.waiting ?: "Sent ${s.sent}" + (s.lastSeconds?.let { ", the last in %.0f s".format(it) } ?: ""))) }

    private fun release() {
        runCatching { display?.release() }; display = null
        runCatching { projection?.stop() }; projection = null
        synchronized(imageLock) { runCatching { held?.close(); reader?.close() }; held = null; reader = null }
    }

    override fun onDestroy() {
        release(); scope.cancel(); thread.quitSafely()
        state.update { it.copy(running = false, waiting = null) }
        super.onDestroy()
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, ScreenToWatch::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat_heartline).setContentTitle("Your screen is on the watch").setContentText(text)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build()).build()
    }

    companion object {
        private const val CHANNEL = "screen-to-watch"
        private const val NOTE = 41
        private const val STOP = "stop"
        private const val DATA = "data"
        private const val PART = "part"
        private const val MINUTES = "minutes"
        private const val LOW_BATTERY = 15
        private val state = MutableStateFlow(ScreenShareState())
        val share: StateFlow<ScreenShareState> = state

        /** [permission] is what Android's own "share your screen" window gave back. */
        fun start(context: Context, permission: Intent, part: ScreenPart, minutes: Int) {
            context.startForegroundService(Intent(context, ScreenToWatch::class.java).putExtra(DATA, permission).putExtra(PART, part.ordinal).putExtra(MINUTES, minutes))
        }
        fun stop(context: Context) { context.startService(Intent(context, ScreenToWatch::class.java).setAction(STOP)) }
    }
}
