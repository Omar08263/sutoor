package app.sutoor.reader.v2

import app.sutoor.reader.convert.EpubWriter
import app.sutoor.reader.data.BookFormat
import app.sutoor.reader.formats.UniversalFormats
import app.sutoor.reader.ui.design.AppThemes
import app.sutoor.reader.ui.design.ColorMath
import app.sutoor.reader.ui.design.ThemeFactory
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SutoorV2Test {

    @Test fun luxuryThemesPreserveOriginal24AndPassWcagAA() {
        assertEquals(24, AppThemes.all.size)
        assertEquals(12, AppThemes.luxuryV2.size)
        AppThemes.luxuryV2.forEach { spec ->
            assertNotNull("Theme ${spec.id} must be indexed", AppThemes.byIdOrNull(spec.id))
            val text = ThemeFactory.textOn(spec.bg)
            val ratio = ColorMath.contrast(text, spec.bg)
            assertTrue("Theme ${spec.id} contrast $ratio < 4.5", ratio >= 4.5)
            val accent = ThemeFactory.resolveAccent(spec, null)
            assertTrue("Theme ${spec.id} accent contrast < 3.0", ColorMath.contrast(accent, spec.card) >= 3.0)
        }
    }

    @Test fun universalFormatsRecognizes38PlusExtensions() {
        assertEquals(BookFormat.PPTX, BookFormat.of("slides.pptx"))
        assertEquals(BookFormat.XLSX, BookFormat.of("sheet.xlsx"))
        assertEquals(BookFormat.CSV, BookFormat.of("data.csv"))
        assertEquals(BookFormat.ODS, BookFormat.of("calc.ods"))
        assertEquals(BookFormat.ODP, BookFormat.of("deck.odp"))
        assertEquals(BookFormat.JSON, BookFormat.of("config.json"))
        assertEquals(BookFormat.XML, BookFormat.of("feed.opml"))
        assertEquals(BookFormat.YAML, BookFormat.of("docker.yml"))
        assertEquals(BookFormat.TEX, BookFormat.of("paper.tex"))
        assertEquals(BookFormat.ORG, BookFormat.of("notes.org"))
        assertEquals(BookFormat.SRT, BookFormat.of("movie.vtt"))
        assertEquals(BookFormat.MHTML, BookFormat.of("saved.mhtml"))
        assertEquals(BookFormat.CODE, BookFormat.of("Main.kt"))
        assertEquals(BookFormat.CODE, BookFormat.of("script.py"))
        assertEquals(BookFormat.IMG, BookFormat.of("page.webp"))
        assertTrue(BookFormat.PPTX in BookFormat.readable)
        assertTrue(BookFormat.XLSX in BookFormat.readable)
        assertTrue(BookFormat.CODE in BookFormat.readable)
    }

    @Test fun universalFormatsConvertsCsvJsonPptxAndSrtToEpub() {
        val dir = kotlin.io.path.createTempDirectory("sutoor-v2-fmt").toFile()
        try {
            val csvBook = UniversalFormats.convert(BookFormat.CSV, "Name,Score\nSutoor,100\nReader,99".toByteArray(), "sample.csv", "Sample CSV")
            val csvOut = File(dir, "csv.epub")
            EpubWriter.write(csvBook, csvOut)
            assertTrue(csvOut.exists() && csvOut.length() > 300)

            val jsonBook = UniversalFormats.convert(BookFormat.JSON, """{"app":"Sutoor","v":"2.0.0"}""".toByteArray(), "sample.json", "Sample JSON")
            val jsonOut = File(dir, "json.epub")
            EpubWriter.write(jsonBook, jsonOut)
            assertTrue(jsonOut.exists() && jsonOut.length() > 300)

            val pptxBytes = ByteArrayOutputStream().also { baos ->
                ZipOutputStream(baos).use { z ->
                    z.putNextEntry(ZipEntry("ppt/slides/slide1.xml"))
                    z.write("""<p:sld><a:p><a:t>مرحباً بكم في سطور v2.0</a:t></a:p></p:sld>""".toByteArray())
                    z.closeEntry()
                }
            }.toByteArray()
            val pptxBook = UniversalFormats.convert(BookFormat.PPTX, pptxBytes, "deck.pptx", "Deck")
            val pptxOut = File(dir, "deck.epub")
            EpubWriter.write(pptxBook, pptxOut)
            assertTrue(pptxOut.exists() && pptxOut.length() > 300)

            val srtBook = UniversalFormats.convert(BookFormat.SRT, "1\n00:00:01,000 --> 00:00:04,000\nأهلاً بكم\n".toByteArray(), "sub.srt", "Sub")
            val srtOut = File(dir, "sub.epub")
            EpubWriter.write(srtBook, srtOut)
            assertTrue(srtOut.exists() && srtOut.length() > 300)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun aes256GcmRoundTripAndTamperRejection() {
        val secret = "Sutoor-Ultra-Pass-2026!"
        val msg = "رسالة سرية مشفرة بين مستخدمي سطور 🔐"
        val ct = SecurityCrypto.encrypt(msg, secret, "aad-test")
        assertTrue(ct.startsWith("STV2:"))
        assertEquals(msg, SecurityCrypto.decrypt(ct, secret, "aad-test"))
        assertNull(SecurityCrypto.decrypt(ct, "wrong-pass", "aad-test"))
        assertNull(SecurityCrypto.decrypt(ct, secret, "wrong-aad"))
        // Flip a guaranteed payload byte inside ciphertext (not trailing base64 pad bits) -> GCM tag must reject
        val idx = ct.length - 6
        val flipped = if (ct[idx] == 'A') 'Z' else 'A'
        val tampered = ct.substring(0, idx) + flipped + ct.substring(idx + 1)
        assertNull(SecurityCrypto.decrypt(tampered, secret, "aad-test"))
        // Symmetric safety fingerprint
        assertEquals(
            SecurityCrypto.safetyFingerprint("alice@gmail.com", "bob@gmail.com"),
            SecurityCrypto.safetyFingerprint("BOB@GMAIL.COM", "ALICE@GMAIL.COM"),
        )
    }

    @Test fun geniusEnginesWorkCorrectly() {
        val bionic = BionicEngine.transform("القراءة سطور Reader")
        assertEquals(3, bionic.size)
        assertTrue(bionic[0].boldPrefix.isNotEmpty())

        val frame = RsvpEngine.frameOf("سطور.", 300)
        assertEquals("سطور.", (frame.before + frame.pivot + frame.after).replace("\u200D", ""))
        assertTrue(frame.delayMs >= 300L) // sentence pause multiplier

        val c0 = SrsCard(front = "سؤال", back = "جواب")
        val c1 = SrsEngine.review(c0, 5, now = 1_000L)
        assertEquals(1, c1.repetitions)
        assertEquals(1, c1.intervalDays)
        val c2 = SrsEngine.review(c1, 5, now = 1_000L)
        assertEquals(2, c2.repetitions)
        assertEquals(6, c2.intervalDays)

        val apa = CitationEngine.format("مقدمة ابن خلدون", "ابن خلدون", "2026", "سطور", CitationEngine.Style.APA7)
        assertTrue(apa.contains("ابن خلدون") && apa.contains("مقدمة ابن خلدون"))

        val quiz = ClozeQuizEngine.generate(listOf("القراءة تفتح للعقل آفاقاً واسعة من المعرفة والإبداع المستمر"))
        assertTrue(quiz.isNotEmpty())
        assertTrue(quiz.first().masked.contains("________"))

        assertTrue(FeatureCatalog.all.size >= 80)
    }
}
