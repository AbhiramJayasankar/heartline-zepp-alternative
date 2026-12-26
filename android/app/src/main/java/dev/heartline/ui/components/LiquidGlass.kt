package dev.heartline.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.Palette
import kotlin.math.ceil

/*
 * Liquid glass for what floats over the page (the tab bar, the pills of a running check or workout): the page behind it, blurred and bent at the rim as a thick lens would bend it.
 *
 * It costs scrolling nothing on the app's side. The page is drawn into a GraphicsLayer (a list of drawing commands, not
 * a bitmap), and the glass draws that same layer again through a blur and a shader, cut to its own few square
 * centimetres. When the page scrolls only the layer's contents move, so nothing here recomposes or is recorded again;
 * the GPU redraws the strip.
 */

/** The page's drawing, kept so glass floating over it can show it. */
@Stable
class GlassBackdrop internal constructor(internal val layer: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberGlassBackdrop(): GlassBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassBackdrop(layer) }
}

/** The page behind the glass, for whatever floats over it; null where nothing does. */
val LocalGlassBackdrop = compositionLocalOf<GlassBackdrop?> { null }

/** Marks what glass over it should show. The glass itself must be drawn outside this element, or it would show itself. */
fun Modifier.glassBackdrop(backdrop: GlassBackdrop): Modifier =
    if (!glassSupported) this
    else onGloballyPositioned { backdrop.origin = it.positionInRoot() }.drawWithContent {
        backdrop.layer.record { this@drawWithContent.drawContent() }
        drawLayer(backdrop.layer)
    }

/** Runtime shaders came with Android 13; Android 12 gets a plain translucent pill. */
@get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
private val glassSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/**
 * Fills this element with a pill of glass over [backdrop]. [lens] is a second, smaller pill of glass resting inside it
 * (the chosen tab); it is read while drawing, so moving it only redraws. [blur]: how soft the page behind gets.
 * Without a [backdrop] it is the plain pill.
 */
@Composable
fun Modifier.liquidGlass(backdrop: GlassBackdrop?, blur: Dp = 4.dp, lens: DrawScope.() -> Rect = { NoLens }): Modifier {
    val c = HL.colors
    if (backdrop == null || !glassSupported) return drawBehind { drawPlainPill(c, lens()) }
    val layer = rememberGraphicsLayer()
    val glass = remember { Glass() }
    var at by remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { at = it.positionInRoot() }.drawBehind {
        // Pictures of the app drawn in software have no shaders: they get the plain pill too.
        if (!drawContext.canvas.nativeCanvas.isHardwareAccelerated) { drawPlainPill(c, lens()); return@drawBehind }
        with(glass) { drawGlass(layer, backdrop, at, c, lens(), blur.toPx()) }
    }
}

/** Well outside any pill, where the shader and the plain pill draw nothing of it. */
private val NoLens = Rect(-9000f, -9000f, -8990f, -8990f)

private fun DrawScope.drawPlainPill(c: Palette, lens: Rect) {
    val r = CornerRadius(size.height / 2)
    drawRoundRect(c.surface.copy(alpha = 0.93f), cornerRadius = r)
    if (lens != NoLens) drawRoundRect(c.ink.copy(alpha = if (c.isDark) 0.11f else 0.07f), lens.topLeft, lens.size, CornerRadius(lens.height / 2))
    drawRoundRect(c.line.copy(alpha = 0.7f), cornerRadius = r, style = Stroke(0.75.dp.toPx()))
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class Glass {
    private val shader = RuntimeShader(GLASS)
    private data class Shape(val size: Size, val lens: Rect, val colours: Palette, val blur: Float, val density: Float)
    private var shape: Shape? = null

    fun DrawScope.drawGlass(layer: GraphicsLayer, backdrop: GlassBackdrop, at: Offset, c: Palette, lens: Rect, blur: Float) {
        // Some page beyond the pill's edge, so the blur has real pixels to take there.
        val margin = ceil(14.dp.toPx())
        val from = at - backdrop.origin
        layer.record(size = IntSize(ceil(size.width + 2 * margin).toInt(), ceil(size.height + 2 * margin).toInt())) {
            translate(margin - from.x, margin - from.y) { drawLayer(backdrop.layer) }
        }
        // The effect is made again only when the glass itself changes, not for every frame the page moves under it.
        val now = Shape(size, lens, c, blur, density)
        if (now != shape || layer.renderEffect == null) {
            shape = now
            shader.setFloatUniform("size", size.width, size.height)
            shader.setFloatUniform("margin", margin)
            shader.setFloatUniform("dp", 1.dp.toPx())
            shader.setFloatUniform("lens", lens.center.x - size.width / 2, lens.center.y - size.height / 2, lens.width / 2, lens.height / 2)
            shader.setFloatUniform("dark", if (c.isDark) 1f else 0f)
            shader.setColorUniform("tint", (if (c.isDark) lerp(c.surface, Color.White, 0.10f) else c.surface).toArgb())
            layer.renderEffect = RenderEffect.createChainEffect(
                RenderEffect.createRuntimeShaderEffect(shader, "page"),
                RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP),
            ).asComposeRenderEffect()
        }
        translate(-margin, -margin) { drawLayer(layer) }
    }
}

