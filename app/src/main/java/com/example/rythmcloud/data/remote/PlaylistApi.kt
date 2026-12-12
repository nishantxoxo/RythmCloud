package com.example.rythmcloud.data.remote

import com.example.rythmcloud.data.playlist.PlaylistDetail
import com.example.rythmcloud.data.playlist.PlaylistNameRequest
import com.example.rythmcloud.data.playlist.PlaylistSongRequest
import com.example.rythmcloud.data.playlist.PlaylistSummary
import com.example.rythmcloud.data.playlist.ReorderPlaylistSongsRequest
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path

interface PlaylistApi {
    @GET("playlists")
    suspend fun getPlaylists(): List<PlaylistSummary>

    @POST("playlists")
    suspend fun createPlaylist(
        @Body request: PlaylistNameRequest
    ): PlaylistSummary

    @GET("playlists/{playlistId}")
    suspend fun getPlaylist(
        @Path("playlistId") playlistId: String
    ): PlaylistDetail

    @PATCH("playlists/{playlistId}")
    suspend fun renamePlaylist(
        @Path("playlistId") playlistId: String,
        @Body request: PlaylistNameRequest
    ): PlaylistDetail

    @DELETE("playlists/{playlistId}")
    suspend fun deletePlaylist(@Path("playlistId") playlistId: String)

    @POST("playlists/{playlistId}/songs")
    suspend fun addSong(
        @Path("playlistId") playlistId: String,
        @Body request: PlaylistSongRequest
    ): PlaylistDetail

    @HTTP(method = "DELETE", path = "playlists/{playlistId}/songs", hasBody = true)
    suspend fun removeSong(
        @Path("playlistId") playlistId: String,
        @Body request: PlaylistSongRequest
    ): PlaylistDetail

    @PATCH("playlists/{playlistId}/songs/reorder")
    suspend fun reorderSongs(
        @Path("playlistId") playlistId: String,
        @Body request: ReorderPlaylistSongsRequest
    ): PlaylistDetail
}
