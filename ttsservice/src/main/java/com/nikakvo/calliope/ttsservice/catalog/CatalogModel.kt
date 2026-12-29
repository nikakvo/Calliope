// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import org.json.JSONObject

/** Version of a voice that is not from Piper's list. */
interface OwnVersion {
    /** Changes with any file or with the license. */
    val sig: String
    /** Date of the files (epoch ms). */
    val date: Long
}

/** One file of a voice in rhasspy/piper-voices (size and md5 from voices.json) or in a repo of its own. */
data class CatalogFile(
    val path: String, val size: Long, val md5: String,
    /** Outside Piper, instead of [md5]: sha256 of the file, or the git blob id of a small one. */
    val oid: String = "",
    /** Name on the phone when it differs from the one in the repo. */
    val saveAs: String = "",
    /** Repo and commit when they are not those of the voice (the word stress model of the Glas BG voices). */
    val repo: String = "",
    val sha: String = "",
) {
    val name: String get() = saveAs.ifEmpty { path.substringAfterLast('/') }
}

/** A voice as listed in the repo's voices.json (nothing hard-coded), a Glas BG ([glas]) or a TinyVoca or Kitten voice ([tiny]). */
data class CatalogVoice(
    val key: String,
    val name: String,
    val languageCode: String,
    val family: String,
    val region: String,
    val nameNative: String,
    val nameEnglish: String,
    val countryEnglish: String,
    val quality: String,
    val numSpeakers: Int,
    /** Speaker id -> name (from speaker_id_map; empty for single-speaker voices). */
    val speakers: Map<Int, String>,
    val files: List<CatalogFile>,
    val aliases: List<String>,
    val repo: String = HfClient.REPO,
    /** Commit of [repo], empty = the commit of the catalog. */
    val sha: String = "",
    /** Path of the one sample of a Glas BG voice (all speakers in it). */
    val sample: String = "",
    val glas: GlasEntry? = null,
    val tiny: TinyEntry? = null,
) {
    /** Null for a Piper voice. */
    val own: OwnVersion? get() = glas ?: tiny

    /** The model file; outside Piper all files as one, with the signature as checksum. */
    val model: CatalogFile? get() = own?.let { CatalogFile(repo, totalBytes, it.sig) } ?: files.firstOrNull { it.path.endsWith(".onnx") }
    val config: CatalogFile? get() = files.firstOrNull { it.path.endsWith(".onnx.json") }
    val card: CatalogFile? get() = files.firstOrNull { it.name == "MODEL_CARD" }

    /** Folder of the voice in the repo, e.g. "bg/bg_BG/dimitar/medium". */
    val dir: String get() = (model ?: files.first()).path.substringBeforeLast('/')

    /** Download size of the voice (model + config + card). */
    val totalBytes: Long get() = files.sumOf { it.size }

    val collection: VoiceCollection get() = if (glas != null) VoiceCollection.MONY_DOCHEV else when (tiny?.family) {
        "Kitten" -> VoiceCollection.KITTEN
        "TinyVoca" -> VoiceCollection.TINYVOCA
        else -> VoiceCollection.PIPER
    }

    /** Name of the sample in the assets of the app, for voices whose maker has none online; else null. */
    fun sampleAsset(speaker: Int): String? = samplePath(speaker).takeIf { it.startsWith("asset:") }?.removePrefix("asset:")

    fun samplePath(speaker: Int): String = if (glas != null) sample else if (tiny != null) tiny.samples[speaker] else "$dir/samples/speaker_$speaker.mp3"

    /** "Bulgarian, Bulgaria" style label of the language variant. */
    val languageLabel: String get() = listOf(nameEnglish, countryEnglish).filter { it.isNotEmpty() }.joinToString(", ")
}

/**
 * Voices that come from the same maker or model type: a section of the catalog. The order here is
 * the order on the screen. [short] names it where voices of all sections are listed together.
 */
