// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Word stress of the Glas BG voices, ported from bgmtts2 / bgmtts3
// (https://huggingface.co/monydochev, MIT License).
package com.nikakvo.calliope.text

import java.text.Normalizer as UnicodeNormalizer

/** Input of the stress model for one sentence (words with two or more vowels). */
class StressInput(
    val ids: LongArray,
    /** Index of the word each token belongs to, -1 = none. */
    val tokenWord: LongArray,
    val words: Int,
    /** Letters per word (columns of [chars]). */
    val letters: Int,
    val chars: LongArray,
    /** Vowels per word (columns of [vowelPos] and [vowelMask]). */
    val vowels: Int,
    val vowelPos: LongArray,
    val vowelMask: BooleanArray,
    val capital: FloatArray,
)

/** Returns the stressed vowels of every word of the input: bit v = vowel v (0-based), a compound can have two. */
fun interface StressModel {
    fun predict(input: StressInput): IntArray
}

/**
 * Puts a grave mark after the stressed vowel of every word with two or more vowels:
 * marks already in the text win, then the closed list of number words, then the model.
 */
internal class GlasStress(private val vocab: Map<String, Int>, private val rules: GlasRules) {

    private class Word(val start: Int, val end: Int, val folded: String, val vowels: Int, val capital: Boolean)

    /** [marked] = text in which the rules have already marked what they know. */
    fun mark(marked: String, model: StressModel?): String {
        var t = WORD.replace(marked) { m -> if (vowelsOf(m.value) >= 2) decomposed(m.value) else m.value }
        t = WORD.replace(t) { numberMark(it.value) }
        val out = StringBuilder(t.length + 32)
        var start = 0
        for (gap in GAP.findAll(t).map { it.range }.toList() + listOf(t.length until t.length)) {
            sentence(t.substring(start, gap.first), model, out)
            if (!gap.isEmpty()) out.append(t, gap.first, gap.last + 1)
            start = gap.last + 1
        }
        return out.toString()
    }

    private fun sentence(seg: String, model: StressModel?, out: StringBuilder) {
        val plain = seg.filter { it != GRAVE && it != ACUTE && it != NONE }
        val words = WORD.findAll(plain).mapNotNull { m ->
            val w = fold(m.value)
            val n = w.count(::isVowel)
            if (n >= 2) Word(m.range.first, m.range.last + 1, w, n, m.value[0].isUpperCase()) else null
        }.toList()
        // null = ask the model, empty = no stress
        val manual = WORD.findAll(seg).filter { vowelsOf(it.value) >= 2 }.map { manual(it.value) }.toList()
        val inserts = ArrayList<Pair<Int, Char>>()
        if (manual.size == words.size) {
            val p = if (model != null && manual.any { it == null }) model.predict(input(plain, words)) else null
            for ((k, w) in words.withIndex()) {
                val stressed = manual[k] ?: p?.let { r -> (0..30).filter { v -> r[k] shr v and 1 == 1 }.toIntArray() } ?: continue
                val at = w.folded.indices.filter { isVowel(w.folded[it]) }
                for (i in stressed.map { it.coerceIn(0, at.size - 1) }.distinct()) inserts += (w.start + at[i] + 1) to GRAVE
            }
        }
        inserts += kept(seg)
        inserts.sortBy { it.first }
        var last = 0
        for ((pos, c) in inserts) {
            out.append(plain, last, pos).append(c)
            last = pos
        }
        out.append(plain, last, plain.length)
    }

    /** Marks the voice must still get: "no stress", and the acute of a stressed "и" standing alone. */
    private fun kept(seg: String): List<Pair<Int, Char>> {
        val out = ArrayList<Pair<Int, Char>>()
        var k = 0
        for ((j, c) in seg.withIndex()) {
            when {
                c == NONE -> out += k to NONE
                c == ACUTE && rules == GlasRules.V3 && j > 0 && seg[j - 1] in "иИ" && (j < 2 || !seg[j - 2].isLetter()) &&
                    (j + 1 >= seg.length || !seg[j + 1].isLetter()) -> out += k to ACUTE
                c != GRAVE && c != ACUTE -> k++
            }
        }
        return out
    }

    private fun numberMark(w: String): String {
        val f = fold(w)
        val i = GlasTables.FIXED_STRESS[f] ?: return w
        if (manual(w) != null) return w
        val at = f.indices.filter { isVowel(f[it]) }.getOrNull(i) ?: return w
        return w.substring(0, at + 1) + GRAVE + w.substring(at + 1)
    }

    private fun decomposed(w: String) = w.replace("ѝ", "и$GRAVE").replace("Ѝ", "И$GRAVE").replace("ѐ", "е$GRAVE").replace("Ѐ", "Е$GRAVE")

