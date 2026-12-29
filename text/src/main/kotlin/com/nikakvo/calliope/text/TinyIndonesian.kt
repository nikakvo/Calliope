// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Indonesian rules of the TinyVoca voice, ported from tiny-voca-id by its contributors
// (https://github.com/0xNoramiya/tiny-voca-id, Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/** Word lists and patterns of the voice: "@name" starts a list, TAB parts the columns. */
internal class IndonesianRules(bytes: ByteArray) {
    private val lists = HashMap<String, ArrayList<List<String>>>().apply {
        var rows = ArrayList<List<String>>()
        for (line in String(bytes, Charsets.UTF_8).removeSuffix("\n").split('\n')) {
            if (line.startsWith("@")) rows = getOrPut(line.substring(1)) { ArrayList() } else rows.add(line.split('\t'))
        }
    }

    fun rows(name: String): List<List<String>> = lists.getValue(name)
    fun list(name: String): List<String> = rows(name).map { it[0] }
    fun map(name: String): Map<String, String> = rows(name).associate { it[0] to it[1] }

    val lexicon = map("leksikon")
    val roots = list("akar").toHashSet()
    val acronyms = map("akronim")
    /** A spelling that depends on the words around it: (reading, words before, words after). */
    val homographs: Map<String, List<Triple<String, List<String>, List<String>>>> =
        rows("homograf").groupBy({ it[0] }, { r -> Triple(r[1], words(r[2]), words(r[3])) })

    fun knows(word: String) = word in lexicon || word in homographs || word in roots

    private fun words(s: String) = s.split(' ').filter { it.isNotEmpty() }
}

internal class TinyIndonesian(data: TinyData) : TinyFrontend(TinyTables.id) {
    private val rules by lazy { IndonesianRules(data.asset("id/rules.txt")) }
    private val normalizer by lazy { IndonesianNormalizer(rules) }
    private val reader by lazy { IndonesianReader(rules) }

    /** The sentences of the training were short: the maker cuts at 160 letters. */
    override val maxTokens get() = 170

    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        for ((mark, piece) in chunks(normalizer.normalize(text))) {
            if (mark) {
                if (out.size == 0 || out.name(out.size - 1) != piece) out.add(piece)
                continue
            }
            for (word in reader.words(piece)) {
                if (out.lastIsSound()) out.add(SP)
                for ((sound, level) in word) out.add(sound, level)
            }
        }
        return out
    }

    /** The marks, and between them the words; an apostrophe in a word and a point between letters stay. */
    private fun chunks(text: String): List<Pair<Boolean, String>> {
        val out = ArrayList<Pair<Boolean, String>>()
        var start = 0
        fun speech(end: Int) { text.substring(start, end).trim().let { if (it.isNotEmpty()) out += false to it } }
        for ((i, c) in text.withIndex()) {
            if (c !in MARKS) continue
            val before = text.getOrElse(i - 1) { ' ' }
            val after = text.getOrElse(i + 1) { ' ' }
            if (c == '\'' && before.isLetterOrDigit() && after.isLetterOrDigit()) continue
            if (c == '.' && before.isLetter() && after.isLetter()) continue
            speech(i)
            out += true to c.toString()
            start = i + 1
        }
        speech(text.length)
        return out
    }

    private companion object {
        const val MARKS = ",.?!;:\"'()\u2014\u2026"
    }
}

/**
 * Sounds of a word. In a reading "\u00E9" is the e of "enak", "\u00EA" the one of "besar", "K" a k that stays one,
 * "'" the glottal stop, "." parts two vowels and "+" is the border to an ending.
 */
