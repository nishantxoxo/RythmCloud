package com.example.rythmcloud.data.sync

import com.example.rythmcloud.data.auth.AuthResponse
import com.example.rythmcloud.data.history.SavePlaybackProgressRequest
import com.example.rythmcloud.data.history.SavePlaybackProgressResponse
import com.example.rythmcloud.data.remote.FavoriteMutationResponse
import com.example.rythmcloud.data.remote.FavoriteRequest
import com.example.rythmcloud.data.remote.RetrofitInstance
import javax.inject.Inject

interface PendingSyncRemote {
    suspend fun refreshSession(refreshToken: String): AuthResponse

    suspend fun addFavorite(
        authorization: String,
        request: FavoriteRequest
    ): FavoriteMutationResponse

    suspend fun removeFavorite(
        authorization: String,
        request: FavoriteRequest
    ): FavoriteMutationResponse

    suspend fun savePlaybackProgress(
        authorization: String,
        request: SavePlaybackProgressRequest
    ): SavePlaybackProgressResponse
}

class RetrofitPendingSyncRemote @Inject constructor() : PendingSyncRemote {
    override suspend fun refreshSession(refreshToken: String): AuthResponse =
        RetrofitInstance.refreshSession(refreshToken)

    override suspend fun addFavorite(
        authorization: String,
        request: FavoriteRequest
    ): FavoriteMutationResponse =
        RetrofitInstance.offlineSyncApi.addFavorite(authorization, request)

    override suspend fun removeFavorite(
        authorization: String,
        request: FavoriteRequest
    ): FavoriteMutationResponse =
        RetrofitInstance.offlineSyncApi.removeFavorite(authorization, request)

    override suspend fun savePlaybackProgress(
        authorization: String,
        request: SavePlaybackProgressRequest
    ): SavePlaybackProgressResponse =
        RetrofitInstance.offlineSyncApi.savePlaybackProgress(authorization, request)
}
