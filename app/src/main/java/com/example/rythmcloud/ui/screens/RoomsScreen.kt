package com.example.rythmcloud.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.example.rythmcloud.ui.viewmodels.RoomViewModel
import com.example.rythmcloud.data.entities.Song
import com.example.rythmcloud.other.Status
import com.example.rythmcloud.ui.viewmodels.MainViewModel
import androidx.compose.runtime.livedata.observeAsState

@Composable
fun RoomsScreen(
    viewModel: RoomViewModel,
    mainViewModel: MainViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.state.collectAsState()
    val catalogResource by mainViewModel.mediaItems.observeAsState(initial = null)
    var roomCode by remember { mutableStateOf("") }
    var songQuery by remember { mutableStateOf("") }
    val context = LocalContext.current
    val room = state.room
    val queuedIds = room?.queue.orEmpty().toSet()
    val matchingSongs = if (room?.isCurrentUserHost == true) {
        catalogResource?.data.orEmpty()
            .filter { song ->
                song.mediaId !in queuedIds &&
                    (song.title.contains(songQuery, ignoreCase = true) ||
                        song.subtitle.contains(songQuery, ignoreCase = true))
            }
            .take(20)
    } else {
        emptyList()
    }

    LaunchedEffect(Unit) {
        viewModel.connect()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text(
                    "Listening room",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f)
                )
                if (room != null) {
                    OutlinedButton(
                        onClick = {
                            if (room.isCurrentUserHost) {
                                viewModel.closeRoom()
                            } else {
                                viewModel.leaveRoom()
                            }
                        },
                        enabled = state.isConnected && !state.isBusy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            if (state.isBusy) {
                                if (room.isCurrentUserHost) "Closing..." else "Leaving..."
                            } else {
                                if (room.isCurrentUserHost) "Close" else "Leave"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                } else {
                    ConnectionBadge(state.isConnected, state.isConnecting)
                }
            }
        }

        when {
            room != null -> {
                item {
                    InviteCodeCard(
                        roomCode = room.code,
                        isHost = room.isCurrentUserHost,
                        isConnected = state.isConnected,
                        isConnecting = state.isConnecting,
                        onCopy = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                as ClipboardManager
                            clipboard.setPrimaryClip(
                                ClipData.newPlainText("Room code", room.code)
                            )
                            Toast.makeText(context, "Invite code copied", Toast.LENGTH_SHORT)
                                .show()
                        }
                    )
                }

                item {
                    SectionHeader(
                        title = "Listeners",
                        count = room.members.size,
                        icon = { Icon(Icons.Filled.Groups, contentDescription = null) }
                    )
                }
                items(room.members, key = { it.id }) { member ->
                    ParticipantRow(
                        name = member.displayName.ifBlank { "Listener" },
                        isHost = member.isHost,
                        isCurrentUser = member.id == room.currentUserId
                    )
                }

                item {
                    SectionHeader(
                        title = "Shared queue",
                        count = room.queue.size
                    )
                }
                if (room.queue.isEmpty()) {
                    item { EmptyQueueCard(isHost = room.isCurrentUserHost) }
                } else {
                    items(room.queue, key = { it }) { mediaId ->
                        val song = catalogResource?.data
                            ?.firstOrNull { it.mediaId == mediaId }
                        QueueSongRow(
                            title = song?.title ?: "Unavailable song",
                            subtitle = song?.subtitle.orEmpty(),
                            isHost = room.isCurrentUserHost,
                            isFirst = room.queue.firstOrNull() == mediaId,
                            isLast = room.queue.lastOrNull() == mediaId,
                            onMove = { offset ->
                                val reordered = room.queue.toMutableList()
                                val index = reordered.indexOf(mediaId)
                                val target = index + offset
                                if (target in reordered.indices) {
                                    val moved = reordered.removeAt(index)
                                    reordered.add(target, moved)
                                    viewModel.reorderQueue(reordered)
                                }
                            },
                            onRemove = { viewModel.removeQueueSong(mediaId) }
                        )
                    }
                }

                if (room.isCurrentUserHost) {
                    item {
                        OutlinedTextField(
                            value = songQuery,
                            onValueChange = { songQuery = it },
                            label = { Text("Find a song to add") },
                            singleLine = true,
                            leadingIcon = {
                                Icon(Icons.Filled.Search, contentDescription = null)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    when (catalogResource?.status) {
                        Status.ERROR -> item {
                            Text(
                                "Song catalog unavailable",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        null, Status.LOADING -> item {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .padding(8.dp)
                                    .size(24.dp),
                                strokeWidth = 2.dp
                            )
                        }
                        else -> {
                            if (matchingSongs.isEmpty()) {
                                item {
                                    Text(
                                        "No available songs match.",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            } else {
                                items(matchingSongs, key = Song::mediaId) { song ->
                                    AddQueueSongRow(
                                        song = song,
                                        enabled = !state.isBusy,
                                        onAdd = { viewModel.addQueueSong(song.mediaId) }
                                    )
                                }
                            }
                        }
                    }
                } else {
                    item {
                        Text(
                            "Only the host can edit the shared queue.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

            }

            state.isConnecting -> item {
                StatusCard(
                    title = "Connecting to listening rooms",
                    message = "Verifying your session with the room server.",
                    showProgress = true
                )
            }

            !state.isConnected -> {
                item {
                    StatusCard(
                        title = "You're offline",
                        message = "Connect to create or join a listening room."
                    )
                }
                item {
                    Button(onClick = viewModel::connect, modifier = Modifier.fillMaxWidth()) {
                        Text("Reconnect")
                    }
                }
            }

            else -> {
                item {
                    Text(
                        "Listen together in real time. Create a private room or enter an invite code.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
                item {
                    ElevatedCard(
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                "Start a room",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                "You'll be the host and control the shared queue and playback.",
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Button(
                                onClick = viewModel::createRoom,
                                enabled = !state.isBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (state.isBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text("Create room")
                                }
                            }
                        }
                    }
                }
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                "Join a room",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            OutlinedTextField(
                                value = roomCode,
                                onValueChange = {
                                    roomCode = it.filter(Char::isLetterOrDigit)
                                        .take(8)
                                        .uppercase()
                                },
                                label = { Text("8-character invite code") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedButton(
                                onClick = { viewModel.joinRoom(roomCode) },
                                enabled = !state.isBusy && roomCode.length == 8,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Join room")
                            }
                        }
                    }
                }
            }
        }

        state.error?.let { message ->
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun ConnectionBadge(isConnected: Boolean, isConnecting: Boolean) {
    val label = when {
        isConnected -> "Connected"
        isConnecting -> "Connecting"
        else -> "Offline"
    }
    val color = when {
        isConnected -> MaterialTheme.colorScheme.secondaryContainer
        isConnecting -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    Surface(color = color, shape = RoundedCornerShape(50), shadowElevation = 5.dp) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun InviteCodeCard(
    roomCode: String,
    isHost: Boolean,
    isConnected: Boolean,
    isConnecting: Boolean,
    onCopy: () -> Unit
) {
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "ROOM INVITE CODE",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        roomCode,
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(onClick = onCopy) {
                    Icon(
                        Icons.Filled.ContentCopy,
                        contentDescription = "Copy invite code",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(50), shadowElevation = 5.dp
                    ) {
                        Text(
                            if (isHost) "Host" else "Listener",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    ConnectionBadge(isConnected, isConnecting)
                }
                Text(
                    "Share this code so others can join",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    count: Int,
    icon: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        icon?.invoke()
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(50)
        ) {
            Text(
                count.toString(),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
    }
}

@Composable
private fun ParticipantRow(
    name: String,
    isHost: Boolean,
    isCurrentUser: Boolean
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            if (isCurrentUser) {
                Text(
                    "You",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            if (isHost) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        "Host",
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyQueueCard(isHost: Boolean) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("No songs in queue", style = MaterialTheme.typography.titleSmall)
            Text(
                if (isHost) {
                    "Search the catalog below to add the first song."
                } else {
                    "The host hasn't added any songs yet."
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun StatusCard(
    title: String,
    message: String,
    showProgress: Boolean = false
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (showProgress) {
                CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.dp)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    message,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
private fun QueueSongRow(
    title: String,
    subtitle: String,
    isHost: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                if (subtitle.isNotBlank()) {
                    Text(
                        subtitle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1
                    )
                }
            }
            if (isHost) {
                IconButton(onClick = { onMove(-1) }, enabled = !isFirst) {
                    Icon(Icons.Filled.ArrowUpward, contentDescription = "Move up")
                }
                IconButton(onClick = { onMove(1) }, enabled = !isLast) {
                    Icon(Icons.Filled.ArrowDownward, contentDescription = "Move down")
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove from queue")
                }
            }
        }
    }
}

@Composable
private fun AddQueueSongRow(
    song: Song,
    enabled: Boolean,
    onAdd: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(song.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                Text(
                    song.subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1
                )
            }
            TextButton(onClick = onAdd, enabled = enabled) {
                Text("Add")
            }
        }
    }
}
