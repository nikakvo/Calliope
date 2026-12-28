// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Written Russian in words, ported from https://github.com/yilbegan/tiny-voca-ru (Apache License 2.0).
package com.nikakvo.calliope.text

/** A noun that agrees with numbers: gender (p = plural only) and its forms, "+" before the stressed vowel. */
internal class RussianNoun(val gender: Char, val animate: Boolean, val one: List<String>, val many: List<String>, val few: String) {
    fun plain() = RussianNoun(gender, animate, one.map(::plainWord), many.map(::plainWord), plainWord(few))
}

private fun plainWord(s: String) = s.replace("+", "").lowercase()

/** Numbers, dates, times, units, abbreviations and Latin words as Russian words in the right case. */
internal object RussianNormalizer {
    private const val L = "а-яёА-ЯЁ"
    private const val U = "А-ЯЁ"
    private const val W = "\\p{L}\\p{N}_"
    private const val NUM = "[0-9]+(?:,[0-9]+)?"
    private const val VOWELS = RussianText.VOWELS
    private val T = RussianTables
    private val stressed get() = T.nouns
    private val nouns = T.nouns.mapValues { it.value.plain() }
    private val lemmaOf = HashMap<String, String>().apply { for ((lemma, n) in nouns) for (f in n.one + n.many) putIfAbsent(f, lemma) }

    private fun mark(s: String) = s.split(' ').joinToString(" ") { T.numeralStress[it] ?: it }
    private fun cardinal(n: Long, case: Int = 0, gender: Char = 'm', animate: Boolean = false, plural: Boolean = false) =
        mark(RussianNumbers.cardinal(n, case, gender, animate, plural))
    private fun ordinal(n: Long, case: Int = 0, gender: Char = 'm', plural: Boolean = false, animate: Boolean = false) =
        mark(RussianNumbers.ordinal(n, case, gender, plural, animate))

    /** A number in the text: whole, or with a decimal comma. */
    private class Num(val text: String) {
        val whole = ',' !in text && text.length <= 15
        val n = if (whole) text.toLong() else 0L
    }

    private inline fun Regex.sub(s: String, crossinline f: (MatchResult) -> String) = replace(s) { f(it) }
    private fun MatchResult.g(i: Int): String? = groups[i]?.value
    private val MatchResult.start get() = range.first
    private val MatchResult.end get() = range.last + 1
    private fun Regex.at(s: String, i: Int) = find(s, i)?.takeIf { it.range.first == i }

    private val sentenceEnd = Regex("^(?:\\s*$|\\s+[${U}A-Z\"(—])")
    private fun endsSentence(s: String, end: Int) = sentenceEnd.containsMatchIn(s.substring(end))

    private val wordBefore = Regex("(?:^|(?<=[\\s(\"]))(\\p{L}[$W+\\-]*)\\s+$")
    private val lettersBefore = Regex("([$L]+)\\s+$")
    private val next = Regex("\\s+([$L+]+)")

    private fun preposition(s: String, start: Int): String {
        var head = s.substring(0, start)
        while (true) {
            val m = wordBefore.find(head) ?: return ""
            val w = plainWord(m.groupValues[1])
            if (w != "минус" && w != "плюс") return if (w in T.prepositions) w else ""
            head = head.substring(0, m.start)
        }
    }

    private fun cases(preposition: String, own: Map<String, String> = emptyMap()): List<Int> =
        (own[preposition] ?: T.prepositions[preposition] ?: "0").map { it - '0' }

    private fun nextWord(s: String, end: Int) = next.at(s, end)?.let { plainWord(it.groupValues[1]) } ?: ""

    private fun restress(word: String, stressed: String): String {
        if ('+' in word || plainWord(stressed) != word.lowercase()) return word
        var i = 0
        return buildString { for (c in stressed) append(if (c == '+') c else word[i++]) }
    }

    private fun form(lemma: String, count: Num, case: Int, stress: Boolean = false): String {
        val x = (if (stress) stressed else nouns).getValue(lemma)
        if (!count.whole) return if (x.gender == 'p') x.many[1] else x.one[1]
        val n = count.n
        val one = RussianNumbers.endsInOne(n)
        val direct = case == 0 || case == 3
        return when {
            n > 0 && n % 1000 == 0L -> x.many[1]
            x.gender == 'p' -> if (one || !direct) x.many[case] else x.many[1]
            !direct -> if (one) x.one[case] else x.many[case]
            one -> x.one[case]
            RussianNumbers.endsInFew(n) -> if (case == 3 && x.animate && n < 5) x.many[1] else x.few
            else -> x.many[1]
        }
    }

