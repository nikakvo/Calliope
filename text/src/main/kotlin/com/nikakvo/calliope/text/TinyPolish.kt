// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Polish rules of the TinyVoca voice, ported from "wymowa" in https://github.com/adamo1139/mikolai-tts-tyci
// and https://github.com/damaon/slyszeglosy by Damian Trojnar (Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/** Letters to sounds by rules: digraphs, soft consonants, nasal vowels, voicing across words, stress. */
internal class TinyPolish : TinyFrontend(TinyTables.pl) {
    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        val words = ArrayList<String>()
        fun flush() {
            for (w in phrase(words)) {
                if (w.isEmpty()) continue
                if (out.lastIsSound()) out.add(SP)
                for ((s, level) in w) out.add(s, level)
            }
            words.clear()
        }
        for (m in token.findAll(PolishNormalizer.normalize(text))) {
            val t = m.value
            if (t !in MARKS) { words += t; continue }
            flush()
            if (out.size == 0 || out.name(out.size - 1) != t) out.add(t)
        }
        flush()
        return out
    }

    /** [origin]: 'w' or 'r' (rz) where the spelling decides about the voicing. */
    private class Segment(var phone: String, val origin: Char = ' ', var word: Int = 0, var stressed: Boolean = false)

    /** The words between two marks as sounds with their stress; "w" and "z" join the next word. */
    private fun phrase(words: List<String>): List<List<Pair<String, Int>>> {
        val groups = ArrayList<Pair<String, List<Segment>>>()
        var carry: List<Segment> = emptyList()
        for (word in words) {
            val key = fold(word)
            val plain = key.replace("|", "").replace("ˈ", "")
            if (plain.isEmpty()) continue
            val segments = spell(if (key == plain) respell(key) else key)
            if (key == "w" || key == "z") { carry = carry + segments; continue }
            groups += plain to carry + segments
            carry = emptyList()
        }
        if (carry.isNotEmpty()) groups += "w" to carry
        val ready = groups.mapIndexed { n, (key, segments) ->
            segments.forEach { it.word = n }
            key to nasals(segments)
        }
        voicing(ready.flatMap { it.second })
        return ready.map { (key, segments) -> stress(segments, key) }
    }

    /** Small Polish letters; others lose their marks (é -> e) or go. */
    private fun fold(word: String): String {
        val b = StringBuilder()
        for (c in word.lowercase()) {
            if (c in LETTERS || c == '|' || c == 'ˈ') b.append(c)
            else for (x in Unicode.normalize(c.toString(), Form.NFD)) if (x in LETTERS) b.append(x)
        }
        return b.toString()
    }

    private fun respell(word: String): String = PolishTables.words[word]
        ?: PolishTables.stems.firstOrNull { it.first in word }?.let { word.replaceFirst(it.first, it.second) } ?: word

    private fun spell(word: String): List<Segment> {
        val out = ArrayList<Segment>()
        var pending = false
        fun emit(phone: String, origin: Char = ' ') {
            val s = Segment(phone, origin)
            if (pending && phone in table.vowels) { s.stressed = true; pending = false }
            out += s
        }
        val before = StringBuilder() // letters of the word up to here
        for (part in word.split('|')) {
            // Letters, with the places where a stress mark stands before one
            val s = part.replace("ˈ", "")
            val marks = HashSet<Int>()
            var n = 0
            for (c in part) if (c == 'ˈ') marks += n else n++
            var i = 0
            fun at(k: Int) = s.getOrElse(i + k) { ' ' }
            fun take(letters: Int) { for (k in 1 until letters) if (i + k in marks) pending = true; i += letters }
            while (i < s.length) {
                if (i in marks) pending = true
                val c = s[i]
                val pair = DIGRAPHS[s.substring(i, minOf(i + 2, s.length))]
                val soft = SOFT[c]
                when {
                    s.startsWith("dzi", i) -> { emit("dʑ"); take(if (at(3) in VOWEL_LETTERS) 3 else 2) }
                    pair != null -> { emit(pair, if (s.startsWith("rz", i)) 'r' else ' '); take(2) }
                    soft != null && at(1) == 'i' -> { emit(soft); take(if (at(2) in VOWEL_LETTERS) 2 else 1) }
                    (c == 'a' || c == 'e') && at(1) == 'u' && diphthong(before.toString() + s.substring(0, i + 1), s.substring(i)) -> {
                        emit(SINGLE.getValue(c)); emit("w"); take(2)
                    }
                    else -> {
                        if (c == 'i' && out.isNotEmpty() && out.last().phone !in table.vowels && out.last().phone != "j" && at(1) in VOWEL_LETTERS) emit("j")
                        else if (c == 'x') { emit("k"); emit("s") }
                        else SINGLE[c]?.let { emit(it, if (c == 'w' || c == 'v') 'w' else ' ') }
                        i++
                    }
                }
            }
            if (s.length in marks) pending = true
            before.append(s)
        }
        return out
    }

    /** One syllable in "auto", two in "nauka", "muzeum" and "Mateusz". */
    private fun diphthong(before: String, rest: String): Boolean =
        before !in SYLLABIC_U && !(rest[0] == 'e' && (rest == "eum" || rest.startsWith("sz", 2)))

    /** ę and ą before a stop are a vowel and the nasal of the stop, at the end ę is e; n before k is ŋ. */
    private fun nasals(word: List<Segment>): List<Segment> {
        val out = ArrayList<Segment>()
        for ((i, s) in word.withIndex()) {
            out += s
            val oral = when (s.phone) { "ɛ̃" -> "ɛ"; "ɔ̃" -> "ɔ"; else -> continue }
            val next = word.getOrNull(i + 1)?.phone
            val nasal = HOMORGANIC[next]
            if (next == null) { if (oral == "ɛ") s.phone = oral }
            else if (nasal != null) { s.phone = oral; out += Segment(nasal, word = s.word) }
            else if (next in ORAL_BEFORE) s.phone = oral
        }
        for (i in 0 until out.size - 1) if (out[i].phone == "n" && HOMORGANIC[out[i + 1].phone] == "ŋ") out[i].phone = "ŋ"
        return out
    }

    /** A cluster sounds as its last consonant; at the end of a word it is voiceless; w and rz follow the sound before them. */
    private fun voicing(all: List<Segment>) {
        fun last(i: Int) = i == all.lastIndex || all[i + 1].word != all[i].word
        fun set(s: Segment, voiced: Boolean) { (if (voiced) VOICED else VOICELESS)[s.phone]?.let { s.phone = it } }
        fun obstruent(s: Segment) = s.phone in VOICED || s.phone in VOICELESS || s.phone == "x"
        var start = 0
        while (start < all.size) {
            if (!obstruent(all[start])) { start++; continue }
            var end = start
            while (end < all.lastIndex && obstruent(all[end + 1])) end++
            if (last(end)) for (i in start..end) set(all[i], false)
            else {
                var trigger = end
                while (trigger >= start && all[trigger].origin != ' ') trigger--
                if (trigger >= start) {
                    val voiced = all[trigger].phone in VOICELESS && !last(trigger)
                    for (i in start..end) if (i <= trigger || all[i].word == all[trigger].word) set(all[i], voiced)
                }
            }
            start = end + 1
        }
    }

    private fun stress(word: List<Segment>, key: String): List<Pair<String, Int>> {
        val vowels = word.indices.filter { word[it].phone in table.vowels }
        val levels = IntArray(word.size)
        val given = vowels.firstOrNull { word[it].stressed }
        if (given != null) levels[given] = 1
        else if (vowels.size == 1) { if (key !in PolishTables.unstressed) levels[vowels[0]] = 1 }
        else if (vowels.isNotEmpty()) {
            val n = vowels.size
            val fromEnd = when {
                n >= 3 && ika(key) -> 3
                n >= 4 && (key.endsWith("byśmy") || key.endsWith("byście")) -> 4
                n >= 3 && (pastPlural.containsMatchIn(key) || conditional.containsMatchIn(key)) -> 3
                else -> 2
            }
            val at = maxOf(n - fromEnd, 0)
            levels[vowels[at]] = 1
            if (n >= 4 && at >= 2) levels[vowels[0]] = 2
        }
        return word.mapIndexed { i, s -> s.phone to levels[i] }
    }

    /** muzyka, fizyki, matematyce: the third syllable from the end. */
    private fun ika(key: String): Boolean = key.last() in "aięą" && key.dropLast(1) in PolishTables.antepenultimate ||
        key.endsWith("ce") && key.dropLast(2) + "k" in PolishTables.antepenultimate

    private companion object {
        const val LETTERS = "aąbcćdeęfghijklłmnńoóprqsśtuvwxyzźż"
        const val VOWEL_LETTERS = "aąeęioóuy"
        const val MARKS = ",.?!;:\"'()\u2014\u2026"
        val token = Regex("[$MARKS]|[^\\s$MARKS]+")
        fun map(s: String) = s.split(' ').associate { it.substringBefore('=') to it.substringAfter('=') }

        val SINGLE = map("a=a ą=ɔ̃ b=b c=ts ć=tɕ d=d e=ɛ ę=ɛ̃ f=f g=ɡ h=x i=i j=j k=k l=l ł=w m=m n=n ń=ɲ o=ɔ ó=u p=p q=k r=r s=s ś=ɕ t=t u=u v=v w=v y=ɨ z=z ź=ʑ ż=ʐ")
            .mapKeys { it.key[0] }
        val DIGRAPHS = map("dź=dʑ dż=dʐ dz=dz cz=tʂ sz=ʂ rz=ʐ ch=x")
        val SOFT = mapOf('c' to "tɕ", 's' to "ɕ", 'z' to "ʑ", 'n' to "ɲ", 'k' to "c", 'g' to "ɟ")
        /** na-uka, nie-uk: the u after these is a syllable of its own. */
        val SYLLABIC_U = "na za po do prze pra nie przy wy".split(' ').toSet()
        val HOMORGANIC: Map<String?, String> = listOf("m" to "p b", "n" to "t d ts dz tʂ dʐ", "ɲ" to "tɕ dʑ", "ŋ" to "k ɡ c ɟ")
            .flatMap { (n, stops) -> stops.split(' ').map { it to n } }.toMap()
        val ORAL_BEFORE = setOf("l", "w", "m", "n", "ɲ", "ŋ")
        /** Voiced to voiceless and back. */
        val VOICELESS = map("b=p d=t ɡ=k ɟ=c v=f z=s ʐ=ʂ ʑ=ɕ dz=ts dʐ=tʂ dʑ=tɕ")
        val VOICED = VOICELESS.entries.associate { (k, v) -> v to k }
        val conditional = Regex("[łl][aoyi]?by[mś]?$")
        val pastPlural = Regex("(li|ły)(śmy|ście)$")
    }
}
