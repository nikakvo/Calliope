// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Danish rules of the TinyVoca voice, ported from tiny-voca-da by gowombat
// (https://huggingface.co/gowombat/tiny-voca-da, Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/**
 * Words come from the NST lexicon, which writes the stød; those it does not have are read by a small
 * model trained on it, initials and other scripts by espeak-ng.
 */
internal class TinyDanish(private val espeak: Espeak, private val data: TinyData) : TinyFrontend(TinyTables.da) {
    private val lexicon by lazy { DanishLexicon(data.asset("da/lexicon.txt")) }
    private val read = object : LinkedHashMap<String, List<Pair<String, Int>>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Pair<String, Int>>>) = size > 500
    }

    /** The recordings of the training had 5 s on average. */
    override val maxTokens get() = 200

    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        for ((mark, piece) in chunks(DanishNormalizer.normalize(text))) {
            if (mark) {
                if (out.size == 0 || out.name(out.size - 1) != piece) out.add(piece)
                continue
            }
            for (word in words(piece.split(' ').filter { it.isNotEmpty() })) {
                if (out.lastIsSound()) out.add(SP)
                for ((name, level) in word) out.add(name, level)
            }
        }
        return out
    }

    private fun words(written: List<String>): List<List<Pair<String, Int>>> {
        // "a/s" has an entry, "og/eller" is two words
        val parts = written.flatMap { w -> if ('/' in w && lookup(w) == null) w.split('/').filter { it.isNotEmpty() } else listOf(w) }
        val out = ArrayList<List<Pair<String, Int>>>()
        val spelled = ArrayList<String>()
        fun flush() {
            if (spelled.isNotEmpty()) out += espeakWords(spelled.joinToString(" "))
            spelled.clear()
        }
        var at = 0
        while (at < parts.size) {
            val end = (minOf(parts.size, at + MOST_WORDS) downTo at + 1).firstOrNull { lookup(parts.subList(at, it).joinToString(" ")) != null }
            if (end != null) {
                flush()
                out += sampa(lookup(parts.subList(at, end).joinToString(" "))!!)
                at = end
                continue
            }
            val word = parts[at++]
            val sounds = if (isInitials(word)) emptyList() else read.getOrPut(word) { predict(word) }
            if (sounds.isEmpty()) { spelled += word; continue }
            flush()
            out += sounds
        }
        flush()
        return out
    }

    private fun lookup(phrase: String): String? {
        val key = Unicode.normalize(phrase, Form.NFKC)
        lexicon.find(key)?.let { return it }
        // The lexicon has 22, 32 ... but not 21, 31 ...
        if (' ' in key || !key.startsWith("enog", ignoreCase = true)) return null
        return lexicon.find("toog" + key.substring(4))?.takeIf { it.startsWith(TWO) }?.let { ONE + it.substring(TWO.length) }
    }

    private fun isInitials(word: String) = word.filter { it.isLetter() }.let { it.length in 1..5 && it.all(Char::isUpperCase) }

    private fun predict(word: String): List<Pair<String, Int>> {
        val w = DanishLexicon.fold(word)
        if (w.none { it.isLetter() } || w.length > MOST_LETTERS || w.any { it !in LETTERS }) return emptyList()
        val ids = LongArray(w.length + 2) { if (it == 0) 1L else if (it > w.length) 2L else LETTERS.indexOf(w[it - 1]) + 3L }
        return data.logits("g2p", ids).toList().mapNotNull { UNITS.getOrNull(it.toInt() - 3) }
    }

    private fun espeakWords(text: String): List<List<Pair<String, Int>>> =
        tag.replace(espeak.ipa("da", text), "").split(' ').map { word ->
            word.split('_').mapNotNull { raw ->
                val level = if ('\u02C8' in raw) 1 else if ('\u02CC' in raw) 2 else 0
                val p = raw.filter { it !in "\u02C8\u02CC()" && Character.getType(it) != Character.FORMAT.toInt() }
                if (p.isEmpty()) null else (if (table.isSound(p)) p else table.fallback[p]?.first() ?: UNK) to level
            }
        }.filter { it.isNotEmpty() }

    /** The marks, and between them the words; points and commas inside a number or a short form stay. */
    private fun chunks(text: String): List<Pair<Boolean, String>> {
        val out = ArrayList<Pair<Boolean, String>>()
        var start = 0
        fun speech(end: Int) { text.substring(start, end).trim().let { if (it.isNotEmpty()) out += false to it } }
        for ((i, c) in text.withIndex()) {
            if (c !in MARKS) continue
            val before = text.getOrElse(i - 1) { ' ' }
            val after = text.getOrElse(i + 1) { ' ' }
            if (c == '\'' && before.isLetterOrDigit() && after.isLetterOrDigit()) continue
            if (c in ".,:" && before.isDigit() && after.isDigit()) continue
            if (c == '.') {
                if (text.substring(0, i).takeLastWhile { it.isLetter() }.lowercase() in table.abbreviations) continue
                if (before.isLetter() && after.isLetter()) continue
            }
            speech(i)
            out += true to c.toString()
            start = i + 1
        }
        speech(text.length)
        return out
    }

    companion object {
        private const val MARKS = ",.?!;:\"'()\u2014\u2026"
        private const val MOST_WORDS = 7
        private const val MOST_LETTERS = 80
        private const val TWO = "\"to:?"
        private const val ONE = "\"e:n"
        private const val LETTERS = "'-abcdefghijklmnopqrstuvwxyzàáâäåæèéêëíîóôöøúü"
        private val tag = Regex("\\((?:_?[a-z0-9]_?){2,3}(?:-(?:_?[a-z0-9]_?)+)*\\)")

        /** Answers of the model: a sound and its stress. */
        private val UNITS = DanishTables.UNITS.split(' ').map { "nst:" + it.dropLast(1) to (it.last() - '0') }

        /** The SAMPA of the lexicon: "$" parts syllables, "_" words, "?" is the stød of the sound before it; the stress goes to the vowel. */
        internal fun sampa(s: String): List<List<Pair<String, Int>>> = s.split('_').map { word ->
            word.split('$').flatMap { syllable ->
                val level = if ('"' in syllable) 1 else if ('%' in syllable) 2 else 0
                val sounds = ArrayList<String>()
                for (c in syllable) when (c) {
                    '"', '%' -> {}
                    ':' -> sounds[sounds.lastIndex] += "\u02D0"
                    '?' -> sounds[sounds.lastIndex] += "\u02C0"
                    '\'' -> sounds[sounds.lastIndex] += "'"
                    else -> sounds += "nst:" + if (c == 'r') 'R' else c
                }
                val vowel = sounds.indexOfFirst { it in TinyTables.da.vowels }.coerceAtLeast(0)
                sounds.mapIndexed { i, x -> x to if (i == vowel) level else 0 }
            }
        }.filter { it.isNotEmpty() }
    }
}

