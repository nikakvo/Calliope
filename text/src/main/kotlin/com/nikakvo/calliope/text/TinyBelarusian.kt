// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Belarusian text for the TinyVoca voice SmallBE_TTS by archivartaunik (MIT). The sounds come from
// BelG2P (package org.alex73.fanetyka, LGPL-3.0), stress and borders of the words from GrammarDB
// (CC BY-SA 4.0), both by Aleś Bułojčyk and contributors.
package com.nikakvo.calliope.text

import org.alex73.fanetyka.impl.Fanetyka3
import org.alex73.fanetyka.impl.FanetykaConfig
import org.alex73.fanetyka.impl.WordBase
import org.alex73.fanetyka.impl.str.ToStringIPA
import org.alex73.fanetyka.utils.ReadResource
import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

internal class TinyBelarusian(private val data: TinyData) : TinyFrontend(TinyTables.be) {
    private val config by lazy { config(data) }
    private val sounds = table.names.drop(table.firstSound).toSet()

    override fun tokens(text: String): Tokens = tokensOf(ipa(BelarusianNormalizer.normalize(text)))

    /** Sounds of a text without numbers, with its marks. */
    internal fun ipa(text: String): String {
        val out = StringBuilder()
        val word = StringBuilder()
        val words = ArrayList<String>()
        fun flush() {
            out.append(sounds(words))
            words.clear()
        }
        for ((i, c) in text.withIndex()) {
            if (isLetter(c) && (c != '-' || i == 0 || isLetter(text[i - 1]))) {
                word.append(c)
                continue
            }
            if (word.isNotEmpty()) {
                words += word.toString()
                word.clear()
            } else if (c == ' ') out.append(' ')
            if (c != ' ') {
                flush()
                out.append(c)
            }
        }
        if (word.isNotEmpty()) words += word.toString()
        flush()
        return out.toString()
    }

    /** The rules refuse some strings that are no words: then every word on its own, without the bad ones. */
    private fun sounds(words: List<String>): String {
        if (words.isEmpty()) return ""
        try {
            return Fanetyka3(config).run { calcFanetyka(words); toString(ToStringIPA()) }
        } catch (e: Exception) {
            return if (words.size == 1) "" else words.map { sounds(listOf(it)) }.filter { it.isNotEmpty() }.joinToString(" ")
        }
    }

    private fun tokensOf(ipa: String): Tokens {
        var s = Unicode.normalize(ipa, Form.NFC)
        s = String(CharArray(s.length) { QUOTES[s[it]] ?: s[it] })
        s = s.replace(dots, "…").replace(dashes, "—").replace('-', ' ')
        val out = Tokens(table)
        var stress = 0
        var space = false
        var i = 0
        fun sound(name: String) {
            if (space && out.lastIsSound()) out.add(SP)
            space = false
            val vowel = name in table.vowels
            out.add(name, if (vowel) stress else 0)
            if (vowel) stress = 0
        }
        while (i < s.length) {
            val c = s[i]
            if (c == 'ˈ' || c == 'ˌ') {
                if (stress == 0) stress = if (c == 'ˈ') 1 else 2
            } else if (c.isWhitespace()) space = true
            else if (c in MARKS) {
                space = false
                stress = 0
                if (out.size == 0 || out.name(out.size - 1) != c.toString()) out.add(c.toString())
            } else {
                val n = (LONGEST downTo 1).firstOrNull { i + it <= s.length && s.substring(i, i + it) in SOUNDS }
                if (n != null) {
                    val long = s.getOrNull(i + n) == 'ː'
                    val name = SOUNDS.getValue(s.substring(i, i + n))
                    sound(if (long && "${name}ː" in sounds) "${name}ː" else name)
                    i += n + if (long) 1 else 0
                    continue
                }
                if (c != 'ː' && Character.getType(c) != Character.FORMAT.toInt() && Character.getType(c) != Character.NON_SPACING_MARK.toInt()) sound(UNK)
            }
            i++
        }
        return out
    }

