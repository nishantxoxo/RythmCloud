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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.rythmcloud.data.entities.Song
import com.example.rythmcloud.data.playlist.PlaylistDetail
import com.example.rythmcloud.data.playlist.PlaylistSummary
import com.example.rythmcloud.other.Status
import com.example.rythmcloud.ui.viewmodels.PlaylistViewModel

@Composable
fun PlaylistsScreen(
    viewModel: PlaylistViewModel,
    onBack: () -> Unit,
    onSongClick: (Song) -> Unit
) {
    val playlistsResource by viewModel.playlists.observeAsState(initial = null)
    val selectedResource by viewModel.selectedPlaylist.observeAsState(initial = null)
    val catalogResource by viewModel.catalogSongs.observeAsState(initial = null)
    val isBusy by viewModel.isBusy.observeAsState(initial = false)
    val errorMessage by viewModel.errorMessage.observeAsState(initial = null)
    var selectedPlaylistId by remember { mutableStateOf<String?>(null) }
    var showAddSongs by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<PlaylistSummary?>(null) }
    var deleteTarget by remember { mutableStateOf<PlaylistSummary?>(null) }
    var playlistName by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        viewModel.loadPlaylists()
        viewModel.loadSongCatalog()
    }

    val selectedPlaylist = selectedResource?.data
    LaunchedEffect(playlistsResource?.data, selectedPlaylistId) {
        if (
            selectedPlaylistId != null &&
            playlistsResource?.data?.none { it.id == selectedPlaylistId } == true
        ) {
            selectedPlaylistId = null
            showAddSongs = false
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    if (selectedPlaylistId != null) {
                        selectedPlaylistId = null
                        showAddSongs = false
                        viewModel.closePlaylist()
                    } else {
                        onBack()
                    }
                }
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = selectedPlaylist?.name ?: if (selectedPlaylistId == null) "Playlists" else "Playlist",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (selectedPlaylistId == null) {
                IconButton(
                    onClick = {
                        playlistName = ""
                        showCreateDialog = true
                    }
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Create playlist")
                }
            } else if (selectedPlaylist != null) {
                IconButton(
                    onClick = {
                        playlistName = selectedPlaylist.name
                        renameTarget = PlaylistSummary(
                            selectedPlaylist.id,
                            selectedPlaylist.name,
                            selectedPlaylist.songs.size
                        )
                    },
                    enabled = !isBusy
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = "Rename playlist")
                }
                IconButton(
                    onClick = {
                        deleteTarget = PlaylistSummary(
                            selectedPlaylist.id,
                            selectedPlaylist.name,
                            selectedPlaylist.songs.size
                        )
                    },
                    enabled = !isBusy
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete playlist")
                }
            }
        }

        errorMessage?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        if (selectedPlaylistId == null) {
            PlaylistList(
                resource = playlistsResource,
                isBusy = isBusy,
                onRetry = viewModel::loadPlaylists,
                onOpen = { playlist ->
                    selectedPlaylistId = playlist.id
                    viewModel.openPlaylist(playlist.id)
                },
                onRename = { playlist ->
                    playlistName = playlist.name
                    renameTarget = playlist
                },
                onDelete = { playlist -> deleteTarget = playlist }
            )
        } else {
            when {
                selectedResource == null || selectedResource?.status == Status.LOADING -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }

                selectedResource?.status == Status.ERROR -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text("Could not load playlist")
                        TextButton(onClick = {
                            selectedPlaylistId?.let(viewModel::openPlaylist)
                        }) {
                            Text("Retry")
                        }
                    }
                }

                selectedPlaylist != null -> {
                    PlaylistDetails(
                        playlist = selectedPlaylist,
                        catalogSongs = catalogResource?.data.orEmpty(),
                        catalogLoading = catalogResource?.status == Status.LOADING,
                        catalogError = catalogResource?.status == Status.ERROR,
                        showAddSongs = showAddSongs,
                        isBusy = isBusy,
                        onToggleAddSongs = { showAddSongs = !showAddSongs },
                        onRetryCatalog = viewModel::loadSongCatalog,
                        onPlaySong = onSongClick,
                        onAddSong = { viewModel.addSong(selectedPlaylist.id, it) },
                        onRemoveSong = { viewModel.removeSong(selectedPlaylist.id, it) },
                        onMoveSong = { index, offset ->
                            val reordered = selectedPlaylist.songs.map { it.mediaId }.toMutableList()
                            val targetIndex = index + offset
                            if (targetIndex in reordered.indices) {
                                val movedSong = reordered.removeAt(index)
                                reordered.add(targetIndex, movedSong)
                                viewModel.reorderSongs(selectedPlaylist.id, reordered)
                            }
                        },
                    )
                }
            }
        }
    }

    if (showCreateDialog || renameTarget != null) {
        val isRename = renameTarget != null
        AlertDialog(
            onDismissRequest = {
                showCreateDialog = false
                renameTarget = null
            },
            title = { Text(if (isRename) "Rename playlist" else "New playlist") },
            text = {
                OutlinedTextField(
                    value = playlistName,
                    onValueChange = { playlistName = it.take(60) },
                    label = { Text("Playlist name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    enabled = playlistName.isNotBlank() && !isBusy,
                    onClick = {
                        if (isRename) {
                            renameTarget?.let {
                                viewModel.renamePlaylist(it.id, playlistName)
                            }
                        } else {
                            viewModel.createPlaylist(playlistName)
                        }
                        showCreateDialog = false
                        renameTarget = null
                    }
                ) {
                    Text(if (isRename) "Save" else "Create")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showCreateDialog = false
                    renameTarget = null
                }) {
                    Text("Cancel")
                }
            }
        )
    }

    deleteTarget?.let { playlist ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete playlist?") },
            text = { Text("“${playlist.name}” and its song order will be deleted.") },
            confirmButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = {
                        viewModel.deletePlaylist(playlist.id)
                        deleteTarget = null
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun PlaylistList(
    resource: com.example.rythmcloud.other.Resource<List<PlaylistSummary>>?,
    isBusy: Boolean,
    onRetry: () -> Unit,
    onOpen: (PlaylistSummary) -> Unit,
    onRename: (PlaylistSummary) -> Unit,
    onDelete: (PlaylistSummary) -> Unit
) {
    when {
        resource == null || resource.status == Status.LOADING -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator()
            }
        }

        resource.status == Status.ERROR && resource.data == null -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(resource.message ?: "Failed to load playlists")
                TextButton(onClick = onRetry) { Text("Retry") }
            }
        }

        resource.data.isNullOrEmpty() -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("No playlists yet. Create one to get started.")
            }
        }

        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(resource.data.orEmpty()) { _, playlist ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clickable(enabled = !isBusy) { onOpen(playlist) },
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable(enabled = !isBusy) { onOpen(playlist) }
                                    .padding(vertical = 8.dp)
                            ) {
                                Text(playlist.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${playlist.songCount} songs",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onRename(playlist) }, enabled = !isBusy) {
                                Icon(Icons.Filled.Edit, contentDescription = "Rename ${playlist.name}")
                            }
                            IconButton(onClick = { onDelete(playlist) }, enabled = !isBusy) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete ${playlist.name}")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistDetails(
    playlist: PlaylistDetail,
    catalogSongs: List<Song>,
    catalogLoading: Boolean,
    catalogError: Boolean,
    showAddSongs: Boolean,
    isBusy: Boolean,
    onToggleAddSongs: () -> Unit,
    onRetryCatalog: () -> Unit,
    onPlaySong: (Song) -> Unit,
    onAddSong: (Song) -> Unit,
    onRemoveSong: (Song) -> Unit,
    onMoveSong: (Int, Int) -> Unit
) {
    val currentSongIds = playlist.songs.mapTo(mutableSetOf()) { it.mediaId }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (playlist.songs.isEmpty()) {
            item {
                Text(
                    "This playlist is empty. Add songs from the catalog.",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        itemsIndexed(playlist.songs, key = { _, song -> song.mediaId }) { index, song ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clickable { onPlaySong(song) }
                    .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        song.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        song.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = { onMoveSong(index, -1) },
                    enabled = !isBusy && index > 0
                ) {
                    Icon(Icons.Filled.ArrowUpward, contentDescription = "Move up")
                }
                IconButton(
                    onClick = { onMoveSong(index, 1) },
                    enabled = !isBusy && index < playlist.songs.lastIndex
                ) {
                    Icon(Icons.Filled.ArrowDownward, contentDescription = "Move down")
                }
                IconButton(
                    onClick = { onRemoveSong(song) },
                    enabled = !isBusy
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove song")
                }
            }
        }

        item {
            Button(
                onClick = onToggleAddSongs,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Icon(
                    if (showAddSongs) Icons.AutoMirrored.Filled.ArrowBack else Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.size(8.dp))
                Text(if (showAddSongs) "Done adding songs" else "Add songs")
            }
        }

        if (showAddSongs) {
            when {
                catalogLoading -> item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                    }
                }

                catalogError -> item {
                    TextButton(onClick = onRetryCatalog) {
                        Text("Could not load songs. Retry")
                    }
                }

                else -> {
                    val availableSongs = catalogSongs.filterNot { it.mediaId in currentSongIds }
                    if (availableSongs.isEmpty()) {
                        item {
                            Text(
                                "All available songs are already in this playlist.",
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        itemsIndexed(availableSongs, key = { _, song -> song.mediaId }) { _, song ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        song.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { onAddSong(song) },
                                    enabled = !isBusy
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = "Add ${song.title}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
