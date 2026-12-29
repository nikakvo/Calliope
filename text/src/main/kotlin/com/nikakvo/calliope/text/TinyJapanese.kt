// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Japanese front end of the TinyVoca voice of Pocket Voices by datmt
// (https://huggingface.co/datmt24/pocket-voices, Apache License 2.0).
package com.nikakvo.calliope.text

/** Text in kana and kanji, cut into words by a dictionary; the stress input is the place in the syllable + 4 * pitch. */
internal class TinyJapanese(data: TinyData) : TinyFrontend(TinyTables.ja) {
    private val sounds = JapaneseSounds(JapaneseWords(data.asset("ja/words.txt")))

    /** The model takes 256 tokens. */
    override val maxTokens get() = 200

    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        for (x in sounds.read(JapaneseNormalizer.normalize(text))) {
            if (x is String) {
                out.add(x, OTHER)
                continue
            }
            if (out.lastIsSound()) out.add(SP, OTHER)
            for (m in x as List<*>) with(m as JapaneseSounds.Mora) {
                for (s in sounds) out.add(s, (if (s in table.vowels) VOWEL else if (s == "N" || s == "Q") CODA else 0) + 4 * pitch)
            }
        }
        return out
    }

    private companion object {
        const val VOWEL = 1
        const val CODA = 2
        const val OTHER = 3
    }
}
