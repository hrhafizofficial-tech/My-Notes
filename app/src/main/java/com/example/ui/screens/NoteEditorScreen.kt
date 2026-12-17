package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.AppStrings
import com.example.data.local.entity.SyncState
import com.example.ui.components.RichNoteInlineRenderer
import com.example.ui.components.RichNoteParser
import com.example.ui.viewmodel.LocalSaveStatus
import com.example.ui.viewmodel.NoteEditorViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    strings: AppStrings,
    viewModel: NoteEditorViewModel,
    noteId: String?,
    parentType: String,
    parentId: String,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(noteId, parentType, parentId) {
        viewModel.loadNote(noteId, parentType, parentId)
    }

    var previewMode by remember { mutableStateOf(false) }
    var showExitFailedDialog by remember { mutableStateOf(false) }
    var showLinkDialog by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.insertImageFromUri(context, uri)
        }
    }

    val handleExit: () -> Unit = {
        viewModel.saveNow(enqueueCloud = true) { saved ->
            if (saved) {
                onNavigateBack()
            } else {
                showExitFailedDialog = true
            }
        }
    }

    BackHandler { handleExit() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val statusText = when (state.localSaveStatus) {
                        LocalSaveStatus.SAVING -> strings.saving
                        LocalSaveStatus.DRAFT_SAVED -> strings.draftSavedLocal
                        LocalSaveStatus.SAVED -> "${strings.saved} • ${if (state.cloudSyncState == SyncState.SYNCED) strings.synced else strings.cloudPending}"
                        LocalSaveStatus.SAVE_FAILED -> strings.saveFailed
                        LocalSaveStatus.IDLE -> ""
                    }
                    Column {
                        Text(if (noteId == null) strings.addNote else "Edit Note", style = MaterialTheme.typography.titleMedium)
                        if (statusText.isNotBlank()) {
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.localSaveStatus == LocalSaveStatus.SAVE_FAILED)
                                    MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = handleExit, modifier = Modifier.testTag("note_back_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Save & Back")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.undo() }, enabled = state.canUndo) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                    }
                    IconButton(onClick = { viewModel.redo() }, enabled = state.canRedo) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                    }
                    IconButton(onClick = { previewMode = !previewMode }) {
                        Icon(
                            if (previewMode) Icons.Filled.Edit else Icons.Filled.Visibility,
                            contentDescription = "Toggle Preview"
                        )
                    }
                    TextButton(
                        onClick = { viewModel.saveNow(enqueueCloud = true) },
                        modifier = Modifier.testTag("note_save_now_btn")
                    ) {
                        Text(strings.saveNow, fontWeight = FontWeight.Bold)
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
        ) {
            if (!previewMode) {
                // Rich Formatting Toolbar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ToolbarChip("H1") { viewModel.insertSnippet("# ") }
                    ToolbarChip("H2") { viewModel.insertSnippet("## ") }
                    ToolbarChip("B") { viewModel.insertSnippet("**Bold**") }
                    ToolbarChip("I") { viewModel.insertSnippet("_Italic_") }
                    ToolbarChip("U") { viewModel.insertSnippet("__Underline__") }
                    IconButton(onClick = { viewModel.insertSnippet("- ") }) {
                        Icon(Icons.AutoMirrored.Filled.FormatListBulleted, contentDescription = "Bullet list")
                    }
                    IconButton(onClick = { viewModel.insertSnippet("1. ") }) {
                        Icon(Icons.Filled.FormatListNumbered, contentDescription = "Numbered list")
                    }
                    IconButton(onClick = { viewModel.insertSnippet("- [ ] ") }) {
                        Icon(Icons.Filled.CheckBox, contentDescription = "Checklist")
                    }
                    IconButton(onClick = {
                        viewModel.insertSnippet("| Column 1 | Column 2 |\n| --- | --- |\n| Data 1 | Data 2 |")
                    }) {
                        Icon(Icons.Filled.TableChart, contentDescription = "Insert Table")
                    }
                    IconButton(onClick = { showLinkDialog = true }) {
                        Icon(Icons.Filled.Link, contentDescription = "Insert Link")
                    }
                    IconButton(onClick = {
                        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) {
                        Icon(Icons.Filled.Image, contentDescription = "Insert Image")
                    }
                }
                HorizontalDivider()
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = state.title,
                    onValueChange = { viewModel.onTitleChanged(it) },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("note_title_input")
                )

                if (previewMode) {
                    val encoded = remember(state.bodyMarkup) {
                        RichNoteParser.encode(RichNoteParser.fromMarkup(state.bodyMarkup))
                    }
                    RichNoteInlineRenderer(bodyJson = encoded)
                } else {
                    OutlinedTextField(
                        value = state.bodyMarkup,
                        onValueChange = { viewModel.onBodyChanged(it) },
                        label = { Text("Note Body") },
                        minLines = 12,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .testTag("note_body_input")
                    )
                }
            }
        }
    }

    if (showLinkDialog) {
        var label by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("https://") }
        AlertDialog(
            onDismissRequest = { showLinkDialog = false },
            title = { Text("Insert Link") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Label") })
                    OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("URL") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (url.isNotBlank()) {
                        viewModel.insertSnippet("[${label.ifBlank { url }}]($url)")
                    }
                    showLinkDialog = false
                }) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(onClick = { showLinkDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    if (showExitFailedDialog) {
        AlertDialog(
            onDismissRequest = { showExitFailedDialog = false },
            title = { Text(strings.saveFailed) },
            text = { Text("Local save did not complete. Retry saving or discard changes?") },
            confirmButton = {
                Button(onClick = {
                    showExitFailedDialog = false
                    handleExit()
                }) { Text("Retry") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showExitFailedDialog = false
                    onNavigateBack()
                }) { Text("Discard") }
            }
        )
    }
}

@Composable
private fun ToolbarChip(label: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
    ) {
        Text(label, fontWeight = FontWeight.Bold)
    }
}
