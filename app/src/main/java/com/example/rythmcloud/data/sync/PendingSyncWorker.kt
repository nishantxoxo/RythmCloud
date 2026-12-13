package com.example.rythmcloud.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.rythmcloud.data.auth.TokenStore
import com.example.rythmcloud.data.history.SavePlaybackProgressRequest
import com.example.rythmcloud.data.local.OfflineLibraryRepository
import com.example.rythmcloud.data.local.PendingSyncActionEntity
import com.example.rythmcloud.data.local.PendingSyncActionType
import com.example.rythmcloud.data.remote.FavoriteRequest
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import retrofit2.HttpException
import timber.log.Timber

@HiltWorker
class PendingSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val repository: OfflineLibraryRepository,
    private val tokenStore: TokenStore,
    private val remote: PendingSyncRemote
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val userId = inputData.getString(KEY_USER_ID)
            ?.takeIf { it.isNotBlank() }
            ?: return Result.failure(workDataOf(KEY_ERROR to "Missing user id"))

        while (true) {
            currentCoroutineContext().ensureActive()
            if (tokenStore.userId != userId) return Result.success()
            if (tokenStore.accessToken.isNullOrBlank()) {
                val refreshToken = tokenStore.refreshToken
                    ?: return authenticationRequired()
                val refreshedSession = try {
                    remote.refreshSession(refreshToken)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: HttpException) {
                    if (error.code() == 401) return authenticationRequired()
                    Timber.w(error, "Unable to refresh session for offline sync")
                    return Result.retry()
                } catch (error: Exception) {
                    Timber.w(error, "Unable to refresh session for offline sync")
                    return Result.retry()
                }
                if (refreshedSession.user.id != userId) {
                    return authenticationRequired()
                }
                if (
                    !tokenStore.saveSessionIfCurrentSession(
                        userId,
                        refreshToken,
                        refreshedSession
                    )
                ) {
                    if (tokenStore.userId != userId) return Result.success()
                    if (tokenStore.accessToken.isNullOrBlank()) {
                        return authenticationRequired()
                    }
                }
            }

            val actions = repository.getPendingSyncActions(userId)
            if (actions.isEmpty()) {
                delay(EMPTY_QUEUE_RECHECK_MS)
                if (repository.getPendingSyncActions(userId).isEmpty()) {
                    return Result.success()
                }
                continue
            }

            for (action in actions) {
                currentCoroutineContext().ensureActive()
                if (tokenStore.userId != userId) return Result.success()

                try {
                    if (!syncActionForUser(action, userId)) return Result.success()
                    repository.acknowledgeSyncAction(action)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: AuthenticationRequiredException) {
                    Timber.w(error, "Authentication required to sync offline changes")
                    return authenticationRequired(error.message)
                } catch (error: IllegalArgumentException) {
                    Timber.e(
                        error,
                        "Invalid pending sync action for user $userId and media ${action.mediaId}"
                    )
                    return Result.failure(workDataOf(KEY_ERROR to error.message))
                } catch (error: Exception) {
                    Timber.w(
                        error,
                        "Pending sync failed for user $userId and media ${action.mediaId}"
                    )
                    return Result.retry()
                }

                if (tokenStore.userId != userId) return Result.success()
            }
        }
    }

    private suspend fun syncActionForUser(
        action: PendingSyncActionEntity,
        userId: String
    ): Boolean {
        if (tokenStore.userId != userId) return false
        val accessToken = tokenStore.accessToken
            ?.takeIf { it.isNotBlank() }
            ?: throw AuthenticationRequiredException()
        try {
            syncAction(action, "Bearer $accessToken")
        } catch (error: HttpException) {
            if (error.code() != 401) throw error
            if (tokenStore.userId != userId) return false

            val refreshToken = tokenStore.refreshToken
                ?: throw AuthenticationRequiredException()
            val refreshedSession = try {
                remote.refreshSession(refreshToken)
            } catch (refreshError: HttpException) {
                if (refreshError.code() == 401) {
                    throw AuthenticationRequiredException()
                }
                throw refreshError
            }
            if (refreshedSession.user.id != userId) {
                throw AuthenticationRequiredException()
            }
            if (
                !tokenStore.saveSessionIfCurrentSession(
                    userId,
                    refreshToken,
                    refreshedSession
                )
            ) {
                if (tokenStore.userId != userId) return false
                val latestToken = tokenStore.accessToken
                    ?.takeIf { it.isNotBlank() && it != accessToken }
                    ?: throw AuthenticationRequiredException()
                try {
                    syncAction(action, "Bearer $latestToken")
                } catch (retryError: HttpException) {
                    if (retryError.code() == 401) {
                        throw AuthenticationRequiredException()
                    }
                    throw retryError
                }
                return true
            }
            try {
                syncAction(action, "Bearer ${refreshedSession.accessToken}")
            } catch (retryError: HttpException) {
                if (retryError.code() == 401) {
                    throw AuthenticationRequiredException()
                }
                throw retryError
            }
        }
        return true
    }

    private fun authenticationRequired(message: String? = null) =
        Result.failure(
            workDataOf(
                KEY_ERROR to (message ?: "Sign in again to sync offline changes"),
                KEY_AUTH_REQUIRED to true
            )
        )

    private class AuthenticationRequiredException(
        message: String = "Sign in again to sync offline changes"
    ) : Exception(message)

    private suspend fun syncAction(
        action: PendingSyncActionEntity,
        authorization: String
    ) {
        when (action.actionType) {
            PendingSyncActionType.FAVORITE -> {
                val isFavorite = action.isFavorite
                    ?: throw IllegalArgumentException("Favorite action is missing its value")
                val request = FavoriteRequest(action.mediaId)
                val response = if (isFavorite) {
                    remote.addFavorite(authorization, request)
                } else {
                    remote.removeFavorite(authorization, request)
                }
                require(response.mediaId == action.mediaId && response.isFavorite == isFavorite) {
                    "Server did not confirm the requested favorite state"
                }
            }

            PendingSyncActionType.HISTORY -> {
                val positionMs = action.positionMs
                    ?: throw IllegalArgumentException("History action is missing its position")
                val lastPlayedAt = action.lastPlayedAt
                    ?: throw IllegalArgumentException("History action is missing its timestamp")
                val response = remote.savePlaybackProgress(
                    authorization,
                    SavePlaybackProgressRequest(
                        mediaId = action.mediaId,
                        positionMs = positionMs,
                        markPlayed = action.markPlayed ?: true,
                        lastPlayedAt = lastPlayedAt
                    )
                )
                require(response.mediaId == action.mediaId && response.positionMs == positionMs) {
                    "Server did not confirm the requested playback position"
                }
            }

            else -> throw IllegalArgumentException(
                "Unsupported pending sync action: ${action.actionType}"
            )
        }
    }

    companion object {
        const val KEY_USER_ID = "user_id"
        const val KEY_ERROR = "error"
        const val KEY_AUTH_REQUIRED = "auth_required"
        private const val EMPTY_QUEUE_RECHECK_MS = 300L
    }
}
