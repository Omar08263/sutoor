package app.sutoor.reader.v2

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.concurrent.thread
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Sutoor v2.0 Ultra — 20 Genius Super-Features & 80+ Feature Catalog Engine.
 * All core algorithms are pure JVM-testable Kotlin with zero external bloat.
 */

// ------------------------------------------------------------------ #1 Bionic Fast-Anchor Reading Engine (Arabic-shaping safe + Latin)
object BionicEngine {
    data class WordPart(val boldPrefix: String, val rest: String)

    // Arabic letters that do NOT connect to the following letter (right-joining only)
    private val arabicNonLeftJoining = setOf('ا', 'أ', 'إ', 'آ', 'د', 'ذ', 'ر', 'ز', 'و', 'ؤ', 'ة', 'ى', 'ء')
    private fun isArabicLetter(ch: Char): Boolean = ch in '\u0621'..'\u064A'

    fun splitWord(word: String, ratio: Float = 0.45f): WordPart {
        if (word.length <= 1) return WordPart(word, "")
        val cut = ceil(word.length * ratio.coerceIn(0.25f, 0.7f)).toInt().coerceIn(1, word.length)
        var head = word.substring(0, cut)
        var tail = word.substring(cut)
        // Preserve cursive ligatures in Arabic by adding ZWJ (\u200D) across SpanStyle boundary when letters join
        if (head.isNotEmpty() && tail.isNotEmpty()) {
            val lastHead = head.lastOrNull { isArabicLetter(it) }
            val firstTail = tail.firstOrNull { isArabicLetter(it) }
            if (lastHead != null && firstTail != null && lastHead !in arabicNonLeftJoining) {
                head += "\u200D"
                tail = "\u200D$tail"
            }
        }
        return WordPart(head, tail)
    }

    fun transform(text: String, ratio: Float = 0.45f): List<WordPart> =
        text.split(Regex("\\s+")).filter { it.isNotEmpty() }.map { splitWord(it, ratio) }
}

// ------------------------------------------------------------------ #2 RSVP Speed-Reading Theater (150–900 WPM + Arabic-safe ORP)
object RsvpEngine {
    data class Frame(val before: String, val pivot: String, val after: String, val delayMs: Long)

    private val arabicNonLeftJoining = setOf('ا', 'أ', 'إ', 'آ', 'د', 'ذ', 'ر', 'ز', 'و', 'ؤ', 'ة', 'ى', 'ء')
    private fun isArabicLetter(ch: Char): Boolean = ch in '\u0621'..'\u064A'

    fun pivotIndex(word: String): Int = when (word.length) {
        0, 1 -> 0
        in 2..5 -> 1
        in 6..9 -> 2
        in 10..13 -> 3
        else -> 4
    }.coerceAtMost((word.length - 1).coerceAtLeast(0))

    fun frameOf(word: String, wpm: Int): Frame {
        val clean = word.trim()
        val baseMs = (60_000L / wpm.coerceIn(120, 1000))
        val extra = when {
            clean.endsWith('.') || clean.endsWith('؟') || clean.endsWith('!') || clean.endsWith('؛') -> (baseMs * 1.8).toLong()
            clean.endsWith(',') || clean.endsWith('،') -> (baseMs * 1.35).toLong()
            clean.length >= 10 -> (baseMs * 1.2).toLong()
            else -> baseMs
        }
        if (clean.isEmpty()) return Frame("", "", "", baseMs)
        val idx = pivotIndex(clean)
        var before = clean.substring(0, idx)
        var pivot = clean.substring(idx, idx + 1)
        var after = clean.substring(idx + 1)
        // Preserve cursive Arabic joining across the red ORP pivot span
        val pChar = pivot.first()
        if (isArabicLetter(pChar)) {
            val prevLetter = before.lastOrNull { isArabicLetter(it) }
            if (prevLetter != null && prevLetter !in arabicNonLeftJoining) {
                before += "\u200D"
                pivot = "\u200D$pivot"
            }
            val nextLetter = after.firstOrNull { isArabicLetter(it) }
            if (nextLetter != null && pChar !in arabicNonLeftJoining) {
                pivot += "\u200D"
                after = "\u200D$after"
            }
        }
        return Frame(before, pivot, after, extra)
    }

    fun tokenize(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotBlank() }
}

// ------------------------------------------------------------------ #3 Spaced Repetition Flashcards (SM-2 SRS)
data class SrsCard(
    val id: String = UUID.randomUUID().toString(),
    val front: String,
    val back: String,
    val bookTitle: String = "",
    val repetitions: Int = 0,
    val intervalDays: Int = 1,
    val easeFactor: Double = 2.5,
    val dueAt: Long = System.currentTimeMillis(),
)

object SrsEngine {
    private const val PREFS = "sutoor_srs_v2"
    private const val KEY_CARDS = "cards_json"

    /** Standard SuperMemo SM-2 algorithm (quality 0..5). */
    fun review(card: SrsCard, quality: Int, now: Long = System.currentTimeMillis()): SrsCard {
        val q = quality.coerceIn(0, 5)
        val newEf = max(1.3, card.easeFactor + (0.1 - (5 - q) * (0.08 + (5 - q) * 0.02)))
        val (reps, interval) = if (q < 3) {
            0 to 1
        } else {
            val nextReps = card.repetitions + 1
            val nextInt = when (nextReps) {
                1 -> 1
                2 -> 6
                else -> (card.intervalDays * newEf).roundToInt().coerceAtLeast(1)
            }
            nextReps to nextInt
        }
        return card.copy(
            repetitions = reps,
            intervalDays = interval,
            easeFactor = newEf,
            dueAt = now + interval * 86_400_000L,
        )
    }

    fun load(ctx: Context): List<SrsCard> {
        val raw = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CARDS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { o ->
                SrsCard(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    front = o.optString("front"),
                    back = o.optString("back"),
                    bookTitle = o.optString("book"),
                    repetitions = o.optInt("reps", 0),
                    intervalDays = o.optInt("int", 1),
                    easeFactor = o.optDouble("ef", 2.5),
                    dueAt = o.optLong("due", System.currentTimeMillis()),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun save(ctx: Context, cards: List<SrsCard>) {
        val arr = JSONArray()
        cards.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("front", c.front)
                    .put("back", c.back)
                    .put("book", c.bookTitle)
                    .put("reps", c.repetitions)
                    .put("int", c.intervalDays)
                    .put("ef", c.easeFactor)
                    .put("due", c.dueAt),
            )
        }
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_CARDS, arr.toString()).apply()
    }
}

