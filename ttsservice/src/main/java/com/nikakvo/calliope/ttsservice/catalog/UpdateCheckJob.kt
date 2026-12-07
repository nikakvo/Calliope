// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.ttsservice.catalog

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import com.nikakvo.calliope.ttsservice.CalliopeCore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Periodic update check of the voice repo (JobScheduler, all Android versions). */
class UpdateCheckJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val core = CalliopeCore.get(applicationContext)
        job = scope.launch {
            try {
                val list = core.catalog.autoCheck()
                val seen = core.settings.prefs.getStringSet("notified_updates", emptySet()) ?: emptySet()
                val ids = list.map { "${it.installedKey}:${it.catalog?.model?.md5}:${it.catalog?.config?.md5}:${it.catalog?.card?.md5}" }.toSet()
                // Notify once per new set of updates, not on every check
                if (list.isNotEmpty() && !seen.containsAll(ids)) {
                    Notifications.updatesAvailable(applicationContext, list.size, list.map { it.installedKey })
                    core.settings.prefs.edit().putStringSet("notified_updates", ids).apply()
                }
                jobFinished(params, false)
            } catch (e: Exception) {
                Log.w(TAG, "update check failed: ${e.message}")
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return false
    }

    companion object {
        private const val TAG = "CalliopeCatalog"
        private const val JOB_ID = 1

        /** (Re)schedules or cancels the periodic check after a settings change. */
        fun sync(ctx: Context) {
            val s = CalliopeCore.get(ctx).settings
            val js = ctx.getSystemService(JobScheduler::class.java)
            if (!s.autoCheck) {
                js.cancel(JOB_ID)
                Log.i(TAG, "auto check off")
                return
            }
            val interval = s.checkIntervalHours * 3_600_000L
            val net = if (s.wifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY
            val cur = js.getPendingJob(JOB_ID)
            if (cur != null && cur.intervalMillis == interval && cur.networkType == net) return
            val info = JobInfo.Builder(JOB_ID, ComponentName(ctx, UpdateCheckJob::class.java))
                .setPeriodic(interval, interval / 4)
                .setRequiredNetworkType(net)
                .setPersisted(true)
                .build()
            val r = js.schedule(info)
            Log.i(TAG, "auto check every ${s.checkIntervalHours} h: ${if (r == JobScheduler.RESULT_SUCCESS) "scheduled" else "FAILED"}")
        }
    }
}
