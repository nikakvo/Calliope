// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

/** One piece to synthesize: a run of one sentence. */
data class Piece(
    val text: String,
    val script: Script,
    val endsSentence: Boolean,
    /** The next piece continues this sentence after a word split: no pause between them. */
    val continues: Boolean = false,
    /** Language of the piece (null = decided by script only). */
    val family: String? = null,
    /** [text] with its map to the original utterance text (null = not tracked). */
    val source: MappedText? = null,
)

/** Turns raw utterance text into the ordered pieces to synthesize. */
class UtterancePlanner(
    private val splitter: SentenceSplitter = SentenceSplitter(),
    val runs: LanguageRuns = LanguageRuns(),
) {
    fun plan(raw: CharSequence, mainScript: Script): List<Piece> {
        val clean = TextCleaner.clean(raw)
        if (clean.isEmpty()) return emptyList()
        val out = ArrayList<Piece>()
        for (sentence in splitter.split(clean)) {
            val r = runs.runs(sentence, mainScript)
            r.forEachIndexed { i, run -> out.add(Piece(run.text, run.script, i == r.lastIndex)) }
        }
        return splitFirst(out)
    }

    /**
     * Plan with languages: with [LanguageContext.detect] the [LanguageSegmenter] decides the
     * language of every run, otherwise runs go by script as in [plan]. [rewrite] turns the
     * text of each piece into what is spoken (normalization, user dictionary) for its language.
     */
    fun plan(
        raw: CharSequence, ctx: LanguageContext, stats: DetectionStats? = null,
        rewrite: (String, String) -> String = { t, _ -> t },
    ): List<Piece> = planMapped(raw, ctx, stats, rewrite = { t, f -> t.rewritten(rewrite(t.text, f)) })

    /**
     * Plan with languages: with [LanguageContext.detect] the [LanguageSegmenter] decides the
     * language of every run, otherwise runs go by script as in [plan]. [rewrite] turns the
     * text of each piece into what is spoken (normalization, user dictionary) for its language.
     * Every piece keeps the map to the original text in [Piece.source]. [cutFirst] is false for a
     * first piece whose voice starts early also in a long sentence.
     */
    fun planMapped(
        raw: CharSequence, ctx: LanguageContext, stats: DetectionStats? = null,
        rewrite: (MappedText, String) -> MappedText = { t, _ -> t },
        cutFirst: (Piece) -> Boolean = { true },
    ): List<Piece> {
        val clean = Han.spaced(TextCleaner.cleanMapped(raw))
        if (clean.isEmpty()) return emptyList()
        val out = ArrayList<Piece>()
        val segmenter = LanguageSegmenter()
        val byScript = LanguageRuns(ctx.minForeignWords)
        var cursor = 0
        for (sentence in splitter.split(clean.text)) {
            // Sentences and runs are exact substrings of the cleaned text, in order
            val sm = clean.find(sentence, cursor)?.let { (m, next) -> cursor = next; m } ?: MappedText.of(sentence)
            val r = if (ctx.detect) segmenter.runs(sentence, ctx, stats) else byScript.runs(sentence, ctx.mainScript).map { run ->
                run.copy(family = if (run.script == ctx.mainScript) ctx.main else (ctx.preferredFor(run.script) ?: ctx.main))
            }
            var rc = 0
            val sentenceStart = out.size
            r.forEachIndexed { i, run ->
                val f = run.family ?: ctx.main
                val rm = sm.find(run.text, rc)?.let { (m, next) -> rc = next; m } ?: sm.rewritten(run.text)
                val byMain = f == ctx.main || f in ctx.mainReads
                // The main voice reads a foreign phrase with the numbers of its language, but a name
                // ("Android 15") with its own
                val phrase = f != ctx.main && byMain && run.text.split(' ').count { w -> w.count { Character.isLetter(it) } >= 2 } >= PHRASE_WORDS
                var rw = rewrite(rm, if (byMain && !phrase) ctx.main else f)
                if (phrase && f == "en") rw = EnNormalizer.spellNumbers(rw)
                val mt = multiSpace.replaceMapped(rw, " ").trim()
                val last = if (out.size > sentenceStart) out.last() else null
                val lastSource = last?.source
                if (!mt.text.any { Character.isLetterOrDigit(it) }) {
                    if (out.isNotEmpty() && i == r.lastIndex) out[out.lastIndex] = out.last().copy(endsSentence = true)
                } else if (byMain && ctx.mainReads.isNotEmpty() && last?.family == ctx.main && lastSource != null) {
                    val both = lastSource.joined(mt)
                    out[out.lastIndex] = last.copy(text = both.text, endsSentence = i == r.lastIndex, source = both)
                } else {
                    out.add(Piece(mt.text, if (byMain) ctx.mainScript else run.script, i == r.lastIndex, family = if (byMain) ctx.main else f, source = mt))
                }
            }
        }
        return if (out.isEmpty() || cutFirst(out[0])) splitFirst(out) else out
    }

    /**
     * The first piece decides how soon audio starts, and the encoder runs over a
     * whole piece before the first audio. A long first piece is cut at a clause
     * mark between words [MIN_HEAD]..[MAX_HEAD], else after [HEAD_WORDS] words.
     */
    private fun splitFirst(pieces: List<Piece>): List<Piece> {
        val first = pieces.firstOrNull() ?: return pieces
        val ranges = wordRe.findAll(first.text).map { it.range }.toList()
        val words = ranges.map { first.text.substring(it) }
        if (words.size < SPLIT_FROM_WORDS) return pieces
        var cut = -1
        for (i in MIN_HEAD - 1 until minOf(MAX_HEAD, words.size - MIN_REST)) {
            if (words[i].last() == '—' || words[i].last() in Marks.CLAUSE) { cut = i + 1; break }
        }
        if (cut < 0) cut = HEAD_WORDS
        val head = words.subList(0, cut).joinToString(" ")
        val rest = words.subList(cut, words.size).joinToString(" ")
        val headEndsClause = head.last() == '—' || head.last() in Marks.CLAUSE
        // The mapped text has single spaces, so the slices equal head and rest
        val src = first.source?.takeIf { it.text == first.text }
        val headSrc = src?.slice(0, ranges[cut - 1].last + 1)
        val restSrc = src?.slice(ranges[cut].first, src.length)
        return listOf(
            first.copy(text = head, endsSentence = false, continues = !headEndsClause, source = headSrc?.takeIf { it.text == head }),
            first.copy(text = rest, source = restSrc?.takeIf { it.text == rest }),
        ) + pieces.drop(1)
    }

    companion object {
        private val wordRe = Regex("[^ ]+")
        private val multiSpace = Regex(" {2,}")
        const val SPLIT_FROM_WORDS = 14
        private const val PHRASE_WORDS = 3
        const val MIN_HEAD = 4
        const val MAX_HEAD = 12
        const val HEAD_WORDS = 8
        const val MIN_REST = 4
    }
}
