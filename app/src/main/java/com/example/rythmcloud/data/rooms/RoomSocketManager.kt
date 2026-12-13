package com.example.rythmcloud.data.rooms

import io.socket.client.Ack
import io.socket.client.IO
import io.socket.client.Socket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.URISyntaxException
import kotlin.coroutines.resume

data class RoomMember(
    val id: String,
    val displayName: String,
    val isHost: Boolean
)

data class RoomPlayback(
    val mediaId: String?,
    val isPlaying: Boolean,
    val positionMs: Long,
    val updatedAtMs: Long
)

data class ListeningRoom(
    val id: String,
    val code: String,
    val hostUserId: String,
    val currentUserId: String,
    val currentMediaId: String?,
    val queue: List<String>,
    val playback: RoomPlayback,
    val members: List<RoomMember>,
    val revision: Long = 0L
) {
    val isCurrentUserHost: Boolean
        get() = currentUserId == hostUserId
}

data class RoomUiState(
    val isConnected: Boolean = false,
    val isConnecting: Boolean = false,
    val isBusy: Boolean = false,
    val room: ListeningRoom? = null,
    val syncGeneration: Long = 0L,
    val error: String? = null
)

class RoomSocketManager(
    private val serverUrl: String
) {
    private val _state = MutableStateFlow(RoomUiState())
    val state: StateFlow<RoomUiState> = _state.asStateFlow()

    private var socket: Socket? = null
    private var connectedToken: String? = null
    private var currentUserId: String? = null

    @Synchronized
    fun connect(accessToken: String?, userId: String?) {
        if (accessToken.isNullOrBlank() || userId.isNullOrBlank()) {
            update {
                it.copy(
                    isConnecting = false,
                    error = "Please sign in again to use listening rooms"
                )
            }
            return
        }
        val existingSocket = socket
        if (connectedToken == accessToken && currentUserId == userId && existingSocket != null) {
            if (existingSocket.connected()) return
            update { it.copy(isConnecting = true, error = null) }
            existingSocket.connect()
            return
        }

        disconnectSocket()
        connectedToken = accessToken
        currentUserId = userId
        update { it.copy(isConnecting = true, isConnected = false, error = null) }

        try {
            val options = IO.Options()
            options.auth = mapOf("token" to accessToken)
            options.reconnection = true
            val newSocket = IO.socket(serverUrl, options)
            socket = newSocket
            newSocket.on(Socket.EVENT_CONNECT) {
                update { it.copy(isConnecting = false, isConnected = true, error = null) }
                val roomCode = state.value.room?.code
                if (!roomCode.isNullOrBlank()) {
                    rejoinRoom(newSocket, roomCode)
                }
            }
            newSocket.on(Socket.EVENT_CONNECT_ERROR) { args ->
                val message = args.firstOrNull()?.toString()
                    ?: "Could not authenticate with the room server"
                update {
                    it.copy(
                        isConnecting = false,
                        isConnected = false,
                        error = message
                    )
                }
            }
            newSocket.on(Socket.EVENT_DISCONNECT) { args ->
                val reason = args.firstOrNull()?.toString()
                update {
                    it.copy(
                        isConnecting = reason != "io server disconnect",
                        isConnected = false,
                        room = if (reason == "io server disconnect") null else it.room,
                        error = if (reason == "io server disconnect") {
                            "Room connection closed. Reconnect to continue."
                        } else {
                            "Connection interrupted. Reconnecting..."
                        }
                    )
                }
            }
            newSocket.on("room:state") { args ->
                val roomJson = args.firstOrNull() as? JSONObject ?: return@on
                val room = parseRoom(roomJson) ?: return@on
                update { it.copy(room = room, error = null) }
            }
            newSocket.on("room:closed") { args ->
                val details = args.firstOrNull() as? JSONObject
                val reason = details?.optString("reason").orEmpty()
                update {
                    it.copy(
                        room = null,
                        error = when (reason) {
                            "host_left", "host_disconnected" -> "The host left; the room has closed."
                            else -> "The host closed the room."
                        }
                    )
                }
            }
            newSocket.connect()
        } catch (error: URISyntaxException) {
            update {
                it.copy(
                    isConnecting = false,
                    error = error.message ?: "Invalid room server URL"
                )
            }
        }
    }

    private fun rejoinRoom(activeSocket: Socket, roomCode: String) {
        activeSocket.emit(
            "room:join",
            JSONObject().put("code", roomCode),
            Ack { args ->
                val result = args.firstOrNull() as? JSONObject
                val roomJson = result?.optJSONObject("room")
                val room = if (result?.optBoolean("ok") == true && roomJson != null) {
                    parseRoom(roomJson)
                } else {
                    null
                }
                if (room != null) {
                    update {
                        it.copy(
                            room = room,
                            syncGeneration = it.syncGeneration + 1,
                            error = null
                        )
                    }
                } else {
                    val message = result?.optJSONObject("error")?.optString("message")
                        ?: "Could not rejoin the listening room"
                    update { it.copy(room = null, error = message) }
                }
            }
        )
    }

    suspend fun createRoom() {
        performRoomAction("room:create", JSONObject())
    }

    suspend fun joinRoom(code: String) {
        performRoomAction(
            "room:join",
            JSONObject().put("code", code.trim().uppercase())
        )
    }

    suspend fun leaveRoom() {
        if (performRoomAction("room:leave", JSONObject())) {
            update { it.copy(room = null) }
        }
    }

    suspend fun closeRoom() {
        val roomId = state.value.room?.id
            ?: error("Join a room before closing it")
        if (
            performRoomAction(
                "room:close",
                withExpectedRevision(JSONObject().put("roomId", roomId))
            )
        ) {
            update { it.copy(room = null) }
        }
    }

    suspend fun addQueueSong(mediaId: String) {
        performRoomAction(
            "queue:add",
            withExpectedRevision(JSONObject().put("mediaId", mediaId))
        )
    }

    suspend fun removeQueueSong(mediaId: String) {
        performRoomAction(
            "queue:remove",
            withExpectedRevision(JSONObject().put("mediaId", mediaId))
        )
    }

    suspend fun reorderQueue(mediaIds: List<String>) {
        performRoomAction(
            "queue:reorder",
            withExpectedRevision(JSONObject().put("mediaIds", org.json.JSONArray(mediaIds)))
        )
    }

    suspend fun playSongInRoom(mediaId: String, positionMs: Long = 0L) {
        val room = state.value.room
        if (room?.isCurrentUserHost == true && mediaId !in room.queue) {
            val added = performRoomAction(
                "queue:add",
                withExpectedRevision(JSONObject().put("mediaId", mediaId))
            )
            if (!added) return
        }
        sendPlaybackCommand("play", mediaId, positionMs)
    }

    suspend fun sendPlaybackCommand(
        action: String,
        mediaId: String? = null,
        positionMs: Long? = null
    ) {
        val payload = withExpectedRevision(JSONObject().put("action", action))
        mediaId?.let { payload.put("mediaId", it) }
        positionMs?.let { payload.put("positionMs", it) }
        performRoomAction("playback:command", payload)
    }

    suspend fun publishPlaybackPosition(positionMs: Long) {
        val room = state.value.room ?: return
        if (
            !state.value.isConnected ||
            !room.isCurrentUserHost ||
            !room.playback.isPlaying
        ) return
        try {
            val result = emitWithAcknowledgement(
                "playback:position",
                withExpectedRevision(
                    JSONObject().put("positionMs", positionMs.coerceAtLeast(0L))
                )
            )
            result.optJSONObject("room")?.let { roomJson ->
                parseRoom(roomJson)?.let { room ->
                    update { it.copy(room = room) }
                }
            }
            if (!result.optBoolean("ok")) {
                val message = result.optJSONObject("error")?.optString("message")
                    ?: "Playback position update failed"
                update { it.copy(error = message) }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            update { it.copy(error = error.message ?: "Playback position update failed") }
        }
    }

    @Synchronized
    fun disconnect() {
        disconnectSocket()
        connectedToken = null
        currentUserId = null
        update {
            it.copy(
                isConnected = false,
                isConnecting = false,
                isBusy = false,
                room = null
            )
        }
    }

    private suspend fun performRoomAction(event: String, payload: JSONObject): Boolean {
        if (!state.value.isConnected) {
            update { it.copy(error = "Not connected to the room server") }
            return false
        }
        update { it.copy(isBusy = true, error = null) }
        return try {
            val result = emitWithAcknowledgement(event, payload)
            if (!result.optBoolean("ok")) {
                val error = result.optJSONObject("error")
                result.optJSONObject("room")?.let { roomJson ->
                    parseRoom(roomJson)?.let { room ->
                        update { it.copy(room = room) }
                    }
                }
                throw IllegalStateException(
                    error?.optString("message") ?: "Room operation failed"
                )
            }
            val roomJson = result.optJSONObject("room")
            roomJson?.let { room ->
                parseRoom(room)?.let { parsed ->
                    update { it.copy(room = parsed) }
                }
            }
            if (event == "room:leave" || event == "room:close") {
                update { it.copy(room = null) }
            }
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            update { it.copy(error = error.message ?: "Room operation failed") }
            false
        } finally {
            update { it.copy(isBusy = false) }
        }
    }

    private suspend fun emitWithAcknowledgement(
        event: String,
        payload: JSONObject
    ): JSONObject = withTimeoutOrNull(10_000) {
        suspendCancellableCoroutine { continuation ->
            val activeSocket = socket
            if (activeSocket == null || !activeSocket.connected()) {
                continuation.resume(
                    JSONObject()
                        .put("ok", false)
                        .put("error", JSONObject().put("message", "Room connection was lost"))
                )
            } else {
                activeSocket.emit(event, payload, Ack { args ->
                    if (continuation.isActive) {
                        val response = args.firstOrNull() as? JSONObject
                            ?: JSONObject()
                                .put("ok", false)
                                .put(
                                    "error",
                                    JSONObject().put("message", "Invalid room server response")
                                )
                        continuation.resume(response)
                    }
                })
            }
        }
    } ?: throw IllegalStateException("Room server did not respond")

    private fun parseRoom(json: JSONObject): ListeningRoom? {
        val id = json.optString("id").takeIf(String::isNotBlank) ?: return null
        val code = json.optString("code")
        val hostUserId = json.optString("hostUserId")
        val memberArray = json.optJSONArray("members") ?: return null
        val queueArray = json.optJSONArray("queue")
        val queue = queueArray?.let { values ->
            (0 until values.length()).mapNotNull { index ->
                values.optString(index).takeIf(String::isNotBlank)
            }
        }.orEmpty()
        val playbackJson = json.optJSONObject("playback")
        val playbackMediaId = playbackJson?.let {
            if (it.isNull("mediaId")) null else it.optString("mediaId")
                .takeIf(String::isNotBlank)
        }
        val playback = RoomPlayback(
            mediaId = playbackMediaId
                ?: if (json.isNull("currentMediaId")) null else {
                    json.optString("currentMediaId").takeIf(String::isNotBlank)
                },
            isPlaying = playbackJson?.optBoolean("isPlaying") ?: false,
            positionMs = playbackJson?.optLong("positionMs")?.coerceAtLeast(0L) ?: 0L,
            updatedAtMs = playbackJson?.optLong("updatedAt")
                ?: System.currentTimeMillis()
        )
        val members = (0 until memberArray.length()).mapNotNull { index ->
            val member = memberArray.optJSONObject(index) ?: return@mapNotNull null
            RoomMember(
                id = member.optString("id"),
                displayName = member.optString("displayName", "Listener"),
                isHost = member.optBoolean("isHost")
            )
        }
        return ListeningRoom(
            id = id,
            code = code,
            hostUserId = hostUserId,
            currentUserId = currentUserId.orEmpty(),
            currentMediaId = playback.mediaId,
            queue = queue,
            playback = playback,
            members = members,
            revision = json.optLong("revision", 0L).coerceAtLeast(0L)
        )
    }

    private fun withExpectedRevision(payload: JSONObject): JSONObject {
        state.value.room?.let { room ->
            payload.put("expectedRevision", room.revision)
        }
        return payload
    }

    private fun disconnectSocket() {
        socket?.off()
        socket?.disconnect()
        socket = null
    }

    private inline fun update(transform: (RoomUiState) -> RoomUiState) {
        _state.value = transform(_state.value)
    }
}
