// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Text side of the German TinyVoca voices Kartoffel-TinyVoca by Sebastian Bodza (CC BY 4.0), ported from
// their version of dizione by Muhammed Nazeem (Apache License 2.0). Words: German Wiktionary and
// WikiPron (CC BY-SA 4.0). What [plain] switches off is not part of the original.
package com.nikakvo.calliope.text

import java.nio.ByteBuffer

/**
 * German: a word is looked up in the tables written by hand, then in the dictionary, then put together
 * from known words, then guessed by a small model. [plain]: exactly as the maker of the voice does it.
 */
internal class TinyGerman(data: TinyData, private val plain: Boolean = false) : TinyFrontend(SYMBOLS) {
    private class Weak(val form: List<Phone>, val final: List<Phone>?)

    private val tables: Map<String, List<List<String>>> = LinkedHashMap<String, MutableList<List<String>>>().also { t ->
        var rows = ArrayList<List<String>>() as MutableList<List<String>>
        for (line in String(data.asset("de/tables.txt"), Charsets.UTF_8).split('\n')) {
            if (line.startsWith("# ")) { rows = ArrayList(); t[line.substring(2)] = rows } else if (line.isNotEmpty()) rows += line.split('\t')
        }
    }
    private val lexicon = GermanLexicon(data.asset("de/lexicon.bin"))
    private val model = TinyGuesser(data.asset("de/g2p.bin"), tables.getValue("g2p"), 140, 2)
    private val letters = tables.getValue("letters").associate { it[0][0] to phones(it[1]) }
    private val functions = tables.getValue("function_words").associate { r -> r[0] to Weak(phones(r[2]), r.getOrNull(3)?.let(::phones)) }
    private val exceptions = tables.getValue("exceptions").associate { it[0].lowercase() to phones(it[1]) } + if (plain) emptyMap() else CORRECTED

