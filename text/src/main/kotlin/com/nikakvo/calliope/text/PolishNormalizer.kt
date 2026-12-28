// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Polish number and abbreviation rules of the TinyVoca voice, ported from "wymowa" in
// https://github.com/adamo1139/mikolai-tts-tyci (Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

internal object PolishNumbers {
    private val ONES = ("zero jeden dwa trzy cztery pięć sześć siedem osiem dziewięć dziesięć jedenaście dwanaście trzynaście czternaście piętnaście szesnaście " +
        "siedemnaście osiemnaście dziewiętnaście").split(' ')
    private val TENS = "  dwadzieścia trzydzieści czterdzieści pięćdziesiąt sześćdziesiąt siedemdziesiąt osiemdziesiąt dziewięćdziesiąt".split(' ')
    private val HUNDREDS = " sto dwieście trzysta czterysta pięćset sześćset siedemset osiemset dziewięćset".split(' ')
    private val SCALES = listOf(1_000_000_000L to "miliard miliardy miliardów", 1_000_000L to "milion miliony milionów", 1000L to "tysiąc tysiące tysięcy")
        .map { it.first to it.second.split(' ') }
    private val ORDINAL_ONES = ("zerowy pierwszy drugi trzeci czwarty piąty szósty siódmy ósmy dziewiąty dziesiąty jedenasty dwunasty trzynasty czternasty piętnasty " +
        "szesnasty siedemnasty osiemnasty dziewiętnasty").split(' ')
    private val ORDINAL_TENS = "  dwudziesty trzydziesty czterdziesty pięćdziesiąty sześćdziesiąty siedemdziesiąty osiemdziesiąty dziewięćdziesiąty".split(' ')
    private val ORDINAL_HUNDREDS = " setny dwusetny trzechsetny czterechsetny pięćsetny sześćsetny siedemsetny osiemsetny dziewięćsetny".split(' ')
    private val THOUSANDS = "  dwu trzy cztero pięcio sześcio siedmio ośmio dziewięcio".split(' ')

    /** The form of a noun after [n]: jeden dom, dwa domy, pięć domów. */
    fun plural(n: Long, forms: List<String>): String = when {
        n == 1L -> forms[0]
        n % 10 in 2..4 && n % 100 !in 12..14 -> forms[1]
        else -> forms[2]
    }

    fun cardinal(n: Long): String {
        if (n < 20) return ONES[n.toInt()]
        val out = ArrayList<String>()
        var rest = n
        for ((value, forms) in SCALES) if (rest >= value) {
            val count = rest / value
            rest %= value
            out += if (count == 1L) forms[0] else "${cardinal(count)} ${plural(count, forms)}"
        }
        var r = rest.toInt()
        if (r >= 100) { out += HUNDREDS[r / 100]; r %= 100 }
        if (r >= 20) { out += TENS[r / 10]; r %= 10 }
        if (r > 0) out += ONES[r]
        return out.joinToString(" ")
    }

    fun digits(s: String): String = s.map { ONES[it - '0'] }.joinToString(" ")

    /** Too long for an amount: digit by digit. */
    fun cardinal(s: String): String = if (s.length > 15) digits(s) else cardinal(s.toLong())

    /** [form]: ending after a hard and after a soft stem. */
    enum class Form(val hard: String, val soft: String) {
        M_NOM("y", "i"), M_GEN("ego", "iego"), M_LOC("ym", "im"), F_NOM("a", "a"), F_GEN("ej", "iej"), F_LOC("ej", "iej"), F_INST("ą", "ą"), F_ACC("ą", "ą")
    }

    private fun decline(word: String, form: Form): String {
        val soft = word.endsWith("i")
        val stem = word.dropLast(1)
        val end = if (soft) form.soft else form.hard
        return stem + (if (soft && (end == "a" || end == "ą") && stem.last() !in "gk") "i" else "") + end
    }

