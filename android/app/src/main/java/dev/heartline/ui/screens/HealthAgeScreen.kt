package dev.heartline.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.analytics.AgeFactor
import dev.heartline.analytics.HealthAge
import dev.heartline.analytics.SystemAge
import dev.heartline.app.HealthAgeWeek
import dev.heartline.app.HeartlineController
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.components.Card
import dev.heartline.ui.components.Heading
import dev.heartline.ui.components.MutedText
import dev.heartline.ui.components.Note
import dev.heartline.ui.theme.Area
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.Palette
import dev.heartline.ui.theme.hue
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/** "+6.4" / "−1.2": years with their sign, one decimal. */
private fun signed(y: Double) = (if (y >= 0.05) "+" else if (y <= -0.05) "−" else "±") + "%.1f".format(abs(y))

/** Older is the pulse red, younger the healthy green, near zero the ink. */
private fun yearsColor(y: Double, c: Palette) = when { y >= 0.5 -> c.pulse; y <= -0.5 -> c.ok; else -> c.inkSoft }

private fun systemColor(key: String, c: Palette) = when (key) { "fitness" -> c.hue(Area.MOVE); "heart" -> c.pulse; else -> c.hue(Area.SLEEP) }

/** "6.4 years above your 22" / "2.1 years below your 34" / "Right at your 40". */
private fun gapLine(h: HealthAge): String {
    // Whole years, from the rounded number on screen, so the two always add up.
    val gap = wholeGap(h)
    return when {
        gap == 0 -> "Right at your age, ${h.age}"
        gap > 0 -> "$gap year${if (gap == 1) "" else "s"} above your ${h.age}"
        else -> "${-gap} year${if (gap == -1) "" else "s"} below your ${h.age}"
    }
}

private fun wholeGap(h: HealthAge) = h.healthAge.roundToInt() - h.age

/**
 * The life strip: a stretch of ECG paper laid out as years, with one heartbeat whose spike lands on your health age,
 * the band either side for how sure it is, and a dashed mark at your calendar age. Small beats tick every five years
 * so the trace reads as a heart line. The trace draws in once, left to right, the first time it shows.
 */
