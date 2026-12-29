// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Korean front end of the TinyVoca voice of Pocket Voices by datmt
// (https://huggingface.co/datmt24/pocket-voices, Apache License 2.0).
package com.nikakvo.calliope.text

/** Hangul after the normalizer, read by the pronunciation rules; the place in the syllable is the stress input. */
internal class TinyKorean : TinyFrontend(TinyTables.ko) {
    /** The model takes 256 tokens; about three per syllable, so 200 are some 11 seconds of speech. */
    override val maxTokens get() = 200

    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        for (x in KoreanSounds.read(KoreanNormalizer.normalize(text))) {
            if (x is String) {
                out.add(x, OTHER)
                continue
            }
            if (out.lastIsSound()) out.add(SP, OTHER)
            @Suppress("UNCHECKED_CAST")
            for ((sound, place) in x as List<Pair<String, Int>>) out.add(sound, place)
        }
        return out
    }

    private companion object {
        const val OTHER = 3
    }
}
