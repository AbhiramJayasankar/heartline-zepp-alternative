package dev.heartline.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.analytics.SleepMovement
import dev.heartline.app.DayPoint
import dev.heartline.app.HeartlineController
import dev.heartline.app.NightSpan
import dev.heartline.app.SleepNightUi
import dev.heartline.ui.components.DayBars
import dev.heartline.ui.components.MutedText
import dev.heartline.ui.theme.Area
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.hue

/** The night's movement and positions (still stretches numbered by which way the watch faced), or null while loading. */
@Composable
internal fun rememberSleepMovement(controller: HeartlineController, n: SleepNightUi, refresh: Int): SleepMovement? {
    val loaded by produceState<SleepMovement?>(null, n.start, n.end, refresh) {
        value = runCatching { controller.sleepMovement(n.start, n.end) }.getOrNull()
    }
    return loaded?.takeIf { it.intensity.isNotEmpty() }
}

/** How many positions each of the last [nights] had, null where none were measured. */
@Composable
private fun rememberPositionCounts(controller: HeartlineController, nights: List<NightSpan>): List<DayPoint> {
    val counts by produceState(nights.map { DayPoint(it.date, null) }, nights) {
        value = nights.map { s ->
            val m = if (s.start != null && s.end != null) runCatching { controller.sleepMovement(s.start, s.end) }.getOrNull() else null
            DayPoint(s.date, m?.takeIf { it.measured }?.positions?.size?.toDouble())
        }
    }
    return counts
}

/**
 * Positions night by night, under the body facts: how many positions you slept in each night that had them measured.
 * Fewer positions with a long still stretch usually goes with a settled night; a lot of turning with a restless one.
 */
@Composable
internal fun PositionsTrend(controller: HeartlineController, nights: List<NightSpan>) {
    val c = HL.colors
    val points = rememberPositionCounts(controller, nights)
    if (points.count { it.value != null } < 2) return
    Gap(12)
    Text("Positions, night by night", style = HL.type.label, color = c.inkSoft)
    DayBars(points, c.hue(Area.SLEEP), height = 90.dp, unit = "positions", format = { "%.0f".format(it) })
    val v = points.mapNotNull { it.value }
    MutedText("${"%.1f".format(v.average())} positions a night on average over the ${v.size} nights with them measured.")
}

/** The Accurate positions switch: without it, positions come only from the overnight HRV recordings. */
@Composable
internal fun AccuratePositionsRow(controller: HeartlineController) {
    val c = HL.colors
    val ov by controller.overnight.collectAsStateWithLifecycle()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Accurate positions", style = HL.type.bodyStrong, color = c.ink)
            Text(if (ov.positions) "On: the motion sensor is read for 20 s every 5 minutes while you sleep, so nearly every still stretch gets a position."
                else "Off: positions come from the overnight HRV recordings only. On uses a little watch battery, and the phone needs to stay connected overnight.",
                style = HL.type.small, color = c.inkSoft)
        }
        Spacer(Modifier.width(10.dp))
        Switch(ov.positions, { controller.setAccuratePositions(it) },
            colors = SwitchDefaults.colors(checkedTrackColor = c.ok, checkedThumbColor = c.surface, uncheckedTrackColor = c.gridMajor, uncheckedThumbColor = c.surface, uncheckedBorderColor = c.gridMajor))
    }
}
