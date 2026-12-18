package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.AppStrings
import com.example.data.local.entity.SyncState
import com.example.ui.components.EditorLineKind
import com.example.ui.components.InlineStyleKind
import com.example.ui.components.RichEditorState
import com.example.ui.components.RichNoteInlineRenderer
import com.example.ui.components.RichNoteParser
import com.example.ui.components.WysiwygListVisualTransformation
import com.example.ui.viewmodel.LocalSaveStatus
import com.example.ui.viewmodel.NoteEditorViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NoteEditorScreen(
    strings: AppStrings,
    viewModel: NoteEditorViewModel,
    noteId: String?,
    parentType: String,
    parentId: String,
    onNavigateBack: () -> Unit,
    onOpenNoteImage: ((String, String) -> Unit)? = null
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(noteId, parentType, parentId) {
        viewModel.loadNote(noteId, parentType, parentId)
    }

    var previewMode by remember { mutableStateOf(false) }
    var showExitFailedDialog by remember { mutableStateOf(false) }
    var showLinkDialog by remember { mutableStateOf(false) }
    var showTableDialog by remember { mutableStateOf(false) }
    var titleFocused by remember { mutableStateOf(false) }
    var bodyFocused by remember { mutableStateOf(false) }
    val bodyFocusRequester = remember { FocusRequester() }

    var editorState by remember(noteId) {
        mutableStateOf(RichEditorState.fromMarkup(state.bodyMarkup))
    }
    var lastSyncedMarkup by remember(noteId) { mutableStateOf(state.bodyMarkup) }

    LaunchedEffect(state.bodyMarkup) {
        if (state.bodyMarkup != lastSyncedMarkup) {
            lastSyncedMarkup = state.bodyMarkup
            editorState = RichEditorState.fromMarkup(
                raw = state.bodyMarkup,
                preserveCursorAtEnd = editorState.text.isEmpty() && state.isLoaded
            )
        }
    }

    val applyEditorChange: (RichEditorState, Boolean) -> Unit = { next, requestBodyFocus ->
        editorState = next
        val nextMarkup = next.toMarkup()
        if (nextMarkup != lastSyncedMarkup) {
            lastSyncedMarkup = nextMarkup
            viewModel.onBodyChanged(nextMarkup)
        }
        if (requestBodyFocus) {
            runCatching { bodyFocusRequester.requestFocus() }
        }
    }

    val activeFormats = remember(editorState) {
        editorState.detectActiveFormats()
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val mutedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    val bodyFieldValue = remember(editorState, primaryColor, mutedTextColor) {
        editorState.toTextFieldValue(
            primaryColor = primaryColor,
            linkColor = primaryColor,
            mutedTextColor = mutedTextColor
        )
    }
    val listVisualTransformation = remember(editorState.lines, primaryColor) {
        WysiwygListVisualTransformation(
            lines = editorState.lines,
            accentColor = primaryColor
        )
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.insertImageFromUri(context, uri) { markdown ->
                applyEditorChange(editorState.insertBlockText(markdown, ensureOwnLine = true), true)
            }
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

    val isBn = strings.navHome == "হোম"

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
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
                    Text(
                        text = if (noteId == null) (if (isBn) "নতুন নোট" else "New Note") else (if (isBn) "নোট সম্পাদনা" else "Edit Note"),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = handleExit, modifier = Modifier.testTag("note_back_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Save & Back")
                    }
                },
                actions = {
                    IconButton(onClick = { previewMode = !previewMode }) {
                        Icon(
                            if (previewMode) Icons.Filled.Edit else Icons.Filled.Visibility,
                            contentDescription = "Toggle Preview",
                            tint = Color.White
                        )
                    }
                    Button(
                        onClick = { viewModel.saveNow(enqueueCloud = true) },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = MaterialTheme.colorScheme.primary
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .defaultMinSize(minHeight = 40.dp)
                            .testTag("note_save_now_btn")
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
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
        ) {
            // Status Pill Strip (Saved + Cloud Pending + "লোকাল সেভ সম্পন্ন")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val (savePillBg, savePillFg, saveIcon, saveLabel) = when (state.localSaveStatus) {
                        LocalSaveStatus.SAVING -> QuadStatus(
                            Color(0xFFFEF3C7),
                            Color(0xFFB45309),
                            Icons.Filled.Sync,
                            strings.saving
                        )
                        LocalSaveStatus.SAVE_FAILED -> QuadStatus(
                            Color(0xFFFEE2E2),
                            Color(0xFFB91C1C),
                            Icons.Filled.ErrorOutline,
                            strings.saveFailed
                        )
                        LocalSaveStatus.SAVED, LocalSaveStatus.DRAFT_SAVED, LocalSaveStatus.IDLE -> QuadStatus(
                            Color(0xFFDCFCE7),
                            Color(0xFF15803D),
                            Icons.Filled.Check,
                            strings.saved
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = savePillBg
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(saveIcon, contentDescription = null, tint = savePillFg, modifier = Modifier.size(14.dp))
                            Text(
                                text = saveLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = savePillFg
                            )
                        }
                    }

                    val isSynced = state.cloudSyncState == SyncState.SYNCED
                    val cloudBg = if (isSynced) MaterialTheme.colorScheme.primaryContainer else Color(0xFFE8EEF5)
                    val cloudFg = if (isSynced) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = cloudBg
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                if (isSynced) Icons.Filled.CloudDone else Icons.Filled.CloudQueue,
                                contentDescription = null,
                                tint = cloudFg,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (isSynced) strings.synced else strings.cloudPending,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = cloudFg
                            )
                        }
                    }
                }

                Text(
                    text = when (state.localSaveStatus) {
                        LocalSaveStatus.SAVING -> strings.saving
                        LocalSaveStatus.SAVE_FAILED -> strings.saveFailed
                        else -> strings.draftSavedLocal
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Always-Visible Pinned Full Formatting Toolbar (Never hidden by keyboard!)
            if (!previewMode) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp)
                ) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        ToolbarActionIcon(
                            enabled = state.canUndo,
                            contentDescription = "Undo",
                            testTag = "toolbar_undo",
                            onClick = { viewModel.undo() }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo", modifier = Modifier.size(20.dp))
                        }
                        ToolbarActionIcon(
                            enabled = state.canRedo,
                            contentDescription = "Redo",
                            testTag = "toolbar_redo",
                            onClick = { viewModel.redo() }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo", modifier = Modifier.size(20.dp))
                        }
                        ToolbarChip("H1", active = activeFormats.isH1, testTag = "toolbar_h1") {
                            applyEditorChange(editorState.toggleLineKind(EditorLineKind.H1), true)
                        }
                        ToolbarChip("H2", active = activeFormats.isH2, testTag = "toolbar_h2") {
                            applyEditorChange(editorState.toggleLineKind(EditorLineKind.H2), true)
                        }
                        ToolbarChip("H3", active = activeFormats.isH3, testTag = "toolbar_h3") {
                            applyEditorChange(editorState.toggleLineKind(EditorLineKind.H3), true)
                        }
                        ToolbarChip(
                            label = "B",
                            active = activeFormats.isBold,
                            fontWeight = FontWeight.ExtraBold,
                            testTag = "toolbar_bold"
                        ) {
                            applyEditorChange(editorState.toggleInlineStyle(InlineStyleKind.BOLD), true)
                        }
                        ToolbarChip(
                            label = "I",
                            active = activeFormats.isItalic,
                            fontStyle = FontStyle.Italic,
                            testTag = "toolbar_italic"
                        ) {
                            applyEditorChange(editorState.toggleInlineStyle(InlineStyleKind.ITALIC), true)
                        }
                        ToolbarChip(
                            label = "U",
                            active = activeFormats.isUnderline,
                            textDecoration = TextDecoration.Underline,
                            testTag = "toolbar_underline"
                        ) {
                            applyEditorChange(editorState.toggleInlineStyle(InlineStyleKind.UNDERLINE), true)
                        }
                        ToolbarIconButton(
                            active = activeFormats.isBullet,
                            testTag = "toolbar_bullet",
                            onClick = { applyEditorChange(editorState.toggleLineKind(EditorLineKind.BULLET), true) }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.FormatListBulleted, contentDescription = "Bullet list", modifier = Modifier.size(20.dp))
                        }
                        ToolbarIconButton(
                            active = activeFormats.isNumbered,
                            testTag = "toolbar_numbered",
                            onClick = { applyEditorChange(editorState.toggleLineKind(EditorLineKind.NUMBERED), true) }
                        ) {
                            Icon(Icons.Filled.FormatListNumbered, contentDescription = "Numbered list", modifier = Modifier.size(20.dp))
                        }
                        ToolbarIconButton(
                            active = activeFormats.isChecklist,
                            testTag = "toolbar_checklist",
                            onClick = { applyEditorChange(editorState.toggleLineKind(EditorLineKind.CHECKBOX), true) }
                        ) {
                            Icon(Icons.Filled.CheckBox, contentDescription = "Checklist", modifier = Modifier.size(20.dp))
                        }
                        if (activeFormats.isChecklist) {
                            ToolbarChip(
                                label = if (activeFormats.isChecklistChecked) "☑ Done" else "☐ Done",
                                active = activeFormats.isChecklistChecked,
                                testTag = "toolbar_checklist_done"
                            ) {
                                applyEditorChange(editorState.toggleChecklistCheckedAtSelection(), true)
                            }
                        }
                        ToolbarActionIcon(
                            enabled = true,
                            contentDescription = "Insert Table",
                            testTag = "toolbar_table",
                            onClick = { showTableDialog = true }
                        ) {
                            Icon(Icons.Filled.TableChart, contentDescription = "Insert Table", modifier = Modifier.size(20.dp))
                        }
                        ToolbarActionIcon(
                            enabled = true,
                            contentDescription = "Insert Link",
                            testTag = "toolbar_link",
                            onClick = { showLinkDialog = true }
                        ) {
                            Icon(Icons.Filled.Link, contentDescription = "Insert Link", modifier = Modifier.size(20.dp))
                        }
                        ToolbarActionIcon(
                            enabled = true,
                            contentDescription = "Insert Image",
                            testTag = "toolbar_image",
                            onClick = {
                                imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        ) {
                            Icon(Icons.Filled.Image, contentDescription = "Insert Image", modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }

            // Scrollable Title Card + Clean White Body Canvas
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = if (titleFocused) 1.5.dp else 1.dp,
                        color = if (titleFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (isBn) "নোটের শিরোনাম" else "Note Title",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (state.title.isEmpty()) {
                                Text(
                                    text = if (isBn) "শিরোনাম লিখুন..." else "Enter title...",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            }
                            BasicTextField(
                                value = state.title,
                                onValueChange = { viewModel.onTitleChanged(it) },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { titleFocused = it.isFocused }
                                    .testTag("note_title_input")
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = if (bodyFocused) 1.5.dp else 1.dp,
                        color = if (bodyFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 280.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 280.dp)
                            .padding(16.dp)
                    ) {
                        if (previewMode) {
                            val doc = remember(state.bodyMarkup) { RichNoteParser.fromMarkup(state.bodyMarkup) }
                            val encoded = remember(doc) { RichNoteParser.encode(doc) }
                            RichNoteInlineRenderer(
                                bodyJson = encoded,
                                onToggleCheckbox = { blockIndex, newChecked ->
                                    val updatedBlocks = doc.blocks.mapIndexed { idx, block ->
                                        if (idx == blockIndex) block.copy(checked = newChecked) else block
                                    }
                                    viewModel.onBodyChanged(RichNoteParser.toMarkup(doc.copy(blocks = updatedBlocks)))
                                },
                                onOpenImage = onOpenNoteImage
                            )
                        } else {
                            if (bodyFieldValue.text.isEmpty()) {
                                Text(
                                    text = if (isBn) "এখানে আপনার নোট লিখুন..." else "Start writing your note...",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            }
                            BasicTextField(
                                value = bodyFieldValue,
                                onValueChange = { newValue ->
                                    val nextEditor = editorState.applyTextFieldChange(newValue)
                                    applyEditorChange(nextEditor, false)
                                },
                                visualTransformation = listVisualTransformation,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 248.dp)
                                    .focusRequester(bodyFocusRequester)
                                    .onFocusChanged { bodyFocused = it.isFocused }
                                    .testTag("note_body_input")
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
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
                        applyEditorChange(editorState.insertLink(label, url), true)
                    }
                    showLinkDialog = false
                }) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(onClick = { showLinkDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    if (showTableDialog) {
        var rowsCount by remember { mutableIntStateOf(3) }
        var colsCount by remember { mutableIntStateOf(2) }
        AlertDialog(
            onDismissRequest = { showTableDialog = false },
            title = { Text("Insert Table") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Rows: $rowsCount")
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilledTonalButton(
                                onClick = { if (rowsCount > 2) rowsCount-- },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) { Text("-") }
                            FilledTonalButton(
                                onClick = { if (rowsCount < 8) rowsCount++ },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) { Text("+") }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Columns: $colsCount")
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilledTonalButton(
                                onClick = { if (colsCount > 2) colsCount-- },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) { Text("-") }
                            FilledTonalButton(
                                onClick = { if (colsCount < 5) colsCount++ },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) { Text("+") }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val header = "| " + (1..colsCount).joinToString(" | ") { "Header $it" } + " |"
                    val sep = "| " + (1..colsCount).joinToString(" | ") { "---" } + " |"
                    val dataRows = (1 until rowsCount).joinToString("\n") { r ->
                        "| " + (1..colsCount).joinToString(" | ") { c -> "Item ${r}.$c" } + " |"
                    }
                    val tableText = "$header\n$sep\n$dataRows"
                    applyEditorChange(editorState.insertBlockText(tableText, ensureOwnLine = true), true)
                    showTableDialog = false
                }) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(onClick = { showTableDialog = false }) { Text(strings.cancel) }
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

private data class QuadStatus(
    val bg: Color,
    val fg: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val label: String
)

@Composable
private fun ToolbarChip(
    label: String,
    active: Boolean = false,
    fontWeight: FontWeight = FontWeight.Bold,
    fontStyle: FontStyle = FontStyle.Normal,
    textDecoration: TextDecoration = TextDecoration.None,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        contentColor = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Text(
                text = label,
                fontWeight = fontWeight,
                fontStyle = fontStyle,
                textDecoration = textDecoration
            )
        }
    }
}

@Composable
private fun ToolbarIconButton(
    active: Boolean,
    testTag: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        contentColor = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(8.dp)) {
            icon()
        }
    }
}

@Composable
private fun ToolbarActionIcon(
    enabled: Boolean,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.Transparent,
        contentColor = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { onClick() }
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(8.dp)) {
            icon()
        }
    }
}
