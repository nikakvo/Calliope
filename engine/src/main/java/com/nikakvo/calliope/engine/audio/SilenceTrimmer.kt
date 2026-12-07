// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine.audio

/**
 * Streaming trim of leading and trailing silence for one synthesized piece.
 * Leading samples below the threshold are dropped (keeping [marginMs] before
 * the first sound). Quiet stretches are held back until more sound follows;
 * at [finish] the held trailing stretch is dropped except [marginMs].
 */
class SilenceTrimmer(sampleRate: Int, threshold: Float = 0.006f, marginMs: Int = 15) {
    private val thr = threshold
    private val margin = sampleRate * marginMs / 1000
    private var started = false
    private val lead = FloatRing(margin)
    private var held = FloatArray(0)
    private var heldLen = 0
    var trimmedLeading = 0L
        private set
    var trimmedTrailing = 0L
        private set

    /** Returns the audio that is certainly not trailing silence. */
    fun push(input: FloatArray): FloatArray {
        val out = FloatArrayBuilder(input.size + heldLen + margin)
        var i = 0
        if (!started) {
            while (i < input.size && kotlin.math.abs(input[i]) < thr) { lead.add(input[i]); i++ }
            trimmedLeading += i
            if (i == input.size) return FloatArray(0)
            started = true
            val pre = lead.drain()
            trimmedLeading -= pre.size
            out.add(pre, pre.size)
        }
        // Find last loud sample in this block
        var lastLoud = -1
        for (j in input.size - 1 downTo i) if (kotlin.math.abs(input[j]) >= thr) { lastLoud = j; break }
        if (lastLoud < 0) {
            hold(input, i, input.size)
        } else {
            out.add(held, heldLen); heldLen = 0
            out.addRange(input, i, lastLoud + 1)
            hold(input, lastLoud + 1, input.size)
        }
        return out.build()
    }

    /** End of the piece: returns the kept margin of the trailing silence. */
    fun finish(): FloatArray {
        val keep = minOf(heldLen, margin)
        trimmedTrailing += heldLen - keep
        val r = held.copyOf(keep)
        heldLen = 0
        return r
    }

    private fun hold(src: FloatArray, from: Int, to: Int) {
        val n = to - from
        if (n <= 0) return
        if (heldLen + n > held.size) held = held.copyOf(maxOf(held.size * 2, heldLen + n))
        System.arraycopy(src, from, held, heldLen, n)
        heldLen += n
    }
}

/** Keeps the last N samples. */
internal class FloatRing(private val cap: Int) {
    private val buf = FloatArray(maxOf(cap, 1))
    private var pos = 0
    private var size = 0
    fun add(v: Float) {
        if (cap == 0) return
        buf[pos] = v; pos = (pos + 1) % cap; if (size < cap) size++
    }
    fun drain(): FloatArray {
        val out = FloatArray(size)
        for (k in 0 until size) out[k] = buf[(pos - size + k + cap) % cap]
        size = 0
        return out
    }
}

internal class FloatArrayBuilder(initial: Int) {
    private var a = FloatArray(maxOf(initial, 16))
    private var n = 0
    fun add(src: FloatArray, len: Int) = addRange(src, 0, len)
    fun addRange(src: FloatArray, from: Int, to: Int) {
        val len = to - from
        if (len <= 0) return
        if (n + len > a.size) a = a.copyOf(maxOf(a.size * 2, n + len))
        System.arraycopy(src, from, a, n, len)
        n += len
    }
    fun build(): FloatArray = if (n == a.size) a else a.copyOf(n)
}
