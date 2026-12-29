// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Japanese pronunciation of the TinyVoca voice, ported from g2p.js of Pocket Voices by datmt
// (https://huggingface.co/datmt24/pocket-voices, Apache License 2.0). The words come from UniDic
// by the UniDic Consortium (BSD License).
package com.nikakvo.calliope.text

/**
 * Words with their reading, accent, kind and cost: tiny/ja/words.txt, made by ja_tables.py of the test harness.
 * Sorted lines "<shared>rest:<shared>reading:accent kind cost"; shared = letters taken over from the line before
 * (base 36), no reading = the word itself in katakana. Every [BLOCK]-th line shares nothing, so the file is
 * searched in place and never unpacked: 322 thousand words in 5 MB.
 */
internal class JapaneseWords(private val data: ByteArray) {
    /** [accent]: the mora after which the voice falls, 0 = it does not, -1 = not known. */
    class Entry(val reading: String, val accent: Int, val kind: Char, val cost: Int)

    private val blocks: IntArray

    init {
        val starts = ArrayList<Int>()
        var line = 0
        var at = 0
        while (at < data.size) {
            if (line++ % BLOCK == 0) starts += at
            while (data[at] != LF) at++
            at++
        }
        blocks = starts.toIntArray()
    }

    /** Reads the lines of one block one after the other. */
    private inner class Reader(var at: Int) {
        var word = ""
        private var reading = ""
        private var readingAt = 0
        private var end = 0

        fun next(): Boolean {
            if (at >= data.size) return false
            var colon = at
            while (data[colon] != COLON) colon++
            word = word.substring(0, digit(at)) + String(data, at + 1, colon - at - 1, Charsets.UTF_8)
            readingAt = colon + 1
            colon = readingAt
            while (data[colon] != COLON) colon++
            if (colon > readingAt) reading = reading.substring(0, digit(readingAt)) + String(data, readingAt + 1, colon - readingAt - 1, Charsets.UTF_8)
            end = colon + 1
            own = colon > readingAt
            at = end
            while (data[at] != LF) at++
            at++
            return true
        }

        private var own = false

        fun entry(): Entry {
            val last = at - 2 // cost, before it the kind
            return Entry(if (own) reading else JapaneseSounds.katakana(word), if (last - 1 > end) digit(end) else -1, data[last - 1].toInt().toChar(), data[last] - '0'.code)
        }
    }

    private fun digit(at: Int) = data[at].let { if (it <= '9'.code) it - '0'.code else it - 'a'.code + 10 }

    /** The words that begin [text] at [from]: length to entry, up to [max] letters. */
    fun startingAt(text: String, from: Int, max: Int): Map<Int, Entry> {
        val out = HashMap<Int, Entry>()
        for (n in 1..minOf(max, text.length - from)) {
            val key = text.substring(from, from + n)
            // The last block that does not begin after the key
            var lo = 0
            var hi = blocks.size - 1
            while (lo < hi) {
                val mid = (lo + hi + 1) ushr 1
                val r = Reader(blocks[mid]).also { it.next() }
                if (r.word <= key) lo = mid else hi = mid - 1
            }
            val r = Reader(blocks[lo])
            var longer = false
            while (r.next()) {
                if (r.word < key) continue
                if (r.word == key) { out[n] = r.entry(); if (r.next()) longer = r.word.startsWith(key) } else longer = r.word.startsWith(key)
                break
            }
            if (!longer) break // no word begins like this, so no longer one either
        }
        return out
    }

    companion object {
        const val BLOCK = 32
        private const val LF = '\n'.code.toByte()
        private const val COLON = ':'.code.toByte()
    }
}

/** Standard Tokyo pronunciation with its pitch: 1 = high, 2 = low. */
internal class JapaneseSounds(private val words: JapaneseWords) {
    /** One mora: its [sounds], the [pitch]. */
    class Mora(val sounds: MutableList<String>, val pitch: Int)

    private class Word(var text: String, var reading: String, var accent: Int, var kind: Char, val unknown: Boolean)

