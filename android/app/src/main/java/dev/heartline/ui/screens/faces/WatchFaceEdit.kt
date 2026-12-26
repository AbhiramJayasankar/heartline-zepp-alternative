package dev.heartline.ui.screens.faces

import dev.heartline.ui.components.charts.label
import dev.heartline.ui.components.charts.of
import dev.heartline.ui.components.faces.FacePart
import dev.heartline.ui.components.faces.FacePreview
import dev.heartline.ui.components.faces.facePartAt
import dev.heartline.ui.components.faces.rememberFaceValues
import dev.heartline.ui.components.faces.rememberPhoneFace
import dev.heartline.ui.components.map.valueRange
import dev.heartline.ui.components.map.values
import dev.heartline.ui.components.scenes.Scene
import dev.heartline.ui.components.scenes.glow
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.Gutter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.service.faces.AodDesign
import dev.heartline.service.faces.Complication
import dev.heartline.service.faces.ComplicationParts
import dev.heartline.service.faces.ComplicationStyle
import dev.heartline.service.faces.FaceComplications
import dev.heartline.service.faces.FaceDesign
import dev.heartline.service.faces.FaceDesigns
import dev.heartline.service.faces.FaceStyle
import dev.heartline.service.faces.FaceTaps
import dev.heartline.service.faces.FaceTemplate
import dev.heartline.service.faces.FaceTheme
import dev.heartline.service.faces.FaceTouch
import dev.heartline.service.faces.GlassChoice
import dev.heartline.service.faces.GlassFaces
import dev.heartline.service.faces.GlassScene
import dev.heartline.service.faces.WatchFaceSender
import dev.heartline.service.faces.upperHex
import dev.heartline.ui.Navigator
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.HL
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One face, edited with the watch pinned at the top. Three tabs: what the complications are (tap one on the face, then
 * pick from drawings of each), the colours (tap any part of the face, then the picker), and the always-on screen.
 * Everything is kept on the phone and goes to the watch when sent.
 */
@Composable
fun WatchFaceEditScreen(controller: HeartlineController, nav: Navigator, key: String) {
    val c = HL.colors
    // Weave is one face with two looks; the page shows the one it has.
    val look by controller.weaveLook.collectAsStateWithLifecycle()
    val style = (FaceStyle.of(key) ?: FaceStyle.WEAVE).let { if (it.weave) look else it }
    // Cyber and Glass have no complications or colours of their own to choose: Cyber is one page, Glass its scenes and the always-on screen.
    val single = !style.weave
    val designs by controller.faceDesigns.collectAsStateWithLifecycle()
    val sent by controller.sentFaceDesigns.collectAsStateWithLifecycle()
    val saved = designs.getValue(style)
    // What is shown while a colour or slider is being dragged, and until the saved design catches up with a change
    var draft by remember(style) { mutableStateOf<FaceDesign?>(null) }
    LaunchedEffect(saved, draft) { if (draft == saved) draft = null }
    val design = draft ?: saved
    val values = rememberFaceValues(controller)
    var tab by rememberSaveable { mutableStateOf(when { style == FaceStyle.GLASS -> "scene"; single -> "colours"; else -> "layout" }) }
    var place by rememberSaveable(style) { mutableStateOf(design.spots.keys.firstOrNull()) }
    if (place !in design.spots) place = design.spots.keys.firstOrNull()
    // The always-on screen's own place being changed, apart from the face's
    val aodSpots = design.aodView().spots
    var aodPlace by rememberSaveable(style) { mutableStateOf(aodSpots.keys.firstOrNull()) }
    if (aodPlace !in aodSpots) aodPlace = aodSpots.keys.firstOrNull()
    var part by rememberSaveable(style) { mutableStateOf(FacePart.DIGITS) }
    if (part != FacePart.DIGITS && !FacePart.isDashes(part) && part !in design.layout.slots) part = FacePart.DIGITS
    fun change(d: FaceDesign) { draft = d; controller.setFaceDesign(d) }
    fun preview(d: FaceDesign) { draft = d }
    val template = rememberPhoneFace(design)?.template

    Column(Modifier.fillMaxSize().background(c.paper)) {
        WatchHeader(style.title, onBack = { nav.pop() }) {
            if (design != FaceDesigns.default(style)) PillButton("Reset", { change(FaceDesigns.default(style)) }, style = ButtonStyle.QUIET)
        }
        // The whole watch, as on the Watch page, with the face being edited on it.
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            OnWatch(haloOf(design)) { face ->
                FacePreview(design, values, face,
                    selected = when (tab) { "layout" -> place; "colours" -> part.takeIf { !single }; else -> aodPlace.takeIf { design.aod.complications } },
                    onTap = if (single) null else { x, y ->
                        when (tab) {
                            "layout" -> design.spots.minByOrNull { (_, s) -> hypot(s.x - x, s.y - y) }
                                ?.takeIf { (_, s) -> hypot(s.x - x, s.y - y) < 80f * s.z }?.let { place = it.key }
                            "colours" -> part = facePartAt(design, template, x, y)
                            "aod" -> if (design.aod.complications) aodSpots.minByOrNull { (_, s) -> hypot(s.x - x, s.y - y) }
                                ?.takeIf { (_, s) -> hypot(s.x - x, s.y - y) < 80f * s.z }?.let { aodPlace = it.key }
                        }
                    },
                    aod = tab == "aod" && (style != FaceStyle.GLASS || design.live),
                    description = if (tab == "aod") "${style.title}'s always-on screen" else "${style.title} as it will look on the watch")
            }
        }
        if (style != FaceStyle.CYBER) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp), horizontalArrangement = Arrangement.Center) {
                Segmented(if (style == FaceStyle.GLASS) listOf("scene" to "Scene", "aod" to "Always-on")
                    else listOf("layout" to "Layout", "colours" to "Colours", "aod" to "Always-on"), tab, { tab = it })
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Gutter)) {
            Gap(10)
            when {
                style == FaceStyle.CYBER -> CyberColours(design, ::change)
                style == FaceStyle.GLASS -> if (tab == "aod") GlassAsleep(design, ::change, ::preview) else GlassScenes(design, ::change)
                tab == "layout" -> {
                    Label("Time")
                    Segmented(listOf(FaceStyle.WEAVE to "Digital", FaceStyle.WEAVE_ANALOG to "Analogue"), style, { controller.setWeaveLook(it) })
                    Gap(16)
                    LayoutPanel(design, place, ::change)
                    Gap(14); OnTheWatch(design, place)
                }
                tab == "colours" -> ColourPanel(controller, design, part, ::change, ::preview)
                else -> AodPanel(design, aodPlace, ::change, ::preview)
            }
            Gap(16)
        }
        Column(Modifier.fillMaxWidth().background(c.paper).padding(horizontal = Gutter, vertical = 10.dp).navigationBarsPadding()) {
            if (!single) TouchChoice(design, ::change)
            SendButton(controller, style, saved, WatchFaceSender.sentTo(style, sent), Modifier.fillMaxWidth())
            SendStatus(controller, style)
        }
    }
}

