// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Norwegian (Bokmål) rules of the Canora voice, ported from g2p_no.py by EmpirioLabs.ai
// (https://huggingface.co/empiriolabsai/canora-norwegian, Apache License 2.0).
package com.nikakvo.calliope.text

import java.math.BigInteger

internal class CanoraNorwegian(espeak: Espeak) : CanoraFrontend("nb", espeak) {
    override fun normalize(text: String) = NorwegianNormalizer.normalize(text)

    override fun asked(words: String): String =
        byte.replace(compound.replace(words.lowercase()) { m -> m.groupValues[1] + "-" + if (m.groupValues[2] == "en") "én" else m.groupValues[2] }, "bajt")

    override fun symbols(ipa: String): String {
        var s = stj.replace(ipa, "ʃ")
        for ((a, b) in MAP) s = s.replace(a, b)
        return s
    }

    private companion object {
        /** Two-part numbers are said part by part. */
        val compound = py("\\b(tjue|tretti|førti|femti|seksti|sytti|åtti|nitti)(en|ett|to|tre|fire|fem|seks|sju|åtte|ni|første|andre|tredje|fjerde|femte|sjette|sjuende|åttende|niende)\\b")
        val byte = py("(?<=kilo|mega|giga|tera)byte|\\bbyte\\b")
        val stj = Regex("(?<!\\S)sʂ")

        /** Sounds the model does not have, or has for another sound. */
        val MAP = AFFRICATES + listOf("ʉ" to "ɨ", "ʂ" to "ç", "x" to "ç", "ɹ" to "r", "g" to "ɡ")
    }
}

/** Numbers, dates, times, money, units and short forms in words. */
internal object NorwegianNormalizer {
    private val t get() = NorwegianTables
    private const val UP = "[A-ZÆØÅ]"
    private const val LETTER = "[\\p{L}\\p{Nl}\\p{No}]"
    private const val NOT_WORD = "[^\\p{L}\\p{N}_]"
    private const val BEFORE = "(?<![\\d.,:])"
    /** 1 500 / 1.500 / 12,50 */
    private const val WHOLE = "\\d{1,3}(?:[ .]\\d{3})+|\\d+"
    private const val AMOUNT = "($WHOLE)(?:[,.](\\d+))?"
    /** The point of a short form, unless it ends the sentence. */
    private const val DOT = "(?:\\.(?!\\s+$UP))?"
    private const val NO_LETTER = "(?![\\wæøå])"

    // ---- numbers in words

    private fun below100(n: Int): String = if (n < 20) t.UNITS[n] else t.TENS[n / 10] + if (n % 10 > 0) t.UNITS[n % 10] else ""

    private fun below1000(n: Int, lead: Boolean = true): String {
        val h = n / 100
        val r = n % 100
        if (h == 0) return below100(r)
        return (if (h > 1) t.UNITS[h] + " hundre" else if (lead) "hundre" else "ett hundre") + if (r > 0) " og " + below100(r) else ""
    }

    private val scales = listOf(
        Triple(1_000_000_000_000L, "billion", "billioner"), Triple(1_000_000_000L, "milliard", "milliarder"), Triple(1_000_000L, "million", "millioner"),
    )

    /** [one]: the form of a 1 that stands alone. */
    fun cardinal(n: Long, one: String = "én"): String {
        if (n == 1L) return one
        if (n < 1000) return below1000(n.toInt()).takeIf { n > 0 } ?: "null"
        val parts = ArrayList<String>()
        var rest = n
        for ((value, single, many) in scales) {
            val q = (rest / value).toInt()
            rest %= value
            if (q > 0) parts += if (q == 1) "en $single" else below1000(q, parts.isEmpty()) + " " + many
        }
        val q = (rest / 1000).toInt()
        rest %= 1000
        if (q > 0) {
            val group = below1000(q, parts.isEmpty()).let { if (it.endsWith(" og en")) it.dropLast(3) + " ett" else it }
            parts += if (q > 1) "$group tusen" else if (parts.isEmpty()) "tusen" else "ett tusen"
        }
        if (rest > 0) parts += if (rest < 100) "og " + below100(rest.toInt()) else below1000(rest.toInt(), lead = false)
        return parts.joinToString(" ")
    }

    /** Written digits, with spaces or points between the thousands; more than 15 are read one by one. */
    private fun whole(s: String, one: String = "én"): String {
        val d = s.filter { it in '0'..'9' }.trimStart('0')
        return if (d.length > 15) d.map { t.UNITS[it - '0'] }.joinToString(" ") else cardinal(d.ifEmpty { "0" }.toLong(), one)
    }

