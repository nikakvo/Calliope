// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class NormalizerTest {
    private fun bg(s: String) = Normalizer.normalize(s, "bg")
    private fun en(s: String) = Normalizer.normalize(s, "en")

    @Test fun bgNumbers() {
        assertEquals("двадесет и пет", BgNumbers.cardinal(25))
        assertEquals("сто и двадесет", BgNumbers.cardinal(120))
        assertEquals("две хиляди двадесет и шест", BgNumbers.cardinal(2026))
        assertEquals("две хиляди и двадесет", BgNumbers.cardinal(2020))
        assertEquals("хиляда двеста и петдесет", BgNumbers.cardinal(1250))
        assertEquals("един", BgNumbers.cardinal(1, Gender.M))
        assertEquals("две хиляди двадесет и шеста", BgNumbers.ordinal(2026, Gender.F))
        assertEquals("хиляда деветстотин деветдесет и девета", BgNumbers.ordinal(1999, Gender.F))
        assertEquals("хиляда и деветстотна", BgNumbers.ordinal(1900, Gender.F))
        assertEquals("двехилядна", BgNumbers.ordinal(2000, Gender.F))
        assertEquals("седми", BgNumbers.ordinal(7, Gender.M))
        assertEquals("двадесет и първи", BgNumbers.ordinal(21, Gender.M))
        assertEquals("единадесети", BgNumbers.ordinal(11, Gender.M))
        assertEquals("четиринадесети", BgNumbers.ordinal(14, Gender.M))
        assertEquals("стотен", BgNumbers.ordinal(100, Gender.M))
        assertEquals("първо", BgNumbers.ordinal(1, Gender.N))
        assertEquals("първия", BgNumbers.ordinalDefinite(1, Gender.M))
        assertEquals("петата", BgNumbers.ordinalDefinite(5, Gender.F))
    }

    @Test fun bgDatesAndYears() {
        assertEquals("Днес е седми декември две хиляди двадесет и шеста година.", bg("Днес е 07.12.2026 г."))
        assertEquals("Роден е на трети март хиляда деветстотин осемдесет и пета година.", bg("Роден е на 3.03.1985 година."))
        assertEquals("През хиляда деветстотин деветдесет и девета година той замина.", bg("През 1999 г. той замина."))
        assertEquals("в хиляда осемстотин и петдесета – хиляда деветстотин двадесет и първа година.", bg("в 1850-1921 г."))
        assertEquals("хиляда деветстотин и деветдесетте години", bg("1990-те години"))
        // Librera sends "07.12.2026" in two utterances
        assertEquals("Днес е седми декември", bg("Днес е 07.12."))
        assertEquals("две хиляди двадесет и шеста година Срещата е", bg("2026 г. Срещата е"))
        // 32.13.2026 is no date
        assertEquals("32.13.2026", bg("32.13.2026"))
    }

    @Test fun bgCenturiesAndRoman() {
        assertEquals("В деветнадесети век градът расте.", bg("В 19 в. градът расте."))
        assertEquals("четиринадесети век", bg("XIV век"))
        assertEquals("През деветнадесети век", bg("През XIX век"))
        assertEquals("двадесети век.", bg("XX в."))
        assertEquals("Глава четвърта", bg("Глава IV"))
        assertEquals("Глава първа", bg("Глава I"))
        assertEquals("Луи четиринадесети", bg("Луи XIV"))
        assertEquals("Симеон втори", bg("Симеон II"))
        assertEquals("том трети", bg("том III"))
    }

    @Test fun bgTimes() {
        assertEquals("Срещата е в 14 и 30 часа.", bg("Срещата е в 14:30 ч."))
        assertEquals("Срещата е в 9 и 15 часа.", bg("Срещата е в 9.15 ч."))
        assertEquals("от 9 до 17 и 30", bg("от 9:00 до 17:30"))
        assertEquals("в 8 и нула 5", bg("в 8:05"))
        assertEquals("7 часа.", bg("7 ч."))
    }

    @Test fun bgMoney() {
        assertEquals("Цената е дванадесет лева и петдесет стотинки.", bg("Цената е 12,50 лв."))
        assertEquals("един лев.", bg("1 лв."))
        assertEquals("хиляда двеста и петдесет лева.", bg("1 250 лв."))
        assertEquals("хиляда двеста и петдесет лева на месец", bg("1 250 лв. на месец"))
        assertEquals("дванадесет евро и петдесет цента", bg("12,50 евро"))
        assertEquals("дванадесет евро и петдесет цента", bg("€12,50"))
        assertEquals("две евро и един цент", bg("2,01 €"))
        assertEquals("пет долара", bg("$5"))
    }

    @Test fun bgOrdinalsUnitsPercent() {
        assertEquals("първи май", bg("1-ви май"))
        assertEquals("втори март", bg("2-ри март"))
        assertEquals("трети етаж", bg("3-ти етаж"))
        assertEquals("четвърти клас", bg("4-ти клас"))
        assertEquals("двадесет и първи век", bg("21-ви век"))
        assertEquals("до пета глава", bg("до 5-та глава"))
        assertEquals("първо място", bg("1-во място"))
        assertEquals("първия ден", bg("1-вия ден"))
        assertEquals("петата година", bg("5-ата година"))
        assertEquals("първата", bg("1-вата"))
        assertEquals("Растежът е 15 процента.", bg("Растежът е 15%."))
        assertEquals("1 процент", bg("1%"))
        assertEquals("Разстоянието е 25 километра.", bg("Разстоянието е 25 км."))
        assertEquals("1 километър", bg("1 км"))
        assertEquals("Ръстът е 1 цяло и 85 метра.", bg("Ръстът е 1,85 м."))
        assertEquals("100 километра в час", bg("100 км/ч"))
        assertEquals("22 градуса по Целзий", bg("22°C"))
        assertEquals("Температурата е минус 5 градуса.", bg("Температурата е -5 градуса."))
        assertEquals("3 цяло и 14", bg("3,14"))
        assertEquals("1 цяло и нула пет", bg("1,05"))
        assertEquals("10 до 20 души", bg("10-20 души"))
        assertEquals("половина от тях", bg("1/2 от тях"))
    }

    @Test fun bgPhoneAndAbbreviations() {
        assertEquals("Обадете се на нула осем осем осем, едно две три, четири пет шест.", bg("Обадете се на 0888 123 456."))
        assertEquals("плюс три пет девет, осем осем осем, едно две три, четири пет шест", bg("+359 888 123 456"))
        assertEquals("Това е тоест краят.", bg("Това е т.е. краят."))
        assertEquals("Ябълки, круши и други.", bg("Ябълки, круши и др."))
        assertEquals("Например така.", bg("Напр. така."))
        assertEquals("и така нататък.", bg("и т.н."))
        assertEquals("Професор Иванов и доктор Петров", bg("Проф. Иванов и д-р Петров"))
        assertEquals("Доктор Петров", bg("Д-р Петров"))
        assertEquals("5 милиона души", bg("5 млн. души"))
        assertEquals("село Баня, квартал Лозенец", bg("с. Баня, кв. Лозенец"))
        assertEquals("след Христа и преди Христа.", bg("сл. Хр. и пр. Хр."))
        // Untouched: what espeak-ng already reads right
        assertEquals("ул. „Шипка“ 6, бул. Витоша, гр. София, стр. 45, № 5", bg("ул. „Шипка“ 6, бул. Витоша, гр. София, стр. 45, № 5"))
    }

    @Test fun enRules() {
        assertEquals("Today is seven twelve, twenty twenty-six.", en("Today is 07/12/2026."))
        assertEquals("In nineteen ninety-nine he left.", en("In 1999 he left."))
        assertEquals("since two thousand six", en("since 2006"))
        assertEquals("It costs 12 dollars and 50 cents.", en("It costs $12.50."))
        assertEquals("It costs 3 euros.", en("It costs €3."))
        assertEquals("1250 dollars", en("$1,250"))
        assertEquals("That is, that is, the end.", en("That is, i.e., the end."))
        assertEquals("The distance is 25 kilometers.", en("The distance is 25 km."))
        assertEquals("It weighs 1 kilogram.", en("It weighs 1 kg."))
        assertEquals("Louis the fourteenth", en("Louis XIV"))
        assertEquals("Chapter four and Chapter one", en("Chapter IV and Chapter I"))
        assertEquals("World War two", en("World War II"))
        assertEquals("Call five five five, one two three, four five six seven.", en("Call 555-123-4567."))
        assertEquals("figure 3, number 5, versus them", en("Fig. 3, No. 5, vs. them"))
        assertEquals("one half of them", en("1/2 of them"))
        assertEquals("22 degrees Celsius", en("22°C"))
        assertEquals("pages 45 to 47", en("pp. 45-47"))
        assertEquals("the nineteen nineties and the eighties", en("the 1990s and the '80s"))
        assertEquals("twenty-first", EnNormalizer.ordinalWord(21))
        assertEquals("fourteenth", EnNormalizer.ordinalWord(14))
        assertEquals("twentieth", EnNormalizer.ordinalWord(20))
        // Untouched
        assertEquals("Dr. Smith met Mr. Brown at 14:30, e.g. today, etc.", en("Dr. Smith met Mr. Brown at 14:30, e.g. today, etc."))
    }

    @Test fun otherLanguagesUntouched() {
        assertEquals("Hoy es 07.12.2026.", Normalizer.normalize("Hoy es 07.12.2026.", "es"))
    }

    /** Writes normalized case lists for the espeak-ng check (~/harnesses/calliope/norm), only with CALLIOPE_NORM. */
    @Test fun dumpCases() {
        val dir = System.getenv("CALLIOPE_NORM")
        assumeTrue(dir != null)
        for ((f, lang) in listOf("cases-bg.txt" to "bg", "more-bg.txt" to "bg", "cases-en.txt" to "en")) {
            val lines = File(dir, f).readLines().filter { it.isNotBlank() }
            File(dir, "$f.norm").writeText(lines.joinToString("\n") { Normalizer.normalize(it, lang) } + "\n")
        }
    }
}