    /** "Weg" and "weg": the noun, when it does not begin the clause. */
    private val nouns = tables.getValue("case").associate { it[0] to phones(it[1]) }
    internal val normalizer = GermanNormalizer(tables, ::isWord, plain)
    private val cache = object : LinkedHashMap<String, List<Phone>>(256, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<Phone>>) = size > 2000
    }

    // ---- one word ----

    private fun has(w: String) = w in exceptions || lexicon.has(w)
    private fun isWord(w: String) = has(w) || w in functions
    private fun known(w: String): List<Phone>? = exceptions[w] ?: lexicon.find(w)

    /** Only the first main stress stays one. */
    private fun settle(p: List<Phone>): List<Phone> {
        var seen = false
        return p.map { x ->
            val s = if (!vowel(x)) 0 else if (x.stress == 1 && seen) 2 else x.stress
            seen = seen || s == 1
            if (s == x.stress) x else x.copy(stress = s)
        }
    }

    private fun spell(w: String) = settle(w.lowercase().flatMap { letters[it].orEmpty() })

    internal fun word(w: String): List<Phone> = cache[w] ?: run {
        val base = known(w) ?: (if (plain) null else number(w)) ?: derive(w) ?: if (w.endsWith("'s") && w.length > 2) (known(w.dropLast(2)) ?: derive(w.dropLast(2)))?.plus(Phone("s", 0)) else null
        settle((base ?: guess(w)).ifEmpty { spell(w) })
    }.also { cache[w] = it }

    private fun guess(w: String): List<Phone> = phones(model.predict(model.spellable(w)))

    /** "zweitausend|dreihundert|fünf": cut where the number has its parts, any other cut can be a wrong one. */
    private fun number(w: String): List<Phone>? {
        if (!NUMBER.matches(w)) return null
        val parts = w.replace("tausend", "tausend ").replace("hundert", "hundert ").trim().split(' ')
        if (parts.size < 2) return null
        return parts.map { known(it) ?: split(it, 0)?.invoke() ?: return null }.reduce { a, b -> join(a, demote(b)) }
    }

    private fun derive(w: String): List<Phone>? {
        if (w.length < 4) return null
        if (w.length >= 7) split(w, 0)?.let { return it() }
        for ((suffix, sounds) in SUFFIXES) {
            if (w.length <= suffix.length + 2 || !w.endsWith(suffix)) continue
            val stem = w.dropLast(suffix.length)
            var base = known(stem)
            if (base == null && suffix.length <= 2 && suffix in BARE) continue
            if (base == null && !stem.endsWith("e")) base = known(stem + "e")?.let { if (it.last().name == "ə") it.dropLast(1) else it }
            if (base == null) continue
            if (vowel(sounds[0]) && base.isNotEmpty()) {
                // Tag -> Tage: the last sound gets its voice back
                val voiced = when (base.last().name) {
                    "p" -> if (stem.endsWith("b")) "b" else null
                    "t" -> if (stem.endsWith("d")) "d" else null
                    "k" -> if (stem.endsWith("g")) "ɡ" else null
                    "s" -> if (stem.endsWith("s") && !stem.endsWith("ss")) "z" else null
                    else -> null
                }
                if (voiced != null) base = base.dropLast(1) + Phone(voiced, 0)
            }
            return join(base, sounds)
        }
        return if (w.length >= 6) split(w, 0)?.invoke() else null
    }

    /** Two or more known words with their linking letters; the sounds are only fetched for the best cut. */
    private fun split(w: String, depth: Int): (() -> List<Phone>)? {
        if (depth > 2 || w.length < 6) return null
        var best: (() -> List<Phone>)? = null
        var bestScore = -1
        for (cut in 3 until w.length - 2) {
            val left = w.substring(0, cut)
            if (!has(left)) continue
            for ((link, sounds) in LINKS) {
                if (!w.startsWith(link, cut)) continue
                val head = w.substring(cut + link.length)
                if (head.length < 3) continue
                val right = if (has(head)) ({ known(head)!! }) else if (depth < 1 && head.length >= 7) split(head, depth + 1) else null
                if (right == null) continue
                // No linking letters first, then parts of like length, then a long second part
                val score = (if (link.isEmpty()) 1 shl 24 else 0) + (minOf(left.length, head.length).coerceAtMost(4095) shl 12) + head.length.coerceAtMost(4095)
                if (score <= bestScore) continue
                bestScore = score
                best = { join(if (sounds.isEmpty()) primary(known(left)!!) else join(primary(known(left)!!), sounds), demote(right())) }
            }
        }
        return best
    }

    private fun demote(p: List<Phone>) = p.map { if (it.stress == 1) it.copy(stress = 2) else it }

    private fun primary(p: List<Phone>): List<Phone> {
        if (p.any { it.stress == 1 }) return p
        val at = p.indexOfFirst { vowel(it) && it.name != "ə" && it.name != "ɐ" }
        return p.mapIndexed { i, x -> if (i == at) x.copy(stress = 1) else x }
    }

    /** Two equal consonants at the seam are one. */
    private fun join(a: List<Phone>, b: List<Phone>) =
        if (a.isNotEmpty() && b.isNotEmpty() && a.last().name == b[0].name && !vowel(a.last())) a.dropLast(1) + b else a + b

    // ---- a clause ----

    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        for (clause in normalizer.clauses(text)) {
            if (clause.mark != null) {
                if (out.size == 0 || out.name(out.size - 1) != clause.mark) out.add(clause.mark)
                continue
            }
            val units = ArrayList<Pair<List<Phone>, List<Phone>?>>() // and the form at the end of the clause
            for ((i, w) in clause.words.withIndex()) {
                val low = w.text.lowercase()
                val weak = functions[low]
                val noun = nouns[w.text]
                if (w.spell && low !in exceptions) spell(low).let { if (it.isNotEmpty()) units += it to null }
                else if (i > 0 && noun != null) units += settle(noun) to null
                else if (low in exceptions || weak == null) word(low).let { if (it.isNotEmpty()) units += it to null }
                else units += weak.form to weak.final
            }
            for ((i, u) in units.withIndex()) {
                if (out.lastIsSound()) out.add(SP)
                for (p in (if (i == units.lastIndex) u.second else null) ?: u.first) out.add(p.name, p.stress)
            }
        }
        return out
    }

    companion object {
        private val CONSONANTS = "p b t d k ɡ f v s z ʃ ʒ ç x h pf ts tʃ dʒ m n ŋ l ʁ j w".split(' ')
        private val VOWELS = ("a ɛ ɪ ɔ ʊ ʏ œ aː eː ɛː iː oː uː yː øː e i o u y ø ə ɐ aɪ aʊ ɔɪ ɑ\u0303 ɛ\u0303 ɔ\u0303 œ\u0303").split(' ')
        private val VOWEL_SET = VOWELS.toSet()
        private val SYMBOLS = TinySymbols("<pad> <bos> <eos> <sp> <unk> , . ? ! ; : \" ' ( ) — … " + (CONSONANTS + VOWELS).joinToString(" "), VOWELS.joinToString(" "), "", "")

        /** In the order of the codes in lexicon.bin. */
        internal val SOUNDS = CONSONANTS.map { Phone(it, 0) } + VOWELS.flatMap { v -> (0..2).map { Phone(v, it) } }

        private fun vowel(p: Phone) = p.name in VOWEL_SET
        private fun phones(text: String) = phones(text.split(' ').filter { it.isNotEmpty() })
        private fun phones(units: List<String>) = units.map { u ->
            val stress = if (u[0] == 'ˈ') 1 else if (u[0] == 'ˌ') 2 else 0
            Phone(if (stress > 0) u.substring(1) else u, stress)
        }

        /** Entries of the dictionary that are another word ("tausende") or a dialect. */
        private val CORRECTED = mapOf(
            "tausend" to phones("t ˈaʊ z ə n t"), "fünfundneunzig" to phones("f ˌʏ n f ʊ n t n ˈɔɪ n ts ɪ k"),
        )
        private const val SMALL = "(?:ein|zwei|drei|vier|fünf|sechs|sieben|acht|neun)"
        private const val BELOW = "(?:(?:${SMALL}und)?(?:zwan|drei|vier|fünf|sech|sieb|acht|neun)(?:zig|ßig)|zehn|elf|zwölf|(?:drei|vier|fünf|sech|sieb|acht|neun)zehn|eins?|eine|${SMALL})"
        private val NUMBER = Regex("(?:(?:${SMALL}hundert)?$BELOW?tausend)?(?:${BELOW}hundert)?(?:$BELOW)?(?:t|st)?(?:e[nrsm]?)?")

        private val BARE = setOf("s", "n", "t", "st")

        /** Endings in the order the original tries them. */
        private val SUFFIXES = ("schaften=ʃ a f t ə n;schaft=ʃ a f t;keiten=k aɪ t ə n;heiten=h aɪ t ə n;ungen=ʊ ŋ ə n;innen=ɪ n ə n;liche=l ɪ ç ə;lichen=l ɪ ç ə n;licher=l ɪ ç ɐ;" +
            "liches=l ɪ ç ə s;lichem=l ɪ ç ə m;ische=ɪ ʃ ə;ischen=ɪ ʃ ə n;ischer=ɪ ʃ ɐ;isches=ɪ ʃ ə s;keit=k aɪ t;heit=h aɪ t;lich=l ɪ ç;isch=ɪ ʃ;chen=ç ə n;lein=l aɪ n;" +
            "bare=b aː ʁ ə;baren=b aː ʁ ə n;bar=b aː ɐ;ung=ʊ ŋ;ige=ɪ ɡ ə;igen=ɪ ɡ ə n;iger=ɪ ɡ ɐ;iges=ɪ ɡ ə s;ig=ɪ ç;in=ɪ n;ern=ɐ n;en=ə n;er=ɐ;es=ə s;em=ə m;te=t ə;" +
            "ten=t ə n;st=s t;e=ə;n=n;s=s;t=t").split(';').map { it.substringBefore('=') to phones(it.substringAfter('=')) }

        /** Letters between the parts of a compound. */
        private val LINKS = "=;s=s;es=ə s;n=n;en=ə n;er=ɐ;e=ə".split(';').map { it.substringBefore('=') to phones(it.substringAfter('=')) }
    }
}