    private fun say(v: Num, lemma: String?, case: Int): String {
        if (!v.whole) return if (',' in v.text) mark(RussianNumbers.decimal(v.text.substringBefore(','), v.text.substringAfter(','), case)) else RussianNumbers.digits(v.text)
        val x = lemma?.let { nouns.getValue(it) } ?: return cardinal(v.n, case)
        return if (x.gender == 'p') cardinal(v.n, case, 'm', x.animate, plural = true) else cardinal(v.n, case, x.gender, x.animate)
    }

    private fun amount(v: Num, lemma: String?, case: Int, scale: String? = null): String = when {
        scale != null -> "${say(v, scale, case)} ${form(scale, v, case, true)}" + if (lemma != null) " " + stressed.getValue(lemma).many[1] else ""
        lemma == null -> say(v, null, case)
        else -> "${say(v, lemma, case)} ${form(lemma, v, case, true)}"
    }

    private val phoneLong = Regex("(?<![0-9+])(?:\\+[0-9]{1,3}|8)[\\s-]?\\(?[0-9]{3}\\)?[\\s-]?[0-9]{3}[\\s-]?[0-9]{2}[\\s-]?[0-9]{2}(?![0-9])")
    private val phoneRow = Regex("(?<![0-9+])(?:\\+7|8)[0-9]{10}(?![0-9])")
    private val phoneShort = Regex("(?<![0-9.,:-])[0-9]{3}-[0-9]{2}-[0-9]{2}(?![0-9-])")
    private val digitRow = Regex("[0-9]+")

    private fun phones(s: String): String {
        fun read(m: MatchResult): String {
            var g = digitRow.findAll(m.value).map { it.value }.toList()
            if (g.size == 1) g[0].let { d -> d.length.let { n -> g = listOf(d.dropLast(10), d.substring(n - 10, n - 7), d.substring(n - 7, n - 4), d.substring(n - 4, n - 2), d.takeLast(2)) } }
            val words = ArrayList<String>()
            if (m.value[0] == '+') words += "плюс"
            for (x in g) {
                val rest = x.trimStart('0')
                repeat(x.length - rest.length) { words += "ноль" }
                if (rest.isNotEmpty()) words += cardinal(rest.toLong())
            }
            return words.joinToString(" ")
        }
        return phoneShort.sub(phoneRow.sub(phoneLong.sub(s, ::read), ::read), ::read)
    }

    private val year = "([0-9]{4})(?![0-9])(?:\\s*(г\\.|года(?![$W])))?"
    private val months = T.months.joinToString("|")
    private val dateDots = Regex("(?<![0-9.])([0-9]{1,2})\\.([0-9]{1,2})\\.$year")
    private val dateIso = Regex("(?<![0-9-])([0-9]{4})-([0-9]{2})-([0-9]{2})(?![0-9-])")
    private val dateFrom = Regex("(?<![$W])([сС]о?|[оО]т)\\s+([0-9]{1,2})(?=\\s+(?:по|до)\\s+[0-9]{1,2}(?:-[а-я]+)?\\s+(?:$months)(?![$W]))")
    private val dateWritten = Regex(
        "(?<![0-9,.])([0-9]{1,2})(?:-(го|е|ое|ого|му|ому|м|ом))?(?:\\s?[-–—]\\s?([0-9]{1,2})(?:-[а-я]+)?)?\\s+($months)(?![$W])(?:\\s+$year)?",
    )
    private val monthYear = Regex("(?<![$W])(${T.monthAny})\\s+$year")

    private fun dayCase(s: String, start: Int, ending: String? = null): Int {
        val p = preposition(s, start)
        if (p.isEmpty() && lettersBefore.find(s.substring(0, start))?.groupValues?.get(1)?.lowercase() in T.today) return 0
        val cases = if (p.isEmpty()) listOf(1) else cases(p, T.datePrepositions)
        val readings = T.ordinalEndings[ending].orEmpty().split(' ').filter { it.length == 2 && it[1] in "mn" }.map { it[0] - '0' }
        return cases.firstOrNull { it in readings } ?: readings.firstOrNull() ?: cases[0]
    }

    private fun yearWords(s: String, y: String?, g: String?, end: Int) =
        if (y == null) "" else " ${ordinal(y.toLong(), 1)} года" + if (g == "г." && endsSentence(s, end)) "." else ""

