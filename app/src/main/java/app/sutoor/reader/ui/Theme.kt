package app.sutoor.reader.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import app.sutoor.reader.R

// Brand: deep ink teal + warm amber ("ink on paper")
private val Ink = Color(0xFF0F4C5C)
private val Amber = Color(0xFFE09F3E)

private val Light = lightColorScheme(
    primary = Ink, onPrimary = Color.White, primaryContainer = Color(0xFFCDE7EC), onPrimaryContainer = Color(0xFF032830),
    secondary = Amber, onSecondary = Color(0xFF2B1A00), secondaryContainer = Color(0xFFFFE2B8), onSecondaryContainer = Color(0xFF2B1A00),
    background = Color(0xFFFBF8F3), onBackground = Color(0xFF1D1B18), surface = Color(0xFFFBF8F3), onSurface = Color(0xFF1D1B18),
    surfaceVariant = Color(0xFFEDE6DB), onSurfaceVariant = Color(0xFF4E473D), surfaceContainer = Color(0xFFF3EEE6),
    surfaceContainerHigh = Color(0xFFEDE7DE), surfaceContainerLow = Color(0xFFF7F3EC),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF8ED0DE), onPrimary = Color(0xFF00363F), primaryContainer = Color(0xFF0F4C5C), onPrimaryContainer = Color(0xFFCDE7EC),
    secondary = Color(0xFFFFC27A), onSecondary = Color(0xFF462A00), secondaryContainer = Color(0xFF6B4510), onSecondaryContainer = Color(0xFFFFE2B8),
    background = Color(0xFF121416), onBackground = Color(0xFFE4E2DE), surface = Color(0xFF121416), onSurface = Color(0xFFE4E2DE),
    surfaceVariant = Color(0xFF2A2E31), onSurfaceVariant = Color(0xFFC0C4C7), surfaceContainer = Color(0xFF1B1E21),
    surfaceContainerHigh = Color(0xFF23272A), surfaceContainerLow = Color(0xFF17191C),
)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
val Cairo = FontFamily(
    Font(R.font.cairo, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.cairo, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.cairo, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.cairo, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

private fun typography(): Typography {
    val base = Typography()
    fun TextStyle.c() = copy(fontFamily = Cairo)
    return Typography(
        displayLarge = base.displayLarge.c(), displayMedium = base.displayMedium.c(), displaySmall = base.displaySmall.c(),
        headlineLarge = base.headlineLarge.c(), headlineMedium = base.headlineMedium.c(), headlineSmall = base.headlineSmall.c(),
        titleLarge = base.titleLarge.c(), titleMedium = base.titleMedium.c(), titleSmall = base.titleSmall.c(),
        bodyLarge = base.bodyLarge.c(), bodyMedium = base.bodyMedium.c(), bodySmall = base.bodySmall.c(),
        labelLarge = base.labelLarge.c(), labelMedium = base.labelMedium.c(), labelSmall = base.labelSmall.c(),
    )
}

private val Typo by lazy { typography() }

@Composable
fun SutoorTheme(appTheme: String = "paper", dynamic: Boolean = false, forceDark: Boolean? = null, accent: String = "amber", content: @Composable () -> Unit) {
    val teal = forceDark == null && (appTheme == "teal" || appTheme == "classic")
    val dark = forceDark ?: when (appTheme) { "teal", "classic", "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() } // "paper" & "system" follow the system
    val ctx = LocalContext.current
    val useDynamic = dynamic && !teal && Build.VERSION.SDK_INT >= 31
    val scheme = when {
        useDynamic -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    // Glass layer on top of M3. Default = ReadEra petrol-teal palette under glass; "classic" = same palette, flat.
    var glass = when {
        appTheme == "paper" -> app.sutoor.reader.ui.glass.paperInk(dark, app.sutoor.reader.ui.glass.GlassEffects.mode == app.sutoor.reader.ui.glass.GlassEffectsMode.ON) // v1.1 default
        teal && appTheme == "classic" -> app.sutoor.reader.ui.glass.ClassicFlat
        teal -> app.sutoor.reader.ui.glass.TealGlass
        dark -> app.sutoor.reader.ui.glass.DarkGlass
        else -> app.sutoor.reader.ui.glass.LightGlass
    }
    if (useDynamic) glass = glass.copy(accent = scheme.primary, onAccent = scheme.onPrimary)
    else if (teal && accent == "brand") glass = glass.copy(accent = app.sutoor.reader.ui.glass.Brand.Amber, onAccent = Color(0xFF2B1A00))
    // [track-e] Design 2.0: 24 themes / seasonal / kids / custom, accent and reduce transparency (ui/design/DesignTheme.kt)
    val design = app.sutoor.reader.ui.design.rememberDesignOverride(appTheme, forceDark)
    val built = design.built
    if (built != null) {
        SyncSystemBars(built.dark)
        MaterialTheme(colorScheme = built.scheme, typography = Typo) {
            app.sutoor.reader.ui.glass.GlassTheme(dark = built.dark, family = Cairo, colors = built.glass) { app.sutoor.reader.ui.design.DesignEffects(); content() }
        }
        return
    }
    SyncSystemBars(dark)
    glass = app.sutoor.reader.ui.design.applyDesign(glass, design) // [track-e]
    val r = app.sutoor.reader.ui.glass.ReadEra
    val glassScheme = if (teal) scheme.copy(
        primary = glass.accent, onPrimary = glass.onAccent, secondary = r.Link,
        background = glass.meshBase, surface = glass.meshBase, surfaceContainer = r.Card,
        surfaceContainerHigh = r.Card, surfaceContainerHighest = r.Card, surfaceContainerLow = r.ListBg,
        primaryContainer = r.Bar, onPrimaryContainer = Color.White,
    ) else scheme.copy(background = glass.meshBase, surface = glass.meshBase)
    MaterialTheme(colorScheme = glassScheme, typography = Typo) {
        app.sutoor.reader.ui.glass.GlassTheme(dark = dark, family = Cairo, colors = glass) { app.sutoor.reader.ui.design.DesignEffects(); content() } // [track-e]
    }
}

/** v2.0: Keeps Android status & navigation bars dark/transparent on dark themes (fixes white bottom bar on Android 12). */
@Composable
private fun SyncSystemBars(dark: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        @Suppress("DEPRECATION")
        runCatching {
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
}