    private fun isOne(s: String) = BigInteger(s.filter { it in '0'..'9' }) == BigInteger.ONE
    private fun digits(s: String) = s.map { t.UNITS[it - '0'] }.joinToString(" ")

    fun ordinal(n: Int): String {
        val r = n % 100
        if (r > 0) {
            val tens = t.TENS[r / 10]
            val small = if (r < 20) t.ORDINALS[r] else tens + if (r % 10 > 0) t.ORDINALS[r % 10] else if (tens.endsWith("e")) "nde" else "ende"
            return if (n > r) cardinal((n - r).toLong(), "ett") + " og " + small else small
        }
        val words = cardinal(n.toLong(), "ett")
        return words + if (words.endsWith("hundre") || words.endsWith("tusen")) "de" else "te"
    }

    /** 1987: nitten åttisju, 1905: nitten hundre og fem, 2025: to tusen og tjuefem. */
    fun year(y: Int): String {
        if (y !in 1100..1999) return cardinal(y.toLong(), "en")
        val h = below100(y / 100)
        val r = y % 100
        return if (r == 0) "$h hundre" else if (r < 10) "$h hundre og " + t.UNITS[r] else "$h " + below100(r)
    }

    private fun decimal(whole: String, part: String) =
        whole(whole, "en") + " komma " + if (part.length <= 2 && !part.startsWith("0")) whole(part, "en") else digits(part)

    private fun counted(n: String, noun: NorwegianTables.Noun) = whole(n, if (noun.neuter) "ett" else "én") + " " + if (isOne(n)) noun.one else noun.many

    private fun money(whole: String, part: String, m: NorwegianTables.Money): String {
        if (part.length > 2) return decimal(whole, part) + " " + m.whole.many
        val cents = part.padEnd(2, '0').takeIf { it != "00" }
        if (cents != null && whole.all { it in "0 ." }) return counted(cents, m.part)
        return counted(whole, m.whole) + if (cents != null) " og " + counted(cents, m.part) else ""
    }

    private fun scaled(whole: String, part: String, scale: String): String {
        val (single, many) = t.SCALES.getValue(scale.lowercase().trimEnd('.'))
        return if (part.isNotEmpty()) decimal(whole, part) + " " + many else whole(whole, "en") + " " + if (isOne(whole)) single else many
    }

    /** 14.30: fjorten tretti, 9.05: ni null fem, 14.00: fjorten. */
    private fun clock(h: Int, m: Int): String {
        val hour = if (h == 1) "ett" else cardinal(h.toLong())
        return if (m == 0) (if (h == 0) "null null" else hour) else hour + " " + if (m < 10) "null " + t.UNITS[m] else cardinal(m.toLong(), "en")
    }

    private fun date(d: String, month: Int, y: String? = null): String? {
        if (month !in 1..12 || d.toInt() !in 1..31) return null
        return ordinal(d.toInt()) + " " + t.MONTHS[month - 1] + if (y != null) " " + year(y.toInt()) else ""
    }

    // ---- letters

    private fun spell(word: String) = word.map { t.LETTERS[it.lowercase()] ?: it.toString() }.joinToString(" ")

    /** Capitals that are read as a word (NATO, IKEA), not letter by letter. */
    private fun speakable(word: String): Boolean {
        val vowels = word.indices.filter { word[it] in VOWELS }
        if (vowels.isEmpty()) return false
        val onset = word.substring(0, vowels.first())
        val coda = word.substring(vowels.last() + 1)
        if (onset.length > 1 && onset !in t.ONSETS || coda.length > 3 || coda.length == 3 && coda !in t.CODAS) return false
        return consonants.findAll(word.substring(vowels.first(), vowels.last() + 1)).all { it.value.length <= 3 }
    }

    private const val VOWELS = "AEIOUYÆØÅ"
    private val consonants = Regex("[^AEIOUYÆØÅ]+")

    // ---- the rules, in the order of the original

