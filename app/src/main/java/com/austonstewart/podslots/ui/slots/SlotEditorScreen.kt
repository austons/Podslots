package com.austonstewart.podslots.ui.slots

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.austonstewart.podslots.PodslotsApplication
import com.austonstewart.podslots.ui.common.ArtworkImage
import com.austonstewart.podslots.ui.common.viewModelFactory
import com.austonstewart.podslots.ui.theme.SlotPalette

/**
 * Slot editor (PRD §5.2): title, duration dropdowns, multi-select sources with search +
 * category chips; pastel card color; Delete with confirmation (SE-4).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SlotEditorScreen(
    slotId: Long?,
    onDone: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as PodslotsApplication
    val vm: SlotEditorViewModel = viewModel(
        key = "slot-editor-$slotId",
        factory = viewModelFactory {
            SlotEditorViewModel(app.container.slotRepository, app.container.subscriptionRepository, slotId)
        },
    )
    val uiData by vm.uiData.collectAsState()
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var hoursMenu by remember { mutableStateOf(false) }
    var minutesMenu by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(if (uiData.state.isNew) "New Slot" else "Edit Slot") },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = { vm.save { onDone() } }) { Text("Save") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
        ) {
            // ---- Title (SE-1: ≤50 chars, emoji permitted) ----
            OutlinedTextField(
                value = uiData.state.title,
                onValueChange = vm::setTitle,
                label = { Text("Title") },
                supportingText = { Text("${uiData.state.title.length}/50") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(16.dp))

            // ---- Duration dropdowns (SE-1: 1–12 h, 00/15/30/45 min, max 12:45) ----
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { hoursMenu = true }, modifier = Modifier.weight(1f)) {
                    Text("${uiData.state.hours} h")
                }
                OutlinedButton(onClick = { minutesMenu = true }, modifier = Modifier.weight(1f)) {
                    Text("%02d m".format(uiData.state.minutes))
                }
            }
            DropdownMenu(expanded = hoursMenu, onDismissRequest = { hoursMenu = false }) {
                (1..12).forEach { h ->
                    DropdownMenuItem(
                        text = { Text("$h h") },
                        onClick = {
                            vm.setHours(h)
                            hoursMenu = false
                        },
                    )
                }
            }
            DropdownMenu(expanded = minutesMenu, onDismissRequest = { minutesMenu = false }) {
                uiData.state.minutesOptions.forEach { m ->
                    DropdownMenuItem(
                        text = { Text("%02d m".format(m)) },
                        onClick = {
                            vm.setMinutes(m)
                            minutesMenu = false
                        },
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // ---- Card color: pastel palette ----
            Text("Card color", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SlotPalette.colors.forEachIndexed { index, color ->
                    ColorSwatch(
                        index = index,
                        color = color,
                        selected = uiData.state.colorIndex == index,
                        onClick = { vm.setColor(index) },
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // ---- Sources: search + category chips (SE-1) ----
            Text("Sources", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = uiData.state.searchQuery,
                onValueChange = vm::setSearchQuery,
                label = { Text("Search shows") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (uiData.categories.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilterChip(
                        selected = uiData.state.selectedCategory == null,
                        onClick = { vm.selectCategory(null) },
                        label = { Text("All") },
                    )
                    uiData.categories.take(3).forEach { category ->
                        FilterChip(
                            selected = uiData.state.selectedCategory == category,
                            onClick = {
                                vm.selectCategory(
                                    if (uiData.state.selectedCategory == category) null else category,
                                )
                            },
                            label = { Text(category) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            if (uiData.subscriptions.isEmpty()) {
                Text(
                    "No subscriptions yet — add podcasts in the Subscriptions tab first.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().height(320.dp)) {
                    items(uiData.subscriptions, key = { it.id }) { sub ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { vm.toggleSource(sub.id) }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ArtworkImage(
                                url = sub.artworkUrl,
                                contentDescription = null,
                                modifier = Modifier
                                    .width(44.dp)
                                    .height(44.dp),
                                showNameFallback = sub.title,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(sub.title, style = MaterialTheme.typography.bodyLarge)
                                if (sub.author.isNotBlank()) {
                                    Text(
                                        sub.author,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Checkbox(
                                checked = sub.id in uiData.state.selectedSourceIds,
                                onCheckedChange = { vm.toggleSource(sub.id) },
                            )
                        }
                    }
                }
            }

            // ---- Delete (SE-4) ----
            if (!uiData.state.isNew) {
                Spacer(Modifier.height(24.dp))
                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(6.dp))
                    Text("Delete Slot", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Slot?") },
            text = { Text("This removes the Slot and its queue. Downloaded episodes remain in the cache.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        vm.delete(onDeleted = onDone)
                    },
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

/** Pastel swatch for the Slot card color picker; index 0 renders the "Default" swatch. */
@Composable
private fun ColorSwatch(
    index: Int,
    color: androidx.compose.ui.graphics.Color?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(if (selected) 32.dp else 28.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(color ?: MaterialTheme.colorScheme.surface)
                .border(
                    width = if (selected) 3.dp else 1.dp,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    shape = androidx.compose.foundation.shape.CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (color == null) {
                Text(
                    "A",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
