package app.sutoor.reader.ui.design

/**
 * FINAL_PLAN §5.1 — the 24 app themes (12 classic + 12 extra, all free; Tier is a catalogue grouping only), the 3 automatic seasonal themes (outside the count),
 * the one-day celebration themes (§7 #17) and §5.3's 8 accents. Pure data (ARGB ints) so it is unit-tested on the JVM;
 * [ThemeFactory] turns a spec into Glass + Material colours.
 *
 * Legacy ids from v0.3 stay valid and map onto the plan's numbering: teal = #1, classic = #2, light = #3, dark = #4,
 * system = #5 — so nobody's saved preference changes look after updating.
 */
enum class Tier { FREE, PLUS }

enum class ThemeKind { NORMAL, FLAT, DYNAMIC, SEASONAL, CELEBRATION, CUSTOM, KIDS }

data class AppThemeSpec(
    val id: String,
    val number: Int,              // §5.1 row number; 0 for seasonal/celebration/custom
    val nameAr: String,
    val nameEn: String,
    val bg: Int,
    val card: Int,
    val bar: Int,
    val accent: Int,
    val tier: Tier = Tier.FREE,
    val kind: ThemeKind = ThemeKind.NORMAL,
    /** 3 extra mesh colours; derived from bar/accent when null. */
    val mesh: List<Int>? = null,
) {
    val dark: Boolean get() = ColorMath.isDark(bg)
    val isPlus: Boolean get() = tier == Tier.PLUS
    fun name(ar: Boolean) = if (ar) nameAr else nameEn
}

private fun c(hex: Long) = hex.toInt()

