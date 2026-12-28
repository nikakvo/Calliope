// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Bulgarian text frontend of the Glas BG voices, ported from bgmtts2 0.4.9 and
// bgmtts3 0.1.1 (https://huggingface.co/monydochev, MIT License).
package com.nikakvo.calliope.text

import com.nikakvo.calliope.text.GlasStress.Companion.ACUTE
import com.nikakvo.calliope.text.GlasStress.Companion.GRAVE
import com.nikakvo.calliope.text.GlasStress.Companion.NONE
import java.text.Normalizer as UnicodeNormalizer

/** Word lists of the frontend (made by tools/glas-assets.py), read when first needed. */
class GlasData(private val read: (String) -> String) {
    val vocab: Map<String, Int> by lazy {
        HashMap<String, Int>().apply { read("vocab.txt").split('\n').forEachIndexed { i, w -> put(w, i) } }
    }
    /** Whole words of the vocabulary in composed form. */
    val words: Set<String> by lazy {
        vocab.keys.asSequence().filter { it.isNotEmpty() && !it.startsWith("##") }.map(::nfc).toHashSet()
    }
    val english by lazy { table("en_bg.tsv") }
    val acronymsBg by lazy { table("acronyms_bg.tsv") }
    val acronymsLatin by lazy { table("acronyms_latin.tsv") }
    /** Words with several stresses: alternatives of vowel numbers, the last one is the main stress. */
    val multiStress: Map<String, List<IntArray>> by lazy {
        table("multi_stress.tsv").mapValues { (_, v) -> v.split(';').map { a -> a.split('+').map(String::toInt).toIntArray() } }
    }
    /** Words whose stressed last а / я is said as ъ. */
    val schwaFinal by lazy { list("schwa_final.txt") }
    /** Verb forms said with ъ only after "ще" / "да". */
    val schwaHeld by lazy { list("schwa_held.txt") }

    private fun list(name: String): Set<String> = read(name).split(WHITE).filter { it.isNotEmpty() }.toHashSet()

    private fun table(name: String): Map<String, String> {
        val out = HashMap<String, String>()
        for (line in read(name).lineSequence()) {
            val i = line.indexOf('\t')
            if (i > 0) out[line.substring(0, i)] = line.substring(i + 1)
        }
        return out
    }

    companion object {
        private val WHITE = Regex("\\s+")
        internal fun nfc(s: String): String = UnicodeNormalizer.normalize(s, UnicodeNormalizer.Form.NFC)
    }
}

/**
 * Turns normalized Bulgarian text into the IPA symbols of a Glas BG voice. [english] gives the
 * espeak-ng IPA of English words (rules V3); without an answer they get Bulgarian sounds.
 */
class GlasFrontend(private val data: GlasData, private val rules: GlasRules, private val english: (String) -> String? = { null }) {

    private enum class Kind { BG, LATIN, SPACE, PUNCT }

    private class Item(val kind: Kind, val text: String) {
        val bare: String = if (kind == Kind.BG) bare(text) else ""
    }

    private val v3 = rules == GlasRules.V3
    private val phonemes = GlasPhonemes(rules)
    private val stress by lazy { GlasStress(data.vocab, rules) }

    /** IPA of [text]; words with two or more vowels and no mark of their own get their stress from [model]. */
    fun ipa(text: String, model: StressModel?): String = say(marked(text, model))

    /** [text] with a mark after every stressed vowel, as the original package writes it. */
    internal fun marked(text: String, model: StressModel?): String {
        val sb = StringBuilder()
        val items = items(expand(alone(text) ?: text))
        for ((k, it) in items.withIndex()) {
            if (it.kind != Kind.BG) { sb.append(it.text); continue }
            val w = Word(it.text)
            decide(w, items, k, first = true)
            sb.append(written(w))
            if (w.none) sb.append(NONE)
        }
        return stress.mark(GlasData.nfc(squeeze(sb)), model)
    }

