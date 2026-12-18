package com.austonstewart.podslots.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.austonstewart.podslots.PodslotsApplication
import com.austonstewart.podslots.ui.common.viewModelFactory
import com.austonstewart.podslots.util.Formatters

/**
 * Settings tab (PRD §5.11): cache size slider, cellular toggle, daily refresh time,
 * Refresh Now. No FAB (UD-4).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val app = LocalContext.current.applicationContext as PodslotsApplication
    val vm: SettingsViewModel = viewModel(factory = viewModelFactory { SettingsViewModel(app.container) })
    val settings by vm.settings.collectAsStateWithLifecycle()
    val downloadedBytes by vm.downloadedBytes.collectAsStateWithLifecycle()
    val refreshState by vm.refreshState.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var showTimePicker by remember { mutableStateOf(false) }

    val maxMiB = remember { vm.maxCacheMiB(app) }

    LaunchedEffect(refreshState) {
        val state = refreshState
        if (state is com.austonstewart.podslots.ui.settings.RefreshUiState.Done) {
            snackbar.showSnackbar(state.summary)
            vm.consumeDone()
        } else if (state is com.austonstewart.podslots.ui.settings.RefreshUiState.Failed) {
            snackbar.showSnackbar("Refresh failed — try again later.")
            vm.consumeDone()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("Settings") }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // ---- ST-1: cache size ----
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Download cache size", style = MaterialTheme.typography.titleMedium)
                    Text(
                        settings?.let { s ->
                            "${Formatters.mib(s.cacheLimitMiB)} · using ${downloadedBytes / (1024 * 1024)} MiB"
                        } ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val currentLimit = settings?.cacheLimitMiB ?: 1024L
                // Local drag state; commit the stepped value on release (avoids fighting
                // the gesture with DB writes each frame).
                var dragValue by remember(currentLimit) { mutableStateOf(currentLimit.toFloat()) }
                Slider(
                    value = dragValue,
                    onValueChange = { raw ->
                        dragValue = raw
                    },
                    onValueChangeFinished = {
                        // step 256 MiB; min 256; max available storage (A-4)
                        val stepped = ((dragValue + 128) / 256).toLong() * 256
                        vm.setCacheLimitMiB(stepped.coerceIn(256, maxMiB.coerceAtLeast(256)))
                    },
                    valueRange = 256f..maxMiB.coerceAtLeast(256).toFloat(),
                )
                Text(
                    "Between 256 MiB and ${Formatters.mib(maxMiB)} (available storage). " +
                        "Changing this trims the cache immediately.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // ---- ST-2: cellular ----
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Download over cellular", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "When off, episode downloads wait for WiFi. Feed refreshes still run on any connection.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings?.cellularDownloadsEnabled ?: false,
                    onCheckedChange = vm::setCellularDownloads,
                )
            }

            // ---- ST-3: daily refresh time ----
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Daily refresh time", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Feeds refresh, new episodes download, and playlists rebuild at this time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(onClick = { showTimePicker = true }) {
                    Text(settings?.let { Formatters.timeOfDay(it.refreshTimeMinutes) } ?: "--:--")
                }
            }

            // ---- ST-4: Refresh Now ----
            Column {
                Button(
                    onClick = { vm.refreshNow() },
                    enabled = refreshState !is com.austonstewart.podslots.ui.settings.RefreshUiState.Running,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(),
                ) { Text("Refresh Now") }
                (refreshState as? com.austonstewart.podslots.ui.settings.RefreshUiState.Running)?.let { running ->
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(running.stage, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    if (showTimePicker && settings != null) {
        // ST-3: Material time picker, stored as local wall-clock time.
        val timeState = androidx.compose.material3.rememberTimePickerState(
            initialHour = settings!!.refreshTimeMinutes / 60,
            initialMinute = (settings!!.refreshTimeMinutes % 60),
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Daily refresh time") },
            text = {
                Column {
                    androidx.compose.material3.TimePicker(state = timeState)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Runs even when the app is closed; if the device is off, it runs at the next wake.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.setRefreshTimeMinutes(timeState.hour * 60 + timeState.minute)
                    showTimePicker = false
                }) { Text("Set") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("Cancel") }
            },
        )
    }
}
