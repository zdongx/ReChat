package com.specktest.chat.ui.chat.markdown

object MarkdownParser {
    fun parse(source: String): MarkdownDocument {
        if (source.isEmpty()) return MarkdownDocument(emptyList())
        val normalized = source.replace("\r\n", "\n").replace('\r', '\n')
        val lines = normalized.split('\n')
        return MarkdownDocument(BlockParser(lines).parseBlocks())
    }
}

private class BlockParser(private val lines: List<String>) {
    private var index: Int = 0

    fun parseBlocks(): List<MarkdownBlock> {
        val blocks = mutableListOf<MarkdownBlock>()
        while (index < lines.size) {
            val line = lines[index]
            if (isBlank(line)) {
                index++
                continue
            }
            val fence = parseFenceOpener(line)
            if (fence != null) {
                blocks.add(parseFence(fence))
                continue
            }
            if (parseQuoteLine(line) != null) {
                val quoted = mutableListOf<String>()
                while (index < lines.size) {
                    val stripped = parseQuoteLine(lines[index]) ?: break
                    quoted.add(stripped)
                    index++
                }
                val inner = BlockParser(quoted).parseBlocks()
                if (inner.isNotEmpty()) {
                    blocks.add(MarkdownBlock.BlockQuote(inner))
                }
                continue
            }
            if (isHorizontalRule(line)) {
                blocks.add(MarkdownBlock.HorizontalRule)
                index++
                continue
            }
            if (parseListItemStart(line) != null) {
                blocks.add(parseList())
                continue
            }
            val heading = parseHeading(line)
            if (heading != null) {
                blocks.add(heading)
                index++
                continue
            }
            blocks.add(parseParagraph())
        }
        return blocks
    }

    private fun parseFence(fence: Fence): MarkdownBlock.CodeBlock {
        index++
        val codeLines = mutableListOf<String>()
        while (index < lines.size) {
            val line = lines[index]
            if (isFenceClose(line, fence)) {
                index++
                break
            }
            codeLines.add(line)
            index++
        }
        return MarkdownBlock.CodeBlock(
            language = fence.language,
            code = codeLines.joinToString("\n"),
        )
    }

    private fun parseList(): MarkdownBlock.ListBlock {
        val items = mutableListOf<ListItem>()
        while (index < lines.size && !isBlank(lines[index])) {
            val start = parseListItemStart(lines[index]) ?: break
            index++
            val contentLines = mutableListOf(start.contentText)
            while (index < lines.size) {
                val next = lines[index]
                if (isBlank(next)) break
                if (parseListItemStart(next) != null) break
                if (startsBlock(next)) break
                val (nextIndent, _) = leadingIndent(next)
                if (nextIndent > start.indentColumns) {
                    contentLines.add(next.trim())
                    index++
                } else {
                    break
                }
            }
            items.add(
                ListItem(
                    level = maxOf(1, start.indentColumns / 2 + 1),
                    ordered = start.ordered,
                    number = start.number,
                    content = InlineParser(contentLines.joinToString("\n")).parse(),
                ),
            )
        }
        return MarkdownBlock.ListBlock(items)
    }

    private fun parseHeading(line: String): MarkdownBlock.Heading? {
        val (indent, start) = leadingIndent(line)
        if (indent > 3) return null
        val rest = line.substring(start)
        val match = HEADING_REGEX.matchEntire(rest) ?: return null
        val level = match.groupValues[1].length
        val raw = match.groupValues[2]
        val content = raw
            .replace(CLOSING_HASHES_REGEX, "")
            .trim()
        return MarkdownBlock.Heading(
            level = level,
            content = InlineParser(content).parse(),
        )
    }

    private fun parseParagraph(): MarkdownBlock.Paragraph {
        val paragraphLines = mutableListOf<String>()
        while (index < lines.size) {
            val line = lines[index]
            if (isBlank(line)) break
            if (paragraphLines.isNotEmpty() && startsBlock(line)) break
            paragraphLines.add(line)
            index++
        }
        val inlines = InlineParser(paragraphLines.joinToString("\n")).parse()
        return MarkdownBlock.Paragraph(inlines)
    }

