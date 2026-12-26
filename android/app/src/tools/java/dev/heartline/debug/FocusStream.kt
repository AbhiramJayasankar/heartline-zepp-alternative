package dev.heartline.debug

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * The back camera's view of the watch with a focus the laptop sets, while the phone shows
 * [BlackActivity]. The camera is on only while the laptop is connected to the local socket "heartline.focus".
 *
 * From the laptop, a line each: `f <dioptres>` sets the focus, `c <x> <y> <side>` the square of the 4000 x 3000 picture sent,
 * `e <iso> <nanoseconds>` the exposure, `n` says a picture arrived. Two at most are on their way, so a slow link shows fewer pictures and never old ones.
 * To the laptop, for each picture: length, focus the lens reports, 1 while it moves, nearest focus in dioptres, then a JPEG.
 */
class FocusStream(private val context: Context) {
    private val lock = Object()
    private var jpeg: ByteArray? = null
    private var number = 0L
    @Volatile private var result: TotalCaptureResult? = null
    @Volatile private var crop = intArrayOf(1400, 900, 1200)
    @Volatile private var focus = 9.4f
    @Volatile private var iso = 100
    @Volatile private var exposure = 33_333_333L
    @Volatile private var running = true
    private var server: LocalServerSocket? = null

    fun start() {
        Thread({
            try {
                open().use { s ->
                    server = s
                    while (running) s.accept().use { if (allowed(it)) runCatching { serve(it) }.onFailure { e -> Log.i(TAG, "ended: $e") } }
                }
            } catch (e: Exception) {
                if (running) Log.w(TAG, "no socket", e)
            }
        }, "focus-server").start()
    }

    /** The last stream may still be letting go of the name when the black screen comes back at once. */
    private fun open(): LocalServerSocket {
        repeat(25) { runCatching { return LocalServerSocket("heartline.focus") }; Thread.sleep(200) }
        return LocalServerSocket("heartline.focus")
    }

    fun stop() {
        running = false
        // accept() doesn't notice a close, so it is woken by a connection.
        runCatching { LocalSocket().use { it.connect(LocalSocketAddress("heartline.focus")) } }
        runCatching { server?.close() }
        synchronized(lock) { lock.notifyAll() }
    }

    // Any app on the phone could reach the socket, so only adb is let in: this is a camera.
    private fun allowed(client: LocalSocket) = client.peerCredentials.uid.let { it == Process.SHELL_UID || it == 0 }

