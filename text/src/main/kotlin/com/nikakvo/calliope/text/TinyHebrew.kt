// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Hebrew: numbers ported from hebrew-num2words 0.1.0, the reading of the answers of the model renikud from
// renikud-plus 0.6.0 (both Apache License 2.0). HebrewNormalizer.improved() is not part of the originals.
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/** Text rules of the voice noa: a small model (g2p.onnx) reads the letters, its sounds go to the voice as they are. */
internal class TinyHebrew(private val data: TinyData) : TinyFrontend(TinyTables.he) {
    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        for (part in parts(letters(HebrewNumbers.normalize(HebrewNormalizer.improved(text))))) {
            for (c in Unicode.normalize(read(part), Form.NFD)) when {
                c.isWhitespace() -> if (out.size > 0 && out.name(out.size - 1) != SP) out.add(SP)
                table.ids[c.toString()] != null -> out.add(c.toString())
            }
        }
        return out
    }

    /** Without vowel points: the model has never seen one. */
    private fun letters(text: String): String =
        points.replace(Unicode.normalize(text.map { GERESH[it] ?: it }.joinToString(""), Form.NFD), "").let { spaces.replace(it, " ").trim() }

    /** The model reads 2046 letters at once. */
    private fun parts(text: String): List<String> {
        if (text.length <= MAX_LETTERS) return listOf(text)
        val cut = text.lastIndexOf(' ', MAX_LETTERS).takeIf { it > 0 } ?: MAX_LETTERS
        return listOf(text.substring(0, cut)) + parts(text.substring(cut))
    }

    private fun read(text: String): String {
        if (text.none { it in 'א'..'ת' }) return text
        val ids = LongArray(text.length + 2) { i ->
            if (i == 0) 1L else if (i > text.length) 2L else NUMBERS[text[i - 1]]?.toLong() ?: 3L
        }
        val answer = data.logits("g2p", ids)
        fun consonant(i: Int) = CONSONANTS[answer[3 * (i + 1)].toInt().coerceIn(0, CONSONANTS.lastIndex)]
        fun vowel(i: Int) = VOWELS[answer[3 * (i + 1) + 1].toInt().coerceIn(0, VOWELS.lastIndex)]
        val out = StringBuilder()
        var at = 0
        while (at < text.length) {
            if (text[at].isWhitespace()) { out.append(text[at++]); continue }
            var end = at
            while (end < text.length && !text[end].isWhitespace()) end++
            // One stress in a word, on the vowel the model is most sure of
            val stressed = (at until end).filter { vowel(it).isNotEmpty() }.maxByOrNull { answer[3 * (it + 1) + 2] }
            for (i in at until end) {
                val c = text[i]
                if (c !in 'א'..'ת') {
                    if (c != '\'' && c != '"') out.append(c)
                    continue
                }
                val v = vowel(i)
                val mark = if (i == stressed) "\u02C8" else ""
                val last = i + 1 >= text.length || !text[i + 1].isLetter()
                if (c == 'ח' && last && v == "a") out.append(mark).append("aχ")
                else out.append(FOREIGN[c].takeIf { text.getOrNull(i + 1) == '\'' } ?: consonant(i)).append(mark).append(v)
            }
            at = end
        }
        return out.toString()
    }

    private companion object {
        const val MAX_LETTERS = 2046
        val CONSONANTS = "|b|v|d|h|z|χ|t|j|k|l|m|n|s|f|p|ts|tʃ|w|ʔ|ɡ|ʁ|ʃ|ʒ|dʒ".split('|')
        val VOWELS = "|a|e|i|o|u".split('|')
        val NUMBERS = HebrewTables.LETTERS.withIndex().filter { it.value != '\u0000' }.associate { (i, c) -> c to i + 5 }

        /** Letters with a geresh: sounds of foreign words. */
        val FOREIGN = mapOf('ץ' to "tʃ", 'צ' to "tʃ", 'ז' to "ʒ", 'ג' to "dʒ")
        val GERESH = mapOf('\u05F3' to '\'', '`' to '\'', '\u00B4' to '\'', '\u05F4' to '"')
        val points = Regex("[\u0591-\u05BD\u05BF\u05C1\u05C2\u05C4\u05C5\u05C7]")
        val spaces = Regex("\\s+")
    }
}

