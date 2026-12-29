// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Text side of the TinyVoca voices, ported from the Python front ends of tiny-voca by Muhammed
// Nazeem and of its versions for other languages (Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/** Sounds of [text] from espeak-ng: words separated by spaces, the sounds of a word by "_". */
fun interface Espeak {
    fun ipa(voice: String, text: String): String
}

/** Model input: a symbol and a stress (0 none, 1 main, 2 second) per token. */
class TinyTokens(val ids: LongArray, val stress: LongArray, /** For the word timing: a space where no word is spoken. */ val chars: IntArray)

/** Turns a sentence into the tokens a voice was trained with. */
abstract class TinyFrontend internal constructor(internal val table: TinySymbols) {
    /** Symbols of the model, to compare with those a downloaded model names. */
    val symbols: List<String> get() = table.names

    /** The sentence without the begin and end tokens; empty when there is nothing to say. */
    internal abstract fun tokens(text: String): Tokens

    /** Longest input in one go; less for a model trained on short sentences only. */
    internal open val maxTokens: Int get() = MAX_TOKENS

    /**
     * The model input for [text]; a very long one comes in parts, cut at a pause or between words.
     * [closing] is added when the text has no mark at its end: without one the last word breaks off.
     */
    fun encode(text: String, closing: Char): List<TinyTokens> {
        val all = tokens(finished(text, closing))
        val out = ArrayList<TinyTokens>()
        var from = 0
        while (from < all.size) {
            var to = all.size
            if (to - from > maxTokens) {
                val range = from + maxTokens downTo from + 1
                to = range.firstOrNull { it <= from + maxTokens && it > from + maxTokens / 2 && all.name(it - 1) in PAUSES }
                    ?: range.firstOrNull { all.name(it) == SP } ?: (from + maxTokens)
            }
            if ((from until to).any { all.isSound(it) }) out += all.part(from, to)
            from = to
            while (from < all.size && all.name(from) == SP) from++
        }
        return out
    }

    /** How many sounds [word] has when it stands alone: for the word timing. */
    fun sounds(word: String): Int = encode(word, ',').sumOf { t -> t.chars.count { it > ' '.code && it.toChar() !in ",.?!;:" } }

