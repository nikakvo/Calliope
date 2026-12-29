// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

/**
 * Result of level 2: [probs] = probabilities of the candidates renormalized over them,
 * [mass] = how much of the model's probability the candidates had before that (0..1).
 */
class Detection(val probs: Map<String, Float>, val mass: Float)

/** Statistical language identification (level 2), e.g. fastText lid.176. */
fun interface LanguageDetector {
    /** Detection over [candidates] (language codes like "en"); null when the text cannot be judged. */
    fun detect(text: String, candidates: List<String>): Detection?
}

/**
 * What the segmenter needs to know about the installed voices.
 * [main] is the language the client asked for; [installed] are the installed language
 * families; [scriptOf] gives a family's writing system; [preferredFor] the family used for
 * runs in a script other than the main one when detection cannot tell (e.g. Latin -> en).
 */
class LanguageContext(
    val main: String,
    val installed: Set<String>,
    val scriptOf: (String) -> Script,
    val preferredFor: (Script) -> String?,
    val detector: LanguageDetector? = null,
    val detect: Boolean = true,
    /** Only for detection off: foreign-script runs shorter than this stay with the main voice. */
    val minForeignWords: Int = 3,
    /** Level 2 confidence for Latin runs (tuned on book text, see the phase 3a report). */
    val latinMinConf: Float = LanguageSegmenter.LATIN_MIN_CONF,
    /** Other languages the main voice reads itself: their runs stay in the sentence of the main voice. */
    val mainReads: Set<String> = emptySet(),
) {
    val mainScript: Script = scriptOf(main)
    private val byScript = HashMap<Script, List<String>>()
    fun candidates(script: Script): List<String> = byScript.getOrPut(script) {
        installed.filter { scriptOf(it) == script }.sorted()
    }
}

/** Counters of one segmentation (for the metrics log and the validation harness). */
class DetectionStats(
    /** When set, every sure decision is added as "<how>\t<language>\t<probability>\t<text>". */
    val trace: MutableList<String>? = null,
) {
    var detectorCalls = 0
    var detectorNanos = 0L
    var hintDecisions = 0
    var modelDecisions = 0
}

/**
 * Language detection inside one sentence (Calliope phase 3a):
 * - level 1, script: a run in a script other than the main language's gets that script's
 *   voice at any length; single letters, Roman numerals, numbers and punctuation follow
 *   the surrounding run;
 * - level 1.5, hint letters: letters only some installed languages use (ы э ё -> ru,
 *   ї є і ґ -> uk, ß ä ö ü -> de, ñ -> es ...) decide a run of 3 or more words; Cyrillic
 *   spelling rules (ь before a consonant is not Bulgarian, ъ before one not Russian) exclude;
 * - level 2, the [LanguageDetector] for same-script runs: Latin 3+ words and >= 0.90 with
 *   agreeing sub-spans; outside Latin only among the languages the spelling still allows.
 * The whole run is judged first, then its clauses (split at , ; : brackets, quotes and
 * dashes); neighbouring clauses of one language are merged. Never word by word.
 * When unsure the main language (or the script's preferred language) wins.
 */
class LanguageSegmenter {

    fun runs(sentence: String, ctx: LanguageContext, stats: DetectionStats? = null): List<Run> {
        val words = sentence.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val own = words.map { Script.ofWord(it) }.toMutableList().also { Script.settleHan(it, ctx.mainScript) }
        val scripts = words.map { scriptForSegmenting(it) }.toMutableList()
        Script.settleHan(scripts, ctx.mainScript)
        // A single letter or Roman numeral keeps its own script when a neighbour has it ("и" in "Maps и натисни")
        for (i in scripts.indices) {
            if (scripts[i] == Script.NEUTRAL && own[i] != Script.NEUTRAL) {
                val prev = (i - 1 downTo 0).map { scripts[it] }.firstOrNull { it != Script.NEUTRAL }
                val next = (i + 1 until scripts.size).map { scriptForSegmenting(words[it]) }.firstOrNull { it != Script.NEUTRAL }
                if (own[i] == prev || own[i] == next) scripts[i] = own[i]
            }
        }
        for (i in scripts.indices) if (scripts[i] == Script.NEUTRAL && i > 0) scripts[i] = scripts[i - 1]
        for (i in scripts.indices.reversed()) if (scripts[i] == Script.NEUTRAL && i + 1 < scripts.size) scripts[i] = scripts[i + 1]
        if (scripts.all { it == Script.NEUTRAL }) return listOf(Run(sentence, ctx.mainScript, ctx.main))

        // Level 1: script runs (any length)
        val groups = ArrayList<Pair<Script, MutableList<String>>>()
        for ((i, w) in words.withIndex()) {
            if (groups.isNotEmpty() && groups.last().first == scripts[i]) groups.last().second.add(w)
            else groups.add(scripts[i] to mutableListOf(w))
        }
        val out = ArrayList<Run>()
        for ((script, ws) in groups) {
            val default = if (script == ctx.mainScript) ctx.main else (ctx.preferredFor(script) ?: ctx.main)
            val cands = ctx.candidates(script)
            if (cands.size < 2) {
                out += Run(ws.joinToString(" "), script, cands.firstOrNull() ?: default)
                continue
            }
            out += refine(ws, script, default, cands, ctx, stats)
        }
        return merge(out)
    }

