package dev.heartline.ui.screens.sleep

import dev.heartline.ui.components.charts.ChartLane
import dev.heartline.ui.components.charts.ChartLine
import dev.heartline.ui.components.charts.ChartSpan
import dev.heartline.ui.components.charts.InteractiveChart
import dev.heartline.ui.components.charts.LocalChartTitle
import dev.heartline.ui.components.charts.SleepPerDay
import dev.heartline.ui.components.charts.SleepStagesChart
import dev.heartline.ui.components.charts.SleepWindows
import dev.heartline.ui.components.charts.of
import dev.heartline.ui.components.charts.stateColor
import dev.heartline.ui.components.charts.stateName
import dev.heartline.ui.components.charts.usualWindow
import dev.heartline.ui.components.scenes.HeroNumber
import dev.heartline.ui.components.scenes.Pictures
import dev.heartline.ui.components.scenes.Scene
import dev.heartline.ui.components.scenes.heroHours
import dev.heartline.ui.components.scenes.rememberScenePicture
import dev.heartline.ui.components.scenes.scenery
import dev.heartline.ui.screens.BelowFold
import dev.heartline.ui.screens.Fold
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.Gutter
import dev.heartline.ui.screens.ScrollPage
import dev.heartline.ui.screens.TabHeader
import dev.heartline.ui.screens.activity.TrendTiles
import dev.heartline.ui.screens.section
import dev.heartline.ui.screens.timeOf
import dev.heartline.ui.screens.today.seriesOf
import dev.heartline.ui.screens.watch.DipsCard
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.analytics.Nap
import dev.heartline.app.HeartlineController
import dev.heartline.app.MinuteState
import dev.heartline.app.MinuteUi
import dev.heartline.app.NightSpan
import dev.heartline.app.SeriesPoint
import dev.heartline.app.SleepNightUi
import dev.heartline.app.health.SleepTotals
import dev.heartline.ui.Navigator
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.Area
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.hue
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * One night in depth, picked by the morning it ended: time asleep and the sleep score, the stages through the night
 * against usual ranges, heart rate and blood oxygen while asleep, then two weeks of nights and how regular they are.
 */
