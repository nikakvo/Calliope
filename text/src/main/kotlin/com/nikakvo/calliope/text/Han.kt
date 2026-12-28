// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

/** Chinese has no spaces between words or sentences. */
internal object Han {
    fun isHan(c: Char) = c in '\u4E00'..'\u9FFF' || c in '\u3400'..'\u4DBF'

    private val latin = Regex("[A-Za-z](?:[A-Za-z0-9'.-]*[A-Za-z0-9])?")
    private val roman = Regex("[IVXLCDM]+")

    /**
     * A space between Chinese characters and a Latin word, so the word can get a voice of its language.
     * Single letters, units ("5GB") and Roman numerals before a counter stay where they are.
     */
    fun spaced(text: MappedText): MappedText {
        val s = text.text
        if (s.none(::isHan)) return text
        return latin.replaceMapped(text) { m ->
            val before = s.getOrNull(m.range.first - 1)
            val after = s.getOrNull(m.range.last + 1)
            if (m.value.count { it.isLetter() } < 2 || before?.isDigit() == true || after != null && after in "期型级代世类" && roman.matches(m.value)) m.value
            else (if (before != null && isHan(before)) " " else "") + m.value + if (after != null && isHan(after)) " " else ""
        }
    }
}
