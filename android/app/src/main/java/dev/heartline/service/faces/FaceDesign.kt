package dev.heartline.service.faces

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * The faces the Watch faces page offers. Each keeps one place on the watch (its face [id]): sending it again
 * replaces that copy. Weave has two looks, digits and hands, each with a design of its own, in one place on the watch.
 * Glass shares its place with pictures ([PictureFaces]).
 */
enum class FaceStyle(val key: String, val id: Long, val title: String, val about: String) {
    WEAVE("weave", 61013, "Weave", "Tall digits on rippled dashes, with two or four side complications and one or two pills"),
    WEAVE_ANALOG("weave-analog", 61013, "Weave", "Hollow hands over rippled dashes, with one to four complications"),
    GLASS("glass", PictureFaces.ID, "Glass", "A tall time of clear glass standing in ten landscapes"),
    CYBER("cyber", 61021, "Cyber", "Telemetry digits and rings, ticks round the edge");

    /** The face template in `assets/faces/custom/` the phone builds this face from; null for Cyber (fixed files) and Glass ([GlassFaces]). */
    val template: String? get() = if (this == CYBER || this == GLASS) null else key

    /** Whether the face is made of complications and colours to choose, as the Weave faces are. */
    val weave: Boolean get() = this == WEAVE || this == WEAVE_ANALOG

    companion object {
        fun of(key: String?): FaceStyle? = entries.firstOrNull { it.key == key }
        /** The faces to show, Weave once with the [look] it has. */
        fun offered(look: FaceStyle): List<FaceStyle> = entries.filter { !it.weave || it == look }
        fun byId(id: Long?): FaceStyle? = entries.firstOrNull { it.id == id }
    }
}

/** What the wearer can do by touching a Weave face's places on the watch. A face file can only do one of them. */
enum class FaceTouch {
    /** Nothing: faces sent before 2026-12-24. */
    NONE,
    /** Hold the face and tap edit to change a place, among [FaceComplications.choices]. */
    EDIT,
    /** Tap a place to open its app ([FaceTaps]). */
    TAP,
}

/**
 * A colour set for the Weave faces: the dashes at the top and bottom, the digits (or second hand), the complications.
 * One the wearer saved also has each place's own colour in [places]; a place it doesn't know (the two faces have
 * different ones) takes [complications].
 */
data class FaceTheme(val name: String, val top: Int, val bottom: Int, val digits: Int, val glow: Float, val complications: Int,
                     val places: Map<String, Int> = emptyMap()) {
    fun colourAt(place: String): Int = places[place] ?: complications

    /** Whether [d] shows exactly this set, going by the complications in use. */
    fun isOn(d: FaceDesign): Boolean = d.colours == FaceColours(top, bottom, digits) && abs(d.glow - glow) < 0.005f &&
        d.layout.slots.all { (k, v) -> v.colour == colourAt(k) }

    companion object {
        const val NAME_LENGTH = 20

        /** The colours [d] has now, as a set called [name]. */
        fun of(name: String, d: FaceDesign): FaceTheme {
            val used = d.layout.slots.values.map { it.colour }.ifEmpty { d.slots.values.map { it.colour } }
            val most = used.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: d.colours.digits
            return FaceTheme(name, d.colours.top, d.colours.bottom, d.colours.digits, d.glow, most, d.slots.mapValues { it.value.colour })
        }

        fun encodeAll(all: List<FaceTheme>): String = JSONArray().apply {
            all.forEach { t ->
                put(JSONObject().put("name", t.name).put("top", hex(t.top)).put("bottom", hex(t.bottom)).put("digits", hex(t.digits))
                    .put("dashLight", t.glow.toDouble()).put("complications", hex(t.complications))
                    .put("places", JSONObject().apply { t.places.forEach { (k, v) -> put(k, hex(v)) } }))
            }
        }.toString()

        /** The sets in [s]; one that can't be read is left out rather than losing the others. */
        fun decodeAll(s: String?): List<FaceTheme> {
            val a = s?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                runCatching {
                    val o = a.getJSONObject(i)
                    fun colour(k: String) = FaceColours.parse(o.getString(k))
                    val places = o.optJSONObject("places")?.let { p -> p.keys().asSequence().associateWith { FaceColours.parse(p.getString(it)) } }.orEmpty()
                    FaceTheme(o.getString("name"), colour("top"), colour("bottom"), colour("digits"), o.getDouble("dashLight").toFloat(), colour("complications"), places)
                }.getOrNull()
            }
        }

    }
}

