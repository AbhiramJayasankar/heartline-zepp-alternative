package dev.heartline.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.heartline.R

/** The colours a page is drawn in. */
@Immutable
data class Palette(
    val paper: Color,
    val gridMinor: Color,
    val gridMajor: Color,
    val ink: Color,
    val inkSoft: Color,
    val pulse: Color,
    val wash: Color,
    val line: Color,
    val surface: Color,
    val ok: Color,
    val warn: Color,
    val sleepDeep: Color,
    val sleepLight: Color,
    val sleepRem: Color,
    val idle: Color,
    val isDark: Boolean,
    /** Blood oxygen and body readings. */
    val oxygen: Color = Color(0xFF2A7FA8),
    /** Tinted boxes, chips and wells inside the page; [wash] when unset. OLED Black keeps these grey while its page stays black. */
    val box: Color = Color.Unspecified,
    /**
     * Sleep stages on the stages chart and its bars: deep a dark indigo, light a bright blue, REM a pale cyan and awake a
     * red, so the night reads from cool and deep to warm and awake. Night-sky values by default; light themes darken them.
     */
    val stageDeep: Color = Color(0xFF5146D9),
    val stageLight: Color = Color(0xFF2F8CFF),
    val stageRem: Color = Color(0xFF72D7F7),
    val stageAwake: Color = Color(0xFFFF5E4D),
    /** True when the page's paper and cards take the hue of its picture (see [forPage]). */
    val takesHue: Boolean = false,
    /** Light pages: the colours a picture dissolves through on its way into the paper. */
    val mist: Color = paper,
    val mistPale: Color = paper,
)

/** The fill for tinted boxes inside a page (see [Palette.box]); [Palette.wash] is the page-level band behind headers. */
val Palette.raised: Color get() = if (box == Color.Unspecified) wash else box

/**
 * Light: a pale tint of the page's picture, white cards on it. [hue] is in degrees. Ink on this paper is above 14:1 and
 * the softer ink above 5:1 at every hue the pictures give.
 */
private fun pictureLight(hue: Float) = Palette(
    paper = Color.hsl(hue, 0.48f, 0.95f), gridMinor = Color.hsl(hue, 0.32f, 0.93f), gridMajor = Color.hsl(hue, 0.28f, 0.85f),
    ink = Color(0xFF17181C), inkSoft = Color(0xFF5A5C66), pulse = Color(0xFFC8372D),
    wash = Color.hsl(hue, 0.36f, 0.92f), line = Color.hsl(hue, 0.28f, 0.88f), surface = Color.hsl(hue, 0.5f, 0.993f),
    ok = Color(0xFF27774A), warn = Color(0xFFA8641A),
    sleepDeep = Color(0xFF39489A), sleepLight = Color(0xFF8D97C4), sleepRem = Color(0xFFB985B5), idle = Color.hsl(hue, 0.26f, 0.88f),
    isDark = false,
    stageDeep = Color(0xFF3A2FA6), stageLight = Color(0xFF1F74E0), stageRem = Color(0xFF2FB2E2), stageAwake = Color(0xFFDB4334),
    takesHue = true, mist = Color.hsl(hue, 0.42f, 0.46f), mistPale = Color.hsl(hue, 0.50f, 0.81f),
)

/** Picture: a very dark tint of the page's picture, so each page has its own night. */
private fun pictureDark(hue: Float) = Palette(
    paper = Color.hsl(hue, 0.50f, 0.06f), gridMinor = Color.hsl(hue, 0.32f, 0.105f), gridMajor = Color.hsl(hue, 0.26f, 0.20f),
    ink = Color(0xFFF2F2F3), inkSoft = Color.hsl(hue, 0.10f, 0.71f), pulse = Color(0xFFFF6457),
    wash = Color.hsl(hue, 0.42f, 0.09f), line = Color.hsl(hue, 0.26f, 0.22f), surface = Color.hsl(hue, 0.38f, 0.125f),
    ok = Color(0xFF4ADE80), warn = Color(0xFFF5B041),
    sleepDeep = Color(0xFF9AA6FF), sleepLight = Color(0xFF4F5A9E), sleepRem = Color(0xFFD08CE0), idle = Color.hsl(hue, 0.24f, 0.20f),
    isDark = true, oxygen = Color(0xFF4FC3F7), box = Color.hsl(hue, 0.30f, 0.19f),
    takesHue = true,
)

