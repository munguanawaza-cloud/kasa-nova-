package com.example.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.core.CrashReporter
import com.example.data.local.KasaDatabase
import com.example.utils.ResilienceUtils
import java.util.concurrent.TimeUnit

class KasaSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = KasaDatabase.getInstance(applicationContext)
        val syncManager = FirebaseSyncManager(applicationContext, db)

        if (!syncManager.isCloudSignedIn()) {
            return Result.success(workDataOf("skipped_reason" to "unauthenticated"))
        }
        if (!syncManager.isOnline()) {
            return Result.retry()
        }

        val syncResult = runCatching {
            ResilienceUtils.withOperationTimeout(120_000L) {
                syncManager.syncPendingData()
            }
        }.getOrElse { error ->
            kotlin.Result.failure(error)
        }
        return syncResult.fold(
            onSuccess = { report ->
                Result.success(
                    workDataOf(
                        "total_synced" to report.totalSynced,
                        "synced_at" to report.syncedAtMillis
                    )
                )
            },
            onFailure = { error ->
                CrashReporter.logBreadcrumb("KasaSyncWorker", "Attempt $runAttemptCount failed: ${error.message}")
                if (runAttemptCount < MAX_SYNC_RETRIES) {
                    Result.retry()
                } else {
                    Result.failure(workDataOf("error" to (error.message ?: "sync_failed")))
                }
            }
        )
    }

    companion object {
        private const val MAX_SYNC_RETRIES = 5
    }
}

object KasaSyncScheduler {
    const val UNIQUE_IMMEDIATE_SYNC = "kasa_cloud_sync_once"
    const val UNIQUE_PERIODIC_SYNC = "kasa_cloud_sync_periodic"

    private val connectedConstraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun buildOneTimeRequest() = OneTimeWorkRequestBuilder<KasaSyncWorker>()
        .setConstraints(connectedConstraints)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
        .build()

    fun buildPeriodicRequest() = PeriodicWorkRequestBuilder<KasaSyncWorker>(15, TimeUnit.MINUTES)
        .setConstraints(connectedConstraints)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
        .build()

    fun enqueueImmediateSync(context: Context) {
        runCatching {
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_IMMEDIATE_SYNC,
                ExistingWorkPolicy.KEEP,
                buildOneTimeRequest()
            )
        }
    }

    fun ensurePeriodicSync(context: Context) {
        runCatching {
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_SYNC,
                ExistingPeriodicWorkPolicy.KEEP,
                buildPeriodicRequest()
            )
        }
    }

    fun cancelAllSyncWork(context: Context) {
        runCatching {
            val wm = WorkManager.getInstance(context.applicationContext)
            wm.cancelUniqueWork(UNIQUE_IMMEDIATE_SYNC)
            wm.cancelUniqueWork(UNIQUE_PERIODIC_SYNC)
        }
    }
}