    private val wholeCrowns = py("(?<=\\d),(?:-{1,2}|–)(?!\\d)")
    private const val RANGE = "\\d{1,3}(?:[ .]\\d{3})+(?!\\d)|\\d+(?:[.:]\\d{2})?"
    private val rangeLong = py("$BEFORE($RANGE)(\\.?)[\\s\\u00A0\\u202F]?–[\\s\\u00A0\\u202F]?($RANGE)")
    private val rangeShort = py("$BEFORE($RANGE)(\\.?)-($RANGE)")
    private val web = py("\\b[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+\\b|\\b(?:https?://)?(?:www\\.)?[\\w-]+(?:\\.[\\w-]+)*\\.(?:no|com|org|net|se|dk|eu|io|ai|info)\\b(?:/[\\w\\-./?=&]*)?")
    private val short by lazy { t.SHORT.map { py("(?<![\\w.])(?i:${it.pattern})" + if (it.closes) "(?=(\\s+$UP)|)" else "()") to it } }
    private val saint = py("(?<![\\w.])St\\.(?=\\s$UP)")
    private val isoDate = py("\\b(\\d{4})-(\\d{1,2})-(\\d{1,2})\\b")
    private val fullDate = py("\\b(\\d{1,2})([./-])(\\d{1,2})\\2(\\d{4})\\b")
    private val monthDate = py("\\b(\\d{1,2})\\.?\\s?(?:((?i:${t.MONTHS.joinToString("|")}))\\b|((?i:${t.MONTH_SHORT.keys.sortedByDescending { it.length }.joinToString("|")}))\\.)")
    private val shortDate = py("\\b([Dd]en)\\s(\\d{1,2})\\.(\\d{1,2})\\b\\.?(?!\\d)")
    private val theDay = py("\\b([Dd]en)\\s(\\d{1,2})\\.(?!\\d)")
    private val season = py("\\b(\\d{4})/(\\d{2}|\\d{4})\\b")
    private val minus = py("(?<![\\w,.])-(?=\\d)")
    private val oClock = py("\\b((?i:klokka|klokken))\\s?(\\d{1,2})(?:[.:](\\d{2}))?(?!\\d|[.,:]\\d)")
    private const val SCALE = "(?:mill|mrd)$NO_LETTER$DOT|(?:millioner|milliarder|million|milliard)$NO_LETTER"
    private const val KR = "(?i:kr)$NO_LETTER$DOT"
    private val moneyBefore = py("(?<!\\w)($KR|NOK|EUR|USD|GBP|SEK|DKK|€|\\$|£)\\s?$AMOUNT(?:\\s?($SCALE))?")
    private val moneyAfter = py("$AMOUNT(?:\\s?($SCALE))?\\s?($KR|(?:kroner|krone|NOK|EUR|USD|GBP|SEK|DKK|euro|dollar|pund)\\b|€|\\$|£)")
    private val percent = py("$BEFORE$AMOUNT\\s?([%‰])")
    private val measure = py("$BEFORE$AMOUNT\\s?(${t.MEASURES.keys.sortedByDescending { it.length }.joinToString("|")})(?![\\wæøå²³-])(?:\\.(?=\\s+[a-zæøå\\d]))?")
    private val per = py("\\b(kroner|krone|øre|euro|dollar|cent|kilometer|meter|liter|kilo)/(${t.PER.keys.sortedByDescending { it.length }.joinToString("|")})(?![\\wæøå²])\\.?")
    private val time = py("\\b(\\d{1,2})[.:](\\d{2})\\b(?![.,:]\\d)")
    private val ordinalWord = py("\\b(\\d{1,3})\\.(?=\\s+[a-zæøå])")
    private val decade = py("\\b(\\d{2}|\\d{4})-(tallets|tallet|årenes|årene)\\b")
    private val amountScale = py("($WHOLE)(?:,(\\d+))?\\s?($SCALE)")
    private val half = py("(?<=\\d)\\s?([½¼¾])")
    private val fraction = py("\\b(\\d)/(\\d)\\b")
    private val times = py("(?<=\\d)\\s?[x×]\\s?(?=\\d)")
    private val comma = py("\\b($WHOLE),(\\d+)\\b")
    private val points = py("\\b\\d+(?:\\.\\d+)+\\b")
    private val thousands = py("\\d{1,3}(?:\\.\\d{3})+")
    private val phone = py("(?<![\\d.,])(?:(\\d{3}) (\\d{2}) (\\d{3})|(\\d{8}))(?!\\d|[.,]\\d)")
    private val phoneWord = py("\\b(?i:telefon\\w*|mobil\\w*|tlf|ring|sms|nummer|nr)\\b(?:$NOT_WORD+\\w+){0,2}$NOT_WORD*$")
    private val loneLetter = py("(?<!\\w)($LETTER)(?=\\d)|(?<=\\d)($LETTER)(?!\\w)")
    private val glued = py("(?<=$LETTER)(?=\\d)|(?<=\\d)(?=$LETTER)")
    private val number = py("\\b\\d{1,3}(?:[ .]\\d{3})+\\b|\\b\\d+\\b")
    private val lastWord = py("($LETTER+)$NOT_WORD*$")
    private val sentenceStart = Regex("[.!?:;(\"]\\s*$")
    private val lowercaseNext = Regex("\\s+[a-zæøå]")
    private val nextWord = py("\\s+($LETTER+)")
    private val crowns = py("(?<![\\w.])(?i:kr)\\b$DOT")
    private val pieces = py("(?<![\\w.])stk\\b$DOT")
    private val bareScale = py("(?<![\\w.])(?:mill\\b|mrd\\b)$DOT")
    private val code = py("\\b(${t.CODES.keys.joinToString("|")})\\b")
    private val capitals = py("\\b($UP{2,5})(?:'?(s))?\\b")
    private val mixedCapitals = py("\\b($UP[a-zæøå]$UP)\\b")

