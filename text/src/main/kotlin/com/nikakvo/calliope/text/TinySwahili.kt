// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Swahili rules of the TinyVoca voice. Its maker (adoamesh) describes his spelling rules but does not publish them:
// these are written for Calliope after that description and give his own examples the same tokens.
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/** Swahili is written as it sounds, with the stress on the last vowel but one. */
internal class TinySwahili : TinyEspeakFrontend(TinyTables.sw, "sw", Espeak { _, piece -> ipa(piece) }) {
    /** The recordings of the training had 19 s on average, but a long sentence delays the first sound. */
    override val maxTokens get() = 200

    override fun prepare(text: String) = SwahiliNormalizer.normalize(super.prepare(text))

    internal companion object {
        private val SOUNDS = ("ng'=ŋ ng=ŋ_ɡ sh=ʃ ch=tʃ th=θ dh=ð gh=ɡ kh=h a=ɐ e=ɛ i=i o=ɔ u=uː b=b c=k d=d f=f g=ɡ h=h j=dʒ k=k l=l m=m n=n p=p q=k r=ɾ s=s t=t v=v " +
            "w=w x=k_s y=j z=z").split(' ').associate { it.substringBefore('=') to it.substringAfter('=').split('_') }
        private val VOWELS = setOf("ɐ", "ɛ", "i", "ɔ", "uː")
        private val word = Regex("[a-z']+")
        private val marks = Regex("\\p{M}+")

        fun ipa(piece: String): String =
            word.findAll(marks.replace(Unicode.normalize(piece.lowercase(), Form.NFD), "")).map { sounds(it.value).joinToString("_") }.filter { it.isNotEmpty() }.joinToString(" ")

        private fun sounds(w: String): List<String> {
            val out = ArrayList<String>()
            var i = 0
            while (i < w.length) {
                val n = (minOf(3, w.length - i) downTo 1).firstOrNull { w.substring(i, i + it) in SOUNDS }
                if (n != null) out += SOUNDS.getValue(w.substring(i, i + n))
                i += n ?: 1
            }
            val vowels = out.indices.filter { out[it] in VOWELS }
            val at = if (vowels.size > 1) vowels[vowels.size - 2] else vowels.firstOrNull() ?: return out
            out[at] = "\u02C8" + out[at]
            return out
        }
    }
}

/** Numbers, money, dates, times, units, short forms and initials in Swahili words. */
internal object SwahiliNormalizer {
    private val UNITS = "sifuri moja mbili tatu nne tano sita saba nane tisa".split(' ')
    private val TENS = "_ kumi ishirini thelathini arobaini hamsini sitini sabini themanini tisini".split(' ')
    private val MONTHS = "Januari Februari Machi Aprili Mei Juni Julai Agosti Septemba Oktoba Novemba Desemba".split(' ')
    private val LETTERS = "ei bi si di i efu ji echi ai jei kei eli emu eni o pi kyu ara esi ti yu vi dabliyu eksi wai zedi".split(' ')

    private fun digits(s: String) = s.filter { it in '0'..'9' }.map { UNITS[it - '0'] }.joinToString(" ")

    private fun below100(n: Int) = if (n < 10) UNITS[n] else TENS[n / 10] + if (n % 10 > 0) " na " + UNITS[n % 10] else ""

    internal fun number(n: Long): String {
        if (n < 100) return below100(n.toInt())
        if (n >= 1_000_000_000_000_000L) return digits(n.toString())
        val parts = ArrayList<String>()
        for ((size, name) in listOf(1_000_000_000_000L to "trilioni", 1_000_000_000L to "bilioni", 1_000_000L to "milioni")) {
            (n / size % 1000).let { if (it > 0) parts += "$name " + number(it) }
        }
        val k = (n / 1000 % 1000).toInt()
        if (k >= 100) parts += "laki " + UNITS[k / 100]
        if (k % 100 > 0) parts += "elfu " + below100(k % 100)
        val rest = (n % 1000).toInt()
        if (rest >= 100) parts += "mia " + UNITS[rest / 100]
        val last = rest % 100
        // "elfu moja mia tisa sitini na tatu", but "elfu moja na mia tano" and "elfu mbili na ishirini na mbili"
        return if (last == 0) parts.dropLast(1).let { if (it.isEmpty()) parts.last() else it.joinToString(" ") + " na " + parts.last() }
        else parts.joinToString(" ") + (if (last % 10 == 0 || last < 10 || rest < 100) " na " else " ") + below100(last)
    }