    /** IPA of a text that is already [marked]. */
    internal fun say(marked: String): String {
        val items = items(expand(marked))
        val sb = StringBuilder()
        var k = 0
        while (k < items.size) {
            val it = items[k]
            when (it.kind) {
                Kind.LATIN -> {
                    // Neighbouring English words are said together
                    val words = arrayListOf(it.text)
                    while (k + 2 < items.size && items[k + 1].kind == Kind.SPACE && items[k + 2].kind == Kind.LATIN) {
                        words += items[k + 2].text
                        k += 2
                    }
                    sb.append(latin(words))
                }
                Kind.BG -> {
                    val w = Word(it.text)
                    decide(w, items, k, first = false)
                    val leans = w.vowels == 0 || v3 && w.low in GlasTables.SANDHI_PREPS
                    val next = if (leans && items.getOrNull(k + 1)?.kind == Kind.SPACE) items.getOrNull(k + 2)?.takeIf { n -> n.kind == Kind.BG }?.bare else null
                    val prev = if (k >= 2 && items[k - 1].kind == Kind.SPACE && items[k - 2].kind == Kind.BG) items[k - 2].bare else null
                    val schwa = finalSchwa(w, prev) || heldSchwa(w, items, k)
                    sb.append(phonemes.word(w.low, w.stress ?: NO_STRESS, next, schwa))
                }
                else -> sb.append(it.text)
            }
            k++
        }
        return squeeze(sb)
    }

    // ---- words -------------------------------------------------------------

    private fun items(text: String): List<Item> = TOKEN.findAll(text).map { m ->
        val s = m.value
        when {
            m.groups[1] != null -> Item(Kind.BG, s)
            m.groups[2] != null -> Item(Kind.LATIN, s.replace(NONE.toString(), ""))
            m.groups[3] != null -> SPACE
            else -> (PUNCT_MAP[s] ?: s).let { c -> if (c in PUNCTUATION) Item(Kind.PUNCT, c) else SPACE }
        }
    }.toList()

    /** One Cyrillic word: "+" before a vowel or an accent after it is the user's own stress mark. */
    private inner class Word(raw: String) {
        val plain: String
        val low: String
        val vowels: Int
        /** Stressed vowels, null = not known (said without a stress). */
        var stress: IntArray? = null
        val manual: Boolean
        /** Must stay unstressed. */
        var none = false
        /** The unstressed pronoun "ѝ". */
        val pronoun = "и$GRAVE" in raw || "И$GRAVE" in raw

        init {
            val sb = StringBuilder()
            val marks = sortedSetOf<Int>()
            var plus = false
            var n = 0
            for (c in raw) {
                when (c) {
                    '+' -> plus = true
                    NONE -> none = true
                    ACUTE, GRAVE -> if (sb.isNotEmpty() && isVowel(sb.last())) marks += n - 1
                    else -> {
                        if (isVowel(c)) { if (plus) marks += n; n++ }
                        plus = false
                        sb.append(c)
                    }
                }
            }
            plain = sb.toString()
            low = plain.lowercase()
            vowels = n
            manual = marks.isNotEmpty() || none
            if (marks.isNotEmpty()) { stress = marks.toIntArray(); none = false }
        }
    }

    /** Stress that follows from the word itself and its neighbours. [first] = before the stress model. */
    private fun decide(w: Word, items: List<Item>, k: Int, first: Boolean) {
        var context = false
        if (!w.manual) {
            var idx: Int? = null
            if (w.vowels > 1) {
                if (!first) idx = GlasTables.FIXED_STRESS[w.low]?.takeIf { it < w.vowels }
            } else if (w.low in PREFIXES && items.getOrNull(k + 1)?.text == "-" && items.getOrNull(k + 2)?.kind == Kind.BG) {
                idx = 0
            } else if (w.low == "не" && stressedNe(items, k)) {
                idx = 0
            }
            w.none = w.low in unstressed
            val before = idx
            idx = inContext(w, idx, items, k)
            context = before == null && idx != null
            w.stress = idx?.let { intArrayOf(it) }
        }
        if (!v3) return
        if (w.vowels == 1 && w.low == "и" && (w.pronoun || !(w.manual || context))) w.stress = null
        else if (w.vowels == 1 && w.stress == null && !w.none && w.low !in GlasTables.CLITICS) w.stress = FIRST
        val s = w.stress
        if (s != null && s.size == 1) data.multiStress[w.low]?.firstOrNull { it.last() == s[0] }?.let { w.stress = it }
    }

