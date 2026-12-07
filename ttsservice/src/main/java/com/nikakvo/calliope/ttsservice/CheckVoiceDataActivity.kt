// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Answers CHECK_TTS_DATA with every installed voice, so apps such as Moon+
 * Reader do not open the system TTS settings. Returns at once, no UI.
 */
class CheckVoiceDataActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val core = CalliopeCore.get(this)
        runBlocking { withTimeoutOrNull(5_000) { try { core.engine() } catch (e: Exception) { null } } }
        val available = ArrayList<String>()
        for (v in core.installed()) {
            val l = v.locale
            val tag = try { l.isO3Language + if (l.country.isNotEmpty()) "-" + l.isO3Country else "" } catch (e: Exception) { v.languageCode }
            if (tag !in available) available.add(tag)
        }
        val data = Intent()
            .putStringArrayListExtra(TextToSpeech.Engine.EXTRA_AVAILABLE_VOICES, available)
            .putStringArrayListExtra(TextToSpeech.Engine.EXTRA_UNAVAILABLE_VOICES, ArrayList())
        setResult(
            if (available.isEmpty()) TextToSpeech.Engine.CHECK_VOICE_DATA_FAIL else TextToSpeech.Engine.CHECK_VOICE_DATA_PASS,
            data,
        )
        finish()
    }
}
