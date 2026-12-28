// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Pronunciation rules of the English TinyVoca voice, ported from dizione by Muhammed Nazeem,
// https://github.com/n4ze3m/dizione (Apache License 2.0).
package com.nikakvo.calliope.text

/** A sound with its stress: 0 none, 1 main, 2 second. */
internal data class Phone(val name: String, val stress: Int) {
    val isVowel get() = name in EnglishSounds.VOWELS

    companion object {
        /** "h ə l ˈoʊ"; null when a sound is not one of the voice. */
        fun parse(units: List<String>): List<Phone>? = units.map { u ->
            val stress = if (u[0] == 'ˈ') 1 else if (u[0] == 'ˌ') 2 else 0
            val name = if (stress > 0) u.substring(1) else u
            if (name !in EnglishSounds.PHONES || stress > 0 && name !in EnglishSounds.VOWELS) return null
            Phone(name, stress)
        }

        fun parse(text: String): List<Phone> = requireNotNull(parse(text.split(' ').filter { it.isNotEmpty() })) { text }
    }
}

/** One word: a pronunciation of CMUdict (39 broad sounds) -> the narrower sounds of the voice. */
internal object EnglishSounds {
    val CONSONANTS = "p b t d k ɡ f v θ ð s z ʃ ʒ h m n ŋ l ɹ j w tʃ dʒ ɾ ʔ".split(' ')
    val VOWEL_LIST = "ə ɐ ɚ ᵻ ɪ i iː ɛ æ ʌ ɑː ɔ ɔː ʊ uː ɜː eɪ aɪ ɔɪ oʊ aʊ iə oː ɑːɹ ɔːɹ oːɹ ɪɹ ɛɹ ʊɹ aɪɚ aɪə əl n̩".split(' ')
    val VOWELS = VOWEL_LIST.toSet()
    val PHONES = CONSONANTS.toSet() + VOWELS
    private val ARPA_CONSONANTS = mapOf(
        "B" to "b", "CH" to "tʃ", "D" to "d", "DH" to "ð", "F" to "f", "G" to "ɡ", "HH" to "h", "JH" to "dʒ", "K" to "k", "L" to "l", "M" to "m", "N" to "n",
        "NG" to "ŋ", "P" to "p", "R" to "ɹ", "S" to "s", "SH" to "ʃ", "T" to "t", "TH" to "θ", "V" to "v", "W" to "w", "Y" to "j", "Z" to "z", "ZH" to "ʒ",
    )
    private val ARPA_VOWELS = mapOf(
        "AA" to "ɑː", "AE" to "æ", "AH" to "ʌ", "AO" to "ɔː", "AW" to "aʊ", "AY" to "aɪ", "EH" to "ɛ", "ER" to "ɜː", "EY" to "eɪ", "IH" to "ɪ", "IY" to "iː",
        "OW" to "oʊ", "OY" to "ɔɪ", "UH" to "ʊ", "UW" to "uː",
    )
    private val SIBILANTS = setOf("S", "Z", "SH", "ZH", "CH", "JH")
    private val FORCE = listOf("forc", "ford", "sword", "worn", "torn", "sworn", "borne", "shorn", "pork", "divorc")
    private val PREFIXES = setOf("dis", "mis", "un", "in", "re", "non", "over", "pre")
    private val WEAK_PREFIXES = listOf("be", "de", "re", "pre")
    private val IRE_ENDINGS = setOf("ing", "ings", "ingly", "able", "y", "er", "ers", "est")
    private val STORY_ENDINGS = setOf("y", "ies", "ied", "a", "as", "ah", "er", "ers")

    private fun Char.vowelLetter() = this in "aeiouy"
    private fun String.starts(vararg s: String) = s.any { startsWith(it) }

    fun base(symbol: String) = symbol.trimEnd('0', '1', '2')

    fun isArpabet(symbols: List<String>) = symbols.isNotEmpty() && symbols.all { s ->
        s in ARPA_CONSONANTS || s.length == 3 && s[2] in "012" && s.take(2) in ARPA_VOWELS
    }

