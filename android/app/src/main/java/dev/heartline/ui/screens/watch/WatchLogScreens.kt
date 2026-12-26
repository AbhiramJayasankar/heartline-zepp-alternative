package dev.heartline.ui.screens.watch

import dev.heartline.ui.components.charts.ChartLine
import dev.heartline.ui.components.charts.ChartSpan
import dev.heartline.ui.components.charts.CountBars
import dev.heartline.ui.components.charts.DayDial
import dev.heartline.ui.components.charts.HourBars
import dev.heartline.ui.components.charts.InteractiveChart
import dev.heartline.ui.components.charts.MomentRows
import dev.heartline.ui.components.charts.TouchFace
import dev.heartline.ui.components.charts.ValueRow
import dev.heartline.ui.components.charts.WeekHeat
import dev.heartline.ui.components.charts.of
import dev.heartline.ui.components.scenes.DayChip
import dev.heartline.ui.components.scenes.HeroNumber
import dev.heartline.ui.screens.Fold
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.Screen
import dev.heartline.ui.screens.agoOf
import dev.heartline.ui.screens.dayLabel
import dev.heartline.ui.screens.timeOf
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.BreathingDipUi
import dev.heartline.app.DayPoint
import dev.heartline.app.HeartlineController
import dev.heartline.app.watch.HrvDayUi
import dev.heartline.app.watch.NoteUi
import dev.heartline.app.watch.PersonUi
import dev.heartline.app.SeriesPoint
import dev.heartline.app.watch.WatchLogReader
import dev.heartline.ui.Navigator
import dev.heartline.ui.components.*
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.HL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Hours from midnight, for the dials. */
private fun hourOf(t: Double, dayStart: Double) = (t - dayStart) / 3600

// ---------------------------------------------------------------- Screen

