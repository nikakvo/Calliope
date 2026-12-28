// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import android.content.Context
import android.util.Log
import com.nikakvo.calliope.engine.GlasModel
import com.nikakvo.calliope.engine.TinyModel
import com.nikakvo.calliope.engine.VoiceSource
import com.nikakvo.calliope.engine.VoiceStore
import com.nikakvo.calliope.ttsservice.CalliopeCore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

enum class DlPhase { QUEUED, WAITING_NETWORK, DOWNLOADING, VERIFYING, INSTALLING, DONE, FAILED }

/** Live state of one voice download (all values measured, none estimated). */
data class DownloadState(
    val key: String,
    val catalogKey: String,
    val phase: DlPhase,
    val bytesDone: Long,
    val bytesTotal: Long,
    val error: String? = null,
    /** What the finished download did, e.g. "installed" or "update ready to compare". */
    val result: String? = null,
    val isUpdate: Boolean = false,
) {
    val active: Boolean get() = phase != DlPhase.DONE && phase != DlPhase.FAILED
}

/** A queued download, stored in files/downloads/<key>/task.json so it survives the process. */
data class DownloadTask(
    val key: String,
    val catalogKey: String,
    val sha: String,
    val kind: UpdateKind?,
    val files: List<CatalogFile>,
    val repo: String = HfClient.REPO,
    val glas: GlasEntry? = null,
    val tiny: TinyEntry? = null,
) {
    val isUpdate get() = kind != null
    val total get() = files.sumOf { it.size }

    fun toJson(): JSONObject = JSONObject().put("key", key).put("catalogKey", catalogKey).put("sha", sha)
        .put("kind", kind?.name ?: "INSTALL")
        .put("files", JSONArray().apply { files.forEach { put(JSONObject().put("path", it.path).put("size", it.size).put("md5", it.md5).put("oid", it.oid).put("saveAs", it.saveAs).put("repo", it.repo).put("sha", it.sha)) } })
        .put("repo", repo).put("glas", glas?.toJson()).put("tiny", tiny?.toJson())

    companion object {
        fun fromJson(o: JSONObject): DownloadTask {
            val a = o.getJSONArray("files")
            return DownloadTask(
                key = o.getString("key"),
                catalogKey = o.getString("catalogKey"),
                sha = o.getString("sha"),
                kind = o.optString("kind").let { k -> if (k == "INSTALL") null else UpdateKind.valueOf(k) },
                files = List(a.length()) { i -> a.getJSONObject(i).let { CatalogFile(it.getString("path"), it.getLong("size"), it.getString("md5"), it.optString("oid"), it.optString("saveAs"), it.optString("repo"), it.optString("sha")) } },
                repo = o.optString("repo").ifEmpty { HfClient.REPO },
                glas = o.optJSONObject("glas")?.let { GlasEntry.fromJson(it) },
                tiny = o.optJSONObject("tiny")?.let { TinyEntry.fromJson(it) },
            )
        }
    }
}

sealed class RunResult {
    object Done : RunResult()
    /** Try again later (network gone, server busy); parts are kept for resuming. */
    data class Retry(val reason: String) : RunResult()
    data class Failed(val reason: String) : RunResult()
}

/**
 * Voice downloads. [enqueue] stores the task and schedules a job (user-initiated
 * data transfer job on Android 14+, WorkManager with a foreground notification
 * below). The job calls [run], which resumes from the part files, verifies size
 * and md5 (sha256 of the LFS object as a fallback) and installs the voice.
 */
class DownloadCenter(private val app: Context, private val core: CalliopeCore) {
    private val root = File(app.filesDir, "downloads").apply { mkdirs() }
    private val _states = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val states: StateFlow<Map<String, DownloadState>> = _states
    private val cancelled = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    init {
        // Tasks left from an earlier process: show them as queued (their jobs are still scheduled)
        for (d in root.listFiles() ?: emptyArray()) {
            val t = readTask(d.name) ?: continue
            val have = t.files.sumOf { f -> partOrDone(t.key, f).let { if (it.isFile) minOf(it.length(), f.size) else 0L } }
            setState(DownloadState(t.key, t.catalogKey, DlPhase.QUEUED, have, t.total, isUpdate = t.isUpdate))
        }
    }

