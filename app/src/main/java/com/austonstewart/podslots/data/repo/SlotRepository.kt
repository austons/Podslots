package com.austonstewart.podslots.data.repo

import com.austonstewart.podslots.data.db.dao.EpisodeDao
import com.austonstewart.podslots.data.db.dao.QueueEpisode
import com.austonstewart.podslots.data.db.dao.QueueViewDao
import com.austonstewart.podslots.data.db.dao.SlotDao
import com.austonstewart.podslots.data.db.entity.Slot
import com.austonstewart.podslots.data.db.entity.SlotSubscription
import com.austonstewart.podslots.data.db.entity.Subscription
import com.austonstewart.podslots.domain.QueueSelector
import com.austonstewart.podslots.domain.SelectableEpisode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** Everything a Slot card needs to render (PRD §5.1). */
data class SlotCard(
    val slot: Slot,
    val queue: List<QueueEpisode>,
    val actualDurationSec: Long = queue.sumOf { it.episode.durationSec },
)

/**
 * Slot CRUD and queue regeneration — owns triggers T3–T6 (PRD §3, §5.2, §5.3).
 */
class SlotRepository(
    private val slotDao: SlotDao,
    private val episodeDao: EpisodeDao,
    private val queueViewDao: QueueViewDao,
) {

    /** Slots with their ordered queues, reactive. */
    fun observeSlotCards(): Flow<List<SlotCard>> =
        combine(slotDao.observeAll(), queueViewDao.observeAllQueueEpisodes()) { slots, queueEpisodes ->
            val bySlot = queueEpisodes.groupBy { it.slotId }
            slots.map { slot ->
                val queue = bySlot[slot.id].orEmpty().sortedBy { it.positionInQueue }
                SlotCard(slot, queue)
            }
        }

    fun observeSlot(slotId: Long): Flow<Slot?> = slotDao.observeById(slotId)

    suspend fun getSlot(slotId: Long): Slot? = slotDao.getById(slotId)

    suspend fun getQueue(slotId: Long): List<QueueEpisode> = slotDao.getQueueEpisodes(slotId)

    // ---------- Creation & editing (§5.2) ----------

    /** SE-2: saving a new Slot generates its queue immediately (T6). */
    suspend fun createSlot(
        title: String,
        targetDurationSec: Long,
        sourceIds: List<Long>,
        colorIndex: Int = 0, // SlotPalette default
    ): Long {
        val sortOrder = (slotDao.minSortOrder() ?: 0L) - 1L // prepend: newest-first (SL-1)
        val slotId = slotDao.insert(
            Slot(
                title = title,
                targetDurationSec = targetDurationSec,
                createdAt = System.currentTimeMillis(),
                sortOrder = sortOrder,
                colorIndex = colorIndex,
            ),
        )
        setSources(slotId, sourceIds)
        regenerate(slotId) // T6
        return slotId
    }

    /**
     * SE-3: source/duration changes regenerate the queue on save (T5); title-only or
     * color-only changes do not.
     */
    suspend fun updateSlot(
        slotId: Long,
        title: String,
        targetDurationSec: Long,
        sourceIds: List<Long>,
        colorIndex: Int = 0, // SlotPalette default
    ) {
        val slot = slotDao.getById(slotId) ?: return
        val oldSources = slotDao.getSourceIds(slotId).toSet()
        val newSources = sourceIds.toSet()
        val durationChanged = slot.targetDurationSec != targetDurationSec
        val sourcesChanged = oldSources != newSources
        slotDao.update(
            slot.copy(
                title = title,
                targetDurationSec = targetDurationSec,
                colorIndex = colorIndex,
            ),
        )
        if (sourcesChanged) setSources(slotId, sourceIds)
        if (durationChanged || sourcesChanged) regenerate(slotId) // T5
    }

    private suspend fun setSources(slotId: Long, sourceIds: List<Long>) {
        slotDao.clearSources(slotId)
        sourceIds.forEach { slotDao.addSource(SlotSubscription(slotId, it)) }
    }

    /** SE-4: delete removes the Slot and its queue; downloads stay subject to eviction. */
    suspend fun deleteSlot(slotId: Long) {
        slotDao.getById(slotId)?.let { slotDao.delete(it) }
    }

    // ---------- Reordering (SL-1) ----------

    /** Persists a manual drag reorder. */
    suspend fun reorder(orderedIds: List<Long>) {
        var order = 0L
        for (id in orderedIds) {
            slotDao.getById(id)?.let { slotDao.update(it.copy(sortOrder = ++order)) }
        }
    }

    // ---------- Regeneration (§5.3) ----------

    /**
     * Rebuilds one Slot's queue from the eligible pool (T3 refill / T5 edit / T6 create).
     * Local only — no network fetch (A-5).
     */
    suspend fun regenerate(slotId: Long) {
        val slot = slotDao.getById(slotId) ?: return
        val sourceIds = slotDao.getSourceIds(slotId)
        val pool = if (sourceIds.isEmpty()) {
            emptyList()
        } else {
            episodeDao.getEligiblePool(sourceIds)
        }
        val selectable = pool.map { SelectableEpisode(it.id, it.durationSec, it.pubDate) }
        val selected = QueueSelector.selectQueue(selectable, slot.targetDurationSec)
        slotDao.replaceQueue(slotId, selected.map { it.id })
        slotDao.setExhausted(slotId, exhausted = false)
    }

    /** RF-3: regenerate every Slot (T1/T2). */
    suspend fun regenerateAll() {
        for (slot in slotDao.getAll()) {
            regenerate(slot.id)
        }
    }

    // ---------- Completion (T4) ----------

    /**
     * An episode completed: remove it from every other Slot's queue and regenerate those
     * Slots immediately (T4, acceptance #7).
     */
    suspend fun onEpisodeCompleted(episodeId: Long, excludeSlotId: Long? = null) {
        val slotIds = slotDao.getSlotIdsQueueing(episodeId)
        for (slotId in slotIds) {
            if (slotId == excludeSlotId) continue
            // Drop the completed entry, then rebuild from the current eligible pool.
            regenerate(slotId)
        }
    }

    // ---------- Exhaustion (SL-6) ----------

    suspend fun markExhausted(slotId: Long) {
        slotDao.setExhausted(slotId, exhausted = true)
    }

    // ---------- Editor support (SE-1) ----------

    suspend fun getSourceIds(slotId: Long): List<Long> = slotDao.getSourceIds(slotId)
}
