package com.austonstewart.podslots.data.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Single-row app settings table (PRD §6, §5.11).
 */
@Entity(tableName = "app_settings")
data class AppSettings(
    @PrimaryKey val id: Int = SETTINGS_ID,
    val cacheLimitMiB: Long = 1024L,
    val cellularDownloadsEnabled: Boolean = false,
    /** Daily refresh time as minutes since local midnight (ST-3). Default 06:00. */
    val refreshTimeMinutes: Int = 6 * 60,
) {
    companion object {
        const val SETTINGS_ID = 1
    }
}
