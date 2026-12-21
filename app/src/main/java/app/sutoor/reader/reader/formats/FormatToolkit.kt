package app.sutoor.reader.reader.formats

import app.sutoor.reader.data.BookFormat

/**
 * Sutoor v3.0 — Per-Format Specialized Toolkits.
 * Every supported file type (65+ formats across 9 format families) gets its own dedicated,
 * realistic set of reading, layout, navigation, export, and study tools.
 */
enum class FormatFamily(val id: String, val titleAr: String, val titleEn: String, val badge: String) {
    PDF("pdf", "مستندات PDF الاحترافية", "PDF Pro Studio", "PDF"),
    EBOOK("ebook", "الكتب الإلكترونية القابلة للتدفق", "Reflow E-Book Studio", "EPUB / MOBI / FB2"),
    COMIC("comic", "القصص المصورة والمانجا والصور", "Comics & Manga Studio", "CBZ / CBR / IMG"),
    DOCUMENT("document", "المستندات والنصوص والماركداون", "Documents & Markdown", "DOCX / MD / HTML / TEX"),
    SLIDES("slides", "العروض التقديمية والشرائح", "Presentations & Slides", "PPTX / ODP"),
    TABLES("tables", "الجداول والبيانات الرقمية", "Spreadsheets & Tables", "XLSX / CSV / ODS"),
    CODE("code", "الأكواد والملفات المهيكلة", "Code & Structured Data", "JSON / XML / CODE"),
    SUBTITLES("subtitles", "الترجمات والنصوص الزمنية", "Subtitles & Scripts", "SRT / VTT / ASS"),
    ARCHIVE("archive", "الأرشيفات والفحص الشامل", "Archives & Inspector", "ZIP / 7Z / ANY"),
}

data class FormatTool(
    val id: String,
    val titleAr: String,
    val descAr: String,
    val actionKey: String,
    val supportsOffline: Boolean = true,
)

data class FormatProfile(
    val family: FormatFamily,
    val extensions: List<String>,
    val summaryAr: String,
    val tools: List<FormatTool>,
)

object FormatToolkit {

    fun familyOf(format: BookFormat): FormatFamily = when (format) {
        BookFormat.PDF, BookFormat.DJVU -> FormatFamily.PDF
        BookFormat.EPUB, BookFormat.MOBI, BookFormat.AZW3, BookFormat.FB2, BookFormat.FB3, BookFormat.CHM -> FormatFamily.EBOOK
        BookFormat.CBZ, BookFormat.CBR, BookFormat.CB7, BookFormat.IMG -> FormatFamily.COMIC
        BookFormat.DOCX, BookFormat.DOC, BookFormat.ODT, BookFormat.RTF, BookFormat.MD, BookFormat.HTML,
        BookFormat.MHTML, BookFormat.TEX, BookFormat.ORG, BookFormat.TXT -> FormatFamily.DOCUMENT
        BookFormat.PPTX, BookFormat.ODP -> FormatFamily.SLIDES
        BookFormat.XLSX, BookFormat.ODS, BookFormat.CSV -> FormatFamily.TABLES
        BookFormat.JSON, BookFormat.XML, BookFormat.YAML, BookFormat.CODE -> FormatFamily.CODE
        BookFormat.SRT -> FormatFamily.SUBTITLES
        BookFormat.ANY -> FormatFamily.ARCHIVE
    }