    private val unstressed = if (v3) setOf("според", "като", "ала") else setOf("според", "като")

    private fun near(items: List<Item>, k: Int, step: Int): Item? =
        if (items.getOrNull(k + step)?.kind == Kind.SPACE) items.getOrNull(k + 2 * step)?.takeIf { it.kind == Kind.BG } else null

    private fun stressedNe(items: List<Item>, k: Int): Boolean {
        val next = near(items, k, 1) ?: return false
        val w = next.bare
        if (hasMark(next) && vowels(w) == 1) return false
        if ((w == "и" || w == "у") && near(items, k + 2, 1)?.bare in GlasTables.LETTER_NAMES) return false
        return w in GlasTables.NE_BEFORE && (v3 || w !in TO_BE) || w in PREFIXES && items.getOrNull(k + 3)?.text == "-"
    }

    private fun hasMark(it: Item) = it.text.replace(NONE.toString(), "").lowercase() != it.bare

    /** Letter names follow, the last one with a mark: a spelled abbreviation. */
    private fun spelled(items: List<Item>, at: Int): Boolean {
        var k = at
        while (true) {
            val next = near(items, k, 1) ?: return false
            if (next.bare !in GlasTables.LETTER_NAMES) return false
            if (hasMark(next)) return true
            k += 2
        }
    }

    private fun inContext(w: Word, idx: Int?, items: List<Item>, k: Int): Int? {
        val word = w.low
        if (word in unstressed) return null
        val next = near(items, k, 1)?.bare
        val prev = near(items, k, -1)?.bare
        if (w.vowels <= 1) {
            if (idx != null || w.vowels == 0) return idx
            return when {
                word == "след" && next == "като" -> 0
                word == "сто" && next != null && vowels(next) > 0 && next !in GlasTables.COUNT_WORDS && next !in GlasTables.NOT_COUNTED -> 0
                word == "те" && next in GlasTables.AFTER_TE && !spelled(items, k) -> 0
                else -> null
            }
        }
        if (word.endsWith("та") && !(word.length > 2 && isVowel(word[word.length - 3])) && !word.endsWith("раста") && inSchwaFinal(word)) return w.vowels - 1
        if (word in COUNT_STEM && shortArticle(word) && prev in GlasTables.NUMBER_WORDS) return 0
        if (word == "сина" && prev !in GlasTables.NUMBER_WORDS) return w.vowels - 1
        return idx
    }

    private fun shortArticle(w: String) = w in GlasTables.SHORT_ARTICLE && (v3 || w != "света")

    private fun inSchwaFinal(w: String) = w in data.schwaFinal && (v3 || w != "света")

    private fun stressedLast(w: Word) = w.vowels == 1 || w.stress?.contains(w.vowels - 1) == true

    private fun finalSchwa(w: Word, prev: String?): Boolean =
        stressedLast(w) && inSchwaFinal(w.low) && !(prev in GlasTables.COUNT_WORDS && shortArticle(w.low))

    private fun heldSchwa(w: Word, items: List<Item>, at: Int): Boolean {
        if (!stressedLast(w) || w.low !in data.schwaHeld) return false
        var k = at
        repeat(4) {
            val p = near(items, k, -1)?.bare
            if (p == "ще" || p == "да") return true
            if (p !in GlasTables.SHORT_WORDS) return false
            k -= 2
        }
        return false
    }

