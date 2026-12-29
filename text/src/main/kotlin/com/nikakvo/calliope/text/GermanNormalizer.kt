// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// German numbers, dates and short forms of Kartoffel-TinyVoca by Sebastian Bodza (CC BY 4.0), a version of
// dizione by Muhammed Nazeem (Apache License 2.0): original(). improve() is not part of it.
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/** A mark, or the words up to the next mark. */
internal class GermanClause(val mark: String?, val words: List<GermanWord>)
internal class GermanWord(val text: String, val spell: Boolean)

internal class GermanNormalizer(tables: Map<String, List<List<String>>>, private val isWord: (String) -> Boolean, private val plain: Boolean) {
    private class Measure(val one: String, val many: String)

    private val abbreviations = tables.getValue("abbreviations").associate { it[0].lowercase() to it[2] }
    private val chat = tables.getValue("chat").associate { it[0] to it[1] }
    private val endings = tables.getValue("endings").associate { it[0] to it[1] }
    private val units = HashMap<String, Measure>()
    private val exactUnits = HashMap<String, Measure>()

    init {
        for (r in tables.getValue("units")) if (r.getOrNull(3) == "exact") exactUnits[r[0]] = Measure(r[1], r[2]) else units[r[0].lowercase()] = Measure(r[1], r[2])
        if (!plain) for ((k, v) in MORE_UNITS) exactUnits[k] = v
    }

    private val unitNames = (units.keys + exactUnits.keys).sortedByDescending { it.length }.joinToString("|")
    private val domain = py("\\b([A-Za-zÄÖÜäöüß0-9_-]+)\\.(" + endings.keys.sortedByDescending { it.length }.joinToString("|") + ")\\b", ignoreCase = true)
    private val unit = py("(-)?($N)(?:,(\\d+))?\\s*($unitNames)(?![A-Za-zÄÖÜäöüß0-9/])", ignoreCase = true)

    fun normalize(text: String): String {
        val s = Unicode.normalize(text, Form.NFC)
        val t = StringBuilder(s.length)
        for (c in s) if (c != '\u00AD') t.append(QUOTES[c] ?: if (c.isWhitespace()) ' ' else c)
        return original(if (plain) t.toString() else improve(t.toString()))
    }

    // ---- as the maker of the voice reads it ----

    private fun original(text: String): String {
        var s = (if (plain) anyTag else tag).replace(text, " ")
        s = dots.replace(s, "…")
        s = dashes.replace(s, " — ")
        s = loneDash.replace(s, " — ")
        for ((re, words) in PHRASES) s = re.replace(s, words)
        s = web.replace(s, "")
        s = www.replace(s, "w w w punkt ")
        s = domain.replace(s) { m ->
            val end = m.groupValues[2].lowercase()
            "${m.groupValues[1]} punkt " + if (endings[end] == "word") end else end.uppercase().toList().joinToString(" ")
        }
        s = numericDate.replace(s) { m ->
            val (pre, day, month, year) = m.destructured
            if (day.toInt() !in 1..31 || month.toInt() !in 1..12) m.value
            else "$pre${ordinal(day.toInt())}${if (pre.trim().lowercase() in DATIVE) "en" else "er"} ${MONTHS[month.toInt() - 1]} ${year(year.toLong())}"
        }
        s = namedDate.replace(s) { m ->
            val (pre, day, month, year) = m.destructured
            if (day.toInt() !in 1..31) m.value
            else "$pre${ordinal(day.toInt())}${ending(pre)} ${MONTH_NAMES.getValue(month.lowercase())}" + if (year.isEmpty()) "" else " " + year(year.toLong())
        }
        s = clockWord.replace(s, ::time)
        s = clock.replace(s, ::time)
        s = money.replace(s) { m -> amount(m.groupValues[1], m.groupValues[2], m.groupValues[3]) }
        s = moneyBefore.replace(s) { m -> amount(m.groupValues[2], m.groupValues[3], m.groupValues[1]) }
        for ((re, words) in FRACTIONS) s = re.replace(s, words)
        s = percent.replace(s) { m -> number(m.groupValues[1], m.groupValues[2], m.groupValues[3], "ein") + " Prozent" }
        s = unit.replace(s) { m ->
            val (minus, whole, fraction, name) = m.destructured
            val u = exactUnits[name] ?: units[name.lowercase()] ?: return@replace m.value
            number(minus, whole, fraction, if (u.one in FEMININE_UNITS) "eine" else "ein") + " " + if (fraction.isEmpty() && whole.trimStart('0') == "1") u.one else u.many
        }
        s = short.replace(s) { m -> if (plain) abbreviations[m.groupValues[1].lowercase()] ?: m.value else shortForm(s, m) }
        s = range.replace(s) { m -> "${numberOrYear(m.groupValues[1].toLong(), 2099)} bis ${numberOrYear(m.groupValues[2].toLong(), 2099)}" }
        s = ordinals.replace(s) { m ->
            val (pre, n) = m.destructured
            if (n.toInt() == 0) m.value else pre + ordinal(n.toInt()) + ending(pre)
        }
        s = yearAfter.replace(s) { m -> "${m.groupValues[1]} ${year(m.groupValues[2].toLong())}" }
        s = thousands.replace(s) { cardinal(it.value.replace(".", "")) }
        s = decimal.replace(s) { m -> (if (m.groupValues[1].isEmpty()) "" else "minus ") + decimalWords(m.groupValues[2], m.groupValues[3]) }
        s = integer.replace(s) { m -> (if (m.groupValues[1].isEmpty()) "" else "minus ") + m.groupValues[2].trimStart('0').let { n -> if (n.length == 4 && n.startsWith("19")) year(n.toLong()) else cardinal(n) } }
        for ((sign, word) in SIGNS) if (sign in s) s = s.replace(sign, " $word ")
        return spaces.replace(s, " ").trim()
    }

    private fun time(m: MatchResult): String {
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        if (h > 24) return m.value
        return (if (h == 1) "ein" else cardinal(h.toLong())) + " Uhr" + if (min == 0) "" else " " + cardinal(min.toLong())
    }

    private fun amount(whole: String, cents: String, sign: String): String {
        val (name, _) = CURRENCY.getValue(sign)
        val c = cents.ifEmpty { "0" }.let { if (it.length == 1) "${it}0" else it }.toLong()
        return cardinal(whole.replace(".", ""), "ein") + " " + name + if (c > 0) " " + cardinal(c) else ""
    }

