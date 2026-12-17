package com.example.data.backup

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.room.withTransaction
import com.example.data.drive.*
import com.example.data.local.AppDatabase
import com.example.data.local.entity.BackupMetadataEntity
import com.example.data.local.entity.VersionHistoryEntity
import com.example.data.preferences.AppPreferences
import com.example.security.CryptoManager
import com.example.security.KeyEnvelope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class RestoreMode {
    REPLACE,
    MERGE
}

class BackupManager(
    private val context: Context,
    private val db: AppDatabase,
    private val preferences: AppPreferences,
    private val cryptoManager: CryptoManager,
    private val driveApi: DriveApiClient
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun setupRecoveryPassphrase(passphrase: String): List<KeyEnvelope> {
        require(passphrase.length >= 8) { "Recovery passphrase must be at least 8 characters" }
        val chars = passphrase.toCharArray()
        val existingDek = preferences.getLocalDek()
        val dek = existingDek ?: cryptoManager.generateDek()
        return try {
            val existingRing = preferences.getKeyRing()
            val nextVersion = (existingRing.maxOfOrNull { it.keyVersion } ?: 0) + 1
            val envelope = cryptoManager.wrapDekWithPassphrase(dek, chars, nextVersion)
            val newRing = existingRing + envelope
            preferences.saveLocalDekAndKeyRing(dek, newRing)
            newRing
        } finally {
            Arrays.fill(chars, '\u0000')
            Arrays.fill(dek, 0.toByte())
        }
    }

    suspend fun rotateRecoveryPassphrase(oldPassphrase: String, newPassphrase: String): Boolean {
        require(newPassphrase.length >= 8) { "New passphrase must be at least 8 characters" }
        val oldChars = oldPassphrase.toCharArray()
        val newChars = newPassphrase.toCharArray()
        return try {
            val ring = preferences.getKeyRing()
            if (ring.isEmpty()) return false
            val rotated = cryptoManager.rotateEnvelopes(ring, oldChars, newChars)
            val dek = cryptoManager.unwrapDekWithPassphrase(rotated.last(), newChars)
            try {
                preferences.saveLocalDekAndKeyRing(dek, rotated)
            } finally {
                Arrays.fill(dek, 0.toByte())
            }
            true
        } catch (_: Exception) {
            false
        } finally {
            Arrays.fill(oldChars, '\u0000')
            Arrays.fill(newChars, '\u0000')
        }
    }

    suspend fun createEncryptedBackup(uploadToDrive: Boolean = true): Result<BackupMetadataEntity> = withContext(Dispatchers.IO) {
        val dek = preferences.getLocalDek()
            ?: return@withContext Result.failure(IllegalStateException("Set up a Recovery Passphrase first before creating an encrypted backup."))
        val ring = preferences.getKeyRing()
        if (ring.isEmpty()) {
            Arrays.fill(dek, 0.toByte())
            return@withContext Result.failure(IllegalStateException("Recovery key envelope missing."))
        }

        try {
            val now = System.currentTimeMillis()
            val deviceId = preferences.ensureDeviceId()
            val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
            val prefs = preferences.stateFlow.first()

            val categories = db.categoryDao().getAllIncludingDeletedSync()
            val tasks = db.taskDao().getAllIncludingDeletedSync()
            val notes = db.noteDao().getAllIncludingDeletedSync()
            val files = db.vaultFileDao().getAllIncludingDeletedSync()
            val history = db.versionHistoryDao().getAllSync()

            val snapshot = SharedDataSnapshot(
                schemaVersion = 1,
                revision = now,
                deviceId = deviceId,
                updatedAt = now,
                categories = categories,
                tasks = tasks,
                notes = notes,
                files = files,
                versionHistory = history,
                settings = SharedSettingsPayload(
                    themePreset = prefs.themePreset.name,
                    customColorHex = prefs.customColorHex,
                    appearanceMode = prefs.appearanceMode.name,
                    iconStyle = prefs.iconStyle.name,
                    language = prefs.language.name,
                    updatedAt = now
                )
            )
            val snapshotJson = json.encodeToString(snapshot)
            val encryptedBlob = cryptoManager.encryptWithDek(snapshotJson.toByteArray(Charsets.UTF_8), dek)

            val backupId = UUID.randomUUID().toString()
            val dateSlug = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date(now))
            val backupName = "MyNotes_Backup_$dateSlug.enc.json"
            val pkg = EncryptedBackupPackage(
                formatVersion = 1,
                backupId = backupId,
                backupName = backupName,
                createdAt = now,
                deviceId = deviceId,
                deviceName = deviceName,
                keyVersion = ring.maxOf { it.keyVersion },
                keyEnvelopes = ring,
                recordCount = categories.size + tasks.size + notes.size + files.size,
                categoriesCount = categories.size,
                tasksCount = tasks.size,
                notesCount = notes.size,
                filesCount = files.size,
                encryptedBlob = encryptedBlob
            )
            val pkgJson = json.encodeToString(pkg)
            val pkgBytes = pkgJson.toByteArray(Charsets.UTF_8)

            // Save local encrypted backup file
            val localBackupDir = File(context.filesDir, "local_backups").apply { mkdirs() }
            File(localBackupDir, backupName).writeBytes(pkgBytes)

            var driveFileId: String? = null
            if (uploadToDrive && prefs.driveConsentGranted && driveApi.isNetworkAvailable()) {
                val folders = driveApi.ensureFolderHierarchy()
                if (folders is DriveResult.Success) {
                    val up = driveApi.uploadJsonFile(
                        name = backupName,
                        parentId = folders.data.encryptedBackupsId,
                        jsonContent = pkgJson
                    )
                    if (up is DriveResult.Success) {
                        driveFileId = up.data.id
                    }
                }
            }

            val meta = BackupMetadataEntity(
                id = backupId,
                backupName = backupName,
                driveFileId = driveFileId,
                deviceName = deviceName,
                createdAt = now,
                sizeBytes = pkgBytes.size.toLong(),
                recordCount = pkg.recordCount,
                keyVersion = pkg.keyVersion,
                checksum = encryptedBlob.plaintextSha256,
                encrypted = true
            )
            db.backupMetadataDao().upsert(meta)
            preferences.recordBackupTimestamp(now)
            Result.success(meta)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            Arrays.fill(dek, 0.toByte())
        }
    }

    suspend fun discoverRemoteBackups(): DriveResult<List<BackupPreviewInfo>> = withContext(Dispatchers.IO) {
        val folders = when (val f = driveApi.ensureFolderHierarchy()) {
            is DriveResult.Success -> f.data
            is DriveResult.Error -> return@withContext f
        }
        val files = when (val l = driveApi.listFilesInFolder(folders.encryptedBackupsId)) {
            is DriveResult.Success -> l.data
            is DriveResult.Error -> return@withContext l
        }
        val previews = mutableListOf<BackupPreviewInfo>()
        for (file in files.filter { it.name.endsWith(".enc.json") }) {
            val text = (driveApi.downloadTextFile(file.id) as? DriveResult.Success)?.data ?: continue
            val pkg = runCatching { json.decodeFromString<EncryptedBackupPackage>(text) }.getOrNull() ?: continue
            previews.add(
                BackupPreviewInfo(
                    backupId = pkg.backupId,
                    driveFileId = file.id,
                    backupName = pkg.backupName,
                    deviceName = pkg.deviceName,
                    createdAt = pkg.createdAt,
                    sizeBytes = file.sizeBytes,
                    recordCount = pkg.recordCount,
                    keyVersion = pkg.keyVersion,
                    encrypted = true
                )
            )
        }
        DriveResult.Success(previews)
    }

    suspend fun listLocalBackups(): List<BackupPreviewInfo> = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "local_backups")
        if (!dir.exists()) return@withContext emptyList()
        dir.listFiles { f -> f.name.endsWith(".enc.json") }?.mapNotNull { file ->
            runCatching {
                val pkg = json.decodeFromString<EncryptedBackupPackage>(file.readText())
                BackupPreviewInfo(
                    backupId = pkg.backupId,
                    driveFileId = null,
                    backupName = pkg.backupName,
                    deviceName = pkg.deviceName,
                    createdAt = pkg.createdAt,
                    sizeBytes = file.length(),
                    recordCount = pkg.recordCount,
                    keyVersion = pkg.keyVersion,
                    encrypted = true
                )
            }.getOrNull()
        }?.sortedByDescending { it.createdAt } ?: emptyList()
    }

    fun getLocalBackupFile(backupName: String): File? {
        val safeName = File(backupName).name
        val f = File(File(context.filesDir, "local_backups"), safeName)
        return if (f.exists() && f.isFile) f else null
    }

    suspend fun importBackupFromUri(uri: Uri): Result<BackupPreviewInfo> = withContext(Dispatchers.IO) {
        try {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            } ?: return@withContext Result.failure(IllegalStateException("Unable to read selected backup file"))
            val pkg = json.decodeFromString<EncryptedBackupPackage>(raw)
            val localBackupDir = File(context.filesDir, "local_backups").apply { mkdirs() }
            val safeName = File(pkg.backupName).name.ifBlank { "Imported_Backup_${pkg.backupId}.enc.json" }
            val outFile = File(localBackupDir, safeName)
            outFile.writeText(raw, Charsets.UTF_8)
            Result.success(
                BackupPreviewInfo(
                    backupId = pkg.backupId,
                    driveFileId = null,
                    backupName = safeName,
                    deviceName = pkg.deviceName,
                    createdAt = pkg.createdAt,
                    sizeBytes = outFile.length(),
                    recordCount = pkg.recordCount,
                    keyVersion = pkg.keyVersion,
                    encrypted = true
                )
            )
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Invalid encrypted backup file: ${e.message}"))
        }
    }

    suspend fun restoreFromBackup(
        preview: BackupPreviewInfo,
        passphrase: String,
        mode: RestoreMode
    ): Result<Int> = withContext(Dispatchers.IO) {
        val chars = passphrase.toCharArray()
        try {
            val rawJson = if (preview.driveFileId != null) {
                when (val dl = driveApi.downloadTextFile(preview.driveFileId)) {
                    is DriveResult.Success -> dl.data
                    is DriveResult.Error -> return@withContext Result.failure(IllegalStateException("Could not download backup from Drive"))
                }
            } else {
                val f = File(File(context.filesDir, "local_backups"), preview.backupName)
                if (!f.exists()) return@withContext Result.failure(IllegalStateException("Local backup file not found"))
                f.readText()
            }

            val pkg = json.decodeFromString<EncryptedBackupPackage>(rawJson)
            return@withContext decryptAndApplyPackage(pkg, chars, mode)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            Arrays.fill(chars, '\u0000')
        }
    }

    suspend fun decryptAndApplyPackage(
        pkg: EncryptedBackupPackage,
        passphraseChars: CharArray,
        mode: RestoreMode
    ): Result<Int> {
        val envelope = pkg.keyEnvelopes.firstOrNull { it.keyVersion == pkg.keyVersion }
            ?: pkg.keyEnvelopes.maxByOrNull { it.keyVersion }
            ?: return Result.failure(SecurityException("No key envelope in backup"))

        val dek = try {
            cryptoManager.unwrapDekWithPassphrase(envelope, passphraseChars)
        } catch (_: Exception) {
            return Result.failure(SecurityException("Wrong Recovery Passphrase or invalid key envelope. Existing local data was not modified."))
        }

        val snapshot: SharedDataSnapshot = try {
            val plaintext = cryptoManager.decryptWithDek(pkg.encryptedBlob, dek)
            val parsed = json.decodeFromString<SharedDataSnapshot>(String(plaintext, Charsets.UTF_8))
            Arrays.fill(plaintext, 0.toByte())
            parsed
        } catch (e: Exception) {
            return Result.failure(SecurityException("Backup integrity check failed: ${e.message}. Existing local data was not modified."))
        } finally {
            Arrays.fill(dek, 0.toByte())
        }

        // Take local safety snapshot before modifying Room
        createSafetySnapshot()

        db.withTransaction {
            if (mode == RestoreMode.REPLACE) {
                db.categoryDao().clearAll()
                db.taskDao().clearAll()
                db.noteDao().clearAll()
                db.vaultFileDao().clearAll()
                db.categoryDao().upsertAll(snapshot.categories)
                db.taskDao().upsertAll(snapshot.tasks)
                db.noteDao().upsertAll(snapshot.notes)
                db.vaultFileDao().upsertAll(snapshot.files)
                db.versionHistoryDao().insertAll(snapshot.versionHistory)
            } else {
                // Merge: preserve latest modified version; archive replaced version in VersionHistory!
                snapshot.categories.forEach { incoming ->
                    val existing = db.categoryDao().getById(incoming.id)
                    if (existing == null) {
                        db.categoryDao().upsert(incoming)
                    } else if (incoming.updatedAt > existing.updatedAt) {
                        db.versionHistoryDao().insert(
                            VersionHistoryEntity(
                                id = UUID.randomUUID().toString(),
                                entityType = "CATEGORY",
                                entityId = existing.id,
                                title = existing.name,
                                snapshotJson = json.encodeToString(existing),
                                version = existing.version,
                                modifiedAt = existing.updatedAt,
                                deviceName = "Pre-Merge Local"
                            )
                        )
                        db.categoryDao().upsert(incoming)
                    }
                }
                snapshot.tasks.forEach { incoming ->
                    val existing = db.taskDao().getById(incoming.id)
                    if (existing == null) {
                        db.taskDao().upsert(incoming)
                    } else if (incoming.updatedAt > existing.updatedAt) {
                        db.versionHistoryDao().insert(
                            VersionHistoryEntity(
                                id = UUID.randomUUID().toString(),
                                entityType = "TASK",
                                entityId = existing.id,
                                title = existing.title,
                                snapshotJson = json.encodeToString(existing),
                                version = existing.version,
                                modifiedAt = existing.updatedAt,
                                deviceName = "Pre-Merge Local"
                            )
                        )
                        db.taskDao().upsert(incoming)
                    }
                }
                snapshot.notes.forEach { incoming ->
                    val existing = db.noteDao().getById(incoming.id)
                    if (existing == null) {
                        db.noteDao().upsert(incoming)
                    } else if (incoming.updatedAt > existing.updatedAt) {
                        db.versionHistoryDao().insert(
                            VersionHistoryEntity(
                                id = UUID.randomUUID().toString(),
                                entityType = "NOTE",
                                entityId = existing.id,
                                title = existing.title,
                                snapshotJson = json.encodeToString(existing),
                                version = existing.version,
                                modifiedAt = existing.updatedAt,
                                deviceName = "Pre-Merge Local"
                            )
                        )
                        db.noteDao().upsert(incoming)
                    }
                }
                snapshot.files.forEach { incoming ->
                    val existing = db.vaultFileDao().getById(incoming.id)
                    if (existing == null) {
                        db.vaultFileDao().upsert(incoming)
                    } else if (incoming.updatedAt > existing.updatedAt) {
                        db.vaultFileDao().upsert(incoming.copy(localPath = existing.localPath, storageStatus = existing.storageStatus))
                    }
                }
                db.versionHistoryDao().insertAll(snapshot.versionHistory)
            }
        }
        val restoredCount = snapshot.categories.size + snapshot.tasks.size + snapshot.notes.size + snapshot.files.size
        return Result.success(restoredCount)
    }

    private suspend fun createSafetySnapshot() {
        val safety = SharedDataSnapshot(
            schemaVersion = 1,
            revision = System.currentTimeMillis(),
            deviceId = preferences.ensureDeviceId(),
            updatedAt = System.currentTimeMillis(),
            categories = db.categoryDao().getAllIncludingDeletedSync(),
            tasks = db.taskDao().getAllIncludingDeletedSync(),
            notes = db.noteDao().getAllIncludingDeletedSync(),
            files = db.vaultFileDao().getAllIncludingDeletedSync(),
            versionHistory = db.versionHistoryDao().getAllSync()
        )
        val safetyFile = File(context.filesDir, "pre_restore_safety_snapshot.json")
        safetyFile.writeText(json.encodeToString(safety))
    }
}
