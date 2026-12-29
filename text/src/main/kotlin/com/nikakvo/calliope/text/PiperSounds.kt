// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Text rules of piper1-gpl 1.9 (GPL-3.0-or-later) that libpiper does not have: phonemize_rules.py,
// phonemize_lithuanian.py, phonemize_hebrew.py. Numbers and the Hebrew short forms are not part of the originals.
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/** Turns a text into the sounds (IPA) of a Piper voice whose rules libpiper does not know; it takes them letter by letter. */
abstract class PiperSounds internal constructor() {
    abstract fun ipa(text: String): String

    companion object {
        /** Kinds libpiper reads itself. */
        private val OWN = setOf("", "espeak", "text", "pinyin", "japanese")
        private val RULES = setOf("xh", "st", "tn")

        /** Name of the rules a voice needs besides libpiper, empty when it needs none. [type], [voice]: from the voice config. */
        fun kind(type: String, voice: String): String = when (type) {
            in OWN -> ""
            "rules" -> "rules:" + voice.lowercase().split('-', '_').first()
            else -> type
        }

        fun known(kind: String) = kind.isEmpty() || kind == "hebrew" || kind == "lithuanian" || kind.startsWith("rules:") && kind.substring(6) in RULES

        /** [espeak]: answers of the espeak-ng of libpiper, sounds not parted. Null for a kind this version does not know. */
        fun of(kind: String, espeak: Espeak, data: TinyData): PiperSounds? = when {
            kind.isEmpty() || !known(kind) -> null
            kind == "hebrew" -> PiperHebrew(data)
            kind == "lithuanian" -> PiperLithuanian(espeak, data)
            else -> PiperRules(kind.substring(6), data)
        }

        internal const val KEEP = ".,!?:;"
        internal fun nfd(s: String): String = Unicode.normalize(s, Form.NFD)
        internal fun lines(data: TinyData, name: String) = data.asset("piper/$name").toString(Charsets.UTF_8).lineSequence().filter { it.isNotEmpty() && it[0] != '#' }

        /** The spoken words with the marks each carries; a mark that stands alone goes to the word before. */
        internal fun join(tokens: List<String>, read: (Int) -> String): String {
            val out = ArrayList<String>()
            for ((i, t) in tokens.withIndex()) {
                val marks = t.filter { it in KEEP }
                val ipa = read(i)
                if (ipa.isNotEmpty()) out += ipa + marks
                else if (marks.isNotEmpty() && out.isNotEmpty()) out[out.lastIndex] += marks
            }
            return out.joinToString(" ")
        }
    }
}

/** Xhosa, Sesotho, Setswana: the longest spelling that fits, some depending on the letters around it (piper/<language>.tsv). */
internal class PiperRules(private val language: String, data: TinyData) : PiperSounds() {
    private class Rule(val left: Regex?, val right: Regex?, val ipa: String)

    private val plain = HashMap<String, String>()
    private val rules = HashMap<String, ArrayList<Rule>>()
    private val longest: Int

    init {
        for (line in lines(data, "$language.tsv")) {
            val f = line.split('\t')
            if (f.size == 2) plain[f[0]] = f[1]
            else rules.getOrPut(f[0]) { ArrayList() } += Rule(f[1].takeIf { it.isNotEmpty() }?.let { Regex("(?:$it)$") }, f[2].takeIf { it.isNotEmpty() }?.let { Regex("^(?:$it)") }, f[3])
        }
        longest = (plain.keys + rules.keys).maxOf { it.length }
    }

    override fun ipa(text: String): String {
        val tokens = BantuNumbers.spoken(text, language).split(spaces).filter { it.isNotEmpty() }
        return join(tokens) { i ->
            val word = nfd(tokens[i]).map { if (it in APOSTROPHES) '\'' else it }.filter { it.isLetter() || isMark(it) || it == '\'' || it in HYPHENS }.joinToString("")
            word.split(hyphens).filter { it.isNotEmpty() }.joinToString("") { word(it.lowercase()) }
        }
    }

