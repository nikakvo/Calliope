// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Vietnamese front end of the TinyVoca voices, ported from g2p.py of tiny-voca-vi by datmt
// (https://github.com/datmt/tiny-voca-vi, Apache License 2.0). The English words come from the
// CMU Pronouncing Dictionary. Literal port: the parity test compares it line by line with the original.
package com.nikakvo.calliope.text

import java.text.Normalizer as Unicode
import com.nikakvo.calliope.text.VietnameseTables as T

/** Northern (Hanoi) Vietnamese. The stress input is the place in the syllable + 4 * tone + 32 * level in a foreign word. */
internal class TinyVietnamese(data: TinyData) : TinyFrontend(TinyTables.vi) {
    private val normalizer = VietnameseNormalizer(EnglishInVietnamese(data.asset("vi/english.txt")))

    /** The model takes 256 tokens. */
    override val maxTokens get() = 200

    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        var word = false
        var tied = false // the syllable before belongs to the same foreign word
        for (m in PIECE.findAll(normalizer.normalize(text))) {
            val (mark, syllable, tie, punct) = m.destructured
            if (punct.isNotEmpty()) {
                out.add(punct, OTHER)
                word = false
                tied = false
                continue
            }
            if (word) out.add(SP, OTHER + if (tied) 32 * GAP else 0)
            val level = if (tied || tie.isNotEmpty()) when (mark) { "↑" -> 1; "→" -> 0; "↓" -> 3; else -> if (tie.isNotEmpty()) 2 else 5 } else 0
            tied = tie.isNotEmpty()
            for ((sound, tone, place) in VietnameseSounds.syllable(syllable)) if (sound in table.ids) out.add(sound, place + 4 * tone + 32 * level)
            word = true
        }
        return out
    }

    private companion object {
        const val OTHER = 3
        const val GAP = 4
        val PIECE = Regex("([↑↓→]?)([A-Za-zÀ-ỹ]+)(‿?)|([,.;:!?—])")
    }
}

/** English words respelled in Vietnamese: sorted lines "word=syllables", searched in place. */
internal class EnglishInVietnamese(private val data: ByteArray) {
    operator fun get(word: String): String? {
        val key = "$word=".toByteArray()
        var lo = 0
        var hi = data.size
        while (lo < hi) {
            var line = (lo + hi) / 2
            while (line > lo && data[line - 1] != LF) line--
            var end = line
            while (data[end] != LF) end++
            val c = compare(line, end, key)
            if (c == 0) return String(data, line + key.size, end - line - key.size, Charsets.UTF_8)
            if (c < 0) lo = end + 1 else hi = line
        }
        return null
    }

    /** 0 when the line begins with [key]. */
    private fun compare(from: Int, to: Int, key: ByteArray): Int {
        for (i in key.indices) {
            if (from + i >= to) return -1
            val c = (data[from + i].toInt() and 0xFF) - (key[i].toInt() and 0xFF)
            if (c != 0) return c
        }
        return 0
    }

    private companion object { const val LF = '\n'.code.toByte() }
}

/** From the spelling of a syllable to its sounds. */
internal object VietnameseSounds {
    private val TONES = mapOf('\u0300' to 2, '\u0301' to 3, '\u0309' to 4, '\u0303' to 5, '\u0323' to 6)
    private fun pairs(s: String) = s.split(' ').map { it.substringBefore('=') to it.substringAfter('=') }
    private val ONSETS = pairs("ngh=ŋ ng=ŋ nh=ɲ ch=tɕ tr=tɕ th=tʰ ph=f kh=x gh=ɣ gi=z qu=kw b=b m=m v=v t=t đ=d n=n l=l s=s x=s d=z r=z c=k k=k g=ɣ h=h p=p")
    private val CODAS = pairs("ng=ŋ nh=ɲ ch=c m=m n=n p=p t=t c=k")
    private val NUCLEUS = pairs("i=i y=i ê=e e=ɛ ư=ɯ ơ=ɤ â=ə a=aː ă=a u=u ô=o o=ɔ ia=iə iê=iə ya=iə yê=iə ưa=ɯə ươ=ɯə ua=uə uô=uə").toMap()
    private const val VOWELS = "aăâeêioôơuưy"
    private val WITH_J = "ai ay ây oi ôi ơi ui ưi".split(' ').toSet()
    private val WITH_W = "ao au âu eo êu iu ưu".split(' ').toSet()
    private val BEFORE_J = "a ă â o ô ơ u ư iê ươ uô".split(' ').toSet()