object AppThemes {
    val all: List<AppThemeSpec> = listOf(
        AppThemeSpec("teal", 1, "بترولي", "Petrol Teal", c(0xFF051E25), c(0xFF002E36), c(0xFF005C75), c(0xFFFFC107)),
        AppThemeSpec("classic", 2, "الكلاسيكي المسطّح", "Classic flat", c(0xFF022B31), c(0xFF002E36), c(0xFF005C75), c(0xFFFFC107), kind = ThemeKind.FLAT),
        AppThemeSpec("light", 3, "حبر سطور الفاتح", "Sutoor Ink Light", c(0xFFF6F3EC), c(0xFFFFFFFF), c(0xFF0F4C5C), c(0xFFE09F3E)),
        AppThemeSpec("dark", 4, "حبر سطور الداكن", "Sutoor Ink Dark", c(0xFF0B1416), c(0xFF14232A), c(0xFF0F4C5C), c(0xFFE09F3E)),
        AppThemeSpec("system", 5, "النظام (Material You)", "System (Material You)", c(0xFFF6F3EC), c(0xFFFFFFFF), c(0xFF0F4C5C), c(0xFFE09F3E), kind = ThemeKind.DYNAMIC),
        AppThemeSpec("amoled", 6, "أسود تام", "Pure Black (AMOLED)", c(0xFF000000), c(0xFF0A0A0A), c(0xFF0A0A0A), c(0xFFFFC107), mesh = listOf(c(0xFF101010), c(0xFF1A1405), c(0xFF0A0A0A))),
        AppThemeSpec("paper", 7, "ورق", "Paper", c(0xFFFAF6EE), c(0xFFFFFFFF), c(0xFFEDE4D3), c(0xFF8C5A2B)),
        AppThemeSpec("desert", 8, "رمل الصحراء", "Desert Sand", c(0xFFEFE3C8), c(0xFFF7EEDB), c(0xFFE2D2AE), c(0xFFB5651D)),
        AppThemeSpec("nile", 9, "أزرق النيل", "Nile Blue", c(0xFF0A1F33), c(0xFF12304D), c(0xFF0E2A44), c(0xFF4FC3F7)),
        AppThemeSpec("olive", 10, "بستان الزيتون", "Olive Grove", c(0xFF1E2416), c(0xFF2A3220), c(0xFF232A1A), c(0xFFA3B86C)),
        AppThemeSpec("rose", 11, "وردي هادئ", "Quiet Rose", c(0xFFFBEFF1), c(0xFFFFFFFF), c(0xFFF3DCE1), c(0xFFC2185B)),
        AppThemeSpec("lilac", 12, "ليلكي", "Lilac", c(0xFFF3F0FA), c(0xFFFFFFFF), c(0xFFE4DDF5), c(0xFF6A4FB6)),
        AppThemeSpec("andalus", 13, "زمرد أندلسي", "Andalusian Emerald", c(0xFF062A22), c(0xFF0B3B30), c(0xFF08332A), c(0xFFD4AF37), Tier.PLUS),
        AppThemeSpec("lapis", 14, "لازورد", "Lapis", c(0xFF0B1B3F), c(0xFF142A5C), c(0xFF10234D), c(0xFFF2C14E), Tier.PLUS),
        AppThemeSpec("sinai", 15, "فيروز سيناء", "Sinai Turquoise", c(0xFFE8F6F5), c(0xFFFFFFFF), c(0xFFCFEDEA), c(0xFF00897B), Tier.PLUS),
        AppThemeSpec("luxor", 16, "غروب الأقصر", "Luxor Sunset", c(0xFF2A1410), c(0xFF3B1D16), c(0xFF331912), c(0xFFFF8A50), Tier.PLUS),
        AppThemeSpec("amber_library", 17, "مكتبة الكهرمان", "Amber Library", c(0xFF1C140A), c(0xFF2A1E10), c(0xFF23190D), c(0xFFFFB300), Tier.PLUS),
        AppThemeSpec("velvet", 18, "مخمل عنابي", "Burgundy Velvet", c(0xFF2A0E14), c(0xFF3D1520), c(0xFF33111A), c(0xFFE8A0B0), Tier.PLUS),
        AppThemeSpec("milk_tea", 19, "شاي بالحليب", "Milk Tea", c(0xFFF1E6D8), c(0xFFFBF4EA), c(0xFFE6D6C2), c(0xFF8D6E63), Tier.PLUS),
        AppThemeSpec("mint", 20, "حديقة النعناع", "Mint Garden", c(0xFFE6F2EA), c(0xFFFFFFFF), c(0xFFD2E8DA), c(0xFF2E7D5B), Tier.PLUS),
        AppThemeSpec("graphite", 21, "جرافيت", "Graphite", c(0xFF1A1C1E), c(0xFF26292C), c(0xFF202326), c(0xFF9AA5B1), Tier.PLUS),
        AppThemeSpec("polar", 22, "قطبي", "Polar", c(0xFFEEF3F8), c(0xFFFFFFFF), c(0xFFDCE6F1), c(0xFF2F6FED), Tier.PLUS),
        AppThemeSpec("dawn", 23, "سماء الفجر", "Dawn Sky", c(0xFF1B1F3B), c(0xFF2A2F55), c(0xFF222748), c(0xFFFFB4A2), Tier.PLUS),
        AppThemeSpec("pottery", 24, "فخار", "Pottery", c(0xFFF4E4D8), c(0xFFFFF6EE), c(0xFFEBD3C2), c(0xFFC0582F), Tier.PLUS),
    )

    /** §5.1 seasonal themes — free, automatic, can be turned off (see [SeasonalCalendar]). */
    val seasonal: List<AppThemeSpec> = listOf(
        AppThemeSpec("season_ramadan", 0, "رمضان", "Ramadan", c(0xFF0E1A2B), c(0xFF1A2A40), c(0xFF14233A), c(0xFFE8C26A), kind = ThemeKind.SEASONAL,
            mesh = listOf(c(0xFF1F3A5F), c(0xFF5A4520), c(0xFF0F2438))),
        AppThemeSpec("season_eid", 0, "العيد", "Eid", c(0xFFFFF8EC), c(0xFFFFFFFF), c(0xFFF3E7CF), c(0xFF2E9E6B), kind = ThemeKind.SEASONAL,
            mesh = listOf(c(0xFFBFE6D0), c(0xFFF6D58E), c(0xFFF2C4B0))),
        AppThemeSpec("season_winter", 0, "الشتاء", "Winter", c(0xFFEAF1F6), c(0xFFFFFFFF), c(0xFFD9E5EE), c(0xFF5B8DB8), kind = ThemeKind.SEASONAL,
            mesh = listOf(c(0xFFBCD3E6), c(0xFFDDE8F2), c(0xFFC9D6E8))),
        // §7 #14 — the last ten nights: a gentle shift of the Ramadan palette (deeper night, warmer gold). No pressure, no numbers.
        AppThemeSpec("season_lastten", 0, "العشر الأواخر", "The Last Ten Nights", c(0xFF0A1322), c(0xFF152238), c(0xFF101C30), c(0xFFF0CF7E), kind = ThemeKind.SEASONAL,
            mesh = listOf(c(0xFF2A2350), c(0xFF6A5222), c(0xFF0D1E33))),
    )

