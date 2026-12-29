// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import android.content.Context
import android.util.Log
import com.nikakvo.calliope.engine.VoiceStore
import com.nikakvo.calliope.ttsservice.CalliopeCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class CatalogState(
    val catalog: Catalog? = null,
    val refreshing: Boolean = false,
    /** Error of the last refresh, null if it worked. */
    val error: String? = null,
    /** When the repo was last checked (ms), 0 = never. */
    val checkedAt: Long = 0,
    /** Commit date of each voice's model at the catalog commit (key -> epoch ms); empty = unknown. */
    val modelDates: Map<String, Long> = emptyMap(),
)

/**
 * The voice catalog (voices.json of rhasspy/piper-voices), cached in
 * files/catalog/. A check first asks for the repo commit (a few KB) and fetches
 * voices.json only when the commit changed.
 */
class CatalogRepository(private val app: Context, private val core: CalliopeCore) {
    private val dir = File(app.filesDir, "catalog").apply { mkdirs() }
    private val cacheJson = File(dir, "voices.json")
    private val cacheSha = File(dir, "voices.sha")
    private val cacheDates = File(dir, "model-dates.json")
    private val cardsDir = File(dir, "cards").apply { mkdirs() }
    /**
     * Test switch (not in the UI): a voices.json placed here with root replaces the downloaded
     * list (the repo commit stays real), to test renamed and removed voices on a phone.
     */
    private val overrideJson = File(dir, "override-voices.json")
    /** Newest usable versions of the Glas BG voices, and the same test switch as [overrideJson] for them. */
    private val cacheGlas = File(dir, "glas.json")
    private val overrideGlas = File(dir, "override-glas.json")
    private val tinyVoices by lazy { TinyCatalog.parse(app.assets.open("tiny/voices.json").bufferedReader().use { it.readText() }) }
    private val mutex = Mutex()

    private val _state = MutableStateFlow(CatalogState(checkedAt = core.settings.lastCheckAt))
    val state: StateFlow<CatalogState> = _state

    /** Installed voices that differ from the catalog (kind != NONE), by installed key. */
    val updates: StateFlow<Map<String, VoiceUpdate>> = combine(_state, core.storeVersion) { st, _ ->
        val c = st.catalog ?: return@combine emptyMap()
        withContext(Dispatchers.IO) {
            installedRefs().map { markSkipped(c.diff(it)) }.filter { it.kind != UpdateKind.NONE }.associateBy { it.installedKey }
        }
    }.stateIn(core.scope, SharingStarted.Eagerly, emptyMap())

    init {
        core.scope.launch(Dispatchers.IO) { loadCache() }
    }

    private fun loadCache() {
        if (_state.value.catalog != null || !cacheJson.isFile || !cacheSha.isFile) return
        try {
            val json = if (overrideJson.isFile) overrideJson.readText().also { Log.w(TAG, "catalog override in use") } else cacheJson.readText()
            val c = Catalog(cacheSha.readText().trim(), CatalogParser.parse(json) + GlasCatalog.voices(glasReleases()) + tinyVoices)
            _state.value = _state.value.copy(catalog = c, modelDates = readDates(c.sha) + ownDates(c))
        } catch (e: Exception) {
            Log.w(TAG, "catalog cache unreadable", e)
        }
    }

    /** Marks an update the user declined with "Keep old" (same catalog version). */
    private fun markSkipped(u: VoiceUpdate): VoiceUpdate {
        if (u.kind == UpdateKind.NONE || u.kind == UpdateKind.REMOVED) return u
        val skipped = core.settings.skippedUpdate(u.installedKey) ?: return u
        val now = u.catalog?.let { UpdateSkip.sig(it) } ?: return u
        return if (now == skipped) u.copy(skipped = true) else u
    }

    fun installedRefs(): List<InstalledVoice> = core.store.list().mapNotNull { v ->
        val m = core.store.meta(v.key) ?: return@mapNotNull null
        InstalledVoice(m.key, m.catalogKey, m.modelBytes, m.modelMd5, m.configBytes, m.configMd5, m.cardMd5, m.modelDate)
    }

    /** The versions this app was made for, replaced by newer usable ones seen on Hugging Face. */
    private fun glasReleases(): Map<String, GlasRelease> {
        val out = HashMap(GlasCatalog.parseReleases(app.assets.open("glas/releases.json").bufferedReader().use { it.readText() }))
        for (f in listOf(cacheGlas, overrideGlas)) {
            if (!f.isFile) continue
            if (f == overrideGlas) Log.w(TAG, "Glas BG override in use")
            try {
                for ((k, r) in GlasCatalog.parseReleases(f.readText())) if (f == overrideGlas || r.date > (out[k]?.date ?: 0)) out[k] = r
            } catch (e: Exception) {
                Log.w(TAG, "${f.name} unreadable", e)
            }
        }
        return out
    }

