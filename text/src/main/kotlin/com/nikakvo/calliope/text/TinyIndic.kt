// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Text rules of the TinyVoca voices for Indian languages, ported from
// https://huggingface.co/RL10x/tiny-voca-indic-30m (code: Apache License 2.0). The Marathi rules are those
// of Epitran by David R. Mortensen (MIT License), the number words those of indic-numtowords by AI4Bharat
// (MIT License).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/**
 * One model for many languages: every sound also says its language (symbol + number of symbols * language).
 * Words follow their script, so an English or Hindi word in a sentence is read as such. The "stress"
 * of these voices marks a nasal vowel.
 */
internal class TinyIndic(private val lang: String, private val espeak: Espeak, data: TinyData) : TinyFrontend(TinyTables.indic) {
    private val hindi = TinyHindi(espeak, data)
    private val normalizer by lazy { IndicNormalizer(String(data.asset("indic/numbers.txt"), Charsets.UTF_8)) }

    /** English words in the script of this language: its own sounds, but marked as English. */
    private val english by lazy { String(data.asset("indic/$lang-en.txt"), Charsets.UTF_8).split('\n').toHashSet() }

    override fun tokens(text: String): Tokens {
        val sentence = offset(lang)
        val out = Tokens(table, sentence)
        for (m in piece.findAll(clean(normalizer.normalize(text, lang)))) {
            val p = m.value
            if (p in table.ids && !table.isSound(p)) {
                if (out.size == 0 || out.name(out.size - 1) != p) out.add(p)
                continue
            }
            val script = scriptOf(p) ?: if (p.any { it.isDigit() } && lang in ESPEAK) SCRIPTS.getValue(lang) else continue
            val own = if (script == SCRIPTS[lang]) lang else DEFAULTS.getValue(script)
            val sounds = word(p, own)
            if (sounds.isEmpty()) continue
            if (out.lastIsSound()) out.add(SP)
            val spoken = offset(if (p in english) "en" else own)
            for ((s, nasal) in sounds) out.add(if (table.isSound(s)) s else UNK, nasal, spoken)
        }
        return out
    }

    private fun offset(language: String) = table.names.size * LANGUAGES.indexOf(language)

    private fun clean(text: String): String {
        val b = StringBuilder(text.length)
        for (c in Unicode.normalize(text, Form.NFC)) when (c) {
            '\u0951', '\u0952', '\u0953', '\u02BC', '#', '`' -> {}
            '\u0950' -> b.append("\u0913\u092E\u094D")
            '\u0972' -> b.append('\u090D')
            '\u0929' -> b.append('\u0928')
            '\u0964', '\u0965', '\u06D4', '\uABEB', '\u1C7E', '\u1C7F', '\u0970', '|' -> b.append('.')
            '\u060C' -> b.append(',')
            '\u061F' -> b.append('?')
            '\u061B' -> b.append(';')
            '\u2018', '\u2019' -> b.append('\'')
            '\u201C', '\u201D' -> b.append('"')
            '\u2013' -> b.append('\u2014')
            // The original leaves out what stands in square brackets
            '-', '\u2011', '_', '/', '*', '&', '+', '%', '[', ']', '<', '>' -> b.append(' ')
            else -> if (Character.getType(c) != Character.FORMAT.toInt()) b.append(c)
        }
        return dots.replace(elision.replace(b, ""), "\u2026")
    }

    private fun word(word: String, language: String): List<Pair<String, Int>> = when (language) {
        "mr" -> known(marathi(word))
        "hi", "sd" -> hindi.word(word, SINDHI)
        "gu" -> hindi.word(devanagari(word), SINDHI)
        "mni" -> hindi.word(meitei(word), SINDHI)
        else -> known(espeak.ipa(ESPEAK.getValue(language), word).split('_', ' ').filter { it.isNotEmpty() }, language == "en")
    }

