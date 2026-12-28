// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

import android.content.Context
import java.io.File
import java.util.zip.ZipInputStream

/** Unpacks espeak-ng-data from the APK assets once per version. */
object EspeakData {
    /** Data of espeak-ng 1.52.0, which the TinyVoca voices were trained with (their languages only). */
    fun ensure152(context: Context): File = ensure(context, "espeak-ng-data-152")

    fun ensure(context: Context, name: String = "espeak-ng-data"): File {
        val dest = File(context.noBackupFilesDir, name)
        val marker = File(context.noBackupFilesDir, "$name.version")
        val version = context.assets.open("$name.version").bufferedReader().use { it.readText().trim() } +
            "/" + context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        if (dest.isDirectory && marker.isFile && marker.readText() == version) return dest
        val tmp = File(context.noBackupFilesDir, "$name.tmp").apply { deleteRecursively(); mkdirs() }
        ZipInputStream(context.assets.open("$name.zip").buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val out = File(tmp, e.name.removePrefix("$name/"))
                if (!out.canonicalPath.startsWith(tmp.canonicalPath)) continue
                if (e.isDirectory) out.mkdirs() else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zip.copyTo(it) }
                }
            }
        }
        dest.deleteRecursively()
        check(tmp.renameTo(dest)) { "cannot install $name" }
        marker.writeText(version)
        return dest
    }
}
