// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

class KoreanSoundsTest {
    @Test fun rules() {
        fun p(s: String) = KoreanSounds.pronounce(s).joinToString("")
        assertEquals("궁물", p("국물"))
        assertEquals("실라", p("신라"))
        assertEquals("가치", p("같이"))
        assertEquals("조은", p("좋은"))
        assertEquals("심뉵", p("십육"))
        assertEquals("일거요", p("읽어요"))
    }

    /** The normalizer against the maker's normalize.js: ko.norm.tsv holds text and the original's answer. */
    @Test fun normalizerSameAsTheOriginal() {
        val ref = System.getenv("TINY_REF")?.let(::File)
        assumeTrue(ref != null && File(ref, "ko.norm.tsv").isFile)
        val rows = File(ref, "ko.norm.tsv").readLines().filter { it.isNotEmpty() }.map { it.split('\t') }
        val bad = rows.filter { KoreanNormalizer.normalize(it[0]) != it[1] }
        File(ref, "ko-norm-diff.txt").writeText(bad.joinToString("") { "${it[0]}\n  want ${it[1]}\n  got  ${KoreanNormalizer.normalize(it[0])}\n" })
        println("ko normalizer: ${rows.size - bad.size} of ${rows.size} the same")
        assertEquals(emptyList<String>(), bad.take(5).map { it[0] })
    }

    @Test fun japaneseNormalizerSameAsTheOriginal() {
        val ref = System.getenv("TINY_REF")?.let(::File)
        assumeTrue(ref != null && File(ref, "ja.norm.tsv").isFile)
        val rows = File(ref, "ja.norm.tsv").readLines().filter { it.isNotEmpty() }.map { it.split('\t') }
        val bad = rows.filter { JapaneseNormalizer.normalize(it[0]) != it[1] }
        File(ref, "ja-norm-diff.txt").writeText(bad.joinToString("") { "${it[0]}\n  want ${it[1]}\n  got  ${JapaneseNormalizer.normalize(it[0])}\n" })
        println("ja normalizer: ${rows.size - bad.size} of ${rows.size} the same")
        assertEquals(emptyList<String>(), bad.take(5).map { it[0] })
    }

    /** Against the maker's JavaScript on the same normalized text: TINY_REF as in TinyFrontendTest. */
    @Test fun sameAsTheOriginal() {
        val ref = System.getenv("TINY_REF")?.let(::File)
        assumeTrue(ref != null && File(ref, "ko.norm.tsv").isFile)
        val symbols = ("<pad> <bos> <eos> <sp> , . ? ! ; : — p t k tɕ p͈ t͈ k͈ tɕ͈ pʰ tʰ kʰ tɕʰ s s͈ h m n ŋ l p̚ t̚ k̚ i e ɛ a ʌ o u ɯ j w ɰ").split(' ')
        fun rows(f: String) = File(ref, f).readLines().filter { it.isNotEmpty() }.map { it.split('\t') }
        val want = rows("ko.ref.tsv")
        var same = 0
        val bad = ArrayList<String>()
        rows("ko.norm.tsv").forEachIndexed { i, r ->
            val ids = arrayListOf(1)
            val places = arrayListOf(3)
            var word = false
            for (x in KoreanSounds.read(r[1])) {
                if (x is String) { ids += symbols.indexOf(x); places += 3 } else {
                    if (word) { ids += 3; places += 3 }
                    for ((s, p) in (x as List<*>).map { it as Pair<*, *> }) { ids += symbols.indexOf(s); places += p as Int }
                }
                word = x !is String
            }
            ids += 2
            places += 3
            if (want[i][1] == "-" || ids.joinToString(" ") == want[i][1] && places.joinToString(" ") == want[i][2]) same++ else bad += r[1]
        }
        println("ko sounds: $same of ${want.size} the same")
        assertEquals(emptyList<String>(), bad.take(5))
    }
}