@Composable
fun SleepScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val today = remember { LocalDate.now() }
    val todayUi by controller.today.collectAsStateWithLifecycle()
    // Open on the latest night that has sleep (last night's appears with the first sync after you wake).
    val latestNight = todayUi?.lastNight?.end?.let { Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault()).toLocalDate() }
    var picked by rememberSaveable { mutableStateOf<Long?>(null) }
    val epochDay = picked ?: (latestNight ?: today).toEpochDay()
    val date = LocalDate.ofEpochDay(epochDay)
    val day by remember(epochDay) { controller.healthDay(date) }.collectAsStateWithLifecycle(initialValue = null)
    val eve by remember(epochDay) { controller.healthDay(date.minusDays(1)) }.collectAsStateWithLifecycle(initialValue = null)
    val trends by controller.trends.collectAsStateWithLifecycle()
    val sleepSeries = trends.seriesOf("sleep")
    val scoreSeries = trends.seriesOf("sleep_score")
    val night = day?.sleep

    ScrollPage {
        val headerScore = scoreSeries?.points?.firstOrNull { it.date == date }?.value?.roundToInt()
        val heroPicture = rememberScenePicture(Pictures.sleep(headerScore))
        val asleep = night?.let { it.deepMin + it.lightMin + it.remMin }
        val usual = remember(sleepSeries) { sleepSeries?.points?.dropLast(1)?.mapNotNull { it.value }?.takeIf { it.isNotEmpty() }?.average()?.let { (it * 60).roundToInt() } }
        TabHeader("Sleep", "sleep", heroPicture, Modifier.scenery(Scene.NIGHT),
            day = if (date == today) "Last night" else date.format(weekdayDateEn),
            dayInFull = "Night of ${date.minusDays(1).format(weekdayDayEn)} to ${date.format(fullDateEn)}",
            onPrev = { picked = epochDay - 1 }, onNext = { picked = epochDay + 1 }, nextEnabled = date < today) {
            HeroNumber(heroHours(asleep), null, Modifier.semantics { contentDescription = asleep?.let { "Asleep ${paddedHoursMinutes(it)}" } ?: "No sleep recorded" })
            if (night != null) {
                Gap(8)
                val diff = usual?.let { asleep!! - it }
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(color = c.ink, fontWeight = FontWeight.SemiBold)) { append("${timeOf(night.start)} to ${timeOf(night.end)}") }
                    if (diff != null) append(if (abs(diff) < 10) ", about your usual" else ", ${if (abs(diff) < 60) "${abs(diff)} min" else paddedHoursMinutes(abs(diff))} ${if (diff > 0) "more" else "less"} than usual")
                }, style = HL.type.lead, color = c.inkSoft)
            }
        }
        Column(Modifier.padding(horizontal = Gutter)) {
            Gap(14)
            if (day == null) { MutedText("Loading…"); return@Column }
            val minutes = remember(day, eve) { day!!.minutes + eve?.minutes.orEmpty() }
            val spo2 = remember(day, eve) { day!!.spo2 + eve?.spo2.orEmpty() }
            val recentNights = remember(trends) { trends?.nights.orEmpty().takeLast(14) }
            if (night == null) {
                Card {
                    Text("No sleep recorded for this night", style = HL.type.bodyStrong, color = c.ink)
                    MutedText(if (date == today) "Sleep shows up after the morning sync. Wear the watch to bed and pull down on Today to sync." else "The watch didn't record sleep this night, or it hasn't been synced.")
                }
            } else NightDetail(night, minutes, score = scoreSeries?.points?.firstOrNull { it.date == date }?.value?.roundToInt(),
                spo2Points = remember(spo2, night) { spo2.filter { it.t >= night.start && it.t <= night.end }.sortedBy { it.t } },
                spo2Aside = remember(day, eve, night) { (day!!.spo2SetAside + (eve?.spo2SetAside ?: emptyList())).filter { it.t >= night.start && it.t <= night.end } },
                controller = controller, refresh = day!!.minutes.size, naps = day!!.naps, nights = recentNights)

            day?.naps?.takeIf { it.isNotEmpty() }?.let { naps ->
                Gap(10)
                Fold(if (naps.size == 1) "Nap" else "Naps", status = naps.joinToString(", ") { "${it.asleepMin} min at ${timeOf(it.start)}" }) {
                naps.forEachIndexed { i, nap ->
                    if (i > 0) Gap(10)
                    NapCard(nap, minutes, remember(spo2, nap) { spo2.filter { it.t >= nap.start && it.t <= nap.end } },
                        usualBed = remember(recentNights, ZoneId.systemDefault()) { usualWindow(recentNights)?.first })
                }
                Gap(6)
                MutedText("The watch marks naps as sleep on its own. They count in the day's total, the two-week averages, the 7-day balance and body battery. The night's hours, sleep score and stages stay the night's own, so a late nap doesn't count as the next night.")
                }
            }

            BelowFold {
                if (day != null) OvernightCard(controller, date, night, nav)
                if (day != null) {
                    val dips = remember(day, eve, night) { (eve?.breathingDips.orEmpty() + day!!.breathingDips).filter { night != null && it.start >= night.start - 600 && it.start <= night.end + 600 } }
                    if (dips.isNotEmpty()) { Gap(10); DipsCard(dips) }
                }
            }

            BelowFold(after = 2) {
                // ---- Two weeks ----
                sleepSeries?.let { s ->
                    Heading("Last ${s.points.size} nights")
                    Card(Modifier.section(nav, "sleep"), padding = 14.dp) {
                        val avg = remember(s.points) { s.points.mapNotNull { it.value }.takeIf { it.isNotEmpty() }?.average() }
                        val nights = remember(trends, s.points.size) { trends?.nights.orEmpty().takeLast(s.points.size) }
                        val usual = remember(nights, ZoneId.systemDefault()) { usualWindow(nights) }
                        Row(Modifier.fillMaxWidth()) {
                            Fact("Average", avg?.let { paddedHoursMinutes((it * 60).roundToInt()) } ?: "–", Modifier.weight(1f))
                            Fact("Usual bedtime", usual?.let { clockOf(it.first) } ?: "–", Modifier.weight(1f))
                            Fact("Usual wake", usual?.let { clockOf(it.second) } ?: "–", Modifier.weight(1f))
                        }
                        Gap(12)
                        if (nights.any { it.start != null }) SleepWindows(nights, c.hue(Area.SLEEP))
                        else DayBars(s.points, c.hue(Area.SLEEP), reference = 7.0, referenceLabel = "7 h, the least most adults need", unit = "h", format = { "%.1f".format(it) }, highlightLast = false)
                        Details("More about these nights", key = "nights-more") {
                        // The day's sleep with naps counted: the average per day, how often you napped, and the 7-day balance.
                        val napDays = remember(nights) { nights.filter { it.naps > 0 } }
                        val perDay = remember(nights) { nights.mapNotNull { SleepTotals.dayMin(it) } }
                        if (napDays.isNotEmpty()) {
                            Gap(12)
                            Row(Modifier.fillMaxWidth()) {
                                Fact("With naps, avg", paddedHoursMinutes(perDay.average().roundToInt()), Modifier.weight(1f))
                                Fact("Naps", "${napDays.sumOf { it.naps }}", Modifier.weight(1f), unit = "on ${napDays.size} day${if (napDays.size == 1) "" else "s"}")
                                Fact("Nap, avg", paddedHoursMinutes(napDays.sumOf { it.napMin } / napDays.sumOf { it.naps }), Modifier.weight(1f))
                            }
                        }
                        SleepTotals.balance(nights)?.let { b ->
                            Gap(12)
                            val short = b.minutes < 0
                            Text((if (abs(b.minutes) < 30) "About 7 hours a day" else "${paddedHoursMinutes(abs(b.minutes))} ${if (short) "short of" else "over"} 7 hours a day") +
                                " over the last ${b.days} days", style = HL.type.bodyStrong, color = if (short && b.minutes <= -120) c.pulse else c.ink)
                            MutedText("Naps included" + (if (b.napMin > 0) ", which made up ${paddedHoursMinutes(b.napMin)} of it." else ", though there were none.") +
                                " Days without sleep recorded are left out.")
                        }
                        Gap(4)
                        val reached = remember(nights) { nights.count { (SleepTotals.dayMin(it) ?: 0) >= 7 * 60 } }
                        val nightsReached = remember(s.points) { s.points.count { (it.value ?: 0.0) >= 7 } }
                        MutedText(if (napDays.isNotEmpty()) "$reached of ${perDay.size} days reached 7 hours with naps counted, the least most adults need ($nightsReached on the night alone)."
                            else "$nightsReached of ${s.points.count { it.value != null }} nights reached 7 hours, the least most adults need.")
                        if (napDays.isNotEmpty()) {
                            Gap(12)
                            SleepPerDay(nights, c.hue(Area.SLEEP))
                        }
                        trends?.sleepRegularity?.let { reg ->
                            Gap(14)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Consistency", style = HL.type.bodyStrong, color = c.ink, modifier = Modifier.weight(1f))
                                BigValue("$reg", "/100", size = 24)
                            }
                            Gap(6)
                            Meter(reg / 100f, c.hue(Area.SLEEP), description = "Sleep regularity $reg out of 100")
                            Gap(6)
                            MutedText((when { reg >= 80 -> "Very regular"; reg >= 60 -> "Fairly regular"; else -> "Irregular" }) + ". How alike your sleep and wake times are from day to day. Going to bed and waking at the same times, weekends included, is one of the strongest levers on sleep quality.")
                        }
                        }
                    }
                    Gap(10)
                    TrendTiles(listOf(s, scoreSeries, trends.seriesOf("hrv_sleep"), trends.seriesOf("spo2")), nav)
                }
            }
            Gap(28)
        }
    }
}

