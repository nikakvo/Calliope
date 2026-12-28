// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

/** JNI bindings to libpiper (see src/main/cpp/calliope_jni.cpp). */
object PiperNative {
    init {
        System.loadLibrary("c++_shared")
        System.loadLibrary("onnxruntime")
        System.loadLibrary("piper")
        System.loadLibrary("calliope_jni")
    }

    @JvmStatic external fun nCreate(
        model: String, config: String, espeakData: String, threads: Int,
        configKeys: Array<String>, configValues: Array<String>,
    ): Long

    @JvmStatic external fun nDefaults(handle: Long): FloatArray

    @JvmStatic external fun nStart(
        handle: Long, text: String, speaker: Int, lengthScale: Float,
        noiseScale: Float, noiseW: Float, streaming: Boolean,
    ): Int

    @JvmStatic external fun nNext(handle: Long): FloatArray?
    /** Phoneme codepoints of the sentence the last [nNext] chunk started (null = none). */
    @JvmStatic external fun nLastPhonemes(handle: Long): IntArray?
    /** Samples per phoneme of [nLastPhonemes], same length (null = none). */
    @JvmStatic external fun nLastAlignments(handle: Long): IntArray?
    /** Adds the phoneme durations output to an older split encoder; null on success. */
    @JvmStatic external fun nAddAlignment(encoder: String): String?

    @JvmStatic external fun nCancel(handle: Long)

    @JvmStatic external fun nFree(handle: Long)

    /** Returns null on success, otherwise the error. */
    @JvmStatic external fun nSplit(model: String, encoder: String, decoder: String): String?

    /**
     * espeak-ng IPA of [text] with an espeak voice ("en-us"), words separated by spaces and, when it
     * is not 0, the sounds of a word by [separator]; null when there is no such voice.
     */
    @JvmStatic external fun nIpa(espeakData: String, voice: String, text: String, separator: Char): String?

    @JvmStatic external fun nPurge()

    @JvmStatic external fun nPinThread(cpus: IntArray): Boolean

    @JvmStatic external fun nCurrentCpu(): Int

    @JvmStatic external fun nVersion(): String
}