    val profiles: List<FormatProfile> = listOf(
        FormatProfile(
            family = FormatFamily.PDF,
            extensions = listOf("PDF", "DJVU", "XPS", "OXPS", "PS", "EPS"),
            summaryAr = "محرك عرض PDF عالي السرعة مع طابور أولوية يمنع الصفحات البيضاء، وقص الهوامش، وتقسيم الصفحات المزدوجة، وOCR عربي/إنجليزي.",
            tools = listOf(
                FormatTool("pdf_priority_render", "محرك العرض الفوري بدون صفحات بيضاء", "رسم معاينة سريعة خلال 15 مللي ثانية ثم الترقية للدقة الكاملة بدون تجميد", "pdf_fast"),
                FormatTool("pdf_smart_crop", "قص الهوامش البيضاء تلقائياً", "تحليل أبعاد محتوى الصفحات وحذف الفراغات الجانبية لزيادة حجم الخط", "pdf_crop"),
                FormatTool("pdf_smart_split", "تقسيم الصفحات المزدوجة (RTL/LTR)", "تحويل الكتب المصوّرة صفحتين معاً إلى صفحات منفردة بالترتيب العربي أو الإنجليزي", "pdf_split"),
                FormatTool("pdf_reflow", "وضع إعادة التدفق النصي (Reflow)", "استخراج النص وتنسيقه بحجم خط مريح للشاشات الصغيرة", "pdf_reflow"),
                FormatTool("pdf_two_up", "عرض صفحتين متقابلتين للأجهزة اللوحية", "تخطيط كتاب مفتوح بالوضع الأفقي مع فصل الغلاف تلقائياً", "pdf_twoup"),
                FormatTool("pdf_zoom_lock", "تثبيت التكبير والموضع (Zoom Lock)", "تثبيت نسبة التكبير وموضع القراءة عند الانتقال للصفحة التالية", "pdf_zoomlock"),
                FormatTool("pdf_ocr", "التعرّف الضوئي على النص (OCR)", "تحويل صفحات PDF المصوّرة إلى نص قابل للتحديد والبحث (عربي وإنجليزي)", "pdf_ocr"),
                FormatTool("pdf_scan_enhance", "تحسين الصفحات الممسوحة ضوئياً", "زيادة التباين وتعديل الميلان وتصفية الخلفية الرمادية للكتب المصوّرة", "pdf_enhance"),
                FormatTool("pdf_ink", "الرسم والتدوين بالقلم الحر", "تسطير وملاحظات يدوية محفوظة على كل صفحة مع ألوان وسماكات متعددة", "pdf_ink"),
                FormatTool("pdf_dark_smart", "الوضع الليلي الذكي لمستندات PDF", "عكس ألوان الورق والنص لحماية العين ليلاً مع ثيمات سيبيا وورق", "pdf_dark"),
                FormatTool("pdf_outline", "فهرس الإشارات المرجعية والانتقال السريع", "تصفح هيكل الفصول والقفز المباشر لأي رقم صفحة", "pdf_toc"),
                FormatTool("pdf_rgb565", "ضغط الذاكرة الذكي (RGB_565)", "تقليل استهلاك الذاكرة بنسبة 50% لمضاعفة الصفحات المخزّنة مسبقاً بدون لاج", "pdf_mem"),
            ),
        ),
        FormatProfile(
            family = FormatFamily.EBOOK,
            extensions = listOf("EPUB", "MOBI", "AZW3", "FB2", "AZW", "KFX", "LIT", "PDB", "CHM", "PRC", "LRF"),
            summaryAr = "محرك كتب إلكترونية متكامل مع القراءة البيونية العربية المتصلة، ومسرح القراءة السريعة، والخطوط العربية، ووضع المصحف.",
            tools = listOf(
                FormatTool("eb_bionic", "القراءة البيونية المتصلة للعربية", "إبراز بداية الكلمات مع الحفاظ الكامل على اتصال الحروف العربية (ZWJ)", "open_bionic"),
                FormatTool("eb_rsvp", "مسرح القراءة السريعة (RSVP)", "عرض الكلمات بسرعة قابلة للضبط (200–900 كلمة/دقيقة) لإنهاء الكتب بتركيز", "open_rsvp"),
                FormatTool("eb_typography", "استوديو الخطوط والتنسيق", "التحكم الدقيق بالخط العربي واللاتيني وتباعد الأسطر والفقرات والهوامش", "reader_style"),
                FormatTool("eb_dual_col", "تخطيط العمودين للتابلت", "تقسيم الصفحة إلى عمودين مريحين في الوضع الأفقي مثل الكتب الورقية", "reader_cols"),
                FormatTool("eb_quran", "وضع المصحف والتشكيل", "عرض واضح للتشكيل والحركات مع فهرس السور وتنسيق متوازن", "reader_quran"),
                FormatTool("eb_footnotes", "معاينة الحواشي السفلية الفورية", "عرض الهوامش والتفسيرات في نافذة منبثقة بدون مغادرة الصفحة", "reader_notes"),
                FormatTool("eb_root_search", "البحث الجذري الذكي في العربية", "إيجاد الكلمات حتى مع اختلاف التشكيل أو الهمزات والتاء المربوطة", "reader_search"),
                FormatTool("eb_tts", "القراءة الصوتية ومؤقت النوم", "استماع مستمر للكتاب مع ضبط السرعة والنبرة وإيقاف تلقائي عند النوم", "reader_tts"),
                FormatTool("eb_srs", "بطاقات الاستذكار المتباعد (SM-2)", "تحويل الاقتباسات تلقائياً إلى بطاقات مراجعة ذكية للذاكرة طويلة المدى", "open_srs"),
                FormatTool("eb_cite", "مولّد الاستشهاد الأكاديمي", "توليد مراجع جاهزة بصيغ APA وMLA وChicago والصيغة العربية", "open_cite"),
                FormatTool("eb_css_clean", "تنظيف تنسيقات الناشر المتعارضة", "تجاوز ألوان وخطوط الناشر غير المقروءة لتوحيد الثيم المختار", "reader_css"),
                FormatTool("eb_time_left", "حاسبة وقت إنهاء الفصل والكتاب", "تقدير دقيق للدقائق المتبقية حسب سرعة قراءتك الفعلية", "reader_stats"),
            ),
        ),
        FormatProfile(
            family = FormatFamily.COMIC,
            extensions = listOf("CBZ", "CBR", "CB7", "CBT", "WEBP", "AVIF", "PNG", "JPG", "HEIC", "TIFF", "GIF"),
            summaryAr = "تجربة مخصصة للمانجا والكوميكس بدعم القراءة من اليمين لليسار، ووضع الويبتون الطولي، وتحسين وضوح الخطوط.",
            tools = listOf(
                FormatTool("cm_manga_rtl", "وضع المانجا (من اليمين لليسار)", "عكس اتجاه تقليب الصفحات والمزدوجات لتطابق المانجا اليابانية والعربية", "comic_rtl"),
                FormatTool("cm_webtoon", "وضع الويبتون العمودي المتصل", "تمرير عمودي سلس بدون فواصل بين الصور لقصص الويبتون الطويلة", "comic_webtoon"),
                FormatTool("cm_spread", "دمج الصفحات المزدوجة العريضة", "عرض الرسومات الممتدة على صفحتين بملء شاشة الجهاز اللوحي", "comic_spread"),
                FormatTool("cm_panel_fit", "ملاءمة العرض والارتفاع الذكية", "إزالة الحواف السوداء وضبط أبعاد الصفحة تلقائياً على الشاشة", "comic_fit"),
                FormatTool("cm_sharpen", "تعزيز تباين ووضوح الرسوم", "توضيح الخطوط والحبر الأسود في المانجا الممسوحة بدقة متوسطة", "comic_sharp"),
                FormatTool("cm_cover_lock", "تثبيت الغلاف منفرداً", "عرض صفحة الغلاف وحدها قبل بدء الصفحات المتقابلة", "comic_cover"),
                FormatTool("cm_archive_nav", "متصفح صور الأرشيف المباشر", "انتقال فوري بين الصفحات داخل ملفات CBZ/CBR/CB7 بدون فك ضغط بطيء", "comic_nav"),
                FormatTool("cm_zoom_pan", "تكبير سلس وتفقد التفاصيل", "تكبير فائق الوضوح لقراءة فقاعات الحوار الصغيرة بسهولة", "comic_zoom"),
            ),
        ),
        FormatProfile(
            family = FormatFamily.DOCUMENT,
            extensions = listOf("DOCX", "DOC", "ODT", "RTF", "MD", "HTML", "MHTML", "TEX", "RST", "ORG", "ADOC", "TXT"),
            summaryAr = "تحويل فوري لمستندات وورد والماركداون واللاتيك إلى صفحات قراءة نظيفة مع فهرس عناوين وتصدير مباشر.",
            tools = listOf(
                FormatTool("doc_outline", "استخراج فهرس العناوين تلقائياً", "بناء شجرة تنقل سريعة من العناوين الرئيسية والفرعية داخل المستند", "doc_outline"),
                FormatTool("doc_md_render", "عرض جداول واقتباسات Markdown", "تنسيق الجداول والقوائم والملاحظات البرمجية بوضوح كامل", "doc_md"),
                FormatTool("doc_latex", "تنسيق مستندات LaTeX الأكاديمية", "تنظيف الأوامر البرمجية وإظهار هيكل البحث والعناوين والمعادلات", "doc_tex"),
                FormatTool("doc_encoding", "الكشف التلقائي لترميز النص العربي", "دعم UTF-8 وWindows-1256 وISO-8859-6 لمنع ظهور الحروف المشوّهة", "doc_enc"),
                FormatTool("doc_obsidian", "تصدير الملاحظات إلى Obsidian/Notion", "تحويل الاقتباسات والملاحظات إلى ملف Markdown قياسي بضغطة واحدة", "doc_export"),
                FormatTool("doc_wordcount", "تحليل الكلمات وزمن القراءة", "حساب عدد الكلمات والفقرات والزمن التقديري لإنهاء المستند", "doc_stats"),
                FormatTool("doc_bionic", "تطبيق القراءة البيونية وRSVP", "دعم كامل لأدوات القراءة السريعة على مستندات Word وTXT", "open_bionic"),
                FormatTool("doc_clean_html", "تنظيف صفحات الويب المحفوظة (HTML/MHTML)", "إزالة الأكواد الزائدة والإعلانات والإبقاء على نص المقال النظيف", "doc_html"),
            ),
        ),
        FormatProfile(
            family = FormatFamily.SLIDES,
            extensions = listOf("PPTX", "PPT", "ODP", "KEY"),
            summaryAr = "قراءة شرائح PowerPoint وOpenDocument بتقسيم شريحة بشريحة مع استخراج النص وملاحظات المحاضر.",
            tools = listOf(
                FormatTool("sl_nav", "تنقل منظم شريحة بشريحة", "ترقيم واضح لكل شريحة مع انتقال سريع بين الشرائح", "slides_nav"),
                FormatTool("sl_notes", "استخراج ملاحظات المحاضر", "عرض الشرح النصي المرفق أسفل كل شريحة للمذاكرة السريعة", "slides_notes"),
                FormatTool("sl_outline", "ملخص النقاط الرئيسية للعرض", "تجميع عناوين ونقاط جميع الشرائح في صفحة مراجعة واحدة", "slides_outline"),
                FormatTool("sl_search", "بحث فوري داخل كل الشرائح", "إيجاد أي مصطلح وتحديد رقم الشريحة بدقة", "slides_search"),
                FormatTool("sl_tts", "استماع صوتي لشرائح المحاضرة", "قراءة محتوى الشرائح بالصوت للمراجعة أثناء التنقل", "reader_tts"),
                FormatTool("sl_export", "تصدير ملخص العرض إلى Markdown", "حفظ نص المحاضرة كملاحظات دراسية جاهزة للمشاركة", "doc_export"),
            ),
        ),
        FormatProfile(
            family = FormatFamily.TABLES,
            extensions = listOf("XLSX", "XLS", "ODS", "CSV", "TSV"),
            summaryAr = "تصفح جداول Excel وCSV بوضوح كامل مع دعم تعدد أوراق العمل والبحث السريع وتلخيص الأعمدة.",
            tools = listOf(
                FormatTool("tb_sheets", "التنقل بين أوراق العمل المتعددة", "فصل وعرض كل ورقة (Sheet) داخل ملفات Excel وODS بعنوان واضح", "tables_sheets"),
                FormatTool("tb_headers", "تثبيت وتمييز رؤوس الأعمدة", "تنسيق صف العناوين بصرياً لسهولة قراءة البيانات الرقمية", "tables_headers"),
                FormatTool("tb_search", "البحث الفوري في الخلايا والصفوف", "العثور على أي قيمة أو اسم داخل الجداول الكبيرة", "tables_search"),
                FormatTool("tb_summary", "إحصاءات سريعة للصفوف والأعمدة", "معرفة عدد السجلات والأعمدة تلقائياً عند فتح الملف", "tables_stats"),
                FormatTool("tb_scroll", "حماية التمرير الأفقي للجداول العريضة", "منع قص الأعمدة أو تداخل النص في الجداول كثيرة الحقول", "tables_scroll"),
                FormatTool("tb_export", "نسخ ومشاركة صفوف الجدول", "استخراج أجزاء من البيانات بسهولة للنسخ أو الملاحظات", "doc_export"),
            ),
        ),
        FormatProfile(
            family = FormatFamily.CODE,
            extensions = listOf("JSON", "XML", "YAML", "TOML", "INI", "SQL", "LOG", "KT", "JAVA", "PY", "JS", "TS", "C", "CPP", "RS", "GO", "SH", "CSS"),
            summaryAr = "قارئ أكواد وبيانات مبرمجين بخط أحادي العرض، وأرقام أسطر، وتنسيق تلقائي لـ JSON وXML وتمييز سجلات الأخطاء.",
            tools = listOf(
                FormatTool("cd_mono", "وضع الخط أحادي العرض للمبرمجين", "الحفاظ الدقيق على المسافات البادئة ومحاذاة الأقواس", "code_mono"),
                FormatTool("cd_lines", "أرقام الأسطر التلقائية", "ترقيم كل سطر لسهولة تتبع الأخطاء والمراجعة البرمجية", "code_lines"),
                FormatTool("cd_pretty", "تنسيق وتجميل JSON وXML تلقائياً", "تحويل ملفات JSON المضغوطة في سطر واحد إلى شجرة مقروءة", "code_pretty"),
                FormatTool("cd_logs", "تمييز مستويات سجلات النظام (LOG)", "إبراز أسطر ERROR وWARN وINFO لتحليل السجلات بسرعة", "code_logs"),
                FormatTool("cd_jump", "القفز السريع للدوال والأقسام", "فهرسة تلقائية لتعريفات الدوال والفئات في ملفات الكود", "code_jump"),
                FormatTool("cd_copy", "نسخ الكتل البرمجية بضغطة واحدة", "تحديد ونسخ نظيف بدون تشويه تنسيق الكود", "code_copy"),
            ),
        ),
        FormatProfile(
            family = FormatFamily.SUBTITLES,
            extensions = listOf("SRT", "VTT", "ASS", "LRC"),
            summaryAr = "قراءة ملفات ترجمة الأفلام والمحاضرات كنص حواري نظيف أو مع التوقيت لتعلّم اللغات بفعالية.",
            tools = listOf(
                FormatTool("sub_clean", "وضع النص النظيف بدون توقيت", "إزالة أرقام التوقيت الزمني لتحويل الترجمة إلى قصة أو نص محاضرة سلس", "sub_clean"),
                FormatTool("sub_timeline", "عرض الحوار مع التوقيت الزمني", "قراءة كل جملة بجانب وقت ظهورها للمراجعة والترجمة", "sub_time"),
                FormatTool("sub_vocab", "التقاط المفردات لبطاقات الاستذكار", "حفظ الكلمات الجديدة من الترجمات في نظام SM-2 مباشرة", "open_srs"),
                FormatTool("sub_search", "البحث الفوري داخل الحوارات", "إيجاد أي جملة أو عبارة والوصول لتوقيتها فوراً", "reader_search"),
            ),
        ),
        FormatProfile(
            family = FormatFamily.ARCHIVE,
            extensions = listOf("ZIP", "TAR", "GZ", "7Z", "RAR", "ANY"),
            summaryAr = "فاحص شامل لأي ملف على جهازك: استخراج الكتب المضمنة داخل الأرشيفات، أو عرض نصي/بياني آمن لأي صيغة غير مألوفة.",
            tools = listOf(
                FormatTool("ar_extract", "استخراج الكتب تلقائياً من الأرشيف", "فك ضغط الكتب والمستندات داخل ZIP/TAR وفتحها مباشرة", "arch_extract"),
                FormatTool("ar_universal", "المعاين الشامل لأي صيغة (ANY)", "فتح ومعاينة أي ملف نصي أو ثنائي بدون رفض أو تعطل", "arch_any"),
                FormatTool("ar_sha256", "فحص بصمة SHA-256 وبيانات الملف", "التحقق من سلامة الملف وحجمه ونوعه الحقيقي", "open_security"),
                FormatTool("ar_convert", "تحويل فوري إلى صفحة قراءة نظيفة", "معالجة آمنة للملفات غير القياسية وعرضها بتنسيق سطور", "arch_convert"),
            ),
        ),
    )

