package com.example.data.drive

import androidx.room.withTransaction
import com.example.data.local.AppDatabase
import com.example.data.local.entity.*
import com.example.data.preferences.*
import com.example.security.CryptoManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

sealed class SyncStatus {
    data object Idle : SyncStatus()
    data object Syncing : SyncStatus()
    data class Synced(val timestamp: Long) : SyncStatus()
    data class PendingOffline(val pendingCount: Int) : SyncStatus()
    data class AuthNeeded(val message: String) : SyncStatus()
    data class QuotaPaused(val message: String) : SyncStatus()
    data class Failed(val message: String) : SyncStatus()
}

class SyncEngine(
    private val db: AppDatabase,
    private val preferences: AppPreferences,
    private val driveApi: DriveApiClient,
    private val cryptoManager: CryptoManager
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _status = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    companion object {
        private const val MANIFEST_NAME = "drive_manifest.json"
        private const val SHARED_DATA_NAME = "shared_data.json"
        private const val THIRTY_DAYS_MS = 30L * 24L * 60L * 60L * 1000L
    }

    suspend fun runFullSync(isUserInitiated: Boolean = false): SyncStatus {
        val prefs = preferences.stateFlow.first()
        val pendingItems = db.syncQueueDao().getPendingItems()

        if (!prefs.driveConsentGranted) {
            val status = SyncStatus.AuthNeeded("Google Drive authorization required")
            _status.value = status
            return status
        }

        if (!driveApi.isNetworkAvailable()) {
            val status = SyncStatus.PendingOffline(pendingItems.size)
            _status.value = status
            return status
        }

        val onWifi = driveApi.isOnWifi()
        if (!onWifi && !prefs.syncTextOnMobileData && !isUserInitiated) {
            val status = SyncStatus.PendingOffline(pendingItems.size)
            _status.value = status
            return status
        }

        _status.value = SyncStatus.Syncing
        val deviceId = preferences.ensureDeviceId()

        try {
            // 1. Prune expired 30-day Recycle Bin & Error Logs locally
            purgeExpiredRecords()

            // 2. Ensure Drive folder hierarchy exists (no duplicate folders)
            val folders = when (val res = driveApi.ensureFolderHierarchy()) {
                is DriveResult.Success -> res.data
                is DriveResult.Error -> return handleDriveError(res, pendingItems.size)
            }

            // 3. Fetch storage quota
            when (val quotaRes = driveApi.fetchStorageQuota()) {
                is DriveResult.Success -> {
                    preferences.updateSyncTelemetry(null, System.currentTimeMillis(), quotaRes.data.usageBytes, quotaRes.data.limitBytes)
                    if (quotaRes.data.usageBytes >= quotaRes.data.limitBytes) {
                        val s = SyncStatus.QuotaPaused("Google Drive free storage quota full. Local work remains safe.")
                        _status.value = s
                        return s
                    }
                }
                is DriveResult.Error -> {
                    if (quotaRes is DriveResult.Error.AuthRequired || quotaRes is DriveResult.Error.QuotaExceeded) {
                        return handleDriveError(quotaRes, pendingItems.size)
                    }
                }
            }

            // 4. Delta Changes API token check
            var pageToken = prefs.lastChangesPageToken
            if (pageToken != null) {
                when (val chRes = driveApi.listChanges(pageToken)) {
                    is DriveResult.Success -> {
                        pageToken = chRes.data.newStartPageToken ?: chRes.data.nextPageToken ?: pageToken
                    }
                    is DriveResult.Error.ApiError -> {
                        if (chRes.code == 410) {
                            pageToken = (driveApi.getStartPageToken() as? DriveResult.Success)?.data
                        }
                    }
                    is DriveResult.Error -> {
                        if (chRes is DriveResult.Error.AuthRequired || chRes is DriveResult.Error.QuotaExceeded) {
                            return handleDriveError(chRes, pendingItems.size)
                        }
                    }
                }
            } else {
                pageToken = (driveApi.getStartPageToken() as? DriveResult.Success)?.data
            }

            // 5. Load remote manifest & shared data
            val manifestSummary = when (val r = driveApi.findFileByName(MANIFEST_NAME, folders.manifestsId)) {
                is DriveResult.Success -> r.data
                is DriveResult.Error -> return handleDriveError(r, pendingItems.size)
            }
            var manifest = if (manifestSummary != null) {
                when (val dl = driveApi.downloadTextFile(manifestSummary.id)) {
                    is DriveResult.Success -> runCatching { json.decodeFromString<DriveManifest>(dl.data) }.getOrNull()
                    is DriveResult.Error -> return handleDriveError(dl, pendingItems.size)
                }
            } else null

            val sharedSummary = when (val r = driveApi.findFileByName(SHARED_DATA_NAME, folders.sharedDataId)) {
                is DriveResult.Success -> r.data
                is DriveResult.Error -> return handleDriveError(r, pendingItems.size)
            }
            val remoteSnapshot = if (sharedSummary != null) {
                when (val dl = driveApi.downloadTextFile(sharedSummary.id)) {
                    is DriveResult.Success -> runCatching { json.decodeFromString<SharedDataSnapshot>(dl.data) }.getOrNull()
                    is DriveResult.Error -> return handleDriveError(dl, pendingItems.size)
                }
            } else null

            // 6. Upload/rename/delete pending local files respecting mobile data preference
            val allowFileTransfer = onWifi || prefs.uploadFilesOnMobileData
            val updatedManifestEntries = (manifest?.fileEntries ?: emptyMap()).toMutableMap()

            for (item in pendingItems) {
                if (item.entityType == "FILE") {
                    val fileEntity = db.vaultFileDao().getById(item.entityId)
                    if (fileEntity == null) {
                        db.syncQueueDao().deleteById(item.id)
                        continue
                    }
                    when (item.operation) {
                        "UPLOAD_FILE" -> {
                            if (!allowFileTransfer) continue
                            if (fileEntity.sizeBytes > prefs.largeFileThresholdBytes && !isUserInitiated) {
                                // Large files require confirmation / user-triggered upload
                                continue
                            }
                            val localFile = fileEntity.localPath?.let { File(it) }
                            if (localFile != null && localFile.exists()) {
                                val uploadRes = driveApi.resumableUploadFile(
                                    localFile = localFile,
                                    storageName = fileEntity.storageName,
                                    mimeType = fileEntity.mimeType,
                                    parentId = folders.filesId,
                                    existingFileId = fileEntity.driveFileId
                                )
                                when (uploadRes) {
                                    is DriveResult.Success -> {
                                        val synced = fileEntity.copy(
                                            driveFileId = uploadRes.data.id,
                                            driveParentId = folders.filesId,
                                            uploadStatus = FileUploadStatus.SYNCED.name
                                        )
                                        db.vaultFileDao().upsert(synced)
                                        updatedManifestEntries[synced.id] = ManifestFileEntry(
                                            localId = synced.id,
                                            driveFileId = uploadRes.data.id,
                                            driveParentId = folders.filesId,
                                            storageName = synced.storageName,
                                            displayName = synced.displayName,
                                            parentType = synced.parentType,
                                            parentId = synced.parentId,
                                            version = synced.version,
                                            sha256Hash = synced.sha256Hash,
                                            deletedAt = synced.deletedAt,
                                            updatedAt = synced.updatedAt
                                        )
                                        db.syncQueueDao().deleteById(item.id)
                                    }
                                    is DriveResult.Error -> {
                                        db.vaultFileDao().upsert(fileEntity.copy(uploadStatus = FileUploadStatus.FAILED.name))
                                        db.syncQueueDao().enqueue(
                                            item.copy(
                                                retryCount = item.retryCount + 1,
                                                lastError = uploadRes.toString(),
                                                status = "FAILED",
                                                updatedAt = System.currentTimeMillis()
                                            )
                                        )
                                        if (uploadRes is DriveResult.Error.AuthRequired || uploadRes is DriveResult.Error.QuotaExceeded) {
                                            return handleDriveError(uploadRes, pendingItems.size)
                                        }
                                    }
                                }
                            }
                        }
                        "RENAME_FILE" -> {
                            val dId = fileEntity.driveFileId
                            if (dId != null) {
                                when (val r = driveApi.renameDriveFile(dId, fileEntity.storageName)) {
                                    is DriveResult.Success -> db.syncQueueDao().deleteById(item.id)
                                    is DriveResult.Error -> {
                                        if (r is DriveResult.Error.AuthRequired || r is DriveResult.Error.QuotaExceeded) {
                                            return handleDriveError(r, pendingItems.size)
                                        }
                                    }
                                }
                            } else {
                                db.syncQueueDao().deleteById(item.id)
                            }
                        }
                        "DELETE_CLOUD_FILE" -> {
                            val dId = fileEntity.driveFileId
                            if (dId != null) {
                                when (val r = driveApi.deleteDriveFile(dId)) {
                                    is DriveResult.Success -> {
                                        updatedManifestEntries.remove(fileEntity.id)
                                        db.vaultFileDao().upsert(fileEntity.copy(driveFileId = null, updatedAt = System.currentTimeMillis()))
                                        db.syncQueueDao().deleteById(item.id)
                                    }
                                    is DriveResult.Error -> {
                                        if (r is DriveResult.Error.AuthRequired || r is DriveResult.Error.QuotaExceeded) {
                                            return handleDriveError(r, pendingItems.size)
                                        }
                                    }
                                }
                            } else {
                                db.syncQueueDao().deleteById(item.id)
                            }
                        }
                    }
                } else {
                    // Structured records are reconciled in SharedDataSnapshot below
                    db.syncQueueDao().deleteById(item.id)
                }
            }

            // 7. Reconcile local Room records with remote SharedDataSnapshot (conflict-aware!)
            if (remoteSnapshot != null) {
                reconcileRemoteSnapshot(remoteSnapshot, folders.filesId)
            }

            // 8. Check for Drive-uploaded files present in manifest that aren't in local Room yet
            for ((_, entry) in updatedManifestEntries) {
                if (db.vaultFileDao().getById(entry.localId) == null && entry.deletedAt == null) {
                    val ext = entry.displayName.substringAfterLast('.', "")
                    db.vaultFileDao().upsert(
                        VaultFileEntity(
                            id = entry.localId,
                            parentType = entry.parentType,
                            parentId = entry.parentId,
                            parentNumber = 0,
                            parentName = "",
                            userBaseName = entry.displayName.substringBeforeLast('.'),
                            serialNumber = 1,
                            originalFilename = entry.displayName,
                            displayName = entry.displayName,
                            storageName = entry.storageName,
                            extension = ext,
                            mimeType = "*/*",
                            sizeBytes = 0L,
                            localPath = null,
                            driveFileId = entry.driveFileId,
                            driveParentId = entry.driveParentId,
                            storageStatus = FileStorageStatus.CLOUD_ONLY.name,
                            uploadStatus = FileUploadStatus.SYNCED.name,
                            createdAt = entry.updatedAt,
                            updatedAt = entry.updatedAt,
                            deletedAt = entry.deletedAt,
                            version = entry.version,
                            sha256Hash = entry.sha256Hash
                        )
                    )
                }
            }

            // 9. Build new local snapshot & upload if changed
            val now = System.currentTimeMillis()
            val allCats = db.categoryDao().getAllIncludingDeletedSync().map { it.copy(syncState = SyncState.SYNCED.name) }
            val allTasks = db.taskDao().getAllIncludingDeletedSync().map { it.copy(syncState = SyncState.SYNCED.name) }
            val allNotes = db.noteDao().getAllIncludingDeletedSync().map { it.copy(syncState = SyncState.SYNCED.name) }
            val allFiles = db.vaultFileDao().getAllIncludingDeletedSync()
            val allHistory = db.versionHistoryDao().getAllSync()
            val latestPrefs = preferences.stateFlow.first()
            val settingsUpdated = preferences.getSettingsUpdatedAt()

            val mergedSettings = SharedSettingsPayload(
                themePreset = latestPrefs.themePreset.name,
                customColorHex = latestPrefs.customColorHex,
                appearanceMode = latestPrefs.appearanceMode.name,
                iconStyle = latestPrefs.iconStyle.name,
                language = latestPrefs.language.name,
                updatedAt = settingsUpdated
            )

            allFiles.filter { it.driveFileId != null }.forEach { f ->
                updatedManifestEntries[f.id] = ManifestFileEntry(
                    localId = f.id,
                    driveFileId = f.driveFileId!!,
                    driveParentId = f.driveParentId ?: folders.filesId,
                    storageName = f.storageName,
                    displayName = f.displayName,
                    parentType = f.parentType,
                    parentId = f.parentId,
                    version = f.version,
                    sha256Hash = f.sha256Hash,
                    deletedAt = f.deletedAt,
                    updatedAt = f.updatedAt
                )
            }

            val nextRevision = (remoteSnapshot?.revision ?: 0L) + 1L
            val outgoingSnapshot = SharedDataSnapshot(
                schemaVersion = 1,
                revision = nextRevision,
                deviceId = deviceId,
                updatedAt = now,
                categories = allCats,
                tasks = allTasks,
                notes = allNotes,
                files = allFiles.map { it.copy(localPath = null) }, // Never leak device-specific local paths to cloud
                versionHistory = allHistory,
                settings = mergedSettings
            )
            val snapshotJson = json.encodeToString(outgoingSnapshot)
            val snapshotChecksum = cryptoManager.sha256Hex(snapshotJson.toByteArray(Charsets.UTF_8))

            val uploadedShared = when (
                val r = driveApi.uploadJsonFile(SHARED_DATA_NAME, folders.sharedDataId, snapshotJson, sharedSummary?.id)
            ) {
                is DriveResult.Success -> r.data
                is DriveResult.Error -> return handleDriveError(r, pendingItems.size)
            }

            val nextManifest = DriveManifest(
                schemaVersion = 1,
                manifestRevision = (manifest?.manifestRevision ?: 0L) + 1L,
                updatedAt = now,
                updatedByDeviceId = deviceId,
                sharedDataFileId = uploadedShared.id,
                sharedDataChecksum = snapshotChecksum,
                commitState = "COMMITTED",
                fileEntries = updatedManifestEntries
            )
            val manifestJson = json.encodeToString(nextManifest)
            when (val r = driveApi.uploadJsonFile(MANIFEST_NAME, folders.manifestsId, manifestJson, manifestSummary?.id)) {
                is DriveResult.Success -> Unit
                is DriveResult.Error -> return handleDriveError(r, pendingItems.size)
            }

            // Mark local items synced
            db.withTransaction {
                db.categoryDao().upsertAll(allCats)
                db.taskDao().upsertAll(allTasks)
                db.noteDao().upsertAll(allNotes)
            }

            preferences.updateSyncTelemetry(pageToken, now, null, null)
            val remainingQueue = db.syncQueueDao().getPendingItems().size
            val finalStatus = if (remainingQueue > 0) {
                SyncStatus.PendingOffline(remainingQueue)
            } else {
                SyncStatus.Synced(now)
            }
            _status.value = finalStatus
            return finalStatus
        } catch (e: Exception) {
            logSafeError("SYNC", "Sync failed", e.javaClass.simpleName)
            val status = SyncStatus.Failed(e.localizedMessage ?: "Sync failed")
            _status.value = status
            return status
        }
    }

    private suspend fun reconcileRemoteSnapshot(remote: SharedDataSnapshot, driveFilesFolderId: String) {
        // Categories
        for (rCat in remote.categories) {
            val local = db.categoryDao().getById(rCat.id)
            if (local == null) {
                db.categoryDao().upsert(rCat.copy(syncState = SyncState.SYNCED.name))
            } else if (local.syncState == SyncState.PENDING.name && local.checksum != rCat.checksum && rCat.updatedAt > local.updatedAt) {
                if (local.deletedAt != null && rCat.deletedAt != null) {
                    db.categoryDao().upsert(rCat.copy(syncState = SyncState.SYNCED.name))
                } else {
                    db.conflictDao().upsert(
                        ConflictEntity(
                            id = UUID.randomUUID().toString(),
                            entityType = "CATEGORY",
                            entityId = local.id,
                            title = local.name,
                            localJson = json.encodeToString(local),
                            remoteJson = json.encodeToString(rCat),
                            localUpdatedAt = local.updatedAt,
                            remoteUpdatedAt = rCat.updatedAt,
                            createdAt = System.currentTimeMillis()
                        )
                    )
                }
            } else if (
                (rCat.updatedAt > local.updatedAt || (rCat.updatedAt == local.updatedAt && rCat.deletedAt != null && local.deletedAt == null)) &&
                local.syncState != SyncState.PENDING.name
            ) {
                db.categoryDao().upsert(rCat.copy(syncState = SyncState.SYNCED.name))
            }
        }

        // Tasks
        for (rTask in remote.tasks) {
            val local = db.taskDao().getById(rTask.id)
            if (local == null) {
                db.taskDao().upsert(rTask.copy(syncState = SyncState.SYNCED.name))
            } else if (local.syncState == SyncState.PENDING.name && local.checksum != rTask.checksum && rTask.updatedAt > local.updatedAt) {
                if (local.deletedAt != null && rTask.deletedAt != null) {
                    db.taskDao().upsert(rTask.copy(syncState = SyncState.SYNCED.name))
                } else {
                    db.conflictDao().upsert(
                        ConflictEntity(
                            id = UUID.randomUUID().toString(),
                            entityType = "TASK",
                            entityId = local.id,
                            title = local.title,
                            localJson = json.encodeToString(local),
                            remoteJson = json.encodeToString(rTask),
                            localUpdatedAt = local.updatedAt,
                            remoteUpdatedAt = rTask.updatedAt,
                            createdAt = System.currentTimeMillis()
                        )
                    )
                }
            } else if (
                (rTask.updatedAt > local.updatedAt || (rTask.updatedAt == local.updatedAt && rTask.deletedAt != null && local.deletedAt == null)) &&
                local.syncState != SyncState.PENDING.name
            ) {
                db.taskDao().upsert(rTask.copy(syncState = SyncState.SYNCED.name))
            }
        }

        // Notes
        for (rNote in remote.notes) {
            val local = db.noteDao().getById(rNote.id)
            if (local == null) {
                db.noteDao().upsert(rNote.copy(syncState = SyncState.SYNCED.name))
            } else if (local.syncState == SyncState.PENDING.name && local.checksum != rNote.checksum && rNote.updatedAt > local.updatedAt) {
                if (local.deletedAt != null && rNote.deletedAt != null) {
                    db.noteDao().upsert(rNote.copy(syncState = SyncState.SYNCED.name))
                } else {
                    db.conflictDao().upsert(
                        ConflictEntity(
                            id = UUID.randomUUID().toString(),
                            entityType = "NOTE",
                            entityId = local.id,
                            title = local.title.ifBlank { "Untitled Note" },
                            localJson = json.encodeToString(local),
                            remoteJson = json.encodeToString(rNote),
                            localUpdatedAt = local.updatedAt,
                            remoteUpdatedAt = rNote.updatedAt,
                            createdAt = System.currentTimeMillis()
                        )
                    )
                }
            } else if (
                (rNote.updatedAt > local.updatedAt || (rNote.updatedAt == local.updatedAt && rNote.deletedAt != null && local.deletedAt == null)) &&
                local.syncState != SyncState.PENDING.name
            ) {
                db.noteDao().upsert(rNote.copy(syncState = SyncState.SYNCED.name))
            }
        }

        // Files metadata
        for (rFile in remote.files) {
            val local = db.vaultFileDao().getById(rFile.id)
            if (local == null) {
                db.vaultFileDao().upsert(
                    rFile.copy(
                        localPath = null,
                        driveParentId = rFile.driveParentId ?: driveFilesFolderId,
                        storageStatus = FileStorageStatus.CLOUD_ONLY.name,
                        uploadStatus = if (rFile.driveFileId != null) FileUploadStatus.SYNCED.name else FileUploadStatus.PENDING.name
                    )
                )
            } else if (
                rFile.updatedAt > local.updatedAt ||
                (rFile.updatedAt == local.updatedAt && rFile.deletedAt != null && local.deletedAt == null)
            ) {
                db.vaultFileDao().upsert(
                    rFile.copy(
                        localPath = local.localPath,
                        storageStatus = if (local.localPath != null && File(local.localPath).exists()) local.storageStatus else FileStorageStatus.CLOUD_ONLY.name
                    )
                )
            }
        }

        // Version History
        if (remote.versionHistory.isNotEmpty()) {
            db.versionHistoryDao().insertAll(remote.versionHistory)
        }

        // Theme & Language sync (only apply remote if newer than local settings edit)
        val remoteSettings = remote.settings
        val localSettingsUpdatedAt = preferences.getSettingsUpdatedAt()
        if (remoteSettings != null && remoteSettings.updatedAt > localSettingsUpdatedAt) {
            val preset = runCatching { ThemePreset.valueOf(remoteSettings.themePreset) }.getOrDefault(ThemePreset.OCEAN_BLUE)
            val mode = runCatching { AppearanceMode.valueOf(remoteSettings.appearanceMode) }.getOrDefault(AppearanceMode.SYSTEM)
            val iconStyle = runCatching { CategoryIconStyle.valueOf(remoteSettings.iconStyle) }.getOrDefault(CategoryIconStyle.FILLED)
            val lang = runCatching { AppLanguage.valueOf(remoteSettings.language) }.getOrDefault(AppLanguage.BN)
            preferences.updateTheme(preset, remoteSettings.customColorHex, mode)
            preferences.updateIconStyle(iconStyle)
            preferences.updateLanguage(lang)
        }
    }

    suspend fun resolveConflict(conflict: ConflictEntity, keepLocal: Boolean) {
        when (conflict.entityType) {
            "CATEGORY" -> {
                val chosen = json.decodeFromString<CategoryEntity>(if (keepLocal) conflict.localJson else conflict.remoteJson)
                val otherJson = if (keepLocal) conflict.remoteJson else conflict.localJson
                db.versionHistoryDao().insert(
                    VersionHistoryEntity(
                        id = UUID.randomUUID().toString(),
                        entityType = "CATEGORY",
                        entityId = chosen.id,
                        title = chosen.name,
                        snapshotJson = otherJson,
                        version = chosen.version,
                        modifiedAt = System.currentTimeMillis(),
                        deviceName = "Conflict Archive"
                    )
                )
                db.categoryDao().upsert(chosen.copy(updatedAt = System.currentTimeMillis(), version = chosen.version + 1, syncState = SyncState.PENDING.name))
            }
            "TASK" -> {
                val chosen = json.decodeFromString<TaskEntity>(if (keepLocal) conflict.localJson else conflict.remoteJson)
                val otherJson = if (keepLocal) conflict.remoteJson else conflict.localJson
                db.versionHistoryDao().insert(
                    VersionHistoryEntity(
                        id = UUID.randomUUID().toString(),
                        entityType = "TASK",
                        entityId = chosen.id,
                        title = chosen.title,
                        snapshotJson = otherJson,
                        version = chosen.version,
                        modifiedAt = System.currentTimeMillis(),
                        deviceName = "Conflict Archive"
                    )
                )
                db.taskDao().upsert(chosen.copy(updatedAt = System.currentTimeMillis(), version = chosen.version + 1, syncState = SyncState.PENDING.name))
            }
            "NOTE" -> {
                val chosen = json.decodeFromString<NoteEntity>(if (keepLocal) conflict.localJson else conflict.remoteJson)
                val otherJson = if (keepLocal) conflict.remoteJson else conflict.localJson
                db.versionHistoryDao().insert(
                    VersionHistoryEntity(
                        id = UUID.randomUUID().toString(),
                        entityType = "NOTE",
                        entityId = chosen.id,
                        title = chosen.title,
                        snapshotJson = otherJson,
                        version = chosen.version,
                        modifiedAt = System.currentTimeMillis(),
                        deviceName = "Conflict Archive"
                    )
                )
                db.noteDao().upsert(chosen.copy(updatedAt = System.currentTimeMillis(), version = chosen.version + 1, syncState = SyncState.PENDING.name))
            }
        }
        db.conflictDao().markResolved(conflict.id)
    }

    private suspend fun purgeExpiredRecords() {
        val cutoff = System.currentTimeMillis() - THIRTY_DAYS_MS
        db.categoryDao().purgeDeletedBefore(cutoff)
        db.taskDao().purgeDeletedBefore(cutoff)
        db.noteDao().purgeDeletedBefore(cutoff)
        db.vaultFileDao().purgeDeletedBefore(cutoff)
        db.errorLogDao().purgeOlderThan(cutoff)
    }

    private suspend fun handleDriveError(error: DriveResult.Error, pendingCount: Int): SyncStatus {
        val status = when (error) {
            DriveResult.Error.Offline -> SyncStatus.PendingOffline(pendingCount)
            DriveResult.Error.AuthRequired -> {
                preferences.saveGoogleAccountAndToken(null, null, null, false)
                SyncStatus.AuthNeeded("Google Drive consent expired or revoked. Re-authorize in Settings.")
            }
            DriveResult.Error.QuotaExceeded -> SyncStatus.QuotaPaused("Google Drive API or Storage Quota reached. Local data is safe.")
            is DriveResult.Error.ApiError -> {
                logSafeError("DRIVE_API", "HTTP ${error.code}", error.message)
                SyncStatus.Failed("Drive error ${error.code}")
            }
        }
        _status.value = status
        return status
    }

    suspend fun logSafeError(category: String, message: String, details: String) {
        // Never log PIN, passphrase, OAuth token, or DEK
        db.errorLogDao().insert(
            ErrorLogEntity(
                id = UUID.randomUUID().toString(),
                level = "ERROR",
                category = category,
                message = message,
                details = details.take(400),
                createdAt = System.currentTimeMillis()
            )
        )
    }
}
