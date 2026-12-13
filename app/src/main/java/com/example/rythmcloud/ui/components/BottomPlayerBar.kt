package com.example.rythmcloud.ui.components

import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bumptech.glide.Glide
import com.example.rythmcloud.R
import com.example.rythmcloud.data.entities.Song
import java.util.Locale

@Composable
fun BottomPlayerBar(
    song: Song?,
    currentPosition: Long,
    totalDuration: Long,
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeek: (Long) -> Unit,
    emptyQueueMessage: String = "No song selected",
) {
    val songTitle = song?.title
        ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
    val hasSong = songTitle != null
    val placeholderBackground = MaterialTheme.colorScheme.primary.toArgb()

    var isSeeking by remember { mutableStateOf(false) }
    var sliderPosition by remember { mutableFloatStateOf(currentPosition.toFloat()) }
    if (!isSeeking) {
        sliderPosition = currentPosition.toFloat()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AndroidView(
                modifier = Modifier.size(52.dp),
                factory = { context ->
                    ImageView(context).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                    }
                },
                update = { imageView ->
                    if (song != null && hasSong) {
                        imageView.background = null
                        Glide.with(imageView.context)
                            .load(song.imageUri)
                            .into(imageView)
                    } else {
                        Glide.with(imageView.context).clear(imageView)
                        imageView.setBackgroundColor(placeholderBackground)
                        imageView.setImageResource(R.drawable.ic_music)
                    }
                }
            )

            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = songTitle ?: emptyQueueMessage,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = song?.subtitle
                        ?.takeUnless { it.equals("null", ignoreCase = true) }
                        .orEmpty(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(onClick = onSkipPrevious, enabled = hasSong) {
                    Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous", tint = MaterialTheme.colorScheme.primary)
                }

                IconButton(onClick = onPlayPause, enabled = hasSong) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                IconButton(onClick = onSkipNext, enabled = hasSong) {
                    Icon(Icons.Filled.SkipNext, contentDescription = "Next", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }

        Slider(
            value = sliderPosition.coerceIn(0f, totalDuration.toFloat().coerceAtLeast(1f)),
            onValueChange = { value ->
                isSeeking = true
                sliderPosition = value
            },
            onValueChangeFinished = {
                isSeeking = false
                onSeek(sliderPosition.toLong())
            },
            valueRange = 0f..totalDuration.toFloat().coerceAtLeast(1f),
            enabled = hasSong,
            modifier = Modifier.fillMaxWidth(),
            colors = SliderDefaults.colors(activeTickColor = MaterialTheme.colorScheme.secondary,
                activeTrackColor = MaterialTheme.colorScheme.secondary,
                thumbColor = MaterialTheme.colorScheme.secondary,
                inactiveTrackColor = MaterialTheme.colorScheme.secondary )
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = formatDuration(currentPosition), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(text = formatDuration(totalDuration), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
}
