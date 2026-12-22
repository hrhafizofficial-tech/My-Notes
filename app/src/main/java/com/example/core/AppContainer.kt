package com.example.core

import android.content.Context
import com.example.data.backup.BackupManager
import com.example.data.drive.DriveApiClient
import com.example.data.drive.DriveAuthManager
import com.example.data.drive.SyncEngine
import com.example.data.files.FileVaultManager
import com.example.data.files.NoteBundleManager
import com.example.data.local.AppDatabase
import com.example.data.preferences.AppPreferences
import com.example.data.transfer.WifiTransferManager
import com.example.notifications.TaskReminderScheduler
import com.example.security.CryptoManager
import com.example.security.PinLockManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val cryptoManager = CryptoManager()
    val preferences = AppPreferences(appContext, cryptoManager)
    val db = AppDatabase.getInstance(appContext)

    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .build()
    }

    val driveAuthManager by lazy { DriveAuthManager(appContext, preferences, okHttpClient) }
    val driveApiClient by lazy {
        DriveApiClient(
            context = appContext,
            preferences = preferences,
            okHttpClient = okHttpClient,
            tokenRefresher = { driveAuthManager.trySilentTokenRefresh() }
        )
    }
    val syncEngine by lazy { SyncEngine(db, preferences, driveApiClient, cryptoManager) }
    val backupManager by lazy { BackupManager(appContext, db, preferences, cryptoManager, driveApiClient) }
    val fileVaultManager by lazy { FileVaultManager(appContext, db, driveApiClient, cryptoManager) }
    val noteBundleManager by lazy { NoteBundleManager(appContext, db, fileVaultManager, cryptoManager) }
    val wifiTransferManager by lazy { WifiTransferManager(appContext, db, cryptoManager, backupManager) }
    val reminderScheduler by lazy { TaskReminderScheduler(appContext) }
    val pinLockManager = PinLockManager(preferences, cryptoManager)

    fun triggerBackgroundSyncIfConnected() {
        applicationScope.launch {
            val prefs = preferences.stateFlow.first()
            if (prefs.driveConsentGranted && driveApiClient.isNetworkAvailable()) {
                syncEngine.runFullSync(isUserInitiated = false)
            }
        }
    }
}
