package com.example.rythmcloud.data.playlist

import com.example.rythmcloud.data.entities.Song

data class PlaylistSummary(
    val id: String,
    val name: String,
    val songCount: Int
)

data class PlaylistDetail(
    val id: String,
    val name: String,
    val songs: List<Song>
)

data class PlaylistNameRequest(val name: String)

data class PlaylistSongRequest(val mediaId: String)

data class ReorderPlaylistSongsRequest(val mediaIds: List<String>)