    private fun word(w: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < w.length) {
            val n = (minOf(longest, w.length - i) downTo 1).firstOrNull { sound(w, i, it) != null }
            if (n != null) out.append(sound(w, i, n))
            i += n ?: 1
        }
        return out.toString()
    }

    private fun sound(w: String, at: Int, n: Int): String? {
        val s = w.substring(at, at + n)
        val fits = rules[s]?.firstOrNull { r ->
            (r.left == null || r.left.containsMatchIn(w.substring(0, at))) && (r.right == null || r.right.containsMatchIn(w.substring(at + n)))
        }
        return fits?.ipa ?: plain[s]
    }

    private companion object {
        const val APOSTROPHES = "\u2019\u02BC\u2018"
        const val HYPHENS = "-\u2010\u2011\u2013\u2014"
        val hyphens = Regex("[-\\u2010\\u2011\\u2013\\u2014]+")
        val spaces = Regex("\\s+")
        fun isMark(c: Char) = Character.getType(c) == Character.NON_SPACING_MARK.toInt()
    }
}

/** Numbers in words for [PiperRules], which has no sound for a digit. Counting forms. */
internal object BantuNumbers {
    private class Words(
        val zero: String, val units: List<String>, val point: String, val percent: String,
        /** Ten to 99, a hundred to 999, a thousand to 999 999: the count and the rest in words. */
        val tens: (Int, Int) -> String, val hundreds: (Int, String) -> String, val thousands: (Int, String, String) -> String,
    )

    private val st = run {
        val units = "nngwe pedi tharo nne hlano tshelela supa robedi robong".split(' ')
        val of = "- mabedi mararo mane mahlano tsheletseng supileng robedi robong".split(' ')
        val metso = listOf("motso o mong", "metso e mmedi", "metso e meraro", "metso e mene", "metso e mehlano", "metso e tsheletseng", "metso e supileng", "metso e robedi", "metso e robong")
        val tse = "- pedi tharo nne hlano tsheletseng supileng robedi robong".split(' ')
        Words("lefela", units, "ntlha", "phesente", { t, u ->
            if (t == 1) "leshome" + (if (u == 0) "" else " le " + metso[u - 1]) else "mashome a " + of[t - 1] + if (u == 0) "" else " a " + metso[u - 1]
        }, { h, rest -> (if (h == 1) "lekgolo" else "makgolo a " + of[h - 1]) + if (rest.isEmpty()) "" else " le $rest" },
            { k, count, rest -> (if (k == 1) "sekete" else "dikete tse " + (if (k < 10) tse[k - 1] else count)) + if (rest.isEmpty()) "" else " le $rest" })
    }

    private val tn = run {
        val units = "nngwe pedi tharo nne tlhano thataro supa robedi robongwe".split(' ')
        val of = "- mabedi mararo mane matlhano marataro supa robedi robongwe".split(' ')
        val bo = "bongwe bobedi boraro bone botlhano borataro bosupa borobedi borobongwe".split(' ')
        val tse = "- pedi tharo nne tlhano thataro supa robedi robongwe".split(' ')
        Words("lefela", units, "ntlha", "diperesente", { t, u ->
            (if (t == 1) "lesome" else "masome a " + of[t - 1]) + if (u == 0) "" else " le " + bo[u - 1]
        }, { h, rest -> (if (h == 1) "lekgolo" else "makgolo a " + of[h - 1]) + if (rest.isEmpty()) "" else " le $rest" },
            { k, count, rest -> (if (k == 1) "sekete" else "dikete tse " + (if (k < 10) tse[k - 1] else count)) + if (rest.isEmpty()) "" else " le $rest" })
    }