    /** The pronunciation of one word and, when [runs] is known, the letters that spell each sound. */
    private class Word(val word: String, symbols: List<String>, runs: List<String>?) {
        val bases = symbols.map { base(it) }
        val stress = symbols.map { s -> if (s.last() in "012") s.last() - '0' else null }
        val aligned = runs != null
        val runs = runs ?: symbols.map { "" }
        private val starts = IntArray(symbols.size).also { for (i in 1 until it.size) it[i] = it[i - 1] + this.runs[i - 1].length }
        val count = bases.size

        fun base(i: Int) = bases.getOrNull(i)
        fun vowel(i: Int) = base(i) in ARPA_VOWELS
        fun unstressed(i: Int) = vowel(i) && (stress[i] ?: 0) == 0
        fun letters(i: Int) = runs[i].filter { it.vowelLetter() }
        fun before(i: Int) = if (aligned) word.substring(0, starts[i]) else ""
        fun after(i: Int) = if (aligned) word.substring(starts[i] + runs[i].length) else ""
        fun endsWith(i: Int, vararg s: String) = bases.size - i - 1 == s.size && s.indices.all { bases[i + 1 + it] == s[it] }
        fun firstVowel(i: Int) = (0 until i).none { vowel(it) }
        fun nextVowelStress(i: Int): Int = (i + 1 until count).firstOrNull { vowel(it) }?.let { stress[it] } ?: 0

        /** The "e" of an unstressed be-, de-, re- or pre-. */
        fun weakPrefix(i: Int) = aligned && firstVowel(i) && letters(i) == "e" && WEAK_PREFIXES.any { word.startsWith(it) } && before(i) in setOf("b", "d", "r", "pr")
    }

    /** AO + R: "oː" as in more, port, story, or "ɔː" as in for, war. */
    private fun northOrForce(w: Word, i: Int, beforeVowel: Boolean): String {
        if (!w.aligned) return "ɔː"
        val spelled = w.letters(i)
        if (spelled == "oa" || spelled == "oo" || spelled == "ou") return "oː"
        if (spelled != "o") return "ɔː"
        val rest = (w.runs[i].substringAfter('o') + w.after(i)).drop(1)
        if (!beforeVowel) return if (rest.startsWith("e") || w.before(i).endsWith("p") && rest.startsWith("t") || FORCE.any { it in w.word }) "oː" else "ɔː"
        if (rest.startsWith("r")) return "ɔː"
        return if (rest in STORY_ENDINGS || rest.starts("ia", "io", "iu", "ing", "age")) "oː" else "ɔː"
    }

    private fun weakI(w: Word, i: Int): String {
        val next = w.base(i + 1)
        val next2 = w.base(i + 2)
        if (next == "F" && next2 == "AH" && w.base(i + 3) == "L") return "i"
        if (next == "T" && next2 == "IY" || next == "B" && (next2 == "AH" || next2 == "L") || next == "F" && next2 == "AY") return "ᵻ"
        if (next == "T" && w.endsWith(i, "T") && w.base(i - 1).let { it == "R" || it == "ER" } && w.word.endsWith("ite")) return "ᵻ"
        return "ɪ"
    }

    private fun weakE(w: Word, i: Int): String {
        val next = w.base(i + 1)
        if (next == "T" && (w.endsWith(i, "T") || w.endsWith(i, "T", "S"))) return when (w.base(i - 1)) { "L" -> "ə"; "R" -> "ᵻ"; else -> "ɪ" }
        if (next == "S" && (w.endsWith(i, "S", "T") || w.endsWith(i, "S", "T", "L", "IY"))) return "ɪ"
        if (next == "JH") return "ɪ"
        if (next == "K" && w.base(i + 2) == "T") return "ɛ"
        return if (next == "D" && w.endsWith(i, "D")) "ɪ" else "ə"
    }

    /** The vowel of "-ed" after t/d and of "-es" after a sibilant. */
    private fun inflection(w: Word, i: Int): Boolean {
        if (i + 1 >= w.count || w.aligned && 'e' !in w.runs[i] + w.runs[i + 1]) return false
        val next = w.base(i + 1)
        val prev = w.base(i - 1)
        if (next == "D" && (prev == "T" || prev == "D") && (w.endsWith(i, "D") || w.endsWith(i, "D", "L", "IY"))) return true
        return next == "Z" && prev in SIBILANTS && w.endsWith(i, "Z")
    }

