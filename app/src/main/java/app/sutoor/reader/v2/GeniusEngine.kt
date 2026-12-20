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

// ------------------------------------------------------------------ #10 80+ Features Master Catalog (Searchable Command Palette)
data class FeatureEntry(val id: Int, val category: String, val title: String, val desc: String, val tabTarget: Int = 0)

object FeatureCatalog {
    val all: List<FeatureEntry> = listOf(
        // 20 Genius Super-Features (1..20)
        FeatureEntry(1, "عبقري", "القراءة البيونية السريعة (Bionic)", "تغميق جذور الكلمات عربياً وإنجليزياً لمضاعفة سرعة الالتقاط البصري", 0),
        FeatureEntry(2, "عبقري", "مسرح القراءة السريعة RSVP", "عرض كلمة بكلمة حتى 900 كلمة/دقيقة مع نقطة ارتكاز ORP حمراء", 0),
        FeatureEntry(3, "عبقري", "أين كنت؟ (ملخص بلا حرق)", "يُذكّرك بأحداث كتابك وآخر اقتباساتك دون أي حرق للصفحات القادمة", 0),
        FeatureEntry(4, "عبقري", "خريطة الشخصيات والمفاهيم", "استخراج آلي للشخصيات والمصطلحات الأكثر تكراراً في النص", 0),
        FeatureEntry(5, "عبقري", "بطاقات الاستذكار الذكية SM-2", "نظام التكرار المتباعد العلمي لتحويل اقتباساتك إلى ذاكرة دائمة", 0),
        FeatureEntry(6, "عبقري", "كبسولة الزمن للكتاب", "اترك رسالة سرية لنفسك تنفتح تلقائياً لحظة إتمام 100% من الكتاب", 0),
        FeatureEntry(7, "عبقري", "مولّد الاستشهاد الأكاديمي", "توثيق فوري بصيغ APA 7 وMLA 9 وChicago وIEEE وBibTeX والعربي", 0),
        FeatureEntry(8, "عبقري", "مازج الأصوات المحيطية الفوري", "مطر + ضوضاء بنية + نسيم ليل + مقهى بتوليد صوتي حقيقي بلا إنترنت", 0),
        FeatureEntry(9, "عبقري", "مولّد اختبارات الفهم الفوري", "يحوّل اقتباساتك وملاحظاتك إلى أسئلة تفاعلية للمذاكرة السريعة", 0),
        FeatureEntry(10, "عبقري", "البصمة القرائية ومتنبئ الإنجاز", "يحسب نمط قراءتك وسرعتك والوقت المتبقي لإنهاء كتبك", 0),
        FeatureEntry(11, "عبقري", "استوديو بطاقات الاقتباس الفنية", "8 خلفيات فنية عالية الدقة لمشاركة اقتباساتك بتصميم فاخر", 0),
        FeatureEntry(12, "عبقري", "مسطرة التركيز وتسليط الضوء", "شريط تركيز بصري يقلّل التشتّت أثناء القراءة الطويلة", 0),
        FeatureEntry(13, "عبقري", "تذكير صحة العين 20-20-20", "حماية ذكية للعين بفلتر دافئ وتنبيه راحة كل 20 دقيقة", 0),
        FeatureEntry(14, "عبقري", "وضع الحبر الإلكتروني النقي E-Ink", "تباين حاد بلا حركات زائدة لأقصى راحة بصرية", 0),
        FeatureEntry(15, "عبقري", "مُحفّز التمرير التلقائي (Teleprompter)", "تمرير انسيابي بسرعة مخصصة مع إيقاف فوري باللمس", 0),
        FeatureEntry(16, "عبقري", "مزامنة حساب Google السحابية", "تسجيل دخول فوري بحساب جوجل ومزامنة مع سيرفر سطور المباشر", 1),
        FeatureEntry(17, "عبقري", "تراسل مشفّر AES-256-GCM بين المستخدمين", "أرسل رسائل واقتباسات وملفات لأي حساب جوجل في سطور بتشفير عسكري", 1),
        FeatureEntry(18, "عبقري", "الدرع الأمني وفحص التلاعب", "تقييم أمني حي، فحص Root/Debugger، بصمة SHA-256، ودرع FLAG_SECURE", 2),
        FeatureEntry(19, "عبقري", "حديقة القراءة والاحتفالات المصوّرة", "شجرة تنمو مع كتبك و100+ محفّز فرح وأوسمة سلاسل ذهبية", 3),
        FeatureEntry(20, "عبقري", "لوحة الأوامر الشاملة (80+ ميزة)", "بحث فوري وتشغيل لأي أداة في سطور من مكان واحد", 4),
        // Universal 38+ File Formats (21..45)
        FeatureEntry(21, "الصيغ", "EPUB 2 & EPUB 3 الكامل", "محرك Readium الكامل مع دعم RTL العربي والخطوط المدمجة"),
        FeatureEntry(22, "الصيغ", "محرك PDF فائق الدقة", "تم إصلاح الشاشة الرمادية مع قص الهوامش وتكبير ذكي ووضع ليلي"),
        FeatureEntry(23, "الصيغ", "MOBI / AZW / AZW3 / PRC", "فتح مباشر لكتب Kindle دون أي تطبيق خارجي"),
        FeatureEntry(24, "الصيغ", "FB2 & FB3", "قراءة الكتب الروسية والأوروبية مع الحواشي والصور"),
        FeatureEntry(25, "الصيغ", "CBZ / CBR / CB7 المصوّرة", "قارئ مانجا وكوميكس مع تقليب يمين-ليسار وتكبير مزدوج"),
        FeatureEntry(26, "الصيغ", "DOCX & DOC (Microsoft Word)", "تحويل فوري لمستندات وورد إلى عرض مقروء منسّق"),
        FeatureEntry(27, "الصيغ", "PPTX (عروض PowerPoint)", "استخراج الشرائح والنصوص المنظمة وعرضها كفصول"),
        FeatureEntry(28, "الصيغ", "XLSX (جداول Excel)", "قراءة الأوراق والجداول بتنسيق واضح ومتجاوب"),
        FeatureEntry(29, "الصيغ", "ODT / ODS / ODP (LibreOffice)", "دعم كامل لمستندات وجداول وعروض المكتب الحر"),
        FeatureEntry(30, "الصيغ", "CSV & TSV الجداول النصية", "تحويل فوري لملفات البيانات إلى جداول أنيقة"),
        FeatureEntry(31, "الصيغ", "RTF & CHM & MHTML", "دعم ملفات المساعدة وصفحات الويب المحفوظة والنصوص المنسّقة"),
        FeatureEntry(32, "الصيغ", "DJVU عالي الدقة", "دعم الملفات الممسوحة ضوئياً والكتب الأكاديمية"),
        FeatureEntry(33, "الصيغ", "TXT & Markdown (.md)", "تنسيق تلقائي للعناوين والجداول والقوائم"),
        FeatureEntry(34, "الصيغ", "HTML / HTM / XHTML", "عرض مقالات الويب بوضع القراءة النظيف"),
        FeatureEntry(35, "الصيغ", "JSON / XML / YAML / TOML / OPML", "تنسيق هيكلي ملوّن لملفات الإعدادات والبيانات"),
        FeatureEntry(36, "الصيغ", "LaTeX (.tex) & Org-mode (.org)", "عرض الأوراق البحثية وملاحظات الباحثين"),
        FeatureEntry(37, "الصيغ", "SRT / VTT ملفات الترجمة", "قراءة النصوص المترجمة مع الطوابع الزمنية ككتاب"),
        FeatureEntry(38, "الصيغ", "20+ لغة برمجة (KT/JAVA/PY/JS/TS/RS/C/GO/SQL...)", "قارئ شيفرات بترقيم الأسطر والخط أحادي العرض"),
        FeatureEntry(39, "الصيغ", "عرض الصور المستقلة (PNG/JPG/WEBP/GIF/BMP)", "فتح أي صورة مباشرة داخل بيئة القراءة"),
        FeatureEntry(40, "الصيغ", "استخراج الكتب من الأرشيفات ZIP & 7Z", "تصفّح وقراءة الكتب المضغوطة مباشرة"),
        // Reading & Arabic Excellence (41..65)
        FeatureEntry(41, "القراءة", "البحث العربي الذكي بتجاهل التشكيل", "يبحث في النصوص العربية بتوحيد الهمزات والتشكيل"),
        FeatureEntry(42, "القراءة", "تحليل صرفي للغة العربية", "إرجاع الكلمات العربية لجذورها أثناء القراءة والبحث"),
        FeatureEntry(43, "القراءة", "وضع المصحف الشريف المحترم", "احترام تام لآيات القرآن بلا مؤثرات مشتتة مع روابط الآيات"),
        FeatureEntry(44, "القراءة", "القراءة الصوتية TTS بالخلفية", "تحكم بالسرعة والنبرة ومؤقّت النوم الذكي"),
        FeatureEntry(45, "القراءة", "مشغّل الكتب الصوتية MP3/M4B", "تشغيل كامل للكتب الصوتية مع حفظ الموضع والفصول"),
        FeatureEntry(46, "القراءة", "التعرف الضوئي OCR عربي/إنجليزي", "استخراج النص من صفحات PDF المصوّرة بالكامل دون إنترنت"),
        FeatureEntry(47, "القراءة", "17 لغة واجهة كاملة", "دعم فوري لتبديل لغة التطبيق داخل الإعدادات"),
        FeatureEntry(48, "القراءة", "التقليب بأزرار الصوت والبلوتوث", "تحكم بالصفحات عن بُعد عبر لوحة المفاتيح أو قلاب البلوتوث"),
        FeatureEntry(49, "القراءة", "سجل الصفحات والدبابيس", "العودة والتنقل بين الصفحات التي زرتها بلمسة واحدة"),
        FeatureEntry(50, "القراءة", "ضبط السطوع بالسحب على الحافة", "تحكم سلس بسطوع القراءة حتى أقل من حد النظام"),
        FeatureEntry(51, "القراءة", "اللمس السريع نهار/ليل في الزاوية", "تبديل فوري بين الوضع النهاري والليلي بلمسة واحدة"),
        FeatureEntry(52, "القراءة", "الإشارة المرجعية بلمسة الزاوية", "إضافة وإزالة الإشارات المرجعية دون فتح القوائم"),
        FeatureEntry(53, "القراءة", "حفظ تنسيق خاص لكل كتاب", "يتذكر الخط والحجم والهوامش لكل كتاب على حدة"),
        FeatureEntry(54, "القراءة", "استيراد خطوط المستخدم TTF/OTF", "أضف خطوطك العربية أو اللاتينية المفضلة"),
        FeatureEntry(55, "القراءة", "خط OpenDyslexic لعسر القراءة", "تحسين سهولة القراءة لذوي عسر القراءة"),
        FeatureEntry(56, "القراءة", "نوافذ منبثقة للحواشي والهوامش", "اقرأ الحاشية السفلية دون فقدان موضعك في الصفحة"),
        FeatureEntry(57, "القراءة", "تعدّد أنماط التظليل والوسوم", "تظليل، تسطير، وملاحظات بألوان مريحة لعمى الألوان"),
        FeatureEntry(58, "القراءة", "تصدير الملاحظات بروابط عميقة", "تصدير Markdown وHTML بروابط تفتح موضع الاقتباس مباشرة"),
        FeatureEntry(59, "القراءة", "ترجمة فورية ومعاجم خارجية", "ربط مباشر مع أي تطبيق ترجمة أو قاموس على جهازك"),
        FeatureEntry(60, "القراءة", "التخطيط المزدوج للتابلت", "عمودان وصفحات متقابلة مع قائمة جانبية دائمة للتابلت"),
        // Design, Themes, Library & Sync (61..85)
        FeatureEntry(61, "التصميم", "36 ثيماً فاخراً (24 + 12 فاخرة v2.0)", "كلها متوافقة مع معيار التباين العالمي WCAG-AA"),
        FeatureEntry(62, "التصميم", "منشئ الثيمات المخصص", "اصنع ثيمك الخاص مع فحص تباين حي فوري"),
        FeatureEntry(63, "التصميم", "ثيمات موسمية تلقائية", "رمضان، العشر الأواخر، العيد، الشتاء، ويوم الكتاب والعربية"),
        FeatureEntry(64, "التصميم", "11 أيقونة تطبيق قابلة للتبديل", "بدّل شكل أيقونة سطور على شاشتك الرئيسية"),
        FeatureEntry(65, "التصميم", "زجاج سائل 2.0 متكيّف", "شفافية وتوهّج واقعي مع تحكم كامل لتقليل الشفافية"),
        FeatureEntry(66, "التصميم", "شريط تنقل متكيّف داكن/فاتح", "إصلاح كامل لتناسق شريط النظام السفلي مع كل الثيمات"),
        FeatureEntry(67, "التصميم", "شاشة ترحيب v2.0 المصوّرة", "عرض متحرك يشرح كل جديد بالرسوم والتأثيرات", 3),
        FeatureEntry(68, "التصميم", "18 رسماً فنياً للحالات الفارغة", "كل قسم في المكتبة يحمل رسمه التوضيحي الفريد"),
        FeatureEntry(69, "المكتبة", "أقسام ReadEra الكاملة (15 قسماً)", "اقرأ الآن، كتب، مفضلة، مؤلفون، سلاسل، مجموعات، اقتباسات..."),
        FeatureEntry(70, "المكتبة", "وضع الأطفال الآمن", "واجهة مبهجة ومنع الحذف وحماية الإعدادات"),
        FeatureEntry(71, "المكتبة", "وضع التركيز والدراسة والامتحان", "أوضاع مخصصة تمنع التشتيت وتضبط الإعدادات بلمسة"),
        FeatureEntry(72, "المكتبة", "بلاطات الإعدادات السريعة QS Tiles", "تبديل وضع التركيز أو الليل من شريط إشعارات أندرويد"),
        FeatureEntry(73, "المكتبة", "ويدجت الشاشة الرئيسية (3 ويدجت)", "متابعة القراءة، سلسلة القراءة، واقتباس اليوم"),
        FeatureEntry(74, "المكتبة", "نقل الكتب عبر Wi-Fi المحلي", "ارفع كتبك من الكمبيوتر للموبايل عبر المتصفح فوراً"),
        FeatureEntry(75, "المكتبة", "متاجر ومكتبات OPDS المفتوحة", "تصفّح وحمّل الكتب المجانية مباشرة داخل سطور"),
        FeatureEntry(76, "المكتبة", "النسخ الاحتياطي التلقائي المجدول", "حفظ دوري لمكتبتك واقتباساتك بدون تدخل"),
        FeatureEntry(77, "المكتبة", "مشاركة قوائم القراءة عبر QR", "امسح رمز QR لتبادل قوائم الكتب مع أصدقائك"),
        FeatureEntry(78, "المكتبة", "رف خاص مقفل بالبصمة", "إخفاء وقفل كتبك الخاصة بالمصادقة الحيوية", 2),
        FeatureEntry(79, "السحابة", "اتصال مباشر بسيرفر سطور السحابي", "تحديثات فورية للأعلام والبثوث والإعلانات من لوحة سطور", 1),
        FeatureEntry(80, "السحابة", "تزامن كامل مع لوحة سطور v2.0", "تحكم لحظي بكل ميزات v2.0 من تطبيق لوحة سطور", 1),
        FeatureEntry(81, "السحابة", "مساعد الذكاء الاصطناعي داخل الكتاب", "تلخيص وشرح وسؤال وجواب داخل سطور مع خيار مفتاحك الخاص"),
        FeatureEntry(82, "السحابة", "استعادة شاملة وحذف بيانات فوري", "تحكم كامل بخصوصيتك وبياناتك السحابية والمحلية", 2),
    )
}
