// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Korean text normalizer of the TinyVoca voice, ported from normalize.js of Pocket Voices by datmt
// (https://huggingface.co/datmt24/pocket-voices, Apache License 2.0). Literal port: the parity test
// compares it line by line with the original.
package com.nikakvo.calliope.text

import com.nikakvo.calliope.text.KoreanNormalizerTables as T

/** Numbers, dates, times, money, units, Latin words and Hanja in Hangul, as Standard Seoul Korean reads them. */
internal object KoreanNormalizer {
    private const val MAX_INPUT = 100_000

    private val HANJA_MAP = HashMap<Char, Char>().apply {
        for (chunk in T.hanjaPacked.split('|')) for (i in 1 until chunk.length) put(chunk[i], chunk[0])
    }
    private val HANJA_MAX_COMPOUND = T.hanjaCompounds.keys.maxOf { it.length }

    private val NATIVE_COUNTERS = T.nativeCounters.toHashSet()
    private val SINO_COUNTERS = T.sinoCounters.toHashSet()
    private val AMBIGUOUS_COUNTERS = T.ambiguousCounters.toHashSet()
    private val ALL_COUNTERS = LinkedHashSet(T.nativeCounters + T.sinoCounters + T.ambiguousCounters)
        .sortedWith(compareByDescending<String> { it.length }.thenBy { it })
    private val PERSON_BUN_PREV = T.personBunPrev.toHashSet()
    private val SINO_BEON_PREV = T.sinoBeonPrev.toHashSet()
    private val NATIVE_JJOK_PREV = T.nativeJjokPrev.toHashSet()
    private val SINO_JANG_PREV = T.sinoJangPrev.toHashSet()
    private val RATIO_PREV = T.ratioPrev.toHashSet()
    private val ID_PREV = T.idPrev.toHashSet()
    private val ROMAN_PREV = T.romanPrev.toHashSet()

    private fun list(s: String) = s.split(' ')
    private val SINO_DIGIT = list("영 일 이 삼 사 오 육 칠 팔 구")
    private val PHONE_DIGIT = list("공 일 이 삼 사 오 육 칠 팔 구")
    private val SINO_SCALES = listOf("", "만", "억", "조", "경", "해")
    private val NATIVE_ONES = listOf("", "하나", "둘", "셋", "넷", "다섯", "여섯", "일곱", "여덟", "아홉")
    private val NATIVE_PRENOM = listOf("", "한", "두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉")
    private val NATIVE_TENS = listOf("", "열", "스물", "서른", "마흔", "쉰", "예순", "일흔", "여든", "아흔")
    private val MONTHS = listOf("", "일월", "이월", "삼월", "사월", "오월", "유월", "칠월", "팔월", "구월", "시월", "십일월", "십이월")
    private val COMPOUND_SCALE_COUNTERS = mapOf("만원" to ("만" to "원"), "억원" to ("억" to "원"), "조원" to ("조" to "원"), "만명" to ("만" to "명"), "억명" to ("억" to "명"))

    private const val INLINE_SPACES = " \t\u000B\u000C\u0085\u00A0\u1680\u2000\u2001\u2002\u2003\u2004\u2005\u2006\u2007\u2008\u2009\u200A\u202F\u205F\u3000\uFEFF"
    private const val LINE_BREAKS = "\n\r\u2028\u2029"
    private val FOLD = mapOf(
        'a' to "àáâãäåāăą", 'c' to "çćĉċč", 'd' to "ďđ", 'e' to "èéêëēĕėęě", 'g' to "ĝğġģ",
        'h' to "ĥħ", 'i' to "ìíîïĩīĭį", 'j' to "ĵ", 'k' to "ķ", 'l' to "ĺļľŀł", 'n' to "ñńņň",
        'o' to "òóôõöøōŏő", 'r' to "ŕŗř", 's' to "śŝşš", 't' to "ţťŧ", 'u' to "ùúûüũūŭůűų",
        'w' to "ŵ", 'y' to "ýÿŷ", 'z' to "źżž",
    )
    private val VULGAR = mapOf(
        '½' to "1/2", '⅓' to "1/3", '⅔' to "2/3", '¼' to "1/4", '¾' to "3/4", '⅕' to "1/5", '⅖' to "2/5", '⅗' to "3/5",
        '⅘' to "4/5", '⅙' to "1/6", '⅚' to "5/6", '⅛' to "1/8", '⅜' to "3/8", '⅝' to "5/8", '⅞' to "7/8",
    )
    private val UNICODE_ROMAN_VAL = HashMap<String, Int>().apply {
        for (i in 0 until 12) { put(('\u2160' + i).toString(), i + 1); put(('\u2170' + i).toString(), i + 1) }
    }
    private val UNIT_LIGATURES = mapOf(
        '℃' to "°C", '℉' to "°F", '㎢' to "km²", '㎡' to "m²", '㎠' to "cm²", '㎟' to "mm²", '㎥' to "m³", '㎤' to "cm³",
        '㎜' to "mm", '㎝' to "cm", '㎞' to "km", '㎏' to "kg", '㎎' to "mg", '㎖' to "mL", 'ℓ' to "L", '㎐' to "Hz",
        '㎑' to "kHz", '㎒' to "MHz", '㎓' to "GHz", '㎘' to "kL", '㎍' to "μg", '㎛' to "μm", '㎚' to "nm", '㎳' to "ms",
        '㎉' to "kcal", '㏈' to "dB", '㍱' to "hPa", '㏊' to "ha",
    )
    private val TRANSLATE = HashMap<Char, String>().apply {
        for ((plain, chars) in FOLD) for (ch in chars) {
            put(ch, plain.toString())
            put(ch.uppercaseChar(), plain.uppercaseChar().toString())
        }
        val more = "ß=ss æ=ae Æ=AE œ=oe Œ=OE ð=d Ð=D þ=th Þ=Th ，=, 。=. ．=. ？=? ！=! ；=; ：=: ％=% ＋=+ －=- −=- ‐=- ‑=- ～=~ 〜=~ " +
            "／=/ ⁄=/ （=( ）=) ［=[ ］=] ｛={ ｝=} ￦=₩ ＄=$ ￥=¥ ￡=£ ＆=& ＠=@ ＃=# ＝== ×=× ÷=÷"
        for (p in more.split(' ')) put(p[0], p.substring(2))
        for (ch in INLINE_SPACES) put(ch, " ")
        for (ch in LINE_BREAKS) put(ch, "\n")
        for (i in 0 until 10) put('\uFF10' + i, i.toString())
        for (i in 0 until 26) { put('\uFF21' + i, ('A' + i).toString()); put('\uFF41' + i, ('a' + i).toString()) }
        for ((k, v) in UNIT_LIGATURES) put(k, v)
        for ((k, v) in VULGAR) put(k, " $v")
    }