@Composable
fun LifeStrip(h: HealthAge, modifier: Modifier = Modifier, height: Dp = 150.dp, compact: Boolean = false) {
    val c = HL.colors
    val measurer = rememberTextMeasurer()
    val small = HL.type.small.copy(fontSize = if (compact) 11.sp else 12.sp)
    val strong = HL.type.label.copy(fontSize = if (compact) 12.sp else 13.sp)
    val draw = remember(h.healthAge, h.age) { Animatable(0f) }
    LaunchedEffect(h.healthAge, h.age) { draw.animateTo(1f, tween(1100, easing = FastOutSlowInEasing)) }
    val ha = h.healthAge; val age = h.age.toDouble()
    // The window: both ages and the band, with room either side, on five-year lines.
    val lo = (kotlin.math.floor((minOf(age, ha - h.band) - 4) / 5) * 5).coerceAtLeast(15.0)
    val hi = kotlin.math.ceil((maxOf(age, ha + h.band) + 4) / 5) * 5
    Canvas(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(14.dp)).background(c.paper)
        .semantics { contentDescription = "Health age ${ha.roundToInt()}, plus or minus ${"%.1f".format(h.band)} years, against your age ${h.age}" }) {
        val w = size.width; val ht = size.height
        val top = if (compact) 18.dp.toPx() else 26.dp.toPx()
        val bottom = ht - (if (compact) 6.dp.toPx() else 22.dp.toPx())
        fun x(years: Double) = ((years - lo) / (hi - lo) * w).toFloat()
        // Paper: a minor line every year, a heavy one every five.
        var y = lo
        while (y <= hi + 1e-6) {
            val major = (y.roundToInt() % 5 == 0)
            drawLine(if (major) c.gridMajor else c.gridMinor, Offset(x(y), 0f), Offset(x(y), ht), strokeWidth = if (major) 1.4f else 1f)
            y += 1.0
        }
        val rowStep = (x(lo + 1) - x(lo)).coerceAtLeast(6f)
        var gy = bottom
        var row = 0
        while (gy >= 0) { drawLine(if (row % 5 == 0) c.gridMajor else c.gridMinor, Offset(0f, gy), Offset(w, gy), strokeWidth = 1f); gy -= rowStep; row++ }
        // How sure: the band around health age.
        drawRect(c.pulse.copy(alpha = 0.10f), Offset(x(ha - h.band), 0f), Size(x(ha + h.band) - x(ha - h.band), ht))
        // The trace: a baseline with a heartbeat (P, QRS, T as narrow bells) at health age and small ones every 5 years.
        val base = top + (bottom - top) * 0.72f
        val amp = (base - top - 4.dp.toPx()).coerceAtLeast(10f)
        val u = (x(lo + 1.6) - x(lo)).coerceAtLeast(10f)
        fun beat(dx: Float, a: Float): Float {
            fun g(m: Float, s: Float, k: Float) = k * exp(-((dx - m * u) * (dx - m * u)) / (2 * (s * u) * (s * u)))
            return a * (g(-0.85f, 0.16f, 0.12f) + g(-0.2f, 0.06f, -0.14f) + g(0f, 0.075f, 1f) + g(0.19f, 0.07f, -0.28f) + g(0.95f, 0.22f, 0.22f))
        }
        val spikeX = x(ha)
        val ticks = generateSequence(lo + 5) { it + 5 }.takeWhile { it < hi }.map { x(it) }.filter { abs(it - spikeX) > 2.4f * u }.toList()
        val path = Path()
        var px = 0f
        while (px <= w) {
            var v = beat(px - spikeX, 1f)
            for (t in ticks) v += beat(px - t, 0.22f)
            val py = base - v * amp
            if (px == 0f) path.moveTo(px, py) else path.lineTo(px, py)
            px += 1.5f
        }
        clipRect(right = w * draw.value) {
            drawPath(path, c.pulse, style = Stroke(width = (if (compact) 2.2f else 2.8f).dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        // Calendar age: a dashed line and its label.
        val ax = x(age)
        drawLine(c.ink.copy(alpha = 0.55f), Offset(ax, top - 4.dp.toPx()), Offset(ax, bottom), strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
        // Labels at the top: health age above the spike, your age above its line, nudged apart when close.
        val haText = measurer.measure(ha.roundToInt().toString(), strong.copy(color = c.pulse))
        val ageText = measurer.measure(if (compact) "you ${h.age}" else "your age ${h.age}", small.copy(color = c.inkSoft))
        var hx = (spikeX - haText.size.width / 2f).coerceIn(0f, w - haText.size.width)
        var gx = (ax - ageText.size.width / 2f).coerceIn(0f, w - ageText.size.width)
        val gap = 6.dp.toPx()
        if (hx < gx + ageText.size.width + gap && gx < hx + haText.size.width + gap) {
            if (spikeX >= ax) { gx = (ax - ageText.size.width - gap / 2).coerceAtLeast(0f); hx = (ax + gap / 2).coerceAtMost(w - haText.size.width) }
            else { hx = (ax - haText.size.width - gap / 2).coerceAtLeast(0f); gx = (ax + gap / 2).coerceAtMost(w - ageText.size.width) }
        }
        val labelY = 3.dp.toPx()
        if (draw.value > 0.85f) {
            drawCircle(c.pulse, radius = 3.5.dp.toPx(), center = Offset(spikeX, base - beat(0f, 1f) * amp))
            drawText(haText, topLeft = Offset(hx, labelY))
        }
        drawText(ageText, topLeft = Offset(gx, labelY))
        if (!compact) {
            // Years along the bottom on the five-year lines.
            var t = lo
            while (t <= hi + 1e-6) {
                val l = measurer.measure(t.roundToInt().toString(), small.copy(color = c.inkSoft))
                val lx = x(t) - l.size.width / 2f
                if (lx >= 10.dp.toPx() && lx + l.size.width <= w - 10.dp.toPx()) drawText(l, topLeft = Offset(lx, ht - l.size.height - 2.dp.toPx()))
                t += 5
            }
        }
    }
}

/** The Today page's health age card: the number, how far from your age, the strip and the biggest lever. */
@Composable
fun HealthAgeCard(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val trends by controller.trends.collectAsStateWithLifecycle()
    val prefs by controller.prefs.collectAsStateWithLifecycle()
    val h = trends?.healthAge
    if (h == null) {
        // Nothing to show yet: say what it needs.
        if (trends == null) return
        val noAge = prefs.profile.age == null
        Card(onClick = { if (noAge) nav.push(Route.Profile) else nav.push(Route.HealthAge) }, onClickLabel = if (noAge) "Set your age" else "About health age") {
            Text("Health age", style = HL.type.label, color = c.inkSoft)
            Gap(4)
            Text(if (noAge) "Add your age to see how old your body's long-term risk looks." else "Wear the watch for a week and your health age appears here.",
                style = HL.type.bodyStrong, color = c.ink)
        }
        return
    }
    val gap = h.healthAge - h.age
    Card(onClick = { nav.push(Route.HealthAge) }, onClickLabel = "Open health age", padding = 0.dp) {
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("Health age", style = HL.type.label, color = c.inkSoft)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(h.healthAge.roundToInt().toString(), style = HL.type.score.copy(fontSize = 56.sp, lineHeight = 54.sp), color = c.ink)
                    Text(" ± ${"%.1f".format(h.band)}", style = HL.type.label, color = c.inkSoft, modifier = Modifier.padding(bottom = 8.dp))
                }
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(bottom = 6.dp)) {
                val whole = wholeGap(h)
                Text((if (whole > 0) "+" else if (whole < 0) "−" else "±") + "${abs(whole)} yrs", style = HL.type.stat.copy(fontSize = 24.sp, lineHeight = 26.sp), color = yearsColor(whole.toDouble(), c))
                Text("vs your ${h.age}", style = HL.type.small, color = c.inkSoft)
            }
        }
        Gap(10)
        LifeStrip(h, Modifier.padding(horizontal = 12.dp), height = 86.dp, compact = true)
        h.levers.firstOrNull()?.let { l ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("−${"%.1f".format(l.gain)}", style = HL.type.stat.copy(fontSize = 20.sp, lineHeight = 22.sp), color = c.ok)
                Spacer(Modifier.width(10.dp))
                Text("years if you ${l.targetText}", style = HL.type.small.copy(fontSize = 14.sp, lineHeight = 19.sp), color = c.ink, modifier = Modifier.weight(1f))
                Text("›", style = HL.type.bodyStrong, color = c.inkSoft)
            }
        } ?: Gap(14)
    }
}

