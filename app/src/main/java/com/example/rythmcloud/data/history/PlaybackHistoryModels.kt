package com.example.rythmcloud.data.history

import com.example.rythmcloud.data.entities.Song

data class RecentPlay(
    val song: Song,
    val positionMs: Long,
    val lastPlayedAt: String
)

data class SavePlaybackProgressRequest(
    val mediaId: String,
    val positionMs: Long,
    val markPlayed: Boolean,
    val lastPlayedAt: String? = null
)

data class SavePlaybackProgressResponse(
    val mediaId: String,
    val positionMs: Long,
    val lastPlayedAt: String
)
