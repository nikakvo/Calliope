// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// English words of the Kitten TTS 2 voices, ported from misaki by hexgrad and kittenml by KittenML
// (https://github.com/hexgrad/misaki, https://huggingface.co/KittenML, Apache License 2.0).
package com.nikakvo.calliope.text

/**
 * Numbers, short forms and the choice between words spelled alike come from the English TinyVoca rules; the words themselves are said as
 * in the word lists these voices were trained with. A word no list has is said by the TinyVoca rules, in the symbols of these voices.
 */
internal class KittenEnglish(data: TinyData) : KittenFrontend() {
    private val rules = TinyEnglish(data)
    private val lexicon = EnglishLexicon(data.asset("kitten/en.bin"))

    /** Words with more than one pronunciation: the usual one first, "!" before the one that closes a clause. */
    private val variants = String(data.asset("kitten/en.txt"), Charsets.UTF_8).lineSequence().filter { it.isNotEmpty() }
        .associate { l -> l.split('\t').let { it[0] to it.drop(1) } }

    override fun tokens(text: String): Tokens {
        val stream = rules.normalizer.tokens(text)
        val written = stream.map { t -> t.mark?.toString() ?: t.raw.ifEmpty { t.text.ifEmpty { "x" } } }
        // From the end to the beginning: "the", "to" and "in" depend on the sound that follows, null = a pause
        var vowel: Boolean? = null
        var next = ""
        val said = ArrayList<String>()
        var i = stream.size
        while (i > 0) {
            val t = stream[--i]
            if (t.mark != null) {
                val mark = MARKS[t.mark] ?: t.mark
                said += mark.toString()
                if (mark in PAUSES) vowel = null
                continue
            }
            var first = i
            while (first > 0 && stream[first].attach && stream[first - 1].mark == null) first--
            val parts = stream.subList(first, i + 1)
            val s = if (parts.size == 1) word(t, written, i, vowel, next) else joined(parts, written, first, vowel)
            i = first
            next = stream[first].text
            if (s.isEmpty()) continue
            said += s
            s.firstOrNull { it in VOWELS || it.isLetter() && it != 'ˈ' && it != 'ˌ' }?.let { vowel = it in VOWELS }
        }
        said.reverse()
        val out = Tokens(table)
        said.forEachIndexed { k, s ->
            val opens = s == "(" || s == "“"
            val closes = s.length == 1 && s[0] in CLOSING
            // No space after an opening mark and before a closing one
            if (k > 0 && !closes && said[k - 1].let { it != "(" && it != "“" } || k > 0 && opens) add(out, " ")
            add(out, s)
        }
        return out
    }

    // ---- one word ----

    private fun word(t: EnglishToken, written: List<String>, place: Int, vowel: Boolean?, next: String): String {
        val raw = t.raw
        if (t.phones != null) return map(t.phones)
        if (t.spell) return (if (raw.length > 1) lexicon.said(raw) else null) ?: letters(t.text)
        when (t.text) {
            "a" -> return "ɐ"
            "an" -> return "ɐn"
            "am" -> return if (vowel == null) "æm" else "ɐm"
            "i" -> return "ˌI"
            "the" -> return if (vowel == true) "ði" else "ðə"
            "to" -> return when (vowel) { null -> "tu"; true -> "tʊ"; false -> "tə" }
            "in" -> return if (vowel == null) "ˈɪn" else "ɪn"
            "used" -> return if (next == "to") "jˈust" else "jˈuzd"
        }
        val capital = raw.equals(t.text, ignoreCase = true) && raw.firstOrNull()?.isUpperCase() == true
        variants[t.text]?.let { all ->
            val closing = all.firstOrNull { it[0] == '!' }
            return stressed(if (closing != null && vowel == null) closing.substring(1) else if (closing != null) all[0] else fitting(t, all, written, place), capital, raw)
        }
        return pronounce(if (raw.equals(t.text, ignoreCase = true)) raw else t.text) ?: map(rules.word(t.text))
    }

