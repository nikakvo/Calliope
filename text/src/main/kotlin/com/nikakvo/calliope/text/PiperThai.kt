// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Thai: phonemize_thai.py of piper1-gpl 1.9 (GPL-3.0-or-later) and what it uses of TLTK 1.16 by Wirote Aroonmanakun (MIT):
// syllables by trigram counts, every reading of a syllable, the likeliest reading beside its neighbours.
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode
import kotlin.math.abs
import kotlin.math.ln

/** Sorted "key TAB value" lines kept as the bytes of the file: hundreds of thousands of them cost no more than that. */
internal class SortedLines(private val b: ByteArray) {
    operator fun get(key: String): String? {
        val k = key.toByteArray()
        var low = 0
        var high = b.size
        while (low < high) {
            var start = (low + high) ushr 1
            while (start > low && b[start - 1] != LF) start--
            var i = 0
            while (i < k.size && b[start + i] == k[i]) i++
            val here = b[start + i]
            if (i == k.size && here == TAB) {
                var end = start + i
                while (b[end] != LF) end++
                return String(b, start + i + 1, end - start - i - 1, Charsets.UTF_8)
            }
            if (i == k.size || here != TAB && (k[i].toInt() and 255) < (here.toInt() and 255)) high = start else {
                low = start + i
                while (b[low] != LF) low++
                low++
            }
        }
        return null
    }

    private companion object {
        const val LF = '\n'.code.toByte()
        const val TAB = '\t'.code.toByte()
    }
}

internal class PiperThai(data: TinyData) : PiperSounds() {
    private val syllables = ThaiSyllables(data)

    override fun ipa(text: String): String = sentences.split(text).map(::sentence).filter { it.isNotEmpty() }.joinToString(" ")

    private fun sentence(text: String): String {
        val s = ThaiNumbers.spoken(text)
        val out = StringBuilder()
        var at = 0
        for (m in run.findAll(s)) {
            out.append(marks(s.substring(at, m.range.first))).append(syllables.read(m.value))
            at = m.range.last + 1
        }
        return out.append(marks(s.substring(at))).toString().trim(' ')
    }

    private fun marks(s: String): String {
        val out = StringBuilder()
        for (c in s) if (c in ".,?!:;-") out.append(c) else if (out.isEmpty() || out.last() != ' ') out.append(' ')
        return out.toString()
    }

    private companion object {
        val run = Regex("[\\u0E01-\\u0E2E\\u0E30-\\u0E3A\\u0E40-\\u0E4E]+")
        val sentences = Regex("(?<=[.?!])\\s+|\\n+")
    }
}

/** Signs and numbers in words, every word on its own. */
internal object ThaiNumbers {
    private val UNITS = "ศูนย์ หนึ่ง สอง สาม สี่ ห้า หก เจ็ด แปด เก้า".split(' ')
    private val POWERS = listOf(100_000L to "แสน", 10_000L to "หมื่น", 1000L to "พัน", 100L to "ร้อย")
    private val saraAm = Regex("\u0E4D([\u0E48-\u0E4B]?)\u0E32")
    private val grouped = py("(?<=\\d),(?=\\d{3}\\b)")
    private val baht = py("฿\\s*(-?\\d+(?:\\.\\d+)?)")
    private val percent = py("(-?\\d+(?:\\.\\d+)?)\\s*%")
    private val number = py("(?<!\\w)-?\\d+(?:\\.\\d+)?")
    private val glued = py("\\d+(?:\\.\\d+)?")
    private val silent = Regex("[\u0E2F\u0E4F\u0E5A\u0E5B\u200B\u200C\u200D\uFEFF]")