    /** Loanwords: sound, tone, place. */
    private val LOANS = mapOf(
        "internet" to "i11 n12 t10 ɤ11 n30 ɛ31 t32", "email" to "i11 m10 e11 w12", "video" to "v10 i11 d10 e11 o11", "ai" to "aː11 j12",
    ).mapValues { (_, v) -> v.split(' ').map { Triple(it.dropLast(2), it[it.length - 2] - '0', it.last() - '0') } }

    /** The syllable in small letters without its tone, and the tone (1 = level). */
    fun stripTone(s: String): Pair<String, Int> {
        var tone = 1
        val kept = StringBuilder()
        for (c in Unicode.normalize(s.lowercase(), Unicode.Form.NFD)) TONES[c]?.let { tone = it } ?: kept.append(c)
        return Unicode.normalize(kept, Unicode.Form.NFC) to tone
    }

    fun syllable(raw: String): List<Triple<String, Int, Int>> {
        val low = Unicode.normalize(raw.lowercase(), Unicode.Form.NFC)
        LOANS[low]?.let { return it }
        val (base, tone) = stripTone(low)
        if (base.isEmpty()) return emptyList()
        val out = ArrayList<Triple<String, Int, Int>>()
        var rest = base
        var w = false
        if (rest == "gi" || rest.startsWith("gi") && rest.length > 2 && rest[2] !in VOWELS) {
            out += Triple("z", tone, 0)
            rest = "i" + rest.substring(2)
        } else if (rest.startsWith("giê")) {
            out += Triple("z", tone, 0)
            rest = "iê" + rest.substring(3)
        } else ONSETS.firstOrNull { rest.startsWith(it.first) }?.let { (letters, sound) ->
            rest = rest.substring(letters.length)
            if (sound == "kw") {
                out += Triple("k", tone, 0)
                w = rest.isNotEmpty() && rest[0] in VOWELS
                if (!w) rest = "u$rest"
            } else out += Triple(sound, tone, 0)
        }
        if (rest.isEmpty()) return out
        var coda = CODAS.firstOrNull { rest.endsWith(it.first) && rest.length > it.first.length }?.let { rest = rest.dropLast(it.first.length); it.second }
        if (!w && rest.length >= 2 && (rest[0] == 'o' && rest[1] in "aăe" || rest[0] == 'u' && rest[1] in "âêơy")) {
            w = true
            rest = rest.substring(1)
        }
        if (coda == null && rest.length >= 2) when {
            rest == "iêu" || rest == "yêu" -> { rest = "iê"; coda = "w" }
            rest == "ươi" -> { rest = "ươ"; coda = "j" }
            rest == "ươu" -> { rest = "ươ"; coda = "w" }
            rest == "uôi" -> { rest = "uô"; coda = "j" }
            rest == "uyê" -> {}
            rest in WITH_J -> { coda = "j"; rest = if (rest == "ay") "ă" else rest.dropLast(1) }
            rest.last() == 'i' || rest.last() == 'y' -> if (rest.dropLast(1) in BEFORE_J) { coda = "j"; rest = rest.dropLast(1) }
            rest in WITH_W -> { coda = "w"; rest = if (rest == "au") "ă" else rest.dropLast(1) }
            rest == "uya" -> { w = true; rest = "iê" }
        }
        if (w) out += Triple("w", tone, 1)
        val nucleus = if (rest == "a" && (coda == "ɲ" || coda == "c")) "ɛ" else NUCLEUS[rest]
        if (nucleus != null) out += Triple(nucleus, tone, 1) else for (c in rest) NUCLEUS[c.toString()]?.let { out += Triple(it, tone, 1) }
        coda?.let { out += Triple(it, tone, 2) }
        return out
    }
}

