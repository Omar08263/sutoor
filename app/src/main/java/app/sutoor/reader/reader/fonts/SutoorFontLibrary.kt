package app.sutoor.reader.reader.fonts

import android.content.Context
import android.graphics.Typeface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Sutoor v4.0 — Universal 108-Font Library (Arabic + World Book Typography).
 *
 * - Bundled fonts (8) work instantaneously offline from APK assets / system.
 * - Cloud Google Fonts (100 curated SIL-OFL / Apache-2.0 fonts) download on first tap into
 *   `filesDir/user_fonts/gfont_<id>.ttf`, stay permanently cached offline, and apply immediately to
 *   BOTH reflowable books (EPUB/DOCX/TXT/FB2 via Readium @font-face) AND PDFs (via Reflow Typeface).
 */
enum class FontCategory(val labelAr: String, val labelEn: String) {
    ARABIC_BOOK("عربي أدبي ونسخ", "Arabic Book"),
    ARABIC_MODERN("عربي عصري", "Arabic Modern"),
    ARABIC_CALLIGRAPHY("كوفي ورقعة وزخرفي", "Calligraphy"),
    BOOK_SERIF("كتب كلاسيكية", "Book Serif"),
    MODERN_SANS("عصري وواضح", "Modern Sans"),
    DYSLEXIA_ACCESS("عسر القراءة والوضوح", "Accessibility"),
    HANDWRITING("يدوي وأنيق", "Handwriting"),
    MONOSPACE("برمجي وأكواد", "Monospace"),
}

data class SutoorFontSpec(
    val id: String,
    val nameAr: String,
    val nameEn: String,
    val googleFamily: String?,
    val category: FontCategory,
    val bundledReaderFontId: String? = null,
    val sample: String = "كان يا ما كان في قديم الزمان — Reading opens worlds.",
) {
    val fileName: String get() = "gfont_$id.ttf"
    val isBundled: Boolean get() = bundledReaderFontId != null
}

