package com.austonstewart.podslots.data.repo

import com.austonstewart.podslots.data.db.dao.EpisodeDao
import com.austonstewart.podslots.data.db.entity.DownloadStatus
import com.austonstewart.podslots.data.db.entity.Episode
import com.austonstewart.podslots.data.download.CacheManager
import com.austonstewart.podslots.domain.CachePolicy
import kotlinx.coroutines.flow.Flow

/** Raised when a manual download is blocked (DC-7). */
class ManualDownloadBlockedException(message: String) : Exception(message)

/**
 * Episode access, manual download scheduling and playback-state persistence.
 */
class EpisodeRepository(
    private val episodeDao: EpisodeDao,
    private val cacheManager: CacheManager,
) {

    fun observeBySubscription(subscriptionId: Long): Flow<List<Episode>> =
        episodeDao.observeBySubscription(subscriptionId)

    suspend fun getById(episodeId: Long): Episode? = episodeDao.getById(episodeId)

    suspend fun getByIds(ids: List<Long>): List<Episode> = episodeDao.getByIds(ids)

    fun observeDownloadedBytes(): Flow<Long> = episodeDao.observeDownloadedBytes()

    /**
     * PD-3: manual download with visible progress. Blocked with an explanatory message
     * when the cache is at its cap (DC-7). The download itself runs in a worker, which
     * also enforces the oversized skip (DC-5).
     */
    suspend fun requestManualDownload(episodeId: Long): Episode {
        val episode = episodeDao.getById(episodeId)
            ?: throw ManualDownloadBlockedException("Episode not found")
        if (episode.downloadStatus == DownloadStatus.DOWNLOADING ||
            episode.downloadStatus == DownloadStatus.QUEUED
        ) {
            return episode
        }
        if (episode.downloadStatus != DownloadStatus.DOWNLOADED && cacheManager.isAtCap()) {
            throw ManualDownloadBlockedException(
                "Cache is at its limit. Increase the cache size in Settings or free up space.",
            )
        }
        return episode
    }

    /** Persists the global playback position (PL-5). */
    suspend fun savePosition(episodeId: Long, positionMs: Long) {
        episodeDao.setPosition(episodeId, positionMs)
    }

    /** Marks completion (≥90% or natural end) globally per episode (PRD §3, PD-4). */
    suspend fun markCompletedIfThreshold(episodeId: Long, positionMs: Long, durationSec: Long, reachedEnd: Boolean): Boolean {
        val episode = episodeDao.getById(episodeId) ?: return false
        if (episode.completed) return false
        if (CachePolicy.isCompleted(positionMs, durationSec, reachedEnd)) {
            episodeDao.setCompleted(episodeId, true)
            return true
        }
        return false
    }
}
