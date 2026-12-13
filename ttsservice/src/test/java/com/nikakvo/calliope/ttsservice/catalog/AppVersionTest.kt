// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionTest {
    @Test fun numbersCompareAsNumbers() {
        assertTrue(AppVersion.isNewer("1.2.10", "1.2.9"))
        assertTrue(AppVersion.isNewer("v1.2.1", "1.0.0"))
        assertTrue(AppVersion.isNewer("2.0", "1.9.9"))
        assertFalse(AppVersion.isNewer("1.0.0", "1.0.0"))
        assertFalse(AppVersion.isNewer("v0.9.9", "1.0.0"))
        assertEquals(0, AppVersion.compare("v1.0", "1.0.0"))
    }

    @Test fun preReleaseSortsBeforeRelease() {
        assertTrue(AppVersion.isNewer("1.0.0", "1.0.0-rc1"))
        assertFalse(AppVersion.isNewer("1.0.0-rc1", "1.0.0"))
        assertTrue(AppVersion.isNewer("1.0.1-beta", "1.0.0"))
        assertEquals(0, AppVersion.compare("1.0.0+build5", "1.0.0"))
    }

    @Test fun garbageIsNeverNewer() {
        assertNull(AppVersion.parse("latest"))
        assertFalse(AppVersion.isNewer("nightly", "1.0.0"))
    }

    @Test fun releaseJsonRoundTrip() {
        val r = AppRelease("v1.2.1", "PhoneDrive 1.2.1", "- One\n- Two", "https://github.com/x/y/releases/tag/v1.2.1", "2026-12-01T10:00:00Z")
        assertEquals(r, AppRelease.fromJson(r.toJson()))
        assertEquals("1.2.1", r.version)
    }
}
