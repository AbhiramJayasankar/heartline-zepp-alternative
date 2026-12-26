package dev.heartline.ui.screens.watch

import dev.heartline.ui.components.charts.CompassDial
import dev.heartline.ui.components.charts.LevelBar
import dev.heartline.ui.components.charts.LevelHistory
import dev.heartline.ui.components.charts.SignalCanvas
import dev.heartline.ui.components.charts.SkyPlot
import dev.heartline.ui.components.charts.detrendPulse
import dev.heartline.ui.components.charts.label
import dev.heartline.ui.components.charts.of
import dev.heartline.ui.components.scenes.DaySky
import dev.heartline.ui.components.scenes.HeartScene
import dev.heartline.ui.components.scenes.SceneStyle
import dev.heartline.ui.components.scenes.rememberTodayLook
import dev.heartline.ui.screens.Fold
import dev.heartline.ui.screens.FoldGroup
import dev.heartline.ui.screens.FoldLine
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.NavGroup
import dev.heartline.ui.screens.Screen
import dev.heartline.ui.screens.activity.ConfirmDelete
import dev.heartline.ui.screens.dateTimeOf
import dev.heartline.ui.screens.dayLabel
import dev.heartline.ui.screens.timeOf
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.ForwardingUi
import dev.heartline.app.HeartlineController
import dev.heartline.app.LinkState
import dev.heartline.app.NotifyKind
import dev.heartline.app.SAMPLE_APPS
import dev.heartline.app.Sensor
import dev.heartline.app.WatchSettingUi
import dev.heartline.app.capture.profileMaxHr
import dev.heartline.protocol.SETTING_SECTIONS
import dev.heartline.protocol.WatchConfig
import dev.heartline.ui.Navigator
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.HL
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

