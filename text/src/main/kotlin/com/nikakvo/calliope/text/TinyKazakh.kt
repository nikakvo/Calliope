// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Kazakh rules of the TinyVoca voice, ported from https://github.com/Smit-TV/TinyVocaKazakh
// (Apache License 2.0), with changes.
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/**
 * Kazakh in the sounds of the Russian voice: a consonant is soft before a front vowel and hard before a
 * back one, and the sounds only Kazakh has take symbols it does not need otherwise.
 */
internal class TinyKazakh : TinyMarks(TinyTables.kk) {
    override fun tokens(text: String): Tokens {
        val out = ArrayList<Piece>()
        var words = ArrayList<List<Pair<String, Int>>>()
        fun flush() {
            if (words.isNotEmpty()) out += Piece(null, words)
            words = ArrayList()
        }
        for (m in token.findAll(KazakhNormalizer.normalize(text))) {
            if (m.value.length == 1 && m.value[0] in MARKS) { flush(); out += Piece(m.value) }
            else word(m.value).let { if (it.isNotEmpty()) words += it }
        }
        flush()
        return layout(out)
    }

    /** [front]: of a vowel, null for a consonant. */
    private class Sound(val name: String, val front: Boolean?)

    private fun word(text: String): List<Pair<String, Int>> {
        val w = buildString { for (c in text) append(LATIN[c] ?: c) }.filter { it in LETTERS }
        if (w.isEmpty()) return emptyList()
        val frontWord = w.any { it in FRONT } && w.none { it in BACK } || w.none { it in BACK || it in FRONT || it in "қғу" } && 'и' in w
        val sounds = ArrayList<Sound>()
        for ((i, c) in w.withIndex()) {
            val next = w.getOrNull(i + 1)
            val afterVowel = i > 0 && w[i - 1] in ANY_VOWEL
            when (c) {
                in VOWELS -> {
                    if (c == 'е' && (i == 0 || afterVowel || w[i - 1] in "ьъ")) sounds += Sound("j", null)
                    sounds += Sound(VOWELS.getValue(c), c in FRONT)
                }
                'и' -> if (afterVowel) sounds += Sound("j", null)
                else if (next != null && next !in ANY_VOWEL && next !in "ьъ") sounds += Sound("i", true)
                else { sounds += Sound(if (frontWord) "i" else "ɨ", frontWord); sounds += Sound("j", null) }
                'у' -> sounds += Sound("u", frontWord)
                'ю', 'я', 'ё' -> {
                    sounds += Sound("j", null)
                    sounds += Sound(when (c) { 'ю' -> "u"; 'я' -> "a"; else -> "o" }, c == 'ю' && frontWord)
                }
                'ь', 'ъ' -> {}
                else -> sounds += Sound(c.toString(), null)
            }
        }
        val stressed = sounds.indexOfLast { it.front != null }
        val out = ArrayList<Pair<String, Int>>()
        for ((i, s) in sounds.withIndex()) {
            val name = if (s.front != null || s.name == "j") s.name else {
                val c = s.name[0]
                val soft = (i + 1 until sounds.size).firstNotNullOfOrNull { sounds[it].front } ?: (i - 1 downTo 0).firstNotNullOfOrNull { sounds[it].front } ?: frontWord
                FIXED[c] ?: (SOFTENED.getValue(c) + if (soft) "ʲ" else "")
            }
            if (name != "j" || out.lastOrNull()?.first != "j") out += name to if (i == stressed) 1 else 0
        }
        return out
    }

