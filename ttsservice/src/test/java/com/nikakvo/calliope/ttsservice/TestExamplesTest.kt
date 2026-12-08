// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import com.nikakvo.calliope.text.Script
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TestExamplesTest {
    private val scripts = mapOf("bg" to Script.CYRILLIC, "ru" to Script.CYRILLIC, "el" to Script.GREEK)
    private fun script(f: String) = scripts[f] ?: Script.LATIN
    private val sentences = mapOf("bg" to "БГ.", "ru" to "РУ.", "el" to "ΕΛ.", "es" to "ES.", "en" to "EN.", "de" to "DE.")
    private fun build(main: String, installed: List<String>, pref: List<String> = emptyList()) =
        TestExamples.build(main, installed, ::script, { sentences[it] }, { sentences[it] }, pref)

    @Test fun otherScriptGetsEnglish() {
        assertEquals("БГ. EN.", build("bg", listOf("bg", "en", "es")))
        assertEquals("ΕΛ. EN.", build("el", listOf("el", "en")))
        assertEquals("БГ.", build("bg", listOf("bg", "es")))
    }

    @Test fun latinScriptAlsoGetsEnglish() {
        assertEquals("ES. EN.", build("es", listOf("bg", "en", "es")))
        assertEquals("DE. EN.", build("de", listOf("de", "en")))
        assertEquals("DE.", build("de", listOf("de", "es")))
    }

    @Test fun englishMixesWithAnotherScript() {
        assertEquals("EN. БГ.", build("en", listOf("en", "es", "bg", "ru")))
        assertEquals("EN. РУ.", build("en", listOf("en", "bg", "ru"), listOf("ru")))
        assertEquals("EN. DE.", build("en", listOf("en", "es", "de")))
        assertEquals("EN.", build("en", listOf("en")))
    }

    @Test fun noSentence() {
        assertNull(build("xx", listOf("xx", "en")))
    }

    @Test fun picker() {
        val lines = SentencePicker.lines("\uFEFFShort.\nThis line has a readable length for the example.\n\nAnother sentence that is long enough.\n")
        assertEquals("This line has a readable length for the example.", SentencePicker.example(lines))
        assertEquals("Another sentence that is long enough.", SentencePicker.short(lines))
        assertNull(SentencePicker.example(emptyList()))
    }
}