    private fun number(minus: String, whole: String, fraction: String, one: String): String =
        (if (minus.isEmpty()) "" else "minus ") + whole.replace(".", "").let { if (fraction.isEmpty()) cardinal(it, one) else decimalWords(it, fraction) }

    /** The original reads 3,14 as "drei Komma vierzehn"; right is one digit after the other. */
    private fun decimalWords(whole: String, fraction: String) =
        cardinal(whole) + " Komma " + if (fraction.length <= (if (plain) 2 else 1) && fraction[0] != '0') cardinal(fraction.toLong()) else digits(fraction)

    private fun ending(before: String) = when (before.trim().lowercase()) { in DATIVE -> "en"; in ARTICLES -> "e"; else -> "er" }

    // ---- what the original leaves out or reads wrong ----

    private fun improve(text: String): String {
        var s = foreign(text)
        s = minus.replace(s, "-")
        s = power.replace(s) { it.groupValues[1] + if (it.groupValues[2] == "2") "²" else "³" }
        s = lived.replace(s) { m -> m.groupValues[1] + (if (m.groupValues[2] == "*") "geboren " else "gestorben ") + if (s.substring(m.range.last + 1).take(3).contains('.')) "am " else "" }
        s = gender.replace(s, " ")
        for ((re, words) in PHRASES) s = re.replace(s) { words + stop(s, it) }
        for ((re, words) in SHORTS) s = re.replace(s) { words + stop(s, it) }
        s = street.replace(s) { "straße" + stop(s, it) }
        s = acronym.replace(s) { it.value.replace(".", "") + stop(s, it) }
        s = initial.replace(s) { m -> if (m.groupValues[1] in "IVX" && (counts(s, m.range.last + 1) || rules(s, m))) m.value else m.groupValues[1] + " " }
        // Numbers with a gap, telephone numbers
        s = gaps.replace(s) { m -> m.value.filter { it.isDigit() } }
        s = phone.replace(s) { m -> (if (m.value[0] == '+') "plus " else "") + m.value.split(' ', '/', '-', '+').filter { it.isNotEmpty() }.joinToString(", ") { digits(it) } }
        s = zeros.replace(s) { digits(it.value) }
        // Dates and times
        s = isoDate.replace(s) { m -> "${m.groupValues[3]}.${m.groupValues[2]}.${m.groupValues[1]}" }
        s = pointDate.replace(s) { m ->
            val (day, month, long, brief) = m.destructured
            val year = long + brief
            // "1.2." can be a chapter as well
            val sure = long.isNotEmpty() || month.length == 2 || s.substring(0, m.range.first).trimEnd().split(' ').last().lowercase() in EN + PLACE + "bis"
            if (day.toInt() !in 1..31 || month.toInt() !in 1..12 || !sure) m.value
            else "${day.toInt()}. ${MONTHS[month.toInt() - 1]}" + if (year.isEmpty()) stop(s, m) else " " + if (year.length == 2) year.toInt().toString() else year
        }
        s = shortMonth.replace(s) { m -> m.groupValues[1] + MONTH_NAMES.getValue(m.groupValues[2].lowercase()) + stop(s, m) }
        s = clockRange.replace(s) { m -> m.groupValues[1] + " Uhr " + (if (m.groupValues[2] in "-—") "bis" else m.groupValues[2]) + " " + m.groupValues[3] + " Uhr" }
        s = seconds.replace(s) { m -> "${m.groupValues[1]}:${m.groupValues[2]} und ${m.groupValues[3].toInt()} Sekunden" }
        s = clockShort.replace(s) { it.groupValues[1] }
        s = oneOClock.replace(s, "ein Uhr")
        s = score.replace(s) { "${it.groupValues[1]} zu ${it.groupValues[2]}" }
        // Money and large numbers
        s = noCents.replace(s, "")
        s = codeBefore.replace(s) { "${it.groupValues[2]} ${it.groupValues[1]}" }
        s = scaleMoney.replace(s) { "${it.groupValues[2]} ${it.groupValues[3]} ${it.groupValues[1]}" }
        s = scale.replace(s) { m -> " " + SCALES.getValue(m.groupValues[1]) + stop(s, m) }
        s = oneScale.replace(s) { m -> "eine " + m.groupValues[1] }
        s = signBehind.replace(s) { it.groupValues[1] + " " + CURRENCY.getValue(it.groupValues[2]).first }
        s = onlyCents.replace(s) { m -> "${m.groupValues[1].toInt()} " + CURRENCY.getValue(m.groupValues[2]).second }
        s = per.replace(s) { m -> " pro " + PER.getValue(m.groupValues[1]) }
        // Years and ranges, before a unit takes the second number for itself
        s = slashYear.replace(s) { m -> year(m.groupValues[1].toLong()) + " " + m.groupValues[2].let { if (it.length == 4) year(it.toLong()) else if (it[0] == '0') digits(it) else cardinal(it) } }
        s = decade.replace(s) { m -> m.groupValues[1].let { if (it.length == 4) year(it.toLong()) else cardinal(it) } + m.groupValues[2] }
        s = span.replace(s) { m ->
            val (a, fa, b, fb) = m.destructured
            val first = a.toLongOrNull() ?: 0
            val second = b.toLongOrNull() ?: 0
            val years = first in 1100..2099 && (second in 1100..2099 || b.length == 2 && second > first % 100) && (fa + fb).isEmpty() && !measured.containsMatchIn(s.substring(m.range.last + 1).take(12))
            if (years) year(first) + " bis " + (if (b.length == 4) year(second) else cardinal(second)) else "$a$fa bis $b$fb"
        }
        // Order: "in der 1. Klasse", "Ludwig XIV."
        s = romanNumbers(s)
        s = orderNumbers(s)
        s = ordinalLetters.replace(s) { m -> ordinal(m.groupValues[1].toInt()) + m.groupValues[2].substringAfter('t') }
        // Fractions, joined words, single numbers
        s = mixed.replace(s) { m ->
            val whole = m.groupValues[1] + m.groupValues[2]
            val (alone, behind) = PARTS.getValue(m.groupValues[3])
            if (whole.isEmpty()) alone else cardinal(whole, "ein") + behind
        }
        s = fraction.replace(s) { m ->
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toInt()
            if (b !in 3..20 || a >= b || a > 4 && b == a + 1) "$a $b" else (if (a == 1) "ein " else cardinal(a.toLong()) + " ") + ordinal(b) + "el"
        }
        s = joined.replace(s) { m -> cardinal(m.groupValues[1], "ein") + m.groupValues[2] }
        s = twice.replace(s) { cardinal(it.groupValues[1], "ein") + "mal" }
        s = times.replace(s, " mal ")
        s = grouped.replace(s) { it.value.replace(".", "") }
        s = version.replace(s) { it.value.replace(".", " Punkt ") }
        s = oneThing.replace(s) { m -> (if (genus(m.groupValues[1]) == 'f') "eine " else "ein ") + m.groupValues[1] }
        s = plainYear.replace(s) { m -> if (measured.containsMatchIn(s.substring(m.range.last + 1).take(12))) m.value else year(m.value.toLong()) }
        return glued.replace(s, " ")
    }

