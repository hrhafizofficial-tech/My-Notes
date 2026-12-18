package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.AppStrings
import com.example.core.DateFormatters
import com.example.data.backup.RestoreMode
import com.example.data.drive.BackupPreviewInfo
import com.example.data.drive.SyncStatus
import com.example.data.local.entity.*
import com.example.data.preferences.UserPreferencesState
import com.example.data.transfer.TransferState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudStorageScreen(
    strings: AppStrings,
    prefs: UserPreferencesState,
    syncStatus: SyncStatus,
    queue: List<SyncQueueEntity>,
    conflicts: List<ConflictEntity>,
    appSigningSha1: String,
    onBack: () -> Unit,
    onConnectGoogleDrive: () -> Unit,
    onDisconnectGoogle: () -> Unit,
    onSyncNow: () -> Unit,
    onResolveConflict: (ConflictEntity, Boolean) -> Unit,
    onCopiedMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                title = { Text(strings.cloudStorage, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Google Drive Account (OAuth 2.0 • drive.file)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        if (prefs.driveConsentGranted) {
                            Text("${prefs.googleName ?: "Connected"} (${prefs.googleEmail ?: "Authorized"})")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = onSyncNow, modifier = Modifier.testTag("cloud_sync_now_btn")) {
                                    Text("Sync Now")
                                }
                                OutlinedButton(onClick = onDisconnectGoogle) {
                                    Text("Disconnect (Keep Local)")
                                }
                            }
                        } else {
                            Text("Not connected. Android works 100% offline/local-first without Drive.", style = MaterialTheme.typography.bodySmall)
                            Button(onClick = onConnectGoogleDrive, modifier = Modifier.testTag("cloud_connect_drive_btn")) {
                                Text("Connect Google Drive")
                            }
                            HorizontalDivider()
                            Text(
                                "If you see 'unregistered on api console', verify Android OAuth Client ID (${context.getString(com.example.R.string.google_android_client_id)}) and enable Google Drive API in Google Cloud Console:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text("Package: ${context.packageName}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                            Text("SHA-1: $appSigningSha1", style = MaterialTheme.typography.labelSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    clipboard.setText(AnnotatedString(context.packageName))
                                    onCopiedMessage("Package name copied")
                                }) { Text("Copy Package") }
                                OutlinedButton(onClick = {
                                    clipboard.setText(AnnotatedString(appSigningSha1))
                                    onCopiedMessage("SHA-1 copied")
                                }) { Text("Copy SHA-1") }
                            }
                        }
                    }
                }
            }

            item {
                val usedFraction = if (prefs.driveStorageLimitBytes > 0) {
                    (prefs.driveStorageUsedBytes.toFloat() / prefs.driveStorageLimitBytes.toFloat()).coerceIn(0f, 1f)
                } else 0f
                Card(shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Free-Tier Storage & API Quota Monitor", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        LinearProgressIndicator(progress = { usedFraction }, modifier = Modifier.fillMaxWidth())
                        Text(
                            "Drive Storage: ${DateFormatters.formatBytes(prefs.driveStorageUsedBytes)} / ${DateFormatters.formatBytes(prefs.driveStorageLimitBytes)}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "Note: Free Google Drive storage is shared with Gmail, Drive, and Google Photos. If free quota ends, Cloud sync pauses safely while Local Data remains intact.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text("Drive API Calls Today: ${prefs.apiCallsToday} (Delta Sync + Backoff active)", style = MaterialTheme.typography.labelSmall)
                        Text("Last Sync: ${DateFormatters.formatDateTime(prefs.lastSyncAt)}", style = MaterialTheme.typography.labelSmall)
                        Text("Status: ${syncStatus.javaClass.simpleName}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        if (!prefs.driveRootFolderId.isNullOrBlank()) {
                            Text("Folder: My Notes/ (ID: ${prefs.driveRootFolderId.take(12)}...)", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            if (conflicts.isNotEmpty()) {
                item {
                    Text("Sync Conflicts (${conflicts.size})", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                }
                items(conflicts, key = { it.id }) { c ->
                    Card(shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${c.entityType}: ${c.title}", fontWeight = FontWeight.Bold)
                            Text("Local: ${DateFormatters.formatDateTime(c.localUpdatedAt)} • Cloud: ${DateFormatters.formatDateTime(c.remoteUpdatedAt)}", style = MaterialTheme.typography.labelSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { onResolveConflict(c, true) }) { Text("Keep Local") }
                                OutlinedButton(onClick = { onResolveConflict(c, false) }) { Text("Keep Cloud") }
                            }
                        }
                    }
                }
            }

            item {
                Text("Pending Sync Queue (${queue.size})", style = MaterialTheme.typography.titleMedium)
            }
            if (queue.isEmpty()) {
                item { Text("All local changes synced or no pending items.", style = MaterialTheme.typography.bodySmall) }
            } else {
                items(queue, key = { it.id }) { item ->
                    ListItem(
                        headlineContent = { Text("${item.entityType} • ${item.operation}") },
                        supportingContent = { Text("Status: ${item.status} • Retries: ${item.retryCount} ${item.lastError ?: ""}") }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupRestoreScreen(
    strings: AppStrings,
    prefs: UserPreferencesState,
    backups: List<BackupPreviewInfo>,
    onBack: () -> Unit,
    onRefreshBackups: () -> Unit,
    onSetupPassphrase: (String) -> Unit,
    onRotatePassphrase: (String, String) -> Unit,
    onUpdateInterval: (Int) -> Unit,
    onCreateBackupNow: () -> Unit,
    onRestoreBackup: (BackupPreviewInfo, String, RestoreMode) -> Unit,
    onShareBackupFile: (BackupPreviewInfo) -> Unit,
    onImportBackupFile: (Uri) -> Unit
) {
    LaunchedEffect(Unit) { onRefreshBackups() }

    val importBackupPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportBackupFile(uri)
    }

    var showSetupPassDialog by remember { mutableStateOf(false) }
    var showRotatePassDialog by remember { mutableStateOf(false) }
    var restoreTarget by remember { mutableStateOf<BackupPreviewInfo?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                ),
                title = { Text(strings.backupRestore, fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Zero-Knowledge Recovery Secret (AES-256-GCM + PBKDF2)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Google Account login alone cannot decrypt backups. Never lose your Recovery Passphrase—keep an offline copy. Losing it makes encrypted backups unrecoverable.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!prefs.hasRecoveryPassphrase) {
                                Button(onClick = { showSetupPassDialog = true }) { Text("Set Recovery Passphrase") }
                            } else {
                                Text("Key Version: v${prefs.activeKeyVersion}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                OutlinedButton(onClick = { showRotatePassDialog = true }) { Text("Rotate Passphrase") }
                            }
                        }
                    }
                }
            }

            item {
                Card(shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Automatic Backup Schedule", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(3 to "3 Days (Default)", 4 to "4 Days", 0 to "Manual Only").forEach { (days, lbl) ->
                                FilterChip(
                                    selected = prefs.backupIntervalDays == days,
                                    onClick = { onUpdateInterval(days) },
                                    label = { Text(lbl) }
                                )
                            }
                        }
                        Text("Last Backup: ${DateFormatters.formatDateTime(prefs.lastBackupAt)}", style = MaterialTheme.typography.labelSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onCreateBackupNow,
                                enabled = prefs.hasRecoveryPassphrase
                            ) { Text("Create Encrypted Backup") }
                            OutlinedButton(onClick = onRefreshBackups) { Text("Scan Drive") }
                        }
                        OutlinedButton(onClick = { importBackupPicker.launch(arrayOf("application/json", "*/*")) }) {
                            Icon(Icons.Filled.FileOpen, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Import Backup File (.enc.json)")
                        }
                    }
                }
            }

            item { Text("Available Backups (${backups.size})", style = MaterialTheme.typography.titleMedium) }
            items(backups, key = { it.backupId }) { b ->
                Card(shape = RoundedCornerShape(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(b.backupName, fontWeight = FontWeight.SemiBold)
                            Text("${b.deviceName} • ${DateFormatters.formatDateTime(b.createdAt)}", style = MaterialTheme.typography.labelSmall)
                            Text("${b.recordCount} records • ${DateFormatters.formatBytes(b.sizeBytes)} • Key v${b.keyVersion}", style = MaterialTheme.typography.labelSmall)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (b.driveFileId == null) {
                                IconButton(onClick = { onShareBackupFile(b) }) {
                                    Icon(Icons.Filled.Share, contentDescription = "Share / Save Backup")
                                }
                            }
                            Button(onClick = { restoreTarget = b }) { Text(strings.restore) }
                        }
                    }
                }
            }
        }
    }

    if (showSetupPassDialog) {
        var pass by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSetupPassDialog = false },
            title = { Text("Create Recovery Passphrase") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Write this passphrase down offline. It is NEVER stored on Google Drive or in logs.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Passphrase (min 8 chars)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    OutlinedTextField(value = confirm, onValueChange = { confirm = it }, label = { Text("Confirm Passphrase") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = { onSetupPassphrase(pass); showSetupPassDialog = false }, enabled = pass.length >= 8 && pass == confirm) {
                    Text(strings.confirm)
                }
            },
            dismissButton = { TextButton(onClick = { showSetupPassDialog = false }) { Text(strings.cancel) } }
        )
    }

    if (showRotatePassDialog) {
        var oldPass by remember { mutableStateOf("") }
        var newPass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showRotatePassDialog = false },
            title = { Text("Rotate Recovery Passphrase") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Old backups remain decryptable after key rotation.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = oldPass, onValueChange = { oldPass = it }, label = { Text("Current Passphrase") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    OutlinedTextField(value = newPass, onValueChange = { newPass = it }, label = { Text("New Passphrase (min 8 chars)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = { onRotatePassphrase(oldPass, newPass); showRotatePassDialog = false }, enabled = oldPass.isNotBlank() && newPass.length >= 8) {
                    Text("Rotate Key")
                }
            },
            dismissButton = { TextButton(onClick = { showRotatePassDialog = false }) { Text(strings.cancel) } }
        )
    }

    restoreTarget?.let { target ->
        var pass by remember { mutableStateOf("") }
        var mode by remember { mutableStateOf(RestoreMode.MERGE) }
        AlertDialog(
            onDismissRequest = { restoreTarget = null },
            title = { Text("Restore Preview") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${target.backupName}\nDevice: ${target.deviceName}\nDate: ${DateFormatters.formatDateTime(target.createdAt)}\nRecords: ${target.recordCount}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = mode == RestoreMode.MERGE, onClick = { mode = RestoreMode.MERGE }, label = { Text("Merge (Safe)") })
                        FilterChip(selected = mode == RestoreMode.REPLACE, onClick = { mode = RestoreMode.REPLACE }, label = { Text("Replace") })
                    }
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = { Text("Enter Recovery Passphrase") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onRestoreBackup(target, pass, mode)
                    restoreTarget = null
                }, enabled = pass.isNotBlank()) { Text(strings.restore) }
            },
            dismissButton = { TextButton(onClick = { restoreTarget = null }) { Text(strings.cancel) } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecycleBinScreen(
    strings: AppStrings,
    deletedCategories: List<CategoryEntity>,
    deletedTasks: List<TaskEntity>,
    deletedNotes: List<NoteEntity>,
    deletedFiles: List<VaultFileEntity>,
    onBack: () -> Unit,
    onRestore: (String, String) -> Unit,
    onPermanentDelete: (String, String) -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                ),
                title = { Text(strings.recycleBin, fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text("Deleted items are kept for 30 days across Android and Drive, then auto-purged.", style = MaterialTheme.typography.bodySmall)
            }
            items(deletedCategories, key = { "c-${it.id}" }) { item ->
                RecycleBinRow("Category: ${item.name}", item.deletedAt, { onRestore("CATEGORY", item.id) }, { onPermanentDelete("CATEGORY", item.id) })
            }
            items(deletedTasks, key = { "t-${it.id}" }) { item ->
                RecycleBinRow("Task: ${item.title}", item.deletedAt, { onRestore("TASK", item.id) }, { onPermanentDelete("TASK", item.id) })
            }
            items(deletedNotes, key = { "n-${it.id}" }) { item ->
                RecycleBinRow("Note: ${item.title.ifBlank { "Untitled" }}", item.deletedAt, { onRestore("NOTE", item.id) }, { onPermanentDelete("NOTE", item.id) })
            }
            items(deletedFiles, key = { "f-${it.id}" }) { item ->
                RecycleBinRow("File: ${item.displayName}", item.deletedAt, { onRestore("FILE", item.id) }, { onPermanentDelete("FILE", item.id) })
            }
        }
    }
}