    private fun ownDates(c: Catalog): Map<String, Long> = c.voices.mapNotNull { v -> v.own?.date?.takeIf { it > 0 }?.let { v.key to it } }.toMap()

    /** Asks the Glas BG repos for newer versions. A repo that does not answer keeps its last known one. */
    private fun refreshGlas(): List<CatalogVoice> {
        val known = HashMap(glasReleases())
        val newer = HashMap<String, String>()
        if (!overrideGlas.isFile) {
            for (s in GlasCatalog.sources) try {
                val a = GlasCatalog.parseInfo(s, HfClient.repoInfo(s.repo))
                val cur = known[s.id]
                val r = a.release
                if (r == null) {
                    if (cur == null || GlasCatalog.compareVersions(a.version, cur.version) > 0) newer[s.id] = a.version
                    Log.w(TAG, "${s.repo} ${a.version} at ${a.sha} does not fit this version of Calliope")
                } else if (r.sha != cur?.sha) {
                    val dates = HfClient.pathsInfo(r.sha, r.files.map { it.path }, s.repo)
                        .flatMap { ModelDates.parse(it, r.files.associate { f -> f.path to f.path }).values }
                    known[s.id] = r.copy(date = dates.maxOrNull() ?: throw IllegalStateException("no file dates"))
                    Log.i(TAG, "${s.repo} ${r.version} at ${r.sha}")
                }
            } catch (e: Exception) {
                Log.w(TAG, "${s.repo}: ${e.message}")
            }
            val tmp = File(dir, "glas.json.tmp")
            tmp.writeText(GlasCatalog.toJson(known))
            tmp.renameTo(cacheGlas)
        }
        return GlasCatalog.voices(known, newer)
    }

    /**
     * Checks the repo. Returns the catalog (cached one if the commit did not change).
     * Throws on network errors after recording them in the state.
     */
    suspend fun refresh(): Catalog = mutex.withLock {
        withContext(Dispatchers.IO) {
            loadCache()
            _state.value = _state.value.copy(refreshing = true)
            try {
                val sha = HfClient.repoSha()
                var c = _state.value.catalog
                if (c == null || c.sha != sha) {
                    val text = HfClient.text(sha, "voices.json")
                    val parsed = CatalogParser.parse(text)
                    if (parsed.isEmpty()) throw IllegalStateException("voices.json lists no voices")
                    val tmp = File(dir, "voices.json.tmp")
                    tmp.writeText(text)
                    if (!tmp.renameTo(cacheJson)) throw IllegalStateException("cannot save the catalog")
                    cacheSha.writeText(sha)
                    c = Catalog(sha, parsed)
                    Log.i(TAG, "catalog $sha: ${parsed.size} voices")
                }
                if (overrideJson.isFile) {
                    c = Catalog(sha, CatalogParser.parse(overrideJson.readText()))
                    Log.w(TAG, "catalog override in use: ${c.voices.size} voices")
                }
                c = Catalog(sha, c.voices.filter { it.own == null } + refreshGlas() + tinyVoices)
                // Model dates: fetched once per repo commit (and again only while unknown)
                var dates = readDates(sha)
                if (dates.isEmpty()) dates = fetchDates(c)
                val now = System.currentTimeMillis()
                core.settings.lastSeenSha = sha
                core.settings.lastCheckAt = now
                core.settings.lastCheckError = ""
                _state.value = CatalogState(c, refreshing = false, error = null, checkedAt = now, modelDates = dates + ownDates(c))
                c
            } catch (e: Exception) {
                val msg = e.message ?: e.toString()
                core.settings.lastCheckError = msg
                _state.value = _state.value.copy(refreshing = false, error = msg)
                throw e
            }
        }
    }

    private fun readDates(sha: String): Map<String, Long> = try {
        val o = org.json.JSONObject(cacheDates.readText())
        if (o.optString("sha") != sha) emptyMap() else {
            val d = o.getJSONObject("dates")
            d.keys().asSequence().associateWith { d.getLong(it) }
        }
    } catch (e: Exception) {
        emptyMap()
    }

