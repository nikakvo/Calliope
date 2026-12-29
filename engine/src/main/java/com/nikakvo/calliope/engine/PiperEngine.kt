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
    /** Text rules of the TinyVoca voices. */
    private val tinyText: TinyText? = null,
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
        if (info.glas == null && info.tiny == null) addAlignmentOnce(info)
        val t0 = SystemClock.elapsedRealtime()
        val h = when {
            info.glas != null -> createGlas(info, info.glas, keys, values)
            info.tiny != null -> TinyModel.create(info.dir, info.tiny, config.threads, keys, values)
            else -> PiperNative.nCreate(
                info.modelPath.path, info.configFile.path, espeakData.path, config.threads,
                keys.toTypedArray(), values.toTypedArray(),
            )
        }
        val defaults = if (info.exactTempo) floatArrayOf(1f, 0f, 0f) else PiperNative.nDefaults(h)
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

    private fun free(v: LoadedVoice) = when {
        v.info.glas != null -> GlasNative.nFree(v.handle)
        v.info.tiny != null -> { TinyNative.nFree(v.handle); tinyText?.drop(v.info) }
        else -> { PiperNative.nFree(v.handle); if (v.info.sounds.isNotEmpty()) tinyText?.drop(v.info) else Unit }
    }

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
        val v = running ?: return
        when {
            v.info.glas != null -> GlasNative.nCancel(v.handle)
            v.info.tiny != null -> TinyNative.nCancel(v.handle)
            else -> PiperNative.nCancel(v.handle)
        }
    }

    override fun synthesize(text: String, voiceKey: String, options: SynthOptions): Flow<PcmChunk> = flow {
        val v = voices[voiceKey] ?: throw IllegalStateException("voice not loaded: $voiceKey")
        currentCoroutineContext().ensureActive()
        if (v.info.glas != null) { speakGlas(text, v, v.info.glas, options); return@flow }
        if (v.info.tiny != null) { speakTiny(text, v, v.info.tiny, options); return@flow }
        val length = v.defaults[0] * options.lengthFactor
        running = v
        try {
            val s0 = System.nanoTime()
            // A kind of voice libpiper does not know takes its input letter by letter: give it the sounds
            val said = if (v.info.sounds.isEmpty()) text else checkNotNull(tinyText) { "no text rules for $voiceKey" }.piper(v.info, espeakData).ipa(text)
            if (said.isBlank() && v.info.sounds.isNotEmpty()) return@flow
            val r = PiperNative.nStart(v.handle, said, options.speaker, length, -1f, -1f, options.streaming)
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
                    // The word timing comes with the first window of a part
                    val codes = { p: CharArray -> IntArray(p.size) { p[it].code } }
                    emit(chunk(a, v, (now - startNs) / 1e6, setup, if (first) codes(t.chars) else null, samples, ahead = if (first) ahead(parts.drop(i + 1).map { codes(it.chars) }) else null))
                    first = false
                    setup = 0.0
                    startNs = System.nanoTime()
                }
            }
        } finally {
            running = null
        }
    }

    private suspend fun FlowCollector<PcmChunk>.speakTiny(text: String, v: LoadedVoice, m: TinyModel, options: SynthOptions) {
        TinyNative.nReset(v.handle)
        running = v
        try {
            var startNs = System.nanoTime()
            val rules = checkNotNull(tinyText) { "no text rules for ${v.info.key}" }.of(v.info)
            val soundsOf = if (m.front == "ja" || m.front == "ko") rules::sounds else null
            val parts = rules.encode(text, if (options.endsSentence) '.' else ',')
            var setup = (System.nanoTime() - startNs) / 1e6
            val speaker = m.speakers[options.speaker]
            for ((i, t) in parts.withIndex()) {
                currentCoroutineContext().ensureActive()
                val samples = TinyNative.nSpeak(v.handle, t.ids, t.stress, speaker.id, 1f / options.lengthFactor, speaker.gainDb) ?: break
                val a = TinyNative.nAudio(v.handle)
                emit(chunk(a, v, (System.nanoTime() - startNs) / 1e6, setup, t.chars, samples, soundsOf, ahead(parts.drop(i + 1).map { it.chars })))
                setup = 0.0
                startNs = System.nanoTime()
            }
        } finally {
            running = null
        }
    }

    /** The symbols of the [parts] still to come, a space between them. */
    private fun ahead(parts: List<IntArray>): IntArray = parts.fold(IntArray(0)) { all, p -> all + ' '.code + p }

    /** Word timing ([chars] with the [samples] of each) comes twice per symbol, as Piper's id + pad. */
    private fun chunk(a: FloatArray, v: LoadedVoice, ms: Double, setup: Double, chars: IntArray?, samples: IntArray, soundsOf: ((String) -> Int)? = null, ahead: IntArray? = null) = PcmChunk(
        a, v.info.sampleRate, ms, PiperNative.nCurrentCpu(), setup,
        chars?.let { c -> IntArray(2 * c.size) { c[it / 2] } },
        chars?.let { IntArray(2 * samples.size) { if (it % 2 == 0) samples[it / 2] else 0 } },
        soundsOf,
        ahead?.let { c -> IntArray(2 * c.size) { c[it / 2] } },
    )

    companion object {
        /** Marker file in a voice directory: the encoder has the phoneme durations output. */
        const val ALIGN_MARKER = ".alignments"
    }
}
