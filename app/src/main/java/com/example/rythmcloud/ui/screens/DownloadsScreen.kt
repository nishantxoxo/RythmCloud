package com.example.rythmcloud.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import com.example.rythmcloud.data.local.DownloadStatus
import com.example.rythmcloud.data.local.OfflineTrack
import com.example.rythmcloud.data.sync.PendingSyncWorker
import com.example.rythmcloud.ui.viewmodels.MainViewModel
import java.util.Locale

@Composable
fun DownloadsScreen(
    mainViewModel: MainViewModel,
    userId: String,
    onBack: () -> Unit,
    onSongClick: (OfflineTrack) -> Unit
) {
    val offlineTracks by mainViewModel.offlineTracks.observeAsState(initial = emptyMap())
    val storageUsage by mainViewModel.downloadStorageUsage.observeAsState()
    val downloadError by mainViewModel.downloadActionError.observeAsState()
    val pendingActions by mainViewModel.pendingSyncActions.observeAsState(initial = emptyList())
    val syncActionError by mainViewModel.librarySyncActionError.observeAsState()
    val syncWork by remember(userId) {
        mainViewModel.observePendingSyncWork(userId)
    }.observeAsState(initial = emptyList())
    var showClearConfirmation by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        mainViewModel.refreshDownloadStorageUsage()
    }

    val downloads = offlineTracks.values
        .filter { it.downloadStatus != DownloadStatus.NOT_DOWNLOADED }
        .sortedBy { it.song.title.lowercase(Locale.ROOT) }
    val activeSync = syncWork.firstOrNull {
        it.state == WorkInfo.State.RUNNING ||
            it.state == WorkInfo.State.ENQUEUED ||
            it.state == WorkInfo.State.BLOCKED
    }
    val failedSync = syncWork.firstOrNull { it.state == WorkInfo.State.FAILED }
    val syncMessage = when {
        pendingActions.isEmpty() -> "All favorites and listening history are synced"
        activeSync?.state == WorkInfo.State.RUNNING -> "Syncing ${pendingActions.size} change(s)…"
        activeSync != null && activeSync.runAttemptCount > 0 ->
            "Waiting to retry ${pendingActions.size} pending change(s)"
        activeSync != null -> "Waiting for a connection to sync ${pendingActions.size} change(s)"
        failedSync != null -> failedSync.outputData.getString(PendingSyncWorker.KEY_ERROR)
            ?: "Sync failed. Your local changes are still saved."
        else -> "${pendingActions.size} change(s) waiting to sync"
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                "Downloads & library",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f)
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp,
                end = 16.dp,
                bottom = 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            downloadError?.let { message ->
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 16.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                message,
                                modifier = Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            TextButton(onClick = mainViewModel::clearDownloadActionError) {
                                Text("Dismiss")
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Offline storage",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            storageUsage?.let {
                                "${formatBytes(it.usedBytes)} used by offline audio · " +
                                    "${formatBytes(it.availableBytes)} available on device"
                            } ?: "Calculating storage usage…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        if (downloads.isNotEmpty() || (storageUsage?.usedBytes ?: 0L) > 0L) {
                            OutlinedButton(
                                onClick = { showClearConfirmation = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.DeleteSweep, contentDescription = null)
                                Text("  Remove all downloads")
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.CloudSync,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                "  Favorites & history sync",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        Text(
                            syncMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (failedSync != null && activeSync == null) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            }
                        )
                        syncActionError?.let { message ->
                            Text(message, color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = mainViewModel::clearLibrarySyncActionError) {
                                Text("Dismiss")
                            }
                        }
                        if (pendingActions.isNotEmpty() && activeSync == null) {
                            Button(
                                onClick = { mainViewModel.retryPendingSync(userId) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null)
                                Text("  Sync now")
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    "Tracks on this device (${downloads.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            if (downloads.isEmpty()) {
                item {
                    Text(
                        "No downloads yet. Download tracks from the home screen to listen offline.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                }
            } else {
                items(downloads, key = { it.song.mediaId }) { track ->
                    SongListItem(
                        song = track.song,
                        offlineTrack = track,
                        isFavorite = false,
                        favoriteEnabled = false,
                        onClick = { onSongClick(track) },
                        onFavoriteClick = {},
                        onDownloadClick = { mainViewModel.retryDownloadTrack(track.song.mediaId) },
                        onCancelDownload = { mainViewModel.cancelTrackDownload(track.song.mediaId) },
                        onRemoveDownload = { mainViewModel.removeTrackDownload(track.song.mediaId) }
                    )
                }
            }
        }
    }

    if (showClearConfirmation) {
        AlertDialog(
            onDismissRequest = { showClearConfirmation = false },
            title = { Text("Remove all downloads?") },
            text = {
                Text(
                    "This removes downloaded and incomplete audio files from this device. " +
                        "Your favorites, history, and cloud library will not be deleted."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirmation = false
                        mainViewModel.clearAllDownloads()
                    }
                ) {
                    Text("Remove all")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmation = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unitIndex = -1
    do {
        value /= 1024.0
        unitIndex += 1
    } while (value >= 1024.0 && unitIndex < units.lastIndex)
    return String.format(Locale.US, "%.1f %s", value, units[unitIndex])
}