    /** The point of a short form that also ends the text. */
    private fun stop(s: String, m: MatchResult) = if (m.value.endsWith(".") && (m.range.last + 1 until s.length).all { s[it] in " \"')" }) "." else ""

    private fun shortForm(s: String, m: MatchResult): String {
        val raw = m.groupValues[1]
        val low = raw.lowercase()
        val words = abbreviations[low] ?: return m.value
        val next = s.substring(m.range.last + 1).trimStart().firstOrNull() ?: ' '
        val before = s.substring(0, m.range.first).trimEnd().lastOrNull() ?: ' '
        // "Max.", "Jan." and "St." can be names or the end of a sentence
        val meant = when (low) {
            "max", "min" -> raw[0].isLowerCase() || before.isDigit()
            "std", "sek", "tsd" -> raw[0].isLowerCase() || before.isDigit() || next.isLetterOrDigit()
            "st", "hr", "fr", "dipl", "ing" -> next.isUpperCase()
            "abs", "kap", "abb", "bd" -> next.isDigit() || next in "IVX"
            else -> low !in MONTH_NAMES || next.isDigit() || before.isDigit()
        }
        return if (meant) words + stop(s, m) else m.value
    }

    private fun foreign(text: String): String {
        if (text.none { it > '\u007F' && it !in "ÄÖÜäöüß" && (it in '\u00C0'..'\u024F' || it in '\u1E00'..'\u1EFF' || it in '\u0300'..'\u036F') }) return text
        val out = StringBuilder()
        for (c in text) {
            if (c in "ÄÖÜäöüß×÷" || c !in '\u00C0'..'\u024F' && c !in '\u1E00'..'\u1EFF' && c !in '\u0300'..'\u036F') out.append(c)
            else if (c == 'ẞ') out.append("SS")
            else LETTERS[c.lowercaseChar()]?.let { out.append(if (c.isUpperCase()) it.replaceFirstChar { x -> x.uppercase() } else it) }
                ?: out.append(Unicode.normalize(c.toString(), Form.NFD).filter { it.isLetter() })
        }
        return out.toString()
    }

    /** "I. Weltkrieg", "III. Klasse". */
    private fun counts(s: String, at: Int) = COUNTED_FIRST.containsMatchIn(nextWord.find(s.substring(at))?.value ?: "")

    /** "Papst Innozenz X. Pamphilj", but not "Rachel V. Harrison". */
    private fun rules(s: String, m: MatchResult): Boolean {
        val words = s.substring(0, m.range.first).trimEnd().split(' ').takeLast(3).map { it.trim('(', '"', ',') }
        val name = words.last()
        if (name.length < 3 || !name[0].isUpperCase() || !name[1].isLowerCase() || name.lowercase() in EN + E + PLACE) return false
        return m.groupValues[1] == "I" || words.any { it.removeSuffix("s") in TITLES }
    }

    /** "II. Weltkrieg" -> "2. Weltkrieg", "von Wilhelm II." -> "von Wilhelm dem Zweiten", "Teil IV" -> "Teil vier". */
    private fun romanNumbers(text: String): String {
        var s = romanFirst.replace(text) { m ->
            val before = text.substring(0, m.range.first).trimEnd().split(' ').last()
            val counted = counts(text, m.range.last + 1)
            if (m.groupValues[1].length == 1 && !counted) m.value
            else if (!counted && before.isNotEmpty() && before[0].isUpperCase() && before.lowercase() !in EN + E + PLACE) m.value else Normalizer.roman(m.groupValues[1])?.let { "$it. " } ?: m.value
        }
        s = romanBehind.replace(s) { m ->
            val (name, digits, point) = m.destructured
            val n = Normalizer.roman(digits) ?: return@replace m.value
            val low = name.lowercase()
            val last = m.range.last + 1
            if (COUNTED.any { low.endsWith(it) }) return@replace "$name ${cardinal(n.toLong())}$point"
            if (low in EN || low in E || low in PLACE) return@replace m.value
            if (point.isEmpty()) return@replace if (digits.length > 1) "$name ${cardinal(n.toLong())}" else m.value
            // Back over titles and other names to the word that rules the case
            val words = s.substring(0, m.range.first).trimEnd().split(' ')
            var k = words.lastIndex
            while (k > maxOf(-1, words.lastIndex - 4) && words[k].let { it.isNotEmpty() && it[0].isUpperCase() && it.last().isLetter() && it.lowercase() !in RULES }) k--
            val ruler = words.getOrElse(k) { "" }.lowercase()
            val woman = WOMEN.any { low == it }
            val end = when {
                GENITIVE.containsMatchIn(name) || ruler == "des" -> "des " to "en"
                ruler in WITH_DATIVE || ruler == "dem" -> (if (woman) "der " else "dem ") to "en"
                ruler in WITH_ACCUSATIVE && !woman || ruler == "den" -> "den " to "en"
                else -> (if (woman) "die " else "der ") to "e"
            }
            "$name ${end.first}${ordinal(n)}${end.second}" + if ((last until s.length).all { s[it] in " \"')" }) "." else ""
        }
        return s
    }

