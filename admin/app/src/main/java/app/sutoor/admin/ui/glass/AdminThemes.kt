package app.sutoor.admin.ui.glass

import androidx.compose.ui.graphics.Color

/**
 * Sutoor Panel v3.0 — 8 radical full-app cohesive themes matching Sutoor Reader's aesthetic system.
 * Each theme transforms backgrounds, mesh gradients, cards, top/tab bars, accents, rims, and system bars.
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
    val ObsidianGold = DarkGlass.copy(
        accent = Color(0xFFF5C542), accent2 = Color(0xFF60A5FA), onAccent = Color(0xFF1C1400),
        tint = Color(0xFF131720).copy(alpha = 0.72f), tintStrong = Color(0xFF131720).copy(alpha = 0.96f),
        meshBase = Color(0xFF080A0E), meshA = Color(0xFF241D0B), meshB = Color(0xFF111827), meshC = Color(0xFF1F1707), meshD = Color(0xFF0F172A),
        barTint = Color(0xFF0E121B).copy(alpha = 0.85f),
    )

    val DaylightPaper = LightGlass.copy(
        accent = Color(0xFF0F4C5C), accent2 = Color(0xFFB45309), onAccent = Color.White,
        tint = Color(0xFFFFFFFF).copy(alpha = 0.78f), tintStrong = Color(0xFFFFFFFF).copy(alpha = 0.96f),
        meshBase = Color(0xFFF5F1E8), meshA = Color(0xFFD6E6EA), meshB = Color(0xFFF2DFC1), meshC = Color(0xFFE5EFEA), meshD = Color(0xFFEDE0CE),
        barTint = Color(0xFFFAF7F0).copy(alpha = 0.90f),
    )

    val EmeraldOps = DarkGlass.copy(
        accent = Color(0xFF34D399), accent2 = Color(0xFFFBBF24), onAccent = Color(0xFF022C22),
        tint = Color(0xFF0B2E24).copy(alpha = 0.70f), tintStrong = Color(0xFF0B2E24).copy(alpha = 0.95f),
        meshBase = Color(0xFF051C16), meshA = Color(0xFF0F4A38), meshB = Color(0xFF0A3327), meshC = Color(0xFF14532D), meshD = Color(0xFF1E3A2F),
        barTint = Color(0xFF082820).copy(alpha = 0.84f),
    )

    val IndigoCommand = DarkGlass.copy(
        accent = Color(0xFF60A5FA), accent2 = Color(0xFFC084FC), onAccent = Color(0xFF0A1933),
        tint = Color(0xFF161E42).copy(alpha = 0.72f), tintStrong = Color(0xFF161E42).copy(alpha = 0.96f),
        meshBase = Color(0xFF0B1026), meshA = Color(0xFF1E2B6B), meshB = Color(0xFF2B1C54), meshC = Color(0xFF12234F), meshD = Color(0xFF1D244D),
        barTint = Color(0xFF111838).copy(alpha = 0.85f),
    )

    val CrimsonGuard = DarkGlass.copy(
        accent = Color(0xFFFB7185), accent2 = Color(0xFFFBBF24), onAccent = Color(0xFF2B0610),
        tint = Color(0xFF30101B).copy(alpha = 0.72f), tintStrong = Color(0xFF30101B).copy(alpha = 0.96f),
        meshBase = Color(0xFF1E0910), meshA = Color(0xFF4D1528), meshB = Color(0xFF3D171F), meshC = Color(0xFF52182B), meshD = Color(0xFF2E0D17),
        barTint = Color(0xFF280D16).copy(alpha = 0.85f),
    )

    val PureAmoled = DarkGlass.copy(
        accent = Color(0xFFFFC107), accent2 = Color(0xFF38BDF8), onAccent = Color(0xFF1C1400),
        tint = Color(0xFF111111), tintStrong = Color(0xFF111111), tintThin = Color.White.copy(alpha = 0.08f),
        meshBase = Color(0xFF000000), meshA = Color(0xFF000000), meshB = Color(0xFF000000), meshC = Color(0xFF000000), meshD = Color(0xFF000000),
        barTint = Color(0xFF0A0A0A), flat = true, noiseAlpha = 0f,
    )

    val WarmSand = LightGlass.copy(
        accent = Color(0xFF8C4A19), accent2 = Color(0xFF0F766E), onAccent = Color.White,
        tint = Color(0xFFFFFBF2).copy(alpha = 0.84f), tintStrong = Color(0xFFFFFBF2).copy(alpha = 0.97f),
        meshBase = Color(0xFFF2E7D3), meshA = Color(0xFFEBD2A9), meshB = Color(0xFFF5DFC0), meshC = Color(0xFFE3CAA1), meshD = Color(0xFFEDD6B4),
        barTint = Color(0xFFF7EEDF).copy(alpha = 0.92f),
    )

    val all: List<AdminThemeSpec> = listOf(
        AdminThemeSpec("control_teal", "غرفة التحكم", "Control Teal", ReadEra.PageBg, ReadEra.Amber, TealGlass),
        AdminThemeSpec("obsidian_gold", "سبج وذهب", "Obsidian Gold", Color(0xFF080A0E), Color(0xFFF5C542), ObsidianGold),
        AdminThemeSpec("daylight_paper", "ورق نهاري", "Daylight Paper", Color(0xFFF5F1E8), Color(0xFF0F4C5C), DaylightPaper),
        AdminThemeSpec("emerald_ops", "زمرد العمليات", "Emerald Ops", Color(0xFF051C16), Color(0xFF34D399), EmeraldOps),
        AdminThemeSpec("indigo_command", "قيادة نيلية", "Indigo Command", Color(0xFF0B1026), Color(0xFF60A5FA), IndigoCommand),
        AdminThemeSpec("crimson_guard", "حراسة قرمزية", "Crimson Guard", Color(0xFF1E0910), Color(0xFFFB7185), CrimsonGuard),
        AdminThemeSpec("pure_amoled", "أسود تام", "Pure AMOLED", Color(0xFF000000), Color(0xFFFFC107), PureAmoled),
        AdminThemeSpec("warm_sand", "رمل دافئ", "Warm Sand", Color(0xFFF2E7D3), Color(0xFF8C4A19), WarmSand),
    )

    fun byId(id: String): AdminThemeSpec = all.firstOrNull { it.id == id } ?: all.first()
}