    private companion object {
        const val MARKS = ",.?!;:\"'()—…"
        const val BACK = "аоұыяё"
        const val FRONT = "әеөүіэ"
        const val ANY_VOWEL = "$BACK${FRONT}иую"
        const val LETTERS = "аәбвгғдеёжзийкқлмнңоөпрстуұүфхһцчшщъыіьэюя"
        private fun map(s: String) = s.split(' ').associate { it[0] to it.substring(2) }
        val VOWELS = map("а=a ә=ɐ е=e э=e і=i ы=ɨ о=o ө=ə ұ=u ү=u")
        val FIXED = map("қ=k ғ=ɡ ң=ɕ ж=ʐ ш=ʂ щ=ʂ ц=ts ч=tɕ й=j")
        val SOFTENED = map("б=b п=p т=t д=d ф=f в=v с=s з=z х=x һ=x м=m н=n л=l р=r к=k г=ɡ")
        val LATIN = map("a=а b=б c=к d=д e=е f=ф g=г h=х i=и j=ж k=к l=л m=м n=н o=о p=п q=қ r=р s=с t=т u=у v=в w=у x=кс y=ы z=з")
        val token = Regex("[\\p{L}\\p{N}_]+|[,.?!;:\"'()—…]")
    }
}

/** Numbers and short forms in Kazakh words. */
internal object KazakhNormalizer {
    private val ONES = " бір екі үш төрт бес алты жеті сегіз тоғыз".split(' ')
    private val TENS = " он жиырма отыз қырық елу алпыс жетпіс сексен тоқсан".split(' ')
    private val SCALES = listOf(1_000_000_000_000L to "триллион", 1_000_000_000L to "миллиард", 1_000_000L to "миллион", 1000L to "мың")
    private val MONTHS = "қаңтар ақпан наурыз сәуір мамыр маусым шілде тамыз қыркүйек қазан қараша желтоқсан".split(' ')
    private val ORDINALS = ("нөл=нөлінші бір=бірінші екі=екінші үш=үшінші төрт=төртінші бес=бесінші алты=алтыншы жеті=жетінші сегіз=сегізінші тоғыз=тоғызыншы он=оныншы " +
        "жиырма=жиырмасыншы отыз=отызыншы қырық=қырқыншы елу=елуінші алпыс=алпысыншы жетпіс=жетпісінші сексен=сексенінші тоқсан=тоқсаныншы жүз=жүзінші мың=мыңыншы " +
        "миллион=миллионыншы миллиард=миллиардыншы триллион=триллионыншы").split(' ').associate { it.substringBefore('=') to it.substringAfter('=') }
    private val NAMES = ("б=бэ в=вэ г=гэ ғ=ғы д=дэ ж=жэ з=зэ й=қысқа_и к=кә қ=қы л=эл м=эм н=эн ң=ың п=пэ р=эр с=эс т=тэ ф=эф х=ха һ=һа ц=цэ ч=че ш=ша щ=ща")
        .split(' ').associate { it[0] to it.substring(2).replace('_', ' ') }

    private fun words(n: Long): String {
        if (n == 0L) return "нөл"
        val out = ArrayList<String>()
        fun small(x: Int) {
            if (x >= 100) { out += ONES[x / 100]; out += "жүз" }
            if (x % 100 >= 10) out += TENS[x % 100 / 10]
            if (x % 10 > 0) out += ONES[x % 10]
        }
        var rest = n
        for ((value, name) in SCALES) if (rest >= value) { small((rest / value).toInt()); out += name; rest %= value }
        small(rest.toInt())
        return out.joinToString(" ")
    }

    /** Digit by digit when it is no amount: 007, card numbers, phone numbers. */
    private fun number(s: String, phone: Boolean = false): String =
        if (s.length > (if (phone) 9 else 15) || s[0] == '0' && s.length > 1) s.map { ONES[it - '0'].ifEmpty { "нөл" } }.joinToString(" ") else words(s.toLong())

    private fun ordinal(s: String): String = number(s).let { w -> w.substringBeforeLast(' ', "").let { if (it.isEmpty()) "" else "$it " } + ORDINALS.getValue(w.substringAfterLast(' ')) }