    private fun startsBlock(line: String): Boolean =
        parseFenceOpener(line) != null ||
            parseQuoteLine(line) != null ||
            isHorizontalRule(line) ||
            parseListItemStart(line) != null ||
            parseHeading(line) != null
}

private data class Fence(
    val char: Char,
    val length: Int,
    val language: String?,
)

private data class ListItemStart(
    val indentColumns: Int,
    val ordered: Boolean,
    val number: Int?,
    val contentText: String,
)

/**
 * Returns the cut index of the last top-level block boundary that is guaranteed stable when more
 * text is appended: the start of the line after a blank line outside an unclosed code fence.
 * Returns 0 when no such boundary exists (including when the source ends inside an open fence).
 */
internal fun findStableBlockBoundary(source: String): Int {
    if (source.isEmpty()) return 0
    var openFence: Fence? = null
    var boundary = 0
    var lineStart = 0
    while (lineStart < source.length) {
        var lineEnd = lineStart
        while (lineEnd < source.length && source[lineEnd] != '\n' && source[lineEnd] != '\r') {
            lineEnd++
        }
        val line = source.substring(lineStart, lineEnd)
        val breakLength = when {
            lineEnd >= source.length -> 0
            source[lineEnd] == '\r' && lineEnd + 1 < source.length && source[lineEnd + 1] == '\n' -> 2
            else -> 1
        }
        val nextLineStart = lineEnd + breakLength
        if (openFence != null) {
            if (isFenceClose(line, openFence)) openFence = null
        } else {
            val opener = parseFenceOpener(line)
            if (opener != null) {
                openFence = opener
            } else if (isBlank(line) && breakLength > 0) {
                boundary = nextLineStart
            }
        }
        if (lineEnd >= source.length) break
        lineStart = nextLineStart
    }
    return boundary
}

private val HEADING_REGEX = Regex("^(#{1,6})(?:[ \\t]+(.*))?$")
private val CLOSING_HASHES_REGEX = Regex("[ \\t]+#+[ \\t]*$")

private fun isBlank(line: String): Boolean = line.isBlank()

private fun leadingIndent(line: String): Pair<Int, Int> {
    var columns = 0
    var position = 0
    while (position < line.length) {
        when (line[position]) {
            ' ' -> {
                columns++
                position++
            }

            '\t' -> {
                columns += 2
                position++
            }

            else -> break
        }
    }
    return columns to position
}

private fun parseFenceOpener(line: String): Fence? {
    val (indent, start) = leadingIndent(line)
    if (indent > 3) return null
    val rest = line.substring(start)
    val char = rest.firstOrNull() ?: return null
    if (char != '`' && char != '~') return null
    val runLength = rest.takeWhile { it == char }.length
    if (runLength < 3) return null
    val info = rest.substring(runLength).trim()
    if (char == '`' && info.contains('`')) return null
    val language = info.split(WHITESPACE_REGEX).firstOrNull()?.takeIf { it.isNotEmpty() }
    return Fence(char = char, length = runLength, language = language)
}

private fun isFenceClose(line: String, fence: Fence): Boolean {
    val (indent, start) = leadingIndent(line)
    if (indent > 3) return false
    val rest = line.substring(start)
    val runLength = rest.takeWhile { it == fence.char }.length
    if (runLength < fence.length) return false
    return rest.substring(runLength).trim().isEmpty()
}

private fun parseQuoteLine(line: String): String? {
    val (indent, start) = leadingIndent(line)
    if (indent > 3) return null
    val rest = line.substring(start)
    if (!rest.startsWith(">")) return null
    val after = rest.substring(1)
    return if (after.startsWith(" ") || after.startsWith("\t")) after.substring(1) else after
}

private fun isHorizontalRule(line: String): Boolean {
    val (indent, start) = leadingIndent(line)
    if (indent > 3) return false
    val rest = line.substring(start).trim()
    if (rest.length < 3) return false
    val marker = rest.first()
    if (marker != '-' && marker != '*' && marker != '_') return false
    if (rest.any { it != marker && it != ' ' && it != '\t' }) return false
    return rest.count { it == marker } >= 3
}

