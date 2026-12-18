package com.austonstewart.podslots.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * Join table: which subscriptions feed a Slot (PRD §6).
 */
@Entity(
    tableName = "slot_subscriptions",
    primaryKeys = ["slotId", "subscriptionId"],
    foreignKeys = [
        ForeignKey(
            entity = Slot::class,
            parentColumns = ["id"],
            childColumns = ["slotId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = Subscription::class,
            parentColumns = ["id"],
            childColumns = ["subscriptionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["subscriptionId"])],
)
data class SlotSubscription(
    val slotId: Long,
    val subscriptionId: Long,
)
