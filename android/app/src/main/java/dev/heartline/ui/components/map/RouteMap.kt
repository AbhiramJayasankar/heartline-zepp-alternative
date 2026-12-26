package dev.heartline.ui.components.map

import dev.heartline.ui.components.charts.FullscreenDialog
import dev.heartline.ui.components.charts.FullscreenTitle
import dev.heartline.ui.components.charts.label
import dev.heartline.ui.components.ecgPaper
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.heartline.app.capture.MapView
import dev.heartline.app.RoutePoint
import dev.heartline.app.SeriesPoint
import dev.heartline.app.capture.TileId
import dev.heartline.app.capture.TileStore
import dev.heartline.app.capture.fitRoute
import dev.heartline.app.capture.panned
import dev.heartline.app.capture.screenOf
import dev.heartline.app.capture.visibleTiles
import dev.heartline.app.capture.zoomed
import dev.heartline.ui.theme.HL
import java.io.File
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A stretch of the route, by time from the workout's start: running (true) or walking. */
data class RouteBout(val start: Int, val end: Int, val running: Boolean, val riding: Boolean = false)

/** A lap to pick out on the map: its name, its span in seconds from the session's start, and a line of its figures. */
data class MapLap(val name: String, val start: Double, val end: Double, val summary: String)

/** One cache of OpenStreetMap tiles for the app, under its cache folder (Android may clear it; it refills on demand). */
private object OsmTiles {
    @Volatile private var store: TileStore? = null
    fun get(context: Context): TileStore = store ?: synchronized(this) {
        store ?: TileStore(File(context.cacheDir, "osm-tiles"), "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
            "Heartline/0.9 (Android fitness app)").also { store = it }
    }
}

private const val MAP_PREFS = "route_map"
private const val TILES_ON = "tiles"

/**
 * The workout's GPS track, on an OpenStreetMap map or, with the map turned off, on ECG paper so nothing leaves the
 * phone. Map tiles are fetched from tile.openstreetmap.org, which sees the area being looked at (not the track), and
 * are kept in the app's cache. With [bouts], running is drawn in the running colour and walking in the walking colour,
 * as on the capture charts; [lapPoint] marks where laps start and end.
 *
 * On the page, two fingers move and zoom the map so one finger still scrolls the page. Full screen (its button, or a
 * double tap) takes one finger, pinch, double tap and zoom buttons, and with [laps] picks out one lap at a time.
 *
 * Under it, a scrubber moves a marker along the route through the session's time (or plays it back), reading out the
 * time, distance, speed, heart rate ([hr], seconds from the start like [RoutePoint.t]) and altitude there. With [other]
 * (the watch's track beside the phone's, [routeName]) the map switches between the two or overlays them. The route
 * can be coloured by activity ([bouts]), heart rate, speed or altitude, and kilometre marks are numbered along it.
 */
@Composable
fun RouteMap(route: List<RoutePoint>, modifier: Modifier = Modifier, bouts: List<RouteBout> = emptyList(),
             laps: List<MapLap> = emptyList(), lapPoint: Pair<Double, Double>? = null, title: String = "Route",
             routeName: String = "Phone GPS", other: MapTrack? = null, hr: List<SeriesPoint> = emptyList(), startEpoch: Long? = null) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(MAP_PREFS, Context.MODE_PRIVATE) }
    var tilesOn by remember { mutableStateOf(prefs.getBoolean(TILES_ON, true)) }
    var full by remember { mutableStateOf(false) }
    val toggle = { tilesOn = !tilesOn; prefs.edit().putBoolean(TILES_ON, tilesOn).apply() }
    val main = remember(route) { TrackInfo(route) }
    val second = remember(other) { other?.points?.takeIf { it.size >= 60 }?.let { TrackInfo(it) } }
    val colourings = remember(bouts, hr, main) {
        listOfNotNull(if (bouts.isNotEmpty()) MapColouring.ACTIVITY else MapColouring.PLAIN, MapColouring.HEART.takeIf { hr.size >= 10 },
            MapColouring.SPEED, MapColouring.ALTITUDE.takeIf { main.hasAlt })
    }
    val state = remember(route) { MapState(colourings.first()) }
    val active = if (state.source == MapSource.OTHER && second != null) second else main
    val values = remember(active, state.colouring, hr) { active.values(state.colouring, hr) }
    val range = remember(values) { values?.let(::valueRange) }
    val look = MapLook(state, main, second, bouts, values, range)
    if (full) FullscreenMap(title, look, laps, lapPoint, tilesOn, toggle, routeName, other?.name, hr, startEpoch, colourings) { full = false }
    Column(modifier.fillMaxWidth()) {
        MapArea(look, lapPoint, tilesOn, toggle, Modifier.fillMaxWidth().aspectRatio(1.25f).clip(RoundedCornerShape(8.dp)),
            fullscreen = false, selected = null, onExpand = { full = true })
        if (route.size >= 10) {
            Spacer(Modifier.height(10.dp))
            MapControls(state, main, routeName, second, other?.name, hr, startEpoch, colourings, range)
        }
    }
}

