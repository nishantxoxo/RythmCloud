package com.example.rythmcloud.ui.viewmodels


import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import com.example.rythmcloud.data.entities.Song
import com.example.rythmcloud.data.history.RecentPlay
import com.example.rythmcloud.data.local.OfflineLibraryRepository
import com.example.rythmcloud.data.local.OfflineTrack
import com.example.rythmcloud.data.local.DownloadStatus
import com.example.rythmcloud.data.local.PendingSyncActionEntity
import com.example.rythmcloud.data.download.OfflineTrackDownloadManager
import com.example.rythmcloud.data.download.DownloadStorageUsage
import com.example.rythmcloud.data.sync.PendingSyncScheduler
import com.example.rythmcloud.data.rooms.ListeningRoom
import com.example.rythmcloud.data.rooms.RoomSocketManager
import com.example.rythmcloud.data.remote.RetrofitInstance
import com.example.rythmcloud.other.Constants.MEDIA_ROOT_ID
import com.example.rythmcloud.other.Resource
import com.example.rythmcloud.player.MusicServiceConnection
import com.example.rythmcloud.player.toSong
import com.example.rythmcloud.player.isPlayEnabled
import com.example.rythmcloud.player.isPlaying
import com.example.rythmcloud.player.isPrepared
import com.example.rythmcloud.player.currentPlaybackPosition
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock


