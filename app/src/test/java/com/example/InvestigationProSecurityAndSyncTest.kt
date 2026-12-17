package com.example

import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.backup.BackupManager
import com.example.data.backup.RestoreMode
import com.example.data.drive.DriveApiClient
import com.example.data.drive.EncryptedBackupPackage
import com.example.data.drive.SharedDataSnapshot
import com.example.data.files.FileVaultManager
import com.example.data.local.AppDatabase
import com.example.data.local.entity.CategoryEntity
import com.example.core.AppContainer
import com.example.data.local.entity.ParentType
import com.example.data.preferences.AppPreferences
import com.example.security.CryptoManager
import com.example.ui.viewmodel.LocalSaveStatus
import com.example.ui.viewmodel.NoteEditorViewModel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Duration
import javax.crypto.AEADBadTagException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InvestigationProSecurityAndSyncTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var crypto: CryptoManager
    private lateinit var prefs: AppPreferences
    private lateinit var driveApi: DriveApiClient
    private lateinit var backupManager: BackupManager
    private lateinit var fileVault: FileVaultManager
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        crypto = CryptoManager()
        prefs = AppPreferences(context, crypto)
        driveApi = DriveApiClient(context, prefs, OkHttpClient())
        backupManager = BackupManager(context, db, prefs, crypto, driveApi)
        fileVault = FileVaultManager(context, db, driveApi, crypto)
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `pin hashing verifies correct pin and rejects wrong pin`() {
        val (hash, salt) = crypto.hashPin("4829".toCharArray())
        assertTrue(crypto.verifyPin("4829".toCharArray(), hash, salt))
        assertFalse(crypto.verifyPin("1234".toCharArray(), hash, salt))
        assertFalse(hash.contains("4829"))
    }

    @Test
    fun `backup encryption decrypts with valid passphrase and rejects wrong passphrase`() {
        val dek = crypto.generateDek()
        val env = crypto.wrapDekWithPassphrase(dek, "StrongInvestigationPass!2026".toCharArray(), 1)
        val payload = "Sensitive Investigation Snapshot".toByteArray(Charsets.UTF_8)
        val blob = crypto.encryptWithDek(payload, dek)

        val unwrapped = crypto.unwrapDekWithPassphrase(env, "StrongInvestigationPass!2026".toCharArray())
        val decrypted = crypto.decryptWithDek(blob, unwrapped)
        assertArrayEquals(payload, decrypted)

        assertThrows(AEADBadTagException::class.java) {
            crypto.unwrapDekWithPassphrase(env, "WrongPassphrase".toCharArray())
        }
    }

    @Test
    fun `corrupted backup ciphertext or checksum is rejected`() {
        val dek = crypto.generateDek()
        val blob = crypto.encryptWithDek("Original Data".toByteArray(), dek)
        val tampered = blob.copy(plaintextSha256 = "0000000000000000")
        assertThrows(SecurityException::class.java) {
            crypto.decryptWithDek(tampered, dek)
        }
    }

    @Test
    fun `key rotation preserves backward compatibility for old and new backups`() {
        val dek = crypto.generateDek()
        val envV1 = crypto.wrapDekWithPassphrase(dek, "OldSecret123!".toCharArray(), 1)
        val rotated = crypto.rotateEnvelopes(listOf(envV1), "OldSecret123!".toCharArray(), "NewSecret456!".toCharArray())

        val v1Rotated = rotated.first { it.keyVersion == 1 }
        val v2Rotated = rotated.first { it.keyVersion == 2 }
        assertArrayEquals(dek, crypto.unwrapDekWithPassphrase(v1Rotated, "NewSecret456!".toCharArray()))
        assertArrayEquals(dek, crypto.unwrapDekWithPassphrase(v2Rotated, "NewSecret456!".toCharArray()))
    }

    @Test
    fun `failed restore leaves existing Room data completely untouched`() = runBlocking {
        val existingCat = CategoryEntity(
            id = "cat-1",
            number = 1,
            name = "তদন্ত",
            createdAt = 1000L,
            updatedAt = 1000L
        )
        db.categoryDao().upsert(existingCat)

        val dek = crypto.generateDek()
        val env = crypto.wrapDekWithPassphrase(dek, "CorrectPass99!".toCharArray(), 1)
        val snap = SharedDataSnapshot(deviceId = "d1", updatedAt = 2000L, categories = emptyList())
        val blob = crypto.encryptWithDek(json.encodeToString(snap).toByteArray(), dek)
        val pkg = EncryptedBackupPackage(
            backupId = "b1",
            backupName = "test.enc.json",
            createdAt = 2000L,
            deviceId = "d1",
            deviceName = "Pixel",
            keyVersion = 1,
            keyEnvelopes = listOf(env),
            recordCount = 0,
            categoriesCount = 0,
            tasksCount = 0,
            notesCount = 0,
            filesCount = 0,
            encryptedBlob = blob
        )

        val res = backupManager.decryptAndApplyPackage(pkg, "WrongPass!".toCharArray(), RestoreMode.REPLACE)
        assertTrue(res.isFailure)

        val remaining = db.categoryDao().getAllActiveSync()
        assertEquals(1, remaining.size)
        assertEquals("তদন্ত", remaining.first().name)
    }

    @Test
    fun `file naming follows parentNumber-parentName-base-serial-extension pattern`() {
        val storageName = fileVault.buildStorageName(5, "ভর্তা", "FIR", 1, "pdf")
        assertEquals("05-ভর্তা-FIR-01.pdf", storageName)
    }

    @Test
    fun `camera photo import stores jpg in vault and queues upload while cleaning temp file`() = runBlocking {
        val tempPhoto = File(context.cacheDir, "temp_cam_test.jpg")
        tempPhoto.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3))

        val res = fileVault.importCameraPhoto(
            tempFile = tempPhoto,
            parentType = ParentType.CATEGORY,
            parentId = "cat-cam-1",
            parentNumber = 3,
            parentName = "তদন্ত",
            customUserBaseName = "SpotPhoto"
        )
        assertTrue(res.isSuccess)
        val saved = res.getOrThrow()
        assertEquals("03-তদন্ত-SpotPhoto-01.jpg", saved.storageName)
        assertEquals("image/jpeg", saved.mimeType)
        assertFalse(tempPhoto.exists())
        assertTrue(File(saved.localPath!!).exists())
        assertTrue(db.syncQueueDao().getPendingItems().any { it.entityId == saved.id && it.operation == "UPLOAD_FILE" })
    }

    @Test
    fun `note editor typing does not enqueue cloud sync until explicit saveNow`() = runBlocking {
        val container = AppContainer(context)
        val vm = NoteEditorViewModel(container)
        vm.loadNote(null, ParentType.CATEGORY.name, "cat-note-1")
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        vm.onTitleChanged("Draft Title")
        vm.onBodyChanged("Typing letter by letter")

        val draftDeadline = System.currentTimeMillis() + 5000L
        while (vm.state.value.localSaveStatus != LocalSaveStatus.DRAFT_SAVED && System.currentTimeMillis() < draftDeadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250))
            Thread.sleep(50)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }

        assertEquals(LocalSaveStatus.DRAFT_SAVED, vm.state.value.localSaveStatus)
        assertTrue(container.db.syncQueueDao().getPendingItems().none { it.entityType == "NOTE" && it.entityId == vm.state.value.noteId })

        var completed = false
        vm.saveNow(enqueueCloud = true) { completed = it }
        val saveDeadline = System.currentTimeMillis() + 5000L
        while (!completed && System.currentTimeMillis() < saveDeadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(50)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }

        assertTrue(completed)
        assertEquals(LocalSaveStatus.SAVED, vm.state.value.localSaveStatus)
        assertTrue(container.db.syncQueueDao().getPendingItems().any { it.entityType == "NOTE" && it.entityId == vm.state.value.noteId })
    }
}