    fun words(n: Long): String = when {
        n < 10 -> UNITS[n.toInt()]
        n < 100 -> (if (n < 20) "" else if (n < 30) "ยี่ " else UNITS[(n / 10).toInt()] + " ") + "สิบ" + (if (n % 10 == 0L) "" else if (n % 10 == 1L) " เอ็ด" else " " + UNITS[(n % 10).toInt()])
        n < 1_000_000 -> POWERS.first { n >= it.first }.let { (p, name) -> UNITS[(n / p).toInt()] + " " + name + if (n % p == 0L) "" else " " + words(n % p) }
        else -> words(n / 1_000_000) + " ล้าน" + if (n % 1_000_000 == 0L) "" else " " + words(n % 1_000_000)
    }

    fun words(s: String): String {
        val whole = s.trimStart('-').substringBefore('.')
        val said = if (whole.length > 18) whole.map { UNITS[it - '0'] }.joinToString(" ") else words(whole.toLong())
        return (if (s[0] == '-') "ลบ " else "") + said + if ('.' in s) " จุด " + s.substringAfter('.').map { UNITS[it - '0'] }.joinToString("") else ""
    }

    fun spoken(text: String): String {
        var s = String(CharArray(text.length) { i -> text[i].let { c -> if (c in '๐'..'๙') '0' + (c - '๐') else if (c == 'ฃ') 'ข' else if (c == 'ฅ') 'ค' else c } })
        s = saraAm.replace(Unicode.normalize(s, Form.NFC), "$1\u0E33").replace("ฯลฯ", "ละ")
        if (s.any { it in '0'..'9' }) {
            s = grouped.replace(s, "")
            s = baht.replace(s, "$1 บาท")
            s = percent.replace(s, "$1 เปอร์เซ็นต์")
            s = number.replace(s) { words(it.value) }
            // A number right behind a letter: the original leaves it out
            s = glued.replace(s) { " " + words(it.value) + " " }
        }
        return silent.replace(s, "")
    }
}

private class ThaiSyllables(data: TinyData) {
    /** A spelling and how it is read; the capitals of a reading stand for the letters of the groups. */
    private class Rule(val index: Int, val spelling: Regex?, val readings: List<String>)

    private val three = SortedLines(data.asset("piper/th_tri.tsv"))
    private val two = SortedLines(data.asset("piper/th_bi.tsv"))
    private val one = SortedLines(data.asset("piper/th_one.tsv"))
    private val dictionary = SortedLines(data.asset("piper/th_words.tsv"))
    private var total = 0L
    private var different = 0L
    private val first = HashMap<Char, String>()
    private val last = HashMap<Char, String>()
    private val pairs = HashMap<Char, String>()
    private val fixed = HashMap<String, Rule>()
    private val patterns = ArrayList<Rule>()
    private val longest: Int

    /** How often a syllable is read in a way: beside both neighbours, one of them, alone, and by the kind of spelling. */
    private val said = HashMap<String, Double>()
    private val seen = HashMap<String, Double>()

    init {
        var n = 0
        for (line in PiperSounds.lines(data, "th_rules.tsv")) {
            val f = line.split('\t')
            when (f[0]) {
                "@total" -> { total = f[1].toLong(); different = f[2].toLong() }
                "@first" -> first[f[1][0]] = f[2]
                "@last" -> last[f[1][0]] = f[2]
                "@pair" -> pairs[f[1][0]] = f[2]
                else -> if (f[0].all { it in '\u0E01'..'\u0E5B' }) fixed[f[0]] = Rule(n++, null, f.drop(1))
                else patterns += Rule(n++, Regex(f[0]), f.drop(1))
            }
        }
        longest = fixed.keys.maxOf { it.length }
        fun count(where: String, how: String, v: Double) {
            said.merge("$where\t$how", v, Double::plus)
            seen.merge(where, v, Double::plus)
        }
        for (line in PiperSounds.lines(data, "th_say.tsv")) {
            val (key, v) = line.split('\t')
            val (a, b, c, how) = key.split(SEP)
            val x = v.toDouble()
            count("3$a$SEP$b$SEP$c", how, x)
            count("2$a$SEP$b", how, x)
            count("2$b$SEP$c", how, x)
            count("1$b", how, x)
            count("0" + shape(b), sounds(how), x)
        }
    }

