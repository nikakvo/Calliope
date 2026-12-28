// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// European Portuguese rules of the TinyVoca voice, ported from pronuncia-pt 0.4.6 and tiny-voca-pt-pt by Jose Rui
// (https://github.com/joseruimemory/tiny-voca-pt-pt, Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

/**
 * Letters to the sounds of Lisbon, by rules. Words in the spelling of today are first written as before 1990,
 * whose silent letters tell which vowels are open. A stress on the question mark asks the voice to rise.
 */
internal class TinyPortuguese(data: TinyData) : TinyFrontend(TinyTables.pt) {
    private class Sound(val name: String, val stress: Boolean = false)
    private class Letter(val vowel: Boolean, val name: String, val mark: Char? = null)

    private val silent = HashMap<String, String>()
    private val other = HashMap<String, String>()
    private val spoken = HashSet<String>()
    private val brazil = HashMap<String, String>()
    private val trema = HashMap<String, String>()
    private val silentForms: Set<String>

    init {
        var section = ""
        for (line in String(data.asset("pt/spelling.txt"), Charsets.UTF_8).split('\n')) {
            if (line.isEmpty() || line[0] == '#') continue
            if (line[0] == '[') { section = line; continue }
            val word = line.substringBefore(' ')
            when (section) {
                "[silent]" -> silent[word] = line.substringAfter(' ')
                "[other]" -> other[word] = line.substringAfter(' ')
                "[spoken]" -> spoken += word
                "[brazil]" -> brazil[word] = line.substringAfter(' ')
                "[trema]" -> trema[word] = line.substringAfter(' ')
            }
        }
        silentForms = silent.values.toHashSet()
    }

    override fun tokens(text: String): Tokens {
        // Marks, and between them the words
        val pieces = ArrayList<Any>()
        val words = ArrayList<String>()
        for (part in parts.findAll(PortugueseNormalizer.normalize(text)).map { it.value }) {
            if (part[0] in MARKS) { pieces.add(part); continue }
            val here = gaps.split(part.lowercase()).filter { w -> w.any { it in LETTERS } }.map { w -> w.filter { it in LETTERS } }
            if (part.isBlank()) continue
            pieces.add(here.indices.map { words.size + it })
            words += here
        }
        val sounds = words.mapIndexed { n, w ->
            val s = word(w)
            if (w == "leste" && isEast(words, n)) s.map { if (it.name == "e" && it.stress) Sound("ɛ", true) else it }
            else if (isOpen(words, n)) s.map(::open)
            else s
        }
        val out = Tokens(table)
        for (piece in pieces) {
            if (piece is String) {
                if (out.size == 0 || out.name(out.size - 1) != piece) out.add(piece)
                continue
            }
            val numbers = (piece as List<*>).map { it as Int }
            for (n in numbers) {
                if (out.lastIsSound()) out.add(SP)
                for (s in sounds[n]) {
                    // The last "s" of a word depends on the next one
                    val name = if (s.name != "S") s.name else {
                        val next = if (n < numbers.last()) sounds[n + 1].firstOrNull()?.name else null
                        if (next == null) "ʃ" else if (next in table.vowels || next == "j" || next == "w") "z" else if (next in VOICED) "ʒ" else "ʃ"
                    }
                    val known = if (table.isSound(name)) name else accents.replace(Unicode.normalize(name, Form.NFD), "").takeIf { table.isSound(it) } ?: UNK
                    out.add(known, if (s.stress) 1 else 0)
                }
            }
        }
        if (isYesNoQuestion(text)) {
            val at = (0 until out.size).last { out.name(it) == "?" }
            out.stress(at, 1)
        }
        return out
    }

    private fun open(s: Sound) = if (!s.stress) s else when (s.name) { "e" -> Sound("ɛ", true); "o" -> Sound("ɔ", true); else -> s }

    private fun word(today: String): List<Sound> {
        val w = before1990(today)
        var out = rules(w)
        if (w.endsWith("el") && out.size >= 2 && out.last().name == "l" && out[out.size - 2].let { it.name == "e" && it.stress }) {
            out = out.dropLast(2) + Sound("ɛ", true) + Sound("l")
        }
        return if (w in OPEN) out.map(::open) else out
    }

    private fun before1990(w: String): String {
        brazil[w]?.let { return it }
        val old = silent[w] ?: other[w] ?: return if (acute.containsMatchIn(w)) w else oide.replace(w, "ói")
        return if (isSpoken(old)) silence(old) else old
    }

    /** Whether the c or p in front of c, ç or t is said. */
    private fun isSpoken(w: String) = w in spoken || w !in silentForms && alsoSpoken.containsMatchIn(w)

    /** Without the silent c and p; the vowel in front of one is open, written as a capital. */
    private fun silence(w: String) = silentOpen.replace(silentOnly.replace(w, "")) { it.groupValues[1].uppercase() }

