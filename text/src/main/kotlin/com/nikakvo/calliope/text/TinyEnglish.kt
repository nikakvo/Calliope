// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Text side of the English TinyVoca voice, ported from dizione by Muhammed Nazeem,
// https://github.com/n4ze3m/dizione (Apache License 2.0). Word list: CMUdict (BSD License);
// words spelled alike: trained on the Wikipedia Homograph Data by Google (Apache License 2.0).
package com.nikakvo.calliope.text

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer.Form
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.math.tanh
import java.text.Normalizer as Unicode

/**
 * English: a word is looked up in the tables written by hand, then in the dictionary, then built
 * from a shorter word, then guessed by a small model. Then the words of a clause act on each other.
 */
internal class TinyEnglish(data: TinyData) : TinyFrontend(SYMBOLS) {
    private class Unit(val word: String, var phones: List<Phone>, val kind: String, val final: List<Phone>?, val attach: Boolean)
    private class Form(val kind: String, val forms: List<List<Phone>>, val final: List<Phone>?)

    /** A pronunciation of a table: sounds of the voice, or symbols of CMUdict that still need the rules. */
    private class Entry(val phones: List<Phone>?, val symbols: List<String>)

    private val tables: Map<String, List<List<String>>> = LinkedHashMap<String, MutableList<List<String>>>().also { t ->
        var rows = ArrayList<List<String>>() as MutableList<List<String>>
        for (line in String(data.asset("en/tables.txt"), Charsets.UTF_8).split('\n')) {
            if (line.startsWith("# ")) { rows = ArrayList(); t[line.substring(2)] = rows } else if (line.isNotEmpty()) rows += line.split('\t')
        }
    }
    private val lexicon = EnglishLexicon(data.asset("en/lexicon.bin"))
    private val aligner = EnglishAligner(tables.getValue("align"))
    private val model = TinyGuesser(data.asset("en/g2p.bin"), tables.getValue("g2p"), 127)
    internal val homographs = EnglishHomographs(tables)
    private val letters = tables.getValue("letters").associate { it[0][0] to Phone.parse(it[1]) }
    private val functions = tables.getValue("function_words").associate { it[0] to form(it) }
    private val phrases = tables.getValue("phrases").associate { it[0].split(' ') to form(it) }
    private val phraseStarts = phrases.keys.map { it[0] }.toSet()
    private val phraseLength = phrases.keys.maxOf { it.size }
    private val exceptions = tables.getValue("exceptions").filter { ' ' !in it[0] }.associate { it[0].lowercase() to entry(it[1]) }

