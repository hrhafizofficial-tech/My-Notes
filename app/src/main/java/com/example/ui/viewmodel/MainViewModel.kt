package com.example.ui.viewmodel

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.AppContainer
import com.example.data.backup.RestoreMode
import com.example.data.drive.BackupPreviewInfo
import com.example.data.drive.DriveResult
import com.example.data.drive.SyncStatus
import com.example.data.files.BundleInspectResult
import com.example.data.local.entity.*
import com.example.data.preferences.*
import com.example.security.PinVerifyResult
import com.example.ui.components.CategoryIcons
import com.example.ui.components.RichNoteBlock
import com.example.ui.components.RichNoteDocument
import com.example.ui.components.RichNoteParser
import com.example.ui.screens.MediaViewerTarget
import com.example.worker.DriveSyncWorker
import com.example.worker.PeriodicBackupWorker
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class IncomingShareRequest(
    val text: String?,
    val subject: String?,
    val uris: List<Uri>
)

enum class ShareTargetMode {
    INBOX,
    CATEGORY,
    TASK,
    EXISTING_NOTE
}

private data class ParentMeta(
    val type: ParentType,
    val id: String,
    val number: Int,
    val name: String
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

    private val _pendingShareRequest = MutableStateFlow<IncomingShareRequest?>(null)
    val pendingShareRequest: StateFlow<IncomingShareRequest?> = _pendingShareRequest.asStateFlow()

    private val _pendingBundleImport = MutableStateFlow<Pair<Uri, BundleInspectResult>?>(null)
    val pendingBundleImport: StateFlow<Pair<Uri, BundleInspectResult>?> = _pendingBundleImport.asStateFlow()

    private val _activeMediaViewer = MutableStateFlow<MediaViewerTarget?>(null)
    val activeMediaViewer: StateFlow<MediaViewerTarget?> = _activeMediaViewer.asStateFlow()

    private val _pendingTaskFilter = MutableStateFlow<String?>(null)
    val pendingTaskFilter: StateFlow<String?> = _pendingTaskFilter.asStateFlow()

    companion object {
        const val INBOX_CATEGORY_ID = "inbox-quick-saved"
    }

    fun emitMessage(msg: String) {
        _toastMessage.tryEmit(msg)
    }

    fun requestTaskFilter(filter: String) {
        _pendingTaskFilter.value = filter
    }

    fun consumePendingTaskFilter() {
        _pendingTaskFilter.value = null
    }

    fun dismissIncomingShare() {
        _pendingShareRequest.value = null
    }

    fun dismissBundleImport() {
        _pendingBundleImport.value = null
    }

    fun dismissMediaViewer() {
        _activeMediaViewer.value = null
    }

    fun openNoteImageInViewer(imagePath: String, title: String) {
        val f = File(imagePath)
        if (!f.exists()) {
            emitMessage("Image file not found on device")
            return
        }
        _activeMediaViewer.value = MediaViewerTarget(
            title = title,
            localPath = f.absolutePath,
            isPdf = false,
            onOpenExternal = null,
            onShare = null
        )
    }

    suspend fun importCategoryIconFromUri(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val iconDir = File(container.appContext.filesDir, "category_icons").apply { mkdirs() }
            val filename = "caticon_${UUID.randomUUID().toString().take(12)}.png"
            val dest = File(iconDir, filename)
            val rawBytes = container.appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext null
            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
            if (decoded != null) {
                val maxSide = 256
                val ratio = minOf(maxSide.toFloat() / decoded.width, maxSide.toFloat() / decoded.height, 1f)
                val targetW = (decoded.width * ratio).toInt().coerceAtLeast(32)
                val targetH = (decoded.height * ratio).toInt().coerceAtLeast(32)
                val scaled = if (decoded.width > maxSide || decoded.height > maxSide) {
                    Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
                } else decoded
                FileOutputStream(dest).use { out ->
                    scaled.compress(Bitmap.CompressFormat.PNG, 95, out)
                }
                if (scaled !== decoded) scaled.recycle()
                decoded.recycle()
            } else {
                FileOutputStream(dest).use { it.write(rawBytes) }
            }
            "${CategoryIcons.CUSTOM_IMAGE_PREFIX}$filename"
        }.getOrNull()
    }

    fun observeNotesFor(parentType: String, parentId: String): Flow<List<NoteEntity>> =
        db.noteDao().observeForParent(parentType, parentId)

    fun observeFilesFor(parentType: String, parentId: String): Flow<List<VaultFileEntity>> =
        db.vaultFileDao().observeForParent(parentType, parentId)

    // --- Categories ---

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
                launchReadyFile(file)
            } else if (file.driveFileId != null) {
                _downloadProgress.update { it + (file.id to 0.05f) }
                val res = container.fileVaultManager.downloadCloudFile(file) { p ->
                    _downloadProgress.update { it + (file.id to p) }
                }
                _downloadProgress.update { it - file.id }
                when (res) {
                    is DriveResult.Success -> launchReadyFile(res.data)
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

    fun openFileExternalOnly(file: VaultFileEntity) {
        val res = container.fileVaultManager.openFileInExternalApp(file)
        if (res.isFailure) {
            if (container.fileVaultManager.isImageFile(file) || container.fileVaultManager.isPdfFile(file)) {
                openVaultFileInBuiltInViewer(file)
            } else {
                emitMessage(res.exceptionOrNull()?.message ?: "Cannot open file")
            }
        }
    }

    private fun launchReadyFile(file: VaultFileEntity) {
        val isImage = container.fileVaultManager.isImageFile(file)
        val isPdf = container.fileVaultManager.isPdfFile(file)
        val isAudio = com.example.ui.components.isAudioMemoFile(file.displayName, file.mimeType)
        if (isAudio) {
            openVaultFileInBuiltInViewer(file, isAudio = true)
        } else if (isImage || isPdf) {
            val preferExternal = preferencesState.value.openExternalAlwaysForPdfAndImages
            if (preferExternal) {
                val extRes = container.fileVaultManager.openFileInExternalApp(file)
                if (extRes.isFailure) {
                    openVaultFileInBuiltInViewer(file)
                }
            } else {
                openVaultFileInBuiltInViewer(file)
            }
        } else {
            val openRes = container.fileVaultManager.openFileInExternalApp(file)
            if (openRes.isFailure) {
                emitMessage(openRes.exceptionOrNull()?.message ?: "Cannot open file")
            }
        }
    }

    private fun openVaultFileInBuiltInViewer(file: VaultFileEntity, isAudio: Boolean = false) {
        val path = file.localPath ?: return
        val isImage = !isAudio && container.fileVaultManager.isImageFile(file)
        if (!isImage) {
            _activeMediaViewer.value = MediaViewerTarget(
                title = file.displayName,
                localPath = path,
                isPdf = !isAudio && container.fileVaultManager.isPdfFile(file),
                isAudio = isAudio,
                onOpenExternal = {
                    val extRes = container.fileVaultManager.openFileInExternalApp(file)
                    if (extRes.isFailure) {
                        emitMessage(extRes.exceptionOrNull()?.message ?: "No external viewer installed")
                    }
                },
                onShare = { container.fileVaultManager.shareFiles(listOf(file)) }
            )
            return
        }

        val tappedItem = com.example.ui.screens.MediaViewerImageItem(
            title = file.displayName,
            localPath = path,
            onOpenExternal = {
                val extRes = container.fileVaultManager.openFileInExternalApp(file)
                if (extRes.isFailure) {
                    emitMessage(extRes.exceptionOrNull()?.message ?: "No external viewer installed")
                }
            },
            onShare = { container.fileVaultManager.shareFiles(listOf(file)) }
        )
        _activeMediaViewer.value = MediaViewerTarget(
            title = file.displayName,
            localPath = path,
            isPdf = false,
            isAudio = false,
            onOpenExternal = tappedItem.onOpenExternal,
            onShare = tappedItem.onShare,
            imageGallery = listOf(tappedItem),
            initialImageIndex = 0
        )

        viewModelScope.launch {
            val siblings = runCatching {
                db.vaultFileDao().getForParentSync(file.parentType, file.parentId)
            }.getOrDefault(listOf(file))
            val (galleryFiles, initialIdx) = buildDownloadedImageGallery(
                files = siblings,
                tappedFile = file,
                isImageFile = { container.fileVaultManager.isImageFile(it) }
            )
            if (galleryFiles.size <= 1) return@launch
            val current = _activeMediaViewer.value ?: return@launch
            if (current.isPdf || current.isAudio || current.localPath != path) return@launch
            val galleryItems = galleryFiles.map { imgFile ->
                com.example.ui.screens.MediaViewerImageItem(
                    title = imgFile.displayName,
                    localPath = imgFile.localPath!!,
                    onOpenExternal = {
                        val extRes = container.fileVaultManager.openFileInExternalApp(imgFile)
                        if (extRes.isFailure) {
                            emitMessage(extRes.exceptionOrNull()?.message ?: "No external viewer installed")
                        }
                    },
                    onShare = { container.fileVaultManager.shareFiles(listOf(imgFile)) }
                )
            }
            _activeMediaViewer.value = current.copy(
                onOpenExternal = galleryItems.getOrNull(initialIdx)?.onOpenExternal ?: tappedItem.onOpenExternal,
                onShare = galleryItems.getOrNull(initialIdx)?.onShare ?: tappedItem.onShare,
                imageGallery = galleryItems,
                initialImageIndex = initialIdx
            )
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

    // --- Portable Selective Note Export & Auto-Import ---
    fun exportNotesBundle(
        notes: List<NoteEntity>,
        files: List<VaultFileEntity> = emptyList(),
        archiveTitle: String = "MyNotes_Bundle"
    ) {
        viewModelScope.launch {
            val res = container.noteBundleManager.exportNotesBundle(notes, files, archiveTitle)
            res.onSuccess { bundleFile ->
                container.fileVaultManager.shareExportedFile(bundleFile, "application/zip")
                emitMessage("Exported ${notes.size} note(s) package ready to share")
            }.onFailure {
                emitMessage(it.message ?: "Export failed")
            }
        }
    }

    fun inspectImportBundle(uri: Uri) {
        viewModelScope.launch {
            val res = container.noteBundleManager.inspectBundleFromUri(uri)
            res.onSuccess { inspect ->
                _pendingBundleImport.value = uri to inspect
            }.onFailure {
                emitMessage(it.message ?: "Invalid note export file")
            }
        }
    }

    fun confirmImportBundle(uri: Uri, overrideCategoryId: String?, onDone: (String?) -> Unit = {}) {
        viewModelScope.launch {
            val res = container.noteBundleManager.importBundleFromUri(uri, overrideCategoryId)
            _pendingBundleImport.value = null
            res.onSuccess { summary ->
                val msg = buildString {
                    append("Imported ${summary.importedNotesCount} note(s)")
                    if (summary.importedFilesCount > 0) append(", ${summary.importedFilesCount} file(s)")
                    if (summary.createdCategoriesCount > 0) append(" • Created ${summary.createdCategoriesCount} category")
                    if (summary.skippedDuplicateNotesCount > 0) append(" (${summary.skippedDuplicateNotesCount} duplicate skipped)")
                }
                emitMessage(msg)
                triggerBackgroundSync()
                onDone(summary.primaryTargetCategoryId)
            }.onFailure {
                emitMessage(it.message ?: "Import failed")
            }
        }
    }

    // --- Incoming Share Receiver (Gallery / File Manager / Apps -> My Notes) ---
    fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action ?: return
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE && action != Intent.ACTION_VIEW) {
            return
        }

        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
        val sharedSubject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() }

        val collectedUris = linkedSetOf<Uri>()
        when (action) {
            Intent.ACTION_VIEW -> {
                intent.data?.let { collectedUris.add(it) }
            }
            Intent.ACTION_SEND -> {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let {
                    collectedUris.add(it)
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.forEach {
                    collectedUris.add(it)
                }
            }
        }
        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i).uri?.let { collectedUris.add(it) }
            }
        }

        val uris = collectedUris.toList()
        if (uris.isEmpty() && sharedText.isNullOrBlank()) return

        if (uris.size == 1) {
            val singleUri = uris.first()
            viewModelScope.launch {
                if (container.noteBundleManager.isPortableBundleUri(singleUri)) {
                    inspectImportBundle(singleUri)
                } else if (action != Intent.ACTION_VIEW) {
                    _pendingShareRequest.value = IncomingShareRequest(sharedText, sharedSubject, uris)
                } else {
                    emitMessage("This file is not a valid My Notes export package")
                }
            }
        } else if (action != Intent.ACTION_VIEW) {
            _pendingShareRequest.value = IncomingShareRequest(sharedText, sharedSubject, uris)
        }
    }

    suspend fun ensureInboxCategory(): CategoryEntity {
        val existingById = db.categoryDao().getById(INBOX_CATEGORY_ID)
        if (existingById != null && existingById.deletedAt == null) return existingById
        val existingByName = db.categoryDao().getAllActiveSync()
            .firstOrNull { it.name.equals("Inbox", ignoreCase = true) || it.name == "ইনবক্স (Inbox)" }
        if (existingByName != null) return existingByName

        val now = System.currentTimeMillis()
        val nextNum = if (existingById != null) existingById.number else (db.categoryDao().getMaxNumber() + 1)
        val inbox = CategoryEntity(
            id = INBOX_CATEGORY_ID,
            number = nextNum,
            name = "ইনবক্স (Inbox)",
            description = "Quick saved items shared from Gallery or other apps",
            iconName = "Archive",
            colorHex = 0xFF00796B,
            createdAt = existingById?.createdAt ?: now,
            updatedAt = now,
            deletedAt = null,
            version = (existingById?.version ?: 0) + 1,
            syncState = SyncState.PENDING.name,
            checksum = container.cryptoManager.sha256Hex("Inbox:$now".toByteArray())
        )
        db.categoryDao().upsert(inbox)
        enqueueSync("CATEGORY", inbox.id, "UPSERT")
        return inbox
    }

    fun saveIncomingShare(
        request: IncomingShareRequest,
        targetMode: ShareTargetMode,
        targetId: String?,
        saveImagesAsNote: Boolean,
        customNoteTitle: String? = null
    ) {
        viewModelScope.launch {
            _pendingShareRequest.value = null
            val now = System.currentTimeMillis()

            if (targetMode == ShareTargetMode.EXISTING_NOTE && targetId != null) {
                val existingNote = db.noteDao().getById(targetId)
                if (existingNote != null) {
                    val blocks = RichNoteParser.decode(existingNote.bodyJson).blocks.toMutableList()
                    request.text?.takeIf { it.isNotBlank() }?.let { txt ->
                        txt.lines().forEach { line ->
                            blocks.add(RichNoteBlock(type = "PARAGRAPH", text = line))
                        }
                    }
                    var addedImagesToNote = 0
                    val nonImageUris = mutableListOf<Uri>()
                    for (uri in request.uris) {
                        val (name, _, mime) = container.fileVaultManager.inspectUriMeta(uri)
                        if (mime.startsWith("image/")) {
                            val copied = copySharedImageToNoteStorage(uri, name)
                            if (copied != null) {
                                blocks.add(RichNoteBlock(type = "IMAGE", text = name.substringBeforeLast('.'), url = copied.absolutePath))
                                addedImagesToNote++
                            }
                        } else {
                            nonImageUris.add(uri)
                        }
                    }
                    val doc = RichNoteDocument(blocks)
                    val bodyJson = RichNoteParser.encode(doc)
                    val preview = RichNoteParser.toPlainPreview(doc)
                    val updatedNote = existingNote.copy(
                        bodyJson = bodyJson,
                        plainTextPreview = preview,
                        updatedAt = now,
                        version = existingNote.version + 1,
                        syncState = SyncState.PENDING.name,
                        checksum = container.cryptoManager.sha256Hex("${existingNote.title}|$bodyJson".toByteArray())
                    )
                    db.noteDao().upsert(updatedNote)
                    enqueueSync("NOTE", updatedNote.id, "UPSERT")

                    if (nonImageUris.isNotEmpty()) {
                        val pType = runCatching { ParentType.valueOf(existingNote.parentType) }.getOrDefault(ParentType.CATEGORY)
                        val (pNum, pName) = resolveParentMeta(pType, existingNote.parentId)
                        for (u in nonImageUris) {
                            container.fileVaultManager.importFileFromUri(u, pType, existingNote.parentId, pNum, pName)
                        }
                    }
                    emitMessage("Added to note '${existingNote.title.ifBlank { "Untitled" }}' ($addedImagesToNote image(s), ${nonImageUris.size} file(s))")
                    triggerBackgroundSync()
                    return@launch
                }
            }

            val (parentType, parentId, parentNum, parentName) = when (targetMode) {
                ShareTargetMode.TASK -> {
                    val t = targetId?.let { db.taskDao().getById(it) }
                    if (t != null) ParentMeta(ParentType.TASK, t.id, 0, t.title)
                    else {
                        val inbox = ensureInboxCategory()
                        ParentMeta(ParentType.CATEGORY, inbox.id, inbox.number, inbox.name)
                    }
                }
                ShareTargetMode.CATEGORY -> {
                    val c = targetId?.let { db.categoryDao().getById(it) }
                    if (c != null) ParentMeta(ParentType.CATEGORY, c.id, c.number, c.name)
                    else {
                        val inbox = ensureInboxCategory()
                        ParentMeta(ParentType.CATEGORY, inbox.id, inbox.number, inbox.name)
                    }
                }
                else -> {
                    val inbox = ensureInboxCategory()
                    ParentMeta(ParentType.CATEGORY, inbox.id, inbox.number, inbox.name)
                }
            }

            val imageBlocks = mutableListOf<RichNoteBlock>()
            val vaultUris = mutableListOf<Uri>()
            for (uri in request.uris) {
                val (name, _, mime) = container.fileVaultManager.inspectUriMeta(uri)
                if (saveImagesAsNote && mime.startsWith("image/")) {
                    val copied = copySharedImageToNoteStorage(uri, name)
                    if (copied != null) {
                        imageBlocks.add(RichNoteBlock(type = "IMAGE", text = name.substringBeforeLast('.'), url = copied.absolutePath))
                    } else {
                        vaultUris.add(uri)
                    }
                } else {
                    vaultUris.add(uri)
                }
            }

            var savedNoteCount = 0
            if (!request.text.isNullOrBlank() || imageBlocks.isNotEmpty()) {
                val blocks = mutableListOf<RichNoteBlock>()
                request.text?.takeIf { it.isNotBlank() }?.let { txt ->
                    txt.lines().forEach { line ->
                        blocks.add(RichNoteBlock(type = "PARAGRAPH", text = line))
                    }
                }
                blocks.addAll(imageBlocks)
                val doc = RichNoteDocument(blocks)
                val bodyJson = RichNoteParser.encode(doc)
                val preview = RichNoteParser.toPlainPreview(doc)
                val title = customNoteTitle?.trim()?.takeIf { it.isNotBlank() }
                    ?: request.subject?.trim()?.takeIf { it.isNotBlank() }
                    ?: request.text?.lineSequence()?.firstOrNull { it.isNotBlank() }?.take(48)
                    ?: "Shared Note"
                val note = NoteEntity(
                    id = UUID.randomUUID().toString(),
                    parentType = parentType.name,
                    parentId = parentId,
                    title = title,
                    bodyJson = bodyJson,
                    plainTextPreview = preview,
                    createdAt = now,
                    updatedAt = now,
                    version = 1,
                    syncState = SyncState.PENDING.name,
                    localSaveState = "SAVED",
                    checksum = container.cryptoManager.sha256Hex("$title|$bodyJson".toByteArray())
                )
                db.noteDao().upsert(note)
                enqueueSync("NOTE", note.id, "UPSERT")
                savedNoteCount = 1
            }

            var savedFileCount = 0
            for (uri in vaultUris) {
                val res = container.fileVaultManager.importFileFromUri(uri, parentType, parentId, parentNum, parentName)
                if (res.isSuccess) savedFileCount++
            }

            emitMessage("Saved to $parentName: $savedNoteCount note(s), $savedFileCount file(s)")
            triggerBackgroundSync()
        }
    }

    // --- Move Notes & Files across Categories / Tasks / Notes ---
    fun moveNoteToParent(note: NoteEntity, targetParentType: ParentType, targetParentId: String) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            recordVersion("NOTE", note.id, note.title, json.encodeToString(note), note.version)
            val updated = note.copy(
                parentType = targetParentType.name,
                parentId = targetParentId,
                updatedAt = now,
                version = note.version + 1,
                syncState = SyncState.PENDING.name
            )
            db.noteDao().upsert(updated)
            enqueueSync("NOTE", updated.id, "UPSERT")
            val (_, targetName) = resolveParentMeta(targetParentType, targetParentId)
            emitMessage("Note moved to $targetName")
            triggerBackgroundSync()
        }
    }

    fun moveFileToParent(file: VaultFileEntity, targetParentType: ParentType, targetParentId: String) {
        viewModelScope.launch {
            val (pNum, pName) = resolveParentMeta(targetParentType, targetParentId)
            container.fileVaultManager.moveFileToParent(file, targetParentType, targetParentId, pNum, pName)
            emitMessage("${file.displayName} moved to $pName")
            triggerBackgroundSync()
        }
    }

    fun attachVaultImageToNote(
        file: VaultFileEntity,
        targetNote: NoteEntity?,
        fallbackParentType: ParentType,
        fallbackParentId: String,
        newNoteTitle: String,
        removeFromVault: Boolean
    ) {
        viewModelScope.launch {
            val copiedRes = container.fileVaultManager.copyVaultImageToNoteImageFile(file)
            if (copiedRes.isFailure) {
                emitMessage(copiedRes.exceptionOrNull()?.message ?: "Could not copy image to note")
                return@launch
            }
            val copiedFile = copiedRes.getOrThrow()
            val now = System.currentTimeMillis()
            val newBlock = RichNoteBlock(
                type = "IMAGE",
                text = file.userBaseName.ifBlank { file.displayName.substringBeforeLast('.') },
                url = copiedFile.absolutePath
            )
            if (targetNote != null) {
                val blocks = RichNoteParser.decode(targetNote.bodyJson).blocks.toMutableList()
                blocks.add(newBlock)
                val doc = RichNoteDocument(blocks)
                val bodyJson = RichNoteParser.encode(doc)
                val preview = RichNoteParser.toPlainPreview(doc)
                recordVersion("NOTE", targetNote.id, targetNote.title, json.encodeToString(targetNote), targetNote.version)
                val updated = targetNote.copy(
                    bodyJson = bodyJson,
                    plainTextPreview = preview,
                    updatedAt = now,
                    version = targetNote.version + 1,
                    syncState = SyncState.PENDING.name,
                    checksum = container.cryptoManager.sha256Hex("${targetNote.title}|$bodyJson".toByteArray())
                )
                db.noteDao().upsert(updated)
                enqueueSync("NOTE", updated.id, "UPSERT")
            } else {
                val doc = RichNoteDocument(listOf(newBlock))
                val bodyJson = RichNoteParser.encode(doc)
                val preview = RichNoteParser.toPlainPreview(doc)
                val title = newNoteTitle.trim().ifBlank { file.userBaseName.ifBlank { "Image Note" } }
                val created = NoteEntity(
                    id = UUID.randomUUID().toString(),
                    parentType = fallbackParentType.name,
                    parentId = fallbackParentId,
                    title = title,
                    bodyJson = bodyJson,
                    plainTextPreview = preview,
                    createdAt = now,
                    updatedAt = now,
                    version = 1,
                    syncState = SyncState.PENDING.name,
                    localSaveState = "SAVED",
                    checksum = container.cryptoManager.sha256Hex("$title|$bodyJson".toByteArray())
                )
                db.noteDao().upsert(created)
                enqueueSync("NOTE", created.id, "UPSERT")
            }

            if (removeFromVault) {
                container.fileVaultManager.softDeleteFile(file, alsoDeleteFromCloud = true)
            }
            emitMessage(if (removeFromVault) "Moved image into note" else "Inserted image into note")
            triggerBackgroundSync()
        }
    }

    private suspend fun resolveParentMeta(type: ParentType, id: String): Pair<Int, String> {
        return if (type == ParentType.TASK) {
            val t = db.taskDao().getById(id)
            0 to (t?.title ?: "Task")
        } else {
            val c = db.categoryDao().getById(id)
            (c?.number ?: 0) to (c?.name ?: "Category")
        }
    }

    private fun copySharedImageToNoteStorage(uri: Uri, displayName: String): File? {
        return runCatching {
            val noteImagesDir = File(container.appContext.filesDir, "note_images").apply { mkdirs() }
            val ext = displayName.substringAfterLast('.', "").ifBlank { "jpg" }
            val dest = File(noteImagesDir, "shared_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.$ext")
            container.appContext.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output) }
            } ?: return null
            dest
        }.getOrNull()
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

    fun updateCategoryViewMode(mode: CategoryViewMode) {
        viewModelScope.launch { container.preferences.updateCategoryViewMode(mode) }
    }

    fun setNoteHeadingOnly(parentType: String, parentId: String, headingOnly: Boolean) {
        viewModelScope.launch {
            container.preferences.setContainerHeadingOnly("$parentType:$parentId", headingOnly)
        }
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

internal fun buildDownloadedImageGallery(
    files: List<VaultFileEntity>,
    tappedFile: VaultFileEntity,
    isImageFile: (VaultFileEntity) -> Boolean
): Pair<List<VaultFileEntity>, Int> {
    val downloadedImages = files.filter { candidate ->
        isImageFile(candidate) && candidate.localPath != null && File(candidate.localPath).exists()
    }
    if (downloadedImages.isEmpty()) {
        return listOf(tappedFile) to 0
    }
    val idx = downloadedImages.indexOfFirst { it.id == tappedFile.id }
    return if (idx >= 0) {
        downloadedImages to idx
    } else {
        listOf(tappedFile) + downloadedImages to 0
    }
}