/** The health age page: the number on its strip, where the years come from, what wins them back, and how it's made. */
@Composable
fun HealthAgeScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val trends by controller.trends.collectAsStateWithLifecycle()
    val prefs by controller.prefs.collectAsStateWithLifecycle()
    val h = trends?.healthAge
    Screen("Health age", onBack = { nav.pop() }) {
        if (h == null) {
            Note("Health age needs your age in Your profile and a week of wearing the watch, day and night. It then updates as new data syncs.")
            Gap(12)
            dev.heartline.ui.components.PillButton("Open your profile", { nav.push(Route.Profile) })
            Explainer()
            return@Screen
        }
        // ---- The number ----
        val gap = h.healthAge - h.age
        Row(verticalAlignment = Alignment.Bottom) {
            Text(h.healthAge.roundToInt().toString(), style = HL.type.hero, color = c.ink)
            Column(Modifier.padding(start = 12.dp, bottom = 16.dp)) {
                Text(gapLine(h), style = HL.type.bodyStrong, color = yearsColor(wholeGap(h).toDouble(), c))
                Text("± ${"%.1f".format(h.band)} years, from the last 4 weeks", style = HL.type.small, color = c.inkSoft)
            }
        }
        Text("Your measures add up to the long-term risk of a typical ${h.healthAge.roundToInt()}-year-old. It isn't a diagnosis: it's a way to see which habits are pulling the years up or down.",
            style = HL.type.body, color = c.ink)
        Gap(16)
        LifeStrip(h, height = 160.dp)

        // ---- Where the years come from ----
        Heading("Where the years come from")
        Card(padding = 6.dp) {
            h.systems.forEachIndexed { i, s ->
                if (i > 0) HorizontalDivider(color = c.line, modifier = Modifier.padding(horizontal = 10.dp))
                SystemRow(s)
            }
        }
        MutedText("Each system is capped (fitness ±5, heart ±3, daily rhythm ±3.5 years), and the total is 85% of their sum, because the studies behind each measure didn't account for the others.",
            Modifier.padding(top = 8.dp))

        // ---- Years you can win back ----
        if (h.levers.isNotEmpty()) {
            Heading("Years you can win back")
            Card(padding = 6.dp) {
                h.levers.forEachIndexed { i, l ->
                    if (i > 0) HorizontalDivider(color = c.line, modifier = Modifier.padding(horizontal = 10.dp))
                    LeverRow(l, first = i == 0)
                }
            }
            MutedText("Each one on its own, from where you are now. Together they add up to less than the sum, as the caps take over.", Modifier.padding(top = 8.dp))
        }

        // ---- Week by week ----
        Heading("Week by week")
        val weeks = trends?.healthAgeWeeks.orEmpty()
        if (weeks.size >= 2) Card(padding = 12.dp) { WeekLine(weeks, h.age) }
        else Note("One point a week builds up here, starting with this week's ${h.healthAge.roundToInt()}. Changes show up over weeks, not days: one short night or one hard run can't move it.")

        // ---- Fitness age ----
        h.fitnessAge?.let { fa ->
            Heading("Fitness age")
            Card(padding = 16.dp) {
                val vo2 = h.systems.flatMap { it.factors }.firstOrNull { it.key == "vo2" }
                dev.heartline.ui.components.FactGrid(listOf(
                    dev.heartline.ui.components.FactItem("Fitness age", fa.roundToInt().toString(), note = "VO2max of a typical ${fa.roundToInt()}-year-old"),
                    dev.heartline.ui.components.FactItem("VO2max", vo2?.value?.let { "%.1f".format(it) } ?: "–", "ml/kg/min", note = "from your runs, walks and treadmill"),
                    dev.heartline.ui.components.FactItem("Typical at ${h.age}", "%.1f".format(dev.heartline.analytics.HealthAgeModel.typicalVo2(h.age.toDouble(), prefs.profile.sex)), "ml/kg/min", note = "FRIEND registry median"),
                ))
            }
        }

        if (h.missing.isNotEmpty()) {
            Heading("Not counted yet")
            h.missing.forEach { Note(it, Modifier.padding(bottom = 8.dp)) }
        }
        Explainer()
    }
}

