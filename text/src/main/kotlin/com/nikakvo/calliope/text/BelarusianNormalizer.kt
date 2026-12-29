// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Ported from be_text_norm.py of the BelG2P demo by archivartaunik (LGPL-3.0), with changes in improved().
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/** Numbers, dates, short forms and foreign words in Belarusian words. */
internal object BelarusianNormalizer {
    private val T = BelarusianTables
    private const val L = "А-Яа-яЁёІіЎўҐґ"
    private const val UP = "А-ЯЁІЎҐ"

    fun normalize(text: String): String = original(improved(text))

    // --- what the original reads wrong or leaves out

    private val unitKeys = T.units.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    private val moneyKeys = T.currencies.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    private val density = py("(?<![\\w])чал\\. ?/ ?(км|м)(?:²|2)(?![\\w])")
    private val people = py("(?<=\\d )чал\\.(?! [$UP]|$)")
    private val peopleEnd = py("(?<=\\d )чал\\.")
    private val manyMoney = py("(\\d ?(?:тыс\\.?|млн\\.?|млрд\\.?|трлн\\.?)) ?($moneyKeys)(?![\\w])")
    private val moneyMany = py("([$€£₴₽]) ?(\\d+(?:[.,]\\d+)?) ?(тыс|млн|млрд|трлн)(?![\\w])\\.?")
    private val endOfUnit = py("(\\d ?(?:$unitKeys|$moneyKeys))\\.(?=[\"»”)]*$)")
    private val letters = py("(?<![\\w'ʼ’-])[БВГҐДЖЗЙКЛМНПРСТЎФХЦЧШ]{2,5}(?![\\w'ʼ’-])")

    fun improved(text: String): String {
        var s = Unicode.normalize(text, Form.NFC)
        s = density.replace(s) { "чалавек на квадратны " + if (it.groupValues[1] == "км") "кіламетр" else "метр" }
        s = people.replace(s, "чалавек")
        s = peopleEnd.replace(s, "чалавек.")
        s = moneyMany.replace(s) { "${it.groupValues[2]} ${it.groupValues[3]} ${it.groupValues[1]}" }
        s = manyMoney.replace(s) { it.groupValues[1] + " " + T.currencies.getValue(it.groupValues[2]).split('|')[2] }
        s = endOfUnit.replace(s) { it.groupValues[1] + " ." }
        return letters.replace(s) { m -> if (roman(m.value, true) != null) m.value else m.value.map { T.cyrillicNames[it.toString()] ?: it }.joinToString(" ") }
    }

    // --- numbers

    private val ones = "нуль адзін два тры чатыры пяць шэсць сем восем дзевяць дзесяць адзінаццаць дванаццаць трынаццаць чатырнаццаць пятнаццаць шаснаццаць сямнаццаць васямнаццаць дзевятнаццаць".split(' ')
    private val tens = "дваццаць трыццаць сорак пяцьдзясят шэсцьдзясят семдзесят восемдзесят дзевяноста".split(' ')
    private val hundreds = "сто дзвесце трыста чатырыста пяцьсот шэсцьсот семсот восемсот дзевяцьсот".split(' ')
    private val scales = listOf(1_000_000_000_000L to "трыльён|трыльёны|трыльёнаў|m", 1_000_000_000L to "мільярд|мільярды|мільярдаў|m", 1_000_000L to "мільён|мільёны|мільёнаў|m", 1_000L to "тысяча|тысячы|тысяч|f")
        .map { it.first to it.second.split('|') }
    private val stems = listOf(1_000_000_000L to "мільярдн", 1_000_000L to "мільённ", 1_000L to "тысячн")
    private val partOnes = "- адна дзвюх трох чатырох пяці шасці сямі васьмі дзевяці дзесяці адзінаццаці дванаццаці трынаццаці чатырнаццаці пятнаццаці шаснаццаці сямнаццаці васямнаццаці дзевятнаццаці".split(' ')
    private val partTens = "дваццаці трыццаці сарака пяцідзесяці шасцідзесяці сямідзесяці васьмідзесяці дзевяноста".split(' ')
    private val partHundreds = "ста дзвюхсот трохсот чатырохсот пяцісот шасцісот сямісот васьмісот дзевяцісот".split(' ')
    private val ENDS = mapOf(
        "hard" to "mnom=ы fnom=ая nnom=ае plnom=ыя mgen=ага ngen=ага fgen=ай plgen=ых mdat=аму ndat=аму fdat=ай mloc=ым nloc=ым floc=ай plloc=ых",
        "velar" to "mnom=і fnom=ая nnom=ое plnom=ія mgen=ога ngen=ога fgen=ой plgen=іх mdat=ому ndat=ому fdat=ой mloc=ім nloc=ім floc=ой plloc=іх",
        "soft" to "mnom=і fnom=яя nnom=яе plnom=ія mgen=яга ngen=яга fgen=яй plgen=іх mdat=яму ndat=яму fdat=яй mloc=ім nloc=ім floc=яй plloc=іх",
        "stress" to "mnom=ы fnom=ая nnom=ое plnom=ыя mgen=ога ngen=ога fgen=ой plgen=ых mdat=аму ndat=аму fdat=ой mloc=ым nloc=ым floc=ой plloc=ых",
    ).mapValues { (_, v) -> v.split(' ').associate { it.substringBefore('=') to it.substringAfter('=') } }

