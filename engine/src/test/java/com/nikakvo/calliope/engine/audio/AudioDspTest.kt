// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class AudioDspTest {
    private fun sine(rate: Int, hz: Double, n: Int, amp: Float = 0.5f) =
        FloatArray(n) { (amp * sin(2 * PI * hz * it / rate)).toFloat() }

    private fun rms(a: FloatArray, from: Int = 0, to: Int = a.size): Double {
        var s = 0.0
        for (i in from until to) s += a[i] * a[i]
        return sqrt(s / (to - from))
    }

    private fun streamResample(r: Resampler, input: FloatArray, block: Int): FloatArray {
        val out = ArrayList<Float>()
        var i = 0
        while (i < input.size) {
            val e = minOf(input.size, i + block)
            out.addAll(r.process(input.copyOfRange(i, e)).toList())
            i = e
        }
        out.addAll(r.flush().toList())
        return out.toFloatArray()
    }

    @Test fun resample16kTo22kKeepsLengthAndTone() {
        val input = sine(16000, 440.0, 16000)
        val out = streamResample(Resampler(16000.0, 22050.0), input, 777)
        assertTrue("length ${out.size}", abs(out.size - 22050) <= 2)
        // Same tone: compare with an ideal 440 Hz sine at 22050 Hz (skip the edges)
        val ideal = sine(22050, 440.0, out.size)
        var err = 0.0
        for (i in 500 until out.size - 500) err += (out[i] - ideal[i]).let { it * it }
        val nrmse = sqrt(err / (out.size - 1000)) / rms(ideal, 500, out.size - 500)
        assertTrue("nrmse $nrmse", nrmse < 0.01)
    }

    @Test fun blockSizeDoesNotChangeOutput() {
        val input = sine(22050, 300.0, 9000)
        val a = streamResample(Resampler(22050.0 * 1.1, 22050.0), input, 100)
        val b = streamResample(Resampler(22050.0 * 1.1, 22050.0), input, 4096)
        assertEquals(a.size, b.size)
        for (i in a.indices) assertEquals(a[i], b[i], 1e-5f)
    }

    @Test fun downsamplingDoesNotAlias() {
        // 10 kHz tone at 22050 -> 16000 Hz is above the new Nyquist (8 kHz): must be removed
        val out = streamResample(Resampler(22050.0, 16000.0), sine(22050, 10000.0, 22050), 1000)
        assertTrue("rms ${rms(out, 300, out.size - 300)}", rms(out, 300, out.size - 300) < 0.01)
    }

    @Test fun identityPassesThrough() {
        val input = sine(22050, 440.0, 1000)
        val r = Resampler(22050.0, 22050.0)
        assertTrue(r.isIdentity)
        assertTrue(r.process(input) === input)
    }

    @Test fun trimmerRemovesLeadingAndTrailingSilence() {
        val rate = 22050
        val lead = FloatArray(rate / 4) { 0.001f }  // 250 ms, like dimitar
        val tone = sine(rate, 220.0, rate / 2)
        val gap = FloatArray(rate / 10)             // 100 ms pause inside: kept
        val trail = FloatArray(rate / 5)            // 200 ms trailing
        val all = lead + tone + gap + tone + trail
        val t = SilenceTrimmer(rate, marginMs = 15)
        val out = ArrayList<Float>()
        var i = 0
        while (i < all.size) {
            val e = minOf(all.size, i + 1024)
            out.addAll(t.push(all.copyOfRange(i, e)).toList()); i = e
        }
        out.addAll(t.finish().toList())
        val margin = rate * 15 / 1000
        val expected = tone.size * 2 + gap.size + 2 * margin
        assertTrue("got ${out.size} expected about $expected", abs(out.size - expected) < rate / 100)
    }

    @Test fun trimmerAllSilenceGivesNothing() {
        val t = SilenceTrimmer(22050)
        assertEquals(0, t.push(FloatArray(5000)).size)
        assertEquals(0, t.finish().size)
    }

    @Test fun pcm16Clips() {
        val b = Pcm.toPcm16(floatArrayOf(2f, -2f, 0f))
        assertEquals(0xff.toByte(), b[0]); assertEquals(0x7f.toByte(), b[1])
        assertEquals(0x00.toByte(), b[2]); assertEquals(0x80.toByte(), b[3])
    }
}
