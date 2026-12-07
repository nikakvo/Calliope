// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.engine

import java.io.File

/** CPU topology from sysfs: the "big" cores are all cores above the lowest max frequency. */
object CpuInfo {
    val maxFreqKhz: List<Long> by lazy {
        (0 until Runtime.getRuntime().availableProcessors()).map { cpu ->
            try {
                File("/sys/devices/system/cpu/cpu$cpu/cpufreq/cpuinfo_max_freq").readText().trim().toLong()
            } catch (e: Exception) {
                0L
            }
        }
    }

    val bigCores: IntArray by lazy {
        val f = maxFreqKhz
        val min = f.filter { it > 0 }.minOrNull() ?: 0L
        val big = f.indices.filter { f[it] > min }
        (if (big.isEmpty()) f.indices.toList() else big).toIntArray()
    }
}
