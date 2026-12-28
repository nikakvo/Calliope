// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Uzbek rules of the TinyVoca voice, ported from https://huggingface.co/Inomjonov/tiny-voca-uzbek-navoiy
// with the text normalization of Navoiy TTS by Aisha AI (both Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

internal class TinyUzbek : TinyFrontend(TinyTables.uz) {
    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        for (m in piece.findAll(UzbekNormalizer.spoken(text))) {
            val p = m.value
            if (p[0] !in 'a'..'z') {
                // Signs without a sound of their own part two words, like "-"
                if (p !in table.ids) { if (out.lastIsSound()) out.add(SP) }
                else if (out.size == 0 || out.name(out.size - 1) != p) out.add(p)
                continue
            }
            if (out.lastIsSound()) out.add(SP)
            val sounds = ArrayList<String>()
            var i = 0
            while (i < p.length) {
                val pair = if (i + 1 < p.length) SOUNDS[p.substring(i, i + 2)] else null
                sounds += pair ?: SOUNDS.getValue(p.substring(i, i + 1))
                i += if (pair != null) 2 else 1
            }
            val stressed = sounds.indexOfLast { it in table.vowels }
            sounds.forEachIndexed { k, s -> out.add(s, if (k == stressed) 1 else 0) }
        }
        return out
    }

    private companion object {
        val piece = Regex("[a-z]+(?:'[a-z]*)*|[^\\s\\p{L}\\p{N}_]")
        val SOUNDS = ("a=a b=b d=d e=e f=f g=ɡ h=h i=i j=dʒ k=k l=l m=m n=n o=ɒ p=p q=q r=r s=s t=t u=u v=v x=x y=j z=z sh=ʃ ch=tʃ ng=ŋ " +
            "o'=o g'=ɣ '=ʔ c=s w=v").split(' ').associate { it.substringBefore('=') to it.substringAfter('=') }
    }
}

/** Cyrillic letters, numbers, dates, times and units in Latin words. */
internal object UzbekNormalizer {
    private const val APOSTROPHES = "\u02BB\u2018\u2019\u02BC\u0060\u2032\u00B4\u2035\u055A\uFF07"
    private val LATIN = ("а=a б=b в=v г=g д=d е=e ё=yo ж=j з=z и=i й=y к=k л=l м=m н=n о=o п=p р=r с=s т=t у=u ф=f х=x ц=ts ч=ch ш=sh щ=sh ъ=' ь= ы=i э=e " +
        "ю=yu я=ya ў=o' қ=q ғ=g' ҳ=h").split(' ').associate { it[0] to it.substring(2) }
    private val ONES = " bir ikki uch to'rt besh olti yetti sakkiz to'qqiz".split(' ')
    private val TENS = " o'n yigirma o'ttiz qirq ellik oltmish yetmish sakson to'qson".split(' ')
    private val SCALES = listOf(1_000_000_000L to "milliard", 1_000_000L to "million", 1000L to "ming", 100L to "yuz")
    private val MONTHS = "yanvar fevral mart aprel may iyun iyul avgust sentabr oktabr noyabr dekabr".split(' ')
    private val UNITS = mapOf(
        "km" to "kilometr", "kg" to "kilogramm", "sm" to "santimetr", "mm" to "millimetr", "mln" to "million", "mlrd" to "milliard",
        "prof" to "professor", "dots" to "dotsent",
    )

    /** Digit by digit when it is longer than any amount. */
    private fun number(s: String): String = if (s.length > 15) s.map { words((it - '0').toLong()) }.joinToString(" ") else words(s.toLong())

    fun words(n: Long): String {
        if (n == 0L) return "nol"
        val out = ArrayList<String>()
        var rest = n
        for ((value, name) in SCALES) if (rest >= value) {
            val count = rest / value
            rest %= value
            out += if (value == 1000L && count == 1L) name else "${words(count)} $name"
        }
        if (rest >= 10) out += TENS[(rest / 10).toInt()]
        if (rest % 10 > 0) out += ONES[(rest % 10).toInt()]
        return out.joinToString(" ")
    }

    private fun ordinal(s: String): String {
        val w = number(s)
        // yigirma-nchi, ikki-nchi; bir-inchi
        return w + if (w.last() in "aeiou") "nchi" else "inchi"
    }

    private val date = py("""\b(\d{1,2})[.\-/](\d{1,2})[.\-/](\d{4})\b""")
    private val time = py("""\b(\d{1,2}):(\d{2})\b""")
    private val ordinalRe = py("""\b(\d+)[\-‐-―]?(?:inchi|nchi|chi)\b""", ignoreCase = true)
    private val unit = py("""\b(${UNITS.keys.sortedByDescending { it.length }.joinToString("|")})\b""")
    private val thousands = py("(?<=\\d)[ \u00A0](?=\\d{3}\\b)")
    private val ordinalWord = py("""\b(\d+)-(?=[A-Za-zʻ'])""")
    private val decimal = py("""(\d+)[.,](\d+)|\d+""")
    private val percent = Regex("\\s*%")
    private val spaces = Regex("\\s+")
    private val marks = Regex("\\p{Mn}+")

    fun normalize(text: String): String {
        val b = StringBuilder()
        for (c in Unicode.normalize(text, Form.NFC)) {
            if (Character.getType(c) == Character.FORMAT.toInt()) continue
            val r = if (c in APOSTROPHES) "'" else LATIN[c.lowercaseChar()]
            if (r == null) b.append(c) else b.append(if (c.isUpperCase()) r.uppercase() else r)
        }
        var s = date.replace(b) { m ->
            val (d, mo, y) = m.destructured
            "${number(d)} ${MONTHS.getOrNull(mo.toInt() - 1) ?: number(mo)} ${number(y)}"
        }
        s = time.replace(s) { m ->
            val min = m.groupValues[2].toInt()
            number(m.groupValues[1]) + if (min == 0) "" else (if (min < 10) " nol " else " ") + words(min.toLong())
        }
        s = ordinalRe.replace(s) { ordinal(it.groupValues[1]) }
        s = unit.replace(s) { UNITS.getValue(it.value) }
        s = numbers(percent.replace(s, " foiz"))
        s = s.replace("dokumentatsiya", "dokumyentatsiya", ignoreCase = true)
        return s
    }

    private fun numbers(text: String): String {
        var s = thousands.replace(text, "")
        s = ordinalWord.replace(s) { ordinal(it.groupValues[1]) + " " }
        return decimal.replace(s) { m ->
            if (m.groupValues[2].isEmpty()) number(m.value)
            else number(m.groupValues[1]) + " butun " + m.groupValues[2].map { words((it - '0').toLong()) }.joinToString(" ")
        }
    }

    /** Small letters a-z and one form of every mark. */
    fun spoken(text: String): String {
        val n = marks.replace(Unicode.normalize(numbers(Unicode.normalize(normalize(text), Form.NFKC)), Form.NFD), "").lowercase()
        val b = StringBuilder(n.length)
        for (c in n) when (c) {
            '\u2018', '\u2019', '\u02BB', '\u02BC', '`', '\u00B4', '\u02B9' -> b.append('\'')
            '\u2013' -> b.append('\u2014')
            '\u00AB', '\u00BB', '\u201C', '\u201D' -> b.append('"')
            'ø' -> b.append('o')
            'ł' -> b.append('l')
            'đ', 'ð' -> b.append('d')
            'ß' -> b.append("ss")
            'æ' -> b.append("e")
            'œ' -> b.append("o'")
            'ı' -> b.append('i')
            'þ' -> b.append('t')
            else -> b.append(c)
        }
        return spaces.replace(b, " ").trim()
    }
}
