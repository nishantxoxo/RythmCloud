package com.example.rythmcloud.player

import android.support.v4.media.MediaMetadataCompat
import com.example.rythmcloud.data.entities.Song

fun MediaMetadataCompat.toSong() : Song?{
    val mediaDescription = description ?: return null
    val mediaId = mediaDescription.mediaId?.takeIf(String::isNotBlank) ?: return null
    val title = mediaDescription.title
        ?.toString()
        ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        ?: return null

    return Song(
        mediaId = mediaId,
        title = title,
        subtitle = mediaDescription.subtitle?.toString()
            ?.takeUnless { it.equals("null", ignoreCase = true) }
            .orEmpty(),
        songUri = mediaDescription.mediaUri?.toString()
            ?.takeUnless { it.equals("null", ignoreCase = true) }
            .orEmpty(),
        imageUri = mediaDescription.iconUri?.toString()
            ?.takeUnless { it.equals("null", ignoreCase = true) }
            .orEmpty()
    )
}