    /** An unstressed first vowel right before the stressed syllable: before, return, expect. */
    private fun firstSyllable(w: Word, i: Int): String? {
        if (!w.aligned || !w.firstVowel(i) || w.nextVowelStress(i) == 0) return null
        val s = w.word
        if (i == 0 && s.startsWith("e")) {
            if (s.startsWith("ex")) return "ɛ"
            return if (s.length > 2 && s[1] in "nms" && !s[2].vowelLetter() && s[2] != s[1]) "ɛ" else "ɪ"
        }
        if (w.weakPrefix(i)) return if (s.startsWith("pre") || s.starts("bec", "beg")) "ɪ" else "ᵻ"
        if (w.letters(i) == "i" && s.startsWith("di") && s.length > 3 && !s[2].vowelLetter() && s[2] != 's' && s[3].vowelLetter()) return "ᵻ"
        return null
    }

    /** An unstressed AH or IH. */
    private fun reduced(w: Word, i: Int): String {
        val name = w.bases[i]
        val spelled = w.letters(i)
        val next = w.base(i + 1)
        if (name == "IH" && next == "NG") return "ɪ"
        if (inflection(w, i)) return "ᵻ"
        if (name == "AH") {
            if (w.base(i - 1) == "Y" && 'u' in w.runs[i - 1] + w.runs[i]) return "ʊ"
            if (i == 0 && w.word.startsWith("a")) return "ɐ"
            if (i == 0 && next == "N" && w.word.startsWith("un")) return "ʌ"
            if (spelled == "a" && w.before(i) in PREFIXES && w.runs[i].startsWith("a")) return "ɐ"
        }
        firstSyllable(w, i)?.let { return it }
        if (spelled == "e" && (next == "K" || next == "G") && w.runs[i + 1].startsWith("x") && w.nextVowelStress(i) != 0) return "ɛ"
        if (spelled == "i" || spelled == "ai" || spelled == "ui" || spelled == "y") return weakI(w, i)
        if (spelled == "e") return weakE(w, i)
        if (spelled == "a") {
            if (next == "JH" || next == "N" && w.base(i + 2) == "JH") return "ɪ"
            if (next == "S" && w.endsWith(i, "S") && w.word.endsWith("ace")) return "ɪ"
            return if (name == "IH" && !(next == "T" && w.endsWith(i, "T"))) "ɪ" else "ə"
        }
        if (name == "AH" && next == "M" && w.endsWith(i, "M") && w.word.endsWith("ome")) return "ʌ"
        return if (name == "IH" && spelled != "o" && spelled != "u" && spelled != "ou") "ɪ" else "ə"
    }

    private fun unstressedIy(w: Word, i: Int): Phone {
        val next = w.base(i + 1)
        if (next == null || w.endsWith(i, "Z") || w.endsWith(i, "D")) return Phone("i", 0)
        if (w.vowel(i + 1)) return Phone(if (next == "IH" && w.base(i + 2) == "NG") "i" else "ɪ", 0)
        if (w.weakPrefix(i)) return if (w.nextVowelStress(i) == 1) Phone("ᵻ", 0) else Phone("iː", 2)
        return Phone("ɪ", 0)
    }

