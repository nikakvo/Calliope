// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Bulgarian letters to IPA for the Glas BG voices, ported from bgmtts2 / bgmtts3
// (https://huggingface.co/monydochev, MIT License).
package com.nikakvo.calliope.text

/** Which text rules a voice was trained with. */
enum class GlasRules {
    /** bgmtts2 */
    V2,
    /** bgmtts3 and bgmtts3-fast */
    V3,
}

internal class GlasPhonemes(private val rules: GlasRules) {

    private class Seg(var sym: String, val vowel: Boolean, val stressed: Boolean = false) { var soft = false }

    private val v3 = rules == GlasRules.V3
    private val consonant = CONSONANT + if (v3) mapOf('ц' to "ʦ", 'ч' to "ʧ") else mapOf('ц' to "ts", 'ч' to "tʃ")
    private val digraph = mapOf("дз" to "dz", "дж" to if (v3) "ʤ" else "dʒ")
    private val devoice = DEVOICE + if (v3) mapOf("ʤ" to "ʧ") else mapOf("dʒ" to "tʃ")
    private val voice = devoice.entries.associate { (k, v) -> v to k } + if (v3) mapOf("ʦ" to "dz") else emptyMap()
    private val voiceless = voice.keys + "x"
    private val obstruents = devoice.keys + voiceless

    /**
     * IPA of one lowercase word. [stress] = stressed vowels (the last one is the main stress),
     * [next] = the word a preposition leans on, [finalSchwa] = the last а / я is said as ъ.
     */
    fun word(w: String, stress: IntArray, next: String? = null, finalSchwa: Boolean = false): String {
        var segs: List<Seg> = segments(w, stress, finalSchwa)
        assimilate(segs, if (next.isNullOrEmpty()) null else firstSound(next.lowercase()))
        if (v3) segs = clusters(segs)
        val main = stress.maxOrNull()
        val sb = StringBuilder()
        var vowel = 0
        for ((k, s) in segs.withIndex()) {
            if (s.vowel) {
                if (s.stressed) sb.append(if (v3 && vowel != main) 'ˌ' else 'ˈ')
                sb.append(s.sym)
                vowel++
                continue
            }
            val f = segs.getOrNull(k + 1)
            val dark = s.sym == "l" && !s.soft && !(f != null && f.vowel && (f.sym == "ɛ" || f.sym == "i"))
            sb.append(if (dark) "ɫ" else s.sym)
            if (s.soft) sb.append('ʲ')
        }
        return sb.toString()
    }

    private fun segments(w: String, stress: IntArray, finalSchwa: Boolean): List<Seg> {
        val vowels = w.count(::isVowel)
        val segs = ArrayList<Seg>()
        fun soften(): Boolean {
            val p = segs.lastOrNull() ?: return false
            if (p.vowel) return false
            if (!v3 || p.sym !in HUSH) p.soft = true
            return true
        }
        var v = 0
        var i = 0
        while (i < w.length) {
            val c = w[i]
            val di = if (i + 2 <= w.length) digraph[w.substring(i, i + 2)] else null
            if (di != null) { segs += Seg(di, false); i += 2; continue }
            // -тски, -тство: one ц, but not at a prefix (от-скоча)
            if (v3 && c == 'т' && (w.startsWith("ск", i + 1) || w.startsWith("ств", i + 1)) && !w.substring(0, i + 1).endsWith("от")) {
                segs += Seg("ʦ", false)
                i += 2
                continue
            }
            when {
                isVowel(c) -> {
                    if (c == 'ю' || c == 'я') {
                        val p = segs.lastOrNull()
                        if (p == null || p.vowel || p.sym == "j" || w[i - 1] == 'ь' || !soften()) segs += Seg("j", false)
                    }
                    val stressed = v in stress
                    v++
                    segs += Seg(if (finalSchwa && v == vowels && (c == 'а' || c == 'я')) "ɤ" else VOWEL.getValue(c), true, stressed)
                }
                c == 'ь' -> if (!soften()) segs += Seg("j", false)
                c == 'щ' -> { segs += Seg("ʃ", false); segs += Seg("t", false) }
                else -> consonant[c]?.let { segs += Seg(it, false) }
            }
            i++
        }
        return segs
    }

    /** First sound of the next word when it is an obstruent, else empty. */
    private fun firstSound(next: String): String {
        if (!v3) {
            val a = digraph[next.take(2)] ?: if (next[0] == 'щ') "ʃ" else consonant[next[0]]
            return if (a != null && a in obstruents) a else ""
        }
        val segs = segments(next, IntArray(0), false)
        assimilate(segs, "")
        val s = segs.firstOrNull() ?: return ""
        return if (!s.vowel && s.sym in obstruents) s.sym else ""
    }

