// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogTest {
    private val json = javaClass.getResource("/voices-sample.json")!!.readText()
    private val catalog = Catalog("abc", CatalogParser.parse(json))

    private fun installed(v: CatalogVoice, key: String = v.key) = InstalledVoice(
        key = key, catalogKey = key,
        modelBytes = v.model!!.size, modelMd5 = v.model!!.md5,
        configBytes = v.config!!.size, configMd5 = v.config!!.md5,
        cardMd5 = v.card!!.md5,
    )

    @Test fun parsesRealEntries() {
        assertEquals(5, catalog.voices.size)
        val bg = catalog["bg_BG-dimitar-medium"]!!
        assertEquals("bg", bg.family)
        assertEquals("български", bg.nameNative)
        assertEquals("bg/bg_BG/dimitar/medium", bg.dir)
        assertEquals("bg/bg_BG/dimitar/medium/samples/speaker_0.mp3", bg.samplePath(0))
        assertEquals(63221984L, bg.model!!.size)
        assertEquals("390962e2e64fdba8c6c889a8bcbffee4", bg.model!!.md5)
        assertEquals(2, catalog["es_ES-sharvard-medium"]!!.numSpeakers)
        assertEquals(2, catalog["es_ES-sharvard-medium"]!!.speakers.size)
    }

    @Test fun groupsByLanguageInstalledFirst() {
        val langs = catalog.languages(setOf("en_US-lessac-high"))
        assertEquals(listOf("Bulgarian", "English", "German", "Spanish"), langs.map { it.nameEnglish })
        val en = langs.first { it.family == "en" }.voices
        assertEquals("en_US-lessac-high", en.first().key)
    }

    @Test fun searchMatchesNativeNameAndKey() {
        assertEquals(listOf("bg"), catalog.languages(emptySet(), "българ").map { it.family })
        assertEquals(listOf("en_US-amy-low"), catalog.languages(emptySet(), "amy").flatMap { it.voices }.map { it.key })
        assertTrue(catalog.languages(emptySet(), "zzzz").isEmpty())
    }

    @Test fun aliasesResolveRenamedVoices() {
        assertEquals("de_DE-thorsten-low", catalog.resolve("de-thorsten-low")!!.key)
        val v = catalog["de_DE-thorsten-low"]!!
        val d = catalog.diff(installed(v, "de-thorsten-low"))
        assertEquals(UpdateKind.NONE, d.kind)
        assertEquals("de_DE-thorsten-low", d.catalog!!.key)
    }

    @Test fun diffKinds() {
        val v = catalog["bg_BG-dimitar-medium"]!!
        val base = installed(v)
        assertEquals(UpdateKind.NONE, catalog.diff(base).kind)
        assertEquals(UpdateKind.CARD, catalog.diff(base.copy(cardMd5 = "")).kind)
        val cfg = catalog.diff(base.copy(configMd5 = "00"))
        assertEquals(UpdateKind.CONFIG, cfg.kind)
        assertEquals(listOf("bg_BG-dimitar-medium.onnx.json", "MODEL_CARD"), cfg.files.map { it.name })
        val model = catalog.diff(base.copy(modelBytes = 1))
        assertEquals(UpdateKind.MODEL, model.kind)
        assertEquals(3, model.files.size)
        val gone = catalog.diff(base.copy(key = "xx_XX-gone-low", catalogKey = "xx_XX-gone-low"))
        assertEquals(UpdateKind.REMOVED, gone.kind)
        assertNull(gone.catalog)
        assertTrue(gone.files.isEmpty())
    }

    @Test fun skippedVersionSignature() {
        val v = catalog["bg_BG-dimitar-medium"]!!
        val sig = UpdateSkip.sig(v)!!
        // The same version from the downloaded files (meta.json checksums) matches, case does not matter
        assertEquals(sig, UpdateSkip.sig(v.model!!.md5.uppercase(), v.config!!.md5, v.card?.md5))
        // Any changed file is a different (newer) version
        assertTrue(sig != UpdateSkip.sig("00", v.config!!.md5, v.card?.md5))
        assertTrue(sig != UpdateSkip.sig(v.model!!.md5, v.config!!.md5, "00"))
    }

    @Test fun licenseFromModelCard() {
        val a = "# Model card\n\n* License:  CC0\n"
        val b = "# Model card\n\n* License: CC BY 4.0\n"
        assertEquals(listOf("CC0"), ModelCard.licenses(a))
        assertTrue(ModelCard.licenseChanged(a, b))
        assertFalse(ModelCard.licenseChanged(a, a + "\nmore text"))
        assertFalse(ModelCard.licenseChanged(null, b))
    }
}
