package com.example.rythmcloud.data.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.rythmcloud.R
import com.example.rythmcloud.data.local.DownloadStatus
import com.example.rythmcloud.data.local.OfflineLibraryRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import timber.log.Timber

@HiltWorker
class OfflineTrackDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val repository: OfflineLibraryRepository,
    private val fileStore: OfflineTrackFileStore
) : CoroutineWorker(appContext, params) {
    @Volatile
    private var activeConnection: HttpURLConnection? = null

    @OptIn(InternalCoroutinesApi::class)
    override suspend fun doWork(): Result {
        val mediaId = inputData.getString(KEY_MEDIA_ID)
            ?.takeIf { it.isNotBlank() }
            ?: return Result.failure(workDataOf(KEY_ERROR to "Missing track id"))

        val cancellationHandle = currentCoroutineContext()[Job]?.invokeOnCompletion(
            onCancelling = true,
            invokeImmediately = true
        ) { cause ->
            if (cause != null) activeConnection?.disconnect()
        }
        return try {
            try {
                fileStore.withTrackLock(mediaId) { downloadTrack(mediaId) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: InvalidDownloadException) {
                markFailed(mediaId, error.message ?: "Invalid download")
            } catch (error: IOException) {
                if (isStopped) {
                    try {
                        fileStore.deletePartial(mediaId)
                    } catch (cleanupError: IOException) {
                        Timber.e(cleanupError, "Unable to clean stopped download for $mediaId")
                        return markFailed(mediaId, "Incomplete download cleanup failed")
                    }
                    repository.updateDownloadStatus(mediaId, DownloadStatus.NOT_DOWNLOADED)
                    return Result.failure()
                }
                try {
                    fileStore.deletePartial(mediaId)
                } catch (cleanupError: IOException) {
                    Timber.e(cleanupError, "Unable to clean interrupted download for $mediaId")
                    return markFailed(mediaId, "Incomplete download cleanup failed")
                }
                repository.updateDownloadStatus(
                    mediaId = mediaId,
                    status = DownloadStatus.QUEUED,
                    downloadProgress = -1
                )
                Result.retry()
            } catch (error: Exception) {
                Timber.e(error, "Unexpected offline download failure for $mediaId")
                markFailed(
                    mediaId,
                    error.message ?: "Download failed unexpectedly"
                )
            }
        } finally {
            cancellationHandle?.dispose()
        }
    }

    private suspend fun markFailed(mediaId: String, message: String): Result {
        var visibleMessage = message
        try {
            fileStore.deletePartial(mediaId)
        } catch (cleanupError: IOException) {
            Timber.e(cleanupError, "Unable to clean partial download for $mediaId")
            visibleMessage = "$message. Incomplete file cleanup failed."
        }
        repository.updateDownloadStatus(
            mediaId = mediaId,
            status = DownloadStatus.FAILED,
            downloadError = visibleMessage
        )
        return Result.failure(workDataOf(KEY_ERROR to visibleMessage))
    }

    private suspend fun downloadTrack(mediaId: String): Result = withContext(Dispatchers.IO) {
        val track = repository.getOfflineTrack(mediaId)
            ?: return@withContext Result.failure(workDataOf(KEY_ERROR to "Track is not cached"))

        if (track.downloadStatus == DownloadStatus.AVAILABLE &&
            fileStore.isValidLocalFile(track)
        ) {
            return@withContext Result.success()
        }
        val completedFile = fileStore.finalFile(mediaId)
        val completedTrack = track.copy(localAudioPath = completedFile.absolutePath)
        if (fileStore.isValidLocalFile(completedTrack)) {
            repository.updateDownloadStatus(
                mediaId = mediaId,
                status = DownloadStatus.AVAILABLE,
                localAudioPath = completedFile.absolutePath,
                downloadProgress = 100
            )
            return@withContext Result.success()
        }

        setForeground(createForegroundInfo(track.song.title, mediaId))
        repository.updateDownloadStatus(
            mediaId = mediaId,
            status = DownloadStatus.DOWNLOADING,
            downloadProgress = -1
        )
        val destination = fileStore.ensureDirectory()
        val partialFile = fileStore.partialFile(mediaId)
        val finalFile = fileStore.finalFile(mediaId)
        fileStore.deletePartial(mediaId)
        if (finalFile.exists() && !finalFile.delete()) {
            throw IOException("Unable to replace an existing offline track")
        }

        val source = parseDownloadUrl(track.song.songUri)
        var connection: HttpURLConnection? = null
        try {
            connection = URL(source.toString()).openConnection() as? HttpURLConnection
                ?: throw InvalidDownloadException("Unsupported track URL")
            activeConnection = connection
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.connect()

            val responseCode = connection.responseCode
            if (responseCode in 400..499) {
                throw InvalidDownloadException("Track download was rejected ($responseCode)")
            }
            if (responseCode !in 200..299) {
                throw IOException("Track server returned HTTP $responseCode")
            }
            parseDownloadUrl(connection.url.toURI().toString())

            val contentType = connection.contentType
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase()
            if (
                contentType != null &&
                !contentType.startsWith("audio/") &&
                contentType != "application/octet-stream" &&
                contentType != "application/ogg"
            ) {
                throw InvalidDownloadException("The URL did not return an audio file")
            }

            val contentLength = connection.contentLengthLong
            if (contentLength > MAX_TRACK_BYTES) {
                throw InvalidDownloadException("Track exceeds the 512 MB download limit")
            }
            ensureAvailableStorage(destination, contentLength.coerceAtLeast(0L))

            var downloadedBytes = 0L
            var lastProgressUpdateAt = 0L
            connection.inputStream.use { input ->
                FileOutputStream(partialFile).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        if (isStopped) throw CancellationException("Download cancelled")
                        val read = input.read(buffer)
                        if (read < 0) break
                        downloadedBytes += read
                        if (downloadedBytes > MAX_TRACK_BYTES) {
                            throw InvalidDownloadException(
                                "Track exceeds the 512 MB download limit"
                            )
                        }
                        ensureAvailableStorage(destination, read.toLong())
                        output.write(buffer, 0, read)

                        val now = System.currentTimeMillis()
                        if (now - lastProgressUpdateAt >= PROGRESS_UPDATE_INTERVAL_MS) {
                            val progress = if (contentLength > 0L) {
                                ((downloadedBytes * 100L) / contentLength)
                                    .toInt()
                                    .coerceIn(0, 99)
                            } else {
                                -1
                            }
                            repository.updateDownloadProgress(mediaId, progress)
                            setProgress(workDataOf(KEY_PROGRESS to progress))
                            lastProgressUpdateAt = now
                        }
                    }
                    output.fd.sync()
                }
            }
            if (downloadedBytes == 0L) {
                throw InvalidDownloadException("Downloaded track is empty")
            }
            if (contentLength >= 0L && downloadedBytes != contentLength) {
                throw IOException("Track download ended before completion")
            }
            if (!partialFile.renameTo(finalFile)) {
                throw IOException("Unable to finalize the downloaded track")
            }
            repository.updateDownloadStatus(
                mediaId = mediaId,
                status = DownloadStatus.AVAILABLE,
                localAudioPath = finalFile.absolutePath,
                downloadProgress = 100
            )
            setProgress(workDataOf(KEY_PROGRESS to 100))
            Result.success()
        } finally {
            connection?.disconnect()
            activeConnection = null
        }
    }

    private fun createForegroundInfo(title: String, mediaId: String): ForegroundInfo {
        val notificationManager = applicationContext.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager.createNotificationChannel(
                NotificationChannel(
                    DOWNLOAD_CHANNEL_ID,
                    applicationContext.getString(R.string.download_notification_channel),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(applicationContext.getString(R.string.downloading_track))
            .setContentText(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                mediaIdNotificationId(mediaId),
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(mediaIdNotificationId(mediaId), notification)
        }
    }

    private fun mediaIdNotificationId(mediaId: String): Int =
        mediaId.hashCode().and(Int.MAX_VALUE).coerceAtLeast(1)

    private fun parseDownloadUrl(value: String): URI {
        val uri = try {
            URI(value)
        } catch (error: Exception) {
            throw InvalidDownloadException("Track URL is invalid")
        }
        if (
            (uri.scheme != "http" && uri.scheme != "https") ||
            uri.host.isNullOrBlank() ||
            uri.userInfo != null
        ) {
            throw InvalidDownloadException("Track URL must use HTTP or HTTPS")
        }
        return uri
    }

    private fun ensureAvailableStorage(directory: java.io.File, incomingBytes: Long) {
        val availableBytes = StatFs(directory.path).availableBytes
        if (
            availableBytes < incomingBytes.coerceAtLeast(0L) + MIN_FREE_SPACE_BYTES
        ) {
            throw InvalidDownloadException("Not enough free storage for this track")
        }
    }

    private class InvalidDownloadException(message: String) : IOException(message)

    companion object {
        const val KEY_MEDIA_ID = "media_id"
        const val KEY_ERROR = "error"
        const val KEY_PROGRESS = "progress"
        const val DOWNLOAD_CHANNEL_ID = "offline_track_downloads"
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val PROGRESS_UPDATE_INTERVAL_MS = 500L
        private const val BUFFER_SIZE = 64 * 1024
        private const val MAX_TRACK_BYTES = 512L * 1024L * 1024L
        private const val MIN_FREE_SPACE_BYTES = 32L * 1024L * 1024L
    }
}