    private fun refine(
        words: List<String>, script: Script, default: String, cands: List<String>,
        ctx: LanguageContext, stats: DetectionStats?,
    ): List<Run> {
        val clauses = Clauses.split(words)
        if (clauses.size < 2) {
            return listOf(Run(words.joinToString(" "), script, decide(words, script, cands, ctx, stats, default) ?: default))
        }
        // Clauses first: a quoted title or a foreign clause must not decide the whole sentence
        val decided = clauses.map { decide(it, script, cands, ctx, stats, default) }.toMutableList()
        // Nothing sure per clause: the whole sentence decides (a fully foreign sentence of short
        // clauses); otherwise unsure clauses keep the main language
        // (Cyrillic: only when no clause of 2+ words could still be the default language, so one
        // Russian word cannot pull a Bulgarian sentence along)
        // (a run in a foreign script, e.g. a Russian quote in an English book, has no main
        // language to protect: the whole run may decide)
        val wholeAllowed = decided.all { it == null } && (script == Script.LATIN || script != ctx.mainScript || clauses.none { c ->
            c.count { w -> w.count { Character.isLetter(it) } >= 2 } >= 2 && default in Alphabets.allowed(c.joinToString(" "), script, cands)
        })
        val fallback = if (wholeAllowed) decide(words, script, cands, ctx, stats, default) ?: default else default
        val langs = decided.map { it ?: fallback }.toMutableList()
        // A short unsure clause with hint letters of a neighbour's sure language joins it
        // ("Я знаю это, потому что вы правы.": э fits only Russian, the next clause is Russian)
        for (i in clauses.indices) {
            if (decided[i] != null) continue
            val near = listOfNotNull(decided.getOrNull(i - 1), decided.getOrNull(i + 1)).distinct()
            if (near.size != 1 || near[0] == default) continue
            val words = if (script == Script.LATIN) lowerWords(clauses[i]) else clauses[i].joinToString(" ")
            if (Alphabets.hint(words, script, cands) == near[0]) langs[i] = near[0]
        }
        // Clauses without letters ("(219)", "-") follow the clause before them
        for (i in clauses.indices) {
            if (clauses[i].none { w -> w.any { Character.isLetter(it) } }) langs[i] = if (i > 0) langs[i - 1] else langs.getOrElse(1) { fallback }
        }
        return clauses.mapIndexed { i, c -> Run(c.joinToString(" "), script, langs[i]) }
    }

