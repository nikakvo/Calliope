// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import com.nikakvo.calliope.engine.GlasKind
import com.nikakvo.calliope.engine.GlasModel
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** What a catalog entry or a download of a Glas BG voice adds to a Piper one. */
data class GlasEntry(
    val kind: GlasKind,
    /** Version of the author's package the files belong to, e.g. "0.4.9". */
    val version: String,
    val license: String,
    /** Identifies this version: changes with any file or with the license. */
    override val sig: String,
    /** Newest commit date of the files (epoch ms). */
    override val date: Long,
    /** Version of the word stress model. */
    val stress: String = "",
    /** What is out but needs a newer Calliope ("version 0.5"), null if there is nothing. */
    val newer: String? = null,
) : OwnVersion {
    fun toJson(): JSONObject = JSONObject().put("kind", kind.name).put("version", version).put("license", license)
        .put("sig", sig).put("date", date).put("stress", stress)

    companion object {
        fun fromJson(o: JSONObject) = GlasEntry(
            GlasKind.valueOf(o.getString("kind")), o.getString("version"), o.getString("license"), o.getString("sig"), o.getLong("date"), o.optString("stress"),
        )
    }
}

/** One published version of a Glas BG voice. */
data class GlasRelease(
    val sha: String, val version: String, val license: String, val date: Long, val sample: String, val files: List<CatalogFile>,
) {
    fun toJson(): JSONObject = JSONObject().put("sha", sha).put("version", version).put("license", license)
        .put("date", java.time.Instant.ofEpochMilli(date).toString()).put("sample", sample)
        .put("files", JSONArray(files.map { JSONObject().put("path", it.path).put("size", it.size).put("oid", it.oid) }))
}

/**
 * The Glas BG voices (Bulgarian, by Mony Dochev) on Hugging Face. They have no voices.json: each
 * generation is one repo. The app ships the versions it was made for (releases.json) and takes a
 * newer one only from the same package series with the same file names. Another series can need
 * other text rules or models, so the last usable version stays and the app says so.
 */
object GlasCatalog {
    /** A repo with files for the voices. */
    open class Source(
        val id: String, val repo: String,
        /** Package series this Calliope can use: "0.4" takes 0.4.9, 0.4.10, ... */
        val series: String,
        /** Path in the repo -> name in the voice folder. */
        val files: Map<String, String>,
    )

    class Spec(val kind: GlasKind, repo: String, val key: String, val name: String, series: String, files: Map<String, String>) :
        Source(kind.name, repo, series, files)

    /**
     * Word stress for all the voices. The voice repos hold its first version (stress_small.onnx);
     * this one makes fewer mistakes and knows both stresses of a compound.
     */
    val stress = Source("STRESS", "monydochev/bgmstress2", "2.1", mapOf("stress.onnx" to GlasModel.STRESS))

    val specs = listOf(
        Spec(
            GlasKind.V2, "monydochev/bgmtts2", "bg_BG-glas2-high", "Glas BG 2", "0.4",
            mapOf("text.fp16.onnx" to "text.onnx", "decoder_prosody.fp16.onnx" to "prosody.onnx", "decoder_gen.mix.onnx" to "sound.onnx"),
        ),
        Spec(
            GlasKind.V3, "monydochev/bgmtts3", "bg_BG-glas3-high", "Glas BG 3", "0.1",
            mapOf("text.fp16.onnx" to "text.onnx", "prosody.fp16.onnx" to "prosody.onnx", "decoder.mix.onnx" to "sound.onnx", "voices.json" to GlasModel.VOICES),
        ),
        Spec(
            GlasKind.FAST, "monydochev/bgmtts3-fast", "bg_BG-glas3fast-high", "Glas BG 3 Fast", "0.2",
            mapOf("text.q8.onnx" to "text.onnx", "sound.q8.onnx" to "sound.onnx"),
        ),
    )

    val sources: List<Source> = specs + stress

    fun spec(kind: GlasKind) = specs.first { it.kind == kind }

    /** Reads releases.json (shipped, cached or a test override); unusable entries are left out. */
    fun parseReleases(json: String): Map<String, GlasRelease> {
        val o = JSONObject(json)
        val out = HashMap<String, GlasRelease>()
        for (s in sources) {
            val r = o.optJSONObject(s.id) ?: continue
            val a = r.getJSONArray("files")
            val files = List(a.length()) { a.getJSONObject(it) }
                .map { f -> CatalogFile(f.getString("path"), f.getLong("size"), "", f.getString("oid"), s.files[f.getString("path")] ?: return@map null) }
            if (files.any { it == null } || files.size != s.files.size) continue
            out[s.id] = GlasRelease(
                r.getString("sha"), r.getString("version"), r.getString("license"), ModelDates.parseIso(r.getString("date")) ?: 0L,
                r.optString("sample"), files.filterNotNull(),
            )
        }
        return out
    }