    /** [symbols] with stress digits; [runs] = the letters of each one, null when not known. */
    fun convert(word: String, symbols: List<String>, runs: List<String>?): List<Phone> {
        val w = Word(word, symbols, runs)
        val out = ArrayList<Phone>()
        fun emit(name: String, stress: Int = 0) { out += Phone(name, stress) }
        var i = 0
        while (i < w.count) {
            val name = w.bases[i]
            val stress = w.stress[i] ?: 0
            val next = w.base(i + 1)
            if (name !in ARPA_VOWELS) {
                if (name == "Y" && next == "AH" && w.unstressed(i + 1) && w.base(i - 1).let { it == "N" || it == "L" } && w.base(i + 2) != "L" &&
                    (!w.aligned || 'i' in w.runs[i] + w.runs[i + 1])
                ) {
                    emit("iə") // opinion, million
                    i += 2
                    continue
                }
                emit(ARPA_CONSONANTS.getValue(name))
                i++
                continue
            }
            val beforeVowel = w.vowel(i + 2) // only where the next sound is R
            if (name == "ER") {
                emit(if (stress != 0) "ɜː" else "ɚ", stress)
                if (next == "R") i++
                if (w.vowel(i + 1)) emit("ɹ")
            } else if (next == "R" && name == "AW") {
                emit("aʊ", stress)
                emit("ɚ")
                if (beforeVowel) emit("ɹ")
                i++
            } else if (next == "R" && name in R_COLOURED) {
                val quality: String
                val single: String
                when (name) {
                    "AA" -> { quality = "ɑː"; single = "ɑːɹ" }
                    "AO" -> { quality = northOrForce(w, i, beforeVowel); single = quality + "ɹ" }
                    "IH", "IY" -> { quality = if (stress != 0 && w.letters(i).let { it == "e" || it == "eo" }) "iə" else "ɪ"; single = "ɪɹ" }
                    "EH" -> {
                        val doubled = (w.runs[i + 1] + w.after(i + 1)).startsWith("rr") || w.runs[i].endsWith("r") && w.runs[i + 1].startsWith("r")
                        quality = if (w.letters(i) == "a" && doubled) "æ" else "ɛ"
                        single = "ɛɹ"
                    }
                    "AY" -> { quality = if (!w.aligned || w.after(i + 1) in IRE_ENDINGS) "aɪɚ" else "aɪ"; single = "aɪɚ" }
                    else -> { quality = "ʊɹ"; single = "ʊɹ" }
                }
                if (beforeVowel) { emit(quality, stress); emit("ɹ") } else emit(single, stress)
                i++
            } else if (name == "AY" && next == "ER" && w.unstressed(i + 1) && w.runs[i + 1] == "er" && w.runs[i] != "i") emit("aɪ", stress) // higher, buyer
            else if (name == "AY" && next == "ER" && w.unstressed(i + 1)) {
                emit("aɪɚ", stress) // fire, iron
                i++
                if (w.vowel(i + 1)) emit("ɹ")
            } else if (name == "AY" && next == "AH" && w.unstressed(i + 1)) {
                emit("aɪə", stress)
                i++
            } else if (name == "IY" && next == "AH" && w.unstressed(i + 1) && !w.weakPrefix(i)) {
                val after = w.base(i + 2)
                if (stress != 1 && (after == "L" || after == "D" || after == "T" || after == "N" && w.base(i + 3) == "S")) emit("ɪ") // material, period
                else {
                    emit("iə", stress)
                    i++
                }
            } else if (stress == 0 && name == "AH" && next == "N" && w.base(i - 1) == "T" && w.base(i + 2) != "T" &&
                out.size >= 2 && out.last().name == "t" && out[out.size - 2].let { it.isVowel && it.stress != 0 }
            ) {
                out[out.lastIndex] = out.last().copy(name = "ʔ") // button, certain
                emit("n̩")
                i++
            } else if (stress == 0 && name == "AH" && next == "W" && w.base(i + 2) == "AH" && w.unstressed(i + 2) && 'u' in w.runs[i] + w.runs[i + 1]) {
                emit("uː") // usual
                i++
            } else if (stress == 0 && name == "AH" && next == "L" && i > 0 && !(w.vowel(i + 2) && (w.stress[i + 2] ?: 0) != 0)) {
                if (w.letters(i) == "i" && w.vowel(i + 2)) emit("ɪ") // family
                else if (w.base(i - 1) == "Y" && 'u' in w.runs[i - 1] + w.runs[i]) emit("ʊ") // popular
                else {
                    emit("əl")
                    i++
                }
            } else if (stress == 0 && (name == "AH" || name == "IH")) emit(reduced(w, i))
            else if (name == "IY" && (stress == 0 || stress == 2 && next == null)) out += unstressedIy(w, i)
            else if (stress == 0 && name == "AE" && i == 0 && w.word.starts("ad", "acc") && (next == "D" || next == "K")) emit("ɐ")
            else if ((name == "AA" || name == "AO") && w.letters(i) == "a" && w.before(i).let { it.endsWith("w") || it.endsWith("qu") } && next == "N") emit("ɔ", stress) // want
            else if (name == "AO" && w.letters(i) == "o") emit("ɔ", stress) // long
            else emit(ARPA_VOWELS.getValue(name), stress)
            i++
        }
        flap(out)
        for (k in 0 until out.lastIndex) if (out[k].name == "n" && out[k + 1].name.let { it == "k" || it == "ɡ" }) out[k] = out[k].copy(name = "ŋ")
        return settle(out)
    }

