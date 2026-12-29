// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Russian rules of the TinyVoca voice, ported from https://github.com/yilbegan/tiny-voca-ru
// (Apache License 2.0). Stress dictionary and stress models: ruaccent (MIT License).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode
import kotlin.math.exp

/** What a front end needs beside its rules: files of the app and small models. */
interface TinyData {
    fun asset(name: String): ByteArray

    /** Answer of a text model ("accent" or "omograph") for one sequence, all numbers in a row. */
    fun logits(model: String, ids: LongArray): FloatArray
}

/** Marks and pauses as the Russian voice and the Kazakh one, made from it, know them. */
internal abstract class TinyMarks(table: TinySymbols) : TinyFrontend(table) {
    /** A mark, or the sounds of the words between two marks. */
    protected class Piece(val mark: String?, val words: List<List<Pair<String, Int>>> = emptyList())

    protected fun layout(pieces: List<Piece>): Tokens {
        val lastSpeech = pieces.indexOfLast { it.mark == null }
        val names = ArrayList<String>().apply { add(BOS) }
        val levels = ArrayList<Int>().apply { add(0) }
        var seen = false

        fun lastMark() = names.lastOrNull { it != "\"" } ?: BOS
        fun dropPauses(which: Set<String>) {
            while (names.size > 1 && names.last() in which) {
                names.removeAt(names.lastIndex)
                levels.removeAt(levels.lastIndex)
            }
        }
        for ((index, p) in pieces.withIndex()) {
            if (p.mark == null) {
                for (word in p.words) {
                    if (table.isSound(names.last())) { names += SP; levels += 0 }
                    for ((phone, level) in word) { names += phone; levels += level }
                    seen = true
                }
                continue
            }
            val follows = index < lastSpeech
            val token = when (p.mark) {
                "'" -> continue
                "(", ")", "—" -> if (!seen || !follows || lastMark() in PAUSE_OR_END) continue else ","
                "…" -> if (follows) {
                    if (!seen || lastMark() in PAUSE_OR_END) continue else ","
                } else {
                    if (pieces.drop(index + 1).any { it.mark == "!" || it.mark == "?" }) continue else "."
                }
                in END -> if (!follows) p.mark else if (!seen || lastMark() in PAUSE_OR_END) continue else ","
                else -> p.mark
            }
            if (token in PAUSE) {
                if (!seen) continue
                if ((token == ";" || token == ":") && names.last() == ",") dropPauses(setOf(","))
                if (lastMark() in PAUSE_OR_END) continue
            } else if (token in END) {
                dropPauses(PAUSE)
                if (lastMark() in END) continue
            }
            if (names.last() != token) { names += token; levels += 0 }
        }
        return Tokens(table).apply { for (i in 1 until names.size) add(names[i], levels[i]) }
    }

    private companion object {
        val END = setOf(".", "!", "?")
        val PAUSE = setOf(",", ";", ":", "—")
        val PAUSE_OR_END = END + PAUSE
    }
}

internal class TinyRussian(data: TinyData) : TinyMarks(TinyTables.ru) {
    private val stress = RussianStress(data)

    override fun tokens(text: String): Tokens {
        return layout(pieces(stress.accentuate(RussianNormalizer.normalize(text))))
    }

    private fun pieces(text: String): List<Piece> {
        val out = ArrayList<Piece>()
        val words = ArrayList<String>()
        fun flush() {
            val phrase = if (words.isEmpty()) emptyList() else RussianSounds.phrase(words)
            if (phrase.isNotEmpty()) out += Piece(null, phrase)
            words.clear()
        }
        for (m in token.findAll(text)) {
            if (m.value.length == 1 && m.value[0] in RussianText.MARKS) {
                flush()
                out += Piece(m.value)
            } else words += m.value
        }
        flush()
        return out
    }

    private companion object {
        val token = Regex("[${RussianText.MARKS_RE}]|[^\\s${RussianText.MARKS_RE}]+")
    }
}