/** A line per spelling, "key TAB sounds", then the spellings with other capitals that sound otherwise; sorted by bytes and searched in place. */
internal class DanishLexicon(private val bytes: ByteArray) {
    fun find(key: String): String? {
        val want = fold(key).toByteArray()
        var low = 0
        var high = bytes.size
        while (low < high) {
            var at = (low + high) / 2
            while (at > low && bytes[at - 1] != NEWLINE) at--
            var end = at
            while (bytes[end] != NEWLINE) end++
            val c = compare(at, want)
            if (c == 0) {
                val f = String(bytes, at, end - at, Charsets.UTF_8).split('\t')
                return (2 until f.size step 2).firstOrNull { f[it] == key }?.let { f[it + 1] } ?: f[1]
            }
            if (c < 0) low = end + 1 else high = at
        }
        return null
    }

    private fun compare(at: Int, want: ByteArray): Int {
        for ((i, w) in want.withIndex()) {
            val b = bytes[at + i]
            if (b == TAB) return -1
            if (b != w) return (b.toInt() and 255) - (w.toInt() and 255)
        }
        return if (bytes[at + want.size] == TAB) 0 else 1
    }

    companion object {
        private const val NEWLINE = '\n'.code.toByte()
        private const val TAB = '\t'.code.toByte()

        fun fold(s: String) = s.lowercase().replace("ß", "ss")
    }
}

