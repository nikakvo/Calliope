// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Offset map and word timing. The fixtures hold real libpiper-style phonemes and
 * alignments (bg_BG-dimitar-medium, en_US-lessac-medium encoders with the duration
 * output, made by ~/harnesses/calliope/align/fixture.py).
 */
class WordTimingTest {
    /** Where the marks fall against the truth: the sounds the front end makes of the text before each word. */
    @Test fun easternMarks() {
        val ref = System.getenv("TINY_REF")?.let { java.io.File(it) }
        org.junit.Assume.assumeTrue(ref != null && java.io.File(ref, "ja.norm.tsv").isFile)
        val data = object : TinyData {
            override fun asset(name: String) = java.io.File("../ttsservice/src/main/assets/tiny/$name").readBytes()
            override fun logits(model: String, ids: LongArray) = FloatArray(ids.size * 3)
        }
        for (id in listOf("ja", "ko")) {
            val f = TinyFrontend.of(id, { _, _ -> "" }, data)!!
            val cases = java.io.File(ref, "$id.norm.tsv").readLines().map { it.substringBefore('\t') }.filter { it.length in 12..70 }.mapNotNull { text ->
                f.encode(text, '.').singleOrNull()?.let { text to it }
            }
            var n = 0
            var good = 0
            for ((text, t) in cases) {
                val marks = PieceWordTimer(text, f::sounds).nextSentence(IntArray(2 * t.chars.size) { t.chars[it / 2] }, IntArray(2 * t.chars.size) { 1 - it % 2 })
                for (m in marks) if (m.start > 0) {
                    val got = t.chars.take(m.sample).count { it > 32 && it.toChar() !in ",.?!;:" }
                    n++
                    if (kotlin.math.abs(f.sounds(text.substring(0, m.start)) - got) <= 3) good++
                }
            }
            println("$id marks: ${100 * good / n}% of $n words within 3 sounds")
            assertTrue("$id: $good of $n", good * 100 >= n * (if (id == "ja") 80 else 94))
        }
    }

    private val ctx = LanguageContext("bg", setOf("bg", "en"), { if (it == "bg") Script.CYRILLIC else Script.LATIN },
        { if (it == Script.LATIN) "en" else "bg" }, detect = false, minForeignWords = 1)
    private val dict = UserDictionary(listOf(DictEntry("bg", "Калиопа", "Калиопѐ"), DictEntry("bg", "ДНК", "де ен ка", matchCase = true)))
    private val rewrite: (MappedText, String) -> MappedText = { t, f -> dict.apply(Normalizer.normalize(t, f), f) }

    private fun plan(raw: String) = UtterancePlanner().planMapped(raw, ctx, null, rewrite)

    /** Original text of every word of [p] (as the highlight would show it). */
    private fun words(raw: String, p: Piece): List<String> {
        val src = assertNotNull(p.source).let { p.source!! }
        assertEquals(p.text, src.text)
        return Regex("[^ ]+").findAll(p.text).map { m -> src.span(m.range.first, m.range.last + 1)!!.let { raw.substring(it) } }.toList()
    }

    // ---- offset map -----------------------------------------------------------------

    @Test fun dateMapsToItsOriginalSpan() {
        val raw = "Днес е 07.12.2026 г. и вали."
        val p = plan(raw)
        assertEquals(1, p.size)
        assertEquals("Днес е седми декември две хиляди двадесет и шеста година и вали.", p[0].text)
        val w = words(raw, p[0])
        assertEquals("Днес", w[0])
        assertEquals("е", w[1])
        // Every word of the spoken date points at the written date
        for (i in 2..9) assertTrue("word $i -> ${w[i]}", w[i].startsWith("07.12.2026"))
        assertEquals("и", w[10])
        assertEquals("вали.", w[11])
    }

    @Test fun dictionaryEntryMapsToTheWrittenWord() {
        val raw = "Калиопа чете ДНК код."
        val p = plan(raw)
        assertEquals("Калиопѐ чете де ен ка код.", p[0].text)
        val w = words(raw, p[0])
        assertEquals(listOf("Калиопа", "чете", "ДНК", "ДНК", "ДНК", "код."), w)
    }

