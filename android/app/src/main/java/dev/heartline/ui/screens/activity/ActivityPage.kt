package dev.heartline.ui.screens.activity

import dev.heartline.ui.components.charts.ChartBars
import dev.heartline.ui.components.charts.InteractiveChart
import dev.heartline.ui.components.charts.MinuteChart
import dev.heartline.ui.components.charts.of
import dev.heartline.ui.components.charts.rememberDayStart
import dev.heartline.ui.components.charts.stateColor
import dev.heartline.ui.components.scenes.HeroNumber
import dev.heartline.ui.components.scenes.Pictures
import dev.heartline.ui.components.scenes.Scene
import dev.heartline.ui.components.scenes.rememberScenePicture
import dev.heartline.ui.components.scenes.scenery
import dev.heartline.ui.screens.BelowFold
import dev.heartline.ui.screens.Fold
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.Gutter
import dev.heartline.ui.screens.NavGroup
import dev.heartline.ui.screens.ScrollPage
import dev.heartline.ui.screens.TabHeader
import dev.heartline.ui.screens.heart.TrendExtras
import dev.heartline.ui.screens.section
import dev.heartline.ui.screens.timeOf
import dev.heartline.ui.screens.today.seriesOf
import dev.heartline.ui.screens.today.stepGoal
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.app.MinuteState
import dev.heartline.app.SeriesPoint
import dev.heartline.app.WorkoutUi
import dev.heartline.app.capture.sessionsOf
import dev.heartline.ui.Icons
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.Area
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.hue
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Activity for a picked day: steps against the goal, distance, calories, active time and PAI; steps hour by hour and
 * the day minute by minute; two weeks of steps and active time; workout captures and the watch's workouts.
 */
