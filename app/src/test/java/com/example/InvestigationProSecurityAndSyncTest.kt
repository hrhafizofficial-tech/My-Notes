package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.backup.BackupManager
import com.example.data.backup.RestoreMode
import com.example.data.drive.DriveApiClient
import com.example.data.drive.EncryptedBackupPackage
import com.example.data.drive.SharedDataSnapshot
import com.example.data.files.FileVaultManager
import com.example.data.files.NoteBundleManager
import com.example.data.local.AppDatabase
import com.example.data.local.entity.CategoryEntity
import com.example.data.local.entity.NoteEntity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.core.AppContainer
import com.example.data.drive.DriveAuthManager
import com.example.data.local.entity.ParentType
import com.example.data.local.entity.TaskEntity
import com.example.data.preferences.AppPreferences
import com.example.data.preferences.CategoryViewMode
import com.example.data.preferences.TaskViewMode
import com.example.security.CryptoManager
import com.example.ui.components.CategoryIcons
import com.example.ui.components.EditorLineKind
import com.example.ui.components.InlineStyleKind
import com.example.ui.components.RichEditorState
import com.example.ui.components.WysiwygListVisualTransformation
import com.example.ui.components.RichNoteBlock
import com.example.ui.components.RichNoteDocument
import com.example.ui.components.RichNoteParser
import com.example.ui.viewmodel.LocalSaveStatus
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.NoteEditorViewModel
import com.example.ui.viewmodel.ShareTargetMode
import kotlinx.coroutines.flow.first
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

    @Test
    fun `portable bundle export and smart auto import matches existing and creates missing categories with embedded images`() = runBlocking {
        val bundleManager = NoteBundleManager(context, db, fileVault, crypto)

        val imgDir = File(context.filesDir, "note_images").apply { mkdirs() }
        val localImg = File(imgDir, "evidence_bundle_test.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 5, 6, 7))
        }

        val catMatch = CategoryEntity("c1", 1, "তদন্ত", iconName = "Search", colorHex = 0xFF00796B, createdAt = 100L, updatedAt = 100L)
        val catNew = CategoryEntity("c2", 2, "আইন", iconName = "Gavel", colorHex = 0xFF142B4F, createdAt = 100L, updatedAt = 100L)
        db.categoryDao().upsertAll(listOf(catMatch, catNew))

        val doc1 = RichNoteDocument(
            listOf(
                RichNoteBlock("PARAGRAPH", "Spot inspection notes"),
                RichNoteBlock("IMAGE", text = "Evidence", url = localImg.absolutePath)
            )
        )
        val body1 = RichNoteParser.encode(doc1)
        val note1 = NoteEntity(
            id = "n1",
            parentType = ParentType.CATEGORY.name,
            parentId = catMatch.id,
            title = "Inspection 1",
            bodyJson = body1,
            plainTextPreview = RichNoteParser.toPlainPreview(doc1),
            createdAt = 100L,
            updatedAt = 200L
        )
        val doc2 = RichNoteDocument(listOf(RichNoteBlock("PARAGRAPH", "Section 302 reference")))
        val body2 = RichNoteParser.encode(doc2)
        val note2 = NoteEntity(
            id = "n2",
            parentType = ParentType.CATEGORY.name,
            parentId = catNew.id,
            title = "Law Memo",
            bodyJson = body2,
            plainTextPreview = RichNoteParser.toPlainPreview(doc2),
            createdAt = 100L,
            updatedAt = 200L
        )
        db.noteDao().upsertAll(listOf(note1, note2))

        val exportRes = bundleManager.exportNotesBundle(listOf(note1, note2), emptyList(), "TwoNotes")
        assertTrue(exportRes.isSuccess)
        val zipFile = exportRes.getOrThrow()
        assertTrue(zipFile.exists())

        // Simulate second phone: keep ONLY matching "তদন্ত" category with a different ID, remove "আইন" and notes + original image
        db.noteDao().clearAll()
        db.categoryDao().clearAll()
        localImg.delete()
        val phone2ExistingCat = CategoryEntity("phone2-cat-1", 1, "তদন্ত", iconName = "Search", colorHex = 0xFF00796B, createdAt = 500L, updatedAt = 500L)
        db.categoryDao().upsert(phone2ExistingCat)

        val zipUri = Uri.fromFile(zipFile)
        assertTrue(bundleManager.isPortableBundleUri(zipUri))
        val inspect = bundleManager.inspectBundleFromUri(zipUri).getOrThrow()
        assertTrue("তদন্ত" in inspect.matchedCategoryNames)
        assertTrue("আইন" in inspect.newCategoryNames)

        val importResult = bundleManager.importBundleFromUri(zipUri, overrideCategoryId = null).getOrThrow()
        assertEquals(2, importResult.importedNotesCount)
        assertEquals(1, importResult.createdCategoriesCount)
        assertEquals(1, importResult.matchedCategoriesCount)

        val activeCats = db.categoryDao().getAllActiveSync()
        assertEquals(2, activeCats.size)
        val autoCreatedLawCat = activeCats.first { it.name == "আইন" }
        assertEquals("Gavel", autoCreatedLawCat.iconName)

        val importedNote1 = db.noteDao().getAllActiveSync().first { it.title == "Inspection 1" }
        assertEquals(phone2ExistingCat.id, importedNote1.parentId)
        val extractedImgUrl = RichNoteParser.decode(importedNote1.bodyJson).blocks.first { it.type == "IMAGE" }.url
        assertTrue(File(extractedImgUrl).exists())

        val importedNote2 = db.noteDao().getAllActiveSync().first { it.title == "Law Memo" }
        assertEquals(autoCreatedLawCat.id, importedNote2.parentId)

        // Second import of identical bundle skips duplicates cleanly
        val repeatImport = bundleManager.importBundleFromUri(zipUri, overrideCategoryId = null).getOrThrow()
        assertEquals(0, repeatImport.importedNotesCount)
        assertEquals(2, repeatImport.skippedDuplicateNotesCount)
    }

    @Test
    fun `incoming share saves image to inbox and moves image into target note cleanly`() = runBlocking {
        val container = AppContainer(context)
        container.db.noteDao().clearAll()
        container.db.vaultFileDao().clearAll()
        container.db.categoryDao().clearAll()

        val targetCat = CategoryEntity("cat-dest", 1, "Case Files", createdAt = 100L, updatedAt = 100L)
        val targetNote = NoteEntity(
            id = "note-dest",
            parentType = ParentType.CATEGORY.name,
            parentId = targetCat.id,
            title = "Main Note",
            bodyJson = RichNoteParser.encode(RichNoteDocument(listOf(RichNoteBlock("PARAGRAPH", "Initial text")))),
            plainTextPreview = "Initial text",
            createdAt = 100L,
            updatedAt = 100L
        )
        container.db.categoryDao().upsert(targetCat)
        container.db.noteDao().upsert(targetNote)

        val sharedTemp = File(context.cacheDir, "gallery_shared_pic.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 9, 8, 7))
        }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, Uri.fromFile(sharedTemp))
        }

        val vm = MainViewModel(container)
        vm.handleIncomingIntent(shareIntent)

        val waitShareDeadline = System.currentTimeMillis() + 3000L
        while (vm.pendingShareRequest.value == null && System.currentTimeMillis() < waitShareDeadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(25)
        }
        val req = vm.pendingShareRequest.value
        assertNotNull(req)

        // Save to Inbox as a Vault file (to move later)
        vm.saveIncomingShare(req!!, ShareTargetMode.INBOX, null, saveImagesAsNote = false)
        val waitInboxDeadline = System.currentTimeMillis() + 3000L
        while (container.db.vaultFileDao().getAllActiveSync().isEmpty() && System.currentTimeMillis() < waitInboxDeadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(25)
        }
        val inboxFiles = container.db.vaultFileDao().getAllActiveSync()
        assertEquals(1, inboxFiles.size)
        val savedFile = inboxFiles.first()
        assertEquals(MainViewModel.INBOX_CATEGORY_ID, savedFile.parentId)

        // Now move that image from Inbox into Main Note and remove from Files tab
        vm.attachVaultImageToNote(
            file = savedFile,
            targetNote = targetNote,
            fallbackParentType = ParentType.CATEGORY,
            fallbackParentId = targetCat.id,
            newNoteTitle = "",
            removeFromVault = true
        )
        val waitMoveDeadline = System.currentTimeMillis() + 3000L
        while (container.db.vaultFileDao().getAllActiveSync().isNotEmpty() && System.currentTimeMillis() < waitMoveDeadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(25)
        }

        assertTrue(container.db.vaultFileDao().getAllActiveSync().isEmpty())
        val updatedNote = container.db.noteDao().getById(targetNote.id)!!
        val blocks = RichNoteParser.decode(updatedNote.bodyJson).blocks
        assertTrue(blocks.any { it.type == "IMAGE" && File(it.url).exists() })
    }

    @Test
    fun `action view imports portable task bundle and share to existing note appends text and image`() = runBlocking {
        val container = AppContainer(context)
        container.db.noteDao().clearAll()
        container.db.vaultFileDao().clearAll()
        container.db.taskDao().clearAll()
        container.db.categoryDao().clearAll()

        val cat = CategoryEntity("c-task", 1, "তদন্ত", iconName = "Search", colorHex = 0xFF00796B, createdAt = 100L, updatedAt = 100L)
        val task = TaskEntity("t-1", "Field Visit", "Inspect site", startDate = 100L, categoryId = cat.id, createdAt = 100L, updatedAt = 100L)
        val doc = RichNoteDocument(listOf(RichNoteBlock("PARAGRAPH", "Initial finding")))
        val taskNote = NoteEntity(
            id = "tn-1",
            parentType = ParentType.TASK.name,
            parentId = task.id,
            title = "Site Report",
            bodyJson = RichNoteParser.encode(doc),
            plainTextPreview = "Initial finding",
            createdAt = 100L,
            updatedAt = 100L
        )
        container.db.categoryDao().upsert(cat)
        container.db.taskDao().upsert(task)
        container.db.noteDao().upsert(taskNote)

        val zipFile = container.noteBundleManager.exportNotesBundle(listOf(taskNote), emptyList(), "TaskExport").getOrThrow()

        // Wipe phone 2 completely and open via ACTION_VIEW intent
        container.db.noteDao().clearAll()
        container.db.taskDao().clearAll()
        container.db.categoryDao().clearAll()

        val vm = MainViewModel(container)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.fromFile(zipFile), "application/zip")
        }
        vm.handleIncomingIntent(viewIntent)

        val inspectDeadline = System.currentTimeMillis() + 3000L
        while (vm.pendingBundleImport.value == null && System.currentTimeMillis() < inspectDeadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(25)
        }
        val pendingImport = vm.pendingBundleImport.value
        assertNotNull(pendingImport)

        var importDoneCatId: String? = null
        var imported = false
        vm.confirmImportBundle(pendingImport!!.first, overrideCategoryId = null) { cid ->
            importDoneCatId = cid
            imported = true
        }
        val importDeadline = System.currentTimeMillis() + 4000L
        while (!imported && System.currentTimeMillis() < importDeadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(25)
        }
        assertTrue(imported)
        assertNotNull(importDoneCatId)

        val importedCat = container.db.categoryDao().getAllActiveSync().first { it.name == "তদন্ত" }
        val importedTask = container.db.taskDao().getAllActiveSync().first { it.title == "Field Visit" }
        assertEquals(importedCat.id, importedTask.categoryId)
        val importedTaskNote = container.db.noteDao().getAllActiveSync().first { it.title == "Site Report" }
        assertEquals(ParentType.TASK.name, importedTaskNote.parentType)
        assertEquals(importedTask.id, importedTaskNote.parentId)

        // Test sharing photo + text directly into an EXISTING_NOTE
        val sharedPic = File(context.cacheDir, "append_pic.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 3, 2, 1))
        }
        vm.saveIncomingShare(
            request = com.example.ui.viewmodel.IncomingShareRequest(
                text = "Appended witness statement",
                subject = null,
                uris = listOf(Uri.fromFile(sharedPic))
            ),
            targetMode = ShareTargetMode.EXISTING_NOTE,
            targetId = importedTaskNote.id,
            saveImagesAsNote = true
        )

        val appendDeadline = System.currentTimeMillis() + 3000L
        while (RichNoteParser.decode(container.db.noteDao().getById(importedTaskNote.id)!!.bodyJson).blocks.size < 3 &&
            System.currentTimeMillis() < appendDeadline
        ) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(25)
        }
        val appendedBlocks = RichNoteParser.decode(container.db.noteDao().getById(importedTaskNote.id)!!.bodyJson).blocks
        assertTrue(appendedBlocks.any { it.type == "PARAGRAPH" && it.text.contains("Appended witness statement") })
        assertTrue(appendedBlocks.any { it.type == "IMAGE" && File(it.url).exists() })
    }

    @Test
    fun `in app media viewer opens images and pdfs cleanly even with fallback mimeType`() = runBlocking {
        val container = AppContainer(context)
        val vm = MainViewModel(container)

        val pdfFile = File(context.filesDir, "sample_report.pdf").apply {
            writeBytes("%PDF-1.4\n%Test\n".toByteArray())
        }
        val imgFile = File(context.filesDir, "sample_photo.png").apply {
            writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        }

        val pdfEntity = com.example.data.local.entity.VaultFileEntity(
            id = "vf-pdf-1",
            parentType = ParentType.CATEGORY.name,
            parentId = "c1",
            parentNumber = 1,
            parentName = "Case",
            userBaseName = "Report",
            serialNumber = 1,
            originalFilename = "sample_report.pdf",
            displayName = "Report.pdf",
            storageName = "01-Case-Report-01.pdf",
            extension = "pdf",
            mimeType = "application/octet-stream",
            sizeBytes = pdfFile.length(),
            localPath = pdfFile.absolutePath,
            createdAt = 100L,
            updatedAt = 100L
        )
        val imgEntity = pdfEntity.copy(
            id = "vf-img-1",
            userBaseName = "Photo",
            originalFilename = "sample_photo.png",
            displayName = "Photo.png",
            storageName = "01-Case-Photo-01.png",
            extension = "png",
            mimeType = "application/octet-stream",
            sizeBytes = imgFile.length(),
            localPath = imgFile.absolutePath
        )

        assertEquals("application/pdf", container.fileVaultManager.resolveEffectiveMimeType(pdfEntity))
        assertTrue(container.fileVaultManager.isPdfFile(pdfEntity))
        assertEquals("image/png", container.fileVaultManager.resolveEffectiveMimeType(imgEntity))
        assertTrue(container.fileVaultManager.isImageFile(imgEntity))

        vm.openOrDownloadFile(pdfEntity)
        val pdfViewer = vm.activeMediaViewer.value
        assertNotNull(pdfViewer)
        assertTrue(pdfViewer!!.isPdf)
        assertEquals(pdfFile.absolutePath, pdfViewer.localPath)

        vm.dismissMediaViewer()
        assertNull(vm.activeMediaViewer.value)

        vm.openOrDownloadFile(imgEntity)
        val imgViewer = vm.activeMediaViewer.value
        assertNotNull(imgViewer)
        assertFalse(imgViewer!!.isPdf)
        assertEquals(imgFile.absolutePath, imgViewer.localPath)

        vm.openNoteImageInViewer(imgFile.absolutePath, "Inline Photo")
        assertEquals("Inline Photo", vm.activeMediaViewer.value?.title)
    }

    @Test
    fun `custom category icon import stores local png and category task view modes persist cleanly`() = runBlocking {
        val container = AppContainer(context)
        container.db.categoryDao().clearAll()
        val vm = MainViewModel(container)

        // Starter categories should NOT exist automatically
        assertTrue(container.db.categoryDao().getAllActiveSync().isEmpty())

        // Create a real PNG image and import as custom category icon
        val srcPng = File(context.cacheDir, "custom_cat_icon_src.png")
        val bmp = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
        srcPng.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()

        val iconKey = vm.importCategoryIconFromUri(Uri.fromFile(srcPng))
        assertNotNull(iconKey)
        assertTrue(iconKey!!.startsWith(CategoryIcons.CUSTOM_IMAGE_PREFIX))
        val fname = iconKey.removePrefix(CategoryIcons.CUSTOM_IMAGE_PREFIX)
        val storedFile = File(File(context.filesDir, "category_icons"), fname)
        assertTrue(storedFile.exists())

        // Emoji key detection works cleanly
        val emojiKey = "${CategoryIcons.EMOJI_PREFIX}🔎"
        assertEquals("🔎", emojiKey.removePrefix(CategoryIcons.EMOJI_PREFIX))

        // Persist CategoryViewMode & TaskViewMode
        vm.updateCategoryViewMode(CategoryViewMode.LIST)
        vm.updateTaskViewMode(TaskViewMode.BOARD)

        val deadline = System.currentTimeMillis() + 3000L
        var persisted = container.preferences.stateFlow.first()
        while (
            (persisted.categoryViewMode != CategoryViewMode.LIST ||
                persisted.taskViewMode != TaskViewMode.BOARD) &&
            System.currentTimeMillis() < deadline
        ) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            kotlinx.coroutines.delay(25)
            persisted = container.preferences.stateFlow.first()
        }
        assertEquals(CategoryViewMode.LIST, persisted.categoryViewMode)
        assertEquals(TaskViewMode.BOARD, persisted.taskViewMode)
        assertFalse(persisted.openExternalAlwaysForPdfAndImages)
    }
}
