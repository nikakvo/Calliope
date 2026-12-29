// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Hindi rules of the TinyVoca voice, ported from https://huggingface.co/RL10x/tiny-voca-hindi
// (code: Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/** Devanagari letters to sounds. The "stress" of this voice marks a nasal vowel. */
internal class TinyHindi(private val espeak: Espeak, data: TinyData) : TinyFrontend(TinyTables.hi) {
    private val normalizer by lazy { HindiNormalizer(String(data.asset("hi/respell.txt"), Charsets.UTF_8)) }

    override fun tokens(text: String): Tokens {
        val out = Tokens(table)
        for (m in piece.findAll(marks(normalizer.normalize(text)))) {
            val p = m.value
            if (p in table.ids) {
                if (out.size == 0 || out.name(out.size - 1) != p) out.add(p)
                continue
            }
            val sounds = if (p.any { it in '\u0900'..'\u097F' }) word(p) else if (p.any { it in 'a'..'z' || it in 'A'..'Z' }) english(p) else continue
            if (sounds.isEmpty()) continue
            if (out.lastIsSound()) out.add(SP)
            for ((s, nasal) in sounds) out.add(s, nasal)
        }
        return out
    }

    private fun marks(text: String): String {
        val b = StringBuilder(text.length)
        for (c in Unicode.normalize(text, Form.NFC)) when (c) {
            '\u0964', '\u0965' -> b.append('.')
            '\u2018', '\u2019' -> b.append('\'')
            '\u201C', '\u201D' -> b.append('"')
            '\u2013' -> b.append('\u2014')
            '-' -> b.append(' ')
            else -> if (Character.getType(c) != Character.FORMAT.toInt()) b.append(c)
        }
        return dots.replace(b, "\u2026")
    }

    /** An English word the list does not have, with the closest Hindi sounds; the original leaves it out. */
    private fun english(word: String): List<Pair<String, Int>> = espeak.ipa("en-us", word).split('_', ' ').flatMap { unit ->
        val s = unit.filter { it != '\u02C8' && it != '\u02CC' }
        (ENGLISH[s] ?: listOf(s)).filter { table.isSound(it) }.map { it to 0 }
    }

    /** A consonant with its vowel ([vowel] null = the "a" nobody writes, unless [virama]), or a vowel alone. */
    private class Akshara(val consonant: String?, val vowel: List<String>?, var nasal: Int, val virama: Boolean = false)

    private fun aksharas(word: String, more: Map<Char, String>): List<Akshara> {
        val out = ArrayList<Akshara>()
        var i = 0
        while (i < word.length) {
            val c = word[i++]
            val letter = CONSONANTS[c] ?: more[c]
            val alone = VOWELS[c]
            if (letter != null) {
                var consonant: String = letter
                if (word.getOrNull(i) == NUKTA) { consonant = NUKTAS[c] ?: letter; i++ }
                var vowel: List<String>? = null
                var virama = false
                val sign = word.getOrNull(i)
                if (sign == VIRAMA) { virama = true; i++ } else if (sign in SIGNS) { vowel = SIGNS[sign]; i++ }
                var nasal = 0
                while (i < word.length && word[i] in NASAL_MARKS) {
                    if (word[i] == VISARGA) {
                        out += Akshara(consonant, vowel, nasal, virama)
                        consonant = "ɦ"; vowel = null; virama = true; nasal = 0
                    } else nasal = maxOf(nasal, if (word[i] == CHANDRABINDU) 2 else 1)
                    i++
                }
                out += Akshara(consonant, vowel, nasal, virama)
            } else if (alone != null) {
                var vowel: List<String>? = alone
                var nasal = 0
                while (i < word.length && word[i] in NASAL_MARKS) {
                    if (word[i] == VISARGA) {
                        out += Akshara(null, vowel ?: emptyList(), nasal)
                        out += Akshara("ɦ", null, 0, true)
                        vowel = null; nasal = 0
                    } else nasal = maxOf(nasal, if (word[i] == CHANDRABINDU) 2 else 1)
                    i++
                }
                if (vowel != null) out += Akshara(null, vowel, nasal)
            } else if (c in SIGNS) out += Akshara(null, SIGNS[c], 0) // a sign without its letter
            else if (c == ANUSVARA || c == CHANDRABINDU) out.lastOrNull()?.nasal = if (c == CHANDRABINDU) 2 else 1
        }
        return out.filter { it.consonant != null || !it.vowel.isNullOrEmpty() }
    }