    private fun escape(s: String) = s.replace(Regex("[.*+?^\${}()|\\[\\]\\\\]")) { "\\" + it.value }

    private val HEADING_LINE = Regex("^(?:제 ?(?:[0-9]{1,4}|[IVXLCDM]{1,7}|[\\u2160-\\u217b]) ?(?:장|부|편|절|권|화|조|항|과|강|막|회)|(?:[0-9]{1,3}|[IVXLCDM]{1,7}|[\\u2160-\\u217b]|[가-하])\\. ?.{1,36}|(?:프롤로그|에필로그|서문|머리말|목차|차례|부록|맺음말|후기|작가의 말))$")
    private val GLOSS_RE = Regex("([가-힣]) ?\\(([^()]{1,80})\\)")
    private val HANJA_RUN_RE = Regex("[\\u3400-\\u4dbf\\u4e00-\\u9fff\\uf900-\\ufaff]+")
    private val JOSA_RE = Regex("(?:짜리|어치|동안|정도|이상|이하|미만|초과|이내|이전|이후|가량|남짓|씩|쯤|간|째|전|후|뒤|안|밖|내|외|중|당|별|경|여)?(?:에서|에게서|에게|한테서|한테|께서|께|으로서|으로써|으로|로서|로써|로|까지|부터|마다|보다|처럼|같이|조차|마저|밖에|이나마|나마|이나|이야|이라서|이라고|이라는|이라면|이라도|이라|라서|라고|라는|라면|라도|라|이고|이며|이면|이지만|이지|이다|이었다|이었|였다|였|입니다|이십니다|이시다|이시|이신|이셨|이셔서|이세요|이에요|이어요|예요|이네|이요|이군|이구나|은|는|이|가|을|를|의|에|와|과|도|만|야|나|고|며|면|지만|지|다|네|요|군){0,3}")
    private val STEM_JOSA_RE = Regex("(?:에서는|에서도|에서만|에서|에게서|에게|한테서|한테|께서|께|으로는|으로도|으로|로는|로도|로|까지는|까지|부터는|부터|마다|보다|처럼|같이|조차|마저|밖에|이나|이야|이라|이고|이며|이다|은|는|이|가|을|를|의|에|와|과|도|만)$")
    private val ROMAN_VALID_RE = Regex("M{0,3}(?:CM|CD|D?C{0,3})(?:XC|XL|L?X{0,3})(?:IX|IV|V?I{0,3})")
    private val ASCII_UPPER_RE = Regex("[A-Z]+")

    private const val INT = "(?:[0-9]{1,3}(?:,[0-9]{3}){1,8}|[0-9]+)"
    private const val NUMBER = "(?:$INT(?:\\.[0-9]{1,30})?|\\.[0-9]{1,30})"
    private const val SIGNED = "[+-]?$NUMBER"
    private const val RANGE_SEP = "(?: ?[~–] ?|-(?![+-]))"
    private fun alternatives(keys: Collection<String>) = keys.sortedByDescending { it.length }.joinToString("|") { escape(it) }
    private val SPEED_PAT = alternatives(T.speedUnits.keys)
    private val UNIT_PAT = alternatives(T.units.keys)
    private val ABBREV_PAT = alternatives(T.abbreviations.keys)
    private const val DOMAIN_PREFIX = "(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.){1,6}"
    private const val DOMAIN_END = "(?![a-z0-9_-])"
    private const val DOMAIN = "$DOMAIN_PREFIX[a-z]{2,24}$DOMAIN_END"
    private const val BARE_DOMAIN = "$DOMAIN_PREFIX(?:com|org|net|edu|gov|io|kr|co\\.kr|or\\.kr|go\\.kr|ac\\.kr)$DOMAIN_END"
    private const val WEB_TAIL = "(?:[/?#][a-z0-9_~%./?&=+#:@-]{0,200}[a-z0-9_~%/#=+-]|/)?"

    private val RULES = listOf(
        "web" to "[a-z0-9_+%-][a-z0-9_.+%-]{0,63}@$DOMAIN|(?:https?://|www\\.)$DOMAIN$WEB_TAIL|$BARE_DOMAIN$WEB_TAIL",
        "iso_date" to "(?:1[0-9]{3}|2[0-9]{3})[-./](?:0?[1-9]|1[0-2])[-./](?:0?[1-9]|[12][0-9]|3[01])(?![0-9]|\\.[0-9])",
        "phone" to "(?:\\+82[- ]?0?[0-9]{1,3}|0[0-9]{1,3})-[0-9]{3,4}-[0-9]{4}(?![0-9])|(?:15|16|18)[0-9]{2}-[0-9]{4}(?![0-9])",
        "je_roman" to "제 ?(?:[IVXLCDM]{1,7}|[\\u2160-\\u217b])(?: ?(?:장|권|부|편|절|화|막|회|차|호|기|조|항|과|강|세|대|군|단))?(?![a-z])",
        "je_num" to "제 ?[0-9]{1,6}(?: ?(?:번째|장|권|부|편|절|화|막|회|차|호|기|조|항|과|강|세|대|군|단))?(?![0-9])",
        "unicode_roman" to "[\\u2160-\\u217b](?: ?(?:세|장|권|부|편|절|화|막|회|차|호|기|조|항))?",
        "roman_counter" to "[IVXLCDM]{1,7} ?(?:세|장|권|부|편|절|화|막|회|차|호|기|조|항)(?![a-z])",
        "range_unit" to "$SIGNED$RANGE_SEP$SIGNED ?(?:$SPEED_PAT|$UNIT_PAT|°C|°F|°)(?![a-z0-9])",
        "range_percent" to "$SIGNED$RANGE_SEP$SIGNED ?%p?(?![a-z])",
        "range_hangul" to "$INT$RANGE_SEP$INT(?:[가-힣]{1,20}| (?!제 ?(?:[0-9]|[IVXLCDM]))[가-힣]{1,20})",
        "range_bare" to "$NUMBER ?[~–] ?$NUMBER",
        "ampm_time" to "(?:[ap](?:\\.m\\.?|m(?![a-z])) ?[0-9]{1,2}(?::[0-5][0-9](?::[0-5][0-9])?)?(?![0-9])|[0-9]{1,2}(?::[0-5][0-9](?::[0-5][0-9])?)? ?[ap](?:\\.m\\.?|m(?![a-z])))",
        "time_or_ratio" to "[0-9]{1,6}:[0-9]{1,6}(?::[0-5][0-9])?(?![0-9])",
        "money" to "(?:[+-]?[₩$€£¥] ?|[₩$€£¥] ?[+-])$NUMBER(?: ?(?:만|억|조))?|$SIGNED(?: ?(?:만|억|조))? ?(?:[₩$€£¥]|krw|usd|eur|gbp|jpy)(?![a-z])",
        "fraction" to "[+-]?(?:[0-9]{1,6} )?[0-9]{1,12}/[0-9]{1,12}(?![0-9/])",
        "percent" to "$SIGNED ?%p?(?![a-z])",
        "temp" to "$SIGNED ?(?:°C|°F|°)(?![a-z])",
        "unit" to "$SIGNED ?(?:$SPEED_PAT|$UNIT_PAT)(?![a-z0-9])",
        "num_hangul" to "$SIGNED(?:[가-힣]{1,20}| (?!제 ?(?:[0-9]|[IVXLCDM]))[가-힣]{1,20})",
        "number" to SIGNED,
        "abbrev" to "(?:$ABBREV_PAT)\\.(?![a-z])",
        "initialism" to "(?:[a-z]\\.){2,10}(?![a-z])",
        "amp_latin" to "[a-z]{1,6}(?:&[a-z]{1,6}){1,3}(?![a-z])",
        "latin_word" to "[a-z]{1,40}(?:-[a-z]{1,20}){0,3}",
        "hangul" to "[가-힣]{1,100}",
        "pause" to "…{1,20}|\\.{2,20}|-{2,20}|[—―‒]",
        "middot" to "[·ㆍ・•]",
        "spaces" to " {1,1000}",
        "close_bracket" to "[”’\"'」』》〉】〕)\\]}]",
        "open_bracket" to "[“‘«‹「『《〈【〔(\\[{]",
        "other" to "[\\s\\S]",
    )
    private val TOKEN = Regex(RULES.joinToString("|") { "(${it.second})" }, RegexOption.IGNORE_CASE)

