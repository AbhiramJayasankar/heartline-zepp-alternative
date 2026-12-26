package dev.heartline.service.faces

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Face colour sets the wearer saves: kept whole and put back whole. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class FaceThemeSetsTest {
    /** Weave with a colour of its own on every part. */
    private val mixed: FaceDesign = FaceDesigns.default(FaceStyle.WEAVE).let { d ->
        val tints = listOf(0xFFFF7A59, 0xFF7FD1FF, 0xFF9BE15D, 0xFFF5C542).map { it.toInt() }
        d.copy(colours = d.colours.copy(top = 0xFF123456.toInt(), digits = 0xFFABCDEF.toInt()), glow = 1.37f,
            slots = d.slots.entries.mapIndexed { i, (k, v) -> k to v.copy(colour = tints[i % tints.size]) }.toMap())
    }

    @Test fun aSavedSetPutsEveryColourBack() {
        val kept = FaceTheme.decodeAll(FaceTheme.encodeAll(listOf(FaceTheme.of("Night \"run\"", mixed)))).single()
        assertEquals(FaceTheme.of("Night \"run\"", mixed), kept)
        val rose = FaceDesigns.themed(mixed, FaceDesigns.THEMES[1])
        assertFalse(kept.isOn(rose))
        assertEquals(mixed, FaceDesigns.themed(rose, kept))
        // The other Weave face has places this set doesn't know: they get its commonest colour.
        val analogue = FaceDesigns.themed(FaceDesigns.default(FaceStyle.WEAVE_ANALOG), kept)
        assertEquals(kept.complications, analogue.slots.getValue("bottom").colour)
        assertTrue(kept.isOn(analogue))
    }

    @Test fun theAppsOwnSetsAreToldApart() {
        assertEquals(FaceDesigns.THEMES.size, FaceDesigns.THEMES.map { it.name.lowercase() }.toSet().size)
        for (style in listOf(FaceStyle.WEAVE, FaceStyle.WEAVE_ANALOG)) for (t in FaceDesigns.THEMES) {
            val kept = FaceDesign.decode(style, FaceDesigns.themed(FaceDesigns.default(style), t).encode())!!
            assertEquals(listOf(t), FaceDesigns.THEMES.filter { it.isOn(kept) })
        }
    }

    @Test fun aSetThatCannotBeReadLeavesTheOthers() {
        val good = FaceTheme.of("Good", mixed)
        assertEquals(listOf(good), FaceTheme.decodeAll(FaceTheme.encodeAll(listOf(good)).dropLast(1) + ",{\"name\":\"Bad\"}]"))
        assertEquals(emptyList<FaceTheme>(), FaceTheme.decodeAll("not json"))
        assertEquals(emptyList<FaceTheme>(), FaceTheme.decodeAll(null))
    }

    @Test fun savingReplacesByNameAndRenamesInPlace() {
        fun t(name: String, top: Int = 0) = FaceTheme(name, top, 0, 0, 1f, 0)
        val all = listOf(t("A"), t("B"), t("C"))
        assertEquals(listOf("D", "A", "B", "C"), all.saving(t("D")).map { it.name })
        assertEquals(listOf(t("A"), t("b", 9), t("C")), all.saving(t("b", 9)))
        assertEquals(listOf("A", "X", "C"), all.saving(t("X"), was = "B").map { it.name })
        assertEquals(listOf("A", "C"), all.saving(t("C"), was = "B").map { it.name })   // renamed onto another: one stays
    }
}
