package com.example.rythmcloud.data.download

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class OfflineTrackFileStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun storageUsageCountsAndClearsCompletedAndInterruptedFiles() {
        val store = OfflineTrackFileStore(context)
        val mediaId = "storage-test-${System.currentTimeMillis()}"
        store.ensureDirectory()
        val before = store.storageUsage().usedBytes

        try {
            store.finalFile(mediaId).writeBytes(ByteArray(128))
            store.partialFile(mediaId).writeBytes(ByteArray(32))

            assertEquals(before + 160L, store.storageUsage().usedBytes)

            store.deleteDownloadFiles(mediaId)

            assertFalse(store.finalFile(mediaId).exists())
            assertFalse(store.partialFile(mediaId).exists())
            assertEquals(before, store.storageUsage().usedBytes)
        } finally {
            store.deleteDownloadFiles(mediaId)
        }
    }
}
