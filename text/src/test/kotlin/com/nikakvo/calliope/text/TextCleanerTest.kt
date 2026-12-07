// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import org.junit.Assert.assertEquals
import org.junit.Test

class TextCleanerTest {
    @Test fun collapsesJustifiedSpaces() {
        // Librera, justified text
        assertEquals(
            "пастирите подкараха стадата към високите поляни, където",
            TextCleaner.clean("пастирите подкараха стадата  към  високите  поляни, където"),
        )
    }

    @Test fun foldsRepeatedPunctuation() {
        // Librera removes the dialogue dash: "попита майка му. ."
        assertEquals("попита майка му.", TextCleaner.clean("попита майка му. ."))
        assertEquals("Да, добре.", TextCleaner.clean("Да , добре . ."))
    }

    @Test fun dropsLeadingSpaceAndPunctuation() {
        // Moon+ Reader removes a leading em dash and leaves a space
        assertEquals("Къде отиваш толкова рано?", TextCleaner.clean(" Къде отиваш толкова рано?"))
        assertEquals("На пазара.", TextCleaner.clean("— На пазара."))
        assertEquals("Hello.", TextCleaner.clean(", . Hello."))
    }

    @Test fun keepsLineBreaksAsSingleBreaks() {
        assertEquals("Глава първа\nБеше тихо.", TextCleaner.clean("Глава первая".replace("первая", "първа") + "\n\n  Беше тихо.  "))
    }

    @Test fun removesSoftHyphensAndZeroWidth() {
        assertEquals("найсетне", TextCleaner.clean("най\u00ADсет\u200Bне"))
    }

    @Test fun emptyWhenNothingSpeakable() {
        assertEquals("", TextCleaner.clean(" . — , "))
        assertEquals("", TextCleaner.clean(""))
    }

    @Test fun halfSentenceAtPageEndIsKept() {
        // Moon+ Reader sends a sentence over the page end as two utterances
        assertEquals(
            "Когато слънцето най сетне се показа над върховете, пастирите подкараха стадата към високите поляни,",
            TextCleaner.clean("Когато слънцето най сетне се показа над върховете, пастирите подкараха стадата към високите поляни,"),
        )
        assertEquals("където тревата беше още мокра.", TextCleaner.clean("където тревата беше още мокра."))
    }
}
