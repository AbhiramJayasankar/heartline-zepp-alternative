package dev.heartline.ui.screens.watch

import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.Gutter
import dev.heartline.ui.screens.faces.Label
import dev.heartline.ui.screens.faces.OnWatch
import dev.heartline.ui.screens.faces.WatchHeader
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.media.projection.MediaProjectionManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.app.LinkState
import dev.heartline.app.watch.SharedToWatch
import dev.heartline.service.faces.PictureCrop
import dev.heartline.service.faces.PictureFaces
import dev.heartline.service.faces.PictureTime
import dev.heartline.service.ScreenPart
import dev.heartline.service.ScreenShareState
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.components.ButtonStyle
import dev.heartline.ui.components.MutedText
import dev.heartline.ui.components.PillButton
import dev.heartline.ui.components.Segmented
import dev.heartline.ui.components.countdownClock
import dev.heartline.ui.components.scenes.rememberNow
import dev.heartline.ui.theme.HL
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Sends something of the phone's to the watch: a picture framed on the watch's own screen, a text, or the phone's
 * screen as a run of screenshots. What is about to be sent is always shown on the watch at the top.
 */
@Composable
fun SendToWatchScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val conn by controller.connection.collectAsStateWithLifecycle()
    val face by controller.watchFace.collectAsStateWithLifecycle()
    val onWatch by controller.watchFaces.collectAsStateWithLifecycle()
    val share by controller.screenShare.collectAsStateWithLifecycle()
    val connected = conn.state == LinkState.CONNECTED
    val room = onWatch.allows(PictureFaces.ID)

    var tab by rememberSaveable { mutableStateOf(if (share.running) "screen" else "picture") }
    var picture by remember { mutableStateOf<Bitmap?>(null) }
    var crop by remember { mutableStateOf(PictureCrop()) }
    var time by rememberSaveable { mutableStateOf(PictureTime.BOTTOM) }
    var text by rememberSaveable { mutableStateOf("") }
    var asFace by rememberSaveable { mutableStateOf(false) }
    var part by rememberSaveable { mutableStateOf(ScreenPart.TOP) }
    var minutes by rememberSaveable { mutableStateOf(5) }
    var note by remember { mutableStateOf<String?>(null) }

    fun load(uri: Uri) {
        scope.launch {
            val b = withContext(Dispatchers.IO) { runCatching { decode(context, uri) }.getOrNull() }
            if (b == null) note = "That picture couldn't be opened." else { picture = b; crop = PictureCrop(); note = null }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { load(it) } }
    fun choose() = pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    val askScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.takeIf { r.resultCode == Activity.RESULT_OK }?.let { controller.startScreenShare(it, part, minutes) }
    }
    // Something shared from another app, once.
    val shared by SharedToWatch.item.collectAsStateWithLifecycle()
    LaunchedEffect(shared) {
        val s = shared ?: return@LaunchedEffect
        SharedToWatch.item.value = null
        s.picture?.let { tab = "picture"; load(it) }
        s.text?.let { tab = "text"; text = it.take(MAX_TEXT) }
    }
    LaunchedEffect(tab) { note = null }
    val textFace by produceState<Bitmap?>(null, text) { value = withContext(Dispatchers.Default) { text.trim().takeIf { it.isNotEmpty() }?.let { PictureFaces.text(context, it) } } }

    Column(Modifier.fillMaxSize().background(c.paper).imePadding()) {
        WatchHeader("Send to watch", onBack = { nav.pop() })
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            OnWatch(c.pulse) { m ->
                val screen = m.clip(CircleShape).background(Color.Black)
                when (tab) {
                    "picture" -> picture?.let { PictureOnWatch(it, crop, time, screen) { crop = it } }
                        ?: Hint("Tap to choose a picture", screen.clickable(role = Role.Button) { choose() })
                    "text" -> when {
                        text.isBlank() -> Hint("Your text shows here", screen)
                        asFace -> textFace?.let { Image(it.asImageBitmap(), "The text as it will look on the watch", screen) } ?: Hint("Too long to read on the face", screen)
                        else -> Column(screen.padding(horizontal = 34.dp, vertical = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Note", style = HL.type.label, color = Color.White.copy(alpha = 0.6f))
                            Gap(6)
                            Text(text, style = HL.type.small, color = Color.White, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis, maxLines = 6)
                        }
                    }
                    else -> share.picture?.let { Image(it.asImageBitmap(), "The last screenshot the watch got", screen) } ?: Hint("Your screen shows here", screen)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp), horizontalArrangement = Arrangement.Center) {
            Segmented(listOf("picture" to "Picture", "text" to "Text", "screen" to "Phone screen"), tab, { tab = it })
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Gutter)) {
            Gap(10)
            when (tab) {
                "picture" -> {
                    if (picture != null) { MutedText("Drag and pinch the picture on the watch to frame it."); Gap(14) }
                    Label("Time over the picture")
                    Segmented(PictureTime.entries.map { it to it.label }, time, { time = it })
                    if (picture != null) { Gap(14); PillButton("Choose another picture", { choose() }, style = ButtonStyle.QUIET) }
                }
                "text" -> {
                    OutlinedTextField(text, { text = it.take(MAX_TEXT) }, label = { Text("Text") }, minLines = 3, maxLines = 7, modifier = Modifier.fillMaxWidth())
                    Gap(14)
                    Label("Show it as")
                    Segmented(listOf(false to "A message", true to "The watch face"), asFace, { asFace = it })
                    Gap(8)
                    MutedText(if (asFace) "It stays on your wrist until you change the face. Good for a shopping list or an address." else "It buzzes once and stays in the watch's notifications.")
                    Gap(14)
                    PillButton("Try calls and other apps", { nav.push(Route.SendNotification) }, style = ButtonStyle.QUIET)
                }
                else -> if (share.running) Sharing(share) else {
                    Label("Part of the screen")
                    Segmented(ScreenPart.entries.map { it to it.label }, part, { part = it })
                    Gap(14)
                    Label("Stop after")
                    Segmented(listOf(5 to "5 min", 15 to "15 min", 60 to "1 hour"), minutes, { minutes = it })
                    Gap(14)
                    MutedText("The watch can't take live video, so it gets a new screenshot about every 8 seconds while your screen changes. Your own watch face comes back when it stops.")
                    Gap(8)
                    MutedText("The watch saves every screenshot to its storage, so use this when you need it rather than all day. Android asks what to share first. Apps that block screenshots, such as banking apps, show black.")
                }
            }
            Gap(16)
        }
        Column(Modifier.fillMaxWidth().background(c.paper).padding(horizontal = Gutter, vertical = 10.dp).navigationBarsPadding()) {
            val busy = face.sending != null
            val sending = "Sending… ${face.progress ?: 0}%"
            val ready = connected && !busy
            when (tab) {
                "picture" -> if (picture == null) PillButton("Choose a picture", { choose() }, Modifier.fillMaxWidth(), style = ButtonStyle.PULSE)
                else PillButton(if (busy) sending else "Send to the watch", {
                    val p = picture!!; val cr = crop
                    scope.launch { controller.sendPicture(withContext(Dispatchers.Default) { PictureFaces.cut(p, cr) }, time) }
                }, Modifier.fillMaxWidth(), style = ButtonStyle.PULSE, enabled = ready && room)
                "text" -> PillButton(if (busy && asFace) sending else "Send to the watch", {
                    if (asFace) textFace?.let { controller.sendPicture(it, PictureTime.NONE) } else { controller.sendText(text.trim()); note = "Sent. Check your wrist." }
                }, Modifier.fillMaxWidth(), style = ButtonStyle.PULSE, enabled = text.isNotBlank() && if (asFace) ready && room && textFace != null else connected)
                else -> if (share.running) PillButton("Stop", { controller.stopScreenShare() }, Modifier.fillMaxWidth(), style = ButtonStyle.PRIMARY)
                else PillButton("Show my screen on the watch", {
                    askScreen.launch(context.getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
                }, Modifier.fillMaxWidth(), style = ButtonStyle.PULSE, enabled = ready && room)
            }
            val usesFace = tab != "text" || asFace
            val line = when {
                !connected -> "Connect the watch to send."
                usesFace && !room -> "The watch is full. Remove a face from it under Watch faces to make room."
                note != null -> note
                tab == "screen" -> share.message?.takeIf { !share.running }
                usesFace -> face.message
                else -> null
            }
            line?.let { Gap(8); Text(it, style = HL.type.small, color = if (usesFace && face.failed && it == face.message) c.pulse else c.inkSoft) }
        }
    }
}