    /** Language of [words] if levels 1.5 / 2 are sure, else null. */
    private fun decide(
        words: List<String>, script: Script, cands: List<String>, ctx: LanguageContext, stats: DetectionStats?,
        default: String,
    ): String? {
        // Words of 2+ letters (fragments like "t hat" or "sub - mit" do not count)
        val n = words.count { w -> w.count { Character.isLetter(it) } >= 2 }
        val text = words.joinToString(" ")
        val latin = script == Script.LATIN
        val minWords = if (latin) LATIN_MIN_WORDS else OTHER_MIN_WORDS
        val minConf = if (latin) ctx.latinMinConf else OTHER_MIN_CONF
        // Hint letters only from words that are not capitalized: names ("Muñoz", "Фёдор") are no evidence
        val lw = lowerWords(words)
        // Cyrillic spelling rules exclude languages for sure (ь before a consonant is not
        // Bulgarian, ъ before a consonant is not Russian); Latin letters only hint (loanwords)
        // (Cyrillic names count too: Bulgarian texts write Russian names in Bulgarian spelling)
        val allowed = if (script == Script.LATIN) cands else Alphabets.allowed(text, script, cands).ifEmpty { cands }
        val hint = if (n < HINT_MIN_WORDS) null
            else if (script == Script.LATIN) Alphabets.hint(lw, script, cands)
            else allowed.singleOrNull()?.takeIf { allowed.size < cands.size }
        if (hint != null && script != Script.LATIN) { stats?.let { it.hintDecisions++; it.trace?.add("hint\t$hint\t1\t$text") }; return hint }
        if (allowed.size == 1) return null
        // Bulgarian / Russian / Ukrainian look alike to the model (old Bulgarian books read as
        // Russian with 0.85-0.99): in a text whose main language uses this script the model may
        // only choose when the spelling has ruled out the main language, and then only among
        // the rest. A run in a foreign script (a Russian quote in an English book) has no
        // language the user asked for: there the model decides from OTHER_MIN_WORDS words and
        // OTHER_MIN_CONF, else the script's preferred language stays.
        if (script != Script.LATIN && script != ctx.mainScript && default in allowed) {
            if (ctx.detector == null || n < minWords) return null
            val t0 = System.nanoTime()
            val d = ctx.detector.detect(modelText(text), allowed)
            stats?.let { it.detectorCalls++; it.detectorNanos += System.nanoTime() - t0 }
            val best = d?.takeIf { it.mass >= MIN_MASS }?.probs?.maxByOrNull { it.value } ?: return null
            if (best.value < minConf) return null
            stats?.let { it.modelDecisions++; it.trace?.add("foreign\t${best.key}\t${best.value}\t$text") }
            return best.key
        }
        if (script != Script.LATIN) {
            if (default in allowed || n < HINT_MIN_WORDS) return null
            val d = ctx.detector?.let { det ->
                val t0 = System.nanoTime()
                det.detect(modelText(text), allowed).also { stats?.let { it.detectorCalls++; it.detectorNanos += System.nanoTime() - t0 } }
            }
            val pick = d?.takeIf { it.mass >= MIN_MASS }?.probs?.maxByOrNull { it.value }
            val lang = pick?.key ?: allowed.first()
            stats?.let { it.modelDecisions++; it.trace?.add("spelling\t$lang\t${pick?.value ?: 0f}\t$text") }
            return lang
        }
        var model: String? = null
        var top: String? = null
        var topP = 0f
        if (ctx.detector != null && n >= minWords) {
            val t0 = System.nanoTime()
            val d = ctx.detector.detect(modelText(text), allowed)
            stats?.let { it.detectorCalls++; it.detectorNanos += System.nanoTime() - t0 }
            // The model must see one of the installed languages at all: renormalizing tiny
            // probabilities ("tion to falconry") would make any guess look sure
            if (d != null && d.mass >= MIN_MASS) {
                val best = d.probs.maxByOrNull { it.value }
                top = best?.key
                topP = best?.value ?: 0f
                if (best != null && best.value >= minConf) model = best.key
            }
        }
        if (hint != null && (top == null || top == hint)) {
            // Hint letters decide unless the model, when long enough to run, prefers another
            // language ("café" in an English sentence)
            stats?.let { it.hintDecisions++; it.trace?.add("hint\t$hint\t$topP\t$text") }
            return hint
        }
        if (model != null && model != default && latin && !agrees(words, model, topP, allowed, ctx, stats)) {
            stats?.let { it.trace?.add("disagree\t$model\t$topP\t$text") }
            return null
        }
        if (model != null) stats?.let { it.modelDecisions++; it.trace?.add("model\t$model\t$topP\t$text") }
        return model
    }

    /**
     * fastText is shaky on a few words ("In actual fact" -> Spanish 0.997): a switch away from
     * the default needs the clause without its first and without its last word to pick the
     * same language. A 3-word clause (too short for that) needs [SHORT_MIN_CONF].
     */
    private fun agrees(words: List<String>, lang: String, p: Float, cands: List<String>, ctx: LanguageContext, stats: DetectionStats?): Boolean {
        val det = ctx.detector ?: return true
        val real = words.filter { w -> w.count { Character.isLetter(it) } >= 2 }
        if (real.size < 4) return p >= SHORT_MIN_CONF
        for (sub in listOf(real.drop(1), real.dropLast(1))) {
            val t0 = System.nanoTime()
            val d = det.detect(modelText(sub.joinToString(" ")), cands)
            stats?.let { it.detectorCalls++; it.detectorNanos += System.nanoTime() - t0 }
            if (d?.probs?.maxByOrNull { it.value }?.key != lang) return false
        }
        return true
    }