@Composable
private fun NightDetail(n: SleepNightUi, minutes: List<MinuteUi>, score: Int?, spo2Points: List<SeriesPoint>,
                        spo2Aside: List<SeriesPoint> = emptyList(), controller: HeartlineController? = null, refresh: Int = 0,
                        naps: List<Nap> = emptyList(), nights: List<NightSpan> = emptyList()) {
    val c = HL.colors
    val spo2 = remember(spo2Points) { spo2Points.map { it.v } }
    val asleep = n.deepMin + n.lightMin + n.remMin
    val inBed = ((n.end - n.start) / 60).toInt().coerceAtLeast(asleep)
    // ---- Headline: the score beside the bed time; the hours themselves stand under the picture ----
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            score?.let { s ->
                Ring(s / 100f, c.hue(Area.SLEEP), size = 104.dp, stroke = 10.dp, description = "Sleep score $s out of 100") {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$s", style = HL.type.stat.copy(fontSize = 32.sp), color = c.ink)
                        Text("score", style = HL.type.micro, color = c.inkSoft)
                    }
                }
                Spacer(Modifier.width(20.dp))
            }
            Fact("In bed", paddedHoursMinutes(inBed), Modifier.weight(1f), note = "${if (inBed > 0) 100 * asleep / inBed else 0}% asleep")
            if (naps.isNotEmpty()) {
                val napMin = naps.sumOf { it.asleepMin }
                Fact(if (naps.size == 1) "Nap" else "${naps.size} naps", if (napMin < 60) "$napMin min" else paddedHoursMinutes(napMin), Modifier.weight(1f), note = "${paddedHoursMinutes(asleep + napMin)} in all")
            }
        }
        if (n.ongoing) { Gap(10); MutedText("So far. This night updates with the next sync if you're still asleep or doze off again.") }
    }
    Gap(10)
    // ---- Stages ----
    Card(padding = 14.dp) {
        SleepStagesChart(minutes, n.start, n.end, spo2 = spo2Points, totals = listOf(n.awakeMin, n.remMin, n.lightMin, n.deepMin))
        Gap(10)
        val total = (asleep + n.awakeMin).coerceAtLeast(1)
        // In the chart's order, top to bottom.
        val stages = listOf(
            Stage("Awake", n.awakeMin, c.stageAwake, 0f, 0.10f, "Short wakings are normal; most aren't remembered."),
            Stage("REM", n.remMin, c.stageRem, 0.20f, 0.25f, "Dreaming; memory and mood."),
            Stage("Light", n.lightMin, c.stageLight, 0.45f, 0.60f, "Most of the night; the bridge between stages."),
            Stage("Deep", n.deepMin, c.stageDeep, 0.13f, 0.23f, "Body repair and immune work happen mostly here."),
        )
        // The night in one bar, then what stands out from the usual shares.
        Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            stages.filter { it.min > 0 }.forEach { s -> Box(Modifier.weight(s.min.toFloat()).fillMaxHeight().background(s.color)) }
        }
        Gap(10)
        val off = stages.filter { s -> (s.min / total.toFloat()).let { it < s.low || it > s.high } }
        Text(if (off.isEmpty()) "Every stage in its usual range" else off.joinToString(", ") { s -> "${s.name} ${rangeWord(s.min / total.toFloat(), s.low, s.high)}" }.replaceFirstChar { it.uppercase() },
            style = HL.type.small, color = c.inkSoft)
        Details("Each stage against its usual range", key = "stages") {
            stages.forEach { s ->
                val share = s.min / total.toFloat()
                Column(Modifier.padding(vertical = 6.dp).semantics(mergeDescendants = true) {}) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(s.name, style = HL.type.bodyStrong, color = c.ink, modifier = Modifier.weight(1f))
                        Text(paddedHoursMinutes(s.min), style = HL.type.bodyStrong, color = c.ink)
                        Text("  ${(share * 100).roundToInt()}%", style = HL.type.small, color = c.inkSoft, modifier = Modifier.width(48.dp))
                    }
                    Gap(4)
                    RangeBar(share, s.low, s.high, s.color)
                    Text("Usual for adults: ${(s.low * 100).roundToInt()}–${(s.high * 100).roundToInt()}%. ${s.about}",
                        style = HL.type.caption, color = c.inkSoft, modifier = Modifier.padding(top = 3.dp))
                }
            }
            Gap(6)
            MutedText("Stages are estimated from wrist movement and heart rate, so treat them as a guide rather than a lab result. Duration and timing are the most reliable numbers here.")
        }
    }
    // ---- Body while asleep ----
    val hrs = remember(minutes, n) { minutes.filter { it.ts in n.start until n.end && it.hr != null && it.state.name.startsWith("SLEEP") }.mapNotNull { it.hr } }
    val wakings = remember(minutes, n) { minutes.filter { it.ts in n.start until n.end }.sortedBy { it.ts }
        .zipWithNext().count { (a, b) -> a.state.name.startsWith("SLEEP") && (b.state == MinuteState.ACTIVE || b.state == MinuteState.IDLE) } }
    val movement = controller?.let { rememberSleepMovement(it, n, refresh) }
    if (hrs.isNotEmpty() || spo2.isNotEmpty() || movement != null) {
        Gap(10)
        Card(padding = 14.dp) {
            Text("Your body while asleep", style = HL.type.label, color = c.inkSoft)
            Gap(10)
            FactGrid(listOfNotNull(
                hrs.takeIf { it.isNotEmpty() }?.let { FactItem("Lowest HR", "${it.min()}", "bpm") },
                spo2.takeIf { it.isNotEmpty() }?.let { FactItem("Blood oxygen", "%.0f".format(it.average()), "%") },
                FactItem("Wakings", "$wakings", null),
            ))
            Details("More from the night", key = "night-body") {
            FactGrid(listOfNotNull(
                hrs.takeIf { it.isNotEmpty() }?.let { FactItem("Average HR", "${it.average().roundToInt()}", "bpm") },
                spo2.takeIf { it.isNotEmpty() }?.let { FactItem("SpO2 lowest", "%.0f".format(it.min()), "%", color = if (it.min() < 90) HL.colors.pulse else null) },
                spo2.takeIf { it.isNotEmpty() }?.let { FactItem("Readings", "${it.size}", null) },
                // Positions need the overnight HRV recordings or Accurate positions to tell which way the watch faced.
                movement?.let { FactItem("Positions", if (it.measured) "${it.positions.size}" else "–", null) },
                movement?.let { FactItem("Longest still", paddedHoursMinutes(it.longestStillMin), null) },
            ))
            Gap(10)
            MutedText("A low, steady heart rate overnight is a sign of good recovery; the lowest point usually comes in the second half of the night.")
            if (movement != null) {
                Gap(6)
                MutedText("Positions counts the different ways your wrist lay in still stretches of 5 minutes or more; longest still is the longest of those stretches. " +
                    if (movement.measured) "The watch measures your wrist, which usually follows how you lie, but not always."
                    else "Turn on Accurate positions below, or overnight HRV, to count positions.")
            }
            controller?.let { PositionsTrend(it, nights) }
            controller?.let { Gap(12); AccuratePositionsRow(it) }
            if (spo2Aside.isNotEmpty()) {
                Gap(6)
                MutedText("${spo2Aside.size} low SpO2 reading${if (spo2Aside.size == 1) "" else "s"} set aside: they dropped in a step when you settled into a position " +
                    "and jumped back when you moved, which is the watch being pressed on, not your breathing. Wrist SpO2 is a rough guide; " +
                    "only a sleep study can rule breathing problems in or out.")
            }
            Gap(12)
            NightBodyChart(n.start, n.end, minutes, spo2Points)
            }
        }
    }
}