/** Everything the map draws from: the choices, the tracks, the activity bouts and the colour values with their scale. */
private class MapLook(val state: MapState, val main: TrackInfo, val other: TrackInfo?, val bouts: List<RouteBout>,
                      val values: DoubleArray?, val range: Pair<Double, Double>?) {
    val active: TrackInfo get() = if (state.source == MapSource.OTHER && other != null) other else main
}

/** The map full screen: one finger moves it, pinch or double tap zooms, the scrubber, and a row of laps picks one out. */
@Composable
private fun FullscreenMap(title: String, look: MapLook, laps: List<MapLap>, lapPoint: Pair<Double, Double>?,
                          tilesOn: Boolean, toggle: () -> Unit, routeName: String, otherName: String?, hr: List<SeriesPoint>,
                          startEpoch: Long?, colourings: List<MapColouring>, onClose: () -> Unit) {
    val c = HL.colors
    var selected by remember { mutableStateOf<MapLap?>(null) }
    FullscreenDialog(onClose) {
        Column(Modifier.fillMaxSize().background(c.paper)
            .padding(WindowInsets.safeDrawing.asPaddingValues())) {
            FullscreenTitle(title, "Close the map", onClose, Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp))
            MapArea(look, lapPoint, tilesOn, toggle, Modifier.fillMaxWidth().weight(1f).clipToBounds(), fullscreen = true, selected = selected, onExpand = {})
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                if (look.main.points.size >= 10) MapControls(look.state, look.main, routeName, look.other, otherName, hr, startEpoch, colourings, look.range)
                if (laps.isNotEmpty()) {
                    val lapPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChoiceChip("All laps", selected == null, lapPadding) { selected = null }
                        laps.forEach { l -> ChoiceChip(l.name, selected == l, lapPadding) { selected = if (selected == l) null else l } }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(selected?.summary ?: "Pick a lap to see it on its own.", style = HL.type.small, color = if (selected == null) c.inkSoft else c.ink,
                        modifier = Modifier.heightIn(min = 36.dp))
                }
            }
        }
    }
}