    private fun taskDir(key: String) = File(root, key)
    private fun partOrDone(key: String, f: CatalogFile): File =
        File(taskDir(key), f.name).takeIf { it.isFile } ?: File(taskDir(key), f.name + ".part")

    fun readTask(key: String): DownloadTask? = try {
        File(taskDir(key), "task.json").takeIf { it.isFile }?.let { DownloadTask.fromJson(JSONObject(it.readText())) }
    } catch (e: Exception) {
        null
    }

    private fun setState(s: DownloadState) = _states.update { it + (s.key to s) }

    /** Installs a catalog voice (as [installKey], default its catalog key). */
    fun enqueueInstall(v: CatalogVoice, sha: String, installKey: String = v.key) =
        enqueue(DownloadTask(installKey, v.key, v.sha.ifEmpty { sha }, null, if (v.own != null) v.files else listOfNotNull(v.model, v.config, v.card), v.repo, v.glas, v.tiny))

    fun enqueueUpdate(u: VoiceUpdate, sha: String) {
        val c = u.catalog ?: return
        enqueue(DownloadTask(u.installedKey, c.key, c.sha.ifEmpty { sha }, u.kind, u.files, c.repo, c.glas, c.tiny))
    }

    private fun enqueue(t: DownloadTask) {
        val dir = taskDir(t.key)
        val old = readTask(t.key)
        // Part files belong to one commit; a task for another commit or other files starts clean
        if (old != null && (old.sha != t.sha || old.files != t.files)) dir.deleteRecursively()
        dir.mkdirs()
        File(dir, "task.json").writeText(t.toJson().toString())
        cancelled.remove(t.key)
        setState(DownloadState(t.key, t.catalogKey, DlPhase.QUEUED, 0, t.total, isUpdate = t.isUpdate))
        DownloadScheduler.schedule(app, t, core.settings.wifiOnly)
        Log.i(TAG, "queued ${t.key} (${t.kind ?: "install"}, ${t.total} bytes, sha ${t.sha.take(8)})")
    }

    /** Re-schedules all queued downloads (after the "Wi-Fi only" setting changed). */
    fun rescheduleAll() {
        for (d in root.listFiles() ?: emptyArray()) {
            val t = readTask(d.name) ?: continue
            if (_states.value[t.key]?.phase == DlPhase.FAILED) continue
            DownloadScheduler.schedule(app, t, core.settings.wifiOnly)
        }
    }

    /** Starts a failed download again (keeps the bytes already downloaded). */
    fun retry(key: String) {
        val t = readTask(key) ?: return
        core.settings.prefs.edit().remove("dl_attempts_$key").apply()
        setState(DownloadState(t.key, t.catalogKey, DlPhase.QUEUED, doneBytes(t), t.total, isUpdate = t.isUpdate))
        DownloadScheduler.schedule(app, t, core.settings.wifiOnly)
    }

    fun cancel(key: String) {
        cancelled += key
        DownloadScheduler.cancel(app, key)
        taskDir(key).deleteRecursively()
        _states.update { it - key }
        Notifications.cancelProgress(app, key)
    }

    /** Clears the finished/failed state of [key] from the UI. */
    fun forget(key: String) {
        if (_states.value[key]?.active == true) return
        _states.update { it - key }
    }

    fun isCancelled(key: String) = key in cancelled