/** Numbers, dates, money, units, short forms and foreign words in Vietnamese syllables. "‿" ties the syllables of one foreign word, "↑→↓" is their stress. */
internal class VietnameseNormalizer(private val lexicon: EnglishInVietnamese) {
    fun normalize(text: String): String {
        var s = Unicode.normalize(text, Unicode.Form.NFC)
        s = s.replace(ETH_UPPER, "Đ").replace(ETH_LOWER, "đ").replace(INVISIBLE, "")
        s = pauses(s).replace("–", "—").replace("“", "").replace("”", "").replace("\"", "")
        s = s.on(DATE) { g(1).ifEmpty { "ngày " } + "${words(g(2))} tháng ${words(g(3))} năm ${words(g(4))}" }
        s = symbols(s)
        s = s.on(PERCENT) { words(g(1)) + part(g(2)) + " phần trăm" }
        s = s.on(DONG) { words(g(1)) + part(g(2)) + " đồng" }
        s = s.on(DECIMAL) { words(g(1)) + part(g(2)) }
        s = s.on(WHOLE) { value.replace(".", "").let { if (it.length > 12) digits(it) else words(it) } }
        return foreign(s).replace(SPACES, " ").trim()
    }

    // ---- Numbers ----

    private fun digits(s: String) = s.map { DIGITS[it - '0'] }.joinToString(" ")
    private fun words(raw: String) = raw.replace(".", "").let { d -> d.toLongOrNull()?.let(::words) ?: digits(d) }
    private fun part(fraction: String) = if (fraction.isEmpty()) "" else " phẩy " + fraction(fraction)
    private fun fraction(d: String) = if (d.startsWith("0") || d.length > 2) digits(d) else words(d.toLong())

    private fun words(n: Long): String {
        fun with(head: String, rest: Long, r: (Long) -> String) = if (rest == 0L) head else head + " " + r(rest)
        return when {
            n < 10 -> DIGITS[n.toInt()]
            n < 20 -> with("mười", n - 10) { if (it == 5L) "lăm" else DIGITS[it.toInt()] }
            n < 100 -> with(DIGITS[(n / 10).toInt()] + " mươi", n % 10) { when (it) { 1L -> "mốt"; 4L -> "tư"; 5L -> "lăm"; else -> DIGITS[it.toInt()] } }
            n < 1000 -> with(DIGITS[(n / 100).toInt()] + " trăm", n % 100) { if (it < 10) "linh " + DIGITS[it.toInt()] else words(it) }
            else -> {
                val (scale, name) = if (n >= 1_000_000_000) 1_000_000_000L to "tỷ" else if (n >= 1_000_000) 1_000_000L to "triệu" else 1000L to "nghìn"
                with(words(n / scale) + " " + name, n % scale) { if (it < 10) "không trăm linh " + DIGITS[it.toInt()] else if (it < 100) "không trăm " + words(it) else words(it) }
            }
        }
    }

    // ---- Marks and signs ----

    private fun small(s: String) = s.isNotEmpty() && s.lowercase() == s && s.uppercase() != s

    /** Lines, brackets and dashes as marks the voice pauses at. */
    private fun pauses(text: String): String {
        var s = text.replace("\r\n", "\n").replace("\r", "\n").trim()
        s = s.replace(BULLET, "•").removePrefix("•")
        s = s.on(LINE) {
            val next = g(3)
            if (g(1) in ".,;:?!—…") g(1) + " " + next
            else g(1) + (if (small(next) && g(2).count { it == '\n' } == 1 && '•' !in g(2)) " " else ". ") + next
        }
        s = s.replace("•", " ")
        s = s.replace(AND_SO_ON, "vân vân")
        s = s.on(DOTS) { if (g(2).isEmpty()) "." else (if (small(g(2))) ", " else ". ") + g(2) }
        s = s.on(INITIAL) { g(1) + " " }
        s = s.replace(DASH, "—")
        s = s.on(RANGE) {
            val a = g(1).replace(".", "").replace(",", ".").toDoubleOrNull()
            val b = g(2).replace(".", "").replace(",", ".").toDoubleOrNull()
            if (a != null && b != null && a < b) g(1) + " đến " + g(2) else value
        }
        s = s.replace(OPENING, ", ").replace(CLOSING, ",")
        s = s.on(SPACE_MARK) { g(1) }
        s = s.replace(COMMAS, ",")
        s = s.on(COMMA_MARK) { g(1) }
        s = s.on(MARK_COMMA) { g(1) }
        return s.replace(TIGHT_COMMA, ", ").replace(LEADING, "")
    }