    fun ordinal(n: Int, form: Form = Form.M_NOM): String {
        val low = n % 100
        if (low == 0 && n > 0) {
            if (n % 1000 == 0) return decline((if (n < 10000) THOUSANDS[n / 1000] else cardinal(n / 1000L)) + "tysięczny", form)
            return (if (n >= 1000) cardinal(n - n % 1000L) + " " else "") + decline(ORDINAL_HUNDREDS[n % 1000 / 100], form)
        }
        val out = ArrayList<String>()
        if (n > low) out += cardinal(n - low.toLong())
        if (low < 20) out += decline(ORDINAL_ONES[low], form)
        else {
            out += decline(ORDINAL_TENS[low / 10], form)
            if (low % 10 > 0) out += decline(ORDINAL_ONES[low % 10], form)
        }
        return out.joinToString(" ")
    }
}

/** Numbers, dates, times, money, units, abbreviations and capital letters in words. */
internal object PolishNormalizer {
    private const val U = "A-ZĄĆĘŁŃÓŚŹŻ"
    private const val L = "a-ząćęłńóśźż"
    private const val NUMBER = """\d+(?:[,.]\d+)?"""
    private const val WORD = """[\p{L}\p{Nl}\p{No}]"""

    /** Set around numbers behind a preposition while they are declined. */
    private const val MARK = '\uE000'
    private const val NOUN = '\uE001'

    private val MONTHS = "stycznia lutego marca kwietnia maja czerwca lipca sierpnia września października listopada grudnia".split(' ')
    private val F = PolishNumbers.Form.entries.associateBy { it.name }
    private val HOUR_CASE = mapOf("o" to "LOC", "po" to "LOC", "od" to "GEN", "do" to "GEN", "około" to "GEN", "przed" to "INST", "między" to "INST", "za" to "INST", "na" to "ACC")
        .mapValues { F.getValue("F_" + it.value) }
    private val HOUR = mapOf("F_LOC" to "godzinie", "F_GEN" to "godziny", "F_INST" to "godziną", "F_ACC" to "godzinę", "F_NOM" to "godzina").mapKeys { F.getValue(it.key) }
    private val NEEDS_NAME = setOf("im.", "ul.", "al.", "pl.", "os.", "gen.", "ks.", "św.")
    private val NEEDS_WORD = setOf("ok.", "por.", "str.", "pow.")
    private val SENTENCE_FINAL = setOf("itd.", "itp.", "cdn.", "tys.", "proc.", "jw.", "np.")
    private val STREETS = mapOf("ul." to listOf("ulica", "ulicy", "ulicy"), "al." to listOf("aleja", "alei", "alei"), "pl." to listOf("plac", "placu", "placu"), "os." to listOf("osiedle", "osiedla", "osiedlu"))
    private val STREET_LOCATIVE = setOf("na", "przy", "w", "we", "o", "po")
    private val STREET_GENITIVE = setOf("z", "ze", "do", "od", "spod", "koło", "obok", "u", "wzdłuż", "naprzeciwko")
    private val SIGNS = listOf("&" to " i ", "+" to " plus ", "=" to " równa się ", "@" to " małpa ", "%" to " procent ", "/" to " ", "\\" to " ", "*" to " ", "#" to " ", "_" to " ",
        "~" to " ", "^" to " ", "<" to " ", ">" to " ", "°" to " stopni ")

    private val GENITIVE = ("od ode do bez dla u około koło spod spode zza obok podczas według wśród spośród oprócz sprzed znad naprzeciw naprzeciwko wokół dookoła " +
        "powyżej poniżej z ze").split(' ').toSet()
    private val DATIVE = "dzięki ku przeciw przeciwko wbrew".split(' ').toSet()
    private val INSTRUMENTAL = "z ze przed nad pod za między pomiędzy".split(' ').toSet()
    private val LOCATIVE = "w we na o po przy".split(' ').toSet()
    private val PREPOSITIONS = GENITIVE + DATIVE + INSTRUMENTAL + LOCATIVE
    private val NOT_A_NOUN = "i a lub albo czy przecinek całe całych tysiąc tysiące tysięcy milion miliony milionów miliard miliardy miliardów".split(' ').toSet()
    private val FEW_TO_MANY = (PolishTables.units.values.map { it[1] to it[2] } + PolishTables.currencies.values.flatMap { listOf(it[1] to it[2], it[5] to it[6]) })
        .filter { it.first != it.second }.toMap()

