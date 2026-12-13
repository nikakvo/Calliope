// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import java.util.Locale
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import com.nikakvo.calliope.ttsservice.CalliopeCore
import com.nikakvo.calliope.ttsservice.UtterancePlan
import com.nikakvo.calliope.ttsservice.UtteranceRenderer
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Measured values of one test run (all real, from this run). */
data class TestResult(
    val firstAudioMs: Long,
    /** Time until the whole utterance was synthesized (synthesis runs ahead of playback). */
    val synthMs: Long,
    /** On-demand load of voices that were not warm (0 = all warm). */
    val voiceLoadMs: Long,
    val audioMs: Long,
    val outRate: Int,
    val pieces: List<String>,
    /** Phonemization of the first piece (ms, -1 = not measured). */
    val phonemizeMs: Double = -1.0,
    /** Inference of the first audio chunk (ms, -1 = not measured). */
    val firstChunkMs: Double = -1.0,
    /** Cleaning, splitting, language detection and normalization of the text (ms). */
    val planMs: Double = 0.0,
    val detectCalls: Int = 0,
    val detectUs: Long = 0,
) {
    val rtf: Double get() = if (audioMs > 0) synthMs.toDouble() / audioMs else 0.0
}

/** Plays an utterance through the same renderer the TTS service uses. */
class TestPlayer(private val core: CalliopeCore) {
    private val renderer = UtteranceRenderer(core)
    @Volatile private var active: AudioTrack? = null
    @Volatile private var stopAt = 0L

    /**
     * Silences playback at once: synthesis runs far ahead of playback, so cancelling
     * synthesis alone would let the buffered audio play to the end. Call it together
     * with cancelling the playing coroutine.
     */
    fun stopNow() {
        stopAt = SystemClock.elapsedRealtime()
        core.engineIfReady()?.cancelRunning()
        active?.let { t -> try { t.pause(); t.flush() } catch (_: IllegalStateException) {} }
    }

    /** Writes all of [pcm] without blocking, so a stop is noticed within ~10 ms. */
    private suspend fun writeAll(track: AudioTrack, pcm: ByteArray) {
        var off = 0
        while (off < pcm.size) {
            currentCoroutineContext().ensureActive()
            val n = track.write(pcm, off, pcm.size - off, AudioTrack.WRITE_NON_BLOCKING)
            if (n < 0) throw IllegalStateException("audio output error $n")
            off += n
            if (n == 0) delay(10)
        }
    }

    fun plan(text: String, family: String): UtterancePlan? {
        val main = core.voiceForLanguage(family) ?: return null
        return renderer.plan(text, main)
    }

    /**
     * Reads [text] with exactly [v] (installed voice or a waiting update), for old/new
     * comparisons and the voice Sample. A voice that is not loaded loads on demand.
     */
    suspend fun playVoice(
        v: com.nikakvo.calliope.engine.VoiceInfo, text: String,
        onLoadStart: (List<String>) -> Unit = {}, onFirstAudio: (Long) -> Unit = {},
    ): TestResult = play(renderer.planSingle(text, v), onLoadStart, onFirstAudio = onFirstAudio)