    private fun letters(w: String): List<Letter> {
        val out = ArrayList<Letter>()
        var i = 0
        while (i < w.length) {
            val c = w[i]
            val two = w.substring(i, minOf(i + 2, w.length))
            if (two in PAIRS) { out += Letter(false, two); i += 2; continue }
            if (two.length == 2 && c in "qg" && two[1] in "uü" && i + 2 < w.length) {
                val next = ACCENTS[w[i + 2]]?.first ?: w[i + 2]
                val hard = Letter(false, if (c == 'q') "k" else "ɡ")
                if (next in "ei" && two[1] == 'u') { out += hard; i += 2; continue }
                if (next in "aoei") { out += hard; out += Letter(false, "w"); i += 2; continue }
            }
            i++
            if (c in "AEO") out += Letter(true, c.lowercase(), OPENED)
            else if (c in "aeiou") out += Letter(true, c.toString())
            else if (c in ACCENTS) ACCENTS.getValue(c).let { (base, mark) -> out += Letter(true, base.toString(), mark) }
            else if (c != 'h') out += Letter(false, c.toString())
        }
        return out
    }

    /** The vowels that carry a syllable; the others glide. */
    private fun nuclei(u: List<Letter>): List<Int> = u.indices.filter { k ->
        val x = u[k]
        val before = u.getOrNull(k - 1)
        if (!x.vowel) false
        else if (before == null || !before.vowel || x.mark != null && x.mark != '\u00A8') true
        else if (before.mark == '~' && x.name in "oe") false
        else if (x.name in "iu") {
            val next = u.getOrNull(k + 1)
            next != null && !next.vowel && (next.name == "nh" || next.name in "lmnrz" && u.getOrNull(k + 2)?.vowel != true)
        } else true
    }

    private fun stressed(w: String, u: List<Letter>, nuclei: List<Int>): Int =
        nuclei.firstOrNull { u[it].mark == '\u00B4' || u[it].mark == '^' }
            ?: nuclei.lastOrNull { u[it].mark == '~' }
            ?: if (nuclei.size > 1 && lastButOne.containsMatchIn(w)) nuclei[nuclei.size - 2] else nuclei.lastOrNull() ?: -1

    private fun rules(word: String): List<Sound> {
        EXCEPTIONS[word]?.let { return it }
        val spelled = trema[word] ?: word
        val w = if (isSpoken(spelled)) beforeSpoken.replace(spelled) { it.value.uppercase() } else silence(spelled)
        val u = letters(w)
        val nuclei = nuclei(u)
        val main = stressed(w, u, nuclei)
        val out = ArrayList<Sound>()
        var k = -1
        while (++k < u.size) {
            val x = u[k]
            val before = u.getOrNull(k - 1)
            val next = u.getOrNull(k + 1)
            val after = u.getOrNull(k + 2)
            if (!x.vowel) {
                consonant(x.name, k, before, next, out)
                continue
            }
            val stress = k == main
            fun add(name: String) { out += Sound(name, stress) }
            fun glide(name: String) { out += Sound(name) }
            if (k !in nuclei) {
                if (!(x.name == "u" && before!!.name == "o" && (before.mark == null || before.mark == '^'))) glide(if (x.name in "ie") "j" else "w")
                continue
            }
            val beforeNasal = next != null && !next.vowel && (next.name == "m" || next.name == "n") && after?.vowel != true
            if (beforeNasal || x.mark == '~') {
                if (x.name == "e" && beforeNasal && (after == null || after.name == "s" && k + 3 == u.size)) { add("ɐ̃"); glide("j"); k++; continue }
                if (x.name == "a" && beforeNasal && after == null && !stress) { add("ɐ̃ʊ̃"); k++; continue }
                if (x.name == "a" && x.mark == '~' && next != null && next.vowel && next.name == "o") { add("ɐ̃ʊ̃"); k++; continue }
                add(NASAL.getValue(x.name))
                if (beforeNasal) k++
                else if (next != null && next.vowel && next.name == "e") { glide("j"); k++ }
                continue
            }
            val nextX = next != null && next.name == "x"
            if (x.name == "e" && nextX && after?.vowel == false && x.mark == null) { add("ɐ"); glide("j"); glide("ʃ"); k++; continue }
            if (x.name == "e" && next != null && next.vowel && next.name == "i" && k + 1 !in nuclei) { add(if (x.mark == '\u00B4') "ɛ" else "ɐ"); continue }
            if (stress) {
                add(when (x.name) {
                    "a" -> if (x.mark == '\u00B4') "a" else if (x.mark == '^' || next != null && next.name in NASAL_LETTERS && after?.vowel == true) "ɐ" else "a"
                    "e" -> if (x.mark == '\u00B4' || x.mark == OPENED) "ɛ" else if (x.mark != '^' && next != null && next.name in PALATAL) "ɐ" else "e"
                    "o" -> if (x.mark == '\u00B4' || x.mark == OPENED) "ɔ" else "o"
                    else -> x.name
                })
                continue
            }
            if (x.name == "o" && next != null && next.vowel && next.name == "u" && k + 1 !in nuclei) { glide("o"); continue }
            if (x.name in "eiou" && next != null && next.vowel && k + 1 in nuclei && x.mark == null) { glide(if (x.name in "ei") "j" else "w"); continue }
            if (x.mark == '`' || x.mark == OPENED) { glide(when (x.name) { "e" -> "ɛ"; "o" -> "ɔ"; else -> "a" }); continue }
            if (x.name == "e" && k == 0 && nextX) {
                if (after?.vowel == true) { glide("i"); glide("z") } else { glide("ɐ"); glide("j"); glide("ʃ") }
                k++
                continue
            }
            glide(when (x.name) { "a" -> "ɐ"; "e" -> "ɨ"; "o" -> "u"; else -> x.name })
        }
        return out
    }