enum class VoiceCollection(val title: String, val short: String, val about: String) {
    MONY_DOCHEV("Mony Dochev", "Glas BG", "Glas BG: voices trained specially for Bulgarian, with word stress chosen from the whole sentence."),
    TINYVOCA("TinyVoca", "TinyVoca", "Small and fast voices by many authors, trained for the languages they speak."),
    KITTEN("Kitten TTS 2", "Kitten", "Natural voices by KittenML, each model trained for one language, with 3 to 10 speakers."),
    PIPER("Piper", "Piper", "The largest choice of languages. Voices of many authors, nearly all from rhasspy/piper-voices."),
}

/** All voices of one language family, as shown in the catalog. */
data class CatalogLanguage(val family: String, val nameNative: String, val nameEnglish: String, val voices: List<CatalogVoice>)

object CatalogParser {
    /** Parses voices.json. Entries without a model and config are skipped. */
    fun parse(json: String): List<CatalogVoice> {
        val root = JSONObject(json)
        val out = ArrayList<CatalogVoice>()
        for (k in root.keys()) {
            val o = root.optJSONObject(k) ?: continue
            val lang = o.optJSONObject("language") ?: JSONObject()
            val files = ArrayList<CatalogFile>()
            o.optJSONObject("files")?.let { f ->
                for (p in f.keys()) {
                    val e = f.optJSONObject(p) ?: continue
                    files += CatalogFile(p, e.optLong("size_bytes"), e.optString("md5_digest"))
                }
            }
            val speakers = HashMap<Int, String>()
            o.optJSONObject("speaker_id_map")?.let { m -> for (n in m.keys()) speakers[m.optInt(n)] = n }
            val aliases = o.optJSONArray("aliases")?.let { a -> List(a.length()) { a.optString(it) } } ?: emptyList()
            val v = CatalogVoice(
                key = o.optString("key").ifEmpty { k },
                name = o.optString("name"),
                languageCode = lang.optString("code"),
                family = lang.optString("family").ifEmpty { lang.optString("code").substringBefore('_') },
                region = lang.optString("region"),
                nameNative = lang.optString("name_native"),
                nameEnglish = lang.optString("name_english"),
                countryEnglish = lang.optString("country_english"),
                quality = o.optString("quality"),
                numSpeakers = o.optInt("num_speakers", 1),
                speakers = speakers,
                files = files.sortedBy { it.path },
                aliases = aliases,
            )
            if (v.model != null && v.config != null) out += v
        }
        return out.sortedBy { it.key }
    }
}

/** What an installed voice needs, compared with the catalog. */
enum class UpdateKind {
    NONE,
    /** Only MODEL_CARD changed. */
    CARD,
    /** The .onnx.json changed, the model did not. */
    CONFIG,
    /** The model was retrained (the .onnx changed). */
    MODEL,
    /** The voice is no longer in the catalog. */
    REMOVED,
}

/** Checksums of an installed voice (from its meta.json). */
data class InstalledVoice(
    val key: String,
    val catalogKey: String,
    val modelBytes: Long,
    val modelMd5: String,
    val configBytes: Long,
    val configMd5: String,
    val cardMd5: String,
    val modelDate: Long = 0,
)

/** Identifies one catalog version of a voice (model, config and card checksums). */
object UpdateSkip {
    fun sig(modelMd5: String, configMd5: String, cardMd5: String?): String =
        "${modelMd5.lowercase()}:${configMd5.lowercase()}:${cardMd5.orEmpty().lowercase()}"

    fun sig(c: CatalogVoice): String? {
        val model = c.model ?: return null
        return sig(model.md5, c.config?.md5.orEmpty(), c.card?.md5)
    }
}

/**
 * [skipped]: the user declined exactly this catalog version with "Keep old"; it is shown as
 * "Newer version skipped" and can still be taken, but is not counted, announced or in "Update all".
 */