    private fun any(words: Collection<String>) = words.sortedByDescending { it.length }.joinToString("|") { it.replace(".", "\\.").replace("$", "\\$") }

    private val dots = Regex("\\.{3,}")
    private val dashes = Regex("-{2,}|(?<=\\s)-(?=\\s)")
    private val innerApostrophe = py("""(?<=\w)'(?=\w)""")
    private val spaces = Regex("\\s+")
    private val end = Regex("\\s*$|\\s+[$U\"(]")
    private val markable = py("""(?<![\w\-])((?iu:${any(PREPOSITIONS + "ok.")})) (\d{1,3})(?![\d.,:/]\d|\d| \d{3}\b)(?!\s*(?:r\.|rok\w*|tys\.|mln|mld|${MONTHS.joinToString("|")})(?![$L]))""")
    private val feminineTwo = py("""(?<![\d.,$MARK])(\d{0,2}2)(?![\d.,:]\d|\d)(?= (?:$WORD+ )?(?:${any(PolishTables.feminine)})\b)""")
    private val phone = py("""(?<![\d,.])(?<!\d[ \-])(\+ ?48[ \-]?)?(\(?\d{2,3}\)?(?:[ \-]\d{2,3}){2,3}|\d{9})(?![ \-]?\d|[,.]\d)""")
    private val phoneCue = py("""(?:\b(?:tel|telefon\w*|numer\w*|nr|zadzwoń|dzwoń|dzwonić|komórk\w*|sms\w*|infolini\w*|faks\w*|fax|kontakt\w*|whatsapp)\b\.?:?\s*(?:\S+\s+){0,3})$""", ignoreCase = true)
    private val digitsRe = py("""\d+""")
    private val dotGroups = py("""\b\d{1,3}(?:\.\d{3})+\b(?!\.\d)""")
    private val spaceGroups = py("""(?<=\d) (?=\d{3}\b)""")
    private val date = py("""\b(\d{1,2})\.(\d{1,2})\.(\d{4})(\s*r\.)?""")
    private val writtenDate = py("""\b(\d{1,2})\s+(${MONTHS.joinToString("|")})(?:\s+(\d{3,4})(?:\s*(r\.|roku\b))?)?""")
    private val year = py("""\b([wW]\s+)?(\d{3,4})\s*(r\.|roku\b)""")
    private val time = py("""\b(?:([oO]|[oO]d|[dD]o|[pP]o|[pP]rzed|[oO]koło|[mM]iędzy|[zZ]a|[nN]a)\s+)?(?:(godz\.|godzinie|godziny|godziną|godzina)\s*)?(\d{1,2})([.:])(\d{2})\b""")
    private val moneyBefore = py("""(\$|€)\s?(\d+(?:[,.]\d{1,2})?)\b""")
    private val money = py("""(\d+(?:[,.]\d{1,2})?)\s?(zł|PLN|€|EUR|euro|\$|USD)(?![$L])""")
    private val percent = py("""($NUMBER)\s?%""")
    private val unit = py("""($NUMBER)\s?(${any(PolishTables.units.keys)})(?![${L}A-Z])""")
    private val romanCentury = py("""\b([wW]\s+)?([IVXLC]+)\s+(w\.|wieku|wiekiem|wiek)(?![$L])""")
    private val romanName = py("""(\b[$U][$L]{2,})[ \t]+([IVX]+)\b""")
    private val dotDecimal = py("""(?<![\d,])(\d+)\.(\d+)\b""")
    private val digitWord = py("""(?<=\d)-(?=[$L])""")
    private val negative = py("""(?:(?<=\s)|^)-(?=\d)""")
    private val plain = py("""\d+(?:,\d+)?""")
    private val abbreviations = PolishTables.abbreviations.map { (short, long) ->
        Triple(short, long, py("""(?<![\w.])(?iu:${short.replace(".", "\\.")})""" + (if (short.endsWith(".")) "" else "\\.?") + """(?!\w)"""))
    }
    private val before = Regex("(\\S+)\\s*$")
    private val sentenceStart = Regex("(^|[.!?…]\\s*)$")
    private val nameFollows = Regex("\\s+[$U]")
    private val wordFollows = Regex("\\s+$MARK?[$L]")
    private val acronym = py("""(?<![\w|ˈ])([$U]{2,})(?:-([$L]+))?(?!\w)""")
    private val hyphens = py("""[\w|ˈ]+(?:-[\w|ˈ]+)+""")
    private val afterPreposition = PolishTables.cases.keys.let { n ->
        py("""(?<![\w\-])($WORD+) $MARK((?:(?:${any(n)}) )*(?:${any(n)}|jeden))\b(?=((?: $WORD+){0,2}))""")
    }
    private val nounRe = py("""$NOUN ([\w]+)""")

