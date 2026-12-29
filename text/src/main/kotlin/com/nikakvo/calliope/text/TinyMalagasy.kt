// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Malagasy rules of the TinyVoca voice, ported from mg_text.py of mg-voca by darioooooo0o
// (https://huggingface.co/darioooooo0o/malagasy-tts-mgvoca, Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/** One sound per letter; the model learned the rest from its recordings. */
internal class TinyMalagasy : TinyFrontend(TinyTables.mg) {
    /** A token is a letter: about 12 seconds of speech. */
    override val maxTokens get() = 200

    override fun tokens(text: String): Tokens = read(MalagasyNormalizer.normalize(text))

    /** [text] has no numbers any more. */
    fun read(text: String): Tokens {
        val out = Tokens(table)
        for (m in piece.findAll(text)) {
            val w = m.value
            if (!w[0].isLetter()) {
                if (out.size == 0 || out.name(out.size - 1) != w) out.add(w)
                continue
            }
            if (out.lastIsSound()) out.add(SP)
            val letters = w.lowercase().filter { it != '\'' && it != '-' }.mapNotNull { LETTERS[it] ?: LETTERS[Unicode.normalize(it.toString(), Form.NFD)[0]] }
            val stressed = stressed(letters)
            letters.forEachIndexed { i, (sound, mark) -> out.add(sound, if (stressed == null) mark else if (i == stressed) 1 else 0) }
        }
        return out
    }

    private companion object {
        val LETTERS: Map<Char, Pair<String, Int>> = "bdfghjklmnñprstvzcqwxaeiyoôu".associate { it to (it.toString() to 0) } +
            // A grave accent marks the stress, "ô" is a vowel of its own
            ("àa1 áa1 âa0 äa0 èe1 ée0 êe0 ëe0 ìi1 íi1 îi0 ïi0 ỳy1 ýy1 òo1 óo1 öo0 ùu1 úu1 ûu0 üu0 çs0 ŋñ0").split(' ').associate { it[0] to (it[1].toString() to it[2].digitToInt()) }
        const val VOWELS = "aeiyoôu"
        val piece = Regex("\\p{L}+(?:['-]\\p{L}+)*|[,.?!;:\"'()\\u2014\\u2026]")

        /** The place of the stress; null when the writer has marked it, -1 for words of one syllable. */
        fun stressed(letters: List<Pair<String, Int>>): Int? {
            if (letters.any { it.second == 1 }) return null
            val vowels = letters.indices.filter { letters[it].first in VOWELS }
            if (vowels.size < 2) return -1
            val word = letters.joinToString("") { it.first }
            val weak = vowels.size >= 3 && (word.endsWith("ka") || word.endsWith("tra") || word.endsWith("na"))
            return vowels[vowels.size - if (weak) 3 else 2]
        }
    }
}

/** Numbers, dates, times, money, short forms and app words in Malagasy words. The small parts of a number come first. */
internal object MalagasyNormalizer {
    private fun list(s: String) = s.split('|')
    private val UNITS = list("aotra|iray|roa|telo|efatra|dimy|enina|fito|valo|sivy")
    private val TENS = list("|folo|roapolo|telopolo|efapolo|dimampolo|enimpolo|fitopolo|valopolo|sivifolo")
    private val HUNDREDS = list("|zato|roanjato|telonjato|efajato|dimanjato|eninjato|fitonjato|valonjato|sivinjato")
    private val MONTHS = list("Janoary|Febroary|Martsa|Aprily|Mey|Jona|Jolay|Aogositra|Septambra|Oktobra|Novambra|Desambra")
    private val TITLES = mapOf("atoa" to "Andriamatoa", "rtoa" to "Ramatoa", "rtsk" to "Ramatoakely", "dr" to "Dokotera", "pr" to "Profesora")
    private val RESPELLED = ("paramètres=paramètra|paramètre=paramètra|parametres=paramètra|wifi=waify|wi-fi=waify|bluetooth=blotota|email=imely|e-mail=imely|mail=mely|" +
        "whatsapp=watsapy|facebook=fesboky|messenger=mesenjera|mvola=emvola|orange=oranjy|money=mony|airtel=ertely|telma=telma|crédit=kredy|credit=kredy|code=kaody|" +
        "pin=piny|promo=pirômô|panier=panie|ok=okey|okay=okey|internet=internety|application=aplikasiô|app=apy|mode=môda|bonjour=bonjora|merci=mersy|taxi=taksy|" +
        "gps=jy py esy|sms=esy emy esy|pdf=py dy efa|selfie=selfy|video=vidéo|vidéo=videô|photo=fôtô|contact=kôntakta|menu=meny|kg=kilao|km=kilometatra|" +
        "cm=santimetatra|mn=minitra").split('|').associate { it.substringBefore('=') to it.substringAfter('=') }