    private fun dates(text: String): String {
        fun numeric(src: String, m: MatchResult, d: Long, mo: Int, y: String, g: String?) =
            if (d !in 1..31 || mo !in 1..12) m.value else "${ordinal(d, dayCase(src, m.start), 'n')} ${T.months[mo - 1]}${yearWords(src, y, g, m.end)}"
        var s = text.let { t -> dateDots.sub(t) { m -> numeric(t, m, m.groupValues[1].toLong(), m.groupValues[2].toInt(), m.groupValues[3], m.g(4)) } }
        s = s.let { t -> dateIso.sub(t) { m -> numeric(t, m, m.groupValues[3].toLong(), m.groupValues[2].toInt(), m.groupValues[1], null) } }
        s = dateFrom.sub(s) { m -> m.groupValues[2].toLong().let { d -> if (d in 1..31) "${m.groupValues[1]} ${ordinal(d, 1, 'n')}" else m.value } }
        s = s.let { t ->
            dateWritten.sub(t) { m ->
                val case = dayCase(t, m.start, m.g(2))
                listOfNotNull(m.g(1), m.g(3)).joinToString(" — ") { ordinal(it.toLong(), case, 'n') } + " ${m.groupValues[4]}${yearWords(t, m.g(5), m.g(6), m.end)}"
            }
        }
        return s.let { t -> monthYear.sub(t) { m -> m.groupValues[1] + yearWords(t, m.g(2), m.g(3), m.end) } }
    }

    private val time = Regex("(?<![0-9:.,])([0-9]{1,2}):([0-9]{2})(?::([0-9]{2}))?(?![0-9:])")

    private fun times(s: String) = time.sub(s) { m ->
        val h = Num(m.groupValues[1])
        val parts = listOfNotNull(m.g(2), m.g(3))
        if (h.n > 24 || parts.any { it.toInt() > 59 }) return@sub m.value
        val case = cases(preposition(s, m.start))[0]
        if (parts == listOf("00")) return@sub "${cardinal(h.n, case)} ${form("час", h, case, true)}"
        cardinal(h.n, case) + parts.joinToString("") { (if (it[0] == '0') " ноль " else " ") + cardinal(it.toLong(), if (case == 3) 0 else case, 'f') }
    }

    private val spaceGroups = Regex("(?<![0-9,.])[0-9]{1,3}(?: [0-9]{3})+(?![0-9,]|\\.[0-9])")
    private val dotGroups = Regex("(?<![0-9,.])[0-9]{1,3}(?:\\.[0-9]{3}){2,}(?![0-9,]|\\.[0-9])")
    private val version = Regex("(?<![0-9.])[0-9]+(?:\\.[0-9]+){2,}(?![0-9]|\\.[0-9])")
    private val dotDecimal = Regex("(?<![0-9,.])([0-9]+)\\.([0-9]+)(?![0-9]|\\.[0-9])")

    private fun groups(text: String): String {
        var s = spaceGroups.sub(text) { it.value.replace(" ", "") }
        s = dotGroups.sub(s) { it.value.replace(".", "") }
        s = version.sub(s) { m -> m.value.split('.').joinToString(" точка ") { mark(RussianNumbers.number(it)) } }
        return dotDecimal.sub(s) { "${it.groupValues[1]},${it.groupValues[2]}" }
    }

    private fun alternatives(lemma: String, except: String? = null) =
        nouns.getValue(lemma).let { it.one + it.many }.distinct().filter { it != except }.sortedByDescending { it.length }.joinToString("|")
    private val yearFrom = Regex("(?<![$W])([сС]о?|[оО]т)\\s+([0-9]{3,4})(?=\\s+(?:по|до)\\s+[0-9]{3,4}\\s*(?:гг?\\.|(?:${alternatives("год", "лет")})(?![$W])))")
    private val yearNoun = Regex("(?<![0-9,.])([0-9]{3,4})(?:\\s?[-–—]\\s?([0-9]{3,4}))?(-[а-яё]+)?\\s*(гг\\.|г\\.|(?:${alternatives("год", "лет")})(?![$W]))")
    private val nounBefore = Regex("(?<![$W+-])([$L+]{3,})[ \\t]+$")

    private fun afterNoun(s: String, start: Int): Boolean {
        val w = plainWord(nounBefore.find(s.substring(0, start))?.groupValues?.get(1) ?: return false)
        return w !in T.notNouns && T.verbEndings.none { w.endsWith(it) }
    }

    /** Case and stressed form of [noun] ("году", "веке") or of its abbreviation. */
    private fun agreeing(s: String, m: MatchResult, lemma: String, noun: String, short: String, alone: () -> Int): Pair<Int, String> {
        val p = preposition(s, m.start)
        val many = noun == "$short$short." || noun !in nouns.getValue(lemma).one && noun != "$short."
        val forms = stressed.getValue(lemma).let { if (many) it.many else it.one }
        if (noun == "$short." || noun == "$short$short.") {
            val case = if (p.isEmpty()) alone() else cases(p, T.yearPrepositions)[0]
            return case to forms[case] + if (endsSentence(s, m.end)) "." else ""
        }
        val plain = nouns.getValue(lemma).let { if (many) it.many else it.one }
        val options = (0..5).filter { plain[it] == noun }
        val case = cases(p, T.yearPrepositions).firstOrNull { it in options } ?: options[0]
        return case to restress(noun, forms[case])
    }