internal class IndonesianReader(private val rules: IndonesianRules) {
    private val spelled = rules.map("huruf_baca")
    private val unstressed = rules.list("fungsi").toSet()
    private val guesses: Map<String, Pair<Int, Char>> = rules.list("tebakan").withIndex().associate { (i, x) -> x.dropLast(1) to (i to x.last()) }
    private val known = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > 1000
    }

    fun words(piece: String): List<List<Pair<String, Int>>> {
        val written = WORD.findAll(piece).map { it.value }.filter { clean(it).isNotEmpty() }.toList()
        val low = written.map { clean(it) }
        val out = ArrayList<List<Pair<String, Int>>>()
        for ((i, w) in written.withIndex()) {
            val reading = reading(low[i], low.subList(maxOf(0, i - 3), i), low.subList(i + 1, minOf(low.size, i + 4)),
                capital = i > 0 && w[0].isUpperCase(), acronym = w.length > 1 && w == w.uppercase())
            for (part in reading.split(' ')) sounds(part, low[i]).let { if (it.isNotEmpty()) out += it }
        }
        return out
    }

    private fun clean(word: String): String = buildString {
        for (c in Unicode.normalize(word.lowercase(), Form.NFC)) when (c) {
            '\u00E9', '\u00EA', '\'', in 'a'..'z' -> append(c)
            '\u00E8' -> append('\u00E9')
            else -> append(Unicode.normalize(c.toString(), Form.NFD).filter { it in 'a'..'z' })
        }
    }.trim('\'')

    internal fun reading(k: String, left: List<String> = emptyList(), right: List<String> = emptyList(), capital: Boolean = false, acronym: Boolean = false): String {
        if (acronym) rules.acronyms[k.uppercase()]?.let { if (it != "eja" && it != "kata") return it }
        spelled[k]?.let { return it }
        if ('\u00E9' in k || '\u00EA' in k) return spelling(k.replace('e', '\u00EA'))
        rules.homographs[k]?.let { all ->
            for ((reading, before, after) in all) {
                if (before.isEmpty() && after.isEmpty()) return reading
                if (left.any { it in before } || right.any { it in after } || capital && "^" in before) return reading
            }
        }
        return known.getOrPut(k) { find(k) }
    }

    private fun find(k: String): String {
        rules.lexicon[k]?.let { return it }
        val plain = k.replace("'", "")
        rules.lexicon[plain]?.let { return it }
        // Fewest affixes first, then the reading with more schwas, because prefixes carry them
        return affixes(plain, 0, HashMap()).minWithOrNull(compareBy({ it.first }, { r -> -r.second.count { it == '\u00EA' } }, { it.second }))?.second
            ?: if ('e' in plain) guess(plain) else spelling(k)
    }

    private fun root(word: String): String? =
        rules.lexicon[word] ?: rules.homographs[word]?.last()?.first ?: if (word in rules.roots) spelling(word) else null

    /** Spelling without "e": two vowels are two sounds, except ai, au, oi at the end of a longer word. */
    private fun spelling(written: String, prefixed: Boolean = false): String {
        var word = written
        for ((a, b) in FOREIGN) word = word.replace(a, b)
        val cores = CORE.findAll(word).count()
        val out = StringBuilder()
        var i = 0
        while (i < word.length) {
            val two = word.substring(i, minOf(i + 2, word.length))
            if (two == "ai" || two == "au" || two == "oi") {
                if (i + 2 == word.length && (cores > 1 || prefixed)) out.append(two) else out.append(two[0]).append('.').append(two[1])
                i += 2
            } else out.append(word[i++])
        }
        return out.toString()
    }

    /** All (cost, reading) of [word] as affixes around a known root. */
    private fun affixes(word: String, depth: Int, done: HashMap<Pair<String, Int>, List<Pair<Int, String>>>): List<Pair<Int, String>> {
        done[word to depth]?.let { return it }
        val out = ArrayList<Pair<Int, String>>()
        root(word)?.let { out += 0 to it }
        if (depth < 4 && word.length >= 4) {
            for (end in ENDINGS) if (word.endsWith(end) && word.length - end.length >= 2) {
                for ((cost, r) in affixes(word.dropLast(end.length), depth + 1, done)) {
                    out += cost + (if (end in RARE) 20 else 10) to r + "+" + if (end == "isme") "ism\u00EA" else end
                }
            }
            for (p in PREFIXES) {
                if (!word.startsWith(p.written) || word.length - p.written.length < 2) continue
                val rest = word.substring(p.written.length)
                if (p.before.isNotEmpty() && rest[0] !in p.before) continue
                for ((cost, r) in affixes(p.swallowed + rest, depth + 1, done)) {
                    out += cost + (if (p.swallowed.isEmpty()) 10 else 11) to p.reading + if (p.swallowed.isEmpty()) r else r.drop(1)
                }
            }
        }
        done[word to depth] = out
        return out
    }

    /** A word whose root is unknown: its "e" is read as in the known words it looks like most. */
    private fun guess(word: String): String {
        var w = word
        var front = ""
        fun vowels(s: String) = s.count { it in VOWELS || it == 'e' }
        COMMON.firstOrNull { (written, _) -> w.startsWith(written) && vowels(w.substring(written.length)) >= 2 }?.let { (written, reading) ->
            front = reading
            w = w.substring(written.length)
        }
        var end = ""
        SHORT_ENDINGS.firstOrNull { w.endsWith(it) && vowels(w.dropLast(3)) >= 2 }?.let {
            w = w.dropLast(3)
            end = "+$it"
        }
        val letters = w.toCharArray()
        for (i in letters.indices.reversed()) {
            if (letters[i] == 'e') letters[i] = contexts(letters, i).mapNotNull { guesses[it] }.minByOrNull { it.first }?.second ?: '\u00EA'
        }
        return front + spelling(String(letters), front.isNotEmpty()) + end
    }

    /** What stands around the e at [i]; the vowels behind it are already decided. */
    private fun contexts(letters: CharArray, i: Int): List<String> {
        val left = "##" + String(letters, 0, i)
        val right = String(letters, i + 1, letters.size - i - 1) + "###"
        val vowels = right.filter { it in VOWELS }
        val n = right.indexOfFirst { it in VOWELS || it == '#' }
        val v = vowels.firstOrNull() ?: '#'
        val rest = minOf(vowels.length, 2)
        val l1 = left.takeLast(1)
        val l2 = left.takeLast(2)
        val r2 = right.take(2)
        val r3 = right.take(3)
        return listOf("a$l2|$r3", "b$l1|$r3", "c$r3", "d$l2|$r2", "e$l1|$r2", "f$r2|$rest", "g$l1|$n$v$rest", "h$n$v$rest", "i$l1|${right[0]}", "j$rest")
    }

    /** The sounds of a reading with the stress on the last but one vowel, unless that is a schwa. */
    internal fun sounds(reading: String, word: String): List<Pair<String, Int>> {
        val raw = ArrayList<String>()
        var i = 0
        while (i < reading.length) {
            val c = reading[i]
            val two = reading.substring(i, minOf(i + 2, reading.length))
            val next = reading.getOrNull(i + 1)
            if (c == '.' || c == '+') {
                if (c == '+' && i > 0 && next != null && "${reading[i - 1]}$next".let { it == "ai" || it == "au" || it == "oi" }) {
                    i++
                    raw += SINGLE.getValue(next)
                }
                i++
                continue
            }
            val pair = PAIRS[two]
            if (pair != null) {
                raw += pair
                i += 2
                continue
            }
            when {
                c == 'x' -> { if (i > 0) raw += "k"; raw += "s" }
                c == 'n' && (next == 'k' || next == 'K' || next == 'g') -> raw += "ŋ"
                c == 'k' && i > 0 && reading[i - 1] in VOWELS && (next == null || next == '+' && reading.getOrNull(i + 2).let { it == null || it !in VOWELS }) -> raw += "ʔ"
                next == c && c !in VOWELS -> {} // a double consonant is one sound
                else -> SINGLE[c]?.let { raw += it }
            }
            i++
        }
        val out = ArrayList<String>()
        for (p in raw) {
            val last = out.lastOrNull()
            if (last != null && p in SOUND_VOWELS && (last == "ə" || last == "a" && (p == "a" || p == "aɪ" || p == "aʊ"))) out += "ʔ"
            if (p == out.lastOrNull() && p !in SOUND_VOWELS) continue
            out += p
        }
        val cores = out.indices.filter { out[it] in SOUND_VOWELS }
        val stressed = when {
            cores.isEmpty() -> -1
            cores.size == 1 -> if (word in unstressed || out[cores[0]] == "ə") -1 else cores[0]
            else -> cores[cores.size - 2].let { if (out[it] != "ə") it else cores.last() }
        }
        return out.mapIndexed { j, p -> p to if (j == stressed) 1 else 0 }
    }

    /** [before]: letters allowed behind it (empty: any), [swallowed]: the first letter of the root it replaces. */
    private class Prefix(val written: String, val reading: String, val before: String, val swallowed: String)

    private companion object {
        const val VOWELS = "aiueo\u00E9\u00EA"
        val WORD = Regex("[" + IndonesianNormalizer.LETTERS + "']+")
        val CORE = Regex("ai|au|oi|[$VOWELS]")
        val FOREIGN = listOf("sch" to "s", "ph" to "f", "th" to "t", "ck" to "K", "ch" to "c", "qu" to "ku", "sh" to "sy", "ee" to "i", "oo" to "u")
        val PAIRS = mapOf("ai" to "aɪ", "au" to "aʊ", "oi" to "oɪ", "\u00E9i" to "eɪ", "ng" to "ŋ", "ny" to "ɲ", "sy" to "ʃ", "kh" to "x")
        val SINGLE = mapOf(
            'a' to "a", 'i' to "i", 'u' to "u", 'o' to "o", '\u00E9' to "e", '\u00EA' to "ə", 'b' to "b", 'c' to "tʃ", 'd' to "d", 'f' to "f", 'g' to "ɡ", 'h' to "h",
            'j' to "dʒ", 'k' to "k", 'K' to "k", 'l' to "l", 'm' to "m", 'n' to "n", 'p' to "p", 'q' to "k", 'r' to "r", 's' to "s", 't' to "t", 'v' to "v",
            'w' to "w", 'y' to "j", 'z' to "z", '\'' to "ʔ",
        )
        val SOUND_VOWELS = setOf("a", "i", "u", "o", "e", "ə", "aɪ", "aʊ", "oɪ", "eɪ")
        val ENDINGS = "kan an i nya ku mu lah kah pun in wan wati isme isasi tah".split(' ')
        val RARE = "in wan wati isme isasi tah".split(' ').toSet()
        val SHORT_ENDINGS = listOf("nya", "kan", "lah", "kah")

        private fun nasal(p: String) = p.dropLast(1).let { r ->
            listOf(
                Prefix(p + "nge", "$r\u00EAng\u00EA", "bcdglpstrwh", ""), Prefix(p + "ng", "$r\u00EAng", "aiueoghkx", ""), Prefix(p + "ng", "$r\u00EAng", "aiueo", "k"),
                Prefix(p + "ny", "$r\u00EAny", "aiueo", "s"), Prefix(p + "mper", "$r\u00EAmp\u00EAr", "", ""), Prefix(p + "m", "$r\u00EAm", "bfpv", ""),
                Prefix(p + "m", "$r\u00EAm", "aiueo", "p"), Prefix(p + "n", "$r\u00EAn", "cdjtsz", ""), Prefix(p + "n", "$r\u00EAn", "aiueo", "t"),
                Prefix(p, "$r\u00EA", if (p == "me") "lmnrwy" else "", ""),
            )
        }

        val PREFIXES = nasal("me") + nasal("pe") + listOf(
            "diper dip\u00EAr", "keber k\u00EAb\u00EAr", "keter k\u00EAt\u00EAr", "kese k\u00EAs\u00EA", "ber b\u00EAr", "ter t\u00EAr", "per p\u00EAr", "be b\u00EA r", "te t\u00EA r",
            "di di", "ke k\u00EA", "se s\u00EA", "nge ng\u00EA bcdglpstrwh", "ng ng aiueo", "ng ng aiueo k", "ny ny aiueo s", "ku ku", "kau kau", "maha maha", "pasca pasca", "antar antar",
            "non non", "pra pra", "anti anti", "multi multi", "super sup\u00EAr", "sub sub", "inter int\u00EAr", "tuna tuna", "eks \u00E9ks", "re r\u00E9", "pel p\u00EAl a",
        ).map { x -> x.split(' ').let { Prefix(it[0], it[1], it.getOrElse(2) { "" }, it.getOrElse(3) { "" }) } }

        /** Prefixes of words with an unknown root; their "e" is a schwa. */
        val COMMON = "memper diper diber keber keter berke pember member meng meny mem men me peng peny pem pen per pe ber ter ke se".split(' ').map { it to it.replace('e', '\u00EA') }
    }
}

