// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Text rules of the English TinyVoca voice, ported from dizione by Muhammed Nazeem,
// https://github.com/n4ze3m/dizione (Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/** A word to say or, with [mark], a punctuation mark. */
internal class EnglishToken(
    /** Letters and apostrophes, lower case. */
    val text: String,
    /** Continues the word before it (hyphen, parts of one token). */
    val attach: Boolean = false,
    /** As written. */
    val raw: String = "",
    /** Read letter by letter. */
    val spell: Boolean = false,
    /** Pronunciation given in the text. */
    val phones: List<Phone>? = null,
    val mark: Char? = null,
) {
    fun copy(text: String = this.text, attach: Boolean = this.attach, raw: String = this.raw, phones: List<Phone>? = this.phones) =
        EnglishToken(text, attach, raw, spell, phones, mark)
}

/**
 * Everything that is not a plain word becomes words: numbers, money, dates, times, telephone
 * numbers, units, abbreviations, chat spellings, codes, web addresses and file names. Not thread safe.
 */
internal class EnglishNormalizer(tables: Map<String, List<List<String>>>, private val isWord: (String) -> Boolean) {
    private val abbreviations = tables.getValue("abbreviations").associate { it[0] to (it[1] to it[2]) }
    private val units = HashMap<String, Pair<String, String>>()

    /** Written in one letter case only: "m" is a meter, "M" is not. */
    private val exactUnits = HashMap<String, Pair<String, String>>()
    private val chat = HashMap<String, String>()

    /** Chat spellings read that way only as a reply by themselves ("k", "k, thanks"). */
    private val replies = HashSet<String>()
    private val endings = tables.getValue("endings").associate { it[0] to it.getOrElse(1) { "" } }
    private val unitNames: String
    private val unit: Regex
    private val unitAfter: Regex
    private val unitAfterTime: Regex
    /** Pronunciations found in the text. */
    private val written = ArrayList<Pair<String, List<Phone>>>()
    private var dayFirst = false
    private var dated = false

    init {
        for (c in tables.getValue("units")) if (c.size > 3) exactUnits[c[0]] = c[1] to c[2] else units[c[0].lowercase()] = c[1] to c[2]
        for (c in tables.getValue("chat")) {
            chat[c[0]] = c.getOrElse(1) { "-" }
            if (c.size > 2) replies += c[0]
        }
        val names = (units.keys + exactUnits.keys).sortedWith(compareBy({ -it.length }, { it }))
        unitNames = names.joinToString("|") { n -> n.map { if (it.isLetterOrDigit()) it.toString() else "\\$it" }.joinToString("") }
        unit = rx("""(?<![\w.])(\d[\d,]*(?:\.\d+)?)(?:[-–](\d[\d,]*(?:\.\d+)?))?\s?($unitNames)(?![A-Za-z])(\.(?=\s+(?-i:[a-z])))?""", true)
        unitAfter = rx("""^\s?(?:$unitNames)(?![A-Za-z])""", true)
        unitAfterTime = rx("""^\s?(?:%|percent|million|billion|$unitNames)(?![A-Za-z])""", true)
    }

    // ---- parts of the text that are not words ----

    private fun amount(symbol: String, whole: String, fraction: String?, scale: String?): String {
        val (one, many, cent, cents) = CURRENCY.getValue(symbol)
        if (scale != null) return "${numberWords(whole + if (fraction != null) ".$fraction" else "")} ${SCALE_LETTER[scale.lowercase()] ?: scale.lowercase()} $many"
        if (fraction != null && (fraction.length > 2 || cent.isEmpty())) return "${numberWords("$whole.$fraction")} $many"
        val amount = whole.trimStart('0').ifEmpty { "0" }
        val change = (fraction ?: "0").padEnd(2, '0').toInt()
        val parts = ArrayList<String>()
        if (amount != "0" || change == 0) parts += "${cardinal(amount)} ${if (amount == "1") one else many}"
        if (change != 0 && cent.isNotEmpty()) parts += "${cardinal(change)} ${if (change == 1) cent else cents}"
        return parts.joinToString(" and ")
    }

    private fun money(minus: Boolean, symbol: String, whole: String, fraction: String?, scale: String?) =
        (if (minus) " minus " else " ") + amount(symbol, whole.replace(",", "").replace(" ", ""), fraction, scale) + " "

    /** "1.299,50" as "1,299.50"; four groups that could be an internet address stay. */
    private fun continental(m: MatchResult): String {
        val groups = m.groupValues[1].split('.')
        return if (groups.size == 4 && groups.all { int(it) <= 255 }) m.value else groups.joinToString(",") + "." + m.groupValues[2]
    }

    /** True when a new sentence follows: the stop of an abbreviation is then also the end of this one. */
    private fun sentenceFollows(following: String) =
        following.isEmpty() || following[0].isUpperCase() && firstWord.find(following)?.value?.lowercase() in SENTENCE_STARTERS

    private fun halfDay(m: MatchResult, text: String, dotted: String?, plain: String?): String {
        if (dotted == null && plain == null) return ""
        val closes = dotted != null && m.value.endsWith(".") && sentenceFollows(text.substring(m.range.last + 1).trimStart())
        return "$SPELL${(dotted ?: plain)!!.uppercase()}M$END${if (closes) " ." else ""} "
    }

    private fun time(m: MatchResult, text: String): String {
        val hour = m.groupValues[1].toInt()
        val minute = m.groupValues[2].toInt()
        val second = m.g(3)?.toInt()
        val half = m.g(4) ?: m.g(5)
        val before = before(text, m.range.first, 3)
        if (second != null && half == null && before.lastOrNull() != "at") return " ${duration(hour, minute, second)} "
        if (hour > 24 && second == null && half == null) {
            val after = nextWord.find(text.substring(m.range.last + 1))?.groupValues?.get(1)?.lowercase()
            if (before.any { it in DURATION_WORDS } || after in DURATION_WORDS) return " ${duration(0, hour, minute)} "
            return " ${cardinal(hour)} ${if (minute < 10) "oh " else ""}${cardinal(minute)} "
        }
        if (hour > 24) return m.value
        var words = cardinal(hour)
        if (minute == 0) {
            if (half == null) if (hour == 0) words = "midnight" else words += if (hour > 12) " hundred" else " o'clock"
        } else words += (if (minute < 10) " oh " else " ") + cardinal(minute)
        if (second != null) words += " and " + cardinal(second) + if (second == 1) " second" else " seconds"
        return " $words " + halfDay(m, text, m.g(4), m.g(5))
    }

    /** "9.30 to 11.30" where the words before say it is a time of day. */
    private fun dotTimes(m: MatchResult, text: String): String {
        val g = m.groupValues
        if (g[1].toInt() > 23 || g[4].toInt() > 23 || before(text, m.range.first).none { it in CLOCK_WORDS } ||
            unitAfterTime.containsMatchIn(text.substring(m.range.last + 1))
        ) return m.value
        return "${g[1]}:${g[2]}${g[3]}${g[4]}:${g[5]}"
    }

    /** 16:9, 3:1. Two digits after the colon are a time unless the words say "ratio". */
    private fun ratio(m: MatchResult, text: String): String {
        val (first, second) = m.destructured
        if (first.length <= 2 && second.length == 2 && second[0] in "012345") {
            val after = nextWord.find(text.substring(m.range.last + 1))?.groupValues?.get(1)?.lowercase()
            if (before(text, m.range.first, 3).none { it in RATIO_WORDS } && after !in RATIO_WORDS) return m.value
        }
        return " ${numberWords(first)} to ${numberWords(second)} "
    }

    private fun date(month: Int, day: Int, yearText: String? = null, the: Boolean = false): String? {
        if (month !in 1..12 || day !in 1..31) return null
        var words = if (the) "the ${ordinal(day)} of ${MONTHS[month - 1]}" else "${MONTHS[month - 1]} ${ordinal(day)}"
        if (yearText != null) {
            val y = yearText.toInt()
            words += " " + if (yearText.length == 4) year(y) else (if (y < 10) "oh " else "") + cardinal(y)
        }
        return " $words "
    }

    private fun slashDate(m: MatchResult): String {
        var first = m.groupValues[1].toInt()
        var second = m.groupValues[2].toInt()
        if (first > 12 && 12 >= second || dayFirst && second <= 12) first = second.also { second = first }
        return date(first, second, m.g(3)) ?: m.value
    }

    /** 15.11.2026: dates with full stops put the day first. */
    private fun dotDate(m: MatchResult): String {
        var day = m.groupValues[1].toInt()
        var month = m.groupValues[2].toInt()
        if (month > 12 && 12 >= day) day = month.also { month = day }
        return date(month, day, m.g(3)) ?: m.value
    }

    private fun dayMonth(m: MatchResult): String {
        val month = m.groupValues[2]
        val spoken = date(monthNumber(month), m.groupValues[1].toInt(), m.g(4), the = true) ?: return m.value
        return spoken + if (m.g(3) != null && month in MONTHS) ". " else ""
    }

    /** "3-17 November" and "November 3-17". */
    private fun daysOfMonth(m: MatchResult): String {
        val g = m.groupValues
        val monthFirst = g[1][0].isLetter()
        val first = g[if (monthFirst) 2 else 1].toInt()
        val second = g[if (monthFirst) 3 else 2].toInt()
        if (first !in 1..31 || second !in 1..31) return m.value
        val name = MONTHS[monthNumber(g[if (monthFirst) 1 else 3]) - 1]
        val words = if (monthFirst) "$name ${ordinal(first)} to ${ordinal(second)}" else "the ${ordinal(first)} to the ${ordinal(second)} of $name"
        return " $words${m.g(4)?.let { " " + year(it.toInt()) } ?: ""} "
    }

    /** "Mon.-Fri.", "Jan-Mar". */
    private fun dayRange(m: MatchResult, text: String): String {
        fun name(s: String) = s.lowercase().let { k -> abbreviations[k]?.second ?: DAY_NAMES[k] ?: s }
        val ends = m.groupValues[4].isNotEmpty() && sentenceFollows(text.substring(m.range.last + 1).trimStart())
        return "${name(m.groupValues[1])} to ${name(m.groupValues[3])}${if (ends) " ." else ""}"
    }

