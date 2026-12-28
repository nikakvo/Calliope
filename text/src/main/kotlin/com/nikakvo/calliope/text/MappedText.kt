// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

/**
 * Text that remembers where every character came from in the original
 * utterance text: character i of [text] stands for original characters
 * [start] (i) until [end] (i). Cleanup, splitting, normalization and the user
 * dictionary keep this map, so a spoken word can be shown (rangeStart) on the
 * exact span the client sent, also when "07.12.2026" was read as words.
 */
class MappedText private constructor(
    val text: String,
    private val start: IntArray,
    private val end: IntArray,
) : CharSequence {

    override val length: Int get() = text.length
    override fun get(index: Int): Char = text[index]
    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = text.subSequence(startIndex, endIndex)
    override fun toString(): String = text

    fun sourceStart(i: Int): Int = start[i]
    fun sourceEnd(i: Int): Int = end[i]

    /** Original span of the characters [from] until [to] (null for an empty range). */
    fun span(from: Int, to: Int): IntRange? {
        if (from >= to) return null
        var s = Int.MAX_VALUE
        var e = Int.MIN_VALUE
        for (i in from until to) {
            if (start[i] < s) s = start[i]
            if (end[i] > e) e = end[i]
        }
        return s until e
    }

    fun slice(from: Int, to: Int): MappedText =
        MappedText(text.substring(from, to), start.copyOfRange(from, to), end.copyOfRange(from, to))

    fun trim(): MappedText {
        var a = 0
        var b = text.length
        while (a < b && text[a].isWhitespace()) a++
        while (b > a && text[b - 1].isWhitespace()) b--
        return if (a == 0 && b == text.length) this else slice(a, b)
    }

    /** This text, a space and [next]; the space stands for the end of this text. */
    fun joined(next: MappedText): MappedText {
        if (isEmpty()) return next
        val b = Builder()
        b.appendMapped(this, 0, length)
        b.append(" ", end[length - 1], end[length - 1])
        b.appendMapped(next, 0, next.length)
        return b.build()
    }

    /** Finds [part] (a substring of this text) from [from] on; the slice, or null. */
    fun find(part: String, from: Int): Pair<MappedText, Int>? {
        val i = text.indexOf(part, from)
        if (i < 0) return null
        return slice(i, i + part.length) to i + part.length
    }

    /** [newText] instead of this text: unchanged text keeps its map, else all of it maps to this span. */
    fun rewritten(newText: String): MappedText {
        if (newText == text) return this
        val b = Builder()
        val sp = span(0, length)
        b.append(newText, sp?.first ?: 0, sp?.let { it.last + 1 } ?: 0)
        return b.build()
    }

    internal class Builder {
        private val sb = StringBuilder()
        private var s = IntArray(16)
        private var e = IntArray(16)

        private fun grow(n: Int) {
            if (sb.length + n > s.size) {
                val size = maxOf(s.size * 2, sb.length + n)
                s = s.copyOf(size)
                e = e.copyOf(size)
            }
        }

        fun appendMapped(src: MappedText, from: Int, to: Int) {
            grow(to - from)
            for (i in from until to) {
                s[sb.length] = src.start[i]
                e[sb.length] = src.end[i]
                sb.append(src.text[i])
            }
        }

        /** Appends [chars] that all stand for the original span [a] until [b]. */
        fun append(chars: CharSequence, a: Int, b: Int) {
            grow(chars.length)
            for (c in chars) {
                s[sb.length] = a
                e[sb.length] = b
                sb.append(c)
            }
        }

        fun build(): MappedText = MappedText(sb.toString(), s.copyOf(sb.length), e.copyOf(sb.length))
    }

    companion object {
        /** Original text: every character maps to itself. */
        fun of(text: String): MappedText =
            MappedText(text, IntArray(text.length) { it }, IntArray(text.length) { it + 1 })
    }
}

/**
 * [Regex.replace] for mapped text: an unchanged match keeps its map, a changed
 * one maps every new character to the whole original span of the match.
 */
fun Regex.replaceMapped(input: MappedText, transform: (MatchResult) -> CharSequence): MappedText {
    var m = find(input.text) ?: return input
    val b = MappedText.Builder()
    var last = 0
    while (true) {
        val r = m.range
        b.appendMapped(input, last, r.first)
        val rep = transform(m).toString()
        if (rep == m.value) {
            b.appendMapped(input, r.first, r.last + 1)
        } else {
            // Characters the replacement keeps at its start and end keep their map
            // ("Louis XIV" -> "Louis the fourteenth": "Louis" still points at "Louis")
            val v = m.value
            var pre = 0
            while (pre < rep.length && pre < v.length && rep[pre] == v[pre]) pre++
            var suf = 0
            while (suf < rep.length - pre && suf < v.length - pre && rep[rep.length - 1 - suf] == v[v.length - 1 - suf]) suf++
            b.appendMapped(input, r.first, r.first + pre)
            val from = r.first + pre
            val to = r.last + 1 - suf
            val span = input.span(from, to)
            // A deletion stands at the position of its neighbours
            val a = span?.first ?: when {
                from < input.length -> input.sourceStart(from)
                from > 0 -> input.sourceEnd(from - 1)
                else -> 0
            }
            val z = span?.let { it.last + 1 } ?: a
            b.append(rep.substring(pre, rep.length - suf), a, z)
            b.appendMapped(input, to, r.last + 1)
        }
        last = r.last + 1
        m = m.next() ?: break
    }
    b.appendMapped(input, last, input.length)
    return b.build()
}

/** Literal replacement (no group references) for mapped text. */
fun Regex.replaceMapped(input: MappedText, replacement: String): MappedText {
    require('$' !in replacement && '\\' !in replacement) { "group references are not supported" }
    return replaceMapped(input) { replacement }
}
