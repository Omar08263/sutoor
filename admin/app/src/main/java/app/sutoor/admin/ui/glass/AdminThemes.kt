package app.sutoor.admin.ui.glass

import androidx.compose.ui.graphics.Color

/**
 * Sutoor Panel v4.0 — 10 radical full-app cohesive themes, headlined by the Safqa Royal Luxury
 * design language (safqaeg.pages.dev: Obsidian Gold #0A0907/#E6BA56 & Royal Sand #F3EEE4/#D96B27).
 */
data class AdminThemeSpec(
    val id: String,
    val nameAr: String,
    val nameEn: String,
    val swatchBg: Color,
    val swatchAccent: Color,
    val colors: GlassColors,
)

object AdminThemes {
    /** Safqa Luxury Dark — directly matching safqaeg.pages.dev obsidian gold & warm bronze */
    val SafqaObsidian = DarkGlass.copy(
        accent = Color(0xFFE6BA56), accent2 = Color(0xFFD96B27), onAccent = Color(0xFF1A1204),
        text = Color(0xFFF6EFE1), textSecondary = Color(0xFFB8AB93), textTertiary = Color(0xFF8F8473),
        tint = Color(0xFF16120B).copy(alpha = 0.88f), tintStrong = Color(0xFF16120B).copy(alpha = 0.98f),
        tintThin = Color(0xFFE6BA56).copy(alpha = 0.09f),
        rimLight = Color(0xFFE6BA56).copy(alpha = 0.34f), rimDark = Color(0xFFE6BA56).copy(alpha = 0.08f),
        separator = Color(0xFFE6BA56).copy(alpha = 0.14f),
        meshBase = Color(0xFF0A0907), meshA = Color(0xFF2B200B), meshB = Color(0xFF1B1508), meshC = Color(0xFF23180A), meshD = Color(0xFF140F07),
        barTint = Color(0xFF120E08).copy(alpha = 0.94f),
    )

    /** Safqa Luxury Light — directly matching safqaeg.pages.dev warm sand ivory + saffron orange CTA */
    val SafqaSand = LightGlass.copy(
        accent = Color(0xFFC9840A), accent2 = Color(0xFFD96B27), onAccent = Color.White,
        text = Color(0xFF1A140B), textSecondary = Color(0xFF5C503D), textTertiary = Color(0xFF8C7D66),
        tint = Color(0xFFFFFFFF).copy(alpha = 0.92f), tintStrong = Color(0xFFFFFFFF).copy(alpha = 0.99f),
        tintThin = Color(0xFFE9DEC9).copy(alpha = 0.72f),
        rimLight = Color(0xFFFFFFFF), rimDark = Color(0xFFC9840A).copy(alpha = 0.18f),
        separator = Color(0xFFC9840A).copy(alpha = 0.16f),
        meshBase = Color(0xFFF3EEE4), meshA = Color(0xFFF0DFBE), meshB = Color(0xFFF7E9CF), meshC = Color(0xFFEAD7B5), meshD = Color(0xFFF3E2C6),
        barTint = Color(0xFFFAF6EE).copy(alpha = 0.96f),
    )

    val ObsidianGold = DarkGlass.copy(
        accent = Color(0xFFF5C542), accent2 = Color(0xFF60A5FA), onAccent = Color(0xFF1C1400),
        tint = Color(0xFF131720).copy(alpha = 0.78f), tintStrong = Color(0xFF131720).copy(alpha = 0.96f),
        meshBase = Color(0xFF080A0E), meshA = Color(0xFF241D0B), meshB = Color(0xFF111827), meshC = Color(0xFF1F1707), meshD = Color(0xFF0F172A),
        barTint = Color(0xFF0E121B).copy(alpha = 0.88f),
    )

    val DaylightPaper = LightGlass.copy(
        accent = Color(0xFF0F4C5C), accent2 = Color(0xFFB45309), onAccent = Color.White,
        tint = Color(0xFFFFFFFF).copy(alpha = 0.84f), tintStrong = Color(0xFFFFFFFF).copy(alpha = 0.97f),
        meshBase = Color(0xFFF5F1E8), meshA = Color(0xFFD6E6EA), meshB = Color(0xFFF2DFC1), meshC = Color(0xFFE5EFEA), meshD = Color(0xFFEDE0CE),
        barTint = Color(0xFFFAF7F0).copy(alpha = 0.92f),
    )

    val EmeraldOps = DarkGlass.copy(
        accent = Color(0xFF34D399), accent2 = Color(0xFFE6BA56), onAccent = Color(0xFF022C22),
        tint = Color(0xFF0E2A28).copy(alpha = 0.80f), tintStrong = Color(0xFF0E2A28).copy(alpha = 0.96f),
        meshBase = Color(0xFF051C16), meshA = Color(0xFF0F4A38), meshB = Color(0xFF0A3327), meshC = Color(0xFF14532D), meshD = Color(0xFF1E3A2F),
        barTint = Color(0xFF082820).copy(alpha = 0.88f),
    )

