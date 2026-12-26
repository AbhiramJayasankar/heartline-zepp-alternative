package dev.heartline.ui.screens.faces

import dev.heartline.ui.components.charts.label
import dev.heartline.ui.components.charts.of
import dev.heartline.ui.components.faces.FaceArt
import dev.heartline.ui.components.faces.FacePreview
import dev.heartline.ui.components.faces.rememberFaceValues
import dev.heartline.ui.components.map.values
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.Gutter
import dev.heartline.ui.screens.NavGroup
import dev.heartline.ui.screens.ScrollPage
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.app.LinkState
import dev.heartline.service.faces.FaceDesign
import dev.heartline.service.faces.FaceDesigns
import dev.heartline.service.faces.FaceStyle
import dev.heartline.service.faces.GlassFaces
import dev.heartline.service.faces.OtherFace
import dev.heartline.service.faces.WatchFaceSender
import dev.heartline.ui.Icons
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.raised
import kotlin.math.absoluteValue
import kotlinx.coroutines.launch

/** Where a face stands against the watch: on the wrist now, on the watch, edited since it was sent, or not there. */
private fun faceState(style: FaceStyle, design: FaceDesign, sent: FaceDesign?, worn: FaceStyle?, onWatch: Boolean): String = when {
    worn == style && sent != null && sent != design -> "On your wrist now · edited since"
    worn == style -> "On your wrist now"
    onWatch && sent != null && sent != design -> "On the watch · edited since"
    onWatch -> "On the watch"
    else -> "Not on the watch yet"
}

/** A face on the watch: one of Heartline's own ([style]), or any other with its name and the store's picture. */
private class OnWatchFace(val id: Long, val style: FaceStyle?, val other: OtherFace?) { val title get() = style?.title ?: other!!.title }

/**
 * Every face on the watch, swiped through, with a strip of all of them to jump by. Heartline's own are live, with the
 * phone's readings in them; the others have the store's picture. What isn't on the watch is in the store.
 */