    /** Ordinals with the ending their article and noun ask for; "vom 1. bis 3. Mai" has the same one twice. */
    private fun orderNumbers(text: String): String = order.replace(text) { m ->
        val first = m.groupValues[1].toInt()
        val behind = text.substring(m.range.last + 1).trimStart()
        val next = nextWord.find(behind)?.value ?: ""
        val before = text.substring(0, m.range.first).let { if (it.endsWith(" ")) it.trimEnd().split(' ', '(', '"', '—').last().lowercase() else "" }
        val chain = m.groupValues[2].isNotEmpty()
        if (first == 0 || next.isEmpty() || !text.getOrElse(m.range.last + 1) { ' ' }.isWhitespace()) return@replace m.value
        val article = before in EN || before in E || before in EIN || before == "der"
        if (!article && !chain && next[0].isUpperCase() && next.lowercase() in STARTS) return@replace cardinal(first.toLong()) + "."
        val month = next.lowercase() in MONTH_NAMES
        // "2. Vatikanisches Konzil", "1. große Reise"
        val noun = if (month) next else behind.split(' ').take(4).map { it.trim(',', '.', ')', '"', ';', ':') }.let { w ->
            val at = w.indexOfFirst { it.isNotEmpty() && it[0].isUpperCase() }
            if (at < 0) "" else if (ADJECTIVE.containsMatchIn(w[at]) && w.getOrNull(at + 1)?.firstOrNull()?.isUpperCase() == true) w[at + 1] else w[at]
        }
        val g = if (month) 'm' else genus(noun)
        val end = when {
            before in EN -> "en"
            before in E -> "e"
            before == "der" || before == "dieser" || before == "jeder" -> if (g == 'f') "en" else "e"
            before in EIN -> if (g == 'n') "es" else "er"
            month && before in setOf("bis", "ab", "seit", "nach", "vor", "zwischen", "und") -> "en"
            before in PLACE -> if (g == 'f') "er" else "em"
            g == 'f' -> "e"
            g == 'n' -> "es"
            else -> "er"
        }
        number.replace(m.value) { ordinal(it.groupValues[1].toInt()) + end }.replace(chainDash, " bis ")
    }

    private fun genus(noun: String): Char {
        val w = noun.lowercase()
        return when {
            NEUTER.any { w.endsWith(it) } -> 'n'
            w in MASCULINE_E -> 'm'
            FEMININE.any { w.endsWith(it) } -> 'f'
            else -> 'm'
        }
    }

    // ---- words ----

