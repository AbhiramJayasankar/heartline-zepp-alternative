package dev.heartline.ui.components.faces

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import dev.heartline.ble.rethrowIfCancelled
import dev.heartline.service.phone.ZeppApi
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.raised
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private data class FacePicture(val bitmap: Bitmap, val glow: Color?)

/** Zepp's own pictures of its faces (360 to 454 pixels across), kept on the phone once downloaded. */
private object FacePictures {
    private val memory = object : LruCache<String, FacePicture>(48 shl 20) { override fun sizeOf(key: String, value: FacePicture) = value.bitmap.byteCount }
    private val downloads = Semaphore(6)

    fun ready(url: String): FacePicture? = memory.get(url)
    suspend fun load(context: Context, url: String): FacePicture? = memory.get(url) ?: withContext(Dispatchers.IO) {
        val kept = File(File(context.cacheDir, "face-pictures").apply { mkdirs() }, url.substringAfter("://").replace(Regex("[^A-Za-z0-9.]"), "_").takeLast(120))
        val bytes = kept.takeIf { it.isFile }?.readBytes() ?: downloads.withPermit { ZeppApi.file(url) }
        val picture = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null.also { kept.delete() }
        if (!kept.isFile) File(kept.path + ".part").let { it.writeBytes(bytes); it.renameTo(kept) }
        val face = FacePicture(picture, withContext(Dispatchers.Default) { vividColour(picture) })
        memory.put(url, face); face
    }
}

/** The official picture of a face, round as on the watch; [title]'s first letter while it loads or when there is none. */
@Composable
fun FaceArt(url: String?, title: String, modifier: Modifier = Modifier, onGlow: (Color?) -> Unit = {}) {
    val c = HL.colors
    val context = LocalContext.current
    val picture by produceState(url?.let { FacePictures.ready(it) }, url) {
        if (value == null && url != null) value = try { FacePictures.load(context, url) } catch (e: Exception) { rethrowIfCancelled(e); null }
        value?.let { onGlow(it.glow) }
    }
    Box(modifier.clip(CircleShape).background(if (picture == null) c.raised else Color.Black), contentAlignment = Alignment.Center) {
        val p = picture?.bitmap
        if (p != null) Image(p.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(title.firstOrNull { it.isLetterOrDigit() }?.uppercase().orEmpty(), style = HL.type.section, color = c.inkSoft)
    }
}

/** The colour a face glows in behind the watch: the average of its vivid pixels, or null when it is all grey. */
private fun vividColour(b: Bitmap): Color? {
    val s = Bitmap.createScaledBitmap(b, 32, 32, true)
    val hsv = FloatArray(3); var r = 0f; var g = 0f; var bl = 0f; var w = 0f
    for (y in 0 until 32) for (x in 0 until 32) {
        val p = s.getPixel(x, y); android.graphics.Color.colorToHSV(p, hsv)
        val k = hsv[1] * hsv[2] * (p ushr 24) / 255f; if (k < 0.2f) continue
        r += k * (p shr 16 and 0xFF); g += k * (p shr 8 and 0xFF); bl += k * (p and 0xFF); w += k
    }
    return if (w < 6f) null else Color(r / w / 255f, g / w / 255f, bl / w / 255f)
}