@Composable
internal fun NotifyComposer(controller: HeartlineController, connected: Boolean) {
    var title by remember { mutableStateOf("Heartline") }
    var body by remember { mutableStateOf("Time to stand up and stretch.") }
    var kind by remember { mutableStateOf(NotifyKind.MESSAGE) }
    var asApp by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf<String?>(null) }
    Text("Show it as", style = HL.type.label, color = HL.colors.inkSoft)
    Gap(6)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SAMPLE_APPS.forEach { (pkg, name) ->
            PillButton(name, { asApp = pkg; if (pkg.isNotEmpty() && title == "Heartline") title = "Person A" },
                style = if (asApp == pkg) ButtonStyle.PRIMARY else ButtonStyle.QUIET)
        }
    }
    Gap(10)
    OutlinedTextField(title, { title = it.take(32) }, label = { Text("From / title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Gap(6)
    OutlinedTextField(body, { body = it.take(1000) }, label = { Text("Message") }, minLines = 2, modifier = Modifier.fillMaxWidth())
    Gap(10)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Segmented(listOf(NotifyKind.MESSAGE to "Message", NotifyKind.CALL to "Call", NotifyKind.GENERIC to "Alert"), kind, { kind = it })
        Spacer(Modifier.weight(1f))
        PillButton("Send", { controller.sendNotification(title, body, kind, asApp); sent = "Sent. Check your wrist." }, enabled = connected && body.isNotBlank())
    }
    sent?.let { Gap(6); MutedText(it) }
}

// ---------------- Sensors lab ----------------

@Composable
fun SensorsScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val s by controller.sensors.collectAsStateWithLifecycle()
    val conn by controller.connection.collectAsStateWithLifecycle()
    val recordings by controller.recordings.collectAsStateWithLifecycle()
    val connected = conn.state == LinkState.CONNECTED
    val names = listOf(Sensor.PPG to "Pulse", Sensor.ACCEL to "Accelerometer", Sensor.GYRO to "Gyroscope", Sensor.MAG to "Compass", Sensor.GPS to "GPS", Sensor.MIC to "Microphone")

    Screen("Sensors lab", onBack = { nav.pop() }, subtitle = "Raw streams straight from the watch. Every sample is saved while streaming.") {
        Text("Sensors to stream", style = HL.type.label, color = c.inkSoft)
        Gap(8)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            names.forEach { (sensor, label) ->
                val on = sensor in s.selected
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(if (on) c.ink else c.surface).border(1.dp, if (on) c.ink else Color.Transparent, RoundedCornerShape(50))
                        .clickable { controller.setRawSensors(if (on) s.selected - sensor else s.selected + sensor, s.streaming) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) { Text(label, style = HL.type.label, color = if (on) c.paper else c.inkSoft) }
            }
        }
        Gap(6)
        MutedText("GPS uses more battery. The microphone records sound around you; turn off the watch's voice wake-up for unbroken audio.")
        Gap(12)
        Row(verticalAlignment = Alignment.CenterVertically) {
            PillButton(if (s.streaming) "Stop streaming" else "Start streaming", { controller.setRawSensors(s.selected, !s.streaming) }, style = ButtonStyle.PULSE, pressed = s.streaming, enabled = connected && s.selected.isNotEmpty())
            Spacer(Modifier.width(12.dp))
            if (s.streaming && Sensor.MIC in s.selected) Text("Microphone on", style = HL.type.label, color = c.pulse)
        }
        s.file?.takeIf { s.streaming }?.let { Gap(6); MutedText("Recording to $it") }
        Gap(18)

        if (Sensor.PPG in s.selected) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surface).padding(12.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("Optical pulse", style = HL.type.label, color = c.inkSoft, modifier = Modifier.weight(1f))
                    Text(s.ppgBpm?.let { "$it bpm" } ?: "–", style = HL.type.stat.copy(fontSize = 20.sp), color = c.pulse)
                }
                val sig = remember(s.ppg) { detrendPulse(s.ppg) }
                SignalCanvas(listOf(sig), listOf(c.ink), Modifier.fillMaxWidth().height(150.dp))
            }
            Gap(12)
        }
        if (Sensor.ACCEL in s.selected) {
            AxisPanel("Accelerometer, g", s.accel)
            Gap(12)
        }
        if (Sensor.GYRO in s.selected) {
            AxisPanel("Gyroscope, rotation", s.gyro, symmetric = true)
            Gap(12)
        }
        if (Sensor.MAG in s.selected) {
            Panel {
                Text("Compass", style = HL.type.label, color = c.inkSoft)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CompassDial(s.headingDeg, Modifier.width(150.dp))
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(s.headingDeg?.let { "${it.roundToInt() % 360}°" } ?: "–", style = HL.type.score, color = c.ink)
                        MutedText(if (s.compassCalibration < 1) "Turn the watch slowly in a figure-eight to calibrate (${(s.compassCalibration * 100).roundToInt()}%)." else "Calibrated for this session.")
                    }
                }
            }
            Gap(12)
        }
        if (Sensor.GPS in s.selected) {
            val g = s.gps
            Panel {
                Text("GPS satellites", style = HL.type.label, color = c.inkSoft)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SkyPlot(g?.sats.orEmpty(), Modifier.width(150.dp))
                    Spacer(Modifier.width(16.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Stat("Fix", if (g?.fix == true) "Yes" else "Searching")
                        Stat("Satellites", g?.let { "${it.satsUsed} used, ${it.sats.count { s -> s.snr != null }} heard" } ?: "–")
                        if (g?.lat != null) Stat("Position", "%.5f, %.5f".format(g.lat, g.lon))
                    }
                }
                MutedText("Centre is straight up, the edge is the horizon. Filled dots have a usable signal; indoors, expect no fix.")
            }
            Gap(12)
        }
        if (Sensor.MIC in s.selected) {
            Panel {
                Text("Sound", style = HL.type.label, color = c.inkSoft)
                val now = s.micDb.takeLast(10).maxOrNull()
                Text(now?.let { "${it.roundToInt()} dB" } ?: "–", style = HL.type.score, color = c.ink)
                Gap(6)
                LevelBar(((now ?: -70f) + 70f) / 70f, (now ?: -70f) > -12f)
                Gap(8)
                LevelHistory(s.micDb)
                MutedText("Relative to full scale, not calibrated decibels.")
            }
            Gap(12)
        }
        Gap(10)
        val probe by controller.probe.collectAsStateWithLifecycle()
        // A research tool: only in builds made for development.
        val debug = dev.heartline.BuildConfig.TOOLS
        if (debug) SectionTitle("Unknown sensors")
        if (debug) Gap(8)
        if (debug) Panel {
            MutedText("Two of the watch's sensor switches have never been mapped; one may be the red and infrared light it uses for SpO2. Wear the watch, stop streaming, then probe and keep your arm still for about 2½ minutes: eleven combinations run for 12 seconds each.")
            Gap(10)
            PillButton("Probe unknown sensors", { controller.probeUnknownSensors() }, style = ButtonStyle.QUIET, enabled = connected && !s.streaming)
            probe.forEach { Gap(6); Text(it, style = HL.type.small, color = c.ink) }
        }
        Gap(24)
        SectionTitle("Recordings")
        if (recordings.isEmpty()) { Gap(4); MutedText("Nothing recorded yet.") }
        else NavGroup { recordings.forEach { r -> RecordingRow(controller, r.file, "${dateTimeOf(r.start)}, ${r.durationS.toInt()} s", r.hasAudio) } }
    }
}