@Composable
fun WatchFacesScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val designs by controller.faceDesigns.collectAsStateWithLifecycle()
    val sent by controller.sentFaceDesigns.collectAsStateWithLifecycle()
    val current by controller.currentWatchFace.collectAsStateWithLifecycle()
    val onWatch by controller.watchFaces.collectAsStateWithLifecycle()
    val look by controller.weaveLook.collectAsStateWithLifecycle()
    val others by controller.otherWatchFaces.collectAsStateWithLifecycle()
    val order by controller.watchFaceOrder.collectAsStateWithLifecycle()
    val values = rememberFaceValues(controller)
    val context = LocalContext.current
    // Glass's place on the watch is a picture's when a picture was sent last.
    val glass = sent[FaceStyle.GLASS] != null
    val faces = remember(onWatch.ids, others, glass, order, look) {
        val styles = FaceStyle.offered(look).filter { it != FaceStyle.GLASS || GlassFaces.available(context) }
        val ours = styles.filter { it.id in onWatch.ids && (it != FaceStyle.GLASS || glass) }.map { OnWatchFace(it.id, it, null) }
        // Sent by an older Heartline, or a picture from Send to watch.
        val older = onWatch.ids.filter { WatchFaceSender.styleOn(it, glass) == null }.map { OnWatchFace(it, null, OtherFace(it, WatchFaceSender.builtIn(it)?.name)) }
        // Before the watch has ever been connected there is nothing on the list, so Heartline's own stand here.
        (ours + older + others.map { OnWatchFace(it.id, null, it) }).distinctBy { it.id }
            // As they come on the watch itself; one sent since it was last asked goes to the end.
            .sortedBy { f -> order.indexOf(f.id).let { if (it < 0) Int.MAX_VALUE else it } }.ifEmpty { styles.map { OnWatchFace(it.id, it, null) } }
    }
    val pager = rememberPagerState(initialPage = faces.indexOfFirst { it.id == current }.coerceAtLeast(0)) { faces.size }
    val scope = rememberCoroutineScope()
    val conn by controller.connection.collectAsStateWithLifecycle()
    val status by controller.watchFace.collectAsStateWithLifecycle()
    val connected = conn.state == LinkState.CONNECTED
    val free = connected && status.sending == null
    // It can have been changed on the watch since.
    LaunchedEffect(connected) { if (connected) { controller.refreshWatchFace(); controller.refreshWatchFaces() } }
    // Opens on the face worn, which can arrive a moment after the page.
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(current, faces) { if (!opened) faces.indexOfFirst { it.id == current }.takeIf { it >= 0 }?.let { pager.scrollToPage(it); opened = true } }
    var removing by remember { mutableStateOf<OnWatchFace?>(null) }
    var naming by remember { mutableStateOf<OnWatchFace?>(null) }

    ScrollPage {
        WatchHeader("Watch faces", onBack = { nav.pop() })
        // Each page is the watch at its real size; the next face peeks in at the sides.
        val side = ((LocalConfiguration.current.screenWidthDp.dp - realWatchWidth()) / 2).coerceAtLeast(8.dp)
        HorizontalPager(pager, contentPadding = PaddingValues(horizontal = side), pageSpacing = 0.dp, key = { faces.getOrNull(it)?.id ?: -it }, modifier = Modifier.fillMaxWidth()) { page ->
            val f = faces.getOrNull(page) ?: return@HorizontalPager
            val off = (pager.currentPage - page + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().graphicsLayer {
                val k = 1f - 0.16f * off
                scaleX = k; scaleY = k; alpha = 1f - 0.45f * off
            }, contentAlignment = Alignment.Center) {
                val d = f.style?.let { designs.getValue(it) }
                var halo by remember(f.id) { mutableStateOf<Color?>(null) }
                OnWatch(d?.let { haloOf(it) } ?: halo ?: c.inkSoft) { face ->
                    if (d != null) FacePreview(d, values, face.clip(CircleShape).clickable(onClickLabel = "Edit ${f.title}") {
                        if (pager.currentPage == page) nav.push(Route.WatchFaceEdit(f.style.key)) else scope.launch { pager.animateScrollToPage(page) }
                    })
                    else FaceArt(f.other?.picture, f.title, face) { halo = it }
                }
            }
        }
        Gap(12)
        FaceStrip(faces, designs, values, pager.targetPage, current) { scope.launch { pager.animateScrollToPage(it) } }
        Gap(18)
        val f = faces[pager.currentPage.coerceIn(faces.indices)]
        Column(Modifier.padding(horizontal = Gutter)) {
            AnimatedContent(f, contentKey = { it.id to it.style }, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "face") { a ->
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(a.title, style = HL.type.title, color = c.ink, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
                    Gap(4)
                    val worn = a.id == current
                    StateChip(if (a.style != null) faceState(a.style, designs.getValue(a.style), WatchFaceSender.sentTo(a.style, sent), if (worn) a.style else null, a.id in onWatch.ids && (a.style != FaceStyle.GLASS || glass))
                        else if (worn) "On your wrist now" else "On the watch", worn)
                    Gap(8)
                    Text(a.style?.about ?: WatchFaceSender.builtIn(a.id)?.about ?: if (a.other?.own == true) "Came with the watch" else "From Zepp's store",
                        style = HL.type.small, color = c.inkSoft, textAlign = TextAlign.Center)
                }
            }
            Gap(18)
            val style = f.style
            if (style != null) {
                val design = designs.getValue(style)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Edit", { nav.push(Route.WatchFaceEdit(style.key)) }, Modifier.weight(1f), style = ButtonStyle.QUIET, tall = true)
                    SendButton(controller, style, design, WatchFaceSender.sentTo(style, sent), Modifier.weight(1f))
                }
                // Edited since it was sent: the one on the watch can still be worn as it is.
                if (style.id in onWatch.ids && f.id != current && WatchFaceSender.sentTo(style, sent).let { it != null && it != design }) {
                    Gap(10)
                    PillButton("Switch without the changes", { controller.switchWatchFace(style.id, style.title) }, Modifier.fillMaxWidth(), style = ButtonStyle.QUIET, enabled = free, tall = true)
                }
                SendStatus(controller, style)
            } else {
                val own = f.other?.own == true
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // What the store has no name for can be given one.
                    if (own || f.other?.known == false && WatchFaceSender.builtIn(f.id) == null) PillButton("Rename", { naming = f }, Modifier.weight(1f), style = ButtonStyle.QUIET, tall = true)
                    if (!own) PillButton("Remove", { removing = f }, Modifier.weight(1f), style = ButtonStyle.QUIET, enabled = free, tall = true)
                    if (f.id != current) PillButton("Switch to it", { controller.switchWatchFace(f.id, f.title) }, Modifier.weight(1f), style = ButtonStyle.PULSE, enabled = free)
                }
                if (!connected) { Gap(8); Text("Connect the watch to switch.", style = HL.type.small, color = c.inkSoft, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
                else status.message?.takeIf { f.title in it && status.sending == null }?.let { Gap(10); Text(it, style = HL.type.small, color = if (status.failed) c.pulse else c.ink) }
            }
            Gap(18)
            NavGroup { IconRow(Icons.grid, "Face store", "Get more faces", c.oxygen) { nav.push(Route.FaceStore) } }
        }
    }
    naming?.let { f -> NameDialog(f.other?.name.orEmpty(), "Face ${f.id}", { naming = null }) { controller.nameWatchFace(f.id, it); naming = null } }
    removing?.let { f -> RemoveDialog(f.title, if (f.other?.known == true) "If you want it back, it is in the face store." else "Heartline can't put this one back.", { removing = null }) { removing = null; controller.removeWatchFace(f.id, f.title) } }
}

