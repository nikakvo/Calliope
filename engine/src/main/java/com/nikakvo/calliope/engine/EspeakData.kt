// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

import android.content.Context
import java.io.File
import java.util.zip.ZipInputStream

/** Unpacks espeak-ng-data from the APK assets once per version. */
object EspeakData {
    fun ensure(context: Context): File {
        val dest = File(context.noBackupFilesDir, "espeak-ng-data")
        val marker = File(context.noBackupFilesDir, "espeak-ng-data.version")
        val version = context.assets.open("espeak-ng-data.version").bufferedReader().use { it.readText().trim() } +
            "/" + context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        if (dest.isDirectory && marker.isFile && marker.readText() == version) return dest
        val tmp = File(context.noBackupFilesDir, "espeak-ng-data.tmp").apply { deleteRecursively(); mkdirs() }
        ZipInputStream(context.assets.open("espeak-ng-data.zip").buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val out = File(tmp, e.name.removePrefix("espeak-ng-data/"))
                if (!out.canonicalPath.startsWith(tmp.canonicalPath)) continue
                if (e.isDirectory) out.mkdirs() else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zip.copyTo(it) }
                }
            }
        }
        dest.deleteRecursively()
        check(tmp.renameTo(dest)) { "cannot install espeak-ng-data" }
        marker.writeText(version)
        return dest
    }
}
