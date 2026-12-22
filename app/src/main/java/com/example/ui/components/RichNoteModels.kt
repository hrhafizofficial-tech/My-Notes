package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class RichNoteDocument(
    val blocks: List<RichNoteBlock> = emptyList(),
    val fontFamily: String = "SANS", // SANS, SERIF, MONO
    val fontSizeScale: Float = 1.0f
)

@Serializable
data class RichNoteBlock(
    val type: String, // "H1", "H2", "H3", "QUOTE", "DIVIDER", "PARAGRAPH", "BULLET", "NUMBERED", "CHECKBOX", "TABLE", "IMAGE", "LINK"
    val text: String = "",
    val checked: Boolean = false,
    val rows: List<List<String>> = emptyList(),
    val url: String = "",
    val align: String = "LEFT", // LEFT, CENTER, RIGHT, JUSTIFY
    val indentLevel: Int = 0
)

object RichNoteParser {
    private val json = Json { ignoreUnknownKeys = true }
    private val alignPrefixRegex = Regex("^\\{align:(LEFT|CENTER|RIGHT|JUSTIFY)\\}\\s*", RegexOption.IGNORE_CASE)
    private val indentPrefixRegex = Regex("^\\{indent:([0-3])\\}\\s*", RegexOption.IGNORE_CASE)

    fun encode(doc: RichNoteDocument): String = json.encodeToString(doc)

    fun decode(bodyJson: String): RichNoteDocument {
        if (bodyJson.isBlank()) return RichNoteDocument()
        return runCatching { json.decodeFromString<RichNoteDocument>(bodyJson) }
            .getOrElse {
                RichNoteDocument(
                    blocks = bodyJson.lines().map { RichNoteBlock(type = "PARAGRAPH", text = it) }
                )
            }
    }

