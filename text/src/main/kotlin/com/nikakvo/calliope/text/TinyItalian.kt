// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Italian rules of the TinyVoca voice, ported from https://github.com/carbogninalberto/tiny-voca-it
// (Apache License 2.0). ItalianNormalizer.improved() is not part of the original.
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

internal class TinyItalian(espeak: Espeak) : TinyEspeakFrontend(TinyTables.it, "it", espeak) {
    override fun prepare(text: String): String =
        super.prepare(ItalianNormalizer.normalize(text)).let { s ->
            short.replace(s) { m -> SHORT.getValue(m.groupValues[1].lowercase()) + if (m.range.last == s.lastIndex) "." else "" }
        }

    /** Sounds of the model, two equal consonants of a word as one long one. */
    override fun words(ipa: String): List<List<Pair<String, Int>>> = super.words(ipa).map { word ->
        val out = ArrayList<Pair<String, Int>>()
        for ((sound, level) in word) {
            val s = italian(sound) ?: italian(sound.replace("\u02B2", "").replace("\u032A", "")) ?: OTHERS[plain(sound).replace("\u02D0", "")] ?: listOf(UNK)
            val carrier = s.indexOfFirst { it in table.vowels }.coerceAtLeast(0)
            s.forEachIndexed { i, name ->
                val own = if (i == carrier) level else 0
                val last = out.lastOrNull()
                if (last != null && last.first == name && table.isSound(name + LONG)) out[out.lastIndex] = name + LONG to maxOf(own, last.second)
                else out += name to own
            }
        }
        out
    }

    private fun italian(sound: String): List<String>? {
        known(sound)?.let { return it }
        val base = sound.replace(LONG, "").let { table.fallback[it] ?: listOf(it) }.singleOrNull() ?: return null
        if (!table.isSound(base)) return null
        return when {
            LONG !in sound || base in table.vowels -> listOf(base)
            table.isSound(base + LONG) -> listOf(base + LONG)
            else -> null
        }
    }

    private companion object {
        const val LONG = "\u02D0"
        val SHORT = ("sig=signor sigg=signori dott=dottor dr=dottor prof=professor ing=ingegner avv=avvocato geom=geometra arch=architetto ecc=eccetera " +
            "pag=pagina cap=capitolo art=articolo vol=volume nr=numero tel=telefono").split(' ').associate { it.substringBefore('=') to it.substringAfter('=') }
        val short = py("\\b(" + SHORT.keys.sortedByDescending { it.length }.joinToString("|") + ")\\.(?=\\s|$)", ignoreCase = true)

        /** Sounds of foreign names, which the original does not speak at all. */
        val OTHERS: Map<String, List<String>> = ("h= \u0294= \u0292=d\u0292 \u0281=r \u0280=r \u0279=r \u027B=r \u0259=e \u0250=a \u028C=a \u00E6=\u025B \u025C=\u025B \u0252=\u0254 \u025A=e,r \u03B8=t \u00F0=d " +
            "x=k \u00E7=\u0283 \u0255=\u0283 \u026D=l \u026B=l \u026C=l \u03B2=v \u0263=\u0261 y=u \u00F8=e \u0153=\u025B \u0268=i \u026F=u \u026A\u0259=i,a e\u0259=\u025B,a \u028A\u0259=u,a o\u028A=o,u \u0259\u028A=o,u " +
            "\u0259l=e,l n\u0329=e,n ja=j,a a\u026A\u0259=a,i,a \u0273=n \u0274=n \u0251\u0279=a,r \u0254\u0279=\u0254,r o\u0279=o,r \u025B\u0279=\u025B,r \u026A\u0279=i,r \u028A\u0279=u,r i\u0259=i,a \u1D7B=i")
            .split(' ').associate { it.substringBefore('=') to it.substringAfter('=').split(',').filter { s -> s.isNotEmpty() } }
    }
}

