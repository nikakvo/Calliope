// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class KittenTest {
    private val assets = object : TinyData {
        override fun asset(name: String) = File("../ttsservice/src/main/assets/tiny/$name").readBytes()
        override fun logits(model: String, ids: LongArray) = FloatArray(ids.size * 3)
    }
    private val anySound = Espeak { _, t -> t.split(' ').filter { it.isNotEmpty() }.joinToString(" ") { w -> w.map { "a" }.joinToString("_") } }
    private val ids = TinyFrontend.IDS.filter { it.startsWith("kitten-") }

    private fun show(f: TinyFrontend, t: TinyFrontend.Tokens) = (0 until t.size).joinToString("") { t.name(it).let { n -> if (n == "<sp>") " " else n } }.trim()

    @Test fun oddInputNeverFails() {
        assertEquals(8, ids.size)
        for (id in ids) {
            val f = TinyFrontend.of(id, anySound, assets)!!
            assertEquals(178, f.symbols.size)
            for (s in listOf(
                "", " ", ".", "\"", "'", "%", "R$", "$", "€", "0", "00", "-5", "1/0", "99999999999999999999999", "1.000.000.000.000.000.000.000", "\u0301", "\ud83d\ude00", "\ud83d",
                "32/13/2020", "25:99", "1º", "IIII. X", "A.", "'a'", "½", "٣", "x²", "3 °", "\u200d", "ё", "+", "а+", "-", "--", "()", "[a]", "a--b", "x-y-z-x-y", "1".repeat(400),
            )) f.encode(s, '.')
            val parts = f.encode(List(300) { if (id == "kitten-ru") "дом" else if (id == "kitten-hi") "घर" else "man" }.joinToString(" "), '.')
            assertTrue(parts.size >= 2)
            for (p in parts) assertTrue(p.ids.size <= f.maxTokens + 2)
        }
    }

    @Test fun russianStress() {
        assertEquals("vʌjnˈy", KittenRussian.moved("войн+ы", "vˈojny"))
        assertEquals("rʲˈekʲi", KittenRussian.moved("р+еки", "rʲikʲˈi"))
        assertEquals("zˈamok".replace('a', 'ɑ').replace('o', 'ʌ'), KittenRussian.moved("з+амок", "zamˈok"))
        // The same stress, one vowel, or an answer that does not fit the letters: as it was
        for ((w, s) in listOf("вод+а" to "vʌdˈɑ", "д+ом" to "dˈom", "+или" to "ili", "нат+о" to "nˈatˌoo", "кто-т+о" to "ktˈotʌ")) assertEquals(s, KittenRussian.moved(w, s))
    }

    @Test fun english() {
        val f = TinyFrontend.of("kitten-en", anySound, assets)!!
        fun say(s: String) = show(f, f.tokens(s))
        assertEquals("ðə mˈæn ænd ði ˈæpᵊl.", say("the man and the apple."))
        assertEquals(say("Doctor Smith paid twenty dollars."), say("Dr. Smith paid $20."))
        assertTrue("ɹˈɛd" in say("I have read it.") && "ɹˈid" in say("I will read it."))
        assertTrue("tˈɛɹz" in say("He tears the paper.") || "tˈɪɹz" in say("He tears the paper."))
        assertEquals("(jˈɛs)", say("(yes)"))
        println(say("Hello, I am a new English voice. Last night we sat by the sea and talked about life. Did you see the rain over the well-known U.S. village in 1987?"))
    }

    /** Comparison with the maker's own package: TINY_REF = folder with the files of kitten_ref.py and kitten_en.py. */
    @Test fun sameAsOriginal() {
        val ref = System.getenv("TINY_REF")?.let(::File)
        assumeTrue(ref != null && ref.isDirectory)
        val report = StringBuilder()
        var bad = 0
        for ((lang, voice) in listOf("de" to "de", "es" to "es", "fr" to "fr", "hi" to "hi", "it" to "it", "pt" to "pt-br", "ru" to "ru")) {
            fun rows(kind: String) = File(ref, "kitten-$lang.$kind.tsv").readLines().filter { it.isNotEmpty() }.map { it.split('\t') }
            val answers = rows("espeak").associate { it[1] to it[2] }
            var asked = ""
            val f = KittenEspeak(voice, { _, t -> answers[t] ?: "".also { asked += "[$t]" } }, null)
            var same = 0
            val lines = rows("ref")
            for (r in lines) {
                asked = ""
                val got = show(f, f.tokens(r[0]))
                val want = r[1].replace(Regex(" +"), " ").trim()
                // A space before ")" stays when espeak-ng has no sounds for the words there
                if (got.replace(" )", ")") == want.replace(" )", ")")) same++ else report.append("kitten-$lang\t${r[0]}\n  want $want\n  got  $got\n  not asked: $asked\n")
            }
            println("kitten-$lang: $same of ${lines.size} the same")
            bad += lines.size - same
        }
        val en = KittenEnglish(assets)
        val words = File(ref, "kitten-en.words.tsv").readLines().map { it.split('\t') }
        var same = 0
        for ((w, want) in words) {
            val got = en.pronounce(w)
            if (got == want) same++ else report.append("kitten-en\t$w want $want got $got\n")
        }
        println("kitten-en: $same of ${words.size} the same")
        bad += words.size - same
        File(ref, "kitten-diff.txt").writeText(report.toString())
        assertEquals("see kitten-diff.txt", 0, bad)
    }

    /** What the rules make of real text, to read by eye: KITTEN_READ = folder with <lang>.txt. */
    @Test fun readByEye() {
        val dir = System.getenv("KITTEN_READ")?.let(::File)
        assumeTrue(dir != null && dir.isDirectory)
        val en = KittenEnglish(assets)
        File(dir, "en.out").writeText(File(dir, "en.txt").readLines().joinToString("\n") { it + "\t" + show(en, en.tokens(it)) })
    }
}
