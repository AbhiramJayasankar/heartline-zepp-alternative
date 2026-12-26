package dev.heartline.screenshots

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.heartline.ui.screens.faces.SpectrumPicker
import dev.heartline.ui.theme.HeartlineTheme
import dev.heartline.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Any colour can be picked for a face: saturation and brightness apart from each other, and the hue kept through grey and black. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ColourPickerTest {
    @get:Rule val rule = createComposeRule()

    private var colour by mutableIntStateOf(0xFF2040FF.toInt())
    private fun touch(tag: String, x: Float, y: Float) {
        rule.onNodeWithTag(tag).performTouchInput { down(center); moveTo(Offset(x * width, y * height)); up() }
        rule.waitForIdle()
    }
    private fun hsv() = FloatArray(3).also { android.graphics.Color.colorToHSV(colour, it) }

    @Test fun saturationAndBrightnessArePickedApart() {
        rule.setContent { HeartlineTheme(ThemeMode.DARK) { Box(Modifier.width(360.dp)) { SpectrumPicker(colour) { c, _ -> colour = c } } } }
        touch("colour-hue", 0f, 0.5f)
        for (y in listOf(0f, 0.25f, 0.5f, 0.75f)) {   // down the right edge: vivid all the way, only darker
            touch("colour-shade", 1f, y)
            assertEquals(1f, hsv()[1], 0.01f); assertEquals(1f - y, hsv()[2], 0.02f); assertEquals(0f, hsv()[0], 1f)
        }
        touch("colour-shade", 0.4f, 0.5f)   // a dull dark red, which the picker before couldn't give
        assertEquals(0.4f, hsv()[1], 0.02f); assertEquals(0.5f, hsv()[2], 0.02f)
    }

    @Test fun theHueIsKeptThroughBlackAndWhite() {
        rule.setContent { HeartlineTheme(ThemeMode.DARK) { Box(Modifier.width(360.dp)) { SpectrumPicker(colour) { c, _ -> colour = c } } } }
        touch("colour-hue", 1f / 3, 0.5f)
        touch("colour-shade", 0.5f, 1f); assertEquals(0xFF000000.toInt(), colour)
        touch("colour-shade", 0f, 0f); assertEquals(0xFFFFFFFF.toInt(), colour)
        touch("colour-shade", 1f, 0f); assertEquals(120f, hsv()[0], 1f)
    }

    /** A dark red is dark, not the bright red it used to be drawn as. */
    @Test fun dashesFollowHowDarkTheirColourIs() {
        val t = dev.heartline.service.faces.FaceTemplate.load(ApplicationProvider.getApplicationContext(), dev.heartline.service.faces.FaceStyle.WEAVE.template!!)!!
        fun light(c: Long) = t.background(dev.heartline.service.faces.FaceColours(c.toInt(), c.toInt(), c.toInt()), 1f, emptyList()).sumOf { (it shr 16 and 255).toLong() }
        val bright = light(0xFFFF0000); val dark = light(0xFF400000)
        assertTrue("dark $dark, bright $bright", dark < bright / 2 && dark > 0)
        assertEquals(0L, light(0xFF000000))
    }
}
