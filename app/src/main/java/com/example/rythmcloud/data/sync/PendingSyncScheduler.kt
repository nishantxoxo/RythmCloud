package com.example.rythmcloud.data.sync

import androidx.lifecycle.LiveData
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.guava.await

@Singleton
class PendingSyncScheduler @Inject constructor(
    private val workManager: WorkManager
) {
    fun observe(userId: String): LiveData<List<WorkInfo>> =
        workManager.getWorkInfosForUniqueWorkLiveData(workName(userId))

    suspend fun enqueue(userId: String) {
        if (userId.isBlank()) return

        val workName = workName(userId)
        val existingWork = workManager.getWorkInfosForUniqueWork(workName).await()
        if (existingWork.any {
                it.state == WorkInfo.State.ENQUEUED ||
                    it.state == WorkInfo.State.BLOCKED
            }
        ) {
            return
        }

        val policy = if (existingWork.any { it.state == WorkInfo.State.RUNNING }) {
            ExistingWorkPolicy.APPEND_OR_REPLACE
        } else {
            ExistingWorkPolicy.KEEP
        }
        val request = OneTimeWorkRequestBuilder<PendingSyncWorker>()
            .setInputData(workDataOf(PendingSyncWorker.KEY_USER_ID to userId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(
                androidx.work.BackoffPolicy.EXPONENTIAL,
                30_000L,
                java.util.concurrent.TimeUnit.MILLISECONDS
            )
            .build()

        workManager.enqueueUniqueWork(workName, policy, request).result.await()
    }

    private fun workName(userId: String) = "offline-library-sync-$userId"
}
