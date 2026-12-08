// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Thermal state of the phone: status from the system listener, headroom on request. */
class ThermalMonitor(context: Context) {
    private val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager

    @Volatile var status: Int = pm.currentThermalStatus
        private set

    private var headroomAt = 0L
    private var headroomValue = Float.NaN

    init {
        pm.addThermalStatusListener(Executors.newSingleThreadExecutor()) { status = it }
    }

    /**
     * Thermal headroom now (1.0 = throttling starts), NaN when not available. The system
     * answers at most about once per second, so a value younger than that is reused.
     */
    @Synchronized
    fun headroom(): Float {
        if (Build.VERSION.SDK_INT < 30) return Float.NaN
        val now = SystemClock.elapsedRealtime()
        if (now - headroomAt >= 1100) {
            headroomValue = try { pm.getThermalHeadroom(0) } catch (e: Exception) { Float.NaN }
            headroomAt = now
        }
        return headroomValue
    }

    companion object {
        fun statusName(s: Int): String = when (s) {
            PowerManager.THERMAL_STATUS_NONE -> "none"
            PowerManager.THERMAL_STATUS_LIGHT -> "light"
            PowerManager.THERMAL_STATUS_MODERATE -> "moderate"
            PowerManager.THERMAL_STATUS_SEVERE -> "severe"
            PowerManager.THERMAL_STATUS_CRITICAL -> "critical"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "emergency"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "shutdown"
            else -> "unknown"
        }
    }
}

/** Measured speed of one voice on this phone (medians of the last uses). */
data class VoiceSpeed(val rtf: Double?, val rtfCount: Int, val firstChunkMs: Double?, val firstCount: Int) {
    /** Too slow for smooth reading on this phone (needs a few real measurements). */
    val slow: Boolean get() =
        (rtf != null && rtfCount >= MIN_COUNT && rtf > MAX_RTF) || (firstChunkMs != null && firstCount >= MIN_COUNT && firstChunkMs > MAX_FIRST_MS)

    companion object {
        const val MAX_RTF = 0.3
        const val MAX_FIRST_MS = 300.0
        const val MIN_COUNT = 3
    }
}

/**
 * RTF and first chunk (warm voice, phonemization included) of every installed voice
 * from real use: the TTS service, the Test tab and the benchmark. Keeps the last
 * [KEEP] values of each and shows their median.
 */
class VoiceSpeedStore(private val file: File) {
    private val rtf = HashMap<String, ArrayDeque<Double>>()
    private val first = HashMap<String, ArrayDeque<Double>>()
    private var loaded = false

    @Synchronized
    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        try {
            val o = JSONObject(file.readText())
            for (k in o.keys()) {
                val v = o.getJSONObject(k)
                rtf[k] = v.optJSONArray("rtf").toDeque()
                first[k] = v.optJSONArray("first").toDeque()
            }
        } catch (_: Exception) {}
    }

    private fun JSONArray?.toDeque(): ArrayDeque<Double> {
        val d = ArrayDeque<Double>()
        if (this != null) for (i in 0 until length()) d.addLast(getDouble(i))
        return d
    }

    @Synchronized
    fun record(key: String, rtfValue: Double?, firstChunkMs: Double?) {
        ensureLoaded()
        if (rtfValue != null && rtfValue.isFinite() && rtfValue > 0) rtf.getOrPut(key) { ArrayDeque() }.push(rtfValue)
        if (firstChunkMs != null && firstChunkMs.isFinite() && firstChunkMs > 0) first.getOrPut(key) { ArrayDeque() }.push(firstChunkMs)
        // A few KB, about once per sentence: written at once so a killed process loses nothing
        save()
    }

    private fun ArrayDeque<Double>.push(v: Double) {
        addLast(v)
        while (size > KEEP) removeFirst()
    }

    @Synchronized
    fun get(key: String): VoiceSpeed? {
        ensureLoaded()
        val r = rtf[key].orEmpty()
        val f = first[key].orEmpty()
        if (r.isEmpty() && f.isEmpty()) return null
        return VoiceSpeed(median(r), r.size, median(f), f.size)
    }

    @Synchronized
    fun save() {
        val o = JSONObject()
        for (k in rtf.keys + first.keys) {
            o.put(k, JSONObject().put("rtf", JSONArray(rtf[k].orEmpty().toList())).put("first", JSONArray(first[k].orEmpty().toList())))
        }
        try { file.writeText(o.toString()) } catch (_: Exception) {}
    }

    private fun median(v: Collection<Double>): Double? {
        if (v.isEmpty()) return null
        val s = v.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    companion object {
        const val KEEP = 20
    }
}