/**
 * The glass. Distances are in pixels from the pill's centre; `d` is the distance to its rim, negative inside.
 *
 * - The rim is a rounded bevel. Its slope grows towards the edge, so it bends the page inwards more and more. No colour
 *   fringe and no second outline: with both, the bar competed with the pictures.
 * - Legibility comes from tone, not from an opaque fill: on dark themes the page's highlights are held under about 40%
 *   brightness, and on light ones its shadows are lifted above about 70%, so the labels (in the theme's ink) keep
 *   4.5:1 or better over a black sea and a white sun alike, while the page's colours still come through.
 */
private const val GLASS = """
uniform shader page;
uniform float2 size;
uniform float margin;
uniform float dp;
uniform float4 lens;
uniform float dark;
layout(color) uniform half4 tint;

// A pill's signed distance (z) and outward normal (xy).
float3 pill(float2 p, float2 halfSize) {
    float2 q = float2(sign(p.x) * max(abs(p.x) - halfSize.x + halfSize.y, 0.0), p.y);
    float l = max(length(q), 0.001);
    return float3(q / l, l - halfSize.y);
}

// How far a bevel of this width bends: 0 inside it, 1 at the rim.
float bevel(float d, float width) {
    float t = clamp(1.0 + d / width, 0.0, 1.0);
    return 1.0 - sqrt(max(1.0 - t * t, 0.0));
}

// Light from the upper left catches the near rim, and passes through to the far one.
float glint(float2 n) {
    float s = dot(n, float2(-0.45, -0.89));
    return s > 0.0 ? 0.25 + 0.75 * s * s : 0.25 + 0.35 * s * s;
}

half luma(half3 c) { return dot(c, half3(0.2126, 0.7152, 0.0722)); }

half4 main(float2 xy) {
    float2 p = xy - margin - size * 0.5;
    float3 o = pill(p, size * 0.5);
    float cover = clamp(0.5 - o.z, 0.0, 1.0);
    if (cover <= 0.0) return half4(0.0);

    float2 lp = p - lens.xy;
    float3 i = pill(lp, lens.zw);
    float inLens = clamp(0.5 - i.z, 0.0, 1.0);

    float rim = bevel(o.z, 19.0 * dp);
    float lensRim = bevel(i.z, 12.0 * dp) * inLens;
    float2 bend = -o.xy * rim * 30.0 * dp - i.xy * lensRim * 8.0 * dp;
    half3 c = page.eval(xy + bend).rgb;
    c = mix(half3(luma(c)), c, 1.2);
    half l;
    half toned;
    if (dark > 0.5) {
        c = max(mix(c, tint.rgb, 0.34), 0.0);
        l = max(luma(c), 0.001);
        toned = 0.40 * (1.0 - exp(-l / 0.40));
        c *= toned / l;
    } else {
        c = mix(c, tint.rgb, 0.34);
        l = luma(c);
        toned = 1.0 - 0.30 * (1.0 - exp(-max(1.0 - l, 0.0) / 0.30));
        c += toned - l;
        c -= 0.06 * rim;
    }

    // The chosen tab's lens: clear glass, only a shade lighter (darker on light themes) than the bar.
    c = mix(c, half3(dark > 0.5 ? 1.0 : 0.08), inLens * (dark > 0.5 ? 0.11 : 0.075));

    // The highlight: one fine line on the rim.
    float line = smoothstep(-1.2 * dp, -0.4 * dp, o.z) * glint(o.xy);
    c += line * (dark > 0.5 ? 0.24 : 0.5);

    return half4(clamp(c, 0.0, 1.0) * cover, cover);
}
"""