    /** Names of several words with their own rhythm. */
    private val names = tables.getValue("exceptions").filter { ' ' in it[0] }.associate { it[0].lowercase().split(' ') to it[1].split('|').map(::entry) }
    internal val normalizer = EnglishNormalizer(tables, ::isWord)
    private val cache = object : LinkedHashMap<String, List<Phone>>(256, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<Phone>>) = size > 2000
    }

    private fun form(row: List<String>) = Form(row[1], row[2].split('|').map { Phone.parse(it) }, row.getOrNull(3)?.let { Phone.parse(it) })

    private fun entry(text: String): Entry {
        val symbols = text.split(' ').filter { it.isNotEmpty() }
        return if (EnglishSounds.isArpabet(symbols)) Entry(null, symbols) else Entry(Phone.parse(text), symbols)
    }

    private fun phones(word: String, e: Entry) = e.phones ?: EnglishSounds.convert(word, e.symbols, aligner.align(word, e.symbols))

    // ---- one word ----

    private fun isWord(w: String) = w in functions || w in exceptions || lexicon.has(w)

    private fun known(w: String): List<Phone>? = exceptions[w]?.let { phones(w, it) } ?: lexicon.find(w)

    /** A word that may be half of a compound: the dictionary is full of surnames, those have no regular endings. */
    private fun ordinary(w: String) = if (w.length < 3 || listOf("s", "es", "ed", "ing").none { lexicon.has(w + it) }) null else known(w)

    private fun guess(w: String): List<Phone> {
        val spelling = model.spellable(w)
        val symbols = model.predict(spelling)
        // An r with no vowel beside it is a syllable
        for (k in symbols.indices) if (symbols[k] == "R" && listOfNotNull(symbols.getOrNull(k - 1), symbols.getOrNull(k + 1)).none { it.last() in "012" }) symbols[k] = "ER0"
        if (symbols.none { it.last() in "012" }) return spell(w)
        return promote(EnglishSounds.convert(spelling, symbols, aligner.align(spelling, symbols)))
    }

    /** Letter by letter: the last one carries the main stress. */
    private fun spell(w: String): List<Phone> {
        val possessive = w.lowercase().endsWith("'s")
        val all = (if (possessive) w.dropLast(2) else w).lowercase().mapNotNull { letters[it] }
        val out = all.flatMapIndexed { i, name -> name.map { if (it.stress != 0 && i < all.lastIndex) it.copy(stress = 2) else it } }
        return if (possessive && out.isNotEmpty()) EnglishWords.plural(out) else out
    }

    /** "Kayleigh" is said like "Kayley"; "coronavirus" is its first part and "virus". */
    private fun fromParts(w: String): List<Phone>? {
        if (w.endsWith("'s") && w.length > 3) return fromParts(w.dropLast(2))?.let { EnglishWords.plural(it) }
        if (LEIGH.containsMatchIn(w)) return word(LEIGH.replace(w, "ley"))
        for (tail in listOf("viruses", "virus")) {
            if (!w.endsWith(tail) || w.length - tail.length <= 2) continue
            val second = known(tail) ?: continue
            return promote(EnglishSounds.settle(EnglishWords.compound(word(w.dropLast(tail.length)), second)))
        }
        return null
    }

    internal fun word(w: String): List<Phone> = cache[w] ?: run {
        known(w) ?: EnglishWords.derive(w, ::known, ::ordinary)?.let { EnglishSounds.settle(it) } ?: fromParts(w)
            ?: if (w.endsWith("'s") && w.length > 3) guess(w.dropLast(2)).let { if (it.isEmpty()) it else EnglishWords.plural(it) } else guess(w)
    }.also { cache[w] = it }

    // ---- a clause ----

    private fun units(words: List<EnglishToken>, places: List<Int>, written: List<String>): List<Unit> {
        val out = ArrayList<Unit>()
        var i = 0
        while (i < words.size) {
            val t = words[i]
            if (t.phones != null || t.spell) {
                out += Unit(t.text, t.phones ?: spell(t.text), "p", null, t.attach)
                i++
                continue
            }
            val name = longest(words, i, 6) { it in names }
            if (name != null) {
                name.zip(names.getValue(name)).forEachIndexed { k, (w, e) -> out += Unit(w, phones(w, e), "p", null, t.attach && k == 0) }
                i += name.size
                continue
            }
            val phrase = if (t.text in phraseStarts) longest(words, i, phraseLength) { it in phrases } else null
            if (phrase != null) {
                val f = phrases.getValue(phrase)
                if (f.forms.size == 1) out += Unit(phrase.joinToString(" "), f.forms[0], f.kind, f.final, t.attach)
                else phrase.zip(f.forms).forEachIndexed { k, (w, p) -> out += Unit(w, p, f.kind, null, t.attach && k == 0) }
                i += phrase.size
                continue
            }
            val f = functions[t.text]
            out += if (homographs.covers(t.text) && t.text !in exceptions) {
                val (p, ending) = homographs.pronounce(t.text, written, places[i], t.attach)
                Unit(t.text, if (ending) EnglishWords.plural(p) else p, "c", null, t.attach)
            } else if (f != null) Unit(t.text, f.forms[0], f.kind, f.final, t.attach)
            else Unit(t.text, word(t.text), "c", null, t.attach)
            i++
        }
        return out
    }

    /** The longest run of two or more words from [from] on that a table has. */
    private fun longest(words: List<EnglishToken>, from: Int, max: Int, has: (List<String>) -> Boolean): List<String>? {
        for (size in minOf(max, words.size - from) downTo 2) {
            val span = words.subList(from, from + size)
            if (span.drop(1).any { it.attach || it.phones != null || it.spell }) continue
            span.map { it.text }.takeIf(has)?.let { return it }
        }
        return null
    }

    /** Main stress on the marked vowel, else on the first one. */
    private fun promote(p: List<Phone>): List<Phone> {
        if (p.any { it.stress == 1 }) return p
        val at = p.indexOfLast { it.stress == 2 }.takeIf { it >= 0 } ?: p.indexOfFirst { it.isVowel }
        return p.mapIndexed { i, x -> if (i == at) x.copy(stress = 1) else x }
    }

    /** Function words lose their stress or keep half of it, unless they close the clause. */
    private fun stressClause(units: List<Unit>) {
        var follows = false // a word with a main stress comes later
        for (i in units.indices.reversed()) {
            val u = units[i]
            val weak = { u.phones.map { it.copy(stress = 0) } }
            val strong = { u.final ?: promote(u.phones) }
            u.phones = when (u.kind) {
                "u" -> weak()
                "uf" -> if (i == units.lastIndex) strong() else weak()
                "ur" -> if (follows) weak() else strong()
                "s" -> if (follows) u.phones else strong()
                "si" -> if (!follows) strong() else if (i == 0) u.phones else weak()
                "pf" -> if (i == units.lastIndex) strong() else u.phones
                else -> u.phones
            }
            follows = follows || u.phones.any { it.stress == 1 }
        }
        if (units.none { u -> u.phones.any { it.stress != 0 } }) units.lastOrNull { u -> u.phones.any { it.isVowel } }?.let { it.phones = promote(it.phones) }
    }

    /** The end of a word before a vowel: "the", "to", the r of "for all", the flap of "it is". */
    private fun joinClause(units: List<Unit>) {
        for ((u, next) in units.zipWithNext()) {
            if (u.phones.isEmpty() || next.phones.firstOrNull()?.isVowel != true) continue
            val last = u.phones.last()
            val word = u.word.substringAfterLast(' ')
            val split = SPLIT[last.name]
            u.phones = when {
                word == "the" && last.name == "ə" -> u.phones.dropLast(1) + Phone("ɪ", last.stress)
                word == "to" && last.name == "ə" -> u.phones.dropLast(1) + Phone("ʊ", last.stress)
                next.word.substringBefore(' ') in NO_LINK -> u.phones
                split != null -> u.phones.dropLast(1) + Phone(split, last.stress) + Phone("ɹ", 0)
                last.name == "ɚ" || last.name == "ɜː" || last.name == "aɪɚ" -> u.phones + Phone("ɹ", 0)
                last.name == "t" && (u.word == "it" || u.word == "at") && u.phones.size > 1 && u.phones[u.phones.size - 2].isVowel -> u.phones.dropLast(1) + Phone("ɾ", 0)
                else -> u.phones
            }
        }
    }

    override fun tokens(text: String): Tokens {
        val stream = normalizer.tokens(text)
        // The text as the homograph rules see it
        val written = stream.map { t -> t.mark?.toString() ?: t.raw.ifEmpty { t.text.ifEmpty { "x" } } }
        val out = Tokens(table)
        val words = ArrayList<EnglishToken>()
        val places = ArrayList<Int>()
        fun flush() {
            if (words.isEmpty()) return
            val units = units(words, places, written)
            stressClause(units)
            joinClause(units)
            var joined = false // the word before has sounds, so an attached one continues it
            for (u in units) {
                if (u.phones.isEmpty()) { joined = joined && u.attach; continue }
                if (out.lastIsSound() && !(u.attach && joined)) out.add(SP)
                for (p in u.phones) out.add(p.name, p.stress)
                joined = true
            }
            words.clear()
            places.clear()
        }
        for ((i, t) in stream.withIndex()) {
            if (t.mark == null) {
                words += t
                places += i
                continue
            }
            flush()
            if (out.size == 0 || out.name(out.size - 1) != t.mark.toString()) out.add(t.mark.toString())
        }
        flush()
        return out
    }

    private companion object {
        val SYMBOLS = TinySymbols(
            "<pad> <bos> <eos> <sp> <unk> , . ? ! ; : \" ' ( ) — … " + (EnglishSounds.CONSONANTS + EnglishSounds.VOWEL_LIST).joinToString(" "),
            EnglishSounds.VOWEL_LIST.joinToString(" "), "", "",
        )
        val LEIGH = Regex("(?<=[a-z]{2})leigh(?=s?$)")
        val SPLIT = mapOf("ɑːɹ" to "ɑː", "ɔːɹ" to "ɔː", "oːɹ" to "oː", "ɪɹ" to "ɪ", "ɛɹ" to "ɛ", "ʊɹ" to "ʊ")

        /** A slight break stands before these. */
        val NO_LINK = setOf("and", "or", "if")
    }
}

