// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Urdu rules of the TinyVoca voice, ported from https://huggingface.co/oddadmix/tiny-voca-urdu
// (front end ur-1, Apache License 2.0).
package com.nikakvo.calliope.text

internal class TinyUrdu(private val espeak: Espeak) : TinyFrontend(TinyTables.ur) {
    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        for ((phrase, mark) in phrases(UrduNormalizer.normalize(text))) {
            val words = espeak.ipa("ur", phrase).split(' ').map { espeakWord(it, OTHERS) }.filter { it.isNotEmpty() }
            if (words.isEmpty()) continue
            for (w in words) {
                if (out.lastIsSound()) out.add(SP)
                for ((name, level) in w) out.add(name, level)
            }
            if (mark != null) out.add(MARKS.getValue(mark))
        }
        return out
    }

    /** The phrases between pauses, each with the mark that closes it. */
    private fun phrases(text: String): List<Pair<String, Char?>> {
        val out = ArrayList<Pair<String, Char?>>()
        var at = 0
        while (at < text.length) {
            var end = at
            while (end < text.length && text[end] !in MARKS) end++
            val mark = text.getOrNull(end)
            val phrase = text.substring(at, end).trim()
            if (phrase.any { it.isLetter() }) out += phrase to mark
            else if (mark != null && out.isNotEmpty() && out.last().second == null) out[out.lastIndex] = out.last().first to mark
            while (end < text.length && text[end] in MARKS) end++
            at = end
        }
        return out
    }

    private companion object {
        /** Sounds of English words, which the original leaves out. */
        val OTHERS = mapOf("iə" to listOf("iː", "ə"), "ɪə" to listOf("ɪ", "ə"), "eə" to listOf("eː", "ə"), "ʊə" to listOf("ʊ", "ə"), "ɔɪ" to listOf("ɔː", "ɪ"), "aɪə" to listOf("aː", "ɪ", "ə"))
        val MARKS = mapOf(
            '\u060C' to ",", ',' to ",", '\u06D4' to ".", '.' to ".", '\u061F' to "?", '?' to "?", '!' to "!", '\u061B' to ";", ';' to ";", ':' to ":", '\u2026' to "\u2026",
        )
    }
}

/** One form of every letter, numbers in words. */
internal object UrduNormalizer {
    private val UNITS = ("صفر ایک دو تین چار پانچ چھ سات آٹھ نو دس گیارہ بارہ تیرہ چودہ پندرہ سولہ سترہ اٹھارہ انیس بیس " +
        "اکیس بائیس تئیس چوبیس پچیس چھبیس ستائیس اٹھائیس انتیس تیس اکتیس بتیس تینتیس چونتیس پینتیس چھتیس سینتیس " +
        "اڑتیس انتالیس چالیس اکتالیس بیالیس تینتالیس چوالیس پینتالیس چھیالیس سینتالیس اڑتالیس انچاس پچاس اکاون باون " +
        "ترپن چون پچپن چھپن ستاون اٹھاون انسٹھ ساٹھ اکسٹھ باسٹھ تریسٹھ چونسٹھ پینسٹھ چھیاسٹھ سڑسٹھ اڑسٹھ انہتر ستر " +
        "اکہتر بہتر تہتر چوہتر پچھتر چھہتر ستتر اٹھہتر اناسی اسی اکیاسی بیاسی تراسی چوراسی پچاسی چھیاسی ستاسی اٹھاسی " +
        "نواسی نوے اکانوے بانوے ترانوے چورانوے پچانوے چھیانوے ستانوے اٹھانوے ننانوے").split(' ')
    private val SCALES = listOf(100_000_000_000L to "کھرب", 1_000_000_000L to "ارب", 10_000_000L to "کروڑ", 100_000L to "لاکھ", 1000L to "ہزار", 100L to "سو")

    init { require(UNITS.size == 100) }

    fun words(n: Long): String {
        if (n < 100) return UNITS[n.toInt()]
        // Like years: nineteen hundred ninety-five
        if (n in 1100..1999 && n % 100 != 0L) return "${UNITS[(n / 100).toInt()]} سو ${UNITS[(n % 100).toInt()]}"
        val out = ArrayList<String>()
        var rest = n
        for ((value, name) in SCALES) if (rest >= value) {
            out += "${words(rest / value)} $name"
            rest %= value
        }
        if (rest > 0) out += UNITS[rest.toInt()]
        return out.joinToString(" ")
    }

    private fun digits(s: String) = s.map { UNITS[it - '0'] }.joinToString(" ")
    private fun number(s: String) = if (s.length > 13) digits(s) else words(s.toLong())

    private val thousands = py("(?<=\\d)[,\u066C](?=\\d{3}\\b)")
    private val percent = py("(\\d+(?:[.\u066B]\\d+)?)\\s*[%\u066A]")
    private val decimal = py("(\\d+)[.\u066B](\\d+)")
    private val numberRe = py("\\d+")
    private val spaceBeforeMark = Regex("\\s+([\u060C\u06D4\u061F!\u061B:])")
    private val spaces = Regex("\\s+")

    fun normalize(text: String): String {
        val b = StringBuilder(text.length)
        for (c in text) when (c) {
            '\u064A', '\u0649' -> b.append('\u06CC')
            '\u0643' -> b.append('\u06A9')
            '\u0647' -> b.append('\u06C1')
            '\u0629' -> b.append('\u06C3')
            '\u06C0' -> b.append('\u06C2')
            '\u0640', '\u200C', '\u200D', '\u200E', '\u200F', '\u202A', '\u202C', '\uFEFF' -> {}
            in '\u06F0'..'\u06F9' -> b.append('0' + (c - '\u06F0'))
            in '\u0660'..'\u0669' -> b.append('0' + (c - '\u0660'))
            else -> b.append(c)
        }
        var s = b.toString().replace("\u06C1\u0654", "\u06C2")
        s = thousands.replace(s, "")
        s = percent.replace(s) { it.groupValues[1] + " فیصد" }
        s = decimal.replace(s) { "${number(it.groupValues[1])} اعشاریہ ${digits(it.groupValues[2])}" }
        s = numberRe.replace(s) { " ${number(it.value)} " }
        s = spaceBeforeMark.replace(s) { it.groupValues[1] }
        return spaces.replace(s, " ").trim()
    }
}
