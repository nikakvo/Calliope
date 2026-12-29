// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageRunsTest {
    private val r = LanguageRuns(minForeignWords = 3)

    @Test fun pureBulgarian() {
        assertEquals(listOf(Run("Беше тихо.", Script.CYRILLIC)), r.runs("Беше тихо.", Script.CYRILLIC))
    }

    @Test fun longEnglishRunGetsEnglishVoice() {
        assertEquals(
            listOf(
                Run("Той каза:", Script.CYRILLIC),
                Run("the quick brown fox", Script.LATIN),
                Run("и си тръгна.", Script.CYRILLIC),
            ),
            r.runs("Той каза: the quick brown fox и си тръгна.", Script.CYRILLIC),
        )
    }

    @Test fun shortEnglishRunStaysWithMainVoice() {
        assertEquals(
            listOf(Run("Отвори Google Maps и натисни бутона.", Script.CYRILLIC)),
            r.runs("Отвори Google Maps и натисни бутона.", Script.CYRILLIC),
        )
    }

    @Test fun numbersFollowSurroundingRun() {
        assertEquals(
            listOf(Run("Глава 12:", Script.CYRILLIC), Run("The Return of the King, 1955.", Script.LATIN)),
            r.runs("Глава 12: The Return of the King, 1955.", Script.CYRILLIC),
        )
        assertEquals(listOf(Run("2026 година.", Script.CYRILLIC)), r.runs("2026 година.", Script.CYRILLIC))
    }

    @Test fun wholeForeignSentenceUsesForeignVoiceEvenIfShort() {
        assertEquals(listOf(Run("Wi-Fi", Script.LATIN)), r.runs("Wi-Fi", Script.CYRILLIC))
        assertEquals(listOf(Run("Hello world.", Script.LATIN)), r.runs("Hello world.", Script.CYRILLIC))
    }

    @Test fun onlyNumbersUseMainScript() {
        assertEquals(listOf(Run("1, 2, 3.", Script.CYRILLIC)), r.runs("1, 2, 3.", Script.CYRILLIC))
    }

    @Test fun englishMainWithBulgarianRun() {
        assertEquals(
            listOf(Run("The sign said", Script.LATIN), Run("добре дошли в София", Script.CYRILLIC), Run("in big letters.", Script.LATIN)),
            r.runs("The sign said добре дошли в София in big letters.", Script.LATIN),
        )
    }

    @Test fun settingChangesThreshold() {
        val r1 = LanguageRuns(minForeignWords = 1)
        assertEquals(
            listOf(Run("Отвори", Script.CYRILLIC), Run("Google Maps", Script.LATIN), Run("сега.", Script.CYRILLIC)),
            r1.runs("Отвори Google Maps сега.", Script.CYRILLIC),
        )
    }

    @Test fun longFirstSentenceIsCutAtWordBoundary() {
        val p = UtterancePlanner().plan(
            "When the sun finally rose above the peaks the shepherds drove their flocks up to the high meadows. Next.",
            Script.LATIN,
        )
        assertEquals(Piece("When the sun finally rose above the peaks", Script.LATIN, false, true), p[0])
        assertEquals("the shepherds drove their flocks up to the high meadows.", p[1].text)
        assertEquals(true, p[1].endsSentence)
        assertEquals("Next.", p[2].text)
    }

    @Test fun longFirstSentenceIsCutAtCommaWhenNear() {
        val p = UtterancePlanner().plan(
            "When the sun finally rose, the shepherds drove their flocks up to the high meadows where it was wet.",
            Script.LATIN,
        )
        assertEquals(Piece("When the sun finally rose,", Script.LATIN, false, false), p[0])
    }

    @Test fun shortFirstSentenceIsNotCut() {
        val p = UtterancePlanner().plan("Hello, this is the English voice speaking today.", Script.LATIN)
        assertEquals(1, p.size)
    }

    @Test fun koreanIsNotChinese() {
        val r = LanguageRuns()
        assertEquals(listOf(Run("大韓民國의 首都는 서울이다.", Script.HANGUL)), r.runs("大韓民國의 首都는 서울이다.", Script.HANGUL))
        assertEquals(listOf(Run("大韓民國 首都 서울", Script.HANGUL)), r.runs("大韓民國 首都 서울", Script.HANGUL))
        assertEquals(
            listOf(Run("Той каза", Script.CYRILLIC), Run("안녕하세요 만나서 반갑습니다", Script.HANGUL), Run("и си тръгна.", Script.CYRILLIC)),
            r.runs("Той каза 안녕하세요 만나서 반갑습니다 и си тръгна.", Script.CYRILLIC),
        )
        assertEquals(Script.CJK, Script.ofWord("北京"))
        assertEquals(Script.CJK, Script.ofWord("优の良品是一家零食商店"))
    }

    private val eastern = mapOf("zh" to Script.CJK, "ja" to Script.KANA, "ko" to Script.HANGUL, "bg" to Script.CYRILLIC, "en" to Script.LATIN)
    private fun eastern(main: String, text: String) = UtterancePlanner().planMapped(
        text, LanguageContext(main, eastern.keys, { eastern.getValue(it) }, { s -> eastern.entries.first { it.value == s }.key }),
        null, { t, f -> Normalizer.normalize(t, f) },
    ).map { it.family to it.text }

    @Test fun chineseCharactersInJapaneseAndKorean() {
        assertEquals(listOf("ko" to "大韓民國 首都 서울"), eastern("ko", "大韓民國 首都 서울"))
        assertEquals(listOf("ja" to "東京 大阪 京都"), eastern("ja", "東京 大阪 京都"))
        assertEquals(listOf("zh" to "北京 上海"), eastern("zh", "北京 上海"))
        assertEquals(listOf("ja" to "私は学生です。"), eastern("zh", "私は学生です。"))
        assertEquals(listOf("bg" to "Той каза", "ja" to "東京 に行きます", "bg" to "и тръгна."), eastern("bg", "Той каза 東京 に行きます и тръгна."))
        assertEquals(listOf("bg" to "Това е", "zh" to "北京市", "bg" to "на карта."), eastern("bg", "Това е 北京市 на карта."))
    }

    @Test fun latinWordsInJapanese() {
        assertEquals(listOf("ja" to "私は", "en" to "Thunderbird", "ja" to "でメールを書く。"), eastern("ja", "私はThunderbirdでメールを書く。"))
        for (t in listOf("NASAで働く。", "距離は12 kmです。", "Wi-Fiが好きだ。", "Pythonで書く。", "メールはtest.user@example.comです。", "https://www.example.co.jp/newsを見る。"))
            assertEquals(listOf("ja" to t), eastern("ja", t))
    }

    @Test fun longJapaneseIsCutBetweenWords() {
        val t = "私は学校へ行きながら本を読むのが好きで".repeat(8) + "す。"
        val parts = SentenceSplitter().split(t)
        assertEquals(t, parts.joinToString(""))
        assertEquals(true, parts.size > 1 && parts.drop(1).all { it[0] !in 'ぁ'..'ゖ' })
    }

    @Test fun planMixedUtterance() {
        val p = UtterancePlanner().plan("  Той прочете „The Lord of the Rings“. Беше доволен. . ", Script.CYRILLIC)
        assertEquals(
            listOf(
                Piece("Той прочете", Script.CYRILLIC, false),
                Piece("„The Lord of the Rings“.", Script.LATIN, true),
                Piece("Беше доволен.", Script.CYRILLIC, true),
            ),
            p,
        )
    }
}
