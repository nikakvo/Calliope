// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import com.nikakvo.calliope.ttsservice.catalog.UpdateSkip
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.nikakvo.calliope.engine.EngineConfig
import com.nikakvo.calliope.engine.EspeakData
import com.nikakvo.calliope.engine.GlasText
import com.nikakvo.calliope.engine.PiperEngine
import com.nikakvo.calliope.engine.TinyText
import com.nikakvo.calliope.engine.VoiceInfo
import com.nikakvo.calliope.engine.VoiceStore
import com.nikakvo.calliope.text.Script
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
    internal fun openAsset(name: String) = app.assets.open(name)

    /** The user's pronunciation dictionary. */
    val dictionary = DictionaryStore(File(app.filesDir, "dictionary.json"))

    /**
     * Text of a piece -> what is spoken: normalization, then the user dictionary of its
     * language. Keeps the map to the original text (word highlight).
     */
    fun rewriter(): (com.nikakvo.calliope.text.MappedText, String) -> com.nikakvo.calliope.text.MappedText {
        val dict = dictionary.compiled
        return { text, family -> dict.apply(com.nikakvo.calliope.text.Normalizer.normalize(text, family), family) }
    }

    /** Thermal status (system listener) and headroom. */
    val thermal by lazy { ThermalMonitor(app) }

    /** Measured RTF and first chunk of every voice from real use. */
    val speeds = VoiceSpeedStore(File(app.filesDir, "voice_speed.json"))

    /** fastText language identification (loaded in the background at start). */
    val languageId = LanguageId(app)

    /** Piper's per-language test sentences (Test tab, voice Sample, system sample text). */
    val sentences = TestSentences(app)

    /** Voice catalog and update checks (created on first use, never by the TTS service alone). */
    val catalog by lazy { com.nikakvo.calliope.ttsservice.catalog.CatalogRepository(app, this) }

    /** Voice downloads (the jobs run in this process). */
    val downloads by lazy { com.nikakvo.calliope.ttsservice.catalog.DownloadCenter(app, this) }

    /** Newer Calliope releases on GitHub (created on first use). */
    val appUpdates by lazy { com.nikakvo.calliope.ttsservice.catalog.AppUpdates(app, this) }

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
                GlasText.from(app, espeak),
                TinyText.from(app),
            )
            val list = store.list()
            _voices.value = list
            _pending.value = store.pendingKeys().toSet()
            engineRef = e
            val kept = initKept(list)
            for (k in kept) list.firstOrNull { it.key == k }?.let { loadLocked(e, it) }
            e.purge()
            readyRef.complete(e)
            publishStatus(e, SystemClock.elapsedRealtime() - started)
        } catch (ex: Exception) {
            Log.e(TAG, "engine start failed", ex)
            _status.value = EngineStatus(ready = false, error = ex.message ?: ex.toString())
            readyRef.completeExceptionally(ex)
        }
    }

    // ---- warm voices: kept by the user, others on demand (LRU) ------------------

    private val lastUse = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val inUse = HashMap<String, Int>()
    private val pendingUnload = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val idleSignal = Channel<Unit>(Channel.CONFLATED)

    private val _kept = MutableStateFlow<List<String>>(emptyList())
    /** Voices the user keeps loaded (Load / Unload on the voice cards). */
    val kept: StateFlow<List<String>> = _kept

    private val _loadedIds = MutableStateFlow<Set<String>>(emptySet())
    /** Engine ids of the voices loaded now (live). */
    val loadedIds: StateFlow<Set<String>> = _loadedIds

    private val _loading = MutableStateFlow<Set<String>>(emptySet())
    /** Engine ids of the voices loading now (live). */
    val loading: StateFlow<Set<String>> = _loading

    init {
        // Unloads on-demand voices past the warm limit once they have been idle for IDLE_MS
        scope.launch {
            while (true) {
                val at = synchronized(inUse) {
                    engineRef?.let { e ->
                        VoiceCards.nextIdleCheck(e.loaded().keys, _kept.value.toSet(), inUse.keys.toSet(), lastUse, settings.warmVoices, IDLE_MS)
                    }
                }
                if (at == null) idleSignal.receive()
                else withTimeoutOrNull(maxOf(1L, at - SystemClock.elapsedRealtime() + 20)) { idleSignal.receive() }
                val e = engineRef ?: continue
                try { lock.withLock { evictLocked(e, emptySet()) } } catch (ex: Exception) { Log.w(TAG, "idle unload", ex) }
            }
        }
    }

    /**
     * Kept voices at engine start. The first start of a version with Load / Unload keeps
     * the voices that were preloaded automatically before, so nothing changes until the
     * user picks.
     */
    private fun initKept(list: List<VoiceInfo>): List<String> {
        val saved = settings.keptVoices
        val base = saved ?: preloadList().map { it.key }
        val k = VoiceCards.trimKept(base.filter { key -> list.any { it.key == key } }, settings.warmVoices)
        if (k != saved) settings.keptVoices = k
        _kept.value = k
        return k
    }

    private fun inUseKeys(): Set<String> = synchronized(inUse) { inUse.keys.toSet() }

    private fun markInUse(keys: Collection<String>, delta: Int) = synchronized(inUse) {
        for (k in keys) {
            val n = (inUse[k] ?: 0) + delta
            if (n <= 0) inUse.remove(k) else inUse[k] = n
        }
    }

    /** Unloads voices past the warm limit that may go now (see [VoiceCards.evictable]). */
    private suspend fun evictLocked(e: PiperEngine, protect: Set<String>) {
        val now = SystemClock.elapsedRealtime()
        val busy = inUseKeys()
        for (k in pendingUnload.toList()) {
            if (k in busy || k in protect) continue
            pendingUnload.remove(k)
            if (k !in _kept.value) { e.unload(k); lastUse.remove(k) }
        }
        val go = VoiceCards.evictable(e.loaded().keys, _kept.value.toSet(), protect, busy, lastUse, now, settings.warmVoices, IDLE_MS)
        for (k in go) { e.unload(k); lastUse.remove(k) }
        publishStatus(e, null)
        idleSignal.trySend(Unit)
    }

    /**
     * Load on a voice card: keep [key] loaded (now, at every service start, never
     * unloaded by the LRU). Returns a message when the warm limit is reached.
     */
    suspend fun keepVoice(key: String): String? {
        val cur = _kept.value
        if (key in cur) return null
        val limit = settings.warmVoices
        if (cur.size >= limit) return VoiceCards.limitMessage(limit)
        val v = installed().firstOrNull { it.key == key } ?: return "$key is not installed"
        val next = cur + key
        settings.keptVoices = next
        _kept.value = next
        pendingUnload.remove(key)
        val e = engine()
        lock.withLock {
            loadLocked(e, v)
            lastUse[key] = SystemClock.elapsedRealtime()
            evictLocked(e, setOf(key))
        }
        return null
    }

    /** Frees [key] now when it is not kept and not in use (the benchmark's own loads). */
    suspend fun unloadIfIdle(key: String) {
        val e = engineRef ?: return
        lock.withLock {
            if (key in _kept.value || key in inUseKeys()) return@withLock
            e.unload(key); lastUse.remove(key)
            publishStatus(e, null)
        }
    }

    /** Unload on a voice card: frees the voice now (after a running sentence) and stops keeping it. */
    suspend fun unkeepVoice(key: String) {
        val next = _kept.value - key
        settings.keptVoices = next
        _kept.value = next
        val e = engineRef ?: return
        lock.withLock {
            if (key in inUseKeys()) pendingUnload += key
            else { e.unload(key); lastUse.remove(key) }
            publishStatus(e, null)
        }
        idleSignal.trySend(Unit)
    }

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
        _loading.value = _loading.value + v.id
        try {
            e.load(v)
            lastUse[v.id] = SystemClock.elapsedRealtime()
        } catch (ex: Exception) {
            Log.e(TAG, "load ${v.key} failed", ex)
        } finally {
            _loading.value = _loading.value - v.id
            _loadedIds.value = e.loaded().keys.toSet()
        }
    }

    /**
     * Makes sure [keys] are loaded (loading missing voices on demand) and marks them
     * in use until [release]. Voices past the warm limit that are not kept are
     * unloaded once idle. Returns the measured on-demand load time in ms (0 if all were warm).
     */
    suspend fun acquire(keys: Collection<String>): Long {
        val e = engine()
        markInUse(keys, 1)
        try {
            val now = SystemClock.elapsedRealtime()
            if (keys.all { e.isLoaded(it) }) {
                keys.forEach { lastUse[it] = now }
                return 0
            }
            return lock.withLock {
                val t0 = SystemClock.elapsedRealtime()
                for (k in keys) (store.get(k) ?: store.pending(k.removeSuffix("@new"))?.takeIf { it.id == k })
                    ?.let { loadLocked(e, it) }
                keys.forEach { lastUse[it] = SystemClock.elapsedRealtime() }
                evictLocked(e, keys.toSet())
                SystemClock.elapsedRealtime() - t0
            }
        } catch (ex: Throwable) {
            markInUse(keys, -1)
            throw ex
        }
    }

    /** Ends the use of voices taken with [acquire]. */
    fun release(keys: Collection<String>) {
        markInUse(keys, -1)
        val now = SystemClock.elapsedRealtime()
        keys.forEach { if (lastUse.containsKey(it)) lastUse[it] = now }
        if (pendingUnload.isNotEmpty()) {
            engineRef?.let { e -> scope.launch { lock.withLock { evictLocked(e, emptySet()) } } }
        }
        idleSignal.trySend(Unit)
    }

    private fun publishStatus(e: PiperEngine, loadMs: Long?) {
        _loadTimes.value = e.loaded().mapValues { it.value.loadMs }
        _loadedIds.value = e.loaded().keys.toSet()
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
        // A kept voice that was replaced (update) is loaded again at once
        if (key in _kept.value) {
            scope.launch {
                val e = engineRef ?: return@launch
                installed().firstOrNull { it.key == key }?.let { v -> lock.withLock { loadLocked(e, v); publishStatus(e, null) } }
            }
        }
        return r
    }

    suspend fun deleteVoice(key: String) {
        replaceVoice(key) {
            store.delete(key)
            settings.prefs.all.keys.filter { it.startsWith("voice_") && settings.prefs.getString(it, null) == key }
                .forEach { settings.prefs.edit().remove(it).apply() }
            settings.prefs.edit().remove("speaker_$key").apply()
            settings.setSkippedUpdate(key, null)
            val k = _kept.value - key
            settings.keptVoices = k
            _kept.value = k
        }
        downloads.forget(key)
    }

    /** "Keep new": the downloaded update replaces the installed version. */
    suspend fun keepPending(key: String) = replaceVoice(key) {
        store.keepPending(key)
        settings.setSkippedUpdate(key, null)
    }.also { downloads.forget(key) }

    /**
     * "Keep old": the downloaded update is deleted, the installed version stays, and that catalog
     * version is remembered as skipped (not offered again; a newer version is).
     */
    suspend fun keepOld(key: String) = replaceVoice(key) {
        store.pendingMeta(key)?.let { settings.setSkippedUpdate(key, UpdateSkip.sig(it.modelMd5, it.configMd5, it.cardMd5)) }
        store.dropPending(key)
    }.also { downloads.forget(key) }

    /**
     * Loads [v] (an installed voice or a waiting update) for a comparison and
     * returns it; [releasePreview] unloads waiting updates again.
     */
    suspend fun preparePreview(v: VoiceInfo): VoiceInfo {
        val e = engine()
        lock.withLock { loadLocked(e, v); publishStatus(e, null) }
        return v
    }

    suspend fun releasePreview() {
        val e = engineRef ?: return
        lock.withLock {
            e.loaded().keys.filter { it.endsWith("@new") }.forEach { e.unload(it) }
            publishStatus(e, null)
        }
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

    /**
     * What language detection needs for an utterance with [main] as the main voice: the
     * installed languages, their scripts, the fallback language per script and the model.
     */
    fun languageContext(main: VoiceInfo, detect: Boolean = settings.detectLanguages): com.nikakvo.calliope.text.LanguageContext {
        val reads = if (settings.mainReadsEnglish) main.alsoReads else emptySet()
        val families = installed().map { it.family }.toSet() + reads
        return com.nikakvo.calliope.text.LanguageContext(
            main = main.family,
            installed = families + main.family,
            scriptOf = { scriptOfFamily(it) },
            preferredFor = { s ->
                Scripts.preferredFamily[s]?.takeIf { it in families } ?: families.sorted().firstOrNull { scriptOfFamily(it) == s }
            },
            detector = if (detect) languageId else null,
            detect = detect,
            minForeignWords = settings.minForeignWords,
            mainReads = reads,
        )
    }

    /** Voice for a piece of language [family] in an utterance read mainly by [main]. */
    fun voiceForPiece(family: String?, script: Script, main: VoiceInfo): VoiceInfo {
        if (family == null) return voiceForScript(script, main)
        if (family == main.family) return main
        return voiceForLanguage(family) ?: voiceForScript(script, main)
    }

    /** Voice for runs in [script] when the main voice uses another script. */
    fun voiceForScript(script: Script, main: VoiceInfo): VoiceInfo {
        if (scriptOf(main) == script) return main
        Scripts.preferredFamily[script]?.let { f -> voiceForLanguage(f)?.let { return it } }
        return installed().firstOrNull { scriptOf(it) == script } ?: main
    }

    fun scriptOf(v: VoiceInfo): Script = scriptOfFamily(v.family)

    // ICU script lookups are slow on the phone (they made text planning take milliseconds): cached
    private val scripts = java.util.concurrent.ConcurrentHashMap<String, Script>()

    fun scriptOfFamily(family: String): Script = scripts.getOrPut(family) { Scripts.of(Locale(family)) }

    /** Finds an installed voice by an ISO 639-2/3 or 639-1 language code. */
    fun familyForIso3(lang: String): String? {
        if (lang.isEmpty()) return null
        return installed().map { it.family }.distinct().firstOrNull { f ->
            f.equals(lang, true) || try { Locale(f).isO3Language.equals(lang, true) } catch (e: Exception) { false }
        }
    }

    // Last in the class: every property above is initialized before the engine starts
    init {
        scope.launch { reload() }
        scope.launch { if (settings.detectLanguages) languageId.ensureLoaded() }
    }

    companion object {
        private const val TAG = "Calliope"
        /** On-demand voices past the warm limit are unloaded after this idle time. */
        const val IDLE_MS = 30_000L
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
