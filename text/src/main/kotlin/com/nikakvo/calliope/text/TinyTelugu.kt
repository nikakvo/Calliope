// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Telugu rules of the TinyVoca voice, ported from https://github.com/Jaya325/telugu-tiny-voca
// (Apache License 2.0), with more kinds of numbers, abbreviations and signs.
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/** Telugu letters to sounds. The "stress" is the weight of a vowel: 1 the first or a long one, 2 another. */
internal class TinyTelugu : TinyFrontend(TinyTables.te) {
    /** About 14 seconds: the training had none above 12, and the first sound comes twice as early as with 300. */
    override val maxTokens get() = 200

    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        for (m in piece.findAll(TeluguNormalizer.normalize(text))) {
            val mark = when (m.value) { ",", ";", ":" -> ","; ".", "!" -> "."; "?" -> "?"; else -> null }
            if (mark != null) {
                // A stronger mark may follow a comma, nothing follows a stronger one
                val last = if (out.size == 0) "." else out.name(out.size - 1)
                if (last != "." && last != "?" && last != mark) out.add(mark)
                continue
            }
            val sounds = word(m.value)
            if (sounds.isEmpty()) continue
            if (out.lastIsSound()) out.add(SP)
            var vowels = 0
            for (s in sounds) out.add(s, if (s !in table.vowels) 0 else if (vowels++ == 0 || s in LONG) 1 else 2)
        }
        return out
    }

    private fun word(word: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < word.length) {
            val c = word[i++]
            val alone = VOWELS[c]
            val consonant = CONSONANTS[c]
            if (alone != null) out += alone
            else if (consonant != null) {
                out += consonant
                val next = word.getOrNull(i)
                val sign = next?.let { SIGNS[it] }
                if (sign != null) out += sign else if (next != VIRAMA) out += "a"
                if (sign != null || next == VIRAMA) i++
            } else if (c == ANUSVARA) out += when (word.getOrNull(i)) {
                in 'క'..'ఙ' -> "ŋ"
                in 'చ'..'ఞ', 'ౘ', 'ౙ' -> "ɲ"
                in 'ట'..'ణ' -> "ɳ"
                in 'త'..'న' -> "n"
                else -> "m"
            } else if (c == VISARGA) out += "h"
            else if (c in 'a'..'z' || c in 'A'..'Z') {
                val from = i - 1
                while (i < word.length && (word[i] in 'a'..'z' || word[i] in 'A'..'Z')) i++
                latin(word.substring(from, i).lowercase(), out)
            }
        }
        return out
    }

    /** An English word the list does not have. */
    private fun latin(word: String, out: MutableList<String>) {
        val w = if (word.length > 2 && word.endsWith("e") && word[word.length - 2] !in "aeiouy") word.dropLast(1) else word
        var i = 0
        while (i < w.length) {
            val group = GROUPS.firstOrNull { w.startsWith(it.first, i) }
            if (group != null) {
                out += group.second
                i += group.first.length
                continue
            }
            if (w.getOrNull(i + 1) == w[i] && w[i] !in "aeio") i++
            out += LETTERS.getValue(w[i++])
        }
    }

    private companion object {
        const val VIRAMA = '\u0C4D'
        const val ANUSVARA = '\u0C02'
        const val VISARGA = '\u0C03'
        val piece = Regex("[^ ,;:.!?]+|[,;:.!?]")
        val LONG = setOf("aː", "iː", "uː", "eː", "oː", "aɪ", "aʊ")

        fun sounds(table: String) = table.split(' ').map { it.substringBefore('=') to it.substringAfter('=').split(',') }
        fun letters(table: String) = sounds(table).associate { it.first.single() to it.second }
        val VOWELS = letters(TeluguTables.VOWELS)
        val SIGNS = letters(TeluguTables.SIGNS)
        val CONSONANTS = letters(TeluguTables.CONSONANTS)
        val GROUPS = sounds(TeluguTables.LATIN_GROUPS)
        val LETTERS = letters(TeluguTables.LATIN)
    }
}

/** Numbers, dates, money, units, abbreviations and known English words in Telugu words. */
internal object TeluguNormalizer {
    private val ONES = TeluguTables.ONES.split('|')
    private val TENS = TeluguTables.TENS.split('|')
    private val MONTHS = TeluguTables.MONTHS.split('|')
    private val WORDS = TeluguTables.WORDS.split('|').associate { it.substringBefore('=') to it.substringAfter('=') }

