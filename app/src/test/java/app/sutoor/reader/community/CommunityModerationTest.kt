package app.sutoor.reader.community

import app.sutoor.reader.data.BookFormat
import app.sutoor.reader.v2.BionicEngine
import app.sutoor.reader.v2.RsvpEngine
import org.junit.Assert.*
import org.junit.Test

class CommunityModerationTest {

    @Test fun textModerationAllowsSafeArabicAndBlocksExplicitOrAbusiveText() {
        val safe1 = ContentModerationEngine.moderateText("أنهيت اليوم قراءة مقدمة ابن خلدون — كتاب رائع أنصح به الجميع.")
        assertTrue(safe1.allowed)
        assertEquals(ModerationCategory.SAFE, safe1.category)

        val badArabic = ContentModerationEngine.moderateText("فيديو سـكـس إباحي مجاني")
        assertFalse(badArabic.allowed)
        assertEquals(ModerationCategory.EXPLICIT_TEXT, badArabic.category)

        val badEnglish = ContentModerationEngine.moderateText("Check out free nudes and xxx videos")
        assertFalse(badEnglish.allowed)
        assertEquals(ModerationCategory.EXPLICIT_TEXT, badEnglish.category)

        val badHate = ContentModerationEngine.moderateText("اقتل نفسك الآن")
        assertFalse(badHate.allowed)
        assertEquals(ModerationCategory.HATE_VIOLENCE, badHate.category)

        val badScam = ContentModerationEngine.moderateText("اضغط هنا https://bit.ly/free-prize")
        assertFalse(badScam.allowed)
        assertEquals(ModerationCategory.SPAM_SCAM, badScam.category)
    }

    @Test fun visualModerationAllowsBookCoverAndBlocksHighSkinExposureAndBlockedHashes() {
        val w = 64; val h = 64
        // Safe book cover: deep petrol teal + gold accent
        val safePixels = IntArray(w * h) { i -> if (i % 10 == 0) 0xFFFFC107.toInt() else 0xFF051E25.toInt() }
        val safeRes = ContentModerationEngine.moderatePixels(safePixels, w, h)
        assertTrue("Safe teal cover should pass", safeRes.allowed)
        assertNotNull(safeRes.dHash)

        // Synthetic explicit frame: 80% exposed warm skin tone across center & full frame
        val skinColor = 0xFFE0AC69.toInt() // RGB(224, 172, 105) -> inside YCbCr + RGB/HSV skin range
        val explicitPixels = IntArray(w * h) { skinColor }
        val expRes = ContentModerationEngine.moderatePixels(explicitPixels, w, h)
        assertFalse("High-skin explicit frame must be blocked", expRes.allowed)
        assertEquals(ModerationCategory.EXPLICIT_VISUAL, expRes.category)
        assertNotNull(expRes.dHash)

        // Blocklist perceptual hash rejects immediately even for a safe image
        val hashBlocked = ContentModerationEngine.moderatePixels(safePixels, w, h, blockedHashes = setOf(safeRes.dHash!!))
        assertFalse(hashBlocked.allowed)
        assertEquals(ModerationCategory.BLOCKLIST_HASH, hashBlocked.category)
    }

    @Test fun smartBannersHas200PlusEntriesAndReaderIdIsDeterministic() {
        assertTrue("Expected >= 200 smart banners, got ${SmartBannersEngine.catalog200.size}", SmartBannersEngine.catalog200.size >= 200)
        val id1 = CommunityStore.generateReaderId("Reader@Gmail.com")
        val id2 = CommunityStore.generateReaderId("reader@gmail.com")
        assertEquals(id1, id2)
        assertTrue(id1.matches(Regex("^STR-\\d{6}$")))
    }

    @Test fun arabicBionicAndRsvpPreserveCursiveLigaturesWithZwj() {
        // "المكتبة" splits between 'ك' and 'ت' (left-joining) -> MUST insert ZWJ
        val joining = BionicEngine.splitWord("المكتبة")
        assertTrue("Expected ZWJ for Arabic cursive joining", joining.boldPrefix.endsWith("\u200D"))
        assertTrue("Expected ZWJ on tail for Arabic cursive joining", joining.rest.startsWith("\u200D"))
        assertEquals("المكتبة", (joining.boldPrefix + joining.rest).replace("\u200D", ""))

        // "القراءة" splits after 'ر' (non-left-joining) -> must NOT insert stray ZWJ
        val nonJoining = BionicEngine.splitWord("القراءة")
        assertFalse("Must not insert ZWJ after non-joining letter ر", nonJoining.boldPrefix.endsWith("\u200D"))
        assertEquals("القراءة", nonJoining.boldPrefix + nonJoining.rest)

        val frame = RsvpEngine.frameOf("المكتبة", 300)
        assertEquals("المكتبة", (frame.before + frame.pivot + frame.after).replace("\u200D", ""))
    }

    @Test fun universalFormatsIncludesAnyFallbackAnd60PlusExtensions() {
        assertTrue(BookFormat.ANY in BookFormat.readable)
        assertEquals(BookFormat.CODE, BookFormat.of("schema.graphql"))
        assertEquals(BookFormat.TEX, BookFormat.of("refs.bib"))
        assertEquals(BookFormat.SRT, BookFormat.of("song.lrc"))
        assertEquals(BookFormat.MHTML, BookFormat.of("invite.ics"))
        assertEquals(BookFormat.IMG, BookFormat.of("photo.avif"))
    }
}