    private fun amount(s: String): String {
        val whole = s.replace(",", "").substringBefore('.')
        val fraction = s.substringAfter('.', "")
        return (if (whole.length > 1 && whole[0] == '0' || whole.length > 15 || whole.length > 6 && ',' !in s) digits(whole) else number(whole.toLong())) + if (fraction.isEmpty()) "" else " nukta " + digits(fraction)
    }

    private const val B = "(?<![A-Za-z0-9_])"
    private const val E = "(?![A-Za-z0-9_])"
    private const val N = "([0-9]{1,3}(?:,[0-9]{3})+(?:\\.[0-9]+)?|[0-9]+(?:\\.[0-9]+)?)"
    private const val SCALE = "(?: ?(milioni|bilioni|trilioni|elfu|laki|million|billion|trillion|bn|m)$E)?"
    private val SCALES = mapOf("million" to "milioni", "m" to "milioni", "billion" to "bilioni", "bn" to "bilioni", "trillion" to "trilioni")
    private fun any(s: String) = Regex(s, RegexOption.IGNORE_CASE)

    private val shorts = listOf(
        "Dkt\\." to "Daktari", "Dk\\." to "Daktari", "Dr\\." to "Daktari", "Prof\\." to "Profesa", "Bw\\." to "Bwana", "Bi\\." to "Bi", "Mhe?\\." to "Mheshimiwa", "Mch\\." to "Mchungaji",
        "Mt\\." to "Mtakatifu", "n\\. ?k\\. ?w\\." to "na kadhalika wa kadhalika", "n\\. ?k\\." to "na kadhalika", "k\\. ?m\\." to "kwa mfano", "k\\. ?v\\." to "kama vile", "y\\. ?a\\. ?n\\." to "yaani",
        "taz\\." to "tazama", "uk\\. ?(?=[0-9])" to "ukurasa ", "Na\\. ?(?=[0-9])" to "nambari ", "Jan\\." to "Januari", "Feb\\." to "Februari", "Ago\\." to "Agosti", "Sept\\." to "Septemba", "Okt\\." to "Oktoba",
        "Nov\\." to "Novemba", "Des\\." to "Desemba", "K\\. ?K\\." to "Kabla ya Kristo", "B\\. ?K\\." to "Baada ya Kristo", "KK" to "Kabla ya Kristo", "BK" to "Baada ya Kristo",
    ).map { (a, b) -> Regex("(?<![A-Za-z0-9_.])$a" + if (a.endsWith("\\.") || a.endsWith(")")) "" else E) to b }
    private val currency = mapOf("$" to "dola", "us$" to "dola", "usd" to "dola", "\u20AC" to "yuro", "eur" to "yuro", "\u00A3" to "pauni", "gbp" to "pauni")
    private const val SIGNS = "(US\\$|\\$|USD|EUR|GBP|\u20AC|\u00A3|KES|TZS|UGX|[KTU]?Shs?\\.?|[KTU]?Sh\\.?)"
    private val moneyFirst = any("(?<![A-Za-z0-9_$])$SIGNS ?$N$SCALE(?: ?/[=-])?")
    private val moneyLast = any("(?<![0-9.,])$N ?(?:/=|(USD|EUR|GBP|KES|TZS|UGX|\u20AC)$E)")
    private val isoDate = Regex("(?<![0-9-])([12][0-9]{3})-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])(?![0-9-])")
    private val date = Regex("(?<![0-9/.-])(0?[1-9]|[12][0-9]|3[01])([/.-])(0?[1-9]|1[0-2])\\2([12][0-9]{3})(?![0-9])")
    private val time = any("$B(saa +)?([0-9]{1,2})[:.]([0-5][0-9])$E(?![.,:][0-9])")
    private val phone = Regex("(?:\\+|(?<![0-9A-Za-z.,])0(?=[0-9]))[0-9]+(?:[ -][0-9]+)*")
    private val percent = Regex("$N ?(?:%|\u2030)")
    private val range = Regex("(?<![\\w.,-])([0-9][0-9,]*(?:\\.[0-9]+)?) ?[-\u2013\u2014] ?(?=[0-9][0-9,.]*%?(?![0-9A-Za-z-]))")
    private val ordinal = any("$B([wyl]a|cha) ([12])$E(?![.,:/][0-9])")
    private val UNITS_OF = mapOf(
        "km\u00B2" to "kilomita za mraba", "km2" to "kilomita za mraba", "m\u00B2" to "mita za mraba", "m2" to "mita za mraba", "m\u00B3" to "mita za ujazo", "m3" to "mita za ujazo", "km" to "kilomita", "cm" to "sentimita", "mm" to "milimita",
        "m" to "mita", "kg" to "kilogramu", "g" to "gramu", "mg" to "miligramu", "ml" to "mililita", "l" to "lita", "ha" to "hekta", "\u00B0C" to "nyuzi joto", "\u00B0" to "nyuzi", "MB" to "megabaiti", "GB" to "gigabaiti",
        "MW" to "megawati", "kW" to "kilowati",
    )
    private const val UNIT = "(km\u00B2|km2|km|cm|mm|kg|mg|ml|ha|m\u00B2|m2|m\u00B3|m3|m|g|l|\u00B0 ?C|\u00B0|MB|GB|MW|kW)"
    private val perHour = Regex("$N ?(?:km/h|kmh|kph)$E")
    private val unitLast = Regex("(-|\u2212)?$N ?$UNIT(?![A-Za-z0-9_\u00B2\u00B3/])")
    private val unitFirst = Regex("$B(km\\u00B2|km2(?![0-9])|m\\u00B2|km|cm|kg|ha) ?(?=[0-9])")
    private val king = Regex("(?<=[A-Z][a-z]{2,20} )(I{1,3}|IV|VI{0,3}|IX|X{1,2}(?:IX|IV|V?I{0,3}))(?![\\p{L}0-9'./])")
    private val minus = Regex("(?<![\\w)-])[-\u2212](?=[0-9])")
    private val times = Regex("(?<=[0-9]) ?[x\u00D7] ?(?=[0-9])")
    private val fraction = Regex("(?<![0-9/.,])(1/2|1/4|3/4|\u00BD|\u00BC|\u00BE)(?![0-9/])")
    private val plain = Regex(N)
    private val capitals = Regex("(?<![\\p{L}0-9'])[A-Z]{2,6}(?![\\p{L}'])")
    private val dotted = Regex("(?<![\\p{L}.])(?:[A-Z]\\.){2,}(?![\\p{L}])")
    private val initial = Regex("(?<![\\p{L}'.])([A-Z])\\. ?(?=[A-Z])")
    private val slash = Regex("(?<=\\p{L}) ?/ ?(?=\\p{L})")
    private val spaces = Regex(" {2,}")