/** What the original leaves out or reads wrong: signs, units, short forms, long numbers, decimals, ranges, minus. */
internal object HebrewNormalizer {
    private val SIGNS = mapOf('₪' to "שקלים", '$' to "דולר", '€' to "אירו", '£' to "לירות שטרלינג")
    private const val N = "\\d{1,3}(?:,\\d{3})+|\\d+"
    private val signBefore = py("([₪\$€£]) ?((?:$N)(?:\\.\\d+)?)(?: (מיליון|מיליארד|אלף))?(?!\\w)")
    private val signBehind = py("(?<=\\d) ?([₪\$€£])|(?<=מיליון|מיליארד|אלף) ?([₪\$€£])")
    private val SHORT = ("ק\"מ=קילומטר ס\"מ=סנטימטר מ\"מ=מילימטר ק\"ג=קילו קמ\"ש=קילומטר-לשעה מ\"ר=מטר-רבוע ש\"ח=שקלים ד\"ר=דוקטור ארה\"ב=ארצות-הברית חו\"ל=חוץ-לארץ " +
        "עמ'=עמוד מס'=מספר פרופ'=פרופסור וכו'=וכולי וגו'=וגומר רח'=רחוב שד'=שדרות לפנה\"ס=לפני-הספירה לפסה\"נ=לפני-ספירת-הנוצרים בע\"מ=בעירבון-מוגבל")
        .split(' ').associate { it.substringBefore('=') to it.substringAfter('=').replace('-', ' ') }
    private val short = py("(?<!\\w)([ובהלמשכ]?)(${SHORT.keys.sortedByDescending { it.length }.joinToString("|")})(?!\\w)")
    private val long = py("(?<![\\w.,:/-])([1-9]\\d{4,8})(?![\\w:/-]|[.,]\\d)")
    private val code = Regex("(?:${HebrewTables.CODE_NOUNS.joinToString("|") { Regex.escape(it) }})[:.,]? *(?:\\S+ )?\$")
    private val decimal = py("(?<![\\w.,:/-])(\\d+)\\.(\\d{2,9})(?![\\w:/-]|[.,]\\d)(?! ?(?:שקל|דולר|אירו|יורו|לירות))")
    private val years = py("(?<![\\w.,:/])(1\\d{3}|20\\d{2}) ?[-\\u2013] ?(1\\d{3}|20\\d{2})(?![\\w:/-]|[.,]\\d)")
    private val minus = py("(?:(?<=[\\s(])|^)[-\\u2212](?=\\d)")
    private val hour = Regex("(?:שעה|שעון) \$")

    fun improved(text: String): String {
        var s = Unicode.normalize(text, Form.NFC).replace('\u05F4', '"').replace('\u05F3', '\'').replace('\u201D', '"').replace('\u201C', '"').replace('\u2019', '\'')
        s = s.replace('\u05BE', ' ').replace("\u2026", ".").replace(" \u2013 ", ", ").replace("\u2014", ", ").replace("&", " ו ")
        s = short.replace(s) { it.groupValues[1] + SHORT.getValue(it.groupValues[2]) }
        s = signBefore.replace(s) { m -> m.groupValues[2] + (if (m.groupValues[3].isEmpty()) "" else " " + m.groupValues[3]) + " " + SIGNS.getValue(m.groupValues[1][0]) }
        s = signBehind.replace(s) { m -> " " + SIGNS.getValue(m.value.trim()[0]) }
        s = years.replace(s) { "${it.groupValues[1]} עד ${it.groupValues[2]}" }
        s = minus.replace(s, "מינוס ")
        s = long.replace(s) { m -> if (code.containsMatchIn(s.substring(0, m.range.first))) m.value else m.value.reversed().chunked(3).joinToString(",").reversed() }
        s = decimal.replace(s) { m ->
            val (whole, part) = m.destructured
            if (hour.containsMatchIn(s.substring(0, m.range.first)) || whole.length > 4) m.value
            else HebrewNumbers.cardinal(whole.toLong(), whole == "1") + " נקודה " + HebrewNumbers.spell(part)
        }
        return s
    }
}

internal object HebrewNumbers {
    private const val TAIL = ".,!?;:\"')]…"
    private val token = Regex("^([\u0590-ת\"']{0,4})(-?)([0-9][0-9.,:/%-]*?)([.,!?;:\"')\\]…]*)$")
    private val prefix = Regex("^(?:[בכלמשו]?ה|[בכלמשוה])")
    private val run = Regex("[0-9]+")
    private val grouped = Regex("[0-9]{1,3}(?:,[0-9]{3})+")

