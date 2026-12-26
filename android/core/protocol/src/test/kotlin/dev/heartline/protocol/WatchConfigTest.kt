package dev.heartline.protocol

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The answers here are the owner's GTR 2e's own (firmware V1.7.3.1, 2026-12-22). */
class WatchConfigTest {
    private fun hex(s: String) = s.filter { it != ' ' }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val display = hex("0401010101 00 0b 010b01 02010000 03100a 041001 05300700 06301600 071002 081001 09300000 0a300000 0b1001")

    @Test fun displaySettingsAsTheWatchReportsThem() {
        assertEquals(mapOf<String, Any>(
            "auto_brightness" to true, "brightness" to 0, "screen_timeout" to 10, "aod_mode" to "auto", "aod_start" to "07:00", "aod_end" to "22:00",
            "lift_wrist" to true, "lift_wrist_when" to "always", "lift_wrist_sensitive" to true), WatchConfig.parse(display))
    }

    @Test fun vibrationAndVoice() {
        assertEquals(mapOf<String, Any>("notification_vibration" to true, "system_vibration" to true), WatchConfig.parse(hex("040101030100 02 030b01 050b01")))
        assertEquals("off", WatchConfig.parse(hex("040101060100 03 010b00 020b00 030b00"))["offline_voice"])
        assertEquals("lit", WatchConfig.parse(hex("040101060100 03 010b00 020b00 030b01"))["offline_voice"])
        assertEquals("wrist", WatchConfig.parse(hex("040101060100 03 010b01 020b00 030b00"))["offline_voice"])
    }

    @Test fun liftToWakeOnASchedule() {
        val s = WatchConfig.parse(hex("040101010100 03 081001 09300800 0a30161e"))
        assertEquals(mapOf<String, Any>("lift_wrist" to true, "lift_wrist_when" to "scheduled", "lift_wrist_start" to "08:00", "lift_wrist_end" to "22:30"), s)
        assertEquals(mapOf<String, Any>("lift_wrist" to false), WatchConfig.parse(hex("040101010100 01 081000")))
    }

    @Test fun oddAnswersAreNotRead() {
        assertTrue(WatchConfig.parse(hex("0403")).isEmpty())                               // no such group
        assertTrue(WatchConfig.parse(hex("040101040100 01 010b01")).isEmpty())             // the lock screen
        assertTrue(WatchConfig.parse(hex("040101010101 01 03100a06050a0f14191e")).isEmpty()) // with limits
        // cut short, and a type of unknown length: what came before still counts
        assertEquals(mapOf<String, Any>("screen_timeout" to 10), WatchConfig.parse(hex("040101010100 02 03100a 0201")))
        assertEquals(mapOf<String, Any>("screen_timeout" to 10), WatchConfig.parse(hex("040101010100 03 03100a 0120656e 041001")))
        assertTrue("aod_mode" !in WatchConfig.parse(hex("040101010100 01 041009")))
    }

    @Test fun writes() {
        fun cmd(key: String, v: Any) = settingCommand(key, v).also { assertEquals(SettingTarget.SERVICE, it.first) }.second
        assertContentEquals(hex("0501010100 01 03100f"), cmd("screen_timeout", 15)) // answered 06 01 on the watch
        assertContentEquals(hex("0501010100 01 010b00"), cmd("auto_brightness", false))
        assertContentEquals(hex("0501010100 01 02016400"), cmd("brightness", 100))
        assertContentEquals(hex("0501010100 01 041003"), cmd("aod_mode", "always"))
        assertContentEquals(hex("0501010100 01 0530061e"), cmd("aod_start", "06:30"))
        assertContentEquals(hex("0501030100 01 030b01"), cmd("notification_vibration", true))
        assertContentEquals(hex("0501060100 03 010b00 020b00 030b01"), cmd("offline_voice", "lit"))
        assertContentEquals(hex("0501060100 03 010b00 020b00 030b00"), cmd("offline_voice", "off"))
        assertFailsWith<IllegalArgumentException> { settingCommand("screen_timeout", 7) }
        assertFailsWith<IllegalArgumentException> { settingCommand("brightness", 101) }
        assertTrue(WatchConfig.accepted(hex("0601")))
        assertTrue(!WatchConfig.accepted(hex("0602")) && !WatchConfig.accepted(null))
    }

    @Test fun liftSensitivityIsWrittenOnItsOwn() {
        assertContentEquals(hex("0501010100 01 0b1001"), WatchConfig.liftSensitivity(true)) // answered 06 01 on the watch
        assertContentEquals(hex("0501010100 01 0b1000"), WatchConfig.liftSensitivity(false))
        for (k in WatchConfig.LIFT_KEYS) assertTrue(SETTINGS.any { it.key == k && it.target == SettingTarget.CONFIG }, k)
    }

    @Test fun everySettingOnTheServiceHasAPlaceAndNoneIsTheLockScreen() {
        for (s in SETTINGS.filter { it.target == SettingTarget.SERVICE }) assertTrue(WatchConfig.groupOf(s.key) in WatchConfig.GROUPS, s.key)
        assertTrue(WatchConfig.LOCK_SCREEN !in WatchConfig.GROUPS)
        assertFailsWith<IllegalArgumentException> { WatchConfig.read(WatchConfig.LOCK_SCREEN) }
        for (g in WatchConfig.GROUPS) assertEquals(false, asksForPasscode(Endpoint2021.CONFIG, WatchConfig.read(g)))
    }

    @Test fun switchingFaces() {
        assertContentEquals(hex("fe0000 55ee0000"), WatchFaceFile.switchCommand(61013)) // Weave
        assertEquals(WatchFaceFile.SWITCHED, WatchFaceFile.switchStatus(hex("10fe000001")))
        assertEquals(WatchFaceFile.NOT_THERE, WatchFaceFile.switchStatus(hex("10fe000003")))
        assertEquals(null, WatchFaceFile.switchStatus(hex("10fe00010155ee0000"))) // which face it shows
        assertEquals(null, WatchFaceFile.switchStatus(hex("100905")))
        assertEquals(null, WatchFaceFile.switchStatus(null))
    }
}
