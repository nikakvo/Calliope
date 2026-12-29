// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import com.nikakvo.calliope.engine.SynthOptions
import com.nikakvo.calliope.engine.VoiceInfo
import com.nikakvo.calliope.engine.audio.Pcm
import com.nikakvo.calliope.engine.audio.Resampler
import com.nikakvo.calliope.engine.audio.SilenceTrimmer
import com.nikakvo.calliope.engine.audio.TimeStretcher
import kotlin.math.abs
import com.nikakvo.calliope.text.MarkClock
import com.nikakvo.calliope.text.Marks
import com.nikakvo.calliope.text.Piece
import com.nikakvo.calliope.text.PieceWordTimer
import com.nikakvo.calliope.text.UtterancePlanner
import com.nikakvo.calliope.text.toSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

class PlannedPiece(val piece: Piece, val voice: VoiceInfo)

class UtterancePlan(
    val main: VoiceInfo, val pieces: List<PlannedPiece>,
    /** Language detection work for this utterance (null = not measured). */
    val detection: com.nikakvo.calliope.text.DetectionStats? = null,
    /** Time to clean, split, detect and rewrite the text (ms). */
    val planMs: Double = 0.0,
) {
    /** One output rate per utterance: the highest rate of the voices used. */
    val outRate: Int = (pieces.maxOfOrNull { it.voice.sampleRate } ?: main.sampleRate)
    val voiceKeys get() = pieces.map { it.voice.id }.distinct()
}

/** A spoken word: from [frame] of the utterance audio, original text [start] until [end]. */
class WordRange(val frame: Long, val start: Int, val end: Int)

/**
 * 16-bit PCM for the framework; [piece] is the index of the piece it belongs to. [words]
 * start in this audio or later: report them (rangeStart) before passing on the audio.
 */
class RenderedAudio(val pcm: ByteArray, val piece: Int, val silence: Boolean, val words: List<WordRange> = emptyList())

/** Measured values of one rendered utterance (filled while rendering). */
class RenderStats {
    @Volatile var engineMs = 0.0
    @Volatile var synthAudioMs = 0.0
    val cpus: MutableSet<Int> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    @Volatile var trimmedLeadMs = 0.0
    @Volatile var trimmedTrailMs = 0.0
    /** On-demand voice load before the first piece (ms, 0 = all voices were loaded). */
    @Volatile var loadMs = 0L
    /** Phonemization and setup of the first piece (ms, -1 = not reached). */
    @Volatile var phonemizeMs = -1.0
    /** Inference time of the first audio chunk, without phonemization (ms, -1 = not reached). */
    @Volatile var firstChunkMs = -1.0
    /** Time spent returning synthesis buffers to the system (all purges of the utterance, ms). */
    @Volatile var purgeMs = 0.0
}

/**
 * Turns text into audio for one utterance: cleanup, sentence split, language
 * runs, then per piece synthesis (the first piece streamed), silence trim,
 * resampling to the utterance rate, Sonic for fast speech and pitch, and fixed pauses.
 * The returned flow synthesizes ahead of the consumer (look-ahead inside the
 * utterance) and stops at once when it is cancelled.
 */
@androidx.media3.common.util.UnstableApi
class UtteranceRenderer(private val core: CalliopeCore, private val recordSpeed: Boolean = true) {

    fun plan(text: CharSequence, main: VoiceInfo): UtterancePlan {
        val t0 = System.nanoTime()
        val stats = com.nikakvo.calliope.text.DetectionStats()
        val pieces = UtterancePlanner().planMapped(text, core.languageContext(main), stats, core.rewriter()) {
            core.voiceForPiece(it.family, it.script, main).cutLongStart
        }.map { p ->
            PlannedPiece(p, core.voiceForPiece(p.family, p.script, main))
        }
        return UtterancePlan(main, pieces, stats, (System.nanoTime() - t0) / 1e6)
    }