/** How often the watch's screen lights, when, for how long and why. */
@Composable
fun ScreenUseScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    var days by rememberSaveable { mutableIntStateOf(30) }
    val page = rememberLog(controller.watchLog, days) { screen(days) }
    val today = remember { LocalDate.now() }
    var epochDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    val date = LocalDate.ofEpochDay(epochDay)
    val wakes = rememberLog(controller.watchLog, epochDay) { date to screenDay(date) }?.takeIf { it.first == date }?.second
    Screen("Screen", onBack = { nav.pop() }) {
        val p = page
        if (p == null) { MutedText("Counting wake-ups…"); return@Screen }
        if (p.days.isEmpty()) { MutedText("Nothing yet. The watch hands over its list of screen wake-ups with each sync."); return@Screen }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { DayDial(p.quarters, emptyList(), fmtInt(p.typical), "wake-ups a day", c.warn) }
        Gap(12)
        Segmented(listOf(7 to "7 days", 30 to "30 days", 400 to "All"), days, { days = it })
        Gap(12)
        Card {
            FactGrid(listOfNotNull(FactItem("Lit a day", paddedHoursMinutes(p.typicalLitMin)), p.everyMin?.let { FactItem("While awake", "%.1f".format(it), "min", note = "between wake-ups") }, FactItem("In all", fmtInt(p.total))))
            Gap(8); MutedText("It counts every time the screen lights: a raised wrist, a touch, the button, a call or a reminder. The watch can't tell a look from an arm moving. The always-on face isn't counted.")
        }
        Heading("Each day")
        Card(padding = 14.dp) {
            val shown = p.days.takeLast(60)
            DayBars(shown.map { DayPoint(it.date, it.count.toDouble()) }, c.warn, unit = "wake-ups")
        }
        Heading("One day")
        DateStepper(dayLabel(date), date.format(fullMonthDayEn), { epochDay-- }, { epochDay++ }, date < today)
        Gap(12)
        val w = wakes
        if (w == null) MutedText("Loading…") else if (w.isEmpty()) MutedText("No wake-ups noted this day.") else {
            val start = date.atStartOfDay(ZoneId.systemDefault()).toEpochSecond().toDouble()
            val sleeping = remember(w) { val s = w.filter { it.asleep }.map { hourOf(it.t, start) }; val out = ArrayList<Pair<Double, Double>>()
                s.forEach { h -> val l = out.lastOrNull(); if (l != null && h - l.second < 2) out[out.lastIndex] = l.first to h else out += h to h }; out.filter { it.second - it.first > 0.5 } }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { DayDial(emptyList(), w.map { hourOf(it.t, start) to it.seconds }, fmtInt(w.size), "wake-ups", c.warn, asleep = sleeping) }
            Gap(8); MutedText("One line for each time it lit, longer lines for longer. " + (if (sleeping.isNotEmpty()) "The arc is when you slept. " else "") + "First at ${epochClock(w.first().t)}, last at ${epochClock(w.last().t)}.")
            Gap(10)
            Fold("Every wake-up", status = fmtInt(w.size)) {
                w.asReversed().take(150).forEach { x -> Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Text(epochClock(x.t, seconds = true), style = HL.type.rowTitle, color = c.ink, modifier = Modifier.weight(0.9f))
                    Text("${x.seconds} s", style = HL.type.bodySmall, color = c.ink, modifier = Modifier.weight(0.6f)); Text(listOfNotNull(x.off, if (x.asleep) "asleep" else null).joinToString(", "), style = HL.type.small, color = c.inkSoft, modifier = Modifier.weight(1.5f)) } }
                if (w.size > 150) MutedText("The latest 150 of ${w.size}.")
            }
        }
        Heading("Through the week")
        Card(padding = 14.dp) { WeekHeat(p.week, c.warn, "wake-ups") }
        Heading("How long it stays lit")
        Card { CountBars(p.lengths.map { Triple(it.label, it.count, null) }, c.warn) }
        Heading("What lights it")
        Card { CountBars(p.bys.filter { it.count > 0 }.map { Triple(it.label, it.count, null) }, c.warn); if (p.bys.sumOf { it.count } < p.total) { Gap(4); MutedText("The watch didn't say for the other ${fmtInt(p.total - p.bys.sumOf { it.count })}.") } }
        Heading("Why it goes off")
        Card { CountBars(p.offs.map { Triple(it.label, it.count, null) }, c.warn) }
        Heading("Records")
        Card { p.records.forEachIndexed { i, r -> if (i > 0) HorizontalDivider(color = c.line)
            ValueRow(r.label, r.note, if (r.label.startsWith("Longest")) hoursText(r.count / 3600.0).let { if (r.count < 60) "${r.count} s" else it } else fmtInt(r.count)) } }
        if (p.perNight != null || p.morningWithin5 != null || p.perWorkoutHour.isNotEmpty()) {
            Heading("Asleep, waking up and working out")
            Card {
                p.perNight?.let { ValueRow("While you sleep", "Mostly your arm turning over", "$it", "a night") }
                p.morningWithin5?.let { HorizontalDivider(color = c.line); ValueRow("Within 5 minutes of waking up", null, "$it%", "of mornings") }
                p.perWorkoutHour.forEach { HorizontalDivider(color = c.line); ValueRow(it.label, it.note, "${it.count}", "an hour") }
            }
        }
        Gap(28)
    }
}

// ---------------------------------------------------------------- Diary

