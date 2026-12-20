@file:OptIn(dev.chrisbanes.haze.ExperimentalHazeApi::class)

package app.sutoor.reader.ui.glass

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlin.math.max

// ------------------------------------------------------------------------------------------------ grain

/** 128² film grain, generated once (no asset). Tiled over every glass surface at 3–5% so fills never look "flat CSS". */
object GlassNoise {
    val bitmap: ImageBitmap by lazy {
        val s = 128
        val r = java.util.Random(0x5A7L)
        val px = IntArray(s * s) {
            val v = 96 + r.nextInt(160)
            val a = 40 + r.nextInt(215)
            (a shl 24) or (v shl 16) or (v shl 8) or v
        }
        Bitmap.createBitmap(px, s, s, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    val brush: ShaderBrush by lazy { ShaderBrush(ImageShader(bitmap, TileMode.Repeated, TileMode.Repeated)) }
}

// ------------------------------------------------------------------------------------------------ backdrop

/**
 * Ambient mesh gradient that everything glass sits on. It is registered as the zIndex-0 Haze source, and provides
 * [LocalGlassHaze] so descendants can blur it (and anything marked with [glassSource]).
 */
@Composable
fun GlassBackdrop(
    modifier: Modifier = Modifier,
    state: HazeState = rememberHazeState(),
    animate: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val c = Glass.colors
    // Static by default; the 26 s drift only runs when the user forced effects on and the device is not low-tier.
    val phase = if (animate && GlassEffects.config.animatedMesh) {
        val t = rememberInfiniteTransition(label = "mesh")
        t.animateFloat(0f, 1f, infiniteRepeatable(tween(26_000, easing = LinearEasing), RepeatMode.Reverse), label = "phase").value
    } else 0.35f
    CompositionLocalProvider(LocalGlassHaze provides state, LocalContentColor provides c.text) {
        Box(modifier.fillMaxSize()) {
            // The mesh is a Haze source only when live blur can actually run; otherwise skip the extra layer.
            val src = if (GlassTokens.liveBlur) Modifier.hazeSource(state, zIndex = 0f) else Modifier
            Canvas(Modifier.fillMaxSize().then(src)) { drawMesh(c, phase) }
            content()
        }
    }
}

/** Mark scrolling content as a blur source for floating chrome (zIndex 1 = above the mesh). */
@Composable
fun Modifier.glassSource(zIndex: Float = 1f): Modifier {
    val s = LocalGlassHaze.current ?: return this
    if (!GlassTokens.liveBlur) return this // no blur consumer → don't record the content into a Haze layer
    return this.hazeSource(s, zIndex = zIndex)
}

fun DrawScope.drawMesh(c: GlassColors, phase: Float) {
    drawRect(c.meshBase)
    if (c.flat) return
    val w = size.width; val h = size.height; val r = max(w, h)
    val a = if (c.dark) 0.85f else 0.62f
    fun blob(color: Color, x: Float, y: Float, rad: Float, alpha: Float = a) =
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = alpha), color.copy(alpha = alpha * 0.35f), Color.Transparent), center = Offset(x, y), radius = rad), radius = rad, center = Offset(x, y))
    val p = phase
    blob(c.meshA, w * (0.10f + 0.10f * p), h * (0.06f + 0.05f * p), r * 0.62f)
    blob(c.meshB, w * (0.98f - 0.08f * p), h * (0.30f + 0.06f * p), r * 0.52f)
    blob(c.meshC, w * (0.18f + 0.06f * p), h * (0.78f - 0.05f * p), r * 0.58f)
    blob(c.meshD, w * (0.86f - 0.05f * p), h * (0.98f - 0.04f * p), r * 0.50f, a * 0.8f)
    // soft diagonal sheen, like light through a window
    drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = if (c.dark) 0.03f else 0.18f), Color.Transparent), start = Offset(0f, h * 0.15f), end = Offset(w, h * 0.55f)))
    if (GlassEffects.config.grain) drawRect(GlassNoise.brush, alpha = c.noiseAlpha * 0.8f)
}

// ------------------------------------------------------------------------------------------------ material

/** Springy press: scales down and bounces back (iOS-like). */
@Composable
fun Modifier.springPress(source: InteractionSource, pressedScale: Float = 0.95f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) pressedScale else 1f, GlassTokens.springy(), label = "press")
    return this.graphicsLayer { scaleX = s; scaleY = s }
}

/**
 * The glass material as a modifier:
 *  1. wide soft drop shadow (depth) · 2. real backdrop blur via Haze (Android 12+) or Liquid-Glass refraction
 *  (Android 13+, [liquid]) · 3. tint · 4. grain · 5. inner glow (top) + inner shade (bottom) · 6. specular hotspot
 *  · 7. gradient specular rim (bright light-facing edge → faint far edge).
 * Below Android 12 (or with no backdrop, e.g. over the reader's WebView) it degrades to a denser translucent tint
 * with the same grain/rim/shadow, so it still reads as glass.
 */
