// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.nikakvo.calliope.engine.EngineConfig
import com.nikakvo.calliope.engine.EspeakData
import com.nikakvo.calliope.engine.PiperEngine
import com.nikakvo.calliope.engine.VoiceInfo
import com.nikakvo.calliope.engine.VoiceStore
import com.nikakvo.calliope.text.Script
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.Locale

/**
 * Process-wide state shared by the TTS service and the app UI: the voice store,
 * the engine with all installed voices loaded (kept warm), and the settings.
 */
class CalliopeCore private constructor(private val app: Context) {
    val settings = CalliopeSettings(app)
    val store = VoiceStore(app.filesDir)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val metrics = MetricsLog(File(app.filesDir, "metrics"))

    /** Voice catalog and update checks (created on first use, never by the TTS service alone). */
    val catalog by lazy { com.nikakvo.calliope.ttsservice.catalog.CatalogRepository(app, this) }

    /** Voice downloads (the jobs run in this process). */
    val downloads by lazy { com.nikakvo.calliope.ttsservice.catalog.DownloadCenter(app, this) }

    private val lock = Mutex()
    @Volatile private var engineRef: PiperEngine? = null
    @Volatile private var readyRef = CompletableDeferred<PiperEngine>()

    private val _voices = MutableStateFlow<List<VoiceInfo>>(emptyList())
    val voices: StateFlow<List<VoiceInfo>> = _voices

    private val _loadTimes = MutableStateFlow<Map<String, Long>>(emptyMap())
    /** Measured load time per loaded voice (ms). */
    val loadTimes: StateFlow<Map<String, Long>> = _loadTimes

    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status

    init {
        scope.launch { reload() }
    }

    fun engineIfReady(): PiperEngine? = engineRef

    /** Waits until the engine and the installed voices are loaded. */
    suspend fun engine(): PiperEngine = readyRef.await()

    /** (Re)creates the engine with the current settings and preloads the warm voices. */
    suspend fun reload() = lock.withLock {
        val started = SystemClock.elapsedRealtime()
        val old = engineRef
        if (readyRef.isCompleted) readyRef = CompletableDeferred()
        engineRef = null
        old?.close()
        lastUse.clear()
        try {
            importDropIns()
            val espeak = EspeakData.ensure(app)
            val e = PiperEngine(
                espeak,
                EngineConfig(threads = settings.threads, sessionConfig = settings.parsedSessionConfig()),
            )
            val list = store.list()
            _voices.value = list
            _pending.value = store.pendingKeys().toSet()
            engineRef = e
            for (v in preloadList()) loadLocked(e, v)
            e.purge()
            readyRef.complete(e)
            publishStatus(e, SystemClock.elapsedRealtime() - started)
        } catch (ex: Exception) {
            Log.e(TAG, "engine start failed", ex)
            _status.value = EngineStatus(ready = false, error = ex.message ?: ex.toString())
            readyRef.completeExceptionally(ex)
        }
    }

    // ---- warm voices (LRU) -----------------------------------------------------

    private val lastUse = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * Preferred voices of the most used languages, up to the warm limit. Without
     * usage data: the phone's language and English.
     */
    fun preloadList(): List<VoiceInfo> {
        val families = installed().map { it.family }.distinct()
        val sys = Locale.getDefault().language
        val ordered = families.sortedWith(
            compareByDescending<String> { settings.familyUse(it) }
                .thenByDescending { it == sys }
                .thenByDescending { it == "en" }
                .thenBy { it },
        )
        // Only languages that were used, or the phone's language and English: never
        // preload a voice nobody asked for (each one costs 100+ MB of RAM)
        return ordered.filter { settings.familyUse(it) > 0 || it == sys || it == "en" }
            .mapNotNull { voiceForLanguage(it) }.take(settings.warmVoices)
    }

    private suspend fun loadLocked(e: PiperEngine, v: VoiceInfo) {
        if (e.isLoaded(v.id)) return
        try {
            e.load(v)
            lastUse[v.id] = SystemClock.elapsedRealtime()
        } catch (ex: Exception) {
            Log.e(TAG, "load ${v.key} failed", ex)
        }
    }

    /**
     * Makes sure [keys] are loaded (loading missing voices on demand) and
     * unloads the least recently used other voices past the warm limit.
     * Returns the measured on-demand load time in ms (0 if all were warm).
     */
    suspend fun acquire(keys: Collection<String>): Long {
        val e = engine()
        val now = SystemClock.elapsedRealtime()
        if (keys.all { e.isLoaded(it) }) {
            keys.forEach { lastUse[it] = now }
            return 0
        }
        return lock.withLock {
            val t0 = SystemClock.elapsedRealtime()
            for (k in keys) store.get(k)?.let { loadLocked(e, it) }
            keys.forEach { lastUse[it] = SystemClock.elapsedRealtime() }
            val limit = maxOf(settings.warmVoices, keys.size)
            val extra = e.loaded().keys.filter { it !in keys }
                .sortedBy { lastUse[it] ?: 0L }
            var count = e.loaded().size
            for (k in extra) {
                if (count <= limit) break
                e.unload(k)
                lastUse.remove(k)
                count--
            }
            publishStatus(e, null)
            SystemClock.elapsedRealtime() - t0
        }
    }

    private fun publishStatus(e: PiperEngine, loadMs: Long?) {
        _loadTimes.value = e.loaded().mapValues { it.value.loadMs }
        _status.value = EngineStatus(
            ready = true,
            loadMs = loadMs ?: _status.value.loadMs,
            loaded = e.loaded().size,
            warmLimit = settings.warmVoices,
        )
    }

