package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.AppStrings
import com.example.core.BijoyToUnicodeConverter
import com.example.core.WordHtmlPasteConverter
import com.example.data.local.entity.SyncState
import com.example.ui.components.AudioMemoPlayerDialog
import com.example.ui.components.OcrResultDialog
import com.example.ui.components.OfflineTextRecognizer
import com.example.ui.components.RichEditorState
import com.example.ui.components.RichNoteInlineRenderer
import com.example.ui.components.RichNoteParser
import com.example.ui.components.VoiceMemoRecorder
import com.example.ui.components.WysiwygListVisualTransformation
import com.example.ui.components.formatDurationSeconds
import com.example.ui.viewmodel.LocalSaveStatus
import com.example.ui.viewmodel.NoteEditorViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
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
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(noteId, parentType, parentId) {
        viewModel.loadNote(noteId, parentType, parentId)
    }

    var previewMode by remember { mutableStateOf(false) }
    var showExitFailedDialog by remember { mutableStateOf(false) }
    var showLinkDialog by remember { mutableStateOf(false) }
    var showTableDialog by remember { mutableStateOf(false) }
    var showColorDialog by remember { mutableStateOf(false) }
    var showFindReplaceDialog by remember { mutableStateOf(false) }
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

    val wordCount by remember(editorState.text) {
        derivedStateOf {
            editorState.text.trim().takeIf { it.isNotEmpty() }?.split(Regex("\\s+"))?.size ?: 0
        }
    }
    val charCount by remember(editorState.text) {
        derivedStateOf { editorState.text.length }
    }
    val lineCount by remember(editorState.text) {
        derivedStateOf {
            if (editorState.text.isEmpty()) 0 else editorState.text.count { it == '\n' } + 1
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val mutedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    val bodyFieldValue = remember(editorState, primaryColor, mutedTextColor, state.fontSizeScale) {
        editorState.toTextFieldValue(
            primaryColor = primaryColor,
            linkColor = primaryColor,
            mutedTextColor = mutedTextColor,
            fontSizeScale = state.fontSizeScale
        )
    }
    val listVisualTransformation = remember(editorState.lines, primaryColor) {
        WysiwygListVisualTransformation(
            lines = editorState.lines,
            accentColor = primaryColor
        )
    }
    val resolvedFontFamily = remember(state.fontFamily) {
        when (state.fontFamily.uppercase()) {
            "SERIF" -> FontFamily.Serif
            "MONO" -> FontFamily.Monospace
            else -> FontFamily.SansSerif
        }
    }
    val resolvedAlign = remember(activeFormats.align) {
        when (activeFormats.align.uppercase()) {
            "CENTER" -> TextAlign.Center
            "RIGHT" -> TextAlign.End
            "JUSTIFY" -> TextAlign.Justify
            else -> TextAlign.Start
        }
    }

    val isBn = strings.navHome == "হোম"
    val voiceRecorder = remember(context) { VoiceMemoRecorder(context) }
    var isRecordingAudio by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableIntStateOf(0) }
    var lastRecordedMemo by remember { mutableStateOf<File?>(null) }
    var showAudioPlayerDialog by remember { mutableStateOf(false) }
    var ocrInProgress by remember { mutableStateOf(false) }
    var ocrExtractedText by remember { mutableStateOf<String?>(null) }

    DisposableEffect(voiceRecorder) {
        onDispose {
            if (voiceRecorder.isRecording) voiceRecorder.cancelRecording()
        }
    }

    LaunchedEffect(isRecordingAudio) {
        if (isRecordingAudio) {
            recordingSeconds = 0
            while (isRecordingAudio) {
                delay(1000)
                recordingSeconds++
            }
        }
    }

    val startVoiceMemoRecording: () -> Unit = {
        val res = voiceRecorder.startRecording()
        res.onSuccess {
            isRecordingAudio = true
        }.onFailure { err ->
            scope.launch {
                snackbarHostState.showSnackbar(
                    if (isBn) "রেকর্ডিং শুরু করা যায়নি: ${err.message ?: "ত্রুটি"}"
                    else "Could not start recording: ${err.message ?: "error"}"
                )
            }
        }
    }

    val stopAndSaveVoiceMemo: () -> Unit = {
        val recordedFile = voiceRecorder.stopRecording()
        val elapsed = recordingSeconds.coerceAtLeast(1)
        isRecordingAudio = false
        if (recordedFile != null) {
            lastRecordedMemo = recordedFile
            viewModel.saveAudioMemoToVault(recordedFile, elapsed, isBn) { snippet, savedFile ->
                applyEditorChange(editorState.insertBlockText(snippet, ensureOwnLine = true), true)
                scope.launch {
                    val res = snackbarHostState.showSnackbar(
                        message = if (isBn) "ভয়েস মেমো সেভ ও ভল্টে যুক্ত হয়েছে।" else "Voice memo saved & attached to Vault.",
                        actionLabel = if (isBn) "শুনুন" else "Play"
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        lastRecordedMemo = savedFile
                        showAudioPlayerDialog = true
                    }
                }
            }
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(
                    if (isBn) "রেকর্ডিং খালি ছিল।" else "Recording was empty."
                )
            }
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startVoiceMemoRecording()
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(
                    if (isBn) "ভয়েস মেমোর জন্য মাইক্রোফোন অনুমতি প্রয়োজন।" else "Microphone permission is required for voice memos."
                )
            }
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotEmpty()) {
                applyEditorChange(editorState.insertBlockText("$spoken ", ensureOwnLine = false), true)
            }
        }
    }

    val ocrImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            ocrInProgress = true
            scope.launch {
                val res = OfflineTextRecognizer.recognizeFromUri(context, uri)
                ocrInProgress = false
                res.onSuccess { extracted ->
                    if (extracted.isBlank()) {
                        snackbarHostState.showSnackbar(
                            if (isBn) "ছবিতে কোনো ইংরেজি/সংখ্যা লেখা পাওয়া যায়নি। বাংলার জন্য ভয়েস টাইপিং ব্যবহার করুন।"
                            else "No English/Latin text found in image. Use Voice Typing for Bangla."
                        )
                    } else {
                        ocrExtractedText = extracted
                    }
                }.onFailure { err ->
                    snackbarHostState.showSnackbar(
                        if (isBn) "OCR ব্যর্থ: ${err.message ?: "ত্রুটি"}" else "OCR failed: ${err.message ?: "error"}"
                    )
                }
            }
        }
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
        if (isRecordingAudio) {
            voiceRecorder.cancelRecording()
            isRecordingAudio = false
        }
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
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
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
                    IconButton(onClick = { previewMode = !previewMode }, modifier = Modifier.testTag("note_preview_btn")) {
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
            // Status Pill Strip (Saved + Cloud Pending)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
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

                    Surface(shape = RoundedCornerShape(50), color = savePillBg) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(saveIcon, contentDescription = null, tint = savePillFg, modifier = Modifier.size(13.dp))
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
                    Surface(shape = RoundedCornerShape(50), color = cloudBg) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                if (isSynced) Icons.Filled.CloudDone else Icons.Filled.CloudQueue,
                                contentDescription = null,
                                tint = cloudFg,
                                modifier = Modifier.size(13.dp)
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

            // Always-Visible Pinned Word-Style 2-Row Formatting Ribbon
            if (!previewMode) {
                WordStyleEditorToolbar(
                    strings = strings,
                    isBn = isBn,
                    canUndo = state.canUndo,
                    canRedo = state.canRedo,
                    fontFamily = state.fontFamily,
                    fontSizeScale = state.fontSizeScale,
                    activeFormats = activeFormats,
                    onUndo = { viewModel.undo() },
                    onRedo = { viewModel.redo() },
                    onToggleLineKind = { kind -> applyEditorChange(editorState.toggleLineKind(kind), true) },
                    onToggleChecklistDone = { applyEditorChange(editorState.toggleChecklistCheckedAtSelection(), true) },
                    onToggleInline = { style -> applyEditorChange(editorState.toggleInlineStyle(style), true) },
                    onSetAlign = { align -> applyEditorChange(editorState.setLineAlign(align), true) },
                    onChangeIndent = { delta -> applyEditorChange(editorState.changeIndent(delta), true) },
                    onCycleFontFamily = {
                        val nextFont = when (state.fontFamily.uppercase()) {
                            "SANS" -> "SERIF"
                            "SERIF" -> "MONO"
                            else -> "SANS"
                        }
                        viewModel.updateFontFamily(nextFont)
                    },
                    onChangeFontSize = { nextScale -> viewModel.updateFontSizeScale(nextScale) },
                    onClearFormatting = { applyEditorChange(editorState.clearFormattingAtSelection(), true) },
                    onInsertDivider = { applyEditorChange(editorState.insertDivider(), true) },
                    onInsertPageBreak = {
                        applyEditorChange(editorState.insertPageBreak(), true)
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                if (isBn) "নতুন পাতা বিরতি (Page Break) যুক্ত হয়েছে।"
                                else "Page break inserted."
                            )
                        }
                    },
                    onPasteFromWord = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val clip = cm?.primaryClip
                        val item = if (clip != null && clip.itemCount > 0) clip.getItemAt(0) else null
                        val htmlText = item?.htmlText
                        val plainText = item?.coerceToText(context)?.toString().orEmpty()
                        when {
                            !htmlText.isNullOrBlank() && WordHtmlPasteConverter.isLikelyRichHtml(htmlText) -> {
                                val res = WordHtmlPasteConverter.convertHtmlToMarkup(htmlText)
                                if (res.markup.isNotBlank()) {
                                    applyEditorChange(editorState.insertRichMarkupAtSelection(res.markup), true)
                                    scope.launch {
                                        val msg = when {
                                            res.convertedBijoy && isBn -> "ফরম্যাটিং সহ পেস্ট হয়েছে এবং বিজয়→ইউনিকোড হয়েছে।"
                                            res.convertedBijoy -> "Pasted with Word formatting & converted Bijoy text."
                                            isBn -> "ওয়ার্ড ফরম্যাটিং সহ লেখা পেস্ট হয়েছে।"
                                            else -> "Pasted with rich formatting preserved."
                                        }
                                        snackbarHostState.showSnackbar(msg)
                                    }
                                } else {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            if (isBn) "ক্লিপবোর্ডে কোনো লেখা পাওয়া যায়নি।" else "Clipboard is empty."
                                        )
                                    }
                                }
                            }
                            plainText.isNotEmpty() -> {
                                val (converted, didConvert) = BijoyToUnicodeConverter.autoConvertIfBijoy(plainText)
                                applyEditorChange(editorState.insertBlockText(converted, ensureOwnLine = false), true)
                                if (didConvert) {
                                    scope.launch { snackbarHostState.showSnackbar(strings.bijoyConvertedToast) }
                                }
                            }
                            else -> {
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        if (isBn) "ক্লিপবোর্ডে কোনো লেখা পাওয়া যায়নি।" else "Clipboard is empty."
                                    )
                                }
                            }
                        }
                    },
                    onInsertTimestamp = {
                        val stamp = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date())
                        applyEditorChange(editorState.insertBlockText(stamp, ensureOwnLine = false), true)
                    },
                    onOpenColorPicker = { showColorDialog = true },
                    onOpenTableDialog = { showTableDialog = true },
                    onOpenLinkDialog = { showLinkDialog = true },
                    onOpenImagePicker = {
                        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onOpenFindReplace = { showFindReplaceDialog = true },
                    isRecordingAudio = isRecordingAudio,
                    onVoiceTyping = {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (isBn) "bn-BD" else "en-US")
                            putExtra(RecognizerIntent.EXTRA_PROMPT, if (isBn) "কথা বলুন..." else "Speak now...")
                        }
                        runCatching {
                            speechLauncher.launch(intent)
                        }.onFailure {
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    if (isBn) "এই ডিভাইসে ভয়েস টাইপিং সুবিধা পাওয়া যায়নি।"
                                    else "Voice typing service unavailable on this device."
                                )
                            }
                        }
                    },
                    onToggleAudioMemo = {
                        if (isRecordingAudio) {
                            stopAndSaveVoiceMemo()
                        } else {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) startVoiceMemoRecording()
                            else audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onScanOcr = {
                        ocrImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onConvertBijoy = {
                        val (next, changed) = editorState.convertBijoyInSelectionOrAll()
                        if (changed) {
                            applyEditorChange(next, true)
                            scope.launch {
                                snackbarHostState.showSnackbar(strings.bijoyConvertedToast)
                            }
                        } else {
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    if (isBn) "রূপান্তরের জন্য বিজয় (SutonnyMJ) লেখা পাওয়া যায়নি।"
                                    else "No Bijoy (SutonnyMJ) text detected to convert."
                                )
                            }
                        }
                    }
                )
            }

            if (isRecordingAudio) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 6.dp)
                        .testTag("audio_recording_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(MaterialTheme.colorScheme.error, CircleShape)
                            )
                            Text(
                                text = (if (isBn) "রেকর্ডিং চলছে... " else "Recording... ") + formatDurationSeconds(recordingSeconds),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(
                                onClick = {
                                    voiceRecorder.cancelRecording()
                                    isRecordingAudio = false
                                }
                            ) {
                                Text(if (isBn) "বাতিল" else "Cancel")
                            }
                            Button(
                                onClick = stopAndSaveVoiceMemo,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 36.dp).testTag("audio_stop_save_btn")
                            ) {
                                Text(if (isBn) "সেভ" else "Stop & Save")
                            }
                        }
                    }
                }
            }

            if (ocrInProgress) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 6.dp)
                )
            }

            // Scrollable Title Card + Clean White Body Canvas
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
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
                                onValueChange = { incoming ->
                                    val delta = incoming.length - state.title.length
                                    if (delta >= 2) {
                                        val (converted, didConvert) = BijoyToUnicodeConverter.autoConvertIfBijoy(incoming)
                                        viewModel.onTitleChanged(converted)
                                        if (didConvert) {
                                            scope.launch { snackbarHostState.showSnackbar(strings.bijoyConvertedToast) }
                                        }
                                    } else {
                                        viewModel.onTitleChanged(incoming)
                                    }
                                },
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
                            val doc = remember(state.bodyMarkup, state.fontFamily, state.fontSizeScale) {
                                RichNoteParser.fromMarkup(state.bodyMarkup).copy(
                                    fontFamily = state.fontFamily,
                                    fontSizeScale = state.fontSizeScale
                                )
                            }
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
                                    text = if (isBn) "এখানে আপনার নোট লিখুন... (বিজয়/SutonnyMJ পেস্ট করলে স্বয়ংক্রিয়ভাবে ইউনিকোড হবে)" else "Start writing... (Pasted Bijoy/SutonnyMJ text auto-converts to Unicode)",
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontFamily = resolvedFontFamily,
                                        fontSize = (16f * state.fontSizeScale).sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            }
                            BasicTextField(
                                value = bodyFieldValue,
                                onValueChange = { newValue ->
                                    val (nextEditor, didConvertBijoy) = editorState.detectAndConvertPastedBijoy(newValue)
                                    applyEditorChange(nextEditor, false)
                                    if (didConvertBijoy) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar(strings.bijoyConvertedToast)
                                        }
                                    }
                                },
                                visualTransformation = listVisualTransformation,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontFamily = resolvedFontFamily,
                                    fontSize = (16f * state.fontSizeScale).sp,
                                    lineHeight = (24f * state.fontSizeScale).sp,
                                    textAlign = resolvedAlign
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

                Spacer(Modifier.height(8.dp))
            }

            // Bottom Word / Character / Line Count Status Strip
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isBn) {
                            "$wordCount শব্দ  •  $charCount অক্ষর  •  $lineCount লাইন"
                        } else {
                            "$wordCount words  •  $charCount chars  •  $lineCount lines"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("note_stats_strip")
                    )
                    Text(
                        text = "${state.fontFamily} • ${(state.fontSizeScale * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showColorDialog) {
        TextColorPickerDialog(
            isBn = isBn,
            currentHex = activeFormats.activeColorHex,
            onSelectColor = { hex -> applyEditorChange(editorState.setTextColor(hex), true) },
            onDismiss = { showColorDialog = false }
        )
    }

    if (showFindReplaceDialog) {
        FindAndReplaceDialog(
            isBn = isBn,
            onReplaceAll = { find, replace, ignoreCase ->
                val (updated, count) = editorState.findAndReplaceAll(find, replace, ignoreCase)
                if (count > 0) applyEditorChange(updated, true)
                count
            },
            onDismiss = { showFindReplaceDialog = false }
        )
    }

    if (showLinkDialog) {
        var label by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("https://") }
        AlertDialog(
            onDismissRequest = { showLinkDialog = false },
            title = { Text(if (isBn) "লিংক যোগ করুন" else "Insert Link") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text(if (isBn) "শিরোনাম" else "Label") })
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
            title = { Text(if (isBn) "টেবিল যোগ করুন" else "Insert Table") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(if (isBn) "সারি: $rowsCount" else "Rows: $rowsCount")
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
                        Text(if (isBn) "কলাম: $colsCount" else "Columns: $colsCount")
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

    ocrExtractedText?.let { extracted ->
        OcrResultDialog(
            isBn = isBn,
            initialText = extracted,
            onInsert = { finalText ->
                applyEditorChange(editorState.insertBlockText(finalText, ensureOwnLine = true), true)
                ocrExtractedText = null
            },
            onDismiss = { ocrExtractedText = null }
        )
    }

    val activeMemoFile = lastRecordedMemo
    if (showAudioPlayerDialog && activeMemoFile != null) {
        AudioMemoPlayerDialog(
            isBn = isBn,
            title = activeMemoFile.name,
            filePath = activeMemoFile.absolutePath,
            onDismiss = { showAudioPlayerDialog = false }
        )
    }
}