    /** "14/03" as a day of the year, null when it is a fraction. */
    private fun shortDate(m: MatchResult, text: String): String? {
        val a = m.groupValues[1]
        val b = m.groupValues[2]
        if (a.length > 2 || b.length > 2) return null
        var first = a.toInt()
        var second = b.toInt()
        val before = before(text, m.range.first)
        if (first in 1..12 && second in 20..49 && "card" in before) return " ${MONTHS[first - 1]} ${year(2000 + second)} "
        val last = before.lastOrNull() ?: ""
        val classic = first < second && second in CLASSIC_FRACTIONS
        val zero = a.length == 2 && a[0] == '0' || b.length == 2 && b[0] == '0'
        if (!(zero || first in 13..31 && second <= 12 && !(first == 24 && second == 7) || last in DATE_BEFORE && (!classic || last == "on") ||
                dated && !classic && first != second)
        ) return null
        if (first > 12 || dayFirst && second <= 12) first = second.also { second = first }
        return date(first, second)
    }

    private fun fraction(m: MatchResult, text: String): String {
        shortDate(m, text)?.let { return it }
        val top = int(m.groupValues[1])
        val bottom = int(m.groupValues[2])
        val a = cardinal(m.groupValues[1])
        val b = cardinal(m.groupValues[2])
        if (top == 24L && bottom == 7L || top == bottom) return " $a $b "
        if (top !in 1..99 || bottom !in 2..100) return " $a over $b "
        return " ${fractionWords(top.toInt(), bottom.toInt())} "
    }

    /** "2 1/2": two and a half. */
    private fun mixedFraction(m: MatchResult): String {
        val top = m.groupValues[2].toInt()
        val bottom = m.groupValues[3].toInt()
        return if (top !in 1 until bottom) m.value else " ${numberWords(m.groupValues[1])} and ${fractionWords(top, bottom, true)} "
    }

    /** "½" and "1½", before the text is composed: that would turn "1½" into "11/2". */
    private fun vulgar(m: MatchResult): String {
        val (top, bottom) = Unicode.normalize(m.groupValues[2], Form.NFKC).split('\u2044').map { it.toInt() }
        return m.g(1)?.let { " ${cardinal(it)} and ${fractionWords(top, bottom, true)} " } ?: " $top/$bottom "
    }

    private fun phone(m: MatchResult) =
        " " + m.groupValues.drop(1).filter { it.isNotEmpty() }.joinToString(", ") { if (it == "800") "eight hundred" else digits(it, "oh") } + " "

    private fun measure(m: MatchResult, text: String): String {
        val u = m.groupValues[3]
        val names = exactUnits[u] ?: units[u.lowercase()]
        if (names == null || u.length == 1 && text.getOrNull(m.groups[3]!!.range.last + 1).let { it != null && it in "-'/" }) return m.value
        val value = decimalComma(m.groupValues[1])
        m.g(2)?.let { return " ${numberWords(value)} to ${numberWords(decimalComma(it))} ${names.second} " }
        return " ${numberWords(value)} ${if (value == "1" || value == "1.0") names.first else names.second} "
    }

    private fun square(m: MatchResult): String {
        val u = m.groupValues[2]
        val names = if (u == "in") "inch" to "inches" else exactUnits[u] ?: units.getValue(u)
        val value = decimalComma(m.groupValues[1])
        return " ${numberWords(value)} ${if (m.groupValues[3] in "²2") "square" else "cubic"} ${if (value == "1" || value == "1.0") names.first else names.second} "
    }

    /** A plural noun follows the number: it is an amount, not a reference. */
    private fun counted(text: String, end: Int): Boolean {
        val word = nextWord.find(text.substring(end))?.groupValues?.get(1)?.lowercase() ?: return false
        if (word in COUNTED) return true
        return word.length > 3 && word.endsWith("s") && !word.endsWith("ss") && word !in NOT_COUNTED && isWord(word.dropLast(1))
    }

    private fun number(m: MatchResult, text: String): String {
        val value = m.value
        val plain = value.replace(",", "")
        val end = m.range.last + 1
        val whole = '.' !in plain && ',' !in value && !plain.startsWith("0")
        if (whole && plain.length > 2) {
            val kind = identifier(text, m.range.first)
            val limit = when (kind) { "phone", "pin" -> 3; "strong", "enter" -> 4; "weak" -> 5; else -> 7 }
            if (plain.length >= limit && !(kind == null && plain.endsWith("000")) &&
                !(kind == "enter" && plain.length == 4 && int(plain) in 1900..2099) &&
                !((kind == null || kind == "phone" || kind == "weak") && counted(text, end))
            ) return " ${digits(plain, if (kind == "phone") "oh" else "zero")} "
        }
        if (whole && plain.length == 4) {
            val number = plain.toInt()
            val head = text.substring(0, m.range.first)
            val before = word.findAll(head.takeLast(24)).lastOrNull()?.value?.lowercase()
            val after = nextWord.find(text.substring(end))?.groupValues?.get(1)?.lowercase()
            val counted = after != null && pluralEnd.containsMatchIn(after)
            val dated = before != null && (before in YEAR_CONTEXT || before.take(3) in MONTH_NUMBER)
            val model = modelName.find(head)?.groupValues?.get(1)
            if (model != null && model !in CAPITAL_WORDS && !counted) return " ${pairs(number)} "
            if (number in 1100..1999 || number in 2000..2099 && (dated || !counted)) return " ${year(number)} "
        }
        return " ${numberWords(value)} "
    }

    // ---- codes and reference numbers ----

    /** Letters inside a code that are a word to say: SAVE-20. */
    private fun readsAsWord(letters: String): Boolean {
        val l = letters.lowercase()
        return l.length >= 3 && isWord(l) && (l.length > 3 || listOf("s", "es", "ed", "ing").any { isWord(l + it) })
    }

    private fun alnum(group: String, zero: String = "zero") =
        lettersOrDigits.findAll(group).joinToString(" ") { if (it.value[0].isDigit()) digits(it.value, zero) else spelled(it.value) }

    private fun digitGroups(groups: List<String>, zero: String = "zero") =
        if (groups.all { shortNumber(it) && it.length <= 2 }) groups.joinToString(" , ") { cardinal(it) } else groups.joinToString(" , ") { digits(it, zero) }

    private fun codeWords(groups: List<String>, m: MatchResult, text: String): String? {
        if (groups.none { g -> g.any { it.isDigit() } }) return null
        val kinds = groups.map { g -> if (g.all { it.isDigit() }) 'd' else if (g.any { it.isDigit() }) 'm' else if (g.isUp()) 'u' else 'l' }
        if (kinds.all { it == 'd' }) {
            if (groups.size == 2) {
                val years = groups.all { it.length == 4 && it.toInt() in 1000..2100 }
                if (!(m.g(1) != null || groups.any { it.length > 1 && it[0] == '0' } || groups.minOf { it.length } >= 4 && !years ||
                        identifier(text, m.range.first).let { it == "strong" || it == "pin" })
                ) return null
            }
            return digitGroups(groups)
        }
        if (groups.size == 2 && kinds[1] == 'd' && kinds[0] in "ul") {
            val (letters, number) = groups
            if (kinds[0] == 'l' && letters.length > 1 || readsAsWord(letters)) return null
            return if (shortNumber(number)) "${spelled(letters)} ${cardinal(number)}" else "${spelled(letters)} , ${digits(number)}"
        }
        if (groups.size == 2 && kinds[0] == 'd' && (kinds[1] == 'l' || groups[1].length == 1 || digitsLetters.matches(groups[1]))) return null
        if (kinds.zip(groups).any { (k, g) -> k == 'l' && g.length > 2 || k == 'm' && ordinalForm.matches(g) }) return null
        if (groups.none { g -> g.any { it.isUpperCase() } } && ('l' in kinds || 'm' in kinds)) return null
        return kinds.zip(groups).joinToString(" , ") { (k, g) ->
            when {
                k == 'd' -> digits(g)
                k == 'm' -> alnum(g)
                g.length > 3 && isWord(g.lowercase()) || g.length > 5 -> g
                else -> spelled(g)
            }
        }
    }

    private fun code(m: MatchResult, text: String): String {
        val words = codeWords(m.groupValues[2].split('-'), m, text) ?: return m.value
        return (if (m.g(1) != null) " number " else " ") + words + " "
    }

    /** Digits in groups with spaces: a telephone, card or tracking number, or thousands. */
    private fun grouped(m: MatchResult, text: String): String {
        val plus = m.g(1) != null
        var lead = m.g(2)
        var trail = m.g(4)
        val core = (m.g(3) ?: m.g(5)!!).split(' ')
        var head = ""
        var tail = ""
        if (lead in CAPITAL_WORDS) {
            head = "$lead "
            tail = if (trail != null) " $trail" else ""
            lead = null
            trail = null
        }
        val kind = identifier(text, m.range.first)
        val pure = core.all { p -> p.all { it.isDigit() } }
        if (pure && !plus && lead == null) {
            val end = m.range.last + 1
            val amount = counted(text, end) || unitAfter.containsMatchIn(text.substring(end))
            if (kind == null && core[0][0] != '0' && core[0].length <= 3 && core.drop(1).all { it.length == 3 } && (core.last() == "000" || amount && core.size > 2))
                return head + core.joinToString(",") + tail
            if (!(kind != null || core[0].length > 1 && core[0][0] == '0' || core.size > 2 && core.any { it.length > 2 })) return m.value
        } else if (!pure && lead == null && !plus && kind == null) return m.value
        val zero = if (plus || kind == "phone" || pure && core[0][0] == '0' && core.sumOf { it.length } >= 10) "oh" else "zero"
        var spoken = if (pure) digitGroups(core, zero) else core.joinToString(" , ") { p -> if (p.all { it.isDigit() }) digits(p, zero) else alnum(p, zero) }
        if (lead != null) spoken = "${spelled(lead)} , $spoken"
        if (trail != null) spoken = "$spoken , ${spelled(trail)}"
        return head + (if (plus) " plus " else " ") + spoken + " " + tail
    }

    /** Letters and digits written together: B12, X7K, PS5. */
    private fun glued(m: MatchResult) = " " + lettersOrDigits.findAll(m.value).joinToString(" ") {
        val run = it.value
        when {
            run[0].isDigit() -> if (shortNumber(run)) cardinal(run) else digits(run)
            run.length == 1 || (run.isUp() || run.length <= 3) && !readsAsWord(run) -> spelled(run)
            else -> run
        }
    } + " "

    // ---- web addresses and file names ----

    private fun addressPart(part: String): String {
        val l = part.lowercase()
        if (part.length > 1 && isWord(l) && (part.length > 2 || l in SHORT_WORDS)) return part
        return if (part.length <= 3) spelled(part) else part
    }