// ------------------------------------------------------------------ #4 Academic Citation Generator (6 Formats)
object CitationEngine {
    enum class Style(val label: String) {
        APA7("APA 7"),
        MLA9("MLA 9"),
        CHICAGO("Chicago"),
        IEEE("IEEE"),
        BIBTEX("BibTeX"),
        ARABIC("توثيق عربي"),
    }

    fun format(title: String, author: String?, year: String = "2026", publisher: String = "سطور", style: Style): String {
        val a = author?.trim().takeIf { !it.isNullOrBlank() } ?: "مؤلف غير محدد"
        val t = title.trim().ifBlank { "بدون عنوان" }
        val key = (a.filter { it.isLetterOrDigit() }.take(8).ifBlank { "book" } + year).lowercase()
        return when (style) {
            Style.APA7 -> "$a ($year). $t. $publisher."
            Style.MLA9 -> "$a. $t. $publisher, $year."
            Style.CHICAGO -> "$a. $t. $publisher, $year."
            Style.IEEE -> "[1] $a, $t. $publisher, $year."
            Style.BIBTEX -> "@book{$key,\n  author = {$a},\n  title = {$t},\n  publisher = {$publisher},\n  year = {$year}\n}"
            Style.ARABIC -> "$a، «$t»، $publisher، $year."
        }
    }
}

// ------------------------------------------------------------------ #5 Concept / Character Map & No-Spoiler Recap
object ConceptExtractor {
    private val stopWords = setOf(
        "the", "and", "for", "that", "this", "with", "from", "have", "were", "they", "their", "about", "there", "which",
        "في", "من", "على", "إلى", "عن", "مع", "هذا", "هذه", "التي", "الذي", "كان", "كانت", "ليس", "لكن", "حتى", "بين", "عند", "كل", "بعد", "قبل", "أو", "ثم",
    )

    fun topConcepts(text: String, limit: Int = 10): List<Pair<String, Int>> {
        val counts = HashMap<String, Int>()
        Regex("[\\p{L}]{3,}").findAll(text).forEach { m ->
            val w = m.value.trim()
            val norm = w.lowercase()
            if (norm !in stopWords && w.length >= 3) {
                counts[w] = (counts[w] ?: 0) + 1
            }
        }
        return counts.entries.sortedByDescending { it.value }.take(limit).map { it.key to it.value }
    }

    /** Generates a concise, strictly spoiler-free recap from already-read quotes and progress. */
    fun noSpoilerRecap(bookTitle: String, progression: Double, quotes: List<String>): String {
        val pct = (progression * 100).roundToInt().coerceIn(0, 100)
        val sb = StringBuilder()
        sb.append("📍 وصلت إلى ").append(pct).append("% من «").append(bookTitle).append("».\n")
        val safeQuotes = quotes.filter { it.isNotBlank() }.takeLast(3)
        if (safeQuotes.isNotEmpty()) {
            sb.append("\nأبرز ما توقّفت عنده حتى الآن (بدون أي حرق للأحداث القادمة):\n")
            safeQuotes.forEachIndexed { idx, q ->
                sb.append("${idx + 1}. «${q.trim().take(120)}»\n")
            }
        } else {
            sb.append("\nأضف اقتباساً أو ملاحظة أثناء القراءة ليُنشئ لك «أين كنت؟» ملخصاً ذكياً فور عودتك للكتاب.")
        }
        return sb.toString()
    }
}

// ------------------------------------------------------------------ #6 Instant Cloze Study Quiz Generator
object ClozeQuizEngine {
    data class QuizQuestion(val masked: String, val answer: String, val options: List<String>)

    fun generate(quotes: List<String>): List<QuizQuestion> {
        val valid = quotes.map { it.trim() }.filter { it.length >= 24 }
        val poolWords = valid.flatMap { Regex("[\\p{L}]{4,}").findAll(it).map { m -> m.value }.toList() }.distinct()
        return valid.take(8).mapNotNull { q ->
            val words = Regex("[\\p{L}]{4,}").findAll(q).map { it.value }.toList()
            val target = words.maxByOrNull { it.length } ?: return@mapNotNull null
            val masked = q.replaceFirst(target, "________")
            val distractors = poolWords.filter { it != target }.shuffled().take(3)
            val fallback = listOf("المعرفة", "السطور", "الحكمة", "التأمل").filter { it != target }
            val opts = (listOf(target) + (distractors + fallback).distinct().take(3)).shuffled()
            QuizQuestion(masked, target, opts)
        }
    }
}

// ------------------------------------------------------------------ #7 Book Time Capsule (Unlocks at 100% Completion)
object TimeCapsuleStore {
    private const val PREFS = "sutoor_capsules_v2"

    fun seal(ctx: Context, bookId: Long, note: String) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("cap_$bookId", note.trim()).apply()
    }

    fun peekSealed(ctx: Context, bookId: Long): Boolean =
        !ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("cap_$bookId", null).isNullOrBlank()

    fun unlockIfPresent(ctx: Context, bookId: Long): String? {
        val sp = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val note = sp.getString("cap_$bookId", null)?.takeIf { it.isNotBlank() } ?: return null
        sp.edit().remove("cap_$bookId").apply()
        return note
    }
}

// ------------------------------------------------------------------ #8 Reading DNA & Finish Predictor
object ReadingDnaEngine {
    data class DnaProfile(
        val archetype: String,
        val wpmEstimate: Int,
        val remainingHours: Double,
        val avgCompletionPct: Int,
    )