/** Written Indonesian in the words a reader says: money, dates, times, units, short forms, addresses. */
internal class IndonesianNormalizer(private val rules: IndonesianRules) {
    private val digit = rules.list("digit")
    private val scales = rules.list("ribuan")
    private val letters = rules.map("huruf")
    private val units = rules.map("satuan")
    private val chat = rules.map("gaul")
    private val currency = rules.map("mata_uang")
    private val scale = rules.map("skala")
    private val months = rules.list("bulan")
    private val shortMonths = rules.map("bulan_singkat")
    private val domains = rules.map("domain")
    private val romanOrdinal = rules.list("romawi_urut").toSet()
    private val romanSingle = rules.list("romawi_satu").toSet()
    private val near = listOf("skor", "rasio", "digit", "tensi", "tanggal", "kode").associateWith { rules.list("konteks_$it").toSet() }
    private val macros = rules.map("makro") + mapOf("U" to "(?:" + either(units.keys) + ")", "UANG" to "(?:" + either(currency.keys) + ")", "L" to LETTERS)
    private val patterns = HashMap<Pair<String, Boolean>, Regex>()

    private val shorts = rules.rows("singkatan").map { (key, words, where) ->
        val written = key.removePrefix("=").replace(".", "\\.")
        val tail = (if (written.endsWith(".")) "" else "(?![A-Za-z])") + when (where) { "nama" -> "(?= ?[A-Z])"; "angka" -> "(?= ?[0-9])"; else -> "" }
        // The first letter and a quick look keep the many patterns cheap
        Triple(key.removePrefix("="), Regex("(?<![A-Za-z.])$written$tail", if (key.startsWith("=")) emptySet() else setOf(RegexOption.IGNORE_CASE)), words)
    }

    private fun either(items: Collection<String>) =
        items.sortedWith(compareBy({ -it.length }, { it })).joinToString("|") { x -> x.replace(".", "\\.").replace("$", "\\$") }

    private fun rx(pattern: String, ignoreCase: Boolean = false): Regex = patterns.getOrPut(pattern to ignoreCase) {
        var s = pattern
        for ((name, x) in macros) s = s.replace("{$name}", x)
        require("[:" !in s) { s } // an error on Android only
        if (ignoreCase) Regex(s, RegexOption.IGNORE_CASE) else Regex(s)
    }

    private fun String.sub(pattern: String, ignoreCase: Boolean = false, to: (List<String>, IntRange) -> String): String =
        rx(pattern, ignoreCase).replace(this) { to(it.groupValues, it.range) }

    /** The last [n] words of the sentence before [at]. */
    private fun before(text: String, at: Int, n: Int): List<String> {
        val last = rx("[.?!;] ").split(text.substring(0, at)).last()
        return rx("[{L}0-9]+").findAll(last.lowercase()).map { it.value }.toList().takeLast(n)
    }

