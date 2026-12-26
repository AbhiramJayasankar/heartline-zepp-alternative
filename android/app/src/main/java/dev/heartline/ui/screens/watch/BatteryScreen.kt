package dev.heartline.ui.screens.watch

import dev.heartline.ui.components.charts.ChartLane
import dev.heartline.ui.components.charts.ChartLine
import dev.heartline.ui.components.charts.ChartSpan
import dev.heartline.ui.components.charts.HourBars
import dev.heartline.ui.components.charts.InteractiveChart
import dev.heartline.ui.components.charts.UseBar
import dev.heartline.ui.components.charts.UseDays
import dev.heartline.ui.components.charts.ValueRow
import dev.heartline.ui.components.charts.of
import dev.heartline.ui.components.scenes.HeroNumber
import dev.heartline.ui.screens.Fold
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.Screen
import dev.heartline.ui.screens.dayLabel
import android.util.Log
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.heartline.analytics.PowerUse
import dev.heartline.app.watch.BatteryDayUi
import dev.heartline.app.watch.BatteryPageUi
import dev.heartline.app.watch.CostUi
import dev.heartline.app.watch.DrainUi
import dev.heartline.app.HeartlineController
import dev.heartline.app.watch.UseUi
import dev.heartline.app.watch.WatchLogSource
import dev.heartline.ui.Navigator
import dev.heartline.ui.components.*
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.HL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** A page of the watch log: worked out when it opens, and again (at most every 20 s) as new rows arrive. Keeps the last while the next loads. */
@Composable
internal fun <T> rememberLog(source: WatchLogSource, vararg keys: Any?, load: suspend WatchLogSource.() -> T): T? {
    var value by remember { mutableStateOf<T?>(null) }
    LaunchedEffect(source, *keys) {
        var seen: Long? = null
        source.version.collect { v ->
            if (seen == v) return@collect
            seen = v
            try { value = source.load() } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("Heartline", "watch log page", e) }
            delay(20_000)
        }
    }
    return value
}

private fun pct(v: Double): String = if (v >= 9.95) "%.0f%%".format(v) else if (v >= 0.095) "%.1f%%".format(v) else if (v >= 0.005) "%.2f%%".format(v) else "under 0.01%"
private fun minutesText(m: Double): String = if (m < 1) "${(m * 60).roundToInt()} s" else hoursText(m / 60)

