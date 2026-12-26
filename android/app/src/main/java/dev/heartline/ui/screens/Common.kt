package dev.heartline.ui.screens

import dev.heartline.ui.components.scenes.DayChip
import dev.heartline.ui.components.scenes.FadingPicture
import dev.heartline.ui.components.scenes.LocalPageLook
import dev.heartline.ui.components.scenes.LocalPageScroll
import dev.heartline.ui.components.scenes.PictureHeader
import dev.heartline.ui.components.scenes.ScenePicture
import dev.heartline.ui.components.scenes.SkyRoom
import dev.heartline.ui.components.scenes.SkyTitle
import dev.heartline.ui.components.scenes.rememberScenePicture
import android.app.Activity
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.heartline.ui.Icons
import dev.heartline.ui.Navigator
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.Radius
import dev.heartline.ui.theme.raised
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

val Gutter = 20.dp

/** Tabs keep one scroll position each, so coming back from a sub-screen lands where you left. Sub-screens get null. */
val LocalTabScroll = staticCompositionLocalOf<ScrollState?> { null }
/** True while a banner (a heart check, a capture, find phone) sits under the status bar, so screens don't leave room for it again. */
val LocalStatusBarCovered = compositionLocalOf { false }
/** Measured height of the pinned top floating banner overlay (including status bar inset), or 0.dp when none is shown. */
val LocalFloatingBannerHeight = compositionLocalOf { 0.dp }
/** Bottom space reserved for the floating tab capsule on main tabs, so scrollable content clears it. */
val LocalBottomBarPadding = compositionLocalOf { 0.dp }

/** Pull down to refresh on the tabs: whether a refresh is running, and what pulling starts. */
data class PageRefresh(val refreshing: Boolean, val onRefresh: () -> Unit)
val LocalPageRefresh = compositionLocalOf<PageRefresh?> { null }

/**
 * A full-height scrolling page. It draws behind the status bar, at rest and scrolled: nothing is laid under the clock
 * and icons (the owner doesn't want that strip darkened). [wholePicture]: it opens on its whole picture, not a slice.
 */
@Composable
fun ScrollPage(state: ScrollState = LocalTabScroll.current ?: rememberScrollState(), wholePicture: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    // Where the picture under the clock has given way to the page: about half the screen's width down a whole picture.
    val pictureEnds = with(LocalDensity.current) {
        (if (wholePicture) LocalConfiguration.current.screenWidthDp.dp / 2 else 80.dp).roundToPx()
    }
    val pastPicture by remember(state, pictureEnds) { derivedStateOf { state.value > pictureEnds } }
    val look = LocalPageLook.current
    val iconsDark = rememberUpdatedState(if (look.picture != null && !pastPicture) look.lightSky else !HL.colors.isDark)
    LocalStatusBarIcons.current?.let { icons ->
        LifecycleStartEffect(icons) { icons.pages += iconsDark; onStopOrDispose { icons.pages -= iconsDark } }
    }
    val refresh = LocalPageRefresh.current
    val bottomPad = LocalBottomBarPadding.current
    val body: @Composable ColumnScope.() -> Unit = {
        content()
        if (bottomPad > 0.dp) Spacer(Modifier.height(bottomPad + 12.dp))
    }
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalPageScroll provides state) {
            if (refresh == null) Column(Modifier.fillMaxSize().verticalScroll(state), content = body)
            else PullToRefreshBox(refresh.refreshing, refresh.onRefresh, Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().verticalScroll(state), content = body)
            }
        }
    }
}

/**
 * The part of a page below the first screenful, built [after] frames later, so opening the page waits only for what
 * shows. At once when the page opens further down.
 */
@Composable
internal fun ColumnScope.BelowFold(after: Int = 1, content: @Composable ColumnScope.() -> Unit) {
    val scroll = LocalPageScroll.current
    var built by remember { mutableStateOf(after == 0 || scroll == null || scroll.value > 0) }
    if (built) content()
    else LaunchedEffect(Unit) { repeat(after) { withFrameNanos {} }; built = true }
}