/** These sets with [t] in them: in the place of the one called [was] or already called the same, else first. */
fun List<FaceTheme>.saving(t: FaceTheme, was: String? = null): List<FaceTheme> {
    fun same(a: String, b: String?) = a.equals(b, ignoreCase = true)
    val at = indexOfFirst { same(it.name, was ?: t.name) }
    if (at < 0) return listOf(t) + this
    return mapIndexedNotNull { i, x -> if (i == at) t else x.takeUnless { same(x.name, t.name) } }
}

/** One of Cyber's palettes: the Telemetry face built in that colour (`assets/faces/telemetry-<key>.bin`). */
data class CyberPalette(val key: String, val name: String, val accent: Int)

/**
 * Everything the wearer chose for one face: colours, how many complications and where, and what each shows.
 * [slots] keeps every place's complication, also of places not in use now, so going from four side complications to
 * two and back gives the same four again. [glow] scales the dashes' light (a cyan looks dim at the pink's level).
 */
data class FaceDesign(
    val style: FaceStyle,
    val colours: FaceColours,
    val glow: Float = 1f,
    /** Weave: 0, 2 or 4 side complications. Weave analogue: 0 to 4 circles. */
    val sides: Int = 2,
    /** Weave: no pill, 1 (below) or 2 (below and above). */
    val pills: Int = 1,
    val slots: Map<String, Complication> = emptyMap(),
    /** Cyber's palette, a [CyberPalette.key]; Glass's view, one of [GlassFaces.views]. */
    val palette: String = "cyborg",
    /** The always-on screen: how it looks. */
    val aod: AodDesign = AodDesign(),
    /** What touching the places on the watch does. */
    val touch: FaceTouch = FaceTouch.EDIT,
    /** Glass: the version with an always-on screen of its own, and movement where the scene has some ([GlassFaces]). */
    val live: Boolean = true,
    /** Glass: how bright the scene is on the always-on screen, against the brightest painted; 0 leaves the time on black. */
    val nightScene: Float = GlassFaces.NIGHT_SCENE,
    /** Glass: how bright the time is there. */
    val nightDigits: Float = 1f,
    /** Glass, when [live]: whether the scene moves. A still one keeps its always-on screen. */
    val moves: Boolean = true,
) {
    /** The places in use, and where they are on the face. */
    val spots: Map<String, Spot> get() = FaceDesigns.spots(style, sides, pills)

    /** The complications in the places in use. */
    val layout: FaceLayout get() = spots.keys.mapNotNull { k -> slots[k]?.let { k to it } }.toMap().let { if (touch == FaceTouch.TAP) FaceTaps.layout(it) else FaceLayout(it) }

    /**
     * The always-on screen as a design of its own: its places and complications (the face's unless it has its own;
     * none when hidden), so the complications editor and the builders work on it as on the face.
     */
    fun aodView(): FaceDesign = aodPlaces().let { v ->
        val tint = aod.complicationColour ?: return@let v
        v.copy(slots = v.slots.mapValues { (_, c) -> c.copy(colour = tint) })
    }

    /**
     * The always-on screen's places and complications in their own colours, before [AodDesign.complicationColour] is
     * laid over them: what the always-on complications editor changes, so turning the colour off again gives them back.
     */
    fun aodPlaces(): FaceDesign = when {
        !aod.complications -> copy(sides = 0, pills = 0)
        aod.own -> copy(sides = aod.sides, pills = aod.pills, slots = aod.slots)
        else -> this
    }

    /** [view]'s places and complications (from [aodPlaces]) kept as the always-on screen's own. */
    fun withAod(view: FaceDesign): FaceDesign = copy(aod = aod.copy(own = true, sides = view.sides, pills = view.pills, slots = view.slots))

    fun with(slot: String, c: Complication?): FaceDesign = copy(slots = if (c == null) slots - slot else slots + (slot to c))

    fun encode(): String = JSONObject().apply {
        put("top", hex(colours.top)); put("bottom", hex(colours.bottom)); put("digits", hex(colours.digits))
        put("dashLight", glow.toDouble()); put("sides", sides); put("pills", pills); put("palette", palette)
        put("slots", JSONObject(FaceLayout(slots).encode()))
        put("aod", aod.encode()); put("touch", touch.name)
        if (style == FaceStyle.GLASS) { put("live", live); put("moves", moves); put("nightScene", nightScene.toDouble()); put("nightDigits", nightDigits.toDouble()) }
    }.toString()

    companion object {

        /** [old] is the [touch] of one kept before there was a choice: a face sent then does nothing when touched. */
        fun decode(style: FaceStyle, s: String?, old: FaceTouch = FaceTouch.EDIT): FaceDesign? = s?.let {
            runCatching {
                val o = JSONObject(it)
                val d = FaceDesigns.default(style)
                val colours = FaceColours(FaceColours.parse(o.getString("top")), FaceColours.parse(o.getString("bottom")), FaceColours.parse(o.getString("digits")))
                FaceDesign(
                    style, colours,
                    // "glow": saved up to 0.25.1, when the dashes ignored how dark their colour was.
                    if (o.has("dashLight")) o.getDouble("dashLight").toFloat() else FaceDesigns.dashLight(o.optDouble("glow", 1.0).toFloat(), colours.top, colours.bottom),
                    o.optInt("sides", d.sides), o.optInt("pills", d.pills),
                    FaceLayout.decode(o.optJSONObject("slots")?.toString())?.slots ?: d.slots,
                    o.optString("palette", d.palette),
                    o.optJSONObject("aod")?.let { AodDesign.decode(it) } ?: d.aod,
                    // "onWatch": the few hours on 2026-12-24 when places could be changed or not, before taps.
                    FaceTouch.entries.firstOrNull { it.name == o.optString("touch") } ?: if (o.optBoolean("onWatch")) FaceTouch.EDIT else old,
                    // Glass faces kept before 26 December 2026 had one version, without an always-on screen.
                    if (style == FaceStyle.GLASS) o.optBoolean("live", false) else true,
                    o.optDouble("nightScene", GlassFaces.NIGHT_SCENE.toDouble()).toFloat().coerceIn(0f, 1f), o.optDouble("nightDigits", 1.0).toFloat().coerceIn(GlassFaces.NIGHT_DIGITS_LEAST, 1f),
                    o.optBoolean("moves", true),
                )
            }.getOrNull()
        }
    }
}

