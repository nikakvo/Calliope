// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Finnish rules of the TinyVoca voices, ported from https://github.com/Zokker1/tiny-voca-fi-v4
// (Apache License 2.0). FinnishNormalizer is not part of the original.
package com.nikakvo.calliope.text

import com.nikakvo.calliope.text.FinnishNumbers.Case
import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

internal class TinyFinnish(espeak: Espeak) : TinyEspeakFrontend(TinyTables.fi, "fi", espeak) {
    /** Trained on sentences of a book reading, about 10 seconds at most. */
    override val maxTokens: Int get() = 200

    override val innerColon: Boolean get() = true

    override fun prepare(text: String): String = super.prepare(FinnishNormalizer.improved(text))
}

/** Numerals in all cases. */
internal object FinnishNumbers {
    enum class Case { NOM, GEN, PAR, INE, ELA, ILL, ADE, ABL, ALL, ESS, TRA }

    /** Nominative, weak stem, partitive, illative, essive. */
    private class Word(row: String) {
        private val f = row.split(' ')
        private val back = f[1].any { it in "aou" }

        fun form(case: Case, plural: Boolean = false): String {
            val a = if (back) "a" else "ä"
            val stem = if (!plural) f[1] else if (f[1].endsWith("nne")) f[1].dropLast(2) + "si" else f[1].dropLast(1) + "i"
            return when (case) {
                Case.NOM -> f[0]
                Case.GEN -> f[1] + "n"
                Case.PAR -> f[2]
                Case.ILL -> f[3]
                Case.ESS -> f[4]
                Case.INE -> stem + "ss" + a
                Case.ELA -> stem + "st" + a
                Case.ADE -> stem + "ll" + a
                Case.ABL -> stem + "lt" + a
                Case.ALL -> stem + "lle"
                Case.TRA -> stem + "ksi"
            }
        }
    }

    private fun words(rows: String) = rows.split(';').map { Word(it) }

    private val ONES = words(
        "nolla nolla nollaa nollaan nollana;yksi yhde yhtä yhteen yhtenä;kaksi kahde kahta kahteen kahtena;kolme kolme kolmea kolmeen kolmena;neljä neljä neljää neljään neljänä;" +
            "viisi viide viittä viiteen viitenä;kuusi kuude kuutta kuuteen kuutena;seitsemän seitsemä seitsemää seitsemään seitsemänä;" +
            "kahdeksan kahdeksa kahdeksaa kahdeksaan kahdeksana;yhdeksän yhdeksä yhdeksää yhdeksään yhdeksänä",
    )
    private val SCALES = words(
        "kymmenen kymmene kymmentä kymmeneen kymmenenä;sata sada sataa sataan satana;tuhat tuhanne tuhatta tuhanteen tuhantena;" +
            "miljoona miljoona miljoonaa miljoonaan miljoonana;miljardi miljardi miljardia miljardiin miljardina",
    )

    private fun ordinal(stem: String): String {
        val a = if (stem.any { it in "aou" }) "a" else "ä"
        return "${stem}s ${stem}nne ${stem}tt$a ${stem}nteen ${stem}nten$a"
    }
    private val ORDINAL_ONES = words("nolla yhde kahde kolma neljä viide kuude seitsemä kahdeksa yhdeksä".split(' ').joinToString(";") { ordinal(it) })
    private val ORDINAL_SCALES = words("kymmene sada tuhanne miljoona miljardi".split(' ').joinToString(";") { ordinal(it) })
    private val FIRST = Word("ensimmäinen ensimmäise ensimmäistä ensimmäiseen ensimmäisenä")
    private val SECOND = Word("toinen toise toista toiseen toisena")

    /** [n] below 10^12, the parts of a thousand as words of their own. */
    fun cardinal(n: Long, case: Case): String = compose(n, ONES, SCALES, case, false, false)

    fun ordinal(n: Long, case: Case, plural: Boolean = false): String = compose(n, ORDINAL_ONES, ORDINAL_SCALES, case, plural, true)

