package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.FormatAlignRight
import androidx.compose.material.icons.automirrored.filled.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.filled.FormatIndentIncrease
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.AppStrings
import com.example.ui.components.ActiveNoteFormats
import com.example.ui.components.EditorLineKind
import com.example.ui.components.InlineStyleKind

@Composable
fun WordStyleEditorToolbar(
    strings: AppStrings,
    isBn: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    fontFamily: String,
    fontSizeScale: Float,
    activeFormats: ActiveNoteFormats,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleLineKind: (EditorLineKind) -> Unit,
    onToggleChecklistDone: () -> Unit,
    onToggleInline: (InlineStyleKind) -> Unit,
    onSetAlign: (String) -> Unit,
    onChangeIndent: (Int) -> Unit,
    onCycleFontFamily: () -> Unit,
    onChangeFontSize: (Float) -> Unit,
    onClearFormatting: () -> Unit,
    onInsertDivider: () -> Unit,
    onInsertPageBreak: () -> Unit = {},
    onPasteFromWord: () -> Unit = {},
    onInsertTimestamp: () -> Unit,
    onOpenColorPicker: () -> Unit,
    onOpenTableDialog: () -> Unit,
    onOpenLinkDialog: () -> Unit,
    onOpenImagePicker: () -> Unit,
    onOpenFindReplace: () -> Unit,
    onConvertBijoy: () -> Unit,
    isRecordingAudio: Boolean = false,
    onVoiceTyping: () -> Unit = {},
    onToggleAudioMemo: () -> Unit = {},
    onScanOcr: () -> Unit = {}
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 8.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Row 1: History, Paragraph Styles, Character Formatting
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ToolbarActionIcon(
                    enabled = canUndo,
                    contentDescription = "Undo",
                    testTag = "toolbar_undo",
                    onClick = onUndo
                ) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo", modifier = Modifier.size(19.dp))
                }
                ToolbarActionIcon(
                    enabled = canRedo,
                    contentDescription = "Redo",
                    testTag = "toolbar_redo",
                    onClick = onRedo
                ) {
                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo", modifier = Modifier.size(19.dp))
                }

                ToolbarDivider()

                ToolbarChip(
                    label = if (isBn) "সাধারণ" else "Normal",
                    active = !activeFormats.isH1 && !activeFormats.isH2 && !activeFormats.isH3 && !activeFormats.isQuote,
                    fontWeight = FontWeight.Medium,
                    testTag = "toolbar_normal"
                ) { onToggleLineKind(EditorLineKind.PARAGRAPH) }
                ToolbarChip("H1", active = activeFormats.isH1, testTag = "toolbar_h1") {
                    onToggleLineKind(EditorLineKind.H1)
                }
                ToolbarChip("H2", active = activeFormats.isH2, testTag = "toolbar_h2") {
                    onToggleLineKind(EditorLineKind.H2)
                }
                ToolbarChip("H3", active = activeFormats.isH3, testTag = "toolbar_h3") {
                    onToggleLineKind(EditorLineKind.H3)
                }
                ToolbarIconButton(
                    active = activeFormats.isQuote,
                    contentDescription = "Quote",
                    testTag = "toolbar_quote",
                    onClick = { onToggleLineKind(EditorLineKind.QUOTE) }
                ) {
                    Icon(Icons.Filled.FormatQuote, contentDescription = "Quote", modifier = Modifier.size(19.dp))
                }

                ToolbarDivider()

                ToolbarChip(
                    label = "B",
                    active = activeFormats.isBold,
                    fontWeight = FontWeight.ExtraBold,
                    testTag = "toolbar_bold"
                ) { onToggleInline(InlineStyleKind.BOLD) }
                ToolbarChip(
                    label = "I",
                    active = activeFormats.isItalic,
                    fontStyle = FontStyle.Italic,
                    testTag = "toolbar_italic"
                ) { onToggleInline(InlineStyleKind.ITALIC) }
                ToolbarChip(
                    label = "U",
                    active = activeFormats.isUnderline,
                    textDecoration = TextDecoration.Underline,
                    testTag = "toolbar_underline"
                ) { onToggleInline(InlineStyleKind.UNDERLINE) }
                ToolbarChip(
                    label = "S",
                    active = activeFormats.isStrike,
                    textDecoration = TextDecoration.LineThrough,
                    testTag = "toolbar_strike"
                ) { onToggleInline(InlineStyleKind.STRIKE) }
                ToolbarIconButton(
                    active = activeFormats.isHighlight,
                    contentDescription = "Highlight",
                    testTag = "toolbar_highlight",
                    onClick = { onToggleInline(InlineStyleKind.HIGHLIGHT) }
                ) {
                    Icon(Icons.Filled.BorderColor, contentDescription = "Highlight", modifier = Modifier.size(19.dp))
                }
                // Text Color button with live color dot
                val activeColor = remember(activeFormats.activeColorHex) {
                    activeFormats.activeColorHex?.let { hex ->
                        runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrNull()
                    }
                }
                ToolbarActionIcon(
                    enabled = true,
                    contentDescription = "Text Color",
                    testTag = "toolbar_color",
                    onClick = onOpenColorPicker
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "A",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            lineHeight = 14.sp
                        )
                        Box(
                            modifier = Modifier
                                .width(15.dp)
                                .height(3.dp)
                                .background(activeColor ?: MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp))
                        )
                    }
                }
                ToolbarChip(
                    label = "x²",
                    active = activeFormats.isSup,
                    fontWeight = FontWeight.SemiBold,
                    testTag = "toolbar_sup"
                ) { onToggleInline(InlineStyleKind.SUPERSCRIPT) }
                ToolbarChip(
                    label = "x₂",
                    active = activeFormats.isSub,
                    fontWeight = FontWeight.SemiBold,
                    testTag = "toolbar_sub"
                ) { onToggleInline(InlineStyleKind.SUBSCRIPT) }
                ToolbarIconButton(
                    active = activeFormats.isCode,
                    contentDescription = "Inline Code",
                    testTag = "toolbar_code",
                    onClick = { onToggleInline(InlineStyleKind.CODE) }
                ) {
                    Icon(Icons.Filled.Code, contentDescription = "Inline Code", modifier = Modifier.size(19.dp))
                }
                ToolbarActionIcon(
                    enabled = true,
                    contentDescription = "Clear Formatting",
                    testTag = "toolbar_clear_format",
                    onClick = onClearFormatting
                ) {
                    Icon(Icons.Filled.FormatClear, contentDescription = "Clear Formatting", modifier = Modifier.size(19.dp))
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            // Row 2: Align, Lists, Indent, Font, Insert, Find & Replace, Bijoy->Unicode
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ToolbarIconButton(
                    active = activeFormats.align == "LEFT",
                    contentDescription = "Align Left",
                    testTag = "toolbar_align_left",
                    onClick = { onSetAlign("LEFT") }
                ) {
                    Icon(Icons.AutoMirrored.Filled.FormatAlignLeft, contentDescription = "Align Left", modifier = Modifier.size(18.dp))
                }
                ToolbarIconButton(
                    active = activeFormats.align == "CENTER",
                    contentDescription = "Align Center",
                    testTag = "toolbar_align_center",
                    onClick = { onSetAlign("CENTER") }
                ) {
                    Icon(Icons.Filled.FormatAlignCenter, contentDescription = "Align Center", modifier = Modifier.size(18.dp))
                }
                ToolbarIconButton(
                    active = activeFormats.align == "RIGHT",
                    contentDescription = "Align Right",
                    testTag = "toolbar_align_right",
                    onClick = { onSetAlign("RIGHT") }
                ) {
                    Icon(Icons.AutoMirrored.Filled.FormatAlignRight, contentDescription = "Align Right", modifier = Modifier.size(18.dp))
                }
                ToolbarIconButton(
                    active = activeFormats.align == "JUSTIFY",
                    contentDescription = "Justify",
                    testTag = "toolbar_align_justify",
                    onClick = { onSetAlign("JUSTIFY") }
                ) {
                    Icon(Icons.Filled.FormatAlignJustify, contentDescription = "Justify", modifier = Modifier.size(18.dp))
                }

                ToolbarDivider()

                ToolbarIconButton(
                    active = activeFormats.isBullet,
                    contentDescription = "Bullet List",
                    testTag = "toolbar_bullet",
                    onClick = { onToggleLineKind(EditorLineKind.BULLET) }
                ) {
                    Icon(Icons.AutoMirrored.Filled.FormatListBulleted, contentDescription = "Bullet List", modifier = Modifier.size(19.dp))
                }
                ToolbarIconButton(
                    active = activeFormats.isNumbered,
                    contentDescription = "Numbered List",
                    testTag = "toolbar_numbered",
                    onClick = { onToggleLineKind(EditorLineKind.NUMBERED) }
                ) {
                    Icon(Icons.Filled.FormatListNumbered, contentDescription = "Numbered List", modifier = Modifier.size(19.dp))
                }
                ToolbarIconButton(
                    active = activeFormats.isChecklist,
                    contentDescription = "Checklist",
                    testTag = "toolbar_checklist",
                    onClick = { onToggleLineKind(EditorLineKind.CHECKBOX) }
                ) {
                    Icon(Icons.Filled.CheckBox, contentDescription = "Checklist", modifier = Modifier.size(19.dp))
                }
                if (activeFormats.isChecklist) {
                    ToolbarChip(
                        label = if (activeFormats.isChecklistChecked) "☑ Done" else "☐ Done",
                        active = activeFormats.isChecklistChecked,
                        testTag = "toolbar_checklist_done"
                    ) { onToggleChecklistDone() }
                }
                ToolbarActionIcon(
                    enabled = activeFormats.indentLevel > 0,
                    contentDescription = "Outdent",
                    testTag = "toolbar_outdent",
                    onClick = { onChangeIndent(-1) }
                ) {
                    Icon(Icons.AutoMirrored.Filled.FormatIndentDecrease, contentDescription = "Outdent", modifier = Modifier.size(18.dp))
                }
                ToolbarActionIcon(
                    enabled = activeFormats.indentLevel < 3,
                    contentDescription = "Indent",
                    testTag = "toolbar_indent",
                    onClick = { onChangeIndent(1) }
                ) {
                    Icon(Icons.AutoMirrored.Filled.FormatIndentIncrease, contentDescription = "Indent", modifier = Modifier.size(18.dp))
                }

                ToolbarDivider()

                ToolbarChip(
                    label = when (fontFamily.uppercase()) {
                        "SERIF" -> "Serif"
                        "MONO" -> "Mono"
                        else -> "Sans"
                    },
                    active = fontFamily != "SANS",
                    fontFamily = when (fontFamily.uppercase()) {
                        "SERIF" -> FontFamily.Serif
                        "MONO" -> FontFamily.Monospace
                        else -> FontFamily.SansSerif
                    },
                    testTag = "toolbar_font_family"
                ) { onCycleFontFamily() }

                ToolbarChip(
                    label = "A−",
                    active = false,
                    fontWeight = FontWeight.SemiBold,
                    testTag = "toolbar_font_smaller"
                ) { onChangeFontSize((fontSizeScale - 0.1f).coerceAtLeast(0.8f)) }
                Text(
                    text = "${(fontSizeScale * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
                ToolbarChip(
                    label = "A+",
                    active = false,
                    fontWeight = FontWeight.Bold,
                    testTag = "toolbar_font_larger"
                ) { onChangeFontSize((fontSizeScale + 0.1f).coerceAtMost(1.5f)) }

                ToolbarDivider()

                ToolbarActionIcon(
                    enabled = true,
                    contentDescription = "Insert Table",
                    testTag = "toolbar_table",
                    onClick = onOpenTableDialog
                ) {
                    Icon(Icons.Filled.TableChart, contentDescription = "Insert Table", modifier = Modifier.size(18.dp))
                }
                ToolbarActionIcon(
                    enabled = true,
                    contentDescription = "Insert Divider",
                    testTag = "toolbar_divider",
                    onClick = onInsertDivider
                ) {
                    Icon(Icons.Filled.HorizontalRule, contentDescription = "Insert Divider", modifier = Modifier.size(18.dp))
                }
                ToolbarActionIcon(
                    enabled = true,
                    contentDescription = if (isBn) "পাতা বিরতি (Page Break)" else "Insert Page Break",
                    testTag = "toolbar_page_break",
                    onClick = onInsertPageBreak
                ) {
                    Icon(Icons.Filled.NoteAdd, contentDescription = "Insert Page Break", modifier = Modifier.size(18.dp))
                }
                ToolbarActionIcon(
                    enabled = true,
                    contentDescription = if (isBn) "ওয়ার্ড ফরম্যাটিং সহ পেস্ট" else "Paste with Word Formatting",
                    testTag = "toolbar_paste_word",
                    onClick = onPasteFromWord
                ) {
                    Icon(Icons.Filled.ContentPasteGo, contentDescription = "Paste from Word", modifier = Modifier.size(18.dp))
                }
                ToolbarActionIcon(
                    enabled = true,
                    contentDescription = "Insert Link",
                    testTag = "toolbar_link",
                    onClick = onOpenLinkDialog
                ) {
                    Icon(Icons.Filled.Link, contentDescription = "Insert Link", modifier = Modifier.size(18.dp))
                }
                ToolbarActionIcon(
                    enabled = true,
                    contentDescription = "Insert Image",
                    testTag = "toolbar_image",
                    onClick = onOpenImagePicker
                ) {
                    Icon(Icons.Filled.Image, contentDescription = "Insert Image", modifier = Modifier.size(18.dp))
                }
                ToolbarActionIcon(
                    enabled = true,
                    contentDescription = "Insert Date & Time",
                    testTag = "toolbar_timestamp",
                    onClick = onInsertTimestamp
                ) {
                    Icon(Icons.Filled.Schedule, contentDescription = "Insert Date & Time", modifier = Modifier.size(18.dp))
                }
                ToolbarActionIcon(
                    enabled = true,
                    contentDescription = "Find & Replace",
                    testTag = "toolbar_find_replace",
                    onClick = onOpenFindReplace
                ) {
                    Icon(Icons.Filled.FindReplace, contentDescription = "Find & Replace", modifier = Modifier.size(18.dp))
                }

                ToolbarDivider()

                ToolbarActionIcon(
                    enabled = true,
                    contentDescription = if (isBn) "ভয়েস টাইপিং" else "Voice Typing",
                    testTag = "toolbar_voice_typing",
                    onClick = onVoiceTyping
                ) {
                    Icon(Icons.Filled.Mic, contentDescription = "Voice Typing", modifier = Modifier.size(18.dp))
                }
                ToolbarIconButton(
                    active = isRecordingAudio,
                    contentDescription = if (isBn) "ভয়েস মেমো" else "Audio Memo",
                    testTag = "toolbar_audio_memo",
                    onClick = onToggleAudioMemo
                ) {
                    Icon(
                        if (isRecordingAudio) Icons.Filled.StopCircle else Icons.Filled.GraphicEq,
                        contentDescription = "Audio Memo",
                        tint = if (isRecordingAudio) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(19.dp)
                    )
                }
                ToolbarActionIcon(
                    enabled = true,
                    contentDescription = if (isBn) "ছবি থেকে লেখা (OCR)" else "Scan Text (OCR)",
                    testTag = "toolbar_ocr",
                    onClick = onScanOcr
                ) {
                    Icon(Icons.Filled.DocumentScanner, contentDescription = "Scan Text (OCR)", modifier = Modifier.size(18.dp))
                }

                ToolbarDivider()

                // Explicit Bijoy -> Unicode button
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onConvertBijoy() }
                        .testTag("toolbar_bijoy_convert")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Filled.Translate, contentDescription = strings.convertBijoyToUnicode, modifier = Modifier.size(15.dp))
                        Text(
                            text = strings.convertBijoyToUnicode,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolbarDivider() {
    Box(
        modifier = Modifier
            .padding(horizontal = 3.dp)
            .width(1.dp)
            .height(22.dp)
            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    )
}

data class QuadStatus(
    val bg: Color,
    val fg: Color,
    val icon: ImageVector,
    val label: String
)

@Composable
private fun ToolbarChip(
    label: String,
    active: Boolean = false,
    fontWeight: FontWeight = FontWeight.Bold,
    fontStyle: FontStyle = FontStyle.Normal,
    fontFamily: FontFamily? = null,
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
            .defaultMinSize(minWidth = 36.dp, minHeight = 36.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = fontWeight,
                fontStyle = fontStyle,
                fontFamily = fontFamily,
                textDecoration = textDecoration,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ToolbarIconButton(
    active: Boolean,
    contentDescription: String,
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
            .defaultMinSize(minWidth = 36.dp, minHeight = 36.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(7.dp)) {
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
        contentColor = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .defaultMinSize(minWidth = 36.dp, minHeight = 36.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { onClick() }
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(7.dp)) {
            icon()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TextColorPickerDialog(
    isBn: Boolean,
    currentHex: String?,
    onSelectColor: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val swatches = listOf(
        "#111827", "#4F46E5", "#2563EB", "#0891B2", "#059669",
        "#65A30D", "#D97706", "#EA580C", "#DC2626", "#DB2777",
        "#7C3AED", "#6B7280"
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isBn) "লেখার রঙ নির্বাচন করুন" else "Text Color") },
        text = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                swatches.forEach { hex ->
                    val col = Color(android.graphics.Color.parseColor(hex))
                    val selected = currentHex.equals(hex, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(col)
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.15f),
                                shape = CircleShape
                            )
                            .clickable {
                                onSelectColor(hex)
                                onDismiss()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSelectColor(null)
                onDismiss()
            }) {
                Text(if (isBn) "ডিফল্ট রঙ" else "Default")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isBn) "বাতিল" else "Cancel")
            }
        }
    )
}