/** The watch's own diary: touches, movements, pages, sleep decisions, HRV, for any day it was saved. */
@Composable
fun DiaryScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors; val scope = rememberCoroutineScope()
    val status by controller.watchLog.diary.collectAsStateWithLifecycle()
    val today = remember { LocalDate.now() }
    var epochDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var all by rememberSaveable { mutableStateOf(false) }
    val date = LocalDate.ofEpochDay(epochDay)
    val loaded = rememberLog(controller.watchLog, epochDay) { diaryDay(date) }
    val everyTouch = rememberLog(controller.watchLog, all) { if (all) touches() else null }
    Screen("Watch diary", onBack = { nav.pop() }, trailing = {
        DayChip(if (date == today) "Today" else if (date == today.minusDays(1)) "Yesterday" else date.format(weekdayDateEn), date.format(fullMonthDayEn), { epochDay-- }, { epochDay++ }, date < today)
    }) {
        val d = loaded?.takeIf { it.date == date }
        // ---- Touches ----
        val shown = if (all) everyTouch.orEmpty() else d?.touches.orEmpty()
        val replay = remember { Animatable(0f) }; var playing by remember { mutableStateOf(false) }
        val start = date.atStartOfDay(ZoneId.systemDefault()).toEpochSecond().toDouble()
        val until = if (playing && shown.isNotEmpty()) (shown.first().t - 600).let { it + (shown.last().t + 3000 - it) * replay.value } else null
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TouchFace(shown, c.oxygen, until = until) }
        Gap(10)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(until?.let { epochClock(it) } ?: "${fmtInt(shown.size)} touches", style = HL.type.section, color = c.ink)
                MutedText(if (all) "Everywhere you have touched the watch" else "Where you touched the watch")
            }
            if (!all && shown.size > 1) PillButton(if (playing) "Playing" else "Play the day", { if (!playing) scope.launch { playing = true; replay.snapTo(0f); replay.animateTo(1f, tween(9000, easing = LinearEasing)); playing = false } }, style = ButtonStyle.QUIET)
        }
        Gap(10)
        Segmented(listOf(false to "This day", true to "All days"), all, { all = it })
        Gap(12)
        if (d == null) { MutedText("Loading…"); return@Screen }
        if (d.covered.isEmpty()) Note("Nothing was saved for this day. The watch keeps only its last 4 to 9 hours, and Heartline has saved it since ${today.minusDays((d.savedDays - 1).coerceAtLeast(0).toLong()).format(fullMonthDayEn)}.")
        else {
            Heading("Movements")
            Card(padding = 14.dp) {
                MomentRows(listOf(Triple("Touches", d.touches.map { it.t }, c.oxygen), Triple("Wrist raised", d.raises, c.ok), Triple("Wrist lowered", d.lowers, c.ok), Triple("Wrist flipped", d.flips, c.sleepRem),
                    Triple("Covered with a palm", d.palms, c.warn), Triple("Buzzed", d.buzzes, c.pulse), Triple("Button", d.buttons, c.ink)).filter { it.second.isNotEmpty() }, d.dayStart, d.covered.map { it.from to it.to })
                Gap(4); MutedText("The filled stretch of each line is the time the saved diary covers.")
            }
            if (d.wakes.isNotEmpty()) { Heading("What lit the screen"); Card { CountBars(d.wakes.map { Triple(it.first, it.second, null) }, c.warn) } }
            if (d.asleep.size > 5) {
                Heading("Did it think you were asleep?")
                Card(padding = 14.dp) {
                    InteractiveChart(listOf(ChartLine(d.asleep, c.sleepDeep, "Chance asleep", "%", width = 1.6.dp, fill = true, gap = 300.0)), d.dayStart, d.dayStart + 86_400, height = 140.dp, yMin = 0.0, yMax = 100.0, idleHint = null,
                        spans = d.sleepSpans.map { ChartSpan(it.from, it.to, c.sleepLight.copy(alpha = 0.18f), it.label) }, title = "Chance of being asleep")
                    Gap(4); MutedText(if (d.sleepSpans.isEmpty()) "Every minute the watch works out how likely it is that you are asleep. It never decided that you were."
                        else "Every minute the watch works out how likely it is that you are asleep. It decided you were from " + d.sleepSpans.takeLast(4).joinToString(", ") { "${epochClock(it.from)} to ${epochClock(it.to)}" } + ".")
                }
            }
            if (d.hrv.isNotEmpty() || d.restingHr != null) {
                Heading("Heart, in its own words")
                Card(padding = 14.dp) {
                    FactGrid(listOfNotNull(d.restingHr?.let { FactItem("Resting pulse", "$it", "bpm") }, d.hrv.takeIf { it.isNotEmpty() }?.let { l -> FactItem("HRV readings", "${l.size}", null, note = "middle ${l.map { it.v }.sorted()[l.size / 2].roundToInt()} ms") },
                        d.breathing.takeIf { it.isNotEmpty() }?.let { l -> FactItem("Breathing asleep", "%.0f".format(l.map { it.v }.average()), "/min") }))
                    if (d.hrv.size > 2) { Gap(12); InteractiveChart(listOf(ChartLine(d.hrv, c.pulse, "HRV", "ms", gap = 2400.0, spacing = 900.0)), d.dayStart, d.dayStart + 86_400, height = 130.dp, idleHint = null, title = "HRV as the watch wrote it down") }
                    if (d.rhythmChecks > 0) { Gap(6); MutedText("It ran its irregular heartbeat check ${d.rhythmChecks} times. The diary shows that it ran and not what it found.") }
                }
            }
            if (d.pages.isNotEmpty()) {
                Heading("Pages opened")
                Card {
                    val named = d.pages.filter { !it.label.startsWith("Page ") }
                    CountBars(d.pages.groupingBy { if (it.label.startsWith("Page ")) "A page with no known name" else it.label }.eachCount().toList().sortedByDescending { it.second }.map { Triple(it.first, it.second, null) }, c.oxygen)
                    if (named.isEmpty()) MutedText("The watch writes pages down by number.")
                }
                Gap(10)
                Fold("In order", status = "${d.pages.size}") { d.pages.asReversed().take(80).forEach { ValueRow(it.label, null, epochClock(it.t)) } }
            }
            if (d.totals.isNotEmpty()) {
                val t = d.totals; val up = t["up"] ?: 0
                Heading("Since it last started")
                Card {
                    fun share(k: String) = t[k]?.takeIf { up > 0 }?.let { "${100 * it / up}" }
                    FactGrid(listOfNotNull(FactItem("Running for", hoursText(up / 3600.0)), share("sensor")?.let { FactItem("Heart sensor on", it, "%") }, share("linked")?.let { FactItem("Connected", it, "%") },
                        share("chip")?.let { FactItem("Main chip awake", it, "%") }, t["buzz"]?.let { FactItem("Buzzing", "${it / 60}", "min") }, t["wrist"]?.let { FactItem("Lit by hand", fmtInt(it)) }))
                    d.totalsAt?.let { Gap(8); MutedText("Counted by the watch itself, as of ${epochClock(it)}.") }
                }
            }
        }
        Heading("Saving it")
        Card {
            Text(when { status.running -> status.message ?: "Reading the watch's diary"; status.lastAt != null -> "Saved ${agoOf(status.lastAt!!)}"; else -> "Not saved yet" }, style = HL.type.bodyStrong, color = c.ink)
            Gap(4)
            MutedText((status.message?.takeIf { status.failed }?.let { "$it. " }.orEmpty()) + (status.nextAt?.takeIf { !status.running && it > System.currentTimeMillis() / 1000 }?.let { "Next at about ${timeOf(it)}. " }.orEmpty()) +
                "The watch writes over its diary after 4 to 9 hours, and reading it empties it, so Heartline saves it before it fills: about every 3 to 4 hours, and sooner on a busy day.")
            Gap(10)
            PillButton(if (status.running) "Saving…" else "Save now", { scope.launch { runCatching { controller.watchLog.saveDiary() } } }, style = ButtonStyle.QUIET, enabled = !status.running)
            Gap(10)
            MutedText("${d.copies} saved so far, ${"%.1f".format(d.copyBytes / 1e6)} MB on this phone. The diary also holds the text of your notifications; Heartline keeps only the numbers and deletes the rest.")
        }
        Gap(28)
    }
}

