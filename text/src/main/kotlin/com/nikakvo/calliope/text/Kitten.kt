// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Text side of the Kitten TTS 2 voices, ported from kittenml by KittenML and misaki by hexgrad
// (https://huggingface.co/KittenML, https://github.com/hexgrad/misaki, Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/** The symbols of all Kitten voices; "<30>" is a number without a symbol. The model wants "…" before the end, which the engine adds. */
internal val kittenSymbols = TinySymbols(
    "<bos> ; : , . ! ? ʕ ħ — … \" ( ) “ ” <sp> ̃ ʣ ʥ ʦ ʨ ᵝ ꭧ A I ˤ ʑ ʏ <29> <30> O <32> Q <34> S T <37> <38> W <40> Y ᵊ a b c d e f " +
        "<49> h i j k l m n o p q r s t u v w x y z ɑ ɐ ɒ æ <73> <74> β ɔ ɕ ç <79> ɖ ð ʤ ə <84> ɚ ɛ ɜ <88> <89> ɟ <91> ɡ <93> <94> <95> <96> <97> " +
        "<98> ɥ <100> ɨ ɪ ʝ <104> <105> <106> <107> <108> <109> ɯ ɰ ŋ ɳ ɲ ɴ ø <117> ɸ θ œ <121> <122> ɹ <124> ɾ ɻ <127> ʁ ɽ ʂ ʃ ʈ ʧ <134> ʊ ʋ <137> ʌ " +
        "ɣ ɤ <141> χ ʎ <144> <145> <146> ʒ ʔ <149> <150> <151> <152> <153> <154> <155> ˈ ˌ ː <159> <160> <161> ʰ <163> ʲ <165> <166> <167> <168> ↓ " +
        "<170> → ↗ ↘ <174> <175> <176> ᵻ",
    "a e i o u",
    "",
    "",
    firstSound = 17,
)

internal abstract class KittenFrontend : TinyFrontend(kittenSymbols) {
    /** Sounds, marks and spaces, one character each; what the model does not know is left out. */
    protected fun add(out: Tokens, text: String) {
        for (c in text) {
            val name = if (c == ' ') SP else c.toString()
            if (name in table.ids && !(name == SP && (out.size == 0 || out.name(out.size - 1) == SP))) out.add(name)
        }
    }

    companion object {
        /** The front end of "kitten-[lang]", null for a language these voices do not have. */
        fun of(lang: String, espeak: Espeak, data: TinyData): KittenFrontend? = when (lang) {
            "de" -> KittenEspeak("de", espeak, TinyGerman(data).normalizer::normalize)
            "en" -> KittenEnglish(data)
            "es" -> KittenEspeak("es", espeak, { it })
            "fr" -> KittenEspeak("fr", espeak, TinyFrench.Companion::titles)
            "hi" -> KittenEspeak("hi", espeak, HindiNormalizer(String(data.asset("hi/respell.txt"), Charsets.UTF_8))::normalize)
            "it" -> KittenEspeak("it", espeak, ItalianNormalizer::normalize)
            "pt" -> KittenEspeak("pt-br", espeak, BrazilianNormalizer::normalize)
            "ru" -> KittenRussian(espeak, data)
            else -> null
        }
    }
}

/** Voices that take their sounds from espeak-ng. [normalize] null: exactly as the maker does it, without rules for numbers. */
internal open class KittenEspeak(private val voice: String, private val espeak: Espeak, private val normalize: ((String) -> String)?) : KittenFrontend() {
    override fun tokens(text: String): Tokens {
        val s = if (normalize == null) text else unify(normalize.invoke(text))
        // Words and marks in turn; words may be empty
        val words = ArrayList<String>()
        val between = ArrayList<String>()
        var from = 0
        for (m in marks.findAll(s)) {
            if (normalize != null && inside(s, m)) continue
            words += s.substring(from, m.range.first).trim()
            between += m.value
            from = m.range.last + 1
        }
        words += s.substring(from).trim()
        val said = words.mapTo(ArrayList()) { if (it.isEmpty()) "" else ask(it) }
        // Quotes and brackets do not end a clause: the words around them are said together
        var i = 0
        while (i < words.size) {
            var last = i
            while (last < between.size && words[last].isNotEmpty() && words[last + 1].isNotEmpty() && between[last].all { it in INLINE || it.isWhitespace() }) last++
            if (last > i) together(said, i, words.subList(i, last + 1))
            i = last + 1
        }
        val out = Tokens(table)
        for (k in words.indices) {
            add(out, finish(words[k], said[k]))
            if (k < between.size) add(out, between[k].replace('«', '“').replace('»', '”'))
        }
        return out
    }

    /** Puts the sounds of [group], asked for as one clause, in [said] from [at] on, when each part has as many words as alone. */
    private fun together(said: MutableList<String>, at: Int, group: List<String>) {
        val counts = group.indices.map { spoken(said[at + it]).size }
        val all = spoken(ask(group.joinToString(" ")))
        if (0 in counts || counts.sum() != all.size) return
        var from = 0
        for ((k, n) in counts.withIndex()) {
            said[at + k] = all.subList(from, from + n).joinToString(" ")
            from += n
        }
    }

    protected fun spoken(answer: String) = answer.split(' ').filter { it.isNotEmpty() }

    /** What espeak-ng says for the words between two marks. */
    protected open fun ask(words: String): String = symbols(espeak.ipa(voice, words))