    private val xh = run {
        val units = "inye zimbini zintathu zine zintlanu zintandathu isixhenxe sibhozo lithoba".split(' ')
        val eli = "elinanye elinesibini elinesithathu elinesine elinesihlanu elinesithandathu elinesixhenxe elinesibhozo elinethoba".split(' ')
        val ana = "ananye anesibini anesithathu anesine anesihlanu anesithandathu anesixhenxe anesibhozo anethoba".split(' ')
        val ama = "- amabini amathathu amane amahlanu amathandathu asixhenxe asibhozo alithoba".split(' ')
        // "a" of the rest melts with the link: ikhulu elinamashumi, amakhulu amabini anamashumi
        fun link(one: Boolean, rest: String): String = when {
            rest.isEmpty() -> ""
            rest[0] == 'a' -> (if (one) " elin" else " an") + rest
            rest.startsWith("li") -> (if (one) " eline" else " ane") + rest.substring(2)
            rest.startsWith("i") -> (if (one) " eline" else " ane") + rest.substring(1)
            else -> (if (one) " elina" else " ana") + rest
        }
        Words("iqanda", units, "ichaphaza", "ekhulwini", { t, u ->
            if (t == 1) "lishumi" + (if (u == 0) "" else " " + eli[u - 1]) else "amashumi " + ama[t - 1] + if (u == 0) "" else " " + ana[u - 1]
        }, { h, rest -> (if (h == 1) "ikhulu" else "amakhulu " + ama[h - 1]) + link(h == 1, rest) },
            { k, count, rest -> (if (k == 1) "iwaka" else "amawaka " + (if (k < 10) ama[k - 1] else "a$count".replace("aa", "a"))) + link(k == 1, rest) })
    }

    private val all = mapOf("st" to st, "tn" to tn, "xh" to xh)
    private val number = py("(?<![\\w])(\\d{1,3}(?:[ ,\\u00A0]\\d{3})+(?!\\d)|\\d+)(?:[.,](\\d+))?( ?%)?")
    private val digits = py("\\d")

    fun spoken(text: String, language: String): String {
        if (text.none { it in '0'..'9' }) return text
        val w = all.getValue(language)
        fun spell(s: String) = s.map { if (it == '0') w.zero else w.units[it - '1'] }.joinToString(" ")
        val s = number.replace(text) { m ->
            val whole = m.groupValues[1].filter { it in '0'..'9' }
            val said = if (whole.length > 6 || whole.length > 1 && whole[0] == '0') spell(whole) else words(whole.toInt(), w)
            said + (if (m.groupValues[2].isEmpty()) "" else " ${w.point} " + spell(m.groupValues[2])) + if (m.groupValues[3].isEmpty()) "" else " " + w.percent
        }
        // Digits glued to letters ("COVID19", "14:30" keeps its parts apart by itself)
        return digits.replace(s) { " " + spell(it.value) + " " }
    }

    private fun words(n: Int, w: Words): String = when {
        n == 0 -> w.zero
        n < 10 -> w.units[n - 1]
        n < 100 -> w.tens(n / 10, n % 10)
        n < 1000 -> w.hundreds(n / 100, if (n % 100 == 0) "" else words(n % 100, w))
        else -> w.thousands(n / 1000, words(n / 1000, w), if (n % 1000 == 0) "" else words(n % 1000, w))
    }
}

/** espeak-ng says the sounds, a word list where the accent is and which of the three it is. */
internal class PiperLithuanian(private val espeak: Espeak, data: TinyData) : PiperSounds() {
    /** Sorted "word TAB vowel group TAB accent" lines, as one text: a map of 189 000 words takes 30 MB. */
    private val accents = data.asset("piper/lt_accents.tsv")
    private val letters = lines(data, "lt_letters.tsv").map { it.split('\t') }.associate { it[0] to (it[1] to it.getOrElse(2) { "" }.split(',').filter { p -> p.isNotEmpty() }) }
    private val called = lines(data, "lt_called.tsv").map { bare(it.substringBefore('\t').trim().lowercase()) }.toSet()