    private fun consonant(c: String, k: Int, before: Letter?, next: Letter?, out: MutableList<Sound>) {
        fun add(name: String) { out += Sound(name) }
        val vowelNext = next?.vowel == true
        when (c) {
            "s", "z" -> add(
                if (c == "s" && k == 0) "s" else if (vowelNext) (if (before?.vowel == true) "z" else c) else if (next == null) "S"
                else if (firstSound(next.name) in VOICED) "ʒ" else "ʃ",
            )
            "x" -> if (next == null) { add("k"); add("s") } else add("ʃ")
            "r" -> add(if (k == 0 || before != null && !before.vowel && before.name in "nls") "ʁ" else "ɾ")
            "c" -> add(if (vowelNext && next!!.name in "ei") "s" else "k")
            "g" -> add(if (vowelNext && next!!.name in "ei") "ʒ" else "ɡ")
            else -> add(CONSONANTS[c] ?: c)
        }
    }

    private fun firstSound(c: String) = when (c) { "c" -> "k"; "g" -> "ɡ"; "r" -> "ɾ"; else -> CONSONANTS[c] ?: c }

    /** "leste" is the east, with an open vowel, or a form of "to read". */
    private fun isEast(w: List<String>, n: Int) = w.getOrElse(n - 1) { "" } in LESTE_BEFORE || w.getOrElse(n + 1) { "" } in EAST_AFTER

    /** Words with an open or a closed vowel, told apart by the words around them. */
    private fun isOpen(w: List<String>, n: Int): Boolean {
        val word = w[n]
        val before = w.getOrElse(n - 1) { "" }
        val before2 = w.getOrElse(n - 2) { "" }
        val after = w.getOrElse(n + 1) { "" }
        val after2 = w.getOrElse(n + 2) { "" }
        return when (word) {
            "sede", "sedes" ->
                if (after in SEDE_STRONG) true
                else if (before in TER || before in THIRST || before == "a" && before2 in MATAR) false
                else after in SEDE_AFTER || before in SEDE_BEFORE || after == "de" && after2 in INSTITUTIONS
            "seca" -> before !in SECA_NOUN && (before in SECA_BEFORE || after in SECA_AFTER || before == "que" && n > 1 && after.isNotEmpty() || after in SECA_OBJECT)
            "colher", "colheres" ->
                if (before == "a" && before2 in A_INFINITIVE) false
                else word == "colheres" && before != "se" && before != "quando" || before in DETERMINERS || before == "com" || before == "sem" || after == "de" && after2 in COLHER_DE
            "gosto" -> before !in GOSTO_NOUN
            "almoço" -> before in FIRST_PERSON
            "acordo" -> before in FIRST_PERSON || after in ACORDO_AFTER
            "molho", "molhos" ->
                if (word == "molho" && (isVerb(w, n, CLITICS) || n == 0 && after in MOLHO_AFTER)) true
                else before != "de" && after == "de" && after2 !in KITCHEN
            in MOLHAR -> true
            else -> isOpenO(w, n)
        }
    }

    /** "molho" or "olho" as a verb. */
    private fun isVerb(w: List<String>, n: Int, afterVerb: Set<String>): Boolean {
        val before = w.getOrElse(n - 1) { "" }
        val after = w.getOrElse(n + 1) { "" }
        val after2 = w.getOrElse(n + 2) { "" }
        if (before in BEFORE_NOUN) return false
        if (before in MOLHO_BEFORE || w.getOrNull(n - 2) == "eu" || after in afterVerb) return true
        return after in OBJECTS && !(after == "a" && (after2 in NOT_OBJECT || after2.endsWith("r")))
    }

    private fun isOpenO(w: List<String>, n: Int): Boolean {
        val word = w[n]
        val before = w.getOrElse(n - 1) { "" }
        if (acute.containsMatchIn(word)) return false
        if (word in OPEN_PLURALS || oso.containsMatchIn(word) && word !in OSO_NOUNS) return true
        if (word in CLOSED_OLA || (word == "rola" || word == "rolas") && n > 0 && before in BEFORE_NOUN) return false
        if (word == "controle" || word == "controles") return before in SUBJECTS || before in CLITIC_O && w.getOrElse(n - 2) { "" } in BEFORE_CLITIC
        if (ola.containsMatchIn(word) || olhe.containsMatchIn(word) || word == "olhas" || word == "olham") return true
        return word == "olho" && isVerb(w, n, setOf("para"))
    }

