package dev.heartline.service.faces

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a place of a Weave face can be changed to on the watch. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35])
class FaceChoicesTest {
    @Test fun theAppsPickComesFirstAndEveryChoiceCanBeDrawnThatWay() {
        for (k in FaceComplications.KINDS) for (style in k.styles) {
            val all = FaceComplications.choices(Complication(k.id, style, 0xFFFFFF))
            assertEquals(k.id, all.first()); assertEquals(all, all.distinct()); assertTrue(all.size in 5..6)
            assertTrue("$all as $style", all.all { style in FaceComplications.kind(it)!!.styles })
        }
    }

    @Test fun aNewPickMovesOnlyTheOneItReplaces() {
        // The watch remembers a choice by its number, so the others must keep theirs.
        val hr = FaceComplications.choices(Complication("hr", ComplicationStyle.FILL_RING, 0))
        val battery = FaceComplications.choices(Complication("battery", ComplicationStyle.FILL_RING, 0))
        assertEquals(2, hr.indices.count { hr[it] != battery[it] })
        // One from outside the set keeps every other in its place too.
        val glow = FaceComplications.choices(Complication("hr", ComplicationStyle.GLOW, 0)); val uv = FaceComplications.choices(Complication("uv", ComplicationStyle.GLOW, 0))
        assertEquals(glow.drop(1), uv.drop(1).dropLast(1))
    }

    @Test fun aFaceSentBeforeThisCountsAsWithout() {
        val d = FaceDesigns.default(FaceStyle.WEAVE)
        assertEquals(d, FaceDesign.decode(FaceStyle.WEAVE, d.encode())); assertEquals(FaceTouch.TAP, FaceDesign.decode(FaceStyle.WEAVE, d.copy(touch = FaceTouch.TAP).encode())!!.touch)
        val before = org.json.JSONObject(d.encode()).apply { remove("touch") }
        assertEquals(FaceTouch.NONE, FaceDesign.decode(FaceStyle.WEAVE, before.toString(), old = FaceTouch.NONE)!!.touch)
        assertEquals(FaceTouch.EDIT, FaceDesign.decode(FaceStyle.WEAVE, before.toString())!!.touch)
        assertEquals(FaceTouch.EDIT, FaceDesign.decode(FaceStyle.WEAVE, before.put("onWatch", true).toString(), old = FaceTouch.NONE)!!.touch)
    }

    private fun c(kind: String, style: ComplicationStyle = ComplicationStyle.FILL_RING) = Complication(kind, style, 0xFFFFFF)

    @Test fun aTappableFaceShowsEachValueOnceAndOnlyThoseItsLayoutHas() {
        val l = FaceTaps.layout(linkedMapOf("tl" to c("hr"), "tr" to c("steps"), "bl" to c("stress"), "br" to c("moon", ComplicationStyle.GLOW), "ptop" to c("hr-pill", ComplicationStyle.PILL), "pbottom" to c("battery-pill", ComplicationStyle.PILL)))
        assertEquals(setOf("tl", "tr", "br", "pbottom"), l.slots.keys)
        assertEquals(ComplicationStyle.DOT_RING, l.slots.getValue("tl").style)   // it can't fill a ring for the heart rate
        assertEquals(ComplicationStyle.FILL_RING, l.slots.getValue("tr").style)
        fun opens(id: String) = FaceTaps.opens(FaceComplications.kind(id)!!, l)
        assertEquals(listOf("Heart rate", "Activity", "Power saving", null, null), listOf("hr", "steps", "battery-pill", "moon", "calories").map(::opens))
        assertEquals("Activity", FaceTaps.opens(FaceComplications.kind("calories")!!, FaceTaps.layout(mapOf("tl" to c("calories", ComplicationStyle.GLOW)))))
        assertEquals(null, FaceTaps.opens(FaceComplications.kind("heart")!!, FaceTaps.layout(mapOf("tl" to c("heart", ComplicationStyle.GLOW)))))
    }

    @Test fun switchingToTappableAndBackKeepsTheDesign() {
        val d = FaceDesigns.default(FaceStyle.WEAVE); val tap = d.copy(touch = FaceTouch.TAP)
        assertTrue("sunset-pill" in d.layout.slots.values.map { it.kind } && "sunset-pill" !in tap.layout.slots.values.map { it.kind })
        assertEquals(d, tap.copy(touch = FaceTouch.EDIT))
    }
}