    /** Voicing, right to left. [after] = first sound of the next word, empty = no effect, null = a pause. */
    private fun assimilate(segs: List<Seg>, after: String?) {
        var next = after
        for (s in segs.asReversed()) {
            if (!s.vowel && s.sym in obstruents) {
                if (next == null || next in voiceless) s.sym = devoice[s.sym] ?: s.sym
                else if (next in devoice && next != "v") s.sym = voice[s.sym] ?: s.sym
                next = s.sym
            } else next = ""
        }
    }

    private fun clusters(segs: List<Seg>): List<Seg> {
        for (k in 0 until segs.size - 1) {
            val a = segs[k]
            val b = segs[k + 1]
            if (a.vowel || b.vowel || a.soft) continue
            if (a.sym == "s" && (b.sym == "ʃ" || b.sym == "ʧ")) a.sym = "ʃ"
            else if (a.sym == "z" && (b.sym == "ʒ" || b.sym == "ʤ")) a.sym = "ʒ"
        }
        val out = ArrayList<Seg>(segs.size)
        for ((k, s) in segs.withIndex()) {
            val prev = out.lastOrNull()?.takeIf { !it.vowel }?.sym
            val next = segs.getOrNull(k + 1)
            if (next != null && !s.vowel && !s.soft && !next.vowel) {
                val afterS = prev == "s" || prev == "ʃ"
                if (s.sym == "t" && afterS && (next.sym == "n" || next.sym == "l" && prev != "ʃ")) continue
                if (s.sym == "d" && prev == "z" && (next.sym == "n" || next.sym == "d")) continue
                if (s.sym == "t" && afterS && next.sym == "t" && !next.soft) continue
            }
            out += s
        }
        return out
    }

    companion object {
        private val VOWEL = mapOf('а' to "a", 'е' to "ɛ", 'и' to "i", 'о' to "ɔ", 'у' to "u", 'ъ' to "ɤ", 'ю' to "u", 'я' to "a")
        private val CONSONANT = mapOf(
            'б' to "b", 'в' to "v", 'г' to "ɡ", 'д' to "d", 'ж' to "ʒ", 'з' to "z", 'й' to "j", 'к' to "k", 'л' to "l", 'м' to "m",
            'н' to "n", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'ф' to "f", 'х' to "x", 'ш' to "ʃ",
        )
        private val DEVOICE = mapOf("b" to "p", "d" to "t", "ɡ" to "k", "v" to "f", "z" to "s", "ʒ" to "ʃ", "dz" to "ts")
        private val HUSH = setOf("ʒ", "ʃ", "ʧ", "ʤ")

        fun isVowel(c: Char): Boolean = VOWEL.containsKey(c.lowercaseChar())
    }
}

/** The IPA characters as the numbers the voice models read. */
class GlasSymbols(symbols: List<String>) {
    private val ids = HashMap<Char, Int>().apply { symbols.forEachIndexed { i, s -> if (s.length == 1) put(s[0], i) } }

    /**
     * One sentence for the model: [ids] starts with the pad symbol, [chars] are the matching
     * characters (0 for the pad), [word] and [syllable] number the units of every token
     * (-1 = space or punctuation), [wordSpace] marks a space with words on both sides.
     */
    class Tokens(val ids: LongArray, val chars: CharArray, val word: IntArray, val syllable: IntArray, val wordSpace: BooleanArray)

    fun encode(ipa: String): Tokens {
        val text = "\u0000" + ipa.replace('-', ' ').filter { it in ids }
        val n = text.length
        val word = IntArray(n) { -1 }
        val syllable = IntArray(n) { -1 }
        var w = -1
        var nextSyllable = 0
        var i = 1
        while (i < n) {
            if (!isSound(text[i])) { i++; continue }
            var e = i
            while (e < n && isSound(text[e])) e++
            w++
            // A consonant belongs to the next vowel of its word, after the last vowel to that one
            val vowels = (i until e).filter { text[it] in VOWELS }
            for (k in i until e) {
                word[k] = w
                val v = vowels.indexOfFirst { it >= k }
                syllable[k] = nextSyllable + if (v >= 0) v else maxOf(0, vowels.size - 1)
            }
            nextSyllable += maxOf(1, vowels.size)
            i = e
        }
        val space = BooleanArray(n) { it > 0 && text[it] == ' ' && text[it - 1] !in PUNCTUATION && (it + 1 >= n || text[it + 1] !in PUNCTUATION) }
        return Tokens(LongArray(n) { if (it == 0) 0L else ids.getValue(text[it]).toLong() }, text.toCharArray(), word, syllable, space)
    }

    private fun isSound(c: Char) = c.isLetter() || c in EXTRA_SOUNDS

    companion object {
        private const val VOWELS = "aɛɔiuɤeoɪʊæɑɒʌəɚɜɝɐᵻ"
        private const val EXTRA_SOUNDS = "ˈˌːʲ"
        private const val PUNCTUATION = ".,!?;:—…\"'«»“”–()"
    }
}