/** 125 000 words as sorted lines, searched in place: the word, then one byte (from 128 on) per sound. */
internal class EnglishLexicon(private val data: ByteArray) {
    fun has(word: String) = at(word) >= 0

    fun find(word: String): List<Phone>? = codes(word)?.map { SOUNDS[it] }

    /** The numbers of the sounds. */
    fun codes(word: String): List<Int>? {
        var i = at(word)
        if (i < 0) return null
        val out = ArrayList<Int>()
        while (data[i] < 0) out += data[i++] + 128
        return out
    }

    /** Where the sounds of [word] start, -1 when it is not in the list. */
    private fun at(word: String): Int {
        if (word.isEmpty() || word.any { it.code > 127 || it == '\n' }) return -1
        var low = 0
        var high = data.size
        while (low < high) {
            var start = (low + high) / 2
            while (start > low && data[start - 1] != NEW_LINE) start--
            var i = start
            var k = 0
            while (k < word.length && data[i] == word[k].code.toByte()) { i++; k++ }
            if (k == word.length && data[i] < 0) return i
            // The end of the listed word sorts before any letter
            val listed = if (data[i] < 0) -1 else data[i].toInt()
            if (k < word.length && listed < word[k].code) {
                while (data[i] != NEW_LINE) i++
                low = i + 1
            } else high = start
        }
        return -1
    }

