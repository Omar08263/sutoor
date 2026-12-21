package app.sutoor.reader.v2

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Sutoor v4.0 — Procedural Low-Latency Sound Effects Engine (ZERO asset bloat, 100% pure Kotlin PCM).
 * Synthesizes gentle, refined luxury audio cues (Welcome chime, Page Turn brush, Golden Milestone chord,
 * Screen Lock tactile click, Chat Ping) and respects user toggle + Android silent/vibrate mode.
 */
enum class SoundCue { WELCOME, PAGE_TURN, MILESTONE, LOCK, CHAT_PING }

object SutoorSoundEngine {
    private const val PREFS = "sutoor_v4_sound"
    private const val KEY_ENABLED = "sound_enabled"
    const val SAMPLE_RATE = 22050

    fun isEnabled(ctx: Context): Boolean =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(ctx: Context, enabled: Boolean) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    /** Pure JVM-testable 16-bit mono PCM synthesizer for each cue. */
    fun synthesize(cue: SoundCue): ShortArray = when (cue) {
        SoundCue.WELCOME -> synthChord(doubleArrayOf(523.25, 659.25, 783.99, 1046.50), durationMs = 560, staggerMs = 75, gain = 0.24)
        SoundCue.MILESTONE -> synthChord(doubleArrayOf(587.33, 739.99, 880.00, 1174.66), durationMs = 480, staggerMs = 55, gain = 0.26)
        SoundCue.CHAT_PING -> synthChord(doubleArrayOf(880.0, 1318.51), durationMs = 240, staggerMs = 45, gain = 0.22)
        SoundCue.LOCK -> synthClick(freqHz = 940.0, durationMs = 70, gain = 0.20)
        SoundCue.PAGE_TURN -> synthPaperTurn(durationMs = 95, gain = 0.14)
    }

    private fun synthChord(freqs: DoubleArray, durationMs: Int, staggerMs: Int, gain: Double): ShortArray {
        val totalSamples = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(totalSamples)
        val staggerSamples = (SAMPLE_RATE * staggerMs) / 1000
        for (i in 0 until totalSamples) {
            var acc = 0.0
            for (n in freqs.indices) {
                val start = n * staggerSamples
                if (i < start) continue
                val t = (i - start).toDouble() / SAMPLE_RATE
                val attack = (t / 0.012).coerceAtMost(1.0)
                val decay = exp(-t * 5.2)
                val tone = sin(2.0 * PI * freqs[n] * t) + 0.25 * sin(4.0 * PI * freqs[n] * t)
                acc += tone * attack * decay
            }
            val scaled = (acc * gain / freqs.size.coerceAtLeast(1) * 32767.0).toInt().coerceIn(-32767, 32767)
            out[i] = scaled.toShort()
        }
        return out
    }

    private fun synthClick(freqHz: Double, durationMs: Int, gain: Double): ShortArray {
        val total = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(total)
        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 55.0)
            val s = sin(2.0 * PI * freqHz * t) * env * gain
            out[i] = (s * 32767.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthPaperTurn(durationMs: Int, gain: Double): ShortArray {
        val total = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(total)
        var seed = 0x5EED1234L
        var lp = 0.0
        for (i in 0 until total) {
            seed = (seed * 1664525L + 1013904223L) and 0xFFFFFFFFL
            val white = ((seed.toDouble() / 0xFFFFFFFFL) * 2.0) - 1.0
            lp = lp * 0.72 + white * 0.28
            val progress = i.toDouble() / total.coerceAtLeast(1)
            val bell = sin(PI * progress)
            out[i] = (lp * bell * gain * 32767.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    /** Plays a cue asynchronously without blocking the UI thread. Safe on silent/headless devices. */
    fun play(ctx: Context, cue: SoundCue) {
        if (!isEnabled(ctx)) return
        val am = runCatching { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }.getOrNull()
        if (am != null && am.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        thread(name = "sutoor-sfx", isDaemon = true) {
            runCatching {
                val pcm = synthesize(cue)
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep((pcm.size * 1000L / SAMPLE_RATE) + 80L)
                track.stop()
                track.release()
            }
        }
    }
}
