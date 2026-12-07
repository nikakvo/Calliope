// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine.audio

object Pcm {
    /** Float [-1, 1] to 16-bit little-endian PCM bytes, with a gain. */
    fun toPcm16(samples: FloatArray, gain: Float = 1f): ByteArray {
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            var v = samples[i] * gain * 32767f
            if (v > 32767f) v = 32767f else if (v < -32768f) v = -32768f
            val s = v.toInt()
            out[2 * i] = (s and 0xff).toByte()
            out[2 * i + 1] = ((s shr 8) and 0xff).toByte()
        }
        return out
    }

    fun silence(sampleRate: Int, ms: Int): ByteArray = ByteArray(sampleRate * ms / 1000 * 2)
}