    /** Sounds of espeak-ng or Epitran in the names of this model, with a mark for nasal vowels. */
    private fun known(units: List<String>, english: Boolean = false): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        for (unit in units) {
            var t = Unicode.normalize(switch.replace(unit, ""), Form.NFC).filter { it !in "\u02C8\u02CC\u02B2+\u02BC" }
            if (t.isEmpty() || t.any { it.isDigit() }) continue
            val half = t.substring(0, t.length / 2)
            if (t.length > 1 && half + half == t) {
                out += known(listOf(half, half), english)
                continue
            }
            val parts = Unicode.normalize(t, Form.NFD)
            val nasal = if ('\u0303' in parts) 1 else 0
            if (nasal == 1) t = Unicode.normalize(parts.replace("\u0303", ""), Form.NFC)
            if (english) {
                val split = ENGLISH_SPLIT[t]
                if (split != null) { split.forEach { out += it to 0 }; continue }
                t = ENGLISH[t] ?: t
                if (t.isEmpty()) continue
            }
            val breath = !english && t.endsWith("\u02B0\u03C7") && t !in SPLIT
            if (breath) t = t.dropLast(2)
            val split = if (english) null else SPLIT[t]
            if (split != null) split.forEachIndexed { i, s -> out += s to if (i == 0) nasal else 0 }
            else {
                if (!english) t = INDIC[t] ?: t
                val base = t.dropLast(1)
                if (t.length > 1 && t.endsWith('\u02D0') && !SIMPLE_VOWELS.contains(base.trimEnd('\u02B0', '\u02B1'))) {
                    val s = if (english) base else INDIC[base] ?: base
                    out += s to 0
                    out += s to 0
                    continue
                }
                out += t to nasal
            }
            if (breath) out += "\u0266" to 0
        }
        return out.mapNotNull { (s, nasal) -> table.fallback[s].let { if (it == null) s to nasal else if (it.isEmpty()) null else it[0] to nasal } }
    }

    private companion object {
        /** The order is the number of the language in the model. */
        val LANGUAGES = "as bn brx doi gu hi kn ks kok mai ml mni mr ne or pa sa sat sd ta te ur en".split(' ')
        val ESPEAK = mapOf("bn" to "bn", "kn" to "kn", "ml" to "ml", "or" to "or", "pa" to "pa", "ta" to "ta", "te" to "te", "ur" to "ur", "sa" to "hi", "en" to "en-us")
        val SCRIPTS = mapOf("bn" to "beng", "gu" to "gujr", "kn" to "knda", "mr" to "deva", "or" to "orya", "pa" to "guru", "ta" to "taml", "sa" to "deva", "sd" to "deva", "mni" to "mtei")
        val DEFAULTS = IndicNormalizer.SCRIPT_LANGUAGE + ("deva" to "hi")

        val piece = Regex("[^\\s,.?!;:\"'()\\u2014\\u2026]+|[,.?!;:\"'()\\u2014\\u2026]")
        val dots = Regex("\\.{3,}")
        val elision = py("(?<=\\w)'(?=\\w)")
        val switch = Regex("\\([a-z-]+\\)")

        fun map(s: String): Map<String, String> = s.split(' ').associate { it.substringBefore('=') to it.substringAfter('=') }
        fun lists(s: String): Map<String, List<String>> = map(s).mapValues { it.value.split(',') }

        const val SIMPLE_VOWELS = "aeiouəɛɔɪʊæɐɨʉɯ"
        val INDIC = map("c=tʃ cʰ=tʃʰ ɟ=dʒ ɟʱ=dʒʱ t=t̪ tʰ=t̪ʰ d=d̪ dʱ=d̪ʱ r.=ɽ h=ɦ ɡʰ=ɡʱ dʰ=d̪ʱ bʰ=bʱ ɖʰ=ɖʱ ɟʰ=dʒʱ jʰ=dʒʱ v=ʋ w=ʋ")
        val SPLIT = lists("aɪ=a,ɪ aʊ=a,ʊ ʌʊ=ʌ,ʊ ʌɪ=ʌ,ɪ ʰχ=ɦ aːʰχ=aː,ɦ ʌʰχ=ʌ,ɦ ʊʰχ=ʊ,ɦ eːʰχ=eː,ɦ əʰχ=ə,ɦ eʰχ=e,ɦ ɪʰχ=ɪ,ɦ ɔʊ=ɔ,ʊ eɪ=eː oʊ=oː")
        val ENGLISH = map("t=ʈ d=ɖ ɾ=ʈ ɹ=ɾ r=ɾ θ=t̪ʰ ð=d̪ w=ʋ v=ʋ h=ɦ ɑː=aː ɑ=aː ɒ=ɔ ʌ=ə ɜː=ə ɛ=eː eɪ=eː oʊ=oː əʊ=oː ɐ=ə ᵻ=ɪ ɫ=l ʔ= ɬ=l ʍ=ʋ")
        val ENGLISH_SPLIT = lists(
            "ɜː=ə,ɾ ɝː=ə,ɾ ɜ=ə,ɾ aɪ=aː,ɪ aʊ=aː,ʊ ɔɪ=ɔ,ɪ ɚ=ə,ɾ ɝ=ə,ɾ ɪə=ɪ,ə ʊə=ʊ,ə eə=eː,ə aɪə=aː,ɪ,ə iə=iː,ə oːɹ=oː,ɾ ɑːɹ=aː,ɾ ɔːɹ=ɔː,ɾ ɛɹ=eː,ɾ ɪɹ=ɪ,ɾ ʊɹ=ʊ,ɾ",
        )
        val SINDHI = mapOf('\u097B' to "ɠ", '\u097C' to "ʄ", '\u097E' to "ɗ", '\u097F' to "ɓ")

        /** The script most letters of [word] belong to. */
        fun scriptOf(word: String): String? {
            val counts = LinkedHashMap<String, Int>()
            for (c in word) (IndicNormalizer.script(c) ?: continue).let { counts[it] = (counts[it] ?: 0) + 1 }
            return counts.entries.maxByOrNull { it.value }?.key
        }

        /** The Indian scripts have the same letter at the same place of their block. */
        fun devanagari(word: String) = String(CharArray(word.length) { i -> word[i].let { if (it in '\u0980'..'\u0D7F') ((it.code and 0x7F) + 0x0900).toChar() else it } })

        val MEITEI: Map<Char, String> = ("ꯀꯁꯂꯃꯄꯅꯆꯇꯈꯉꯊꯋꯌꯍꯐꯒꯓꯔꯕꯖꯗꯘꯙꯚ".toList().zip("कसलमपनचतखङथवयहफगझरबजदघधभ".map { it.toString() }) +
            "ꯛꯜꯝꯞꯟꯠꯡ".toList().zip("कलमपनतङ".map { "$it\u094D" }) + listOf('ꯢ' to "इ", 'ꯑ' to "अ", 'ꯎ' to "उ", 'ꯏ' to "ई", '\uABEA' to "\u0902", '\uABED' to "\u094D", '\uABEC' to "")).toMap()
        /** Vowel signs of Manipuri: the sign, and the letter it makes of "a". */
        val MEITEI_SIGNS = mapOf(
            '\uABE3' to ("\u094B" to "ओ"), '\uABE4' to ("\u093F" to "इ"), '\uABE5' to ("\u093E" to "आ"), '\uABE6' to ("\u0947" to "ए"), '\uABE7' to ("\u094C" to "औ"),
            '\uABE8' to ("\u0941" to "उ"), '\uABE9' to ("\u0948" to "ऐ"),
        )

        fun meitei(word: String): String {
            val b = StringBuilder()
            for (c in word) {
                val sign = MEITEI_SIGNS[c]
                if (sign == null) b.append(MEITEI[c] ?: c.toString())
                else if (b.endsWith('अ')) b.setLength(b.length - 1).also { b.append(sign.second) }
                else b.append(sign.first)
            }
            return b.toString()
        }

        /** Epitran's table of Marathi letters, with the rules that follow it. */
        val MARATHI: Map<String, String> = ("\u0901=\u0303 \u094D=\u094D क=kə ख=kʰə ग=ɡə घ=ɡ̤ə ङ=ŋə ह=ɦə च=t͡ɕə छ=t͡ɕʰə ज=d͡ʑə झ=d͡ʑ̤ə ञ=ɲə य=jə श=ɕə ट=ʈə ठ=ʈʰə ड=ɖə ढ=ɖ̤ə ण=ɳə र=rə ळ=ɭə ष=ʂə " +
            "त=tə थ=tʰə द=də ध=d̤ə न=nə ल=lə स=sə प=pə फ=pʰə ब=bə भ=b̤ə म=mə व=və क\u093C=qə ख\u093C=xə ग\u093C=ɣə ज\u093C=zə झ\u093C=ʑə फ\u093C=fə ड\u093C=ɽə ढ\u093C=ɽ\u0325ə " +
            "क\u094Dष=kɕə ज\u094Dञ=ɡɲə अ=a आ=<ons>aː \u093E=aː इ=<ons>i \u093F=i ई=<ons>iː \u0940=iː उ=<ons>u \u0941=u ऊ=<ons>uː \u0942=uː ऋ=<ons>r\u0329 \u0943=r\u0329 " +
            "ॠ=<ons>r\u0329ː \u0944=r\u0329ː ऌ=<ons>l\u0329 \u0962=l\u0329 ॡ=<ons>l\u0329ː \u0963=l\u0329ː ए=<ons>e \u0947=e ऐ=<ons>æː \u0948=æː ओ=<ons>o \u094B=o औ=<ons>ɔː \u094C=ɔː " +
            "अ\u0902=<ons>N \u0902=N अ\u0903=<ons>əh \u0903=əh").split(' ').associate { it.substringBefore('=') to it.substringAfter('=') }
        const val V = "(?:ə|a|aː|i|iː|u|uː|e|æː|o|ɔː|r\u0329)"
        const val C = "(?:k|kʰ|ɡ|ɡ̤|ŋ|t͡ʃ|t͡ʃʰ|d͡ʒ|d͡ʒ̤|ɲ|ʈ|ʈʰ|ɖ|ɖ̤|ɳ|t|tʰ|d|d̤|n|p|pʰ|b|b̤|m|j|r|l|v|ʃ|ʂ|s|ɦ|q|x|ɣ|z|ʒ|f|ɽ|ɽ̤)"
        val RULES: List<Pair<Regex, String>> = listOf(
            "($V$C)ə$" to "$1", "ə($V)" to "$1", "<ons>" to "", "(ə(?:a|i|u|æ|ɔ))ː" to "$1", "(${V}N?$C)ə($C$V)" to "$1$2", "ə\u094D" to "",
            "N(p|pʰ|b|b̤|m)" to "m$1", "N(k|kʰ|ɡ|ɡ̤|ŋ)" to "ŋ$1", "N(t͡ʃ|t͡ʃʰ|d͡ʒ|d͡ʒ̤|ɲ)" to "ɲ$1", "N" to "n",
        ).map { (a, b) -> Regex(a) to b }
        /** English vowels and signs the table does not have; "" = silent. */
        val OTHER_SIGNS = mapOf(
            '\u0949' to "ɔ", '\u0911' to "ɔ", '\u0945' to "æ", '\u090D' to "æ", '\u0946' to "e", '\u0912' to "o", '\u094A' to "o", '\u0955' to "æ", '\u090E' to "e",
            '\u093C' to "", '\u094D' to "", '\u093D' to "", '\u0954' to "",
        )
        val AFFRICATES = mapOf("ts" to "tʃ", "dz" to "dʒ", "tsʰ" to "tʃʰ", "r" to "ɾ", "æː" to "æ", "ɽ\u0325" to "ɽ")

        fun marathi(word: String): List<String> {
            val w = Unicode.normalize(word.lowercase(), Form.NFD)
            val b = StringBuilder()
            var i = 0
            while (i < w.length) {
                val n = (minOf(3, w.length - i) downTo 1).firstOrNull { w.substring(i, i + it) in MARATHI }
                b.append(if (n == null) w[i].toString() else MARATHI.getValue(w.substring(i, i + n)))
                i += n ?: 1
            }
            var s = b.toString()
            for ((re, to) in RULES) s = re.replace(s, to)
            val out = ArrayList<String>()
            i = 0
            while (i < s.length) {
                val from = i++
                while (i < s.length) if (s[i] in "ʰː\u0324\u0325\u0329\u0303") i++ else if (s[i] == '\u0361') i += 2 else break
                i = minOf(i, s.length)
                val other = OTHER_SIGNS[s[from]]
                if (other != null) {
                    if (other.isNotEmpty() && out.lastOrNull() == "ə") out[out.lastIndex] = other else if (other.isNotEmpty()) out += other
                    continue
                }
                var t = s.substring(from, i)
                if (t == "ː") continue
                val breathy = '\u0324' in t
                t = t.filter { it != '\u0361' && it != '\u0324' }.replace("dʑ", "dʒ").replace("tɕ", "tʃ")
                out += (AFFRICATES[t] ?: t) + if (breathy) "ʱ" else ""
            }
            return out
        }
    }
}