    private const val KK = "аәбвгғдеёжзийкқлмнңоөпрстуұүфхһцчшщъыіьэюя"
    private const val UPPER = "АӘБВГҒДЕЁЖЗИЙКҚЛМНҢОӨПРСТУҰҮФХҺЦЧШЩЪЫІЬЭЮЯ"
    private val spaced = Regex("(?<![0-9])[0-9]{1,3}(?:[ \u00A0\u202F][0-9]{3})+(?![0-9])")
    private val insideNumber = Regex("([0-9])[.,:](?=[0-9])")
    private val percent = Regex("([0-9])\\s*%")
    private val digits = Regex("[0-9]+")
    private val spaces = Regex("\\s+")

    /** The rules of the original. */
    fun original(text: String): String {
        var s = text.lowercase()
        s = s.replace('«', '"').replace('»', '"').replace('“', '"').replace('”', '"').replace('„', '"').replace('–', '—').replace('‐', '-').replace("...", "…")
        s = spaced.replace(s) { m -> m.value.filter { it in '0'..'9' } }
        s = insideNumber.replace(s, "$1 ")
        s = percent.replace(s, "$1 пайыз")
        val whole = s
        s = digits.replace(whole) { " ${number(it.value, whole.getOrNull(it.range.first - 1) == '+')} " }
        return spaces.replace(s.replace('-', ' '), " ").trim()
    }

    private const val ENDINGS = "ге|ке|ға|қа|де|да|те|та|ден|дан|тен|тан|нен|нан|ні|ны|ді|ды|ті|ты|нің|ның|дің|дың|тің|тың|мен|бен|пен"
    private val date = Regex("(?<![0-9.])(0?[1-9]|[12][0-9]|3[01])\\.(0?[1-9]|1[0-2])\\.([12][0-9]{3})(?![0-9])(?: ?ж(?:ыл[$KK]*|\\.))?")
    private val year = Regex("(?<![0-9.,])([1-9][0-9]{2,3}) ?(жылы|жылғы|жылдың|жылдан|жылдар[$KK]*|жылға|жылда|жж?\\.)(?![$KK])")
    private val yearRange = Regex("(?<![0-9.,])([1-9][0-9]{2,3}) ?[-–—] ?([1-9][0-9]{2,3})(?= ?(?:жыл[дғы]|жж?\\.))")
    private val century = Regex("(?<![\\p{L}\\p{N}])([IVXІХ]{1,5}) ?-?(ғасыр[$KK]*|ғғ?\\.)")
    private val written = Regex("(?<![0-9.,])([0-9]{1,9}) ?-(?:ші|шы|інші|ыншы|нші|ншы)(?![$KK])")
    private val ending = Regex("(?<![0-9.,])([0-9]{1,9})-($ENDINGS)(?![$KK])")
    private val behind = Regex("(?<![0-9.,-])([0-9]{1,9})-(?=[$KK]{3})")
    private val decimal = Regex("(?<![0-9.,])([0-9]{1,15})[.,]([0-9]{1,3})(?![0-9.,:]?[0-9])")
    private val thousands = Regex("(?<![0-9.,])[0-9]{1,3}(?:,[0-9]{3}){2,}(?![0-9])")
    private val money = Regex("([$€₸]) ?([0-9]+(?:[.,][0-9]+)?(?: (?:мың|млн|млрд|миллион|миллиард)(?![$KK]))?)")
    private val units = Regex("(?<=[0-9]|[0-9] миллион|[0-9] миллиард|[0-9] мың) ?(км²|м²|м³|°C|°С|°|км|см|мм|кг|га|м|млн|млрд|трлн|тг|\\$|€|₸)(?![\\p{L}\\p{N}])\\.?")
    private val short = Regex("(?<![\\p{L}\\p{N}.])(т\\. ?б\\.|б\\. ?з\\. ?б\\.|б\\. ?з\\. ?д\\.|млн|млрд)(?![\\p{L}])")
    private val consonants = Regex("(?<![\\p{L}\\p{N}])[БВГҒДЖЗКҚЛМНҢПРСТФХҺЦЧШЩ]{2,5}(?![\\p{L}$UPPER])")
    private val UNITS = mapOf(
        "км²" to "шаршы километр", "м²" to "шаршы метр", "м³" to "текше метр", "°C" to "градус", "°С" to "градус", "°" to "градус", "км" to "километр", "см" to "сантиметр",
        "мм" to "миллиметр", "кг" to "килограмм", "га" to "гектар", "м" to "метр", "млн" to "миллион", "млрд" to "миллиард", "трлн" to "триллион",
        "тг" to "теңге", "$" to "доллар", "€" to "еуро", "₸" to "теңге",
    )