    private val NUM_HANGUL_SPLIT = Regex("($SIGNED)( ?)([가-힣]{1,20})")
    private val RANGE_HANGUL_SPLIT = Regex("($INT) ?([~–-]) ?($INT)( ?)([가-힣]{1,20})")
    private val RANGE_UNIT_SPLIT = Regex("($SIGNED) ?([~–-]) ?($SIGNED) ?(.+)")
    private val RANGE_PCT_SPLIT = Regex("($SIGNED) ?([~–-]) ?($SIGNED) ?(%p?)", RegexOption.IGNORE_CASE)
    private val UNIT_SPLIT = Regex("($SIGNED)( ?)(.+)")
    private val JE_NUM_SPLIT = Regex("제 ?([0-9]{1,6})(?: ?([가-힣]{1,4}))?")
    private val JE_ROMAN_SPLIT = Regex("제 ?([A-Za-z]{1,7}|[\\u2160-\\u217b])(?: ?([가-힣]{1,4}))?")
    private val UNICODE_ROMAN_SPLIT = Regex("([\\u2160-\\u217b])(?: ?([가-힣]{1,2}))?")
    private val ROMAN_COUNTER_SPLIT = Regex("([A-Za-z]{1,7}) ?([가-힣]{1,2})")
    private val MONEY_SYM_RE = Regex("[₩$€£¥]|krw|usd|eur|gbp|jpy", RegexOption.IGNORE_CASE)
    private val SYM_MAP = mapOf("&" to "앤드", "%" to "퍼센트", "+" to "플러스", "×" to "곱하기", "÷" to "나누기", "@" to "골뱅이", "#" to "샵")
    private val WEB_SYMS = mapOf(
        "." to "점", "@" to "골뱅이", "/" to "슬래시", "-" to "하이픈", "_" to "밑줄", "+" to "플러스", ":" to "콜론",
        "?" to "물음표", "&" to "앤드", "=" to "이퀄", "#" to "샵", "%" to "퍼센트", "~" to "물결",
    )
    private val CLOSERS_RE = Regex("[”’\"'」』》〉】〕)\\]}]+$")
    private val SEP_RE = Regex("[-./]")
    private val PHONE_SEP_RE = Regex("[- +]")
    private val RANGE_BARE_SEP = Regex(" ?[~–] ?")
    private val WEB_PIECE = Regex("[a-z]+|[0-9]+|[^a-z0-9]")
    private val NEXT_WORD = Regex("^ {0,2}([가-힣]{1,12})")
    private val HANGUL_RUN = Regex("^[가-힣]{1,12}")
    private const val ENDS = ",.?!;:—"

    private fun asciiLower(s: String) = String(CharArray(s.length) { val c = s[it]; if (c in 'A'..'Z') c + 32 else c })
    private fun isHangul(c: Char) = c in '가'..'힣'
    private fun isAsciiAlnum(c: Char) = c in '0'..'9' || c in 'A'..'Z' || c in 'a'..'z'
    private fun MatchResult.g(i: Int) = groups[i]?.value ?: ""
    private fun lastChar(s: String) = if (s.isEmpty()) "" else s.substring(s.length - 1)

    private fun composeHangulJamo(text: String): String {
        val out = StringBuilder()
        val n = text.length
        var i = 0
        while (i < n) {
            val c = text[i].code
            if (c in 0x1100..0x1112 && i + 1 < n) {
                val v = text[i + 1].code
                if (v in 0x1161..0x1175) {
                    var t = 0
                    var step = 2
                    if (i + 2 < n && text[i + 2].code in 0x11A8..0x11C2) { t = text[i + 2].code - 0x11A7; step = 3 }
                    out.append((0xAC00 + ((c - 0x1100) * 21 + (v - 0x1161)) * 28 + t).toChar())
                    i += step
                    continue
                }
            }
            out.append(text[i])
            i++
        }
        return out.toString()
    }

    private fun isHanjaChar(c: Char) = c.code in 0x3400..0x4DBF || c.code in 0x4E00..0x9FFF || c.code in 0xF900..0xFAFF

    private fun isGlossContent(inner: String): Boolean {
        var found = false
        for (ch in inner) {
            if (isHangul(ch)) return false
            if (isHanjaChar(ch) || ch in 'A'..'Z' || ch in 'a'..'z') found = true
            else if (ch in '0'..'9' || ch in " .,'&·/-") continue
            else return false
        }
        return found
    }

    private fun stripGlosses(text: String) = GLOSS_RE.replace(text) { m -> if (isGlossContent(m.groupValues[2])) m.groupValues[1] else m.value }

