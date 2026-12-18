package com.austonstewart.podslots.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Download lifecycle of an episode (PRD §6). */
enum class DownloadStatus {
    NOT_DOWNLOADED,
    QUEUED,
    DOWNLOADING,
    DOWNLOADED,
    FAILED,
}

/**
 * A single episode of a show. Playback state ([positionMs], [completed]) is global per
 * episode GUID and shared across all Slots (PRD §6).
 */
@Entity(
    tableName = "episodes",
    foreignKeys = [
        ForeignKey(
            entity = Subscription::class,
            parentColumns = ["id"],
            childColumns = ["subscriptionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["guid"], unique = true),
        Index(value = ["subscriptionId"]),
        Index(value = ["downloadStatus"]),
    ],
)
data class Episode(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val subscriptionId: Long,
    val guid: String,
    val title: String,
    val pubDate: Long,
    val durationSec: Long,
    val enclosureUrl: String,
    val artworkUrl: String?,
    val downloadStatus: DownloadStatus = DownloadStatus.NOT_DOWNLOADED,
    /** Timestamp of the most recent successful download; null until first download. */
    val downloadedAt: Long? = null,
    val positionMs: Long = 0,
    val completed: Boolean = false,
    /** Size of the cached audio file in bytes; 0 when not downloaded. */
    val fileSizeBytes: Long = 0,
)
