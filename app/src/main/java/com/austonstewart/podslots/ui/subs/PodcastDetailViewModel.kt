package com.austonstewart.podslots.ui.subs

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.austonstewart.podslots.AppContainer
import com.austonstewart.podslots.data.db.entity.DownloadStatus
import com.austonstewart.podslots.data.db.entity.Episode
import com.austonstewart.podslots.data.db.entity.Subscription
import com.austonstewart.podslots.data.repo.ManualDownloadBlockedException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Per-row download progress for the detail list (PD-3). */
sealed interface DownloadUiState {
    data class Downloading(val progress: Int) : DownloadUiState
}

data class PagedEpisodes(
    val visible: List<Episode> = emptyList(),
    val total: Int = 0,
    val hasMore: Boolean = false,
)

class PodcastDetailViewModel(private val container: AppContainer) : ViewModel() {

    private var subscriptionId: Long = -1
    private var initialized = false

    private val _show = MutableStateFlow<Subscription?>(null)
    val show: StateFlow<Subscription?> = _show

    private val allEpisodes = MutableStateFlow<List<Episode>>(emptyList())
    private val pages = MutableStateFlow(1)

    /** PD-2: 10 most recent, Load more appends the next page of 10. */
    val paged: StateFlow<PagedEpisodes> = combine(allEpisodes, pages) { episodes, pageCount ->
        val visibleCount = pageCount * PAGE
        PagedEpisodes(
            visible = episodes.take(visibleCount),
            total = episodes.size,
            hasMore = episodes.size > visibleCount,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PagedEpisodes())

    val downloadStates = MutableStateFlow<Map<Long, DownloadUiState>>(emptyMap())

    /** Episode ready to play (download just finished) — consumed by the screen. */
    val pendingPlay = MutableStateFlow<Long?>(null)

    fun consumePendingPlay() {
        pendingPlay.value = null
    }

    private val errorFlow = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val errorEvents: SharedFlow<String> = errorFlow

    fun init(subscriptionId: Long) {
        if (initialized) return
        initialized = true
        this.subscriptionId = subscriptionId
        viewModelScope.launch {
            container.subscriptionRepository.observeById(subscriptionId).collect { _show.value = it }
        }
        viewModelScope.launch {
            container.episodeRepository.observeBySubscription(subscriptionId).collect {
                allEpisodes.value = it
            }
        }
    }

    fun loadMore() {
        pages.value += 1
    }

    /**
     * PD-3: tapping an episode downloads it first (visible progress), then the
     * single-episode player opens. Cache-cap blocks with a message (DC-7).
     */
    fun onEpisodeTapped(episodeId: Long) {
        viewModelScope.launch {
            try {
                val episode = container.episodeRepository.requestManualDownload(episodeId)
                if (episode.downloadStatus == DownloadStatus.DOWNLOADED) {
                    pendingPlay.value = episodeId
                    return@launch
                }
                startDownload(episodeId)
            } catch (e: ManualDownloadBlockedException) {
                errorFlow.tryEmit(e.message ?: "Download blocked")
            } catch (e: Exception) {
                errorFlow.tryEmit("Couldn't start download: ${e.message ?: "unknown error"}")
            }
        }
    }

    private fun startDownload(episodeId: Long) {
        viewModelScope.launch {
            downloadStates.value = downloadStates.value + (episodeId to DownloadUiState.Downloading(0))
            container.episodeDao.setDownloadStatus(episodeId, DownloadStatus.QUEUED)
            try {
                val episode = container.episodeRepository.getById(episodeId) ?: return@launch
                val outcome = withContext(Dispatchers.IO) {
                    container.cacheManager.download(episode) { progress ->
                        downloadStates.value = downloadStates.value +
                            (episodeId to DownloadUiState.Downloading(progress))
                    }
                }
                if (outcome == com.austonstewart.podslots.data.download.DownloadOutcome.DOWNLOADED) {
                    pendingPlay.value = episodeId // PD-3: player opens once complete
                } else {
                    errorFlow.tryEmit(
                        "This episode is larger than the cache limit. Increase the cache size in Settings.",
                    )
                }
            } catch (e: Exception) {
                // DC-8: marked FAILED by the cache manager; the row shows a retry affordance.
                errorFlow.tryEmit("Download failed — tap the episode to retry.")
            } finally {
                downloadStates.value = downloadStates.value - episodeId
            }
        }
    }

    /** PD-5: confirmation handled in UI; this deletes everything for the show. */
    fun unsubscribe(onDone: () -> Unit) {
        viewModelScope.launch {
            val sub = _show.value ?: return@launch
            container.subscriptionRepository.unsubscribe(sub)
            onDone()
        }
    }

    fun openWebsite(context: Context) {
        val url = _show.value?.websiteUrl ?: return
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    companion object {
        const val PAGE = 10
    }
}