    /** Money signs, times, units and slashes; the numbers stay. */
    private fun symbols(text: String): String {
        var s = text.on(CURRENCY_BEFORE) {
            val n = if (ENGLISH_NUMBER.matches(g(2))) g(2).replace(",", "\u0000").replace(".", ",").replace("\u0000", ".") else g(2)
            n + g(3) + " " + T.symbolCurrency[g(1)]
        }
        s = s.on(CURRENCY_AFTER) { " " + T.symbolCurrency[g(1)] }
        s = s.on(CURRENCY_PAIR) { T.currency[g(1)] + " " + T.currency[g(2)] }
        s = s.on(SLASH) {
            val a = g(1)
            val b = g(2)
            if (a !in T.units && a !in T.currency && a !in BEFORE_SLASH || "$a/$b" in T.units) value
            else a + (if (a in T.units) " trên " else " một ") + (T.units[b] ?: T.english[b] ?: b)
        }
        s = s.on(TIME) { g(1) + " giờ" + if (g(2).isNotEmpty() && g(2).toInt() != 0) " " + g(2) else "" }
        s = s.on(UNIT) { " " + T.units[g(1)] }
        s = s.on(POINT) { g(1) + " chấm " + fraction(g(2)) }
        s = s.replace(LETTER_DIGIT, " ")
        s = s.replace(HCM, T.abbreviations.getValue("TPHCM"))
        return s.on(TITLE) { T.abbreviations[g(1)] + " " }
    }

    // ---- Words ----

    private fun isSyllable(w: String) = SYLLABLE.find(VietnameseSounds.stripTone(w).first) != null
    private fun isUpper(w: String) = w.any { it.isUpperCase() } && w.none { it.isLowerCase() }
    private fun tie(s: String) = if (' ' !in s) s else s.map { when (it) { ' ' -> '‿'; '\'' -> '↑'; '-' -> '→'; '`' -> '↓'; else -> it } }.joinToString("")

    private fun foreign(text: String): String {
        val s = text.replace(GENITIVE, "").replace(NOT, "")
        val shouting = s.none { it.isLowerCase() }
        return s.on(WORD) { one(value, shouting) }
    }

    private fun one(w: String, shouting: Boolean): String {
        if (!(shouting && isSyllable(w))) (T.currency[w] ?: T.abbreviations[w])?.let { return it }
        val low = w.lowercase()
        if (low in T.english) return known(low)!!
        lexicon[low]?.let { if (!(isUpper(w) && w.length <= 3 && !isSyllable(w))) return tie(it) }
        if (isUpper(w) && w.length <= 6 && !isSyllable(w)) {
            val r = if (w.length >= 4) respell(w) else null
            if (r != null && r.second) return r.first
            return low.map { T.letters[VietnameseSounds.stripTone(it.toString()).first] ?: it.toString() }.joinToString(" ")
        }
        val parts = CAMEL.findAll(w).map { it.value }.toList()
        if (parts.size > 1 && w.length > 4 && parts.joinToString("") == w && parts.all { it.length > 1 }) {
            return parts.joinToString(" ") { T.abbreviations[it] ?: english(it.lowercase()) ?: unknown(it) }
        }
        return unknown(w)
    }

