package com.austonstewart.podslots.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.austonstewart.podslots.data.db.dao.AppSettingsDao
import com.austonstewart.podslots.data.db.dao.EpisodeDao
import com.austonstewart.podslots.data.db.dao.QueueViewDao
import com.austonstewart.podslots.data.db.dao.SubscriptionDao
import com.austonstewart.podslots.data.db.dao.SlotDao
import com.austonstewart.podslots.data.db.entity.AppSettings
import com.austonstewart.podslots.data.db.entity.Episode
import com.austonstewart.podslots.data.db.entity.Slot
import com.austonstewart.podslots.data.db.entity.SlotQueueItem
import com.austonstewart.podslots.data.db.entity.SlotSubscription
import com.austonstewart.podslots.data.db.entity.Subscription

@Database(
    entities = [
        Subscription::class,
        Episode::class,
        Slot::class,
        SlotSubscription::class,
        SlotQueueItem::class,
        AppSettings::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class PodslotsDatabase : RoomDatabase() {
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun episodeDao(): EpisodeDao
    abstract fun slotDao(): SlotDao
    abstract fun queueViewDao(): QueueViewDao
    abstract fun appSettingsDao(): AppSettingsDao

    companion object {
        /** v2: Slot card background color palette index. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE slots ADD COLUMN colorIndex INTEGER NOT NULL DEFAULT 0")
            }
        }

        val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2)
    }
}
