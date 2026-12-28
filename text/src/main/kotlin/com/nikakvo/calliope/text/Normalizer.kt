// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

/**
 * Text normalization before phonemizing, per language. Only what espeak-ng (piper 1.9.0)
 * reads wrong is rewritten (checked case by case, see the phase 3a report): dates, times,
 * money, decimals, units, ordinals, Roman numerals, phone numbers and abbreviations.
 */
object Normalizer {
    fun normalize(text: String, family: String): String = normalize(MappedText.of(text), family).text

    /** [normalize] that keeps the map to the original text (word highlight). */
    fun normalize(text: MappedText, family: String): MappedText = when (family) {
        "bg" -> BgNormalizer.apply(text)
        "en" -> EnNormalizer.apply(text)
        else -> text
    }

    private val ROMAN_RE = Regex("^M{0,3}(CM|CD|D?C{0,3})(XC|XL|L?X{0,3})(IX|IV|V?I{0,3})$")

    /** Value of a Roman numeral, or null. */
    fun roman(s: String): Int? {
        if (s.isEmpty() || !ROMAN_RE.matches(s)) return null
        val v = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000)
        var total = 0
        for (i in s.indices) {
            val c = v.getValue(s[i])
            val n = if (i + 1 < s.length) v.getValue(s[i + 1]) else 0
            total += if (c < n) -c else c
        }
        return total
    }

    /** True when nothing but closing quotes / brackets and spaces follow [end] in [s]. */
    internal fun atEnd(s: CharSequence, end: Int): Boolean = (end until s.length).all { s[it].isWhitespace() || s[it] in "\"'\u201D\u201C\u00BB)]" }

    internal fun digitsOf(s: String) = s.filter { it.isDigit() }
}

/** Bulgarian rules. */
object BgNormalizer {
    private val months = arrayOf("януари", "февруари", "март", "април", "май", "юни", "юли", "август", "септември", "октомври", "ноември", "декември")
    private const val NB = "(?<![\\p{L}\\d])"   // no letter or digit before
    private const val NA = "(?![\\p{L}\\d])"    // no letter or digit after

    private fun num(s: String) = s.replace(" ", "").replace("\u00A0", "").toLong()

    private val phone = Regex("$NB(\\+\\d{1,3}|0\\d{1,4})((?:[ \\-/]\\d{2,4}){1,4})(?![\\d,])")
    private val date = Regex("$NB(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})(\\s*г\\.|\\s+година$NA)?")
    private val timeColon = Regex("$NB([01]?\\d|2[0-3]):([0-5]\\d)(\\s*ч\\.?)?$NA")
    private val timeDot = Regex("$NB([01]?\\d|2[0-3])\\.([0-5]\\d)\\s*ч\\.?$NA")
    private val yearRange = Regex("$NB(\\d{3,4})\\s*[-–]\\s*(\\d{3,4})\\s*г\\.")
    private val year = Regex("$NB(\\d{1,4})\\s*г\\.")
    private val decade = Regex("$NB(\\d{2,4}0)-те$NA")
    private val century = Regex("$NB(\\d{1,2}|[IVXLC]+)\\s*в\\.")
    private val romanCentury = Regex("$NB([IVXLC]+)\\s+(век|века|векове)$NA")
    private val ordinal = Regex("$NB(\\d+)-(вият|рият|тият|мият|ият|вия|рия|тия|мия|ия|ви|ри|ти|ми|и|вата|рата|тата|мата|ата|ва|ра|та|ма|а|вото|рото|тото|мото|ото|во|ро|то|мо|о)$NA")
    private val money = Regex("$NB(\\d{1,3}(?:[ \\u00A0]\\d{3})+|\\d+)(?:,(\\d{1,2}))?\\s*(лв\\.?|лева|лев|евро|€|\\$|долара)(?![\\p{L}])")
    private val moneyBefore = Regex("(€|\\$)\\s*(\\d+)(?:,(\\d{1,2}))?$NA")
    private val percent = Regex("$NB(\\d+(?:,\\d+)?)\\s*%")
    private val unit = Regex("$NB(\\d+(?:,\\d+)?)\\s*(км/ч|км|кг|см|мм|мг|мл|м|ч|мин|сек|°C|°С|°)(\\.)?(?![\\p{L}])")
    private val fraction = Regex("$NB(1/2|1/3|2/3|1/4|3/4)(?![\\d/])")
    private val range = Regex("(?<![\\p{L}\\d,.])(\\d+)-(\\d+)(?![\\d,.]?\\d)")
    private val decimal = Regex("(?<![\\d,])(\\d+),(\\d+)(?![\\d,])")
    private val negative = Regex("(?<![\\p{L}\\d])[-\u2212](\\d)")
    private val romanFem = Regex("(?iu)$NB(глава|част|книга|песен|година|сура)\\s+([IVXLCDM]+)$NA")
    private val romanMasc = Regex("(?iu)$NB(том|раздел|клас|конгрес|пленум|параграф)\\s+([IVXLCDM]+)$NA")
    private val romanName = Regex("$NB(\\p{Lu}\\p{Ll}+)\\s+([IVXLCDM]{2,}|I)$NA")