    @Test fun mixedBulgarianEnglishKeepsOffsets() {
        val raw = "Той каза: Hello world, приятелю."
        val p = plan(raw)
        assertTrue(p.size >= 2)
        val en = p.first { it.family == "en" }
        assertEquals("Hello world", words(raw, en).joinToString(" ").trimEnd(','))
        for (piece in p) {
            val sp = piece.source!!.span(0, piece.source!!.length)!!
            assertEquals(piece.text.filter { it.isLetter() }, raw.substring(sp).filter { it.isLetter() })
        }
    }

    @Test fun cleanupAndSpacesKeepOffsets() {
        val raw = "  Първа   дума\n\nвтора  дума.  "
        val p = plan(raw)
        val w = p.flatMap { words(raw, it) }
        assertEquals(listOf("Първа", "дума", "втора", "дума."), w)
    }

    @Test fun splitFirstPiecesKeepOffsets() {
        val raw = "Това е едно много дълго първо изречение, което има достатъчно думи, за да бъде разделено на две части от планировчика."
        val p = plan(raw)
        assertEquals(2, p.size)
        val all = p.flatMap { words(raw, it) }
        assertEquals(raw.split(" "), all)
    }

    // ---- time side --------------------------------------------------------------------

    @Test fun markClockAppliesTrimRateAndSpeed() {
        // 22050 Hz voice, 0.5 s in, 0.1 s trimmed, same output rate, normal speed
        assertEquals(8820L, MarkClock.frame(11025, 2205, 22050, 22050, 1f, 0))
        // Resampled to 24000 Hz
        assertEquals(9600L, MarkClock.frame(11025, 2205, 22050, 24000, 1f, 0))
        // Reader rate 2x: Sonic halves the time; frames before the piece are added
        assertEquals(1000L + 4410L, MarkClock.frame(11025, 2205, 22050, 22050, 2f, 1000))
        // A word inside the trimmed lead starts at the piece start
        assertEquals(500L, MarkClock.frame(100, 2205, 22050, 22050, 1f, 500))
    }

    // ---- phoneme words and aligner ----------------------------------------------------

    @Test fun phonemeWordsCountPhonemesNotEntries() {
        // ^ ^ a a b b ' ' ' ' c c , , $  -> words "ab" (2 phonemes) and "c" (1)
        val ph = "^^aabb  cc,,$".map { it.code }.toIntArray()
        val al = intArrayOf(10, 0, 5, 0, 7, 0, 3, 0, 9, 0, 2, 0, 4)
        val w = PhonemeWords.parse(ph, al)
        assertEquals(listOf(PhonemeWord(10, 22, 2), PhonemeWord(25, 34, 1)), w)
    }

    @Test fun wholeTextPastAPointAndALongNumber() {
        fun marks(text: String, said: String): List<String> {
            val sounds = said.map { it.code }.toIntArray()
            return PieceWordTimer(text).nextSentence(sounds, IntArray(sounds.size) { 100 }, ahead = IntArray(0)).map { text.substring(it.start, it.end) }
        }
        assertEquals(listOf("am", "8", "März", "in", "Berlin"), marks("am 8. März in Berlin.", "am axtn mɛrts in bɛrlin."))
        assertEquals(
            listOf("Gontar", "1746-1785", "died"),
            marks("Gontar (1746-1785), died.", "gontar sevntin handrid ænd forti siks tu sevntin handrid ænd eiti faiv daid."),
        )
    }

    @Test fun aTextSaidInParts() {
        val text = "Am 8. März war Olga in Berlin, sagt man."
        val parts = listOf("am axtn mɛrts", "var olga", "in bɛrlin, zakt man.").map { p -> p.map { it.code }.toIntArray() }
        val timer = PieceWordTimer(text)
        val got = parts.mapIndexed { i, p ->
            val ahead = parts.drop(i + 1).fold(IntArray(0)) { all, x -> all + ' '.code + x }
            timer.nextSentence(p, IntArray(p.size) { 100 }, ahead).map { text.substring(it.start, it.end) }
        }
        assertEquals(listOf(listOf("Am", "8", "März"), listOf("war", "Olga"), listOf("in", "Berlin", "sagt", "man")), got)
    }

