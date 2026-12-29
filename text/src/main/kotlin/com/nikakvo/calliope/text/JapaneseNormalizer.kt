// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Japanese text normalizer of the TinyVoca voice, ported from normalize.js of Pocket Voices by datmt
// (https://huggingface.co/datmt24/pocket-voices, Apache License 2.0). Literal port: the parity test
// compares it line by line with the original, so the order of the rules matters.
package com.nikakvo.calliope.text

import java.math.BigInteger
import com.nikakvo.calliope.text.JapaneseTables as T

/** Numbers, dates, times, money, units, Latin words and readings in brackets, in kana. */
internal object JapaneseNormalizer {
    private const val MAX_INPUT = 100_000

    private fun list(s: String) = s.split(' ')
    private val DIGITS_DEC = list("れい いち に さん よん ご ろく なな はち きゅう")
    private val DIGITS_ID = list("ゼロ いち に さん よん ご ろく なな はち きゅう")
    private val HUNDREDS = listOf("") + list("ひゃく にひゃく さんびゃく よんひゃく ごひゃく ろっぴゃく ななひゃく はっぴゃく きゅうひゃく")
    private val THOUSANDS = listOf("") + list("せん にせん さんぜん よんせん ごせん ろくせん ななせん はっせん きゅうせん")
    private val SCALES = listOf("", "まん", "おく", "ちょう", "けい")
    private val SCALE_KANJI = mapOf("万" to "まん", "億" to "おく", "兆" to "ちょう", "京" to "けい")
    private val MONTHS = listOf("") + list("いちがつ にがつ さんがつ しがつ ごがつ ろくがつ しちがつ はちがつ くがつ じゅうがつ じゅういちがつ じゅうにがつ")
    private val DAYS_SPECIAL = mapOf(
        2 to "ふつか", 3 to "みっか", 4 to "よっか", 5 to "いつか", 6 to "むいか", 7 to "なのか", 8 to "ようか", 9 to "ここのか", 10 to "とおか",
        14 to "じゅうよっか", 20 to "はつか", 24 to "にじゅうよっか",
    )
    private val TSU_READINGS = listOf("") + list("ひとつ ふたつ みっつ よっつ いつつ むっつ ななつ やっつ ここのつ とお")

    private fun chars(from: String, to: String): Map<Char, Char> = from.indices.associate { from[it] to to[it] }
    private val B_MAP = chars("はひふへほ", "ばびぶべぼ")
    private val P_MAP = chars("はひふへほ", "ぱぴぷぺぽ")
    private val G_MAP = chars("かきくけこ", "がぎぐげご")
    private val Z_MAP = chars("さしすせそ", "ざじずぜぞ")
    private val HW_KANA_BASE = chars(
        "｡｢｣､･ｦｧｨｩｪｫｬｭｮｯｰｱｲｳｴｵｶｷｸｹｺｻｼｽｾｿﾀﾁﾂﾃﾄﾅﾆﾇﾈﾉﾊﾋﾌﾍﾎﾏﾐﾑﾒﾓﾔﾕﾖﾗﾘﾙﾚﾛﾜﾝ",
        "。「」、・ヲァィゥェォャュョッーアイウエオカキクケコサシスセソタチツテトナニヌネノハヒフヘホマミムメモヤユヨラリルレロワン",
    )
    private val HW_DAKUTEN = chars("ｳｶｷｸｹｺｻｼｽｾｿﾀﾁﾂﾃﾄﾊﾋﾌﾍﾎ", "ヴガギグゲゴザジズゼゾダヂヅデドバビブベボ")
    private val HW_HANDAKUTEN = chars("ﾊﾋﾌﾍﾎ", "パピプペポ")
    private val DAKUTEN_MAP = chars(
        "うかきくけこさしすせそたちつてとはひふへほウカキクケコサシスセソタチツテトハヒフヘホ",
        "ゔがぎぐげござじずぜぞだぢづでどばびぶべぼヴガギグゲゴザジズゼゾダヂヅデドバビブベボ",
    )
    private val HANDAKUTEN_MAP = chars("はひふへほハヒフヘホ", "ぱぴぷぺぽパピプペポ")

    private val UNICODE_ROMAN = HashMap<Char, String>().apply {
        val names = list("I II III IV V VI VII VIII IX X XI XII L C D M")
        for (i in names.indices) { put('\u2160' + i, names[i]); put('\u2170' + i, names[i]) }
    }
    private val DAIJI_MAP = chars("壱壹弐貳参參肆伍陸漆捌玖拾佰阡仟萬〇一二三四五六七八九零", "1122334567" + "89十百千千万01234567890")

    private const val INLINE_SPACES = " \t\u000B\u000C\u0085\u00A0\u1680\u2000\u2001\u2002\u2003\u2004\u2005\u2006\u2007\u2008\u2009\u200A\u202F\u205F\u3000\uFEFF"
    private const val LINE_BREAKS = "\n\r\u2028\u2029"
    private val CHAR_MAP = HashMap<Char, String>().apply {
        val fold = "a=àáâãäåāăą c=çćĉċč d=ďđ e=èéêëēĕėęě g=ĝğġģ h=ĥħ i=ìíîïĩīĭį j=ĵ k=ķ l=ĺļľŀł n=ñńņň o=òóôõöøōŏő r=ŕŗř s=śŝşš t=ţťŧ u=ùúûüũūŭůűų w=ŵ y=ýÿŷ z=źżž"
        for (e in fold.split(' ')) for (ch in e.substring(2)) {
            put(ch, e.substring(0, 1))
            put(ch.uppercaseChar(), e.substring(0, 1).uppercase())
        }
        val more = "ß=ss æ=ae Æ=AE œ=oe Œ=OE ð=d Ð=D þ=th Þ=Th ，=, ．=. ；=; ：=: ％=% ＋=+ －=- −=- ﹣=- ‐=- ‑=- ～=〜 ~=〜 ／=/ ⁄=/ （=( ）=) ［=[ ］=] ｛={ ｝=} " +
            "＄=$ ￥=¥ ￡=£ ￦=₩ ＆=& ＠=@ ＃=# ＝== " +
            "℃=°C ℉=°F ㎢=km² ㎡=m² ㎠=cm² ㎟=mm² ㎥=m³ ㎤=cm³ ㎜=mm ㎝=cm ㎞=km ㎏=kg ㎎=mg ㎖=mL ℓ=L ㎐=Hz ㎑=kHz ㎒=MHz ㎓=GHz ㎘=kL ㎍=μg ㎛=μm ㎚=nm ㎳=ms " +
            "㎉=kcal ㏈=dB ㍱=hPa ㏊=ha"
        for (p in more.split(' ')) put(p[0], p.substring(2))
        for (p in "½=1/2 ⅓=1/3 ⅔=2/3 ¼=1/4 ¾=3/4 ⅕=1/5 ⅖=2/5 ⅗=3/5 ⅘=4/5 ⅙=1/6 ⅚=5/6 ⅛=1/8 ⅜=3/8 ⅝=5/8 ⅞=7/8".split(' ')) put(p[0], " " + p.substring(2))
        for (ch in INLINE_SPACES) put(ch, " ")
        for (ch in LINE_BREAKS) put(ch, "\n")
        for (i in 0 until 10) put('\uFF10' + i, i.toString())
        for (i in 0 until 26) { put('\uFF21' + i, ('A' + i).toString()); put('\uFF41' + i, ('a' + i).toString()) }
    }