    /**
     * [onWord] gets the original text range of each word when playback reaches it
     * (the same word timing the TTS service reports with rangeStart), and null at the end.
     */
    suspend fun play(
        plan: UtterancePlan, onLoadStart: (List<String>) -> Unit = {},
        onWord: ((IntRange?) -> Unit)? = null, onFirstAudio: (Long) -> Unit,
    ): TestResult = withContext(Dispatchers.IO) {
        val rate = plan.outRate
        val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(minBuf, rate / 5 * 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        var first = -1L
        var bytes = 0L
        val synthEnd = java.util.concurrent.atomic.AtomicLong(0)
        var loadMs = 0L
        val stats = com.nikakvo.calliope.ttsservice.RenderStats()
        var completed = false
        val pending = java.util.concurrent.ConcurrentLinkedQueue<com.nikakvo.calliope.ttsservice.WordRange>()
        // Fires each word when the playback position reaches its frame
        val wordJob = if (onWord == null) null else launch {
            while (true) {
                val head = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                var last: com.nikakvo.calliope.ttsservice.WordRange? = null
                while (true) {
                    val w = pending.peek() ?: break
                    if (w.frame > head) break
                    last = pending.poll()
                }
                last?.let { onWord(it.start until it.end) }
                delay(25)
            }
        }
        try {
            active = track
            track.play()
            val t0 = SystemClock.elapsedRealtime()
            renderer.render(plan, 1f, 1f, onVoiceLoad = { loadMs = it }, onSynthesisDone = {
                synthEnd.set(SystemClock.elapsedRealtime() - t0)
            }, stats = stats, onVoiceLoadStart = onLoadStart).collect { a ->
                currentCoroutineContext().ensureActive()
                if (first < 0 && !a.silence) {
                    first = SystemClock.elapsedRealtime() - t0
                    onFirstAudio(first)
                }
                if (onWord != null) pending.addAll(a.words)
                bytes += a.pcm.size
                writeAll(track, a.pcm)
            }
            // Let the last buffer play out
            val totalFrames = (bytes / 2).toInt()
            while (track.playbackHeadPosition < totalFrames && track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                delay(20)
            }
            completed = true
        } finally {
            wordJob?.cancel()
            onWord?.invoke(null)
            active = null
            if (!completed) {
                // stop() on a streaming track plays out what is buffered: pause + flush first
                try { track.pause(); track.flush() } catch (_: IllegalStateException) {}
                if (stopAt > 0) Log.i(TAG, "stop: silent ${SystemClock.elapsedRealtime() - stopAt} ms after Stop")
            }
            track.stop()
            track.release()
            stopAt = 0L
        }
        TestResult(
            firstAudioMs = first,
            synthMs = synthEnd.get(),
            voiceLoadMs = loadMs,
            audioMs = bytes * 1000 / 2 / rate,
            outRate = rate,
            pieces = plan.pieces.map { "${it.voice.key}: ${it.piece.text}" },
            phonemizeMs = stats.phonemizeMs,
            firstChunkMs = stats.firstChunkMs,
            planMs = plan.planMs,
            detectCalls = plan.detection?.detectorCalls ?: 0,
            detectUs = (plan.detection?.detectorNanos ?: 0) / 1000,
        )
    }
}

private const val TAG = "CalliopeTest"

/** "First audio X ms = load + phonemize + first chunk" (all measured in this run). */
fun firstAudioLine(r: TestResult): String {
    val parts = ArrayList<String>()
    if (r.voiceLoadMs > 0) parts += "voice load ${r.voiceLoadMs}"
    if (r.phonemizeMs >= 0) parts += "phonemize ${Math.round(r.phonemizeMs)}"
    if (r.firstChunkMs >= 0) parts += "first chunk ${Math.round(r.firstChunkMs)}"
    return "First audio: ${r.firstAudioMs} ms" + if (parts.isNotEmpty()) " (${parts.joinToString(" + ")} ms)" else ""
}

/**
 * Voice card Sample: one short sentence of the voice's language through the engine
 * (current speaker, rate 1.0). Without a sentence for the language, the voice's
 * recorded Hugging Face sample (samples/speaker_0.mp3) is played instead.
 */
class VoiceSampler(private val core: CalliopeCore, private val samples: SamplePlayer) {
    private val player = TestPlayer(core)

    /** Silences the engine sample (and the recorded one) at once. */
    fun stopNow() { player.stopNow(); samples.stop() }

    /** Plays the sample; [live] gets progress lines. Returns the measured result line. */
    suspend fun play(v: com.nikakvo.calliope.engine.VoiceInfo, live: (String) -> Unit): String {
        val sentence = core.sentences.short(v.family)
        if (sentence == null) {
            live("Loading the recorded sample...")
            val f = core.catalog.sampleMp3(v.key) ?: return "No example sentence and no recorded sample for this voice"
            samples.play("${v.key}#file", f.path)
            return "Recorded sample from Hugging Face (no example sentence for this language, nothing measured)"
        }
        val r = player.playVoice(v, sentence, onLoadStart = { live("Loading voice...") }) { ms -> live("First audio after $ms ms, playing...") }
        return firstAudioLine(r) + ", RTF ${"%.3f".format(Locale.US, r.rtf)}"
    }
}