    private fun dueumChar(ch: Char): Char {
        val code = ch.code - 0xAC00
        if (code < 0 || code >= 11172) return ch
        var cho = code / 588
        val jung = code % 588 / 28
        val jong = code % 28
        val iot = jung in setOf(2, 6, 7, 12, 17, 20)
        val nonIot = jung in setOf(0, 1, 8, 11, 13, 18)
        if (cho == 2 && iot) cho = 11 else if (cho == 5 && iot) cho = 11 else if (cho == 5 && nonIot) cho = 2
        return (0xAC00 + cho * 588 + jung * 28 + jong).toChar()
    }

    private fun isVowelOrNieun(ch: Char): Boolean {
        val code = ch.code - 0xAC00
        if (code < 0 || code >= 11172) return false
        return code % 28 == 0 || code % 28 == 4
    }

    private fun choseongIndex(ch: Char): Int {
        val code = ch.code - 0xAC00
        return if (code < 0 || code >= 11172) -1 else code / 588
    }

    private fun convertHanjaRun(run: String, precededByHangul: Boolean, prevHangul: Char?): String {
        class Piece(val text: String, val compound: Boolean, val orig: String)
        val pieces = ArrayList<Piece>()
        var i = 0
        val n = run.length
        while (i < n) {
            var matched = false
            for (len in minOf(HANJA_MAX_COMPOUND, n - i) downTo 2) {
                val sub = run.substring(i, i + len)
                val r = T.hanjaCompounds[sub]
                if (r != null) { pieces += Piece(r, true, sub); i += len; matched = true; break }
            }
            if (!matched) {
                HANJA_MAP[run[i]]?.let { pieces += Piece(it.toString(), false, run[i].toString()) }
                i++
            }
        }
        if (pieces.isEmpty()) return ""
        val chars = ArrayList<Pair<Char, Boolean>>()
        for ((idx, p) in pieces.withIndex()) {
            var text = p.text
            if (!p.compound && p.orig == "不" && idx + 1 < pieces.size) {
                val cho = choseongIndex(pieces[idx + 1].text[0])
                if (cho == 3 || cho == 12) text = "부"
            }
            for (c in text) chars += c to p.compound
        }
        val out = StringBuilder()
        for ((idx, pair) in chars.withIndex()) {
            var syl = pair.first
            if (!pair.second) {
                if (idx == 0 && !precededByHangul) syl = dueumChar(syl)
                else {
                    val prev = if (out.isNotEmpty()) out[out.length - 1] else prevHangul
                    if (prev != null && isVowelOrNieun(prev)) {
                        if (syl == '렬') syl = '열' else if (syl == '률') syl = '율'
                    }
                }
            }
            out.append(syl)
        }
        return out.toString()
    }

    private fun convertHanja(text: String) = HANJA_RUN_RE.replace(text) { m ->
        val prev = if (m.range.first > 0) text[m.range.first - 1] else null
        val after = prev != null && isHangul(prev)
        convertHanjaRun(m.value, after, if (after) prev else null)
    }

    private fun insertHeadingPauses(text: String): String {
        if ('\n' !in text) return text
        val lines = text.split('\n').toMutableList()
        val nonEmpty = lines.indices.filter { jsTrim(lines[it]).isNotEmpty() }
        if (nonEmpty.size <= 1) return lines.joinToString(" ")
        val last = nonEmpty.last()
        for (idx in nonEmpty) {
            if (idx == last) continue
            val stripped = jsTrim(lines[idx])
            val tail = CLOSERS_RE.replace(stripped, "")
            if (tail.isNotEmpty() && tail.last() !in ".?!;:—…," && HEADING_LINE.matches(stripped)) lines[idx] = "$stripped."
        }
        return lines.joinToString(" ")
    }

    /** JavaScript's trim: also the Unicode spaces that Kotlin's trim leaves. */
    private fun jsTrim(s: String) = s.trim { it.isWhitespace() || it == '\u00A0' || it == '\uFEFF' || it in INLINE_SPACES || it in LINE_BREAKS }

    private fun digitsMath(raw: String) = raw.filter { it in '0'..'9' }.map { SINO_DIGIT[it - '0'] }.joinToString("")
    private fun digitsPhone(raw: String) = raw.filter { it in '0'..'9' }.map { PHONE_DIGIT[it - '0'] }.joinToString("")

    private fun under10000(value: Int): String {
        val sb = StringBuilder()
        val th = value / 1000
        val hu = value % 1000 / 100
        val te = value % 100 / 10
        val on = value % 10
        if (th != 0) sb.append(if (th == 1) "천" else SINO_DIGIT[th] + "천")
        if (hu != 0) sb.append(if (hu == 1) "백" else SINO_DIGIT[hu] + "백")
        if (te != 0) sb.append(if (te == 1) "십" else SINO_DIGIT[te] + "십")
        if (on != 0) sb.append(SINO_DIGIT[on])
        return sb.toString()
    }

    private fun sino(raw: String): String {
        val cleaned = raw.replace(",", "")
        if (cleaned.isEmpty()) return "영"
        if (cleaned.length > 4 * SINO_SCALES.size) return digitsMath(cleaned)
        val trimmed = cleaned.trimStart('0')
        if (trimmed.isEmpty()) return "영"
        val groups = ArrayList<String>()
        val chunks = (trimmed.length + 3) / 4
        var offset = 0
        while (offset < trimmed.length) {
            val end = trimmed.length - offset
            val value = jsNumber(trimmed.substring(maxOf(0, end - 4), end))
            val scaleIdx = offset / 4
            if (value != 0) {
                val scale = SINO_SCALES[scaleIdx]
                groups += if (scaleIdx == 1 && value == 1 && chunks == 2) scale else under10000(value) + scale
            }
            offset += 4
        }
        return groups.reversed().joinToString(" ").ifEmpty { "영" }
    }

    /** Number() of the original on a run of digits; anything else (which the patterns never give) counts as 0. */
    private fun jsNumber(s: String): Int = s.toIntOrNull() ?: 0

    private fun nativeNum(value: Int, prenominal: Boolean = false): String {
        if (value == 0) return "영"
        if (value < 0 || value >= 100) return sino(Math.abs(value).toString())
        if (prenominal && value == 20) return "스무"
        return NATIVE_TENS[value / 10] + (if (prenominal) NATIVE_PRENOM else NATIVE_ONES)[value % 10]
    }