/** How many complications, which place is being changed, and what fills it, picked from drawings of each. */
@Composable
private fun LayoutPanel(design: FaceDesign, place: String?, change: (FaceDesign) -> Unit) {
    val c = HL.colors
    when (design.style) {
        FaceStyle.WEAVE -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1.03f)) {
                Label("At the sides")
                Segmented(listOf(0 to "None", 2 to "Two", 4 to "Four"), design.sides, { change(design.copy(sides = it)) })
            }
            Column(Modifier.weight(1f)) {
                Label("Pills")
                Segmented(listOf(0 to "None", 1 to "One", 2 to "Two"), design.pills, { change(design.copy(pills = it)) })
            }
        }
        FaceStyle.WEAVE_ANALOG -> Column {
            Label("Circles")
            Segmented(listOf(0 to "None", 1 to "1", 2 to "2", 3 to "3", 4 to "4"), design.sides, { change(design.copy(sides = it)) })
        }
        FaceStyle.CYBER, FaceStyle.GLASS -> Unit
    }
    if (design.spots.isEmpty()) {
        Gap(14)
        MutedText("No complications: the dashes and the time on their own.")
        return
    }
    val slot = place ?: run { Gap(14); MutedText("Tap a complication on the face to change it."); return }
    val here = design.slots[slot]
    val kind = here?.let { FaceComplications.kind(it.kind) }
    Gap(18)
    Text(FaceDesigns.placeName(slot), style = HL.type.section, color = c.ink, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().semantics { heading() })
    Gap(10)
    ComplicationPicker(design, slot, change)
}

/** What the chosen place does when touched on the watch, given which version of the face is picked ([TouchChoice]). */
@Composable
private fun OnTheWatch(design: FaceDesign, place: String?) {
    val slot = place ?: return
    val here = design.slots[slot] ?: return
    val name = FaceDesigns.placeName(slot)
    val kind = FaceComplications.kind(here.kind) ?: return
    fun small(s: String) = s.lowercase().replace("pai", "PAI").replace("uv", "UV")
    MutedText(when {
        design.touch != FaceTouch.TAP -> FaceComplications.choices(here).drop(1).mapNotNull { FaceComplications.kind(it)?.name }.let { o ->
            "On the watch, $name can become ${o.dropLast(1).joinToString(", ") { small(it) }} or ${small(o.last())}. " +
                "What you pick there stays when you send this face again, and doesn't show here or on the always-on screen." }
        slot !in design.layout.slots -> if (!FaceTaps.shows(kind)) "A tappable face can't show ${small(kind.name)}, so $name stays empty. Pick another here, or send the editable version."
            else "A tappable face shows ${small(kind.name)} once, and it is in another place already, so $name stays empty."
        else -> FaceTaps.opens(kind, design.layout)?.let { "Tapping $name opens $it on the watch." } ?: "Tapping $name opens nothing on the watch."
    })
}

/** Which version of the face goes to the watch: one with places to change there, or one with places that open apps. */
@Composable
private fun TouchChoice(design: FaceDesign, change: (FaceDesign) -> Unit) {
    val tap = design.touch == FaceTouch.TAP
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(if (tap) "Tap one to open its app" else "Hold, then tap edit", style = HL.type.small, color = HL.colors.inkSoft, modifier = Modifier.weight(1f))
        Segmented(listOf(FaceTouch.EDIT to "Editable", FaceTouch.TAP to "Tappable"), if (tap) FaceTouch.TAP else FaceTouch.EDIT, { change(design.copy(touch = it)) })
    }
    Gap(10)
}

