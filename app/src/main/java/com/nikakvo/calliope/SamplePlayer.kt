// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import android.content.res.AssetManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the sample player does now; [id] is "<voice key>#<speaker>". */
data class SampleState(val id: String? = null, val loading: Boolean = false, val error: String? = null)

/** Streams a voice sample (samples/speaker_N.mp3 of the pinned commit) with MediaPlayer. */
class SamplePlayer(private val assets: AssetManager) {
    private var mp: MediaPlayer? = null
    private val _state = MutableStateFlow(SampleState())
    val state: StateFlow<SampleState> = _state

    /** [asset]: a file of the app to play instead of [url]. */
    fun play(id: String, url: String, asset: String? = null) {
        stop()
        _state.value = SampleState(id, loading = true)
        val p = MediaPlayer()
        mp = p
        try {
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            if (asset != null) assets.openFd(asset).use { p.setDataSource(it.fileDescriptor, it.startOffset, it.length) } else p.setDataSource(url)
            p.setOnPreparedListener { if (mp === it) { _state.value = SampleState(id); it.start() } }
            p.setOnCompletionListener { if (mp === it) stop() }
            p.setOnErrorListener { mp2, what, extra ->
                if (mp === mp2) {
                    release()
                    _state.value = SampleState(id, error = "Cannot load the sample: no connection, or the file is not online (error $what/$extra)")
                }
                true
            }
            p.prepareAsync()
        } catch (e: Exception) {
            release()
            _state.value = SampleState(id, error = e.message ?: "cannot play the sample")
        }
    }

    private fun release() {
        mp?.let { try { it.reset(); it.release() } catch (_: Exception) {} }
        mp = null
    }

    fun stop() {
        release()
        _state.value = SampleState()
    }
}