    /** The Swahili day begins at six: 13:30 is half past seven. A time after "saa" is counted so already, if it can be. */
    private fun clock(hour: Int, minute: Int, own: Boolean): String {
        val h = if (own && hour in 1..12) hour else hour + 6
        return "saa " + number((if (h % 12 == 0) 12 else h % 12).toLong()) + when (minute) {
            0 -> ""
            15 -> " na robo"
            30 -> " na nusu"
            else -> " na dakika " + number(minute.toLong())
        }
    }

    private fun sign(s: String) = currency[s.lowercase()] ?: "shilingi"

    fun normalize(text: String): String {
        var s = text
        for ((re, words) in shorts) s = re.replace(s) { m -> words + if (m.value.endsWith(".") && m.range.last == s.lastIndex) "." else "" }
        s = king.replace(s) { m -> "wa " + when (val n = value(m.value)) { 1 -> "kwanza"; 2 -> "pili"; else -> number(n.toLong()) } }
        s = slash.replace(s, " au ")
        val shouted = s.none { it.isLowerCase() }
        if (s.any { it in '0'..'9' || it in "\u00BD\u00BC\u00BE" }) s = numbers(s)
        s = s.replace("&", " na ").replace("%", " asilimia ").replace("=", " ni sawa na ").replace("+", " jumlisha ")
        if (!shouted) {
            s = dotted.replace(s) { m -> m.value.filter { it != '.' }.map { LETTERS[it - 'A'] }.joinToString(" ") + if (m.range.last == s.lastIndex) "." else "" }
            s = initial.replace(s) { LETTERS[it.groupValues[1][0] - 'A'] + " " }
            s = capitals.replace(s) { m -> m.value.let { w -> if (w.length <= 3 || w.none { it in "AEIOU" }) w.map { LETTERS[it - 'A'] }.joinToString(" ") else w } }
        }
        return spaces.replace(s, " ").trim()
    }