    fun analyze(totalBooks: Int, finishedBooks: Int, avgProgress: Double, wpm: Int = 220): DnaProfile {
        val archetype = when {
            finishedBooks >= 20 -> "الحكيم الموسوعي 👑"
            finishedBooks >= 5 -> "الغوّاص العميق 🧭"
            totalBooks >= 15 -> "جامع الكنوز 📚"
            else -> "المستكشف الشغوف ✨"
        }
        val remRatio = (1.0 - avgProgress.coerceIn(0.0, 1.0))
        val estimatedWordsLeft = remRatio * 65_000.0
        val hours = (estimatedWordsLeft / max(100, wpm) / 60.0)
        return DnaProfile(archetype, wpm, (hours * 10).roundToInt() / 10.0, (avgProgress * 100).roundToInt())
    }
}

// ------------------------------------------------------------------ #9 Real Procedural Multi-Layer Ambient Sound Mixer (AudioTrack)
object AmbientMixerEngine {
    data class MixState(
        val playing: Boolean = false,
        val rain: Float = 0.55f,
        val brown: Float = 0.35f,
        val wind: Float = 0.20f,
        val cafe: Float = 0.0f,
    )

    private val _state = MutableStateFlow(MixState())
    val state: StateFlow<MixState> = _state
    @Volatile private var running = false
    private var audioThread: Thread? = null

    fun update(transform: (MixState) -> MixState) {
        _state.value = transform(_state.value)
    }

    fun toggle() {
        if (_state.value.playing) stop() else start()
    }

