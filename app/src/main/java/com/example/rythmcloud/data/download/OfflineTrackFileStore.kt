package com.example.rythmcloud.data.download

import android.content.Context
import android.os.StatFs
import com.example.rythmcloud.data.local.OfflineTrack
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Singleton
class OfflineTrackFileStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val directory = File(context.filesDir, "offline_tracks")
    private val locks = ConcurrentHashMap<String, Mutex>()

    suspend fun <T> withTrackLock(mediaId: String, action: suspend () -> T): T {
        val lock = locks.computeIfAbsent(mediaId) { Mutex() }
        return lock.withLock { action() }
    }

    fun finalFile(mediaId: String): File =
        File(directory, "${mediaId.toSafeFileKey()}.audio")

    fun partialFile(mediaId: String): File =
        File(directory, "${mediaId.toSafeFileKey()}.part")

    fun isValidLocalFile(track: OfflineTrack): Boolean {
        val path = track.localAudioPath ?: return false
        val file = File(path)
        val canonicalDirectory = directory.canonicalFile
        val canonicalFile = file.canonicalFile
        return canonicalFile.path.startsWith(canonicalDirectory.path + File.separator) &&
            canonicalFile.isFile &&
            canonicalFile.length() > 0L
    }

    fun ensureDirectory(): File {
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Unable to create the offline music directory")
        }
        if (!directory.isDirectory) {
            throw IOException("Offline music path is not a directory")
        }
        return directory
    }

    fun deletePartial(mediaId: String) {
        deleteIfPresent(partialFile(mediaId))
    }

    fun deleteDownloadFiles(mediaId: String) {
        deleteIfPresent(partialFile(mediaId))
        deleteIfPresent(finalFile(mediaId))
    }

    fun deleteAllDownloadFiles() {
        if (!directory.exists()) return
        val files = directory.listFiles()
            ?: throw IOException("Unable to inspect offline music storage")
        files.filter {
            it.isFile && (it.name.endsWith(".audio") || it.name.endsWith(".part"))
        }.forEach(::deleteIfPresent)
    }

    fun storageUsage(): DownloadStorageUsage {
        val downloadDirectory = ensureDirectory()
        val files = downloadDirectory.listFiles()
            ?: throw IOException("Unable to inspect offline music storage")
        val usedBytes = files.asSequence()
            .filter {
                it.isFile && (it.name.endsWith(".audio") || it.name.endsWith(".part"))
            }
            .sumOf { it.length() }
        return DownloadStorageUsage(
            usedBytes = usedBytes,
            availableBytes = StatFs(downloadDirectory.path).availableBytes
        )
    }

    private fun deleteIfPresent(file: File) {
        if (file.exists() && !file.delete()) {
            throw IOException("Unable to delete an incomplete offline track")
        }
    }

    private fun String.toSafeFileKey(): String =
        MessageDigest.getInstance("SHA-256")
            .digest(toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
}

data class DownloadStorageUsage(
    val usedBytes: Long,
    val availableBytes: Long
)