    private fun form(n: Long): Int {
        val t = (n % 100).toInt()
        return if (t in 11..19) 2 else when (t % 10) { 1 -> 0; 2, 3, 4 -> 1; else -> 2 }
    }

    private fun small(n: Int, gender: String): List<String> {
        val out = ArrayList<String>()
        if (n >= 100) out += hundreds[n / 100 - 1]
        val rest = n % 100
        if (rest in 10..19) out += ones[rest]
        else {
            if (rest >= 20) out += tens[rest / 10 - 2]
            when (val u = rest % 10) {
                0 -> {}
                1 -> out += when (gender) { "f" -> "адна"; "n" -> "адно"; else -> "адзін" }
                2 -> out += if (gender == "f") "дзве" else "два"
                else -> out += ones[u]
            }
        }
        return out
    }

    private fun digits(s: String) = s.filter { it.isDigit() }.map { ones[it.digitToInt()] }.joinToString(" ")

    private fun number(s: String, gender: String = "m"): String = s.trimStart('0').let { if (it.length > 15) digits(it) else number(if (it.isEmpty()) 0 else it.toLong(), gender) }

    private fun number(n: Long, gender: String = "m"): String {
        if (n == 0L) return "нуль"
        val out = ArrayList<String>()
        var rest = n
        for ((size, forms) in scales) {
            val q = rest / size
            rest %= size
            if (q == 0L) continue
            if (size != 1000L || q != 1L) out += small(q.toInt(), forms[3])
            out += forms[form(q)]
        }
        if (rest > 0) out += small(rest.toInt(), gender)
        return out.joinToString(" ")
    }

    private fun part(n: Int): String {
        val rest = n % 100
        return (if (n >= 100) partHundreds[n / 100 - 1] else "") + if (rest in 10..19) partOnes[rest] else (if (rest >= 20) partTens[rest / 10 - 2] else "") + if (rest % 10 > 0) partOnes[rest % 10] else ""
    }

    private fun inflect(stem: String, kind: String, gender: String, case: String) = stem + ENDS.getValue(kind).let { it[gender + case] ?: it.getValue("mnom") }

    /** Ordinal number; [gender] m, f, n or pl, [case] nom, gen, dat or loc. */
    private fun ordinal(n: Long, gender: String, case: String): String {
        fun last(k: Long) = T.ordinals.getValue(k.toString()).split('|').let { inflect(it[0], it[1], gender, case) }
        if (n == 0L) return last(0)
        if (n >= 1_000_000_000_000L) return number(n)
        for ((size, stem) in stems) if (n % size == 0L && n < size * 1000) return inflect((n / size).toInt().let { if (it == 1) "" else part(it) } + stem, "hard", gender, case)
        val rest = n % 1000
        val out = ArrayList<String>()
        if (rest == 0L) {
            var r = n
            for ((size, forms) in scales) {
                val q = r / size
                r %= size
                if (q == 0L) continue
                if (r == 0L) out += inflect((if (q == 1L) "" else part(q.toInt())) + stems.first { it.first == size }.second, "hard", gender, case)
                else {
                    if (size != 1000L || q != 1L) out += small(q.toInt(), forms[3])
                    out += forms[form(q)]
                }
            }
            return out.joinToString(" ")
        }
        if (n > rest) out += number(n - rest)
        val tail = rest % 100
        if (tail == 0L) out += last(rest)
        else {
            if (rest >= 100) out += hundreds[(rest / 100).toInt() - 1]
            if (T.ordinals.containsKey(tail.toString())) out += last(tail)
            else {
                out += tens[(tail / 10).toInt() - 2]
                out += last(tail % 10)
            }
        }
        return out.joinToString(" ")
    }

