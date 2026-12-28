// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Brazilian Portuguese rules of the TinyVoca voice, ported from
// https://github.com/Haple/tiny-voca-ptbr-kokoro (front end ptbr-1, Apache License 2.0).
package com.nikakvo.calliope.text

import java.text.Normalizer.Form
import java.text.Normalizer as Unicode

internal class TinyBrazilian(espeak: Espeak) : TinyEspeakFrontend(TinyTables.ptbr2, "pt-br", espeak) {
    override fun prepare(text: String): String = super.prepare(BrazilianNormalizer.normalize(text))

    override fun sound(unit: String): String = Unicode.normalize(unit, Form.NFD)
}

/** Numbers, money, dates, times, units and abbreviations in words. */
internal object BrazilianNormalizer {
    private val UNITS = ("zero um dois três quatro cinco seis sete oito nove dez onze doze treze catorze quinze dezesseis " +
        "dezessete dezoito dezenove").split(' ')
    private val TENS = "_ _ vinte trinta quarenta cinquenta sessenta setenta oitenta noventa".split(' ')
    private val HUNDREDS = "_ cento duzentos trezentos quatrocentos quinhentos seiscentos setecentos oitocentos novecentos".split(' ')
    private val MONTHS = "janeiro fevereiro março abril maio junho julho agosto setembro outubro novembro dezembro".split(' ')
    private val ORDINAL_UNITS = "_ primeiro segundo terceiro quarto quinto sexto sétimo oitavo nono".split(' ')
    private val ORDINAL_TENS = ("_ décimo vigésimo trigésimo quadragésimo quinquagésimo sexagésimo septuagésimo octogésimo " +
        "nonagésimo").split(' ')
    private val ORDINAL_HUNDREDS = ("_ centésimo ducentésimo trecentésimo quadringentésimo quingentésimo sexcentésimo " +
        "septingentésimo octingentésimo noningentésimo").split(' ')

    /** Nouns that make a number before them feminine ("duas pessoas"). */
    internal val FEMININE = ("pessoa pessoas hora horas vez vezes semana semanas casa casas criança crianças mulher mulheres coisa coisas " +
        "página páginas palavra palavras cidade cidades empresa empresas opção opções pergunta perguntas resposta " +
        "respostas vaga vagas unidade unidades tonelada toneladas caixa caixas garrafa garrafas xícara xícaras colher " +
        "colheres fatia fatias maçã maçãs laranja laranjas banana bananas noite noites manhã manhãs tarde tardes aula " +
        "aulas nota notas estrela estrelas linha linhas letra letras música músicas foto fotos vida vidas parte partes " +
        "mesa mesas cadeira cadeiras porta portas janela janelas rua ruas escola escolas loja lojas moeda moedas conta " +
        "contas dica dicas ideia ideias história histórias frase frases etapa etapas família famílias filha filhas " +
        "amiga amigas menina meninas aluna alunas vitória vitórias derrota derrotas camisa camisas peça peças pizza " +
        "pizzas cerveja cervejas libra libras milha milhas volta voltas rodada rodadas fase fases temporada temporadas " +
        "edição edições questão questões regra regras lição lições hora-aula horas-aula receita receitas viagem viagens " +
        "mensagem mensagens chamada chamadas reunião reuniões tentativa tentativas mão mãos perna pernas folha folhas " +
        "cópia cópias sessão sessões consulta consultas parcela parcelas prestação prestações camiseta camisetas " +
        "caneta canetas empada empadas coxinha coxinhas vela velas bola bolas fruta frutas árvore árvores flor flores " +
        "praia praias bicicleta bicicletas moto motos semana-feira prova provas festa festas cama camas sala salas").split(' ').toSet()

    private val ABBREVIATIONS = mapOf(
        "sr." to "senhor", "sra." to "senhora", "srta." to "senhorita", "dr." to "doutor", "dra." to "doutora",
        "prof." to "professor", "profa." to "professora", "av." to "avenida", "etc." to "etcétera", "p.ex." to "por exemplo",
        "ltda." to "limitada", "pág." to "página", "págs." to "páginas", "tel." to "telefone", "cel." to "celular",
        "obs." to "observação", "aprox." to "aproximadamente", "vs." to "versus", "jr." to "júnior", "sto." to "santo",
        "sta." to "santa", "exmo." to "excelentíssimo", "exma." to "excelentíssima", "v.ex.ª" to "vossa excelência",
    )
    private val MEASURE = mapOf(
        "km" to ("quilômetro" to "quilômetros"), "kg" to ("quilo" to "quilos"), "g" to ("grama" to "gramas"),
        "mg" to ("miligrama" to "miligramas"), "ml" to ("mililitro" to "mililitros"), "l" to ("litro" to "litros"),
        "m" to ("metro" to "metros"), "cm" to ("centímetro" to "centímetros"), "mm" to ("milímetro" to "milímetros"),
        "min" to ("minuto" to "minutos"), "s" to ("segundo" to "segundos"), "km/h" to ("quilômetro por hora" to "quilômetros por hora"),
        "gb" to ("gigabyte" to "gigabytes"), "mb" to ("megabyte" to "megabytes"), "°c" to ("grau" to "graus"), "°" to ("grau" to "graus"),
    )
    private val SIGNS = mapOf('&' to " e ", '+' to " mais ", '=' to " igual a ", '@' to " arroba ", '§' to " parágrafo ", '#' to " hashtag ")
    private val FRACTIONS = mapOf("1/2" to "meio", "1/3" to "um terço", "2/3" to "dois terços", "1/4" to "um quarto", "3/4" to "três quartos")