private class Stage(val name: String, val min: Int, val color: Color, val low: Float, val high: Float, val about: String)

/** Heart rate and blood oxygen through the night over the sleep stages, touchable and expandable. */
@Composable
private fun NightBodyChart(start: Long, end: Long, minutes: List<MinuteUi>, spo2: List<SeriesPoint>,
                           title: String = "Heart rate and blood oxygen overnight", height: Dp = 190.dp, nap: Boolean = false) {
    val c = HL.colors
    val inNight = remember(minutes, start, end) { minutes.filter { it.ts in start until end }.sortedBy { it.ts } }
    val hr = remember(inNight) { inNight.mapNotNull { m -> m.hr?.let { SeriesPoint(m.ts.toDouble(), it.toDouble()) } } }
    // The watch's movement score per minute, for a strip under the lines.
    val moves = remember(inNight) { inNight.filter { it.intensity > 0 }.map { SeriesPoint(it.ts.toDouble(), it.intensity.coerceAtMost(60).toDouble()) } }
    val spans = remember(inNight, c) {
        val out = ArrayList<ChartSpan>()
        var runStart = 0L; var state: MinuteState? = null; var last = 0L
        fun close() { val s = state ?: return; stateColor(s, c)?.let { col -> out += ChartSpan(runStart.toDouble(), last + 60.0, col.copy(alpha = 0.16f), stateName(s)) } }
        inNight.forEach { m -> if (m.state != state || m.ts - last > 120) { close(); runStart = m.ts; state = m.state }; last = m.ts }
        close(); out
    }
    if (hr.isEmpty() && spo2.isEmpty()) return
    Column {
        CompositionLocalProvider(LocalChartTitle provides title) {
            InteractiveChart(
                listOfNotNull(
                    ChartLine(hr, c.pulse, "Heart rate", "bpm", width = 1.6.dp, gap = 600.0),
                    spo2.takeIf { it.isNotEmpty() }?.let { ChartLine(it, c.oxygen, "SpO2", "%", width = 1.6.dp, gap = 1200.0) },
                ),
                start.toDouble(), end.toDouble(), height = height, spans = spans, minSpan = if (nap) 300.0 else 900.0,
                lanes = listOfNotNull(moves.takeIf { it.isNotEmpty() }?.let { mv ->
                    ChartLane("Moves", 18.dp, bars = mv, barWidth = 60.0, barColor = c.inkSoft.copy(alpha = 0.85f),
                        readout = { t -> inNight.lastOrNull { it.ts <= t && t < it.ts + 60 }?.let { m -> if (m.intensity == 0) "still" else "movement ${m.intensity}" } })
                }),
            )
        }
        if (spo2.isEmpty() && !nap) { Gap(6); MutedText("No blood oxygen this night. Turn on \"Blood oxygen during sleep\" in Watch settings, Tracking.") }
    }
}

