package com.example.data.drive

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URLEncoder

data class DriveFolderHierarchy(
    val rootId: String,
    val knowledgeBaseId: String,
    val tasksId: String,
    val filesId: String,
    val notesId: String,
    val backupMetadataId: String,
    val sharedDataId: String,
    val manifestsId: String,
    val changeLogsId: String,
    val encryptedBackupsId: String
)

data class DriveFileSummary(
    val id: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val modifiedTime: String,
    val parents: List<String>,
    val md5Checksum: String?,
    val version: Long?
)

data class DriveChangeItem(
    val fileId: String,
    val removed: Boolean,
    val file: DriveFileSummary?
)

data class DriveChangesPage(
    val changes: List<DriveChangeItem>,
    val nextPageToken: String?,
    val newStartPageToken: String?
)

data class DriveStorageQuota(
    val usageBytes: Long,
    val limitBytes: Long
)

class DriveApiClient(
    private val context: Context,
    private val preferences: AppPreferences,
    private val okHttpClient: OkHttpClient,
    private val tokenRefresher: (suspend () -> String?)? = null
) {
    companion object {
        private const val DRIVE_API = "https://www.googleapis.com/drive/v3"
        private const val DRIVE_UPLOAD_API = "https://www.googleapis.com/upload/drive/v3"
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"
    }

    fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun isOnWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private suspend fun requireToken(): String? {
        val state = preferences.stateFlow.first()
        if (!state.driveConsentGranted) return null
        val saved = preferences.getAccessToken()
        if (!saved.isNullOrBlank()) return saved
        return tokenRefresher?.invoke()
    }

    private suspend fun <T> withTokenRetry(block: suspend (token: String) -> DriveResult<T>): DriveResult<T> {
        val token = requireToken() ?: return DriveResult.Error.AuthRequired
        val first = block(token)
        if (first is DriveResult.Error.AuthRequired && tokenRefresher != null) {
            val refreshed = tokenRefresher.invoke()
            if (!refreshed.isNullOrBlank() && refreshed != token) {
                return block(refreshed)
            }
        }
        return first
    }

    private fun mapHttpError(code: Int, body: String): DriveResult.Error {
        return when {
            code == 401 -> DriveResult.Error.AuthRequired
            code == 403 && (body.contains("storageQuotaExceeded", ignoreCase = true) ||
                body.contains("quotaExceeded", ignoreCase = true) ||
                body.contains("userRateLimitExceeded", ignoreCase = true) ||
                body.contains("rateLimitExceeded", ignoreCase = true)) -> DriveResult.Error.QuotaExceeded
            code == 429 -> DriveResult.Error.QuotaExceeded
            else -> DriveResult.Error.ApiError(code, body.take(240))
        }
    }

    suspend fun ensureFolderHierarchy(): DriveResult<DriveFolderHierarchy> = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) return@withContext DriveResult.Error.Offline
        val existingState = preferences.stateFlow.first()
        if (!existingState.driveConsentGranted) return@withContext DriveResult.Error.AuthRequired
        if (!existingState.driveRootFolderId.isNullOrBlank() &&
            !existingState.driveSharedDataFolderId.isNullOrBlank() &&
            !existingState.driveManifestsFolderId.isNullOrBlank() &&
            !existingState.driveEncryptedBackupsFolderId.isNullOrBlank()
        ) {
            return@withContext DriveResult.Success(
                DriveFolderHierarchy(
                    rootId = existingState.driveRootFolderId,
                    knowledgeBaseId = existingState.driveKbFolderId.orEmpty(),
                    tasksId = existingState.driveTasksFolderId.orEmpty(),
                    filesId = existingState.driveFilesFolderId.orEmpty(),
                    notesId = existingState.driveNotesFolderId.orEmpty(),
                    backupMetadataId = existingState.driveBackupFolderId.orEmpty(),
                    sharedDataId = existingState.driveSharedDataFolderId,
                    manifestsId = existingState.driveManifestsFolderId,
                    changeLogsId = existingState.driveChangeLogsFolderId.orEmpty(),
                    encryptedBackupsId = existingState.driveEncryptedBackupsFolderId
                )
            )
        }

        withTokenRetry { token ->
            val root = findOrCreateFolder(token, "My Notes", null)
            if (root is DriveResult.Error) return@withTokenRetry root
            val rootId = (root as DriveResult.Success).data

            val kb = findOrCreateFolder(token, "Knowledge Base", rootId)
            if (kb is DriveResult.Error) return@withTokenRetry kb
            val tasks = findOrCreateFolder(token, "Tasks", rootId)
            if (tasks is DriveResult.Error) return@withTokenRetry tasks
            val files = findOrCreateFolder(token, "Files", rootId)
            if (files is DriveResult.Error) return@withTokenRetry files
            val notes = findOrCreateFolder(token, "Notes", rootId)
            if (notes is DriveResult.Error) return@withTokenRetry notes
            val backup = findOrCreateFolder(token, "Backup & Metadata", rootId)
            if (backup is DriveResult.Error) return@withTokenRetry backup
            val backupId = (backup as DriveResult.Success).data

            val sharedData = findOrCreateFolder(token, "Shared Data", backupId)
            if (sharedData is DriveResult.Error) return@withTokenRetry sharedData
            val manifests = findOrCreateFolder(token, "Manifests", backupId)
            if (manifests is DriveResult.Error) return@withTokenRetry manifests
            val changeLogs = findOrCreateFolder(token, "Change Logs", backupId)
            if (changeLogs is DriveResult.Error) return@withTokenRetry changeLogs
            val encBackups = findOrCreateFolder(token, "Encrypted Backups", backupId)
            if (encBackups is DriveResult.Error) return@withTokenRetry encBackups

            val kbId = (kb as DriveResult.Success).data
            val tasksId = (tasks as DriveResult.Success).data
            val filesId = (files as DriveResult.Success).data
            val notesId = (notes as DriveResult.Success).data
            val sharedId = (sharedData as DriveResult.Success).data
            val manifestsId = (manifests as DriveResult.Success).data
            val logsId = (changeLogs as DriveResult.Success).data
            val encId = (encBackups as DriveResult.Success).data

            preferences.saveDriveFolderIds(
                rootId = rootId,
                kbId = kbId,
                tasksId = tasksId,
                filesId = filesId,
                notesId = notesId,
                backupId = backupId,
                sharedDataId = sharedId,
                manifestsId = manifestsId,
                changeLogsId = logsId,
                encryptedBackupsId = encId
            )

            DriveResult.Success(
                DriveFolderHierarchy(
                    rootId = rootId,
                    knowledgeBaseId = kbId,
                    tasksId = tasksId,
                    filesId = filesId,
                    notesId = notesId,
                    backupMetadataId = backupId,
                    sharedDataId = sharedId,
                    manifestsId = manifestsId,
                    changeLogsId = logsId,
                    encryptedBackupsId = encId
                )
            )
        }
    }

    private suspend fun findOrCreateFolder(token: String, name: String, parentId: String?): DriveResult<String> {
        val escaped = name.replace("'", "\\'")
        val parentClause = if (parentId != null) "and '$parentId' in parents" else "and 'root' in parents"
        val query = "mimeType='$FOLDER_MIME' and name='$escaped' and trashed=false $parentClause"
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val url = "$DRIVE_API/files?q=$encodedQ&fields=files(id,name)&pageSize=5&orderBy=createdTime"
        val searchReq = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $token")
            .get()
            .build()
        preferences.incrementApiCalls()
        okHttpClient.newCall(searchReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return mapHttpError(resp.code, body)
            val filesArr = JSONObject(body).optJSONArray("files")
            if (filesArr != null && filesArr.length() > 0) {
                return DriveResult.Success(filesArr.getJSONObject(0).getString("id"))
            }
        }

        val meta = JSONObject().apply {
            put("name", name)
            put("mimeType", FOLDER_MIME)
            if (parentId != null) put("parents", JSONArray().put(parentId))
        }
        val createReq = Request.Builder()
            .url("$DRIVE_API/files?fields=id")
            .addHeader("Authorization", "Bearer $token")
            .post(meta.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        preferences.incrementApiCalls()
        okHttpClient.newCall(createReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return mapHttpError(resp.code, body)
            return DriveResult.Success(JSONObject(body).getString("id"))
        }
    }

    suspend fun findFileByName(name: String, parentId: String): DriveResult<DriveFileSummary?> = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) return@withContext DriveResult.Error.Offline
        val escaped = name.replace("'", "\\'")
        val query = "name='$escaped' and '$parentId' in parents and trashed=false"
        val url = "$DRIVE_API/files?q=${URLEncoder.encode(query, "UTF-8")}&fields=files(id,name,mimeType,size,modifiedTime,parents,md5Checksum,version)&pageSize=5"
        withTokenRetry { token ->
            val req = Request.Builder().url(url).addHeader("Authorization", "Bearer $token").get().build()
            preferences.incrementApiCalls()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withTokenRetry mapHttpError(resp.code, body)
                val arr = JSONObject(body).optJSONArray("files")
                if (arr == null || arr.length() == 0) return@withTokenRetry DriveResult.Success(null)
                DriveResult.Success(parseFileSummary(arr.getJSONObject(0)))
            }
        }
    }

    suspend fun listFilesInFolder(parentId: String): DriveResult<List<DriveFileSummary>> = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) return@withContext DriveResult.Error.Offline
        val query = "'$parentId' in parents and trashed=false"
        val url = "$DRIVE_API/files?q=${URLEncoder.encode(query, "UTF-8")}&fields=files(id,name,mimeType,size,modifiedTime,parents,md5Checksum,version)&pageSize=100&orderBy=modifiedTime desc"
        withTokenRetry { token ->
            val req = Request.Builder().url(url).addHeader("Authorization", "Bearer $token").get().build()
            preferences.incrementApiCalls()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withTokenRetry mapHttpError(resp.code, body)
                val arr = JSONObject(body).optJSONArray("files") ?: JSONArray()
                val list = (0 until arr.length()).map { parseFileSummary(arr.getJSONObject(it)) }
                DriveResult.Success(list)
            }
        }
    }

    suspend fun uploadJsonFile(
        name: String,
        parentId: String,
        jsonContent: String,
        existingFileId: String? = null
    ): DriveResult<DriveFileSummary> = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) return@withContext DriveResult.Error.Offline
        val metadata = JSONObject().apply {
            put("name", name)
            put("mimeType", "application/json")
            if (existingFileId == null) {
                put("parents", JSONArray().put(parentId))
            }
        }
        val url = if (existingFileId != null) {
            "$DRIVE_UPLOAD_API/files/$existingFileId?uploadType=multipart&fields=id,name,mimeType,size,modifiedTime,parents,md5Checksum,version"
        } else {
            "$DRIVE_UPLOAD_API/files?uploadType=multipart&fields=id,name,mimeType,size,modifiedTime,parents,md5Checksum,version"
        }
        withTokenRetry { token ->
            val multipartBody = MultipartBody.Builder()
                .setType("multipart/related".toMediaType())
                .addPart(metadata.toString().toRequestBody("application/json; charset=UTF-8".toMediaType()))
                .addPart(jsonContent.toRequestBody("application/json; charset=UTF-8".toMediaType()))
                .build()
            val builder = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $token")
            val req = if (existingFileId != null) builder.patch(multipartBody).build() else builder.post(multipartBody).build()
            preferences.incrementApiCalls()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withTokenRetry mapHttpError(resp.code, body)
                DriveResult.Success(parseFileSummary(JSONObject(body)))
            }
        }
    }

    suspend fun downloadTextFile(fileId: String): DriveResult<String> = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) return@withContext DriveResult.Error.Offline
        withTokenRetry { token ->
            val req = Request.Builder()
                .url("$DRIVE_API/files/$fileId?alt=media")
                .addHeader("Authorization", "Bearer $token")
                .get()
                .build()
            preferences.incrementApiCalls()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withTokenRetry mapHttpError(resp.code, body)
                DriveResult.Success(body)
            }
        }
    }

    suspend fun resumableUploadFile(
        localFile: File,
        storageName: String,
        mimeType: String,
        parentId: String,
        existingFileId: String? = null,
        onProgress: (Float) -> Unit = {}
    ): DriveResult<DriveFileSummary> = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) return@withContext DriveResult.Error.Offline
        if (!localFile.exists()) return@withContext DriveResult.Error.ApiError(404, "Local file missing")

        val meta = JSONObject().apply {
            put("name", storageName)
            if (existingFileId == null) {
                put("parents", JSONArray().put(parentId))
            }
        }
        val initUrl = if (existingFileId != null) {
            "$DRIVE_UPLOAD_API/files/$existingFileId?uploadType=resumable&fields=id,name,mimeType,size,modifiedTime,parents,md5Checksum,version"
        } else {
            "$DRIVE_UPLOAD_API/files?uploadType=resumable&fields=id,name,mimeType,size,modifiedTime,parents,md5Checksum,version"
        }
        val initSession = withTokenRetry { token ->
            val initBuilder = Request.Builder()
                .url(initUrl)
                .addHeader("Authorization", "Bearer $token")
                .addHeader("X-Upload-Content-Type", mimeType)
                .addHeader("X-Upload-Content-Length", localFile.length().toString())
            val initBody = meta.toString().toRequestBody("application/json; charset=UTF-8".toMediaType())
            val initReq = if (existingFileId != null) initBuilder.patch(initBody).build() else initBuilder.post(initBody).build()
            preferences.incrementApiCalls()
            okHttpClient.newCall(initReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withTokenRetry mapHttpError(resp.code, resp.body?.string().orEmpty())
                }
                val loc = resp.header("Location")
                    ?: return@withTokenRetry DriveResult.Error.ApiError(500, "Missing resumable Location header")
                DriveResult.Success(loc)
            }
        }
        if (initSession is DriveResult.Error) return@withContext initSession
        val sessionUri = (initSession as DriveResult.Success).data

        val totalBytes = localFile.length().coerceAtLeast(1L)
        val streamingBody = object : okhttp3.RequestBody() {
            override fun contentType() = mimeType.toMediaType()
            override fun contentLength() = localFile.length()
            override fun writeTo(sink: BufferedSink) {
                val buffer = ByteArray(64 * 1024)
                var uploaded = 0L
                FileInputStream(localFile).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        sink.write(buffer, 0, read)
                        uploaded += read
                        onProgress((uploaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
        }

        val uploadReq = Request.Builder()
            .url(sessionUri)
            .put(streamingBody)
            .build()
        preferences.incrementApiCalls()
        okHttpClient.newCall(uploadReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return@withContext mapHttpError(resp.code, body)
            onProgress(1f)
            DriveResult.Success(parseFileSummary(JSONObject(body)))
        }
    }

    suspend fun downloadFileTo(
        fileId: String,
        destination: File,
        onProgress: (Float) -> Unit = {}
    ): DriveResult<File> = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) return@withContext DriveResult.Error.Offline
        withTokenRetry { token ->
            val req = Request.Builder()
                .url("$DRIVE_API/files/$fileId?alt=media")
                .addHeader("Authorization", "Bearer $token")
                .get()
                .build()
            preferences.incrementApiCalls()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withTokenRetry mapHttpError(resp.code, resp.body?.string().orEmpty())
                }
                val body = resp.body ?: return@withTokenRetry DriveResult.Error.ApiError(500, "Empty body")
                val total = body.contentLength()
                destination.parentFile?.mkdirs()
                val temp = File(destination.parentFile, "${destination.name}.part")
                FileOutputStream(temp).use { out ->
                    body.byteStream().use { input ->
                        val buf = ByteArray(32 * 1024)
                        var readTotal = 0L
                        while (true) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            out.write(buf, 0, r)
                            readTotal += r
                            if (total > 0) {
                                onProgress((readTotal.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
                if (destination.exists()) destination.delete()
                temp.renameTo(destination)
                onProgress(1f)
                DriveResult.Success(destination)
            }
        }
    }

    suspend fun renameDriveFile(fileId: String, newName: String): DriveResult<Unit> = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) return@withContext DriveResult.Error.Offline
        withTokenRetry { token ->
            val body = JSONObject().put("name", newName).toString()
                .toRequestBody("application/json; charset=UTF-8".toMediaType())
            val req = Request.Builder()
                .url("$DRIVE_API/files/$fileId")
                .addHeader("Authorization", "Bearer $token")
                .patch(body)
                .build()
            preferences.incrementApiCalls()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withTokenRetry mapHttpError(resp.code, resp.body?.string().orEmpty())
                DriveResult.Success(Unit)
            }
        }
    }

    suspend fun deleteDriveFile(fileId: String): DriveResult<Unit> = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) return@withContext DriveResult.Error.Offline
        withTokenRetry { token ->
            val req = Request.Builder()
                .url("$DRIVE_API/files/$fileId")
                .addHeader("Authorization", "Bearer $token")
                .delete()
                .build()
            preferences.incrementApiCalls()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 404) {
                    return@withTokenRetry mapHttpError(resp.code, resp.body?.string().orEmpty())
                }
                DriveResult.Success(Unit)
            }
        }
    }

    suspend fun getStartPageToken(): DriveResult<String> = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) return@withContext DriveResult.Error.Offline
        withTokenRetry { token ->
            val req = Request.Builder()
                .url("$DRIVE_API/changes/startPageToken")
                .addHeader("Authorization", "Bearer $token")
                .get()
                .build()
            preferences.incrementApiCalls()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withTokenRetry mapHttpError(resp.code, body)
                DriveResult.Success(JSONObject(body).getString("startPageToken"))
            }
        }
    }

    suspend fun listChanges(pageToken: String): DriveResult<DriveChangesPage> = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) return@withContext DriveResult.Error.Offline
        val url = "$DRIVE_API/changes?pageToken=${URLEncoder.encode(pageToken, "UTF-8")}&fields=nextPageToken,newStartPageToken,changes(fileId,removed,file(id,name,mimeType,size,modifiedTime,parents,md5Checksum,version,trashed))&pageSize=100"
        withTokenRetry { token ->
            val req = Request.Builder().url(url).addHeader("Authorization", "Bearer $token").get().build()
            preferences.incrementApiCalls()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withTokenRetry mapHttpError(resp.code, body)
                val json = JSONObject(body)
                val arr = json.optJSONArray("changes") ?: JSONArray()
                val list = (0 until arr.length()).map { i ->
                    val obj = arr.getJSONObject(i)
                    val fileObj = obj.optJSONObject("file")
                    val trashed = fileObj?.optBoolean("trashed", false) ?: false
                    DriveChangeItem(
                        fileId = obj.getString("fileId"),
                        removed = obj.optBoolean("removed", false) || trashed,
                        file = fileObj?.let { parseFileSummary(it) }
                    )
                }
                DriveResult.Success(
                    DriveChangesPage(
                        changes = list,
                        nextPageToken = json.optString("nextPageToken").takeIf { it.isNotBlank() },
                        newStartPageToken = json.optString("newStartPageToken").takeIf { it.isNotBlank() }
                    )
                )
            }
        }
    }

    suspend fun fetchStorageQuota(): DriveResult<DriveStorageQuota> = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) return@withContext DriveResult.Error.Offline
        withTokenRetry { token ->
            val req = Request.Builder()
                .url("$DRIVE_API/about?fields=storageQuota")
                .addHeader("Authorization", "Bearer $token")
                .get()
                .build()
            preferences.incrementApiCalls()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withTokenRetry mapHttpError(resp.code, body)
                val quota = JSONObject(body).optJSONObject("storageQuota") ?: JSONObject()
                val usage = quota.optString("usage", "0").toLongOrNull() ?: 0L
                val limit = quota.optString("limit", "${15L * 1024 * 1024 * 1024}").toLongOrNull()
                    ?: (15L * 1024 * 1024 * 1024)
                DriveResult.Success(DriveStorageQuota(usage, limit))
            }
        }
    }

    private fun parseFileSummary(obj: JSONObject): DriveFileSummary {
        val parentsArr = obj.optJSONArray("parents")
        val parents = buildList {
            if (parentsArr != null) {
                for (i in 0 until parentsArr.length()) add(parentsArr.getString(i))
            }
        }
        return DriveFileSummary(
            id = obj.getString("id"),
            name = obj.optString("name"),
            mimeType = obj.optString("mimeType"),
            sizeBytes = obj.optString("size", "0").toLongOrNull() ?: 0L,
            modifiedTime = obj.optString("modifiedTime"),
            parents = parents,
            md5Checksum = obj.optString("md5Checksum").takeIf { it.isNotBlank() },
            version = obj.optString("version").toLongOrNull()
        )
    }
}