    /**
     * Runs the task of [key] (called by the job). [stopped] becomes true when the
     * system stops the job (e.g. Wi-Fi lost); [progress] gets done/total bytes.
     */
    fun run(key: String, stopped: () -> Boolean, progress: (DownloadState) -> Unit): RunResult {
        val t = readTask(key) ?: return RunResult.Failed("no download queued for $key")
        val isStopped = { stopped() || isCancelled(key) }
        fun publish(phase: DlPhase, done: Long, error: String? = null, result: String? = null) {
            val s = DownloadState(t.key, t.catalogKey, phase, done, t.total, error, result, t.isUpdate)
            setState(s)
            progress(s)
        }
        if (!Net.downloadAllowed(app, core.settings.wifiOnly)) {
            val why = if (Net.state(app) == NetState.NONE) "no network" else "Wi-Fi only: waiting for Wi-Fi"
            Log.i(TAG, "$key: $why (not downloading)")
            publish(DlPhase.WAITING_NETWORK, doneBytes(t), why)
            return RunResult.Retry(why)
        }
        val dir = taskDir(key).apply { mkdirs() }
        try {
            var before = 0L
            for (f in t.files) {
                val done = File(dir, f.name)
                if (done.isFile && done.length() == f.size) { before += f.size; continue }
                val part = File(dir, f.name + ".part")
                // A file that an installed voice has already is copied, not downloaded
                if (f.oid.isNotEmpty() && !part.isFile) core.store.findFile(f.oid)?.copyTo(part)
                publish(DlPhase.DOWNLOADING, before + (if (part.isFile) part.length() else 0))
                HfClient.download(f.repo.ifEmpty { t.repo }, f.sha.ifEmpty { t.sha }, f.path, part, f.size, isStopped) { have -> publish(DlPhase.DOWNLOADING, before + have) }
                publish(DlPhase.VERIFYING, before + f.size)
                verify(t, f, part)
                if (!part.renameTo(done)) throw IOException("cannot store ${f.name}")
                before += f.size
            }
            if (isStopped()) return RunResult.Retry("stopped")
            publish(DlPhase.INSTALLING, t.total)
            val result = install(t, dir)
            dir.deleteRecursively()
            publish(DlPhase.DONE, t.total, result = result)
            Log.i(TAG, "$key: $result")
            return RunResult.Done
        } catch (e: CancelledDownload) {
            if (isCancelled(key)) return RunResult.Failed("cancelled")
            publish(DlPhase.WAITING_NETWORK, doneBytes(t), "paused, resumes when the network is back")
            return RunResult.Retry("stopped by the system")
        } catch (e: PermanentDownloadError) {
            Log.e(TAG, "$key failed", e)
            publish(DlPhase.FAILED, doneBytes(t), e.message)
            return RunResult.Failed(e.message ?: "download failed")
        } catch (e: IOException) {
            Log.w(TAG, "$key: network error, will resume: ${e.message}")
            publish(DlPhase.WAITING_NETWORK, doneBytes(t), "network error: ${e.message}; resumes automatically")
            return RunResult.Retry(e.message ?: "network error")
        } catch (e: Exception) {
            // The downloaded files are verified: keep them, so Retry installs again without
            // downloading (Discard deletes them)
            Log.e(TAG, "$key install failed", e)
            publish(DlPhase.FAILED, doneBytes(t), "install failed: ${e.message ?: e}")
            return RunResult.Failed(e.message ?: e.toString())
        }
    }

    /** Marks a task as failed after the job gave up (too many retries). */
    fun giveUp(key: String, reason: String) {
        val t = readTask(key) ?: return
        setState(DownloadState(t.key, t.catalogKey, DlPhase.FAILED, doneBytes(t), t.total, reason, isUpdate = t.isUpdate))
    }

    private fun doneBytes(t: DownloadTask): Long = t.files.sumOf { f ->
        partOrDone(t.key, f).let { if (it.isFile) minOf(it.length(), f.size) else 0L }
    }

    private fun verify(t: DownloadTask, f: CatalogFile, part: File) {
        if (part.length() != f.size) throw IOException("${f.name}: size ${part.length()}, expected ${f.size}")
        if (f.oid.isNotEmpty()) {
            val oid = if (f.oid.length == 64) VoiceStore.sha256Of(part) else VoiceStore.gitBlobId(part)
            if (oid == f.oid) return
            part.delete()
            throw PermanentDownloadError("${f.name}: checksum mismatch ($oid, expected ${f.oid})")
        }
        val md5 = VoiceStore.md5Of(part)
        if (md5.equals(f.md5, true)) return
        // voices.json can lag behind a re-upload: check the LFS sha256 of the pinned commit
        val lfs = try { HfClient.lfsSha256(t.sha, f.path) } catch (e: IOException) { throw e }
        if (lfs != null && VoiceStore.sha256Of(part) == lfs) {
            Log.w(TAG, "${f.name}: md5 $md5 differs from voices.json, sha256 matches the LFS object")
            return
        }
        part.delete()
        throw PermanentDownloadError("${f.name}: checksum mismatch (md5 $md5, expected ${f.md5})")
    }

