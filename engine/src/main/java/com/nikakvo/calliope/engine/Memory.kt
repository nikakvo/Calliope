// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

import java.io.File

object Memory {
    /** Proportional set size of this process in KB (from /proc/self/smaps_rollup). */
    fun pssKb(): Long = try {
        File("/proc/self/smaps_rollup").readLines().firstOrNull { it.startsWith("Pss:") }
            ?.split(Regex("\\s+"))?.getOrNull(1)?.toLong() ?: -1
    } catch (e: Exception) {
        -1
    }
}