/** The complication parts shared by the Weave faces, loaded once. */
@Composable
private fun rememberParts(style: FaceStyle): ComplicationParts? {
    val context = LocalContext.current
    val parts by produceState(style.template?.let { FaceTemplate.cached(it)?.parts }, style) {
        value = style.template?.let { withContext(Dispatchers.Default) { FaceTemplate.load(context, it)?.parts } }
    }
    return parts
}

/**
 * What a place shows, as a row of the complications themselves drawn in its colour (sample numbers), a group at a
 * time, the chosen one larger and ringed; "Nothing" first. Choosing one brings it to the middle of the row.
 */
@Composable
private fun ComplicationPicker(design: FaceDesign, slot: String, change: (FaceDesign) -> Unit) {
    val c = HL.colors
    val here = design.slots[slot]
    val pill = FaceDesigns.isPill(slot)
    val groups = FaceComplications.GROUPS.filter { g -> if (pill) g == "Pills" else g != "Pills" }
    var group by remember(slot) { mutableStateOf(here?.let { FaceComplications.kind(it.kind)?.group }?.takeIf { it in groups } ?: groups.first()) }
    val dateElsewhere = design.layout.slots.any { (k, v) -> k != slot && v.kind == "date" }
    val colour = here?.colour ?: design.slots.values.firstOrNull()?.colour ?: FaceComplications.ROSE
    // A tappable face knows fewer values, and each only once.
    val others = design.layout.slots.filterKeys { it != slot }.values
    val kinds = FaceComplications.KINDS.filter { it.group == group && !(it.date && dateElsewhere) && (design.touch != FaceTouch.TAP || FaceTaps.fits(it, others)) }
    val parts = rememberParts(design.style)
    val tiles by produceState<Map<String, ImageBitmap>>(emptyMap(), parts, group, colour, here?.style, pill, kinds) {
        val p = parts ?: return@produceState
        value = withContext(Dispatchers.Default) {
            kinds.associate { k ->
                val st = here?.style?.takeIf { it in k.styles } ?: k.styles.first()
                k.id to (if (pill) FaceComplications.tile(k.id, st, colour, p, w = 168, h = 52) else FaceComplications.tile(k.id, st, colour, p)).asImageBitmap()
            }
        }
    }
    fun set(id: String?) {
        if (id == null) { change(design.with(slot, null)); return }
        val k = FaceComplications.kind(id) ?: return
        val st = here?.style?.takeIf { it in k.styles } ?: k.styles.first()
        change(design.with(slot, Complication(id, st, colour)))
    }
    // What kind of complication, and how it is drawn, side by side above the choices.
    val styles = here?.let { FaceComplications.kind(it.kind) }?.styles.orEmpty().sortedBy { STYLE_ORDER.indexOf(it) }
    if (groups.size > 1 || styles.size > 1) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (groups.size > 1) Segmented(groups.map { it to it.substringBefore(" from") }, group, { group = it })
            if (styles.size > 1) Segmented(styles.map { it to it.short }, here!!.style, { change(design.with(slot, here.copy(style = it))) })
        }
        Gap(10)
    }
    val items = listOf<String?>(null) + kinds.map { it.id }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // the chosen one in view when the group or place changes
    LaunchedEffect(slot, group) { items.indexOf(here?.kind).takeIf { it > 0 }?.let { state.scrollToItem((it - 1).coerceAtLeast(0)) } }
    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(horizontal = 2.dp)) {
        itemsIndexed(items, key = { _, id -> id ?: "none" }) { i, id ->
            val on = if (id == null) here == null else here?.kind == id
            val k = id?.let { FaceComplications.kind(it) }
            Tile(k?.name ?: "Nothing", on, pill, colour, tiles[id]) {
                set(id)
                scope.launch {
                    val info = state.layoutInfo
                    val w = info.visibleItemsInfo.firstOrNull { it.index == i }?.size ?: 0
                    state.animateScrollToItem(i, -(info.viewportSize.width / 2 - w / 2))
                }
            }
        }
    }
    if (here == null) { Gap(4); MutedText("Empty: the dashes show through here.") }
}

/**
 * Glass's scenes, each as it looks with the time in it, and under them what can be chosen about the one that is on.
 * Going to another scene and back finds it as it was left.
 */