    private val shares = listOf("дзясятая|дзясятыя|дзясятых|дзясятай", "сотая|сотыя|сотых|сотай", "тысячная|тысячныя|тысячных|тысячнай", "дзесяцітысячная|дзесяцітысячныя|дзесяцітысячных|дзесяцітысячнай",
        "стотысячная|стотысячныя|стотысячных|стотысячнай", "мільённая|мільённыя|мільённых|мільённай").map { it.split('|') }

    private fun sign(s: String) = when (s) { "-" -> "мінус "; "+" -> "плюс "; else -> "" }

    private fun decimal(whole: String, share: String, sign: String, genitive: Boolean): String {
        var f = share
        if (f.length > 6) {
            f = f.trimEnd('0').ifEmpty { "0" }
            if (f.length > 6) return "${sign(sign)}${number(whole)} коска ${digits(share)}"
        }
        val w = whole.trimStart('0').takeLast(15).ifEmpty { "0" }.toLong()
        val v = f.toLong()
        val names = shares[f.length - 1]
        val word = listOf("цэлая", "цэлыя", "цэлых")[form(w)]
        val end = if (v == 0L) names[2] else if (genitive) (if (form(v) == 0) names[3] else names[2]) else names[form(v)]
        return "${sign(sign)}${number(whole, "f")} $word ${number(v, "f")} $end"
    }

    private fun fraction(a: String, b: String): String {
        val n = a.takeLast(15).toLong()
        val d = b.takeLast(12).toLong()
        if (d == 0L) return "${number(n)} на нуль"
        val den = if (form(n) == 0) ordinal(d, "f", "nom") else ordinal(d, "pl", if (form(n) == 1) "nom" else "gen")
        return "${number(n, "f")} $den"
    }

    private fun counted(sign: String, whole: String, share: String, forms: List<String>, part: String? = null): String =
        if (share.isNotEmpty()) decimal(whole, share, sign, true) + " " + (part ?: forms[2])
        else sign(sign) + number(whole, forms[3]) + " " + forms[form(whole.takeLast(15).toLong())]

    // --- dates, times, Roman numbers

    private val months = "студзеня лютага сакавіка красавіка мая чэрвеня ліпеня жніўня верасня кастрычніка лістапада снежня".split(' ')
    private const val MONTHS = "студзеня|студзень|студзені|лютага|люты|лютым|сакавіка|сакавік|сакавіку|красавіка|красавік|красавіку|мая|май|маі|траўня|травень|траўні|чэрвеня|чэрвень|чэрвені|ліпеня|ліпень|ліпені|" +
        "жніўня|жнівень|жніўні|верасня|верасень|верасні|кастрычніка|кастрычнік|кастрычніку|лістапада|лістапад|лістападзе|снежня|снежань|снежні"
    private val romanForm = Regex("M{0,3}(?:CM|CD|D?C{0,3})(?:XC|XL|L?X{0,3})(?:IX|IV|V?I{0,3})")

    private fun roman(text: String, cyrillic: Boolean = false): Long? {
        val s = (if (cyrillic) text.map { "XXIICCMM".getOrNull("ХхІіСсМм".indexOf(it)) ?: it }.joinToString("") else text).uppercase()
        if (s.isEmpty() || !romanForm.matches(s)) return null
        var total = 0L
        var previous = 0
        for (c in s.reversed()) {
            val v = when (c) { 'I' -> 1; 'V' -> 5; 'X' -> 10; 'L' -> 50; 'C' -> 100; 'D' -> 500; else -> 1000 }
            total += if (v < previous) -v else v
            previous = v
        }
        return total.takeIf { it > 0 }
    }

    private fun caseOf(prep: String) = when (prep.lowercase()) {
        "у", "ў", "пры", "аб", "аба" -> "loc"
        "з", "са", "да", "ад", "ада", "пасля", "каля", "без", "бяз", "сярод", "акрамя", "апрача" -> "gen"
        else -> "nom"
    }

    private fun yearWord(case: String) = when (case) { "gen" -> "года"; "loc" -> "годзе"; "dat" -> "году"; else -> "год" }

