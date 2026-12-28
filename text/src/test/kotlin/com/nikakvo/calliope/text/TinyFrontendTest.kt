// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class TinyFrontendTest {
    private val ids = listOf("en", "es", "fr", "nl", "pt-br", "ru", "si", "tr")

    /** Says every letter as the sound "a": enough where the sounds do not matter. */
    private val anySound = Espeak { _, t -> t.split(' ').filter { it.isNotEmpty() }.joinToString(" ") { w -> w.map { "a" }.joinToString("_") } }

    /** Files of the app; the small models give no opinion. */
    private val assets = Files { _, ids -> FloatArray(ids.size * 3) }

    private class Files(val answer: (String, LongArray) -> FloatArray) : TinyData {
        override fun asset(name: String) = File("../ttsservice/src/main/assets/tiny/$name").readBytes()
        override fun logits(model: String, ids: LongArray) = answer(model, ids)
    }

    private fun names(f: TinyFrontend, text: String, closing: Char = '.') =
        f.encode(text, closing).map { t -> t.ids.joinToString(" ") { f.symbols[it.toInt()] } }

    @Test fun marksAndWords() {
        val f = TinyFrontend.of("es", anySound, assets)!!
        assertEquals(listOf("<bos> ¿ a a <sp> a ? <eos>"), names(f, "¿si o?"))
        assertEquals(listOf("<bos> a a , <eos>"), names(f, "si", ','))
        assertEquals(listOf("<bos> a a . \" <eos>"), names(f, "si.\""))
        assertTrue(names(f, "...").isEmpty())
    }

    @Test fun stressAndTags() {
        val f = TinyFrontend.of("es", { _, _ -> "(en)w_ˈɪ_t(es) k_ˌaɪ" }, assets)!!
        val t = f.encode("x", '.').single()
        assertEquals("<bos> w i t <sp> k aɪ . <eos>", t.ids.joinToString(" ") { f.symbols[it.toInt()] })
        assertEquals("0 0 1 0 0 0 2 0 0", t.stress.joinToString(" "))
        assertEquals(" aaa aa  ", String(CharArray(t.chars.size) { t.chars[it].toChar() }))
    }

    @Test fun longTextComesInParts() {
        for (id in ids) {
            val f = TinyFrontend.of(id, anySound, assets)!!
            val parts = f.encode(List(200) { when (id) { "ru" -> "бавод"; "en" -> "stamp"; else -> "abcde" } }.joinToString(" "), '.')
            assertTrue(parts.size >= 4)
            assertEquals(1000, parts.sumOf { p -> p.chars.count { it == 'a'.code } })
            for (p in parts) assertTrue(p.ids.size <= 302)
            if (id != "en") assertEquals(4, f.encode("a".repeat(1000), '.').size)
        }
    }

    @Test fun oddInputNeverFails() {
        for (id in ids) for (s in listOf(
            "", " ", ".", "\"", "'", "%", "R$", "$", "€", "0", "00", "-5", "1/0", "0/1", "99999999999999999999999", "R$ 99999999999999999999,5", "1.000.000.000.000.000.000.000",
            "€ 99999999999999999999", "\u0301", "\ud83d\ude00", "\ud83d", "32/13/2020", "25:99", "99:99 uur", "0-0-0000", "1º", "IIII. X", "A.", "'a'", "½", "٣", "x²", "3 °", "\u200d",
        )) TinyFrontend.of(id, anySound, assets)!!.encode(s, '.')
    }

    @Test fun english() {
        val f = TinyFrontend.of("en", anySound, assets)!!
        fun say(s: String) = f.encode(s, '.').joinToString(" | ") { t -> t.ids.drop(1).dropLast(1).joinToString(" ") { f.symbols[it.toInt()] } }
        assertEquals(say("Doctor Smith paid twenty dollars."), say("Dr. Smith paid $20."))
        assertTrue("ɹ ɛ d" in say("I have read it.") && "ɹ iː d" in say("I will read it."))
        // Unknown words, very long and strange ones
        for (s in listOf("Zxqwrtk", "ab".repeat(500), "xyz".repeat(300), "x-y-z-x-y", "k", "'", "''", "a'b'c", "{", "{HH AH0 L OW1}", "{x}", "\uE000abc\uE001", "\uE003\uE100\uE003",
            "<<<>>>", "((((", "1".repeat(400), "1/".repeat(100), "€" + "9".repeat(30), "#", "@@", "www.", "a@b.c", "Ss", "k!", "1:2:3", "00:00", "31/31/31", "²", "½½")) f.encode(s, '.')
    }

    @Test fun numbersInWords() {
        assertEquals("on beş temmuz iki bin on altı", TurkishNormalizer.normalize("15.07.2016"))
        assertEquals("üç dört kişi 1923te".replace("1923te", "bin dokuz yüz yirmi üçte"), TurkishNormalizer.normalize("3-4 kişi 1923'te"))
        assertEquals("dezenove reais e noventa centavos", BrazilianNormalizer.normalize("R$ 19,90"))
        assertEquals("duas pessoas às seis e meia", BrazilianNormalizer.normalize("2 pessoas às 6h30"))
    }

    /**
     * Comparison with the original Python code. TINY_REF = folder with <lang>.ref.tsv (text, tokens,
     * stress) and <lang>.espeak.tsv (every espeak call), made by ref.py of the test harness.
     */
    @Test fun sameAsOriginal() {
        val ref = System.getenv("TINY_REF")?.let(::File)
        assumeTrue(ref != null && ref.isDirectory)
        val report = StringBuilder()
        var bad = 0
        for (id in ids) {
            val file = when (id) { "fr" -> "fr2"; "pt-br" -> "ptbr2"; else -> id }
            fun rows(kind: String) = File(ref, "$file.$kind.tsv").readLines().filter { it.isNotEmpty() }.map { it.split('\t') }
            val answers = if (id == "ru" || id == "en") emptyMap() else rows("espeak").associate { (it[0] to it[1]) to it[2] }
            var asked = ""
            val models = if (File(ref, "$file.logits.tsv").isFile) rows("logits").associate { (it[0] to it[1]) to it[2] } else emptyMap()
            val data = Files { m, ids ->
                models[m to ids.joinToString(" ")]?.split(' ')?.let { a -> FloatArray(a.size) { a[it].toFloat() } } ?: FloatArray(ids.size * 3).also { asked += "[$m]" }
            }
            val f = TinyFrontend.of(id, { v, t -> answers[v to t] ?: "".also { asked += "[$t]" } }, data)!!
            var same = 0
            // Numbers of 16 digits and more are read digit by digit here, on purpose
            val lines = rows("ref").filter { !Regex("[0-9]{16}").containsMatchIn(it[0]) }
            for (r in lines) {
                asked = ""
                val t = f.tokens(r[0])
                val n = (0 until t.size)
                val got = if (n.none { t.isSound(it) }) "-" else (listOf(1) + n.map { f.symbols.indexOf(t.name(it)) } + 2).joinToString(" ") + "\t" +
                    (listOf(0) + n.map { t.stress(it) } + 0).joinToString(" ")
                val want = r.drop(1).joinToString("\t")
                if (got == want) same++ else report.append("$id\t${r[0]}\n  want ${show(f, want)}\n  got  ${show(f, got)}\n  not asked by the original: $asked\n")
            }
            println("$id: $same of ${lines.size} the same")
            bad += lines.size - same
        }
        File(ref, "diff.txt").writeText(report.toString())
        assertEquals("see diff.txt", 0, bad)
    }

    private fun show(f: TinyFrontend, s: String): String {
        val (ids, stress) = s.split('\t').takeIf { it.size == 2 } ?: return s
        val st = stress.split(' ')
        return ids.split(' ').mapIndexed { i, x -> f.symbols[x.toInt()] + if (st[i] == "0") "" else st[i] }.joinToString(" ")
    }
}
