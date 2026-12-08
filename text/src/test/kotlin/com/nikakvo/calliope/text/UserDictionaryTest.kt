// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import org.junit.Assert.assertEquals
import org.junit.Test

class UserDictionaryTest {
    private val d = UserDictionary(listOf(
        DictEntry("bg", "Калиопа", "Калиопѐ"),
        DictEntry("bg", "ДНК", "де ен ка", matchCase = true),
        DictEntry("bg", "Ню Йорк", "Нюйорк"),
        DictEntry("en", "Hermione", "Her-my-oh-nee"),
    ))

    @Test fun wholeWordsCaseInsensitive() {
        assertEquals("Калиопѐ пее, Калиопѐ", d.apply("Калиопа пее, калиопа", "bg"))
        assertEquals("Калиопата", d.apply("Калиопата", "bg"))
    }

    @Test fun matchCase() {
        assertEquals("де ен ка и днк", d.apply("ДНК и днк", "bg"))
    }

    @Test fun phrasesAndLanguages() {
        assertEquals("В Нюйорк", d.apply("В Ню Йорк", "bg"))
        assertEquals("Hermione", d.apply("Hermione", "bg"))
        assertEquals("Her-my-oh-nee laughed.", d.apply("Hermione laughed.", "en"))
        assertEquals("text", UserDictionary.EMPTY.apply("text", "en"))
    }

    @Test fun plannerAppliesItPerPiece() {
        val ctx = LanguageContext("bg", setOf("bg", "en"), { if (it == "bg") Script.CYRILLIC else Script.LATIN }, { if (it == Script.LATIN) "en" else "bg" })
        val p = UtterancePlanner().plan("Калиопа каза: Hermione is here today.", ctx) { t, f -> d.apply(Normalizer.normalize(t, f), f) }
        assertEquals(listOf("Калиопѐ каза:", "Her-my-oh-nee is here today."), p.map { it.text })
    }
}