    /** §7 #17 — one-day themes. */
    val celebration: List<AppThemeSpec> = listOf(
        AppThemeSpec("day_book", 0, "يوم الكتاب العالمي", "World Book Day", c(0xFFF7F1E6), c(0xFFFFFFFF), c(0xFFEADFCB), c(0xFF9C4A1A), kind = ThemeKind.CELEBRATION,
            mesh = listOf(c(0xFFF0C987), c(0xFFC9DCC4), c(0xFFE8B8A0))),
        AppThemeSpec("day_arabic", 0, "اليوم العالمي للغة العربية", "Arabic Language Day", c(0xFF0B2B26), c(0xFF123A33), c(0xFF0E332D), c(0xFFE5C07B), kind = ThemeKind.CELEBRATION,
            mesh = listOf(c(0xFF1E5A4E), c(0xFF5E4A1E), c(0xFF0F3A40))),
    )

    /** Track A #130 / §4 kids mode — a friendly, bright, high-contrast theme outside the 24 (free, only while kids mode is on). */
    val kids: AppThemeSpec = AppThemeSpec("kids", 0, "ثيم الأطفال", "Kids", c(0xFFFFF7E0), c(0xFFFFFFFF), c(0xFFFFE08A), c(0xFF1E6FD9), kind = ThemeKind.KIDS,
        mesh = listOf(c(0xFFFFC9A8), c(0xFFB8E6C9), c(0xFFB9D8FF)))

    /** Sutoor v2.0 Ultra — 12 brand-new luxury WCAG-AA themes (outside the original 24 so legacy invariants stay intact). */
    val luxuryV2: List<AppThemeSpec> = listOf(
        AppThemeSpec("obsidian_gold", 25, "سبج وذهب", "Obsidian Gold", c(0xFF090B0E), c(0xFF13171E), c(0xFF0F131A), c(0xFFF5C542), Tier.PLUS,
            mesh = listOf(c(0xFF1F1A0D), c(0xFF33280B), c(0xFF0D1117))),
        AppThemeSpec("cairo_night", 26, "ليالي القاهرة", "Cairo Night", c(0xFF0D1021), c(0xFF181D38), c(0xFF13172E), c(0xFFFFB84D), Tier.PLUS,
            mesh = listOf(c(0xFF232954), c(0xFF473318), c(0xFF101530))),
        AppThemeSpec("sakura_mist", 27, "ضباب الساكورا", "Sakura Mist", c(0xFFFDF2F5), c(0xFFFFFFFF), c(0xFFF6DCE4), c(0xFFAD1457), Tier.PLUS,
            mesh = listOf(c(0xFFF7CBD9), c(0xFFFBE4EC), c(0xFFEED3EC))),
        AppThemeSpec("cedar_forest", 28, "أرز لبنان", "Cedar Forest", c(0xFF091C16), c(0xFF102D24), c(0xFF0C251D), c(0xFF52D6A4), Tier.PLUS,
            mesh = listOf(c(0xFF144233), c(0xFF1A4F3E), c(0xFF0B241C))),
        AppThemeSpec("saffron_parchment", 29, "رق الزعفران", "Saffron Parchment", c(0xFFFBF4E2), c(0xFFFFFBF0), c(0xFFF0E2BE), c(0xFF9A4D00), Tier.PLUS,
            mesh = listOf(c(0xFFF3DDA8), c(0xFFF8E8C4), c(0xFFECD6A4))),
        AppThemeSpec("indigo_ink", 30, "حبر نيلي", "Indigo Ink", c(0xFF0E1129), c(0xFF1A1F44), c(0xFF141938), c(0xFF78A6FF), Tier.PLUS,
            mesh = listOf(c(0xFF252D63), c(0xFF1B335E), c(0xFF121633))),
        AppThemeSpec("nordic_frost", 31, "صقيع الشمال", "Nordic Frost", c(0xFFEDF4FA), c(0xFFFFFFFF), c(0xFFD8E7F5), c(0xFF1557B0), Tier.PLUS,
            mesh = listOf(c(0xFFC5DCF2), c(0xFFDCEBF8), c(0xFFCFE0F0))),
        AppThemeSpec("crimson_majlis", 32, "مجلس قرمزي", "Crimson Majlis", c(0xFF220A10), c(0xFF34111B), c(0xFF2B0D15), c(0xFFFF8FA3), Tier.PLUS,
            mesh = listOf(c(0xFF4D1827), c(0xFF5C212A), c(0xFF2E0E17))),
        AppThemeSpec("mocha_espresso", 33, "قهوة عربية", "Arabic Espresso", c(0xFF1A120E), c(0xFF291D16), c(0xFF221812), c(0xFFE8A85A), Tier.PLUS,
            mesh = listOf(c(0xFF3D2A1F), c(0xFF4D3422), c(0xFF241913))),
        AppThemeSpec("jade_imperial", 34, "يشم ملكي", "Imperial Jade", c(0xFFEAF6F1), c(0xFFFFFFFF), c(0xFFD1EAE0), c(0xFF00695C), Tier.PLUS,
            mesh = listOf(c(0xFFBFE3D5), c(0xFFD8EFE6), c(0xFFC4E5DC))),
        AppThemeSpec("cosmic_nebula", 35, "سديم كوني", "Cosmic Nebula", c(0xFF100A1F), c(0xFF1D1336), c(0xFF160E2B), c(0xFFC792EA), Tier.PLUS,
            mesh = listOf(c(0xFF2E1A57), c(0xFF432166), c(0xFF191030))),
        AppThemeSpec("eink_pure", 36, "حبر إلكتروني نقي", "Pure E-Ink", c(0xFFF7F7F5), c(0xFFFFFFFF), c(0xFFE8E8E4), c(0xFF1B1B1B), Tier.PLUS, kind = ThemeKind.FLAT),
    )