    private fun compose(n: Long, ones: List<Word>, scales: List<Word>, case: Case, plural: Boolean, order: Boolean): String {
        // "kaksikymmentä", but "kahdessakymmenessä" and "kahdeskymmenes"
        val behind = if (case == Case.NOM && !order) Case.PAR else case
        fun one(d: Int, alone: Boolean) = (if (order && alone && d == 1) FIRST else if (order && alone && d == 2) SECOND else ones[d]).form(case, plural)
        if (n == 0L) return ones[0].form(case, plural)
        val out = ArrayList<String>()
        fun below(v: Int, last: Boolean) {
            val hundreds = v / 100
            val rest = v % 100
            if (hundreds > 0) out += if (hundreds == 1) scales[1].form(case, plural) else one(hundreds, false) + scales[1].form(behind, plural)
            when {
                rest == 0 -> {}
                rest == 10 -> out += scales[0].form(case, plural)
                rest in 11..19 -> out += one(rest - 10, false) + "toista"
                rest < 10 -> out += one(rest, last)
                else -> out += one(rest / 10, false) + scales[0].form(behind, plural) + if (rest % 10 > 0) one(rest % 10, last) else ""
            }
        }
        var rest = n
        for ((size, scale) in listOf(1_000_000_000L to 4, 1_000_000L to 3, 1000L to 2)) {
            val count = (rest / size).toInt()
            rest %= size
            if (count == 1) out += scales[scale].form(case, plural)
            else if (count > 1) {
                below(count, false)
                out += scales[scale].form(behind, plural)
            }
        }
        below(rest.toInt(), true)
        return out.joinToString(" ")
    }
}

/**
 * What espeak-ng reads wrong in Finnish: ordinals, dates, times, units, money, short forms, Roman
 * numbers and case endings behind numbers and capitals. Plain numbers stay digits, espeak reads them.
 */
internal object FinnishNormalizer {
    private val MONTHS = "tammi helmi maalis huhti touko kesä heinä elo syys loka marras joulu".split(' ')
    private const val N = "\\d{1,3}(?: \\d{3})+|\\d+"

    private val CASE_ENDINGS = listOf("ss" to Case.INE, "st" to Case.ELA, "ll" to Case.ADE, "lt" to Case.ABL)
        .flatMap { (e, c) -> listOf(e + "a" to c, e + "ä" to c) } + listOf("lle" to Case.ALL, "ksi" to Case.TRA)

    /** Ending written behind a colon -> case; the ones of an ordinal begin with nn, nt or are "s". */
    private fun colonCase(s: String): Case? = when (s) {
        "n", "en", "in", "an", "än" -> Case.GEN
        "a", "ä", "ta", "tä", "tta", "ttä", "aa", "ää", "ia", "iä" -> Case.PAR
        "na", "nä" -> Case.ESS
        "een", "aan", "ään", "iin", "oon", "teen" -> Case.ILL
        else -> CASE_ENDINGS.firstOrNull { it.first == s }?.second
    }

    private fun colonOrdinal(s: String): Case? = when {
        s == "s" || s == "nen" -> Case.NOM
        s == "nnen" || s == "sen" -> Case.GEN
        s == "nteen" || s == "seen" -> Case.ILL
        s == "ntena" || s == "ntenä" -> Case.ESS
        s.startsWith("nne") -> CASE_ENDINGS.firstOrNull { it.first == s.substring(3) }?.second
        else -> null
    }

    private val illative = Regex("(?:aa|ää|ii|oo|öö|uu|yy)n|(?:s|[uyn]t)een|hin")
    private val shortGenitive = Regex("(?:maa|kuu|puu|suu|pää|tie|työ|yö)n|.*(?:kkaan|kkään)")
    private val partitive = Regex(".*(?:aa|ää|tta|ttä|oa|öä|ua|yä|k[ie]erosta|kierrosta|kerrosta|jaksoa|astetta)")

