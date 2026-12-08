// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

import android.os.Process
import android.os.SystemClock
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

data class EngineConfig(
    val threads: Int = 5,
    val pinBigCores: Boolean = true,
    /** Extra ONNX Runtime session config entries (measurements). */
    val sessionConfig: Map<String, String> = emptyMap(),
    /** Return freed heap to the system after each synthesis. */
    val purgeAfterSynthesis: Boolean = true,
)

class LoadedVoice(val info: VoiceInfo, val handle: Long, val defaults: FloatArray, val loadMs: Long)

/**
 * libpiper engine. All native calls run on one engine thread (pinned to the
 * big cores); ONNX Runtime adds its own intra-op threads, also pinned.
 */
class PiperEngine(private val espeakData: File, val config: EngineConfig) : SpeechEngine {

    private val thread = Executors.newSingleThreadExecutor { r ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            if (config.pinBigCores) PiperNative.nPinThread(CpuInfo.bigCores)
            r.run()
        }, "calliope-engine")
    }
    val dispatcher = thread.asCoroutineDispatcher()

    private val voices = ConcurrentHashMap<String, LoadedVoice>()

    fun loaded(): Map<String, LoadedVoice> = voices

    fun isLoaded(key: String) = voices.containsKey(key)

    suspend fun load(info: VoiceInfo): LoadedVoice = withContext(dispatcher) {
        voices[info.id]?.let { return@withContext it }
        val keys = ArrayList<String>()
        val values = ArrayList<String>()
        if (config.pinBigCores && config.threads > 1) {
            // ONNX Runtime numbers processors from 1; one entry per extra thread
            val big = CpuInfo.bigCores
            val range = "${big.first() + 1}-${big.last() + 1}"
            keys += "session.intra_op_thread_affinities"
            values += List(config.threads - 1) { range }.joinToString(";")
        }
        for ((k, v) in config.sessionConfig) { keys += k; values += v }
        val t0 = SystemClock.elapsedRealtime()
        val h = PiperNative.nCreate(
            info.modelPath.path, info.configFile.path, espeakData.path, config.threads,
            keys.toTypedArray(), values.toTypedArray(),
        )
        val lv = LoadedVoice(info, h, PiperNative.nDefaults(h), SystemClock.elapsedRealtime() - t0)
        voices[info.id] = lv
        if (config.purgeAfterSynthesis) PiperNative.nPurge()
        lv
    }

    suspend fun unload(key: String) = withContext(dispatcher) {
        voices.remove(key)?.let { PiperNative.nFree(it.handle) }
        if (config.purgeAfterSynthesis) PiperNative.nPurge()
    }

    suspend fun close() {
        withContext(dispatcher) {
            voices.values.forEach { PiperNative.nFree(it.handle) }
            voices.clear()
        }
        thread.shutdown()
    }

    /** Return freed heap pages to the system (runs on the engine thread). */
    suspend fun purge() = withContext(dispatcher) { PiperNative.nPurge() }

    @Volatile private var running: LoadedVoice? = null

    /**
     * Stops the synthesis that runs now (call from any thread, e.g. onStop).
     * The cancelled flow ends at once instead of after the current sentence.
     */
    fun cancelRunning() {
        running?.let { PiperNative.nCancel(it.handle) }
    }

    override fun synthesize(text: String, voiceKey: String, options: SynthOptions): Flow<PcmChunk> = flow {
        val v = voices[voiceKey] ?: throw IllegalStateException("voice not loaded: $voiceKey")
        currentCoroutineContext().ensureActive()
        val length = v.defaults[0] * options.lengthFactor
        running = v
        try {
            val s0 = System.nanoTime()
            val r = PiperNative.nStart(v.handle, text, options.speaker, length, -1f, -1f, options.streaming)
            if (r < 0) throw IllegalStateException("synthesis failed for voice $voiceKey")
            val startCost = System.nanoTime() - s0
            var startNs = System.nanoTime() - startCost
            var firstStart = startCost / 1e6
            while (true) {
                currentCoroutineContext().ensureActive()
                val a = PiperNative.nNext(v.handle) ?: break
                val now = System.nanoTime()
                val cpu = PiperNative.nCurrentCpu()
                if (a.isNotEmpty()) {
                    emit(PcmChunk(a, v.info.sampleRate, (now - startNs) / 1e6, cpu, firstStart))
                    firstStart = 0.0
                }
                startNs = System.nanoTime()
            }
        } finally {
            running = null
        }
    }.flowOn(dispatcher)
}