    @SuppressLint("MissingPermission")
    private fun serve(client: LocalSocket) {
        val manager = context.getSystemService(CameraManager::class.java)
        val near = manager.getCameraCharacteristics("0").get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 10f
        val thread = HandlerThread("focus-camera").apply { start() }
        val handler = Handler(thread.looper)
        val opened = CountDownLatch(1)
        var camera: CameraDevice? = null
        val reader = ImageReader.newInstance(4000, 3000, ImageFormat.YUV_420_888, 3)
        try {
            manager.openCamera("0", object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) { camera = d; opened.countDown() }
                override fun onDisconnected(d: CameraDevice) { d.close(); runCatching { client.close() }; opened.countDown() }
                override fun onError(d: CameraDevice, e: Int) { d.close(); runCatching { client.close() }; opened.countDown() }
            }, handler)
            check(opened.await(8, TimeUnit.SECONDS) && camera != null) { "the camera didn't open" }
            reader.setOnImageAvailableListener({ r ->
                r.acquireLatestImage()?.use { image ->
                    val bytes = square(image)
                    synchronized(lock) { jpeg = bytes; number++; lock.notifyAll() }
                }
            }, handler)
            val ready = CountDownLatch(1)
            var session: CameraCaptureSession? = null
            camera!!.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(reader.surface)),
                { handler.post(it) }, object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) { session = s; ready.countDown() }
                    override fun onConfigureFailed(s: CameraCaptureSession) { ready.countDown() }
                }))
            check(ready.await(8, TimeUnit.SECONDS) && session != null) { "the camera session failed" }
            fun request() = camera!!.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(reader.surface)
                // The same exposure as the RAW photos, and nothing that sharpens or smooths: the picture has to show the lens.
                set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
                set(CaptureRequest.SENSOR_SENSITIVITY, iso)
                set(CaptureRequest.SENSOR_EXPOSURE_TIME, exposure)
                set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                set(CaptureRequest.LENS_FOCUS_DISTANCE, focus.coerceIn(0f, near))
                set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_OFF)
                set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_OFF)
            }.build()
            val room = Semaphore(2)
            val seen = object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, t: TotalCaptureResult) { result = t }
            }
            session!!.setRepeatingRequest(request(), seen, handler)
            Thread({
                runCatching {
                    client.inputStream.bufferedReader().forEachLine { line ->
                        val w = line.trim().split(' ')
                        when (w[0]) {
                            "f" -> { focus = w[1].toFloat(); session!!.setRepeatingRequest(request(), seen, handler) }
                            "n" -> room.release()
                            "e" -> { iso = w[1].toInt(); exposure = w[2].toLong(); session!!.setRepeatingRequest(request(), seen, handler) }
                            "c" -> crop = square(w[1].toInt(), w[2].toInt(), w[3].toInt())
                        }
                    }
                }
                runCatching { client.close() }
            }, "focus-orders").start()
            val out = DataOutputStream(client.outputStream.buffered(1 shl 16))
            var sent = number
            while (running) {
                if (!room.tryAcquire(5, TimeUnit.SECONDS)) break
                val picture = synchronized(lock) {
                    if (number == sent) lock.wait(2_000)
                    if (number == sent) null else { sent = number; jpeg }
                }
                if (picture == null) { room.release(); continue }
                val r = result
                out.writeInt(picture.size)
                out.writeFloat(r?.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: -1f)
                out.writeInt(if (r?.get(CaptureResult.LENS_STATE) == CameraMetadata.LENS_STATE_MOVING) 1 else 0)
                out.writeFloat(near)
                out.write(picture)
                out.flush()
            }
        } finally {
            runCatching { camera?.close() }
            handler.postDelayed({ reader.close(); thread.quitSafely() }, 300)
        }
    }

    private fun square(x: Int, y: Int, side: Int): IntArray {
        val s = side.coerceIn(200, 2400) and 1.inv()
        return intArrayOf(x.coerceIn(0, 4000 - s) and 1.inv(), y.coerceIn(0, 3000 - s) and 1.inv(), s)
    }

    /** The asked square of the picture as a JPEG. The chroma planes here are one interleaved plane, as in NV21, and are copied as such. */
    private fun square(image: Image): ByteArray {
        val (x, y, s) = crop
        val nv21 = ByteArray(s * s * 3 / 2)
        val light = image.planes[0].buffer
        val rows = image.planes[0].rowStride
        for (r in 0 until s) { light.position((y + r) * rows + x); light.get(nv21, r * s, s) }
        val v = image.planes[2].buffer
        val u = image.planes[1].buffer
        val colourRows = image.planes[2].rowStride
        val step = image.planes[2].pixelStride
        for (r in 0 until s / 2) {
            val from = (y / 2 + r) * colourRows + x / 2 * step
            val to = s * s + r * s
            if (step == 2 && from + s <= v.capacity()) { v.position(from); v.get(nv21, to, s) }
            else for (c in 0 until s / 2) { nv21[to + 2 * c] = v.get(from + c * step); nv21[to + 2 * c + 1] = u.get(from + c * step) }
        }
        return ByteArrayOutputStream(300_000).also { YuvImage(nv21, ImageFormat.NV21, s, s, null).compressToJpeg(Rect(0, 0, s, s), 55, it) }.toByteArray()
    }

    private companion object { const val TAG = "FocusStream" }
}
