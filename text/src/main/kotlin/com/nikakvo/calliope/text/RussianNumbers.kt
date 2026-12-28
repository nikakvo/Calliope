// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Russian numbers in words, ported from https://github.com/yilbegan/tiny-voca-ru (Apache License 2.0).
package com.nikakvo.calliope.text

/**
 * Cases are numbers: 0 nominative, 1 genitive, 2 dative, 3 accusative, 4 instrumental, 5 prepositional.
 * Genders: m, f, n. Numbers up to 15 digits.
 */
internal object RussianNumbers {
    private fun w(s: String) = s.split(' ')
    private val ONE = mapOf(
        'm' to w("один одного одному один одним одном"), 'f' to w("одна одной одной одну одной одной"),
        'n' to w("одно одного одному одно одним одном"), 'p' to w("одни одних одним одни одними одних"),
    )
    private val FEW = mapOf(2 to w("два двух двум два двумя двух"), 3 to w("три трёх трём три тремя трёх"), 4 to w("четыре четырёх четырём четыре четырьмя четырёх"))
    private val COLLECTIVE = mapOf(
        2 to w("двое двоих двоим двое двоими двоих"), 3 to w("трое троих троим трое троими троих"),
        4 to w("четверо четверых четверым четверо четверыми четверых"),
    )
    val UNITS = w(
        "ноль один два три четыре пять шесть семь восемь девять десять одиннадцать двенадцать тринадцать четырнадцать пятнадцать " +
            "шестнадцать семнадцать восемнадцать девятнадцать",
    )
    private val TENS = w("_ _ двадцать тридцать сорок пятьдесят шестьдесят семьдесят восемьдесят девяносто")
    private val HUNDREDS = w("_ сто двести триста четыреста пятьсот шестьсот семьсот восемьсот девятьсот")
    private val ZERO = w("ноль ноля нолю ноль нолём ноле")
    private val SCALES = listOf(1_000_000_000_000L to "триллион", 1_000_000_000L to "миллиард", 1_000_000L to "миллион", 1000L to "тысяча")
    private val SCALE_FORMS = mapOf(
        "тысяча" to (w("тысяча тысячи тысяче тысячу тысячей тысяче") to w("тысячи тысяч тысячам тысячи тысячами тысячах")),
    ) + listOf("миллион", "миллиард", "триллион").associateWith { s ->
        listOf("", "а", "у", "", "ом", "е").map { s + it } to listOf("ы", "ов", "ам", "ы", "ами", "ах").map { s + it }
    }
    private val ORDINAL_UNITS = w(
        "нулев перв втор трет четвёрт пят шест седьм восьм девят десят одиннадцат двенадцат тринадцат четырнадцат пятнадцат шестнадцат " +
            "семнадцат восемнадцат девятнадцат",
    )
    private val ORDINAL_TENS = w("_ _ двадцат тридцат сороков пятидесят шестидесят семидесят восьмидесят девяност")
    private val STRESSED = setOf("нулев", "втор", "шест", "седьм", "восьм", "сороков")
    private val HARD = mapOf('m' to w("ый ого ому ый ым ом"), 'f' to w("ая ой ой ую ой ой"), 'n' to w("ое ого ому ое ым ом"), 'p' to w("ые ых ым ые ыми ых"))
    private val SOFT = mapOf('m' to w("ий ьего ьему ий ьим ьем"), 'f' to w("ья ьей ьей ью ьей ьей"), 'n' to w("ье ьего ьему ье ьим ьем"), 'p' to w("ьи ьих ьим ьи ьими ьих"))

    fun endsInOne(n: Long) = n % 10 == 1L && n % 100 != 11L
    fun endsInFew(n: Long) = n % 10 in 2..4 && n % 100 !in 12..14
    private fun direct(case: Int) = case == 0 || case == 3

    private fun decline(word: String, case: Int) = when {
        direct(case) -> word
        word == "восемь" -> if (case == 4) "восемью" else "восьми"
        else -> word.dropLast(1) + if (case == 4) "ью" else "и"
    }

    private fun unit(n: Int, case: Int, gender: Char = 'm'): String {
        val few = FEW[n] ?: return decline(UNITS[n], case)
        return if (gender == 'f' && direct(case)) (if (n == 2) "две" else few[0]) else few[case]
    }

    private fun tens(t: Int, case: Int) = when {
        direct(case) -> TENS[t]
        t == 4 -> "сорока"
        t == 9 -> "девяноста"
        t < 4 -> decline(TENS[t], case)
        else -> decline(UNITS[t], case) + if (case == 4) "десятью" else "десяти"
    }

    private fun hundreds(h: Int, case: Int) = when {
        direct(case) -> HUNDREDS[h]
        h == 1 -> "ста"
        else -> unit(h, case) + listOf("", "сот", "стам", "", "стами", "стах")[case]
    }

    private fun group(n: Int, case: Int, gender: Char, last: ((Int, Boolean) -> String)? = null): List<String> {
        val words = ArrayList<String>()
        if (n >= 100) words += hundreds(n / 100, case)
        var rest = n % 100
        if (rest >= 20) {
            words += tens(rest / 10, case)
            rest %= 10
        }
        if (rest > 0) words += if (last != null && rest <= 4) last(rest, words.isNotEmpty()) else if (rest == 1) ONE.getValue(gender)[case] else unit(rest, case, gender)
        return words
    }