/** Numbers, money, dates and times in the words of the language around them. */
internal class IndicNormalizer(tables: String) {
    private val numbers: Map<String, List<List<String>>> = tables.lineSequence().filter { '\t' in it }.associate { l ->
        l.split('\t').let { f -> f[0] to f.drop(1).map { it.split('|') } }
    }

    fun number(n: Long, lang: String): String = when (lang) {
        "hi" -> HindiNormalizer.number(n)
        "en" -> english(n)
        "sa" -> sanskrit(n.toInt(), numbers.getValue(lang))
        "mni" -> manipuri(n.toInt(), numbers.getValue(lang))
        else -> plain(n.toInt(), numbers.getValue(lang))
    }

    private fun digits(s: String, lang: String) = s.filter { it in '0'..'9' }.map { number((it - '0').toLong(), lang) }.joinToString(" ")

    /** The words end where a rest can follow, so nothing stands between the parts here. */
    private fun plain(n: Int, t: List<List<String>>): String {
        if (n < 100) return t[0][n]
        if (n < 1000) return if (n % 100 == 0) t[1][n / 100 - 1] else t[2][n / 100 - 1] + t[0][n % 100]
        val i = if (n >= SIZES[2]) 2 else if (n >= SIZES[1]) 1 else 0
        val count = n / SIZES[i]
        val rest = n % SIZES[i]
        val end = if (rest == 0) "" else plain(rest, t)
        if (i == 0 && t.size > 4) return t[4][count - 1 + if (rest > 0) 99 else 0] + end
        val scale = if (rest > 0) 1 else 0
        return (if (count == 1) t[3][4 * i + 2 + scale] else plain(count, t) + t[3][4 * i + scale]) + end
    }

