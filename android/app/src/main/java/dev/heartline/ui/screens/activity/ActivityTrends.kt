package dev.heartline.ui.screens.activity

import dev.heartline.ui.components.charts.MiniTrend
import dev.heartline.ui.components.charts.of
import dev.heartline.ui.screens.BelowFold
import dev.heartline.ui.screens.Fold
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.Screen
import dev.heartline.ui.screens.heart.openTrend
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.app.TrendSeries
import dev.heartline.ui.Navigator
import dev.heartline.ui.Tab
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.HL
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun TrendsScreen(controller: HeartlineController, nav: Navigator, onBack: (() -> Unit)? = null) {
    val c = HL.colors
    val trends by controller.trends.collectAsStateWithLifecycle()
    val t = trends
    Screen("Trends", onBack = onBack, scroll = nav.trendsScroll, subtitle = "Two weeks against your usual") {
        if (t == null) { MutedText("Trends appear after the first sync."); return@Screen }
        // Whole days only: today's steps are still adding up.
        val today = LocalDate.now()
        fun week(key: String, whole: Boolean = false) = t.series.firstOrNull { it.key == key }?.points?.filter { !whole || it.date != today }?.mapNotNull { it.value }?.takeLast(7)?.takeIf { it.isNotEmpty() }?.average()
        Card(padding = 16.dp) {
            Text("Last 7 days, on average", style = HL.type.label, color = c.inkSoft)
            Gap(10)
            Row(Modifier.fillMaxWidth()) {
                Fact("Sleep", week("sleep")?.let { paddedHoursMinutes((it * 60).roundToInt()) } ?: "–", Modifier.weight(1f))
                Fact("Steps", fmtInt(week("steps", whole = true)?.roundToInt()), Modifier.weight(1f))
                Fact("Resting", fmtInt(week("rhr")?.roundToInt()), Modifier.weight(1f), unit = "bpm")
            }
        }
        Gap(10)
        Fold("Fitness and training load", status = t.vo2max?.let { "VO2max ${fmtOne(it)}" }) {
            FactGrid(listOf(
                FactItem("VO2max", fmtOne(t.vo2max), note = if (t.vo2FromWorkouts) "from ${t.vo2Used.size} run${if (t.vo2Used.size > 1) "s" else ""}/walks" else "estimate"),
                FactItem("Fitness age", fmtInt(t.fitnessAge), note = "from VO2max"),
                FactItem("Sleep regularity", fmtInt(t.sleepRegularity), "/100"),
                FactItem("Load, 7 days", fmtInt(t.load7d?.roundToInt())),
                FactItem("Acute : chronic", t.acwr?.let { "%.2f".format(it) } ?: "–", note = t.acwr?.let { when { it > 1.5 -> "ramping fast"; it < 0.8 -> "easing off"; else -> "steady" } }),
            ))
            Gap(12)
            MutedText(if (t.vo2FromWorkouts) "VO2max (ml/kg/min) comes from your outdoor runs and walks: the oxygen cost of your pace (ACSM equations) divided by how hard your heart was working " +
                "(share of heart rate reserve), the median of the newest ${t.vo2Used.size}. ${t.vo2Used.joinToString("; ") { "${it.type} at ${it.speedKmh} km/h, ${it.avgHr} bpm (${it.reservePct}%): ${it.vo2max}" }}. " +
                "From heart rates alone it would be ${fmtOne(t.vo2StandIn)}."
            else "VO2max (ml/kg/min) here is a stand-in from heart rates alone: 15.3 × your max heart rate (your profile's, or 208 − 0.7 × age) ÷ your 7-day awake resting heart rate (Uth, 2004); treat it as ±15%. " +
                "An outdoor run or walk of 10+ minutes with GPS, brisk enough to reach 40% of your heart rate reserve, replaces it with a measured estimate: pace against heart rate." +
                (if (t.vo2Skipped.isNotEmpty()) " Not used: ${t.vo2Skipped.take(4).joinToString("; ")}${if (t.vo2Skipped.size > 4) "; and ${t.vo2Skipped.size - 4} more" else ""}." else ""))
            Gap(4)
            MutedText("Fitness age is the age whose average VO2max matches yours, from the Norwegian HUNT study, whose averages run high.")
            Gap(4)
            MutedText("Your usual is the average of the last 28 days. Tap a card below to open it on its page.")
        }
        Gap(14)
        // Every trend, grouped by the page it lives on. A card opens that page scrolled to its section.
        val byKey = t.series.associateBy { it.key }
        val groups = listOf(
            Triple("Sleep", Tab.SLEEP, listOf("sleep", "sleep_score", "hrv_sleep", "spo2")),
            Triple("Heart", Tab.HEART, listOf("rhr", "awake_rhr", "hrv", "stress")),
            Triple("Activity", Tab.ACTIVITY, listOf("steps", "active", "strain", "pai")),
            Triple("Recovery and body", null, listOf("readiness", "temp")),
        )
        val placed = groups.flatMap { it.third }.toSet()
        val rest = t.series.filter { it.key !in placed }.map { it.key }
        (groups + listOfNotNull(rest.takeIf { it.isNotEmpty() }?.let { Triple("Other", null, it) })).forEachIndexed { i, (title, tab, keys) ->
            val items = keys.mapNotNull { byKey[it] }.filter { s -> s.points.any { it.value != null } }
            if (items.isNotEmpty()) BelowFold(i) {
                Heading(title, action = tab?.let { "Open" }, onAction = tab?.let { { nav.toTab(it) } })
                TrendTiles(items, nav)
            }
        }
    }
}