    /** The word with its stress marks. */
    private fun written(w: Word): String {
        val s = w.stress ?: return w.plain
        val sb = StringBuilder()
        var n = 0
        for (c in w.plain) {
            sb.append(c)
            if (isVowel(c) && n++ in s) sb.append(if (v3 && w.low == "и") ACUTE else GRAVE)
        }
        return sb.toString()
    }

    // ---- what the general normalizer leaves ----------------------------------

    /** A single letter alone is read by its name (screen readers spell that way). */
    private fun alone(text: String): String? {
        val core = text.trim { it in ".,!?…:;\"'„“”«»()[] " }
        if (core.length != 1) return null
        val c = core[0].uppercaseChar()
        return GlasTables.LETTER_BG[c] ?: GlasTables.LETTER_LATIN[c]
    }

    internal fun expand(raw: String): String {
        var t = bulgarianLetters(GlasData.nfc(raw))
        t = COMPOUND.replace(t) { splitCompound(it.value) }
        t = plus(t)
        t = SYMBOL.replace(t) { SYMBOL_NAME.getValue(it.groupValues[1]) }
        t = NUMBER.replace(t) { number(it.value) }
        for ((re, words) in ABBREVIATIONS) t = re.replace(t, words)
        t = LATIN_ACRONYM.replace(t) { latinAcronym(it.value) }
        t = LATIN_LETTER_AFTER.replace(t) { " " + spellLatin(it.groupValues[1]) }
        t = BG_ACRONYM.replace(t) { bgAcronym(it.value) }
        if (v3) {
            t = SINGLE_LETTER.replace(t) { it.groupValues[1] + spell(it.groupValues[2]) }
            t = QUOTED_LETTER.replace(t) { it.groupValues[1] + spell(it.groupValues[2]) + it.groupValues[3] }
        }
        t = SPOKEN.replace(t) { m -> cased(m.value, GlasTables.SPOKEN[m.value.lowercase()] ?: return@replace m.value) }
        return t.replace("ѝ", "и$GRAVE").replace("Ѝ", "И$GRAVE").replace("ѐ", "е$GRAVE").replace("Ѐ", "Е$GRAVE")
    }

    private fun cased(old: String, new: String) = when {
        old.length > 1 && old.all { it.isUpperCase() } -> new.uppercase()
        old[0].isUpperCase() -> new.replaceFirstChar { it.uppercase() }
        else -> new
    }

    /** Letters of other Cyrillic alphabets are read as the closest Bulgarian ones. */
    private fun bulgarianLetters(t: String): String = FOREIGN_LETTER.replace(t) { m ->
        val c = m.value[0]
        val before = t.getOrNull(m.range.first - 1)
        val after = t.getOrNull(m.range.last + 1)
        val low = c.lowercaseChar()
        val new = if (low == 'ё') { if (before != null && before.lowercaseChar() in CONSONANTS) "ьо" else "йо" } else FOREIGN[low] ?: ""
        when {
            c == low -> new
            after?.isUpperCase() == true || before?.isUpperCase() == true && after?.isLetter() != true -> new.uppercase()
            else -> new.replaceFirstChar { it.uppercase() }
        }
    }

    /** "+" stays only as a stress mark before a vowel. */
    private fun plus(t: String): String {
        if ('+' !in t && '`' !in t) return t
        return PLUS.replace(t) { m ->
            val a = t.getOrNull(m.range.first - 1)
            val b = t.getOrNull(m.range.last + 1)
            when {
                b != null && isVowel(b) && (a == null || !(a.isLetterOrDigit() || a == '_' || a == '+') || isCyrillic(a)) -> "+"
                a != null && isCyrillic(a) || b != null && isCyrillic(b) -> ""
                else -> " плюс "
            }
        }
    }

    private fun isCyrillic(c: Char) = c in '\u0400'..'\u04FF'

