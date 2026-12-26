package dev.heartline.ui.screens.activity

import dev.heartline.ui.components.charts.label
import dev.heartline.ui.components.charts.of
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.NavRow
import dev.heartline.ui.screens.Screen
import dev.heartline.ui.screens.focusAt
import dev.heartline.ui.screens.timeOf
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.app.capture.LoggedSet
import dev.heartline.app.WorkoutUi
import dev.heartline.app.capture.sessionsOf
import dev.heartline.app.capture.setsForWorkout
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.HL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/** One set in a short form: "45 kg x 8", "assist 55 kg x 8", "3.6 km/h, 20%, 10:03". */
internal fun setText(s: LoggedSet): String = when {
    s.cardio -> listOfNotNull(s.speedKmh?.let { "${wholeOrOneDecimal(it)} km/h" }, s.inclinePct?.let { "${wholeOrOneDecimal(it)}%" },
        s.durationS?.let { minutesSeconds(it.toInt().toLong()) }, s.distanceKm?.let { "%.2f km".format(it) }).joinToString(", ").ifEmpty { "done" }
    else -> buildString {
        when {
            s.assistKg != null -> append("assist ${wholeOrOneDecimal(s.assistKg)} kg")
            s.loadKg != null -> append("${wholeOrOneDecimal(s.loadKg)} kg")
        }
        s.reps?.let { append(if (isEmpty()) "${wholeOrOneDecimal(it)} reps" else " × ${wholeOrOneDecimal(it)}") }
        if (s.failure) append(" to failure")
        if (isEmpty()) append("done")
    }
}

/** Sets grouped by exercise, in the order done, with warm-ups and skipped sets marked. */
@Composable
internal fun ExerciseSets(sets: List<LoggedSet>) {
    val c = HL.colors
    sets.groupBy { it.exercise }.forEach { (exercise, rows) ->
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            Text(exercise, style = HL.type.bodyStrong, color = c.ink)
            rows.forEach { s ->
                Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (s.setType.startsWith("warm")) "W" else "${s.setNumber}", style = HL.type.small, color = c.inkSoft, modifier = Modifier.width(22.dp))
                    Text(setText(s), style = HL.type.body, color = if (s.completed) c.ink else c.inkSoft, modifier = Modifier.weight(1f))
                    val note = when {
                        !s.completed -> "skipped"
                        s.start != null && s.end != null -> "${s.end - s.start} s"
                        else -> null
                    }
                    note?.let { Text(it, style = HL.type.small, color = c.inkSoft) }
                }
            }
        }
        HorizontalDivider(color = c.line)
    }
}

/** Every gym log imported: sessions newest first, each opening to its sets. */
@Composable
fun GymLogScreen(controller: HeartlineController, nav: Navigator, focus: String? = null) {
    val c = HL.colors
    val log by controller.gymLog.collectAsStateWithLifecycle()
    val result by controller.gymImport.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) controller.importGymLog(uris) }
    val sessions = remember(log) { sessionsOf(log) }
    val captures by controller.captures.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(focus) }
    // Opened from a recording's exercise link: scroll to that session once it is laid out.
    val scroll = rememberScrollState()
    var focusTop by remember { mutableStateOf<Float?>(null) }
    val density = LocalDensity.current
    LaunchedEffect(focusTop) {
        val y = focusTop ?: return@LaunchedEffect
        scroll.focusAt(density, Float::toInt) { y }
    }
    Screen("Gym log", onBack = { nav.pop() }, subtitle = "Sets, loads and treadmill settings from your workout logs.", scroll = scroll) {
        PillButton("Import log files", { picker.launch(arrayOf("text/*", "application/json", "application/octet-stream", "*/*")) })
        Gap(8)
        MutedText("CSV or JSON workout logs. You can pick several at once; a set already here is kept once, with the copy that has times.")
        result?.let { Gap(12); Panel(wash = true, padding = PaddingValues(14.dp)) { Text(it, style = HL.type.body, color = c.ink) } }
        Gap(20)
        if (sessions.isEmpty()) { MutedText("No sessions yet. Import a log to see it here and on the matching watch workout."); return@Screen }
        Heading("Sessions")
        sessions.forEach { s ->
            val id = "${s.date}|${s.name}"
            Column(Modifier.fillMaxWidth()
                .then(if (id == focus && focusTop == null) Modifier.onGloballyPositioned { focusTop = it.positionInRoot().y } else Modifier)
                .clickable(onClickLabel = if (open == id) "Hide sets" else "Show sets", role = Role.Button) { open = if (open == id) null else id }
                .padding(vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (s.date != LocalDate.MIN) { DateChip(s.date); Spacer(Modifier.width(14.dp)) }
                    Column(Modifier.weight(1f)) {
                        Text(s.name.replaceFirstChar { it.uppercase() }, style = HL.type.bodyStrong, color = c.ink)
                        MutedText(listOfNotNull(
                            s.start?.let { a -> s.end?.let { b -> "${timeOf(a)} to ${timeOf(b)}" } } ?: "no times in the log",
                            "${s.workingSets} working sets").joinToString(", "))
                    }
                    if (s.volumeKg > 0) Spacer(Modifier.width(12.dp))
                    if (s.volumeKg > 0) Column(horizontalAlignment = Alignment.End) {
                        Text("${fmtInt(s.volumeKg.roundToInt())} kg", style = HL.type.bodyStrong, color = c.ink)
                        MutedText("volume")
                    }
                }
            }
            if (open == id) Column(Modifier.padding(start = 8.dp, bottom = 8.dp)) {
                // The recording over the same time has the sets merged with heart rate and the watch's rep counts.
                val a = s.start; val b = s.end
                captures.filter { cap -> !cap.friend && a != null && b != null && cap.start < b && cap.start + cap.durationS > a }.forEach { cap ->
                    NavRow("Open the recording", "${timeOf(cap.start)}, ${cap.durationS / 60} min, sets with heart rate and the watch's rep counts") {
                        nav.push(Route.CaptureResult(cap.id))
                    }
                }
                ExerciseSets(s.sets)
            }
            HorizontalDivider(color = c.line)
        }
        Gap(16)
        Note("Timed sets merge into a Heartline recording made at the same time: your sets, names and rest times replace the watch's guesses, and the watch adds heart rate and rep counts. Timed sessions also count as workout time for active minutes. Treadmill rows with speed and incline give a VO2max estimate, " +
            "matched to the watch's heart rate for that stretch. Volume is load times reps over working and warm-up sets; for assisted moves the load is your weight minus the assistance.")
        Gap(28)
    }
}

