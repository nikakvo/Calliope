// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Installed voices in <filesDir>/voices/<key>/. On import the .onnx model is
 * split into encoder + decoder (libpiper's streaming layout) and the full
 * model is deleted, so a voice takes about the same space as the download.
 */
class VoiceStore(filesDir: File) {
    val root = File(filesDir, "voices").apply { mkdirs() }

    fun list(): List<VoiceInfo> = (root.listFiles() ?: emptyArray())
        .filter { it.isDirectory }
        .mapNotNull { load(it) }
        .sortedWith(compareBy({ it.languageCode }, { it.key }))

    fun get(key: String): VoiceInfo? = File(root, key).takeIf { it.isDirectory }?.let { load(it) }

    private fun load(dir: File): VoiceInfo? {
        val key = dir.name
        val meta = File(dir, META)
        val cfg = File(dir, "$key.onnx.json")
        if (!meta.isFile || !cfg.isFile) return null
        if (!File(dir, "$key.encoder.onnx").isFile || !File(dir, "$key.decoder.onnx").isFile) return null
        return try {
            val m = JSONObject(meta.readText())
            VoiceInfo.parseConfig(key, dir, cfg.readText(), m.optLong("modelBytes"), m.optString("md5"))
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Imports a voice. [key] is the model file name without ".onnx".
     * Returns the installed voice; throws with a readable message on failure.
     */
    fun import(key: String, model: InputStream, config: InputStream): VoiceInfo {
        require(KEY_RE.matches(key)) { "invalid voice name: $key" }
        val configText = config.bufferedReader().use { it.readText() }
        val tmp = File(root, ".import-$key").apply { deleteRecursively(); mkdirs() }
        try {
            // Validate the config before copying 60+ MB
            VoiceInfo.parseConfig(key, tmp, configText, 0, "")
            val modelFile = File(tmp, "$key.onnx")
            val md = MessageDigest.getInstance("MD5")
            var bytes = 0L
            model.use { input ->
                modelFile.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        md.update(buf, 0, n)
                        out.write(buf, 0, n)
                        bytes += n
                    }
                    out.fd.sync()
                }
            }
            val md5 = md.digest().joinToString("") { "%02x".format(it) }
            val err = PiperNative.nSplit(
                modelFile.path, File(tmp, "$key.encoder.onnx").path, File(tmp, "$key.decoder.onnx").path,
            )
            if (err != null) throw IllegalArgumentException("not a supported Piper voice: $err")
            modelFile.delete()
            File(tmp, "$key.onnx.json").writeText(configText)
            File(tmp, META).writeText(
                JSONObject().put("key", key).put("modelBytes", bytes).put("md5", md5)
                    .put("importedAt", System.currentTimeMillis()).toString(),
            )
            val dest = File(root, key)
            val old = File(root, ".old-$key")
            old.deleteRecursively()
            if (dest.exists() && !dest.renameTo(old)) throw IllegalStateException("cannot replace $key")
            if (!tmp.renameTo(dest)) {
                old.renameTo(dest)
                throw IllegalStateException("cannot install $key")
            }
            old.deleteRecursively()
            return load(dest) ?: throw IllegalStateException("installed voice cannot be read")
        } finally {
            tmp.deleteRecursively()
        }
    }

    fun delete(key: String): Boolean = File(root, key).let { it.isDirectory && it.deleteRecursively() }

    companion object {
        private const val META = "meta.json"
        private val KEY_RE = Regex("[A-Za-z0-9_.+-]{1,120}")
    }
}