    private fun isNear(text: String, at: Int, what: String, n: Int = 3) = before(text, at, n).any { it in near.getValue(what) }

    private fun spell(s: String) = s.lowercase().map { c -> letters[c.toString()] ?: if (c in '0'..'9') digit[c - '0'] else c.toString() }.joinToString(" ")

    private fun digits(s: String) = s.filter { it in '0'..'9' }.map { digit[it - '0'] }.joinToString(" ")

    private fun hundreds(number: Int): String {
        var n = number
        val out = ArrayList<String>()
        if (n >= 100) { out += if (n < 200) "seratus" else digit[n / 100] + " ratus"; n %= 100 }
        if (n >= 20) { out += digit[n / 10] + " puluh"; n %= 10 }
        if (n >= 12) out += digit[n - 10] + " belas" else if (n >= 10) out += if (n == 10) "sepuluh" else "sebelas" else if (n > 0) out += digit[n]
        return out.joinToString(" ")
    }

    private fun whole(written: String): String {
        val s = written.trimStart('0').ifEmpty { return "nol" }
        if (s.length > 18) return digits(s)
        val groups = s.reversed().chunked(3).map { it.reversed().toInt() }
        return groups.indices.reversed().filter { groups[it] > 0 }.joinToString(" ") { i ->
            if (i == 1 && groups[i] == 1) "seribu" else (hundreds(groups[i]) + " " + scales[i]).trim()
        }
    }

    /** As it is written in Indonesian: 12.500 or 3,14 or 007. */
    private fun number(s: String): String {
        val whole = s.substringBefore(',')
        val fraction = s.substringAfter(',', "")
        val plain = whole.replace(".", "")
        val words = if ('.' !in whole && (plain.length > 1 && plain[0] == '0' || plain.length >= 10)) digits(plain) else whole(plain)
        return words + if (fraction.isEmpty()) "" else " koma " + digits(fraction)
    }

    private fun scaled(s: String) = scale[s] ?: s.lowercase()

    private fun ordinal(n: String) = "ke" + whole(n)

    private fun year(s: String) = if (s.length == 2 && s[0] == '0') digits(s) else whole(s)

    /** Phone numbers and codes: groups of four, or those of the writer. */
    private fun grouped(s: String): String {
        val parts = rx("[^0-9]+").split(s).filter { it.isNotEmpty() }.toMutableList()
        if (parts.size == 1 && parts[0].length > 5) {
            val g = parts[0].chunked(4).toMutableList()
            if (g.last().length == 1) { val one = g.removeAt(g.lastIndex); g[g.lastIndex] += one }
            return g.joinToString(", ") { digits(it) }
        }
        return parts.joinToString(", ") { digits(it) }
    }

    private fun first(text: String): String {
        var t = text
        for ((a, b) in FRACTIONS) t = Regex("([0-9]) ?$a").replace(t) { it.groupValues[1] + " " + b }.replace(a, b)
        t = t.replace("\u2044", "/").replace("\u2103", "°C").replace("\u00BA", "°").replace('\u03BC', '\u00B5')
        t = Unicode.normalize(t, Form.NFC)
        t = buildString {
            var i = 0
            while (i < t.length) {
                val n = Character.charCount(t.codePointAt(i))
                val c = t.substring(i, i + n)
                append(if (c[0] in "\u00B5\u2026²³") c else Unicode.normalize(c, Form.NFKC))
                i += n
            }
        }
        t = t.replace('²', '2').replace('³', '3').replace('\u03BC', '\u00B5')
        t = t.map { QUOTES[it] ?: it }.filter { it != '\u00AD' && it !in '\u200B'..'\u200F' && it != '\u2060' && it != '\uFEFF' }.joinToString("")
        return rx("[ \\t\\r\\n\\u00a0]+").replace(rx("\\.{3,}").replace(t, "\u2026"), " ").trim()
    }

    private fun address(s: String): String = rx("[A-Za-z]+|[0-9]+|[._/@-]").findAll(s).joinToString(" ") { m ->
        val b = m.value
        when {
            b == "." -> "titik"
            b == "@" -> "at"
            b == "/" -> "garis miring"
            b == "-" -> "strip"
            b == "_" -> "garis bawah"
            b[0] in '0'..'9' -> if (b.length > 3 || b[0] == '0') digits(b) else whole(b)
            b.lowercase() in domains -> domains.getValue(b.lowercase())
            b.length == 1 || b.none { it in "aiueoAIUEO" } -> spell(b)
            else -> b.lowercase()
        }
    }

    private fun addresses(text: String): String {
        var t = text.sub("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}") { g, _ -> address(g[0]) }
        val url = { g: List<String>, _: IntRange ->
            val whole = rx("^https?://", true).replace(g[0], "")
            val tail = whole.takeLastWhile { it in ".,;:!?)" }
            val body = whole.dropLast(tail.length).takeWhile { it != '?' && it != '#' }
            address(body.trimEnd('/')) + tail
        }
        t = t.sub("(?:https?://|www\\.)[^ ]+", true, url)
        t = t.sub("{B}[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.(?:com|co\\.id|id|net|org|go\\.id|ac\\.id|sch\\.id|or\\.id|io|gov|edu)(?:/[A-Za-z0-9_/-]*)?{E}", false, url)
        t = t.sub("(?<![A-Za-z0-9])#([A-Za-z][A-Za-z0-9_]*)") { g, _ -> "tagar " + rx("(?<=[a-z])(?=[A-Z])|_").replace(g[1], " ") }
        return t.sub("(?<![A-Za-z0-9])@([A-Za-z][A-Za-z0-9_.]*[A-Za-z0-9_])") { g, _ -> "at " + address(g[1]) }
    }

    private fun shortForms(text: String): String {
        var t = text.sub("{B}s/d{E}", true) { _, _ -> "sampai dengan" }.sub("{B}d/a{E}", true) { _, _ -> "dengan alamat" }.sub("{B}a/n{E}", true) { _, _ -> "atas nama" }
        for ((written, re, words) in shorts) {
            if (!t.contains(written, ignoreCase = true)) continue
            val s = t
            t = re.replace(s) { m ->
                val rest = s.substring(m.range.last + 1)
                val point = if (m.value.endsWith(".") && rest.trim(' ', '"', '\'', ')').isEmpty()) "." else ""
                val say = if (m.range.first == 0 && m.value[0].isUpperCase()) words.replaceFirstChar { it.uppercaseChar() } else words
                say + point + if (rest.isNotEmpty() && rest[0] !in " ,.;:!?)\"'-/") " " else ""
            }
        }
        val s = t
        t = s.sub("(?<![A-Za-z.])(?:[A-Z]\\.){2,}(?![A-Za-z])") { g, at -> spell(g[0].replace(".", "")) + if (s.substring(at.last + 1).isBlank()) "." else "" }
        return t.sub("((?:^|[A-Z][a-z]+ ))([A-Z])\\. (?=[A-Z][a-z])") { g, _ -> g[1] + spell(g[2]) + " " }
    }