    private fun unknown(w: String): String {
        if (w.length < 2 || isSyllable(w)) return w
        inParts(w.lowercase())?.let { return it }
        respell(w)?.let { return it.first }
        val names = w.lowercase().map { T.letters[VietnameseSounds.stripTone(it.toString()).first] }
        return if (w.length <= 4 && names.none { it == null }) names.joinToString(" ") else w
    }

    /** The words the maker wrote by hand, with their stress. */
    private fun known(low: String): String? {
        val v = T.english[low]
        if (v == null || ' ' !in v || low in T.noStress) return v
        if (v.any { it in "'`-" }) return tie(v)
        val syllables = v.split(' ')
        val weak = syllables.mapIndexed { i, x -> i + 1 < syllables.size && (x == "sờ" || WEAK.containsMatchIn(x) && syllables[i + 1][0] in "lr") }
        for ((i, x) in syllables.withIndex()) {
            val last = i + 1 == syllables.size && x.last() in "ờồ"
            if (!weak[i] && VietnameseSounds.stripTone(x).second.let { it != 1 && it != 3 } && !(last || x.endsWith("ần") || x.endsWith("ừn"))) return v
        }
        return stressed(syllables, weak)
    }

    private fun english(low: String) = known(low) ?: lexicon[low]?.let(::tie)

    /** "José", or two known words in one ("livescore"). */
    private fun inParts(low: String): String? {
        if (low.length >= 4 && low.last().code < 128 && VietnameseSounds.stripTone(low).first.none { it in "ăâđêôơư" }) {
            val plain = Unicode.normalize(low, Unicode.Form.NFD).filter { it !in '\u0300'..'\u036F' }
            if (plain != low) english(plain)?.let { return it }
        }
        if (low.length < 7 || low.any { it !in 'a'..'z' }) return null
        var best = 0
        var out: String? = null
        for (i in 3 until low.length - 2) {
            val short = minOf(i, low.length - i)
            if (short <= best) continue
            val (a, b) = low.substring(0, i) to low.substring(i)
            if (listOf(a, b).any { it.length <= 3 && it !in T.shortParts }) continue
            out = (english(a) ?: continue) + " " + (english(b) ?: continue)
            best = short
        }
        return out
    }

    /** Latin rule: the second-last syllable if it is heavy, else the one before it. */
    private fun stressed(syllables: List<String>, weak: List<Boolean>): String {
        val full = syllables.indices.filter { !weak[it] }
        if (syllables.size < 2 || full.isEmpty()) return syllables.joinToString(" ")
        var k = 0
        if (full.size > 2) {
            k = full.size - 2
            if (VietnameseSounds.stripTone(syllables[full[k]]).first.replaceFirst(ONSET, "").length < 2) k--
        }
        return tie(syllables.mapIndexed { i, x -> (if (weak[i]) "`" else if (i == full[k]) "'" else "") + x }.joinToString(" "))
    }

    private fun addTone(syllable: String, tone: Int): String {
        if (tone < 2) return syllable
        var vs = syllable.indices.filter { syllable[it] in VOWELS }
        if (syllable.startsWith("qu") && vs.size > 1) vs = vs.drop(1)
        var i = vs[0]
        for (j in vs) if (syllable[j] in "ăâêôơư") i = j
        if (vs.size > 1 && syllable[vs[0]] in "ou" && syllable[vs[1]] in "aey" && i == vs[0]) i = vs[1]
        return Unicode.normalize(syllable.substring(0, i + 1) + TONE_MARKS[tone - 2] + syllable.substring(i + 1), Unicode.Form.NFC)
    }

    private class Letter(val base: String, val tone: Int)
    private class Segment(val vowel: Boolean, val text: String, val tone: Int)
    private class Part(val onset: String, var nucleus: String, var coda: String, val tone: Int, val weak: Boolean = false)