    private fun shape(s: String) = s.filter { it !in TONES }.map { if (it in 'ก'..'ฮ') 'C' else it }.joinToString("")
    private fun sounds(s: String) = s.filter { it !in '0'..'9' }.map { if (it in "aeio@OuxU") it else 'C' }.joinToString("")

    private fun numbers(t: SortedLines, key: String) = t[key]?.split('\t')?.map { it.toDouble() }

    /** Readings found for each spelling in the text of one call. */
    private val readings = HashMap<String, ArrayList<String>>()
    private val chances = HashMap<String, Double>()

    /** A run of Thai letters as sounds, words parted by spaces. */
    fun read(run: String): String {
        val text = run.replace("เเ", "แ").replace("\u0E4D\u0E32", "\u0E33").replace("ฤา", "ฤๅ").replace("ฦา", "ฦๅ")
        val out = ArrayList<String>()
        var from = 0
        for (i in 1..text.length) if (i == text.length || text[i - 1] == 'ๆ') {
            out += chunk(text.substring(from, i)).split('|').map(::ipa).filter { it.isNotEmpty() }
            from = i
        }
        if (chances.size > 20_000) chances.clear()
        return out.joinToString(" ")
    }

    private fun ipa(word: String): String = word.split('~', '\'', '^', '.', '+').joinToString("") { s ->
        var t = long.replace(s, "$1ː")
        t = breath.replace(t, "$1ʰ")
        val x = t.map { SOUNDS[it] ?: it }.joinToString("")
        if (x.any { it !in KNOWN }) "" else x
    }

    /** "ๆ" repeats the word before it, so that word is read on its own. */
    private fun chunk(s: String): String {
        if (!s.endsWith("ๆ") || s.length < 4) return parsed(s)
        val w = ArrayList(words(s) ?: return parsed(s))
        if (w.size >= 2 && w.last() == "ๆ") { w.removeAt(w.lastIndex); w[w.lastIndex] += "ๆ" }
        if (w.size < 2 || !w.last().endsWith("ๆ") || w.last().length < 2) return parsed(s)
        return parsed(s.dropLast(w.last().length)) + "|" + parsed(w.last())
    }

    private fun parsed(s: String): String {
        readings.clear()
        val list = best(s, readings(s), true) ?: return ""
        val said = list.indices.map { reading(list.getOrElse(it - 1) { "|" }, list[it], list.getOrElse(it + 1) { "|" }) }
        val out = ArrayList<Pair<String, String>>()
        // A silent end belongs to the syllable before it
        for ((t, p) in list.zip(said)) if (p.isEmpty() && '์' in t && out.isNotEmpty() && out.last().second.isNotEmpty()) out[out.lastIndex] = out.last().first + t to out.last().second else out += t to p
        val joined = out.joinToString("~") { (t, p) -> if (list.size > 1 && t == "อาริย์") "?aan0" else p }
        return again.replace(joined, "$1$2|$2")
    }

    /** Where which spelling fits: start, end. With [readings] filled on the way. */
    private fun readings(s: String): Array<HashMap<Int, List<String>>> {
        val chart = Array(s.length + 1) { HashMap<Int, List<String>>() }
        for ((rule, i, n, groups) in hits(s)) {
            val form = s.substring(i, i + n)
            chart[i][i + n] = listOf(form)
            val all = readings.getOrPut(form) { ArrayList() }
            for (r in rule.readings) {
                val code = r.filter { it in "AKYDZCRX" }
                if (code.isEmpty()) { all += r; continue }
                var p = replaced(r, code, groups) ?: continue
                if (allowed(code, groups, form)) {
                    val (q, tone) = toned(form, p, code, groups)
                    p = changed(form, q)
                    if (tone < "5") { p = p.replace("8", tone); all += p }
                }
                if (form.startsWith("ทร") && p.startsWith("thr")) all += p.replace("thr", "s")
            }
            if (all.isEmpty()) chart[i].remove(i + n)
        }
        return chart
    }

