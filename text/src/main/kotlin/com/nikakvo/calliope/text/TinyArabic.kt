// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Arabic rules of the TinyVoca voice, ported from https://huggingface.co/oddadmix/tiny-voca-arabic-v2.1
// (front end ar-1, Apache License 2.0). The vowel marks come from the model CATT
// (https://github.com/abjadai/catt, Apache License 2.0), which is downloaded with the voice.
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

internal class TinyArabic(private val data: TinyData) : TinyFrontend(TinyTables.ar) {
    /** A letter with its marks. */
    private class Letter(val c: Char, val marks: MutableSet<Char>)

    /** A word ready to be joined to its neighbours. [wasl]: starts with an alif that is silent inside a phrase. */
    private class Word(val bare: String, val sounds: MutableList<String>, val wasl: Boolean)

    private val known = object : LinkedHashMap<String, IntArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, IntArray>) = size > 200
    }

    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        for ((phrase, mark) in phrases(ArabicNormalizer.normalize(text))) {
            val words = marked(phrase)
            for ((sounds, stressed) in sounds(words)) {
                if (out.lastIsSound()) out.add(SP)
                sounds.forEachIndexed { i, s -> out.add(s, if (i == stressed) 1 else 0) }
            }
            if (mark != null && (out.size == 0 || out.name(out.size - 1) !in MARKS.values)) out.add(MARKS.getValue(mark))
        }
        return out
    }

    /** The phrases between pauses, each with the mark that closes it. */
    private fun phrases(text: String): List<Pair<String, Char?>> {
        val s = spaces.replace(hyphen.replace(quotes.replace(Unicode.normalize(text, Form.NFC).replace("\u0640", ""), " "), " "), " ")
        val out = ArrayList<Pair<String, Char?>>()
        var at = 0
        while (at < s.length) {
            var end = at
            while (end < s.length && s[end] !in MARKS) end++
            val phrase = s.substring(at, end).trim()
            if (phrase.isNotEmpty()) out += phrase to s.getOrNull(end)
            while (end < s.length && s[end] in MARKS) end++
            at = end
        }
        return out
    }

    /** The words of [phrase] with all vowel marks: those in the text stay, the model adds the others. */
    private fun marked(phrase: String): List<List<Letter>> {
        val words = ArrayList<List<Letter>>()
        var cur = ArrayList<Letter>()
        for (c in phrase) {
            val l = if (c == '\u0671') '\u0627' else c
            if (l in MARK_SIGNS) cur.lastOrNull()?.marks?.add(l)
            else if (l in LETTERS && l != ' ') cur.add(Letter(l, HashSet()))
            else if (cur.isNotEmpty()) { words += cur; cur = ArrayList() }
        }
        if (cur.isNotEmpty()) words += cur
        // The model reads a limited number of letters at once
        var from = 0
        while (from < words.size) {
            var to = from
            var n = 0
            while (to < words.size && (to == from || n + words[to].size < MAX_LETTERS)) n += words[to++].size + 1
            predict(words.subList(from, to))
            from = to
        }
        return words
    }

    private fun predict(words: List<List<Letter>>) {
        val line = words.joinToString(" ") { w -> String(CharArray(w.size) { w[it].c }) }.take(MAX_INPUT)
        val answer = known.getOrPut(line) {
            val ids = LongArray(line.length + 2) { if (it == 0) 1L else if (it > line.length) 2L else LETTERS.indexOf(line[it - 1]) + 3L }
            data.logits("g2p", ids).let { a -> IntArray(a.size) { a[it].toInt() } }
        }
        var at = 0
        for (w in words) {
            for ((i, l) in w.withIndex()) {
                val own = l.marks
                // The sign of "-an" stands on the letter before the silent alif or on the alif itself
                if (l.c in "\u0627\u0649" && i > 0 && own.remove(FATHATAN)) {
                    w[i - 1].marks.removeAll(VOCALIC)
                    w[i - 1].marks.add(FATHATAN)
                }
                val guess = PREDICTED.getOrNull((answer.getOrNull(at++) ?: 0) - 3).orEmpty()
                val silent = l.c in "\u0627\u0649" && i > 0 && FATHATAN in w[i - 1].marks
                if (own.none { it in VOCALIC || it == DAGGER } && !silent) own.addAll(guess.toList())
                if (SHADDA in own) own.remove(SUKUN)
                if (DAGGER in own) own.remove(FATHA)
            }
            at++
        }
    }

    /** The sounds of the words of a phrase, each with the place of its stressed vowel (-1 = none). */
    private fun sounds(phrase: List<List<Letter>>): List<Pair<List<String>, Int>> {
        val words = phrase.mapIndexed { i, w -> word(w, i == 0, i == phrase.lastIndex) }
        // A silent alif shortens the long vowel before it; after a consonant comes a helping vowel
        for (i in 1 until words.size) {
            val prev = words[i - 1].sounds
            if (!words[i].wasl || prev.isEmpty()) continue
            val last = prev.last()
            if (last in LONG) prev[prev.lastIndex] = last.dropLast(1)
            else if (last !in table.vowels) prev += if (words[i - 1].bare in WITH_U) "u" else if (words[i - 1].bare == "من") "a" else "i"
        }
        for (i in 1 until words.size) if (words[i].bare == "الله" && words[i - 1].sounds.lastOrNull() == "i")
            words[i].sounds.replaceAll { if (it == "lˤ") "l" else it }
        return words.filter { it.sounds.isNotEmpty() }.map { w -> backed(w.sounds).let { it to stressed(it) } }
    }

    private fun word(letters: List<Letter>, first: Boolean, last: Boolean): Word {
        val bare = String(CharArray(letters.size) { letters[it].c })
        LEXICON[bare]?.let { s ->
            val article = bare.startsWith("ال")
            return Word(bare, (if (article && !first) s.drop(2) else s).toMutableList(), article)
        }
        val out = ArrayList<String>()
        val n = letters.size
        fun c(i: Int) = letters[i].c
        fun m(i: Int) = letters[i].marks
        fun short(i: Int, default: String) = m(i).firstNotNullOfOrNull { SHORT[it] } ?: default
        var wasl = false
        var i = 0
        // "and", "with", "like" before the article
        val prefixed = n > 2 && c(0) in "وفبك" && c(1) == 'ا' && c(2) == 'ل'
        if (prefixed) i = 1
        val contracted = !prefixed && n > 2 && c(0) == 'ل' && c(1) == 'ل' && SUKUN !in m(0)
        if (contracted) { out += "l"; out += "i"; i = 1 }
        if (prefixed) { out += CONSONANTS.getValue(c(0)); out += short(0, if (c(0) == 'ب') "i" else "a") }
        // A verb like التقى: its l is spoken
        val verb = !contracted && i < n - 2 && c(i) == 'ا' && c(i + 1) == 'ل' && SUKUN in m(i + 1) && c(i + 2) in SUN && c(i + 2) != 'ل' && SHADDA !in m(i + 2)
        if (verb) {
            wasl = true
            if (first && !prefixed) { out += "ʔ"; out += "i" }
            i++
        } else if (!contracted && i < n - 1 && c(i) == 'ا' && c(i + 1) == 'ل') {
            if (!prefixed) {
                wasl = true
                if (first) { out += "ʔ"; out += "a" }
            }
            i++
            if (i + 1 < n && c(i + 1) in SUN) {
                i++
                if (c(i) != 'ل') m(i).add(SHADDA)
            } else { out += "l"; i++ }
        } else if (contracted) {
            i = 2
            if (c(2) in SUN && c(2) != 'ل') m(2).add(SHADDA) else out += "l"
        } else if (i == 0 && n > 0 && c(0) == 'ا') {
            wasl = true
            if (first) { out += "ʔ"; out += short(0, "i") }
            i = 1
        }
        while (i < n) {
            letter(letters, i, last, out)
            i++
        }
        return Word(bare, out, wasl)
    }

    private fun letter(letters: List<Letter>, i: Int, pause: Boolean, out: MutableList<String>) {
        val c = letters[i].c
        val marks = letters[i].marks
        val end = i == letters.lastIndex
        val before = out.lastOrNull().orEmpty()
        if (c == 'ا') {
            if (before == "a") out[out.lastIndex] = "aː"
            else if (end && i > 0 && letters[i - 1].c == 'و') Unit // silent behind the ending of a plural
            else if (i > 0 && FATHATAN in letters[i - 1].marks) Unit
            else out += "aː"
            return
        }
        if (c == 'آ') { out += "ʔ"; out += "aː"; return }
        if (c == 'ى') {
            when (before) {
                "a" -> out[out.lastIndex] = "aː"
                "i" -> out[out.lastIndex] = "iː"
                else -> if (i == 0 || FATHATAN !in letters[i - 1].marks) out += "aː" // the original says it twice in "هدًى"
            }
            return
        }
        if (c in "وي" && marks.none { it in SHORT || it in TANWEEN || it == SHADDA }) {
            val v = if (c == 'و') "u" else "i"
            if (before == v) { out[out.lastIndex] = v + "ː"; return }
            if (before.isEmpty() && marks.isEmpty()) { out += v + "ː"; return }
        }
        if (c == 'ة' && pause) return
        val consonant = CONSONANTS[c] ?: return
        out += consonant
        if (c in "أإ" && marks.none { it in SHORT || it in TANWEEN || it == SUKUN } && !end && letters[i + 1].c !in "اوي") marks.add(if (c == 'إ') KASRA else FATHA)
        if (SHADDA in marks) out += consonant
        if (DAGGER in marks) out += "aː"
        val an = marks.firstNotNullOfOrNull { TANWEEN[it] }
        val v = marks.firstNotNullOfOrNull { SHORT[it] }
        if (an != null) {
            if (!pause) { out += an; out += "n" } else if (an == "a" && c != 'ة') out += "aː"
        } else if (v != null && !(end && pause)) out += v
    }

    /** a next to a dark consonant, or behind x, ɣ and r, is a back vowel. */
    private fun backed(s: List<String>): List<String> {
        val out = s.toMutableList()
        for (i in out.indices) {
            if (out[i] != "a" && out[i] != "aː") continue
            val before = out.getOrNull(i - 1)
            if (before in DARK || before in BACKING || out.getOrNull(i + 1) in DARK) out[i] = if (out[i] == "a") "ɑ" else "ɑː"
        }
        return out
    }

    /** By the weight of the last three syllables. */
    private fun stressed(s: List<String>): Int {
        val at = s.indices.filter { s[it] in table.vowels }
        if (at.isEmpty()) return -1
        val weight = at.mapIndexed { i, k ->
            val coda = (if (i + 1 < at.size) at[i + 1] - k - 2 else s.size - k - 1).coerceAtLeast(0)
            val long = s[k] in LONG
            if (!long && coda == 0) 1 else if ((if (long) 1 else 0) + coda == 1) 2 else 3
        }
        val n = at.size
        return if (n == 1 || weight[n - 1] == 3) at[n - 1] else if (weight[n - 2] >= 2 || n == 2) at[n - 2] else at[n - 3]
    }

    private companion object {
        const val MAX_LETTERS = 400
        const val MAX_INPUT = 1000

        /** Letters of the model in its order; the first has the number 3. */
        const val LETTERS = " شؤءذإأاضعحصطىظبدفغهجكلمنةقرستثوخيزآئ"
        const val FATHA = '\u064E'
        const val DAMMA = '\u064F'
        const val KASRA = '\u0650'
        const val SUKUN = '\u0652'
        const val SHADDA = '\u0651'
        const val FATHATAN = '\u064B'
        const val DAMMATAN = '\u064C'
        const val KASRATAN = '\u064D'
        const val DAGGER = '\u0670'

        /** Answers of the model from number 3 on. */
        val PREDICTED = listOf(
            "", "$SHADDA$DAMMA", "$SHADDA$DAMMATAN", "$SHADDA$FATHA", "$SHADDA$FATHATAN", "$SHADDA$KASRA", "$SHADDA$KASRATAN",
            "$FATHATAN", "$KASRATAN", "$DAMMATAN", "$FATHA", "$KASRA", "$SUKUN", "$DAMMA", "$SHADDA",
        )
        val SHORT = mapOf(FATHA to "a", DAMMA to "u", KASRA to "i")
        val TANWEEN = mapOf(FATHATAN to "a", DAMMATAN to "u", KASRATAN to "i")
        val VOCALIC = SHORT.keys + TANWEEN.keys + SUKUN
        val MARK_SIGNS = VOCALIC + SHADDA + DAGGER
        const val SUN = "تثدذرزسشصضطظلن"
        val DARK = setOf("sˤ", "dˤ", "tˤ", "ðˤ", "q", "lˤ")
        val BACKING = setOf("x", "ɣ", "r")
        val LONG = setOf("aː", "iː", "uː", "ɑː")
        val WITH_U = setOf("هم", "أنتم", "لكم", "عليهم", "بكم", "منهم")
        val CONSONANTS = ("ء=ʔ أ=ʔ إ=ʔ ؤ=ʔ ئ=ʔ ب=b ت=t ث=θ ج=dʒ ح=ħ خ=x د=d ذ=ð ر=r ز=z س=s ش=ʃ ص=sˤ ض=dˤ ط=tˤ ظ=ðˤ ع=ʕ غ=ɣ ف=f ق=q ك=k ل=l م=m ن=n ه=h " +
            "و=w ي=j ة=t").split(' ').associate { it[0] to it.substring(2) }
        val MARKS = mapOf(
            '\u060C' to ",", ',' to ",", '.' to ".", '\u061F' to "?", '?' to "?", '!' to "!", ':' to ":", ';' to ";", '\u061B' to ";", '\u2026' to "\u2026",
        )
        val quotes = Regex("[\"'\u00AB\u00BB\u201C\u201D()\\[\\]{}<>*_~`]")
        val hyphen = Regex("\\s*-\\s*")
        val spaces = Regex("\\s+")
        private val sound = Regex("dʒ|sˤ|dˤ|tˤ|ðˤ|lˤ|[a-zʔʕħθðʃɣχ]ː?")

        /** Words written without their long vowel, other irregular ones, and the English names of letters. */
        val LEXICON: Map<String, List<String>> = ("هذا=haːðaː هذه=haːðihi هذان=haːðaːni هذين=haːðajni هؤلاء=haːʔulaːʔi ذلك=ðaːlika ذلكم=ðaːlikum تلك=tilka لكن=laːkin " +
            "لكنه=laːkinnahu لكنها=laːkinnahaː لكنني=laːkinnaniː لكني=laːkinniː أولئك=ʔulaːʔika هكذا=haːkaðaː الله=ʔallˤaːh والله=wallˤaːhi بالله=billaːhi " +
            "لله=lillaːhi الرحمن=ʔarraħmaːn إله=ʔilaːh طه=tˤaːhaː داود=daːwuːd عمرو=ʕamr مئة=miʔa مائة=miʔa إيه=ʔiːh إي=ʔiː إين=ʔin إم=ʔim إل=ʔil إس=ʔis إف=ʔif " +
            "إتش=ʔitʃ آر=ʔaːr إكس=ʔiks زد=zid دبليو=dabaljuː كيو=kjuː جاي=dʒaːj آي=ʔaːj واي=waːj يو=juː بي=biː تي=tiː دي=diː سي=siː جي=dʒiː كي=kiː")
            .split(' ').associate { e -> e.substringBefore('=') to sound.findAll(e.substringAfter('=')).map { it.value }.toList() }
    }
}

