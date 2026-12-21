package app.sutoor.admin.ui.glass

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState

/** Brand constants: deep ink teal + warm amber ("ink on paper"). */
/** ReadEra palette (docs/READERA_TEARDOWN.md §1, sampled). */
object ReadEra {
    val Bar = Color(0xFF005C75)
    val StatusBar = Color(0xFF17323F)
    val PageBg = Color(0xFF051E25)
    val ListBg = Color(0xFF022B31)
    val Card = Color(0xFF002E36)
    val Amber = Color(0xFFFFC107)
    val Link = Color(0xFF1A95D3)
}

object Brand {
    val Ink = Color(0xFF0F4C5C)
    val InkLight = Color(0xFF8ED0DE)
    val Amber = Color(0xFFE09F3E)
    val AmberLight = Color(0xFFFFC27A)
}

/**
 * Glass material tokens. Values were tuned to read like iOS 26 "Liquid Glass": a bright specular rim on the
 * light-facing edge, a faint darker rim opposite, a milky tint that is stronger in light mode, a 1–4% grain,
 * and a soft wide drop shadow.
 */
@Immutable
data class GlassColors(
    val dark: Boolean,
    val accent: Color,            // primary interactive tint (ink-teal / light teal)
    val accent2: Color,           // amber
    val onAccent: Color,
    val text: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val tint: Color,              // fill laid over the blurred backdrop
    val tintStrong: Color,        // fill when there is no live blur (API < 31 or over a View such as the reader)
    val tintThin: Color,          // controls inside a glass surface (nested glass)
    val rimLight: Color,          // specular edge, light-facing (top-start)
    val rimDark: Color,           // shadowed edge (bottom-end)
    val innerGlow: Color,         // inner top highlight
    val innerShade: Color,        // inner bottom shade
    val shadow: Color,
    val separator: Color,
    val noiseAlpha: Float,
    // ambient mesh
    val meshBase: Color,
    val meshA: Color, val meshB: Color, val meshC: Color, val meshD: Color,
    /** Fill for bars (top bar, tab bar, reader chrome); Unspecified = [tint]. */
    val barTint: Color = Color.Unspecified,
    /** Flat mode ("ReadEra classic"): solid fills, no blur/refraction/rim/grain/gradients. */
    val flat: Boolean = false,
) {
    val bar: Color get() = if (barTint.isSpecified) barTint else tint
}

val LightGlass = GlassColors(
    dark = false, accent = Brand.Ink, accent2 = Brand.Amber, onAccent = Color.White,
    text = Color(0xFF14181B), textSecondary = Color(0xFF14181B).copy(alpha = 0.62f), textTertiary = Color(0xFF14181B).copy(alpha = 0.38f),
    tint = Color.White.copy(alpha = 0.42f), tintStrong = Color(0xFFF8F6F2).copy(alpha = 0.90f), tintThin = Color.White.copy(alpha = 0.55f),
    rimLight = Color.White.copy(alpha = 0.95f), rimDark = Color.White.copy(alpha = 0.18f),
    innerGlow = Color.White.copy(alpha = 0.55f), innerShade = Color(0xFF0F4C5C).copy(alpha = 0.06f),
    shadow = Color(0xFF0B2A33).copy(alpha = 0.22f), separator = Color(0xFF14181B).copy(alpha = 0.08f), noiseAlpha = 0.035f,
    meshBase = Color(0xFFF3EFE8),
    meshA = Color(0xFF7FC4D2), meshB = Color(0xFFF2C27E), meshC = Color(0xFFB9D8C9), meshD = Color(0xFFF0B9A6),
)

val DarkGlass = GlassColors(
    dark = true, accent = Brand.InkLight, accent2 = Brand.AmberLight, onAccent = Color(0xFF00363F),
    text = Color(0xFFF2F4F5), textSecondary = Color(0xFFF2F4F5).copy(alpha = 0.64f), textTertiary = Color(0xFFF2F4F5).copy(alpha = 0.36f),
    tint = Color(0xFF1A2124).copy(alpha = 0.46f), tintStrong = Color(0xFF1A2023).copy(alpha = 0.92f), tintThin = Color.White.copy(alpha = 0.10f),
    rimLight = Color.White.copy(alpha = 0.42f), rimDark = Color.White.copy(alpha = 0.06f),
    innerGlow = Color.White.copy(alpha = 0.12f), innerShade = Color.Black.copy(alpha = 0.22f),
    shadow = Color.Black.copy(alpha = 0.55f), separator = Color.White.copy(alpha = 0.08f), noiseAlpha = 0.045f,
    meshBase = Color(0xFF0B1114),
    meshA = Color(0xFF0F4C5C), meshB = Color(0xFF6B4510), meshC = Color(0xFF1E3A46), meshD = Color(0xFF3B2A3F),
)

