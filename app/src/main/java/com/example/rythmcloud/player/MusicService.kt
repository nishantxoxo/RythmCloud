package com.example.rythmcloud.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.widget.Toast
import androidx.media.MediaBrowserServiceCompat
import com.example.rythmcloud.other.Constants.MEDIA_ROOT_ID
import com.example.rythmcloud.other.Constants.NETWORK_ERROR
import com.example.rythmcloud.other.Constants.ACTION_LOAD_SHARED_QUEUE
import com.example.rythmcloud.other.Constants.ACTION_RESTORE_CATALOG_QUEUE
import com.example.rythmcloud.other.Constants.ACTION_SYNC_SHARED_PLAYBACK
import com.example.rythmcloud.other.Constants.EXTRA_CURRENT_MEDIA_ID
import com.example.rythmcloud.other.Constants.EXTRA_PLAYBACK_IS_PLAYING
import com.example.rythmcloud.other.Constants.EXTRA_PLAYBACK_MEDIA_ID
import com.example.rythmcloud.other.Constants.EXTRA_PLAYBACK_POSITION_MS
import com.example.rythmcloud.other.Constants.EXTRA_PLAYBACK_UPDATED_AT
import com.example.rythmcloud.other.Constants.EXTRA_QUEUE_ERROR
import com.example.rythmcloud.other.Constants.EXTRA_QUEUE_MEDIA_IDS
import com.example.rythmcloud.player.callbacks.MusicPlaybackPreparer
import com.example.rythmcloud.player.callbacks.MusicPlayerEventListener
import com.example.rythmcloud.player.callbacks.MusicPlayerNotificationListener
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.PlaybackException
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.ext.mediasession.MediaSessionConnector
import com.google.android.exoplayer2.ext.mediasession.TimelineQueueNavigator
import com.google.android.exoplayer2.upstream.DefaultDataSourceFactory
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject
import timber.log.Timber


private const val SERVICE_TAG = "MusicService"

@AndroidEntryPoint
class MusicService : MediaBrowserServiceCompat() {

    @Inject
    lateinit var dataSourceFactory: DefaultDataSourceFactory

    @Inject
    lateinit var exoPlayer: ExoPlayer

    @Inject
    lateinit var backendMusicSource: BackendMusicSource

    @Inject
    lateinit var networkAvailability: NetworkAvailability


    private lateinit var   musicNotificationManager: MusicNotificationManager

    private val serviceJob = Job()
    private val servicescope  = CoroutineScope(Dispatchers.Main + serviceJob)


    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var mediaSessionConnector: MediaSessionConnector


    var isForegroundService = false


    private var curPlayingSong: MediaMetadataCompat? = null
    private var activeQueue = emptyList<MediaMetadataCompat>()
    private var isPlayerInitialized = false

    private lateinit var MusicPlayerEventListener: MusicPlayerEventListener

    companion object {
        var curSongDuration  =0L
            private set
    }

    override fun onCreate() {
        super.onCreate()

        servicescope.launch {
            backendMusicSource.fetchMediaData()
        }

        val activityIntent = packageManager?.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }


        mediaSession = MediaSessionCompat(this, SERVICE_TAG).apply {
            setSessionActivity(activityIntent)
            isActive = true
        }


        sessionToken = mediaSession.sessionToken

        musicNotificationManager = MusicNotificationManager(
            this,
            mediaSession.sessionToken,
            MusicPlayerNotificationListener(this)
        ) {
            curSongDuration = exoPlayer.duration
        }

