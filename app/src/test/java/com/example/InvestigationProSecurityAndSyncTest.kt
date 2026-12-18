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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.core.AppContainer
import com.example.data.drive.DriveAuthManager
import com.example.data.local.entity.ParentType
import com.example.data.preferences.AppPreferences
import com.example.security.CryptoManager
import com.example.ui.components.EditorLineKind
import com.example.ui.components.InlineStyleKind
import com.example.ui.components.RichEditorState
import com.example.ui.components.WysiwygListVisualTransformation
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

    @Test
    fun `wysiwyg editor toggles clean headers and inline styles without raw markdown symbols`() {
        var editor = RichEditorState.fromMarkup("Case Summary\nDetails", preserveCursorAtEnd = false)
            .copy(selection = TextRange(4))

        // Toggle H1 on line 0 -> text stays clean (no '# '), markup has '# '
        editor = editor.toggleLineKind(EditorLineKind.H1)
        assertEquals("Case Summary\nDetails", editor.text)
        assertEquals("# Case Summary\nDetails", editor.toMarkup())

        // Switch H1 -> H2 -> off
        editor = editor.toggleLineKind(EditorLineKind.H2)
        assertEquals("## Case Summary\nDetails", editor.toMarkup())
        editor = editor.toggleLineKind(EditorLineKind.H2)
        assertEquals("Case Summary\nDetails", editor.toMarkup())

        // Pressing Enter after a Heading starts a normal Paragraph on the next line
        editor = RichEditorState.fromMarkup("# Title")
            .applyTextFieldChange(TextFieldValue("Title\n", TextRange(6)))
        assertEquals(EditorLineKind.H1, editor.lines[0].kind)
        assertEquals(EditorLineKind.PARAGRAPH, editor.lines[1].kind)

        // Select text and toggle Bold + Italic without adding '**' or '_' into editable text
        editor = RichEditorState.fromMarkup("Important evidence note")
            .copy(selection = TextRange(10, 18))
            .toggleInlineStyle(InlineStyleKind.BOLD)
            .toggleInlineStyle(InlineStyleKind.ITALIC)
        assertEquals("Important evidence note", editor.text)
        assertEquals("Important **_evidence_** note", editor.toMarkup())

        // Re-parsing markup restores clean text and both inline spans seamlessly
        val reparsed = RichEditorState.fromMarkup(editor.toMarkup())
        assertEquals("Important evidence note", reparsed.text)
        assertTrue(reparsed.spans.any { it.kind == InlineStyleKind.BOLD && it.start == 10 && it.end == 18 })
        assertTrue(reparsed.spans.any { it.kind == InlineStyleKind.ITALIC && it.start == 10 && it.end == 18 })

        // Collapsed cursor typing with active Bold + Underline styles typed characters cleanly
        var typed = RichEditorState()
            .toggleInlineStyle(InlineStyleKind.BOLD)
            .toggleInlineStyle(InlineStyleKind.UNDERLINE)
        typed = typed.applyTextFieldChange(TextFieldValue("Hi", TextRange(2)))
        assertEquals("Hi", typed.text)
        assertEquals("**__Hi__**", typed.toMarkup())
    }

    @Test
    fun `wysiwyg lists auto continue numbered bullet checklist on enter and exit cleanly`() {
        // Start numbered list item 1
        var editor = RichEditorState().toggleLineKind(EditorLineKind.NUMBERED)
        assertEquals("1. ", editor.toMarkup())

        // Type first item, then press Enter -> second line becomes NUMBERED too (rendered as "2. ")
        editor = editor.applyTextFieldChange(TextFieldValue("First", TextRange(5)))
        editor = editor.applyTextFieldChange(TextFieldValue("First\n", TextRange(6)))
        assertEquals(listOf(EditorLineKind.NUMBERED, EditorLineKind.NUMBERED), editor.lines.map { it.kind })
        assertEquals("1. First\n2. ", editor.toMarkup())

        // Verify visual transformation renders "1. First\n2. " and OffsetMapping maps cleanly
        val vt = WysiwygListVisualTransformation(editor.lines, Color.Blue)
        val transformed = vt.filter(AnnotatedString(editor.text))
        assertEquals("1. First\n2. ", transformed.text.text)
        assertEquals(3, transformed.offsetMapping.originalToTransformed(0))
        assertEquals(12, transformed.offsetMapping.originalToTransformed(6))
        assertEquals(6, transformed.offsetMapping.transformedToOriginal(10))

        // Pressing Enter on the empty second list item exits the list to a clean Paragraph
        editor = editor.applyTextFieldChange(TextFieldValue("First\n\n", TextRange(7)))
        assertEquals(listOf(EditorLineKind.NUMBERED, EditorLineKind.PARAGRAPH), editor.lines.map { it.kind })
        assertEquals("1. First\n", editor.toMarkup())

        // Backspace at col 0 of a bullet item clears the bullet first instead of merging lines
        var bullet = RichEditorState.fromMarkup("- Alpha\n- Beta")
            .copy(selection = TextRange(6)) // col 0 of line 1 ("Beta")
        bullet = bullet.applyTextFieldChange(TextFieldValue("AlphaBeta", TextRange(5)))
        assertEquals("Alpha\nBeta", bullet.text)
        assertEquals(listOf(EditorLineKind.BULLET, EditorLineKind.PARAGRAPH), bullet.lines.map { it.kind })

        // Space shortcut "[] " converts line to unchecked checklist and Link keeps clean visible text
        var shortcut = RichEditorState().applyTextFieldChange(TextFieldValue("[] ", TextRange(3)))
        assertEquals(EditorLineKind.CHECKBOX, shortcut.lines[0].kind)
        assertEquals("- [ ] ", shortcut.toMarkup())
    }

    @Test
    fun `drive oauth unregistered error shows actionable package and sha1 details`() {
        val driveAuth = DriveAuthManager(context, prefs, OkHttpClient())
        val formatted = driveAuth.formatOAuthError(IllegalStateException("28442: unregistered on api console"))
        assertTrue(formatted.contains("3A:9D:1F:2D"))
        assertTrue(formatted.contains(context.packageName))
        assertTrue(formatted.contains("180764377127-ap25ln8j3obq16t37qhpag3tltnk36fv.apps.googleusercontent.com"))
    }
}