    fun cardinal(n: Long, masculine: Boolean, construct: Boolean = false): String {
        if (n < 0) return "מינוס " + cardinal(-n, masculine, construct)
        if (n == 0L) return "אפס"
        if (construct && masculine && n in 2..10) return HebrewTables.MASC_CONSTRUCT[n.toInt()]
        if (construct && !masculine && n == 2L) return "שתי"
        val groups = ArrayList<String>()
        if (n >= 1000) groups += when (val k = n / 1000) {
            1L -> "אלף"
            2L -> "אלפיים"
            in 3..10 -> HebrewTables.MASC_CONSTRUCT[k.toInt()] + " אלפים"
            else -> cardinal(k, true) + " אלף"
        }
        var r = (n % 1000).toInt()
        if (r >= 100) {
            groups += HebrewTables.HUNDREDS[r / 100]
            r %= 100
        }
        val units = if (masculine) HebrewTables.MASC_UNITS else HebrewTables.FEM_UNITS
        if (r >= 20) groups += HebrewTables.TENS[r / 10] + if (r % 10 > 0) " ו" + units[r % 10] else ""
        else if (r >= 11) groups += (if (masculine) HebrewTables.MASC_TEENS else HebrewTables.FEM_TEENS)[r - 11]
        else if (r >= 1) groups += units[r]
        if (groups.size > 1 && groups.last().split(' ').none { it.startsWith("ו") }) groups[groups.lastIndex] = "ו" + groups.last()
        return groups.joinToString(" ")
    }

    fun spell(digits: String) = digits.map { HebrewTables.FEM_UNITS[it - '0'] }.joinToString(" ")

    /** Like the original for every length it can meet; a number no Long holds is spelled. */
    private fun number(digits: String, masculine: Boolean) = if (digits.length > 18) spell(digits) else cardinal(digits.toLong(), masculine)

    private fun ordinal(n: Int, masculine: Boolean) =
        if (n in 1..10) (if (masculine) HebrewTables.ORD_MASC else HebrewTables.ORD_FEM)[n] else cardinal(n.toLong(), masculine)

    private fun stripped(word: String): String {
        if (word.length <= 3) return word
        val s = prefix.replaceFirst(word, "")
        return if (s.length >= 2) s else word
    }

    private fun known(word: String): Boolean? = when (word) {
        in HebrewTables.FEM_NOUNS -> false
        in HebrewTables.MASC_NOUNS -> true
        else -> null
    }

    /** true masculine, false feminine, null: does not look like a counted noun. */
    private fun masculine(raw: String): Boolean? {
        val word = raw.trim { it in ".,!?;:\"'()[]—–-" }
        if (word.isEmpty()) return null
        val stem = stripped(word)
        for (w in listOf(word, stem)) {
            known(w)?.let { return it }
            if (w in HebrewTables.FEM_IM_PLURALS) return false
            if (w in HebrewTables.MASC_OT_PLURALS) return true
        }
        return if (stem.length < 3) null else if (stem.endsWith("ות")) false else if (stem.endsWith("ים")) true else null
    }

    private fun hour(h: Int): String = cardinal((h % 24).let { if (it == 0) 12 else if (it > 12) it - 12 else it }.toLong(), false)

    private fun time(h: Int, m: Int): String = when {
        m == 0 -> hour(h)
        m == 15 -> hour(h) + " ורבע"
        m == 30 -> hour(h) + " וחצי"
        m == 45 -> "רבע ל" + hour(h + 1)
        m < 30 -> hour(h) + " ו" + cardinal(m.toLong(), true)
        else -> cardinal(60L - m, true) + " ל" + hour(h + 1)
    }

    private fun date(d: Int, m: Int, year: String?) =
        cardinal(d.toLong(), true) + " ב" + HebrewTables.MONTHS[m - 1] + if (year == null) "" else " " + number(year, false)

    private fun decimal(whole: String, part: String, masculine: Boolean): String {
        if (part == "5") return if (whole.all { it == '0' }) "חצי" else number(whole, masculine) + " וחצי"
        val one = whole.trimStart('0') == "1"
        if (part.length == 2) return number(whole, one) + " " + number(part, false)
        return number(whole, one) + " נקודה " + spell(part)
    }

    private fun base(words: List<String>, back: Int = 1) = words.getOrNull(words.size - back)?.trim { it in "$TAIL-" }.orEmpty()

    private fun isCode(before: List<String>): Boolean {
        val from = before.indexOfLast { w -> w.any { it in '0'..'9' } } + 1
        return before.subList(from, before.size).takeLast(3).map { w -> w.trim { it in "$TAIL-" } }.any { it in HebrewTables.CODE_NOUNS || stripped(it) in HebrewTables.CODE_NOUNS }
    }

    private fun isMonth(next: String?): Boolean {
        val w = next?.trim { it in TAIL } ?: return false
        return w in HebrewTables.DAY_OF_MONTH_CUES || w in HebrewTables.MONTHS || w.isNotEmpty() && w[0] in "בלמה" && w.substring(1) in HebrewTables.MONTHS
    }

