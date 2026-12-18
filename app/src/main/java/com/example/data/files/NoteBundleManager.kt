package com.example.data.files

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.room.withTransaction
import com.example.data.local.AppDatabase
import com.example.data.local.entity.*
import com.example.security.CryptoManager
import com.example.ui.components.RichNoteDocument
import com.example.ui.components.RichNoteParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class PortableCategoryMeta(
    val originalId: String,
    val number: Int,
    val name: String,
    val description: String = "",
    val iconName: String = "Folder",
    val colorHex: Long = 0xFF1565C0
)

@Serializable
data class PortableTaskMeta(
    val originalId: String,
    val title: String,
    val description: String = "",
    val startDate: Long,
    val deadline: Long? = null,
    val status: String = TaskStatus.NOT_STARTED.name,
    val categoryName: String? = null
)

@Serializable
data class PortableNoteEntry(
    val originalId: String,
    val title: String,
    val bodyJson: String,
    val plainTextPreview: String = "",
    val parentType: String,
    val parentId: String,
    val parentName: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
data class PortableFileEntry(
    val originalId: String,
    val userBaseName: String,
    val displayName: String,
    val extension: String,
    val mimeType: String,
    val description: String = "",
    val parentType: String,
    val parentId: String,
    val parentName: String,
    val zipEntryPath: String
)

@Serializable
data class PortableNotesBundle(
    val formatVersion: Int = 1,
    val exportedAt: Long,
    val sourceDevice: String,
    val categories: List<PortableCategoryMeta> = emptyList(),
    val tasks: List<PortableTaskMeta> = emptyList(),
    val notes: List<PortableNoteEntry> = emptyList(),
    val files: List<PortableFileEntry> = emptyList()
)

data class BundleInspectResult(
    val bundle: PortableNotesBundle,
    val matchedCategoryNames: Set<String>,
    val newCategoryNames: Set<String>,
    val matchedTaskTitles: Set<String>,
    val newTaskTitles: Set<String>
)

data class BundleImportResult(
    val importedNotesCount: Int,
    val skippedDuplicateNotesCount: Int,
    val importedFilesCount: Int,
    val createdCategoriesCount: Int,
    val matchedCategoriesCount: Int,
    val createdTasksCount: Int,
    val primaryTargetCategoryId: String?
)

class NoteBundleManager(
    private val context: Context,
    private val db: AppDatabase,
    private val fileVaultManager: FileVaultManager,
    private val cryptoManager: CryptoManager
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val exportDir: File
        get() = File(context.cacheDir, "exports").apply { mkdirs() }

    private val noteImagesDir: File
        get() = File(context.filesDir, "note_images").apply { mkdirs() }

    companion object {
        const val BUNDLE_MANIFEST_ENTRY = "mynotes_bundle.json"
        const val BUNDLE_IMAGE_PREFIX = "bundle://"
    }

    suspend fun exportNotesBundle(
        notes: List<NoteEntity>,
        files: List<VaultFileEntity> = emptyList(),
        archiveNameBase: String
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            if (notes.isEmpty() && files.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Select at least one note or file to export"))
            }

            val allCategories = db.categoryDao().getAllIncludingDeletedSync().associateBy { it.id }
            val allTasks = db.taskDao().getAllIncludingDeletedSync().associateBy { it.id }

            val categoryMap = linkedMapOf<String, PortableCategoryMeta>()
            val taskMap = linkedMapOf<String, PortableTaskMeta>()
            val imageAssetsToZip = linkedMapOf<String, File>() // zipPath -> localFile
            val fileAssetsToZip = linkedMapOf<String, File>()  // zipPath -> localFile

            fun collectParentMeta(parentType: String, parentId: String): String {
                return if (parentType == ParentType.TASK.name) {
                    val task = allTasks[parentId]
                    val cat = task?.categoryId?.let { allCategories[it] }
                    if (cat != null) {
                        categoryMap.putIfAbsent(
                            cat.id,
                            PortableCategoryMeta(cat.id, cat.number, cat.name, cat.description, cat.iconName, cat.colorHex)
                        )
                    }
                    if (task != null) {
                        taskMap.putIfAbsent(
                            task.id,
                            PortableTaskMeta(task.id, task.title, task.description, task.startDate, task.deadline, task.status, cat?.name)
                        )
                        task.title
                    } else "Imported Task"
                } else {
                    val cat = allCategories[parentId]
                    if (cat != null) {
                        categoryMap.putIfAbsent(
                            cat.id,
                            PortableCategoryMeta(cat.id, cat.number, cat.name, cat.description, cat.iconName, cat.colorHex)
                        )
                        cat.name
                    } else "Inbox"
                }
            }

            val portableNotes = notes.map { note ->
                val parentName = collectParentMeta(note.parentType, note.parentId)
                val doc = RichNoteParser.decode(note.bodyJson)
                val rewrittenBlocks = doc.blocks.mapIndexed { idx, block ->
                    if (block.type == "IMAGE" && block.url.isNotBlank()) {
                        val imgFile = File(block.url)
                        if (imgFile.exists() && imgFile.isFile) {
                            val zipPath = "images/${note.id}_${idx}_${sanitizeSegment(imgFile.name)}"
                            imageAssetsToZip[zipPath] = imgFile
                            block.copy(url = "$BUNDLE_IMAGE_PREFIX$zipPath")
                        } else {
                            block
                        }
                    } else {
                        block
                    }
                }
                val rewrittenBody = RichNoteParser.encode(RichNoteDocument(rewrittenBlocks))
                PortableNoteEntry(
                    originalId = note.id,
                    title = note.title,
                    bodyJson = rewrittenBody,
                    plainTextPreview = note.plainTextPreview,
                    parentType = note.parentType,
                    parentId = note.parentId,
                    parentName = parentName,
                    createdAt = note.createdAt,
                    updatedAt = note.updatedAt
                )
            }

            val portableFiles = files.mapNotNull { vf ->
                val local = vf.localPath?.let { File(it) }?.takeIf { it.exists() && it.isFile } ?: return@mapNotNull null
                val parentName = collectParentMeta(vf.parentType, vf.parentId)
                val zipPath = "files/${vf.id}_${sanitizeSegment(vf.displayName)}"
                fileAssetsToZip[zipPath] = local
                PortableFileEntry(
                    originalId = vf.id,
                    userBaseName = vf.userBaseName,
                    displayName = vf.displayName,
                    extension = vf.extension,
                    mimeType = vf.mimeType,
                    description = vf.description,
                    parentType = vf.parentType,
                    parentId = vf.parentId,
                    parentName = parentName,
                    zipEntryPath = zipPath
                )
            }

            val bundle = PortableNotesBundle(
                formatVersion = 1,
                exportedAt = System.currentTimeMillis(),
                sourceDevice = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android" },
                categories = categoryMap.values.toList(),
                tasks = taskMap.values.toList(),
                notes = portableNotes,
                files = portableFiles
            )

            val outFile = File(exportDir, "${sanitizeSegment(archiveNameBase)}.mynotes.zip")
            ZipOutputStream(FileOutputStream(outFile)).use { zos ->
                zos.putNextEntry(ZipEntry(BUNDLE_MANIFEST_ENTRY))
                zos.write(json.encodeToString(bundle).toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                for ((zipPath, srcFile) in imageAssetsToZip) {
                    zos.putNextEntry(ZipEntry(zipPath))
                    FileInputStream(srcFile).use { it.copyTo(zos) }
                    zos.closeEntry()
                }
                for ((zipPath, srcFile) in fileAssetsToZip) {
                    zos.putNextEntry(ZipEntry(zipPath))
                    FileInputStream(srcFile).use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun isPortableBundleUri(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val stream = context.contentResolver.openInputStream(uri) ?: return@runCatching false
            stream.use { input ->
                ZipInputStream(input).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (entry.name == BUNDLE_MANIFEST_ENTRY) return@runCatching true
                        entry = zis.nextEntry
                    }
                }
            }
            false
        }.getOrDefault(false)
    }

    suspend fun inspectBundleFromUri(uri: Uri): Result<BundleInspectResult> = withContext(Dispatchers.IO) {
        try {
            val bundle = readManifestFromUri(uri)
                ?: return@withContext Result.failure(IllegalArgumentException("This file is not a valid My Notes export package"))

            val activeCats = db.categoryDao().getAllActiveSync()
            val activeTasks = db.taskDao().getAllActiveSync()

            val catNamesExisting = activeCats.map { it.name.trim().lowercase() }.toSet()
            val taskTitlesExisting = activeTasks.map { it.title.trim().lowercase() }.toSet()

            val allBundleCatNames = (
                bundle.categories.map { it.name } +
                    bundle.notes.filter { it.parentType == ParentType.CATEGORY.name }.map { it.parentName } +
                    bundle.files.filter { it.parentType == ParentType.CATEGORY.name }.map { it.parentName }
                ).map { it.trim() }.filter { it.isNotBlank() }.distinct()

            val allBundleTaskTitles = (
                bundle.tasks.map { it.title } +
                    bundle.notes.filter { it.parentType == ParentType.TASK.name }.map { it.parentName } +
                    bundle.files.filter { it.parentType == ParentType.TASK.name }.map { it.parentName }
                ).map { it.trim() }.filter { it.isNotBlank() }.distinct()

            val matchedCats = allBundleCatNames.filter { it.lowercase() in catNamesExisting }.toSet()
            val newCats = allBundleCatNames.filter { it.lowercase() !in catNamesExisting }.toSet()
            val matchedTasks = allBundleTaskTitles.filter { it.lowercase() in taskTitlesExisting }.toSet()
            val newTasks = allBundleTaskTitles.filter { it.lowercase() !in taskTitlesExisting }.toSet()

            Result.success(
                BundleInspectResult(
                    bundle = bundle,
                    matchedCategoryNames = matchedCats,
                    newCategoryNames = newCats,
                    matchedTaskTitles = matchedTasks,
                    newTaskTitles = newTasks
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importBundleFromUri(
        uri: Uri,
        overrideCategoryId: String? = null
    ): Result<BundleImportResult> = withContext(Dispatchers.IO) {
        val tempAssetDir = File(context.cacheDir, "bundle_import_${UUID.randomUUID()}").apply { mkdirs() }
        try {
            var bundle: PortableNotesBundle? = null
            val extractedEntries = mutableMapOf<String, File>()

            val input = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalStateException("Unable to open import file"))
            input.use { raw ->
                ZipInputStream(raw).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            if (entry.name == BUNDLE_MANIFEST_ENTRY) {
                                val text = zis.readBytes().toString(Charsets.UTF_8)
                                bundle = json.decodeFromString<PortableNotesBundle>(text)
                            } else {
                                val safeName = sanitizeSegment(entry.name.replace('/', '_'))
                                val tmp = File(tempAssetDir, safeName)
                                FileOutputStream(tmp).use { zis.copyTo(it) }
                                extractedEntries[entry.name] = tmp
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }

            val parsedBundle = bundle
                ?: return@withContext Result.failure(IllegalArgumentException("Missing mynotes_bundle.json in archive"))

            val now = System.currentTimeMillis()
            var importedNotesCount = 0
            var skippedDuplicates = 0
            var importedFilesCount = 0
            var createdCategoriesCount = 0
            var matchedCategoriesCount = 0
            var createdTasksCount = 0
            var primaryTargetCategoryId: String? = overrideCategoryId

            val resolvedCategoryByOldId = mutableMapOf<String, CategoryEntity>()
            val resolvedCategoryByName = mutableMapOf<String, CategoryEntity>()
            val resolvedTaskByOldId = mutableMapOf<String, TaskEntity>()
            val resolvedTaskByTitle = mutableMapOf<String, TaskEntity>()

            val overrideCat = if (overrideCategoryId != null) db.categoryDao().getById(overrideCategoryId) else null

            val existingActiveCats = db.categoryDao().getAllActiveSync().toMutableList()
            val existingActiveTasks = db.taskDao().getAllActiveSync().toMutableList()
            var nextCatNumber = db.categoryDao().getMaxNumber()

            suspend fun getOrCreateCategory(name: String, meta: PortableCategoryMeta?): CategoryEntity {
                if (overrideCat != null) return overrideCat
                val key = name.trim().lowercase()
                resolvedCategoryByName[key]?.let { return it }
                val existing = existingActiveCats.firstOrNull { it.name.trim().equals(name.trim(), ignoreCase = true) }
                if (existing != null) {
                    resolvedCategoryByName[key] = existing
                    matchedCategoriesCount++
                    if (primaryTargetCategoryId == null) primaryTargetCategoryId = existing.id
                    return existing
                }
                nextCatNumber++
                val created = CategoryEntity(
                    id = UUID.randomUUID().toString(),
                    number = nextCatNumber,
                    name = name.trim().ifBlank { "Imported Notes" },
                    description = meta?.description ?: "",
                    iconName = meta?.iconName ?: "Folder",
                    colorHex = meta?.colorHex ?: 0xFF1565C0,
                    createdAt = now,
                    updatedAt = now,
                    version = 1,
                    syncState = SyncState.PENDING.name
                )
                db.categoryDao().upsert(created)
                db.syncQueueDao().enqueue(
                    SyncQueueEntity(
                        id = UUID.randomUUID().toString(),
                        entityType = "CATEGORY",
                        entityId = created.id,
                        operation = "UPSERT",
                        idempotencyKey = "cat-${created.id}-v1-$now",
                        createdAt = now,
                        updatedAt = now
                    )
                )
                existingActiveCats.add(created)
                resolvedCategoryByName[key] = created
                createdCategoriesCount++
                if (primaryTargetCategoryId == null) primaryTargetCategoryId = created.id
                return created
            }

            suspend fun getOrCreateTask(title: String, meta: PortableTaskMeta?): TaskEntity {
                val key = title.trim().lowercase()
                resolvedTaskByTitle[key]?.let { return it }
                val existing = existingActiveTasks.firstOrNull { it.title.trim().equals(title.trim(), ignoreCase = true) }
                if (existing != null) {
                    resolvedTaskByTitle[key] = existing
                    return existing
                }
                val linkedCat = meta?.categoryName?.takeIf { it.isNotBlank() }?.let { catName ->
                    val catMeta = parsedBundle.categories.firstOrNull { it.name.equals(catName, ignoreCase = true) }
                    getOrCreateCategory(catName, catMeta)
                }
                val created = TaskEntity(
                    id = UUID.randomUUID().toString(),
                    title = title.trim().ifBlank { "Imported Task" },
                    description = meta?.description ?: "",
                    startDate = meta?.startDate ?: now,
                    deadline = meta?.deadline,
                    categoryId = linkedCat?.id,
                    status = meta?.status ?: TaskStatus.NOT_STARTED.name,
                    createdAt = now,
                    updatedAt = now,
                    version = 1,
                    syncState = SyncState.PENDING.name
                )
                db.taskDao().upsert(created)
                db.syncQueueDao().enqueue(
                    SyncQueueEntity(
                        id = UUID.randomUUID().toString(),
                        entityType = "TASK",
                        entityId = created.id,
                        operation = "UPSERT",
                        idempotencyKey = "task-${created.id}-v1-$now",
                        createdAt = now,
                        updatedAt = now
                    )
                )
                existingActiveTasks.add(created)
                resolvedTaskByTitle[key] = created
                createdTasksCount++
                return created
            }

            db.withTransaction {
                if (overrideCat == null) {
                    for (catMeta in parsedBundle.categories) {
                        val resolved = getOrCreateCategory(catMeta.name, catMeta)
                        resolvedCategoryByOldId[catMeta.originalId] = resolved
                    }
                    for (taskMeta in parsedBundle.tasks) {
                        val resolved = getOrCreateTask(taskMeta.title, taskMeta)
                        resolvedTaskByOldId[taskMeta.originalId] = resolved
                    }
                }

                val existingNotes = db.noteDao().getAllActiveSync().toMutableList()

                for (entry in parsedBundle.notes) {
                    val (targetParentType, targetParentId) = if (overrideCat != null) {
                        ParentType.CATEGORY.name to overrideCat.id
                    } else if (entry.parentType == ParentType.TASK.name) {
                        val task = resolvedTaskByOldId[entry.parentId]
                            ?: getOrCreateTask(
                                entry.parentName,
                                parsedBundle.tasks.firstOrNull { it.originalId == entry.parentId }
                            )
                        ParentType.TASK.name to task.id
                    } else {
                        val cat = resolvedCategoryByOldId[entry.parentId]
                            ?: getOrCreateCategory(
                                entry.parentName.ifBlank { "Imported Notes" },
                                parsedBundle.categories.firstOrNull { it.originalId == entry.parentId }
                            )
                        ParentType.CATEGORY.name to cat.id
                    }

                    // Rewrite embedded image URLs to fresh files inside note_images/
                    val decodedDoc = RichNoteParser.decode(entry.bodyJson)
                    val updatedBlocks = decodedDoc.blocks.map { block ->
                        if (block.type == "IMAGE" && block.url.startsWith(BUNDLE_IMAGE_PREFIX)) {
                            val zipKey = block.url.removePrefix(BUNDLE_IMAGE_PREFIX)
                            val tmpImg = extractedEntries[zipKey]
                            if (tmpImg != null && tmpImg.exists()) {
                                val destImg = File(noteImagesDir, "imp_${UUID.randomUUID().toString().take(8)}_${tmpImg.name}")
                                tmpImg.copyTo(destImg, overwrite = true)
                                block.copy(url = destImg.absolutePath)
                            } else {
                                block
                            }
                        } else {
                            block
                        }
                    }
                    val finalBodyJson = RichNoteParser.encode(RichNoteDocument(updatedBlocks))
                    val preview = RichNoteParser.toPlainPreview(RichNoteDocument(updatedBlocks))

                    val isDuplicate = existingNotes.any {
                        it.parentType == targetParentType &&
                            it.parentId == targetParentId &&
                            it.title == entry.title &&
                            it.plainTextPreview == preview
                    }
                    if (isDuplicate) {
                        skippedDuplicates++
                        continue
                    }

                    val newNoteId = UUID.randomUUID().toString()
                    val noteEntity = NoteEntity(
                        id = newNoteId,
                        parentType = targetParentType,
                        parentId = targetParentId,
                        title = entry.title,
                        bodyJson = finalBodyJson,
                        plainTextPreview = preview,
                        createdAt = entry.createdAt,
                        updatedAt = now,
                        version = 1,
                        syncState = SyncState.PENDING.name,
                        localSaveState = "SAVED",
                        checksum = cryptoManager.sha256Hex("${entry.title}|$finalBodyJson".toByteArray())
                    )
                    db.noteDao().upsert(noteEntity)
                    db.syncQueueDao().enqueue(
                        SyncQueueEntity(
                            id = UUID.randomUUID().toString(),
                            entityType = "NOTE",
                            entityId = noteEntity.id,
                            operation = "UPSERT",
                            idempotencyKey = "note-${noteEntity.id}-v1-$now",
                            createdAt = now,
                            updatedAt = now
                        )
                    )
                    existingNotes.add(noteEntity)
                    importedNotesCount++
                }
            }

            // Import bundled files outside DB transaction (file I/O + Vault insertion)
            for (fileEntry in parsedBundle.files) {
                val tmp = extractedEntries[fileEntry.zipEntryPath] ?: continue
                if (!tmp.exists()) continue
                val targetCatOrTask = if (overrideCat != null) {
                    Triple(ParentType.CATEGORY, overrideCat.id, overrideCat.number to overrideCat.name)
                } else if (fileEntry.parentType == ParentType.TASK.name) {
                    val t = resolvedTaskByOldId[fileEntry.parentId]
                        ?: getOrCreateTask(fileEntry.parentName, parsedBundle.tasks.firstOrNull { it.originalId == fileEntry.parentId })
                    Triple(ParentType.TASK, t.id, 0 to t.title)
                } else {
                    val c = resolvedCategoryByOldId[fileEntry.parentId]
                        ?: getOrCreateCategory(fileEntry.parentName.ifBlank { "Imported Notes" }, parsedBundle.categories.firstOrNull { it.originalId == fileEntry.parentId })
                    Triple(ParentType.CATEGORY, c.id, c.number to c.name)
                }
                val fileUri = Uri.fromFile(tmp)
                val res = fileVaultManager.importFileFromUri(
                    uri = fileUri,
                    parentType = targetCatOrTask.first,
                    parentId = targetCatOrTask.second,
                    parentNumber = targetCatOrTask.third.first,
                    parentName = targetCatOrTask.third.second,
                    customUserBaseName = fileEntry.userBaseName
                )
                if (res.isSuccess) importedFilesCount++
            }

            Result.success(
                BundleImportResult(
                    importedNotesCount = importedNotesCount,
                    skippedDuplicateNotesCount = skippedDuplicates,
                    importedFilesCount = importedFilesCount,
                    createdCategoriesCount = createdCategoriesCount,
                    matchedCategoriesCount = matchedCategoriesCount,
                    createdTasksCount = createdTasksCount,
                    primaryTargetCategoryId = primaryTargetCategoryId
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { tempAssetDir.deleteRecursively() }
        }
    }

    private fun readManifestFromUri(uri: Uri): PortableNotesBundle? {
        val stream = context.contentResolver.openInputStream(uri) ?: return null
        stream.use { input ->
            ZipInputStream(input).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (entry.name == BUNDLE_MANIFEST_ENTRY) {
                        val content = zis.readBytes().toString(Charsets.UTF_8)
                        return json.decodeFromString<PortableNotesBundle>(content)
                    }
                    entry = zis.nextEntry
                }
            }
        }
        return null
    }

    private fun sanitizeSegment(input: String): String {
        return input.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
            .trim('_')
            .ifBlank { "MyNotes_Export" }
    }
}