    private fun spokenAddress(core: String): String {
        val pieces = addressPieces.findAll(core).map { it.value }.toList()
        val mail = '@' in core
        var host = false
        val out = ArrayList<String>()
        for ((i, piece) in pieces.withIndex()) {
            val following = pieces.getOrElse(i + 1) { "" }
            if (piece == "@") host = true
            if (piece[0] in '0'..'9') out += addressDigits(piece)
            else if (piece[0] !in 'a'..'z' && piece[0] !in 'A'..'Z') out += SEPARATORS[piece] ?: ""
            else if (i > 0 && pieces[i - 1] == "." && (host || !mail) &&
                (following in ADDRESS_ENDS || piece.length <= 3 && (piece.lowercase() in endings || !isWord(piece.lowercase())))
            ) out += if (endings[piece.lowercase()] == "word") piece.lowercase() else spelled(piece)
            else {
                var letters = ""
                for (p in camel.findAll(piece)) {
                    val spoken = addressPart(p.value)
                    if (spoken[0] == SPELL) { letters += p.value; continue }
                    if (letters.isNotEmpty()) { out += spelled(letters); letters = "" }
                    out += spoken
                }
                if (letters.isNotEmpty()) out += spelled(letters)
            }
        }
        return out.filter { it.isNotEmpty() }.joinToString(" ")
    }

    private fun address(m: MatchResult): String {
        val whole = m.value
        val text = whole.trimEnd { it in ".,;:!?)" }
        if (m.g(3) != null) {
            val ending = m.groupValues[6]
            val marked = m.g(4) != null || m.g(7) != null || '_' in m.groupValues[5]
            if (ending.lowercase() !in endings &&
                !(marked && ending.length <= 5 && (ending.isLow() || ending.isUp()) && !isWord(ending.lowercase()))
            ) return whole // "the end.Then": a missing space, not a file
        }
        return " ${spokenAddress(webStart.replace(text, "").trimEnd('/'))} ${whole.substring(text.length)}"
    }

    /** Chat spellings with a digit or a slash: gr8, 2day. */
    private fun chatForm(m: MatchResult): String {
        val said = chat[m.value.lowercase()] ?: return m.value
        if (said == "-") return " "
        return " " + said.split(' ').joinToString(" ") { if (it[0] == '*') spelled(it.substring(1)) else it } + " "
    }

    /** "{HH AH0 L OW1}": a pronunciation written in the text. Other braces are read like brackets. */
    private fun inlinePhones(m: MatchResult): String {
        val symbols = m.groupValues[2].split(' ', '\t', '\n').filter { it.isNotEmpty() }
        if (symbols.isEmpty() || symbols.all { it.length == 1 && it[0].code < 128 } || written.size > 1000) return m.value
        val phones = (if (EnglishSounds.isArpabet(symbols)) EnglishSounds.convert("", symbols, null) else Phone.parse(symbols)) ?: return m.value
        written += m.groupValues[1] to phones
        return " $INLINE${INLINE_BASE + (written.size - 1)}$INLINE "
    }

    /** U.S., e.g., p.m.: letters with full stops. */
    private fun dotted(m: MatchResult, text: String): String {
        val letters = m.value.replace(".", "")
        val words = when (letters.lowercase()) { "eg" -> "for example"; "ie" -> "that is"; else -> spelled(letters.uppercase()) }
        return " $words${if (m.value.endsWith(".") && sentenceFollows(text.substring(m.range.last + 1).trimStart())) " ." else ""} "
    }

    private fun abbreviation(m: MatchResult, text: String): String {
        val token = m.groupValues[1]
        val stop = m.groupValues[2].isNotEmpty()
        val key = token.lowercase()
        val street = (key == "st" || key == "dr") && token[0].isUpperCase()
        if (!street && key !in abbreviations) return m.value
        val following = text.substring(m.range.last + 1)
        val next = wordOrDigit.find(following)?.groupValues?.get(1)
        val capitalNext = next != null && next[0].isUpperCase()
        if (street) {
            if (capitalNext && (stop || key == "dr")) return if (key == "st") " saint " else " doctor "
            if (stop && capitalBefore.containsMatchIn(text.substring(0, m.range.first)))
                return (if (key == "st") " street" else " drive") + if (following.isBlank()) " ." else " "
            return m.value
        }
        var (mode, words) = abbreviations.getValue(key)
        val numberNext = next != null && next[0].isDigit()
        when {
            mode == "title" -> if (!(token[0].isUpperCase() && (capitalNext || stop))) return m.value
            mode == "number" -> {
                val previous = wordBefore.find(text.substring(0, m.range.first))?.groupValues?.get(1)?.lowercase()
                if (!(stop && (numberNext || key == "no" && previous in NUMBERED))) return m.value
            }
            !stop || mode == "small" && token.isUp() -> return m.value
            // Also words; "max. load" is the abbreviation, "he sat." is not
            key in ALSO_WORDS && !token[0].isUpperCase() && !numberNext ->
                if (!((key == "max" || key == "min" || key == "est") && next != null && next[0].isLowerCase())) return m.value
        }
        if (key == "est" && !numberNext) words = "estimated"
        val ends = mode != "title" && (following.isBlank() || capitalNext && next!!.lowercase() in SENTENCE_STARTERS)
        return " $words${if (ends) " ." else ""} "
    }

    // ---- the passes ----

    private inline fun String.sub(re: Regex, crossinline f: (MatchResult) -> String): String = re.replace(this) { f(it) }

    fun rewrite(input: String): String {
        var t = input.sub(VULGAR, ::vulgar).sub(AREA, ::square).replace("²", " squared ").replace("³", " cubed ")
        t = Unicode.normalize(t, Form.NFKC).replace("\u2044", "/").replace("\u2212", " minus ")
        if (t.any { it.code > 127 }) {
            t = t.sub(ACCENTED) { m -> "{" + ACCENT_DECIDES.getValue(m.groupValues[1].lowercase()) + (if (m.groupValues[2].isEmpty()) "" else " Z") + "}" }
            t = buildString { for (c in t) if (c.code < 128) append(c) else append(plainLetter(c)) }
        }
        t = DIGIT_DASH.replace(t, "-")
        t = t.let { s -> s.sub(DAY_RANGE) { dayRange(it, s) } }
        t = buildString { for (c in t) append(SAME[c] ?: c) }
        written.clear()
        t = t.sub(BRACES, ::inlinePhones).replace('{', '(').replace('}', ')')
        t = t.sub(ADDRESS, ::address).replace("\u2192", " to ")
        t = EMOTICON.replace(EMOJI.replace(t, " "), " ")
        t = DOTS.replace(t, "\u2026")
        t = MINUS_SPACED.replace(t, " minus ")
        t = t.sub(MINUS_JOINED) { it.groupValues[1] + " minus " }
        t = DASHES.replace(t, "\u2014")
        t = WITHOUT.replace(t, " without ")
        t = WITH.replace(t, " with ")
        t = NOT_APPLICABLE.replace(t, " not applicable ").replace("'n'", " 'n ")
        if (HAS_COMPARISON.containsMatchIn(t)) t = markComparisons(t)
        if (t.any { it in '0'..'9' }) t = figures(t)
        return signs(t)
    }

    private fun figures(input: String): String {
        var t = input.sub(FORMULA_END) { it.value.dropLast(1) + FORMULA_SIGN }
        t = t.sub(CONTINENTAL, ::continental)
        t = t.sub(COMMA_AFTER_SIGN) { it.groupValues[1] + "." + it.groupValues[2] }
        t = t.sub(COMMA_BEFORE_SIGN) { it.groupValues[1] + "." + it.groupValues[2] }
        t = t.sub(MONEY) { money(it.g(1) != null || it.g(3) != null, it.groupValues[2], it.groupValues[4], it.g(5), it.g(6)) }
        t = t.sub(RANGE_BEFORE_SIGN) { it.groupValues[1] + " to " }
        t = t.sub(MONEY_AFTER) { money(it.g(1) != null, it.groupValues[4], it.groupValues[2], it.g(3), null) }
        t = t.sub(CENTS) { m -> " ${numberWords(m.groupValues[1])} ${if (m.groupValues[1] == "1") "cent" else "cents"} " }

        // Times of day, lengths of time, ratios
        t = t.sub(ZONE) { "${it.groupValues[1]} ${spelled(it.groupValues[2])}" }
        t = t.sub(DOT_TIME) { it.groupValues[1] + ":" + it.groupValues[2] }
        t = t.let { s -> s.sub(DOT_TIMES) { dotTimes(it, s) } }
        t = t.sub(CLOCK_RANGE) { it.groupValues[1] + " to " }
        t = t.let { s -> s.sub(RATIO) { ratio(it, s) } }
        t = t.let { s -> s.sub(TIME) { time(it, s) } }
        t = t.let { s -> s.sub(HOUR) { m -> " ${cardinal(m.groupValues[1])} " + halfDay(m, s, m.g(2), m.g(3)) } }

        // Dates
        val seen = SEEN_DATE.findAll(t).map { it.groupValues[1].toInt() to it.groupValues[2].toInt() }.filter { it != 24 to 7 }.toList()
        dayFirst = seen.any { (a, b) -> a > 12 && 12 >= b } && seen.none { (a, b) -> b > 12 && 12 >= a }
        dated = FULL_DATE.containsMatchIn(t)
        t = t.sub(ISO_DATE) { m -> date(m.groupValues[2].toInt(), m.groupValues[3].toInt(), m.groupValues[1]) ?: m.value }
        t = t.sub(ISO_SLASH) { m -> date(m.groupValues[2].toInt(), m.groupValues[3].toInt(), m.groupValues[1]) ?: m.value }
        t = t.sub(DOT_DATE, ::dotDate).sub(SLASH_DATE, ::slashDate).sub(MONTH_DAYS, ::daysOfMonth).sub(DAYS_MONTH, ::daysOfMonth)
        t = t.sub(MONTH_DAY) { m -> date(monthNumber(m.groupValues[1]), m.groupValues[2].toInt(), m.g(3)) ?: m.value }
        t = t.sub(DAY_MONTH, ::dayMonth)

        // Telephone numbers, versions, codes
        t = t.sub(PHONE_LONG, ::phone).sub(PHONE_SHORT, ::phone)
        t = t.sub(VERSION) { m ->
            " " + (m.g(1)?.let { spelled(it) + " " } ?: "") + m.groupValues[2].split('.').joinToString(" point ") { if (it.length > 2) digits(it) else numberWords(it) } +
                (m.g(3)?.let { " dash " + numberWords(it) } ?: "") + " "
        }
        t = t.sub(V_VERSION) { m -> " ${spelled(m.groupValues[1])} ${cardinal(m.groupValues[2])} point ${minor(m.groupValues[3])} " }
        t = t.sub(NAMED_VERSION) { m ->
            val g = m.groupValues
            "${g[1]}${g[2]}${cardinal(g[3])} point ${minor(g[4])}" + (if (m.g(5) != null) "${g[5]}${cardinal(g[6])} point ${minor(g[7])}" else "") + " "
        }
        t = t.let { s -> s.sub(CODE) { code(it, s) } }
        t = t.sub(SLASHED) { " " + digitGroups(it.groupValues[1].split('/')) + " " }
        t = t.let { s -> s.sub(GROUPED) { grouped(it, s) } }

        t = NEGATIVE.replace(t, " minus ")
        t = BY.replace(t, " by ")
        t = TIMES.replace(t, " times ")
        t = t.sub(CHAT_FORM, ::chatForm)
        t = t.sub(DECADE) { m -> " " + pluralOf(m.groupValues[1].let { if (it.length == 4) year(it.toInt()) else cardinal(it) }) + " " }
        t = t.sub(ORDINAL) { " ${ordinal(it.groupValues[1])} " }
        t = t.sub(LINES) { " ${pairs(it.groupValues[1].toInt())} ${spelled(it.groupValues[2])} " }
        t = t.sub(PERCENT) { " ${numberWords(it.groupValues[1])} percent " }
        t = t.sub(AREA_PLAIN, ::square)
        t = t.let { s -> s.sub(unit) { measure(it, s) } }
        t = t.sub(MIXED_FRACTION, ::mixedFraction)
        t = t.let { s -> s.sub(FRACTION) { fraction(it, s) } }
        t = t.sub(YEARS) { " ${year(it.groupValues[1].toInt())} to ${year(it.groupValues[2].toInt())} " }
        t = t.sub(RANGE) { " ${numberWords(it.groupValues[1])} to ${numberWords(it.groupValues[2])} " }
        t = t.sub(FACTOR) { " ${numberWords(it.groupValues[1])} times " }
        return POWER.replace(t, " to the power of ")
    }

