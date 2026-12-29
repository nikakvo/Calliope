// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

/** One spoken word of a sentence: samples [start] until [end] from the sentence start, [weight] phonemes. */
data class PhonemeWord(val start: Int, val end: Int, val weight: Int)

/** Word timing from libpiper's phoneme alignments. */
object PhonemeWords {
    private const val NOT_PHONEMES = ".,;:!?¡¿—–-…\"'«»()[]„“”‘’ˈˌː^\$_"

    /**
     * Splits one sentence into spoken words. [phonemes] has one codepoint per phoneme id
     * (an id and its pad give the same codepoint twice), [alignments] the samples of each.
     * Words end at a space; punctuation, stress marks and the begin/end/pad symbols are
     * not counted as phonemes, and words without phonemes are dropped.
     */
    fun parse(phonemes: IntArray, alignments: IntArray): List<PhonemeWord> {
        if (phonemes.size != alignments.size) return emptyList()
        val out = ArrayList<PhonemeWord>()
        var pos = 0
        var wordStart = -1
        var wordEnd = 0
        var entries = 0
        fun close() {
            // Every phoneme is an id plus its pad: two entries
            val w = (entries + 1) / 2
            if (wordStart >= 0 && w > 0) out.add(PhonemeWord(wordStart, wordEnd, w))
            wordStart = -1; entries = 0
        }
        for (i in phonemes.indices) {
            val c = phonemes[i]
            val n = alignments[i].coerceAtLeast(0)
            if (c == ' '.code) {
                close()
            } else if (c > 0 && (c > 0xFFFF || c.toChar() !in NOT_PHONEMES)) {
                if (wordStart < 0) wordStart = pos
                wordEnd = pos + n
                entries++
            }
            pos += n
        }
        close()
        return out
    }
}

/**
 * Maps the written tokens of a piece to espeak's spoken words. espeak merges clitics
 * ("В начало" is one spoken word) and splits numbers, so counts often differ; a dynamic
 * program matches token lengths (letters, digits count [DIGIT_WEIGHT]) to phoneme counts,
 * allowing up to 4 tokens per spoken word or one token over up to 12 spoken words.
 * Host check: 98.6 to 99.5% of tokens on the same word as an oracle (bg, en, de, es).
 */
object WordAligner {
    const val DIGIT_WEIGHT = 8
    private const val HAN_WEIGHT = 2
    private const val EASTERN_DIGIT_WEIGHT = 3
    private const val KANJI_WEIGHT = 3
    private const val SILENT_FIRST = 11 // the consonant that is only written
    private const val MERGE_PENALTY = 1.0
    private const val MAX_TOKENS = 4
    private const val MAX_WORDS = 12 // "1746-1785"

    /** Sounds of a [token] of Korean or Japanese text: a syllable of Hangul has two or three, a kana two, a kanji about three. */
    fun easternWeight(token: CharSequence): Int {
        var w = 0
        for (c in token) w += when {
            c.isDigit() -> EASTERN_DIGIT_WEIGHT
            c in '\uAC00'..'\uD7A3' -> (if ((c - '\uAC00') / 588 == SILENT_FIRST) 1 else 2) + if ((c - '\uAC00') % 28 == 0) 0 else 1
            c == '\u30FC' || c in "ゃゅょャュョっッんン" -> 1
            Han.isKana(c) -> 2
            Han.isHan(c) -> KANJI_WEIGHT
            c.isLetter() -> 1
            else -> 0
        }
        return maxOf(w, 1)
    }

    fun weight(token: CharSequence): Int {
        var w = 0
        for (c in token) if (c.isDigit()) w += DIGIT_WEIGHT else if (Han.isHan(c)) w += HAN_WEIGHT else if (c.isLetter()) w++
        return maxOf(w, 1)
    }

    /** For each token the index of the spoken word it starts in, or null when no match exists. */
    fun align(tokens: IntArray, words: IntArray): IntArray? = alignWithCost(tokens, words)?.first