/** On a watch workout: the logged sets from the same session, and for a treadmill workout, its speed and incline. */
@Composable
fun WorkoutLogSection(controller: HeartlineController, w: WorkoutUi) {
    val c = HL.colors
    val log by controller.gymLog.collectAsStateWithLifecycle()
    val trends by controller.trends.collectAsStateWithLifecycle()
    val end = w.start + w.durationS
    val zone = ZoneId.systemDefault()
    val sets = remember(log, w.start) { setsForWorkout(log, w.start, end, w.type, zone) }
    val treadmill = w.type == "Treadmill"
    if (sets.isNotEmpty() && !treadmill) {
        Gap(24); SectionTitle("Your log"); Gap(4)
        val volume = sets.filter { it.completed && !it.cardio }.sumOf { (it.loadKg ?: 0.0) * (it.reps ?: 0.0) }
        MutedText("${sets.count { it.completed && !it.cardio && it.setType == "working" }} working sets" +
            (if (volume > 0) ", ${fmtInt(volume.roundToInt())} kg volume" else "") +
            (if (sets.any { it.start != null }) ". Shaded on the heart rate chart." else "."))
        ExerciseSets(sets)
    }
    if (!treadmill) return
    val mine = sets.firstOrNull { it.cardio }
    var speed by remember(mine) { mutableStateOf(mine?.speedKmh?.let(::fieldNum) ?: "") }
    var incline by remember(mine) { mutableStateOf(mine?.inclinePct?.let(::fieldNum) ?: "") }
    Gap(24); SectionTitle("Treadmill settings"); Gap(8)
    Panel(padding = PaddingValues(14.dp)) {
        MutedText(if (mine != null) "From your log${if (mine.session != "Typed in") " (${mine.session})" else ""}. Change them if they're off." else
            "The watch can't tell belt speed or incline. Enter them to get a VO2max estimate from this walk or run.")
        Gap(10)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(speed, { t -> speed = t.filter { it.isDigit() || it == '.' }.take(5) }, label = { Text("Speed, km/h") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
            OutlinedTextField(incline, { t -> incline = t.filter { it.isDigit() || it == '.' }.take(4) }, label = { Text("Incline, %") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
        }
        Gap(10)
        val s = speed.toDoubleOrNull(); val i = incline.toDoubleOrNull()
        val valid = s != null && s in 1.0..25.0 && i != null && i in 0.0..40.0
        val changed = s != mine?.speedKmh || i != mine?.inclinePct
        PillButton(if (mine == null) "Save settings" else "Save changes", { controller.saveTreadmill(w.start, end, s!!, i!!) },
            style = ButtonStyle.QUIET, enabled = valid && changed)
        val est = trends?.vo2Used?.firstOrNull { it.type == "Treadmill" && it.start in (w.start - 900)..(end + 900) }
        // Matched by the text the trends write: the calendar day the walk started on (not the log's 6 am session day).
        val skip = trends?.vo2Skipped?.firstOrNull { it.startsWith("treadmill (logged) on ${Instant.ofEpochSecond(w.start).atZone(zone).toLocalDate().format(monthDay.local)}") }
        Gap(12)
        when {
            est != null -> {
                Text("VO2max from this session: ${wholeOrOneDecimal(est.vo2max)}", style = HL.type.bodyStrong, color = c.ink)
                MutedText("${wholeOrOneDecimal(est.speedKmh)} km/h at ${est.inclinePct?.let(::wholeOrOneDecimal) ?: "0"}% incline, heart rate settled at ${est.avgHr} bpm, " +
                    "${est.reservePct}% of your heart rate reserve. Used in the VO2max on Trends.")
            }
            skip != null -> MutedText("No VO2max from this one: ${skip.substringAfter(": ")}.")
            mine != null -> MutedText("Working out the VO2max for this; it shows here within a minute.")
        }
    }
    Gap(8)
    Note("Fair only if you didn't hold the handrails; holding on takes a large part of the load off and makes VO2max read high.")
}