    /** The variant closest to what the rules for words spelled alike choose here. */
    private fun fitting(t: EnglishToken, all: List<String>, written: List<String>, place: Int): String {
        if (!rules.homographs.covers(t.text)) return all[0]
        val (p, ending) = rules.homographs.pronounce(t.text, written, place, t.attach)
        val want = map(if (ending) EnglishWords.plural(p) else p)
        return all.minByOrNull { distance(it, want) }!!
    }

    /** A word as written, from the lists; null when they do not have it. */
    internal fun pronounce(raw: String): String? {
        val low = raw.lowercase()
        val s = lexicon.said(raw) ?: lexicon.said(low) ?: if (low.endsWith("s'")) lexicon.said(low.dropLast(1) + "s") ?: lexicon.said(low.dropLast(1)) else null
        if (s != null) return stressed(s, raw != low, raw)
        return (stem(low, "s") ?: stem(low, "ed") ?: stem(low, "ing"))?.let { stressed(it, raw != low, raw) }
    }

    /** "walks", "walked" and "walking" from "walk". */
    private fun stem(w: String, ending: String): String? {
        fun has(s: String) = s.takeIf { it.isNotEmpty() && lexicon.has(it) }
        val stem = when {
            ending == "s" && w.length > 2 && w.endsWith("s") -> (if (w.endsWith("ss")) null else has(w.dropLast(1)))
                ?: (if (w.endsWith("'s") || w.length > 4 && w.endsWith("es") && !w.endsWith("ies")) has(w.dropLast(2)) else null)
                ?: if (w.length > 4 && w.endsWith("ies")) has(w.dropLast(3) + "y") else null
            ending == "ed" && w.length > 3 && w.endsWith("d") -> (if (w.endsWith("dd")) null else has(w.dropLast(1)))
                ?: if (w.length > 4 && w.endsWith("ed") && !w.endsWith("eed")) has(w.dropLast(2)) else null
            ending == "ing" && w.length > 4 && w.endsWith("ing") -> (if (w.length > 5) has(w.dropLast(3)) else null) ?: has(w.dropLast(3) + "e")
                ?: if (w.length > 5 && doubled.containsMatchIn(w)) has(w.dropLast(4)) else null
            else -> null
        } ?: return null
        val s = lexicon.said(stem) ?: return null
        val flap = s.length > 1 && s.last() == 't' && s[s.length - 2] in BEFORE_FLAP
        return when (ending) {
            "s" -> plural(s)
            "ed" -> if (s.last() in "pkfθʃsʧ") s + "t" else if (s.last() == 'd') s + "ᵻd" else if (s.last() != 't') s + "d" else if (flap) s.dropLast(1) + "Tᵻd" else s + "ᵻd"
            else -> if (flap) s.dropLast(1) + "Tɪŋ" else s + "ɪŋ"
        }
    }

    private fun plural(s: String) = s + if (s.last() in "ptkfθ") "s" else if (s.last() in "szʃʒʧʤ") "ᵻz" else "z"

    /** Letter by letter; the last one carries the main stress. */
    private fun letters(w: String): String {
        val low = w.lowercase()
        val s = low.removeSuffix("'s").mapNotNull { lexicon.said(it.uppercase()) }.joinToString("").replace('ˈ', 'ˌ')
        val at = s.lastIndexOf('ˌ')
        val all = if (at < 0) s else s.substring(0, at) + 'ˈ' + s.substring(at + 1)
        return if (low.endsWith("'s") && all.isNotEmpty()) plural(all) else all
    }