/** Marks, spaces and stress signs in one form; a stressed vowel has "+" before it. */
internal object RussianText {
    const val MARKS = ",.?!;:\"'()—…"
    const val MARKS_RE = ",.?!;:\"'()—…"
    const val LETTER = "а-яёА-ЯЁ"
    const val VOWELS = "аеёиоуыэюяАЕЁИОУЫЭЮЯ"
    private val same = HashMap<Char, String>().apply {
        for (c in "«»„“”‟") put(c, "\"")
        for (c in "‘’‚‛`´") put(c, "'")
        put('[', "("); put('{', "("); put(']', ")"); put('}', ")")
        for (c in "\u2212\u2010\u2011") put(c, "-")
        put('\u2012', "\u2013"); put('\u2015', "\u2014")
        for (c in "\u00A0\u2009\u202F\u2007") put(c, " ")
        put('℃', "°C"); put('¼', "1/4"); put('½', "1/2"); put('¾', "3/4"); put('⅓', "1/3"); put('⅔', "2/3")
    }
    private val accent = Regex("([$VOWELS])[\u0301\u0300]")
    private val latin = Regex("[\u00C0-\u024F]")
    private val marks = Regex("[\u0300-\u036F]")
    private val dots = Regex("\\.{3,}")
    private val dash = Regex("-{2,}|\u2013")
    private val loneHyphen = Regex("(?<![$LETTER+])-|-(?![$LETTER+])")
    private val stray = Regex("[^\\s$LETTER+\\-$MARKS_RE]")
    private val dashAfter = Regex("(?<=\\S)—")
    private val dashBefore = Regex("—(?=\\S)")
    private val twoDotsAfter = Regex("(?<=[?!])\\.\\.(?!\\.)")
    private val twoDots = Regex("(?<!\\.)\\.\\.(?!\\.)")
    private val spaces = Regex("\\s+")

    fun unify(text: String): String {
        var s = buildString { for (c in Unicode.normalize(text, Form.NFC)) same[c]?.let { append(it) } ?: append(c) }
        s = accent.replace(s) { "+" + it.groupValues[1] }
        s = latin.replace(s) { Unicode.normalize(it.value, Form.NFD).take(1) }
        return dots.replace(marks.replace(s, ""), "…")
    }

    fun tidy(text: String): String {
        var s = dash.replace(text, "—")
        s = loneHyphen.replace(s, " — ")
        s = stray.replace(s, " ")
        s = dashAfter.replace(s, " —")
        s = dashBefore.replace(s, "— ")
        s = twoDotsAfter.replace(s, "")
        s = twoDots.replace(s, ".")
        return spaces.replace(s, " ").trim()
    }
}

/**
 * The stress dictionary: a line per word ("з+амок зам+ок"), sorted by the word without "+" and with
 * е for ё, one byte per letter. Searched in place: 400 000 words as objects would take tens of MB.
 */
internal class RussianDictionary(private val bytes: ByteArray) {
    fun find(key: String): List<String> {
        val want = ByteArray(key.length) { code(key[it]) }
        var low = 0
        var high = bytes.size
        while (low < high) {
            var at = (low + high) / 2
            while (at > low && bytes[at - 1] != NEWLINE) at--
            var end = at
            while (bytes[end] != NEWLINE) end++
            val c = compare(at, want)
            if (c == 0) return line(at, end)
            if (c < 0) low = end + 1 else high = at
        }
        return emptyList()
    }

    private fun compare(at: Int, want: ByteArray): Int {
        var i = at
        for (w in want) {
            while (bytes[i] == PLUS) i++
            val b = if (bytes[i] == YO) YE else bytes[i]
            if (b == NEWLINE || b == SPACE) return -1
            if (b != w) return (b.toInt() and 255) - (w.toInt() and 255)
            i++
        }
        while (bytes[i] == PLUS) i++
        return if (bytes[i] == NEWLINE || bytes[i] == SPACE) 0 else 1
    }

    private fun line(at: Int, end: Int) = String(CharArray(end - at) { i ->
        (bytes[at + i].toInt() and 255).let { if (it < 128) it.toChar() else 'а' + (it - 128) }
    }).split(' ')

    private companion object {
        const val NEWLINE = '\n'.code.toByte()
        const val SPACE = ' '.code.toByte()
        const val PLUS = '+'.code.toByte()
        val YO = code('ё')
        val YE = code('е')
        fun code(c: Char): Byte = (if (c.code < 128) c.code else if (c in 'а'..'ё') c - 'а' + 128 else 1).toByte()
    }
}