    private fun sentenceEnds(s: CharSequence, at: Int) = end.matchesAt(s, at)

    fun normalize(text: String): String {
        val b = StringBuilder(text.length)
        for (c in Unicode.normalize(text, Form.NFKC)) when (c) {
            '\u2018', '\u2019', '\u201A', '\u201B', '`', '\u00B4' -> b.append('\'')
            '\u201C', '\u201D', '\u201E', '\u201F', '\u00AB', '\u00BB' -> b.append('"')
            '\u2013', '\u2015' -> b.append('\u2014')
            '[', '{' -> b.append('(')
            ']', '}' -> b.append(')')
            '\u00A0', '\u2009', '\u202F', '|' -> b.append(' ')
            'ˈ', MARK, NOUN -> {}
            else -> b.append(c)
        }
        var s = dashes.replace(dots.replace(b, "\u2026"), "\u2014")
        s = innerApostrophe.replace(s, "")
        val hasDigits = s.any { it in '0'..'9' }
        if (hasDigits) s = numbers(s)
        s = romans(s)
        if (hasDigits) s = plainNumbers(s)
        s = abbreviate(s)
        s = acronym.replace(s, ::acronym)
        s = hyphens.replace(s) { PolishTables.words[it.value.lowercase()] ?: it.value.replace('-', ' ') }
        for ((sign, words) in SIGNS) s = s.replace(sign, words)
        s = spaces.replace(s, " ").trim()
        return if (MARK in s) cases(s) else s
    }

    private fun numbers(text: String): String {
        var s = markable.replace(text) { "${it.groupValues[1]} $MARK${it.groupValues[2]}" }
        s = feminineTwo.replace(s) { m ->
            val n = m.value.toLong()
            if (n % 100 == 12L) m.value else (PolishNumbers.cardinal(n).split(' ').dropLast(1) + "dwie").joinToString(" ")
        }
        s = phones(s)
        s = dotGroups.replace(s) { it.value.replace(".", "") }
        s = spaceGroups.replace(s, "")
        s = dates(s)
        s = year.let { re -> val t = s; re.replace(t) { m ->
            val w = m.groupValues[1]
            w + PolishNumbers.ordinal(m.groupValues[2].toInt(), if (w.isEmpty()) PolishNumbers.Form.M_GEN else PolishNumbers.Form.M_LOC) + " roku" +
                if (m.groupValues[3] == "r." && sentenceEnds(t, m.range.last + 1)) "." else ""
        } }
        s = time.replace(s, ::time)
        s = moneyBefore.replace(s) { money(it.groupValues[2], it.groupValues[1]) }
        s = money.replace(s) { money(it.groupValues[1], it.groupValues[2]) }
        s = percent.replace(s) { decimal(it.groupValues[1]) + " procent" }
        val t = s
        return unit.replace(t) { m ->
            val v = m.groupValues[1]
            val name = m.groupValues[2]
            val forms = PolishTables.units.getValue(name)
            val words = if (',' in v || '.' in v) "${decimal(v)} ${forms[3]}" else "${PolishNumbers.cardinal(v)} ${plural(v, forms)}"
            words + if (name.endsWith(".") && sentenceEnds(t, m.range.last + 1)) "." else ""
        }
    }

    private fun plural(v: String, forms: List<String>) = if (v.length > 15) forms[2] else PolishNumbers.plural(v.toLong(), forms)

