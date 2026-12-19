package dev.heartline.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.app.LinkState
import dev.heartline.service.Complication
import dev.heartline.service.ComplicationStyle
import dev.heartline.service.FaceColours
import dev.heartline.service.FaceComplications
import dev.heartline.service.FaceDesign
import dev.heartline.service.FaceDesigns
import dev.heartline.service.FaceStyle
import dev.heartline.ui.Icons
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.components.ButtonStyle
import dev.heartline.ui.components.FacePreview
import dev.heartline.ui.components.MutedText
import dev.heartline.ui.components.PillButton
import dev.heartline.ui.components.Segmented
import dev.heartline.ui.components.SectionTitle
import dev.heartline.ui.components.rememberFaceValues
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.raised
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

/** Where a face stands against the watch: on the wrist now, on the watch, edited since it was sent, or not there. */
private fun faceState(style: FaceStyle, design: FaceDesign, sent: FaceDesign?, current: Long?, onWatch: Boolean): String = when {
    current == style.id && sent != null && sent != design -> "On your wrist now · edited since"
    current == style.id -> "On your wrist now"
    onWatch && sent != null && sent != design -> "On the watch · edited since"
    onWatch -> "On the watch"
    else -> "Not on the watch yet"
}

/**
 * Watch faces: the three faces, swiped through, each live as it will look with the phone's own readings in it. Each
 * keeps one place on the watch, so sending one again replaces it there.
 */
@Composable
fun WatchFacesScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val designs by controller.faceDesigns.collectAsStateWithLifecycle()
    val sent by controller.sentFaceDesigns.collectAsStateWithLifecycle()
    val current by controller.currentWatchFace.collectAsStateWithLifecycle()
    val onWatch by controller.watchFaces.collectAsStateWithLifecycle()
    val values = rememberFaceValues(controller)
    val styles = FaceStyle.entries
    val pager = rememberPagerState(initialPage = styles.indexOfFirst { it.id == current }.coerceAtLeast(0)) { styles.size }
    val scope = rememberCoroutineScope()

    ScrollPage {
        WatchHeader("Watch faces", onBack = { nav.pop() })
        // Each page is the watch at its real size; the next face peeks in at the sides.
        val side = ((androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp - realWatchWidth()) / 2).coerceAtLeast(8.dp)
        HorizontalPager(pager, contentPadding = PaddingValues(horizontal = side), pageSpacing = 0.dp, modifier = Modifier.fillMaxWidth()) { page ->
            val style = styles[page]
            val off = (pager.currentPage - page + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().graphicsLayer {
                val k = 1f - 0.16f * off
                scaleX = k; scaleY = k; alpha = 1f - 0.45f * off
            }, contentAlignment = Alignment.Center) {
                val d = designs.getValue(style)
                OnWatch(haloOf(d)) { face ->
                    FacePreview(d, values, face.clip(CircleShape).clickable(onClickLabel = "Edit ${style.title}") {
                        if (pager.currentPage == page) nav.push(Route.WatchFaceEdit(style.key)) else scope.launch { pager.animateScrollToPage(page) }
                    })
                }
            }
        }
        Gap(14)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            styles.indices.forEach { i ->
                val on = i == pager.currentPage
                val w by animateFloatAsState(if (on) 22f else 7f, label = "dot")
                Box(Modifier.padding(horizontal = 3.dp).height(7.dp).width(w.dp).clip(RoundedCornerShape(50))
                    .background(if (on) c.ink else c.line))
            }
        }
        Gap(18)
        val style = styles[pager.currentPage]
        val design = designs.getValue(style)
        Column(Modifier.padding(horizontal = Gutter)) {
            AnimatedContent(style, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "face") { st ->
                val d = designs.getValue(st)
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(st.title, style = HL.type.title, color = c.ink, modifier = Modifier.semantics { heading() })
                    Gap(4)
                    StateChip(faceState(st, d, sent[st], current, st.id in onWatch.ids), current == st.id)
                    Gap(8)
                    Text(st.about, style = HL.type.small, color = c.inkSoft, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
            Gap(18)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Edit", { nav.push(Route.WatchFaceEdit(style.key)) }, Modifier.weight(1f), style = ButtonStyle.QUIET)
                SendButton(controller, style, design, sent[style], Modifier.weight(1.6f))
            }
            SendStatus(controller, style)
            Gap(20)
            MutedText("Each face has its own place on the watch, so sending one again replaces it there. Tap a face to change it; hold the face on the watch to switch between them.")
        }
    }
}

@Composable
private fun StateChip(text: String, live: Boolean) {
    val c = HL.colors
    Row(Modifier.clip(RoundedCornerShape(50)).background(if (live) c.pulse.copy(alpha = 0.14f) else c.surface)
        .border(1.dp, if (live) c.pulse.copy(alpha = 0.5f) else Color.Transparent, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (live) { Box(Modifier.size(7.dp).clip(CircleShape).background(c.pulse)); Spacer(Modifier.width(7.dp)) }
        Text(text, style = HL.type.label, color = if (live) c.pulse else c.inkSoft)
    }
}

/** Sends [style]'s design; says when the watch already has exactly this. */
@Composable
internal fun SendButton(controller: HeartlineController, style: FaceStyle, design: FaceDesign, sent: FaceDesign?, modifier: Modifier) {
    val s by controller.watchFace.collectAsStateWithLifecycle()
    val conn by controller.connection.collectAsStateWithLifecycle()
    val onWatch by controller.watchFaces.collectAsStateWithLifecycle()
    val connected = conn.state == LinkState.CONNECTED
    val sending = s.sending != null
    val room = onWatch.allows(style.id)
    val label = when {
        sending && s.sending == style.title -> "Sending… ${s.progress ?: 0}%"
        sending -> "Another face is sending"
        sent == design -> "Send again"
        else -> "Send to the watch"
    }
    PillButton(label, { controller.sendFaceDesign(style) }, modifier, style = ButtonStyle.PULSE, enabled = connected && !sending && room)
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
            Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(c.line)) {
                Box(Modifier.fillMaxWidth(s.progress!! / 100f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(c.pulse))
            }
            Gap(6)
            MutedText(s.message ?: "Sending to the watch")
        }
        conn.state != LinkState.CONNECTED -> { Gap(8); MutedText("Connect the watch to send.") }
        !onWatch.allows(style.id) -> { Gap(8); MutedText("The watch is full. Delete a face on the watch (hold the face, then swipe up on one) to make room.") }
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
