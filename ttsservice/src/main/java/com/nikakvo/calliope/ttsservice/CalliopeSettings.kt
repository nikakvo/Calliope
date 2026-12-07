// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** App and engine settings (SharedPreferences, read by the service on every utterance). */
class CalliopeSettings(context: Context) {
    val prefs: SharedPreferences = context.getSharedPreferences("calliope", Context.MODE_PRIVATE)

    var threads: Int
        get() = prefs.getInt("threads", 5)
        set(v) = prefs.edit { putInt("threads", v.coerceIn(1, 8)) }

    /** Voices kept loaded (warm). Others load on demand and are unloaded by LRU. */
    var warmVoices: Int
        get() = prefs.getInt("warm_voices", 3)
        set(v) = prefs.edit { putInt("warm_voices", v.coerceIn(1, 8)) }

    /** How often a language family was used by utterances (decides which voices are preloaded). */
    fun familyUse(family: String): Int = prefs.getInt("use_$family", 0)

    fun countFamilyUse(families: Collection<String>) = prefs.edit {
        for (f in families) putInt("use_$f", familyUse(f) + 1)
    }

    var minForeignWords: Int
        get() = prefs.getInt("min_foreign_words", 3)
        set(v) = prefs.edit { putInt("min_foreign_words", v.coerceIn(1, 20)) }

    /** Multiplies the speed the calling app asks for. */
    var speedFactor: Float
        get() = prefs.getFloat("speed_factor", 1f)
        set(v) = prefs.edit { putFloat("speed_factor", v.coerceIn(0.5f, 2f)) }

    /** Multiplies the pitch the calling app asks for. */
    var pitchFactor: Float
        get() = prefs.getFloat("pitch_factor", 1f)
        set(v) = prefs.edit { putFloat("pitch_factor", v.coerceIn(0.5f, 2f)) }

    /** Pause after a sentence, in ms at normal speed. */
    var sentencePauseMs: Int
        get() = prefs.getInt("sentence_pause_ms", 250)
        set(v) = prefs.edit { putInt("sentence_pause_ms", v.coerceIn(0, 1500)) }

    /** Extra ONNX Runtime config for measurements, "key=value;key=value". */
    var sessionConfig: String
        get() = prefs.getString("session_config", "") ?: ""
        set(v) = prefs.edit { putString("session_config", v) }

    var metricsLog: Boolean
        get() = prefs.getBoolean("metrics_log", false)
        set(v) = prefs.edit { putBoolean("metrics_log", v) }

    /** Voice chosen for a language family (e.g. "bg"), or null for the first installed one. */
    fun voiceFor(family: String): String? = prefs.getString("voice_$family", null)

    fun setVoiceFor(family: String, key: String?) = prefs.edit {
        if (key == null) remove("voice_$family") else putString("voice_$family", key)
    }

    fun parsedSessionConfig(): Map<String, String> = sessionConfig.split(';')
        .mapNotNull { e -> e.split('=', limit = 2).takeIf { it.size == 2 && it[0].isNotBlank() } }
        .associate { it[0].trim() to it[1].trim() }
}