    /** Sutoor v3.0 — 8 radical full-app cohesive themes (WCAG-AA verified, outside legacy 24 + 12 invariants). */
    val signatureV3: List<AppThemeSpec> = listOf(
        AppThemeSpec("damascus_marble", 37, "رخام دمشقي", "Damascus Marble", c(0xFFF8F5F0), c(0xFFFFFFFF), c(0xFFEAE0D0), c(0xFF0F5C6E), Tier.FREE,
            mesh = listOf(c(0xFFE5D8C5), c(0xFFD0E4E8), c(0xFFF2E6D8))),
        AppThemeSpec("deep_atlantic", 38, "أطلنطي عميق", "Deep Atlantic", c(0xFF041320), c(0xFF0B2236), c(0xFF071B2C), c(0xFF38BDF8), Tier.FREE,
            mesh = listOf(c(0xFF0D3A5C), c(0xFF0A2E47), c(0xFF061B2E))),
        AppThemeSpec("golden_sahara", 39, "صحراء ذهبية", "Golden Sahara", c(0xFFF6EAD5), c(0xFFFFF9EE), c(0xFFE8D3B0), c(0xFF8F4A00), Tier.FREE,
            mesh = listOf(c(0xFFEED3A8), c(0xFFF5E2C0), c(0xFFE5C496))),
        AppThemeSpec("emerald_forest", 40, "زمرد غابي", "Emerald Forest", c(0xFF051B14), c(0xFF0B2D22), c(0xFF08241B), c(0xFF34D399), Tier.FREE,
            mesh = listOf(c(0xFF0F4A38), c(0xFF135C44), c(0xFF07241B))),
        AppThemeSpec("royal_sapphire", 41, "ياقوت ملكي", "Royal Sapphire", c(0xFF09102B), c(0xFF121E48), c(0xFF0E183B), c(0xFFFBBF24), Tier.FREE,
            mesh = listOf(c(0xFF1B2D6E), c(0xFF3B2E12), c(0xFF0E183A))),
        AppThemeSpec("pure_carbon", 42, "كربون نقي", "Pure Carbon", c(0xFF0C0D10), c(0xFF17191F), c(0xFF121419), c(0xFFF97316), Tier.FREE,
            mesh = listOf(c(0xFF242730), c(0xFF382010), c(0xFF15171D))),
        AppThemeSpec("amethyst_dusk", 43, "فجر بنفسجي", "Amethyst Dusk", c(0xFF160C24), c(0xFF24143B), c(0xFF1C0F2E), c(0xFFE879F9), Tier.FREE,
            mesh = listOf(c(0xFF3A1C61), c(0xFF4F1D5C), c(0xFF1F1133))),
        AppThemeSpec("antique_vellum", 44, "ورق عتيق", "Antique Vellum", c(0xFFEFE6D4), c(0xFFFAF3E6), c(0xFFE2D4BA), c(0xFF6B3FA0), Tier.FREE,
            mesh = listOf(c(0xFFE0D2B8), c(0xFFDCD0EA), c(0xFFEBDFCA))),
    )

