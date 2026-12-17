package com.example.data.drive

import com.example.data.local.entity.*
import com.example.security.EncryptedBlob
import com.example.security.KeyEnvelope
import kotlinx.serialization.Serializable

@Serializable
data class SharedSettingsPayload(
    val themePreset: String = "OCEAN_BLUE",
    val customColorHex: Long = 0xFF1565C0,
    val appearanceMode: String = "SYSTEM",
    val iconStyle: String = "FILLED",
    val language: String = "BN",
    val updatedAt: Long = 0L
)

@Serializable
data class SharedDataSnapshot(
    val schemaVersion: Int = 1,
    val revision: Long = 1L,
    val deviceId: String,
    val updatedAt: Long,
    val categories: List<CategoryEntity> = emptyList(),
    val tasks: List<TaskEntity> = emptyList(),
    val notes: List<NoteEntity> = emptyList(),
    val files: List<VaultFileEntity> = emptyList(),
    val versionHistory: List<VersionHistoryEntity> = emptyList(),
    val settings: SharedSettingsPayload? = null
)

@Serializable
data class ManifestFileEntry(
    val localId: String,
    val driveFileId: String,
    val driveParentId: String,
    val storageName: String,
    val displayName: String,
    val parentType: String,
    val parentId: String,
    val version: Int,
    val sha256Hash: String,
    val deletedAt: Long? = null,
    val updatedAt: Long
)

@Serializable
data class DriveManifest(
    val schemaVersion: Int = 1,
    val manifestRevision: Long = 1L,
    val updatedAt: Long,
    val updatedByDeviceId: String,
    val sharedDataFileId: String? = null,
    val sharedDataChecksum: String = "",
    val commitState: String = "COMMITTED",
    val fileEntries: Map<String, ManifestFileEntry> = emptyMap()
)

@Serializable
data class EncryptedBackupPackage(
    val formatVersion: Int = 1,
    val backupId: String,
    val backupName: String,
    val createdAt: Long,
    val deviceId: String,
    val deviceName: String,
    val keyVersion: Int,
    val keyEnvelopes: List<KeyEnvelope>,
    val recordCount: Int,
    val categoriesCount: Int,
    val tasksCount: Int,
    val notesCount: Int,
    val filesCount: Int,
    val encryptedBlob: EncryptedBlob
)

@Serializable
data class BackupPreviewInfo(
    val backupId: String,
    val driveFileId: String?,
    val backupName: String,
    val deviceName: String,
    val createdAt: Long,
    val sizeBytes: Long,
    val recordCount: Int,
    val keyVersion: Int,
    val encrypted: Boolean = true
)

sealed class DriveResult<out T> {
    data class Success<T>(val data: T) : DriveResult<T>()
    sealed class Error : DriveResult<Nothing>() {
        data object Offline : Error()
        data object AuthRequired : Error()
        data object QuotaExceeded : Error()
        data class ApiError(val code: Int, val message: String) : Error()
    }
}