/** One system: its colour, name, years, a bar from the middle (younger left, older right) and its measures. */
@Composable
private fun SystemRow(s: SystemAge) {
    val c = HL.colors
    val hue = systemColor(s.key, c)
    Column(Modifier.padding(horizontal = 10.dp, vertical = 12.dp).semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(hue))
            Spacer(Modifier.width(8.dp))
            Text(s.name, style = HL.type.bodyStrong, color = c.ink, modifier = Modifier.weight(1f))
            Text(signed(s.years) + " yrs", style = HL.type.stat.copy(fontSize = 22.sp, lineHeight = 24.sp), color = yearsColor(s.years, c))
        }
        Gap(8)
        CentreBar(s.years / s.cap, yearsColor(s.years, c).takeIf { abs(s.years) >= 0.5 } ?: c.inkSoft)
        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            Text("younger", style = HL.type.small.copy(fontSize = 11.sp), color = c.inkSoft, modifier = Modifier.weight(1f))
            Text("older", style = HL.type.small.copy(fontSize = 11.sp), color = c.inkSoft)
        }
        Gap(6)
        s.factors.forEach { f -> FactorLine(f) }
    }
}

/** A bar from the centre: left for younger, right for older, [fraction] of the way to the cap. */
@Composable
private fun CentreBar(fraction: Double, color: Color) {
    val c = HL.colors
    Canvas(Modifier.fillMaxWidth().height(10.dp)) {
        val w = size.width; val h = size.height; val mid = w / 2
        drawRoundRect(c.line, size = Size(w, h), cornerRadius = CornerRadius(h / 2))
        val f = fraction.coerceIn(-1.0, 1.0).toFloat()
        val left = if (f < 0) mid + f * mid else mid
        drawRoundRect(color, Offset(left, 0f), Size(abs(f) * mid, h), CornerRadius(h / 2))
        drawLine(c.ink.copy(alpha = 0.5f), Offset(mid, -2f), Offset(mid, h + 2f), strokeWidth = 1.5f)
    }
}

