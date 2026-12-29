// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import com.nikakvo.calliope.engine.TinyModel
import com.nikakvo.calliope.engine.TinySpeaker
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** What a catalog entry or a download of a TinyVoca or Kitten voice adds to a Piper one. */
data class TinyEntry(
    val model: TinyModel,
    val license: String,
    val credit: String,
    /** What the makers ask of the people who use the voice; empty = nothing. */
    val note: String,
    override val sig: String,
    override val date: Long,
    /** Path of a sample in the repo for every speaker. */
    val samples: List<String> = emptyList(),
) : OwnVersion {
    /** A Piper voice that runs on the TinyVoca engine, because it needs our text rules (Hebrew). Listed with the Piper voices. */
    val piper: Boolean get() = model.front == "he"

    /** Family of the voice as shown to the user. */
    val family: String get() = if (piper) "Piper" else if (model.kitten) "Kitten" else "TinyVoca"

    fun toJson(): JSONObject = JSONObject().put("model", model.toJson()).put("license", license).put("credit", credit)
        .put("note", note).put("sig", sig).put("date", date).put("samples", JSONArray(samples))

    companion object {
        fun fromJson(o: JSONObject) = TinyEntry(
            TinyModel.fromJson(o.getJSONObject("model")), o.getString("license"), o.getString("credit"), o.getString("note"),
            o.getString("sig"), o.getLong("date"), o.getJSONArray("samples").let { a -> List(a.length()) { a.getString(it) } },
        )
    }
}

/**
 * The TinyVoca voices: one small model per language, each from its own maker. A
 * model only works with the text rules and the sound list it was trained with, and those are part
 * of the app. So the list (tiny/voices.json) and its commits are fixed; new ones come with a new Calliope.
 * The Kitten voices are listed here too: same rules, another model and a file with the speakers.
 * One entry is a Piper voice ([TinyEntry.piper]) and is shown in the Piper section.
 */
object TinyCatalog {
    fun parse(json: String): List<CatalogVoice> {
        val a = JSONArray(json)
        return List(a.length()) { voice(a.getJSONObject(it)) }
    }

    private fun voice(o: JSONObject): CatalogVoice {
        val s = o.getJSONArray("speakers").let { a -> List(a.length()) { a.getJSONObject(it) } }
        val code = o.getString("language")
        val oid = o.getString("sha256")
        val license = o.getString("license")
        val model = TinyModel(o.getString("front"), code, o.getString("english"), s.mapIndexed { i, x -> TinySpeaker(x.getString("name"), x.getDouble("gain").toFloat(), x.optInt("id", i)) }, o.optInt("rate", 24000))
        val extra = o.optJSONArray("extra")?.let { a -> List(a.length()) { a.getJSONObject(it) } }.orEmpty()
            .map { CatalogFile(it.getString("path"), it.getLong("size"), "", it.getString("sha256"), it.optString("as").ifEmpty { it.getString("path").substringAfterLast('/') }, it.optString("repo"), it.optString("sha")) }
        val sig = MessageDigest.getInstance("SHA-256").digest((listOf(license, oid) + extra.map { it.oid }).joinToString("\n").toByteArray()).take(16).joinToString("") { "%02x".format(it) }
        return CatalogVoice(
            key = o.getString("key"), name = o.getString("name"), languageCode = code, family = code.substringBefore('_'), region = code.substringAfter('_'),
            nameNative = o.getString("native"), nameEnglish = o.getString("english"), countryEnglish = o.getString("country"),
            quality = o.getString("key").substringAfterLast('-'), numSpeakers = s.size,
            speakers = if (s.size > 1) s.withIndex().associate { (i, x) -> i to x.getString("name") } else emptyMap(),
            files = listOf(CatalogFile(o.getString("path"), o.getLong("size"), "", oid, TinyModel.MODEL)) + extra,
            aliases = emptyList(), repo = o.getString("repo"), sha = o.getString("sha"),
            tiny = TinyEntry(
                model, license, o.getString("credit"), o.getString("note"), sig, ModelDates.parseIso(o.getString("date")) ?: 0L, s.map { it.getString("sample") },
            ),
        )
    }

    /** Card of a voice in the style of Piper's MODEL_CARD. */
    fun card(e: TinyEntry, repo: String): String =
        "# ${e.family} ${e.model.languageName}\n\n* Language: ${e.model.languageCode}\n* Speakers: ${e.model.speakers.size}\n* License: ${e.license}\n" +
            "* Credits: ${e.credit}" + when (e.family) { "Piper", "Kitten" -> ""; else -> "; based on tiny-voca by Muhammed Nazeem" } + "\n" + (if (e.note.isEmpty()) "" else "* Note: ${e.note}\n") +
            "* Source: ${HfClient.repoUrl(repo)}\n"
}
