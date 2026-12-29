// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageSegmenterTest {
    private val scripts = mapOf("bg" to Script.CYRILLIC, "ru" to Script.CYRILLIC, "uk" to Script.CYRILLIC,
        "en" to Script.LATIN, "es" to Script.LATIN, "de" to Script.LATIN, "fr" to Script.LATIN, "el" to Script.GREEK)

    /** Fake level 2: returns fixed results for known texts, nothing for others. */
    private class Fake(val known: Map<String, Pair<String, Float>>) : LanguageDetector {
        val calls = ArrayList<String>()
        override fun detect(text: String, candidates: List<String>): Detection? {
            calls += text
            // Exact text, else a part of a known text (the agreement check asks for sub-spans)
            val (l, p) = (known.entries.firstOrNull { LanguageSegmenter.modelText(it.key) == text }
                ?: known.entries.firstOrNull { LanguageSegmenter.modelText(it.key).contains(text) })?.value ?: return null
            return Detection(candidates.associateWith { if (it == l) p else (1f - p) / (candidates.size - 1) }, 0.9f)
        }
    }

    private fun ctx(main: String, det: LanguageDetector? = null, installed: Set<String> = setOf("bg", "ru", "uk", "en", "es", "de"), detect: Boolean = true) =
        LanguageContext(main, installed, { scripts[it] ?: Script.LATIN },
            { s -> mapOf(Script.LATIN to "en", Script.CYRILLIC to "bg").getValue(s).takeIf { it in installed } }, det, detect)

    private val seg = LanguageSegmenter()
    private fun fams(rs: List<Run>) = rs.map { it.family to it.text }

    @Test fun foreignScriptAtAnyLength() {
        // Level 1: two Cyrillic words in a Spanish sentence get the Bulgarian voice
        assertEquals(
            listOf("es" to "Se dice", "bg" to "на английски", "es" to "en el libro."),
            fams(seg.runs("Se dice на английски en el libro.", ctx("es"))),
        )
        assertEquals(listOf("bg" to "Отвори", "en" to "Google Maps", "bg" to "и натисни."),
            fams(seg.runs("Отвори Google Maps и натисни.", ctx("bg"))))
    }

    @Test fun everyIndianScriptIsItsOwn() {
        val s = mapOf("hi" to Script.DEVANAGARI, "mr" to Script.DEVANAGARI, "ta" to Script.TAMIL, "mni" to Script.MEITEI, "en" to Script.LATIN)
        val c = LanguageContext("hi", s.keys, s::getValue, { x -> s.entries.firstOrNull { it.value == x }?.key })
        assertEquals(listOf("hi" to "यह तमिल है:", "ta" to "வணக்கம் நண்பரே", "en" to "good morning", "mni" to "ꯑꯩꯒꯤ ꯐꯣꯟ"),
            fams(seg.runs("यह तमिल है: வணக்கம் நண்பரே good morning ꯑꯩꯒꯤ ꯐꯣꯟ", c)))
        // No voice for the script: the main voice
        assertEquals(listOf("hi" to "यह बांग्ला है", "hi" to "আমার নাম"), fams(seg.runs("यह बांग्ला है আমার নাম", c)))
    }

    @Test fun singleLettersRomanNumeralsAndNumbersFollowTheRun() {
        assertEquals(listOf("bg" to "Глава IV започва в XIV век, буквата A е първа."),
            fams(seg.runs("Глава IV започва в XIV век, буквата A е първа.", ctx("bg"))))
        assertEquals(listOf("bg" to "През 1999 г."), fams(seg.runs("През 1999 г.", ctx("bg"))))
        assertEquals(listOf("bg" to "Беседа, 25.II.1940 г."), fams(seg.runs("Беседа, 25.II.1940 г.", ctx("bg"))))
    }

    @Test fun hintLettersDecideAtThreeWords() {
        // ы and э only fit Russian among bg / ru / uk
        assertEquals(listOf("bg" to "Той каза:", "ru" to "„Вы это сами знаете“", "bg" to "и замълча."),
            fams(seg.runs("Той каза: „Вы это сами знаете“ и замълча.", ctx("bg"))))
        // Two words are not enough for a hint
        val f = Fake(mapOf("Той каза: „Вот это“ и замълча." to ("bg" to 0.7f)))
        assertEquals(listOf("bg" to "Той каза: „Вот это“ и замълча."),
            fams(seg.runs("Той каза: „Вот это“ и замълча.", ctx("bg", f))))
        // A fully Russian sentence of short clauses
        assertEquals(listOf("ru" to "Я знаю это, потому что вы правы."),
            fams(seg.runs("Я знаю это, потому что вы правы.", ctx("bg"))))
        // ß in a 3-word clause of an English sentence
        assertEquals(listOf("en" to "He wrote", "de" to "„Die große Straße“", "en" to "in 1920."),
            fams(seg.runs("He wrote „Die große Straße“ in 1920.", ctx("en"))))
    }

    @Test fun modelDecidesSameScriptClauses() {
        val f = Fake(mapOf("„The Lord of the Rings“" to ("en" to 0.98f), "Leí" to ("es" to 0.99f)))
        assertEquals(listOf("es" to "Leí", "en" to "„The Lord of the Rings“", "es" to "dos veces."),
            fams(seg.runs("Leí „The Lord of the Rings“ dos veces.", ctx("es", f))))
    }

    @Test fun unsureModelKeepsMainLanguage() {
        val f = Fake(mapOf("„The Lord of the Rings“" to ("en" to 0.85f)))
        assertEquals(listOf("es" to "Leí „The Lord of the Rings“ dos veces."),
            fams(seg.runs("Leí „The Lord of the Rings“ dos veces.", ctx("es", f))))
    }

    @Test fun cyrillicSpellingRulesExcludeLanguages() {
        // "ь" before a consonant is never Bulgarian: Russian is sure at 3 words without a model
        // (with Ukrainian installed too the letters would not decide between ru and uk)
        assertEquals(listOf("bg" to "Той каза:", "ru" to "„Надо учиться жить“", "bg" to "и си отиде."),
            fams(seg.runs("Той каза: „Надо учиться жить“ и си отиде.", ctx("bg", installed = setOf("bg", "ru", "en")))))
        // "ъ" before a consonant is never Russian: the model may not pick Russian
        val f = Fake(mapOf("Вие владате вашия ум и съм доволен." to ("ru" to 0.99f)))
        assertEquals(listOf("bg" to "Вие владате вашия ум и съм доволен."), fams(seg.runs("Вие владате вашия ум и съм доволен.", ctx("bg", f))))
    }

    @Test fun oneRussianTitleDoesNotPullTheBulgarianSentence() {
        val s = "През 1918 г. Есенин основава собствено издателство, наречено „Трудовая артель художников слова“."
        val f = Fake(mapOf("Трудовая артель художников слова" to ("ru" to 0.8f)))
        assertEquals(listOf("bg" to "През 1918 г. Есенин основава собствено издателство, наречено", "ru" to "„Трудовая артель художников слова“."),
            fams(seg.runs(s, ctx("bg", f))))
    }

    @Test fun foreignCyrillicRunUsesTheModel() {
        // A Russian quote in an English book: the model decides (5+ words, 0.85), not the veto
        val text = "He often quoted his favourite line, «Я не люблю, когда мне лезут в душу», and then went back to English."
        val f = Fake(mapOf("«Я не люблю, когда мне лезут в душу»," to ("ru" to 0.97f), "«Я не люблю, когда мне лезут в душу»" to ("ru" to 0.97f)))
        val r = fams(seg.runs(text, ctx("en", f)))
        assertEquals(listOf("en", "ru", "en"), r.map { it.first })
        // Short or unsure: the script's preferred language
        val short = "The play «Алиса в стране чудес» was a hit."
        assertEquals(listOf("en", "bg", "en"), fams(seg.runs(short, ctx("en", Fake(mapOf("«Алиса в стране чудес»" to ("ru" to 0.99f)))))).map { it.first })
        val unsure = Fake(mapOf("«Я не люблю, когда мне лезут в душу»," to ("ru" to 0.70f), "«Я не люблю, когда мне лезут в душу»" to ("ru" to 0.70f)))
        assertEquals(listOf("en", "bg", "en"), fams(seg.runs(text, ctx("en", unsure))).map { it.first })
    }

    @Test fun cyrillicNeedsFiveWordsForTheModel() {
        val text = "Той каза: „Как дела, мой друг“ и седна."
        val f = Fake(mapOf("„Как дела, мой друг“" to ("ru" to 0.99f)))
        assertEquals(listOf("bg" to text), fams(seg.runs(text, ctx("bg", f))))
        // Spelling rules out Bulgarian (ь before a consonant): the model picks between ru and uk
        val long = "Той каза: „Как поживаешь мой старый друг“ и седна."
        val f2 = Fake(mapOf("„Как поживаешь мой старый друг“" to ("ru" to 0.90f)))
        assertEquals(listOf("bg" to "Той каза:", "ru" to "„Как поживаешь мой старый друг“", "bg" to "и седна."),
            fams(seg.runs(long, ctx("bg", f2))))
        // Without such a letter the model may not move a Cyrillic clause away from Bulgarian
        val bgLike = "Той каза: „Как дела имате вие днес приятели“ и седна."
        val f3 = Fake(mapOf("„Как дела имате вие днес приятели“" to ("ru" to 0.99f)))
        assertEquals(listOf("bg" to bgLike), fams(seg.runs(bgLike, ctx("bg", f3))))
    }

    @Test fun wholeSentenceFirstThenClauses() {
        val s = "This is an English sentence, la casa es grande."
        val f = Fake(mapOf("This is an English sentence," to ("en" to 0.97f), "la casa es grande." to ("es" to 0.99f)))
        // Only the whole sentence is sure: it decides every clause
        val g = Fake(mapOf("Yes, of course, my friend." to ("en" to 0.99f)))
        assertEquals(listOf("en" to "Yes, of course, my friend."), fams(seg.runs("Yes, of course, my friend.", ctx("es", g))))
        assertEquals(listOf("en" to "This is an English sentence,", "es" to "la casa es grande."), fams(seg.runs(s, ctx("es", f))))
    }

    @Test fun fullyForeignSentenceOfShortClauses() {
        val s = "Yes, of course, my friend."
        val f = Fake(mapOf(s to ("en" to 0.99f)))
        assertEquals(listOf("en" to s), fams(seg.runs(s, ctx("es", f))))
    }

    @Test fun namesAndFragmentsAreNoEvidence() {
        // ñ / ó in names do not make an English clause Spanish
        assertEquals(listOf("en" to "As José Esteban Muñoz wrote, wildness is a spirit (219) that belongs to nobody."),
            fams(seg.runs("As José Esteban Muñoz wrote, wildness is a spirit (219) that belongs to nobody.", ctx("en"))))
        // Low total probability: the model does not see any installed language
        val low = LanguageDetector { _, c -> Detection(c.associateWith { if (it == "es") 0.99f else 0.01f }, 0.01f) }
        assertEquals(listOf("en" to "His attraction, tion to falconry, was less."), fams(seg.runs("His attraction, tion to falconry, was less.", ctx("en", low))))
    }

    @Test fun clauseWithoutLettersFollowsThePreviousClause() {
        val f = Fake(mapOf("„The Dark Side of the Moon“" to ("en" to 0.99f)))
        assertEquals(listOf("es" to "Publicaron", "en" to "„The Dark Side of the Moon“ (1973)", "es" to "y otros."),
            fams(seg.runs("Publicaron „The Dark Side of the Moon“ (1973) y otros.", ctx("es", f))))
    }

    @Test fun modelSeesTextWithoutPunctuation() {
        assertEquals("Oh no Not another fucking elf", LanguageSegmenter.modelText("«Oh no! Not another fucking elf!»"))
        assertEquals("The Lord of the Rings don't", LanguageSegmenter.modelText("(The Lord of the Rings) - don\u2019t…"))
    }

    @Test fun switchNeedsSubSpansToAgree() {
        // The model is sure about the clause but not about it without its first word
        val f = LanguageDetector { t, c ->
            val l = if (t == "In actual fact really") "es" else "en"
            Detection(c.associateWith { if (it == l) 0.99f else 0.01f }, 0.9f)
        }
        assertEquals(listOf("en" to "In actual fact really, it works."), fams(seg.runs("In actual fact really, it works.", ctx("en", f))))
    }

    @Test fun noWordByWordSplitInsideAClause() {
        val f = Fake(mapOf("Ich sage the quick brown fox jumps" to ("de" to 0.6f)))
        assertEquals(listOf("de" to "Ich sage the quick brown fox jumps"), fams(seg.runs("Ich sage the quick brown fox jumps", ctx("de", f))))
        assertEquals(1, seg.runs("Ich sage the quick brown fox jumps", ctx("de", f)).size)
    }

    @Test fun onlyInstalledLanguages() {
        // Without Russian installed the hint letters cannot pick it
        val c = ctx("bg", installed = setOf("bg", "en"))
        assertEquals(listOf("bg" to "Той каза: „Вы это сами знаете“ и замълча."),
            fams(seg.runs("Той каза: „Вы это сами знаете“ и замълча.", c)))
    }

    @Test fun clausesSplitAtPunctuationQuotesAndDashes() {
        fun cl(s: String) = Clauses.split(s.split(' ')).map { it.joinToString(" ") }
        assertEquals(listOf("Той прочете", "„The Lord of the Rings“", "вчера."), cl("Той прочете „The Lord of the Rings“ вчера."))
        assertEquals(listOf("one,", "two;", "three (four five)", "six"), cl("one, two; three (four five) six").let { listOf(it[0], it[1], it[2] + " " + it[3], it[4]) })
        assertEquals(listOf("Казах -", "това е"), cl("Казах - това е"))
    }

    @Test fun plannerAppliesRewritePerLanguageAndDetectionOff() {
        val p = UtterancePlanner().plan("Той каза: „Вы это сами знаете“ и замълча.", ctx("bg")) { t, f -> "$f:$t" }
        assertEquals(listOf("bg", "ru", "bg"), p.map { it.family })
        assertEquals("ru:„Вы это сами знаете“", p[1].text)
        // Detection off = old behaviour: by script only, short foreign runs stay with the main voice
        val off = UtterancePlanner().plan("Той каза: „Вы это сами знаете“ и Google Maps.", ctx("bg", detect = false))
        assertEquals(listOf("bg"), off.map { it.family })
    }
}
