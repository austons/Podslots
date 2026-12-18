package com.austonstewart.podslots.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.austonstewart.podslots.PodslotsApplication
import com.austonstewart.podslots.ui.common.ArtworkImage
import com.austonstewart.podslots.ui.common.viewModelFactory
import com.austonstewart.podslots.util.Formatters
import kotlinx.coroutines.delay

/**
 * Full-screen player modal (PRD §5.4): artwork, large title/author (UD-3), rewind/play/
 * forward 30 s, previous/next, scrubber (left = current, right = total, PL-3), shuffle
 * (PL-6). Explicit dismissal pauses (PL-7).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    slotId: Long?,
    singleEpisodeId: Long?,
    onClose: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as PodslotsApplication
    val vm: PlayerViewModel = viewModel(
        key = "player-$slotId-$singleEpisodeId",
        factory = viewModelFactory {
            PlayerViewModel(app.container, slotId, singleEpisodeId)
        },
    )
    val state by vm.state.collectAsState()

    LaunchedEffect(Unit) { vm.bind(app) }
    // Scrubber updates while visible.
    LaunchedEffect(state.isPlaying) {
        while (true) {
            vm.pollPosition()
            delay(500)
        }
    }
    // PL-4: end of queue → modal dismisses.
    LaunchedEffect(state.queueEnded) {
        if (state.queueEnded) onClose()
    }
    // PL-7: back gesture pauses and closes.
    BackHandler {
        vm.dismiss { onClose() }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.slotTitle.isNotBlank()) {
                Text(
                    text = state.slotTitle,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            IconButton(onClick = { vm.dismiss { onClose() } }) {
                Icon(Icons.Filled.Close, contentDescription = "Close player")
            }
        }

        Spacer(Modifier.weight(0.5f))

        // PL-1: large artwork, episode-specific preferred.
        Box(
            Modifier
                .fillMaxWidth(0.85f)
                .aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            ArtworkImage(
                url = state.artworkUrl,
                contentDescription = state.title,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Spacer(Modifier.height(32.dp))

        // UD-3: large headline-scale title/author, highly legible.
        Text(
            text = state.title.ifBlank { "Nothing playing" },
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = state.author,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )

        Spacer(Modifier.weight(0.7f))

        // PL-3: scrubber — current time left, total right.
        Column(Modifier.fillMaxWidth()) {
            var dragging by remember { mutableStateOf<Float?>(null) }
            Slider(
                value = dragging
                    ?: state.positionMs.toFloat().coerceIn(0f, state.durationMs.coerceAtLeast(1L).toFloat()),
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    dragging?.let { vm.seekTo(it.toLong()) }
                    dragging = null
                },
                valueRange = 0f..state.durationMs.coerceAtLeast(1L).toFloat(),
                enabled = state.durationMs > 0,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    Formatters.clockMs(dragging?.toLong() ?: state.positionMs),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    Formatters.clockMs(state.durationMs),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // PL-2: prev, rewind 30, play/pause, forward 30, next.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IconButton(onClick = vm::previous, enabled = state.canPrev, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous episode", Modifier.size(36.dp))
            }
            IconButton(onClick = vm::rewind30, modifier = Modifier.size(64.dp)) {
                Icon(Icons.Filled.Replay, contentDescription = "Rewind 30 seconds", Modifier.size(40.dp))
            }
            IconButton(onClick = vm::togglePlayPause, modifier = Modifier.size(80.dp)) {
                Icon(
                    if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            IconButton(onClick = vm::forward30, modifier = Modifier.size(64.dp)) {
                Icon(Icons.Filled.Forward30, contentDescription = "Forward 30 seconds", Modifier.size(40.dp))
            }
            IconButton(onClick = vm::next, enabled = state.canNext, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Filled.SkipNext, contentDescription = "Next episode", Modifier.size(36.dp))
            }
        }

        // PL-6: shuffle toggle (per session, default off).
        IconButton(onClick = vm::toggleShuffle, modifier = Modifier.size(56.dp)) {
            Icon(
                Icons.Filled.Shuffle,
                contentDescription = if (state.shuffle) "Shuffle on" else "Shuffle off",
                tint = if (state.shuffle) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        Spacer(Modifier.weight(0.3f))
    }
}
