package dev.heartline.service

import org.json.JSONObject

/**
 * The three faces the Watch faces page offers. Each keeps one place on the watch (its face [id]): sending it again
 * replaces that copy, so the three never take more than three of the watch's places.
 */
enum class FaceStyle(val key: String, val id: Long, val title: String, val about: String) {
    WEAVE("weave", 61013, "Weave", "Tall digits on rippled dashes, with two or four side complications and one or two pills"),
    WEAVE_ANALOG("weave-analog", 61001, "Weave analogue", "Hollow hands over rippled dashes, with one to four complications"),
    CYBER("cyber", 61021, "Cyber", "Telemetry digits and rings, ticks round the edge");

    /** The face template in `assets/faces/custom/` the phone builds this face from; null for Cyber (fixed files). */
    val template: String? get() = if (this == CYBER) null else key

    companion object {
        fun of(key: String?): FaceStyle? = entries.firstOrNull { it.key == key }
        fun byId(id: Long?): FaceStyle? = entries.firstOrNull { it.id == id }
    }
}

/** A colour set for the Weave faces: the dashes at the top and bottom, the digits (or second hand), the complications. */
data class FaceTheme(val name: String, val top: Int, val bottom: Int, val digits: Int, val glow: Float, val complications: Int)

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
    /** Cyber's palette, a [CyberPalette.key]. */
    val palette: String = "cyborg",
    /** The always-on screen: how it looks. */
    val aod: AodDesign = AodDesign(),
) {
    /** The places in use, and where they are on the face. */
    val spots: Map<String, Spot> get() = FaceDesigns.spots(style, sides, pills)

    /** The complications in the places in use. */
    val layout: FaceLayout get() = FaceLayout(spots.keys.mapNotNull { k -> slots[k]?.let { k to it } }.toMap())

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
        put("glow", glow.toDouble()); put("sides", sides); put("pills", pills); put("palette", palette)
        put("slots", JSONObject(FaceLayout(slots).encode()))
        put("aod", aod.encode())
    }.toString()

    companion object {
        private fun hex(c: Int) = "#%06x".format(c and 0xFFFFFF)

        fun decode(style: FaceStyle, s: String?): FaceDesign? = s?.let {
            runCatching {
                val o = JSONObject(it)
                val d = FaceDesigns.default(style)
                FaceDesign(
                    style,
                    FaceColours(FaceColours.parse(o.getString("top")), FaceColours.parse(o.getString("bottom")), FaceColours.parse(o.getString("digits"))),
                    o.optDouble("glow", 1.0).toFloat(),
                    o.optInt("sides", d.sides), o.optInt("pills", d.pills),
                    FaceLayout.decode(o.optJSONObject("slots")?.toString())?.slots ?: d.slots,
                    o.optString("palette", d.palette),
                    o.optJSONObject("aod")?.let { AodDesign.decode(it) } ?: d.aod,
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
        colour?.let { put("colour", "#%06x".format(it and 0xFFFFFF)) }
        complicationColour?.let { put("complicationColour", "#%06x".format(it and 0xFFFFFF)) }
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
        FaceStyle.CYBER -> emptyMap()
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
    val THEMES = listOf(
        FaceTheme("Tide", c(0xFF96E8FF), c(0xFF3CC4EC), c(0xFFFF5A1F), 1.7f, c(0xFF8FE6FF)),
        FaceTheme("Rose", c(0xFFE0829B), c(0xFFF28C7F), c(0xFFFD016C), 1f, c(0xFFFD016C)),
        FaceTheme("Ember", c(0xFFFFB04A), c(0xFFFF5C36), c(0xFFFF9640), 1f, c(0xFFFFD2A0)),
        FaceTheme("Mist", c(0xFFC9D3DE), c(0xFF8FA3B8), c(0xFF1CBB67), 1.15f, c(0xFFB8F5CF)),
        FaceTheme("Moss", c(0xFF9BE15D), c(0xFF2FD1A0), c(0xFFFFFFFF), 1.2f, c(0xFFC6F7D6)),
        FaceTheme("Iris", c(0xFFB9A5FF), c(0xFF8E5CFF), c(0xFFF5D547), 1.3f, c(0xFFD9CCFF)),
    )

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
        FaceStyle.CYBER -> FaceDesign(style, FaceColours(c(0xFF000000), c(0xFF000000), CYBER_PALETTES[0].accent), palette = "cyborg")
    }

    /** [d] in [t]'s colours, every complication included. */
    fun themed(d: FaceDesign, t: FaceTheme): FaceDesign = d.copy(colours = FaceColours(t.top, t.bottom, t.digits), glow = t.glow,
        slots = d.slots.mapValues { (_, v) -> v.copy(colour = t.complications) })
}
