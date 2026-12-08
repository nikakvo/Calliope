// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceCardsTest {
    @Test fun badges() {
        assertEquals(LoadBadge.NONE, VoiceCards.badge(kept = false, loaded = false, loading = false))
        assertEquals(LoadBadge.NONE, VoiceCards.badge(kept = true, loaded = false, loading = false))
        assertEquals(LoadBadge.LOADING, VoiceCards.badge(kept = true, loaded = false, loading = true))
        assertEquals(LoadBadge.LOADING, VoiceCards.badge(kept = false, loaded = false, loading = true))
        assertEquals(LoadBadge.LOADED, VoiceCards.badge(kept = true, loaded = true, loading = false))
        assertEquals(LoadBadge.LOADED_ON_DEMAND, VoiceCards.badge(kept = false, loaded = true, loading = false))
        assertEquals("Loaded", VoiceCards.badgeText(LoadBadge.LOADED))
        assertEquals("Loaded (on demand)", VoiceCards.badgeText(LoadBadge.LOADED_ON_DEMAND))
        assertEquals("Loading...", VoiceCards.badgeText(LoadBadge.LOADING))
        assertNull(VoiceCards.badgeText(LoadBadge.NONE))
    }

    @Test fun loadButton() {
        assertEquals(LoadAction.UNLOAD, VoiceCards.action(kept = true, keptCount = 3, warmLimit = 3))
        assertEquals(LoadAction.LOAD, VoiceCards.action(kept = false, keptCount = 2, warmLimit = 3))
        assertEquals(LoadAction.LIMIT_REACHED, VoiceCards.action(kept = false, keptCount = 3, warmLimit = 3))
        assertEquals("Warm limit 3 reached - unload a voice or raise the limit", VoiceCards.limitMessage(3))
    }

    @Test fun lowerLimitKeepsFirstPicked() {
        assertEquals(listOf("a", "b"), VoiceCards.trimKept(listOf("a", "b", "c"), 2))
        assertEquals(listOf("a", "b"), VoiceCards.trimKept(listOf("a", "a", "b"), 3))
    }

    @Test fun keptAndBusyVoicesAreNeverEvicted() {
        val loaded = listOf("k1", "k2", "k3", "d1")
        val kept = setOf("k1", "k2", "k3")
        // All slots kept: the on-demand voice goes only after the idle time
        assertEquals(emptyList<String>(), VoiceCards.evictable(loaded, kept, emptySet(), emptySet(), mapOf("d1" to 1000L), 20_000L, 3, 30_000L))
        assertEquals(listOf("d1"), VoiceCards.evictable(loaded, kept, emptySet(), emptySet(), mapOf("d1" to 1000L), 31_000L, 3, 30_000L))
        assertEquals(emptyList<String>(), VoiceCards.evictable(loaded, kept, emptySet(), setOf("d1"), mapOf("d1" to 0L), 99_000L, 3, 30_000L))
        assertEquals(emptyList<String>(), VoiceCards.evictable(loaded, kept, setOf("d1"), emptySet(), mapOf("d1" to 0L), 99_000L, 3, 30_000L))
        assertEquals(31_000L, VoiceCards.nextIdleCheck(loaded, kept, emptySet(), mapOf("d1" to 1000L), 3, 30_000L))
    }

    @Test fun lruOrderPastTheLimit() {
        val loaded = listOf("k1", "a", "b", "c")
        val last = mapOf("a" to 300L, "b" to 100L, "c" to 200L)
        assertEquals(listOf("b"), VoiceCards.evictable(loaded, setOf("k1"), emptySet(), emptySet(), last, 100_000L, 3, 30_000L))
        assertEquals(listOf("b", "c"), VoiceCards.evictable(loaded, setOf("k1"), emptySet(), emptySet(), last, 100_000L, 2, 30_000L))
        assertEquals(emptyList<String>(), VoiceCards.evictable(loaded, setOf("k1"), emptySet(), emptySet(), last, 100_000L, 4, 30_000L))
        assertNull(VoiceCards.nextIdleCheck(loaded, setOf("k1"), emptySet(), last, 4, 30_000L))
    }
}
