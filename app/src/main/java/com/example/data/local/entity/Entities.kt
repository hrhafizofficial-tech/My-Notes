package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

enum class SyncState {
    PENDING,
    SYNCED,
    FAILED,
    CONFLICT
}

enum class ParentType {
    CATEGORY,
    TASK
}

enum class TaskStatus {
    NOT_STARTED,
    IN_PROGRESS,
    PENDING,
    COMPLETED
}

enum class FileStorageStatus {
    LOCAL,
    CLOUD_ONLY,
    CACHED
}

enum class FileUploadStatus {
    PENDING,
    UPLOADING,
    SYNCED,
    FAILED
}

@Serializable
@Entity(
    tableName = "categories",
    indices = [Index("deletedAt"), Index("number")]
)
data class CategoryEntity(
    @PrimaryKey val id: String,
    val number: Int,
    val name: String,
    val description: String = "",
    val iconName: String = "Folder",
    val colorHex: Long = 0xFF1565C0,
    val driveFolderId: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val version: Int = 1,
    val syncState: String = SyncState.PENDING.name,
    val checksum: String = ""
)

@Serializable
@Entity(
    tableName = "tasks",
    indices = [Index("categoryId"), Index("deletedAt"), Index("status")]
)
data class TaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String = "",
    val startDate: Long,
    val deadline: Long? = null,
    val categoryId: String? = null,
    val status: String = TaskStatus.NOT_STARTED.name,
    val reminderEnabled: Boolean = false,
    val reminderAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val version: Int = 1,
    val syncState: String = SyncState.PENDING.name,
    val checksum: String = ""
)

@Serializable
@Entity(
    tableName = "notes",
    indices = [Index("parentType", "parentId"), Index("deletedAt")]
)
data class NoteEntity(
    @PrimaryKey val id: String,
    val parentType: String,
    val parentId: String,
    val title: String,
    val bodyJson: String,
    val plainTextPreview: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val version: Int = 1,
    val syncState: String = SyncState.PENDING.name,
    val localSaveState: String = "SAVED",
    val checksum: String = ""
)

@Serializable
@Entity(
    tableName = "vault_files",
    indices = [Index("parentType", "parentId"), Index("deletedAt"), Index("driveFileId")]
)
data class VaultFileEntity(
    @PrimaryKey val id: String,
    val parentType: String,
    val parentId: String,
    val parentNumber: Int,
    val parentName: String,
    val userBaseName: String,
    val serialNumber: Int,
    val originalFilename: String,
    val displayName: String,
    val storageName: String,
    val description: String = "",
    val extension: String,
    val mimeType: String,
    val sizeBytes: Long,
    val localPath: String? = null,
    val driveFileId: String? = null,
    val driveParentId: String? = null,
    val storageStatus: String = FileStorageStatus.LOCAL.name,
    val uploadStatus: String = FileUploadStatus.PENDING.name,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val version: Int = 1,
    val sha256Hash: String = ""
)

@Serializable
@Entity(tableName = "sync_queue")
data class SyncQueueEntity(
    @PrimaryKey val id: String,
    val entityType: String,
    val entityId: String,
    val operation: String,
    val payloadJson: String = "",
    val idempotencyKey: String,
    val retryCount: Int = 0,
    val lastError: String? = null,
    val status: String = "PENDING",
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
@Entity(tableName = "conflicts")
data class ConflictEntity(
    @PrimaryKey val id: String,
    val entityType: String,
    val entityId: String,
    val title: String,
    val localJson: String,
    val remoteJson: String,
    val localUpdatedAt: Long,
    val remoteUpdatedAt: Long,
    val createdAt: Long,
    val resolved: Boolean = false
)

@Serializable
@Entity(tableName = "backup_metadata")
data class BackupMetadataEntity(
    @PrimaryKey val id: String,
    val backupName: String,
    val driveFileId: String? = null,
    val deviceName: String,
    val createdAt: Long,
    val sizeBytes: Long,
    val recordCount: Int,
    val keyVersion: Int = 1,
    val checksum: String,
    val encrypted: Boolean = true
)

@Serializable
@Entity(
    tableName = "version_history",
    indices = [Index("entityType", "entityId")]
)
data class VersionHistoryEntity(
    @PrimaryKey val id: String,
    val entityType: String,
    val entityId: String,
    val title: String,
    val snapshotJson: String,
    val version: Int,
    val modifiedAt: Long,
    val deviceName: String
)

@Serializable
@Entity(tableName = "app_notifications")
data class AppNotificationEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val title: String,
    val message: String,
    val type: String,
    val isRead: Boolean = false,
    val createdAt: Long
)

@Serializable
@Entity(tableName = "error_logs")
data class ErrorLogEntity(
    @PrimaryKey val id: String,
    val level: String,
    val category: String,
    val message: String,
    val details: String = "",
    val createdAt: Long
)
