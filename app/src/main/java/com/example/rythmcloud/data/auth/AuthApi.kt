package com.example.rythmcloud.data.auth

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import okhttp3.MultipartBody
import retrofit2.http.Multipart
import retrofit2.http.Part

interface AuthApi {
    @POST("auth/register")
    suspend fun register(@Body request: RegisterRequest): AuthResponse

    @POST("auth/login")
    suspend fun login(@Body request: LoginRequest): AuthResponse

    @GET("auth/me")
    suspend fun getCurrentUser(): CurrentUserResponse

    @PATCH("auth/me")
    suspend fun updateCurrentUser(
        @Body request: UpdateProfileRequest
    ): CurrentUserResponse

    @Multipart
    @POST("auth/me/avatar")
    suspend fun uploadAvatar(
        @Part image: MultipartBody.Part
    ): CurrentUserResponse

    @POST("auth/refresh")
    suspend fun refresh(@Body request: RefreshRequest): AuthResponse

    @POST("auth/logout")
    suspend fun logout(@Body request: RefreshRequest)
}
