package app.sutoor.reader.ai

import android.content.Context
import app.sutoor.reader.stats.TrackD

/** What the AI sheet shows: text (Markdown-ish), cited pages, whether it came from the on-device fallback, and why. */
data class AiOutcome(
    val text: String,
    val pages: List<Int> = emptyList(),
    val offline: Boolean = false,
    val refused: AiResult.Reason? = null,
    val error: String? = null,
    val cards: List<Card> = emptyList(),
) {
    val ok get() = refused == null && error == null
}

/**
 * The AI pack (#99–#107) on top of [AiClient] and [BookText]. Every task:
 *  1. pre-flight gate (AI master switch #106, reading mode, Quran guard);
 *  2. on-device retrieval so ONLY the cited snippets leave the phone (#101);
 *  3. network call through the proxy stub or the user's own key (quota counted only on success);
 *  4. offline fallback (#107) when offline / quota spent / no provider: TextRank summary, BM25 passages,
 *     key-word-in-context mentions, cloze cards — always labelled as on-device.
 */
class AiEngine(
    private val context: Context,
    private val text: BookText?,
    private val arabicUi: Boolean,
    private val bookTitle: String = "",
    private val bookAuthor: String? = null,
    private val extraUnitsProvider: (suspend () -> List<TextUnit>)? = null,
) {
    val client = AiClient(context)
    private val prefs = TrackD.prefs(context)
    private fun sys() = Prompts.system(arabicUi, prefs.aiDialect)
    private fun pg(n: Int) = if (arabicUi) "[ص $n]" else "[p.$n]"
    private var cachedExtraUnits: List<TextUnit>? = null

    private suspend fun resolveUnits(chapterHref: String? = null, upTo: Double? = null): List<TextUnit> {
        if (text != null) {
            return when {
                chapterHref != null -> text.chapter(chapterHref)
                upTo != null -> text.upTo(upTo)
                else -> text.units()
            }
        }
        val extra = cachedExtraUnits ?: runCatching { extraUnitsProvider?.invoke().orEmpty() }.getOrDefault(emptyList()).also {
            if (it.isNotEmpty()) cachedExtraUnits = it
        }
        return if (upTo != null) extra.filter { it.progression <= upTo + 0.05 }.ifEmpty { extra } else extra
    }

    private fun bookContextHeader(): String = buildString {
        if (bookTitle.isNotBlank()) append("Book title: «").append(bookTitle).append("»")
        if (!bookAuthor.isNullOrBlank()) append(" by ").append(bookAuthor)
    }

    private fun fallbackable(r: AiResult): Boolean = r is AiResult.Failed ||
        (r is AiResult.Refused && r.reason in setOf(AiResult.Reason.OFFLINE, AiResult.Reason.QUOTA, AiResult.Reason.NO_PROVIDER, AiResult.Reason.PROXY_NOT_DEPLOYED))

    private fun refusedOutcome(r: AiResult.Refused) = AiOutcome("", refused = r.reason)

    /** #99 explain / simplify the selection (free: 60/day, honest counter). */
    suspend fun explain(selection: String, progression: Double, simplify: Boolean): AiOutcome {
        val task = if (simplify) AiTask.SIMPLIFY else AiTask.EXPLAIN
        client.gate(task, selection)?.let { return refusedOutcome(it) }
        val ctx = runCatching { text?.around(progression) }.getOrNull()
            ?: resolveUnits(upTo = progression).takeLast(6).joinToString(" ") { it.text }.take(1000)
        return when (val r = client.complete(task, sys(), Prompts.explain(selection, ctx, simplify), 450)) {
            is AiResult.Ok -> AiOutcome(r.text)
            is AiResult.Refused -> AiOutcome("", refused = r.reason)
            is AiResult.Failed -> AiOutcome("", error = r.message)
        }
    }

    /** Translation of the selection; offline → the caller hands the text to an installed translator app. */
    suspend fun translate(selection: String, target: String): AiOutcome {
        client.gate(AiTask.TRANSLATE, selection)?.let { return refusedOutcome(it) }
        return when (val r = client.complete(AiTask.TRANSLATE, sys(), Prompts.translate(selection, target), 600)) {
            is AiResult.Ok -> AiOutcome(r.text)
            is AiResult.Refused -> AiOutcome("", refused = r.reason)
            is AiResult.Failed -> AiOutcome("", error = r.message)
        }
    }

    /** #100 chapter/page summary; works on BOTH EPUB & PDF (including live Workers AI overview fallback for scanned PDFs). */
    suspend fun summary(chapterHref: String): AiOutcome {
        val units = resolveUnits(chapterHref = chapterHref.takeIf { it.isNotBlank() && text != null })
        val sentences = TextRankSummarizer.sentences(units)
        val joined = sentences.joinToString(" ") { it.text }
        client.gate(AiTask.SUMMARY, joined.ifBlank { bookTitle })?.let { return refusedOutcome(it) }
        if (sentences.isEmpty()) {
            // Scanned PDF without text layer yet → still provide a helpful live AI book/chapter guide via Cloudflare Workers AI
            val header = bookContextHeader().ifBlank { "this book" }
            val prompt = "The user is reading $header (currently viewing a scanned/fixed PDF page without embedded text). " +
                "Give a concise, spoiler-safe overview of the book's themes and suggest running Sutoor OCR if they want exact page-by-page citations."
            return when (val r = client.complete(AiTask.SUMMARY, sys(), prompt, 500)) {
                is AiResult.Ok -> AiOutcome(r.text)
                is AiResult.Refused -> AiOutcome("", refused = r.reason)
                is AiResult.Failed -> AiOutcome("", error = "empty")
            }
        }
        val picked = if (sentences.size > 60) TextRankSummarizer.summarize(sentences, 60) else sentences
        val r = client.complete(AiTask.SUMMARY, sys(), Prompts.summary(picked), 700)
        return when {
            r is AiResult.Ok -> AiOutcome(r.text, Citations.pages(r.text, picked.map { it.position }, emptyList()))
            fallbackable(r) -> offlineSummary(sentences, (r as? AiResult.Refused)?.reason)
            else -> AiOutcome("", refused = (r as AiResult.Refused).reason)
        }
    }

    private fun offlineSummary(sentences: List<Sentence>, why: AiResult.Reason?): AiOutcome {
        val top = TextRankSummarizer.summarize(sentences, 6)
        if (top.isEmpty()) return AiOutcome("", refused = why ?: AiResult.Reason.OFFLINE)
        return AiOutcome(top.joinToString("\n") { "• ${it.text} ${pg(it.position)}" }, top.map { it.position }.distinct(), offline = true, refused = null)
    }

    /** #101 ask the book (EPUB & PDF): BM25 on-device excerpts + live Cloudflare Workers AI fallback so answers ALWAYS work! */
    suspend fun ask(question: String, readUpTo: Double, spoilerFree: Boolean): AiOutcome {
        client.gate(AiTask.ASK, question)?.let { return refusedOutcome(it) }
        val hits: List<Chunk> = if (text != null) {
            text.index().search(question, 5, if (spoilerFree) readUpTo else 1.0).map { it.first }
        } else {
            val pdfUnits = resolveUnits(upTo = if (spoilerFree) readUpTo else null)
            val chunks = Chunker.chunk(pdfUnits)
            Bm25(chunks).search(question, 5, 1.0).map { it.first }.ifEmpty { chunks.take(4) }
        }
        if (hits.isNotEmpty()) {
            val r = client.complete(AiTask.ASK, sys(), Prompts.ask(question, hits), 650)
            return when {
                r is AiResult.Ok -> AiOutcome(r.text, Citations.pages(r.text, emptyList(), hits.map { it.position }).ifEmpty { hits.map { it.position } })
                fallbackable(r) -> passages(hits, (r as? AiResult.Refused)?.reason)
                else -> AiOutcome("", refused = (r as AiResult.Refused).reason)
            }
        }
        // Direct live Workers AI answer with book metadata (never leaves user stuck on scanned PDFs or general questions!)
        val ctxHeader = bookContextHeader()
        val spoilerNote = if (spoilerFree) " Do not spoil events beyond ${(readUpTo * 100).toInt()}% of the book." else ""
        val prompt = buildString {
            if (ctxHeader.isNotBlank()) append("Context: ").append(ctxHeader).append(".\n")
            append("Answer the reader's question clearly and concisely.").append(spoilerNote).append("\n\nQuestion: ").append(question.take(600))
        }
        return when (val r = client.complete(AiTask.ASK, sys(), prompt, 650)) {
            is AiResult.Ok -> AiOutcome(r.text)
            is AiResult.Refused -> AiOutcome("", refused = r.reason)
            is AiResult.Failed -> AiOutcome("", error = r.message)
        }
    }

    private fun passages(hits: List<Chunk>, why: AiResult.Reason?): AiOutcome =
        if (hits.isEmpty()) AiOutcome("", refused = why ?: AiResult.Reason.OFFLINE)
        else AiOutcome(hits.take(3).joinToString("\n\n") { "«${it.text.take(320)}…» ${pg(it.position)}" }, hits.map { it.position }, offline = true)

    /** #102 "who is this?" — works on BOTH EPUB and PDF with spoiler protection. */
    suspend fun who(term: String, readUpTo: Double): AiOutcome {
        client.gate(AiTask.WHO, term)?.let { return refusedOutcome(it) }
        val read = resolveUnits(upTo = readUpTo)
        val mentions = Mentions.find(term, read, 1.0, 5)
        val chunks = Bm25(Chunker.chunk(read)).search(term, 4, 1.0).map { it.first }
        if (chunks.isNotEmpty()) {
            val r = client.complete(AiTask.WHO, sys(), Prompts.who(term, chunks), 350)
            return when {
                r is AiResult.Ok -> AiOutcome(r.text, chunks.map { it.position })
                fallbackable(r) -> mentionsOutcome(mentions, (r as? AiResult.Refused)?.reason)
                else -> AiOutcome("", refused = (r as AiResult.Refused).reason)
            }
        }
        val ctxHeader = bookContextHeader()
        val prompt = "Who or what is «${term.take(80)}»" + (if (ctxHeader.isNotBlank()) " in $ctxHeader" else "") +
            "? Answer concisely in 2–4 sentences without spoiling late plot twists (reader is at ${(readUpTo * 100).toInt()}%)."
        return when (val r = client.complete(AiTask.WHO, sys(), prompt, 350)) {
            is AiResult.Ok -> AiOutcome(r.text)
            is AiResult.Refused -> mentionsOutcome(mentions, r.reason)
            is AiResult.Failed -> mentionsOutcome(mentions, null)
        }
    }

    private fun mentionsOutcome(m: List<Pair<String, Int>>, why: AiResult.Reason?) =
        if (m.isEmpty()) AiOutcome("", refused = why ?: AiResult.Reason.OFFLINE, error = if (why == null) "nohits" else null)
        else AiOutcome(m.joinToString("\n\n") { "${it.first} ${pg(it.second)}" }, m.map { it.second }, offline = true)

    /** #103 quiz / flashcards from the user's quotes (or current PDF/EPUB pages if no quotes saved yet!). */
    suspend fun quiz(quotes: List<String>): AiOutcome {
        val source = quotes.ifEmpty {
            resolveUnits().take(8).map { it.text.take(300) }.filter { it.length > 30 }
        }
        if (source.isEmpty()) return AiOutcome("", error = "noquotes")
        client.gate(AiTask.QUIZ, source.joinToString(" "))?.let { return refusedOutcome(it) }
        val r = client.complete(AiTask.QUIZ, sys(), Prompts.quiz(source), 700)
        return when {
            r is AiResult.Ok -> Cards.parse(r.text).let { c -> if (c.isEmpty()) AiOutcome(r.text) else AiOutcome("", cards = c) }
            fallbackable(r) -> clozeOutcome(source, (r as? AiResult.Refused)?.reason)
            else -> AiOutcome("", refused = (r as AiResult.Refused).reason)
        }
    }

    private fun clozeOutcome(q: List<String>, why: AiResult.Reason?) = Cards.cloze(q).let { c ->
        if (c.isEmpty()) AiOutcome("", refused = why ?: AiResult.Reason.OFFLINE) else AiOutcome("", offline = true, cards = c)
    }

    /** #104 "previously in the book…" — recap of the last pages before [progression] (EPUB & PDF). */
    suspend fun previously(progression: Double): AiOutcome {
        val units = resolveUnits(upTo = progression).takeLast(40)
        val sentences = TextRankSummarizer.sentences(units)
        client.gate(AiTask.PREVIOUSLY, sentences.joinToString(" ") { it.text }.ifBlank { bookTitle })?.let { return refusedOutcome(it) }
        if (sentences.isEmpty()) {
            val ctxHeader = bookContextHeader().ifBlank { "this book" }
            val prompt = "The reader paused $ctxHeader at ${(progression * 100).toInt()}%. Provide a brief, helpful refresher prompt to help them jump back in without spoilers."
            return when (val r = client.complete(AiTask.PREVIOUSLY, sys(), prompt, 350)) {
                is AiResult.Ok -> AiOutcome(r.text)
                is AiResult.Refused -> AiOutcome("", refused = r.reason)
                is AiResult.Failed -> AiOutcome("", error = "empty")
            }
        }
        val r = client.complete(AiTask.PREVIOUSLY, sys(), Prompts.previously(sentences.takeLast(30)), 350)
        return when {
            r is AiResult.Ok -> AiOutcome(r.text)
            fallbackable(r) -> offlineSummary(sentences, (r as? AiResult.Refused)?.reason)
            else -> AiOutcome("", refused = (r as AiResult.Refused).reason)
        }
    }

    /** #105 study outline: chapters + quotes as Markdown (free); one AI line per chapter when online. */
    suspend fun outline(title: String, author: String?, chapters: List<Pair<String, String>>, quotes: List<Outline.Quote>, pageWord: String): String {
        val lines = HashMap<String, String>()
        if (client.gate(AiTask.OUTLINE, title) == null && client.configured()) {
            for ((t, href) in chapters.take(30)) {
                val sample = text?.chapter(href).orEmpty().joinToString(" ") { it.text }.take(1500)
                if (sample.isBlank()) continue
                val r = client.complete(AiTask.OUTLINE, sys(), Prompts.outlineLine(t, sample), 60)
                if (r is AiResult.Ok) lines[t] = r.text.lines().first().trim() else break
            }
        }
        return Outline.markdown(title, author, chapters.map { it.first }, quotes, lines, pageWord)
    }
}