/** Where the watch's battery goes: what each thing costs, day by day and minute by minute, and how it charges and lasts. */
@Composable
fun BatteryScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    var days by rememberSaveable { mutableIntStateOf(7) }
    val page = rememberLog(controller.watchLog, days) { battery(days) }
    val today = remember { LocalDate.now() }
    var epochDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    val date = LocalDate.ofEpochDay(epochDay)
    val day = rememberLog(controller.watchLog, epochDay) { batteryDay(date) }
    Screen("Battery", onBack = { nav.pop() }) {
        val p = page
        if (p == null) { MutedText("Working out where the battery went…"); return@Screen }
        HeroNumber(AnnotatedString(p.level?.toString() ?: "–"), "%" + when { p.charging -> ", charging"; p.hoursLeft != null -> ", ${hoursText(p.hoursLeft)} left"; else -> "" }, Modifier.semantics(mergeDescendants = true) {})
        if (p.hoursLeft != null && !p.charging) { Gap(6); MutedText("At the pace of the last day off the charger.") }
        Gap(14)
        Segmented(listOf(1 to "24 hours", 7 to "7 days", 30 to "30 days"), days, { days = it })
        Gap(10)
        Card(padding = 14.dp) {
            if (p.levels.size > 1) InteractiveChart(listOf(ChartLine(p.levels, c.ok, "Battery", "%", gap = 12 * 3600.0, spacing = 3 * 3600.0)), p.from, p.to, height = 150.dp, yMin = 0.0, yMax = 100.0,
                spans = p.charges.map { ChartSpan(it.from, it.to, c.warn.copy(alpha = 0.22f), "Charging") }, xLabel = { if (days == 1) epochClock(it) else shortDate(dateOf(it)) }, readoutX = ::whenOf, title = "Battery")
            else MutedText("No battery readings yet. Heartline notes one every half hour while the watch is connected.")
        }

        Heading("Where it went")
        Card {
            if (p.uses.isEmpty()) MutedText("Nothing used in this time yet.") else {
                UseBar(p.uses); Gap(6)
                UseRows(p.uses, p.usedPercent, ((p.to - maxOf(p.from, p.levels.firstOrNull()?.t ?: p.from)) / 86_400).coerceAtLeast(1.0))
                Gap(6)
                MutedText((if (days == 1) "${pct(p.usedPercent)} of a full battery in the last day. " else "${"%.1f".format(p.usedPercent / 100)} full batteries in all. ") + "The total is what the battery really lost. Heartline splits it by what each thing costs a minute, " +
                    (if (p.measuredMin >= 60) "worked out from ${fmtInt(p.measuredMin)} minutes of your watch's own power readings." else "starting from typical figures until it has an hour of your watch's own power readings."))
            }
        }
        if (days > 1 && p.days.size > 1) {
            Heading("Day by day")
            Card(padding = 14.dp) {
                UseDays(p.days, date) { epochDay = it.toEpochDay() }
                Gap(6); MutedText("Tap a day to see it minute by minute below.")
            }
        }

        Heading("Minute by minute")
        DateStepper(dayLabel(date), date.format(fullMonthDayEn), { epochDay-- }, { epochDay++ }, date < today)
        Gap(10)
        BatteryDay(day?.takeIf { it.date == date })

        Heading("What each thing costs")
        Card { Costs(p) }

        if (p.drains.isNotEmpty()) {
            Heading("Workouts and captures")
            Card {
                val rows = @Composable { l: List<DrainUi> -> l.forEachIndexed { i, d ->
                    if (i > 0) HorizontalDivider(color = c.line)
                    ValueRow(d.label, "${whenOf(d.start.toDouble())}, ${hoursText(d.minutes / 60.0)}", (if (d.measured) "" else "about ") + pct(d.percent), "${pct(d.perHour)} an hour", c.of(if (d.label == "Capture") PowerUse.CAPTURE else PowerUse.WORKOUT))
                } }
                rows(p.drains.take(5))
                if (p.drains.size > 5) { Gap(8); Fold("Earlier", status = "${p.drains.size - 5}") { rows(p.drains.drop(5)) } }
                Gap(6); MutedText("“About” means from the battery level before and after, which moves in whole percents. The others were added up from the watch's reading each minute.")
            }
        }
        if (p.byHour.any { it != null }) {
            Heading("Through the day")
            Card(padding = 14.dp) { HourBars(p.byHour, c.ok, { "${pct(it)} an hour" }); Gap(4); MutedText("How fast the battery falls at each hour, on average over the last month.") }
        }

        Heading("Charging")
        Card(padding = 14.dp) {
            if (p.lastCharge.size >= 5) {
                val a = p.lastCharge.first().t; val b = p.lastCharge.last().t
                Text("The last charge, ${whenOf(a)}", style = HL.type.rowTitle, color = c.ink); Gap(8)
                InteractiveChart(listOf(ChartLine(p.lastCharge, c.warn, "Going in", "mA", fill = true, gap = 900.0)), a, b, height = 130.dp, yMin = 0.0, idleHint = null, title = "Charging current",
                    lanes = listOf(ChartLane("%", 46.dp, bars = p.lastChargeLevel, barWidth = 60.0, barColor = c.ok, readout = { t -> p.lastChargeLevel.lastOrNull { it.t <= t }?.let { "${it.v.roundToInt()}%" } })))
                Gap(4); MutedText("It takes the most at first and slows down as the battery fills, so the last part is the slowest.")
                Gap(8)
            }
            if (p.chargeLog.isEmpty()) MutedText("No charges noted yet.")
            p.chargeLog.take(6).forEachIndexed { i, x ->
                if (i > 0) HorizontalDivider(color = c.line)
                ValueRow("${x.start}% to ${x.end}%", whenOf(x.from), hoursText((x.to - x.from) / 3600), if (x.to > x.from) "%.0f%% an hour".format((x.end - x.start) / ((x.to - x.from) / 3600)) else null)
            }
        }
        if (p.lives.isNotEmpty()) {
            Heading("How long a full battery lasts")
            Card {
                val sorted = p.lives.map { it.fullHours }.sorted()
                BigValue(hoursText(sorted[sorted.size / 2]), null, size = 34); MutedText("Usually, from ${hoursText(sorted.first())} to ${hoursText(sorted.last())}.")
                Gap(6)
                p.lives.take(6).forEachIndexed { i, l -> if (i > 0) HorizontalDivider(color = c.line)
                    ValueRow("${l.start}% to ${l.end}% in ${hoursText((l.to - l.from) / 3600)}", "from ${whenOf(l.from)}", hoursText(l.fullHours), "if full") }
            }
        }
        Heading("The battery itself")
        Card {
            FactGrid(listOfNotNull(p.volts?.let { FactItem("Voltage", "%.2f".format(it), "V") }, p.tempC?.let { FactItem("Temperature", "$it", "°C", note = p.tempMax?.let { m -> "up to $m °C" }) },
                p.capacity?.let { FactItem("Full charge", "%.0f".format(it), "mAh", note = "of ${"%.0f".format(p.designCapacity)} when new") }))
            if (p.volts == null) MutedText("Voltage and temperature come with the watch's diary, which hasn't been saved yet.")
            else { Gap(8); MutedText("The watch works out its full charge again whenever it is charged to the top, so one figure on its own says little about wear.") }
            p.diaryPerDay?.let { Gap(8); MutedText("Saving the watch's diary, which these readings come from, takes about ${pct(it)} of the battery a day.") }
        }
        Gap(28)
    }
}

private fun dateOf(t: Double): LocalDate = Instant.ofEpochSecond(t.toLong()).atZone(ZoneId.systemDefault()).toLocalDate()

