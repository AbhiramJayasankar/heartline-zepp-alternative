package dev.heartline.screenshots

import android.app.Application
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import kotlin.math.abs
import dev.heartline.app.CaptureRunUi
import dev.heartline.app.CheckRunUi
import dev.heartline.app.demo.DemoController
import dev.heartline.app.HrvCheckUi
import dev.heartline.app.RhythmStatus
import dev.heartline.app.SessionUi
import dev.heartline.ui.AppRoot
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.Tab
import dev.heartline.ui.theme.HeartlineTheme
import dev.heartline.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.update
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Semantics and visual checks for the floating bottom tab capsule and the active heart-check / capture pills across
 * light, dark, and AMOLED themes.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class FloatingChromeTest(private val theme: ThemeMode) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<Array<Any>> = listOf(ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.BLACK).map { arrayOf(it) }
    }

    @get:Rule val rule = createComposeRule()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before fun holdScenesStill() {
        val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    @After fun stop() = scope.cancel()

    private fun demo() = DemoController(scope).apply { prefs.update { it.copy(theme = theme) } }

    private fun settle() {
        Snapshot.sendApplyNotifications()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(300)
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            rule.waitForIdle()
        }
    }

    private fun settleAndShot(name: String) {
        settle()
        rule.onRoot().captureRoboImage("build/screenshots/${theme.name.lowercase()}/$name.png")
    }

    @Test fun floatingTabCapsuleShowsAllFiveTabsAndSwitchesSelection() {
        val demo = demo()
        rule.mainClock.autoAdvance = false
        rule.setContent { HeartlineTheme(theme) { AppRoot(demo) } }

        rule.onNodeWithTag("floating-tab-bar").assertIsDisplayed()
        Tab.entries.forEach { tab ->
            rule.onNodeWithTag("tab-${tab.name}").assertIsDisplayed().assertTextEquals(tab.label)
        }
        rule.onNodeWithTag("tab-TODAY").assertIsSelected()
        rule.onNodeWithTag("tab-SLEEP").assertIsNotSelected()

        rule.onNodeWithTag("tab-SLEEP").performSemanticsAction(SemanticsActions.OnClick)
        settleAndShot("floating-tabs-sleep")
        rule.onNodeWithTag("tab-SLEEP").assertIsSelected()
        rule.onNodeWithTag("tab-TODAY").assertIsNotSelected()
    }

    @Test fun hrvCheckBannerRendersAsFloatingPillAndStopsCheck() {
        val demo = demo()
        demo.hrvCheck.value = HrvCheckUi(night = false, startedAt = System.currentTimeMillis() / 1000 - 25, seconds = 120, attempt = 0)
        rule.mainClock.autoAdvance = false
        rule.setContent { HeartlineTheme(theme) { AppRoot(demo) } }

        settleAndShot("floating-hrv-banner")
        assertRingFollowsPillCurve("hrv-check-banner")
        rule.onNodeWithTag("hrv-check-banner").assertIsDisplayed()
        rule.onNodeWithText("HRV Check running").assertIsDisplayed()
        rule.onNodeWithText("Keep your wrist still if you can").assertDoesNotExist()

        rule.onNodeWithText("Stop").performSemanticsAction(SemanticsActions.OnClick)
        settle()
        assertNull(demo.hrvCheck.value)
        rule.onNodeWithTag("hrv-check-banner").assertDoesNotExist()
    }

    private fun assertRingFollowsPillCurve(tag: String) {
        val pill = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val ring = rule.onNodeWithTag("$tag-ring", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val stop = rule.onNodeWithTag("$tag-stop-face", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val inset = ring.left - pill.left
        assertTrue("Ring top and left spacing match: $ring in $pill", abs(ring.top - pill.top - inset) <= 2f)
        assertTrue("Ring bottom and left spacing match: $ring in $pill", abs(pill.bottom - ring.bottom - inset) <= 2f)
        assertTrue("Stop and ring outer spacing match: $stop, $ring in $pill", abs(pill.right - stop.right - inset) <= 2f)
    }

    @Test fun captureBannerRendersAsFloatingPillAndHidesOnCaptureRoute() {
        val demo = demo()
        val nav = Navigator()
        demo.captureRun.value = CaptureRunUi(label = "Run", startedAt = System.currentTimeMillis() / 1000 - 65, plannedS = 1800, hr = 132, seconds = 65, samples = 1300)
        rule.mainClock.autoAdvance = false
        rule.setContent { HeartlineTheme(theme) { AppRoot(demo, nav) } }

        settleAndShot("floating-capture-banner")
        assertRingFollowsPillCurve("capture-banner")
        rule.onNodeWithTag("capture-banner").assertIsDisplayed()
        rule.onNodeWithText("Capturing a Run").assertIsDisplayed()
        val status = rule.onNodeWithTag("capture-banner-status", useUnmergedTree = true)
        status.assertIsDisplayed()
        val text = status.fetchSemanticsNode().config[SemanticsProperties.Text].single().text
        assertTrue("Expected elapsed time and heart rate: $text", Regex("""\d+:\d{2}\s+·\s+132 bpm""").matches(text))

        rule.onNodeWithText("Stop").performSemanticsAction(SemanticsActions.OnClick)
        settle()
        assertNull(demo.captureRun.value)
        assertTrue(nav.stack.isEmpty())
        rule.onNodeWithTag("capture-banner").assertDoesNotExist()

        demo.captureRun.value = CaptureRunUi(label = "Run", startedAt = System.currentTimeMillis() / 1000 - 65, plannedS = 1800, hr = 132, seconds = 65, samples = 1300)
        settle()

        demo.captureRun.value = demo.captureRun.value?.copy(label = "Gym")
        settle()
        rule.onNodeWithText("Capturing a Gym Session").assertIsDisplayed()
        demo.captureRun.value = demo.captureRun.value?.copy(label = "Walk")
        settle()
        rule.onNodeWithText("Capturing a Walk").performSemanticsAction(SemanticsActions.OnClick)
        settle()
        assertTrue(nav.stack.lastOrNull() == Route.Capture)
        rule.onNodeWithTag("capture-banner").assertDoesNotExist()
        rule.onNodeWithTag("floating-tab-bar").assertDoesNotExist()
    }

    @Test fun manualCheckBannerShowsAfterHidingReopensWithoutRestartingAndStopsOrCompletes() {
        val demo = demo()
        val nav = Navigator().apply { push(Route.CheckRun) }
        val startedAt = System.currentTimeMillis() / 1000 - 25
        demo.checkRun.value = CheckRunUi(seconds = 120, startedAt = startedAt, analysing = false, result = null, error = null)
        rule.mainClock.autoAdvance = false
        rule.setContent { HeartlineTheme(theme) { AppRoot(demo, nav) } }

        settle()
        rule.onNodeWithTag("manual-check-banner").assertDoesNotExist()
        rule.onNodeWithText("Hide").assertIsDisplayed()
        rule.onNodeWithText("Cancel").assertIsDisplayed()

        rule.onNodeWithText("Hide").performSemanticsAction(SemanticsActions.OnClick)
        settle()
        assertTrue(nav.stack.isEmpty())
        assertEquals(startedAt, demo.checkRun.value?.startedAt)
        rule.onNodeWithTag("manual-check-banner").assertIsDisplayed()
        rule.onNodeWithText("HRV Check running").assertIsDisplayed()
        rule.onNodeWithText("Keep your wrist still if you can").assertDoesNotExist()
        val manualBounds = rule.onNodeWithTag("manual-check-banner").fetchSemanticsNode().boundsInRoot
        val statusWithManual = rule.onNodeWithTag("today-status-cluster").fetchSemanticsNode().boundsInRoot
        assertTrue("Expected status cluster top (${statusWithManual.top}) >= manual check banner bottom (${manualBounds.bottom})", statusWithManual.top >= manualBounds.bottom)

        rule.onNodeWithText("HRV Check running").performSemanticsAction(SemanticsActions.OnClick)
        settle()
        assertEquals(Route.CheckRun, nav.stack.lastOrNull())
        assertEquals(1, nav.stack.count { it == Route.CheckRun })
        assertEquals(startedAt, demo.checkRun.value?.startedAt)
        rule.onNodeWithTag("manual-check-banner").assertDoesNotExist()

        rule.onNodeWithText("Hide").performSemanticsAction(SemanticsActions.OnClick)
        settle()
        rule.onNodeWithTag("manual-check-banner").assertIsDisplayed()

        val doneSession = SessionUi("c-1", startedAt, 120.0, 0.9, 62.0, 42.0, 48.0, 0.2, 80.0, 1.2, 14.0,
            RhythmStatus.REGULAR, 0, emptyList(), emptyList(), FloatArray(0), 25.0, DoubleArray(0))
        demo.checkRun.value = demo.checkRun.value?.copy(result = doneSession)
        settle()
        rule.onNodeWithTag("manual-check-banner").assertDoesNotExist()

        demo.checkRun.value = CheckRunUi(seconds = 120, startedAt = startedAt, analysing = false, result = null, error = null)
        settle()
        assertNotNull(demo.checkRun.value)
        rule.onNodeWithTag("manual-check-banner").assertIsDisplayed()

        rule.onNodeWithText("Stop").performSemanticsAction(SemanticsActions.OnClick)
        settle()
        assertNull(demo.checkRun.value)
        rule.onNodeWithTag("manual-check-banner").assertDoesNotExist()
    }

    @Test fun activeBannerOverlaysTodayHeroWithoutShiftingLayout() {
        val demo = demo()
        rule.mainClock.autoAdvance = false
        rule.setContent { HeartlineTheme(theme) { AppRoot(demo) } }

        settle()
        val rootBounds = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val baselineY = rule.onNodeWithTag("today-hero-anchor").fetchSemanticsNode().positionInRoot.y
        val hasArt = rule.onAllNodesWithTag("today-hero-art").fetchSemanticsNodes().isNotEmpty()
        val artBaseline = if (hasArt) {
            rule.onNodeWithTag("today-hero-art").fetchSemanticsNode().boundsInRoot.also { art ->
                assertTrue("Expected today-hero-art to span full width (${art.width} vs ${rootBounds.width})", abs(art.width - rootBounds.width) < 1f)
                assertTrue("Expected today-hero-art top (${art.top}) at root top (${rootBounds.top})", art.top <= rootBounds.top + 1f)
            }
        } else null

        demo.hrvCheck.value = HrvCheckUi(night = false, startedAt = System.currentTimeMillis() / 1000 - 25, seconds = 120, attempt = 0)
        settleAndShot("hero-today-sea-hrv-banner")
        rule.onNodeWithTag("hrv-check-banner").assertIsDisplayed()
        val withHrvY = rule.onNodeWithTag("today-hero-anchor").fetchSemanticsNode().positionInRoot.y
        assertTrue("Expected Today hero anchor Y ($withHrvY) to stay at $baselineY with HRV banner", abs(withHrvY - baselineY) < 0.5f)
        val hrvBounds = rule.onNodeWithTag("hrv-check-banner").fetchSemanticsNode().boundsInRoot
        val statusWithHrv = rule.onNodeWithTag("today-status-cluster").fetchSemanticsNode().boundsInRoot
        val anchorWithHrv = rule.onNodeWithTag("today-hero-anchor").fetchSemanticsNode().boundsInRoot
        assertTrue("Expected status cluster top (${statusWithHrv.top}) >= HRV banner bottom (${hrvBounds.bottom})", statusWithHrv.top >= hrvBounds.bottom)
        assertTrue("Expected hero anchor top (${anchorWithHrv.top}) >= status cluster bottom (${statusWithHrv.bottom})", anchorWithHrv.top >= statusWithHrv.bottom)
        if (artBaseline != null) {
            val artWithHrv = rule.onNodeWithTag("today-hero-art").fetchSemanticsNode().boundsInRoot
            assertTrue("Expected today-hero-art ($artWithHrv) to intersect HRV banner ($hrvBounds)", artWithHrv.overlaps(hrvBounds))
            assertTrue("Expected today-hero-art top (${artWithHrv.top}) to stay at ${artBaseline.top}", abs(artWithHrv.top - artBaseline.top) < 0.5f)
        }

        demo.hrvCheck.value = null
        demo.captureRun.value = CaptureRunUi(label = "Run", startedAt = System.currentTimeMillis() / 1000 - 65, plannedS = 1800, hr = 132, seconds = 65, samples = 1300)
        settle()
        rule.onNodeWithTag("capture-banner").assertIsDisplayed()
        val withCaptureY = rule.onNodeWithTag("today-hero-anchor").fetchSemanticsNode().positionInRoot.y
        assertTrue("Expected Today hero anchor Y ($withCaptureY) to stay at $baselineY with capture banner", abs(withCaptureY - baselineY) < 0.5f)
        val captureBounds = rule.onNodeWithTag("capture-banner").fetchSemanticsNode().boundsInRoot
        val statusWithCapture = rule.onNodeWithTag("today-status-cluster").fetchSemanticsNode().boundsInRoot
        val anchorWithCapture = rule.onNodeWithTag("today-hero-anchor").fetchSemanticsNode().boundsInRoot
        assertTrue("Expected status cluster top (${statusWithCapture.top}) >= capture banner bottom (${captureBounds.bottom})", statusWithCapture.top >= captureBounds.bottom)
        assertTrue("Expected hero anchor top (${anchorWithCapture.top}) >= status cluster bottom (${statusWithCapture.bottom})", anchorWithCapture.top >= statusWithCapture.bottom)
        if (artBaseline != null) {
            val artWithCapture = rule.onNodeWithTag("today-hero-art").fetchSemanticsNode().boundsInRoot
            assertTrue("Expected today-hero-art ($artWithCapture) to intersect capture banner ($captureBounds)", artWithCapture.overlaps(captureBounds))
            assertTrue("Expected today-hero-art top (${artWithCapture.top}) to stay at ${artBaseline.top}", abs(artWithCapture.top - artBaseline.top) < 0.5f)
        }
    }

    @Test fun todayHeroShowsWatchStatusStatesAndOmitsDateCaptionAndRecommendation() {
        val demo = demo()
        rule.mainClock.autoAdvance = false
        rule.setContent { HeartlineTheme(theme) { AppRoot(demo) } }

        settle()
        // Connected state: compact icon + battery, no visible Connected text.
        rule.onNodeWithTag("today-status-cluster").assertIsDisplayed()
        rule.onNodeWithContentDescription("Watch connected").assertIsDisplayed()
        rule.onNodeWithText("Connected").assertDoesNotExist()
        rule.onNodeWithText("68%").assertIsDisplayed()

        // Readiness score, qualitative label, and full accessibility description stay; date, "of 100", and recommendation are gone.
        val todayDate = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH))
        val recommendation = requireNotNull(demo.today.value?.recommendation)
        rule.onNodeWithText(todayDate).assertDoesNotExist()
        rule.onNodeWithText("of 100", substring = true).assertDoesNotExist()
        rule.onNodeWithText(recommendation, substring = true).assertDoesNotExist()
        rule.onNodeWithText("74").assertIsDisplayed()
        rule.onNodeWithText("Good to go").assertIsDisplayed()
        rule.onNodeWithContentDescription("Readiness 74 out of 100, Good to go").assertIsDisplayed()

        // Disconnected state: icon switches with accessible description, no visible Disconnected text, battery preserved.
        demo.disconnect()
        settle()
        rule.onNodeWithContentDescription("Watch disconnected").assertIsDisplayed()
        rule.onNodeWithText("Not connected").assertDoesNotExist()
        rule.onNodeWithText("68%").assertIsDisplayed()

        // Unknown battery state: battery glyph hides while watch status icon remains.
        demo.battery.value = null
        settle()
        rule.onNodeWithContentDescription("Watch disconnected").assertIsDisplayed()
        rule.onNodeWithText("68%").assertDoesNotExist()
    }

    /** The title sits on the picture's sky, and the page's number at its foot, clear of the title. */
    private fun assertHeadingAboveNumber(tab: Tab, heading: androidx.compose.ui.geometry.Rect, art: androidx.compose.ui.geometry.Rect) {
        val foot = rule.onNodeWithTag("${tab.name.lowercase()}-hero-foot").fetchSemanticsNode().boundsInRoot
        assertTrue("Expected the $tab heading ($heading) inside its picture ($art)", heading.top >= art.top && heading.bottom <= art.bottom)
        assertTrue("Expected the $tab number (${foot.top}) below its heading (${heading.bottom})", foot.top >= heading.bottom)
        assertTrue("Expected the $tab number (${foot.top}) in the lower quarter of its picture ($art)", foot.top in (art.top + art.height * 0.75f)..art.bottom)
    }

    @Test fun sleepHeartActivityReserveRoomBelowActiveBannersAndKeepHeadingOnTheSkyAndNumberAtTheFoot() {
        val demo = demo()
        rule.mainClock.autoAdvance = false
        rule.setContent { HeartlineTheme(theme) { AppRoot(demo) } }

        val targets = listOf(
            Triple(Tab.SLEEP, "sleep-hero-art", "sleep-hero-heading"),
            Triple(Tab.HEART, "heart-hero-art", "heart-hero-heading"),
            Triple(Tab.ACTIVITY, "activity-hero-art", "activity-hero-heading"),
        )

        targets.forEach { (tab, artTag, headingTag) ->
            demo.hrvCheck.value = null
            demo.captureRun.value = null
            rule.onNodeWithTag("tab-${tab.name}").performSemanticsAction(SemanticsActions.OnClick)
            settle()

            val rootBounds = rule.onRoot().fetchSemanticsNode().boundsInRoot
            val hasArt = rule.onAllNodesWithTag(artTag).fetchSemanticsNodes().isNotEmpty()
            if (hasArt) {
                rule.onNodeWithTag(artTag).assertIsDisplayed()
                val artBounds = rule.onNodeWithTag(artTag).fetchSemanticsNode().boundsInRoot
                val headingBounds = rule.onNodeWithTag(headingTag).fetchSemanticsNode().boundsInRoot
                assertTrue("Expected $artTag to span full width (${artBounds.width} vs ${rootBounds.width})", abs(artBounds.width - rootBounds.width) < 1f)
                assertTrue("Expected $artTag top (${artBounds.top}) at root top (${rootBounds.top})", artBounds.top <= rootBounds.top + 1f)
                assertHeadingAboveNumber(tab, headingBounds, artBounds)
            }

            demo.hrvCheck.value = HrvCheckUi(night = false, startedAt = System.currentTimeMillis() / 1000 - 25, seconds = 120, attempt = 0)
            settleAndShot("hero-${tab.name.lowercase()}-hrv-banner")
            val hrvBounds = rule.onNodeWithTag("hrv-check-banner").fetchSemanticsNode().boundsInRoot
            val headingWithHrv = rule.onNodeWithTag(headingTag).fetchSemanticsNode().boundsInRoot
            assertTrue("Expected $headingTag top (${headingWithHrv.top}) >= HRV banner bottom (${hrvBounds.bottom})", headingWithHrv.top >= hrvBounds.bottom)
            if (hasArt) {
                val artWithHrv = rule.onNodeWithTag(artTag).fetchSemanticsNode().boundsInRoot
                assertTrue("Expected $artTag top (${artWithHrv.top}) at root top (${rootBounds.top})", artWithHrv.top <= rootBounds.top + 1f)
                assertTrue("Expected $artTag ($artWithHrv) to intersect HRV banner ($hrvBounds)", artWithHrv.overlaps(hrvBounds))
                assertHeadingAboveNumber(tab, headingWithHrv, artWithHrv)
            }

            demo.hrvCheck.value = null
            demo.captureRun.value = CaptureRunUi(label = "Run", startedAt = System.currentTimeMillis() / 1000 - 65, plannedS = 1800, hr = 132, seconds = 65, samples = 1300)
            settle()
            val captureBounds = rule.onNodeWithTag("capture-banner").fetchSemanticsNode().boundsInRoot
            val headingWithCapture = rule.onNodeWithTag(headingTag).fetchSemanticsNode().boundsInRoot
            assertTrue("Expected $headingTag top (${headingWithCapture.top}) >= capture banner bottom (${captureBounds.bottom})", headingWithCapture.top >= captureBounds.bottom)
            if (hasArt) {
                val artWithCapture = rule.onNodeWithTag(artTag).fetchSemanticsNode().boundsInRoot
                assertTrue("Expected $artTag top (${artWithCapture.top}) at root top (${rootBounds.top})", artWithCapture.top <= rootBounds.top + 1f)
                assertTrue("Expected $artTag ($artWithCapture) to intersect capture banner ($captureBounds)", artWithCapture.overlaps(captureBounds))
                assertHeadingAboveNumber(tab, headingWithCapture, artWithCapture)
            }
        }
    }
}