@Composable
private fun GlassScenes(design: FaceDesign, change: (FaceDesign) -> Unit) {
    val context = LocalContext.current
    val (scene, picks) = GlassFaces.of(design.palette)
    var left by rememberSaveable { mutableStateOf(mapOf<String, String>()) }
    fun show(view: String) { left = left + (scene.key to design.palette); change(GlassFaces.with(design, view)) }
    fun viewOf(s: GlassScene) = if (s == scene) design.palette else left[s.key] ?: s.view()
    val shown = GlassFaces.SCENES.map { viewOf(it) } + scene.views.keys
    val small by produceState<Map<String, ImageBitmap>>(emptyMap(), shown) {
        value = withContext(Dispatchers.Default) { shown.distinct().mapNotNull { v -> GlassFaces.small(context, v)?.let { v to it.asImageBitmap() } }.toMap() }
    }
    // Two rows, so nearly all of them show at once; the one that is on comes to the middle.
    val scroll = rememberScrollState()
    val column = with(LocalDensity.current) { 94.dp.roundToPx() }
    LaunchedEffect(scene) { scroll.animateScrollTo((GlassFaces.SCENES.indexOf(scene) / 2 * column + column / 2 - scroll.viewportSize / 2).coerceAtLeast(0)) }
    Label("Scene")
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        GlassFaces.SCENES.chunked(2).forEach { pair ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                pair.forEach { s -> Tile(s.name, s == scene, false, design.colours.digits, small[viewOf(s)]) { if (s != scene) show(viewOf(s)) } }
            }
        }
    }
    scene.choices.forEachIndexed { i, ch ->
        fun with(option: String) = scene.view(picks.mapIndexed { k, p -> if (k == i) option else p })
        Gap(16)
        Label(ch.label)
        if (ch.options.size <= 3) Segmented(ch.options, picks[i], { show(with(it)) })
        else GlassRow(ch, picks[i], design.colours.digits, { small[with(it)] }) { show(with(it)) }
    }
    Gap(16)
    GlassFaces.movement(scene)?.let {
        Label("Movement")
        Segmented(listOf("moving" to "Moving", "still" to "Still", "perfect" to "Perfect"), when { !design.live -> "perfect"; design.moves -> "moving"; else -> "still" },
            { m -> change(design.copy(live = m != "perfect", moves = m == "moving")) })
        Gap(8)
        MutedText(when {
            !design.live -> "The glass bends exactly what is behind each digit. Nothing moves, and it has no always-on screen of its own."
            design.moves -> "$it, a step each second."
            else -> "The scene holds still and keeps its always-on screen. It is a smaller file, so it sends faster."
        })
        Gap(10)
    }
    MutedText("Glass shares its place on the watch with Send to watch, so a picture sent from there replaces it.")
}

/** Glass's always-on screen: how bright the scene and the time are on it. The perfect version has none. */
@Composable
private fun GlassAsleep(design: FaceDesign, change: (FaceDesign) -> Unit, preview: (FaceDesign) -> Unit) {
    if (!design.live) {
        MutedText("Perfect has no always-on screen. With your wrist down the watch shows a plain time of its own. For one with this scene, choose Moving or Still under Scene.")
        return
    }
    MutedText("What the watch shows with your wrist down, when always-on is turned on in its display settings.")
    Gap(18)
    LevelSlider("Background", design.nightScene, 0f, design.colours.digits, { preview(design.copy(nightScene = it)) }) { change(design.copy(nightScene = it)) }
    Gap(10)
    LevelSlider("Digits", design.nightDigits, GlassFaces.NIGHT_DIGITS_LEAST, design.colours.digits, { preview(design.copy(nightDigits = it)) }) { change(design.copy(nightDigits = it)) }
    Gap(8)
    MutedText("With the background off, the time stands alone on black. The watch can dim this screen further by itself.")
}

/** A brightness from [least] to full, with what it is at beside its name. From a [least] of 0 the first bit of the way is off. */
@Composable
private fun LevelSlider(name: String, value: Float, least: Float, colour: Int, onDrag: (Float) -> Unit, onDone: (Float) -> Unit) {
    val c = HL.colors
    var level by remember(value) { mutableStateOf(value) }
    fun at(v: Float) = if (least == 0f && v < 0.02f) 0f else v
    val says = if (level == 0f) "Off" else "${(level * 100).roundToInt()}%"
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Label(name) }
        Text(says, style = HL.type.label, color = c.inkSoft)
    }
    Slider(value = level, onValueChange = { level = at(it); onDrag(level) }, onValueChangeFinished = { onDone(level) },
        valueRange = least..1f, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Always-on ${name.lowercase()} brightness"; stateDescription = says },
        colors = SliderDefaults.colors(thumbColor = Color(colour), activeTrackColor = c.inkSoft, inactiveTrackColor = c.line))
}

/** A choice with many options (the sea's times of day) as pictures sharing the page's width, so all of them show without swiping. */
@Composable
private fun GlassRow(choice: GlassChoice, picked: String, colour: Int, picture: (String) -> ImageBitmap?, pick: (String) -> Unit) {
    val c = HL.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        choice.options.forEach { (option, name) ->
            val on = option == picked
            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(role = Role.RadioButton) { pick(option) }.semantics { selected = on }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape).background(Color.Black)
                    .border(if (on) 3.dp else 1.dp, if (on) Color(colour) else Color.White.copy(alpha = 0.08f), CircleShape)) {
                    picture(option)?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
                }
                Gap(4)
                Text(name, style = HL.type.label.copy(fontSize = 11.sp), color = if (on) c.ink else c.inkSoft, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible)
            }
        }
    }
}