    /** The case a noun stands in, from its ending, and whether it is a plural. */
    internal fun caseOf(noun: String): Pair<Case, Boolean> {
        val w = noun.lowercase()
        if (w.length < 4 || w.endsWith("kuuta") || w == "asia") return Case.NOM to false
        if (partitive.matches(w)) return Case.PAR to false
        for ((e, c) in CASE_ENDINGS) if (w.endsWith(e) && w.length > e.length + 2) {
            val stem = w.dropLast(e.length)
            return c to (stem.length > 3 && stem.last() == 'i' && (stem[stem.length - 2] in "aeouyäö" || stem.endsWith("isi") || stem.endsWith("ksi")))
        }
        if (w.endsWith("na") || w.endsWith("nä")) return Case.ESS to false
        if (!w.endsWith("n") || w.endsWith("nen") && !w.endsWith("tuhannen") || w == "jäsen") return Case.NOM to false
        if (shortGenitive.matches(w)) return Case.GEN to false
        return (if (Regex(".*(?:${illative.pattern})").matches(w)) Case.ILL else Case.GEN) to false
    }

    /** Nouns a number is inflected with: stem and illative. */
    private val COUNTED: Map<String, Case> = HashMap<String, Case>().apply {
        val nouns = "metri/metriin kilometri/kilometriin senttimetri/senttimetriin sentti/senttiin millimetri/millimetriin neliömetri/neliömetriin neliökilometri/neliökilometriin " +
            "kuutiometri/kuutiometriin kilo/kiloon kilogramma/kilogrammaan gramma/grammaan litra/litraan tonni/tonniin hehtaari/hehtaariin euro/euroon dollari/dollariin punna/puntaan " +
            "kruunu/kruunuun prosenti/prosenttiin sekunni/sekuntiin minuuti/minuuttiin tunni/tuntiin päivä/päivään viiko/viikkoon vuode/vuoteen kuukaude/kuukauteen miljoona/miljoonaan " +
            "miljardi/miljardiin asukkaa/asukkaaseen henge/henkeen henkilö/henkilöön kappalee/kappaleeseen ihmise/ihmiseen ottelu/otteluun pistee/pisteeseen maali/maaliin jäsene/jäseneen " +
            "astee/asteeseen maa/maahan kunna/kuntaan kaupungi/kaupunkiin kerra/kertaan watti/wattiin voltti/volttiin"
        for (row in nouns.split(' ')) {
            val (stem, ill) = row.split('/')
            put(stem + "n", Case.GEN)
            put(ill, Case.ILL)
            for ((e, c) in CASE_ENDINGS) put(stem + e, c)
        }
    }

    /** Unit -> nominative, partitive, weak stem, what follows. */
    private val UNITS: Map<String, List<String>> = (
        "km/h=kilometri kilometriä kilometri tunnissa;m/s=metri metriä metri sekunnissa;km²=neliökilometri neliökilometriä neliökilometri;km2=neliökilometri neliökilometriä neliökilometri;" +
            "m²=neliömetri neliömetriä neliömetri;m2=neliömetri neliömetriä neliömetri;cm²=neliösenttimetri neliösenttimetriä neliösenttimetri;m³=kuutiometri kuutiometriä kuutiometri;" +
            "m3=kuutiometri kuutiometriä kuutiometri;cm³=kuutiosenttimetri kuutiosenttimetriä kuutiosenttimetri;km=kilometri kilometriä kilometri;cm=senttimetri senttimetriä senttimetri;" +
            "mm=millimetri millimetriä millimetri;m=metri metriä metri;kg=kilogramma kilogrammaa kilogramma;mg=milligramma milligrammaa milligramma;g=gramma grammaa gramma;" +
            "t=tonni tonnia tonni;l=litra litraa litra;dl=desilitra desilitraa desilitra;cl=senttilitra senttilitraa senttilitra;ml=millilitra millilitraa millilitra;" +
            "ha=hehtaari hehtaaria hehtaari;h=tunti tuntia tunni;min=minuutti minuuttia minuuti;s=sekunti sekuntia sekunni;ms=millisekunti millisekuntia millisekunni;" +
            "kWh=kilowattitunti kilowattituntia kilowattitunni;kW=kilowatti kilowattia kilowati;MW=megawatti megawattia megawati;GW=gigawatti gigawattia gigawati;W=watti wattia wati;" +
            "V=voltti volttia volti;Hz=hertsi hertsiä hertsi;kHz=kilohertsi kilohertsiä kilohertsi;MHz=megahertsi megahertsiä megahertsi;GHz=gigahertsi gigahertsiä gigahertsi;" +
            "kt=kilotavu kilotavua kilotavu;Mt=megatavu megatavua megatavu;Gt=gigatavu gigatavua gigatavu;MB=megatavu megatavua megatavu;GB=gigatavu gigatavua gigatavu;TB=teratavu teratavua teratavu;" +
            "°C=aste astetta astee;°F=fahrenheitaste fahrenheitastetta fahrenheitastee;°=aste astetta astee;%=prosentti prosenttia prosenti;‰=promille promillea promille;" +
            "€=euro euroa euro;$=dollari dollaria dollari;£=punta puntaa punna;kpl=kappale kappaletta kappalee"
        ).split(';').associate { it.substringBefore('=') to it.substringAfter('=').split(' ') }