    private data class Hit(val rule: Rule, val at: Int, val length: Int, val groups: String)

    private fun hits(s: String): List<Hit> {
        val out = ArrayList<Hit>()
        for (i in s.indices) {
            for (n in 1..minOf(longest, s.length - i)) fixed[s.substring(i, i + n)]?.let { out += Hit(it, i, n, "") }
        }
        for (r in patterns) {
            val m = r.spelling!!.toPattern().matcher(s)
            for (i in s.indices) {
                m.region(i, s.length)
                if (m.lookingAt() && m.end() > i) out += Hit(r, i, m.end() - i, (1..minOf(3, m.groupCount())).joinToString("") { m.group(it).orEmpty() })
            }
        }
        return out.sortedWith(compareBy({ it.rule.index }, { it.at }))
    }

    private fun replaced(reading: String, code: String, groups: String): String? {
        var s = reading
        for ((i, x) in code.withIndex()) {
            val c = groups.getOrNull(i) ?: return null
            s = s.replace(x.toString(), (if (x in "YDZ") last else first)[c] ?: return null)
        }
        return s + "8"
    }

    private fun allowed(code: String, g: String, form: String): Boolean {
        if ('.' in form) return true
        if ("CR" in code && g.take(2) in NO_CLUSTER) return false
        if ("AK" in code && g[1] !in pairs[g[0]].orEmpty()) return false
        return !(g.indexOf('ข', 1) > 0 && form.none { it in "\u0E38\u0E31\u0E40" })
    }

    /** The reading and its tone: 0 to 4, "9" for a spelling that cannot be. */
    private fun toned(form: String, reading: String, code: String, g: String): Pair<String, String> {
        if (given.containsMatchIn(reading)) return given.replace(reading, "$1") to ""
        var lead = ""
        var init = ""
        if ('X' in code) init = g.take(1) else if ("AK" in code || "CR" in code) {
            lead = g.take(1)
            init = g.drop(1).take(1)
        }
        val plain = reading.replace("ch", "C").filter { it !in '0'..'4' }.removeSuffix("8")
        val longVowel = double.containsMatchIn(plain)
        val live = plain.last() in "mnwjlN" || plain.last() !in "pktfscC" && longVowel
        val p = if ("+'" in reading) reading.replace("+", if (lead in "ผฝถขสหฉศษ" || lead in "กจดตบปอ") "1" else "3") else reading
        val mark = TONES.indexOfFirst { it in form }.let { if (it < 0) 4 else it }
        val single = init in "งญณนมยรลวฬ" && lead.isNotEmpty()
        val row = when {
            init in MIDDLE || init !in HIGH && single && lead in MIDDLE -> if (live) "12340" else "92341"
            init in HIGH || single && lead in HIGH -> if (live) "12994" else "92991"
            live -> "23990"
            double.containsMatchIn(p) -> "93942"
            else -> "29943"
        }
        return p to row[mark].toString()
    }

    private fun changed(form: String, reading: String): String = when {
        shorter[0].containsMatchIn(reading) -> reading.replace("xx", "x")
        shorter[1].containsMatchIn(reading) -> reading.replace("ee", "e")
        shorter[2].containsMatchIn(reading) -> reading.replace("@@", "\\@")
        form in BARE && '\'' in reading -> reading.substringAfterLast('\'')
        'ห' in form && "ha1" in reading && !ownH.containsMatchIn(form) -> reading.substringAfterLast('\'')
        quietR.containsMatchIn(form) && ("cr" in reading || "sr" in reading) -> reading.replace("r", "")
        else -> reading
    }

