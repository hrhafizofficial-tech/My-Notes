package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.AppStrings
import com.example.core.DateFormatters
import com.example.data.preferences.*

@Composable
fun SettingsScreen(
    strings: AppStrings,
    prefs: UserPreferencesState,
    localStorageBytes: Long,
    cacheBytes: Long,
    hasNotificationPermission: Boolean,
    canExactAlarm: Boolean,
    onUpdateTheme: (ThemePreset, Long, AppearanceMode) -> Unit,
    onUpdateLanguage: (AppLanguage) -> Unit,
    onUpdateIconStyle: (CategoryIconStyle) -> Unit,
    onUpdateSyncPrefs: (Boolean, Boolean, Boolean, Long) -> Unit,
    onClearCache: () -> Unit,
    onUpdateNotificationsEnabled: (Boolean) -> Unit,
    onUpdateExternalPdfImage: (Boolean) -> Unit,
    onSetupPin: (String, Int) -> Unit,
    onDisablePin: () -> Unit,
    onUpdateLockTimeout: (Int) -> Unit,
    onLockNow: () -> Unit,
    onOpenCloudStorage: () -> Unit,
    onOpenBackupRestore: () -> Unit,
    onOpenRecycleBin: () -> Unit,
    onOpenVersionHistory: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenPhoneTransfer: () -> Unit
) {
    val context = LocalContext.current
    var showThemeDialog by remember { mutableStateOf(false) }
    var showSyncPrefsDialog by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var notifGranted by remember(hasNotificationPermission) { mutableStateOf(hasNotificationPermission) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifGranted = granted
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(strings.settingsTitle, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        }

        // 1. Appearance & Personalization
        item { SettingsGroupHeader(strings.groupAppearance) }
        item {
            SettingsCard {
                SettingsRowItem(
                    icon = Icons.Filled.Palette,
                    title = strings.themeAppearance,
                    subtitle = "${if (prefs.language == AppLanguage.BN) prefs.themePreset.labelBn else prefs.themePreset.labelEn} • ${prefs.appearanceMode.name}",
                    onClick = { showThemeDialog = true },
                    modifier = Modifier.testTag("settings_theme_btn")
                )
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Filled.Language, null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text(strings.languageLabel, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text("Dates/Times always stay in English", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = prefs.language == AppLanguage.BN,
                            onClick = { onUpdateLanguage(AppLanguage.BN) },
                            label = { Text("বাংলা") }
                        )
                        FilterChip(
                            selected = prefs.language == AppLanguage.EN,
                            onClick = { onUpdateLanguage(AppLanguage.EN) },
                            label = { Text("EN") }
                        )
                    }
                }
                HorizontalDivider()
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(strings.defaultIconStyle, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CategoryIconStyle.entries.forEach { st ->
                            FilterChip(
                                selected = prefs.iconStyle == st,
                                onClick = { onUpdateIconStyle(st) },
                                label = { Text(st.name) }
                            )
                        }
                    }
                }
            }
        }

        // 2. Cloud & Storage (Cloud Summary ONLY in Cloud Storage!)
        item { SettingsGroupHeader(strings.groupCloudStorage) }
        item {
            SettingsCard {
                SettingsRowItem(
                    icon = Icons.Filled.Cloud,
                    title = strings.cloudStorage,
                    subtitle = prefs.googleEmail ?: "Connect Google Drive Account",
                    onClick = onOpenCloudStorage,
                    modifier = Modifier.testTag("settings_cloud_storage_btn")
                )
                HorizontalDivider()
                SettingsRowItem(
                    icon = Icons.Filled.Sync,
                    title = strings.syncPrefs,
                    subtitle = "Wi-Fi preferred: ${prefs.wifiPreferred} • Mobile upload: ${prefs.uploadFilesOnMobileData}",
                    onClick = { showSyncPrefsDialog = true }
                )
                HorizontalDivider()
                SettingsRowItem(
                    icon = Icons.Filled.Storage,
                    title = strings.localStorageCache,
                    subtitle = "Vault: ${DateFormatters.formatBytes(localStorageBytes)} • Cache: ${DateFormatters.formatBytes(cacheBytes)} (Tap to clear cache)",
                    onClick = onClearCache
                )
                HorizontalDivider()
                SettingsRowItem(
                    icon = Icons.Filled.Backup,
                    title = strings.backupRestore,
                    subtitle = "Interval: ${if (prefs.backupIntervalDays == 0) "Manual Only" else "${prefs.backupIntervalDays} Days"} • AES-256-GCM",
                    onClick = onOpenBackupRestore,
                    modifier = Modifier.testTag("settings_backup_btn")
                )
                HorizontalDivider()
                SettingsRowItem(
                    icon = Icons.Filled.DeleteSweep,
                    title = strings.recycleBin,
                    subtitle = "30-day shared recovery",
                    onClick = onOpenRecycleBin
                )
                HorizontalDivider()
                SettingsRowItem(
                    icon = Icons.Filled.History,
                    title = strings.versionHistory,
                    subtitle = "Track & restore prior versions",
                    onClick = onOpenVersionHistory
                )
                HorizontalDivider()
                SettingsRowItem(
                    icon = Icons.Filled.QrCode2,
                    title = strings.newPhoneTransfer,
                    subtitle = "Direct Local Wi-Fi + QR Pairing",
                    onClick = onOpenPhoneTransfer
                )
            }
        }

        // 3. File Preferences
        item { SettingsGroupHeader(strings.groupFilePrefs) }
        item {
            SettingsCard {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(strings.fileOpeningPrefs, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text("Always open PDF & Images in External Apps", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = prefs.openExternalAlwaysForPdfAndImages,
                        onCheckedChange = onUpdateExternalPdfImage
                    )
                }
                HorizontalDivider()
                SettingsRowItem(
                    icon = Icons.Filled.IosShare,
                    title = strings.sharingExport,
                    subtitle = "Notes/Tasks → PDF & Word (.docx) • Batch Files → ZIP",
                    onClick = { showAboutDialog = true }
                )
            }
        }

        // 4. App Controls
        item { SettingsGroupHeader(strings.groupAppControls) }
        item {
            SettingsCard {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(strings.notificationsReminders, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                "Permission: ${if (notifGranted) "Granted" else "Denied"} • Exact Alarm: ${if (canExactAlarm) "Enabled" else "Inexact fallback"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = prefs.notificationsEnabled, onCheckedChange = onUpdateNotificationsEnabled)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!notifGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            OutlinedButton(onClick = { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                                Text("Grant Notification")
                            }
                        }
                        if (!canExactAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            OutlinedButton(onClick = {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
                                }
                            }) {
                                Text("Exact Alarm Settings")
                            }
                        }
                    }
                }
                HorizontalDivider()
                SettingsRowItem(
                    icon = Icons.Filled.Lock,
                    title = strings.securityAppLock,
                    subtitle = if (prefs.pinEnabled) "PIN Active • Timeout: ${prefs.lockTimeoutSeconds}s (PIN Only)" else "PIN Not Set (Tap to Configure)",
                    onClick = { showPinDialog = true },
                    modifier = Modifier.testTag("settings_pin_btn")
                )
                HorizontalDivider()
                SettingsRowItem(
                    icon = Icons.Filled.BugReport,
                    title = strings.errorLogsDiagnostics,
                    subtitle = "30-day sanitized logs & diagnostic report",
                    onClick = onOpenDiagnostics
                )
                HorizontalDivider()
                SettingsRowItem(
                    icon = Icons.Filled.Info,
                    title = strings.aboutApp,
                    subtitle = "My Notes v1.0 • Free-Tier-First • Zero Paid Billing",
                    onClick = { showAboutDialog = true }
                )
            }
        }
    }

    if (showThemeDialog) {
        ThemeEditorDialog(
            strings = strings,
            currentPreset = prefs.themePreset,
            currentCustomHex = prefs.customColorHex,
            currentMode = prefs.appearanceMode,
            isBn = prefs.language == AppLanguage.BN,
            onDismiss = { showThemeDialog = false },
            onApply = { preset, customHex, mode ->
                onUpdateTheme(preset, customHex, mode)
                showThemeDialog = false
            }
        )
    }

    if (showSyncPrefsDialog) {
        var textMob by remember { mutableStateOf(prefs.syncTextOnMobileData) }
        var filesMob by remember { mutableStateOf(prefs.uploadFilesOnMobileData) }
        var wifiPref by remember { mutableStateOf(prefs.wifiPreferred) }
        var thresholdGb by remember { mutableStateOf((prefs.largeFileThresholdBytes / (1024L * 1024L * 1024L)).coerceAtLeast(1L).toString()) }
        AlertDialog(
            onDismissRequest = { showSyncPrefsDialog = false },
            title = { Text(strings.syncPrefs) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Text/Metadata on Mobile Data", modifier = Modifier.weight(1f))
                        Switch(checked = textMob, onCheckedChange = { textMob = it })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Upload Files on Mobile Data", modifier = Modifier.weight(1f))
                        Switch(checked = filesMob, onCheckedChange = { filesMob = it })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Prefer Wi-Fi when available", modifier = Modifier.weight(1f))
                        Switch(checked = wifiPref, onCheckedChange = { wifiPref = it })
                    }
                    OutlinedTextField(
                        value = thresholdGb,
                        onValueChange = { thresholdGb = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Large File Confirm Threshold (GB)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val gb = thresholdGb.toLongOrNull()?.coerceAtLeast(1L) ?: 1L
                    onUpdateSyncPrefs(textMob, filesMob, wifiPref, gb * 1024L * 1024L * 1024L)
                    showSyncPrefsDialog = false
                }) { Text(strings.confirm) }
            },
            dismissButton = { TextButton(onClick = { showSyncPrefsDialog = false }) { Text(strings.cancel) } }
        )
    }

    if (showPinDialog) {
        var newPin by remember { mutableStateOf("") }
        var confirmPin by remember { mutableStateOf("") }
        var timeoutSec by remember { mutableIntStateOf(prefs.lockTimeoutSeconds) }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text(strings.securityAppLock) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("PIN Only (Biometric disabled by security policy).", style = MaterialTheme.typography.labelSmall)
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { if (it.length <= 8 && it.all { c -> c.isDigit() }) newPin = it },
                        label = { Text("New PIN (4-8 digits)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { if (it.length <= 8 && it.all { c -> c.isDigit() }) confirmPin = it },
                        label = { Text("Confirm PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    Text("Auto-lock Timeout", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "Immediate", 60 to "1m", 300 to "5m").forEach { (sec, lbl) ->
                            FilterChip(
                                selected = timeoutSec == sec,
                                onClick = {
                                    timeoutSec = sec
                                    onUpdateLockTimeout(sec)
                                },
                                label = { Text(lbl) }
                            )
                        }
                    }
                    if (prefs.pinEnabled) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { showPinDialog = false; onLockNow() }) { Text("Lock Now") }
                            TextButton(onClick = { showPinDialog = false; onDisablePin() }) {
                                Text("Disable PIN", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSetupPin(newPin, timeoutSec)
                        showPinDialog = false
                    },
                    enabled = newPin.length >= 4 && newPin == confirmPin
                ) { Text(strings.confirm) }
            },
            dismissButton = { TextButton(onClick = { showPinDialog = false }) { Text(strings.cancel) } }
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("My Notes") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("• Local-first Android Room database + Direct Google Drive (drive.file) sync.")
                    Text("• Free-tier-first architecture: Zero paid hosting, zero billing accounts, zero automatic upgrades.")
                    Text("• Companion PC Web App Keyboard Shortcuts:")
                    Text("  Search: Ctrl/Cmd+K • Save: Ctrl/Cmd+S • New Note: Ctrl+Shift+N • New Task: Ctrl+Alt+N • Undo/Redo: Ctrl+Z / Ctrl+Y", style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = { TextButton(onClick = { showAboutDialog = false }) { Text("OK") } }
        )
    }
}