    /** A fraction only before one of these; else "1/3" is a date. */
    private val PARTS_F = "xícara xícaras colher colheres hora pizza dúzia porção lata cebola maçã laranja".split(' ').toSet()
    private val PARTS_M = "copo copos kg quilo litro pacote tablete limão pão metro".split(' ').toSet()

    private fun belowThousand(n: Int, f: Boolean): String {
        if (n < 20) return if (f && n == 1) "uma" else if (f && n == 2) "duas" else UNITS[n]
        if (n < 100) return TENS[n / 10] + if (n % 10 > 0) " e " + belowThousand(n % 10, f) else ""
        if (n == 100) return "cem"
        var word = HUNDREDS[n / 100]
        if (f && word.endsWith("entos")) word = word.dropLast(5) + "entas"
        return word + if (n % 100 > 0) " e " + belowThousand(n % 100, f) else ""
    }

    fun cardinal(n: Long, f: Boolean = false): String {
        if (n < 1000) return belowThousand(n.toInt(), f)
        val parts = ArrayList<Pair<Long, String>>()
        var rest = n
        for ((size, one, many) in SCALES) {
            val count = rest / size
            rest %= size
            if (count > 0) parts += count to if (count == 1L) one else cardinal(count, f && size == 1000L) + " " + many
        }
        if (rest > 0) parts += rest to belowThousand(rest.toInt(), f)
        if (parts.size == 1) return parts[0].second
        // "mil e quinhentos", but "mil duzentos e trinta"
        val last = parts.last().first
        return parts.dropLast(1).joinToString(" ") { it.second } + (if (last < 100 || last % 100 == 0L) " e " else " ") + parts.last().second
    }

    private val SCALES = listOf(
        Triple(1_000_000_000_000L, "um trilhão", "trilhões"), Triple(1_000_000_000L, "um bilhão", "bilhões"),
        Triple(1_000_000L, "um milhão", "milhões"), Triple(1000L, "mil", "mil"),
    )

    private fun digits(s: String) = s.filter { it in '0'..'9' }.map { UNITS[it - '0'] }.joinToString(" ")

    /** A number as written, with its dots; one too long to count is read digit by digit. */
    private fun cardinal(written: String, f: Boolean = false): String {
        val d = written.replace(".", "")
        return if (d.length > 18) digits(d) else cardinal(d.toLong(), f)
    }

    private fun ordinal(written: String, f: Boolean): String {
        val n = written.toLongOrNull() ?: return digits(written)
        if (n !in 1..999) return cardinal(n, f)
        val i = n.toInt()
        val parts = listOfNotNull(
            ORDINAL_HUNDREDS[i / 100].takeIf { i >= 100 }, ORDINAL_TENS[i % 100 / 10].takeIf { i % 100 >= 10 }, ORDINAL_UNITS[i % 10].takeIf { i % 10 > 0 },
        )
        return parts.joinToString(" ") { if (f) it.dropLast(1) + "a" else it }
    }

    private fun decimal(whole: String, fraction: String, f: Boolean = false): String {
        if (fraction.isEmpty()) return cardinal(whole, f)
        val value = fraction.trimStart('0')
        val zeros = List(fraction.length - value.length) { "zero" }
        return (listOf(cardinal(whole, f), "vírgula") + zeros + listOfNotNull(value.takeIf { it.isNotEmpty() }?.let { cardinal(it) })).joinToString(" ")
    }

    private fun money(m: MatchResult): String {
        val (whole, cents, scale) = m.destructured
        if (scale.isNotEmpty()) {
            val count = when {
                cents == "5" || cents == "50" -> cardinal(whole) + " $scale e meio"
                cents.isNotEmpty() -> decimal(whole, cents) + " $scale"
                else -> cardinal(whole) + " $scale"
            }
            return count + if (scale == "mil") " reais" else " de reais"
        }
        val d = whole.replace(".", "")
        val reais = d.toLongOrNull() ?: return digits(d) + " reais"
        val c = cents.padEnd(2, '0').toInt()
        return listOfNotNull(
            if (reais == 0L) null else cardinal(reais) + if (reais == 1L) " real" else if (reais >= 1_000_000 && reais % 1_000_000 == 0L) " de reais" else " reais",
            if (c == 0) null else cardinal(c.toLong()) + if (c == 1) " centavo" else " centavos",
        ).joinToString(" e ").ifEmpty { "zero real" }
    }

    private fun clock(h: Int, minutes: String): String {
        val words = if (h > 0) cardinal(h.toLong(), true) else "zero"
        val m = minutes.ifEmpty { "0" }.toInt()
        return words + when (m) {
            0 -> if (h <= 1) " hora" else " horas"
            30 -> " e meia"
            else -> " e " + cardinal(m.toLong())
        }
    }

