package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp

enum class EditorLineKind {
    PARAGRAPH,
    H1,
    H2,
    H3,
    BULLET,
    NUMBERED,
    CHECKBOX
}

data class EditorLineMeta(
    val kind: EditorLineKind = EditorLineKind.PARAGRAPH,
    val checked: Boolean = false
)

enum class InlineStyleKind {
    BOLD,
    ITALIC,
    UNDERLINE,
    LINK
}

data class EditorInlineSpan(
    val start: Int,
    val end: Int,
    val kind: InlineStyleKind,
    val url: String = ""
)

data class ActiveNoteFormats(
    val isH1: Boolean = false,
    val isH2: Boolean = false,
    val isH3: Boolean = false,
    val isBullet: Boolean = false,
    val isNumbered: Boolean = false,
    val isChecklist: Boolean = false,
    val isChecklistChecked: Boolean = false,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false
)

private data class TextSpanBounds(val start: Int, val end: Int)

data class RichEditorState(
    val text: String = "",
    val selection: TextRange = TextRange.Zero,
    val composition: TextRange? = null,
    val lines: List<EditorLineMeta> = listOf(EditorLineMeta()),
    val spans: List<EditorInlineSpan> = emptyList(),
    val activeTypingStyles: Set<InlineStyleKind> = emptySet()
) {
    fun normalized(): RichEditorState {
        val lineCount = text.count { it == '\n' } + 1
        val safeLines = when {
            lines.size == lineCount -> lines
            lines.size < lineCount -> lines + List(lineCount - lines.size) { EditorLineMeta() }
            else -> lines.take(lineCount)
        }
        val safeStart = selection.start.coerceIn(0, text.length)
        val safeEnd = selection.end.coerceIn(0, text.length)
        val safeComp = composition?.let {
            val cStart = it.start.coerceIn(0, text.length)
            val cEnd = it.end.coerceIn(cStart, text.length)
            if (cStart == cEnd) null else TextRange(cStart, cEnd)
        }
        return copy(
            selection = TextRange(safeStart, safeEnd),
            composition = safeComp,
            lines = safeLines,
            spans = normalizeSpans(spans, text.length)
        )
    }

    fun detectActiveFormats(): ActiveNoteFormats {
        val ranges = computeLineBounds(text)
        val minSel = selection.min.coerceIn(0, text.length)
        val maxSel = selection.max.coerceIn(minSel, text.length)
        val firstLine = findLineIndex(ranges, minSel)
        val lastLine = findLineIndex(ranges, maxSel)
        val selectedLines = (firstLine..lastLine).map { lines.getOrElse(it) { EditorLineMeta() } }

        val boldActive = isInlineActive(InlineStyleKind.BOLD)
        val italicActive = isInlineActive(InlineStyleKind.ITALIC)
        val underlineActive = isInlineActive(InlineStyleKind.UNDERLINE)

        return ActiveNoteFormats(
            isH1 = selectedLines.isNotEmpty() && selectedLines.all { it.kind == EditorLineKind.H1 },
            isH2 = selectedLines.isNotEmpty() && selectedLines.all { it.kind == EditorLineKind.H2 },
            isH3 = selectedLines.isNotEmpty() && selectedLines.all { it.kind == EditorLineKind.H3 },
            isBullet = selectedLines.isNotEmpty() && selectedLines.all { it.kind == EditorLineKind.BULLET },
            isNumbered = selectedLines.isNotEmpty() && selectedLines.all { it.kind == EditorLineKind.NUMBERED },
            isChecklist = selectedLines.isNotEmpty() && selectedLines.all { it.kind == EditorLineKind.CHECKBOX },
            isChecklistChecked = selectedLines.isNotEmpty() && selectedLines.all { it.kind == EditorLineKind.CHECKBOX && it.checked },
            isBold = boldActive,
            isItalic = italicActive,
            isUnderline = underlineActive
        )
    }

    private fun isInlineActive(kind: InlineStyleKind): Boolean {
        if (selection.collapsed) {
            return kind in activeTypingStyles
        }
        val start = selection.min.coerceIn(0, text.length)
        val end = selection.max.coerceIn(start, text.length)
        return isRangeFullyCovered(spans, start, end, kind)
    }

    fun toTextFieldValue(
        primaryColor: Color,
        linkColor: Color,
        mutedTextColor: Color
    ): TextFieldValue {
        val ranges = computeLineBounds(text)
        val annotated = buildAnnotatedString {
            append(text)

            // Line-level typography (no markdown clutter)
            ranges.forEachIndexed { idx, bound ->
                if (bound.start < bound.end) {
                    val meta = lines.getOrElse(idx) { EditorLineMeta() }
                    val lineSlice = text.substring(bound.start, bound.end).trim()
                    when (meta.kind) {
                        EditorLineKind.H1 -> addStyle(
                            SpanStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                            bound.start,
                            bound.end
                        )
                        EditorLineKind.H2 -> addStyle(
                            SpanStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                            bound.start,
                            bound.end
                        )
                        EditorLineKind.H3 -> addStyle(
                            SpanStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = primaryColor),
                            bound.start,
                            bound.end
                        )
                        EditorLineKind.CHECKBOX -> if (meta.checked) {
                            addStyle(
                                SpanStyle(color = mutedTextColor, textDecoration = TextDecoration.LineThrough),
                                bound.start,
                                bound.end
                            )
                        }
                        else -> {
                            when {
                                lineSlice.startsWith("|") && lineSlice.endsWith("|") -> addStyle(
                                    SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                                    bound.start,
                                    bound.end
                                )
                                lineSlice.startsWith("![") && lineSlice.contains("](") -> addStyle(
                                    SpanStyle(color = primaryColor, fontWeight = FontWeight.Medium),
                                    bound.start,
                                    bound.end
                                )
                            }
                        }
                    }
                }
            }

            // Inline WYSIWYG spans
            spans.forEach { span ->
                val s = span.start.coerceIn(0, text.length)
                val e = span.end.coerceIn(s, text.length)
                if (s < e) {
                    when (span.kind) {
                        InlineStyleKind.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), s, e)
                        InlineStyleKind.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), s, e)
                        InlineStyleKind.UNDERLINE -> addStyle(SpanStyle(textDecoration = TextDecoration.Underline), s, e)
                        InlineStyleKind.LINK -> addStyle(
                            SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline,
                                fontWeight = FontWeight.Medium
                            ),
                            s,
                            e
                        )
                    }
                }
            }
        }
        return TextFieldValue(
            annotatedString = annotated,
            selection = selection,
            composition = composition
        )
    }

    fun toggleLineKind(targetKind: EditorLineKind): RichEditorState {
        val ranges = computeLineBounds(text)
        val minSel = selection.min.coerceIn(0, text.length)
        val maxSel = selection.max.coerceIn(minSel, text.length)
        val firstLine = findLineIndex(ranges, minSel)
        val lastLine = findLineIndex(ranges, maxSel)

        val allAlreadyTarget = (firstLine..lastLine).all {
            lines.getOrElse(it) { EditorLineMeta() }.kind == targetKind
        }
        val newKind = if (allAlreadyTarget) EditorLineKind.PARAGRAPH else targetKind

        val updatedLines = lines.mapIndexed { idx, meta ->
            if (idx in firstLine..lastLine) {
                EditorLineMeta(kind = newKind, checked = if (newKind == EditorLineKind.CHECKBOX) meta.checked else false)
            } else {
                meta
            }
        }
        return copy(lines = updatedLines).normalized()
    }

    fun toggleChecklistCheckedAtSelection(): RichEditorState {
        val ranges = computeLineBounds(text)
        val minSel = selection.min.coerceIn(0, text.length)
        val maxSel = selection.max.coerceIn(minSel, text.length)
        val firstLine = findLineIndex(ranges, minSel)
        val lastLine = findLineIndex(ranges, maxSel)

        val anyCheckbox = (firstLine..lastLine).any { lines.getOrElse(it) { EditorLineMeta() }.kind == EditorLineKind.CHECKBOX }
        if (!anyCheckbox) return this

        val allChecked = (firstLine..lastLine)
            .filter { lines[it].kind == EditorLineKind.CHECKBOX }
            .all { lines[it].checked }

        val updatedLines = lines.mapIndexed { idx, meta ->
            if (idx in firstLine..lastLine && meta.kind == EditorLineKind.CHECKBOX) {
                meta.copy(checked = !allChecked)
            } else {
                meta
            }
        }
        return copy(lines = updatedLines).normalized()
    }

    fun toggleInlineStyle(kind: InlineStyleKind): RichEditorState {
        if (selection.collapsed) {
            val updated = if (kind in activeTypingStyles) {
                activeTypingStyles - kind
            } else {
                activeTypingStyles + kind
            }
            return copy(activeTypingStyles = updated)
        }

        val start = selection.min.coerceIn(0, text.length)
        val end = selection.max.coerceIn(start, text.length)
        val alreadyCovered = isRangeFullyCovered(spans, start, end, kind)
        val updatedSpans = if (alreadyCovered) {
            removeStyleFromRange(spans, start, end, kind)
        } else {
            spans + EditorInlineSpan(start, end, kind)
        }
        val updatedTyping = if (alreadyCovered) activeTypingStyles - kind else activeTypingStyles + kind
        return copy(
            spans = normalizeSpans(updatedSpans, text.length),
            activeTypingStyles = updatedTyping
        ).normalized()
    }

    fun insertLink(label: String, url: String): RichEditorState {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return this
        val visibleLabel = label.ifBlank { cleanUrl }
        val start = selection.min.coerceIn(0, text.length)
        val end = selection.max.coerceIn(start, text.length)

        val replacementState = replaceTextRange(
            start = start,
            oldEnd = end,
            replacement = visibleLabel,
            applyActiveStyles = false
        )
        val linkSpan = EditorInlineSpan(
            start = start,
            end = start + visibleLabel.length,
            kind = InlineStyleKind.LINK,
            url = cleanUrl
        )
        return replacementState.copy(
            spans = normalizeSpans(replacementState.spans + linkSpan, replacementState.text.length),
            selection = TextRange(start + visibleLabel.length),
            composition = null
        ).normalized()
    }

    fun insertBlockText(snippet: String, ensureOwnLine: Boolean = true): RichEditorState {
        val start = selection.min.coerceIn(0, text.length)
        val end = selection.max.coerceIn(start, text.length)
        val prefix = if (ensureOwnLine && start > 0 && text[start - 1] != '\n') "\n" else ""
        val suffix = if (ensureOwnLine && end < text.length && text[end] != '\n') "\n" else ""
        val insertion = prefix + snippet + suffix
        val next = replaceTextRange(start, end, insertion, applyActiveStyles = false)
        val cursorAfter = start + prefix.length + snippet.length
        return next.copy(
            selection = TextRange(cursorAfter),
            composition = null
        ).normalized()
    }

    fun applyTextFieldChange(newValue: TextFieldValue): RichEditorState {
        val newText = newValue.text
        if (newText == text) {
            val selectionMoved = newValue.selection != selection
            val refreshedTyping = if (selectionMoved) {
                stylesAtCursor(spans, text, newValue.selection)
            } else {
                activeTypingStyles
            }
            return copy(
                selection = newValue.selection,
                composition = newValue.composition,
                activeTypingStyles = refreshedTyping
            ).normalized()
        }

        val oldRanges = computeLineBounds(text)
        val (editStart, oldEditEnd, newEditEnd) = computeDiff(text, newText, selection, newValue.selection)
        val delta = newText.length - text.length

        // 1. Standard editor behavior: Backspace at column 0 of a formatted line clears its format first
        if (newValue.selection.collapsed &&
            oldEditEnd - editStart == 1 &&
            newEditEnd == editStart &&
            text[editStart] == '\n'
        ) {
            val mergedRightLine = findLineIndex(oldRanges, oldEditEnd)
            val meta = lines.getOrElse(mergedRightLine) { EditorLineMeta() }
            if (meta.kind != EditorLineKind.PARAGRAPH) {
                val clearedLines = lines.mapIndexed { idx, item ->
                    if (idx == mergedRightLine) EditorLineMeta(EditorLineKind.PARAGRAPH) else item
                }
                return copy(
                    text = text,
                    selection = TextRange(oldEditEnd),
                    composition = null,
                    lines = clearedLines
                ).normalized()
            }
        }

        val insertedSlice = newText.substring(editStart, newEditEnd)
        val deletedSlice = text.substring(editStart, oldEditEnd)
        val oldNlDeleted = deletedSlice.count { it == '\n' }
        val newNlInserted = insertedSlice.count { it == '\n' }

        val firstLineIdx = findLineIndex(oldRanges, editStart)
        val lastLineIdx = findLineIndex(oldRanges, oldEditEnd)

        // 2. Enter pressed on an empty list item exits the list cleanly (just like Word / Keep / Docs)
        if (newValue.selection.collapsed && oldNlDeleted == 0 && newNlInserted == 1 && insertedSlice == "\n") {
            val origMeta = lines.getOrElse(firstLineIdx) { EditorLineMeta() }
            val origBound = oldRanges[firstLineIdx]
            if (origMeta.kind in listOf(EditorLineKind.BULLET, EditorLineKind.NUMBERED, EditorLineKind.CHECKBOX) &&
                text.substring(origBound.start, origBound.end).isBlank()
            ) {
                val exitedLines = lines.mapIndexed { idx, item ->
                    if (idx == firstLineIdx) EditorLineMeta(EditorLineKind.PARAGRAPH) else item
                }
                return copy(
                    text = text,
                    selection = TextRange(origBound.start),
                    composition = null,
                    lines = exitedLines,
                    activeTypingStyles = emptySet()
                ).normalized()
            }
        }

        // 3. Transform inline spans across the edit
        var updatedSpans = transformSpansForEdit(
            spans = spans,
            editStart = editStart,
            oldEditEnd = oldEditEnd,
            newEditEnd = newEditEnd,
            delta = delta,
            activeTypingStyles = activeTypingStyles
        )

        // 4. Transform line metadata across the edit
        val updatedLines = mutableListOf<EditorLineMeta>()
        for (i in 0 until firstLineIdx) {
            updatedLines.add(lines.getOrElse(i) { EditorLineMeta() })
        }

        val firstOrigMeta = lines.getOrElse(firstLineIdx) { EditorLineMeta() }
        val firstOrigBound = oldRanges[firstLineIdx]
        var updatedTypingStyles = activeTypingStyles

        when {
            newNlInserted == 0 -> {
                updatedLines.add(firstOrigMeta)
            }
            newNlInserted == 1 && oldNlDeleted == 0 && insertedSlice == "\n" -> {
                when (firstOrigMeta.kind) {
                    EditorLineKind.BULLET,
                    EditorLineKind.NUMBERED -> {
                        updatedLines.add(firstOrigMeta)
                        updatedLines.add(firstOrigMeta)
                    }
                    EditorLineKind.CHECKBOX -> {
                        updatedLines.add(firstOrigMeta)
                        updatedLines.add(EditorLineMeta(EditorLineKind.CHECKBOX, checked = false))
                    }
                    EditorLineKind.H1,
                    EditorLineKind.H2,
                    EditorLineKind.H3 -> {
                        val atLineStart = editStart == firstOrigBound.start && firstOrigBound.start < firstOrigBound.end
                        if (atLineStart) {
                            updatedLines.add(EditorLineMeta(EditorLineKind.PARAGRAPH))
                            updatedLines.add(firstOrigMeta)
                        } else {
                            updatedLines.add(firstOrigMeta)
                            updatedLines.add(EditorLineMeta(EditorLineKind.PARAGRAPH))
                            updatedTypingStyles = emptySet()
                        }
                    }
                    EditorLineKind.PARAGRAPH -> {
                        updatedLines.add(EditorLineMeta(EditorLineKind.PARAGRAPH))
                        updatedLines.add(EditorLineMeta(EditorLineKind.PARAGRAPH))
                    }
                }
            }
            else -> {
                updatedLines.add(firstOrigMeta)
                repeat(newNlInserted) {
                    updatedLines.add(EditorLineMeta(EditorLineKind.PARAGRAPH))
                }
            }
        }

        for (i in (lastLineIdx + 1) until lines.size) {
            updatedLines.add(lines[i])
        }

        var nextState = RichEditorState(
            text = newText,
            selection = newValue.selection,
            composition = newValue.composition,
            lines = updatedLines,
            spans = normalizeSpans(updatedSpans, newText.length),
            activeTypingStyles = updatedTypingStyles
        ).normalized()

        // 5. Conventional live Markdown typing shortcuts when pressing Space at start of a Paragraph line
        if (newValue.selection.collapsed &&
            newEditEnd > editStart &&
            newText[newEditEnd - 1] == ' ' &&
            newValue.selection.start == newEditEnd
        ) {
            nextState = applySpaceShortcutIfMatched(nextState, newEditEnd)
        }

        return nextState
    }

    private fun replaceTextRange(
        start: Int,
        oldEnd: Int,
        replacement: String,
        applyActiveStyles: Boolean
    ): RichEditorState {
        val newText = text.substring(0, start) + replacement + text.substring(oldEnd)
        val fakeNewValue = TextFieldValue(
            text = newText,
            selection = TextRange(start + replacement.length),
            composition = null
        )
        val base = if (applyActiveStyles) this else copy(activeTypingStyles = emptySet())
        return base.copy(selection = TextRange(start, oldEnd)).applyTextFieldChange(fakeNewValue)
    }

    private fun applySpaceShortcutIfMatched(state: RichEditorState, cursorAfterSpace: Int): RichEditorState {
        val bounds = computeLineBounds(state.text)
        val lineIdx = findLineIndex(bounds, cursorAfterSpace)
        val meta = state.lines.getOrElse(lineIdx) { EditorLineMeta() }
        if (meta.kind != EditorLineKind.PARAGRAPH) return state

        val lineStart = bounds[lineIdx].start
        val typedPrefix = state.text.substring(lineStart, cursorAfterSpace)
        val matchedMeta: EditorLineMeta? = when (typedPrefix) {
            "# " -> EditorLineMeta(EditorLineKind.H1)
            "## " -> EditorLineMeta(EditorLineKind.H2)
            "### " -> EditorLineMeta(EditorLineKind.H3)
            "- ", "* " -> EditorLineMeta(EditorLineKind.BULLET)
            "1. " -> EditorLineMeta(EditorLineKind.NUMBERED)
            "[] ", "[ ] " -> EditorLineMeta(EditorLineKind.CHECKBOX, checked = false)
            else -> null
        }
        if (matchedMeta == null) return state

        val trimmedText = state.text.substring(0, lineStart) + state.text.substring(cursorAfterSpace)
        val prefixLen = cursorAfterSpace - lineStart
        val adjustedSpans = transformSpansForEdit(
            spans = state.spans,
            editStart = lineStart,
            oldEditEnd = cursorAfterSpace,
            newEditEnd = lineStart,
            delta = -prefixLen,
            activeTypingStyles = emptySet()
        )
        val adjustedLines = state.lines.mapIndexed { idx, item ->
            if (idx == lineIdx) matchedMeta else item
        }
        return state.copy(
            text = trimmedText,
            selection = TextRange(lineStart),
            composition = null,
            lines = adjustedLines,
            spans = normalizeSpans(adjustedSpans, trimmedText.length)
        ).normalized()
    }

    fun toMarkup(): String {
        val bounds = computeLineBounds(text)
        var numberCounter = 0
        return bounds.mapIndexed { idx, bound ->
            val meta = lines.getOrElse(idx) { EditorLineMeta() }
            val lineText = text.substring(bound.start, bound.end)
            val lineSpans = spans.mapNotNull { span ->
                val s = maxOf(span.start, bound.start) - bound.start
                val e = minOf(span.end, bound.end) - bound.start
                if (s < e) span.copy(start = s, end = e) else null
            }
            val serializedInline = serializeLineWithSpans(lineText, lineSpans)
            when (meta.kind) {
                EditorLineKind.H1 -> { numberCounter = 0; "# $serializedInline" }
                EditorLineKind.H2 -> { numberCounter = 0; "## $serializedInline" }
                EditorLineKind.H3 -> { numberCounter = 0; "### $serializedInline" }
                EditorLineKind.BULLET -> { numberCounter = 0; "- $serializedInline" }
                EditorLineKind.NUMBERED -> { numberCounter++; "$numberCounter. $serializedInline" }
                EditorLineKind.CHECKBOX -> {
                    numberCounter = 0
                    if (meta.checked) "- [x] $serializedInline" else "- [ ] $serializedInline"
                }
                EditorLineKind.PARAGRAPH -> { numberCounter = 0; serializedInline }
            }
        }.joinToString("\n")
    }

    companion object {
        private val numberedLineRegex = Regex("^\\d+\\.\\s+(.*)$")
        private val numberedPrefixRegex = Regex("^\\d+\\.\\s+")
        private val markdownLinkRegex = Regex("^\\[([^\\]]+)\\]\\((https?://[^)]+)\\)")

        fun fromMarkup(raw: String, preserveCursorAtEnd: Boolean = true): RichEditorState {
            val rawLines = raw.split('\n')
            val plainBuilder = StringBuilder()
            val parsedLines = mutableListOf<EditorLineMeta>()
            val parsedSpans = mutableListOf<EditorInlineSpan>()

            rawLines.forEachIndexed { idx, rawLine ->
                if (idx > 0) plainBuilder.append('\n')
                val globalLineStart = plainBuilder.length
                val trimmedStart = rawLine.trimStart()

                val (meta, contentMarkup) = when {
                    trimmedStart.startsWith("### ") -> EditorLineMeta(EditorLineKind.H3) to trimmedStart.removePrefix("### ")
                    trimmedStart.startsWith("## ") -> EditorLineMeta(EditorLineKind.H2) to trimmedStart.removePrefix("## ")
                    trimmedStart.startsWith("# ") -> EditorLineMeta(EditorLineKind.H1) to trimmedStart.removePrefix("# ")
                    trimmedStart.startsWith("- [x] ", ignoreCase = true) ->
                        EditorLineMeta(EditorLineKind.CHECKBOX, checked = true) to trimmedStart.substring(6)
                    trimmedStart.startsWith("- [ ] ") ->
                        EditorLineMeta(EditorLineKind.CHECKBOX, checked = false) to trimmedStart.substring(6)
                    trimmedStart.startsWith("- ") -> EditorLineMeta(EditorLineKind.BULLET) to trimmedStart.removePrefix("- ")
                    numberedPrefixRegex.containsMatchIn(trimmedStart) -> {
                        val match = numberedLineRegex.find(trimmedStart)
                        EditorLineMeta(EditorLineKind.NUMBERED) to (match?.groupValues?.get(1) ?: trimmedStart)
                    }
                    else -> EditorLineMeta(EditorLineKind.PARAGRAPH) to rawLine
                }

                parsedLines.add(meta)
                val (plainLine, lineSpans) = parseInlineMarkup(contentMarkup)
                plainBuilder.append(plainLine)
                lineSpans.forEach { sp ->
                    parsedSpans.add(sp.copy(start = sp.start + globalLineStart, end = sp.end + globalLineStart))
                }
            }

            val fullText = plainBuilder.toString()
            return RichEditorState(
                text = fullText,
                selection = TextRange(if (preserveCursorAtEnd) fullText.length else 0),
                lines = parsedLines,
                spans = normalizeSpans(parsedSpans, fullText.length)
            ).normalized()
        }

        private fun parseInlineMarkup(markup: String): Pair<String, List<EditorInlineSpan>> {
            val out = StringBuilder()
            val spans = mutableListOf<EditorInlineSpan>()
            parseInlineRecursive(markup, 0, markup.length, emptySet(), out, spans)
            return out.toString() to spans
        }

        private fun parseInlineRecursive(
            src: String,
            from: Int,
            to: Int,
            activeKinds: Set<InlineStyleKind>,
            out: StringBuilder,
            spans: MutableList<EditorInlineSpan>
        ) {
            var i = from
            while (i < to) {
                when {
                    i + 2 <= to && src.startsWith("**", i) -> {
                        val close = findClosingMarker(src, i + 2, to, "**")
                        if (close > i + 2) {
                            val startOut = out.length
                            parseInlineRecursive(src, i + 2, close, activeKinds + InlineStyleKind.BOLD, out, spans)
                            val endOut = out.length
                            if (endOut > startOut) spans.add(EditorInlineSpan(startOut, endOut, InlineStyleKind.BOLD))
                            i = close + 2
                        } else {
                            out.append(src[i]); i++
                        }
                    }
                    i + 2 <= to && src.startsWith("__", i) -> {
                        val close = findClosingMarker(src, i + 2, to, "__")
                        if (close > i + 2) {
                            val startOut = out.length
                            parseInlineRecursive(src, i + 2, close, activeKinds + InlineStyleKind.UNDERLINE, out, spans)
                            val endOut = out.length
                            if (endOut > startOut) spans.add(EditorInlineSpan(startOut, endOut, InlineStyleKind.UNDERLINE))
                            i = close + 2
                        } else {
                            out.append(src[i]); i++
                        }
                    }
                    src[i] == '_' && (i == from || src[i - 1] != '_') && (i + 1 >= to || src[i + 1] != '_') -> {
                        val close = findClosingSingleUnderscore(src, i + 1, to)
                        if (close > i + 1) {
                            val startOut = out.length
                            parseInlineRecursive(src, i + 1, close, activeKinds + InlineStyleKind.ITALIC, out, spans)
                            val endOut = out.length
                            if (endOut > startOut) spans.add(EditorInlineSpan(startOut, endOut, InlineStyleKind.ITALIC))
                            i = close + 1
                        } else {
                            out.append(src[i]); i++
                        }
                    }
                    src[i] == '[' && !(i > from && src[i - 1] == '!') -> {
                        val m = markdownLinkRegex.find(src.substring(i, to))
                        if (m != null) {
                            val label = m.groupValues[1]
                            val url = m.groupValues[2]
                            val startOut = out.length
                            out.append(label)
                            val endOut = out.length
                            if (endOut > startOut) spans.add(EditorInlineSpan(startOut, endOut, InlineStyleKind.LINK, url))
                            i += m.value.length
                        } else {
                            out.append(src[i]); i++
                        }
                    }
                    else -> {
                        out.append(src[i]); i++
                    }
                }
            }
        }

        private fun findClosingMarker(src: String, start: Int, limit: Int, marker: String): Int {
            val found = src.indexOf(marker, start)
            return if (found in start..(limit - marker.length)) found else -1
        }

        private fun findClosingSingleUnderscore(src: String, start: Int, limit: Int): Int {
            var j = start
            while (j < limit) {
                if (src[j] == '_' &&
                    src[j - 1] != '_' &&
                    (j + 1 >= limit || src[j + 1] != '_')
                ) {
                    return j
                }
                j++
            }
            return -1
        }

        private fun serializeLineWithSpans(lineText: String, lineSpans: List<EditorInlineSpan>): String {
            if (lineText.isEmpty() || lineSpans.isEmpty()) return lineText
            val sb = StringBuilder()
            var boldOpen = false
            var italicOpen = false
            var underlineOpen = false
            var activeLinkUrl: String? = null

            for (i in 0 until lineText.length) {
                val wantBold = lineSpans.any { it.kind == InlineStyleKind.BOLD && i in it.start until it.end }
                val wantItalic = lineSpans.any { it.kind == InlineStyleKind.ITALIC && i in it.start until it.end }
                val wantUnderline = lineSpans.any { it.kind == InlineStyleKind.UNDERLINE && i in it.start until it.end }
                val wantLinkUrl = lineSpans.firstOrNull { it.kind == InlineStyleKind.LINK && i in it.start until it.end }?.url

                val needsReset = (boldOpen && !wantBold) ||
                    (italicOpen && !wantItalic) ||
                    (underlineOpen && !wantUnderline) ||
                    (activeLinkUrl != null && activeLinkUrl != wantLinkUrl)

                if (needsReset) {
                    if (underlineOpen) { sb.append("__"); underlineOpen = false }
                    if (italicOpen) { sb.append("_"); italicOpen = false }
                    if (boldOpen) { sb.append("**"); boldOpen = false }
                    if (activeLinkUrl != null) { sb.append("]($activeLinkUrl)"); activeLinkUrl = null }
                }

                if (wantLinkUrl != null && activeLinkUrl == null) { sb.append("["); activeLinkUrl = wantLinkUrl }
                if (wantBold && !boldOpen) { sb.append("**"); boldOpen = true }
                if (wantItalic && !italicOpen) { sb.append("_"); italicOpen = true }
                if (wantUnderline && !underlineOpen) { sb.append("__"); underlineOpen = true }

                sb.append(lineText[i])
            }

            if (underlineOpen) sb.append("__")
            if (italicOpen) sb.append("_")
            if (boldOpen) sb.append("**")
            if (activeLinkUrl != null) sb.append("]($activeLinkUrl)")
            return sb.toString()
        }

        private fun computeLineBounds(text: String): List<TextSpanBounds> {
            val bounds = mutableListOf<TextSpanBounds>()
            var start = 0
            for (i in text.indices) {
                if (text[i] == '\n') {
                    bounds.add(TextSpanBounds(start, i))
                    start = i + 1
                }
            }
            bounds.add(TextSpanBounds(start, text.length))
            return bounds
        }

        private fun findLineIndex(bounds: List<TextSpanBounds>, offset: Int): Int {
            for (i in bounds.indices) {
                val b = bounds[i]
                if (offset in b.start..b.end) return i
            }
            return (bounds.size - 1).coerceAtLeast(0)
        }

        private fun computeDiff(
            oldText: String,
            newText: String,
            oldSel: TextRange,
            newSel: TextRange
        ): Triple<Int, Int, Int> {
            val selBound = minOf(oldSel.min.coerceAtLeast(0), newSel.min.coerceAtLeast(0))
            val maxPrefix = minOf(oldText.length, newText.length, selBound.coerceAtLeast(0))
            var prefix = 0
            while (prefix < maxPrefix && oldText[prefix] == newText[prefix]) {
                prefix++
            }
            // If edit happened *before* selBound (e.g. autocorrect), prefix naturally stopped at the mismatch;
            // if text matched all the way up to maxPrefix, prefix stops cleanly right at the cursor boundary.
            val maxSuffix = minOf(oldText.length - prefix, newText.length - prefix)
            var suffix = 0
            while (suffix < maxSuffix &&
                oldText[oldText.length - 1 - suffix] == newText[newText.length - 1 - suffix]
            ) {
                suffix++
            }
            val oldEditEnd = oldText.length - suffix
            val newEditEnd = newText.length - suffix
            return Triple(prefix, oldEditEnd, newEditEnd)
        }

        private fun transformSpansForEdit(
            spans: List<EditorInlineSpan>,
            editStart: Int,
            oldEditEnd: Int,
            newEditEnd: Int,
            delta: Int,
            activeTypingStyles: Set<InlineStyleKind>
        ): List<EditorInlineSpan> {
            val result = mutableListOf<EditorInlineSpan>()
            spans.forEach { sp ->
                when {
                    sp.end <= editStart -> {
                        if (sp.end == editStart && newEditEnd > editStart && sp.kind in activeTypingStyles) {
                            result.add(sp.copy(end = newEditEnd))
                        } else {
                            result.add(sp)
                        }
                    }
                    sp.start >= oldEditEnd -> {
                        result.add(sp.copy(start = sp.start + delta, end = sp.end + delta))
                    }
                    sp.start <= editStart && sp.end >= oldEditEnd -> {
                        val updatedEnd = sp.end + delta
                        if (updatedEnd > sp.start) result.add(sp.copy(end = updatedEnd))
                    }
                    else -> {
                        if (sp.start < editStart) result.add(sp.copy(end = editStart))
                        if (sp.end > oldEditEnd) result.add(sp.copy(start = newEditEnd, end = sp.end + delta))
                    }
                }
            }

            if (newEditEnd > editStart) {
                activeTypingStyles.forEach { kind ->
                    if (kind != InlineStyleKind.LINK) {
                        result.add(EditorInlineSpan(editStart, newEditEnd, kind))
                    }
                }
            }
            return result
        }

        private fun stylesAtCursor(
            spans: List<EditorInlineSpan>,
            text: String,
            selection: TextRange
        ): Set<InlineStyleKind> {
            if (!selection.collapsed) {
                val s = selection.min.coerceIn(0, text.length)
                val e = selection.max.coerceIn(s, text.length)
                return InlineStyleKind.entries
                    .filter { it != InlineStyleKind.LINK && isRangeFullyCovered(spans, s, e, it) }
                    .toSet()
            }
            val pos = selection.start.coerceIn(0, text.length)
            if (pos == 0) {
                return spans.filter { it.kind != InlineStyleKind.LINK && it.start == 0 && it.end > 0 }
                    .map { it.kind }
                    .toSet()
            }
            // Look at the character right before the cursor (standard word-processor behavior)
            val probe = pos - 1
            return spans.filter { it.kind != InlineStyleKind.LINK && probe in it.start until it.end }
                .map { it.kind }
                .toSet()
        }

        private fun isRangeFullyCovered(
            spans: List<EditorInlineSpan>,
            start: Int,
            end: Int,
            kind: InlineStyleKind
        ): Boolean {
            if (start >= end) return false
            val matching = spans.filter { it.kind == kind && it.end > start && it.start < end }
                .sortedBy { it.start }
            var coveredUntil = start
            for (sp in matching) {
                if (sp.start > coveredUntil) return false
                coveredUntil = maxOf(coveredUntil, sp.end)
                if (coveredUntil >= end) return true
            }
            return coveredUntil >= end
        }

        private fun removeStyleFromRange(
            spans: List<EditorInlineSpan>,
            start: Int,
            end: Int,
            kind: InlineStyleKind
        ): List<EditorInlineSpan> {
            val out = mutableListOf<EditorInlineSpan>()
            spans.forEach { sp ->
                if (sp.kind != kind || sp.end <= start || sp.start >= end) {
                    out.add(sp)
                } else {
                    if (sp.start < start) out.add(sp.copy(end = start))
                    if (sp.end > end) out.add(sp.copy(start = end))
                }
            }
            return out
        }

        private fun normalizeSpans(spans: List<EditorInlineSpan>, maxLen: Int): List<EditorInlineSpan> {
            val valid = spans.mapNotNull { sp ->
                val s = sp.start.coerceIn(0, maxLen)
                val e = sp.end.coerceIn(0, maxLen)
                if (s < e) sp.copy(start = s, end = e) else null
            }
            val merged = mutableListOf<EditorInlineSpan>()
            valid.groupBy { it.kind to it.url }.values.forEach { group ->
                val sorted = group.sortedBy { it.start }
                var current = sorted.first()
                for (i in 1 until sorted.size) {
                    val next = sorted[i]
                    if (next.start <= current.end) {
                        current = current.copy(end = maxOf(current.end, next.end))
                    } else {
                        merged.add(current)
                        current = next
                    }
                }
                merged.add(current)
            }
            return merged.sortedWith(compareBy({ it.start }, { it.end }))
        }
    }
}

