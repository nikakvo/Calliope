// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

import android.content.Context
import com.nikakvo.calliope.text.Espeak
import com.nikakvo.calliope.text.PiperSounds
import com.nikakvo.calliope.text.TinyData
import com.nikakvo.calliope.text.TinyFrontend
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A speaker with the correction (dB) that makes all of them equally loud. [id]: its number in the model, which may have more speakers than the app offers. */
data class TinySpeaker(val name: String, val gainDb: Float, val id: Int)

/** Description of an installed TinyVoca or Canora voice (tiny.json in its directory). */
data class TinyModel(
    /** Text rules, see [TinyFrontend.of]. */
    val front: String,
    /** e.g. "es_ES" */
    val languageCode: String,
    val languageName: String,
    val speakers: List<TinySpeaker>,
    val sampleRate: Int = 24000,
) {
    /** A Canora voice: one style file for each speaker next to the model. */
    val canora: Boolean get() = isCanora(front)

    fun toJson(): JSONObject = JSONObject().put("front", front).put("language", languageCode).put("name", languageName).put("rate", sampleRate)
        .put("speakers", JSONArray(speakers.map { JSONObject().put("name", it.name).put("gain", it.gainDb.toString().toDouble()).put("id", it.id) }))

    companion object {
        const val FILE = "tiny.json"
        const val MODEL = "model.onnx"

        fun isCanora(front: String) = front.startsWith("canora-")

        /** Name on the phone of the style file of a speaker. */
        fun styleFile(speaker: Int) = "style-$speaker.bin"

        fun fromJson(o: JSONObject): TinyModel {
            val s = o.getJSONArray("speakers")
            return TinyModel(o.getString("front"), o.getString("language"), o.getString("name"), List(s.length()) { i ->
                s.getJSONObject(i).let { TinySpeaker(it.getString("name"), it.optDouble("gain", 0.0).toFloat(), it.optInt("id", i)) }
            }, o.optInt("rate", 24000))
        }

        /** Loads the model once and frees it; throws if this Calliope cannot use it. */
        fun check(dir: File, m: TinyModel) {
            require(m.front in TinyFrontend.IDS) { "no text rules for ${m.front}" }
            TinyNative.nFree(create(dir, m, 2, emptyList(), emptyList()))
            for (f in dir.listFiles().orEmpty()) if (f.name.endsWith(".onnx") && f.name != MODEL) TinyNative.nTextFree(TinyNative.nTextCreate(f.readBytes()))
            PiperNative.nPurge()
        }

        internal fun create(dir: File, m: TinyModel, threads: Int, keys: List<String>, values: List<String>): Long =
            TinyNative.nCreate(File(dir, MODEL).path, if (m.canora) Array(m.speakers.size) { File(dir, styleFile(it)).path } else emptyArray(), threads, keys.toTypedArray(), values.toTypedArray())
    }
}

/** Text side of the TinyVoca voices, by [TinyModel.front]. Used only on the engine thread. */
class TinyText(private val asset: (String) -> ByteArray, espeakData: () -> File) {
    private val data by lazy(espeakData)
    private val espeak = Espeak { voice, text ->
        PiperNative.nIpa(data.path, voice, text, '_') ?: throw IllegalStateException("espeak-ng has no voice $voice")
    }

    /** The small models the text rules of one voice ask for: from its folder, else from the app. */
    private inner class Files(val dir: File, private val front: String) : TinyData {
        private val models = HashMap<String, Long>()

        override fun asset(name: String) = this@TinyText.asset(name)

        override fun logits(model: String, ids: LongArray): FloatArray = TinyNative.nTextRun(
            models.getOrPut(model) {
                val f = File(dir, "$model.onnx")
                TinyNative.nTextCreate(if (f.isFile) f.readBytes() else asset("$front/$model.onnx"))
            },
            ids,
        )

        fun close() {
            models.values.forEach { TinyNative.nTextFree(it) }
            models.clear()
        }
    }

    private inner class Rules<T>(val rules: T, val files: Files)

    private val fronts = HashMap<File, Rules<TinyFrontend>>()
    private val piper = HashMap<File, Rules<PiperSounds>>()

    fun of(info: VoiceInfo): TinyFrontend = fronts.getOrPut(info.dir) {
        val front = info.tiny!!.front
        Files(info.dir, front).let { Rules(requireNotNull(TinyFrontend.of(front, espeak, it)) { "no text rules for $front" }, it) }
    }.rules

    /** The rules of a Piper voice that libpiper cannot read for; [own]: the espeak-ng data of libpiper. */
    fun piper(info: VoiceInfo, own: File): PiperSounds = piper.getOrPut(info.dir) {
        val e = Espeak { voice, text -> PiperNative.nIpa(own.path, voice, text, '\u0000') ?: throw IllegalStateException("espeak-ng has no voice $voice") }
        Files(info.dir, "piper").let { Rules(requireNotNull(PiperSounds.of(info.sounds, e, it)) { "no text rules for ${info.sounds}" }, it) }
    }.rules

    /** Frees the word lists and models of a voice. */
    fun drop(info: VoiceInfo) {
        fronts.remove(info.dir)?.files?.close()
        piper.remove(info.dir)?.files?.close()
    }

    companion object {
        /** With the word lists shipped in the app. */
        fun from(context: Context) = TinyText({ f -> context.assets.open("tiny/$f").use { it.readBytes() } }) { EspeakData.ensure152(context) }
    }
}