@Composable
fun ActivityScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val today = remember { LocalDate.now() }
    var epochDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    val date = LocalDate.ofEpochDay(epochDay)
    val day by remember(epochDay) { controller.healthDay(date) }.collectAsStateWithLifecycle(initialValue = null)
    val live by controller.steps.collectAsStateWithLifecycle()
    val trends by controller.trends.collectAsStateWithLifecycle()
    val goal = stepGoal(controller)
    val dayStart = rememberDayStart(epochDay)
    val move = c.hue(Area.MOVE)

    ScrollPage {
        val headerSteps = if (date == today) maxOf(live?.steps ?: 0, day?.stepsTotal ?: 0) else day?.stepsTotal ?: 0
        val heroPicture = rememberScenePicture(Pictures.activity(headerSteps, goal))
        val steps = headerSteps
        TabHeader("Activity", "activity", heroPicture, Modifier.scenery(Scene.TERRAIN),
            day = if (date == today) "Today" else if (date == today.minusDays(1)) "Yesterday" else date.format(weekdayDateEn),
            dayInFull = date.format(fullDateEn),
            onPrev = { epochDay-- }, onNext = { epochDay++ }, nextEnabled = date < today) {
            HeroNumber(AnnotatedString(fmtInt(steps)), "steps", Modifier.semantics(mergeDescendants = true) {})
            Gap(8)
            val left = goal - steps
            Text(when {
                left < 0 -> "${fmtInt(-left)} over your goal of ${fmtInt(goal)}"
                left == 0 -> "Your goal of ${fmtInt(goal)}, reached"
                else -> "${fmtInt(left)} to your goal, about ${(left / 100.0).roundToInt()} minutes of brisk walking"
            }, style = HL.type.lead, color = c.inkSoft)
        }
        Column(Modifier.padding(horizontal = Gutter)) {
            Gap(20)
            val d = day
            // ---- Steps against the goal ----
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Ring(steps / goal.toFloat(), move, size = 132.dp, stroke = 12.dp, description = "$steps steps, ${steps * 100 / goal} percent of the $goal step goal") {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${steps * 100 / goal}%", style = HL.type.stat.copy(fontSize = 30.sp), color = c.ink)
                            Text("of goal", style = HL.type.caption, color = c.inkSoft)
                        }
                    }
                    Spacer(Modifier.width(18.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Fact("Distance", (if (date == today) live?.distanceM else null)?.let { "%.2f".format(it / 1000.0) } ?: d?.distanceM?.let { "%.2f".format(it / 1000.0) } ?: "–", unit = "km")
                        // Heartline's estimate (heart rate minute by minute) leads; today the watch's own count, mostly
                        // from steps, sits under it, since the two often differ and the watch face shows the watch's.
                        val watchKcal = if (date == today) live?.calories?.takeIf { it > 0 } else null
                        val ownKcal = d?.caloriesKcal?.takeIf { it > 0 }
                        Fact("Calories", fmtInt(ownKcal ?: watchKcal), unit = "kcal",
                            note = if (ownKcal != null && watchKcal != null) "Watch says $watchKcal" else null)
                        Fact("Active", paddedHoursMinutes(d?.activeMinutes))
                    }
                }
            }
            // ---- Workouts, first: what most visits here are for ----
            CapturePanel(controller, nav)
            d?.workouts?.takeIf { it.isNotEmpty() }?.let { list -> Gap(10); Text("On the watch", style = HL.type.label, color = c.inkSoft); list.forEach { w -> WatchWorkoutRow(w, nav, epochDay) } }
            Gap(10)
            val gym by controller.gymLog.collectAsStateWithLifecycle()
            NavGroup { IconRow(Icons.list, "Gym log", if (gym.isEmpty()) "Import" else "${sessionsOf(gym).size} sessions, ${gym.size} sets") { nav.push(Route.GymLog) } }

            BelowFold {
                // ---- The day ----
                if (d != null && d.stepsTotal > 0) {
                    Heading("Today's steps".takeIf { date == today } ?: "Steps that day")
                    Card(padding = 14.dp) {
                        val hourly = d.stepsByHour.mapNotNull { h -> h.total?.takeIf { it > 0 }?.let { SeriesPoint(dayStart + h.hour * 3600.0, it) } }
                        InteractiveChart(emptyList(), dayStart.toDouble(), dayStart + 86_400.0, height = 150.dp,
                            bars = listOf(ChartBars(hourly, 3600.0, move, "Steps", "", format = { "%,.0f".format(it) })),
                            readoutX = { t -> "%s–%s".format(epochClock(t - (t - dayStart) % 3600), epochClock(t - (t - dayStart) % 3600 + 3600)) },
                            minSpan = 3 * 3600.0, title = "Steps hour by hour")
                        hourly.maxByOrNull { it.v }?.let { top -> Gap(6); MutedText("Busiest hour: ${epochClock(top.t)}, ${fmtInt(top.v.roundToInt())} steps.") }
                    }
                }
                if (d != null && d.minutes.isNotEmpty()) {
                    Gap(10)
                    Fold("Minute by minute", status = "worn ${paddedHoursMinutes(d.wornMinutes)}") {
                        MinuteChart(d.minutes, dayStart, title = date.format(fullDateEn))
                        Gap(8)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("Deep" to MinuteState.SLEEP_DEEP, "Light" to MinuteState.SLEEP_LIGHT, "REM" to MinuteState.SLEEP_REM, "Active" to MinuteState.ACTIVE,
                                "Still" to MinuteState.IDLE, "Charging" to MinuteState.CHARGING).forEach { (l, s) ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(9.dp).clip(RoundedCornerShape(2.dp)).background(stateColor(s, c) ?: Color.Transparent))
                                    Spacer(Modifier.width(5.dp)); Text(l, style = HL.type.caption, color = c.inkSoft)
                                }
                            }
                        }
                        Gap(6)
                        Row(Modifier.fillMaxWidth()) {
                            Fact("Worn", paddedHoursMinutes(d.wornMinutes), Modifier.weight(1f))
                            Fact("Heart rate", if (d.hrMin != null) "${d.hrMin}–${d.hrMax}" else "–", Modifier.weight(1f), unit = "bpm")
                            Fact("Average", fmtInt(d.hrAvg), Modifier.weight(1f), unit = "bpm")
                        }
                    }
                }
            }

            BelowFold(after = 2) {
                // ---- Two weeks ----
                Heading("Two weeks")
                trends.seriesOf("steps")?.let { s ->
                    Card(Modifier.section(nav, "steps"), padding = 14.dp) {
                        val vals = s.points.mapNotNull { it.value }
                        DayBars(s.points, move, reference = goal.toDouble(), referenceLabel = "goal, ${fmtInt(goal)} steps", unit = "steps")
                        Gap(12)
                        Row(Modifier.fillMaxWidth()) {
                            Fact("Average", fmtInt(vals.takeIf { it.isNotEmpty() }?.average()?.roundToInt()), Modifier.weight(1f))
                            Fact("Goal met", "${vals.count { it >= goal }} of ${vals.size}", Modifier.weight(1f))
                            Fact("Best", fmtInt(vals.maxOrNull()?.roundToInt()), Modifier.weight(1f))
                        }
                        TrendExtras(s)
                    }
                    Gap(10)
                }
                TrendTiles(listOf(trends.seriesOf("active"), trends.seriesOf("strain"), trends.seriesOf("pai")), nav)
            }
            Gap(28)
        }
    }
}

/** One workout recorded by the watch itself. */
@Composable
private fun WatchWorkoutRow(w: WorkoutUi, nav: Navigator, epochDay: Long) {
    val c = HL.colors
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open workout", role = Role.Button) { nav.push(Route.Workout(w.start, epochDay)) }
        .semantics(mergeDescendants = true) {}.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        WorkoutLabel(w, "${timeOf(w.start)}, ${w.durationS / 60} min" + (w.calories?.let { ", $it kcal" } ?: "") +
            ((w.detail?.gps?.distanceM ?: w.distanceM)?.takeIf { it > 0 }?.let { ", %.2f km".format(it / 1000.0) } ?: ""))
        Column(horizontalAlignment = Alignment.End) {
            Text("${fmtInt(w.avgHr)} bpm", style = HL.type.stat.copy(fontSize = 20.sp), color = c.ink)
            MutedText("max ${fmtInt(w.maxHr)}")
        }
    }
    HorizontalDivider(color = c.line)
}

@Composable
internal fun RowScope.WorkoutLabel(w: WorkoutUi, detail: String) {
    Column(Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(w.type, style = HL.type.bodyStrong, color = HL.colors.ink)
            if (w.friend) FriendTag(Modifier.padding(start = 8.dp))
        }
        MutedText(detail)
    }
}
