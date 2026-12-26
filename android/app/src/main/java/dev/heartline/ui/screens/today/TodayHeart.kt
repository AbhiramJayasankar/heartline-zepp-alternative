package dev.heartline.ui.screens.today

import dev.heartline.ui.components.charts.BeatsPlot
import dev.heartline.ui.components.charts.LiveCheckPanel
import dev.heartline.ui.components.charts.PoincarePlot
import dev.heartline.ui.components.charts.Tachogram
import dev.heartline.ui.components.charts.label
import dev.heartline.ui.components.charts.of
import dev.heartline.ui.components.scenes.HeroNumber
import dev.heartline.ui.screens.Fold
import dev.heartline.ui.screens.FoldGroup
import dev.heartline.ui.screens.FoldLine
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.Gutter
import dev.heartline.ui.screens.Screen
import dev.heartline.ui.screens.activity.ConfirmDelete
import dev.heartline.ui.screens.activity.StatGrid
import dev.heartline.ui.screens.activity.WhoseSection
import dev.heartline.ui.screens.dateTimeOf
import dev.heartline.ui.screens.heart.CheckExplained
import dev.heartline.ui.screens.heart.CheckGlance
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.health.FriendMark
import dev.heartline.app.HeartlineController
import dev.heartline.app.RhythmStatus
import dev.heartline.app.SessionUi
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.raised
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
fun rhythmColor(r: RhythmStatus): Color = when (r) {
    RhythmStatus.REGULAR -> HL.colors.ok
    RhythmStatus.IRREGULAR -> HL.colors.warn
    RhythmStatus.POSSIBLE_AF -> HL.colors.pulse
    RhythmStatus.INSUFFICIENT -> HL.colors.gridMajor
}

fun rhythmText(r: RhythmStatus) = when (r) {
    RhythmStatus.REGULAR -> "Regular rhythm"
    RhythmStatus.IRREGULAR -> "Irregular rhythm"
    RhythmStatus.POSSIBLE_AF -> "Signs of possible AFib"
    RhythmStatus.INSUFFICIENT -> "Not enough clean signal"
}

const val DISCLAIMER = "A wellness estimate from your wrist pulse, not a medical diagnosis. If you have symptoms, see a doctor."

@Composable
fun CheckRunScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val run by controller.checkRun.collectAsStateWithLifecycle()
    val live by controller.liveCheck.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(250); now = System.currentTimeMillis() } }
    val r = run
    LaunchedEffect(r?.result) { r?.result?.let { nav.replace(Route.CheckResult(it.id)) } }
    // Milliseconds as Long: a Float of epoch seconds only keeps ~7 digits and would round away the countdown.
    val elapsed = if (r == null) 0f else ((now - r.startedAt * 1000) / 1000f).coerceAtLeast(0f)
    val left = if (r == null) 0 else (r.seconds - elapsed).toInt().coerceAtLeast(0)
    val progress by animateFloatAsState(if (r == null) 0f else (elapsed / r.seconds).coerceIn(0f, 1f), tween(250), label = "progress")

    Column(Modifier.fillMaxSize().background(HL.colors.paper).statusBarsPadding().verticalScroll(rememberScrollState()).padding(Gutter)) {
        Text("Heart check", style = HL.type.title, color = c.ink)
        Gap(6)
        MutedText(if (r?.analysing == true) "Finding every beat…" else "Rest your arm, breathe normally and keep still.")
        Gap(30)
        Text(if (r?.analysing == true) "…" else "$left", style = HL.type.hero, color = c.ink)
        Text(if (r?.analysing == true) "analysing" else "seconds left", style = HL.type.label, color = c.inkSoft)
        Gap(20)
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(c.gridMinor)) {
            Box(Modifier.fillMaxWidth(progress).height(6.dp).background(c.pulse))
        }
        Gap(24)
        LiveCheckPanel(live)
        Gap(8)
        MutedText("The light reflected from your wrist, filtered so each heartbeat is one upward wave. Smooth, even waves mean a clean reading.")
        r?.error?.let { Gap(12); Text(it, style = HL.type.body, color = c.pulse) }
        Gap(14)
        if (r != null && r.result == null && r.error == null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Hide", { nav.pop() }, Modifier.weight(1f), style = ButtonStyle.QUIET)
                PillButton("Cancel", { controller.cancelCheck(); nav.pop() }, Modifier.weight(1f), style = ButtonStyle.QUIET)
            }
        } else {
            PillButton("Cancel", { controller.cancelCheck(); nav.pop() }, Modifier.fillMaxWidth(), style = ButtonStyle.QUIET)
        }
        Gap(22)
        Text("What's happening", style = HL.type.bodyStrong, color = c.ink)
        Gap(4)
        MutedText("The watch's green LED shines into your wrist and measures how much light comes back. Blood absorbs green light, so each heartbeat " +
            "shows as a dip. Heartline records this raw signal plus the accelerometer, then finds every beat and times the gaps between them to the millisecond.")
        Gap(10)
        Text("For the best reading", style = HL.type.bodyStrong, color = c.ink)
        Gap(4)
        MutedText("Sit with your forearm resting on a table, palm down, hand relaxed. Strap a notch tighter than usual, about a finger above the wrist bone. " +
            "Breathe normally rather than slowly, don't talk, and keep the same routine each day: soon after waking is best for comparing days.")
        Gap(10)
        Text("Afterwards you'll see", style = HL.type.bodyStrong, color = c.ink)
        Gap(4)
        MutedText("Heart rate, HRV (RMSSD, SDNN, pNN50), stress index, breathing rate, rhythm regularity and extra beats, each explained with your own range and what is worth a look.")
        Gap(24)
    }
}

