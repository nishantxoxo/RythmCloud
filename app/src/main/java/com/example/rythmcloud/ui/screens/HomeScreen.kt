package com.example.rythmcloud.ui.screens

import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.Image
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.bumptech.glide.Glide
import com.example.rythmcloud.data.entities.Song
import com.example.rythmcloud.R
import com.example.rythmcloud.data.local.DownloadStatus
import com.example.rythmcloud.data.local.OfflineTrack
import com.example.rythmcloud.other.Status
import com.example.rythmcloud.ui.viewmodels.MainViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    mainViewModel: MainViewModel,
    userId: String,
    onSongClick: (Song) -> Unit,
    onSettingsClick: () -> Unit,
    onPlaylistsClick: () -> Unit,
    onHistoryClick: () -> Unit,
    onRoomsClick: () -> Unit,
    onDownloadsClick: () -> Unit,
) {
    val songsResource by mainViewModel.mediaItems.observeAsState(initial = null)
    val searchResource by mainViewModel.searchResults.observeAsState(initial = null)
    val favoritesResource by mainViewModel.favoriteSongs.observeAsState(initial = null)
    val favoriteMediaIds by mainViewModel.favoriteMediaIds.observeAsState(initial = emptySet())
    val pendingFavoriteIds by mainViewModel.pendingFavoriteIds.observeAsState(initial = emptySet())
    val favoriteActionError by mainViewModel.favoriteActionError.observeAsState(initial = null)
    val offlineTracks by mainViewModel.offlineTracks.observeAsState(initial = emptyMap())
    val downloadActionError by mainViewModel.downloadActionError.observeAsState(initial = null)
    var query by remember { mutableStateOf("") }
    var showFavorites by remember { mutableStateOf(false) }
    val isSearching = query.isNotBlank()
    val searchedSongs = if (isSearching) {
        searchResource?.data.orEmpty()
    } else {
        songsResource?.data.orEmpty()
    }
    val songs = if (showFavorites) {
        if (isSearching) searchedSongs.filter { it.mediaId in favoriteMediaIds }
        else favoritesResource?.data.orEmpty()
    } else {
        searchedSongs
    }
    val isLoading = if (showFavorites && !isSearching) {
        favoritesResource == null || favoritesResource?.status == Status.LOADING
    } else {
        songsResource == null || songsResource?.status == Status.LOADING
    }
    val isSearchLoading = isSearching && searchResource?.status == Status.LOADING
    val searchError = isSearching && searchResource?.status == Status.ERROR
    val favoritesError = showFavorites &&
        !isSearching &&
        favoritesResource?.status == Status.ERROR
    val canChangeFavorites = userId.isNotBlank()

    @OptIn(FlowPreview::class)
    LaunchedEffect(userId) {
        mainViewModel.loadFavorites(userId)
        snapshotFlow { query }
            .debounce(350)
            .distinctUntilChanged()
            .collectLatest { value ->
                if (value.isBlank()) {
                    mainViewModel.clearSearch()
                } else {
                    mainViewModel.searchSongs(value)
                }
            }
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 28.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.app_logo),
                        contentDescription = "RythmCloud logo",
                        modifier = Modifier.height(48.dp),
                        contentScale = ContentScale.Fit
                    )
                    Text(
                        "RythmCloud",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                HorizontalDivider()
                NavigationDrawerItem(
                    label = { Text("Downloads") },
                    selected = false,
                    icon = { Icon(Icons.Filled.Download, contentDescription = null) },
                    onClick = {
                        coroutineScope.launch {
                            drawerState.close()
                            onDownloadsClick()
                        }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
                NavigationDrawerItem(
                    label = { Text("History") },
                    selected = false,
                    icon = { Icon(Icons.Filled.History, contentDescription = null) },
                    onClick = {
                        coroutineScope.launch {
                            drawerState.close()
                            onHistoryClick()
                        }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Playlists") },
                    selected = false,
                    icon = {
                        Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null)
                    },
                    onClick = {
                        coroutineScope.launch {
                            drawerState.close()
                            onPlaylistsClick()
                        }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 8.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { coroutineScope.launch { drawerState.open() } },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(Icons.Filled.Menu, contentDescription = "Open navigation drawer")
                }
//                Image(
//                    painter = painterResource(R.drawable.app_logo),
//                    contentDescription = "RythmCloud logo",
//                    modifier = Modifier.size(40.dp),
//                    contentScale = ContentScale.Crop
//                )
                Text(
                    "RythmCloud",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 1.dp)
                )
            }
            Row {
                IconButton(onClick = onRoomsClick) {
                    Icon(Icons.Filled.Groups, contentDescription = "Listening room")
                }
                IconButton(onClick = onSettingsClick) {
                    Icon(Icons.Filled.AccountCircle, contentDescription = "Settings")
                }
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            singleLine = true,
            leadingIcon = {
                Icon(Icons.Filled.Search, contentDescription = "Search")
            },
            shape = RoundedCornerShape(100),
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                    }
                }
            },
            placeholder = { Text("Search songs or artists") }
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = !showFavorites,
                onClick = { showFavorites = false },
                label = { Text("All songs") }
            )
            FilterChip(
                selected = showFavorites,
                onClick = {
                    showFavorites = true
                    if (favoritesResource?.status == Status.ERROR) {
                        mainViewModel.loadFavorites(userId)
                    }
                },
                label = { Text("Favorites") }
            )
        }

        favoriteActionError?.let { message ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = mainViewModel::clearFavoriteActionError) {
                    Text("Dismiss")
                }
            }
        }
        downloadActionError?.let { message ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = mainViewModel::clearDownloadActionError) {
                    Text("Dismiss")
                }
            }
        }

        when {
            isLoading || isSearchLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            searchError -> {
                SearchMessage(
                    message = "Search failed",
                    actionLabel = "Retry",
                    onAction = { mainViewModel.searchSongs(query) },
                    modifier = Modifier.weight(1f)
                )
            }

            favoritesError -> {
                SearchMessage(
                    message = favoritesResource?.message ?: "Failed to load favorites",
                    actionLabel = "Retry",
                    onAction = { mainViewModel.loadFavorites(userId) },
                    modifier = Modifier.weight(1f)
                )
            }

            songs.isEmpty() -> {
                SearchMessage(
                    message = when {
                        isSearching && showFavorites -> "No matching favorite songs"
                        isSearching -> "No matching songs"
                        showFavorites -> "No favorite songs yet"
                        else -> "No songs available"
                    },
                    actionLabel = if (isSearching || showFavorites) null else "Retry",
                    onAction = if (isSearching || showFavorites) null else {
                        { mainViewModel.clearSearch() }
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            else -> {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(songs) { song ->
                        SongListItem(
                            song = song,
                            offlineTrack = offlineTracks[song.mediaId],
                            isFavorite = song.mediaId in favoriteMediaIds,
                            favoriteEnabled = canChangeFavorites &&
                                song.mediaId !in pendingFavoriteIds,
                            onClick = { onSongClick(song) },
                            onFavoriteClick = { mainViewModel.toggleFavorite(song, userId) },
                            onDownloadClick = { mainViewModel.downloadTrack(song) },
                            onCancelDownload = {
                                mainViewModel.cancelTrackDownload(song.mediaId)
                            },
                            onRemoveDownload = {
                                mainViewModel.removeTrackDownload(song.mediaId)
                            }
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun SearchMessage(
    message: String,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = message,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (actionLabel != null && onAction != null) {
                IconButton(onClick = onAction) {
                    Icon(Icons.Filled.Refresh, contentDescription = actionLabel)
                }
            }
        }
    }
}

@Composable
fun SongListItem(
    song: Song,
    offlineTrack: OfflineTrack?,
    isFavorite: Boolean,
    favoriteEnabled: Boolean,
    onClick: () -> Unit,
    onFavoriteClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onCancelDownload: () -> Unit,
    onRemoveDownload: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                song.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            when (offlineTrack?.downloadStatus) {
                DownloadStatus.QUEUED -> Text(
                    "Queued for download",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                DownloadStatus.DOWNLOADING -> {
                    val progress = offlineTrack.downloadProgress
                    Text(
                        if (progress >= 0) "Downloading $progress%" else "Downloading",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                DownloadStatus.AVAILABLE -> Text(
                    "Available offline",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                DownloadStatus.FAILED -> Text(
                    offlineTrack.downloadError ?: "Download failed - tap to retry",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Text(
                song.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(
            onClick = onFavoriteClick,
            enabled = favoriteEnabled
        ) {
            Icon(
                imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
                tint = if (isFavorite) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        when (offlineTrack?.downloadStatus) {
            DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> {
                if (offlineTrack.downloadStatus == DownloadStatus.DOWNLOADING &&
                    offlineTrack.downloadProgress >= 0
                ) {
                    CircularProgressIndicator(
                        progress = { offlineTrack.downloadProgress / 100f },
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp
                    )
                }
                IconButton(onClick = onCancelDownload) {
                    Icon(Icons.Filled.Close, contentDescription = "Cancel download")
                }
            }
            DownloadStatus.AVAILABLE -> IconButton(onClick = onRemoveDownload) {
                Icon(Icons.Filled.Delete, contentDescription = "Remove offline download")
            }
            DownloadStatus.FAILED -> {
                IconButton(onClick = onDownloadClick) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Retry download")
                }
                IconButton(onClick = onRemoveDownload) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove failed download")
                }
            }
            else -> IconButton(onClick = onDownloadClick) {
                Icon(
                    Icons.Filled.CloudDownload,
                    contentDescription = "Download for offline listening"
                )
            }
        }
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                modifier = Modifier.size(36.dp).clip(CircleShape),
                factory = { context ->
                    ImageView(context).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    }
                },
                update = { imageView ->
                    Glide.with(imageView.context).load(song.imageUri).into(imageView)
                }
            )
        }
    }
}