    private val numberDate = py("\\b(0?[1-9]|[12]\\d|3[01])[./-](0?[1-9]|1[0-2])[./-](\\d{4})(?:\\s*г\\.?)?")
    private val wordDate = py("\\b(0?[1-9]|[12]\\d|3[01])\\s+($MONTHS)(?:\\s+(\\d{4})(?:\\s*(г\\.(?!\\w)|(?:года|годзе|году|год)\\b))?)?", ignoreCase = true)
    private val years = py("\\b(?:(у|ў|з|да|ад|па|пры|пасля|каля|аб)\\s+)?(\\d{4})\\s*[-—–]\\s*(\\d{4})\\s*(гг\\.(?!\\w)|(?:гг|гады|гадоў|гадах)\\b)", ignoreCase = true)
    private val year = py("\\b(?:(у|ў|з|да|ад|пры|пасля|каля|аб)\\s+)?(\\d{3,4})\\s+(г\\.(?!\\w)|(?:года|годзе|году|год)\\b)", ignoreCase = true)
    private val time = py("\\b([01]?\\d|2[0-3]):([0-5]\\d)(?::([0-5]\\d))?\\b")
    private const val PREPS = "[уУ]|[ўЎ]|[зЗ]|[дД][аА]|[аА][дД]|[пП][рР][ыЫ]|[пП][аА][сС][лЛ][яЯ]|[кК][аА][лЛ][яЯ]|[аА][бБ]"
    private val centuries = py("\\b(?:($PREPS|[пП][аА])\\s+)?([IVXLCDMІХСМ]{1,7})\\s*[-—–]\\s*([IVXLCDMІХСМ]{1,7})\\s*(стст\\.(?!\\w)|(?:стст|стагоддзяў|стагоддзях|стагоддзі)\\b)")
    private val century = py("\\b(?:($PREPS)\\s+)?([IVXLCDMІХСМ]{1,7})\\s+(ст\\.(?!\\w)|(?:ст|стагоддзе|стагоддзя|стагоддзі)\\b)")
    private val romanWord = py("(?<=[$L]\\s)\\b(II|III|IV|VI|VII|VIII|IX|XI|XII|XIII|XIV|XV|XVI|XVII|XVIII|XIX|XX|XXI|XXII|XXIII|XXIV|XXV)\\b")

    private fun dates(text: String): String {
        fun prep(m: MatchResult) = m.groupValues[1].let { if (it.isEmpty()) "" else "$it " }
        var s = numberDate.replace(text) { m ->
            val (d, mo, y) = m.destructured
            if (y.toInt() !in 1000..2999) m.value else "${ordinal(d.toLong(), "n", "gen")} ${months[mo.toInt() - 1]} ${ordinal(y.toLong(), "m", "gen")} года"
        }
        s = wordDate.replace(s) { m ->
            val (d, month, y, label) = m.destructured
            val day = "${ordinal(d.toLong(), "n", "gen")} ${month.lowercase()}"
            if (y.isEmpty()) day else "$day ${ordinal(y.toLong(), "m", "gen")} " + if (label.lowercase().startsWith("год")) label.lowercase() else "года"
        }
        s = years.replace(s) { m ->
            val case = caseOf(m.groupValues[1])
            val label = m.groupValues[4].lowercase()
            val noun = if (!label.startsWith("гг")) label else when (case) { "gen" -> "гадоў"; "loc" -> "гадах"; else -> "гады" }
            "${prep(m)}${ordinal(m.groupValues[2].toLong(), "m", case)} — ${ordinal(m.groupValues[3].toLong(), "m", case)} $noun"
        }
        s = year.replace(s) { m ->
            val case = when (m.groupValues[3].lowercase()) { "года" -> "gen"; "годзе" -> "loc"; "году" -> "dat"; "год" -> "nom"; else -> caseOf(m.groupValues[1]) }
            "${prep(m)}${ordinal(m.groupValues[2].toLong(), "m", case)} ${yearWord(case)}"
        }
        s = time.replace(s) { m ->
            listOf("гадзіна|гадзіны|гадзін|f", "хвіліна|хвіліны|хвілін|f", "секунда|секунды|секунд|f").zip(m.groupValues.drop(1)).filter { it.second.isNotEmpty() }
                .joinToString(" ") { (forms, n) -> counted("", n, "", forms.split('|')) }
        }
        s = centuries.replace(s) { m ->
            val a = roman(m.groupValues[2], true)
            val b = roman(m.groupValues[3], true)
            val case = caseOf(m.groupValues[1])
            if (a == null || b == null) m.value else "${prep(m)}${ordinal(a, "n", case)} — ${ordinal(b, "n", case)} " + when (case) { "gen" -> "стагоддзяў"; "loc" -> "стагоддзях"; else -> "стагоддзі" }
        }
        s = century.replace(s) { m ->
            val n = roman(m.groupValues[2], true)
            val case = when (m.groupValues[3].lowercase()) {
                "стагоддзя" -> "gen"
                "стагоддзі" -> if (m.groupValues[1].isEmpty()) "loc" else caseOf(m.groupValues[1]).let { if (it == "nom") "loc" else it }
                "стагоддзе" -> "nom"
                else -> caseOf(m.groupValues[1])
            }
            if (n == null || n > 35) m.value else "${prep(m)}${ordinal(n, "n", case)} " + when (case) { "gen" -> "стагоддзя"; "loc" -> "стагоддзі"; else -> "стагоддзе" }
        }
        return romanWord.replace(s) { m -> if (m.value.lowercase() in T.latinWords) m.value else ordinal(roman(m.value)!!, "m", "nom") }
    }

