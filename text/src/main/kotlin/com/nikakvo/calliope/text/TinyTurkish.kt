// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Turkish rules of the TinyVoca voice, ported from https://huggingface.co/oddadmix/tiny-voca-turkish
// (front end tr-2, Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

internal class TinyTurkish(private val espeak: Espeak) : TinyFrontend(TinyTables.tr) {
    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        for ((phrase, mark) in phrases(TurkishNormalizer.normalize(text))) {
            val words = espeak.ipa("tr", phrase).split(' ').map { word(it) }.filter { it.isNotEmpty() }
            if (words.isEmpty()) continue
            for (w in words) {
                if (out.lastIsSound()) out.add(SP)
                for ((name, level) in w) out.add(name, level)
            }
            if (mark != null) out.add(mark.toString())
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
            if (phrase.any { it in LETTERS }) out += phrase to mark
            else if (mark != null && out.isNotEmpty() && out.last().second == null) out[out.lastIndex] = out.last().first to mark
            while (end < text.length && text[end] in MARKS) end++
            at = end
        }
        return out
    }

    private fun word(ipa: String): List<Pair<String, Int>> {
        // espeak reads ı-ğ-ı as three ı; it is one long one
        val s = threeI.replace(tag.replace(ipa, "")) { it.groupValues[1] + "ɯɯ" }
        val out = ArrayList<Pair<String, Int>>()
        for (raw in s.split('_')) {
            var p = longs.replace(Unicode.normalize(raw.filter { it !in "\u02C8\u02CC\u02B2" }, Form.NFC), "\u02D0")
            if (p.isEmpty()) continue
            val double = p.endsWith("\u02D0") && p.dropLast(1).let { table.isSound(it) && it !in table.vowels }
            if (double) p = p.dropLast(1)
            val sounds = table.fallback[p] ?: listOf(p)
            sounds.forEachIndexed { i, name ->
                if (!table.isSound(name)) out += UNK to 0
                else out += name to if ('\u02C8' in raw && i == 0 && name in table.vowels) 1 else 0
            }
            if (double && sounds.isNotEmpty()) out += out.last().first to 0
        }
        // One stress in a word: the last
        val last = out.indexOfLast { it.second == 1 }
        return out.mapIndexed { i, (name, level) -> name to if (i == last) level else 0 }
    }

    private companion object {
        const val MARKS = ",.?!:;\u2026"
        val LETTERS = (('a'..'z') + ('A'..'Z') + "çğıöşüâîûÇĞİÖŞÜÂÎÛ".toList()).toSet()
        val tag = Regex("\\([a-z]+\\)")
        val threeI = Regex("ɯɯ_([\u02C8\u02CC]?)ɯ(?![ɯ\u02D0])")
        val longs = Regex("\u02D0+")
    }
}

/** Numbers, dates, abbreviations and suffixes behind an apostrophe in words. */
internal object TurkishNormalizer {
    private val ONES = listOf("", "bir", "iki", "üç", "dört", "beş", "altı", "yedi", "sekiz", "dokuz")
    private val TENS = listOf("", "on", "yirmi", "otuz", "kırk", "elli", "altmış", "yetmiş", "seksen", "doksan")
    private val SCALES = listOf(1_000_000_000_000L to "trilyon", 1_000_000_000L to "milyar", 1_000_000L to "milyon", 1000L to "bin")
    private val MONTHS = "ocak şubat mart nisan mayıs haziran temmuz ağustos eylül ekim kasım aralık".split(' ')
    private val HARMONY = mapOf('a' to 'ı', 'ı' to 'ı', 'e' to 'i', 'i' to 'i', 'o' to 'u', 'u' to 'u', 'ö' to 'ü', 'ü' to 'ü')

