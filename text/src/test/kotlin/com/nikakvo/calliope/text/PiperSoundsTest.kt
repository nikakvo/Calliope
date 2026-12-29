// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class PiperSoundsTest {
    private class Files(val answer: (LongArray) -> FloatArray = { FloatArray(it.size * 3) }) : TinyData {
        override fun asset(name: String) = File("../ttsservice/src/main/assets/tiny/$name").readBytes()
        override fun logits(model: String, ids: LongArray) = answer(ids)
    }

    private val noEspeak = Espeak { _, t -> t }
    private fun rules(l: String) = PiperSounds.of("rules:$l", noEspeak, Files())!!

    @Test fun kinds() {
        assertEquals("", PiperSounds.kind("espeak", "lt"))
        assertEquals("rules:xh", PiperSounds.kind("rules", "xh-ZA"))
        assertTrue(PiperSounds.known("") && PiperSounds.known("lithuanian") && !PiperSounds.known("rules:qq") && !PiperSounds.known("klingon"))
        assertNull(PiperSounds.of("klingon", noEspeak, Files()))
    }

    @Test fun numbers() {
        fun st(n: String) = BantuNumbers.spoken(n, "st")
        assertEquals("leshome le metso e mmedi", st("12"))
        assertEquals("dikete tse hlano le makgolo a mabedi le mashome a mahlano a metso e tsheletseng", st("5256"))
        assertEquals("masome a mabedi le bongwe", BantuNumbers.spoken("21", "tn"))
        assertEquals("lishumi elinesibini", BantuNumbers.spoken("12", "xh"))
        assertEquals("ikhulu elinamashumi amabini", BantuNumbers.spoken("120", "xh"))
        for (l in listOf("xh", "st", "tn")) for (n in 0..999_999 step 37) assertTrue(BantuNumbers.spoken("$n", l).none { it.isDigit() || it == '-' })
    }

    @Test fun oddInput() {
        for (k in listOf("rules:xh", "rules:st", "rules:tn", "lithuanian", "hebrew", "thai")) for (s in listOf("", " ", ".", "'", "-", "\u0301", "\uD83D", "\uD83D\uDE00", "9".repeat(50), "14:30", "50%", "1 250,5", "COVID19", "ג'", "\u05B0", "ąž", "a  .  b"))
            PiperSounds.of(k, noEspeak, Files())!!.ipa(s)
    }

    /** Lines of the original code, see piper_sounds.py of the test tools. */
    @Test fun sameAsTheOriginal() {
        val ref = System.getenv("TINY_REF")?.let(::File)
        assumeTrue(ref != null && File(ref, "piper-xh.tsv").isFile)
        fun pairs(name: String) = File(ref, name).readLines().map { l -> l.split('\t').let { it[0] to it.getOrElse(1) { "" } } }
        val words = pairs("piper-lt.espeak.tsv").toMap()
        val answers = pairs("piper-he.logits.tsv").toMap()
        val he = PiperHebrew(Files { ids -> answers.getValue(ids.joinToString(" ")).split(' ').map { it.toFloat() }.toFloatArray() })
        val lt = PiperSounds.of("lithuanian", { _, w -> words[w] ?: error("espeak was not asked for $w") }, Files())!!
        for ((n, w) in pairs("piper-th.num.tsv")) assertEquals(w.replace('\u200B', ' '), ThaiNumbers.words(n))
        val diff = StringBuilder()
        var bad = 0
        for ((l, read) in listOf<Pair<String, (String) -> String>>("xh" to rules("xh")::ipa, "st" to rules("st")::ipa, "tn" to rules("tn")::ipa, "lt" to lt::ipa, "he" to he::sounds, "th" to PiperThai(Files())::ipa)) {
            // The original drops digits (not in Lithuanian) and the Hebrew letters with a geresh
            val lines = pairs("piper-$l.tsv").filter { (t, _) -> l == "lt" || l == "th" && !Regex("\\p{L}\\d").containsMatchIn(t) || l != "th" && t.none { it.isDigit() } && (l != "he" || !Regex("[גזצ]['\u05F3]").containsMatchIn(t)) }
            val wrong = lines.filter { (t, ipa) -> read(t).replace(Regex("\\s+"), " ").trim() != PiperSounds.nfd(ipa).replace(Regex("\\s+"), " ").trim() }
            println("piper-$l: ${lines.size - wrong.size} of ${lines.size} the same")
            wrong.take(4).forEach { (t, ipa) -> diff.append("$l\t$t\n  want $ipa\n  have ${read(t)}\n") }
            bad += wrong.size
        }
        File(ref, "piper-diff.txt").writeText(diff.toString())
        assertEquals(0, bad)
    }
}