    private fun phones(text: String): String {
        val say = { g: List<String>, _: IntRange ->
            val code = rx("^\\+([0-9]{1,3})[ -]?").find(g[0])
            if (code == null) grouped(g[0]) else {
                val rest = g[0].substring(code.range.last + 1)
                "plus " + digits(code.groupValues[1]) + if (rest.isEmpty()) "" else ", " + grouped(rest)
            }
        }
        val t = text.sub("(?<![0-9A-Za-z])\\+62[ -]?[0-9]{2,4}(?:[ -]?[0-9]{3,5}){1,3}{E}", false, say)
            .sub("\\((0[0-9]{2,3})\\) ?([0-9]{3,4}(?:[ -]?[0-9]{3,4}){1,2}){E}", false, say)
            .sub("{B}08[0-9]{1,2}(?:[ .-]?[0-9]{3,5}){2,3}{E}", false, say)
            .sub("{B}0[0-9]{2,3}[ -][0-9]{3,4}(?:[ -]?[0-9]{3,4}){1,2}{E}", false, say)
            .sub("{B}1[45]00[ -]?[0-9]{3}{E}", false, say)
        return t.sub("{B}[0-9]{3,16}{E}(?![.,/:-][0-9])") { g, at -> if (isNear(t, at.first, "digit", 2)) grouped(g[0]) else g[0] }
    }

    private fun money(text: String): String {
        fun sum(n: String, size: String): Pair<String, String> {
            val cents = n.substringAfter(',', "")
            if (size.isEmpty() && cents.length == 2) return number(n.substringBefore(',')) to if (cents == "00") "" else " " + whole(cents) + " sen"
            return number(n) + (if (size.isEmpty()) "" else " " + scaled(size)) to ""
        }
        return text.sub("(?<![A-Za-z])Rp\\. ?(?=[0-9])") { _, _ -> "Rp" }
            .sub("(?<![A-Za-z\\$])({UANG}) ?({N})(?: ?({S}){E})? ?(?:-|–|s\\.d\\.|sampai dengan) ?(?:{UANG} ?)?({N})(?: ?({S}){E})?(?:,-)?") { g, _ ->
                val name = " " + currency.getValue(g[1])
                sum(g[2], g[3]).first + (if (g[3].isNotEmpty() || g[5].isEmpty()) name else "") + " sampai " + sum(g[4], g[5]).first + name
            }
            .sub("(?<![A-Za-z\\$])({UANG}) ?({N})(?: ?({S}){E})?(?:,-)?(?:/([A-Za-z][A-Za-z0-9]*))?") { g, _ ->
                val (a, cents) = sum(g[2], g[3])
                a + " " + currency.getValue(g[1]) + cents + if (g[4].isEmpty()) "" else " per " + (units[g[4]] ?: g[4])
            }
            .sub("{B}({N}) ?(USD|IDR|SGD|EUR|MYR){E}") { g, _ -> number(g[1]) + " " + currency.getValue(g[2]) }
    }

    private fun dates(text: String): String {
        val dmy = { g: List<String>, _: IntRange -> whole(g[1]) + " " + months[g[2].toInt() - 1] + " " + year(g[3]) }
        var t = text.sub("{B}((?:19|20)[0-9]{2})-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01]){E}") { g, _ -> whole(g[3]) + " " + months[g[2].toInt() - 1] + " " + whole(g[1]) }
            .sub("{B}({D})[/-]({O})[/-]((?:1[0-9]|20)[0-9]{2}|[0-9]{2}){E}", false, dmy)
            .sub("{B}({D})\\.({O})\\.((?:19|20)[0-9]{2}){E}", false, dmy)
        val s = t
        t = s.sub("{B}({D})/({O}){E}(?!/)") { g, at -> if (isNear(s, at.first, "tanggal", 2)) whole(g[1]) + " " + months[g[2].toInt() - 1] else g[0] }
            .sub("{B}({D}) ?(?:-|–) ?({D}) ({BLN}){E}") { g, _ -> whole(g[1]) + " sampai " + whole(g[2]) + " " + (shortMonths[g[3]] ?: g[3]) }
        val u = t
        return u.sub("{B}({D})[ -]({BLN}){E}(\\.?)(?:[ -]([0-9]{4}|'?[0-9]{2}){E})?") { g, at ->
            whole(g[1]) + " " + (shortMonths[g[2]] ?: g[2]) + when {
                g[4].isNotEmpty() -> " " + year(g[4].replace("'", ""))
                g[2] !in shortMonths || u.substring(at.last + 1).isBlank() -> g[3] // "Jan." keeps its point only at the very end
                else -> ""
            }
        }
    }

    private fun clock(h: String, m: String, s: String = ""): String =
        (if (h.toInt() == 0 && m.toInt() == 0) "nol nol" else whole(h)) + (if (m.toInt() > 0) " lewat " + whole(m) else "") +
            if (s.isEmpty()) "" else " menit " + whole(s) + " detik"

    private fun times(text: String): String {
        val at = "({J})[.:]([0-5][0-9])"
        val tail = "(?![0-9]|[.,:][0-9])"
        val to = " ?(?:-|–|—|s\\.d\\.|sampai dengan|sampai|hingga) ?"
        val t = text.sub("(?:pukul|jam|pkl) $at(?:(?:,? (?:dan|atau|serta)|,) $at)+$tail", true) { g, _ ->
            rx("([0-9]{1,2})[.:]([0-5][0-9])").replace(g[0]) { clock(it.groupValues[1], it.groupValues[2]) }
        }
            .sub("((?:pukul|jam|pkl) )$at$tail$to$at$tail", true) { g, _ -> g[1] + clock(g[2], g[3]) + " sampai " + clock(g[4], g[5]) }
            .sub("((?:pukul|jam|pkl) )({J}) ?(?:-|–) ?({J})(?![0-9]|[.,:/][0-9])", true) { g, _ -> g[1] + whole(g[2]) + " sampai " + whole(g[3]) }
            .sub("((?:pukul|jam|pkl) )$at(?:[.:]([0-5][0-9]))?$tail", true) { g, _ -> g[1] + clock(g[2], g[3], g[4]) }
            .sub("{B}([0-2][0-9])[.:]([0-5][0-9])$tail$to([0-2][0-9])[.:]([0-5][0-9])$tail") { g, _ -> clock(g[1], g[2]) + " sampai " + clock(g[3], g[4]) }
            .sub("{B}$at(?= ?(?:WIB|WITA|WIT){E})") { g, _ -> clock(g[1], g[2]) }
            .sub("{B}(0[0-9])\\.([0-5][0-9])$tail") { g, _ -> clock(g[1], g[2]) }
        return t.sub("{B}({J}):([0-5][0-9])(?::([0-5][0-9]))?$tail") { g, r -> if (isNear(t, r.first, "rasio")) g[0] else clock(g[1], g[2], g[3]) }
    }