    /** Sutoor v4.0 — Safqa Luxury Design System (inspired by safqaeg.pages.dev, WCAG-AA verified). */
    val safqaV4: List<AppThemeSpec> = listOf(
        AppThemeSpec("safqa_obsidian", 45, "صفقة الملكي داكن", "Safqa Obsidian Gold", c(0xFF0A0907), c(0xFF16120B), c(0xFF120E08), c(0xFFE6BA56), Tier.FREE,
            mesh = listOf(c(0xFF1B1508), c(0xFF2B200B), c(0xFF0A0907))),
        AppThemeSpec("safqa_sand", 46, "صفقة الرملي فاتح", "Safqa Royal Sand", c(0xFFF3EEE4), c(0xFFFFFFFF), c(0xFFFAF6EE), c(0xFFB36B00), Tier.FREE,
            mesh = listOf(c(0xFFE9DEC9), c(0xFFF7EFE0), c(0xFFE6D5B8))),
        AppThemeSpec("safqa_pharaonic", 47, "صفقة فرعوني ملكي", "Safqa Pharaonic Navy", c(0xFF0B1C3A), c(0xFF13294E), c(0xFF0F2344), c(0xFFE6BA56), Tier.FREE,
            mesh = listOf(c(0xFF163261), c(0xFF33280E), c(0xFF0A1933))),
        AppThemeSpec("safqa_andalusian", 48, "صفقة زمرد أندلسي", "Safqa Andalusian Emerald", c(0xFF0E2A28), c(0xFF153B38), c(0xFF113230), c(0xFFE6BA56), Tier.FREE,
            mesh = listOf(c(0xFF194B46), c(0xFF3A2D0E), c(0xFF0C2422))),
    )

    val free get() = all.filter { it.tier == Tier.FREE }
    val plus get() = all.filter { it.tier == Tier.PLUS }

    private val index: Map<String, AppThemeSpec> by lazy { (all + luxuryV2 + signatureV3 + safqaV4 + seasonal + celebration + kids).associateBy { it.id } }

    fun byIdOrNull(id: String): AppThemeSpec? = index[id]
    fun byId(id: String): AppThemeSpec = index[id] ?: all.first()
}

/** §5.3 — 8 accents. "auto" = the theme's own accent (default for the new themes). */
data class AccentSpec(val id: String, val nameAr: String, val nameEn: String, val color: Int) {
    fun name(ar: Boolean) = if (ar) nameAr else nameEn
}

object Accents {
    const val AUTO = "auto"
    val all = listOf(
        AccentSpec("amber", "كهرماني كلاسيكي", "Classic amber", c(0xFFFFC107)),
        AccentSpec("brand", "كهرماني سطور", "Sutoor amber", c(0xFFE09F3E)),
        AccentSpec("teal", "فيروزي", "Teal", c(0xFF26A69A)),
        AccentSpec("coral", "مرجاني", "Coral", c(0xFFFF7043)),
        AccentSpec("blue", "أزرق", "Blue", c(0xFF42A5F5)),
        AccentSpec("violet", "بنفسجي", "Violet", c(0xFF7E57C2)),
        AccentSpec("pink", "وردي", "Pink", c(0xFFEC407A)),
        AccentSpec("green", "أخضر", "Green", c(0xFF66BB6A)),
    )
    fun byIdOrNull(id: String?): AccentSpec? = all.firstOrNull { it.id == id }

    /** Quote/highlight colours (§5.3) and the 7 extras — all free. */
    val quoteFree = listOf(c(0xFFB0BEC5), c(0xFFFF8A80), c(0xFFFFD54F), c(0xFFA5D6A7), c(0xFF81D4FA))
    val quotePlus = listOf(c(0xFFCE93D8), c(0xFFFFAB91), c(0xFF80CBC4), c(0xFFC5E1A5), c(0xFFF48FB1), c(0xFF9FA8DA), c(0xFFBCAAA4))
}