@Composable
private fun AxisPanel(title: String, data: Array<FloatArray>, symmetric: Boolean = false) {
    val c = HL.colors
    Panel {
        Text(title, style = HL.type.label, color = c.inkSoft)
        val axes = remember(data) { (0..2).map { k -> FloatArray(data.size) { data[it][k] } } }
        SignalCanvas(axes, listOf(c.ink, c.pulse, c.sleepLight), Modifier.fillMaxWidth().height(110.dp), symmetric = symmetric, minSpan = if (symmetric) 400f else 0.1f)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf("x" to c.ink, "y" to c.pulse, "z" to c.sleepLight).forEach { (l, col) -> Text(l, style = HL.type.label, color = col) }
        }
    }
}

@Composable
private fun RecordingRow(controller: HeartlineController, file: String, detail: String, hasAudio: Boolean) {
    val ctx = LocalContext.current
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var confirm by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { player?.release() } }
    if (confirm) ConfirmDelete("Delete $file?", "Its samples" + (if (hasAudio) " and sound" else "") + " are removed from this phone, with the heart check made from it, if any. " +
        "A workout capture's recording is deleted from the capture's page instead. This can't be undone.",
        onDelete = { confirm = false; player?.release(); player = null; controller.deleteRecording(file) }, onDismiss = { confirm = false })
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(file, style = HL.type.bodyStrong, color = HL.colors.ink)
            MutedText(detail)
        }
        if (hasAudio) {
            PillButton(if (player != null) "Stop" else "Play", {
                if (player != null) { player?.release(); player = null }
                else controller.recordingAudio(file)?.let { uri ->
                    player = MediaPlayer.create(ctx, uri)?.apply { setOnCompletionListener { it.release(); player = null }; start() }
                }
            }, style = ButtonStyle.QUIET)
        }
        TextButton({ confirm = true }) { Text("Delete", style = HL.type.label, color = HL.colors.pulse) }
    }
    HorizontalDivider(color = HL.colors.line)
}

// ---------------- Watch settings ----------------