/**
 * Renders clean visual bullets (• ), auto-incrementing list numbers (1., 2., 3.),
 * and checkboxes (☐ / ☑) at line starts without embedding prefix clutter in editable text,
 * keeping OffsetMapping 100% monotonic and IME-safe.
 */
class WysiwygListVisualTransformation(
    private val lines: List<EditorLineMeta>,
    private val accentColor: Color
) : VisualTransformation {

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val lineBounds = mutableListOf<TextSpanBounds>()
        var s = 0
        for (i in raw.indices) {
            if (raw[i] == '\n') {
                lineBounds.add(TextSpanBounds(s, i))
                s = i + 1
            }
        }
        lineBounds.add(TextSpanBounds(s, raw.length))

        val prefixes = ArrayList<String>(lineBounds.size)
        var listNum = 0
        for (idx in lineBounds.indices) {
            val meta = lines.getOrElse(idx) { EditorLineMeta() }
            val prefix = when (meta.kind) {
                EditorLineKind.BULLET -> { listNum = 0; "•  " }
                EditorLineKind.NUMBERED -> { listNum++; "$listNum. " }
                EditorLineKind.CHECKBOX -> { listNum = 0; if (meta.checked) "☑  " else "☐  " }
                else -> { listNum = 0; "" }
            }
            prefixes.add(prefix)
        }

        val cumBefore = IntArray(lineBounds.size)
        val cumAfter = IntArray(lineBounds.size)
        var running = 0
        for (idx in lineBounds.indices) {
            cumBefore[idx] = running
            running += prefixes[idx].length
            cumAfter[idx] = running
        }

        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int {
                val o = offset.coerceIn(0, raw.length)
                for (idx in lineBounds.indices) {
                    val b = lineBounds[idx]
                    if (o in b.start..b.end) {
                        return o + cumAfter[idx]
                    }
                }
                return raw.length + running
            }

            override fun transformedToOriginal(offset: Int): Int {
                val totalTransformed = raw.length + running
                val t = offset.coerceIn(0, totalTransformed)
                for (idx in lineBounds.indices) {
                    val b = lineBounds[idx]
                    val trStart = b.start + cumBefore[idx]
                    val trTextStart = b.start + cumAfter[idx]
                    val trEnd = b.end + cumAfter[idx]
                    if (t <= trEnd) {
                        return if (t < trTextStart) b.start else (t - cumAfter[idx]).coerceIn(b.start, b.end)
                    }
                }
                return raw.length
            }
        }

        val transformedAnnotated = buildAnnotatedString {
            for (idx in lineBounds.indices) {
                val b = lineBounds[idx]
                val p = prefixes[idx]
                if (p.isNotEmpty()) {
                    val pStart = length
                    append(p)
                    addStyle(SpanStyle(color = accentColor, fontWeight = FontWeight.Bold), pStart, length)
                }
                append(raw.substring(b.start, b.end))
                if (idx < lineBounds.lastIndex) {
                    append('\n')
                }
            }

            text.spanStyles.forEach { range ->
                val trStart = mapping.originalToTransformed(range.start)
                val trEnd = mapping.originalToTransformed(range.end)
                if (trStart < trEnd) {
                    addStyle(range.item, trStart, trEnd)
                }
            }
        }

        return TransformedText(transformedAnnotated, mapping)
    }
}