    /** Letters that stand for something are named: "a=10", "b>a", "(k)". */
    private fun namedLetters(text: String): String {
        if (text.none { it in "=<>+*/^()≤≥≠≈×÷±" }) return text
        val plain = withoutAngles(text)
        val places = HashSet<Int>()
        for (re in LETTER_PLACES) for (m in re.findAll(plain)) places += m.groups[1]!!.range.first
        return if (places.isEmpty()) text else buildString { text.forEachIndexed { i, c -> if (i in places) append(spelled(c.uppercase())) else append(c) } }
    }

    /** Puts the mark for "is" after the first value of a comparison: "67 > 66", but not "for n > 4". */
    private fun markComparisons(text: String): String {
        val plain = withoutAngles(text)
        return text.sub(COMPARED) { m ->
            val before = plain.substring(0, m.range.first)
            val value = VALUE_BEFORE.find(before)
            if (plain[m.groups[2]!!.range.first] != m.groupValues[2][0] || value == null || !VALUE_AFTER.containsMatchIn(plain.substring(m.range.last + 1)))
                return@sub m.value
            var start = value.range.first
            if (value.value in ")]") {
                var depth = 0
                while (start >= 0) {
                    if (before[start] in ")]") depth++ else if (before[start] in "([") depth--
                    if (depth == 0) break
                    start--
                }
                while (start > 0 && (before[start - 1].isLetterOrDigit() || before[start - 1] in "_.")) start--
            }
            val word = lastWord.find(before.substring(0, maxOf(start, 0)).trimEnd())?.value?.lowercase()
            if (word != null && word !in CLAUSE_OPENERS) m.value else IS + m.value
        }
    }

    private fun compared(m: MatchResult, text: String, words: String): String {
        val marked = m.value[0] == IS || text.substring(0, m.range.first).trimEnd(' ').endsWith(IS)
        return " ${if (marked) "is " else ""}$words "
    }

    private fun joinedComparisons(text: String): String {
        val plain = withoutAngles(text)
        return text.sub(JOINED_COMPARISON) { m ->
            val before = text.substring(0, m.range.first).trimEnd(IS)
            val after = text.substring(m.range.last + 1)
            if (plain[m.range.first] != m.value[0] || !(FIGURE_BEFORE.containsMatchIn(before) || FIGURE_AFTER.containsMatchIn(after) ||
                    LETTER_BEFORE.containsMatchIn(before) && LETTER_AFTER.containsMatchIn(after))
            ) m.value else compared(m, text, if (m.value == "<") "less than" else "greater than")
        }
    }

    /** Signs, abbreviations and the numbers that are left. */
    private fun signs(input: String): String {
        var t = namedLetters(input)
        if ('<' in t || '>' in t) t = joinedComparisons(t)
        t = t.sub(SIZES) { " ${spelled(it.groupValues[1])} to ${spelled(it.groupValues[2])} " }
        t = HASH_NUMBER.replace(t, " number ")
        t = HASH_TAG.replace(t, " hashtag ")
        t = ABOUT.replace(t, " about ")
        t = t.let { s -> s.sub(COMPARISON_PAIR) { compared(it, s, COMPARISONS.getValue(it.groupValues[1])) } }
        t = TI.replace(t, " ${spelled("TI")}")
        t = t.sub(REF_NO) { it.groupValues[1] + "eference number" }
        if ('.' in t) t = t.let { s -> s.sub(DOTTED) { dotted(it, s) } }
        t = t.let { s -> s.sub(ABBREVIATION) { abbreviation(it, s) } }
        if (t.any { it in '0'..'9' }) {
            t = t.sub(GLUED, ::glued)
            t = t.let { s -> s.sub(NUMBER) { number(it, s) } }
        }
        t = LETTER_SLASH.replace(t, " ")
        t = t.let { s -> s.sub(COMPARISON) { compared(it, s, if ('<' in it.value) "less than" else "greater than") } }
        t = t.let { s ->
            s.sub(SYMBOL) { m ->
                val w = SYMBOL_WORDS.getValue(m.value[0])
                if (m.value in "≥≤≠") compared(m, s, w) else " $w "
            }
        }
        return t.replace(IS.toString(), "")
    }

    // ---- words ----

    /** What a word stretched for emphasis may stand for: "sooo", "goood", "offf". */
    private fun unstretched(w: String): List<String> {
        if (!THRICE.containsMatchIn(w)) return emptyList()
        fun cut(inside: Boolean, final: Boolean) = w.sub(STRETCH) { m ->
            m.groupValues[1].repeat(if (if (m.range.last + 1 == w.length) final else inside) 2 else 1)
        }
        val liked = DOUBLES.containsMatchIn(w) || w.all { it == 'm' } || STRETCH_END.replace(w) { it.groupValues[1] } == "to"
        return listOf(cut(true, liked), cut(true, !liked), cut(false, liked), cut(false, !liked)).distinct()
    }

    private fun chatWords(said: String, raw: String): List<EnglishToken> = if (said == "-") emptyList() else said.split(' ').map {
        if (it[0] == '*') EnglishToken(it.substring(1).lowercase(), raw = raw, spell = true) else EnglishToken(it.lowercase(), raw = it)
    }

    /** The word at [place] is a clause by itself: "k, thanks", not "i, j, k". */
    private fun reply(out: List<EnglishToken>, place: Int): Boolean {
        val marks = ArrayList<Char?>()
        for (step in intArrayOf(-1, 1)) {
            var i = place + step
            while (out.getOrNull(i)?.mark.let { it != null && it in "\"'()" }) i += step
            val t = out.getOrNull(i)
            if (t == null) { marks += null; continue }
            if (t.mark == null) return false
            marks += t.mark
            val beyond = out.getOrNull(i + step)
            if (t.mark == ',' && beyond != null && beyond.mark == null && beyond.text.length == 1 && beyond.text != "i") return false
        }
        return marks != listOf<Char?>(',', ',')
    }

    private fun wordTokens(raw: String, allCaps: Boolean, previous: String, following: Boolean, fresh: Boolean): List<EnglishToken> {
        val lower = raw.lowercase()
        val said = chat[lower]
        if (said != null && (raw.length > 1 || raw.isLow()) && lower !in replies) return chatWords(said, raw)
        val roman = ROMAN[raw]
        if (roman != null && previous.isNotEmpty() && previous[0].isUpperCase()) {
            val words = if (previous.lowercase() in CARDINAL_AFTER) cardinal(roman) else "the " + ordinal(roman)
            return words.split(' ').map { EnglishToken(it, raw = raw) }
        }
        val possessive = lower.endsWith("'s")
        val stem = if (possessive) raw.dropLast(2) else raw
        if (stem.length == 1 && stem[0].isLetter()) {
            // "A" is the article unless it labels something: "Plan A.", "vitamin A"
            val label = stem == "A" && previous.isNotEmpty() && (!following || !fresh && previous.lowercase() in LABELLED)
            return listOf(if (stem in "aAIi" && !possessive && !label) EnglishToken(stem.lowercase(), raw = raw) else EnglishToken(lower, raw = raw, spell = true))
        }
        if (stem.length > 2 && stem[0] in "SsZz" && lower.all { it == lower[0] } && (allCaps || !stem.isUp()))
            return listOf(EnglishToken(lower, raw = raw, phones = listOf(Phone(lower.take(1), 0))))
        if (stem.length in 2..5 && stem.all { it in 'A'..'Z' } && (!allCaps || !isWord(stem.lowercase())) && (stem in INITIALISMS || !isWord(stem.lowercase())))
            return listOf(EnglishToken(lower, raw = raw, spell = true))
        // iOS, macOS, eSIM: small letters, then capitals that are named
        val capitals = CAPITALS_LAST.matches(raw)
        if (capitals || !isWord(lower)) {
            if (!capitals) unstretched(lower).firstOrNull(isWord)?.let { return listOf(EnglishToken(it, raw = raw)) }
            val parts = camelWord.findAll(raw).map { it.value }.toList()
            if (parts.size > 1 && parts.joinToString("") == raw) {
                val out = ArrayList<EnglishToken>()
                for (p in parts) {
                    val named = capitals && p.isUp() && p in INITIALISMS
                    val spelled = p.length == 1 || named || p.isUp() && !isWord(p.lowercase())
                    val last = out.lastOrNull()
                    if (capitals && last != null && last.spell && (spelled || p == "'s")) out[out.lastIndex] = last.copy(text = last.text + p.lowercase(), raw = last.raw + p)
                    else out += EnglishToken(p.lowercase(), attach = out.isNotEmpty(), raw = p, spell = spelled)
                }
                return out
            }
        }
        return listOf(EnglishToken(lower, raw = raw))
    }