/**
 * 700 000 words with their sounds as an automaton (made by de_tables.py, which describes the format).
 * An arc is a letter and what it sounds like there, so one letter can have several.
 */
internal class GermanLexicon(bytes: ByteArray) {
    private val data = ByteBuffer.wrap(bytes)
    private val root = data.getInt(4)
    private val letters: CharArray
    private val sounds: Array<List<Phone>>
    private val arcs: Int

    init {
        val count = data.getShort(8).toInt()
        var at = 10
        letters = CharArray(count)
        sounds = Array(count) { i ->
            letters[i] = LETTERS.getOrElse(bytes[at].toInt() and 255) { '\u0000' }
            val n = bytes[at + 1].toInt()
            List(n) { TinyGerman.SOUNDS[bytes[at + 2 + it].toInt()] }.also { at += 2 + n }
        }
        arcs = at
    }

    fun has(word: String) = word.isNotEmpty() && walk(root, word, 0, null)

    fun find(word: String): List<Phone>? {
        val path = IntArray(word.length)
        return if (word.isNotEmpty() && walk(root, word, 0, path)) path.flatMap { sounds[it] } else null
    }

    private fun walk(node: Int, word: String, at: Int, path: IntArray?): Boolean {
        val c = if (at < word.length) word[at] else '\u0000'
        var arc = node
        while (true) {
            val a = data.getInt(arcs + 4 * arc)
            val label = a ushr 22
            if (at == word.length) {
                if (label == 0) return true
            } else if (label != 0 && letters[label] == c) {
                path?.set(at, label)
                if (walk(a and 0x1FFFFF, word, at + 1, path)) return true
            }
            if (a and (1 shl 21) != 0) return false
            arc++
        }
    }

    private companion object {
        const val LETTERS = "abcdefghijklmnopqrstuvwxyzäöüß'"
    }
}