    /** The likeliest chain of syllables from start to end. */
    private fun best(s: String, chart: Array<HashMap<Int, List<String>>>, read: Boolean): List<String>? {
        val end = s.length
        if (!reaches(chart, end)) for (i in 0 until end) if (chart[i].isEmpty()) {
            var k = i + 1
            while (k < end && s[k] in SIGNS) k++
            chart[i][k] = listOf(s.substring(i, k))
        }
        val score = HashMap<Int, Double>()
        for ((k, v) in chart[0]) score[k] = chance(v)
        for (j in 1 until end) {
            val before = chart[0][j] ?: continue
            for ((k, v) in chart[j]) {
                val list = merged(before + v, read)
                val p = chance(list)
                if (k !in chart[0] || p > score.getValue(k)) { chart[0][k] = list; score[k] = p }
            }
        }
        return chart[0][end]
    }

    private fun reaches(chart: Array<HashMap<Int, List<String>>>, end: Int): Boolean {
        val ok = BooleanArray(end + 1)
        ok[0] = true
        for (i in 0 until end) if (ok[i]) for (k in chart[i].keys) ok[k] = true
        return ok[end]
    }

    /** A silent letter goes to the syllable before it. */
    private fun merged(list: List<String>, read: Boolean): List<String> {
        val out = ArrayList<String>()
        var silent: String? = null
        for (s in list.asReversed()) {
            if (s.length < 4 && s.indexOf('์') > 0) { silent = s; continue }
            val x = silent
            if (x == null) out += s else {
                if (read) {
                    val more = readings.getOrPut(s + x) { ArrayList() }
                    for (p in readings[s].orEmpty()) if (p !in more) more += p
                }
                out += s + x
                silent = null
            }
        }
        return out.asReversed()
    }

    private fun chance(list: List<String>): Double {
        var a = EDGE
        var b = EDGE
        var sum = 1.0
        for (w in list) {
            sum += chances.getOrPut("$a$SEP$b$SEP$w") { ln(chance(a, b, w)) }
            a = b
            b = w
        }
        return sum
    }

    private fun chance(a: String, b: String, w: String): Double {
        val p3 = three["$a$SEP$b$SEP$w"]?.toDouble()?.let { t -> numbers(two, "$a$SEP$b")!!.let { t / (it[0] + it[1]) } } ?: 0.0
        val p2 = numbers(two, "$b$SEP$w")?.get(0)?.takeIf { it > 0 }?.let { t -> numbers(one, b)!!.let { t / (it[0] + it[1]) } } ?: 0.0
        val p1 = (numbers(one, w)?.get(0) ?: 0.0) / (total + different)
        return 0.8 * p3 + 0.15 * p2 + 0.1 * p1 + 1.0 / (total + different)
    }

    private fun reading(before: String, s: String, after: String): String {
        val all = readings[s].orEmpty()
        if (all.size < 2) return all.firstOrNull().orEmpty()
        var best = ""
        var most = 0.0
        for (p in all) {
            fun part(where: String, how: String = p) = said["$where\t$how"]?.let { (1 + ln(it)) / (1 + ln(seen.getValue(where))) } ?: 0.0
            val c = 0.8 * part("3$before$SEP$s$SEP$after") + 0.16 * (part("2$before$SEP$s") * 0.25 + part("2$s$SEP$after") * 0.75) + 0.03 * part("1$s") + 0.00001 * part("0" + shape(s), sounds(p)) + 0.00000000001
            if (c > most) { most = c; best = p } else if (c == most && '\'' in p && p.length > best.length) best = p
        }
        return best
    }