    /** A String is a pause, a list of morae one accent phrase. */
    fun read(spoken: String): List<Any> {
        val out = ArrayList<Any>()
        val runs = ArrayList<String>()
        val run = StringBuilder()
        fun endRun() { if (run.isNotEmpty()) { runs += run.toString(); run.clear() } }
        fun endClause() {
            endRun()
            if (runs.isEmpty()) return
            val clause = runs.map(::cut)
            context(clause)
            val phrases = phrases(clause)
            for ((i, p) in phrases.withIndex()) realize(p, i == phrases.lastIndex).let { if (it.isNotEmpty()) out.add(it) }
            runs.clear()
        }
        for (ch in spoken) {
            if (isJapanese(ch)) { run.append(ch); continue }
            endRun()
            val mark = MARKS[ch] ?: continue
            endClause()
            out += mark
        }
        endClause()
        return out
    }

    /** The cheapest way to cut [run] into words. */
    private fun cut(run: String): List<Word> {
        val n = run.length
        val cost = IntArray(n + 1) { Int.MAX_VALUE }
        val from = IntArray(n + 1)
        val word = arrayOfNulls<Word>(n + 1)
        cost[0] = 0
        fun offer(i: Int, j: Int, step: Int, w: () -> Word) {
            if (cost[i] + step < cost[j]) { cost[j] = cost[i] + step; from[j] = i; word[j] = w() }
        }
        for (i in 0 until n) {
            if (cost[i] == Int.MAX_VALUE) continue
            val max = minOf(n, i + MAX_WORD)
            val known = words.startingAt(run, i, MAX_WORD)
            for (j in max downTo i + 1) {
                if (j < n && run[j] in NO_BREAK_BEFORE) continue
                val e = known[j - i] ?: continue
                val length = j - i
                val kanji = (i until j).count { isKanji(run[it]) }
                val step = 120 + (if (e.kind == 'P' || e.kind == 'X') minOf(e.cost, 3) else e.cost) * 12 - (length - 1) * 8 +
                    (if (length >= 2 && kanji in 1 until length) -35 else 0) + if (length == 1 && kanji == 1) 28 else 0
                offer(i, j, step) { Word(run.substring(i, j), e.reading, e.accent, e.kind, false) }
            }
            if (isKatakana(run[i])) {
                var k = i + 1
                while (k < max && (isKatakana(run[k]) || run[k] == 'ー')) k++
                if (k > i + 1 && !(k < n && run[k] in NO_BREAK_BEFORE) && k - i !in known) {
                    offer(i, k, 200 + (k - i) * 15) { run.substring(i, k).let { Word(it, longVowels(it), -1, 'N', true) } }
                }
            }
            val ch = run[i]
            if (i + 1 < n && run[i + 1] in NO_BREAK_BEFORE) {
                var k = i + 2
                while (k < n && run[k] in NO_BREAK_BEFORE && k - i < MAX_WORD) k++
                offer(i, k, 250 + (k - i - 1) * 20) {
                    run.substring(i, k).let { Word(it, if (it.none(::isKanji)) longVowels(katakana(it)) else "", -1, 'N', true) }
                }
            } else {
                val kana = isHiragana(ch) || isKatakana(ch) || ch == 'ー'
                offer(i, i + 1, if (kana) 250 else if (ch in REPEATS) 240 else 280) { Word(ch.toString(), if (kana) katakana(ch.toString()) else "", -1, 'N', true) }
            }
        }
        val found = ArrayList<Word>()
        var at = n
        while (at > 0) { found += word[at]!!; at = from[at] }
        val out = ArrayList<Word>()
        for (w in found.asReversed()) {
            val prev = out.lastOrNull()
            if (prev != null && w.unknown && prev.unknown && w.text !in PARTICLES_ALONE && !(w.text.length == 1 && w.text[0] in REPEATS) &&
                !(prev.text.length == 1 && prev.text[0] in REPEATS) && w.text.none(::isKanji) && prev.text.none(::isKanji)
            ) {
                prev.text += w.text
                prev.reading = longVowels(katakana(prev.text))
            } else out += w
        }
        return out
    }