    /** What the original leaves out or reads letter by letter. */
    fun improved(text: String): String {
        var s = Unicode.normalize(text, Form.NFC)
        s = short.replace(s) { m ->
            val end = m.range.last == s.lastIndex && m.value.endsWith('.')
            when (m.value.filter { it != ' ' }) {
                "т.б." -> "тағы басқа"
                "б.з.б." -> "біздің заманымызға дейінгі"
                "б.з.д." -> "біздің заманымызға дейін"
                "млн" -> "миллион"
                else -> "миллиард"
            } + if (end) "." else ""
        }
        s = century.replace(s) { m ->
            val many = m.groupValues[2].startsWith("ғғ")
            "${ordinal(roman(m.groupValues[1]).toString())} ${if (m.groupValues[2].endsWith('.')) (if (many) "ғасырлар" else "ғасыр") + closing(s, m) else m.groupValues[2]}"
        }
        s = consonants.replace(s) { m -> m.value.lowercase().map { NAMES.getValue(it) }.joinToString(" ") }
        s = s.replace("№", " нөмір ").replace("&", " және ")
        if (s.none { it in '0'..'9' }) return s
        s = spaced.replace(s) { m -> m.value.filter { it in '0'..'9' } }
        s = thousands.replace(s) { it.value.replace(",", "") }
        s = date.replace(s) { m -> "${ordinal(m.groupValues[1].trimStart('0'))} ${MONTHS[m.groupValues[2].toInt() - 1]} ${ordinal(m.groupValues[3])} жыл" + if (m.value.endsWith('.')) closing(s, m) else "" }
        s = yearRange.replace(s) { "${ordinal(it.groupValues[1])}, ${it.groupValues[2]}" }
        s = year.replace(s) { m ->
            "${ordinal(m.groupValues[1])} " + when (m.groupValues[2]) { "ж." -> "жылы" + closing(s, m); "жж." -> "жылдары" + closing(s, m); else -> m.groupValues[2] }
        }
        s = money.replace(s) { "${it.groupValues[2]} ${UNITS[it.groupValues[1]]}" }
        s = units.replace(s) { m -> " ${UNITS.getValue(m.groupValues[1])}" + if (m.value.endsWith('.') && m.range.last == s.lastIndex) "." else "" }
        s = written.replace(s) { ordinal(it.groupValues[1]) }
        s = ending.replace(s) { number(it.groupValues[1]) + it.groupValues[2] }
        s = behind.replace(s) { ordinal(it.groupValues[1]) + " " }
        s = decimal.replace(s) { m ->
            val (a, b) = m.destructured
            "${number(a)} бүтін ${listOf("оннан", "жүзден", "мыңнан")[b.length - 1]} ${words(b.toLong())}"
        }
        return s
    }

    /** The point of a short form at the end of the text also ends the sentence. */
    private fun closing(s: String, m: MatchResult) = if (m.range.last == s.lastIndex) "." else ""

    private fun roman(s: String): Int {
        val v = s.map { when (it) { 'I', 'І' -> 1; 'V' -> 5; else -> 10 } }
        return v.indices.sumOf { if (it + 1 < v.size && v[it] < v[it + 1]) -v[it] else v[it] }
    }

    fun normalize(text: String): String = original(improved(text))
}
