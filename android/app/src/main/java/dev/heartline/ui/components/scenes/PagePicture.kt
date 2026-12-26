package dev.heartline.ui.components.scenes

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import dev.heartline.ui.Icons
import dev.heartline.ui.theme.HL
import kotlin.math.roundToInt

/*
 * The rendered picture a page opens on, and the colour the page takes from it.
 *
 * On the tabs the title and the day sit on the picture's sky and the page's main number at its foot, where the picture
 * has thinned into the page. Inner pages open on a slice of the picture of the tab they belong to.
 */

/**
 * What a page looks like: the picture it opens on (null for the settings pages, which are only tinted), and the [hue]
 * its paper and cards take, read off that picture. [lightSky] pictures need dark text over their top.
 */
@Immutable
data class PageLook(@DrawableRes val picture: Int?, val hue: Float, val lightSky: Boolean = false) {
    /** Text and icons on the picture's sky. It belongs to the picture, so it is the same in every theme. */
    val onSky: Color get() = if (lightSky) Color(0xFF13202C) else Color.White
}

val LocalPageLook = compositionLocalOf { PageLook(null, 232f) }

/** Every place in the app, as it looks now: some change with the day (the sea) or with your data (the tree, the stones). */
@Immutable
data class Looks(val today: PageLook, val sleep: PageLook, val heart: PageLook, val activity: PageLook, val healthAge: PageLook, val stress: PageLook,
            val body: PageLook, val insights: PageLook, val trends: PageLook, val workout: PageLook, val watch: PageLook)
val LocalLooks = compositionLocalOf { PageLook(null, 232f).let { Looks(it, it, it, it, it, it, it, it, it, it, it) } }

/**
 * [picture] filling this element's width, thinning into the page from [fadeFrom] down. On dark pages the page's
 * colour closes over it (not a mask: that needs a layer of its own, which the glass pills over it came out without);
 * on light ones it dissolves through a mist of its own colour, because these pictures end nearly black and fading black
 * straight into a pale page leaves a band of dirty grey.
 *
 * It scrolls a little slower than the page. The fade stays with the page, so what stands on it stays readable.
 */
@Composable
fun FadingPicture(picture: ScenePicture, modifier: Modifier, fadeFrom: Float = 0.52f, alignment: Alignment = Alignment.TopCenter,
                  /** Doesn't drift with the page's scroll: for a tile. */ still: Boolean = false,
                  /** The colour it dissolves into. */ into: Color = HL.colors.paper) {
    val c = HL.colors
    val scroll = LocalPageScroll.current
    val drift = if (!still && rememberMotionAllowed()) 0.16f else 0f
    fun at(k: Float) = fadeFrom + (1f - fadeFrom) * k
    Box(
        modifier.clipToBounds()
            .drawWithCache {
                val fade = if (c.isDark) Brush.verticalGradient(at(0f) to into.copy(alpha = 0f), at(0.29f) to into.copy(alpha = 0.28f),
                    at(0.56f) to into.copy(alpha = 0.74f), at(0.79f) to into.copy(alpha = 0.94f), 1f to into)
                else Brush.verticalGradient(at(-0.1f) to c.mist.copy(alpha = 0f), at(0.13f) to c.mist.copy(alpha = 0.45f),
                    at(0.42f) to c.mistPale.copy(alpha = 0.9f), at(0.74f) to into, 1f to into)
                onDrawWithContent { drawContent(); drawRect(fade) }
            },
    ) {
        picture.bitmap?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, alignment = alignment,
            modifier = Modifier.fillMaxSize().then(if (drift > 0f) Modifier.graphicsLayer { translationY = (scroll?.value ?: 0) * drift } else Modifier)) }
    }
}

/** How far the page's number reaches up into the foot of the picture. */
private val FootOverlap = 74.dp

/**
 * A tab's opening: [picture] whole and full width, [sky] over its top and [foot] standing at its foot. [tag] names the
 * picture for the tests.
 */
@Composable
fun PictureHeader(picture: ScenePicture, tag: String, sky: @Composable () -> Unit, foot: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        FadingPicture(picture, Modifier.fillMaxWidth().aspectRatio(Pictures.RATIO).testTag(tag))
        sky()
        Column(Modifier.fillMaxWidth().underPicture(1f / Pictures.RATIO, FootOverlap), content = foot)
    }
}

/** Starts this element [overlap] above the foot of a full-width picture whose height is [ratio] of its width. */
private fun Modifier.underPicture(ratio: Float, overlap: Dp) = layout { m, cs ->
    val top = (cs.maxWidth * ratio).roundToInt() - overlap.roundToPx()
    val pl = m.measure(cs.offset(0, -top))
    layout(pl.width, pl.height + top) { pl.place(0, top) }
}

/** A tab's title on the sky, with what goes at its right ([trailing]). */
@Composable
fun SkyTitle(title: String, colour: Color, tag: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = HL.type.title.copy(fontSize = 38.sp, lineHeight = 42.sp), color = colour, maxLines = 1,
            modifier = Modifier.weight(1f).semantics { heading() }.testTag(tag))
        trailing()
    }
}

/** The dark, see-through chip that small controls on a picture sit in, readable over any sky. */
fun Modifier.onPictureChip(): Modifier = clip(RoundedCornerShape(50)).background(Color(0xFF0A0C14).copy(alpha = 0.42f))

/** The day a tab shows, with earlier and later either side. [spoken] is the day in full for screen readers. */
@Composable
fun DayChip(label: String, spoken: String, onPrev: () -> Unit, onNext: () -> Unit, nextEnabled: Boolean) {
    Row(Modifier.onPictureChip().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clickable(onClickLabel = "Earlier", role = Role.Button, onClick = onPrev).semantics { contentDescription = "Earlier" },
            contentAlignment = Alignment.Center) { Icon(Icons.back, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
        Text(label, style = HL.type.rowTitle, color = Color.White, maxLines = 1, modifier = Modifier.semantics { contentDescription = spoken })
        Box(Modifier.size(44.dp).clickable(enabled = nextEnabled, onClickLabel = "Later", role = Role.Button, onClick = onNext).semantics { contentDescription = "Later" },
            contentAlignment = Alignment.Center) { Icon(Icons.chevron, null, tint = Color.White.copy(alpha = if (nextEnabled) 1f else 0.35f), modifier = Modifier.size(18.dp)) }
    }
}

/** A page's main number, with a [word] (its unit or its meaning) on the same baseline. */
@Composable
fun HeroNumber(number: AnnotatedString, word: String?, modifier: Modifier = Modifier, colour: Color = HL.colors.ink) {
    Row(modifier) {
        Text(number, Modifier.alignByBaseline(), style = HL.type.hero, color = colour, maxLines = 1, softWrap = false)
        if (word != null) Text(word, Modifier.alignByBaseline().padding(start = 12.dp), style = HL.type.section, color = HL.colors.ink, maxLines = 1, softWrap = false)
    }
}

/** "7h 04m" for [HeroNumber], the letters smaller than the figures. */
fun heroHours(minutes: Int?): AnnotatedString = buildAnnotatedString {
    if (minutes == null) { append("–"); return@buildAnnotatedString }
    val unit = SpanStyle(fontSize = 0.45.em)
    append("${minutes / 60}"); withStyle(unit) { append("h ") }
    append("%02d".format(minutes % 60)); withStyle(unit) { append("m") }
}

private val Double.em get() = TextUnit(toFloat(), TextUnitType.Em)