private fun parseListItemStart(line: String): ListItemStart? {
    val (indent, start) = leadingIndent(line)
    val rest = line.substring(start)
    if (rest.isEmpty()) return null
    val first = rest[0]
    if (first == '-' || first == '*' || first == '+') {
        if (rest.length < 2 || (rest[1] != ' ' && rest[1] != '\t')) return null
        return ListItemStart(
            indentColumns = indent,
            ordered = false,
            number = null,
            contentText = rest.substring(1).trimStart(' ', '\t'),
        )
    }
    var digitsEnd = 0
    while (digitsEnd < rest.length && digitsEnd < 9 && rest[digitsEnd].isDigit()) {
        digitsEnd++
    }
    if (digitsEnd == 0 || digitsEnd >= rest.length) return null
    val delimiter = rest[digitsEnd]
    if (delimiter != '.' && delimiter != ')') return null
    if (digitsEnd + 1 >= rest.length) return null
    val afterDelimiter = rest[digitsEnd + 1]
    if (afterDelimiter != ' ' && afterDelimiter != '\t') return null
    val number = rest.substring(0, digitsEnd).toIntOrNull() ?: return null
    return ListItemStart(
        indentColumns = indent,
        ordered = true,
        number = number,
        contentText = rest.substring(digitsEnd + 1).trimStart(' ', '\t'),
    )
}

private val WHITESPACE_REGEX = Regex("\\s+")

private class InlineParser(private val source: String) {
    fun parse(): List<MarkdownInline> = parseRange(0, source.length)

    private fun parseRange(start: Int, end: Int): List<MarkdownInline> {
        val nodes = mutableListOf<MarkdownInline>()
        val text = StringBuilder()

        fun flushText() {
            if (text.isNotEmpty()) {
                nodes.add(MarkdownInline.Text(text.toString()))
                text.clear()
            }
        }

        var index = start
        while (index < end) {
            val char = source[index]
            when {
                char == '\\' && index + 1 < end && isEscapable(source[index + 1]) -> {
                    text.append(source[index + 1])
                    index += 2
                }

                char == '\n' -> {
                    flushText()
                    nodes.add(MarkdownInline.LineBreak)
                    index++
                }

                char == '`' -> {
                    val run = countRun(index, end, '`')
                    val close = findRun(index + run, end, '`', run)
                    if (close >= 0) {
                        flushText()
                        nodes.add(MarkdownInline.InlineCode(source.substring(index + run, close)))
                        index = close + run
                    } else {
                        text.append(source, index, index + run)
                        index += run
                    }
                }

                char == '~' && index + 1 < end && source[index + 1] == '~' -> {
                    val close = findDelimiter(index + 2, end, "~~")
                    if (close >= 0 && close > index + 2) {
                        flushText()
                        nodes.add(
                            MarkdownInline.Emphasis(
                                children = parseRange(index + 2, close),
                                strikethrough = true,
                            ),
                        )
                        index = close + 2
                    } else {
                        text.append("~~")
                        index += 2
                    }
                }

                char == '!' && index + 1 < end && source[index + 1] == '[' -> {
                    val link = tryParseLink(index + 1, end)
                    if (link != null) {
                        text.append(source, index, link.nextIndex)
                        index = link.nextIndex
                    } else {
                        text.append('!')
                        index++
                    }
                }

                char == '[' -> {
                    val link = tryParseLink(index, end)
                    if (link != null) {
                        flushText()
                        nodes.add(link.node)
                        index = link.nextIndex
                    } else {
                        text.append('[')
                        index++
                    }
                }

                char == '*' || char == '_' -> {
                    val run = countRun(index, end, char)
                    val emphasis = tryParseEmphasis(index, end, char, run)
                    if (emphasis != null) {
                        flushText()
                        nodes.add(emphasis.node)
                        index = emphasis.nextIndex
                    } else {
                        text.append(source, index, index + run)
                        index += run
                    }
                }

                else -> {
                    text.append(char)
                    index++
                }
            }
        }
        flushText()
        return nodes
    }

