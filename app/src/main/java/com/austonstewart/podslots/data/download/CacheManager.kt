package com.austonstewart.podslots.data.download

import android.content.Context
import com.austonstewart.podslots.data.db.dao.EpisodeDao
import com.austonstewart.podslots.data.db.entity.DownloadStatus
import com.austonstewart.podslots.data.db.entity.Episode
import com.austonstewart.podslots.data.repo.SettingsRepository
import com.austonstewart.podslots.domain.CachePolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Owns the audio cache directory and enforces the MiB cap (PRD §5.9).
 */
class CacheManager(
    private val context: Context,
    private val episodeDao: EpisodeDao,
    private val settings: SettingsRepository,
) {
    /** Partial downloads land here and are renamed on completion. */
    private fun cacheDir(): File =
        File(context.filesDir, "audio").apply { mkdirs() }

    fun audioFile(episode: Episode): File = File(cacheDir(), "${episode.id}.audio")

    private fun tempFile(episode: Episode): File = File(cacheDir(), "${episode.id}.part")

    suspend fun downloadedBytes(): Long = episodeDao.downloadedBytes()

    suspend fun limitBytes(): Long = CachePolicy.bytesFromMiB(settings.current().cacheLimitMiB)

    /** True when used bytes >= cap (DC-7). */
    suspend fun isAtCap(): Boolean = downloadedBytes() >= limitBytes()

    /**
     * Evicts downloaded episodes until usage fits the limit (ST-1 enforcement on change,
     * and after every download). Order: completed → partially played → oldest unplayed (DC-4).
     */
    suspend fun enforce(): List<Long> {
        val limit = limitBytes()
        val downloaded = episodeDao.getDownloaded()
        val used = downloaded.sumOf { it.fileSizeBytes }
        if (used <= limit) return emptyList()
        val ids = CachePolicy.planEviction(
            downloaded.map { CacheEntry(it) },
            incomingBytes = 0,
            limitBytes = limit,
        )
        return evict(ids)
    }

    private fun CacheEntry(e: Episode) = com.austonstewart.podslots.domain.CacheEntry(
        id = e.id,
        fileSizeBytes = e.fileSizeBytes,
        downloadedAt = e.downloadedAt ?: 0L,
        completed = e.completed,
        positionMs = e.positionMs,
    )

    /** Deletes cached audio for the given episodes and marks them not-downloaded. */
    suspend fun evict(ids: List<Long>): List<Long> {
        for (id in ids) {
            val episode = episodeDao.getById(id) ?: continue
            withContext(Dispatchers.IO) {
                audioFile(episode).delete()
                tempFile(episode).delete()
            }
            episodeDao.markEvicted(id)
        }
        return ids
    }

    /** Deletes all cached audio for a subscription (Unsubscribe, PD-5). */
    suspend fun deleteAudioForSubscription(subscriptionId: Long) {
        val episodes = episodeDao.getBySubscription(subscriptionId)
        withContext(Dispatchers.IO) {
            episodes.forEach { episode ->
                audioFile(episode).delete()
                tempFile(episode).delete()
            }
        }
    }

    /**
     * Downloads one episode to the cache. Handles the oversized skip (DC-5), eviction to
     * make room (DC-4), progress reporting, and FAILED marking (DC-8).
     *
     * @param protectIds episodes that must not be evicted to make room (this run's
     *   downloads — bounds backlog churn; the newest content that fit is kept).
     * @return the outcome of the attempt.
     */
    suspend fun download(
        episode: Episode,
        protectIds: Set<Long> = emptySet(),
        onProgress: (Int) -> Unit = {},
    ): DownloadOutcome = withContext(Dispatchers.IO) {
        val limit = limitBytes()

        // 1. Resolve size up front (DC-5) with a HEAD request.
        val size = resolveSize(episode)
        if (size != null && CachePolicy.isOversized(size, limit)) {
            return@withContext DownloadOutcome.SKIPPED_OVERSIZED
        }

        // 2. Make room: evict per policy, protecting the episode being downloaded and
        //    this run's earlier downloads.
        val entries = episodeDao.getDownloaded().filter { it.id != episode.id }
        val needEviction = CachePolicy.planEviction(
            entries.map { CacheEntry(it) },
            incomingBytes = size ?: 0,
            limitBytes = limit,
        )
        if (needEviction.isNotEmpty()) {
            if (needEviction.any { it in protectIds }) {
                // Steady state: the cache is full of this run's newest downloads.
                return@withContext DownloadOutcome.CACHE_FULL
            }
            evict(needEviction)
        }

        // 3. Even without a known size, ensure headroom exists at all.
        val free = limit - episodeDao.downloadedBytes()
        if (size == null && free <= 0) return@withContext DownloadOutcome.CACHE_FULL

            // 4. Stream to a temp file, then atomically rename.
            episodeDao.setDownloadStatus(episode.id, DownloadStatus.DOWNLOADING)
            val temp = tempFile(episode)
            try {
                val request = okhttp3.Request.Builder()
                    .url(episode.enclosureUrl)
                    .header("User-Agent", com.austonstewart.podslots.data.network.Http.USER_AGENT)
                    .build()
                com.austonstewart.podslots.data.network.Http.client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw DownloadException("Download failed: HTTP ${response.code}")
                    }
                    val body = response.body ?: throw DownloadException("Empty download body")
                    val total = body.contentLength().takeIf { it > 0 } ?: size ?: -1L
                    var written = 0L
                    var lastReported = -1
                    body.byteStream().use { input ->
                        temp.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                written += read
                                if (total > 0) {
                                    val pct = (written * 100 / total).toInt()
                                    if (pct > lastReported + 4) {
                                        lastReported = pct
                                        onProgress(pct.coerceIn(0, 100))
                                    }
                                }
                            }
                        }
                    }
                }
                if (temp.length() <= 0) throw DownloadException("Downloaded file is empty")
                if (temp.length() > limit) {
                    // Size only known after streaming (no content-length): cannot keep (DC-5).
                    temp.delete()
                    episodeDao.setDownloadStatus(episode.id, DownloadStatus.NOT_DOWNLOADED)
                    return@withContext DownloadOutcome.SKIPPED_OVERSIZED
                }
                val target = audioFile(episode)
                temp.renameTo(target).let { if (!it) temp.copyTo(target, overwrite = true) }
                temp.delete()
                episodeDao.markDownloaded(episode.id, target.length(), System.currentTimeMillis())
                onProgress(100)
                // Making room may have freed more than needed; the next download/fetch enforces.
                enforce()
                DownloadOutcome.DOWNLOADED
            } catch (e: Exception) {
                temp.delete()
                episodeDao.setDownloadStatus(episode.id, DownloadStatus.FAILED)
                throw e
            }
        }

    private fun resolveSize(episode: Episode): Long? = try {
        val request = okhttp3.Request.Builder()
            .url(episode.enclosureUrl)
            .header("User-Agent", com.austonstewart.podslots.data.network.Http.USER_AGENT)
            .head()
            .build()
        com.austonstewart.podslots.data.network.Http.client.newCall(request).execute().use { response ->
            if (response.isSuccessful) {
                response.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0 }
            } else {
                null
            }
        }
    } catch (_: Exception) {
        null
    }
}

class DownloadException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Result of a single download attempt (PRD §5.9). */
enum class DownloadOutcome {
    DOWNLOADED,
    /** DC-5: larger than the entire cache limit; skipped. */
    SKIPPED_OVERSIZED,
    /** Cache is full of this run's protected downloads; stop the auto loop. */
    CACHE_FULL,
}
