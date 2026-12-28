// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Persian rules of the TinyVoca voice, ported from https://huggingface.co/oddadmix/tiny-voca-persian
// (front end fa-1, Apache License 2.0). The readings come from the model persian-g2p-tiny
// (https://huggingface.co/mehdi-hf/persian-g2p-tiny, MIT License), which is downloaded with the voice.
package com.nikakvo.calliope.text

internal class TinyPersian(private val data: TinyData) : TinyFrontend(TinyTables.fa) {
    private val known = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > 200
    }

    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        for ((phrase, mark) in phrases(PersianNormalizer.normalize(text))) {
            val words = pieces(phrase).joinToString(" ") { p -> known.getOrPut(p) { read(p) } }.split(' ').filter { it.isNotEmpty() }
            if (words.isEmpty()) continue
            val written = word.findAll(phrase).map { it.value }.toList()
            if (out.lastIsSound()) out.add(SP)
            words.forEachIndexed { i, w ->
                if (i > 0) out.add(SP)
                add(out, w, if (written.size == words.size) MI.any { written[i].startsWith(it) } else null)
            }
            if (mark != null) out.add(MARKS.getValue(mark))
        }
        return out
    }

    /** [verb]: starts with the prefix of a verb, which takes the stress; null = not known, guess from the sounds. */
    private fun add(out: Tokens, word: String, verb: Boolean?) {
        val stem = word.substringBefore('-')
        val vowels = stem.indices.filter { stem[it] in VOWELS }
        val stressed = if (vowels.isEmpty() || stem in UNSTRESSED) -1
        else if (verb ?: ((word.startsWith("mi") || word.startsWith("nemi")) && vowels.size >= 3)) vowels.first() else vowels.last()
        // The ezafe behind the first "-" is part of the word
        (stem + word.substringAfter('-', "")).forEachIndexed { i, c -> out.add(SOUNDS[c] ?: UNK, if (i == stressed) 1 else 0) }
    }

    /** The phrases between pauses, each with the mark that closes it; those without a Persian letter are not spoken. */
    private fun phrases(text: String): List<Pair<String, Char?>> {
        val out = ArrayList<Pair<String, Char?>>()
        var at = 0
        while (at < text.length) {
            var end = at
            while (end < text.length && text[end] !in MARKS) end++
            val mark = text.getOrNull(end)
            val phrase = spaces.replace(text.substring(at, end), " ").trim()
            if (word.containsMatchIn(phrase)) out += phrase to mark
            else if (mark != null && out.isNotEmpty() && out.last().second == null) out[out.lastIndex] = out.last().first to mark
            while (end < text.length && text[end] in MARKS) end++
            at = end
        }
        return out
    }

    /** The model reads 511 bytes at most: a longer phrase is cut between words. */
    private fun pieces(phrase: String): List<String> {
        if (phrase.toByteArray().size <= MAX_BYTES) return listOf(phrase)
        val out = ArrayList<String>()
        var cur = ""
        for (w in phrase.split(' ')) {
            val next = if (cur.isEmpty()) w else "$cur $w"
            if (cur.isNotEmpty() && next.toByteArray().size > MAX_BYTES / 2) { out += cur; cur = w } else cur = next
        }
        return out + cur
    }

    /** Bytes in, bytes out: byte + 3, and 1 for the end. */
    private fun read(phrase: String): String {
        val bytes = phrase.toByteArray().take(MAX_BYTES)
        val answer = data.logits("g2p", LongArray(bytes.size + 1) { if (it < bytes.size) (bytes[it].toInt() and 255) + 3L else 1L })
        val out = StringBuilder()
        for (x in answer) {
            val id = x.toInt()
            if (id == 1) break
            if (id in 3..258) out.append((id - 3).toChar())
        }
        return spaces.replace(out, " ").trim()
    }

    private companion object {
        const val MAX_BYTES = 511
        const val VOWELS = "aAeoiu"
        val MI = listOf("\u0645\u06CC\u200C", "\u0646\u0645\u06CC\u200C")
        val UNSTRESSED = "va be az ?az dar tA ke bA rA yA bar na ?o o".split(' ').toSet()
        val SOUNDS = "a=a A=ɑː e=e o=o i=iː u=uː S=ʃ Z=ʒ C=tʃ j=dʒ y=j ?=ʔ q=q g=ɡ b=b t=t d=d k=k f=f v=v p=p s=s z=z x=x h=h m=m n=n l=l r=r"
            .split(' ').associate { it[0] to it.substring(2) }
        val MARKS = mapOf(
            '\u060C' to ",", ',' to ",", '.' to ".", '\u061F' to "?", '?' to "?", '!' to "!", '\u061B' to ";", ';' to ";", ':' to ":", '\u2026' to "\u2026",
        )
        val word = Regex("[\u0600-\u06FF\u200C]+")
        val spaces = Regex("\\s+")
    }
}

