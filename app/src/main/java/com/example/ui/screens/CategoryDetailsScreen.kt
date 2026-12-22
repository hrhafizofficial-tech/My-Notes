package com.example.ui.screens

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.AppStrings
import com.example.core.DateFormatters
import com.example.data.local.entity.*
import com.example.data.preferences.CategoryIconStyle
import com.example.ui.components.CategoryIconBadge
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
    onCameraMessage: (String) -> Unit,
    onExportNotesBundle: (List<NoteEntity>, List<VaultFileEntity>, String) -> Unit = { _, _, _ -> },
    onMoveNote: ((NoteEntity) -> Unit)? = null,
    onMoveFile: ((VaultFileEntity) -> Unit)? = null,
    onInsertImageToNote: ((VaultFileEntity) -> Unit)? = null,
    onOpenNoteImage: ((String, String) -> Unit)? = null,
    onOpenExternalFile: ((VaultFileEntity) -> Unit)? = null,
    onPickCustomIconUri: suspend (Uri) -> String? = { null },
    headingOnlyMode: Boolean = false,
    onToggleHeadingOnly: (Boolean) -> Unit = {}
) {
    if (category == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    var userSelectedTab by remember(category.id) { mutableStateOf(initialTab in 0..1) }
    var selectedTab by remember(category.id) {
        mutableIntStateOf(resolveDefaultCategoryTab(notes.isNotEmpty(), files.isNotEmpty(), initialTab))
    }
    LaunchedEffect(category.id, notes.isEmpty(), files.isEmpty(), userSelectedTab) {
        if (!userSelectedTab) {
            selectedTab = resolveDefaultCategoryTab(notes.isNotEmpty(), files.isNotEmpty(), -1)
        }
    }
    var showOverflow by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var deleteNoteTarget by remember { mutableStateOf<NoteEntity?>(null) }
    var noteSelectMode by remember { mutableStateOf(false) }
    var selectedNoteIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var noteSearchQuery by remember(category.id) { mutableStateOf("") }
    val isBn = strings.navHome == "হোম"
    val filteredNotes = remember(notes, noteSearchQuery) {
        val q = noteSearchQuery.trim()
        if (q.isBlank()) notes
        else notes.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.plainTextPreview.contains(q, ignoreCase = true)
        }
    }

    val catColor = Color(category.colorHex)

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
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CategoryIconBadge(
                            iconKey = category.iconName,
                            tint = catColor,
                            style = iconStyle,
                            contentDescription = null,
                            boxSize = 36.dp,
                            iconSize = 18.dp,
                            cornerRadius = 10.dp,
                            containerAlpha = 0.92f
                        )
                        Text(
                            text = if (selectedTab == 1) "${category.name} · ${strings.filesTab}" else category.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("cat_back_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (selectedTab == 0 && notes.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                noteSelectMode = !noteSelectMode
                                selectedNoteIds = emptySet()
                            },
                            modifier = Modifier.testTag("cat_notes_multiselect_btn")
                        ) {
                            Icon(
                                if (noteSelectMode) Icons.Filled.Close else Icons.Filled.Checklist,
                                contentDescription = "Select notes to export"
                            )
                        }
                    }
                    Box {
                        IconButton(onClick = { showOverflow = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Menu")
                        }
                        DropdownMenu(expanded = showOverflow, onDismissRequest = { showOverflow = false }) {
                            if (notes.isNotEmpty() || files.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text(strings.exportNotesBundle) },
                                    leadingIcon = { Icon(Icons.Filled.IosShare, null) },
                                    onClick = {
                                        showOverflow = false
                                        onExportNotesBundle(notes, files, category.name)
                                    }
                                )
                            }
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
                    shape = RoundedCornerShape(16.dp),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White,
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
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column {
                    if (category.description.isNotBlank() && selectedTab == 0) {
                        Text(
                            text = category.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }

                    // Two clean M3 Tabs: Notes, Files (Page 3)
                    TabRow(
                        selectedTabIndex = selectedTab,
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary,
                        indicator = { tabPositions ->
                            if (selectedTab < tabPositions.size) {
                                TabRowDefaults.PrimaryIndicator(
                                    modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                                    width = 140.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    ) {
                        Tab(
                            selected = selectedTab == 0,
                            onClick = { userSelectedTab = true; selectedTab = 0 },
                            selectedContentColor = MaterialTheme.colorScheme.primary,
                            unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            text = {
                                Text(
                                    strings.notesTab,
                                    fontWeight = if (selectedTab == 0) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            modifier = Modifier.testTag("cat_tab_notes")
                        )
                        Tab(
                            selected = selectedTab == 1,
                            onClick = { userSelectedTab = true; selectedTab = 1 },
                            selectedContentColor = MaterialTheme.colorScheme.primary,
                            unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            text = {
                                Text(
                                    strings.filesTab,
                                    fontWeight = if (selectedTab == 1) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            modifier = Modifier.testTag("cat_tab_files")
                        )
                    }
                }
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
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (noteSelectMode) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${selectedNoteIds.size} selected",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        TextButton(onClick = {
                                            selectedNoteIds = if (selectedNoteIds.size == notes.size) emptySet() else notes.map { it.id }.toSet()
                                        }) {
                                            Text(if (selectedNoteIds.size == notes.size) "Clear" else "All")
                                        }
                                        Button(
                                            onClick = {
                                                val picked = notes.filter { it.id in selectedNoteIds }
                                                if (picked.isNotEmpty()) {
                                                    onExportNotesBundle(picked, emptyList(), "${category.name}_${picked.size}_notes")
                                                    noteSelectMode = false
                                                    selectedNoteIds = emptySet()
                                                }
                                            },
                                            enabled = selectedNoteIds.isNotEmpty(),
                                            modifier = Modifier.testTag("cat_export_selected_notes_btn")
                                        ) {
                                            Text("Export (.zip)")
                                        }
                                    }
                                }
                            }
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 84.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item(key = "cat_note_search_bar") {
                                OutlinedTextField(
                                    value = noteSearchQuery,
                                    onValueChange = { noteSearchQuery = it },
                                    placeholder = { Text(if (isBn) "নোট খুঁজুন..." else "Search notes...") },
                                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                    trailingIcon = {
                                        if (noteSearchQuery.isNotEmpty()) {
                                            IconButton(onClick = { noteSearchQuery = "" }) {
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
                                        .testTag("cat_notes_search_input")
                                )
                            }
                            item(key = "cat_note_mode_toggle") {
                                NoteDisplayModeToggleBar(
                                    strings = strings,
                                    noteCount = filteredNotes.size,
                                    headingOnlyMode = headingOnlyMode,
                                    onToggleHeadingOnly = onToggleHeadingOnly,
                                    testTagPrefix = "cat_note_display"
                                )
                            }
                            if (filteredNotes.isEmpty()) {
                                item(key = "cat_notes_empty_search") {
                                    Text(
                                        text = strings.noResults,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.padding(vertical = 20.dp)
                                    )
                                }
                            } else {
                                items(filteredNotes, key = { it.id }) { note ->
                                    InlineNoteCard(
                                        strings = strings,
                                        note = note,
                                        selectionMode = noteSelectMode,
                                        isSelected = note.id in selectedNoteIds,
                                        headingOnlyDefault = headingOnlyMode,
                                        onToggleSelect = {
                                            selectedNoteIds = if (note.id in selectedNoteIds) selectedNoteIds - note.id else selectedNoteIds + note.id
                                        },
                                        onEdit = { onEditNote(note) },
                                        onDelete = { deleteNoteTarget = note },
                                        onToggleCheckbox = { idx, checked -> onToggleCheckbox(note, idx, checked) },
                                        onExportPdf = { onExportNote(note, false) },
                                        onExportWord = { onExportNote(note, true) },
                                        onExportBundle = { onExportNotesBundle(listOf(note), emptyList(), note.title.ifBlank { "Note" }) },
                                        onMoveNote = onMoveNote?.let { cb -> { cb(note) } },
                                        onOpenNoteImage = onOpenNoteImage
                                    )
                                }
                            }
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
                    onOpenExternalFile = onOpenExternalFile,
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
                    onCameraMessage = onCameraMessage,
                    onMoveFile = onMoveFile,
                    onInsertImageToNote = onInsertImageToNote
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
            onPickCustomIconUri = onPickCustomIconUri,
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
fun NoteDisplayModeToggleBar(
    strings: AppStrings,
    noteCount: Int,
    headingOnlyMode: Boolean,
    onToggleHeadingOnly: (Boolean) -> Unit,
    testTagPrefix: String = "note_display"
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "${strings.notesTab} ($noteCount)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f))
        ) {
            Row(
                modifier = Modifier.padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val fullActive = !headingOnlyMode
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (fullActive) MaterialTheme.colorScheme.primary else Color.Transparent,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable { onToggleHeadingOnly(false) }
                        .testTag("${testTagPrefix}_full")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Filled.Notes,
                            contentDescription = strings.noteDisplayFull,
                            tint = if (fullActive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = strings.noteDisplayFull,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (fullActive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                val headActive = headingOnlyMode
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (headActive) MaterialTheme.colorScheme.primary else Color.Transparent,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable { onToggleHeadingOnly(true) }
                        .testTag("${testTagPrefix}_heading")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Filled.Title,
                            contentDescription = strings.noteDisplayHeadingOnly,
                            tint = if (headActive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = strings.noteDisplayHeadingOnly,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (headActive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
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
    onExportWord: () -> Unit,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onExportBundle: (() -> Unit)? = null,
    onMoveNote: (() -> Unit)? = null,
    onOpenNoteImage: ((String, String) -> Unit)? = null,
    headingOnlyDefault: Boolean = false
) {
    var showMenu by remember { mutableStateOf(false) }
    var isExpanded by remember(note.id, headingOnlyDefault) { mutableStateOf(!headingOnlyDefault) }

    val displayHeading = remember(note.title, note.plainTextPreview) {
        note.title.ifBlank {
            note.plainTextPreview.lineSequence().firstOrNull { it.isNotBlank() }?.take(60)
                ?: "Untitled Note"
        }
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            if (isSelected) 2.dp else 1.dp,
            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !selectionMode) {
                isExpanded = !isExpanded
            }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = if (isExpanded) 16.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selectionMode) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onToggleSelect() },
                        modifier = Modifier.padding(end = 6.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = displayHeading,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = if (isExpanded) Int.MAX_VALUE else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = DateFormatters.formatFriendlyTimestamp(note.updatedAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { isExpanded = !isExpanded }) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (isExpanded) "Collapse Note" else "Expand Note",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = "Note menu",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Edit") },
                            leadingIcon = { Icon(Icons.Filled.Edit, null) },
                            onClick = { showMenu = false; onEdit() }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isExpanded) strings.noteDisplayHeadingOnly else strings.noteDisplayFull) },
                            leadingIcon = {
                                Icon(
                                    if (isExpanded) Icons.Filled.UnfoldLess else Icons.Filled.UnfoldMore,
                                    null
                                )
                            },
                            onClick = { showMenu = false; isExpanded = !isExpanded }
                        )
                        if (onMoveNote != null) {
                            DropdownMenuItem(
                                text = { Text(strings.moveTo) },
                                leadingIcon = { Icon(Icons.Filled.DriveFileMove, null) },
                                onClick = { showMenu = false; onMoveNote() }
                            )
                        }
                        if (onExportBundle != null) {
                            DropdownMenuItem(
                                text = { Text(strings.exportNotesBundle) },
                                leadingIcon = { Icon(Icons.Filled.IosShare, null) },
                                onClick = { showMenu = false; onExportBundle() }
                            )
                        }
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

            if (isExpanded) {
                RichNoteInlineRenderer(
                    bodyJson = note.bodyJson,
                    onToggleCheckbox = onToggleCheckbox,
                    onOpenImage = onOpenNoteImage
                )
            }
        }
    }
}

internal fun resolveDefaultCategoryTab(
    hasNotes: Boolean,
    hasFiles: Boolean,
    explicitInitialTab: Int = -1
): Int {
    if (explicitInitialTab in 0..1) return explicitInitialTab
    return when {
        hasNotes -> 0
        hasFiles -> 1
        else -> 0
    }
}