@Composable
private fun MapArea(look: MapLook, lapPoint: Pair<Double, Double>?, tilesOn: Boolean, toggle: () -> Unit,
                    modifier: Modifier, fullscreen: Boolean, selected: MapLap?, onExpand: () -> Unit) {
    val c = HL.colors
    val context = LocalContext.current
    val state = look.state
    val route = look.active.points
    val both = state.source == MapSource.BOTH && look.other != null
    var size by remember { mutableStateOf(IntSize.Zero) }
    // The part to fit: the picked lap, else the whole route (both tracks when both are shown).
    val shown = remember(route, selected, both) {
        selected?.let { l -> route.filter { it.t >= l.start - 1 && it.t <= l.end + 1 } }?.takeIf { it.size >= 2 }
            ?: if (both) route + look.other!!.points else route
    }
    val points = remember(shown) { shown.map { it.lat to it.lon } }
    var view by remember(route, size, selected, both) { mutableStateOf(if (size.width > 0 && points.size >= 2) fitRoute(points, size.width, size.height, (size.width / 12).coerceAtLeast(1)) else null) }
    val fitted = remember(route, size, selected, both) { view }
    val tiles = remember { mutableStateMapOf<TileId, ImageBitmap>() }
    val tm = rememberTextMeasurer()
    val store = remember { OsmTiles.get(context) }
    val v = view
    val placed = if (tilesOn && v != null) visibleTiles(v, size.width, size.height) else emptyList()
    LaunchedEffect(placed.map { it.id }.toSet(), tilesOn) {
        for (p in placed) if (p.id !in tiles) launch {
            store.tile(p.id)?.let { bytes -> withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() } }?.let { tiles[p.id] = it }
        }
    }
    // While scrubbing or playing, the marker stays in view: the map moves when it nears an edge.
    LaunchedEffect(state.follow) {
        val at = state.at ?: return@LaunchedEffect
        val cur = view ?: return@LaunchedEffect
        val (lat, lon) = look.active.positionAt(at) ?: return@LaunchedEffect
        val (x, y) = screenOf(lat, lon, cur, size.width, size.height)
        val mx = size.width * 0.12f; val my = size.height * 0.12f
        if (x < mx || x > size.width - mx || y < my || y > size.height - my) view = cur.panned(size.width / 2f - x, size.height / 2f - y)
    }
    // Dark themes: the light map inverted and greyed, so it sits under the track like the paper does.
    val filter = remember(c.isDark) {
        if (!c.isDark) null else ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
            -0.6f, -0.25f, -0.1f, 0f, 230f,
            -0.25f, -0.6f, -0.1f, 0f, 230f,
            -0.25f, -0.25f, -0.45f, 0f, 225f,
            0f, 0f, 0f, 1f, 0f)))
    }
    fun zoomBy(f: Float) { view?.let { cur -> view = cur.zoomed(f, size.width / 2f, size.height / 2f, size.width, size.height, minZoom = 3.0, maxZoom = 19.0) } }
    // The track on the screen, kept until the map moves or its colours change, so a tile arriving or a finger on the scrubber
    // doesn't place thousands of fixes again.
    val drawn = remember(v, size, route, look.values, look.range, look.bouts, state.colouring, selected, c) {
        if (v == null || route.size < 2) null else TrackShape(route, v, size, selected) { i ->
            val range = look.range
            when (state.colouring) {
                MapColouring.ACTIVITY -> { val t = route[i].t; look.bouts.firstOrNull { t >= it.start && t < it.end }?.let { if (it.riding) c.oxygen else if (it.running) c.warn else c.ok } ?: c.inkSoft }
                MapColouring.PLAIN -> c.pulse
                else -> look.values?.getOrNull(i)?.takeIf { it.isFinite() && range != null }?.let { x ->
                    // Eight steps along the scale, so the track draws in a few long pieces rather than one per fix.
                    val f = ((x - range!!.first) / (range.second - range.first)).coerceIn(0.0, 1.0)
                    rampColor(round(f * 8) / 8, c.ok, c.warn, c.pulse)
                } ?: c.inkSoft
            }
        }
    }
    Box(modifier) {
        val gestures = if (fullscreen) Modifier
            .pointerInput(size) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val cur = view ?: return@detectTransformGestures
                    view = cur.zoomed(zoom, centroid.x, centroid.y, size.width, size.height, minZoom = 3.0, maxZoom = 19.0).panned(pan.x, pan.y)
                }
            }
            .pointerInput(size) { detectTapGestures(onDoubleTap = { at -> view?.let { cur -> view = cur.zoomed(2f, at.x, at.y, size.width, size.height, minZoom = 3.0, maxZoom = 19.0) } }) }
        else Modifier
            .pointerInput(size) {
                // Only a two-finger gesture belongs to the map here, so the page still scrolls under one finger.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        val cur = view
                        if (pressed >= 2 && cur != null && size.width > 0) {
                            val zoom = event.calculateZoom(); val pan = event.calculatePan(); val at = event.calculateCentroid()
                            view = cur.zoomed(zoom, at.x, at.y, size.width, size.height, minZoom = 3.0, maxZoom = 19.0).panned(pan.x, pan.y)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { onExpand() }) }
        Canvas(Modifier.fillMaxSize().ecgPaper(c.gridMinor, c.gridMajor, 8.dp).onSizeChanged { size = it }.then(gestures)) {
            val cur = view ?: return@Canvas
            if (route.size < 2) return@Canvas
            for (p in placed) {
                val img = tiles[p.id] ?: continue
                drawImage(img, srcOffset = IntOffset.Zero, srcSize = IntSize(img.width, img.height),
                    dstOffset = IntOffset(p.left.roundToInt(), p.top.roundToInt()),
                    dstSize = IntSize((p.left + p.size).roundToInt() - p.left.roundToInt(), (p.top + p.size).roundToInt() - p.top.roundToInt()),
                    colorFilter = filter)
            }
            fun scr(lat: Double, lon: Double) = screenOf(lat, lon, cur, size.width, size.height).let { Offset(it.first, it.second) }
            val track = drawn ?: return@Canvas
            fun at(i: Int) = Offset(track.x[i], track.y[i])
            val casing = if (tilesOn) c.surface.copy(alpha = 0.9f) else c.paper
            val scrub = state.at
            drawPath(track.whole, casing, style = Stroke(8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            // The track in pieces by its colouring; faded outside the lap picked and after the moment scrubbed to.
            val line = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            for (p in track.pieces) {
                val now = if (scrub == null) route.size else route.binarySearchBy(scrub) { it.t.toDouble() }.let { if (it >= 0) it + 1 else -it - 1 }
                val pale = p.color.copy(alpha = 0.22f)
                when {
                    p.faded || p.from >= now -> drawPath(p.path, pale, style = line)
                    p.to < now -> drawPath(p.path, p.color, style = line)
                    else -> { drawPath(track.path(p.from, now - 1), p.color, style = line); drawPath(track.path(now - 1, p.to), pale, style = line) }
                }
            }
            // The other track, dashed over this one, to see where the two part (where they agree it sits on top).
            val o = look.other
            if (both && o != null) {
                val path = Path().apply { moveTo(scr(o.points[0].lat, o.points[0].lon).x, scr(o.points[0].lat, o.points[0].lon).y)
                    for (p in o.points) { val q = scr(p.lat, p.lon); lineTo(q.x, q.y) } }
                drawPath(path, c.ink.copy(alpha = 0.9f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()))))
            }
            drawCircle(casing, 7.5.dp.toPx(), at(0)); drawCircle(c.ok, 5.5.dp.toPx(), at(0))
            drawCircle(casing, 7.5.dp.toPx(), at(route.lastIndex)); drawCircle(c.ink, 5.5.dp.toPx(), at(route.lastIndex))
            // Kilometre marks along the track shown, numbered.
            val cum = look.active.cumM
            if (cum.last() >= 1000 && cum.last() < 60_000) {
                var next = 1000.0
                for (i in route.indices) if (cum[i] >= next) {
                    val p = at(i)
                    drawCircle(casing, 9.dp.toPx(), p); drawCircle(c.ink, 7.5.dp.toPx(), p)
                    label(tm, "${(next / 1000).roundToInt()}", p.x, p.y, c.paper, center = true)
                    next += 1000.0
                }
            }
            // The lap point: a ring where each lap starts and ends.
            lapPoint?.let { (lat, lon) ->
                val p = scr(lat, lon)
                drawCircle(casing, 10.dp.toPx(), p); drawCircle(c.pulse, 8.dp.toPx(), p, style = Stroke(3.dp.toPx()))
            }
            // Where you were at the moment scrubbed to (on both tracks, joined, when both are shown).
            if (scrub != null) {
                val here = look.active.positionAt(scrub)?.let { scr(it.first, it.second) }
                val there = if (both && o != null) o.positionAt(scrub)?.let { scr(it.first, it.second) } else null
                if (here != null && there != null) drawLine(c.ink, here, there, 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
                there?.let { drawCircle(casing, 7.dp.toPx(), it); drawCircle(c.inkSoft, 5.dp.toPx(), it) }
                here?.let {
                    drawCircle(c.ink.copy(alpha = 0.16f), 18.dp.toPx(), it)
                    drawCircle(casing, 9.5.dp.toPx(), it); drawCircle(c.ink, 7.dp.toPx(), it); drawCircle(c.paper, 2.5.dp.toPx(), it)
                }
            }
            scaleBar(tm, cur, c.ink, c.inkSoft, if (tilesOn) c.surface.copy(alpha = 0.85f) else null)
        }
        // OpenStreetMap's licence needs the credit on the map itself.
        if (tilesOn) Text("© OpenStreetMap contributors", style = HL.type.small, color = c.inkSoft,
            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).background(c.surface.copy(alpha = 0.85f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
        Row(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
            if (view != fitted && fitted != null) MapChip("Fit") { view = fitted }
            MapChip(if (tilesOn) "Paper" else "Map") { toggle() }
            if (!fullscreen) MapChip("Full screen") { onExpand() }
        }
        if (fullscreen) Column(Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 32.dp)) {
            ZoomButton("+", "Zoom in") { zoomBy(2f) }
            Spacer(Modifier.height(8.dp))
            ZoomButton("−", "Zoom out") { zoomBy(0.5f) }
        }
    }
}

