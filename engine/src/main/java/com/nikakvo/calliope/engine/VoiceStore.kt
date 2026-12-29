// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Where an installed voice came from and the checksums of its files (meta.json). */
data class VoiceMeta(
    val key: String,
    val modelBytes: Long,
    val modelMd5: String,
    val configBytes: Long,
    val configMd5: String,
    /** md5 of MODEL_CARD, empty if the voice has no card (imported from a file). */
    val cardMd5: String,
    /** Key in the Piper catalog (differs from [key] after a rename upstream). */
    val catalogKey: String,
    /** rhasspy/piper-voices commit the files came from, empty for file imports. */
    val repoSha: String,
    val importedAt: Long,
    /** Hugging Face commit date of the model file (epoch ms), 0 = unknown. */
    val modelDate: Long = 0,
    /** Voices that are not Piper: checksum of every downloaded file by its name in the voice folder. */
    val files: Map<String, String> = emptyMap(),
) {
    fun toJson(): JSONObject = JSONObject().put("key", key).put("modelBytes", modelBytes).put("md5", modelMd5)
        .put("configBytes", configBytes).put("configMd5", configMd5).put("cardMd5", cardMd5)
        .put("catalogKey", catalogKey).put("repoSha", repoSha).put("importedAt", importedAt)
        .put("modelDate", modelDate).apply { if (files.isNotEmpty()) put("files", JSONObject(files)) }

    companion object {
        fun fromJson(o: JSONObject, key: String) = VoiceMeta(
            key = key,
            modelBytes = o.optLong("modelBytes"),
            modelMd5 = o.optString("md5"),
            configBytes = o.optLong("configBytes", -1),
            configMd5 = o.optString("configMd5"),
            cardMd5 = o.optString("cardMd5"),
            catalogKey = o.optString("catalogKey").ifEmpty { key },
            repoSha = o.optString("repoSha"),
            importedAt = o.optLong("importedAt"),
            modelDate = o.optLong("modelDate"),
            files = o.optJSONObject("files")?.let { f -> f.keys().asSequence().associateWith { f.getString(it) } } ?: emptyMap(),
        )
    }
}

/** Source facts passed in by the downloader (all from the pinned catalog commit). */
data class VoiceSource(val catalogKey: String, val repoSha: String, val modelDate: Long = 0)

/**
 * Installed voices in <filesDir>/voices/<key>/. On import the .onnx model is
 * split into encoder + decoder (libpiper's streaming layout) and the full
 * model is deleted, so a voice takes about the same space as the download.
 *
 * A downloaded update waits in voices/.pending-<key>/ (a complete voice) until
 * the user keeps it or goes back; the installed version stays in use meanwhile.
 */
class VoiceStore(filesDir: File) {
    val root = File(filesDir, "voices").apply { mkdirs() }

    fun list(): List<VoiceInfo> = (root.listFiles() ?: emptyArray())
        .filter { it.isDirectory && !it.name.startsWith(".") }
        .mapNotNull { load(it) }
        .sortedWith(compareBy({ it.languageCode }, { it.key }))

    fun get(key: String): VoiceInfo? = File(root, key).takeIf { it.isDirectory }?.let { load(it) }

    fun dir(key: String) = File(root, key)

    /** Recorded Hugging Face sample of an installed voice (speaker 0), kept with the voice. */
    fun sampleFile(key: String) = File(File(File(root, key), "samples"), "speaker_0.mp3")

    private fun pendingDir(key: String) = File(root, ".pending-$key")

    /** The downloaded update of [key] that waits for the user's choice, if any. */
    fun pending(key: String): VoiceInfo? = pendingDir(key).takeIf { it.isDirectory }?.let { load(it, key, "$key@new") }

    fun pendingKeys(): List<String> = (root.listFiles() ?: emptyArray())
        .filter { it.isDirectory && it.name.startsWith(".pending-") }
        .map { it.name.removePrefix(".pending-") }
        .filter { pending(it) != null }

    fun meta(key: String): VoiceMeta? = readMeta(File(root, key), key)

    fun pendingMeta(key: String): VoiceMeta? = readMeta(pendingDir(key), key)

    fun card(key: String): String? = File(File(root, key), CARD).takeIf { it.isFile }?.readText()

