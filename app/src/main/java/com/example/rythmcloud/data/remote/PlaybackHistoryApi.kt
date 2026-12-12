package com.example.rythmcloud.data.remote

import com.example.rythmcloud.data.history.RecentPlay
import com.example.rythmcloud.data.history.SavePlaybackProgressRequest
import com.example.rythmcloud.data.history.SavePlaybackProgressResponse
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PUT

interface PlaybackHistoryApi {
    @GET("history")
    suspend fun getHistory(): List<RecentPlay>

    @PUT("history")
    suspend fun saveProgress(
        @Body request: SavePlaybackProgressRequest
    ): SavePlaybackProgressResponse
}