    fun fromMarkup(raw: String): RichNoteDocument {
        val lines = raw.split('\n')
        val blocks = mutableListOf<RichNoteBlock>()
        var i = 0
        while (i < lines.size) {
            var line = lines[i]
            var align = "LEFT"
            var indent = 0

            val alignMatch = alignPrefixRegex.find(line)
            if (alignMatch != null) {
                align = alignMatch.groupValues[1].uppercase()
                line = line.removeRange(alignMatch.range)
            }
            val indentMatch = indentPrefixRegex.find(line)
            if (indentMatch != null) {
                indent = indentMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 3) ?: 0
                line = line.removeRange(indentMatch.range)
            }

            val trimmedStart = line.trimStart()
            val trimmed = line.trim()
            when {
                trimmed == "===PAGEBREAK===" || trimmed.equals("[PAGEBREAK]", ignoreCase = true) -> blocks.add(RichNoteBlock("PAGE_BREAK"))
                trimmed == "---" || trimmed == "***" -> blocks.add(RichNoteBlock("DIVIDER"))
                trimmedStart.startsWith("### ") -> blocks.add(RichNoteBlock("H3", trimmedStart.removePrefix("### "), align = align, indentLevel = indent))
                trimmedStart.startsWith("## ") -> blocks.add(RichNoteBlock("H2", trimmedStart.removePrefix("## "), align = align, indentLevel = indent))
                trimmedStart.startsWith("# ") -> blocks.add(RichNoteBlock("H1", trimmedStart.removePrefix("# "), align = align, indentLevel = indent))
                trimmedStart.startsWith("> ") -> blocks.add(RichNoteBlock("QUOTE", trimmedStart.removePrefix("> "), align = align, indentLevel = indent))
                trimmedStart.startsWith("- [x] ", ignoreCase = true) -> blocks.add(
                    RichNoteBlock("CHECKBOX", trimmedStart.substring(6), checked = true, align = align, indentLevel = indent)
                )
                trimmedStart.startsWith("- [ ] ") -> blocks.add(
                    RichNoteBlock("CHECKBOX", trimmedStart.substring(6), checked = false, align = align, indentLevel = indent)
                )
                trimmedStart.startsWith("- ") -> blocks.add(RichNoteBlock("BULLET", trimmedStart.removePrefix("- "), align = align, indentLevel = indent))
                trimmedStart.matches(Regex("^\\d+\\.\\s.*")) -> {
                    val content = trimmedStart.replaceFirst(Regex("^\\d+\\.\\s+"), "")
                    blocks.add(RichNoteBlock("NUMBERED", content, align = align, indentLevel = indent))
                }
                trimmed.startsWith("![") && trimmed.contains("](") && trimmed.endsWith(")") -> {
                    val caption = trimmed.substringAfter("![").substringBefore("](")
                    val path = trimmed.substringAfter("](").substringBeforeLast(")")
                    blocks.add(RichNoteBlock("IMAGE", text = caption, url = path, align = align, indentLevel = indent))
                }
                trimmed.startsWith("|") && trimmed.endsWith("|") -> {
                    val tableRows = mutableListOf<List<String>>()
                    while (i < lines.size && lines[i].trim().startsWith("|") && lines[i].trim().endsWith("|")) {
                        val rowText = lines[i].trim().trim('|')
                        if (!rowText.replace("-", "").replace("|", "").isBlank()) {
                            tableRows.add(rowText.split("|").map { it.trim() })
                        }
                        i++
                    }
                    blocks.add(RichNoteBlock("TABLE", rows = tableRows, align = align, indentLevel = indent))
                    continue
                }
                else -> blocks.add(RichNoteBlock("PARAGRAPH", line, align = align, indentLevel = indent))
            }
            i++
        }
        return RichNoteDocument(blocks)
    }

    fun toMarkup(doc: RichNoteDocument): String {
        var numberCounter = 0
        return doc.blocks.joinToString("\n") { b ->
            val prefix = buildString {
                if (b.align != "LEFT" && b.align.isNotBlank()) append("{align:${b.align.uppercase()}} ")
                if (b.indentLevel > 0) append("{indent:${b.indentLevel.coerceIn(0, 3)}} ")
            }
            when (b.type) {
                "PAGE_BREAK" -> { numberCounter = 0; "===PAGEBREAK===" }
                "DIVIDER" -> { numberCounter = 0; "---" }
                "H1" -> { numberCounter = 0; "${prefix}# ${b.text}" }
                "H2" -> { numberCounter = 0; "${prefix}## ${b.text}" }
                "H3" -> { numberCounter = 0; "${prefix}### ${b.text}" }
                "QUOTE" -> { numberCounter = 0; "${prefix}> ${b.text}" }
                "BULLET" -> { numberCounter = 0; "${prefix}- ${b.text}" }
                "NUMBERED" -> { numberCounter++; "${prefix}$numberCounter. ${b.text}" }
                "CHECKBOX" -> { numberCounter = 0; if (b.checked) "${prefix}- [x] ${b.text}" else "${prefix}- [ ] ${b.text}" }
                "IMAGE" -> { numberCounter = 0; "![${b.text}](${b.url})" }
                "TABLE" -> {
                    numberCounter = 0
                    b.rows.joinToString("\n") { r -> "| ${r.joinToString(" | ")} |" }
                }
                else -> { numberCounter = 0; "${prefix}${b.text}" }
            }
        }
    }

    fun toPlainPreview(doc: RichNoteDocument): String {
        val linkRegex = Regex("\\[([^\\]]+)\\]\\((https?://[^)]+)\\)")
        val colorOpenRegex = Regex("\\{\\{color:#[0-9A-Fa-f]{6,8}\\}\\}")
        return doc.blocks.joinToString(" ") { b ->
            when (b.type) {
                "PAGE_BREAK" -> ""
                "DIVIDER" -> "—"
                "TABLE" -> b.rows.flatten().joinToString(" ")
                "IMAGE" -> "[Image] ${b.text}"
                else -> b.text
                    .replace(linkRegex, "$1")
                    .replace(colorOpenRegex, "")
                    .replace("{{/color}}", "")
                    .replace("{{sup}}", "")
                    .replace("{{/sup}}", "")
                    .replace("{{sub}}", "")
                    .replace("{{/sub}}", "")
                    .replace("**", "")
                    .replace("__", "")
                    .replace("~~", "")
                    .replace("==", "")
                    .replace("`", "")
                    .replace("_", "")
            }
        }.trim().take(180)
    }
}

private fun parseTextAlign(align: String): TextAlign = when (align.uppercase()) {
    "CENTER" -> TextAlign.Center
    "RIGHT" -> TextAlign.End
    "JUSTIFY" -> TextAlign.Justify
    else -> TextAlign.Start
}

private fun parseFontFamily(family: String): FontFamily = when (family.uppercase()) {
    "SERIF" -> FontFamily.Serif
    "MONO" -> FontFamily.Monospace
    else -> FontFamily.SansSerif
}

