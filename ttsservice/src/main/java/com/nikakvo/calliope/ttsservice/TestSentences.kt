// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import android.content.Context
import com.nikakvo.calliope.text.Script
import java.util.concurrent.ConcurrentHashMap

/** Picks sentences from a Piper test sentence file (pure, unit tested). */
object SentencePicker {
    fun lines(text: String): List<String> = text.lines().map { it.trim().trimStart('\uFEFF') }.filter { it.isNotEmpty() }

    /** Example for the Test tab: the first line of a readable length, else the shortest. */
    fun example(lines: List<String>): String? =
        lines.firstOrNull { it.length in 30..200 } ?: lines.minByOrNull { it.length }

    /** One short sentence (voice Sample): the shortest line of at least 25 characters. */
    fun short(lines: List<String>): String? =
        lines.filter { it.length >= 25 }.minByOrNull { it.length } ?: lines.maxByOrNull { it.length }
}

/**
 * Example text of the Test tab for a main language. Until real language detection
 * exists, an English sentence is added only when the main language uses another
 * script than Latin (a Latin-script voice would read the English sentence itself).
 */
object TestExamples {
    /**
     * [main] the chosen language family, [installed] installed families, [scriptOf] the
     * script of a family, [example] / [short] the sentence of a family (null = none),
     * [preferred] families to try first as the second language of an English example.
     * Returns null when there is no sentence for [main].
     */
    fun build(
        main: String,
        installed: List<String>,
        scriptOf: (String) -> Script,
        example: (String) -> String?,
        short: (String) -> String?,
        preferred: List<String> = emptyList(),
    ): String? {
        val own = example(main) ?: return null
        // Language detection (phase 3a) also separates English inside Latin-script text, so
        // every language gets the English sentence, and English the sentence of another language
        if (main == "en") {
            val others = installed.filter { it != "en" && example(it) != null }
            val other = preferred.firstOrNull { it in others } ?: others.sorted().firstOrNull()
            return if (other != null) "$own ${example(other)}" else own
        }
        if ("en" in installed) {
            val en = short("en") ?: return own
            return "$own $en"
        }
        return own
    }
}

/** Piper's test sentences bundled as assets (assets/test_sentences/<family>.txt). */
class TestSentences(private val context: Context) {
    private val cache = ConcurrentHashMap<String, List<String>>()

    fun lines(family: String): List<String> = cache.getOrPut(family) {
        try {
            context.assets.open("test_sentences/$family.txt").bufferedReader().use { SentencePicker.lines(it.readText()) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun example(family: String): String? = SentencePicker.example(lines(family))

    fun short(family: String): String? = SentencePicker.short(lines(family))
}
