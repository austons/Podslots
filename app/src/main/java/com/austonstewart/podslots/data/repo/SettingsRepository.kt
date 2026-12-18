package com.austonstewart.podslots.data.repo

import com.austonstewart.podslots.data.db.dao.AppSettingsDao
import com.austonstewart.podslots.data.db.entity.AppSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Read/write access to the single-row AppSettings (PRD §5.11).
 */
class SettingsRepository(private val dao: AppSettingsDao) {

    val settings: Flow<AppSettings> = dao.observe().map { it ?: AppSettings() }

    suspend fun current(): AppSettings = dao.get() ?: AppSettings().also { dao.upsert(it) }

    suspend fun ensureInitialized() {
        if (dao.get() == null) dao.upsert(AppSettings())
    }

    suspend fun setCacheLimitMiB(mib: Long) {
        dao.upsert(current().copy(cacheLimitMiB = mib))
    }

    suspend fun setCellularDownloadsEnabled(enabled: Boolean) {
        dao.upsert(current().copy(cellularDownloadsEnabled = enabled))
    }

    suspend fun setRefreshTimeMinutes(minutes: Int) {
        dao.upsert(current().copy(refreshTimeMinutes = minutes))
    }
}