    /** Words whose reading depends on their neighbours. */
    private fun context(clause: List<List<Word>>) {
        val all = clause.flatten()
        val runOf = clause.flatMapIndexed { r, ws -> ws.map { r } }
        for ((k, w) in all.withIndex()) {
            val prev = all.getOrNull(k - 1)
            val prev2 = all.getOrNull(k - 2)
            val next = all.getOrNull(k + 1)
            val next2 = all.getOrNull(k + 2)
            /** The word before it, written together with it. */
            val joined = prev?.takeIf { runOf[k - 1] == runOf[k] }
            fun set(reading: String, accent: Int = w.accent, kind: Char = w.kind) { w.reading = reading; w.accent = accent; w.kind = kind }
            fun near(words: Set<String>) = (maxOf(0, k - 3) until minOf(all.size, k + 4)).any { it != k && all[it].text in words }
            fun Word?.starts(words: List<String>) = this != null && words.any { text.startsWith(it) }
            fun Word?.isOne(vararg words: String) = this != null && text in words
            val hasReading = prev != null && prev.reading.isNotEmpty()
            when (w.text) {
                "々" -> if (hasReading) set(voiced(prev!!.reading), kind = 'S')
                "ゝ", "ヽ" -> if (hasReading) set(prev!!.reading.takeLast(1), kind = 'S')
                "ゞ", "ヾ" -> if (hasReading) set(prev!!.reading.last().let { (VOICED[it] ?: it).toString() }, kind = 'S')
                "を" -> set("オ", kind = 'P')
                "は" -> if (prev != null) set("ワ", kind = 'P') else set("ハ", kind = 'N')
                "へ" -> if (prev != null) set("エ", kind = 'P') else set("ヘ", kind = 'N')
                "人気" -> if (next.isOne("が", "の", "も") && next2 != null) { if (next2.starts(HITOKE_NEXT)) set("ヒトケ", 0) } else if (next.starts(listOf("なく"))) set("ヒトケ", 0)
                "一日" -> set(if (prev != null && prev.text.endsWith("月")) "ツイタチ" else "イチニチ", 4)
                "十分" -> if (prev != null && prev.text.endsWith("時") || next.starts(JUPPUN_NEXT)) set("ジュップン", 1) else set("ジューブン", 3)
                "所" -> if (joined != null && joined.text.any(::isKanji) && joined.kind == 'N') {
                    if (joined.text in JO_PLACES) set("ジョ", -1, 'S') else if (joined.text in SHO_PLACES || joined.text.length >= 2) set("ショ", -1, 'S')
                }
                "中" -> if (joined != null && joined.text.any(::isKanji) && joined.kind == 'N') {
                    if (joined.text in JUU_PREFIX) set("ジュー", 0, 'S') else if (joined.text.length >= 2) set("チュー", 0, 'S')
                }
                "方" -> if (joined?.kind == 'V') set("カタ", -1, 'S') else if (prev != null && (prev.text in HOO_PREV || prev.kind == 'A')) set("ホー", 1)
                "後" -> if (prev != null && (prev.text in GO_PREV || prev.text.isNotEmpty() && prev.text.last() in "年月日時分秒週回")) set("ゴ", 1, 'S')
                "間" -> if (next.starts(listOf("に合", "もな", "が悪")) || next.isOne("に") && next2.starts(listOf("合")) || next.isOne("も") && next2.starts(listOf("な"))) set("マ", 0)
                    else if (prev.isOne("の", "この", "その", "あの") || next.isOne("に", "は", "も", "を", "で")) set("アイダ", 0)
                "辛い", "辛く", "辛かっ" -> if (near(KARAI_CTX)) set("カラ" + w.reading.drop(2), 2) else set("ツラ" + w.reading.drop(2), 0)
                "生物" -> if (near(NAMAMONO_CTX)) set("ナマモノ", 2) else set("セーブツ", 1)
                "空く", "空い", "空き" -> if (prev.isOne("が") && prev2.isOne("お腹", "おなか", "腹", "はら")) set("ス" + w.reading.drop(1), 0)
                "開く", "開い", "開き" -> if (prev.isOne("が") && prev2.isOne("ドア", "扉", "窓", "目", "蓋", "席", "店") && w.reading.startsWith("ヒラ")) set("ア" + w.reading.drop(2), 0)
                "金" -> if (next.starts(KIN_NEXT)) set("キン", 1) else if (prev.isOne("お") || next.isOne("を", "が", "に", "の", "で", "は", "も")) set("カネ", 0)
                "日本" -> if (next.starts(NIPPON_NEXT)) set("ニッポン", 3)
                "風" -> if (joined != null && joined.kind == 'N' && joined.text.any(::isKanji) && !next.isOne("が", "を", "に")) set("フー", 0, 'S')
                "街" -> if (joined != null && joined.kind == 'N' && (isLoan(joined.text) || joined.text.length >= 2 && joined.text.any(::isKanji))) set("ガイ", 1, 'S')
            }
        }
    }

