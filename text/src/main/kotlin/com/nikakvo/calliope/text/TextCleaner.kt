// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

/**
 * Cleans raw text as client apps send it (book readers, TalkBack) before it is
 * split and phonemized:
 * - removes soft hyphens and zero-width characters,
 * - collapses runs of spaces and tabs (justified text gives double spaces),
 * - keeps single line breaks as hard sentence breaks,
 * - drops leading spaces and punctuation (a removed dialogue dash leaves them),
 * - folds punctuation repeated across spaces (Librera sends "му. .").
 * Returns an empty string when nothing speakable is left.
 */
object TextCleaner {
    /** The joiner between two Arabic letters stays: in Persian it parts a word ("mi-ravam"). */
    private val invisible = Regex("[\u00AD\u200B\u200D\u2060\uFEFF]|(?<![\u0600-\u06FF])\u200C|\u200C(?![\u0600-\u06FF])")
    private val spaces = Regex("[\\t\\x0B\\f\\u00A0\\u2000-\\u200A\\u202F\\u205F\\u3000 ]+")
    private val lineBreaks = Regex("\\s*(\\r\\n|\\r|\\n|\\u2028|\\u2029)\\s*")
    private val repeatedPunct = Regex("([.!?\u2026,;:])(?:\\s+[.!?\u2026,;:])+")
    private val spaceBeforePunct = Regex(" +([.!?\u2026,;:\u0964\u0965\uABEB\u1C7E\u1C7F\u06D4\u061F\u060C\u061B])")

    fun clean(raw: CharSequence): String = cleanMapped(raw).text

    /** [clean] that keeps the map to the original text (word highlight). */
    fun cleanMapped(raw: CharSequence): MappedText {
        var s = MappedText.of(raw.toString())
        // Malayalam letters in the old way of writing end in a joiner, the only one that is heard
        if ('\u200D' in s.text) s = TinyMalayalam.oldChillu.replaceMapped(s) { TinyMalayalam.chillu(it.value) }
        s = invisible.replaceMapped(s, "")
        s = lineBreaks.replaceMapped(s) { "\n" }
        s = spaces.replaceMapped(s) { " " }
        s = repeatedPunct.replaceMapped(s) { it.groupValues[1] }
        s = spaceBeforePunct.replaceMapped(s) { it.groupValues[1] }
        s = s.trim()
        // Drop leading characters until the first letter or digit
        val t = s.text
        var start = 0
        while (start < t.length && !Character.isLetterOrDigit(t.codePointAt(start))) {
            start += Character.charCount(t.codePointAt(start))
        }
        s = s.slice(start, t.length).trim()
        return if (s.text.any { Character.isLetterOrDigit(it) }) s else MappedText.of("")
    }
}
