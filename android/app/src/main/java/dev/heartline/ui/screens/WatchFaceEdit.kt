package dev.heartline.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.service.Complication
import dev.heartline.service.ComplicationParts
import dev.heartline.service.ComplicationStyle
import dev.heartline.service.FaceColours
import dev.heartline.service.FaceComplications
import dev.heartline.service.FaceDesign
import dev.heartline.service.FaceDesigns
import dev.heartline.service.FaceStyle
import dev.heartline.service.FaceTemplate
import dev.heartline.ui.Navigator
import dev.heartline.ui.components.ButtonStyle
import dev.heartline.ui.components.FacePart
import dev.heartline.ui.components.FacePreview
import dev.heartline.ui.components.MutedText
import dev.heartline.ui.components.PillButton
import dev.heartline.ui.components.SectionTitle
import dev.heartline.ui.components.Segmented
import dev.heartline.ui.components.facePartAt
import dev.heartline.ui.components.rememberFaceValues
import dev.heartline.ui.components.rememberPhoneFace
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.raised
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot

/**
 * One face, edited with the watch pinned at the top. Three tabs: what the complications are (tap one on the face, then
 * pick from drawings of each), the colours (tap any part of the face, then one spectrum), and the always-on screen.
 * Everything is kept on the phone and goes to the watch when sent.
 */
@Composable
fun WatchFaceEditScreen(controller: HeartlineController, nav: Navigator, key: String) {
    val c = HL.colors
    val style = FaceStyle.of(key) ?: FaceStyle.WEAVE
    val cyber = style == FaceStyle.CYBER
    val designs by controller.faceDesigns.collectAsStateWithLifecycle()
    val sent by controller.sentFaceDesigns.collectAsStateWithLifecycle()
    val saved = designs.getValue(style)
    // What is shown while a colour or slider is being dragged, and until the saved design catches up with a change
    var draft by remember(style) { mutableStateOf<FaceDesign?>(null) }
    LaunchedEffect(saved, draft) { if (draft == saved) draft = null }
    val design = draft ?: saved
    val values = rememberFaceValues(controller)
    var tab by rememberSaveable { mutableStateOf(if (cyber) "colours" else "layout") }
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
                    selected = when (tab) { "layout" -> place; "colours" -> part.takeIf { !cyber }; else -> aodPlace.takeIf { design.aod.complications } },
                    onTap = if (cyber) null else { x, y ->
                        when (tab) {
                            "layout" -> design.spots.minByOrNull { (_, s) -> hypot(s.x - x, s.y - y) }
                                ?.takeIf { (_, s) -> hypot(s.x - x, s.y - y) < 80f * s.z }?.let { place = it.key }
                            "colours" -> part = facePartAt(design, template, x, y)
                            "aod" -> if (design.aod.complications) aodSpots.minByOrNull { (_, s) -> hypot(s.x - x, s.y - y) }
                                ?.takeIf { (_, s) -> hypot(s.x - x, s.y - y) < 80f * s.z }?.let { aodPlace = it.key }
                        }
                    },
                    aod = tab == "aod",
                    description = if (tab == "aod") "${style.title}'s always-on screen" else "${style.title} as it will look on the watch")
            }
        }
        if (!cyber) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp), horizontalArrangement = Arrangement.Center) {
                Segmented(listOf("layout" to "Complications", "colours" to "Colours", "aod" to "Always-on"), tab, { tab = it })
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Gutter)) {
            Gap(10)
            when {
                cyber -> CyberColours(design, ::change)
                tab == "layout" -> LayoutPanel(design, place, ::change)
                tab == "colours" -> ColourPanel(design, part, ::change, ::preview)
                else -> AodPanel(design, aodPlace, { aodPlace = it }, ::change, ::preview)
            }
            Gap(16)
        }
        Column(Modifier.fillMaxWidth().background(c.paper).padding(horizontal = Gutter, vertical = 10.dp).navigationBarsPadding()) {
            SendButton(controller, style, saved, sent[style], Modifier.fillMaxWidth())
            SendStatus(controller, style)
        }
    }
}