object SutoorFontLibrary {
    /** 108 real curated fonts (45 Arabic + 63 international book/sans/mono/accessibility/display). */
    val all: List<SutoorFontSpec> = listOf(
        // ---------------- Bundled offline core (8) ----------------
        SutoorFontSpec("naskh", "نسخ نوتو (مدمج)", "Noto Naskh Arabic", null, FontCategory.ARABIC_BOOK, "naskh"),
        SutoorFontSpec("amiri", "أميري التراثي (مدمج)", "Amiri", null, FontCategory.ARABIC_BOOK, "amiri"),
        SutoorFontSpec("scheherazade", "شهرزاد الجديد (مدمج)", "Scheherazade New", null, FontCategory.ARABIC_BOOK, "scheherazade"),
        SutoorFontSpec("cairo", "القاهرة العصري (مدمج)", "Cairo", null, FontCategory.ARABIC_MODERN, "cairo"),
        SutoorFontSpec("literata", "ليتيراتا للكتب (مدمج)", "Literata", null, FontCategory.BOOK_SERIF, "literata"),
        SutoorFontSpec("serif", "سيريف النظام (مدمج)", "System Serif", null, FontCategory.BOOK_SERIF, "serif"),
        SutoorFontSpec("sans", "سانس النظام (مدمج)", "System Sans", null, FontCategory.MODERN_SANS, "sans"),
        SutoorFontSpec("mono", "أحادي النظام (مدمج)", "System Mono", null, FontCategory.MONOSPACE, "mono"),

        // ---------------- Arabic Book & Naskh (16) ----------------
        SutoorFontSpec("amiri_quran", "أميري قرآن", "Amiri Quran", "Amiri Quran", FontCategory.ARABIC_BOOK),
        SutoorFontSpec("markazi_text", "مركزي للكتب", "Markazi Text", "Markazi Text", FontCategory.ARABIC_BOOK),
        SutoorFontSpec("harmattan", "هرمتان العربي", "Harmattan", "Harmattan", FontCategory.ARABIC_BOOK),
        SutoorFontSpec("lateef", "لطيف النسخي", "Lateef", "Lateef", FontCategory.ARABIC_BOOK),
        SutoorFontSpec("mirza", "ميرزا الأدبي", "Mirza", "Mirza", FontCategory.ARABIC_BOOK),
        SutoorFontSpec("alkalami", "القلمي الكلاسيكي", "Alkalami", "Alkalami", FontCategory.ARABIC_BOOK),
        SutoorFontSpec("ruwudu", "روودو المخطوطي", "Ruwudu", "Ruwudu", FontCategory.ARABIC_BOOK),
        SutoorFontSpec("gulzar", "جلزار النستعليق", "Gulzar", "Gulzar", FontCategory.ARABIC_BOOK),
        SutoorFontSpec("noto_nastaliq", "نوتو نستعليق", "Noto Nastaliq Urdu", "Noto Nastaliq Urdu", FontCategory.ARABIC_BOOK),
        SutoorFontSpec("katibeh", "كتيبة العناوين", "Katibeh", "Katibeh", FontCategory.ARABIC_BOOK),
        SutoorFontSpec("el_messiri", "المسيري الفاخر", "El Messiri", "El Messiri", FontCategory.ARABIC_BOOK),
        SutoorFontSpec("vazirmatn", "وزير متن الصافي", "Vazirmatn", "Vazirmatn", FontCategory.ARABIC_BOOK),
        SutoorFontSpec("fustat", "الفسطاط العربي", "Fustat", "Fustat", FontCategory.ARABIC_BOOK),
        SutoorFontSpec("beiruti", "بيروتي الحديث", "Beiruti", "Beiruti", FontCategory.ARABIC_BOOK),
        SutoorFontSpec("zain", "زين الأنيق", "Zain", "Zain", FontCategory.ARABIC_BOOK),
        SutoorFontSpec("noto_sans_ar", "نوتو سانس عربي", "Noto Sans Arabic", "Noto Sans Arabic", FontCategory.ARABIC_BOOK),

        // ---------------- Arabic Modern & Clean UI/Novels (14) ----------------
        SutoorFontSpec("tajawal", "تجوال المريح", "Tajawal", "Tajawal", FontCategory.ARABIC_MODERN),
        SutoorFontSpec("almarai", "المراعي الواضح", "Almarai", "Almarai", FontCategory.ARABIC_MODERN),
        SutoorFontSpec("ibm_plex_ar", "IBM بلكس عربي", "IBM Plex Sans Arabic", "IBM Plex Sans Arabic", FontCategory.ARABIC_MODERN),
        SutoorFontSpec("readex_pro", "ريدكس برو للقراءة", "Readex Pro", "Readex Pro", FontCategory.ARABIC_MODERN),
        SutoorFontSpec("alexandria", "الإسكندرية الهندسي", "Alexandria", "Alexandria", FontCategory.ARABIC_MODERN),
        SutoorFontSpec("rubik", "روبيك المستدير", "Rubik", "Rubik", FontCategory.ARABIC_MODERN),
        SutoorFontSpec("changa", "تشانجا الحديث", "Changa", "Changa", FontCategory.ARABIC_MODERN),
        SutoorFontSpec("mada", "مدى المتوازن", "Mada", "Mada", FontCategory.ARABIC_MODERN),
        SutoorFontSpec("baloo_bhaijaan", "بالو بيجان الودود", "Baloo Bhaijaan 2", "Baloo Bhaijaan 2", FontCategory.ARABIC_MODERN),
        SutoorFontSpec("lemonada", "ليمونادة اللطيف", "Lemonada", "Lemonada", FontCategory.ARABIC_MODERN),
        SutoorFontSpec("lalezar", "لاله زار العريض", "Lalezar", "Lalezar", FontCategory.ARABIC_MODERN),
        SutoorFontSpec("marhey", "مرحي المبهج", "Marhey", "Marhey", FontCategory.ARABIC_MODERN),
        SutoorFontSpec("handjet", "هاندجت الرقمي", "Handjet", "Handjet", FontCategory.ARABIC_MODERN),
        SutoorFontSpec("cairo_play", "القاهرة بلاي", "Cairo Play", "Cairo Play", FontCategory.ARABIC_MODERN),

        // ---------------- Arabic Calligraphy, Kufi & Ruqaa (11) ----------------
        SutoorFontSpec("noto_kufi", "نوتو كوفي", "Noto Kufi Arabic", "Noto Kufi Arabic", FontCategory.ARABIC_CALLIGRAPHY),
        SutoorFontSpec("reem_kufi", "ريم كوفي الملكي", "Reem Kufi", "Reem Kufi", FontCategory.ARABIC_CALLIGRAPHY),
        SutoorFontSpec("reem_kufi_fun", "ريم كوفي فن", "Reem Kufi Fun", "Reem Kufi Fun", FontCategory.ARABIC_CALLIGRAPHY),
        SutoorFontSpec("aref_ruqaa", "عارف رقعة الأصيل", "Aref Ruqaa", "Aref Ruqaa", FontCategory.ARABIC_CALLIGRAPHY),
        SutoorFontSpec("aref_ruqaa_ink", "عارف رقعة حبر", "Aref Ruqaa Ink", "Aref Ruqaa Ink", FontCategory.ARABIC_CALLIGRAPHY),
        SutoorFontSpec("rakkas", "رقّاص التراثي", "Rakkas", "Rakkas", FontCategory.ARABIC_CALLIGRAPHY),
        SutoorFontSpec("kufam", "كوفام المعاصر", "Kufam", "Kufam", FontCategory.ARABIC_CALLIGRAPHY),
        SutoorFontSpec("jomhuria", "الجمهورية الصحفي", "Jomhuria", "Jomhuria", FontCategory.ARABIC_CALLIGRAPHY),
        SutoorFontSpec("qahiri", "قاهري الزخرفي", "Qahiri", "Qahiri", FontCategory.ARABIC_CALLIGRAPHY),
        SutoorFontSpec("blaka", "بلاكا الفني", "Blaka", "Blaka", FontCategory.ARABIC_CALLIGRAPHY),
        SutoorFontSpec("vibes", "فايبز الزخرفي", "Vibes", "Vibes", FontCategory.ARABIC_CALLIGRAPHY),

        // ---------------- World Classic Book Serif (20) ----------------
        SutoorFontSpec("merriweather", "ميريويذر للروايات", "Merriweather", "Merriweather", FontCategory.BOOK_SERIF),
        SutoorFontSpec("lora", "لورا الأدبي", "Lora", "Lora", FontCategory.BOOK_SERIF),
        SutoorFontSpec("playfair", "بلاي فير الفاخر", "Playfair Display", "Playfair Display", FontCategory.BOOK_SERIF),
        SutoorFontSpec("libre_baskerville", "باسكرفيل الكلاسيكي", "Libre Baskerville", "Libre Baskerville", FontCategory.BOOK_SERIF),
        SutoorFontSpec("eb_garamond", "جاراموند للكتب", "EB Garamond", "EB Garamond", FontCategory.BOOK_SERIF),
        SutoorFontSpec("crimson_pro", "كريمزون برو", "Crimson Pro", "Crimson Pro", FontCategory.BOOK_SERIF),
        SutoorFontSpec("crimson_text", "كريمزون تكست", "Crimson Text", "Crimson Text", FontCategory.BOOK_SERIF),
        SutoorFontSpec("source_serif_4", "سورس سيريف 4", "Source Serif 4", "Source Serif 4", FontCategory.BOOK_SERIF),
        SutoorFontSpec("pt_serif", "PT سيريف", "PT Serif", "PT Serif", FontCategory.BOOK_SERIF),
        SutoorFontSpec("spectral", "سبكترال للقراءة", "Spectral", "Spectral", FontCategory.BOOK_SERIF),
        SutoorFontSpec("cormorant", "كورمورانت الملكي", "Cormorant Garamond", "Cormorant Garamond", FontCategory.BOOK_SERIF),
        SutoorFontSpec("newsreader", "نيوزريدر الصحفي", "Newsreader", "Newsreader", FontCategory.BOOK_SERIF),
        SutoorFontSpec("bitter", "بيتر المطبعي", "Bitter", "Bitter", FontCategory.BOOK_SERIF),
        SutoorFontSpec("vollkorn", "فولكورن الروائي", "Vollkorn", "Vollkorn", FontCategory.BOOK_SERIF),
        SutoorFontSpec("alegreya", "أليجريا الأدبي", "Alegreya", "Alegreya", FontCategory.BOOK_SERIF),
        SutoorFontSpec("cardo", "كاردو الأكاديمي", "Cardo", "Cardo", FontCategory.BOOK_SERIF),
        SutoorFontSpec("gentium", "جنتيوم بوك بلس", "Gentium Book Plus", "Gentium Book Plus", FontCategory.BOOK_SERIF),
        SutoorFontSpec("gelasio", "جيلاسيو", "Gelasio", "Gelasio", FontCategory.BOOK_SERIF),
        SutoorFontSpec("fraunces", "فرونسيس", "Fraunces", "Fraunces", FontCategory.BOOK_SERIF),
        SutoorFontSpec("arvo", "آرفو المتين", "Arvo", "Arvo", FontCategory.BOOK_SERIF),

        // ---------------- Modern Sans & Editorial (18) ----------------
        SutoorFontSpec("inter", "إنتر العالمي", "Inter", "Inter", FontCategory.MODERN_SANS),
        SutoorFontSpec("roboto", "روبوتو", "Roboto", "Roboto", FontCategory.MODERN_SANS),
        SutoorFontSpec("open_sans", "أوبن سانس", "Open Sans", "Open Sans", FontCategory.MODERN_SANS),
        SutoorFontSpec("lato", "لاتو السلس", "Lato", "Lato", FontCategory.MODERN_SANS),
        SutoorFontSpec("montserrat", "مونتسيرات", "Montserrat", "Montserrat", FontCategory.MODERN_SANS),
        SutoorFontSpec("poppins", "بوبينز", "Poppins", "Poppins", FontCategory.MODERN_SANS),
        SutoorFontSpec("source_sans_3", "سورس سانس 3", "Source Sans 3", "Source Sans 3", FontCategory.MODERN_SANS),
        SutoorFontSpec("nunito", "نونيتو الناعم", "Nunito", "Nunito", FontCategory.MODERN_SANS),
        SutoorFontSpec("work_sans", "ورك سانس", "Work Sans", "Work Sans", FontCategory.MODERN_SANS),
        SutoorFontSpec("dm_sans", "DM سانس", "DM Sans", "DM Sans", FontCategory.MODERN_SANS),
        SutoorFontSpec("jakarta", "جاكرتا بلس", "Plus Jakarta Sans", "Plus Jakarta Sans", FontCategory.MODERN_SANS),
        SutoorFontSpec("manrope", "مانروب", "Manrope", "Manrope", FontCategory.MODERN_SANS),
        SutoorFontSpec("outfit", "أوتفيت", "Outfit", "Outfit", FontCategory.MODERN_SANS),
        SutoorFontSpec("figtree", "فيجتري", "Figtree", "Figtree", FontCategory.MODERN_SANS),
        SutoorFontSpec("fira_sans", "فيرا سانس", "Fira Sans", "Fira Sans", FontCategory.MODERN_SANS),
        SutoorFontSpec("ibm_plex_sans", "IBM بلكس سانس", "IBM Plex Sans", "IBM Plex Sans", FontCategory.MODERN_SANS),
        SutoorFontSpec("barlow", "بارلو", "Barlow", "Barlow", FontCategory.MODERN_SANS),
        SutoorFontSpec("mulish", "موليش", "Mulish", "Mulish", FontCategory.MODERN_SANS),

        // ---------------- Accessibility & Dyslexia-Friendly (6) ----------------
        SutoorFontSpec("lexend", "لكسند لعسر القراءة", "Lexend", "Lexend", FontCategory.DYSLEXIA_ACCESS),
        SutoorFontSpec("lexend_deca", "لكسند ديكا", "Lexend Deca", "Lexend Deca", FontCategory.DYSLEXIA_ACCESS),
        SutoorFontSpec("atkinson", "أتكنسون لضعاف البصر", "Atkinson Hyperlegible", "Atkinson Hyperlegible", FontCategory.DYSLEXIA_ACCESS),
        SutoorFontSpec("andika", "أنديكا التعليمي", "Andika", "Andika", FontCategory.DYSLEXIA_ACCESS),
        SutoorFontSpec("comic_neue", "كوميك نيو المريح", "Comic Neue", "Comic Neue", FontCategory.DYSLEXIA_ACCESS),
        SutoorFontSpec("quicksand", "كويك ساند الواضح", "Quicksand", "Quicksand", FontCategory.DYSLEXIA_ACCESS),

        // ---------------- Handwriting & Artistic Display (8) ----------------
        SutoorFontSpec("cinzel", "سينزل الفاخر", "Cinzel", "Cinzel", FontCategory.HANDWRITING),
        SutoorFontSpec("bodoni_moda", "بودوني مودا", "Bodoni Moda", "Bodoni Moda", FontCategory.HANDWRITING),
        SutoorFontSpec("abril_fatface", "أبريل فاتفيس", "Abril Fatface", "Abril Fatface", FontCategory.HANDWRITING),
        SutoorFontSpec("caveat", "كافيات اليدوي", "Caveat", "Caveat", FontCategory.HANDWRITING),
        SutoorFontSpec("dancing_script", "دانسنج سكريبت", "Dancing Script", "Dancing Script", FontCategory.HANDWRITING),
        SutoorFontSpec("pacifico", "باسيفيكو", "Pacifico", "Pacifico", FontCategory.HANDWRITING),
        SutoorFontSpec("comfortaa", "كومفورتا", "Comfortaa", "Comfortaa", FontCategory.HANDWRITING),
        SutoorFontSpec("josefin_sans", "جوزيفين سانس", "Josefin Sans", "Josefin Sans", FontCategory.HANDWRITING),

        // ---------------- Monospace & Code (7) ----------------
        SutoorFontSpec("jetbrains_mono", "جيت برينز مونو", "JetBrains Mono", "JetBrains Mono", FontCategory.MONOSPACE),
        SutoorFontSpec("fira_code", "فيرا كود", "Fira Code", "Fira Code", FontCategory.MONOSPACE),
        SutoorFontSpec("source_code_pro", "سورس كود برو", "Source Code Pro", "Source Code Pro", FontCategory.MONOSPACE),
        SutoorFontSpec("ibm_plex_mono", "IBM بلكس مونو", "IBM Plex Mono", "IBM Plex Mono", FontCategory.MONOSPACE),
        SutoorFontSpec("roboto_mono", "روبوتو مونو", "Roboto Mono", "Roboto Mono", FontCategory.MONOSPACE),
        SutoorFontSpec("space_mono", "سبيس مونو", "Space Mono", "Space Mono", FontCategory.MONOSPACE),
        SutoorFontSpec("inconsolata", "إنكونسولاتا", "Inconsolata", "Inconsolata", FontCategory.MONOSPACE),
    )