/** Lower is better for these, higher for [HIGHER_BETTER]; the rest are shown without a judgement. */
private val LOWER_BETTER = setOf("rhr", "awake_rhr", "stress")
private val HIGHER_BETTER = setOf("readiness", "hrv", "hrv_sleep", "sleep", "sleep_score")
/** Totals that build up through the day: today's partial value isn't compared, the last whole day is. */
private val DAY_TOTALS = setOf("steps", "active", "strain", "pai")
/** Shown as a difference in their own unit rather than a percentage. */
private val ABSOLUTE = setOf("temp", "spo2", "rhr", "awake_rhr")

/** Trends side by side, two to a row, each opening its own page. */
@Composable
internal fun TrendTiles(items: List<TrendSeries?>, nav: Navigator) {
    items.filterNotNull().filter { s -> s.points.any { it.value != null } }.chunked(2).forEachIndexed { i, pair ->
        if (i > 0) Gap(10)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEach { s -> TrendCard(s, Modifier.weight(1f).fillMaxHeight()) { openTrend(nav, s.key) } }
        }
    }
}

@Composable
private fun TrendCard(s: TrendSeries, modifier: Modifier, onClick: () -> Unit) {
    val c = HL.colors
    val today = LocalDate.now()
    val last = s.points.lastOrNull { it.value != null && !(s.key in DAY_TOTALS && it.date == today) } ?: s.points.lastOrNull { it.value != null }
    val ref = s.baseline ?: s.points.filter { it.date != last?.date && it.date != today }.mapNotNull { it.value }.takeIf { it.size >= 3 }?.average()
    fun fmt(v: Double) = when { s.key == "sleep" -> "%.1f".format(v); v >= 100 || v % 1.0 == 0.0 -> fmtInt(v.roundToInt()); else -> fmtOne(v) }
    Card(modifier, onClick = onClick, onClickLabel = "Open ${s.title}", padding = 12.dp) {
        Text(s.title, style = HL.type.label, color = c.inkSoft, maxLines = 1)
        BigValue(last?.value?.let { fmt(it) } ?: "–", s.unit.ifEmpty { null }, size = 24)
        if (last != null && last.date != today) Text(if (last.date == today.minusDays(1)) "Yesterday" else shortDate(last.date), style = HL.type.micro, color = c.inkSoft)
        if (last?.value != null && ref != null && ref != 0.0) {
            val diff = last.value!! - ref
            val pct = diff / ref * 100
            val near = abs(pct) < 3
            val text = when {
                near -> "near usual"
                s.key in ABSOLUTE -> "${if (diff > 0) "▲" else "▼"} ${if (s.key == "temp") "%.1f".format(kotlin.math.abs(diff)) else kotlin.math.abs(diff).roundToInt().toString()} ${s.unit} vs usual"
                else -> "${if (pct > 0) "▲" else "▼"} ${abs(pct).roundToInt()}% vs usual"
            }
            val good = when { near -> null; s.key in LOWER_BETTER -> diff < 0; s.key in HIGHER_BETTER -> diff > 0; else -> null }
            Gap(4)
            Delta(text, good)
        }
        Gap(6)
        MiniTrend(s)
    }
}