    override fun ipa(text: String): String {
        val tokens = text.split(spaces).filter { it.isNotEmpty() }
        val words = tokens.map { t -> t.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in LETTERS } }
        return join(tokens) { i ->
            val w = words[i]
            if (w.isEmpty()) "" else letter(w, words.getOrElse(i + 1) { "" }) ?: word(w).let { if (isCalled(words, tokens, i)) calling(it) else it }
        }
    }

    /** Name of a single letter, null for a word or an abbreviation. */
    private fun letter(w: String, next: String): String? =
        letters[w.lowercase()]?.takeIf { (_, before) -> before.none { next.lowercase().startsWith(it) } }?.first

    private fun word(w: String): String {
        val ipa = tag.replace(espeak.ipa("lt", w), "").trim().replace("ʂ", "s")
        val (group, mark) = accent(w.lowercase()) ?: run {
            val first = groups(ipa).firstOrNull()
            return if (first == null || ipa.any { it in MARKS }) ipa else ipa.substring(0, first) + MARKS[0] + ipa.substring(first)
        }
        return placed(ipa, group, mark)
    }

    /** Binary search in the sorted list. */
    private fun accent(word: String): Pair<Int, Char>? {
        val key = word.toByteArray()
        var low = 0
        var high = accents.size
        while (low < high) {
            var start = (low + high) ushr 1
            while (start > low && accents[start - 1] != LF) start--
            var end = start
            while (accents[end] != LF) end++
            var i = 0
            while (i < key.size && accents[start + i] == key[i]) i++
            val order = if (i == key.size) (if (accents[start + i] == TAB) 0 else -1) else (key[i].toInt() and 255) - (if (accents[start + i] == TAB) 0 else accents[start + i].toInt() and 255)
            if (order == 0) {
                val f = String(accents, start + i + 1, end - start - i - 1, Charsets.UTF_8).split('\t')
                return f[0].toInt() to f[1][0]
            }
            if (order < 0) high = start else low = end + 1
        }
        return null
    }

    /** A person spoken to: a noun of the list between commas or the ends of the sentence. */
    private fun isCalled(words: List<String>, tokens: List<String>, i: Int): Boolean =
        bare(words[i].lowercase()) in called && (i == 0 || tokens[i - 1].last() in ",:-–—") && (i == tokens.lastIndex || tokens[i].last() in ",.!?…")

    private fun calling(ipa: String): String {
        val s = placed(ipa, 0, MARKS[0])
        val at = groups(s).firstOrNull() ?: return s
        val next = s.getOrElse(at + 1) { ' ' }
        return if (next in VOWELS || next == LONG) s else s.substring(0, at + 1) + LONG + LONG + s.substring(at + 1)
    }

    /** Where the groups of vowels begin. */
    private fun groups(ipa: String) = ipa.indices.filter { ipa[it] in VOWELS && (it == 0 || ipa[it - 1] !in VOWELS && !(ipa[it - 1] == LONG && inGroup(ipa, it - 1))) }

    private fun inGroup(ipa: String, at: Int): Boolean {
        var i = at
        while (i >= 0 && ipa[i] == LONG) i--
        return i >= 0 && ipa[i] in VOWELS
    }

    /** The accent goes before the syllable of a vowel group: one consonant belongs to it, at the start of a word all do. */
    private fun placed(ipa: String, group: Int, mark: Char): String {
        val s = ipa.filter { it !in MARKS }
        val p = groups(s).getOrNull(group) ?: return ipa
        var i = p - 1
        while (i >= 0 && s[i] in SIGNS) i--
        if (i >= 0 && s[i] !in VOWELS && s[i] != ' ' && s[i] != LONG) i--
        var at = i + 1
        while (i >= 0 && s[i] !in VOWELS && s[i] != ' ') i--
        if (i < 0 || s[i] == ' ') at = i + 1
        return s.substring(0, at) + mark + s.substring(at)
    }

    private companion object {
        const val LF = '\n'.code.toByte()
        const val TAB = '\t'.code.toByte()
        const val LETTERS = "ąčęėįšųūžĄČĘĖĮŠŲŪŽ"
        const val VOWELS = "aeiouɑɐɔɛɪʊæøɘəɜ"
        const val LONG = 'ː'

        /** On a consonant. */
        const val SIGNS = "ʲʷʰ\u0329"

        /** Falling, rising, short. */
        const val MARKS = "ˈˌˋ"
        val spaces = Regex("\\s+")
        val tag = Regex("\\([^)]+\\)")
        fun bare(s: String) = s.map { c -> "ąčęėįšųūž".indexOf(c).let { if (it < 0) c else "aceeisuuz"[it] } }.joinToString("")
    }
}

