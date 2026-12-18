package com.austonstewart.podslots.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One entry in a Slot's ordered queue. The table is rebuilt wholesale on regeneration
 * (PRD §6).
 */
@Entity(
    tableName = "slot_queue_items",
    foreignKeys = [
        ForeignKey(
            entity = Slot::class,
            parentColumns = ["id"],
            childColumns = ["slotId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = Episode::class,
            parentColumns = ["id"],
            childColumns = ["episodeId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["slotId"]), Index(value = ["episodeId"])],
)
data class SlotQueueItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val slotId: Long,
    val episodeId: Long,
    val positionInQueue: Int,
)