// ---------------------------------------------------------------- Notifications

/** Who wrote, what they said, when it buzzes most. */
@Composable
fun WhoWroteScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    var days by rememberSaveable { mutableIntStateOf(30) }
    var person by rememberSaveable { mutableStateOf<String?>(null) }
    var more by rememberSaveable { mutableIntStateOf(40) }
    val page = rememberLog(controller.watchLog, days) { notes(days) }
    Screen("Who buzzes your wrist", onBack = { nav.pop() }) {
        val p = page
        if (p == null) { MutedText("Counting…"); return@Screen }
        if (p.total == 0) { MutedText("No notifications sent to the watch yet."); return@Screen }
        HeroNumber(AnnotatedString(fmtInt(p.total)), "messages", Modifier.semantics(mergeDescendants = true) {})
        Gap(12)
        Segmented(listOf(1 to "Today", 7 to "7 days", 30 to "30 days", 400 to "All"), days, { days = it; more = 40 })
        Heading("Who")
        Card {
            val rows = @Composable { l: List<PersonUi> -> CountBars(l.map { Triple(it.name, it.count, null) }, c.pulse, person) { n -> person = if (person == n) null else n; more = 40 } }
            rows(p.people.take(8))
            if (p.people.size > 8) { Gap(8); Fold("Everyone else", status = "${p.people.size - 8}") { rows(p.people.drop(8).take(60)) } }
            Gap(4); MutedText("Tap someone to see only their messages below. A person counts once however many groups they write in.")
        }
        Heading("When")
        Card(padding = 14.dp) { HourBars(p.byHour.map { it.toDouble() }, c.pulse, { "%,.0f".format(it) }) }
        if (p.perDay.size > 1) { Gap(10); Card(padding = 14.dp) { DayBars(p.perDay.takeLast(60), c.pulse, unit = "sent") } }

        Heading(person?.let { "From $it" } ?: "Messages", action = if (person != null) "Show all" else null, onAction = { person = null })
        val feed = remember(p, person) { p.feed.filter { person == null || WatchLogReader.person(it.from) == person } }
        Card { Feed(feed.take(more)); if (feed.size > more) { Gap(8); PillButton("Show more", { more += 80 }, style = ButtonStyle.QUIET) }
            if (feed.none { it.text != null }) { Gap(6); MutedText("What they said is kept from today on. Before that, Heartline only noted who it was from.") } }
        Gap(8); MutedText("Messages stay on this phone. Their text is deleted after 30 days; who and when is kept.")

        Heading("On the watch")
        Card {
            FactGrid(listOf(FactItem("Arrived", fmtInt(p.arrived)), FactItem("Shown", fmtInt(p.shown)))); Gap(8)
            MutedText("When several arrive together the watch shows only the first by itself. The others wait in its list.")
            if (p.apps.isNotEmpty()) { Gap(10); CountBars(p.apps.take(8).map { Triple(it.label, it.count, null) }, c.pulse) }
        }
        Gap(28)
    }
}