/** One choice in the picker: the complication drawn on black, as on the watch, its name under it. */
@Composable
private fun Tile(name: String, on: Boolean, pill: Boolean, colour: Int, picture: ImageBitmap?, onClick: () -> Unit) {
    val c = HL.colors
    val scale by animateFloatAsState(if (on) 1f else 0.84f, label = "tile")
    val shape = if (pill) RoundedCornerShape(50) else CircleShape
    Column(Modifier.width(if (pill) 124.dp else 88.dp).clip(RoundedCornerShape(18.dp))
        .clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = on }.padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        val box = if (pill) Modifier.width(118.dp).height(40.dp) else Modifier.size(78.dp)
        Box(box.graphicsLayer { scaleX = scale; scaleY = scale }.clip(shape).background(Color.Black)
            .border(if (on) 2.5.dp else 1.dp, if (on) Color(colour) else Color.White.copy(alpha = 0.08f), shape),
            contentAlignment = Alignment.Center) {
            if (picture != null) Image(picture, contentDescription = null, modifier = Modifier.fillMaxSize())
            else if (name == "Nothing") Canvas(Modifier.fillMaxSize().padding(if (pill) 8.dp else 14.dp)) {
                val dash = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
                if (pill) drawRoundRect(Color.White.copy(alpha = 0.45f), style = dash, cornerRadius = CornerRadius(size.height / 2))
                else drawCircle(Color.White.copy(alpha = 0.45f), style = dash)
            }
        }
        Gap(4)
        Text(name, style = HL.type.label, color = if (on) c.ink else c.inkSoft, maxLines = 2, textAlign = TextAlign.Center)
    }
}

/** The style toggle's order: ring, dot, glow. */
private val STYLE_ORDER = listOf(ComplicationStyle.FILL_RING, ComplicationStyle.DOT_RING, ComplicationStyle.GLOW, ComplicationStyle.PILL)

/** What [part] of [design] is called on the page, and its colour now. */
private fun partOf(design: FaceDesign, part: String): Pair<String, Int>? = when (part) {
    FacePart.TOP -> "Dashes at the top" to design.colours.top
    FacePart.BOTTOM -> "Dashes at the bottom" to design.colours.bottom
    FacePart.DIGITS -> (if (design.style == FaceStyle.WEAVE_ANALOG) "Second hand" else "Digits") to design.colours.digits
    else -> design.slots[part]?.let { cpl -> "${FaceDesigns.placeName(part)}: ${FaceComplications.kind(cpl.kind)?.name ?: ""}" to cpl.colour }
}

private fun withColour(design: FaceDesign, part: String, colour: Int): FaceDesign = when (part) {
    FacePart.TOP -> design.copy(colours = design.colours.copy(top = colour))
    FacePart.BOTTOM -> design.copy(colours = design.colours.copy(bottom = colour))
    FacePart.DIGITS -> design.copy(colours = design.colours.copy(digits = colour))
    else -> design.slots[part]?.let { design.with(part, it.copy(colour = colour)) } ?: design
}

/**
 * The colour sets: the wearer's own, then the ones the app comes with. Colours that are in no set yet can be saved from
 * the tile at the start; a saved set that is on can be renamed or deleted (its colours stay on the face, so a delete
 * can be undone by saving them again).
 */
@Composable
private fun ColourSets(controller: HeartlineController, design: FaceDesign, change: (FaceDesign) -> Unit) {
    val c = HL.colors
    val own by controller.faceThemes.collectAsStateWithLifecycle()
    val mine = own.firstOrNull { it.isOn(design) }
    val on = mine ?: FaceDesigns.THEMES.firstOrNull { it.isOn(design) }
    // The saved set these colours started from: offered as the name, so changing a set and saving it again is one tap.
    var from by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(on) { if (on != null) from = mine?.name }
    var naming by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    // Two rows, so the sets take half the swiping; the page opens with the one on in view.
    val all = own + FaceDesigns.THEMES
    val scroll = rememberScrollState()
    val column = with(LocalDensity.current) { (SET_WIDTH + SET_GAP).roundToPx() }
    LaunchedEffect(Unit) { scroll.scrollTo(((all.indexOf(on) / 2 - 1) * column).coerceAtLeast(0)) }
    Label("Colour sets")
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(SET_GAP)) {
        if (on == null) Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { naming = true }.padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(50.dp)) {
                val line = 1.5.dp.toPx()
                drawCircle(c.inkSoft, size.minDimension / 2 - line, style = Stroke(line, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
                val arm = 7.dp.toPx()
                drawLine(c.ink, center - Offset(arm, 0f), center + Offset(arm, 0f), 2.dp.toPx())
                drawLine(c.ink, center - Offset(0f, arm), center + Offset(0f, arm), 2.dp.toPx())
            }
            Gap(5)
            Text("Save these", style = HL.type.label, color = c.ink)
        }
        all.chunked(2).forEach { pair ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { t -> ColourSet(t, t == on) { change(FaceDesigns.themed(design, t)) } }
            }
        }
    }
    if (mine != null) {
        Gap(8)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Rename", { renaming = mine.name }, style = ButtonStyle.QUIET)
            PillButton("Delete ${mine.name}", { controller.deleteFaceTheme(mine.name) }, style = ButtonStyle.QUIET)
        }
    }
    if (naming) NameDialog("Save these colours", from.orEmpty(), own, null, { naming = false }) { controller.saveFaceTheme(FaceTheme.of(it, design)); naming = false }
    renaming?.let { was ->
        NameDialog("Rename $was", was, own, was, { renaming = null }) { name ->
            own.firstOrNull { it.name == was }?.let { controller.saveFaceTheme(it.copy(name = name), was) }
            renaming = null
        }
    }
}

