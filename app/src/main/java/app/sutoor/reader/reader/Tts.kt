package app.sutoor.reader.reader

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.sutoor.reader.tts.LangSwitch
import app.sutoor.reader.tts.Sentences
import app.sutoor.reader.tts.TtsConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.content.Content
import org.readium.r2.shared.publication.services.content.content
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * Read aloud: system TextToSpeech voices over Readium's content iterator.
 * [track-d] 1.0: sentence-level highlighting (#92), user pronunciation lexicon (#93), voice per book / per paragraph
 * language (#91, #97), skipping footnotes and headings (#90), speeds up to 3×, and background playback through
 * ReadAloudService (#94) when background reading is on — free for everyone. Public API is unchanged for the reader.
 */
class ReaderTts(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onSegment: (Locator) -> Unit,
    private val onState: (active: Boolean, playing: Boolean) -> Unit,
) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private val ready = CompletableDeferred<Boolean>()
    private val waiting = ConcurrentHashMap<String, (Unit) -> Unit>()
    private var iterator: Content.Iterator? = null
    private data class Item(val locator: Locator, val text: String)
    private val segments = mutableListOf<Item>()
    private var index = 0
    private var job: Job? = null
    private var timerJob: Job? = null
    private var bookLang: String? = null
    private var currentLang: String? = null
    var active = false; private set
    var playing = false; private set
    var rate = 1f
    var pitch = 1f
    var endAt = 0L; private set
    /** [track-d] Read on every item, so settings changes apply immediately. */
    var config: () -> TtsConfig = { TtsConfig() }
    /** [track-d] Volume 0..1 read before every chunk (sleep-timer fade-out). */
    var volume: () -> Float = { 1f }
    /** [track-d] Called with every spoken locator before it is read (end-of-chapter sleep timer, media session). */
    var onSpoken: (Locator) -> Unit = {}
    /** Text of the item being spoken (for the media notification). */
    val currentText: String get() = segments.getOrNull(index)?.text.orEmpty()

    override fun onInit(status: Int) {
        val t = tts
        if (status == TextToSpeech.SUCCESS && t != null) {
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { utteranceId?.let { waiting.remove(it)?.invoke(Unit) } }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { utteranceId?.let { waiting.remove(it)?.invoke(Unit) } }
                override fun onError(utteranceId: String?, errorCode: Int) { utteranceId?.let { waiting.remove(it)?.invoke(Unit) } }
            })
            ready.complete(true)
        } else ready.complete(false)
    }

    /** Start reading [pub] from [from] (null = start of the book). Returns false when content cannot be voiced (e.g. PDF). */
    fun start(pub: Publication, from: Locator?, language: String?): Boolean {
        val content = runCatching { pub.content(from) }.getOrNull() ?: return false
        if (tts == null) tts = app.sutoor.reader.tts.GoogleNeuralTts.createEngine(context, this)
        stopSpeech()
        iterator = content.iterator()
        segments.clear(); index = 0
        bookLang = language; currentLang = null
        active = true
        scope.launch {
            if (ready.await()) applyLanguage(language)
        }
        play()
        return true
    }

    private var useCloudFallback = false
    private var cloudPlayer: android.media.MediaPlayer? = null

    /** Voice for [lang]: Google Speech Services best voice first, else automatic Google Neural Cloud TTS fallback. */
    private fun applyLanguage(lang: String?) {
        val t = tts ?: return
        if (lang == currentLang && currentLang != null) return
        currentLang = lang
        useCloudFallback = false
        runCatching {
            val wanted = config().voiceFor(lang)
            val voice = wanted?.takeIf { it.isNotBlank() }?.let { n -> t.voices?.firstOrNull { it.name == n } }
            if (voice != null) {
                t.voice = voice
            } else {
                val ok = app.sutoor.reader.tts.GoogleNeuralTts.selectBestVoice(t, lang ?: "ar")
                if (!ok) useCloudFallback = true
            }
        }.onFailure { useCloudFallback = true }
    }

    fun play() {
        if (!active) return
        playing = true; publish()
        job?.cancel()
        job = scope.launch {
            if (!ready.await()) { stop(); return@launch }
            while (isActive && playing) {
                if (endAt > 0 && System.currentTimeMillis() >= endAt) { stop(); break }
                if (index >= segments.size && !fetchMore()) { stop(); break }
                val item = segments[index]
                val cfg = config()
                onSegment(item.locator); onSpoken(item.locator)
                if (cfg.langSwitch) applyLanguage(LangSwitch.languageFor(item.text, bookLang))
                tts?.setSpeechRate(rate); tts?.setPitch(pitch)
                for (chunk in TtsText.split(cfg.lexicon.apply(item.text))) { if (!isActive || !playing) break; speak(chunk) }
                if (isActive && playing) index++
            }
        }
    }

    fun pause() { playing = false; stopSpeech(); job?.cancel(); publish() }
    fun toggle() { if (playing) pause() else play() }
    fun next() { if (!active) return; stopSpeech(); index++; if (playing) play() }
    fun prev() { if (!active) return; stopSpeech(); index = (index - 1).coerceAtLeast(0); if (playing) play() }

    fun stop() {
        playing = false; active = false
        job?.cancel(); timerJob?.cancel(); endAt = 0
        stopSpeech(); iterator = null; segments.clear(); index = 0
        publish()
    }

    fun setTimer(minutes: Int) {
        timerJob?.cancel()
        endAt = if (minutes <= 0) 0 else System.currentTimeMillis() + minutes * 60_000L
        if (endAt > 0) timerJob = scope.launch { delay(minutes * 60_000L); stop() }
    }

    /** [track-d] Available voices of the engine (for the voices manager #91). */
    fun voices(): List<android.speech.tts.Voice> = runCatching { tts?.voices?.toList() }.getOrNull().orEmpty()
    val engine: TextToSpeech? get() = tts

    fun shutdown() { stop(); runCatching { tts?.shutdown() }; tts = null }

    private fun publish() = onState(active, playing)

    private fun stopSpeech() {
        runCatching { tts?.stop() }
        runCatching { cloudPlayer?.stop(); cloudPlayer?.release() }
        cloudPlayer = null
        waiting.values.toList().forEach { it(Unit) }
        waiting.clear()
    }

    private suspend fun fetchMore(): Boolean {
        val iter = iterator ?: return false
        repeat(80) {
            val el = runCatching { iter.nextOrNull() }.getOrNull() ?: return index < segments.size
            if (el is Content.TextElement) {
                val cfg = config()
                // Role names from Readium (Heading/Body/Footnote/Quote) — matched by name to stay API-tolerant.
                val role = el.role::class.simpleName.orEmpty()
                val skip = (cfg.skipFootnotes && role.contains("Footnote", ignoreCase = true)) || (cfg.skipHeadings && role.contains("Heading", ignoreCase = true))
                if (!skip) el.segments.forEach { s ->
                    val text = s.text
                    if (text.isBlank()) return@forEach
                    if (!cfg.sentenceHighlight) { segments += Item(s.locator, text); return@forEach }
                    for (r in Sentences.ranges(text)) {
                        val sentence = text.substring(r.first, r.last + 1)
                        val before = (s.locator.text.before.orEmpty() + text.substring(0, r.first)).takeLast(80)
                        val after = (text.substring(r.last + 1) + s.locator.text.after.orEmpty()).take(80)
                        segments += Item(s.locator.copy(text = Locator.Text(before = before, highlight = sentence, after = after)), sentence)
                    }
                }
                if (index < segments.size) return true
            }
        }
        return index < segments.size
    }

    private suspend fun speak(text: String) {
        if (useCloudFallback) {
            val lang = currentLang ?: bookLang ?: if (text.any { it in '\u0600'..'\u06FF' }) "ar" else "en"
            for (part in app.sutoor.reader.tts.GoogleNeuralTts.splitForCloud(text)) {
                if (!playing) break
                app.sutoor.reader.tts.GoogleNeuralTts.speakCloudChunk(context, part, lang, rate) { cloudPlayer = it }
            }
            return
        }
        suspendCancellableCoroutine { cont ->
            val id = UUID.randomUUID().toString()
            waiting[id] = { if (cont.isActive) cont.resume(Unit) }
            cont.invokeOnCancellation { waiting.remove(id); runCatching { tts?.stop() } }
            val params = android.os.Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume().coerceIn(0f, 1f)) }
            val r = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, id) ?: TextToSpeech.ERROR
            if (r != TextToSpeech.SUCCESS) waiting.remove(id)?.invoke(Unit)
        }
    }
}