    private val units = mapOf(
        "км/ч" to ("километър в час" to "километра в час"), "км" to ("километър" to "километра"),
        "кг" to ("килограм" to "килограма"), "см" to ("сантиметър" to "сантиметра"), "мм" to ("милиметър" to "милиметра"),
        "мг" to ("милиграм" to "милиграма"), "мл" to ("милилитър" to "милилитра"), "м" to ("метър" to "метра"),
        "ч" to ("час" to "часа"), "мин" to ("минута" to "минути"), "сек" to ("секунда" to "секунди"),
        "°C" to ("градус по Целзий" to "градуса по Целзий"), "°С" to ("градус по Целзий" to "градуса по Целзий"),
        "°" to ("градус" to "градуса"),
    )

    // Abbreviation -> words (checked one by one against espeak-ng; ул., бул., гр., стр. are read right)
    private val abbreviations = listOf(
        "т\\.\\s?е\\." to "тоест", "т\\.\\s?нар\\." to "така наречения", "т\\.\\s?н\\." to "така нататък",
        "сл\\.\\s?Хр\\." to "след Христа", "пр\\.\\s?Хр\\." to "преди Христа",
        "др\\." to "други", "напр\\." to "например", "вж\\." to "виж", "проф\\." to "професор",
        "доц\\." to "доцент", "акад\\." to "академик", "инж\\." to "инженер", "д-р" to "доктор",
        "млн\\." to "милиона", "млрд\\." to "милиарда", "хил\\." to "хиляди", "кв\\." to "квартал",
    ).map { (re, w) -> Regex("(?<![\\p{L}])(?iu:${re.take(1)})${re.drop(1)}(?![\\p{L}])") to w }
    private val village = Regex("(?<![\\p{L}])с\\.\\s+(?=\\p{Lu})")

    /** Librera splits "07.12.2026" after the month: "Днес е 07.12." -> "седми декември". */
    private val dayMonthAtEnd = Regex("$NB(\\d{1,2})\\.(\\d{1,2})\\.\\s*$")

    fun apply(input: String): String = apply(MappedText.of(input)).text

    fun apply(input: MappedText): MappedText {
        var s = input
        s = numbers(s)
        for ((re, words) in abbreviations) {
            s = re.replaceMapped(s) { m ->
                val w = if (m.value.first().isUpperCase()) words.replaceFirstChar { it.uppercase() } else words
                w + if (Normalizer.atEnd(s, m.range.last + 1) && m.value.endsWith(".")) "." else ""
            }
        }
        s = village.replaceMapped(s, "село ")
        return s
    }

