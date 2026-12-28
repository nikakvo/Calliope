// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

/** An HTTP answer that will not get better by retrying (404, 403, bad checksum...). */
class PermanentDownloadError(message: String) : IOException(message)

/**
 * Voice downloads: rhasspy/piper-voices and the repos of the other voices on Hugging Face, some on
 * GitHub ("github:owner/name"). Every address has the commit in it, so one download set is pinned to it.
 */
object HfClient {
    const val REPO = "rhasspy/piper-voices"
    private const val BASE = "https://huggingface.co"
    private const val UA = "Calliope (Android TTS engine)"
    private val SHA_RE = Regex("[0-9a-f]{40}")

    private const val GITHUB = "github:"

    /** Page of [repo] for people. */
    fun repoUrl(repo: String): String = if (repo.startsWith(GITHUB)) "https://github.com/" + repo.removePrefix(GITHUB) else "$BASE/$repo"

    fun fileUrl(sha: String, path: String, repo: String = REPO): String =
        (if (repo.startsWith(GITHUB)) "https://raw.githubusercontent.com/${repo.removePrefix(GITHUB)}/$sha/" else "$BASE/$repo/resolve/$sha/") + path.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    private fun open(url: String, method: String = "GET", follow: Boolean = true): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = follow
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", UA)
        }

    private fun check(c: HttpURLConnection, what: String) {
        val code = c.responseCode
        if (code in 200..299) return
        val msg = "$what: HTTP $code"
        c.disconnect()
        if (code == 408 || code == 429 || code >= 500) throw IOException(msg)
        throw PermanentDownloadError(msg)
    }

    /** Current commit of the voice repo (cheap: a few KB). */
    fun repoSha(): String {
        val c = open("$BASE/api/models/$REPO")
        try {
            check(c, "repo info")
            val sha = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optString("sha")
            if (!SHA_RE.matches(sha)) throw IOException("repo info has no commit id")
            return sha
        } finally {
            c.disconnect()
        }
    }

    /** Commit, file list and checksums of [repo] (about 10 KB). */
    fun repoInfo(repo: String): String {
        val c = open("$BASE/api/models/$repo?blobs=true")
        try {
            check(c, "repo info")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /**
     * Last-commit date of each path at commit [sha] (paths-info API with expand=true),
     * as the raw JSON answers of batches of up to 200 paths.
     */
    fun pathsInfo(sha: String, paths: List<String>, repo: String = REPO): List<String> = paths.chunked(200).map { batch ->
        val c = open("$BASE/api/models/$repo/paths-info/$sha", "POST")
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(ModelDates.request(batch).toByteArray()) }
            check(c, "model dates")
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** A small binary file of the repo at commit [sha] (a sample mp3); fails above [max] bytes. */
    fun bytes(sha: String, path: String, max: Int = 4 shl 20): ByteArray {
        val c = open(fileUrl(sha, path))
        try {
            check(c, path.substringAfterLast('/'))
            val out = java.io.ByteArrayOutputStream()
            c.inputStream.use { input ->
                val buf = ByteArray(1 shl 14)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > max) throw IOException("${path.substringAfterLast('/')} is too big")
                }
            }
            return out.toByteArray()
        } finally {
            c.disconnect()
        }
    }

    /** A small text file of the repo at commit [sha] (voices.json, MODEL_CARD). */
    fun text(sha: String, path: String): String {
        val c = open(fileUrl(sha, path))
        try {
            check(c, path.substringAfterLast('/'))
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** sha256 of an LFS file, from the x-linked-etag header (null if not an LFS file). */
    fun lfsSha256(sha: String, path: String): String? {
        val c = open(fileUrl(sha, path), "HEAD", follow = false)
        try {
            c.responseCode
            return c.getHeaderField("x-linked-etag")?.trim('"', ' ', 'W', '/')?.lowercase()
                ?.takeIf { Regex("[0-9a-f]{64}").matches(it) }
        } finally {
            c.disconnect()
        }
    }

    /**
     * Downloads [path] into [part], resuming with an HTTP Range request from the
     * bytes already there. [onBytes] gets the total bytes in the file so far.
     * Returns when the file has [expected] bytes; throws IOException on network
     * errors (the part file stays for the next attempt).
     */
    fun download(repo: String, sha: String, path: String, part: File, expected: Long, isCancelled: () -> Boolean, onBytes: (Long) -> Unit) {
        var have = if (part.isFile) part.length() else 0L
        if (have > expected) { part.delete(); have = 0 }
        if (have == expected) { onBytes(have); return }
        val c = open(fileUrl(sha, path, repo))
        if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
        try {
            check(c, path.substringAfterLast('/'))
            val resumed = c.responseCode == 206
            if (have > 0 && !resumed) have = 0 // server sent the whole file
            RandomAccessFile(part, "rw").use { out ->
                out.setLength(have)
                out.seek(have)
                c.inputStream.use { input ->
                    val buf = ByteArray(1 shl 16)
                    var lastReport = 0L
                    while (true) {
                        if (isCancelled()) throw CancelledDownload()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        have += n
                        if (have - lastReport >= 256 * 1024 || have == expected) {
                            lastReport = have
                            onBytes(have)
                        }
                    }
                }
                out.fd.sync()
            }
            onBytes(have)
            if (have < expected) throw IOException("connection closed at $have of $expected bytes")
            if (have > expected) {
                part.delete()
                throw PermanentDownloadError("${path.substringAfterLast('/')}: server sent $have bytes, expected $expected")
            }
        } finally {
            c.disconnect()
        }
    }
}

class CancelledDownload : IOException("cancelled")