    private fun years(text: String): String {
        val s = yearFrom.sub(text) { "${it.groupValues[1]} ${ordinal(it.groupValues[2].toLong(), 1)}" }
        return yearNoun.sub(s) { m ->
            val noun = m.groupValues[4]
            val (case, word) = agreeing(s, m, "год", noun, "г") { if (afterNoun(s, m.start)) 1 else 0 }
            val plural = m.g(3) != null && (noun == "гг." || noun in nouns.getValue("год").many)
            listOfNotNull(m.g(1), m.g(2)).joinToString(" — ") { ordinal(it.toLong(), case, 'm', plural) } + " " +
                if (noun == "гг.") word.replace("л+ет", "год+ов") else word
        }
    }

    private const val ROMAN = "[IVXLCХ]+"
    private val century = Regex("(?<![$W-])($ROMAN)(?:\\s?[-–—]\\s?($ROMAN))?\\s+(вв\\.|в\\.|(?:${alternatives("век")})(?![$W]))")
    private val named = Regex("((?<![$W])[$U]?[а-яё]{2,})[ \\t]+([IVX]+)(?![$W-])")
    private val romanDigits = listOf(1000 to "M", 900 to "CM", 500 to "D", 400 to "CD", 100 to "C", 90 to "XC", 50 to "L", 40 to "XL", 10 to "X", 9 to "IX", 5 to "V", 4 to "IV", 1 to "I")

    private fun roman(token: String): Long? {
        val t = token.replace('Х', 'X')
        var rest = t
        var n = 0
        for ((v, d) in romanDigits) while (rest.startsWith(d)) { n += v; rest = rest.substring(d.length) }
        var again = ""
        var left = n
        for ((v, d) in romanDigits) while (left >= v) { again += d; left -= v }
        return n.toLong().takeIf { rest.isEmpty() && again == t && n in 1..3999 }
    }

    private fun romans(text: String): String {
        val s = century.sub(text) { m ->
            val (case, word) = agreeing(text, m, "век", m.groupValues[3], "в") { 0 }
            val n = listOfNotNull(m.g(1), m.g(2)).map { roman(it) }
            if (null in n) m.value else n.joinToString(" — ") { ordinal(it!!, case) } + " " + word
        }
        return named.sub(s) { m ->
            var word = m.groupValues[1]
            val plain = plainWord(word)
            val n = roman(m.groupValues[2])
            val lemma = lemmaOf[plain]
            if (n == null || lemma == null && !word[0].isUpperCase()) return@sub m.value
            val gender: Char
            val case: Int
            if (lemma != null) {
                val x = nouns.getValue(lemma)
                gender = x.gender
                case = x.one.indexOf(plain).coerceAtLeast(0)
                word = restress(word, stressed.getValue(lemma).one[case])
            } else {
                gender = if (T.queens.any { plain.startsWith(it) }) 'f' else 'm'
                val byEnding = (if (gender == 'f') T.nameEndingsF else T.nameEndingsM).firstOrNull { plain.endsWith(it.first) }?.second?.map { it - '0' } ?: listOf(0)
                case = cases(preposition(s, m.start)).firstOrNull { it in byEnding } ?: byEnding[0]
            }
            "$word ${ordinal(n, case, gender)}"
        }
    }

    private val digitBefore = Regex("[0-9]\\s?$")
    private val digitFarBefore = Regex("[0-9]\\s*$")
    private val abbreviation = T.abbreviations.map { (re, words) -> py("(?<![\\w.])(?:$re|${re[0].uppercaseChar()}${re.substring(1)})") to words }

    private fun abbreviations(text: String): String {
        var s = text
        for ((re, words) in abbreviation) s = s.let { t ->
            re.sub(t) { m -> if (digitBefore.containsMatchIn(t.substring(0, m.start))) m.value else words + if (words in T.sentenceFinal && endsSentence(t, m.end)) "." else "" }
        }
        return s
    }

    private val place = T.places.map { (re, lemma, follows) ->
        py("(?<![\\w.-])$re" + when (follows) { "name" -> "(?=\\s*[$U])"; "number" -> "(?=\\s*\\d)"; else -> "(?=\\s*\\S)" }) to lemma
    }

    private fun places(text: String): String {
        var s = text
        for ((re, lemma) in place) s = s.let { t ->
            re.sub(t) { m ->
                if (digitFarBefore.containsMatchIn(t.substring(0, m.start))) m.value
                else stressed.getValue(lemma).one[cases(preposition(t, m.start), T.locativePrepositions)[0]]
            }
        }
        return s
    }

