// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter

/**
 * Validation harness for language detection on book text (not a unit test): runs only when
 * CALLIOPE_EVAL points to a list "<text file><TAB><main language><TAB>pdf|wiki". Level 2 is the
 * real fastText model through ~/harnesses/calliope/langid/ftserve (CALLIOPE_FTSERVE, CALLIOPE_LID).
 * Writes <name>.pieces.tsv and summary.tsv into CALLIOPE_EVAL_OUT.
 */
class SegmentEvalTest {
    private class FtServe(exe: String, model: String) : LanguageDetector {
        private val p = ProcessBuilder(exe, model).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        private val w = OutputStreamWriter(p.outputStream, Charsets.UTF_8)
        private val r = BufferedReader(InputStreamReader(p.inputStream, Charsets.UTF_8))
        override fun detect(text: String, candidates: List<String>): Detection? {
            w.write(candidates.joinToString(",") + "\t" + text.replace('\t', ' ').replace('\n', ' ') + "\n")
            w.flush()
            val v = r.readLine().trim().split(' ').map { it.toFloat() }
            val sum = v.sum()
            if (sum <= 0f) return null
            return Detection(candidates.indices.associate { candidates[it] to v[it] / sum }, sum)
        }
    }

    private val installed = (System.getenv("CALLIOPE_INSTALLED") ?: "bg,de,en,es,fr,ru,uk").split(',').toSet()
    private val scriptOf = { f: String -> if (f in setOf("bg", "ru", "uk", "sr", "mk", "be", "kk")) Script.CYRILLIC else if (f == "el") Script.GREEK else Script.LATIN }
    private val preferred = mapOf(Script.LATIN to "en", Script.CYRILLIC to "bg", Script.GREEK to "el")

    private fun prepare(raw: String, mode: String): String = if (mode == "pdf") {
        raw.replace(Regex("(\\p{L}) ?-\\s*\\n\\s*(\\p{Ll})"), "$1$2").replace(Regex("\\s*\\n\\s*"), " ")
    } else {
        raw.lines().filter { !it.startsWith("=") && !it.startsWith("REV ") }.joinToString("\n")
    }

    @Test fun evaluate() {
        val list = System.getenv("CALLIOPE_EVAL")
        assumeTrue(list != null)
        val out = File(System.getenv("CALLIOPE_EVAL_OUT") ?: "eval-out").apply { mkdirs() }
        val ft = FtServe(System.getenv("CALLIOPE_FTSERVE")!!, System.getenv("CALLIOPE_LID")!!)
        val summary = StringBuilder("file\tmain\twords\tpieces\tforeign_pieces\tforeign_words\tdetector_calls\tus_per_call\tus_per_sentence\tmixed_clause_candidates\n")
        for (line in File(list!!).readLines().filter { it.isNotBlank() && !it.startsWith("#") }) {
            val (path, main, mode) = line.split('\t')
            val text = prepare(File(path).readText(), mode)
            val calls = StringBuilder()
            val rec = LanguageDetector { t, c ->
                ft.detect(t, c).also { d ->
                    val b = d?.probs?.maxByOrNull { it.value }
                    calls.append("${b?.key}\t${"%.3f".format(b?.value ?: 0f)}\t${"%.3f".format(d?.mass ?: 0f)}\t${c.joinToString(",")}\t$t\n")
                }
            }
            val ctx = LanguageContext(main, installed, scriptOf, { s -> preferred[s]?.takeIf { it in installed } ?: installed.firstOrNull { scriptOf(it) == s } }, rec, true,
                latinMinConf = System.getenv("CALLIOPE_LATIN_CONF")?.toFloat() ?: LanguageSegmenter.LATIN_MIN_CONF)
            val trace = ArrayList<String>()
            val stats = DetectionStats(trace)
            val seg = LanguageSegmenter()
            val sentences = SentenceSplitter().split(TextCleaner.clean(text))
            val tsv = StringBuilder("sent\tfamily\tscript\twords\ttext\n")
            var words = 0; var pieces = 0; var foreign = 0; var foreignWords = 0; var mixed = 0
            val mixedTsv = StringBuilder()
            for ((si, s) in sentences.withIndex()) {
                val runs = seg.runs(s, ctx, stats)
                for (r in runs) {
                    val n = r.text.split(' ').count { w -> w.any { Character.isLetter(it) } }
                    words += n; pieces++
                    if (r.family != main) { foreign++; foreignWords += n }
                    tsv.append("$si\t${r.family}\t${r.script}\t$n\t${r.text}\n")
                    // A clause without punctuation that holds two languages: halves disagree surely
                    for (c in Clauses.split(r.text.split(' '))) {
                        val lw = c.filter { w -> w.any { Character.isLetter(it) } }
                        if (lw.size < 6) continue
                        val cands = ctx.candidates(r.script)
                        if (cands.size < 2) continue
                        val h1 = c.subList(0, c.size / 2).joinToString(" ")
                        val h2 = c.subList(c.size / 2, c.size).joinToString(" ")
                        val minC = if (r.script == Script.LATIN) 0.95f else 0.85f
                        val p1 = ft.detect(h1, cands)?.takeIf { it.mass >= 0.3f }?.probs?.maxByOrNull { it.value }
                        val p2 = ft.detect(h2, cands)?.takeIf { it.mass >= 0.3f }?.probs?.maxByOrNull { it.value }
                        if (p1 != null && p2 != null && p1.key != p2.key && p1.value >= minC && p2.value >= minC) {
                            mixed++
                            mixedTsv.append("$si\t${p1.key}:${"%.2f".format(p1.value)}\t${p2.key}:${"%.2f".format(p2.value)}\t${c.joinToString(" ")}\n")
                        }
                    }
                }
            }
            val name = File(path).name
            File(out, "$name.pieces.tsv").writeText(tsv.toString())
            File(out, "$name.mixed.tsv").writeText(mixedTsv.toString())
            File(out, "$name.trace.tsv").writeText(trace.joinToString("\n"))
            File(out, "$name.calls.tsv").writeText(calls.toString())
            val usCall = if (stats.detectorCalls > 0) stats.detectorNanos / 1000.0 / stats.detectorCalls else 0.0
            val usSent = stats.detectorNanos / 1000.0 / maxOf(1, sentences.size)
            summary.append("$name\t$main\t$words\t$pieces\t$foreign\t$foreignWords\t${stats.detectorCalls}\t${"%.1f".format(usCall)}\t${"%.1f".format(usSent)}\t$mixed\n")
        }
        File(out, "summary.tsv").writeText(summary.toString())
        print(summary)
    }
}