    private fun split(n: Long): List<Pair<Int, String?>> {
        val parts = ArrayList<Pair<Int, String?>>()
        var rest = n
        for ((size, noun) in SCALES) if (rest >= size) {
            parts += (rest / size).toInt() to noun
            rest %= size
        }
        if (rest > 0) parts += rest.toInt() to null
        return parts
    }

    private fun scale(count: Int, noun: String, case: Int, leading: Boolean): List<String> {
        val (one, many) = SCALE_FORMS.getValue(noun)
        val c = count.toLong()
        val form = when {
            endsInOne(c) -> one[case]
            !direct(case) -> many[case]
            endsInFew(c) -> one[1]
            else -> many[1]
        }
        return (if (count == 1 && leading) emptyList() else group(count, case, if (noun == "тысяча") 'f' else 'm')) + form
    }

    fun cardinal(n: Long, case: Int = 0, gender: Char = 'm', animate: Boolean = false, plural: Boolean = false): String {
        if (n == 0L) return ZERO[case]
        val asGenitive = case == 3 && animate
        fun last(ones: Int, compound: Boolean): String = when {
            ones == 1 -> ONE.getValue(if (plural) 'p' else gender)[if (asGenitive && (plural || gender == 'm')) 1 else case]
            plural -> COLLECTIVE.getValue(ones)[if (asGenitive) 1 else case]
            asGenitive && gender != 'n' && !compound -> FEW.getValue(ones)[1]
            else -> unit(ones, if (case == 3) 0 else case, gender)
        }
        val words = ArrayList<String>()
        val parts = split(n)
        for ((count, noun) in parts) {
            words += if (noun != null) scale(count, noun, case, words.isEmpty())
            else group(count, case, gender) { ones, compound -> last(ones, compound || parts.size > 1) }
        }
        return words.joinToString(" ")
    }

    private fun adjective(stem: String, case: Int, gender: Char, plural: Boolean, animate: Boolean): String {
        val key = if (plural) 'p' else gender
        val last = stem.substringAfterLast(' ')
        val i = if (case == 3 && (key == 'm' || key == 'p')) (if (animate) 1 else 0) else case
        val ending = (if (last == "трет") SOFT else HARD).getValue(key)[i]
        return stem + if (ending == "ый" && last in STRESSED) "ой" else ending
    }

    /** First part of a compound: двух(тысячный), пяти(летний). */
    fun prefix(n: Int): String {
        val b = StringBuilder()
        if (n >= 100) b.append(if (n / 100 == 1) "сто" else hundreds(n / 100, 1))
        var rest = n % 100
        if (rest >= 20) {
            b.append(if (rest / 10 == 9) "девяносто" else tens(rest / 10, 1))
            rest %= 10
        }
        if (rest == 1) b.append("одно") else if (rest > 0) b.append(unit(rest, 1))
        return b.toString()
    }

    fun ordinal(n: Long, case: Int = 0, gender: Char = 'm', plural: Boolean = false, animate: Boolean = false): String {
        if (n == 0L) return adjective("нулев", case, gender, plural, animate)
        val parts = split(n)
        val words = ArrayList<String>()
        for ((count, noun) in parts.dropLast(1)) words += scale(count, noun!!, 0, words.isEmpty())
        val (count, noun) = parts.last()
        val stem = if (noun != null) {
            (if (count == 1) "" else prefix(count)) + (if (noun == "тысяча") "тысяч" else noun) + "н"
        } else {
            val rest = count % 100
            if (rest == 0) (if (count == 100) "сот" else hundreds(count / 100, 1))
            else {
                if (count >= 100) words += HUNDREDS[count / 100]
                if (rest < 20) ORDINAL_UNITS[rest] else if (rest % 10 == 0) ORDINAL_TENS[rest / 10] else {
                    words += TENS[rest / 10]
                    ORDINAL_UNITS[rest % 10]
                }
            }
        }
        words += adjective(stem, case, gender, plural, animate)
        return words.joinToString(" ")
    }

    private fun share(stem: String, count: Long, case: Int) =
        if (endsInOne(count)) adjective(stem, case, 'f', false, false) else adjective(stem, if (direct(case)) 1 else case, 'f', true, true)

    /** "3" and "05" -> три целых пять сотых. */
    fun decimal(whole: String, fraction: String, case: Int = 0): String {
        if (fraction.length > 9 || whole.length > 15) return "${number(whole)} запятая ${digits(fraction)}"
        val a = whole.toLong()
        val b = fraction.toLong()
        val tenth = "1${"0".repeat(fraction.length)}".toLong()
        return "${cardinal(a, case, 'f')} ${share("цел", a, case)} ${cardinal(b, case, 'f')} ${share(ordinal(tenth).dropLast(2), b, case)}"
    }

    fun fraction(a: Long, b: Long, case: Int = 0) = "${cardinal(a, case, 'f')} ${share(ordinal(b).dropLast(2), a, case)}"

    fun digits(s: String) = s.map { UNITS[it - '0'] }.joinToString(" ")

    /** A row of digits: with a zero in front or too long to count it is read digit by digit. */
    fun number(s: String): String = if (s.length > 1 && s[0] == '0' || s.length > 15) digits(s) else cardinal(s.toLong())
}
