package com.example.ui.screens

import android.net.Uri
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.AppStrings
import com.example.core.DateFormatters
import com.example.data.local.entity.*
import com.example.data.preferences.CategoryIconStyle
import com.example.ui.components.CategoryIcons
import com.example.ui.components.RichNoteInlineRenderer
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryDetailsScreen(
    strings: AppStrings,
    category: CategoryEntity?,
    notes: List<NoteEntity>,
    files: List<VaultFileEntity>,
    iconStyle: CategoryIconStyle,
    downloadProgress: Map<String, Float>,
    largeFileThresholdBytes: Long,
    initialTab: Int,
    onBack: () -> Unit,
    onEditCategory: (CategoryEntity, String, String, String, Long) -> Unit,
    onDeleteCategory: (CategoryEntity) -> Unit,
    onNewNote: () -> Unit,
    onEditNote: (NoteEntity) -> Unit,
    onDeleteNote: (NoteEntity) -> Unit,
    onToggleCheckbox: (NoteEntity, Int, Boolean) -> Unit,
    onExportNote: (NoteEntity, Boolean) -> Unit,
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
    onCameraMessage: (String) -> Unit
) {
    if (category == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    var selectedTab by remember { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var showOverflow by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var deleteNoteTarget by remember { mutableStateOf<NoteEntity?>(null) }

    val catColor = Color(category.colorHex)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = CategoryIcons.resolve(category.iconName, iconStyle),
                            contentDescription = null,
                            tint = catColor
                        )
                        Text(category.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("cat_back_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { showOverflow = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Menu")
                        }
                        DropdownMenu(expanded = showOverflow, onDismissRequest = { showOverflow = false }) {
                            DropdownMenuItem(
                                text = { Text(strings.editCategory) },
                                leadingIcon = { Icon(Icons.Filled.Edit, null) },
                                onClick = { showOverflow = false; showEditDialog = true }
                            )
                            DropdownMenuItem(
                                text = { Text(strings.delete, color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                                onClick = { showOverflow = false; showDeleteConfirm = true }
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (selectedTab == 0) {
                FloatingActionButton(
                    onClick = onNewNote,
                    modifier = Modifier.testTag("cat_add_note_fab")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = strings.addNote)
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (category.description.isNotBlank()) {
                Text(
                    text = category.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            // Exactly Two Compact Tabs: Notes, Files (No Instructions Tab!)
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("${strings.notesTab} (${notes.size})") },
                    modifier = Modifier.testTag("cat_tab_notes")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("${strings.filesTab} (${files.size})") },
                    modifier = Modifier.testTag("cat_tab_files")
                )
            }

            if (selectedTab == 0) {
                if (notes.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.NoteAdd, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(strings.noResults, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Button(onClick = onNewNote) { Text(strings.addNote) }
                        }
                    }
                } else {
                    // Full Inline, Newest First (no separate Note Details page!)
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(notes, key = { it.id }) { note ->
                            InlineNoteCard(
                                strings = strings,
                                note = note,
                                onEdit = { onEditNote(note) },
                                onDelete = { deleteNoteTarget = note },
                                onToggleCheckbox = { idx, checked -> onToggleCheckbox(note, idx, checked) },
                                onExportPdf = { onExportNote(note, false) },
                                onExportWord = { onExportNote(note, true) }
                            )
                        }
                    }
                }
            } else {
                FileVaultSection(
                    strings = strings,
                    parentTitle = category.name,
                    files = files,
                    downloadProgress = downloadProgress,
                    largeFileThresholdBytes = largeFileThresholdBytes,
                    onInspectFiles = onInspectFiles,
                    onImportFiles = onImportFiles,
                    onOpenFile = onOpenFile,
                    onDownloadFile = onDownloadFile,
                    onSaveFileToDevice = onSaveFileToDevice,
                    onShareFiles = onShareFiles,
                    onRenameFile = onRenameFile,
                    onUpdateFileDescription = onUpdateFileDescription,
                    onRemoveLocalCopy = onRemoveLocalCopy,
                    onDeleteFile = onDeleteFile,
                    onExportZip = onExportZip,
                    onCreateCameraTarget = onCreateCameraTarget,
                    onImportCameraPhoto = onImportCameraPhoto,
                    onCameraMessage = onCameraMessage
                )
            }
        }
    }

    if (showEditDialog) {
        CategoryFormDialog(
            strings = strings,
            existing = category,
            iconStyle = iconStyle,
            onDismiss = { showEditDialog = false },
            onSave = { n, d, i, c ->
                onEditCategory(category, n, d, i, c)
                showEditDialog = false
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("${strings.delete}: ${category.name}") },
            text = { Text("Move this category to Recycle Bin for 30 days? Local and Cloud sync states will be updated safely.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDeleteCategory(category)
                    onBack()
                }) { Text(strings.delete, color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text(strings.cancel) } }
        )
    }

    deleteNoteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteNoteTarget = null },
            title = { Text("${strings.delete}: ${target.title.ifBlank { "Note" }}") },
            text = { Text("Move this note to Recycle Bin (recoverable for 30 days across devices)?") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteNote(target)
                    deleteNoteTarget = null
                }) { Text(strings.delete, color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteNoteTarget = null }) { Text(strings.cancel) } }
        )
    }
}

@Composable
fun InlineNoteCard(
    strings: AppStrings,
    note: NoteEntity,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleCheckbox: (Int, Boolean) -> Unit,
    onExportPdf: () -> Unit,
    onExportWord: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (note.title.isNotBlank()) {
                        Text(note.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "${DateFormatters.formatDateTime(note.updatedAt)} • ${if (note.syncState == SyncState.SYNCED.name) strings.synced else strings.cloudPending}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Note menu")
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Edit") },
                            leadingIcon = { Icon(Icons.Filled.Edit, null) },
                            onClick = { showMenu = false; onEdit() }
                        )
                        DropdownMenuItem(
                            text = { Text("Export PDF") },
                            leadingIcon = { Icon(Icons.Filled.PictureAsPdf, null) },
                            onClick = { showMenu = false; onExportPdf() }
                        )
                        DropdownMenuItem(
                            text = { Text("Export Word (.docx)") },
                            leadingIcon = { Icon(Icons.Filled.Description, null) },
                            onClick = { showMenu = false; onExportWord() }
                        )
                        DropdownMenuItem(
                            text = { Text(strings.delete, color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { showMenu = false; onDelete() }
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

            RichNoteInlineRenderer(
                bodyJson = note.bodyJson,
                onToggleCheckbox = onToggleCheckbox
            )
        }
    }
}
