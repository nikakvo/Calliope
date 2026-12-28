// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Text side of the Chinese TinyVoca voice, ported from qora-voca-zh by ValueMoonLab,
// https://github.com/ValueMoonLab/qora-voca-zh (Apache License 2.0). Words: jieba (MIT License),
// readings: pypinyin (MIT License).
package com.nikakvo.calliope.text

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Mandarin: numbers and signs in words, the sentence cut into words, their syllables from a dictionary. */
internal class TinyChinese(data: TinyData) : TinyFrontend(TinyTables.zh) {
    private class Syllable(val sounds: List<String>, val tone: Int)

    private val tables: Map<String, List<List<String>>> = LinkedHashMap<String, MutableList<List<String>>>().also { t ->
        var rows: MutableList<List<String>> = ArrayList()
        for (line in String(data.asset("zh/tables.txt"), Charsets.UTF_8).split('\n')) {
            if (line.startsWith("# ")) { rows = ArrayList(); t[line.substring(2)] = rows } else if (line.isNotEmpty()) rows += line.split('\t')
        }
    }
    private val normalizer = ChineseNormalizer(tables)
    private val syllables = tables.getValue("syllables").map { Syllable(it[0].split(' '), it[1].toInt()) }
    private val dictionary = ChineseWords(data.asset("zh/words.bin"))
    private val cutter = ChineseCutter(dictionary, tables.getValue("jieba"), data.asset("zh/hmm.bin"))

    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        val prepared = normalizer.normalize(text)
        var from = 0
        for (i in 0..prepared.length) {
            val mark = prepared.getOrNull(i)?.toString()
            if (mark != null && mark !in MARKS) continue
            for (word in cutter.cut(prepared.substring(from, i))) {
                val ids = dictionary.syllables(word)
                if (ids.isEmpty()) continue
                if (out.lastIsSound()) out.add(SP)
                for (id in ids) for (s in syllables[id].sounds) out.add(s, if (s in table.vowels) syllables[id].tone else 0)
            }
            if (mark != null && (out.size == 0 || out.name(out.size - 1) != mark)) out.add(mark)
            from = i + 1
        }
        return out
    }

    companion object {
        val MARKS: Set<String> = TinyTables.zh.names.subList(5, TinyTables.zh.firstSound).toSet()

        /** Characters that can have a reading. */
        fun isHan(c: Int) = c == 0x3007 || c in 0x3400..0x4DBF || c in 0x4E00..0x9FFF || c in 0x20000..0x2FA1F
    }
}

/**
 * Words with their frequency and reading: sorted UTF-8 lines "word TAB frequency [TAB syllables]",
 * searched in place. The numbers have only bytes above 127, so no line break or tab is among them.
 */
internal class ChineseWords(private val data: ByteArray) {
    /** Start of the first line that is not before [key]. */
    private fun lowerBound(key: ByteArray): Int {
        var lo = 0
        var hi = data.size
        while (lo < hi) {
            var at = (lo + hi) ushr 1
            while (at > lo && data[at - 1] != NL) at--
            if (compare(at, key) < 0) {
                while (data[at] != NL) at++
                lo = at + 1
            } else hi = at
        }
        return lo
    }

    /** The word at [line] against [key]; 0 only for the same word. */
    private fun compare(line: Int, key: ByteArray): Int {
        for (i in key.indices) {
            val b = data[line + i]
            if (b == TAB) return -1
            if (b != key[i]) return (b.toInt() and 255) - (key[i].toInt() and 255)
        }
        return if (data[line + key.size] == TAB) 0 else 1
    }

    /** Frequency of [word], 0 for a mere beginning of longer words, -1 when no word starts like this. */
    fun frequency(word: String): Int {
        val key = word.toByteArray(Charsets.UTF_8)
        val line = lowerBound(key)
        if (line >= data.size) return -1
        for (i in key.indices) if (data[line + i] != key[i]) return -1
        if (data[line + key.size] != TAB) return 0
        var n = 0
        var at = line + key.size + 1
        while (data[at] < 0) n = n * 128 + (data[at++].toInt() and 127)
        return n
    }

    private fun reading(word: String): List<Int>? {
        val key = word.toByteArray(Charsets.UTF_8)
        val line = lowerBound(key)
        if (line >= data.size || compare(line, key) != 0) return null
        var at = line + key.size + 1
        while (data[at] < 0) at++
        if (data[at] != TAB) return null
        val out = ArrayList<Int>()
        at++
        while (data[at] < 0) {
            out += (data[at].toInt() and 127) * 128 + (data[at + 1].toInt() and 127)
            at += 2
        }
        return out
    }

    /** Syllables of [word]: always the longest known part with a reading of its own, else one character. */
    fun syllables(word: String): List<Int> {
        val out = ArrayList<Int>()
        var from = 0
        while (from < word.length) {
            val one = Character.charCount(word.codePointAt(from))
            var end = minOf(word.length, from + MAX_CHARS)
            while (end > from + one) {
                val r = reading(word.substring(from, end))
                if (r != null) { out += r; break }
                end--
            }
            if (end <= from + one) {
                end = from + one
                reading(word.substring(from, end))?.let { out += it }
            }
            from = end
        }
        return out
    }

