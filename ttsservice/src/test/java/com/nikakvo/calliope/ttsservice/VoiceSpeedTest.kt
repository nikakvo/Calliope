// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSpeedTest {
    @Test fun onlyTheRtfMakesAVoiceSlow() {
        // Glas BG 3 on a Poco F6 Pro: reads six times faster than it speaks
        assertFalse(VoiceSpeed(0.17, 20, 309.0, 20).slow)
        assertTrue(VoiceSpeed(0.56, 3, 100.0, 3).slow)
        assertFalse(VoiceSpeed(0.56, 2, null, 0).slow)
        assertFalse(VoiceSpeed(null, 0, 900.0, 5).slow)
    }
}
