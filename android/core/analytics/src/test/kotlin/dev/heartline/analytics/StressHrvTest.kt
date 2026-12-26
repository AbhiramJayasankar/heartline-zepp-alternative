package dev.heartline.analytics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Pairs printed by the watch's own log on 22 and 23 December 2026. */
class StressHrvTest {
    private fun assertNear(hrv: Double, stress: Double, asleep: Boolean) =
        assertEquals(hrv, rmssdFromStress(stress, asleep)!!, hrv * 0.02, "stress $stress")

    @Test fun awakeScoresTurnBackIntoTheWatchsHrv() {
        for ((hrv, stress) in listOf(12.373 to 82.0, 20.651 to 65.0, 26.5 to 57.0, 34.522 to 48.0, 41.934 to 42.0, 57.4 to 31.0, 72.491 to 23.0))
            assertNear(hrv, stress, asleep = false)
    }
    @Test fun sleepScoresAreUnscaledFirst() {
        for ((hrv, stress) in listOf(28.511 to 28.125, 24.819 to 30.625, 12.373 to 45.0, 13.66 to 43.125)) assertNear(hrv, stress, asleep = true)
    }
    @Test fun aScoreTooHighForSleepIsReadAsAwake() {
        assertEquals(rmssdFromStress(70.0, false), rmssdFromStress(70.0, true))
    }
    @Test fun noScoreGivesNoHrv() { assertNull(rmssdFromStress(0.0, false)); assertNull(rmssdFromStress(255.0, true)) }
}