@Composable
private fun Feed(feed: List<NoteUi>) {
    val c = HL.colors; var last: LocalDate? = null
    feed.forEach { n ->
        val d = Instant.ofEpochSecond(n.t.toLong()).atZone(ZoneId.systemDefault()).toLocalDate()
        if (d != last) { if (last != null) Gap(8); Text(dayLabel(d), style = HL.type.label, color = c.inkSoft, modifier = Modifier.padding(vertical = 4.dp)); last = d }
        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(n.from, style = HL.type.rowTitle, color = c.ink)
                if (n.text != null) Text(n.text, style = HL.type.bodySmall, color = c.ink, maxLines = 6, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End) { Text(epochClock(n.t), style = HL.type.small, color = c.inkSoft); if (n.app.isNotBlank()) Text(n.app, style = HL.type.caption, color = c.inkSoft) }
        }
    }
}

// ---------------------------------------------------------------- Numbers

/** Totals and records from everything the watch has counted. */
@Composable
fun NumbersScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val n = rememberLog(controller.watchLog) { numbers() }
    Screen("Numbers", onBack = { nav.pop() }) {
        if (n == null) { MutedText("Adding everything up…"); return@Screen }
        HeroNumber(AnnotatedString("%.1f".format(n.beatsTotal / 1e6)), "million beats", Modifier.semantics(mergeDescendants = true) {})
        Gap(6); MutedText("Your heartbeats in the minutes the watch measured, since Heartline started.")
        Heading("Heart")
        Card {
            n.beatsDay?.let { ValueRow("Beats on a usual day", null, fmtInt(it)) }
            n.hrLow?.let { HorizontalDivider(color = c.line); ValueRow("Slowest pulse", whenOf(it.at), "${it.value}", "bpm") }
            n.hrHigh?.let { HorizontalDivider(color = c.line); ValueRow("Fastest pulse", whenOf(it.at), "${it.value}", "bpm") }
        }
        Heading("Steps")
        Card {
            ValueRow("In all", null, "%,d".format(n.stepsTotal))
            n.stepsBest?.let { HorizontalDivider(color = c.line); ValueRow("Best day", Instant.ofEpochSecond(it.at.toLong()).atZone(ZoneId.systemDefault()).toLocalDate().format(fullMonthDayEn), fmtInt(it.value)) }
            n.stepsMinute?.let { HorizontalDivider(color = c.line); ValueRow("Most in one minute", whenOf(it.at), "${it.value}") }
        }
        if (n.alexa > 0) {
            Heading("Alexa")
            Card(padding = 14.dp) {
                FactGrid(listOf(FactItem("Opened", fmtInt(n.alexa)), FactItem("Answered", fmtInt(n.alexaAnswered)), FactItem("Errors", fmtInt(n.alexaErrors))))
                Gap(10); HourBars(n.alexaByHour.map { it.toDouble() }, c.pulse, { "%.0f times".format(it) }, height = 90.dp)
            }
        }
        Heading("Everything else")
        Card { n.counts.filter { it.count > 0 }.forEachIndexed { i, x -> if (i > 0) HorizontalDivider(color = c.line); ValueRow(x.label, x.note, fmtInt(x.count)) }
            if (n.restarts.isNotEmpty()) { HorizontalDivider(color = c.line); ValueRow("Watch restarts", "Last on ${whenOf(n.restarts.last().t)}: ${n.restarts.last().label}", "${n.restarts.size}", n.restarts.count { it.label == "its software crashed" }.takeIf { it > 0 }?.let { "$it crashes" }) } }
        n.since?.let { Gap(8); MutedText("The watch's own counts go back to ${whenOf(it)}.") }
        Gap(28)
    }
}