    /** "3,05" -> trzy przecinek zero pięć */
    private fun decimal(value: String): String {
        val v = value.replace('.', ',')
        val part = v.substringAfter(',', "")
        val rest = part.trimStart('0')
        return PolishNumbers.cardinal(v.substringBefore(',')) +
            if (part.isEmpty()) "" else " przecinek " + (List(part.length - rest.length) { "zero" } + listOfNotNull(if (rest.isEmpty()) null else PolishNumbers.cardinal(rest))).joinToString(" ")
    }

    private fun phones(text: String): String = phone.replace(text) { m ->
        val body = m.groupValues[2]
        val groups = digitsRe.findAll(body).map { it.value }.toList()
        val at = m.range.first
        val sure = m.groupValues[1].isNotEmpty() || '-' in body || '(' in body
        if (groups.sumOf { it.length } != 9 || !sure && !phoneCue.containsMatchIn(text.substring(maxOf(0, at - 60), at))) m.value
        else (if (m.groupValues[1].isEmpty()) "" else "plus czterdzieści osiem, ") +
            (if (groups.size == 1) body.chunked(3) else groups).joinToString(", ") { if (it[0] == '0') PolishNumbers.digits(it) else PolishNumbers.cardinal(it) }
    }

    private fun dates(text: String): String {
        val gen = PolishNumbers.Form.M_GEN
        val s = date.replace(text) { m ->
            val d = m.groupValues[1].toInt()
            val mo = m.groupValues[2].toInt()
            if (d !in 1..31 || mo !in 1..12) m.value
            else "${PolishNumbers.ordinal(d, gen)} ${MONTHS[mo - 1]} ${PolishNumbers.ordinal(m.groupValues[3].toInt(), gen)} roku" +
                if (m.groupValues[4].isNotEmpty() && sentenceEnds(text, m.range.last + 1)) "." else ""
        }
        return writtenDate.replace(s) { m ->
            val y = m.groupValues[3]
            "${PolishNumbers.ordinal(m.groupValues[1].toInt(), gen)} ${m.groupValues[2]}" + if (y.isEmpty()) "" else " ${PolishNumbers.ordinal(y.toInt(), gen)} roku" +
                if (m.groupValues[4].isNotEmpty() && sentenceEnds(s, m.range.last + 1)) "." else ""
        }
    }

    private fun time(m: MatchResult): String {
        val (p, g, h, sep, min) = m.destructured
        if (h.toInt() > 24 || min.toInt() > 59 || sep == "." && p.isEmpty() && g.isEmpty()) return m.value
        val form = HOUR_CASE[p.lowercase()] ?: PolishNumbers.Form.F_NOM
        return (if (p.isEmpty()) "" else "$p ") + (if (g.isEmpty()) "" else HOUR.getValue(form) + " ") + PolishNumbers.ordinal(h.toInt(), form) +
            if (min == "00") "" else (if (min[0] == '0') " zero " else " ") + PolishNumbers.cardinal(min.toLong())
    }

    private fun money(value: String, currency: String): String {
        val forms = PolishTables.currencies.getValue(currency.lowercase())
        val v = value.replace('.', ',')
        val whole = v.substringBefore(',')
        val cents = v.substringAfter(',', "").padEnd(2, '0').take(2).toLong()
        return "${PolishNumbers.cardinal(whole)} ${plural(whole, forms)}" + if (cents == 0L) "" else " ${PolishNumbers.cardinal(cents)} ${PolishNumbers.plural(cents, forms.drop(4))}"
    }

    private fun romans(text: String): String {
        val nom = PolishNumbers.Form.M_NOM
        val loc = PolishNumbers.Form.M_LOC
        val s = romanCentury.replace(text) { m ->
            val (w, n, after) = m.destructured
            val value = Normalizer.roman(n)
            if (value == null) m.value
            else if (after != "wiek" && after != "w.") "$w${PolishNumbers.ordinal(value, if (w.isEmpty()) PolishNumbers.Form.M_GEN else loc)} $after"
            else "$w${PolishNumbers.ordinal(value, if (w.isEmpty()) nom else loc)} ${if (w.isEmpty()) "wiek" else "wieku"}" +
                if (after == "w." && sentenceEnds(text, m.range.last + 1)) "." else ""
        }
        return romanName.replace(s) { m -> Normalizer.roman(m.groupValues[2])?.let { "${m.groupValues[1]} ${PolishNumbers.ordinal(it)}" } ?: m.value }
    }