    private fun value(roman: String): Int {
        val v = roman.map { when (it) { 'I' -> 1; 'V' -> 5; else -> 10 } }
        return v.indices.sumOf { if (it + 1 < v.size && v[it] < v[it + 1]) -v[it] else v[it] }
    }

    private fun numbers(text: String): String {
        var s = isoDate.replace(text) { m -> date(m.groupValues[3], m.groupValues[2], m.groupValues[1]) }
        s = date.replace(s) { m -> date(m.groupValues[1], m.groupValues[3], m.groupValues[4]) }
        s = moneyFirst.replace(s) { m ->
            val scale = m.groupValues[3].lowercase()
            sign(m.groupValues[1]) + " " + (if (scale.isEmpty()) "" else (SCALES[scale] ?: scale) + " ") + amount(m.groupValues[2])
        }
        s = moneyLast.replace(s) { m -> sign(m.groupValues[2]) + " " + amount(m.groupValues[1]) }
        s = time.replace(s) { m ->
            val (own, h, min) = m.destructured
            if (h.toInt() > 23 || own.isEmpty() && ':' !in m.value) m.value else clock(h.toInt(), min.toInt(), own.isNotEmpty())
        }
        s = phone.replace(s) { digits(it.value) }
        s = fraction.replace(s) { m -> when (m.value) { "1/2", "\u00BD" -> " nusu"; "1/4", "\u00BC" -> " robo"; else -> " robo tatu" } }
        s = range.replace(s) { it.groupValues[1] + " hadi " }
        s = percent.replace(s) { "asilimia " + amount(it.groupValues[1]) }
        s = perHour.replace(s) { "kilomita " + amount(it.groupValues[1]) + " kwa saa" }
        s = unitLast.replace(s) { m -> UNITS_OF.getValue(m.groupValues[3].replace(" ", "")) + (if (m.groupValues[1].isEmpty()) " " else " hasi ") + amount(m.groupValues[2]) }
        s = unitFirst.replace(s) { UNITS_OF.getValue(it.groupValues[1]) + " " }
        s = ordinal.replace(s) { it.groupValues[1] + if (it.groupValues[2] == "1") " kwanza" else " pili" }
        s = times.replace(minus.replace(s, "hasi "), " mara ")
        return plain.replace(s) { m ->
            val before = s.getOrNull(m.range.first - 1)
            val after = s.getOrNull(m.range.last + 1)
            (if (before?.isLetter() == true) " " else "") + amount(m.value) + if (after?.isLetter() == true) " " else ""
        }
    }

    private fun date(day: String, month: String, year: String) = number(day.toLong()) + " " + MONTHS[month.toInt() - 1] + " " + number(year.toLong())
}