    @Test fun vowelSignsBelongToTheWord() {
        val text = "\u0915\u0947 \u092C\u0948\u0920\u0947\u0964"
        val sounds = "ke bethe.".map { it.code }.toIntArray()
        val marks = PieceWordTimer(text).nextSentence(sounds, IntArray(sounds.size) { 100 })
        assertEquals(listOf("\u0915\u0947", "\u092C\u0948\u0920\u0947"), marks.map { text.substring(it.start, it.end) })
    }

    @Test fun alignerMergesClitics() {
        // "В началото беше" -> spoken "vnɐtʃaɫoto" "beʃe"
        val s = WordAligner.align(intArrayOf(1, 8, 4), intArrayOf(10, 4))
        assertArrayEquals(intArrayOf(0, 0, 1), s)
        // One number token read as three words
        val n = WordAligner.align(intArrayOf(3, 32, 4), intArrayOf(3, 5, 6, 9, 4))
        assertArrayEquals(intArrayOf(0, 1, 4), n)
    }

    private data class Fixture(val text: String, val sentences: List<Pair<IntArray, IntArray>>)

    private fun fixtures(name: String): List<Fixture> {
        val json = javaClass.classLoader!!.getResource(name)!!.readText()
        val texts = Regex("\"text\": \"((?:[^\"\\\\]|\\\\.)*)\"").findAll(json).map { it.groupValues[1].replace("\\\"", "\"") }.toList()
        val blocks = json.split(Regex("\"text\": ")).drop(1)
        fun arrays(block: String, key: String) = Regex("\"$key\": \\[([^\\]]*)]").findAll(block)
            .map { m -> m.groupValues[1].split(',').map { it.trim().toInt() }.toIntArray() }.toList()
        return texts.mapIndexed { i, t -> Fixture(t, arrays(blocks[i], "phonemes").zip(arrays(blocks[i], "alignments"))) }
    }

    private fun marks(text: String, f: Fixture): List<String> {
        val timer = PieceWordTimer(text)
        var offset = 0
        val out = ArrayList<String>()
        var lastSample = -1
        for ((ph, al) in f.sentences) {
            val m = timer.nextSentence(ph, al)
            for (x in m) {
                val abs = offset + x.sample
                assertTrue("marks in time order", abs > lastSample)
                lastSample = abs
                out.add(text.substring(x.start, x.end))
            }
            offset += al.sum()
        }
        return out
    }

    @Test fun realBulgarianAlignments() {
        val f = fixtures("wordtiming-bg.json")
        assertEquals(listOf("Здравейте", "днес", "е", "седми", "декември", "две", "хиляди", "двадесет", "и", "шеста", "година"),
            marks(f[0].text, f[0]))
        // Two sentences in one piece; clitics read as one word get one mark
        assertEquals(listOf("В началото", "беше", "словото", "И", "словото", "беше", "у Бога"), marks(f[1].text, f[1]))
        assertEquals(listOf("Той", "каза", "Ще", "дойда", "в осем", "часа", "но не", "дойде"), marks(f[2].text, f[2]))
        val en = marks(f[3].text, f[3])
        assertTrue(en.toString(), en.containsAll(listOf("Отворих", "файла", "Android", "Studio", "натиснах", "бутона")))
    }

    @Test fun realEnglishAlignmentsWithAbbreviation() {
        val f = fixtures("wordtiming-en.json")
        assertEquals(listOf("The", "quick", "brown", "fox", "jumps", "over", "the", "lazy", "dog"), marks(f[0].text, f[0]))
        // espeak ends a sentence after "Dr." too
        assertEquals(listOf("It's", "nine", "o'clock", "Dr", "Smith", "isn't", "here", "is", "he"), marks(f[1].text, f[1]))
    }

    @Test fun dateHighlightIsOneOriginalSpan() {
        val raw = "Здравейте, днес е 07.12.2026 г."
        val p = plan(raw)
        val f = fixtures("wordtiming-bg.json")[0]
        assertEquals(f.text, p[0].text)
        val timer = PieceWordTimer(p[0].text)
        val m = timer.nextSentence(f.sentences[0].first, f.sentences[0].second).toSource(p[0].source!!)
        assertEquals(listOf("Здравейте", "днес", "е", "07.12.2026 г"), m.map { raw.substring(it.start, it.end) })
    }
}
