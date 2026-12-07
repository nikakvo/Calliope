// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

/** One piece to synthesize: a run of one sentence. */
data class Piece(val text: String, val script: Script, val endsSentence: Boolean)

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
        return out
    }
}
