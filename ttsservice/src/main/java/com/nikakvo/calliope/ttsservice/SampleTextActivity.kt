// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Answers GET_SAMPLE_TEXT (system TTS settings "Listen to an example"). */
class SampleTextActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val lang = intent?.getStringExtra("language") ?: Locale.getDefault().isO3Language
        val text = SAMPLES.entries.firstOrNull { (k, _) ->
            try { Locale(k).isO3Language.equals(lang, true) || k.equals(lang, true) } catch (e: Exception) { false }
        }?.value ?: SAMPLES.getValue("en")
        setResult(TextToSpeech.LANG_AVAILABLE, Intent().putExtra(TextToSpeech.Engine.EXTRA_SAMPLE_TEXT, text))
        finish()
    }

    companion object {
        private val SAMPLES = mapOf(
            "en" to "This is an example of speech synthesis in English with Calliope.",
            "bg" to "Това е пример за синтез на реч на български език с Калиопа.",
            "de" to "Dies ist ein Beispiel für Sprachsynthese auf Deutsch.",
            "ru" to "Это пример синтеза речи на русском языке.",
            "uk" to "Це приклад синтезу мовлення українською мовою.",
            "fr" to "Ceci est un exemple de synthèse vocale en français.",
            "es" to "Este es un ejemplo de síntesis de voz en español.",
            "it" to "Questo è un esempio di sintesi vocale in italiano.",
        )
    }
}
