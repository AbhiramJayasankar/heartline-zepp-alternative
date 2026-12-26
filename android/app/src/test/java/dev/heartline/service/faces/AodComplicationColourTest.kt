package dev.heartline.service.faces

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The always-on screen's one colour for its complications: laid over each one's own, kept apart from them, saved. */
class AodComplicationColourTest {
    private val rose = 0xFFFF4F7B.toInt()
    private val mint = 0xFF4FFFB0.toInt()
    private val amber = 0xFFFFB347.toInt()
    private val face = FaceDesign(
        FaceStyle.WEAVE, FaceColours(rose, rose, rose),
        slots = mapOf("left" to Complication("steps", ComplicationStyle.FILL_RING, rose), "right" to Complication("heart", ComplicationStyle.GLOW, mint)),
    )

    @Test fun eachKeepsItsOwnColourWithoutOne() {
        val d = face.copy(aod = AodDesign(complications = true))
        assertEquals(listOf(rose, mint), d.aodView().slots.values.map { it.colour })
    }

    @Test fun oneColourRecoloursEveryComplication() {
        val d = face.copy(aod = AodDesign(complications = true, complicationColour = amber))
        assertEquals(listOf(amber, amber), d.aodView().slots.values.map { it.colour })
        // the editor works on the complications' own colours, so turning the one colour off gives them back
        assertEquals(listOf(rose, mint), d.aodPlaces().slots.values.map { it.colour })
        assertEquals(listOf(rose, mint), d.copy(aod = d.aod.copy(complicationColour = null)).aodView().slots.values.map { it.colour })
    }

    @Test fun oneColourAlsoAppliesToTheScreensOwnComplications() {
        val own = mapOf("left" to Complication("battery", ComplicationStyle.DOT_RING, mint))
        val d = face.copy(aod = AodDesign(complications = true, own = true, slots = own, complicationColour = amber))
        assertEquals(listOf(amber), d.aodView().slots.values.map { it.colour })
        assertEquals(listOf(mint), d.aodPlaces().slots.values.map { it.colour })
    }

    @Test fun hiddenComplicationsStayHidden() {
        val d = face.copy(aod = AodDesign(complications = false, complicationColour = amber))
        assertEquals(0, d.aodView().sides)
        assertEquals(0, d.aodView().pills)
    }

    @Test fun theColourIsSavedAndReadBack() {
        val a = AodDesign(complications = true, complicationColour = amber)
        assertEquals(amber, AodDesign.decode(a.encode()).complicationColour)
        assertNull(AodDesign.decode(AodDesign(complications = true).encode()).complicationColour)
    }
}