// ---------------------------------------------------------------- Cards on the health pages

/** HRV from Heartline's checks and the watch's own readings as one line, on the Heart page. */
@Composable
internal fun AllDayHrvCard(controller: HeartlineController, date: LocalDate) {
    val c = HL.colors
    val d: HrvDayUi = rememberLog(controller.watchLog, date) { hrvDay(date) }?.takeIf { it.date == date } ?: return
    if (d.own.isEmpty() && d.filled.isEmpty()) return
    Card(padding = 14.dp) {
        Text("HRV, the whole day", style = HL.type.bodyStrong, color = c.ink)
        Gap(10)
        FactGrid(listOf(FactItem("Asleep", d.asleep?.roundToInt()?.toString() ?: "–", "ms"), FactItem("Awake", d.awake?.roundToInt()?.toString() ?: "–", "ms"), FactItem("Awake hours", "${d.hoursCovered}", null, note = "${d.ownHours} from checks alone")))
        Gap(12)
        InteractiveChart(listOf(ChartLine(d.filled, c.oxygen, "Watch", "ms", width = 1.8.dp, gap = 3600.0, spacing = 1200.0), ChartLine(d.own, c.pulse, "Check", "ms", width = 1.8.dp, gap = 1200.0, spacing = 900.0)),
            d.dayStart, d.dayStart + 86_400, height = 170.dp, title = "HRV, the whole day",
            summary = { Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { AreaLabel("Heartline's checks", c.pulse); AreaLabel("The watch, between them", c.oxygen) } })
        Gap(6)
        MutedText("The watch measures HRV about every 5 minutes and keeps only a stress score. Heartline turns that back into HRV and uses it wherever it has no check of its own" +
            if (d.pairs >= 20) ", at the level learnt from ${fmtInt(d.pairs)} moments both measured." else ".")
        Details("How far to trust it", key = "hrv-trust") {
            MutedText("One of the watch's readings is usually within 12% of a check while you sleep and 20% while you're awake, so look at an hour or a night and not at a single point. Overnight HRV, which readiness uses, now counts every reading of both.")
        }
    }
}

