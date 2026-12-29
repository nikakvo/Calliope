// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import org.junit.Assert.assertEquals
import org.junit.Test

class SentenceSplitterTest {
    private val s = SentenceSplitter()

    @Test fun splitsSimpleSentences() {
        assertEquals(listOf("Беше тихо.", "Никой не отговори."), s.split("Беше тихо. Никой не отговори."))
        assertEquals(listOf("Къде отиваш?", "На пазара!", "Добре..."), s.split("Къде отиваш? На пазара! Добре..."))
    }

    @Test fun lineBreakIsHardBreak() {
        assertEquals(listOf("Глава първа", "Беше тихо."), s.split("Глава първа\nБеше тихо."))
    }

    @Test fun abbreviationsDoNotSplit() {
        assertEquals(listOf("През 2026 г. в гр. София има много хора, т.е. около 1,3 млн. души."),
            s.split("През 2026 г. в гр. София има много хора, т.е. около 1,3 млн. души."))
        assertEquals(listOf("Mr. Smith met Dr. Jones at 5 p.m. yesterday."), s.split("Mr. Smith met Dr. Jones at 5 p.m. yesterday."))
        assertEquals(listOf("Проф. Иванов дойде.", "Всички станаха."), s.split("Проф. Иванов дойде. Всички станаха."))
    }

    @Test fun polishAbbreviationsDoNotSplit() {
        for (t in listOf("Spotkanie od godz. 9:05 w szkole im. Jana Pawła.", "Zgodnie z art. 5 ust. 2 ustawy.", "Przyszło ok. 20 osób.")) assertEquals(listOf(t), s.split(t))
        assertEquals(listOf("He likes art.", "She does not."), s.split("He likes art. She does not."))
    }

    @Test fun finnishAbbreviationsDoNotSplit() {
        assertEquals(1, s.split("Hän syntyi 6. joulukuuta 1917 klo 8.30 Turussa, vrt. Åbo.").size)
        assertEquals(2, s.split("Hän tuli kotiin. Sitten satoi.").size)
    }

    @Test fun norwegianShortFormsDoNotSplit() {
        for (one in listOf("Den 12. mars 2025 kl. 14.30 kom 5 stk. til avd. Bergen, jfr. Oslo.", "Han kom på 3. plass, dvs. nr. 3, bl.a. i Oslo.", "Det koster ca. 250 kr. og er f.eks. rødt."))
            assertEquals(listOf(one), s.split(one))
        assertEquals(2, s.split("Han kom hjem. Så regnet det.").size)
    }

    @Test fun marksOfOtherScripts() {
        assertEquals(listOf("यह पहला वाक्य है।", "यह दूसरा वाक्य है।"), s.split("यह पहला वाक्य है।यह दूसरा वाक्य है।"))
        assertEquals(listOf("یہ پہلا جملہ ہے۔", "کیا یہ تیسرا ہے؟"), s.split("یہ پہلا جملہ ہے۔ کیا یہ تیسرا ہے؟"))
        assertEquals(listOf("ꯑꯩ ꯆꯠꯂꯤ꯫", "ꯅꯪ ꯂꯥꯛꯎ ꯫"), s.split("ꯑꯩ ꯆꯠꯂꯤ꯫ ꯅꯪ ꯂꯥꯛꯎ ꯫"))
    }

    @Test fun initialsAndNumbersDoNotSplit() {
        assertEquals(listOf("J. R. R. Tolkien wrote it in 1937."), s.split("J. R. R. Tolkien wrote it in 1937."))
        assertEquals(listOf("Цената е 3.50 лв за брой."), s.split("Цената е 3.50 лв за брой."))
    }

    @Test fun quotesAfterTerminator() {
        assertEquals(listOf("„Ела тук!“ каза той."), s.split("„Ела тук!“ каза той."))
        assertEquals(listOf("He said \"Go.\"", "Then he left."), s.split("He said \"Go.\" Then he left."))
    }

    @Test fun lowercaseAfterPeriodDoesNotSplit() {
        // Librera turns "?" into ".", a lowercase word after it is the same sentence
        assertEquals(listOf("Къде отиваш толкова рано. попита майка му."), s.split("Къде отиваш толкова рано. попита майка му."))
    }

    @Test fun longSentenceIsSplitAtClauseNearMiddle() {
        val long = "Когато слънцето най-сетне се показа над върховете, пастирите подкараха стадата към високите поляни, " +
            "където тревата беше още мокра от росата, а въздухът миришеше на мащерка и бор, и никой не бързаше, " +
            "защото денят беше дълъг и топъл, а до вечерта оставаше много време за почивка."
        val parts = SentenceSplitter(maxChars = 120).split(long)
        assert(parts.size >= 2) { parts.toString() }
        assert(parts.all { it.length <= 120 }) { parts.toString() }
        assertEquals(long, parts.joinToString(" "))
    }

    @Test fun dropsPiecesWithoutLetters() {
        assertEquals(listOf("Да."), s.split("Да. ..."))
    }
}