/** A scrolling screen with a display-face title, optional back arrow and trailing actions, opening on a slice of its picture. */
@Composable
fun Screen(
    title: String?,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = Gutter),
    /** Pass one in to scroll the page from outside (to a focused section, say). */
    scroll: ScrollState? = null,
    /** The page's number, standing at the foot of its whole picture; without it the page opens on a slice. */
    foot: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    ScrollPage(scroll ?: LocalTabScroll.current ?: rememberScrollState(), wholePicture = foot != null) {
        val look = LocalPageLook.current
        val picture = rememberScenePicture(look.picture)
        val statusTop = if (LocalStatusBarCovered.current) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val onTop = if (picture != null) look.onSky else HL.colors.ink
        val titleRow = @Composable {
            if (title != null || onBack != null) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = if (onBack != null) 6.dp else Gutter, end = Gutter), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.back, contentDescription = "Back", tint = onTop) }
                if (title != null) Text(title, style = HL.type.title, color = onTop, maxLines = 1, modifier = Modifier.weight(1f).semantics { heading() })
                else Spacer(Modifier.weight(1f))
                trailing?.invoke()
            }
        }
        if (picture != null && foot != null) {
            PictureHeader(picture, "page-hero-art", sky = { Column(Modifier.padding(top = statusTop + 6.dp)) { titleRow() } }) {
                Column(Modifier.fillMaxWidth().padding(horizontal = Gutter), content = foot)
            }
            Spacer(Modifier.height(18.dp))
        } else {
            // It takes no room of its own: the page's first lines stand on the part that has thinned away.
            if (picture != null) FadingPicture(picture, Modifier.layout { m, cs -> val p = m.measure(cs); layout(p.width, 0) { p.place(0, 0) } }
                .fillMaxWidth().height(statusTop + 176.dp), fadeFrom = 0.3f, alignment = BiasAlignment(0f, -0.32f))
            Column(Modifier.fillMaxWidth().padding(top = statusTop + 6.dp)) {
                titleRow()
                Spacer(Modifier.height(if (picture != null) 46.dp else if (subtitle != null) 4.dp else 14.dp))
                if (subtitle != null) ShortText(subtitle, HL.type.lead, if (picture != null) HL.colors.ink.copy(alpha = 0.86f) else HL.colors.inkSoft,
                    Modifier.padding(horizontal = Gutter).padding(bottom = 16.dp).widthIn(max = 560.dp))
                if (foot != null) Column(Modifier.fillMaxWidth().padding(horizontal = Gutter).padding(bottom = 18.dp), content = foot)
            }
        }
        Column(Modifier.padding(contentPadding), verticalArrangement = Arrangement.spacedBy(0.dp), content = content)
        Spacer(Modifier.height(32.dp))
    }
}

/**
 * The top of Sleep, Heart and Activity: the title and the day on the picture's sky, and [foot] (the page's number) at
 * its foot. Without a picture they follow each other over [drawn], the scene drawn in code.
 */
@Composable
internal fun TabHeader(title: String, name: String, picture: ScenePicture?, drawn: Modifier, day: String, dayInFull: String, onPrev: () -> Unit, onNext: () -> Unit,
                       nextEnabled: Boolean, foot: @Composable ColumnScope.() -> Unit) {
    val chip = @Composable { DayChip(day, dayInFull, onPrev, onNext, nextEnabled) }
    if (picture != null) PictureHeader(picture, "$name-hero-art", sky = {
        SkyTitle(title, LocalPageLook.current.onSky, "$name-hero-heading", Modifier.heroFallbackTopPadding(6.dp).padding(horizontal = Gutter), chip)
    }) { Column(Modifier.fillMaxWidth().padding(horizontal = Gutter).testTag("$name-hero-foot"), content = foot) }
    else Column(Modifier.fillMaxWidth().then(drawn).heroFallbackTopPadding().padding(horizontal = Gutter)) {
        SkyTitle(title, HL.colors.ink, "$name-hero-heading", trailing = chip)
        Gap(12)
        foot()
    }
}

