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

    /** Reads [text] with exactly [v] (installed voice or a waiting update), for old/new comparisons. */
    suspend fun playVoice(v: com.nikakvo.calliope.engine.VoiceInfo, text: String): TestResult {
        core.preparePreview(v)
        return play(renderer.planSingle(text, v)) {}
    }

    suspend fun play(plan: UtterancePlan, onFirstAudio: (Long) -> Unit): TestResult = withContext(Dispatchers.IO) {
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
        try {
            track.play()
            val t0 = SystemClock.elapsedRealtime()
            renderer.render(plan, 1f, 1f, onVoiceLoad = { loadMs = it }, onSynthesisDone = {
                synthEnd.set(SystemClock.elapsedRealtime() - t0)
            }).collect { a ->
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
        )
    }
}