/** A small model (nakdimon.onnx) adds the vowel points, rules read them. */
internal class PiperHebrew(private val data: TinyData) : PiperSounds() {
    override fun ipa(text: String): String =
        sounds(HebrewNumbers.normalize(HebrewNormalizer.improved(points.replace(text, ""))))

    internal fun sounds(text: String): String {
        if (text.isBlank()) return ""
        // Three answers for every letter: vowel point, dagesh, dot of the shin
        val answer = data.logits("nakdimon", LongArray(text.length) { number(text[it]).toLong() })
        val all = text.indices.map { i ->
            val c = text[i]
            fun of(k: Int) = answer[3 * i + k].toInt()
            val point = if (c in VOWELED) VOWELS.getOrElse(of(0)) { NONE } else NONE
            // The first answer can be a dagesh too
            Letter(ENDS[c] ?: c, if (point in SILENT) NONE else point, c in DAGESH && of(1) == 2 || point == '\u05BC', c == 'ש' && of(2) == 3)
        }
        val out = ArrayList<String>()
        var from = 0
        for (i in 0..text.length) if (i == text.length || text[i].isWhitespace()) {
            if (i > from) out += word(all.subList(from, i))
            from = i + 1
        }
        return out.filter { it.isNotEmpty() }.joinToString(" ")
    }

    private class Letter(val c: Char, val point: Char, val dagesh: Boolean, val sin: Boolean)
    private class Syllable(var onset: String, var vowel: String, var coda: String = "", val dagesh: Boolean = false)

    private fun word(w: List<Letter>): String {
        val all = ArrayList<Syllable>()
        var onset = ""
        fun close(vowel: String, dagesh: Boolean = false) { all += Syllable(onset, vowel, "", dagesh); onset = "" }
        var i = 0
        while (i < w.size) {
            val g = w[i]
            val next = w.getOrNull(i + 1)
            if (next?.c == '\'' && g.c in FOREIGN) { // the original drops these letters
                onset += FOREIGN.getValue(g.c)
                VOICED[g.point]?.let { close(it) }
                i += 2
                continue
            }
            val silent = g.c == 'א' || g.c == 'ע'
            val sound = if (g.c == 'ה' && i == w.lastIndex && !g.dagesh) "" else consonant(g)
            when {
                g.c == 'ו' && g.dagesh && g.point == NONE -> close("u")
                g.point == HIRIQ && next?.c == 'י' && next.point == NONE -> { onset += sound; close("i"); i++ }
                g.c == 'ו' && g.point == HOLAM && !g.dagesh -> close("o")
                VOICED[g.point] != null -> { onset += sound; close(VOICED.getValue(g.point)) }
                g.point == SHEVA -> { onset += sound; close("ə", g.dagesh) }
                else -> onset += if (silent) "ʔ" else sound
            }
            i++
        }
        if (all.isNotEmpty()) all.last().coda += onset
        return stressed(open(all))
    }