    /** Voices pushed by root into files/import/ (pairs of .onnx + .onnx.json) are imported. */
    private fun importDropIns() {
        val dir = File(app.filesDir, "import")
        val models = dir.listFiles { f -> f.name.endsWith(".onnx") } ?: return
        for (m in models) {
            val cfg = File(m.path + ".json")
            if (!cfg.isFile) continue
            try {
                store.import(m.name.removeSuffix(".onnx"), m.inputStream(), cfg.inputStream())
                m.delete(); cfg.delete()
            } catch (ex: Exception) {
                Log.e(TAG, "drop-in import ${m.name} failed", ex)
            }
        }
    }

    suspend fun importVoice(key: String, model: java.io.InputStream, config: java.io.InputStream): VoiceInfo {
        val v = replaceVoice(key) { store.import(key, model, config) }
        return v
    }

    /** Re-reads the installed voices (after an install, update or delete) without reloading the engine. */
    fun refreshVoices() {
        _storeVersion.value++
        _voices.value = store.list()
        _pending.value = store.pendingKeys().toSet()
        engineRef?.let { publishStatus(it, null) }
    }

    private val _storeVersion = MutableStateFlow(0)
    /** Bumped on every change of installed files (a card refresh leaves the voice list equal). */
    val storeVersion: StateFlow<Int> = _storeVersion

    private val _pending = MutableStateFlow<Set<String>>(emptySet())
    /** Voices with a downloaded update that waits for the user's choice. */
    val pending: StateFlow<Set<String>> = _pending

    /**
     * Runs [block] (which replaces or removes the files of [key]) while the voice is
     * unloaded from the engine, so a running synthesis never sees half a voice.
     * A replaced voice loads again on demand at the next utterance.
     */
    suspend fun <T> replaceVoice(key: String, block: () -> T): T {
        val r = lock.withLock {
            engineRef?.let { e ->
                e.unload(key)
                e.unload("$key@new")
                lastUse.remove(key)
            }
            block()
        }
        refreshVoices()
        return r
    }

    suspend fun deleteVoice(key: String) {
        replaceVoice(key) {
            store.delete(key)
            settings.prefs.all.keys.filter { it.startsWith("voice_") && settings.prefs.getString(it, null) == key }
                .forEach { settings.prefs.edit().remove(it).apply() }
            settings.prefs.edit().remove("speaker_$key").apply()
        }
        downloads.forget(key)
    }

    /** "Keep new": the downloaded update replaces the installed version. */
    suspend fun keepPending(key: String) = replaceVoice(key) { store.keepPending(key) }.also { downloads.forget(key) }

    /** "Go back": the downloaded update is deleted, the installed version stays. */
    suspend fun dropPending(key: String) = replaceVoice(key) { store.dropPending(key) }.also { downloads.forget(key) }

    /**
     * Loads [v] (an installed voice or a waiting update) for a comparison and
     * returns it; [releasePreview] unloads waiting updates again.
     */
    suspend fun preparePreview(v: VoiceInfo): VoiceInfo {
        val e = engine()
        lock.withLock { loadLocked(e, v) }
        return v
    }

    suspend fun releasePreview() {
        val e = engineRef ?: return
        lock.withLock { e.loaded().keys.filter { it.endsWith("@new") }.forEach { e.unload(it) } }
    }

    fun engineConfigPurge(): Boolean = engineRef?.config?.purgeAfterSynthesis == true

    // ---- voice selection -------------------------------------------------

    fun installed(): List<VoiceInfo> = _voices.value

    /** Voice for a language, honouring the user's choice; null if none installed. */
    fun voiceForLanguage(family: String, country: String? = null): VoiceInfo? {
        val list = installed().filter { it.family.equals(family, true) }
        if (list.isEmpty()) return null
        settings.voiceFor(family)?.let { k -> list.firstOrNull { it.key == k }?.let { return it } }
        // No choice made: same country first, then the best quality
        val rank = mapOf("high" to 3, "medium" to 2, "low" to 1, "x_low" to 0)
        return list.sortedWith(
            compareByDescending<VoiceInfo> { !country.isNullOrEmpty() && it.locale.country.equals(country, true) }
                .thenByDescending { rank[it.quality] ?: 1 },
        ).first()
    }

    /** Voice for runs in [script] when the main voice uses another script. */
    fun voiceForScript(script: Script, main: VoiceInfo): VoiceInfo {
        if (scriptOf(main) == script) return main
        Scripts.preferredFamily[script]?.let { f -> voiceForLanguage(f)?.let { return it } }
        return installed().firstOrNull { scriptOf(it) == script } ?: main
    }

    fun scriptOf(v: VoiceInfo): Script = Scripts.of(Locale(v.family))

    /** Finds an installed voice by an ISO 639-2/3 or 639-1 language code. */
    fun familyForIso3(lang: String): String? {
        if (lang.isEmpty()) return null
        return installed().map { it.family }.distinct().firstOrNull { f ->
            f.equals(lang, true) || try { Locale(f).isO3Language.equals(lang, true) } catch (e: Exception) { false }
        }
    }

    companion object {
        private const val TAG = "Calliope"
        @Volatile private var instance: CalliopeCore? = null
        fun get(context: Context): CalliopeCore = instance ?: synchronized(this) {
            instance ?: CalliopeCore(context.applicationContext).also { instance = it }
        }
    }
}

data class EngineStatus(
    val ready: Boolean = false,
    val loadMs: Long = 0,
    val loaded: Int = 0,
    val warmLimit: Int = 0,
    val error: String? = null,
)
