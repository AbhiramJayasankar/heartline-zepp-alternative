package dev.heartline.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import dev.heartline.ui.components.scenery
import dev.heartline.ui.components.Scene
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.app.LinkState
import dev.heartline.ui.Icons
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.components.ButtonStyle
import dev.heartline.ui.components.Card
import dev.heartline.ui.components.drawFaceLayers
import dev.heartline.ui.components.drawPhoneFace
import dev.heartline.ui.components.ConnectionChip
import dev.heartline.ui.components.Heading
import dev.heartline.ui.components.MutedText
import dev.heartline.ui.components.PillButton
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.Palette
import dev.heartline.ui.theme.THEMES
import dev.heartline.ui.theme.ThemeMode
import dev.heartline.ui.theme.paletteFor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/**
 * The Watch tab as a hub: the watch itself (a live face with its battery around it, connection and quick actions),
 * then everything it can do grouped into tiles that say how each part is set right now.
 */
@Composable
fun WatchHubScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val conn by controller.connection.collectAsStateWithLifecycle()
    val battery by controller.battery.collectAsStateWithLifecycle()
    val device by controller.device.collectAsStateWithLifecycle()
    val prefs by controller.prefs.collectAsStateWithLifecycle()
    val alarms by controller.alarms.collectAsStateWithLifecycle()
    val weather by controller.weather.collectAsStateWithLifecycle()
    val reminders by controller.reminders.collectAsStateWithLifecycle()
    val phone by controller.phoneLink.collectAsStateWithLifecycle()
    val hc by controller.healthConnect.collectAsStateWithLifecycle()
    val bg by controller.background.collectAsStateWithLifecycle()
    val aiSetup by controller.aiSetup.collectAsStateWithLifecycle()
    val turns by controller.alexaTurns.collectAsStateWithLifecycle()
    val sync by controller.sync.collectAsStateWithLifecycle()
    val connected = conn.state == LinkState.CONNECTED
    val busy = conn.state in setOf(LinkState.SCANNING, LinkState.CONNECTING, LinkState.AUTHENTICATING)

    // Match the case in WatchFace, excluding the strap and buttons.
    var top by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    var watch by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    val watchBox = top?.takeIf { it.isAttached }?.let { t ->
        watch?.takeIf { it.isAttached }?.let {
            val body = t.localBoundingBoxOf(it, clipBounds = false)
            Rect(body.topLeft + Offset(body.width * BODY_CX, body.height * BODY_CY), body.width * BODY_CASE_R)
        }
    }

    ScrollPage {
        Column(Modifier.fillMaxWidth().scenery(Scene.WATCH, focus = watchBox, pictures = dev.heartline.ui.components.Pictures.watch()).onGloballyPositioned { top = it }) {
            WatchHeader("Watch")
            Column(Modifier.fillMaxWidth().padding(horizontal = Gutter)) {
                // ---- The watch ----
                // The watch itself at its real size, wearing the face it shows now, where the faces pages show it.
                WatchFace(controller, battery?.level, connected, Modifier.fillMaxWidth(), onPlaced = { watch = it }) { nav.push(Route.WatchFaces) }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(device?.model ?: "Amazfit GTR 2e", style = HL.type.section, color = c.ink, maxLines = 1)
                    Gap(4)
                    ConnectionChip(conn)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = Gutter)) {
            Gap(14)
            KeepRunningBanner(controller) { nav.push(Route.KeepRunning) }
            Card(padding = 18.dp) {
                val faceId by controller.currentWatchFace.collectAsStateWithLifecycle()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    WatchStat(battery?.let { "${it.level}%" } ?: "–", if (battery?.charging == true) "Charging" else "Battery", Modifier.weight(1f))
                    WatchStat(dev.heartline.service.FaceStyle.byId(faceId)?.title ?: dev.heartline.service.WatchFaceSender.builtIn(faceId)?.name ?: "Watch's own", "Face", Modifier.weight(1.4f))
                    WatchStat(device?.firmware ?: "–", "Firmware", Modifier.weight(1f))
                }
                battery?.lastCharged?.let { Gap(8); Text("Charged $it", style = HL.type.small, color = c.inkSoft) }
                conn.error?.let { Gap(10); Text(it, style = HL.type.small, color = c.pulse) }
                Gap(14)
                val pausedUntil by controller.linkPausedUntil.collectAsStateWithLifecycle()
                val paused = pausedUntil
                if (paused == null) {
                    PillButton(when { connected -> "Disconnect"; busy -> "Connecting…"; else -> "Connect" },
                        { if (connected) controller.disconnect() else controller.connect() }, Modifier.fillMaxWidth(),
                        style = if (connected) ButtonStyle.QUIET else ButtonStyle.PRIMARY, enabled = !busy)
                    Gap(8)
                    PillButton("Let Zepp connect for 15 min", { controller.pauseLink(15) }, Modifier.fillMaxWidth(), style = ButtonStyle.QUIET)
                    Gap(6)
                    MutedText("Heartline lets go of the watch so Zepp can sync or change a setting, then takes it back by itself. A capture or heart check that is recording stops.")
                } else {
                    Text("Paused so Zepp can connect, until ${dev.heartline.ui.components.epochClock(paused / 1000.0)}", style = HL.type.bodyStrong, color = c.ink)
                    Gap(4)
                    MutedText("Open Zepp now; it finds the watch within a minute. Close Zepp before the pause ends, or the two apps take turns with the watch.")
                    Gap(10)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton("Reconnect now", { controller.pauseLink(null) }, Modifier.weight(1f))
                        PillButton("15 min more", {
                            controller.pauseLink(((paused - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(0) + 15)
                        }, Modifier.weight(1f), style = ButtonStyle.QUIET)
                    }
                }
            }
            Gap(10)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickAction(Icons.find, "Find watch", connected, Modifier.weight(1f)) { controller.vibrate() }
                QuickAction(Icons.sync, if (sync.running) "Syncing" else "Sync now", connected && !sync.running, Modifier.weight(1f)) { controller.syncNow() }
                QuickAction(Icons.clock, "Set clock", connected, Modifier.weight(1f)) { controller.setWatchClock() }
                QuickAction(Icons.send, "Send", connected, Modifier.weight(1f)) { nav.push(Route.SendNotification) }
            }
            sync.lastActivity?.let { Gap(8); MutedText("Synced ${agoOf(it)}" + (prefs.watchMac?.let { m -> " · $m" } ?: "")) }

            // ---- Assistant ----
            Heading("Assistant")
            val brain = aiSetup.section(dev.heartline.service.ai.AiSection.ASSISTANT).main
            HubTile(Icons.mic, "Alexa button", if (!aiSetup.ready(dev.heartline.service.ai.AiSection.ASSISTANT)) "Set up voice and the AI brain"
                else "Answers with ${brain?.model?.substringAfterLast('/')?.removeSuffix(":free")} · ${turns.size} questions in the log",
                c.pulse, Modifier.fillMaxWidth(), wide = true) { nav.push(Route.Alexa) }
            Gap(10)
            TileRow(
                { HubTile(Icons.sparkle, "AI insights", "What two weeks of your data say", c.sleepDeep, it) { nav.push(Route.Insights) } },
                { HubTile(Icons.grid, "AI models", aiSetup.providers.sumOf { p -> p.keys.size }.let { k -> "$k key${if (k == 1) "" else "s"}, ${aiSetup.picked.size} models" },
                    c.ink, it) { nav.push(Route.AiModels) } },
            )

            val agps by controller.agps.collectAsStateWithLifecycle()
            val watchFace by controller.watchFace.collectAsStateWithLifecycle()
            // ---- On the watch ----
            Heading("On your wrist")
            TileRow(
                { HubTile(Icons.gear, "Watch settings", "Heart rate, stress, display, alerts", c.ink, it) { nav.push(Route.WatchSettings) } },
                { HubTile(Icons.grid, "Watch apps", "Which apps show, in what order", c.ink, it) { nav.push(Route.WatchMenu) } },
            )
            TileRow(
                { HubTile(Icons.alarm, "Alarms", alarms.count { a -> a.enabled }.let { n -> if (n == 0) "None on" else "$n on" }, c.warn, it) { nav.push(Route.Alarms) } },
                { HubTile(Icons.cloud, "Weather", if (!weather.enabled) "Off" else listOfNotNull(weather.place?.name ?: "Where the phone is", weather.tempC?.let { t -> "$t°" }).joinToString(" · "), c.oxygen, it) { nav.push(Route.Weather) } },
            )
            TileRow(
                { HubTile(Icons.calendar, "Calendar", if (!reminders.enabled) "Off" else "${reminders.upcoming.size} upcoming on the watch", c.sleepDeep, it) { nav.push(Route.Reminders) } },
                { HubTile(Icons.vibrate, "Vibration", "How it buzzes for each alert", c.ink, it) { nav.push(Route.Vibration) } },
            )
            TileRow(
                { HubTile(Icons.gps, "GPS assist", when {
                    agps.running -> "Updating"
                    agps.signedInAs == null -> "Off: needs a Zepp sign-in"
                    agps.validUntil?.let { t -> t > System.currentTimeMillis() / 1000 } == true -> "Current, updated ${agoOf(agps.lastUpdate!!)}"
                    else -> "Out of date"
                }, c.oxygen, it) { nav.push(Route.Agps) } },
                { HubTile(Icons.palette, "Watch faces", watchFace.message?.takeIf { !watchFace.failed } ?: "Weave, Weave analogue and Cyber", c.pulse, it) { nav.push(Route.WatchFaces) } },
            )

            // ---- Phone ----
            Heading("Phone link")
            TileRow(
                { HubTile(Icons.bell, "Notifications", if (prefs.forwarding.enabled) "Forwarding to your wrist" else "Off", c.pulse, it) { nav.push(Route.Forwarding) } },
                { HubTile(Icons.music, "Music and find phone", if (phone.musicEnabled) phone.nowPlaying ?: "Music control on" else "Music control off", c.ok, it) { nav.push(Route.PhoneLink) } },
            )

            // ---- Data ----
            Heading("Your data")
            TileRow(
                { HubTile(Icons.share, "Health Connect", when { hc.enabled -> "Sharing" + (hc.lastExport?.let { t -> ", ${agoOf(t)}" } ?: ""); else -> "Off" }, c.ok, it) { nav.push(Route.HealthConnect) } },
                { HubTile(Icons.data, "Export and backup", "Import, export, back up", c.ink, it) { nav.push(Route.Data) } },
            )
            TileRow(
                { HubTile(Icons.person, "Your profile", prefs.profile.age?.let { a -> "$a years" + (prefs.profile.weightKg?.let { w -> " · ${w.toInt()} kg" } ?: "") } ?: "Age, weight, max heart rate", c.ink, it) { nav.push(Route.Profile) } },
                { HubTile(Icons.wave, "Sensors lab", "Raw pulse, motion, GPS, mic", c.pulse, it) { nav.push(Route.Sensors) } },
            )

            // ---- App ----
            Heading("App")
            TileRow(
                { HubTile(Icons.palette, "Look and units", THEMES.first { t -> t.mode == prefs.theme }.name + if (prefs.metric) " · metric" else " · imperial", c.pulse, it) { nav.push(Route.Preferences) } },
                { HubTile(Icons.battery, "Keep running", if (bg.batteryUnrestricted && bg.notificationAccess) "All set" else "Needs attention", if (bg.batteryUnrestricted && bg.notificationAccess) c.ok else c.warn, it) { nav.push(Route.KeepRunning) } },
            )
            TileRow(
                { HubTile(Icons.list, "Activity log", "Connections, syncs, errors", c.ink, it) { nav.push(Route.Events) } },
                { HubTile(Icons.send, "Notes", "Your quick notes", c.ink, it) { nav.push(Route.Notes) } },
            )
            Gap(28)
        }
    }
}

