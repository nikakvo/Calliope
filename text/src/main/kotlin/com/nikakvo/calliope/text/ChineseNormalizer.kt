// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Ported from qora-voca-zh by ValueMoonLab, https://github.com/ValueMoonLab/qora-voca-zh
// (Apache License 2.0).
package com.nikakvo.calliope.text

import java.math.BigInteger
import java.text.Normalizer.Form
import java.util.regex.Matcher
import java.util.regex.Pattern
import java.text.Normalizer as Unicode

/** Chinese text as it is spoken: numbers, units, signs, Latin letters and kana in Chinese characters. */
internal class ChineseNormalizer(private val tables: Map<String, List<List<String>>>) {
    private fun map(name: String): Map<String, String> = tables.getValue(name).associate { it[0] to it[1] }

    private val emoji = map("emoji")
    private val marks = map("marks").mapKeys { it.key.single() }
    private val letters = map("letters").mapKeys { it.key.single() }
    private val units = map("units")
    private val magnitudes = map("magnitudes").mapValues { BigInteger(it.value) }
    private val digitWords = tables.getValue("number_words").map { it[0] }
    private val rateUnits = tables.getValue("rate_units")[0][0]
    private val kanaPairs = map("kana_pairs")
    private val before = map("before")
    private val signs = map("signs")
    private val lastSigns = map("last_signs")

    private val pattern: Pattern = run {
        val n = "(?:(?<![0-9%])[+-])?(?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:\\.[0-9]+)?"
        val whole = "(?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)"
        val unit = units.keys.joinToString("|") { Pattern.quote(it) }
        val magnitude = magnitudes.keys.joinToString("|")
        val d = "(?<![0-9])"
        val e = "(?![0-9])"
        Pattern.compile(
            listOf(
                "(?<date>$d(?<dy>[0-9]{4})[-/.](?<dm>[0-9]{1,2})[-/.](?<dd>[0-9]{1,2})$e)",
                "(?<time>$d(?<th>[0-9]{1,2})[\\uFF1A:](?<tm>[0-9]{2})(?:[\\uFF1A:](?<ts>[0-9]{2}))?$e)",
                "$d(?<score>(?<scoreleft>[0-9]{1,3}):(?<scoreright>[0-9]{1,3})$e)",
                "$d(?<ipv4>(?<ip1>[0-9]{1,3})\\.(?<ip2>[0-9]{1,3})\\.(?<ip3>[0-9]{1,3})\\.(?<ip4>[0-9]{1,3}))(?![0-9.])",
                "(?<moneysymbol>(?<currency>[\\u00A5\\u0024\\u20AC\\u00A3])(?<mwhole>$whole)(?:\\.(?<mfrac>[0-9]{1,2}))?(?![0-9.]))",
                "(?<moneysuffix>$d(?<swhole>$whole)\\.(?<sfrac>[0-9]{1,2})\\s*(?<sunit>元|块)$e)",
                "(?<math>$d(?<mathleft>$n)\\s*(?:(?<mathop>[+*\\u00D7\\u00F7])\\s*(?<mathright>$n)|-\\s*(?<mathminus>$n)(?=\\s*[=\\u2248]))" +
                    "(?:\\s*(?<mathrel>[=\\u2248])\\s*(?<mathresult>$n))?$e)",
                "(?<comparison>$d(?<cmpleft>$n)\\s*(?<cmpop>\\u2248|\\u2260|<=|\\u2264|>=|\\u2265|<|>)\\s*(?<cmpright>$n)$e)",
                "(?<power>$d(?<powbase>$n)\\s*\\^\\s*(?<powexp>$n)$e)",
                "(?<percent>(?<pnum>(?:(?<![0-9%])[+-])?[0-9]+(?:\\.[0-9]+)?)\\s*(?<psym>[%\\u2030]))",
                "(?<unit>$d(?<unum>$n)(?<uunit>$unit)(?![A-Za-z0-9]))",
                "(?<mobile>${d}1[3-9][0-9]{9}$e)",
                "(?<code>$d[0-9]{3,4}(?:-[0-9]{3,8}){1,3}$e)",
                "(?<magnitude>$d(?<magnum>$n)(?<magunit>$magnitude))",
                "(?<roman>(?<![A-Za-z])[IVXLCDM]{2,}(?=[期型级代世类]))",
                "(?<leadingzero>(?<![0-9.])0[0-9]+(?![0-9.]))",
                "(?<fraction>(?<fracnum>[0-9]+(?:\\.[0-9]+)?)\\s*/\\s*(?<fracden>[0-9]+(?:\\.[0-9]+)?))",
                "(?<hashafter>#(?<hashafternum>[0-9]+))",
                "(?<hashbefore>(?<hashbeforenum>[0-9]+)#)",
                "(?<plusminus>\\u00B1)(?=[0-9])",
                "(?<degree>(?<=[0-9])\\u00B0(?![CF]))",
                "(?<plusplus>(?<ppletter>[A-Za-z])\\+\\+)",
                "(?<amp>&)",
                "(?<range>$d(?<first>$n)\\s*[-~\\uFF5E]\\s*(?<second>$n)$e)",
                "(?<number>$d$n)",
            ).joinToString("|"),
        )
    }