    // --- short forms

    private val phrases = listOf("\\bі\\s+г\\.\\s*д\\." to "і гэтак далей", "\\bі\\s+да\\s+т\\.\\s*п\\." to "і да таго падобнае", "\\bі\\s+т\\.\\s*п\\." to "і таму падобнае", "\\bг\\.\\s*зн\\." to "гэта значыць",
        "\\bт\\.\\s*зв\\." to "так званы", "\\bу\\s+т\\.\\s*л\\." to "у тым ліку", "\\bў\\s+т\\.\\s*л\\." to "ў тым ліку", "\\bда\\s+н\\.\\s*э\\." to "да нашай эры", "\\bн\\.\\s*э\\." to "нашай эры",
        "\\bкв\\.\\s*м\\b\\.?" to "квадратных метраў", "\\bкуб\\.\\s*м\\b\\.?" to "кубічных метраў", "\\bг\\.\\s*п\\." to "гарадскі пасёлак").map { py(it.first, ignoreCase = true) to it.second }
    private val places = listOf("\\b(у|ў|пры|аб)\\s+г\\.(?=\\s+[$UP]|$)" to "$1 горадзе", "\\b(з|да|ад|каля)\\s+г\\.(?=\\s+[$UP]|$)" to "$1 горада", "\\bг\\.(?=\\s+[$UP]|$)" to "горад",
        "\\b(у|ў|пры|аб)\\s+в\\.(?=\\s+[$UP]|$)" to "$1 вёсцы", "\\b(з|да|ад|каля)\\s+в\\.(?=\\s+[$UP]|$)" to "$1 вёскі", "\\bв\\.(?=\\s+[$UP]|$)" to "вёска",
        "\\bс\\.(?=\\s+\\d|$)" to "старонка", "\\bт\\.(?=\\s+\\d|$)" to "том", "\\b[рР]-[нН]\\b\\.?" to "раён").map { py(it.first) to it.second }
    private val short = py("\\b(${T.short.keys.sortedByDescending { it.length }.joinToString("|")})\\.", ignoreCase = true)
    private val initial = py("(?<!\\w)(?<!\\d\\s)([$UP])\\.(?=\\s+[$UP]|$)")

    private fun shortForms(text: String): String {
        var s = text
        for ((from, to) in phrases + places) s = from.replace(s, to)
        s = short.replace(s) { T.short[it.groupValues[1].lowercase()] ?: it.value }
        return initial.replace(s) { T.cyrillicNames[it.groupValues[1]] ?: it.groupValues[1].lowercase() }
    }

    // --- numbers with units and signs