    fun start() {
        if (running) return
        running = true
        _state.value = _state.value.copy(playing = true)
        audioThread = thread(isDaemon = true, name = "sutoor-ambient-mixer") {
            val sr = 22050
            val minBuf = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(4096)
            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(sr).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull() ?: run {
                running = false
                _state.value = _state.value.copy(playing = false)
                return@thread
            }

            try {
                track.play()
                val buf = ShortArray(1024)
                var brownAcc = 0f
                var windAcc = 0f
                var phase = 0.0
                val rng = Random(System.nanoTime())
                while (running) {
                    val s = _state.value
                    for (i in buf.indices) {
                        val white = rng.nextFloat() * 2f - 1f
                        brownAcc = ((brownAcc + 0.03f * white) / 1.03f).coerceIn(-1f, 1f)
                        val rainSample = white * (0.35f + 0.25f * sin(phase * 0.002).toFloat())
                        windAcc = windAcc * 0.992f + white * 0.008f
                        val windMod = (0.5f + 0.5f * sin(phase * 0.00045).toFloat()) * windAcc * 4.5f
                        val cafeHum = sin(phase * 0.035).toFloat() * 0.15f + brownAcc * 0.5f
                        val mixed = (rainSample * s.rain * 0.25f + brownAcc * s.brown * 0.65f + windMod * s.wind * 0.55f + cafeHum * s.cafe * 0.35f)
                            .coerceIn(-0.95f, 0.95f)
                        buf[i] = (mixed * 18000f).toInt().toShort()
                        phase += 1.0
                    }
                    track.write(buf, 0, buf.size)
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
                running = false
                _state.value = _state.value.copy(playing = false)
            }
        }
    }

    fun stop() {
        running = false
        _state.value = _state.value.copy(playing = false)
        audioThread = null
    }
}

// ------------------------------------------------------------------ #10 150+ Features & Upgrades Master Catalog
data class FeatureEntry(val id: Int, val category: String, val title: String, val desc: String, val tabTarget: Int = 0)

object FeatureCatalog {
    val all: List<FeatureEntry> = listOf(
        // 1..18: PDF Pro Engine & Zero-Blank Rendering
        FeatureEntry(1, "PDF", "طابور الأولوية الفوري لـ PDF", "يرسم معاينة الصفحة المرئية خلال 15 مللي ثانية قبل أي تحميل مسبق لمنع الشاشة البيضاء تماماً", 1),
        FeatureEntry(2, "PDF", "تخطيط فوري لملفات PDF الضخمة (500+ صفحة)", "قياس كسول لأبعاد الصفحات دون حجب الخيط الرئيسي عند فتح الكتب الطويلة", 1),
        FeatureEntry(3, "PDF", "ثبات الذاكرة عند إظهار وإخفاء الأشرطة", "الاحتفاظ بذاكرة الصفحات المرسومة عند تغيير ارتفاع الشاشة بدون وميض أو إعادة رسم", 1),
        FeatureEntry(4, "PDF", "ضغط ذكي للذاكرة عبر RGB_565", "خفض استهلاك الذاكرة بنسبة 50% لمضاعفة الصفحات المخزنة مسبقاً وسلاسة التمرير", 1),
        FeatureEntry(5, "PDF", "قص الهوامش البيضاء التلقائي (Smart Crop)", "اكتشاف حدود النص وحذف الفراغات الجانبية تلقائياً لتكبير الخط", 1),
        FeatureEntry(6, "PDF", "تقسيم الصفحات المزدوجة (RTL/LTR)", "تحويل الصفحات المصورة المزدوجة إلى صفحات مفردة بالترتيب العربي أو اللاتيني", 1),
        FeatureEntry(7, "PDF", "عرض صفحتين متقابلتين للتابلت", "وضع الكتاب المفتوح بالوضع الأفقي مع فصل صفحة الغلاف تلقائياً", 1),
        FeatureEntry(8, "PDF", "تثبيت التكبير والموضع (Zoom Lock)", "الاحتفاظ بنفس مستوى التكبير والمحاذاة عند تقليب الصفحات", 1),
        FeatureEntry(9, "PDF", "إعادة رسم التفاصيل 1:1 عند التكبير العميق", "عرض نصوص حادة بدقة الشاشة الكاملة عند التكبير فوق 150%", 1),
        FeatureEntry(10, "PDF", "التعرف الضوئي على النص OCR بلا إنترنت", "استخراج النص العربي والإنجليزي من ملفات PDF المصوّرة عبر محرك Tesseract", 1),
        FeatureEntry(11, "PDF", "تحسين الصفحات الممسوحة ضوئياً", "تصحيح الميلان وتصفية الخلفية الرمادية وتعزيز تباين الحبر", 1),
        FeatureEntry(12, "PDF", "القلم الحر والتدوين اليدوي على الصفحات", "رسم وملاحظات محفوظة بدقة لكل صفحة بألوان وسماكات قابلة للتخصيص", 1),
        FeatureEntry(13, "PDF", "وضع إعادة التدفق النصي لملفات PDF", "قراءة نص PDF كفقرات مرنة بحجم خط قابل للتكبير للشاشات الصغيرة", 1),
        FeatureEntry(14, "PDF", "الوضع الليلي والسيبيا الذكي لـ PDF", "ثيمات ألوان مريحة للعين دون تشويه وضوح السطور", 1),
        FeatureEntry(15, "PDF", "تحديد النص والتظليل المتعدد الأنماط", "تظليل، تسطير، خط متموج، وشطب مع حفظ فوري للمقتبسات", 1),
        FeatureEntry(16, "PDF", "استخراج الروابط الداخلية والخارجية", "فتح الروابط والفهارس الداخلية في ملفات PDF بلمسة واحدة", 1),
        FeatureEntry(17, "PDF", "فتح ملفات PDF المحمية بكلمة مرور", "معالجة آمنة للكتب المشفرة مع تصفح فهرس الفصول والبحث", 1),
        FeatureEntry(18, "PDF", "مؤشر ترقيم واضح أثناء التمرير السريع", "عرض رقم الصفحة بدلاً من المساحات الفارغة عند القفز مئات الصفحات", 1),

        // 19..36: Specialized Per-Format Toolkits (65+ Extensions)
        FeatureEntry(19, "الصيغ", "محرك EPUB 2 & EPUB 3 الكامل", "عرض أصيل عبر Readium مع دعم RTL العربي والخطوط والتنسيقات", 1),
        FeatureEntry(20, "الصيغ", "دعم كتب Kindle (MOBI / AZW / AZW3 / KFX / PRC)", "فتح مباشر للكتب دون الحاجة لتحويل خارجي", 1),
        FeatureEntry(21, "الصيغ", "دعم FB2 وFB3 مع الحواشي والصور", "قراءة كاملة لكتب FictionBook المضغوطة وغير المضغوطة", 1),
        FeatureEntry(22, "الصيغ", "استوديو المانجا والكوميكس (CBZ / CBR / CB7)", "اتجاه مانجا يمين-ليسار، وضع الويبتون الطولي، ودمج الصفحات العريضة", 1),
        FeatureEntry(23, "الصيغ", "عارض الصور المستقلة (PNG/JPG/WEBP/AVIF/HEIC/TIFF)", "فتح الصور عالية الدقة داخل القارئ مع التكبير والتحسين", 1),
        FeatureEntry(24, "الصيغ", "محول مستندات Word (DOCX & DOC)", "تحويل فوري لمستندات وورد إلى صفحات قراءة منظمة بعناوينها", 1),
        FeatureEntry(25, "الصيغ", "مستندات المكتب الحر (ODT / ODS / ODP)", "دعم كامل لصيغ LibreOffice وOpenDocument", 1),
        FeatureEntry(26, "الصيغ", "استوديو العروض التقديمية (PPTX & PPSX)", "تصفح شريحة بشريحة مع استخراج النص وملاحظات المحاضر والبحث", 1),
        FeatureEntry(27, "الصيغ", "استوديو الجداول والبيانات (XLSX & XLSM)", "عرض متعدد الأوراق مع تثبيت رؤوس الأعمدة وتلخيص البيانات", 1),
        FeatureEntry(28, "الصيغ", "محلل جداول CSV & TSV الذكي", "تحويل فوري للجداول النصية مع إحصاء الصفوف والأعمدة", 1),
        FeatureEntry(29, "الصيغ", "قارئ Markdown وMDX الاحترافي", "عرض الجداول، القوائم، الاقتباسات، واستخراج فهرس العناوين تلقائياً", 1),
        FeatureEntry(30, "الصيغ", "قارئ LaTeX والأوراق البحثية (TEX / BIB / RIS)", "تنظيف الأوامر وإبراز هيكل البحث والمراجع العلمية", 1),
        FeatureEntry(31, "الصيغ", "قارئ صفحات الويب والرسائل (HTML / MHTML / EML)", "تنظيف الصفحات المحفوظة وعرضها بنمط القراءة الهادئ", 1),
        FeatureEntry(32, "الصيغ", "قارئ RTF وCHM وOrg-mode وRST وAsciiDoc", "دعم ملفات المساعدة والتوثيق وملاحظات الباحثين", 1),
        FeatureEntry(33, "الصيغ", "استوديو الأكواد لـ 25+ لغة برمجة", "خط أحادي العرض وترقيم أسطر لـ Kotlin وPython وJS/TS وC/C++ وRust وGo وSQL", 1),
        FeatureEntry(34, "الصيغ", "مُنسّق JSON وXML وYAML وTOML التلقائي", "تجميل تلقائي لملفات الإعدادات والبيانات المضغوطة", 1),
        FeatureEntry(35, "الصيغ", "محول ملفات الترجمة (SRT / VTT / ASS / LRC)", "قراءة الحوار بالتوقيت أو كنص قصصي نظيف بدون توقيت لتعلّم اللغات", 1),
        FeatureEntry(36, "الصيغ", "فاحص الأرشيفات والمعاين الشامل (ANY)", "استخراج الكتب من ZIP/7Z ومعاينة آمنة لأي صيغة غير معروفة", 1),

        // 37..58: Advanced Reading, Study & Arabic Excellence
        FeatureEntry(37, "القراءة", "القراءة البيونية العربية المتصلة (ZWJ)", "إبراز بداية الكلمات دون تقطيع اتصال الحروف العربية مطلقاً", 0),
        FeatureEntry(38, "القراءة", "مسرح القراءة السريعة (RSVP)", "قراءة متسلسلة من 200 إلى 900 كلمة/دقيقة مع نقطة ارتكاز بصرية وتوقف تلقائي عند الفواصل", 0),
        FeatureEntry(39, "القراءة", "بطاقات الاستذكار المتباعد SM-2", "تحويل اقتباساتك إلى جدول مراجعة علمي طويل المدى", 0),
        FeatureEntry(40, "القراءة", "مولّد اختبارات الفهم التلقائي", "إنشاء أسئلة إكمال فراغ من اقتباساتك لمراجعة سريعة قبل الامتحان", 0),
        FeatureEntry(41, "القراءة", "مولّد الاستشهاد الأكاديمي", "توليد مراجع جاهزة بصيغ APA 7 وMLA 9 وChicago وIEEE وBibTeX والعربية", 0),
        FeatureEntry(42, "القراءة", "ملخص أين كنت؟ بدون حرق", "استرجاع سريع لآخر اقتباساتك وموضعك عند العودة لكتاب قديم", 0),
        FeatureEntry(43, "القراءة", "خريطة الشخصيات والمصطلحات", "استخراج تلقائي لأكثر الأسماء والمفاهيم تردداً داخل كتابك", 0),
        FeatureEntry(44, "القراءة", "كبسولة الزمن للكتاب", "تدوين رسالة لنفسك تُفتح تلقائياً لحظة إتمامك للكتاب", 0),
        FeatureEntry(45, "القراءة", "مازج الأصوات المحيطية بدون إنترنت", "توليد فوري لأصوات المطر والضوضاء البنية والنسيم والمقهى للتركيز", 0),
        FeatureEntry(46, "القراءة", "استوديو بطاقات الاقتباس", "مشاركة اقتباساتك المفضلة بتصميم مرتب ونظيف", 0),
        FeatureEntry(47, "القراءة", "البحث الجذري العربي الذكي", "البحث بتجاهل التشكيل وتوحيد الألف والهمزات والتاء المربوطة", 0),
        FeatureEntry(48, "القراءة", "التحليل الصرفي العربي المدمج", "تسهيل إيجاد جذور الكلمات والمشتقات أثناء الدراسة", 0),
        FeatureEntry(49, "القراءة", "وضع المصحف الشريف المحترم", "تنسيق نظيف يحترم التشكيل والآيات مع تنقل سريع بالسور", 0),
        FeatureEntry(50, "القراءة", "القراءة الصوتية TTS في الخلفية", "استماع مستمر مع التحكم بالسرعة والنبرة ومؤقت النوم", 0),
        FeatureEntry(51, "القراءة", "مشغل الكتب الصوتية MP3/M4B", "تشغيل كامل مع حفظ آخر ثانية وتصفح الفصول", 0),
        FeatureEntry(52, "القراءة", "تذكير صحة العين 20-20-20", "تنبيه لطيف لإراحة العين كل 20 دقيقة أثناء جلسات القراءة الطويلة", 0),
        FeatureEntry(53, "القراءة", "التمرير التلقائي الانسيابي", "تحريك تلقائي للصفحة بسرعة قابلة للتعديل مع إيقاف فوري باللمس", 0),
        FeatureEntry(54, "القراءة", "مسطرة التركيز البصرية", "شريط هادئ يبرز السطر الحالي لتقليل التشتيت", 0),
        FeatureEntry(55, "القراءة", "التقليب بأزرار الصوت والبلوتوث", "دعم أزرار الصوت ولوحة المفاتيح وأجهزة التقليب عن بُعد", 0),
        FeatureEntry(56, "القراءة", "ضبط السطوع بالسحب الجانبي", "تعتيم إضافي للقراءة الليلية يتجاوز الحد الأدنى للنظام", 0),
        FeatureEntry(57, "القراءة", "سجل الصفحات والقفز العكسي", "الرجوع لأي صفحة قفزت منها عبر الفهرس أو الروابط", 0),
        FeatureEntry(58, "القراءة", "تخصيص تنسيق مستقل لكل كتاب", "حفظ الخط والهوامش وتباعد الأسطر لكل كتاب على حدة", 0),

        // 59..78: Live Online Community & Real Cloudflare Sync
        FeatureEntry(59, "المجتمع", "سيرفر Cloudflare Workers مباشر وحقيقي", "اتصال مباشر بقاعدة بيانات SQLite Durable Object حقيقية على sutoor-control.sutoor.workers.dev", 1),
        FeatureEntry(60, "المجتمع", "تسجيل دخول حقيقي بحساب Google أو البريد", "شاشة دخول واقعية مقسّمة مع التحقق وتوليد جلسة آمنة من الخادم", 1),
        FeatureEntry(61, "المجتمع", "نظام معرّف قارئ فريد لكل عضو (STR-XXXXXX)", "هوية دائمة يسهل مشاركتها ونسخها لإضافة الأصدقاء فوراً", 1),
        FeatureEntry(62, "المجتمع", "مزامنة فورية شاملة في طلب واحد (/v1/community/sync)", "تحديث المتصلين والأصدقاء والغرف والحالات والرسائل والإشعارات بلحظة", 1),
        FeatureEntry(63, "المجتمع", "حالة الاتصال المباشرة (Presence Heartbeat)", "معرفة الأصدقاء المتصلين فعلياً والكتاب الذي يقرؤونه حالياً بدون بيانات وهمية", 1),
        FeatureEntry(64, "المجتمع", "دليل القرّاء الحقيقي والبحث بالمعرّف", "إيجاد الأعضاء المسجلين فعلياً بالاسم أو STR-ID مع إخفاء البريد للخصوصية", 1),
        FeatureEntry(65, "المجتمع", "نظام طلبات الصداقة الكامل (إرسال/قبول/رفض)", "إدارة الأصدقاء بشكل متزامن مع إشعار فوري للطرف الآخر", 1),
        FeatureEntry(66, "المجتمع", "محادثات مباشرة مشفّرة بالكامل (AES-256-GCM)", "تشفير من طرف إلى طرف بحيث لا يمكن لأي جهة قراءة محادثاتكم", 1),
        FeatureEntry(67, "المجتمع", "إرسال الكتب عبر الخادم مباشرة إلى مكتبة صديقك", "مشاركة كتاب فعلي يظهر لدى صديقك مع زر تحميل مباشر لمكتبته", 1),
        FeatureEntry(68, "المجتمع", "إرسال الصور والفيديوهات المفحوصة تلقائياً", "مشاركة وسائط آمنة بعد اجتيازها محرك الرقابة المحلي دون إنترنت", 1),
        FeatureEntry(69, "المجتمع", "غرف نقاش موضوعية حية ومستمرة", "4 غرف رسمية + إمكانية إنشاء غرف نقاش جديدة محفوظة على الخادم", 1),
        FeatureEntry(70, "المجتمع", "الحالات اليومية (24 ساعة) بنص وصورة", "مشاركة أفكارك القرائية اليومية واختفاؤها تلقائياً بعد 24 ساعة", 1),
        FeatureEntry(71, "المجتمع", "ملف شخصي مخصص (صورة شخصية + غلاف خلفية + نبذة)", "تخصيص كامل لهويتك القرائية وشارات الامتياز", 1),
        FeatureEntry(72, "المجتمع", "مركز الإشعارات الذكية المتزامن", "تنبيهات فورية للرسائل وطلبات الصداقة والكتب المشتركة وإشعارات الإدارة", 1),
        FeatureEntry(73, "المجتمع", "ميثاق مجتمع سطور الإلزامي قبل الدخول", "موافقة صريحة على القوانين الصارمة قبل تفعيل أي ميزة أونلاين", 1),
        FeatureEntry(74, "المجتمع", "مشاركة رابط/كود معرّفك بلمسة واحدة", "دعوة أصدقائك الحقيقيين بسهولة دون حسابات تجريبية مزيفة", 1),
        FeatureEntry(75, "المجتمع", "حظر وإبلاغ فوري عن أي مستخدم مخالف", "إخفاء فوري للمستخدم وإرسال بلاغ موثّق إلى لوحة سطور", 1),
        FeatureEntry(76, "المجتمع", "بوابة إلزامية لتسجيل الدخول للميزات السحابية", "حماية كاملة للخصوصية بحيث تعمل القراءة المحلية بلا حساب والمجتمع بحساب موثق", 1),
        FeatureEntry(77, "المجتمع", "تخزين محلي مؤقت للمحادثات والغرف", "تصفح محادثاتك السابقة بسلاسة حتى عند انقطاع الإنترنت", 1),
        FeatureEntry(78, "المجتمع", "شارات الامتياز للمستخدمين الموثّقين", "تمييز حسابات Google الموثّقة والقرّاء النشطين", 1),

        // 79..96: Offline Content Moderation AI & Security Fortress
        FeatureEntry(79, "الأمان", "محرك رقابة بصرية محلي بدون إنترنت للصور", "تحليل YCbCr + HSV + تتبع المناطق المتصلة (BFS) لمنع أي صورة غير لائقة فورياً", 2),
        FeatureEntry(80, "الأمان", "فحص الفيديو متعدد الإطارات (5 إطارات) بلا إنترنت", "استخراج وفحص إطارات الفيديو تلقائياً قبل السماح برفعه أو إرساله", 2),
        FeatureEntry(81, "الأمان", "قائمة الحظر بالبصمة البصرية dHash 64-bit", "تذكر وحظر أي وسائط مخالفة فوراً حتى لو أُعيد ضغطها أو تغيير حجمها", 2),
        FeatureEntry(82, "الأمان", "مرشّح نصوص عربي وإنجليزي صارم ضد التجاوزات", "تطبيع ذكي للنص العربي يكتشف التحايل بالتشكيل أو الرموز لمنع الشتائم والتحرش والاحتيال", 2),
        FeatureEntry(83, "الأمان", "سُلّم العقوبات التصاعدي التلقائي (3 مخالفات)", "تحذير أول → كتم 24 ساعة → حظر تلقائي فوري مع إبلاغ الخادم", 2),
        FeatureEntry(84, "الأمان", "تشفير AES-256-GCM مع PBKDF2-SHA256", "تشفير معتمد ومختبر يرفض أي تلاعب ولو ببت واحد في الرسالة", 2),
        FeatureEntry(85, "الأمان", "بصمة التحقق الأمني المتماثلة للمحادثات", "التأكد من سلامة التشفير بين طرفي المحادثة", 2),
        FeatureEntry(86, "الأمان", "درع حماية الشاشة القابل للتخصيص (FLAG_SECURE)", "منع لقطات وتسجيل الشاشة عند تفعيله من الإعدادات الأمنية", 2),
        FeatureEntry(87, "الأمان", "فحص سلامة الجهاز وكشف التلاعب (Root/Debug)", "تقييم أمني مباشر لحالة البيئة وحماية البيانات", 2),
        FeatureEntry(88, "الأمان", "تخزين مفاتيح محلي معزول لكل جهاز", "مفاتيح فريدة لا تغادر الجهاز وتُستخدم لتوقيع الجلسات", 2),
        FeatureEntry(89, "الأمان", "الرف الخاص المقفل بالبصمة الحيوية", "إخفاء الكتب الخاصة وحمايتها بالبصمة أو رمز النظام", 2),
        FeatureEntry(90, "الأمان", "إخفاء البريد الإلكتروني تلقائياً في الدليل العام", "عرض صيغة مقنّعة (a***@gmail.com) لحماية خصوصية الأعضاء", 2),
        FeatureEntry(91, "الأمان", "حماية ضد الروابط الخبيثة والاحتيال في الدردشة", "اكتشاف وحظر محاولات التصيد والروابط المشبوهة تلقائياً", 2),
        FeatureEntry(92, "الأمان", "فحص بصمة SHA-256 للملفات المستوردة", "التحقق من سلامة الملفات وتكرارها بدقة رياضية", 2),
        FeatureEntry(93, "الأمان", "مزامنة تقارير المخالفات مباشرة مع لوحة سطور", "ظهور البلاغات التلقائية فوراً للمشرف لاتخاذ قرار فك أو تثبيت الحظر", 2),
        FeatureEntry(94, "الأمان", "حذف شامل للبيانات وإعادة تعيين المعرّف", "تحكم كامل ببياناتك المحلية والسحابية بضغطة زر", 2),
        FeatureEntry(95, "الأمان", "سجل تدقيق أمني مقاوم للتلاعب على الخادم", "سلسلة تجزئة SHA-256 + توقيع Ed25519 لكل عملية إدارية", 2),
        FeatureEntry(96, "الأمان", "اتصال HTTPS حصري مع وضع Fail-Open للقراءة", "القراءة المحلية لا تتأثر أبداً بانقطاع الشبكة أو حالة الخادم", 2),

        // 97..114: Radical Full-App Themes & Cohesive Design
        FeatureEntry(97, "التصميم", "44 ثيماً متكاملاً لسطور (24 + 12 + 8 جذرية v3.0)", "تغيير جذري للألوان والبطاقات والأشرطة والخلفيات بتوافق WCAG-AA كامل", 0),
        FeatureEntry(98, "التصميم", "ثيم الحبر الإلكتروني السريع (Pure E-Ink)", "تباين حاد وإيقاف الحركات تلقائياً لأقصى راحة قرائية", 0),
        FeatureEntry(99, "التصميم", "8 ثيمات جذرية جديدة كلياً في v3.0", "رخام دمشقي، أطلنطي عميق، صحراء ذهبية، زمرد غابي، ياقوت ملكي، كربون نقي، فجر بنفسجي، وورق عتيق", 0),
        FeatureEntry(100, "التصميم", "محرك ثيمات جذري متكامل داخل لوحة سطور (8 ثيمات)", "تغيير شامل لألوان وخلفية وبطاقات لوحة التحكم لتتطابق مع ذوقك", 0),
        FeatureEntry(101, "التصميم", "منشئ الثيمات المخصص مع فحص تباين حي", "صمّم ثيمك الخاص مع التحقق الفوري من وضوح النصوص", 0),
        FeatureEntry(102, "التصميم", "8 ألوان تمييز (Accents) قابلة للتبديل الفوري", "تخصيص لون الأزرار والأيقونات النشطة فوق أي ثيم", 0),
        FeatureEntry(103, "التصميم", "ثيمات موسمية تلقائية ذكية", "رمضان، العشر الأواخر، العيد، الشتاء، ويوم الكتاب واللغة العربية", 0),
        FeatureEntry(104, "التصميم", "11 أيقونة تطبيق قابلة للتبديل", "تغيير شكل أيقونة سطور على الشاشة الرئيسية لجهازك", 0),
        FeatureEntry(105, "التصميم", "شاشة رئيسية نظيفة ومنظمة بلا ازدحام", "جميع الأدوات المتقدمة مدمجة بنظام داخل الإعدادات والقارئ مع إبقاء الواجهة هادئة", 0),
        FeatureEntry(106, "التصميم", "توافق كامل مع شريط التنقل السفلي لأندرويد", "تطابق شفاف تلقائي مع ألوان الثيم الداكن والفاتح دون شريط أبيض نشاز", 0),
        FeatureEntry(107, "التصميم", "دعم أصيل للشاشات اللوحية والقائمة الجانبية الدائمة", "استغلال ذكي لشاشة التابلت بدون تداخل مع شريط الحالة العلوي", 0),
        FeatureEntry(108, "التصميم", "خط Cairo العربي الأصيل ومقاسات قراءة متزنة", "تباعد أسطر مدروس خصيصاً للحروف العربية والتشكيل", 0),
        FeatureEntry(109, "التصميم", "استيراد خطوط خارجية TTF/OTF + خط OpenDyslexic", "دعم خطوطك المفضلة وخيار عسر القراءة", 0),
        FeatureEntry(110, "التصميم", "18 رسماً توضيحياً منظماً للحالات الفارغة", "توجيه واضح ولطيف في كل قسم من أقسام المكتبة", 0),
        FeatureEntry(111, "التصميم", "أغلفة مطبعية مولّدة تلقائياً للكتب بلا غلاف", "تصميم أنيق يحمل عنوان الكتاب والمؤلف ولون الصيغة", 0),
        FeatureEntry(112, "التصميم", "وضع الزجاج السائل القابل للتشغيل والإيقاف", "توازن بين الجمال البصري والأداء الأقصى على جميع الأجهزة", 0),
        FeatureEntry(113, "التصميم", "17 لغة واجهة كاملة مع دعم RTL/LTR أصيل", "تبديل فوري للغة التطبيق دون إعادة تشغيل معقدة", 0),
        FeatureEntry(114, "التصميم", "200+ لافتة وتنبيه سياقي ذكي", "رسائل هادئة وهادفة تظهر عند إنهاء كتاب أو تحقيق سلسلة قراءة أو حفظ اقتباس", 3),

        // 115..134: Zero-Lag Performance, Library & Automation
        FeatureEntry(115, "الأداء", "تحسين شامل للرسوميات لمنع اللاج (60/120fps)", "تعطيل طبقات الضبابية الثقيلة تلقائياً على أندرويد 12 عند التمرير الكثيف", 0),
        FeatureEntry(116, "الأداء", "فك تشفير الأغلفة خارج الخيط الرئيسي بمقاسات دقيقة", "تحميل فوري لمكتبة تضم آلاف الكتب بدون تقطيع", 0),
        FeatureEntry(117, "الأداء", "مفاتيح ثابتة وأنواع محتوى ذكية لقوائم Compose", "تقليل إعادة التركيب (Recomposition) أثناء التمرير السريع", 0),
        FeatureEntry(118, "الأداء", "عدم إعادة فحص التخزين عند العودة من القارئ", "رجوع فوري للمكتبة بدون وميض أو إعادة تحميل", 0),
        FeatureEntry(119, "الأداء", "توافق كامل مع الأجهزة اللوحية بذاكرة 3–4 جيجا", "سقف ذكي للصور المؤقتة يمنع خطأ OutOfMemoryError نهائياً", 0),
        FeatureEntry(120, "الأداء", "تخطي فحص الصفحات المزدوجة غير الضروري في PDF", "فتح فوري للكتب العادية في أجزاء من الثانية", 1),
        FeatureEntry(121, "المكتبة", "أقسام مكتبة متكاملة (15 قسماً منظماً)", "اقرأ الآن، كل الكتب، المفضلة، للقراءة لاحقاً، مقروءة، المؤلفون، السلاسل، المجموعات...", 0),
        FeatureEntry(122, "المكتبة", "4 أنماط عرض للمكتبة (كامل، مصغّر، مختصر، شبكة)", "تبديل فوري ليناسب الهواتف والأجهزة اللوحية", 0),
        FeatureEntry(123, "المكتبة", "استكشاف تلقائي للمجلدات واستثناء المسارات", "التحكم الكامل في المجلدات التي يفحصها سطور", 0),
        FeatureEntry(124, "المكتبة", "التحديد المتعدد والعمليات الجماعية", "مشاركة، نقل للمجموعات، تفضيل، أو حذف عدة كتب دفعة واحدة", 0),
        FeatureEntry(125, "المكتبة", "السحب الجانبي للإزالة السريعة من قائمة القراءة", "إيماءة طبيعية وسلسة لإدارة قائمة اقرأ الآن", 0),
        FeatureEntry(126, "المكتبة", "نقل الكتب عبر Wi-Fi المحلي من المتصفح", "رفع فوري للكتب من الكمبيوتر إلى سطور بدون أسلاك", 0),
        FeatureEntry(127, "المكتبة", "متصفح مكتبات OPDS المفتوحة", "تصفح وتحميل الكتب المجانية مباشرة داخل التطبيق", 0),
        FeatureEntry(128, "المكتبة", "النسخ الاحتياطي التلقائي والمجدول", "حفظ واستعادة شاملة للمكتبة والإشارات والملاحظات", 0),
        FeatureEntry(129, "المكتبة", "تصدير جميع الملاحظات والاقتباسات لـ Obsidian وNotion", "ملف Markdown مفتوح ومنسّق بضغطة واحدة", 0),
        FeatureEntry(130, "المكتبة", "مشاركة قوائم القراءة عبر رمز QR", "تبادل قوائم الكتب المقترحة بين الأجهزة فوراً", 0),
        FeatureEntry(131, "المكتبة", "وضع الأطفال الآمن", "بيئة مبسّطة تحمي الإعدادات وتمنع الحذف بالخطأ", 0),
        FeatureEntry(132, "المكتبة", "أوضاع التركيز والدراسة والامتحان", "ضبط فوري للإعدادات لمنع المشتتات أثناء المذاكرة", 0),
        FeatureEntry(133, "المكتبة", "3 ويدجت للشاشة الرئيسية + بلاطات الإعدادات السريعة", "متابعة القراءة وسلسلة الإنجاز واقتباس اليوم من خارج التطبيق", 0),
        FeatureEntry(134, "المكتبة", "حديقة القراءة وأوسمة السلاسل التراكمية", "متابعة مرئية هادئة لتقدمك القرائي السنوي والشهري", 3),

        // 135..150: Sutoor Control Panel (لوحة سطور v3.0) & Live Operations
        FeatureEntry(135, "لوحة سطور", "ربط مباشر وموثّق بخادم Cloudflare الحي", "اتصال فوري مع sutoor-control.sutoor.workers.dev بتوقيع Ed25519", 2),
        FeatureEntry(136, "لوحة سطور", "تدوير آمن لرمز الربط لمرة واحدة (OWNER_PAIR_CODE)", "إمكانية ربط جهاز مالك جديد عند تدوير الرمز دون إلغاء الأجهزة السابقة", 2),
        FeatureEntry(137, "لوحة سطور", "إدارة مجتمع سطور والرقابة الحية (#208)", "استعراض الأعضاء، البلاغات المفتوحة، والكتم أو الحظر أو فك الحظر فورياً", 2),
        FeatureEntry(138, "لوحة سطور", "إرسال إشعارات فورية لجميع المستخدمين أو لمعرّف محدد (#209)", "وصول الإشعارات مباشرة إلى مركز إشعارات مجتمع سطور", 2),
        FeatureEntry(139, "لوحة سطور", "مفاتيح التشغيل الفورية (Feature Flags & Kill Switches)", "تفعيل أو إيقاف أي ميزة عن بُعد مع تراجع فوري (Rollback)", 2),
        FeatureEntry(140, "لوحة سطور", "قواعد الإصدارات والتحديث التدريجي (Rollout %)", "تنبيه أو فرض التحديث حسب رقم الإصدار ونسبة التوزيع", 2),
        FeatureEntry(141, "لوحة سطور", "بث الإعلانات والرسائل المستهدفة بـ 17 لغة", "توجيه الإعلانات حسب اللغة والإصدار مع إحصاءات الوصول", 2),
        FeatureEntry(142, "لوحة سطور", "تبديل وضع الصيانة الموقّت بلمسة واحدة", "عرض رسالة صيانة مخصصة بالعربية والإنجليزية عند الحاجة", 2),
        FeatureEntry(143, "لوحة سطور", "قفل تلقائي بالبصمة ورمز PIN من 6 أرقام", "حماية كاملة للوحة مع إعادة تأكيد الهوية كل 5 دقائق للإجراءات الحساسة", 2),
        FeatureEntry(144, "لوحة سطور", "سجل تدقيق متسلسل بالتجزئة وقابل للتراجع", "مراجعة كل تغيير مع السبب والقدرة على التراجع الفوري بلمسة", 2),
        FeatureEntry(145, "لوحة سطور", "قاعدة الشخصين (Two-Person Rule) للقرارات الحساسة", "موافقة إضافية عند وجود مشرف عام أو جهاز مالك ثانٍ", 2),
        FeatureEntry(146, "لوحة سطور", "إدارة الصلاحيات والرتب (6 رتب RBAC)", "دعوة مشرفين بصلاحيات محددة وسحبها في أي لحظة", 2),
        FeatureEntry(147, "لوحة سطور", "الوكلاء الأذكياء المقيّدون بالمسودات", "وكلاء الصحة والإصدارات والدعم والترجمة يقترحون مسودات لا تُنفذ إلا بموافقتك", 2),
        FeatureEntry(148, "لوحة سطور", "إحصاءات الاستخدام والأعطال وتجارب A/B الحية", "مراقبة المستخدمين النشطين يومياً وأسبوعياً وتقارير الأعطال حسب الصيغة", 2),
        FeatureEntry(149, "لوحة سطور", "حماية مدمجة ضد الانهيار وواجهة فائقة السلاسة", "إزالة الضبابية الثقيلة على أندرويد 12 واستقرار كامل دون خروج مفاجئ", 2),
        FeatureEntry(150, "لوحة سطور", "8 ثيمات جذرية كاملة داخل لوحة سطور", "تغيير كامل لألوان غرفة التحكم من الإعدادات بمظهر متناسق مع سطور", 2),
    )
}