    /** Installs the downloaded files; returns a short description of what happened. */
    private suspend fun installImpl(t: DownloadTask, dir: File): String {
        (t.glas ?: t.tiny)?.let { return installOwn(t, it, dir) }
        fun file(suffix: String) = t.files.firstOrNull { it.name.endsWith(suffix) }?.let { File(dir, it.name) }
        val model = t.files.firstOrNull { it.path.endsWith(".onnx") }?.let { File(dir, it.name) }
        val modelMd5 = t.files.firstOrNull { it.path.endsWith(".onnx") }?.md5
        // Date of this exact model: the catalog date, if the catalog lists the same model
        val cs = core.catalog.state.value
        val modelDate = cs.catalog?.get(t.catalogKey)?.model?.takeIf { modelMd5 != null && it.md5.equals(modelMd5, true) }
            ?.let { cs.modelDates[t.catalogKey] } ?: 0L
        val src = VoiceSource(t.catalogKey, t.sha, modelDate)
        val config = file(".onnx.json")
        val card = t.files.firstOrNull { it.name == VoiceStore.CARD }?.let { File(dir, it.name) }
        val store = core.store
        when (t.kind) {
            null -> {
                requireNotNull(model); requireNotNull(config)
                if (store.get(t.key) != null) {
                    core.replaceVoice(t.key) { store.importDownloaded(t.key, model, modelMd5, config, card, src, asPending = false) }
                } else {
                    store.importDownloaded(t.key, model, modelMd5, config, card, src, asPending = false)
                    core.refreshVoices()
                }
                // No example sentence for the language: keep the recorded sample for the voice card's Sample
                store.get(t.key)?.let { v ->
                    if (core.sentences.lines(v.family).isEmpty()) {
                        try { core.catalog.sampleMp3(t.key) } catch (e: Exception) { Log.w(TAG, "sample of ${t.key}", e) }
                    }
                }
                return "installed"
            }
            UpdateKind.MODEL -> {
                requireNotNull(model); requireNotNull(config)
                store.importDownloaded(t.key, model, modelMd5, config, card, src, asPending = true)
                core.refreshVoices()
                return "new version downloaded - compare and choose"
            }
            UpdateKind.CONFIG, UpdateKind.CARD -> {
                val newCard = card?.readText()
                val licenseChanged = ModelCard.licenseChanged(store.card(t.key), newCard)
                val cfg = config ?: File(dir, "${t.key}.onnx.json").also { store.get(t.key)!!.configFile.copyTo(it, true) }
                if (licenseChanged) {
                    store.importDownloaded(t.key, null, null, cfg, card, src, asPending = true)
                    core.refreshVoices()
                    return "license changed - review it before keeping the update"
                }
                if (t.kind == UpdateKind.CARD && card != null) {
                    store.replaceCard(t.key, card, t.sha)
                    core.refreshVoices()
                    return "model card updated"
                }
                core.replaceVoice(t.key) { store.importDownloaded(t.key, null, null, cfg, card, src, asPending = false) }
                return "settings file updated"
            }
            else -> return "nothing to do"
        }
    }

    private suspend fun installOwn(t: DownloadTask, own: OwnVersion, dir: File): String {
        val store = core.store
        val files = t.files.associate { it.name to File(dir, it.name) }
        val oids = t.files.associate { it.name to it.oid }
        val update = t.kind != null
        fun put(description: Pair<String, JSONObject>, card: String, check: (File) -> Unit) =
            store.installOwn(t.key, files, description, check, oids, own.sig, card, VoiceSource(t.catalogKey, t.sha, own.date), asPending = update)
        fun put() = when (own) {
            is GlasEntry -> {
                val m = GlasModel.of(own.kind, own.version, files[GlasModel.VOICES]?.readText(), oids[GlasModel.STRESS].orEmpty())
                put(GlasModel.FILE to m.toJson(), GlasCatalog.card(own)) { GlasModel.check(it, m) }
            }
            is TinyEntry -> put(TinyModel.FILE to own.model.toJson(), TinyCatalog.card(own, t.repo)) { TinyModel.check(it, own.model) }
            else -> throw IllegalStateException("unknown kind of voice")
        }
        if (!update && store.get(t.key) != null) core.replaceVoice(t.key) { put() } else { put(); core.refreshVoices() }
        return if (update) "new version downloaded - compare and choose" else "installed"
    }

    private fun install(t: DownloadTask, dir: File): String = kotlinx.coroutines.runBlocking { installImpl(t, dir) }

    companion object {
        private const val TAG = "CalliopeDownload"
    }
}