    /** [more]: letters Hindi does not have. */
    internal fun word(word: String, more: Map<Char, String> = emptyMap()): List<Pair<String, Int>> {
        val u = aksharas(word, more)
        if (u.isEmpty()) return emptyList()
        // The unwritten "a": silent at the end of a word, and inside it between two syllables with a vowel
        val keep = BooleanArray(u.size) { u[it].consonant != null && u[it].vowel == null && !u[it].virama }
        fun hasVowel(k: Int) = u[k].vowel != null || keep[k]
        val syllables = u.indices.count { hasVowel(it) }
        if (keep.last() && syllables > 1 && u.last().nasal == 0) keep[u.lastIndex] = false
        for (k in u.size - 2 downTo 1) {
            if (!keep[k] || u[k].nasal != 0 || !hasVowel(k - 1) || u[k + 1].consonant == null || !hasVowel(k + 1)) continue
            keep[k] = false
            var run = 0
            if (u.indices.any { run = if (hasVowel(it)) 0 else run + 1; run >= 3 }) keep[k] = true
        }
        val sounds = ArrayList<Pair<String, Int>>()
        for ((k, a) in u.withIndex()) {
            val part = listOfNotNull(a.consonant) + (a.vowel ?: if (keep[k]) listOf("ə") else emptyList())
            part.forEachIndexed { i, s -> sounds += s to if (i == part.lastIndex) a.nasal else 0 }
        }
        // The dot is the nasal of the stop behind a short vowel, else it makes the vowel nasal, as the moon always does
        val out = ArrayList<Pair<String, Int>>()
        for ((i, x) in sounds.withIndex()) {
            val (s, nasal) = x
            val stop = HOMORGANIC[sounds.getOrNull(i + 1)?.first]
            if (nasal == 0) out += s to 0
            else if (s in table.vowels && !(nasal == 1 && s in SHORT && stop != null)) out += s to 1
            else {
                out += s to 0
                if (stop != null) out += stop to 0
            }
        }
        // "gya" is written j + ny
        var i = 0
        while (i + 1 < out.size) {
            if (out[i].first == "dʒ" && out[i + 1].first == "ɲ") { out[i] = "ɡ" to 0; out[i + 1] = "j" to 0; i++ }
            i++
        }
        return out
    }