/** Puts "+" before the stressed vowel of every word and restores ё. */
internal class RussianStress(private val data: TinyData) {
    private val dictionary by lazy { RussianDictionary(data.asset("ru/stress.bin")) }
    private val pieces by lazy {
        String(data.asset("ru/omograph_vocab.txt"), Charsets.UTF_8).trimEnd('\n').split('\n').withIndex().associate { (i, s) -> s to i.toLong() }
    }
    private val guessed = HashMap<String, String?>()

    fun accentuate(text: String): String {
        val chosen = homographs(text).associate { (start, end, readings) -> start to choose(text, start, end, readings) }
        val found = word.findAll(text).toList()
        val words = found.mapTo(ArrayList()) { finish(stressed(it.range.first, it.value, chosen)) }
        for (i in 1 until words.size) {
            // не́ был
            val between = text.substring(found[i - 1].range.last + 1, found[i].range.first)
            if (fold(words[i - 1]) == "не" && fold(words[i]) in NE_STRESSED && between.isNotEmpty() && between.isBlank() &&
                '+' !in found[i - 1].value && '+' !in found[i].value
            ) {
                words[i - 1] = apply(found[i - 1].value, "н+е")
                words[i] = words[i].replace("+", "")
            }
        }
        val out = StringBuilder()
        var end = 0
        found.forEachIndexed { i, m ->
            out.append(text, end, m.range.first).append(words[i])
            end = m.range.last + 1
        }
        return out.append(text, end, text.length).toString()
    }

    private fun fold(w: String) = w.lowercase().replace("+", "").replace('ё', 'е')

    private fun lookup(w: String) = dictionary.find(fold(w))

    /** Known readings of a word, the most frequent one first. */
    private fun readings(part: String): List<String> {
        val w = part.lowercase().replace("+", "")
        if (w in CLITICS) return emptyList()
        var found = lookup(w)
        if ('ё' in w) found = found.filter { it.replace("+", "") == w }
        if (found.isNotEmpty()) return found
        if ('ё' in w) return listOf(w)
        val v = w.indices.filter { w[it] in VOWELS }
        return if (v.size == 1) listOf(w.substring(0, v[0]) + "+" + w.substring(v[0])) else emptyList()
    }

    private fun choices(part: String): List<String> {
        val w = part.lowercase().replace("+", "")
        return readings(w).filter { '+' in it && it.replace("+", "") == w }.takeIf { it.size > 1 } ?: emptyList()
    }

    private fun homographs(text: String): List<Triple<Int, Int, List<String>>> {
        val out = ArrayList<Triple<Int, Int, List<String>>>()
        for (m in word.findAll(text)) {
            val w = m.value
            if ('+' in w) continue
            var at = m.range.first
            if ('-' in w && lookup(w).isNotEmpty()) {
                choices(w).let { if (it.isNotEmpty()) out += Triple(at, at + w.length, it) }
                continue
            }
            val lower = parts(w)
            w.split('-').forEachIndexed { i, part ->
                if (lower[i].isNotEmpty()) choices(lower[i]).let { if (it.isNotEmpty()) out += Triple(at, at + part.length, it) }
                at += part.length + 1
            }
        }
        return out
    }

    private fun stressed(start: Int, w: String, chosen: Map<Int, String>): String {
        if ('+' in w) return w
        if ('-' in w) lookup(w).firstOrNull()?.let { return apply(w, chosen[start] ?: it) }
        val lower = parts(w)
        var at = start
        return w.split('-').mapIndexed { i, part ->
            val l = lower[i]
            val s = if (l.isEmpty()) null else chosen[at] ?: readings(l).firstOrNull() ?: guess(l)
            at += part.length + 1
            if (s != null && fold(s) == fold(part)) apply(part, s) else part
        }.joinToString("-")
    }

