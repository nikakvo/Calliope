// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Text without spaces between words and sentences. */
class HanTest {
    private fun plan(raw: String, detect: Boolean = true) = UtterancePlanner().planMapped(
        raw,
        LanguageContext("zh", setOf("zh", "en"), { if (it == "en") Script.LATIN else Script.CJK },
            { if (it == Script.LATIN) "en" else "zh" }, detect = detect),
        null, { t, f -> Normalizer.normalize(t, f) },
    )

    @Test fun sentences() {
        val s = SentenceSplitter()
        assertEquals(listOf("你好！", "今天天气很好。", "我们走吧？！"), s.split("你好！今天天气很好。我们走吧？！"))
        assertEquals(listOf("他说：“你好。”", "然后走了。"), s.split("他说：“你好。”然后走了。"))
        val long = s.split("今天天气很好，".repeat(60) + "完")
        assertTrue(long.size > 3 && long.all { it.count(Han::isHan) <= 50 } && long.joinToString("") == "今天天气很好，".repeat(60) + "完")
        assertEquals("天".repeat(500), s.split("天".repeat(500)).joinToString(""))
    }

    @Test fun latinWordsGetTheirVoice() {
        val raw = "我用Python写代码。"
        val p = plan(raw)
        assertEquals(listOf("zh" to "我用", "en" to "Python", "zh" to "写代码。"), p.map { it.family to it.text })
        assertEquals("Python", p[1].source!!.span(0, 6)!!.let { raw.substring(it.first, it.last + 1) })
        assertEquals(listOf("zh"), plan(raw, detect = false).map { it.family })
        for (t in listOf("我有A股和T恤。", "内存是5GB的。", "第III期开始。")) assertEquals(listOf(t), plan(t).map { it.text })
    }

    @Test fun wordMarks() {
        // Two words of two and three characters, 100 samples a sound
        val chars = " aaaa aaaaaaa  "
        val marks = PieceWordTimer("你好世界人。").nextSentence(
            IntArray(2 * chars.length) { chars[it / 2].code }, IntArray(2 * chars.length) { if (it % 2 == 0) 100 else 0 },
        )
        assertEquals(listOf(WordMark(100, 0, 2), WordMark(600, 2, 5)), marks)
    }
}
