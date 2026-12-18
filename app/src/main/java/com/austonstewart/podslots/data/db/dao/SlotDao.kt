package com.austonstewart.podslots.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.austonstewart.podslots.data.db.entity.Episode
import com.austonstewart.podslots.data.db.entity.Slot
import com.austonstewart.podslots.data.db.entity.SlotQueueItem
import com.austonstewart.podslots.data.db.entity.SlotSubscription
import kotlinx.coroutines.flow.Flow

/** A queue entry joined with its episode and show data, in queue order. */
data class QueueEpisode(
    @Embedded val episode: Episode,
    val queueItemId: Long,
    val slotId: Long,
    val positionInQueue: Int,
    val showTitle: String,
    val showArtworkUrl: String?,
)

@Dao
interface SlotDao {

    @Query("SELECT * FROM slots ORDER BY sortOrder ASC")
    fun observeAll(): Flow<List<Slot>>

    @Query("SELECT * FROM slots ORDER BY sortOrder ASC")
    suspend fun getAll(): List<Slot>

    @Query("SELECT * FROM slots WHERE id = :id")
    suspend fun getById(id: Long): Slot?

    @Query("SELECT * FROM slots WHERE id = :id")
    fun observeById(id: Long): Flow<Slot?>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(slot: Slot): Long

    @Update
    suspend fun update(slot: Slot)

    @Delete
    suspend fun delete(slot: Slot)

    @Query("SELECT MIN(sortOrder) FROM slots")
    suspend fun minSortOrder(): Long?

    @Query("UPDATE slots SET exhausted = :exhausted WHERE id = :slotId")
    suspend fun setExhausted(slotId: Long, exhausted: Boolean)

    // ---- sources ----

    @Query("SELECT subscriptionId FROM slot_subscriptions WHERE slotId = :slotId")
    suspend fun getSourceIds(slotId: Long): List<Long>

    @Query("SELECT subscriptionId FROM slot_subscriptions WHERE slotId = :slotId")
    fun observeSourceIds(slotId: Long): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addSource(join: SlotSubscription)

    @Query("DELETE FROM slot_subscriptions WHERE slotId = :slotId")
    suspend fun clearSources(slotId: Long)

    /** All slot->subscription joins, for cross-slot regeneration (T4). */
    @Query("SELECT * FROM slot_subscriptions")
    suspend fun getAllJoins(): List<SlotSubscription>

    // ---- queue ----

    @Query("DELETE FROM slot_queue_items WHERE slotId = :slotId")
    suspend fun clearQueue(slotId: Long)

    @Insert
    suspend fun insertQueueItems(items: List<SlotQueueItem>)

    @Query("SELECT * FROM slot_queue_items WHERE slotId = :slotId ORDER BY positionInQueue ASC")
    suspend fun getQueue(slotId: Long): List<SlotQueueItem>

    @Query(
        "SELECT e.*, s.title AS showTitle, s.artworkUrl AS showArtworkUrl, " +
            "q.id AS queueItemId, q.slotId AS slotId, q.positionInQueue AS positionInQueue " +
            "FROM slot_queue_items q JOIN episodes e ON e.id = q.episodeId " +
            "JOIN subscriptions s ON s.id = e.subscriptionId " +
            "WHERE q.slotId = :slotId ORDER BY q.positionInQueue ASC",
    )
    suspend fun getQueueEpisodes(slotId: Long): List<QueueEpisode>

    @Transaction
    suspend fun replaceQueue(slotId: Long, episodeIds: List<Long>) {
        clearQueue(slotId)
        insertQueueItems(
            episodeIds.mapIndexed { index, episodeId ->
                SlotQueueItem(slotId = slotId, episodeId = episodeId, positionInQueue = index)
            },
        )
    }

    /** Which slots currently have :episodeId queued — for cross-slot completion (T4). */
    @Query("SELECT DISTINCT slotId FROM slot_queue_items WHERE episodeId = :episodeId")
    suspend fun getSlotIdsQueueing(episodeId: Long): List<Long>
}

@Dao
interface QueueViewDao {
    @Query(
        "SELECT e.*, s.title AS showTitle, s.artworkUrl AS showArtworkUrl, " +
            "q.id AS queueItemId, q.slotId AS slotId, q.positionInQueue AS positionInQueue " +
            "FROM slot_queue_items q JOIN episodes e ON e.id = q.episodeId " +
            "JOIN subscriptions s ON s.id = e.subscriptionId " +
            "ORDER BY q.slotId ASC, q.positionInQueue ASC",
    )
    fun observeAllQueueEpisodes(): Flow<List<QueueEpisode>>
}
