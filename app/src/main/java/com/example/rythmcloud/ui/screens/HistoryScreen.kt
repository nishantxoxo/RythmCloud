package com.example.rythmcloud.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.rythmcloud.data.history.RecentPlay
import com.example.rythmcloud.other.Status
import com.example.rythmcloud.ui.viewmodels.MainViewModel
import java.util.Locale

@Composable
fun HistoryScreen(
    mainViewModel: MainViewModel,
    userId: String,
    onBack: () -> Unit,
    onResumeSong: (RecentPlay) -> Unit
) {
    val historyResource by mainViewModel.playbackHistory.observeAsState(initial = null)
    val syncError by mainViewModel.historySyncError.observeAsState(initial = null)

    LaunchedEffect(userId) {
        mainViewModel.loadPlaybackHistory(userId)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                "Recently played",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { mainViewModel.loadPlaybackHistory(userId) }) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh history")
            }
        }

        syncError?.let {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = mainViewModel::clearHistorySyncError) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Dismiss sync error")
                }
            }
        }

        when {
            historyResource == null || historyResource?.status == Status.LOADING -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            historyResource?.status == Status.ERROR && historyResource?.data == null -> {
                HistoryMessage(
                    text = historyResource?.message ?: "Unable to load listening history",
                    onRetry = { mainViewModel.loadPlaybackHistory(userId) }
                )
            }

            historyResource?.data.isNullOrEmpty() -> {
                HistoryMessage(
                    text = "Your listening history will appear here."
                )
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(
                        items = historyResource?.data.orEmpty(),
                        key = { it.song.mediaId }
                    ) { recentPlay ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onResumeSong(recentPlay) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Filled.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Spacer(Modifier.size(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    recentPlay.song.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${recentPlay.song.subtitle}  •  Continue from ${
                                        formatPosition(recentPlay.positionMs)
                                    }",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { onResumeSong(recentPlay) }) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = "Resume playback")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryMessage(text: String, onRetry: (() -> Unit)? = null) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onRetry != null) {
            IconButton(onClick = onRetry) {
                Icon(Icons.Filled.Refresh, contentDescription = "Retry")
            }
        }
    }
}

private fun formatPosition(positionMs: Long): String {
    val totalSeconds = (positionMs / 1000L).coerceAtLeast(0L)
    return String.format(
        Locale.getDefault(),
        "%02d:%02d",
        totalSeconds / 60,
        totalSeconds % 60
    )
}