    private const val NUMBER = "(?:^|(?<=[\\s(\\[\"—]))([+\\-]?)(\\d+)(?:[.,](\\d+))?"
    private val vulgar = py("(?:(\\d+)\\s*)?([${T.fractions.keys.joinToString("")}])")
    private val groups = py("\\b(\\d{1,3}(?:\\s\\d{3})+)(?!\\s*\\d)")
    private val numero = py("№\\s*(\\d+)")
    private val paragraph = py("§\\s*(\\d+)")
    private val moneyBefore = py("(?:^|(?<=[\\s(\\[\"—]))([+\\-]?)\\s*([$€£₴₽])\\s*(\\d+)(?:[.,](\\d+))?")
    private val range = py("(?<![\\w.,])(\\d+(?:[.,]\\d+)?)\\s*[-—–]\\s*(\\d+(?:[.,]\\d+)?)")
    private val percent = py("$NUMBER\\s*%")
    private val permille = py("$NUMBER\\s*‰")
    private val degrees = py("$NUMBER\\s*°\\s*([CFС]?)")
    private val money = py("$NUMBER\\s*($moneyKeys)\\.?(?![${L}A-Za-z])")
    private val unit = py("$NUMBER\\s*($unitKeys)\\.?(?![${L}A-Za-z])")
    private val ending = py("\\b(\\d+)-(ая|яя|ае|ое|яе|ыя|ія|ага|ога|яга|аму|ому|яму|ым|ім|ых|іх|ай|ой|яй|га|му|ці|ы|і|я|е|й|м|х)\\b", ignoreCase = true)
    private val hyphen = py("\\b(\\d+)-([$L]+)")
    private val mixedNames = py("\\b(${T.latinWords.keys.filter { k -> k.any { it.isDigit() } }.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }})\\b", ignoreCase = true)
    private val letterDigit = py("\\b([A-Za-z$L]+)-?(\\d+)\\b")
    private val digitLetter = py("\\b(\\d+)-?([A-Za-z$L]+)\\b")
    private val ratio = py("(?<![\\w/])(\\d+)\\s*/\\s*(\\d+)(?![\\w/])")
    private val plainDecimal = py("(?<![\\w.,])([+\\-]?)(\\d+)[.,](\\d+)(?![\\w.,])")
    private val plainRange = py("\\b(\\d+)\\s*[-—–]\\s*(\\d+)\\b")
    private val signed = py("(?<!\\w)([+\\-])\\s*(\\d+)\\b")
    private val plain = py("\\b(\\d+)\\b")
    private val signs = listOf("≤" to " менш або роўна ", "≥" to " больш або роўна ", "≈" to " прыкладна ", "±" to " плюс-мінус ", "×" to " на ", "÷" to " падзяліць на ", "=" to " раўняецца ", "+" to " плюс ",
        "<" to " менш за ", ">" to " больш за ", "&" to " і ", "/" to " ", "@" to " слімак ", "©" to " копірайт ", "®" to " ", "™" to " ", "→" to " — ", "←" to " — ", "•" to ", ", "·" to " ", "~" to " ", "*" to " ", "#" to " нумар ")

    private fun numbers(text: String): String {
        fun with(m: MatchResult, forms: String, part: String?) = counted(m.groupValues[1], m.groupValues[2], m.groupValues[3], forms.split('|'), part)
        var s = vulgar.replace(text) { m -> (if (m.groupValues[1].isEmpty()) "" else number(m.groupValues[1], "f") + " і ") + T.fractions.getValue(m.groupValues[2]) }
        s = groups.replace(s) { it.value.replace(" ", "") }
        s = numero.replace(s) { "нумар " + number(it.groupValues[1]) }.replace("№", " нумар ")
        s = paragraph.replace(s) { "параграф " + number(it.groupValues[1]) }.replace("§", " параграф ")
        s = moneyBefore.replace(s) { m -> counted(m.groupValues[1], m.groupValues[3], m.groupValues[4], T.currencies.getValue(m.groupValues[2]).split('|')) }
        s = range.replace(s) { "${it.groupValues[1]} — ${it.groupValues[2]}" }
        s = percent.replace(s) { with(it, "працэнт|працэнты|працэнтаў|m", "працэнта") }
        s = permille.replace(s) { m -> (if (m.groupValues[3].isEmpty()) sign(m.groupValues[1].replace("+", "")) + number(m.groupValues[2]) else decimal(m.groupValues[2], m.groupValues[3], m.groupValues[1], true)) + " праміле" }
        s = degrees.replace(s) { with(it, "градус|градусы|градусаў|m", "градуса") + when (it.groupValues[4]) { "" -> ""; "F" -> " Фарэнгейта"; else -> " Цэльсія" } }
        s = money.replace(s) { with(it, T.currencies.getValue(it.groupValues[4]), null) }
        s = unit.replace(s) { with(it, T.units.getValue(it.groupValues[4]), T.unitParts[it.groupValues[4]]) }
        s = s.replace("²", " у квадраце ").replace("³", " у кубе ").replace("°", " градусаў ").replace("%", " працэнтаў ").replace("‰", " праміле ")
        s = ending.replace(s) { m ->
            val n = m.groupValues[1].takeLast(12).toLong()
            val (g, c) = when (m.groupValues[2].lowercase()) {
                "ая", "яя" -> "f" to "nom"
                "ае", "ое", "яе", "е" -> "n" to "nom"
                "ыя", "ія" -> "pl" to "nom"
                "я" -> (if (n >= 20 && n % 10 == 0L) "pl" else "f") to "nom"
                "га", "ага", "ога", "яга" -> "m" to "gen"
                "й", "ай", "ой", "яй" -> "f" to "gen"
                "му", "аму", "ому", "яму" -> "m" to "dat"
                "м", "ым", "ім" -> "m" to "loc"
                "х", "ых", "іх" -> "pl" to "gen"
                else -> "m" to "nom"
            }
            ordinal(n, g, c)
        }
        s = hyphen.replace(s) { "${number(it.groupValues[1])} ${it.groupValues[2]}" }
        s = mixedNames.replace(s) { T.latinWords.getValue(it.value.lowercase()) }
        s = letterDigit.replace(s) { "${it.groupValues[1]} ${number(it.groupValues[2])}" }
        s = digitLetter.replace(s) { "${number(it.groupValues[1])} ${it.groupValues[2]}" }
        s = ratio.replace(s) { fraction(it.groupValues[1], it.groupValues[2]) }
        s = plainDecimal.replace(s) { decimal(it.groupValues[2], it.groupValues[3], it.groupValues[1], false) }
        s = plainRange.replace(s) { "${number(it.groupValues[1])} — ${number(it.groupValues[2])}" }
        s = signed.replace(s) { sign(it.groupValues[1]) + number(it.groupValues[2]) }
        s = plain.replace(s) { number(it.value) }
        for ((sign, words) in signs) s = s.replace(sign, words)
        return s
    }