    companion object {
        private const val MARKS = ",.?!;:\"'()\u2014\u2026"
        private val parts = Regex("[,.?!;:\"'()\u2014\u2026]|[^,.?!;:\"'()\u2014\u2026]+")
        private val gaps = Regex("[\\s-]+")
        private val accents = Regex("\\p{M}+")
        private val LETTERS = ('a'..'z').toSet() + ('\u00E0'..'\u00FC')
        private const val OPENED = '*'
        private val PAIRS = setOf("ch", "lh", "nh", "rr", "ss")
        private val PALATAL = setOf("lh", "nh", "ch", "j")
        private val NASAL_LETTERS = setOf("m", "n", "nh")
        private val VOICED = "b d ɡ v z ʒ m n ɲ l ʎ ɾ ʁ".split(' ').toSet()
        /** As the model writes them: some as one character, some as two. */
        private val NASAL = TinyTables.pt.names.associateBy { Unicode.normalize(it, Form.NFD) }.let { all -> "aeiou".associate { it.toString() to all.getValue((if (it == 'a') "ɐ" else "$it") + "\u0303") } }
        private val CONSONANTS = mapOf("ç" to "s", "ch" to "ʃ", "lh" to "ʎ", "nh" to "ɲ", "rr" to "ʁ", "ss" to "s", "j" to "ʒ", "q" to "k")
        private val ACCENTS: Map<Char, Pair<Char, Char?>> = mapOf(
            'á' to ('a' to '\u00B4'), 'à' to ('a' to '`'), 'â' to ('a' to '^'), 'ã' to ('a' to '~'), 'é' to ('e' to '\u00B4'), 'ê' to ('e' to '^'),
            'í' to ('i' to '\u00B4'), 'ó' to ('o' to '\u00B4'), 'ô' to ('o' to '^'), 'õ' to ('o' to '~'), 'ú' to ('u' to '\u00B4'), 'ü' to ('u' to '\u00A8'),
            'è' to ('e' to '\u00B4'), 'y' to ('i' to null),
        )
        private val EXCEPTIONS = PortugueseTables.EXCEPTIONS.split(' ').associate { e ->
            e.substringBefore('=') to e.substringAfter('=').split(',').map { Sound(it.removePrefix("\u02C8"), it[0] == '\u02C8') }
        }

        private val alsoSpoken = Regex(
            "^(?:facto|pacto|compact|contact|intact|tact|impact|ficç|convicç|fricç|egípc|rapt|apt|inapt|adept|erupç|núpc|opç|opcion|eucalipt|cépt|" +
                "conceptu|ruptur|corrupt|abrupt|bact|caract|dicç|seccion)",
        )
        private val beforeSpoken = Regex("[eo](?=[cp][cçt])")
        private val silentOnly = Regex("(?<=[iuáéíóúâêô])[cp](?=[cçt])")
        private val silentOpen = Regex("([aeo])[cp](?=[cçt])")
        private val acute = Regex("[áéíóúâêô]")
        private val oide = Regex("oi(?=(?:de|co|ca)s?$)")
        private val lastButOne = Regex("(?:[aeoAEO]s?|am|em|ens)$")
        private val oso = Regex("[a-z\u00E0-\u00FC]{2}os(a|as|os)$")
        private val ola = Regex("ol(a|as|am|e|es|em)$")
        private val olhe = Regex("(?:^|[ctm]|entre|sobre)olh(e|es|em)$")

        private fun set(words: String) = words.split(' ').toSet()
        private val OPEN = set(PortugueseTables.OPEN)
        private val TER = set(PortugueseTables.TER)
        private val MATAR = set(PortugueseTables.MATAR)
        private val THIRST = set("com de muita pouca tanta")
        private val SEDE_AFTER = set(PortugueseTables.SEDE_AFTER)
        private val SEDE_STRONG = set(PortugueseTables.SEDE_STRONG)
        private val SEDE_BEFORE = set(PortugueseTables.SEDE_BEFORE)
        private val INSTITUTIONS = set(PortugueseTables.INSTITUTIONS)
        private val SECA_BEFORE = set(PortugueseTables.SECA_BEFORE)
        private val SECA_AFTER = set(PortugueseTables.SECA_AFTER)
        private val SECA_NOUN = set(PortugueseTables.SECA_NOUN)
        private val SECA_OBJECT = set("o os a as tudo bem mal")
        private val KITCHEN = set(PortugueseTables.KITCHEN)
        private val MOLHAR = set(PortugueseTables.MOLHAR)
        private val MOLHO_BEFORE = set(PortugueseTables.MOLHO_BEFORE)
        private val MOLHO_AFTER = set(PortugueseTables.MOLHO_AFTER)
        private val DETERMINERS = set(PortugueseTables.DETERMINERS)
        private val A_INFINITIVE = set(PortugueseTables.A_INFINITIVE)
        private val COLHER_DE = set(PortugueseTables.COLHER_DE)
        private val FIRST_PERSON = set(PortugueseTables.FIRST_PERSON)
        private val GOSTO_NOUN = set(PortugueseTables.GOSTO_NOUN)
        private val ACORDO_AFTER = set(PortugueseTables.ACORDO_AFTER)
        private val OPEN_PLURALS = set(PortugueseTables.OPEN_PLURALS)
        private val OSO_NOUNS = set(PortugueseTables.OSO_NOUNS)
        private val CLOSED_OLA = set(PortugueseTables.CLOSED_OLA)
        private val SUBJECTS = set(PortugueseTables.SUBJECTS)
        private val CLITIC_O = set(PortugueseTables.CLITIC_O)
        private val BEFORE_CLITIC = set(PortugueseTables.BEFORE_CLITIC)
        private val BEFORE_NOUN = set(PortugueseTables.BEFORE_NOUN)
        private val OBJECTS = set(PortugueseTables.OBJECTS)
        private val NOT_OBJECT = set(PortugueseTables.NOT_OBJECT)
        private val CLITICS = set(PortugueseTables.CLITICS)
        private val LESTE_BEFORE = set(PortugueseTables.LESTE_BEFORE)
        private val EAST_AFTER = set("do da dos das europeu europeia")

        // Questions that do not rise: with a question word at the head, behind a comma or at the end, and "this or that"
        private const val ASKS = "(?:quem|onde|aonde|donde|como|quando|porqu[eê]|por\\s+qu[eê]|qual|quais|quant[oa]s?|o\\s+qu[eê]|qu[eê])"
        private val asksFirst = py(
            "^[^\\p{L}\\p{N}_]*(?:(?:e|mas|então|afinal|ora|bem|enfim|agora|pois|olha|olhe|diz-me|diga-me)\\b[\\s,]*)*" +
                "(?:(?:a|de|para|por|em|com|até|desde|sobre|contra|entre|sem)\\s+)?$ASKS\\b", ignoreCase = true,
        )
        private val asksAfterComma = py(
            "[,;\\:\u2013\u2014-]\\s*(?:e\\s+|mas\\s+)?(?:quem|onde|aonde|como|quando|porqu[eê]|por\\s+qu[eê]|qual|quais|quant[oa]s?|o\\s+qu[eê])\\b", ignoreCase = true,
        )
        private val asksLast = py("\\b(?:qu[eê]|porqu[eê]|quem|onde|quando|como|quant[oa]s?|qual|quais)\\s*\\?$", ignoreCase = true)
        private val or = py("\\bou\\b", ignoreCase = true)
        private val sentence = Regex("(?<=[.\u2026:;])\\s+")

        internal fun isYesNoQuestion(text: String): Boolean {
            val t = Unicode.normalize(text, Form.NFC).trim().trimEnd { it in "\"'\u201D\u2019)]\u00BB" }
            if (!t.endsWith("?") || t.count { it == '?' } != 1 || '!' in t) return false
            val last = t.split(sentence).last()
            return listOf(asksFirst, asksAfterComma, asksLast, or).none { it.containsMatchIn(last) }
        }
    }
}