    private val ROMAN = mapOf("II" to 2L, "III" to 3L, "IV" to 4L, "VI" to 6L, "VII" to 7L, "VIII" to 8L, "IX" to 9L, "XI" to 11L, "XII" to 12L, "XIII" to 13L)

    /** Names of the English letters A to Z, as initials and abbreviations are written. */
    private val LETTERS = "ఏ బి సి డి ఈ ఎఫ్ జి హెచ్ ఐ జె కె ఎల్ ఎం ఎన్ ఓ పి క్యూ ఆర్ ఎస్ టి యు వి డబ్ల్యూ ఎక్స్ వై జెడ్".split(' ')

    /** Initials and short forms: a full stop behind one does not end a sentence. */
    private val SHORT = LETTERS.toSet() + "ఎ ఇ బీ సీ డీ జీ జే కే పీ టీ యూ వీ డా శ్రీ రూ కి మీ సెం మి చ గ్రా క్రీ పూ శ సం ఉదా నెం తే ప్రొ".split(' ')

    /** Also for "ఎన్.టి" with a full stop inside. */
    fun isShort(word: String): Boolean = word.any { it in '\u0C00'..'\u0C7F' } && word.split('.').all { it in SHORT }

    /** Not inside a word: a vowel sign is no letter for a regex. */
    private const val L = "(?<![\\p{L}\\p{M}])"
    private const val R = "(?![\\p{L}\\p{M}])"
    private const val NUMBER = "\\d{1,3}(?:,\\d{2,3})*,\\d{3}(?:\\.\\d+)?(?!\\d)|\\d+(?:\\.\\d+)?"

    /** Abbreviation -> words. A dot at the end belongs to it, unless the text ends there. */
    private val SHORT_FORMS = listOf(
        "చ\\. ?కి\\. ?మీ" to "చదరపు కిలోమీటర్లు", "చ\\. ?మీ" to "చదరపు మీటర్లు", "కి\\. ?మీ" to "కిలోమీటర్లు", "సెం\\. ?మీ" to "సెంటీమీటర్లు",
        "మి\\. ?మీ" to "మిల్లీమీటర్లు", "కి\\. ?గ్రా" to "కిలోగ్రాములు", "మి\\. ?గ్రా" to "మిల్లీగ్రాములు", "మి\\. ?లీ" to "మిల్లీలీటర్లు",
        "క్రీ\\. ?శ" to "క్రీస్తు శకం", "క్రీ\\. ?పూ" to "క్రీస్తు పూర్వం",
    ).map { (short, words) -> py("$L$short$R\\.?") to words } +
        listOf("డా" to "డాక్టర్", "సం" to "సంవత్సరం", "ఉదా" to "ఉదాహరణకు", "ప్రొ" to "ప్రొఫెసర్", "నెం" to "నంబర్").map { (short, words) -> py("$L$short\\.") to words }

    private val MONEY = mapOf("₹" to "రూపాయలు", "$" to "డాలర్లు", "€" to "యూరోలు", "£" to "పౌండ్లు")
    private val UNITS = mapOf(
        "km" to "కిలోమీటర్లు", "kg" to "కిలోగ్రాములు", "cm" to "సెంటీమీటర్లు", "mm" to "మిల్లీమీటర్లు", "m" to "మీటర్లు", "g" to "గ్రాములు",
        "mg" to "మిల్లీగ్రాములు", "ml" to "మిల్లీలీటర్లు", "°C" to "డిగ్రీల సెల్సియస్", "°" to "డిగ్రీలు", "రూ" to "రూపాయలు",
    )