    private companion object {
        const val VIRAMA = '\u094D'
        const val NUKTA = '\u093C'
        const val ANUSVARA = '\u0902'
        const val CHANDRABINDU = '\u0901'
        const val VISARGA = '\u0903'
        const val NASAL_MARKS = "\u0901\u0902\u0903"
        val piece = Regex("[\u0900-\u0963\u0966-\u097F\\p{L}\\p{N}_]+|[^\\s\\p{L}\\p{N}_]")
        val dots = Regex("\\.{3,}")

        fun letters(s: String): Map<Char, String> = s.split(' ').associate { it[0] to it.substring(2) }
        fun vowels(s: String): Map<Char?, List<String>> = letters(s).entries.associate { (k, v) -> k to v.split(',') }

        val CONSONANTS = letters("क=k ख=kʰ ग=ɡ घ=ɡʱ ङ=ŋ च=tʃ छ=tʃʰ ज=dʒ झ=dʒʱ ञ=ɲ ट=ʈ ठ=ʈʰ ड=ɖ ढ=ɖʱ ण=ɳ त=t̪ थ=t̪ʰ द=d̪ ध=d̪ʱ न=n प=p फ=pʰ ब=b भ=bʱ म=m " +
            "य=j र=ɾ ल=l व=ʋ श=ʃ ष=ʂ स=s ह=ɦ ळ=l \u0931=ɾ \u0934=l \u0929=n")
        val NUKTAS = letters("क=q ख=x ग=ɣ ज=z फ=f ड=ɽ ढ=ɽʱ झ=ʒ न=n र=ɾ य=j ल=l")
        val VOWELS = vowels("अ=ə आ=aː इ=ɪ ई=iː उ=ʊ ऊ=uː ऋ=ɾ,ɪ ॠ=ɾ,iː ए=eː ऐ=ɛː ओ=oː औ=ɔː ऍ=æ ऑ=ɔ ऎ=eː ऒ=oː ऌ=l,ɪ")
        val SIGNS = vowels("\u093E=aː \u093F=ɪ \u0940=iː \u0941=ʊ \u0942=uː \u0943=ɾ,ɪ \u0944=ɾ,iː \u0947=eː \u0948=ɛː \u094B=oː \u094C=ɔː \u0945=æ \u0949=ɔ \u0946=eː \u094A=oː \u0962=l,ɪ")
        val SHORT = setOf("ə", "ɪ", "ʊ", "æ", "ɔ")
        val HOMORGANIC: Map<String?, String> = listOf("ŋ" to "k kʰ ɡ ɡʱ q x ɣ", "ɲ" to "tʃ tʃʰ dʒ dʒʱ", "ɳ" to "ʈ ʈʰ ɖ ɖʱ", "n" to "t̪ t̪ʰ d̪ d̪ʱ", "m" to "p pʰ b bʱ")
            .flatMap { (n, stops) -> stops.split(' ').map { it to n } }.toMap()
        val ENGLISH: Map<String, List<String>> = ("a=aː t=ʈ d=ɖ ɾ=ʈ θ=t̪ʰ ð=d̪ v=ʋ w=ʋ h=ɦ ɹ=ɾ r=ɾ ʔ=ʈ ɐ=ə ɚ=ə,ɾ ᵻ=ɪ i=iː ɛ=eː æ=ɛː ʌ=ə ɑː=aː ɑ=aː ɔ=ɔː ɜː=ə,ɾ eɪ=eː aɪ=aː,ɪ ɔɪ=ɔː,ɪ oʊ=oː aʊ=aː,ʊ " +
            "iə=iː,ə oː=oː ɑːɹ=aː,ɾ ɔːɹ=ɔː,ɾ oːɹ=oː,ɾ ɪɹ=ɪ,ɾ ɛɹ=eː,ɾ ʊɹ=ʊ,ɾ aɪɚ=aː,ɪ,ə,ɾ aɪə=aː,ɪ,ə əl=ə,l n̩=ə,n").split(' ')
            .associate { it.substringBefore('=') to it.substringAfter('=').split(',') }
    }
}

/** Numbers, money, dates, times, units, capital letters and common English words in Hindi words. */
internal class HindiNormalizer(words: String) {
    private val respell: Map<String, String> = words.lineSequence().filter { '\t' in it && !it.startsWith("#") }
        .associate { it.substringBefore('\t').trim().lowercase() to it.substringAfter('\t').trim() }

