// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Made by a script from the tables in g2p_no.py of the Canora voice for Norwegian (EmpirioLabs.ai,
// Apache License 2.0): keep them as they are there.
package com.nikakvo.calliope.text

internal object NorwegianTables {
    /** [neuter]: the noun takes "ett". */
    class Noun(val one: String, val many: String, val neuter: Boolean)
    class Money(val whole: Noun, val part: Noun)
    /** A short form ([pattern]) and its [words]; [closes]: it often ends a sentence. */
    class Short(val pattern: String, val words: String, val closes: Boolean)

    val UNITS = ("null en to tre fire fem seks sju åtte ni ti elleve tolv tretten fjorten femten seksten sytten atten nitten").split(' ')
    val TENS = ("- - tjue tretti førti femti seksti sytti åtti nitti").split(' ')
    val ORDINALS = ("- første andre tredje fjerde femte sjette sjuende åttende niende tiende ellevte tolvte trettende fjortende femtende sekstende syttende attende " +
        "nittende").split(' ')
    val MONTHS = ("januar februar mars april mai juni juli august september oktober november desember").split(' ')
    val MONTH_SHORT = linkedMapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "jun" to 6, "jul" to 7, "aug" to 8, "sep" to 9, "sept" to 9, "okt" to 10, "nov" to 11, "des" to 12,
    )
    val LETTERS = linkedMapOf(
        "a" to "a", "b" to "be", "c" to "se", "d" to "dé", "e" to "e", "f" to "eff", "g" to "ge", "h" to "hå", "i" to "i", "j" to "je", "k" to "kå", "l" to "ell",
        "m" to "emm", "n" to "enn", "o" to "o", "p" to "pe", "q" to "ku", "r" to "ærr", "s" to "ess", "t" to "te", "u" to "u", "v" to "ve", "w" to "dobbelt-ve",
        "x" to "eks", "y" to "y", "z" to "sett", "æ" to "æ", "ø" to "ø", "å" to "å",
    )
    val CODES = linkedMapOf(
        "NOK" to "norske kroner", "SEK" to "svenske kroner", "DKK" to "danske kroner", "EUR" to "euro", "USD" to "dollar", "GBP" to "britiske pund",
    )
    val NAMES = linkedMapOf(
        "NAV" to "nav", "SAS" to "sas",
    )
    val ONSETS = ("BL BR DR DV FJ FL FR GJ GL GN GR HJ HV KJ KL KN KR KV PL PR SJ SK SKJ SKR SKV SL SM SN SP SPL SPR ST STR SV TJ TR TV VR").split(' ')
    val CODAS = ("KST LDS LST MST NDS NGS NKT NST NTS RDS RKS RSK RST RTS").split(' ')
    val SHORT = listOf(
        Short("f\\.\\s?eks\\b\\.?", "for eksempel", false), Short("bl\\.\\s?a\\b\\.?", "blant annet", false), Short("d\\.\\s?v\\.\\s?s\\b\\.?", "det vil si", false),
        Short("dvs\\b\\.?", "det vil si", false), Short("m\\.\\s?a\\.\\s?o\\.", "med andre ord", false), Short("f\\.\\s?o\\.\\s?m\\.", "fra og med", false),
        Short("t\\.\\s?o\\.\\s?m\\.", "til og med", false), Short("p\\.\\s?g\\.\\s?a\\.", "på grunn av", false), Short("pga\\b\\.?", "på grunn av", false),
        Short("p\\.\\s?t\\.", "per tiden", false), Short("o\\.\\s?s\\.\\s?v\\.", "og så videre", true), Short("osv\\b\\.?", "og så videre", true),
        Short("m\\.\\s?m\\.", "med mer", true), Short("m\\.\\s?v\\.", "med videre", true), Short("mv\\b\\.?", "med videre", true),
        Short("m\\.\\s?fl\\.", "med flere", true), Short("mfl\\b\\.?", "med flere", true), Short("o\\.\\s?l\\.", "og lignende", true),
        Short("e\\.\\s?l\\.", "eller lignende", true), Short("etc\\b\\.?", "et cetera", true), Short("f\\.\\s?Kr\\.", "før Kristus", true),
        Short("e\\.\\s?Kr\\.", "etter Kristus", true), Short("mva\\b\\.?", "emm ve a", true), Short("ca\\.", "cirka", false), Short("ca(?=\\s?\\d)", "cirka", false),
        Short("nr\\.", "nummer", false), Short("nr(?=\\s?\\d)", "nummer", false), Short("kl\\.", "klokka", false), Short("kl(?=\\s?\\d)", "klokka", false),
        Short("tlf\\b\\.?", "telefon", false), Short("mob\\.", "mobil", false), Short("s\\.(?=\\s?\\d)", "side", false), Short("inkl\\b\\.?", "inklusive", false),
        Short("ekskl\\b\\.?", "eksklusive", false), Short("evt\\b\\.?", "eventuelt", false), Short("ev\\.", "eventuelt", false), Short("jfr?\\b\\.?", "jamfør", false),
        Short("mht\\b\\.?", "med hensyn til", false), Short("ift\\b\\.?", "i forhold til", false), Short("iht\\b\\.?", "i henhold til", false),
        Short("ifm\\b\\.?", "i forbindelse med", false), Short("vha\\b\\.?", "ved hjelp av", false), Short("hhv\\b\\.?", "henholdsvis", false),
        Short("ang\\.", "angående", false), Short("vedr\\.", "vedrørende", false), Short("kap\\.", "kapittel", false), Short("avd\\.", "avdeling", false),
        Short("adr\\.", "adresse", false), Short("dr\\.", "doktor", false), Short("prof\\.", "professor", false), Short("pr\\.", "per", false),
    )
    val MEASURES = linkedMapOf(
        "km/t" to Noun("kilometer i timen", "kilometer i timen", false), "km/h" to Noun("kilometer i timen", "kilometer i timen", false),
        "m/s" to Noun("meter per sekund", "meter per sekund", false), "km²" to Noun("kvadratkilometer", "kvadratkilometer", false),
        "m²" to Noun("kvadratmeter", "kvadratmeter", false), "m2" to Noun("kvadratmeter", "kvadratmeter", false), "m³" to Noun("kubikkmeter", "kubikkmeter", false),
        "m3" to Noun("kubikkmeter", "kubikkmeter", false), "kWh" to Noun("kilowattime", "kilowattimer", false), "MWh" to Noun("megawattime", "megawattimer", false),
        "GWh" to Noun("gigawattime", "gigawattimer", false), "TWh" to Noun("terawattime", "terawattimer", false), "kW" to Noun("kilowatt", "kilowatt", false),
        "MW" to Noun("megawatt", "megawatt", false), "W" to Noun("watt", "watt", false), "km" to Noun("kilometer", "kilometer", false),
        "cm" to Noun("centimeter", "centimeter", false), "mm" to Noun("millimeter", "millimeter", false), "m" to Noun("meter", "meter", false),
        "kg" to Noun("kilo", "kilo", true), "hg" to Noun("hekto", "hekto", true), "mg" to Noun("milligram", "milligram", true), "g" to Noun("gram", "gram", true),
        "dl" to Noun("desiliter", "desiliter", false), "cl" to Noun("centiliter", "centiliter", false), "ml" to Noun("milliliter", "milliliter", false),
        "l" to Noun("liter", "liter", false), "°C" to Noun("grad celsius", "grader celsius", false), "°" to Noun("grad", "grader", false),
        "kB" to Noun("kilobyte", "kilobyte", false), "KB" to Noun("kilobyte", "kilobyte", false), "MB" to Noun("megabyte", "megabyte", false),
        "GB" to Noun("gigabyte", "gigabyte", false), "TB" to Noun("terabyte", "terabyte", false), "dB" to Noun("desibel", "desibel", false),
        "min" to Noun("minutt", "minutter", true), "sek" to Noun("sekund", "sekunder", true), "s" to Noun("sekund", "sekunder", true),
        "t" to Noun("time", "timer", false), "mnd" to Noun("måned", "måneder", false), "stk" to Noun("stykk", "stykker", true),
    )
    val PER = linkedMapOf(
        "l" to "liter", "kg" to "kilo", "km" to "kilometer", "stk" to "stykk", "t" to "time", "time" to "time", "mnd" to "måned", "år" to "år", "m" to "meter",
        "m2" to "kvadratmeter", "m²" to "kvadratmeter", "dag" to "dag", "døgn" to "døgn", "uke" to "uke", "pers" to "person", "person" to "person",
        "kWh" to "kilowattime",
    )
    val MONEY = linkedMapOf(
        "kr" to Money(Noun("krone", "kroner", false), Noun("øre", "øre", true)), "eur" to Money(Noun("euro", "euro", false), Noun("cent", "cent", false)),
        "usd" to Money(Noun("dollar", "dollar", false), Noun("cent", "cent", false)), "gbp" to Money(Noun("pund", "pund", true), Noun("penny", "pence", false)),
        "sek" to Money(Noun("svensk krone", "svenske kroner", false), Noun("øre", "øre", true)),
        "dkk" to Money(Noun("dansk krone", "danske kroner", false), Noun("øre", "øre", true)),
    )
    val MONEY_KEYS = linkedMapOf(
        "kr" to "kr", "kroner" to "kr", "krone" to "kr", "nok" to "kr", "€" to "eur", "eur" to "eur", "euro" to "eur", "\$" to "usd", "usd" to "usd", "dollar" to "usd",
        "£" to "gbp", "gbp" to "gbp", "pund" to "gbp", "sek" to "sek", "dkk" to "dkk",
    )
    val SCALES = linkedMapOf(
        "mill" to ("million" to "millioner"), "million" to ("million" to "millioner"), "millioner" to ("million" to "millioner"), "mrd" to ("milliard" to "milliarder"),
        "milliard" to ("milliard" to "milliarder"), "milliarder" to ("milliard" to "milliarder"),
    )
    val NEUTER = ("ark avsnitt barn bein beløp ben bibliotek bilde bord brev dokument dyr døgn egg eksempel eple firma fly forslag forsøk fylke glass gram hekto hjerte " +
        "hode hotell hundre hus kapittel kart kilo kilogram kontor kort krav kvarter lag land liv lys medlem menneske minutt museum mål måltid møte nivå nummer " +
        "område ord par parti poeng problem program prosentpoeng prosjekt pund punkt rom sekund selskap semester sett skip spørsmål sted steg stykk stykke svar " +
        "sykehus tall tilbud tiår tog trinn tusen universitet valg vindu vitne år århundre øre øye").split(' ').toSet()
    val YEAR_CONTEXT = ("april august begynnelsen bygd bygget desember døde eller etablert etter februar fra fram frem født før grunnlagt høsten i innen inntil januar julen " +
        "juli juni mai mars mellom midten november og oktober omkring opprettet perioden påsken rundt sent september sesongen siden slutten sommeren starten " +
        "tidlig til utgangen utgitt vinteren våren år året").split(' ').toSet()
    val FRACTIONS = linkedMapOf(
        "1/2" to "en halv", "1/3" to "en tredjedel", "2/3" to "to tredjedeler", "1/4" to "en kvart", "3/4" to "tre kvart",
    )
    val SIGNS = linkedMapOf(
        "&" to " og ", "+" to " pluss ", "=" to " er lik ", "@" to " krøllalfa ", "§" to " paragraf ", "%" to " prosent ", "‰" to " promille ", "°" to " grader ",
        "×" to " ganger ", "€" to " euro ", "\$" to " dollar ", "£" to " pund ", "½" to " en halv ", "¼" to " en kvart ", "¾" to " tre kvart ", "#" to " ", "*" to " ",
        "_" to " ", "|" to " ", "~" to " ", "^" to " ", "<" to " ", ">" to " ", "\\" to " ",
    )
}