    /** Only Chinese characters, spaces and the marks of the voice. */
    fun normalize(text: String): String {
        var s = marksOf(spoken(pictures(text)))
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s.codePointAt(i)
            val n = Character.charCount(c)
            val one = s.substring(i, i + n)
            out.append(if (one in TinyChinese.MARKS || TinyChinese.isHan(c)) one else " ")
            i += n
        }
        s = out.toString()
        return s.trim()
    }

    /** Some emoji have a word, the others and all invisible characters go. */
    private fun pictures(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text.codePointAt(i)
            val n = Character.charCount(c)
            val one = text.substring(i, i + n)
            i += n
            val word = emoji[one]
            if (word != null) {
                out.append(word)
                if (i < text.length && text[i] == '\uFE0F') i++
            } else if (!(c in 0x200B..0x200F || c in 0xFE00..0xFE0F || c == 0xFEFF || c == 0x2028 || c == 0x2029 || c == 0x20E3 ||
                    c < 0x20 && one !in "\t\n\r" || c in 0x7F..0x9F || c in 0x1F000..0x1FAFF || c in 0x2600..0x27BF || c in 0x2B00..0x2BFF)
            ) out.append(one)
        }
        return out.toString()
    }

    private fun spoken(text: String): String {
        var s = Unicode.normalize(text, Form.NFC)
        s = KANA_PAIR.replace(s) { kanaPairs[it.value] ?: it.value }
        s = translate(s, before)
        // These marks keep their wide form: the narrow ones mean something inside numbers
        s = String(CharArray(s.length) { i -> KEPT.indexOf(s[i]).let { if (it < 0) s[i] else HOLD + it } })
        s = Unicode.normalize(s, Form.NFKC)
        s = String(CharArray(s.length) { i -> if (s[i] in HOLD until HOLD + KEPT.length) KEPT[s[i] - HOLD] else s[i] }).replace('\u00B7', ' ')
        // Names like "Lovćen" without the marks on their letters
        s = String(CharArray(s.length) { i -> if (s[i] in '\u00C0'..'\u024F' || s[i] in '\u1E00'..'\u1EFF') Unicode.normalize(s[i].toString(), Form.NFD)[0] else s[i] })
        s = LATIN_DOT.replace(s, "点")
        s = replaceAll(s)
        val slashed = s
        s = HAN_SLASH.replace(s) { m -> if (slashed[m.range.first - 1] in rateUnits || slashed[m.range.last + 1] in rateUnits) "每" else "斜线" }
        s = HAN_DASH.replace(s, "到")
        s = translate(s, signs)
        s = LATIN_DASH.replace(s, "到")
        s = String(StringBuilder().also { b -> for (c in s) b.append(if (c in 'a'..'z' || c in 'A'..'Z') letters.getValue(c.uppercaseChar()) else c.toString()) })
        s = NUMBER_DOT.replace(s, "点")
        return translate(s, lastSigns).trim()
    }

    private fun marksOf(text: String): String {
        val s = Unicode.normalize(text, Form.NFKC)
        val out = StringBuilder(s.length)
        var doubleOpen = true
        var singleOpen = true
        for ((i, c) in s.withIndex()) when (c) {
            '"' -> { out.append(if (doubleOpen) '“' else '”'); doubleOpen = !doubleOpen }
            '\'' -> if (ascii(s.getOrNull(i - 1)) && ascii(s.getOrNull(i + 1))) out.append('”') else {
                out.append(if (singleOpen) '“' else '”')
                singleOpen = !singleOpen
            }
            else -> out.append(marks[c] ?: c)
        }
        return SPACES.replace(DOTS.replace(out.toString().replace('〇', '零'), "…"), " ").trim()
    }

    private fun ascii(c: Char?) = c != null && (c in '0'..'9' || c in 'a'..'z' || c in 'A'..'Z')

    private fun translate(s: String, table: Map<String, String>): String {
        val out = StringBuilder(s.length)
        for (c in s) out.append(table[c.toString()] ?: c)
        return out.toString()
    }

    // ---- numbers ----

    private fun replaceAll(s: String): String {
        val m = pattern.matcher(s)
        val out = StringBuilder(s.length)
        // Asked only where a match can begin: a search through all of a long sentence takes too long on a phone
        m.useTransparentBounds(true).useAnchoringBounds(false)
        var at = 0
        while (at < s.length) {
            val c = s[at]
            if ((c in '0'..'9' || c in 'A'..'Z' || c in 'a'..'z' || c in SIGNS) && m.region(at, s.length).lookingAt()) {
                out.append(words(m, s))
                at = m.end()
            } else {
                out.append(c)
                at++
            }
        }
        return out.toString()
    }

    private fun words(m: Matcher, s: String): String {
        fun g(name: String): String? = m.group(name)
        fun n(name: String) = cardinal(m.group(name)!!)
        return when {
            g("date") != null -> {
                val month = g("dm")!!.toInt()
                val day = g("dd")!!.toInt()
                if (month !in 1..12 || day !in 1..31) m.group() else "${digits(g("dy")!!)}年${whole("$month")}月${whole("$day")}日"
            }
            g("time") != null -> time(g("th")!!.toInt(), g("tm")!!.toInt(), g("ts")?.toInt()) ?: m.group()
            g("score") != null -> n("scoreleft") + "比" + n("scoreright")
            g("ipv4") != null -> (1..4).joinToString("点") { whole(g("ip$it")!!) }
            g("moneysymbol") != null -> money(g("mwhole")!!, g("mfrac"), CURRENCIES.getValue(g("currency")!!))
            g("moneysuffix") != null -> money(g("swhole")!!, g("sfrac"), g("sunit")!!)
            g("math") != null -> {
                val op = when (g("mathop")) { "+" -> "加"; null -> "减"; "÷" -> "除以"; else -> "乘" }
                n("mathleft") + op + cardinal(g("mathright") ?: g("mathminus")!!) +
                    (g("mathrel")?.let { (if (it == "=") "等于" else "约等于") + n("mathresult") } ?: "")
            }
            g("comparison") != null -> n("cmpleft") + COMPARISONS.getValue(g("cmpop")!!) + n("cmpright")
            g("power") != null -> n("powbase") + "的" + n("powexp") + "次方"
            g("percent") != null -> {
                val (sign, x) = signed(g("pnum")!!)
                sign + (if (g("psym") == "%") "百分之" else "千分之") + cardinal(x)
            }
            g("unit") != null -> n("unum") + units.getValue(g("uunit")!!)
            g("mobile") != null -> digits(g("mobile")!!)
            g("code") != null -> digits(g("code")!!.replace("-", ""))
            g("magnitude") != null -> magnitude(g("magnum")!!, g("magunit")!!)
            g("roman") != null -> roman(g("roman")!!)
            g("leadingzero") != null -> digits(g("leadingzero")!!)
            g("fraction") != null -> n("fracden") + "分之" + n("fracnum")
            g("hashafter") != null -> n("hashafternum") + "号"
            g("hashbefore") != null -> n("hashbeforenum") + "号"
            g("plusminus") != null -> "正负"
            g("degree") != null -> "度"
            g("plusplus") != null -> letters.getValue(g("ppletter")!![0].uppercaseChar()) + "加加"
            g("amp") != null -> "和"
            g("range") != null -> n("first") + "到" + n("second")
            else -> number(m.group(), s, m.start(), m.end())
        }
    }

    private fun digits(s: String) = String(CharArray(s.length) { DIGITS[s[it] - '0'] })

    private fun signed(raw: String) = when (raw[0]) { '-' -> "负" to raw.substring(1); '+' -> "正" to raw.substring(1); else -> "" to raw }

    private fun cardinal(raw: String): String {
        val (sign, s) = signed(raw)
        val x = s.replace(",", "")
        return sign + if ('.' in x) whole(x.substringBefore('.')) + "点" + digits(x.substringAfter('.')) else whole(x)
    }

    /** 1..9999 without the name of its group. */
    private fun group(n: Int, first: Boolean): String {
        val out = StringBuilder()
        var zero = false
        for ((value, unit) in PLACES) {
            val d = n / value % 10
            if (d == 0) { if (out.isNotEmpty()) zero = true; continue }
            if (zero) out.append('零')
            zero = false
            if (first && out.isEmpty() && value == 10 && d == 1) out.append("十") else out.append(DIGITS[d]).append(unit)
        }
        return out.toString()
    }

    /** Twelve digits at most, a longer number digit by digit. */
    private fun whole(s: String): String {
        val x = s.trimStart('0')
        if (x.length > 12) return digits(s)
        if (x.isEmpty()) return if (s.isEmpty()) "" else "零"
        var v = x.toLong()
        val groups = ArrayList<Int>()
        while (v > 0) { groups += (v % 10000).toInt(); v /= 10000 }
        val out = StringBuilder()
        var zero = false
        for (i in groups.indices.reversed()) {
            val n = groups[i]
            if (n == 0) { if (out.isNotEmpty()) zero = true; continue }
            if (out.isNotEmpty() && (zero || n < 1000)) out.append('零')
            out.append(group(n, out.isEmpty())).append(GROUPS[i])
            zero = false
        }
        return out.toString()
    }

    private fun money(wholePart: String, fraction: String?, unit: String): String {
        val w = wholePart.replace(",", "")
        if (fraction == null) return whole(w) + unit
        val first = fraction[0] - '0'
        val second = if (fraction.length > 1) fraction[1] - '0' else 0
        val none = w.all { it == '0' }
        return (if (none && (first != 0 || second != 0)) "" else whole(w) + unit) + (if (first != 0) "${DIGITS[first]}角" else "") +
            if (second != 0) (if (first == 0 && !none) "零" else "") + "${DIGITS[second]}分" else ""
    }

    private fun time(h: Int, m: Int, s: Int?): String? {
        if (h > 23 || m > 59 || s != null && s > 59) return null
        return whole("$h") + "点" + (if (m == 0) "" else (if (m < 10) "零" else "") + whole("$m") + "分") + if (s == null) "" else whole("$s") + "秒"
    }

    private fun number(raw: String, text: String, start: Int, end: Int): String {
        val (sign, s) = signed(raw)
        val x = s.replace(",", "")
        val single = x.length > 1 && x[0] == '0' || x.length == 4 && text.getOrNull(end) == '年' || x.length == 8 || x.length > 12 ||
            text.substring(maxOf(0, start - 6), start).let { w -> digitWords.any { it in w } }
        return if ('.' !in x && single) sign + digits(x) else sign + cardinal(x)
    }

    private fun magnitude(raw: String, unit: String): String {
        val (sign, s) = signed(raw)
        val x = s.replace(",", "")
        val w = x.substringBefore('.')
        val f = x.substringAfter('.', "")
        if (w.length + f.length > 30) return sign + digits(w) + (if (f.isEmpty()) "" else "点" + digits(f)) + unit
        val (q, r) = (BigInteger(w + f) * magnitudes.getValue(unit)).divideAndRemainder(BigInteger.TEN.pow(f.length))
        return sign + whole(q.toString()) + if (r.signum() == 0) "" else "点" + digits(r.toString().padStart(f.length, '0').trimEnd('0'))
    }

    private fun roman(s: String): String {
        if (!ROMAN.matches(s)) return s
        var total = 0
        var last = 0
        for (c in s.reversed()) {
            val v = ROMAN_VALUES.getValue(c)
            if (v < last) total -= v else { total += v; last = v }
        }
        return whole("$total")
    }

    private companion object {
        const val DIGITS = "零一二三四五六七八九"
        const val KEPT = "，？！；：…（）"
        const val SIGNS = "+-\u00A5\u0024\u20AC\u00A3#\u00B1\u00B0&"
        const val HOLD = '\uE000'
        val GROUPS = listOf("", "万", "亿")
        val PLACES = listOf(1000 to "千", 100 to "百", 10 to "十", 1 to "")
        val CURRENCIES = mapOf("\u00A5" to "元", "\u0024" to "美元", "\u20AC" to "欧元", "\u00A3" to "英镑")
        val COMPARISONS = mapOf(
            "≈" to "约等于", "≠" to "不等于", "<=" to "小于等于", "≤" to "小于等于", ">=" to "大于等于", "≥" to "大于等于", "<" to "小于", ">" to "大于",
        )
        val ROMAN = Regex("M{0,4}(CM|CD|D?C{0,3})(XC|XL|L?X{0,3})(IX|IV|V?I{0,3})")
        val ROMAN_VALUES = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000)
        val KANA_PAIR = Regex("[\u3041-\u30FF][ゃゅょャュョ]")
        val LATIN_DOT = Regex("(?<=[A-Za-z])\\.(?=[A-Za-z0-9])|(?<=[A-Za-z0-9])\\.(?=[A-Za-z])")
        val LATIN_DASH = Regex("(?<=[A-Za-z])-(?=[A-Za-z])")
        val NUMBER_DOT = Regex("(?<=[A-Za-z0-9零一二三四五六七八九十百千万亿])\\.(?=[A-Za-z0-9零一二三四五六七八九十百千万亿])")
        val HAN_SLASH = Regex("(?<=[\\u4E00-\\u9FFF])/(?=[\\u4E00-\\u9FFF])")
        val HAN_DASH = Regex("(?<=[\\u4E00-\\u9FFF])[-~\\uFF5E](?=[\\u4E00-\\u9FFF])")
        val DOTS = Regex("\\.{3,}|。{3,}")
        val SPACES = Regex("\\s+")
    }
}