/** Two tiles side by side, the same height. */
@Composable
private fun TileRow(left: @Composable (Modifier) -> Unit, right: (@Composable (Modifier) -> Unit)?) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        left(Modifier.weight(1f).fillMaxHeight())
        if (right != null) right(Modifier.weight(1f).fillMaxHeight()) else Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun HubTile(icon: ImageVector, title: String, status: String, tint: Color, modifier: Modifier, wide: Boolean = false, onClick: () -> Unit) {
    val c = HL.colors
    Card(modifier, onClick = onClick, onClickLabel = "Open $title", padding = 14.dp) {
        if (wide) Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, tint)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = HL.type.bodyStrong, color = c.ink)
                Text(status, style = HL.type.small, color = c.inkSoft, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.chevron, null, tint = c.inkSoft, modifier = Modifier.size(18.dp))
        } else {
            IconBadge(icon, tint)
            Gap(10)
            Text(title, style = HL.type.bodyStrong, color = c.ink)
            Text(status, style = HL.type.small, color = c.inkSoft, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun IconBadge(icon: ImageVector, tint: Color) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (tint == HL.colors.ink) HL.colors.ink else tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = HL.colors
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(c.surface)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick).heightIn(min = 72.dp).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = if (enabled) c.ink else c.line, modifier = Modifier.size(22.dp))
        Gap(6)
        Text(label, style = HL.type.tag, color = if (enabled) c.ink else c.inkSoft, maxLines = 1)
    }
}