/** Numbers, short forms and Latin words in Arabic words. */
internal object ArabicNormalizer {
    private val ONES = "صفر واحد اثنان ثلاثة أربعة خمسة ستة سبعة ثمانية تسعة".split(' ')
    private val TEENS = "عشرة|أحد عشر|اثنا عشر|ثلاثة عشر|أربعة عشر|خمسة عشر|ستة عشر|سبعة عشر|ثمانية عشر|تسعة عشر".split('|')
    private val TENS = "  عشرون ثلاثون أربعون خمسون ستون سبعون ثمانون تسعون".split(' ')
    private val HUNDREDS = " مائة مئتان ثلاثمائة أربعمائة خمسمائة ستمائة سبعمائة ثمانمائة تسعمائة".split(' ')
    private class Scale(val value: Long, val one: String, val two: String, val few: String)
    private val SCALES = listOf(Scale(1_000_000_000, "مليار", "ملياران", "مليارات"), Scale(1_000_000, "مليون", "مليونان", "ملايين"), Scale(1000, "ألف", "ألفان", "آلاف"))
    private val HOURS = "|الواحدة|الثانية|الثالثة|الرابعة|الخامسة|السادسة|السابعة|الثامنة|التاسعة|العاشرة|الحادية عشرة|الثانية عشرة".split('|')
    private val MONTHS = "يناير فبراير مارس أبريل مايو يونيو يوليو أغسطس سبتمبر أكتوبر نوفمبر ديسمبر".split(' ')

