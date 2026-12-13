package com.example.rythmcloud.di

import android.content.Context
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import com.example.rythmcloud.R
import com.example.rythmcloud.adapters.SwipeSongAdapter
import com.example.rythmcloud.data.auth.AuthRepository
import com.example.rythmcloud.data.auth.TokenStore
import com.example.rythmcloud.data.rooms.RoomSocketManager
import com.example.rythmcloud.data.remote.RetrofitInstance
import com.example.rythmcloud.player.MusicServiceConnection
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton


@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Singleton
    @Provides
    fun provideTokenStore(
        @ApplicationContext context: Context
    ) = TokenStore(context)

    @Singleton
    @Provides
    fun provideAuthRepository(
        tokenStore: TokenStore,
        @ApplicationContext context: Context
    ) = AuthRepository(tokenStore, context)

    @Singleton
    @Provides
    fun provideRoomSocketManager() = RoomSocketManager(RetrofitInstance.socketServerUrl())

    @Singleton
    @Provides
    fun provideMusicServiceConnection(
        @ApplicationContext context: Context
    ) = MusicServiceConnection(context)


    @Singleton
    @Provides
    fun provideSwipeSongAdapter() = SwipeSongAdapter()



    @Singleton
    @Provides
    fun provideGlideInstance(
        @ApplicationContext context: Context
    ) = Glide.with(context).setDefaultRequestOptions(
        RequestOptions()

            .placeholder(R.drawable.ic_image)
            .error(R.drawable.ic_image)
            .diskCacheStrategy(DiskCacheStrategy.DATA)
    )
}