    private fun tryParseEmphasis(
        start: Int,
        end: Int,
        marker: Char,
        runLength: Int,
    ): ParsedInline? {
        val maxDelimiter = minOf(3, runLength)
        for (delimiterLength in maxDelimiter downTo 1) {
            if (!canOpen(start, end, marker, delimiterLength)) continue
            val contentStart = start + delimiterLength
            if (contentStart >= end) continue
            val close = findClosingEmphasis(contentStart, end, marker, delimiterLength)
            if (close >= 0 && close > contentStart) {
                val bold = delimiterLength >= 2
                val italic = delimiterLength == 1 || delimiterLength == 3
                val children = parseRange(contentStart, close)
                return ParsedInline(
                    node = MarkdownInline.Emphasis(
                        children = children,
                        bold = bold,
                        italic = italic,
                    ),
                    nextIndex = close + delimiterLength,
                )
            }
        }
        return null
    }

    private fun canOpen(start: Int, end: Int, marker: Char, delimiterLength: Int): Boolean {
        val next = start + delimiterLength
        if (next >= end) return false
        val nextChar = source[next]
        if (nextChar.isWhitespace()) return false
        if (marker == '_' && start > 0 && source[start - 1].isLetterOrDigit()) return false
        return true
    }

    private fun findClosingEmphasis(
        from: Int,
        end: Int,
        marker: Char,
        delimiterLength: Int,
    ): Int {
        var index = from
        while (index < end) {
            if (source[index] == '\\') {
                index += 2
                continue
            }
            if (source[index] != marker) {
                index++
                continue
            }
            val run = countRun(index, end, marker)
            if (run >= delimiterLength) {
                val previousChar = source[index - 1]
                val afterRun = index + run
                val afterOk = marker != '_' ||
                    afterRun >= end ||
                    !source[afterRun].isLetterOrDigit()
                if (!previousChar.isWhitespace() && afterOk) {
                    return index
                }
            }
            index += run
        }
        return -1
    }

    private fun countRun(start: Int, end: Int, marker: Char): Int {
        var index = start
        while (index < end && source[index] == marker) {
            index++
        }
        return index - start
    }

    private fun findRun(from: Int, end: Int, marker: Char, length: Int): Int {
        var index = from
        while (index + length <= end) {
            if (source[index] == marker) {
                val run = countRun(index, end, marker)
                if (run == length) {
                    return index
                }
                index += run
            } else {
                index++
            }
        }
        return -1
    }

    private fun findDelimiter(from: Int, end: Int, delimiter: String): Int {
        var index = from
        while (index + delimiter.length <= end) {
            if (source.startsWith(delimiter, index)) return index
            index++
        }
        return -1
    }

    private data class ParsedInline(
        val node: MarkdownInline,
        val nextIndex: Int,
    )

    private fun tryParseLink(start: Int, end: Int): ParsedInline? {
        if (source[start] != '[') return null
        var index = start + 1
        var depth = 0
        var closeBracket = -1
        while (index < end) {
            val char = source[index]
            when {
                char == '\\' -> index += 2
                char == '[' -> {
                    depth++
                    index++
                }

                char == ']' -> {
                    if (depth == 0) {
                        closeBracket = index
                        break
                    }
                    depth--
                    index++
                }

                else -> index++
            }
        }
        if (closeBracket < 0 || closeBracket + 1 >= end || source[closeBracket + 1] != '(') {
            return null
        }
        var destinationEnd = closeBracket + 2
        while (destinationEnd < end) {
            val char = source[destinationEnd]
            if (char == ')') break
            if (char.isWhitespace()) return null
            destinationEnd++
        }
        if (destinationEnd >= end || source[destinationEnd] != ')') return null
        val destination = source.substring(closeBracket + 2, destinationEnd)
        if (destination.isEmpty()) return null
        val label = parseRange(start + 1, closeBracket)
        return ParsedInline(
            node = MarkdownInline.Link(label = label, destination = destination),
            nextIndex = destinationEnd + 1,
        )
    }

    private fun isEscapable(char: Char): Boolean =
        char in "\\`*_{}[]()#+-.!~|>"
}