    private fun scores(text: String): String {
        val t = text.sub("{B}([0-9]{1,3}) ?(?:-|–|:) ?([0-9]{1,3}){E}(?!-an)") { g, at -> if (isNear(text, at.first, "skor", 4)) whole(g[1]) + " " + whole(g[2]) else g[0] }
            .sub("{B}({N}) ?: ?({N}){E}") { g, _ -> number(g[1]) + " banding " + number(g[2]) }
            .sub("{B}([0-9]{2,3})/([0-9]{2,3})(?= ?mmHg)") { g, _ -> whole(g[1]) + " per " + g[2] }
        return t.sub("{B}([0-9]{2,3})/([0-9]{2,3}){E}") { g, at -> if (isNear(t, at.first, "tensi", 4)) whole(g[1]) + " per " + whole(g[2]) else g[0] }
            .sub("{B}24/7{E}") { _, _ -> "dua puluh empat jam tujuh hari" }
    }

    private fun ordinals(text: String): String {
        val t = text.sub("{B}([Kk])e-?([0-9]+)(?:-|–)([0-9]+){E}") { g, _ -> g[1] + ordinal(g[2]).drop(1) + " sampai " + ordinal(g[3]) }
            .sub("{B}([Kk])e-?([0-9]{1,3}(?:\\.[0-9]{3})+|[0-9]+)(?![0-9A-Za-z]|[.,][0-9])") { g, _ -> g[1] + ordinal(g[2].replace(".", "")).drop(1) }
            .sub("{B}([Kk])e-([IVXLC]+){E}") { g, _ -> roman(g[2]).let { if (it > 0) g[1] + ordinal("$it").drop(1) else g[0] } }
        return t.sub("{B}([{L}]*[a-z]) ([IVXLC]+){E}(?!\\.[A-Z])") { g, at ->
            val n = roman(g[2])
            val left = g[1].lowercase()
            if (n == 0 || g[2].length == 1 && left !in romanSingle ||
                left !in romanSingle && left !in romanOrdinal && g[2].any { it == 'L' || it == 'C' }) g[0]
            else g[1] + " " + if (left in romanOrdinal || before(t, at.first, 2).any { it in romanOrdinal }) ordinal("$n") else whole("$n")
        }
            .sub("{B}(sembilan|dua|satu|tiga|empat|lima|enam|tujuh|delapan|belas|puluh)(?:-|–)([IVX]+){E}") { g, _ -> roman(g[2]).let { if (it > 0) g[1] + " sampai " + whole("$it") else g[0] } }
            .sub("{B}([0-9]{1,3}(?:\\.[0-9]{3})+|[0-9]+)-?an{E}") { g, _ ->
                val n = g[1].replace(".", "")
                val end = n.takeLast(2)
                if (n.last() != '0') whole(n) + "-an"
                else if (end == "00" || n.length == 1) whole(n) + "an"
                else (if (n.length > 2) whole(n.dropLast(2) + "00") + " " else "") + whole(end) + "an"
            }
            .sub("{B}([Bb]er|[Kk]e)-?([2-9]|1[0-9]){E}") { g, _ -> g[1] + whole(g[2]) }
            .sub("{B}([0-9]+)-?nya{E}") { g, _ -> whole(g[1]) + "nya" }
    }

    /** "anak2" is "anak-anak", "mudah2an" "mudah-mudahan", "berjalan2" "berjalan-jalan". */
    private fun doubled(text: String): String = text.sub("{B}([A-Za-z][a-z]{2,})(?:2|²)-?(nya|an|annya|kan|lah|i|ku|mu|in)?{E}") { g, _ ->
        val word = g[1]
        if (word.none { it in "aiueo" } || word.lowercase() + "2" in units) g[0] else {
            val low = word.replaceFirstChar { it.lowercaseChar() }
            val root = if (rules.knows(low)) low else BEFORE_ROOT.firstOrNull { low.startsWith(it) && rules.knows(low.substring(it.length)) }?.let { low.substring(it.length) } ?: low
            "$word-$root${g[2]}"
        }
    }

    private fun fractions(text: String): String = text.sub("{B}([0-9]+ )?([0-9]{1,3})/([0-9]{1,4}){E}(?![/-][0-9A-Za-z])") { g, _ ->
        val a = g[2].toInt()
        val b = g[3].toInt()
        if (a >= b || !(b <= 10 || b == 12 || b == 16 || b == 100 || b == 1000) || g[2][0] == '0') g[0]
        else (if (g[1].isEmpty()) "" else whole(g[1].trim()) + " ") + when {
            a == 1 && b == 2 -> "setengah"
            a == 1 && b == 4 -> "seperempat"
            else -> (if (a == 1) "seper" else whole("$a") + " per") + whole("$b")
        }
    }

    private fun ranges(text: String) = text.sub("{B}({N}(?: ?(?:%|{U}))?) ?– ?({N})(?![0-9A-Za-z]*-)") { g, _ -> g[1] + " sampai " + g[2] }
        .sub("(?<![0-9A-Za-z-])({N}(?:%| ?{U})?) ?- ?({N})(?![0-9-]|[.,][0-9])") { g, _ -> g[1] + " sampai " + g[2] }

    private fun mathematics(text: String): String {
        var t = text
        for ((sign, words) in SIGNS) if (sign in t) t = t.sub("$sign ?(?=[0-9])") { _, _ -> "$words " }
        return t.sub("([0-9]) ?\\+ ?(?=[0-9])") { g, _ -> g[1] + " tambah " }.sub("([0-9])\\+{E}") { g, _ -> g[1] + " lebih" }
            .sub("([0-9A-Za-z]) ?= ?(?=[0-9A-Za-z])") { g, _ -> g[1] + " sama dengan " }.sub(" ?& ?") { _, _ -> " dan " }
    }

