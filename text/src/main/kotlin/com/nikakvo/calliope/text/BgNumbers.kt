// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

/** Grammatical gender of what a number counts or describes. */
enum class Gender { M, F, N }

/** Bulgarian numbers as words: cardinals with gender, ordinals (formal forms like espeak-ng). */
object BgNumbers {
    private val units = arrayOf("нула", "едно", "две", "три", "четири", "пет", "шест", "седем", "осем", "девет")
    private val teens = arrayOf(
        "десет", "единадесет", "дванадесет", "тринадесет", "четиринадесет", "петнадесет", "шестнадесет",
        "седемнадесет", "осемнадесет", "деветнадесет",
    )
    private val tens = arrayOf("", "", "двадесет", "тридесет", "четиридесет", "петдесет", "шестдесет", "седемдесет", "осемдесет", "деветдесет")
    private val hundreds = arrayOf("", "сто", "двеста", "триста", "четиристотин", "петстотин", "шестстотин", "седемстотин", "осемстотин", "деветстотин")
    private val ordUnits = arrayOf("", "първ", "втор", "трет", "четвърт", "пет", "шест", "седм", "осм", "девет")

    private fun unit(d: Int, g: Gender) = when (d) {
        1 -> when (g) { Gender.M -> "един"; Gender.F -> "една"; Gender.N -> "едно" }
        2 -> if (g == Gender.M) "два" else "две"
        else -> units[d]
    }

    /** Words of 1..999 as separate components (the "и" is added by [join]). */
    private fun comps999(n: Int, g: Gender): List<String> {
        val out = ArrayList<String>()
        val h = n / 100
        val r = n % 100
        if (h > 0) out += hundreds[h]
        if (r in 10..19) out += teens[r - 10]
        else {
            if (r / 10 >= 2) out += tens[r / 10]
            if (r % 10 > 0) out += unit(r % 10, g)
        }
        return out
    }

    /** "и" goes before the last component: "сто двадесет и пет", "две хиляди и двадесет". */
    private fun join(c: List<String>) = if (c.size < 2) c.joinToString(" ") else c.dropLast(1).joinToString(" ") + " и " + c.last()

    private fun components(n: Long, g: Gender): List<String> {
        val out = ArrayList<String>()
        val bil = n / 1_000_000_000
        val mil = (n / 1_000_000) % 1000
        val th = ((n / 1000) % 1000).toInt()
        val rest = (n % 1000).toInt()
        if (bil > 0) out += if (bil == 1L) "един милиард" else cardinal(bil, Gender.M) + " милиарда"
        if (mil > 0) out += if (mil == 1L) "един милион" else join(comps999(mil.toInt(), Gender.M)) + " милиона"
        if (th > 0) out += if (th == 1) "хиляда" else join(comps999(th, Gender.F)) + " хиляди"
        out += comps999(rest, g)
        return out
    }

    fun cardinal(n: Long, g: Gender = Gender.N): String {
        if (n == 0L) return "нула"
        if (n < 0) return "минус " + cardinal(-n, g)
        return join(components(n, g))
    }

    private fun ending(g: Gender) = when (g) { Gender.M -> "и"; Gender.F -> "а"; Gender.N -> "о" }

    /** Ordinal: "първи", "двадесет и пета", "две хиляди двадесет и шеста", "двехилядна". */
    fun ordinal(n: Long, g: Gender): String {
        if (n <= 0) return cardinal(n, g)
        if (n % 1000 == 0L && n < 1_000_000) {
            val th = n / 1000
            val stem = if (th == 1L) "хиляд" else cardinal(th, Gender.F).replace(" ", "") + "хиляд"
            return stem + when (g) { Gender.M -> "ен"; Gender.F -> "на"; Gender.N -> "но" }
        }
        val c = components(n, g).toMutableList()
        val r = (n % 100).toInt()
        val u = (n % 10).toInt()
        val last = c.last()
        c[c.lastIndex] = when {
            r in 10..19 -> last + ending(g)
            u != 0 -> ordUnits[u] + ending(g)
            r != 0 -> last + ending(g)
            else -> {
                // last component is a hundred: "сто" -> "стотен", "четиристотин" -> "четиристотен"
                val stem = when (last) { "сто" -> "стот"; "двеста" -> "двестот"; "триста" -> "тристот"; else -> last.removeSuffix("ин") }
                stem + when (g) { Gender.M -> "ен"; Gender.F -> "на"; Gender.N -> "но" }
            }
        }
        return join(c)
    }

    /** Masculine ordinal with the definite article: "първия", "стотния" ([full] = "първият"). */
    fun ordinalDefinite(n: Long, g: Gender, full: Boolean = false): String {
        val o = ordinal(n, g)
        return when (g) {
            Gender.M -> if (o.endsWith("ен")) o.dropLast(2) + if (full) "ният" else "ния" else o + if (full) "ят" else "я"
            Gender.F -> o + "та"
            Gender.N -> o + "то"
        }
    }

    fun digit(d: Char) = units[d - '0']
}