/** The hue a page has when it has no picture to take one from: the night blue of the sleeping lake. */
private const val HOME_HUE = 232f
val LightPalette = pictureLight(HOME_HUE)
val DarkPalette = pictureDark(HOME_HUE)

/** True black for OLED screens: the page is #000 (pixels off) and the cards a plain near-black grey, so the pictures are the only colour. */
val BlackPalette = Palette(
    paper = Color(0xFF000000), gridMinor = Color(0xFF0E0E0F), gridMajor = Color(0xFF202022),
    ink = Color(0xFFF2F2F3), inkSoft = Color(0xFFA1A1A8), pulse = Color(0xFFFF5A4E),
    wash = Color(0xFF000000), line = Color(0xFF28282B), surface = Color(0xFF141416),
    ok = Color(0xFF4ADE80), warn = Color(0xFFF5B041),
    sleepDeep = Color(0xFF9AA6FF), sleepLight = Color(0xFF465094), sleepRem = Color(0xFFD08CE0), idle = Color(0xFF222225),
    isDark = true, oxygen = Color(0xFF4FC3F7), box = Color(0xFF1F1F22),
)

/** This theme on a page whose picture has [hue]. OLED Black stays black everywhere. */
fun Palette.forPage(hue: Float): Palette = when { !takesHue -> this; isDark -> pictureDark(hue); else -> pictureLight(hue) }

/** A ready-made theme: its name, what it's like, and its palette ([ThemeMode.SYSTEM] has none of its own). */
data class ThemeInfo(val mode: ThemeMode, val name: String, val about: String)
val THEMES = listOf(
    ThemeInfo(ThemeMode.DARK, "Picture", "Each page takes its colour from its picture"),
    ThemeInfo(ThemeMode.BLACK, "OLED Black", "True black page, plain grey cards"),
    ThemeInfo(ThemeMode.LIGHT, "Light", "A pale tint of the same pictures"),
    ThemeInfo(ThemeMode.SYSTEM, "Follow phone", "Light by day, Picture when the phone is dark"),
)

/** The palette for [mode]; [systemDark] decides "Follow phone". */
fun paletteFor(mode: ThemeMode, systemDark: Boolean): Palette = when (mode) {
    ThemeMode.SYSTEM -> if (systemDark) DarkPalette else LightPalette
    ThemeMode.LIGHT -> LightPalette; ThemeMode.DARK -> DarkPalette; ThemeMode.BLACK -> BlackPalette
}

/** One hue per part of health, used for its page accent, tile and charts. */
enum class Area { SLEEP, HEART, MOVE, STRESS, BODY, RECOVERY }
fun Palette.hue(a: Area): Color = when (a) {
    Area.SLEEP -> sleepDeep; Area.HEART -> pulse; Area.MOVE -> ok; Area.STRESS -> warn; Area.BODY -> oxygen; Area.RECOVERY -> ink
}

val Display = FontFamily(
    Font(R.font.display_500, FontWeight.Medium),
    Font(R.font.display_700, FontWeight.Bold),
    Font(R.font.display_800, FontWeight.ExtraBold),
)

val Text = FontFamily(
    Font(R.font.text_400, FontWeight.Normal),
    Font(R.font.text_500, FontWeight.Medium),
    Font(R.font.text_600, FontWeight.SemiBold),
    Font(R.font.text_700, FontWeight.Bold),
)