    private fun measures(text: String): String {
        val minus = { s: String -> if (s.isEmpty()) "" else "minus " }
        val t = text.sub("(?<![0-9A-Za-z.,])(-)?({N}) ?(°C|°F)") { g, _ -> minus(g[1]) + number(g[2]) + " " + units.getValue(g[3]) }
            .sub("{B}({N}) ?({S})(?={E})(?!/)(?! ?(?:persen|%))") { g, _ ->
                if (g[2] in "KMT" && g[0][g[0].length - 2] == ' ') g[0] else number(g[1]) + " " + scaled(g[2])
            }
        return t.sub("(?<![0-9A-Za-z.,])(-)?({N}) ?({U})((?:/[A-Za-z0-9]+)*){E}") { g, at ->
            if (g[3].length == 1 && isNear(t, at.first, "kode", 1)) g[0]
            else minus(g[1]) + number(g[2]) + " " + units.getValue(g[3]) + g[4].split('/').drop(1).joinToString("") { " per " + (units[it] ?: it) }
        }
            .sub("{B}({N}) ?[x×] ?({N})(?: ?[x×] ?({N}))?{E}") { g, _ -> number(g[1]) + " kali " + number(g[2]) + if (g[3].isEmpty()) "" else " kali " + number(g[3]) }
            .sub("{B}({N}) ?[xX×]{E}") { g, _ -> number(g[1]) + " kali" }
            .sub("([0-9] ?%) ?\\+ ?(?=[0-9])") { g, _ -> g[1] + " tambah " }
            .sub("(?<![0-9A-Za-z.,])(-)?({N}) ?%") { g, _ -> minus(g[1]) + number(g[2]) + " persen" }
            .sub("(?<=[a-z])/(kg|g|gr|km|m|m2|cm|jam|menit|hari|bulan|tahun|orang|liter|l|L|ml|mL|dl|dL|kgBB|pcs|bungkus|malam|bln|thn|org|bh){E}") { g, _ -> " per " + (units[g[1]] ?: g[1]) }
    }

    /** Letters and digits together: A4, COVID-19, H1N1, and numbers of documents with a slash. */
    private fun mixed(text: String): String = text.sub("{B}(RT ?[0-9]+) ?/ ?(?=RW)", true) { g, _ -> g[1] + ", " }
        .sub("(?<=[0-9A-Z])/(?=[0-9A-Z])") { _, _ -> " garis miring " }
        .sub("{B}([0-9]+(?:\\.[0-9]+){2,}){E}") { g, _ -> if (rx("^{N}$").containsMatchIn(g[1])) g[0] else g[1].split('.').joinToString(" titik ") { number(it) } }
        .sub("(?<=[A-Za-z])-(?=[0-9])") { _, _ -> " " }.sub("(?<=[0-9])-(?=[A-Za-z])") { _, _ -> " " }
        .sub("(?<=[A-Za-z])(?=[0-9])") { _, _ -> " " }.sub("(?<=[0-9])(?=[A-Za-z])") { _, _ -> " " }

    private fun numbers(text: String): String = text.sub("(^|[ (])-(?=[0-9])") { g, _ -> g[1] + "minus " }
        .sub("{B}[0-9]{1,3}(?:,[0-9]{3}){2,}{E}") { g, _ -> whole(g[0].replace(",", "")) }
        .sub("{B}(?<![0-9]\\.){N}(?![0-9]|\\.[0-9])") { g, _ -> number(g[0]) }
        .sub("{B}([0-9]+)\\.([0-9]+)(?![0-9])") { g, _ -> number(g[1]) + " koma " + digits(g[2]) }
        .sub("[0-9]+") { g, _ -> " " + number(g[0]) + " " }

    private fun chatWords(text: String): String = text.sub("(?<![{L}'.])[A-Za-z][a-z]*(?![{L}])") { g, _ ->
        val s = g[0]
        val words = chat[s] ?: if (s[0].isUpperCase()) chat[s.replaceFirstChar { it.lowercaseChar() }] else null
        if (words == null) s else if (s[0].isUpperCase()) words.replaceFirstChar { it.uppercaseChar() } else words
    }.sub("{B}[Ww][Kk](?:[Ww][Kk]?)+{E}") { _, _ -> "wekaweka" }

    private fun capitals(text: String): String {
        val words = rx("[{L}]+").findAll(text).map { it.value }.toList()
        val shouted = words.size >= 3 && words.filter { it == it.uppercase() }.sumOf { it.length } >= 0.7 * words.sumOf { it.length }
        return text.sub("(?<![{L}'])[A-Z]{2,}(?![{L}])") { g, _ ->
            val s = g[0]
            val how = rules.acronyms[s]
            val vowel = s.any { it in "AIUEO" }
            when {
                how == "eja" -> spell(s)
                how != null -> s
                rules.knows(s.lowercase()) -> if (shouted || s.length >= 3) s.lowercase() else spell(s)
                shouted && vowel -> s.lowercase()
                s.length <= 3 || !vowel || rx("[^AIUEO]{4}|^[^AIUEO]{3}|[^AIUEO]{3}$").containsMatchIn(s) -> spell(s)
                else -> s
            }
        }.sub("{B}pH{E}") { _, _ -> "pe ha" }.sub("(?<![{L}'0-9])([B-HJ-Zb-hj-z])(?![{L}'0-9])") { g, _ -> spell(g[1]) }
    }

    private fun last(text: String): String {
        var t = text.sub("{B}dan/atau{E}", true) { _, _ -> "dan atau" }.sub("(?<=[A-Za-z]) ?/ ?(?=[A-Za-z])") { _, _ -> " atau " }.replace('–', '—')
        // "pohon - pohon", "anak - anaknya": a doubled word written with spaces, not a pause
        t = t.sub("([A-Za-z]{3,}) - ([A-Za-z]{3,})(?![A-Za-z])") { g, _ ->
            val a = g[1].lowercase()
            val b = g[2].lowercase()
            if (a.endsWith(b) || b.startsWith(a)) g[1] + "-" + g[2] else g[0]
        }
        t = t.sub(" -{1,2} |--+") { _, _ -> "—" }.sub("([{L}])-(?![{L}])|(?<![{L}])-") { g, _ -> g[1] + " " }
        t = String(CharArray(t.length) { if (isLetter(t[it]) || t[it] in KEPT) t[it] else ' ' })
        t = t.sub(" +") { _, _ -> " " }.sub(" +([,.?!;:)…])") { g, _ -> g[1] }.sub("\\( +") { _, _ -> "(" }.sub(" ?— ?") { _, _ -> "—" }
            .sub("\\( ?\\)|\"\"") { _, _ -> "" }.sub("([,;:])(?:[,;:])+") { g, _ -> g[1] }
        return t.sub(" +") { _, _ -> " " }.trim()
    }

