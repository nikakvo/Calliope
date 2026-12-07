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
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PersistableBundle
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nikakvo.calliope.ttsservice.CalliopeCore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Schedules voice downloads so they continue when the app is closed. */
object DownloadScheduler {
    private const val TAG = "CalliopeDownload"
    const val MAX_ATTEMPTS = 30

    fun usesJobScheduler() = Build.VERSION.SDK_INT >= 34

    fun schedule(ctx: Context, t: DownloadTask, wifiOnly: Boolean) {
        if (usesJobScheduler()) scheduleJob(ctx, t, wifiOnly) else scheduleWork(ctx, t, wifiOnly)
    }

    @RequiresApi(34)
    private fun scheduleJob(ctx: Context, t: DownloadTask, wifiOnly: Boolean) {
        val js = ctx.getSystemService(JobScheduler::class.java)
        val info = JobInfo.Builder(Notifications.idFor(t.key), ComponentName(ctx, VoiceDownloadJobService::class.java))
            .setUserInitiated(true)
            .setRequiredNetworkType(if (wifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
            .setEstimatedNetworkBytes(t.total, 0)
            .setExtras(PersistableBundle().apply { putString("key", t.key) })
            .setBackoffCriteria(10_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .build()
        val r = js.schedule(info)
        Log.i(TAG, "user-initiated job for ${t.key}: ${if (r == JobScheduler.RESULT_SUCCESS) "scheduled" else "FAILED"}")
        if (r != JobScheduler.RESULT_SUCCESS) throw IllegalStateException("the system refused the download job")
    }

    private fun scheduleWork(ctx: Context, t: DownloadTask, wifiOnly: Boolean) {
        val req = OneTimeWorkRequestBuilder<VoiceDownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .setInputData(workDataOf("key" to t.key))
            .addTag("voice-download")
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("dl-${t.key}", ExistingWorkPolicy.REPLACE, req)
        Log.i(TAG, "work for ${t.key} enqueued")
    }

    fun cancel(ctx: Context, key: String) {
        if (usesJobScheduler()) ctx.getSystemService(JobScheduler::class.java).cancel(Notifications.idFor(key))
        else WorkManager.getInstance(ctx).cancelUniqueWork("dl-$key")
    }
}

/** Android 14+: user-initiated data transfer job with a progress notification. */
@RequiresApi(34)
class VoiceDownloadJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = ConcurrentHashMap<Int, Pair<Job, BooleanArray>>()

    override fun onStartJob(params: JobParameters): Boolean {
        val key = params.extras.getString("key") ?: return false
        val core = CalliopeCore.get(applicationContext)
        val center = core.downloads
        val id = params.jobId
        setNotification(params, id, Notifications.progress(this, center.states.value[key], key), JOB_END_NOTIFICATION_POLICY_REMOVE)
        val stop = BooleanArray(1)
        val job = scope.launch {
            var last = 0L
            val result = center.run(key, { stop[0] }) { s ->
                val now = SystemClock.elapsedRealtime()
                if (now - last >= 1000 || !s.active) {
                    last = now
                    try {
                        setNotification(params, id, Notifications.progress(this@VoiceDownloadJobService, s, key), JOB_END_NOTIFICATION_POLICY_REMOVE)
                        updateTransferredNetworkBytes(params, s.bytesDone, 0)
                    } catch (e: Exception) {
                        Log.w("CalliopeDownload", "notification update failed", e)
                    }
                }
            }
            running.remove(id)
            if (stop[0]) return@launch // onStopJob already answered the system
            val attempts = core.settings.prefs.getInt("dl_attempts_$key", 0)
            when (result) {
                is RunResult.Done -> {
                    core.settings.prefs.edit().remove("dl_attempts_$key").apply()
                    Notifications.finished(this@VoiceDownloadJobService, key, true, center.states.value[key]?.result ?: "done")
                    jobFinished(params, false)
                }
                is RunResult.Retry -> {
                    if (attempts + 1 >= DownloadScheduler.MAX_ATTEMPTS) {
                        center.giveUp(key, "gave up after ${attempts + 1} attempts: ${result.reason}")
                        Notifications.finished(this@VoiceDownloadJobService, key, false, result.reason)
                        jobFinished(params, false)
                    } else {
                        core.settings.prefs.edit().putInt("dl_attempts_$key", attempts + 1).apply()
                        jobFinished(params, true)
                    }
                }
                is RunResult.Failed -> {
                    core.settings.prefs.edit().remove("dl_attempts_$key").apply()
                    if (!center.isCancelled(key)) Notifications.finished(this@VoiceDownloadJobService, key, false, result.reason)
                    jobFinished(params, false)
                }
            }
        }
        running[id] = job to stop
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        val r = running.remove(params.jobId)
        r?.second?.set(0, true)
        val key = params.extras.getString("key")
        val byUser = params.stopReason == JobParameters.STOP_REASON_USER
        Log.i("CalliopeDownload", "job for $key stopped (reason ${params.stopReason}), ${if (byUser) "not " else ""}rescheduling")
        if (byUser && key != null) CalliopeCore.get(applicationContext).downloads.giveUp(key, "stopped by the user in the task manager")
        // Network lost / constraint gone: reschedule; the part files make it resume
        return !byUser && key != null && !CalliopeCore.get(applicationContext).downloads.isCancelled(key)
    }

    override fun onDestroy() {
        super.onDestroy()
    }
}

/** Below Android 14: WorkManager with a foreground (data sync) notification. */
class VoiceDownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val key = inputData.getString("key") ?: return Result.failure()
        val core = CalliopeCore.get(applicationContext)
        val center = core.downloads
        val id = Notifications.idFor(key)
        setForeground(ForegroundInfo(id, Notifications.progress(applicationContext, center.states.value[key], key), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
        var last = 0L
        val result = withContext(Dispatchers.IO) {
            center.run(key, { isStopped }) { s ->
                val now = SystemClock.elapsedRealtime()
                if (now - last >= 1000 || !s.active) {
                    last = now
                    setForegroundAsync(ForegroundInfo(id, Notifications.progress(applicationContext, s, key), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
                }
            }
        }
        return when (result) {
            is RunResult.Done -> {
                Notifications.finished(applicationContext, key, true, center.states.value[key]?.result ?: "done")
                Result.success()
            }
            is RunResult.Retry -> if (runAttemptCount + 1 >= DownloadScheduler.MAX_ATTEMPTS) {
                center.giveUp(key, "gave up after ${runAttemptCount + 1} attempts: ${result.reason}")
                Notifications.finished(applicationContext, key, false, result.reason)
                Result.failure()
            } else Result.retry()
            is RunResult.Failed -> {
                if (!center.isCancelled(key)) Notifications.finished(applicationContext, key, false, result.reason)
                Result.failure()
            }
        }
    }
}