    fun byId(id: String): SutoorFontSpec? = all.firstOrNull { it.id == id }
    fun byFileName(fileName: String): SutoorFontSpec? = all.firstOrNull { it.fileName == fileName }
    fun search(query: String, category: FontCategory? = null): List<SutoorFontSpec> {
        val q = query.trim().lowercase()
        return all.filter { spec ->
            (category == null || spec.category == category) &&
                (q.isEmpty() || spec.nameAr.lowercase().contains(q) || spec.nameEn.lowercase().contains(q) || spec.id.contains(q))
        }
    }

    /** Pure CSS url parser (JVM unit-testable): extracts first `.ttf` or `.otf` font URL from Google Fonts CSS. */
    fun extractFontUrl(css: String): String? {
        val ttf = Regex("""url\((https://[^)\s'"]+\.(?:ttf|otf))\)""", RegexOption.IGNORE_CASE).find(css)?.groupValues?.get(1)
        if (ttf != null) return ttf
        return Regex("""url\((https://[^)\s'"]+\.woff2?)\)""", RegexOption.IGNORE_CASE).find(css)?.groupValues?.get(1)
    }

    fun fontsDir(ctx: Context): File = File(ctx.filesDir, "user_fonts").apply { mkdirs() }

    fun isDownloaded(ctx: Context, spec: SutoorFontSpec): Boolean =
        spec.isBundled || File(fontsDir(ctx), spec.fileName).let { it.exists() && it.length() > 1024L }

