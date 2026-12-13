package com.example.rythmcloud.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.rythmcloud.data.auth.TokenStore
import com.example.rythmcloud.data.rooms.RoomSocketManager
import com.example.rythmcloud.data.rooms.RoomUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class RoomViewModel @Inject constructor(
    private val tokenStore: TokenStore,
    private val roomSocketManager: RoomSocketManager
) : ViewModel() {
    val state: StateFlow<RoomUiState> = roomSocketManager.state

    fun connect() {
        roomSocketManager.connect(tokenStore.accessToken, tokenStore.userId)
    }

    fun createRoom() {
        viewModelScope.launch { roomSocketManager.createRoom() }
    }

    fun joinRoom(code: String) {
        viewModelScope.launch { roomSocketManager.joinRoom(code) }
    }

    fun leaveRoom() {
        viewModelScope.launch { roomSocketManager.leaveRoom() }
    }

    fun closeRoom() {
        viewModelScope.launch { roomSocketManager.closeRoom() }
    }

    fun addQueueSong(mediaId: String) {
        viewModelScope.launch { roomSocketManager.addQueueSong(mediaId) }
    }

    fun removeQueueSong(mediaId: String) {
        viewModelScope.launch { roomSocketManager.removeQueueSong(mediaId) }
    }

    fun reorderQueue(mediaIds: List<String>) {
        viewModelScope.launch { roomSocketManager.reorderQueue(mediaIds) }
    }

    fun disconnect() {
        roomSocketManager.disconnect()
    }
}