    private fun sanskrit(n: Int, t: List<List<String>>): String {
        if (n < 100) return t[0][n]
        val h = n / 100 % 10
        val r = n % 100
        if (n < 1000) return (if (r > 0) t[1][r - 1] else "") + t[4][h - 1]
        val b = StringBuilder()
        if (r > 0) b.append(t[if (h > 0) 3 else 2][r - 1])
        if (h > 0) b.append(t[5][h - 1])
        val counts = listOf(n / SIZES[0] % 100, n / SIZES[1] % 100, n / SIZES[2])
        val last = counts.indexOfLast { it > 0 }
        for ((i, c) in counts.withIndex()) if (c > 0) b.append(t[6][99 * i + c - 1]).append(t[if (i == last) 7 else 8][i])
        return b.toString()
    }

    private fun manipuri(n: Int, t: List<List<String>>): String {
        if (n < 100) return t[0][n]
        val parts = ArrayList<String>()
        for ((i, c) in listOf(2 to n / SIZES[2], 1 to n / SIZES[1] % 100, 0 to n / SIZES[0] % 100)) if (c > 0) parts += "${t[2][i]} ${t[0][c]}"
        if (n / 100 % 10 > 0) parts += t[1][n / 100 % 10 - 1]
        if (n % 100 > 0) parts += t[0][n % 100]
        return parts.reduce { s, p -> s + (if (s.last() in "\uABDB\uABE0\uABDE") " \uABC0 " else " \uABD2 ") + p }
    }