    /** Words said in one breath with one accent: a head with its particles and endings. */
    private fun phrases(clause: List<List<Word>>): List<List<Word>> {
        val out = ArrayList<MutableList<Word>>()
        for (run in clause) {
            if (run.isEmpty()) continue
            if (out.isNotEmpty() && run.size == 1 && run[0].kind in "PX" && run[0].text in PARTICLE_AFTER_SPACE) { out.last() += run[0]; continue }
            for ((i, w) in run.withIndex()) if (i > 0 && (w.kind in "PXS" || run[i - 1].kind == 'F')) out.last() += w else out += mutableListOf(w)
        }
        return out
    }

    private class Raw(val sounds: List<String>, val long: Boolean)

    private fun morae(reading: String): List<Raw> {
        val out = ArrayList<Raw>()
        var i = 0
        while (i < reading.length) {
            val two = if (i + 1 < reading.length) MORAE[reading.substring(i, i + 2)] else null
            if (two != null) { out += Raw(two, false); i += 2; continue }
            if (reading[i] == 'ー') { if (out.isNotEmpty()) out += Raw(emptyList(), true) } else MORAE[reading.substring(i, i + 1)]?.let { out += Raw(it, false) }
            i++
        }
        return out
    }

    /** Loanwords fall three morae before the end, everything else stays high. */
    private fun usualAccent(w: Word, raw: List<Raw>): Int {
        if (!isLoan(w.text) || raw.size < 3) return 0
        var at = raw.size - 2
        while (at > 1 && raw[at - 1].let { it.long || it.sounds.singleOrNull().let { s -> s == "N" || s == "Q" } }) at--
        return at
    }

    private fun accented(phrase: List<Word>): Pair<List<Raw>, Int> {
        val all = ArrayList<Raw>()
        var accent = -1
        var head = false
        val prefix = if (phrase.size >= 2 && phrase[0].kind == 'F') morae(phrase[0].reading).size else -1
        for (w in phrase) {
            val raw = morae(w.reading)
            if (raw.isEmpty()) continue
            val base = all.size
            all += raw
            if (!head) {
                if (w.kind == 'F') accent = w.accent else { accent = if (w.accent >= 0) w.accent else usualAccent(w, raw); head = true }
                continue
            }
            if (base == prefix && w.kind !in "PXS") {
                val own = if (w.accent >= 0) w.accent else usualAccent(w, raw)
                accent = if (own > 0) base + own else 0
                continue
            }
            when {
                w.kind == 'S' -> when {
                    w.text in FLAT_SUFFIXES -> accent = 0
                    w.text in TITLES -> if (accent < 0) accent = 0
                    accent <= 0 -> accent = if (w.accent > 0) base + w.accent else if (raw.size <= 2) base else base + 1
                }
                w.text in MASU -> accent = base + 1
                w.text in MASEN -> accent = base + 2
                w.text in FALL_AT_ONCE -> if (accent <= 0) accent = base + 1
                w.text == "の" -> if (accent == base && base >= 2) accent = 0
                accent < 0 -> accent = 0
            }
        }
        return all to maxOf(accent, 0)
    }

    private fun realize(phrase: List<Word>, beforePause: Boolean): List<Mora> {
        val (raw, accent) = accented(phrase)
        val total = raw.size
        fun pitch(i: Int) = when {
            accent == 1 -> if (i == 0) 1 else 2
            i == 0 -> 2
            accent <= 0 || i < accent -> 1
            else -> 2
        }
        val out = ArrayList<Mora>()
        val long = ArrayList<Boolean>()
        val ends = ArrayList<Int>()
        for ((i, r) in raw.withIndex()) {
            if (r.long) {
                val last = out.lastOrNull() ?: continue
                last.sounds.lastOrNull()?.let { LONG[it] }?.let { last.sounds[last.sounds.lastIndex] = it }
                long[long.lastIndex] = true
                ends[ends.lastIndex] = i + 1
                continue
            }
            // "J": a stop at the start and after N and Q, else without one
            val stop = out.lastOrNull()?.sounds?.singleOrNull().let { it == "N" || it == "Q" } || out.isEmpty()
            out += Mora(r.sounds.mapTo(ArrayList()) { if (it == "J") (if (stop) "dʑ" else "ʑ") else it }, pitch(i))
            long += false
            ends += i + 1
        }
        // i and u between voiceless sounds are only breathed, never two in a row
        var before = false
        for ((i, m) in out.withIndex()) {
            val breathed = BREATHED[m.sounds.last()]
            before = total >= 2 && !before && !long[i] && m.sounds.size >= 2 && m.sounds[0] in VOICELESS && breathed != null && accent != ends[i] &&
                (if (i + 1 < out.size) out[i + 1].sounds[0].let { it in VOICELESS || it == "Q" } else beforePause && m.pitch == 2)
            if (before) m.sounds[m.sounds.lastIndex] = breathed!!
        }
        return out
    }

