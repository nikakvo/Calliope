// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import com.nikakvo.calliope.engine.TinyModel
import com.nikakvo.calliope.text.TinyFrontend
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TinyCatalogTest {
    private val voices = TinyCatalog.parse(File("src/main/assets/tiny/voices.json").readText())

    @Test fun shippedListIsComplete() {
        assertEquals(6, voices.map { it.key }.toSet().size)
        for (v in voices) {
            assertTrue(v.key, Regex("[a-z]{2}_[A-Z]{2}-tinyvoca-medium").matches(v.key))
            assertNotNull(TinyFrontend.of(v.tiny!!.model.front) { _, _ -> "" })
            assertTrue(Regex("[0-9a-f]{40}").matches(v.sha) && Regex("[0-9a-f]{64}").matches(v.files.single().oid))
            assertTrue(v.totalBytes > 20_000_000 && v.tiny!!.date > 0)
            assertEquals(v.numSpeakers, v.tiny!!.samples.size)
            assertEquals(v.numSpeakers, v.tiny!!.model.speakers.size)
            assertEquals(TinyModel.MODEL, v.files.single().name)
            assertEquals(listOf(v.tiny!!.license), ModelCard.licenses(TinyCatalog.card(v.tiny!!, v.repo)))
        }
    }

    @Test fun taskSurvivesTheProcess() {
        for (v in voices) {
            val t = DownloadTask(v.key, v.key, v.sha, null, v.files, v.repo, v.glas, v.tiny)
            assertEquals(t, DownloadTask.fromJson(JSONObject(t.toJson().toString())))
        }
    }

    @Test fun updateAndCollection() {
        val v = voices[0]
        val c = Catalog("abc", voices)
        val have = InstalledVoice(v.key, v.key, v.totalBytes, v.tiny!!.sig, 0, "", "", v.tiny!!.date)
        assertEquals(UpdateKind.NONE, c.diff(have).kind)
        val u = c.diff(have.copy(modelMd5 = "old", modelDate = 1))
        assertEquals(UpdateKind.MODEL, u.kind)
        assertEquals(v.files, u.files)
        assertEquals(6, c.languages(emptySet(), "", VoiceCollection.TINYVOCA).size)
    }
}
