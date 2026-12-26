package dev.heartline.protocol

import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class WatchDiaryTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    // Lines as the watch writes them (22 December 2026, 22:33 IST), with a made-up message between them.
    private val text = """
        [91773508][TIME] 2026-12-22 22:32:58 weekday is 2
        [91773562]temp=28 vol=37200
        [91773562]percent: 12.04% 12% 12%, 0x0000
        [91773563]cur=0.000000mA
        [91773563]avg cur=-6.718750mA
        [91775000]in max8617x_ppg_enable
        [91785000]in max8617x_ppg_disable
        [91786000]New Notif: message=Dinner at 8?
        a second line of the message
        [91786100]set_motor_state 1 10 1
        [91787000]DIS_MSG_WAKEUP: msg 21d
        [91788000]start press,61,188
        [91789000]mask = 1,New WRIST_DOWN_2_0105!
        [91790000]setCurrentScreen:2020100->1431700
        [91791000]setCurrentScreen:1431700->2020100
        [91792000]LCD Off Reason is 1. RTC is 1797978892. Time spend is 10
        [91803494][TIME] 2026-12-22 22:33:58 weekday is 2
        [91803500]SleepDetection:nowear:0,res:0,prob:0.005925
        [91803543]temp=28 vol=37190
        [91803544]percent: 12.03% 12% 12%, 0x0000
        [91803545]avg cur=-3.906250mA
        [91877348]hrv_stress,hrv=33.015274,stress=50
        [91877400]hrv_stress,hrv=28.511333,stress=55,stress_sleep=28.125000
        [91890000]>>>Statistics:<<<<
        [91890000]upTime 188399s
        [91890000]lcd on wrist 1292 phone 36 notify 197
        [91890001]>>>today Statistics:<<<<
    """.trimIndent()
    private val d = parseWatchDiary(text, ist, now = 1_798_000_000)
    private fun of(kind: String) = d.entries.filter { it.kind == kind }

    @Test fun ticksFollowTheClock() {
        assertEquals(1_797_958_978.0, d.from)
        assertEquals(1_797_958_978 + (91_788_000 - 91_773_508) / 500.0, of(LogKind.TOUCH).single().ts, 0.001)
        assertEquals("61,188", of(LogKind.TOUCH).single().extra)
    }

    @Test fun eachMinuteSaysWhatRan() {
        val m = of(LogKind.POWER).map { assertNotNull(PowerMinute.of(it.ts, it.value, it.extra)) }
        assertEquals(listOf(6.72, 3.91), m.map { it.mA })
        assertEquals(PowerMinute(1_797_959_038.0, 3.91, 12.03, 3.719, 28, 10, 20, 0, 1, 0.006), m[1])
    }

    @Test fun movesPagesAndHrv() {
        assertEquals(2.0, of(LogKind.LOWER).single().value)
        assertEquals("Flashlight", WATCH_PAGES[of(LogKind.PAGE).single().value!!.toInt()])
        assertEquals("Wrist raised", WAKE_REASONS[of(LogKind.WAKE).single().value!!.toInt()])
        assertEquals(listOf(null, "asleep"), of(LogKind.HRV).map { it.extra })
        assertEquals("""{"up":188399,"wrist":1292,"calls":36,"notes":197}""", of(LogKind.TOTALS).single().extra)
    }

    @Test fun messagesNeverGetIn() {
        val all = d.lines.joinToString("\n") + d.entries.joinToString("\n") { it.extra.orEmpty() }
        assertFalse("Dinner" in all || "second line" in all)
        assertTrue(d.lines.any { "percent" in it })
    }

    @Test fun aRestartStartsTheTicksAgain() {
        val two = parseWatchDiary(text + "\n[200][TIME] 2026-12-22 23:00:00 weekday is 2\n[700]start press,1,2", ist, now = 1_798_000_000)
        assertEquals(1_797_960_601.0, two.entries.last { it.kind == LogKind.TOUCH }.ts)
    }

    @Test fun nothingUsableIsEmpty() {
        assertEquals(0, parseWatchDiary("", ist).entries.size)
        assertEquals(0, parseWatchDiary("[12]percent: 3%\n[x]y\n[", ist).entries.size)
    }

    @Test fun aLitScreenIsOneRow() {
        val local = 1_797_958_978L + 19_800
        val rows = watchLogEntries(listOf(
            WatchStatEvent(0x1800, local, local, mapOf(320 to 0L)), WatchStatEvent(0x1800, local + 4, local, mapOf(320 to 0L)),
            WatchStatEvent(0x1801, local + 11, 0, mapOf(321 to 11L, 322 to 1L)), WatchStatEvent(0x1A01, local + 12, 0, mapOf(353 to 1L)),
            WatchStatEvent(0x1700, local + 13, 0, mapOf(304 to 17L)), WatchStatEvent(0x1801, Long.MAX_VALUE, 0, mapOf(321 to 11L))), ist)
        assertEquals(LogEntry(LogKind.SCREEN, 1_797_958_978.0, 11.0, "1,0,1"), rows[0])
        assertEquals(listOf(LogKind.SCREEN, LogKind.NOTE_IN, LogKind.OTHER), rows.map { it.kind })
        assertEquals("""{"304":17}""", rows[2].extra)
    }
}
