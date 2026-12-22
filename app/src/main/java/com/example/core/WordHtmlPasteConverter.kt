package com.example.core

/**
 * Pure-Kotlin converter that transforms rich HTML copied from Microsoft Word, Google Docs,
 * LibreOffice, WPS Office, or web pages into My Notes rich markup while preserving headings,
 * bold, italic, underline, strikethrough, highlight, text color, superscript/subscript, links,
 * alignment, indentation, lists, tables, horizontal rules, and explicit page breaks.
 *
 * Also automatically converts Bijoy / SutonnyMJ text segments to Unicode Bangla.
 */
object WordHtmlPasteConverter {

    private val commentRegex = Regex("<!--[\\s\\S]*?-->")
    private val stripBlockTagRegex = Regex(
        "<(script|style|xml|head|meta|link|title|o:p|v:[^>]+)[^>]*>[\\s\\S]*?</\\1>",
        RegexOption.IGNORE_CASE
    )
    private val selfClosingStripRegex = Regex(
        "<(meta|link|o:p|w:[^>]+|xml|!DOCTYPE)[^>]*/?>",
        RegexOption.IGNORE_CASE
    )
    private val wordConditionalRegex = Regex("<!\\[if[\\s\\S]*?<!\\[endif\\]>", RegexOption.IGNORE_CASE)
    private val tagRegex = Regex("<(/?)([a-zA-Z][a-zA-Z0-9:-]*)([^>]*)>")
    private val attrStyleRegex = Regex("style\\s*=\\s*\"([^\"]*)\"|style\\s*=\\s*'([^']*)'", RegexOption.IGNORE_CASE)
    private val attrHrefRegex = Regex("href\\s*=\\s*\"([^\"]*)\"|href\\s*=\\s*'([^']*)'", RegexOption.IGNORE_CASE)
    private val attrAlignRegex = Regex("align\\s*=\\s*\"([^\"]*)\"|align\\s*=\\s*'([^']*)'", RegexOption.IGNORE_CASE)
    private val cssColorRegex = Regex("(?:^|;)\\s*color\\s*:\\s*([^;]+)", RegexOption.IGNORE_CASE)
    private val cssBgColorRegex = Regex("(?:^|;)\\s*background(?:-color)?\\s*:\\s*([^;]+)", RegexOption.IGNORE_CASE)
    private val cssAlignRegex = Regex("text-align\\s*:\\s*(left|center|right|justify)", RegexOption.IGNORE_CASE)
    private val cssMarginLeftRegex = Regex("(?:margin-left|padding-left|text-indent)\\s*:\\s*([0-9.]+)(pt|px|em|in|cm)?", RegexOption.IGNORE_CASE)
    private val cssFontFamilyRegex = Regex("font-family\\s*:\\s*([^;]+)", RegexOption.IGNORE_CASE)
    private val cssPageBreakRegex = Regex("page-break-(?:before|after)\\s*:\\s*always|break-(?:before|after)\\s*:\\s*page", RegexOption.IGNORE_CASE)
    private val rgbRegex = Regex("rgba?\\(\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)", RegexOption.IGNORE_CASE)
    private val hexColorRegex = Regex("#([0-9a-fA-F]{6}|[0-9a-fA-F]{3})\\b")
    private val entityNumericRegex = Regex("&#(x?[0-9a-fA-F]+);")

    private data class FormatFrame(
        val tag: String,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false,
        val strike: Boolean = false,
        val highlight: Boolean = false,
        val sup: Boolean = false,
        val sub: Boolean = false,
        val code: Boolean = false,
        val colorHex: String? = null,
        val isSutonny: Boolean = false,
        val linkUrl: String? = null,
        val linkText: StringBuilder? = null
    )

    data class ConvertResult(
        val markup: String,
        val convertedBijoy: Boolean
    )