/** How many complications, which place is being changed, and what fills it, picked from drawings of each. */
@Composable
private fun LayoutPanel(design: FaceDesign, place: String?, change: (FaceDesign) -> Unit) {
    val c = HL.colors
    when (design.style) {
        FaceStyle.WEAVE -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f)) {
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
        FaceStyle.CYBER -> Unit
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
    Text(FaceDesigns.placeName(slot), style = HL.type.section, color = c.ink, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.fillMaxWidth().semantics { heading() })
    Gap(10)
    ComplicationPicker(design, slot, change)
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
    val kinds = FaceComplications.KINDS.filter { it.group == group && !(it.date && dateElsewhere) }
    val parts = rememberParts(design.style)
    val tiles by produceState<Map<String, ImageBitmap>>(emptyMap(), parts, group, colour, here?.style, pill) {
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
                if (pill) drawRoundRect(Color.White.copy(alpha = 0.45f), style = dash, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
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

/** Colour sets in one tap; then whichever part of the face was tapped, on one spectrum. */
@Composable
private fun ColourPanel(design: FaceDesign, part: String, change: (FaceDesign) -> Unit, preview: (FaceDesign) -> Unit) {
    val c = HL.colors
    Label("Colour sets")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        FaceDesigns.THEMES.forEach { t ->
            val on = design.colours == FaceColours(t.top, t.bottom, t.digits)
            Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.RadioButton) { change(FaceDesigns.themed(design, t)) }
                .semantics { selected = on }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(50.dp).clip(CircleShape).background(Brush.verticalGradient(listOf(Color(t.top), Color(t.bottom))))
                    .border(if (on) 3.dp else 0.dp, if (on) c.ink else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(20.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(Color(t.digits)))
                    }
                }
                Gap(5)
                Text(t.name, style = HL.type.label, color = if (on) c.ink else c.inkSoft)
            }
        }
    }
    Gap(18)
    val (name, colour) = partOf(design, part) ?: return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(16.dp).clip(CircleShape).background(Color(colour)))
        Text("  $name", style = HL.type.bodyStrong, color = c.ink)
    }
    Gap(2)
    MutedText("Tap any part of the face to colour it: the dashes above or below the middle, the ${if (design.style == FaceStyle.WEAVE_ANALOG) "second hand" else "digits"}, or a complication.")
    Gap(12)
    SpectrumPicker(colour) { col, done -> withColour(design, part, col).let { if (done) change(it) else preview(it) } }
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
private fun AodPanel(design: FaceDesign, place: String?, select: (String) -> Unit, change: (FaceDesign) -> Unit, preview: (FaceDesign) -> Unit) {
    val c = HL.colors
    val aod = design.aod
    val analog = design.style == FaceStyle.WEAVE_ANALOG
    fun set(a: dev.heartline.service.AodDesign) = change(design.copy(aod = a))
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
        AodComplicationColour(design, place, select, change, preview)
    }
    if (mode == 2) {
        Gap(14)
        LayoutPanel(design.aodPlaces(), place) { v -> change(design.withAod(v)) }
    }
    Gap(14)
    MutedText("A solid time, the dashes and complications light more of the screen, which uses more battery while your wrist is down.")
}

/**
 * The always-on complications' colour: each its own, picked one at a time (tap it on the face or in the row of names),
 * or one colour for all of them on one spectrum, with a shortcut to the time's colour. Shown dimmed on the face, as on
 * the watch. Colouring one by itself gives the always-on screen its own complications, so the face keeps its colours.
 */
@Composable
private fun AodComplicationColour(design: FaceDesign, place: String?, select: (String) -> Unit, change: (FaceDesign) -> Unit, preview: (FaceDesign) -> Unit) {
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
        EachComplicationColour(design, place, select, timeColour, change, preview)
        return
    }
    Gap(12)
    SpectrumPicker(tint) { picked, done -> design.copy(aod = aod.copy(complicationColour = picked)).let { if (done) change(it) else preview(it) } }
    Gap(8)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(16.dp).clip(CircleShape).background(Color(tint)))
        Text("  #%06X".format(tint and 0xFFFFFF), style = HL.type.label, color = c.inkSoft, modifier = Modifier.weight(1f))
        if (tint != timeColour) PillButton("Match the time", { change(design.copy(aod = aod.copy(complicationColour = timeColour))) }, style = ButtonStyle.QUIET)
    }
}

