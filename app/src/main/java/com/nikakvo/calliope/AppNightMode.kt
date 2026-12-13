// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import android.app.Activity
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
 * The manifest theme is dark only (Dark is the default, and nothing of the app runs before the first
 * start window after a new install).
 * Android 13+: SplashScreen.setSplashScreenTheme() stores the splash theme for the chosen setting
 * (Dark, Light, or DayNight for System, which the system resolves at each start).
 * Android 12 / 12L: no per-app splash theme API exists, so the splash stays dark; a Light user may see
 * a short dark splash (accepted platform limit).
 * Android 12+: the app night mode (UiModeManager.setApplicationNightMode) keeps the app configuration,
 * and with it system-drawn parts of the app, in the chosen mode.
 * Android 10-11: the start window is disabled in the theme and MainActivity picks the dark or light
 * window theme itself (windowTheme) before its window exists.
 */
object AppNightMode {
    /** Call at process start and whenever the setting changes (the system ignores an unchanged mode). */
    fun apply(context: Context, mode: Int) {
        if (Build.VERSION.SDK_INT >= 33 && context is Activity) {
            context.splashScreen.setSplashScreenTheme(splashTheme(mode))
        }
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

    private fun splashTheme(mode: Int): Int = when (mode) {
        1 -> R.style.Theme_Calliope_Splash_Dark
        2 -> R.style.Theme_Calliope_Splash_Light
        else -> R.style.Theme_Calliope_Splash_DayNight
    }

    fun windowTheme(dark: Boolean): Int = if (dark) R.style.Theme_Calliope_Dark else R.style.Theme_Calliope_Light
}

/** Applies the saved theme as early as possible in every process start. */
class CalliopeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppNightMode.apply(this, CalliopeSettings(this).themeMode)
    }
}
