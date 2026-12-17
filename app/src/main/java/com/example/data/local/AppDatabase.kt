package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.local.dao.*
import com.example.data.local.entity.*

@Database(
    entities = [
        CategoryEntity::class,
        TaskEntity::class,
        NoteEntity::class,
        VaultFileEntity::class,
        SyncQueueEntity::class,
        ConflictEntity::class,
        BackupMetadataEntity::class,
        VersionHistoryEntity::class,
        AppNotificationEntity::class,
        ErrorLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun taskDao(): TaskDao
    abstract fun noteDao(): NoteDao
    abstract fun vaultFileDao(): VaultFileDao
    abstract fun syncQueueDao(): SyncQueueDao
    abstract fun conflictDao(): ConflictDao
    abstract fun backupMetadataDao(): BackupMetadataDao
    abstract fun versionHistoryDao(): VersionHistoryDao
    abstract fun notificationDao(): NotificationDao
    abstract fun errorLogDao(): ErrorLogDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "investigation_pro.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