    companion object {
        private fun nfc(s: String) = Unicode.normalize(s, Form.NFC)
        private val NUMBERS = nfc("शून्य एक दो तीन चार पाँच छह सात आठ नौ दस ग्यारह बारह तेरह चौदह पंद्रह सोलह सत्रह अठारह उन्नीस " +
            "बीस इक्कीस बाईस तेईस चौबीस पच्चीस छब्बीस सत्ताईस अट्ठाईस उनतीस तीस इकतीस बत्तीस तैंतीस चौंतीस " +
            "पैंतीस छत्तीस सैंतीस अड़तीस उनतालीस चालीस इकतालीस बयालीस तैंतालीस चवालीस पैंतालीस छियालीस " +
            "सैंतालीस अड़तालीस उनचास पचास इक्यावन बावन तिरेपन चौवन पचपन छप्पन सत्तावन अट्ठावन उनसठ साठ " +
            "इकसठ बासठ तिरेसठ चौंसठ पैंसठ छियासठ सड़सठ अड़सठ उनहत्तर सत्तर इकहत्तर बहत्तर तिहत्तर चौहत्तर " +
            "पचहत्तर छिहत्तर सतहत्तर अठहत्तर उनासी अस्सी इक्यासी बयासी तिरासी चौरासी पचासी छियासी सत्तासी " +
            "अट्ठासी नवासी नब्बे इक्यानवे बानवे तिरानवे चौरानवे पंचानवे छियानवे सत्तानवे अट्ठानवे निन्यानवे").split(' ')
        private val SCALES = listOf(10_000_000L to "करोड़", 100_000L to "लाख", 1000L to "हज़ार", 100L to "सौ")
        private val MONTHS = "जनवरी फ़रवरी मार्च अप्रैल मई जून जुलाई अगस्त सितंबर अक्टूबर नवंबर दिसंबर".split(' ')
        private val MONTH_NAMES: Map<String, Int> = listOf(
            "jan january जनवरी", "feb february फ़रवरी फरवरी", "mar march मार्च", "apr april अप्रैल", "may मई", "jun june जून", "jul july जुलाई", "aug august अगस्त",
            "sep sept september सितंबर सितम्बर", "oct october अक्टूबर", "nov november नवंबर नवम्बर", "dec december दिसंबर दिसम्बर",
        ).flatMapIndexed { i, names -> nfc(names).split(' ').map { it to i } }.toMap()
        private val LETTERS = "ए बी सी डी ई एफ़ जी एच आई जे के एल एम एन ओ पी क्यू आर एस टी यू वी डब्ल्यू एक्स वाई ज़ेड".split(' ')
        private val ENGLISH_ORDINALS = " फ़र्स्ट सेकंड थर्ड फ़ोर्थ फ़िफ़्थ सिक्स्थ सेवंथ एटथ नाइंथ टेंथ इलेवंथ ट्वेल्थ थर्टींथ फ़ोर्टींथ फ़िफ़्टींथ सिक्स्टींथ सेवनटींथ एटींथ नाइनटींथ".split(' ')
        private val ENGLISH_TENS = "ट्वेंटी थर्टी फ़ोर्टी फ़िफ़्टी सिक्स्टी सेवंटी एटी नाइंटी".split(' ')
        private val ENGLISH_TENTHS = "ट्वेंटिएथ थर्टिएथ फ़ोर्टिएथ फ़िफ़्टिएथ सिक्स्टिएथ सेवंटिएथ एटिएथ नाइंटिएथ".split(' ')
        private val ENGLISH_DIGITS = "ज़ीरो वन टू थ्री फ़ोर फ़ाइव सिक्स सेवन एट नाइन".split(' ')
        private val ORDINALS = mapOf(1 to "पहला पहली पहले", 2 to "दूसरा दूसरी दूसरे", 3 to "तीसरा तीसरी तीसरे", 4 to "चौथा चौथी चौथे", 6 to "छठा छठी छठे").mapValues { it.value.split(' ') }
        private val FEMININE = nfc("कक्षा क्लास किताब तारीख तारीख़ मंज़िल मंजिल बार पंक्ति सीट रैंक पोजीशन वर्षगांठ सालगिरह जयंती पुण्यतिथि शताब्दी सदी लोकसभा योजना परीक्षा रात").split(' ').toSet()
        private val UNITS = mapOf(
            "km/h" to "किलोमीटर प्रति घंटा", "kmph" to "किलोमीटर प्रति घंटा", "km" to "किलोमीटर", "kg" to "किलो", "kgs" to "किलो", "g" to "ग्राम", "gm" to "ग्राम", "mg" to "मिलीग्राम",
            "cm" to "सेंटीमीटर", "mm" to "मिलीमीटर", "m" to "मीटर", "l" to "लीटर", "ltr" to "लीटर", "ml" to "मिलीलीटर", "°c" to "डिग्री सेल्सियस", "°f" to "डिग्री फ़ारेनहाइट",
            "gb" to "जीबी", "mb" to "एमबी", "tb" to "टीबी", "mah" to "एमएएच", "mp" to "मेगापिक्सल", "hz" to "हर्ट्ज़", "w" to "वॉट", "kw" to "किलोवॉट", "ft" to "फ़ुट", "inch" to "इंच", "sq" to "स्क्वेयर",
        )
        private val FRACTIONS = mapOf("1/2" to "आधा", "1/3" to "एक तिहाई", "2/3" to "दो तिहाई", "1/4" to "एक चौथाई", "3/4" to "तीन चौथाई")
        private val SCALE_WORDS = mapOf(
            "k" to "हज़ार", "हज़ार" to "हज़ार", "हजार" to "हज़ार", "lakh" to "लाख", "lac" to "लाख", "लाख" to "लाख", "cr" to "करोड़", "crore" to "करोड़", "करोड़" to "करोड़",
        ).mapKeys { nfc(it.key) }

        private const val NUM = """\d[\d,]*(?:\.\d+)?"""
        private const val END = "(?![\\w\u0900-\u097F])"

        private val emoji = Regex("[\\x{1F000}-\\x{1FAFF}\u2600-\u27BF\uFE0F\u200D]")
        private val bullet = Regex("^[ \\t]*[\\-\u2022\u25AA\u25CF][ \\t]+")
        private val signs = Regex("[*#_`~\u2022\u25AA\u25CF]+")
        private val pair = Regex("\\{([^{}]*)\\}\\s*\\{([^{}]*)\\}")
        private val spaces = Regex("\\s+")
        private val spaceBeforeMark = Regex("\\s+([.,;:?!\u0964\u0965])")
        private val generation = py("""\b([2-5])G\b""")
        private val no = py("""\b[Nn]o\.\s?(?=\d)""")
        private val title = py("""\b(Mr|Mrs|Ms|Dr|Prof|Smt|Shri)\.\s?""")
        private val and = Regex("\\s?&\\s?")
        private val always = py("""\b24\s?[/x×*]\s?7\b""")
        private val half = py("""\b50\s?[/\-]\s?50\b""")
        private val phone = py("""(?:\+91[\s\-]?)?\b[6-9]\d{4}[\s\-]?\d{5}\b""")
        private val code = py("""\b(pin|पिन|otp|ओटीपी|pincode|पिनकोड|code|कोड)(\s*(?:code|कोड)?\s*[\-:]?\s*)(\d{4,6})\b""", ignoreCase = true)
        private val money = py("""(₹|Rs\.?|INR|\$)\s?($NUM)(?:\s?(k|lakh|lac|cr\.?|crore|${nfc("हज़ार|हजार|लाख|करोड़")})$END)?""", ignoreCase = true)
        private val rupees = py("""\b($NUM)\s?(रुपये|रुपए|रु\.?)""")
        private val percent = py("""($NUM)\s?%""")
        private val date = py("""\b(\d{1,2})[/\-.](\d{1,2})[/\-.](\d{2,4})\b""")
        private val dayMonth = py("\\b(\\d{1,2})\\s+([A-Za-z]{3,9}\\.?|[\u0900-\u097F]+)(?:,?\\s+(\\d{4}))?\\b")
        private val fraction = py("""(?<![\d.,/])(\d{1,3}(?:\.\d+)?)/(\d{1,3})\b(?!/)""")
        private val clock12 = py("""(?:(सुबह|दोपहर|शाम|रात)\s+)?\b(\d{1,2})(?::([0-5]\d))?\s?([AaPp])\.?\s?[Mm]\b\.?(?:\s*बजे)?""")
        private val clock = py("""\b(\d{1,2}):([0-5]\d)\b(\s*बजे)?""")
        private val ordinal = py("""\b(\d{1,3})(st|nd|rd|th|वाँ|वां|वीं|वें|वी|वे|ला|ली|ले|रा|री|रे|था|थी|थे)$END(\s+\S+)?""", ignoreCase = true)
        private val range = py("""\b($NUM)\s?[-–]\s?($NUM)\b""")
        private val plus = py("""($NUM)\s?\+\s?($NUM)""")
        private val times = py("""($NUM)\s?[x×]\s?($NUM)""")
        private val equal = Regex("\\s?=\\s?")
        private val minus = py("(?<![\\w\u0900-\u097F])[-\u2212](?=\\d)")
        private val unit = py("""($NUM)\s?(${UNITS.keys.sortedByDescending { it.length }.joinToString("|")})\b""", ignoreCase = true)
        private val decimal = py("""\d+\.\d+""")
        private val comma = py("""(?<=\d),(?=\d)""")
        private val hyphen = py("""(?<=[A-Za-z])-(?=\d)""")
        private val capitals = py("""\b[A-Z]{2,6}s?\b""")
        private val latin = py("""\b[A-Za-z][A-Za-z'+.\-]*\b""")
        private val zero = py("""(?<![\d.,])\b0\b(?![\d.,])""")
        private val digitsRe = py("""\d+""")

        fun number(n: Long): String {
            if (n < 100) return NUMBERS[n.toInt()]
            // Like years: nineteen hundred seventy-two
            if (n in 1100..1999) return "${NUMBERS[(n / 100).toInt()]} सौ" + if (n % 100 != 0L) " " + NUMBERS[(n % 100).toInt()] else ""
            val out = ArrayList<String>()
            var rest = n
            for ((value, name) in SCALES) if (rest >= value) {
                out += "${number(rest / value)} $name"
                rest %= value
            }
            if (rest > 0) out += NUMBERS[rest.toInt()]
            return out.joinToString(" ")
        }

        private fun number(s: String): String = if (s.length > 15) digits(s) else number(s.toLong())
        private fun digits(s: String) = s.filter { it in '0'..'9' }.map { NUMBERS[it - '0'] }.joinToString(" ")

        /** With the words for one and a half, two and a half and "and a half". */
        private fun amount(s: String): String {
            val a = s.replace(",", "")
            if ('.' !in a) return number(a)
            val whole = a.substringBefore('.')
            val part = a.substringAfter('.')
            if (part.trimEnd('0') == "5") return when (whole.trimStart('0')) { "" -> "आधा"; "1" -> "डेढ़"; "2" -> "ढाई"; else -> "साढ़े " + number(whole) }
            return number(whole) + " दशमलव " + digits(part)
        }

        private fun hour(h: Int, min: Int): String = when (min) {
            0 -> number(h.toLong())
            30 -> when (h) { 1 -> "डेढ़"; 2 -> "ढाई"; else -> "साढ़े " + number(h.toLong()) }
            15 -> "सवा " + number(h.toLong())
            45 -> "पौने " + number(h % 12 + 1L)
            else -> return "${number(h.toLong())} बजकर ${number(min.toLong())} मिनट"
        } + " बजे"
    }

