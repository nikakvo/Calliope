// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

/** Chinese and Japanese have no spaces between words or sentences. */
internal object Han {
    fun isHan(c: Char) = c in '\u4E00'..'\u9FFF' || c in '\u3400'..'\u4DBF'

    /** Hiragana, katakana and the marks that go with them. */
    fun isKana(c: Char) = c in '\u3041'..'\u3096' || c in '\u30A1'..'\u30FA' || c == '\u30FC'

    /** Length in Chinese characters: two kana take about as long as one. */
    fun length(s: String) = s.count(::isHan) + s.count(::isKana) / 2

    private val latin = Regex("[A-Za-z](?:[A-Za-z0-9'.-]*[A-Za-z0-9])?")
    private val roman = Regex("[IVXLCDM]+")

    /** Capitals ("NASA"), units after a number, web addresses and loanwords ("Wi-Fi") are read in Japanese. */
    private fun staysJapanese(word: String, before: String, after: Char?) =
        word.none { it.isLowerCase() } || before.trimEnd().lastOrNull()?.isDigit() == true || before.lastOrNull().let { it != null && it in JOINERS } ||
            after != null && after in JOINERS || word.lowercase() in JapaneseTables.latinLexicalized

    private const val JOINERS = "@/:._-&=?#%"

    /**
     * A space between Chinese characters and a Latin word, so the word can get a voice of its language.
     * Single letters, units ("5GB") and Roman numerals before a counter stay where they are.
     */
    fun spaced(text: MappedText): MappedText {
        val s = text.text
        val japanese = s.any(::isKana)
        if (!japanese && s.none(::isHan)) return text
        fun wide(c: Char?) = c != null && (isHan(c) || isKana(c))
        return latin.replaceMapped(text) { m ->
            val before = s.getOrNull(m.range.first - 1)
            val after = s.getOrNull(m.range.last + 1)
            if (m.value.count { it.isLetter() } < 2 || before?.isDigit() == true || after != null && after in "期型级代世类" && roman.matches(m.value)) m.value
            else if (japanese && staysJapanese(m.value, s.substring(0, m.range.first), after)) m.value
            else (if (wide(before)) " " else "") + m.value + if (wide(after)) " " else ""
        }
    }
}