    private fun decimal(raw: String, plus: String = "플러스", minus: String = "마이너스"): String {
        var sign = ""
        var body = raw
        if (body.startsWith("+")) { sign = "$plus "; body = body.substring(1) } else if (body.startsWith("-")) { sign = "$minus "; body = body.substring(1) }
        val clean = body.replace(",", "")
        val dot = clean.indexOf('.')
        val whole = if (dot == -1) clean else clean.substring(0, dot)
        val frac = if (dot == -1) "" else clean.substring(dot + 1)
        val w = sino(whole.ifEmpty { "0" })
        return if (dot != -1 && frac.isNotEmpty()) "$sign$w 점 ${digitsMath(frac)}" else sign + w
    }

    private fun romanValue(raw: String): Int {
        if (raw.isEmpty() || !ROMAN_VALID_RE.matches(raw)) return 0
        val vals = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000)
        var total = 0
        var largest = 0
        for (i in raw.indices.reversed()) {
            val v = vals.getValue(raw[i])
            total += if (v < largest) -v else v
            if (v > largest) largest = v
        }
        return total
    }

    private fun stripJosa(word: String): String = if (word.isEmpty()) "" else STEM_JOSA_RE.replace(word, "").ifEmpty { word }

    private fun matchCounter(word: String): Pair<String, String> {
        for (c in ALL_COUNTERS) if (word.startsWith(c)) {
            val tail = word.substring(c.length)
            if (tail.isEmpty() || JOSA_RE.matches(tail)) return c to tail
        }
        return "" to ""
    }

    private fun nextHangulWord(source: String, end: Int) = NEXT_WORD.find(source.substring(end, minOf(source.length, end + 24)))?.groupValues?.get(1) ?: ""

    private fun counterIsNative(counter: String, prevStem: String, prevCounter: String, nextWord: String, after: String): Boolean {
        if (counter in NATIVE_COUNTERS) return true
        if (counter in SINO_COUNTERS) return false
        return when (counter) {
            "분" -> when {
                prevCounter == "시" -> false
                prevStem in PERSON_BUN_PREV -> true
                nextWord.isNotEmpty() && T.timeBunNext.any { nextWord.startsWith(it) } -> false
                nextWord.isNotEmpty() && T.personBunNext.any { nextWord.startsWith(it) } -> true
                else -> false
            }
            "장" -> !(after == "." || after == ":" || prevStem in SINO_JANG_PREV)
            "번" -> !(prevStem in SINO_BEON_PREV || nextWord.isNotEmpty() && T.sinoBeonNext.any { nextWord.startsWith(it) })
            "쪽" -> prevStem in NATIVE_JJOK_PREV
            else -> false
        }
    }

    private fun formatMonth(v: Int, tail: String) = if (v in 1..12) MONTHS[v] + tail else sino(v.toString()) + " 월" + tail

    private fun smallInt(digits: String): Int {
        val t = digits.trimStart('0').ifEmpty { "0" }
        return if (t.length <= 9) jsNumber(t) else 1000
    }

    private fun isDigitsOnly(s: String) = s.isNotEmpty() && s.all { it in '0'..'9' }

    private fun formatCounterNumber(numRaw: String, counter: String, tail: String, prevStem: String, prevCounter: String, nextWord: String, after: String): String {
        COMPOUND_SCALE_COUNTERS[counter]?.let { (scale, unit) ->
            val unsigned = numRaw.trimStart('+', '-').replace(",", "")
            if (numRaw[0] != '+' && numRaw[0] != '-' && '.' !in unsigned && isDigitsOnly(unsigned) && smallInt(unsigned) == 1 && scale == "만") return "$scale $unit$tail"
            return decimal(numRaw) + scale + " " + unit + tail
        }
        val hasSign = numRaw[0] == '+' || numRaw[0] == '-'
        val unsigned = numRaw.trimStart('+', '-').replace(",", "")
        val isDecimal = '.' in unsigned
        if (counter == "월" && !hasSign && !isDecimal && isDigitsOnly(unsigned)) return formatMonth(smallInt(unsigned), tail)
        if (isDecimal || hasSign) {
            return if (counter == "만" || counter == "억" || counter == "조") decimal(numRaw) + counter + tail else decimal(numRaw) + " " + counter + tail
        }
        val v = smallInt(unsigned)
        if (counter == "번째") {
            if (v == 1) return "첫 번째$tail"
            if (v in 2..99) return nativeNum(v, true) + " 번째" + tail
            return sino(unsigned) + " 번째" + tail
        }
        if (counter == "만" || counter == "억" || counter == "조") {
            if (v == 1 && counter == "만") return "만$tail"
            return sino(unsigned) + counter + tail
        }
        if (counterIsNative(counter, prevStem, prevCounter, nextWord, after) && v in 1..99) return nativeNum(v, true) + " " + counter + tail
        return sino(unsigned) + " " + counter + tail
    }

    private fun readTime(hour: Int, minute: Int, second: Int? = null, ampm: String = ""): String {
        val parts = ArrayList<String>()
        if (ampm == "am") parts += "오전" else if (ampm == "pm") parts += "오후"
        parts += (if (hour == 0) "영" else nativeNum(hour, true)) + " 시"
        if (minute > 0 || second != null && second > 0) {
            if (minute > 0) parts += sino(minute.toString()) + " 분" else if (second != null) parts += "영 분"
        }
        if (second != null) parts += sino(second.toString()) + " 초"
        return parts.joinToString(" ")
    }

    private fun readMoney(raw: String): String {
        val m = MONEY_SYM_RE.find(raw) ?: return decimal(raw)
        val (major, minor) = T.currencies.getValue(asciiLower(m.value))
        var rest = jsTrim(raw.substring(0, m.range.first) + raw.substring(m.range.last + 1)).replace(Regex("^([+-]) +"), "$1")
        var scale = ""
        if (rest.isNotEmpty() && (rest.endsWith("만") || rest.endsWith("억") || rest.endsWith("조"))) {
            scale = rest.substring(rest.length - 1)
            rest = jsTrim(rest.dropLast(1))
        }
        var sign = ""
        if (rest.startsWith("+")) { sign = "플러스 "; rest = rest.substring(1) } else if (rest.startsWith("-")) { sign = "마이너스 "; rest = rest.substring(1) }
        val unsigned = rest.replace(",", "")
        val dot = unsigned.indexOf('.')
        val whole = if (dot == -1) unsigned else unsigned.substring(0, dot)
        val frac = if (dot == -1) "" else unsigned.substring(dot + 1)
        if (scale.isNotEmpty() || dot == -1 || minor.isEmpty() || frac.length > 2) {
            val num = if (rest.isNotEmpty()) decimal(rest) else "영"
            return if (scale.isNotEmpty()) "$sign$num$scale $major" else "$sign$num $major"
        }
        val parts = ArrayList<String>()
        val w = whole.trimStart('0')
        if (w.isNotEmpty()) parts += sino(w) + " " + major
        val cents = jsNumber(frac.padEnd(2, '0'))
        if (cents != 0) parts += sino(cents.toString()) + " " + minor
        if (parts.isEmpty()) return "${sign}영 $major"
        return sign + parts.joinToString(" ")
    }

    private fun readFraction(raw: String): String {
        var sign = ""
        var body = raw
        if (body.startsWith("+")) { sign = "플러스 "; body = body.substring(1) } else if (body.startsWith("-")) { sign = "마이너스 "; body = body.substring(1) }
        val (top, bottom) = body.split('/')
        val topParts = top.split(' ')
        val num = topParts.last().trimStart('0').ifEmpty { "0" }
        val den = bottom.trimStart('0').ifEmpty { "0" }
        val base = if (den == "0") sino(num) + " 슬래시 영" else sino(den) + " 분의 " + sino(num)
        if (topParts.size == 2) {
            val w = sino(topParts[0])
            val last = w.last()
            val batchim = isHangul(last) && (last.code - 0xAC00) % 28 != 0
            return sign + w + (if (batchim) "과 " else "와 ") + base
        }
        return sign + base
    }

    private fun readTemp(numRaw: String, unitRaw: String): String {
        val u = asciiLower(unitRaw)
        val prefix = if (u == "°f") "화씨 " else ""
        if (u == "°c" || u == "°f") {
            if (numRaw.startsWith("-")) return prefix + "영하 " + decimal(numRaw.substring(1)) + " 도"
            if (numRaw.startsWith("+")) return prefix + "영상 " + decimal(numRaw.substring(1)) + " 도"
            return prefix + decimal(numRaw) + " 도"
        }
        return decimal(numRaw) + " 도"
    }

    private fun spellLatin(word: String) = asciiLower(word).mapNotNull { T.letterNames[it.toString()] }.joinToString("")

    private fun readLatinToken(word: String): String {
        val low = asciiLower(word)
        T.latinLexicalized[low]?.let { return it }
        if ('-' in low) return low.split('-').filter { it.isNotEmpty() }.joinToString(" ") { T.latinLexicalized[it] ?: spellLatin(it) }
        return spellLatin(low)
    }

    private fun readWeb(raw: String) = WEB_PIECE.findAll(asciiLower(raw)).mapNotNull {
        val p = it.value
        when {
            p[0] in '0'..'9' -> digitsPhone(p)
            p[0] in 'a'..'z' -> T.latinLexicalized[p] ?: spellLatin(p)
            else -> WEB_SYMS[p]
        }
    }.joinToString(" ")

    private fun hasJosaOrEnd(source: String, end: Int): Boolean {
        if (end >= source.length) return true
        if (!isHangul(source[end])) return true
        val m = HANGUL_RUN.find(source.substring(end, minOf(source.length, end + 12)))
        return m != null && JOSA_RE.matches(m.value)
    }

    private fun isValidDate(month: Int, day: Int, year: Int): Boolean {
        if (month < 1 || month > 12) return false
        val leap = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)
        val days = intArrayOf(31, if (leap) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        return day >= 1 && day <= days[month - 1]
    }

    private fun floatLess(aRaw: String, bRaw: String): Boolean {
        val aNeg = aRaw.startsWith("-")
        val bNeg = bRaw.startsWith("-")
        if (aNeg != bNeg) return aNeg
        val a = aRaw.trimStart('+', '-').replace(",", "")
        val b = bRaw.trimStart('+', '-').replace(",", "")
        val ad = a.indexOf('.')
        val bd = b.indexOf('.')
        val aw = (if (ad == -1) a else a.substring(0, ad)).trimStart('0').ifEmpty { "0" }
        val bw = (if (bd == -1) b else b.substring(0, bd)).trimStart('0').ifEmpty { "0" }
        val af = if (ad == -1) "" else a.substring(ad + 1)
        val bf = if (bd == -1) "" else b.substring(bd + 1)
        val less = when {
            aw.length != bw.length -> aw.length < bw.length
            aw != bw -> aw < bw
            else -> { val n = maxOf(af.length, bf.length); af.padEnd(n, '0') < bf.padEnd(n, '0') }
        }
        return if (aNeg) !less else less
    }

    fun normalize(text: String): String {
        if (text.isEmpty()) return ""
        val capped = if (text.codePointCount(0, text.length) > MAX_INPUT) text.substring(0, text.offsetByCodePoints(0, MAX_INPUT)) else text
        val composed = composeHangulJamo(capped)
        val tr = StringBuilder()
        for (ch in composed) tr.append(TRANSLATE[ch] ?: ch)
        var source = insertHeadingPauses(tr.toString())
        source = stripGlosses(source)
        source = convertHanja(source)
        return Reader(source).run()
    }

    private class Reader(val source: String) {
        val output = ArrayList<String>()
        var hadSpace = true
        var prevWasHangul = false
        var prevWord = ""
        var prevCounter = ""
        var prevPunct = true

        fun emit(spoken: String?, hangul: Boolean = false, attach: Boolean = false) {
            if (spoken.isNullOrEmpty()) return
            when {
                output.isEmpty() -> output += spoken
                attach -> output[output.lastIndex] += spoken
                hadSpace -> output += spoken
                lastChar(output.last()).let { ENDS.contains(it) } -> output += spoken
                hangul -> output[output.lastIndex] += spoken
                else -> output += spoken
            }
            hadSpace = false
            prevWasHangul = hangul
        }

        fun set(word: String, counter: String, punct: Boolean = false) { prevWord = word; prevCounter = counter; prevPunct = punct }

        /** The parts of a numbered word: the number with or without its counter, then a particle. */
        fun numbered(prefix: String, value: String, cnt: String, end: Int) {
            if (cnt.isNotEmpty() && !hasJosaOrEnd(source, end)) {
                emit(prefix + value); hadSpace = true; emit(cnt, true); set(cnt, "")
            } else if (cnt == "세") {
                emit(prefix + value + "세"); set("세", "세")
            } else if (cnt.isNotEmpty()) {
                emit("$prefix$value $cnt"); set(cnt, cnt)
            } else {
                emit(prefix + value); set("", "")
            }
        }

        fun run(): String {
            for (match in TOKEN.findAll(source)) {
                var gi = 1
                while (gi < match.groups.size && match.groups[gi] == null) gi++
                val kind = RULES[gi - 1].first
                val original = match.value
                val start = match.range.first
                val end = start + original.length
                val left = if (start > 0) source[start - 1].toString() else ""
                val right = if (end < source.length) source[end].toString() else ""
                if (kind == "spaces") { hadSpace = true; continue }
                if (kind == "close_bracket") continue
                if (kind == "open_bracket") { if ("([{".contains(original) && prevWasHangul) hadSpace = true; continue }
                var e = original
                if (kind in NUMERIC && e.startsWith("-") && left.isNotEmpty() && isAsciiAlnum(left[0])) e = e.substring(1)
                when (kind) {
                    "web" -> { emit(readWeb(e)); set("", "") }
                    "iso_date" -> {
                        val seps = e.filter { it in "-./" }
                        val (y, mo, d) = e.split(SEP_RE)
                        if (seps.length == 2 && seps[0] == seps[1] && isValidDate(jsNumber(mo), jsNumber(d), jsNumber(y))) {
                            emit("${sino(y)} 년 ${formatMonth(jsNumber(mo), "")} ${sino(d)} 일"); set("일", "일")
                        } else {
                            emit("${sino(y)} ${sino(mo)} ${sino(d)}"); set("", "")
                        }
                    }
                    "phone" -> {
                        val groups = e.split(PHONE_SEP_RE).filter { it.isNotEmpty() }
                        emit(if (e.startsWith("+82")) "플러스 팔이, " + groups.drop(1).joinToString(", ") { digitsPhone(it) } else groups.joinToString(", ") { digitsPhone(it) })
                        set("", "")
                    }
                    "je_roman" -> {
                        val m = JE_ROMAN_SPLIT.matchEntire(e)
                        val r = m?.g(1) ?: ""
                        val cnt = m?.g(2) ?: ""
                        val v = UNICODE_ROMAN_VAL[r] ?: if (ASCII_UPPER_RE.matches(r)) romanValue(r) else 0
                        if (v in 1..39) {
                            if (cnt.isEmpty()) { emit("제" + sino(v.toString())); set("제", "") } else numbered("제", sino(v.toString()), cnt, end)
                        } else {
                            emit("제", true); hadSpace = true; emit(readLatinToken(r)); if (cnt.isNotEmpty()) emit(cnt, true); set(cnt, "")
                        }
                        prevPunct = false
                    }
                    "unicode_roman" -> {
                        val m = UNICODE_ROMAN_SPLIT.matchEntire(e)!!
                        numbered("", sino(UNICODE_ROMAN_VAL.getValue(m.g(1)).toString()), m.g(2), end)
                    }
                    "je_num" -> {
                        val m = JE_NUM_SPLIT.matchEntire(e)!!
                        numbered("제", sino(m.g(1)), m.g(2), end)
                    }
                    "roman_counter" -> {
                        val m = ROMAN_COUNTER_SPLIT.matchEntire(e)!!
                        val r = m.g(1)
                        val cnt = m.g(2)
                        val v = if (ASCII_UPPER_RE.matches(r)) romanValue(r) else 0
                        if (v in 1..39 && hasJosaOrEnd(source, end)) {
                            emit(if (cnt == "세") sino(v.toString()) + "세" else sino(v.toString()) + " " + cnt); set(cnt, cnt)
                        } else {
                            emit(readLatinToken(r)); emit(cnt, true); set(cnt, "")
                        }
                    }
                    "range_unit" -> {
                        val m = RANGE_UNIT_SPLIT.matchEntire(e)!!
                        val a = m.g(1); val sep = m.g(2); val b = m.g(3); val u = asciiLower(m.g(4))
                        val joiner = if (sep != "-" || floatLess(a, b)) "에서 " else " "
                        if (u == "°c" || u == "°f" || u == "°") {
                            val prefix = if (u == "°f") "화씨 " else ""
                            val at = if (a.startsWith("-") && u != "°") "영하 " + decimal(a.substring(1)) else decimal(a)
                            val bt = if (b.startsWith("-") && u != "°") "영하 " + decimal(b.substring(1)) else decimal(b)
                            emit("$prefix$at$joiner$bt 도")
                        } else {
                            val sp = T.speedUnits[u]
                            if (sp != null) emit("${sp.first} ${decimal(a)}$joiner${decimal(b)} ${sp.second}")
                            else emit("${decimal(a)}$joiner${decimal(b)} ${T.units[u]}")
                        }
                        set("", "")
                    }
                    "range_percent" -> {
                        val m = RANGE_PCT_SPLIT.matchEntire(e)!!
                        val joiner = if (m.g(2) != "-" || floatLess(m.g(1), m.g(3))) "에서 " else " "
                        val label = if (asciiLower(m.g(4)) == "%p") "퍼센트포인트" else "퍼센트"
                        emit("${decimal(m.g(1))}$joiner${decimal(m.g(3))} $label"); set(label, label)
                    }
                    "range_hangul" -> {
                        val m = RANGE_HANGUL_SPLIT.matchEntire(e)!!
                        val word = m.g(5)
                        val (cnt, tail) = matchCounter(word)
                        val a = m.g(1).replace(",", "")
                        val b = m.g(3).replace(",", "")
                        val ai = smallInt(a)
                        val bi = smallInt(b)
                        val isRange = m.g(2) != "-" || floatLess(a, b)
                        if (cnt.isNotEmpty()) {
                            val stem = stripJosa(prevWord)
                            val next = if (cnt in AMBIGUOUS_COUNTERS) nextHangulWord(source, end) else ""
                            when {
                                !isRange -> emit(sino(a) + " " + formatCounterNumber(m.g(3), cnt, tail, stem, prevCounter, next, right))
                                cnt == "월" && ai in 1..12 && bi in 1..12 -> emit("${MONTHS[ai]}에서 ${MONTHS[bi]}$tail")
                                counterIsNative(cnt, stem, prevCounter, next, right) && ai in 1..99 && bi in 1..99 -> {
                                    val known = T.nativeRanges["$ai-$bi"]
                                    emit(if (known != null) "$known $cnt$tail" else "${nativeNum(ai, true)} ${cnt}에서 ${nativeNum(bi, true)} $cnt$tail")
                                }
                                cnt in COMPOUND_SCALE_COUNTERS -> {
                                    val (sc, un) = COMPOUND_SCALE_COUNTERS.getValue(cnt)
                                    emit("${sino(a)}에서 ${sino(b)}$sc $un$tail")
                                }
                                else -> emit("${sino(a)}에서 ${sino(b)} $cnt$tail")
                            }
                            set(word, cnt)
                        } else {
                            emit("${sino(a)}${if (isRange) "에서 " else " "}${sino(b)} $word"); set(word, "")
                        }
                    }
                    "range_bare" -> {
                        val p = e.split(RANGE_BARE_SEP)
                        emit("${decimal(p[0])}에서 ${decimal(p[1])}"); set("", "")
                    }
                    "ampm_time" -> {
                        val low = asciiLower(e).replace(".", "").replace(" ", "")
                        val ampm = if ("am" in low) "am" else "pm"
                        val clock = low.replaceFirst("am", "").replaceFirst("pm", "")
                        val c = clock.split(':').map { jsNumber(it) }
                        val h = c[0]
                        val mi = if (c.size >= 2) c[1] else 0
                        val s = if (c.size == 3) c[2] else null
                        if (h in 0..24 && mi in 0..59) {
                            emit(readTime(h, mi, s, ampm))
                            val w = if (s != null) "초" else if (mi != 0) "분" else "시"
                            set(w, w)
                        } else {
                            emit(c.joinToString(" 대 ") { sino(it.toString()) }); set("", "")
                        }
                    }
                    "time_or_ratio" -> {
                        val c = e.split(':')
                        if (c.size == 3) {
                            val h = jsNumber(c[0]); val mi = jsNumber(c[1]); val s = jsNumber(c[2])
                            if (c[0].length <= 2 && h in 0..23 && c[1].length == 2 && mi in 0..59) { emit(readTime(h, mi, s)); set("초", "초") }
                            else { emit(c.joinToString(" 대 ") { sino(it) }); set("", "") }
                        } else {
                            val a = jsNumber(c[0]); val b = jsNumber(c[1])
                            val clock = c[0].length <= 2 && c[1].length == 2 && a in 0..24 && b in 0..59 && (a < 24 || b == 0) && stripJosa(prevWord) !in RATIO_PREV
                            if (clock) { emit(readTime(a, b)); val w = if (b != 0) "분" else "시"; set(w, w) }
                            else { emit("${sino(c[0])} 대 ${sino(c[1])}"); set("", "") }
                        }
                    }
                    "money" -> { emit(readMoney(e)); set("", "") }
                    "fraction" -> { emit(readFraction(e)); set("", "") }
                    "percent" -> {
                        val w = if (asciiLower(e).endsWith("%p")) { emit(decimal(jsTrim(e.dropLast(2))) + " 퍼센트포인트"); "퍼센트포인트" }
                        else { emit(decimal(jsTrim(e.dropLast(1))) + " 퍼센트"); "퍼센트" }
                        set(w, w)
                    }
                    "temp" -> { val m = UNIT_SPLIT.matchEntire(e)!!; emit(readTemp(m.g(1), m.g(3))); set("도", "도") }
                    "unit" -> {
                        val m = UNIT_SPLIT.matchEntire(e)!!
                        val num = m.g(1); val space = m.g(2); val u = m.g(3)
                        val low = asciiLower(u)
                        val sp = T.speedUnits[low]
                        val r = right.firstOrNull()
                        when {
                            sp != null -> emit("${sp.first} ${decimal(num)} ${sp.second}")
                            u in setOf("in", "l", "a", "v", "w") && space.isNotEmpty() &&
                                (r != null && (r in 'A'..'Z' || r in 'a'..'z') || u == "a" || u == "v" || u == "w") -> emit(decimal(num) + " " + readLatinToken(u))
                            else -> emit(decimal(num) + " " + T.units[low])
                        }
                        set("", "")
                    }
                    "num_hangul" -> {
                        val m = NUM_HANGUL_SPLIT.matchEntire(e)!!
                        val num = m.g(1); val space = m.g(2); val word = m.g(3)
                        val (cnt, tail) = matchCounter(word)
                        if (cnt.isNotEmpty()) {
                            val next = if (cnt in AMBIGUOUS_COUNTERS) nextHangulWord(source, end) else ""
                            emit(formatCounterNumber(num, cnt, tail, stripJosa(prevWord), prevCounter, next, right)); set(word, cnt)
                        } else {
                            val digits = isDigitsOnly(num) && (num.length > 1 && num[0] == '0' || stripJosa(prevWord) in ID_PREV)
                            emit(if (digits) digitsPhone(num) else decimal(num))
                            if (space.isNotEmpty() || !JOSA_RE.matches(word)) hadSpace = true
                            emit(word, true); set(word, "")
                        }
                    }
                    "number" -> {
                        val digits = isDigitsOnly(e) && (e.length > 1 && e[0] == '0' || stripJosa(prevWord) in ID_PREV)
                        emit(if (digits) digitsPhone(e) else decimal(e)); set("", "")
                    }
                    "abbrev" -> {
                        val key = asciiLower(e.dropLast(1))
                        val said = T.abbreviations[key]
                        emit(said)
                        val stop = (key == "etc" || key == "p" || key == "pp") && jsTrim(source.substring(end)).isEmpty()
                        if (stop) emit(".", false, true)
                        set(said ?: "", "", stop)
                    }
                    "initialism" -> { emit(spellLatin(e.replace(".", ""))); set("", "") }
                    "amp_latin" -> { emit(e.split('&').joinToString(" 앤드 ") { readLatinToken(it) }); set("", "") }
                    "latin_word" -> {
                        val v = if (ASCII_UPPER_RE.matches(e)) romanValue(e) else 0
                        val heading = v in 1..39 && prevPunct && right == "." && (end + 1 >= source.length || source[end + 1] == ' ')
                        val context = v > 0 && stripJosa(prevWord) in ROMAN_PREV
                        emit(if (heading || context) sino(v.toString()) else readLatinToken(e)); set("", "")
                    }
                    "hangul" -> { emit(e, true); set(e, "") }
                    "pause" -> {
                        if (output.isEmpty() || output.last() != "—") output += "—"
                        hadSpace = true; prevWasHangul = false; set("", "", true)
                    }
                    "middot" -> {
                        if (output.isNotEmpty() && !ENDS.contains(lastChar(output.last()))) output[output.lastIndex] += ","
                        hadSpace = true; prevWasHangul = false; set("", "")
                    }
                    else -> when {
                        ",.?!;:".contains(e) -> {
                            if (output.isNotEmpty() && !((e == "," || e == ".") && lastChar(output.last()) == e)) output[output.lastIndex] += e
                            hadSpace = true; prevWasHangul = false
                            if (".?!:".contains(e)) prevPunct = true
                        }
                        e == "-" && left == " " && right == " " -> {
                            if (output.isEmpty() || output.last() != "—") output += "—"
                            hadSpace = true; prevWasHangul = false; prevPunct = true
                        }
                        SYM_MAP[e] != null -> { emit(SYM_MAP[e]); set("", "") }
                        else -> { hadSpace = true; prevWasHangul = false }
                    }
                }
            }
            return output.joinToString(" ")
        }
    }

    private val NUMERIC = setOf("number", "unit", "percent", "fraction", "money", "num_hangul", "temp")
}