@Composable
fun WatchSettingsScreen(controller: HeartlineController, nav: Navigator) {
    val settings by controller.watchSettings.collectAsStateWithLifecycle()
    val conn by controller.connection.collectAsStateWithLifecycle()
    val connected = conn.state == LinkState.CONNECTED
    Screen("Watch settings", onBack = { nav.pop() }, subtitle = "Changes go straight to the watch.") {
        MaxTrackingCard(settings, connected) { k, v -> controller.applyWatchSetting(k, v) }
        val readback by controller.watchReadback.collectAsStateWithLifecycle()
        LaunchedEffect(connected) { if (connected) controller.readWatchSettings() }
        Gap(8)
        MutedText(when {
            !connected -> "Not connected, so these are the settings Heartline last knew."
            readback == null -> "Asking the watch what it is set to…"
            readback!!.isEmpty() -> "The watch didn't say what it is set to, so these are the settings Heartline last knew."
            else -> "Stress, display, vibration and offline voice show what the watch is set to now. It can't report the others, so they show what Heartline last set."
        })
        // Rows keep their order within a section; sections follow SETTING_SECTIONS.
        Gap(10)
        FoldGroup {
        val sections = remember(settings) {
            settings.groupBy { it.section }.toList().sortedBy { (s, _) -> SETTING_SECTIONS.indexOf(s).let { if (it < 0) 99 else it } }
        }
        sections.forEachIndexed { at, (section, rows) ->
            if (at > 0) FoldLine()
            Fold(section) {
                // The passcode switch waits for a passcode, but can always be turned off.
                val hasPin = settings.any { it.key == "passcode_pin" && it.value != null }
                // Times matter only once "between set times" is chosen.
                fun scheduled(key: String) = settings.firstOrNull { it.key == key }?.value == "scheduled"
                val shown = remember(settings, rows) { rows.filter { s -> when (s.key) {
                    "lift_wrist_start", "lift_wrist_end" -> scheduled("lift_wrist_when")
                    "aod_start", "aod_end" -> scheduled("aod_mode")
                    else -> true
                } } }
                shown.forEachIndexed { i, s ->
                    if (i > 0) HorizontalDivider(color = HL.colors.line)
                    // One the watch reports stays off limits until it has: a switch shown as off would be a guess.
                    val known = s.value != null || WatchConfig.groupOf(s.key) == null
                    SettingRow(s, connected && known && (s.key != "passcode" || hasPin || s.value == true)) { controller.applyWatchSetting(s.key, it) }
                }
            if (section == "Offline voice") { Gap(6); MutedText("The watch's own voice commands, such as “open heart rate”, which work without the phone. They use the microphone each time they listen, which can cut into talking to the assistant.") }
            if (section == "Passcode") { Gap(6); MutedText("The watch asks for these four digits when you put it back on after taking it off. Forgot it? Turn the switch off here while the watch is connected.") }
            }
        }
        }
    }
}

/** What "maximum tracking" sets: every sensor the watch lets the phone switch, at its most frequent. */
private val MAX_TRACKING: List<Pair<String, Any>> = listOf("hr_interval" to 1, "hr_sleep_detection" to true, "hr_activity_monitoring" to true, "stress_monitoring" to true, "sleep_breathing" to true)