    /** A foreign word cut into syllables, each in Vietnamese spelling; true when every consonant found its place. */
    private fun respell(word: String): Pair<String, Boolean>? {
        fun vowel(s: String) = s in VOWELS
        var letters = ArrayList<Letter>()
        for (c in Unicode.normalize(word.lowercase(), Unicode.Form.NFC)) {
            var (base, tone) = VietnameseSounds.stripTone(c.toString())
            if (base !in T.foreignOnset && !vowel(base)) base = BASES[base] ?: Unicode.normalize(base, Unicode.Form.NFD).take(1)
            if (vowel(base)) letters += Letter(base, tone) else if (base in T.foreignOnset) letters += Letter(base, 1)
        }
        val plain = letters.joinToString("") { it.base }
        if (letters.size > 3 && letters.last().tone == 1 && SILENT_E.containsMatchIn(plain) && plain.dropLast(1).any { it in VOWELS }) letters.removeAt(letters.lastIndex)
        letters = letters.filterIndexedTo(ArrayList()) { i, c -> !(i > 0 && c.base == letters[i - 1].base && !vowel(c.base)) }
        val text = letters.joinToString("") { it.base }
        val n = text.length
        fun vowelAt(i: Int) = i < n && text[i] in VOWELS

        var segments = ArrayList<Segment>()
        var i = 0
        while (i < n) {
            val c = text[i]
            if (c in VOWELS && !(c == 'y' && vowelAt(i + 1) && (segments.isEmpty() || segments.last().vowel))) {
                val two = text.substring(i, minOf(n, i + 2))
                val pair = two.length == 2 && two in T.foreignVowels && !(two[1] in "wy" && vowelAt(i + 2)) && !(two == "ie" && i + 2 < n) && !(two == "ea" && i + 2 == n)
                val size = if (pair) 2 else 1
                segments += Segment(true, T.foreignVowels.getValue(text.substring(i, i + size)), letters.subList(i, minOf(letters.size, i + size)).maxOf { it.tone })
                i += size
                continue
            }
            var unit = (4 downTo 1).firstNotNullOfOrNull { size -> if (i + size <= n) text.substring(i, i + size).takeIf { it in T.foreignOnset } else null } ?: text.substring(i, i + 1)
            if (unit == "qu" && !vowelAt(i + 2)) unit = "q"
            if (unit == "gi" && !vowelAt(i + 2)) unit = "g"
            if (unit == "c" && i + 1 < n && text[i + 1] in "eêiy") unit = "ç"
            segments += Segment(false, unit, 1)
            i += unit.length
        }
        val vowels = segments.count { it.vowel }
        if (vowels == 0) return null
        // Marks in longer foreign words are no Vietnamese tones
        if (vowels > 1) segments = segments.mapTo(ArrayList()) { Segment(it.vowel, it.text, 1) }

        var clean = true
        val out = ArrayList<Part>()
        var pending = ArrayList<String>()
        for (seg in segments) {
            if (!seg.vowel) { pending += seg.text; continue }
            val onset = pending.removeLastOrNullCompat() ?: ""
            val before = out.lastOrNull()
            if (pending.isNotEmpty() && before != null && before.coda.isEmpty()) {
                before.coda = T.foreignCoda[pending.removeAt(0)] ?: ""
                if (before.coda.isEmpty()) clean = false
                if (before.coda in NASAL && onset != "r" && onset != "l") { // Windsor -> uyn sô
                    val rest = pending.filterTo(ArrayList()) { it != "d" && it != "t" && it != "p" }
                    clean = clean && rest.size == pending.size
                    pending = rest
                }
            }
            // What is left gets a weak vowel (Brazil -> bờ ra)
            for (u in pending) {
                val o = T.foreignOnset.getValue(u)
                out += if (o == "y") Part("", "i", "", 1) else if (o == "w") Part("", "u", "", 1) else Part(if (o == "k") "c" else o, "ơ", "", 2, true)
                clean = false
            }
            pending = ArrayList()
            var o = if (onset.isEmpty()) "" else T.foreignOnset.getValue(onset)
            var v = seg.text
            if (o == "y") {
                if (v != "i") out += Part("", "i", "", 1)
                o = ""
            } else if (o == "w") {
                val glide = GLIDES[v]
                o = if (glide != null) "" else "v"
                v = glide ?: v
            } else if (o == "g" && v[0] in "eêi") o = "gh"
            else if (o == "qu" && v[0] == 'u') o = "k"
            out += Part(o, v, "", seg.tone)
        }
        if (pending.isNotEmpty()) {
            val first = pending.removeAt(0)
            val last = out.last()
            if (first == "r" && last.nucleus == "ê") last.nucleus = "ơ" // -er
            else if (first != "r") {
                last.coda = T.foreignCoda[first] ?: ""
                clean = clean && last.coda.isNotEmpty()
            }
            if (pending.isNotEmpty()) clean = false
        }
        val syllables = out.map { p ->
            var v = p.nucleus
            var c = p.coda
            if (c.isNotEmpty()) {
                if (v.length == 1 || v == "oa" || v == "oe" || v == "uy") {
                    v = T.foreignClosed[v] ?: v
                    if (v.last() in "iy" || v == "ê") c = if (c == "ng") "nh" else if (c == "c") "ch" else c
                    else if (c == "nh" && v.last() !in "ae") c = "n"
                } else { c = ""; clean = false }
            }
            addTone(p.onset + v + c, if (c in STOPS && p.tone != 3 && p.tone != 6) 3 else p.tone)
        }
        return stressed(syllables, out.map { it.weak }) to clean
    }