    private fun money(m: MatchResult): String {
        val currency = if (m.groupValues[1] == "$") "डॉलर" else "रुपये"
        val a = m.groupValues[2].replace(",", "")
        val scale = m.groupValues[3].lowercase()
        if (scale.isNotEmpty()) return "${amount(a)} ${SCALE_WORDS[scale.trim('.')] ?: scale} $currency"
        if ('.' in a && currency == "रुपये") {
            val paise = (a.substringAfter('.') + "0").take(2).toLong()
            return "${number(a.substringBefore('.'))} रुपये" + if (paise > 0) " ${number(paise)} पैसे" else ""
        }
        return "${amount(a)} $currency"
    }

    private fun clock12(m: MatchResult): String {
        val h = m.groupValues[2].toInt()
        if (h !in 1..12) return m.value
        val period = m.groupValues[1].ifEmpty {
            if (m.groupValues[4].lowercase() == "a") { if (h in 4..11) "सुबह" else "रात" } else if (h == 12 || h <= 3) "दोपहर" else if (h <= 6) "शाम" else "रात"
        }
        return "$period ${hour(h, m.groupValues[3].ifEmpty { "0" }.toInt())}"
    }

    private fun ordinal(m: MatchResult): String {
        val n = m.groupValues[1].toInt()
        val suffix = m.groupValues[2]
        val next = m.groupValues[3]
        if (suffix.lowercase() in setOf("st", "nd", "rd", "th") && n in 1..99) {
            return (if (n < 20) ENGLISH_ORDINALS[n] else if (n % 10 == 0) ENGLISH_TENTHS[n / 10 - 2] else "${ENGLISH_TENS[n / 10 - 2]} ${ENGLISH_ORDINALS[n % 10]}") + next
        }
        val form = if (suffix in setOf("वीं", "वी", "ली", "री", "थी") || next.trim().substringBefore(' ') in FEMININE) 1
        else if (suffix in setOf("वें", "वे", "ले", "रे", "थे")) 2 else 0
        return (ORDINALS[n]?.get(form) ?: (number(n.toLong()) + listOf("वाँ", "वीं", "वें")[form])) + next
    }