private val SET_WIDTH = 78.dp
private val SET_GAP = 4.dp

/** One set: the dashes' two colours, the digits' in the middle, its name under it. */
@Composable
private fun ColourSet(t: FaceTheme, on: Boolean, onClick: () -> Unit) {
    val c = HL.colors
    Column(Modifier.width(SET_WIDTH).clip(RoundedCornerShape(14.dp)).clickable(role = Role.RadioButton, onClick = onClick)
        .semantics { selected = on }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(50.dp).clip(CircleShape).background(Brush.verticalGradient(listOf(Color(t.top), Color(t.bottom))))
            .border(if (on) 3.dp else 0.dp, if (on) c.ink else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
            Box(Modifier.size(20.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(Color(t.digits)))
            }
        }
        Gap(5)
        Text(t.name, style = HL.type.label, color = if (on) c.ink else c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Asks for a colour set's name. A saved set's name replaces that set, and says so; the app's own names are taken. */
@Composable
private fun NameDialog(title: String, start: String, own: List<FaceTheme>, renaming: String?, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val c = HL.colors
    var name by rememberSaveable { mutableStateOf(start) }
    val typed = name.trim()
    val taken = FaceDesigns.THEMES.any { it.name.equals(typed, ignoreCase = true) }
    val replaces = own.firstOrNull { it.name.equals(typed, ignoreCase = true) && it.name != renaming }
    val ok = typed.isNotEmpty() && !taken
    AlertDialog(onDismissRequest = onDismiss, containerColor = c.surface,
        title = { Text(title, style = HL.type.section, color = c.ink) },
        text = {
            Column {
                OutlinedTextField(name, { name = it.take(FaceTheme.NAME_LENGTH) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Gap(8)
                MutedText(when {
                    taken -> "$typed is one of the sets the app comes with. Pick another name."
                    replaces != null -> "This replaces your saved ${replaces.name}."
                    else -> "Works on both Weave faces."
                })
            }
        },
        confirmButton = { TextButton(onClick = { if (ok) onSave(typed) }, enabled = ok) { Text(if (replaces != null) "Replace" else "Save", color = if (ok) c.ink else c.inkSoft) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = c.inkSoft) } })
}

/** Colour sets in one tap, the wearer's own first; then whichever part of the face was tapped, on one spectrum. */
@Composable
private fun ColourPanel(controller: HeartlineController, design: FaceDesign, part: String, change: (FaceDesign) -> Unit, preview: (FaceDesign) -> Unit) {
    val c = HL.colors
    ColourSets(controller, design, change)
    Gap(12)
    val (name, colour) = partOf(design, part) ?: return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(16.dp).clip(CircleShape).background(Color(colour)))
        Text("  $name", style = HL.type.bodyStrong, color = c.ink)
    }
    Gap(10)
    SpectrumPicker(colour) { col, done -> withColour(design, part, col).let { if (done) change(it) else preview(it) } }
    Gap(10)
    MutedText("Tap any part of the face to colour it: the dashes above or below the middle, the ${if (design.style == FaceStyle.WEAVE_ANALOG) "second hand" else "digits"}, or a complication.")
    Gap(14)
    when {
        FacePart.isDashes(part) -> {
            Label("Dash brightness")
            var glow by remember(design.glow) { mutableStateOf(design.glow) }
            Slider(value = glow, onValueChange = { glow = it; preview(design.copy(glow = it)) }, onValueChangeFinished = { change(design.copy(glow = glow)) },
                valueRange = 0.6f..2.2f, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Dash brightness" },
                colors = SliderDefaults.colors(thumbColor = Color(design.colours.top), activeTrackColor = Color(design.colours.bottom), inactiveTrackColor = c.line))
        }
        part in design.slots && design.layout.slots.size > 1 ->
            PillButton("Use on every complication", { change(design.copy(slots = design.slots.mapValues { (_, v) -> v.copy(colour = colour) })) }, style = ButtonStyle.QUIET)
    }
}

/** The always-on screen: the time's look, its colour and brightness, and the dashes faintly behind it. */
@Composable
private fun AodPanel(design: FaceDesign, place: String?, change: (FaceDesign) -> Unit, preview: (FaceDesign) -> Unit) {
    val c = HL.colors
    val aod = design.aod
    val analog = design.style == FaceStyle.WEAVE_ANALOG
    fun set(a: AodDesign) = change(design.copy(aod = a))
    if (design.touch == FaceTouch.TAP) { MutedText("With a tappable face the watch shows a plain always-on screen of its own: the time, date and steps. These settings go with the editable version."); Gap(10) }
    MutedText("What the watch shows with your wrist down, when always-on is turned on in its display settings.")
    Gap(14)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (!analog) Column(Modifier.weight(1f)) {
            Label("Time")
            Segmented(listOf(false to "Outline", true to "Solid"), aod.solid, { set(aod.copy(solid = it)) })
        }
        Column(Modifier.weight(1f)) {
            Label("Dashes behind")
            Segmented(listOf(false to "Off", true to "Faint"), aod.dashes, { set(aod.copy(dashes = it)) })
        }
    }
    Gap(14)
    Label("Brightness")
    var level by remember(aod.level) { mutableStateOf(aod.level) }
    Slider(value = level, onValueChange = { level = it; preview(design.copy(aod = aod.copy(level = it))) }, onValueChangeFinished = { set(aod.copy(level = level)) },
        valueRange = 0.2f..1f, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Always-on brightness" },
        colors = SliderDefaults.colors(thumbColor = Color(aod.colour ?: design.colours.digits), activeTrackColor = c.inkSoft, inactiveTrackColor = c.line))
    Gap(8)
    Label("Colour")
    Segmented(listOf(false to (if (analog) "Grey" else "As the digits"), true to "Its own"), aod.colour != null,
        { own -> set(aod.copy(colour = if (own) (aod.colour ?: design.colours.digits) else null)) })
    aod.colour?.let { col ->
        Gap(12)
        SpectrumPicker(col) { picked, done -> design.copy(aod = aod.copy(colour = picked)).let { if (done) change(it) else preview(it) } }
    }
    Gap(14)
    Label("Complications")
    val mode = when { !aod.complications -> 0; aod.own -> 2; else -> 1 }
    Segmented(listOf(0 to "None", 1 to "As the face", 2 to "Their own"), mode, { m ->
        set(when (m) {
            0 -> aod.copy(complications = false)
            1 -> aod.copy(complications = true, own = false)
            // the first time, start from the face's own
            else -> if (aod.slots.isEmpty()) aod.copy(complications = true, own = true, sides = design.sides, pills = design.pills, slots = design.slots)
                    else aod.copy(complications = true, own = true)
        })
    })
    Gap(4)
    MutedText(when (mode) {
        0 -> "Just the time" + (if (aod.dashes) " and the dashes." else ".")
        1 -> "The face's complications, a little dimmer than the time. Their numbers keep updating."
        else -> "Chosen for this screen alone, a little dimmer than the time. Tap one on the face to change it or its colour."
    })
    if (mode != 0) {
        Gap(14)
        AodComplicationColour(design, place, change, preview)
    }
    if (mode == 2) {
        Gap(14)
        LayoutPanel(design.aodPlaces(), place) { v -> change(design.withAod(v)) }
    }
    Gap(14)
    MutedText("A solid time, the dashes and complications light more of the screen, which uses more battery while your wrist is down.")
}

/**
 * The always-on complications' colour: each its own, picked one at a time (tap it on the face),
 * or one colour for all of them on one spectrum, with a shortcut to the time's colour. Shown dimmed on the face, as on
 * the watch. Colouring one by itself gives the always-on screen its own complications, so the face keeps its colours.
 */
@Composable
private fun AodComplicationColour(design: FaceDesign, place: String?, change: (FaceDesign) -> Unit, preview: (FaceDesign) -> Unit) {
    val c = HL.colors
    val aod = design.aod
    // The always-on time's colour: its own, else the digits' (the analogue hands' grey has no colour to match).
    val timeColour = aod.colour ?: design.colours.digits
    Label("Complication colour")
    Segmented(listOf(false to "Each its own", true to "One colour"), aod.complicationColour != null, { one ->
        change(design.copy(aod = aod.copy(complicationColour = if (one) (aod.complicationColour ?: timeColour) else null)))
    })
    val tint = aod.complicationColour
    if (tint == null) {
        EachComplicationColour(design, place, timeColour, change, preview)
        return
    }
    Gap(12)
    SpectrumPicker(tint) { picked, done -> design.copy(aod = aod.copy(complicationColour = picked)).let { if (done) change(it) else preview(it) } }
    Gap(8)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(16.dp).clip(CircleShape).background(Color(tint)))
        Text("  " + upperHex(tint), style = HL.type.label, color = c.inkSoft, modifier = Modifier.weight(1f))
        if (tint != timeColour) PillButton("Match the time", { change(design.copy(aod = aod.copy(complicationColour = timeColour))) }, style = ButtonStyle.QUIET)
    }
}