@Composable
private fun MaxTrackingCard(settings: List<WatchSettingUi>, connected: Boolean, apply: (String, Any) -> Unit) {
    val c = HL.colors
    fun isMax(k: String, v: Any) = settings.firstOrNull { it.key == k }?.value.let { cur -> if (v is Number) (cur as? Number)?.toInt() == v.toInt() else cur == v }
    val on = MAX_TRACKING.count { (k, v) -> isMax(k, v) }
    val all = on == MAX_TRACKING.size
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(shape).background(c.surface).border(1.dp, if (all) c.ok.copy(alpha = 0.6f) else Color.Transparent, shape).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Maximum tracking", style = HL.type.bodyStrong, color = c.ink)
                MutedText(if (all) "On: every sensor is recording as often as the watch allows." else "$on of ${MAX_TRACKING.size} sensors at their most frequent.")
            }
            PillButton(if (all) "Apply again" else "Turn on", { MAX_TRACKING.forEach { (k, v) -> apply(k, v) } }, style = if (all) ButtonStyle.QUIET else ButtonStyle.PULSE, enabled = connected)
        }
        Gap(10)
        listOf(
            "Heart rate every minute, day and night" to isMax("hr_interval", 1),
            "Heart rate as an aid to sleep stages" to isMax("hr_sleep_detection", true),
            "Faster heart rate while you move" to isMax("hr_activity_monitoring", true),
            "Stress all day" to isMax("stress_monitoring", true),
            "Blood oxygen and breathing while asleep" to isMax("sleep_breathing", true),
        ).forEach { (label, ok) ->
            Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (ok) "✓" else "–", style = HL.type.bodyStrong, color = if (ok) c.ok else c.inkSoft, modifier = Modifier.width(22.dp))
                Text(label, style = HL.type.small, color = c.ink)
            }
        }
        Gap(8)
        MutedText("Sleep breathing quality is the switch Zepp calls by that name: the watch measures blood oxygen through the night and flags breathing dips. More frequent tracking uses more battery.")
        if (!connected) { Gap(6); MutedText("Connect to the watch to change these.") }
    }
}

@Composable
private fun SettingRow(s: WatchSettingUi, enabled: Boolean, onChange: (Any) -> Unit) {
    val c = HL.colors
    // A switch row toggles from anywhere on it, and reads as one switch to screen readers.
    // A row of choices opens them from anywhere on it too.
    var open by remember { mutableStateOf(false) }
    val toggle = when (s.type) {
        "bool" -> Modifier.toggleable(s.value == true, enabled = enabled, role = Role.Switch) { onChange(it) }
        "enum" -> Modifier.clickable(enabled = enabled, onClickLabel = "Change") { open = true }
        else -> Modifier
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).then(toggle).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(s.label, style = HL.type.body, color = c.ink, modifier = Modifier.weight(1f))
        when (s.type) {
            "bool" -> Switch(
                checked = s.value == true, onCheckedChange = null, enabled = enabled,
                colors = switchColors(),
            )
            "enum" -> {
                Box {
                    PillButton(s.options.firstOrNull { it.first == s.value }?.second ?: (s.value as? String)?.takeIf { ':' in it } ?: "Not set", { open = true }, style = ButtonStyle.QUIET, enabled = enabled)
                    DropdownMenu(open, { open = false }) {
                        s.options.forEach { (v, label) -> DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onChange(v) }) }
                    }
                }
            }
            "pin" -> {
                // Masked, and sent once all four digits are in; the saved passcode is never shown.
                var text by remember(s.value) { mutableStateOf("") }
                OutlinedTextField(
                    text, { text = it.filter(Char::isDigit).take(4); if (text.length == 4) onChange(text) },
                    singleLine = true, enabled = enabled, placeholder = { Text(if (s.value != null) "••••" else "4 digits") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.width(120.dp),
                )
            }
            else -> {
                // A number goes to the watch once, when you press Done or leave the field: sending each keystroke
                // that happened to be in range wrote 1,000 to the watch on the way to typing 10,000.
                val current = (s.value as? Number)?.toInt()
                var text by remember(current) { mutableStateOf(current?.toString() ?: "") }
                val typed = text.toIntOrNull()
                val inRange = typed != null && (s.min == null || typed >= s.min) && (s.max == null || typed <= s.max)
                val focus = LocalFocusManager.current
                fun commit() { if (inRange && typed != current) onChange(typed!!) else if (!inRange) text = current?.toString() ?: "" }
                var focused by remember { mutableStateOf(false) }
                OutlinedTextField(
                    text, { text = it.filter(Char::isDigit).take((s.max ?: 999).toString().length) },
                    singleLine = true, enabled = enabled, isError = text.isNotEmpty() && !inRange,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { commit(); focus.clearFocus() }),
                    modifier = Modifier.width(if ((s.max ?: 0) >= 10000) 112.dp else 96.dp).onFocusChanged { f -> if (focused && !f.isFocused) commit(); focused = f.isFocused },
                )
            }
        }
    }
    if (s.type == "int" && s.min != null && s.max != null) {
        val typedHint = when (s.key) { "brightness" -> "0 to 100, used when automatic brightness is off. Press Done to send it to the watch."
             "step_goal" -> "Steps a day, ${"%,d".format(s.min)} to ${"%,d".format(s.max)}. Press Done to send it to the watch."
            else -> "${s.min} to ${s.max}. Press Done to send it to the watch." }
        MutedText(typedHint, Modifier.padding(bottom = 10.dp))
    }
    HorizontalDivider(color = c.line)
}