    fun number(n: Long): String {
        if (n == 0L) return "sıfır"
        val out = ArrayList<String>()
        var rest = n
        for ((value, name) in SCALES) if (rest >= value) {
            val q = rest / value
            rest %= value
            out += if (q == 1L && value == 1000L) name else "${number(q)} $name"
        }
        val r = rest.toInt()
        if (r >= 100) out += if (r / 100 == 1) "yüz" else "${ONES[r / 100]} yüz"
        if (r % 100 >= 10) out += TENS[r % 100 / 10]
        if (r % 10 > 0) out += ONES[r % 10]
        return out.joinToString(" ")
    }

    private fun number(s: String): String = number(s.toLong())

    private fun ordinal(n: Long): String {
        val words = number(n).split(' ')
        val last = words.last().let { if (it == "dört") "dörd" else it }
        val v = HARMONY.getValue(last.last { it in HARMONY })
        return (words.dropLast(1) + (last + if (last.last() in HARMONY) "nc$v" else "${v}nc$v")).joinToString(" ")
    }

    private fun roman(s: String): Int {
        var total = 0
        var prev = 0
        for (c in s.reversed()) {
            val v = when (c) { 'I' -> 1; 'V' -> 5; 'X' -> 10; 'L' -> 50; else -> 100 }
            total += if (v < prev) -v else v
            prev = maxOf(prev, v)
        }
        return total
    }

    private val abbreviations = listOf(
        """\bDr\.""" to "Doktor", """\bProf\.""" to "Profesör", """\bDoç\.""" to "Doçent", """\bYrd\.""" to "Yardımcı", """\bAv\.""" to "Avukat",
        """\bOp\.""" to "Operatör", """\bUzm\.""" to "Uzman", """\bSn\.""" to "Sayın", """\bvb\.""" to "ve benzeri", """\bvs\.""" to "vesaire",
        """\bvd\.""" to "ve diğerleri", """\börn\.""" to "örneğin", """\b[bB]kz\.""" to "bakınız", """\bNo\.(?=\s*\d)""" to "numara",
        """\byy\.""" to "yüzyıl", """\bM\.\s?Ö\.""" to "milattan önce ", """\bM\.\s?S\.(?=\s*\d)""" to "milattan sonra ",
        """\bMÖ\b""" to "milattan önce", """\bMS\b(?=\s*\d|\s+\w+\s+yüzyıl)""" to "milattan sonra",
        """\bA\.Ş\.""" to "anonim şirketi", """\bLtd\.\s*Şti\.""" to "limited şirketi", """\bŞti\.""" to "şirketi",
        """(?<=\d)\s*km²""" to " kilometrekare", """(?<=\d)\s*m²""" to " metrekare", """(?<=\d)\s*km\b""" to " kilometre",
        """(?<=\d)\s*kg\b""" to " kilogram", """(?<=\d)\s*cm\b""" to " santimetre", """(?<=\d)\s*mm\b""" to " milimetre",
        """(?<=\d)\s*m\b""" to " metre", """(?<=\d)\s*gr?\b""" to " gram", """(?<=\d)\s*TL\b(?!')""" to " Türk lirası",
        """(?<=\d)\s*dk\b\.?""" to " dakika", """(?<=\d)\s*sn\b\.?""" to " saniye", """(?<=\d)\s*sa\b\.?""" to " saat",
        """(?<=\d)\s*°C""" to " derece", """(?<=\d)\s*°""" to " derece", """(?<=\d)\s*\$""" to " dolar", """(?<=\d)\s*€""" to " avro",
        """\$\s*(?=\d)""" to "",
    ).map { (re, words) -> py(re) to words }

    private val letters = ("A a B be C ce Ç çe D de E e F fe G ge H he I ı İ i J je K ke L le M me N ne O o Ö ö P pe R re S se Ş şe " +
        "T te U u Ü ü V ve Y ye Z ze Q kü W ve X iks").split(' ').chunked(2).associate { it[0][0] to it[1] } + ('Ğ' to "yumuşak ge")
    private val acronymWords = mapOf("FIFA" to "Fifa", "UNESCO" to "Ünesko", "UNICEF" to "Ünisef", "COVID" to "Kovid", "WIFI" to "vayfay", "Wi-Fi" to "vayfay")