    private fun number(s: String): String {
        val digits = s.filter { it in '0'..'9' }
        // Long numbers and codes with a leading zero digit by digit
        if (digits.length > 12 || digits.length > 1 && digits[0] == '0') return digits.map { BgNumbers.digit(it) }.joinToString(" ")
        return BgNumbers.cardinal(digits.toLong())
    }

    private fun isWord(w: String) = w in data.words

    private fun splitCompound(w: String): String {
        if (isWord(w) || v3 && w in data.multiStress) return w
        for (i in w.length - 5 downTo 3) {
            val a = w.substring(0, i)
            val b = w.substring(i)
            if (a.last() !in "ое" || vowels(a) < 2 || vowels(b) < 2) continue
            if ((a in COMPOUND_FIRST || a in GlasTables.COMPOUND_ADJ) && NOT_SECOND.none { b.startsWith(it) } && isWord(b)) return "$a $b"
        }
        return w
    }

    private fun bgAcronym(w: String): String {
        data.acronymsBg[w]?.let { return if (v3) it else it.replace("и$ACUTE", "ѝ") }
        val low = w.lowercase()
        if (w.length >= 4 && isWord(low)) return low
        return if (readable(low)) low else spell(w)
    }

    private fun spell(w: String) = markLast(w.map { GlasTables.LETTER_BG[it] ?: it.lowercase() })

    private fun readable(w: String): Boolean {
        if (w.length < 3 || w.none(::isVowel)) return false
        val first = w.takeWhile { !isVowel(it) }
        if (first !in GlasTables.ONSETS || w.takeLastWhile { !isVowel(it) }.length > 2) return false
        if (NON_VOWELS.findAll(w.substring(first.length)).any { it.value.length > 2 }) return false
        if (VOWEL_RUN.findAll(w).any { it.value.toSet().size < it.value.length }) return false
        return !(w.length == 3 && isVowel(w[0]) && !isVowel(w[1]) && !isVowel(w[2]))
    }

    private fun latinAcronym(w: String): String {
        if (w == "OK") return "оке${GRAVE}й"
        data.acronymsLatin[w]?.let { return if (v3) it else it.replace("и$ACUTE", "ѝ") }
        val low = w.lowercase()
        if (w in GlasTables.LATIN_WORDS || latinReadable(low)) return low
        return spellLatin(w)
    }

    private fun latinReadable(w: String): Boolean = w.length >= 4 && w.count { it in "aeiouy" } >= 2 &&
        w.none { it.isDigit() } && !LATIN_CLUSTER.containsMatchIn(w)

    private fun spellLatin(w: String): String {
        val letters = w.takeWhile { it in 'A'..'Z' }
        if (letters.isEmpty()) return w
        val names = letters.map { GlasTables.LETTER_LATIN.getValue(it) }
        val digits = w.substring(letters.length)
        return if (digits.isEmpty()) markLast(names) else names.joinToString(" ") + " " + BgNumbers.cardinal(digits.toLong(), Gender.M)
    }

    /** Letter names in a row are stressed on the last one. */
    private fun markLast(names: List<String>): String {
        val last = names.last()
        val v = last.indexOfLast(::isVowel)
        val marked = if (v < 0 || GRAVE in last) last else last.substring(0, v + 1) + GRAVE + last.substring(v + 1)
        return (names.dropLast(1) + marked).joinToString(" ")
    }

    // ---- English words -------------------------------------------------------

    private val englishCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun latin(words: List<String>): String {
        val text = words.joinToString(" ")
        if (v3) {
            englishCache[text]?.let { return it }
            english(text)?.let(::englishIpa)?.takeIf { it.isNotEmpty() }?.let {
                if (englishCache.size > 500) englishCache.clear()
                englishCache[text] = it
                return it
            }
        }
        // Bulgarian spelling of the sound, through the Bulgarian rules; what is still Latin is not said
        val bg = words.joinToString(" ") { latinToBg(it, true) }
        return say(bg.filter { it !in 'A'..'Z' && it !in 'a'..'z' && it !in '\u00C0'..'\u024F' })
    }