    private val LETTERS = ("A aa B bee C see D dee E ee F äffä G gee H hoo I ii J jii K koo L ällä M ämmä N ännä O oo P pee Q kuu R ärrä S ässä T tee U uu V vee W kaksoisvee X äksä Y yy Z tseta " +
        "Å ruotsalainen-oo Ä ää Ö öö").split(' ').chunked(2).associate { it[0][0] to it[1].replace('-', ' ') }
    /** Capitals that are read as a word. */
    private val SPOKEN = "NATO YLE NASA UNESCO UNICEF FIFA UEFA OPEC AIDS VAR STASI NORDEA KELA ALKO VALIO ETYJ SITRA TEKES HUS PISA".split(' ').toSet()
    private val SPELLED = "USA SAK EKP IOC UK IT AFC TUL SUL OP HOK EKR EY AY IP UPI ISBN".split(' ').toSet()

    private val RULERS = ("Kustaa Kaarle Aleksanteri Nikolai Pietari Katariina Elisabet Elisabeth Ludvig Henrik Yrjö Edvard Edward Vilhelm Wilhelm Fredrik Friedrich Kristian Eerik Erik Juhana Johannes " +
        "Paavali Pius Benedictus Leo Gregorius Klemens Frans Filip Karl Carl Olavi Haakon Harald Margareeta Maria Josef Joosef Otto Rikhard Jaakko Ivan Iivana Ramses Ptolemaios Konstantin Konstantinos " +
        "Innocentius Bonifatius Urbanus Sixtus Sigismund Albert Leopold Gustav Adolf Aadolf Juan Felipe Alfonso Pedro Manuel Mehmed Murad Selim Süleyman Kristiina Anna Darius Kserkses Artakserkses " +
        "Filippos Antiokhos Theodosius Leon Louis Charles Napoleon Magnus Birger Valdemar Knuut Sverre Håkan Umberto Viktor Vladimir Vasili Abdul Rama Tuthmosis Amenhotep Rudolf Maximilian").split(' ').toSet()
    private val romanNouns = Regex("maailmanso|luok|divisioo|kerro|vuosisa|vuosisad|vuositu|osa|asteen|aste|ryhm|armeij|dynastia|dynasti|tasavalta|tasavalla|legioona|kirja|näytö")