    private fun amount(s: String, lang: String): String {
        val a = s.replace(",", "")
        val whole = a.substringBefore('.')
        val said = if (whole.length > 9) digits(whole, lang) else number(whole.toLong(), lang)
        return if ('.' in a) "$said point ${digits(a.substringAfter('.'), lang)}" else said
    }

    /** The language of a number: of its own digits, else of the word behind it, else of the one before. */
    private fun around(text: String, m: MatchResult, lang: String): String {
        m.value.firstOrNull { it.isDigit() && it !in '0'..'9' }?.let { d ->
            val s = blockOf(d)
            return if (s == "deva") lang else SCRIPT_LANGUAGE[s] ?: lang
        }
        val after = text.substring(m.range.last + 1, minOf(text.length, m.range.last + 41))
        val before = text.substring(maxOf(0, m.range.first - 40), m.range.first)
        for (w in listOfNotNull(words.find(after), words.findAll(before).lastOrNull())) {
            val s = w.value.firstNotNullOfOrNull { script(it) } ?: continue
            return if (s == "deva") { if (lang in DEVANAGARI) lang else "hi" } else SCRIPT_LANGUAGE[s] ?: lang
        }
        return lang
    }

    fun normalize(text: String, lang: String): String {
        var t = Unicode.normalize(text, Form.NFC)
        if (t.none { it.isDigit() }) return t
        fun rule(re: Regex, words: (List<String>, String) -> String) {
            val from = t
            t = re.replace(from) { m -> " " + words(m.groupValues.map(::ascii), around(from, m, lang)) + " " }
        }
        rule(money) { g, l -> amount(g[1], l) + " " + (RUPEES[l] ?: "rupees") }
        rule(percent) { g, l -> amount(g[1], l) + " " + (PERCENT[l] ?: "percent") }
        rule(phone) { g, l -> digits(g[0].replace("+91", ""), l) }
        rule(date) { g, l -> if (g[2].toInt() in 1..12) "${number(g[1].toLong(), l)} ${MONTHS[g[2].toInt() - 1]} ${number(g[3].toLong(), l)}" else g[0] }
        rule(clock) { g, l -> number(g[1].toLong(), l) + if (g[2] == "00") "" else " " + number(g[2].toLong(), l) }
        rule(ordinal) { g, l -> if (g[1].length > 9) digits(g[1], l) else ordinal(g[1].toLong()) }
        rule(range) { g, l -> "${amount(g[1], l)} to ${amount(g[2], l)}" }
        rule(plain) { g, l -> amount(g[0], l) }
        t = spaces.replace(t, " ").trim()
        for (w in RUPEES.values + "rupees") t = t.replace("$w $w", w)
        return t
    }

