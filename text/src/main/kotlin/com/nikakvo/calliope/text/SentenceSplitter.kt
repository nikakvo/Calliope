// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

/**
 * Splits cleaned text into sentences. A sentence ends at . ! ? or an ellipsis
 * (with any closing quotes or brackets) followed by a space and a character
 * that can start a sentence, or at a line break. Abbreviations (Bulgarian and
 * English), initials and decimal numbers do not end a sentence. Sentences
 * longer than [maxChars] are split again at clause marks near the middle, so
 * no single piece takes long to synthesize.
 *
 * Own rules instead of a BreakIterator: the JVM and Android break iterators
 * differ, and with own rules the unit tests show exactly what the phone does.
 */
class SentenceSplitter(private val maxChars: Int = 300) {

    fun split(text: String): List<String> {
        val out = ArrayList<String>()
        for (line in text.split('\n')) {
            val l = line.trim()
            if (l.isNotEmpty()) splitLine(l, out)
        }
        return out.flatMap { splitLong(it) }.filter { s -> s.any { Character.isLetterOrDigit(it) } }
    }

    private fun splitLine(line: String, out: MutableList<String>) {
        var start = 0
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (c == '.' || c == '!' || c == '?' || c == '\u2026') {
                var end = i + 1
                while (end < line.length && (line[end] in ".!?\u2026")) end++
                while (end < line.length && line[end] in CLOSERS) end++
                if (end < line.length && line[end] == ' ' && endsSentence(line, start, i, end)) {
                    out.add(line.substring(start, end).trim())
                    start = end + 1
                    i = start
                    continue
                }
                i = end
                continue
            }
            i++
        }
        if (start < line.length) out.add(line.substring(start).trim())
    }

    /** [dot] is the first terminator, [after] the index of the space after it. */
    private fun endsSentence(line: String, start: Int, dot: Int, after: Int): Boolean {
        // Next visible character must be able to start a sentence
        var n = after
        while (n < line.length && line[n] == ' ') n++
        if (n >= line.length) return true
        var next = line[n]
        var k = n
        while (k < line.length && line[k] in OPENERS) k++
        if (k < line.length) next = line[k]
        val term = line[dot]
        if (term != '.') return !next.isLowerCase()
        if (next.isLowerCase()) return false
        // Word before the period
        var w = dot
        while (w > start && !line[w - 1].isWhitespace()) w--
        val word = line.substring(w, dot).trimStart(*OPENERS.toCharArray())
        if (word.isEmpty()) return true
        // Initials: "J. R. R. Tolkien", "Ив. Вазов" has 2 letters (abbreviation list)
        if (word.length == 1 && word[0].isLetter() && word[0].isUpperCase()) return false
        if (word.lowercase() in ABBREVIATIONS) return false
        // "т.е." / "e.g." style: letters separated by periods
        if (word.contains('.') && word.split('.').all { it.length <= 2 }) return false
        return true
    }

    private fun splitLong(s: String): List<String> {
        if (s.length <= maxChars) return listOf(s)
        val mid = s.length / 2
        var best = -1
        var bestDist = Int.MAX_VALUE
        for ((idx, ch) in s.withIndex()) {
            if (ch in ",;:" && idx + 1 < s.length && s[idx + 1] == ' ') {
                val d = kotlin.math.abs(idx - mid)
                if (d < bestDist) { best = idx; bestDist = d }
            }
        }
        if (best < 0) {
            // No clause mark: split at the space nearest to the middle
            for ((idx, ch) in s.withIndex()) {
                if (ch == ' ') {
                    val d = kotlin.math.abs(idx - mid)
                    if (d < bestDist) { best = idx; bestDist = d }
                }
            }
            if (best < 0) return listOf(s)
            return splitLong(s.substring(0, best).trim()) + splitLong(s.substring(best + 1).trim())
        }
        return splitLong(s.substring(0, best + 1).trim()) + splitLong(s.substring(best + 2).trim())
    }

    companion object {
        private const val CLOSERS = "\"'\u201D\u2019\u00BB\u203A)]}"
        private const val OPENERS = "\"'\u201C\u201E\u2018\u00AB\u2039([{"
        private val ABBREVIATIONS = setOf(
            // Bulgarian
            "г", "гр", "ул", "бул", "кв", "ж.к", "т.е", "т.н", "др", "напр", "вж", "стр", "л",
            "проф", "доц", "акад", "инж", "д-р", "св", "пл", "мин", "сек", "ч", "лв", "ст", "с",
            "обл", "общ", "бел", "прим", "изд", "т", "р", "пр", "сл", "хр", "хил", "млн", "млрд",
            // English
            "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "vs", "etc", "e.g", "i.e",
            "fig", "vol", "mt", "ft", "approx", "dept", "inc", "ltd", "jan", "feb",
            "mar", "apr", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec",
        )
    }
}