// ---------------- Notification forwarding ----------------

@Composable
fun ForwardingScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val ctx = LocalContext.current
    val prefs by controller.prefs.collectAsStateWithLifecycle()
    val f = prefs.forwarding
    val apps = remember {
        val pm = ctx.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(launcher, PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }.filter { it.first != ctx.packageName }.sortedBy { it.second.lowercase() }
    }
    fun set(u: ForwardingUi) = controller.setForwarding(u)
    var search by remember { mutableStateOf("") }
    Screen("Phone notifications", onBack = { nav.pop() }, subtitle = "Heartline shows your phone's notifications on the watch, the way Zepp did.") {
        NavGroup {
            ToggleRow("Forward notifications", if (f.enabled) "${f.allowed.size} apps reach your wrist" else "Off", f.enabled) { set(f.copy(enabled = it)) }
            HorizontalDivider(color = c.line)
            ToggleRow("Incoming calls", "Shows the caller and lets you decline on the watch", f.calls) { set(f.copy(calls = it)) }
            HorizontalDivider(color = c.line)
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Quiet hours", style = HL.type.bodyStrong, color = c.ink, modifier = Modifier.weight(1f))
                Segmented(listOf(false to "Off", true to "23:00–07:00"), f.quietStart != null, { on -> set(f.copy(quietStart = if (on) 23 else null, quietEnd = if (on) 7 else null)) })
            }
        }
        Gap(10)
        PillButton("Allow notification access", { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }, style = ButtonStyle.QUIET)
        Gap(4)
        MutedText("Android asks you to switch Heartline on in its notification access list once.")
        Gap(20)
        SectionTitle("Apps")
        MutedText("Only switched-on apps reach your wrist.")
        Gap(8)
        OutlinedTextField(search, { search = it }, label = { Text("Find an app") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        val shown = apps.filter { search.isBlank() || it.second.contains(search.trim(), ignoreCase = true) }.sortedByDescending { it.first in f.allowed }
        NavGroup {
            shown.forEachIndexed { i, (pkg, label) ->
                if (i > 0) HorizontalDivider(color = c.line)
                ToggleRow(label, null, pkg in f.allowed) { on -> set(f.copy(allowed = if (on) f.allowed + pkg else f.allowed - pkg)) }
            }
        }
    }
}

// ---------------- Data, profile, preferences, log ----------------

@Composable
fun DataScreen(controller: HeartlineController, nav: Navigator) {
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(controller::importPcData) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let(controller::exportData) }
    Screen("Export and backup", onBack = { nav.pop() }, subtitle = "Everything stays on this phone unless you export it.") {
        Panel {
            Text("Export", style = HL.type.bodyStrong, color = HL.colors.ink)
            MutedText("A zip with one CSV per table: heart rate, activity minutes, health data, workouts and heart checks. Open it in a spreadsheet or keep it as a backup.")
            Gap(12)
            PillButton("Export all data", { exporter.launch("heartline-export.zip") })
        }
        Gap(12)
        Panel {
            Text("Import from the PC dashboard", style = HL.type.bodyStrong, color = HL.colors.ink)
            MutedText("Pick the dashboard's watch.db to bring over its history, including the 40 days of skin temperature that exist nowhere else. Importing twice adds nothing.")
            Gap(12)
            PillButton("Choose watch.db", { importer.launch(arrayOf("*/*")) }, style = ButtonStyle.QUIET)
        }
    }
}

