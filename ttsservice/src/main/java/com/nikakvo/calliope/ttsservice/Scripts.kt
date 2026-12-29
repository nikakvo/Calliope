// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import android.icu.lang.UScript
import com.nikakvo.calliope.text.Script
import java.util.Locale

/** Writing system of a language (from ICU locale data). */
object Scripts {
    /** Languages with more than one script: the one our voices read. */
    private val voiceReads = mapOf("mni" to Script.MEITEI, "sd" to Script.DEVANAGARI, "ja" to Script.KANA)

    fun of(locale: Locale): Script {
        voiceReads[locale.language]?.let { return it }
        val codes = try { UScript.getCode(locale) } catch (e: Exception) { null }
        return when (codes?.firstOrNull()) {
            UScript.LATIN -> Script.LATIN
            UScript.CYRILLIC -> Script.CYRILLIC
            UScript.GREEK -> Script.GREEK
            UScript.ARABIC -> Script.ARABIC
            UScript.HEBREW -> Script.HEBREW
            UScript.HAN, UScript.SIMPLIFIED_HAN, UScript.TRADITIONAL_HAN -> Script.CJK
            UScript.HIRAGANA, UScript.KATAKANA, UScript.JAPANESE -> Script.KANA
            UScript.HANGUL, UScript.KOREAN -> Script.HANGUL
            UScript.DEVANAGARI -> Script.DEVANAGARI
            UScript.BENGALI -> Script.BENGALI
            UScript.GURMUKHI -> Script.GURMUKHI
            UScript.GUJARATI -> Script.GUJARATI
            UScript.ORIYA -> Script.ODIA
            UScript.TAMIL -> Script.TAMIL
            UScript.TELUGU -> Script.TELUGU
            UScript.KANNADA -> Script.KANNADA
            UScript.MALAYALAM -> Script.MALAYALAM
            UScript.SINHALA -> Script.SINHALA
            UScript.MEITEI_MAYEK -> Script.MEITEI
            null -> Script.LATIN
            else -> Script.OTHER
        }
    }

    /** Language preferred for runs in a script that differs from the main language. */
    val preferredFamily = mapOf(
        Script.LATIN to "en",
        Script.CYRILLIC to "bg",
        Script.GREEK to "el",
        Script.ARABIC to "ar",
        Script.HEBREW to "he",
        Script.CJK to "zh",
        Script.HANGUL to "ko",
        Script.KANA to "ja",
        Script.DEVANAGARI to "hi",
        Script.BENGALI to "bn",
    )
}