/** A track placed on the screen: where each fix falls, and the line in pieces of one colour. */
private class TrackShape(route: List<RoutePoint>, view: MapView, size: IntSize, lap: MapLap?, colorOf: (Int) -> Color) {
    class Piece(val from: Int, val to: Int, val color: Color, val faded: Boolean, val path: Path)
    val x = FloatArray(route.size); val y = FloatArray(route.size)
    init { for (i in route.indices) screenOf(route[i].lat, route[i].lon, view, size.width, size.height).let { x[i] = it.first; y[i] = it.second } }
    fun path(from: Int, to: Int) = Path().apply { moveTo(x[from], y[from]); for (k in from + 1..to) lineTo(x[k], y[k]) }
    val whole = path(0, route.lastIndex)
    val pieces: List<Piece> = buildList {
        fun outside(i: Int) = lap != null && (route[i].t < lap.start || route[i].t > lap.end)
        var a = 0; var color = colorOf(0); var faded = outside(0)
        for (i in 1..route.size) {
            val next = if (i < route.size) colorOf(i) else null
            val nextFaded = i < route.size && outside(i)
            if (next == color && nextFaded == faded) continue
            val last = minOf(i, route.lastIndex)
            if (last > a) add(Piece(a, last, color, faded, path(a, last)))
            a = i; if (next != null) { color = next; faded = nextFaded }
        }
    }
}