/** One form of every letter, numbers in words. */
internal object PersianNormalizer {
    private val ONES = "صفر یک دو سه چهار پنج شش هفت هشت نه ده یازده دوازده سیزده چهارده پانزده شانزده هفده هجده نوزده".split(' ')
    private val TENS = "  بیست سی چهل پنجاه شصت هفتاد هشتاد نود".split(' ')
    private val HUNDREDS = " صد دویست سیصد چهارصد پانصد ششصد هفتصد هشتصد نهصد".split(' ')
    private val SCALES = listOf(1_000_000_000_000L to "تریلیون", 1_000_000_000L to "میلیارد", 1_000_000L to "میلیون", 1000L to "هزار")
    private val MONTHS = "فروردین اردیبهشت خرداد تیر مرداد شهریور مهر آبان آذر دی بهمن اسفند".split(' ')

    fun words(n: Long): String {
        if (n == 0L) return ONES[0]
        val out = ArrayList<String>()
        var rest = n
        for ((value, name) in SCALES) if (rest >= value) {
            val count = rest / value
            rest %= value
            out += if (value == 1000L && count == 1L) name else "${words(count)} $name"
        }
        var r = rest.toInt()
        if (r >= 100) { out += HUNDREDS[r / 100]; r %= 100 }
        if (r >= 20) { out += TENS[r / 10]; r %= 10 }
        if (r > 0) out += ONES[r]
        return out.joinToString(" و ")
    }

    /** Digit by digit when it is longer than any amount. */
    private fun number(s: String): String = if (s.length > 15) s.map { ONES[it - '0'] }.joinToString(" ") else words(s.toLong())

    /** "3.05": the zeros behind the point are spoken (the original drops them). */
    private fun fraction(s: String): String {
        val rest = s.trimStart('0')
        return (List(s.length - rest.length) { ONES[0] } + listOfNotNull(if (rest.isEmpty()) null else number(rest))).joinToString(" ")
    }

    private const val LETTER = "\u0600-\u06FF"
    private val date = py("(?<![\\d/])(1[2-4]\\d\\d)/(\\d{1,2})/(\\d{1,2})(?![\\d/])")
    private val time = py("(?<![\\d:])([01]?\\d|2[0-3]):([0-5]\\d)(?![\\d:])")
    private val thousands = py("(?<=\\d)[,\u066C](?=\\d{3}\\b)")
    private val percent = py("(\\d+(?:[.\u066B]\\d+)?)\\s*[%\u066A]")
    private val decimal = py("(\\d+)[.\u066B/](\\d+)")
    private val numberRe = py("\\d+")
    private val spaces = Regex("[ \\t\u00A0]+")
    private val joiner = Regex(" ?\u200C ?")
    private val spaceBeforeMark = Regex(" ([\u060C\u061B:.!\u061F?])")
    /** Prefix of a verb and ending of a plural written with a space: one word. */
    private val mi = Regex("(?<![$LETTER\u200C])(\u0646?\u0645\u06CC) (?=[$LETTER])")
    private val ha = Regex("(?<=[$LETTER]) (ها|های|هایی|هایم|هایت|هایش|هایمان|هایتان|هایشان)(?![$LETTER\u200C])")

    fun normalize(text: String): String {
        val b = StringBuilder(text.length)
        // The ezafe on a silent h as the sign the model reads as one
        for (c in text.replace("\u0647\u0654", "\u0647\u0650").replace("\u06C0", "\u0647\u0650")) when (c) {
            in '\u06F0'..'\u06F9' -> b.append('0' + (c - '\u06F0'))
            in '\u0660'..'\u0669' -> b.append('0' + (c - '\u0660'))
            '\u064A', '\u0649' -> b.append('\u06CC')
            '\u0643' -> b.append('\u06A9')
            '\u0629' -> b.append('\u0647')
            '\u0640', '\u200F', '\u200E', '\u064E', '\u064F', '\u0652', '\u0651', '\u0670', '\u0654' -> {}
            else -> b.append(c)
        }
        var s = b.toString()
        if (s.any { it in '0'..'9' }) {
            s = date.replace(s) { m ->
                val (y, mo, d) = m.destructured
                if (mo.toInt() !in 1..12 || d.toInt() !in 1..31) m.value else " ${number(d)} ${MONTHS[mo.toInt() - 1]} ${number(y)} "
            }
            s = time.replace(s) { m ->
                val min = m.groupValues[2].toLong()
                " ${number(m.groupValues[1])}" + if (min == 0L) " " else " و ${words(min)} دقیقه "
            }
            s = percent.replace(thousands.replace(s, "")) { it.groupValues[1] + " درصد" }
            s = decimal.replace(s) { "${number(it.groupValues[1])} ممیز ${fraction(it.groupValues[2])}" }
            s = numberRe.replace(s) { " ${number(it.value)} " }
        }
        s = joiner.replace(spaces.replace(s, " "), "\u200C")
        s = spaceBeforeMark.replace(s) { it.groupValues[1] }
        s = mi.replace(s) { it.groupValues[1] + "\u200C" }
        s = ha.replace(s) { "\u200C" + it.groupValues[1] }
        return s.trim()
    }
}