    private fun numbers(input: MappedText): MappedText {
        var s = input
        s = phone.replaceMapped(s) { m ->
            if (Normalizer.digitsOf(m.value).length < 8) m.value
            else (if (m.value.startsWith("+")) "плюс " else "") + m.value.removePrefix("+").split(Regex("[ \\-/]")).filter { it.isNotEmpty() }
                .joinToString(", ") { g -> g.map { BgNumbers.digit(it) }.joinToString(" ") }
        }
        s = date.replaceMapped(s) { m ->
            val d = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt(); val y = m.groupValues[3].toLong()
            if (d !in 1..31 || mo !in 1..12) m.value
            else "${BgNumbers.ordinal(d.toLong(), Gender.M)} ${months[mo - 1]} ${BgNumbers.ordinal(y, Gender.F)} година" +
                if (m.groupValues[4].isNotEmpty() && Normalizer.atEnd(s, m.range.last + 1)) "." else ""
        }
        s = dayMonthAtEnd.replaceMapped(s) { m ->
            val d = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt()
            if (d !in 1..31 || mo !in 1..12) m.value else "${BgNumbers.ordinal(d.toLong(), Gender.M)} ${months[mo - 1]}"
        }
        s = timeColon.replaceMapped(s) { m ->
            val h = m.groupValues[1].toInt(); val min = m.groupValues[2].toInt()
            val hours = if (m.groupValues[3].isNotBlank()) " " + (if (h == 1) "час" else "часа") else ""
            (if (min == 0) "$h" else "$h и ${if (min < 10) "нула $min" else "$min"}") + hours +
                if (m.groupValues[3].endsWith(".") && Normalizer.atEnd(s, m.range.last + 1)) "." else ""
        }
        s = timeDot.replaceMapped(s) { m ->
            val h = m.groupValues[1].toInt(); val min = m.groupValues[2].toInt()
            (if (min == 0) "$h" else "$h и ${if (min < 10) "нула $min" else "$min"}") + (if (h == 1) " час" else " часа") +
                if (m.value.endsWith(".") && Normalizer.atEnd(s, m.range.last + 1)) "." else ""
        }
        s = yearRange.replaceMapped(s) { m ->
            "${BgNumbers.ordinal(m.groupValues[1].toLong(), Gender.F)} – ${BgNumbers.ordinal(m.groupValues[2].toLong(), Gender.F)} година" +
                if (Normalizer.atEnd(s, m.range.last + 1)) "." else ""
        }
        s = year.replaceMapped(s) { m -> "${BgNumbers.ordinal(m.groupValues[1].toLong(), Gender.F)} година" + if (Normalizer.atEnd(s, m.range.last + 1)) "." else "" }
        s = decade.replaceMapped(s) { m -> BgNumbers.cardinal(m.groupValues[1].toLong()) + "те" }
        s = century.replaceMapped(s) { m ->
            val v = m.groupValues[1].toIntOrNull() ?: Normalizer.roman(m.groupValues[1])
            if (v == null) m.value else "${BgNumbers.ordinal(v.toLong(), Gender.M)} век" + if (Normalizer.atEnd(s, m.range.last + 1)) "." else ""
        }
        s = romanCentury.replaceMapped(s) { m -> Normalizer.roman(m.groupValues[1])?.let { "${BgNumbers.ordinal(it.toLong(), Gender.M)} ${m.groupValues[2]}" } ?: m.value }
        s = romanFem.replaceMapped(s) { m -> Normalizer.roman(m.groupValues[2])?.let { "${m.groupValues[1]} ${BgNumbers.ordinal(it.toLong(), Gender.F)}" } ?: m.value }
        s = romanMasc.replaceMapped(s) { m -> Normalizer.roman(m.groupValues[2])?.let { "${m.groupValues[1]} ${BgNumbers.ordinal(it.toLong(), Gender.M)}" } ?: m.value }
        s = romanName.replaceMapped(s) { m -> Normalizer.roman(m.groupValues[2])?.let { "${m.groupValues[1]} ${BgNumbers.ordinal(it.toLong(), Gender.M)}" } ?: m.value }
        s = ordinal.replaceMapped(s) { m ->
            val n = m.groupValues[1].toLong()
            when (val suf = m.groupValues[2]) {
                "вият", "рият", "тият", "мият", "ият" -> BgNumbers.ordinalDefinite(n, Gender.M, full = true)
                "вия", "рия", "тия", "мия", "ия" -> BgNumbers.ordinalDefinite(n, Gender.M)
                "вата", "рата", "тата", "мата", "ата" -> BgNumbers.ordinalDefinite(n, Gender.F)
                "вото", "рото", "тото", "мото", "ото" -> BgNumbers.ordinalDefinite(n, Gender.N)
                "ви", "ри", "ти", "ми", "и" -> BgNumbers.ordinal(n, Gender.M)
                "ва", "ра", "та", "ма", "а" -> BgNumbers.ordinal(n, Gender.F)
                else -> if (suf.endsWith("о")) BgNumbers.ordinal(n, Gender.N) else m.value
            }
        }
        s = money.replaceMapped(s) { m -> money(num(m.groupValues[1]), m.groupValues[2], m.groupValues[3]) + if (m.groupValues[3].endsWith(".") && Normalizer.atEnd(s, m.range.last + 1)) "." else "" }
        s = moneyBefore.replaceMapped(s) { m -> money(m.groupValues[2].toLong(), m.groupValues[3], m.groupValues[1]) }
        s = percent.replaceMapped(s) { m -> "${m.groupValues[1]} " + if (m.groupValues[1] == "1") "процент" else "процента" }
        s = unit.replaceMapped(s) { m ->
            val (one, many) = units.getValue(m.groupValues[2])
            "${m.groupValues[1]} " + (if (m.groupValues[1] == "1") one else many) + if (m.groupValues[3].isNotEmpty() && Normalizer.atEnd(s, m.range.last + 1)) "." else ""
        }
        s = fraction.replaceMapped(s) { m ->
            when (m.value) { "1/2" -> "половина"; "1/3" -> "една трета"; "2/3" -> "две трети"; "1/4" -> "една четвърт"; else -> "три четвърти" }
        }
        s = range.replaceMapped(s) { m -> "${m.groupValues[1]} до ${m.groupValues[2]}" }
        s = decimal.replaceMapped(s) { m ->
            val frac = m.groupValues[2]
            "${m.groupValues[1]} цяло и " + if (frac.startsWith("0")) frac.map { BgNumbers.digit(it) }.joinToString(" ") else frac
        }
        s = negative.replaceMapped(s) { m -> "минус ${m.groupValues[1]}" }
        return s
    }

