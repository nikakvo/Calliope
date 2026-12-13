// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.nikakvo.calliope.ttsservice.R
import java.util.Locale

object Notifications {
    private const val CH_DOWNLOADS = "downloads"
    private const val CH_UPDATES = "updates"
    private const val CH_APP = "app_updates"
    const val UPDATES_ID = 2
    const val APP_UPDATE_ID = 3
    /** Intent extra: open the app on the app update card (Settings). */
    const val EXTRA_SHOW_APP_UPDATE = "show_app_update"

    fun idFor(key: String): Int = 10_000 + (key.hashCode() and 0x7fffff)

    private fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)

    fun ensureChannels(ctx: Context) {
        val nm = nm(ctx)
        nm.createNotificationChannel(
            NotificationChannel(CH_DOWNLOADS, "Voice downloads", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Progress of voice downloads" },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_UPDATES, "Voice updates", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "New versions of installed voices" },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_APP, "App updates", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "A new Calliope release on GitHub" },
        )
    }

    private fun openApp(ctx: Context): PendingIntent? {
        val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            ?: return null
        return PendingIntent.getActivity(ctx, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun mb(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)

    /** Progress notification with the real byte counts of [s] (indeterminate only before the first byte). */
    fun progress(ctx: Context, s: DownloadState?, key: String): Notification {
        ensureChannels(ctx)
        val b = Notification.Builder(ctx, CH_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat_calliope)
            .setContentTitle(if (s?.isUpdate == true) "Updating $key" else "Downloading $key")
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(openApp(ctx))
        if (s == null || s.bytesTotal <= 0) {
            b.setProgress(0, 0, true).setContentText("Starting")
        } else {
            val pct = (s.bytesDone * 1000 / s.bytesTotal).toInt()
            val text = when (s.phase) {
                DlPhase.WAITING_NETWORK -> "${s.error ?: "Waiting for network"} - ${mb(s.bytesDone)} of ${mb(s.bytesTotal)}"
                DlPhase.VERIFYING -> "Checking files - ${mb(s.bytesDone)} of ${mb(s.bytesTotal)}"
                DlPhase.INSTALLING -> "Installing"
                else -> "${mb(s.bytesDone)} of ${mb(s.bytesTotal)}"
            }
            b.setProgress(1000, pct, s.phase == DlPhase.INSTALLING).setContentText(text)
        }
        return b.build()
    }

    fun finished(ctx: Context, key: String, ok: Boolean, text: String) {
        ensureChannels(ctx)
        val n = Notification.Builder(ctx, CH_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat_calliope)
            .setContentTitle(if (ok) "$key: $text" else "$key: download failed")
            .setContentText(if (ok) "Ready to use" else text)
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx))
            .build()
        try { nm(ctx).notify(idFor(key) + 1, n) } catch (_: SecurityException) {}
    }

    fun cancelProgress(ctx: Context, key: String) = nm(ctx).cancel(idFor(key))

    /** "Calliope X is available": tap opens the app (the update card), the action opens the release page. */
    fun appUpdateAvailable(ctx: Context, r: AppRelease) {
        ensureChannels(ctx)
        val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)?.putExtra(EXTRA_SHOW_APP_UPDATE, true)
        val openPi = open?.let { PendingIntent.getActivity(ctx, 1, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        val page = PendingIntent.getActivity(
            ctx, 2, Intent(Intent.ACTION_VIEW, android.net.Uri.parse(r.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(ctx, CH_APP)
            .setSmallIcon(R.drawable.ic_stat_calliope)
            .setContentTitle("Calliope ${r.version} is available")
            .setContentText("Tap to see what is new")
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .addAction(Notification.Action.Builder(null, "Open release page", page).build())
            .build()
        try { nm(ctx).notify(APP_UPDATE_ID, n) } catch (_: SecurityException) {}
    }

    fun updatesAvailable(ctx: Context, count: Int, names: List<String>) {
        ensureChannels(ctx)
        val n = Notification.Builder(ctx, CH_UPDATES)
            .setSmallIcon(R.drawable.ic_stat_calliope)
            .setContentTitle(if (count == 1) "Voice update available" else "$count voice updates available")
            .setContentText(names.take(4).joinToString(", "))
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx))
            .build()
        try { nm(ctx).notify(UPDATES_ID, n) } catch (_: SecurityException) {}
    }
}