/**
 * The always-on screen the watch shows while the wrist is down: the time (digits or hands) on black, in [colour] (null:
 * the face's digit colour; analogue: the hands' grey) at [level] of full brightness, the digits [solid] or as outlines,
 * and the dashes faintly behind it when [dashes] is on, with complications when [complications] is on.
 */
data class AodDesign(val solid: Boolean = false, val colour: Int? = null, val level: Float = 0.8f, val dashes: Boolean = false,
                     /** Complications on the always-on screen, dimmed, their numbers still live. */
                     val complications: Boolean = false,
                     /** Its own complications ([sides], [pills], [slots] as [FaceDesign]'s), rather than the face's. */
                     val own: Boolean = false, val sides: Int = 2, val pills: Int = 1,
                     val slots: Map<String, Complication> = emptyMap(),
                     /** One colour for every complication on this screen; null keeps each one's own (the face's). */
                     val complicationColour: Int? = null) {
    fun encode(): JSONObject = JSONObject().apply {
        put("solid", solid); put("level", level.toDouble()); put("dashes", dashes); put("complications", complications)
        put("own", own); put("sides", sides); put("pills", pills); put("slots", JSONObject(FaceLayout(slots).encode()))
        colour?.let { put("colour", hex(it)) }
        complicationColour?.let { put("complicationColour", hex(it)) }
    }

    companion object {
        /** How bright the dashes are behind the always-on time, against the face's own. */
        const val DASH_LEVEL = 0.22f
        /** How bright the complications are on the always-on screen, against its time: a step back from it. */
        const val COMPLICATION_LEVEL = 0.7f

        fun decode(o: JSONObject) = AodDesign(o.optBoolean("solid"), o.optString("colour").takeIf { it.isNotEmpty() }?.let { FaceColours.parse(it) },
            o.optDouble("level", 0.8).toFloat().coerceIn(0.2f, 1f), o.optBoolean("dashes"), o.optBoolean("complications"),
            o.optBoolean("own"), o.optInt("sides", 2), o.optInt("pills", 1), FaceLayout.decode(o.optJSONObject("slots")?.toString())?.slots.orEmpty(),
            o.optString("complicationColour").takeIf { it.isNotEmpty() }?.let { FaceColours.parse(it) })
    }
}

