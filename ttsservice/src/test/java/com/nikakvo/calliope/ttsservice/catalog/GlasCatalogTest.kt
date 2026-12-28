// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import com.nikakvo.calliope.engine.GlasKind
import com.nikakvo.calliope.engine.GlasModel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GlasCatalogTest {
    private val shipped = GlasCatalog.parseReleases(File("src/main/assets/glas/releases.json").readText())

    /** Real answers of the Hugging Face API at the shipped commits. */
    private fun info(s: GlasCatalog.Source) = javaClass.getResource("/${s.repo.substringAfter('/')}-info.json")!!.readText()

    private fun voice(k: GlasKind, r: Map<String, GlasRelease> = shipped) = GlasCatalog.voices(r).first { it.glas!!.kind == k }

    private fun installed(v: CatalogVoice, date: Long = v.glas!!.date) =
        InstalledVoice(v.key, v.key, v.totalBytes, v.glas!!.sig, 0, "", "", date)

    @Test fun shippedReleasesMatchTheRepos() {
        assertEquals(4, shipped.size)
        for (s in GlasCatalog.sources) {
            val a = GlasCatalog.parseInfo(s, info(s))
            val r = shipped.getValue(s.id)
            assertEquals(r, a.release!!.copy(date = r.date))
            assertTrue(r.date > 0)
        }
    }

    @Test fun releasesSurviveTheCache() = assertEquals(shipped, GlasCatalog.parseReleases(GlasCatalog.toJson(shipped)))

    @Test fun otherPackageSeriesIsNotTaken() {
        val s = GlasCatalog.spec(GlasKind.FAST)
        val same = GlasCatalog.parseInfo(s, info(s).replace("-0.2.0-", "-0.2.10-"))
        assertEquals("0.2.10", same.version)
        assertEquals("0.2.10", same.release!!.version)
        val other = GlasCatalog.parseInfo(s, info(s).replace("-0.2.0-", "-0.3.0-"))
        assertEquals("0.3.0", other.version)
        assertNull(other.release)
        // "0.20" is not "0.2"
        assertNull(GlasCatalog.parseInfo(s, info(s).replace("-0.2.0-", "-0.20.0-")).release)
    }

    @Test fun renamedFileIsNotTaken() {
        val s = GlasCatalog.spec(GlasKind.V3)
        assertNull(GlasCatalog.parseInfo(s, info(s).replace("decoder.mix.onnx", "decoder.q8.onnx")).release)
    }

    @Test fun diff() {
        val r = shipped.getValue("V3")
        val st = shipped.getValue("STRESS")
        val v = voice(GlasKind.V3)
        val c = Catalog("abc", listOf(v))
        assertEquals(UpdateKind.NONE, c.diff(installed(v)).kind)
        val next = voice(GlasKind.V3, shipped + ("V3" to r.copy(date = st.date + 1, files = r.files.map { if (it.name == "sound.onnx") it.copy(oid = "00") else it })))
        val u = Catalog("abc", listOf(next)).diff(installed(v))
        assertEquals(UpdateKind.MODEL, u.kind)
        assertEquals(5, u.files.size)
        // An older catalog entry is no update, a changed license is one
        assertEquals(UpdateKind.NONE, c.diff(installed(next)).kind)
        assertEquals(UpdateKind.MODEL, Catalog("abc", listOf(voice(GlasKind.V3, shipped + ("V3" to r.copy(date = st.date + 1, license = "X"))))).diff(installed(v)).kind)
        assertEquals(UpdateSkip.sig(v), UpdateSkip.sig(v.glas!!.sig, "", ""))
    }

    @Test fun newStressModelUpdatesEveryVoice() {
        val st = shipped.getValue("STRESS")
        val next = GlasCatalog.voices(shipped + ("STRESS" to st.copy(sha = "ff", date = st.date + 1, files = st.files.map { it.copy(oid = "00") })))
        for (v in GlasCatalog.voices(shipped)) assertEquals(UpdateKind.MODEL, Catalog("abc", next).diff(installed(v)).kind)
        val f = voice(GlasKind.V2).files.first { it.name == "stress.onnx" }
        assertEquals("monydochev/bgmstress2", f.repo)
        assertEquals(st.sha, f.sha)
        assertEquals("word stress 3.0", GlasCatalog.voices(shipped, mapOf("STRESS" to "3.0"))[0].glas!!.newer)
    }

    @Test fun collections() {
        val c = Catalog("abc", GlasCatalog.voices(shipped))
        assertEquals(3, c.languages(emptySet(), "", VoiceCollection.MONY_DOCHEV).single().voices.size)
        assertTrue(c.languages(emptySet(), "", VoiceCollection.PIPER).isEmpty())
        assertEquals(3, c.languages(emptySet(), "dochev").single().voices.size)
    }

    @Test fun taskKeepsRepoAndNames() {
        val v = voice(GlasKind.V2)
        val t = DownloadTask(v.key, v.key, v.sha, null, v.files, v.repo, v.glas)
        assertEquals(t, DownloadTask.fromJson(JSONObject(t.toJson().toString())))
        assertEquals(setOf("text.onnx", "prosody.onnx", "sound.onnx", "stress.onnx"), t.files.map { it.name }.toSet())
        // A task written by Calliope 1.0.0
        val old = JSONObject("""{"key":"a","catalogKey":"a","sha":"b","kind":"INSTALL","files":[{"path":"x/a.onnx","size":1,"md5":"c"}]}""")
        assertEquals(DownloadTask("a", "a", "b", null, listOf(CatalogFile("x/a.onnx", 1, "c"))), DownloadTask.fromJson(old))
    }

    @Test fun cardStatesLicenseAndCredits() {
        for (v in GlasCatalog.voices(shipped)) assertEquals(listOf(v.glas!!.license), ModelCard.licenses(GlasCatalog.card(v.glas!!)))
        assertTrue("Sebastian Bodza" in GlasCatalog.card(voice(GlasKind.FAST).glas!!))
    }

    @Test fun speakersOfBgmtts3() {
        val m = GlasModel.of(
            GlasKind.V3, "0.1.1",
            """{"decoder":["woman2","woman1","man1","man2","woman3","man3"],"text":{"man1":0,"man2":1,"man3":2,"woman1":3,"woman2":4,"woman3":5},
               "mean_hz":{"man1":92.0,"man2":104.7,"man3":145.6,"woman1":146.1,"woman2":162.5,"woman3":188.6}}""",
            "s",
        )
        assertEquals(listOf(3L, 0L, 4L, 1L, 5L, 2L), m.speakers.map { it.textId })
        assertEquals(listOf(1L, 2L, 0L, 3L, 4L, 5L), m.speakers.map { it.soundId })
        assertEquals(146.1f, m.speakers[0].meanHz)
        val back = GlasModel.fromJson(JSONObject(m.toJson().toString()))
        assertEquals("s", back.stressId)
        assertEquals("Woman 1", back.speakers[0].name)
    }
}
