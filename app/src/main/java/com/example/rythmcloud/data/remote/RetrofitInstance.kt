package com.example.rythmcloud.data.remote

import android.content.Context
import com.example.rythmcloud.data.auth.AuthApi
import com.example.rythmcloud.data.auth.RefreshRequest
import com.example.rythmcloud.data.auth.TokenStore
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

object RetrofitInstance {

    private const val BASE_URL = "http://10.126.36.231:5000/"
    private lateinit var tokenStore: TokenStore
    private lateinit var retrofit: Retrofit
    private lateinit var offlineSyncRetrofit: Retrofit
    private lateinit var refreshApi: AuthApi

    fun initialize(context: Context) {
        if (::retrofit.isInitialized) return

        tokenStore = TokenStore(context.applicationContext)
        val authInterceptor = Interceptor { chain ->
            val requestBuilder = chain.request().newBuilder()
            tokenStore.accessToken
                ?.takeIf { it.isNotBlank() }
                ?.let { requestBuilder.header("Authorization", "Bearer $it") }
            chain.proceed(requestBuilder.build())
        }

        val authenticator = Authenticator { _, response ->
            val currentToken = tokenStore.accessToken
            val refreshToken = tokenStore.refreshToken
            val currentUserId = tokenStore.userId
            if (
                currentToken.isNullOrBlank() ||
                refreshToken.isNullOrBlank() ||
                currentUserId.isNullOrBlank() ||
                response.request.header("Authorization") != "Bearer $currentToken"
            ) return@Authenticator null

            synchronized(tokenStore) {
                if (
                    tokenStore.userId != currentUserId ||
                    tokenStore.accessToken != currentToken ||
                    tokenStore.refreshToken != refreshToken
                ) return@synchronized null

                if (responseCount(response) >= 2) {
                    tokenStore.clearIfCurrentSession(currentUserId, refreshToken)
                    return@synchronized null
                }

                val refreshResult = runCatching {
                    runBlocking {
                        refreshApi.refresh(RefreshRequest(refreshToken))
                    }
                }
                val refreshed = refreshResult.getOrNull()

                if (refreshed == null) {
                    if ((refreshResult.exceptionOrNull() as? retrofit2.HttpException)?.code() == 401) {
                        tokenStore.clearIfCurrentSession(currentUserId, refreshToken)
                    }
                    return@synchronized null
                }

                if (
                    refreshed.user.id != currentUserId ||
                    !tokenStore.saveSessionIfCurrentSession(
                        currentUserId,
                        refreshToken,
                        refreshed
                    )
                ) return@synchronized null
                response.request.newBuilder()
                    .header("Authorization", "Bearer ${refreshed.accessToken}")
                    .build()
                }
            }

        retrofit = Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(
                OkHttpClient.Builder()
                    .addInterceptor(authInterceptor)
                    .authenticator(authenticator)
                    .build()
            )
            .addConverterFactory(GsonConverterFactory.create())
            .build()

        refreshApi = Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(OkHttpClient.Builder().build())
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(AuthApi::class.java)

        offlineSyncRetrofit = Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(OkHttpClient.Builder().build())
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }

    val api: SongApi
        get() = retrofit.create(SongApi::class.java)

    val playlistsApi: PlaylistApi
        get() = retrofit.create(PlaylistApi::class.java)

    val playbackHistoryApi: PlaybackHistoryApi
        get() = retrofit.create(PlaybackHistoryApi::class.java)

    val offlineSyncApi: OfflineSyncApi
        get() = offlineSyncRetrofit.create(OfflineSyncApi::class.java)

    val authApi: AuthApi
        get() = retrofit.create(AuthApi::class.java)

    suspend fun refreshSession(refreshToken: String) =
        refreshApi.refresh(RefreshRequest(refreshToken))

    fun createTokenStore(context: Context): TokenStore {
        return TokenStore(context.applicationContext)
    }

    fun socketServerUrl(): String = BASE_URL.trimEnd('/')

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }
}