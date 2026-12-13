package com.example.rythmcloud.data.remote

import com.example.rythmcloud.data.history.SavePlaybackProgressRequest
import com.example.rythmcloud.data.history.SavePlaybackProgressResponse
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.Header
import retrofit2.http.HTTP
import retrofit2.http.POST
import retrofit2.http.PUT

interface OfflineSyncApi {
    @POST("favorites")
    suspend fun addFavorite(
        @Header("Authorization") authorization: String,
        @Body request: FavoriteRequest
    ): FavoriteMutationResponse

    @HTTP(method = "DELETE", path = "favorites", hasBody = true)
    suspend fun removeFavorite(
        @Header("Authorization") authorization: String,
        @Body request: FavoriteRequest
    ): FavoriteMutationResponse

    @PUT("history")
    suspend fun savePlaybackProgress(
        @Header("Authorization") authorization: String,
        @Body request: SavePlaybackProgressRequest
    ): SavePlaybackProgressResponse
}
