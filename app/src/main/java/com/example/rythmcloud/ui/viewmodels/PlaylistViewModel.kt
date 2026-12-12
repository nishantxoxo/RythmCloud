package com.example.rythmcloud.ui.viewmodels

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.rythmcloud.data.entities.Song
import com.example.rythmcloud.data.playlist.PlaylistDetail
import com.example.rythmcloud.data.playlist.PlaylistNameRequest
import com.example.rythmcloud.data.playlist.PlaylistSongRequest
import com.example.rythmcloud.data.playlist.PlaylistSummary
import com.example.rythmcloud.data.playlist.ReorderPlaylistSongsRequest
import com.example.rythmcloud.data.remote.RetrofitInstance
import com.example.rythmcloud.other.Resource
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@HiltViewModel
class PlaylistViewModel @Inject constructor() : ViewModel() {
    private val api = RetrofitInstance.playlistsApi
    private val songApi = RetrofitInstance.api

    private val _playlists = MutableLiveData<Resource<List<PlaylistSummary>>>()
    val playlists: LiveData<Resource<List<PlaylistSummary>>> = _playlists

    private val _selectedPlaylist = MutableLiveData<Resource<PlaylistDetail>>()
    val selectedPlaylist: LiveData<Resource<PlaylistDetail>> = _selectedPlaylist

    private val _catalogSongs = MutableLiveData<Resource<List<Song>>>()
    val catalogSongs: LiveData<Resource<List<Song>>> = _catalogSongs

    private val _isBusy = MutableLiveData(false)
    val isBusy: LiveData<Boolean> = _isBusy

    private val _errorMessage = MutableLiveData<String?>()
    val errorMessage: LiveData<String?> = _errorMessage

    private var detailJob: Job? = null

    fun loadPlaylists() {
        viewModelScope.launch {
            _playlists.value = Resource.loading(_playlists.value?.data)
            _errorMessage.value = null
            try {
                _playlists.value = Resource.success(api.getPlaylists())
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _playlists.value = Resource.error(
                    error.message ?: "Failed to load playlists",
                    _playlists.value?.data
                )
            }
        }
    }

    fun loadSongCatalog() {
        if (_catalogSongs.value?.status == com.example.rythmcloud.other.Status.SUCCESS) return

        viewModelScope.launch {
            _catalogSongs.value = Resource.loading(_catalogSongs.value?.data)
            try {
                _catalogSongs.value = Resource.success(songApi.getAllSongs())
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _catalogSongs.value = Resource.error(
                    error.message ?: "Failed to load songs",
                    _catalogSongs.value?.data
                )
            }
        }
    }

    fun openPlaylist(playlistId: String) {
        detailJob?.cancel()
        _selectedPlaylist.value = Resource.loading(null)
        _errorMessage.value = null
        detailJob = viewModelScope.launch {
            try {
                _selectedPlaylist.value = Resource.success(api.getPlaylist(playlistId))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _selectedPlaylist.value = Resource.error(
                    error.message ?: "Failed to load playlist",
                    null
                )
            }
        }
    }

    fun closePlaylist() {
        detailJob?.cancel()
        _selectedPlaylist.value = null
        _errorMessage.value = null
    }

    fun createPlaylist(name: String) = mutate {
        val playlist = api.createPlaylist(PlaylistNameRequest(name.trim()))
        val existing = _playlists.value?.data.orEmpty()
        _playlists.value = Resource.success(listOf(playlist) + existing)
    }

    fun renamePlaylist(playlistId: String, name: String) = mutate {
        val playlist = api.renamePlaylist(playlistId, PlaylistNameRequest(name.trim()))
        updateSelectedPlaylist(playlist)
        _playlists.value = Resource.success(
            _playlists.value?.data.orEmpty().map {
                if (it.id == playlistId) it.copy(name = playlist.name) else it
            }
        )
    }

    fun deletePlaylist(playlistId: String) = mutate {
        api.deletePlaylist(playlistId)
        _playlists.value = Resource.success(
            _playlists.value?.data.orEmpty().filterNot { it.id == playlistId }
        )
        if (_selectedPlaylist.value?.data?.id == playlistId) {
            closePlaylist()
        }
    }

    fun addSong(playlistId: String, song: Song) = mutate {
        updateSelectedPlaylist(
            api.addSong(playlistId, PlaylistSongRequest(song.mediaId))
        )
    }

    fun removeSong(playlistId: String, song: Song) = mutate {
        updateSelectedPlaylist(
            api.removeSong(playlistId, PlaylistSongRequest(song.mediaId))
        )
    }

    fun reorderSongs(playlistId: String, mediaIds: List<String>) = mutate {
        updateSelectedPlaylist(
            api.reorderSongs(playlistId, ReorderPlaylistSongsRequest(mediaIds))
        )
    }

    private fun updateSelectedPlaylist(playlist: PlaylistDetail) {
        _selectedPlaylist.value = Resource.success(playlist)
        _playlists.value = Resource.success(
            _playlists.value?.data.orEmpty().map {
                if (it.id == playlist.id) {
                    it.copy(name = playlist.name, songCount = playlist.songs.size)
                } else {
                    it
                }
            }
        )
    }

    private fun mutate(action: suspend () -> Unit) {
        if (_isBusy.value == true) return

        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _errorMessage.value = error.message ?: "Playlist update failed"
            } finally {
                _isBusy.value = false
            }
        }
    }
}