    /** The last word on the [answer] for [words]. */
    protected open fun finish(words: String, answer: String): String = answer

    /** A mark that belongs to a time (14:30) or to a short form (U.S.). */
    private fun inside(s: String, m: MatchResult): Boolean {
        if (m.value.length != 1 || m.value[0] !in ".:") return false
        val before = s.getOrElse(m.range.first - 1) { ' ' }
        val after = s.getOrElse(m.range.last + 1) { ' ' }
        return before.isDigit() && after.isDigit() || m.value == "." && before.isLetter() && after.isLetter()
    }

    companion object {
        private val marks = Regex("(?:\\s*(?:[;:!?¡¿—…\"«»“”(){}\\[\\]]|(?<![0-9])[,.]|[,.](?![0-9]))+\\s*)+")
        private const val INLINE = "\"«»“”()[]{}"
        private val languageTag = Regex("\\((?:_?[a-z0-9]_?){2,3}(?:-(?:_?[a-z0-9]_?)+)*\\)")
        private val dash = Regex("\\s[-–]+\\s|\\s*—\\s*|(?<=\\p{L})–(?=\\p{L})")
        private val spaces = Regex("\\s+")

        private fun unify(text: String): String {
            val s = Unicode.normalize(text, Form.NFC).replace('’', '\'').replace('[', '(').replace(']', ')')
            return spaces.replace(dash.replace(s, " — "), " ").trim()
        }

        /** Sounds of two letters that are one symbol of the model. */
        private val PAIRS = listOf("aɪ" to "I", "aʊ" to "W", "dz" to "ʣ", "dʒ" to "ʤ", "eɪ" to "A", "oʊ" to "O", "ss" to "S", "ts" to "ʦ", "tʃ" to "ʧ", "ɔɪ" to "Y", "əʊ" to "Q")

        /** Sounds the voices were trained to know by another sign. */
        private val FOLD = listOf("ɭ" to "l", "ɫ" to "l", "ɵ" to "ø", "ε" to "ɛ")

        /** An answer of espeak-ng ("_" between the sounds) in the symbols of the model. */
        internal fun symbols(ipa: String): String = languageTag.replace(ipa, "").split(' ').joinToString(" ") { word ->
            word.split('_').joinToString("") { sound ->
                var s = sound
                for ((a, b) in PAIRS) s = s.replace(a, b)
                for ((a, b) in FOLD) s = s.replace(a, b)
                s.replace("-", "")
            }
        }
    }
}

/**
 * espeak-ng puts the stress of one Russian word in ten on the wrong vowel. The words get their stress from the dictionary and the small
 * models of the TinyVoca voice; where the two differ, it is moved, and the two vowels change as they do in espeak-ng's own words.
 */
internal class KittenRussian(espeak: Espeak, data: TinyData) : KittenEspeak("ru", espeak, RussianStress(data).let { s -> { text: String -> s.accentuate(RussianNormalizer.normalize(text)) } }) {
    override fun ask(words: String): String = super.ask(words.replace("+", ""))

    override fun finish(words: String, answer: String): String {
        val written = word.findAll(words).map { it.value }.toList()
        val spoken = spoken(answer)
        if (written.size != spoken.size) return answer
        return spoken.indices.joinToString(" ") { moved(written[it].lowercase(), spoken[it]) }
    }

    internal companion object {
        private const val LETTERS = "аеёиоуыэюя"
        private const val SOUNDS = "ɑaʌoøeɛiɪuyɨəɔ"
        private val word = Regex("[\\p{L}+]+(?:-[\\p{L}+]+)*")

        /** [spoken] with its stress on the vowel that has "+" (or is "ё") in [written]. */
        fun moved(written: String, spoken: String): String {
            val letters = written.filter { it in LETTERS }
            if (letters.length < 2 || '-' in written) return spoken
            var want = written.substringBefore('+', "").takeIf { '+' in written }?.count { it in LETTERS } ?: letters.indexOf('ё')
            val at = spoken.indices.filter { spoken[it] in SOUNDS }
            val has = at.indices.filter { at[it] > 0 && spoken[at[it] - 1] == 'ˈ' }
            if (want < 0 || at.size != letters.length || has.size != 1 || has[0] == want) return spoken
            val b = StringBuilder(spoken)
            b.setCharAt(at[want], stressed(letters[want], spoken[at[want]]))
            b.setCharAt(at[has[0]], unstressed(letters[has[0]], spoken[at[has[0]]], has[0] == want - 1 || has[0] == at.lastIndex))
            b.setCharAt(at[has[0]] - 1, ' ')
            b.insert(at[want], 'ˈ')
            return b.toString().replace(" ", "")
        }

        private fun stressed(letter: Char, sound: Char) = when (letter) {
            'а', 'я' -> 'ɑ'
            'о' -> 'o'
            'ё' -> 'ø'
            'е' -> if (sound == 'y') 'ɛ' else 'e'
            'и' -> if (sound == 'ɪ') 'i' else sound
            else -> sound
        }

        private fun unstressed(letter: Char, sound: Char, near: Boolean) = when (letter) {
            'а', 'я' -> if (near) 'a' else 'ʌ'
            'о' -> 'ʌ'
            'е' -> if (sound == 'ɛ') 'y' else 'i'
            else -> sound
        }
    }
}