        val musicPlaybackPreparer = MusicPlaybackPreparer(backendMusicSource){
            servicescope.launch {
                val requestedMediaId = it?.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID)
                val playerQueue = if (
                    activeQueue.isNotEmpty() &&
                    activeQueue.any { song ->
                        song.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID) == requestedMediaId
                    }
                ) activeQueue else backendMusicSource.songs
                preparePlayer(
                    playerQueue,
                    it,
                    true
                )
            }
        }



        mediaSessionConnector = MediaSessionConnector(mediaSession)
        mediaSessionConnector.setPlaybackPreparer(musicPlaybackPreparer)
        mediaSessionConnector.setQueueNavigator(MusicQueueNavigator())
        mediaSessionConnector.setPlayer(exoPlayer)
        MusicPlayerEventListener = MusicPlayerEventListener(this)
        exoPlayer.addListener(MusicPlayerEventListener)
        musicNotificationManager.showNotification(exoPlayer)
    }


    private inner class MusicQueueNavigator: TimelineQueueNavigator(mediaSession){
        override fun getMediaDescription(
            player: Player,
            windowIndex: Int
        ): MediaDescriptionCompat {
//            TODO("Not yet implemented")

            return activeQueue.getOrElse(windowIndex) {
                backendMusicSource.songs[windowIndex]
            }.description


        }
    }

    private suspend fun preparePlayer(
        songs: List<MediaMetadataCompat>,
        itemToPlay: MediaMetadataCompat?,
        playNow: Boolean,
        positionMs: Long = 0L
    ): Boolean {
        if (songs.isEmpty()) {
            activeQueue = emptyList()
            curPlayingSong = null
            exoPlayer.clearMediaItems()
            return true
        }
        val requestedIndex = songs.indexOf(itemToPlay)
        val curSongIndex = if (requestedIndex >= 0) requestedIndex else 0
        val selectedSong = songs[curSongIndex]
        val selectedMediaId = selectedSong.getString(
            MediaMetadataCompat.METADATA_KEY_MEDIA_ID
        ).orEmpty()
        val resolvedQueue = backendMusicSource.asMediaSource(dataSourceFactory, songs)
        if (
            playNow &&
            selectedMediaId !in resolvedQueue.localMediaIds &&
            !networkAvailability.hasValidatedInternet()
        ) {
            exoPlayer.pause()
            showConnectionRequired()
            return false
        }

        activeQueue = songs
        curPlayingSong = songs[curSongIndex]
        exoPlayer.setMediaSource(resolvedQueue.mediaSource)
        exoPlayer.prepare()
        exoPlayer.seekTo(curSongIndex, positionMs.coerceAtLeast(0L))
        exoPlayer.playWhenReady = playNow
        return true
    }

    fun onPlaybackError(error: PlaybackException) {
        val mediaItem = exoPlayer.currentMediaItem
        val mediaId = mediaItem?.mediaId
            ?.takeIf { it.isNotBlank() }
            ?: curPlayingSong?.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID)
        val failedLocalSource =
            mediaItem?.localConfiguration?.uri?.scheme == "file"

        if (failedLocalSource && mediaId != null) {
            servicescope.launch {
                backendMusicSource.invalidateDownloadedTrack(mediaId)
                if (!networkAvailability.hasValidatedInternet()) {
                    Toast.makeText(
                        this@MusicService,
                        "This offline copy cannot be played. Connect to the internet to stream it again.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@launch
                }

                val queue = activeQueue.ifEmpty { backendMusicSource.songs }
                val selectedSong = queue.firstOrNull {
                    it.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID) == mediaId
                }
                if (selectedSong == null) {
                    Timber.e(error, "Unable to find failed track $mediaId in playback queue")
                    Toast.makeText(
                        this@MusicService,
                        "Unable to play this song.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@launch
                }
                preparePlayer(
                    queue,
                    selectedSong,
                    exoPlayer.playWhenReady,
                    exoPlayer.currentPosition.coerceAtLeast(0L)
                )
            }
            return
        }

        if (!networkAvailability.hasValidatedInternet()) {
            showConnectionRequired()
        } else {
            Timber.e(error, "ExoPlayer failed to play the current track")
            Toast.makeText(this, "Unable to play this song.", Toast.LENGTH_LONG).show()
        }
    }

    private fun showConnectionRequired() {
        Toast.makeText(
            this,
            "Connect to the internet to stream this song.",
            Toast.LENGTH_LONG
        ).show()
    }

    fun updateCurrentSongFromPlayer() {
        val currentIndex = exoPlayer.currentMediaItemIndex
        curPlayingSong = activeQueue.getOrNull(currentIndex)
            ?: backendMusicSource.songs.getOrNull(currentIndex)
        ensureCurrentTrackCanStream()
    }

    fun ensureCurrentTrackCanStream() {
        val currentUri = exoPlayer.currentMediaItem?.localConfiguration?.uri ?: return
        if (
            exoPlayer.playWhenReady &&
            currentUri?.scheme != "file" &&
            !networkAvailability.hasValidatedInternet()
        ) {
            exoPlayer.pause()
            showConnectionRequired()
        }
    }

    override fun onCustomAction(
        action: String,
        extras: Bundle?,
        result: Result<Bundle>
    ) {
        when (action) {
            ACTION_LOAD_SHARED_QUEUE -> {
                val mediaIds = extras?.getStringArrayList(EXTRA_QUEUE_MEDIA_IDS).orEmpty()
                val playbackMediaId = extras?.getString(EXTRA_PLAYBACK_MEDIA_ID)
                    ?: extras?.getString(EXTRA_CURRENT_MEDIA_ID)
                val isPlaying = extras?.getBoolean(EXTRA_PLAYBACK_IS_PLAYING) == true
                val positionMs = roomPlaybackPosition(
                    extras?.getLong(EXTRA_PLAYBACK_POSITION_MS) ?: 0L,
                    extras?.getLong(EXTRA_PLAYBACK_UPDATED_AT) ?: 0L,
                    isPlaying
                )
                result.detach()
                backendMusicSource.whenReady { initialized ->
                    servicescope.launch {
                        if (!initialized) {
                            result.sendResult(
                                Bundle().apply {
                                    putString(EXTRA_QUEUE_ERROR, "Song catalog unavailable")
                                }
                            )
                            return@launch
                        }

                        val songsById = backendMusicSource.songs.associateBy {
                            it.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID)
                        }
                        val queue = mediaIds.mapNotNull(songsById::get)
                        if (queue.size != mediaIds.size) {
                            result.sendResult(
                                Bundle().apply {
                                    putString(
                                        EXTRA_QUEUE_ERROR,
                                        "Shared queue contains unavailable songs"
                                    )
                                }
                            )
                            return@launch
                        }

                        val selectedSong = queue.firstOrNull {
                            it.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID) ==
                                playbackMediaId
                        } ?: queue.firstOrNull()

                        val queueLoaded = preparePlayer(
                            queue,
                            selectedSong,
                            isPlaying,
                            positionMs
                        )
                        if (!queueLoaded) {
                            result.sendResult(
                                Bundle().apply {
                                    putString(
                                        EXTRA_QUEUE_ERROR,
                                        "Connect to the internet to stream this song."
                                    )
                                }
                            )
                            return@launch
                        }
                        isPlayerInitialized = true
                        result.sendResult(Bundle())
                    }
                }
            }

            ACTION_SYNC_SHARED_PLAYBACK -> {
                val mediaId = extras?.getString(EXTRA_PLAYBACK_MEDIA_ID)
                val isPlaying = extras?.getBoolean(EXTRA_PLAYBACK_IS_PLAYING) == true
                val positionMs = roomPlaybackPosition(
                    extras?.getLong(EXTRA_PLAYBACK_POSITION_MS) ?: 0L,
                    extras?.getLong(EXTRA_PLAYBACK_UPDATED_AT) ?: 0L,
                    isPlaying
                )
                result.detach()
                servicescope.launch {
                    if (mediaId == null) {
                        exoPlayer.pause()
                        result.sendResult(Bundle())
                        return@launch
                    }

                    val targetSong = activeQueue.firstOrNull {
                        it.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID) == mediaId
                    }
                    if (targetSong == null) {
                        result.sendResult(
                            Bundle().apply {
                                putString(EXTRA_QUEUE_ERROR, "Shared playback song is unavailable")
                            }
                        )
                        return@launch
                    }

                    val currentMediaId = curPlayingSong?.getString(
                        MediaMetadataCompat.METADATA_KEY_MEDIA_ID
                    )
                    if (currentMediaId != mediaId) {
                        preparePlayer(activeQueue, targetSong, isPlaying, positionMs)
                    } else {
                        val localPosition = exoPlayer.currentPosition.coerceAtLeast(0L)
                        if (kotlin.math.abs(localPosition - positionMs) > PLAYBACK_DRIFT_TOLERANCE_MS) {
                            exoPlayer.seekTo(positionMs)
                        }
                        exoPlayer.playWhenReady = isPlaying
                    }
                    result.sendResult(Bundle())
                }
            }

            ACTION_RESTORE_CATALOG_QUEUE -> {
                result.detach()
                backendMusicSource.whenReady { initialized ->
                    servicescope.launch {
                        if (!initialized) {
                            result.sendResult(
                                Bundle().apply {
                                    putString(EXTRA_QUEUE_ERROR, "Song catalog unavailable")
                                }
                            )
                            return@launch
                        }

                        val previousMediaId = curPlayingSong?.getString(
                            MediaMetadataCompat.METADATA_KEY_MEDIA_ID
                        )
                        val position = exoPlayer.currentPosition.coerceAtLeast(0L)
                        val wasPlaying = exoPlayer.playWhenReady
                        val catalogQueue = backendMusicSource.songs
                        val selectedSong = catalogQueue.firstOrNull {
                            it.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID) ==
                                previousMediaId
                        } ?: catalogQueue.firstOrNull()
                        preparePlayer(catalogQueue, selectedSong, wasPlaying, position)
                        result.sendResult(Bundle())
                    }
                }
            }

            else -> super.onCustomAction(action, extras, result)
        }
    }

    private fun roomPlaybackPosition(
        positionMs: Long,
        updatedAtMs: Long,
        isPlaying: Boolean
    ): Long {
        if (!isPlaying || updatedAtMs <= 0L) return positionMs.coerceAtLeast(0L)
        val elapsedMs = (System.currentTimeMillis() - updatedAtMs)
            .coerceIn(0L, MAX_PLAYBACK_LATENCY_ADJUSTMENT_MS)
        return (positionMs + elapsedMs).coerceAtLeast(0L)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)

        exoPlayer.stop()

    }

    override fun onDestroy() {
        super.onDestroy()
        servicescope.cancel()
        exoPlayer.removeListener(MusicPlayerEventListener)
        exoPlayer.release()
    }


    //
    override fun onGetRoot(
        clientPackageName: String,
        clientUid: Int,
        rootHints: Bundle?
    ): BrowserRoot? {
        return BrowserRoot(MEDIA_ROOT_ID, null)
    }

    override fun onLoadChildren(
        parentId: String,
        result: Result<List<MediaBrowserCompat.MediaItem?>?>
    ) {
        when(parentId){
            MEDIA_ROOT_ID -> {
                val resultSent = backendMusicSource.whenReady { isIni ->
                    servicescope.launch {
                        if(isIni){
                            result.sendResult(backendMusicSource.asMediaItems())
                            if(!isPlayerInitialized && backendMusicSource.songs.isNotEmpty()){
                                isPlayerInitialized = preparePlayer(
                                    backendMusicSource.songs,
                                    backendMusicSource.songs[0],
                                    false
                                )
                            }
                        }

                        else{
                            mediaSession.sendSessionEvent(NETWORK_ERROR, null)
                            result.sendResult(null)
                        }
                    }

                }
                if(!resultSent){
                    result.detach()
                }
            }
        }
    }
}

private const val PLAYBACK_DRIFT_TOLERANCE_MS = 1_500L
private const val MAX_PLAYBACK_LATENCY_ADJUSTMENT_MS = 5_000L