    companion object {
        private val SIZES = intArrayOf(1000, 100_000, 10_000_000)
        private val DEVANAGARI = setOf("mr", "sa", "sd")
        internal val SCRIPT_LANGUAGE = mapOf("beng" to "bn", "guru" to "pa", "gujr" to "gu", "orya" to "or", "taml" to "ta", "telu" to "te", "knda" to "kn", "mlym" to "ml", "arab" to "ur", "mtei" to "mni", "latn" to "en")
        private val RUPEES = mapOf(
            "bn" to "টাকা", "gu" to "રૂપિયા", "kn" to "ರೂಪಾಯಿ", "ml" to "രൂപ", "mr" to "रुपये", "or" to "ଟଙ୍କା", "pa" to "ਰੁਪਏ", "ta" to "ரூபாய்", "te" to "రూపాయలు", "ur" to "روپے",
            "sa" to "रूप्यकाणि", "sd" to "रुपया",
        )
        private val PERCENT = mapOf(
            "bn" to "শতাংশ", "gu" to "ટકા", "kn" to "ಶೇಕಡಾ", "ml" to "ശതമാനം", "mr" to "टक्के", "or" to "ପ୍ରତିଶତ", "pa" to "ਪ੍ਰਤੀਸ਼ਤ", "ta" to "சதவீதம்", "te" to "శాతం", "ur" to "فیصد", "sa" to "प्रतिशतम्",
        )
        private val MONTHS = "January February March April May June July August September October November December".split(' ')
        private val ONES = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(' ')
        private val TENS = "twenty thirty forty fifty sixty seventy eighty ninety".split(' ')
        private val ORDINALS = mapOf("one" to "first", "two" to "second", "three" to "third", "five" to "fifth", "eight" to "eighth", "nine" to "ninth", "twelve" to "twelfth")

        private const val D = "[0-9\u0966-\u096F\u09E6-\u09EF\u0A66-\u0A6F\u0AE6-\u0AEF\u0B66-\u0B6F\u0BE6-\u0BEF\u0C66-\u0C6F\u0CE6-\u0CEF\u0D66-\u0D6F\u06F0-\u06F9\u0660-\u0669\uABF0-\uABF9]"
        private const val NUM = "$D+(?:,$D{2,3})*(?:\\.$D+)?"
        private val money = py("(?:\u20B9|Rs\\.?|INR)\\s?($NUM)")
        private val percent = py("($NUM)\\s?%")
        private val phone = py("(?:\\+91[\\s-]?)?\\b[6-9]$D{4}[\\s-]?$D{5}\\b")
        private val date = py("\\b($D{1,2})[/\\-.]($D{1,2})[/\\-.]($D{2,4})\\b")
        private val clock = py("\\b($D{1,2}):([0-5]$D)\\b")
        private val ordinal = py("\\b($D+)(st|nd|rd|th)\\b")
        private val range = py("\\b($NUM)\\s?[-\u2013]\\s?($NUM)\\b")
        private val plain = Regex(NUM)
        private val words = Regex("[^\\s\\p{Nd}.,:/\\-\u2013%\u20B9$]+")
        private val spaces = Regex("\\s+")

        private fun ascii(s: String) = String(CharArray(s.length) { i -> if (s[i].isDigit()) '0' + Character.digit(s[i], 10) else s[i] })

        private fun blockOf(c: Char): String? = when (c) {
            in '\u0900'..'\u097F' -> "deva"
            in '\u0980'..'\u09FF' -> "beng"
            in '\u0A00'..'\u0A7F' -> "guru"
            in '\u0A80'..'\u0AFF' -> "gujr"
            in '\u0B00'..'\u0B7F' -> "orya"
            in '\u0B80'..'\u0BFF' -> "taml"
            in '\u0C00'..'\u0C7F' -> "telu"
            in '\u0C80'..'\u0CFF' -> "knda"
            in '\u0D00'..'\u0D7F' -> "mlym"
            in '\u0600'..'\u06FF', in '\u0750'..'\u077F', in '\uFB50'..'\uFDFF', in '\uFE70'..'\uFEFF' -> "arab"
            in '\uABC0'..'\uABFF', in '\uAAE0'..'\uAAFF' -> "mtei"
            else -> null
        }

        internal fun script(c: Char): String? = if (c in 'a'..'z' || c in 'A'..'Z') "latn" else if (c.isDigit()) null else blockOf(c)

        /** As in India, with lakh and crore. */
        private fun english(n: Long): String {
            if (n < 20) return ONES[n.toInt()]
            if (n < 100) return TENS[(n / 10).toInt() - 2] + if (n % 10 > 0) " " + ONES[(n % 10).toInt()] else ""
            val (size, name) = if (n >= 10_000_000) 10_000_000L to "crore" else if (n >= 100_000) 100_000L to "lakh" else if (n >= 1000) 1000L to "thousand" else 100L to "hundred"
            return "${english(n / size)} $name" + if (n % size > 0) " " + english(n % size) else ""
        }

        private fun ordinal(n: Long): String {
            val w = english(n)
            val last = w.substringAfterLast(' ')
            return w.dropLast(last.length) + (ORDINALS[last] ?: if (last.endsWith('y')) last.dropLast(1) + "ieth" else last + "th")
        }
    }
}
