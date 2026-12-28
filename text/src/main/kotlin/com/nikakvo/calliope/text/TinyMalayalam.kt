// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Malayalam rules of the TinyVoca voice, ported from https://github.com/AslamSDM/malayalam-tiny-voca
// (Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/**
 * espeak-ng reads every word alone: inside a sentence it voices the first sound of a word, and the
 * voice was trained without that. The word list of the original holds nothing but these answers.
 */
internal class TinyMalayalam(private val espeak: Espeak) : TinyEspeakFrontend(TinyTables.ml, "ml", espeak) {
    private val known = object : LinkedHashMap<String, List<Pair<String, Int>>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Pair<String, Int>>>) = size > 2000
    }

    override fun prepare(text: String): String = super.prepare(numbers(chillus(Unicode.normalize(text, Form.NFC)))).replace('-', ' ')

    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        for ((mark, piece) in pieces(prepare(text))) {
            if (mark) { out.add(piece); continue }
            val word = known.getOrPut(piece) { word(piece) }
            if (word.isEmpty()) continue
            if (out.lastIsSound()) out.add(SP)
            for ((s, level) in word) out.add(s, level)
        }
        return out
    }

    /** Joiners and vowel signs belong to the word. */
    override fun pieces(text: String): List<Pair<Boolean, String>> {
        val out = ArrayList<Pair<Boolean, String>>()
        val word = StringBuilder()
        fun flush() { if (word.isNotEmpty()) out += false to word.toString(); word.clear() }
        for (c in text) {
            if (c.isLetterOrDigit() || c == '_' || c == '\u200C' || c == '\u200D' || c.category.code[0] == 'M') { word.append(c); continue }
            flush()
            if (c.toString() in table.ids) out += true to c.toString()
        }
        flush()
        return out
    }

    /** All sounds of the answer as one word, also when espeak-ng makes several of it (numbers); nothing for other scripts. */
    private fun word(text: String): List<Pair<String, Int>> = if (text.none { it in '\u0D00'..'\u0D7F' || it in 'a'..'z' || it in 'A'..'Z' || it.isDigit() }) emptyList() else tag.replace(espeak.ipa("ml", text), "").split('_', ' ').flatMap { unit ->
        val level = if ('\u02C8' in unit) 1 else if ('\u02CC' in unit) 2 else 0
        val s = unit.filter { it != '\u02C8' && it != '\u02CC' && Character.getType(it) != Character.FORMAT.toInt() }
        when {
            s.isEmpty() -> emptyList()
            s in SPOKEN -> listOf(s to level)
            // Sounds of English words, which this voice has never heard
            else -> (OTHERS[s] ?: OTHERS[s.removeSuffix("\u02D0")] ?: listOf(s.removeSuffix("\u02D0")).filter { it in SPOKEN })
                .mapIndexed { i, x -> x to if (i == 0) level else 0 }
        }
    }

    companion object {
        /** The sounds of the voice; the table goes on with English ones no text of the training had. */
        private val SPOKEN = ("aɪ aʊ aː b bʰ c cʰ d dʰ e eː f h i iː j k kʰ kː l m n o oː p pʰ pː r r. r̩ s t tʰ tː u uː v ŋ ɐ ɕ ɖ ə ɛ ɟ ɟʰ ɡ ɡʰ ɨ ɪ ɭ ɲ ɳ ɾ ʂ ʈ ʈʈ ʈʰ ʲ")
            .split(' ').toSet()
        private val OTHERS = ("θ=t ð=d z=s ʃ=ʂ ʒ=ʂ ɹ=r w=v ʔ= tʃ=c dʒ=ɟ x=h ɚ=ə,r ᵻ=ɪ æ=ɛ ʌ=ɐ ɑː=aː ɑ=aː ɒ=o ɔ=o ɔː=oː ʊ=u ɜː=ə,r ɜ=ə a=ɐ eɪ=eː ɔɪ=o,j oʊ=oː əʊ=oː iə=i,ɐ ɑːɹ=aː,r " +
            "ɔːɹ=oː,r oːɹ=oː,r ɪɹ=i,r ɛɹ=ɛ,r ʊɹ=u,r aɪɚ=aɪ,r aɪə=aɪ,ə əl=ə,l n̩=ə,n l̩=ə,l")
            .split(' ').associate { it.substringBefore('=') to it.substringAfter('=').split(',').filter { s -> s.isNotEmpty() } }
        private val tag = Regex("\\([a-z-]+\\)")
        private val grouped = py("""(?<=\d),(?=\d)""")
        private val decimal = py("""(\d)\.(\d+)""")

        /** "1,50,000" and "3.14" stay one number. */
        private fun numbers(s: String): String = if (s.none { it.isDigit() }) s else
            decimal.replace(grouped.replace(s, "")) { m -> m.groupValues[1] + " ദശാംശം " + m.groupValues[2].toList().joinToString(" ") }

        private val CHILLUS = mapOf('ണ' to 'ൺ', 'ന' to 'ൻ', 'ര' to 'ർ', 'ല' to 'ൽ', 'ള' to 'ൾ', 'ക' to 'ൿ')

        /** A letter without a vowel in the old way of writing: letter, sign, joiner. */
        val oldChillu = Regex("[ണനരലളക]\u0D4D\u200D")

        fun chillu(old: String): String = CHILLUS.getValue(old[0]).toString()

        private fun chillus(s: String): String = if ('\u200D' !in s) s else oldChillu.replace(s) { chillu(it.value) }
    }
}