    /** [align] plus the total cost of the match (lower = better). */
    fun alignWithCost(tokens: IntArray, words: IntArray): Pair<IntArray, Double>? {
        val n = tokens.size
        val m = words.size
        if (n == 0 || m == 0) return null
        val inf = Double.MAX_VALUE
        val cost = Array(n + 1) { DoubleArray(m + 1) { inf } }
        val backI = Array(n + 1) { IntArray(m + 1) { -1 } }
        val backJ = Array(n + 1) { IntArray(m + 1) { -1 } }
        cost[0][0] = 0.0
        for (i in 0..n) for (j in 0..m) {
            val c0 = cost[i][j]
            if (c0 == inf) continue
            if (j + 1 <= m) {
                var t = 0
                for (a in 1..MAX_TOKENS) {
                    if (i + a > n) break
                    t += tokens[i + a - 1]
                    val c = c0 + diff(t, words[j]) + MERGE_PENALTY * (a - 1)
                    if (c < cost[i + a][j + 1]) { cost[i + a][j + 1] = c; backI[i + a][j + 1] = i; backJ[i + a][j + 1] = j }
                }
            }
            if (i + 1 <= n) {
                var p = words.getOrElse(j) { 0 }
                for (b in 2..MAX_WORDS) {
                    if (j + b > m) break
                    p += words[j + b - 1]
                    val c = c0 + diff(tokens[i], p) + MERGE_PENALTY * (b - 1)
                    if (c < cost[i + 1][j + b]) { cost[i + 1][j + b] = c; backI[i + 1][j + b] = i; backJ[i + 1][j + b] = j }
                }
            }
        }
        if (cost[n][m] == inf) return null
        val start = IntArray(n)
        var i = n
        var j = m
        while (i != 0 || j != 0) {
            val pi = backI[i][j]
            val pj = backJ[i][j]
            for (k in pi until i) start[k] = pj
            i = pi; j = pj
        }
        return start to cost[n][m]
    }

    private fun diff(a: Int, b: Int): Double = kotlin.math.abs(a - b).toDouble() / maxOf(a, b, 1)
}

/** A word to highlight: spoken from [sample] (sentence-relative), text [start] until [end] of the piece. */
data class WordMark(val sample: Int, val start: Int, val end: Int)

/**
 * Marks in the original utterance text: piece offsets go through [source]'s map, and
 * words that come from the same original span ("07.12.2026" read as six words) give
 * one mark, at the first of them.
 */
fun List<WordMark>.toSource(source: MappedText): List<WordMark> {
    val out = ArrayList<WordMark>(size)
    for (m in this) {
        if (m.end > source.length) continue
        val sp = source.span(m.start, m.end) ?: continue
        val last = out.lastOrNull()
        if (last != null && sp.first < last.end) {
            // Overlaps the previous word: one original span read as several words
            if (sp.last + 1 > last.end) out[out.lastIndex] = last.copy(end = sp.last + 1)
            continue
        }
        out.add(WordMark(m.sample, sp.first, sp.last + 1))
    }
    return out
}

/** Where a sample of a piece lands in the audio of the whole utterance. */
object MarkClock {
    /**
     * [sample] of the piece at the voice rate -> frame of the utterance: minus the
     * trimmed leading silence, resampled to [outRate], divided by the Sonic [stretch]
     * speed (1 = none), plus the frames already emitted before the piece.
     */
    fun frame(sample: Long, leadTrim: Long, voiceRate: Int, outRate: Int, stretch: Float, framesBefore: Long): Long {
        val s = (sample - leadTrim).coerceAtLeast(0)
        val res = s.toDouble() * outRate / voiceRate
        return framesBefore + (res / stretch).toLong()
    }
}

/**
 * Word marks of one piece, sentence by sentence as libpiper reports alignments.
 * espeak starts a new sentence after . ? !, so the tokens are grouped the same way.
 */
class PieceWordTimer(private val text: String, /** Sounds of a word when the voice knows them: a kanji can have one or six. */ sounds: ((String) -> Int)? = null) {
    private class Token(val start: Int, val end: Int, val weight: Int, val endsSentence: Boolean)

    private val eastern = text.any { Han.isKana(it) || it in '\uAC00'..'\uD7A3' }
    private val tokens: List<Token> = (if (text.any(Han::isKana)) japaneseRe else tokenRe).findAll(text).mapNotNull { m ->
        val s = m.value
        if (s.none { it.isLetterOrDigit() }) return@mapNotNull null
        // Highlight the word without surrounding punctuation
        var a = 0
        var b = s.length
        while (a < b && !s[a].isLetterOrDigit()) a++
        while (b > a && !s[b - 1].isLetterOrDigit()) b--
        // Vowel signs and accents after the last letter belong to the word
        while (b < s.length && Character.getType(s[b]).toByte() in SIGNS) b++
        val tail = s.substring(b).trimEnd { it in CLOSERS }
        Token(m.range.first + a, m.range.first + b, if (eastern) sounds?.invoke(s)?.takeIf { it > 0 } ?: WordAligner.easternWeight(s) else WordAligner.weight(s), tail.isNotEmpty() && tail.last() in ENDS)
    }.toList()
    private var cursor = 0
    private val counted = eastern && sounds != null

