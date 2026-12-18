package com.austonstewart.podslots.ui.player

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.austonstewart.podslots.AppContainer
import com.austonstewart.podslots.data.db.entity.Episode
import com.austonstewart.podslots.data.db.entity.DownloadStatus
import com.austonstewart.podslots.playback.PlaybackService
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

/** Player state observed by the full-screen modal (PRD §5.4). */
data class PlayerUiState(
    val episodeId: Long? = null,
    val title: String = "",
    val author: String = "",
    val artworkUrl: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val canPrev: Boolean = false,
    val canNext: Boolean = false,
    val shuffle: Boolean = false, // PL-6
    val queueEnded: Boolean = false, // PL-4: dismiss the modal
    val ready: Boolean = false,
    /** Name of the owning Slot when opened from one (blank in single-episode mode). */
    val slotTitle: String = "",
)

/**
 * Drives the full-screen player via a MediaController on the PlaybackService session.
 */
class PlayerViewModel(
    private val container: AppContainer,
    private val slotId: Long?, // null → single-episode mode (PL-8)
    private val singleEpisodeId: Long?,
) : ViewModel() {

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state

    private var controller: MediaController? = null
    private var originalQueue: List<MediaItem> = emptyList() // for shuffle off-restore (PL-6)

    private var binding = false

    fun bind(context: Context) {
        if (controller != null || binding) return
        binding = true
        val appContext = context.applicationContext
        viewModelScope.launch {
            val future = MediaController.Builder(
                appContext,
                SessionToken(
                    appContext,
                    android.content.ComponentName(appContext, PlaybackService::class.java),
                ),
            ).buildAsync()
            val mediaController = future.await()
            controller = mediaController
            binding = false
            mediaController.addListener(controllerListener)
            buildAndLoadQueue(appContext)
        }
    }

    private fun buildAndLoadQueue(context: Context) {
        viewModelScope.launch {
            // Slot name for the title bar (only in slot mode).
            if (slotId != null) {
                container.slotRepository.getSlot(slotId)?.let { slot ->
                    _state.value = _state.value.copy(slotTitle = slot.title)
                }
            }

            val queue: List<QueueEntry> = if (slotId != null) {
                container.slotRepository.getQueue(slotId)
                    .map { QueueEntry(it.episode, it.showTitle, it.showArtworkUrl, slotId) }
            } else {
                val episode = singleEpisodeId?.let { container.episodeRepository.getById(it) } ?: return@launch
                val showData = container.subscriptionDao.getById(episode.subscriptionId)
                listOf(QueueEntry(episode, showData?.title ?: "", showData?.artworkUrl, null))
            }

            // Only fully downloaded episodes can play (DC-1: download-only).
            val playable = queue.filter { it.episode.downloadStatus == DownloadStatus.DOWNLOADED }
            if (playable.isEmpty()) {
                // Nothing playable (queue empty/evicted): show the placeholder without
                // auto-dismissing — the card offers Refill (SL-4/SL-6).
                _state.value = _state.value.copy(ready = true)
                return@launch
            }

            val mediaItems = playable.map { entry -> toMediaItem(context, entry) }
            originalQueue = mediaItems

            // SL-7: start at the first queued episode that is not completed, resuming position.
            val startIndex = playable.indexOfFirst { !it.episode.completed }.coerceAtLeast(0)
            val startEpisode = playable[startIndex].episode
            val startPosition = startEpisode.positionMs.coerceAtLeast(0)

            // PL-4/SL-6: when the service marks the Slot exhausted (queue end), dismiss.
            // A Slot opened already-exhausted does not auto-dismiss (no transition).
            if (slotId != null) {
                viewModelScope.launch {
                    var initialExhausted: Boolean? = null
                    container.slotRepository.observeSlot(slotId).collect { slot ->
                        val exhausted = slot?.exhausted == true
                        val first = initialExhausted
                        if (first == null) {
                            initialExhausted = exhausted
                        } else if (exhausted && !first) {
                            _state.value = _state.value.copy(queueEnded = true, isPlaying = false)
                        }
                    }
                }
            }

            val current = controller ?: return@launch
            val alreadyLoaded = current.currentMediaItem?.mediaId == mediaItems[startIndex].mediaId &&
                current.mediaItemCount >= mediaItems.size &&
                slotId != null
            if (!alreadyLoaded) {
                current.setMediaItems(mediaItems, startIndex, startPosition)
                current.prepare()
            }
            current.play()
        }
    }

    private data class QueueEntry(
        val episode: Episode,
        val showTitle: String,
        val showArtworkUrl: String?,
        val slotId: Long?,
    )

    private fun toMediaItem(context: Context, entry: QueueEntry): MediaItem {
        val file = container.cacheManager.audioFile(entry.episode)
        val extras = android.os.Bundle().apply {
            entry.slotId?.let { putLong(PlaybackService.EXTRA_SLOT_ID, it) }
        }
        return MediaItem.Builder()
            .setMediaId(entry.episode.id.toString())
            .setUri(android.net.Uri.fromFile(file))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(entry.episode.title)
                    .setArtist(entry.showTitle)
                    .setArtworkUri(
                        (entry.episode.artworkUrl ?: entry.showArtworkUrl)
                            ?.let { android.net.Uri.parse(it) },
                    )
                    .setExtras(extras)
                    .build(),
            )
            .build()
    }

    private val controllerListener = object : Player.Listener {

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.value = _state.value.copy(isPlaying = isPlaying)
            syncCurrentItem()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            syncCurrentItem()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                // PL-4/PL-8: queue finished → dismiss the modal.
                _state.value = _state.value.copy(queueEnded = true, isPlaying = false)
            }
            syncCurrentItem()
        }
    }

    private fun syncCurrentItem() {
        val controller = controller ?: return
        val item = controller.currentMediaItem ?: return
        _state.value = _state.value.copy(
            episodeId = item.mediaId.toLongOrNull(),
            title = item.mediaMetadata.title?.toString() ?: "",
            author = item.mediaMetadata.artist?.toString() ?: "",
            artworkUrl = item.mediaMetadata.artworkUri?.toString(),
            positionMs = controller.currentPosition.coerceAtLeast(0),
            durationMs = controller.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET } ?: 0,
            canPrev = controller.hasPreviousMediaItem(),
            canNext = controller.hasNextMediaItem(),
        )
    }

    // ---------------------------------------------------------------- controls (PL-2)

    fun togglePlayPause() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause() // also persists position via the service
        } else {
            c.play()
        }
    }

    fun rewind30() {
        controller?.seekBack()
    }

    fun forward30() {
        controller?.seekForward()
    }

    fun seekTo(positionMs: Long) {
        val c = controller ?: return
        c.seekTo(positionMs)
        _state.value = _state.value.copy(positionMs = positionMs)
    }

    fun previous() {
        val c = controller ?: return
        if (c.hasPreviousMediaItem()) c.seekToPreviousMediaItem()
    }

    fun next() {
        val c = controller ?: return
        if (c.hasNextMediaItem()) c.seekToNextMediaItem()
    }

    // ---------------------------------------------------------------- shuffle (PL-6)

    /** Toggles shuffling of the upcoming queue; current episode unaffected; per-session. */
    fun toggleShuffle() {
        val c = controller ?: return
        val shuffle = !_state.value.shuffle
        _state.value = _state.value.copy(shuffle = shuffle)
        val currentIndex = c.currentMediaItemIndex
        val currentPos = c.currentPosition
        if (originalQueue.isEmpty()) return
        val reordered = if (shuffle) {
            originalQueue.subList(0, currentIndex + 1) +
                originalQueue.subList(currentIndex + 1, originalQueue.size).shuffled()
        } else {
            originalQueue
        }
        c.setMediaItems(reordered, currentIndex, currentPos)
        c.prepare()
        c.play()
    }

    // ---------------------------------------------------------------- dismissal (PL-7)

    /** Explicit dismissal (back gesture / close button) pauses playback and closes. */
    fun dismiss(onDismissed: () -> Unit) {
        controller?.pause()
        onDismissed()
    }

    fun pollPosition() {
        val c = controller ?: return
        _state.value = _state.value.copy(
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET } ?: 0,
        )
    }

    override fun onCleared() {
        // Keep playing in the background (§5.5); just release the controller.
        controller?.removeListener(controllerListener)
        controller?.release()
        controller = null
        super.onCleared()
    }
}
