package app.sutoor.reader.tts

import app.sutoor.reader.stats.TrackDReaderExtras
import android.content.Intent
import android.speech.tts.TextToSpeech
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.sutoor.reader.R
import app.sutoor.reader.SutoorApp
import app.sutoor.reader.ai.AiEngine
import app.sutoor.reader.ai.AiOutcome
import app.sutoor.reader.ai.AiQuota
import app.sutoor.reader.ai.AiSheetContent
import app.sutoor.reader.ai.AiSheetModel
import app.sutoor.reader.ai.AiTask
import app.sutoor.reader.ai.BookText
import app.sutoor.reader.ai.Outline
import app.sutoor.reader.ai.TextUnit
import app.sutoor.reader.reader.b.BDb
import app.sutoor.reader.reader.b.PdfPasswords
import app.sutoor.reader.reader.pdf.PdfBox
import app.sutoor.reader.data.AnnKind
import app.sutoor.reader.data.Book
import app.sutoor.reader.plus.TrackDModes
import app.sutoor.reader.reader.ReaderHost
import app.sutoor.reader.reader.ReaderThemes
import app.sutoor.reader.reader.ReaderTts
import app.sutoor.reader.reader.ReaderUiState
import app.sutoor.reader.reader.TextActions
import app.sutoor.reader.stats.BookStatsCard
import app.sutoor.reader.stats.SessionMath
import app.sutoor.reader.stats.SessionRecorder
import app.sutoor.reader.stats.TrackD
import app.sutoor.reader.stats.TrackDStats
import app.sutoor.reader.ui.SutoorTheme
import app.sutoor.reader.ui.glass.Glass
import app.sutoor.reader.ui.glass.GlassSheet
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

/**
 * [track-d] Reader glue: one object per open book. ReaderActivity only creates it and forwards a few events
 * (marked `// [track-d]` there). It owns: reading sessions (#108) + finished books, personal time left (#110),
 * TTS config (#90–#93, #97), background read-aloud + media session (#94), sleep timer presets / end of chapter / fade,
 * per-book voice and speed (#91), audio export (#95), the AI sheet (#99–#107) and the per-book stats sheet (#114).
 */
