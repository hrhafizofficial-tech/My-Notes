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
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import com.example.core.BijoyToUnicodeConverter

enum class EditorLineKind {
    PARAGRAPH,
    H1,
    H2,
    H3,
    QUOTE,
    DIVIDER,
    PAGE_BREAK,
    BULLET,
    NUMBERED,
    CHECKBOX
}

data class EditorLineMeta(
    val kind: EditorLineKind = EditorLineKind.PARAGRAPH,
    val checked: Boolean = false,
    val align: String = "LEFT", // LEFT, CENTER, RIGHT, JUSTIFY
    val indentLevel: Int = 0    // 0..3
)

enum class InlineStyleKind {
    BOLD,
    ITALIC,
    UNDERLINE,
    STRIKE,
    HIGHLIGHT,
    CODE,
    SUPERSCRIPT,
    SUBSCRIPT,
    COLOR,
    LINK
}

data class EditorInlineSpan(
    val start: Int,
    val end: Int,
    val kind: InlineStyleKind,
    val url: String = "" // Holds URL for LINK, or #RRGGBB hex for COLOR
)

data class ActiveNoteFormats(
    val isH1: Boolean = false,
    val isH2: Boolean = false,
    val isH3: Boolean = false,
    val isQuote: Boolean = false,
    val isDivider: Boolean = false,
    val isBullet: Boolean = false,
    val isNumbered: Boolean = false,
    val isChecklist: Boolean = false,
    val isChecklistChecked: Boolean = false,
    val align: String = "LEFT",
    val indentLevel: Int = 0,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val isStrike: Boolean = false,
    val isHighlight: Boolean = false,
    val isCode: Boolean = false,
    val isSup: Boolean = false,
    val isSub: Boolean = false,
    val activeColorHex: String? = null
)

private data class TextSpanBounds(val start: Int, val end: Int)

