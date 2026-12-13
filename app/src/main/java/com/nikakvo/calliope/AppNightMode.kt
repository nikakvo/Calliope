// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import com.nikakvo.calliope.ttsservice.CalliopeSettings

/**
 * Applies the Theme setting (0 = system, 1 = dark, 2 = light) before any window is created, so no
 * frame is drawn in the wrong colour.
 *
 * Android 12+: the app night mode is stored by the system (UiModeManager.setApplicationNightMode)
 * and used for the splash screen and the app's configuration from the next start on.
 * Android 10-11: the start window is disabled in the theme and MainActivity picks the dark or light
 * window theme itself (windowTheme) before its window exists.
 */
object AppNightMode {
    /** Call at process start and whenever the setting changes (the system ignores an unchanged mode). */
    fun apply(context: Context, mode: Int) {
        if (Build.VERSION.SDK_INT < 31) return
        val uiMode = context.getSystemService(UiModeManager::class.java) ?: return
        uiMode.setApplicationNightMode(
            when (mode) {
                1 -> UiModeManager.MODE_NIGHT_YES
                2 -> UiModeManager.MODE_NIGHT_NO
                else -> UiModeManager.MODE_NIGHT_AUTO
            }
        )
    }

    /** True if the chosen theme is dark right now. */
    fun isDark(context: Context, mode: Int): Boolean = when (mode) {
        1 -> true
        2 -> false
        else -> systemIsDark(context)
    }

    // With mode 0 the app night mode is "auto", so the configuration carries the system's mode
    private fun systemIsDark(context: Context): Boolean =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    fun windowTheme(dark: Boolean): Int = if (dark) R.style.Theme_Calliope_Dark else R.style.Theme_Calliope_Light
}

/** Applies the saved theme as early as possible in every process start. */
class CalliopeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppNightMode.apply(this, CalliopeSettings(this).themeMode)
    }
}