/** Each always-on complication's own colour: the one highlighted on the face takes the spectrum's colour. */
@Composable
private fun EachComplicationColour(design: FaceDesign, place: String?, timeColour: Int,
                                   change: (FaceDesign) -> Unit, preview: (FaceDesign) -> Unit) {
    val c = HL.colors
    val view = design.aodPlaces()
    val slots = view.layout.slots
    if (slots.isEmpty()) {
        Gap(4)
        MutedText("No complications in use on this screen.")
        return
    }
    val slot = place?.takeIf { it in slots } ?: slots.keys.first()
    val here = slots.getValue(slot)
    fun recolour(col: Int) = design.withAod(view.with(slot, here.copy(colour = col)))
    Gap(4)
    MutedText(if (design.aod.own) "Tap a complication on the face to colour it."
        else "Tap a complication on the face to colour it. Colouring one keeps the face's colours as they are.")
    Gap(14)
    Text(FaceDesigns.placeName(slot) + (FaceComplications.kind(here.kind)?.name?.let { ": $it" } ?: ""), style = HL.type.bodyStrong, color = c.ink)
    Gap(8)
    SpectrumPicker(here.colour) { picked, done -> recolour(picked).let { if (done) change(it) else preview(it) } }
    Gap(8)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(16.dp).clip(CircleShape).background(Color(here.colour)))
        Text("  " + upperHex(here.colour), style = HL.type.label, color = c.inkSoft, modifier = Modifier.weight(1f))
        if (here.colour != timeColour) PillButton("Match the time", { change(recolour(timeColour)) }, style = ButtonStyle.QUIET)
    }
}