/** Numbers, money, dates, times, units, abbreviations and initials in words, as they are said in Portugal. */
internal object PortugueseNormalizer {
    private val UNITS = ("zero um dois três quatro cinco seis sete oito nove dez onze doze treze catorze quinze dezasseis dezassete dezoito " +
        "dezanove").split(' ')
    private val TENS = "_ _ vinte trinta quarenta cinquenta sessenta setenta oitenta noventa".split(' ')
    private val HUNDREDS = "_ cento duzentos trezentos quatrocentos quinhentos seiscentos setecentos oitocentos novecentos".split(' ')
    private val MONTHS = "Janeiro Fevereiro Março Abril Maio Junho Julho Agosto Setembro Outubro Novembro Dezembro".split(' ')
    private val ORDINALS = listOf(
        "_ primeiro segundo terceiro quarto quinto sexto sétimo oitavo nono", "_ décimo vigésimo trigésimo quadragésimo quinquagésimo sexagésimo septuagésimo octogésimo nonagésimo",
        "_ centésimo ducentésimo tricentésimo quadringentésimo quingentésimo sexcentésimo septingentésimo octingentésimo noningentésimo",
    ).map { it.split(' ') }

    /** Names of the letters, for words nobody could say. */
    private val LETTERS = "á bê cê dê é éfe gê agá i jota capa éle éme éne ó pê quê érre ésse tê u vê dáblio xis ípsilon zê".split(' ')
    private val SPELLED = "EUA UE IRS IRC".split(' ').toSet()

    private val ABBREVIATIONS = listOf(
        "Srs?ª|Sra" to "senhora", "Sr" to "senhor", "Srs" to "senhores", "Dr\\.?ª|Dra" to "doutora", "Dr" to "doutor", "Prof\\.?ª|Profa" to "professora", "Prof" to "professor",
        "Eng\\.?º|Eng" to "engenheiro", "Eng\\.?ª" to "engenheira", "Arq" to "arquitecto", "Exmo" to "excelentíssimo", "Exma" to "excelentíssima", "Av" to "avenida", "Sto" to "santo",
        "Sta" to "santa", "séc" to "século", "sécs" to "séculos", "págs" to "páginas", "pág" to "página", "vol" to "volume", "cap" to "capítulo", "tel" to "telefone", "art\\.?º|art" to "artigo", "etc" to "et cétera",
        "p\\. ?ex" to "por exemplo", "a\\. ?C" to "antes de Cristo", "d\\. ?C" to "depois de Cristo", "aprox" to "aproximadamente",
    ).map { (short, words) -> py("(?<![\\w.])(?:$short)\\.", ignoreCase = short != "Av" && "C" !in short) to words }