class TrackDReader(
    private val activity: ComponentActivity,
    private val host: ReaderHost,
    private val book: Book,
    private val pub: Publication,
    private val fixed: Boolean,
    private val tts: ReaderTts?,
    private val ui: ReaderUiState,
) : ListenActions {
    private val app = activity.application as SutoorApp
    private val prefs = TrackD.prefs(activity)
    private val lang: String? = book.language ?: pub.metadata.languages.firstOrNull()
    private val arabicUi = activity.resources.configuration.locales[0].language == "ar"
    private val recorder = SessionRecorder(book.id, lang, fixed)
    private val text = if (fixed) null else BookText(pub, { ui.totalPositions.intValue }, { href -> ui.toc.value.firstOrNull { it.second.url().toString().substringBefore('#') == href }?.second?.title })
    private val engine = AiEngine(
        context = activity,
        text = text,
        arabicUi = arabicUi,
        bookTitle = book.title,
        bookAuthor = book.author,
        extraUnitsProvider = if (!fixed) null else {
            {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val bdb = BDb.get(activity)
                    val total = ui.totalPositions.intValue.coerceAtLeast(1)
                    val cur = (ui.position.intValue - 1).coerceAtLeast(0)
                    val from = (cur - 4).coerceAtLeast(0)
                    val to = (cur + 3).coerceAtMost(total - 1)
                    val uri = runCatching { android.net.Uri.parse(book.uri) }.getOrNull()
                    val pw = runCatching { PdfPasswords.get(activity, book.key) }.getOrNull()
                    if (uri != null) {
                        runCatching { PdfBox.extract(activity, uri, pw, book.key, from..to) }
                    }
                    (from..to).mapNotNull { p ->
                        val pt = bdb.pageText(book.key, p)?.text?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        TextUnit(
                            text = pt,
                            progression = (p + 1).toDouble() / total.toDouble(),
                            position = p + 1,
                            href = "page=${p + 1}",
                            chapter = ui.chapter.value.ifBlank { null },
                        )
                    }
                }
            }
        },
    )

    enum class Sheet { NONE, AI, LISTEN, STATS }
    private val sheet = mutableStateOf(Sheet.NONE)
    private val ai = mutableStateOf(AiSheetModel(null, null, 0, AiQuota.FAIR_USE_PER_DAY, true))
    private val listenTick = mutableIntStateOf(0)
    private var sleepChapterHref: String? = null
    private val exportProgress = mutableStateOf<Float?>(null)
    private val exportResult = mutableStateOf<String?>(null)
    private var exportJob: Job? = null
    private var aiJob: Job? = null
    private var probe: TextToSpeech? = null

    // ------------------------------------------------------------------------------------------------ lifecycle
    fun attach(root: ViewGroup) {
        tts?.config = ::ttsConfig
        tts?.volume = ::fadeVolume
        tts?.onSpoken = ::onSpoken
        TtsBridge.bookId = book.id
        TtsBridge.controls = controls
        root.addView(ComposeView(activity).apply { setContent { Theme { Overlay() } } }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        activity.lifecycleScope.launch { snapshotFlow { ui.ttsActive.value to ui.ttsPlaying.value }.collectLatest { (a, p) -> onTtsState(a, p) } }
        recorder.begin()
        val jump = activity.intent.getDoubleExtra(TrackDReaderExtras.PROGRESSION, -1.0)
        if (jump >= 0) activity.lifecycleScope.launch { snapshotFlow { ui.totalPositions.intValue }.first { it > 0 }; host.goToProgression(jump) }
        else maybePreviously()
        prefs.setLastOpenedBook(book.id, System.currentTimeMillis())
    }

    fun onLocator(loc: Locator) {
        recorder.onPosition(loc.locations.position ?: ui.position.intValue)
        prefs.setTotalPositions(book.id, ui.totalPositions.intValue)
        val p = loc.locations.totalProgression ?: 0.0
        if (p >= 0.995 && ui.totalPositions.intValue > 0) runCatching { TrackD.db(activity).markFinished(book.id, TrackD.today()) }
    }

    fun onResume() { recorder.begin() }

    fun onPause() {
        TrackDStats.record(activity, recorder.end())
        TrackDWidgets.updateAll(activity)
    }

    /** True when reading aloud should continue in the background (setting on, free for everyone): the reader then skips its pause. */
    fun keepPlaying(): Boolean = ui.ttsActive.value && prefs.backgroundTts

    fun close() {
        onPause()
        if (TtsBridge.controls === controls) TtsBridge.controls = null
        ReadAloudService.stop(activity)
        runCatching { probe?.shutdown() }
        exportJob?.cancel()
    }

    /** ReaderHost.trackD(action) from the overlay menu / TTS bar. */
    fun open(action: String) {
        when (action) {
            "ai" -> { ai.value = baseAi(null); sheet.value = Sheet.AI }
            "listen" -> { loadVoices(); sheet.value = Sheet.LISTEN }
            "stats" -> sheet.value = Sheet.STATS
        }
    }

    fun openAi(selection: String) { ai.value = baseAi(selection); sheet.value = Sheet.AI }

    // ------------------------------------------------------------------------------------------------ TTS
    fun ttsConfig(): TtsConfig = TtsConfig(
        lexicon = Lexicon(prefs.lexicon),
        skipFootnotes = prefs.skipFootnotes,
        skipHeadings = prefs.skipHeadings,
        langSwitch = prefs.langSwitch,
        sentenceHighlight = prefs.sentenceHighlight,
        voiceFor = { l -> if (l == null || l.substringBefore('-') == (lang ?: "ar").substringBefore('-')) prefs.bookVoice(book.id).ifBlank { if (l?.startsWith("ar") != false) prefs.defaultArabicVoice else "" }.ifBlank { null } else null },
    )

    private fun fadeVolume(): Float {
        val end = tts?.endAt ?: 0L
        if (!prefs.sleepFade || end <= 0) return 1f
        val left = end - System.currentTimeMillis()
        return if (left < 45_000) (left / 45_000f).coerceIn(0.15f, 1f) else 1f
    }

    private fun onSpoken(loc: Locator) {
        val h = loc.href.toString().substringBefore('#')
        val start = sleepChapterHref
        if (start != null && h != start) { sleepChapterHref = null; activity.runOnUiThread { host.ttsStop() } }
        ReadAloudService.update()
    }

    private var wasActive = false
    private fun onTtsState(active: Boolean, playing: Boolean) {
        if (active && !wasActive) {
            prefs.bookRate(book.id).takeIf { it > 0f }?.let { tts?.rate = it }
            runCatching { TrackDModes.onTtsStarted() }
        }
        wasActive = active
        // Background service + lock screen when the setting is on (free for everyone); otherwise foreground with the screen kept on.
        if (active && playing) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (active && prefs.backgroundTts) { if (ReadAloudService.instance == null) ReadAloudService.start(activity) else ReadAloudService.update() }
        else if (!active) { ReadAloudService.stop(activity); sleepChapterHref = null }
    }

    private val controls = object : TtsControls {
        override val playing get() = ui.ttsPlaying.value
        override val title get() = book.title
        override val subtitle get() = ui.chapter.value.ifBlank { book.author.orEmpty() }
        override fun toggle() = activity.runOnUiThread { host.ttsToggle() }
        override fun next() = activity.runOnUiThread { host.ttsNext() }
        override fun prev() = activity.runOnUiThread { host.ttsPrev() }
        override fun stop() = activity.runOnUiThread { host.ttsStop() }
    }

    private val voices = mutableStateOf<List<VoiceInfo>>(emptyList())
    private fun loadVoices() {
        val engine = tts?.engine
        if (engine != null) { voices.value = toInfo(engine.voices.orEmpty()); return }
        if (probe == null) probe = TextToSpeech(activity.applicationContext) { st -> if (st == TextToSpeech.SUCCESS) activity.runOnUiThread { voices.value = toInfo(probe?.voices.orEmpty()) } }
    }

    private fun toInfo(vs: Collection<android.speech.tts.Voice>): List<VoiceInfo> {
        val l = (lang ?: "ar").substringBefore('-')
        val infos = vs.map { v -> VoiceInfo(v.name, v.locale.toLanguageTag(), v.quality, v.isNetworkConnectionRequired, v.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true) }
        return VoiceRanker.rank(infos.filter { it.installed }, l)
    }

    // ListenActions
    override fun setVoice(name: String, forBook: Boolean) { if (forBook) prefs.setBookVoice(book.id, name) else prefs.defaultArabicVoice = name; listenTick.intValue++ }
    override fun testVoice(name: String) {
        val e = tts?.engine ?: probe ?: return
        e.voices?.firstOrNull { it.name == name }?.let { e.voice = it }
        e.speak(activity.getString(R.string.d_voice_sample), TextToSpeech.QUEUE_FLUSH, null, "test")
    }
    override fun installVoices() { runCatching { activity.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { runCatching { activity.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) } } }
    override fun setBookRate(rate: Float) { prefs.setBookRate(book.id, rate); tts?.rate = rate; listenTick.intValue++ }
    override fun setLangSwitch(v: Boolean) { prefs.langSwitch = v; listenTick.intValue++ }
    override fun setSkipNotes(v: Boolean) { prefs.skipFootnotes = v; listenTick.intValue++ }
    override fun setSkipHeadings(v: Boolean) { prefs.skipHeadings = v; listenTick.intValue++ }
    override fun setSentenceHl(v: Boolean) { prefs.sentenceHighlight = v; listenTick.intValue++ }
    override fun setBackground(v: Boolean) { prefs.backgroundTts = v; listenTick.intValue++; TrackDPermissions.askNotifications(activity) }
    override fun sleep(minutes: Int) { sleepChapterHref = null; host.ttsTimer(minutes); listenTick.intValue++ }
    override fun sleepEndOfChapter() {
        host.ttsTimer(0)
        sleepChapterHref = ui.locator.value?.href?.toString()?.substringBefore('#')
        if (!ui.ttsActive.value) host.ttsStart()
        listenTick.intValue++
    }
    override fun setFade(v: Boolean) { prefs.sleepFade = v; listenTick.intValue++ }
    override fun addLex(word: String, say: String) { prefs.setLexicon(prefs.lexicon.filter { it.word != word } + LexEntry(word, say)); listenTick.intValue++ }
    override fun removeLex(word: String) { prefs.setLexicon(prefs.lexicon.filter { it.word != word }); listenTick.intValue++ }
    override fun cancelExport() { exportJob?.cancel(); exportProgress.value = null }
    override fun export() {
        val t = text ?: return
        val href = ui.locator.value?.href?.toString()?.substringBefore('#') ?: return
        exportResult.value = null; exportProgress.value = 0f
        exportJob = activity.lifecycleScope.launch {
            val units = t.chapter(href)
            val sentences = units.flatMap { u -> Sentences.ranges(u.text).map { r -> u.text.substring(r.first, r.last + 1) } }
            val name = listOf(book.title, ui.chapter.value).filter { it.isNotBlank() }.joinToString(" - ")
            val r = runCatching {
                AudioExport(activity).export(name, sentences, lang, prefs.bookVoice(book.id).ifBlank { prefs.defaultArabicVoice }, tts?.rate ?: 1f, Lexicon(prefs.lexicon)) { p -> exportProgress.value = p }
            }.getOrNull()
            exportProgress.value = null
            exportResult.value = if (r != null) activity.getString(R.string.d_export_done, "Music/Sutoor/${r.name}") else activity.getString(R.string.d_export_failed)
        }
    }

    // ------------------------------------------------------------------------------------------------ AI
    private fun baseAi(selection: String?): AiSheetModel = AiSheetModel(
        selection = selection, chapter = ui.chapter.value, used = engine.client.usedToday(), limit = engine.client.limit(),
        plus = true, targetLang = targetFor(selection),
    )

    private fun targetFor(sel: String?): String = when {
        sel != null && LangSwitch.dominant(sel) == LangSwitch.Script.ARABIC -> prefs.aiTargetLang.ifBlank { "English" }
        else -> "Arabic"
    }

    private fun runAi(task: AiTask, input: String) {
        val base = ai.value.copy(task = task, outcome = null)
        val needsInput = (task == AiTask.ASK || (task == AiTask.WHO && base.selection.isNullOrBlank())) && input.isBlank()
        if (needsInput) { ai.value = base; return }
        ai.value = base.copy(busy = true)
        aiJob?.cancel()
        aiJob = activity.lifecycleScope.launch {
            val prog = ui.progression.value
            val out: AiOutcome = runCatching {
                when (task) {
                    AiTask.EXPLAIN -> engine.explain(input, prog, false)
                    AiTask.SIMPLIFY -> engine.explain(input, prog, true)
                    AiTask.TRANSLATE -> engine.translate(input, base.targetLang)
                    AiTask.SUMMARY -> engine.summary(ui.locator.value?.href?.toString() ?: "")
                    AiTask.ASK -> engine.ask(input, prog, base.spoilerFree)
                    AiTask.WHO -> engine.who(input, prog)
                    AiTask.QUIZ -> engine.quiz(quotes().map { it.text })
                    AiTask.PREVIOUSLY -> engine.previously(prog)
                    AiTask.OUTLINE -> { shareOutline(); AiOutcome(activity.getString(R.string.d_ai_outline) + " ✓") }
                }
            }.getOrElse { AiOutcome("", error = it.message ?: "error") }
            ai.value = ai.value.copy(busy = false, outcome = out, used = engine.client.usedToday(), limit = engine.client.limit())
        }
    }

    private fun quotes(): List<Outline.Quote> = runCatching { app.repo.annotations(book.id) }.getOrDefault(emptyList())
        .filter { it.kind != AnnKind.BOOKMARK && !it.text.isNullOrBlank() }
        .map { Outline.Quote(it.chapter, it.text.orEmpty(), it.note, (it.progression * ui.totalPositions.intValue).toInt().coerceAtLeast(1), it.progression) }

    private suspend fun shareOutline() {
        val chapters = ui.toc.value.filter { it.first == 0 }.map { (it.second.title ?: "") to it.second.url().toString().substringBefore('#') }.filter { it.first.isNotBlank() }
        val md = engine.outline(book.title, book.author, chapters, quotes(), if (arabicUi) "ص" else "p.")
        TextActions.share(activity, md, book.title)
    }

    /** #104 after N days away, a short recap (on-device offline, AI when a provider is set). */
    private fun maybePreviously() {
        val last = prefs.lastOpenedBook(book.id)
        if (last <= 0 || !prefs.aiEnabled || fixed || book.progression < 0.02) return
        val days = (System.currentTimeMillis() - last) / 86_400_000L
        if (days < prefs.previouslyDays) return
        activity.lifecycleScope.launch {
            snapshotFlow { ui.totalPositions.intValue }.first { it > 0 }
            if (sheet.value == Sheet.NONE) { ai.value = baseAi(null); sheet.value = Sheet.AI; runAi(AiTask.PREVIOUSLY, "") }
        }
    }

    // ------------------------------------------------------------------------------------------------ UI
    @Composable
    private fun Theme(content: @Composable () -> Unit) {
        val at = app.prefs.app.value
        val teal = at.appTheme == "teal" || at.appTheme == "classic"
        SutoorTheme(appTheme = at.appTheme, accent = at.accent, forceDark = if (teal) null else ReaderThemes.byId(app.prefs.reader.value.themeId).dark) { content() }
    }

    @Composable
    private fun Overlay() {
        Box(Modifier.fillMaxSize()) {
            if (ui.controls.value && !ui.ttsActive.value && !fixed) TimeLeftChip(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp))
        }
        when (sheet.value) {
            Sheet.NONE -> {}
            Sheet.AI -> GlassSheet(onDismiss = { sheet.value = Sheet.NONE; aiJob?.cancel() }) {
                AiSheetContent(
                    ai.value,
                    onRun = ::runAi,
                    onPage = { p -> host.goToPosition(p); sheet.value = Sheet.NONE },
                    onCopy = { host.copyText(it) },
                    onTranslatorApp = { host.translate(it) },
                    onSpoilerFree = { ai.value = ai.value.copy(spoilerFree = it) },
                )
            }
            Sheet.LISTEN -> GlassSheet(onDismiss = { sheet.value = Sheet.NONE }, skipPartiallyExpanded = true) {
                listenTick.intValue
                val m = ListenModel(
                    lang = lang ?: "ar", voices = voices.value, defaultVoice = prefs.defaultArabicVoice, bookVoice = prefs.bookVoice(book.id),
                    bookRate = prefs.bookRate(book.id).takeIf { it > 0 } ?: (tts?.rate ?: 1f),
                    langSwitch = prefs.langSwitch, skipNotes = prefs.skipFootnotes, skipHeadings = prefs.skipHeadings, sentenceHl = prefs.sentenceHighlight,
                    background = prefs.backgroundTts, plus = true, sleepEndAt = ui.ttsEndAt.longValue, sleepChapter = sleepChapterHref != null,
                    sleepFade = prefs.sleepFade, lexicon = prefs.lexicon, exportProgress = exportProgress.value, exportResult = exportResult.value,
                )
                Column(Modifier.verticalScroll(rememberScrollState())) { ListenContent(m, this@TrackDReader, inBook = true) }
            }
            Sheet.STATS -> GlassSheet(onDismiss = { sheet.value = Sheet.NONE }) {
                val s = remember { TrackDStats.bookStats(activity, book.id, ui.progression.value, ui.totalPositions.intValue) }
                Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
                    BookStatsCard(s)
                    Spacer(Modifier.height(10.dp))
                    TimeLeftChip(Modifier)
                }
            }
        }
    }

    @Composable
    private fun TimeLeftChip(modifier: Modifier) {
        val pos = ui.position.intValue
        val hrefs = ui.positionHrefs.value
        if (hrefs.isEmpty() || pos <= 0) return
        val c = Glass.colors
        val chapterLeft = remember(pos, hrefs) { TrackDStats.minutesLeft(activity, SessionMath.positionsLeftInChapter(hrefs, pos), lang, fixed) }
        val bookLeft = remember(pos, hrefs) { TrackDStats.minutesLeft(activity, hrefs.size - pos, lang, fixed) }
        Text(
            stringResource(R.string.d_left_chapter, chapterLeft) + " · " + stringResource(R.string.d_left_book, bookLeft),
            style = Glass.type.caption, color = c.text,
            modifier = modifier.clip(RoundedCornerShape(50)).background(c.tintStrong).padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