    fun tokens(input: String): List<EnglishToken> {
        val text = rewrite(input)
        val runs = LONG_RUN.findAll(text).map { it.value }.toList()
        val allCaps = runs.size >= 3 && runs.count { it.isUp() } >= 0.6 * runs.size
        val out = ArrayList<EnglishToken>()
        var attach = false
        var previous = ""
        var fresh = true
        val short = ArrayList<Int>()
        val replyAt = ArrayList<Int>()
        for (m in TOKEN.findAll(text)) {
            val before = text.getOrElse(m.range.first - 1) { ' ' }
            val end = m.range.last + 1
            if (m.g(5) != null) {
                attach = out.isNotEmpty() && out.last().mark == null && !before.isWhitespace() && end < text.length && text[end].isLetterOrDigit()
                continue
            }
            val new = ArrayList<EnglishToken>()
            val spelled = m.g(1)
            val given = m.g(2)
            var word = m.g(3)
            val number = m.g(4)
            if (spelled != null) new += EnglishToken(spelled.replace(" ", "").lowercase(), raw = spelled, spell = true)
            else if (given != null) written.getOrNull(given[0] - INLINE_BASE)?.let { (w, phones) -> new += EnglishToken(w.lowercase(), raw = w, phones = phones) }
            else if (word != null) {
                if (word[0] == '\'' && word.lowercase() !in LEADING_APOSTROPHE) {
                    out += EnglishToken("", mark = '\'')
                    word = word.substring(1)
                } else if (word[0] == '\'' && !isWord(word.lowercase())) word = word.substring(1)
                val rest = text.substring(end)
                new += wordTokens(word, allCaps, previous, LETTER_FOLLOWS.containsMatchIn(rest), fresh)
                previous = word
                if (word in HISS && new.size == 1 && (before.isWhitespace() || before in "\"'(") && HISS_END.containsMatchIn(rest)) short += out.size
                // A reply stands free: not "(k)", "/k/", and not before a colon
                if (word.lowercase() in replies && (word.length > 1 || word.isLow()) && new.size == 1 && (before.isWhitespace() || before in "\"'") && REPLY_END.containsMatchIn(rest))
                    replyAt += out.size
            } else if (number != null) numberWords(number).split(' ').filter { it.isNotEmpty() }.mapTo(new) { EnglishToken(it, raw = number) }
            else {
                val c = m.value[0]
                if (c in MARKS) {
                    if (!(c == '\'' && before.isLetterOrDigit() && end < text.length && text[end].isLetterOrDigit())) out += EnglishToken("", mark = c)
                    if (c in ".!?;…") fresh = true
                    attach = false
                    continue
                }
            }
            if (new.isNotEmpty() && attach) new[0] = new[0].copy(attach = true)
            out += new
            attach = false
            fresh = fresh && new.isEmpty()
        }
        // "Ss!" and "Sh, ss, tsk" are a hiss; beside an ordinary word the two letters stay letters
        for (place in short) {
            fun joins(i: Int) = out.getOrNull(i).let { it != null && (it.mark == null || it.mark in "\"'()") }
            var first = place
            var last = place
            while (joins(first - 1)) first--
            while (joins(last + 1)) last++
            if ((first..last).all { i -> out[i].let { t -> t.mark != null || t.text in SOUNDS || t.phones != null && t.text.toSet().size == 1 } })
                out[place] = out[place].copy(phones = listOf(Phone(out[place].text.take(1), 0)))
        }
        for (place in replyAt.reversed()) if (reply(out, place)) {
            val raw = out.removeAt(place).raw
            out.addAll(place, chatWords(chat.getValue(raw.lowercase()), raw))
        }
        return out
    }