private const val MAX_TEXT = 3000

/** What to do, written on the empty watch. */
@Composable
private fun Hint(text: String, modifier: Modifier) = Box(modifier, contentAlignment = Alignment.Center) {
    Text(text, style = HL.type.body, color = Color.White.copy(alpha = 0.72f), textAlign = TextAlign.Center, modifier = Modifier.padding(36.dp))
}

/** [picture] on the watch's screen as it will be sent, moved and sized with the fingers. */
@Composable
private fun PictureOnWatch(picture: Bitmap, crop: PictureCrop, time: PictureTime, modifier: Modifier, change: (PictureCrop) -> Unit) {
    val context = LocalContext.current
    val now by rememberUpdatedState(crop)
    val set by rememberUpdatedState(change)
    val clock = Instant.ofEpochMilli(rememberNow(5000).longValue).atZone(ZoneId.systemDefault()).toLocalTime()
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG) }
    Canvas(modifier.pointerInput(picture) {
        detectTransformGestures { centre, pan, zoom, _ ->
            val w = picture.width; val h = picture.height; val old = now.within(w, h); val across = size.width.toFloat()
            val s0 = old.scale(w, h, across); val next = old.copy(zoom = old.zoom * zoom).within(w, h); val s1 = next.scale(w, h, across)
            // The point under the fingers stays under them.
            val dx = centre.x - across / 2; val dy = centre.y - across / 2
            set(next.copy(cx = old.cx + (dx / s0 - (dx + pan.x) / s1) / w, cy = old.cy + (dy / s0 - (dy + pan.y) / s1) / h).within(w, h))
        }
    }.semantics { contentDescription = "Your picture on the watch. Drag and pinch to frame it" }) {
        val k = crop.within(picture.width, picture.height); val s = k.scale(picture.width, picture.height, size.width)
        drawIntoCanvas { canvas ->
            val n = canvas.nativeCanvas
            n.drawBitmap(picture, Matrix().apply { setTranslate(-k.cx * picture.width, -k.cy * picture.height); postScale(s, s); postTranslate(size.width / 2, size.height / 2) }, paint)
            n.save(); n.scale(size.width / PictureFaces.SIZE, size.width / PictureFaces.SIZE)
            PictureFaces.drawTime(context, n, time, clock); n.restore()
        }
    }
}

/** A run under way: how many the watch has had, how long each takes, and when it ends. */
@Composable
private fun Sharing(s: ScreenShareState) {
    val c = HL.colors
    val now by rememberNow()
    Text(s.waiting ?: "Sending the next screenshot", style = HL.type.section, color = c.ink)
    Gap(6)
    val left = ((s.until - now) / 1000).coerceAtLeast(0)
    MutedText((if (s.sent == 0) "Nothing sent yet." else "${s.sent} sent" + (s.lastSeconds?.let { ", the last one in %.1f seconds.".format(it) } ?: ".")) + " Stops in ${countdownClock(left)}.")
    Gap(10)
    MutedText("Open any app now. Stop here or from the notification.")
}

/** The picture at [uri], turned the right way up, at most 2,048 px across. */
private fun decode(context: Context, uri: Uri): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val k = 2048f / maxOf(info.size.width, info.size.height)
        if (k < 1) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
    }
