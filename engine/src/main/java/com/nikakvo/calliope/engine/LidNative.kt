// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

/** JNI bindings to fastText language identification (see src/main/cpp/lid_jni.cpp). */
object LidNative {
    init {
        System.loadLibrary("c++_shared")
        System.loadLibrary("calliope_lid")
    }

    /** Loads a fastText model; 0 when it cannot be loaded. */
    @JvmStatic external fun nLoad(path: String): Long

    /** Probability of each of [labels] (ISO codes as in the model), not renormalized. */
    @JvmStatic external fun nPredict(handle: Long, text: String, labels: Array<String>): FloatArray

    @JvmStatic external fun nFree(handle: Long)
}
