// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Luganda rules of the TinyVoca voice, ported from tiny-voca-lg by Henry Hale
// (https://github.com/henryhale/tiny-voca-lg, Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/** Luganda is written almost as it sounds, so the rules stand where other voices ask espeak-ng. */
internal class TinyLuganda : TinyEspeakFrontend(TinyTables.lg, "lg", Espeak { _, piece -> ipa(piece) }) {
    override fun prepare(text: String) = LugandaNormalizer.normalize(super.prepare(text))

    internal companion object {
        private val VOWELS = mapOf('a' to "ɐ ɑː", 'e' to "ɛ eɪ", 'i' to "i iː", 'o' to "ɔ oː", 'u' to "ʊ uː").mapValues { it.value.split(' ') }
        private val PAIRS = mapOf("ny" to listOf("n", "j"), "ky" to listOf("tʃ"), "gy" to listOf("dʒ"), "sh" to listOf("ʃ"), "ch" to listOf("tʃ"))
        private val LETTERS = ("b=b c=tʃ d=d f=f g=ɡ h=h j=dʒ k=k l=l m=m n=n p=p q=k r=ɾ s=s t=t v=v w=w x=k_s y=j z=z ŋ=ŋ")
            .split(' ').associate { it[0] to it.substring(2).split('_') }
        private val word = Regex("[a-zŋ']+")
        private val marks = Regex("\\p{M}+")

        fun ipa(piece: String): String {
            val s = marks.replace(Unicode.normalize(piece.lowercase().replace('\u02BC', '\''), Form.NFD), "").replace("ng'", "ŋ")
            return word.findAll(s).map { sounds(it.value).joinToString("_") }.filter { it.isNotEmpty() }.joinToString(" ")
        }

        /** A double vowel is long, a double consonant is said twice. */
        fun sounds(w: String): List<String> {
            val out = ArrayList<String>()
            var i = 0
            while (i < w.length) {
                val c = w[i]
                val vowel = VOWELS[c]
                val pair = PAIRS[w.substring(i, minOf(i + 2, w.length))]
                val twice = if (w.getOrNull(i + 1) == c) PAIRS[w.substring(i + 1, minOf(i + 3, w.length))] else null
                when {
                    vowel != null -> if (w.getOrNull(i + 1) == c) { out += vowel[1]; i += 2 } else { out += vowel[0]; i++ }
                    twice != null -> { if (c == 'n') out += "n" else out += twice; out += twice; i += 3 }
                    pair != null -> { out += pair; i += 2 }
                    else -> { LETTERS[c]?.let { out += it }; i++ }
                }
            }
            return out
        }
    }
}

/** Numbers, money, times, titles, loanwords and initials in Luganda words. */
internal object LugandaNormalizer {
    private fun list(s: String) = s.split('|')
    private val UNITS = list("|emu|bbiri|ssatu|nnya|ttaano|mukaaga|musanvu|munaana|mwenda")
    private val TENS = list("|kkumi|amakumi abiri|amakumi asatu|amakumi ana|amakumi ataano|nkaaga|nsanvu|kinaana|kyenda")
    private val HUNDREDS = list("|kikumi|bibiri|bisatu|bina|bitaano|lukaaga|lusanvu|lunaana|lwenda")
    private val THOUSANDS = list("|lukumi|enkumi bbiri|enkumi ssatu|enkumi nnya|enkumi ttaano|kakaaga|kasanvu|kanaana|kenda")
    /** One to five agree with the noun they count: tens of thousands, then millions. */
    private val CLASS_4 = list("|gumu|ebiri|esatu|ena|etaano")
    private val CLASS_14 = list("|bumu|bubiri|busatu|buna|butaano")
    private const val JOIN = " mu "
    private val TITLES = mapOf("dr" to "dokita", "prof" to "pulofeesa", "owek" to "owekitiibwa")
    private val RESPELLED = ("ok=okee okay=okee dr=dokita doctor=dokita prof=pulofeesa professor=pulofeesa owek=owekitiibwa president=pulezidenti minister=minisita " +
        "police=poliisi school=sukulu bus=bbaasi taxi=takisi phone=fooni computer=kompyuta internet=yintaneti email=imeeri radio=leediyo tv=ttivvi television=ttivvi " +
        "covid=kovidi whatsapp=wasaapu facebook=feesibuuku youtube=yuutuubu").split(' ').associate { it.substringBefore('=') to it.substringAfter('=') }
    private val LETTERS = "ee bbi ssi ddi ii efu jji eeci aayi jjee kke eru emu enu oo pi kyu aa esi tti yu vi dabuliyu eksi wayi zeddi".split(' ')