    private const val B = "(?<![\\p{L}\\p{N}_])"
    private const val E = "(?![\\p{L}\\p{N}_])"
    private fun any(s: String) = Regex(s, RegexOption.IGNORE_CASE)
    private val phone = Regex("${B}0[0-9]{2}(?: [0-9]{2,3}){2,4}$E")
    private val ordinal = any("${B}faha-?\\s?([0-9]+)$E")
    private val title = any("$B(atoa|rtoa|rtsk|dr|pr)\\.?(?=\\s|$)")
    private val andSoOn = any("${B}sns$E")
    private val moneyFirst = Regex("$B(?:Ar|MGA)\\.?\\s?([0-9][0-9 .,]*[0-9]|[0-9])")
    private val grouped = Regex("$B[0-9]{1,3}(?:[ .][0-9]{3})+$E")
    private val date = Regex("$B([0-9]{1,2})[/.]([0-9]{1,2})[/.]([0-9]{4}|[0-9]{2})$E")
    private val money = Regex("([0-9])\\s?(?:Ar|MGA)$E")
    private val time = Regex("([0-9]{1,2})[:h]([0-9]{2})")
    private val percent = Regex("([0-9]+)\\s?%")
    private val plain = Regex("[0-9]+(?:[.,][0-9]+)?")
    private val respelled = any("(?<![\\p{L}\\p{N}_-])(?:" + RESPELLED.keys.sortedByDescending { it.length }.joinToString("|") + ")(?![\\p{L}\\p{N}_-])")
    private val dots = Regex("\\.{3,}")
    private val dashes = Regex("-{2,}|\\s-\\s")
    private val spaces = Regex("\\s+")

    private fun digits(s: String) = s.map { UNITS[it - '0'] }.joinToString(" ")

    internal fun number(n: Long): String {
        if (n < 10) return UNITS[n.toInt()]
        val u = (n % 10).toInt()
        val t = (n / 10 % 10).toInt()
        val h = (n / 100 % 10).toInt()
        val unit = if (u == 1) "iraika" else UNITS[u]
        val low = when {
            u == 0 -> TENS[t]
            t == 0 -> unit
            t == 1 -> "$unit ambin'ny folo"
            else -> "$unit amby ${TENS[t]}"
        }
        val small = listOf(low, HUNDREDS[h]).filter { it.isNotEmpty() }.joinToString(if (n < 1000) " amby " else " sy ")
        val parts = arrayListOf(small)
        fun large(d: Int, one: String, word: String) { if (d > 0) parts += if (d == 1) one else "${UNITS[d]} $word" }
        large((n / 1000 % 10).toInt(), "arivo", "arivo")
        large((n / 10_000 % 10).toInt(), "iray alina", "alina")
        large((n / 100_000 % 10).toInt(), "iray hetsy", "hetsy")
        if (n >= 1_000_000) parts += number(n / 1_000_000) + " tapitrisa"
        return parts.filter { it.isNotEmpty() }.joinToString(" sy ")
    }

    private fun number(s: String) = if (s.length <= 12) number(s.toLong()) else digits(s)

    private fun ordinal(n: String): String {
        val w = number(n)
        return if (w == "iray") "voalohany" else if (w[0] in "aeiouy") "fah$w" else "faha$w"
    }

    private fun day(m: MatchResult): String {
        val (d, mo, y) = m.destructured
        if (d.toInt() !in 1..31 || mo.toInt() !in 1..12) return m.value
        return (if (d.toInt() == 1) "voalohany" else number(d)) + " " + MONTHS[mo.toInt() - 1] + " " + number(y.toLong() + if (y.length == 2) 2000 else 0)
    }

