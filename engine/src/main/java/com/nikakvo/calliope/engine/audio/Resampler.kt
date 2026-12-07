// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * Streaming windowed-sinc resampler (Blackman window, 16 zero crossings).
 * Ratio = outRate / inRate; any ratio works, for example 16000 -> 22050 Hz, or
 * the small changes used for pitch. Cut-off follows the lower of the two rates,
 * so downsampling does not alias. Feed blocks with [process], end with [flush].
 */
class Resampler(inRate: Double, private val outRate: Double) {
    private val step = inRate / outRate // input samples per output sample
    private val cutoff = min(1.0, outRate / inRate) * 0.95
    private val half = 16
    private val width = (half / cutoff).toInt() + 1
    private var hist = FloatArray(0) // pending input, hist[0] is input index base
    private var base = 0L            // absolute index of hist[0]
    private var t = 0.0              // absolute input position of next output
    private var total = 0L           // input samples received

    val isIdentity = abs(step - 1.0) < 1e-9

    fun process(input: FloatArray): FloatArray {
        if (isIdentity) return input
        val combined = FloatArray(hist.size + input.size)
        System.arraycopy(hist, 0, combined, 0, hist.size)
        System.arraycopy(input, 0, combined, hist.size, input.size)
        hist = combined
        total += input.size
        return produce(final = false)
    }

    fun flush(): FloatArray = if (isIdentity) FloatArray(0) else produce(final = true)

    private fun produce(final: Boolean): FloatArray {
        val out = FloatArrayBuilder(((total - t) / step).toInt().coerceAtLeast(0) + 8)
        val one = FloatArray(1)
        val limit = if (final) total.toDouble() else (total - width).toDouble()
        while (t < limit) {
            val center = floor(t).toLong()
            val frac = t - center
            var acc = 0.0
            var norm = 0.0
            for (k in -width + 1..width) {
                val idx = center + k
                val x = (k - frac) * cutoff
                val wpos = (k - frac) / width
                if (abs(wpos) >= 1.0) continue
                val sinc = if (abs(x) < 1e-9) 1.0 else sin(PI * x) / (PI * x)
                val win = 0.42 + 0.5 * cos(PI * wpos) + 0.08 * cos(2 * PI * wpos)
                val coef = sinc * win
                norm += coef
                val hi = (idx - base).toInt()
                if (idx < 0 || idx >= total || hi < 0 || hi >= hist.size) continue
                acc += hist[hi] * coef
            }
            one[0] = if (norm != 0.0) (acc / norm).toFloat() else 0f
            out.add(one, 1)
            t += step
        }
        // Drop history no longer needed
        val keepFrom = floor(t).toLong() - width
        val drop = (keepFrom - base).toInt().coerceIn(0, hist.size)
        if (drop > 0) {
            hist = hist.copyOfRange(drop, hist.size)
            base += drop
        }
        return out.build()
    }
}
