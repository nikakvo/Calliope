// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

import com.nikakvo.calliope.text.Espeak
import com.nikakvo.calliope.text.TinyFrontend
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A speaker with the correction (dB) that makes all of them equally loud. */
data class TinySpeaker(val name: String, val gainDb: Float)

/** Description of an installed TinyVoca voice (tiny.json in its directory). */
data class TinyModel(
    /** Text rules, see [TinyFrontend.of]. */
    val front: String,
    /** e.g. "es_ES" */
    val languageCode: String,
    val languageName: String,
    val speakers: List<TinySpeaker>,
) {
    fun toJson(): JSONObject = JSONObject().put("front", front).put("language", languageCode).put("name", languageName)
        .put("speakers", JSONArray(speakers.map { JSONObject().put("name", it.name).put("gain", it.gainDb.toString().toDouble()) }))

    companion object {
        const val FILE = "tiny.json"
        const val MODEL = "model.onnx"

        fun fromJson(o: JSONObject): TinyModel {
            val s = o.getJSONArray("speakers")
            return TinyModel(o.getString("front"), o.getString("language"), o.getString("name"), List(s.length()) { i ->
                s.getJSONObject(i).let { TinySpeaker(it.getString("name"), it.optDouble("gain", 0.0).toFloat()) }
            })
        }

        /** Loads the model once and frees it; throws if this Calliope cannot use it. */
        fun check(dir: File, m: TinyModel) {
            requireNotNull(TinyFrontend.of(m.front) { _, _ -> "" }) { "no text rules for ${m.front}" }
            TinyNative.nFree(create(dir, 2, emptyList(), emptyList()))
            PiperNative.nPurge()
        }

        internal fun create(dir: File, threads: Int, keys: List<String>, values: List<String>): Long =
            TinyNative.nCreate(File(dir, MODEL).path, threads, keys.toTypedArray(), values.toTypedArray())
    }
}

/** Text side of the TinyVoca voices, by [TinyModel.front]. Used only on the engine thread. */
class TinyText(espeakData: () -> File) {
    private val data by lazy(espeakData)
    private val espeak = Espeak { voice, text ->
        PiperNative.nIpa(data.path, voice, text, '_') ?: throw IllegalStateException("espeak-ng has no voice $voice")
    }
    private val fronts = HashMap<String, TinyFrontend>()

    fun of(front: String): TinyFrontend = fronts.getOrPut(front) { requireNotNull(TinyFrontend.of(front, espeak)) { "no text rules for $front" } }
}
