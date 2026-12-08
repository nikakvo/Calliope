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
    ): List<Piece> {
        val clean = TextCleaner.clean(raw)
        if (clean.isEmpty()) return emptyList()
        val out = ArrayList<Piece>()
        val segmenter = LanguageSegmenter()
        val byScript = LanguageRuns(ctx.minForeignWords)
        for (sentence in splitter.split(clean)) {
            val r = if (ctx.detect) segmenter.runs(sentence, ctx, stats) else byScript.runs(sentence, ctx.mainScript).map { run ->
                run.copy(family = if (run.script == ctx.mainScript) ctx.main else (ctx.preferredFor(run.script) ?: ctx.main))
            }
            r.forEachIndexed { i, run ->
                val f = run.family ?: ctx.main
                val text = rewrite(run.text, f).trim()
                if (text.any { Character.isLetterOrDigit(it) }) out.add(Piece(text, run.script, i == r.lastIndex, family = f))
                else if (out.isNotEmpty() && i == r.lastIndex) out[out.lastIndex] = out.last().copy(endsSentence = true)
            }
        }
        return splitFirst(out)
    }

    /**
     * The first piece decides how soon audio starts, and the encoder runs over a
     * whole piece before the first audio. A long first piece is cut at a clause
     * mark between words [MIN_HEAD]..[MAX_HEAD], else after [HEAD_WORDS] words.
     */
    private fun splitFirst(pieces: List<Piece>): List<Piece> {
        val first = pieces.firstOrNull() ?: return pieces
        val words = first.text.split(' ').filter { it.isNotEmpty() }
        if (words.size < SPLIT_FROM_WORDS) return pieces
        var cut = -1
        for (i in MIN_HEAD - 1 until minOf(MAX_HEAD, words.size - MIN_REST)) {
            if (words[i].last() in ",;:—") { cut = i + 1; break }
        }
        if (cut < 0) cut = HEAD_WORDS
        val head = words.subList(0, cut).joinToString(" ")
        val rest = words.subList(cut, words.size).joinToString(" ")
        val headEndsClause = head.last() in ",;:—"
        return listOf(
            first.copy(text = head, endsSentence = false, continues = !headEndsClause),
            first.copy(text = rest),
        ) + pieces.drop(1)
    }

    companion object {
        const val SPLIT_FROM_WORDS = 14
        const val MIN_HEAD = 4
        const val MAX_HEAD = 12
        const val HEAD_WORDS = 8
        const val MIN_REST = 4
    }
}
