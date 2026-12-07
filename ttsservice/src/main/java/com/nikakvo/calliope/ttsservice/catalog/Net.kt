// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

enum class NetState { NONE, METERED, UNMETERED }

object Net {
    fun state(ctx: Context): NetState {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return NetState.NONE
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return NetState.NONE
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return NetState.NONE
        return if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) NetState.UNMETERED else NetState.METERED
    }

    /** Whether voice downloads may run now under the "Wi-Fi only" setting. */
    fun downloadAllowed(ctx: Context, wifiOnly: Boolean): Boolean = when (state(ctx)) {
        NetState.NONE -> false
        NetState.METERED -> !wifiOnly
        NetState.UNMETERED -> true
    }
}