    private fun vowelsOf(w: String) = fold(w).count(::isVowel)

    /** Stressed vowels written in the word, null = none written, empty = marked "no stress". */
    private fun manual(w: String): IntArray? {
        var n = 0
        val marks = sortedSetOf<Int>()
        for (c in fold(w)) if (isVowel(c)) n++ else if ((c == GRAVE || c == ACUTE) && n > 0) marks += n - 1
        return if (marks.isNotEmpty()) marks.toIntArray() else if (NONE in w) IntArray(0) else null
    }

    private fun input(plain: String, words: List<Word>): StressInput {
        val (ids, offsets) = tokenize(plain)
        val tokenWord = LongArray(ids.size) { t ->
            val o = offsets[t]
            if (o < 0) -1L else words.indexOfFirst { o >= it.start && o < it.end }.toLong()
        }
        val letters = maxOf(1, words.maxOf { it.folded.length })
        val vowels = maxOf(2, words.maxOf { it.vowels })
        val n = words.size
        val chars = LongArray(n * letters)
        val pos = LongArray(n * vowels)
        val mask = BooleanArray(n * vowels)
        for ((i, w) in words.withIndex()) {
            var v = 0
            for ((k, c) in w.folded.withIndex()) {
                val a = ALPHABET.indexOf(c)
                chars[i * letters + k] = if (a >= 0) a + 2L else 1L
                if (isVowel(c)) { pos[i * vowels + v] = k.toLong(); mask[i * vowels + v] = true; v++ }
            }
        }
        return StressInput(ids, tokenWord, n, letters, chars, vowels, pos, mask, FloatArray(n) { if (words[it].capital) 1f else 0f })
    }

    /** WordPiece tokens of [text] and the character each one starts at (-1 for the markers). */
    private fun tokenize(text: String): Pair<LongArray, IntArray> {
        val pre = ArrayList<Pair<StringBuilder, ArrayList<Int>>>()
        var cur: Pair<StringBuilder, ArrayList<Int>>? = null
        for ((i, ch) in text.withIndex()) {
            for (d in UnicodeNormalizer.normalize(ch.lowercase(), UnicodeNormalizer.Form.NFD)) {
                if (d.isWhitespace()) { cur = null; continue }
                if (isPunct(d)) {
                    pre += StringBuilder().append(d) to arrayListOf(i)
                    cur = null
                    continue
                }
                val c = cur ?: (StringBuilder() to ArrayList<Int>()).also { cur = it; pre += it }
                c.first.append(d)
                c.second += i
            }
        }
        val unk = vocab.getValue("[UNK]")
        val ids = arrayListOf(vocab.getValue("[CLS]"))
        val offsets = arrayListOf(-1)
        for ((sb, at) in pre) {
            val s = sb.toString()
            val found = ArrayList<Pair<Int, Int>>()
            var start = 0
            while (start < s.length && s.length <= 100) {
                var end = s.length
                var hit: Int? = null
                while (start < end) {
                    hit = vocab[(if (start > 0) "##" else "") + s.substring(start, end)]
                    if (hit != null) break
                    end--
                }
                if (hit == null) { found.clear(); break }
                found += hit to at[start]
                start = end
            }
            if (found.isEmpty()) found += unk to at[0]
            for ((id, o) in found) { ids += id; offsets += o }
        }
        while (ids.size > MAX_TOKENS - 1) { ids.removeAt(ids.lastIndex); offsets.removeAt(offsets.lastIndex) }
        ids += vocab.getValue("[SEP]")
        offsets += -1
        return LongArray(ids.size) { ids[it].toLong() } to offsets.toIntArray()
    }

    private fun isPunct(c: Char): Boolean = c.code in 33..47 || c.code in 58..64 || c.code in 91..96 || c.code in 123..126 ||
        when (Character.getType(c).toByte()) {
            Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
            Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
            Character.OTHER_PUNCTUATION -> true
            else -> false
        }

    companion object {
        const val ACUTE = '\u0301'
        const val GRAVE = '\u0300'
        /** After a word: read it without a stress. */
        const val NONE = '\u0331'
        private const val MAX_TOKENS = 256
        private const val VOWELS = "аеиоуъюя"
        private const val ALPHABET = "абвгдежзийклмнопрстуфхцчшщъьюя"
        private val WORD = Regex("[а-яА-ЯѝЍѐЀ\u0300\u0301\u0331]+")
        private val GAP = Regex("(?<=[.!?…])\\s+|\\n")

        private fun isVowel(c: Char) = c in VOWELS

        private fun fold(w: String) = w.lowercase().replace('ѝ', 'и').replace('ѐ', 'е')
    }
}
