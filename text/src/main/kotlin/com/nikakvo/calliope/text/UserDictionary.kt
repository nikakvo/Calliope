// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

/** One user dictionary entry: [word] of [language] is spoken as [say] (respelled in the same language). */
data class DictEntry(val language: String, val word: String, val say: String, val matchCase: Boolean = false)

/**
 * The user's pronunciation dictionary: whole words, case-insensitive unless an entry asks
 * to match case. Applied to the text of each piece after normalization, before phonemizing,
 * with the entries of the piece's language. Longer entries win over shorter ones they contain.
 */
class UserDictionary(entries: List<DictEntry>) {
    private val byLanguage: Map<String, Regex?>
    private val lookup: Map<String, Map<String, DictEntry>>

    init {
        val valid = entries.filter { it.word.isNotBlank() }
        lookup = valid.groupBy { it.language }.mapValues { (_, list) ->
            // Exact-case entries first, so they win over a case-insensitive entry of the same word
            list.sortedBy { !it.matchCase }.associateBy { if (it.matchCase) "=" + it.word.trim() else it.word.trim().lowercase() }
        }
        byLanguage = valid.groupBy { it.language }.mapValues { (_, list) ->
            val alts = list.map { it.word.trim() }.distinct().sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
            if (alts.isEmpty()) null else Regex("(?iu)(?<![\\p{L}\\p{N}])(?:$alts)(?![\\p{L}\\p{N}])")
        }
    }

    fun apply(text: String, language: String): String = apply(MappedText.of(text), language).text

    /** [apply] that keeps the map to the original text (word highlight). */
    fun apply(text: MappedText, language: String): MappedText {
        val re = byLanguage[language] ?: return text
        val map = lookup.getValue(language)
        return re.replaceMapped(text) { m ->
            (map["=" + m.value] ?: map[m.value.lowercase()]?.takeIf { !it.matchCase })?.say ?: m.value
        }
    }

    companion object {
        val EMPTY = UserDictionary(emptyList())
    }
}