    val IndigoCommand = DarkGlass.copy(
        accent = Color(0xFFE6BA56), accent2 = Color(0xFF60A5FA), onAccent = Color(0xFF0B1C3A),
        tint = Color(0xFF132B54).copy(alpha = 0.80f), tintStrong = Color(0xFF132B54).copy(alpha = 0.96f),
        meshBase = Color(0xFF0B1C3A), meshA = Color(0xFF1E3A70), meshB = Color(0xFF2B2848), meshC = Color(0xFF122B5C), meshD = Color(0xFF162447),
        barTint = Color(0xFF0F244A).copy(alpha = 0.90f),
    )

    val CrimsonGuard = DarkGlass.copy(
        accent = Color(0xFFFB7185), accent2 = Color(0xFFFBBF24), onAccent = Color(0xFF2B0610),
        tint = Color(0xFF30101B).copy(alpha = 0.78f), tintStrong = Color(0xFF30101B).copy(alpha = 0.96f),
        meshBase = Color(0xFF1E0910), meshA = Color(0xFF4D1528), meshB = Color(0xFF3D171F), meshC = Color(0xFF52182B), meshD = Color(0xFF2E0D17),
        barTint = Color(0xFF280D16).copy(alpha = 0.88f),
    )

    val PureAmoled = DarkGlass.copy(
        accent = Color(0xFFFFC107), accent2 = Color(0xFF38BDF8), onAccent = Color(0xFF1C1400),
        tint = Color(0xFF111111), tintStrong = Color(0xFF111111), tintThin = Color.White.copy(alpha = 0.08f),
        meshBase = Color(0xFF000000), meshA = Color(0xFF000000), meshB = Color(0xFF000000), meshC = Color(0xFF000000), meshD = Color(0xFF000000),
        barTint = Color(0xFF0A0A0A), flat = true, noiseAlpha = 0f,
    )

    val WarmSand = LightGlass.copy(
        accent = Color(0xFF8C4A19), accent2 = Color(0xFF0F766E), onAccent = Color.White,
        tint = Color(0xFFFFFBF2).copy(alpha = 0.86f), tintStrong = Color(0xFFFFFBF2).copy(alpha = 0.97f),
        meshBase = Color(0xFFF2E7D3), meshA = Color(0xFFEBD2A9), meshB = Color(0xFFF5DFC0), meshC = Color(0xFFE3CAA1), meshD = Color(0xFFEDD6B4),
        barTint = Color(0xFFF7EEDF).copy(alpha = 0.92f),
    )

    val all: List<AdminThemeSpec> = listOf(
        AdminThemeSpec("safqa_obsidian", "صفقة الملكي (داكن)", "Safqa Royal Dark", Color(0xFF0A0907), Color(0xFFE6BA56), SafqaObsidian),
        AdminThemeSpec("safqa_sand", "صفقة الرملي (فاتح)", "Safqa Royal Sand", Color(0xFFF3EEE4), Color(0xFFD96B27), SafqaSand),
        AdminThemeSpec("control_teal", "غرفة التحكم", "Control Teal", ReadEra.PageBg, ReadEra.Amber, TealGlass),
        AdminThemeSpec("obsidian_gold", "سبج وذهب", "Obsidian Gold", Color(0xFF080A0E), Color(0xFFF5C542), ObsidianGold),
        AdminThemeSpec("daylight_paper", "ورق نهاري", "Daylight Paper", Color(0xFFF5F1E8), Color(0xFF0F4C5C), DaylightPaper),
        AdminThemeSpec("emerald_ops", "زمرد أندلسي", "Andalusian Emerald", Color(0xFF0E2A28), Color(0xFF34D399), EmeraldOps),
        AdminThemeSpec("indigo_command", "فرعوني ملكي", "Pharaonic Navy", Color(0xFF0B1C3A), Color(0xFFE6BA56), IndigoCommand),
        AdminThemeSpec("crimson_guard", "حراسة قرمزية", "Crimson Guard", Color(0xFF1E0910), Color(0xFFFB7185), CrimsonGuard),
        AdminThemeSpec("pure_amoled", "أسود تام", "Pure AMOLED", Color(0xFF000000), Color(0xFFFFC107), PureAmoled),
        AdminThemeSpec("warm_sand", "رمل دافئ", "Warm Sand", Color(0xFFF2E7D3), Color(0xFF8C4A19), WarmSand),
    )

    fun byId(id: String): AdminThemeSpec = all.firstOrNull { it.id == id } ?: all.first()
}