    /** Words with a hyphen: as one word when a list has it, else its parts, not all of them with a main stress. */
    private fun joined(parts: List<EnglishToken>, written: List<String>, from: Int, vowel: Boolean?): String {
        if (parts.none { it.spell || it.phones != null }) lexicon.said(parts.joinToString("-") { it.text })?.let { return it }
        val said = Array(parts.size) { "" }
        var follows = vowel
        for (k in parts.indices.reversed()) {
            said[k] = word(parts[k], written, from + k, follows, "")
            said[k].firstOrNull { it.isLetter() && it != 'ˈ' && it != 'ˌ' }?.let { follows = it in VOWELS }
        }
        val order = said.indices.filter { said[it].isNotEmpty() }
        val weak = if (order.size == 2 && parts[order[0]].text.length == 1) listOf(order[1])
        else if (order.size < 2 || order.count { 'ˈ' in said[it] } <= (order.size + 1) / 2) emptyList()
        else order.sortedWith(compareBy({ 'ˈ' in said[it] }, { weight(said[it]) }, { it })).take(order.size / 2)
        for (k in weak) if ('ˈ' in said[k]) said[k] = said[k].replace("ˌ", "").replace('ˈ', 'ˌ')
        return said.joinToString("")
    }

    companion object {
        internal const val VOWELS = "AIOQWYaiuæɑɒɔəɛɜɪʊʌᵻᵊɐ"
        private const val PAUSES = ";:,.!?—…"
        private const val CLOSING = ";:,.!?…\")”"
        private const val BEFORE_FLAP = "AIOWYiuæɑəɛɪɹʊʌ"
        private val MARKS = mapOf('\'' to '"')
        private val doubled = Regex("([bcdgklmnprstvxz])\\1ing$|cking$")

        /** In the order of the codes in en.bin, see kitten_en.py. */
        private const val SYMBOLS = "ˈˌAIOWYTæðŋɑɔəɛɜɡɪɹʃʊʌʒʤʧθᵊᵻbdfhijklmnpstuvwzɐ"

        private fun EnglishLexicon.said(word: String): String? = codes(word)?.map { SYMBOLS[it] }?.joinToString("")

        private fun weight(s: String) = s.sumOf { if (it in "AIOQWYʤʧ") 2.toInt() else 1 }

        /** A word with a capital has at least a second stress, one in capitals a main one. */
        private fun stressed(s: String, capital: Boolean, raw: String): String {
            if (!capital) return s
            val main = raw.length > 1 && raw == raw.uppercase()
            if ('ˈ' in s) return s
            if ('ˌ' in s) return if (main) s.replace('ˌ', 'ˈ') else s
            val at = s.indexOfFirst { it in VOWELS }
            return if (at < 0) s else s.substring(0, at) + (if (main) 'ˈ' else 'ˌ') + s.substring(at)
        }

        /** Sounds of the TinyVoca voice that these voices write in another way. */
        private val SOUNDS = ("tʃ=ʧ dʒ=ʤ ɾ=T ʔ=t ɚ=əɹ iː=i ɑː=ɑ ɔː=ɔ uː=u ɜː=ɜɹ eɪ=A aɪ=I ɔɪ=Y oʊ=O aʊ=W oː=ɔ ɑːɹ=ɑɹ ɔːɹ=ɔɹ oːɹ=ɔɹ aɪɚ=Iəɹ aɪə=Iə əl=ᵊl n̩=ᵊn")
            .split(' ').associate { it.substringBefore('=') to it.substringAfter('=') }

        internal fun map(phones: List<Phone>): String = phones.joinToString("") { p ->
            (if (p.stress == 1) "ˈ" else if (p.stress == 2) "ˌ" else "") + (SOUNDS[p.name] ?: p.name)
        }

        /** Number of characters to change. */
        private fun distance(a: String, b: String): Int {
            var row = IntArray(b.length + 1) { it }
            for (i in a.indices) {
                val now = IntArray(b.length + 1)
                now[0] = i + 1
                for (j in b.indices) now[j + 1] = minOf(now[j] + 1, row[j + 1] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
                row = now
            }
            return row[b.length]
        }
    }
}
