// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import com.nikakvo.calliope.engine.SynthOptions
import com.nikakvo.calliope.engine.VoiceInfo
import com.nikakvo.calliope.engine.audio.Pcm
import com.nikakvo.calliope.engine.audio.Resampler
import com.nikakvo.calliope.engine.audio.SilenceTrimmer
import com.nikakvo.calliope.text.LanguageRuns
import com.nikakvo.calliope.text.Piece
import com.nikakvo.calliope.text.UtterancePlanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

class PlannedPiece(val piece: Piece, val voice: VoiceInfo)

class UtterancePlan(val main: VoiceInfo, val pieces: List<PlannedPiece>) {
    /** One output rate per utterance: the highest rate of the voices used. */
    val outRate: Int = (pieces.maxOfOrNull { it.voice.sampleRate } ?: main.sampleRate)
    val voiceKeys get() = pieces.map { it.voice.id }.distinct()
}

/** 16-bit PCM for the framework; [piece] is the index of the piece it belongs to. */
class RenderedAudio(val pcm: ByteArray, val piece: Int, val silence: Boolean)

/** Measured values of one rendered utterance (filled while rendering). */
class RenderStats {
    @Volatile var engineMs = 0.0
    @Volatile var synthAudioMs = 0.0
    val cpus: MutableSet<Int> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    @Volatile var trimmedLeadMs = 0.0
    @Volatile var trimmedTrailMs = 0.0
}

/**
 * Turns text into audio for one utterance: cleanup, sentence split, language
 * runs, then per piece synthesis (the first piece streamed), silence trim,
 * resampling to the utterance rate (also used for pitch) and fixed pauses.
 * The returned flow synthesizes ahead of the consumer (look-ahead inside the
 * utterance) and stops at once when it is cancelled.
 */
class UtteranceRenderer(private val core: CalliopeCore) {

    fun plan(text: CharSequence, main: VoiceInfo): UtterancePlan {
        val planner = UtterancePlanner(runs = LanguageRuns(core.settings.minForeignWords))
        val pieces = planner.plan(text, core.scriptOf(main)).map { p ->
            PlannedPiece(p, core.voiceForScript(p.script, main))
        }
        return UtterancePlan(main, pieces)
    }

    /** Plan that reads everything with [voice] (old/new comparison of one voice). */
    fun planSingle(text: CharSequence, voice: VoiceInfo): UtterancePlan {
        val planner = UtterancePlanner(runs = LanguageRuns(core.settings.minForeignWords))
        return UtterancePlan(voice, planner.plan(text, core.scriptOf(voice)).map { PlannedPiece(it, voice) })
    }

    fun render(
        plan: UtterancePlan, speed: Float, pitch: Float, onVoiceLoad: (Long) -> Unit = {},
        onSynthesisDone: () -> Unit = {},
        stats: RenderStats? = null,
    ): Flow<RenderedAudio> = flow {
        val engine = core.engine()
        // Voices that are not warm load on demand; idle ones are unloaded by LRU
        val loadMs = core.acquire(plan.voiceKeys)
        if (loadMs > 0) onVoiceLoad(loadMs)
        val sentencePause = core.settings.sentencePauseMs
        for ((i, pp) in plan.pieces.withIndex()) {
            val voice = pp.voice
            // Pitch: synthesize slower by `pitch`, then play back faster by the same factor
            val speaker = core.settings.speakerFor(voice.key).coerceIn(0, maxOf(0, voice.numSpeakers - 1))
            val options = SynthOptions(lengthFactor = pitch / speed, speaker = speaker, streaming = i == 0)
            val resampler = Resampler(voice.sampleRate * pitch.toDouble(), plan.outRate.toDouble())
            val trimmer = SilenceTrimmer(voice.sampleRate)
            engine.synthesize(pp.piece.text, voice.id, options).collect { chunk ->
                if (stats != null) {
                    stats.engineMs += chunk.engineMs
                    stats.synthAudioMs += chunk.samples.size * 1000.0 / chunk.sampleRate
                    if (chunk.cpu >= 0) stats.cpus.add(chunk.cpu)
                }
                val kept = trimmer.push(chunk.samples)
                if (kept.isNotEmpty()) {
                    val out = resampler.process(kept)
                    if (out.isNotEmpty()) emit(RenderedAudio(Pcm.toPcm16(out), i, false))
                }
            }
            val tail = resampler.process(trimmer.finish()) + resampler.flush()
            if (stats != null) {
                stats.trimmedLeadMs += trimmer.trimmedLeading * 1000.0 / voice.sampleRate
                stats.trimmedTrailMs += trimmer.trimmedTrailing * 1000.0 / voice.sampleRate
            }
            if (tail.isNotEmpty()) emit(RenderedAudio(Pcm.toPcm16(tail), i, false))
            val next = plan.pieces.getOrNull(i + 1)
            val pauseMs = pauseAfter(pp.piece, next?.voice != null && next.voice.id != voice.id, sentencePause)
            if (pauseMs > 0) emit(RenderedAudio(Pcm.silence(plan.outRate, (pauseMs / speed).toInt()), i, true))
        }
        onSynthesisDone()
        if (core.engineConfigPurge()) engine.purge()
    }.buffer(Channel.UNLIMITED).flowOn(Dispatchers.Default)

    private fun pauseAfter(p: Piece, voiceSwitch: Boolean, sentencePause: Int): Int {
        if (p.continues && !voiceSwitch) return 0
        val t = p.text.trimEnd { it in CLOSERS }
        val last = t.lastOrNull() ?: return 0
        return when {
            last in ".!?\u2026" -> sentencePause
            last in ",;:" -> sentencePause / 2
            voiceSwitch -> 60
            p.endsSentence -> 100
            else -> 40
        }
    }

    companion object {
        private const val CLOSERS = "\"'\u201D\u2019\u201C\u00BB\u203A)]} "
    }
}