    private fun money(units: Long, cents: String, cur: String): String {
        val c = cents.takeIf { it.isNotEmpty() }?.padEnd(2, '0')?.toInt() ?: 0
        val (g, one, many, cg, cOne, cMany) = when {
            cur.startsWith("лв") || cur.startsWith("лев") -> Cur(Gender.M, "лев", "лева", Gender.F, "стотинка", "стотинки")
            cur == "$" || cur == "долара" -> Cur(Gender.M, "долар", "долара", Gender.M, "цент", "цента")
            else -> Cur(Gender.N, "евро", "евро", Gender.M, "цент", "цента")
        }
        val main = "${BgNumbers.cardinal(units, g)} ${if (units == 1L) one else many}"
        return if (c == 0) main else "$main и ${BgNumbers.cardinal(c.toLong(), cg)} ${if (c == 1) cOne else cMany}"
    }

    private data class Cur(val g: Gender, val one: String, val many: String, val cg: Gender, val cOne: String, val cMany: String)
}

/** English rules. */
object EnNormalizer {
    private const val NB = "(?<![\\p{L}\\d])"
    private const val NA = "(?![\\p{L}\\d])"
    private val ones = arrayOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
        "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
    private val tensW = arrayOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    private val ordinalsW = mapOf(1 to "first", 2 to "second", 3 to "third", 5 to "fifth", 8 to "eighth", 9 to "ninth", 12 to "twelfth")

    fun words(n: Int): String = when {
        n < 20 -> ones[n]
        n < 100 -> tensW[n / 10] + if (n % 10 != 0) "-" + ones[n % 10] else ""
        n < 1000 -> ones[n / 100] + " hundred" + if (n % 100 != 0) " " + words(n % 100) else ""
        else -> words(n / 1000) + " thousand" + if (n % 1000 != 0) " " + words(n % 1000) else ""
    }

