package com.austonstewart.podslots.ui.slots

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.onSizeChanged
import androidx.lifecycle.viewmodel.compose.viewModel
import com.austonstewart.podslots.PodslotsApplication
import com.austonstewart.podslots.data.repo.SlotCard
import com.austonstewart.podslots.ui.common.ArtworkImage
import com.austonstewart.podslots.ui.common.ZebraRow
import com.austonstewart.podslots.ui.common.viewModelFactory
import com.austonstewart.podslots.ui.theme.SlotPalette
import com.austonstewart.podslots.util.Formatters

/**
 * Slots tab (PRD §5.1): list of Slot cards with preview, notices, Refill and drag
 * reorder; FAB opens the editor (SE-1).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlotsScreen(
    onOpenSlotPlayer: (Long) -> Unit,
    onEditSlot: (Long) -> Unit,
    onCreateSlot: () -> Unit,
) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as PodslotsApplication
    val vm: SlotsViewModel = viewModel(factory = viewModelFactory { SlotsViewModel(app.container.slotRepository) })
    val slots by vm.slots.collectAsState()

    val reorderState = remember { ReorderState() }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("Slots") }) },
        floatingActionButton = {
            FloatingActionButton(onClick = onCreateSlot) {
                Icon(Icons.Filled.Add, contentDescription = "Create Slot")
            }
        },
    ) { padding ->
        if (slots.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(
                    "No Slots yet.\nTap + to build your first downtime playlist.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                state = rememberLazyListState(),
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(slots, key = { _, card -> card.slot.id }) { index, card ->
                    DraggableSlotCard(
                        card = card,
                        reorderState = reorderState,
                        index = index,
                        itemCount = slots.size,
                        onMove = { from, to ->
                            val ids = slots.map { it.slot.id }.toMutableList()
                            ids.add(to, ids.removeAt(from))
                            vm.reorder(ids)
                        },
                        onClick = { onOpenSlotPlayer(card.slot.id) },
                        onEdit = { onEditSlot(card.slot.id) },
                        onRefill = { vm.refill(card.slot.id) },
                    )
                }
            }
        }
    }
}

/** Minimal drag-reorder coordination state (SL-1). */
class ReorderState {
    var draggingKey by mutableStateOf<Long?>(null)
    var draggingOffset by mutableStateOf(0f)
}

@Composable
private fun DraggableSlotCard(
    card: SlotCard,
    reorderState: ReorderState,
    index: Int,
    itemCount: Int,
    onMove: (Int, Int) -> Unit,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onRefill: () -> Unit,
) {
    val key = card.slot.id
    val isDragging = reorderState.draggingKey == key
    // Fresh positions for the active drag gesture: pointerInput does not restart when
    // the list reorders, so the closures must read state, not captured values.
    val currentIndex by rememberUpdatedState(index)
    val currentCount by rememberUpdatedState(itemCount)
    // One "row step" = card height + list spacing; the list moves the card a full row
    // per position change, so the visual offset must be adjusted by the same amount.
    val rowStepPx = with(LocalDensity.current) { 12.dp.toPx() }
    var rowHeightPx by remember { mutableStateOf(0f) }

    Box(
        modifier = Modifier
            .zIndex(if (isDragging) 1f else 0f)
            .graphicsLayer {
                translationY = if (isDragging) reorderState.draggingOffset else 0f
            }
            .onSizeChanged { rowHeightPx = it.height + rowStepPx }
            .pointerInput(key) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        reorderState.draggingKey = key
                        reorderState.draggingOffset = 0f
                    },
                    onDragEnd = {
                        reorderState.draggingKey = null
                        reorderState.draggingOffset = 0f
                    },
                    onDragCancel = {
                        reorderState.draggingKey = null
                        reorderState.draggingOffset = 0f
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        reorderState.draggingOffset += dragAmount.y
                        val step = rowHeightPx.coerceAtLeast(1f)
                        if (reorderState.draggingOffset > step && currentIndex < currentCount - 1) {
                            onMove(currentIndex, currentIndex + 1)
                            reorderState.draggingOffset -= step
                        } else if (reorderState.draggingOffset < -step && currentIndex > 0) {
                            onMove(currentIndex, currentIndex - 1)
                            reorderState.draggingOffset += step
                        }
                    },
                )
            },
    ) {
        SlotCardView(
            card = card,
            onClick = onClick,
            onEdit = onEdit,
            onRefill = onRefill,
        )
    }
}

@Composable
fun SlotCardView(
    card: SlotCard,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onRefill: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(
            containerColor = SlotPalette.color(card.slot.colorIndex)
                ?: MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            // SL-2 header: title, target duration, actual duration, cog.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = card.slot.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${Formatters.duration(card.actualDurationSec)} of " +
                            Formatters.duration(card.slot.targetDurationSec),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // UD-5: cog pinned top-right.
                IconButton(onClick = onEdit) {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = "Edit Slot ${card.slot.title}",
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            when {
                // SL-6: exhausted → Refill replaces the preview.
                card.slot.exhausted && card.queue.isNotEmpty() -> {
                    RefillArea(onRefill)
                }
                card.queue.isEmpty() -> {
                    // SL-4 + SL-6: no episodes; Refill stays available.
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 80.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            "No Episodes Available",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        RefillArea(onRefill)
                    }
                }
                else -> {
                    val preview = card.queue.take(5) // SL-3: up to 5 rows
                    Column {
                        preview.forEachIndexed { rowIndex, queueEpisode ->
                            ZebraRow(rowIndex, Modifier.fillMaxWidth()) {
                                Row(
                                    Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ArtworkImage(
                                        url = queueEpisode.episode.artworkUrl
                                            ?: queueEpisode.showArtworkUrl,
                                        contentDescription = null,
                                        modifier = Modifier.size(36.dp),
                                        showNameFallback = null,
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = queueEpisode.episode.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = queueEpisode.showTitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = Formatters.clock(queueEpisode.episode.durationSec),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    // SL-5: partial-fill notice whenever below target.
                    if (card.actualDurationSec < card.slot.targetDurationSec) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Shorter than target — only " +
                                Formatters.duration(card.actualDurationSec) +
                                " of eligible episodes are available from the selected shows " +
                                "(target: ${Formatters.duration(card.slot.targetDurationSec)}; short by " +
                                Formatters.duration(card.slot.targetDurationSec - card.actualDurationSec) +
                                ").",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RefillArea(onRefill: () -> Unit) {
    Button(onClick = onRefill, modifier = Modifier.heightIn(min = 48.dp)) {
        Icon(Icons.Filled.Refresh, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text("Refill")
    }
}
