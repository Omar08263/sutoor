package app.sutoor.reader.v4

import app.sutoor.reader.convert.WebArticleClipper
import app.sutoor.reader.reader.ReaderThemes
import app.sutoor.reader.reader.fonts.FontCategory
import app.sutoor.reader.reader.fonts.SutoorFontLibrary
import app.sutoor.reader.ui.design.AppThemes
import app.sutoor.reader.ui.design.ColorMath
import app.sutoor.reader.ui.design.ThemeFactory
import app.sutoor.reader.v2.CelebrationsCatalog700
import app.sutoor.reader.v2.SoundCue
import app.sutoor.reader.v2.SutoorSoundEngine
import org.junit.Assert.*
import org.junit.Test

/**
 * Sutoor v4.0 JVM Unit Test Suite:
 * Verifies 108+ Fonts Library + CSS parser, Safqa Luxury WCAG-AA Themes + legacy invariants,
 * 720+ Celebrations Catalog uniqueness, Procedural PCM Sound Engine, and Offline Web Article Clipper.
 */
class SutoorV4Test {

    @Test
    fun fontLibraryHasAtLeast108UniqueRealFontsAndCoversArabicAndAccessibility() {
        val fonts = SutoorFontLibrary.all
        assertTrue("Expected >= 108 fonts, got ${fonts.size}", fonts.size >= 108)
        assertEquals("Font IDs must be unique", fonts.size, fonts.map { it.id }.toSet().size)
        assertTrue(fonts.count { it.category == FontCategory.ARABIC_BOOK || it.category == FontCategory.ARABIC_MODERN || it.category == FontCategory.ARABIC_CALLIGRAPHY } >= 40)
        assertTrue(fonts.any { it.category == FontCategory.DYSLEXIA_ACCESS && it.id == "lexend" })
        assertEquals(1, SutoorFontLibrary.search("Amiri Quran").size)

        val sampleCss = "@font-face { font-family: 'Tajawal'; src: url(https://fonts.gstatic.com/s/tajawal/v9/Iura6YBj_oCad4k1nzGBC5xLhLFw.ttf) format('truetype'); }"
        assertEquals("https://fonts.gstatic.com/s/tajawal/v9/Iura6YBj_oCad4k1nzGBC5xLhLFw.ttf", SutoorFontLibrary.extractFontUrl(sampleCss))
    }

    @Test
    fun safqaLuxuryThemesPassWcagAaAndPreserveAllLegacyThemeInvariants() {
        assertEquals(24, AppThemes.all.size)
        assertEquals(12, AppThemes.luxuryV2.size)
        assertEquals(8, AppThemes.signatureV3.size)
        assertEquals(4, AppThemes.safqaV4.size)

        for (spec in AppThemes.safqaV4) {
            assertSame(spec, AppThemes.byIdOrNull(spec.id))
            val built = ThemeFactory.build(spec)
            val text = ThemeFactory.textOn(spec.bg)
            val ratio = ColorMath.contrast(text, spec.card)
            assertTrue("Safqa theme ${spec.id} contrast $ratio < 4.5", ratio >= 4.5)
            assertEquals(spec.dark, built.dark)
        }
        assertNotNull(ReaderThemes.all.firstOrNull { it.id == "safqa_gold" })
        assertNotNull(ReaderThemes.all.firstOrNull { it.id == "safqa_sand" })
    }

    @Test
    fun celebrationsCatalogHas700PlusUniqueScenariosAcrossCategories() {
        val all = CelebrationsCatalog700.all
        assertTrue("Expected >= 700 celebrations, got ${all.size}", all.size >= 700)
        assertEquals("Celebration IDs must be unique", all.size, all.map { it.id }.toSet().size)
        assertTrue(all.map { it.category }.toSet().size >= 10)
        all.forEach {
            assertTrue(it.title.isNotBlank())
            assertTrue(it.subtitle.isNotBlank())
        }
    }

    @Test
    fun proceduralSoundEngineSynthesizesNonSilentPcmBuffersForEveryCue() {
        for (cue in SoundCue.entries) {
            val pcm = SutoorSoundEngine.synthesize(cue)
            assertTrue("Cue $cue buffer too short", pcm.size >= 1000)
            val peak = pcm.maxOf { kotlin.math.abs(it.toInt()) }
            assertTrue("Cue $cue buffer is silent", peak > 500)
        }
    }

    @Test
    fun webArticleClipperExtractsUrlsAndCleansArabicAndEnglishHtml() {
        assertEquals("https://example.com/article", WebArticleClipper.extractUrl("اقرأ هذا المقال الرائع https://example.com/article، ممتاز"))
        assertNull(WebArticleClipper.extractUrl("مجرد نص عادي بدون روابط"))

        val html = """
            <html><head><title>مقال أدبي</title><script>alert(1)</script></head>
            <body><nav>القائمة</nav><article><h1>رحلة بين السطور</h1>
            <p>القراءة تفتح آفاقاً واسعة للعقل وتمنح الإنسان معرفة عميقة ومتجددة كل يوم.</p>
            </article><footer>حقوق النشر</footer></body></html>
        """.trimIndent()
        val (title, lang, body) = WebArticleClipper.parseHtml(html, "https://example.com/ar")
        assertEquals("رحلة بين السطور", title)
        assertEquals("ar", lang)
        assertTrue(body.contains("القراءة تفتح آفاقاً واسعة"))
        assertFalse(body.contains("alert(1)"))
        assertFalse(body.contains("القائمة"))
    }

    @Test
    fun googleNeuralTtsSplitsLongArabicTextCleanly() {
        val longAr = "قال إسقاط حلم إلهة الليل الدائم بصوت مريح: الخالق الأصلي هو صانع الكون وهو أيضاً مدمره. " +
            "إنه نهار وليل أيضاً، إنه نور القداسة والهاوية المنحلة، إنه اندماج كل المفاهيم والرموز المتناقضة في العالم."
        val parts = app.sutoor.reader.tts.GoogleNeuralTts.splitForCloud(longAr, maxChars = 90)
        assertTrue(parts.size >= 2)
        parts.forEach { assertTrue(it.length <= 95 && it.isNotBlank()) }
    }
}