@Composable
private fun RecycleBinRow(title: String, deletedAt: Long?, onRestore: () -> Unit, onHardDelete: () -> Unit) {
    Card(shape = RoundedCornerShape(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Medium)
                Text("Deleted: ${DateFormatters.formatDateTime(deletedAt)}", style = MaterialTheme.typography.labelSmall)
            }
            Row {
                IconButton(onClick = onRestore) { Icon(Icons.Filled.RestoreFromTrash, "Restore") }
                IconButton(onClick = onHardDelete) { Icon(Icons.Filled.DeleteForever, "Delete forever", tint = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VersionHistoryScreen(
    strings: AppStrings,
    entries: List<VersionHistoryEntity>,
    onBack: () -> Unit,
    onRestoreVersion: (VersionHistoryEntity) -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                ),
                title = { Text(strings.versionHistory, fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(entries, key = { it.id }) { e ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("${e.entityType}: ${e.title.ifBlank { "Untitled" }} (v${e.version})", fontWeight = FontWeight.SemiBold)
                            Text("${DateFormatters.formatDateTime(e.modifiedAt)} • ${e.deviceName}", style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(onClick = { onRestoreVersion(e) }) { Text(strings.restore) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    strings: AppStrings,
    logs: List<ErrorLogEntity>,
    onBack: () -> Unit,
    onClearLogs: () -> Unit,
    onExportReport: () -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                title = { Text(strings.errorLogsDiagnostics, fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    TextButton(onClick = onExportReport, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
                        Text("Export", fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = onClearLogs, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
                        Text("Clear", fontWeight = FontWeight.SemiBold)
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text("Logs are retained for 30 days and auto-deleted. PINs, OAuth tokens, and recovery secrets are never logged.", style = MaterialTheme.typography.bodySmall)
            }
            if (logs.isEmpty()) {
                item { Text("No errors recorded.", style = MaterialTheme.typography.bodyMedium) }
            } else {
                items(logs, key = { it.id }) { log ->
                    Card(shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text("${log.category}: ${log.message}", fontWeight = FontWeight.SemiBold)
                            if (log.details.isNotBlank()) Text(log.details, style = MaterialTheme.typography.bodySmall)
                            Text(DateFormatters.formatDateTime(log.createdAt), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneTransferScreen(
    strings: AppStrings,
    transferState: TransferState,
    onBack: () -> Unit,
    onStartHosting: () -> Unit,
    onReceivePairing: (String, RestoreMode) -> Unit,
    onStop: () -> Unit
) {
    var pairingInput by remember { mutableStateOf("") }
    var receiveMode by remember { mutableStateOf(RestoreMode.MERGE) }

    DisposableEffect(Unit) {
        onDispose { onStop() }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                ),
                title = { Text(strings.newPhoneTransfer, fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Send to New Phone (Local Wi-Fi + AES-GCM)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        when (transferState) {
                            is TransferState.Idle -> {
                                Button(onClick = onStartHosting) { Text("Generate QR & Start Encrypted Transfer") }
                            }
                            is TransferState.Hosting -> {
                                transferState.qrBitmap?.let { bmp ->
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "Pairing QR Code",
                                        modifier = Modifier.size(220.dp).align(Alignment.CenterHorizontally)
                                    )
                                }
                                Text("Host: ${transferState.payload.hostIp}:${transferState.payload.port} • ${transferState.payload.recordCount} records (${DateFormatters.formatBytes(transferState.payload.payloadBytes)})")
                                OutlinedTextField(
                                    value = transferState.pairingCode,
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Pairing Code (share with receiver)") },
                                    maxLines = 3,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedButton(onClick = onStop) { Text("Cancel") }
                            }
                            is TransferState.Transferring -> {
                                Text(transferState.status)
                                LinearProgressIndicator(progress = { transferState.progress }, modifier = Modifier.fillMaxWidth())
                            }
                            is TransferState.Completed -> {
                                Text("Transfer completed: ${transferState.recordCount} records!", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                Button(onClick = onStartHosting) { Text("Send Again") }
                            }
                            is TransferState.Failed -> {
                                Text("Failed: ${transferState.message}", color = MaterialTheme.colorScheme.error)
                                Button(onClick = onStartHosting) { Text("Retry") }
                            }
                        }
                    }
                }
            }

            item {
                Card(shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Receive from Old Phone", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = pairingInput,
                            onValueChange = { pairingInput = it },
                            label = { Text("Paste QR Pairing Code") },
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = receiveMode == RestoreMode.MERGE, onClick = { receiveMode = RestoreMode.MERGE }, label = { Text("Merge") })
                            FilterChip(selected = receiveMode == RestoreMode.REPLACE, onClick = { receiveMode = RestoreMode.REPLACE }, label = { Text("Replace") })
                        }
                        Button(
                            onClick = { onReceivePairing(pairingInput, receiveMode) },
                            enabled = pairingInput.isNotBlank()
                        ) { Text("Connect & Receive") }
                    }
                }
            }
        }
    }
}