@Composable
fun RichNoteInlineRenderer(
    bodyJson: String,
    onToggleCheckbox: ((blockIndex: Int, newChecked: Boolean) -> Unit)? = null,
    onOpenImage: ((imagePath: String, title: String) -> Unit)? = null
) {
    val doc = RichNoteParser.decode(bodyJson)
    val uriHandler = LocalUriHandler.current
    val baseFont = parseFontFamily(doc.fontFamily)
    val scale = doc.fontSizeScale.coerceIn(0.8f, 1.5f)
    var numIndex = 0

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        doc.blocks.forEachIndexed { index, block ->
            val align = parseTextAlign(block.align)
            val startPad = (block.indentLevel.coerceIn(0, 3) * 18).dp
            when (block.type) {
                "DIVIDER" -> {
                    numIndex = 0
                    HorizontalDivider(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                    )
                }
                "PAGE_BREAK" -> {
                    numIndex = 0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        ) {
                            Text(
                                text = "পাতা বিরতি / Page Break",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                            )
                        }
                        HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                    }
                }
                "H1" -> {
                    numIndex = 0
                    Text(
                        text = parseInlineSpans(block.text),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = baseFont,
                            fontSize = (22f * scale).sp
                        ),
                        textAlign = align,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth().padding(start = startPad)
                    )
                }
                "H2" -> {
                    numIndex = 0
                    Text(
                        text = parseInlineSpans(block.text),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = baseFont,
                            fontSize = (18f * scale).sp
                        ),
                        textAlign = align,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth().padding(start = startPad)
                    )
                }
                "H3" -> {
                    numIndex = 0
                    Text(
                        text = parseInlineSpans(block.text),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = baseFont,
                            fontSize = (16f * scale).sp
                        ),
                        textAlign = align,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().padding(start = startPad)
                    )
                }
                "QUOTE" -> {
                    numIndex = 0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = startPad)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .heightIn(min = 28.dp)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        Text(
                            text = parseInlineSpans(block.text),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontStyle = FontStyle.Italic,
                                fontFamily = baseFont,
                                fontSize = (14.5f * scale).sp
                            ),
                            textAlign = align,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
                "BULLET" -> {
                    numIndex = 0
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(start = startPad)
                    ) {
                        Text("•", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                        Text(
                            parseInlineSpans(block.text),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = baseFont,
                                fontSize = (15f * scale).sp
                            ),
                            textAlign = align,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                "NUMBERED" -> {
                    numIndex++
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(start = startPad)
                    ) {
                        Text("$numIndex.", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            parseInlineSpans(block.text),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = baseFont,
                                fontSize = (15f * scale).sp
                            ),
                            textAlign = align,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                "CHECKBOX" -> {
                    numIndex = 0
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = startPad)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = onToggleCheckbox != null) {
                                onToggleCheckbox?.invoke(index, !block.checked)
                            }
                            .padding(vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = if (block.checked) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                            contentDescription = "Checklist item",
                            tint = if (block.checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = parseInlineSpans(block.text),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = baseFont,
                                fontSize = (15f * scale).sp,
                                textDecoration = if (block.checked) TextDecoration.LineThrough else TextDecoration.None
                            ),
                            color = if (block.checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                "TABLE" -> {
                    numIndex = 0
                    if (block.rows.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                .clip(RoundedCornerShape(10.dp))
                        ) {
                            block.rows.forEachIndexed { rIdx, row ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (rIdx == 0) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
                                            else MaterialTheme.colorScheme.surface
                                        )
                                ) {
                                    row.forEach { cell ->
                                        Text(
                                            text = cell,
                                            style = if (rIdx == 0) MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                                            else MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier
                                                .weight(1f)
                                                .border(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                "IMAGE" -> {
                    numIndex = 0
                    val file = File(block.url)
                    if (file.exists()) {
                        AsyncImage(
                            model = file,
                            contentDescription = block.text.ifBlank { "Note image" },
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 120.dp, max = 220.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = onOpenImage != null) {
                                    onOpenImage?.invoke(file.absolutePath, block.text.ifBlank { "Note Image" })
                                }
                        )
                    } else if (block.url.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Image: ${block.text.ifBlank { block.url }}",
                                modifier = Modifier.padding(10.dp),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
                else -> {
                    numIndex = 0
                    if (block.text.isNotBlank()) {
                        val linkMatch = Regex("\\[([^\\]]+)\\]\\((https?://[^)]+)\\)").find(block.text)
                        if (linkMatch != null && block.text.trim() == linkMatch.value) {
                            val label = linkMatch.groupValues[1]
                            val url = linkMatch.groupValues[2]
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .padding(start = startPad)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { runCatching { uriHandler.openUri(url) } }
                                    .padding(vertical = 2.dp)
                            ) {
                                Icon(Icons.Filled.Link, contentDescription = "Link", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "$label ($url)",
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.bodyMedium.copy(textDecoration = TextDecoration.Underline)
                                )
                            }
                        } else {
                            Text(
                                text = parseInlineSpans(block.text),
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontFamily = baseFont,
                                    fontSize = (15f * scale).sp
                                ),
                                textAlign = align,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth().padding(start = startPad)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun parseInlineSpans(text: String): AnnotatedString {
    return buildAnnotatedString {
        appendInlineFormatted(text)
    }
}

private val inlineLinkRegex = Regex("^\\[([^\\]]+)\\]\\((https?://[^)]+)\\)")
private val inlineColorOpenRegex = Regex("^\\{\\{color:(#[0-9A-Fa-f]{6,8})\\}\\}")

private fun parseHexColorOrNull(hex: String): Color? {
    return runCatching {
        Color(android.graphics.Color.parseColor(hex))
    }.getOrNull()
}

private fun AnnotatedString.Builder.appendInlineFormatted(text: String) {
    var idx = 0
    while (idx < text.length) {
        when {
            text.startsWith("**", idx) -> {
                val end = text.indexOf("**", idx + 2)
                if (end > idx + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        appendInlineFormatted(text.substring(idx + 2, end))
                    }
                    idx = end + 2
                } else {
                    append(text[idx]); idx++
                }
            }
            text.startsWith("__", idx) -> {
                val end = text.indexOf("__", idx + 2)
                if (end > idx + 2) {
                    withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) {
                        appendInlineFormatted(text.substring(idx + 2, end))
                    }
                    idx = end + 2
                } else {
                    append(text[idx]); idx++
                }
            }
            text.startsWith("~~", idx) -> {
                val end = text.indexOf("~~", idx + 2)
                if (end > idx + 2) {
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                        appendInlineFormatted(text.substring(idx + 2, end))
                    }
                    idx = end + 2
                } else {
                    append(text[idx]); idx++
                }
            }
            text.startsWith("==", idx) -> {
                val end = text.indexOf("==", idx + 2)
                if (end > idx + 2) {
                    withStyle(SpanStyle(background = Color(0xFFFEF08A), color = Color(0xFF1F2937))) {
                        appendInlineFormatted(text.substring(idx + 2, end))
                    }
                    idx = end + 2
                } else {
                    append(text[idx]); idx++
                }
            }
            text.startsWith("`", idx) -> {
                val end = text.indexOf("`", idx + 1)
                if (end > idx + 1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = Color(0xFFE5E7EB),
                            color = Color(0xFFB91C1C),
                            fontSize = 13.5.sp
                        )
                    ) {
                        append(text.substring(idx + 1, end))
                    }
                    idx = end + 1
                } else {
                    append(text[idx]); idx++
                }
            }
            text.startsWith("{{sup}}", idx) -> {
                val end = text.indexOf("{{/sup}}", idx + 7)
                if (end > idx + 7) {
                    withStyle(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 11.sp)) {
                        appendInlineFormatted(text.substring(idx + 7, end))
                    }
                    idx = end + 8
                } else {
                    append(text[idx]); idx++
                }
            }
            text.startsWith("{{sub}}", idx) -> {
                val end = text.indexOf("{{/sub}}", idx + 7)
                if (end > idx + 7) {
                    withStyle(SpanStyle(baselineShift = BaselineShift.Subscript, fontSize = 11.sp)) {
                        appendInlineFormatted(text.substring(idx + 7, end))
                    }
                    idx = end + 8
                } else {
                    append(text[idx]); idx++
                }
            }
            text.startsWith("{{color:", idx) -> {
                val m = inlineColorOpenRegex.find(text.substring(idx))
                val closeTag = "{{/color}}"
                val end = if (m != null) text.indexOf(closeTag, idx + m.value.length) else -1
                if (m != null && end > idx + m.value.length) {
                    val col = parseHexColorOrNull(m.groupValues[1]) ?: Color.Unspecified
                    withStyle(SpanStyle(color = col)) {
                        appendInlineFormatted(text.substring(idx + m.value.length, end))
                    }
                    idx = end + closeTag.length
                } else {
                    append(text[idx]); idx++
                }
            }
            text.startsWith("_", idx) -> {
                var search = idx + 1
                var end = -1
                while (search < text.length) {
                    if (text[search] == '_' &&
                        text[search - 1] != '_' &&
                        (search + 1 >= text.length || text[search + 1] != '_')
                    ) {
                        end = search
                        break
                    }
                    search++
                }
                if (end > idx + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        appendInlineFormatted(text.substring(idx + 1, end))
                    }
                    idx = end + 1
                } else {
                    append(text[idx]); idx++
                }
            }
            text[idx] == '[' -> {
                val linkMatch = inlineLinkRegex.find(text.substring(idx))
                if (linkMatch != null) {
                    val label = linkMatch.groupValues[1]
                    withStyle(SpanStyle(textDecoration = TextDecoration.Underline, fontWeight = FontWeight.Medium)) {
                        append(label)
                    }
                    idx += linkMatch.value.length
                } else {
                    append(text[idx]); idx++
                }
            }
            else -> {
                append(text[idx]); idx++
            }
        }
    }
}