    private companion object {
        const val NEW_LINE = '\n'.code.toByte()
        val SOUNDS = EnglishSounds.CONSONANTS.map { Phone(it, 0) } + EnglishSounds.VOWEL_LIST.flatMap { v -> (0..2).map { Phone(v, it) } }
    }
}

/** Which letters spell which sound: "thought" is th|ough|t. The rules need it to tell the "i" of "cabin" from the "a" of "sofa". */
internal class EnglishAligner(rows: List<List<String>>) {
    private val table: Map<String, Map<String, Double>> = rows.associate { r -> r[0] to r.drop(1).associate { it.substringBefore('=') to it.substringAfter('=').toDouble() } }

    fun align(word: String, symbols: List<String>): List<String>? {
        val n = word.length
        val count = symbols.size
        if (count == 0 || n > MAX * count) return null
        var previous = DoubleArray(n + 1) { NONE }.also { it[0] = 0.0 }
        val step = Array(count + 1) { IntArray(n + 1) }
        for (j in 1..count) {
            val known = table[EnglishSounds.base(symbols[j - 1])]
            val row = DoubleArray(n + 1) { NONE }
            for (i in 0..n) for (k in 0..minOf(MAX, i)) if (previous[i - k] > NONE) {
                val value = previous[i - k] + (known?.get(word.substring(i - k, i)) ?: (-14.0 - 2.0 * kotlin.math.abs(k - 1)))
                if (value > row[i]) {
                    row[i] = value
                    step[j][i] = k
                }
            }
            previous = row
        }
        if (previous[n] <= NONE) return null
        val out = arrayOfNulls<String>(count)
        var i = n
        for (j in count downTo 1) {
            out[j - 1] = word.substring(i - step[j][i], i)
            i -= step[j][i]
        }
        return out.map { it!! }
    }

    private companion object {
        const val MAX = 4
        const val NONE = -1e18
    }
}

/**
 * Letters -> sounds for unknown words: [convs] layers that look at the neighbours (German only), then two
 * layers of a small network that reads in both directions.
 */