    private fun latinToBg(w: String, split: Boolean): String {
        val k = w.lowercase()
        data.english[k]?.let { return it }
        if (k.endsWith("'s")) data.english[k.dropLast(2)]?.let { return it + "с" }
        if (w.length in 2..5 && w.all { it in 'A'..'Z' }) return spellLatin(w)
        if (split) {
            val parts = CAMEL.split(w)
            if (parts.size > 1) return parts.joinToString(" ") { latinToBg(it, false) }
        }
        var s = UnicodeNormalizer.normalize(k, UnicodeNormalizer.Form.NFD).filter { it in 'a'..'z' || it == '\'' }
        for ((a, b) in GlasTables.TRANSLIT) s = s.replace(a, b)
        return s
    }

    companion object {
        private val NO_STRESS = IntArray(0)
        private val FIRST = intArrayOf(0)
        private val SPACE = Item(Kind.SPACE, " ")
        private const val PUNCTUATION = ".,!?;:-—…\"'()"
        private const val CONSONANTS = "бвгджзклмнпрстфхцчшщ"
        private val PREFIXES = setOf("по", "най")
        /** "не съм", "не е": "не" is stressed only in the rules V3. */
        private val TO_BE = setOf("съм", "си", "е", "сме", "сте", "са")
        private val COUNT_STEM = GlasTables.SHORT_ARTICLE.filter { vowels(it) == 2 }.toHashSet().apply { remove("часа") }
        private val COMPOUND_FIRST = ("много малко няколко добре после радио видео аудио фото кино авто био еко евро аеро гео " +
            "термо теле турбо техно вице хидро електро микро макро нано мото моно стерео метео агро ретро псевдо крипто").split(' ').toSet()
        private val NOT_SECOND = listOf("граф", "грам", "метър", "метр", "биограф", "пейк", "полите", "полия")
        private const val M = "\u0300\u0301\u0331"
        private val TOKEN = Regex("([+\\u0400-\\u04FF][+\\u0400-\\u04FF$M]*)|([A-Za-z\\u00C0-\\u024F][A-Za-z\\u00C0-\\u024F\\u0300-\\u036F]*(?:['’][A-Za-z]+)*)|(\\s+)|([\\s\\S])")
        /** Python's \w */
        private const val W = "\\p{L}\\p{N}_"
        private const val WM = "[$W\\u0300-\\u036F]"
        private val COMPOUND = Regex("(?<![\\u0400-\\u04FF$M+])[а-я]{7,}(?![\\u0400-\\u04FF$M+])")
        private val LATIN_ACRONYM = Regex("(?<![$W+\\-])(?:[A-Z]{2,6}\\d{0,3}|[A-Z]\\d{1,3}|WiFi)(?![$W+])")
        private val LATIN_LETTER_AFTER = Regex("(?<=[\u0300а-я])-([A-Z])(?![$W+])")
        private val BG_ACRONYM = Regex("(?<![$W+$M])[А-ЯЍ]{2,6}(?![$W+$M])")
        private val SINGLE_LETTER = Regex("(^|[^а-яА-ЯёЁѝЍѐЀ])([БГДЖЗЙКЛМНПРТФХЦЧШЩ])(?![а-яА-ЯёЁѝЍѐЀ])")
        private val QUOTED_LETTER = Regex("([„“\"«'])([ВС])([“”\"»'])")
        private val SPOKEN = Regex("(?<!$WM)[а-яА-Я]{6,}(?!$WM)")
        private val PLUS = Regex("[+`]")
        private val SYMBOL = Regex("\\s*([=@#№&%])\\s*")
        private val SYMBOL_NAME = mapOf("=" to " равно ", "@" to " кльомба ", "#" to " диез ", "№" to " номер ", "&" to " и ", "%" to " процента ")
        private val NUMBER = Regex("[0-9]{1,3}(?:[ \\u00A0][0-9]{3})+(?![0-9])|(?<![A-Z])[0-9]+")
        /** Abbreviations espeak-ng reads itself, so the general normalizer leaves them. */
        private val ABBREVIATIONS = listOf(
            "[уУ]л\\." to "улица", "[бБ]ул\\." to "булевард", "[гГ]р\\." to "град", "[оО]бл\\." to "област", "[вВ]кл\\." to "включително",
            "[сС]тр\\." to "страница", "[чЧ]л\\." to "член", "[аА]л\\.(?=\\s)" to "алинея", "[еЕ]т\\.(?=\\s)" to "етаж",
            "[аА]п\\.(?=\\s)" to "апартамент", "[бБ]л\\.(?=\\s)" to "блок", "[вВ]х\\.(?=\\s)" to "вход",
        ).map { (re, w) -> Regex("(?<!$WM)$re") to w }
        private val NON_VOWELS = Regex("[^аеиоуъюя]+")
        private val VOWEL_RUN = Regex("[аеиоуъюя]{2,}")
        private val LATIN_CLUSTER = Regex("[^aeiouy\\d]{3}")
        private val CAMEL = Regex("(?<=[a-z])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])")
        private val PUNCT_MAP = mapOf(
            "„" to "\"", "“" to "\"", "”" to "\"", "«" to "\"", "»" to "\"", "‘" to "'", "’" to "'",
            "–" to "—", "\u2010" to "-", "\u2011" to "-",
        )
        private val FOREIGN_LETTER = Regex("[\\u0401-\\u040C\\u040E\\u040FЫЭыэ\\u0451-\\u045C\\u045E-\\u04FF]")
        private val FOREIGN = mapOf(
            'ы' to "и", 'э' to "е", 'ў' to "у", 'і' to "и", 'ї' to "и", 'є' to "е", 'ґ' to "г", 'ј' to "й", 'љ' to "ль", 'њ' to "нь",
            'ћ' to "ч", 'ђ' to "дж", 'џ' to "дж", 'ѓ' to "г", 'ќ' to "к", 'ѕ' to "дз", 'ѣ' to "е", 'ѫ' to "ъ", 'ѭ' to "я", 'ѧ' to "е",
            'ѩ' to "е", 'ѳ' to "ф", 'ѵ' to "и", 'ѡ' to "о", 'ѯ' to "кс", 'ѱ' to "пс",
        )
        private val ENGLISH_MAP = mapOf('r' to "ɹ", 'ɬ' to "l", 'ç' to "h", 'ʍ' to "w", 'ɣ' to "ɡ", 'g' to "ɡ", '\u0361' to "", '\u035C' to "")
        private const val ENGLISH_KNOWN = "ˈˌːʲ .,!?;:-—…\"'()iɛaɔuɤeoɪʊæɑɒʌəɚɜɝɐᵻpbtdkɡfvszʃʒxhmnŋlɫrɹɾjwθðʔʎɲcɟʦʧʤ"
        private val WHITE = Regex("\\s+")

        private fun isVowel(c: Char) = GlasPhonemes.isVowel(c)

        private fun vowels(w: String) = w.count(::isVowel)

        private fun bare(w: String) = w.filter { it != '+' && it != ACUTE && it != GRAVE && it != NONE }.lowercase()

        private fun squeeze(s: CharSequence) = s.trim().replace(WHITE, " ")

        /** espeak-ng's IPA on the symbols of the voice. */
        internal fun englishIpa(raw: String): String = squeeze(raw).map { ENGLISH_MAP[it] ?: it.toString() }.joinToString("")
            .filter { it in ENGLISH_KNOWN }.trim().replace("tʃ", "ʧ").replace("dʒ", "ʤ")
    }
}
