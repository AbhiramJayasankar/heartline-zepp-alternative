package dev.heartline.ui.screens.today

import dev.heartline.ui.components.charts.of
import dev.heartline.ui.components.map.values
import dev.heartline.ui.components.scenes.HeroNumber
import dev.heartline.ui.components.scenes.PageLook
import dev.heartline.ui.screens.Fold
import dev.heartline.ui.screens.FoldGroup
import dev.heartline.ui.screens.FoldLine
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.Screen
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.analytics.AgeFactor
import dev.heartline.analytics.HealthAge
import dev.heartline.analytics.HealthAgeModel
import dev.heartline.analytics.SystemAge
import dev.heartline.app.health.HealthAgeWeek
import dev.heartline.app.HeartlineController
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.Palette
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** "+6.4" / "−1.2": years with their sign, one decimal. */
private fun signed(y: Double) = (if (y >= 0.05) "+" else if (y <= -0.05) "−" else "±") + "%.1f".format(abs(y))

/** Older is the pulse red, younger the healthy green, near zero the ink. */
private fun yearsColor(y: Double, c: Palette) = when { y >= 0.5 -> c.pulse; y <= -0.5 -> c.ok; else -> c.inkSoft }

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

/** The Today page's health age tile: the tree, the number and how far it is from your own age. */
@Composable
internal fun HealthAgeTile(controller: HeartlineController, nav: Navigator, look: PageLook, modifier: Modifier) {
    val trends by controller.trends.collectAsStateWithLifecycle()
    val prefs by controller.prefs.collectAsStateWithLifecycle()
    val h = trends?.healthAge
    val noAge = prefs.profile.age == null
    PictureTile("Health age", AnnotatedString(h?.healthAge?.roundToInt()?.toString() ?: "–"),
        when { h != null -> wholeGap(h).let { g -> if (g == 0) "Right at your age" else "${abs(g)} ${if (g > 0) "above" else "below"} your ${h.age}" }; noAge -> "Add your age"; else -> "After a week of wear" },
        look, modifier) { nav.push(if (h == null && noAge) Route.Profile else Route.HealthAge) }
}

/** The health age page: the number under its tree, what would win years back, where they come from, and the rest folded. */
@Composable
fun HealthAgeScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val trends by controller.trends.collectAsStateWithLifecycle()
    val prefs by controller.prefs.collectAsStateWithLifecycle()
    val h = trends?.healthAge
    Screen("Health age", onBack = { nav.pop() }, foot = {
        HeroNumber(AnnotatedString(h?.healthAge?.roundToInt()?.toString() ?: "–"), h?.let { "± ${"%.1f".format(it.band)}" }, Modifier.semantics(mergeDescendants = true) {})
        Gap(8)
        if (h != null) Text(gapLine(h), style = HL.type.lead.copy(fontWeight = FontWeight.SemiBold), color = yearsColor(wholeGap(h).toDouble(), c))
        else Text(if (prefs.profile.age == null) "Add your age to see it" else "Appears after a week of wearing the watch", style = HL.type.lead, color = c.inkSoft)
    }) {
        if (h == null) {
            if (prefs.profile.age == null) { PillButton("Open your profile", { nav.push(Route.Profile) }); Gap(16) }
            Fold("How it's worked out") { Explainer() }
            return@Screen
        }
        // ---- Years you can win back ----
        if (h.levers.isNotEmpty()) {
            Heading("Years you can win back", Modifier.padding(top = 0.dp))
            Card(padding = 6.dp) {
                h.levers.forEachIndexed { i, l ->
                    if (i > 0) HorizontalDivider(color = c.line, modifier = Modifier.padding(horizontal = 10.dp))
                    LeverRow(l, first = i == 0)
                }
            }
        }

        // ---- Where the years come from ----
        Heading("Where they come from")
        h.systems.forEachIndexed { i, s -> if (i > 0) Gap(10); SystemRow(s) }

        // ---- The rest ----
        Gap(20)
        val weeks = trends?.healthAgeWeeks.orEmpty()
        FoldGroup {
        Fold("Week by week", status = if (weeks.size >= 2) "${weeks.size} weeks" else "1 week") {
            if (weeks.size >= 2) WeekLine(weeks, h.age)
            else MutedText("One point a week builds up here, starting with this week's ${h.healthAge.roundToInt()}. Changes show up over weeks, not days: one short night or one hard run can't move it.")
        }
        h.fitnessAge?.let { fa ->
            FoldLine()
            Fold("Fitness age", status = fa.roundToInt().toString()) {
                val vo2 = h.systems.flatMap { it.factors }.firstOrNull { it.key == "vo2" }
                FactGrid(listOf(
                    FactItem("Fitness age", fa.roundToInt().toString()),
                    FactItem("VO2max", vo2?.value?.let { "%.1f".format(it) } ?: "–", "ml/kg/min"),
                    FactItem("Typical at ${h.age}", "%.1f".format(HealthAgeModel.typicalVo2(h.age.toDouble(), prefs.profile.sex)), "ml/kg/min"),
                ))
                Gap(8)
                MutedText("The age whose typical VO2max matches yours. Your VO2max comes from your runs, walks and treadmill; the typical one is the FRIEND registry's median.")
            }
        }
        if (h.missing.isNotEmpty()) { FoldLine(); Fold("Not counted yet", status = "${h.missing.size}") { h.missing.forEach { MutedText(it, Modifier.padding(bottom = 8.dp)) } } }
        FoldLine()
        Fold("How it's worked out") { Explainer() }
        }
    }
}