@Composable
private fun FactorLine(f: AgeFactor) {
    val c = HL.colors
    val value = f.value?.let { v -> when (f.key) {
        "steps" -> "%,d".format(v.roundToInt()); "strength" -> v.roundToInt().toString(); "sleep" -> "%.1f".format(v)
        "rhr", "dip", "sri" -> v.roundToInt().toString(); else -> "%.1f".format(v) } } ?: "–"
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text("${f.name}  $value ${f.unit}", style = HL.type.small.copy(fontSize = 14.sp, lineHeight = 19.sp), color = c.ink)
            Text(f.note, style = HL.type.small.copy(fontSize = 12.sp, lineHeight = 16.sp), color = c.inkSoft)
        }
        Text(signed(f.years), style = HL.type.label, color = yearsColor(f.years, c), modifier = Modifier.padding(start = 8.dp))
    }
}

/** A change that would win years back: the years big, what to do, and where you are now. */
@Composable
private fun LeverRow(l: AgeFactor, first: Boolean) {
    val c = HL.colors
    val now = l.value?.let { v -> when (l.key) {
        "steps" -> "now %,d a day".format(v.roundToInt()); "strength" -> "now ${v.roundToInt()} min a week"
        "sri" -> "regularity now ${v.roundToInt()} of 100"; "sleep" -> "now %.1f h".format(v); "vo2" -> "now %.1f".format(v)
        else -> null } }
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 12.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(if (first) 92.dp else 78.dp)) {
            Text("−${"%.1f".format(l.gain)}", style = HL.type.stat.copy(fontSize = if (first) 34.sp else 26.sp, lineHeight = if (first) 34.sp else 28.sp), color = c.ok)
            Text("years", style = HL.type.small.copy(fontSize = 11.sp), color = c.inkSoft)
        }
        Column(Modifier.weight(1f)) {
            Text(l.targetText?.replaceFirstChar { it.uppercase() } ?: l.name, style = HL.type.bodyStrong, color = c.ink)
            now?.let { Text(it, style = HL.type.small, color = c.inkSoft) }
        }
    }
}