    private fun asciiLower(s: String) = String(CharArray(s.length) { val c = s[it]; if (c in 'A'..'Z') c + 32 else c })
    private fun isKana(c: Char) = c in '\u3041'..'\u3096' || c in '\u30A1'..'\u30F6'
    private fun isDigit(c: Char) = c in '0'..'9'

    private fun preprocessChars(raw: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            when {
                ch.isSurrogate() -> {}
                ch in '\uFF61'..'\uFF9F' -> {
                    val next = raw.getOrNull(i + 1)
                    val voiced = if (next == 'ﾞ') HW_DAKUTEN[ch] else if (next == 'ﾟ') HW_HANDAKUTEN[ch] else null
                    if (voiced != null) { out.append(voiced); i++ } else HW_KANA_BASE[ch]?.let(out::append)
                }
                ch == '\u3099' || ch == '\u309A' ->
                    out.lastOrNull()?.let { (if (ch == '\u3099') DAKUTEN_MAP else HANDAKUTEN_MAP)[it] }?.let { out.setCharAt(out.lastIndex, it) }
                ch == 'ゝ' || ch == 'ヽ' -> out.lastOrNull()?.takeIf(::isKana)?.let(out::append)
                ch == 'ゞ' || ch == 'ヾ' -> out.lastOrNull()?.let { p -> DAKUTEN_MAP[p] ?: p.takeIf(::isKana) }?.let(out::append)
                else -> out.append(ch)
            }
            i++
        }
        return out.toString()
    }

    /** "A-5": the hyphen after a letter or digit is no minus. */
    private fun unhyphened(whole: String, start: Int, num: String) =
        if (num.startsWith("-") && start > 0 && whole[start - 1].let { isDigit(it) || it in 'A'..'Z' || it in 'a'..'z' }) num.substring(1) else num

    private fun idDigits(raw: String) = raw.filter(::isDigit).map { DIGITS_ID[it - '0'] }.joinToString("")
    private fun decDigits(raw: String) = raw.filter(::isDigit).map { DIGITS_DEC[it - '0'] }.joinToString("")

    private fun underMyriad(v: Int, scaleHead: Boolean): String {
        val th = v / 1000
        val hu = v / 100 % 10
        val te = v / 10 % 10
        val on = v % 10
        val sb = StringBuilder()
        if (th != 0) sb.append(if (th == 1 && scaleHead && v == 1000) "いっせん" else THOUSANDS[th])
        if (hu != 0) sb.append(HUNDREDS[hu])
        if (te != 0) sb.append(if (te == 1) "じゅう" else DIGITS_DEC[te] + "じゅう")
        if (on != 0) sb.append(DIGITS_DEC[on])
        return sb.toString()
    }

    private fun attachScale(v: Int, scale: String): String {
        if (scale.isEmpty()) return underMyriad(v, false)
        val head = underMyriad(v, true)
        val tenth = v % 10 == 0 && v / 10 % 10 != 0 && head.endsWith("じゅう")
        if (scale == "ちょう") {
            if (v % 10 == 1 && head.endsWith("いち") || v % 10 == 8 && head.endsWith("はち")) return head.dropLast(1) + "っちょう"
            if (tenth) return head.dropLast(2) + "ゅっちょう"
        } else if (scale == "けい") {
            if (v % 10 == 1 && head.endsWith("いち") || v % 10 == 6 && head.endsWith("ろく") || v % 10 == 8 && head.endsWith("はち")) return head.dropLast(1) + "っけい"
            if (tenth) return head.dropLast(2) + "ゅっけい"
            if (v % 100 == 0 && v / 100 % 10 != 0 && head.endsWith("く")) return head.dropLast(1) + "っけい"
        }
        return head + scale
    }

    private fun bare(raw: String) = raw.trimStart('0')

    private fun cardinal(raw: String): String {
        val s = bare(raw)
        if (s.isEmpty()) return "ゼロ"
        if (s.length > 4 * SCALES.size) return idDigits(s)
        val groups = ArrayList<String>()
        var n = s.length
        var idx = 0
        while (n > 0) {
            val start = maxOf(0, n - 4)
            val g = s.substring(start, n).toInt()
            if (g != 0) groups += attachScale(g, SCALES[idx])
            n = start
            idx++
        }
        return groups.reversed().joinToString("")
    }

    /** The sign in words and the number without it. */
    private fun signed(raw: String): Pair<String, String> = when {
        raw.startsWith("+") -> "プラス" to raw.substring(1)
        raw.startsWith("-") -> "マイナス" to raw.substring(1)
        else -> "" to raw
    }

    private fun decimal(signedRaw: String, zero: String = "ゼロ"): String {
        val (sign, raw) = signed(signedRaw)
        val dot = raw.indexOf('.')
        if (dot != -1) {
            val whole = bare(raw.substring(0, dot))
            return sign + (if (whole.isEmpty()) "れい" else counterInt(whole, "てん", "T_GEM").dropLast(2)) + "てん" + decDigits(raw.substring(dot + 1))
        }
        val s = bare(raw)
        return sign + if (s.isEmpty()) zero else cardinal(s)
    }

    private fun first(reading: String, map: Map<Char, Char>) = (map[reading[0]] ?: reading[0]) + reading.substring(1)

    private fun counterInt(raw: String, reading: String, kind: String): String {
        val s = bare(raw)
        if (s.isEmpty()) return (if (kind == "JI" || reading == "ど" || reading == "どシー" || reading == "どエフ") "れい" else "ゼロ") + reading
        if (s.length > 4 * SCALES.size) return idDigits(s) + reading
        val small = if (s.length <= 4) s.toInt() else -1
        var cls = kind
        when (cls) {
            "TSU" -> return if (small in 1..10) TSU_READINGS[small] else cardinal(s) + "つ"
            "DAY_CAL", "DAY_DUR" -> {
                val suffix = if (reading.startsWith("にち")) reading.substring(2) else ""
                if (small == 1) return if (cls == "DAY_CAL") "ついたち$suffix" else "いち$reading"
                DAYS_SPECIAL[small]?.let { return it + suffix }
                if (cls == "DAY_CAL" && small == 19) return "じゅうくにち$suffix"
                if (cls == "DAY_CAL" && small == 29) return "にじゅうくにち$suffix"
                return cardinal(s) + reading
            }
            "NIN" -> {
                val suffix = if (reading.startsWith("にん")) reading.substring(2) else ""
                if (small == 1) return "ひとり$suffix"
                if (small == 2) return "ふたり$suffix"
                cls = "N4"
            }
            "SAI" -> { if (small == 20) return "はたち"; cls = "S_GEM" }
            "WAGO2" -> return (if (small == 1) "ひと" else if (small == 2) "ふた" else cardinal(s)) + reading
            "HAKO" -> {
                if (small == 1) return "ひとはこ"
                if (small == 2) return "ふたはこ"
                cls = "H_B"
            }
        }
        val base = cardinal(s)
        val tail = s.takeLast(4).toInt()
        val d1 = tail % 10
        val d2 = tail / 10 % 10
        val d3 = tail / 100 % 10
        if (cls == "WA") return when {
            tail == 0 -> base + "わ"
            d1 == 3 -> base + "ば"
            d1 == 6 && base.endsWith("ろく") -> base.dropLast(1) + "っぱ"
            d1 == 0 && d2 != 0 && base.endsWith("じゅう") -> base.dropLast(2) + "ゅっぱ"
            d1 == 0 && d2 == 0 && d3 != 0 && base.endsWith("く") -> base.dropLast(1) + "っぱ"
            d1 == 0 && d2 == 0 && d3 == 0 -> base + "ば"
            else -> base + "わ"
        }
        if (tail == 0) return base + reading
        when (cls) {
            "JI", "JIKAN", "N4", "YEN" -> return when {
                d1 == 4 && base.endsWith("よん") -> base.dropLast(1)
                cls == "JI" && d1 == 7 && base.endsWith("なな") -> base.dropLast(2) + "しち"
                (cls == "JI" || cls == "JIKAN") && d1 == 9 && base.endsWith("きゅう") -> base.dropLast(3) + "く"
                else -> base
            } + reading
            "PLAIN" -> return base + reading
        }
        val isH = cls == "H_B" || cls == "H_P" || cls == "H_P4"
        val isK = cls == "K_G" || cls == "K_GEM"
        val p = if (isH) first(reading, P_MAP) else reading
        /** After 3 and after thousands. */
        fun voiced() = when (cls) {
            "H_B" -> first(reading, B_MAP)
            "H_P", "H_P4" -> p
            "K_G" -> first(reading, G_MAP)
            "S_Z" -> first(reading, Z_MAP)
            else -> reading
        }
        if (d1 != 0) return when {
            d1 == 1 && base.endsWith("いち") || d1 == 6 && (isH || isK) && base.endsWith("ろく") || d1 == 8 && base.endsWith("はち") -> base.dropLast(1) + "っ" + p
            d1 == 3 -> base + voiced()
            d1 == 4 && cls == "H_P4" -> base + p
            else -> base + reading
        }
        if (d2 != 0) return if (base.endsWith("じゅう")) base.dropLast(2) + "ゅっ" + p else base + reading
        if (d3 != 0) return if ((isH || isK) && base.endsWith("く")) base.dropLast(1) + "っ" + p else base + reading
        return base + voiced()
    }

    private fun counter(signedRaw: String, counter: String): String {
        val (sign, raw) = signed(signedRaw)
        val (reading, cls) = T.counters.getValue(counter)
        return sign + if ('.' in raw) decimal(raw) + reading else counterInt(raw, reading, cls)
    }

    private fun scaled(signedRaw: String, scale: String, counter: String = ""): String {
        val (sign, raw) = signed(signedRaw)
        val word = SCALE_KANJI.getValue(scale)
        val s = bare(raw)
        val head = when {
            '.' in raw -> decimal(raw) + word
            s.isEmpty() -> "ゼロ$word"
            s.length <= 4 -> attachScale(s.toInt(), word)
            else -> cardinal(s) + word
        }
        return sign + head + if (counter.isEmpty()) "" else T.counters.getValue(counter).first
    }

    private fun withUnit(raw: String, unit: String): String =
        if (unit == "min") counter(raw, "分") else decimal(raw, if (unit[0] == '°') "れい" else "ゼロ") + T.units.getValue(unit)

    private val ROMAN_VALID = Regex("m{0,3}(?:cm|cd|d?c{0,3})(?:xc|xl|l?x{0,3})(?:ix|iv|v?i{0,3})")
    private val ROMAN_VALUES = mapOf('i' to 1, 'v' to 5, 'x' to 10, 'l' to 50, 'c' to 100, 'd' to 500, 'm' to 1000)

    private fun roman(raw: String): Int {
        val s = asciiLower(raw.map { UNICODE_ROMAN[it] ?: it.toString() }.joinToString(""))
        if (s.isEmpty() || !ROMAN_VALID.matches(s)) return 0
        var total = 0
        var largest = 0
        for (c in s.reversed()) {
            val v = ROMAN_VALUES.getValue(c)
            if (v < largest) total -= v else { total += v; largest = v }
        }
        return total
    }

    private fun spell(letters: String) = letters.mapNotNull { T.letterNames[it.toString()] }.joinToString("")
    private fun latin(word: String): String = asciiLower(word).let { T.latinLexicalized[it] ?: spell(it) }

    private fun validDate(year: Int, month: Int, day: Int): Boolean {
        if (month !in 1..12) return false
        val leap = year == 0 || year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)
        return day in 1..intArrayOf(31, if (leap) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)[month - 1]
    }

    private fun month(raw: String) = raw.toInt().let { if (it in 1..12) MONTHS[it] else cardinal(it.toString()) + "がつ" }
    private fun day(raw: String) = counterInt(raw, "にち", "DAY_CAL")
    private fun half(word: String) = when (word) { "午前" -> "ごぜん"; "午後" -> "ごご"; else -> "" }

    private fun clock(h: String, m: String = "", s: String = "", ampm: String = ""): String {
        val prefix = when (asciiLower(ampm.replace(".", ""))) { "am", "午前" -> "ごぜん"; "pm", "午後" -> "ごご"; else -> "" }
        var out = prefix + counterInt(h, "じ", "JI")
        if (m.isNotEmpty() && (m.toInt() != 0 || s.isNotEmpty())) out += counterInt(m, "ふん", "H_P4")
        if (s.isNotEmpty()) out += counterInt(s, "びょう", "PLAIN")
        return out
    }

    private fun money(symbol: String, signedRaw: String, scale: String): String {
        val (major, minor) = T.currencies.getValue(symbol)
        val (sign, num) = signed(signedRaw)
        if (scale.isNotEmpty()) return sign + scaled(num, scale) + major
        val dot = num.indexOf('.')
        if (dot != -1) {
            val frac = num.substring(dot + 1)
            if (minor.isEmpty() || frac.length !in 1..2) return sign + decimal(num) + major
            val whole = bare(num.substring(0, dot))
            val cents = frac.padEnd(2, '0').toInt()
            var out = ""
            if (whole.isNotEmpty()) out += if (major == "えん") counterInt(whole, major, "YEN") else cardinal(whole) + major
            if (cents != 0) out += cardinal(cents.toString()) + minor
            return sign + out.ifEmpty { "ゼロ$major" }
        }
        return sign + if (major == "えん") counterInt(num, "えん", "YEN") else cardinal(num) + major
    }

    private fun fraction(numRaw: String, den: String, wholeRaw: String = ""): String {
        val (sign, body) = signed(wholeRaw.ifEmpty { numRaw })
        val n = if (wholeRaw.isEmpty()) body else numRaw
        if (bare(den).isEmpty()) return sign + cardinal(n) + "スラッシュゼロ"
        return sign + (if (wholeRaw.isEmpty()) "" else cardinal(body) + "と") + cardinal(den) + "ぶんの" + cardinal(n)
    }

    /** Numbers in the characters of contracts, "弐拾参" -> 23. */
    private fun daiji(seq: String): String {
        var total = BigInteger.ZERO
        var section = BigInteger.ZERO
        var num = BigInteger.ZERO
        fun orOne(b: BigInteger) = if (b.signum() == 0) BigInteger.ONE else b
        for (c in seq) {
            val ch = DAIJI_MAP[c] ?: c
            when (ch) {
                in '0'..'9' -> num = num * BigInteger.TEN + BigInteger.valueOf((ch - '0').toLong())
                '十', '百', '千' -> {
                    section += orOne(num) * BigInteger.valueOf(if (ch == '十') 10L else if (ch == '百') 100L else 1000L)
                    num = BigInteger.ZERO
                }
                '万', '億', '兆' -> {
                    total += orOne(section + num) * BigInteger.valueOf(if (ch == '万') 10_000L else if (ch == '億') 100_000_000L else 1_000_000_000_000L)
                    section = BigInteger.ZERO
                    num = BigInteger.ZERO
                }
            }
        }
        return (total + section + num).toString()
    }

    private val WEB_SYM = mapOf(
        "." to "ドット", "@" to "アット", "/" to "スラッシュ", "-" to "ハイフン", "_" to "アンダースコア", "+" to "プラス", ":" to "コロン",
        "?" to "クエスチョン", "&" to "アンド", "=" to "イコール", "#" to "シャープ", "%" to "パーセント", "〜" to "チルダ",
    )
    private val WEB_PIECE = Regex("[A-Za-z]{1,64}|[0-9]{1,32}|[^A-Za-z0-9]")

    private fun web(raw: String) = WEB_PIECE.findAll(raw).joinToString("") {
        val piece = it.value
        when (piece[0]) {
            in '0'..'9' -> idDigits(piece)
            in 'A'..'Z', in 'a'..'z' -> asciiLower(piece).let { low -> if (low == "http" || low == "https" || low == "www") spell(low) else latin(piece) }
            else -> WEB_SYM[piece] ?: ""
        }
    }

    // ---- The patterns, as in the original ----

    private fun alternatives(keys: Collection<String>) =
        keys.sortedWith(compareByDescending<String> { it.length }.thenBy { it }).joinToString("|") { k -> k.map { if (it in ".*+?^\${}()|[]\\") "\\$it" else it.toString() }.joinToString("") }
    private fun re(p: String) = Regex(p)
    private fun rei(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    private const val KANJI = "㐀-䶿一-鿿々"
    private const val KANA = "ぁ-ゖァ-ヶー"
    private const val JA = "$KANA$KANJI"

    private val RUBY_TAG = rei("<ruby(?![A-Za-z0-9_])[^>]{0,120}>([\\s\\S]{0,400}?)</ruby>")
    private val RP_TAG = rei("<rp(?![A-Za-z0-9_])[^>]{0,60}>[\\s\\S]{0,80}?</rp>")
    private val RT_TAG = rei("<rt(?![A-Za-z0-9_])[^>]{0,60}>([\\s\\S]{0,160}?)</rt>")
    private val BLOCK_TAG = rei("</(?:p|div|h[1-6]|li|blockquote|section|article|tr)>|<br[ \\t\\n\\r\\f\\u000B]{0,8}/?>")
    private val ANY_TAG = re("</?[a-zA-Z][a-zA-Z0-9]{0,20}(?:[ \\t\\n\\r\\f\\u000B][^<>]{0,200})?>")
    private val AOZORA_NOTE = re("［＃[^］\\n]{0,120}］")
    private val AOZORA_RUBY_BAR = re("[｜|][^｜|\\n《》]{1,20}《([$KANA]{1,30})》")
    private val AOZORA_RUBY_KANJI = re("(?<![0-9０-９])[${KANJI}ヶヵ]{1,12}《([$KANA]{1,30})》")
    private val PAREN_RUBY_BAR = re("[｜|][^｜|\\n()（）]{1,20}[（(]([$KANA]{1,30})[）)]")
    private val PAREN_RUBY_NUM = re("(?<![0-9０-９])[0-9０-９]{1,2}[日月歳人個本冊回階番][（(]([$KANA]{1,15})[）)]")
    private val PAREN_RUBY_KANJI = re("(?<![0-9０-９])[${KANJI}ヶヵ]{1,12}[（(]([$KANA]{1,20})[）)]")
    private val CITATION = re("\\[[0-9,， \\-]{1,30}\\]")
    private val LATIN_GLOSS = re("(?<=[$JA]) ?[（(][A-Za-z][A-Za-z .,'\\-]{0,50}[）)]")

    private const val DAIJI = "壱壹弐貳参參肆伍陸漆捌玖拾佰阡仟萬"
    private const val DAIJI_SURE = "壱壹弐貳肆伍漆捌玖"
    private const val ANY_NUM = "一二三四五六七八九十百千万億兆壱壹弐貳参參肆伍陸漆捌玖拾佰阡仟萬"
    private val DAIJI_SEQ = re("(?:[$DAIJI]{2,20}|[$DAIJI_SURE][$ANY_NUM]{0,19})(?=[円万億兆萬千百十])|[壱壹弐貳参參肆伍陸漆捌玖][拾佰阡仟萬][$ANY_NUM]{0,18}")
    private val THOUSANDS_COMMA = re("(?<![0-9])[0-9]{1,3}(?:,[0-9]{3}){1,6}(?![0-9])")

    private const val NUM = "[0-9]{1,24}(?:\\.[0-9]{1,16})?"
    private const val SNUM = "[+-]?(?:[0-9]{1,24}(?:\\.[0-9]{1,16})?|(?<![0-9A-Za-z])\\.[0-9]{1,16})"
    private const val UNI_ROMAN = "Ⅰ-ⅫⅬⅭⅮⅯⅰ-ⅻⅼⅽⅾⅿ"
    private const val ROMAN = "[IVXLCDM$UNI_ROMAN]{1,15}"
    private val UNI_ROMAN_SEQ = re("[$UNI_ROMAN]{1,12}")

    private const val DOMAIN_PREFIX = "(?:[A-Za-z0-9](?:[A-Za-z0-9\\-]{0,61}[A-Za-z0-9])?\\.){1,8}"
    private const val DOMAIN_END = "(?![A-Za-z0-9_\\-])"
    private const val DOMAIN = "$DOMAIN_PREFIX[A-Za-z]{2,63}$DOMAIN_END"
    private const val BARE_DOMAIN = "$DOMAIN_PREFIX(?:com|org|net|edu|gov|io|jp|co\\.jp)$DOMAIN_END"
    private const val WEB_TAIL = "(?:[/?#][A-Za-z0-9_〜%./?&=+#:@\\-]{0,120}[A-Za-z0-9_〜%/#=+\\-]|/)?"
    private val WEB = rei("[A-Za-z0-9_+%\\-][A-Za-z0-9_.+%\\-]{0,63}@$DOMAIN|(?:https?://|www\\.)$DOMAIN$WEB_TAIL|https?://localhost(?![A-Za-z0-9_])$WEB_TAIL|$BARE_DOMAIN$WEB_TAIL")

    private val ISBN = re("ISBN(?:-1[03])?[: ]{0,3}([0-9][0-9 \\-]{8,22}[0-9Xx])")
    private val POSTAL = re("〒 ?([0-9]{3})-([0-9]{4})(?![0-9])")
    private val PHONE = re("(?<![0-9])(?:\\+81[- ]?(?:[1-9][0-9]{0,3}[- ][0-9]{1,4}[- ][0-9]{3,4})|0[0-9]{1,4}-[0-9]{1,4}-[0-9]{3,4}|0[0-9]{1,4}\\([0-9]{1,4}\\)[0-9]{3,4}|\\(0[0-9]{1,4}\\) ?[0-9]{1,4}-[0-9]{3,4})(?![0-9])")
    private val PHONE_SPLIT = re("[- ()+]{1,16}")

    private const val HEADINGS = "章巻節回部編篇幕場話条項"
    private val DAI_HEADING = re("第($ROMAN|[0-9]{1,8})([$HEADINGS])( {1,4})?(?![A-Za-z0-9])")
    private val DAI_KANJI_HEADING = re("(第[一二三四五六七八九十百千]{1,8}[$HEADINGS]) {1,4}(?=[^\\n、。？！])")
    private val REGNAL = re("(${alternatives(T.regnalNames)}) ?($ROMAN|[0-9]{1,3})(世)?(?![A-Za-z0-9])")
    private val ROMAN_PREF = re("(${alternatives(T.romanPrefixes)}) ?($ROMAN)(?![A-Za-z0-9])")
    private val EN_HEADING = rei("(Chapter|Part|Book|Volume|Vol\\.|Act|Scene|Section|Ch\\.) ?($ROMAN)(?![A-Za-z0-9])")
    private val WW = re("(?<![A-Za-z])WW(II|I)(?![A-Za-z])")
    private val DAI_WAR = re("第($ROMAN)次(?![A-Za-z0-9])")
    private val LINE_ROMAN = re("(^|\\n) ?($ROMAN)\\. {1,4}")
    private val LINE_OUTLINE = re("(^|\\n) ?([0-9]{1,4}(?:\\.[0-9]{1,4}){1,5}) {1,4}")
    private val LINE_NUM_DOT = re("(^|\\n) ?([0-9]{1,4})\\. {1,4}")
    private val LINE_PAREN_NUM = re("(^|\\n) ?\\(([0-9]{1,4}|[一二三四五六七八九十]{1,3})\\) {0,4}")

    private const val TO = " ?[〜–—-] ?"
    private val ERA_DATE = re("(${T.eras.keys.joinToString("|")})(元|[0-9]{1,2})年(?:([0-9]{1,2})月(?:([0-9]{1,2})日)?)?")
    private val ISO_DATE = re("(?<![0-9])([0-9]{4})[-/.]([0-9]{1,2})[-/.]([0-9]{1,2})(?![0-9])")
    private val YMD = re("(?<![0-9])([0-9]{1,4})年([0-9]{1,2})月([0-9]{1,2})日")
    private val YM = re("(?<![0-9])([0-9]{1,4})年([0-9]{1,2})月")
    private val MD_RANGE_MD = re("(?<![0-9])([0-9]{1,2})月([0-9]{1,2})日$TO([0-9]{1,2})月([0-9]{1,2})日")
    private val MD_RANGE_D = re("(?<![0-9])([0-9]{1,2})月([0-9]{1,2})日$TO([0-9]{1,2})日")
    private val MD = re("(?<![0-9])([0-9]{1,2})月([0-9]{1,2})日")
    private val MONTH_REL_DAY = re("(毎月|今月|来月|先月|翌月|前月|同月)([0-9]{1,2})日")
    private val MONTH_RANGE = re("(?<![0-9])([0-9]{1,2})月$TO([0-9]{1,2})月")
    private val YEAR_RANGE = re("(?<![0-9])([0-9]{1,4})年?$TO([0-9]{1,4})年")
    private val DECADE_EN = re("(?<![0-9])(?:([12][0-9])([0-9]0)'?s|'([0-9]0)s)(?![A-Za-z])")
    private val SLASH_DATE_WEEK = re("(?<![0-9/])([0-9]{1,2})/([0-9]{1,2}) ?\\(([月火水木金土日])(?:曜|曜日)?\\)")
    private val MONTH_ONLY = re("(?<![0-9])(0?[1-9]|1[0-2])月")

    private const val AMPM = "(?:a\\.m\\.|p\\.m\\.|AM|PM|am|pm)"
    private val CLOCK_RANGE = re("(午前|午後|$AMPM)? ?([0-9]{1,2}):([0-5][0-9])(?: ?($AMPM))?$TO(午前|午後|$AMPM)? ?([0-9]{1,2}):([0-5][0-9])(?: ?($AMPM))?(?![0-9:])")
    private val JI_RANGE = re("(午前|午後)? ?([0-9]{1,2})時(?!間)(?:(半)|([0-9]{1,2})分)?$TO(午前|午後)? ?([0-9]{1,2})時(?!間)(?:(半)|([0-9]{1,2})分)?")
    private val CLOCK = re("(午前|午後|$AMPM)? ?([0-9]{1,2}):([0-5][0-9])(?::([0-5][0-9]))?(?: ?($AMPM))?(?![0-9:])")
    private val AMPM_HOUR = re("(?<![A-Za-z0-9])(?:($AMPM) ?([0-9]{1,2})|([0-9]{1,2}) ?($AMPM))(?![A-Za-z0-9:])")
    private val JI_FULL = re("(午前|午後)? ?([0-9]{1,2})時(?!間)(?:(半)|([0-9]{1,2})分(?:([0-9]{1,2})秒)?)?")

    private val SPEED_ALT = alternatives(T.speedUnits.keys)
    private val SPEED_RANGE = re("(?<![0-9\\-])($SNUM)$TO($SNUM) ?($SPEED_ALT)(?![A-Za-z])")
    private val SPEED = re("($SNUM) ?($SPEED_ALT)(?![A-Za-z])")
    private val CURR_ALT = alternatives(T.currencies.keys)
    private val CURR_RANGE = re("([+-]?)($CURR_ALT) ?($NUM)([京兆億万])?$TO([+-]?)($CURR_ALT)? ?($NUM)([京兆億万])?(?![A-Za-z0-9])")
    private val CURR_PREFIX = re("([+-]?)($CURR_ALT) ?([+-]?)($NUM)([京兆億万])?(?![A-Za-z])")
    private val CURR_SUFFIX = re("($SNUM)([京兆億万])? ?(USD|CAD|AUD|HKD|TWD|RMB|CNY|EUR|GBP|JPY|KRW|\\$|€|£|¥|₩)(?![A-Za-z])")

    private val UNIT_ALT = alternatives(T.units.keys)
    private val COUNTER_ALT = alternatives(T.counters.keys)
    private val PCT_RANGE = re("(?<![0-9\\-])($SNUM) ?(%pt|%p|%|‰)?$TO($SNUM) ?(%pt|%p|%|‰)")
    private val UNIT_RANGE = re("(?<![0-9\\-])($SNUM) ?($UNIT_ALT)?$TO($SNUM) ?($UNIT_ALT)(?![A-Za-z])")
    private val COUNTER_RANGE = re("(?<![0-9\\-])($SNUM)($COUNTER_ALT)?$TO($SNUM)($COUNTER_ALT)")
    private val NUM_TILDE_RANGE = re("(?<![0-9])($SNUM) ?[〜–—] ?($SNUM)")
    private val NUM_HYPHEN_RANGE = re("(?<![0-9A-Za-z.=+\\-/])($NUM) ?- ?($NUM)(?![0-9A-Za-z=\\-/])")
    private val EQ_MINUS = re("(?<=[0-9]) ?- ?(?=[0-9]{1,12}(?:[0-9 .+\\-×÷]{0,20})?=)")

    private val KANJI_FRAC = re("([0-9]{1,12})分の([0-9]{1,12})")
    private val MIXED_FRAC = re("([+-]?[0-9]{1,12}) {1,3}([0-9]{1,12})/([0-9]{1,12})(?![0-9/])")
    private val FRAC = re("([+-]?[0-9]{1,12})/([0-9]{1,12})(?![0-9/])")
    private val RATIO = re("(?<![0-9:])([0-9]{1,12}):([0-9]{1,12})(?![0-9:])")
    private val NO_REF = rei("(?<![A-Za-z])No\\.? ?([0-9]{1,16})(?![0-9])")
    private val PAGE_REF = re("(?<![A-Za-z])(pp?)\\. ?([0-9]{1,8})(?![0-9])")
    private val VOL_REF = rei("(?<![A-Za-z])Vol\\.? ?([0-9]{1,6})(?![0-9])")
    private val FIG_REF = rei("(?<![A-Za-z])Fig\\.? ?([0-9]{1,6})(?![0-9])")
    private val ID_PREF = re("(${alternatives(T.idContext)}|ID|TEL|FAX)[:はの ]{0,3}([0-9]{2,24})(?![0-9.])")
    private val CIRCLED = re("[①-⑳]")
    private val PCT = re("($SNUM) ?(%pt|%p|%|‰)")
    private val AMP_UNIT = re("($SNUM) ?A(?![A-Za-z])")
    private val UNIT = re("($SNUM) ?($UNIT_ALT)(?![A-Za-z])")
    private val DAI_NUM_COUNTER = re("第([0-9]{1,12})($COUNTER_ALT)?")
    private val SCALE_COUNTER = re("($SNUM)([京兆億万])($COUNTER_ALT)?")
    private val NUM_COUNTER = re("($SNUM)($COUNTER_ALT)")
    private val BARE_NUM = re("($SNUM)")

    private val ABBREV = rei("(?<![A-Za-z])(${alternatives(T.abbreviations.keys)})\\.")
    private val INITIALISM = re("(?<![A-Za-z])(?:[A-Za-z]\\.){2,10}(?![A-Za-z])")
    private val AMP_INIT = re("(?<![A-Za-z])([A-Za-z]{1,4})(?:&([A-Za-z]{1,4})){1,4}(?![A-Za-z])")
    private val HYPHEN_LEX = T.latinLexicalized.keys.filter { '-' in it }.takeIf { it.isNotEmpty() }?.let { rei("(?<![A-Za-z])(${alternatives(it)})(?![A-Za-z])") }
    private val LATIN_WORD = re("[A-Za-z]{1,64}")
    private val BRACKET_LABEL = re("【([^】\\n]{1,60})】(?=[$JA])")
    private val QUOTES = re("[「」『』\"'“”‘’《》〈〉【】〔〕〖〗]")
    private val PARENS_MID = re("(?<=[$JA])\\((?=[^)\\n]{1,120}\\))")
    private val PARENS_END = re("\\)(?=[$JA])")
    private val KANA_TILDE = re("(?<=[$KANA])〜")
    private val KATA_DOT = re("(?<=[ァ-ヶー])・(?=[ァ-ヶー])")
    private val PAUSE = re("\\.{2,16}|…{1,16}|‥{1,16}|—{1,16}|―{1,16}|─{1,16}|-{2,16}")
    private val NEWLINE = re("([^\\n])\\n{1,32}(?=[^\\n])")
    private val NON_OUTPUT = re("[^$JA、。？！]")
    private val FINAL_SYM = mapOf(
        "," to "、", "." to "。", "?" to "？", "!" to "！", ";" to "、", ":" to "、", "・" to "、", "×" to "かける", "÷" to "わる", "±" to "プラスマイナス",
        "=" to "イコール", "+" to "プラス", "&" to "アンド", "%" to "パーセント", "‰" to "パーミル",
    )
    private val FINAL_SYMS = re("[,.?!;:・×÷±=+&%‰]")
    private val HEADS = mapOf(
        "chapter" to "チャプター", "ch." to "チャプター", "part" to "パート", "book" to "ブック", "volume" to "ボリューム", "vol." to "ボリューム",
        "act" to "まく", "scene" to "ば", "section" to "セクション",
    )
    private val WEEK = mapOf("月" to "げつようび", "火" to "かようび", "水" to "すいようび", "木" to "もくようび", "金" to "きんようび", "土" to "どようび", "日" to "にちようび")

    private fun tidy(text: String): String {
        val out = StringBuilder()
        for (ch in text) {
            if (ch in "、。？！") {
                val prev = out.lastOrNull()
                if (prev == null) { if (ch == '？' || ch == '！') out.append(ch); continue }
                if (ch == prev || ch == '、' && prev in "。？！") continue
                if (prev == '、') { out.setCharAt(out.lastIndex, ch); continue }
            }
            out.append(ch)
        }
        return out.toString()
    }

    private fun contextBefore(text: String, pos: Int, words: List<String>): Boolean {
        val before = text.substring(maxOf(0, pos - 16), pos)
        val clause = before.substring(before.indexOfLast { it in "。？！\n" } + 1)
        return words.any { it in clause }
    }

    private fun percent(tok: String) = if (tok == "%pt" || tok == "%p") "パーセントポイント" else if (tok == "‰") "パーミル" else "パーセント"

    private fun speedPrefix(whole: String, pos: Int, unit: String): String {
        val pref = T.speedUnits.getValue(unit).first
        val before = whole.substring(maxOf(0, pos - 6), pos)
        val kanji = when (pref) { "じそく" -> "時速"; "びょうそく" -> "秒速"; "ふんそく" -> "分速"; else -> return pref }
        return if (kanji in before || pref in before) "" else pref
    }

    /** A number in digits or Roman numerals as digits, null when it is no number. */
    private fun digits(tok: String): String? = if (isDigit(tok[0])) tok else roman(tok).takeIf { it != 0 }?.toString()

    /** What the rules work on: every rule rewrites the text; g(1).. are the groups ("" = not there). */
    private class Work(var s: String) {
        inner class Hit(val m: MatchResult) {
            val at get() = m.range.first
            val whole get() = s
            fun g(i: Int) = m.groups[i]?.value ?: ""
            /** Group [i] without a hyphen that is no minus. */
            fun n(i: Int) = unhyphened(s, at, g(i))
        }

        fun on(r: Regex, f: Hit.() -> String) { s = r.replace(s) { Hit(it).f() } }
    }

    fun normalize(text: String): String {
        val capped = if (text.length > MAX_INPUT && text.codePointCount(0, text.length) > MAX_INPUT) text.substring(0, text.offsetByCodePoints(0, MAX_INPUT)) else text
        val w = Work(preprocessChars(capped))
        if (w.s.isEmpty()) return ""
        w.markup()
        w.s = buildString { for (c in w.s) { val r = CHAR_MAP[c]; if (r != null) append(r) else append(c) } }
        w.on(DAIJI_SEQ) { daiji(m.value) }
        w.on(THOUSANDS_COMMA) { m.value.replace(",", "") }
        if ('@' in w.s || "://" in w.s || '.' in w.s) w.on(WEB) { web(m.value) }
        w.references()
        w.dates()
        w.times()
        w.amounts()
        w.letters()
        w.marks()
        return tidy(w.s)
    }

    /** HTML, readings over and behind words, notes of Aozora Bunko. */
    private fun Work.markup() {
        if ('<' in s) {
            on(RUBY_TAG) {
                val inner = RP_TAG.replace(g(1)) { "" }
                val readings = RT_TAG.findAll(inner).map { r -> ANY_TAG.replace(r.groupValues[1]) { "" } }.toList()
                if (readings.isNotEmpty()) readings.joinToString("") else ANY_TAG.replace(inner) { "" }
            }
            on(BLOCK_TAG) { "\n" }
            on(ANY_TAG) { "" }
        }
        if ('&' in s) s = s.replace("&nbsp;", " ").replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        if ('［' in s) on(AOZORA_NOTE) { "" }
        if ('《' in s) { on(AOZORA_RUBY_BAR) { g(1) }; on(AOZORA_RUBY_KANJI) { g(1) } }
        if ('(' in s || '（' in s) {
            on(PAREN_RUBY_BAR) { g(1) }
            on(PAREN_RUBY_NUM) { g(1) }
            on(PAREN_RUBY_KANJI) { g(1) }
            on(LATIN_GLOSS) { "" }
        }
        if ('[' in s) on(CITATION) { "" }
    }

    /** Numbers of books, post codes, phones, chapters, kings, lists. */
    private fun Work.references() {
        if ("ISBN" in s) on(ISBN) {
            "アイエスビーエヌ" + g(1).split('-', ' ').filter { it.isNotEmpty() }.joinToString("、") { p -> p.map { if (it == 'X' || it == 'x') "エックス" else idDigits(it.toString()) }.joinToString("") }
        }
        if ('〒' in s) on(POSTAL) { "ゆうびんばんごう" + idDigits(g(1)) + "、" + idDigits(g(2)) }
        on(PHONE) { m.value.split(PHONE_SPLIT).filter { it.isNotEmpty() }.joinToString("、") { idDigits(it) } }
        on(DAI_HEADING) {
            val v = digits(g(1))
            val after = whole.getOrNull(m.range.last + 1)
            if (v == null) m.value else "だい" + counter(v, g(2)) + if (g(3).isNotEmpty() && after != null && after !in "\n、。？！") "、" else ""
        }
        on(DAI_KANJI_HEADING) { g(1) + "、" }
        on(REGNAL) { digits(g(2))?.let { g(1) + if (g(3).isNotEmpty()) counter(it, "世") else cardinal(it) } ?: m.value }
        on(ROMAN_PREF) { digits(g(2))?.let { g(1) + cardinal(it) } ?: m.value }
        on(EN_HEADING) { digits(g(2))?.let { (HEADS[asciiLower(g(1))] ?: latin(g(1))) + cardinal(it) } ?: m.value }
        on(WW) { if (g(1) == "II") "だいにじせかいたいせん" else "だいいちじせかいたいせん" }
        on(DAI_WAR) { digits(g(1))?.let { "だい" + cardinal(it) + "じ" } ?: m.value }
        on(LINE_ROMAN) { digits(g(2))?.let { g(1) + cardinal(it) + "、" } ?: m.value }
        on(LINE_OUTLINE) { g(1) + g(2).split('.').joinToString("てん") { cardinal(it) } + "、" }
        on(LINE_NUM_DOT) { g(1) + cardinal(g(2)) + "、" }
        on(LINE_PAREN_NUM) { g(1) + (if (isDigit(g(2)[0])) cardinal(g(2)) else g(2)) + "、" }
    }

    private fun Work.dates() {
        on(ERA_DATE) {
            T.eras.getValue(g(1)) + (if (g(2) == "元") "がんねん" else counter(g(2), "年")) + (if (g(3).isEmpty()) "" else month(g(3))) + if (g(4).isEmpty()) "" else day(g(4))
        }
        on(ISO_DATE) { if (validDate(g(1).toInt(), g(2).toInt(), g(3).toInt())) counter(g(1), "年") + month(g(2)) + day(g(3)) else m.value }
        on(YMD) { counter(g(1), "年") + month(g(2)) + day(g(3)) }
        on(YM) { counter(g(1), "年") + month(g(2)) }
        on(MD_RANGE_MD) { month(g(1)) + day(g(2)) + "から" + month(g(3)) + day(g(4)) }
        on(MD_RANGE_D) { month(g(1)) + day(g(2)) + "から" + day(g(3)) }
        on(MD) { month(g(1)) + day(g(2)) }
        on(MONTH_REL_DAY) { g(1) + day(g(2)) }
        on(MONTH_RANGE) { month(g(1)) + "から" + month(g(2)) }
        on(YEAR_RANGE) { counter(g(1), "年") + "から" + counter(g(2), "年") }
        on(DECADE_EN) { cardinal(if (g(1).isNotEmpty()) g(1) + g(2) else g(3)) + "ねんだい" }
        on(SLASH_DATE_WEEK) { if (validDate(0, g(1).toInt(), g(2).toInt())) month(g(1)) + day(g(2)) + WEEK.getValue(g(3)) else m.value }
        on(MONTH_ONLY) { month(g(1)) }
    }

    private fun Work.times() {
        on(CLOCK_RANGE) {
            if (g(2).toInt() > 23 || g(6).toInt() > 23) m.value
            else clock(g(2), g(3), "", g(1).ifEmpty { g(4) }) + "から" + clock(g(6), g(7), "", g(5).ifEmpty { g(8) })
        }
        on(JI_RANGE) {
            fun time(i: Int) = half(g(i)) + counter(g(i + 1), "時") + if (g(i + 2).isNotEmpty()) "はん" else if (g(i + 3).isNotEmpty()) counter(g(i + 3), "分") else ""
            time(1) + "から" + time(5)
        }
        on(CLOCK) {
            if (g(2).toInt() > 23 || g(1).isEmpty() && g(5).isEmpty() && g(4).isEmpty() && contextBefore(whole, at, T.ratioContext)) m.value
            else clock(g(2), g(3), g(4), g(1).ifEmpty { g(5) })
        }
        on(AMPM_HOUR) { g(2).ifEmpty { g(3) }.let { h -> if (h.toInt() > 12) m.value else clock(h, ampm = g(1).ifEmpty { g(4) }) } }
        on(JI_FULL) {
            half(g(1)) + counter(g(2), "時") + when {
                g(3).isNotEmpty() -> "はん"
                g(4).isNotEmpty() -> counter(g(4), "分") + if (g(5).isNotEmpty()) counter(g(5), "秒") else ""
                else -> ""
            }
        }
    }

    /** Speeds, money, percent, units, counters, fractions and what is left of the numbers. */
    private fun Work.amounts() {
        on(SPEED_RANGE) { val u = T.speedUnits.getValue(g(3)).second; speedPrefix(whole, at, g(3)) + decimal(n(1)) + u + "から" + decimal(g(2)) + u }
        on(SPEED) { speedPrefix(whole, at, g(2)) + decimal(n(1)) + T.speedUnits.getValue(g(2)).second }
        on(CURR_RANGE) { money(g(2), n(1) + g(3), g(4)) + "から" + money(g(6).ifEmpty { g(2) }, g(5) + g(7), g(8)) }
        on(CURR_PREFIX) { money(g(2), n(1).ifEmpty { g(3) } + g(4), g(5)) }
        on(CURR_SUFFIX) { money(g(3), n(1), g(2)) }
        on(PCT_RANGE) { decimal(n(1)) + percent(g(2).ifEmpty { g(4) }) + "から" + decimal(g(3)) + percent(g(4)) }
        on(UNIT_RANGE) { withUnit(n(1), g(2).ifEmpty { g(4) }) + "から" + withUnit(g(3), g(4)) }
        on(COUNTER_RANGE) { counter(n(1), g(2).ifEmpty { g(4) }) + "から" + counter(g(3), g(4)) }
        on(NUM_TILDE_RANGE) { decimal(n(1)) + "から" + decimal(g(2)) }
        on(NUM_HYPHEN_RANGE) { decimal(g(1)) + "から" + decimal(g(2)) }
        on(EQ_MINUS) { "マイナス" }
        on(KANJI_FRAC) { cardinal(g(1)) + "ぶんの" + cardinal(g(2)) }
        on(MIXED_FRAC) { fraction(g(2), g(3), n(1)) }
        on(FRAC) { fraction(n(1), g(2)) }
        on(RATIO) { counterInt(g(1), "たい", "T_GEM") + cardinal(g(2)) }
        on(NO_REF) { "ナンバー" + if (g(1).length > 1 && g(1)[0] == '0') idDigits(g(1)) else cardinal(g(1)) }
        on(PAGE_REF) { cardinal(g(2)) + "ページ" }
        on(VOL_REF) { "ボリューム" + cardinal(g(1)) }
        on(FIG_REF) { "ず" + cardinal(g(1)) }
        on(ID_PREF) { m.value.dropLast(g(2).length).replace("ID", "アイディー").replace("TEL", "でんわ").replace("FAX", "ファックス") + idDigits(g(2)) }
        on(CIRCLED) { "まる" + cardinal((m.value[0] - '①' + 1).toString()) }
        on(PCT) { decimal(n(1)) + percent(g(2)) }
        on(AMP_UNIT) { if (contextBefore(whole, at, T.ampContext)) decimal(n(1)) + "アンペア" else m.value }
        on(UNIT) { withUnit(n(1), g(2)) }
        on(DAI_NUM_COUNTER) { "だい" + if (g(2).isEmpty()) cardinal(g(1)) else counter(g(1), g(2)) }
        on(SCALE_COUNTER) { scaled(n(1), g(2), g(3)) }
        on(NUM_COUNTER) { counter(n(1), g(2)) }
        on(UNI_ROMAN_SEQ) { roman(m.value).let { if (it == 0) "" else cardinal(it.toString()) } }
        on(BARE_NUM) { n(1).let { if (it.length > 1 && it[0] == '0' && '.' !in it) idDigits(it) else decimal(it) } }
    }

    private fun Work.letters() {
        on(ABBREV) { T.abbreviations.getValue(asciiLower(g(1))) }
        on(INITIALISM) { spell(asciiLower(m.value.replace(".", ""))) }
        on(AMP_INIT) { m.value.split('&').joinToString("アンド") { latin(it) } }
        HYPHEN_LEX?.let { r -> on(r) { T.latinLexicalized.getValue(asciiLower(g(1))) } }
        on(LATIN_WORD) { latin(m.value) }
    }

    private fun Work.marks() {
        on(BRACKET_LABEL) { g(1) + "、" }
        s = s.replace("」「", "、")
        on(QUOTES) { "" }
        on(PARENS_MID) { "、" }
        on(PARENS_END) { "、" }
        on(KANA_TILDE) { "ー" }
        on(KATA_DOT) { "" }
        on(PAUSE) { "、" }
        on(FINAL_SYMS) { FINAL_SYM.getValue(m.value) }
        on(NEWLINE) { if (g(1) in "。？！、") g(1) else g(1) + "。" }
        on(NON_OUTPUT) { "" }
    }
}
