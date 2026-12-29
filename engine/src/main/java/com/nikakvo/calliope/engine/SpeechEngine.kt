// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

import kotlinx.coroutines.flow.Flow

/** Mono float PCM from one synthesis call. */
class PcmChunk(
    val samples: FloatArray,
    val sampleRate: Int,
    /** Time the native synthesis call for this chunk took (ms). */
    val engineMs: Double = 0.0,
    /** CPU the engine thread ran on for this chunk. */
    val cpu: Int = -1,
    /** Phonemization and setup time before the first chunk (ms); only set on the first chunk. */
    val startMs: Double = 0.0,
    /**
     * Set on the chunk that starts a sentence of the text: its phoneme codepoints and
     * the samples of each (same length), see [com.nikakvo.calliope.text.PhonemeWords].
     */
    val phonemes: IntArray? = null,
    val alignments: IntArray? = null,
    /** Japanese and Korean, with [phonemes]: how many sounds a word has. The letters do not tell. */
    val soundsOf: ((String) -> Int)? = null,
    /** With [phonemes]: the codepoints of all parts of the text after this one; null when the engine does not know them. */
    val ahead: IntArray? = null,
)

data class SynthOptions(
    /** Multiplies the voice's own length scale (2.0 = half speed). */
    val lengthFactor: Float = 1f,
    val speaker: Int = 0,
    /** Chunked decoding: first audio early (used for the first piece of an utterance). */
    val streaming: Boolean = false,
    /** The text ends its sentence (false = the sentence goes on after it). */
    val endsSentence: Boolean = true,
)

/** A text-to-speech engine. The flow is cold and can be cancelled at any point. */
interface SpeechEngine {
    fun synthesize(text: String, voiceKey: String, options: SynthOptions): Flow<PcmChunk>
}