/** Weekly health ages as a line, with your calendar age dashed across. */
@Composable
private fun WeekLine(weeks: List<HealthAgeWeek>, age: Int) {
    val c = HL.colors
    val measurer = rememberTextMeasurer()
    val small = HL.type.small.copy(fontSize = 11.sp, color = c.inkSoft)
    val values = weeks.map { it.age } + age.toDouble()
    val lo = kotlin.math.floor(values.min() - 1); val hi = kotlin.math.ceil(values.max() + 1)
    Canvas(Modifier.fillMaxWidth().height(150.dp).semantics {
        contentDescription = "Health age by week: " + weeks.joinToString(", ") { "${shortDateOf(it.week)} ${"%.1f".format(it.age)}" }
    }) {
        val w = size.width; val h = size.height - 18.dp.toPx(); val left = 26.dp.toPx()
        fun x(i: Int) = left + (w - left - 8.dp.toPx()) * (if (weeks.size == 1) 0.5f else i / (weeks.size - 1f))
        fun y(v: Double) = (h - (v - lo) / (hi - lo) * h).toFloat()
        var t = lo
        while (t <= hi) {
            drawLine(c.line, Offset(left, y(t)), Offset(w, y(t)), strokeWidth = 1f)
            val l = measurer.measure(t.roundToInt().toString(), small)
            drawText(l, topLeft = Offset(0f, y(t) - l.size.height / 2f))
            t += maxOf(1.0, kotlin.math.ceil((hi - lo) / 4))
        }
        drawLine(c.ink.copy(alpha = 0.5f), Offset(left, y(age.toDouble())), Offset(w, y(age.toDouble())), strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
        val p = Path()
        weeks.forEachIndexed { i, wk -> if (i == 0) p.moveTo(x(i), y(wk.age)) else p.lineTo(x(i), y(wk.age)) }
        drawPath(p, c.pulse, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        weeks.forEachIndexed { i, wk -> drawCircle(c.pulse, 3.5.dp.toPx(), Offset(x(i), y(wk.age))) }
        listOf(0, weeks.size - 1).distinct().forEach { i ->
            val l = measurer.measure(shortDateOf(weeks[i].week), small)
            drawText(l, topLeft = Offset((x(i) - l.size.width / 2f).coerceIn(0f, w - l.size.width), size.height - l.size.height))
        }
    }
}

private fun shortDateOf(d: java.time.LocalDate) = d.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ENGLISH))

/** How it's worked out, what it can't see, and the studies behind it. */
@Composable
private fun Explainer() {
    val c = HL.colors
    Heading("How it's worked out")
    Text("Every measure is compared with what's typical for your age, using what large studies found it means for long-term risk of death " +
        "from any cause. That risk roughly doubles every 8 years of age, so a measure's risk turns into years: being 10% more at risk is " +
        "about 1.1 years older. The three systems add up, each within its cap.", style = HL.type.body, color = c.ink)
    Gap(10)
    Text("Fitness: VO2max from your GPS runs and walks and treadmill sets, against the FRIEND registry's median for your age and sex " +
        "(each 3.5 ml/kg/min is about 1.6 years), and strength training, best at 30 to 60 minutes a week. " +
        "Heart: sleeping heart rate (counting half when VO2max is measured, as fitness already says much of it), and how far it falls at night. " +
        "Daily rhythm: steps against 7,000 a day, sleep regularity, and hours asleep, which only count below 5.5 or above 9 hours.",
        style = HL.type.body, color = c.ink)
    Gap(10)
    Note("It can't see blood pressure, cholesterol, blood sugar, kidneys, smoking or family history, which weigh as much as all of this. " +
        "If you take medicine that lowers heart rate (beta blockers), heart-rate-based measures read better than they are. " +
        "Under about 35 it describes the risk you're building for later, not your health today.", title = "What it can't see")
    Gap(10)
    MutedText("Studies: Kaminsky 2015 (FRIEND VO2max norms); Kodama 2009, JAMA (fitness); Momma 2022, BJSM (strength); Zhang 2016, CMAJ " +
        "(resting heart rate); Ben-Dov 2007 (night-time dip); Paluch 2022, Lancet Public Health (steps); Windred 2024, Sleep (regularity); " +
        "Cappuccio 2010, Sleep (sleep length); Spiegelhalter 2016, BMJ (risk as years).")
}