internal class TinyGuesser(weights: ByteArray, table: List<List<String>>, private val size: Int, convs: Int = 0) {
    private val letters = table[0][0]
    private val symbols = table[1][0].split(' ')
    private val buffer = ByteBuffer.wrap(weights).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
    private fun take(n: Int) = FloatArray(n).also { buffer.get(it) }

    private inner class Layer(val inputs: Int) {
        val wi = take(3 * size * inputs)
        val wh = take(3 * size * size)
        val bi = take(3 * size)
        val bh = take(3 * size)

        fun run(x: Array<FloatArray>, out: Array<FloatArray>, at: Int, reverse: Boolean) {
            val state = FloatArray(size)
            val a = FloatArray(3 * size)
            val b = FloatArray(3 * size)
            for (t in if (reverse) x.indices.reversed() else x.indices) {
                multiply(wi, x[t], bi, a)
                multiply(wh, state, bh, b)
                for (i in 0 until size) {
                    val reset = sigmoid(a[i] + b[i])
                    val update = sigmoid(a[size + i] + b[size + i])
                    state[i] = (1f - update) * tanh(a[2 * size + i] + reset * b[2 * size + i]) + update * state[i]
                }
                state.copyInto(out[t], at)
            }
        }
    }

    /** x + relu(conv(norm(x))), three frames wide. */
    private inner class Conv {
        val scale = take(WIDTH)
        val shift = take(WIDTH)
        val w = take(WIDTH * WIDTH * 3)
        val bias = take(WIDTH)

        fun run(x: Array<FloatArray>): Array<FloatArray> {
            val normed = Array(x.size) { t ->
                val mean = x[t].average().toFloat()
                var v = 0f
                for (e in x[t]) v += (e - mean) * (e - mean)
                val d = sqrt(v / WIDTH + 1e-5f)
                FloatArray(WIDTH) { (x[t][it] - mean) / d * scale[it] + shift[it] }
            }
            return Array(x.size) { t ->
                FloatArray(WIDTH) { o ->
                    var s = bias[o]
                    for (k in 0..2) {
                        val frame = normed.getOrNull(t + k - 1) ?: continue
                        for (i in 0 until WIDTH) s += w[(o * WIDTH + i) * 3 + k] * frame[i]
                    }
                    x[t][o] + maxOf(s, 0f)
                }
            }
        }
    }

    private val embed = take((letters.length + 1) * WIDTH)
    private val slot = take(2 * WIDTH)
    private val conv = List(convs) { Conv() }
    private val layers = listOf(WIDTH, WIDTH, 2 * size, 2 * size).map { Layer(it) }
    private val out = take((symbols.size + 1) * 2 * size)
    private val outBias = take(symbols.size + 1)

    init { require(!buffer.hasRemaining()) { "g2p.bin" } }

    /** The word in the letters the model knows, without accents it does not know. */
    fun spellable(word: String) = Unicode.normalize(word.lowercase(), Form.NFC)
        .flatMap { c -> if (c in letters) listOf(c) else Unicode.normalize(c.toString(), Form.NFKD).filter { it in letters }.toList() }.joinToString("").trim('\'')

    fun predict(word: String): MutableList<String> {
        val result = ArrayList<String>()
        if (word.isEmpty()) return result
        // Every letter has two places, so that it can become two sounds
        var x = Array(word.length * 2) { t ->
            val e = (letters.indexOf(word[t / 2]) + 1) * WIDTH
            FloatArray(WIDTH) { embed[e + it] + slot[t % 2 * WIDTH + it] }
        }
        for (c in conv) x = c.run(x)
        for (l in 0..1) {
            val y = Array(x.size) { FloatArray(2 * size) }
            layers[2 * l].run(x, y, 0, false)
            layers[2 * l + 1].run(x, y, size, true)
            x = y
        }
        val scores = FloatArray(symbols.size + 1)
        var previous = 0
        for (frame in x) {
            multiply(out, frame, outBias, scores)
            var best = 0
            for (i in scores.indices) if (scores[i] > scores[best]) best = i
            if (best != previous && best != 0) result += symbols[best - 1]
            previous = best
        }
        return result
    }