    /** Words that do not start with a capital letter (names are no evidence for hint letters). */
    private fun lowerWords(words: List<String>) =
        words.filter { w -> w.firstOrNull { Character.isLetter(it) }?.isLowerCase() == true }.joinToString(" ")

    private fun merge(runs: List<Run>): List<Run> {
        val out = ArrayList<Run>()
        for (r in runs) {
            val last = out.lastOrNull()
            if (last != null && last.family == r.family && last.script == r.script) out[out.lastIndex] = Run(last.text + " " + r.text, r.script, r.family)
            else out += r
        }
        return out
    }

    companion object {
        const val HINT_MIN_WORDS = 3
        const val LATIN_MIN_WORDS = 3
        /** 0.95 from the Leipzig spike missed a third of the English titles in Spanish / German book text. */
        const val LATIN_MIN_CONF = 0.90f
        const val SHORT_MIN_CONF = 0.98f
        const val OTHER_MIN_WORDS = 5
        const val OTHER_MIN_CONF = 0.85f
        /** Minimum share of the model's probability the installed languages must have together. */
        const val MIN_MASS = 0.3f

    /**
         * Text as the model sees it: punctuation glued to words ("elf!»", "Rings)") makes unknown
         * tokens and lowers fastText's confidence a lot, so only letters, digits and inner
         * apostrophes / hyphens are kept.
         */
        fun modelText(text: String): String =
            MODEL_STRIP.replace(text.replace('\u2019', '\''), " ").split(' ').map { it.trim('\'', '\u2019', '-') }.filter { it.isNotEmpty() }.joinToString(" ")

        private val NON_LETTERS = Regex("[^\\p{L}]+")
        private val MODEL_STRIP = Regex("[^\\p{L}\\p{M}\\p{Nd}'\u2019\\-]+")
        private val ROMAN = Regex("^M{0,3}(CM|CD|D?C{0,3})(XC|XL|L?X{0,3})(IX|IV|V?I{0,3})$")

        /** Script of a word; single letters and Roman numerals count as neutral (follow the run). */
        fun scriptForSegmenting(word: String): Script {
            val letters = word.filter { Character.isLetter(it) }
            if (letters.length <= 1) return Script.NEUTRAL
            // "XIV", "IV.", "25.II.1940": every letter group is a Roman numeral
            val groups = word.split(NON_LETTERS).filter { it.isNotEmpty() }
            if (groups.all { ROMAN.matches(it) }) return Script.NEUTRAL
            return Script.ofWord(word)
        }
    }
}

/** Splits a run of words into clauses at , ; : brackets, quotes and dashes. */
object Clauses {
    private const val QUOTES = "\"\u201C\u201D\u201E\u00AB\u00BB\u2039\u203A"
    private const val OPEN = "([{" + QUOTES
    private const val CLOSE = ")]}" + QUOTES
    private val DASHES = setOf("-", "\u2013", "\u2014", "\u2012", "\u2015")

    fun split(words: List<String>): List<List<String>> {
        val out = ArrayList<List<String>>()
        var cur = ArrayList<String>()
        for ((i, w) in words.withIndex()) {
            if (cur.isNotEmpty() && (w.first() in OPEN || w in DASHES || w.first() in "\u2013\u2014")) {
                // An opening bracket / quote or a dash starts a new clause (the dash stays left)
                if (w in DASHES) { cur.add(w); out.add(cur); cur = ArrayList(); continue }
                out.add(cur); cur = ArrayList()
            }
            cur.add(w)
            val end = w.trimEnd { it in Marks.SENTENCE }
            val last = end.lastOrNull()
            if (last != null && (last in Marks.CLAUSE || last in CLOSE || last in "\u2013\u2014") && i < words.lastIndex) {
                out.add(cur); cur = ArrayList()
            }
        }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }
}

/**
 * Letters each language's alphabet adds (Latin: beyond a-z; Cyrillic: the whole
 * alphabet). A run whose special letters fit exactly one installed language of its
 * script belongs to that language (level 1.5). Languages not listed accept any letter.
 */
