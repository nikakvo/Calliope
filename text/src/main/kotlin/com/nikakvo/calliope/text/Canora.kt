// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Text side of the Canora voices, ported from the g2p files of EmpirioLabs.ai
// (https://huggingface.co/empiriolabsai, Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/** All Canora voices have the symbols of Kokoro-82M; "<7>" is a number without a symbol. */
internal val canoraSymbols = TinySymbols(
    "<bos> ; : , . ! ? <7> <8> — … \" ( ) “ ” <sp> ̃ ʣ ʥ ʦ ʨ ᵝ ꭧ A I <26> <27> <28> <29> <30> O <32> Q <34> S T <37> <38> W <40> Y ᵊ a b c d e f " +
        "<49> h i j k l m n o p q r s t u v w x y z ɑ ɐ ɒ æ <73> <74> β ɔ ɕ ç <79> ɖ ð ʤ ə <84> ɚ ɛ ɜ <88> <89> ɟ <91> ɡ <93> <94> <95> <96> <97> " +
        "<98> ɥ <100> ɨ ɪ ʝ <104> <105> <106> <107> <108> <109> ɯ ɰ ŋ ɳ ɲ ɴ ø <117> ɸ θ œ <121> <122> ɹ <124> ɾ ɻ <127> ʁ ɽ ʂ ʃ ʈ ʧ <134> ʊ ʋ <137> ʌ " +
        "ɣ ɤ <141> χ ʎ <144> <145> <146> ʒ ʔ <149> <150> <151> <152> <153> <154> <155> ˈ ˌ ː <159> <160> <161> ʰ <163> ʲ <165> <166> <167> <168> ↓ " +
        "<170> → ↗ ↘ <174> <175> <176> ᵻ",
    "a e i o u",
    "",
    "",
    firstSound = 17,
)

/** What all languages share: marks in one form, and espeak-ng asked for the words between two marks. */
internal abstract class CanoraFrontend(private val voice: String, private val espeak: Espeak) : TinyFrontend(canoraSymbols) {
    /** Numbers, dates and short forms in words. */
    protected abstract fun normalize(text: String): String

    /** Words as espeak-ng gets them. */
    protected open fun asked(words: String): String = words

    /** Its answer in the sounds of the model. */
    protected abstract fun symbols(ipa: String): String

    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        for ((words, mark) in chunks(normalize(text))) {
            val said = symbols(languageTag.replace(espeak.ipa(voice, asked(words)).replace("_", ""), "")).filter { it == ' ' || table.ids.containsKey(it.toString()) }
            val s = cleanSpaces(said)
            if (s.isEmpty()) continue
            if (out.size > 0) out.add(SP)
            for (c in s) out.add(if (c == ' ') SP else c.toString())
            if (mark == DASH) out.add(SP)
            if (mark.isNotEmpty()) out.add(mark)
        }
        return out
    }

    companion object {
        private const val DASH = "\u2014"
        private val languageTag = Regex("\\([a-z]{2,3}(?:-[a-z0-9]+)?\\)")
        internal const val WS = "[\\s\\u001C-\\u001F\\u0085\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000]"
        private val spaces = Regex("$WS+")
        private val apostrophes = Regex("[\u2018\u2019\u201A\u201B\u02BC\u00B4`]")
        private val quotes = Regex("[\u201C\u201D\u201E\u201F\u00AB\u00BB\u2039\u203A\"]")
        private val spacedDash = Regex("$WS[-\u2013\u2014]+$WS")
        private val dash = Regex("[\u2013\u2014]")
        private val dots = Regex("\\.{3,}")
        private val doubled = Regex("[!?]{2,}")
        private val marks = Regex("[;:,.!?\u2026\u2014\"()\\[\\]\\{\\}\u00BF\u00A1]+")

        /** The strongest mark counts. */
        private const val STRONG = "?!\u2026.;:\u2014,"

        internal fun cleanSpaces(s: String) = spaces.replace(s, " ").trim()

        internal fun nfc(s: String): String = Unicode.normalize(s, Form.NFC)

        /** One form for marks that are written in many ways. */
        internal fun unifyMarks(text: String): String {
            var t = text.replace("\u2026", "...")
            t = apostrophes.replace(t, "'")
            t = quotes.replace(t, "\"")
            t = spacedDash.replace(t, " \u2014 ")
            t = dash.replace(t, " \u2014 ")
            t = dots.replace(t, "\u2026")
            t = doubled.replace(t) { it.value.take(1) }
            return cleanSpaces(t)
        }

        /** A short form or an ordinal at the end takes the full stop of the sentence with it: put it back. */
        internal fun keepEnd(original: String, normalized: String): String {
            val o = original.trimEnd().lastOrNull() ?: return normalized
            val n = normalized.trimEnd()
            return if (o in ENDS && n.isNotEmpty() && n.last() !in ENDS) n + o else n
        }

        private const val ENDS = ".!?\u2026"

        /** Words and the mark after them (empty for a bracket or quote). */
        internal fun chunks(text: String): List<Pair<String, String>> {
            val out = ArrayList<Pair<String, String>>()
            fun add(words: String, punct: String) {
                val mark = STRONG.firstOrNull { it in punct }?.toString().orEmpty()
                if (words.isNotBlank()) out += words.trim() to mark
                else if (mark.isNotEmpty() && out.isNotEmpty() && out.last().second.isEmpty()) out[out.lastIndex] = out.last().first to mark
            }
            var from = 0
            for (m in marks.findAll(text)) {
                add(text.substring(from, m.range.first), m.value)
                from = m.range.last + 1
            }
            add(text.substring(from), "")
            return out
        }

        /** Sounds written with two letters by espeak-ng that are one symbol of the model. */
        internal val AFFRICATES = listOf(
            "t\u0361s" to "\u02A6", "d\u0361z" to "\u02A3", "t\u0361\u0283" to "\u02A7", "d\u0361\u0292" to "\u02A4", "t\u0361\u0255" to "\u02A8", "d\u0361\u0291" to "\u02A5",
            "ts" to "\u02A6", "dz" to "\u02A3", "t\u0283" to "\u02A7", "d\u0292" to "\u02A4", "t\u0255" to "\u02A8", "d\u0291" to "\u02A5",
        )
    }
}