/** [colour] as hue (0 to 360), saturation and brightness (0 to 1). A grey has no hue and black no saturation: those stay as in [last]. */
internal fun hsvOf(colour: Int, last: FloatArray? = null): FloatArray = FloatArray(3).also {
    android.graphics.Color.colorToHSV(colour, it)
    if (last != null && it[2] == 0f) it[1] = last[1]
    if (last != null && (it[1] == 0f || it[2] == 0f)) it[0] = last[0]
}

/**
 * One colour picker for everything: the hue on a bar, and under it a square of every shade of that hue, more vivid
 * to the right and brighter upwards, each apart from the other. Between them they hold every colour the screen can show.
 * Dragging shows the change on the face at once ([onChange] with done false) and keeps it on release (done true).
 */
@Composable
internal fun SpectrumPicker(colour: Int, onChange: (Int, Boolean) -> Unit) {
    val report by rememberUpdatedState(onChange)
    // Where the thumbs were put. A colour can't say it all (black has no hue), so this is kept while it still gives [colour].
    var put by remember { mutableStateOf(hsvOf(colour)) }
    val hsv = if (android.graphics.Color.HSVToColor(put) == (colour or (0xFF shl 24))) put else hsvOf(colour, put)
    val now by rememberUpdatedState(hsv)
    fun set(to: FloatArray, done: Boolean) { put = to; report(android.graphics.Color.HSVToColor(to), done) }
    val hue = Color.hsv(hsv[0].coerceIn(0f, 360f), 1f, 1f)
    val hex = upperHex(colour)
    Column(Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(32.dp).testTag("colour-hue").systemGestureExclusion().clip(RoundedCornerShape(50))
            .picks { p, size, done -> set(floatArrayOf(p.x / size.width * 359.9f, now[1], now[2]), done) }
            .semantics {
                contentDescription = "Hue"
                progressBarRangeInfo = ProgressBarRangeInfo(hsv[0], 0f..360f)
                setProgress { set(floatArrayOf(it.coerceIn(0f, 359.9f), now[1], now[2]), true); true }
            }) {
            drawRect(Brush.horizontalGradient(HUES))
            thumb(Offset(hsv[0] / 360f * size.width, size.height / 2), hue)
        }
        Gap(10)
        Canvas(Modifier.fillMaxWidth().height(150.dp).testTag("colour-shade").systemGestureExclusion().clip(RoundedCornerShape(20.dp))
            .picks { p, size, done -> set(floatArrayOf(now[0], p.x / size.width, 1f - p.y / size.height), done) }
            .semantics {
                contentDescription = "Shade: more vivid to the right, brighter up"
                stateDescription = "Saturation ${(hsv[1] * 100).roundToInt()}%, brightness ${(hsv[2] * 100).roundToInt()}%, $hex"
                fun step(name: String, s: Float, v: Float) = CustomAccessibilityAction(name) {
                    set(floatArrayOf(now[0], (now[1] + s).coerceIn(0f, 1f), (now[2] + v).coerceIn(0f, 1f)), true); true
                }
                customActions = listOf(step("More vivid", 0.1f, 0f), step("Less vivid", -0.1f, 0f), step("Brighter", 0f, 0.1f), step("Darker", 0f, -0.1f))
            }) {
            drawRect(Brush.horizontalGradient(listOf(Color.White, hue)))
            drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0f), Color.Black)))
            thumb(Offset(hsv[1] * size.width, (1f - hsv[2]) * size.height), Color(colour or (0xFF shl 24)))
        }
    }
}

private val HUES = (0..12).map { Color.hsv((it * 30f) % 360f, 1f, 1f) }

/** Where the finger is, held inside the element, from the moment it lands; done once it lifts. The page doesn't scroll meanwhile. */
private fun Modifier.picks(onPick: (Offset, IntSize, Boolean) -> Unit): Modifier = composed {
    val pick by rememberUpdatedState(onPick)
    pointerInput(Unit) {
        awaitEachGesture {
            fun inside(p: Offset) = Offset(p.x.coerceIn(0f, size.width.toFloat()), p.y.coerceIn(0f, size.height.toFloat()))
            val down = awaitFirstDown()
            down.consume()
            var at = inside(down.position)
            pick(at, size, false)
            drag(down.id) { it.consume(); at = inside(it.position); pick(at, size, false) }
            pick(at, size, true)
        }
    }
}

/** The ring that marks the picked colour, kept whole at the edges. */
private fun DrawScope.thumb(at: Offset, colour: Color) {
    val r = 13.dp.toPx()
    val p = Offset(at.x.coerceIn(r, size.width - r), at.y.coerceIn(r, size.height - r))
    drawCircle(Color.Black.copy(alpha = 0.35f), r + 1.5.dp.toPx(), p)
    drawCircle(Color.White, r, p)
    drawCircle(colour, r - 3.dp.toPx(), p)
}
