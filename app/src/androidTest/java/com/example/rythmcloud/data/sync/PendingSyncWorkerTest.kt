package com.example.rythmcloud.data.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.example.rythmcloud.data.auth.AuthResponse
import com.example.rythmcloud.data.auth.TokenStore
import com.example.rythmcloud.data.auth.User
import com.example.rythmcloud.data.entities.Song
import com.example.rythmcloud.data.history.SavePlaybackProgressRequest
import com.example.rythmcloud.data.history.SavePlaybackProgressResponse
import com.example.rythmcloud.data.local.OfflineLibraryDatabase
import com.example.rythmcloud.data.local.OfflineLibraryRepository
import com.example.rythmcloud.data.remote.FavoriteMutationResponse
import com.example.rythmcloud.data.remote.FavoriteRequest
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class PendingSyncWorkerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun expiredRefreshAuthenticationKeepsOutboxAndReturnsVisibleFailure() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(
            context,
            OfflineLibraryDatabase::class.java
        ).allowMainThreadQueries().build()
        val repository = OfflineLibraryRepository(database)
        val tokenStore = testTokenStore()
        val user = testUser("sync-expired-user")
        val song = testSong("expired-auth-track")
        tokenStore.saveSession(AuthResponse(user, "expired-access", "revoked-refresh"))
        repository.setFavorite(user.id, song, isFavorite = true)
        val remote = TestRemote(
            refresh = { throw unauthorized() },
            favorite = { _, _ -> throw unauthorized() }
        )

        try {
            val result = buildWorker(repository, tokenStore, remote, user.id).doWork()

            assertTrue(result is ListenableWorker.Result.Failure)
            assertTrue(
                result.outputData.getBoolean(PendingSyncWorker.KEY_AUTH_REQUIRED, false)
            )
            assertTrue(
                result.outputData.getString(PendingSyncWorker.KEY_ERROR)
                    ?.contains("Sign in again") == true
            )
            assertEquals(1, repository.getPendingSyncActions(user.id).size)
            assertEquals(user.id, tokenStore.userId)
        } finally {
            tokenStore.clear()
            database.close()
        }
    }

    @Test
    fun signOutOrAccountSwitchNeverSendsOrAcknowledgesAnotherUsersAction() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(
            context,
            OfflineLibraryDatabase::class.java
        ).allowMainThreadQueries().build()
        val repository = OfflineLibraryRepository(database)
        val tokenStore = testTokenStore()
        val owner = testUser("offline-owner")
        val otherUser = testUser("signed-in-user")
        val song = testSong("account-switch-track")
        repository.setFavorite(owner.id, song, isFavorite = true)
        val remote = TestRemote()

        try {
            for (signedInUser in listOf(otherUser, null)) {
                if (signedInUser == null) {
                    tokenStore.clear()
                } else {
                    tokenStore.saveSession(
                        AuthResponse(signedInUser, "other-access", "other-refresh")
                    )
                }

                val result = buildWorker(
                    repository,
                    tokenStore,
                    remote,
                    owner.id
                ).doWork()

                assertTrue(result is ListenableWorker.Result.Success)
                assertEquals(0, remote.favoriteCalls)
                assertEquals(1, repository.getPendingSyncActions(owner.id).size)
            }
            assertEquals(otherUser.id, tokenStore.userId)
        } finally {
            tokenStore.clear()
            database.close()
        }
    }

    @Test
    fun accountSwitchDuringRefreshCannotOverwriteNewSessionOrDropPendingAction() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(
            context,
            OfflineLibraryDatabase::class.java
        ).allowMainThreadQueries().build()
        val repository = OfflineLibraryRepository(database)
        val tokenStore = testTokenStore()
        val owner = testUser("refresh-owner")
        val otherUser = testUser("refresh-new-user")
        val song = testSong("refresh-account-switch-track")
        tokenStore.saveSession(AuthResponse(owner, "old-access", "old-refresh"))
        repository.setFavorite(owner.id, song, isFavorite = true)
        val remote = TestRemote(
            refresh = {
                tokenStore.saveSession(
                    AuthResponse(otherUser, "new-user-access", "new-user-refresh")
                )
                AuthResponse(owner, "refreshed-owner-access", "refreshed-owner-refresh")
            },
            favorite = { _, _ -> throw unauthorized() }
        )

        try {
            val result = buildWorker(repository, tokenStore, remote, owner.id).doWork()

            assertTrue(result is ListenableWorker.Result.Success)
            assertEquals(otherUser.id, tokenStore.userId)
            assertEquals("new-user-access", tokenStore.accessToken)
            assertEquals(1, repository.getPendingSyncActions(owner.id).size)
        } finally {
            tokenStore.clear()
            database.close()
        }
    }

    @Test
    fun newerLocalFavoriteChangeSurvivesOlderServerConfirmation() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(
            context,
            OfflineLibraryDatabase::class.java
        ).allowMainThreadQueries().build()
        val repository = OfflineLibraryRepository(database)
        val tokenStore = testTokenStore()
        val user = testUser("sync-conflict-user")
        val song = testSong("sync-conflict-track")
        tokenStore.saveSession(AuthResponse(user, "conflict-access", "conflict-refresh"))
        repository.setFavorite(user.id, song, isFavorite = true)
        val remote = TestRemote(
            favorite = { _, request ->
                repository.setFavorite(user.id, song, isFavorite = false)
                FavoriteMutationResponse(request.mediaId, true)
            }
        )

        try {
            val result = buildWorker(repository, tokenStore, remote, user.id).doWork()

            assertTrue(result is ListenableWorker.Result.Success)
            assertEquals(1, remote.favoriteCalls)
            assertEquals(1, remote.removeFavoriteCalls)
            assertEquals(emptyList<Song>(), repository.getFavoriteSongs(user.id))
            assertTrue(repository.getPendingSyncActions(user.id).isEmpty())
        } finally {
            tokenStore.clear()
            database.close()
        }
    }

    private fun buildWorker(
        repository: OfflineLibraryRepository,
        tokenStore: TokenStore,
        remote: PendingSyncRemote,
        userId: String
    ): PendingSyncWorker {
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters
            ): ListenableWorker? {
                if (workerClassName != PendingSyncWorker::class.java.name) return null
                return PendingSyncWorker(appContext, workerParameters, repository, tokenStore, remote)
            }
        }
        return TestListenableWorkerBuilder
            .from(context, PendingSyncWorker::class.java)
            .setInputData(workDataOf(PendingSyncWorker.KEY_USER_ID to userId))
            .setWorkerFactory(factory)
            .build()
    }

    private class TestRemote(
        private val refresh: suspend (String) -> AuthResponse = {
            error("Unexpected session refresh")
        },
        private val favorite: suspend (String, FavoriteRequest) -> FavoriteMutationResponse = {
                _, request ->
            FavoriteMutationResponse(request.mediaId, true)
        },
        private val onRemoveFavorite: suspend (String, FavoriteRequest) -> FavoriteMutationResponse =
            { _, request -> FavoriteMutationResponse(request.mediaId, false) }
    ) : PendingSyncRemote {
        var favoriteCalls = 0
            private set
        var removeFavoriteCalls = 0
            private set

        override suspend fun refreshSession(refreshToken: String) = refresh(refreshToken)

        override suspend fun addFavorite(
            authorization: String,
            request: FavoriteRequest
        ): FavoriteMutationResponse {
            favoriteCalls += 1
            return favorite(authorization, request)
        }

        override suspend fun removeFavorite(
            authorization: String,
            request: FavoriteRequest
        ): FavoriteMutationResponse {
            removeFavoriteCalls += 1
            return onRemoveFavorite(authorization, request)
        }

        override suspend fun savePlaybackProgress(
            authorization: String,
            request: SavePlaybackProgressRequest
        ) = SavePlaybackProgressResponse(
            mediaId = request.mediaId,
            positionMs = request.positionMs,
            lastPlayedAt = request.lastPlayedAt.orEmpty()
        )
    }

    private fun unauthorized() = HttpException(
        Response.error<Any>(
            401,
            "unauthorized".toResponseBody("text/plain".toMediaType())
        )
    )

    private fun testUser(id: String) = User(
        id = id,
        email = "$id@example.test",
        displayName = null,
        role = "USER"
    )

    private fun testTokenStore() = TokenStore(context, "offline_sync_test_session")

    private fun testSong(mediaId: String) = Song(
        mediaId = mediaId,
        title = "Offline test track",
        subtitle = "Test",
        songUri = "https://example.test/track.mp3",
        imageUri = "https://example.test/cover.jpg"
    )
}