    /** Asks Hugging Face for the model commit dates; empty on any error (no date is ever guessed). */
    private fun fetchDates(c: Catalog): Map<String, Long> = try {
        val byPath = c.voices.filter { it.own == null }.mapNotNull { v -> v.model?.let { it.path to v.key } }.toMap()
        val dates = HashMap<String, Long>()
        for (answer in HfClient.pathsInfo(c.sha, byPath.keys.toList())) dates += ModelDates.parse(answer, byPath)
        val o = org.json.JSONObject().put("sha", c.sha).put("dates", org.json.JSONObject(dates as Map<*, *>))
        val tmp = File(dir, "model-dates.json.tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(cacheDates)
        Log.i(TAG, "model dates ${c.sha}: ${dates.size} of ${byPath.size}")
        dates
    } catch (e: Exception) {
        Log.w(TAG, "model dates unavailable", e)
        emptyMap()
    }

    /**
     * Recorded sample (speaker 0) of an installed voice, stored with the voice; downloaded
     * from the voice's commit (or the catalog commit) when missing. Null if there is none.
     */
    suspend fun sampleMp3(key: String): File? = withContext(Dispatchers.IO) {
        val f = core.store.sampleFile(key)
        if (f.isFile && f.length() > 0) return@withContext f
        val meta = core.store.meta(key) ?: return@withContext null
        val c = _state.value.catalog ?: try { refresh() } catch (e: Exception) { return@withContext null }
        val cv = c.resolve(meta.catalogKey) ?: c.resolve(key) ?: return@withContext null
        if (cv.own != null) return@withContext null
        for (sha in listOf(meta.repoSha, c.sha).filter { it.isNotEmpty() }.distinct()) {
            try {
                val data = cv.sampleAsset(0)?.let { a -> core.openAsset(a).use { it.readBytes() } } ?: HfClient.bytes(sha, cv.samplePath(0))
                f.parentFile?.mkdirs()
                val tmp = File(f.path + ".tmp")
                tmp.writeBytes(data)
                if (tmp.renameTo(f)) return@withContext f
            } catch (e: Exception) {
                Log.w(TAG, "sample of $key at $sha", e)
            }
        }
        null
    }

    /** MODEL_CARD of a catalog voice at the catalog commit (cached by md5; a few hundred bytes). */
    suspend fun card(v: CatalogVoice, sha: String): String = withContext(Dispatchers.IO) {
        v.glas?.let { return@withContext GlasCatalog.card(it) }
        v.tiny?.let { return@withContext TinyCatalog.card(it, v.repo) }
        val f = v.card ?: throw IllegalStateException("this voice has no model card")
        val cached = File(cardsDir, "${v.key}-${f.md5}")
        if (cached.isFile) return@withContext cached.readText()
        val text = HfClient.text(sha, f.path)
        cached.writeText(text)
        text
    }

    /**
     * Background check (periodic job): refreshes the catalog, applies card-only
     * changes whose license did not change (a few hundred bytes each) and returns
     * the updates the user has to start (config, model, or a changed license).
     */
    suspend fun autoCheck(): List<VoiceUpdate> {
        val c = refresh()
        val result = ArrayList<VoiceUpdate>()
        // A downloaded update waiting for Keep new / Go back is not announced again
        val waiting = core.store.pendingKeys().toSet()
        for (ref in installedRefs()) {
            if (ref.key in waiting) continue
            val u = markSkipped(c.diff(ref))
            if (u.skipped) continue
            when (u.kind) {
                UpdateKind.NONE, UpdateKind.REMOVED -> {}
                UpdateKind.CARD -> {
                    val ok = try { applyCardOnly(u, c.sha) } catch (e: Exception) { Log.w(TAG, "card ${u.installedKey}", e); false }
                    if (!ok) result += u
                }
                else -> result += u
            }
        }
        core.refreshVoices()
        Log.i(TAG, "update check: ${result.size} update(s) for the user")
        return result
    }

    /** Refreshes MODEL_CARD in place; false if its license changed (the user decides then). */
    private suspend fun applyCardOnly(u: VoiceUpdate, sha: String): Boolean {
        val cv = u.catalog ?: return false
        val cf = cv.card ?: return false
        val text = withContext(Dispatchers.IO) { HfClient.text(sha, cf.path) }
        val tmp = File(dir, "card-${u.installedKey}.tmp").apply { writeText(text) }
        if (tmp.length() != cf.size || VoiceStore.md5Of(tmp) != cf.md5) {
            tmp.delete()
            throw IllegalStateException("MODEL_CARD of ${cv.key}: checksum mismatch")
        }
        val old = core.store.card(u.installedKey)
        if (ModelCard.licenseChanged(old, text)) { tmp.delete(); return false }
        withContext(Dispatchers.IO) { core.store.replaceCard(u.installedKey, tmp, sha) }
        return true
    }

    companion object {
        private const val TAG = "CalliopeCatalog"
    }
}