    companion object {
        // Private characters that carry decisions through the passes: letters to name stand between
        // SPELL and END, a pronunciation from the text is one character between two INLINE
        private const val SPELL = '\uE000'
        private const val END = '\uE001'
        private const val INLINE = '\uE003'
        private const val FORMULA_SIGN = '\uE004'
        private const val ANGLE_MARK = '\uE005'
        private const val IS = '\uE006'
        private const val INLINE_BASE = '\uE100'
        const val MARKS = ",.?!;:\"'()—…"

        private fun words(s: String) = s.split(' ').filter { it.isNotEmpty() }.toSet()
        private fun MatchResult.g(i: Int): String? = groups[i]?.value
        private fun String.isUp() = any { it.isUpperCase() } && none { it.isLowerCase() }
        private fun String.isLow() = any { it.isLowerCase() } && none { it.isUpperCase() }
        private fun spelled(letters: String) = "$SPELL$letters$END"
        private fun int(s: String): Long = s.toLongOrNull() ?: Long.MAX_VALUE

        /**
         * A Python pattern as one that means the same on the JVM and on Android: \w and \b know all
         * letters, \d is 0-9, and signs inside brackets are escaped (each platform gives some a meaning).
         */
        internal fun rx(p: String, ignoreCase: Boolean = false): Regex {
            val w = "\\p{L}\\p{N}_"
            val s = StringBuilder()
            var inside = false
            var i = 0
            while (i < p.length) {
                val c = p[i++]
                if (c == '\\') {
                    when (val n = p[i++]) {
                        'w' -> s.append(if (inside) w else "[$w]")
                        'd' -> s.append(if (inside) "0-9" else "[0-9]")
                        'b' -> s.append("(?:(?<=[$w])(?![$w])|(?<![$w])(?=[$w]))")
                        else -> s.append(c).append(n)
                    }
                } else if (!inside && c == '[') {
                    inside = true
                    s.append(c)
                    if (p[i] == '^') s.append(p[i++])
                    if (p[i] == '-') { s.append("\\-"); i++ }
                } else if (inside && c == ']') {
                    inside = false
                    s.append(c)
                } else if (inside && (c in "[&:{}$#~^" || c == '-' && p[i] == ']')) s.append('\\').append(c)
                else s.append(c)
            }
            return if (ignoreCase) Regex(s.toString(), RegexOption.IGNORE_CASE) else Regex(s.toString())
        }

        private val ONES = ("zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen").split(' ')
        private val TENS = "twenty thirty forty fifty sixty seventy eighty ninety".split(' ')
        private val SCALES = listOf("thousand", "million", "billion", "trillion", "quadrillion", "quintillion")
        private val ORDINALS = mapOf("one" to "first", "two" to "second", "three" to "third", "five" to "fifth", "eight" to "eighth", "nine" to "ninth", "twelve" to "twelfth")
        private val MONTHS = "January February March April May June July August September October November December".split(' ')
        private val MONTH_NUMBER = MONTHS.withIndex().associate { (i, n) -> n.lowercase().take(3) to i + 1 }
        private val MONTH = MONTHS.joinToString("|") + "|Jan|Feb|Mar|Apr|Jun|Jul|Aug|Sept|Sep|Oct|Nov|Dec"
        private val DAY_NAMES = mapOf("mon" to "Monday", "tue" to "Tuesday", "wed" to "Wednesday", "thu" to "Thursday", "fri" to "Friday", "sat" to "Saturday", "sun" to "Sunday")
        private const val DAY = "Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday|Thurs|Thur|Tues|Mon|Tue|Wed|Thu|Fri|Sat|Sun"

        private val CURRENCY: Map<String, List<String>> = run {
            val dollar = listOf("dollar", "dollars", "cent", "cents")
            val pound = listOf("pound", "pounds", "penny", "pence")
            val euro = listOf("euro", "euros", "cent", "cents")
            val yen = listOf("yen", "yen", "", "")
            val rupee = listOf("rupee", "rupees", "paisa", "paise")
            mapOf(
                "$" to dollar, "£" to pound, "€" to euro, "¥" to yen, "₹" to rupee, "USD" to dollar, "EUR" to euro, "GBP" to pound, "JPY" to yen, "INR" to rupee,
                "CHF" to listOf("Swiss franc", "Swiss francs", "centime", "centimes"), "CAD" to listOf("Canadian dollar", "Canadian dollars", "cent", "cents"),
                "AUD" to listOf("Australian dollar", "Australian dollars", "cent", "cents"), "CNY" to listOf("yuan", "yuan", "", ""),
            )
        }
        private const val CODES = "USD|EUR|GBP|JPY|INR|CHF|CAD|AUD|CNY"
        private val SCALE_LETTER = mapOf("k" to "thousand", "m" to "million", "b" to "billion", "bn" to "billion", "t" to "trillion")
        private val SYMBOL_WORDS = mapOf(
            '&' to "and", '@' to "at", '+' to "plus", '=' to "equals", '%' to "percent", '×' to "times", '÷' to "divided by", '±' to "plus or minus", '©' to "copyright",
            '§' to "section", '°' to "degrees", '≥' to "greater than or equal to", '≤' to "less than or equal to", '≠' to "not equal to", '≈' to "approximately",
            '∞' to "infinity", '√' to "square root of", 'π' to "pi",
        )
        private val COMPARISONS = mapOf(">=" to "greater than or equal to", "<=" to "less than or equal to", "!=" to "not equal to")
        private val INITIALISMS = words("US IT AI ID UN EU UK LA AD BC AM PM OS PE PA MA LED SAT RIP ER")
        private val SOUNDS = words("sh shh ss zz hm hmm mm tsk psst pfft hmph psh pssh")
        private val HISS = words("Ss ss Zz zz")
        private val CLAUSE_OPENERS = words(
            "if elif while when whenever where whether that because since as and or but so then think thinks thought know knows say says said suppose assume means implies " +
                "hence thus therefore although though unless until once else also clearly obviously indeed here now again first next finally similarly otherwise however moreover",
        )
        private val SENTENCE_STARTERS = words(
            "the he she it i we they this that there but and in on at a an if when what why how who my our you then so now after before however",
        )
        private val YEAR_CONTEXT = words("in since by from until till before after during around circa of year early late mid summer winter spring fall autumn class")
        private val CARDINAL_AFTER = words("war chapter part book volume act scene section phase type class level stage title article appendix world")
        private val LABELLED = words("plan vitamin grade type option class section part team group exhibit appendix point model series hepatitis level")
        private val ROMAN = mapOf(
            "II" to 2, "III" to 3, "IV" to 4, "VI" to 6, "VII" to 7, "VIII" to 8, "IX" to 9, "XI" to 11, "XII" to 12, "XIII" to 13, "XIV" to 14, "XV" to 15, "XVI" to 16,
            "XVIII" to 18, "XX" to 20,
        )
        private val LEADING_APOSTROPHE = words("'em 'tis 'twas 'til 'cause 'bout 'round 'n")
        private val PHONE_WORDS = words("call dial ring phone telephone tel mobile cell fax hotline text sms whatsapp")
        private val PHONE_LINKS = words("to on at or us me him her them back")
        private val PIN_WORDS = words("code pin extension ext passcode password zip postcode cvv cvc otp")
        private val STRONG_WORDS = words("number id reference ref serial account tracking booking confirmation")
        private val WEAK_WORDS = words(
            "order ticket invoice case claim policy receipt transaction parcel shipment container payment reservation membership customer batch lot item job issue bug request",
        )
        private val LINK_WORDS = words("is was are were ends ending in with starts starting begins beginning")
        private val NOT_COUNTED = words(
            "is was has does goes ships arrives departs leaves shows needs blocks remains includes contains says reads starts ends closes opens runs takes comes this his its us " +
                "as yes plus minus less",
        )
        private val COUNTED = words("people men women children feet miles")
        private val NUMBERED = words(
            "ref reference serial account order invoice tracking part model phone tel fax id room flight case ticket policy licence license booking customer vat tax reg registration",
        )
        private val DATE_BEFORE = words(
            "on dated due until till by since from before after for shipped delivered arriving arrives arrive arrived expires expired ends ending starts starting begins beginning " +
                "monday tuesday wednesday thursday friday saturday sunday mon tue tues wed thu thur thurs fri sat sun",
        )
        private val CLASSIC_FRACTIONS = setOf(2, 3, 4, 5, 6, 8, 10, 16, 32, 64, 100)
        private val RATIO_WORDS = words("ratio ratios scale odds aspect mix split proportion")
        private val DURATION_WORDS = words("lasted took duration runtime recording video clip track lap pace length long")
        private val CLOCK_WORDS = words("window slot open opens opening hours shift session served service available booked appointment delivery arrive arrives arriving")
        private val CAPITAL_WORDS = words("IN ON AT TO OF BY OR IS AS IF NO SO WE HE MY ME DO GO UP AN AM PM BE IT US THE AND FOR BUT NOT ALL")
        private val SHORT_WORDS = words("my to in on of go up no do me we us it is at by be so or an as if he hi ok")
        private val ALSO_WORDS = words("mar sun sat jan dec max min est no")
        private val ADDRESS_ENDS = setOf("", "/", ":", "?", "#")
        private const val ZONES = "ET|CT|MT|PT|EST|EDT|CST|CDT|MST|MDT|PST|PDT|GMT|UTC|BST|CET|CEST|IST|AEST|AEDT|JST"
        private const val SIZE = "XXXL|XXL|XXS|XL|XS|S|M|L"
        private const val LENGTHS = "mm|cm|km|m|ft|in|inch|inches|feet|foot|metres?|meters?|yards?|yd|px|pixels?"
        private const val VERSIONED = "version|ver|release|firmware|patch|kernel|build|python|node|nodejs|ios|ipados|macos|watchos|tvos|android|" +
            "chrome|firefox|safari|java|php|ruby|rust|swift|kotlin|golang|django|rails|react|angular|vue|docker|" +
            "kubernetes|ubuntu|debian|fedora|windows|linux|postgres|postgresql|mysql|redis|numpy|pytorch|tensorflow|cuda|" +
            "xcode|gcc|clang|unity|minecraft|typescript|bluetooth|usb|hdmi|opengl|vulkan|directx|upgrade[ds]?|update[ds]?|downgrade[ds]?"
        private val SEPARATORS = mapOf(
            "." to "dot", "/" to "slash", "@" to "at", "-" to "dash", "_" to "underscore", ":" to "colon", "=" to "equals", "&" to "and", "+" to "plus",
        )
        private val ACCENT_DECIDES = mapOf(
            "résumé" to "R EH1 Z AH0 M EY2", "resumé" to "R EH1 Z AH0 M EY2", "exposé" to "EH2 K S P OW0 Z EY1", "rosé" to "R OW0 Z EY1", "pâté" to "P AA0 T EY1",
            "maté" to "M AA1 T EY2", "saké" to "S AA1 K EY2", "lamé" to "L AA0 M EY1",
        )
        private val LETTER_FORMS = mapOf('ß' to "ss", 'æ' to "ae", 'Æ' to "Ae", 'œ' to "oe", 'Œ' to "Oe", 'ø' to "o", 'Ø' to "O", 'đ' to "d", 'ł' to "l", 'Ł' to "L")
        private val SAME = HashMap<Char, Char>().apply {
            for (c in "\u2018\u2019\u201A\u201B`\u00B4") put(c, '\'')
            for (c in "\u201C\u201D\u201E\u201F\u00AB\u00BB") put(c, '"')
            for (c in "\u2013\u2015") put(c, '\u2014')
            put('[', '(')
            put(']', ')')
        }

        // ---- patterns, in the order of use ----

        private val firstWord = rx("^[A-Za-z']+")
        private val nextWord = rx("""^\s*([A-Za-z]+)""")
        private val wordOrDigit = rx("""^\s*([A-Za-z]+|\d)""")
        private val wordBefore = rx("""([A-Za-z]+)\.?\s+$""")
        private val capitalBefore = rx("""[A-Z][a-z]+\s+$""")
        private val word = rx("[A-Za-z]+")
        private val lastWord = rx("[A-Za-z']+$")
        private val clauseEnd = rx("""[.!?;…]\s|[()"]""")
        private val lettersOrDigits = rx("""[A-Za-z]+|\d+""")
        private val digitsLetters = rx("""\d+[A-Za-z]+""")
        private val ordinalForm = rx("""\d+(?:s|st|nd|rd|th)""")
        private val pluralEnd = rx("(?:[^s]s|people|men|women|children|feet|miles)$")
        private val modelName = rx("(?<![A-Za-z])([A-Z]{2,5}) $")
        private val addressPieces = rx("""[A-Za-z]+|\d+|.""")
        private val camel = rx("[A-Z]?[a-z]+|[A-Z]+(?![a-z])")
        private val camelWord = rx("[A-Z]?[a-z']+|[A-Z]+(?![a-z])")
        private val webStart = rx("""^(?:https?://)?(?:www\.)?""")
        private val decimal = rx("""\d+,\d{1,2}""")

        private const val SIGN_AFTER = """[$£€¥₹](?![\w$£€¥₹])|(?:$CODES)(?![A-Za-z])"""
        private const val HALF_DAY = """(?:\s?([AaPp])\.[Mm]\.?|\s?([AaPp])[Mm]\b)"""
        private const val CLOCK = """\d{1,2}:[0-5]\d(?:\s?[AaPp]\.?[Mm]\.?)?|\b\d{1,2}\s?[AaPp]\.?[Mm]\.?"""

        private val VULGAR = rx("""(?<![\d.,/])(?:(\d+)\s?)?([½⅓⅔¼¾⅕⅖⅗⅘⅙⅚⅐⅛⅜⅝⅞⅑⅒])""")
        private val AREA = rx("""(?<![\w.])(\d[\d,]*(?:\.\d+)?)\s?(km|cm|mm|m|ft|mi|yd|in)([²³])""")
        private val AREA_PLAIN = rx("""(?<![\w.])(\d[\d,]*(?:\.\d+)?)\s?(km|cm|mm|m|ft)([23])(?![\w])""")
        private val ACCENTED = rx("""\b(${ACCENT_DECIDES.keys.joinToString("|")})(s?)\b""", true)
        private val DIGIT_DASH = rx("""(?<=\d)–(?=\d)""")
        private val DAY_RANGE = rx("""\b($DAY|$MONTH)\b(\.?)\s?[-–]\s?($DAY|$MONTH)\b(\.?)""")
        private val BRACES = rx("""([A-Za-z']+)?\{([^{}]*)\}""")
        private val ADDRESS = rx(
            """((?:https?://|www\.)[^\s<>"']+)|([\w.+-]+@[\w-]+(?:\.[\w-]+)+)""" +
                """|((?<![\w@./-])(/?(?:[\w~-]+/)+)?([\w-]+(?:\.[\w-]+)*)\.([A-Za-z][A-Za-z0-9]{0,9})(?![\w-])(/[^\s<>"']*)?)""",
        )
        private val EMOJI = Regex("[\\x{1F000}-\\x{1FAFF}\\u2600-\\u27BF\\u2190-\\u21FF\\u2B00-\\u2BFF\\uFE0F\\u200D\\u20E3]+")
        private val EMOTICON = rx(
            """(?<![A-Za-z0-9])(?:[:;=]['^-]?[DPpOo3|/\\*\]\[}{><]+|[)(\]\[][-^']?[:;=]|<3+|</3|\^_?\^|-_-|[oO]_[oO]|>_<|T_T|\\o/|:'[()])(?![A-Za-z0-9])""" +
                """|[:;]['^-]?[)(]+|(?<![A-Za-z0-9)])=['^-]?[)(]+|=['^-]?[)(]+(?![A-Za-z0-9(.$-])|(?<=[A-Za-z]{2})<3+(?![.,]?\d)""",
        )
        private val DOTS = rx("""\.{3,}""")
        private val MINUS_SPACED = rx("""(?<=\d)\s-\s(?=\d[\d.,]*\s?=)""")
        private val MINUS_JOINED = rx("""(?<![\d.,/-])(\d[\d.,]*)-(?=\d[\d.,]*=)""")
        private val DASHES = rx("""-{2,}|\s-\s""")
        private val WITHOUT = rx("""\bw/o\b""", true)
        private val WITH = rx("""\bw/(?=\s|$)""", true)
        private val NOT_APPLICABLE = rx("""\bn/a\b""", true)
        private val HAS_COMPARISON = rx("[<>≥≤≠]|!=")

        // "67 > 66" is said with "is"; "for n > 4" is not. A value is a figure, a single letter or a closing bracket
        private val COMPARED = rx("""([ \t]?)(>=|<=|!=|[<>≥≤≠])\1""")
        private val VALUE_BEFORE = rx("""(?:(?<![\w.,])\d[\d.,]*%?|(?<![\w'’.-])[A-Za-z]|[)\]])$""")
        private val VALUE_AFTER = rx("""^(?:[-+]?[$£€¥₹]?\d[\d.,]*%?(?!\w)|\.\d|[A-Za-z](?![\w'’])|[(\[])""")
        private val ANGLES = rx("""(?<![\w)$END$IS])<[A-Za-z0-9/!?][^<>(){}+*;|\n]*>|(?<=[\w$END$IS])<[^<>(){}+*;|\n]{1,80}>(?![\w$])|</?[A-Za-z][\w-]+/?>""")
        private val JOINED_COMPARISON = rx("""(?<=[\w)$END$IS])[<>](?=[\w($SPELL]|\.\d| minus \d)""")
        private val FIGURE_BEFORE = rx("""(?<![\w.,])\d[\d.,]*%?$""")
        private val FIGURE_AFTER = rx("""^(?:\d[\d.,]*%?(?!\w)|\.\d| minus \d)""")
        private val LETTER_BEFORE = rx("""(?:(?<![\w'’.])[A-Za-z]|[)$END])$""")
        private val LETTER_AFTER = rx("""^(?:[A-Za-z](?![\w'’])|[($SPELL])""")

        private const val SIGN = "[<>+*/^≤≥≠≈×÷±]"
        private const val SPACED_SIGN = " [<>+*≤≥≠≈×÷±] "
        private const val NO_PHRASE = """(?![\w'’-]|\s+(?!(?:and|or|then|if|when|where|while|for|is|are|was|but|so|in|to)\b)[A-Za-z])"""
        private val LETTER_PLACES = listOf(
            """(?<![\w'’.-])([Aakur])(?=$IS?\s?[<>!=]?=)""",
            """[<>!=]?=\s?([Aakur])$NO_PHRASE""",
            """(?<![\w'’.-])([Aakur])(?=$IS?$SIGN(?:[\w($]|\.\d))""",
            """(?<=[\w)$IS]$SIGN)(?<![Ww]/)([Aakur])(?![\w'’-])""",
            """(?<![\w'’.-])([Aakur])(?=$IS?$SPACED_SIGN(?:[A-Za-z]|\d[\d.,]*)(?![\w'’]))""",
            """(?<![\w'’.])(?:[A-Za-z]|\d[\d.,]*)$IS?$SPACED_SIGN([Aakur])$NO_PHRASE""",
            """(?<=\()([Aakur])(?=\)|, )""",
            """(?<=, )([Aakur])(?=\))""",
            """(?:(?<=\s)|^)([akur])(?=\)\s)""",
        ).map { rx(it) }

        // Figures
        private val FORMULA_END = rx(
            """(?<![\w$])(?<!\d\s)\$(?:(?=[^\s\d$.,;:!?)])[^$\n]{0,80}|(?=\d)[^$\n]{0,80}[=^_\\{}+*/<>][^$\n]{0,80}|(?=\s)[^$\n]{0,80}[=^_\\{}+*<>][^$\n]{0,80})\d\s?\$(?![\w$])""",
        )
        private val CONTINENTAL = rx("""(?<![\w.,])([1-9]\d{0,2}(?:\.\d{3})+),(\d{1,2})(?!\d|[.,]\d)""")
        private val COMMA_AFTER_SIGN = rx("""((?:[$£€¥₹]|(?<![A-Za-z])(?:$CODES))\s?-?\d+),(\d{1,2})(?!\d|[.,]\d)""")
        private val COMMA_BEFORE_SIGN = rx("""(?<![\w.,])(\d+),(\d{1,2})(?=\s?(?:%|$SIGN_AFTER))""")
        private val MONEY = rx(
            """(?:(?<![\w.])(-)\s?)?([$£€¥₹]|(?<![A-Za-z])(?:$CODES)(?![A-Za-z]))\s?(-)?(\d{1,3}(?:,\d{3})+|\d+)(?:\.(\d+))?""" +
                """(?:\s?(thousand|million|billion|trillion|bn|[kKmMbB])(?![A-Za-z]))?""",
        )
        private val RANGE_BEFORE_SIGN = rx("""(?<![\w.,-])(\d[\d,]*(?:\.\d+)?)-(?=\d[\d,]*(?:\.\d+)?\s?(?:$SIGN_AFTER))""")
        private val MONEY_AFTER = rx("""(?:(?<![\w.])(-)\s?)?(?<![\w.,^])(\d{1,3}(?:,\d{3})+|[1-9]\d{0,2}(?: \d{3})+|\d+)(?:\.(\d+))?\s?($SIGN_AFTER)""")
        private val CENTS = rx("""(?<![\w.])(\d[\d,]*(?:\.\d+)?)\s?¢""")
        private val ZONE = rx("""($CLOCK)\s($ZONES)\b""")
        private val DOT_TIME = rx("""(?<![\d.,:])(\d{1,2})\.([0-5]\d)(?=\s?[AaPp]\.?[Mm]\b)""")
        private val DOT_TIMES = rx("""(?<![\d.,:])(\d{1,2})\.(00|15|30|45)(\s?(?:to|until|till|and|[-—])\s?)(\d{1,2})\.(00|15|30|45)(?!\d|\.\d)""")
        private val CLOCK_RANGE = rx("""($CLOCK)\s?[-—]\s?(?=\d{1,2}(?::[0-5]\d|\s?[AaPp]\.?[Mm]\b))""")
        private val RATIO = rx("""(?<![\d:.,])(\d{1,3}):(\d{1,3}(?:,\d{3})+|\d+)(?![\d:]|[.,]\d)""")
        private val TIME = rx("""(?<![\d:])(\d{1,2}):([0-5]\d)(?::([0-5]\d))?$HALF_DAY?(?![\d:])""")
        private val HOUR = rx("""(?<![\d.:,])(\d{1,2})$HALF_DAY(?![A-Za-z])""")
        private val SEEN_DATE = rx("""(?<![\d/.])(\d{1,2})/(\d{1,2})(?:/(?:\d{4}|\d{2}))?(?![\d/])""")
        private val FULL_DATE = rx("""(?<![\d/])\d{1,2}/\d{1,2}/(?:\d{4}|\d{2})(?![\d/])""")
        private val ISO_DATE = rx("""(?<![\d-])(\d{4})-(\d{1,2})-(\d{1,2})(?![\d-])""")
        private val ISO_SLASH = rx("""(?<![\d/])(\d{4})/(\d{1,2})/(\d{1,2})(?![\d/])""")
        private val DOT_DATE = rx("""(?<![\d.])(\d{1,2})\.(\d{1,2})\.(\d{4})(?!\d|\.\d)""")
        private val SLASH_DATE = rx("""(?<![\d/])(\d{1,2})/(\d{1,2})/(\d{4}|\d{2})(?![\d/])""")
        private val MONTH_DAYS = rx("""\b($MONTH)\.?\s+(\d{1,2})(?:st|nd|rd|th)?\s?[-—]\s?(\d{1,2})(?:st|nd|rd|th)?(?:,?\s+(\d{4}))?(?![\d:])""")
        private val DAYS_MONTH = rx("""(?<![\d.,/:-])(\d{1,2})(?:st|nd|rd|th)?\s?[-—]\s?(\d{1,2})(?:st|nd|rd|th)?\s+($MONTH)\b(?:,?\s+(\d{4}))?""")
        private val MONTH_DAY = rx("""\b($MONTH)\.?\s+(\d{1,2})(?:st|nd|rd|th)?(?:,?\s+(\d{4}))?(?![\d:])""")
        private val DAY_MONTH = rx("""(?<![\d.,/:-])(\d{1,2})(?:st|nd|rd|th)?\s+($MONTH)\b(\.(?=\s+[a-z\d]))?(?:,?\s+(\d{4}))?""")
        private val PHONE_LONG = rx("""(?<![\d-])(?:\+?(1)[-.\s])?\(?(\d{3})\)?[-.\s](\d{3})[-.\s](\d{4})(?![\d-])""")
        private val PHONE_SHORT = rx("""(?<![\w.,-])(\d{3})-(\d{4})(?![\w-])""")
        private val VERSION = rx("""(?<![\w.])([vV])?(\d+(?:\.\d+){2,})(?:-(\d+)(?![\w-]|\.\d))?(?![\w])""")
        private val V_VERSION = rx("""(?<![\w.])([vV])(\d+)\.(\d{2,3})(?!\d|\.\d|\w)""")
        private val NAMED_VERSION = rx(
            """\b($VERSIONED)(\.?\s(?:(?:from|to)\s)?)(\d+)\.(\d{2,3})(?:(\s(?:to|or|and)\s)(\d+)\.(\d{2,3}))?(?!\d|\.\d|\s?%|\s(?:percent|million|billion)\b)""", true,
        )
        private val CODE = rx("""(?<![\w.,/-])(#)?([A-Za-z0-9]+(?:-[A-Za-z0-9]+)+)(?![\w-]|[.,]\d)""")
        private val SLASHED = rx("""(?<![\w.,/-])(\d+(?:/\d+){2,})(?![\w/]|[.,]\d)""")
        private const val CORE = """[A-Z0-9]*\d[A-Z0-9]*(?: [A-Z0-9]*\d[A-Z0-9]*)+"""
        private val GROUPED = rx("""(?<![\w.,:/#+-])(\+)?(?:([A-Z]{2}) ($CORE)(?: ([A-Z]{2})(?![\w]))?|($CORE))(?![\w]|[.,:/-]\d|\s?[%°])""")
        private val NEGATIVE = rx("""(?<![\w.])-(?=\d)""")
        private val BY = rx("""(?:(?<=\d)\s?[xX×]|×)\s?(?=\d[\d.,]*\s?(?:$LENGTHS)\b)""")
        private val TIMES = rx("""(?<=\d)\s[xX×]\s(?=\d)""")
        private val CHAT_FORM = rx("""(?<![\w/'])[A-Za-z0-9/]*[0-9/][A-Za-z0-9/]*(?![\w/'])""")
        private val DECADE = rx("""(?<![\w.])'?(\d{2}|\d{4})'?s\b""")
        private val ORDINAL = rx("""(?<![\w.])(\d+)(?:st|nd|rd|th)\b""")
        private val LINES = rx("""(?<![\w.])(144|240|360|480|540|576|720|900|1080|1440|2160|4320)([pi])\b""")
        private val PERCENT = rx("""(\d[\d,]*(?:\.\d+)?)\s?%""")
        private val MIXED_FRACTION = rx("""(?<![\d/.,-])(\d+) (\d)/(2|3|4|5|6|8|10|16)(?![\d/]|\.\d)""")
        private val FRACTION = rx("""(?<![\d/.])(\d+)/(\d+)(?![\d/]|\.\d)""")
        private val YEARS = rx("""(?<![\w.,-])(\d{4})[-–](\d{4})(?![\w.,-])""")
        private val RANGE = rx("""(?<![\w.,-])(\d+)[-–](\d+)(?![\w-]|[.,]\d)""")
        private val FACTOR = rx("""(?<![\w.])(\d+)x\b""")
        private val POWER = rx("""(?<=\d)\^(?=\d)""")

        // Signs
        private val SIZES = rx("""(?<![\w-])($SIZE)-($SIZE)(?![\w-])""")
        private val HASH_NUMBER = rx("""#(?=\d|[A-Z]{1,4}-?\d)""")
        private val HASH_TAG = rx("#(?=[A-Za-z])")
        private val ABOUT = rx("""~(?=\s?\d)""")
        private val COMPARISON_PAIR = rx("""(?<=[\w\s$END$IS])(>=|<=|!=)(?=[\w\s$SPELL])""")
        private val TI = rx("""(?<=\d) Ti\b""")
        private val REF_NO = rx("""\b([Rr])ef\.\s?[Nn]o\.(?=\s)""")
        private val DOTTED = rx("""\b((?:[A-Za-z]\.){2,})""")
        private val ABBREVIATION = rx("""\b([A-Za-z]{1,6})\b(\.?)(?![A-Za-z'’])""")
        private val GLUED = rx("""(?<![\w'.])(?=[A-Za-z0-9]*[A-Za-z])(?=[A-Za-z0-9]*\d)[A-Za-z0-9]+(?![\w']|\.\d)""")
        private val NUMBER = rx("""(?<![\w.])\d{1,3}(?:,\d{3})+(?:\.\d+)?|\d+(?:\.\d+)?|(?<![\w.])\.\d+""")
        private val LETTER_SLASH = rx("(?<=[A-Za-z])/(?=[A-Za-z])")
        private val COMPARISON = rx("""(?<=\d)$IS?\s?[<>]\s?(?=\d)|(?<=\s)[<>](?=\s)""")
        private val SYMBOL = rx("[${SYMBOL_WORDS.keys.joinToString("")}]")

        // Words
        private val THRICE = rx("""(.)\1\1""")
        private val STRETCH = rx("""(.)\1{2,}""")
        private val STRETCH_END = rx("""(.)\1{2,}$""")
        private val DOUBLES = rx("""([lfsz])\1\1+$""")
        private val CAPITALS_LAST = rx("[a-z]+(?:[A-Z][a-z]+)*[A-Z]{2,}(?:'s)?")
        private val LONG_RUN = rx("[A-Za-z]{2,}")
        private val TOKEN = rx("""$SPELL([A-Za-z ]+)$END|$INLINE(.)$INLINE|('?[A-Za-z]+(?:'[A-Za-z]+)*)|(\d+)|(-)|(\S)""")
        private val LETTER_FOLLOWS = rx("""^\s*[A-Za-z]""")
        private val HISS_END = rx("""^[.!?…,;:—"')]*(?:\s|$)""")
        private val REPLY_END = rx("""^(?:[.?…,;—]*["']?(?:\s|$)|!+["']?\s*$)""")

        // ---- numbers as words ----

        fun cardinal(n: Int): String = cardinal(n.toLong())

        private fun cardinal(n: Long): String = when {
            n < 20 -> ONES[n.toInt()]
            n < 100 -> TENS[(n / 10).toInt() - 2] + if (n % 10 != 0L) " " + ONES[(n % 10).toInt()] else ""
            n < 1000 -> ONES[(n / 100).toInt()] + " hundred" + if (n % 100 != 0L) " " + cardinal(n % 100) else ""
            else -> {
                val parts = ArrayList<String>()
                var rest = n
                var unit = 1_000_000_000_000_000_000L
                for (power in SCALES.indices.reversed()) {
                    if (rest >= unit) parts += cardinal(rest / unit) + " " + SCALES[power]
                    rest %= unit
                    unit /= 1000
                }
                if (rest != 0L) parts += cardinal(rest)
                parts.joinToString(" ")
            }
        }

        /** Of any length: from a thousand quintillion on it is read digit by digit. */
        fun cardinal(text: String): String {
            val s = text.trimStart('0').ifEmpty { "0" }
            return when {
                s.length <= 18 -> cardinal(s.toLong())
                s.length > 21 -> digits(s)
                else -> {
                    val rest = s.takeLast(18).toLong()
                    cardinal(s.dropLast(18).toLong()) + " quintillion" + if (rest != 0L) " " + cardinal(rest) else ""
                }
            }
        }

        fun ordinal(n: Int): String = ordinalOf(cardinal(n))

        fun ordinal(text: String): String = ordinalOf(cardinal(text))

        private fun ordinalOf(words: String): String {
            val last = words.substringAfterLast(' ')
            return words.dropLast(last.length) + (ORDINALS[last] ?: if (last.endsWith("y")) last.dropLast(1) + "ieth" else last + "th")
        }

        fun digits(text: String, zero: String = "zero"): String = text.filter { it in '0'..'9' }.map { if (it == '0') zero else ONES[it - '0'] }.joinToString(" ")

        fun year(n: Int): String {
            if (n !in 1000..2999) return cardinal(n)
            val high = n / 100
            val low = n % 100
            if (low == 0) return if (high % 10 == 0) cardinal(n) else cardinal(high) + " hundred"
            if (high == 20 && low < 10) return "two thousand " + ONES[low]
            return cardinal(high) + if (low < 10) " oh " + ONES[low] else " " + cardinal(low)
        }

        /** Two digits at a time, the way model numbers are read: 4070, 9001. */
        private fun pairs(n: Int): String {
            val high = n / 100
            val low = n % 100
            if (n !in 100..9999 || low == 0 && (high < 10 || high % 10 == 0)) return cardinal(n)
            if (low == 0) return cardinal(high) + " hundred"
            return cardinal(high) + if (low < 10) " oh " + ONES[low] else " " + cardinal(low)
        }

        fun numberWords(text: String): String {
            val s = text.replace(",", "")
            val whole = s.substringBefore('.')
            val fraction = s.substringAfter('.', "")
            if (fraction.isNotEmpty()) return (if (whole.isEmpty()) "" else cardinal(whole)) + " point " + digits(fraction)
            return if (whole.length > 1 && whole[0] == '0' || whole.length > 18) digits(whole) else cardinal(whole)
        }

        private fun duration(hours: Int, minutes: Int, seconds: Int): String {
            val parts = listOf(hours to "hour", minutes to "minute", seconds to "second").filter { it.first != 0 }
                .map { (n, name) -> "${cardinal(n)} $name${if (n == 1) "" else "s"}" }
            if (parts.size < 2) return parts.firstOrNull() ?: "zero seconds"
            return parts.dropLast(1).joinToString(", ") + " and " + parts.last()
        }

        private fun pluralOf(words: String) = if (words.endsWith("y")) words.dropLast(1) + "ies" else words + "s"

        private fun fractionWords(top: Int, bottom: Int, article: Boolean = false): String {
            val (one, many) = when (bottom) { 2 -> "half" to "halves"; 4 -> "quarter" to "quarters"; else -> ordinal(bottom).let { it to it + "s" } }
            if (top != 1) return "${cardinal(top)} $many"
            return (if (!article) "one " else if (one[0] in "aeiou") "an " else "a ") + one
        }

        /** The part after the point of a version: "12" twelve, "04" oh four. */
        private fun minor(part: String) = if (part[0] == '0') digits(part, "oh") else cardinal(part)

        /** Said as a number inside a code: one or two digits, or a round one. */
        private fun shortNumber(s: String) = s[0] != '0' && (s.length <= 2 || s.drop(1).all { it == '0' })

        private fun monthNumber(name: String) = MONTH_NUMBER.getValue(name.lowercase().take(3))

        /** "1,5" before a unit is one number; "1,250" is not. */
        private fun decimalComma(s: String) = if (decimal.matches(s)) s.replace(',', '.') else s

        private fun addressDigits(s: String) = when {
            s.length <= 2 && !(s.length == 2 && s[0] == '0') -> cardinal(s)
            s.length == 4 && s.toInt() in 1900..2099 -> year(s.toInt())
            else -> digits(s)
        }

        /** "café" is in the dictionary as "cafe"; digits of other scripts become 0-9. */
        private fun plainLetter(c: Char): String {
            if (c.isDigit()) return Character.getNumericValue(c).toString()
            if (!c.isLetter()) return c.toString()
            LETTER_FORMS[c]?.let { return it }
            val base = Unicode.normalize(c.toString(), Form.NFKD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
            return if (base.isNotEmpty() && base.all { it in 'a'..'z' || it in 'A'..'Z' }) base else c.toString()
        }

        /** The words just before [position] in the same clause. */
        private fun before(text: String, position: Int, count: Int = 4): List<String> =
            word.findAll(clauseEnd.split(text.substring(maxOf(0, position - 80), position)).last()).map { it.value.lowercase() }.toList().takeLast(count)

        /** What the words before a number say it is. */
        private fun identifier(text: String, position: Int): String? {
            val w = before(text, position)
            val last = w.lastOrNull() ?: return null
            if (last in PHONE_WORDS || last in PHONE_LINKS && w.dropLast(1).takeLast(2).any { it in PHONE_WORDS }) return "phone"
            var i = w.lastIndex
            while (i > 0 && w[i] in LINK_WORDS) i--
            return when {
                w[i] in PHONE_WORDS -> "phone"
                w[i] in PIN_WORDS -> "pin"
                w[i] in STRONG_WORDS -> "strong"
                w[i] in WEAK_WORDS -> "weak"
                last == "enter" -> "enter"
                else -> null
            }
        }

        /** Angle brackets that enclose something ("<b>", "Vec<u64>") become a mark; the others may compare. */
        private fun withoutAngles(input: String): String {
            var text = input
            while ('<' in text && '>' in text) {
                val marked = ANGLES.replace(text) { ANGLE_MARK + it.value.substring(1, it.value.length - 1) + ANGLE_MARK }
                if (marked == text) break
                text = marked
            }
            return text
        }
    }
}