    private val digitLetter = py("""(?<=\d)(?=[A-Za-z]\b)""")
    private val dollarBefore = py("""\$\s*(\d(?:[\d.,]*\d)?)""")
    private val euroBefore = py("""€\s*(\d(?:[\d.,]*\d)?)""")
    private val acronymWord = py("""\b(${acronymWords.keys.joinToString("|")})(?=\b|')""")
    private val acronymSuffix = py("""\b([A-ZÇĞİÖŞÜ]{2,6})'([a-zçğıöşü]+)""")
    private val suffix = py("""(?<=[\wâîûÂÎÛ])'(?=[a-zçğıöşüâîû])""")
    private val date = py("""\b(\d{1,2})[./](\d{1,2})[./](\d{4})\b""")
    private val time = py("""\b([01]?\d|2[0-3])[.:]([0-5]\d)(?!\d)(?![.,:]\d)""")
    private val grouped = py("""\b\d{1,3}(?:\.\d{3})+(?!\.?\d)""")
    private val spaceGrouped = py("""\b\d{1,3}(?: \d{3})+\b""")
    private val percentBefore = py("""%\s*(\d+(?:,\d+)?)""")
    private val percentAfter = py("""(\d+(?:,\d+)?)\s*%""")
    private val decimal = py("""(\d+),(\d+)""")
    private val ordinalRe = py("""(?<![\d.,])(\d{1,3})\.(?=\s+(\p{L}+))""")
    private val romanOrdinal = py("""\b([IVXLC]{1,6})\.(?=\s+\p{L})""")
    private val romanValid = Regex("C{0,3}(XC|XL|L?X{0,3})(IX|IV|V?I{0,3})")
    private val dotDecimal = py("""(\d+)\.(\d+)""")
    private val numberRe = py("""\d+""")
    private val romanName = py("""\b([A-ZÇĞİÖŞÜ][a-zçğıöşü]+) (X{0,3}(?:IX|IV|V?I{0,3}))(?=\b|')(?!\.)""")
    private val yearRange = py("""\b(\d{3,4})\s*[-–]\s*(\d{3,4})\b""")
    private val range = py("""(?<=\d)\s*[-–]\s*(?=\d)""")
    private val negative = py("""(?:(?<=^)|(?<=[\s(]))-(?=\d)""")
    private val leadingZero = py("""\b0+(?=\d)""")
    private val fraction = py("""(?<![\d/])(\d{1,3})/(\d{1,3})(?![\d/])""")
    private val dortVowel = py("""\bdört(?=[aeıioöuü])""")
    private val innerApostrophe = py("""(?<=\w)'(?=\w)""")
    private val spaceBeforeMark = Regex("\\s+([,.;:!?])")
    private val spaces = Regex("\\s+")

    /** dört -> dörtte, iki -> ikide, altı -> altıda. */
    private fun locative(word: String): String =
        word + (if (word.last() in "çfhkpsşt") 't' else 'd') + if (word.last { it in HARMONY } in "eiöü") 'e' else 'a'

    private fun acronym(m: MatchResult): String {
        val word = m.groupValues[1]
        val end = m.groupValues[2]
        val vowels = "AEIİOÖUÜ"
        // Two vowels and no two consonants at the end: read as a word
        if (word.count { it in vowels } >= 2 && (word.last() in vowels || word[word.length - 2] in vowels)) {
            return word[0] + word.drop(1).replace('I', 'ı').replace('İ', 'i').lowercase() + end
        }
        return word.map { letters[it] ?: it.lowercase() }.joinToString(" ") + end
    }

