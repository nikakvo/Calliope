// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Korean pronunciation rules of the TinyVoca voice, ported from g2p.js of Pocket Voices by datmt
// (https://huggingface.co/datmt24/pocket-voices, Apache License 2.0).
package com.nikakvo.calliope.text

/** Standard Seoul pronunciation of words in Hangul. Letters are the compatibility ones (U+3131...), 0 = no last consonant. */
internal object KoreanSounds {
    private const val FIRST = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    private const val VOWEL = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
    private const val NONE = '\u0000'
    private const val LAST = "${NONE}ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"

    private fun pairs(s: String) = s.split(' ').associate { it[0] to it[1] }
    private fun sounds(s: String) = s.split(' ').associate { it[0] to it.substring(2).split('_') }
    private val firstSound = sounds("ㄱ=k ㄲ=k͈ ㄴ=n ㄷ=t ㄸ=t͈ ㄹ=l ㅁ=m ㅂ=p ㅃ=p͈ ㅅ=s ㅆ=s͈ ㅈ=tɕ ㅉ=tɕ͈ ㅊ=tɕʰ ㅋ=kʰ ㅌ=tʰ ㅍ=pʰ ㅎ=h")
    private val vowelSound = sounds("ㅏ=a ㅐ=ɛ ㅑ=j_a ㅒ=j_ɛ ㅓ=ʌ ㅔ=e ㅕ=j_ʌ ㅖ=j_e ㅗ=o ㅘ=w_a ㅙ=w_ɛ ㅚ=w_e ㅛ=j_o ㅜ=u ㅝ=w_ʌ ㅞ=w_e ㅟ=w_i ㅠ=j_u ㅡ=ɯ ㅢ=ɰ_i ㅣ=i")
    private val lastSound = sounds("ㄱ=k̚ ㄴ=n ㄷ=t̚ ㄹ=l ㅁ=m ㅂ=p̚ ㅇ=ŋ")
    private val tense = pairs("ㄱㄲ ㄷㄸ ㅂㅃ ㅅㅆ ㅈㅉ")
    private val aspirate = pairs("ㄱㅋ ㄷㅌ ㅈㅊ")
    private val nasal = pairs("ㄱㅇ ㄷㄴ ㅂㅁ")
    private val neutral = pairs("ㄲㄱ ㅋㄱ ㅅㄷ ㅆㄷ ㅈㄷ ㅊㄷ ㅌㄷ ㅎㄷ ㅍㅂ")
    private val simple = pairs("ㄳㄱ ㄶㄴ ㄽㄹ ㄿㅂ ㅀㄹ ㅄㅂ")
    /** Two last consonants before a vowel: what stays, what moves on. */
    private val split = mapOf('ㄳ' to "ㄱㅆ", 'ㄵ' to "ㄴㅈ", 'ㄶ' to "${NONE}ㄴ", 'ㄺ' to "ㄹㄱ", 'ㄻ' to "ㄹㅁ", 'ㄼ' to "ㄹㅂ", 'ㄽ' to "ㄹㅆ", 'ㄾ' to "ㄹㅌ", 'ㄿ' to "ㄹㅍ", 'ㅀ' to "${NONE}ㄹ", 'ㅄ' to "ㅂㅆ")

    private fun words(s: String) = s.split(' ')
    private val verbEndings = words("다 고서 고도 고는 고야 지만 지요 죠 자고 자마자 도록 던 던데 더니 더라 더라도 거든 거나 거니 겠 습 잖아")
    private val bareEndings = words("고 지 게 자").toSet()
    private val pureNasalStems = words("남 담 숨 넘 심 품 뿜 더듬 다듬 머금 보듬 껴안 끌어안 되감 휘감 갈아신 뛰어넘").toSet()
    private val particles = words("에서 으로 까지 부터 처럼 보다 마저 조차 밖에 이다 이야 이에요 예요 이었 였 이라 이나 이며 이고 이지 인 일 " +
        "들이 들은 들을 들도 들과 들에 들로 들 이 가 은 는 을 를 도 만 에 로 과 와 의 야 다 라")
    private val salmParticles = words("도 과 만 까지 조차 밖에 처럼 보다 부터 마저")
    private val tenseAfterL = words("수록 지라도 지언정 진대 밖에 걸 걸요 게 게요").toSet()
    private val tenseAfterEul = words("지 지도 지는").toSet()
    private val tens = words("열 스물 서른 마흔 쉰 예순 일흔 여든 아흔").toSet()
    private val unitsWithY = words("여섯 일곱 여덟").toSet()

    private fun longest(words: Collection<String>) = words.maxOf { it.length }
    private val longestStem = longest(KoreanTables.stems.keys)
    private val longestNoun = longest(KoreanTables.nounStems.keys)
    private val longestNasal = longest(KoreanTables.nasalVerbStems)
    private val longestBound = longest(KoreanTables.boundNouns)

    class Syllable(var first: Char, var vowel: Char, var last: Char) {
        override fun toString() = ('\uAC00' + FIRST.indexOf(first) * 588 + VOWEL.indexOf(vowel) * 28 + LAST.indexOf(last)).toString()
    }