    private val MEASURE = mapOf(
        "km/h" to ("quilómetro por hora" to "quilómetros por hora"), "km²" to ("quilómetro quadrado" to "quilómetros quadrados"), "m²" to ("metro quadrado" to "metros quadrados"),
        "m³" to ("metro cúbico" to "metros cúbicos"), "km2" to ("quilómetro quadrado" to "quilómetros quadrados"), "m2" to ("metro quadrado" to "metros quadrados"), "km" to ("quilómetro" to "quilómetros"), "kg" to ("quilo" to "quilos"), "g" to ("grama" to "gramas"), "mg" to ("miligrama" to "miligramas"),
        "ml" to ("mililitro" to "mililitros"), "cl" to ("centilitro" to "centilitros"), "l" to ("litro" to "litros"), "m" to ("metro" to "metros"), "cm" to ("centímetro" to "centímetros"),
        "mm" to ("milímetro" to "milímetros"), "ha" to ("hectare" to "hectares"), "min" to ("minuto" to "minutos"), "s" to ("segundo" to "segundos"), "gb" to ("gigabyte" to "gigabytes"),
        "mb" to ("megabyte" to "megabytes"), "°c" to ("grau" to "graus"), "ºc" to ("grau" to "graus"), "°" to ("grau" to "graus"),
    )
    private val MONEY = mapOf(
        "€" to listOf("euro", "euros", "cêntimo", "cêntimos"), "$" to listOf("dólar", "dólares", "cêntimo", "cêntimos"), "£" to listOf("libra", "libras", "péni", "pence"),
        "R$" to listOf("real", "reais", "centavo", "centavos"),
    )
    private val SIGNS = mapOf('&' to " e ", '+' to " mais ", '=' to " igual a ", '@' to " arroba ", '§' to " parágrafo ", '%' to " por cento ")

    private fun belowThousand(n: Int, f: Boolean): String {
        if (n < 20) return if (f && n == 1) "uma" else if (f && n == 2) "duas" else UNITS[n]
        if (n < 100) return TENS[n / 10] + if (n % 10 > 0) " e " + belowThousand(n % 10, f) else ""
        if (n == 100) return "cem"
        val word = HUNDREDS[n / 100].let { if (f && n >= 200) it.dropLast(2) + "as" else it }
        return word + if (n % 100 > 0) " e " + belowThousand(n % 100, f) else ""
    }

    /** With the long scale: a thousand millions, then a billion. */
    fun cardinal(n: Long, f: Boolean = false): String {
        if (n < 1000) return belowThousand(n.toInt(), f)
        val parts = ArrayList<String>()
        var rest = n
        for ((size, one, many) in listOf(Triple(1_000_000_000_000L, "bilião", "biliões"), Triple(1_000_000L, "milhão", "milhões"))) {
            val count = rest / size
            rest %= size
            if (count > 0) parts += cardinal(count) + " " + if (count == 1L) one else many
        }
        val thousands = rest / 1000
        rest %= 1000
        if (thousands > 0) parts += if (thousands == 1L) "mil" else cardinal(thousands, f) + " mil"
        if (rest > 0) parts += belowThousand(rest.toInt(), f)
        if (parts.size == 1) return parts[0]
        return parts.dropLast(1).joinToString(" ") + (if (rest < 100 || rest % 100 == 0L) " e " else " ") + parts.last()
    }

    private fun digits(s: String) = s.filter { it in '0'..'9' }.map { UNITS[it - '0'] }.joinToString(" ")

    /** A number as written, with dots or spaces between the thousands; one too long to count is read digit by digit. */
    private fun whole(written: String, f: Boolean = false): String {
        val d = written.filter { it in '0'..'9' }
        return if (d.length > 15) digits(d) else cardinal(d.toLong(), f)
    }

    private fun decimal(whole: String, fraction: String, f: Boolean = false): String =
        if (fraction.isEmpty()) whole(whole, f)
        else whole(whole, f) + " vírgula " + if (fraction.length > 2 || fraction[0] == '0') digits(fraction) else cardinal(fraction.toLong())

    private fun ordinal(n: Int, f: Boolean): String {
        if (n !in 1..999) return whole(n.toString(), f)
        return listOf(ORDINALS[2][n / 100], ORDINALS[1][n / 10 % 10], ORDINALS[0][n % 10]).filter { it != "_" }.joinToString(" ") { if (f) it.dropLast(1) + "a" else it }
    }

    private fun money(sign: String, sum: String, cents: String, scale: String): String {
        val (one, many, cent, cents_) = MONEY.getValue(if (sign == "US$") "$" else sign)
        val f = one == "libra"
        if (scale.isNotEmpty()) return decimal(sum, cents, f) + " $scale" + if (scale == "mil") " $many" else " de $many"
        val n = sum.filter { it in '0'..'9' }.let { if (it.length > 15) return digits(it) + " " + many else it.toLong() }
        val c = cents.padEnd(2, '0').toInt()
        if (n == 0L && c > 0) return cardinal(c.toLong()) + " " + if (c == 1) cent else cents_
        return cardinal(n, f) + (if (n >= 1_000_000 && n % 1_000_000 == 0L) " de " else " ") + (if (n == 1L) one else many) +
            if (c > 0) " e " + cardinal(c.toLong()) + " " + (if (c == 1) cent else cents_) else ""
    }

    private fun isSpelled(s: String) = s in SPELLED || s.none { it in "AEIOUY" }

    private fun spell(s: String) = s.map { LETTERS[it - 'A'] }.joinToString(" ")

    private fun day(d: String, mo: String, y: String, else_: String): String =
        if (d.toInt() !in 1..31 || mo.toInt() !in 1..12) else_ else "${if (d.toInt() == 1) "um" else whole(d)} de ${MONTHS[mo.toInt() - 1]} de ${whole(y)}"

    private fun roman(s: String): Int {
        var sum = 0
        for ((i, c) in s.withIndex()) {
            val v = value(c)
            if (i + 1 < s.length && v < value(s[i + 1])) sum -= v else sum += v
        }
        return sum
    }

