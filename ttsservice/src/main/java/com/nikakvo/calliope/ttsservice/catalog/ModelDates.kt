// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import org.json.JSONArray
import org.json.JSONObject

/** What the Voices tab says about the date of an installed model. */
enum class ModelDateKind {
    /** No date known (offline, API error, voice not in the catalog): nothing is shown. */
    NONE,
    /** "Model from <date>". */
    FROM,
    /** "Model from <date> - newer model <newer> available". */
    FROM_NEWER,
    /** Installed before dates were stored and differs from the catalog: "older than <newer>". */
    OLDER_THAN,
}

data class ModelDateInfo(val kind: ModelDateKind, val date: Long = 0, val newer: Long = 0)

/**
 * Last-commit dates of the voice models (the .onnx files) at the pinned repo commit,
 * from Hugging Face's paths-info API. Pure parsing and labelling (unit tested).
 */
object ModelDates {
    /** Body of POST api/models/<repo>/paths-info/<sha> for [paths]. */
    fun request(paths: List<String>): String =
        JSONObject().put("paths", JSONArray(paths)).put("expand", true).toString()

    /**
     * Parses a paths-info answer into voice key -> commit time (epoch ms). Paths that
     * are not in [keyByPath] or have no lastCommit.date are skipped (never guessed).
     */
    fun parse(json: String, keyByPath: Map<String, String>): Map<String, Long> {
        val out = HashMap<String, Long>()
        val a = JSONArray(json)
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val key = keyByPath[o.optString("path")] ?: continue
            val date = o.optJSONObject("lastCommit")?.optString("date").orEmpty()
            parseIso(date)?.let { out[key] = it }
        }
        return out
    }

    fun parseIso(s: String): Long? = try {
        if (s.isEmpty()) null else java.time.Instant.parse(s).toEpochMilli()
    } catch (e: Exception) {
        null
    }

    /**
     * Date line of an installed voice. [installedDate] was stored at install time (0 =
     * installed before dates existed or from a file); the catalog values belong to the
     * catalog entry of the voice (null = not in the catalog or no date known).
     */
    fun installed(installedDate: Long, installedMd5: String, catalogMd5: String?, catalogDate: Long?): ModelDateInfo {
        val same = catalogMd5 != null && catalogMd5.equals(installedMd5, true)
        if (installedDate > 0) {
            return if (catalogMd5 != null && !same && catalogDate != null && catalogDate > installedDate) {
                ModelDateInfo(ModelDateKind.FROM_NEWER, installedDate, catalogDate)
            } else ModelDateInfo(ModelDateKind.FROM, installedDate)
        }
        if (catalogDate == null || catalogMd5 == null) return ModelDateInfo(ModelDateKind.NONE)
        return if (same) ModelDateInfo(ModelDateKind.FROM, catalogDate)
        else ModelDateInfo(ModelDateKind.OLDER_THAN, newer = catalogDate)
    }

    /** Text for [info]; [fmt] formats a date in the system locale. Null = show nothing. */
    fun label(info: ModelDateInfo, fmt: (Long) -> String): String? = when (info.kind) {
        ModelDateKind.NONE -> null
        ModelDateKind.FROM -> "Model from ${fmt(info.date)}"
        ModelDateKind.FROM_NEWER -> "Model from ${fmt(info.date)} - newer model ${fmt(info.newer)} available"
        ModelDateKind.OLDER_THAN -> "Model older than ${fmt(info.newer)}"
    }
}