    fun isHangul(c: Char) = c in '\uAC00'..'\uD7A3'

    private fun syllable(c: Char): Syllable {
        val s = c - '\uAC00'
        return Syllable(FIRST[s / 588], VOWEL[s % 588 / 28], LAST[s % 28])
    }

    private fun isParticle(tail: String) = tail.isEmpty() || particles.any { tail.startsWith(it) }

    /** Nouns that start tense after the ending -(eu)l of the word before. */
    private fun isBoundNoun(word: String): Boolean {
        if (word in KoreanTables.boundNouns) return true
        for (n in minOf(word.length, longestBound) downTo 1) {
            val head = word.substring(0, n)
            if (head !in KoreanTables.boundNouns) continue
            val tail = word.substring(n)
            if (head == "듯" && (tail.startsWith("하") || tail.startsWith("해") || tail.startsWith("싶")) || isParticle(tail)) return true
        }
        return false
    }

    /** Words the rules do not cover. */
    private fun exception(word: String): String {
        for (n in minOf(word.length, longestStem) downTo 2) KoreanTables.stems[word.substring(0, n)]?.let { return it + word.substring(n) }
        for (n in minOf(word.length, longestNoun) downTo 2) {
            val tail = word.substring(n)
            KoreanTables.nounStems[word.substring(0, n)]?.let { if (isParticle(tail)) return it + tail }
        }
        return word
    }

    /** [word] as it is said, one entry per syllable. */
    fun pronounce(word: String, tenseStart: Boolean = false): List<Syllable> {
        if (word.isEmpty()) return emptyList()
        val fixed = exception(word)
        val s = fixed.map(::syllable)
        fun harden(i: Int) { tense[s[i].first]?.let { s[i].first = it } }
        fun isI(x: Syllable) = x.vowel == 'ㅣ' || x.vowel == 'ㅕ' && (x.last == NONE || x.last == 'ㅆ')
        if (tenseStart) harden(0)
        for (n in minOf(s.size - 1, longestNasal) downTo 1) {
            val stem = fixed.substring(0, n)
            if (stem !in KoreanTables.nasalVerbStems) continue
            val tail = fixed.substring(n)
            if (verbEndings.any { tail.startsWith(it) } || stem in pureNasalStems && tail in bareEndings) harden(n)
            break
        }
        for (i in 0 until s.size - 1) if (s[i].last == 'ㄹ') {
            val tail = fixed.substring(i + 1)
            if (tail in tenseAfterL || fixed[i] == '을' && tail in tenseAfterEul) harden(i + 1)
        }
        // The possessive particle is said "e"
        s.last().let { if (s.size >= 2 && it.first == 'ㅇ' && it.vowel == 'ㅢ' && it.last == NONE && word !in KoreanTables.lexicalUi && !word.endsWith("주의")) it.vowel = 'ㅔ' }
        s.zipWithNext { a, b -> joinH(a, b, isI(b)) }
        s.zipWithNext { a, b -> // before "i"
            if (b.first == 'ㅇ' && isI(b)) when (a.last) {
                'ㄷ' -> { a.last = NONE; b.first = 'ㅈ' }
                'ㅌ' -> { a.last = NONE; b.first = 'ㅊ' }
                'ㄾ' -> { a.last = 'ㄹ'; b.first = 'ㅊ' }
            }
        }
        for (i in 0 until s.size - 1) if (s[i].last != NONE && s[i + 1].first == 'ㅇ' && addsN(s, i)) s[i + 1].first = 'ㄴ'
        s.zipWithNext { a, b -> // a last consonant moves to the vowel that follows
            if (a.last != NONE && b.first == 'ㅇ') {
                val two = split[a.last]
                if (two != null) { a.last = two[0]; b.first = two[1] } else if (a.last != 'ㅇ' && a.last != 'ㅎ') { b.first = a.last; a.last = NONE }
            }
        }
        for (i in s.indices) simplify(s, i, ::harden)
        for (x in s) neutral[x.last]?.let { x.last = it }
        for (i in 0 until s.size - 1) if (s[i].last == 'ㄱ' || s[i].last == 'ㄷ' || s[i].last == 'ㅂ') harden(i + 1)
        s.zipWithNext { a, b ->
            val n = nasal[a.last]
            if (n != null && b.first == 'ㄹ') { a.last = n; b.first = 'ㄴ' }
            else if ((a.last == 'ㅁ' || a.last == 'ㅇ') && b.first == 'ㄹ') b.first = 'ㄴ'
            else if (n != null && (b.first == 'ㄴ' || b.first == 'ㅁ')) a.last = n
        }
        s.zipWithNext { a, b -> if (a.last == 'ㄹ' && b.first == 'ㄴ') b.first = 'ㄹ' else if (a.last == 'ㄴ' && b.first == 'ㄹ') a.last = 'ㄹ' }
        s.forEachIndexed { i, x ->
            if (x.first in "ㅈㅉㅊ" && x.vowel == 'ㅕ') x.vowel = 'ㅓ'
            else if (x.first != 'ㅇ' && x.first != 'ㄹ' && x.vowel == 'ㅖ') x.vowel = 'ㅔ'
            else if (x.vowel == 'ㅢ' && (x.first != 'ㅇ' || i > 0)) x.vowel = 'ㅣ'
        }
        return s
    }

