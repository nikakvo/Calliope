// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

/** JNI bindings to the Glas BG engine (see src/main/cpp/glas_jni.cpp). */
object GlasNative {
    init {
        System.loadLibrary("c++_shared")
        System.loadLibrary("onnxruntime")
        System.loadLibrary("calliope_glas")
    }

    /** [kind] = GlasKind.id; the arrays have one entry per speaker. */
    @JvmStatic external fun nCreate(
        kind: Int, dir: String, threads: Int, configKeys: Array<String>, configValues: Array<String>,
        textIds: LongArray, soundIds: LongArray, meanHz: FloatArray, gainDb: FloatArray,
    ): Long

    /** Prepares one sentence; returns the samples of every token, or null when cancelled. */
    @JvmStatic external fun nStart(
        handle: Long, ids: LongArray, word: IntArray, syllable: IntArray, wordSpace: BooleanArray,
        speaker: Int, speed: Float, streaming: Boolean,
    ): IntArray?

    /** Next audio of the sentence, null at its end and after a cancel. */
    @JvmStatic external fun nNext(handle: Long): FloatArray?

    /** Stops the running synthesis (any thread) until [nReset]. */
    @JvmStatic external fun nCancel(handle: Long)

    @JvmStatic external fun nReset(handle: Long)

    @JvmStatic external fun nFree(handle: Long)

    @JvmStatic external fun nStressCreate(model: String): Long

    /** Stressed vowels of every word: bit v = vowel v (0-based). */
    @JvmStatic external fun nStress(
        handle: Long, ids: LongArray, tokenWord: LongArray, words: Int, letters: Int, chars: LongArray,
        vowels: Int, vowelPos: LongArray, vowelMask: BooleanArray, capital: FloatArray,
    ): IntArray

    @JvmStatic external fun nStressFree(handle: Long)
}