    private companion object {
        const val MARKS = ",.?!;:\"'()—…"
        const val LETTERS = "ёйцукенгшўзх'фывапролджэячсмітьбюґ|-\u0301\u02BC\u2019\u00B4"
        val dots = Regex("\\.{3,}")
        val dashes = Regex("-{2,}|\\s-\\s")
        val QUOTES = ("‘’‚‛`´".associateWith { '\'' } + "“”„‟«»".associateWith { '"' } + "–―".associateWith { '—' } + "[{".associateWith { '(' } + "]}".associateWith { ')' })

        fun isLetter(c: Char) = c.lowercaseChar() in LETTERS

        /** Sounds of BelG2P in the names of the model; the others have the same name. */
        val SOUNDS = (("a ɐ ɛ i ɔ u ɨ ə ɪ p pʲ b bʲ f fʲ β βʲ w m mʲ ɱ t tʲ d dʲ s sʲ z zʲ n nʲ ɫ lʲ r t͡s t͡sʲ d͡z d͡zʲ ʂ ʐ t͡ʂ d͡ʐ j k kʲ ɡ ɡʲ x xʲ ɣ ɣʲ").split(' ').associateWith { it } +
            ("ʋ=v ʋʲ=vʲ β\u031E=β β\u031Eʲ=βʲ u̯=w t\u032A=t t\u032Aʲ=tʲ d\u032A=d d\u032Aʲ=dʲ s\u032A=s s\u0331ʲ=sʲ z\u032A=z z\u0331ʲ=zʲ n\u032A=n t͡s\u032A=t͡s t͡\u035Fsʲ=t͡sʲ d͡z\u032A=d͡z " +
                "d͡\u035Fzʲ=d͡zʲ ʃ=ʂ ʒ=ʐ t͡ʃ=t͡ʂ d͡ʒ=d͡ʐ g=ɡ gʲ=ɡʲ ɦ=ɣ ɦʲ=ɣʲ").split(' ').associate { it.substringBefore('=') to it.substringAfter('=') })
            .mapKeys { Unicode.normalize(it.key, Form.NFC) }
        val LONGEST = SOUNDS.keys.maxOf { it.length }

        private var shared: FanetykaConfig? = null

        /** The rules keep their tables in static fields: one set for all voices. */
        @Synchronized
        fun config(data: TinyData): FanetykaConfig = shared ?: run {
            val files = HashMap<String, String>()
            for (part in data.asset("be/tables.txt").decodeToString().split("\n=== ").drop(1)) files[part.substringBefore('\n')] = part.substringAfter('\n')
            ReadResource.source = java.util.function.Function { files[it] }
            FanetykaConfig(BelarusianWords(data.asset("be/lexicon.bin"), files.getValue("odd.txt"), files.getValue("fan.txt"))).also { shared = it }
        }
    }
}

/**
 * Two million word forms as an automaton (made by be_lexicon.py, which describes the format). The marks
 * for stress and borders are inside the words, so the search follows them besides the letters asked for.
 */
internal class BelarusianWords(private val bytes: ByteArray, odd: String, own: String) : WordBase {
    private val root = int(4)
    private val labels = String(bytes, 9, bytes[8].toInt(), Charsets.UTF_8)
    private val arcs = 9 + bytes[8]
    private val odd = odd.lines().filter { it.isNotEmpty() }.map { it.split('\t') }.groupBy({ it[0] }) { word(it[2], it[1], it[3].toInt()) }
    private val own = own.lines().filter { it.isNotEmpty() }.associate { it.substringBefore('\t') to it.substringAfter('\t') }

    private fun int(at: Int) = (bytes[at].toInt() and 255 shl 24) or (bytes[at + 1].toInt() and 255 shl 16) or (bytes[at + 2].toInt() and 255 shl 8) or (bytes[at + 3].toInt() and 255)

    private fun word(form: String, written: String, bits: Int) = WordBase.Word(form, written, bits and 1 != 0, bits and 2 != 0, bits and 4 != 0, bits and 32 != 0)

    override fun pronunciation(word: String): String? = own[word]

    override fun find(word: String): List<WordBase.Word> {
        val out = ArrayList<Pair<Int, WordBase.Word>>()
        val form = StringBuilder()
        fun walk(node: Int, at: Int) {
            var arc = node
            while (true) {
                val a = int(arcs + 4 * arc)
                val label = a ushr 25
                val next = a and 0xFFFFFF
                if (label >= FLAGS) {
                    if (at == word.length) out += ((label shr 3) and 3) to form.toString().let { word(it, it.filter { c -> c != '/' && c != '|' }, label) }
                } else {
                    val c = labels[label]
                    val step = if (c == '\u0301' || c == '/' || c == '|') 0 else if (at < word.length && (c == word[at] || c == 'ґ' && word[at] == 'г')) 1 else -1
                    if (step >= 0) {
                        form.append(c)
                        walk(next, at + step)
                        form.setLength(form.length - 1)
                    }
                }
                if (a and (1 shl 24) != 0) return
                arc++
            }
        }
        if (word.isNotEmpty()) walk(root, 0)
        return out.sortedBy { it.first }.map { it.second } + odd[word].orEmpty()
    }

    private companion object {
        const val FLAGS = 64
    }
}
