// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import com.nikakvo.calliope.text.DictEntry
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

class DictionaryStoreTest {
    @Test fun putRemoveImportExport() {
        val dir = Files.createTempDirectory("dict").toFile()
        val s = DictionaryStore(java.io.File(dir, "dictionary.json"))
        s.put(DictEntry("bg", "Калиопа", "Калиопѐ"))
        s.put(DictEntry("bg", "калиопа", "Калиопѐъ"))
        assertEquals(1, s.entries.value.size)
        assertEquals("Калиопѐъ пее", s.compiled.apply("Калиопа пее", "bg"))
        val json = s.export()
        val t = DictionaryStore(java.io.File(dir, "other.json"))
        assertEquals(1, t.import(json))
        assertEquals(0, t.import(json))
        assertEquals(s.entries.value, t.entries.value)
        // Reload from disk
        assertEquals(1, DictionaryStore(java.io.File(dir, "dictionary.json")).entries.value.size)
        s.remove(DictEntry("bg", "КАЛИОПА", ""))
        assertEquals(0, s.entries.value.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOtherFiles() {
        DictionaryStore.parse("{\"entries\": []}")
    }
}
