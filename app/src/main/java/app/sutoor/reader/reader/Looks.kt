package app.sutoor.reader.reader

/**
 * Colour modes. The first 7 are ReadEra's list in ReadEra's order (Day, Night, Night contrast, Sepia, Sepia contrast,
 * Twilight, Console — docs/READERA_TEARDOWN.md §1); the rest are Sutoor's own extra themes (all free).
 * bg/fg as ARGB.
 */
data class ReaderTheme(val id: String, val nameAr: String, val nameEn: String, val bg: Long, val fg: Long, val dark: Boolean, val readEra: Boolean = false, val premium: Boolean = false) {
    fun name(arabic: Boolean) = if (arabic) nameAr else nameEn
}

object ReaderThemes {
    val all = listOf(
        ReaderTheme("day", "نهار", "Day", 0xFFFFFFFF, 0xFF141414, false, readEra = true),
        ReaderTheme("night", "ليل", "Night", 0xFF000000, 0xFFB0B0B0, true, readEra = true),
        ReaderTheme("night_contrast", "ليل عالي التباين", "Night contrast", 0xFF000000, 0xFFFFFFFF, true, readEra = true),
        ReaderTheme("sepia", "سيبيا", "Sepia", 0xFFF7DFC6, 0xFF3B2F25, false, readEra = true),
        ReaderTheme("sepia_contrast", "سيبيا عالي التباين", "Sepia contrast", 0xFFF3DBC0, 0xFF1E140C, false, readEra = true),
        ReaderTheme("twilight", "الشفق", "Twilight", 0xFF2B3237, 0xFF9DA7AE, true, readEra = true),
        ReaderTheme("console", "الطرفية", "Console", 0xFF000000, 0xFF3CD070, true, readEra = true),
        // Sutoor extras
        ReaderTheme("paper", "ورق", "Paper", 0xFFFAF6EE, 0xFF2B2622, false),
        ReaderTheme("sand", "رمل", "Sand", 0xFFEFE3C8, 0xFF3E3423, false),
        ReaderTheme("mint", "نعناع", "Mint", 0xFFE6F2EA, 0xFF1F3A2B, false),
        ReaderTheme("rose", "ورد", "Rose", 0xFFF8E9EC, 0xFF4A2730, false),
        ReaderTheme("ocean", "محيط", "Ocean", 0xFFE3EEF6, 0xFF17324A, false),
        ReaderTheme("slate", "رمادي", "Slate", 0xFF263238, 0xFFCFD8DC, true),
        ReaderTheme("dim", "خافت", "Dim", 0xFF121212, 0xFFD7D7D7, true),
        ReaderTheme("amoled", "أسود تام", "AMOLED", 0xFF000000, 0xFFBDBDBD, true),
        ReaderTheme("safqa_gold", "صفقة ليلي ذهبي", "Safqa Obsidian Gold", 0xFF0A0907, 0xFFF5EFE3, true),
        ReaderTheme("safqa_sand", "صفقة رملي دافئ", "Safqa Royal Sand", 0xFFF3EEE4, 0xFF1A140B, false),
    )
    val readEra = all.filter { it.readEra }
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: all.first { it.id == "sepia" }

    /**
     * Upper-left corner / Day-Night button. Dark → back to the remembered light mode (or Day); light → the remembered
     * dark mode (or Night). Returns (new mode, new "previous" memory).
     */
    fun toggle(current: String, prev: String): Pair<String, String> {
        val cur = byId(current)
        val p = all.firstOrNull { it.id == prev }
        val target = if (cur.dark) (p?.takeIf { !it.dark }?.id ?: "day") else (p?.takeIf { it.dark }?.id ?: "night")
        return target to cur.id
    }
}

/** Bundled fonts (SIL OFL 1.1) — Arabic-first. family = CSS family name declared to Readium. */
data class ReaderFont(val id: String, val label: String, val family: String?, val files: List<Pair<String, Boolean>>)

object ReaderFonts {
    val all = listOf(
        ReaderFont("original", "الأصلي / Original", null, emptyList()),
        ReaderFont("naskh", "نسخ — Noto Naskh", "Noto Naskh Arabic", listOf("fonts/NotoNaskhArabic.ttf" to false)),
        ReaderFont("amiri", "أميري — Amiri", "Amiri", listOf("fonts/Amiri-Regular.ttf" to false, "fonts/Amiri-Bold.ttf" to true)),
        ReaderFont("scheherazade", "شهرزاد — Scheherazade", "Scheherazade New", listOf("fonts/ScheherazadeNew-Regular.ttf" to false)),
        ReaderFont("cairo", "القاهرة — Cairo", "Cairo", listOf("fonts/Cairo.ttf" to false)),
        ReaderFont("literata", "Literata", "Literata", listOf("fonts/Literata.ttf" to false)),
        // system fonts (ReadEra "System fonts")
        ReaderFont("serif", "Serif (system)", "serif", emptyList()),
        ReaderFont("sans", "Sans (system)", "sans-serif", emptyList()),
        ReaderFont("mono", "Monospace (system)", "monospace", emptyList()),
    )
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: all[1]
}

/** Quote colours: ReadEra's free five in ReadEra order (grey, red, amber, green, blue). Older Sutoor colours still render. */
object Highlights {
    val colors = listOf(0xFFB0BEC5.toInt(), 0xFFFF8A80.toInt(), 0xFFFFD54F.toInt(), 0xFFA5D6A7.toInt(), 0xFF81D4FA.toInt())
    val legacy = listOf(0xFFFFE066.toInt(), 0xFF8CE99A.toInt(), 0xFF74C0FC.toInt(), 0xFFFFA8A8.toInt())
    fun at(i: Int) = colors[i.coerceIn(0, colors.lastIndex)]
}