/** Type scale: condensed display face for numbers and headings, grotesk for everything read. */
@Immutable
data class HeartlineType(
    val hero: TextStyle = TextStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 120.sp, lineHeight = 104.sp),
    val score: TextStyle = TextStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 48.sp, lineHeight = 46.sp),
    val stat: TextStyle = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 30.sp),
    val title: TextStyle = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 36.sp),
    val section: TextStyle = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 28.sp),
    val body: TextStyle = TextStyle(fontFamily = Text, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 23.sp),
    val bodyStrong: TextStyle = TextStyle(fontFamily = Text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 23.sp),
    val label: TextStyle = TextStyle(fontFamily = Text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 17.sp),
    val small: TextStyle = TextStyle(fontFamily = Text, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    val button: TextStyle = TextStyle(fontFamily = Text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    /** The first lines under a heading that explain a page or a card: a step down from [body]. */
    val lead: TextStyle = TextStyle(fontFamily = Text, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    /** Body text inside a card or row, where 16 sp would crowd it. */
    val bodySmall: TextStyle = TextStyle(fontFamily = Text, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    /** A row's or a note's own title. */
    val rowTitle: TextStyle = TextStyle(fontFamily = Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    /** Notes under a figure, legends and timestamps. */
    val caption: TextStyle = TextStyle(fontFamily = Text, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    /** Chips, deltas and small labels. */
    val tag: TextStyle = TextStyle(fontFamily = Text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
    /** The ends of a scale or an axis. */
    val micro: TextStyle = TextStyle(fontFamily = Text, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp),
)

/** The corner radii shared across the app. */
object Radius {
    /** Cards, grouped rows and header panels. */
    val card = 18.dp
    /** Boxes inside a card or a page: notes, wells, tiles inside tiles. */
    val inner = 12.dp
    /** Small marks: swatches, bars. */
    val small = 6.dp
}

val LocalPalette = staticCompositionLocalOf { LightPalette }
/** The chosen theme before any page tinted it, for tiles drawn in another page's colours. */
val LocalTheme = staticCompositionLocalOf { LightPalette }
val LocalType = staticCompositionLocalOf { Type }

object HL {
    val colors: Palette @Composable get() = LocalPalette.current
    val type: HeartlineType @Composable get() = LocalType.current
}

/** [DARK] is the theme called Picture. */
enum class ThemeMode { SYSTEM, LIGHT, DARK, BLACK }

@Composable
fun HeartlineTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val p = paletteFor(mode, isSystemInDarkTheme())
    CompositionLocalProvider(LocalTheme provides p) { PaletteTheme(p, content) }
}

private val Type = HeartlineType()
private val CardShapes = Shapes(
    extraSmall = RoundedCornerShape(14.dp), small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp))

/**
 * [content] in palette [p]: the whole app, or one page in its picture's colours. Everything it provides is kept while [p]
 * is the same: these values are read everywhere, and handing out new copies of them builds the whole page again.
 */
@Composable
fun PaletteTheme(p: Palette, content: @Composable () -> Unit) {
    // Material components (dialogs, text fields, switches) pick up the same tokens.
    val scheme = remember(p) { if (p.isDark) {
        darkColorScheme(
            primary = p.pulse, onPrimary = p.paper, secondary = p.ink, background = p.paper, onBackground = p.ink,
            surface = p.surface, onSurface = p.ink, surfaceVariant = p.wash, onSurfaceVariant = p.inkSoft,
            outline = p.line, error = p.pulse, surfaceContainer = p.surface, surfaceContainerHigh = p.surface,
        )
    } else {
        lightColorScheme(
            primary = p.ink, onPrimary = p.paper, secondary = p.pulse, background = p.paper, onBackground = p.ink,
            surface = p.surface, onSurface = p.ink, surfaceVariant = p.wash, onSurfaceVariant = p.inkSoft,
            outline = p.line, error = p.pulse,
        )
    } }
    CompositionLocalProvider(LocalPalette provides p, LocalType provides Type) {
        MaterialTheme(colorScheme = scheme, shapes = CardShapes, content = content)
    }
}
