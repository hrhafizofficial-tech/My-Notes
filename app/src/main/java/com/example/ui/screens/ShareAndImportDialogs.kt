package com.example.ui.screens

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.AppStrings
import com.example.data.files.BundleInspectResult
import com.example.data.local.entity.*
import com.example.ui.viewmodel.IncomingShareRequest
import com.example.ui.viewmodel.ShareTargetMode

@Composable
fun IncomingShareReceiverDialog(
    strings: AppStrings,
    request: IncomingShareRequest,
    categories: List<CategoryEntity>,
    tasks: List<TaskEntity>,
    notes: List<NoteEntity>,
    onDismiss: () -> Unit,
    onConfirmSave: (
        targetMode: ShareTargetMode,
        targetId: String?,
        saveImagesAsNote: Boolean,
        customTitle: String?
    ) -> Unit
) {
    var mode by remember { mutableStateOf(ShareTargetMode.INBOX) }
    var selectedCategoryId by remember(categories) { mutableStateOf(categories.firstOrNull()?.id) }
    var selectedTaskId by remember(tasks) { mutableStateOf(tasks.firstOrNull()?.id) }
    var selectedNoteId by remember(notes) { mutableStateOf(notes.firstOrNull()?.id) }
    var saveImagesAsNote by remember { mutableStateOf(false) }
    var noteTitle by remember(request) {
        mutableStateOf(
            request.subject?.trim()?.takeIf { it.isNotBlank() }
                ?: request.text?.lineSequence()?.firstOrNull { it.isNotBlank() }?.take(40)
                ?: ""
        )
    }

    val hasUris = request.uris.isNotEmpty()
    val hasText = !request.text.isNullOrBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_art),
                    contentDescription = "My Notes",
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(7.dp))
                )
                Text("Save to My Notes", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (hasUris) {
                            Text(
                                "${request.uris.size} shared file(s) / media item(s)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (hasText) {
                            Text(
                                request.text!!.take(120),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Destination selector
                Text("Destination", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)

                ShareModeOptionRow(
                    selected = mode == ShareTargetMode.INBOX,
                    title = strings.saveToInbox,
                    onClick = { mode = ShareTargetMode.INBOX },
                    testTag = "share_mode_inbox"
                )
                if (categories.isNotEmpty()) {
                    ShareModeOptionRow(
                        selected = mode == ShareTargetMode.CATEGORY,
                        title = strings.navKnowledge,
                        onClick = { mode = ShareTargetMode.CATEGORY },
                        testTag = "share_mode_category"
                    )
                }
                if (tasks.isNotEmpty()) {
                    ShareModeOptionRow(
                        selected = mode == ShareTargetMode.TASK,
                        title = strings.navTasks,
                        onClick = { mode = ShareTargetMode.TASK },
                        testTag = "share_mode_task"
                    )
                }
                if (notes.isNotEmpty()) {
                    ShareModeOptionRow(
                        selected = mode == ShareTargetMode.EXISTING_NOTE,
                        title = strings.moveToNote,
                        onClick = { mode = ShareTargetMode.EXISTING_NOTE },
                        testTag = "share_mode_note"
                    )
                }

                if (mode == ShareTargetMode.CATEGORY && categories.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        categories.forEach { cat ->
                            val isSel = selectedCategoryId == cat.id
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                ),
                                color = if (isSel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedCategoryId = cat.id }
                            ) {
                                Text(
                                    text = cat.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }
                } else if (mode == ShareTargetMode.TASK && tasks.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        tasks.take(12).forEach { task ->
                            val isSel = selectedTaskId == task.id
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                ),
                                color = if (isSel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedTaskId = task.id }
                            ) {
                                Text(
                                    text = task.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }
                } else if (mode == ShareTargetMode.EXISTING_NOTE && notes.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        notes.take(15).forEach { note ->
                            val isSel = selectedNoteId == note.id
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                ),
                                color = if (isSel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedNoteId = note.id }
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                    Text(
                                        text = note.title.ifBlank { "Untitled Note" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (note.plainTextPreview.isNotBlank()) {
                                        Text(
                                            text = note.plainTextPreview,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (hasUris && mode != ShareTargetMode.EXISTING_NOTE) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { saveImagesAsNote = !saveImagesAsNote }
                    ) {
                        Checkbox(checked = saveImagesAsNote, onCheckedChange = { saveImagesAsNote = it })
                        Text(
                            "Embed images inside a Note (instead of Files tab)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                if ((hasText || saveImagesAsNote) && mode != ShareTargetMode.EXISTING_NOTE) {
                    OutlinedTextField(
                        value = noteTitle,
                        onValueChange = { noteTitle = it },
                        label = { Text("Note Title (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val targetId = when (mode) {
                        ShareTargetMode.INBOX -> null
                        ShareTargetMode.CATEGORY -> selectedCategoryId
                        ShareTargetMode.TASK -> selectedTaskId
                        ShareTargetMode.EXISTING_NOTE -> selectedNoteId
                    }
                    onConfirmSave(mode, targetId, saveImagesAsNote, noteTitle)
                },
                modifier = Modifier.testTag("share_confirm_save_btn")
            ) {
                Text(strings.confirm)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}

@Composable
private fun ShareModeOptionRow(
    selected: Boolean,
    title: String,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp)
            .testTag(testTag)
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
fun MoveItemTargetDialog(
    strings: AppStrings,
    itemLabel: String,
    categories: List<CategoryEntity>,
    tasks: List<TaskEntity>,
    onDismiss: () -> Unit,
    onSelectTarget: (ParentType, String) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) } // 0 = Category, 1 = Task

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "${strings.moveTo}: $itemLabel",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        label = { Text(strings.navKnowledge) }
                    )
                    FilterChip(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        label = { Text(strings.navTasks) }
                    )
                }

                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (tab == 0) {
                        if (categories.isEmpty()) {
                            item { Text(strings.noResults, style = MaterialTheme.typography.bodySmall) }
                        } else {
                            items(categories, key = { it.id }) { cat ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectTarget(ParentType.CATEGORY, cat.id) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Text(cat.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                    } else {
                        if (tasks.isEmpty()) {
                            item { Text(strings.noResults, style = MaterialTheme.typography.bodySmall) }
                        } else {
                            items(tasks, key = { it.id }) { task ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectTarget(ParentType.TASK, task.id) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Filled.TaskAlt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Text(task.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}

@Composable
fun InsertImageIntoNoteDialog(
    strings: AppStrings,
    file: VaultFileEntity,
    notes: List<NoteEntity>,
    categories: List<CategoryEntity>,
    onDismiss: () -> Unit,
    onAttachToExisting: (targetNote: NoteEntity, removeFromVault: Boolean) -> Unit,
    onCreateNewNoteWithImage: (categoryId: String, title: String, removeFromVault: Boolean) -> Unit
) {
    var createNew by remember(notes) { mutableStateOf(notes.isEmpty()) }
    var selectedNote by remember(notes) { mutableStateOf(notes.firstOrNull()) }
    var selectedCategoryId by remember(categories) {
        mutableStateOf(categories.firstOrNull { it.id == file.parentId }?.id ?: categories.firstOrNull()?.id.orEmpty())
    }
    var newTitle by remember(file) { mutableStateOf(file.userBaseName.ifBlank { "Image Note" }) }
    var removeOriginal by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.moveToNote) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 390.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !createNew,
                        onClick = { createNew = false },
                        enabled = notes.isNotEmpty(),
                        label = { Text("Existing Note") }
                    )
                    FilterChip(
                        selected = createNew,
                        onClick = { createNew = true },
                        enabled = categories.isNotEmpty(),
                        label = { Text("New Note") }
                    )
                }

                if (!createNew && notes.isNotEmpty()) {
                    notes.take(20).forEach { note ->
                        val isSel = selectedNote?.id == note.id
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                            ),
                            color = if (isSel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedNote = note }
                        ) {
                            Text(
                                text = note.title.ifBlank { "Untitled Note" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text("New Note Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    categories.forEach { cat ->
                        val isSel = selectedCategoryId == cat.id
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                            ),
                            color = if (isSel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedCategoryId = cat.id }
                        ) {
                            Text(
                                text = cat.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { removeOriginal = !removeOriginal }
                ) {
                    Checkbox(checked = removeOriginal, onCheckedChange = { removeOriginal = it })
                    Text("Move (remove from Files tab after adding to Note)", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!createNew && selectedNote != null) {
                        onAttachToExisting(selectedNote!!, removeOriginal)
                    } else if (selectedCategoryId.isNotBlank()) {
                        onCreateNewNoteWithImage(selectedCategoryId, newTitle, removeOriginal)
                    }
                },
                enabled = (!createNew && selectedNote != null) || (createNew && selectedCategoryId.isNotBlank())
            ) {
                Text(strings.confirm)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}

@Composable
fun BundleImportPreviewDialog(
    strings: AppStrings,
    uri: Uri,
    inspect: BundleInspectResult,
    categories: List<CategoryEntity>,
    onDismiss: () -> Unit,
    onConfirmImport: (uri: Uri, overrideCategoryId: String?) -> Unit
) {
    var autoMatchMode by remember { mutableStateOf(true) }
    var overrideCategoryId by remember(categories) { mutableStateOf(categories.firstOrNull()?.id) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.DownloadDone, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(strings.importNotesBundle, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 390.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Package from: ${inspect.bundle.sourceDevice}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Notes: ${inspect.bundle.notes.size} • Files: ${inspect.bundle.files.size}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (inspect.matchedCategoryNames.isNotEmpty()) {
                            Text(
                                "Auto-match existing: ${inspect.matchedCategoryNames.joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (inspect.newCategoryNames.isNotEmpty()) {
                            Text(
                                "Will auto-create: ${inspect.newCategoryNames.joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                ShareModeOptionRow(
                    selected = autoMatchMode,
                    title = "Auto-place into matching Knowledge/Task (Recommended)",
                    onClick = { autoMatchMode = true },
                    testTag = "bundle_import_auto_mode"
                )
                if (categories.isNotEmpty()) {
                    ShareModeOptionRow(
                        selected = !autoMatchMode,
                        title = "Import all into a specific Category",
                        onClick = { autoMatchMode = false },
                        testTag = "bundle_import_override_mode"
                    )
                }

                if (!autoMatchMode && categories.isNotEmpty()) {
                    categories.forEach { cat ->
                        val isSel = overrideCategoryId == cat.id
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                            ),
                            color = if (isSel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { overrideCategoryId = cat.id }
                        ) {
                            Text(
                                text = cat.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirmImport(uri, if (autoMatchMode) null else overrideCategoryId)
                },
                modifier = Modifier.testTag("bundle_import_confirm_btn")
            ) {
                Text(strings.confirm)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}
