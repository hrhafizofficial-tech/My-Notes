package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import com.example.core.AppStrings
import com.example.core.DateFormatters
import com.example.data.local.entity.FileStorageStatus
import com.example.data.local.entity.VaultFileEntity
import com.example.ui.theme.*

@Composable
fun FileVaultSection(
    strings: AppStrings,
    parentTitle: String,
    files: List<VaultFileEntity>,
    downloadProgress: Map<String, Float>,
    largeFileThresholdBytes: Long,
    onInspectFiles: (List<Uri>) -> List<Triple<Uri, String, Long>>,
    onImportFiles: (List<Uri>, String?) -> Unit,
    onOpenFile: (VaultFileEntity) -> Unit,
    onDownloadFile: (VaultFileEntity) -> Unit,
    onSaveFileToDevice: (VaultFileEntity, Uri) -> Unit,
    onShareFiles: (List<VaultFileEntity>) -> Unit,
    onRenameFile: (VaultFileEntity, String) -> Unit,
    onUpdateFileDescription: (VaultFileEntity, String) -> Unit,
    onRemoveLocalCopy: (VaultFileEntity) -> Unit,
    onDeleteFile: (VaultFileEntity, Boolean) -> Unit,
    onExportZip: (List<VaultFileEntity>) -> Unit,
    onCreateCameraTarget: () -> Pair<File, Uri>,
    onImportCameraPhoto: (File, String?) -> Unit,
    onCameraMessage: (String) -> Unit,
    showHeader: Boolean = true,
    onMoveFile: ((VaultFileEntity) -> Unit)? = null,
    onInsertImageToNote: ((VaultFileEntity) -> Unit)? = null,
    onOpenExternalFile: ((VaultFileEntity) -> Unit)? = null
) {
    val context = LocalContext.current
    val isBn = strings.navHome == "হোম"
    var showSearch by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showAddChooser by remember { mutableStateOf(false) }

    var pendingLargeConfirm by remember { mutableStateOf<List<Triple<Uri, String, Long>>?>(null) }
    var pendingSingleNamePrompt by remember { mutableStateOf<Triple<Uri, String, Long>?>(null) }
    var pendingCameraTempFile by remember { mutableStateOf<File?>(null) }
    var pendingCameraNamePrompt by remember { mutableStateOf<File?>(null) }
    var renameTarget by remember { mutableStateOf<VaultFileEntity?>(null) }
    var descTarget by remember { mutableStateOf<VaultFileEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<VaultFileEntity?>(null) }
    var saveToDeviceTarget by remember { mutableStateOf<VaultFileEntity?>(null) }

    val saveDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { targetUri ->
        val file = saveToDeviceTarget
        saveToDeviceTarget = null
        if (targetUri != null && file != null) {
            onSaveFileToDevice(file, targetUri)
        }
    }

    fun handlePickedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val inspected = onInspectFiles(uris)
        val hasLarge = inspected.any { it.third > largeFileThresholdBytes }
        if (hasLarge) {
            pendingLargeConfirm = inspected
        } else if (inspected.size == 1) {
            pendingSingleNamePrompt = inspected.first()
        } else {
            onImportFiles(uris, null)
        }
    }

    val pickFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        handlePickedUris(uris)
    }

    val pickGalleryMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        handlePickedUris(uris)
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val tempFile = pendingCameraTempFile
        pendingCameraTempFile = null
        if (success && tempFile != null && tempFile.exists() && tempFile.length() > 0L) {
            pendingCameraNamePrompt = tempFile
        } else if (tempFile != null) {
            runCatching { tempFile.delete() }
        }
    }

    fun launchCameraCapture() {
        runCatching {
            val (tempFile, tempUri) = onCreateCameraTarget()
            pendingCameraTempFile = tempFile
            takePictureLauncher.launch(tempUri)
        }.onFailure {
            pendingCameraTempFile?.let { f -> runCatching { f.delete() } }
            pendingCameraTempFile = null
            onCameraMessage("Camera unavailable on this device")
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            onCameraMessage(strings.cameraPermissionRequired)
        }
    }

    fun requestCameraOrLaunch() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchCameraCapture()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val bgColor = MaterialTheme.colorScheme.background
    val filtered = remember(files, searchQuery) {
        if (searchQuery.isBlank()) files
        else files.filter {
            it.displayName.contains(searchQuery.trim(), true) ||
                it.storageName.contains(searchQuery.trim(), true) ||
                it.extension.contains(searchQuery.trim(), true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        if (showHeader) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${filtered.size} ${strings.filesTab}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (files.isNotEmpty()) {
                        IconButton(onClick = {
                            multiSelectMode = !multiSelectMode
                            selectedIds = emptySet()
                        }) {
                            Icon(
                                if (multiSelectMode) Icons.Filled.Close else Icons.Filled.Checklist,
                                contentDescription = "Multi-select",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(onClick = { showSearch = !showSearch; if (!showSearch) searchQuery = "" }) {
                        Icon(Icons.Filled.Search, contentDescription = "Search files", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(
                        onClick = { showAddChooser = true },
                        modifier = Modifier.testTag("file_vault_add_btn")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = strings.addFile, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        if (showSearch && (files.isNotEmpty() || searchQuery.isNotBlank())) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(if (isBn) "ফাইলের নাম বা টাইপ খুঁজুন..." else "Search filename or extension...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .testTag("file_vault_search_input")
            )
        }

        if (multiSelectMode && selectedIds.isNotEmpty()) {
            val selectedFiles = files.filter { it.id in selectedIds }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${selectedFiles.size} selected", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { onShareFiles(selectedFiles) }) { Text(strings.share) }
                        TextButton(onClick = { onExportZip(selectedFiles) }) { Text("ZIP") }
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .padding(vertical = 28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.CloudUpload, null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(strings.noResults, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { showAddChooser = true }) {
                        Text(strings.addFile)
                    }
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 76.dp)
            ) {
                items(filtered, key = { it.id }) { file ->
                    FileCompactRowCard(
                        strings = strings,
                        file = file,
                        progress = downloadProgress[file.id],
                        multiSelectMode = multiSelectMode,
                        isSelected = file.id in selectedIds,
                        onToggleSelect = {
                            selectedIds = if (file.id in selectedIds) selectedIds - file.id else selectedIds + file.id
                        },
                        onOpen = { onOpenFile(file) },
                        onDownload = { onDownloadFile(file) },
                        onSaveToDevice = {
                            saveToDeviceTarget = file
                            saveDocLauncher.launch(file.originalFilename)
                        },
                        onShare = { onShareFiles(listOf(file)) },
                        onRename = { renameTarget = file },
                        onEditDesc = { descTarget = file },
                        onRemoveLocalCopy = { onRemoveLocalCopy(file) },
                        onDelete = { deleteTarget = file },
                        onMoveFile = onMoveFile?.let { cb -> { cb(file) } },
                        onInsertImageToNote = onInsertImageToNote?.let { cb -> { cb(file) } },
                        onOpenExternal = onOpenExternalFile?.let { cb -> { cb(file) } }
                    )
                }
            }
        }
    }

    // >1 GB Large File Confirmation Dialog (shows each large file's name and size)
    pendingLargeConfirm?.let { itemsList ->
        val largeFiles = itemsList.filter { it.third > largeFileThresholdBytes }
        val totalSize = itemsList.sumOf { it.third }
        AlertDialog(
            onDismissRequest = { pendingLargeConfirm = null },
            title = { Text("Large File Confirmation (> ${DateFormatters.formatBytes(largeFileThresholdBytes)})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Total selected: ${itemsList.size} file(s), ${DateFormatters.formatBytes(totalSize)}")
                    largeFiles.forEach { (_, name, size) ->
                        Text("• $name (${DateFormatters.formatBytes(size)})", fontWeight = FontWeight.SemiBold)
                    }
                    Text("Confirm importing and queuing these large files for Drive sync?")
                }
            },
            confirmButton = {
                Button(onClick = {
                    val uris = itemsList.map { it.first }
                    pendingLargeConfirm = null
                    onImportFiles(uris, null)
                }) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(onClick = { pendingLargeConfirm = null }) { Text(strings.cancel) }
            }
        )
    }

    // Optional short Display Name prompt for single file (e.g. "FIR" -> FIR.pdf / 05-Parent-FIR-01.pdf)
    pendingSingleNamePrompt?.let { (uri, originalName, _) ->
        val ext = originalName.substringAfterLast('.', "")
        var baseName by remember(originalName) { mutableStateOf(originalName.substringBeforeLast('.')) }
        AlertDialog(
            onDismissRequest = { pendingSingleNamePrompt = null },
            title = { Text(strings.addFile) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = baseName,
                        onValueChange = { baseName = it },
                        label = { Text("Short Display Name (e.g. FIR)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (ext.isNotBlank()) {
                        Text("Extension preserved: .$ext", style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    pendingSingleNamePrompt = null
                    onImportFiles(listOf(uri), baseName)
                }) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(onClick = { pendingSingleNamePrompt = null }) { Text(strings.cancel) }
            }
        )
    }

    if (showAddChooser) {
        AlertDialog(
            onDismissRequest = { showAddChooser = false },
            title = { Text(strings.addFile) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(
                        onClick = {
                            showAddChooser = false
                            runCatching {
                                pickGalleryMediaLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            }.onFailure {
                                pickFilesLauncher.launch(arrayOf("image/*", "video/*"))
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("add_file_gallery_btn")
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.chooseFromGallery)
                    }
                    FilledTonalButton(
                        onClick = {
                            showAddChooser = false
                            requestCameraOrLaunch()
                        },
                        modifier = Modifier.fillMaxWidth().testTag("add_file_camera_btn")
                    ) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.takePhotoCamera)
                    }
                    OutlinedButton(
                        onClick = {
                            showAddChooser = false
                            pickFilesLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth().testTag("add_file_picker_btn")
                    ) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.chooseFromDevice)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showAddChooser = false }) { Text(strings.cancel) }
            }
        )
    }

    pendingCameraNamePrompt?.let { tempFile ->
        var baseName by remember(tempFile.absolutePath) { mutableStateOf(tempFile.nameWithoutExtension) }
        AlertDialog(
            onDismissRequest = {
                runCatching { tempFile.delete() }
                pendingCameraNamePrompt = null
            },
            title = { Text(strings.takePhotoCamera) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = baseName,
                        onValueChange = { baseName = it },
                        label = { Text("Short Display Name (e.g. Spot_Photo)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Extension: .jpg", style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    pendingCameraNamePrompt = null
                    onImportCameraPhoto(tempFile, baseName)
                }) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(onClick = {
                    runCatching { tempFile.delete() }
                    pendingCameraNamePrompt = null
                }) { Text(strings.cancel) }
            }
        )
    }

    renameTarget?.let { target ->
        var newBase by remember(target.id) { mutableStateOf(target.userBaseName) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(strings.rename) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = newBase,
                        onValueChange = { newBase = it },
                        label = { Text("Display Name Base") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Extension .${target.extension} stays intact; storage name will regenerate automatically.", style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onRenameFile(target, newBase)
                    renameTarget = null
                }, enabled = newBase.isNotBlank()) { Text(strings.confirm) }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text(strings.cancel) } }
        )
    }

    descTarget?.let { target ->
        var desc by remember(target.id) { mutableStateOf(target.description) }
        AlertDialog(
            onDismissRequest = { descTarget = null },
            title = { Text("Edit Description") },
            text = {
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("Description") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateFileDescription(target, desc)
                    descTarget = null
                }) { Text(strings.confirm) }
            },
            dismissButton = { TextButton(onClick = { descTarget = null }) { Text(strings.cancel) } }
        )
    }

    deleteTarget?.let { target ->
        var alsoCloud by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("${strings.delete}: ${target.displayName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Storage name: ${target.storageName}")
                    Text("Moving to Recycle Bin keeps the file recoverable for 30 days.")
                    if (target.driveFileId != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = alsoCloud, onCheckedChange = { alsoCloud = it })
                            Text("Also delete from Google Drive")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteFile(target, alsoCloud)
                    deleteTarget = null
                }) { Text(strings.delete, color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(strings.cancel) } }
        )
    }
}