/** The watch's own body temperature estimates, on the Body page. */
@Composable
internal fun BodyTemperatureCard(points: List<SeriesPoint>, dayStart: Long) {
    val c = HL.colors
    if (points.isEmpty()) return
    Card(padding = 14.dp) {
        Text("Body temperature", style = HL.type.bodyStrong, color = c.ink); Gap(8)
        if (points.size >= 3) InteractiveChart(listOf(ChartLine(points, c.oxygen, "Body", "°C", gap = 43_200.0, spacing = 21_600.0, format = { "%.2f".format(it) })), dayStart.toDouble(), dayStart + 86_400.0, height = 110.dp, idleHint = null, title = "Body temperature")
        else FactGrid(points.map { FactItem(epochClock(it.t), "%.1f".format(it.v), "°C") })
        Gap(6); MutedText("The watch works this out from your skin a couple of times a day, when it chooses. It can show a trend; it can't check for a fever.")
    }
}

/** Falls in blood oxygen during the night, each second by second, on the Sleep page. */
@Composable
internal fun DipsCard(dips: List<BreathingDipUi>) {
    val c = HL.colors
    if (dips.isEmpty()) return
    var i by rememberSaveable(dips.first().start) { mutableIntStateOf(dips.indices.maxBy { dips[it].drop }) }
    val d = dips[i.coerceIn(dips.indices)]
    Card(padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) { Text("Oxygen dips", style = HL.type.bodyStrong, color = c.ink, modifier = Modifier.weight(1f)); Text("${dips.size} this night", style = HL.type.small, color = c.inkSoft) }
        Gap(8)
        DateStepper("${epochClock(d.start.toDouble())}, fell ${d.drop} points", "${i + 1} of ${dips.size}" + (d.lowest?.let { ", lowest $it%" } ?: ""), { i = (i - 1 + dips.size) % dips.size }, { i = (i + 1) % dips.size }, true)
        Gap(10)
        fun line(v: List<Int?>) = v.mapIndexedNotNull { s, x -> x?.let { SeriesPoint(s.toDouble(), it.toDouble()) } }
        val end = d.spo2.size.toDouble().coerceAtLeast(30.0); val sec = { t: Double -> "${t.roundToInt()} s" }
        InteractiveChart(listOf(ChartLine(line(d.spo2), c.oxygen, "Oxygen", "%", gap = 2.0)), 0.0, end, height = 110.dp, yMax = 100.0, xLabel = sec, readoutX = sec, minSpan = 20.0, idleHint = null, title = "Blood oxygen")
        InteractiveChart(listOf(ChartLine(line(d.pulse), c.pulse, "Pulse", "bpm", gap = 2.0)), 0.0, end, height = 90.dp, xLabel = sec, readoutX = sec, minSpan = 20.0, idleHint = null, title = "Pulse")
        Gap(6); MutedText("Gaps are seconds without a reading. Lying on the watch or a loose strap can look the same, so a dip here doesn't show a breathing problem. If you have many every night, or wake up tired, ask a doctor.")
    }
}
