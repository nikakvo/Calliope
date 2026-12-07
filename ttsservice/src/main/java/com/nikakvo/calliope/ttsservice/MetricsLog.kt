// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import org.json.JSONObject
import java.io.File

/** JSON-lines log of measured values per utterance (only when enabled in settings). */
class MetricsLog(private val dir: File) {
    private val file get() = File(dir, "utterances.jsonl")

    @Synchronized
    fun write(o: JSONObject) {
        dir.mkdirs()
        file.appendText(o.toString() + "\n")
    }

    @Synchronized
    fun clear() { file.delete() }
}