data class VoiceUpdate(val installedKey: String, val catalog: CatalogVoice?, val kind: UpdateKind, val skipped: Boolean = false) {
    /** Files to download for this update (MODEL_CARD is always refreshed). */
    val files: List<CatalogFile>
        get() {
            val c = catalog ?: return emptyList()
            return when (kind) {
                UpdateKind.NONE, UpdateKind.REMOVED -> emptyList()
                UpdateKind.CARD -> listOfNotNull(c.card)
                UpdateKind.CONFIG -> listOfNotNull(c.config, c.card)
                UpdateKind.MODEL -> if (c.own != null) c.files else listOfNotNull(c.model, c.config, c.card)
            }
        }
}

class Catalog(val sha: String, val voices: List<CatalogVoice>) {
    private val byKey = voices.associateBy { it.key }
    private val byAlias = HashMap<String, CatalogVoice>().apply {
        for (v in voices) for (a in v.aliases) put(a, v)
    }

    operator fun get(key: String): CatalogVoice? = byKey[key]

    /** Finds the catalog entry of an installed key, following renames (aliases). */
    fun resolve(key: String): CatalogVoice? = byKey[key] ?: byAlias[key]

    /**
     * Languages sorted by English name; inside a language installed voices come
     * first, then by name and quality. [query] matches key, name, language
     * (native/English), country, language code and collection; [collection] limits the list to one.
     */
    fun languages(installedCatalogKeys: Set<String>, query: String = "", collection: VoiceCollection? = null): List<CatalogLanguage> {
        val q = query.trim().lowercase()
        val qualityRank = mapOf("x_low" to 0, "low" to 1, "medium" to 2, "high" to 3)
        return voices.filter { v -> collection == null || v.collection == collection }.filter { v ->
            q.isEmpty() || listOf(v.key, v.name, v.nameNative, v.nameEnglish, v.countryEnglish, v.languageCode, v.collection.title)
                .any { it.lowercase().contains(q) }
        }.groupBy { it.family }.map { (family, list) ->
            val first = list.first()
            CatalogLanguage(
                family, first.nameNative, first.nameEnglish,
                list.sortedWith(
                    compareByDescending<CatalogVoice> { it.key in installedCatalogKeys }
                        .thenBy { it.languageCode }.thenBy { it.name }.thenBy { qualityRank[it.quality] ?: 9 },
                ),
            )
        }.sortedBy { it.nameEnglish.ifEmpty { it.family } }
    }

    fun diff(v: InstalledVoice): VoiceUpdate {
        val c = resolve(v.catalogKey) ?: resolve(v.key) ?: return VoiceUpdate(v.key, null, UpdateKind.REMOVED)
        val model = c.model!!
        c.own?.let { own ->
            // An older catalog entry (e.g. a cleared cache) is not an update
            val same = model.md5 == v.modelMd5 || (v.modelDate > 0 && own.date <= v.modelDate)
            return VoiceUpdate(v.key, c, if (same) UpdateKind.NONE else UpdateKind.MODEL)
        }
        val config = c.config!!
        val kind = when {
            !model.md5.equals(v.modelMd5, true) || model.size != v.modelBytes -> UpdateKind.MODEL
            !config.md5.equals(v.configMd5, true) || config.size != v.configBytes -> UpdateKind.CONFIG
            c.card != null && !c.card!!.md5.equals(v.cardMd5, true) -> UpdateKind.CARD
            else -> UpdateKind.NONE
        }
        return VoiceUpdate(v.key, c, kind)
    }
}

/** Reads the license lines of a MODEL_CARD ("* License: CC0"); empty if none. */
object ModelCard {
    private val LICENSE = Regex("""(?im)^\s*[*-]?\s*License\s*:\s*(.+?)\s*$""")

    fun licenses(card: String?): List<String> =
        if (card == null) emptyList() else LICENSE.findAll(card).map { it.groupValues[1].trim() }.distinct().toList()

    fun licenseChanged(old: String?, new: String?): Boolean =
        old != null && new != null && licenses(old) != licenses(new)
}