@Composable
private fun ThemeEditorDialog(
    strings: AppStrings,
    currentPreset: ThemePreset,
    currentCustomHex: Long,
    currentMode: AppearanceMode,
    isBn: Boolean,
    onDismiss: () -> Unit,
    onApply: (ThemePreset, Long, AppearanceMode) -> Unit
) {
    var selectedPreset by remember { mutableStateOf(currentPreset) }
    var customHex by remember { mutableLongStateOf(currentCustomHex) }
    var mode by remember { mutableStateOf(currentMode) }
    val customPalette = listOf(0xFF1565C0, 0xFF0E7C5B, 0xFFD95B16, 0xFF6B3FA0, 0xFF142B4F, 0xFF00796B, 0xFFC2185B, 0xFF2E8B57, 0xFF334155)

    val previewColor = Color(if (selectedPreset == ThemePreset.CUSTOM) customHex else selectedPreset.primaryHex)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.themeAppearance) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Live Preview Banner
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = previewColor,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Live Theme Preview • ${if (isBn) selectedPreset.labelBn else selectedPreset.labelEn}",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                Text("Appearance Mode", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppearanceMode.entries.forEach { m ->
                        FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m.name) })
                    }
                }

                Text("Presets", style = MaterialTheme.typography.labelMedium)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ThemePreset.entries.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            row.forEach { p ->
                                FilterChip(
                                    selected = selectedPreset == p,
                                    onClick = { selectedPreset = p },
                                    label = { Text(if (isBn) p.labelBn else p.labelEn, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                if (selectedPreset == ThemePreset.CUSTOM) {
                    Text("Custom Main Color", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        customPalette.forEach { hex ->
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(hex))
                                    .border(if (customHex == hex) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    .clickable { customHex = hex }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    selectedPreset = ThemePreset.OCEAN_BLUE
                    mode = AppearanceMode.SYSTEM
                }) { Text("Reset") }
                Button(onClick = { onApply(selectedPreset, customHex, mode) }) { Text("Apply Theme") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    )
}

@Composable
private fun SettingsGroupHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(content = content)
    }
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
