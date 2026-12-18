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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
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
    val blocks: List<RichNoteBlock> = emptyList()
)

@Serializable
data class RichNoteBlock(
    val type: String, // "H1", "H2", "H3", "PARAGRAPH", "BULLET", "NUMBERED", "CHECKBOX", "TABLE", "IMAGE", "LINK"
    val text: String = "",
    val checked: Boolean = false,
    val rows: List<List<String>> = emptyList(),
    val url: String = ""
)

object RichNoteParser {
    private val json = Json { ignoreUnknownKeys = true }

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
            val line = lines[i]
            val trimmedStart = line.trimStart()
            val trimmed = line.trim()
            when {
                trimmedStart.startsWith("### ") -> blocks.add(RichNoteBlock("H3", trimmedStart.removePrefix("### ")))
                trimmedStart.startsWith("## ") -> blocks.add(RichNoteBlock("H2", trimmedStart.removePrefix("## ")))
                trimmedStart.startsWith("# ") -> blocks.add(RichNoteBlock("H1", trimmedStart.removePrefix("# ")))
                trimmedStart.startsWith("- [x] ", ignoreCase = true) -> blocks.add(
                    RichNoteBlock("CHECKBOX", trimmedStart.substring(6), checked = true)
                )
                trimmedStart.startsWith("- [ ] ") -> blocks.add(
                    RichNoteBlock("CHECKBOX", trimmedStart.substring(6), checked = false)
                )
                trimmedStart.startsWith("- ") -> blocks.add(RichNoteBlock("BULLET", trimmedStart.removePrefix("- ")))
                trimmedStart.matches(Regex("^\\d+\\.\\s.*")) -> {
                    val content = trimmedStart.replaceFirst(Regex("^\\d+\\.\\s+"), "")
                    blocks.add(RichNoteBlock("NUMBERED", content))
                }
                trimmed.startsWith("![") && trimmed.contains("](") && trimmed.endsWith(")") -> {
                    val caption = trimmed.substringAfter("![").substringBefore("](")
                    val path = trimmed.substringAfter("](").substringBeforeLast(")")
                    blocks.add(RichNoteBlock("IMAGE", text = caption, url = path))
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
                    blocks.add(RichNoteBlock("TABLE", rows = tableRows))
                    continue
                }
                else -> blocks.add(RichNoteBlock("PARAGRAPH", line))
            }
            i++
        }
        return RichNoteDocument(blocks)
    }

    fun toMarkup(doc: RichNoteDocument): String {
        var numberCounter = 0
        return doc.blocks.joinToString("\n") { b ->
            when (b.type) {
                "H1" -> { numberCounter = 0; "# ${b.text}" }
                "H2" -> { numberCounter = 0; "## ${b.text}" }
                "H3" -> { numberCounter = 0; "### ${b.text}" }
                "BULLET" -> { numberCounter = 0; "- ${b.text}" }
                "NUMBERED" -> { numberCounter++; "$numberCounter. ${b.text}" }
                "CHECKBOX" -> { numberCounter = 0; if (b.checked) "- [x] ${b.text}" else "- [ ] ${b.text}" }
                "IMAGE" -> { numberCounter = 0; "![${b.text}](${b.url})" }
                "TABLE" -> {
                    numberCounter = 0
                    b.rows.joinToString("\n") { r -> "| ${r.joinToString(" | ")} |" }
                }
                else -> { numberCounter = 0; b.text }
            }
        }
    }

    fun toPlainPreview(doc: RichNoteDocument): String {
        val linkRegex = Regex("\\[([^\\]]+)\\]\\((https?://[^)]+)\\)")
        return doc.blocks.joinToString(" ") { b ->
            when (b.type) {
                "TABLE" -> b.rows.flatten().joinToString(" ")
                "IMAGE" -> "[Image] ${b.text}"
                else -> b.text
                    .replace(linkRegex, "$1")
                    .replace("**", "")
                    .replace("__", "")
                    .replace("_", "")
            }
        }.trim().take(180)
    }
}

@Composable
fun RichNoteInlineRenderer(
    bodyJson: String,
    onToggleCheckbox: ((blockIndex: Int, newChecked: Boolean) -> Unit)? = null,
    onOpenImage: ((imagePath: String, title: String) -> Unit)? = null
) {
    val doc = RichNoteParser.decode(bodyJson)
    val uriHandler = LocalUriHandler.current
    var numIndex = 0

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        doc.blocks.forEachIndexed { index, block ->
            when (block.type) {
                "H1" -> {
                    numIndex = 0
                    Text(
                        text = parseInlineSpans(block.text),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                "H2" -> {
                    numIndex = 0
                    Text(
                        text = parseInlineSpans(block.text),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                "H3" -> {
                    numIndex = 0
                    Text(
                        text = parseInlineSpans(block.text),
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                "BULLET" -> {
                    numIndex = 0
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("•", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                        Text(parseInlineSpans(block.text), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                "NUMBERED" -> {
                    numIndex++
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("$numIndex.", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text(parseInlineSpans(block.text), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                "CHECKBOX" -> {
                    numIndex = 0
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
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
                        if (linkMatch != null) {
                            val label = linkMatch.groupValues[1]
                            val url = linkMatch.groupValues[2]
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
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
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                                color = MaterialTheme.colorScheme.onSurface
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