    fun isLikelyRichHtml(html: String?): Boolean {
        if (html.isNullOrBlank()) return false
        return html.contains("<b", ignoreCase = true) ||
            html.contains("<strong", ignoreCase = true) ||
            html.contains("<i", ignoreCase = true) ||
            html.contains("<em", ignoreCase = true) ||
            html.contains("<u", ignoreCase = true) ||
            html.contains("<h1", ignoreCase = true) ||
            html.contains("<h2", ignoreCase = true) ||
            html.contains("<h3", ignoreCase = true) ||
            html.contains("<table", ignoreCase = true) ||
            html.contains("<ul", ignoreCase = true) ||
            html.contains("<ol", ignoreCase = true) ||
            html.contains("<li", ignoreCase = true) ||
            html.contains("<blockquote", ignoreCase = true) ||
            html.contains("style=", ignoreCase = true) ||
            html.contains("page-break", ignoreCase = true) ||
            html.contains("<a ", ignoreCase = true) ||
            html.contains("<sup", ignoreCase = true) ||
            html.contains("<sub", ignoreCase = true) ||
            html.contains("<mark", ignoreCase = true) ||
            html.contains("<del", ignoreCase = true) ||
            html.contains("<strike", ignoreCase = true) ||
            html.contains("<hr", ignoreCase = true) ||
            html.contains("SutonnyMJ", ignoreCase = true) ||
            html.contains("mso-", ignoreCase = true)
    }