    private fun range(m: MatchResult): String {
        val (a, dot, b) = m.destructured
        fun value(s: String) = (if (Regex("[0-9]{1,3}(?:[ .][0-9]{3})+").matches(s)) s.filter { it in '0'..'9' } else s.replace(':', '.')).toDouble()
        return a + dot + (if (value(a) < value(b)) " til " else " ") + b
    }

    private fun address(s: String): String {
        var a = s.removePrefix("https://").removePrefix("http://")
        val www = a.startsWith("www.")
        if (www) a = a.substring(4)
        a = a.replace(".", " punktum ").replace("@", " krøllalfa ").replace("/", " skråstrek ").replace("-", " bindestrek ").replace("_", " understrek ")
        return (if (www) "dobbelt-ve dobbelt-ve dobbelt-ve punktum " else "") + a
    }

    /** Whether the number at [m] is a year and not a count (tusen fem hundre personer). */
    private fun isYear(s: String, m: MatchResult): Boolean {
        val before = s.substring(0, m.range.first)
        if (lastWord.find(before)?.let { it.groupValues[1].lowercase() in t.YEAR_CONTEXT } == true) return true
        return before.isBlank() || sentenceStart.containsMatchIn(before) || !startsHere(lowercaseNext, s, m.range.last + 1)
    }

    private fun startsHere(re: Regex, s: String, at: Int) = re.find(s, at)?.range?.first == at

    private fun plain(s: String, m: MatchResult): String {
        val n = m.value
        if (n.length > 1 && n[0] == '0') return digits(n.filter { it in '0'..'9' })
        if (n.length == 4 && n.toIntOrNull() in 1100..1999 && isYear(s, m)) return year(n.toInt())
        val next = nextWord.find(s, m.range.last + 1)?.takeIf { it.range.first == m.range.last + 1 }?.groupValues?.get(1)
        return whole(n, if (next?.lowercase() in t.NEUTER) "ett" else "én")
    }

    private fun group(s: String) = if (s.length > 1 && s[0] == '0') digits(s) else whole(s, "en")

    private fun phone(s: String, m: MatchResult): String {
        val groups = m.groupValues.drop(1).filter { it.isNotEmpty() }
        if (groups.size > 1) return groups.joinToString(" ") { group(it) }
        if (!phoneWord.containsMatchIn(s.substring(0, m.range.first))) return m.value
        return groups[0].chunked(2).joinToString(" ") { group(it) }
    }

    private fun shortForm(s: String, m: MatchResult, short: NorwegianTables.Short): String {
        val v = m.value
        if ('.' !in v && v.length > 2 && v.any { it.isUpperCase() } && v.none { it.isLowerCase() }) return v // PGA, MVA
        val words = if (v[0].isUpperCase()) short.words.replaceFirstChar { it.uppercase() } else short.words
        return words + (if (short.closes && m.groupValues[1].isNotEmpty()) "." else "") + if (s.getOrNull(m.range.last + 1)?.isLetterOrDigit() == true) " " else ""
    }

