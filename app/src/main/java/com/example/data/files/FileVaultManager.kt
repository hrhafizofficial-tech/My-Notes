package com.example.data.files

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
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
        try {
            val pdf = PdfDocument()
            val pageWidth = 595
            val pageHeight = 842
            val margin = 44f
            val contentWidth = pageWidth - margin * 2

            val titlePaint = Paint().apply {
                textSize = 18f
                isFakeBoldText = true
                color = android.graphics.Color.BLACK
            }
            val bodyPaint = Paint().apply {
                textSize = 11.5f
                color = android.graphics.Color.DKGRAY
            }

            var pageNumber = 1
            var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            var canvas = page.canvas
            var y = 60f

            canvas.drawText(title.take(70), margin, y, titlePaint)
            y += 28f

            val paragraphs = body.split("\n")
            for (para in paragraphs) {
                val words = para.split(" ")
                var line = StringBuilder()
                for (w in words) {
                    val candidate = if (line.isEmpty()) w else "${line} $w"
                    if (bodyPaint.measureText(candidate) > contentWidth) {
                        if (y > pageHeight - 50f) {
                            pdf.finishPage(page)
                            pageNumber++
                            page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                            canvas = page.canvas
                            y = 54f
                        }
                        canvas.drawText(line.toString(), margin, y, bodyPaint)
                        y += 18f
                        line = StringBuilder(w)
                    } else {
                        line = StringBuilder(candidate)
                    }
                }
                if (y > pageHeight - 50f) {
                    pdf.finishPage(page)
                    pageNumber++
                    page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                    canvas = page.canvas
                    y = 54f
                }
                canvas.drawText(line.toString(), margin, y, bodyPaint)
                y += 20f
            }
            pdf.finishPage(page)

            val outFile = File(exportDir, "${sanitizeFilenameSegment(filenameBase)}.pdf")
            FileOutputStream(outFile).use { pdf.writeTo(it) }
            pdf.close()
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun exportTextToWordDocx(title: String, body: String, filenameBase: String): Result<File> = withContext(Dispatchers.IO) {
        try {
            val outFile = File(exportDir, "${sanitizeFilenameSegment(filenameBase)}.docx")
            val escapedTitle = escapeXml(title)
            val paragraphsXml = body.split("\n").joinToString("\n") { line ->
                "<w:p><w:r><w:t xml:space=\"preserve\">${escapeXml(line)}</w:t></w:r></w:p>"
            }
            val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                |<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                |<w:body>
                |<w:p><w:r><w:rPr><w:b/><w:sz w:val="32"/></w:rPr><w:t>$escapedTitle</w:t></w:r></w:p>
                |$paragraphsXml
                |</w:body>
                |</w:document>""".trimMargin()

            val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                |<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                |<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                |<Default Extension="xml" ContentType="application/xml"/>
                |<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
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

                zos.putNextEntry(ZipEntry("word/document.xml"))
                zos.write(documentXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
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
