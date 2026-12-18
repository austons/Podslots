package com.austonstewart.podslots.data.scheduling

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * WorkManager scheduling entry points: the daily refresh (RF-4) and manual episode
 * downloads with the cellular policy applied as a network constraint (DC-6).
 */
class WorkScheduler(private val context: Context) {

    private fun workManager(): WorkManager = WorkManager.getInstance(context)

    /**
     * Schedules the daily pipeline at [minutesOfDay] local wall-clock time (ST-3).
     * Flexible periodic scheduling with a full-period flex window: the run occurs at the
     * chosen time, or at the next wake when the device is off/asleep; one catch-up run
     * maximum (RF-4). Re-scheduling with a new time replaces the previous request.
     */
    fun scheduleDailyRefresh(minutesOfDay: Int) {
        val now = Calendar.getInstance()
        val target = now.clone() as Calendar
        target.set(Calendar.HOUR_OF_DAY, minutesOfDay / 60)
        target.set(Calendar.MINUTE, minutesOfDay % 60)
        target.set(Calendar.SECOND, 0)
        target.set(Calendar.MILLISECOND, 0)
        if (!target.after(now)) target.add(Calendar.DAY_OF_YEAR, 1)
        val initialDelay = target.timeInMillis - now.timeInMillis

        val request = PeriodicWorkRequestBuilder<RefreshWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(initialDelay, TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.MINUTES)
            .build()

        workManager().enqueueUniquePeriodicWork(
            RefreshWorker.UNIQUE_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    /**
     * Enqueues a manual (PD-3) or deferred-auto download for one episode. When cellular
     * downloads are off, the UNMETERED constraint defers the transfer until WiFi (DC-6).
     * Downloads are chained sequentially so cache eviction stays consistent.
     */
    fun enqueueDownload(episodeId: Long, auto: Boolean, cellularAllowed: Boolean) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(
                Data.Builder()
                    .putLong(DownloadWorker.KEY_EPISODE_ID, episodeId)
                    .putBoolean(DownloadWorker.KEY_AUTO, auto)
                    .build(),
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(
                        if (cellularAllowed) NetworkType.CONNECTED else NetworkType.UNMETERED,
                    )
                    .build(),
            )
            .addTag(DownloadWorker.TAG_DOWNLOAD)
            .addTag(DownloadWorker.TAG_EPISODE_PREFIX + episodeId)
            .build()

        workManager().beginUniqueWork(
            DOWNLOAD_QUEUE,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request,
        ).enqueue()
    }

    fun cancelDownload(episodeId: Long) {
        workManager().cancelAllWorkByTag(DownloadWorker.TAG_EPISODE_PREFIX + episodeId)
    }

    companion object {
        private const val DOWNLOAD_QUEUE = "download-queue"
    }
}
