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
import kotlinx.coroutines.flow.FlowCollector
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
class PiperEngine(
    private val espeakData: File, val config: EngineConfig,
    /** Text rules and the shared stress model of the Glas BG voices. */
    private val glasText: GlasText? = null,
) : SpeechEngine {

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
        if (info.glas == null) addAlignmentOnce(info)
        val t0 = SystemClock.elapsedRealtime()
        val h = if (info.glas != null) createGlas(info, info.glas, keys, values) else PiperNative.nCreate(
            info.modelPath.path, info.configFile.path, espeakData.path, config.threads,
            keys.toTypedArray(), values.toTypedArray(),
        )
        val defaults = if (info.glas != null) floatArrayOf(1f, 0f, 0f) else PiperNative.nDefaults(h)
        val lv = LoadedVoice(info, h, defaults, SystemClock.elapsedRealtime() - t0)
        voices[info.id] = lv
        if (config.purgeAfterSynthesis) PiperNative.nPurge()
        lv
    }

    private fun createGlas(info: VoiceInfo, m: GlasModel, keys: List<String>, values: List<String>): Long {
        val text = glasText ?: throw IllegalStateException("no text rules for ${info.key}")
        text.loadStress(File(info.dir, GlasModel.STRESS), m.stressId)
        return GlasModel.create(info.dir, m, config.threads, keys, values)
    }

    private fun free(v: LoadedVoice) = if (v.info.glas != null) GlasNative.nFree(v.handle) else PiperNative.nFree(v.handle)

    /**
     * Voices split before 0.3.1 have no phoneme durations output (needed for the word
     * highlight): add it once, before the voice is loaded. A marker file keeps it from
     * running again, also when the model has no usable duration tensor.
     */
    private fun addAlignmentOnce(info: VoiceInfo) {
        val marker = File(info.dir, ALIGN_MARKER)
        if (marker.exists() || !info.encoderFile.isFile) return
        val err = PiperNative.nAddAlignment(info.encoderFile.path)
        try { marker.writeText(err ?: "ok") } catch (_: Exception) {}
        if (err != null) android.util.Log.w("Calliope", "word timing not available for ${info.key}: $err")
    }

    suspend fun unload(key: String) = withContext(dispatcher) {
        voices.remove(key)?.let { free(it) }
        if (config.purgeAfterSynthesis) PiperNative.nPurge()
    }

    suspend fun close() {
        withContext(dispatcher) {
            voices.values.forEach { free(it) }
            voices.clear()
            glasText?.close()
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
        running?.let { if (it.info.glas != null) GlasNative.nCancel(it.handle) else PiperNative.nCancel(it.handle) }
    }

    override fun synthesize(text: String, voiceKey: String, options: SynthOptions): Flow<PcmChunk> = flow {
        val v = voices[voiceKey] ?: throw IllegalStateException("voice not loaded: $voiceKey")
        currentCoroutineContext().ensureActive()
        if (v.info.glas != null) { speakGlas(text, v, v.info.glas, options); return@flow }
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
                val al = PiperNative.nLastAlignments(v.handle)
                val ph = if (al != null) PiperNative.nLastPhonemes(v.handle) else null
                if (a.isNotEmpty() || al != null) {
                    emit(PcmChunk(a, v.info.sampleRate, (now - startNs) / 1e6, cpu, firstStart, ph, al))
                    firstStart = 0.0
                }
                startNs = System.nanoTime()
            }
        } finally {
            running = null
        }
    }.flowOn(dispatcher)

    private suspend fun FlowCollector<PcmChunk>.speakGlas(text: String, v: LoadedVoice, m: GlasModel, options: SynthOptions) {
        GlasNative.nReset(v.handle)
        running = v
        try {
            var startNs = System.nanoTime()
            val parts = glasText!!.tokens(text, m.kind.rules)
            var setup = (System.nanoTime() - startNs) / 1e6
            for ((i, t) in parts.withIndex()) {
                currentCoroutineContext().ensureActive()
                val samples = GlasNative.nStart(
                    v.handle, t.ids, t.word, t.syllable, t.wordSpace, options.speaker, 1f / options.lengthFactor, options.streaming && i == 0,
                ) ?: break
                var first = true
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val a = GlasNative.nNext(v.handle) ?: break
                    val now = System.nanoTime()
                    // Word timing: only for a text said in one part. Twice per symbol, as Piper's id + pad
                    val timed = first && parts.size == 1
                    emit(
                        PcmChunk(
                            a, v.info.sampleRate, (now - startNs) / 1e6, PiperNative.nCurrentCpu(), setup,
                            if (timed) IntArray(2 * t.chars.size) { t.chars[it / 2].code } else null,
                            if (timed) IntArray(2 * samples.size) { if (it % 2 == 0) samples[it / 2] else 0 } else null,
                        ),
                    )
                    first = false
                    setup = 0.0
                    startNs = System.nanoTime()
                }
            }
        } finally {
            running = null
        }
    }

    companion object {
        /** Marker file in a voice directory: the encoder has the phoneme durations output. */
        const val ALIGN_MARKER = ".alignments"
    }
}