    private val R_COLOURED = setOf("AA", "AO", "IH", "IY", "EH", "UH", "UW", "AY")

    /** t between a vowel (or r) and an unstressed vowel: water, city, party. */
    private fun flap(out: MutableList<Phone>) {
        for (k in 1 until out.lastIndex) {
            if (out[k].name != "t") continue
            val before = out[k - 1].name
            val after = out[k + 1]
            if (before !in VOWELS && before != "ɹ" || before == "n̩" || before == "əl" || !after.isVowel || after.name == "n̩") continue
            val finalO = after.name == "oʊ" && (k + 2 == out.size || k + 3 == out.size && out[k + 2].name == "z")
            if (after.stress != 0 && !finalO) continue
            if ((after.name == "ə" || after.name == "ɚ") && k + 2 < out.size && out[k + 2].name == "n") continue
            out[k] = Phone("ɾ", out[k].stress)
        }
    }

    /** One main stress per word and no second one on a syllable beside it. */
    fun settle(phones: List<Phone>): List<Phone> {
        val out = phones.toMutableList()
        val vowels = out.indices.filter { out[it].isVowel }
        for (k in vowels.filter { out[it].stress == 1 }.dropLast(1)) out[k] = out[k].copy(stress = 2)
        vowels.forEachIndexed { p, k ->
            if (out[k].stress == 2 && listOfNotNull(vowels.getOrNull(p - 1), vowels.getOrNull(p + 1)).any { out[it].stress == 1 }) out[k] = out[k].copy(stress = 0)
        }
        return out
    }
}

/** Words the dictionary lacks but can be built from words it has: endings, prefixes, compounds, British spelling. */
internal object EnglishWords {
    private val SHORT_STEM = Regex("(?:^|[^aeiou])[aeiou](?:[bcdfgklmnprstvz]|th)$")
    private val SIBILANT = setOf("s", "z", "ʃ", "ʒ", "tʃ", "dʒ")
    private val VOICELESS = setOf("p", "t", "k", "f", "θ", "ʔ")
    private val SPLIT = mapOf("ɑːɹ" to "ɑː", "ɔːɹ" to "ɔː", "oːɹ" to "oː", "ɪɹ" to "ɪ", "ɛɹ" to "ɛ")
    private val RHOTIC = setOf("ɚ", "ɜː", "aɪɚ", "ʊɹ")
    private const val CONSONANTS = "bcdfghjklmnpqrstvwxz"
    private fun p(s: String) = Phone.parse(s)

    private val ENDINGS = listOf(
        "fully" to "f əl i", "lessly" to "l ə s l i", "ness" to "n ə s", "less" to "l ə s", "ments" to "m ə n t s", "ment" to "m ə n t", "ful" to "f əl",
        "ship" to "ʃ ˌɪ p", "hood" to "h ˌʊ d", "like" to "l ˌaɪ k", "dom" to "d ə m", "ish" to "ɪ ʃ", "able" to "ə b əl", "ism" to "ɪ z ə m", "ist" to "ɪ s t",
        "wards" to "w ɚ d z", "ward" to "w ɚ d", "age" to "ɪ dʒ", "ers" to "ɚ z", "er" to "ɚ", "est" to "ɪ s t", "y" to "i",
    ).map { it.first to p(it.second) }

