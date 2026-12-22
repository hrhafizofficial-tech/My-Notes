package com.example.data.files

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.SubscriptSpan
import android.text.style.SuperscriptSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import androidx.core.content.res.ResourcesCompat
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BanglaPdfExporter(private val context: Context) {

    private val pageWidth = 595 // A4 width in pt
    private val pageHeight = 842 // A4 height in pt
    private val marginX = 42f
    private val marginTop = 48f
    private val marginBottom = 46f
    private val contentWidth = pageWidth - marginX * 2f

    private val alignPrefixRegex = Regex("^\\{align:(LEFT|CENTER|RIGHT|JUSTIFY)\\}\\s*", RegexOption.IGNORE_CASE)
    private val indentPrefixRegex = Regex("^\\{indent:([0-3])\\}\\s*", RegexOption.IGNORE_CASE)
    private val colorOpenRegex = Regex("^\\{\\{color:#([0-9A-Fa-f]{6})(?:[0-9A-Fa-f]{2})?\\}\\}")
    private val linkRegex = Regex("^\\[([^\\]]+)\\]\\((https?://[^)]+)\\)")
    private val audioLinkRegex = Regex("^\\[([^\\]]+)\\]\\(audio://([^)]+)\\)")

    suspend fun exportToPdf(
        title: String,
        body: String,
        outFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val baseTypeface = runCatching {
                ResourcesCompat.getFont(context, R.font.noto_sans_bengali)
            }.getOrNull() ?: Typeface.DEFAULT

            val pdf = PdfDocument()
            var pageNumber = 1
            var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            var canvas = page.canvas
            var y = marginTop

            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(203, 213, 225)
                strokeWidth = 0.9f
            }
            val quoteBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(245, 243, 255)
            }
            val quoteBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(91, 78, 210)
            }
            val tableBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(148, 163, 184)
                style = Paint.Style.STROKE
                strokeWidth = 0.8f
            }
            val tableHeaderBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(238, 242, 255)
                style = Paint.Style.FILL
            }
            val footerPaint = makeTextPaint(baseTypeface, 8.5f, Color.rgb(100, 116, 139))

            fun drawFooter(c: Canvas, num: Int) {
                val dateStr = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date())
                c.drawLine(marginX, pageHeight - 32f, pageWidth - marginX, pageHeight - 32f, linePaint)
                c.drawText("My Notes  •  $dateStr", marginX, pageHeight - 19f, footerPaint)
                val pageLabel = "$num"
                val w = footerPaint.measureText(pageLabel)
                c.drawText(pageLabel, pageWidth - marginX - w, pageHeight - 19f, footerPaint)
            }

            fun newPage() {
                drawFooter(canvas, pageNumber)
                pdf.finishPage(page)
                pageNumber++
                page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                canvas = page.canvas
                y = marginTop
            }

            fun ensureSpace(needed: Float) {
                if (y + needed > pageHeight - marginBottom) {
                    newPage()
                }
            }

            fun buildLayout(
                text: CharSequence,
                paint: TextPaint,
                widthPx: Int,
                align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL,
                justify: Boolean = false,
                lineSpacingAdd: Float = 2f
            ): StaticLayout {
                val safeWidth = widthPx.coerceAtLeast(48)
                val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, safeWidth)
                    .setAlignment(align)
                    .setLineSpacing(lineSpacingAdd, 1.08f)
                    .setIncludePad(true)
                if (justify && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    builder.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
                }
                return builder.build()
            }

            fun drawStaticLayout(
                text: CharSequence,
                paint: TextPaint,
                xOffset: Float,
                extraBottomGap: Float,
                alignStr: String = "LEFT",
                isQuote: Boolean = false
            ) {
                val align = when (alignStr.uppercase()) {
                    "CENTER" -> Layout.Alignment.ALIGN_CENTER
                    "RIGHT" -> Layout.Alignment.ALIGN_OPPOSITE
                    else -> Layout.Alignment.ALIGN_NORMAL
                }
                val justify = alignStr.equals("JUSTIFY", ignoreCase = true)
                val availableW = (contentWidth - xOffset - if (isQuote) 16f else 0f).toInt().coerceAtLeast(80)
                val layout = buildLayout(text, paint, availableW, align, justify)
                val blockHeight = layout.height.toFloat() + if (isQuote) 10f else 0f

                // If the whole block fits on a fresh page, move cleanly; otherwise draw line-by-line
                if (y + blockHeight > pageHeight - marginBottom && blockHeight < (pageHeight - marginTop - marginBottom)) {
                    newPage()
                }

                if (blockHeight <= pageHeight - marginTop - marginBottom) {
                    if (isQuote) {
                        val rect = RectF(
                            marginX + xOffset,
                            y,
                            pageWidth - marginX,
                            y + layout.height + 10f
                        )
                        canvas.drawRoundRect(rect, 5f, 5f, quoteBgPaint)
                        canvas.drawRoundRect(
                            RectF(rect.left, rect.top, rect.left + 3.5f, rect.bottom),
                            2f,
                            2f,
                            quoteBarPaint
                        )
                    }
                    canvas.save()
                    canvas.translate(marginX + xOffset + if (isQuote) 10f else 0f, y + if (isQuote) 5f else 0f)
                    layout.draw(canvas)
                    canvas.restore()
                    y += blockHeight + extraBottomGap
                } else {
                    // Long multi-page paragraph: slice across pages by line
                    var startLine = 0
                    while (startLine < layout.lineCount) {
                        val lineH = (layout.getLineBottom(startLine) - layout.getLineTop(startLine)).toFloat()
                        ensureSpace(lineH + 6f)
                        val maxBottom = (pageHeight - marginBottom - y)
                        var endLine = startLine + 1
                        while (endLine < layout.lineCount) {
                            val h = (layout.getLineBottom(endLine) - layout.getLineTop(startLine)).toFloat()
                            if (h > maxBottom) break
                            endLine++
                        }
                        val subStart = layout.getLineStart(startLine)
                        val subEnd = layout.getLineEnd(endLine - 1)
                        val slice = text.subSequence(subStart, subEnd)
                        val sliceLayout = buildLayout(slice, paint, availableW, align, justify)
                        canvas.save()
                        canvas.translate(marginX + xOffset + if (isQuote) 10f else 0f, y)
                        sliceLayout.draw(canvas)
                        canvas.restore()
                        y += sliceLayout.height.toFloat()
                        startLine = endLine
                        if (startLine < layout.lineCount) newPage()
                    }
                    y += extraBottomGap
                }
            }

            fun drawTable(rows: List<List<String>>, indentPx: Float) {
                if (rows.isEmpty()) return
                val colCount = rows.maxOf { it.size }.coerceAtLeast(1)
                val tblWidth = (contentWidth - indentPx).coerceAtLeast(120f)
                val colWidth = tblWidth / colCount
                val padX = 6f
                val padY = 5f
                val headerPaint = makeTextPaint(baseTypeface, 9.8f, Color.rgb(30, 27, 75), bold = true)
                val cellPaint = makeTextPaint(baseTypeface, 9.5f, Color.rgb(31, 41, 55))

                rows.forEachIndexed { rowIndex, row ->
                    val isHeader = rowIndex == 0
                    val p = if (isHeader) headerPaint else cellPaint
                    val cellLayouts = (0 until colCount).map { cIdx ->
                        val rawCell = row.getOrNull(cIdx).orEmpty()
                        val spanned = parseInlineToSpannable(rawCell, forceBold = isHeader)
                        buildLayout(spanned, p, (colWidth - padX * 2).toInt().coerceAtLeast(32), lineSpacingAdd = 1f)
                    }
                    val rowHeight = (cellLayouts.maxOfOrNull { it.height } ?: 14).toFloat() + padY * 2
                    ensureSpace(rowHeight + 2f)

                    val startX = marginX + indentPx
                    if (isHeader) {
                        canvas.drawRect(startX, y, startX + tblWidth, y + rowHeight, tableHeaderBgPaint)
                    }
                    for (cIdx in 0 until colCount) {
                        val cx = startX + cIdx * colWidth
                        canvas.drawRect(cx, y, cx + colWidth, y + rowHeight, tableBorderPaint)
                        canvas.save()
                        canvas.translate(cx + padX, y + padY)
                        cellLayouts[cIdx].draw(canvas)
                        canvas.restore()
                    }
                    y += rowHeight
                }
                y += 10f
            }

            fun drawImageBlock(caption: String, path: String, indentPx: Float) {
                val imgFile = File(path)
                if (!imgFile.exists() || !imgFile.isFile) {
                    val fallbackPaint = makeTextPaint(baseTypeface, 9.5f, Color.rgb(100, 116, 139), italic = true)
                    drawStaticLayout("🖼 ${caption.ifBlank { imgFile.name }}", fallbackPaint, indentPx, 8f)
                    return
                }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(imgFile.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return

                val maxImgW = (contentWidth - indentPx).coerceAtLeast(100f)
                val maxImgH = 260f
                val scale = minOf(maxImgW / bounds.outWidth.toFloat(), maxImgH / bounds.outHeight.toFloat(), 1.5f)
                val targetW = (bounds.outWidth * scale).coerceAtLeast(60f)
                val targetH = (bounds.outHeight * scale).coerceAtLeast(40f)

                var sample = 1
                while (bounds.outWidth / (sample * 2) >= targetW.toInt().coerceAtLeast(1) * 2) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bmp = BitmapFactory.decodeFile(imgFile.absolutePath, opts) ?: return
                try {
                    val captionExtra = if (caption.isNotBlank()) 18f else 0f
                    ensureSpace(targetH + captionExtra + 10f)
                    val dest = RectF(marginX + indentPx, y, marginX + indentPx + targetW, y + targetH)
                    canvas.drawBitmap(bmp, null, dest, null)
                    canvas.drawRect(dest, tableBorderPaint)
                    y += targetH + 4f
                    if (caption.isNotBlank()) {
                        val capPaint = makeTextPaint(baseTypeface, 9f, Color.rgb(71, 85, 105), italic = true)
                        drawStaticLayout(caption, capPaint, indentPx, 8f, "CENTER")
                    } else {
                        y += 8f
                    }
                } finally {
                    bmp.recycle()
                }
            }

            // Title header
            val titlePaint = makeTextPaint(baseTypeface, 19f, Color.rgb(30, 27, 75), bold = true)
            drawStaticLayout(title.ifBlank { "My Note" }.take(180), titlePaint, 0f, 8f)
            val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(91, 78, 210)
                strokeWidth = 1.8f
            }
            canvas.drawLine(marginX, y, pageWidth - marginX, y, accentPaint)
            y += 14f

            // Paints
            val h1Paint = makeTextPaint(baseTypeface, 16f, Color.rgb(17, 24, 39), bold = true)
            val h2Paint = makeTextPaint(baseTypeface, 13.5f, Color.rgb(31, 41, 55), bold = true)
            val h3Paint = makeTextPaint(baseTypeface, 11.8f, Color.rgb(79, 70, 229), bold = true)
            val bodyPaint = makeTextPaint(baseTypeface, 10.8f, Color.rgb(31, 41, 55))
            val quotePaint = makeTextPaint(baseTypeface, 10.5f, Color.rgb(55, 65, 81), italic = true)

            val lines = body.split("\n")
            var i = 0
            var numCounter = 0

            while (i < lines.size) {
                var raw = lines[i]
                var align = "LEFT"
                var indentLevel = 0
                alignPrefixRegex.find(raw)?.let { m ->
                    align = m.groupValues[1].uppercase()
                    raw = raw.removeRange(m.range)
                }
                indentPrefixRegex.find(raw)?.let { m ->
                    indentLevel = m.groupValues[1].toIntOrNull()?.coerceIn(0, 3) ?: 0
                    raw = raw.removeRange(m.range)
                }
                val indentPx = indentLevel * 18f
                val trimmedStart = raw.trimStart()
                val trimmed = raw.trim()

                when {
                    trimmed.isEmpty() -> {
                        numCounter = 0
                        y += 6f
                    }
                    trimmed == "===PAGEBREAK===" || trimmed.equals("[PAGEBREAK]", ignoreCase = true) -> {
                        numCounter = 0
                        newPage()
                    }
                    trimmed == "---" || trimmed == "***" -> {
                        numCounter = 0
                        ensureSpace(16f)
                        y += 6f
                        canvas.drawLine(marginX + indentPx, y, pageWidth - marginX, y, linePaint)
                        y += 10f
                    }
                    trimmed.startsWith("|") && trimmed.endsWith("|") -> {
                        numCounter = 0
                        val tableRows = mutableListOf<List<String>>()
                        while (i < lines.size && lines[i].trim().startsWith("|") && lines[i].trim().endsWith("|")) {
                            val rowText = lines[i].trim().trim('|')
                            if (rowText.replace("-", "").replace("|", "").replace(":", "").isNotBlank()) {
                                tableRows.add(rowText.split("|").map { it.trim() })
                            }
                            i++
                        }
                        drawTable(tableRows, indentPx)
                        continue
                    }
                    trimmed.startsWith("![") && trimmed.contains("](") && trimmed.endsWith(")") -> {
                        numCounter = 0
                        val caption = trimmed.substringAfter("![").substringBefore("](")
                        val path = trimmed.substringAfter("](").removeSuffix(")")
                        drawImageBlock(caption, path, indentPx)
                    }
                    trimmedStart.startsWith("### ") -> {
                        numCounter = 0
                        y += 4f
                        drawStaticLayout(parseInlineToSpannable(trimmedStart.removePrefix("### "), forceBold = true), h3Paint, indentPx, 6f, align)
                    }
                    trimmedStart.startsWith("## ") -> {
                        numCounter = 0
                        y += 5f
                        drawStaticLayout(parseInlineToSpannable(trimmedStart.removePrefix("## "), forceBold = true), h2Paint, indentPx, 7f, align)
                    }
                    trimmedStart.startsWith("# ") -> {
                        numCounter = 0
                        y += 6f
                        drawStaticLayout(parseInlineToSpannable(trimmedStart.removePrefix("# "), forceBold = true), h1Paint, indentPx, 8f, align)
                    }
                    trimmedStart.startsWith("> ") -> {
                        numCounter = 0
                        drawStaticLayout(parseInlineToSpannable(trimmedStart.removePrefix("> ")), quotePaint, indentPx, 8f, align, isQuote = true)
                    }
                    trimmedStart.startsWith("- [x] ", ignoreCase = true) -> {
                        numCounter = 0
                        val ssb = SpannableStringBuilder("☑  ").append(parseInlineToSpannable(trimmedStart.substring(6)))
                        drawStaticLayout(ssb, bodyPaint, indentPx + 6f, 5f, align)
                    }
                    trimmedStart.startsWith("- [ ] ") -> {
                        numCounter = 0
                        val ssb = SpannableStringBuilder("☐  ").append(parseInlineToSpannable(trimmedStart.substring(6)))
                        drawStaticLayout(ssb, bodyPaint, indentPx + 6f, 5f, align)
                    }
                    trimmedStart.startsWith("- ") -> {
                        numCounter = 0
                        val ssb = SpannableStringBuilder("•  ").append(parseInlineToSpannable(trimmedStart.removePrefix("- ")))
                        drawStaticLayout(ssb, bodyPaint, indentPx + 8f, 5f, align)
                    }
                    trimmedStart.matches(Regex("^\\d+\\.\\s.*")) -> {
                        numCounter++
                        val item = trimmedStart.replaceFirst(Regex("^\\d+\\.\\s+"), "")
                        val ssb = SpannableStringBuilder("$numCounter.  ").append(parseInlineToSpannable(item))
                        drawStaticLayout(ssb, bodyPaint, indentPx + 8f, 5f, align)
                    }
                    else -> {
                        numCounter = 0
                        drawStaticLayout(parseInlineToSpannable(raw), bodyPaint, indentPx, 5.5f, align)
                    }
                }
                i++
            }

            drawFooter(canvas, pageNumber)
            pdf.finishPage(page)

            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { pdf.writeTo(it) }
            pdf.close()
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun makeTextPaint(
        base: Typeface,
        sizePt: Float,
        colorInt: Int,
        bold: Boolean = false,
        italic: Boolean = false
    ): TextPaint {
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(base, style)
            textSize = sizePt
            color = colorInt
        }
    }

    internal fun parseInlineToSpannable(
        input: String,
        forceBold: Boolean = false
    ): SpannableStringBuilder {
        val ssb = SpannableStringBuilder()
        var idx = 0
        var boldStart = -1
        var italicStart = -1
        var underStart = -1
        var strikeStart = -1
        var hiStart = -1
        var codeStart = -1
        var supStart = -1
        var subStart = -1
        var colorStart = -1
        var activeColor: Int? = null

        fun applySpan(start: Int, span: Any) {
            if (start in 0 until ssb.length) {
                ssb.setSpan(span, start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }

        while (idx < input.length) {
            when {
                input.startsWith("**", idx) -> {
                    if (boldStart < 0) boldStart = ssb.length
                    else { applySpan(boldStart, StyleSpan(Typeface.BOLD)); boldStart = -1 }
                    idx += 2
                }
                input.startsWith("__", idx) -> {
                    if (underStart < 0) underStart = ssb.length
                    else { applySpan(underStart, UnderlineSpan()); underStart = -1 }
                    idx += 2
                }
                input.startsWith("~~", idx) -> {
                    if (strikeStart < 0) strikeStart = ssb.length
                    else { applySpan(strikeStart, StrikethroughSpan()); strikeStart = -1 }
                    idx += 2
                }
                input.startsWith("==", idx) -> {
                    if (hiStart < 0) hiStart = ssb.length
                    else { applySpan(hiStart, BackgroundColorSpan(Color.rgb(254, 240, 138))); hiStart = -1 }
                    idx += 2
                }
                input.startsWith("`", idx) -> {
                    if (codeStart < 0) codeStart = ssb.length
                    else {
                        applySpan(codeStart, TypefaceSpan("monospace"))
                        applySpan(codeStart, BackgroundColorSpan(Color.rgb(241, 245, 249)))
                        codeStart = -1
                    }
                    idx += 1
                }
                input.startsWith("{{sup}}", idx) -> { supStart = ssb.length; idx += 7 }
                input.startsWith("{{/sup}}", idx) -> {
                    if (supStart >= 0) {
                        applySpan(supStart, SuperscriptSpan())
                        applySpan(supStart, RelativeSizeSpan(0.75f))
                        supStart = -1
                    }
                    idx += 8
                }
                input.startsWith("{{sub}}", idx) -> { subStart = ssb.length; idx += 7 }
                input.startsWith("{{/sub}}", idx) -> {
                    if (subStart >= 0) {
                        applySpan(subStart, SubscriptSpan())
                        applySpan(subStart, RelativeSizeSpan(0.75f))
                        subStart = -1
                    }
                    idx += 8
                }
                input.startsWith("{{/color}}", idx) -> {
                    if (colorStart >= 0 && activeColor != null) {
                        applySpan(colorStart, ForegroundColorSpan(activeColor))
                    }
                    colorStart = -1
                    activeColor = null
                    idx += 10
                }
                input.startsWith("{{color:#", idx) -> {
                    val m = colorOpenRegex.find(input.substring(idx))
                    if (m != null) {
                        activeColor = runCatching { Color.parseColor("#${m.groupValues[1]}") }.getOrNull()
                        colorStart = ssb.length
                        idx += m.value.length
                    } else {
                        ssb.append(input[idx]); idx++
                    }
                }
                input[idx] == '_' -> {
                    if (italicStart < 0) italicStart = ssb.length
                    else { applySpan(italicStart, StyleSpan(Typeface.ITALIC)); italicStart = -1 }
                    idx += 1
                }
                input[idx] == '[' -> {
                    val sub = input.substring(idx)
                    val audioMatch = audioLinkRegex.find(sub)
                    val webMatch = linkRegex.find(sub)
                    when {
                        audioMatch != null -> {
                            val start = ssb.length
                            ssb.append(audioMatch.groupValues[1])
                            applySpan(start, ForegroundColorSpan(Color.rgb(91, 78, 210)))
                            idx += audioMatch.value.length
                        }
                        webMatch != null -> {
                            val start = ssb.length
                            ssb.append(webMatch.groupValues[1]).append(" (").append(webMatch.groupValues[2]).append(")")
                            applySpan(start, ForegroundColorSpan(Color.rgb(37, 99, 235)))
                            applySpan(start, UnderlineSpan())
                            idx += webMatch.value.length
                        }
                        else -> {
                            ssb.append(input[idx]); idx++
                        }
                    }
                }
                else -> {
                    ssb.append(input[idx]); idx++
                }
            }
        }

        if (forceBold && ssb.isNotEmpty()) {
            ssb.setSpan(StyleSpan(Typeface.BOLD), 0, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return ssb
    }
}
