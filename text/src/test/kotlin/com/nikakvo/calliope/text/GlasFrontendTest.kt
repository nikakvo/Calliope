// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class GlasFrontendTest {
    private val dir = File("../ttsservice/src/main/assets/glas")
    private val data = GlasData { File(dir, it).readText() }
    private val v2 = GlasFrontend(data, GlasRules.V2)
    private val v3 = GlasFrontend(data, GlasRules.V3)

    @Test fun marksOfTheUserWin() {
        assertEquals("muzˈika", v3.ipa("муз+ика", null))
        assertEquals("mˈuzika", v3.ipa("му\u0301зика", null))
        assertEquals("muzˈika", v2.ipa("муз+ика", null))
    }

    @Test fun rulesDiffer() {
        assertEquals("ɡrat", v2.ipa("град", null))
        assertEquals("ɡrˈat", v3.ipa("град", null))
        assertEquals("tʃas", v2.ipa("час", null))
        assertEquals("ʧˈas", v3.ipa("час", null))
        assertEquals("z brˈat", v3.ipa("с брат", null))
    }

    @Test fun numbersAreRead() {
        assertEquals(v3.ipa("пет часа", null), v3.ipa("5 часа", null))
        assertEquals(v3.ipa("нула едно", null), v3.ipa("01", null))
    }

    @Test fun oddInputNeverFails() {
        for (f in listOf(v2, v3)) for (s in listOf(
            "", "+", "\u0301", "ь", "Ёлка был этот", "а\u0301\u0301б", "…", "x", "+а+", "日本 ок", "дз", "Ъ", "é", "naïve Neagră",
            "\u0331", "и\u0301", "a+b=c", "100 000 000 000 000 000", "҂ѧ", "\ud83d\ude00 да", "A1", "'s", "ЯЯЯЯЯЯ",
        )) f.ipa(s) { IntArray(it.words) }
    }

    @Test fun unitsOfTheModel() {
        val names = Regex("\"((?:\\\\.|[^\"\\\\])*)\"").findAll(File(dir, "symbols.json").readText()).map { it.groupValues[1].replace("\\\"", "\"") }.toList()
        assertEquals(178, names.size)
        val t = GlasSymbols(names).encode("z brˈat, a")
        assertEquals("\u0000z brˈat, a", String(t.chars))
        assertArrayEquals(intArrayOf(-1, 0, -1, 1, 1, 1, 1, 1, -1, -1, 2), t.word)
        assertArrayEquals(intArrayOf(-1, 0, -1, 1, 1, 1, 1, 1, -1, -1, 2), t.syllable)
        assertEquals(listOf(2), t.wordSpace.indices.filter { t.wordSpace[it] })
    }

    @Test fun sameAsOriginalV2() = compare("bgmtts2", GlasRules.V2)

    @Test fun sameAsOriginalV3() = compare("bgmtts3", GlasRules.V3)

    /**
     * Comparison with the original Python code. GLAS_REF = folder with <package>.ref.tsv (text, marked
     * text, ipa), .stress.tsv (inputs of the stress model and its answers) and .en.tsv (English
     * words and their ipa), made by ref2.py of the test harness; skipped without it.
     */
    private fun compare(name: String, rules: GlasRules) {
        val ref = System.getenv("GLAS_REF")?.let(::File)
        assumeTrue(ref != null && ref.isDirectory)
        fun rows(kind: String) = File(ref, "$name.$kind.tsv").readLines().filter { it.isNotEmpty() }.map { it.split('\t') }
        val answers = rows("stress").associate { it[0] to it[1] }
        val english = rows("en").associate { it[0] to it[1] }
        val unknownEnglish = sortedSetOf<String>()
        var unknown = 0
        val model = StressModel { i ->
            val a = answers[i.ids.joinToString(" ") + "|" + i.tokenWord.joinToString(" ") + "|" + i.chars.joinToString(" ") + "|" +
                i.vowelPos.joinToString(" ") + "|" + i.capital.joinToString(" ") { it.toInt().toString() }]
            if (a == null) unknown++
            a?.split(' ')?.map { 1 shl it.toInt() }?.toIntArray() ?: IntArray(i.words) { 1 }
        }
        val front = GlasFrontend(data, rules) { w -> english[w] ?: null.also { unknownEnglish += w } }
        val lines = rows("ref")
        var same = 0
        val report = StringBuilder()
        for ((text, marked, want) in lines) {
            val m = front.marked(text, model)
            val got = front.say(m)
            if (got == want) same++ else report.append("$text\n  marked $marked\n  got    $m\n  want $want\n  got  $got\n")
        }
        File(ref, "$name.diff.txt").writeText("same $same of ${lines.size}, unknown stress inputs $unknown, unknown English $unknownEnglish\n$report")
        assertEquals("see $name.diff.txt", lines.size, same)
    }
}