    /** Stress of a word that is not in the dictionary, from a small model that reads its letters. */
    private fun guess(w: String): String? {
        if (w.length > 58 || w.none { it in VOWELS }) return null
        if (guessed.size > 2000) guessed.clear()
        return guessed.getOrPut(w) {
            val ids = LongArray(w.length + 2) { if (it == 0) 2 else if (it > w.length) 3 else (LETTERS.indexOf(w[it - 1]) + 1L).let { n -> if (n > 0) n + 3 else 1 } }
            val r = data.logits("accent", ids)
            var best = -1
            var bestP = -1.0
            for (i in w.indices) if (w[i] in VOWELS) {
                val row = (i + 1) * 3
                val p = 1.0 / (0..2).sumOf { exp(r[row + it].toDouble() - r[row + 1]) }
                if (p > bestP) { best = i; bestP = p }
            }
            w.substring(0, best) + "+" + w.substring(best)
        }
    }

    /** The reading of a homograph that fits its sentence best. */
    private fun choose(text: String, start: Int, end: Int, readings: List<String>): String {
        val from = sentenceEnd.findAll(text).takeWhile { it.range.last < start }.lastOrNull()?.let { it.range.last + 1 } ?: 0
        val to = sentenceEnd.find(text, end)?.range?.first ?: text.length
        val left = ids(text.substring(from, start))
        val w = ids(text.substring(start, end))
        val right = ids(text.substring(end, to))
        return readings.maxByOrNull { r ->
            val c = ids(r, keepPlus = true)
            // 512 tokens at most: the context nearest to the word stays
            val room = (512 - 5 - w.size - c.size).coerceAtLeast(0)
            val half = room / 2
            val (l, rt) = when {
                left.size + right.size <= room -> left to right
                left.size <= half -> left to right.take(room - left.size)
                right.size <= room - half -> left.takeLast(room - right.size) to right
                else -> left.takeLast(half) to right.take(room - half)
            }
            val s = data.logits("omograph", (listOf(2L) + l + 30522L + w + 30523L + rt + 3L + c + 3L).take(512).toLongArray())
            s[1].toDouble() - s[0]
        }!!
    }

    private fun ids(text: String, keepPlus: Boolean = false): List<Long> {
        val out = ArrayList<Long>()
        val t = (if (keepPlus) text else text.replace("+", "")).lowercase()
        var i = 0
        while (i < t.length) {
            if (t[i].isWhitespace()) { i++; continue }
            var end = i + 1
            if (t[i].isLetterOrDigit()) while (end < t.length && t[end].isLetterOrDigit()) end++
            piece(t.substring(i, end), out)
            i = end
        }
        return out
    }

    private fun piece(token: String, out: MutableList<Long>) {
        val found = ArrayList<Long>()
        var start = 0
        while (start < token.length && token.length <= 100) {
            var end = token.length
            var id: Long? = null
            while (end > start) {
                id = pieces[if (start == 0) token.substring(0, end) else "##" + token.substring(start, end)]
                if (id != null) break
                end--
            }
            if (id == null) break
            found += id
            start = end
        }
        if (start < token.length) out += 1L else out += found
    }

    private companion object {
        const val VOWELS = "аеёиоуыэюя"
        /** Letters of the accent model from number 4 on. */
        const val LETTERS = "'-.?`ce\u0301абвгдежзийклмнопрстуфхцчшщъыьэюяё"
        val CLITICS = ("без безо в во для до за из изо к ко на над о об обо от ото по под подо пред предо при про с со у и а но ни не же ж " +
            "ли ль бы б").split(' ').toSet()
        val ENCLITICS = setOf("то", "ка", "либо", "нибудь", "таки")
        val PROCLITICS = setOf("кое", "кой")
        val NE_STRESSED = setOf("был", "было", "были")
        val word = Regex("[а-яёА-ЯЁ+]+(?:-[а-яёА-ЯЁ+]+)*")
        val sentenceEnd = Regex("(?<=[.!?…])[\"')\\]»“]?\\s+|\\n+")

        /** Parts of a word with hyphens; empty for one that is never stressed. */
        fun parts(w: String): List<String> = w.lowercase().split('-').let { p ->
            p.mapIndexed { i, s -> if (s in CLITICS || i > 0 && s in ENCLITICS || i < p.lastIndex && s in PROCLITICS) "" else s }
        }

        /** Marks and ё of [reading] on [w], which keeps its capitals. */
        fun apply(w: String, reading: String): String {
            var i = 0
            return buildString { for (c in reading) append(if (c == '+') c else if (w[i++].isUpperCase()) c.uppercaseChar() else c) }
        }

        fun finish(w: String): String {
            val lower = parts(w.replace("+", ""))
            return w.split('-').mapIndexed { i, p -> if (lower[i].isNotEmpty()) p.replace("+ё", "ё").replace("+Ё", "Ё") else p.replace("+", "") }.joinToString("-")
        }
    }
}