@Composable
fun CheckResultScreen(controller: HeartlineController, id: String, nav: Navigator) {
    val c = HL.colors
    val session by produceState<SessionUi?>(null, id) {
        value = controller.checkRun.value?.result?.takeIf { it.id == id } ?: controller.checkDetail(id)
    }
    // Earlier checks for "your range": the last 15 besides this one.
    val checks by controller.checks.collectAsStateWithLifecycle()
    // A friend's check stands alone: your range, resting heart rate and age don't describe them.
    val friend = checks.firstOrNull { it.id == id }?.friend == true
    var confirm by remember { mutableStateOf(false) }
    val history by produceState(emptyList<SessionUi>(), id, checks.size, friend) {
        value = if (friend) emptyList() else checks.filter { it.id != id && !it.friend && it.rhythm != RhythmStatus.INSUFFICIENT }
            .sortedByDescending { it.start }.take(15).mapNotNull { controller.checkDetail(it.id) }
    }
    val todayUi by controller.today.collectAsStateWithLifecycle()
    val trendsUi by controller.trends.collectAsStateWithLifecycle()
    val prefs by controller.prefs.collectAsStateWithLifecycle()
    // Checks are taken awake and still, so they are compared with the awake resting rate (the sleeping one as a fallback).
    val resting = if (friend) null else todayUi?.awakeRestingHr?.toDouble() ?: trendsUi?.series?.firstOrNull { it.key == "awake_rhr" }?.baseline
        ?: todayUi?.restingHr?.toDouble() ?: trendsUi?.series?.firstOrNull { it.key == "rhr" }?.let { s -> s.baseline ?: s.points.lastOrNull { it.value != null }?.value }
    Screen("Heart check", onBack = { nav.pop() }, foot = session?.let { x -> {
        HeroNumber(AnnotatedString(x.rmssd?.roundToInt()?.toString() ?: "–"), "ms HRV", Modifier.semantics(mergeDescendants = true) {})
        Gap(8)
        Text("${dateTimeOf(x.start)}, ${x.durationS.toInt()} s", style = HL.type.lead, color = c.inkSoft)
    } }) {
        val s = session ?: run { MutedText("Loading…"); return@Screen }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.raised)) {
            Column(Modifier.padding(16.dp)) {
                AreaLabel("Rhythm", rhythmColor(s.rhythm))
                Text(rhythmText(s.rhythm), style = HL.type.section.copy(fontSize = 28.sp), color = if (s.rhythm == RhythmStatus.POSSIBLE_AF) c.pulse else c.ink)
                Gap(4)
                // Never shortened: what a rhythm result means, and that it is not a diagnosis, has to be read whole.
                Text((s.notes.filterNot { it.contains("diagnosis") } + DISCLAIMER).joinToString(" "), style = HL.type.small, color = c.inkSoft)
            }
        }
        if (friend) { Gap(10); Note("A friend's check, so it is read on its own: nothing here is compared with your range or resting heart rate.") }
        CheckGlance(s, history, resting, friend)
        Gap(20)
        val grid = listOf(
            Triple("HRV (RMSSD)", fmtInt(s.rmssd?.roundToInt()), "ms"), Triple("Heart rate", fmtInt(s.hr?.roundToInt()), "bpm"),
            Triple("SDNN", fmtInt(s.sdnn?.roundToInt()), "ms"), Triple("pNN50", fmtInt(s.pnn50?.let { (if (it <= 1) it * 100 else it).roundToInt() }), "%"),
            Triple("Stress index", fmtInt(s.stressIndex?.roundToInt()), null), Triple("Breathing", fmtOne(s.respiratoryRate), "/min"),
            Triple("LF/HF", s.lfHf?.let { "%.2f".format(it) } ?: "–", null), Triple("Extra beats", s.ectopic.toString(), null),
            Triple("Signal", fmtInt((s.signalQuality * 100).roundToInt()), "%"),
        )
        StatGrid(grid)
        Gap(16)
        FoldGroup {
        Fold("Beat-to-beat intervals") {
            Tachogram(s.rr)
            Gap(6)
            MutedText("Each dot is the gap before one beat. The gaps lengthen as you breathe out and shorten as you breathe in; that gentle wave is healthy. Red dots are extra beats; hollow ones are gaps Heartline set aside (a missed beat or movement), pinned to the edge if they fall off the scale.")
        }
        FoldLine()
        Fold("Poincaré plot") {
            PoincarePlot(s.rr)
            Gap(6)
            MutedText("Each dot pairs one gap between beats with the next. A tight cigar along the dashed diagonal is a steady rhythm; its length shows how much your heart rate swings with breathing, its width the beat-to-beat changes (RMSSD). A scattered cloud means an irregular rhythm. Hollow dots involve a set-aside gap.")
        }
        FoldLine()
        Fold("Detected beats") {
            BeatsPlot(s.ppgPreview, s.previewFs, s.beatTimes, beatGood = s.beatGood)
            Gap(6)
            MutedText("The raw light signal from the watch's green LED, filtered. Each dot is a beat Heartline found; smooth, even waves mean a good fit and a still arm.")
        }
        }
        CheckExplained(s, history, resting, if (friend) null else prefs.profile.age, nav, friend)
        WhoseSection("check", friend, { controller.setFriend(FriendMark.Kind.CHECK, id, s.start, s.start + s.durationS.toLong() + 1, it) },
            "Delete this check", { confirm = true })
        if (confirm) ConfirmDelete("Delete this heart check?", "Taken ${dateTimeOf(s.start)}. Its recording and results are removed from this phone. This can't be undone.",
            onDelete = { confirm = false; controller.deleteCheck(id); nav.pop() }, onDismiss = { confirm = false })
    }
}
