package dev.heartline.ui.screens.watch

import dev.heartline.ui.components.charts.of
import dev.heartline.ui.components.faces.FaceLayers
import dev.heartline.ui.components.faces.drawFaceLayers
import dev.heartline.ui.components.faces.drawPhoneFace
import dev.heartline.ui.components.faces.loadFaceLayers
import dev.heartline.ui.components.faces.rememberFaceValues
import dev.heartline.ui.components.faces.rememberPhoneFace
import dev.heartline.ui.components.map.values
import dev.heartline.ui.components.scenes.HeroNumber
import dev.heartline.ui.components.scenes.Pictures
import dev.heartline.ui.components.scenes.Scene
import dev.heartline.ui.components.scenes.glow
import dev.heartline.ui.components.scenes.rememberNow
import dev.heartline.ui.components.scenes.rememberScenePicture
import dev.heartline.ui.components.scenes.scenery
import dev.heartline.ui.screens.BelowFold
import dev.heartline.ui.screens.Fold
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.Gutter
import dev.heartline.ui.screens.NavGroup
import dev.heartline.ui.screens.Screen
import dev.heartline.ui.screens.ScrollPage
import dev.heartline.ui.screens.agoOf
import dev.heartline.ui.screens.faces.WatchHeader
import dev.heartline.ui.screens.faces.realFaceSize
import dev.heartline.ui.screens.faces.realWatchWidth
import dev.heartline.ui.screens.section
import android.graphics.BitmapFactory
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.app.LinkState
import dev.heartline.service.faces.FaceDesigns
import dev.heartline.service.faces.FaceStyle
import dev.heartline.service.faces.WatchFaceSender
import dev.heartline.service.ai.AiSection
import dev.heartline.ui.Icons
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.THEMES
import dev.heartline.ui.theme.ThemeMode
import dev.heartline.ui.theme.forPage
import dev.heartline.ui.theme.paletteFor
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    var top by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var watch by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val watchBox = top?.takeIf { it.isAttached }?.let { t ->
        watch?.takeIf { it.isAttached }?.let {
            val body = t.localBoundingBoxOf(it, clipBounds = false)
            Rect(body.topLeft + Offset(body.width * BODY_CX, body.height * BODY_CY), body.width * BODY_CASE_R)
        }
    }

    ScrollPage {
        Column(Modifier.fillMaxWidth().scenery(Scene.WATCH, focus = watchBox, fabric = rememberScenePicture(Pictures.watch)?.bitmap).onGloballyPositioned { top = it }) {
            WatchHeader("Watch") { WatchPill(conn.state, onPicture = false) { ink -> Text(conn.state.words, style = HL.type.rowTitle, color = ink, maxLines = 1) } }
            Column(Modifier.fillMaxWidth().padding(horizontal = Gutter)) {
                // ---- The watch ----
                // The watch itself at its real size, wearing the face it shows now, where the faces pages show it.
                WatchFace(controller, battery?.level, connected, Modifier.fillMaxWidth(), onPlaced = { watch = it }) { nav.push(Route.WatchFaces) }
                HeroNumber(AnnotatedString(battery?.level?.toString() ?: "–"), if (battery?.charging == true) "% battery, charging" else "% battery",
                    Modifier.semantics(mergeDescendants = true) {})
                Gap(8)
                val worn by controller.currentWatchFace.collectAsStateWithLifecycle()
                val sentFaces by controller.sentFaceDesigns.collectAsStateWithLifecycle()
                val others by controller.otherWatchFaces.collectAsStateWithLifecycle()
                Text((device?.model ?: "Amazfit GTR 2e") + (WatchFaceSender.styleOn(worn, FaceStyle.GLASS in sentFaces)?.title ?: WatchFaceSender.builtIn(worn)?.name ?: others.firstOrNull { it.id == worn }?.name)?.let { ", wearing $it" }.orEmpty(),
                    style = HL.type.lead, color = c.inkSoft)
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = Gutter)) {
            Gap(14)
            KeepRunningBanner(controller) { nav.push(Route.KeepRunning) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickAction(Icons.find, "Find watch", connected, Modifier.weight(1f)) { controller.vibrate() }
                QuickAction(Icons.sync, if (sync.running) "Syncing" else "Sync now", connected && !sync.running, Modifier.weight(1f)) { controller.syncNow() }
                QuickAction(Icons.clock, "Set clock", connected, Modifier.weight(1f)) { controller.setWatchClock() }
                QuickAction(Icons.send, "Send", connected, Modifier.weight(1f)) { nav.push(Route.SendToWatch) }
            }

            val brain = aiSetup.section(AiSection.ASSISTANT).main
            val agps by controller.agps.collectAsStateWithLifecycle()
            val watchFace by controller.watchFace.collectAsStateWithLifecycle()
            @Composable fun line() = HorizontalDivider(color = c.line)
            // ---- On the watch ----
            Heading("On the watch")
            NavGroup {
                IconRow(Icons.palette, "Watch faces", watchFace.message?.takeIf { !watchFace.failed }, c.pulse) { nav.push(Route.WatchFaces) }; line()
                IconRow(Icons.alarm, "Alarms", alarms.count { a -> a.enabled }.let { n -> if (n == 0) "None on" else "$n on" }, c.warn) { nav.push(Route.Alarms) }; line()
                IconRow(Icons.gear, "Settings", null) { nav.push(Route.WatchSettings) }; line()
                IconRow(Icons.grid, "Apps", null) { nav.push(Route.WatchMenu) }; line()
                IconRow(Icons.vibrate, "Vibration", null) { nav.push(Route.Vibration) }; line()
                IconRow(Icons.gps, "GPS assist", when {
                    agps.running -> "Updating"
                    agps.signedInAs == null -> "Needs a sign-in"
                    agps.validUntil?.let { t -> t > System.currentTimeMillis() / 1000 } == true -> "Up to date"
                    else -> "Out of date"
                }, c.oxygen) { nav.push(Route.Agps) }
            }
            BelowFold {
                // ---- What it writes down ----
                Heading("The watch's log")
                NavGroup {
                    IconRow(Icons.battery, "Battery", battery?.level?.let { l -> "$l%" }, c.ok) { nav.push(Route.Battery) }; line()
                    IconRow(Icons.today, "Screen", "Wake-ups", c.warn) { nav.push(Route.ScreenUse) }; line()
                    IconRow(Icons.bell, "Who buzzes your wrist", null, c.pulse) { nav.push(Route.WhoWrote) }; line()
                    IconRow(Icons.list, "Watch diary", "Touches, movements", c.oxygen) { nav.push(Route.Diary) }; line()
                    IconRow(Icons.trends, "Numbers", null, c.sleepDeep) { nav.push(Route.Numbers) }
                }
                // ---- Assistant ----
                Heading("Assistant")
                NavGroup {
                    IconRow(Icons.mic, "Alexa button", if (!aiSetup.ready(AiSection.ASSISTANT)) "Set up"
                        else "${turns.size} question${if (turns.size == 1) "" else "s"}" + (brain?.model?.let { m -> ", " + m.substringAfterLast('/').removeSuffix(":free") } ?: ""), c.pulse) { nav.push(Route.Alexa) }; line()
                    IconRow(Icons.sparkle, "AI insights", null, c.sleepDeep) { nav.push(Route.Insights) }; line()
                    IconRow(Icons.wave, "AI models", aiSetup.providers.sumOf { p -> p.keys.size }.let { k -> "$k key${if (k == 1) "" else "s"}" }) { nav.push(Route.AiModels) }
                }
            }

            BelowFold(after = 2) {
                // ---- From the phone ----
                Heading("From your phone")
                NavGroup {
                    IconRow(Icons.bell, "Notifications", if (prefs.forwarding.enabled) "On" else "Off", c.pulse) { nav.push(Route.Forwarding) }; line()
                    IconRow(Icons.calendar, "Calendar", if (!reminders.enabled) "Off" else "${reminders.upcoming.size} coming up", c.sleepDeep) { nav.push(Route.Reminders) }; line()
                    IconRow(Icons.cloud, "Weather", if (!weather.enabled) "Off" else listOfNotNull(weather.place?.name, weather.tempC?.let { t -> "$t°" }).joinToString(", ").ifEmpty { "On" }, c.oxygen) { nav.push(Route.Weather) }; line()
                    IconRow(Icons.music, "Music and find phone", if (phone.musicEnabled) "On" else "Off", c.ok) { nav.push(Route.PhoneLink) }
                }
                // ---- You and the app ----
                Heading("You and the app")
                NavGroup {
                    IconRow(Icons.person, "Your profile", prefs.profile.age?.let { a -> "$a years" + (prefs.profile.weightKg?.let { w -> ", ${w.toInt()} kg" } ?: "") } ?: "Add your age") { nav.push(Route.Profile) }; line()
                    IconRow(Icons.palette, "Look and units", THEMES.first { t -> t.mode == prefs.theme }.name) { nav.push(Route.Preferences) }; line()
                    IconRow(Icons.share, "Health Connect", if (hc.enabled) "Sharing" else "Off", c.ok) { nav.push(Route.HealthConnect) }; line()
                    IconRow(Icons.data, "Export and backup", null) { nav.push(Route.Data) }; line()
                    IconRow(Icons.send, "Notes", null) { nav.push(Route.Notes) }; line()
                    IconRow(Icons.battery, "Keep running", if (bg.batteryUnrestricted && bg.notificationAccess) "All set" else "Needs attention", if (bg.batteryUnrestricted && bg.notificationAccess) c.ok else c.warn) { nav.push(Route.KeepRunning) }; line()
                    IconRow(Icons.wave, "Sensors lab", null, c.pulse) { nav.push(Route.Sensors) }; line()
                    IconRow(Icons.list, "Activity log", null) { nav.push(Route.Events) }
                }
                // ---- Connection ----
                Gap(18)
                conn.error?.let { Text(it, style = HL.type.small, color = c.pulse); Gap(8) }
                Fold("Connection", status = if (connected) "Connected" else null, startOpen = !connected && !busy) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        WatchStat(battery?.lastCharged ?: "–", "Last charged", Modifier.weight(1.4f))
                        WatchStat(device?.firmware ?: "–", "Firmware", Modifier.weight(1f))
                    }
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
                        Text("Paused so Zepp can connect, until ${epochClock(paused / 1000.0)}", style = HL.type.bodyStrong, color = c.ink)
                        Gap(4)
                        MutedText("Open Zepp now; it finds the watch within a minute. Close Zepp before the pause ends, or the two apps take turns with the watch.")
                        Gap(10)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton("Reconnect now", { controller.pauseLink(null) }, Modifier.weight(1f))
                            PillButton("15 min more", {
                                controller.pauseLink(((paused - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(0) + 15)
                            }, Modifier.weight(1f), style = ButtonStyle.QUIET, tall = true)
                        }
                    }
                    sync.lastActivity?.let { Gap(10); MutedText("Synced ${agoOf(it)}" + (prefs.watchMac?.let { m -> ", $m" } ?: "")) }
                }
            }
            Gap(28)
        }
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
private fun WatchFace(controller: HeartlineController, level: Int?, connected: Boolean, modifier: Modifier, onPlaced: (LayoutCoordinates) -> Unit = {}, onOpen: () -> Unit) {
    val c = HL.colors
    val context = LocalContext.current
    val now by rememberNow()
    // The face can be changed on the watch (hold the face), so ask again every minute while this page is open and on
    // screen: paused with the app, so a Watch tab left open in the background doesn't keep asking the watch.
    val askScope = rememberCoroutineScope()
    LifecycleResumeEffect(connected) {
        val asking = if (connected) askScope.launch { while (true) { controller.refreshWatchFace(); delay(60_000) } } else null
        onPauseOrDispose { asking?.cancel() }
    }
    val faceId by controller.currentWatchFace.collectAsStateWithLifecycle()
    val sentDesigns by controller.sentFaceDesigns.collectAsStateWithLifecycle()
    val style = WatchFaceSender.styleOn(faceId, FaceStyle.GLASS in sentDesigns)
        ?.let { if (it.weave) WatchFaceSender.sentTo(it, sentDesigns)?.style ?: it else it }
    val designs by controller.faceDesigns.collectAsStateWithLifecycle()
    val design = style?.let { sentDesigns[it] ?: designs[it] }
    val phoneFace = design?.let { rememberPhoneFace(it) }
    val faceValues = rememberFaceValues(controller)
    val builtIn = if (style != null) null else WatchFaceSender.builtIn(faceId)
    val layers by produceState<FaceLayers?>(null, builtIn?.file) {
        value = builtIn?.let { withContext(Dispatchers.IO) { loadFaceLayers(context, it.file) } }
    }
    val liveHr by controller.liveHr.collectAsStateWithLifecycle()
    val steps by controller.steps.collectAsStateWithLifecycle()
    val lastHr by controller.lastHeartRate.collectAsStateWithLifecycle()
    val use24h = DateFormat.is24HourFormat(context)
    // Amazfit's product render of the GTR 2e, cut out with its screen cleared (kept on this phone only, not in the
    // repository); without it the watch is drawn below.
    val body = rememberWatchBody()
    val what = (style?.title ?: builtIn?.name)?.let { ", showing $it" } ?: ""
    val designAccent = design?.let { d ->
        if (d.style == FaceStyle.CYBER) FaceDesigns.CYBER_PALETTES.firstOrNull { it.key == d.palette }?.accent ?: d.colours.digits
        else d.colours.digits
    }?.let { Color(it) }
    val bodyW = realWatchWidth()
    val bodyH = body?.let { bodyW * it.height.toFloat() / it.width } ?: bodyW
    Box(modifier, contentAlignment = Alignment.Center) {
    Canvas(Modifier.size(bodyW, bodyH)
        .onGloballyPositioned(onPlaced)) {
        val t = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalTime()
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
                val today = LocalDate.now()
                put("day", "%02d".format(today.dayOfMonth))
                put("weekday", today.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).uppercase())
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
    // Only the round screen answers a tap, so the ripple is a circle over the face and not the picture's square.
    val d = realFaceSize()
    val cx = if (body != null) BODY_CX else 0.5f; val cy = if (body != null) BODY_CY else 0.5f
    Box(Modifier.size(bodyW, bodyH)) {
        Box(Modifier.offset(bodyW * cx - d / 2, bodyH * cy - d / 2).size(d).clip(CircleShape)
            .clickable(onClickLabel = "Open watch faces", role = Role.Button, onClick = onOpen)
            .semantics { contentDescription = "Watch, battery ${level ?: "unknown"} percent, ${if (connected) "connected" else "not connected"}$what" })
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

/** The themes as wide tiles, each showing a picture against that theme's page; tap to switch. */
@Composable
fun ThemeGallery(selected: ThemeMode, onPick: (ThemeMode) -> Unit) {
    val c = HL.colors
    // A picture whose page shows the theme at its plainest: the sunset's plum, black, a clear morning, the lake at night.
    val shown = mapOf(ThemeMode.DARK to (Pictures.today(64, 18f) to Pictures.seaHue(18f)), ThemeMode.BLACK to (Pictures.heart(70) to Pictures.HEART_HUE),
        ThemeMode.LIGHT to (Pictures.today(64, 9f) to Pictures.seaHue(9f)), ThemeMode.SYSTEM to (Pictures.sleep(85) to Pictures.SLEEP_HUE))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        THEMES.forEach { info ->
            val on = info.mode == selected
            val (id, hue) = shown.getValue(info.mode)
            val p = paletteFor(info.mode, true).forPage(hue)
            val picture = rememberScenePicture(id, small = true)?.bitmap
            val shape = RoundedCornerShape(20.dp)
            Box(Modifier.fillMaxWidth().height(120.dp).clip(shape).background(p.paper)
                .border(if (on) 2.5.dp else 1.dp, if (on) c.ink else c.line, shape)
                .selectable(on, role = Role.RadioButton) { onPick(info.mode) }) {
                if (picture != null) Image(picture, null, contentScale = ContentScale.Crop,
                    alignment = BiasAlignment(0f, -0.2f),
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.52f)
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent { drawContent(); drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.6f to Color.Black), blendMode = BlendMode.DstIn) })
                Column(Modifier.align(Alignment.CenterStart).padding(start = 18.dp).fillMaxWidth(0.52f)) {
                    Text(info.name, style = HL.type.section, color = p.ink)
                    Text(info.about, style = HL.type.small, color = p.inkSoft)
                }
            }
        }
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

/** Amazfit's picture of the GTR 2e with its screen cleared; null while it is read, and in a build that has none (kept off the repo). */
@Composable
fun rememberWatchBody(): ImageBitmap? {
    val context = LocalContext.current
    return produceState(watchBody) {
        if (value == null) value = withContext(Dispatchers.Default) {
            runCatching { context.assets.open(BODY_ASSET).use { BitmapFactory.decodeStream(it) }?.asImageBitmap() }.getOrNull()
        }?.also { watchBody = it }
    }.value
}
private var watchBody: ImageBitmap? = null

/**
 * Draws the watch picture with its case circle of radius [caseR] round [center], at its exact fractional position:
 * rounding it to whole pixels moved the bezel up to 3/4 px off the face's centre, a visible step against the ticks.
 */
fun DrawScope.drawWatchBody(body: ImageBitmap, center: Offset, caseR: Float) {
    val k = caseR / (BODY_CASE_R * body.width)
    withTransform({
        translate(center.x - BODY_CX * body.width * k, center.y - BODY_CY * body.height * k)
        scale(k, k, Offset.Zero)
    }) {
        drawImage(body, IntOffset.Zero, IntSize(body.width, body.height), IntOffset.Zero, IntSize(body.width, body.height),
            filterQuality = FilterQuality.High)
    }
}