    fun normalize(text: String): String {
        val b = StringBuilder(text.length)
        for (c in text) when (c) {
            '\u2019', '\u2018', '`', '\u00B4', '\u02BC' -> b.append('\'')
            '\u201C', '\u201D', '\u201E', '\u00AB', '\u00BB' -> b.append('"')
            '\u2013', '\u2014', '\u2010' -> b.append('-')
            '\u200B', '\u200C', '\u200D', '\u200E', '\u200F', '\uFEFF', '\u00AD' -> {}
            '\u00A0' -> b.append(' ')
            else -> b.append(c)
        }
        var s = digitLetter.replace(b, " ")
        s = dollarBefore.replace(s) { it.groupValues[1] + " dolar" }
        s = euroBefore.replace(s) { it.groupValues[1] + " avro" }
        for ((re, words) in abbreviations) s = re.replace(s, words)
        s = acronymWord.replace(s) { acronymWords.getValue(it.groupValues[1]) }
        s = romanName.replace(s) { m ->
            // One letter ("Plan X") says too little
            if (m.groupValues[2].length < 2) m.value else "${m.groupValues[1]} ${number(roman(m.groupValues[2]).toLong())}"
        }
        s = acronymSuffix.replace(s, ::acronym)
        s = suffix.replace(s, "")
        s = numbers(s)
        s = dortVowel.replace(s, "dörd")
        s = innerApostrophe.replace(s, "")
        s = spaceBeforeMark.replace(s) { it.groupValues[1] }
        return spaces.replace(s, " ").trim()
    }

    private fun numbers(text: String): String {
        var s = date.replace(text) { m ->
            val (d, mo, y) = m.destructured
            if (d.toInt() in 1..31 && mo.toInt() in 1..12) "${number(d)} ${MONTHS[mo.toInt() - 1]} ${number(y)}" else m.value
        }
        s = grouped.replace(s) { it.value.replace(".", "") }
        s = time.replace(s) { m -> number(m.groupValues[1]) + if (m.groupValues[2] == "00") "" else " " + number(m.groupValues[2]) }
        s = spaceGrouped.replace(s) { it.value.replace(" ", "") }
        s = percentBefore.replace(s) { "yüzde " + it.groupValues[1] }
        s = percentAfter.replace(s) { "yüzde " + it.groupValues[1] }
        s = romanOrdinal.replace(s) { m ->
            val n = if (romanValid.matches(m.groupValues[1])) roman(m.groupValues[1]) else 0
            if (n in 1..399) ordinal(n.toLong()) else m.value
        }
        s = ordinalRe.replace(s) { m ->
            val n = m.groupValues[1].toLong()
            // A large number before a capital probably ends a sentence
            if (n == 0L || m.groupValues[2][0].isUpperCase() && n >= 100) m.value else ordinal(n)
        }
        s = decimal.replace(s) { m ->
            val f = m.groupValues[2]
            if (m.groupValues[1].length > 15 || f.length > 15) m.value else {
                val zeros = if (f.length > 1) f.length - f.trimStart('0').length else 0
                "${number(m.groupValues[1])} virgül ${"sıfır ".repeat(zeros)}${number(f)}"
            }
        }
        s = fraction.replace(s) { m ->
            val a = m.groupValues[1].toLong()
            val b = m.groupValues[2].toLong()
            if (a == 0L || b == 0L) m.value else "${locative(number(b))} ${number(a)}"
        }
        s = yearRange.replace(s) { "${it.groupValues[1]}, ${it.groupValues[2]}" }
        s = range.replace(s, " ")
        s = negative.replace(s, "eksi ")
        s = leadingZero.replace(s) { "sıfır ".repeat(it.value.length) }
        s = dotDecimal.replace(s) { m ->
            if (m.groupValues[1].length > 15 || m.groupValues[2].length > 15) m.value else "${number(m.groupValues[1])} nokta ${number(m.groupValues[2])}"
        }
        return numberRe.replace(s) { if (it.value.length <= 15) number(it.value) else it.value.map { d -> number(d.toString()) }.joinToString(" ") }
    }
}