@Composable
private fun ZoomButton(text: String, label: String, onClick: () -> Unit) {
    val c = HL.colors
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(c.surface.copy(alpha = 0.92f))
        .clickable(onClickLabel = label, role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Text(text, style = HL.type.section, color = c.ink)
    }
}

@Composable
private fun MapChip(text: String, onClick: () -> Unit) {
    val c = HL.colors
    Text(text, style = HL.type.label, color = c.ink, modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(6.dp))
        .background(c.surface.copy(alpha = 0.9f)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 5.dp))
}

/** The largest 1, 2 or 5 x 10^n metres that fits in a quarter of the width, at the map's scale at its centre. */
private fun DrawScope.scaleBar(tm: TextMeasurer, view: MapView, ink: Color, soft: Color, backing: Color?) {
    val metresPerPx = 156_543.03392 * cos(Math.toRadians(view.lat)) / 2.0.pow(view.zoom)
    val target = size.width / 4 * metresPerPx
    val mag = 10.0.pow(floor(log10(target)))
    val metres = listOf(5.0, 2.0, 1.0).map { it * mag }.first { it <= target }
    val len = (metres / metresPerPx).toFloat()
    // Top left: the bottom edge belongs to the map's credit, the top right to its buttons.
    val y = 26.dp.toPx()
    val x0 = 12.dp.toPx()
    val text = if (metres >= 1000) "${if (metres % 1000 == 0.0) (metres / 1000).toInt().toString() else (metres / 1000).toString()} km" else "${metres.toInt()} m"
    if (backing != null) drawRoundRect(backing, Offset(x0 - 6.dp.toPx(), y - 16.dp.toPx()),
        Size(len + 52.dp.toPx(), 22.dp.toPx()), CornerRadius(4.dp.toPx()))
    drawLine(ink, Offset(x0, y), Offset(x0 + len, y), 2.dp.toPx())
    label(tm, text, x0 + len + 6.dp.toPx(), y - 7.dp.toPx(), soft, center = false)
}
