package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.AppContainer
import com.example.data.backup.RestoreMode
import com.example.data.drive.BackupPreviewInfo
import com.example.data.drive.DriveResult
import com.example.data.drive.SyncStatus
import com.example.data.local.entity.*
import com.example.data.preferences.*
import com.example.security.PinVerifyResult
import com.example.worker.DriveSyncWorker
import com.example.worker.PeriodicBackupWorker
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

data class StarterCategorySeed(
    val name: String,
    val iconKey: String,
    val colorHex: Long
)

class MainViewModel(val container: AppContainer) : ViewModel() {
    private val db = container.db
    private val json = Json { ignoreUnknownKeys = true }

    val preferencesState: StateFlow<UserPreferencesState> = container.preferences.stateFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferencesState())

    val categories: StateFlow<List<CategoryEntity>> = db.categoryDao().observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tasks: StateFlow<List<TaskEntity>> = db.taskDao().observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allNotes: StateFlow<List<NoteEntity>> = db.noteDao().observeAllActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allFiles: StateFlow<List<VaultFileEntity>> = db.vaultFileDao().observeAllActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val syncQueue: StateFlow<List<SyncQueueEntity>> = db.syncQueueDao().observeQueue()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val conflicts: StateFlow<List<ConflictEntity>> = db.conflictDao().observeUnresolved()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val deletedCategories: StateFlow<List<CategoryEntity>> = db.categoryDao().observeDeleted()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val deletedTasks: StateFlow<List<TaskEntity>> = db.taskDao().observeDeleted()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val deletedNotes: StateFlow<List<NoteEntity>> = db.noteDao().observeDeleted()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val deletedFiles: StateFlow<List<VaultFileEntity>> = db.vaultFileDao().observeDeleted()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val versionHistory: StateFlow<List<VersionHistoryEntity>> = db.versionHistoryDao().observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val backupHistory: StateFlow<List<BackupMetadataEntity>> = db.backupMetadataDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notifications: StateFlow<List<AppNotificationEntity>> = db.notificationDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val errorLogs: StateFlow<List<ErrorLogEntity>> = db.errorLogDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val syncStatus: StateFlow<SyncStatus> = container.syncEngine.status
    val isLocked: StateFlow<Boolean> = container.pinLockManager.isLocked

    fun getAppSigningSha1(): String = container.driveAuthManager.getAppSigningSha1()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    private val _downloadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloadProgress: StateFlow<Map<String, Float>> = _downloadProgress.asStateFlow()

    private val _remoteBackups = MutableStateFlow<List<BackupPreviewInfo>>(emptyList())
    val remoteBackups: StateFlow<List<BackupPreviewInfo>> = _remoteBackups.asStateFlow()

    fun emitMessage(msg: String) {
        _toastMessage.tryEmit(msg)
    }

    fun observeNotesFor(parentType: String, parentId: String): Flow<List<NoteEntity>> =
        db.noteDao().observeForParent(parentType, parentId)

    fun observeFilesFor(parentType: String, parentId: String): Flow<List<VaultFileEntity>> =
        db.vaultFileDao().observeForParent(parentType, parentId)

    // --- Categories ---
    fun addStarterCategories() {
        viewModelScope.launch {
            val seeds = listOf(
                StarterCategorySeed("হত্যা", "Security", 0xFFC62828),
                StarterCategorySeed("মারামারি", "Warning", 0xFFD95B16),
                StarterCategorySeed("জিডি", "Description", 0xFF1565C0),
                StarterCategorySeed("ঝগড়া", "Warning", 0xFFAD1457),
                StarterCategorySeed("চুরি", "Security", 0xFF6B3FA0),
                StarterCategorySeed("আইন", "Gavel", 0xFF142B4F),
                StarterCategorySeed("তদন্ত", "Search", 0xFF00796B),
                StarterCategorySeed("জমি", "Land", 0xFF0E7C5B),
                StarterCategorySeed("প্রযুক্তি", "Tech", 0xFF1976D2),
                StarterCategorySeed("হিসাব", "Account", 0xFF2E7D32),
                StarterCategorySeed("বই", "Book", 0xFF5D4037),
                StarterCategorySeed("অন্যান্য", "Archive", 0xFF455A64)
            )
            val existing = db.categoryDao().getAllActiveSync().map { it.name }.toSet()
            var nextNum = db.categoryDao().getMaxNumber() + 1
            val now = System.currentTimeMillis()
            for (seed in seeds) {
                if (seed.name in existing) continue
                val id = UUID.randomUUID().toString()
                val cat = CategoryEntity(
                    id = id,
                    number = nextNum++,
                    name = seed.name,
                    description = "",
                    iconName = seed.iconKey,
                    colorHex = seed.colorHex,
                    createdAt = now,
                    updatedAt = now,
                    syncState = SyncState.PENDING.name,
                    checksum = container.cryptoManager.sha256Hex("${seed.name}:$now".toByteArray())
                )
                db.categoryDao().upsert(cat)
                enqueueSync("CATEGORY", id, "UPSERT")
            }
            triggerBackgroundSync()
        }
    }

    fun saveCategory(
        existing: CategoryEntity?,
        name: String,
        description: String,
        iconKey: String,
        colorHex: Long
    ) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val trimmed = name.trim()
            if (trimmed.isBlank()) return@launch
            val cat = if (existing == null) {
                val nextNum = db.categoryDao().getMaxNumber() + 1
                CategoryEntity(
                    id = UUID.randomUUID().toString(),
                    number = nextNum,
                    name = trimmed,
                    description = description.trim(),
                    iconName = iconKey,
                    colorHex = colorHex,
                    createdAt = now,
                    updatedAt = now,
                    version = 1,
                    syncState = SyncState.PENDING.name,
                    checksum = container.cryptoManager.sha256Hex("$trimmed:$description:$now".toByteArray())
                )
            } else {
                recordVersion("CATEGORY", existing.id, existing.name, json.encodeToString(existing), existing.version)
                existing.copy(
                    name = trimmed,
                    description = description.trim(),
                    iconName = iconKey,
                    colorHex = colorHex,
                    updatedAt = now,
                    version = existing.version + 1,
                    syncState = SyncState.PENDING.name,
                    checksum = container.cryptoManager.sha256Hex("$trimmed:$description:$now".toByteArray())
                )
            }
            db.categoryDao().upsert(cat)
            enqueueSync("CATEGORY", cat.id, "UPSERT")
            triggerBackgroundSync()
        }
    }

    fun softDeleteCategory(cat: CategoryEntity) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            db.categoryDao().upsert(cat.copy(deletedAt = now, updatedAt = now, syncState = SyncState.PENDING.name))
            enqueueSync("CATEGORY", cat.id, "DELETE")
            triggerBackgroundSync()
        }
    }

    // --- Tasks ---
    fun saveTask(
        existing: TaskEntity?,
        title: String,
        description: String,
        startDate: Long,
        deadline: Long?,
        categoryId: String?,
        status: String,
        reminderEnabled: Boolean,
        reminderAt: Long?
    ) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val trimmed = title.trim()
            if (trimmed.isBlank()) return@launch
            val task = if (existing == null) {
                TaskEntity(
                    id = UUID.randomUUID().toString(),
                    title = trimmed,
                    description = description.trim(),
                    startDate = startDate,
                    deadline = deadline,
                    categoryId = categoryId,
                    status = status,
                    reminderEnabled = reminderEnabled,
                    reminderAt = reminderAt,
                    createdAt = now,
                    updatedAt = now,
                    version = 1,
                    syncState = SyncState.PENDING.name,
                    checksum = container.cryptoManager.sha256Hex("$trimmed:$status:$now".toByteArray())
                )
            } else {
                recordVersion("TASK", existing.id, existing.title, json.encodeToString(existing), existing.version)
                existing.copy(
                    title = trimmed,
                    description = description.trim(),
                    startDate = startDate,
                    deadline = deadline,
                    categoryId = categoryId,
                    status = status,
                    reminderEnabled = reminderEnabled,
                    reminderAt = reminderAt,
                    updatedAt = now,
                    version = existing.version + 1,
                    syncState = SyncState.PENDING.name,
                    checksum = container.cryptoManager.sha256Hex("$trimmed:$status:$now".toByteArray())
                )
            }
            db.taskDao().upsert(task)
            if (task.reminderEnabled && task.reminderAt != null) {
                container.reminderScheduler.scheduleTaskReminder(task)
            } else {
                container.reminderScheduler.cancelTaskReminder(task.id)
            }
            enqueueSync("TASK", task.id, "UPSERT")
            triggerBackgroundSync()
        }
    }

    fun updateTaskStatus(task: TaskEntity, newStatus: TaskStatus) {
        saveTask(
            existing = task,
            title = task.title,
            description = task.description,
            startDate = task.startDate,
            deadline = task.deadline,
            categoryId = task.categoryId,
            status = newStatus.name,
            reminderEnabled = task.reminderEnabled,
            reminderAt = task.reminderAt
        )
    }

    fun softDeleteTask(task: TaskEntity) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            container.reminderScheduler.cancelTaskReminder(task.id)
            db.taskDao().upsert(task.copy(deletedAt = now, updatedAt = now, syncState = SyncState.PENDING.name))
            enqueueSync("TASK", task.id, "DELETE")
            triggerBackgroundSync()
        }
    }

    // --- Notes ---
    fun toggleNoteCheckbox(note: NoteEntity, blockIndex: Int, checked: Boolean) {
        viewModelScope.launch {
            val doc = com.example.ui.components.RichNoteParser.decode(note.bodyJson)
            if (blockIndex !in doc.blocks.indices) return@launch
            val updatedBlocks = doc.blocks.toMutableList()
            updatedBlocks[blockIndex] = updatedBlocks[blockIndex].copy(checked = checked)
            val updatedDoc = doc.copy(blocks = updatedBlocks)
            val bodyJson = com.example.ui.components.RichNoteParser.encode(updatedDoc)
            val preview = com.example.ui.components.RichNoteParser.toPlainPreview(updatedDoc)
            val now = System.currentTimeMillis()
            recordVersion("NOTE", note.id, note.title, json.encodeToString(note), note.version)
            val updated = note.copy(
                bodyJson = bodyJson,
                plainTextPreview = preview,
                updatedAt = now,
                version = note.version + 1,
                syncState = SyncState.PENDING.name,
                checksum = container.cryptoManager.sha256Hex(bodyJson.toByteArray())
            )
            db.noteDao().upsert(updated)
            enqueueSync("NOTE", updated.id, "UPSERT")
            triggerBackgroundSync()
        }
    }

    fun softDeleteNote(note: NoteEntity) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            db.noteDao().upsert(note.copy(deletedAt = now, updatedAt = now, syncState = SyncState.PENDING.name))
            enqueueSync("NOTE", note.id, "DELETE")
            triggerBackgroundSync()
        }
    }

    // --- Files ---
    fun inspectPickedFiles(uris: List<Uri>): List<Triple<Uri, String, Long>> {
        return uris.map { uri ->
            val (name, size, _) = container.fileVaultManager.inspectUriMeta(uri)
            Triple(uri, name, size)
        }
    }

    fun importFiles(
        uris: List<Uri>,
        parentType: ParentType,
        parentId: String,
        parentNumber: Int,
        parentName: String,
        customBaseName: String? = null
    ) {
        viewModelScope.launch {
            var count = 0
            for (uri in uris) {
                val res = container.fileVaultManager.importFileFromUri(
                    uri = uri,
                    parentType = parentType,
                    parentId = parentId,
                    parentNumber = parentNumber,
                    parentName = parentName,
                    customUserBaseName = if (uris.size == 1) customBaseName else null
                )
                if (res.isSuccess) count++
            }
            if (count > 0) {
                emitMessage("$count file(s) added locally")
                triggerBackgroundSync()
            }
        }
    }

    fun createCameraCaptureTarget(): Pair<File, Uri> =
        container.fileVaultManager.createCameraCaptureTarget()

    fun importCameraPhoto(
        tempFile: File,
        parentType: ParentType,
        parentId: String,
        parentNumber: Int,
        parentName: String,
        customBaseName: String? = null
    ) {
        viewModelScope.launch {
            val res = container.fileVaultManager.importCameraPhoto(
                tempFile = tempFile,
                parentType = parentType,
                parentId = parentId,
                parentNumber = parentNumber,
                parentName = parentName,
                customUserBaseName = customBaseName
            )
            res.onSuccess {
                emitMessage("Photo saved to vault")
                triggerBackgroundSync()
            }.onFailure {
                runCatching { tempFile.delete() }
                emitMessage(it.message ?: "Failed to save photo")
            }
        }
    }

    fun openOrDownloadFile(file: VaultFileEntity) {
        viewModelScope.launch {
            if (file.localPath != null && File(file.localPath).exists()) {
                val openRes = container.fileVaultManager.openFileInExternalApp(file)
                if (openRes.isFailure) {
                    emitMessage(openRes.exceptionOrNull()?.message ?: "Cannot open file")
                }
            } else if (file.driveFileId != null) {
                _downloadProgress.update { it + (file.id to 0.05f) }
                val res = container.fileVaultManager.downloadCloudFile(file) { p ->
                    _downloadProgress.update { it + (file.id to p) }
                }
                _downloadProgress.update { it - file.id }
                when (res) {
                    is DriveResult.Success -> {
                        val openRes = container.fileVaultManager.openFileInExternalApp(res.data)
                        if (openRes.isFailure) {
                            emitMessage(openRes.exceptionOrNull()?.message ?: "Downloaded, but no viewer app found")
                        }
                    }
                    is DriveResult.Error.Offline -> emitMessage("Offline: cannot download cloud-only file")
                    is DriveResult.Error.AuthRequired -> emitMessage("Re-authorize Google Drive in Settings")
                    is DriveResult.Error.QuotaExceeded -> emitMessage("Drive quota exceeded")
                    is DriveResult.Error.ApiError -> emitMessage("Download failed: ${res.message}")
                }
            } else {
                emitMessage("Local file missing and not on Cloud")
            }
        }
    }

    fun downloadOnlyFile(file: VaultFileEntity) {
        viewModelScope.launch {
            _downloadProgress.update { it + (file.id to 0.05f) }
            val res = container.fileVaultManager.downloadCloudFile(file) { p ->
                _downloadProgress.update { it + (file.id to p) }
            }
            _downloadProgress.update { it - file.id }
            when (res) {
                is DriveResult.Success -> emitMessage("Downloaded to local cache")
                is DriveResult.Error -> emitMessage("Download unavailable")
            }
        }
    }

    fun renameFile(file: VaultFileEntity, newBaseName: String) {
        viewModelScope.launch {
            container.fileVaultManager.renameFile(file, newBaseName)
            triggerBackgroundSync()
        }
    }

    fun updateFileDescription(file: VaultFileEntity, description: String) {
        viewModelScope.launch {
            container.fileVaultManager.updateFileDescription(file, description)
            enqueueSync("FILE", file.id, "UPSERT")
            triggerBackgroundSync()
        }
    }

    fun removeLocalCopy(file: VaultFileEntity) {
        viewModelScope.launch {
            if (file.driveFileId == null) {
                emitMessage("Cannot remove local copy before syncing to Cloud")
                return@launch
            }
            container.fileVaultManager.removeLocalCopy(file)
            emitMessage("Local copy removed; Cloud copy kept safe")
        }
    }

    fun deleteFile(file: VaultFileEntity, alsoCloud: Boolean) {
        viewModelScope.launch {
            container.fileVaultManager.softDeleteFile(file, alsoCloud)
            triggerBackgroundSync()
        }
    }

    fun saveFileToSafUri(file: VaultFileEntity, targetUri: Uri) {
        viewModelScope.launch {
            val lf = file.localPath?.let { File(it) }
            if (lf == null || !lf.exists()) {
                emitMessage("Download file locally first")
                return@launch
            }
            val res = container.fileVaultManager.copyLocalToSafUri(lf, targetUri)
            emitMessage(if (res.isSuccess) "Saved to device" else "Save failed")
        }
    }

    fun exportBatchZip(files: List<VaultFileEntity>) {
        viewModelScope.launch {
            val localOnly = files.filter { it.localPath != null && File(it.localPath).exists() }
            if (localOnly.isEmpty()) {
                emitMessage("No local/cached files selected to ZIP")
                return@launch
            }
            val res = container.fileVaultManager.exportFilesAsZip(localOnly, "MyNotes_Files_${System.currentTimeMillis()}")
            res.onSuccess { zipFile ->
                container.fileVaultManager.shareExportedFile(zipFile, "application/zip")
            }.onFailure {
                emitMessage("ZIP export failed")
            }
        }
    }

    // --- Export Notes / Tasks to PDF & Word ---
    fun exportNote(note: NoteEntity, asWord: Boolean) {
        viewModelScope.launch {
            val plain = com.example.ui.components.RichNoteParser.toMarkup(
                com.example.ui.components.RichNoteParser.decode(note.bodyJson)
            )
            val title = note.title.ifBlank { "My Note" }
            val res = if (asWord) {
                container.fileVaultManager.exportTextToWordDocx(title, plain, title)
            } else {
                container.fileVaultManager.exportTextToPdf(title, plain, title)
            }
            res.onSuccess { f ->
                val mime = if (asWord) "application/vnd.openxmlformats-officedocument.wordprocessingml.document" else "application/pdf"
                container.fileVaultManager.shareExportedFile(f, mime)
            }.onFailure {
                emitMessage("Export failed")
            }
        }
    }

    fun exportTask(task: TaskEntity, notes: List<NoteEntity>, asWord: Boolean) {
        viewModelScope.launch {
            val body = buildString {
                appendLine("Status: ${task.status}")
                appendLine("Start Date: ${com.example.core.DateFormatters.formatDate(task.startDate)}")
                if (task.deadline != null) appendLine("Deadline: ${com.example.core.DateFormatters.formatDate(task.deadline)}")
                if (task.description.isNotBlank()) {
                    appendLine()
                    appendLine(task.description)
                }
                if (notes.isNotEmpty()) {
                    appendLine()
                    appendLine("--- Task Notes ---")
                    notes.forEach { n ->
                        appendLine()
                        appendLine(n.title.ifBlank { "Note" })
                        appendLine(com.example.ui.components.RichNoteParser.toMarkup(com.example.ui.components.RichNoteParser.decode(n.bodyJson)))
                    }
                }
            }
            val res = if (asWord) {
                container.fileVaultManager.exportTextToWordDocx(task.title, body, task.title)
            } else {
                container.fileVaultManager.exportTextToPdf(task.title, body, task.title)
            }
            res.onSuccess { f ->
                val mime = if (asWord) "application/vnd.openxmlformats-officedocument.wordprocessingml.document" else "application/pdf"
                container.fileVaultManager.shareExportedFile(f, mime)
            }.onFailure {
                emitMessage("Export failed")
            }
        }
    }

    // --- Recycle Bin & Version History ---
    fun restoreDeletedItem(entityType: String, id: String) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            when (entityType) {
                "CATEGORY" -> db.categoryDao().getById(id)?.let { db.categoryDao().upsert(it.copy(deletedAt = null, updatedAt = now, syncState = SyncState.PENDING.name)) }
                "TASK" -> db.taskDao().getById(id)?.let { db.taskDao().upsert(it.copy(deletedAt = null, updatedAt = now, syncState = SyncState.PENDING.name)) }
                "NOTE" -> db.noteDao().getById(id)?.let { db.noteDao().upsert(it.copy(deletedAt = null, updatedAt = now, syncState = SyncState.PENDING.name)) }
                "FILE" -> db.vaultFileDao().getById(id)?.let { db.vaultFileDao().upsert(it.copy(deletedAt = null, updatedAt = now)) }
            }
            enqueueSync(entityType, id, "UPSERT")
            triggerBackgroundSync()
        }
    }

    fun permanentlyDeleteItem(entityType: String, id: String) {
        viewModelScope.launch {
            when (entityType) {
                "CATEGORY" -> db.categoryDao().hardDelete(id)
                "TASK" -> db.taskDao().hardDelete(id)
                "NOTE" -> db.noteDao().hardDelete(id)
                "FILE" -> {
                    db.vaultFileDao().getById(id)?.localPath?.let { runCatching { File(it).delete() } }
                    db.vaultFileDao().hardDelete(id)
                }
            }
        }
    }

    fun restoreVersion(entry: VersionHistoryEntity) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            when (entry.entityType) {
                "CATEGORY" -> {
                    val old = runCatching { json.decodeFromString<CategoryEntity>(entry.snapshotJson) }.getOrNull() ?: return@launch
                    val cur = db.categoryDao().getById(entry.entityId)
                    if (cur != null) recordVersion("CATEGORY", cur.id, cur.name, json.encodeToString(cur), cur.version)
                    val nextVer = (cur?.version ?: entry.version) + 1
                    db.categoryDao().upsert(old.copy(updatedAt = now, version = nextVer, syncState = SyncState.PENDING.name))
                }
                "TASK" -> {
                    val old = runCatching { json.decodeFromString<TaskEntity>(entry.snapshotJson) }.getOrNull() ?: return@launch
                    val cur = db.taskDao().getById(entry.entityId)
                    if (cur != null) recordVersion("TASK", cur.id, cur.title, json.encodeToString(cur), cur.version)
                    val nextVer = (cur?.version ?: entry.version) + 1
                    db.taskDao().upsert(old.copy(updatedAt = now, version = nextVer, syncState = SyncState.PENDING.name))
                }
                "NOTE" -> {
                    val old = runCatching { json.decodeFromString<NoteEntity>(entry.snapshotJson) }.getOrNull() ?: return@launch
                    val cur = db.noteDao().getById(entry.entityId)
                    if (cur != null) recordVersion("NOTE", cur.id, cur.title, json.encodeToString(cur), cur.version)
                    val nextVer = (cur?.version ?: entry.version) + 1
                    db.noteDao().upsert(old.copy(updatedAt = now, version = nextVer, syncState = SyncState.PENDING.name))
                }
            }
            enqueueSync(entry.entityType, entry.entityId, "UPSERT")
            emitMessage("Version restored (previous state preserved in history)")
        }
    }

    // --- Sync & Conflicts & Backup ---
    fun syncNow() {
        viewModelScope.launch {
            val res = container.syncEngine.runFullSync(isUserInitiated = true)
            when (res) {
                is SyncStatus.Synced -> emitMessage("Drive Sync completed")
                is SyncStatus.PendingOffline -> emitMessage("Offline: ${res.pendingCount} items waiting in queue")
                is SyncStatus.AuthNeeded -> emitMessage(res.message)
                is SyncStatus.QuotaPaused -> emitMessage(res.message)
                is SyncStatus.Failed -> emitMessage(res.message)
                else -> Unit
            }
        }
    }

    fun resolveConflict(conflict: ConflictEntity, keepLocal: Boolean) {
        viewModelScope.launch {
            container.syncEngine.resolveConflict(conflict, keepLocal)
            syncNow()
        }
    }

    fun setupRecoveryPassphrase(passphrase: String) {
        viewModelScope.launch {
            runCatching {
                container.backupManager.setupRecoveryPassphrase(passphrase)
            }.onSuccess {
                emitMessage("Recovery Passphrase configured. Store it safely offline!")
            }.onFailure {
                emitMessage(it.message ?: "Passphrase setup failed")
            }
        }
    }

    fun rotateRecoveryPassphrase(oldPass: String, newPass: String) {
        viewModelScope.launch {
            val ok = container.backupManager.rotateRecoveryPassphrase(oldPass, newPass)
            emitMessage(if (ok) "Recovery Key rotated successfully (old backups remain compatible)" else "Current passphrase incorrect")
        }
    }

    fun createBackupNow() {
        viewModelScope.launch {
            val res = container.backupManager.createEncryptedBackup(uploadToDrive = true)
            res.onSuccess {
                emitMessage("Encrypted backup created (${it.recordCount} records)")
            }.onFailure {
                emitMessage(it.message ?: "Backup failed")
            }
        }
    }

    fun refreshRemoteBackups() {
        viewModelScope.launch {
            val local = container.backupManager.listLocalBackups()
            val remoteRes = container.backupManager.discoverRemoteBackups()
            val remote = (remoteRes as? DriveResult.Success)?.data ?: emptyList()
            _remoteBackups.value = (remote + local).distinctBy { it.backupId }.sortedByDescending { it.createdAt }
        }
    }

    fun restoreBackup(preview: BackupPreviewInfo, passphrase: String, mode: RestoreMode) {
        viewModelScope.launch {
            val res = container.backupManager.restoreFromBackup(preview, passphrase, mode)
            res.onSuccess { count ->
                emitMessage("Restored $count records safely")
            }.onFailure {
                emitMessage(it.message ?: "Restore rejected")
            }
        }
    }

    fun shareBackupFile(preview: BackupPreviewInfo) {
        viewModelScope.launch {
            val f = container.backupManager.getLocalBackupFile(preview.backupName)
            if (f == null) {
                emitMessage("Local backup file not cached on device yet")
                return@launch
            }
            container.fileVaultManager.shareExportedFile(f, "application/json")
        }
    }

    fun importBackupFromUri(uri: Uri) {
        viewModelScope.launch {
            val res = container.backupManager.importBackupFromUri(uri)
            res.onSuccess {
                refreshRemoteBackups()
                emitMessage("Encrypted backup imported. Tap Restore to decrypt.")
            }.onFailure {
                emitMessage(it.message ?: "Import failed")
            }
        }
    }

    // --- Settings & Security ---
    fun updateTheme(preset: ThemePreset, customHex: Long, mode: AppearanceMode) {
        viewModelScope.launch {
            container.preferences.updateTheme(preset, customHex, mode)
            triggerBackgroundSync()
        }
    }

    fun updateLanguage(language: AppLanguage) {
        viewModelScope.launch {
            container.preferences.updateLanguage(language)
            triggerBackgroundSync()
        }
    }

    fun updateIconStyle(style: CategoryIconStyle) {
        viewModelScope.launch {
            container.preferences.updateIconStyle(style)
            triggerBackgroundSync()
        }
    }

    fun updateTaskViewMode(mode: TaskViewMode) {
        viewModelScope.launch { container.preferences.updateTaskViewMode(mode) }
    }

    fun updateSyncPrefsWithContext(
        context: android.content.Context,
        textMobile: Boolean,
        filesMobile: Boolean,
        wifiPreferred: Boolean,
        thresholdBytes: Long
    ) {
        viewModelScope.launch {
            container.preferences.updateSyncPreferences(textMobile, filesMobile, wifiPreferred, thresholdBytes)
            DriveSyncWorker.schedulePeriodic(context.applicationContext, wifiPreferred)
        }
    }

    fun updateBackupInterval(context: android.content.Context, days: Int, encrypted: Boolean) {
        viewModelScope.launch {
            container.preferences.updateBackupSettings(days, encrypted)
            PeriodicBackupWorker.schedule(context.applicationContext, days)
        }
    }

    fun clearLocalCache() {
        viewModelScope.launch {
            val freed = container.fileVaultManager.clearLocalCache()
            emitMessage("Cleared ${com.example.core.DateFormatters.formatBytes(freed)} cache (Cloud files intact)")
        }
    }

    fun clearErrorLogs() {
        viewModelScope.launch {
            db.errorLogDao().clearAll()
            emitMessage("Error logs cleared")
        }
    }

    fun exportDiagnosticReport() {
        viewModelScope.launch {
            val f = container.fileVaultManager.createDiagnosticReport()
            container.fileVaultManager.shareExportedFile(f, "text/plain")
        }
    }

    fun setupPin(pin: String, timeoutSec: Int) {
        viewModelScope.launch {
            container.pinLockManager.setupOrChangePin(pin, timeoutSec)
            emitMessage("App PIN lock updated")
        }
    }

    fun disablePin() {
        viewModelScope.launch {
            container.preferences.disablePin()
            emitMessage("PIN lock disabled")
        }
    }

    fun updateLockTimeout(timeoutSec: Int) {
        viewModelScope.launch { container.preferences.updateLockTimeout(timeoutSec) }
    }

    fun lockAppNow() {
        container.pinLockManager.lockNow()
    }

    suspend fun unlockPin(pin: String): PinVerifyResult = container.pinLockManager.unlockWithPin(pin)

    fun disconnectGoogleAccount() {
        viewModelScope.launch {
            container.driveAuthManager.disconnectAccountOnly()
            emitMessage("Google account disconnected (Local data preserved)")
        }
    }

    fun markNotificationRead(id: String) {
        viewModelScope.launch { db.notificationDao().markRead(id) }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch { db.notificationDao().markAllRead() }
    }

    private suspend fun enqueueSync(entityType: String, entityId: String, operation: String) {
        val now = System.currentTimeMillis()
        db.syncQueueDao().enqueue(
            SyncQueueEntity(
                id = UUID.randomUUID().toString(),
                entityType = entityType,
                entityId = entityId,
                operation = operation,
                idempotencyKey = "$entityType-$entityId-$now",
                createdAt = now,
                updatedAt = now
            )
        )
    }

    private suspend fun recordVersion(entityType: String, entityId: String, title: String, snapshotJson: String, version: Int) {
        db.versionHistoryDao().insert(
            VersionHistoryEntity(
                id = UUID.randomUUID().toString(),
                entityType = entityType,
                entityId = entityId,
                title = title,
                snapshotJson = snapshotJson,
                version = version,
                modifiedAt = System.currentTimeMillis(),
                deviceName = android.os.Build.MODEL
            )
        )
    }

    private fun triggerBackgroundSync() {
        // Trigger fast sync when connected
        viewModelScope.launch {
            val prefs = container.preferences.stateFlow.first()
            if (prefs.driveConsentGranted && container.driveApiClient.isNetworkAvailable()) {
                container.syncEngine.runFullSync(isUserInitiated = false)
            }
        }
    }
}
