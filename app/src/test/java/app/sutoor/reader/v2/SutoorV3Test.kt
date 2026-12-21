package app.sutoor.reader.v2

import app.sutoor.reader.data.BookFormat
import app.sutoor.reader.reader.formats.FormatFamily
import app.sutoor.reader.reader.formats.FormatProcessors
import app.sutoor.reader.reader.formats.FormatToolkit
import app.sutoor.reader.ui.design.AppThemes
import app.sutoor.reader.ui.design.ColorMath
import app.sutoor.reader.ui.design.ThemeFactory
import org.junit.Assert.*
import org.junit.Test

class SutoorV3Test {

    @Test fun signatureV3ThemesPreserveLegacyInvariantsAndPassWcagAA() {
        assertEquals(24, AppThemes.all.size)
        assertEquals(12, AppThemes.luxuryV2.size)
        assertEquals(8, AppThemes.signatureV3.size)
        AppThemes.signatureV3.forEach { spec ->
            assertNotNull("v3 theme ${spec.id} must be indexed", AppThemes.byIdOrNull(spec.id))
            val text = ThemeFactory.textOn(spec.bg)
            val ratio = ColorMath.contrast(text, spec.bg)
            assertTrue("v3 theme ${spec.id} text contrast $ratio < 4.5", ratio >= 4.5)
            val accent = ThemeFactory.resolveAccent(spec, null)
            assertTrue("v3 theme ${spec.id} accent contrast < 3.0", ColorMath.contrast(accent, spec.card) >= 3.0)
        }
    }

    @Test fun formatToolkitCoversAllBookFormatsAndFamilies() {
        assertEquals(9, FormatToolkit.profiles.size)
        assertTrue(FormatToolkit.totalToolCount() >= 60)
        BookFormat.values().forEach { fmt ->
            val profile = FormatToolkit.profileFor(fmt)
            assertTrue("Profile ${profile.family} must expose specialized tools", profile.tools.size >= 4)
        }
        assertEquals(FormatFamily.PDF, FormatToolkit.familyOf(BookFormat.PDF))
        assertEquals(FormatFamily.EBOOK, FormatToolkit.familyOf(BookFormat.EPUB))
        assertEquals(FormatFamily.COMIC, FormatToolkit.familyOf(BookFormat.CBZ))
        assertEquals(FormatFamily.SLIDES, FormatToolkit.familyOf(BookFormat.PPTX))
        assertEquals(FormatFamily.TABLES, FormatToolkit.familyOf(BookFormat.XLSX))
        assertEquals(FormatFamily.CODE, FormatToolkit.familyOf(BookFormat.JSON))
        assertEquals(FormatFamily.SUBTITLES, FormatToolkit.familyOf(BookFormat.SRT))
    }

    @Test fun formatProcessorsHandleRealInputsCleanly() {
        val srt = "1\n00:00:01,000 --> 00:00:03,500\nمرحباً بك في سطور\n\n2\n00:00:04,000 --> 00:00:06,000\nقراءة سلسة بلا توقيت"
        val clean = FormatProcessors.stripSubtitleTimestamps(srt)
        assertFalse(clean.contains("-->"))
        assertTrue(clean.contains("مرحباً بك في سطور"))
        assertTrue(clean.contains("قراءة سلسة بلا توقيت"))

        val pretty = FormatProcessors.prettyPrintJson("""{"app":"sutoor","v":3}""")
        assertTrue(pretty.contains("\n"))
        assertTrue(pretty.contains("\"sutoor\""))

        val md = "# الفصل الأول\nنص تمهيدي\n## القسم الثاني\nتفاصيل"
        val headings = FormatProcessors.extractMarkdownOutline(md)
        assertEquals(2, headings.size)
        assertEquals(1, headings[0].level)
        assertEquals("الفصل الأول", headings[0].title)
        assertEquals(2, headings[1].level)

        val csv = FormatProcessors.summarizeCsv("Title,Author,Pages\nمقدمة ابن خلدون,ابن خلدون,640\nالبيان,الجاحظ,400")
        assertEquals(2, csv.rowCount)
        assertEquals(3, csv.colCount)
        assertEquals(listOf("Title", "Author", "Pages"), csv.headers)

        val stats = FormatProcessors.readingStats("القراءة تمنح العقل هدوءاً وعمقاً في الفهم والمعرفة")
        assertEquals(8, stats.words)
        assertEquals(1, stats.estimatedMinutes)
        assertTrue(stats.arabicRatio > 0.9f)
    }

    @Test fun featureCatalogHas150RealisticEntriesWithoutGimmickLabels() {
        assertEquals(150, FeatureCatalog.all.size)
        assertEquals(150, FeatureCatalog.all.map { it.id }.distinct().size)
        FeatureCatalog.all.forEach { entry ->
            assertFalse("No gimmicky Ultra branding in #${entry.id}", entry.title.contains("Ultra", ignoreCase = true))
            assertTrue(entry.title.isNotBlank() && entry.desc.isNotBlank())
        }
    }
}
