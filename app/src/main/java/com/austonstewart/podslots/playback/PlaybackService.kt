package com.austonstewart.podslots.playback

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionResult
import com.austonstewart.podslots.PodslotsApplication
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Media3 foreground-service playback (PRD §5.4, §5.5): background playback, media
 * notification, audio focus, per-episode position persistence, completion rules and
 * cross-slot regeneration (T4). Slot identity travels in media-item metadata extras so
 * the service works with or without the modal UI attached.
 */
class PlaybackService : MediaLibraryService() {

    private var player: ExoPlayer? = null
    private var session: MediaLibrarySession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var positionSaveJob: Job? = null

    /** Episode id of the previously-current media item, for outgoing-completion checks. */
    private var lastSeenEpisodeId: Long? = null

    private val container by lazy { (application as PodslotsApplication).container }

    companion object {
        /** 30-second seek increments (PL-2). */
        const val SEEK_INCREMENT_MS = 30_000L

        /** PL-5: persist position approximately every 10 s. */
        const val POSITION_SAVE_INTERVAL_MS = 10_000L

        /** Key in MediaMetadata.extras identifying the owning Slot (null = single-episode mode). */
        const val EXTRA_SLOT_ID = "podslots.slotId"
    }

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                /* handleAudioFocus = */ true, // BP-3: standard audio-focus handling
            )
            .setSeekBackIncrementMs(SEEK_INCREMENT_MS)
            .setSeekForwardIncrementMs(SEEK_INCREMENT_MS)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.addListener(playerListener)

        this.player = player
        session = MediaLibrarySession.Builder(this, player, sessionCallback).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onDestroy() {
        saveCurrentPosition()
        positionSaveJob?.cancel()
        serviceScope.cancel()
        session?.release()
        session = null
        player?.release()
        player = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------- session

    private val sessionCallback = object : MediaLibrarySession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            // 30 s rewind/forward in the notification & lock screen (PL-2, BP-2).
            val rewind = CommandButton.Builder()
                .setPlayerCommand(Player.COMMAND_SEEK_BACK)
                .setDisplayName("Rewind 30 seconds")
                .build()
            val forward = CommandButton.Builder()
                .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
                .setDisplayName("Forward 30 seconds")
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setCustomLayout(listOf(rewind, forward))
                .build()
        }
    }

    private val playerListener = object : Player.Listener {

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                startPeriodicSave()
            } else {
                saveCurrentPosition()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) onQueueEnded()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val outgoingId = lastSeenEpisodeId
            lastSeenEpisodeId = mediaItem?.mediaId?.toLongOrNull()
            saveCurrentPosition()
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                // The previous item played to its natural end → completed (PRD §3).
                if (outgoingId != null) {
                    container.applicationScope.launch {
                        val episode = container.episodeRepository.getById(outgoingId)
                        if (episode != null && !episode.completed) {
                            val marked = container.episodeRepository.markCompletedIfThreshold(
                                outgoingId,
                                positionMs = episode.durationSec * 1000,
                                durationSec = episode.durationSec,
                                reachedEnd = true,
                            )
                            if (marked) {
                                // T4: drop from every other Slot's queue and regenerate.
                                container.slotRepository.onEpisodeCompleted(
                                    outgoingId,
                                    excludeSlotId = currentSlotId(),
                                )
                            }
                        }
                    }
                }
            } else if (outgoingId != null) {
                // User-driven navigation: apply the ≥90% rule against the outgoing
                // episode's last saved position.
                container.applicationScope.launch {
                    val episode = container.episodeRepository.getById(outgoingId)
                    if (episode != null && !episode.completed) {
                        container.episodeRepository.markCompletedIfThreshold(
                            outgoingId,
                            positionMs = episode.positionMs,
                            durationSec = episode.durationSec,
                            reachedEnd = false,
                        )
                    }
                }
            }
            markCurrentCompletedIfReached()
        }
    }

    // ---------------------------------------------------------------- persistence

    /** PL-5: save position every ~10 s while playing (and on pause/seek/stop). */
    private fun startPeriodicSave() {
        positionSaveJob?.cancel()
        positionSaveJob = serviceScope.launch {
            while (isActive) {
                delay(POSITION_SAVE_INTERVAL_MS)
                saveCurrentPosition()
                markCurrentCompletedIfReached()
            }
        }
    }

    private fun currentPlayer(): Player? = player?.takeIf { it.mediaItemCount > 0 }

    private fun currentExtras(): android.os.Bundle? = currentPlayer()?.currentMediaItem?.mediaMetadata?.extras

    private fun currentSlotId(): Long? = currentExtras()?.getLong(EXTRA_SLOT_ID, -1L)?.takeIf { it > 0 }

    private fun saveCurrentPosition() {
        val player = currentPlayer() ?: return
        val episodeId = player.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        val position = player.currentPosition.coerceAtLeast(0)
        container.applicationScope.launch {
            container.episodeRepository.savePosition(episodeId, position)
        }
    }

    /** Completion ≥90% or natural end (PRD §3); triggers T4 for other slots (acceptance #7). */
    private fun markCurrentCompletedIfReached() {
        val player = currentPlayer() ?: return
        val episodeId = player.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        val position = player.currentPosition
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
        val playingSlotId = currentSlotId()
        container.applicationScope.launch {
            val marked = container.episodeRepository.markCompletedIfThreshold(
                episodeId = episodeId,
                positionMs = position,
                durationSec = duration / 1000,
                reachedEnd = false,
            )
            if (marked) {
                // T4: drop from every other Slot's queue and regenerate those Slots.
                container.slotRepository.onEpisodeCompleted(episodeId, excludeSlotId = playingSlotId)
            }
        }
    }

    /** PL-4/SL-6: end of queue → stop; the Slot becomes exhausted. Single-episode mode just stops. */
    private fun onQueueEnded() {
        val player = player ?: return
        val lastItem = if (player.mediaItemCount > 0) player.getMediaItemAt(player.mediaItemCount - 1) else null
        val lastEpisodeId = lastItem?.mediaId?.toLongOrNull()
        val slotId = lastItem?.mediaMetadata?.extras?.getLong(EXTRA_SLOT_ID, -1L)?.takeIf { it > 0 }
        // Delay the stop slightly so controllers observe the transient STATE_ENDED (the UI
        // dismisses the modal on it, PL-4); the exhausted flag below is the ground truth.
        serviceScope.launch {
            delay(750)
            player.stop()
            player.clearMediaItems()
        }
        container.applicationScope.launch {
            if (lastEpisodeId != null) {
                val episode = container.episodeRepository.getById(lastEpisodeId)
                if (episode != null && !episode.completed) {
                    container.episodeRepository.markCompletedIfThreshold(
                        lastEpisodeId,
                        positionMs = episode.durationSec * 1000,
                        durationSec = episode.durationSec,
                        reachedEnd = true,
                    )
                }
            }
            if (slotId != null) {
                container.slotRepository.markExhausted(slotId)
            }
        }
    }
}

/** Helpers for opening the session from the UI. */
object PlaybackConnection {
    fun sessionToken(context: Context) = androidx.media3.session.SessionToken(
        context,
        ComponentName(context, PlaybackService::class.java),
    )
}