    private fun below1000(n: Int): String {
        val out = ArrayList<String>()
        if (n >= 100) out += HUNDREDS[n / 100]
        val r = n % 100
        if (r in 1..9) out += ONES[r]
        else if (r in 10..19) out += TEENS[r - 10]
        else if (r > 0) out += if (r % 10 > 0) "${ONES[r % 10]} و${TENS[r / 10]}" else TENS[r / 10]
        return out.joinToString(" و")
    }

    fun words(n: Long): String {
        if (n == 0L) return ONES[0]
        if (n >= 1_000_000_000_000) return n.toString().map { ONES[it - '0'] }.joinToString(" ")
        val out = ArrayList<String>()
        var rest = n
        for (s in SCALES) {
            val k = (rest / s.value).toInt()
            rest %= s.value
            when {
                k == 0 -> {}
                k == 1 -> out += s.one
                k == 2 -> out += s.two
                k <= 10 -> out += "${below1000(k)} ${s.few}"
                else -> out += "${below1000(k)} ${s.one}"
            }
        }
        if (rest > 0) out += below1000(rest.toInt())
        return out.joinToString(" و")
    }

    private fun number(digits: String): String = digits.trimStart('0').let { d ->
        if (d.length > 12) d.map { ONES[it - '0'] }.joinToString(" ") else words(d.ifEmpty { "0" }.toLong())
    }

