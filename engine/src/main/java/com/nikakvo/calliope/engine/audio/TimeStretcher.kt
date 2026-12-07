// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Speed and pitch change of mono 16-bit PCM with Sonic (media3), keeping the voice
 * natural. Used for fast speech: Piper's length_scale stops shortening speech at
 * about 1.9x because every phoneme keeps at least one frame.
 * Feed with [process], finish with [finish]; one instance per piece.
 */
@UnstableApi
class TimeStretcher(sampleRate: Int, speed: Float, pitch: Float) {
    private val sonic = SonicAudioProcessor().apply {
        setSpeed(speed)
        setPitch(pitch)
        configure(AudioProcessor.AudioFormat(sampleRate, 1, C.ENCODING_PCM_16BIT))
        flush(AudioProcessor.StreamMetadata.DEFAULT)
    }

    fun process(pcm16: ByteArray): ByteArray {
        if (pcm16.isEmpty()) return pcm16
        val inBuf = ByteBuffer.allocateDirect(pcm16.size).order(ByteOrder.nativeOrder())
        inBuf.put(pcm16).flip()
        val out = java.io.ByteArrayOutputStream(pcm16.size)
        while (inBuf.hasRemaining()) {
            sonic.queueInput(inBuf)
            drain(out)
        }
        drain(out)
        return out.toByteArray()
    }

    fun finish(): ByteArray {
        sonic.queueEndOfStream()
        val out = java.io.ByteArrayOutputStream()
        var guard = 0
        while (!sonic.isEnded && guard++ < 1000) drain(out)
        drain(out)
        sonic.reset()
        return out.toByteArray()
    }

    private fun drain(out: java.io.ByteArrayOutputStream) {
        val b = sonic.output
        if (!b.hasRemaining()) return
        val a = ByteArray(b.remaining())
        b.get(a)
        out.write(a)
    }

    companion object {
        /** Up to this speed Piper's own length_scale is used; above it, Sonic does the rest. */
        const val NATIVE_MAX_SPEED = 1.0f
    }
}
