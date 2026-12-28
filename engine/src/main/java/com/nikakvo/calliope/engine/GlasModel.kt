// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

import android.content.Context
import com.nikakvo.calliope.text.GlasData
import com.nikakvo.calliope.text.GlasFrontend
import com.nikakvo.calliope.text.GlasRules
import com.nikakvo.calliope.text.GlasSymbols
import com.nikakvo.calliope.text.StressModel
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Generations of the Glas BG voices; [id] is shared with glas_voice.h. */
enum class GlasKind(val id: Int, val rules: GlasRules) {
    V2(2, GlasRules.V2), V3(3, GlasRules.V3), FAST(4, GlasRules.V3)
}

class GlasSpeaker(val name: String, val textId: Long, val soundId: Long, val meanHz: Float, val gainDb: Float)

/** Description of an installed Glas BG voice (glas.json in its directory). */
class GlasModel(
    val kind: GlasKind, val packageVersion: String, val speakers: List<GlasSpeaker>,
    /** Checksum of the word stress model in the voice folder. */
    val stressId: String = "",
) {
    fun toJson(): JSONObject = JSONObject().put("kind", kind.name).put("package", packageVersion).put("stress", stressId).put(
        "speakers", JSONArray(speakers.map {
            JSONObject().put("name", it.name).put("text", it.textId).put("sound", it.soundId)
                .put("hz", it.meanHz.toDouble()).put("gain", it.gainDb.toDouble())
        }),
    )

    companion object {
        const val FILE = "glas.json"

        fun fromJson(o: JSONObject): GlasModel {
            val s = o.getJSONArray("speakers")
            return GlasModel(GlasKind.valueOf(o.getString("kind")), o.optString("package"), List(s.length()) { i ->
                val e = s.getJSONObject(i)
                GlasSpeaker(e.getString("name"), e.getLong("text"), e.getLong("sound"), e.optDouble("hz", 0.0).toFloat(), e.optDouble("gain", 0.0).toFloat())
            }, o.optString("stress"))
        }

        /** File names in the voice folder. */
        const val STRESS = "stress.onnx"
        const val VOICES = "voices.json"

        /** The author's speakers: his name for each, name in the app, loudness correction (dB). */
        private class Known(val id: String, val name: String, val gain: Float)

        private fun known(kind: GlasKind): List<Known> = when (kind) {
            GlasKind.V2 -> listOf(
                Known("woman", "Woman 1", 5.1f), Known("man", "Man 1", 2.5f), Known("woman2", "Woman 2", -0.1f),
                Known("man2", "Man 2", 2.0f), Known("woman3", "Woman 3", -0.2f),
            )
            GlasKind.V3 -> listOf(
                Known("woman1", "Woman 1", 4.1f), Known("man1", "Man 1", 2.0f), Known("woman2", "Woman 2", -1.3f),
                Known("man2", "Man 2", 2.1f), Known("woman3", "Woman 3", -0.6f), Known("man3", "Man 3", 0.2f),
            )
            GlasKind.FAST -> listOf("Woman 1", "Man 1", "Woman 2", "Man 2", "Woman 3", "Man 3").map { Known(it, it, 0f) }
        }

        fun speakerNames(kind: GlasKind): List<String> = known(kind).map { it.name }

        /** Speakers of a downloaded model; bgmtts3 keeps their numbers and mean pitch in [voicesJson]. */
        fun of(kind: GlasKind, version: String, voicesJson: String?, stressId: String): GlasModel {
            if (kind != GlasKind.V3) {
                return GlasModel(kind, version, known(kind).mapIndexed { i, k -> GlasSpeaker(k.name, i.toLong(), i.toLong(), 0f, k.gain) }, stressId)
            }
            val o = JSONObject(requireNotNull(voicesJson) { "voices.json is missing" })
            val sound = o.getJSONArray("decoder").let { a -> List(a.length()) { a.getString(it) } }
            return GlasModel(kind, version, known(kind).map { k ->
                val s = sound.indexOf(k.id)
                require(s >= 0) { "voices.json has no ${k.id}" }
                GlasSpeaker(k.name, o.getJSONObject("text").getLong(k.id), s.toLong(), o.getJSONObject("mean_hz").getDouble(k.id).toFloat(), k.gain)
            }, stressId)
        }

        /** Loads the models once and frees them; throws if this Calliope cannot use them. */
        fun check(dir: File, m: GlasModel) {
            GlasNative.nStressFree(GlasNative.nStressCreate(File(dir, STRESS).path))
            GlasNative.nFree(create(dir, m, 2, emptyList(), emptyList()))
            PiperNative.nPurge()
        }

        internal fun create(dir: File, m: GlasModel, threads: Int, keys: List<String>, values: List<String>): Long {
            val s = m.speakers
            return GlasNative.nCreate(
                m.kind.id, dir.path, threads, keys.toTypedArray(), values.toTypedArray(),
                LongArray(s.size) { s[it].textId }, LongArray(s.size) { s[it].soundId },
                FloatArray(s.size) { s[it].meanHz }, FloatArray(s.size) { s[it].gainDb },
            )
        }
    }
}

/**
 * Text side of the Glas BG voices: word lists, word stress model and symbols, shared by all of
 * them. Used only on the engine thread. [asset] reads a file of the glas assets.
 */
class GlasText(private val asset: (String) -> String, private val espeakData: File) {
    private val data = GlasData(asset)
    private val symbols by lazy { JSONArray(asset("symbols.json")).let { a -> GlasSymbols(List(a.length()) { a.getString(it) }) } }
    private val frontends = HashMap<GlasRules, GlasFrontend>()
    private var stressHandle = 0L

    private val stress = StressModel { i ->
        GlasNative.nStress(stressHandle, i.ids, i.tokenWord, i.words, i.letters, i.chars, i.vowels, i.vowelPos, i.vowelMask, i.capital)
    }

    private var stressId = ""

    /** Loads the stress model of a voice, unless the same one ([id]) is loaded already. */
    fun loadStress(model: File, id: String) {
        if (stressHandle != 0L && id == stressId) return
        val h = GlasNative.nStressCreate(model.path)
        close()
        stressHandle = h
        stressId = id
    }

    /** The sentences of [text] as model input; a very long one comes in parts, cut between words. */
    fun tokens(text: String, rules: GlasRules): List<GlasSymbols.Tokens> {
        val f = frontends.getOrPut(rules) { GlasFrontend(data, rules) { PiperNative.nIpa(espeakData.path, "en-us", it, '\u0000') } }
        var rest = f.ipa(text, stress)
        val out = ArrayList<GlasSymbols.Tokens>()
        while (rest.length > MAX_SYMBOLS) {
            val cut = rest.lastIndexOf(' ', MAX_SYMBOLS).takeIf { it > 0 } ?: MAX_SYMBOLS
            out += symbols.encode(rest.substring(0, cut))
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) out += symbols.encode(rest)
        return out.filter { t -> t.word.any { it >= 0 } }
    }

    fun close() {
        if (stressHandle != 0L) GlasNative.nStressFree(stressHandle)
        stressHandle = 0L
    }

    companion object {
        /** The models take 510 symbols. */
        private const val MAX_SYMBOLS = 400

        /** With the word lists shipped in the app. */
        fun from(context: Context, espeakData: File) =
            GlasText({ f -> context.assets.open("glas/$f").bufferedReader().use { it.readText() } }, espeakData)
    }
}
