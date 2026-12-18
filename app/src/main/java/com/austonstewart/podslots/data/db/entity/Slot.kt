package com.austonstewart.podslots.data.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A user-created dynamic playlist with a target listening duration (PRD §3).
 */
@Entity(tableName = "slots")
data class Slot(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val targetDurationSec: Long,
    val createdAt: Long,
    /** Manual drag order; lower sorts first. New slots are prepended (newest-first, SL-1). */
    val sortOrder: Long,
    /** True when playback has run to the end of the queue (SL-6). */
    val exhausted: Boolean = false,
    /** Card background: index into [SlotPalette]; 0 = theme default. */
    val colorIndex: Int = 0,
)
