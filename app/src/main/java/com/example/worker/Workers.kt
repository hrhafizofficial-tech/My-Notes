package com.example.worker

import android.content.Context
import androidx.work.*
import com.example.InvestigationApp
import com.example.data.drive.SyncStatus
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

class DriveSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? InvestigationApp ?: return Result.failure()
        return when (app.container.syncEngine.runFullSync(isUserInitiated = false)) {
            is SyncStatus.Synced -> Result.success()
            is SyncStatus.PendingOffline, is SyncStatus.Failed -> Result.retry()
            is SyncStatus.AuthNeeded, is SyncStatus.QuotaPaused, SyncStatus.Idle, SyncStatus.Syncing -> Result.success()
        }
    }

    companion object {
        private const val UNIQUE_PERIODIC_NAME = "investigation_pro_periodic_drive_sync"
        private const val UNIQUE_IMMEDIATE_NAME = "investigation_pro_immediate_drive_sync"

        fun schedulePeriodic(context: Context, wifiPreferred: Boolean) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiPreferred) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

            val request = PeriodicWorkRequestBuilder<DriveSyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        fun enqueueImmediate(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<DriveSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 20, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_IMMEDIATE_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}

class PeriodicBackupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? InvestigationApp ?: return Result.failure()
        val prefs = app.container.preferences.stateFlow.first()
        if (prefs.backupIntervalDays <= 0 || !prefs.hasRecoveryPassphrase) {
            return Result.success()
        }
        val elapsedMs = System.currentTimeMillis() - prefs.lastBackupAt
        val intervalMs = prefs.backupIntervalDays * 24L * 60L * 60L * 1000L
        if (prefs.lastBackupAt > 0L && elapsedMs < intervalMs) {
            return Result.success()
        }
        val res = app.container.backupManager.createEncryptedBackup(uploadToDrive = true)
        return if (res.isSuccess) Result.success() else Result.retry()
    }

    companion object {
        private const val UNIQUE_BACKUP_NAME = "investigation_pro_periodic_backup"

        fun schedule(context: Context, intervalDays: Int) {
            if (intervalDays <= 0) {
                WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_BACKUP_NAME)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<PeriodicBackupWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_BACKUP_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }
}
