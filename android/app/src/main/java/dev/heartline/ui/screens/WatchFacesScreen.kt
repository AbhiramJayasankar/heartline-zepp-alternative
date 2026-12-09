package dev.heartline.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.app.LinkState
import dev.heartline.service.BuiltInFace
import dev.heartline.service.WatchFaceSender
import dev.heartline.ui.Navigator
import dev.heartline.ui.components.ButtonStyle
import dev.heartline.ui.components.MutedText
import dev.heartline.ui.components.Panel
import dev.heartline.ui.components.PillButton
import dev.heartline.ui.components.SectionTitle
import dev.heartline.ui.theme.HL

/**
 * Watch faces: the Vortex faces that come with the app, drawn as they look on the watch, and a way to send a face file
 * of your own. Sending one takes about a minute; the watch then shows it and keeps it in its own face list.
 */
@Composable
fun WatchFacesScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val s by controller.watchFace.collectAsStateWithLifecycle()
    val conn by controller.connection.collectAsStateWithLifecycle()
    val connected = conn.state == LinkState.CONNECTED
    val sending = s.sending != null
    var picked by rememberSaveable { mutableStateOf(WatchFaceSender.BUILT_IN.first().file) }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(controller::sendWatchFaceFile) }

    Screen("Watch faces", onBack = { nav.pop() },
        subtitle = "Faces made for the GTR 2e's round screen. The watch keeps each one you send in its own list of faces.") {
        WatchFaceSender.BUILT_IN.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { face -> FaceTile(face, face.file == picked, Modifier.weight(1f)) { picked = face.file } }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
            Gap(12)
        }
        val face = WatchFaceSender.BUILT_IN.first { it.file == picked }
        Gap(4)
        PillButton(if (sending) "Sending…" else "Send ${face.name} to the watch", { controller.sendWatchFace(picked) }, Modifier.fillMaxWidth(),
            style = ButtonStyle.PULSE, enabled = connected && !sending)
        if (!connected) { Gap(6); MutedText("Connect the watch first.") }
        if (sending && s.progress != null) {
            Gap(12)
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(c.line)) {
                Box(Modifier.fillMaxWidth(s.progress!! / 100f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(c.pulse))
            }
            Gap(6)
            MutedText("${s.sending}: ${s.message ?: "sending"}, ${s.progress}%")
        } else if (s.message != null) {
            Gap(8)
            Text(s.message!!, style = HL.type.small, color = if (s.failed) c.pulse else c.ink)
        }

        Gap(24)
        SectionTitle("A face of your own")
        Gap(4)
        MutedText("A .bin face file made for the GTR 2 or GTR 2e, such as one from a watch face editor. Faces for other watches are refused.")
        Gap(10)
        PillButton("Choose a face file", { chooser.launch(arrayOf("application/octet-stream", "*/*")) }, Modifier.fillMaxWidth(),
            style = ButtonStyle.QUIET, enabled = connected && !sending)

        Gap(24)
        Panel {
            Text("Switching faces", style = HL.type.bodyStrong, color = c.ink)
            Gap(6)
            MutedText("The watch shows a face as soon as it has saved it. To go back to another one, press and hold the watch face " +
                "and swipe through the list. Sending a face again replaces the copy on the watch.")
        }
        Gap(24)
    }
}

@Composable
private fun FaceTile(face: BuiltInFace, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = HL.colors
    val context = LocalContext.current
    val image = remember(face.file) {
        runCatching { context.assets.open("faces/${face.file}.png").use { BitmapFactory.decodeStream(it) }.asImageBitmap() }.getOrNull()
    }
    Column(modifier.clip(RoundedCornerShape(16.dp)).border(if (selected) 2.dp else 1.dp, if (selected) c.pulse else c.line, RoundedCornerShape(16.dp))
        .clickable(role = Role.RadioButton, onClick = onClick).padding(10.dp)
        .semantics(mergeDescendants = true) { this.selected = selected; contentDescription = "${face.name}. ${face.about}" }) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape).background(androidx.compose.ui.graphics.Color.Black)) {
            image?.let { Image(it, null, Modifier.fillMaxWidth().aspectRatio(1f)) }
        }
        Gap(8)
        Text(face.name, style = HL.type.bodyStrong, color = c.ink)
        MutedText(face.about)
    }
}