@Composable
fun ProfileScreen(controller: HeartlineController, nav: Navigator) {
    val prefs by controller.prefs.collectAsStateWithLifecycle()
    var p by remember(prefs.profile) { mutableStateOf(prefs.profile) }
    var saved by remember { mutableStateOf(false) }
    Screen("Your profile", onBack = { nav.pop() }, subtitle = "Used for heart rate zones, VO2max, fitness age and calories. Stays on this phone.") {
        // What the numbers give, live as you type.
        val maxHr = profileMaxHr(p.maxHr, p.age)
        val bmi = if (p.weightKg != null && p.heightCm != null && p.heightCm!! > 0) p.weightKg!! / ((p.heightCm!! / 100) * (p.heightCm!! / 100)) else null
        Card(padding = 16.dp) {
            FactGrid(listOf(
                FactItem("Max heart rate", maxHr?.toString() ?: "–", "bpm", note = if (p.maxHr != null) "as set" else "208 − 0.7 × age"),
                FactItem("BMI", bmi?.let { "%.1f".format(it) } ?: "–", note = bmi?.let { when { it < 18.5 -> "under"; it < 25 -> "healthy range"; it < 30 -> "over"; else -> "high" } }),
                FactItem("Zone 2", maxHr?.let { "${(it * 0.6).toInt()}–${(it * 0.7).toInt()}" } ?: "–", "bpm", note = "easy aerobic"),
            ))
        }
        Gap(16)
        NumberField("Age", p.age?.toString()) { p = p.copy(age = it?.toInt()) }
        Gap(10)
        Text("Sex", style = HL.type.label, color = HL.colors.inkSoft)
        Gap(4)
        Segmented(listOf<Pair<String?, String>>(null to "Not set", "male" to "Male", "female" to "Female"), p.sex, { p = p.copy(sex = it) })
        Gap(10)
        NumberField("Weight, kg", p.weightKg?.toString(), decimal = true) { p = p.copy(weightKg = it) }
        Gap(10)
        NumberField("Height, cm", p.heightCm?.toString(), decimal = true) { p = p.copy(heightCm = it) }
        Gap(10)
        NumberField("Max heart rate (blank: from age)", p.maxHr?.toString()) { p = p.copy(maxHr = it?.toInt()) }
        Gap(10)
        NumberField("Resting heart rate (blank: from the watch)", p.restingHr?.toString()) { p = p.copy(restingHr = it?.toInt()) }
        Gap(18)
        PillButton("Save profile", { controller.saveProfile(p); saved = true })
        if (saved) { Gap(6); MutedText("Saved. Zones, VO2max and calories now use it.") }
    }
}

@Composable
private fun NumberField(label: String, value: String?, decimal: Boolean = false, onChange: (Double?) -> Unit) {
    var text by remember(value) { mutableStateOf(value?.removeSuffix(".0") ?: "") }
    OutlinedTextField(
        text, { t -> text = t.filter { it.isDigit() || (decimal && it == '.') }.take(6); onChange(text.toDoubleOrNull()) },
        label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
    )
}

@Composable
fun PreferencesScreen(controller: HeartlineController, nav: Navigator) {
    val prefs by controller.prefs.collectAsStateWithLifecycle()
    Screen("Look and units", onBack = { nav.pop() }, subtitle = null) {
        ThemeGallery(prefs.theme, controller::setTheme)
        Gap(24)
        Text("Units", style = HL.type.label, color = HL.colors.inkSoft)
        Gap(6)
        Segmented(listOf(true to "Metric", false to "Imperial"), prefs.metric, controller::setMetric)
        Gap(24)
        Fold("More looks") { TodayLookOptions() }
        Gap(24)
        MutedText("Heartline ${LocalContext.current.let { it.packageManager.getPackageInfo(it.packageName, 0).versionName }}. Talks to the watch directly over Bluetooth; no account, no cloud.")
    }
}