    /** The words of [s]: syllables that belong together by the dictionary and by how often they meet. */
    private fun words(s: String): List<String>? {
        val spots = Array(s.length + 1) { HashMap<Int, List<String>>() }
        for ((rule, i, n, g) in hits(s)) {
            val led = rule.readings.isNotEmpty() && rule.readings.all { r -> "AK" in r.filter { it in "AKYDZCRX" } }
            if (!led || g.length < 2 || g[1] in pairs[g[0]].orEmpty()) spots[i][i + n] = listOf(s.substring(i, i + n))
        }
        val list = best(s, spots, false) ?: return null
        val n = list.size
        fun known(w: String) = dictionary[w] != null
        val chart = Array(n + 1) { HashMap<Int, List<String>>() }
        val strength = HashMap<Pair<Int, Int>, Double>()
        for (i in 0 until n) {
            chart[i][i + 1] = listOf(list[i])
            if (!known(list[i])) for (j in i + 1 until n) {
                if (known(list[j])) break
                chart[i][j + 1] = listOf(list.subList(i, j + 1).joinToString(""))
            }
        }
        for (i in 0 until n) for (j in i + 1..n) {
            val w = list.subList(i, j).joinToString("")
            if (!known(w)) continue
            chart[i][j] = listOf(w)
            strength[i to j] = (i until j - 1).sumOf { together(list[it], list[it + 1]) }
        }
        for (j in 1 until n) {
            val before = chart[0][j] ?: continue
            for ((k, v) in chart[j]) {
                val x = (strength[0 to j] ?: 0.0) + (strength[j to k] ?: 0.0)
                if (k !in chart[0] || x > (strength[0 to k] ?: 0.0)) { chart[0][k] = before + v; strength[0 to k] = x }
            }
        }
        return chart[0][n]
    }

    private fun together(a: String, b: String): Double {
        var ab = numbers(two, "$a$SEP$b")?.get(0) ?: 0.0
        var ca = numbers(one, a)?.get(0) ?: 0.0
        var cb = numbers(one, b)?.get(0) ?: 0.0
        var all = total
        if (ab < 1 || ca < 1 || cb < 1) {
            ab++
            all += 2
            if (a == b) { ca += 2; cb = ca } else { ca++; cb++ }
        }
        return abs(ln(ab * all / (ca * cb)) / ln(2.0))
    }

    private companion object {
        const val SEP = "\u001E"

        /** Start of a text in the counts. */
        const val EDGE = "\u001F"
        const val TONES = "\u0E48\u0E49\u0E4A\u0E4B"
        const val SIGNS = "\u0E31\u0E34\u0E35\u0E36\u0E37\u0E38\u0E39\u0E47\u0E48\u0E49\u0E4A\u0E4B\u0E4C\u0E4D\u0E3A"
        const val MIDDLE = "กจดตฎฏบปอ"
        const val HIGH = "ขฃฉฐถผฝสศษห"
        val NO_CLUSTER = "ผร ดล ตล ทล ดว ตว ทว บว ปว พว ฟว ผว สล สว รร ศล ศว".split(' ').toSet()
        val BARE = setOf("อย่า", "อยู่", "อย่าง", "อยาก")
        val ownH = Regex("หนุ$|หก|หท|หพ|หฤ|หโ")
        val quietR = Regex("[จซศส]ร")
        val shorter = listOf(Regex("xx[nmN][12]"), Regex("ee[nmN][12]"), Regex("@@[nmN][12]"))
        val given = Regex("([0-4])8")
        val double = Regex("[aeiouxOU@][aeiouxOU@]")
        val long = Regex("([aeiouUxO@])\\1")
        val breath = Regex("([ptkc])h")
        val again = Regex("(^|\\|)([?a-zENOU0-9~'@^]+?)[|~]ๆ")
        val SOUNDS = mapOf('O' to 'ɔ', 'x' to 'ɛ', '@' to 'ɤ', 'N' to 'ŋ', '?' to 'ʔ', 'U' to 'ɯ', '4' to '5', '3' to '4', '2' to '3', '1' to '2', '0' to '1')
        const val KNOWN = "abcdefghijklmnopqrstuvwyzɔɛɤŋʔɯːʰ12345-"
    }
}
