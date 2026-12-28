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

    /**
     * Catalog version of a voice the user declined with "Keep old" (signature from [UpdateSkip.sig]),
     * null if none. That version is not offered as an update any more; a newer one is.
     */
    fun skippedUpdate(key: String): String? = prefs.getString("skipped_update_$key", null)

    fun setSkippedUpdate(key: String, sig: String?) =
        prefs.edit { if (sig == null) remove("skipped_update_$key") else putString("skipped_update_$key", sig) }

    var threads: Int
        get() = prefs.getInt("threads", 5)
        set(v) = prefs.edit { putInt("threads", v.coerceIn(1, 8)) }

    /** Voices kept loaded (warm). Others load on demand and are unloaded by LRU. */
    var warmVoices: Int
        get() = prefs.getInt("warm_voices", 3)
        set(v) = prefs.edit { putInt("warm_voices", v.coerceIn(1, 8)) }

    /**
     * Voices the user keeps loaded (preloaded at service start, never unloaded by the LRU),
     * in the order they were picked. Null until the first start of a version that has it.
     */
    var keptVoices: List<String>?
        get() = prefs.getString("kept_voices", null)?.split(',')?.filter { it.isNotBlank() }
        set(v) = prefs.edit { if (v == null) remove("kept_voices") else putString("kept_voices", v.joinToString(",")) }

    /** How often a language family was used by utterances (decides which voices are preloaded). */
    fun familyUse(family: String): Int = prefs.getInt("use_$family", 0)

    fun countFamilyUse(families: Collection<String>) = prefs.edit {
        for (f in families) putInt("use_$f", familyUse(f) + 1)
    }

    /** Language detection inside the text (phase 3a); off = voices switch by script only. */
    var detectLanguages: Boolean
        get() = prefs.getBoolean("detect_languages", true)
        set(v) = prefs.edit { putBoolean("detect_languages", v) }

    /** Glas BG 3 and 3 Fast read the English inside Bulgarian text themselves; off = the English voice does. */
    var mainReadsEnglish: Boolean
        get() = prefs.getBoolean("main_reads_english", true)
        set(v) = prefs.edit { putBoolean("main_reads_english", v) }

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

    // ---- voice catalog and downloads ----------------------------------------

    /** Download voices only on unmetered networks (Wi-Fi). */
    var wifiOnly: Boolean
        get() = prefs.getBoolean("wifi_only", true)
        set(v) = prefs.edit { putBoolean("wifi_only", v) }

    /** Check the voice repo for updates in the background. */
    var autoCheck: Boolean
        get() = prefs.getBoolean("auto_check", true)
        set(v) = prefs.edit { putBoolean("auto_check", v) }

    /** App theme: 0 = follow the system, 1 = dark (default), 2 = light. */
    var themeMode: Int
        get() = prefs.getInt("theme_mode", 1).coerceIn(0, 2)
        set(v) = prefs.edit { putInt("theme_mode", v.coerceIn(0, 2)) }

    /** Check GitHub daily for a newer Calliope (a few KB, also on mobile data). */
    var appUpdateCheck: Boolean
        get() = prefs.getBoolean("app_update_check", true)
        set(v) = prefs.edit { putBoolean("app_update_check", v) }

    var checkIntervalHours: Int
        get() = prefs.getInt("check_interval_h", 24)
        set(v) = prefs.edit { putInt("check_interval_h", v.coerceIn(6, 24 * 30)) }

    /** Repo commit seen at the last check (a changed commit triggers one voices.json fetch). */
    var lastSeenSha: String
        get() = prefs.getString("last_seen_sha", "") ?: ""
        set(v) = prefs.edit { putString("last_seen_sha", v) }

    var lastCheckAt: Long
        get() = prefs.getLong("last_check_at", 0)
        set(v) = prefs.edit { putLong("last_check_at", v) }

    var lastCheckError: String
        get() = prefs.getString("last_check_error", "") ?: ""
        set(v) = prefs.edit { putString("last_check_error", v) }

    /** Speaker of a multi-speaker voice (0 = the first). */
    fun speakerFor(key: String): Int = prefs.getInt("speaker_$key", 0)

    fun setSpeakerFor(key: String, speaker: Int) = prefs.edit { putInt("speaker_$key", speaker) }

    fun parsedSessionConfig(): Map<String, String> = sessionConfig.split(';')
        .mapNotNull { e -> e.split('=', limit = 2).takeIf { it.size == 2 && it[0].isNotBlank() } }
        .associate { it[0].trim() to it[1].trim() }
}
