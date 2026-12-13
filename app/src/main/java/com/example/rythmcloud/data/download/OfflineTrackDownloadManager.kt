package com.example.rythmcloud.data.download

import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.rythmcloud.data.local.DownloadStatus
import com.example.rythmcloud.data.local.OfflineLibraryRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.guava.await

@Singleton
class OfflineTrackDownloadManager @Inject constructor(
    private val workManager: WorkManager,
    private val repository: OfflineLibraryRepository,
    private val fileStore: OfflineTrackFileStore
) {
    suspend fun enqueue(mediaId: String, replace: Boolean = false) {
        val track = repository.getOfflineTrack(mediaId)
            ?: error("Cannot download a track that is not cached")
        if (track.downloadStatus == DownloadStatus.AVAILABLE &&
            fileStore.isValidLocalFile(track)
        ) {
            return
        }

        if (track.downloadStatus != DownloadStatus.QUEUED &&
            track.downloadStatus != DownloadStatus.DOWNLOADING
        ) {
            repository.updateDownloadStatus(
                mediaId = mediaId,
                status = DownloadStatus.QUEUED,
                downloadProgress = -1
            )
        }
        val request = OneTimeWorkRequestBuilder<OfflineTrackDownloadWorker>()
            .setInputData(workDataOf(OfflineTrackDownloadWorker.KEY_MEDIA_ID to mediaId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresStorageNotLow(true)
                    .build()
            )
            .setBackoffCriteria(
                androidx.work.BackoffPolicy.EXPONENTIAL,
                30_000L,
                java.util.concurrent.TimeUnit.MILLISECONDS
            )
            .build()

        workManager.enqueueUniqueWork(
            uniqueWorkName(mediaId),
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request
        ).result.await()
    }

    suspend fun cancel(mediaId: String) {
        workManager.cancelUniqueWork(uniqueWorkName(mediaId)).result.await()
        fileStore.withTrackLock(mediaId) {
            val currentTrack = repository.getOfflineTrack(mediaId) ?: return@withTrackLock
            if (
                currentTrack.downloadStatus == DownloadStatus.QUEUED ||
                currentTrack.downloadStatus == DownloadStatus.DOWNLOADING
            ) {
                fileStore.deleteDownloadFiles(mediaId)
                repository.updateDownloadStatus(
                    mediaId = mediaId,
                    status = DownloadStatus.NOT_DOWNLOADED
                )
            }
        }
    }

    suspend fun remove(mediaId: String) {
        workManager.cancelUniqueWork(uniqueWorkName(mediaId)).result.await()
        fileStore.withTrackLock(mediaId) {
            fileStore.deleteDownloadFiles(mediaId)
            repository.updateDownloadStatus(
                mediaId = mediaId,
                status = DownloadStatus.NOT_DOWNLOADED
            )
        }
    }

    suspend fun retry(mediaId: String) {
        enqueue(mediaId, replace = true)
    }

    suspend fun clearAll() {
        val tracks = repository.getOfflineTracks().filter {
            it.downloadStatus != DownloadStatus.NOT_DOWNLOADED ||
                !it.localAudioPath.isNullOrBlank()
        }
        tracks.forEach { track ->
            workManager.cancelUniqueWork(uniqueWorkName(track.song.mediaId)).result.await()
        }
        tracks.forEach { track ->
            fileStore.withTrackLock(track.song.mediaId) {
                fileStore.deleteDownloadFiles(track.song.mediaId)
                repository.updateDownloadStatus(
                    mediaId = track.song.mediaId,
                    status = DownloadStatus.NOT_DOWNLOADED
                )
            }
        }
        fileStore.deleteAllDownloadFiles()
    }

    fun storageUsage() = fileStore.storageUsage()

    suspend fun reconcile() {
        for (track in repository.getOfflineTracks()) {
            when (track.downloadStatus) {
                DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> enqueue(track.song.mediaId)
                DownloadStatus.AVAILABLE -> {
                    if (!fileStore.isValidLocalFile(track)) {
                        val errorMessage = try {
                            fileStore.deleteDownloadFiles(track.song.mediaId)
                            "Downloaded file is missing or invalid"
                        } catch (error: java.io.IOException) {
                            "Downloaded file is missing or invalid; cleanup failed"
                        }
                        repository.updateDownloadStatus(
                            mediaId = track.song.mediaId,
                            status = DownloadStatus.FAILED,
                            downloadError = errorMessage
                        )
                    }
                }
            }
        }
    }

    private fun uniqueWorkName(mediaId: String) = "offline-track-$mediaId"
}