/**
 * The GTR 2e wearing the face it shows now, with the phone's time. One of the three faces is drawn from the design last
 * sent to it (what the watch really has), so the picture keeps up with the faces page. Tapping it opens the faces.
 */
@Composable
private fun WatchFace(controller: HeartlineController, level: Int?, connected: Boolean, modifier: Modifier, onPlaced: (androidx.compose.ui.layout.LayoutCoordinates) -> Unit = {}, onOpen: () -> Unit) {
    val c = HL.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    // The face can be changed on the watch (hold the face), so ask again every minute while this page is open and on
    // screen: paused with the app, so a Watch tab left open in the background doesn't keep asking the watch.
    val askScope = rememberCoroutineScope()
    LifecycleResumeEffect(connected) {
        val asking = if (connected) askScope.launch { while (true) { controller.refreshWatchFace(); delay(60_000) } } else null
        onPauseOrDispose { asking?.cancel() }
    }
    val faceId by controller.currentWatchFace.collectAsStateWithLifecycle()
    val style = dev.heartline.service.FaceStyle.byId(faceId)
    val sentDesigns by controller.sentFaceDesigns.collectAsStateWithLifecycle()
    val designs by controller.faceDesigns.collectAsStateWithLifecycle()
    val design = style?.let { sentDesigns[it] ?: designs[it] }
    val phoneFace = design?.let { dev.heartline.ui.components.rememberPhoneFace(it) }
    val faceValues = dev.heartline.ui.components.rememberFaceValues(controller)
    val builtIn = if (style != null) null else dev.heartline.service.WatchFaceSender.builtIn(faceId)
    val layers by androidx.compose.runtime.produceState<dev.heartline.ui.components.FaceLayers?>(null, builtIn?.file) {
        value = builtIn?.let { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { dev.heartline.ui.components.loadFaceLayers(context, it.file) } }
    }
    val liveHr by controller.liveHr.collectAsStateWithLifecycle()
    val steps by controller.steps.collectAsStateWithLifecycle()
    val lastHr by controller.lastHeartRate.collectAsStateWithLifecycle()
    val use24h = android.text.format.DateFormat.is24HourFormat(context)
    // Amazfit's product render of the GTR 2e, cut out with its screen cleared (kept on this phone only, not in the
    // repository); without it the watch is drawn below.
    val body = rememberWatchBody()
    val what = (style?.title ?: builtIn?.name)?.let { ", showing $it" } ?: ""
    val designAccent = design?.let { d ->
        if (d.style == dev.heartline.service.FaceStyle.CYBER) dev.heartline.service.FaceDesigns.CYBER_PALETTES.firstOrNull { it.key == d.palette }?.accent ?: d.colours.digits
        else d.colours.digits
    }?.let { Color(it) }
    val bodyW = realWatchWidth()
    val bodyH = body?.let { bodyW * it.height.toFloat() / it.width } ?: bodyW
    Box(modifier, contentAlignment = Alignment.Center) {
    Canvas(Modifier.size(bodyW, bodyH)
        .onGloballyPositioned(onPlaced)
        .clickable(onClickLabel = "Open watch faces", role = Role.Button, onClick = onOpen)
        .semantics { contentDescription = "Watch, battery ${level ?: "unknown"} percent, ${if (connected) "connected" else "not connected"}$what" }) {
        val t = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
        // The picture fills the canvas: its case where the faces pages put it (see OnWatch).
        val center = if (body != null) Offset(BODY_CX * size.width, BODY_CY * size.height) else Offset(size.width / 2, size.height / 2)
        val caseR = BODY_CASE_R * size.width
        val accent = designAccent ?: layers?.accent ?: c.pulse
        // A soft glow in the face's colour behind the watch, as on the faces pages.
        val glow = size.width / 2
        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.32f), accent.copy(alpha = 0.07f), Color.Transparent), center, glow), glow, center)
        if (body != null) {
            // Placed so its case circle sits where the drawn one would, at its exact fractional position: rounding it to
            // whole pixels moved the bezel up to 3/4 px off the face's centre, a visible step against the ticks.
            drawWatchBody(body, center, caseR)
        }
        val metal = Brush.linearGradient(listOf(Color(0xFF5E6168), Color(0xFF2C2E33), Color(0xFF121316)),
            Offset(center.x - caseR, center.y - caseR), Offset(center.x + caseR, center.y + caseR))
        val bezel = caseR * (if (body != null) 0.92f else 0.93f)
        if (body == null) {
        // Strap, fading out at the top and bottom of the page.
        val sw = caseR * 0.8f
        val strap = Color(0xFF1B1C20)
        drawRoundRect(Brush.verticalGradient(listOf(Color.Transparent, strap), 0f, center.y - caseR), Offset(center.x - sw / 2, 0f), Size(sw, center.y), CornerRadius(10.dp.toPx()))
        drawRoundRect(Brush.verticalGradient(listOf(strap, Color.Transparent), center.y + caseR, size.height), Offset(center.x - sw / 2, center.y), Size(sw, size.height - center.y), CornerRadius(10.dp.toPx()))
        // Lugs.
        // Only their rounded ends show past the case: corners stay inside the circle.
        val lw = caseR * 0.9f; val lh = caseR * 0.5f
        drawRoundRect(metal, Offset(center.x - lw / 2, center.y - caseR * 1.1f), Size(lw, lh), CornerRadius(10.dp.toPx()))
        drawRoundRect(metal, Offset(center.x - lw / 2, center.y + caseR * 1.1f - lh), Size(lw, lh), CornerRadius(10.dp.toPx()))
        // The two pushers on the right; the top one has the red ring.
        for ((deg, red) in listOf(-36f to true, 36f to false)) {
            rotate(deg, center) {
                val px = center.x + caseR - 3.dp.toPx()
                drawRoundRect(Color(0xFF26282C), Offset(px, center.y - 11.dp.toPx()), Size(12.dp.toPx(), 22.dp.toPx()), CornerRadius(4.dp.toPx()))
                drawRoundRect(Color(0xFF3A3C41), Offset(px + 9.dp.toPx(), center.y - 10.dp.toPx()), Size(3.dp.toPx(), 20.dp.toPx()), CornerRadius(2.dp.toPx()))
                if (red) drawRoundRect(Color(0xFFC8352B), Offset(px + 4.dp.toPx(), center.y - 11.dp.toPx()), Size(2.5.dp.toPx(), 22.dp.toPx()))
            }
        }
        // Case, bezel with its printed marks, then the screen.
        drawCircle(metal, caseR, center)
        drawCircle(Color.White.copy(alpha = 0.14f), caseR - 0.8.dp.toPx(), center, style = Stroke(1.dp.toPx()))
        drawCircle(Color(0xFF09090A), bezel, center)
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0 - 90)
            val major = i % 3 == 0
            val r0 = bezel * (if (major) 0.925f else 0.95f); val r1 = bezel * 0.985f
            drawLine(Color.White.copy(alpha = if (major) 0.85f else 0.4f), Offset(center.x + (r0 * cos(a)).toFloat(), center.y + (r0 * sin(a)).toFloat()),
                Offset(center.x + (r1 * cos(a)).toFloat(), center.y + (r1 * sin(a)).toFloat()), (if (major) 1.8f else 1.1f).dp.toPx())
        }
        }
        // Lined up by eye on the picture with tools/face-align.html (9 Dec): the face's edge at 322 px, where the bezel
        // ticks start at 344, so its 12 hour ticks sit just inside the bezel's.
        val face = caseR * (if (body != null) FACE_OF_CASE else 0.82f)
        val glass = {
            // A faint reflection across the glass, from the upper left.
            drawCircle(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.11f), Color.Transparent, Color.Transparent),
                Offset(center.x - bezel, center.y - bezel), Offset(center.x + bezel * 0.4f, center.y + bezel * 0.4f)), bezel, center)
        }
        if (design != null && phoneFace != null) {
            drawPhoneFace(phoneFace, design, t, center, face, faceValues + (level?.let { mapOf("battery" to "$it") } ?: emptyMap()), use24h)
            if (!connected) drawCircle(Color.Black.copy(alpha = 0.45f), face, center)
            glass()
            return@Canvas
        }
        if (design != null) {
            // Still being drawn (rare now: drawn faces are kept): black, as the screen, rather than the stand-in face,
            // which flashed for a moment on coming back from the faces page
            drawCircle(Color.Black, face, center)
            glass()
            return@Canvas
        }
        layers?.let { l ->
            // The face the watch shows, drawn from its own layers with the time and numbers moving.
            val values = buildMap {
                // Live while streaming, else the watch's newest all-day reading, as its face shows its last one.
                (liveHr.bpm ?: lastHr)?.let { put("heart", "$it") }
                steps?.let { put("steps", "${it.steps}") }
                level?.let { put("battery", "$it") }
                val today = java.time.LocalDate.now()
                put("day", "%02d".format(today.dayOfMonth))
                put("weekday", today.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH).uppercase())
                put("daymonth", "%02d.%02d".format(today.dayOfMonth, today.monthValue))
                steps?.calories?.let { put("calories", "$it") }
            }
            drawFaceLayers(l, t, center, face, values, use24h)
            if (!connected) drawCircle(Color.Black.copy(alpha = 0.45f), face, center)
            glass()
            return@Canvas
        }
        drawCircle(if (c.isDark) Color.Black else Color(0xFF15151A), face, center)
        // Hour marks.
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0 - 90)
            val o = face * 0.88f; val inner = face * (if (i % 3 == 0) 0.72f else 0.8f)
            drawLine(Color.White.copy(alpha = if (i % 3 == 0) 0.9f else 0.45f), Offset(center.x + (inner * cos(a)).toFloat(), center.y + (inner * sin(a)).toFloat()),
                Offset(center.x + (o * cos(a)).toFloat(), center.y + (o * sin(a)).toFloat()), (if (i % 3 == 0) 2.2f else 1.4f).dp.toPx(), cap = StrokeCap.Round)
        }
        fun hand(deg: Double, len: Float, w: Float, col: Color) {
            val a = Math.toRadians(deg - 90)
            drawLine(col, center, Offset(center.x + (len * cos(a)).toFloat(), center.y + (len * sin(a)).toFloat()), w, cap = StrokeCap.Round)
        }
        hand((t.hour % 12 + t.minute / 60.0) * 30, face * 0.48f, 3.2.dp.toPx(), Color.White)
        hand((t.minute + t.second / 60.0) * 6, face * 0.68f, 2.4.dp.toPx(), Color.White)
        hand(t.second * 6.0, face * 0.74f, 1.2.dp.toPx(), c.pulse)
        drawCircle(c.pulse, 2.6.dp.toPx(), center)
        if (!connected) drawCircle(Color.Black.copy(alpha = 0.45f), face, center)
        glass()
    }
    }
}