/** Where each face's places are, and what each face starts with. */
object FaceDesigns {
    /** Weave with two side complications: where the Pixel's circles are, at full size. */
    private val SIDE_2 = linkedMapOf("left" to Spot(79f, 227f), "right" to Spot(375f, 227f))
    /** Weave with four: two a side, 0.75 of the size, lined up 67 px above and below the middle (the wearer's layout). */
    private val SIDE_4 = linkedMapOf("tl" to Spot(78f, 160f, 0.75f), "tr" to Spot(376f, 160f, 0.75f),
        "bl" to Spot(78f, 294f, 0.75f), "br" to Spot(376f, 294f, 0.75f))
    /** Weave's pills: below the digits, and above them when there are two. */
    private val PILL_BELOW = "pbottom" to Spot(227f, 414f, 0.75f)
    private val PILL_ABOVE = "ptop" to Spot(227f, 40f, 0.75f)
    /** Weave analogue's circles, at full size: 148 px from the middle at 12, 3, 6 and 9 o'clock. */
    private val AROUND = mapOf("top" to Spot(227f, 79f), "right" to Spot(375f, 227f), "bottom" to Spot(227f, 375f), "left" to Spot(79f, 227f))

    fun spots(style: FaceStyle, sides: Int, pills: Int): Map<String, Spot> = when (style) {
        FaceStyle.WEAVE -> (when { sides >= 4 -> SIDE_4; sides >= 2 -> SIDE_2; else -> emptyMap() }) +
            (when { pills >= 2 -> mapOf(PILL_ABOVE, PILL_BELOW); pills == 1 -> mapOf(PILL_BELOW); else -> emptyMap() })
        FaceStyle.WEAVE_ANALOG -> when (sides) {
            0 -> emptyList(); 1 -> listOf("bottom"); 2 -> listOf("left", "right"); 3 -> listOf("left", "right", "bottom")
            else -> listOf("top", "right", "bottom", "left")
        }.associateWith { AROUND.getValue(it) }
        FaceStyle.CYBER, FaceStyle.GLASS -> emptyMap()
    }

    /** A pill place takes only pills; the others take everything else. */
    fun isPill(slot: String) = slot == "ptop" || slot == "pbottom"