/** All the faces small, in one row that keeps the shown one in the middle; a dot marks the one on the wrist. */
@Composable
private fun FaceStrip(faces: List<OnWatchFace>, designs: Map<FaceStyle, FaceDesign>, values: Map<String, String>, shown: Int, worn: Long?, open: (Int) -> Unit) {
    val c = HL.colors
    val strip = rememberLazyListState()
    val size = 52.dp
    val px = with(LocalDensity.current) { size.roundToPx() }
    LaunchedEffect(shown, faces.size) {
        val w = strip.layoutInfo.run { viewportEndOffset + viewportStartOffset }
        strip.animateScrollToItem(shown.coerceIn(faces.indices), -((w - px) / 2).coerceAtLeast(0))
    }
    LazyRow(state = strip, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), contentPadding = PaddingValues(horizontal = Gutter), modifier = Modifier.fillMaxWidth()) {
        itemsIndexed(faces, key = { _, f -> f.id }) { i, f ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(size).clip(CircleShape).border(2.dp, if (i == shown) c.ink else Color.Transparent, CircleShape)
                    .clickable(role = Role.Tab, onClickLabel = "Show ${f.title}") { open(i) }.semantics { selected = i == shown; contentDescription = f.title }.padding(5.dp)) {
                    val m = Modifier.fillMaxSize().clip(CircleShape)
                    if (f.style != null) FacePreview(designs.getValue(f.style), values, m) else FaceArt(f.other?.picture, f.title, m)
                }
                Gap(5)
                Box(Modifier.size(5.dp).clip(CircleShape).background(if (f.id == worn) c.pulse else Color.Transparent))
            }
        }
    }
}

@Composable
internal fun RemoveDialog(title: String, about: String, close: () -> Unit, remove: () -> Unit) {
    val c = HL.colors
    AlertDialog(onDismissRequest = close, containerColor = c.surface,
        title = { Text("Remove $title from the watch?", style = HL.type.section, color = c.ink) },
        text = { MutedText(about) },
        confirmButton = { TextButton(remove) { Text("Remove", color = c.pulse) } },
        dismissButton = { TextButton(close) { Text("Keep it", color = c.inkSoft) } })
}