/** Sounds of stressed words. */
internal object RussianSounds {
    private class Part(val text: String, val key: String, val hyphen: Boolean, val stressed: Boolean)

    private class Sound(
        var phone: String, val letter: Char = NONE, var context: String = "", val stressed: Boolean = false, var full: Boolean = false,
    ) {
        var last = false
        var initial = false
        var final = false
        var loan = false
        var unit = 0
        val vowel get() = phone in VOWEL_PHONES
    }

    private const val NONE = '\u0000'
    private const val VOWELS = "аеёиоуыэюя"
    private const val SOFTENING = "еёиюяь"
    private const val IOTATED = "яюеё"
    private const val HUSHING = "жшц"
    private val VOWEL_PHONES = setOf("a", "o", "e", "i", "u", "ɨ", "ɐ", "ə")
    private val vowel = mapOf('а' to "a", 'я' to "a", 'о' to "o", 'ё' to "o", 'у' to "u", 'ю' to "u", 'э' to "e", 'е' to "e", 'ы' to "ɨ", 'и' to "i")
    private val consonant = ("б b в v г ɡ д d ж ʐ з z й j к k л l м m н n п p р r с s т t ф f х x ц ts ч tɕ ш ʂ щ ɕ").split(' ').chunked(2).associate { it[0][0] to it[1] }
    private val HAS_SOFT = "p b t d k ɡ f v s z x m n l r".split(' ').toSet()
    private val SOFT = HAS_SOFT.map { it + "ʲ" }.toSet() + setOf("tɕ", "ɕ", "j")
    private val voiced = "p b pʲ bʲ t d tʲ dʲ k ɡ kʲ ɡʲ f v fʲ vʲ s z sʲ zʲ ʂ ʐ".split(' ').chunked(2).associate { it[0] to it[1] }
    private val voiceless = voiced.entries.associate { it.value to it.key }
    private val VOICELESS = voiced.keys + setOf("ɕ", "x", "xʲ", "ts", "tɕ")

    private fun words(s: String) = s.split(' ').toSet()
    private val KEEP_G = words("ого много немного строго нестрого убого дорого недорого полого отлого разлого")
    private val NONREDUCING = words("но то что чтоб радио какао трио кредо боа")
    private val PROCLITICS = words(
        "без безо в во для до за из изо к ко на над надо о об обо от ото по под подо пред предо при про с со у через сквозь между перед передо не ни",
    )
    private val ENCLITICS = words("бы б же ж ли ль")

    private val clusters = listOf(
        "ть?ся$" to "ца", "вств" to "ств", "стск" to "ск", "н[тд](?=ск|ц)" to "н", "нтг" to "нг", "ндш" to "нш", "стн" to "сн", "здн" to "зн",
        "стл" to "сл", "лнц" to "нц", "рдц" to "рц", "[тд]ств" to "цтв", "[тд]ск(?=(ий|ая|ое|ие|ого|ому|ом|ой|ую|их|им|ими|а|у|е)?$)" to "цк",
    ).map { Regex(it.first) to it.second }
    private val notLetter = Regex("[^а-яё+]")
    private val strayStress = Regex("\\+(?![$VOWELS])")
    private val hardE = Regex("[бвгджзклмнпрстфхц]\\+?э")

    /** The words of a phrase with their unstressed neighbours, as sounds with their stress. */
    fun phrase(words: List<String>): List<List<Pair<String, Int>>> = groups(words.flatMap { parts(it) }).mapNotNull { g ->
        var s: List<Sound> = sounds(g)
        velar(s)
        voicing(s)
        soften(s)
        s = merge(s)
        reduce(s)
        s.map { it.phone to if (it.stressed) 1 else 0 }.takeIf { it.isNotEmpty() }
    }