    /** What the page calls a place. */
    fun placeName(slot: String): String = when (slot) {
        "left" -> "Left"; "right" -> "Right"; "top" -> "Top"; "bottom" -> "Bottom"
        "tl" -> "Upper left"; "tr" -> "Upper right"; "bl" -> "Lower left"; "br" -> "Lower right"
        "ptop" -> "Top pill"; "pbottom" -> "Bottom pill"; else -> slot
    }

    private fun c(x: Long) = x.toInt()

    /**
     * [glow] from when the dashes ignored how dark their colour was, as the [FaceDesign.glow] that looks the same now
     * that they follow it. A really dark colour is left to be dark: whoever picked it wanted that.
     */
    internal fun dashLight(glow: Float, top: Int, bottom: Int): Float {
        fun bright(x: Int) = maxOf(x shr 16 and 255, x shr 8 and 255, x and 255) / 255f
        return (glow / ((bright(top) + bright(bottom)) / 2).coerceAtLeast(0.7f)).coerceAtMost(2.2f)
    }

    val THEMES = listOf(
        FaceTheme("Tide", c(0xFF96E8FF), c(0xFF3CC4EC), c(0xFFFF5A1F), 1.7f, c(0xFF8FE6FF)),
        FaceTheme("Rose", c(0xFFE0829B), c(0xFFF28C7F), c(0xFFFD016C), 1f, c(0xFFFD016C)),
        FaceTheme("Ember", c(0xFFFFB04A), c(0xFFFF5C36), c(0xFFFF9640), 1f, c(0xFFFFD2A0)),
        FaceTheme("Mist", c(0xFFC9D3DE), c(0xFF8FA3B8), c(0xFF1CBB67), 1.15f, c(0xFFB8F5CF)),
        FaceTheme("Moss", c(0xFF9BE15D), c(0xFF2FD1A0), c(0xFFFFFFFF), 1.2f, c(0xFFC6F7D6)),
        FaceTheme("Iris", c(0xFFB9A5FF), c(0xFF8E5CFF), c(0xFFF5D547), 1.3f, c(0xFFD9CCFF)),
        FaceTheme("Aurora", c(0xFF5CF2B8), c(0xFF7A6BFF), c(0xFFF2FFFA), 1.4f, c(0xFFA9F5DA)),
        FaceTheme("Lagoon", c(0xFF3BE6B4), c(0xFF0C8F93), c(0xFFFFD166), 1.15f, c(0xFFA4F2D8)),
        FaceTheme("Glacier", c(0xFFBFE2FF), c(0xFF58A4FF), c(0xFF3D9BFF), 1.6f, c(0xFFCFE8FF)),
        FaceTheme("Cobalt", c(0xFF6C9BFF), c(0xFF2F4BFF), c(0xFFFFE14D), 1.5f, c(0xFFB9CCFF)),
        FaceTheme("Lavender", c(0xFFC8B0FF), c(0xFF8A98FF), c(0xFFFF9BD2), 1.6f, c(0xFFDCD6FF)),
        FaceTheme("Orchid", c(0xFFF08CFF), c(0xFF7C3AED), c(0xFF67F5E0), 1.35f, c(0xFFE9BFFF)),
        FaceTheme("Candy", c(0xFFFF6FCF), c(0xFF4CC2FF), c(0xFFFFF06A), 1.5f, c(0xFFFFC2EA)),
        FaceTheme("Sakura", c(0xFFFF9CC6), c(0xFFFF6AA2), c(0xFFFFFFFF), 1.45f, c(0xFFFFD0E2)),
        FaceTheme("Ruby", c(0xFFFF6B78), c(0xFFC2123F), c(0xFFFFE3DC), 1.2f, c(0xFFFFB3B3)),
        FaceTheme("Volcano", c(0xFFFF3D2E), c(0xFF5A2BFF), c(0xFFFFC247), 1.3f, c(0xFFFFB59A)),
        FaceTheme("Sunset", c(0xFFFFC65C), c(0xFFFF4F8B), c(0xFFFFF1D6), 1.35f, c(0xFFFFCBA8)),
        FaceTheme("Copper", c(0xFFEDA47C), c(0xFFA85A34), c(0xFF6FE3D6), 1.15f, c(0xFFF5C6A8)),
        FaceTheme("Gold", c(0xFFFFD978), c(0xFFDE9420), c(0xFFFFCB45), 1.35f, c(0xFFFFEBBE)),
        FaceTheme("Citrus", c(0xFFF4F06A), c(0xFF8EE04E), c(0xFFFF7A1A), 1.25f, c(0xFFF2F5A0)),
        FaceTheme("Matcha", c(0xFFCFE083), c(0xFF74AA3E), c(0xFFFFF3D0), 1.4f, c(0xFFE3EDBE)),
        FaceTheme("Moonlight", c(0xFFFFFFFF), c(0xFF98A0B0), c(0xFFFFFFFF), 1.4f, c(0xFFE6E9F0)),
    ).map { it.copy(glow = dashLight(it.glow, it.top, it.bottom)) }