@Composable
fun FindAndReplaceDialog(
    isBn: Boolean,
    onReplaceAll: (find: String, replace: String, ignoreCase: Boolean) -> Int,
    onDismiss: () -> Unit
) {
    var findText by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }
    var ignoreCase by remember { mutableStateOf(true) }
    var resultMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isBn) "খুঁজুন ও পরিবর্তন করুন" else "Find & Replace") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = findText,
                    onValueChange = { findText = it; resultMsg = null },
                    label = { Text(if (isBn) "খুঁজুন" else "Find") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("find_input")
                )
                OutlinedTextField(
                    value = replaceText,
                    onValueChange = { replaceText = it; resultMsg = null },
                    label = { Text(if (isBn) "প্রতিস্থাপন করুন" else "Replace with") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("replace_input")
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { ignoreCase = !ignoreCase }
                ) {
                    Checkbox(checked = ignoreCase, onCheckedChange = { ignoreCase = it })
                    Text(if (isBn) "বড়/ছোট হাতের অক্ষর উপেক্ষা করুন" else "Ignore case")
                }
                if (resultMsg != null) {
                    Text(
                        text = resultMsg!!,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = findText.isNotEmpty(),
                onClick = {
                    val count = onReplaceAll(findText, replaceText, ignoreCase)
                    resultMsg = if (isBn) "$count টি জায়গায় পরিবর্তন করা হয়েছে" else "Replaced $count occurrence(s)"
                },
                modifier = Modifier.testTag("replace_all_btn")
            ) {
                Text(if (isBn) "সব পরিবর্তন করুন" else "Replace All")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(if (isBn) "বন্ধ করুন" else "Close") }
        }
    )
}