/** Numbers, dates, times, units and short forms in words. */
internal object DanishNormalizer {
    private val SMALL = ("nul en to tre fire fem seks syv otte ni ti elleve tolv tretten fjorten femten seksten sytten atten nitten").split(' ')
    private val TENS = "_ _ tyve tredive fyrre halvtreds tres halvfjerds firs halvfems".split(' ')
    private val ORDINALS = ("_ første anden tredje fjerde femte sjette syvende ottende niende tiende ellevte tolvte trettende fjortende femtende sekstende " +
        "syttende attende nittende").split(' ')
    private val TENTHS = "_ _ tyvende tredivte fyrretyvende halvtredsindstyvende tresindstyvende halvfjerdsindstyvende firsindstyvende halvfemsindstyvende".split(' ')
    private val DECADES = "_ tierne tyverne trediverne fyrrerne halvtredserne tresserne halvfjerdserne firserne halvfemserne".split(' ')
    private val MONTHS = "januar februar marts april maj juni juli august september oktober november december".split(' ')
    private val UNITS = listOf(
        "kwh" to "kilowatttimer", "kpa" to "kilopascal", "mpa" to "megapascal", "kw" to "kilowatt", "kg" to "kilogram", "mm" to "millimeter", "cm" to "centimeter",
        "km" to "kilometer", "hz" to "hertz",
    ).map { (short, words) -> py("(?<!\\w)$short(?!\\w)", ignoreCase = true) to words }
    private val SHORT = mapOf(
        "nr" to "nummer", "kl" to "klokken", "ca" to "cirka", "dr" to "doktor", "prof" to "professor", "min" to "minutter", "sek" to "sekunder", "bl.a" to "blandt andet",
        "f.eks" to "for eksempel", "pga" to "på grund af", "osv" to "og så videre", "m.v" to "med videre", "mv" to "med videre", "m.m" to "med mere", "mht" to "med hensyn til",
        "evt" to "eventuelt", "inkl" to "inklusive", "ekskl" to "eksklusive", "jf" to "jævnfør", "vha" to "ved hjælp af", "ifm" to "i forbindelse med", "iflg" to "ifølge",
        "dvs" to "det vil sige", "hhv" to "henholdsvis", "ift" to "i forhold til", "vedr" to "vedrørende", "tlf" to "telefon", "o.l" to "og lignende", "kr" to "kroner",
        "mio" to "millioner", "mia" to "milliarder",
    )
    private val short = py("\\b(" + SHORT.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) } + ")\\.(?=\\s|$)", ignoreCase = true)

    fun cardinal(n: Long): String = when {
        n < 20 -> SMALL[n.toInt()]
        n < 100 -> (if (n % 10 > 0) SMALL[(n % 10).toInt()] + "og" else "") + TENS[(n / 10).toInt()]
        n >= 1_000_000_000_000L -> n.toString().map { SMALL[it - '0'] }.joinToString(" ")
        else -> {
            val (size, one, many) = when {
                n >= 1_000_000_000 -> Triple(1_000_000_000L, "en milliard", "milliarder")
                n >= 1_000_000 -> Triple(1_000_000L, "en million", "millioner")
                n >= 1000 -> Triple(1000L, "et tusinde", "tusinde")
                else -> Triple(100L, "et hundrede", "hundrede")
            }
            val rest = n % size
            (if (n / size == 1L) one else cardinal(n / size) + " " + many) + if (rest == 0L) "" else (if (rest < 100) " og " else " ") + cardinal(rest)
        }
    }

    fun ordinal(n: Int): String = if (n < 20) ORDINALS[n] else (if (n % 10 > 0) SMALL[n % 10] + "og" else "") + TENTHS[n / 10]

    private fun digits(s: String) = s.map { SMALL[it - '0'] }.joinToString(" ")

    private fun whole(written: String): String {
        val d = written.filter { it in '0'..'9' }
        return if (d.length > 15 || d.length > 1 && d[0] == '0') digits(d) else cardinal(d.toLong())
    }

    private fun year(y: Int): String {
        if (y / 100 % 10 == 0) return cardinal(y.toLong())
        return (if (y / 100 == 1) "et" else cardinal(y / 100L)) + " hundrede" + if (y % 100 > 0) " " + cardinal(y % 100L) else ""
    }

    private fun clock(h: String, m: String): String? {
        if (h.toInt() > 23 || m.toInt() > 59) return null
        return cardinal(h.toLong()) + if (m.toInt() == 0) "" else (if (m[0] == '0') " nul " else " ") + cardinal(m.toLong())
    }

    private val square = py("(?<![A-Za-zÆØÅæøå])m([23])(?!\\w)")
    private val celsius = py("°\\s*C\\b", ignoreCase = true)
    private val date = py("(?<!\\d)(\\d{1,2})([./])(\\d{1,2})\\2(\\d{4})(?!\\d)")
    private val dayMonth = py("\\b(\\d{1,2})\\.\\s+(${MONTHS.joinToString("|")})\\b", ignoreCase = true)
    private val monthYear = py("\\b(${MONTHS.joinToString("|")})\\s+(\\d{4})\\b", ignoreCase = true)
    private val time = py("(?<!\\d)(\\d{1,2})\\:(\\d{2})(?!\\d)")
    private val letterDigit = Regex("(?<=[A-Za-zÆØÅæøå])(?=[0-9])|(?<=[0-9])(?=[A-Za-zÆØÅæøå])")
    private val number = py("(?<!\\w)([+\u2212-]?)(\\d{1,3}(?:\\.\\d{3})+|\\d+)(?:,(\\d+))?(?!\\d)")
    private val dots = Regex("\\.{3,}")
    private val dashes = Regex("-{2,}|\\s-\\s")
    private val spaces = Regex("\\s+")

    fun normalize(text: String): String = original(improved(text))

    /** As the maker of the voice reads it. */
    private fun original(text: String): String {
        var s = Unicode.normalize(text, Form.NFKC)
        s = String(CharArray(s.length) { i -> MARKS[s[i]] ?: s[i] })
        s = square.replace(s) { if (it.groupValues[1] == "2") "kvadratmeter" else "kubikmeter" }
        s = celsius.replace(s, " grader Celsius").replace("°", " grader").replace("%", " procent")
        s = date.replace(s) { m ->
            val (d, _, mo, y) = m.destructured
            if (d.toInt() !in 1..31 || mo.toInt() !in 1..12) m.value else "${ordinal(d.toInt())} ${MONTHS[mo.toInt() - 1]} ${year(y.toInt())}"
        }
        s = dayMonth.replace(s) { m -> if (m.groupValues[1].toInt() in 1..31) ordinal(m.groupValues[1].toInt()) + " " + m.groupValues[2] else m.value }
        s = monthYear.replace(s) { it.groupValues[1] + " " + year(it.groupValues[2].toInt()) }
        s = time.replace(s) { clock(it.groupValues[1], it.groupValues[2]) ?: it.value }
        s = letterDigit.replace(s, " ")
        for ((unit, words) in UNITS) s = unit.replace(s, words)
        s = number.replace(s) { m ->
            val (sign, sum, fraction) = m.destructured
            (if (sign.isEmpty()) "" else if (sign == "+") "plus " else "minus ") + whole(sum) + if (fraction.isEmpty()) "" else " komma " + digits(fraction)
        }
        s = s.replace("&", " og ").replace("§", " paragraf ").replace("=", " lig med ").replace("+", " plus ")
        s = dashes.replace(dots.replace(spaces.replace(s, " ").trim(), "\u2026"), "\u2014")
        s = short.replace(s) { m -> SHORT.getValue(m.groupValues[1].lowercase()) + if (m.range.last == s.lastIndex) "." else "" }
        return spaces.replace(s, " ").trim()
    }

    private const val N = "(\\d{1,3}(?:\\.\\d{3})+(?!\\d)|\\d+)"
    private const val SCALE = "(?: ?(tusinde?|mio\\.?|mia\\.?|millioner|million|milliarder|milliard)(?!\\w))?"
    private const val CURRENCY = "(kr\\.?|DKK|EUR|USD|€|\\$|£)"
    private val moneyLast = py("(?<![\\d.,])$N(?:,(\\d{1,2}|-))?$SCALE ?$CURRENCY(?!\\w)")
    private val moneyFirst = py("(?<!\\w)$CURRENCY ?$N(?:,(\\d{1,2}|-))?$SCALE(?![\\d]|[.,]\\d)")
    private val clockWord = py("\\b(kl\\.?|klokken) ?(\\d{1,2})[.\\:](\\d{2})(?: ?[-\u2013\u2014] ?(\\d{1,2})[.\\:](\\d{2}))?(?![\\d]|[.,]\\d)", ignoreCase = true)
    private val decade = py("(?<!\\d)(1[1-9]|20)?([1-9])0['\u2019]?(erne|er)(?!\\w)")
    private val isoDate = py("(?<![\\d-])(\\d{4})-(\\d{2})-(\\d{2})(?![\\d-])")
    private val range = py("(?<![\\w.,-])(\\d{1,4}) ?[-\u2013\u2014] ?(\\d{1,4})(?![\\w-]|[.,]\\d)")
    private val shortRange = py("(?<![\\w.,-])(1[1-9]\\d\\d) ?[-/\u2013\u2014] ?([1-9]\\d)(?![\\w-]|[.,]\\d)")
    private val romanRange = py("(?<![\\w.])([IVX]+) ?[-\u2013\u2014] ?([IVX]+)(?!\\w)")
    private val oldYear = py("(?<![\\w.,+\u2212-])(1[1-9]\\d\\d)(?![\\w]|[.,\\:]\\d| ?(?:[%°€$£/]|k[gmrw]\\b|[cm]?m[²³]?\\b|hz\\b|procent))", ignoreCase = true)
    private val point = py("(?<![\\w.,/])(\\d{1,15})\\.(\\d{1,2})(?!\\w|[.,/\\:-]\\d)")
    private val ordinalPoint = py("(?<![\\w.,/-])([1-9]\\d?)\\. ?(?=(?:og|eller|til) \\d{1,2}\\. \\p{Ll}|\\p{Ll}{2})")
    private val ordinalRange = py("(?<![\\w.,/-])([1-9]\\d?)\\. ?[-\u2013\u2014] ?([1-9]\\d?)\\.(?= \\p{Ll})")
    private val one = py("(?<![\\w.,])1 ?(mio|mia|mill)(?:\\.|(?!\\w))", ignoreCase = true)
    private val times = py("(?<=\\d) ?[x\u00D7] ?(?=\\d)")
    private val domain = py("(?<=\\w)\\.(?=(?:dk|com|org|net|eu|se|no|de)(?![\\w.]\\w|\\w))")
    private val half = py("(?<![\\d.,/])(?:(\\d{1,9}) ?)?([\u00BD\u00BC\u00BE]|1/2|1/4|3/4)(?![\\d/])")
    private val HALVES = mapOf("\u00BD" to "en halv", "1/2" to "en halv", "\u00BC" to "en kvart", "1/4" to "en kvart", "\u00BE" to "tre kvart", "3/4" to "tre kvart")
    private val king = py("\\b(Christian|Frederik|Margrethe|Erik|Valdemar|Knud|Harald|Hans|Karl|Carl|Gustav|Henrik|Henry|Ludvig|Louis|Vilhelm|Wilhelm|Elizabeth|Charles|George|" +
        "Edward|Nikolaj|Alexander|Oscar|Olav|Haakon|Filip|Otto|Napoleon|Paul|Pius|Benedikt|Leo|Gregor|Johannes|Katarina) ([IVX]+)(?!\\w)")
    private val roman = py("(?<![\\w.])([IVX]{2,})(?![\\w.]\\w|\\w)")
    private val validRoman = Regex("X{0,3}(?:IX|IV|V?I{0,3})")
    private val christ = py("(?<!\\w)([fe])\\. ?Kr\\.?(?!\\w)")
    private val spaced = listOf("bl\\. a\\." to "bl.a.", "f\\. eks\\." to "f.eks.", "fx" to "for eksempel", "o\\. ?lign\\." to "og lignende", "m\\. fl\\.|m\\.fl\\." to "med flere", "etc\\." to "et cetera",
        "mill\\." to "millioner", "Skt\\." to "Sankt", "hr\\. (?=\\p{Lu})" to "hr ", "ph\\. ?d\\.?" to "ph.d").map { (a, b) -> py("(?<![\\w.])(?:$a)(?!\\w)", ignoreCase = true) to b }
    private val measure = py("(?<=\\d) ?(km/t|km/h|m/s|km²|cm²|ml|cl|dl|mg|ha|GB|MB|TB|[mlg])(?![\\w²³/])")
    private val MEASURE = mapOf(
        "km/t" to "kilometer i timen", "km/h" to "kilometer i timen", "m/s" to "meter i sekundet", "km²" to "kvadratkilometer", "cm²" to "kvadratcentimeter", "ml" to "milliliter",
        "cl" to "centiliter", "dl" to "deciliter", "mg" to "milligram", "ha" to "hektar", "GB" to "gigabyte", "MB" to "megabyte", "TB" to "terabyte", "m" to "meter", "l" to "liter", "g" to "gram",
    )
    private val MONEY = mapOf(
        "kr" to Triple("krone", "kroner", "øre"), "DKK" to Triple("krone", "kroner", "øre"), "EUR" to Triple("euro", "euro", "cent"), "€" to Triple("euro", "euro", "cent"),
        "USD" to Triple("dollar", "dollar", "cent"), "$" to Triple("dollar", "dollar", "cent"), "£" to Triple("pund", "pund", "pence"),
    )

    /** What the original leaves out or reads wrong: money, old years, ranges, ordinals, Roman numbers, more units and short forms. */
    internal fun improved(text: String): String {
        var s = Unicode.normalize(text, Form.NFC)
        if (s.any { it in "\u00DF" || it in '\u0100'..'\u024F' || it in '\u1E00'..'\u1EFF' }) {
            s = s.map { c -> FOREIGN[c] ?: if (c in '\u0100'..'\u024F' || c in '\u1E00'..'\u1EFF') Unicode.normalize(c.toString(), Form.NFD).take(1) else c.toString() }.joinToString("")
        }
        s = christ.replace(s) { if (it.groupValues[1] == "f") "før Kristus" else "efter Kristus" }
        for ((re, words) in spaced) s = re.replace(s) { m -> words + if (m.value.endsWith(".") && !words.endsWith(".") && m.range.last == s.lastIndex) "." else "" }
        s = half.replace(s) { m ->
            val (n, part) = m.destructured
            if (n == "1" && HALVES[part] == "en halv") "halvanden" else (if (n.isEmpty()) "" else "$n og ") + HALVES[part]
        }
        s = times.replace(s, " gange ")
        s = domain.replace(s, " punktum ")
        s = moneyLast.replace(s) { m -> money(m.groupValues[4], m.groupValues[1], m.groupValues[2], m.groupValues[3]) + if (m.value.endsWith(".") && ends(s, m.range.last)) "." else "" }
        s = moneyFirst.replace(s) { m -> money(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4]) }
        s = one.replace(s) { if (it.groupValues[1].equals("mia", true)) "en milliard" else "en million" }
        s = clockWord.replace(s) { m ->
            val (_, h, min, h2, min2) = m.destructured
            val to = if (h2.isEmpty()) "" else clock(h2, min2)?.let { " til $it" } ?: return@replace m.value
            "klokken " + (clock(h, min) ?: return@replace m.value) + to
        }
        s = decade.replace(s) { m -> (if (m.groupValues[1].isEmpty()) "" else cardinal(m.groupValues[1].toLong()) + " hundrede og ") + DECADES[m.groupValues[2].toInt()] }
        s = isoDate.replace(s) { m -> "${m.groupValues[3]}.${m.groupValues[2]}.${m.groupValues[1]}" }
        s = shortRange.replace(s) { m ->
            val (from, to) = m.destructured
            if (to.toInt() > from.toInt() % 100) year(from.toInt()) + " til " + cardinal(to.toLong()) else m.value
        }
        s = romanRange.replace(s) { m ->
            val (a, b) = m.destructured
            if (validRoman.matches(a) && validRoman.matches(b)) "${cardinal(value(a).toLong())} til ${cardinal(value(b).toLong())}" else m.value
        }
        s = range.replace(s) { m -> if (m.groupValues[2].toInt() > m.groupValues[1].toInt()) "${m.groupValues[1]} til ${m.groupValues[2]}" else m.value }
        s = oldYear.replace(s) { year(it.value.toInt()) }
        s = measure.replace(s) { " " + MEASURE.getValue(it.groupValues[1]) }
        s = point.replace(s) { m -> if (m.groupValues[2] == "00" && m.groupValues[1].toInt() < 25) m.groupValues[1] else "${m.groupValues[1]},${m.groupValues[2]}" }
        s = ordinalRange.replace(s) { m -> ordinal(m.groupValues[1].toInt()) + " til " + ordinal(m.groupValues[2].toInt()) }
        s = ordinalPoint.replace(s) { ordinal(it.groupValues[1].toInt()) + " " }
        s = king.replace(s) { m -> if (validRoman.matches(m.groupValues[2])) m.groupValues[1] + " den " + ordinal(value(m.groupValues[2])) else m.value }
        s = roman.replace(s) { m -> if (validRoman.matches(m.value)) cardinal(value(m.value).toLong()) else m.value }
        return if (s.any { it in SILENT }) s.map { if (it == '@') " snabel-a " else if (it in SILENT) " " else it.toString() }.joinToString("") else s
    }

    /** Whether a sentence ends behind [at]: nothing or a capital follows. */
    private fun ends(s: String, at: Int) = s.substring(at + 1).trimStart().firstOrNull()?.isUpperCase() ?: true

    private fun money(sign: String, sum: String, cents: String, scale: String): String {
        val (one, many, cent) = MONEY.getValue(sign.removeSuffix("."))
        val c = cents.filter { it in '0'..'9' }
        if (scale.isNotEmpty()) {
            val size = when { scale.startsWith("mio") -> "millioner"; scale.startsWith("mia") -> "milliarder"; scale.startsWith("tusind") -> "tusinde"; else -> scale }
            if (sum == "1" && c.isEmpty()) return (if (size.startsWith("mil") && size.contains("ion")) "en million" else if (size.startsWith("milliard")) "en milliard" else "et tusinde") + " $many"
            return whole(sum) + (if (c.isEmpty()) "" else " komma " + digits(c)) + " $size $many"
        }
        val n = whole(sum)
        return n + " " + (if (n == "en") one else many) + if (c.isEmpty() || c.toInt() == 0) "" else " og " + cardinal(c.padEnd(2, '0').toLong()) + " $cent"
    }

    private fun value(roman: String): Int {
        val v = roman.map { when (it) { 'I' -> 1; 'V' -> 5; else -> 10 } }
        return v.indices.sumOf { if (it + 1 < v.size && v[it] < v[it + 1]) -v[it] else v[it] }
    }

    private const val SILENT = "@#*_~|<>\\^\u2022"
    private val FOREIGN = mapOf('\u00DF' to "ss", 'ł' to "l", 'Ł' to "L", 'đ' to "d", 'Đ' to "D", 'ı' to "i", 'œ' to "ø", 'Œ' to "Ø", 'ș' to "sj", 'ş' to "sj", 'š' to "sj", 'č' to "tj", 'ž' to "sj")
    private val MARKS: Map<Char, Char> = ("\u2018'\u2019'\u201A'\u201B'`'\u00B4'\u201C\"\u201D\"\u201E\"\u201F\"\u00AB\"\u00BB\"\u2013\u2014\u2015\u2014[({(])})").chunked(2).associate { it[0] to it[1] }
}