    /** The sounds of every token are known: each one starts at the spoken word nearest to the sounds before it. The first [own] words belong to this part. */
    private fun bySounds(words: List<PhonemeWord>, own: Int): List<WordMark> {
        val tokens = tokens.subList(cursor, tokens.size)
        val before = IntArray(words.size)
        for (i in 1 until words.size) before[i] = before[i - 1] + words[i - 1].weight
        val scale = (before.last() + words.last().weight).toDouble() / tokens.sumOf { it.weight }
        val starts = IntArray(tokens.size)
        var at = 0
        var w = 0
        for ((k, t) in tokens.withIndex()) {
            val want = at * scale
            while (w + 1 < words.size && kotlin.math.abs(before[w + 1] - want) <= kotlin.math.abs(before[w] - want)) w++
            starts[k] = w
            at += t.weight
        }
        val mine = starts.count { it < own }
        cursor += mine
        return (0 until mine).filter { it == 0 || starts[it] != starts[it - 1] }.map { k ->
            val last = (k until tokens.size).last { starts[it] == starts[k] }
            WordMark(words[starts[k]].start, tokens[k].start, tokens[last].end)
        }
    }

    /**
     * Marks of the next sentence from its phonemes and alignments (empty when it cannot be
     * matched). The sentence ends at the token after which the match is best, among the
     * next few tokens that end with . ? ! and the last token (abbreviations like "т.е."
     * end with a dot but espeak may read on). [ahead]: the
     * sounds of all parts still to come, from a voice that knows them (empty at the last part). Then the
     * whole rest of the text is matched, and only the marks of this part are given.
     */
    fun nextSentence(phonemes: IntArray, alignments: IntArray, ahead: IntArray? = null): List<WordMark> {
        if (cursor >= tokens.size) return emptyList()
        val own = PhonemeWords.parse(phonemes, alignments)
        if (own.isEmpty()) return emptyList()
        val words = if (ahead == null) own else own + PhonemeWords.parse(ahead, IntArray(ahead.size))
        if (counted) return bySounds(words, own.size)
        val ww = IntArray(words.size) { words[it].weight }
        var best: Pair<IntArray, Double>? = null
        var bestEnd = -1
        var candidates = 0
        var end = cursor
        while (end < tokens.size && candidates < MAX_CANDIDATES) {
            if (tokens[end].endsSentence && ahead == null || end == tokens.size - 1) {
                candidates++
                val group = tokens.subList(cursor, end + 1)
                val r = WordAligner.alignWithCost(IntArray(group.size) { group[it].weight }, ww)
                if (r != null && (best == null || r.second < best.second)) { best = r; bestEnd = end }
            }
            end++
        }
        if (best == null) {
            // No match: skip to the next sentence end so later sentences stay in step
            while (cursor < tokens.size - 1 && !tokens[cursor].endsSentence) cursor++
            cursor++
            return emptyList()
        }
        val starts = best.first
        val group = tokens.subList(cursor, cursor + starts.count { it < own.size })
        cursor = if (ahead == null) bestEnd + 1 else cursor + group.size
        val out = ArrayList<WordMark>()
        var k = 0
        while (k < group.size) {
            // Tokens spoken as one word share one mark over their whole span
            var e = k
            while (e + 1 < group.size && starts[e + 1] == starts[k]) e++
            out.add(WordMark(words[starts[k]].start, group[k].start, group[e].end))
            k = e + 1
        }
        return out
    }

    companion object {
        private const val MAX_CANDIDATES = 4
        private val SIGNS = setOf(Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK)
        private const val ENDS = Marks.SENTENCE
        private const val HAN = "\\u4E00-\\u9FFF\\u3400-\\u4DBF"

        /** Between spaces; every Chinese character with the marks after it. */
        private val tokenRe = Regex("[$HAN][^ $HAN\\p{L}\\p{N}]*|[^ $HAN]+")
        /** Japanese: a word in kanji or katakana with its endings in hiragana and the marks after it, a number with its counter. */
        private const val KATA = "\\u30A1-\\u30FA\\u30FC\\u3005"
        private const val HIRA = "\\u3041-\\u3096"
        private val japaneseRe = Regex("(?:(?:[0-9][0-9,.:]*)?[$HAN$KATA]+[$HIRA]*|[$HIRA]+)[^ $HAN$KATA$HIRA\\p{L}\\p{N}]*|[^ $HAN$KATA$HIRA]+")
        private const val CLOSERS = "\"'\u201D\u2019\u201C\u00BB\u203A)]}"
    }
}