@Composable
private fun FileCompactRowCard(
    strings: AppStrings,
    file: VaultFileEntity,
    progress: Float?,
    multiSelectMode: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onSaveToDevice: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onEditDesc: () -> Unit,
    onRemoveLocalCopy: () -> Unit,
    onDelete: () -> Unit,
    onMoveFile: (() -> Unit)? = null,
    onInsertImageToNote: (() -> Unit)? = null,
    onOpenExternal: (() -> Unit)? = null
) {
    var showMenu by remember { mutableStateOf(false) }
    val (typeIcon, typeColor) = remember(file.extension, file.mimeType) { resolveFileVisual(file.extension, file.mimeType) }

    val statusIcon = when (file.storageStatus) {
        FileStorageStatus.LOCAL.name -> Icons.Filled.Smartphone
        FileStorageStatus.CLOUD_ONLY.name -> Icons.Filled.CloudQueue
        else -> Icons.Filled.CloudDone
    }
    val statusTint = when (file.storageStatus) {
        FileStorageStatus.LOCAL.name -> Color(0xFF15803D)
        else -> MaterialTheme.colorScheme.primary
    }
    val friendlyType = remember(file.extension, file.mimeType) {
        val e = file.extension.lowercase()
        when {
            e == "pdf" -> "PDF"
            e in listOf("doc", "docx", "rtf", "odt") -> "Word"
            e in listOf("xls", "xlsx", "csv", "ods") -> "Excel"
            e in listOf("jpg", "jpeg", "png", "webp", "gif", "bmp") || file.mimeType.startsWith("image/") -> "Image"
            e in listOf("mp4", "mkv", "mov", "avi", "webm") || file.mimeType.startsWith("video/") -> "Video"
            e in listOf("mp3", "wav", "m4a", "aac", "ogg") || file.mimeType.startsWith("audio/") -> "Audio"
            e.isNotBlank() -> e.uppercase()
            else -> "FILE"
        }
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (multiSelectMode) {
                    Checkbox(checked = isSelected, onCheckedChange = { onToggleSelect() })
                }

                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(typeColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = typeIcon,
                        contentDescription = file.extension,
                        tint = typeColor,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(Modifier.width(12.dp))

                // Tapping filename opens directly
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { if (multiSelectMode) onToggleSelect() else onOpen() }
                        .padding(vertical = 4.dp)
                ) {
                    Text(
                        text = file.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${DateFormatters.formatBytes(file.sizeBytes)} · $friendlyType",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }

                // Inline Status Icon
                Icon(
                    imageVector = statusIcon,
                    contentDescription = file.storageStatus,
                    tint = statusTint,
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .size(20.dp)
                )

                // Share Icon (Native Sharesheet)
                IconButton(onClick = onShare) {
                    Icon(
                        Icons.Filled.Share,
                        contentDescription = strings.share,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Three-dot Menu
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = "File options",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Open / Preview") },
                            leadingIcon = { Icon(Icons.Filled.Visibility, null) },
                            onClick = { showMenu = false; onOpen() }
                        )
                        if (onOpenExternal != null) {
                            DropdownMenuItem(
                                text = { Text(strings.openExternalApp) },
                                leadingIcon = { Icon(Icons.Filled.OpenInNew, null) },
                                onClick = { showMenu = false; onOpenExternal() }
                            )
                        }
                        if (file.driveFileId != null) {
                            DropdownMenuItem(
                                text = { Text(strings.download) },
                                leadingIcon = { Icon(Icons.Filled.Download, null) },
                                onClick = { showMenu = false; onDownload() }
                            )
                        }
                        if (file.localPath != null) {
                            DropdownMenuItem(
                                text = { Text("Save to Device") },
                                leadingIcon = { Icon(Icons.Filled.SaveAlt, null) },
                                onClick = { showMenu = false; onSaveToDevice() }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(strings.share) },
                            leadingIcon = { Icon(Icons.Filled.Share, null) },
                            onClick = { showMenu = false; onShare() }
                        )
                        DropdownMenuItem(
                            text = { Text(strings.rename) },
                            leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, null) },
                            onClick = { showMenu = false; onRename() }
                        )
                        DropdownMenuItem(
                            text = { Text("Edit Description") },
                            leadingIcon = { Icon(Icons.Filled.Description, null) },
                            onClick = { showMenu = false; onEditDesc() }
                        )
                        if (onMoveFile != null) {
                            DropdownMenuItem(
                                text = { Text(strings.moveTo) },
                                leadingIcon = { Icon(Icons.Filled.DriveFileMove, null) },
                                onClick = { showMenu = false; onMoveFile() }
                            )
                        }
                        val isImageFile = file.mimeType.startsWith("image/") ||
                            file.extension.lowercase() in listOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
                        if (isImageFile && onInsertImageToNote != null) {
                            DropdownMenuItem(
                                text = { Text(strings.moveToNote) },
                                leadingIcon = { Icon(Icons.Filled.NoteAdd, null) },
                                onClick = { showMenu = false; onInsertImageToNote() }
                            )
                        }
                        if (file.localPath != null && file.driveFileId != null) {
                            DropdownMenuItem(
                                text = { Text("Remove Local Copy") },
                                leadingIcon = { Icon(Icons.Filled.CleaningServices, null) },
                                onClick = { showMenu = false; onRemoveLocalCopy() }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(strings.delete, color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { showMenu = false; onDelete() }
                        )
                    }
                }
            }

            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(3.dp)
                )
            }
        }
    }
}

private fun resolveFileVisual(ext: String, mime: String): Pair<ImageVector, Color> {
    val e = ext.lowercase()
    return when {
        e == "pdf" || mime == "application/pdf" -> Icons.Filled.PictureAsPdf to PdfIconRed
        e in listOf("doc", "docx", "rtf", "odt") -> Icons.Filled.Description to WordIconBlue
        e in listOf("xls", "xlsx", "csv", "ods") -> Icons.Filled.TableChart to ExcelIconGreen
        e in listOf("jpg", "jpeg", "png", "webp", "gif", "bmp") || mime.startsWith("image/") ->
            Icons.Filled.Image to ImageIconOrange
        e in listOf("mp4", "mkv", "mov", "avi", "webm") || mime.startsWith("video/") ->
            Icons.Filled.VideoFile to VideoIconPurple
        e in listOf("mp3", "wav", "m4a", "aac", "ogg") || mime.startsWith("audio/") ->
            Icons.Filled.AudioFile to VideoIconPurple
        e in listOf("zip", "rar", "7z", "tar", "gz") -> Icons.Filled.FolderZip to OtherFileTeal
        else -> Icons.Filled.InsertDriveFile to OtherFileTeal
    }
}
