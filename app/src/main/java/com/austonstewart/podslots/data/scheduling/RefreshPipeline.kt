package com.austonstewart.podslots.data.scheduling

import com.austonstewart.podslots.data.download.CacheManager
import com.austonstewart.podslots.data.db.dao.EpisodeDao
import com.austonstewart.podslots.data.repo.SettingsRepository
import com.austonstewart.podslots.data.repo.SubscriptionRepository
import com.austonstewart.podslots.data.repo.SlotRepository

data class PipelineResult(
    val feedsSucceeded: Int,
    val feedsFailed: Int,
    val episodesDownloaded: Int,
    val episodesSkipped: Int,
    val downloadsDeferred: Boolean,
)

/**
 * The full refresh pipeline (PRD §5.10): fetch all feeds → download new episodes per
 * policy → regenerate every Slot's queue. Runs at the scheduled time (T1) and via
 * Settings → Refresh Now (T2), in foreground or background.
 */
class RefreshPipeline(
    private val subscriptionRepository: SubscriptionRepository,
    private val episodeDao: EpisodeDao,
    private val slotRepository: SlotRepository,
    private val cacheManager: CacheManager,
    private val settingsRepository: SettingsRepository,
    private val connectivity: ConnectivityChecker,
) {

    suspend fun run(onStage: suspend (String) -> Unit = {}): PipelineResult {
        // RF-1: fetch all subscription feeds (metadata + episode lists).
        onStage("Refreshing feeds…")
        val refresh = subscriptionRepository.refreshAll()

        // RF-2: download all new episodes per §5.9 (newest-first, cache cap, cellular policy).
        onStage("Downloading new episodes…")
        var downloaded = 0
        var skipped = 0
        var deferred = false
        val cellularAllowed = settingsRepository.current().cellularDownloadsEnabled
        if (!connectivity.canDownloadNow(cellularAllowed)) {
            deferred = true // DC-6: transfers deferred until WiFi; metadata still refreshed
        } else {
            val candidates = episodeDao.getNeverDownloadedNewestFirst() // strict newest wins (DC-3)
            val downloadedThisRun = HashSet<Long>()
            loop@ for (episode in candidates) {
                try {
                    when (cacheManager.download(episode, protectIds = downloadedThisRun)) {
                        com.austonstewart.podslots.data.download.DownloadOutcome.DOWNLOADED -> {
                            downloaded++
                            downloadedThisRun.add(episode.id)
                        }
                        // DC-5 oversized skip; retried at a later fetch if the limit changes.
                        com.austonstewart.podslots.data.download.DownloadOutcome.SKIPPED_OVERSIZED -> skipped++
                        // Cache full of this run's newest downloads — steady state reached.
                        com.austonstewart.podslots.data.download.DownloadOutcome.CACHE_FULL -> break@loop
                    }
                } catch (_: Exception) {
                    skipped++ // DC-8: marked FAILED; retried at next fetch
                }
            }
        }

        // RF-3: regenerate every Slot's queue from what is now available (T1).
        onStage("Rebuilding playlists…")
        slotRepository.regenerateAll()

        return PipelineResult(
            feedsSucceeded = refresh.succeeded,
            feedsFailed = refresh.failed,
            episodesDownloaded = downloaded,
            episodesSkipped = skipped,
            downloadsDeferred = deferred,
        )
    }
}