/** Numbers, dates, times, money and short forms in words. */
internal object ItalianNormalizer {
    private val SMALL = ("zero uno due tre quattro cinque sei sette otto nove dieci undici dodici tredici quattordici quindici sedici diciassette " +
        "diciotto diciannove").split(' ')
    private val TENS = "_ _ venti trenta quaranta cinquanta sessanta settanta ottanta novanta".split(' ')
    private val MONTHS = "gennaio febbraio marzo aprile maggio giugno luglio agosto settembre ottobre novembre dicembre".split(' ')
    private val ORDINALS = "_ primo secondo terzo quarto quinto sesto settimo ottavo nono decimo".split(' ')
    private val CURRENCY = mapOf('\u20AC' to ("euro" to "euro"), '$' to ("dollaro" to "dollari"), '\u00A3' to ("sterlina" to "sterline"))

    fun normalize(text: String): String = original(improved(text))

    private fun belowThousand(n: Int): String {
        val words = when (n / 100) { 0 -> ""; 1 -> "cento"; else -> SMALL[n / 100] + "cento" }
        val rest = n % 100
        if (rest == 0) return words
        val tail = if (rest < 20) SMALL[rest] else {
            val unit = rest % 10
            val tens = TENS[rest / 10]
            if (unit == 0) tens else (if (unit == 1 || unit == 8) tens.dropLast(1) else tens) + SMALL[unit]
        }
        return (if (words.isNotEmpty() && tail[0] == 'o') words.dropLast(1) else words) + tail
    }

    private fun cardinal(value: Long): String {
        if (value == 0L) return "zero"
        val parts = ArrayList<String>()
        var n = value
        for ((size, one, many) in listOf(Triple(1_000_000_000L, "un miliardo", "miliardi"), Triple(1_000_000L, "un milione", "milioni"))) {
            val count = n / size
            n %= size
            if (count > 0) parts += if (count == 1L) one else cardinal(count) + " " + many
        }
        val thousands = (n / 1000).toInt()
        val word = (if (thousands == 0) "" else if (thousands == 1) "mille" else belowThousand(thousands) + "mila") + belowThousand((n % 1000).toInt())
        if (word.isNotEmpty()) parts += word
        return parts.joinToString(" ")
    }

    private fun number(digits: String): String {
        if (digits.length > 1 && digits[0] == '0' || digits.length > 12) return digits.map { SMALL[it - '0'] }.joinToString(" ")
        return cardinal(digits.toLong()).split(' ').joinToString(" ") { if (it.endsWith("tre") && it != "tre") it.dropLast(3) + "tr\u00E9" else it }
    }

    private fun plain(whole: String, fraction: String): String =
        number(whole.replace(".", "")) + if (fraction.isEmpty()) "" else " virgola " + number(fraction)

    private fun amount(whole: String, fraction: String, names: Pair<String, String>): String {
        val n = whole.replace(".", "")
        val head = if (n == "1") "un " + names.first else number(n) + " " + names.second
        return if (fraction.isEmpty() || fraction.toInt() == 0) head else head + " e " + number(fraction.padEnd(2, '0').toInt().toString())
    }

    private fun ordinal(n: Int, feminine: Boolean): String {
        val word = if (n in 1..10) ORDINALS[n] else {
            val stem = number(n.toString()).replace("tr\u00E9", "tre")
            (if (stem.endsWith("tre") || stem.endsWith("sei")) stem else stem.dropLast(1)) + "esimo"
        }
        return if (feminine) word.dropLast(1) + "a" else word
    }

    private fun date(day: String, month: String, year: String): String {
        val d = day.toInt()
        val m = month.toInt()
        if (d !in 1..31 || m !in 1..12) return "${number(day)} ${number(month)} ${number(year)}"
        return "${if (d == 1) "primo" else number(d.toString())} ${MONTHS[m - 1]} ${number(year)}"
    }