@HiltViewModel
class MainViewModel @Inject constructor(
    private val musicServiceConnection: MusicServiceConnection,
    private val roomSocketManager: RoomSocketManager,
    private val offlineLibraryRepository: OfflineLibraryRepository,
    private val offlineTrackDownloadManager: OfflineTrackDownloadManager,
    private val pendingSyncScheduler: PendingSyncScheduler
) : ViewModel(){
    private val  _mediaItems = MutableLiveData<Resource<List<Song>>>()
    val mediaItems : LiveData<Resource<List<Song>>> = _mediaItems
    private val _searchResults = MutableLiveData<Resource<List<Song>>>()
    val searchResults: LiveData<Resource<List<Song>>> = _searchResults
    private val _favoriteSongs = MutableLiveData<Resource<List<Song>>>()
    val favoriteSongs: LiveData<Resource<List<Song>>> = _favoriteSongs
    private val _favoriteMediaIds = MutableLiveData<Set<String>>(emptySet())
    val favoriteMediaIds: LiveData<Set<String>> = _favoriteMediaIds
    private val _pendingFavoriteIds = MutableLiveData<Set<String>>(emptySet())
    val pendingFavoriteIds: LiveData<Set<String>> = _pendingFavoriteIds
    private val _favoriteActionError = MutableLiveData<String?>()
    val favoriteActionError: LiveData<String?> = _favoriteActionError
    private val _offlineTracks = MutableLiveData<Map<String, OfflineTrack>>(emptyMap())
    val offlineTracks: LiveData<Map<String, OfflineTrack>> = _offlineTracks
    private val _downloadActionError = MutableLiveData<String?>()
    val downloadActionError: LiveData<String?> = _downloadActionError
    private val _downloadStorageUsage = MutableLiveData<DownloadStorageUsage?>()
    val downloadStorageUsage: LiveData<DownloadStorageUsage?> = _downloadStorageUsage
    private val _pendingSyncActions = MutableLiveData<List<PendingSyncActionEntity>>(emptyList())
    val pendingSyncActions: LiveData<List<PendingSyncActionEntity>> = _pendingSyncActions
    private val _librarySyncActionError = MutableLiveData<String?>()
    val librarySyncActionError: LiveData<String?> = _librarySyncActionError
    private val _playbackHistory = MutableLiveData<Resource<List<RecentPlay>>>()
    val playbackHistory: LiveData<Resource<List<RecentPlay>>> = _playbackHistory
    private val _historySyncError = MutableLiveData<String?>()
    val historySyncError: LiveData<String?> = _historySyncError
    private var searchJob: Job? = null
    private var favoritesJob: Job? = null
    private var pendingSyncObservationJob: Job? = null
    private var storageRefreshJob: Job? = null
    private var historyLoadJob: Job? = null
    private var historyProgressJob: Job? = null
    private var activeHistoryUserId: String? = null
    private var previousHistoryUserId: String? = null
    private var currentHistoryMediaId: String? = null
    private var ignoreCurrentTrackForHistory = false
    private var pendingResume: Pair<String, Long>? = null
    private var resumeBufferingObserved = false
    private var wasPlaybackPlaying = false
    private val historyWriteMutex = Mutex()
    private var loadedSharedQueueKey: String? = null
    private var loadedRoomPlaybackKey: String? = null
    private var lastRoomSyncGeneration = 0L

    private val metadataObserver = Observer<MediaMetadataCompat?> { metadata ->
        val mediaId = metadata?.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID)
        if (mediaId != currentHistoryMediaId) {
            persistCurrentPlaybackPosition()
            currentHistoryMediaId = mediaId
            if (mediaId != null) {
                ignoreCurrentTrackForHistory = false
                val resumePosition = pendingResume
                    ?.takeIf { it.first == mediaId }
                    ?.second
                    ?: 0L
                activeHistoryUserId?.let {
                    savePlaybackProgress(mediaId, resumePosition, markPlayed = true, userId = it)
                }
            }
        }
        applyPendingResume()
        reconcileRoomTrack(mediaId)
    }

    private val playbackStateObserver = Observer<PlaybackStateCompat?> { state ->
        if (state?.state == PlaybackStateCompat.STATE_BUFFERING && pendingResume != null) {
            resumeBufferingObserved = true
        }
        val isPlayingNow = state?.isPlaying == true
        if (wasPlaybackPlaying && !isPlayingNow) {
            persistCurrentPlaybackPosition()
        }
        wasPlaybackPlaying = isPlayingNow
        applyPendingResume()
        reconcileRoomPlayback(state)
    }


    val isConnected = musicServiceConnection.isConnected
    val networkError = musicServiceConnection.networkError
    val curPlayingSong = musicServiceConnection.curPlayingSong
    val playbackState = musicServiceConnection.playbackState

    init {
        _mediaItems.postValue(Resource.loading(null))
        viewModelScope.launch {
            offlineLibraryRepository.observeOfflineTracks().collect { tracks ->
                _offlineTracks.value = tracks.associateBy { it.song.mediaId }
                storageRefreshJob?.cancel()
                storageRefreshJob = viewModelScope.launch {
                    delay(STORAGE_REFRESH_DEBOUNCE_MS)
                    loadDownloadStorageUsage()
                }
            }
        }
        viewModelScope.launch {
            try {
                offlineTrackDownloadManager.reconcile()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _downloadActionError.value =
                    error.message ?: "Failed to restore track downloads"
            }
        }
        musicServiceConnection.curPlayingSong.observeForever(metadataObserver)
        musicServiceConnection.playbackState.observeForever(playbackStateObserver)

        musicServiceConnection.subscribe(MEDIA_ROOT_ID, object : MediaBrowserCompat.SubscriptionCallback(){
            override fun onChildrenLoaded(
                parentId: String,
                children: List<MediaBrowserCompat.MediaItem?>
            ) {
                super.onChildrenLoaded(parentId, children)


                val items = children.map {
                    Song(
                         it?.mediaId!!,
                         it.description.title.toString(),
                         it.description.subtitle.toString(),
                         it.description.mediaUri.toString(),
                         it.description.iconUri.toString()
                    )
                }
                _mediaItems.postValue(Resource.success(items))
            }
        })

    }


    fun skipToNextSong() {
        if (roomSocketManager.state.value.room != null) {
            sendRoomPlaybackCommand("next")
        } else {
            musicServiceConnection.transportControls.skipToNext()
        }
    }
    fun skipToPrevSong() {
        if (roomSocketManager.state.value.room != null) {
            sendRoomPlaybackCommand("previous")
        } else {
            musicServiceConnection.transportControls.skipToPrevious()
        }
    }
    fun seekTo(pos: Long) {
        if (roomSocketManager.state.value.room != null) {
            sendRoomPlaybackCommand("seek", positionMs = pos.coerceAtLeast(0L))
        } else {
            musicServiceConnection.transportControls.seekTo(pos)
        }
    }

    fun syncSharedRoom(room: ListeningRoom, syncGeneration: Long) {
        val queueKey = "${room.id}:${room.queue.joinToString(",")}"
        val playback = room.playback
        val playbackKey = listOf(
            playback.mediaId,
            playback.isPlaying,
            playback.positionMs,
            playback.updatedAtMs
        ).joinToString(":")

        if (loadedSharedQueueKey != queueKey) {
            loadedSharedQueueKey = queueKey
            loadedRoomPlaybackKey = playbackKey
            musicServiceConnection.loadSharedQueue(room.queue, playback)
        } else if (loadedRoomPlaybackKey != playbackKey) {
            loadedRoomPlaybackKey = playbackKey
            musicServiceConnection.syncSharedPlayback(playback)
        }

        if (syncGeneration > lastRoomSyncGeneration) {
            lastRoomSyncGeneration = syncGeneration
            val localMediaId = curPlayingSong.value?.getString(
                MediaMetadataCompat.METADATA_KEY_MEDIA_ID
            )
            if (
                room.isCurrentUserHost &&
                localMediaId != null &&
                localMediaId in room.queue
            ) {
                val isPlaying = playbackState.value?.isPlaying == true
                sendRoomPlaybackCommand(
                    action = if (isPlaying) "play" else "pause",
                    mediaId = localMediaId,
                    positionMs = currentPlaybackPosition()
                )
            } else {
                musicServiceConnection.syncSharedPlayback(playback)
            }
        }
    }

    fun restoreCatalogQueue() {
        if (loadedSharedQueueKey == null) return
        loadedSharedQueueKey = null
        loadedRoomPlaybackKey = null
        musicServiceConnection.restoreCatalogQueue()
    }

    fun publishRoomPlaybackPosition() {
        val position = currentPlaybackPosition()
        viewModelScope.launch {
            roomSocketManager.publishPlaybackPosition(position)
        }
    }

    private fun sendRoomPlaybackCommand(
        action: String,
        mediaId: String? = null,
        positionMs: Long? = null
    ) {
        viewModelScope.launch {
            roomSocketManager.sendPlaybackCommand(action, mediaId, positionMs)
        }
    }

    private fun reconcileRoomTrack(mediaId: String?) {
        val room = roomSocketManager.state.value.room ?: return
        if (mediaId == null || mediaId == room.playback.mediaId) return

        if (room.isCurrentUserHost && mediaId in room.queue) {
            sendRoomPlaybackCommand(
                action = "play",
                mediaId = mediaId,
                positionMs = currentPlaybackPosition()
            )
        } else if (!room.isCurrentUserHost) {
            musicServiceConnection.syncSharedPlayback(room.playback)
        }
    }

    private fun reconcileRoomPlayback(state: PlaybackStateCompat?) {
        val room = roomSocketManager.state.value.room ?: return
        if (
            state?.state != PlaybackStateCompat.STATE_PLAYING &&
            state?.state != PlaybackStateCompat.STATE_PAUSED
        ) return

        val localIsPlaying = state.state == PlaybackStateCompat.STATE_PLAYING
        if (localIsPlaying != room.playback.isPlaying) {
            if (room.isCurrentUserHost) {
                sendRoomPlaybackCommand(
                    action = if (localIsPlaying) "play" else "pause",
                    mediaId = room.playback.mediaId,
                    positionMs = currentPlaybackPosition()
                )
            } else {
                musicServiceConnection.syncSharedPlayback(room.playback)
            }
            return
        }

        val localMediaId = curPlayingSong.value?.getString(
            MediaMetadataCompat.METADATA_KEY_MEDIA_ID
        )
        if (
            !localIsPlaying ||
            room.playback.mediaId == null ||
            localMediaId != room.playback.mediaId
        ) return
        val elapsedMs = (System.currentTimeMillis() - room.playback.updatedAtMs)
            .coerceIn(0L, ROOM_MAX_LATENCY_ADJUSTMENT_MS)
        val expectedPosition = room.playback.positionMs + elapsedMs
        if (
            kotlin.math.abs(currentPlaybackPosition() - expectedPosition) >
            ROOM_POSITION_DRIFT_THRESHOLD_MS
        ) {
            if (room.isCurrentUserHost) {
                sendRoomPlaybackCommand(
                    "seek",
                    positionMs = currentPlaybackPosition()
                )
            } else {
                musicServiceConnection.syncSharedPlayback(room.playback)
            }
        }
    }

    fun playOrToggleSong(mediaItem : Song, toggle: Boolean = false) {
        pendingResume = null
        resumeBufferingObserved = false
        val room = roomSocketManager.state.value.room
        if (room != null) {
            val isCurrentSong = room.playback.mediaId == mediaItem.mediaId
            val position = if (isCurrentSong) currentPlaybackPosition() else 0L
            if (toggle && isCurrentSong && room.playback.isPlaying) {
                sendRoomPlaybackCommand("pause", positionMs = position)
            } else {
                viewModelScope.launch {
                    roomSocketManager.playSongInRoom(mediaItem.mediaId, position)
                }
            }
            return
        }

        val currentMediaId = curPlayingSong.value?.getString(
            MediaMetadataCompat.METADATA_KEY_MEDIA_ID
        )
        val isPrepared = playbackState.value?.isPrepared ?: false
        if (isPrepared && mediaItem.mediaId == currentMediaId) {
            ignoreCurrentTrackForHistory = false
            activeHistoryUserId?.let {
                savePlaybackProgress(
                    mediaItem.mediaId,
                    currentPlaybackPosition(),
                    markPlayed = true,
                    userId = it
                )
            }
            playbackState.value?.let { playbackState ->
                when {
                    playbackState.isPlaying -> if (toggle) musicServiceConnection.transportControls.pause()
                    playbackState.isPlayEnabled -> musicServiceConnection.transportControls.play()
                    else -> Unit
                }

            }
        } else {
            ignoreCurrentTrackForHistory = false
            activeHistoryUserId?.let {
                savePlaybackProgress(
                    mediaItem.mediaId,
                    0L,
                    markPlayed = true,
                    userId = it
                )
            }
            musicServiceConnection.transportControls.playFromMediaId(mediaItem.mediaId, null)
        }
    }

    fun startPlaybackHistoryTracking(userId: String) {
        if (activeHistoryUserId == userId) {
            schedulePendingSync(userId)
            return
        }

        val switchingAccounts = previousHistoryUserId != null &&
            previousHistoryUserId != userId
        activeHistoryUserId = userId
        ignoreCurrentTrackForHistory = switchingAccounts
        _historySyncError.value = null
        pendingSyncObservationJob?.cancel()
        _pendingSyncActions.value = emptyList()
        pendingSyncObservationJob = viewModelScope.launch {
            offlineLibraryRepository.observePendingSyncActions(userId).collect { actions ->
                if (activeHistoryUserId == userId) {
                    _pendingSyncActions.value = actions
                }
            }
        }
        schedulePendingSync(userId)

        val mediaId = currentHistoryMediaId
        if (!switchingAccounts && mediaId != null && playbackState.value?.isPlaying == true) {
            savePlaybackProgress(
                mediaId,
                currentPlaybackPosition(),
                markPlayed = true,
                userId = userId
            )
        }

        historyProgressJob?.cancel()
        historyProgressJob = viewModelScope.launch {
            while (isActive) {
                delay(HISTORY_SAVE_INTERVAL_MS)
                if (
                    activeHistoryUserId != null &&
                    !ignoreCurrentTrackForHistory &&
                    playbackState.value?.isPlaying == true
                ) {
                    persistCurrentPlaybackPosition()
                }
            }
        }
    }

    private fun schedulePendingSync(userId: String) {
        viewModelScope.launch {
            try {
                pendingSyncScheduler.enqueue(userId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (activeHistoryUserId == userId) {
                    _historySyncError.value =
                        error.message ?: "Failed to schedule offline library sync"
                }
            }
        }
    }

    fun stopPlaybackHistoryTracking(userId: String) {
        if (activeHistoryUserId != userId) return

        activeHistoryUserId = null
        previousHistoryUserId = userId
        ignoreCurrentTrackForHistory = false
        pendingSyncObservationJob?.cancel()
        pendingSyncObservationJob = null
        _pendingSyncActions.value = emptyList()
        pendingResume = null
        resumeBufferingObserved = false
        historyProgressJob?.cancel()
        historyProgressJob = null
    }

    fun resumeSong(song: Song, positionMs: Long) {
        val resumePosition = positionMs.coerceAtLeast(0L)
        if (roomSocketManager.state.value.room != null) {
            pendingResume = null
            resumeBufferingObserved = false
            viewModelScope.launch {
                roomSocketManager.playSongInRoom(song.mediaId, resumePosition)
            }
            return
        }
        ignoreCurrentTrackForHistory = false
        pendingResume = song.mediaId to resumePosition
        resumeBufferingObserved = false
        activeHistoryUserId?.let {
            savePlaybackProgress(
                song.mediaId,
                resumePosition,
                markPlayed = true,
                userId = it
            )
        }
        musicServiceConnection.transportControls.playFromMediaId(song.mediaId, null)
    }

    fun loadPlaybackHistory(userId: String) {
        historyLoadJob?.cancel()
        _playbackHistory.value = Resource.loading(null)
        historyLoadJob = viewModelScope.launch {
            var cachedHistory: List<RecentPlay> = emptyList()
            try {
                cachedHistory = offlineLibraryRepository.getRecentPlays(userId)
                _playbackHistory.value = Resource.success(cachedHistory)
                val remoteHistory = RetrofitInstance.playbackHistoryApi.getHistory()
                offlineLibraryRepository.mergeHistoryFromServer(userId, remoteHistory)
                _playbackHistory.value = Resource.success(
                    offlineLibraryRepository.getRecentPlays(userId)
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _playbackHistory.value = if (cachedHistory.isEmpty()) {
                    Resource.error(
                        error.message ?: "Failed to load listening history",
                        cachedHistory
                    )
                } else {
                    Resource.success(cachedHistory)
                }
            }
        }
    }

    fun clearHistorySyncError() {
        _historySyncError.value = null
    }

    private fun currentPlaybackPosition(): Long {
        return playbackState.value?.currentPlaybackPosition
            ?: musicServiceConnection.getCurrentPlaybackPosition()
    }

    private fun findSong(mediaId: String): Song? =
        _mediaItems.value?.data?.firstOrNull { it.mediaId == mediaId }
            ?: curPlayingSong.value
                ?.takeIf {
                    it.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID) == mediaId
                }
                ?.toSong()

    private fun persistCurrentPlaybackPosition() {
        if (ignoreCurrentTrackForHistory) return
        val mediaId = currentHistoryMediaId ?: return
        val position = currentPlaybackPosition().coerceAtLeast(0L)
        if (position == 0L) return

        activeHistoryUserId?.let {
            savePlaybackProgress(mediaId, position, markPlayed = false, userId = it)
        }
    }

    private fun savePlaybackProgress(
        mediaId: String,
        positionMs: Long,
        markPlayed: Boolean,
        userId: String
    ) {
        viewModelScope.launch {
            try {
                historyWriteMutex.withLock {
                    if (activeHistoryUserId != userId) return@withLock
                    val song = findSong(mediaId)
                    offlineLibraryRepository.savePlaybackProgress(
                        userId = userId,
                        mediaId = mediaId,
                        song = song,
                        positionMs = positionMs,
                        markPlayed = markPlayed
                    )
                    if (song != null) {
                        _playbackHistory.value = Resource.success(
                            offlineLibraryRepository.getRecentPlays(userId)
                        )
                    }
                    pendingSyncScheduler.enqueue(userId)
                    _playbackHistory.value = Resource.success(
                        offlineLibraryRepository.getRecentPlays(userId)
                    )
                    _historySyncError.value = null
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (activeHistoryUserId == userId) {
                    _historySyncError.value = error.message ?: "Failed to sync playback progress"
                }
            }
        }
    }

    private fun applyPendingResume() {
        val pending = pendingResume ?: return
        if (currentHistoryMediaId != pending.first) return
        if (!resumeBufferingObserved) return

        val state = playbackState.value?.state
        if (
            state != PlaybackStateCompat.STATE_PLAYING &&
            state != PlaybackStateCompat.STATE_PAUSED
        ) {
            return
        }

        val duration = com.example.rythmcloud.player.MusicService.curSongDuration
        val position = if (duration > 0L && pending.second >= duration) 0L else pending.second
        if (position > 0L) {
            musicServiceConnection.transportControls.seekTo(position)
        }
        pendingResume = null
        resumeBufferingObserved = false
    }

    companion object {
        private const val HISTORY_SAVE_INTERVAL_MS = 10_000L
        private const val STORAGE_REFRESH_DEBOUNCE_MS = 700L
        private const val ROOM_POSITION_DRIFT_THRESHOLD_MS = 2_500L
        private const val ROOM_MAX_LATENCY_ADJUSTMENT_MS = 5_000L
    }

    fun searchSongs(query: String) {
        searchJob?.cancel()
        if (query.isBlank()) {
            _searchResults.value = Resource.success(emptyList())
            return
        }

        searchJob = viewModelScope.launch {
            _searchResults.value = Resource.loading(null)
            try {
                val songs = RetrofitInstance.api.getAllSongs(query.trim())
                offlineLibraryRepository.cacheSongs(songs)
                _searchResults.value = Resource.success(songs)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val normalizedQuery = query.trim()
                val catalog = offlineLibraryRepository.getCachedSongs()
                val cachedSongs = catalog.filter { song ->
                    song.title.contains(normalizedQuery, ignoreCase = true) ||
                        song.subtitle.contains(normalizedQuery, ignoreCase = true)
                }
                if (catalog.isEmpty()) {
                    _searchResults.value = Resource.error(
                        error.message ?: "Failed to search songs",
                        null
                    )
                } else {
                    _searchResults.value = Resource.success(cachedSongs)
                }
            }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _searchResults.value = Resource.success(emptyList())
    }

    fun loadFavorites(userId: String) {
        favoritesJob?.cancel()
        _favoriteSongs.value = Resource.loading(null)
        _favoriteMediaIds.value = emptySet()
        favoritesJob = viewModelScope.launch {
            var cachedSongs: List<Song> = emptyList()
            try {
                cachedSongs = offlineLibraryRepository.getFavoriteSongs(userId)
                setFavoriteState(cachedSongs)
                val remoteSongs = RetrofitInstance.api.getFavorites()
                offlineLibraryRepository.mergeFavoritesFromServer(userId, remoteSongs)
                setFavoriteState(offlineLibraryRepository.getFavoriteSongs(userId))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (cachedSongs.isEmpty()) {
                    _favoriteSongs.value = Resource.error(
                        error.message ?: "Failed to load favorites",
                        cachedSongs
                    )
                    _favoriteMediaIds.value = emptySet()
                } else {
                    setFavoriteState(cachedSongs)
                }
            }
        }
    }

    fun toggleFavorite(song: Song, userId: String) {
        val mediaId = song.mediaId
        if (mediaId in _pendingFavoriteIds.value.orEmpty()) return

        val wasFavorite = mediaId in _favoriteMediaIds.value.orEmpty()
        _pendingFavoriteIds.value = _pendingFavoriteIds.value.orEmpty() + mediaId
        _favoriteActionError.value = null

        viewModelScope.launch {
            var savedLocally = false
            try {
                offlineLibraryRepository.setFavorite(
                    userId = userId,
                    song = song,
                    isFavorite = !wasFavorite
                )
                savedLocally = true
                setFavoriteState(offlineLibraryRepository.getFavoriteSongs(userId))
                pendingSyncScheduler.enqueue(userId)
                _favoriteActionError.value = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _favoriteActionError.value = if (savedLocally) {
                    "Saved on this device; cloud sync will retry."
                } else {
                    error.message ?: "Failed to update favorite"
                }
            } finally {
                _pendingFavoriteIds.value = _pendingFavoriteIds.value.orEmpty() - mediaId
            }
        }
    }

    private fun setFavoriteState(songs: List<Song>) {
        _favoriteSongs.value = Resource.success(songs)
        _favoriteMediaIds.value = songs.mapTo(mutableSetOf()) { it.mediaId }
    }

    fun clearFavoriteActionError() {
        _favoriteActionError.value = null
    }

    fun downloadTrack(song: Song) {
        _downloadActionError.value = null
        viewModelScope.launch {
            try {
                offlineLibraryRepository.cacheSongs(listOf(song))
                val track = offlineLibraryRepository.getOfflineTrack(song.mediaId)
                if (track?.downloadStatus == DownloadStatus.FAILED) {
                    offlineTrackDownloadManager.retry(song.mediaId)
                } else {
                    offlineTrackDownloadManager.enqueue(song.mediaId)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _downloadActionError.value = error.message ?: "Failed to start download"
            }
        }
    }

    fun cancelTrackDownload(mediaId: String) {
        _downloadActionError.value = null
        viewModelScope.launch {
            try {
                offlineTrackDownloadManager.cancel(mediaId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _downloadActionError.value = error.message ?: "Failed to cancel download"
            }
        }
    }

    fun removeTrackDownload(mediaId: String) {
        _downloadActionError.value = null
        viewModelScope.launch {
            try {
                offlineTrackDownloadManager.remove(mediaId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _downloadActionError.value = error.message ?: "Failed to remove download"
            }
        }
    }

    fun clearDownloadActionError() {
        _downloadActionError.value = null
    }

    fun retryDownloadTrack(mediaId: String) {
        _downloadActionError.value = null
        viewModelScope.launch {
            try {
                offlineTrackDownloadManager.retry(mediaId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _downloadActionError.value = error.message ?: "Failed to retry download"
            }
        }
    }

    fun clearAllDownloads() {
        _downloadActionError.value = null
        viewModelScope.launch {
            try {
                offlineTrackDownloadManager.clearAll()
                refreshDownloadStorageUsage()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _downloadActionError.value = error.message ?: "Failed to clear downloads"
            }
        }
    }

    fun refreshDownloadStorageUsage() {
        viewModelScope.launch {
            loadDownloadStorageUsage()
        }
    }

    private suspend fun loadDownloadStorageUsage() {
        try {
            _downloadStorageUsage.value = offlineTrackDownloadManager.storageUsage()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            _downloadActionError.value =
                error.message ?: "Unable to read offline storage usage"
        }
    }

    fun observePendingSyncWork(userId: String) = pendingSyncScheduler.observe(userId)

    fun retryPendingSync(userId: String) {
        _librarySyncActionError.value = null
        viewModelScope.launch {
            try {
                pendingSyncScheduler.enqueue(userId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _librarySyncActionError.value =
                    error.message ?: "Unable to schedule library sync"
            }
        }
    }

    fun clearLibrarySyncActionError() {
        _librarySyncActionError.value = null
    }


    override fun onCleared() {
        super.onCleared()
        historyProgressJob?.cancel()
        musicServiceConnection.curPlayingSong.removeObserver(metadataObserver)
        musicServiceConnection.playbackState.removeObserver(playbackStateObserver)

        musicServiceConnection.unsubscribe(MEDIA_ROOT_ID, object : MediaBrowserCompat.SubscriptionCallback(){})
    }






}