    private fun value(c: Char) = when (c) { 'I' -> 1; 'V' -> 5; else -> 10 }

    private const val N = "(\\d{1,3}(?:[. ]\\d{3})+(?![\\d])|\\d+)"
    private const val SCALE = "(?: ?(mil milhões|milhões|milhão|biliões|bilião|mil)\\b)?"
    private const val ROMAN = "(X{0,3}(?:IX|IV|V?I{0,3}))"
    private val density = py(" ?\\bhab(?:itantes|\\.)? ?/ ?km[²2]")
    private val dom = py("(?<![\\w.])D\\. (?=(\\p{Lu}\\p{L}+))")
    private val saint = py("(?<![\\w.])S\\. (?=[AEIOU]?(\\p{Lu}\\p{Ll}+))")
    private val numero = py("\\bn\\.?[º°] ?(?=\\d)", ignoreCase = true)
    private val moneyFirst = py("(US\\$|R\\$|[€$£]) ?$N(?:,(\\d{1,2})(?!\\d))?$SCALE")
    private val moneyLast = py("(?<![\\d,.])$N(?:,(\\d{1,2}))?$SCALE ?([€$£])")
    private val phone = py("(?<![\\d.,])(?:\\+351 ?)?([29]\\d{2}) (\\d{3}) (\\d{3})(?![\\d.,]\\d| \\d)")
    private val postcode = py("\\b(\\d{4})-(\\d{3})\\b")
    private val date = py("(?<![\\d/.-])(\\d{1,2})([/.-])(\\d{1,2})\\2(\\d{4})(?![\\d/-])")
    private val isoDate = py("(?<![\\d-])(\\d{4})-(\\d{2})-(\\d{2})(?![\\d-])")
    private val time = py("(?<![\\d\\:])(\\d{1,2})(?:\\:(\\d{2})(?:\\:(\\d{2}))?(?: ?h\\b)?| ?h ?(\\d{2})?(?:m|min)?)(?![\\w\\:])")
    private val percent = py("(?<![\\d,.])$N(?:,(\\d+))? ?%")
    private val ordinalSign = py("(?<![\\d,.])(\\d{1,4})\\.?([ºª])(?![CcFf\\w])")
    private val measure = py("(?<![\\d,.])$N(?:,(\\d+))? ?(km/h|km²|km2|m²|m2|m³|km|kg|mg|ml|cl|cm|mm|min|ha|gb|mb|[°º]c|°|g|l|m|s)(?![\\w/²³])", ignoreCase = true)
    private val range = py("(?<![\\d.,-])(\\d{1,4}) ?[-\u2014] ?(\\d{1,4})(?![\\d-]|[.,]\\d)")
    private val century = py("\\b(séculos?|capítulo|volume|tomo) $ROMAN(?:( e | a |-)$ROMAN)?(?!\\w)", ignoreCase = true)
    private val ruler = py("(?<=\\p{Ll} )(?=[IVX]{2})$ROMAN(?!\\w)")
    /** A decimal point in front of a unit, "123.82 km²", or in a price, "$19.90". */
    private val pointUnit = py("(?<![\\d.,])(\\d+)\\.(\\d{1,2})(?= ?(?:[%€$£]|(?:km/h|km²|km2|m²|m2|m³|km|kg|mg|ml|cl|cm|mm|min|ha|gb|mb|[°º]c|°|g|l|m|s)(?![\\w/²³])))", ignoreCase = true)
    private val pointPrice = py("([€$£] ?\\d+)\\.(\\d{2})(?![\\d.,]\\d|\\d)")
    private val initial = py("(?<![\\w.])([A-Z])\\. ?(?=\\p{Lu})")
    private val letterDigit = py("(?<![\\w])([A-Z]{1,6})(?=\\d)")
    private val digitLetter = py("(?<=\\d)([A-Z])(?![\\w])")
    private val times = py("(?<=\\d) ?[x\u00D7] ?(?=\\d)")
    private val minus = py("(?<![\\w,.)-])-(?=\\d)")
    private val number = py("(?<![\\d])$N(?:,(\\d+))?")
    private val point = py("(?<![\\d.,])(\\d+)\\.(\\d+)(?![\\d.,]\\d|\\d)")
    private val capitals = py("(?<![\\w])[A-Z]{2,6}(?!\\w)")
    private val pause = Regex(" -+ |--+")
    private val nextWord = Regex("^ ([a-zà-ü]+)")
    private val spaces = Regex("\\s+")
    private val dots = Regex("\\.{3,}")