object Alphabets {
    private val latin = mapOf(
        "en" to "", "sw" to "", "id" to "", "ms" to "",
        "de" to "äöüß", "es" to "áéíóúüñ¿¡", "fr" to "àâæçéèêëîïôœùûüÿ", "it" to "àèéìíîòóùú",
        "pt" to "áâãàçéêíóôõú", "ca" to "àçéèíïòóúü·", "nl" to "áéíóúàèëïöü", "cs" to "áčďéěíňóřšťúůýž",
        "sk" to "áäčďéíĺľňóôŕšťúýž", "pl" to "ąćęłńóśźż", "hu" to "áéíóöőúüű", "ro" to "ăâîșşțţ",
        "tr" to "çğıöşüâîû", "sv" to "åäöé", "no" to "æøåéèêóòâô", "nb" to "æøåéèêóòâô", "nn" to "æøåéèêóòâô",
        "da" to "æøåé", "fi" to "äöåšž", "is" to "áðéíóúýþæö", "lv" to "āčēģīķļņšūž", "lt" to "ąčęėįšųūž",
        "sl" to "čšžćđ", "hr" to "čćđšž", "cy" to "âêîôûŵŷäëïöüáéíóúàèìòù", "lb" to "äëéèêâîôû",
        "eu" to "ñ", "gl" to "áéíóúñü", "sq" to "çë", "az" to "çəğıöşü",
        "vi" to "àáảãạăằắẳẵặâầấẩẫậèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵđ",
    )
    private val cyrillic = mapOf(
        "bg" to "абвгдежзийклмнопрстуфхцчшщъьюяѝ",
        "ru" to "абвгдеёжзийклмнопрстуфхцчшщъыьэюя",
        "uk" to "абвгґдеєжзиіїйклмнопрстуфхцчшщьюя",
        "sr" to "абвгдђежзијклљмнњопрстћуфхцчџш",
        "mk" to "абвгдѓежзѕијклљмнњопрстќуфхцчџш",
        "be" to "абвгдеёжзійклмнопрстуўфхцчшыьэюя",
        "kk" to "аәбвгғдеёжзийкқлмнңоөпрстуұүфхһцчшщъыіьэюя",
    )

    private val notBulgarian = Regex("ь(?!о)|[ыэё]")
    private val notRussian = Regex("ъ(?![еёюя])|ѝ")

    /**
     * Candidates whose alphabet holds every letter of [text] and whose spelling rules allow
     * it (Cyrillic). Languages without a table are always allowed.
     */
    fun allowed(text: String, script: Script, candidates: List<String>): List<String> {
        if (script != Script.CYRILLIC) return candidates
        val t = text.lowercase()
        val letters = t.filter { Character.isLetter(it) && Script.of(it.code) == Script.CYRILLIC }.toSet()
        if (letters.isEmpty()) return candidates
        return candidates.filter { f ->
            val a = cyrillic[f] ?: return@filter true
            letters.all { it in a } && when (f) {
                "bg" -> !notBulgarian.containsMatchIn(t)
                "ru" -> !notRussian.containsMatchIn(t)
                else -> true
            }
        }
    }

    /** The one candidate whose alphabet holds all special letters of [text], or null. */
    fun hint(text: String, script: Script, candidates: List<String>): String? {
        if (script == Script.CYRILLIC) return allowed(text, script, candidates).takeIf { it.size < candidates.size }?.singleOrNull()
        val table = when (script) {
            Script.LATIN -> latin
            Script.CYRILLIC -> cyrillic
            else -> return null
        }
        val letters = HashSet<Char>()
        for (c in text.lowercase()) {
            val special = when (script) {
                Script.LATIN -> (c.code > 127 && Character.isLetter(c) && Script.of(c.code) == Script.LATIN) || c in "¿¡·"
                else -> Character.isLetter(c) && Script.of(c.code) == Script.CYRILLIC
            }
            if (special) letters += c
        }
        if (letters.isEmpty()) return null
        // Latin needs at least one letter outside the plain alphabet; Cyrillic letters
        // shared by every candidate are no evidence either
        val fits = candidates.filter { f -> table[f]?.let { a -> letters.all { it in a } } ?: true }
        return fits.singleOrNull()?.takeIf { f -> table.containsKey(f) && (script == Script.LATIN || letters.any { l -> candidates.any { o -> o != f && table[o]?.contains(l) == false } }) }
    }
}
