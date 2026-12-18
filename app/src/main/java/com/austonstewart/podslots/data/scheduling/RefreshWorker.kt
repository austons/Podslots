package com.austonstewart.podslots.data.scheduling

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import com.austonstewart.podslots.PodslotsApplication

/**
 * The daily scheduled refresh (RF-4): fetch → download → regenerate, whether the app is
 * in the foreground or background. Runs at the next wake if the device is off/asleep at
 * the scheduled time; missed runs are not queued more than once. Also used by
 * Settings → Refresh Now (T2 / ST-4).
 */
class RefreshWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as PodslotsApplication).container
        return try {
            val result = container.refreshPipeline.run { stage ->
                setProgress(Data.Builder().putString(KEY_STAGE, stage).build())
            }
            val summary = buildString {
                append("${result.feedsSucceeded} feed(s) refreshed")
                if (result.feedsFailed > 0) append(", ${result.feedsFailed} failed")
                when {
                    result.downloadsDeferred -> append(" · downloads deferred until WiFi")
                    result.episodesDownloaded > 0 -> append(" · ${result.episodesDownloaded} new episode(s)")
                }
            }
            Result.success(Data.Builder().putString(KEY_SUMMARY, summary).build())
        } catch (_: Exception) {
            // RF-5 tolerance: individual failures are handled inside the pipeline; a total
            // failure retries at the next scheduled run (no backed-up runs).
            Result.failure()
        }
    }

    companion object {
        const val UNIQUE_NAME = "daily-refresh"
        const val UNIQUE_NOW = "refresh-now"
        const val TAG_REFRESH_NOW = "refresh-now"
        const val KEY_STAGE = "stage"
        const val KEY_SUMMARY = "summary"
    }
}