    fun normalize(text: String): String {
        val b = StringBuilder(text.length)
        for (c in Unicode.normalize(text, Form.NFC)) when {
            c in "\u2018\u2019" -> b.append('\'')
            c in "\u201C\u201D\u201E\u00AB\u00BB" -> b.append('"')
            c == '\u2013' || c == '\u2015' -> b.append('\u2014')
            c == '[' -> b.append('(')
            c == ']' -> b.append(')')
            c.isWhitespace() || Character.isSpaceChar(c) -> b.append(' ')
            c.isDigit() -> b.append('0' + Character.digit(c, 10))
            // Letters with marks Portuguese does not have
            c in '\u0100'..'\u024F' || c in '\u1E00'..'\u1EFF' -> b.append(FOREIGN[c] ?: Unicode.normalize(c.toString(), Form.NFD)[0])
            c == '\u00DF' -> b.append("ss")
            c in "øØæÆ" -> b.append(FOREIGN[c])
            c == '\u00F7' || c == '\u00D7' -> b.append(' ')
            else -> b.append(c)
        }
        var s = pause.replace(spaces.replace(dots.replace(b, "\u2026"), " ").trim(), "\u2014")
        for ((re, words) in ABBREVIATIONS) s = re.replace(s) { m -> words + if (m.range.last == s.lastIndex) "." else "" }
        s = density.replace(s, " habitantes por quilómetro quadrado")
        s = dom.replace(s) { if (it.groupValues[1].endsWith('a')) "Dona " else "Dom " }
        s = saint.replace(s, "São ")
        s = initial.replace(s) { spell(it.groupValues[1]) + " " }
        s = numero.replace(s, "número ")
        s = pointPrice.replace(pointUnit.replace(s, "$1,$2"), "$1,$2")
        s = century.replace(s) { m ->
            val (what, a, between, z) = m.destructured
            fun say(r: String) = roman(r).let { if (it in 1..10 && what.startsWith("s", true)) ordinal(it, false) else if (it == 0) r else cardinal(it.toLong()) }
            "$what ${say(a)}" + if (between.isEmpty()) "" else (if (between == "-") " a " else between) + say(z)
        }
        s = ruler.replace(s) { m -> roman(m.value).let { if (it <= 10) ordinal(it, false) else cardinal(it.toLong()) } }
        s = moneyFirst.replace(s) { m -> money(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4]) }
        s = moneyLast.replace(s) { m -> money(m.groupValues[4], m.groupValues[1], m.groupValues[2], m.groupValues[3]) }
        s = phone.replace(s) { m -> m.groupValues.drop(1).joinToString(", ") { digits(it) } }
        s = date.replace(s) { m -> day(m.groupValues[1], m.groupValues[3], m.groupValues[4], m.value) }
        s = isoDate.replace(s) { m -> day(m.groupValues[3], m.groupValues[2], m.groupValues[1], m.value) }
        s = postcode.replace(s) { m -> if (m.groupValues[1].toInt() < 1000) m.value else digits(m.groupValues[1]) + ", " + digits(m.groupValues[2]) }
        s = time.replace(s) { m ->
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2] + m.groupValues[4]
            if (h > 24 || min.isNotEmpty() && min.toInt() > 59) m.value
            else cardinal(h.toLong(), true) + (if (min.isEmpty() || min == "00") (if (h == 1) " hora" else " horas") else " e " + cardinal(min.toLong())) +
                m.groupValues[3].let { if (it.isEmpty() || it == "00") "" else " e " + cardinal(it.toLong()) + " segundos" }
        }
        s = percent.replace(s) { decimal(it.groupValues[1], it.groupValues[2]) + " por cento" }
        s = ordinalSign.replace(s) { ordinal(it.groupValues[1].toInt(), it.groupValues[2] == "ª") }
        s = minus.replace(s, "menos ")
        s = measure.replace(s) { m ->
            if (m.groupValues[3] in "GMS") return@replace m.value // "5G"
            val (one, many) = MEASURE.getValue(m.groupValues[3].lowercase())
            decimal(m.groupValues[1], m.groupValues[2]) + " " + if (m.groupValues[1] == "1" && m.groupValues[2].isEmpty()) one else many
        }
        s = range.replace(s) { m -> if (m.groupValues[2].toInt() > m.groupValues[1].toInt()) "${m.groupValues[1]} a ${m.groupValues[2]}" else m.value }
        s = letterDigit.replace(s) { m -> (if (m.value.length == 1 || isSpelled(m.value)) spell(m.value) else m.value) + " " }
        s = digitLetter.replace(s) { " " + spell(it.value) }
        s = times.replace(s, " vezes ")
        s = point.replace(s) { m -> if (m.groupValues[2].length == 3 && m.groupValues[1].length < 4) m.value else whole(m.groupValues[1]) + " ponto " + if (m.groupValues[2].length > 2 || m.groupValues[2][0] == '0') digits(m.groupValues[2]) else whole(m.groupValues[2]) }
        val before = s
        s = number.replace(s) { m ->
            val f = nextWord.find(before.substring(m.range.last + 1))?.groupValues?.get(1) in BrazilianNormalizer.FEMININE
            val (sum, fraction) = m.destructured
            if (fraction.isEmpty() && sum.length > 2 && sum[0] == '0') digits(sum) else decimal(sum, fraction, f)
        }
        s = capitals.replace(s) { m -> if (isSpelled(m.value)) spell(m.value) else m.value }
        s = buildString { for (c in s) SIGNS[c]?.let { append(it) } ?: append(if (c in "/\\_*#|<>~^") ' ' else c) }
        return spaces.replace(s, " ").trim()
    }

    private val FOREIGN = mapOf('ø' to 'o', 'Ø' to 'O', 'æ' to 'e', 'Æ' to 'E', 'ł' to 'l', 'Ł' to 'L', 'đ' to 'd', 'Đ' to 'D', 'ı' to 'i', 'œ' to 'e', 'Œ' to 'E')
}
