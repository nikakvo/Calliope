// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelDatesTest {
    // Shape of a real paths-info answer (2026-12-08, trimmed)
    private val answer = """[
      {"type":"file","path":"bg/bg_BG/dimitar/medium/bg_BG-dimitar-medium.onnx","size":63221984,
       "lastCommit":{"id":"cf910fb59f1d79ab3b625a63993a108751c6c25d","title":"Retrain voices","date":"2026-11-09T16:22:09.000Z"}},
      {"type":"file","path":"en/en_US/lessac/medium/en_US-lessac-medium.onnx",
       "lastCommit":{"id":"2f8dbe0b","title":"Add v1.0 and v0.2 voices","date":"2023-06-26T20:26:17.000Z"}},
      {"type":"file","path":"xx/unknown.onnx","lastCommit":{"date":"2024-01-01T00:00:00.000Z"}},
      {"type":"file","path":"es/es_ES/x/medium/es_ES-x-medium.onnx"}
    ]"""
    private val byPath = mapOf(
        "bg/bg_BG/dimitar/medium/bg_BG-dimitar-medium.onnx" to "bg_BG-dimitar-medium",
        "en/en_US/lessac/medium/en_US-lessac-medium.onnx" to "en_US-lessac-medium",
        "es/es_ES/x/medium/es_ES-x-medium.onnx" to "es_ES-x-medium",
    )

    @Test fun parsesDatesPerVoice() {
        val d = ModelDates.parse(answer, byPath)
        assertEquals(2, d.size)
        assertEquals(java.time.Instant.parse("2026-11-09T16:22:09Z").toEpochMilli(), d["bg_BG-dimitar-medium"])
        assertEquals(java.time.Instant.parse("2023-06-26T20:26:17Z").toEpochMilli(), d["en_US-lessac-medium"])
        assertNull(d["es_ES-x-medium"])
    }

    @Test fun requestBody() {
        val r = org.json.JSONObject(ModelDates.request(listOf("a.onnx", "b.onnx")))
        assertTrue(r.getBoolean("expand"))
        assertEquals(2, r.getJSONArray("paths").length())
    }

    @Test fun badDateIsNotGuessed() {
        assertNull(ModelDates.parseIso(""))
        assertNull(ModelDates.parseIso("yesterday"))
    }

    @Test fun installedLabels() {
        val fmt: (Long) -> String = { "D$it" }
        // stored at install, catalog has the same model
        assertEquals("Model from D100", ModelDates.label(ModelDates.installed(100, "m1", "m1", 100), fmt))
        // stored at install, catalog has a newer model
        assertEquals("Model from D100 - newer model D200 available", ModelDates.label(ModelDates.installed(100, "m1", "m2", 200), fmt))
        // installed before dates existed: same md5 -> catalog date
        assertEquals("Model from D200", ModelDates.label(ModelDates.installed(0, "m2", "m2", 200), fmt))
        // installed before dates existed: other md5 -> older than the catalog date
        assertEquals("Model older than D200", ModelDates.label(ModelDates.installed(0, "m1", "m2", 200), fmt))
        // no date known (offline, API error, not in the catalog) -> nothing
        assertNull(ModelDates.label(ModelDates.installed(0, "m1", "m1", null), fmt))
        assertNull(ModelDates.label(ModelDates.installed(0, "m1", null, null), fmt))
        // stored date stays even when the catalog date is unknown
        assertEquals("Model from D100", ModelDates.label(ModelDates.installed(100, "m1", "m2", null), fmt))
    }
}
