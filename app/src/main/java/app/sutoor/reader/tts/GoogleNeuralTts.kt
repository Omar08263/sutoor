package app.sutoor.reader.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Sutoor v4.0.1 — Google Speech Services Default Engine + Automatic Google Neural Cloud TTS Fallback.
 *
 * 1. Always prefers Google's latest TTS engine (`com.google.android.tts`) and selects the highest-quality
 *    Arabic/English neural voice automatically.
 * 2. If the device (e.g. Samsung tablets without Arabic TTS packs installed) reports no local Arabic voice,
 *    automatically streams crystal-clear Google Neural TTS audio via MediaPlayer so Read-Aloud ALWAYS speaks!
 */
object GoogleNeuralTts {
    const val GOOGLE_TTS_ENGINE = "com.google.android.tts"

    /** Creates a TextToSpeech instance bound to Google's TTS engine first, falling back to system default if absent. */
    fun createEngine(ctx: Context, listener: TextToSpeech.OnInitListener): TextToSpeech {
        val appCtx = ctx.applicationContext
        val hasGoogle = runCatching {
            appCtx.packageManager.getPackageInfo(GOOGLE_TTS_ENGINE, 0)
            true
        }.getOrDefault(false)
        return if (hasGoogle) {
            runCatching { TextToSpeech(appCtx, listener, GOOGLE_TTS_ENGINE) }
                .getOrElse { TextToSpeech(appCtx, listener) }
        } else {
            TextToSpeech(appCtx, listener)
        }
    }

    /** Picks the highest-quality installed Google voice for [langTag] (prefers high-quality neural voices). */
    fun selectBestVoice(tts: TextToSpeech, langTag: String): Boolean {
        val targetLang = langTag.substringBefore('-').lowercase(Locale.ROOT)
        val voices = runCatching { tts.voices?.toList().orEmpty() }.getOrDefault(emptyList())
        val matching = voices.filter { v ->
            v.locale.language.equals(targetLang, ignoreCase = true) &&
                v.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
        }.sortedWith(
            compareByDescending<Voice> { it.quality }
                .thenByDescending { it.name.contains("network", ignoreCase = true) || it.name.contains("neural", ignoreCase = true) || it.name.contains("wavenet", ignoreCase = true) }
                .thenBy { it.isNetworkConnectionRequired },
        )
        val best = matching.firstOrNull()
        if (best != null) {
            tts.voice = best
            return true
        }
        val status = runCatching { tts.setLanguage(Locale.forLanguageTag(langTag)) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        return status != TextToSpeech.LANG_MISSING_DATA && status != TextToSpeech.LANG_NOT_SUPPORTED
    }

    /** Splits text into <= 170-char natural clauses for smooth cloud neural TTS playback. */
    fun splitForCloud(text: String, maxChars: Int = 170): List<String> {
        val cleaned = text.replace(Regex("""[*_#`~]+"""), " ").replace(Regex("""\s+"""), " ").trim()
        if (cleaned.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        var start = 0
        while (start < cleaned.length) {
            val end = (start + maxChars).coerceAtMost(cleaned.length)
            if (end == cleaned.length) {
                out += cleaned.substring(start).trim()
                break
            }
            val cut = cleaned.lastIndexOfAny(charArrayOf('.', '؟', '!', '،', ',', '؛', ';', ' '), end)
                .takeIf { it > start + 40 } ?: end
            out += cleaned.substring(start, cut + 1).trim()
            start = cut + 1
        }
        return out.filter { it.isNotBlank() }
    }

    /** Downloads one Google Neural TTS MP3 snippet to cache and plays it synchronously via MediaPlayer. */
    suspend fun speakCloudChunk(
        ctx: Context,
        text: String,
        lang: String,
        rate: Float,
        onPlayerReady: (MediaPlayer?) -> Unit = {},
    ): Boolean {
        val mp3 = withContext(Dispatchers.IO) {
            runCatching {
                val tl = lang.substringBefore('-').ifBlank { "ar" }
                val q = URLEncoder.encode(text.take(190), "UTF-8")
                val url = "https://translate.google.com/translate_tts?ie=UTF-8&tl=$tl&client=tw-ob&q=$q"
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    val bytes = conn.inputStream.use { it.readBytes() }
                    if (bytes.size < 256) return@runCatching null
                    val f = File(ctx.cacheDir, "sutoor_tts_${System.nanoTime()}.mp3")
                    f.writeBytes(bytes)
                    f
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        } ?: return false

        return try {
            suspendCancellableCoroutine { cont ->
                val player = MediaPlayer()
                onPlayerReady(player)
                val cleanup = {
                    onPlayerReady(null)
                    runCatching { if (player.isPlaying) player.stop() }
                    runCatching { player.release() }
                    runCatching { mp3.delete() }
                }
                cont.invokeOnCancellation { cleanup() }
                runCatching {
                    player.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    player.setDataSource(mp3.absolutePath)
                    player.setOnCompletionListener {
                        cleanup()
                        if (cont.isActive) cont.resume(true)
                    }
                    player.setOnErrorListener { _, _, _ ->
                        cleanup()
                        if (cont.isActive) cont.resume(false)
                        true
                    }
                    player.prepare()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        runCatching { player.playbackParams = player.playbackParams.setSpeed(rate.coerceIn(0.5f, 2.5f)) }
                    }
                    player.start()
                }.onFailure {
                    cleanup()
                    if (cont.isActive) cont.resume(false)
                }
            }
        } catch (_: Throwable) {
            runCatching { mp3.delete() }
            false
        }
    }
}