    val CYBER_PALETTES = listOf(
        CyberPalette("cyborg", "Cyan", c(0xFF2BE3F0)),
        CyberPalette("lime", "Lime", c(0xFFB6F23A)),
        CyberPalette("coral", "Coral", c(0xFFFF7A5C)),
    )

    fun default(style: FaceStyle): FaceDesign = when (style) {
        FaceStyle.WEAVE -> THEMES.first { it.name == "Tide" }.let { t ->
            val col = t.complications
            FaceDesign(style, FaceColours(t.top, t.bottom, t.digits), t.glow, sides = 4, pills = 2, slots = mapOf(
                "tl" to Complication("steps", ComplicationStyle.FILL_RING, col),
                "tr" to Complication("battery", ComplicationStyle.FILL_RING, col),
                "bl" to Complication("date", ComplicationStyle.GLOW, col),
                "br" to Complication("temp", ComplicationStyle.GLOW, col),
                "ptop" to Complication("hr-pill", ComplicationStyle.PILL, col),
                "pbottom" to Complication("sunset-pill", ComplicationStyle.PILL, col),
                "left" to Complication("hr", ComplicationStyle.FILL_RING, col),
                "right" to Complication("steps", ComplicationStyle.FILL_RING, col),
            ))
        }
        FaceStyle.WEAVE_ANALOG -> THEMES.first { it.name == "Mist" }.let { t ->
            val col = t.complications
            FaceDesign(style, FaceColours(t.top, t.bottom, t.digits), t.glow, sides = 1, slots = mapOf(
                "bottom" to Complication("date", ComplicationStyle.GLOW, col),
                "left" to Complication("hr", ComplicationStyle.FILL_RING, col),
                "right" to Complication("steps", ComplicationStyle.FILL_RING, col),
                "top" to Complication("battery", ComplicationStyle.DOT_RING, col),
            ))
        }
        FaceStyle.GLASS -> GlassFaces.with(FaceDesign(style, FaceColours(c(0xFF000000), c(0xFF000000), c(0xFFFFFFFF)), sides = 0, pills = 0), GlassFaces.SCENES.first().view())
        FaceStyle.CYBER -> FaceDesign(style, FaceColours(c(0xFF000000), c(0xFF000000), CYBER_PALETTES[0].accent), palette = "cyborg")
    }

    /** [d] in [t]'s colours, every complication included. */
    fun themed(d: FaceDesign, t: FaceTheme): FaceDesign = d.copy(colours = FaceColours(t.top, t.bottom, t.digits), glow = t.glow,
        slots = d.slots.mapValues { (k, v) -> v.copy(colour = t.colourAt(k)) })
}

internal fun hex(c: Int) = "#%06x".format(c and 0xFFFFFF)

internal fun upperHex(c: Int) = "#%06X".format(c and 0xFFFFFF)
