package dev.heartline.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.heartline.app.ZoneTimeUi
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.Palette

/** Zone colours run from the calm sleep blues to the pulse red, so the top zone reads as effort. */
fun zoneColor(zone: Int, c: Palette): Color = when (zone) {
    1 -> c.sleepLight; 2 -> c.sleepDeep; 3 -> c.ok; 4 -> c.warn; else -> c.pulse
}

fun segmentColor(kind: String, c: Palette): Color = when (kind) {
    "lifting" -> c.pulse; "running" -> c.warn; "walking" -> c.ok; "rest" -> c.idle; else -> c.line
}

fun clock(seconds: Double): String { val s = seconds.toInt(); return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

/** Minutes in each heart-rate zone as horizontal bars, top zone first. */
@Composable
fun ZoneBars(zones: List<ZoneTimeUi>, modifier: Modifier = Modifier) {
    val c = HL.colors
    val total = zones.sumOf { it.seconds }.coerceAtLeast(1)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        zones.sortedByDescending { it.zone }.forEach { z ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(112.dp)) {
                    Text(z.name, style = HL.type.label, color = c.ink)
                    Text(if (z.highBpm == null) "${z.lowBpm}+ bpm" else "${z.lowBpm}–${z.highBpm} bpm", style = HL.type.small, color = c.inkSoft)
                }
                Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(c.line)) {
                    Box(Modifier.fillMaxWidth(z.seconds.toFloat() / total).height(10.dp).clip(RoundedCornerShape(5.dp)).background(zoneColor(z.zone, c)))
                }
                Spacer(Modifier.width(10.dp))
                Text(fmtHm((z.seconds + 30) / 60), style = HL.type.label, color = c.ink, modifier = Modifier.width(52.dp))
            }
        }
    }
}

@Composable
fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Spacer(Modifier.width(5.dp))
        Text(label, style = HL.type.small, color = HL.colors.inkSoft)
    }
}
