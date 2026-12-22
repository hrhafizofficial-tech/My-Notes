package com.example.data.files

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.example.data.drive.DriveApiClient
import com.example.data.drive.DriveResult
import com.example.data.local.AppDatabase
import com.example.data.local.entity.*
import com.example.security.CryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FileVaultManager(
    private val context: Context,
    private val db: AppDatabase,
    private val driveApi: DriveApiClient,
    private val cryptoManager: CryptoManager
) {
    private val vaultDir: File
        get() = File(context.filesDir, "vault_files").apply { mkdirs() }

    private val cacheDir: File
        get() = File(context.cacheDir, "cached_files").apply { mkdirs() }

    private val exportDir: File
        get() = File(context.cacheDir, "exports").apply { mkdirs() }

    private val cameraCaptureDir: File
        get() = File(context.cacheDir, "camera_captures").apply { mkdirs() }

    fun createCameraCaptureTarget(): Pair<File, Uri> {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ENGLISH).format(Date())
        val tempFile = File(cameraCaptureDir, "Photo_$ts.jpg")
        return tempFile to getFileUriForExternal(tempFile)
    }

    fun buildStorageName(
        parentNumber: Int,
        parentName: String,
        userBaseName: String,
        serialNumber: Int,
        extension: String
    ): String {
        val numStr = parentNumber.coerceAtLeast(0).toString().padStart(2, '0')
        val cleanParent = sanitizeFilenameSegment(parentName.ifBlank { "General" })
        val cleanBase = sanitizeFilenameSegment(userBaseName.ifBlank { "File" })
        val serialStr = serialNumber.coerceAtLeast(1).toString().padStart(2, '0')
        val cleanExt = extension.trim().trimStart('.')
        return if (cleanExt.isNotBlank()) {
            "$numStr-$cleanParent-$cleanBase-$serialStr.$cleanExt"
        } else {
            "$numStr-$cleanParent-$cleanBase-$serialStr"
        }
    }

    private fun sanitizeFilenameSegment(input: String): String {
        return input.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
            .trim('_')
            .ifBlank { "Item" }
    }

    fun inspectUriMeta(uri: Uri): Triple<String, Long, String> {
        var displayName = ""
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx).orEmpty()
                    if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                }
            }
        }
        if (displayName.isBlank()) {
            displayName = uri.lastPathSegment?.substringAfterLast('/')?.trim().orEmpty()
        }
        if (size <= 0L && uri.scheme == "file") {
            uri.path?.let { p ->
                val f = File(p)
                if (f.exists()) size = f.length()
            }
        }
        val rawExt = displayName.substringAfterLast('.', "")
        val mime = context.contentResolver.getType(uri)
            ?: MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(rawExt.lowercase())
            ?: "application/octet-stream"
        val resolvedExt = rawExt.ifBlank {
            MimeTypeMap.getSingleton().getExtensionFromMimeType(mime).orEmpty()
        }
        val baseFallback = when {
            mime.startsWith("image/") -> "Photo"
            mime.startsWith("video/") -> "Video"
            else -> "file"
        }
        val normalizedName = when {
            displayName.isBlank() && resolvedExt.isNotBlank() -> "$baseFallback.$resolvedExt"
            displayName.isBlank() -> baseFallback
            rawExt.isBlank() && resolvedExt.isNotBlank() -> "$displayName.$resolvedExt"
            else -> displayName
        }
        return Triple(normalizedName, size, mime)
    }

    suspend fun importFileFromUri(
        uri: Uri,
        parentType: ParentType,
        parentId: String,
        parentNumber: Int,
        parentName: String,
        customUserBaseName: String? = null
    ): Result<VaultFileEntity> = withContext(Dispatchers.IO) {
        try {
            val (rawName, _, mimeType) = inspectUriMeta(uri)
            val ext = rawName.substringAfterLast('.', "")
            val defaultBase = rawName.substringBeforeLast('.').ifBlank { "File" }
            val userBase = (customUserBaseName ?: defaultBase).trim().ifBlank { defaultBase }
            val serial = db.vaultFileDao().getMaxSerialForBase(parentId, userBase) + 1
            val storageName = buildStorageName(parentNumber, parentName, userBase, serial, ext)
            val displayName = if (ext.isNotBlank()) "$userBase.$ext" else userBase

            val id = UUID.randomUUID().toString()
            val destFile = File(vaultDir, "$id-$storageName")
            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        totalBytes += read
                    }
                }
            } ?: return@withContext Result.failure(IllegalStateException("Could not open selected file"))

            val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            val now = System.currentTimeMillis()

            val entity = VaultFileEntity(
                id = id,
                parentType = parentType.name,
                parentId = parentId,
                parentNumber = parentNumber,
                parentName = parentName,
                userBaseName = userBase,
                serialNumber = serial,
                originalFilename = displayName,
                displayName = displayName,
                storageName = storageName,
                description = "",
                extension = ext,
                mimeType = mimeType,
                sizeBytes = totalBytes,
                localPath = destFile.absolutePath,
                driveFileId = null,
                driveParentId = null,
                storageStatus = FileStorageStatus.LOCAL.name,
                uploadStatus = FileUploadStatus.PENDING.name,
                createdAt = now,
                updatedAt = now,
                deletedAt = null,
                version = 1,
                sha256Hash = sha256
            )

            db.vaultFileDao().upsert(entity)
            db.syncQueueDao().enqueue(
                SyncQueueEntity(
                    id = UUID.randomUUID().toString(),
                    entityType = "FILE",
                    entityId = entity.id,
                    operation = "UPLOAD_FILE",
                    idempotencyKey = "upload-${entity.id}-v${entity.version}",
                    createdAt = now,
                    updatedAt = now
                )
            )
            Result.success(entity)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importCameraPhoto(
        tempFile: File,
        parentType: ParentType,
        parentId: String,
        parentNumber: Int,
        parentName: String,
        customUserBaseName: String? = null
    ): Result<VaultFileEntity> = withContext(Dispatchers.IO) {
        try {
            if (!tempFile.exists() || tempFile.length() <= 0L) {
                return@withContext Result.failure(IllegalStateException("Captured photo is empty or cancelled"))
            }
            val defaultBase = tempFile.nameWithoutExtension.ifBlank { "Photo" }
            val userBase = (customUserBaseName ?: defaultBase).trim().ifBlank { defaultBase }
            val ext = "jpg"
            val serial = db.vaultFileDao().getMaxSerialForBase(parentId, userBase) + 1
            val storageName = buildStorageName(parentNumber, parentName, userBase, serial, ext)
            val displayName = "$userBase.$ext"

            val id = UUID.randomUUID().toString()
            val destFile = File(vaultDir, "$id-$storageName")
            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L

            FileInputStream(tempFile).use { input ->
                FileOutputStream(destFile).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        totalBytes += read
                    }
                }
            }
            runCatching { tempFile.delete() }

            val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            val now = System.currentTimeMillis()
            val entity = VaultFileEntity(
                id = id,
                parentType = parentType.name,
                parentId = parentId,
                parentNumber = parentNumber,
                parentName = parentName,
                userBaseName = userBase,
                serialNumber = serial,
                originalFilename = displayName,
                displayName = displayName,
                storageName = storageName,
                description = "",
                extension = ext,
                mimeType = "image/jpeg",
                sizeBytes = totalBytes,
                localPath = destFile.absolutePath,
                driveFileId = null,
                driveParentId = null,
                storageStatus = FileStorageStatus.LOCAL.name,
                uploadStatus = FileUploadStatus.PENDING.name,
                createdAt = now,
                updatedAt = now,
                deletedAt = null,
                version = 1,
                sha256Hash = sha256
            )

            db.vaultFileDao().upsert(entity)
            db.syncQueueDao().enqueue(
                SyncQueueEntity(
                    id = UUID.randomUUID().toString(),
                    entityType = "FILE",
                    entityId = entity.id,
                    operation = "UPLOAD_FILE",
                    idempotencyKey = "upload-${entity.id}-v${entity.version}",
                    createdAt = now,
                    updatedAt = now
                )
            )
            Result.success(entity)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun renameFile(file: VaultFileEntity, newBaseName: String): VaultFileEntity = withContext(Dispatchers.IO) {
        val cleanBase = newBaseName.trim().ifBlank { file.userBaseName }
        val newDisplay = if (file.extension.isNotBlank()) "$cleanBase.${file.extension}" else cleanBase
        val serial = db.vaultFileDao().getMaxSerialForBase(file.parentId, cleanBase) + 1
        val newStorageName = buildStorageName(file.parentNumber, file.parentName, cleanBase, serial, file.extension)

        var newLocalPath = file.localPath
        if (file.localPath != null) {
            val oldLocal = File(file.localPath)
            if (oldLocal.exists()) {
                val target = File(oldLocal.parentFile, "${file.id}-$newStorageName")
                if (oldLocal.renameTo(target)) {
                    newLocalPath = target.absolutePath
                }
            }
        }

        val now = System.currentTimeMillis()
        val updated = file.copy(
            userBaseName = cleanBase,
            serialNumber = serial,
            originalFilename = newDisplay,
            displayName = newDisplay,
            storageName = newStorageName,
            localPath = newLocalPath,
            updatedAt = now,
            version = file.version + 1
        )
        db.vaultFileDao().upsert(updated)
        if (updated.driveFileId != null) {
            db.syncQueueDao().enqueue(
                SyncQueueEntity(
                    id = UUID.randomUUID().toString(),
                    entityType = "FILE",
                    entityId = updated.id,
                    operation = "RENAME_FILE",
                    idempotencyKey = "rename-${updated.id}-v${updated.version}",
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        updated
    }

    suspend fun moveFileToParent(
        file: VaultFileEntity,
        newParentType: ParentType,
        newParentId: String,
        newParentNumber: Int,
        newParentName: String
    ): VaultFileEntity = withContext(Dispatchers.IO) {
        val serial = db.vaultFileDao().getMaxSerialForBase(newParentId, file.userBaseName) + 1
        val newStorageName = buildStorageName(newParentNumber, newParentName, file.userBaseName, serial, file.extension)

        var newLocalPath = file.localPath
        if (file.localPath != null) {
            val oldLocal = File(file.localPath)
            if (oldLocal.exists()) {
                val target = File(oldLocal.parentFile, "${file.id}-$newStorageName")
                if (oldLocal.renameTo(target)) {
                    newLocalPath = target.absolutePath
                }
            }
        }

        val now = System.currentTimeMillis()
        val updated = file.copy(
            parentType = newParentType.name,
            parentId = newParentId,
            parentNumber = newParentNumber,
            parentName = newParentName,
            serialNumber = serial,
            storageName = newStorageName,
            localPath = newLocalPath,
            updatedAt = now,
            version = file.version + 1
        )
        db.vaultFileDao().upsert(updated)
        if (updated.driveFileId != null) {
            db.syncQueueDao().enqueue(
                SyncQueueEntity(
                    id = UUID.randomUUID().toString(),
                    entityType = "FILE",
                    entityId = updated.id,
                    operation = "RENAME_FILE",
                    idempotencyKey = "move-${updated.id}-v${updated.version}",
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        updated
    }

    suspend fun copyVaultImageToNoteImageFile(file: VaultFileEntity): Result<File> = withContext(Dispatchers.IO) {
        try {
            val src = file.localPath?.let { File(it) }?.takeIf { it.exists() && it.isFile }
                ?: return@withContext Result.failure(IllegalStateException("Download or keep a local copy of this image first"))
            val dir = File(context.filesDir, "note_images").apply { mkdirs() }
            val ext = file.extension.ifBlank { "jpg" }
            val dest = File(dir, "img_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.$ext")
            src.copyTo(dest, overwrite = true)
            Result.success(dest)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateFileDescription(file: VaultFileEntity, newDesc: String): VaultFileEntity {
        val updated = file.copy(
            description = newDesc,
            updatedAt = System.currentTimeMillis(),
            version = file.version + 1
        )
        db.vaultFileDao().upsert(updated)
        return updated
    }

    suspend fun removeLocalCopy(file: VaultFileEntity): VaultFileEntity = withContext(Dispatchers.IO) {
        if (file.driveFileId == null) return@withContext file // Keep if not yet uploaded to Cloud!
        file.localPath?.let { path ->
            runCatching { File(path).delete() }
        }
        val updated = file.copy(
            localPath = null,
            storageStatus = FileStorageStatus.CLOUD_ONLY.name,
            updatedAt = System.currentTimeMillis()
        )
        db.vaultFileDao().upsert(updated)
        updated
    }

    suspend fun softDeleteFile(file: VaultFileEntity, alsoDeleteFromCloud: Boolean) {
        val now = System.currentTimeMillis()
        db.vaultFileDao().upsert(file.copy(deletedAt = now, updatedAt = now))
        if (alsoDeleteFromCloud && file.driveFileId != null) {
            db.syncQueueDao().enqueue(
                SyncQueueEntity(
                    id = UUID.randomUUID().toString(),
                    entityType = "FILE",
                    entityId = file.id,
                    operation = "DELETE_CLOUD_FILE",
                    idempotencyKey = "del-${file.id}-$now",
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
    }

    suspend fun downloadCloudFile(
        file: VaultFileEntity,
        onProgress: (Float) -> Unit
    ): DriveResult<VaultFileEntity> = withContext(Dispatchers.IO) {
        val dId = file.driveFileId ?: return@withContext DriveResult.Error.ApiError(404, "No Drive File ID")
        val dest = File(cacheDir, "${file.id}-${file.storageName}")
        when (val res = driveApi.downloadFileTo(dId, dest, onProgress)) {
            is DriveResult.Success -> {
                val updated = file.copy(
                    localPath = dest.absolutePath,
                    storageStatus = FileStorageStatus.CACHED.name,
                    sizeBytes = if (file.sizeBytes > 0) file.sizeBytes else dest.length(),
                    updatedAt = System.currentTimeMillis()
                )
                db.vaultFileDao().upsert(updated)
                DriveResult.Success(updated)
            }
            is DriveResult.Error -> res
        }
    }

    fun getFileUriForExternal(localFile: File): Uri {
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            localFile
        )
    }

    fun resolveEffectiveMimeType(file: VaultFileEntity): String {
        val raw = file.mimeType.trim()
        if (raw.isNotBlank() && raw != "application/octet-stream" && raw != "*/*") {
            return raw
        }
        val ext = file.extension.ifBlank { file.displayName.substringAfterLast('.', "") }.lowercase()
        return when (ext) {
            "pdf" -> "application/pdf"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        }
    }

    fun isImageFile(file: VaultFileEntity): Boolean {
        val mime = resolveEffectiveMimeType(file)
        val ext = file.extension.ifBlank { file.displayName.substringAfterLast('.', "") }.lowercase()
        return mime.startsWith("image/") || ext in listOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
    }

    fun isPdfFile(file: VaultFileEntity): Boolean {
        val mime = resolveEffectiveMimeType(file)
        val ext = file.extension.ifBlank { file.displayName.substringAfterLast('.', "") }.lowercase()
        return mime == "application/pdf" || ext == "pdf"
    }

    fun openFileInExternalApp(file: VaultFileEntity): Result<Unit> {
        val path = file.localPath ?: return Result.failure(IllegalStateException("File is cloud-only. Download first."))
        val localFile = File(path)
        if (!localFile.exists()) return Result.failure(IllegalStateException("Local file missing"))
        val mime = resolveEffectiveMimeType(file)
        val uri = getFileUriForExternal(localFile)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            val chooser = Intent.createChooser(viewIntent, "Open ${file.displayName}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            Result.success(Unit)
        } catch (_: ActivityNotFoundException) {
            Result.failure(IllegalStateException("No compatible app installed on this device to open .${file.extension.ifBlank { "file" }} files. You can still share or save it to device storage."))
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.message ?: "Unable to launch external viewer"))
        }
    }

    fun shareFiles(files: List<VaultFileEntity>) {
        val uris = ArrayList<Uri>()
        files.forEach { f ->
            val path = f.localPath ?: return@forEach
            val lf = File(path)
            if (lf.exists()) uris.add(getFileUriForExternal(lf))
        }
        if (uris.isEmpty()) return
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = files.first().mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val chooser = Intent.createChooser(intent, "Share").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    suspend fun exportFilesAsZip(files: List<VaultFileEntity>, zipName: String): Result<File> = withContext(Dispatchers.IO) {
        try {
            val outZip = File(exportDir, "$zipName.zip")
            ZipOutputStream(FileOutputStream(outZip)).use { zos ->
                files.forEach { f ->
                    val lf = f.localPath?.let { File(it) }
                    if (lf != null && lf.exists()) {
                        zos.putNextEntry(ZipEntry(f.storageName))
                        FileInputStream(lf).use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }
            Result.success(outZip)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun exportTextToPdf(title: String, body: String, filenameBase: String): Result<File> = withContext(Dispatchers.IO) {
        val outFile = File(exportDir, "${sanitizeFilenameSegment(filenameBase)}.pdf")
        BanglaPdfExporter(context).exportToPdf(title, body, outFile)
    }

    suspend fun exportTextToWordDocx(title: String, body: String, filenameBase: String): Result<File> = withContext(Dispatchers.IO) {
        try {
            val outFile = File(exportDir, "${sanitizeFilenameSegment(filenameBase)}.docx")
            val escapedTitle = escapeXml(title)
            val alignRegex = Regex("^\\{align:(LEFT|CENTER|RIGHT|JUSTIFY)\\}\\s*", RegexOption.IGNORE_CASE)
            val indentRegex = Regex("^\\{indent:([0-3])\\}\\s*", RegexOption.IGNORE_CASE)

            val bodyLines = body.split("\n")
            val xmlParts = mutableListOf<String>()
            var i = 0
            var numCounter = 0
            while (i < bodyLines.size) {
                var raw = bodyLines[i]
                var align = "left"
                var indent = 0
                alignRegex.find(raw)?.let { m ->
                    align = when (m.groupValues[1].uppercase()) {
                        "CENTER" -> "center"
                        "RIGHT" -> "right"
                        "JUSTIFY" -> "both"
                        else -> "left"
                    }
                    raw = raw.removeRange(m.range)
                }
                indentRegex.find(raw)?.let { m ->
                    indent = m.groupValues[1].toIntOrNull()?.coerceIn(0, 3) ?: 0
                    raw = raw.removeRange(m.range)
                }
                val trimmedStart = raw.trimStart()
                val trimmed = raw.trim()
                val indXml = if (indent > 0) "<w:ind w:left=\"${indent * 480}\"/>" else ""
                val jcXml = if (align != "left") "<w:jc w:val=\"$align\"/>" else ""

                when {
                    trimmed == "===PAGEBREAK===" || trimmed.equals("[PAGEBREAK]", ignoreCase = true) -> {
                        numCounter = 0
                        xmlParts.add("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>")
                    }
                    trimmed == "---" || trimmed == "***" -> {
                        numCounter = 0
                        xmlParts.add("<w:p><w:pPr><w:pBdr><w:bottom w:val=\"single\" w:sz=\"6\" w:space=\"1\" w:color=\"CBD5E1\"/></w:pBdr></w:pPr><w:r><w:t></w:t></w:r></w:p>")
                    }
                    trimmed.startsWith("|") && trimmed.endsWith("|") -> {
                        numCounter = 0
                        val rows = mutableListOf<List<String>>()
                        while (i < bodyLines.size && bodyLines[i].trim().startsWith("|") && bodyLines[i].trim().endsWith("|")) {
                            val rowText = bodyLines[i].trim().trim('|')
                            if (rowText.replace("-", "").replace("|", "").isNotBlank()) {
                                rows.add(rowText.split("|").map { it.trim() })
                            }
                            i++
                        }
                        if (rows.isNotEmpty()) {
                            val rowsXml = rows.mapIndexed { rIdx, row ->
                                val cellsXml = row.joinToString("") { cell ->
                                    val runs = if (rIdx == 0) {
                                        "<w:r><w:rPr><w:b/></w:rPr><w:t xml:space=\"preserve\">${escapeXml(stripInlineMarkupForPlain(cell))}</w:t></w:r>"
                                    } else {
                                        inlineMarkupToDocxRuns(cell)
                                    }
                                    "<w:tc><w:p>$runs</w:p></w:tc>"
                                }
                                "<w:tr>$cellsXml</w:tr>"
                            }.joinToString("")
                            xmlParts.add("<w:tbl><w:tblPr><w:tblBorders><w:top w:val=\"single\" w:sz=\"4\" w:color=\"94A3B8\"/><w:left w:val=\"single\" w:sz=\"4\" w:color=\"94A3B8\"/><w:bottom w:val=\"single\" w:sz=\"4\" w:color=\"94A3B8\"/><w:right w:val=\"single\" w:sz=\"4\" w:color=\"94A3B8\"/><w:insideH w:val=\"single\" w:sz=\"4\" w:color=\"CBD5E1\"/><w:insideV w:val=\"single\" w:sz=\"4\" w:color=\"CBD5E1\"/></w:tblBorders></w:tblPr>$rowsXml</w:tbl>")
                        }
                        continue
                    }
                    trimmedStart.startsWith("### ") -> {
                        numCounter = 0
                        xmlParts.add("<w:p><w:pPr>$jcXml$indXml</w:pPr>${inlineMarkupToDocxRuns(trimmedStart.removePrefix("### "), extraBold = true, sizeHalfPts = 26, colorHex = "4F46E5")}</w:p>")
                    }
                    trimmedStart.startsWith("## ") -> {
                        numCounter = 0
                        xmlParts.add("<w:p><w:pPr>$jcXml$indXml</w:pPr>${inlineMarkupToDocxRuns(trimmedStart.removePrefix("## "), extraBold = true, sizeHalfPts = 30)}</w:p>")
                    }
                    trimmedStart.startsWith("# ") -> {
                        numCounter = 0
                        xmlParts.add("<w:p><w:pPr>$jcXml$indXml</w:pPr>${inlineMarkupToDocxRuns(trimmedStart.removePrefix("# "), extraBold = true, sizeHalfPts = 36)}</w:p>")
                    }
                    trimmedStart.startsWith("> ") -> {
                        numCounter = 0
                        xmlParts.add("<w:p><w:pPr><w:pBdr><w:left w:val=\"single\" w:sz=\"18\" w:space=\"8\" w:color=\"5B4ED2\"/></w:pBdr><w:ind w:left=\"${360 + indent * 480}\"/>$jcXml</w:pPr>${inlineMarkupToDocxRuns(trimmedStart.removePrefix("> "), extraItalic = true, colorHex = "4B5563")}</w:p>")
                    }
                    trimmedStart.startsWith("- [x] ", ignoreCase = true) -> {
                        numCounter = 0
                        xmlParts.add("<w:p><w:pPr>$jcXml<w:ind w:left=\"${240 + indent * 480}\"/></w:pPr>${inlineMarkupToDocxRuns("☑ " + trimmedStart.substring(6))}</w:p>")
                    }
                    trimmedStart.startsWith("- [ ] ") -> {
                        numCounter = 0
                        xmlParts.add("<w:p><w:pPr>$jcXml<w:ind w:left=\"${240 + indent * 480}\"/></w:pPr>${inlineMarkupToDocxRuns("☐ " + trimmedStart.substring(6))}</w:p>")
                    }
                    trimmedStart.startsWith("- ") -> {
                        numCounter = 0
                        xmlParts.add("<w:p><w:pPr>$jcXml<w:ind w:left=\"${240 + indent * 480}\"/></w:pPr>${inlineMarkupToDocxRuns("• " + trimmedStart.removePrefix("- "))}</w:p>")
                    }
                    trimmedStart.matches(Regex("^\\d+\\.\\s.*")) -> {
                        numCounter++
                        val item = trimmedStart.replaceFirst(Regex("^\\d+\\.\\s+"), "")
                        xmlParts.add("<w:p><w:pPr>$jcXml<w:ind w:left=\"${240 + indent * 480}\"/></w:pPr>${inlineMarkupToDocxRuns("$numCounter. $item")}</w:p>")
                    }
                    else -> {
                        numCounter = 0
                        xmlParts.add("<w:p><w:pPr>$jcXml$indXml</w:pPr>${inlineMarkupToDocxRuns(raw)}</w:p>")
                    }
                }
                i++
            }

            val paragraphsXml = xmlParts.joinToString("\n")
            val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                |<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                |<w:body>
                |<w:p><w:pPr><w:pBdr><w:bottom w:val="single" w:sz="12" w:space="6" w:color="5B4ED2"/></w:pBdr></w:pPr><w:r><w:rPr><w:b/><w:sz w:val="40"/><w:color w:val="1E1B4B"/></w:rPr><w:t>$escapedTitle</w:t></w:r></w:p>
                |$paragraphsXml
                |<w:sectPr>
                |<w:footerReference w:type="default" r:id="rIdFooter1"/>
                |<w:pgSz w:w="11906" w:h="16838"/>
                |<w:pgMar w:top="1080" w:right="1080" w:bottom="1080" w:left="1080" w:header="540" w:footer="540" w:gutter="0"/>
                |</w:sectPr>
                |</w:body>
                |</w:document>""".trimMargin()

            val footerXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                |<w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                |<w:p><w:pPr><w:jc w:val="center"/></w:pPr>
                |<w:r><w:rPr><w:color w:val="64748B"/><w:sz w:val="18"/></w:rPr><w:t xml:space="preserve">My Notes  •  Page </w:t></w:r>
                |<w:r><w:fldChar w:fldCharType="begin"/></w:r>
                |<w:r><w:instrText xml:space="preserve"> PAGE </w:instrText></w:r>
                |<w:r><w:fldChar w:fldCharType="separate"/></w:r>
                |<w:r><w:t>1</w:t></w:r>
                |<w:r><w:fldChar w:fldCharType="end"/></w:r>
                |<w:r><w:rPr><w:color w:val="64748B"/><w:sz w:val="18"/></w:rPr><w:t xml:space="preserve"> / </w:t></w:r>
                |<w:r><w:fldChar w:fldCharType="begin"/></w:r>
                |<w:r><w:instrText xml:space="preserve"> NUMPAGES </w:instrText></w:r>
                |<w:r><w:fldChar w:fldCharType="separate"/></w:r>
                |<w:r><w:t>1</w:t></w:r>
                |<w:r><w:fldChar w:fldCharType="end"/></w:r>
                |</w:p></w:ftr>""".trimMargin()

            val documentRelsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                |<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                |<Relationship Id="rIdFooter1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer1.xml"/>
                |</Relationships>""".trimMargin()

            val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                |<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                |<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                |<Default Extension="xml" ContentType="application/xml"/>
                |<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                |<Override PartName="/word/footer1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"/>
                |</Types>""".trimMargin()

            val rels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                |<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                |<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                |</Relationships>""".trimMargin()

            ZipOutputStream(FileOutputStream(outFile)).use { zos ->
                zos.putNextEntry(ZipEntry("[Content_Types].xml"))
                zos.write(contentTypes.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("_rels/.rels"))
                zos.write(rels.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("word/_rels/document.xml.rels"))
                zos.write(documentRelsXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("word/footer1.xml"))
                zos.write(footerXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("word/document.xml"))
                zos.write(documentXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun stripInlineMarkupForPlain(input: String): String {
        val linkRegex = Regex("\\[([^\\]]+)\\]\\((https?://[^)]+)\\)")
        val colorOpenRegex = Regex("\\{\\{color:#[0-9A-Fa-f]{6,8}\\}\\}")
        return input
            .replace(linkRegex, "$1 ($2)")
            .replace(colorOpenRegex, "")
            .replace("{{/color}}", "")
            .replace("{{sup}}", "")
            .replace("{{/sup}}", "")
            .replace("{{sub}}", "")
            .replace("{{/sub}}", "")
            .replace("**", "")
            .replace("__", "")
            .replace("~~", "")
            .replace("==", "")
            .replace("`", "")
            .replace("_", "")
    }

    private fun inlineMarkupToDocxRuns(
        input: String,
        extraBold: Boolean = false,
        extraItalic: Boolean = false,
        sizeHalfPts: Int? = null,
        colorHex: String? = null
    ): String {
        if (input.isEmpty()) return "<w:r><w:t></w:t></w:r>"
        val sb = StringBuilder()
        val colorOpenRegex = Regex("^\\{\\{color:#([0-9A-Fa-f]{6})(?:[0-9A-Fa-f]{2})?\\}\\}")
        val linkRegex = Regex("^\\[([^\\]]+)\\]\\((https?://[^)]+)\\)")

        fun emitRun(text: String, b: Boolean, it: Boolean, u: Boolean, s: Boolean, hi: Boolean, code: Boolean, sup: Boolean, sub: Boolean, col: String?) {
            if (text.isEmpty()) return
            val props = buildString {
                if (b || extraBold) append("<w:b/>")
                if (it || extraItalic) append("<w:i/>")
                if (u) append("<w:u w:val=\"single\"/>")
                if (s) append("<w:strike/>")
                if (hi) append("<w:highlight w:val=\"yellow\"/>")
                if (code) append("<w:rFonts w:ascii=\"Courier New\" w:hAnsi=\"Courier New\"/>")
                if (sup) append("<w:vertAlign w:val=\"superscript\"/>")
                if (sub) append("<w:vertAlign w:val=\"subscript\"/>")
                if (sizeHalfPts != null) append("<w:sz w:val=\"$sizeHalfPts\"/>")
                val resolvedCol = col ?: colorHex
                if (resolvedCol != null) append("<w:color w:val=\"${resolvedCol.removePrefix("#")}\"/>")
            }
            val rPr = if (props.isNotEmpty()) "<w:rPr>$props</w:rPr>" else ""
            sb.append("<w:r>$rPr<w:t xml:space=\"preserve\">${escapeXml(text)}</w:t></w:r>")
        }

        var idx = 0
        var b = false; var it = false; var u = false; var s = false; var hi = false; var code = false; var sup = false; var sub = false
        var activeCol: String? = null
        val buf = StringBuilder()
        fun flush() {
            if (buf.isNotEmpty()) {
                emitRun(buf.toString(), b, it, u, s, hi, code, sup, sub, activeCol)
                buf.setLength(0)
            }
        }

        while (idx < input.length) {
            when {
                input.startsWith("**", idx) -> { flush(); b = !b; idx += 2 }
                input.startsWith("__", idx) -> { flush(); u = !u; idx += 2 }
                input.startsWith("~~", idx) -> { flush(); s = !s; idx += 2 }
                input.startsWith("==", idx) -> { flush(); hi = !hi; idx += 2 }
                input.startsWith("`", idx) -> { flush(); code = !code; idx += 1 }
                input.startsWith("{{sup}}", idx) -> { flush(); sup = true; idx += 7 }
                input.startsWith("{{/sup}}", idx) -> { flush(); sup = false; idx += 8 }
                input.startsWith("{{sub}}", idx) -> { flush(); sub = true; idx += 7 }
                input.startsWith("{{/sub}}", idx) -> { flush(); sub = false; idx += 8 }
                input.startsWith("{{/color}}", idx) -> { flush(); activeCol = null; idx += 10 }
                input.startsWith("{{color:#", idx) -> {
                    val m = colorOpenRegex.find(input.substring(idx))
                    if (m != null) {
                        flush()
                        activeCol = m.groupValues[1].uppercase()
                        idx += m.value.length
                    } else {
                        buf.append(input[idx]); idx++
                    }
                }
                input[idx] == '_' -> { flush(); it = !it; idx += 1 }
                input[idx] == '[' -> {
                    val m = linkRegex.find(input.substring(idx))
                    if (m != null) {
                        flush()
                        emitRun("${m.groupValues[1]} (${m.groupValues[2]})", b, it, true, s, hi, code, sup, sub, "2563EB")
                        idx += m.value.length
                    } else {
                        buf.append(input[idx]); idx++
                    }
                }
                else -> { buf.append(input[idx]); idx++ }
            }
        }
        flush()
        return sb.toString()
    }

    private fun escapeXml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    suspend fun clearLocalCache(): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        cacheDir.listFiles()?.forEach { f ->
            freed += f.length()
            f.delete()
        }
        val allFiles = db.vaultFileDao().getAllIncludingDeletedSync()
        allFiles.filter { it.storageStatus == FileStorageStatus.CACHED.name && it.driveFileId != null }
            .forEach { f ->
                db.vaultFileDao().upsert(f.copy(localPath = null, storageStatus = FileStorageStatus.CLOUD_ONLY.name))
            }
        freed
    }

    fun calculateStorageBreakdown(): Pair<Long, Long> {
        val localBytes = vaultDir.listFiles()?.sumOf { it.length() } ?: 0L
        val cacheBytes = cacheDir.listFiles()?.sumOf { it.length() } ?: 0L
        return localBytes to cacheBytes
    }

    suspend fun createDiagnosticReport(): File = withContext(Dispatchers.IO) {
        val logs = db.errorLogDao().getAllSync()
        val pending = db.syncQueueDao().getPendingItems()
        val (localBytes, cacheBytes) = calculateStorageBreakdown()
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val report = buildString {
            appendLine("My Notes — Diagnostic Report")
            appendLine("Generated: ${df.format(Date())}")
            appendLine("Local Vault Size: $localBytes bytes")
            appendLine("Cached Drive Files Size: $cacheBytes bytes")
            appendLine("Pending Sync Queue Items: ${pending.size}")
            appendLine("Note: Sensitive credentials, PINs, OAuth tokens, and recovery secrets are excluded.")
            appendLine("--- Recent Error Logs (30-day retention) ---")
            if (logs.isEmpty()) {
                appendLine("No errors recorded.")
            } else {
                logs.take(100).forEach { log ->
                    appendLine("[${df.format(Date(log.createdAt))}] ${log.level}/${log.category}: ${log.message} (${log.details})")
                }
            }
        }
        val out = File(exportDir, "MyNotes_Diagnostics_${System.currentTimeMillis()}.txt")
        out.writeText(report)
        out
    }

    fun shareExportedFile(file: File, mimeType: String) {
        val uri = getFileUriForExternal(file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Export ${file.name}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    fun copyLocalToSafUri(localFile: File, targetUri: Uri): Result<Unit> {
        return try {
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                FileInputStream(localFile).use { input ->
                    input.copyTo(out)
                }
            } ?: return Result.failure(IllegalStateException("Unable to write destination URI"))
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