/** Default: ReadEra dark petrol-teal under real glass, amber #FFC107 accent. */
val TealGlass = DarkGlass.copy(
    accent = ReadEra.Amber, accent2 = ReadEra.Link, onAccent = Color(0xFF231A00),
    tint = ReadEra.Card.copy(alpha = 0.58f), tintStrong = ReadEra.Card.copy(alpha = 0.95f), tintThin = Color.White.copy(alpha = 0.09f),
    rimLight = Color.White.copy(alpha = 0.34f), rimDark = Color.White.copy(alpha = 0.05f),
    innerGlow = Color.White.copy(alpha = 0.10f), innerShade = Color.Black.copy(alpha = 0.25f),
    meshBase = ReadEra.PageBg, meshA = ReadEra.Bar, meshB = ReadEra.ListBg, meshC = Color(0xFF00475A), meshD = Color(0xFF4A3B08),
    barTint = ReadEra.Bar.copy(alpha = 0.66f),
)

/** "ReadEra classic": the same palette, flat (no glass effects). */
val ClassicFlat = TealGlass.copy(
    tint = ReadEra.Card, tintStrong = ReadEra.Card, tintThin = Color.White.copy(alpha = 0.08f),
    meshBase = ReadEra.ListBg, barTint = ReadEra.Bar, flat = true, noiseAlpha = 0f,
)

/** Alternative accent: Sutoor brand amber. */
fun GlassColors.withBrandAccent() = copy(accent = Brand.Amber, onAccent = Color(0xFF2B1A00))

/** SF-Pro-like type ramp (tight tracking on large sizes, generous line height for Arabic). Family = Cairo (OFL). */
@Immutable
data class GlassType(
    val largeTitle: TextStyle, val title1: TextStyle, val title2: TextStyle, val title3: TextStyle,
    val headline: TextStyle, val body: TextStyle, val callout: TextStyle, val subhead: TextStyle,
    val footnote: TextStyle, val caption: TextStyle, val tab: TextStyle,
)

fun glassType(family: FontFamily) = GlassType(
    largeTitle = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 42.sp, letterSpacing = (-0.012).em),
    title1 = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 36.sp, letterSpacing = (-0.01).em),
    title2 = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 30.sp, letterSpacing = (-0.008).em),
    title3 = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 27.sp),
    headline = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
    body = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 25.sp),
    callout = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 23.sp),
    subhead = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp),
    footnote = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 19.sp),
    caption = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp),
    tab = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 10.5.sp, lineHeight = 14.sp),
)

/** Shape + motion tokens. */
object GlassTokens {
    val radiusS: Dp = 14.dp
    val radiusM: Dp = 22.dp
    val radiusL: Dp = 30.dp
    val barHeight: Dp = 56.dp
    val tabBarHeight: Dp = 64.dp
    val rimWidth: Dp = 1.dp
    val blurChrome: Dp = 28.dp     // top bar, tab bar, FAB
    val blurCard: Dp = 22.dp
    /** True when Haze can render a real backdrop blur smoothly (Android 13+ avoids API 31/32 RenderEffect scroll stutter). */
    val liveBlur: Boolean get() = Build.VERSION.SDK_INT >= 33
    /** True when the Liquid-Glass refraction shader (RuntimeShader, Android 13+) is available. */
    val liquid: Boolean get() = Build.VERSION.SDK_INT >= 33
    fun <T> springy() = spring<T>(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)
    fun <T> settle() = spring<T>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
}

val LocalGlassColors = staticCompositionLocalOf { LightGlass }
val LocalGlassType = staticCompositionLocalOf { glassType(FontFamily.Default) }
/** Backdrop captured by [GlassBackdrop]/[glassSource]; null = no live blur available (e.g. over the reader's WebView). */
val LocalGlassHaze = compositionLocalOf<HazeState?> { null }

object Glass {
    val colors: GlassColors @Composable @ReadOnlyComposable get() = LocalGlassColors.current
    val type: GlassType @Composable @ReadOnlyComposable get() = LocalGlassType.current
}

@Composable
fun GlassTheme(dark: Boolean, family: FontFamily, colors: GlassColors = if (dark) DarkGlass else LightGlass, content: @Composable () -> Unit) {
    val type = androidx.compose.runtime.remember(family) { glassType(family) }
    CompositionLocalProvider(LocalGlassColors provides colors, LocalGlassType provides type, content = content)
}