    /** The rules of the maker. */
    fun original(text: String): String {
        var s = clean(text)
        s = phone.replace(s) { m -> m.value.split(' ').joinToString(", ") { if (it[0] == '0') digits(it) else number(it) } }
        s = ordinal.replace(s) { ordinal(it.groupValues[1]) }
        s = title.replace(s) { TITLES.getValue(it.groupValues[1].lowercase()) }
        s = andSoOn.replace(s, "sy ny sisa")
        s = moneyFirst.replace(s) { it.groupValues[1] + " Ar" }
        s = grouped.replace(s) { m -> m.value.filter { it in '0'..'9' } }
        s = date.replace(s, ::day)
        s = money.replace(s) { it.groupValues[1] + " ariary" }
        s = time.replace(s) { number(it.groupValues[1]) + " ora sy " + number(it.groupValues[2]) + " minitra" }
        s = percent.replace(s) { number(it.groupValues[1]) + " isan-jato" }
        s = plain.replace(s) { m ->
            val at = m.value.indexOfFirst { it == '.' || it == ',' }
            if (at < 0) number(m.value) else number(m.value.substring(0, at)) + " faingo " + digits(m.value.substring(at + 1))
        }
        s = respelled.replace(s) { RESPELLED.getValue(it.value.lowercase()) }
        return spaces.replace(s, " ").trim()
    }

    fun clean(text: String): String {
        val s = Unicode.normalize(Unicode.normalize(text, Form.NFKC), Form.NFC).map { c ->
            when (c) {
                '\u2018', '\u2019', '\u201A', '\u201B', '`', '\u00B4' -> '\''
                '\u201C', '\u201D', '\u201E', '\u201F', '\u00AB', '\u00BB' -> '"'
                '\u2013', '\u2015' -> '\u2014'
                '[', '{' -> '('
                ']', '}' -> ')'
                else -> c
            }
        }.joinToString("")
        return dashes.replace(dots.replace(s, "\u2026"), "\u2014")
    }

    private const val N = "([0-9]{1,3}(?:[ .,][0-9]{3})+(?![0-9])|[0-9]+(?:[.,][0-9]+)?)"
    private val ariary = Regex("$B(?:Ar|MGA)\\.?\\s?$N$E")
    private val euro = Regex("$N\\s?(?:€|EUR$E)|(?:€|${B}EUR)\\s?$N")
    private val dollar = Regex("$N\\s?(?:\\$|USD$E)|(?:\\$|${B}USD)\\s?$N")
    private val square = Regex("(?<=[0-9])\\s?(k?m)[\\u00B2]")
    private val metres = Regex("(?<=[0-9])\\s?m$E")
    private val degrees = Regex("(?<=[0-9])\\s?°\\s?C$E")
    private val fullHour = Regex("$B([0-9]{1,2})(?::00|h00|h)$E")
    private val partPercent = Regex("$N\\s?%")

    private fun whole(s: String) = if (Regex("[0-9]{1,3}(?:[ .,][0-9]{3})+").matches(s)) s.filter { it in '0'..'9' } else s
    private fun paid(m: MatchResult, name: String) = whole(m.groupValues[1] + m.groupValues[2]) + " " + name

    /** What the maker's rules leave out or read wrongly: other money, units, full hours, parts of a hundred. */
    fun improved(text: String): String {
        var s = text.replace('\u00A0', ' ').replace('\u202F', ' ')
        s = ariary.replace(s) { whole(it.groupValues[1]) + " Ar" }
        s = euro.replace(s) { paid(it, "eoro") }
        s = dollar.replace(s) { paid(it, "dolara") }
        s = square.replace(s) { (if (it.groupValues[1] == "km") " kilometatra" else " metatra") + " toradroa" }
        s = metres.replace(s, " metatra")
        s = degrees.replace(s, " degre")
        s = fullHour.replace(s) { m -> if (m.groupValues[1].toInt() <= 24) m.groupValues[1] + " ora" else m.value }
        return partPercent.replace(s) { m -> if (m.groupValues[1].all { it in '0'..'9' }) m.value else whole(m.groupValues[1]) + " isan-jato" }
    }

    fun normalize(text: String) = original(improved(text))
}
