package com.austonstewart.podslots.ui.settings

import android.os.storage.StorageManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.austonstewart.podslots.AppContainer
import com.austonstewart.podslots.data.db.entity.AppSettings
import com.austonstewart.podslots.data.scheduling.RefreshWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.work.WorkInfo
import androidx.work.WorkManager

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    val settings: StateFlow<AppSettings?> = container.settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val downloadedBytes: StateFlow<Long> =
        container.episodeRepository.observeDownloadedBytes()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    /** ST-4 progress: pipeline stage text; null when idle. */
    val refreshState = MutableStateFlow<RefreshUiState>(RefreshUiState.Idle)

    /** ST-1: slider max = available internal storage, capped at 4 GiB for usability. */
    fun maxCacheMiB(context: android.content.Context): Long {
        val sm = context.getSystemService(android.os.storage.StorageManager::class.java)
        val availableBytes = sm?.getAllocatableBytes(StorageManager.UUID_DEFAULT) ?: (4L * 1024 * 1024 * 1024)
        val availableMiB = availableBytes / (1024L * 1024L)
        val storageCapped = (availableMiB / 256) * 256 // whole 256 MiB steps
        return storageCapped.coerceAtMost(4096L) // 4 GiB ceiling (user preference)
    }

    /** ST-1: change immediately triggers cache enforcement (DC-4). */
    fun setCacheLimitMiB(mib: Long) {
        viewModelScope.launch {
            container.settingsRepository.setCacheLimitMiB(mib)
            container.cacheManager.enforce()
        }
    }

    /** ST-2. */
    fun setCellularDownloads(enabled: Boolean) {
        viewModelScope.launch { container.settingsRepository.setCellularDownloadsEnabled(enabled) }
    }

    /** ST-3: persist + reschedule the daily pipeline. */
    fun setRefreshTimeMinutes(minutes: Int) {
        viewModelScope.launch {
            container.settingsRepository.setRefreshTimeMinutes(minutes)
            container.workScheduler.scheduleDailyRefresh(minutes)
        }
    }

    /** ST-4: run the full pipeline now (fetch → download → regenerate) as one-time work. */
    fun refreshNow() {
        val request = androidx.work.OneTimeWorkRequestBuilder<RefreshWorker>()
            .addTag(RefreshWorker.TAG_REFRESH_NOW)
            .build()
        WorkManager.getInstance(context = container.appContext)
            .enqueueUniqueWork(RefreshWorker.UNIQUE_NOW, androidx.work.ExistingWorkPolicy.KEEP, request)
        observeRefreshWork()
    }

    private var observing = false

    private fun observeRefreshWork() {
        if (observing) return
        observing = true
        viewModelScope.launch {
            WorkManager.getInstance(container.appContext)
                .getWorkInfosForUniqueWorkFlow(RefreshWorker.UNIQUE_NOW)
                .collect { infos ->
                    val info = infos.firstOrNull()
                    refreshState.value = when (info?.state) {
                        WorkInfo.State.RUNNING -> {
                            val stage = info.progress.getString(RefreshWorker.KEY_STAGE)
                            RefreshUiState.Running(stage ?: "Working…")
                        }
                        WorkInfo.State.SUCCEEDED -> {
                            observing = false
                            RefreshUiState.Done(info.outputData.getString(RefreshWorker.KEY_SUMMARY) ?: "Refresh complete")
                        }
                        WorkInfo.State.FAILED -> {
                            observing = false
                            RefreshUiState.Failed
                        }
                        else -> if (refreshState.value is RefreshUiState.Running) RefreshUiState.Idle else refreshState.value
                    }
                }
        }
    }

    fun consumeDone() {
        if (refreshState.value is RefreshUiState.Done || refreshState.value is RefreshUiState.Failed) {
            refreshState.value = RefreshUiState.Idle
        }
    }
}

sealed interface RefreshUiState {
    data object Idle : RefreshUiState
    data class Running(val stage: String) : RefreshUiState
    data class Done(val summary: String) : RefreshUiState
    data object Failed : RefreshUiState
}
