// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import android.content.Context
import android.util.Log
import com.nikakvo.calliope.ttsservice.CalliopeCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Semantic version compare ("1.2.10" > "1.2.9", "1.0.0" > "1.0.0-rc1"); a leading "v" is ignored. */
object AppVersion {
    private val re = Regex("^[vV]?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?(?:-([0-9A-Za-z.-]+))?(?:\\+.*)?$")

    /** Numbers and pre-release part; null when [s] is not a version. */
    fun parse(s: String): Pair<List<Int>, String?>? {
        val m = re.matchEntire(s.trim()) ?: return null
        val nums = (1..3).map { m.groupValues[it].ifEmpty { "0" }.toInt() }
        return nums to m.groups[4]?.value
    }

    fun compare(a: String, b: String): Int {
        val pa = parse(a) ?: return 0
        val pb = parse(b) ?: return 0
        for (i in 0..2) {
            val d = pa.first[i].compareTo(pb.first[i])
            if (d != 0) return d
        }
        // A pre-release sorts before the release of the same number
        return when {
            pa.second == null && pb.second == null -> 0
            pa.second == null -> 1
            pb.second == null -> -1
            else -> pa.second!!.compareTo(pb.second!!)
        }
    }

    fun isNewer(candidate: String, current: String): Boolean = parse(candidate) != null && compare(candidate, current) > 0
}

/** A published GitHub release. */
data class AppRelease(val tag: String, val name: String, val notes: String, val url: String, val publishedAt: String) {
    val version: String get() = tag.removePrefix("v").removePrefix("V")

    fun toJson(): String = JSONObject().put("tag", tag).put("name", name).put("notes", notes).put("url", url)
        .put("publishedAt", publishedAt).toString()

    companion object {
        fun fromJson(s: String): AppRelease? = try {
            val o = JSONObject(s)
            AppRelease(o.getString("tag"), o.optString("name"), o.optString("notes"), o.getString("url"), o.optString("publishedAt"))
        } catch (e: Exception) { null }
    }
}

/** Result of one check; only real answers of the GitHub API. */
sealed class AppCheck {
    data class UpToDate(val latest: String) : AppCheck()
    data class Available(val release: AppRelease) : AppCheck()
    /** HTTP 404: no published release (or the repo does not exist yet). */
    data object NoRelease : AppCheck()
    data class Failed(val message: String) : AppCheck()
}

data class AppUpdateState(
    val checking: Boolean = false,
    /** Result of the last check in this process or the saved one; null = never checked. */
    val last: AppCheck? = null,
    val checkedAt: Long = 0,
    /** A newer release than the installed app, kept until the app is updated or a check says otherwise. */
    val available: AppRelease? = null,
    val repo: String = AppUpdates.DEFAULT_REPO,
)

/**
 * Checks GitHub for a newer Calliope (latest release: no drafts, no pre-releases).
 * Debug switch (root only, not in the UI): files/debug/app-update-repo with "owner/name"
 * points the check at another repository.
 */
class AppUpdates(private val app: Context, private val core: CalliopeCore) {
    private val prefs = core.settings.prefs
    private val overrideFile = File(app.filesDir, "debug/app-update-repo")
    private val mutex = Mutex()

    val currentVersion: String = try {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "0"
    } catch (e: Exception) { "0" }

    private val _state = MutableStateFlow(loadSaved())
    val state: StateFlow<AppUpdateState> = _state

    fun repo(): String = try {
        overrideFile.takeIf { it.isFile }?.readText()?.trim()?.takeIf { Regex("[\\w.-]+/[\\w.-]+").matches(it) }
    } catch (e: Exception) { null } ?: DEFAULT_REPO

    private fun loadSaved(): AppUpdateState {
        val rel = prefs.getString(KEY_AVAILABLE, null)?.let { AppRelease.fromJson(it) }?.takeIf { AppVersion.isNewer(it.tag, currentVersion) }
        val last = when (prefs.getString(KEY_LAST, null)) {
            null -> null
            "none" -> AppCheck.NoRelease
            "available" -> rel?.let { AppCheck.Available(it) }
            else -> prefs.getString(KEY_LAST, "")!!.let { s ->
                when {
                    s.startsWith("uptodate:") -> AppCheck.UpToDate(s.removePrefix("uptodate:"))
                    s.startsWith("failed:") -> AppCheck.Failed(s.removePrefix("failed:"))
                    else -> null
                }
            }
        }
        return AppUpdateState(last = last, checkedAt = prefs.getLong(KEY_AT, 0), available = rel, repo = repo())
    }

    /** One check against the GitHub API; the result is saved and published. */
    suspend fun check(): AppCheck = mutex.withLock {
        val repo = repo()
        _state.value = _state.value.copy(checking = true, repo = repo)
        val r = withContext(Dispatchers.IO) {
            try {
                fetchLatest(repo)
            } catch (e: Exception) {
                AppCheck.Failed(e.message ?: e.toString())
            }
        }
        val now = System.currentTimeMillis()
        val available = when (r) {
            is AppCheck.Available -> r.release
            is AppCheck.Failed -> _state.value.available // a failed check says nothing new
            else -> null
        }
        prefs.edit()
            .putLong(KEY_AT, now)
            .putString(KEY_LAST, when (r) {
                is AppCheck.Available -> "available"
                is AppCheck.NoRelease -> "none"
                is AppCheck.UpToDate -> "uptodate:${r.latest}"
                is AppCheck.Failed -> "failed:${r.message}"
            })
            .apply {
                if (available != null) putString(KEY_AVAILABLE, available.toJson()) else remove(KEY_AVAILABLE)
            }
            .apply()
        _state.value = AppUpdateState(checking = false, last = r, checkedAt = now, available = available, repo = repo)
        Log.i(TAG, "app update check ($repo): $r")
        r
    }

    /** Background check: notifies once per new version. */
    suspend fun checkInBackground() {
        val r = check()
        if (r is AppCheck.Available && prefs.getString(KEY_NOTIFIED, null) != r.release.tag) {
            Notifications.appUpdateAvailable(app, r.release)
            prefs.edit().putString(KEY_NOTIFIED, r.release.tag).apply()
        }
    }

    private fun fetchLatest(repo: String): AppCheck {
        val c = (URL("https://api.github.com/repos/$repo/releases/latest").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "Calliope/$currentVersion (Android TTS engine)")
        }
        try {
            val code = c.responseCode
            if (code == 404) return AppCheck.NoRelease
            if (code !in 200..299) throw IOException("GitHub API: HTTP $code")
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val tag = o.optString("tag_name")
            if (tag.isEmpty()) throw IOException("GitHub API: the release has no tag")
            // /releases/latest never returns drafts or pre-releases; checked anyway
            if (o.optBoolean("draft") || o.optBoolean("prerelease")) return AppCheck.NoRelease
            val rel = AppRelease(tag, o.optString("name"), o.optString("body"), o.optString("html_url"), o.optString("published_at"))
            return if (AppVersion.isNewer(tag, currentVersion)) AppCheck.Available(rel) else AppCheck.UpToDate(rel.version)
        } finally {
            c.disconnect()
        }
    }

    companion object {
        const val DEFAULT_REPO = "nikakvo/Calliope"
        private const val TAG = "CalliopeAppUpdate"
        private const val KEY_AVAILABLE = "app_update_available"
        private const val KEY_LAST = "app_update_last"
        private const val KEY_AT = "app_update_checked_at"
        private const val KEY_NOTIFIED = "app_update_notified"
    }
}