    private val money = py("(?:([₹$€£])|$L(?:రూ|Rs|INR)\\.?) ?($NUMBER)(?: ?(కోట్లు|కోట్ల|కోటి|లక్షలు|లక్షల|లక్ష|వేలు|వేల|మిలియన్లు|మిలియన్ల|మిలియన్|బిలియన్లు|బిలియన్ల|బిలియన్)$R)?")
    private val date = py("\\b(\\d{1,2})([-/.])(\\d{1,2})\\2(\\d{4})\\b")
    private val isoDate = py("\\b(\\d{4})-(\\d{2})-(\\d{2})\\b")
    private val twoYears = py("\\b(\\d{4})[-–](\\d{2})\\b")
    private val time = py("\\b(\\d{1,2}):(\\d{2})(?::(\\d{2}))?\\b")
    private val phone = py("\\b(\\d{5}) +(\\d{5})\\b")
    private val code = py("\\b(pincode|pin|otp|ఓటీపీ|కోడ్|code|నంబర్|నెంబర్|number|id) *[-:]? *(\\d{3,10})\\b", ignoreCase = true)
    private val ordinal = py("(?<![\\d.,])(\\d+) ?వ$R")
    private val unit = py("(\\d) ?(km|kg|cm|mm|mg|ml|m|g|°C|°|రూ)$R\\.?")
    private val range = py("(?<![\\d.,-])([1-9]\\d{0,3}) ?[-–] ?([1-9]\\d{0,3})(?![\\d-]|[.,]\\d)")
    private val pause = py(" [-–—]+ |—")
    private val dashes = py("[-–—]+")
    private val number = py(NUMBER)
    private val latin = Regex("[A-Za-z]+")
    private val spaces = Regex(" +")
    private val beforeMark = Regex(" (?=[,;:.!?])")

    fun words(n: Long): String {
        if (n == 0L) return "సున్నా"
        val out = ArrayList<String>()
        var rest = n
        fun part(size: Long, one: String, oneAlone: String, many: String, manyAlone: String) {
            val count = rest / size
            rest %= size
            if (count == 1L) out += if (rest > 0) one else oneAlone
            else if (count > 0) out += "${words(count)} ${if (rest > 0) many else manyAlone}"
        }
        part(10_000_000, "కోటి", "ఒక కోటి", "కోట్ల", "కోట్లు")
        part(100_000, "లక్ష", "ఒక లక్ష", "లక్షల", "లక్షలు")
        part(1000, "వెయ్యి", "వెయ్యి", "వేల", "వేలు")
        part(100, "నూట", "వంద", "వందల", "వందలు")
        if (rest in 1..19) out += ONES[rest.toInt()]
        else if (rest > 0) out += TENS[(rest / 10).toInt()] + if (rest % 10 > 0) " " + ONES[(rest % 10).toInt()] else ""
        return out.joinToString(" ")
    }

    private fun digits(s: String, separator: String) = s.filter { it.isDigit() }.map { words((it - '0').toLong()) }.joinToString(separator)

    /** Digit by digit when it is longer than any amount. */
    private fun amount(s: String): String = s.trimStart('0').let { if (it.length > 10) digits(it, " ") else if (it.isEmpty()) words(0) else words(it.toLong()) }

    /** 1947 is "nineteen hundred forty-seven", as years are and larger counts may be. */
    private fun year(s: String): String {
        val n = s.toInt()
        return if (s.length != 4 || n !in 1100..1999) words(n.toLong())
        else ONES[n / 100] + if (n % 100 == 0) " వందలు" else " వందల " + words((n % 100).toLong())
    }

    private fun plain(raw: String): String {
        val s = raw.replace(",", "")
        val point = s.indexOf('.')
        return if (point >= 0) amount(s.substring(0, point)) + " పాయింట్ " + digits(s.substring(point + 1), " ")
        else if (',' in raw) amount(s) else if (s.length >= 10) digits(s, ", ") else if (s.length == 4) year(s) else amount(s)
    }

    /** First, second...: the last vowel gives way to "va". */
    private fun ordinal(s: String): String {
        if (s == "1") return "మొదటి"
        val w = amount(s)
        return when (w.last()) { '\u0C41', '\u0C3F' -> w.dropLast(1) + "వ"; '\u0C48' -> w.dropLast(1) + "య్యవ"; else -> w + "వ" }
    }

    /** In front of another noun: "crores" -> "of crores". */
    private fun of(scale: String) = if (scale.endsWith("లు")) scale.dropLast(1) else scale

    private fun day(d: String, mo: String, y: String): String =
        " ${amount(d)} ${if (mo.toInt() in 1..12 && d.toInt() in 1..31) MONTHS[mo.toInt()] else amount(mo)} ${year(y)} "

