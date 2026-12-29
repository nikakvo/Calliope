// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

import com.nikakvo.calliope.text.PiperSounds
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** Facts about an installed voice, read from its .onnx.json and meta.json. */
data class VoiceInfo(
    val key: String,
    val dir: File,
    /** e.g. "bg_BG" */
    val languageCode: String,
    /** e.g. "bg" */
    val family: String,
    val languageName: String,
    val dataset: String,
    val quality: String,
    val sampleRate: Int,
    val numSpeakers: Int,
    val modelBytes: Long,
    val md5: String,
    /** Engine id: the key, or "<key>@new" for a downloaded update that waits for the user's choice. */
    val id: String = key,
    /** Speaker names by id from the config's speaker_id_map (empty for single-speaker voices). */
    val speakerNames: Map<Int, String> = emptyMap(),
    /** Set for Glas BG voices (own engine, no Piper config). */
    val glas: GlasModel? = null,
    /** Set for TinyVoca and Kitten voices (own engine, no Piper config). */
    val tiny: TinyModel? = null,
    /** Text rules of a Piper voice that libpiper does not have, see [PiperSounds.kind]; empty for most. */
    val sounds: String = "",
) {
    val locale: Locale
        get() {
            val parts = languageCode.split('_', '-')
            return if (parts.size >= 2) Locale(parts[0], parts[1]) else Locale(parts[0])
        }
    /** The first audio waits for the whole text: a long first sentence is cut (costs some intonation). */
    val cutLongStart get() = if (glas != null) glas.kind == GlasKind.FAST else tiny == null || tiny.kitten
    /** The voice speaks exactly as fast as asked; Piper's length_scale does not. */
    val exactTempo get() = glas != null || tiny != null
    /** Languages besides its own that the voice has the sounds for. */
    val alsoReads: Set<String> get() = if (glas != null && glas.kind != GlasKind.V2) setOf("en") else emptySet()
    val configFile get() = File(dir, "$key.onnx.json")
    /** Path libpiper gets; the split files sit next to it, the full model is not kept. */
    val modelPath get() = File(dir, "$key.onnx")
    val encoderFile get() = File(dir, "$key.encoder.onnx")
    val decoderFile get() = File(dir, "$key.decoder.onnx")

    companion object {
        fun ofGlas(key: String, dir: File, glas: GlasModel, modelBytes: Long, md5: String) = VoiceInfo(
            key = key, dir = dir, languageCode = "bg_BG", family = "bg", languageName = "Bulgarian",
            dataset = key.split('-').getOrElse(1) { key }, quality = key.split('-').getOrElse(2) { "" },
            sampleRate = 24000, numSpeakers = glas.speakers.size, modelBytes = modelBytes, md5 = md5,
            speakerNames = glas.speakers.withIndex().associate { (i, s) -> i to s.name }, glas = glas,
        )

        fun ofTiny(key: String, dir: File, tiny: TinyModel, modelBytes: Long, md5: String) = VoiceInfo(
            key = key, dir = dir, languageCode = tiny.languageCode, family = tiny.languageCode.substringBefore('_'), languageName = tiny.languageName,
            dataset = key.split('-').getOrElse(1) { key }, quality = key.split('-').getOrElse(2) { "" },
            sampleRate = tiny.sampleRate, numSpeakers = tiny.speakers.size, modelBytes = modelBytes, md5 = md5,
            speakerNames = tiny.speakers.withIndex().associate { (i, s) -> i to s.name }, tiny = tiny,
        )

        /** Parses a Piper voice config. Throws IllegalArgumentException if it is not one. */
        fun parseConfig(key: String, dir: File, json: String, modelBytes: Long, md5: String): VoiceInfo {
            val o = try { JSONObject(json) } catch (e: Exception) {
                throw IllegalArgumentException("not a voice config (invalid JSON)")
            }
            val audio = o.optJSONObject("audio") ?: throw IllegalArgumentException("voice config has no audio section")
            val rate = audio.optInt("sample_rate", 0)
            if (rate <= 0) throw IllegalArgumentException("voice config has no sample rate")
            if (o.optJSONObject("phoneme_id_map") == null) throw IllegalArgumentException("voice config has no phoneme map")
            val lang = o.optJSONObject("language")
            val espeak = o.optJSONObject("espeak")
            val code = lang?.optString("code")?.takeIf { it.isNotEmpty() }
                ?: key.substringBefore('-').takeIf { it.contains('_') }
                ?: espeak?.optString("voice")?.replace('-', '_')
                ?: throw IllegalArgumentException("voice config has no language")
            val speakers = HashMap<Int, String>()
            o.optJSONObject("speaker_id_map")?.let { m -> m.keys().forEach { n -> speakers[m.getInt(n)] = n } }
            val family = lang?.optString("family")?.takeIf { it.isNotEmpty() } ?: code.substringBefore('_')
            return VoiceInfo(
                key = key,
                dir = dir,
                languageCode = code,
                family = family,
                languageName = lang?.optString("name_english")?.takeIf { it.isNotEmpty() } ?: Locale(family).displayLanguage,
                dataset = o.optString("dataset").ifEmpty { key.split('-').getOrElse(1) { key } },
                quality = audio.optString("quality").ifEmpty { key.split('-').getOrElse(2) { "" } },
                sampleRate = rate,
                numSpeakers = o.optInt("num_speakers", 1),
                modelBytes = modelBytes,
                md5 = md5,
                speakerNames = speakers,
                sounds = PiperSounds.kind(o.optString("phoneme_type"), espeak?.optString("voice").orEmpty()),
            )
        }
    }
}