    private val minus = Regex("(?:(?<=[\\s(\"])|^)[-–](?=[0-9])")
    private val plus = Regex("(?:(?<=[\\s(\"])|^)\\+(?=[0-9])")
    private val plusBetween = Regex("(?<=[A-Za-z${L}0-9)+])\\+(?=[0-9])")
    private val about = Regex("[~≈]\\s?(?=[0-9])")
    private val times = Regex("(?<=[0-9])\\s?[×xхX*]\\s?(?=[0-9])")
    private val currency = Regex("([$€£₽¥₴])\\s?($NUM)(?:\\s?(тыс\\.|млн|млрд|трлн))?")

    private fun signs(text: String): String {
        var s = minus.replace(text, "минус ")
        s = plus.replace(s, "плюс ")
        s = plusBetween.replace(s, " плюс ")
        s = about.replace(s, "около ")
        s = times.replace(s, " на ")
        return currency.sub(s) { m -> m.groupValues[2] + (m.g(3)?.let { " $it" } ?: "") + " " + m.groupValues[1] }
    }

    private val fraction = Regex("(?<![0-9/,])([0-9]+)/([0-9]+)(?![0-9/])")

    private fun fractions(s: String) = fraction.sub(s) { m ->
        val a = m.groupValues[1].toLongOrNull() ?: 0
        val b = m.groupValues[2].toLongOrNull() ?: 0
        val before = lettersBefore.find(s.substring(0, m.start))?.groupValues?.get(1)
        if (a in 1 until b && b <= 100 && (before == null || plainWord(before) !in lemmaOf)) mark(RussianNumbers.fraction(a, b, cases(preposition(s, m.start))[0]))
        else "${m.groupValues[1]} дробь ${m.groupValues[2]}"
    }

    private val power = Regex("(?<![0-9,])([0-9]+)\\s?\\^\\s?([0-9]+)(?![0-9])")

    private fun countingCase(preposition: String, v: Num) =
        if (preposition == "по") (if (v.whole && RussianNumbers.endsInOne(v.n)) 2 else 3) else cases(preposition)[0]

    private fun ordinalAgreeing(n: Long, lemma: String, word: String, cases: List<Int>): Pair<String, String?> {
        val x = nouns.getValue(lemma)
        for (many in listOf(false, true)) for (case in cases + (0..5)) if ((if (many) x.many else x.one)[case] == word) {
            val plural = many || x.gender == 'p'
            return ordinal(n, case, if (plural) 'm' else x.gender, plural, x.animate) to stressed.getValue(lemma).let { if (many) it.many else it.one }[case]
        }
        return ordinal(n, cases[0]) to null
    }

    private fun isCardinal(n: Long, ending: String, preposition: String, word: String) = when (ending) {
        "х" -> RussianNumbers.endsInFew(n)
        "м" -> preposition == "к" || preposition == "ко"
        "ю" -> preposition in setOf("с", "со", "между", "над", "перед") || word.endsWith("ами") || word.endsWith("ями") || word.endsWith("ьми")
        else -> true
    }

    /** 5-й, 3-х, 5-летний. */
    private fun suffixed(v: Num, ending: String, lemma: String?, word: String, preposition: String): Pair<String, String?> {
        val n = v.n
        val cases = cases(preposition)
        if (ending !in T.ordinalEndings && ending !in T.cardinalEndings) {
            val prefix = if (n in 1..999) RussianNumbers.prefix(n.toInt()) else RussianNumbers.cardinal(n, 1) + " "
            val overlap = (ending.length downTo 0).first { prefix.endsWith(ending.substring(0, it)) }
            return prefix + ending.substring(overlap) to null
        }
        val x = lemma?.let { nouns.getValue(it) }
        val animate = x?.animate ?: false
        val gender = x?.gender?.takeIf { it != 'p' } ?: 'm'
        if (ending in T.cardinalEndings && isCardinal(n, ending, preposition, word)) {
            val own = (0..5).filter { lemma != null && form(lemma, v, it) == word }
            for (case in own + cases + listOf(1, 2, 5, 4)) if (case != 0 && case != 3 && RussianNumbers.cardinal(n, case, gender).endsWith(ending)) {
                return cardinal(n, case, gender, animate) to if (lemma != null && case in own) form(lemma, v, case, true) else null
            }
        }
        val readings = T.ordinalEndings[ending]?.split(' ')?.map { (it[0] - '0') to it.substring(1) } ?: return cardinal(n) to null
        if (x != null) for ((case, reading) in readings) for (many in listOf(false, true)) {
            val own = if (many) "p" else x.gender.toString()
            val fits = reading.trimEnd('*') == own || reading == "m" && own == "n" && case != 0 && case != 3
            if (fits && (if (many) x.many else x.one)[case] == word && (animate || !reading.endsWith("*"))) {
                return ordinal(n, case, if (many) 'm' else x.gender, many, animate) to stressed.getValue(lemma).let { if (many) it.many else it.one }[case]
            }
        }
        var fit = readings.filter { !it.second.endsWith("*") }
        if ((ending == "е" || ending == "ое" || ending == "ье") && lemma == null && n % 10 == 0L && n >= 20) fit = fit.filter { it.second == "p" }
        val (case, reading) = cases.firstNotNullOfOrNull { c -> fit.firstOrNull { it.first == c } } ?: fit[0]
        return ordinal(n, case, if (reading == "p") 'm' else reading[0], reading == "p") to null
    }