    /** The form before a stem stressed on its first syllable, and the form before others. */
    private val PREFIXES = listOf(
        listOf("under", "ˌʌ n d ɚ"), listOf("over", "ˌoʊ v ɚ"), listOf("anti", "ˌæ n t i"), listOf("semi", "s ˌɛ m i"), listOf("non", "n ˌɑː n"), listOf("out", "ˌaʊ t"),
        listOf("dis", "d ɪ s", "d ˌɪ s"), listOf("mis", "m ɪ s", "m ˌɪ s"), listOf("un", "ʌ n", "ˌʌ n"), listOf("in", "ɪ n", "ˌɪ n"), listOf("re", "ɹ ᵻ", "ɹ ˌiː"),
        listOf("pre", "p ɹ ˌiː"),
    ).map { Triple(it[0], p(it[1]), p(it.last())) }
    private val BRITISH = listOf(
        "isation" to "ization", "ising" to "izing", "ised" to "ized", "ises" to "izes", "ise" to "ize", "yse" to "yze", "our" to "or", "ourable" to "orable", "ours" to "ors",
        "oured" to "ored", "ouring" to "oring", "tre" to "ter", "tres" to "ters", "bre" to "ber", "ence" to "ense", "ogue" to "og", "mme" to "m", "lled" to "led",
        "lling" to "ling", "ller" to "ler", "oul" to "ol", "ae" to "e", "enqui" to "inqui",
    )

    /** Stem and ending, adjusted at the seam. */
    fun join(stem: List<Phone>, ending: List<Phone>): List<Phone> {
        if (stem.isEmpty() || ending.isEmpty()) return stem + ending
        val out = stem.toMutableList()
        val last = stem.last()
        val first = ending[0]
        if (first.isVowel) {
            val split = SPLIT[last.name]
            if (split != null) {
                out[out.lastIndex] = Phone(split, last.stress)
                out += Phone("ɹ", 0)
            } else if (last.name in RHOTIC) out += Phone("ɹ", 0)
            else if (last.name == "t" && stem.size > 1 && stem[stem.size - 2].let { it.isVowel || it.name == "ɹ" } && first.stress == 0 &&
                !(first.name == "ə" && ending.size > 1 && ending[1].name == "n")
            ) out[out.lastIndex] = Phone("ɾ", 0)
            else if (last.name == "i") out[out.lastIndex] = Phone(if (first.name != "ɪ") "ɪ" else "i", last.stress)
        } else if (last.name == "i" && first.name in setOf("n", "l", "f", "m")) out[out.lastIndex] = Phone("ɪ", last.stress)
        else if (last.name == "n" && (first.name == "k" || first.name == "ɡ")) out[out.lastIndex] = Phone("ŋ", 0)
        return out + ending
    }

    fun plural(stem: List<Phone>) = join(stem, p(if (stem.last().name in SIBILANT) "ᵻ z" else if (stem.last().name in VOICELESS) "s" else "z"))

    private fun past(stem: List<Phone>): List<Phone> {
        val last = stem.last().name
        return join(stem, p(if (last == "t" || last == "d" || last == "ɾ") "ᵻ d" else if (last in VOICELESS || last == "s" || last == "ʃ" || last == "tʃ") "t" else "d"))
    }

    private fun adverb(stem: List<Phone>) = join(stem, p(if (stem.last().name == "əl" || stem.last().name == "l") "i" else "l i"))

    /** What the stem may have been before an ending with a vowel. */
    private fun stems(body: String): List<String> {
        val out = mutableListOf(body)
        if (body.length > 2 && body.last() == body[body.length - 2] && body.last() in CONSONANTS) out += body.dropLast(1)
        if (body.isNotEmpty() && (body.last() in CONSONANTS || body.last() == 'u')) out.add(if (SHORT_STEM.containsMatchIn(body)) 0 else out.size, body + "e")
        if (body.endsWith("i") && body.length > 2) out += body.dropLast(1) + "y"
        return out
    }