    fun profileFor(format: BookFormat): FormatProfile {
        val fam = familyOf(format)
        return profiles.first { it.family == fam }
    }

    fun totalToolCount(): Int = profiles.sumOf { it.tools.size }
}

/** Pure JVM-testable text & data processors powering per-format specialized modes. */
object FormatProcessors {

    private val srtTimeRegex = Regex("^\\d{1,2}:\\d{2}:\\d{2}[,.]\\d{3}\\s*-->.*$")
    private val indexLineRegex = Regex("^\\d+$")
    private val assTagRegex = Regex("\\{[^}]*}")

    /** Strips SRT/VTT/ASS timing metadata to yield a clean, readable dialogue script. */
    fun stripSubtitleTimestamps(raw: String): String {
        val lines = raw.replace("\r\n", "\n").split("\n")
        val out = StringBuilder()
        for (line in lines) {
            val t = line.trim()
            if (t.isEmpty() || t.equals("WEBVTT", true) || indexLineRegex.matches(t) || srtTimeRegex.matches(t)) continue
            val clean = assTagRegex.replace(t, "").replace("<[^>]+>".toRegex(), "").trim()
            if (clean.isNotEmpty()) out.append(clean).append('\n')
        }
        return out.toString().trim()
    }

    /** Formats minified JSON into indented human-readable output using a pure-Kotlin formatter (works on Android + JVM). */
    fun prettyPrintJson(raw: String): String {
        val t = raw.trim()
        if (!t.startsWith("{") && !t.startsWith("[")) return raw
        val out = StringBuilder(t.length + 32)
        var indent = 0
        var inStr = false
        var escape = false
        for (ch in t) {
            if (escape) { out.append(ch); escape = false; continue }
            if (ch == '\\' && inStr) { out.append(ch); escape = true; continue }
            if (ch == '"') { inStr = !inStr; out.append(ch); continue }
            if (inStr) { out.append(ch); continue }
            when (ch) {
                '{', '[' -> {
                    indent++
                    out.append(ch).append('\n').append("  ".repeat(indent))
                }
                '}', ']' -> {
                    indent = (indent - 1).coerceAtLeast(0)
                    out.append('\n').append("  ".repeat(indent)).append(ch)
                }
                ',' -> out.append(ch).append('\n').append("  ".repeat(indent))
                ':' -> out.append(": ")
                ' ', '\n', '\r', '\t' -> Unit
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    data class Heading(val level: Int, val title: String, val lineNumber: Int)

    /** Extracts Markdown / plain document heading hierarchy for instant outline navigation. */
    fun extractMarkdownOutline(raw: String): List<Heading> {
        val out = mutableListOf<Heading>()
        raw.replace("\r\n", "\n").split("\n").forEachIndexed { idx, line ->
            val m = Regex("^(#{1,6})\\s+(.+)$").find(line.trim())
            if (m != null) out += Heading(m.groupValues[1].length, m.groupValues[2].trim(), idx + 1)
        }
        return out
    }

    data class TableSummary(val rowCount: Int, val colCount: Int, val headers: List<String>)

    /** Computes quick row/column summary for CSV/TSV files. */
    fun summarizeCsv(raw: String, delimiter: Char = ','): TableSummary {
        val lines = raw.replace("\r\n", "\n").split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return TableSummary(0, 0, emptyList())
        val headers = lines.first().split(delimiter).map { it.trim().trim('"') }
        return TableSummary(rowCount = (lines.size - 1).coerceAtLeast(0), colCount = headers.size, headers = headers)
    }

    data class ReadingStats(val words: Int, val estimatedMinutes: Int, val arabicRatio: Float)

    /** Computes realistic word count, estimated reading minutes (220 WPM), and Arabic script ratio. */
    fun readingStats(text: String): ReadingStats {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        var arChars = 0
        var letters = 0
        for (ch in text) {
            if (ch.isLetter()) {
                letters++
                if (ch in '\u0600'..'\u06FF') arChars++
            }
        }
        val ratio = if (letters == 0) 0f else arChars.toFloat() / letters.toFloat()
        val mins = ((words.size + 219) / 220).coerceAtLeast(if (words.isEmpty()) 0 else 1)
        return ReadingStats(words.size, mins, ratio)
    }
}