    /** Case (or null) and gender that the ending of a noun outside the table asks for. */
    private fun unknownNoun(word: String, v: Num, cases: List<Int>): Pair<Int?, Char> {
        if (word.length < 4 || !v.whole) return null to 'm'
        if (RussianNumbers.endsInOne(v.n)) {
            if (4 in cases) {
                if (listOf("ом", "ем", "ём", "ым", "им").any { word.endsWith(it) }) return 4 to 'm'
                if (listOf("ой", "ей", "ою", "ею").any { word.endsWith(it) }) return 4 to 'f'
            }
            return null to if (word.endsWith("о")) 'n' else 'm'
        }
        for ((endings, case) in obliquePlural) if (endings.any { word.endsWith(it) }) return case to 'm'
        if (RussianNumbers.endsInFew(v.n)) {
            if (listOf("ов", "ев", "ёв").any { word.endsWith(it) }) return 1 to 'm'
            if (word.endsWith("ы") || word.endsWith("и")) return null to 'f'
        }
        return null to 'm'
    }

    private val obliquePlural = listOf(listOf("ами", "ями", "ыми", "ими") to 4, listOf("ам", "ям") to 2, listOf("ах", "ях") to 5)
    private val digitNext = Regex("^\\s*[0-9]")

    private fun bareNumber(s: String, values: List<Num>, preposition: String, end: Int): Pair<String, String?> {
        val word = nextWord(s, end)
        val lemma = lemmaOf[word]
        val last = values.last()
        val cases = cases(preposition)
        if (lemma == null) {
            if (values.size == 1 && last.whole && last.n in 1800..2099 && (preposition == "в" || preposition == "во") && !digitNext.containsMatchIn(s.substring(end))) {
                return ordinal(last.n, 5) to null
            }
            if (values.size == 1 && ',' !in last.text && (last.text.length > 15 || last.text.length > 1 && last.text[0] == '0')) return RussianNumbers.digits(last.text) to null
            val (case, gender) = unknownNoun(word, last, cases)
            return values.joinToString(" — ") { v ->
                if (v.whole && (case != null || gender != 'm')) cardinal(v.n, case ?: countingCase(preposition, v), gender) else say(v, null, countingCase(preposition, v))
            } to null
        }
        if ((lemma == "век" || lemma == "число") && last.whole) {
            val said = values.filter { it.whole }.map { ordinalAgreeing(it.n, lemma, word, cases) }
            return said.joinToString(" — ") { it.first } to said.last().second
        }
        val case = (listOf(countingCase(preposition, last)) + cases + (0..5)).firstOrNull { form(lemma, last, it) == word }
        if (case == null) {
            if (last.whole && values.size == 1) return ordinalAgreeing(last.n, lemma, word, cases)
            return values.joinToString(" — ") { say(it, lemma, cases[0]) } to null
        }
        return values.joinToString(" — ") { say(it, lemma, case) } to form(lemma, last, case, true)
    }

    private val quantity = Regex(
        "(?<![0-9,])($NUM)(?:\\s?[-–—]\\s?($NUM))?(?:-([а-яё]+))?(?:\\s?(${T.scales.keys.joinToString("|")})\\.?(?![$L]))?" +
            "(?:\\s?(${(T.units.keys - T.bare).sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }})(\\.)?(?![${L}A-Za-z])" +
            "|\\s(${T.bare.joinToString("|")})(?=\\s*(?:[${RussianText.MARKS_RE}]|$)))?",
    )
    private val fromPlace = Regex("^\\s+от(?![$W])")
    private val ofCases = Regex("^\\s+случа")