    /** A counted thing: one, two, three to ten, eleven to ninety-nine, hundreds. */
    private class Unit(val one: String, val two: String, val few: String, val many: String)

    private fun unit(s: String) = s.split('|').let { Unit(it[0], it[1], it[2], it[3]) }

    private fun counted(digits: String, u: Unit): String {
        if (digits.any { it == '.' || it == ',' }) return "$digits ${u.one}"
        val n = digits.takeIf { it.length < 13 }?.toLong() ?: return "$digits ${u.one}"
        val r = (n % 100).toInt()
        return when {
            n == 1L -> u.one + if (u.one.substringBefore(' ').endsWith("ة")) " واحدة" else " واحد"
            n == 2L -> u.two
            r in 3..10 -> "$digits ${u.few}"
            r in 11..99 -> "$digits ${u.many}"
            else -> "$digits ${u.one}"
        }
    }

    private val MONEY = mapOf(
        "$" to unit("دولار|دولاران|دولارات|دولارا"), "\u20AC" to unit("يورو|يورو|يورو|يورو"), "\u00A3" to unit("جنيه|جنيهان|جنيهات|جنيها"),
    )
    private val UNITS = mapOf(
        "km" to unit("كيلومتر|كيلومتران|كيلومترات|كيلومترا"), "كم" to unit("كيلومتر|كيلومتران|كيلومترات|كيلومترا"),
        "cm" to unit("سنتيمتر|سنتيمتران|سنتيمترات|سنتيمترا"), "سم" to unit("سنتيمتر|سنتيمتران|سنتيمترات|سنتيمترا"),
        "mm" to unit("مليمتر|مليمتران|مليمترات|مليمترا"), "ملم" to unit("مليمتر|مليمتران|مليمترات|مليمترا"), "مم" to unit("مليمتر|مليمتران|مليمترات|مليمترا"),
        "kg" to unit("كيلوغرام|كيلوغرامان|كيلوغرامات|كيلوغراما"), "كجم" to unit("كيلوغرام|كيلوغرامان|كيلوغرامات|كيلوغراما"), "كغ" to unit("كيلوغرام|كيلوغرامان|كيلوغرامات|كيلوغراما"),
        "م" to unit("متر|متران|أمتار|مترا"),
        "كم\u00B2" to unit("كيلومتر مربع|كيلومتران مربعان|كيلومترات مربعة|كيلومترا مربعا"), "km\u00B2" to unit("كيلومتر مربع|كيلومتران مربعان|كيلومترات مربعة|كيلومترا مربعا"),
        "م\u00B2" to unit("متر مربع|متران مربعان|أمتار مربعة|مترا مربعا"), "م\u00B3" to unit("متر مكعب|متران مكعبان|أمتار مكعبة|مترا مكعبا"),
        "\u00B0C" to unit("درجة مئوية|درجتان مئويتان|درجات مئوية|درجة مئوية"), "\u00B0م" to unit("درجة مئوية|درجتان مئويتان|درجات مئوية|درجة مئوية"),
        "\u00B0" to unit("درجة|درجتان|درجات|درجة"),
    )

