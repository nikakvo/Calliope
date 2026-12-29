// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import com.nikakvo.calliope.engine.TinyModel
import com.nikakvo.calliope.text.TinyFrontend
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TinyCatalogTest {
    private val voices = TinyCatalog.parse(File("src/main/assets/tiny/voices.json").readText())

    @Test fun shippedListIsComplete() {
        assertEquals(voices.size, voices.map { it.key }.toSet().size)
        for (v in voices) {
            // The TinyVoca section holds only TinyVoca voices
            val piper = v.collection == VoiceCollection.PIPER
            assertEquals(piper, v.key == "he_IL-noa-medium")
            val kitten = v.collection == VoiceCollection.KITTEN
            assertEquals(v.key, kitten, Regex("[a-z]{2}_[A-Z]{2}-kitten-high").matches(v.key))
            // The speakers under the name the engine looks for, and samples that are part of the app
            if (kitten) {
                assertEquals(listOfNotNull(TinyModel.STYLES, "omograph.onnx".takeIf { v.family == "ru" }), v.files.drop(1).map { it.name })
                assertEquals(v.numSpeakers, v.tiny!!.model.speakers.map { it.id }.toSet().size)
                // Without its dictionary in our espeak-ng data a voice is silent
                assertTrue(v.key, v.family in File("../native/build-libpiper.sh").readText().substringAfter("ESPEAK152_DICTS=\"").substringBefore('"').split(' '))
                for (i in 0 until v.numSpeakers) assertTrue(File("src/main/assets/" + v.sampleAsset(i)).isFile)
            }
            assertTrue(v.key, piper || kitten || v.collection == VoiceCollection.TINYVOCA && Regex("[a-z]{2,3}_[A-Z]{2}-tinyvoca(_[a-z0-9]+)?-(medium|high)").matches(v.key))
            assertTrue(v.tiny!!.model.front in TinyFrontend.IDS)
            assertTrue(Regex("[0-9a-f]{40}").matches(v.sha) && v.files.all { Regex("[0-9a-f]{64}").matches(it.oid) })
            assertTrue(v.totalBytes > 12_000_000 && v.tiny!!.date > 0)
            assertEquals(v.numSpeakers, v.tiny!!.samples.size)
            assertEquals(v.numSpeakers, v.tiny!!.model.speakers.size)
            assertEquals(TinyModel.MODEL, v.files.first().name)
            assertEquals(listOf(v.tiny!!.license), ModelCard.licenses(TinyCatalog.card(v.tiny!!, v.repo)))
        }
    }

    @Test fun addresses() {
        assertEquals("https://raw.githubusercontent.com/a/b/12/x/y%20z.onnx", HfClient.fileUrl("12", "x/y z.onnx", "github:a/b"))
        assertEquals("https://huggingface.co/a/b/resolve/12/x.onnx", HfClient.fileUrl("12", "x.onnx", "a/b"))
        assertEquals("https://github.com/a/b", HfClient.repoUrl("github:a/b"))
    }

    @Test fun taskSurvivesTheProcess() {
        for (v in voices) {
            val t = DownloadTask(v.key, v.key, v.sha, null, v.files, v.repo, v.glas, v.tiny)
            assertEquals(t, DownloadTask.fromJson(JSONObject(t.toJson().toString())))
        }
    }

    @Test fun hiddenSpeakerKeepsTheNumbersOfTheModel() {
        val m = voices.first { it.key == "el_GR-tinyvoca-medium" }.tiny!!.model
        assertEquals(listOf("Woman" to 1), m.speakers.map { it.name to it.id })
        assertEquals(m, TinyModel.fromJson(JSONObject(m.toJson().toString())))
        // Installed by an older version: no numbers in the file
        val old = JSONObject("""{"front":"tr","language":"tr_TR","name":"Turkish","speakers":[{"name":"Man","gain":1},{"name":"Woman","gain":2}]}""")
        assertEquals(listOf(0, 1), TinyModel.fromJson(old).speakers.map { it.id })
    }

    @Test fun oneModelForManyLanguages() {
        val indic = voices.filter { it.tiny!!.model.front.startsWith("in-") }
        assertEquals(10, indic.size)
        assertEquals(1, indic.map { it.files.single().oid }.toSet().size)
        // Eight styles in a row for each language, none twice
        val ids = indic.map { v -> v.tiny!!.model.speakers.map { it.id } }
        for (i in ids) assertEquals(List(8) { i[0] + it }, i)
        assertEquals(80, ids.flatten().toSet().size)
        assertTrue(ids.all { it[0] % 8 == 0 })
        assertEquals("mni", indic.single { it.key == "mni_IN-tinyvoca-medium" }.family)
    }

    @Test fun updateAndCollection() {
        val v = voices[0]
        val c = Catalog("abc", voices)
        val have = InstalledVoice(v.key, v.key, v.totalBytes, v.tiny!!.sig, 0, "", "", v.tiny!!.date)
        assertEquals(UpdateKind.NONE, c.diff(have).kind)
        val u = c.diff(have.copy(modelMd5 = "old", modelDate = 1))
        assertEquals(UpdateKind.MODEL, u.kind)
        assertEquals(v.files, u.files)
        assertEquals(40, c.languages(emptySet(), "", VoiceCollection.TINYVOCA).size)
        assertEquals(8, c.languages(emptySet(), "", VoiceCollection.KITTEN).size)
        assertEquals("he_IL-noa-medium", c.languages(emptySet(), "", VoiceCollection.PIPER).single().voices.single().key)
    }
}
