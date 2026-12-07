// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject

/**
 * Measurement only (metrics log on): logs when speech players start and stop,
 * so the real gap between the audio of two utterances can be measured.
 */
class PlaybackMonitor(private val context: Context, private val log: MetricsLog) {
    private val am = context.getSystemService(AudioManager::class.java)
    private var lastActive = -1
    private var lastDesc = ""
    private val cb = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            // The framework creates one AudioTrack per utterance and releases it at the end
            val desc = configs.joinToString(",") { "${it.audioAttributes.usage}/${it.audioAttributes.contentType}" }
            val active = configs.count { it.audioAttributes.contentType == AudioAttributes.CONTENT_TYPE_SPEECH }
            if (active != lastActive || desc != lastDesc) {
                lastActive = active
                lastDesc = desc
                log.write(JSONObject().put("event", "play").put("t", SystemClock.elapsedRealtime()).put("active", active).put("all", desc))
            }
        }
    }

    fun start() = am.registerAudioPlaybackCallback(cb, Handler(Looper.getMainLooper()))
    fun stop() = am.unregisterAudioPlaybackCallback(cb)
}