    private fun fraction(m: MatchResult): String {
        val (a, b) = m.destructured
        if ('.' !in a) {
            FRACTIONS["${a.toInt()}/${b.toInt()}"]?.let { return it }
            // Day and month without a year
            if (b.length == 2 && b[0] == '0' && a.toInt() in 1..31 && b.toInt() in 1..12) return "${number(a)} ${MONTHS[b.toInt() - 1]}"
        }
        return "${amount(a)} बटा ${number(b)}"
    }

    fun normalize(text: String): String {
        var t = emoji.replace(text, "")
        t = signs.replace(bullet.replace(t, ""), "")
        t = Unicode.normalize(pair.replace(t) { it.groupValues[2] }, Form.NFC)
        val b = StringBuilder(t.length)
        for (c in t) when (c) {
            '\u200B', '\uFEFF', '\u00AD' -> {}
            '\u2018', '\u2019' -> b.append('\'')
            '\u201C', '\u201D' -> b.append('"')
            in '\u0966'..'\u096F' -> b.append('0' + (c - '\u0966'))
            else -> b.append(c)
        }
        t = b.toString().replace("||", "\u0965").replace("|", "\u0964")
        t = spaceBeforeMark.replace(spaces.replace(t, " "), "$1").trim()
        val hasDigits = t.any { it in '0'..'9' }
        val hasLatin = t.any { it in 'a'..'z' || it in 'A'..'Z' }
        if (hasLatin) {
            t = generation.replace(t) { "${ENGLISH_DIGITS[it.groupValues[1].toInt()]} जी" }
            t = title.replace(no.replace(t, "नंबर "), "$1 ")
        }
        t = and.replace(t, " एंड ")
        if (hasDigits) t = digits1(t)
        t = equal.replace(t, " बराबर ")
        if (hasDigits) t = digits2(t)
        if (hasLatin) {
            t = capitals.replace(t) { m ->
                if (m.value.any { it.isLowerCase() }) m.value else respell[m.value.lowercase()] ?: m.value.map { LETTERS[it - 'A'] }.joinToString("")
            }
            t = latin.replace(t) { respell[it.value.lowercase()] ?: it.value }
        }
        if (hasDigits) {
            t = zero.replace(t, "ज़ीरो")
            t = digitsRe.replace(t) { " ${number(it.value)} " }
        }
        t = spaceBeforeMark.replace(t, "$1")
        return Unicode.normalize(spaces.replace(t, " ").trim(), Form.NFC)
    }