    private fun quantities(s: String): String {
        fun read(m: MatchResult): Pair<String, Int> {
            var end = m.end
            fun withNoun(said: String, noun: String?): Pair<String, Int> {
                val n = (if (noun != null) next.at(s, end) else null) ?: return said to end
                val word = n.groups[1]!!
                return said + s.substring(end, word.range.first) + restress(word.value, noun!!) to n.end
            }
            val unit = m.g(5) ?: m.g(7)
            val scale = m.g(4)?.let { T.scales[it] }
            val ending = m.g(3)
            val values = listOfNotNull(m.g(1), m.g(2)).map { Num(it) }
            val p = preposition(s, m.start)
            if (ending != null && unit == null && scale == null) {
                if (values.any { !it.whole }) return m.value to end
                val word = nextWord(s, end)
                val said = values.map { suffixed(it, ending, lemmaOf[word], word, p) }
                return withNoun(said.joinToString(" — ") { it.first }, said.last().second)
            }
            if (unit == null && scale == null) return bareNumber(s, values, p, end).let { withNoun(it.first, it.second) }
            val lemma = unit?.let { T.units.getValue(it).substringBefore('|') }
            val tail = unit?.let { T.units.getValue(it).substringAfter('|') }.orEmpty().let { if (it.isEmpty()) "" else " $it" }
            var case = if (scale == null) countingCase(p, values.last()) else cases(p)[0]
            if (p == "в" || p == "во") s.substring(end).let { rest ->
                if ((lemma == "километр" || lemma == "метр") && fromPlace.containsMatchIn(rest) || lemma == "процент" && ofCases.containsMatchIn(rest)) case = 5
            }
            val dot = if (m.g(6) != null && (unit !in T.dotted || endsSentence(s, end))) "." else ""
            val cents = T.cents[lemma]
            val v = values[0].text
            if (cents != null && scale == null && values.size == 1 && ',' in v && v.length - v.indexOf(',') == 3 && v.length <= 15) {
                val whole = Num(v.substringBefore(','))
                val small = amount(Num(v.substringAfter(',').toInt().toString()), cents, case)
                return (if (whole.n > 0) "${amount(whole, lemma, case)}$tail $small" else small) + dot to end
            }
            val words = values.dropLast(1).map { say(it, scale ?: lemma, case) + if (scale != null) " " + form(scale, it, case, true) else "" } +
                amount(values.last(), lemma, case, scale)
            return words.joinToString(" — ") + tail + dot to end
        }
        val out = StringBuilder()
        var done = 0
        for (m in quantity.findAll(s)) {
            if (m.start < done) continue
            val (said, end) = read(m)
            out.append(s, done, m.start).append(said)
            done = end
        }
        return out.append(s, done, s.length).toString()
    }

    private val lone = listOf(
        "тыс." to "тысяча", "млн" to "миллион", "млрд" to "миллиард", "трлн" to "триллион", "руб." to "рубль", "коп." to "копейка", "км" to "километр", "кг" to "килограмм",
    ).map { (short, lemma) -> Triple(Regex("(?<![$W.])${short.replace(".", "\\.")}(?![$W])"), stressed.getValue(lemma).many[1], short.endsWith(".")) }

    private fun standalone(text: String): String {
        var s = text
        for ((re, word, dot) in lone) s = s.let { t -> re.sub(t) { word + if (dot && endsSentence(t, it.end)) "." else "" } }
        return s
    }

    private val acronym = Regex("(?<![$W+])([$U]{2,})([а-яё]+)?(?![$W+])")
    private val capitalsBefore = Regex("(?<![$W+])([$U]+)\\s+$")
    private val capitalsAfter = Regex("^\\s+([$U]+)(?![$W+])")
    private val threeConsonants = Regex("[^$VOWELS]{3}")

    private fun wordLike(t: String): Boolean {
        val v = t.count { it in VOWELS }
        return if (t.length >= 5) v * 4 >= t.length else t.length == 4 && v > 0 && !threeConsonants.containsMatchIn(t)
    }

    private fun acronyms(s: String) = acronym.sub(s) { m ->
        val key = m.groupValues[1].lowercase()
        val end = m.groupValues[2]
        val shouting = listOf(capitalsBefore.find(s.substring(0, m.start)), capitalsAfter.find(s.substring(m.end)))
            .any { n -> n != null && wordLike(n.groupValues[1]) && n.groupValues[1].lowercase() !in T.acronymWords }
        if (key in T.acronymWords || wordLike(m.groupValues[1]) || shouting && end.isEmpty()) key + end
        else key.map { T.letters.getValue(it.toString()) }.joinToString(" ") + if (end.isEmpty()) "" else " $end"
    }

    private val domainDot = Regex("(?<=[A-Za-z])\\.(?=[A-Za-z])")
    private val latinWord = Regex("(?<![$W])[A-Za-z]+(?:[-'][A-Za-z]+)*(?![$W])")

    private fun latin(s: String) = latinWord.sub(domainDot.replace(s, " точка ")) { m ->
        T.latinWords[m.value.lowercase()] ?: m.value.split('-').joinToString(" ") { part ->
            val t = part.replace("'", "")
            val key = t.lowercase()
            T.latinWords[key] ?: if (t.length <= 5 && t.all { it.isUpperCase() }) key.map { T.latinLetters.getValue(it.toString()) }.joinToString(" ") else transliterate(key)
        }
    }