    private fun parts(word: String): List<Part> = word.lowercase().split('-').mapIndexedNotNull { i, p ->
        val text = strayStress.replace(notLetter.replace(p, ""), "")
        val key = text.replace("+", "")
        if (key.isEmpty()) null else Part(text, key, i > 0, '+' in text || 'ё' in key)
    }

    private fun groups(parts: List<Part>): List<List<Part>> {
        val groups = ArrayList<MutableList<Part>>()
        var pending = ArrayList<Part>()
        for (p in parts) {
            val last = groups.lastOrNull()?.last()
            if (p.stressed) {
                pending += p
                groups += pending
                pending = ArrayList()
            } else if (last != null && pending.isEmpty() && (p.hyphen || p.key in ENCLITICS || last.stressed && last.key in PROCLITICS)) {
                groups.last() += p
            } else pending += p
        }
        if (pending.isNotEmpty()) if (groups.isNotEmpty()) groups.last() += pending else groups += pending
        return groups
    }

    private fun respell(word: String): String {
        val plain = word.replace("+", "")
        var s = RussianTables.words[plain] ?: stem(plain) ?: plain
        for ((re, to) in clusters) s = re.replace(s, to)
        if ((s.endsWith("ого") || s.endsWith("его")) && plain !in KEEP_G) s = s.dropLast(2) + "во"
        return if (s != plain) restress(word, s) else word
    }

    private fun stem(plain: String): String? {
        for (cut in plain.length downTo 1) {
            val stem = plain.substring(0, cut)
            val ending = plain.substring(cut)
            if (ending in RussianTables.nounEndings) RussianTables.nounStems[stem]?.let { return it + ending }
            if (ending in RussianTables.adjectiveEndings) RussianTables.adjectiveStems[stem]?.let { return it + ending }
        }
        return null
    }

    /** The stress marks of [source] on the same vowels (by their number) of [target]. */
    private fun restress(source: String, target: String): String {
        val marked = HashSet<Int>()
        var n = 0
        var mark = false
        for (c in source) if (c == '+') mark = true else if (c in VOWELS) {
            if (mark) marked += n
            n++
            mark = false
        }
        n = 0
        return buildString {
            for (c in target) {
                if (c in VOWELS && n++ in marked) append('+')
                append(c)
            }
        }
    }

    private fun spell(word: String): List<Sound> {
        val letters = word.replace("+", "")
        var stressed = HashSet<Int>()
        var n = 0
        for (c in word) if (c == '+') stressed.add(n) else n++
        if (stressed.isEmpty()) stressed = letters.indices.filterTo(HashSet()) { letters[it] == 'ё' }
        val out = ArrayList<Sound>()
        for ((i, c) in letters.withIndex()) {
            val before = letters.getOrElse(i - 1) { NONE }
            val phone = consonant[c]
            if (phone != null) {
                out += Sound(if (phone in HAS_SOFT && letters.getOrElse(i + 1) { NONE } in SOFTENING) phone + "ʲ" else phone, c)
                continue
            }
            var quality = vowel[c] ?: continue
            val context = if (before in consonant) {
                if (before in HUSHING) {
                    if (c == 'и') quality = "ɨ"
                    if (c == 'э') "hard" else "hush"
                } else if (out.last().phone in SOFT) "soft" else "hard"
            } else if (c in IOTATED || (before == 'ь' || before == 'ъ') && (c == 'и' || c == 'о')) {
                out += Sound("j")
                "soft"
            } else ""
            out += Sound(quality, c, context, i in stressed, c == 'ё' && i !in stressed)
        }
        out.lastOrNull { it.vowel }?.last = true
        out.firstOrNull()?.initial = true
        out.lastOrNull()?.final = true
        return out
    }

    private fun sounds(parts: List<Part>): List<Sound> {
        val all = ArrayList<Sound>()
        parts.forEachIndexed { n, p ->
            val text = respell(p.text)
            val s = spell(text)
            val full = p.key in NONREDUCING && !p.hyphen
            val loan = hardE.containsMatchIn(text)
            for (x in s) {
                x.unit = n
                x.loan = loan
                x.full = x.full || full && x.phone == "o"
            }
            val first = s.firstOrNull()
            if (first != null && first.vowel && all.isNotEmpty() && !all.last().vowel && all.last().phone !in SOFT) {
                first.context = "hard"
                if (first.phone == "i") first.phone = "ɨ"
            }
            all += s
        }
        return all
    }