/** One system: its name and years, a bar from the middle (younger left, older right), and its measures once opened. */
@Composable
private fun SystemRow(s: SystemAge) {
    val c = HL.colors
    Card(padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.name, style = HL.type.bodyStrong, color = c.ink, modifier = Modifier.weight(1f))
            Text(signed(s.years) + " yrs", style = HL.type.stat.copy(fontSize = 22.sp, lineHeight = 24.sp), color = yearsColor(s.years, c))
        }
        Gap(10)
        CentreBar(s.years / s.cap, yearsColor(s.years, c).takeIf { abs(s.years) >= 0.5 } ?: c.inkSoft)
        Details(s.factors.joinToString(", ") { it.name }, key = "system-${s.key}") { s.factors.forEach { f -> FactorLine(f) } }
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
            Text("${f.name}  $value ${f.unit}", style = HL.type.bodySmall, color = c.ink)
            Text(f.note, style = HL.type.caption, color = c.inkSoft)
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
            Text("years", style = HL.type.micro, color = c.inkSoft)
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
    val lo = floor(values.min() - 1); val hi = ceil(values.max() + 1)
    Canvas(Modifier.fillMaxWidth().height(150.dp).semantics {
        contentDescription = "Health age by week: " + weeks.joinToString(", ") { "${shortDate(it.week)} ${"%.1f".format(it.age)}" }
    }) {
        val w = size.width; val h = size.height - 18.dp.toPx(); val left = 26.dp.toPx()
        fun x(i: Int) = left + (w - left - 8.dp.toPx()) * (if (weeks.size == 1) 0.5f else i / (weeks.size - 1f))
        fun y(v: Double) = (h - (v - lo) / (hi - lo) * h).toFloat()
        var t = lo
        while (t <= hi) {
            drawLine(c.line, Offset(left, y(t)), Offset(w, y(t)), strokeWidth = 1f)
            val l = measurer.measure(t.roundToInt().toString(), small)
            drawText(l, topLeft = Offset(0f, y(t) - l.size.height / 2f))
            t += maxOf(1.0, ceil((hi - lo) / 4))
        }
        drawLine(c.ink.copy(alpha = 0.5f), Offset(left, y(age.toDouble())), Offset(w, y(age.toDouble())), strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
        val p = Path()
        weeks.forEachIndexed { i, wk -> if (i == 0) p.moveTo(x(i), y(wk.age)) else p.lineTo(x(i), y(wk.age)) }
        drawPath(p, c.pulse, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        weeks.forEachIndexed { i, wk -> drawCircle(c.pulse, 3.5.dp.toPx(), Offset(x(i), y(wk.age))) }
        listOf(0, weeks.size - 1).distinct().forEach { i ->
            val l = measurer.measure(shortDate(weeks[i].week), small)
            drawText(l, topLeft = Offset((x(i) - l.size.width / 2f).coerceIn(0f, w - l.size.width), size.height - l.size.height))
        }
    }
}


/** How it's worked out, what it can't see, and the studies behind it. */
@Composable
private fun Explainer() {
    val c = HL.colors
    Text("Every measure is compared with what's typical for your age, using what large studies found it means for long-term risk of death " +
        "from any cause. That risk roughly doubles every 8 years of age, so a measure's risk turns into years: being 10% more at risk is " +
        "about 1.1 years older. The three systems add up, each within its cap.", style = HL.type.bodySmall, color = c.ink)
    Gap(10)
    Text("Fitness: VO2max from your GPS runs and walks and treadmill sets, against the FRIEND registry's median for your age and sex " +
        "(each 3.5 ml/kg/min is about 1.6 years), and strength training, best at 30 to 60 minutes a week. " +
        "Heart: sleeping heart rate (counting half when VO2max is measured, as fitness already says much of it), and how far it falls at night. " +
        "Daily rhythm: steps against 7,000 a day, sleep regularity, and hours asleep, which only count below 5.5 or above 9 hours.",
        style = HL.type.bodySmall, color = c.ink)
    Gap(10)
    MutedText("Each system is capped (fitness ±5, heart ±3, daily rhythm ±3.5 years), and the total is 85% of their sum, because the studies behind each measure didn't account for the others. The changes you can make are each counted on their own; together they add up to less.")
    Gap(10)
    Note("It can't see blood pressure, cholesterol, blood sugar, kidneys, smoking or family history, which weigh as much as all of this. " +
        "If you take medicine that lowers heart rate (beta blockers), heart-rate-based measures read better than they are. " +
        "Under about 35 it describes the risk you're building for later, not your health today.", title = "What it can't see")
    Gap(10)
    MutedText("Studies: Kaminsky 2015 (FRIEND VO2max norms); Kodama 2009, JAMA (fitness); Momma 2022, BJSM (strength); Zhang 2016, CMAJ " +
        "(resting heart rate); Ben-Dov 2007 (night-time dip); Paluch 2022, Lancet Public Health (steps); Windred 2024, Sleep (regularity); " +
        "Cappuccio 2010, Sleep (sleep length); Spiegelhalter 2016, BMJ (risk as years).")
}