    /**
     * Downloads the font from Google Fonts CSS2 (using a classic UA so Google serves direct `.ttf` binaries)
     * and stores it permanently inside `filesDir/user_fonts/gfont_<id>.ttf`.
     */
    suspend fun ensureDownloaded(ctx: Context, spec: SutoorFontSpec): Result<File?> = withContext(Dispatchers.IO) {
        if (spec.isBundled) return@withContext Result.success(null)
        val out = File(fontsDir(ctx), spec.fileName)
        if (out.exists() && out.length() > 1024L) return@withContext Result.success(out)
        val fam = spec.googleFamily ?: return@withContext Result.failure(IllegalStateException("Missing font family"))
        runCatching {
            val encoded = URLEncoder.encode(fam, "UTF-8")
            val cssUrl = "https://fonts.googleapis.com/css2?family=$encoded&display=swap"
            val css = httpGetBytes(cssUrl, "Mozilla/5.0 (Linux; U; Android 4.4; en-us) AppleWebKit/534.30").toString(Charsets.UTF_8)
            val fontUrl = extractFontUrl(css)
                ?: throw IllegalStateException("تعذر استخراج رابط الخط من خادم الخطوط")
            val bytes = httpGetBytes(fontUrl, "Sutoor/4.0 Android")
            if (bytes.size < 1024) throw IllegalStateException("ملف الخط غير مكتمل")
            val tmp = File(fontsDir(ctx), "${spec.fileName}.tmp")
            tmp.writeBytes(bytes)
            // Validate TTF/OTF integrity via Android Typeface before committing
            runCatching { Typeface.createFromFile(tmp) }.getOrElse {
                tmp.delete()
                throw IllegalStateException("تعذر التحقق من سلامة ملف الخط")
            }
            if (out.exists()) out.delete()
            tmp.renameTo(out)
            out
        }
    }

