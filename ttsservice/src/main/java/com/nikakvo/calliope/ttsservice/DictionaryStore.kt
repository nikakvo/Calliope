// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import com.nikakvo.calliope.text.DictEntry
import com.nikakvo.calliope.text.UserDictionary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The user dictionary on disk (files/dictionary.json) and its JSON import / export format:
 * {"app":"calliope","version":1,"entries":[{"language":"bg","word":"...","say":"...","matchCase":false}]}
 */
class DictionaryStore(private val file: File) {
    private val _entries = MutableStateFlow(load())
    val entries: StateFlow<List<DictEntry>> = _entries
    @Volatile var compiled: UserDictionary = UserDictionary(_entries.value)
        private set

    private fun load(): List<DictEntry> = try {
        if (file.exists()) parse(file.readText()) else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    @Synchronized
    private fun save(list: List<DictEntry>) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(toJson(list))
        tmp.renameTo(file)
        _entries.value = list
        compiled = UserDictionary(list)
    }

    /** Adds or replaces the entry with the same language and word. */
    fun put(e: DictEntry) = save(_entries.value.filterNot { same(it, e) } + e.copy(word = e.word.trim(), say = e.say.trim()))

    fun remove(e: DictEntry) = save(_entries.value.filterNot { same(it, e) })

    /** Merges entries from an exported file; returns how many were added or changed. */
    fun import(json: String): Int {
        val incoming = parse(json)
        var list = _entries.value
        var changed = 0
        for (e in incoming) {
            val old = list.firstOrNull { same(it, e) }
            if (old != e) { list = list.filterNot { same(it, e) } + e; changed++ }
        }
        save(list)
        return changed
    }

    fun export(): String = toJson(_entries.value)

    private fun same(a: DictEntry, b: DictEntry) =
        a.language == b.language && a.word.trim().equals(b.word.trim(), ignoreCase = !(a.matchCase || b.matchCase))

    companion object {
        fun parse(json: String): List<DictEntry> {
            val o = JSONObject(json)
            require(o.optString("app") == "calliope") { "not a Calliope dictionary file" }
            val a = o.getJSONArray("entries")
            return (0 until a.length()).map { i ->
                val e = a.getJSONObject(i)
                DictEntry(e.getString("language"), e.getString("word"), e.getString("say"), e.optBoolean("matchCase", false))
            }.filter { it.word.isNotBlank() && it.language.isNotBlank() }
        }

        fun toJson(list: List<DictEntry>): String = JSONObject().put("app", "calliope").put("version", 1).put(
            "entries",
            JSONArray(list.sortedWith(compareBy({ it.language }, { it.word.lowercase() })).map { e ->
                JSONObject().put("language", e.language).put("word", e.word).put("say", e.say).put("matchCase", e.matchCase)
            }),
        ).toString(2)
    }
}