    private companion object {
        const val WIDTH = 64
        fun sigmoid(x: Float) = 1f / (1f + exp(-x))

        fun multiply(w: FloatArray, x: FloatArray, bias: FloatArray, y: FloatArray) {
            var p = 0
            for (i in y.indices) {
                var s = bias[i]
                for (v in x) s += w[p++] * v
                y[i] = s
            }
        }
    }
}

/** Words spelled alike: "I read it" / "to read". Rules written by hand, then the weights of a small classifier on the words around. */
internal class EnglishHomographs(tables: Map<String, List<List<String>>>) {
    private class Sense(val id: String, val role: String, val phones: List<Phone>)
    private class Weights(val bias: Double) { val of = HashMap<String, Double>() }
    private class Entry(val shared: Boolean) { val senses = ArrayList<Sense>(); val weights = ArrayList<Weights>() }
    private class Condition(val name: String, val words: Set<String>)

    private val words = HashMap<String, Entry>()
    private val pooled: Weights
    private val plurals = tables.getValue("homographs_plural").map { it[0] }.toSet()
    private val rules = HashMap<String, MutableList<Pair<String, List<Condition>>>>()

    init {
        val shared = tables.getValue("homographs_shared")
        pooled = Weights(shared[0][0].toDouble())
        for (r in shared.drop(1)) pooled.of[r[0]] = r[1].toDouble()
        lateinit var e: Entry
        for (r in tables.getValue("homographs")) when {
            r.size == 3 && r[0] == "word" -> e = Entry(r[2] == "nv").also { words[r[1]] = it }
            r.size == 4 -> e.senses += Sense(r[1], r[2], Phone.parse(r[3]))
            r[0] == "bias" -> e.weights += Weights(r[1].toDouble())
            else -> e.weights.last().of[r[0]] = r[1].toDouble()
        }
        for (r in tables.getValue("homograph_rules")) rules.getOrPut(r[0]) { ArrayList() } += r[1] to r[2].split(';').map { c ->
            Condition(c.substringBefore(':').trim(), c.substringAfter(':', "").split(' ').filter { it.isNotEmpty() }.toSet())
        }
    }

    fun covers(word: String) = word in words || word.endsWith("s") && word.dropLast(1) in plurals

    /** The sounds, and whether they still need the ending -s. */
    fun pronounce(word: String, tokens: List<String>, index: Int, joined: Boolean): Pair<List<Phone>, Boolean> {
        words[word]?.let { return choose(word, it, tokens, index, joined).phones to false }
        val base = word.dropLast(1)
        val e = words.getValue(base)
        // "separates" can only be the verb
        if (e.senses.firstOrNull { it.role == "n" }?.id == "adj") return e.senses.first { it.role == "v" }.phones to true
        return choose(base, e, tokens, index, joined).phones to true
    }

    private fun choose(word: String, e: Entry, all: List<String>, index: Int, joined: Boolean): Sense {
        var start = index
        while (start > 0 && all[start - 1] !in SENTENCE_END) start--
        var end = index
        while (end < all.size && all[end] !in SENTENCE_END) end++
        val tokens = all.subList(start, minOf(end + 1, all.size))
        val at = index - start
        for ((sense, conditions) in rules[word].orEmpty()) if (conditions.all { holds(it, tokens, at, joined) }) return e.senses.first { it.id == sense }
        val names = features(tokens, at)
        if (e.shared) {
            val verb = pooled.bias + names.filter { it[0] == 't' || it == "first" || it == "cap" }.sumOf { pooled.of[it] ?: 0.0 } +
                e.weights[0].bias + names.sumOf { e.weights[0].of[it] ?: 0.0 }
            return e.senses.firstOrNull { (it.role == "v") == (verb > 0) } ?: e.senses[0]
        }
        val scores = e.weights.map { w -> w.bias + names.sumOf { w.of[it] ?: 0.0 } }
        return e.senses[scores.indices.maxByOrNull { scores[it] }!!]
    }

    private fun holds(c: Condition, tokens: List<String>, i: Int, joined: Boolean) = when (c.name) {
        "first" -> i == 0
        "joined" -> joined && i > 0 && tokens[i - 1].lowercase() in c.words
        "aux" -> left(tokens, i, SKIP_AUX) in c.words
        "before" -> left(tokens, i, SKIP_BEFORE) in c.words
        "next" -> (tokens.getOrNull(i + 1)?.lowercase() ?: "</s>") in c.words
        else -> tokens.subList(maxOf(0, i - WINDOW), minOf(tokens.size, i + WINDOW + 1)).any { it.lowercase() in c.words }
    }