    fun clauses(text: String): List<GermanClause> {
        val s = normalize(text)
        val out = ArrayList<GermanClause>()
        var words = ArrayList<GermanWord>()
        fun flush() {
            if (words.isNotEmpty()) out += GermanClause(null, words)
            words = ArrayList()
        }
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c in MARKS && !(c == '\'' && i > 0 && s[i - 1].isLetter() && s.getOrNull(i + 1)?.isLetter() == true)) {
                flush()
                out += GermanClause(c.toString(), emptyList())
            } else if (isGerman(c)) {
                var end = i + 1
                while (end < s.length && (isGerman(s[end]) || s[end] in "'-" && s.getOrNull(end + 1)?.let(::isGerman) == true)) end++
                classify(s.substring(i, end), words)
                i = end
                continue
            }
            i++
        }
        flush()
        return out
    }

    private fun isGerman(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in "ÄÖÜäöüß"

    private fun classify(raw: String, out: MutableList<GermanWord>) {
        val low = raw.lowercase()
        if ('-' in raw) {
            if (isWord(low)) out += GermanWord(low, false) else raw.split('-').forEach { if (it.isNotEmpty()) classify(it, out) }
            return
        }
        chat[low]?.let { v ->
            if (v[0] == '*') out += GermanWord(v.substring(1).lowercase(), true) else v.split(' ').mapTo(out) { GermanWord(it.lowercase(), false) }
            return
        }
        val upper = raw.any { it.isUpperCase() } && raw.none { it.isLowerCase() }
        val spell = upper && raw.length >= 2 && (raw in INITIALISMS || raw.length <= 5 && !isWord(low)) || raw.length == 1 ||
            raw.length in 2..4 && low.none { it in "aeiouyäöü" } && !isWord(low)
        out += if (spell) GermanWord(low, true) else GermanWord(raw, false)
    }

    internal companion object {
        private const val N = "\\d{1,3}(?:\\.\\d{3})+|\\d+"
        private const val MARKS = ",.?!;:\"'()—…"
        private val ONES = "null eins zwei drei vier fünf sechs sieben acht neun zehn elf zwölf dreizehn vierzehn fünfzehn sechzehn siebzehn achtzehn neunzehn".split(' ')
        private val TENS = "_ _ zwanzig dreißig vierzig fünfzig sechzig siebzig achtzig neunzig".split(' ')
        private val ORDINALS = "nullt erst zweit dritt viert fünft sechst siebt acht neunt zehnt elft zwölft dreizehnt vierzehnt fünfzehnt sechzehnt siebzehnt achtzehnt neunzehnt".split(' ')

        fun digits(s: String) = s.map { ONES[it - '0'] }.joinToString(" ")

        fun cardinal(n: String, one: String = "eins"): String = n.trimStart('0').let { if (it.length > 12) digits(it) else cardinal(it.ifEmpty { "0" }.toLong(), one) }

        /** [one]: how a 1 at the end is said, "eins", "ein" or "eine". */
        fun cardinal(n: Long, one: String = "eins"): String {
            fun rest(size: Long, gap: String = "") = if (n % size == 0L) "" else gap + cardinal(n % size, one)
            return when {
                n == 1L -> one
                n < 20 -> ONES[n.toInt()]
                n < 100 -> (if (n % 10 == 0L) "" else (if (n % 10 == 1L) "ein" else ONES[(n % 10).toInt()]) + "und") + TENS[(n / 10).toInt()]
                n < 1000 -> (if (n < 200) "ein" else ONES[(n / 100).toInt()]) + "hundert" + rest(100)
                n < 1_000_000 -> cardinal(n / 1000, "ein") + "tausend" + rest(1000)
                n < 1_000_000_000 -> (if (n < 2_000_000) "eine Million" else cardinal(n / 1_000_000, "ein") + " Millionen") + rest(1_000_000, " ")
                n < 1_000_000_000_000 -> (if (n < 2_000_000_000) "eine Milliarde" else cardinal(n / 1_000_000_000, "ein") + " Milliarden") + rest(1_000_000_000, " ")
                else -> digits(n.toString())
            }
        }

        fun year(n: Long): String = if (n in 1100..1999) cardinal(n / 100) + "hundert" + (if (n % 100 == 0L) "" else cardinal(n % 100)) else cardinal(n)

        private fun numberOrYear(n: Long, last: Int) = if (n in 1900..last) year(n) else cardinal(n)

        /** Without the ending of its case. */
        fun ordinal(n: Int): String = when {
            n < 20 -> ORDINALS[n]
            n < 100 || n % 100 == 0 -> cardinal(n.toLong()) + "st"
            else -> cardinal((n - n % 100).toLong()) + ordinal(n % 100)
        }

        private val MONTHS = "Januar Februar März April Mai Juni Juli August September Oktober November Dezember".split(' ')
        private val MONTH_NAMES = MONTHS.associateBy { it.lowercase() } +
            "jan feb mär apr jun jul aug sep sept okt nov dez".split(' ').associateWith { k -> MONTHS.first { it.lowercase().startsWith(k) } }
        private val MONTH = MONTH_NAMES.keys.sortedByDescending { it.length }.joinToString("|")
        private val DATIVE = "am zum vom im beim seit ab den dem des einem einen eines".split(' ').toSet()
        private val ARTICLES = "der die das eine dieser diese dieses jeder jede jedes mein meine sein seine ihr ihre".split(' ').toSet()
        private val QUOTES: Map<Char, Char> = "‘’‚‛`´".associateWith { '\'' } + "“”„‟«»".associateWith { '"' } + "–―".associateWith { '—' } + "[{".associateWith { '(' } + "]}".associateWith { ')' }

        private val anyTag = Regex("<[^>]{1,40}>")
        private val tag = Regex("</?[A-Za-z][^<>]{0,38}>")
        private val dots = Regex("\\.{3,}")
        private val dashes = Regex("\\s*[-—]{2,}\\s*")
        private val loneDash = Regex("\\s+-\\s+")
        private val spaces = Regex("\\s+")
        private val PHRASES = listOf(
            "z\\.\\s*B\\." to "zum Beispiel", "d\\.\\s*h\\." to "das heißt", "u\\.\\s*a\\." to "unter anderem", "u\\.\\s*U\\." to "unter Umständen", "u\\.\\s*v\\.\\s*m\\." to "und vieles mehr",
            "i\\.\\s*d\\.\\s*R\\." to "in der Regel", "m\\.\\s*E\\." to "meines Erachtens", "o\\.\\s*ä\\." to "oder ähnlich", "v\\.\\s*Chr\\." to "vor Christus", "n\\.\\s*Chr\\." to "nach Christus",
            "Chr\\." to "Christus", "Co\\." to "Co",
        ).map { (a, b) -> py("\\b$a", ignoreCase = true) to b }
        private val web = py("https?://(?:www\\.)?", ignoreCase = true)
        private val www = py("\\bwww\\.", ignoreCase = true)
        private val numericDate = py("(\\b(?:am|zum|vom|im|seit|ab|den|dem)\\s+)?([1-3]?\\d)\\.([01]?\\d)\\.(\\d{4})\\b", ignoreCase = true)
        private val namedDate = py("(\\b(?:am|zum|vom|im|seit|ab|den|dem|der|die|das)\\s+)?([1-3]?\\d)\\.\\s*($MONTH)\\.?(?:\\s+((?:1\\d|20)\\d{2}))?\\b", ignoreCase = true)
        private val clockWord = py("\\b([0-2]?\\d)[.:]([0-5]\\d)\\s*Uhr\\b")
        private val clock = py("\\b([0-2]?\\d):([0-5]\\d)\\b")
        private val money = py("($N)(?:,(\\d{1,2}))?\\s*(€|\\$|£|¥|\\b(?:EUR|USD|GBP|CHF|JPY)\\b)")
        private val moneyBefore = py("(€|\\$|£|¥)\\s*($N)(?:,(\\d{1,2}))?\\b")

        /** The name of the money and of its hundredth part. */
        private val CURRENCY = ("€=Euro,Cent;EUR=Euro,Cent;$=Dollar,Cent;USD=Dollar,Cent;£=Pfund,Pence;GBP=Pfund,Pence;CHF=Schweizer Franken,Rappen;¥=Yen,Yen;JPY=Yen,Yen").split(';')
            .associate { it.substringBefore('=') to (it.substringAfter('=').substringBefore(',') to it.substringAfter(',')) }
        private val FRACTIONS = listOf("1/2" to "ein halb", "1/3" to "ein drittel", "2/3" to "zwei drittel", "1/4" to "ein viertel", "3/4" to "drei viertel").map { (a, b) -> py("(?<!\\d)$a(?!\\d)") to b }
        private val percent = py("(-)?($N)(?:,(\\d+))?\\s*%")
        private val FEMININE_UNITS = setOf("Minute", "Stunde", "Sekunde", "Millisekunde", "Kilowattstunde", "Tonne", "Wattstunde", "Milliamperestunde", "Pferdestärke", "Kilokalorie")
        private val short = Regex("(?<![\\p{L}\\p{N}_])([A-Za-zÄÖÜäöüß]{2,5})\\.(?=\\s+[A-Za-zÄÖÜäöüß0-9]|\\s*[,;:!?)]|$)")
        private val range = py("\\b(\\d{1,4})\\s*[-—]\\s*(\\d{1,4})\\b")
        private val ordinals = py("(\\b(?:am|zum|vom|im|seit|ab|den|dem|des|der|die|das|einem|einen|eine|ein)\\s+)?(\\d{1,3})\\.(?=\\s+[A-Za-zÄÖÜäöüß])", ignoreCase = true)
        private val yearAfter = py("\\b(Jahr|Jahre|Jahren|seit|bis|ab|um|zwischen|nach|vor|Ende|Anfang|Mitte)\\s+((?:1[1-9]|20)\\d{2})\\b", ignoreCase = true)
        private val thousands = py("\\b\\d{1,3}(?:\\.\\d{3})+\\b")
        private val decimal = py("(-)?(\\d+),(\\d+)\\b")
        private val integer = py("(?<!\\w)(-)?(\\d+)\\b")
        private val SIGNS = ("&=und;+=plus;\u003D=gleich;%=Prozent;×=mal;÷=geteilt durch;±=plus minus;©=Copyright;§=Paragraph;°=Grad;≥=größer gleich;≤=kleiner gleich;≠=ungleich;≈=ungefähr;" +
            "∞=unendlich;€=Euro;$=Dollar;£=Pfund;@=ät").split(';').map { it.take(1) to it.substring(2) }
        private val INITIALISMS = ("ARD ZDF NDR WDR SWR MDR BR HR RBB SR ORF SRF SPD CDU CSU FDP AFD BSW EU USA UN UNO WHO EZB IWF BKA BND LKA BGH BGB STGB DSGVO GMBH AG KG OHG UG " +
            "PKW LKW ICE DB ADAC TÜV DEKRA IHK DAX BIP MWST KI AI IT PC CPU GPU RAM SSD HDD USB HDMI PDF URL HTTP HTTPS HTML CSS API SDK CLI LLM NLP TTS ASR GPS SMS MMS PIN TAN IBAN BIC " +
            "NFC QR LED LCD OLED TV HD UHD DVD CD LP DJ VIP FAQ DIY DNA RNA HIV SCP RPG FPS NPC PVP CEO CTO CFO COO PR NRW DDR BRD NS SS SA RAF CIA FBI NSA NASA ESA").split(' ').toSet()

        // ---- for improve() ----

        private val MORE_UNITS = ("cm²=Quadratzentimeter;cm³=Kubikzentimeter;mm²=Quadratmillimeter;hl=Hektoliter;cl=Zentiliter;dl=Deziliter;" +
            "µm=Mikrometer;t=Tonne,Tonnen;W=Watt;V=Volt;Wh=Wattstunde,Wattstunden;mAh=Milliamperestunde,Milliamperestunden;PS=Pferdestärke,PS;kcal=Kilokalorie,Kilokalorien;kJ=Kilojoule;hPa=Hektopascal;" +
            "dB=Dezibel;ct=Cent;‰=Promille;Mbit/s=Megabit pro Sekunde;MBit/s=Megabit pro Sekunde;Gbit/s=Gigabit pro Sekunde").split(';')
            .associate { val v = it.substringAfter('=').split(','); it.substringBefore('=') to Measure(v[0], v.last()) }
        private val measured = py("^\\s?(?:[€$£¥%‰°]|(?:EUR|USD|CHF|GBP|km|cm|mm|m|kg|g|mg|t|l|ml|hl|ha|m²|km²|m³|cm³|W|kW|MW|GW|kWh|MWh|V|Hz|MHz|GHz|MB|GB|TB|PS|min|Std|h|s)(?![\\w']))")
        private val LETTERS = mapOf('ł' to "l", 'ø' to "ö", 'å' to "o", 'æ' to "ä", 'œ' to "ö", 'ð' to "d", 'þ' to "t", 'đ' to "d", 'ı' to "i", 'ñ' to "nj", 'ç' to "ß", 'š' to "sch", 'č' to "tsch",
            'ž' to "sch", 'ć' to "tsch", 'ś' to "sch", 'ş' to "sch", 'ș' to "sch", 'ř' to "rsch", 'ț' to "z", 'ţ' to "z", 'ğ' to "")
        private val minus = Regex("(?<![\\p{L}\\p{N}])−(?=[0-9])")
        private val lived = Regex("([(;,—]\\s?|^)([*†])\\s?(?=[0-9]{1,2}\\.|[0-9]{4}(?![0-9]))")
        private val power = Regex("(?<=[0-9/] ?)([kcm]?m)([23])(?![\\p{L}\\p{N}])")
        private val gender = Regex("(?<=\\p{Ll})[*:_/](?=in(?:nen)?(?!\\p{L}))")
        private val SHORTS = listOf(
            "z\\. ?T\\." to "zum Teil", "z\\. ?Zt?\\." to "zurzeit", "v\\. ?a\\." to "vor allem", "o\\. ?g\\." to "oben genannt", "s\\. ?o\\." to "siehe oben", "s\\. ?u\\." to "siehe unten", "u\\. ?ä\\." to "und ähnliche",
            "a\\. ?D\\." to "außer Dienst", "e\\. ?V\\." to "E V", "a\\. ?M\\." to "am Main", "a\\. ?d\\. (?=\\p{Lu})" to "an der ", "d\\. ?J\\." to "dieses Jahres", "z\\. ?Hd\\." to "zu Händen", "i\\. ?d\\. ?F\\." to "in der Fassung",
            "u\\. ?s\\. ?w\\." to "und so weiter", "o\\. ?Ä\\." to "oder Ähnliches", "u\\. ?Ä\\." to "und Ähnliches", "bspw\\." to "beispielsweise", "[Bb]sp\\." to "Beispiel", "geb\\. (?=\\p{Lu})" to "geborene ", "geb\\." to "geboren",
            "gest\\." to "gestorben", "[Hh]rsg\\." to "Herausgeber", "[Aa]ufl\\." to "Auflage", "[Ff]am\\." to "Familie", "bzgl\\." to "bezüglich", "zzgl\\." to "zuzüglich", "mind\\." to "mindestens", "insb\\." to "insbesondere",
            "insbes\\." to "insbesondere", "ehem\\." to "ehemals", "ugs\\." to "umgangssprachlich", "engl\\." to "englisch", "dt\\." to "deutsch", "frz\\." to "französisch", "franz\\." to "französisch",
            "lat\\." to "lateinisch", "griech\\." to "griechisch", "ital\\." to "italienisch", "bes\\." to "besonders", "entspr\\." to "entsprechend", "lt\\. (?=\\p{L})" to "laut ", "gem\\. (?=\\p{L}|§)" to "gemäß ",
            "Jhd?t?\\." to "Jahrhundert", "Frl\\." to "Fräulein", "Hbf\\.?" to "Hauptbahnhof", "Mill\\." to "Millionen", "Nrn\\." to "Nummern",
            "S\\. ?(?=[0-9])" to "Seite ", "Art\\. ?(?=[0-9])" to "Artikel ", "Bd\\. ?(?=[0-9])" to "Band ", "Nr\\.(?=[0-9])" to "Nummer ", "Ziff\\. ?(?=[0-9])" to "Ziffer ", "Rn\\. ?(?=[0-9])" to "Randnummer ",
            "§§ ?" to "Paragraphen ", "ff\\." to "folgende", "(?<=[0-9] ?)f\\." to "folgende",
        ).map { (a, b) -> Regex("(?<![\\p{L}\\p{N}_.])(?:$a)") to b }
        private val street = Regex("(?<=\\p{Ll}{2})str\\.(?=[ ,)]|$)")
        private val acronym = Regex("(?<![\\p{L}\\p{N}.])(?:\\p{Lu}\\.){2,}(?![\\p{L}])")
        private val initial = Regex("(?<![\\p{L}\\p{N}.'])(\\p{Lu})\\. ?(?=\\p{Lu}[\\p{Ll}.])")
        private val gaps = py("(?<![\\w.,/-])\\d{1,3}(?:[ '’]\\d{3})+(?![\\w/-]|[.,']\\d|[ ]\\d)")
        private val phone = py("(?<![\\w.,/-])(?:\\+\\d{1,3}|0\\d{1,5})(?:[ /-]{1,3}\\d{2,}){1,6}(?![\\w/-]|[.,:]\\d)")
        private val zeros = py("(?<![\\w.,:/-])0\\d+(?![\\w:/-]|[.,]\\d)")
        private val isoDate = py("(?<![\\w-])(\\d{4})-(\\d{2})-(\\d{2})(?![\\w-])")
        private val pointDate = py("(?<![\\w.,:/])(\\d{1,2})\\.\\s?(\\d{1,2})\\.(?:(?:\\s?(\\d{4})|(\\d{2}))(?![\\w:]|[.,]\\d)|(?!\\d))")
        private val shortMonth = py("(?<![\\w.,])(\\d{1,2}\\.\\s?)(Jan|Feb|Mär|Apr|Jun|Jul|Aug|Sept|Sep|Okt|Nov|Dez)(?:\\.|(?!\\w))")
        private val clockRange = py("(?<![\\w.,:])(\\d{1,2}[.:]\\d{2})(?: Uhr)?\\s?([-—]|bis|und)\\s?(\\d{1,2}[.:]\\d{2})\\s?Uhr\\b")
        private val seconds = py("(?<![\\w.,:])(\\d{1,2}):(\\d{2}):(\\d{2})(?![\\w:])")
        private val clockShort = py("(?<![\\w.,:])(\\d{1,2}:\\d{2})\\s?h(?!\\w)")
        private val oneOClock = py("(?<![\\w.,:/-])1 ?Uhr\\b")
        private val score = py("(?<![\\w.,:/])(\\d{1,3}):(\\d)(?![\\w:])")
        private val noCents = py("(?<=\\d),[-—]{1,2}(?!\\d)")
        private val codeBefore = py("\\b(EUR|USD|GBP|CHF) ?((?:$N)(?:,\\d+)?)(?!\\w|,\\d)")
        private const val SCALE = "Mio|Mrd|Bio|Tsd|Millionen|Milliarden|Billionen|Million|Milliarde|Billion"
        private val SCALES = mapOf("Mio" to "Millionen", "Mrd" to "Milliarden", "Bio" to "Billionen", "Tsd" to "Tausend")
        private val scaleMoney = py("(€|\\$|£|EUR|USD) ?((?:$N)(?:,\\d+)?) ?($SCALE)\\b")
        private val scale = py("(?<=\\d)\\s?(Mio|Mrd|Bio|Tsd)(?:\\.|(?!\\w))")
        private val oneScale = py("(?<![\\w.,])1 (Million|Milliarde|Billion)(?:en|n)?\\b")
        private val signBehind = py("\\b(Tausend|Millionen?|Milliarden?|Billionen?) ?(€|\\$|£|EUR|USD|CHF)(?!\\w)")
        private val onlyCents = py("(?<![\\w.,])0,(\\d{2}) ?(€|\\$|EUR|USD|CHF)(?!\\w)")
        private val PER = ("km²=Quadratkilometer;m²=Quadratmeter;m³=Kubikmeter;kWh=Kilowattstunde;kg=Kilogramm;Liter=Liter;l=Liter;t=Tonne;Tag=Tag;Woche=Woche;Monat=Monat;Jahr=Jahr;Stunde=Stunde;Person=Person")
            .split(';').associate { it.substringBefore('=') to it.substringAfter('=') }
        private val per = py("(?<=[\\p{L}²³€$%])\\s?/\\s?(" + PER.keys.joinToString("|") + ")(?![\\w/²³])")
        private val slashYear = py("(?<![\\w.,/-])(1[1-9]\\d\\d|20\\d\\d)/(\\d{4}|\\d{2})(?![\\w/]|[.,]\\d)")
        private val decade = py("(?<![\\w.,])(1[1-9]\\d0|20\\d0|[1-9]\\d?)(ern?)(?!\\w)")
        private val span = py("(?<![\\w.,/:-])(\\d{1,3}(?:\\.\\d{3})+|[1-9]\\d*|0(?=,))(,\\d+)?\\s?[-—]\\s?(\\d{1,3}(?:\\.\\d{3})+|[1-9]\\d*)(,\\d+)?(?!\\d|[.,:/—-]\\d|\\.\\s?\\p{L})")
        private const val ROMAN = "[IVX]{1,6}"
        private val romanFirst = Regex("(?<![\\p{L}\\p{N}.])($ROMAN)\\. (?=\\p{Lu}\\p{Ll}|\\p{Ll})")
        private val romanBehind = Regex("(?<![\\p{L}\\p{N}])(\\p{Lu}\\p{Ll}{2,}) ($ROMAN)(\\.?)(?![\\p{L}\\p{N}])(?!\\.)")
        private val COUNTED = "teil band kapitel akt klasse stufe typ phase abschnitt artikel buch szene gruppe version division liga bereich block zone modell grad serie".split(' ')
        private val COUNTED_FIRST = Regex("(?:krieg|bezirk|senat|rang|korps|konzil|klasse|liga|abteilung|division|armee|internationale|republik|akt|satz|teil|buch|band|kapitel|quartal|semester|jahrhundert|phase|parteitag)$", RegexOption.IGNORE_CASE)
        private val TITLES = ("Papst König Königin Kaiser Kaiserin Herzog Herzogin Fürst Graf Prinz Zar Sultan Markgraf Kurfürst Landgraf Großherzog Pharao Schah Karl Pius Georg Heinrich Friedrich Wilhelm Philipp " +
            "Ludwig Otto Gustav Christian Benedikt Gregor Urban Klemens Clemens Leo Paul Johannes Alexander Ferdinand Leopold Rudolf Jakob Eduard Napoleon Ramses Ptolemaios").split(' ').toSet()
        private val WOMEN = "elisabeth katharina maria margarethe margrethe christina isabella johanna anna beatrix theresia eleonore kleopatra viktoria victoria friederike adelheid".split(' ').toSet()
        private val GENITIVE = Regex("^(?:Ludwig|Karl|Friedrich|Wilhelm|Heinrich|Paul|Otto|Leopold|Alexander|Georg|Philipp|Rudolf|Peter|Joseph|Konrad|Ferdinand|Albrecht|Napoleon|Gustav|Christian|Elisabeth|Katharina|Nikolaus|Gregor|Urban|Benedikt|Maximilian|Eduard|Jakob|Richard|Heinrich)s$")
        private val WITH_DATIVE = "von vom unter mit bei beim nach zu zum zur seit aus an am vor neben zwischen gegenüber laut".split(' ').toSet()
        private val WITH_ACCUSATIVE = "für gegen durch um ohne".split(' ').toSet()
        private val RULES = WITH_DATIVE + WITH_ACCUSATIVE + setOf("der", "die", "des", "dem", "den", "und")

        /** Words before an ordinal that ask for -en or for -e, whatever follows. */
        private val EN = ("am zum zur vom im beim den dem des einem einen eines einer seinem seinen seines seiner ihrem ihren ihres ihrer meinem meinen meiner unserem unseren unserer deren diesem diesen " +
            "jedem jeden keinem keinen keiner welchem welchen übers unterm überm").split(' ').toSet()
        private val E = "die das ins ans aufs fürs eine seine ihre meine unsere keine jede diese dieses jedes welche welches".split(' ').toSet()
        private val EIN = "ein sein ihr mein kein unser".split(' ').toSet()
        private val PLACE = "in auf nach mit von bei zu aus vor an ab seit".split(' ').toSet()
        private val order = py("(?<![\\w.,/:-])(\\d{1,3})\\.((?:\\s?(?:bis zum|bis zur|bis|und|oder|sowie|—|-|/|,)\\s?\\d{1,3}\\.)*)(?!\\d)")
        private val number = Regex("([0-9]{1,3})\\.")
        private val chainDash = Regex("\\s?[-—/]\\s?")
        private val nextWord = Regex("^\\p{L}+")
        private val ADJECTIVE = Regex("(?:isch|lich|ig|er|deutsch|national|international)(?:e|er|es|en)?$")

        /** With a capital these begin a new sentence behind "19.", or the text of a list. */
        private val STARTS = ("der die das ein eine er sie es wir ich ihr du man und aber doch oder in im am an auf bei mit nach von vom zu zum zur für als wenn wie was wer wo wann warum dann danach dort auch nur noch so da " +
            "dies diese dieser dieses seine sein ihre damit dabei darauf daher deshalb trotzdem jedoch heute gestern morgen hier jetzt alle alles viele nicht kein keine bis seit sein ist hat war").split(' ').toSet()
        private val NEUTER = ("jahrhundert jahrtausend jahrzehnt jahr mal spiel kapitel buch semester quartal tor geschoss geschoß stockwerk regiment bataillon korps gebot konzil kind ende album lied konzert rennen treffen um " +
            "chen ment land haus drama gesetz team bild werk dorf schiff thema programm system bier zimmer heft gericht reich viertel feld wort finale auge gebäude gemälde gebirge").split(' ')
        private val FEMININE = ("ung heit keit schaft tion sion tät ik ie ur enz zeit liga stadt wahl nacht kraft fahrt nummer frau hand form tochter mutter schwester kammer saison arbeit wand bank welt mannschaft person " +
            "maschine bahn tour prüfung sinfonie armee legion mark firma villa oper uhr tür wurst burg million e").split(' ')
        private val MASCULINE_E = "name buchstabe gedanke kunde erbe junge neffe kollege nachkomme zeuge bote löwe hase affe wille käse tage teile spiele punkte plätze franzose türke russe pole däne schwede brite".split(' ').toSet()
        private val ordinalLetters = py("(?<![\\w.,])(\\d{1,3})-?(s?te[nrsm]?)(?!\\w)")
        private val PARTS = mapOf("½" to ("ein halb" to "einhalb"), "¼" to ("ein viertel" to "einviertel"), "¾" to ("drei viertel" to "dreiviertel"), "1/2" to ("ein halb" to "einhalb"), "1/4" to ("ein viertel" to "einviertel"), "3/4" to ("drei viertel" to "dreiviertel"))
        private val mixed = py("(?<![\\w.,/])(?:(\\d{1,3}) ?(?=[½¼¾])|(\\d{1,3}) (?=1/2|[13]/4))?([½¼¾]|1/2|[13]/4)(?![\\d/])")
        private val fraction = py("(?<![\\w.,/-])(\\d{1,2})/(\\d{1,2})(?![\\w/]|[.,]\\d)")
        private val joined = py("(?<![\\w.,-])(\\d{1,4})[- ]?((?:jährig|tägig|stündig|minütig|wöchig|monatig|köpfig|teilig|stellig|prozentig|malig|spurig|stöckig|seitig|bändig|sitzig|türig|zeilig|gradig|fach|mal)(?:e[nrsm]?)?)(?!\\w)")
        private val twice = py("(?<![\\w.,-])(\\d{1,3}) ?x(?= \\p{L}|[.,;)]|$)")
        private val times = py("(?<=\\d) ?[x×] ?(?=\\d)")
        private val grouped = py("(?<![\\w.,])\\d{1,3}(?:\\.\\d{3})+(?=,\\d)")
        private val version = py("(?<![\\w.,:])\\d{1,3}(?:\\.\\d{1,3}){1,4}(?![\\w,]|\\.\\d| ?Uhr)(?<!\\.\\d{3})|(?<![\\w.,:])\\d{1,3}(?:\\.\\d{1,2})+(?![\\w,]|\\.\\d| ?Uhr)")
        private val oneThing = Regex("(?<![\\p{L}\\p{N}.,/:—-])(?<!\\p{Lu}\\p{Ll}{1,20} )1 (\\p{Lu}\\p{Ll}{2,})")
        private val plainYear = py("(?<![\\w.,/:-])1[1-9]\\d\\d(?![\\w/]|[.,:]\\d)")

        /** "MP3", "1980er": without a gap the digits would be dropped. */
        private val glued = Regex("(?<=[0-9])(?=\\p{L})|(?<=\\p{L})(?=[0-9])")
    }
}