/** True inside a [FoldGroup], where folds are lines on one card rather than cards of their own. */
private val LocalFoldGroup = compositionLocalOf { false }

/** Several folds that belong together, on one card. Put a [FoldLine] between them. */
@Composable
internal fun FoldGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(HL.colors.surface)) {
        CompositionLocalProvider(LocalFoldGroup provides true) { content() }
    }
}

@Composable
internal fun FoldLine() = HorizontalDivider(color = HL.colors.line, modifier = Modifier.padding(horizontal = 16.dp))

/** Something folded away under a line that opens it. [status] says what's inside in a word, on the right while closed. */
@Composable
internal fun Fold(title: String, modifier: Modifier = Modifier, status: String? = null, startOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val c = HL.colors
    var open by rememberSaveable(title) { mutableStateOf(startOpen) }
    val card = if (LocalFoldGroup.current) Modifier else Modifier.clip(RoundedCornerShape(Radius.card)).background(c.surface)
    Column(modifier.fillMaxWidth().then(card).animateContentSize()) {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Close" else "Open", role = Role.Button) { open = !open }.heightIn(min = 54.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = HL.type.rowTitle, color = c.ink, modifier = Modifier.weight(1f))
            if (status != null && !open) Text(status, style = HL.type.small, color = c.inkSoft, maxLines = 1, modifier = Modifier.padding(end = 10.dp))
            Turning(open)
        }
        if (open) CompositionLocalProvider(LocalFullText provides true, LocalFoldGroup provides false) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), content = content)
        }
    }
}

/**
 * Whether the clock and icons at the top are dark. A page at rest follows its picture's sky, which can be dark on a light
 * theme and light on a dark one; once scrolled past it, or without a picture, it follows the theme. Pages say so while they are
 * shown, the newest one winning during a cross-fade.
 */
class StatusBarIcons { internal val pages = mutableStateListOf<State<Boolean>>() }
val LocalStatusBarIcons = staticCompositionLocalOf<StatusBarIcons?> { null }

@Composable
internal fun rememberStatusBarIcons(darkByDefault: Boolean): StatusBarIcons {
    val icons = remember { StatusBarIcons() }
    val dark = icons.pages.lastOrNull()?.value ?: darkByDefault
    val view = LocalView.current
    SideEffect {
        (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = dark }
    }
    return icons
}

/** A tappable list row with an optional detail line and chevron. */
@Composable
fun NavRow(title: String, detail: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = HL.type.bodyStrong, color = HL.colors.ink)
            if (detail != null) Text(detail, style = HL.type.small, color = HL.colors.inkSoft)
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.chevron, contentDescription = null, tint = HL.colors.inkSoft, modifier = Modifier.size(18.dp))
    }
    HorizontalDivider(color = HL.colors.line)
}

/** Rows grouped on one rounded card; the last row's divider is tucked away under the card's edge. */
@Composable
fun NavGroup(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(Radius.card)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(shape).background(HL.colors.surface)
        .padding(horizontal = 16.dp)
        .layout { m, c -> val p = m.measure(c); layout(p.width, (p.height - 1.dp.roundToPx()).coerceAtLeast(0)) { p.place(0, 0) } }
        .clipToBounds(), content = content)
}

/**
 * Top padding for a tab's fallback (drawn) hero header when no rendered picture is shown: reserves [extraTop] below the
 * status bar, or clears [LocalFloatingBannerHeight] without double-insetting the status bar.
 */
@Composable
fun Modifier.heroFallbackTopPadding(extraTop: Dp = 22.dp + SkyRoom): Modifier {
    val covered = LocalStatusBarCovered.current
    val overlayHeight = LocalFloatingBannerHeight.current
    if (overlayHeight > 0.dp) {
        val statusTop = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }
        return this.padding(top = maxOf(statusTop + extraTop, overlayHeight + 16.dp))
    }
    return (if (covered) this else this.statusBarsPadding()).padding(top = extraTop)
}

