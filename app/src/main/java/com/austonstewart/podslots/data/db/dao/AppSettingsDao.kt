package com.austonstewart.podslots.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.austonstewart.podslots.data.db.entity.AppSettings
import kotlinx.coroutines.flow.Flow

@Dao
interface AppSettingsDao {

    @Query("SELECT * FROM app_settings WHERE id = 1")
    suspend fun get(): AppSettings?

    @Query("SELECT * FROM app_settings WHERE id = 1")
    fun observe(): Flow<AppSettings?>

    @Upsert
    suspend fun upsert(settings: AppSettings)
}