@Composable
private fun UseRows(uses: List<UseUi>, total: Double, days: Double = 1.0) {
    val c = HL.colors
    uses.forEach { u -> ValueRow(u.use.title, when (u.use) {
        PowerUse.IDLE -> "The always-on face, step counting and Bluetooth"; PowerUse.SCREEN -> "Lit for ${minutesText(u.minutes)}"; PowerUse.BUZZ -> "${u.minutes.roundToInt()} buzzes"
        PowerUse.SENSOR -> "On for ${minutesText(u.minutes)}, outside checks and workouts"; else -> "Ran for ${minutesText(u.minutes)}"
    }, if (total > 0) (u.percent / total * 100).let { if (it < 1) "under 1%" else "${it.roundToInt()}%" } else "–", "${pct(u.percent / days)} of a battery" + if (days > 1) " a day" else "", c.of(u.use)) }
}

@Composable
private fun BatteryDay(d: BatteryDayUi?) {
    val c = HL.colors
    Card(padding = 14.dp) {
        if (d == null) { MutedText("Loading…"); return@Card }
        if (d.percent.isEmpty() && d.mA.isEmpty()) { MutedText("Nothing was noted this day."); return@Card }
        val end = d.dayStart + 86_400
        val big = d.running.filter { it.second.to - it.second.from >= 600 }
        val lanes = listOfNotNull(
            d.screen.takeIf { it.isNotEmpty() }?.let { ChartLane("Screen", 30.dp, bars = it, barWidth = 300.0, barColor = c.of(PowerUse.SCREEN), readout = { t -> d.screen.lastOrNull { p -> p.t <= t && t < p.t + 300 }?.let { p -> "screen ${p.v.roundToInt()} s" } }) },
            d.running.takeIf { it.isNotEmpty() }?.let { l -> ChartLane("Ran", 14.dp, spans = l.map { (u, s) -> ChartSpan(s.from, maxOf(s.to, s.from + 90), c.of(u), s.label) }) },
            d.asleep.takeIf { it.isNotEmpty() }?.let { l -> ChartLane("Sleep", 10.dp, spans = l.map { ChartSpan(it.from, it.to, c.sleepLight, "asleep") }) },
        )
        val spans = d.charging.map { ChartSpan(it.from, it.to, c.warn.copy(alpha = 0.20f), "Charging") } + big.map { (u, s) -> ChartSpan(s.from, s.to, c.of(u).copy(alpha = 0.16f), s.label) }
        if (d.mA.size >= 10) InteractiveChart(listOf(ChartLine(d.mA, c.ink, "Power", "mA", width = 1.4.dp, gap = 240.0, format = { "%.1f".format(it) })), d.dayStart, end, height = 180.dp, yMin = 0.0, spans = spans, lanes = lanes, title = "Power each minute")
        else InteractiveChart(listOf(ChartLine(d.percent, c.ok, "Battery", "%", gap = 6 * 3600.0, spacing = 3 * 3600.0)), d.dayStart, end, height = 160.dp, spans = spans, lanes = lanes, title = "Battery")
        Gap(6)
        MutedText(if (d.mA.size >= 10) "Each point is what the watch drew over about a minute. 4.8 mA empties a full battery by 1% an hour."
            else "The watch's diary doesn't cover this day, so this is the level only. What ran is still shown.")
        if (d.uses.isNotEmpty()) { Gap(12); UseBar(d.uses, height = 16.dp); Gap(4); UseRows(d.uses, d.usedPercent) }
    }
}

@Composable
private fun Costs(p: BatteryPageUi) {
    val c = HL.colors
    val by = p.costs.associateBy { it.use }
    // The largest first, with the things nobody has measured yet at the end.
    val shown = p.costs.filter { it.use != PowerUse.BUZZ }.sortedWith(compareBy<CostUi> { it.measuredMin < 5 && it.use != PowerUse.IDLE }.thenByDescending { it.perHour })
    shown.forEachIndexed { i, k ->
        if (i > 0) HorizontalDivider(color = c.line)
        val one = when (k.use) {
            PowerUse.CHECK -> "A 2-minute check takes ${pct(k.perHour / 30)}"; PowerUse.SCREEN -> "100 wake-ups of 10 seconds take ${pct(k.perHour / 3.6)}"; PowerUse.TRANSFER -> "One save of 75 seconds takes ${pct(k.perHour / 48)}"
            PowerUse.IDLE -> "A day of only this takes ${pct(k.perHour * 24)}"; PowerUse.SENSOR -> "On all day it would take ${pct(k.perHour * 24)}"; else -> "Half an hour takes ${pct(k.perHour / 2)}"
        }
        ValueRow(k.use.title, one + if (k.measuredMin < 5) ". Not measured on your watch yet, so this is a guess." else "", "${pct(k.perHour)} an hour", "give or take ${pct(k.sdPerHour * 2)}", c.of(k.use))
    }
    val screen = by[PowerUse.SCREEN]; val check = by[PowerUse.CHECK]
    if (screen != null && check != null && check.measuredMin >= 5 && check.perHour > 0) { Gap(6)
        MutedText("An HRV check costs ${pct(check.perHour)} an hour against ${pct(screen.perHour)} for the lit screen, on top of the watch just being on.") }
}
