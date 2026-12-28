// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import org.junit.Assert.assertEquals
import org.junit.Test

/** English inside Bulgarian text with a main voice that reads both. */
class MainReadsTest {
    private fun plan(raw: String, reads: Set<String>, detect: Boolean = true) = UtterancePlanner().planMapped(
        raw,
        LanguageContext("bg", setOf("bg", "en", "ru"), { if (it == "en") Script.LATIN else Script.CYRILLIC },
            { if (it == Script.LATIN) "en" else "bg" }, detect = detect, minForeignWords = 1, mainReads = reads),
        null, { t, f -> Normalizer.normalize(t, f) },
    )

    @Test fun englishStaysInTheSentence() {
        val raw = "Той каза good morning my friend и излезе. This is a test. Край."
        for (detect in listOf(true, false)) {
            val p = plan(raw, setOf("en"), detect)
            assertEquals(listOf("Той каза good morning my friend и излезе.", "This is a test.", "Край."), p.map { it.text })
            assertEquals(setOf("bg"), p.map { it.family }.toSet())
            assertEquals(listOf(true, true, true), p.map { it.endsSentence })
        }
    }

    @Test fun namesKeepBulgarianNumbers() =
        assertEquals("Инсталирах Android 15 вчера.", plan("Инсталирах Android 15 вчера.", setOf("en")).single().text)

    @Test fun englishNumbers() {
        fun s(t: String) = EnNormalizer.spellNumbers(MappedText.of(t)).text
        assertEquals("one thousand two hundred fifty books, zero, seven point two five.", s("1,250 books, 0, 7.25."))
        assertEquals("two million three and zero zero seven", s("2000003 and 007"))
    }

    @Test fun otherVoicesStillSwitch() {
        val p = plan("Той каза good morning my friend и излезе.", emptySet())
        assertEquals(listOf("bg", "en", "bg"), p.map { it.family })
    }

    @Test fun numbersFollowTheirLanguageAndWordsKeepTheirPlace() {
        val raw = "Имам 2 котки and 3 dogs at home вкъщи."
        val p = plan(raw, setOf("en")).single()
        assertEquals("Имам 2 котки and three dogs at home вкъщи.", p.text)
        val src = p.source!!
        for (w in listOf("котки", "dogs", "вкъщи")) {
            val i = p.text.indexOf(w)
            assertEquals(w, raw.substring(src.span(i, i + w.length)!!))
        }
    }
}
