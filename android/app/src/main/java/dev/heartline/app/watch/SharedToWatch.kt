package dev.heartline.app.watch

import android.content.Intent
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow

/** What another app shared to "Send to watch", until the page has taken it: a picture or a piece of text. */
object SharedToWatch {
    data class Item(val picture: Uri? = null, val text: String? = null)
    val item = MutableStateFlow<Item?>(null)

    fun take(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        val picture = if (intent.type?.startsWith("image/") != true) null
            else if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
        if (picture != null) item.value = Item(picture = picture) else if (text != null) item.value = Item(text = text)
    }
}