    /** Plan that reads everything with [voice] (old/new comparison of one voice, voice Sample). */
    fun planSingle(text: CharSequence, voice: VoiceInfo): UtterancePlan {
        val t0 = System.nanoTime()
        val pieces = UtterancePlanner().planMapped(text, core.languageContext(voice, detect = false), null, core.rewriter()) { voice.cutLongStart }
            .map { PlannedPiece(it.copy(family = voice.family), voice) }
        return UtterancePlan(voice, pieces, null, (System.nanoTime() - t0) / 1e6)
    }

    fun render(
        plan: UtterancePlan, speed: Float, pitch: Float, onVoiceLoad: (Long) -> Unit = {},
        onSynthesisDone: () -> Unit = {},
        stats: RenderStats? = null,
        onVoiceLoadStart: (List<String>) -> Unit = {},
    ): Flow<RenderedAudio> = flow {
        val engine = core.engine()
        // Voices that are not loaded load on demand; idle ones past the warm limit are unloaded
        val keys = plan.voiceKeys
        keys.filter { !engine.isLoaded(it) }.takeIf { it.isNotEmpty() }?.let(onVoiceLoadStart)
        val loadMs = core.acquire(keys)
        stats?.loadMs = loadMs
        if (loadMs > 0) onVoiceLoad(loadMs)
        try {
            renderPieces(plan, speed, pitch, stats, warm = loadMs == 0L)
            onSynthesisDone()
        } finally {
            core.release(keys)
            // Return the synthesis buffers to the system also after a stop or an error
            if (core.engineConfigPurge()) withContext(NonCancellable) {
                val t = System.nanoTime(); engine.purge(); stats?.let { it.purgeMs += (System.nanoTime() - t) / 1e6 }
            }
        }
    }.buffer(Channel.UNLIMITED).flowOn(Dispatchers.Default)

