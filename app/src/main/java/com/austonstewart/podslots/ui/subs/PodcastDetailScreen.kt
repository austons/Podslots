package com.austonstewart.podslots.ui.subs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.austonstewart.podslots.PodslotsApplication
import com.austonstewart.podslots.data.db.entity.DownloadStatus
import com.austonstewart.podslots.ui.common.ArtworkImage
import com.austonstewart.podslots.ui.common.ZebraRow
import com.austonstewart.podslots.ui.common.viewModelFactory
import com.austonstewart.podslots.util.Formatters

/**
 * Add Podcast flow (PRD §5.7): search-first (AD-2); RSS URL available from the title
 * bar (AD-1).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddPodcastScreen(
    onDone: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as PodslotsApplication
    val vm: SubsViewModel = viewModel(factory = viewModelFactory {
        SubsViewModel(app.container.subscriptionRepository)
    })

    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<com.austonstewart.podslots.data.network.ITunesSearchApi.SearchResult>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var dialogError by remember { mutableStateOf<String?>(null) }
    var showRssDialog by remember { mutableStateOf(false) }
    var rssUrl by remember { mutableStateOf("") }
    val snackbar = remember { SnackbarHostState() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add Podcast") },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = { showRssDialog = true }) { Text("RSS") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ---- AD-2: iTunes search (primary) ----
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search podcasts") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        searching = true
                        searchError = null
                        vm.search(
                            term = query,
                            onResults = {
                                results = it
                                searching = false
                            },
                            onError = { message ->
                                searchError = message
                                searching = false
                            },
                        )
                    },
                    enabled = query.isNotBlank() && !searching,
                ) { Text("Search") }
            }

            searchError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(results, key = { _, r -> r.collectionId ?: r.feedUrl.hashCode().toLong() }) { _, result ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ArtworkImage(
                            url = result.artwork,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            showNameFallback = result.displayName,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(result.displayName, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                result.displayAuthor,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = {
                            vm.addFromSearch(
                                result = result,
                                onSuccess = onDone,
                                onError = { message ->
                                    searching = false
                                    searchError = message
                                },
                            )
                        }) { Text("Subscribe") }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    // AD-1: RSS URL entry prompt from the title bar.
    if (showRssDialog) {
        AlertDialog(
            onDismissRequest = { showRssDialog = false },
            title = { Text("Add by RSS URL") },
            text = {
                OutlinedTextField(
                    value = rssUrl,
                    onValueChange = { rssUrl = it },
                    label = { Text("Podcast RSS URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = rssUrl.isNotBlank(),
                    onClick = {
                        showRssDialog = false
                        vm.addByUrl(
                            rawUrl = rssUrl,
                            onSuccess = onDone,
                            onError = { message -> dialogError = message },
                        )
                    },
                ) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showRssDialog = false }) { Text("Cancel") }
            },
        )
    }

    // AD-1: blocking error dialog with Try again / Dismiss.
    dialogError?.let { message ->
        AlertDialog(
            onDismissRequest = { dialogError = null },
            title = { Text("Couldn't add podcast") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = {
                    dialogError = null
                    showRssDialog = true
                }) { Text("Try again") }
            },
            dismissButton = {
                TextButton(onClick = { dialogError = null }) { Text("Dismiss") }
            },
        )
    }
}

/**
 * Podcast detail page (PRD §5.8): header, paged episode list, download + play,
 * unsubscribe.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastDetailScreen(
    subscriptionId: Long,
    onBack: () -> Unit,
    onPlayEpisode: (Long) -> Unit,
) {
    val app = LocalContext.current.applicationContext as PodslotsApplication
    val container = app.container
    val vm: PodcastDetailViewModel = viewModel(key = "podcast-$subscriptionId", factory = viewModelFactory {
        PodcastDetailViewModel(container)
    })
    vm.init(subscriptionId)

    val show by vm.show.collectAsStateWithLifecycle()
    val paged by vm.paged.collectAsStateWithLifecycle()
    val downloadStates by vm.downloadStates.collectAsStateWithLifecycle()
    val pendingPlay by vm.pendingPlay.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showUnsubscribeConfirm by remember { mutableStateOf(false) }

    // PD-3: once the download completes, open the single-episode player.
    LaunchedEffect(pendingPlay) {
        pendingPlay?.let { episodeId ->
            vm.consumePendingPlay()
            onPlayEpisode(episodeId)
        }
    }

    val errorMessage by vm.errorEvents.collectAsStateWithLifecycle(initialValue = null)
    LaunchedEffect(errorMessage) {
        errorMessage?.let { snackbar.showSnackbar(it) }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(show?.title ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    // PD-1: website link opens in external browser.
                    if (show?.websiteUrl != null) {
                        IconButton(onClick = { vm.openWebsite(app) }) {
                            Icon(Icons.Filled.Language, contentDescription = "Open website")
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            show?.let { sub ->
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ArtworkImage(
                            url = sub.artworkUrl,
                            contentDescription = sub.title,
                            modifier = Modifier.size(96.dp),
                            showNameFallback = sub.title,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(sub.title, style = MaterialTheme.typography.titleLarge, maxLines = 2)
                            Text(
                                sub.author,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "${paged.total}+ episodes",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (sub.description.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            sub.description,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { showUnsubscribeConfirm = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Unsubscribe", color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            // PD-2: 10 most recent, Load more appends the next page of 10.
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(paged.visible) { index, episode ->
                    val downloadState = downloadStates[episode.id]
                    ZebraRow(index, Modifier.fillMaxWidth()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ArtworkImage(
                                url = episode.artworkUrl ?: show?.artworkUrl,
                                contentDescription = null,
                                modifier = Modifier.size(40.dp),
                                showNameFallback = null,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(episode.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    Formatters.clock(episode.durationSec),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                when {
                                    downloadState is DownloadUiState.Downloading ->
                                        LinearProgressIndicator(
                                            progress = { downloadState.progress / 100f },
                                            modifier = Modifier.fillMaxWidth().height(4.dp),
                                        )
                                    episode.downloadStatus == DownloadStatus.DOWNLOADED ->
                                        Text(
                                            "Downloaded",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary,
                                        )
                                    episode.downloadStatus == DownloadStatus.FAILED ->
                                        Text(
                                            "Download failed",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                }
                            }
                            when {
                                downloadState is DownloadUiState.Downloading -> {}
                                episode.downloadStatus == DownloadStatus.DOWNLOADING -> {}
                                else -> IconButton(onClick = { vm.onEpisodeTapped(episode.id) }) {
                                    Icon(
                                        if (episode.downloadStatus == DownloadStatus.DOWNLOADED) {
                                            Icons.Filled.PlayArrow
                                        } else {
                                            Icons.Filled.Download
                                        },
                                        contentDescription = if (episode.downloadStatus == DownloadStatus.DOWNLOADED) {
                                            "Play ${episode.title}"
                                        } else {
                                            "Download ${episode.title}"
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    // Load more (PD-2)
                    if (paged.hasMore) {
                        TextButton(
                            onClick = { vm.loadMore() },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Load more") }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    if (showUnsubscribeConfirm) {
        AlertDialog(
            onDismissRequest = { showUnsubscribeConfirm = false },
            title = { Text("Unsubscribe from ${show?.title}?") },
            text = { Text("All episodes from this show will be deleted and removed from your Slot queues. Cached audio is deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    showUnsubscribeConfirm = false
                    vm.unsubscribe(onDone = onBack)
                }) { Text("Unsubscribe", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showUnsubscribeConfirm = false }) { Text("Cancel") }
            },
        )
    }
}