    fun convertHtmlToMarkup(rawHtml: String): ConvertResult {
        var html = rawHtml
            .replace(wordConditionalRegex, "")
            .replace(commentRegex, "")
            .replace(stripBlockTagRegex, "")
            .replace(selfClosingStripRegex, "")

        // Extract body if full HTML document was pasted (MS Word desktop often sends full <html>)
        val bodyMatch = Regex("<body[^>]*>([\\s\\S]*?)</body>", RegexOption.IGNORE_CASE).find(html)
        if (bodyMatch != null) {
            html = bodyMatch.groupValues[1]
        }

        val lines = mutableListOf<String>()
        val curLine = StringBuilder()
        val stack = ArrayDeque<FormatFrame>()
        var blockPrefix = ""
        var listModeStack = ArrayDeque<String>() // "UL" or "OL"
        var orderedCounters = ArrayDeque<Int>()
        var curAlign = "LEFT"
        var curIndent = 0
        var anyBijoyConverted = false

        var inTable = false
        val tableRows = mutableListOf<MutableList<String>>()
        var curRow: MutableList<String>? = null
        var curCell: StringBuilder? = null

        fun currentFlags(): FormatFrame {
            var b = false; var it = false; var u = false; var s = false
            var hi = false; var sup = false; var sub = false; var code = false
            var sut = false
            var col: String? = null
            for (f in stack) {
                if (f.bold) b = true
                if (f.italic) it = true
                if (f.underline) u = true
                if (f.strike) s = true
                if (f.highlight) hi = true
                if (f.sup) sup = true
                if (f.sub) sub = true
                if (f.code) code = true
                if (f.isSutonny) sut = true
                if (f.colorHex != null) col = f.colorHex
            }
            return FormatFrame("merged", b, it, u, s, hi, sup, sub, code, col, sut)
        }

        fun formatTextRun(rawText: String): String {
            if (rawText.isEmpty()) return ""
            var text = decodeEntities(rawText).replace('\u00a0', ' ').replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ')
            if (text.isBlank()) return if (text.contains(' ')) " " else ""

            val flags = currentFlags()
            if (flags.isSutonny) {
                val conv = BijoyToUnicodeConverter.convert(text)
                if (conv != text) {
                    text = conv
                    anyBijoyConverted = true
                }
            } else {
                val (conv, did) = BijoyToUnicodeConverter.autoConvertIfBijoy(text)
                if (did) {
                    text = conv
                    anyBijoyConverted = true
                }
            }

            // Keep outer whitespace outside inline formatting markers
            val lead = text.takeWhile { it == ' ' }
            val trail = text.takeLastWhile { it == ' ' }
            val core = text.trim()
            if (core.isEmpty()) return text

            var out = core
            if (flags.code) out = "`$out`"
            if (flags.sup) out = "{{sup}}$out{{/sup}}"
            if (flags.sub) out = "{{sub}}$out{{/sub}}"
            if (flags.highlight) out = "==$out=="
            if (flags.strike) out = "~~$out~~"
            if (flags.underline) out = "__${out}__"
            if (flags.italic) out = "_${out}_"
            if (flags.bold) out = "**$out**"
            if (flags.colorHex != null && !isNeutralColor(flags.colorHex)) {
                out = "{{color:${flags.colorHex}}}$out{{/color}}"
            }
            return lead + out + trail
        }

        fun appendToTarget(formatted: String) {
            if (formatted.isEmpty()) return
            val linkFrame = stack.lastOrNull { it.linkUrl != null && it.linkText != null }
            if (linkFrame != null) {
                linkFrame.linkText!!.append(formatted)
                return
            }
            if (inTable && curCell != null) {
                curCell!!.append(formatted)
            } else {
                curLine.append(formatted)
            }
        }

        fun flushLine(forceKeepEmpty: Boolean = false) {
            val raw = curLine.toString().replace(Regex(" {2,}"), " ").trimEnd()
            curLine.setLength(0)
            val prefixMeta = buildString {
                if (curAlign != "LEFT") append("{align:$curAlign} ")
                if (curIndent > 0) append("{indent:${curIndent.coerceIn(0, 3)}} ")
            }
            if (raw.isNotEmpty() || blockPrefix.isNotEmpty() || forceKeepEmpty) {
                val combined = if (blockPrefix.isNotEmpty()) "$prefixMeta$blockPrefix${raw.trimStart()}"
                else if (raw.isNotEmpty()) "$prefixMeta$raw"
                else ""
                lines.add(combined)
            }
            blockPrefix = ""
            curAlign = "LEFT"
            curIndent = 0
        }

        fun flushTable() {
            if (tableRows.isNotEmpty()) {
                val cols = tableRows.maxOf { it.size }.coerceAtLeast(1)
                tableRows.forEach { r ->
                    val padded = (0 until cols).map { idx -> r.getOrNull(idx)?.trim().orEmpty() }
                    lines.add("| ${padded.joinToString(" | ")} |")
                }
                tableRows.clear()
            }
            inTable = false
            curRow = null
            curCell = null
        }

        var pos = 0
        while (pos < html.length) {
            val match = tagRegex.find(html, pos)
            if (match == null) {
                appendToTarget(formatTextRun(html.substring(pos)))
                break
            }
            if (match.range.first > pos) {
                appendToTarget(formatTextRun(html.substring(pos, match.range.first)))
            }
            val isClose = match.groupValues[1] == "/"
            val tag = match.groupValues[2].lowercase()
            val attrs = match.groupValues[3]
            val styleStr = attrStyleRegex.find(attrs)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }.orEmpty()
            val isPageBreak = cssPageBreakRegex.containsMatchIn(styleStr)

            if (!isClose) {
                if (isPageBreak && !inTable && tag != "br") {
                    flushLine()
                    if (lines.lastOrNull() != "===PAGEBREAK===") {
                        lines.add("===PAGEBREAK===")
                    }
                }
                when (tag) {
                    "br" -> {
                        if (isPageBreak) {
                            flushLine()
                            if (lines.lastOrNull() != "===PAGEBREAK===") {
                                lines.add("===PAGEBREAK===")
                            }
                        } else if (inTable && curCell != null) {
                            curCell!!.append(" ")
                        } else {
                            flushLine(forceKeepEmpty = false)
                        }
                    }
                    "hr" -> {
                        if (!inTable) {
                            flushLine()
                            lines.add("---")
                        }
                    }
                    "table" -> {
                        flushLine()
                        inTable = true
                        tableRows.clear()
                    }
                    "tr" -> {
                        if (inTable) curRow = mutableListOf()
                    }
                    "th", "td" -> {
                        if (inTable) {
                            curCell = StringBuilder()
                        }
                    }
                    "ul" -> {
                        if (!inTable) {
                            flushLine()
                            listModeStack.addLast("UL")
                        }
                    }
                    "ol" -> {
                        if (!inTable) {
                            flushLine()
                            listModeStack.addLast("OL")
                            orderedCounters.addLast(0)
                        }
                    }
                    "li" -> {
                        if (!inTable) {
                            flushLine()
                            val mode = listModeStack.lastOrNull() ?: "UL"
                            curIndent = (listModeStack.size - 1).coerceIn(0, 3)
                            blockPrefix = if (mode == "OL") {
                                val nextNum = (orderedCounters.removeLastOrNull() ?: 0) + 1
                                orderedCounters.addLast(nextNum)
                                "$nextNum. "
                            } else {
                                "- "
                            }
                        }
                    }
                    "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "p", "div" -> {
                        if (!inTable) {
                            flushLine()
                            readAlign(attrs, styleStr)?.let { curAlign = it }
                            curIndent = readIndentLevel(styleStr)
                            when (tag) {
                                "h1" -> blockPrefix = "# "
                                "h2" -> blockPrefix = "## "
                                "h3", "h4", "h5", "h6" -> blockPrefix = "### "
                                "blockquote" -> blockPrefix = "> "
                            }
                        }
                    }
                }

                // Inline formatting frame (works on b/strong/i/em/u/s/span/font/p/a/etc.)
                if (tag in setOf("b", "strong", "i", "em", "u", "s", "strike", "del", "sup", "sub", "mark", "code", "span", "font", "a", "p", "div", "h1", "h2", "h3", "h4", "li", "td", "th")) {
                    val lowerStyle = styleStr.lowercase()
                    val bold = tag == "b" || tag == "strong" || tag == "th" || lowerStyle.contains("font-weight:bold") ||
                        lowerStyle.contains("font-weight: bold") || Regex("font-weight\\s*:\\s*([6-9]00)").containsMatchIn(lowerStyle)
                    val italic = tag == "i" || tag == "em" || lowerStyle.contains("font-style:italic") || lowerStyle.contains("font-style: italic")
                    val underline = tag == "u" || lowerStyle.contains("text-decoration:underline") || lowerStyle.contains("text-decoration: underline") ||
                        Regex("text-decoration(?:-line)?\\s*:[^;]*underline").containsMatchIn(lowerStyle)
                    val strike = tag == "s" || tag == "strike" || tag == "del" ||
                        Regex("text-decoration(?:-line)?\\s*:[^;]*line-through").containsMatchIn(lowerStyle)
                    val highlight = tag == "mark" || isHighlightBg(styleStr)
                    val sup = tag == "sup" || lowerStyle.contains("vertical-align:super") || lowerStyle.contains("vertical-align: super")
                    val sub = tag == "sub" || lowerStyle.contains("vertical-align:sub") || lowerStyle.contains("vertical-align: sub")
                    val code = tag == "code"
                    val isSutonny = cssFontFamilyRegex.find(styleStr)?.groupValues?.get(1)?.contains("sutonny", ignoreCase = true) == true ||
                        attrs.contains("SutonnyMJ", ignoreCase = true)
                    val colorHex = extractColorHex(attrs, styleStr)
                    val href = if (tag == "a") {
                        attrHrefRegex.find(attrs)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
                            ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                    } else null

                    stack.addLast(
                        FormatFrame(
                            tag = tag,
                            bold = bold,
                            italic = italic,
                            underline = underline && tag != "a",
                            strike = strike,
                            highlight = highlight,
                            sup = sup,
                            sub = sub,
                            code = code,
                            colorHex = colorHex,
                            isSutonny = isSutonny,
                            linkUrl = href,
                            linkText = if (href != null) StringBuilder() else null
                        )
                    )
                }
            } else {
                // Closing tag
                val popIdx = stack.indexOfLast { it.tag == tag }
                if (popIdx >= 0) {
                    val frame = stack.removeAt(popIdx)
                    if (frame.linkUrl != null && frame.linkText != null) {
                        val label = frame.linkText.toString().trim().ifEmpty { frame.linkUrl }
                        appendToTarget("[$label](${frame.linkUrl})")
                    }
                }
                when (tag) {
                    "th", "td" -> {
                        if (inTable) {
                            curRow?.add(curCell?.toString()?.trim().orEmpty().replace("|", "/"))
                            curCell = null
                        }
                    }
                    "tr" -> {
                        if (inTable) {
                            curRow?.let { if (it.isNotEmpty()) tableRows.add(it) }
                            curRow = null
                        }
                    }
                    "table" -> flushTable()
                    "ul" -> {
                        if (listModeStack.lastOrNull() == "UL") listModeStack.removeLast()
                        flushLine()
                    }
                    "ol" -> {
                        if (listModeStack.lastOrNull() == "OL") {
                            listModeStack.removeLast()
                            orderedCounters.removeLastOrNull()
                        }
                        flushLine()
                    }
                    "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "p", "div", "li" -> {
                        if (!inTable) flushLine()
                    }
                }
                if (isPageBreak && !inTable) {
                    flushLine()
                    if (lines.lastOrNull() != "===PAGEBREAK===") {
                        lines.add("===PAGEBREAK===")
                    }
                }
            }
            pos = match.range.last + 1
        }
        flushLine()
        flushTable()

        val cleaned = lines
            .dropWhile { it.isBlank() }
            .dropLastWhile { it.isBlank() }
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
        return ConvertResult(cleaned, anyBijoyConverted)
    }

    private fun readAlign(attrs: String, style: String): String? {
        cssAlignRegex.find(style)?.let { return it.groupValues[1].uppercase() }
        attrAlignRegex.find(attrs)?.let { m ->
            val v = m.groupValues[1].ifEmpty { m.groupValues[2] }.uppercase()
            if (v in setOf("LEFT", "CENTER", "RIGHT", "JUSTIFY")) return v
        }
        return null
    }

    private fun readIndentLevel(style: String): Int {
        val m = cssMarginLeftRegex.find(style) ?: return 0
        val value = m.groupValues[1].toFloatOrNull() ?: return 0
        val unit = m.groupValues[2].lowercase()
        val pt = when (unit) {
            "in" -> value * 72f
            "cm" -> value * 28.35f
            "em" -> value * 12f
            "px" -> value * 0.75f
            else -> value
        }
        return when {
            pt >= 72f -> 3
            pt >= 48f -> 2
            pt >= 20f -> 1
            else -> 0
        }
    }

    private fun extractColorHex(attrs: String, style: String): String? {
        val raw = cssColorRegex.find(style)?.groupValues?.get(1)?.trim()
            ?: Regex("color\\s*=\\s*\"([^\"]+)\"|color\\s*=\\s*'([^']+)'", RegexOption.IGNORE_CASE)
                .find(attrs)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
            ?: return null
        return parseColorToHex(raw)
    }

    private fun isHighlightBg(style: String): Boolean {
        val raw = cssBgColorRegex.find(style)?.groupValues?.get(1)?.trim()?.lowercase() ?: return false
        if (raw == "transparent" || raw == "none" || raw == "white" || raw == "#fff" || raw == "#ffffff" || raw == "rgba(0, 0, 0, 0)") {
            return false
        }
        return parseColorToHex(raw) != null || raw in setOf("yellow", "lime", "cyan", "aqua", "magenta", "pink")
    }

    private fun parseColorToHex(raw: String): String? {
        val s = raw.trim().lowercase()
        hexColorRegex.find(s)?.let { m ->
            val h = m.groupValues[1]
            return if (h.length == 3) {
                "#${h[0]}${h[0]}${h[1]}${h[1]}${h[2]}${h[2]}".uppercase()
            } else {
                "#${h.uppercase()}"
            }
        }
        rgbRegex.find(s)?.let { m ->
            val r = m.groupValues[1].toIntOrNull()?.coerceIn(0, 255) ?: return null
            val g = m.groupValues[2].toIntOrNull()?.coerceIn(0, 255) ?: return null
            val b = m.groupValues[3].toIntOrNull()?.coerceIn(0, 255) ?: return null
            return "#%02X%02X%02X".format(r, g, b)
        }
        return when (s) {
            "red" -> "#DC2626"
            "blue" -> "#2563EB"
            "green" -> "#059669"
            "purple" -> "#7C3AED"
            "orange" -> "#EA580C"
            "gray", "grey" -> "#6B7280"
            "navy" -> "#1E3A8A"
            "teal" -> "#0D9488"
            "maroon" -> "#881337"
            "brown" -> "#92400E"
            else -> null
        }
    }

    private fun isNeutralColor(hex: String): Boolean =
        hex.uppercase() in setOf("#000000", "#FFFFFF", "#0F172A", "#111827", "#1F2937", "#EDF2F7")

    private fun decodeEntities(input: String): String {
        var out = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&rsquo;", "’")
            .replace("&lsquo;", "‘")
            .replace("&rdquo;", "”")
            .replace("&ldquo;", "“")
            .replace("&bull;", "•")
        out = entityNumericRegex.replace(out) { m ->
            val raw = m.groupValues[1]
            val code = if (raw.startsWith("x", true)) raw.substring(1).toIntOrNull(16) else raw.toIntOrNull()
            if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else m.value
        }
        return out
    }
}