    private val plainNumber = Regex("(?<![\\p{L}\\d.,])(\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.(\\d+))?$NA")

    /** Numbers [apply] leaves to espeak-ng, as words: for English read by a voice of another language. */
    fun spellNumbers(input: MappedText): MappedText = plainNumber.replaceMapped(input) { m ->
        val d = m.groupValues[1].replace(",", "")
        val whole = if (d.length > 9 || d.length > 1 && d[0] == '0') d.map { ones[it - '0'] }.joinToString(" ") else {
            val n = d.toInt()
            listOfNotNull(
                if (n >= 1_000_000) words(n / 1_000_000) + " million" else null,
                if (n % 1_000_000 != 0 || n == 0) words(n % 1_000_000) else null,
            ).joinToString(" ")
        }
        whole + m.groupValues[2].takeIf { it.isNotEmpty() }?.let { f -> " point " + f.map { ones[it - '0'] }.joinToString(" ") }.orEmpty()
    }

    fun ordinalWord(n: Int): String {
        if (n % 100 in 1..19 || n % 10 == 0) {
            val last = n % 100
            val base = if (last == 0 && n >= 100) words(n) else words(n)
            ordinalsW[last]?.let { o -> return if (n < 20) o else words(n - last) + " " + o }
            return if (base.endsWith("y")) base.dropLast(1) + "ieth" else base + "th"
        }
        val head = words(n - n % 10)
        val o = ordinalsW[n % 10] ?: (ones[n % 10] + "th")
        return "$head-$o".replace(" -", " ")
    }

    /** "nineteen ninety-nine", "two thousand six", "twenty twenty-six", "nineteen hundred". */
    fun year(y: Int): String = when {
        y in 2000..2009 -> "two thousand" + if (y % 10 != 0) " " + ones[y % 10] else ""
        y % 100 == 0 -> words(y / 100) + " hundred"
        y % 100 < 10 -> words(y / 100) + " oh " + ones[y % 100]
        else -> words(y / 100) + " " + words(y % 100)
    }

    private val phone = Regex("$NB(\\+?\\d{1,3}[ \\-.])?\\(?(\\d{3})\\)?[ \\-.](\\d{3})[ \\-.](\\d{4})$NA")
    private val date = Regex("$NB(\\d{1,2})[/.](\\d{1,2})[/.](\\d{4})$NA")
    private val money = Regex("([$€£])\\s?(\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.(\\d{2}))?$NA")
    private val decade = Regex("$NB(1[1-9]|20)(\\d)0s$NA")
    private val shortDecade = Regex("(?<![\\p{L}\\d])['\u2019]([2-9])0s$NA")
    private val yearCtx = Regex("(?i)(\\b(?:in|since|from|by|until|till|of|year|early|late|mid|around|circa|c\\.)\\s+)(1[1-9]\\d\\d|20\\d\\d)$NA(?![,.]\\d)")
    private val romanCtx = Regex("$NB(Chapter|Part|Book|Volume|Vol\\.|Act|Scene|War|Section|Article|Phase|Episode|Season|Psalm|Canto)\\s+([IVXLCDM]+)$NA")
    private val romanName = Regex("$NB(\\p{Lu}\\p{Ll}+)\\s+([IVXLCDM]{2,})$NA")
    private val unit = Regex("$NB(\\d+(?:\\.\\d+)?)\\s*(km/h|kph|mph|km|kg|cm|mm|mg|ml|lbs|lb|oz|°C|°F)$NA")
    private val fraction = Regex("$NB(1/2|1/3|2/3|1/4|3/4)(?![\\d/])")
    private val range = Regex("(?<![\\p{L}\\d,.])(\\d+)-(\\d+)(?![\\d,.]?\\d)")
    private val units = mapOf(
        "km/h" to ("kilometer per hour" to "kilometers per hour"), "kph" to ("kilometer per hour" to "kilometers per hour"),
        "mph" to ("mile per hour" to "miles per hour"), "km" to ("kilometer" to "kilometers"), "kg" to ("kilogram" to "kilograms"),
        "cm" to ("centimeter" to "centimeters"), "mm" to ("millimeter" to "millimeters"), "mg" to ("milligram" to "milligrams"),
        "ml" to ("milliliter" to "milliliters"), "lbs" to ("pound" to "pounds"), "lb" to ("pound" to "pounds"),
        "oz" to ("ounce" to "ounces"), "°C" to ("degree Celsius" to "degrees Celsius"), "°F" to ("degree Fahrenheit" to "degrees Fahrenheit"),
    )
    private val abbreviations = listOf(
        Regex("(?<![\\p{L}])i\\.\\s?e\\.") to "that is",
        Regex("(?<![\\p{L}])vs\\.") to "versus",
        Regex("(?<![\\p{L}])Fig\\.(?=\\s*\\d)") to "figure",
        Regex("(?<![\\p{L}])No\\.(?=\\s*\\d)") to "number",
        Regex("(?<![\\p{L}])pp\\.(?=\\s*\\d)") to "pages",
        Regex("(?<![\\p{L}])p\\.(?=\\s*\\d)") to "page",
        Regex("(?<![\\p{L}])approx\\.") to "approximately",
    )

