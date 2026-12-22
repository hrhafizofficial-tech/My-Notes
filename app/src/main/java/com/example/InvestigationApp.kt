package com.example

import android.app.Application
import com.example.core.AppContainer
import com.example.worker.DriveSyncWorker
import com.example.worker.PeriodicBackupWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class InvestigationApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        appScope.launch {
            container.reminderScheduler.ensureChannels()
            container.preferences.ensureDeviceId()
            container.pinLockManager.initializeLockState()
            val prefs = container.preferences.stateFlow.first()
            DriveSyncWorker.schedulePeriodic(this@InvestigationApp, prefs.wifiPreferred)
            PeriodicBackupWorker.schedule(this@InvestigationApp, prefs.backupIntervalDays)
        }
    }
}