    fun toJson(releases: Map<String, GlasRelease>): String =
        JSONObject().apply { releases.forEach { (k, r) -> put(k, r.toJson()) } }.toString()

    /** Result of a repo check: [release] is null when this Calliope cannot use the published [version]. */
    class Answer(val sha: String, val version: String, val release: GlasRelease?)

    private val WHEEL = Regex("""^[a-z0-9_]+-(\d+(?:\.\d+)*)-.*\.whl$""")
    private val LICENSES = mapOf("mit" to "MIT", "cc-by-4.0" to "CC BY 4.0")

    /**
     * Parses the answer of api/models/<repo>?blobs=true. The version is the one of the newest
     * package file; the release still has no date (it is asked for separately).
     */
    fun parseInfo(s: Source, json: String): Answer {
        val o = JSONObject(json)
        val sha = o.optString("sha")
        val list = o.optJSONArray("siblings") ?: JSONArray()
        val files = List(list.length()) { list.getJSONObject(it) }.associateBy { it.optString("rfilename") }
        val version = files.keys.mapNotNull { WHEEL.find(it)?.groupValues?.get(1) }.maxWithOrNull(::compareVersions).orEmpty()
        val fits = version == s.series || version.startsWith(s.series + ".")
        val need = s.files.map { (path, name) ->
            files[path]?.let { f -> CatalogFile(path, f.optLong("size"), "", f.optJSONObject("lfs")?.optString("sha256").orEmpty().ifEmpty { f.optString("blobId") }, name) }
        }
        if (!fits || need.any { it == null || it.size <= 0 || !OID.matches(it.oid) }) return Answer(sha, version, null)
        val lic = o.optJSONObject("cardData")?.optString("license").orEmpty()
        val sample = files.keys.firstOrNull { it.startsWith("samples/") && it.endsWith("_voices.wav") }.orEmpty()
        return Answer(sha, version, GlasRelease(sha, version, LICENSES[lic] ?: lic.ifEmpty { "not stated" }, 0, sample, need.filterNotNull()))
    }

    private val OID = Regex("[0-9a-f]{40}|[0-9a-f]{64}")

    fun compareVersions(a: String, b: String): Int {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 }).let { if (it != 0) return it }
        return 0
    }

    /** The voices that [releases] has all files for; [newer] = versions by source this Calliope cannot use. */
    fun voices(releases: Map<String, GlasRelease>, newer: Map<String, String> = emptyMap()): List<CatalogVoice> {
        val st = releases[stress.id] ?: return emptyList()
        return specs.mapNotNull { s ->
            val note = newer[s.id]?.let { "version $it" } ?: newer[stress.id]?.let { "word stress $it" }
            releases[s.id]?.let { voice(s, it, st, note) }
        }
    }

    private fun voice(s: Spec, own: GlasRelease, st: GlasRelease, newer: String?): CatalogVoice {
        val kind = s.kind
        val r = own.copy(date = maxOf(own.date, st.date), files = own.files + st.files.map { it.copy(repo = stress.repo, sha = st.sha) })
        val names = GlasModel.speakerNames(kind)
        return CatalogVoice(
            key = s.key, name = s.name, languageCode = "bg_BG", family = "bg", region = "BG",
            nameNative = "\u0431\u044a\u043b\u0433\u0430\u0440\u0441\u043a\u0438", nameEnglish = "Bulgarian", countryEnglish = "Bulgaria",
            quality = "high", numSpeakers = names.size, speakers = names.withIndex().associate { (i, n) -> i to n },
            files = r.files, aliases = emptyList(), repo = s.repo, sha = r.sha, sample = r.sample,
            glas = GlasEntry(kind, r.version, r.license, sig(r), r.date, st.version, newer),
        )
    }

    private fun sig(r: GlasRelease): String {
        val text = r.license + "\n" + r.files.sortedBy { it.name }.joinToString("\n") { "${it.name} ${it.oid}" }
        return MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(16).joinToString("") { "%02x".format(it) }
    }

    /** Card of a voice in the style of Piper's MODEL_CARD (the repos have no such file). */
    fun card(e: GlasEntry): String {
        val s = spec(e.kind)
        val credit = if (e.kind == GlasKind.FAST) {
            "* Credits: Mony Dochev; adapted from Kartoffel-TinyVoca-v0.4 by Sebastian Bodza (CC BY 4.0), trained further for Bulgarian and English\n"
        } else "* Credits: Mony Dochev\n"
        return "# ${s.name} (${s.repo.substringAfter('/')} ${e.version})\n\n* Language: bg_BG\n* Speakers: ${GlasModel.speakerNames(e.kind).size}\n" +
            "* License: ${e.license}\n$credit* Word stress: bgmstress2 ${e.stress} (MIT)\n* Source: https://huggingface.co/${s.repo}\n"
    }
}
