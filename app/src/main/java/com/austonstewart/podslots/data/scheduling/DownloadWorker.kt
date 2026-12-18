package com.austonstewart.podslots.data.scheduling

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.austonstewart.podslots.PodslotsApplication
import com.austonstewart.podslots.data.db.entity.DownloadStatus

/**
 * Downloads one episode's audio into the cache (PRD §5.9). Used for manual downloads
 * (PD-3) and for auto downloads deferred by the cellular policy (DC-6). After a
 * successful *auto* download, all queues regenerate so fresh content becomes available.
 */
class DownloadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as PodslotsApplication).container
        val episodeId = inputData.getLong(KEY_EPISODE_ID, -1)
        if (episodeId <= 0) return Result.failure()
        val episode = container.episodeDao.getById(episodeId) ?: return Result.failure()
        if (episode.downloadStatus == DownloadStatus.DOWNLOADED) {
            return Result.success()
        }
        val auto = inputData.getBoolean(KEY_AUTO, false)
        return try {
            val outcome = container.cacheManager.download(episode) { progress ->
                setProgressAsync(
                    androidx.work.Data.Builder().putInt(KEY_PROGRESS, progress).build(),
                )
            }
            if (outcome == com.austonstewart.podslots.data.download.DownloadOutcome.DOWNLOADED && auto) {
                container.slotRepository.regenerateAll()
            }
            Result.success()
        } catch (e: Exception) {
            container.episodeDao.setDownloadStatus(episodeId, DownloadStatus.FAILED)
            Result.failure(
                androidx.work.Data.Builder()
                    .putString(KEY_ERROR, e.message ?: "Download failed")
                    .build(),
            )
        }
    }

    companion object {
        const val KEY_EPISODE_ID = "episodeId"
        const val KEY_AUTO = "auto"
        const val KEY_PROGRESS = "progress"
        const val KEY_ERROR = "error"
        const val TAG_DOWNLOAD = "download"
        const val TAG_EPISODE_PREFIX = "episode-"
    }
}