    /**
     * One word of an espeak answer (sounds parted by "_") for the voices with a map of sounds: a long
     * consonant is the sound twice, and only the last main stress of a word counts.
     */
    internal fun espeakWord(ipa: String, others: Map<String, List<String>> = emptyMap()): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        for (raw in shortTag.replace(ipa, "").split('_')) {
            var p = longs.replace(Unicode.normalize(raw.filter { it !in "\u02C8\u02CC\u02B2" }, Form.NFC), "\u02D0")
            if (p.isEmpty()) continue
            val double = p.endsWith("\u02D0") && p.dropLast(1).let { table.isSound(it) && it !in table.vowels }
            if (double) p = p.dropLast(1)
            val half = p.substring(0, p.length / 2)
            val sounds = table.fallback[p] ?: others[p] ?: if (!table.isSound(p) && half + half == p && table.isSound(half)) listOf(half, half) else listOf(p)
            sounds.forEachIndexed { i, name ->
                if (!table.isSound(name)) out += UNK to 0
                else out += name to if ('\u02C8' in raw && i == 0 && name in table.vowels) 1 else 0
            }
            if (double && sounds.isNotEmpty()) out += out.last().first to 0
        }
        val last = out.indexOfLast { it.second == 1 }
        return out.mapIndexed { i, (name, level) -> name to if (i == last) level else 0 }
    }

    /** [offset]: added to the number of every symbol, for a model of many languages. */
    internal class Tokens(private val table: TinySymbols, private val offset: Int = 0) {
        private val names = ArrayList<String>()
        private val offsets = ArrayList<Int>()
        private val stress = ArrayList<Int>()
        val size get() = names.size

        fun name(i: Int) = names[i]
        fun lastIsSound() = names.isNotEmpty() && isSound(names.lastIndex)
        fun isSound(i: Int) = names[i] == UNK || table.ids.getValue(names[i]) >= table.firstSound

        fun add(symbol: String, level: Int = 0, own: Int = offset) {
            names += symbol
            offsets += own
            stress += level
        }

        fun stress(i: Int) = stress[i]
        fun stress(i: Int, level: Int) { stress[i] = level }

        /** Without the unknown sounds: the models have never heard one. */
        fun part(from: Int, to: Int): TinyTokens {
            val at = (from until to).filter { names[it] != UNK }
            val n = at.size
            val end = table.ids[EOS] ?: table.ids.getValue(BOS) // Telugu has one silence for both
            return TinyTokens(
                LongArray(n + 2) { (if (it > n) end + offset else if (it == 0) table.ids.getValue(BOS) + offset else table.ids.getValue(names[at[it - 1]]) + offsets[at[it - 1]]).toLong() },
                LongArray(n + 2) { if (it in 1..n) stress[at[it - 1]].toLong() else table.edge.toLong() },
                IntArray(n + 2) { if (it in 1..n && isSound(at[it - 1])) 'a'.code else ' '.code },
            )
        }
    }

    companion object {
        internal const val BOS = "<bos>"
        internal const val EOS = "<eos>"
        internal const val SP = "<sp>"
        internal const val UNK = "<unk>"
        private val PAUSES = setOf(",", ".", "?", "!", ";", ":", "—", "…", "，", "。", "？", "！", "；", "：", "、")

        /** The models take 512 tokens and 32 seconds. */
        private const val MAX_TOKENS = 300
        private val shortTag = Regex("\\([a-z]+\\)")
        private val longs = Regex("\u02D0+")
        private const val CLOSING = "\"'\u201D\u2019)]\u00BB\uFF09\u300B\u300D\u300F\u3011 "

        internal fun finished(text: String, closing: Char): String {
            val body = text.trimEnd()
            val last = body.trimEnd { it in CLOSING }.lastOrNull() ?: return body
            return if (last in ".!?\u2026,;:\u3002\uFF01\uFF1F\uFF0C\uFF1B\uFF1A\u3001\u037E\u0964\u0965\uABEB\u1C7E\u1C7F\u06D4\u061F\u060C\u061B") body else body + closing
        }

        /** Front ends of this version. */
        val IDS = setOf("ar", "be", "da", "de", "el", "en", "es", "fa", "fr", "he", "hi", "id", "in-bn", "in-gu", "in-kn", "in-mni", "in-mr", "in-or", "in-pa", "in-sa", "in-sd", "in-ta", "it", "ja", "kitten-de", "kitten-en", "kitten-es", "kitten-fr", "kitten-hi", "kitten-it", "kitten-pt", "kitten-ru", "kk", "ko", "lg", "mg", "ml", "nl", "pl", "pt", "pt-br", "ru", "si", "sw", "te", "tr", "ur", "uz", "vi", "zh")

        private val INDIAN = IDS.filter { it.startsWith("in-") }
        private val KITTEN = IDS.filter { it.startsWith("kitten-") }

        /** The front end of [id] (as in the catalog), null for one this version does not know. */
        fun of(id: String, espeak: Espeak, data: TinyData): TinyFrontend? = when (id) {
            "ar" -> TinyArabic(data)
            "be" -> TinyBelarusian(data)
            "da" -> TinyDanish(espeak, data)
            "de" -> TinyGerman(data)
            "el" -> TinyGreek(espeak)
            "en" -> TinyEnglish(data)
            "es" -> TinySpanish(espeak)
            "fa" -> TinyPersian(data)
            "fr" -> TinyFrench(espeak)
            "he" -> TinyHebrew(data)
            "hi" -> TinyHindi(espeak, data)
            "id" -> TinyIndonesian(data)
            in INDIAN -> TinyIndic(id.substring(3), espeak, data)
            "it" -> TinyItalian(espeak)
            "kk" -> TinyKazakh()
            "ja" -> TinyJapanese(data)
            in KITTEN -> KittenFrontend.of(id.substring(7), espeak, data)
            "ko" -> TinyKorean()
            "lg" -> TinyLuganda()
            "mg" -> TinyMalagasy()
            "ml" -> TinyMalayalam(espeak)
            "nl" -> TinyDutch(espeak)
            "pl" -> TinyPolish()
            "pt" -> TinyPortuguese(data)
            "pt-br" -> TinyBrazilian(espeak)
            "ru" -> TinyRussian(data)
            "si" -> TinySinhala(espeak)
            "sw" -> TinySwahili()
            "te" -> TinyTelugu()
            "tr" -> TinyTurkish(espeak)
            "ur" -> TinyUrdu(espeak)
            "uz" -> TinyUzbek()
            "vi" -> TinyVietnamese(data)
            "zh" -> TinyChinese(data)
            else -> null
        }
    }
}

/**
 * Python patterns on the JVM and on Android: \w and \b know all letters, \d only 0-9. The same on
 * both, which the platforms' own classes are not. "[:" is an error on Android only.
 */
internal fun py(pattern: String, ignoreCase: Boolean = false): Regex {
    require("[:" !in pattern) { pattern }
    val w = "[\\p{L}\\p{N}_]"
    val s = pattern.replace("\\b", "(?:(?<=$w)(?!$w)|(?<!$w)(?=$w))").replace("\\w", w).replace("\\d", "[0-9]")
    return if (ignoreCase) Regex(s, RegexOption.IGNORE_CASE) else Regex(s)
}

