package com.austonstewart.podslots.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A podcast show the user is subscribed to (PRD §6).
 */
@Entity(
    tableName = "subscriptions",
    indices = [Index(value = ["feedUrl"], unique = true)],
)
data class Subscription(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val feedUrl: String,
    val title: String,
    val author: String,
    val description: String,
    val artworkUrl: String?,
    val websiteUrl: String?,
    val category: String?,
    val subscribedAt: Long,
    val lastFetchedAt: Long?,
)