    /** The first letter of a short form may be a capital, not all of it ("MM" is something else). */
    private val firstLetter = Regex("(?<![\\\\\\p{L}{])\\p{Ll}(?=\\p{Ll}|\\\\)")
    private val SHORTS = listOf(
        "esim\\." to "esimerkiksi", "(?<!\\d )(?<!\\d)mm\\." to "muun muassa", "jne\\." to "ja niin edelleen", "yms\\." to "ynnä muuta sellaista", "tms\\." to "tai muuta sellaista", "ym\\." to "ynnä muuta",
        "ns\\." to "niin sanottu", "nk\\." to "niin kutsuttu", "vrt\\." to "vertaa", "ks\\." to "katso", "em\\." to "edellä mainittu", "ko\\." to "kyseinen", "huom\\.?" to "huomaa",
        "klo\\.?" to "kello", "alk\\." to "alkaen", "puh\\." to "puhelin", "toht\\." to "tohtori", "prof\\." to "professori", "dr\\." to "tohtori", "e\\.? ?Kr\\.?" to "ennen Kristusta",
        "j\\.? ?Kr\\.?" to "jälkeen Kristuksen", "eaa\\." to "ennen ajanlaskun alkua", "jaa\\." to "jälkeen ajanlaskun alun", "ts\\." to "toisin sanoen", "(?<!\\d )(?<!\\d)ml\\.(?= \\p{L})" to "mukaan lukien",
        "engl\\." to "englanniksi", "ruots\\." to "ruotsiksi", "ransk\\." to "ranskaksi", "saks\\." to "saksaksi", "lat\\." to "latinaksi", "ven\\." to "venäjäksi", "turk\\." to "turkiksi",
        "nro\\.?|n:o" to "numero",
    ).map { (a, b) -> py("(?<![\\w.])(?:${firstLetter.replace(a) { "[${it.value.uppercase()}${it.value}]" }})(?!\\w)") to b }

