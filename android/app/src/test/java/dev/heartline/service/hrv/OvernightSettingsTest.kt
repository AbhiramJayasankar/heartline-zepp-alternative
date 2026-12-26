package dev.heartline.service.hrv

import dev.heartline.service.capture.json
import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class OvernightSettingsTest {
    @Test fun theHeartOnTheWatchIsOnUntilTurnedOff() {
        assertTrue(OvernightSettings.parse(null).dayAlert)
        assertTrue(OvernightSettings.parse("""{"all_day":true,"day_every":15}""").dayAlert)   // saved before the switch existed
        val off = OvernightSettings(allDay = true, dayAlert = false)
        assertFalse(OvernightSettings.parse(off.json()).dayAlert)
        assertEquals(off, OvernightSettings.parse(off.json()))
    }
}