    private fun integer(digits: String, pre: String, before: List<String>, next: String?): String {
        if (digits.length >= 5 || digits.length >= 3 && isCode(before) || digits.length > 1 && digits[0] == '0') return spell(digits)
        val n = digits.toInt()
        val prev = base(before)
        if (prev in HebrewTables.YEAR_CUES) return cardinal(n.toLong(), false)
        if (n in 1..31 && isMonth(next)) return cardinal(n.toLong(), true)
        val stem = if (prev in HebrewTables.ORDINAL_NOUNS) prev else stripped(prev)
        if (pre.endsWith("ה") && n <= 999) return if (n == 0) "אפס" else ordinal(n, known(stem) ?: masculine(prev) ?: true)
        if (stem in HebrewTables.ORDINAL_NOUNS && n <= 10) return if (n == 0) "אפס" else ordinal(n, known(stem) ?: true)
        next?.let(::masculine)?.let { return cardinal(n.toLong(), it, n == 2) }
        if ((pre in setOf("ב", "מ", "ל") || prev == "עד" || prev == "ועד" || prev in HebrewTables.HOUR_CUES || base(before, 2) in HebrewTables.HOUR_CUES) && n <= 24 && !isCode(before)) return hour(n)
        return cardinal(n.toLong(), n == 1)
    }

    private fun body(s: String, pre: String, before: List<String>, next: String?): String? {
        if (s.endsWith("%")) {
            var core = s.dropLast(1)
            if (grouped.matches(core)) core = core.replace(",", "")
            val tail = if (next?.trim { it in TAIL } in setOf("אחוז", "אחוזים")) "" else " אחוז"
            val whole = core.substringBefore('.')
            if (!run.matches(whole)) return null
            if ('.' !in core) return number(core, true) + tail
            val part = core.substringAfter('.')
            return if (run.matches(part)) decimal(whole, part, true) + tail else null
        }
        Regex("([0-9]{1,2}):([0-9]{2})").matchEntire(s)?.let { return time(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
        Regex("([0-9]{1,2})/([0-9]{1,4})").matchEntire(s)?.let { m ->
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toInt()
            HebrewTables.FRACTIONS["$a/$b"]?.let { return it }
            return if (b in 1..12 && a in 1..31) date(a, b, null) else cardinal(a.toLong(), false) + " " + cardinal(b.toLong(), false)
        }
        if ('-' in s) {
            val g = s.split('-')
            if (g.all { run.matches(it) }) return when {
                g.size == 2 && g.all { it.length <= 2 } -> g.joinToString(" ") { number(it, false) }
                g[0] == "1" && g[1].length == 3 -> "אחד " + g.drop(1).joinToString(" ") { number(it, false) }
                else -> g.joinToString(" ") { spell(it) }
            }
        }
        val gender = next?.let(::masculine)
        if (grouped.matches(s)) {
            val digits = s.replace(",", "")
            if (digits.length > 18) return spell(digits)
            val n = digits.toLong()
            if (n < 1_000_000) return cardinal(n, gender ?: true)
            val head = n / 1_000_000
            val word = if (head == 1L) "מיליון" else cardinal(head, true, true) + " מיליון"
            return if (n % 1_000_000 == 0L) word else word + " " + cardinal(n % 1_000_000, gender ?: true)
        }
        Regex("([0-9]{1,2})\\.([0-9]{1,2})\\.([0-9]{4})").matchEntire(s)?.let { m ->
            val (d, mo, y) = m.destructured
            if (d.toInt() in 1..31 && mo.toInt() in 1..12) return date(d.toInt(), mo.toInt(), y)
        }
        Regex("([0-9]{1,2})\\.([0-9]{4})").matchEntire(s)?.let { m ->
            val month = m.groupValues[1].toInt()
            if (month in 1..12) return "ב" + HebrewTables.MONTHS[month - 1] + " " + number(m.groupValues[2], false)
        }
        Regex("([0-9]+)\\.([0-9]+)").matchEntire(s)?.let { m ->
            val (whole, part) = m.destructured
            val clock = base(before) in HebrewTables.HOUR_CUES
            if (!clock && pre in setOf("ב", "ל", "ה") && part.length <= 2 && part.toInt() in 1..12 && whole.trimStart('0').length in 1..2 && whole.toLong() in 1..31 && gender == null) return date(whole.toInt(), part.toInt(), null)
            if (clock && part.length == 2 && whole.length <= 9) return time(whole.toInt(), part.toInt())
            return decimal(whole, part, gender ?: false)
        }
        if (run.matches(s)) return integer(s, pre, before, next)
        return run.replace(s) { number(it.value, false) }
    }

    fun normalize(text: String): String {
        if (text.none { it in '0'..'9' }) return text
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return words.mapIndexed { i, w ->
            if (w.none { it in '0'..'9' }) w else {
                val m = token.matchEntire(w)
                if (m == null) run.replace(w) { number(it.value, false) }
                else body(m.groupValues[3], m.groupValues[1], words.subList(0, i), words.getOrNull(i + 1))?.let { m.groupValues[1] + it + m.groupValues[4] } ?: w
            }
        }.joinToString(" ")
    }
}