    private fun digits1(text: String): String {
        var t = half.replace(always.replace(text, "ट्वेंटी फ़ोर सेवन"), "फ़िफ़्टी फ़िफ़्टी")
        t = phone.replace(t) { m -> (if ("+91" in m.value) "प्लस नौ एक " else "") + digits(m.value.replace("+91", "")) }
        t = code.replace(t) { m -> m.groupValues[1] + m.groupValues[2] + digits(m.groupValues[3]) }
        t = money.replace(t, ::money)
        t = rupees.replace(t) { "${amount(it.groupValues[1])} रुपये" }
        t = percent.replace(t) { (if (it.groupValues[1] == "100") "सौ" else amount(it.groupValues[1])) + " प्रतिशत" }
        t = date.replace(t) { m ->
            val (d, mo, y) = m.destructured
            if (d.toInt() !in 1..31 || mo.toInt() !in 1..12) m.value
            else "${number(d)} ${MONTHS[mo.toInt() - 1]} ${number(y.toLong() + if (y.length == 2) 2000 else 0)}"
        }
        t = dayMonth.replace(t) { m ->
            val month = MONTH_NAMES[m.groupValues[2].lowercase().trim('.')]
            if (month == null) m.value else "${number(m.groupValues[1])} ${MONTHS[month]}" + if (m.groupValues[3].isEmpty()) "" else " " + number(m.groupValues[3])
        }
        t = fraction.replace(t, ::fraction)
        t = clock12.replace(t, ::clock12)
        t = clock.replace(t) { hour(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
        t = ordinal.replace(t, ::ordinal)
        t = range.replace(t) { "${amount(it.groupValues[1])} से ${amount(it.groupValues[2])}" }
        t = plus.replace(t) { "${amount(it.groupValues[1])} जमा ${amount(it.groupValues[2])}" }
        return times.replace(t) { "${amount(it.groupValues[1])} गुणा ${amount(it.groupValues[2])}" }
    }

    private fun digits2(text: String): String {
        var t = minus.replace(text, "माइनस ")
        t = unit.replace(t) { "${amount(it.groupValues[1])} ${UNITS.getValue(it.groupValues[2].lowercase())}" }
        t = comma.replace(decimal.replace(t) { amount(it.value) }, "")
        return hyphen.replace(t, " ")
    }
}