    // --- addresses, foreign letters

    private val email = py("\\b([A-Za-z0-9._%+-]+)@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})\\b")
    private val link = py("\\b(?:https?://|www\\.)[^\\s<>\"']+", ignoreCase = true)
    private val tokens = py("[A-Za-z]+|\\d+|[^\\sA-Za-z\\d]+")
    private val ip = py("\\b(?:(?:25[0-5]|2[0-4]\\d|[01]?\\d\\d?)\\.){3}(?:25[0-5]|2[0-4]\\d|[01]?\\d\\d?)\\b")
    private val version = py("\\b([vV]\\s*)?(\\d+\\.\\d+\\.\\d+(?:\\.\\d+)*)\\b")
    private val latin = Regex("[A-Za-z\u00C0-\u024F]+(?:-[A-Za-z\u00C0-\u024F]+)*")

    private fun segment(text: String): String = T.latinWords[text.lowercase()] ?: tokens.findAll(text.replace("_", " падкрэсліванне ").replace("-", " злучок ")).map { m ->
        val t = m.value
        if (t[0] in '0'..'9') (if (t.length <= 6) number(t) else digits(t)) else if (t[0] in 'A'..'Z' || t[0] in 'a'..'z') foreign(t) else t
    }.joinToString(" ")

    private fun addresses(text: String): String {
        fun dots(s: String) = s.split('.').joinToString(" кропка ") { segment(it) }
        var s = email.replace(text) { "${dots(it.groupValues[1])} слімак ${dots(it.groupValues[2])}" }
        s = link.replace(s) { m ->
            val full = m.value.trimEnd('.', ',', '!', '?', ';', ':', ')')
            val body = full.replace(Regex("^[hH][tT][tT][pP][sS]?://"), "")
            val host = body.substringBefore('/').split('.').filter { it.isNotEmpty() }.joinToString(" кропка ") { segment(it) }
            val path = body.substringAfter('/', "").substringBefore('?').substringBefore('#').trim('/').split('/').take(3).filter { it.isNotEmpty() }.map { segment(it) }
            host + path.joinToString("") { " слэш $it" } + m.value.substring(full.length)
        }
        s = ip.replace(s) { m -> m.value.split('.').joinToString(" кропка ") { number(it) } }
        return version.replace(s) { m ->
            val p = m.groupValues[2].split('.')
            val date = m.groupValues[1].isEmpty() && p.size == 3 && p[2].length == 4 && p[0].length <= 4 && p[1].length <= 4 && p[0].toInt() in 1..31 && p[1].toInt() in 1..12 && p[2].toInt() in 1000..2999
            if (date) m.value else (if (m.groupValues[1].isEmpty()) "" else "версія ") + p.joinToString(" кропка ") { number(it) }
        }
    }

    private const val VOWELS = "aeiouy"

    private fun spell(word: String) = word.mapNotNull { T.latinNames[it.uppercase()] }.joinToString(" ")