    private fun time(hours: String, minutes: String): String {
        val h = if (hours.toInt() == 1) "una" else number(hours.toInt().toString())
        return if (minutes.toInt() == 0) h else h + " e " + number(minutes.toInt().toString())
    }

    /** The original counts only a-z, 0-9 and _ as letters here. */
    private const val W = "[A-Za-z0-9_]"
    private const val NUM = "[0-9]{1,3}(?:\\.[0-9]{3})+|[0-9]+"
    private val money = Regex("(?:([\u20AC$\u00A3])\\s?($NUM)(?:,([0-9]{1,2}))?|($NUM)(?:,([0-9]{1,2}))?\\s?([\u20AC$\u00A3]))")
    private val slashDate = Regex("(?<![0-9])([0-9]{1,2})/([0-9]{1,2})/([0-9]{4}|[0-9]{2})(?![0-9])")
    private val clock = Regex("(?<![0-9:])([01]?[0-9]|2[0-3]):([0-5][0-9])(?![0-9:])")
    private val ordinalSign = Regex("(?<!$W)([0-9]{1,2})\\s?([\u00B0\u00BA\u00AA])(?!$W)")
    private val percent = Regex("($NUM)(?:,([0-9]+))?\\s?%")
    private val minus = Regex("(?:(?<=\\s)|^)[-\u2212](?=[0-9])")
    private val numbers = Regex("(?<![A-Za-z0-9_,.])($NUM)(?:,([0-9]+))?(?!$W)")
    private val atOne = Regex("(?<!$W)([Aa])lle una(?!$W)")
    private val spaces = Regex("\\s+")