data class RichEditorState(
    val text: String = "",
    val selection: TextRange = TextRange.Zero,
    val composition: TextRange? = null,
    val lines: List<EditorLineMeta> = listOf(EditorLineMeta()),
    val spans: List<EditorInlineSpan> = emptyList(),
    val activeTypingStyles: Set<InlineStyleKind> = emptySet(),
    val activeTypingColorHex: String? = null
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
        val primaryLine = selectedLines.firstOrNull() ?: EditorLineMeta()

        val activeColor = if (selection.collapsed) {
            activeTypingColorHex
        } else {
            spans.firstOrNull {
                it.kind == InlineStyleKind.COLOR &&
                    it.start <= minSel &&
                    it.end >= maxSel &&
                    minSel < maxSel
            }?.url?.takeIf { it.isNotBlank() }
        }

        return ActiveNoteFormats(
            isH1 = selectedLines.isNotEmpty() && selectedLines.all { it.kind == EditorLineKind.H1 },
            isH2 = selectedLines.isNotEmpty() && selectedLines.all { it.kind == EditorLineKind.H2 },
            isH3 = selectedLines.isNotEmpty() && selectedLines.all { it.kind == EditorLineKind.H3 },
            isQuote = selectedLines.isNotEmpty() && selectedLines.all { it.kind == EditorLineKind.QUOTE },
            isDivider = selectedLines.isNotEmpty() && selectedLines.all { it.kind == EditorLineKind.DIVIDER },
            isBullet = selectedLines.isNotEmpty() && selectedLines.all { it.kind == EditorLineKind.BULLET },
            isNumbered = selectedLines.isNotEmpty() && selectedLines.all { it.kind == EditorLineKind.NUMBERED },
            isChecklist = selectedLines.isNotEmpty() && selectedLines.all { it.kind == EditorLineKind.CHECKBOX },
            isChecklistChecked = selectedLines.isNotEmpty() && selectedLines.all { it.kind == EditorLineKind.CHECKBOX && it.checked },
            align = primaryLine.align,
            indentLevel = primaryLine.indentLevel,
            isBold = isInlineActive(InlineStyleKind.BOLD),
            isItalic = isInlineActive(InlineStyleKind.ITALIC),
            isUnderline = isInlineActive(InlineStyleKind.UNDERLINE),
            isStrike = isInlineActive(InlineStyleKind.STRIKE),
            isHighlight = isInlineActive(InlineStyleKind.HIGHLIGHT),
            isCode = isInlineActive(InlineStyleKind.CODE),
            isSup = isInlineActive(InlineStyleKind.SUPERSCRIPT),
            isSub = isInlineActive(InlineStyleKind.SUBSCRIPT),
            activeColorHex = activeColor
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
        mutedTextColor: Color,
        fontSizeScale: Float = 1.0f
    ): TextFieldValue {
        val scale = fontSizeScale.coerceIn(0.8f, 1.5f)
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
                            SpanStyle(fontSize = (24f * scale).sp, fontWeight = FontWeight.Bold),
                            bound.start,
                            bound.end
                        )
                        EditorLineKind.H2 -> addStyle(
                            SpanStyle(fontSize = (20f * scale).sp, fontWeight = FontWeight.Bold),
                            bound.start,
                            bound.end
                        )
                        EditorLineKind.H3 -> addStyle(
                            SpanStyle(fontSize = (17f * scale).sp, fontWeight = FontWeight.SemiBold, color = primaryColor),
                            bound.start,
                            bound.end
                        )
                        EditorLineKind.QUOTE -> addStyle(
                            SpanStyle(
                                fontStyle = FontStyle.Italic,
                                color = mutedTextColor,
                                background = primaryColor.copy(alpha = 0.07f)
                            ),
                            bound.start,
                            bound.end
                        )
                        EditorLineKind.DIVIDER -> addStyle(
                            SpanStyle(color = mutedTextColor, fontWeight = FontWeight.Light),
                            bound.start,
                            bound.end
                        )
                        EditorLineKind.PAGE_BREAK -> addStyle(
                            SpanStyle(
                                color = primaryColor,
                                fontWeight = FontWeight.Bold,
                                fontSize = (12.5f * scale).sp,
                                background = primaryColor.copy(alpha = 0.10f)
                            ),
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
                                    SpanStyle(fontFamily = FontFamily.Monospace, fontSize = (13f * scale).sp),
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
                        InlineStyleKind.STRIKE -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), s, e)
                        InlineStyleKind.HIGHLIGHT -> addStyle(
                            SpanStyle(background = Color(0xFFFEF08A), color = Color(0xFF1F2937)),
                            s,
                            e
                        )
                        InlineStyleKind.CODE -> addStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                background = Color(0xFFE5E7EB),
                                color = Color(0xFFB91C1C),
                                fontSize = (13.5f * scale).sp
                            ),
                            s,
                            e
                        )
                        InlineStyleKind.SUPERSCRIPT -> addStyle(
                            SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = (11f * scale).sp),
                            s,
                            e
                        )
                        InlineStyleKind.SUBSCRIPT -> addStyle(
                            SpanStyle(baselineShift = BaselineShift.Subscript, fontSize = (11f * scale).sp),
                            s,
                            e
                        )
                        InlineStyleKind.COLOR -> {
                            parseHexColorSafe(span.url)?.let { c ->
                                addStyle(SpanStyle(color = c), s, e)
                            }
                        }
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

            // Combine UNDERLINE + STRIKE properly where both overlap
            val underlineSpans = spans.filter { it.kind == InlineStyleKind.UNDERLINE }
            val strikeSpans = spans.filter { it.kind == InlineStyleKind.STRIKE }
            if (underlineSpans.isNotEmpty() && strikeSpans.isNotEmpty()) {
                val combined = TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                underlineSpans.forEach { u ->
                    strikeSpans.forEach { st ->
                        val oStart = maxOf(u.start, st.start).coerceIn(0, text.length)
                        val oEnd = minOf(u.end, st.end).coerceIn(0, text.length)
                        if (oStart < oEnd) {
                            addStyle(SpanStyle(textDecoration = combined), oStart, oEnd)
                        }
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
                meta.copy(
                    kind = newKind,
                    checked = if (newKind == EditorLineKind.CHECKBOX) meta.checked else false
                )
            } else {
                meta
            }
        }
        return copy(lines = updatedLines).normalized()
    }

    fun setLineAlign(targetAlign: String): RichEditorState {
        val clean = targetAlign.uppercase().takeIf { it in setOf("LEFT", "CENTER", "RIGHT", "JUSTIFY") } ?: "LEFT"
        val ranges = computeLineBounds(text)
        val minSel = selection.min.coerceIn(0, text.length)
        val maxSel = selection.max.coerceIn(minSel, text.length)
        val firstLine = findLineIndex(ranges, minSel)
        val lastLine = findLineIndex(ranges, maxSel)
        val updatedLines = lines.mapIndexed { idx, meta ->
            if (idx in firstLine..lastLine) meta.copy(align = clean) else meta
        }
        return copy(lines = updatedLines).normalized()
    }

    fun changeIndent(delta: Int): RichEditorState {
        val ranges = computeLineBounds(text)
        val minSel = selection.min.coerceIn(0, text.length)
        val maxSel = selection.max.coerceIn(minSel, text.length)
        val firstLine = findLineIndex(ranges, minSel)
        val lastLine = findLineIndex(ranges, maxSel)
        val updatedLines = lines.mapIndexed { idx, meta ->
            if (idx in firstLine..lastLine) {
                meta.copy(indentLevel = (meta.indentLevel + delta).coerceIn(0, 3))
            } else {
                meta
            }
        }
        return copy(lines = updatedLines).normalized()
    }

    fun insertDivider(): RichEditorState {
        val start = selection.min.coerceIn(0, text.length)
        val end = selection.max.coerceIn(start, text.length)
        val dividerText = "────────────────────"
        val prefix = if (start > 0 && text[start - 1] != '\n') "\n" else ""
        val suffix = "\n"
        val insertion = prefix + dividerText + suffix
        val next = replaceTextRange(start, end, insertion, applyActiveStyles = false)
        val nextBounds = computeLineBounds(next.text)
        val dividerOffset = (start + prefix.length).coerceIn(0, next.text.length)
        val divLineIdx = findLineIndex(nextBounds, dividerOffset)
        val updatedLines = next.lines.mapIndexed { idx, meta ->
            if (idx == divLineIdx) EditorLineMeta(kind = EditorLineKind.DIVIDER) else meta
        }
        val cursorAfter = (start + insertion.length).coerceIn(0, next.text.length)
        return next.copy(
            lines = updatedLines,
            selection = TextRange(cursorAfter),
            composition = null
        ).normalized()
    }

    fun insertPageBreak(): RichEditorState {
        val start = selection.min.coerceIn(0, text.length)
        val end = selection.max.coerceIn(start, text.length)
        val breakLabel = "── পাতা বিরতি / Page Break ──"
        val prefix = if (start > 0 && text[start - 1] != '\n') "\n" else ""
        val suffix = "\n"
        val insertion = prefix + breakLabel + suffix
        val next = replaceTextRange(start, end, insertion, applyActiveStyles = false)
        val nextBounds = computeLineBounds(next.text)
        val breakOffset = (start + prefix.length).coerceIn(0, next.text.length)
        val breakLineIdx = findLineIndex(nextBounds, breakOffset)
        val updatedLines = next.lines.mapIndexed { idx, meta ->
            if (idx == breakLineIdx) EditorLineMeta(kind = EditorLineKind.PAGE_BREAK) else meta
        }
        val cursorAfter = (start + insertion.length).coerceIn(0, next.text.length)
        return next.copy(
            lines = updatedLines,
            selection = TextRange(cursorAfter),
            composition = null
        ).normalized()
    }

    fun insertRichMarkupAtSelection(markup: String): RichEditorState {
        if (markup.isBlank()) return this
        val parsed = fromMarkup(markup, preserveCursorAtEnd = true)
        if (parsed.text.isEmpty()) return this

        val start = selection.min.coerceIn(0, text.length)
        val end = selection.max.coerceIn(start, text.length)
        val curBounds = computeLineBounds(text)
        val firstLineIdx = findLineIndex(curBounds, start)
        val lastLineIdx = findLineIndex(curBounds, end)

        val beforeText = text.substring(0, start)
        val afterText = text.substring(end)
        val needsLeadingNewline = parsed.lines.size > 1 && beforeText.isNotEmpty() && !beforeText.endsWith('\n')
        val leadPrefix = if (needsLeadingNewline) "\n" else ""
        val needsTrailingNewline = parsed.lines.size > 1 && afterText.isNotEmpty() && !afterText.startsWith('\n')
        val trailSuffix = if (needsTrailingNewline) "\n" else ""

        val fullInserted = leadPrefix + parsed.text + trailSuffix
        val newText = beforeText + fullInserted + afterText
        val insertTextOffset = start + leadPrefix.length

        // Shift existing spans around [start, end]
        val delta = fullInserted.length - (end - start)
        val shiftedExistingSpans = spans.mapNotNull { sp ->
            when {
                sp.end <= start -> sp
                sp.start >= end -> sp.copy(start = sp.start + delta, end = sp.end + delta)
                else -> {
                    if (sp.start < start) sp.copy(end = start) else null
                }
            }
        }
        val shiftedInsertedSpans = parsed.spans.map { sp ->
            sp.copy(start = sp.start + insertTextOffset, end = sp.end + insertTextOffset)
        }

        // Splice line metadata cleanly
        val updatedLines = mutableListOf<EditorLineMeta>()
        for (i in 0 until firstLineIdx) {
            updatedLines.add(lines.getOrElse(i) { EditorLineMeta() })
        }
        val firstOrigMeta = lines.getOrElse(firstLineIdx) { EditorLineMeta() }
        if (needsLeadingNewline) {
            updatedLines.add(firstOrigMeta)
            updatedLines.addAll(parsed.lines)
        } else {
            val firstParsed = parsed.lines.firstOrNull() ?: EditorLineMeta()
            val mergedFirst = if (firstParsed.kind != EditorLineKind.PARAGRAPH || firstParsed.align != "LEFT" || firstParsed.indentLevel > 0) {
                firstParsed
            } else {
                firstOrigMeta
            }
            updatedLines.add(mergedFirst)
            if (parsed.lines.size > 1) {
                updatedLines.addAll(parsed.lines.drop(1))
            }
        }
        if (needsTrailingNewline) {
            updatedLines.add(lines.getOrElse(lastLineIdx) { EditorLineMeta() })
        }
        for (i in (lastLineIdx + 1) until lines.size) {
            updatedLines.add(lines[i])
        }

        val cursorAfter = (insertTextOffset + parsed.text.length).coerceIn(0, newText.length)
        return RichEditorState(
            text = newText,
            selection = TextRange(cursorAfter),
            composition = null,
            lines = updatedLines,
            spans = normalizeSpans(shiftedExistingSpans + shiftedInsertedSpans, newText.length),
            activeTypingStyles = emptySet(),
            activeTypingColorHex = null
        ).normalized()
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
            val base = when (kind) {
                InlineStyleKind.SUPERSCRIPT -> activeTypingStyles - InlineStyleKind.SUBSCRIPT
                InlineStyleKind.SUBSCRIPT -> activeTypingStyles - InlineStyleKind.SUPERSCRIPT
                else -> activeTypingStyles
            }
            val updated = if (kind in activeTypingStyles) base - kind else base + kind
            return copy(activeTypingStyles = updated)
        }

        val start = selection.min.coerceIn(0, text.length)
        val end = selection.max.coerceIn(start, text.length)
        val alreadyCovered = isRangeFullyCovered(spans, start, end, kind)
        var updatedSpans = if (alreadyCovered) {
            removeStyleFromRange(spans, start, end, kind)
        } else {
            val cleared = when (kind) {
                InlineStyleKind.SUPERSCRIPT -> removeStyleFromRange(spans, start, end, InlineStyleKind.SUBSCRIPT)
                InlineStyleKind.SUBSCRIPT -> removeStyleFromRange(spans, start, end, InlineStyleKind.SUPERSCRIPT)
                else -> spans
            }
            cleared + EditorInlineSpan(start, end, kind)
        }
        val baseTyping = when (kind) {
            InlineStyleKind.SUPERSCRIPT -> activeTypingStyles - InlineStyleKind.SUBSCRIPT
            InlineStyleKind.SUBSCRIPT -> activeTypingStyles - InlineStyleKind.SUPERSCRIPT
            else -> activeTypingStyles
        }
        val updatedTyping = if (alreadyCovered) baseTyping - kind else baseTyping + kind
        return copy(
            spans = normalizeSpans(updatedSpans, text.length),
            activeTypingStyles = updatedTyping
        ).normalized()
    }

    fun setTextColor(hex: String?): RichEditorState {
        val cleanHex = hex?.trim()?.takeIf { it.matches(Regex("^#[0-9A-Fa-f]{6}$")) }
        if (selection.collapsed) {
            return if (cleanHex == null) {
                copy(
                    activeTypingStyles = activeTypingStyles - InlineStyleKind.COLOR,
                    activeTypingColorHex = null
                )
            } else {
                copy(
                    activeTypingStyles = activeTypingStyles + InlineStyleKind.COLOR,
                    activeTypingColorHex = cleanHex
                )
            }
        }

        val start = selection.min.coerceIn(0, text.length)
        val end = selection.max.coerceIn(start, text.length)
        val withoutOldColor = removeStyleFromRange(spans, start, end, InlineStyleKind.COLOR)
        val updatedSpans = if (cleanHex == null) {
            withoutOldColor
        } else {
            withoutOldColor + EditorInlineSpan(start, end, InlineStyleKind.COLOR, url = cleanHex)
        }
        return copy(
            spans = normalizeSpans(updatedSpans, text.length),
            activeTypingStyles = if (cleanHex == null) activeTypingStyles - InlineStyleKind.COLOR else activeTypingStyles + InlineStyleKind.COLOR,
            activeTypingColorHex = cleanHex
        ).normalized()
    }

    fun clearFormattingAtSelection(): RichEditorState {
        val ranges = computeLineBounds(text)
        val minSel = selection.min.coerceIn(0, text.length)
        val maxSel = selection.max.coerceIn(minSel, text.length)
        val firstLine = findLineIndex(ranges, minSel)
        val lastLine = findLineIndex(ranges, maxSel)

        val resetLines = lines.mapIndexed { idx, meta ->
            if (idx in firstLine..lastLine) EditorLineMeta(kind = EditorLineKind.PARAGRAPH) else meta
        }

        val clearedSpans = if (selection.collapsed) {
            spans
        } else {
            var remaining = spans
            InlineStyleKind.entries.forEach { kind ->
                if (kind != InlineStyleKind.LINK) {
                    remaining = removeStyleFromRange(remaining, minSel, maxSel, kind)
                }
            }
            remaining
        }
        return copy(
            lines = resetLines,
            spans = normalizeSpans(clearedSpans, text.length),
            activeTypingStyles = emptySet(),
            activeTypingColorHex = null
        ).normalized()
    }

    fun findAndReplaceAll(
        find: String,
        replace: String,
        ignoreCase: Boolean = true
    ): Pair<RichEditorState, Int> {
        if (find.isEmpty() || text.isEmpty()) return this to 0
        var count = 0
        var working = this
        var searchFrom = 0
        while (searchFrom <= working.text.length - find.length) {
            val foundIdx = working.text.indexOf(find, startIndex = searchFrom, ignoreCase = ignoreCase)
            if (foundIdx < 0) break
            working = working.replaceTextRange(
                start = foundIdx,
                oldEnd = foundIdx + find.length,
                replacement = replace,
                applyActiveStyles = false
            )
            count++
            searchFrom = foundIdx + replace.length
        }
        return working.normalized() to count
    }

    fun convertBijoyInSelectionOrAll(): Pair<RichEditorState, Boolean> {
        if (text.isEmpty()) return this to false
        return if (!selection.collapsed) {
            val start = selection.min.coerceIn(0, text.length)
            val end = selection.max.coerceIn(start, text.length)
            val slice = text.substring(start, end)
            val converted = BijoyToUnicodeConverter.convert(slice)
            if (converted == slice) {
                this to false
            } else {
                val next = replaceTextRange(start, end, converted, applyActiveStyles = false)
                next.copy(selection = TextRange(start, start + converted.length)).normalized() to true
            }
        } else {
            val converted = BijoyToUnicodeConverter.convert(text)
            if (converted == text) {
                this to false
            } else {
                val updatedLines = lines.take(converted.count { it == '\n' } + 1)
                copy(
                    text = converted,
                    selection = TextRange(converted.length),
                    composition = null,
                    lines = updatedLines,
                    spans = emptyList()
                ).normalized() to true
            }
        }
    }

    fun detectAndConvertPastedBijoy(newValue: TextFieldValue): Pair<RichEditorState, Boolean> {
        val next = applyTextFieldChange(newValue)
        val deltaLen = newValue.text.length - text.length
        // Only auto-convert on multi-character insertions (paste/drop), never on single keystrokes
        if (deltaLen < 2) return next to false

        val (editStart, _, newEditEnd) = computeDiff(text, newValue.text, selection, newValue.selection)
        if (newEditEnd - editStart < 2) return next to false

        val inserted = newValue.text.substring(editStart, newEditEnd)
        val (converted, didConvert) = BijoyToUnicodeConverter.autoConvertIfBijoy(inserted)
        if (!didConvert) return next to false

        val convertedState = next.replaceTextRange(
            start = editStart,
            oldEnd = newEditEnd,
            replacement = converted,
            applyActiveStyles = false
        )
        return convertedState.copy(
            selection = TextRange(editStart + converted.length),
            composition = null
        ).normalized() to true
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
            val refreshedColor = if (selectionMoved) {
                colorAtCursor(spans, text, newValue.selection)
            } else {
                activeTypingColorHex
            }
            return copy(
                selection = newValue.selection,
                composition = newValue.composition,
                activeTypingStyles = refreshedTyping,
                activeTypingColorHex = refreshedColor
            ).normalized()
        }

        val oldRanges = computeLineBounds(text)
        val (editStart, oldEditEnd, newEditEnd) = computeDiff(text, newText, selection, newValue.selection)
        val delta = newText.length - text.length

        // 1. Backspace at column 0 of a formatted line clears its format first
        if (newValue.selection.collapsed &&
            oldEditEnd - editStart == 1 &&
            newEditEnd == editStart &&
            text[editStart] == '\n'
        ) {
            val mergedRightLine = findLineIndex(oldRanges, oldEditEnd)
            val meta = lines.getOrElse(mergedRightLine) { EditorLineMeta() }
            if (meta.kind != EditorLineKind.PARAGRAPH) {
                val clearedLines = lines.mapIndexed { idx, item ->
                    if (idx == mergedRightLine) item.copy(kind = EditorLineKind.PARAGRAPH, checked = false) else item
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

        // 2. Enter pressed on an empty list item / quote exits it cleanly
        if (newValue.selection.collapsed && oldNlDeleted == 0 && newNlInserted == 1 && insertedSlice == "\n") {
            val origMeta = lines.getOrElse(firstLineIdx) { EditorLineMeta() }
            val origBound = oldRanges[firstLineIdx]
            if (origMeta.kind in listOf(
                    EditorLineKind.BULLET,
                    EditorLineKind.NUMBERED,
                    EditorLineKind.CHECKBOX,
                    EditorLineKind.QUOTE
                ) && text.substring(origBound.start, origBound.end).isBlank()
            ) {
                val exitedLines = lines.mapIndexed { idx, item ->
                    if (idx == firstLineIdx) item.copy(kind = EditorLineKind.PARAGRAPH, checked = false) else item
                }
                return copy(
                    text = text,
                    selection = TextRange(origBound.start),
                    composition = null,
                    lines = exitedLines,
                    activeTypingStyles = emptySet(),
                    activeTypingColorHex = null
                ).normalized()
            }
        }

        // 3. Transform inline spans across the edit
        val updatedSpans = transformSpansForEdit(
            spans = spans,
            editStart = editStart,
            oldEditEnd = oldEditEnd,
            newEditEnd = newEditEnd,
            delta = delta,
            activeTypingStyles = activeTypingStyles,
            activeTypingColorHex = activeTypingColorHex
        )

        // 4. Transform line metadata across the edit
        val updatedLines = mutableListOf<EditorLineMeta>()
        for (i in 0 until firstLineIdx) {
            updatedLines.add(lines.getOrElse(i) { EditorLineMeta() })
        }

        val firstOrigMeta = lines.getOrElse(firstLineIdx) { EditorLineMeta() }
        val firstOrigBound = oldRanges[firstLineIdx]
        var updatedTypingStyles = activeTypingStyles
        var updatedTypingColor = activeTypingColorHex

        when {
            newNlInserted == 0 -> {
                updatedLines.add(firstOrigMeta)
            }
            newNlInserted == 1 && oldNlDeleted == 0 && insertedSlice == "\n" -> {
                when (firstOrigMeta.kind) {
                    EditorLineKind.BULLET,
                    EditorLineKind.NUMBERED,
                    EditorLineKind.QUOTE -> {
                        updatedLines.add(firstOrigMeta)
                        updatedLines.add(firstOrigMeta)
                    }
                    EditorLineKind.CHECKBOX -> {
                        updatedLines.add(firstOrigMeta)
                        updatedLines.add(firstOrigMeta.copy(checked = false))
                    }
                    EditorLineKind.H1,
                    EditorLineKind.H2,
                    EditorLineKind.H3,
                    EditorLineKind.DIVIDER,
                    EditorLineKind.PAGE_BREAK -> {
                        val atLineStart = editStart == firstOrigBound.start && firstOrigBound.start < firstOrigBound.end
                        if (atLineStart) {
                            updatedLines.add(EditorLineMeta(EditorLineKind.PARAGRAPH))
                            updatedLines.add(firstOrigMeta)
                        } else {
                            updatedLines.add(firstOrigMeta)
                            updatedLines.add(EditorLineMeta(EditorLineKind.PARAGRAPH, align = firstOrigMeta.align))
                            updatedTypingStyles = emptySet()
                            updatedTypingColor = null
                        }
                    }
                    EditorLineKind.PARAGRAPH -> {
                        updatedLines.add(firstOrigMeta)
                        updatedLines.add(EditorLineMeta(EditorLineKind.PARAGRAPH, align = firstOrigMeta.align, indentLevel = firstOrigMeta.indentLevel))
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
            activeTypingStyles = updatedTypingStyles,
            activeTypingColorHex = updatedTypingColor
        ).normalized()

        // 5. Conventional live Markdown typing shortcuts on Space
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
        val base = if (applyActiveStyles) this else copy(activeTypingStyles = emptySet(), activeTypingColorHex = null)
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
            "# " -> meta.copy(kind = EditorLineKind.H1)
            "## " -> meta.copy(kind = EditorLineKind.H2)
            "### " -> meta.copy(kind = EditorLineKind.H3)
            "> " -> meta.copy(kind = EditorLineKind.QUOTE)
            "- ", "* " -> meta.copy(kind = EditorLineKind.BULLET)
            "1. " -> meta.copy(kind = EditorLineKind.NUMBERED)
            "[] ", "[ ] " -> meta.copy(kind = EditorLineKind.CHECKBOX, checked = false)
            "--- " -> EditorLineMeta(kind = EditorLineKind.DIVIDER)
            else -> null
        }
        if (matchedMeta == null) return state

        val isDividerShortcut = matchedMeta.kind == EditorLineKind.DIVIDER
        val replacement = if (isDividerShortcut) "────────────────────" else ""
        val trimmedText = state.text.substring(0, lineStart) + replacement + state.text.substring(cursorAfterSpace)
        val prefixLen = cursorAfterSpace - lineStart
        val adjustedSpans = transformSpansForEdit(
            spans = state.spans,
            editStart = lineStart,
            oldEditEnd = cursorAfterSpace,
            newEditEnd = lineStart + replacement.length,
            delta = replacement.length - prefixLen,
            activeTypingStyles = emptySet(),
            activeTypingColorHex = null
        )
        val adjustedLines = state.lines.mapIndexed { idx, item ->
            if (idx == lineIdx) matchedMeta else item
        }
        return state.copy(
            text = trimmedText,
            selection = TextRange(lineStart + replacement.length),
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
            if (meta.kind == EditorLineKind.DIVIDER) {
                numberCounter = 0
                return@mapIndexed "---"
            }
            if (meta.kind == EditorLineKind.PAGE_BREAK) {
                numberCounter = 0
                return@mapIndexed "===PAGEBREAK==="
            }
            val lineText = text.substring(bound.start, bound.end)
            val lineSpans = spans.mapNotNull { span ->
                val s = maxOf(span.start, bound.start) - bound.start
                val e = minOf(span.end, bound.end) - bound.start
                if (s < e) span.copy(start = s, end = e) else null
            }
            val serializedInline = serializeLineWithSpans(lineText, lineSpans)
            val prefix = buildString {
                if (meta.align != "LEFT" && meta.align.isNotBlank()) append("{align:${meta.align.uppercase()}} ")
                if (meta.indentLevel > 0) append("{indent:${meta.indentLevel.coerceIn(0, 3)}} ")
            }
            when (meta.kind) {
                EditorLineKind.H1 -> { numberCounter = 0; "${prefix}# $serializedInline" }
                EditorLineKind.H2 -> { numberCounter = 0; "${prefix}## $serializedInline" }
                EditorLineKind.H3 -> { numberCounter = 0; "${prefix}### $serializedInline" }
                EditorLineKind.QUOTE -> { numberCounter = 0; "${prefix}> $serializedInline" }
                EditorLineKind.BULLET -> { numberCounter = 0; "${prefix}- $serializedInline" }
                EditorLineKind.NUMBERED -> { numberCounter++; "${prefix}$numberCounter. $serializedInline" }
                EditorLineKind.CHECKBOX -> {
                    numberCounter = 0
                    if (meta.checked) "${prefix}- [x] $serializedInline" else "${prefix}- [ ] $serializedInline"
                }
                EditorLineKind.DIVIDER -> { numberCounter = 0; "---" }
                EditorLineKind.PAGE_BREAK -> { numberCounter = 0; "===PAGEBREAK===" }
                EditorLineKind.PARAGRAPH -> { numberCounter = 0; "${prefix}$serializedInline" }
            }
        }.joinToString("\n")
    }

    companion object {
        private val numberedLineRegex = Regex("^\\d+\\.\\s+(.*)$")
        private val numberedPrefixRegex = Regex("^\\d+\\.\\s+")
        private val markdownLinkRegex = Regex("^\\[([^\\]]+)\\]\\((https?://[^)]+)\\)")
        private val alignPrefixRegex = Regex("^\\{align:(LEFT|CENTER|RIGHT|JUSTIFY)\\}\\s*", RegexOption.IGNORE_CASE)
        private val indentPrefixRegex = Regex("^\\{indent:([0-3])\\}\\s*", RegexOption.IGNORE_CASE)
        private val colorOpenRegex = Regex("^\\{\\{color:(#[0-9A-Fa-f]{6,8})\\}\\}")

        fun fromMarkup(raw: String, preserveCursorAtEnd: Boolean = true): RichEditorState {
            val rawLines = raw.split('\n')
            val plainBuilder = StringBuilder()
            val parsedLines = mutableListOf<EditorLineMeta>()
            val parsedSpans = mutableListOf<EditorInlineSpan>()

            rawLines.forEachIndexed { idx, origRawLine ->
                if (idx > 0) plainBuilder.append('\n')
                val globalLineStart = plainBuilder.length

                var workingLine = origRawLine
                var align = "LEFT"
                var indent = 0
                alignPrefixRegex.find(workingLine)?.let { m ->
                    align = m.groupValues[1].uppercase()
                    workingLine = workingLine.removeRange(m.range)
                }
                indentPrefixRegex.find(workingLine)?.let { m ->
                    indent = m.groupValues[1].toIntOrNull()?.coerceIn(0, 3) ?: 0
                    workingLine = workingLine.removeRange(m.range)
                }

                val trimmedStart = workingLine.trimStart()
                val trimmed = workingLine.trim()

                val (meta, contentMarkup) = when {
                    trimmed == "===PAGEBREAK===" || trimmed.equals("[PAGEBREAK]", ignoreCase = true) ->
                        EditorLineMeta(EditorLineKind.PAGE_BREAK) to "── পাতা বিরতি / Page Break ──"
                    trimmed == "---" || trimmed == "***" ->
                        EditorLineMeta(EditorLineKind.DIVIDER) to "────────────────────"
                    trimmedStart.startsWith("### ") ->
                        EditorLineMeta(EditorLineKind.H3, align = align, indentLevel = indent) to trimmedStart.removePrefix("### ")
                    trimmedStart.startsWith("## ") ->
                        EditorLineMeta(EditorLineKind.H2, align = align, indentLevel = indent) to trimmedStart.removePrefix("## ")
                    trimmedStart.startsWith("# ") ->
                        EditorLineMeta(EditorLineKind.H1, align = align, indentLevel = indent) to trimmedStart.removePrefix("# ")
                    trimmedStart.startsWith("> ") ->
                        EditorLineMeta(EditorLineKind.QUOTE, align = align, indentLevel = indent) to trimmedStart.removePrefix("> ")
                    trimmedStart.startsWith("- [x] ", ignoreCase = true) ->
                        EditorLineMeta(EditorLineKind.CHECKBOX, checked = true, align = align, indentLevel = indent) to trimmedStart.substring(6)
                    trimmedStart.startsWith("- [ ] ") ->
                        EditorLineMeta(EditorLineKind.CHECKBOX, checked = false, align = align, indentLevel = indent) to trimmedStart.substring(6)
                    trimmedStart.startsWith("- ") ->
                        EditorLineMeta(EditorLineKind.BULLET, align = align, indentLevel = indent) to trimmedStart.removePrefix("- ")
                    numberedPrefixRegex.containsMatchIn(trimmedStart) -> {
                        val match = numberedLineRegex.find(trimmedStart)
                        EditorLineMeta(EditorLineKind.NUMBERED, align = align, indentLevel = indent) to (match?.groupValues?.get(1) ?: trimmedStart)
                    }
                    else -> EditorLineMeta(EditorLineKind.PARAGRAPH, align = align, indentLevel = indent) to workingLine
                }

                parsedLines.add(meta)
                if (meta.kind == EditorLineKind.DIVIDER || meta.kind == EditorLineKind.PAGE_BREAK) {
                    plainBuilder.append(contentMarkup)
                } else {
                    val (plainLine, lineSpans) = parseInlineMarkup(contentMarkup)
                    plainBuilder.append(plainLine)
                    lineSpans.forEach { sp ->
                        parsedSpans.add(sp.copy(start = sp.start + globalLineStart, end = sp.end + globalLineStart))
                    }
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
            parseInlineRecursive(markup, 0, markup.length, out, spans)
            return out.toString() to spans
        }

        private fun parseInlineRecursive(
            src: String,
            from: Int,
            to: Int,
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
                            parseInlineRecursive(src, i + 2, close, out, spans)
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
                            parseInlineRecursive(src, i + 2, close, out, spans)
                            val endOut = out.length
                            if (endOut > startOut) spans.add(EditorInlineSpan(startOut, endOut, InlineStyleKind.UNDERLINE))
                            i = close + 2
                        } else {
                            out.append(src[i]); i++
                        }
                    }
                    i + 2 <= to && src.startsWith("~~", i) -> {
                        val close = findClosingMarker(src, i + 2, to, "~~")
                        if (close > i + 2) {
                            val startOut = out.length
                            parseInlineRecursive(src, i + 2, close, out, spans)
                            val endOut = out.length
                            if (endOut > startOut) spans.add(EditorInlineSpan(startOut, endOut, InlineStyleKind.STRIKE))
                            i = close + 2
                        } else {
                            out.append(src[i]); i++
                        }
                    }
                    i + 2 <= to && src.startsWith("==", i) -> {
                        val close = findClosingMarker(src, i + 2, to, "==")
                        if (close > i + 2) {
                            val startOut = out.length
                            parseInlineRecursive(src, i + 2, close, out, spans)
                            val endOut = out.length
                            if (endOut > startOut) spans.add(EditorInlineSpan(startOut, endOut, InlineStyleKind.HIGHLIGHT))
                            i = close + 2
                        } else {
                            out.append(src[i]); i++
                        }
                    }
                    src[i] == '`' -> {
                        val close = findClosingMarker(src, i + 1, to, "`")
                        if (close > i + 1) {
                            val startOut = out.length
                            out.append(src.substring(i + 1, close))
                            val endOut = out.length
                            if (endOut > startOut) spans.add(EditorInlineSpan(startOut, endOut, InlineStyleKind.CODE))
                            i = close + 1
                        } else {
                            out.append(src[i]); i++
                        }
                    }
                    i + 7 <= to && src.startsWith("{{sup}}", i) -> {
                        val close = findClosingMarker(src, i + 7, to, "{{/sup}}")
                        if (close > i + 7) {
                            val startOut = out.length
                            parseInlineRecursive(src, i + 7, close, out, spans)
                            val endOut = out.length
                            if (endOut > startOut) spans.add(EditorInlineSpan(startOut, endOut, InlineStyleKind.SUPERSCRIPT))
                            i = close + 8
                        } else {
                            out.append(src[i]); i++
                        }
                    }
                    i + 7 <= to && src.startsWith("{{sub}}", i) -> {
                        val close = findClosingMarker(src, i + 7, to, "{{/sub}}")
                        if (close > i + 7) {
                            val startOut = out.length
                            parseInlineRecursive(src, i + 7, close, out, spans)
                            val endOut = out.length
                            if (endOut > startOut) spans.add(EditorInlineSpan(startOut, endOut, InlineStyleKind.SUBSCRIPT))
                            i = close + 8
                        } else {
                            out.append(src[i]); i++
                        }
                    }
                    i + 8 <= to && src.startsWith("{{color:", i) -> {
                        val m = colorOpenRegex.find(src.substring(i, to))
                        val closeTag = "{{/color}}"
                        val close = if (m != null) findClosingMarker(src, i + m.value.length, to, closeTag) else -1
                        if (m != null && close > i + m.value.length) {
                            val startOut = out.length
                            parseInlineRecursive(src, i + m.value.length, close, out, spans)
                            val endOut = out.length
                            if (endOut > startOut) {
                                spans.add(EditorInlineSpan(startOut, endOut, InlineStyleKind.COLOR, url = m.groupValues[1].uppercase()))
                            }
                            i = close + closeTag.length
                        } else {
                            out.append(src[i]); i++
                        }
                    }
                    src[i] == '_' && (i == from || src[i - 1] != '_') && (i + 1 >= to || src[i + 1] != '_') -> {
                        val close = findClosingSingleUnderscore(src, i + 1, to)
                        if (close > i + 1) {
                            val startOut = out.length
                            parseInlineRecursive(src, i + 1, close, out, spans)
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
            var strikeOpen = false
            var highlightOpen = false
            var codeOpen = false
            var supOpen = false
            var subOpen = false
            var activeColor: String? = null
            var activeLinkUrl: String? = null

            for (i in 0 until lineText.length) {
                val wantBold = lineSpans.any { it.kind == InlineStyleKind.BOLD && i in it.start until it.end }
                val wantItalic = lineSpans.any { it.kind == InlineStyleKind.ITALIC && i in it.start until it.end }
                val wantUnderline = lineSpans.any { it.kind == InlineStyleKind.UNDERLINE && i in it.start until it.end }
                val wantStrike = lineSpans.any { it.kind == InlineStyleKind.STRIKE && i in it.start until it.end }
                val wantHighlight = lineSpans.any { it.kind == InlineStyleKind.HIGHLIGHT && i in it.start until it.end }
                val wantCode = lineSpans.any { it.kind == InlineStyleKind.CODE && i in it.start until it.end }
                val wantSup = lineSpans.any { it.kind == InlineStyleKind.SUPERSCRIPT && i in it.start until it.end }
                val wantSub = !wantSup && lineSpans.any { it.kind == InlineStyleKind.SUBSCRIPT && i in it.start until it.end }
                val wantColor = lineSpans.firstOrNull { it.kind == InlineStyleKind.COLOR && i in it.start until it.end }?.url?.takeIf { it.isNotBlank() }
                val wantLinkUrl = lineSpans.firstOrNull { it.kind == InlineStyleKind.LINK && i in it.start until it.end }?.url

                val needsReset = (boldOpen && !wantBold) ||
                    (italicOpen && !wantItalic) ||
                    (underlineOpen && !wantUnderline) ||
                    (strikeOpen && !wantStrike) ||
                    (highlightOpen && !wantHighlight) ||
                    (codeOpen && !wantCode) ||
                    (supOpen && !wantSup) ||
                    (subOpen && !wantSub) ||
                    (activeColor != null && activeColor != wantColor) ||
                    (activeLinkUrl != null && activeLinkUrl != wantLinkUrl)

                if (needsReset) {
                    if (codeOpen) { sb.append("`"); codeOpen = false }
                    if (subOpen) { sb.append("{{/sub}}"); subOpen = false }
                    if (supOpen) { sb.append("{{/sup}}"); supOpen = false }
                    if (highlightOpen) { sb.append("=="); highlightOpen = false }
                    if (strikeOpen) { sb.append("~~"); strikeOpen = false }
                    if (underlineOpen) { sb.append("__"); underlineOpen = false }
                    if (italicOpen) { sb.append("_"); italicOpen = false }
                    if (boldOpen) { sb.append("**"); boldOpen = false }
                    if (activeColor != null) { sb.append("{{/color}}"); activeColor = null }
                    if (activeLinkUrl != null) { sb.append("]($activeLinkUrl)"); activeLinkUrl = null }
                }

                if (wantLinkUrl != null && activeLinkUrl == null) { sb.append("["); activeLinkUrl = wantLinkUrl }
                if (wantColor != null && activeColor == null) { sb.append("{{color:$wantColor}}"); activeColor = wantColor }
                if (wantBold && !boldOpen) { sb.append("**"); boldOpen = true }
                if (wantItalic && !italicOpen) { sb.append("_"); italicOpen = true }
                if (wantUnderline && !underlineOpen) { sb.append("__"); underlineOpen = true }
                if (wantStrike && !strikeOpen) { sb.append("~~"); strikeOpen = true }
                if (wantHighlight && !highlightOpen) { sb.append("=="); highlightOpen = true }
                if (wantSup && !supOpen) { sb.append("{{sup}}"); supOpen = true }
                if (wantSub && !subOpen) { sb.append("{{sub}}"); subOpen = true }
                if (wantCode && !codeOpen) { sb.append("`"); codeOpen = true }

                sb.append(lineText[i])
            }

            if (codeOpen) sb.append("`")
            if (subOpen) sb.append("{{/sub}}")
            if (supOpen) sb.append("{{/sup}}")
            if (highlightOpen) sb.append("==")
            if (strikeOpen) sb.append("~~")
            if (underlineOpen) sb.append("__")
            if (italicOpen) sb.append("_")
            if (boldOpen) sb.append("**")
            if (activeColor != null) sb.append("{{/color}}")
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
            activeTypingStyles: Set<InlineStyleKind>,
            activeTypingColorHex: String?
        ): List<EditorInlineSpan> {
            val result = mutableListOf<EditorInlineSpan>()
            spans.forEach { sp ->
                val matchesActive = sp.kind in activeTypingStyles &&
                    (sp.kind != InlineStyleKind.COLOR || sp.url == activeTypingColorHex)
                when {
                    sp.end <= editStart -> {
                        if (sp.end == editStart && newEditEnd > editStart && matchesActive) {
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
                    when (kind) {
                        InlineStyleKind.LINK -> Unit
                        InlineStyleKind.COLOR -> if (!activeTypingColorHex.isNullOrBlank()) {
                            result.add(EditorInlineSpan(editStart, newEditEnd, kind, url = activeTypingColorHex))
                        }
                        else -> result.add(EditorInlineSpan(editStart, newEditEnd, kind))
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
            val probe = pos - 1
            return spans.filter { it.kind != InlineStyleKind.LINK && probe in it.start until it.end }
                .map { it.kind }
                .toSet()
        }

        private fun colorAtCursor(
            spans: List<EditorInlineSpan>,
            text: String,
            selection: TextRange
        ): String? {
            if (text.isEmpty()) return null
            val probe = if (selection.collapsed) {
                (selection.start - 1).coerceIn(0, text.length - 1)
            } else {
                selection.min.coerceIn(0, text.length - 1)
            }
            return spans.firstOrNull {
                it.kind == InlineStyleKind.COLOR && probe in it.start until it.end
            }?.url?.takeIf { it.isNotBlank() }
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

        private fun parseHexColorSafe(hex: String): Color? {
            if (hex.isBlank()) return null
            return runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrNull()
        }
    }
}

/**
 * Renders clean visual bullets (• ), auto-incrementing list numbers (1., 2., 3.),
 * checkboxes (☐ / ☑), quote bars (│ ), and indentation spaces at line starts without
 * embedding prefix clutter in editable text, keeping OffsetMapping monotonic and IME-safe.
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
            val indentPrefix = if (meta.indentLevel > 0) "   ".repeat(meta.indentLevel.coerceIn(0, 3)) else ""
            val kindPrefix = when (meta.kind) {
                EditorLineKind.BULLET -> { listNum = 0; "•  " }
                EditorLineKind.NUMBERED -> { listNum++; "$listNum. " }
                EditorLineKind.CHECKBOX -> { listNum = 0; if (meta.checked) "☑  " else "☐  " }
                EditorLineKind.QUOTE -> { listNum = 0; "│  " }
                else -> { listNum = 0; "" }
            }
            prefixes.add(indentPrefix + kindPrefix)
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