/** Each always-on complication's own colour: pick one by name (or on the face), then its colour on the spectrum. */
@Composable
private fun EachComplicationColour(design: FaceDesign, place: String?, select: (String) -> Unit, timeColour: Int,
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
    MutedText(if (design.aod.own) "Tap a complication, here or on the face, to give it its own colour."
        else "Tap a complication, here or on the face, to give it its own colour. Colouring one keeps the face's colours as they are.")
    Gap(10)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        slots.forEach { (k, cpl) ->
            val on = k == slot
            Row(Modifier.clip(RoundedCornerShape(50)).background(if (on) c.ink.copy(alpha = 0.10f) else Color.Transparent)
                .border(1.dp, if (on) Color(cpl.colour) else c.line, RoundedCornerShape(50))
                .selectable(selected = on, role = Role.Tab) { select(k) }
                .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(Color(cpl.colour)))
                Text("  " + FaceDesigns.placeName(k), style = HL.type.label, color = if (on) c.ink else c.inkSoft)
            }
        }
    }
    Gap(14)
    Text(FaceDesigns.placeName(slot) + (FaceComplications.kind(here.kind)?.name?.let { ": $it" } ?: ""), style = HL.type.bodyStrong, color = c.ink)
    Gap(8)
    SpectrumPicker(here.colour) { picked, done -> recolour(picked).let { if (done) change(it) else preview(it) } }
    Gap(8)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(16.dp).clip(CircleShape).background(Color(here.colour)))
        Text("  #%06X".format(here.colour and 0xFFFFFF), style = HL.type.label, color = c.inkSoft, modifier = Modifier.weight(1f))
        if (here.colour != timeColour) PillButton("Match the time", { change(recolour(timeColour)) }, style = ButtonStyle.QUIET)
    }
}

/**
 * One colour picker for everything: hue across, lighter toward the top (white at the edge), darker toward the bottom.
 * Dragging shows the change on the face at once ([onChange] with done false) and keeps it on release (done true).
 */
@Composable
internal fun SpectrumPicker(colour: Int, onChange: (Int, Boolean) -> Unit) {
    val report by rememberUpdatedState(onChange)
    val hues = remember { (0..12).map { Color.hsv((it * 30f) % 360f, 1f, 1f) } }
    fun pick(p: Offset, size: IntSize): Int {
        val h = (p.x / size.width).coerceIn(0f, 1f) * 359.9f
        val y = (p.y / size.height).coerceIn(0f, 1f)
        val s = if (y < 0.5f) y / 0.5f else 1f
        val v = if (y < 0.5f) 1f else 1f - (y - 0.5f) / 0.5f * DARKEST
        return android.graphics.Color.HSVToColor(floatArrayOf(h, s, v))
    }
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(colour, it) }
    val tx = hsv[0] / 360f
    val ty = if (hsv[2] >= 0.99f) hsv[1] * 0.5f else (0.5f + (1 - hsv[2]) / DARKEST * 0.5f).coerceAtMost(1f)
    Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(20.dp))
        .pointerInput(Unit) { detectTapGestures { report(pick(it, size), true) } }
        .pointerInput(Unit) {
            var last = 0
            detectDragGestures(onDragStart = { last = pick(it, size); report(last, false) }, onDragEnd = { report(last, true) },
                onDragCancel = { report(last, true) }) { ch, _ -> ch.consume(); last = pick(ch.position, size); report(last, false) }
        }
        .semantics { contentDescription = "Colour picker: colour across, lighter up, darker down. Now #%06X".format(colour and 0xFFFFFF) }) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.horizontalGradient(hues))
            drawRect(Brush.verticalGradient(0f to Color.White, 0.5f to Color.White.copy(alpha = 0f), 0.5f to Color.Black.copy(alpha = 0f), 1f to Color.Black.copy(alpha = DARKEST)))
            val p = Offset(tx * size.width, ty * size.height)
            drawCircle(Color.Black.copy(alpha = 0.35f), 15.dp.toPx(), p)
            drawCircle(Color.White, 13.dp.toPx(), p)
            drawCircle(Color(colour), 10.dp.toPx(), p)
        }
    }
}

/** How dark the bottom of the spectrum goes: 15% brightness, so every colour stays visible on the watch. */
private const val DARKEST = 0.85f
