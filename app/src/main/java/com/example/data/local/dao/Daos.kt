package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.entity.*
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories WHERE deletedAt IS NULL ORDER BY number ASC")
    fun observeActive(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeDeleted(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE deletedAt IS NULL")
    suspend fun getAllActiveSync(): List<CategoryEntity>

    @Query("SELECT * FROM categories")
    suspend fun getAllIncludingDeletedSync(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): CategoryEntity?

    @Query("SELECT COALESCE(MAX(number), 0) FROM categories")
    suspend fun getMaxNumber(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(category: CategoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(categories: List<CategoryEntity>)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun hardDelete(id: String)

    @Query("DELETE FROM categories WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeDeletedBefore(cutoff: Long)

    @Query("DELETE FROM categories")
    suspend fun clearAll()
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks WHERE deletedAt IS NULL ORDER BY createdAt DESC")
    fun observeActive(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeDeleted(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE deletedAt IS NULL")
    suspend fun getAllActiveSync(): List<TaskEntity>

    @Query("SELECT * FROM tasks")
    suspend fun getAllIncludingDeletedSync(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TaskEntity?

    @Query("SELECT * FROM tasks WHERE deletedAt IS NULL AND reminderEnabled = 1 AND reminderAt IS NOT NULL")
    suspend fun getTasksWithReminders(): List<TaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: TaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tasks: List<TaskEntity>)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun hardDelete(id: String)

    @Query("DELETE FROM tasks WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeDeletedBefore(cutoff: Long)

    @Query("DELETE FROM tasks")
    suspend fun clearAll()
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes WHERE deletedAt IS NULL AND parentType = :parentType AND parentId = :parentId ORDER BY createdAt DESC")
    fun observeForParent(parentType: String, parentId: String): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE deletedAt IS NULL ORDER BY updatedAt DESC")
    fun observeAllActive(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeDeleted(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes")
    suspend fun getAllIncludingDeletedSync(): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE deletedAt IS NULL")
    suspend fun getAllActiveSync(): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): NoteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(note: NoteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(notes: List<NoteEntity>)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun hardDelete(id: String)

    @Query("DELETE FROM notes WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeDeletedBefore(cutoff: Long)

    @Query("DELETE FROM notes")
    suspend fun clearAll()
}

@Dao
interface VaultFileDao {
    @Query("SELECT * FROM vault_files WHERE deletedAt IS NULL AND parentType = :parentType AND parentId = :parentId ORDER BY createdAt DESC")
    fun observeForParent(parentType: String, parentId: String): Flow<List<VaultFileEntity>>

    @Query("SELECT * FROM vault_files WHERE deletedAt IS NULL AND parentType = :parentType AND parentId = :parentId ORDER BY createdAt DESC")
    suspend fun getForParentSync(parentType: String, parentId: String): List<VaultFileEntity>

    @Query("SELECT * FROM vault_files WHERE deletedAt IS NULL ORDER BY updatedAt DESC")
    fun observeAllActive(): Flow<List<VaultFileEntity>>

    @Query("SELECT * FROM vault_files WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeDeleted(): Flow<List<VaultFileEntity>>

    @Query("SELECT * FROM vault_files")
    suspend fun getAllIncludingDeletedSync(): List<VaultFileEntity>

    @Query("SELECT * FROM vault_files WHERE deletedAt IS NULL")
    suspend fun getAllActiveSync(): List<VaultFileEntity>

    @Query("SELECT * FROM vault_files WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): VaultFileEntity?

    @Query("SELECT * FROM vault_files WHERE driveFileId = :driveFileId LIMIT 1")
    suspend fun getByDriveFileId(driveFileId: String): VaultFileEntity?

    @Query("SELECT COALESCE(MAX(serialNumber), 0) FROM vault_files WHERE parentId = :parentId AND LOWER(userBaseName) = LOWER(:baseName)")
    suspend fun getMaxSerialForBase(parentId: String, baseName: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(file: VaultFileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(files: List<VaultFileEntity>)

    @Query("DELETE FROM vault_files WHERE id = :id")
    suspend fun hardDelete(id: String)

    @Query("DELETE FROM vault_files WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeDeletedBefore(cutoff: Long)

    @Query("DELETE FROM vault_files")
    suspend fun clearAll()
}

@Dao
interface SyncQueueDao {
    @Query("SELECT * FROM sync_queue ORDER BY createdAt ASC")
    fun observeQueue(): Flow<List<SyncQueueEntity>>

    @Query("SELECT * FROM sync_queue WHERE status != 'SYNCED' ORDER BY createdAt ASC")
    suspend fun getPendingItems(): List<SyncQueueEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(item: SyncQueueEntity)

    @Query("DELETE FROM sync_queue WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM sync_queue WHERE entityId = :entityId")
    suspend fun deleteByEntityId(entityId: String)

    @Query("DELETE FROM sync_queue")
    suspend fun clearAll()
}

@Dao
interface ConflictDao {
    @Query("SELECT * FROM conflicts WHERE resolved = 0 ORDER BY createdAt DESC")
    fun observeUnresolved(): Flow<List<ConflictEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(conflict: ConflictEntity)

    @Query("UPDATE conflicts SET resolved = 1 WHERE id = :id")
    suspend fun markResolved(id: String)

    @Query("DELETE FROM conflicts")
    suspend fun clearAll()
}

@Dao
interface BackupMetadataDao {
    @Query("SELECT * FROM backup_metadata ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BackupMetadataEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: BackupMetadataEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<BackupMetadataEntity>)
}

@Dao
interface VersionHistoryDao {
    @Query("SELECT * FROM version_history WHERE entityType = :entityType AND entityId = :entityId ORDER BY version DESC")
    fun observeForEntity(entityType: String, entityId: String): Flow<List<VersionHistoryEntity>>

    @Query("SELECT * FROM version_history ORDER BY modifiedAt DESC LIMIT 200")
    fun observeRecent(): Flow<List<VersionHistoryEntity>>

    @Query("SELECT * FROM version_history")
    suspend fun getAllSync(): List<VersionHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: VersionHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entries: List<VersionHistoryEntity>)
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM app_notifications ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AppNotificationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(notification: AppNotificationEntity)

    @Query("UPDATE app_notifications SET isRead = 1 WHERE id = :id")
    suspend fun markRead(id: String)

    @Query("UPDATE app_notifications SET isRead = 1")
    suspend fun markAllRead()
}

@Dao
interface ErrorLogDao {
    @Query("SELECT * FROM error_logs ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ErrorLogEntity>>

    @Query("SELECT * FROM error_logs ORDER BY createdAt DESC")
    suspend fun getAllSync(): List<ErrorLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: ErrorLogEntity)

    @Query("DELETE FROM error_logs WHERE createdAt < :cutoff")
    suspend fun purgeOlderThan(cutoff: Long)

    @Query("DELETE FROM error_logs")
    suspend fun clearAll()
}