    private companion object {
        const val NL = '\n'.code.toByte()
        const val TAB = '\t'.code.toByte()

        /** The longest phrase with a reading has 13 characters. */
        const val MAX_CHARS = 16
    }
}

/** Cuts a sentence into words as jieba does: the most likely way through the dictionary, a small model for the rest. */
internal class ChineseCutter(private val words: ChineseWords, settings: List<List<String>>, hmm: ByteArray) {
    private val logTotal = Math.log(settings.first { it[0] == "total" }[1].toDouble())
    private val start = settings.first { it[0] == "start" }.let { doubleArrayOf(it[1].toDouble(), NEVER, NEVER, it[2].toDouble()) }
    private val trans = Array(4) { DoubleArray(4) { NEVER } }.also { t ->
        for (r in settings) if (r[0] == "trans") t[STATES.indexOf(r[1][0])][STATES.indexOf(r[1][1])] = r[2].toDouble()
    }
    private val known = hmm.size / ROW
    private val codes: CharArray
    private val chances: FloatArray

    init {
        val b = ByteBuffer.wrap(hmm)
        codes = CharArray(known) { b.order(ByteOrder.BIG_ENDIAN).getChar(it * ROW) }
        b.order(ByteOrder.LITTLE_ENDIAN)
        chances = FloatArray(known * 4) { b.getFloat(it / 4 * ROW + 2 + it % 4 * 4) }
    }

    fun cut(text: String): List<String> {
        val out = ArrayList<String>()
        var from = 0
        while (from < text.length) {
            if (inWords(text[from])) {
                var to = from
                while (to < text.length && inWords(text[to])) to++
                cutRun(text.substring(from, to), out)
                from = to
            } else {
                val c = text.codePointAt(from)
                val n = Character.charCount(c)
                if (TinyChinese.isHan(c)) out += text.substring(from, from + n)
                from += n
            }
        }
        return out
    }

    /** jieba takes the other characters one by one. */
    private fun inWords(c: Char) = c in '\u4E00'..'\u9FD5'

    private fun cutRun(s: String, out: MutableList<String>) {
        val n = s.length
        val best = DoubleArray(n + 1)
        val next = IntArray(n)
        for (i in n - 1 downTo 0) {
            // Without any word from here the character stands alone
            next[i] = i + 1
            var top = Double.NEGATIVE_INFINITY
            for (j in i + 1..n) {
                val f = words.frequency(s.substring(i, j))
                if (f < 0) break
                if (f == 0) continue
                val p = Math.log(f.toDouble()) - logTotal + best[j]
                if (p >= top) { top = p; next[i] = j }
            }
            if (top == Double.NEGATIVE_INFINITY) top = -logTotal + best[i + 1]
            best[i] = top
        }
        var single = StringBuilder()
        fun flush() {
            val b = single.toString()
            single = StringBuilder()
            if (b.length > 1 && words.frequency(b) <= 0) guess(b, out) else b.forEach { out += it.toString() }
        }
        var i = 0
        while (i < n) {
            if (next[i] - i == 1) single.append(s[i]) else {
                flush()
                out += s.substring(i, next[i])
            }
            i = next[i]
        }
        flush()
    }

    /** Words the dictionary does not have: every character begins, continues or ends a word, or is one. */
    private fun guess(s: String, out: MutableList<String>) {
        val from = Array(s.length) { IntArray(4) }
        var p = DoubleArray(4) { start[it] + chance(s[0], it) }
        for (t in 1 until s.length) {
            p = DoubleArray(4) { y ->
                val e = chance(s[t], y)
                val (a, b) = BEFORE[y]
                val pa = p[a] + trans[a][y] + e
                val pb = p[b] + trans[b][y] + e
                // a is the one Python takes when both are the same
                from[t][y] = if (pa >= pb) a else b
                maxOf(pa, pb)
            }
        }
        val state = IntArray(s.length)
        state[s.length - 1] = if (p[S] >= p[E]) S else E
        for (t in s.length - 1 downTo 1) state[t - 1] = from[t][state[t]]
        var begin = 0
        var done = 0
        for (i in s.indices) when (state[i]) {
            B -> begin = i
            E -> { out += s.substring(begin, i + 1); done = i + 1 }
            S -> { out += s.substring(i, i + 1); done = i + 1 }
        }
        if (done < s.length) out += s.substring(done)
    }

    private fun chance(c: Char, state: Int): Double {
        val i = codes.binarySearch(c)
        val v = if (i < 0) Float.NaN else chances[i * 4 + state]
        return if (v.isNaN()) NEVER else v.toDouble()
    }

    private companion object {
        const val STATES = "BMES"
        const val B = 0
        const val M = 1
        const val E = 2
        const val S = 3
        const val NEVER = -3.14e100
        const val ROW = 18

        /** The states that can stand before B M E S, the one later in the alphabet first. */
        val BEFORE = arrayOf(S to E, M to B, M to B, S to E)
    }
}
