// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

/** Writing system of a run of text (language detection level 1). */
enum class Script {
    LATIN, CYRILLIC, GREEK, ARABIC, HEBREW, CJK, HANGUL, KANA,
    DEVANAGARI, BENGALI, GURMUKHI, GUJARATI, ODIA, TAMIL, TELUGU, KANNADA, MALAYALAM, SINHALA, MEITEI,
    OTHER, NEUTRAL;

    companion object {
        fun of(codePoint: Int): Script {
            if (!Character.isLetter(codePoint)) return NEUTRAL
            return when (Character.UnicodeScript.of(codePoint)) {
                Character.UnicodeScript.LATIN -> LATIN
                Character.UnicodeScript.CYRILLIC -> CYRILLIC
                Character.UnicodeScript.GREEK -> GREEK
                Character.UnicodeScript.ARABIC -> ARABIC
                Character.UnicodeScript.HEBREW -> HEBREW
                Character.UnicodeScript.HAN -> CJK
                Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> KANA
                Character.UnicodeScript.HANGUL -> HANGUL
                Character.UnicodeScript.DEVANAGARI -> DEVANAGARI
                Character.UnicodeScript.BENGALI -> BENGALI
                Character.UnicodeScript.GURMUKHI -> GURMUKHI
                Character.UnicodeScript.GUJARATI -> GUJARATI
                Character.UnicodeScript.ORIYA -> ODIA
                Character.UnicodeScript.TAMIL -> TAMIL
                Character.UnicodeScript.TELUGU -> TELUGU
                Character.UnicodeScript.KANNADA -> KANNADA
                Character.UnicodeScript.MALAYALAM -> MALAYALAM
                Character.UnicodeScript.SINHALA -> SINHALA
                Character.UnicodeScript.MEETEI_MAYEK -> MEITEI
                else -> OTHER
            }
        }

        /** Script of a word: the script most of its letters use; NEUTRAL without letters. */
        fun ofWord(word: String): Script {
            val counts = IntArray(entries.size)
            var i = 0
            while (i < word.length) {
                val cp = word.codePointAt(i)
                counts[of(cp).ordinal]++
                i += Character.charCount(cp)
            }
            counts[NEUTRAL.ordinal] = 0
            // "大韓民國의": Korean words can carry Hanja, which the Korean voice reads itself
            if (counts[HANGUL.ordinal] > 0) return HANGUL
            // Japanese mixes both scripts; a single の in a Chinese name does not make a sentence Japanese
            if (counts[KANA.ordinal] * 5 >= counts[CJK.ordinal] && counts[KANA.ordinal] > 0) return KANA
            // "用Python写": Chinese is written without spaces, and no other voice reads its characters
            if (counts[CJK.ordinal] > 0) return CJK
            val best = counts.indices.maxBy { counts[it] }
            return if (counts[best] == 0) NEUTRAL else entries[best]
        }

        /**
         * Words of Chinese characters alone in Korean or Japanese text: the voice of that language reads them,
         * the Chinese one would read them in Chinese.
         */
        fun settleHan(scripts: MutableList<Script>, main: Script) {
            val to = if (main == HANGUL || main == KANA) main else if (main != CJK && KANA in scripts) KANA else return
            for (i in scripts.indices) if (scripts[i] == CJK) scripts[i] = to
        }
    }
}

/** A piece of one sentence in one script; [family] = its language when known. */
data class Run(val text: String, val script: Script, val family: String? = null)

/**
 * Splits a sentence into runs by script. Words without letters (numbers,
 * punctuation) follow the surrounding run. Runs in a script other than
 * [mainScript] with fewer than [minForeignWords] words are read by the main
 * voice (merged into the main run), unless the whole sentence is foreign.
 */
class LanguageRuns(var minForeignWords: Int = 3) {

    fun runs(sentence: String, mainScript: Script): List<Run> {
        val words = sentence.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val scripts = words.map { Script.ofWord(it) }.toMutableList()
        Script.settleHan(scripts, mainScript)
        // Neutral words follow the previous word, at the start the next one
        for (i in scripts.indices) if (scripts[i] == Script.NEUTRAL && i > 0) scripts[i] = scripts[i - 1]
        for (i in scripts.indices.reversed()) if (scripts[i] == Script.NEUTRAL && i + 1 < scripts.size) scripts[i] = scripts[i + 1]
        if (scripts.all { it == Script.NEUTRAL }) return listOf(Run(sentence, mainScript))

        // Group into runs
        data class G(val script: Script, val words: MutableList<String>)
        val groups = ArrayList<G>()
        for ((i, wd) in words.withIndex()) {
            val sc = scripts[i]
            if (groups.isNotEmpty() && groups.last().script == sc) groups.last().words.add(wd)
            else groups.add(G(sc, mutableListOf(wd)))
        }
        val allForeign = groups.none { it.script == mainScript }
        if (!allForeign) {
            // Short foreign runs are read by the main voice
            for (gi in groups.indices) {
                val g = groups[gi]
                if (g.script != mainScript && g.words.count { w -> w.any { Character.isLetter(it) } } < minForeignWords) {
                    groups[gi] = G(mainScript, g.words)
                }
            }
        }
        // Merge neighbours with the same script again
        val merged = ArrayList<G>()
        for (g in groups) {
            if (merged.isNotEmpty() && merged.last().script == g.script) merged.last().words.addAll(g.words)
            else merged.add(G(g.script, g.words.toMutableList()))
        }
        return merged.map { Run(it.words.joinToString(" "), it.script) }
    }
}