@Composable
fun Modifier.glass(
    shape: Shape = RoundedCornerShape(GlassTokens.radiusM),
    blur: Boolean = false,
    liquid: Boolean = false,
    tint: Color? = null,
    elevation: Dp = 0.dp,
    blurRadius: Dp = GlassTokens.blurCard,
    rim: Boolean = true,
    pressed: Boolean = false,
    interactionSource: InteractionSource? = null,
): Modifier {
    val c = Glass.colors
    if (c.flat) { // ReadEra classic: solid, flat
        var f = this
        if (elevation > 0.dp) f = f.shadow((elevation / 3).coerceAtMost(4.dp), shape, clip = false)
        val solid = (tint ?: c.tint).let { if (it.alpha < 0.5f) it else it.copy(alpha = 1f) }
        return f.clip(shape).drawWithContent {
            val o = shape.createOutline(size, layoutDirection, this)
            drawOutline(o, solid)
            if (pressed) drawOutline(o, Color.White.copy(alpha = 0.08f))
            drawContent()
        }
    }
    val haze = LocalGlassHaze.current
    val live = blur && haze != null && GlassTokens.liveBlur
    val fill = when {
        live && liquid && GlassTokens.liquid -> (tint ?: c.tint).let { it.copy(alpha = it.alpha * 0.55f) }
        live -> tint ?: c.tint
        blur -> tint?.let { it.copy(alpha = max(it.alpha, 0.82f)) } ?: c.tintStrong
        else -> tint ?: c.tint
    }
    var m = this
    if (elevation > 0.dp) m = m.shadow(elevation, shape, clip = false, ambientColor = c.shadow, spotColor = c.shadow)
    m = m.clip(shape)
    if (live) {
        m = if (liquid && GlassTokens.liquid && shape is RoundedCornerShape) {
            val style = remember(shape, c.dark) {
                GlassStyle.regular.then {
                    shape(shape)
                    lightPosition(Alignment.TopStart)
                    this.pressed { scale(0.97f); lightingIntensity(1.35f) }
                }
            }
            m.hazeGlass(HazeInput.Sources(haze!!), style = style, interactionSource = interactionSource)
        } else {
            val style = remember(blurRadius, c.meshBase) {
                HazeBlurStyle {
                    this.blurRadius(blurRadius)
                    noiseFactor(0.06f)
                    backgroundColor(c.meshBase)
                    colorEffects(emptyList())
                }
            }
            m.hazeBlur(HazeInput.Sources(haze!!), style = style)
        }
    }
    return m.drawWithContent {
        drawGlassFill(shape, fill, c, pressed)
        drawContent()
        if (rim) drawGlassRim(shape, c)
    }
}

fun DrawScope.drawGlassFill(shape: Shape, fill: Color, c: GlassColors, pressed: Boolean = false) {
    val o = shape.createOutline(size, layoutDirection, this)
    drawOutline(o, fill)
    if (c.noiseAlpha > 0f && GlassEffects.config.grain) drawOutline(o, GlassNoise.brush, alpha = c.noiseAlpha)
    // inner glow from the top, inner shade toward the bottom: the "thickness" of the glass
    drawOutline(o, Brush.verticalGradient(0f to c.innerGlow, 0.38f to Color.Transparent, 0.72f to Color.Transparent, 1f to c.innerShade))
    // specular hotspot near the light (top-start)
    val hx = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width * 0.82f else size.width * 0.18f
    drawOutline(o, Brush.radialGradient(listOf(Color.White.copy(alpha = if (c.dark) 0.07f else 0.22f), Color.Transparent), center = Offset(hx, 0f), radius = max(size.minDimension, 1f) * 1.1f))
    if (pressed) drawOutline(o, Color.White.copy(alpha = if (c.dark) 0.08f else 0.18f))
}

fun DrawScope.drawGlassRim(shape: Shape, c: GlassColors, width: Dp = GlassTokens.rimWidth) {
    if (c.flat) return
    val w = width.toPx()
    val o = shape.createOutline(size, layoutDirection, this)
    val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
    val tx = GlassLight.tilt * size.width * 0.35f // [track-e] rim light follows device tilt (§3.1), 0 when off
    val start = if (rtl) Offset(size.width + tx, 0f) else Offset(tx, 0f)
    val end = if (rtl) Offset(tx, size.height) else Offset(size.width + tx, size.height)
    drawOutline(o, Brush.linearGradient(0f to c.rimLight, 0.45f to c.rimDark, 0.8f to c.rimDark, 1f to c.rimLight.copy(alpha = c.rimLight.alpha * 0.45f), start = start, end = end), style = Stroke(w * 2f))
}

// ------------------------------------------------------------------------------------------------ surface

@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(GlassTokens.radiusM),
    blur: Boolean = false,
    liquid: Boolean = false,
    tint: Color? = null,
    elevation: Dp = 0.dp,
    contentColor: Color = Glass.colors.text,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.glass(shape = shape, blur = blur, liquid = liquid, tint = tint, elevation = elevation), contentAlignment = contentAlignment) {
        CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
    }
}