    fun apply(input: String): String = apply(MappedText.of(input)).text

    fun apply(input: MappedText): MappedText {
        var s = input
        s = phone.replaceMapped(s) { m ->
            listOf(m.groupValues[1].trim(' ', '-', '.'), m.groupValues[2], m.groupValues[3], m.groupValues[4]).filter { it.isNotEmpty() }
                .joinToString(", ") { g -> (if (g.startsWith("+")) "plus " else "") + g.removePrefix("+").map { ones[it - '0'] }.joinToString(" ") }
        }
        s = date.replaceMapped(s) { m ->
            val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt()
            if (a !in 1..31 || b !in 1..31) m.value else "${words(a)} ${words(b)}, ${year(m.groupValues[3].toInt())}"
        }
        s = money.replaceMapped(s) { m ->
            val n = m.groupValues[2].replace(",", "").toLong()
            val c = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt() ?: 0
            val (one, many, cOne, cMany) = when (m.groupValues[1]) {
                "$" -> listOf("dollar", "dollars", "cent", "cents")
                "€" -> listOf("euro", "euros", "cent", "cents")
                else -> listOf("pound", "pounds", "penny", "pence")
            }
            "$n ${if (n == 1L) one else many}" + if (c > 0) " and $c ${if (c == 1) cOne else cMany}" else ""
        }
        s = decade.replaceMapped(s) { m ->
            val y = year((m.groupValues[1] + m.groupValues[2] + "0").toInt())
            if (y.endsWith("y")) y.dropLast(1) + "ies" else y + "s"
        }
        s = shortDecade.replaceMapped(s) { m -> tensW[m.groupValues[1].toInt()].dropLast(1) + "ies" }
        s = yearCtx.replaceMapped(s) { m -> m.groupValues[1] + year(m.groupValues[2].toInt()) }
        s = romanCtx.replaceMapped(s) { m -> Normalizer.roman(m.groupValues[2])?.let { "${m.groupValues[1]} ${words(it)}" } ?: m.value }
        s = romanName.replaceMapped(s) { m -> Normalizer.roman(m.groupValues[2])?.let { "${m.groupValues[1]} the ${ordinalWord(it)}" } ?: m.value }
        s = unit.replaceMapped(s) { m ->
            val (one, many) = units.getValue(m.groupValues[2])
            "${m.groupValues[1]} " + if (m.groupValues[1] == "1") one else many
        }
        s = fraction.replaceMapped(s) { m ->
            when (m.value) { "1/2" -> "one half"; "1/3" -> "one third"; "2/3" -> "two thirds"; "1/4" -> "one quarter"; else -> "three quarters" }
        }
        s = range.replaceMapped(s) { m -> "${m.groupValues[1]} to ${m.groupValues[2]}" }
        for ((re, w) in abbreviations) s = re.replaceMapped(s) { m -> w + if (Normalizer.atEnd(s, m.range.last + 1)) "." else "" }
        return s
    }
}