/** Voices that take their sounds from espeak-ng. */
internal abstract class TinyEspeakFrontend(table: TinySymbols, private val voice: String, private val espeak: Espeak) : TinyFrontend(table) {
    /** Text as it is spoken: marks in one form, for some languages numbers and abbreviations in words. */
    protected open fun prepare(text: String): String {
        var s = Unicode.normalize(text, Form.NFKC)
        s = String(CharArray(s.length) { i -> QUOTES[s[i]] ?: s[i] })
        s = dots.replace(s, "\u2026")
        s = dashes.replace(s, "\u2014")
        return spaces.replace(s, " ").trim()
    }

    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        for ((mark, piece) in pieces(prepare(text))) {
            if (mark) {
                if (out.size == 0 || out.name(out.size - 1) != piece) out.add(piece)
                continue
            }
            for (word in words(espeak.ipa(voice, piece))) {
                if (out.lastIsSound()) out.add(SP)
                for ((sound, level) in word) {
                    // \u02B2: a glide newer versions of espeak-ng write after "i"; Dutch has a sound with it
                    val s = canonical(sound) ?: canonical(sound.replace("\u02B2", "")) ?: listOf(UNK)
                    // One sound can become several: the stress goes to the first vowel
                    val carrier = s.indexOfFirst { it in table.vowels }.coerceAtLeast(0)
                    s.forEachIndexed { i, name -> out.add(name, if (i == carrier) level else 0) }
                }
            }
        }
        return out
    }

    /**
     * Marks (true) and the text between them. Decimals, times, words with an apostrophe,
     * abbreviations and "U.S." stay together.
     */
    protected open fun pieces(text: String): List<Pair<Boolean, String>> {
        val out = ArrayList<Pair<Boolean, String>>()
        var start = 0
        for ((i, c) in text.withIndex()) {
            if (table.ids[c.toString()] == null || c.isLetterOrDigit()) continue
            val before = text.getOrElse(i - 1) { ' ' }
            val after = text.getOrElse(i + 1) { ' ' }
            if (c == '\'' && before.isLetterOrDigit() && after.isLetterOrDigit()) continue
            if (c in ".,:" && before.isDigit() && after.isDigit()) continue
            if (c == '.') {
                if (before.isLetter() && after.isLetter()) continue
                var a = i
                while (a > 0 && text[a - 1].isLetter()) a--
                if (a < i && text.substring(a, i).lowercase() in table.abbreviations) continue
            }
            text.substring(start, i).trim().let { if (it.isNotEmpty()) out += false to it }
            out += true to c.toString()
            start = i + 1
        }
        text.substring(start).trim().let { if (it.isNotEmpty()) out += false to it }
        return out
    }

    /** The words of an espeak answer as sounds with their stress. */
    protected open fun words(ipa: String): List<List<Pair<String, Int>>> =
        languageTag.replace(ipa, "").split(' ').filter { it.isNotEmpty() }.map { word ->
            word.split('_').mapNotNull { unit ->
                val level = if ('\u02C8' in unit) 1 else if ('\u02CC' in unit) 2 else 0
                val s = unit.filter { it != '\u02C8' && it != '\u02CC' && it != '(' && it != ')' && Character.getType(it) != Character.FORMAT.toInt() }
                sound(s).takeIf { it.isNotEmpty() }?.let { it to level }
            }
        }.filter { it.isNotEmpty() }

    protected open fun sound(unit: String): String = unit

    /** The symbols of an espeak sound, null when nothing comes close. */
    protected open fun canonical(sound: String): List<String>? {
        known(sound)?.let { return it }
        val plain = plain(sound)
        return known(plain) ?: known(plain.replace("\u02D0", "")) ?: known(plain + "\u02D0")
    }

    protected fun known(sound: String): List<String>? = if (table.isSound(sound)) listOf(sound) else table.fallback[sound]

    /** Without combining marks. */
    protected fun plain(sound: String): String = marks.replace(Unicode.normalize(sound, Form.NFD), "")

    companion object {
        private val QUOTES: Map<Char, Char> = HashMap<Char, Char>().apply {
            for (c in "\u2018\u2019\u201A\u201B`\u00B4") put(c, '\'')
            for (c in "\u201C\u201D\u201E\u201F\u00AB\u00BB") put(c, '"')
            for (c in "\u2013\u2015") put(c, '\u2014')
            for (c in "[{") put(c, '(')
            for (c in "]}") put(c, ')')
        }
        private val dots = Regex("\\.{3,}")
        private val dashes = Regex("-{2,}|\\s-\\s")
        private val spaces = Regex("\\s+")
        private val marks = Regex("\\p{M}+")
        private val languageTag = Regex("\\((?:_?[a-z0-9]_?){2,3}(?:-(?:_?[a-z0-9]_?)+)*\\)")
    }
}

internal class TinySpanish(espeak: Espeak) : TinyEspeakFrontend(TinyTables.es, "es", espeak)

