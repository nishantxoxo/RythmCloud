package com.example.rythmcloud.data.download

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.example.rythmcloud.data.entities.Song
import com.example.rythmcloud.data.local.DownloadStatus
import com.example.rythmcloud.data.local.OfflineLibraryDatabase
import com.example.rythmcloud.data.local.OfflineLibraryRepository
import java.net.ServerSocket
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineTrackDownloadWorkerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun interruptedResponseRemovesPartialFileAndLeavesTrackRetryable() = runBlocking {
        val server = ServerSocket(0)
        val serverThread = Thread {
            server.use { listener ->
                listener.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (reader.readLine()?.isNotEmpty() == true) {
                        // Consume request headers before returning a deliberately short body.
                    }
                    socket.getOutputStream().apply {
                        write(
                            ("HTTP/1.1 200 OK\r\n" +
                                "Content-Type: audio/mpeg\r\n" +
                                "Content-Length: 128\r\n" +
                                "Connection: close\r\n\r\n").toByteArray()
                        )
                        write(ByteArray(24))
                        flush()
                    }
                }
            }
        }.apply { start() }
        val database = Room.inMemoryDatabaseBuilder(
            context,
            OfflineLibraryDatabase::class.java
        ).allowMainThreadQueries().build()
        val fileStore = OfflineTrackFileStore(context)
        val repository = OfflineLibraryRepository(database)
        val song = Song(
            mediaId = "interrupted-download-${System.currentTimeMillis()}",
            title = "Interrupted track",
            subtitle = "Test",
            songUri = "http://127.0.0.1:${server.localPort}/track.mp3",
            imageUri = "https://example.test/cover.jpg"
        )
        repository.cacheSongs(listOf(song))
        repository.updateDownloadStatus(song.mediaId, DownloadStatus.QUEUED)

        try {
            val factory = object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters
                ): ListenableWorker? {
                    if (workerClassName != OfflineTrackDownloadWorker::class.java.name) {
                        return null
                    }
                    return OfflineTrackDownloadWorker(
                        appContext,
                        workerParameters,
                        repository,
                        fileStore
                    )
                }
            }
            val worker = TestListenableWorkerBuilder
                .from(context, OfflineTrackDownloadWorker::class.java)
                .setInputData(
                    workDataOf(OfflineTrackDownloadWorker.KEY_MEDIA_ID to song.mediaId)
                )
                .setWorkerFactory(factory)
                .build()

            val result = worker.doWork()

            assertTrue(result::class == ListenableWorker.Result.retry()::class)
            assertEquals(
                DownloadStatus.QUEUED,
                repository.getOfflineTrack(song.mediaId)?.downloadStatus
            )
            assertFalse(fileStore.partialFile(song.mediaId).exists())
        } finally {
            server.close()
            serverThread.join(2_000L)
            database.close()
            fileStore.deleteDownloadFiles(song.mediaId)
        }
    }
}