@Composable
internal fun StateChip(text: String, live: Boolean) {
    val c = HL.colors
    Row(Modifier.clip(RoundedCornerShape(50)).background(if (live) c.pulse.copy(alpha = 0.14f) else c.surface)
        .border(1.dp, if (live) c.pulse.copy(alpha = 0.5f) else Color.Transparent, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (live) { Box(Modifier.size(7.dp).clip(CircleShape).background(c.pulse)); Spacer(Modifier.width(7.dp)) }
        Text(text, style = HL.type.label, color = if (live) c.pulse else c.inkSoft)
    }
}

/** Gets [design] on the wrist: switches to it when the watch already has exactly this, otherwise sends it. */
@Composable
internal fun SendButton(controller: HeartlineController, style: FaceStyle, design: FaceDesign, sent: FaceDesign?, modifier: Modifier) {
    val s by controller.watchFace.collectAsStateWithLifecycle()
    val conn by controller.connection.collectAsStateWithLifecycle()
    val onWatch by controller.watchFaces.collectAsStateWithLifecycle()
    val connected = conn.state == LinkState.CONNECTED
    val sending = s.sending != null
    val current by controller.currentWatchFace.collectAsStateWithLifecycle()
    val room = onWatch.allows(style.id)
    val switches = sent == design && style.id in onWatch.ids && current != style.id
    val label = when {
        sending && s.sending == style.title -> "Sending… ${s.progress ?: 0}%"
        sending -> "Another face is sending"
        switches -> "Switch to it"
        sent == design -> "Send again"
        else -> "Send to the watch"
    }
    PillButton(label, { if (switches) controller.switchWatchFace(style.id, style.title) else controller.sendFaceDesign(style) }, modifier, style = ButtonStyle.PULSE, enabled = connected && !sending && room)
}

@Composable
internal fun SendStatus(controller: HeartlineController, style: FaceStyle) {
    val c = HL.colors
    val s by controller.watchFace.collectAsStateWithLifecycle()
    val conn by controller.connection.collectAsStateWithLifecycle()
    val onWatch by controller.watchFaces.collectAsStateWithLifecycle()
    when {
        s.sending == style.title && s.progress != null -> {
            Gap(10)
            SendProgress(s.progress!!)
            Gap(6)
            MutedText(s.message ?: "Sending to the watch")
        }
        conn.state != LinkState.CONNECTED -> { Gap(8); MutedText("Connect the watch to send.") }
        !onWatch.allows(style.id) -> { Gap(8); MutedText("The watch is full. Swipe to a face you no longer want and remove it to make room.") }
        s.message != null && s.sending == null -> { Gap(8); Text(s.message!!, style = HL.type.small, color = if (s.failed) c.pulse else c.ink) }
    }
}

/** Cyber comes in three colours. */
@Composable
internal fun CyberColours(design: FaceDesign, change: (FaceDesign) -> Unit) {
    val c = HL.colors
    Label("Colour")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FaceDesigns.CYBER_PALETTES.forEach { p ->
            val on = design.palette == p.key
            Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(c.raised).border(if (on) 2.dp else 1.dp, if (on) Color(p.accent) else Color.Transparent, RoundedCornerShape(16.dp))
                .clickable(role = Role.RadioButton) { change(design.copy(palette = p.key, colours = design.colours.copy(digits = p.accent))) }
                .semantics { selected = on }.padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(30.dp).clip(CircleShape).background(Color(p.accent)))
                Gap(6)
                Text(p.name, style = HL.type.label, color = c.ink)
            }
        }
    }
    Gap(12)
    MutedText("The colour of Cyber's time and numbers; its rings stay violet. The watch keeps one Cyber, so sending another colour replaces it there.")
}

@Composable
internal fun Label(text: String) {
    Text(text, style = HL.type.label, color = HL.colors.inkSoft)
    Gap(6)
}

/** The colour a face glows in behind the watch: its digits' (Cyber: its palette's). */
internal fun haloOf(d: FaceDesign): Color = Color(
    if (d.style == FaceStyle.CYBER) FaceDesigns.CYBER_PALETTES.firstOrNull { it.key == d.palette }?.accent ?: d.colours.digits else d.colours.digits)

@Composable
internal fun SendProgress(percent: Int) {
    val c = HL.colors
    Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(c.line)) {
        Box(Modifier.fillMaxWidth(percent / 100f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(c.pulse))
    }
}