    /** A sheva is said (e) at the start, under a doubled letter and as the second of two; else its letter ends the syllable before. */
    private fun open(all: List<Syllable>): List<Syllable> {
        val out = ArrayList<Syllable>()
        var quiet = false
        for ((i, s) in all.withIndex()) {
            if (s.vowel == "ə") {
                if (i == 0 || s.dagesh || quiet) s.vowel = "e" else {
                    out.last().coda += s.onset
                    quiet = true
                    continue
                }
            }
            quiet = false
            out += s
        }
        return out
    }

    private fun stressed(all: List<Syllable>): String {
        val at = if (all.size == 2 && all[1].coda.isNotEmpty()) 0 else all.lastIndex
        val s = all.withIndex().joinToString("") { (i, y) -> y.onset + (if (i == at) "ˈ" else "") + y.vowel + y.coda }
        return glottal.replace(s, "")
    }

    private fun consonant(g: Letter): String = when (g.c) {
        'ש' -> if (g.sin) "s" else "ʃ"
        'ב' -> if (g.dagesh) "b" else "v"
        'כ' -> if (g.dagesh) "k" else "χ"
        'פ' -> if (g.dagesh) "p" else "f"
        else -> CONSONANTS[g.c].orEmpty()
    }

    private companion object {
        const val NONE = '\u05BF'
        const val SHEVA = '\u05B0'
        const val HIRIQ = '\u05B4'
        const val HOLAM = '\u05B9'

        /** Answers of the model by number; the first two mean no point. */
        val VOWELS = listOf(NONE, NONE) + ('\u05B0'..'\u05BC') + '\u05B7'
        val VOICED = mapOf('\u05B1' to "e", '\u05B2' to "a", '\u05B3' to "o", '\u05B4' to "i", '\u05B5' to "e", '\u05B6' to "e", '\u05B7' to "a", '\u05B8' to "a", '\u05BB' to "u")
        const val SILENT = "\u05BA\u05BC"
        const val DAGESH = "בגדהוזטיכלמנספצקשתךף"
        const val VOWELED = "אבגדהוזחטיכלמנסעפצקרשתךן"
        val ENDS = mapOf('ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ')
        val FOREIGN = mapOf('ג' to "dʒ", 'ז' to "ʒ", 'צ' to "tʃ")
        val CONSONANTS = mapOf('ה' to "h", 'י' to "j", 'ו' to "v", 'ג' to "g", 'ד' to "d", 'ח' to "χ", 'ט' to "t", 'ל' to "l", 'מ' to "m", 'נ' to "n", 'ס' to "s", 'צ' to "ts", 'ק' to "k", 'ר' to "ʁ", 'ת' to "t", 'ז' to "z")
        val points = Regex("[\\u0591-\\u05BD\\u05BF\\u05C1\\u05C2\\u05C4\\u05C5\\u05C7]")
        val glottal = Regex("ʔ(?=[^aeiouəˈ]|$)")

        private const val SIGNS = " !\"'(),-.:;?"

        /** 0 is empty, then H (Yiddish pairs), O (others), 5 (digits), the signs and the letters. */
        fun number(c: Char): Int = when (c) {
            in 'א'..'ת' -> 4 + SIGNS.length + (c - 'א')
            in '0'..'9' -> 3
            '\n', '\t' -> 4
            '\u05BE', '\u2012', '\u2013', '\u2014', '\u2015', '\u2212' -> 4 + SIGNS.indexOf('-')
            '[' -> 4 + SIGNS.indexOf('(')
            ']' -> 4 + SIGNS.indexOf(')')
            '\u00B4', '\u2018', '\u2019' -> 4 + SIGNS.indexOf('\'')
            '\u201C', '\u201D', '\u05F4' -> 4 + SIGNS.indexOf('"')
            '\u2026' -> 4 + SIGNS.indexOf(',')
            '\u05F2', '\u05F0', '\u05F1' -> 1
            else -> SIGNS.indexOf(c).let { if (it < 0) 2 else 4 + it }
        }
    }
}