    private fun velar(s: List<Sound>) {
        for (i in 0 until s.size - 1) {
            if ((s[i].phone == "ɡ" || s[i].phone == "ɡʲ") && s[i + 1].phone in setOf("k", "kʲ", "tɕ") && s[i].unit == s[i + 1].unit) {
                s[i].phone = if (s[i].phone == "ɡ") "x" else "xʲ"
            }
        }
    }

    private fun voicing(s: List<Sound>) {
        var state = 1 // 1 voiceless (also the end of a word), 2 voiced, 0 no change
        for (x in s.asReversed()) {
            if (x.phone !in VOICELESS && x.phone !in voiceless) { state = 0; continue }
            if (state == 1) x.phone = voiceless[x.phone] ?: x.phone
            if (state == 2) x.phone = voiced[x.phone] ?: x.phone
            if (x.letter != 'в') state = if (x.phone in VOICELESS) 1 else 2
        }
    }

    private fun soften(s: List<Sound>) {
        for (i in s.size - 2 downTo 0) {
            val a = s[i]
            val b = s[i + 1]
            if (a.phone !in HAS_SOFT) continue
            if (b.phone == a.phone + "ʲ" || a.unit == b.unit && (
                    a.phone == "n" && (b.phone == "tɕ" || b.phone == "ɕ") ||
                        (a.phone == "s" || a.phone == "z") && b.phone in setOf("tʲ", "dʲ", "nʲ") && !a.initial && !a.loan
                    )
            ) a.phone += "ʲ"
        }
    }

    /** Double consonants and groups like "сч" become one sound inside a word. */
    private fun merge(s: List<Sound>): List<Sound> {
        val out = ArrayList<Sound>()
        for (x in s) {
            val last = out.lastOrNull()
            if (last == null || last.vowel || x.vowel) { out += x; continue }
            val p = last.phone
            val hiss = p == "s" || p == "sʲ"
            val buzz = p == "z" || p == "zʲ"
            if (last.unit == x.unit) {
                if (x.phone == p) continue
                if ((hiss || p == "ʂ") && (x.phone == "tɕ" || x.phone == "ɕ") || hiss && x.phone == "ʂ" || buzz && x.phone == "ʐ" ||
                    p in setOf("t", "tʲ", "d", "dʲ") && (x.phone == "ts" || x.phone == "tɕ")
                ) last.phone = if (x.phone == "tɕ" && (hiss || p == "ʂ")) "ɕ" else x.phone
                else out += x
            } else {
                if (hiss && x.phone == "ʂ" || buzz && x.phone == "ʐ" || (hiss || p == "ʂ") && x.phone == "ɕ") last.phone = x.phone
                else if ((hiss || p == "ʂ") && x.phone == "tɕ") last.phone = "ɕ"
                out += x
            }
        }
        return out
    }

    private fun reduce(s: List<Sound>) {
        val vowels = s.indices.filter { s[it].vowel }
        val stress = vowels.firstOrNull { s[it].stressed } ?: return
        vowels.forEachIndexed { k, i ->
            val x = s[i]
            if (x.stressed || x.full) return@forEachIndexed
            val after = i > stress
            val justBefore = !after && vowels.getOrNull(k + 1) == stress
            val finalJe = i + 2 < s.size && s[i + 1].phone == "j" && s[i + 2].let { it.final && it.letter == 'е' && it.unit == x.unit }
            x.phone = reduced(x, after, justBefore, s.getOrNull(i + 1)?.phone in SOFT, finalJe)
        }
    }

    private fun reduced(x: Sound, after: Boolean, justBefore: Boolean, beforeSoft: Boolean, finalJe: Boolean): String {
        val q = x.phone
        val c = x.context
        return when {
            q == "u" || q == "i" || q == "ɨ" -> q
            q == "e" && after && (x.final && c == "hush" || finalJe && (c == "soft" || c == "hush")) -> "ə"
            c == "soft" -> if (q == "a" && after && x.last && !beforeSoft) "ə" else "i"
            q == "e" -> if (c == "" || c == "hard") "e" else "ɨ"
            justBefore || !after && c == "" -> "ɐ"
            else -> "ə"
        }
    }
}