    /** A word in Latin letters as a Belarusian would write it. */
    private fun foreign(word: String): String {
        T.latinWords[word.lowercase()]?.let { return it }
        val clean = word.map { T.diacritics[it.toString()] ?: Unicode.normalize(it.toString(), Form.NFD).filter { c -> Character.getType(c) != Character.NON_SPACING_MARK.toInt() } }.joinToString("")
        val low = clean.lowercase()
        T.latinWords[low]?.let { return it }
        if (low.length == 1) T.latinNames[low.uppercase()]?.let { return it }
        if (clean.length in 2..6 && clean.all { it.isUpperCase() } || low.length in 2..5 && low.all { it.isLetter() } && low.none { it in VOWELS }) return spell(clean)
        val out = StringBuilder()
        var i = 0
        while (i < low.length) {
            val c = low[i]
            val pair = if (c in 'a'..'z') T.digraphs.entries.firstOrNull { low.startsWith(it.key, i) } else null
            if (pair != null) {
                out.append(pair.value)
                i += pair.key.length
                continue
            }
            val next = low.getOrElse(i + 1) { ' ' }
            val before = low.getOrElse(i - 1) { ' ' }
            val last = i == low.length - 1
            out.append(when (c) {
                'c' -> if (next in "eiy") "с" else "к"
                'g' -> if (next in "eiy") "дж" else "г"
                'j' -> "дж"
                'w' -> if (i == 0) "в" else "ў"
                'x' -> "кс"
                'y' -> if (i == 0 && next in VOWELS) "й" else if (last && low.length > 2) "і" else if (before in VOWELS) "й" else if (low.length <= 3) "ай" else "і"
                'e' -> if (last && low.length > 3 && before !in VOWELS && low.dropLast(1).any { it in VOWELS }) "" else if (i > 0 && before in VOWELS) "е" else "э"
                'a' -> if (i == 0 || next !in VOWELS) "а" else "э"
                'u' -> if (before in "tdnmpbfvck" && next !in VOWELS && low.length >= 4) "ю" else "у"
                's' -> if (before in VOWELS && next in VOWELS) "з" else "с"
                in 'a'..'z' -> SOUNDS[c - 'a']
                else -> ""
            })
            i += if (next == c && c !in VOWELS) 2 else 1 // a double consonant is one sound
        }
        return out.toString().let { if (word[0].isUpperCase()) it.replaceFirstChar { c -> c.uppercaseChar() } else it }
    }

    private val SOUNDS = "а б к д э ф г х і дж к л м н о п к р с т у в ў кс і з".split(' ')

    // --- the whole way

    private val spacesIn = Regex("[\u00A0\u202F\u2009\t\r\n]+")
    private val bar = Regex("\\s*\\|\\s*")
    private val softening = Regex("(?<=[бвгґджзйклмнпрстфхцчшўБВГҐДЖЗЙКЛМНПРСТФХЦЧШЎ])´(?=[яеёюіЯЕЁЮІ])")
    private val quoteBefore = Regex("(^|[\\s(\"])'([${L}A-Za-z0-9])")
    private val quoteAfter = Regex("([${L}A-Za-z0-9])'([\\s.,!?;:\")]|$)")
    private val CLEAN = mapOf('―' to '—', '–' to '—', '’' to '\'', 'ʼ' to '\'', '`' to '\'', '[' to '(', '{' to '(', ']' to ')', '}' to ')') + "‘‚‛“”„‟«»".associateWith { '"' }
    private val notSpoken = Regex("[^$L'\u0301,.?!;:()\"—…\\-\\s]")
    private val looseHyphen = Regex("(?<![$L])-|-(?![$L])")
    private val spaces = Regex("\\s+")
    private val beforeMark = Regex("\\s+([,.?!;:…)])")

    fun original(text: String): String {
        var s = Unicode.normalize(text, Form.NFC).filter { it !in "\uFEFF\u200B\u200C\u200D" }
        s = bar.replace(spacesIn.replace(s, " "), " — ").map { CLEAN[it] ?: it }.joinToString("")
        s = softening.replace(s, "'").replace('´', '\u0301')
        s = quoteAfter.replace(quoteBefore.replace(s, "$1\"$2"), "$1\"$2")
        s = numbers(shortForms(dates(addresses(s))))
        s = latin.replace(s) { m -> m.value.split('-').joinToString("-") { foreign(it) } }
        s = s.replace("И", "І").replace("и", "і").replace("Щ", "Шч").replace("щ", "шч").replace("Ъ", "").replace("ъ", "")
        s = looseHyphen.replace(notSpoken.replace(s, " "), " ")
        s = beforeMark.replace(spaces.replace(s, " ").trim(), "$1")
        return s.replace("( ", "(")
    }
}
