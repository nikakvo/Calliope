// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

import java.io.File

/** Scheduling facts of this process (Android moves background processes to the little cores). */
object ProcInfo {
    /** cpuset cgroup, e.g. "/top-app", "/foreground", "/background". */
    fun cpuset(): String = try { File("/proc/self/cpuset").readText().trim() } catch (e: Exception) { "?" }

    /** CPUs the calling thread may run on, e.g. "3-7". */
    fun allowedCpus(): String = try {
        File("/proc/thread-self/status").readLines().firstOrNull { it.startsWith("Cpus_allowed_list:") }
            ?.substringAfter(':')?.trim() ?: "?"
    } catch (e: Exception) { "?" }
}
