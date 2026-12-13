package com.example.rythmcloud.player

import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ARTIST
import androidx.core.net.toUri
import com.example.rythmcloud.data.download.OfflineTrackFileStore
import com.example.rythmcloud.data.local.DownloadStatus
import com.example.rythmcloud.data.local.OfflineLibraryRepository
import com.example.rythmcloud.data.local.OfflineTrack
import com.example.rythmcloud.data.remote.MusicDatabase
import com.example.rythmcloud.player.State.STATE_CREATED
import com.example.rythmcloud.player.State.STATE_ERROR
import com.example.rythmcloud.player.State.STATE_INITIALIZED
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.source.ConcatenatingMediaSource
import com.google.android.exoplayer2.source.ProgressiveMediaSource
import com.google.android.exoplayer2.upstream.DefaultDataSourceFactory
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

class BackendMusicSource  @Inject constructor(
    private val musicDatabase: MusicDatabase,
    private val offlineLibraryRepository: OfflineLibraryRepository,
    private val trackFileStore: OfflineTrackFileStore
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

    suspend fun asMediaSource(
        dataSourceFactory: DefaultDataSourceFactory,
        mediaItems: List<MediaMetadataCompat> = songs
    ): ResolvedMusicQueue {
        val concatenatingMediaSource = ConcatenatingMediaSource()
        val mediaIds = mediaItems.mapNotNull {
            it.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID)
        }.distinct()
        val offlineTracks = offlineLibraryRepository.getOfflineTracks(mediaIds)
        val localMediaIds = mutableSetOf<String>()

        mediaItems.forEach { song ->
            val mediaId = song.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID)
                ?: return@forEach
            val remoteUri = song.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_URI)
                ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                ?: return@forEach
            val track = offlineTracks[mediaId]
            val localFile = track?.takeIf {
                it.downloadStatus == DownloadStatus.AVAILABLE &&
                    trackFileStore.isValidLocalFile(it)
            }?.localAudioPath?.let(::File)

            if (track?.downloadStatus == DownloadStatus.AVAILABLE && localFile == null) {
                invalidateDownloadedTrack(track)
            }

            val playbackUri = localFile?.toUri() ?: remoteUri.toUri()
            if (localFile != null) localMediaIds += mediaId
            val mediaSource = ProgressiveMediaSource.Factory(dataSourceFactory)
                .createMediaSource(
                    MediaItem.Builder()
                        .setMediaId(mediaId)
                        .setUri(playbackUri)
                        .build()
                )
            concatenatingMediaSource.addMediaSource(mediaSource)
        }

        return ResolvedMusicQueue(concatenatingMediaSource, localMediaIds)
    }

    suspend fun invalidateDownloadedTrack(mediaId: String) {
        val track = offlineLibraryRepository.getOfflineTrack(mediaId) ?: return
        invalidateDownloadedTrack(track)
    }

    private suspend fun invalidateDownloadedTrack(track: OfflineTrack) {
        if (track.downloadStatus != DownloadStatus.AVAILABLE) return
        offlineLibraryRepository.updateDownloadStatus(
            mediaId = track.song.mediaId,
            status = DownloadStatus.FAILED
        )
        try {
            trackFileStore.deleteDownloadFiles(track.song.mediaId)
        } catch (error: IOException) {
            Timber.e(error, "Unable to remove invalid offline audio for ${track.song.mediaId}")
        }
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

data class ResolvedMusicQueue(
    val mediaSource: ConcatenatingMediaSource,
    val localMediaIds: Set<String>
)

enum class State {
    STATE_CREATED,
    STATE_INITIALIZING,
    STATE_INITIALIZED,
    STATE_ERROR
}