    /** "h" melts into its neighbour. */
    private fun joinH(a: Syllable, b: Syllable, beforeI: Boolean) {
        if (a.last == 'ㅎ' || a.last == 'ㄶ' || a.last == 'ㅀ') {
            val rest = when (a.last) { 'ㅎ' -> NONE; 'ㄶ' -> 'ㄴ'; else -> 'ㄹ' }
            val strong = aspirate[b.first]
            when {
                b.first == 'ㅇ' -> { a.last = NONE; if (rest != NONE) b.first = rest }
                strong != null -> { b.first = strong; a.last = rest }
                b.first == 'ㅅ' -> { b.first = 'ㅆ'; a.last = rest }
                b.first == 'ㄴ' -> a.last = if (rest == 'ㄹ') 'ㄹ' else 'ㄴ'
            }
        } else if (b.first == 'ㅎ' && a.last != NONE) {
            fun to(last: Char, first: Char) { a.last = last; b.first = first }
            when (a.last) {
                'ㄷ', 'ㅌ' -> to(NONE, if (beforeI) 'ㅊ' else 'ㅌ')
                'ㄾ' -> to('ㄹ', if (beforeI) 'ㅊ' else 'ㅌ')
                'ㄱ', 'ㄲ', 'ㅋ', 'ㄳ' -> to(NONE, 'ㅋ')
                'ㅅ', 'ㅆ', 'ㅊ' -> to(NONE, 'ㅌ')
                'ㅂ', 'ㅍ', 'ㅄ' -> to(NONE, 'ㅍ')
                'ㅈ' -> to(NONE, 'ㅊ')
                'ㄵ' -> to('ㄴ', 'ㅊ')
                'ㄺ' -> to('ㄹ', 'ㅋ')
                'ㄼ', 'ㄿ' -> to('ㄹ', 'ㅍ')
            }
        }
    }

    /** An "n" comes between some words written together: leaf, sixteen, train number. */
    private fun addsN(s: List<Syllable>, i: Int): Boolean {
        val a = s[i]
        val b = s[i + 1]
        if (b.vowel == 'ㅣ' && b.last == 'ㅍ') return true
        if (a.toString() == "십" && b.toString() == "육") return true
        if (i + 2 >= s.size) return false
        if (b.toString() == "열" && s[i + 2].toString() == "차") return true
        return "$b${s[i + 2]}" in unitsWithY && ("$a" in tens || i >= 1 && "${s[i - 1]}$a" in tens)
    }

    /** Only one of two last consonants is said. */
    private fun simplify(s: List<Syllable>, i: Int, harden: (Int) -> Unit) {
        val x = s[i]
        val next = s.getOrNull(i + 1)
        val plain = next != null && next.first in "ㄱㄷㅅㅈ"
        when (x.last) {
            'ㄺ' -> if (next?.first == 'ㄱ' && x.toString() !in KoreanTables.lkNouns) { x.last = 'ㄹ'; next.first = 'ㄲ' } else x.last = 'ㄱ'
            'ㄼ' -> if (x.toString() == "밟") x.last = 'ㅂ' else {
                if (plain && !(i >= 1 && s[i - 1].toString() == "여" && x.toString() == "덟")) harden(i + 1)
                x.last = 'ㄹ'
            }
            'ㄾ' -> { if (plain) harden(i + 1); x.last = 'ㄹ' }
            'ㄵ' -> { if (plain) harden(i + 1); x.last = 'ㄴ' }
            'ㄻ' -> {
                val rest = s.drop(i + 1).joinToString("")
                val noun = x.toString() == "삶" && next != null && salmParticles.any { rest.startsWith(it) }
                if (plain && !noun && !(next.toString() == "기" && i + 2 < s.size)) harden(i + 1)
                x.last = 'ㅁ'
            }
            else -> simple[x.last]?.let { x.last = it }
        }
    }

    /**
     * Sounds of a normalized [text]: marks as they are, words as lists of sounds with their place in the syllable
     * (0 first consonant, 1 vowel, 2 last consonant).
     */
    fun read(text: String): List<Any> {
        val out = ArrayList<Any>()
        var before = ""
        for (m in piece.findAll(text)) {
            val w = m.value
            if (!isHangul(w[0])) {
                out.add(w)
                before = ""
                continue
            }
            val sounds = ArrayList<Pair<String, Int>>()
            for (x in pronounce(w, before.isNotEmpty() && syllable(before.last()).last == 'ㄹ' && isBoundNoun(w))) {
                firstSound[x.first]?.forEach { sounds += it to 0 }
                vowelSound.getValue(x.vowel).forEach { sounds += it to 1 }
                lastSound[x.last]?.forEach { sounds += it to 2 }
            }
            out.add(sounds)
            before = w
        }
        return out
    }

    private val piece = Regex("[\uAC00-\uD7A3]+|[,.?!;:\u2014]")
}
