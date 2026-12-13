package com.example.rythmcloud.player

import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ARTIST
import androidx.core.net.toUri
import com.example.rythmcloud.data.remote.MusicDatabase
import com.example.rythmcloud.player.State.STATE_CREATED
import com.example.rythmcloud.player.State.STATE_ERROR
import com.example.rythmcloud.player.State.STATE_INITIALIZED
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.source.ConcatenatingMediaSource
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory
import com.google.android.exoplayer2.source.ProgressiveMediaSource
import com.google.android.exoplayer2.upstream.DefaultDataSourceFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

class BackendMusicSource  @Inject constructor(
    private val musicDatabase: MusicDatabase
){



    var songs = emptyList<MediaMetadataCompat>()

    suspend fun fetchMediaData() = withContext(Dispatchers.IO){
        state = State.STATE_INITIALIZING
        val allSongs = musicDatabase.getAllSongs()

        songs = allSongs.map { song ->
            MediaMetadataCompat.Builder()
                .putString(METADATA_KEY_ARTIST, song.subtitle)
                .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, song.mediaId)
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, song.title)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, song.title)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI, song.imageUri)
                .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_URI, song.songUri)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, song.imageUri)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, song.subtitle)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_DESCRIPTION, song.subtitle)
                .build()

        }
        state = State.STATE_INITIALIZED

    }

    fun asMediaSource(
        dataSourceFactory: DefaultDataSourceFactory,
        mediaItems: List<MediaMetadataCompat> = songs
    ): ConcatenatingMediaSource {
        val concatenatingMediaSource = ConcatenatingMediaSource()
        mediaItems.forEach { song ->
            val mediaUri = song.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_URI) ?: return@forEach
            val mediaSource = ProgressiveMediaSource.Factory(dataSourceFactory)
                .createMediaSource(MediaItem.fromUri(mediaUri))
            concatenatingMediaSource.addMediaSource(mediaSource)
        }

        return concatenatingMediaSource
    }


    fun asMediaItems() = songs.mapNotNull { song ->
        val mediaUri = song.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_URI) ?: return@mapNotNull null
        val iconUri = song.getString(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI)
        val desc = MediaDescriptionCompat.Builder()
            .setMediaUri(mediaUri.toUri())
            .setTitle(song.description.title)
            .setSubtitle(song.description.subtitle)
            .setMediaId(song.description.mediaId)
            .setIconUri(iconUri?.toUri())
            .build()
        MediaBrowserCompat.MediaItem(desc, MediaBrowserCompat.MediaItem.FLAG_PLAYABLE)
    }.toMutableList()


    private val onReadyListners = mutableListOf<(Boolean) -> Unit>()

    private var state: State = STATE_CREATED
        set(value) {
            if(value == STATE_INITIALIZED || value == STATE_ERROR){
                synchronized(onReadyListners){
                    field = value
                    onReadyListners.forEach { listener ->
                        listener(state == State.STATE_INITIALIZED)
                    }
                }
            }
            else{
                field = value
            }
        }

    fun whenReady(action: (Boolean) -> Unit): Boolean{
        if(state == State.STATE_CREATED || state == State.STATE_INITIALIZING){
            onReadyListners += action
            return false
        }
        else{
            action(state == State.STATE_INITIALIZED)
            return true
        }
    }
}



enum class State {
    STATE_CREATED,
    STATE_INITIALIZING,
    STATE_INITIALIZED,
    STATE_ERROR
}