    private fun ArrayList<String>.removeLastOrNullCompat(): String? = if (isEmpty()) null else removeAt(size - 1)

    private companion object {
        val DIGITS = "không một hai ba bốn năm sáu bảy tám chín".split(' ')
        const val VOWELS = "aăâeêioôơuưy"
        const val TONE_MARKS = "\u0300\u0301\u0309\u0303\u0323"
        val BASES = mapOf("ø" to "o", "æ" to "e", "œ" to "e", "ß" to "s", "ł" to "l", "ð" to "đ", "þ" to "t", "ı" to "i")
        val GLIDES = mapOf("a" to "oa", "ai" to "oai", "ê" to "oe", "i" to "uy", "u" to "u", "ây" to "uây")
        val NASAL = setOf("m", "n", "ng")
        val STOPS = setOf("p", "t", "c", "ch")
        val BEFORE_SLASH = setOf("đ", "đồng", "la", "rô", "Anh", "yên", "tệ")

        // The classes are written out: \w, \s and \b differ between Python, the JVM and Android
        const val L = "A-Za-zÀ-ỹ"
        const val S = "\\t-\\r\\u001C-\\u0020\\u0085\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000"
        const val W = "\\p{L}\\p{N}_"
        const val NUM = "[0-9]+(?:[.,][0-9]+)*"
        const val GROUPED = "[0-9]+(?:\\.[0-9]{3})*"
        const val MAG = "(?:nghìn|ngàn|triệu|tỷ|tỉ)"
        fun alt(keys: Collection<String>) = keys.sortedWith(compareByDescending<String> { it.length }.thenBy { it }).joinToString("|") { k -> k.replace("$", "\\$") }
        val MONEY = T.symbolCurrency.keys.joinToString("") { it.replace("$", "\\$") }

        val ETH_UPPER = Regex("[\u00D0\u0189]")
        val ETH_LOWER = Regex("[\u00F0\u0256]")
        val INVISIBLE = Regex("[\u00AD\u200B-\u200D\u2060\uFEFF]")
        val SPACES = Regex("[$S]+")

        val BULLET = Regex("(?:^|(?<=\\n))[ \\t]*[-*•+–—][ \\t]+")
        val LINE = Regex("([^$S•])([ \\t]*\\n[$S•]*)([^$S•])")
        val AND_SO_ON = Regex("(?<![$L])[vV]\\.[$S]?[vV]\\.?(?![$L])")
        val DOTS = Regex("(?:…|\\.{2,})([$S]*)([^$S]?)")
        val INITIAL = Regex("(?<![$L])([A-ZĐ])\\.(?=[$S]?[A-ZĐ])")
        val DASH = Regex("(?<=[$S])[-–—](?=[$S])")
        val RANGE = Regex("(?<![$W.,/–—-])($NUM)[$S]?[-–][$S]?($NUM)(?![$W/–—-]|[.,][0-9])")
        val OPENING = Regex("[$S]*[(\\[{][$S]*")
        val CLOSING = Regex("[$S]*[)\\]}]")
        val SPACE_MARK = Regex("[$S]+([,.;:?!])")
        val COMMAS = Regex(",(?:[$S]*,)+")
        val COMMA_MARK = Regex(",[$S]*([.;:?!—])")
        val MARK_COMMA = Regex("([.;:?!—])[$S]*,")
        val TIGHT_COMMA = Regex(",(?=[^${S}0-9])")
        val LEADING = Regex("^[,$S]+")

        val DATE = Regex("([nN][gG][àÀ][yY][$S]+)?(?<![$W])([0-9]{1,2})/([0-9]{1,2})/([0-9]{4})(?![$W])")
        val PERCENT = Regex("(?<![$W])($GROUPED)(?:,([0-9]+))?%")
        val DONG = Regex("(?<![0-9.,])($GROUPED)(?:,([0-9]+))?[$S]?(?:đ|VND|VNĐ)(?![$L])")
        val DECIMAL = Regex("(?<![$W])($GROUPED),([0-9]+)(?![$W])")
        val WHOLE = Regex("(?<![$W])[0-9]{1,3}(?:\\.[0-9]{3})+(?![$W])|(?<![$W])[0-9]+(?![$W])")

        val CURRENCY_BEFORE = Regex("(?:US)?([$MONEY])[$S]?($NUM)([$S]$MAG(?:[$S]$MAG)*(?![$L]))?")
        val ENGLISH_NUMBER = Regex("[0-9]{1,3}(?:,[0-9]{3})+(?:\\.[0-9]{1,2})?")
        val CURRENCY_AFTER = Regex("(?<=[0-9])[$S]?([$MONEY])")
        val CURRENCY_PAIR = Regex("(?<![$L])(${alt(T.currency.keys)})[$S]?/[$S]?(${alt(T.currency.keys)})(?![$L])")
        val SLASH = Regex("([$L°²³\\$€£¥₫]+)[$S]?/[$S]?(${alt(T.units.keys + T.english.keys + T.perWords)})(?![${L}0-9²³])")
        val TIME = Regex("(?<![0-9.,])([0-9]{1,2})[hg]([0-9]{2})?(?![${L}0-9])")
        val UNIT = Regex("(?<=[0-9])[$S]?(${alt(T.units.keys)})(?![${L}0-9²³])")
        val POINT = Regex("(?<![0-9])(?<![0-9]\\.)([0-9]+)\\.([0-9]{1,2})(?![0-9.,])")
        val LETTER_DIGIT = Regex("(?<=[A-Za-zĐ])-?(?=[0-9])|(?<=[0-9])(?=[A-Za-zĐ])")
        val HCM = Regex("(?<![$L])TP\\.?[$S]?HCM(?![$L])")
        val TITLE = Regex("(?<![$L])(TP|Tp|PGS|GS|TS|ThS|BS|KTS|LS|NSND|NSƯT)\\.[$S]?(?=[$L])")

        val WORD = Regex("[$L]+")
        val GENITIVE = Regex("(?<=[A-Za-z])[’'][sS](?![$L])")
        val NOT = Regex("(?<=[nN])[’'](?=[tT](?![$L]))")
        val CAMEL = Regex("[A-ZĐ]?[^A-ZĐ]+|[A-ZĐ]+(?![^A-ZĐ])")
        val SYLLABLE = Regex(T.SYLLABLE)
        val SILENT_E = Regex(T.SILENT_E)
        val WEAK = Regex("(?:[bcgđp]|ph|th)ờ$")
        val ONSET = Regex("^(?:qu|gi(?=[$VOWELS])|[^$VOWELS]*)")

        class Hit(private val m: MatchResult) {
            val value get() = m.value
            fun g(i: Int) = m.groups[i]?.value ?: ""
        }

        inline fun String.on(r: Regex, crossinline f: Hit.() -> String) = r.replace(this) { Hit(it).f() }
    }
}