/**
 * The watch picture in the app's assets: its bezel centre as fractions of its width and height, and the radius that
 * [WatchFace] calls the case as a fraction of its width (the face's 322 px edge / 0.81066). The centre is where the
 * middle lines of all 12 bezel ticks meet: 482.96, 530.97 of 965 x 1061 px, measured from the picture's top-left edge
 * (each tick lies within 0.015 deg of its hour, 353.5 px out).
 */
private const val BODY_ASSET = "watch/gtr2e.png"
/** The face's radius as a share of the picture's case radius (see the note in [WatchFace]). */
const val FACE_OF_CASE = 0.81066f
internal const val BODY_CX = 0.50048f
internal const val BODY_CY = 0.50045f
internal const val BODY_CASE_R = 0.41161f

/** One fact about the watch under its picture: the value, and what it is below. */
@Composable
private fun WatchStat(value: String, label: String, modifier: Modifier = Modifier) {
    val c = HL.colors
    Column(modifier) {
        Text(value, style = HL.type.bodyStrong, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(label, style = HL.type.small, color = c.inkSoft)
    }
}

/** Every ready-made theme as a small preview of the app in it; tap to switch. */
@Composable
fun ThemeGallery(selected: ThemeMode, onPick: (ThemeMode) -> Unit) {
    val c = HL.colors
    Text("Theme", style = HL.type.label, color = c.inkSoft)
    Gap(8)
    THEMES.chunked(2).forEach { row ->
        // Equal tiles: each row is as tall as its taller tile, and descriptions always take two lines.
        Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { info ->
                val on = info.mode == selected
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(c.surface)
                        .border(if (on) 2.dp else 1.dp, if (on) c.pulse else Color.Transparent, RoundedCornerShape(16.dp))
                        .selectable(on, role = Role.RadioButton) { onPick(info.mode) }.padding(10.dp),
                ) {
                    if (info.mode == ThemeMode.SYSTEM) Row(Modifier.fillMaxWidth().aspectRatio(1.35f).clip(RoundedCornerShape(10.dp))) {
                        ThemePreview(paletteFor(ThemeMode.LIGHT, false), Modifier.weight(1f).fillMaxHeight())
                        ThemePreview(paletteFor(ThemeMode.DARK, true), Modifier.weight(1f).fillMaxHeight())
                    } else ThemePreview(paletteFor(info.mode, false), Modifier.fillMaxWidth().aspectRatio(1.35f).clip(RoundedCornerShape(10.dp)))
                    Gap(8)
                    Text(info.name, style = HL.type.bodyStrong, color = c.ink)
                    Text(info.about, style = HL.type.caption, color = c.inkSoft, minLines = 2, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

/** A tiny sketch of the Today page in palette [p]: header band, a big number, two cards and a tab bar. */
@Composable
private fun ThemePreview(p: Palette, modifier: Modifier) {
    Canvas(modifier.background(p.paper)) {
        val w = size.width; val h = size.height; val u = w / 20
        drawRect(p.wash, size = Size(w, h * 0.42f))
        drawRoundRect(p.ink, Offset(u * 1.5f, u * 2), Size(u * 5, u * 4.2f), androidx.compose.ui.geometry.CornerRadius(u / 2))
        drawRoundRect(p.inkSoft.copy(alpha = 0.6f), Offset(u * 7.5f, u * 4.6f), Size(u * 6, u * 0.9f), androidx.compose.ui.geometry.CornerRadius(u))
        listOf(p.sleepDeep, p.pulse, p.ok).forEachIndexed { i, col ->
            drawRoundRect(col, Offset(u * 1.5f + i * u * 5.8f, h * 0.36f), Size(u * 4.8f, u * 0.7f), androidx.compose.ui.geometry.CornerRadius(u))
        }
        repeat(2) { i ->
            val x = u * 1.2f + i * u * 9f; val y = h * 0.5f
            drawRoundRect(p.surface, Offset(x, y), Size(u * 8.4f, h * 0.3f), androidx.compose.ui.geometry.CornerRadius(u))
            drawRoundRect(p.line, Offset(x, y), Size(u * 8.4f, h * 0.3f), androidx.compose.ui.geometry.CornerRadius(u), style = Stroke(1f))
            drawCircle(if (i == 0) p.sleepDeep else p.pulse, u * 0.6f, Offset(x + u * 1.3f, y + u * 1.3f))
            drawRoundRect(p.ink, Offset(x + u * 0.9f, y + u * 2.4f), Size(u * 4f, u * 1.4f), androidx.compose.ui.geometry.CornerRadius(u / 3))
        }
        drawRect(p.paper, Offset(0f, h * 0.86f), Size(w, h * 0.14f))
        repeat(5) { i -> drawCircle(if (i == 0) p.pulse else p.inkSoft.copy(alpha = 0.6f), u * 0.5f, Offset(w * (i + 0.5f) / 5, h * 0.93f)) }
    }
}

/** Send a test notification, shown as any app. */
@Composable
fun SendNotificationScreen(controller: HeartlineController, nav: Navigator) {
    val conn by controller.connection.collectAsStateWithLifecycle()
    Screen("Send to your wrist", onBack = { nav.pop() }, subtitle = "A test notification, shown as the app you pick.") {
        NotifyComposer(controller, conn.state == LinkState.CONNECTED)
    }
}

/** Amazfit's picture of the GTR 2e with its screen cleared, or null when this build has none (kept off the repo). */
@Composable
fun rememberWatchBody(): androidx.compose.ui.graphics.ImageBitmap? {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember {
        runCatching { context.assets.open(BODY_ASSET).use { android.graphics.BitmapFactory.decodeStream(it) }?.asImageBitmap() }.getOrNull()
    }
}

/**
 * Draws the watch picture with its case circle of radius [caseR] round [center], at its exact fractional position:
 * rounding it to whole pixels moved the bezel up to 3/4 px off the face's centre, a visible step against the ticks.
 */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawWatchBody(body: androidx.compose.ui.graphics.ImageBitmap, center: Offset, caseR: Float) {
    val k = caseR / (BODY_CASE_R * body.width)
    withTransform({
        translate(center.x - BODY_CX * body.width * k, center.y - BODY_CY * body.height * k)
        scale(k, k, Offset.Zero)
    }) {
        drawImage(body, IntOffset.Zero, IntSize(body.width, body.height), IntOffset.Zero, IntSize(body.width, body.height),
            filterQuality = androidx.compose.ui.graphics.FilterQuality.High)
    }
}
