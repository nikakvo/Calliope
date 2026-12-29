// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TinyIndicTest {
    private val languages = listOf("bn", "gu", "kn", "mni", "mr", "or", "pa", "sa", "sd", "ta")
    private val assets = object : TinyData {
        override fun asset(name: String) = File("../ttsservice/src/main/assets/tiny/$name").readBytes()
        override fun logits(model: String, ids: LongArray) = FloatArray(ids.size * 3)
    }
    private val long = Regex("\\p{Nd}{10}")
    private val fixed = mapOf("mni" to Regex("(?:ꯂꯤꯁꯤꯡ|ꯂꯥꯛ|ꯀ꯭ꯔꯣꯔ) ꯃꯧꯗ꯭ꯔꯥ ꯃꯥꯄꯟ"), "pa" to Regex("\\S+ ਤਿਹੱਤਰ"))
    private val normalizer = IndicNormalizer(String(assets.asset("indic/numbers.txt")))

    private fun lines(name: String) = File(System.getenv("TINY_REF") ?: "none", name).let { if (it.isFile) it.readLines().filter { l -> l.isNotEmpty() } else emptyList() }

    @Test fun numbers() {
        assertEquals("இரண்டாயிரத்து இருபத்து நான்கு", normalizer.number(2024, "ta").replace("\u200C", ""))
        assertEquals("द्विसप्तत्युत्तरनवशताधिकसहस्रम्", normalizer.number(1972, "sa"))
        assertEquals("ꯂꯤꯁꯤꯡ ꯑꯅꯤ ꯒ ꯀꯨꯟ ꯃꯔꯤ", normalizer.number(2024, "mni"))
        assertEquals("twelve crore five lakh one", normalizer.number(120_500_001, "en"))
        for (l in languages) for (n in listOf(0L, 1, 99, 100, 101, 999, 1000, 1001, 99_999, 100_000, 100_001, 1_100_000, 10_000_000, 999_999_999)) assertTrue(normalizer.number(n, l).isNotBlank())
    }

    @Test fun numbersFollowTheirWords() {
        assertEquals("meeting five pm", normalizer.normalize("meeting 5 pm", "ta"))
        assertEquals("fifteen August two thousand twenty five and twenty first", normalizer.normalize("and 15/08/2025 and 21st", "ta").removePrefix("and "))
    }

    @Test fun everySoundSaysItsLanguage() {
        val f = TinyFrontend.of("in-ta", { v, _ -> if (v == "ta") "a" else "t" }, assets)!!
        val size = f.symbols.size
        val t = f.encode("அது test", '.').single()
        assertEquals(listOf(19, 19, 19, 22, 19, 19), t.ids.map { it.toInt() / size })
        assertEquals("<bos> a <sp> ʈ . <eos>", t.ids.joinToString(" ") { f.symbols[it.toInt() % size] })
    }

    @Test fun oddInputNeverFails() {
        for (l in languages) {
            val f = TinyFrontend.of("in-$l", { _, t -> t.map { "a" }.joinToString("_") }, assets)!!
            for (s in listOf("", " ", ".", "[", "]", "%", "\u20B9", "\u20B9 1", "99/99/9999", "31/13/2020", "1,00,00,000.50", "9".repeat(40), "\u09E7\u09E8/\u09E6\u09E9/\u09E8\u09E6\u09E8\u09EA",
                "\u0902", "\u094D\u094D", "\uABED", "\u00B2", "\u0E01", "a\u0301", "\uD83D\uDE00", "x".repeat(2000), "\u0915".repeat(900))) f.encode(s, '.')
        }
    }

    /** Against the original, with the files of langs/indic_ref.py. */
    @Test fun parity() {
        val report = StringBuilder()
        for (l in languages) {
            val rows = lines("in-$l.ref.tsv").map { it.split('\t') }
            if (rows.isEmpty()) continue
            val said = lines("in-$l.espeak.tsv").map { it.split('\t') }.associate { (it[0] to it[1]) to it[2] }
            val missing = HashSet<String>()
            val f = TinyFrontend.of("in-$l", { v, t -> said[v to t] ?: "".also { missing += "$v:$t" } }, assets)!!
            var same = 0
            var other = 0
            val wrong = ArrayList<String>()
            for (r in rows) {
                // Read on purpose: text in brackets, digit by digit what has more than nine of them, and the nasal
                // vowels of Marathi, which the original turns into an unknown sound
                if (r[0].any { it in "[]<>" || l == "mr" && it == '\u0901' } || long.containsMatchIn(r[0])) { other++; continue }
                // The original says 80 + 9 for 99 000 in Manipuri and misspells 73 behind a hundred in Punjabi
                if (l in fixed && fixed.getValue(l).containsMatchIn(normalizer.normalize(r[0], l))) { other++; continue }
                val all = f.tokens(r[0])
                val got = all.part(0, all.size)
                val size = f.symbols.size
                val want = if (r[1] == "-") null else r[1].split(' ').map { it.toLong() }.zip(r[2].split(' ')).filter { it.first % size != 4L }
                if (want == null) { if ((0 until all.size).none { all.isSound(it) }) same++ else wrong += r[0] }
                else if (got.ids.toList() == want.map { it.first } && got.stress.joinToString(" ") == want.joinToString(" ") { it.second }) same++
                else wrong += "${r[0]}\n    got  ${got.ids.joinToString(" ") { f.symbols[it.toInt() % size] }}\n    want ${want.joinToString(" ") { f.symbols[it.first.toInt() % size] }}"
            }
            println("in-$l: $same of ${rows.size - other} the same, $other other on purpose, ${missing.size} words not asked before ${missing.take(3)}")
            if (wrong.isNotEmpty()) report.append("in-$l ${wrong.size}\n").append(wrong.take(12).joinToString("\n")).append('\n')
        }
        System.getenv("TINY_REF")?.let { File(it, "indic-diff.txt").writeText(report.toString()) }
        assertEquals("", report.toString().take(1500))
    }
}
