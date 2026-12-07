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
    private val cardsDir = File(dir, "cards").apply { mkdirs() }
    private val mutex = Mutex()

    private val _state = MutableStateFlow(CatalogState(checkedAt = core.settings.lastCheckAt))
    val state: StateFlow<CatalogState> = _state

    /** Installed voices that differ from the catalog (kind != NONE), by installed key. */
    val updates: StateFlow<Map<String, VoiceUpdate>> = combine(_state, core.storeVersion) { st, _ ->
        val c = st.catalog ?: return@combine emptyMap()
        withContext(Dispatchers.IO) { installedRefs().map { c.diff(it) }.filter { it.kind != UpdateKind.NONE }.associateBy { it.installedKey } }
    }.stateIn(core.scope, SharingStarted.Eagerly, emptyMap())

    init {
        core.scope.launch(Dispatchers.IO) { loadCache() }
    }

    private fun loadCache() {
        if (_state.value.catalog != null || !cacheJson.isFile || !cacheSha.isFile) return
        try {
            val c = Catalog(cacheSha.readText().trim(), CatalogParser.parse(cacheJson.readText()))
            _state.value = _state.value.copy(catalog = c)
        } catch (e: Exception) {
            Log.w(TAG, "catalog cache unreadable", e)
        }
    }

    fun installedRefs(): List<InstalledVoice> = core.store.list().mapNotNull { v ->
        val m = core.store.meta(v.key) ?: return@mapNotNull null
        InstalledVoice(m.key, m.catalogKey, m.modelBytes, m.modelMd5, m.configBytes, m.configMd5, m.cardMd5)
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
                val now = System.currentTimeMillis()
                core.settings.lastSeenSha = sha
                core.settings.lastCheckAt = now
                core.settings.lastCheckError = ""
                _state.value = CatalogState(c, refreshing = false, error = null, checkedAt = now)
                c
            } catch (e: Exception) {
                val msg = e.message ?: e.toString()
                core.settings.lastCheckError = msg
                _state.value = _state.value.copy(refreshing = false, error = msg)
                throw e
            }
        }
    }

    /** MODEL_CARD of a catalog voice at the catalog commit (cached by md5; a few hundred bytes). */
    suspend fun card(v: CatalogVoice, sha: String): String = withContext(Dispatchers.IO) {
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
        for (ref in installedRefs()) {
            val u = c.diff(ref)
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