    companion object {
        private const val MAX_WORD = 16
        private const val NO_BREAK_BEFORE = "ゃゅょぁぃぅぇぉゎャュョァィゥェォヮーっッ"
        private const val REPEATS = "々ゝゞヽヾ"
        private val MARKS = HashMap<Char, String>().apply {
            for (p in "、, ，, ,, 。. ．. .. ？? ?? ！! !! ；; ;; ：: :: —— ―— ─— ….".split(' ')) put(p[0], p.substring(1))
        }

        fun isHiragana(c: Char) = c in '\u3041'..'\u3096'
        fun isKatakana(c: Char) = c in '\u30A1'..'\u30FA'
        fun isKanji(c: Char) = Han.isHan(c) || c == '々'
        private fun isJapanese(c: Char) = isHiragana(c) || isKatakana(c) || isKanji(c) || c in "ーゝゞヽヾ"
        private fun isLoan(s: String) = s.isNotEmpty() && s.all { isKatakana(it) || it == 'ー' }
        fun katakana(s: String) = String(CharArray(s.length) { if (isHiragana(s[it])) s[it] + 0x60 else s[it] })

        private fun words(s: String) = s.split(' ')
        private fun set(s: String) = words(s).toHashSet()
        private val PARTICLES_ALONE = set("は へ を")
        private val HITOKE_NEXT = words("ない なく なかっ 少ない 少なく しない しなかっ 絶え 途絶え 消え")
        private val JUPPUN_NEXT = words("間 後 前 遅れ ほど くらい ぐらい だけ 経 たっ 過ぎ すぎ")
        private val JO_PLACES = set("研究 診療 裁判 取引 保健 保育 拘置 刑務 発電 変電")
        private val SHO_PLACES = set("事務 市役 区役 案内 駐車 受付 作業 製作 処理 試験 検査 観測 営業 出張 役所")
        private val JUU_PREFIX = set("世界 日本 全国 一日 一年 一晩 部屋 家 体 街 町 国 村 学校")
        private val HOO_PREV = set("の この その あの どの た ない いい 良い よい")
        private val GO_PREV = set("その 数年 十分 三日 一年 食 戦 死 産 卒 最 直 今")
        private val KARAI_CTX = set("味 料理 カレー 唐辛子 ラーメン ソース 食べ 食べる 食べた 香辛料 キムチ 麻婆 激 スープ")
        private val NAMAMONO_CTX = set("食べ 食べる 食べた 腐 冷蔵 魚 新鮮 寿司 刺身 料理")
        private val KIN_NEXT = words("メダル 曜 賞 貨 色 庫 属 融 利 額 塊 鉱")
        private val NIPPON_NEXT = words("一 代表 放送 テレビ ハム 橋")
        private val PARTICLE_AFTER_SPACE = set("は へ を が に で と の も か よ ね")
        private val FLAT_SUFFIXES = set("的 式 性 風 化")
        private val TITLES = set("さん 様 ちゃん くん")
        private val MASU = set("ます まし ました")
        private val MASEN = set("ませ ません")
        private val FALL_AT_ONCE = set("です でし でした まで より しか")

        private val VOICED = "カキクケコサシスセソタチツテトハヒフヘホ".zip("ガギグゲゴザジズゼゾダジズデドバビブベボ").toMap()

        /** "ひと" + "々" = "ひとびと", unless the word has a voiced sound already. */
        private fun voiced(reading: String): String {
            val v = VOICED[reading[0]] ?: return reading
            return if (reading.drop(1).any { it in "ガギグゲゴザジズゼゾダヂヅデドバビブベボヴ" }) reading else v + reading.substring(1)
        }

        /** Kana -> sounds; "J" is settled by what stands before it. */
        private val MORAE: Map<String, List<String>> = HashMap<String, List<String>>().apply {
            fun row(kana: String, onset: String, vowels: String = "aiɯeo") {
                for ((k, v) in kana.split(' ').zip(vowels.toList())) put(k, onset.split(' ').filter { it.isNotEmpty() } + v.toString())
            }
            row("ア イ ウ エ オ", ""); row("カ キ ク ケ コ", "k"); row("ガ ギ グ ゲ ゴ", "ɡ"); row("サ シ ス セ ソ", "s"); row("ザ ジ ズ ゼ ゾ", "z")
            row("タ チ ツ テ ト", "t"); row("ダ ヂ ヅ デ ド", "d"); row("ナ ニ ヌ ネ ノ", "n"); row("ハ ヒ フ ヘ ホ", "h"); row("バ ビ ブ ベ ボ", "b")
            row("パ ピ プ ペ ポ", "p"); row("マ ミ ム メ モ", "m"); row("ヤ ユ ヨ", "j", "aɯo"); row("ラ リ ル レ ロ", "ɾ"); row("ワ", "w", "a"); row("ヰ ヱ ヲ", "", "ieo")
            row("シ", "ɕ", "i"); row("ジ ヂ", "J", "ii"); row("チ", "tɕ", "i"); row("ツ", "ts", "ɯ"); row("ヅ", "z", "ɯ"); row("ヒ", "ç", "i"); row("フ", "ɸ", "ɯ"); row("ヴ", "v", "ɯ")
            row("ヵ ヶ", "k", "ae"); row("ァ ィ ゥ ェ ォ", ""); row("ャ ュ ョ", "j", "aɯo"); row("ヮ", "w", "a")
            put("ン", listOf("N"))
            put("ッ", listOf("Q"))
            for ((k, o) in listOf("キ" to "k j", "ギ" to "ɡ j", "シ" to "ɕ", "ジ" to "J", "チ" to "tɕ", "ヂ" to "J", "ニ" to "n j", "ヒ" to "ç", "ビ" to "b j", "ピ" to "p j", "ミ" to "m j", "リ" to "ɾ j")) {
                row("${k}ャ ${k}ュ ${k}ョ ${k}ェ", o, "aɯoe")
            }
            row("ティ トゥ", "t", "iɯ"); row("テュ", "t j", "ɯ"); row("ディ ドゥ", "d", "iɯ"); row("デュ", "d j", "ɯ")
            row("ファ フィ フェ フォ", "ɸ", "aieo"); row("フュ", "ɸ j", "ɯ"); row("ヴァ ヴィ ヴェ ヴォ", "v", "aieo"); row("ヴュ", "v j", "ɯ")
            row("ウァ ウィ ウェ ウォ", "w", "aieo"); row("ツァ ツィ ツェ ツォ", "ts", "aieo"); row("スィ", "s", "i"); row("ズィ", "z", "i"); row("イェ", "j", "e")
            row("クァ クィ クェ クォ", "k w", "aieo"); row("グァ グィ グェ グォ", "ɡ w", "aieo")
        }
        private val LONG = mapOf("a" to "aː", "i" to "iː", "ɯ" to "ɯː", "e" to "eː", "o" to "oː")
        private val BREATHED = mapOf("i" to "i̥", "ɯ" to "ɯ̥")
        private val VOICELESS = set("p t k s ɕ tɕ ts h ç ɸ")

        /** Words outside the dictionary as they are said: "おう" -> "オー", "えい" -> "エー". */
        private fun longVowels(kata: String): String {
            val out = StringBuilder()
            var vowel = ""
            var i = 0
            while (i < kata.length) {
                val tok = if (i + 1 < kata.length && kata.substring(i, i + 2) in MORAE) kata.substring(i, i + 2) else kata.substring(i, i + 1)
                i += tok.length
                if (tok == "ー") { if (vowel.isNotEmpty()) out.append(tok); continue }
                if (tok == "ウ" && (vowel == "o" || vowel == "ɯ") || (tok == "イ" || tok == "エ") && vowel == "e" || tok == "ア" && vowel == "a" || tok == "オ" && vowel == "o") {
                    out.append('ー')
                    continue
                }
                out.append(tok)
                vowel = MORAE[tok]?.last()?.takeIf { it in LONG } ?: ""
            }
            return out.toString()
        }
    }
}
