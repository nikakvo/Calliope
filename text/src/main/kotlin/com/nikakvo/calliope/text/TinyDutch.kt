// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Dutch rules of the TinyVoca voice, ported from https://github.com/tetsuo/tiny-voca-nl
// (Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

internal class TinyDutch(espeak: Espeak) : TinyEspeakFrontend(TinyTables.nl, "nl", espeak) {
    override fun prepare(text: String): String {
        var s = super.prepare(text)
        s = minus.replace(s, "min ")
        s = abbreviation.replace(s) { ABBREVIATIONS.getValue(it.value.lowercase()) }
        s = isoDate.replace(s) { m -> date(m.groupValues[1], m.groupValues[2], m.groupValues[3]) ?: m.value }
        s = date.replace(s) { m -> date(m.groupValues[3], m.groupValues[2], m.groupValues[1]) ?: m.value }
        s = euroBefore.replace(s, ::amount)
        s = euroAfter.replace(s, ::amount)
        s = hours.replace(s, ::clock)
        s = time.replace(s, ::clock)
        s = decimal.replace(s) { m -> cardinal(m.groupValues[1]) + " komma " + m.groupValues[2].map { SMALL[it - '0'] }.joinToString(" ") }
        s = percent.replace(s, " procent")
        s = year.replace(s) { year(it.value.toInt()) }
        s = number.replace(s) { cardinal(it.value) }
        s = s.replace("\"", "").replace('\u2026', '.').replace('\u2014', ',')
        return s.split(' ').filter { it.isNotEmpty() }.joinToString(" ")
    }

    override fun pieces(text: String): List<Pair<Boolean, String>> {
        val out = ArrayList<Pair<Boolean, String>>()
        var start = 0
        for (i in 0..text.length) {
            if (i < text.length && text[i] !in ",.?!;:") continue
            text.substring(start, i).trim().let { if (it.isNotEmpty()) out += false to it }
            if (i < text.length) out += true to text[i].toString()
            start = i + 1
        }
        return out
    }

    override fun canonical(sound: String): List<String>? = Unicode.normalize(sound, Form.NFC).takeIf { table.isSound(it) }?.let { listOf(it) }

    private fun date(y: String, m: String, d: String): String? = try {
        val date = java.time.LocalDate.of(y.toInt(), m.toInt(), d.toInt())
        "${cardinal(date.dayOfMonth.toLong())} ${MONTHS[date.monthValue - 1]} ${year(date.year)}"
    } catch (e: java.time.DateTimeException) {
        null
    }

    private fun amount(m: MatchResult): String {
        val cents = m.groupValues[2].ifEmpty { "0" }.padEnd(2, '0').toLong()
        return cardinal(m.groupValues[1]) + " euro" + if (cents > 0) " ${cardinal(cents)} cent" else ""
    }

    private fun clock(m: MatchResult): String {
        val h = m.groupValues[1].toLong()
        val min = m.groupValues[2].toLong()
        if (h > 23 || min > 59) return m.value
        return cardinal(h) + " uur" + if (min > 0) " " + cardinal(min) else ""
    }

    private fun year(n: Int): String = if (n in 1100..1999) {
        SMALL[n / 100] + "honderd" + if (n % 100 > 0) cardinal((n % 100).toLong()) else ""
    } else cardinal(n.toLong())

    /** A number as written, with its dots; one too long to count is read digit by digit. */
    private fun cardinal(written: String): String {
        val d = written.replace(".", "")
        return if (d.length > 15) d.map { SMALL[it - '0'] }.joinToString(" ") else cardinal(d.toLong())
    }

    private fun cardinal(n: Long): String {
        if (n < 20) return SMALL[n.toInt()]
        if (n < 100) {
            val unit = (n % 10).toInt()
            return (if (unit > 0) SMALL[unit] + (if (unit in 2..3) "ën" else "en") else "") + TENS[(n / 10).toInt()]
        }
        val (scale, word) = SCALES.first { n >= it.first }
        val high = n / scale
        val low = n % scale
        val first = if (high == 1L && scale <= 1000) "" else cardinal(high)
        return (first + word + if (low > 0) cardinal(low) else "").trim()
    }

    private companion object {
        val SMALL = ("nul een twee drie vier vijf zes zeven acht negen tien elf twaalf dertien veertien vijftien zestien " +
            "zeventien achttien negentien").split(' ')
        val TENS = listOf("", "", "twintig", "dertig", "veertig", "vijftig", "zestig", "zeventig", "tachtig", "negentig")
        val SCALES = listOf(1_000_000_000L to " miljard ", 1_000_000L to " miljoen ", 1000L to "duizend", 100L to "honderd")
        val MONTHS = "januari februari maart april mei juni juli augustus september oktober november december".split(' ')
        val ABBREVIATIONS = mapOf(
            "d.w.z." to "dat wil zeggen", "bijv" to "bijvoorbeeld", "m.a.w." to "met andere woorden", "a.u.b." to "alstublieft",
            "bijv." to "bijvoorbeeld", "dhr." to "de heer", "mevr." to "mevrouw", "dr." to "dokter", "prof." to "professor", "nr." to "nummer",
        )
        const val N = """(?:(?:\d{1,3}(?:\.\d{3})+)|\d+)"""
        val minus = py("""(?<!\w)[−-](?=\s*[\d€])""")
        val abbreviation = py("""(?<!\w)(?:""" + ABBREVIATIONS.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) } + """)(?!\w)""", true)
        val isoDate = py("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b""")
        val date = py("""\b(\d{1,2})[-/](\d{1,2})[-/](\d{4})\b""")
        val euroBefore = py("""€\s*($N)(?:,(\d{1,2}))?(?!\d|,\d)""")
        val euroAfter = py("""\b($N),(\d{1,2})\s+euro\b""", true)
        val hours = py("""\b(\d{1,2})[.:](\d{2})\s+uur\b""", true)
        val time = py("""\b(\d{1,2}):(\d{2})\b""")
        val decimal = py("""\b($N),(\d+)\b""")
        val percent = py("""(?<=\d)\s*%""")
        val year = py("""\b(1[1-9]\d\d)\b""")
        val number = py(N)
    }
}
