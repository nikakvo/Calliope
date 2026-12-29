// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

/** JNI bindings to the TinyVoca engine (see src/main/cpp/tiny_jni.cpp). */
object TinyNative {
    init {
        System.loadLibrary("c++_shared")
        System.loadLibrary("onnxruntime")
        System.loadLibrary("calliope_glas")
    }

    /** [styles]: the style files of a Canora voice, by speaker number; empty for the others. */
    @JvmStatic external fun nCreate(model: String, styles: Array<String>, threads: Int, configKeys: Array<String>, configValues: Array<String>): Long

    /** Speaks one sentence; returns the samples of every token, or null when cancelled. */
    @JvmStatic external fun nSpeak(handle: Long, ids: LongArray, stress: LongArray, speaker: Int, speed: Float, gainDb: Float): IntArray?

    /** The audio of the last [nSpeak]. */
    @JvmStatic external fun nAudio(handle: Long): FloatArray

    /** Stops the running synthesis (any thread) until [nReset]. */
    @JvmStatic external fun nCancel(handle: Long)

    @JvmStatic external fun nReset(handle: Long)

    @JvmStatic external fun nFree(handle: Long)

    /** A small model that reads text (word stress): numbers in, "logits" out. */
    @JvmStatic external fun nTextCreate(model: ByteArray): Long

    /** All answers for the sequence [ids] in a row. */
    @JvmStatic external fun nTextRun(handle: Long, ids: LongArray): FloatArray

    @JvmStatic external fun nTextFree(handle: Long)
}
