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

/**
 * Periodic background checks (JobScheduler, all Android versions): the voice repo
 * (job 1, interval and network from the settings) and new Calliope releases on GitHub
 * (job 3, daily, any network: the answer is a few KB).
 */
class UpdateCheckJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val core = CalliopeCore.get(applicationContext)
        job = scope.launch {
            try {
                if (params.jobId == APP_JOB_ID) {
                    core.appUpdates.checkInBackground()
                } else {
                    val list = core.catalog.autoCheck()
                    val seen = core.settings.prefs.getStringSet("notified_updates", emptySet()) ?: emptySet()
                    val ids = list.map { "${it.installedKey}:${it.catalog?.model?.md5}:${it.catalog?.config?.md5}:${it.catalog?.card?.md5}" }.toSet()
                    // Notify once per new set of updates, not on every check
                    if (list.isNotEmpty() && !seen.containsAll(ids)) {
                        Notifications.updatesAvailable(applicationContext, list.size, list.map { it.installedKey })
                        core.settings.prefs.edit().putStringSet("notified_updates", ids).apply()
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "check ${params.jobId} failed: ${e.message}")
            }
            jobFinished(params, false)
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
        private const val APP_JOB_ID = 3
        private const val DAY_MS = 24 * 3_600_000L

        /** (Re)schedules or cancels the periodic checks after a settings change. */
        fun sync(ctx: Context) {
            val s = CalliopeCore.get(ctx).settings
            val js = ctx.getSystemService(JobScheduler::class.java)
            schedule(ctx, js, JOB_ID, s.autoCheck, s.checkIntervalHours * 3_600_000L,
                if (s.wifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
            schedule(ctx, js, APP_JOB_ID, s.appUpdateCheck, DAY_MS, JobInfo.NETWORK_TYPE_ANY)
        }

        private fun schedule(ctx: Context, js: JobScheduler, id: Int, on: Boolean, interval: Long, net: Int) {
            if (!on) {
                js.cancel(id)
                Log.i(TAG, "check $id off")
                return
            }
            val cur = js.getPendingJob(id)
            if (cur != null && cur.intervalMillis == interval && cur.networkType == net) return
            val info = JobInfo.Builder(id, ComponentName(ctx, UpdateCheckJob::class.java))
                .setPeriodic(interval, interval / 4)
                .setRequiredNetworkType(net)
                .setPersisted(true)
                .build()
            val r = js.schedule(info)
            Log.i(TAG, "check $id every ${interval / 3_600_000L} h: ${if (r == JobScheduler.RESULT_SUCCESS) "scheduled" else "FAILED"}")
        }
    }
}