    private const val AR = "\u0621-\u064A"
    private const val NUM = "[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]+)?"
    private val presentation = Regex("[\uFB50-\uFDFF\uFE70-\uFEFC]")
    private val invisible = Regex("[\u200B\u200D-\u200F\u202A-\u202E\u2060-\u2069\uFEFF]")
    private val rangeDash = Regex("(?<=[0-9]) ?[\u2010-\u2015\u2212-] ?(?=[0-9])")
    private val pauseDash = Regex("(?<=[^\\s\u060C,.:;\u061B!?\u061F]) +[\u2013\u2014-]+ +(?=\\S)")
    private val date = Regex("(?<![0-9/.-])([0-9]{1,2})([/.-])([0-9]{1,2})\\2([12][0-9]{3})(?![0-9/-])")
    private val isoDate = Regex("(?<![0-9/.-])([12][0-9]{3})([/-])([0-9]{1,2})\\2([0-9]{1,2})(?![0-9/-])")
    private val time = Regex("(?<![0-9:.])([01]?[0-9]|2[0-3]):([0-5][0-9])(?![0-9:])")
    private val oclock = Regex("(?<=الساعة )(1[0-2]|[1-9])(?![0-9.,:/]|-[0-9])")
    private val money = Regex("([$\u20AC\u00A3]) ?($NUM)(?![0-9])|(?<![0-9.,])($NUM) ?([$\u20AC\u00A3])")
    private val units = Regex("(?<![0-9.,A-Za-z])($NUM) ?(كم\u00B2|km\u00B2|م\u00B2|م\u00B3|\u00B0C|\u00B0م|\u00B0|كجم|ملم|كغ|كم|سم|مم|km|cm|mm|kg)(?![A-Za-z$AR])")
    private val metres = Regex("(?<![0-9.,/])([0-9]{1,2}|[0-9]+[.,][0-9]+) ?(م)(?![$AR.])")
    private val beforeChrist = Regex("(?<=[0-9]) ?ق\\. ?م(?![$AR])\\.?")
    private val christian = Regex("(?<=[0-9]{3}) ?م(?![$AR])")
    private val hijri = Regex("(?<=[0-9]) ?هـ?(?![$AR])")
    private val doctor = Regex("(?<![$AR.])(ال)?د\\. ?(?=[$AR]{2})")
    private val etc = Regex("(?<![$AR])(و?)إلخ(?![$AR])\\.?")
    private val latinDigits = Regex("(?<![A-Za-z0-9])[A-Z]+[0-9]+(?![A-Za-z0-9])|(?<![A-Za-z0-9])[0-9]+[A-Z]+(?![A-Za-z0-9])")
    private val betweenKinds = Regex("(?<=[A-Z])(?=[0-9])|(?<=[0-9])(?=[A-Z])")

