package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.AppContainer
import com.example.data.local.entity.NoteEntity
import com.example.data.local.entity.ParentType
import com.example.data.local.entity.SyncQueueEntity
import com.example.data.local.entity.SyncState
import com.example.data.local.entity.VersionHistoryEntity
import com.example.ui.components.RichNoteParser
import com.example.ui.components.formatDurationSeconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

enum class LocalSaveStatus {
    IDLE,
    SAVING,
    DRAFT_SAVED,
    SAVED,
    SAVE_FAILED
}

data class NoteEditorUiState(
    val noteId: String = "",
    val title: String = "",
    val bodyMarkup: String = "",
    val fontFamily: String = "SANS",
    val fontSizeScale: Float = 1.0f,
    val localSaveStatus: LocalSaveStatus = LocalSaveStatus.IDLE,
    val cloudSyncState: SyncState = SyncState.PENDING,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isLoaded: Boolean = false
)

class NoteEditorViewModel(private val container: AppContainer) : ViewModel() {
    private val db = container.db
    private val json = Json { ignoreUnknownKeys = true }

    private val _state = MutableStateFlow(NoteEditorUiState())
    val state: StateFlow<NoteEditorUiState> = _state.asStateFlow()

    private val undoStack = ArrayDeque<Pair<String, String>>()
    private val redoStack = ArrayDeque<Pair<String, String>>()
    private var autoSaveJob: Job? = null

    private var parentType: String = "CATEGORY"
    private var parentId: String = ""
    private var existingNote: NoteEntity? = null
    private var lastSavedTitle = ""
    private var lastSavedMarkup = ""
    private var lastSavedFontFamily = "SANS"
    private var lastSavedFontSizeScale = 1.0f
    private var initialCommittedTitle = ""
    private var initialCommittedMarkup = ""
    private var initialCommittedFontFamily = "SANS"
    private var initialCommittedFontSizeScale = 1.0f
    private var hasPendingCloudChanges = false

    fun loadNote(noteId: String?, parentType: String, parentId: String) {
        if (_state.value.isLoaded && _state.value.noteId == (noteId ?: _state.value.noteId)) return
        this.parentType = parentType
        this.parentId = parentId
        viewModelScope.launch {
            if (noteId != null) {
                val loaded = db.noteDao().getById(noteId)
                if (loaded != null) {
                    existingNote = loaded
                    val decoded = RichNoteParser.decode(loaded.bodyJson)
                    val markup = RichNoteParser.toMarkup(decoded)
                    val loadedFont = decoded.fontFamily.ifBlank { "SANS" }
                    val loadedScale = decoded.fontSizeScale.coerceIn(0.8f, 1.5f)
                    lastSavedTitle = loaded.title
                    lastSavedMarkup = markup
                    lastSavedFontFamily = loadedFont
                    lastSavedFontSizeScale = loadedScale
                    initialCommittedTitle = loaded.title
                    initialCommittedMarkup = markup
                    initialCommittedFontFamily = loadedFont
                    initialCommittedFontSizeScale = loadedScale
                    hasPendingCloudChanges = false
                    _state.value = NoteEditorUiState(
                        noteId = loaded.id,
                        title = loaded.title,
                        bodyMarkup = markup,
                        fontFamily = loadedFont,
                        fontSizeScale = loadedScale,
                        localSaveStatus = LocalSaveStatus.SAVED,
                        cloudSyncState = runCatching { SyncState.valueOf(loaded.syncState) }.getOrDefault(SyncState.PENDING),
                        isLoaded = true
                    )
                    return@launch
                }
            }
            val newId = UUID.randomUUID().toString()
            _state.value = NoteEditorUiState(
                noteId = newId,
                title = "",
                bodyMarkup = "",
                localSaveStatus = LocalSaveStatus.IDLE,
                cloudSyncState = SyncState.PENDING,
                isLoaded = true
            )
        }
    }

    fun onTitleChanged(newTitle: String) {
        pushUndoSnapshot()
        _state.value = _state.value.copy(
            title = newTitle,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty()
        )
        scheduleAutoSave()
    }

    fun onBodyChanged(newMarkup: String) {
        pushUndoSnapshot()
        _state.value = _state.value.copy(
            bodyMarkup = newMarkup,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty()
        )
        scheduleAutoSave()
    }

