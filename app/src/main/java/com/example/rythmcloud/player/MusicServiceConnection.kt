package com.example.rythmcloud.player

import android.content.ComponentName
import android.content.Context
import android.media.browse.MediaBrowser
import android.os.Bundle
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.example.rythmcloud.data.rooms.RoomPlayback
import com.example.rythmcloud.other.Constants.NETWORK_ERROR
import com.example.rythmcloud.other.Constants.ACTION_LOAD_SHARED_QUEUE
import com.example.rythmcloud.other.Constants.ACTION_RESTORE_CATALOG_QUEUE
import com.example.rythmcloud.other.Constants.ACTION_SYNC_SHARED_PLAYBACK
import com.example.rythmcloud.other.Constants.EXTRA_CURRENT_MEDIA_ID
import com.example.rythmcloud.other.Constants.EXTRA_PLAYBACK_IS_PLAYING
import com.example.rythmcloud.other.Constants.EXTRA_PLAYBACK_MEDIA_ID
import com.example.rythmcloud.other.Constants.EXTRA_PLAYBACK_POSITION_MS
import com.example.rythmcloud.other.Constants.EXTRA_PLAYBACK_UPDATED_AT
import com.example.rythmcloud.other.Constants.EXTRA_QUEUE_MEDIA_IDS
import com.example.rythmcloud.other.Event
import com.example.rythmcloud.other.Resource

class MusicServiceConnection(
    context: Context
) {
    private val _isConnected  = MutableLiveData<Event<Resource<Boolean>>>()
    val  isConnected : LiveData<Event<Resource<Boolean>>> = _isConnected

    private val _networkError  = MutableLiveData<Event<Resource<Boolean>>>()
    val  networkError : LiveData<Event<Resource<Boolean>>> = _networkError

    private val _playbackState  = MutableLiveData<PlaybackStateCompat?>()
    val  playbackState : LiveData<PlaybackStateCompat?> = _playbackState

    private val _curPlayingSong  = MutableLiveData<MediaMetadataCompat?>()
    val  curPlayingSong : LiveData<MediaMetadataCompat?> = _curPlayingSong


    lateinit var mediaController: MediaControllerCompat

    fun getCurrentPlaybackPosition(): Long {
        return if (::mediaController.isInitialized) {
            mediaController.playbackState?.position ?: 0L
        } else {
            0L
        }
    }

    private val mediaBrowserConnectionCallback = MediaBrowserConnectionCallback(context)

    private val mediaBrowser = MediaBrowserCompat(
        context,
        ComponentName(
            context,
            MusicService::class.java
        ),
        mediaBrowserConnectionCallback,
        null
    ).apply {
        connect()
    }


    val transportControls : MediaControllerCompat.TransportControls
        get() = mediaController.transportControls


    fun subscribe(parentId: String, callback: MediaBrowserCompat.SubscriptionCallback){
        mediaBrowser.subscribe(parentId, callback)
    }

    fun unsubscribe(parentId: String, callback: MediaBrowserCompat.SubscriptionCallback){
        mediaBrowser.unsubscribe(parentId, callback)
    }

    fun loadSharedQueue(mediaIds: List<String>, playback: RoomPlayback) {
        val extras = Bundle().apply {
            putStringArrayList(EXTRA_QUEUE_MEDIA_IDS, ArrayList(mediaIds))
            putString(EXTRA_CURRENT_MEDIA_ID, playback.mediaId)
            putRoomPlayback(playback)
        }
        mediaBrowser.sendCustomAction(
            ACTION_LOAD_SHARED_QUEUE,
            extras,
            object : MediaBrowserCompat.CustomActionCallback() {}
        )
    }

    fun syncSharedPlayback(playback: RoomPlayback) {
        val extras = Bundle().apply { putRoomPlayback(playback) }
        mediaBrowser.sendCustomAction(
            ACTION_SYNC_SHARED_PLAYBACK,
            extras,
            object : MediaBrowserCompat.CustomActionCallback() {}
        )
    }

    fun restoreCatalogQueue() {
        mediaBrowser.sendCustomAction(
            ACTION_RESTORE_CATALOG_QUEUE,
            Bundle(),
            object : MediaBrowserCompat.CustomActionCallback() {}
        )
    }

    private fun Bundle.putRoomPlayback(playback: RoomPlayback) {
        putString(EXTRA_PLAYBACK_MEDIA_ID, playback.mediaId)
        putBoolean(EXTRA_PLAYBACK_IS_PLAYING, playback.isPlaying)
        putLong(EXTRA_PLAYBACK_POSITION_MS, playback.positionMs)
        putLong(EXTRA_PLAYBACK_UPDATED_AT, playback.updatedAtMs)
    }

    private inner class MediaBrowserConnectionCallback (
        private val context: Context
    ): MediaBrowserCompat.ConnectionCallback(){
        override fun onConnected() {
            super.onConnected()
            mediaController = MediaControllerCompat(context, mediaBrowser.sessionToken ).apply {
                registerCallback(MediaControllerCallback())
            }

            _isConnected.postValue(Event(Resource.success(true)))
        }


        override fun onConnectionFailed() {
            super.onConnectionFailed()
            _isConnected.postValue(Event(Resource.error("Couldn't connect to media browser", false)))
        }

        override fun onConnectionSuspended() {
            super.onConnectionSuspended()
            _isConnected.postValue(Event(Resource.error("The connection was suspended", false)))
        }
    }





    private inner class MediaControllerCallback : MediaControllerCompat.Callback(){
        override fun onPlaybackStateChanged(state: PlaybackStateCompat?) {
            super.onPlaybackStateChanged(state)

            _playbackState.postValue(state)
        }


        override fun onMetadataChanged(metadata: MediaMetadataCompat?) {
            super.onMetadataChanged(metadata)

            _curPlayingSong.postValue(metadata)
        }

        override fun onSessionDestroyed() {
//            super.onSessionDestroyed()
            mediaBrowserConnectionCallback.onConnectionSuspended()
        }


        override fun onSessionEvent(event: String?, extras: Bundle?) {
            super.onSessionEvent(event, extras)

            when(event){
                NETWORK_ERROR -> _networkError.postValue(Event(
                    Resource.error(
                        "Couldn't connect to the server. Please check your internet connection.",
                        null)
                        )
                    )
            }
        }
    }

















}