    private val spaced = py("(?<=\\d)[\\u00A0\\u202F\\u2009](?=\\d{3}(?!\\d))")
    private val signBefore = py("([€\$£]) ?($N)(,\\d+)?(?: ?(milj|mrd)\\.)?(?![\\w])")
    private val cents = py("(?<![\\w,.])($N),(\\d\\d) ?(€|euroa)(?![\\w:])")
    private val scale = py("(?<![\\w,.])($N)(,\\d+)? ?(milj|mrd)\\.?(?!\\w)(?: ?([€\$£])(?![\\w:])| (\\p{Ll}+))?")
    private val unit = py("(?<![\\w,.])($N)(,\\d+)? ?(${UNITS.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }})(?::(\\p{Ll}{1,4}))?(?![\\w/²³])(?!\\.\\w)")
    private val isoDate = py("(?<![\\d-])(\\d{4})-(\\d{2})-(\\d{2})(?![\\d-])")
    private val fullDate = py("(?<![\\d.])(\\d{1,2})\\. ?(\\d{1,2})\\. ?(\\d{4})(?!\\d)")
    private val shortDate = py("(?<![\\d.,])(\\d{1,2})\\.(\\d{1,2})\\.(?![\\d.])")
    private val dayRange = py("(?<![\\d.,])(\\d{1,2})\\. ?[-\\u2013] ?(\\d{1,2})\\. (?=\\p{Ll}+kuuta)")
    private val hourRange = py("(?<=\\b[Kk]ello )(\\d{1,2}) ?[-\\u2013] ?(\\d{1,2})(?![\\d.:,])")
    private val clock = py("(?<=\\b[Kk]ello )(\\d{1,2})[.:](\\d{2})(?: ?[-\\u2013] ?(\\d{1,2})[.:](\\d{2}))?(?!\\d)")
    private val colonTime = py("(?<![\\d:.,])([01]?\\d|2[0-3]):([0-5]\\d)(?![\\d:])")
    private val numberEnding = py("(?<![\\w,.])($N)(?:,(\\d+))?:(\\p{Ll}{1,6})(?!\\w)")
    private val twoOrdinals = py("(?<![\\w.,:/])(\\d{1,3})\\. (ja|tai|sekä|eli) (\\d{1,3})\\. (\\p{Ll}+)")
    private val ordinalRe = py("(?<![\\w.,:/])(\\d{1,3})\\. (?=(\\p{Ll}+))")
    private val agreeing = py("(?<![\\w,.:/-])(?:($N)(,\\d+)? ?[-\\u2013] ?)?($N)(,\\d+)? (?=(\\p{Ll}+)(?!\\w))")
    private val afterYear = py("\\b(?:vuonna|vuoden|vuosi|vuoteen|vuodesta|vuodelta|vuodelle|vuosina|vuosien|kuussa|kuuta|kuun|keväällä|kesällä|syksyllä|talvella) \$", ignoreCase = true)
    private val romanName = py("(?<!\\w)(\\p{Lu}\\p{Ll}+) ([IVX]+)(?::(\\p{Ll}{1,5}))?(?![\\w:])(?!\\.\\p{L})")
    private val romanBefore = py("(?<![\\w.:])([IVX]+)\\.? (?=(\\p{Ll}+))")
    private val romanAlone = py("(?<![\\w.:])([IVX]{2,})(?![\\w:])")
    private val capitals = py("(?<!\\w)([A-ZÅÄÖ]{1,6})(\\d*):(\\p{Ll}{1,5})(?!\\w)")
    private val oneLetter = py("(?<!\\w)(\\p{Ll}):(\\p{Ll}{1,5})(?!\\w)")
    private val plainCapitals = py("(?<!\\w)(?:${SPELLED.joinToString("|")})(?!\\w)")
    private val initial = py("(?<![\\w.])(\\p{Lu})\\. ?(?=\\p{Lu}(?:\\.|\\p{Ll}))")
    private val born = py("(?<![\\w.])([sk])\\. (?=\\d{1,2}\\. ?(?:\\p{Ll}+kuuta|\\d)|\\d{4}(?!\\d))")
    private val beforeNumber = listOf("n" to "noin", "v" to "vuonna", "s" to "sivu")
        .map { (a, b) -> py("(?<![\\w.])$a\\. ?(?=\\d)") to "$b " }
    private val fractionSign = py("(?<![\\w,./])(?:(?:(\\d+) )?(1/2|1/3|2/3|1/4|3/4)|(\\d+)? ?([½⅓⅔¼¾]))(?![\\w/])")
    private val FRACTIONS = mapOf("1/2" to "puoli", "½" to "puoli", "1/3" to "kolmasosa", "⅓" to "kolmasosa", "2/3" to "kaksi kolmasosaa", "⅔" to "kaksi kolmasosaa",
        "1/4" to "neljäsosa", "¼" to "neljäsosa", "3/4" to "kolme neljäsosaa", "¾" to "kolme neljäsosaa")
    private val wordEnding = py("(?<=\\p{L}\\p{Ll}):(?=(?:n|\\p{Ll}{2,5})(?!\\w))")
    private val minus = py("(?:(?<=[\\s(])|^)[-\\u2212\\u2013](?=\\d)")
    private val section = py("§ ?(?=\\d)")
    private val sectionBehind = py("(?<=\\d) ?§")
    private val hash = py("#(?=\\d)")
    private val web = py("\\bwww\\.(?=\\w)", ignoreCase = true)
    private val domain = py("(?<=\\w)\\.(?=(?:fi|com|org|net|eu|info|se|ee|de|uk)(?![\\w.]\\w|\\w))")
    private const val SILENT = "*_~|<>^\u2022\u2192\u2020"

    private fun long(s: String): Long? = s.replace(" ", "").let { if (it.length > 12 || it.length > 1 && it[0] == '0') null else it.toLong() }

    /** A number, with the digits behind the comma, in one case; null when it is too long or a code. */
    private fun number(whole: String, fraction: String, case: Case): String? {
        val n = long(whole) ?: return null
        val head = FinnishNumbers.cardinal(n, case)
        val f = fraction.removePrefix(",")
        if (f.isEmpty()) return head
        if (f.length > 9) return null
        val zeros = if (f.any { it != '0' }) f.takeWhile { it == '0' }.length else f.length - 1
        return head + " pilkku " + (FinnishNumbers.cardinal(0, case) + " ").repeat(zeros) + FinnishNumbers.cardinal(f.toLong(), case)
    }