    /** What the original leaves out or reads wrong, before its own rules. */
    fun improved(text: String): String {
        var s = presentation.replace(text) { Unicode.normalize(it.value, Form.NFKC) }
        s = invisible.replace(s, "")
        s = String(CharArray(s.length) { i ->
            when (s[i]) {
                in '\u06F0'..'\u06F9' -> '0' + (s[i] - '\u06F0')
                in '\u0660'..'\u0669' -> '0' + (s[i] - '\u0660')
                '\u066C' -> ','
                '\u066B' -> '.'
                '\u066A' -> '%'
                '\u067E' -> 'ب'
                '\u06A4' -> 'ف'
                '\u06A9' -> 'ك'
                '\u06CC' -> 'ي'
                '\u0698' -> 'ج'
                '\u06AF' -> 'غ'
                '\u00A0', '\u202F', '\u200C' -> ' '
                else -> s[i]
            }
        }).replace("\u0686", "تش")
        s = etc.replace(s) { "${it.groupValues[1]}إلى آخره" + if (it.range.last == s.lastIndex) "." else "" }
        s = doctor.replace(s) { "${it.groupValues[1]}دكتور " }
        s = rangeDash.replace(s, "-")
        if (s.any { it in '0'..'9' }) {
            fun day(m: MatchResult, d: String, month: String, year: String) =
                if (month.toInt() in 1..12 && d.toInt() in 1..31) "${d.toInt()} ${MONTHS[month.toInt() - 1]} $year" else m.value
            s = date.replace(s) { day(it, it.groupValues[1], it.groupValues[3], it.groupValues[4]) }
            s = isoDate.replace(s) { day(it, it.groupValues[4], it.groupValues[3], it.groupValues[1]) }
            s = time.replace(s) { clock(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
            s = oclock.replace(s) { HOURS[it.value.toInt()] }
            s = money.replace(s) { m -> counted(m.groupValues[2] + m.groupValues[3], MONEY.getValue(m.groupValues[1] + m.groupValues[4])) }
            s = units.replace(s) { counted(it.groupValues[1], UNITS.getValue(it.groupValues[2])) }
            s = beforeChrist.replace(s) { " قبل الميلاد" + if (it.range.last == s.lastIndex && it.value.endsWith('.')) "." else "" }
            s = christian.replace(s, " ميلادية")
            s = hijri.replace(s, " هجرية")
            s = metres.replace(s) { counted(it.groupValues[1], UNITS.getValue("م")) }
            s = latinDigits.replace(s) { betweenKinds.replace(it.value, " ") }
        }
        return pauseDash.replace(s, "\u060C ")
    }

    private fun clock(h: Int, m: Int): String {
        val hour = if (h == 0) HOURS[12] else if (h <= 12) HOURS[h] else HOURS[h - 12]
        return hour + when (m) {
            0 -> ""
            15 -> " والربع"
            30 -> " والنصف"
            else -> " و" + if (m == 1) "دقيقة" else if (m == 2) "دقيقتان" else words(m.toLong()) + if (m <= 10) " دقائق" else " دقيقة"
        } + if (h > 12) " مساء" else ""
    }

    private val LETTER_NAMES = "إيه بي سي دي إي إف جي إتش آي جاي كي إل إم إين أو بي كيو آر إس تي يو في دبليو إكس واي زد".split(' ')
    private val OWN_NAMES = ("ا=ألف أ=ألف إ=ألف ب=باء ت=تاء ث=ثاء ج=جيم ح=حاء خ=خاء د=دال ذ=ذال ر=راء ز=زاي س=سين ش=شين ص=صاد ض=ضاد ط=طاء ظ=ظاء ع=عين غ=غين " +
        "ف=فاء ق=قاف ك=كاف ل=لام م=ميم ن=نون ه=هاء و=واو ي=ياء").split(' ').associate { it[0] to it.substring(2) }
    private val PAIRS = "sh=ش ch=تش th=ث ph=ف gh=غ kh=خ oo=و ee=ي ou=و ck=ك qu=كو".split(' ').map { it.take(2) to it.drop(3) }
    private val GRAPHS = "a=ا b=ب c=ك d=د e=ي f=ف g=غ h=ه i=ي j=ج k=ك l=ل m=م n=ن o=و p=ب q=ك r=ر s=س t=ت u=و v=ف w=و x=كس y=ي z=ز"
        .split(' ').associate { it[0] to it.drop(2) }
    private val initial = Regex("(?<![\\p{L}\\p{N}_\u064B-\u0652])([$AR])\\.(?=\\s|$)")
    private val joined = Regex("(?<=\\p{L}{2})-(?=[0-9])")
    private val range = Regex("(?<=[0-9])\\s?-\\s?(?=[0-9])")
    private val version = Regex("(?<![0-9.])([0-9]+(?:\\.[0-9]+)+)([A-Za-z]{1,2})?(?![0-9])")
    private val latin = Regex("([$AR]{0,2})(?<![A-Za-z])([A-Za-z][A-Za-z0-9]*)")
    private val acronym = Regex("[A-Z]{2,6}s?")
    private val numbers = Regex("(-?)([0-9]{1,3}(?:[,\u066C][0-9]{3})+|[0-9]+)(?:[.\u066B]([0-9]+))?(\\s*[%\u066A])?")
    private val blanks = Regex("[ \\t]+")

    private fun spell(s: String) = s.uppercase().filter { it in 'A'..'Z' }.map { LETTER_NAMES[it - 'A'] }.joinToString(" ")

    private fun letters(word: String): String {
        val w = word.lowercase()
        val out = StringBuilder()
        var i = 0
        while (i < w.length) {
            val pair = PAIRS.firstOrNull { w.startsWith(it.first, i) }
            if (pair != null) { out.append(pair.second); i += 2; continue }
            val c = w[i++]
            if (c == 'e' && i == w.length && w.length > 2) continue
            if (c in "ei" && i > 1 && i < w.length) out.append('ي')
            else if (c in "aeiou" && i == 1) out.append(when (c) { 'a' -> "ا"; 'e', 'i' -> "إ"; else -> "أو" })
            else out.append(GRAPHS[c] ?: "")
        }
        return out.toString()
    }

    /** The rules of the original. */
    fun original(text: String): String {
        var s = String(CharArray(text.length) { i ->
            when (text[i]) {
                in '\u06F0'..'\u06F9' -> '0' + (text[i] - '\u06F0')
                in '\u0660'..'\u0669' -> '0' + (text[i] - '\u0660')
                else -> text[i]
            }
        })
        s = initial.replace(s) { OWN_NAMES[it.groupValues[1][0]] ?: it.groupValues[1] }
        s = joined.replace(s, " ")
        s = range.replace(s, " إلى ")
        s = version.replace(s) { m ->
            val (parts, end) = m.destructured
            if (end.isEmpty() && parts.count { it == '.' } < 2) m.value
            else " " + parts.split('.').joinToString(" نقطة ") { number(it) } + (if (end.isEmpty()) "" else " " + spell(end)) + " "
        }
        s = latin.replace(s) { m ->
            val (before, word) = m.destructured
            val body = if (acronym.matches(word) || word.length <= 8 && word.any { it in '0'..'9' }) spell(word) else if (word.length == 1) spell(word) else letters(word)
            "$before $body "
        }
        s = numbers.replace(s) { m ->
            val (minus, whole, part, percent) = m.destructured
            var n = number(whole.filter { it in '0'..'9' })
            if (part.isNotEmpty()) n += " فاصلة " + if (part[0] == '0') part.map { ONES[it - '0'] }.joinToString(" ") else number(part)
            if (minus.isNotEmpty()) n = "سالب $n"
            if (percent.isNotEmpty()) n += " في المائة"
            " $n "
        }
        return blanks.replace(s, " ").trim()
    }

    /** "و 30": the word for "and" and other short prefixes belong to the number behind them. */
    private val prefix = Regex("(?<![$AR\u064B-\u0652])([وفبلك])(?=[0-9]+(?![0-9.,]*[A-Za-z]))")

    fun normalize(text: String): String = original(prefix.replace(improved(text)) { it.value + JOIN }).replace("$JOIN ", "").replace(JOIN, "")

    private const val JOIN = "\uE000"
}
