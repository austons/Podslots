package com.austonstewart.podslots

import android.content.Context
import androidx.room.Room
import com.austonstewart.podslots.data.db.PodslotsDatabase
import com.austonstewart.podslots.data.download.CacheManager
import com.austonstewart.podslots.data.network.FeedParser
import com.austonstewart.podslots.data.repo.EpisodeRepository
import com.austonstewart.podslots.data.repo.SettingsRepository
import com.austonstewart.podslots.data.repo.SubscriptionRepository
import com.austonstewart.podslots.data.repo.SlotRepository
import com.austonstewart.podslots.data.scheduling.ConnectivityChecker
import com.austonstewart.podslots.data.scheduling.RefreshPipeline
import com.austonstewart.podslots.data.scheduling.WorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Manual dependency container (Application-scoped singletons).
 */
class AppContainer(private val context: Context) {

    /** Application context for callers that need it outside Android classes. */
    val appContext: Context = context

    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val database: PodslotsDatabase by lazy {
        Room.databaseBuilder(context, PodslotsDatabase::class.java, "podslots.db")
            .addMigrations(*PodslotsDatabase.ALL_MIGRATIONS)
            .build()
    }

    val subscriptionDao by lazy { database.subscriptionDao() }
    val episodeDao by lazy { database.episodeDao() }
    private val slotDao by lazy { database.slotDao() }
    private val queueViewDao by lazy { database.queueViewDao() }
    private val appSettingsDao by lazy { database.appSettingsDao() }

    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appSettingsDao) }

    val cacheManager: CacheManager by lazy {
        CacheManager(context, episodeDao, settingsRepository)
    }

    val subscriptionRepository: SubscriptionRepository by lazy {
        SubscriptionRepository(subscriptionDao, episodeDao, cacheManager)
    }

    val episodeRepository: EpisodeRepository by lazy {
        EpisodeRepository(episodeDao, cacheManager)
    }

    val slotRepository: SlotRepository by lazy {
        SlotRepository(slotDao, episodeDao, queueViewDao)
    }

    val connectivityChecker: ConnectivityChecker by lazy { ConnectivityChecker(context) }

    val refreshPipeline: RefreshPipeline by lazy {
        RefreshPipeline(
            subscriptionRepository = subscriptionRepository,
            episodeDao = episodeDao,
            slotRepository = slotRepository,
            cacheManager = cacheManager,
            settingsRepository = settingsRepository,
            connectivity = connectivityChecker,
        )
    }

    val workScheduler: WorkScheduler by lazy { WorkScheduler(context) }

    /** Seeds the settings row, sweeps interrupted downloads (DC-8) and schedules the
     *  daily refresh on first launch. */
    fun initialize() {
        applicationScope.launch {
            episodeDao.sweepInterruptedDownloads()
            settingsRepository.ensureInitialized()
            val settings = settingsRepository.current()
            workScheduler.scheduleDailyRefresh(settings.refreshTimeMinutes)
        }
    }
}