/**
 * One nap in full, like a small night: when it was, time asleep and in bed, heart rate, its stages through the nap
 * with each one's share, then heart rate (and any blood oxygen) across it.
 */
@Composable
private fun NapCard(nap: Nap, minutes: List<MinuteUi>, spo2: List<SeriesPoint>, usualBed: Double? = null) {
    val c = HL.colors
    val inBed = ((nap.end - nap.start) / 60).toInt().coerceAtLeast(nap.asleepMin)
    val awake = (inBed - nap.asleepMin).coerceAtLeast(0)
    val napMinutes = remember(minutes, nap) { minutes.filter { it.ts in nap.start until nap.end } }
    Column {
        AreaLabel("${timeOf(nap.start)} → ${timeOf(nap.end)}", c.hue(Area.SLEEP), dot = false)
        Gap(6)
        FactGrid(listOf(
            FactItem("Asleep", paddedHoursMinutes(nap.asleepMin)),
            FactItem("Lowest HR", nap.lowHr?.toString() ?: "–", "bpm"),
            FactItem("Average HR", nap.avgHr?.toString() ?: "–", "bpm"),
        ))
        Gap(4)
        MutedText("${paddedHoursMinutes(inBed)} from start to end, ${if (inBed > 0) 100 * nap.asleepMin / inBed else 0}% of it asleep. " + when {
            nap.deepMin > 0 -> "It reached ${paddedHoursMinutes(nap.deepMin)} of deep sleep; waking from deep sleep can leave you groggy for a while, which naps under 30 minutes usually avoid."
            else -> "No deep sleep, which keeps the groggy spell after waking short."
        })
        SleepTotals.napNote(nap, usualBed)?.let { note ->
            Gap(6)
            Text(note, style = HL.type.small, color = c.ink)
        }
        if (napMinutes.size >= 5) {
            Gap(12)
            SleepStagesChart(minutes, nap.start, nap.end, spo2 = spo2, totals = listOf(awake, nap.remMin, nap.lightMin, nap.deepMin))
            Gap(10)
            val total = (nap.asleepMin + awake).coerceAtLeast(1)
            listOf("Awake" to awake, "REM" to nap.remMin, "Light" to nap.lightMin, "Deep" to nap.deepMin).filter { it.second > 0 }.forEach { (name, min) ->
                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, style = HL.type.body, color = c.ink, modifier = Modifier.weight(1f))
                    Text(paddedHoursMinutes(min), style = HL.type.bodyStrong, color = c.ink)
                    Text("  ${100 * min / total}%", style = HL.type.small, color = c.inkSoft, modifier = Modifier.width(48.dp))
                }
            }
        }
    }
    if (napMinutes.any { it.hr != null }) {
        Gap(10)
        NightBodyChart(nap.start, nap.end, minutes, spo2, title = "Heart rate during the nap", height = 150.dp, nap = true)
    }
}
