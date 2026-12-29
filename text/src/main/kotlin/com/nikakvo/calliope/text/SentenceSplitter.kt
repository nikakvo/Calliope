// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

/**
 * Splits cleaned text into sentences. A sentence ends at . ! ? or an ellipsis
 * (with any closing quotes or brackets) followed by a space and a character
 * that can start a sentence, or at a line break. Abbreviations (Bulgarian and
 * English), initials and decimal numbers do not end a sentence. Sentences
 * longer than [maxChars] are split again at clause marks near the middle, so
 * no single piece takes long to synthesize.
 *
 * Own rules instead of a BreakIterator: the JVM and Android break iterators
 * differ, and with own rules the unit tests show exactly what the phone does.
 */
class SentenceSplitter(private val maxChars: Int = 300) {

    fun split(text: String): List<String> {
        val out = ArrayList<String>()
        for (line in text.split('\n')) {
            val l = line.trim()
            if (l.isNotEmpty()) splitLine(l, out)
        }
        return out.flatMap { splitLong(it) }.filter { s -> s.any { Character.isLetterOrDigit(it) } }
    }

    private fun splitLine(line: String, out: MutableList<String>) {
        var start = 0
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (c in OWN_ENDS && !(line.getOrNull(i - 1)?.isDigit() == true && line.getOrNull(i + 1)?.isDigit() == true)) {
                // Often no space follows, and these marks have no other use
                i++
                while (i < line.length && (line[i] in OWN_ENDS || line[i] in ".!?\u2026" || line[i] in WIDE_CLOSERS || line[i] in CLOSERS || line[i] == ' ')) i++
                out.add(line.substring(start, i).trim())
                start = i
                continue
            }
            if (c == '.' || c == '!' || c == '?' || c == '\u2026') {
                var end = i + 1
                while (end < line.length && (line[end] in ".!?\u2026")) end++
                while (end < line.length && line[end] in CLOSERS) end++
                if (end < line.length && line[end] == ' ' && endsSentence(line, start, i, end)) {
                    out.add(line.substring(start, end).trim())
                    start = end + 1
                    i = start
                    continue
                }
                i = end
                continue
            }
            i++
        }
        if (start < line.length) out.add(line.substring(start).trim())
    }

    /** [dot] is the first terminator, [after] the index of the space after it. */
    private fun endsSentence(line: String, start: Int, dot: Int, after: Int): Boolean {
        // Next visible character must be able to start a sentence
        var n = after
        while (n < line.length && line[n] == ' ') n++
        if (n >= line.length) return true
        var next = line[n]
        var k = n
        while (k < line.length && line[k] in OPENERS) k++
        if (k < line.length) next = line[k]
        val term = line[dot]
        if (term != '.') return !next.isLowerCase()
        if (next.isLowerCase()) return false
        // Word before the period
        var w = dot
        while (w > start && !line[w - 1].isWhitespace()) w--
        val word = line.substring(w, dot).trimStart(*OPENERS.toCharArray())
        if (word.isEmpty()) return true
        // Initials: "J. R. R. Tolkien", "Ив. Вазов" has 2 letters (abbreviation list)
        if (word.length == 1 && word[0].isLetter() && word[0].isUpperCase()) return false
        if (word.lowercase() in ABBREVIATIONS || TeluguNormalizer.isShort(word)) return false
        if (next.isDigit() && word.lowercase() in NUMBER_ABBREVIATIONS) return false
        if (goesOnInGerman(line, start, w, word, k)) return false
        // "т.е." / "e.g." style: letters separated by periods
        if (word.contains('.') && word.split('.').all { it.length <= 2 }) return false
        return true
    }

    /** "am 3. Mai", "der 2. Weltkrieg", "5 Mio. Euro", "z. B. Hunde": nouns have a capital, so it proves nothing. */
    private fun goesOnInGerman(line: String, start: Int, from: Int, word: String, next: Int): Boolean {
        val before = line.substring(start, from).trimEnd().substringAfterLast(' ').trimStart(*OPENERS.toCharArray())
        if (word.length == 1 && word[0].isLowerCase()) return word[0] in "adeinouvz" && GERMAN_LETTERS.matchesAt(line, next)
        if (word.lowercase() in GERMAN_AMOUNTS) return before.lastOrNull()?.isDigit() == true
        val number = word.length <= 3 && word.all { it in '0'..'9' }
        if (!number && Normalizer.roman(word) == null) return false
        var end = next
        while (end < line.length && line[end].isLetter()) end++
        val noun = line.substring(next, end)
        return noun in GERMAN_MONTHS || GERMAN_COUNTED.any { noun.endsWith(it, ignoreCase = true) } || number && before.lowercase() in GERMAN_ARTICLES
    }

    private fun splitLong(s: String): List<String> {
        if (s.length > MAX_HAN && Han.length(s) > MAX_HAN) return splitWide(s)
        if (s.length <= maxChars) return listOf(s)
        val mid = s.length / 2
        var best = -1
        var bestDist = Int.MAX_VALUE
        for ((idx, ch) in s.withIndex()) {
            if (ch in ",;:\u060C\u061B" && idx + 1 < s.length && s[idx + 1] == ' ') {
                val d = kotlin.math.abs(idx - mid)
                if (d < bestDist) { best = idx; bestDist = d }
            }
        }
        if (best < 0) {
            // No clause mark: split at the space nearest to the middle
            for ((idx, ch) in s.withIndex()) {
                if (ch == ' ') {
                    val d = kotlin.math.abs(idx - mid)
                    if (d < bestDist) { best = idx; bestDist = d }
                }
            }
            if (best < 0) return listOf(s)
            return splitLong(s.substring(0, best).trim()) + splitLong(s.substring(best + 1).trim())
        }
        return splitLong(s.substring(0, best + 1).trim()) + splitLong(s.substring(best + 2).trim())
    }

    /** Near the middle after a wide mark, else at any place: a character is a syllable or two. */
    private fun splitWide(s: String): List<String> {
        val mid = s.length / 2
        val mark = (1 until s.length).filter { s[it - 1] in WIDE_MARKS }.minByOrNull { kotlin.math.abs(it - mid) }
        // Japanese: a word begins where hiragana (the endings) stop
        val word = (1 until s.length).filter { s[it - 1] in '\u3041'..'\u3096' && s[it] !in '\u3041'..'\u3096' && s[it] != '\u30FC' }.minByOrNull { kotlin.math.abs(it - mid) }
        val cut = mark ?: word ?: if (s[mid].isLowSurrogate()) mid + 1 else mid
        return splitLong(s.substring(0, cut).trim()) + splitLong(s.substring(cut).trim())
    }

    companion object {
        private const val OWN_ENDS = Marks.WIDE_ENDS + Marks.INDIC_ARABIC_ENDS
        private const val WIDE_CLOSERS = "\u300D\u300F\u300B\u3011\uFF09"
        private const val WIDE_MARKS = "\uFF0C\uFF1B\uFF1A\u3001\u2026"

        /** About 10 seconds of speech: the time a model needs grows much faster than the length. */
        private const val MAX_HAN = 50
        private const val CLOSERS = "\"'\u201D\u2019\u00BB\u203A)]}"
        private const val OPENERS = "\"'\u201C\u201E\u2018\u00AB\u2039([{"
        private val ABBREVIATIONS = setOf(
            // Bulgarian
            "г", "гр", "ул", "бул", "кв", "ж.к", "т.е", "т.н", "др", "напр", "вж", "стр", "л",
            "проф", "доц", "акад", "инж", "д-р", "св", "пл", "мин", "сек", "ч", "лв", "ст", "с",
            "обл", "общ", "бел", "прим", "изд", "т", "р", "пр", "сл", "хр", "хил", "млн", "млрд",
            // English
            "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "vs", "etc", "e.g", "i.e",
            "fig", "vol", "mt", "ft", "approx", "dept", "inc", "ltd", "jan", "feb",
            "mar", "apr", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec",
            // Polish, only those that no other language ends a sentence with
            "godz", "inż", "hab", "św", "ks", "ds", "ws", "zob", "wyd", "woj", "gm", "kpt", "tzw", "tzn", "tj", "nr", "gen", "im",
            // Danish
            "kl", "ca", "bl", "f.eks", "eks", "bl.a", "mht", "pga", "jf", "evt", "inkl", "ekskl", "dvs", "hhv", "vedr", "tlf", "skt", "ifm", "iflg",
            // Portuguese, those that no other language ends a sentence with
            "sra", "srs", "dra", "séc", "sécs", "pág", "págs", "arq", "exmo", "exma", "av",
            // Italian, those that no other language ends a sentence with
            "sig", "sigg", "dott", "ing", "avv", "geom", "mons", "cfr", "sig.ra", "dott.ssa", "prof.ssa", "pagg", "p.es",
            // Indonesian, those that no other language ends a sentence with
            "jl", "jln", "gg", "tgl", "pkl", "telp", "tlp", "drg", "drs", "hj", "tn", "ny", "sdr", "sdri", "bpk", "yth", "kab", "kec", "prov", "hlm", "s.d", "jend", "letjen", "kapt", "kav", "hub",
            // Norwegian, those that no other language ends a sentence with
            "jfr", "avd", "adr", "stk",
            // Finnish, those that no other language ends a sentence with
            "esim", "vrt", "toht", "engl", "ruots", "nro",
            // German, those that no other language ends a sentence with
            "bzw", "evtl", "ggf", "exkl", "vgl", "sog", "frl", "hrsg", "bspw", "geb", "ehem", "insb", "bzgl", "zzgl", "frz", "dipl", "hr", "fr", "str",
        )
        private val GERMAN_LETTERS = Regex("\\p{Lu}\\p{L}{0,2}\\.")
        private val GERMAN_AMOUNTS = setOf("mio", "mrd", "tsd", "std", "sek", "min")
        private val GERMAN_MONTHS = ("Januar Februar März April Mai Juni Juli August September Oktober November Dezember " +
            "Jan Feb Mär Apr Jun Jul Aug Sep Sept Okt Nov Dez").split(' ').toSet()
        private val GERMAN_ARTICLES = "der die das den dem des am zum zur vom im ins beim ein eine einen einem einer".split(' ').toSet()
        private val GERMAN_COUNTED = ("jahrhundert jahrhunderts jahrtausend jahrtausends weltkrieg weltkriegs weltkrieges klasse platz auflage liga stock etage tag kapitel semester spieltag runde etappe mal " +
            "lebensjahr bezirk obergeschoss minute halbzeit satz akt staffel folge generation armee division konzil sinfonie dynastie republik jh").split(' ')
        /** Polish ones that are words elsewhere ("art"): only before a number. */
        private val NUMBER_ABBREVIATIONS = setOf("art", "ust", "poz", "tel", "ok", "pow", "par", "pag", "cap", "p", "pp", "n", "no", "hal", "rp", "ed", "nmr", "okt", "agt", "des", "agu", "abs", "bd", "kap", "abb", "ziff", "rn", "v", "s", "klo", "puh")
    }
}