@Composable
fun Gap(h: Int = 16) = Spacer(Modifier.height(h.dp))

private val zone get() = ZoneId.systemDefault()
fun timeOf(ts: Long): String = epochClock(ts.toDouble())
fun dateTimeOf(ts: Long): String = weekdayDateTime.local.format(Instant.ofEpochSecond(ts).atZone(zone))
fun dayLabel(d: LocalDate): String {
    val today = LocalDate.now(zone)
    return when (d) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> shortWeekdayDay.local.format(d)
    }
}
fun agoOf(ts: Long): String {
    val s = System.currentTimeMillis() / 1000 - ts
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60} min ago"
        s < 86400 -> "${s / 3600} h ago"
        else -> "${s / 86400} d ago"
    }
}

/**
 * Marks a card as a section links can jump to: when [nav]'s focus is [key], the tab scrolls it near the top and outlines
 * it for a moment. Only works on tab pages (they share [LocalTabScroll]).
 */
@Composable
fun Modifier.section(nav: Navigator, key: String): Modifier {
    val scroll = LocalTabScroll.current ?: return this
    val density = LocalDensity.current
    var top by remember { mutableStateOf<Float?>(null) }
    var flash by remember { mutableStateOf(false) }
    val focused = nav.focus == key
    // Keyed on the position becoming known, not on its value, which changes while scrolling.
    LaunchedEffect(focused, top != null) {
        if (!focused || top == null) return@LaunchedEffect
        if (!scroll.focusAt(density, Float::toInt) { top }) return@LaunchedEffect
        flash = true
        // Done: forget the focus now, so coming back to this tab later keeps wherever you scrolled.
        nav.focus = null
    }
    LaunchedEffect(flash) { if (flash) { delay(1800); flash = false } }
    return this.then(Modifier.onGloballyPositioned { top = it.positionInRoot().y })
        .then(if (flash) Modifier.border(2.dp, HL.colors.pulse, RoundedCornerShape(18.dp)) else Modifier)
}

/**
 * A section title that links can jump to. Its outline reaches 12 dp past the text on each side (into the page gutter)
 * with room above and below, so the highlight frames the title like a card instead of clipping the letters.
 */
@Composable
fun FocusTitle(nav: Navigator, key: String, title: String) {
    val bleed = 12.dp
    Box(
        Modifier.fillMaxWidth()
            .layout { m, c ->
                val extra = bleed.roundToPx()
                val p = m.measure(c.copy(minWidth = c.maxWidth + 2 * extra, maxWidth = c.maxWidth + 2 * extra))
                layout(c.maxWidth, p.height) { p.place(-extra, 0) }
            }
            .section(nav, key)
            .padding(horizontal = bleed, vertical = 10.dp),
    ) { SectionTitle(title) }
}

/** Monospaced, selectable text on a tinted panel: JSON, prompts, tool results, AI replies. */
@Composable
internal fun Code(text: String) {
    SelectionContainer {
        Text(text, style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp, color = HL.colors.ink),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(HL.colors.raised).padding(10.dp))
    }
}

internal suspend fun ScrollState.focusAt(density: Density, pixels: (Float) -> Int, top: () -> Float?): Boolean {
    delay(150)
    val y = top() ?: return false
    animateScrollTo(pixels(value + y - with(density) { 96.dp.toPx() }).coerceAtLeast(0))
    return true
}

@Composable
internal fun rememberFocusScroller(scroll: ScrollState, focus: String?): (String) -> Modifier {
    val tops = remember { mutableStateMapOf<String, Float>() }
    val density = LocalDensity.current
    // The position changes while scrolling. Only start when the heading first appears.
    val anchored = focus != null && tops.containsKey(focus)
    LaunchedEffect(focus, anchored) {
        if (!anchored) return@LaunchedEffect
        scroll.focusAt(density, Float::roundToInt) { tops[focus] }
    }
    return { key -> Modifier.onGloballyPositioned { tops[key] = it.positionInRoot().y } }
}
