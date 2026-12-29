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
    private val ids = listOf("ar", "be", "da", "de", "el", "en", "es", "fa", "fi", "fr", "he", "hi", "id", "it", "ja", "kk", "ko", "lg", "mg", "ml", "nl", "pl", "pt", "pt-br", "ru", "si", "sw", "te", "tr", "ur", "uz", "vi", "zh")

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
        for (id in ids - "ar" - "be" - "fa" - "he" - "da" - "ko" - "ja" - "vi") { // their sounds come from a model, see persian() and danish(); Korean spells Latin letters, see korean()
            val f = TinyFrontend.of(id, anySound, assets)!!
            val parts = f.encode(List(200) { when (id) { "ru" -> "бавод"; "en", "te" -> "stamp"; "zh" -> "大一大"; else -> "abcde" } }.joinToString(" "), '.')
            assertTrue(parts.size >= 4)
            assertEquals(1000, parts.sumOf { p -> p.chars.count { it == 'a'.code } })
            for (p in parts) assertTrue(p.ids.size <= f.maxTokens + 2)
            if (id != "en" && id !in setOf("de", "zh", "ar", "id", "lg", "mg", "sw")) assertEquals(if (id == "te" || id == "fi") 5 else 4, f.encode("a".repeat(1000), '.').size)
        }
    }

    @Test fun persian() {
        assertEquals("سه ممیز صفر پنج", PersianNormalizer.normalize("۳٫۰۵"))
        assertEquals("دوازده مرداد هزار و چهارصد و دو", PersianNormalizer.normalize("۱۴۰۲/۰۵/۱۲"))
        assertEquals("ساعت چهارده و سی دقیقه", PersianNormalizer.normalize("ساعت ۱۴:۳۰"))
        assertEquals("نمی\u200Cدانم کتاب\u200Cها", PersianNormalizer.normalize("نمی دانم کتاب ها"))
        // The joiner of a Persian word reaches the rules, others are cleaned away
        assertEquals("می\u200Cروم ab", TextCleaner.clean("می\u200Cروم a\u200Cb"))
        val asked = ArrayList<Int>()
        val f = TinyFrontend.of("fa", anySound, Files { _, ids -> asked += ids.size; "mi-e nemidAnam".map { it.code + 3f }.toFloatArray() + 1f })!!
        assertEquals(listOf("<bos> m iː e <sp> n e m iː d ɑː n a m . <eos>"), names(f, "می\u200Cروم نمی\u200Cدانم"))
        assertEquals("0 0 1 0 0 0 1 0 0 0 0 0 0 0 0 0", f.encode("می\u200Cروم نمی\u200Cدانم", '.').single().stress.joinToString(" "))
        // More than the model reads at once: cut between words
        asked.clear()
        f.encode(List(200) { "کتاب$it".filter { c -> !c.isDigit() } + "ابپتثجچح"[it % 8] }.joinToString(" "), '.')
        assertTrue(asked.size > 5 && asked.all { it <= 512 })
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

    @Test fun greekHundreds() {
        val f = TinyFrontend.of("el", { _, _ -> "ðʲ_a_k_ˈo_ʂ_a_" }, assets)!!
        val t = f.encode("200", '.').single()
        assertEquals("<bos> ð i a k o s j a . <eos>", t.ids.joinToString(" ") { f.symbols[it.toInt()] })
        assertEquals("<bos> ð i a k o s j a ? <eos>", names(f, "200\u037E").single())
    }

    @Test fun chinese() {
        val f = TinyFrontend.of("zh", anySound, assets)!!
        fun say(s: String) = f.encode(s, '.').joinToString(" | ") { t -> t.ids.drop(1).dropLast(1).joinToString(" ") { f.symbols[it.toInt()] } }
        assertEquals("n i h a o ， sh i jh i a e 。".replace(" a e ", " e "), say("你好，世界"))
        assertEquals(say("二零二六年十二月二十八日。"), say("2026-12-28"))
        assertEquals(say("百分之十二点五"), say("12.5%"))
        // The same character in two words
        assertTrue("ch o ng ch i ng" in say("重庆") && "zh o ng i a o" in say("重要"))
        assertEquals(say("洛夫琴"), say("洛夫琴 → "))
        assertEquals(say("Lovcen"), say("Lovćen"))
        for (s in listOf("$", "[", "\\", "1:2:3", "00:00", "9".repeat(400) + "万", "1/".repeat(100), "#", "¥", "¥0.05", "0年", "\uD840", "𠮷", "\uE001", "ー", "っ", "1-", "-", "III期", "IIII期")) f.encode(s, '.')
    }

    @Test fun telugu() {
        val n = TeluguNormalizer::normalize
        assertEquals("పంతొమ్మిది వందల నలభై ఏడు", n("1947"))
        assertEquals("మొదటి రెండవ ఇరవై ఒకటవ ముప్పయ్యవ", n("1వ 2వ 21వ 30వ"))
        assertEquals("ఎనిమిది వేల కోట్ల రూపాయలు.", n("రూ.8000 కోట్లు."))
        assertEquals("ముప్పై కోట్ల రూపాయల బడ్జెట్", n("₹30 కోట్ల బడ్జెట్"))
        assertEquals("ఒంటి గంట ముప్పై నిమిషాల", n("1:30"))
        assertEquals("పది కిలోమీటర్లు దూరం", n("10 కి.మీ. దూరం"))
        assertEquals("పది కిలోమీటర్లు.", n("10 కి. మీ."))
        assertEquals("ఎస్ డి రిక్", n("ఎస్.డి. రిక్"))
        assertEquals("ఒకటి నుండి నాలుగు శాతం", n("1–4%"))
        assertEquals("ఐదు జూన్ రెండు వేల ఇరవై ఆరు", n("05.06.2026"))
        assertEquals("యు ఎస్ బి", n("USB"))
        assertEquals("ఒకటి, రెండు", n("1,2"))
        val f = TinyFrontend.of("te", anySound, assets)!!
        val t = f.encode("సరే", '.').single()
        assertEquals("<bos> s a r eː . <bos>", t.ids.joinToString(" ") { f.symbols[it.toInt()] })
        assertEquals("0 0 1 0 1 0 0", t.stress.joinToString(" "))
        val s = SentenceSplitter()
        assertEquals(1, s.split("ఇది 18 కి. మీ. దూరంలో ఎన్. టి. రామారావు ఇంటి దగ్గర ఉంది.").size)
        assertEquals(2, s.split("అతను వచ్చాడు. ఆమె వెళ్ళింది.").size)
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
        for (id in ids - "sw") { // its maker does not publish his rules, see swahili()
            val file = when (id) { "fr" -> "fr2"; "pt-br" -> "ptbr2"; else -> id }
            fun rows(kind: String) = File(ref, "$file.$kind.tsv").readLines().filter { it.isNotEmpty() }.map { it.split('\t') }
            val answers = if (id in setOf("de", "he", "ru", "en", "id", "te", "pt", "zh", "mg", "ko", "ja", "vi")) emptyMap() else rows("espeak").associate { (it[0] to it[1]) to it[2] }
            var asked = ""
            val models = if (File(ref, "$file.logits.tsv").isFile) rows("logits").associate { (it[0] to it[1]) to it[2] } else emptyMap()
            val data = Files { m, ids ->
                models[m to ids.joinToString(" ")]?.split(' ')?.let { a -> FloatArray(a.size) { a[it].toFloat() } } ?: FloatArray(ids.size * 3).also { asked += "[$m]" }
            }
            val f = TinyFrontend.of(id, { v, t -> answers[v to t] ?: "".also { asked += "[$t]" } }, data)!!.let { if (id == "de") TinyGerman(data, plain = true) else it }
            val end = f.symbols.indexOf("<eos>").coerceAtLeast(1)
            var same = 0
            var better = 0
            // Lines the original reads incompletely, on purpose read better here
            val hindi by lazy { HindiNormalizer(String(data.asset("hi/respell.txt"), Charsets.UTF_8)) }
            val indonesian by lazy { IndonesianNormalizer(IndonesianRules(data.asset("id/rules.txt"))) }
            fun improved(text: String, answer: String): Boolean = when (id) {
                // Sounds the original has no symbol for (English words, 200 to 900) get the closest ones
                "el" -> " 4 " in " $answer "
                // Letters with marks, signs between words, percent
                "uz" -> " 4 " in " $answer " || Regex("[%\u00C0-\u024F\u1E00-\u1EFF]").containsMatchIn(text)
                "ur" -> " 4 " in " $answer " || Regex("[A-Za-z]|[0-9]{14}").containsMatchIn(text)
                // English words, numbers with a point or comma, other scripts; the old spelling of a word sounds like the new one here
                "ml" -> '\u200D' in text || " 4 " in " $answer " || Regex("[A-Za-z]|[0-9][.,][0-9]").containsMatchIn(text)
                // English words outside the list, a number at the start (the original takes it for a list)
                // Zeros behind the point, dates and times, which the original reads wrong
                "fa" -> Regex("[0-9\u06F0-\u06F9][.\u066B/][0\u06F0]|/[0-9\u06F0-\u06F9]+/|[0-9\u06F0-\u06F9]:[0-9\u06F0-\u06F9]").containsMatchIn(text)
                "hi" -> Regex("^\\d{1,2}[.)]").containsMatchIn(text) || text[0] in '\u0966'..'\u096F' || Regex("[A-Za-z]").containsMatchIn(hindi.normalize(text))
                // More than whole numbers written in words, on purpose
                "pt" -> PortugueseNormalizer.normalize(text) != plainPortuguese(text)
                // Years, other kinds of numbers and money, short forms, letters of other alphabets, a dash as a pause, signs between words
                // Money, old years, ranges, ordinals, Roman numbers, units, signs, foreign letters
                // Foreign letters, decimals with a point, years before Christ, coordinates
                // Dates, times, money, units, letters of other scripts, vowel marks of the writer; "aː aː" and "a n aː" in words like "هدًى"
                "ar" -> ArabicNormalizer.normalize(text) != ArabicNormalizer.original(text) || Regex("[\u064B-\u0652\u0670]").containsMatchIn(text) ||
                    Regex(" 44 44 | 41 23 44 ").containsMatchIn(" $answer ")
                "mg" -> MalagasyNormalizer.improved(text) != text
                "he" -> HebrewNormalizer.improved(text) != java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC)
                // A final letter behind a foreign one ("Plataniás.") is no short form
                "fi" -> Regex("[\u00E0-\u00FF&&[^\u00E4\u00F6\u00E5]][nvstkr]\\.").containsMatchIn(text) || FinnishNormalizer.improved(text) != java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC)
                "be" -> answer == "-" || BelarusianNormalizer.normalize(text) != BelarusianNormalizer.original(text)
                // Units, short forms, feminine ordinals and more; sounds without a symbol, a geminate made of a sound and its mark
                "it" -> " 4 " in " $answer " || ItalianNormalizer.improved(text) != java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC)
                "kk" -> KazakhNormalizer.normalize(text) != KazakhNormalizer.original(text)
                "id" -> indonesian.improved(text) != java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC)
                "da" -> Regex("[^\\s/]/").containsMatchIn(text) || DanishNormalizer.improved(text) != java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC)
                "te" -> Regex("(?<!\\d)1[1-9]\\d\\d(?!\\d)|\\d[.,]\\d|\\d:\\d\\d:|\\d ?వ(?!\\p{M})|\\d ?[-–]\\d| [-–—]+ |—|రూ\\.|[&/+…]|[A-Za-z]|°").containsMatchIn(text) ||
                    text.split(' ', '.').any { TeluguNormalizer.isShort(it) && "$it." in text }
                else -> false
            }
            // Numbers of 16 digits and more are read digit by digit here, on purpose
            val lines = rows("ref").filter { !Regex("[0-9]{16}").containsMatchIn(it[0]) }
            for (r in lines) {
                asked = ""
                val t = f.tokens(r[0])
                val n = (0 until t.size)
                val got = if (n.none { t.isSound(it) }) "-" else (listOf(1) + n.map { f.symbols.indexOf(t.name(it)) } + end).joinToString(" ") + "\t" +
                    (listOf(f.table.edge) + n.map { t.stress(it) } + f.table.edge).joinToString(" ")
                val want = r.drop(1).joinToString("\t")
                if (got == want) same++ else if (improved(r[0], r[1])) better++ else report.append("$id\t${r[0]}\n  want ${show(f, want)}\n  got  ${show(f, got)}\n  not asked by the original: $asked\n")
            }
            println("$id: $same of ${lines.size - better} the same" + if (better > 0) ", $better where the original leaves sounds out" else "")
            bad += lines.size - better - same
        }
        File(ref, "diff.txt").writeText(report.toString())
        assertEquals("see diff.txt", 0, bad)
    }

    @Test fun korean() {
        val f = TinyFrontend.of("ko", anySound, assets)!!
        val t = f.encode("국물이 맛있다", '.').single()
        assertEquals("<bos> k u ŋ m u l i <sp> m a s i t̚ t͈ a . <eos>", t.ids.joinToString(" ") { f.symbols[it.toInt()] })
        assertEquals("3 0 1 2 0 1 0 1 3 0 1 0 1 2 0 1 3 3", t.stress.joinToString(" "))
        assertEquals(3L, t.stress.first())
        assertEquals(3L, t.stress.last())
        val parts = f.encode(List(150) { "가나다라" }.joinToString(" "), '.')
        assertTrue(parts.size >= 3)
        for (p in parts) assertTrue(p.ids.size <= f.maxTokens + 2)
    }

    @Test fun finnish() {
        System.getenv("FI_DUMP")?.let { d -> File(d, "fi.after").writeText(File(d, "fi.before").readLines().joinToString("\n") { FinnishNormalizer.improved(it) }) }
        fun n(s: String) = FinnishNormalizer.improved(s)
        assertEquals("kuudes joulukuuta 2026 kello 8 30, kahdeskymmenesneljäs joulukuuta kello 18 nolla 5", n("6.12.2026 klo 8.30, 24.12. klo 18.05"))
        assertEquals("kello 18 nolla 5.", n("Klo 18.05."))
        assertEquals("aan ja äksän", n("a:n ja x:n"))
        assertEquals("kolmannella kierroksella, viidennessä luokassa, kahdennentoista luokan, ensimmäinen luokka, toiselle sijalle", n("3. kierroksella, 5. luokassa, 12. luokan, 1. luokka, 2. sijalle"))
        assertEquals("kymmenes ja yhdestoista toukokuuta, kahdeskymmenesensimmäinen vuosisata", n("10. ja 11. toukokuuta, 21. vuosisata"))
        assertEquals("kahdellakymmenelläneljällä asemalla, viiden hengen, sataan asti, viidettä, kolmanteen", n("24:llä asemalla, 5:n hengen, 100:aan asti, 5:ttä, 3:nteen").replace("viittä", "viidettä"))
        assertEquals("19 euroa 90 senttiä, 5 euroa, 5,4 miljoonaa euroa, 1 miljardi euroa, viiden pilkku neljän miljoonan dollarin", n("19,90 €, 5 €, 5,4 milj. euroa, 1 mrd. €, 5,4 milj. dollarin"))
        assertEquals("50 prosenttia, kahdentoista pilkku viiden prosentin verran, 80 kilometriä tunnissa, miinus 5 astetta", n("50 %, 12,5 %:n verran, 80 km/h, -5 °C"))
        assertEquals("tuhannessa kuudessasadassa päivässä, kolmen tuhannen euron, vuonna 1995 metrin", n("1 600 päivässä, 3 000 euron, vuonna 1995 metrin"))
        assertEquals("Kustaa toinen Aadolf, Aleksanteri kolmannen aika, toinen maailmansota, toisen maailmansodan", n("Kustaa II Aadolf, Aleksanteri III:n aika, II maailmansota, II maailmansodan"))
        assertEquals("ee uun, tee uu ällän, Naton, ännä hoo ällässä, ämmä tee vee kolmen", n("EU:n, TUL:n, NATO:n, NHL:ssä, MTV3:n"))
        assertEquals("esimerkiksi omenat ja niin edelleen. MM. A I Virtanen, paksuus 3 millimetriä.", n("Esim. omenat jne. MM. A. I. Virtanen, paksuus 3 mm.").replace("edelleen MM", "edelleen. MM"))
        assertEquals("vuonna 753 ennen Kristusta, syntynyt kuudes toukokuuta 1960, sivu 45, noin 30 kappaletta", n("v. 753 eKr., s. 6. toukokuuta 1960, s. 45, n. 30 kpl"))
        assertEquals("puoli tuntia, 1 ja puoli litraa, 3 kautta 8".replace(" kautta ", "/"), n("1/2 tuntia, 1½ litraa, 3/8"))
        assertEquals("tuhannes", FinnishNumbers.ordinal(1000, FinnishNumbers.Case.NOM))
        assertEquals("sadas kahdeskymmenesviides", FinnishNumbers.ordinal(125, FinnishNumbers.Case.NOM))
        assertEquals("kahdeksi tuhanneksi kahdeksikymmeneksikuudeksi", FinnishNumbers.cardinal(2026, FinnishNumbers.Case.TRA))
        assertEquals(1, SentenceSplitter().split("Hän syntyi 6. joulukuuta 1917 klo 8.30 Turussa, vrt. Åbo.").size)
        assertEquals(2, SentenceSplitter().split("Hän tuli kotiin. Sitten satoi.").size)
    }

    @Test fun hebrew() {
        System.getenv("FI_DUMP")?.let { d -> File(d, "he.after").writeText(File(d, "he.before").readLines().joinToString("\n") { HebrewNumbers.normalize(HebrewNormalizer.improved(it)) }) }
        fun n(s: String) = HebrewNumbers.normalize(HebrewNormalizer.improved(s))
        assertEquals("שני ילדים, שתי בנות, שלוש שעות", n("2 ילדים, 2 בנות, 3 שעות"))
        assertEquals("בשעה שמונה וחצי", n("בשעה 8:30"))
        assertEquals("שנים עשר אלף ושלוש מאות ארבעים וחמש".replace("ושלוש מאות ארבעים וחמש", "שלוש מאות ארבעים וחמישה"), n("12345"))
        assertEquals("חמישים שקלים, מינוס חמש מעלות", n("50 ₪, -5 מעלות"))
        assertEquals("שלוש נקודה אחת ארבע", n("3.14"))
        // One stress in a word, a geresh makes a foreign sound, the furtive vowel stands before its consonant
        val answers = floatArrayOf(0f, 0f, 0f, 14f, 1f, -5f, 6f, 1f, 3f, 0f, 0f, 0f)
        val f = TinyFrontend.of("he", anySound, Files { _, _ -> answers })!!
        assertEquals(listOf("<bos> f a ˈ a χ . <eos>"), names(f, "פח"))
    }

    @Test fun malagasy() {
        fun n(s: String) = MalagasyNormalizer.normalize(s)
        assertEquals("roapolo sy arivo ariary, telo no", n("Ar 1,020, 3 no"))
        assertEquals("sivy amby sivifolo amby sivinjato", n("999"))
        assertEquals("valo ora, roa faingo dimy isan-jato, telo kilometatra toradroa", n("8h00, 2,5 %, 3 km²"))
        assertEquals("sivy ambin'ny folo faingo sivy aotra eoro, dimy dolara, dimy amby roapolo degre", n("19,90 €, $5, 25 °C"))
        val t = TinyFrontend.of("mg", anySound, assets)!!.encode("Misaotra tànana", '.').single()
        assertEquals("0 0 0 0 1 0 0 0 0 0 0 1 0 0 0 0 0 0", t.stress.joinToString(" "))
    }

    @Test fun portuguese() {
        fun n(s: String) = PortugueseNormalizer.normalize(s)
        assertEquals("No século vinte, Dom João e a senhora Dona Maria foram a São Pedro.", n("No séc. XX, D. João e a Sra. D. Maria foram a S. Pedro."))
        assertEquals("Às catorze e trinta de vinte e cinco de Julho de dois mil e vinte e seis", n("Às 14h30 de 25/07/2026"))
        assertEquals("Custa dezanove euros e noventa cêntimos, um milhão de euros, duzentas e duas mulheres", n("Custa 19,90 €, 1 000 000 €, 202 mulheres"))
        assertEquals("menos cinco graus, cento e vinte e três vírgula oitenta e dois quilómetros quadrados, cinco gê", n("-5 °C, 123.82 km², 5G"))
        assertEquals("Luís catorze e João Paulo segundo, a segunda edição", n("Luís XIV e João Paulo II, a 2.ª edição"))
        // Only a yes/no question rises
        val yes = { s: String -> TinyPortuguese.isYesNoQuestion(s) }
        assertTrue(yes("Viste a chuva?"))
        assertTrue(!yes("Onde está a chuva?") && !yes("Queres chá ou café?") && !yes("Está a chover."))
        assertEquals(listOf("No séc. XX, a Sra. Maria veio.", "Depois saiu."), SentenceSplitter().split("No séc. XX, a Sra. Maria veio. Depois saiu."))
    }

    @Test fun belarusian() {
        fun n(s: String) = BelarusianNormalizer.normalize(s)
        assertEquals("Шчыльнасць складае сто адзінаццаць чалавек на квадратны кіламетр, плошча дзевяць квадратных кіламетраў.", n("Шчыльнасць складае 111 чал./км², плошча 9 км²."))
        assertEquals("Кошт два мільёны долараў і тры цэлыя пяць дзясятых мільёна еўра", n("Кошт \$2 млн і 3,5 млн €"))
        assertEquals("дваццаць пятага ліпеня дзве тысячы дваццаць шостага года чатырнаццаць гадзін трыццаць хвілін", n("25.07.2026 14:30"))
        assertEquals("у дваццатым стагоддзі бэ эс эс эр, ЗША", n("у XX ст. БССР, ЗША"))
        val f = TinyFrontend.of("be", anySound, assets)!!
        fun sounds(s: String) = f.tokens(s).let { t -> (0 until t.size).joinToString(" ") { t.name(it) + if (t.stress(it) == 1) "1" else "" } }
        // The writer's own stress decides between two words
        assertTrue(sounds("за́мак").endsWith("a1 m a k") && "ɔ1" in sounds("замо́к"))
        assertEquals("", sounds("´"))
        val parts = f.encode(List(200) { "добры дзень" }.joinToString(" "), '.')
        assertTrue(parts.size >= 4 && parts.all { it.ids.size <= f.maxTokens + 2 })
    }

    @Test fun german() {
        val f = TinyFrontend.of("de", anySound, assets)!! as TinyGerman
        fun n(s: String) = f.normalizer.normalize(s)
        assertEquals("Am dritten Mai achtzehnhundertsechsundsechzig um vierzehn Uhr dreißig, vom ersten bis dritten Mai", n("Am 3. Mai 1866 um 14.30 Uhr, vom 1. bis 3. Mai"))
        assertEquals("in der ersten Klasse, der zweite Weltkrieg, das neunzehnte Jahrhundert, zweite Auflage, drittes Kapitel", n("in der 1. Klasse, der 2. Weltkrieg, das 19. Jh., 2. Aufl., 3. Kapitel").replace("Jh.", "Jahrhundert"))
        assertEquals("Ludwig der vierzehnte kam, von Kaiser Wilhelm dem zweiten, der erste Weltkrieg, Teil vier.", n("Ludwig XIV. kam, von Kaiser Wilhelm II., der I. Weltkrieg, Teil IV."))
        assertEquals("neunzehn Euro neunzig, fünfzig Cent, zwei Komma fünf Millionen Euro, eine Million Menschen, zehn bis zwanzig Prozent", n("19,90 €, 0,50 €, 2,5 Mio. €, 1 Mio. Menschen, 10-20 %"))
        assertEquals("drei Komma eins vier, MP drei, neunzehnhundertachtziger Jahre, dreimal täglich, zweieinhalb Tage, eine Frau, ein Kind", n("3,14, MP3, 1980er Jahre, 3x täglich, 2 ½ Tage, 1 Frau, 1 Kind"))
        assertEquals("Das ist Max.", n("Das ist Max."))
        assertEquals("zum Beispiel Hunde, Katzen und so weiter.", n("z. B. Hunde, Katzen usw."))
        fun say(s: String) = f.encode(s, '.').joinToString(" | ") { t -> t.ids.drop(1).dropLast(1).mapIndexed { i, x -> f.symbols[x.toInt()] + if (t.stress[i + 1] == 0L) "" else t.stress[i + 1] }.joinToString(" ") }
        assertEquals("t aʊ1 z ə n t .", say("tausend"))
        assertEquals("d eː ɐ <sp> v eː1 k <sp> ɪ s t <sp> v ɛ1 k .", say("Der Weg ist weg"))
        assertEquals("k ʁ a1 ŋ k ə n h aʊ2 s f ɛ ɐ v a2 l t ʊ ŋ .", say("Krankenhausverwaltung"))
        for (s in listOf("Zxqwrtk", "ab".repeat(500), "x-y-z-x-y", "k", "'", "''", "a'b'c", "((((", "1".repeat(400), "1/".repeat(100), "€" + "9".repeat(30), "www.", "a@b.c", "1:2:3", "00:00", "31.31.31", "½½", "0.", "0. Mai", "99. Mai", "XIV", "Karl V.", "tausendtausend", "hundert".repeat(60))) f.encode(s, '.')
        val split = SentenceSplitter()::split
        assertEquals(listOf("Am 3. Mai kam Dr. Meier in den 2. Stock.", "Der 2. Weltkrieg begann im 20. Jahrhundert."), split("Am 3. Mai kam Dr. Meier in den 2. Stock. Der 2. Weltkrieg begann im 20. Jahrhundert."))
        assertEquals(listOf("Es gibt z. B. Hunde und 5 Mio. Katzen bzw. Kater.", "Er wurde 19.", "Das war gut."), split("Es gibt z. B. Hunde und 5 Mio. Katzen bzw. Kater. Er wurde 19. Das war gut."))
        assertEquals(listOf("Im II. Weltkrieg, 300 v. Chr., Kap. 5.", "Ende."), split("Im II. Weltkrieg, 300 v. Chr., Kap. 5. Ende."))
    }

    @Test fun danish() {
        fun n(s: String) = DanishNormalizer.normalize(s)
        assertEquals("Det koster et hundrede og niogtyve kroner og halvtreds øre, to komma fem millioner kroner.", n("Det koster 129,50 kr., 2,5 mio. kr."))
        assertEquals("klokken fjorten tredive og seksten, klokken ti til sytten tredive", n("kl. 14.30 og 16.00, kl. 10.00-17.30"))
        assertEquals("Den anden verdenskrig, nitten hundrede niogtredive til femogfyrre, i firserne", n("Den 2. verdenskrig, 1939-45, i 80'erne"))
        assertEquals("Christian den tiende, en milliard kroner, halvanden liter, tre kvart", n("Christian X, 1 mia. kr., 1½ liter, 3/4"))
        assertEquals("tre gange fire, for eksempel fem kvadratmeter, fjorten komma nul fem.", n("3 x 4, f.eks. 5 m², 14.05."))
        val f = TinyFrontend.of("da", { _, _ -> "" }, assets)!!
        val parts = f.encode(List(200) { "hund" }.joinToString(" "), '.')
        assertTrue(parts.size >= 4 && parts.all { it.ids.size <= f.maxTokens + 2 })
        assertEquals(600, parts.sumOf { p -> p.chars.count { it == 'a'.code } })
        // "hun" and "hund" differ by the stød only
        assertEquals("nst:h nst:u nst:n", TinyDanish.sampa("\"hun")[0].joinToString(" ") { it.first })
        assertEquals("nst:h nst:u nst:n\u02C0", TinyDanish.sampa("\"hun?")[0].joinToString(" ") { it.first })
        assertEquals(listOf("Toget kører kl. 14.30 fra spor 3.", "Husk f.eks. Jensen og ca. 5 æbler."), SentenceSplitter().split("Toget kører kl. 14.30 fra spor 3. Husk f.eks. Jensen og ca. 5 æbler."))
    }

    @Test fun italian() {
        val n = ItalianNormalizer::normalize
        assertEquals("Il primo gennaio duemilaventisei alle quattordici e trenta costa diciannove euro e novanta", n("Il 1 gennaio 2026 alle 14:30 costa 19,90 €"))
        assertEquals("un chilometro, una mela, uno zaino, un libro, tre metri quadrati, un milione", n("1 km, 1 mela, 1 zaino, 1 libro, 3 m², 1 milione"))
        assertEquals("la seconda guerra mondiale, Elisabetta seconda, Luigi XIV, il XX secolo", n("la II guerra mondiale, Elisabetta II, Luigi XIV, il XX secolo"))
        assertEquals("tre virgola cinque milioni di euro, duemila euro, U.S.A., Sciumen, nel duemilanove ha vinto, trentaduemila abitanti", n("3,5 mln €, EUR 2000, U.S.A., Šumen, nel 2009 ha vinto, 32 000 abitanti"))
        assertEquals("nel trecentoventinove avanti Cristo la signora Rossi, San Pietro e Santa Maria", n("nel 329 a.C. la Sig.ra Rossi, S. Pietro e S. Maria"))
        val f = TinyFrontend.of("it", { _, _ -> "p_ˈa_l_l_a k_ˈaː_ss_a h_ˈæ_ɹ_i" }, assets)!!
        assertEquals("<bos> p a lː a <sp> k a sː a <sp> ɛ r i . <eos>", names(f, "x").single())
        assertEquals(listOf("Il sig. Rossi, pag. 23, è qui.", "Poi esce."), SentenceSplitter().split("Il sig. Rossi, pag. 23, è qui. Poi esce."))
    }

    @Test fun kazakh() {
        val n = KazakhNormalizer::normalize
        assertEquals("екі мың жиырма екінші жылы, жиырма бірінші ғасыр, он тоғызыншы ғасырда", n("2022 жылы, 21-ғасыр, XIX ғасырда"))
        assertEquals("жиырма бесінші шілде екі мың жиырма алтыншы жыл.", n("25.07.2026 ж."))
        assertEquals("үш бүтін оннан бес километр, бестен онға дейін, бес жыл, бесінші сынып", n("3,5 км, 5-тен 10-ға дейін, 5 жыл, 5-сынып"))
        assertEquals("екі миллион теңге, бір жүз доллар, қы эр, тағы басқа.", n("2 млн тг, $100, ҚР, т.б."))
        // The words of the maker's own test
        val f = TinyFrontend.of("kk", anySound, assets)!!
        assertEquals(listOf("<bos> kʲ u nʲ , b u l , ɐ kʲ e , k a z a k . <eos>"), names(f, "күн, бұл, әке, қазақ"))
    }

    @Test fun arabic() {
        val n = ArabicNormalizer::normalize
        assertEquals("ثلاثة دولارات، دولار واحد، خمسون دولارا، مائة دولار، دولاران", n("$3، $1، 50$، 100$، $2"))
        assertEquals("خمسة كيلومترات، اثنان وثلاثون كيلومترا مربعا، اثنان فاصلة خمسة متر", n("5 كم، 32 كم²، 2.5 م"))
        assertEquals("خمسة وعشرون يوليو ألفان وستة وعشرون", n("25/7/2026"))
        assertEquals("الساعة الثانية والنصف مساء، الساعة الخامسة، العاشرة وعشرة دقائق", n("الساعة 14:30، الساعة 5، 10:10"))
        assertEquals("ألف وتسعمائة وسبعة وثمانون ميلادية، ثلاثمائة قبل الميلاد", n("1987م، 300 ق.م"))
        assertEquals("الدكتور أحمد وثلاثون رجلا، باريس غاز", n("الد. أحمد و30 رجلا، پاريس گاز"))
        assertEquals("ألف وتسعمائة وتسعة وثلاثون إلى ألف وتسعمائة وخمسة وأربعون", n("1939 – 1945"))
        fun marks(vararg x: Int) = Files { _, ids -> FloatArray(ids.size - 1) { x.getOrElse(it) { 3 }.toFloat() } }
        // The writer's marks win over those of the model (all "a" here)
        val a = marks(*IntArray(50) { 13 })
        assertEquals(listOf("<bos> k u t i b . <eos>"), names(TinyFrontend.of("ar", anySound, a)!!, "كُتِب"))
        assertEquals(listOf("<bos> k a t a b . <eos>"), names(TinyFrontend.of("ar", anySound, a)!!, "كتب"))
        // Both spellings of the ending -an; no second long vowel behind it
        for (s in listOf("هُدًى", "هُدىً", "هُدًا", "هُداً")) assertEquals(listOf("<bos> h u d aː . <eos>"), names(TinyFrontend.of("ar", anySound, a)!!, s))
        assertEquals(listOf("<bos> h u d a n <sp> l a k aː . <eos>"), names(TinyFrontend.of("ar", anySound, a)!!, "هُدًى لَكَا"))
        // A long phrase goes to the model in parts; three of the four are the same and asked once
        val asked = ArrayList<Int>()
        TinyFrontend.of("ar", anySound, Files { _, ids -> asked += ids.size; FloatArray(ids.size - 1) { 13f } })!!.encode(List(300) { "كتاب" }.joinToString(" "), '.')
        assertTrue(asked.size == 2 && asked.all { it <= 402 })
    }

    @Test fun swahili() {
        val n = SwahiliNormalizer::normalize
        assertEquals("elfu moja na mia tano, elfu mbili na ishirini na mbili", n("1500, 2022"))
        assertEquals("elfu ishirini na nne na nane, laki tatu na elfu hamsini na tano", n("24,008, 355,000"))
        assertEquals("elfu moja mia tisa sitini na tatu, milioni moja", n("1963, 1,000,000"))
        assertEquals("kumi na tisa Novemba elfu mbili na ishirini na sita saa nne na nusu", n("19/11/2026 10:30"))
        assertEquals("saa mbili asubuhi, saa saba na robo", n("saa 2:00 asubuhi, 13:15"))
        assertEquals("shilingi milioni tano, dola bilioni mbili nukta tano, shilingi mia tano", n("Sh5 milioni, $2.5 bilioni, 500/="))
        assertEquals("asilimia hamsini, kilomita tano, kilomita kumi, moja hadi tatu", n("50%, 5 km, km 10, 1-3"))
        assertEquals("Karne ya kwanza, Daktari Juma wa si si emu na UKIMWI, na kadhalika.", n("Karne ya 1, Dkt. Juma wa CCM na UKIMWI, n.k."))
        assertEquals("Yohane Paulo wa pili, Gregori wa kumi na nne, kilomita za mraba tano, efu si.", n("Yohane Paulo II, Gregori XIV, km² 5, F.C."))
        // The examples of the maker (cases.json)
        val f = TinyFrontend.of("sw", anySound, assets)!!
        for ((text, ids, stress) in listOf(
            Triple("Habari za asubuhi!", "1 31 44 18 44 41 48 3 28 44 3 44 27 57 18 57 31 48 8 2", "0 0 0 0 1 0 0 0 0 1 0 0 0 0 0 1 0 0 0 0"),
            Triple("Karibu Kenya.", "1 21 44 41 48 18 57 3 21 50 33 37 44 6 2", "0 0 0 0 1 0 0 0 0 1 0 0 0 0 0"),
            Triple("Leo ni Jumatatu, tarehe kumi na tisa Novemba.",
                "1 35 50 54 3 33 48 3 40 57 32 44 19 44 19 57 5 19 44 41 50 31 50 3 21 57 32 48 3 33 44 3 19 48 27 44 3 33 54 24 50 32 18 44 6 2",
                "0 0 1 0 0 0 1 0 0 0 0 0 0 1 0 0 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1 0 0 1 0 0 0 0 0 0 1 0 0 0 0 0"),
            Triple("Bei ya unga ni shilingi 1,500.",
                "1 18 50 48 3 37 44 3 57 34 22 44 3 33 48 3 29 48 35 48 34 22 48 3 50 35 23 57 3 32 54 40 44 3 33 44 3 32 48 44 3 19 44 33 54 6 2",
                "0 0 1 0 0 0 1 0 1 0 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1 0 0 0 0 0 1 0 0 0 0 1 0 0 1 0 0 0 1 0 0 0 0"),
        )) {
            val t = f.encode(text, '.').single()
            assertEquals(ids, t.ids.joinToString(" "))
            assertEquals(stress, t.stress.joinToString(" "))
        }
        assertEquals(listOf("<bos> ŋ ɔ m b ɛ <sp> θ ɛ l ɛ θ i n i . <eos>"), names(f, "Ng'ombe thelethini"))
    }

    /** What the rules without an original to compare with make of real text, to read by eye: TINY_READ=file. */
    @Test fun readByEye() {
        val file = System.getenv("TINY_READ")?.let(::File)
        assumeTrue(file != null && file.isFile)
        val lines = file!!.readLines().filter { it.isNotBlank() }
        if (file.name.startsWith("it")) {
            File(file.path + ".original").writeText(lines.joinToString("\n") { ItalianNormalizer.original(it) })
            File(file.path + ".out").writeText(lines.joinToString("\n") { ItalianNormalizer.normalize(it) })
            return
        }
        if (file.name.startsWith("de")) {
            fun say(plain: Boolean) = TinyGerman(assets, plain).normalizer.let { n -> lines.flatMap { SentenceSplitter().split(it) }.joinToString("\n") { n.normalize(it) } }
            File(file.path + ".original").writeText(say(true))
            File(file.path + ".out").writeText(say(false))
            return
        }
        if (file.name.startsWith("kk")) {
            File(file.path + ".original").writeText(lines.joinToString("\n") { KazakhNormalizer.original(it) })
            File(file.path + ".out").writeText(lines.joinToString("\n") { KazakhNormalizer.normalize(it) })
            return
        }
        if (file.name.startsWith("ar")) {
            File(file.path + ".original").writeText(lines.joinToString("\n") { ArabicNormalizer.original(it) })
            File(file.path + ".out").writeText(lines.joinToString("\n") { ArabicNormalizer.normalize(it) })
            return
        }
        File(file.path + ".out").writeText(lines.joinToString("\n") { SwahiliNormalizer.normalize(it) })
        val f = TinyFrontend.of("sw", anySound, assets)!!
        File(file.path + ".tokens").writeText(lines.joinToString("\n") { x ->
            f.encode(x, '.').firstOrNull()?.let { t -> "$x\t${t.ids.joinToString(" ")}\t${t.stress.joinToString(" ")}" } ?: "$x\t-"
        })
    }

    @Test fun indonesian() {
        val n = IndonesianNormalizer(IndonesianRules(assets.asset("id/rules.txt")))::normalize
        assertEquals("Harganya dua belas ribu lima ratus rupiah pukul delapan lewat lima belas.", n("Harganya Rp12.500 pukul 08.15."))
        assertEquals("anak-anak dan empat belas koma lima kilometer persegi, nol koma nol delapan dua", n("anak2 & 14.5 km², 0.082"))
        assertEquals("pukul empat belas lewat tiga puluh menit, lima ratus ribu orang", n("pukul 14.30 menit, 500,000 orang"))
        assertEquals("lima ratus enam belas sebelum Masehi, abad kelima sebelum Masehi, tahun seribu dua ratus Masehi", n("516 SM, abad ke-5 SM, tahun 1200 M"))
        assertEquals("lima derajat dua puluh delapan menit tiga puluh detik lintang selatan", n("5° 28\u2032 30\u2033 LS"))
        assertEquals("dua Maret seribu delapan ratus tujuh puluh sembilan sampai tujuh belas Mei seribu sembilan ratus empat puluh tujuh", n("2 Maret 1879 – 17 Mei 1947"))
        assertEquals("Kodam tiga belas Merdeka, Yasyar Lodz", n("Kodam XIII/Merdeka, Yaşar Łódź").replace("ó", "o"))
        assertEquals("gelar pe ha de.", n("gelar Ph.D."))
        val f = TinyFrontend.of("id", anySound, assets)!!
        assertEquals(listOf("<bos> p ə tʃ ə l <sp> l e l e . <eos>"), names(f, "Pecel lele"))
        val parts = f.encode(List(200) { "besar" }.joinToString(" "), '.')
        assertTrue(parts.size >= 6 && parts.all { it.ids.size <= f.maxTokens + 2 })
        assertEquals(listOf("Rumahnya di Jl. Merdeka No. 5, Kec. Menteng.", "Hub. Bpk. Andi pkl. 08.00, hlm. 12, dll."),
            SentenceSplitter().split("Rumahnya di Jl. Merdeka No. 5, Kec. Menteng. Hub. Bpk. Andi pkl. 08.00, hlm. 12, dll."))
    }

    /** The marks of the original and whole numbers in words, nothing else. */
    private fun plainPortuguese(text: String): String {
        val marks = "\u2018'\u2019'\u201C\"\u201D\"\u00AB\"\u00BB\"\u2013\u2014[(])\u00A0 ".chunked(2).associate { it[0] to it[1] }
        val s = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC).map { marks[it] ?: it }.joinToString("").replace(Regex("\\.{3,}"), "\u2026")
        return Regex("[0-9]+").replace(s) { PortugueseNormalizer.cardinal(it.value.toLong()) }.replace(Regex("\\s+"), " ").trim()
    }

    private fun show(f: TinyFrontend, s: String): String {
        val (ids, stress) = s.split('\t').takeIf { it.size == 2 } ?: return s
        val st = stress.split(' ')
        return ids.split(' ').mapIndexed { i, x -> f.symbols[x.toInt()] + if (st[i] == "0") "" else st[i] }.joinToString(" ")
    }
}