    private fun transliterate(w: String): String {
        val vowels = "aeiouy"
        val hasVowel = w.any { it in vowels }
        val out = StringBuilder()
        var i = 0
        fun c(at: Int) = w.getOrElse(at) { ' ' }
        fun rule(at: Int) = T.latinRules.firstOrNull { w.startsWith(it.first, at) }
        while (i < w.length) {
            if (i == 0 && (w.startsWith("kn") || w.startsWith("wr"))) { out.append(if (w[0] == 'k') "н" else "р"); i = 2; continue }
            if (i == w.length - 1 && w[i] == 'e' && (
                    w.length > 4 && c(i - 1) !in vowels || w.length == 4 && w[1] == 'u' && w[2] !in "aeiouyr" ||
                        w.length == 3 && w[0] == 'u' && w[1] !in "aeiouyr" || w.length == 4 && w.endsWith("dge")
                    )
            ) break
            if (w.startsWith("ation", i) && !w.startsWith("ational", i)) { out.append("ейшн"); i += 5; continue }
            if (w.startsWith("ssion", i)) { out.append("шн"); i += 5; continue }
            if (w.startsWith("sion", i)) { out.append(if (i > 0 && w[i - 1] in vowels) "жн" else "шн"); i += 4; continue }
            if (w.startsWith("dg", i) && c(i + 2) in "eiy") { out.append("дж"); i += 2; continue }
            if (w[i] == 'c' && c(i + 1) in "eiy") { out.append("с"); i++; continue }
            if (w[i] == 'y' && i == 0 && c(1) in "aeiou") { out.append("й"); i++; continue }
            if (w[i] == 'e' && i == 0 && c(1) !in "eawy") { out.append("э"); i++; continue }
            if (w[i] == 'e' && w.startsWith("ation", i + 1) && !w.startsWith("ational", i + 1)) { out.append("и"); i++; continue }
            if (w[i] == 'u' && (i == 0 || w[i - 1] !in "aeiouyrlj") && i + 2 < w.length && w[i + 1] !in "aeiouyr" && w[i + 2] in vowels) { out.append("ю"); i++; continue }
            if (hasVowel && w[i] == c(i + 1) && w[i] in "bdfglmnprst" && !(w[i] == 's' && c(i + 2) == 'h')) {
                out.append(T.latinRules.first { it.first == w[i].toString() }.second)
                i += 2
                continue
            }
            val r = rule(i)
            out.append(r?.second.orEmpty())
            i += r?.first?.length ?: 1
        }
        return out.toString()
    }

    private val stressSign = Regex("\\+(?=[$VOWELS])")

    private fun symbols(text: String): String {
        var s = stressSign.replace(text, "\u0000")
        for ((sign, words) in T.symbols) s = s.replace(sign, words)
        return s.replace('\u0000', '+')
    }

    private const val LOOKALIKE = "ABCEHKMOPTXaceopxy"
    private const val CYRILLIC = "АВСЕНКМОРТХасеорху"
    private val mixed = Regex("[${L}A-Za-z0-9+]+")
    private val latinStart = Regex("^[A-Z]{2,}")

    /** Latin letters that only look Cyrillic inside a Russian word. */
    private fun lookalikes(s: String) = mixed.sub(s) { m ->
        val t = m.value
        fun latin(c: Char) = c in 'A'..'Z' || c in 'a'..'z'
        if (t.any { it.isDigit() } || t.none { it in 'А'..'я' || it == 'ё' || it == 'Ё' } || t.none(::latin) || latinStart.containsMatchIn(t) || t.any { latin(it) && it !in LOOKALIKE }) t
        else t.map { c -> LOOKALIKE.indexOf(c).let { if (it < 0) c else CYRILLIC[it] } }.joinToString("")
    }

    private val fractionSign = Regex("(?<=[0-9])(?=[½¼¾⅓⅔])")
    private val letterDigit = Regex("(?<=[A-Za-z])(?=[0-9])|(?<=[0-9])(?=[A-Za-z])")
    private val hyphenDigit = Regex("(?<=[${L}A-Za-z])-(?=[0-9])|(?<=[0-9])-(?=[A-Za-z])")
    private val blanks = Regex("[ \\t]+")

    fun normalize(text: String): String {
        var s = lookalikes(RussianText.unify(fractionSign.replace(text, " и ")))
        s = letterDigit.replace(s, " ")
        s = hyphenDigit.replace(s, " ")
        s = blanks.replace(s, " ")
        s = romans(years(groups(times(dates(phones(s))))))
        s = fractions(signs(places(abbreviations(s))))
        s = power.sub(s) { "${it.groupValues[1]} в степени ${it.groupValues[2]}" }
        s = symbols(latin(acronyms(standalone(quantities(s)))))
        return RussianText.tidy(s)
    }
}