    fun normalize(text: String): String {
        val b = StringBuilder(text.length)
        for (c in Unicode.normalize(text, Form.NFC)) when {
            c.isDigit() -> b.append('0' + Character.digit(c, 10))
            // Kannada letters stand 0x80 behind the same ones of Telugu
            c in '\u0C81'..'\u0CCD' && c != '\u0CBC' && c != '\u0CBD' -> b.append(c - 0x80)
            c == '\u0C3C' || c == '\uFFFD' || Character.getType(c) == Character.FORMAT.toInt() -> {}
            c in '\u00C0'..'\u024F' -> b.append(Unicode.normalize(c.toString(), Form.NFD)[0])
            c == '\u0964' || c == '\u0965' || c == '\u2026' -> b.append('.')
            c.isWhitespace() || Character.isSpaceChar(c) || c in "\"'`“”‘’()[]{}«»" -> b.append(' ')
            else -> b.append(c)
        }
        var s = spaces.replace(b, " ").trim()
        for ((re, words) in SHORT_FORMS) s = re.replace(s) { m -> words + if (m.value.endsWith('.') && m.range.last == s.lastIndex) "." else " " }
        s = money.replace(s) { m ->
            val (sign, sum, scale) = m.destructured
            val name = MONEY[sign] ?: "రూపాయలు"
            val point = sum.indexOf('.')
            if (scale.isNotEmpty()) " ${if (sum == "1") "ఒక" else of(plain(sum))} ${of(scale)} ${if (scale.endsWith("ల")) of(name) else name} "
            else if (point < 0) " ${amount(sum.replace(",", ""))} $name "
            else {
                val small = sum.substring(point + 1).take(2).padEnd(2, '0').toLong()
                " ${amount(sum.substring(0, point).replace(",", ""))} $name " + if (small > 0) "${words(small)} ${if (name == "రూపాయలు") "పైసలు" else "సెంట్లు".takeIf { sign != "£" } ?: "పెన్నీలు"} " else ""
            }
        }
        s = date.replace(s) { day(it.groupValues[1], it.groupValues[3], it.groupValues[4]) }
        s = isoDate.replace(s) { day(it.groupValues[3], it.groupValues[2], it.groupValues[1]) }
        s = twoYears.replace(s) { " ${year(it.groupValues[1])} ${amount(it.groupValues[2])} " }
        s = time.replace(s) { m ->
            val (h, min, sec) = m.destructured
            " ${if (h.toInt() == 1) (if (sec.isEmpty()) "ఒంటి గంట" else "ఒక గంట") else amount(h) + " గంటల"} " + (if (min == "00") "" else "${amount(min)} నిమిషాల ") + if (sec.isEmpty() || sec == "00") "" else "${amount(sec)} సెకన్ల "
        }
        s = phone.replace(s) { " ${digits(it.value, ", ")} " }
        s = code.replace(s) { "${it.groupValues[1]} ${digits(it.groupValues[2], ", ")} " }
        s = ordinal.replace(s) { " ${ordinal(it.groupValues[1])} " }
        s = unit.replace(s) { m -> "${m.groupValues[1]} ${UNITS.getValue(m.groupValues[2])}" + if (m.value.endsWith('.') && m.range.last == s.lastIndex) "." else " " }
        s = range.replace(s) { m -> if (m.groupValues[2].toInt() > m.groupValues[1].toInt()) "${m.groupValues[1]} నుండి ${m.groupValues[2]}" else m.value }
        s = dashes.replace(pause.replace(s, ", "), " ").replace("%", " శాతం ").replace("&", " మరియు ")
        s = number.replace(s) { " ${plain(it.value)} " }
        s = latin.replace(s) { m -> WORDS[m.value] ?: WORDS[m.value.lowercase()] ?: ROMAN[m.value]?.let(::words) ?: if (isSpelled(m.value)) m.value.map { LETTERS[it - 'A'] }.joinToString(" ") else m.value }
        return beforeMark.replace(spaces.replace(signs(s), " "), "").trim()
    }

    /** "USB", but not "NASA". */
    private fun isSpelled(w: String) = w.all { it in 'A'..'Z' } && (w.length <= 3 || w.none { it in "AEIOUY" })

    /** Signs nobody speaks part two words; so does a full stop behind a short form. */
    private fun signs(s: String): String {
        val b = StringBuilder(s.length)
        for ((i, c) in s.withIndex()) {
            val spoken = c.isLetter() || Character.getType(c).toByte().let { it == Character.NON_SPACING_MARK || it == Character.COMBINING_SPACING_MARK }
            val keep = if (c != '.') spoken || c in ",;:!?" else {
                var a = i
                while (a > 0 && s[a - 1] !in " .,;:!?") a--
                val next = s.getOrElse(i + 1) { '\n' }
                next == '\n' || !isShort(s.substring(a, i))
            }
            b.append(if (keep) c else ' ')
        }
        return b.toString()
    }
}
