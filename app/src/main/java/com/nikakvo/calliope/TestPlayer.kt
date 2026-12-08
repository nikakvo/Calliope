// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import com.nikakvo.calliope.ttsservice.CalliopeCore
import com.nikakvo.calliope.ttsservice.UtterancePlan
import com.nikakvo.calliope.ttsservice.UtteranceRenderer
import kotlinx.coroutines.Dispatchers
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
) {
    val rtf: Double get() = if (audioMs > 0) synthMs.toDouble() / audioMs else 0.0
}

/** Plays an utterance through the same renderer the TTS service uses. */
class TestPlayer(private val core: CalliopeCore) {
    private val renderer = UtteranceRenderer(core)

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
    ): TestResult = play(renderer.planSingle(text, v), onLoadStart, onFirstAudio)

    suspend fun play(
        plan: UtterancePlan, onLoadStart: (List<String>) -> Unit = {}, onFirstAudio: (Long) -> Unit,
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
        try {
            track.play()
            val t0 = SystemClock.elapsedRealtime()
            renderer.render(plan, 1f, 1f, onVoiceLoad = { loadMs = it }, onSynthesisDone = {
                synthEnd.set(SystemClock.elapsedRealtime() - t0)
            }, stats = stats, onVoiceLoadStart = onLoadStart).collect { a ->
                if (first < 0 && !a.silence) {
                    first = SystemClock.elapsedRealtime() - t0
                    onFirstAudio(first)
                }
                bytes += a.pcm.size
                track.write(a.pcm, 0, a.pcm.size)
            }
            // Let the last buffer play out
            val totalFrames = (bytes / 2).toInt()
            while (track.playbackHeadPosition < totalFrames && track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                Thread.sleep(20)
            }
        } finally {
            track.stop()
            track.release()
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
        )
    }
}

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
        return firstAudioLine(r) + ", RTF ${"%.3f".format(r.rtf)}"
    }
}