/** Text rules of tiny-voca-gr by Konstantinos Perifanos (Apache License 2.0). */
internal class TinyGreek(espeak: Espeak) : TinyEspeakFrontend(TinyTables.el, "el", espeak) {
    override fun prepare(text: String): String {
        val s = Unicode.normalize(text, Form.NFC)
        return spaces.replace(dots.replace(String(CharArray(s.length) { i -> MARKS[s[i]] ?: s[i] }), "\u2026"), " ").trim()
    }

    /** The sounds of English words and the "sia" of 200 to 900, which the original leaves out. */
    override fun canonical(sound: String) = super.canonical(sound) ?: OTHERS[sound]

    private companion object {
        val OTHERS: Map<String, List<String>> = ("ðʲ=ð,i ʂ=s,j ɪ=i ɪː=i ɛ=e ɛː=e ɜː=e ə=a ɐ=a ʌ=a æ=a ɑː=a ɒ=o ɔ=o ɔː=o ʊ=u əʊ=o,u oʊ=o,u aʊ=a,u aɪ=a,i eɪ=e,i oɪ=o,i ɔɪ=o,i " +
            "iə=i,a ɪə=i,a eə=e,a ʊə=u,a aɪə=a,i,a əl=a,l ɹ=r ɚ=a,r ɫ=l h=x w=u ʃ=s ʒ=z tʃ=t,s dʒ=d,z tɕ=t,s n̩=a,n")
            .split(' ').associate { it.substringBefore('=') to it.substringAfter('=').split(',') }

        /** ";" is the Greek question mark, the raised dot a colon. */
        val MARKS = mapOf(
            ';' to '?', '\u037E' to '?', '\u00B7' to ':', '\u0387' to ':', '\u00AB' to '"', '\u00BB' to '"', '\u201C' to '"', '\u201D' to '"',
            '\u2019' to '\'', '\u2013' to '\u2014',
        )
        val dots = Regex("\\.{3,}")
        val spaces = Regex("\\s+")
    }
}

internal class TinyFrench(espeak: Espeak) : TinyEspeakFrontend(TinyTables.fr2, "fr", espeak) {
    override fun prepare(text: String): String = titles(super.prepare(text))

    /** "-" is espeak's mark of a liaison, not a sound. */
    override fun sound(unit: String) = unit.replace("-", "")

    companion object {
        internal fun titles(text: String) = titles.fold(text) { s, (re, title) -> re.replace(s, title) }

        /** espeak spells "M." and "Mme". */
        private val titles = listOf(
            py("""\bMM\.(?=\s)""") to "Messieurs", py("""\bM\.(?=\s)""") to "Monsieur",
            py("""\bMmes\b\.?""") to "Mesdames", py("""\bMme\b\.?""") to "Madame",
            py("""\bMlles\b\.?""") to "Mesdemoiselles", py("""\bMlle\b\.?""") to "Mademoiselle",
            py("""\bDr\b\.?""") to "Docteur", py("""\bPr\b\.?(?=\s[A-Z\u00C9])""") to "Professeur",
        )
    }
}

internal class TinySinhala(espeak: Espeak) : TinyEspeakFrontend(TinyTables.si, "si", espeak) {
    /** Without joiners (espeak ends a word there), one letter for both "sh", the old full stop. */
    override fun prepare(text: String): String = super.prepare(
        Unicode.normalize(text, Form.NFC).filter { it !in "\u200D\u200C\u00AD\uFEFF" }.replace('\u0DC1', '\u0DC2').replace('\u0DF4', '.'),
    )

    override fun words(ipa: String): List<List<Pair<String, Int>>> = super.words(ipa).map { word ->
        val out = ArrayList<Pair<String, Int>>()
        for ((s, level) in word) {
            // A raised nasal and its stop are one sound
            val last = out.lastOrNull()
            if (last != null && last.first in NASALS && table.isSound(last.first + s)) {
                out[out.lastIndex] = last.first + s to if (last.second != 0) last.second else level
            } else out += s to level
        }
        out
    }

    override fun canonical(sound: String): List<String>? {
        known(sound)?.let { return it }
        val plain = plain(sound)
        return known(plain) ?: known(plain.replace("\u02D0", "")) ?: split(sound) ?: split(plain)
    }

    private fun split(unit: String): List<String>? {
        val out = ArrayList<String>()
        var at = 0
        while (at < unit.length) {
            val n = (minOf(4, unit.length - at) downTo 1).firstOrNull { table.isSound(unit.substring(at, at + it)) } ?: return null
            out += unit.substring(at, at + n)
            at += n
        }
        return out.ifEmpty { null }
    }

    private companion object {
        val NASALS = setOf("\u1D50", "\u207F", "\u1D51")
    }
}