    private const val N = "([0-9]{1,3}(?:,[0-9]{3})+(?:\\.[0-9]+)?|[0-9]+(?:\\.[0-9]+)?)"
    private const val B = "(?<![A-Za-z0-9_])"
    private const val E = "(?![A-Za-z0-9_])"
    private fun any(s: String) = Regex(s, RegexOption.IGNORE_CASE)
    private val title = any("$B(dr|prof|owek)\\.")
    private val time = any("$B(?:e?ssaawa +)?([0-9]{1,2}):([0-9]{2})$E")
    private val moneyFirst = any("$B(?:ugx|ushs?|shs?)\\.? ?$N(?: ?/[=-])?")
    private val moneyLast = any("$N ?(?:/[=-]|(?:ugx|shs?)$E)")
    private val dollars = Regex("\\$ ?$N")
    private val percent = Regex("$N ?%")
    private val phone = Regex("(?:\\+|(?<![0-9A-Za-z.,])0(?=[0-9]))[0-9]+(?:[ -][0-9]+)*")
    private val plain = Regex(N)
    private val word = Regex("(?<![A-Za-z0-9'\u00C0-\u024F])[A-Za-z]+(?![A-Za-z0-9'\u00C0-\u024F])")
    private val spaces = Regex(" {2,}")

    private fun digits(s: String) = s.filter { it in '0'..'9' }.map { if (it == '0') "zeero" else UNITS[it - '0'] }.joinToString(" ")

    private fun below100(n: Int, forms: List<String>): String {
        val one = forms.getOrElse(n % 10) { UNITS[n % 10] }
        return when {
            n < 10 -> one
            n % 10 == 0 -> TENS[n / 10]
            n < 20 -> "kkumi " + (if (one[0] in "aeiou") "n'" else "na ") + one
            else -> TENS[n / 10] + JOIN + one
        }
    }

    private fun below1000(n: Int, forms: List<String> = UNITS) =
        listOf(HUNDREDS[n / 100], if (n % 100 > 0) below100(n % 100, forms) else "").filter { it.isNotEmpty() }.joinToString(JOIN)

    private fun thousands(n: Int): String = if (n < 10) THOUSANDS[n] else
        (if (n / 10 == 1) "omutwalo" else "emitwalo " + below1000(n / 10, CLASS_4)) + if (n % 10 > 0) JOIN + THOUSANDS[n % 10] else ""

    internal fun number(n: Long): String {
        if (n == 0L) return "zeero"
        if (n >= 1_000_000_000_000L) return digits(n.toString())
        val parts = ArrayList<String>()
        fun large(k: Int, one: String, many: String) { if (k > 0) parts += if (k == 1) one else many + " " + below1000(k, CLASS_14) }
        large((n / 1_000_000_000).toInt(), "akawumbi", "obuwumbi")
        large((n / 1_000_000 % 1000).toInt(), "akakadde", "obukadde")
        (n / 1000 % 1000).toInt().let { if (it > 0) parts += thousands(it) }
        (n % 1000).toInt().let { if (it > 0) parts += below1000(it) }
        return parts.joinToString(JOIN)
    }

    private fun amount(s: String): String {
        val whole = s.replace(",", "").substringBefore('.')
        val fraction = s.substringAfter('.', "")
        val said = if (whole.length > 1 && whole[0] == '0' || whole.length > 18) digits(whole) else number(whole.toLong())
        return said + if (fraction.isEmpty()) "" else " pointi " + digits(fraction)
    }

    /** Luganda counts the hours from seven in the morning: 13:30 is half past seven, a time after "essaawa" is one already. */
    private fun clock(hour: Int, minute: Int): String = "essaawa " + number((if (hour % 12 == 0) 12 else hour % 12).toLong()) + when (minute) {
        0 -> ""
        30 -> " n'ekitundu"
        else -> " n'eddakiika " + number(minute.toLong())
    }

    fun normalize(text: String): String {
        val shouted = text.none { it in 'a'..'z' }
        var s = title.replace(text) { TITLES.getValue(it.groupValues[1].lowercase()) }
        s = time.replace(s) { m ->
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toInt()
            if (h > 23 || min > 59) m.value else clock(if (m.value[0] in '0'..'9') h + 6 else h, min)
        }
        s = moneyFirst.replace(s) { "siringi " + amount(it.groupValues[1]) }
        s = moneyLast.replace(s) { "siringi " + amount(it.groupValues[1]) }
        s = dollars.replace(s) { "doola " + amount(it.groupValues[1]) }
        s = percent.replace(s) { "ebitundu " + amount(it.groupValues[1]) + " ku kikumi" }
        s = phone.replace(s) { digits(it.value) }
        s = plain.replace(s) { amount(it.value) }.replace("&", " ne ")
        s = word.replace(s) { m ->
            val w = m.value
            RESPELLED[w.lowercase()] ?: if (!shouted && w.length in 2..5 && w.all { it.isUpperCase() }) w.map { LETTERS[it - 'A'] }.joinToString(" ") else w
        }
        return spaces.replace(s, " ").trim()
    }
}
