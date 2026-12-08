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
        val family = if (lang.length == 3) {
            Locale.getISOLanguages().firstOrNull { c ->
                try { Locale(c).isO3Language.equals(lang, true) } catch (e: Exception) { false }
            } ?: lang
        } else lang.lowercase()
        // Piper's test sentence of the language, else the built-in sample, else English
        val text = TestSentences(this).short(family) ?: SampleTexts.SAMPLES.entries.firstOrNull { (k, _) ->
            try { Locale(k).isO3Language.equals(lang, true) || k.equals(lang, true) } catch (e: Exception) { false }
        }?.value ?: SampleTexts.SAMPLES.getValue("en")
        setResult(TextToSpeech.LANG_AVAILABLE, Intent().putExtra(TextToSpeech.Engine.EXTRA_SAMPLE_TEXT, text))
        finish()
    }
}

/** Short example sentences per language family (system settings sample, voice comparison). */
object SampleTexts {
    val SAMPLES = mapOf(
        "en" to "This is an example of speech synthesis in English with Calliope.",
        "bg" to "Това е пример за синтез на реч на български език с Калиопа.",
        "de" to "Dies ist ein Beispiel für Sprachsynthese auf Deutsch.",
        "ru" to "Это пример синтеза речи на русском языке.",
        "uk" to "Це приклад синтезу мовлення українською мовою.",
        "fr" to "Ceci est un exemple de synthèse vocale en français.",
        "es" to "Este es un ejemplo de síntesis de voz en español.",
        "it" to "Questo è un esempio di sintesi vocale in italiano.",
        "pl" to "To jest przykład syntezy mowy w języku polskim.",
        "cs" to "Toto je ukázka syntézy řeči v češtině.",
        "nl" to "Dit is een voorbeeld van spraaksynthese in het Nederlands.",
        "pt" to "Este é um exemplo de síntese de fala em português.",
        "sr" to "Ово је пример синтезе говора на српском језику.",
        "el" to "Αυτό είναι ένα παράδειγμα σύνθεσης ομιλίας στα ελληνικά.",
        "tr" to "Bu, Türkçe konuşma sentezine bir örnektir.",
    )

    /** Sample for [family]; English when there is none for that language. */
    fun forFamily(family: String): String = SAMPLES[family] ?: SAMPLES.getValue("en")
}