    fun pendingCard(key: String): String? = File(pendingDir(key), CARD).takeIf { it.isFile }?.readText()

    /** Bytes the voice takes on disk (installed version plus a waiting update). */
    fun sizeOnDisk(key: String): Long = dirSize(File(root, key)) + dirSize(pendingDir(key))

    private fun dirSize(d: File): Long = d.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    private fun readMeta(dir: File, key: String): VoiceMeta? {
        val f = File(dir, META)
        if (!f.isFile) return null
        val m = try { VoiceMeta.fromJson(JSONObject(f.readText()), key) } catch (e: Exception) { return null }
        if (m.configBytes >= 0 && m.configMd5.isNotEmpty()) return m
        // Voices imported before phase 2 have no config checksum yet: compute it once
        val cfg = File(dir, "$key.onnx.json")
        if (!cfg.isFile) return m
        val full = m.copy(configBytes = cfg.length(), configMd5 = md5Of(cfg))
        try { f.writeText(full.toJson().toString()) } catch (_: Exception) {}
        return full
    }

    private fun load(dir: File, key: String = dir.name, id: String = key): VoiceInfo? {
        val meta = File(dir, META)
        val glas = File(dir, GlasModel.FILE)
        val tiny = File(dir, TinyModel.FILE)
        if (meta.isFile && (glas.isFile || tiny.isFile)) return try {
            val m = JSONObject(meta.readText())
            val bytes = m.optLong("modelBytes")
            val md5 = m.optString("md5")
            (if (glas.isFile) VoiceInfo.ofGlas(key, dir, GlasModel.fromJson(JSONObject(glas.readText())), bytes, md5)
            else VoiceInfo.ofTiny(key, dir, TinyModel.fromJson(JSONObject(tiny.readText())), bytes, md5)).copy(id = id)
        } catch (e: Exception) {
            null
        }
        val cfg = File(dir, "$key.onnx.json")
        if (!meta.isFile || !cfg.isFile) return null
        if (!File(dir, "$key.encoder.onnx").isFile || !File(dir, "$key.decoder.onnx").isFile) return null
        return try {
            val m = JSONObject(meta.readText())
            VoiceInfo.parseConfig(key, dir, cfg.readText(), m.optLong("modelBytes"), m.optString("md5")).copy(id = id)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Imports a voice from streams (file picker). [key] is the model file name
     * without ".onnx". Returns the installed voice; throws with a readable message.
     */
    fun import(key: String, model: InputStream, config: InputStream): VoiceInfo {
        require(KEY_RE.matches(key)) { "invalid voice name: $key" }
        val configText = config.bufferedReader().use { it.readText() }
        val tmp = File(root, ".import-$key").apply { deleteRecursively(); mkdirs() }
        try {
            // Validate the config before copying 60+ MB
            readable(VoiceInfo.parseConfig(key, tmp, configText, 0, ""))
            val modelFile = File(tmp, "$key.onnx")
            model.use { input -> modelFile.outputStream().use { out -> input.copyTo(out, 1 shl 16); out.fd.sync() } }
            File(tmp, "$key.onnx.json").writeText(configText)
            build(tmp, key, modelFile, md5Of(modelFile), null, null)
            return commit(tmp, File(root, key), key)
        } finally {
            tmp.deleteRecursively()
        }
    }

    /**
     * Installs downloaded files (already verified). The files are moved, not copied.
     * [model] null = config-only update: the split model of the installed version is
     * reused (moved in place, copied for a waiting update). [asPending] puts the result in the waiting slot.
     */
    fun importDownloaded(
        key: String, model: File?, modelMd5: String?, config: File, card: File?, source: VoiceSource, asPending: Boolean,
    ): VoiceInfo {
        require(KEY_RE.matches(key)) { "invalid voice name: $key" }
        val tmp = File(root, ".import-$key").apply { deleteRecursively(); mkdirs() }
        try {
            val configText = config.readText()
            readable(VoiceInfo.parseConfig(key, tmp, configText, 0, ""))
            moveFile(config, File(tmp, "$key.onnx.json"))
            card?.let { moveFile(it, File(tmp, CARD)) }
            if (model != null) {
                val modelFile = File(tmp, "$key.onnx")
                moveFile(model, modelFile)
                build(tmp, key, modelFile, modelMd5 ?: md5Of(modelFile), source, null)
            } else {
                val cur = File(root, key)
                val curMeta = meta(key) ?: throw IllegalStateException("$key is not installed")
                // In place: move the split model (the old directory is replaced anyway). A waiting
                // update must leave the installed version intact, so it copies (apps may not
                // hard-link: SELinux denies "link" on app data files).
                for (part in listOf("encoder", "decoder")) {
                    val src = File(cur, "$key.$part.onnx")
                    val dst = File(tmp, "$key.$part.onnx")
                    if (asPending) src.copyTo(dst, overwrite = true) else moveFile(src, dst)
                }
                if (card == null) File(cur, CARD).takeIf { it.isFile }?.copyTo(File(tmp, CARD), overwrite = true)
                build(tmp, key, null, null, source, curMeta)
            }
            return if (asPending) {
                val dest = pendingDir(key)
                dest.deleteRecursively()
                if (!tmp.renameTo(dest)) throw IllegalStateException("cannot store the update of $key")
                load(dest, key, "$key@new") ?: throw IllegalStateException("downloaded update cannot be read")
            } else {
                commit(tmp, File(root, key), key)
            }
        } catch (e: Exception) {
            // A failed in-place config update must not lose the moved model parts
            if (model == null && !asPending) {
                val cur = File(root, key)
                for (part in listOf("encoder", "decoder")) {
                    val moved = File(tmp, "$key.$part.onnx")
                    if (moved.isFile && cur.isDirectory) moveFile(moved, File(cur, "$key.$part.onnx"))
                }
            }
            throw e
        } finally {
            tmp.deleteRecursively()
        }
    }

    /**
     * Installs a downloaded voice that is not a Piper one: [files] by their name in the voice folder
     * (moved, already verified). [check] loads the models once before anything is replaced; [description]
     * is the file that tells the kind of voice (name and content). [sig] identifies the version.
     */
    fun installOwn(
        key: String, files: Map<String, File>, description: Pair<String, JSONObject>, check: (File) -> Unit, oids: Map<String, String>, sig: String, card: String, source: VoiceSource, asPending: Boolean,
    ): VoiceInfo {
        require(KEY_RE.matches(key)) { "invalid voice name: $key" }
        val tmp = File(root, ".import-$key").apply { deleteRecursively(); mkdirs() }
        try {
            // Moved back on failure: a retry must not download them again
            files.forEach { (name, f) -> moveFile(f, File(tmp, name)) }
            try {
                check(tmp)
            } catch (e: Exception) {
                files.forEach { (name, f) -> moveFile(File(tmp, name), f) }
                throw e
            }
            File(tmp, description.first).writeText(description.second.toString())
            File(tmp, CARD).writeText(card)
            val meta = VoiceMeta(
                key = key, modelBytes = files.keys.sumOf { File(tmp, it).length() }, modelMd5 = sig, configBytes = 0, configMd5 = "", cardMd5 = "",
                catalogKey = source.catalogKey, repoSha = source.repoSha, importedAt = System.currentTimeMillis(), modelDate = source.modelDate, files = oids,
            )
            File(tmp, META).writeText(meta.toJson().toString())
            if (!asPending) return commit(tmp, File(root, key), key)
            val dest = pendingDir(key)
            dest.deleteRecursively()
            if (!tmp.renameTo(dest)) throw IllegalStateException("cannot store the update of $key")
            return load(dest, key, "$key@new") ?: throw IllegalStateException("downloaded update cannot be read")
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** libpiper loads a voice with text rules it does not know and then reads nonsense. */
    private fun readable(v: VoiceInfo) = require(com.nikakvo.calliope.text.PiperSounds.known(v.sounds)) { "this version of Calliope cannot read text for this voice yet (${v.sounds})" }

    /** A file with this checksum in an installed voice or a waiting update (the Glas BG voices share the word stress model). */
    fun findFile(oid: String): File? = (root.listFiles() ?: emptyArray()).filter { it.isDirectory && (!it.name.startsWith(".") || it.name.startsWith(".pending-")) }
        .firstNotNullOfOrNull { d -> meta(d.name)?.files?.entries?.firstOrNull { it.value == oid }?.let { File(d, it.key) }?.takeIf { it.isFile } }

    /** Writes meta.json into [dir]; splits [modelFile] (then deletes it) when given. */
    private fun build(dir: File, key: String, modelFile: File?, modelMd5: String?, source: VoiceSource?, keep: VoiceMeta?) {
        var bytes = keep?.modelBytes ?: 0L
        if (modelFile != null) {
            bytes = modelFile.length()
            val err = PiperNative.nSplit(
                modelFile.path, File(dir, "$key.encoder.onnx").path, File(dir, "$key.decoder.onnx").path,
            )
            if (err != null) throw IllegalArgumentException("not a supported Piper voice: $err")
            modelFile.delete()
            // The split adds the phoneme durations output itself
            try { File(dir, PiperEngine.ALIGN_MARKER).writeText("ok") } catch (_: Exception) {}
        }
        val cfg = File(dir, "$key.onnx.json")
        val card = File(dir, CARD)
        val meta = VoiceMeta(
            key = key,
            modelBytes = bytes,
            modelMd5 = modelMd5 ?: keep?.modelMd5 ?: "",
            configBytes = cfg.length(),
            configMd5 = md5Of(cfg),
            cardMd5 = if (card.isFile) md5Of(card) else "",
            catalogKey = source?.catalogKey ?: keep?.catalogKey ?: key,
            repoSha = source?.repoSha ?: keep?.repoSha ?: "",
            importedAt = System.currentTimeMillis(),
            // A new model gets the date of the downloaded model; a config-only update keeps the old one
            modelDate = if (modelFile != null) source?.modelDate ?: 0 else keep?.modelDate ?: 0,
        )
        File(dir, META).writeText(meta.toJson().toString())
    }

    /** Replaces [dest] with [src] (both in [root]); the old version is removed afterwards. */
    private fun commit(src: File, dest: File, key: String): VoiceInfo {
        val old = File(root, ".old-$key")
        old.deleteRecursively()
        if (dest.exists() && !dest.renameTo(old)) throw IllegalStateException("cannot replace $key")
        if (!src.renameTo(dest)) {
            old.renameTo(dest)
            throw IllegalStateException("cannot install $key")
        }
        old.deleteRecursively()
        return load(dest) ?: throw IllegalStateException("installed voice cannot be read")
    }

    /** "Keep new": the waiting update becomes the installed version. */
    fun keepPending(key: String): VoiceInfo {
        val p = pendingDir(key)
        if (!p.isDirectory) throw IllegalStateException("no update waiting for $key")
        return commit(p, File(root, key), key)
    }

    /** "Go back": drops the waiting update. */
    fun dropPending(key: String): Boolean = pendingDir(key).let { it.exists() && it.deleteRecursively() }

    /** Refreshes only MODEL_CARD of an installed voice (card-only change upstream). */
    fun replaceCard(key: String, card: File, repoSha: String) {
        val dir = File(root, key)
        val m = meta(key) ?: throw IllegalStateException("$key is not installed")
        moveFile(card, File(dir, CARD))
        File(dir, META).writeText(m.copy(cardMd5 = md5Of(File(dir, CARD)), repoSha = repoSha).toJson().toString())
    }

    fun delete(key: String): Boolean {
        dropPending(key)
        return File(root, key).let { it.isDirectory && it.deleteRecursively() }
    }

    private fun moveFile(src: File, dest: File) {
        dest.delete()
        if (src.renameTo(dest)) return
        src.copyTo(dest, overwrite = true)
        src.delete()
    }

    companion object {
        private const val META = "meta.json"
        const val CARD = "MODEL_CARD"
        private val KEY_RE = Regex("[A-Za-z0-9_.+-]{1,120}")

        fun md5Of(f: File): String = digestOf(f, "MD5")

        fun sha256Of(f: File): String = digestOf(f, "SHA-256")

        /** Id git gives to the content of a file. */
        fun gitBlobId(f: File): String = digestOf(f, "SHA-1", "blob ${f.length()}\u0000")

        private fun digestOf(f: File, alg: String, prefix: String = ""): String {
            val md = MessageDigest.getInstance(alg)
            md.update(prefix.toByteArray())
            f.inputStream().use { input ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
