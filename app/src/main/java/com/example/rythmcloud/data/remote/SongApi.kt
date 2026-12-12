package com.example.rythmcloud.data.remote

import com.example.rythmcloud.data.entities.Song
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.POST
import retrofit2.http.Query

interface SongApi {
    @GET("songs")
    suspend fun getAllSongs(@Query("query") query: String? = null): List<Song>

    @GET("favorites")
    suspend fun getFavorites(): List<Song>

    @POST("favorites")
    suspend fun addFavorite(@Body request: FavoriteRequest): FavoriteMutationResponse

    @HTTP(method = "DELETE", path = "favorites", hasBody = true)
    suspend fun removeFavorite(@Body request: FavoriteRequest): FavoriteMutationResponse
}

data class FavoriteRequest(val mediaId: String)

data class FavoriteMutationResponse(
    val mediaId: String,
    val isFavorite: Boolean
)