    /** As the maker of the voice reads it. */
    internal fun original(text: String): String {
        var t = shortForms(addresses(first(text)))
        val numbers = t.any { it in '0'..'9' }
        if (numbers) t = scores(times(dates(money(phones(t)))))
        t = ordinals(t)
        if (numbers) t = ranges(fractions(doubled(t)))
        t = mathematics(t)
        t = mixed(measures(t))
        if (numbers) t = numbers(t)
        return last(capitals(chatWords(t)))
    }

    /** What the original leaves out or reads wrong: letters of other languages, decimals with a point, 500,000, years before Christ, coordinates, life dates. */
    internal fun improved(text: String): String {
        var t = Unicode.normalize(text, Form.NFC)
        if (t.any(::isForeign)) t = t.map { c -> if (!isForeign(c)) c.toString() else FOREIGN[c] ?: Unicode.normalize(c.toString(), Form.NFD).filter { it.code < 128 } }.joinToString("")
        t = t.sub("{B}Ph\\.? ?D(?:\\.|(?![A-Za-z]))") { g, at -> "pe ha de" + if (g[0].endsWith(".") && t.substring(at.last + 1).isBlank()) "." else "" }
        if (t.none { it in '0'..'9' }) return t.sub("{B}([IVX]+)/(?=[A-Z][a-z])") { g, _ -> g[1] + " " }
        t = t.sub("(?<![0-9.,])0\\.([0-9]{3,})(?![0-9]|[.,][0-9])") { g, _ -> "0," + g[1] }
            .sub("(?<![0-9.,])([0-9]{1,3}(?:,000)+)(?![0-9]|[.,][0-9])") { g, _ -> g[1].replace(',', '.') }
        val s = t
        t = s.sub("(?<![0-9.,])([0-9]+)\\.([0-9]{1,2})(?= ?(?:%|°|(?:{U}|{S}){E}))") { g, at -> if (before(s, at.first, 1).any { it in HOUR }) g[0] else g[1] + "," + g[2] }
        t = t.sub("([0-9]) ?[\u2032'\u2019](?= ?[0-9]+(?:[.,][0-9]+)? ?[\u2033\"\u201D]| ?(?:LS|LU|BT|BB){E})") { g, _ -> g[1] + " menit " }
            .sub("(menit +[0-9]+(?:[.,][0-9]+)?) ?[\u2033\"\u201D]") { g, _ -> g[1] + " detik " }
            .sub("((?:menit|detik|°) *)(LS|LU|BT|BB){E}") { g, _ -> g[1] + " " + SIDES.getValue(g[2]) }
            .sub("([0-9]|abad ke-[IVX]+) SM{E}") { g, _ -> g[1] + " sebelum Masehi" }
            .sub("((?:tahun|abad(?: ke)?)[ -][0-9]+) M{E}(?! [0-9])", true) { g, _ -> g[1] + " Masehi" }
            .sub("{B}((?:1[0-9]|20)[0-9]{2}) ?[-–—] ?(?={D} {BLN}{E})") { g, _ -> g[1] + " sampai " }
        return t.sub("{B}([IVX]+)/(?=[A-Z][a-z])") { g, _ -> g[1] + " " }
    }

    fun normalize(text: String): String = original(improved(text))

    companion object {
        internal const val LETTERS = "A-Za-zÀ-ÖØ-öø-ÿ"
        private const val KEPT = " ,.?!;:\"'()—…-"
        private fun isLetter(c: Char) = c in 'A'..'Z' || c in 'a'..'z' || c in 'À'..'Ö' || c in 'Ø'..'ö' || c in 'ø'..'ÿ'
        private val FRACTIONS = listOf("½" to "1/2", "¼" to "1/4", "¾" to "3/4", "⅓" to "1/3", "⅔" to "2/3", "⅕" to "1/5", "⅛" to "1/8")
        private val SIGNS = listOf("≥" to "lebih dari atau sama dengan", "≤" to "kurang dari atau sama dengan", ">" to "lebih dari", "<" to "kurang dari", "±" to "kurang lebih", "~" to "sekitar")
        private val HOUR = setOf("pukul", "jam", "pkl")
        private val SIDES = mapOf("LS" to "lintang selatan", "LU" to "lintang utara", "BT" to "bujur timur", "BB" to "bujur barat")
        /** Latin letters without a rule of their own; the original leaves a gap there. */
        private fun isForeign(c: Char) = c in '\u0100'..'\u024F' || c in '\u1E00'..'\u1EFF' || c == 'ß'
        private val FOREIGN = mapOf('ß' to "ss", 'ł' to "l", 'Ł' to "L", 'đ' to "d", 'Đ' to "D", 'ı' to "i", 'œ' to "e", 'Œ' to "E", 'ș' to "sy", 'ş' to "sy", 'š' to "sy", 'Ș' to "Sy", 'Ş' to "Sy", 'Š' to "Sy",
            'č' to "c", 'ć' to "c", 'ž' to "z", 'ə' to "a")
        private val BEFORE_ROOT = listOf("ber", "ter", "se", "ke", "di", "me", "pe")
        private val QUOTES: Map<Char, Char> = ("\u2018'\u2019'\u201A'\u201B'`'\u00B4'\u02BC'\u201C\"\u201D\"\u201E\"\u00AB\"\u00BB\"\u2010-\u2011-\u2012\u2013\u2015\u2014\u2212-[({(])})")
            .chunked(2).associate { it[0] to it[1] }
        private val VALID = Regex("C{0,3}(?:XC|XL|L?X{0,3})(?:IX|IV|V?I{0,3})")

        private fun roman(s: String): Int {
            if (!VALID.matches(s)) return 0
            val v = s.map { when (it) { 'I' -> 1; 'V' -> 5; 'X' -> 10; 'L' -> 50; else -> 100 } }
            return v.indices.sumOf { if (it + 1 < v.size && v[it + 1] > v[it]) -v[it] else v[it] }
        }
    }
}