    private fun day(d: String, m: String): String? {
        val day = d.toInt()
        val month = m.toInt()
        return if (day !in 1..31 || month !in 1..12) null else FinnishNumbers.ordinal(day.toLong(), Case.NOM) + " " + MONTHS[month - 1] + "kuuta"
    }

    private fun time(h: String, m: String) = if (m == "00") h else if (m[0] == '0') "$h nolla ${m[1]}" else "$h $m"

    private fun roman(s: String): Long? = Normalizer.roman(s)?.toLong()

    /** The point of a short form that also ends the sentence. */
    private fun stop(s: String, m: MatchResult) =
        if (m.value.endsWith(".") && s.substring(m.range.last + 1).trimStart().firstOrNull().let { it == null || it == '"' || it == ')' }) "." else ""

    internal fun improved(text: String): String {
        var s = Unicode.normalize(text, Form.NFC)
        s = spaced.replace(s, " ")
        for ((re, words) in SHORTS) s = re.replace(s) { m -> words + stop(s, m) }
        s = born.replace(s) { if (it.groupValues[1] == "s") "syntynyt " else "kuollut " }
        for ((re, words) in beforeNumber) s = re.replace(s, words)
        s = initial.replace(s) { it.groupValues[1] + " " }

        s = clock.replace(s) { m ->
            val g = m.groupValues
            time(g[1], g[2]) + if (g[3].isEmpty()) "" else " \u2013 " + time(g[3], g[4])
        }
        s = isoDate.replace(s) { m -> day(m.groupValues[3], m.groupValues[2])?.let { it + " " + m.groupValues[1] } ?: m.value }
        s = fullDate.replace(s) { m -> day(m.groupValues[1], m.groupValues[2])?.let { it + " " + m.groupValues[3] } ?: m.value }
        s = shortDate.replace(s) { m -> day(m.groupValues[1], m.groupValues[2])?.let { it + stop(s, m) } ?: m.value }
        s = dayRange.replace(s) { m -> FinnishNumbers.ordinal(m.groupValues[1].toLong(), Case.ELA) + " " + FinnishNumbers.ordinal(m.groupValues[2].toLong(), Case.ILL) + " " }
        s = hourRange.replace(s) { m -> FinnishNumbers.cardinal(m.groupValues[1].toLong(), Case.ELA) + " " + FinnishNumbers.cardinal(m.groupValues[2].toLong(), Case.ILL) }
        s = colonTime.replace(s) { time(it.groupValues[1], it.groupValues[2]) }

        s = fractionSign.replace(s) { m ->
            val n = m.groupValues[1] + m.groupValues[3]
            val f = m.groupValues[2] + m.groupValues[4]
            if (n.isEmpty()) FRACTIONS.getValue(f) else "$n ja " + FRACTIONS.getValue(f)
        }
        s = signBefore.replace(s) { m ->
            val (sign, n, f, big) = m.destructured
            n + f + (if (big.isEmpty()) "" else " $big.") + " " + sign
        }
        s = cents.replace(s) { m -> "${m.groupValues[1]} euroa" + if (m.groupValues[2] == "00") "" else " ${m.groupValues[2].trimStart('0')} senttiä" }
        s = scale.replace(s) { m ->
            val (n, f, big, sign, next) = m.destructured
            val one = n == "1" && f.isEmpty()
            val genitive = COUNTED[next] == Case.GEN
            val word = (if (big == "milj") "miljoona" else "miljardi") + if (genitive) "n" else if (one) "" else "a"
            n + f + " " + word + (if (sign.isNotEmpty()) " " + UNITS.getValue(sign)[1] else if (next.isNotEmpty()) " $next" else stop(s, m))
        }
        s = unit.replace(s) { m ->
            val (n, f, name, ending) = m.destructured
            val u = UNITS.getValue(name)
            val word = when {
                ending.isNotEmpty() -> when (val c = colonCase(ending)) {
                    null -> return@replace m.value
                    Case.PAR -> u[1]
                    Case.ILL -> u[0] + u[0].last() + "n"
                    Case.GEN -> u[2] + "n"
                    else -> u[2] + if (c == Case.ESS) "na" else ending
                }
                n == "1" && f.isEmpty() -> u[0]
                else -> u[1]
            }
            "$n$f $word" + if (u.size > 3) " " + u[3] else ""
        }

        s = capitals.replace(s) { m ->
            val (word, digits, ending) = m.destructured
            when {
                digits.isNotEmpty() -> word.map { LETTERS.getValue(it) }.joinToString(" ") + " $digits:$ending"
                word.all { it in "IVX" } && word.length > 1 -> m.value
                word in SPOKEN -> word[0] + word.drop(1).lowercase() + ending
                else -> word.map { LETTERS.getValue(it) }.joinToString(" ") + ending
            }
        }
        s = oneLetter.replace(s) { m -> (LETTERS[m.groupValues[1][0].uppercaseChar()] ?: m.groupValues[1]) + m.groupValues[2] }
        s = plainCapitals.replace(s) { m -> m.value.map { LETTERS.getValue(it) }.joinToString(" ") }

        s = romanName.replace(s) { m ->
            val (name, r, ending) = m.destructured
            val n = roman(r)
            when {
                n == null || r == "X" && name !in RULERS -> m.value
                name in RULERS -> name + " " + FinnishNumbers.ordinal(n, if (ending.isEmpty()) Case.NOM else colonOrdinal(ending) ?: colonCase(ending) ?: Case.NOM)
                r.length < 2 -> m.value
                else -> "$name $n" + if (ending.isEmpty()) "" else ":$ending"
            }
        }
        s = romanBefore.replace(s) { m ->
            val n = roman(m.groupValues[1])
            val noun = m.groupValues[2]
            if (n == null || !romanNouns.matchesAt(noun, 0)) m.value else caseOf(noun).let { (c, many) -> FinnishNumbers.ordinal(n, c, many) } + " "
        }
        s = romanAlone.replace(s) { m -> roman(m.value)?.toString() ?: m.value }

        s = numberEnding.replace(s) { m ->
            val (n, f, ending) = m.destructured
            val order = if (f.isEmpty()) colonOrdinal(ending) else null
            if (order != null) long(n)?.let { FinnishNumbers.ordinal(it, order) } ?: m.value
            else colonCase(ending)?.let { number(n, f, it) } ?: m.value
        }
        s = twoOrdinals.replace(s) { m ->
            val (a, link, b, noun) = m.destructured
            val (c, many) = caseOf(noun)
            "${FinnishNumbers.ordinal(a.toLong(), c, many)} $link ${FinnishNumbers.ordinal(b.toLong(), c, many)} $noun"
        }
        s = ordinalRe.replace(s) { m ->
            val (c, many) = caseOf(m.groupValues[2])
            FinnishNumbers.ordinal(m.groupValues[1].toLong(), c, many) + " "
        }
        s = agreeing.replace(s) { m ->
            val g = m.groupValues
            val case = COUNTED[g[5]]
            val year = g[3].length == 4 && g[3].toInt() in 1000..2100 && afterYear.containsMatchIn(s.substring(0, m.range.first))
            if (case == null || year) return@replace m.value
            val to = number(g[3], g[4], case) ?: return@replace m.value
            val from = if (g[1].isEmpty()) "" else (number(g[1], g[2], case) ?: return@replace m.value) + " \u2013 "
            "$from$to "
        }

        s = wordEnding.replace(s, "")
        s = minus.replace(s, "miinus ")
        s = section.replace(s, "pykälä ")
        s = sectionBehind.replace(s, " pykälä")
        s = hash.replace(s, "numero ")
        s = web.replace(s, "vee vee vee piste ")
        s = domain.replace(s, " piste ")
        s = s.replace("&", " ja ").replace("=", " on yhtä kuin ")
        return if (s.any { it in SILENT }) s.map { if (it in SILENT) ' ' else it }.joinToString("") else s
    }
}
