package com.austonstewart.podslots.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.austonstewart.podslots.data.db.entity.DownloadStatus
import com.austonstewart.podslots.data.db.entity.Episode
import kotlinx.coroutines.flow.Flow

@Dao
interface EpisodeDao {

    @Query("SELECT * FROM episodes WHERE subscriptionId = :subscriptionId ORDER BY pubDate DESC")
    fun observeBySubscription(subscriptionId: Long): Flow<List<Episode>>

    @Query("SELECT * FROM episodes WHERE subscriptionId = :subscriptionId ORDER BY pubDate DESC")
    suspend fun getBySubscription(subscriptionId: Long): List<Episode>

    @Query("SELECT * FROM episodes WHERE id = :id")
    suspend fun getById(id: Long): Episode?

    @Query("SELECT * FROM episodes WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<Episode>

    @Query("SELECT * FROM episodes WHERE guid = :guid")
    suspend fun findByGuid(guid: String): Episode?

    @Insert
    suspend fun insertAll(episodes: List<Episode>): List<Long>

    @Update
    suspend fun update(episode: Episode)

    @Update
    suspend fun updateAll(episodes: List<Episode>)

    /** Candidate pool for queue selection: fully downloaded and not completed, newest-first (PG-1).
     *  Episodes without a known duration are excluded — they break the duration-budget math. */
    @Query(
        "SELECT * FROM episodes WHERE subscriptionId IN (:subscriptionIds) " +
            "AND downloadStatus = 'DOWNLOADED' AND completed = 0 AND durationSec > 0 " +
            "ORDER BY pubDate DESC",
    )
    suspend fun getEligiblePool(subscriptionIds: List<Long>): List<Episode>

    /** All cached episodes, for cache accounting/eviction (DC-4). */
    @Query("SELECT * FROM episodes WHERE downloadStatus = 'DOWNLOADED'")
    suspend fun getDownloaded(): List<Episode>

    @Query("SELECT COALESCE(SUM(fileSizeBytes), 0) FROM episodes WHERE downloadStatus = 'DOWNLOADED'")
    suspend fun downloadedBytes(): Long

    @Query("SELECT COALESCE(SUM(fileSizeBytes), 0) FROM episodes WHERE downloadStatus = 'DOWNLOADED'")
    fun observeDownloadedBytes(): Flow<Long>

    /** Episodes eligible for automatic download: never-downloaded or previously failed
     *  (DC-8 retry at fetch), newest-first across all subscriptions (DC-3). */
    @Query(
        "SELECT * FROM episodes WHERE downloadStatus IN ('NOT_DOWNLOADED', 'FAILED') " +
            "AND downloadedAt IS NULL ORDER BY pubDate DESC",
    )
    suspend fun getNeverDownloadedNewestFirst(): List<Episode>

    /** DC-8: sweep interrupts (process kill mid-download) into the retryable state. */
    @Query("UPDATE episodes SET downloadStatus = 'FAILED' WHERE downloadStatus IN ('DOWNLOADING', 'QUEUED')")
    suspend fun sweepInterruptedDownloads()

    @Query("UPDATE episodes SET downloadStatus = :status WHERE id = :id")
    suspend fun setDownloadStatus(id: Long, status: DownloadStatus)

    @Query(
        "UPDATE episodes SET downloadStatus = 'DOWNLOADED', fileSizeBytes = :fileSizeBytes, " +
            "downloadedAt = :downloadedAt WHERE id = :id",
    )
    suspend fun markDownloaded(id: Long, fileSizeBytes: Long, downloadedAt: Long)

    @Query(
        "UPDATE episodes SET downloadStatus = 'NOT_DOWNLOADED', fileSizeBytes = 0 WHERE id = :id",
    )
    suspend fun markEvicted(id: Long)

    @Query(
        "UPDATE episodes SET downloadStatus = 'NOT_DOWNLOADED', fileSizeBytes = 0, " +
            "downloadedAt = NULL WHERE id = :id",
    )
    suspend fun markDownloadReset(id: Long)

    @Query("UPDATE episodes SET positionMs = :positionMs WHERE id = :id")
    suspend fun setPosition(id: Long, positionMs: Long)

    @Query("UPDATE episodes SET completed = :completed WHERE id = :id")
    suspend fun setCompleted(id: Long, completed: Boolean)

    @Query("SELECT COUNT(*) FROM episodes WHERE subscriptionId = :subscriptionId")
    suspend fun countForSubscription(subscriptionId: Long): Int
}