    /** Resolves a Compose FontFamily for PDF Reflow & live previews from either userFont file or bundled ReaderFont id. */
    fun resolveComposeFont(ctx: Context, userFontFile: String?, bundledFontId: String): androidx.compose.ui.text.font.FontFamily {
        if (!userFontFile.isNullOrBlank()) {
            val f = File(fontsDir(ctx), userFontFile)
            if (f.exists() && f.length() > 1024L) {
                val tf = runCatching { Typeface.createFromFile(f) }.getOrNull()
                if (tf != null) return androidx.compose.ui.text.font.FontFamily(tf)
            }
        }
        val assetPath = when (bundledFontId) {
            "naskh" -> "fonts/NotoNaskhArabic.ttf"
            "amiri" -> "fonts/Amiri-Regular.ttf"
            "scheherazade" -> "fonts/ScheherazadeNew-Regular.ttf"
            "cairo" -> "fonts/Cairo.ttf"
            "literata" -> "fonts/Literata.ttf"
            "sans" -> return androidx.compose.ui.text.font.FontFamily.SansSerif
            "mono" -> return androidx.compose.ui.text.font.FontFamily.Monospace
            else -> return androidx.compose.ui.text.font.FontFamily.Serif
        }
        val tf = runCatching { Typeface.createFromAsset(ctx.assets, assetPath) }.getOrNull()
        return if (tf != null) androidx.compose.ui.text.font.FontFamily(tf) else androidx.compose.ui.text.font.FontFamily.Serif
    }

    private fun httpGetBytes(url: String, ua: String): ByteArray {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 25_000
            setRequestProperty("User-Agent", ua)
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }
}
