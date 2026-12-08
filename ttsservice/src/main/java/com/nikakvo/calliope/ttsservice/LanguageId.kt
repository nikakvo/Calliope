// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import android.content.Context
import android.util.Log
import com.nikakvo.calliope.engine.LidNative
import com.nikakvo.calliope.text.Detection
import com.nikakvo.calliope.text.LanguageDetector
import java.io.File

/**
 * Language identification level 2: fastText lid.176.ftz (model CC BY-SA 3.0, bundled as an
 * asset and copied to app storage once, fastText code MIT). Loads on first use (~1 MB file,
 * under 10 MB RAM); unavailable -> null, then only levels 1 and 1.5 decide.
 */
class LanguageId(private val context: Context) : LanguageDetector {
    @Volatile private var handle = 0L
    @Volatile private var failed = false
    /** Load time in ms (-1 = not loaded). */
    @Volatile var loadMs = -1L
        private set

    @Synchronized
    fun ensureLoaded(): Boolean {
        if (handle != 0L) return true
        if (failed) return false
        val t0 = android.os.SystemClock.elapsedRealtime()
        try {
            val f = File(context.noBackupFilesDir, MODEL)
            // AssetInputStream.available() = the uncompressed length of the asset
            val size = context.assets.open(MODEL).use { it.available().toLong() }
            if (!f.exists() || f.length() != size) {
                val tmp = File(f.path + ".tmp")
                context.assets.open(MODEL).use { i -> tmp.outputStream().use { i.copyTo(it) } }
                tmp.renameTo(f)
            }
            handle = LidNative.nLoad(f.path)
        } catch (e: Exception) {
            Log.e(TAG, "cannot load $MODEL", e)
        } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "no fastText library", e)
        }
        if (handle == 0L) failed = true
        loadMs = android.os.SystemClock.elapsedRealtime() - t0
        Log.i(TAG, "$MODEL ${if (handle != 0L) "loaded" else "not loaded"} in $loadMs ms")
        return handle != 0L
    }

    override fun detect(text: String, candidates: List<String>): Detection? {
        if (candidates.isEmpty() || !ensureLoaded()) return null
        val raw = LidNative.nPredict(handle, text, candidates.toTypedArray())
        val sum = raw.sum()
        if (sum <= 0f) return null
        return Detection(candidates.indices.associate { candidates[it] to raw[it] / sum }, sum)
    }

    companion object {
        const val MODEL = "lid.176.ftz"
        private const val TAG = "CalliopeLangId"
    }
}