    /** Two words said as one: the second keeps only a lesser stress. */
    fun compound(first: List<Phone>, second: List<Phone>) = join(first, second.map { if (it.stress == 1) it.copy(stress = 2) else it })

    /** [part]: like [lookup], for a word that may be half of a compound. */
    fun derive(word: String, lookup: (String) -> List<Phone>?, part: (String) -> List<Phone>?, depth: Int = 0): List<Phone>? {
        fun stem(s: String): List<Phone>? = if (s.length < 2) null else lookup(s) ?: if (depth < 2) derive(s, lookup, part, depth + 1) else null
        fun first(candidates: List<String>, build: (List<Phone>) -> List<Phone>?): List<Phone>? {
            for (c in candidates) stem(c)?.takeIf { it.isNotEmpty() }?.let { return build(it) }
            return null
        }
        val n = word.length
        if (word.endsWith("'s")) return first(listOf(word.dropLast(2)), ::plural)
        if (word.endsWith("s'")) return first(listOf(word.dropLast(1))) { it }
        if (word.endsWith("ies") && n > 4) first(listOf(word.dropLast(3) + "y"), ::plural)?.let { return it }
        if (word.endsWith("ves") && n > 4) first(listOf(word.dropLast(3) + "f", word.dropLast(3) + "fe")) { f ->
            if (f.last().name == "f") join(f.dropLast(1) + Phone("v", 0), p("z")) else null
        }?.let { return it }
        if (word.endsWith("es") && n > 3 && word[n - 3] in "sxzh") first(listOf(word.dropLast(2)), ::plural)?.let { return it }
        if (word.endsWith("s") && !word.endsWith("ss") && !word.endsWith("us") && !word.endsWith("is") && n > 3) first(listOf(word.dropLast(1)), ::plural)?.let { return it }
        if (word.endsWith("ied") && n > 4) first(listOf(word.dropLast(3) + "y"), ::past)?.let { return it }
        if (word.endsWith("ed") && n > 3) first(stems(word.dropLast(2)), ::past)?.let { return it }
        if (word.endsWith("ing") && n > 4) first(stems(word.dropLast(3))) { join(it, p("ɪ ŋ")) }?.let { return it }
        if (word.endsWith("ily") && n > 4) first(listOf(word.dropLast(3) + "y"), ::adverb)?.let { return it }
        if (word.endsWith("ly") && n > 3) {
            val body = word.dropLast(2)
            first(if (word.endsWith("bly") || word.endsWith("ply")) listOf(body, body + "le", word.dropLast(1) + "e") else listOf(body), ::adverb)?.let { return it }
        }
        for ((spelling, phones) in ENDINGS) {
            if (!word.endsWith(spelling) || n - spelling.length <= 2) continue
            val body = word.dropLast(spelling.length)
            if (spelling == "y" && body.last() !in CONSONANTS) continue
            val candidates = if (phones[0].isVowel) stems(body) else if (body.endsWith("i")) listOf(body.dropLast(1) + "y", body) else listOf(body)
            first(candidates) { join(it, phones) }?.let { return it }
        }
        for ((spelling, plain, stressed) in PREFIXES) {
            if (!word.startsWith(spelling) || n - spelling.length <= 2) continue
            val found = stem(word.substring(spelling.length))?.takeIf { it.isNotEmpty() } ?: continue
            return join(if (found.firstOrNull { it.isVowel }?.stress == 1) plain else stressed, found)
        }
        for ((old, new) in BRITISH) if (old in word) stem(word.replaceFirst(old, new))?.takeIf { it.isNotEmpty() }?.let { return it }
        if (depth > 0) return null
        // Two words of four letters or more: "sandpiper". Shorter halves turn up by chance too often
        var best: Pair<List<Phone>, List<Phone>>? = null
        var score = 0
        for (cut in 4 until n - 3) {
            val left = part(word.substring(0, cut)) ?: continue
            val right = part(word.substring(cut)) ?: continue
            if (minOf(cut, n - cut) > score && left.isNotEmpty() && right.isNotEmpty()) {
                score = minOf(cut, n - cut)
                best = left to right
            }
        }
        return best?.let { compound(it.first, it.second) }
    }
}