    fun updateFontFamily(family: String) {
        val normalized = family.uppercase().takeIf { it in setOf("SANS", "SERIF", "MONO") } ?: "SANS"
        if (_state.value.fontFamily == normalized) return
        _state.value = _state.value.copy(fontFamily = normalized)
        scheduleAutoSave()
    }

    fun updateFontSizeScale(scale: Float) {
        val clamped = scale.coerceIn(0.8f, 1.5f)
        if (_state.value.fontSizeScale == clamped) return
        _state.value = _state.value.copy(fontSizeScale = clamped)
        scheduleAutoSave()
    }

    fun insertSnippet(snippet: String) {
        val current = _state.value.bodyMarkup
        val updated = if (current.isBlank()) snippet else "$current\n$snippet"
        onBodyChanged(updated)
    }

    fun insertImageFromUri(
        context: Context,
        uri: Uri,
        onImageMarkdown: ((String) -> Unit)? = null
    ) {
        viewModelScope.launch {
            runCatching {
                val dir = File(context.filesDir, "note_images").apply { mkdirs() }
                val dest = File(dir, "img_${System.currentTimeMillis()}.jpg")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output -> input.copyTo(output) }
                }
                val markdown = "![Image](${dest.absolutePath})"
                if (onImageMarkdown != null) {
                    onImageMarkdown(markdown)
                } else {
                    insertSnippet(markdown)
                }
            }
        }
    }

    fun saveAudioMemoToVault(
        audioFile: File,
        durationSeconds: Int,
        isBn: Boolean,
        onDone: (snippet: String, savedFile: File) -> Unit
    ) {
        viewModelScope.launch {
            val durLabel = formatDurationSeconds(durationSeconds)
            val labelPrefix = if (isBn) "🎙️ ভয়েস মেমো ($durLabel)" else "🎙️ Voice Memo ($durLabel)"
            runCatching {
                val pType = if (parentType.equals("TASK", ignoreCase = true)) ParentType.TASK else ParentType.CATEGORY
                val pNum: Int
                val pName: String
                if (pType == ParentType.TASK) {
                    val t = db.taskDao().getById(parentId)
                    pNum = 0
                    pName = t?.title ?: "Task"
                } else {
                    val c = db.categoryDao().getById(parentId)
                    pNum = c?.number ?: 0
                    pName = c?.name ?: "Category"
                }
                if (parentId.isNotBlank()) {
                    val res = container.fileVaultManager.importFileFromUri(
                        uri = Uri.fromFile(audioFile),
                        parentType = pType,
                        parentId = parentId,
                        parentNumber = pNum,
                        parentName = pName,
                        customUserBaseName = audioFile.nameWithoutExtension
                    )
                    res.onSuccess { container.triggerBackgroundSyncIfConnected() }
                }
            }
            onDone("$labelPrefix — ${audioFile.name}", audioFile)
        }
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(_state.value.title to _state.value.bodyMarkup)
        _state.value = _state.value.copy(
            title = prev.first,
            bodyMarkup = prev.second,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty()
        )
        scheduleAutoSave()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(_state.value.title to _state.value.bodyMarkup)
        _state.value = _state.value.copy(
            title = next.first,
            bodyMarkup = next.second,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty()
        )
        scheduleAutoSave()
    }

    private fun pushUndoSnapshot() {
        val cur = _state.value.title to _state.value.bodyMarkup
        if (undoStack.lastOrNull() != cur) {
            undoStack.addLast(cur)
            if (undoStack.size > 40) undoStack.removeFirst()
            redoStack.clear()
        }
    }

    private fun scheduleAutoSave() {
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            delay(1500)
            // Typing only persists a local Room draft; cloud sync happens only on explicit Save or Exit.
            saveNowInternal(enqueueCloud = false, createVersion = false)
        }
    }

    fun saveNow(enqueueCloud: Boolean = true, onComplete: (Boolean) -> Unit = {}) {
        autoSaveJob?.cancel()
        viewModelScope.launch {
            val ok = saveNowInternal(enqueueCloud = enqueueCloud, createVersion = enqueueCloud)
            if (ok && enqueueCloud && hasPendingCloudChanges) {
                hasPendingCloudChanges = false
                container.triggerBackgroundSyncIfConnected()
            }
            onComplete(ok)
        }
    }

    private suspend fun saveNowInternal(enqueueCloud: Boolean, createVersion: Boolean): Boolean {
        val cur = _state.value
        if (cur.title.isBlank() && cur.bodyMarkup.isBlank() && existingNote == null) {
            return true
        }
        val changedSinceLastLocal = cur.title != lastSavedTitle ||
            cur.bodyMarkup != lastSavedMarkup ||
            cur.fontFamily != lastSavedFontFamily ||
            cur.fontSizeScale != lastSavedFontSizeScale
        val changedSinceOpen = cur.title != initialCommittedTitle ||
            cur.bodyMarkup != initialCommittedMarkup ||
            cur.fontFamily != initialCommittedFontFamily ||
            cur.fontSizeScale != initialCommittedFontSizeScale
        if (!changedSinceLastLocal && !(enqueueCloud && hasPendingCloudChanges)) {
            if (enqueueCloud) {
                _state.value = cur.copy(localSaveStatus = LocalSaveStatus.SAVED)
            }
            return true
        }

        _state.value = cur.copy(localSaveStatus = LocalSaveStatus.SAVING)
        return try {
            val now = System.currentTimeMillis()
            val doc = RichNoteParser.fromMarkup(cur.bodyMarkup).copy(
                fontFamily = cur.fontFamily,
                fontSizeScale = cur.fontSizeScale
            )
            val bodyJson = RichNoteParser.encode(doc)
            val preview = RichNoteParser.toPlainPreview(doc)
            val checksum = container.cryptoManager.sha256Hex("${cur.title}|$bodyJson".toByteArray())

            val prev = existingNote
            val entity = if (prev == null) {
                NoteEntity(
                    id = cur.noteId,
                    parentType = parentType,
                    parentId = parentId,
                    title = cur.title.trim(),
                    bodyJson = bodyJson,
                    plainTextPreview = preview,
                    createdAt = now,
                    updatedAt = now,
                    version = 1,
                    syncState = SyncState.PENDING.name,
                    localSaveState = "SAVED",
                    checksum = checksum
                )
            } else {
                if (createVersion && changedSinceOpen) {
                    db.versionHistoryDao().insert(
                        VersionHistoryEntity(
                            id = UUID.randomUUID().toString(),
                            entityType = "NOTE",
                            entityId = prev.id,
                            title = prev.title,
                            snapshotJson = json.encodeToString(prev),
                            version = prev.version,
                            modifiedAt = prev.updatedAt,
                            deviceName = android.os.Build.MODEL
                        )
                    )
                }
                prev.copy(
                    title = cur.title.trim(),
                    bodyJson = bodyJson,
                    plainTextPreview = preview,
                    updatedAt = now,
                    version = if (createVersion && changedSinceOpen) prev.version + 1 else prev.version,
                    syncState = SyncState.PENDING.name,
                    localSaveState = "SAVED",
                    checksum = checksum
                )
            }

            // Local Room persistence confirmed BEFORE updating Saved state
            db.noteDao().upsert(entity)
            existingNote = entity
            lastSavedTitle = cur.title
            lastSavedMarkup = cur.bodyMarkup
            lastSavedFontFamily = cur.fontFamily
            lastSavedFontSizeScale = cur.fontSizeScale
            if (changedSinceOpen) {
                hasPendingCloudChanges = true
            }

            if (enqueueCloud && hasPendingCloudChanges) {
                initialCommittedTitle = cur.title
                initialCommittedMarkup = cur.bodyMarkup
                initialCommittedFontFamily = cur.fontFamily
                initialCommittedFontSizeScale = cur.fontSizeScale
                db.syncQueueDao().enqueue(
                    SyncQueueEntity(
                        id = UUID.randomUUID().toString(),
                        entityType = "NOTE",
                        entityId = entity.id,
                        operation = "UPSERT",
                        idempotencyKey = "note-${entity.id}-v${entity.version}-$now",
                        createdAt = now,
                        updatedAt = now
                    )
                )
            }

            _state.value = _state.value.copy(
                localSaveStatus = if (enqueueCloud) LocalSaveStatus.SAVED else LocalSaveStatus.DRAFT_SAVED,
                cloudSyncState = SyncState.PENDING
            )
            true
        } catch (_: Exception) {
            _state.value = _state.value.copy(localSaveStatus = LocalSaveStatus.SAVE_FAILED)
            false
        }
    }

    fun hasUnsavedEdits(): Boolean {
        val cur = _state.value
        return cur.title != lastSavedTitle ||
            cur.bodyMarkup != lastSavedMarkup ||
            cur.fontFamily != lastSavedFontFamily ||
            cur.fontSizeScale != lastSavedFontSizeScale
    }
}