    private fun plainNumbers(text: String): String {
        var s = dotDecimal.replace(text, "$1,$2")
        s = digitWord.replace(s, " ")
        s = negative.replace(s, "minus ")
        return plain.replace(s) { m ->
            val v = m.value
            if (',' in v) decimal(v) else if (v.length > 12 || v.length > 1 && v[0] == '0') PolishNumbers.digits(v) else PolishNumbers.cardinal(v)
        }
    }

    private fun abbreviate(text: String): String {
        var s = text
        for ((short, long, re) in abbreviations) {
            if (!s.contains(short, ignoreCase = true)) continue
            val t = s
            s = re.replace(t) { m ->
                val after = m.range.last + 1
                val word = before.find(t.substring(0, m.range.first))
                var previous = word?.groupValues?.get(1) ?: ""
                // Capitalised only because it starts the sentence
                if (word != null && sentenceStart.containsMatchIn(t.substring(0, word.range.first))) previous = previous.lowercase()
                if (short in NEEDS_NAME && !nameFollows.matchesAt(t, after) || short in NEEDS_WORD && !wordFollows.matchesAt(t, after) ||
                    short == "im." && previous.lowercase() !in PolishTables.institutions && previous.firstOrNull()?.isUpperCase() != true
                ) return@replace m.value
                val street = STREETS[short]
                val words = if (street == null) long else street[if (previous.lowercase() in STREET_LOCATIVE) 2 else if (previous.lowercase() in STREET_GENITIVE) 1 else 0]
                words + if (short in SENTENCE_FINAL && sentenceEnds(t, after)) "." else ""
            }
        }
        return s
    }

    private fun acronym(m: MatchResult): String {
        val (word, suffix) = m.destructured
        val key = word.lowercase()
        if (suffix.isEmpty()) PolishTables.acronyms[key]?.let { return it }
        if (word.length >= 5 && word.any { it in "AEIOUYĄĘÓ" }) return key + suffix
        val names = key.map { PolishTables.letters[it.toString()] ?: it.toString() }
        return if (suffix.isNotEmpty()) names.joinToString("|") + suffix else (names.dropLast(1) + ("ˈ" + names.last())).joinToString("|")
    }

    /** Numbers behind a preposition in its case: z pięcioma osobami, w trzech miastach, do trzech kilometrów. */
    private fun cases(text: String): String {
        var s = afterPreposition.replace(text) { m ->
            val p = m.groupValues[1].lowercase()
            val words = m.groupValues[2].split(' ').toMutableList()
            val next = m.groupValues[3].lowercase().split(' ').filter { it.isNotEmpty() }
            if (words.last() == "dwa" && next.any { it in PolishTables.feminine }) words[words.lastIndex] = "dwie"
            val shown = next.firstNotNullOfOrNull { w ->
                if (w.length <= 3) null else if (w.endsWith("mi")) 2 else if (w.endsWith("ach")) 3 else if (w.endsWith("om")) 1 else null
            }
            // 0 genitive, 1 dative, 2 instrumental, 3 locative
            val case = when {
                p !in PREPOSITIONS || words == listOf("jeden") || next.firstOrNull() in NOT_A_NOUN -> null
                p in DATIVE -> 1
                shown == 2 && p in INSTRUMENTAL -> 2
                shown == 3 && p in LOCATIVE -> 3
                p in GENITIVE -> 0
                else -> null
            }
            "${m.groupValues[1]} " + words.joinToString(" ") { if (case == null || it == "jeden") it else PolishTables.cases.getValue(it)[case] } + if (case == 0) "$NOUN" else ""
        }
        s = nounRe.replace(s) { " " + (FEW_TO_MANY[it.groupValues[1]] ?: it.groupValues[1]) }
        return s.replace("$NOUN", "").replace("$MARK", "")
    }
}