    private suspend fun kotlinx.coroutines.flow.FlowCollector<RenderedAudio>.renderPieces(
        plan: UtterancePlan, speed: Float, pitch: Float, stats: RenderStats?, warm: Boolean,
    ) {
        val engine = core.engine()
        val sentencePause = core.settings.sentencePauseMs
        // Frames emitted so far (word positions are frames of the whole utterance)
        var frames = 0L
        // Words found but not yet handed out with audio
        var words = ArrayList<WordRange>()
        suspend fun send(pcm: ByteArray, piece: Int, silence: Boolean) {
            val w = if (words.isEmpty()) emptyList<WordRange>() else words.also { words = ArrayList() }
            emit(RenderedAudio(pcm, piece, silence, w))
            frames += pcm.size / 2
        }
        for ((i, pp) in plan.pieces.withIndex()) {
            val voice = pp.voice
            // Slow speech: Piper's own length_scale (most natural). Fast speech: Piper stops
            // shortening at about 1.9x (one frame per phoneme minimum), so Sonic does the
            // speed-up, and the pitch change too (keeps the duration exact).
            val speaker = core.settings.speakerFor(voice.key).coerceIn(0, maxOf(0, voice.numSpeakers - 1))
            val engineSpeed = minOf(speed, TimeStretcher.NATIVE_MAX_SPEED)
            val options = SynthOptions(lengthFactor = 1f / engineSpeed, speaker = speaker, streaming = i == 0, endsSentence = pp.piece.endsSentence)
            val resampler = Resampler(voice.sampleRate.toDouble(), plan.outRate.toDouble())
            // Piper slows down less than asked: length_scale L gives about 1 + 0.75 (L - 1) times
            // the duration (measured 1.71-1.75x for L = 2, 3.2x for L = 4); Sonic adds the rest
            // (Glas BG and TinyVoca voices keep the exact tempo)
            val stretchSpeed = if (speed >= TimeStretcher.NATIVE_MAX_SPEED || voice.exactTempo) speed / engineSpeed else {
                val l = 1f / engineSpeed
                (1f + 0.75f * (l - 1f)) / l
            }
            val stretcher = if (abs(stretchSpeed - 1f) > 0.01f || abs(pitch - 1f) > 0.01f) {
                TimeStretcher(plan.outRate, stretchSpeed, pitch)
            } else null
            fun out(pcm: ByteArray) = stretcher?.process(pcm) ?: pcm
            val trimmer = SilenceTrimmer(voice.sampleRate)
            val source = pp.piece.source
            var timer: PieceWordTimer? = null
            val pieceStart = frames
            var pieceSamples = 0L
            var pieceEngineMs = 0.0
            var firstChunk: Double? = null
            engine.synthesize(pp.piece.text, voice.id, options).collect { chunk ->
                pieceEngineMs += chunk.engineMs
                // Warm first chunk of the utterance (phonemization included)
                if (i == 0 && warm && firstChunk == null) firstChunk = chunk.engineMs
                if (stats != null) {
                    if (i == 0 && stats.phonemizeMs < 0) {
                        stats.phonemizeMs = chunk.startMs
                        stats.firstChunkMs = chunk.engineMs - chunk.startMs
                    }
                    stats.engineMs += chunk.engineMs
                    stats.synthAudioMs += chunk.samples.size * 1000.0 / chunk.sampleRate
                    if (chunk.cpu >= 0) stats.cpus.add(chunk.cpu)
                }
                val kept = trimmer.push(chunk.samples)
                // A chunk that starts a sentence carries its phoneme timing
                if (source != null && chunk.phonemes != null && chunk.alignments != null) {
                    val timing = timer ?: PieceWordTimer(pp.piece.text, chunk.soundsOf).also { timer = it }
                    val speedNow = if (stretcher != null) stretchSpeed else 1f
                    for (m in timing.nextSentence(chunk.phonemes!!, chunk.alignments!!, chunk.ahead).toSource(source)) {
                        val f = MarkClock.frame(pieceSamples + m.sample, trimmer.trimmedLeading, voice.sampleRate, plan.outRate, speedNow, pieceStart)
                        words.add(WordRange(f, m.start, m.end))
                    }
                }
                pieceSamples += chunk.samples.size
                if (kept.isNotEmpty()) {
                    val res = resampler.process(kept)
                    if (res.isNotEmpty()) {
                        val pcm = out(Pcm.toPcm16(res))
                        if (pcm.isNotEmpty()) send(pcm, i, false)
                    }
                }
            }
            // Speed of this voice on this phone (pieces of at least 0.3 s of audio)
            val pieceAudioMs = pieceSamples * 1000.0 / voice.sampleRate
            if (recordSpeed) core.speeds.record(voice.key, if (pieceAudioMs >= 300) pieceEngineMs / pieceAudioMs else null, firstChunk)
            // Return this piece's synthesis buffers before the next piece (lower peak memory)
            if (core.engineConfigPurge()) {
                val t = System.nanoTime(); engine.purge(); stats?.let { it.purgeMs += (System.nanoTime() - t) / 1e6 }
            }
            val tail = resampler.process(trimmer.finish()) + resampler.flush()
            if (stats != null) {
                stats.trimmedLeadMs += trimmer.trimmedLeading * 1000.0 / voice.sampleRate
                stats.trimmedTrailMs += trimmer.trimmedTrailing * 1000.0 / voice.sampleRate
            }
            val tailPcm = (if (tail.isNotEmpty()) out(Pcm.toPcm16(tail)) else ByteArray(0)) + (stretcher?.finish() ?: ByteArray(0))
            if (tailPcm.isNotEmpty()) send(tailPcm, i, false)
            val next = plan.pieces.getOrNull(i + 1)
            val pauseMs = pauseAfter(pp.piece, next?.voice != null && next.voice.id != voice.id, sentencePause)
            if (pauseMs > 0) send(Pcm.silence(plan.outRate, (pauseMs / speed).toInt()), i, true)
        }
    }

    private fun pauseAfter(p: Piece, voiceSwitch: Boolean, sentencePause: Int): Int {
        if (p.continues && !voiceSwitch) return 0
        val t = p.text.trimEnd { it in CLOSERS }
        val last = t.lastOrNull() ?: return 0
        return when {
            last in Marks.SENTENCE -> sentencePause
            last in Marks.CLAUSE -> sentencePause / 2
            voiceSwitch -> 60
            p.endsSentence -> 100
            else -> 40
        }
    }

    companion object {
        private const val CLOSERS = "\"'\u201D\u2019\u201C\u00BB\u203A)]} "
    }
}
