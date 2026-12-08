// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

/** Badge at the right of a voice card title (real engine state). */
enum class LoadBadge { NONE, LOADING, LOADED, LOADED_ON_DEMAND }

/** What the Load / Unload button of a voice card does. */
enum class LoadAction { LOAD, UNLOAD, LIMIT_REACHED }

/** Pure rules of the voice cards and the warm-voice LRU (unit tested). */
object VoiceCards {
    fun badge(kept: Boolean, loaded: Boolean, loading: Boolean): LoadBadge = when {
        loading -> LoadBadge.LOADING
        loaded && kept -> LoadBadge.LOADED
        loaded -> LoadBadge.LOADED_ON_DEMAND
        else -> LoadBadge.NONE
    }

    fun badgeText(b: LoadBadge): String? = when (b) {
        LoadBadge.NONE -> null
        LoadBadge.LOADING -> "Loading..."
        LoadBadge.LOADED -> "Loaded"
        LoadBadge.LOADED_ON_DEMAND -> "Loaded (on demand)"
    }

    fun action(kept: Boolean, keptCount: Int, warmLimit: Int): LoadAction = when {
        kept -> LoadAction.UNLOAD
        keptCount >= warmLimit -> LoadAction.LIMIT_REACHED
        else -> LoadAction.LOAD
    }

    fun limitMessage(limit: Int) = "Warm limit $limit reached - unload a voice or raise the limit"

    /** Kept voices after the warm limit changed: the ones picked first stay. */
    fun trimKept(kept: List<String>, limit: Int): List<String> = kept.distinct().take(maxOf(0, limit))

    /**
     * Voices to unload now. Kept voices, voices of the running request ([protect]) and
     * voices in use are never unloaded. Past the [limit], other voices go in LRU order,
     * but only after [idleMs] without use, so a reader that alternates two languages
     * does not reload a voice at every sentence.
     */
    fun evictable(
        loaded: Collection<String>, kept: Set<String>, protect: Set<String>, inUse: Set<String>,
        lastUse: Map<String, Long>, now: Long, limit: Int, idleMs: Long,
    ): List<String> {
        var count = loaded.size
        if (count <= limit) return emptyList()
        val out = ArrayList<String>()
        for (k in loaded.filter { it !in kept && it !in protect && it !in inUse }.sortedBy { lastUse[it] ?: 0L }) {
            if (count <= limit) break
            if (now - (lastUse[k] ?: 0L) < idleMs) continue
            out += k
            count--
        }
        return out
    }

    /** Time (elapsed ms) when the next over-limit voice becomes idle, or null if none waits. */
    fun nextIdleCheck(
        loaded: Collection<String>, kept: Set<String>, inUse: Set<String>, lastUse: Map<String, Long>, limit: Int, idleMs: Long,
    ): Long? {
        if (loaded.size <= limit) return null
        return loaded.filter { it !in kept && it !in inUse }.minOfOrNull { (lastUse[it] ?: 0L) + idleMs }
    }
}