    private fun date(m: MatchResult): String {
        val (d, mo, y) = m.destructured
        if (d.toInt() !in 1..31 || mo.toInt() !in 1..12) return m.value
        val year = if (y.length == 2) y.toLong() + (if (y.toInt() < 50) 2000 else 1900) else y.toLongOrNull()
        return (if (d.toInt() == 1) "primeiro" else cardinal(d)) + " de " + MONTHS[mo.toInt() - 1] + if (year != null) " de " + cardinal(year) else ""
    }

    private const val N = """(\d{1,3}(?:\.\d{3})+|\d+)"""
    private val abbreviation = py("""(?<![\w.])(?:[A-Za-zÀ-ÿ]+\.)+(?:ª)?""")
    private val numero = py("""\bn[º°]\s?(?=\d)""", true)
    private val money = py("""R\$\s?""" + N + """(?:,(\d{1,2}))?(?:\s?(milhões|milhão|bilhões|bilhão|mil)\b)?""")
    private val cep = py("""\b(\d{5})-(\d{3})\b""")
    private val phone = py("""(?:\(?\b(\d{2})\)?\s?)?\b(\d{4,5})-(\d{4})\b""")
    private val fraction = py("""(?<![\d/])(1/2|1/3|2/3|1/4|3/4)(?![\d/])(?=\s+(\w+))""")
    private val date = py("""\b(\d{1,2})/(\d{1,2})(?:/(\d{4}|\d{2}))?\b""")
    private val time = py("""\b(\d{1,2})(?::(\d{2})|h(\d{2})?(?:min)?)\b""")
    private val percent = py("""\b(\d+)(?:,(\d+))?\s?%""")
    private val ordinal = py("""\b(\d+)\s?([ºª°])(?![CcFf])""")
    private val measure = py("""\b""" + N + """(?:,(\d+))?\s?(km/h|°c|km|kg|mg|ml|cm|mm|min|gb|mb|°|g|l|m|s)(?![\wº])""", true)
    private val times = py("""\b(\d+)\s?x\s?(\d+)\b""")
    private val number = py("""\b""" + N + """(?:,(\d+))?\b""")
    private val nextWord = Regex("^\\s*([A-Za-zÀ-ÿ-]+)")
    private val spaces = Regex("\\s+")

    fun normalize(text: String): String {
        var s = Unicode.normalize(text, Form.NFC).replace('\u00A0', ' ').replace('\u2013', '-').replace("\u2014", " \u2014 ")
        val original = s
        s = abbreviation.replace(s) { m ->
            val words = ABBREVIATIONS[m.value.lowercase()] ?: return@replace m.value
            (if (m.range.first == 0 && m.value[0].isUpperCase()) words.replaceFirstChar { it.uppercase() } else words) +
                if (original.substring(m.range.last + 1).isBlank()) "." else ""
        }
        s = numero.replace(s, "número ")
        s = money.replace(s, ::money)
        s = cep.replace(s) { digits(it.groupValues[1]) + " " + digits(it.groupValues[2]) }
        s = phone.replace(s) { m ->
            (if (m.groupValues[1].isNotEmpty()) cardinal(m.groupValues[1]) + ", " else "") + digits(m.groupValues[2]) + ", " + digits(m.groupValues[3])
        }
        s = fraction.replace(s) { m ->
            val part = m.groupValues[2].lowercase()
            val words = FRACTIONS.getValue(m.groupValues[1])
            if (part in PARTS_F) (if (words == "meio") "meia" else words) else if (part in PARTS_M) words else m.value
        }
        s = date.replace(s, ::date)
        s = time.replace(s) { m -> if (m.groupValues[1].toInt() < 24) clock(m.groupValues[1].toInt(), m.groupValues[2] + m.groupValues[3]) else m.value }
        s = percent.replace(s) { decimal(it.groupValues[1], it.groupValues[2]) + " por cento" }
        s = ordinal.replace(s) { ordinal(it.groupValues[1], it.groupValues[2] == "ª") }
        s = measure.replace(s) { m ->
            val (one, many) = MEASURE.getValue(m.groupValues[3].lowercase())
            val single = m.groupValues[2].isEmpty() && m.groupValues[1].replace(".", "").toLongOrNull() == 1L
            decimal(m.groupValues[1], m.groupValues[2]) + " " + if (single) one else many
        }
        s = times.replace(s) { cardinal(it.groupValues[1]) + " por " + cardinal(it.groupValues[2]) }
        val before = s
        s = number.replace(s) { m ->
            val f = nextWord.find(before.substring(m.range.last + 1))?.groupValues?.get(1)?.lowercase() in FEMININE
            val (whole, frac) = m.destructured
            if (frac.isEmpty() && whole.length > 1 && whole[0] == '0') digits(whole) else decimal(whole, frac, f)
        }
        s = buildString { for (c in s) SIGNS[c]?.let { append(it) } ?: append(c) }
        return spaces.replace(s, " ").trim()
    }
}