    /** As the maker of the voice reads it. */
    internal fun original(text: String): String {
        var s = money.replace(text) { m ->
            val g = m.groupValues
            amount(g[2].ifEmpty { g[4] }, g[3].ifEmpty { g[5] }, CURRENCY.getValue(g[1].ifEmpty { g[6] }[0]))
        }
        s = slashDate.replace(s) { date(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }
        s = clock.replace(s) { time(it.groupValues[1], it.groupValues[2]) }
        s = ordinalSign.replace(s) { ordinal(it.groupValues[1].toInt(), it.groupValues[2] == "\u00AA") }
        s = percent.replace(s) { plain(it.groupValues[1], it.groupValues[2]) + " per cento" }
        s = minus.replace(s, "meno ")
        s = numbers.replace(s) { plain(it.groupValues[1], it.groupValues[2]) }
        s = atOne.replace(s) { it.groupValues[1] + "ll'una" }
        return spaces.replace(s, " ").trim()
    }

    private const val N = "([0-9]{1,3}(?:\\.[0-9]{3})+|[0-9]+)"
    private const val MONTH = "gennaio|febbraio|marzo|aprile|maggio|giugno|luglio|agosto|settembre|ottobre|novembre|dicembre"
    private const val ROMAN = "(?=[IVX])(X{0,3}(?:IX|IV|V?I{0,3}))"

    /** Feminine words an ordinal stands before or behind; others by their ending. */
    private val FEMININE = "legione divisione edizione stagione dinastia guerra regione sezione classe serie parte sessione olimpiade brigata armata legislatura repubblica coorte crociata".split(' ').toSet()
    private val MASCULINE = "problema programma poeta papa patriarca pianeta clima sistema tema duca atleta artista pilota tennista ciclista collega".split(' ').toSet()
    private fun isFeminine(word: String) = word.lowercase().let { it in FEMININE || it !in MASCULINE && (it.endsWith("a") || it.endsWith("ione")) }

    private val grouped = Regex("(?<![0-9.,])([0-9]{1,3})((?:[ \u00A0\u202F][0-9]{3})+)(?![0-9])(?=(?:,[0-9]+)?[ \u00A0\u202F]?(?:\\p{Ll}|[%\u20AC$\u00A3\u00B0]))")
    private val isoDate = py("(?<![\\d-])(\\d{4})-(\\d{2})-(\\d{2})(?![\\d-])")
    private val pointDate = py("(?<![\\d.])(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})(?![\\d.]\\d|\\d)")
    private val firstDay = py("(?<![\\w.,/-])1[\u00B0\u00BA]? (?=(?:$MONTH)\\b)", ignoreCase = true)
    private val hours = py("\\b(ore|alle|dalle|h) ?(\\d{1,2})[.:](\\d{2})(?!\\d|[.,]\\d)", ignoreCase = true)
    private val scaleMoney = py("(?:([\u20AC$\u00A3]|EUR|USD) ?)$N(?:,(\\d+))? ?(milioni|miliardi|mila|milione|miliardo|mln|mld)(?!\\w)")
    private val moneyScale = py("$N(?:,(\\d+))? ?(milioni|miliardi|mila|milione|miliardo|mln|mld)\\.? ?([\u20AC$\u00A3]|EUR|USD)(?!\\w)")
    private val scale = py("(?<=\\d) ?(mln|mld)(?:\\.|(?!\\w))")
    private val oneScale = py("(?<![\\w.,])1 (?=(?:milione|miliardo)\\b)")
    private val code = py("(?<!\\w)(EUR|USD) ?(?=\\d)|(?<=\\d) ?(EUR|USD)(?!\\w)")
    private val half = py("(?<![\\d.,/])(?:(\\d{1,9}) ?)?([\u00BD\u00BC\u00BE]|1/2|1/4|3/4)(?![\\d/])")
    private val HALVES = mapOf("\u00BD" to "mezzo", "1/2" to "mezzo", "\u00BC" to "un quarto", "1/4" to "un quarto", "\u00BE" to "tre quarti", "3/4" to "tre quarti")
    private val point = py("(?<![\\w.,/])(\\d{1,12})\\.(\\d{1,2})(?!\\w|[.,/-]\\d)")
    private val ordinalBig = py("(?<![\\w.,])(\\d{3,4}) ?([\u00B0\u00BA\u00AA])(?!\\w)")
    private val degrees = py("(?<=\\d) ?\u00B0 ?([CF])(?!\\w)")
    private val angle = py("(?<=,\\d{1,9})\u00B0")
    private val power = py("(\\b(?:[kcm]?m))([\u00B2\u00B3])")
    private val measure = py("(?<=\\d) ?(km/h|km2|km3|cm2|cm3|mm2|m/s|m2|m3|km|cm|mm|kg|mg|ml|cl|dl|hl|ha(?= ?[.,;)]| di |$)|kW|MW|GW|kWh|Hz|kHz|MHz|GHz|GB|MB|TB|KB|kB|W|V|[mlgt])(?![\\w/'\u2019]|\\.\\w)")
    private val MEASURE = ("km/h=chilometri orari;km2=chilometri quadrati;km3=chilometri cubi;cm2=centimetri quadrati;cm3=centimetri cubi;mm2=millimetri quadrati;m/s=metri al secondo;" +
        "m2=metri quadrati;m3=metri cubi;km=chilometri;cm=centimetri;mm=millimetri;kg=chilogrammi;mg=milligrammi;ml=millilitri;cl=centilitri;dl=decilitri;hl=ettolitri;ha=ettari;" +
        "kW=chilowatt;MW=megawatt;GW=gigawatt;kWh=chilowattora;Hz=hertz;kHz=chilohertz;MHz=megahertz;GHz=gigahertz;GB=gigabyte;MB=megabyte;TB=terabyte;KB=chilobyte;kB=chilobyte;" +
        "W=watt;V=volt;m=metri;l=litri;g=grammi;t=tonnellate").split(';').associate { it.substringBefore('=') to it.substringAfter('=') }
    private val oneUnit = Regex("(?<![\\p{L}0-9.,])1 (chilometri|centimetri|millimetri|chilogrammi|milligrammi|millilitri|centilitri|decilitri|ettolitri|ettari|metri|litri|grammi|tonnellate)( quadrati| cubi| orari)?(?!\\p{L})")
    private val oneThing = Regex("(?<![\\p{L}0-9.,/:-])1 (\\p{Ll}{3,})")
    private val notThings = "per con che del dei nel sul dal alla alle dopo prima contro".split(' ').toSet()
    private val range = py("(?<![\\w.,/-])(\\d{1,4})[-\u2013](\\d{1,4})(?![\\w/-]|[.,]\\d)")
    private val romanRange = py("(?<![\\w.])$ROMAN ?[-\u2013\u2014] ?$ROMAN(?!\\w)")
    private val romanBefore = py("(?<![\\w.'\u2019-])$ROMAN (?=(\\p{L}{3,}))")
    private val romanBehind = py("\\b(\\p{L}{4,}) $ROMAN(?!\\w|\\.\\w|')")
    private val christ = py("(?<!\\w)([ad]) ?\\. ?C\\.?(?!\\w)")
    private val sea = py("(?:\\bm )?s\\. ?l\\. ?m\\.?(?!\\w)")
    private val initial = py("(?<![\\w.'\u2019])(\\p{Lu})\\. (?=\\p{Lu}(?:\\.|\\p{Ll}))")
    private val saint = py("(?<!\\w)S\\. ?(\\p{Lu}\\p{Ll}+)")
    private val beforeNumber = listOf("n[.\u00B0\u00BA]|N[.\u00B0\u00BA]|nn\\." to "numero", "pp\\.|pagg\\." to "pagine", "p\\." to "pagina", "fig\\." to "figura", "artt\\." to "articoli", "capp?\\." to "capitolo", "voll\\." to "volumi", "ca\\." to "circa")
        .map { (a, b) -> py("(?<![\\w.])(?:$a) ?(?=\\d)", ignoreCase = true) to "$b " }
    private val SHORTS = listOf(
        "sig\\. ?ra" to "signora", "sig\\. ?na" to "signorina", "sig\\. ?re" to "signore", "dott\\. ?ssa" to "dottoressa", "dr\\. ?ssa" to "dottoressa", "prof\\. ?ssa" to "professoressa",
        "f\\.lli" to "fratelli", "p\\. ?es\\." to "per esempio", "ad es\\." to "ad esempio", "per es\\." to "per esempio", "es\\." to "esempio", "cfr\\." to "confronta", "ca\\." to "circa",
        "on\\. (?=\\p{Lu})" to "onorevole ", "mons\\. (?=\\p{Lu})" to "monsignor ", "gen\\. (?=\\p{Lu})" to "generale ", "col\\. (?=\\p{Lu})" to "colonnello ", "cav\\. (?=\\p{Lu})" to "cavalier ",
        "rag\\. (?=\\p{Lu})" to "ragionier ", "fig\\." to "figura", "lett\\." to "letteralmente", "sec\\." to "secolo", "ndr|n\\. ?d\\. ?r\\." to "nota del redattore", "etc\\." to "eccetera", "vs\\.?" to "contro",
        "s\\. ?p\\. ?a\\.?" to "esse pi a", "s\\. ?r\\. ?l\\.?" to "esse erre elle",
    ).map { (a, b) -> py("(?<![\\w.])(?:$a)(?!\\w)", ignoreCase = true) to b }
    private val web = py("\\bwww\\.(?=\\w)", ignoreCase = true)
    private val domain = py("(?<=\\w)\\.(?=(?:it|com|org|net|eu|gov|edu|info|de|fr|uk)(?![\\w.]\\w|\\w))")
    private val slash = Regex("(?<=\\p{L}{2}) ?/ ?(?=\\p{L}{2})")
    private const val SILENT = "#*_~|<>\\^\u2022\u2192\u2020"
    private val FOREIGN = mapOf('\u00DF' to "ss", '\u0142' to "l", '\u0141' to "L", '\u0111' to "d", '\u0110' to "D", '\u0131' to "i", '\u00F8' to "o", '\u00D8' to "O", '\u0153' to "e", '\u0152' to "E",
        '\u00E6' to "e", '\u00C6' to "E", '\u00E5' to "o", '\u00F1' to "gn", '\u00D1' to "Gn", '\u00E7' to "s", '\u00C7' to "S",
        '\u00FE' to "t", '\u00DE' to "T", '\u00F0' to "d", '\u00D0' to "D")
    private val soft = Regex("([\u0160\u0161\u010C\u010D])([AEIOUaeiou]?)")
    private const val OWN = "\u00E0\u00E8\u00E9\u00EC\u00ED\u00EE\u00F2\u00F3\u00F9\u00FA\u00C0\u00C8\u00C9\u00CC\u00CD\u00CE\u00D2\u00D3\u00D9\u00DA\u00E1\u00C1"

    private fun value(roman: String): Int {
        val v = roman.map { when (it) { 'I' -> 1; 'V' -> 5; else -> 10 } }
        return v.indices.sumOf { if (it + 1 < v.size && v[it] < v[it + 1]) -v[it] else v[it] }
    }

    private fun sign(s: String) = when (s) { "EUR" -> "\u20AC"; "USD" -> "$"; else -> s }

    private fun large(whole: String, fraction: String, scale: String, sign: String): String {
        val size = when (scale) { "mln" -> if (whole == "1") "milione" else "milioni"; "mld" -> if (whole == "1") "miliardo" else "miliardi"; else -> scale }
        val n = if (whole == "1" && fraction.isEmpty() && size.endsWith("o") || whole == "1" && size == "milione") "un" else plain(whole, fraction)
        return "$n $size" + (if (size == "mila") " " else " di ") + CURRENCY.getValue(sign(sign)[0]).second
    }

    /** What the original leaves out or reads wrong: units, short forms, large sums, feminine ordinals, "1" before a noun, foreign letters. */
    internal fun improved(text: String): String {
        var s = Unicode.normalize(text, Form.NFC)
        if (s.any { it > '\u007F' && it.isLetter() && it !in OWN && (it in '\u0080'..'\u024F' || it in '\u1E00'..'\u1EFF') }) {
            s = soft.replace(s) { m ->
                val (c, next) = m.destructured
                val base = if (c.lowercase() == "\u010D") "c" else if (next.isEmpty()) "s" else "sc"
                (if (c[0].isUpperCase()) base.replaceFirstChar { it.uppercase() } else base) + (if (next.lowercase() in setOf("a", "o", "u")) "i" else "") + next
            }
            s = s.map { c -> FOREIGN[c] ?: if (c in OWN || c !in '\u00C0'..'\u024F' && c !in '\u1E00'..'\u1EFF') c.toString() else Unicode.normalize(c.toString(), Form.NFD).take(1) }.joinToString("")
        }
        s = grouped.replace(s) { m -> m.groupValues[1] + m.groupValues[2].filter { it.isDigit() } }
        s = christ.replace(s) { m -> (if (m.groupValues[1] == "a") "avanti Cristo" else "dopo Cristo") + stop(s, m) }
        s = sea.replace(s) { m -> (if (m.value.startsWith("m ")) "metri " else "") + "sul livello del mare" + stop(s, m) }
        for ((re, words) in SHORTS) s = re.replace(s) { m -> words + stop(s, m) }
        for ((re, words) in beforeNumber) s = re.replace(s, words)
        s = saint.replace(s) { m -> (if (m.groupValues[1].endsWith("a") && m.groupValues[1] !in setOf("Andrea", "Luca", "Nicola", "Mattia")) "Santa " else "San ") + m.groupValues[1] }
        s = initial.replace(s) { it.groupValues[1] + " " }
        s = isoDate.replace(s) { m -> "${m.groupValues[3]}/${m.groupValues[2]}/${m.groupValues[1]}" }
        s = pointDate.replace(s) { m -> "${m.groupValues[1]}/${m.groupValues[2]}/${m.groupValues[3]}" }
        s = hours.replace(s) { m -> if (m.groupValues[2].toInt() > 23 || m.groupValues[3].toInt() > 59) m.value else (if (m.groupValues[1].length == 1) "ore" else m.groupValues[1]) + " ${m.groupValues[2]}:${m.groupValues[3]}" }
        s = firstDay.replace(s, "primo ")
        s = scaleMoney.replace(s) { m -> large(m.groupValues[2], m.groupValues[3], m.groupValues[4], m.groupValues[1]) }
        s = moneyScale.replace(s) { m -> large(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4]) }
        s = code.replace(s) { m -> sign(m.value.trim()) }
        s = scale.replace(s) { if (it.groupValues[1] == "mln") " milioni" else " miliardi" }
        s = oneScale.replace(s, "un ")
        s = half.replace(s) { m ->
            val (n, part) = m.destructured
            if (n.isEmpty()) (if (HALVES[part] == "mezzo") "mezzo" else HALVES.getValue(part)) else "$n e " + HALVES[part]
        }
        s = ordinalBig.replace(s) { ordinal(it.groupValues[1].toInt(), it.groupValues[2] == "\u00AA") }
        s = degrees.replace(s) { if (it.groupValues[1] == "C") " gradi" else " gradi Fahrenheit" }
        s = angle.replace(s, " gradi")
        s = power.replace(s) { it.groupValues[1] + if (it.groupValues[2] == "\u00B2") "2" else "3" }
        s = measure.replace(s) { " " + MEASURE.getValue(it.groupValues[1]) }
        s = oneUnit.replace(s) { m -> "1 " + (if (m.groupValues[1] == "tonnellate") "tonnellata" else m.groupValues[1].dropLast(1) + "o") + when (m.groupValues[2]) { " quadrati" -> " quadrato"; " cubi" -> " cubo"; " orari" -> " orario"; else -> "" } }
        s = oneThing.replace(s) { m ->
            val w = m.groupValues[1]
            if (w in notThings || w.endsWith("i") || w.endsWith("e") && !w.endsWith("ione")) m.value
            else (if (isFeminine(w)) "una " else if (Regex("s[^aeiou].*|z.*|gn.*|ps.*|x.*|y.*").matches(w)) "uno " else "un ") + w
        }
        s = point.replace(s) { m -> "${m.groupValues[1]},${m.groupValues[2]}" }
        s = range.replace(s) { "${it.groupValues[1]} ${it.groupValues[2]}" }
        s = romanRange.replace(s) { "${it.groupValues[1]} ${it.groupValues[2]}" }
        s = romanBefore.replace(s) { m -> if (isFeminine(m.groupValues[2])) ordinal(value(m.groupValues[1]), true) + " " else m.value }
        s = romanBehind.replace(s) { m ->
            val (w, r) = m.destructured
            if (r.length > 1 && isFeminine(w) && w !in setOf("Andrea", "Luca", "Nicola", "Mattia", "Papa", "Enea", "Numa")) "$w ${ordinal(value(r), true)}" else m.value
        }
        s = web.replace(s, "vu vu vu punto ")
        s = domain.replace(s, " punto ")
        s = slash.replace(s, " ")
        s = s.replace("&", " e ").replace("@", " chiocciola ")
        return if (s.any { it in SILENT }) s.map { if (it in SILENT) ' ' else it }.joinToString("") else s
    }

    /** The point of a short form that also ends the sentence. */
    private fun stop(s: String, m: MatchResult) = if (m.value.endsWith(".") && s.substring(m.range.last + 1).trimStart().firstOrNull()?.isUpperCase() != false && s.substring(m.range.last + 1).isBlank()) "." else ""
}