    fun normalize(text: String): String {
        var s = CanoraFrontend.nfc(text).replace('\u2212', '-')
        s = wholeCrowns.replace(s, "")
        s = rangeLong.replace(s) { range(it) }
        s = CanoraFrontend.unifyMarks(s)
        s = web.replace(s) { address(it.value) }
        for ((re, form) in short) { val now = s; s = re.replace(now) { shortForm(now, it, form) } }
        s = saint.replace(s, "Sankt")
        s = isoDate.replace(s) { m -> date(m.groupValues[3], m.groupValues[2].toInt(), m.groupValues[1]) ?: m.value }
        s = fullDate.replace(s) { m -> date(m.groupValues[1], m.groupValues[3].toInt(), m.groupValues[4]) ?: m.value }
        s = monthDate.replace(s) { m ->
            val (day, month, abbreviated) = m.destructured
            date(day, if (month.isNotEmpty()) t.MONTHS.indexOf(month.lowercase()) + 1 else t.MONTH_SHORT.getValue(abbreviated.lowercase())) ?: m.value
        }
        s = shortDate.replace(s) { m -> date(m.groupValues[2], m.groupValues[3].toInt())?.let { m.groupValues[1] + " " + it } ?: m.value }
        s = theDay.replace(s) { m -> m.groupValues[1] + " " + ordinalOrDigits(m.groupValues[2]) }
        s = season.replace(s) { m -> m.groupValues[1] + " til " + m.groupValues[2] }
        s = rangeShort.replace(s) { range(it) }
        s = minus.replace(s, "minus ")
        s = oClock.replace(s) { m -> timeOf(m.groupValues[2], m.groupValues[3])?.let { m.groupValues[1] + " " + it } ?: m.value }
        s = moneyBefore.replace(s) { m -> val (c, w, p, scale) = m.destructured; moneyWords(w, p, scale, c) }
        s = moneyAfter.replace(s) { m -> val (w, p, scale, c) = m.destructured; moneyWords(w, p, scale, c) }
        s = percent.replace(s) { m ->
            val (w, p, sign) = m.destructured
            (if (p.isNotEmpty()) decimal(w, p) else whole(w)) + if (sign == "%") " prosent" else " promille"
        }
        s = measure.replace(s) { m ->
            val (w, p, unit) = m.destructured
            val noun = t.MEASURES.getValue(unit)
            if (p.isNotEmpty()) decimal(w, p) + " " + noun.many else counted(w, noun)
        }
        s = per.replace(s) { m -> m.groupValues[1] + " per " + t.PER.getValue(m.groupValues[2]) }
        s = time.replace(s) { m -> timeOf(m.groupValues[1], m.groupValues[2]) ?: m.value }
        s = ordinalWord.replace(s) { m -> ordinalOrDigits(m.groupValues[1]) }
        s = decade.replace(s) { m ->
            val n = m.groupValues[1].toInt()
            (if (m.groupValues[1].length == 2) cardinal(n.toLong()) else if (n in 2010..2099) "tjue" + below100(n % 100) else year(n)) + m.groupValues[2]
        }
        s = amountScale.replace(s) { m -> scaled(m.groupValues[1], m.groupValues[2], m.groupValues[3]) }
        s = half.replace(s) { m -> " og" + t.SIGNS.getValue(m.groupValues[1]).trimEnd() }
        s = fraction.replace(s) { m -> t.FRACTIONS[m.value] ?: m.value }
        s = times.replace(s, " ganger ")
        s = comma.replace(s) { m -> decimal(m.groupValues[1], m.groupValues[2]) }
        s = points.replace(s) { m -> if (thousands.matches(m.value)) m.value else m.value.split('.').joinToString(" punkt ") { group(it) } }
        run { val now = s; s = phone.replace(now) { phone(now, it) } }
        s = loneLetter.replace(s) { m -> " " + (t.LETTERS[m.value.lowercase()] ?: m.value) + " " }
        s = glued.replace(s, " ")
        run { val now = s; s = number.replace(now) { plain(now, it) } }
        s = crowns.replace(s, "kroner")
        s = pieces.replace(s, "stykk")
        s = bareScale.replace(s) { m -> if (m.value.startsWith("mill")) "millioner" else "milliarder" }
        for ((sign, words) in t.SIGNS) s = s.replace(sign, words)
        s = code.replace(s) { t.CODES.getValue(it.value) }
        s = capitals.replace(s) { m ->
            val (word, genitive) = m.destructured
            (t.NAMES[word] ?: if (word.length >= 4 && speakable(word)) word.lowercase() else spell(word)) + genitive
        }
        s = mixedCapitals.replace(s) { spell(it.value) }
        return CanoraFrontend.keepEnd(text, CanoraFrontend.cleanSpaces(s.replace('/', ' ')))
    }

    private fun ordinalOrDigits(n: String) = if (n.toInt() == 0) "nullte" else ordinal(n.toInt())

    private fun timeOf(h: String, m: String): String? {
        val minutes = m.ifEmpty { "0" }.toInt()
        return if (h.toInt() <= 24 && minutes < 60) clock(h.toInt(), minutes) else null
    }

    private fun moneyWords(whole: String, part: String, scale: String, currency: String): String {
        val m = t.MONEY.getValue(t.MONEY_KEYS.getValue(currency.lowercase().trimEnd('.')))
        return if (scale.isNotEmpty()) scaled(whole, part, scale) + " " + m.whole.many else money(whole, part, m)
    }
}
