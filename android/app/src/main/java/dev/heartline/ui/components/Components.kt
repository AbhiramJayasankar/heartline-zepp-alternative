package dev.heartline.ui.components

import dev.heartline.ui.components.scenes.onPictureChip
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.heartline.app.LinkState
import dev.heartline.ui.Icons
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.Radius
import dev.heartline.ui.theme.raised

/** ECG chart paper: a 1 mm-style minor grid with a heavier line every fifth step. Only behind live signals. */
fun Modifier.ecgPaper(minor: Color, major: Color, step: Dp = 6.dp): Modifier = drawBehind {
    val s = step.toPx()
    val w = size.width
    val h = size.height
    var i = 0
    var x = 0f
    while (x <= w) {
        drawLine(if (i % 5 == 0) major else minor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
        x += s; i++
    }
    i = 0
    var y = 0f
    while (y <= h) {
        drawLine(if (i % 5 == 0) major else minor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        y += s; i++
    }
}

@Composable
fun Modifier.paper(): Modifier = ecgPaper(HL.colors.gridMinor, HL.colors.gridMajor)

/** [PULSE] starts a measurement and turns red while it runs; [DANGER] removes something or stops an alarm. */
enum class ButtonStyle { PRIMARY, PULSE, QUIET, DANGER }

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ButtonStyle = ButtonStyle.PRIMARY,
    enabled: Boolean = true,
    pressed: Boolean = false,
    /** Full height. A quiet button is lower, to sit in a row of text; beside or under a full one it has to match it. */
    tall: Boolean = style != ButtonStyle.QUIET,
) {
    val c = HL.colors
    val (bg, fg, border) = when (style) {
        ButtonStyle.PRIMARY -> Triple(c.ink, c.paper, c.ink)
        ButtonStyle.PULSE -> if (pressed) Triple(c.pulse, c.surface, c.pulse) else Triple(c.ink, c.paper, c.ink)
        ButtonStyle.DANGER -> if (pressed) Triple(c.pulse, c.surface, c.pulse) else Triple(c.surface, c.pulse, c.pulse)
        ButtonStyle.QUIET -> Triple(c.raised, c.ink, c.raised)
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        color = bg,
        contentColor = fg,
        border = BorderStroke(1.5.dp, border),
        modifier = modifier,
    ) {
        Box(Modifier.padding(horizontal = if (style == ButtonStyle.QUIET) 14.dp else 20.dp, vertical = if (tall) 12.dp else 8.dp), contentAlignment = Alignment.Center) {
            Text(text, style = HL.type.button, color = if (enabled) fg else fg.copy(alpha = 0.4f), maxLines = 1, softWrap = false)
        }
    }
}

/** Segmented choice, used for ranges and measurement lengths. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val c = HL.colors
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(c.raised)
            .padding(3.dp),
    ) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) c.ink else c.raised)
                    .clickable(role = Role.RadioButton) { onSelect(value) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(label, style = HL.type.label, color = if (on) c.paper else c.inkSoft)
            }
        }
    }
}

/** A labelled number in the display face, with an optional small unit. */
@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier, unit: String? = null, big: Boolean = false, color: Color = HL.colors.ink) {
    Column(modifier) {
        Text(label, style = HL.type.label, color = HL.colors.inkSoft)
        Text(
            buildAnnotatedString {
                append(value)
                if (unit != null && value != "–") withStyle(SpanStyle(fontSize = HL.type.label.fontSize, color = HL.colors.inkSoft, fontFamily = HL.type.label.fontFamily)) { append(" $unit") }
            },
            style = if (big) HL.type.score else HL.type.stat,
            color = color,
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    // The same gap under it as under [Heading], so a section's first row sits the same distance below its title on every page.
    Row(modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text, style = HL.type.section, color = HL.colors.ink, modifier = Modifier.weight(1f, fill = false).semantics { heading() })
        if (trailing != null) Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, wash: Boolean = false, padding: PaddingValues = PaddingValues(16.dp), content: @Composable ColumnScope.() -> Unit) {
    val c = HL.colors
    // The same face as [dev.heartline.ui.components.Card], so older pages and newer ones match.
    val shape = RoundedCornerShape(Radius.card)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (wash) c.raised else c.surface)
            .padding(padding),
        content = content,
    )
}

/** One look for every switch: on in the "good" green, off a neutral grey that doesn't read as a warning in the warm themes. */
@Composable
fun switchColors(): SwitchColors {
    val c = HL.colors
    val off = c.inkSoft.copy(alpha = if (c.isDark) 0.32f else 0.24f)
    return SwitchDefaults.colors(
        checkedTrackColor = c.ok, checkedThumbColor = c.surface, checkedBorderColor = c.ok,
        uncheckedTrackColor = off, uncheckedThumbColor = c.surface, uncheckedBorderColor = Color.Transparent,
    )
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp) = Box(Modifier.size(size).clip(CircleShape).background(color))

/** The connection in a word or two. */
val LinkState.words: String get() = when (this) {
    LinkState.CONNECTED -> "Connected"
    LinkState.SCANNING -> "Looking for the watch"
    LinkState.CONNECTING -> "Connecting"
    LinkState.AUTHENTICATING -> "Unlocking"
    LinkState.ERROR -> "Not reachable"
    LinkState.DISCONNECTED -> "Not connected"
}

/**
 * The watch's state at the top right of Today and Watch: its icon (crossed out when there is no link), then [content].
 * The size and place of the [DayChip] on the other tabs, so the corner doesn't change from tab to tab. [onPicture]: it
 * stands on a picture rather than on the page's colour. [content] gets the colour to draw in.
 */
@Composable
fun WatchPill(state: LinkState, onPicture: Boolean, modifier: Modifier = Modifier, iconTag: String = "", onClick: (() -> Unit)? = null, content: @Composable (Color) -> Unit) {
    val c = HL.colors
    val ink = if (onPicture) Color.White else c.ink
    val open = if (onClick == null) Modifier else Modifier.clickable(onClickLabel = "Open the Watch page", role = Role.Button, onClick = onClick)
    Row((if (onPicture) modifier.onPictureChip() else modifier.clip(RoundedCornerShape(50)).background(c.surface)).then(open)
        .height(44.dp).padding(start = 13.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        val connected = state == LinkState.CONNECTED
        Icon(if (connected) Icons.watchConnected else Icons.watchDisconnected,
            contentDescription = if (connected) "Watch connected" else "Watch disconnected" + if (state == LinkState.DISCONNECTED) "" else ", " + state.words.replaceFirstChar { it.lowercase() },
            tint = if (state == LinkState.ERROR && !onPicture) c.pulse else ink, modifier = Modifier.size(20.dp).testTag(iconTag))
        content(ink)
    }
}

@Composable
fun BatteryGlyph(level: Int, charging: Boolean, modifier: Modifier = Modifier, colour: Color = HL.colors.ink, style: TextStyle = HL.type.label) {
    val c = HL.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(width = 24.dp, height = 12.dp)
                .border(1.5.dp, colour, RoundedCornerShape(3.dp))
                .padding(2.dp),
        ) {
            Box(Modifier.fillMaxWidth(level.coerceIn(0, 100) / 100f).height(8.dp).background(if (level <= 20) c.pulse else colour, RoundedCornerShape(1.dp)))
        }
        Spacer(Modifier.width(6.dp))
        Text("$level%${if (charging) " charging" else ""}", style = style, color = colour)
    }
}

@Composable
fun MutedText(text: String, modifier: Modifier = Modifier) = ShortText(text, HL.type.small, HL.colors.inkSoft, modifier)