    /** The nearest word to the left that is not of a skipped class. */
    private fun left(tokens: List<String>, index: Int, skip: Set<String>): String {
        for (i in index - 1 downTo maxOf(index - 6, -1) + 1) {
            if (tag(tokens[i]) in skip) continue
            val l = tokens[i].lowercase()
            return if (l.endsWith("'ll")) "will" else if (l.endsWith("'ve")) "have" else l
        }
        return "<s>"
    }

    private fun features(tokens: List<String>, i: Int): List<String> {
        fun at(d: Int) = tokens.getOrNull(i + d) ?: if (d < 0) "<s>" else "</s>"
        val p2 = at(-2); val p1 = at(-1); val n1 = at(1); val n2 = at(2)
        val tp2 = tag(p2); val tp1 = tag(p1); val tn1 = tag(n1); val tn2 = tag(n2)
        val out = arrayListOf("tp1=$tp1", "tp2=$tp2", "tn1=$tn1", "tn2=$tn2", "tp2p1=$tp2+$tp1", "tp1n1=$tp1+$tn1", "tn1n2=$tn1+$tn2")
        if (i == 0) out += "first" else if (tokens[i][0].isUpperCase()) out += "cap"
        out += listOf("p1=" + p1.lowercase(), "p2=" + p2.lowercase(), "n1=" + n1.lowercase(), "n2=" + n2.lowercase())
        val target = tokens[i].lowercase()
        tokens.subList(maxOf(0, i - WINDOW), minOf(tokens.size, i + WINDOW + 1)).filter { it[0].isLetter() }.map { it.lowercase() }.toSet().filter { it != target }.mapTo(out) { "w=$it" }
        return out
    }

    private companion object {
        const val WINDOW = 6
        val SENTENCE_END = setOf(".", "?", "!")
        val TAGS: Map<String, String> = HashMap<String, String>().apply {
            for ((name, words) in listOf(
                "TO" to "to",
                "DET" to "the a an this that these those every each no some any another such what which whose",
                "POSS" to "my your his her its our their",
                "SUBJ" to "i you he she it we they who",
                "OBJ" to "me him us them",
                "MODAL" to "will would shall should can could may might must 'll 'd won't can't cannot couldn't shouldn't wouldn't let's please",
                "DO" to "do does did don't doesn't didn't",
                "BE" to "am is are was were be been being isn't aren't wasn't weren't i'm you're we're they're he's she's it's that's there's",
                "HAVE" to "have has had having haven't hasn't hadn't i've you've we've they've",
                "NEG" to "not never",
                "PREP" to "of in on at by for from with into onto over under about after before between through during without within against among around across behind beside near " +
                    "upon toward towards as than like",
                "CONJ" to "and or but nor so yet if because although though while when where unless until since whether",
                "ADV" to "very too quite rather more most less least also just only even still always often sometimes usually again now then here there soon already almost",
            )) for (w in words.split(' ')) put(w, name)
        }
        val SKIP_BEFORE = setOf("ADV", "NEG", "LY")
        val SKIP_AUX = SKIP_BEFORE + setOf("SUBJ", "OBJ", "DET", "POSS")

        /** Coarse class of a word from short lists and endings. */
        fun tag(token: String): String {
            if (token == "<s>" || token == "</s>") return token
            if (!token[0].isLetter()) return if (token[0].isDigit()) "NUM" else "PUNCT"
            val l = token.lowercase()
            TAGS[l]?.let { return it }
            for ((ending, name) in listOf("'s" to "POS", "ly" to "LY", "ing" to "ING", "ed" to "ED")) if (l.endsWith(ending) && l.length > ending.length + 1) return name
            if (l.endsWith("s") && !l.endsWith("ss") && l.length > 3) return "S"
            return if (token[0].isUpperCase()) "CAP" else "W"
        }
    }
}