/** How the backgrounds look: Today's sky, the drawing style for every page, and whether readiness shows on the dial. Kept on the phone, apart from the watch settings. */
@Composable
internal fun TodayLookOptions() {
    val context = LocalContext.current
    val look = rememberTodayLook()
    Text("Today's sky", style = HL.type.label, color = HL.colors.inkSoft)
    Gap(6)
    Segmented(
        listOf(DaySky.SEA to "Sea", DaySky.LINES to "Lines", DaySky.HORIZON to "Hills", DaySky.RADIANT to "Sun rays", DaySky.CLOUDS to "Clouds", DaySky.CLASSIC to "Plain"),
        look.sky,
        { look.setSky(context, it) },
        Modifier.horizontalScroll(rememberScrollState()),
    )
    Gap(18)
    Text("Heart's scene", style = HL.type.label, color = HL.colors.inkSoft)
    Gap(6)
    Segmented(
        listOf(HeartScene.RIDGES to "Your day", HeartScene.LINES to "Lines"),
        look.heart,
        { look.setHeart(context, it) },
    )
    Gap(18)
    Text("Background style", style = HL.type.label, color = HL.colors.inkSoft)
    Gap(6)
    Segmented(
        listOf(SceneStyle.SMOOTH to "Smooth", SceneStyle.DITHER to "Dithered", SceneStyle.ASCII to "ASCII"),
        look.style,
        { look.setStyle(context, it) },
    )
    Gap(8)
    val dial = look.dial
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
        .toggleable(dial, role = Role.Switch) { look.setDial(context, it) }
        .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Readiness dial", style = HL.type.body, color = HL.colors.ink)
            Text("Show the score on a dial; off shows the plain number.", style = HL.type.caption, color = HL.colors.inkSoft)
        }
        Switch(checked = dial, onCheckedChange = null, colors = switchColors())
    }
}

@Composable
fun EventsScreen(controller: HeartlineController, nav: Navigator) {
    val events by controller.events.collectAsStateWithLifecycle()
    var filter by remember { mutableStateOf("all") }
    val c = HL.colors
    Screen("Activity log", onBack = { nav.pop() }, subtitle = "Every connection step, sync, AI request and error, newest first.") {
        val warn = events.count { it.warn || it.error }
        Segmented(listOf("all" to "All ${events.size}", "problems" to "Problems $warn", "syncs" to "Syncs"), filter, { filter = it })
        Gap(12)
        val shown = events.filter { e -> when (filter) { "problems" -> e.warn || e.error; "syncs" -> e.message.contains("sync", ignoreCase = true); else -> true } }
        if (shown.isEmpty()) MutedText("Nothing here.")
        shown.groupBy { Instant.ofEpochSecond(it.ts).atZone(ZoneId.systemDefault()).toLocalDate() }.forEach { (day, list) ->
            Text(dayLabel(day), style = HL.type.label, color = c.inkSoft, modifier = Modifier.padding(top = 12.dp))
            NavGroup {
                list.forEachIndexed { i, e ->
                    if (i > 0) HorizontalDivider(color = c.line)
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Top) {
                        val col = when { e.error -> c.pulse; e.warn -> c.warn; else -> c.ok }
                        Box(Modifier.padding(top = 5.dp).size(8.dp).clip(CircleShape).background(col))
                        Spacer(Modifier.width(10.dp))
                        Text(timeOf(e.ts), style = HL.type.small, color = c.inkSoft, modifier = Modifier.width(48.dp))
                        Text(e.message, style = HL.type.small, color = if (e.error) c.pulse else c.ink, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
