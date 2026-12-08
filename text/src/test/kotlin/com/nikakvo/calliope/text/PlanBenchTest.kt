// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Rough cost of planning per sentence (segmenter, normalizer); runs only with CALLIOPE_BENCH=<text file>. */
class PlanBenchTest {
    @Test fun bench() {
        val path = System.getenv("CALLIOPE_BENCH")
        assumeTrue(path != null)
        val text = File(path!!).readText().replace(Regex("\\s*\\n\\s*"), " ")
        val sentences = SentenceSplitter().split(TextCleaner.clean(text)).take(3000)
        val det = LanguageDetector { _, c -> Detection(c.associateWith { 1f / c.size }, 0.9f) }
        val ctx = LanguageContext("bg", setOf("bg", "ru", "uk", "en", "es", "de", "fr"),
            { if (it in setOf("bg", "ru", "uk")) Script.CYRILLIC else Script.LATIN }, { if (it == Script.LATIN) "en" else "bg" }, det)
        val seg = LanguageSegmenter()
        fun time(name: String, block: (String) -> Unit) {
            repeat(2) { sentences.forEach(block) }
            val t0 = System.nanoTime()
            sentences.forEach(block)
            println("$name: ${"%.1f".format((System.nanoTime() - t0) / 1000.0 / sentences.size)} us per sentence")
        }
        time("segmenter") { seg.runs(it, ctx) }
        time("normalizer bg") { Normalizer.normalize(it, "bg") }
        time("cleaner") { TextCleaner.clean(it) }
        time("whole plan") { UtterancePlanner().plan(it, ctx) { t, f -> Normalizer.normalize(t, f) } }
    }
}
