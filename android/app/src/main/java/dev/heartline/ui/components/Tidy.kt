package dev.heartline.ui.components

import dev.heartline.ui.components.charts.label
import dev.heartline.ui.components.scenes.FadingPicture
import dev.heartline.ui.components.scenes.PageLook
import dev.heartline.ui.components.scenes.rememberScenePicture
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.heartline.ui.Icons
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.LocalTheme
import dev.heartline.ui.theme.PaletteTheme
import dev.heartline.ui.theme.forPage

/*
 * What keeps the pages quiet: a page shows its picture, its number and the few things worth seeing, and the rest waits
 * one tap away. Nothing is dropped; it is folded.
 */

/** True inside something the reader has opened, where text shows in full. */
val LocalFullText = compositionLocalOf { false }

/** Longer than this, an explanation shows its first sentence and a "More". About two lines at phone width. */
private const val SHORT = 96

/** The first sentence of [text], or null when it is short enough to show whole. */
internal fun firstSentence(text: String): String? {
    if (text.length <= SHORT) return null
    // A sentence ends at a stop followed by a space and a capital, so "1.3 °C" and "e.g. a run" don't end one.
    val end = Regex("[.!?] (?=[A-Z\"“])").find(text)?.range?.first?.plus(1) ?: return text
    return text.substring(0, end)
}

/** An explanation: its first sentence, and the rest after a tap. Whole when it is short, or inside an opened fold. */
@Composable
fun ShortText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val short = if (LocalFullText.current) null else firstSentence(text)
    if (short == null) { Text(text, style = style, color = color, modifier = modifier); return }
    var open by rememberSaveable(text.take(40)) { mutableStateOf(false) }
    val c = HL.colors
    Text(if (open) AnnotatedString(text) else buildAnnotatedString {
        if (short.length <= SHORT * 1.5) append(short) else append(short.take(SHORT).substringBeforeLast(' ').trimEnd(',', ';', ':') + "…")
        append("  "); withStyle(SpanStyle(color = c.ink, fontWeight = FontWeight.SemiBold)) { append("More") }
    }, style = style, color = color, modifier = modifier.clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = if (open) "Show less" else "Show more", role = Role.Button) { open = !open }.animateContentSize())
}

/** Things folded away inside a card: one quiet line, [title], that opens them. */
@Composable
fun Details(title: String = "Details", modifier: Modifier = Modifier, key: String = title, content: @Composable ColumnScope.() -> Unit) {
    val c = HL.colors
    var open by rememberSaveable(key) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().animateContentSize()) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = if (open) "Close" else "Open", role = Role.Button) { open = !open }.heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = HL.type.label, color = c.inkSoft, modifier = Modifier.weight(1f))
            Turning(open)
        }
        if (open) CompositionLocalProvider(LocalFullText provides true) { content() }
    }
}

/** The chevron of a fold: down while closed, up while open. */
@Composable
internal fun Turning(open: Boolean) {
    val turn by animateFloatAsState(if (open) 270f else 90f, label = "fold")
    Icon(Icons.chevron, null, tint = HL.colors.inkSoft, modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = turn })
}

/** A line in a list of pages: its badge, name, and what it is set to now. */
@Composable
fun IconRow(icon: ImageVector, title: String, status: String?, tint: Color = HL.colors.ink, onClick: () -> Unit) {
    val c = HL.colors
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Open $title", role = Role.Button, onClick = onClick).heightIn(min = 58.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(14.dp))
        Text(title, style = HL.type.bodyStrong, color = c.ink, maxLines = 1)
        Text(status.orEmpty(), style = HL.type.small, color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End, modifier = Modifier.weight(1f).padding(start = 12.dp))
        Spacer(Modifier.width(6.dp))
        Icon(Icons.chevron, null, tint = c.inkSoft.copy(alpha = 0.7f), modifier = Modifier.size(15.dp))
    }
}

/**
 * A door to one part of health: a slice of that page's picture with its number at the foot, in that page's own colour,
 * so the tile looks like the place it opens.
 */
@Composable
fun PictureTile(title: String, number: AnnotatedString, sub: String?, look: PageLook, modifier: Modifier = Modifier, height: Dp = 172.dp,
                word: String? = null, bias: Float = -0.1f, onClick: () -> Unit) {
    val theme = LocalTheme.current
    val p = remember(theme, look.hue) { theme.forPage(look.hue) }
    PaletteTheme(p) {
        Box(modifier.height(height).clip(RoundedCornerShape(22.dp)).background(p.surface)
            .clickable(onClickLabel = "Open $title", role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) {}) {
            val picture = rememberScenePicture(look.picture, small = true)
            if (picture != null) FadingPicture(picture, Modifier.fillMaxSize(), fadeFrom = 0.22f, alignment = BiasAlignment(0f, bias), still = true, into = p.surface)
            Text(title, style = HL.type.rowTitle, color = if (picture != null) look.onSky else p.inkSoft, modifier = Modifier.padding(start = 14.dp, top = 12.dp))
            Column(Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 12.dp, bottom = 12.dp)) {
                Row {
                    Text(number, Modifier.alignByBaseline(), style = HL.type.score.copy(fontSize = 38.sp, lineHeight = 40.sp), color = p.ink, maxLines = 1, softWrap = false)
                    if (word != null) Text(word, Modifier.alignByBaseline().padding(start = 5.dp), style = HL.type.label, color = p.inkSoft, maxLines = 1, softWrap = false)
                }
                if (sub != null) Text(sub, style = HL.type.small, color = p.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
