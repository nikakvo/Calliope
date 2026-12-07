// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import android.icu.lang.UScript
import com.nikakvo.calliope.text.Script
import java.util.Locale

/** Writing system of a language (from ICU locale data). */
object Scripts {
    fun of(locale: Locale): Script {
        val codes = try { UScript.getCode(locale) } catch (e: Exception) { null }
        return when (codes?.firstOrNull()) {
            UScript.LATIN -> Script.LATIN
            UScript.CYRILLIC -> Script.CYRILLIC
            UScript.GREEK -> Script.GREEK
            UScript.ARABIC -> Script.ARABIC
            UScript.HEBREW -> Script.HEBREW
            UScript.HAN, UScript.HIRAGANA, UScript.KATAKANA, UScript.HANGUL,
            UScript.SIMPLIFIED_HAN, UScript.TRADITIONAL_HAN, UScript.JAPANESE, UScript.KOREAN -> Script.CJK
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
    )
}
