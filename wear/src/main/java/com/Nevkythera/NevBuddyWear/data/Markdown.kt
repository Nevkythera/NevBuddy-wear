package com.Nevkythera.NevBuddyWear.data

/**
 * 轻量 Markdown 解析：把助手输出文本按行解析成结构化块，交给 UI 渲染成对应控件。
 *
 * 设计原则（宽松解析）：
 * - 只有明确命中语法的行才转成特殊块；其余一律当普通段落原样输出，绝不吞字、绝不错乱。
 * - 纯 Kotlin、无 Compose 依赖，便于单元测试。
 * - 手表屏幕小，支持的语法刻意精简：标题 / 无序列表 / 有序列表 / 引用 / 代码块 /
 *   分隔线 / 表格 / 段落。行内支持 **粗体** / *斜体* / ~~删除线~~ / `代码` / [链接](url)。
 */
sealed interface MdBlock {
    /** 标题。level 1..6，text 为去掉 # 后的内容。 */
    data class Heading(val level: Int, val text: String) : MdBlock
    /** 无序列表项。depth 为缩进层级（每 2 空格或 1 个 tab 算一层）。 */
    data class Bullet(val text: String, val depth: Int) : MdBlock
    /** 有序列表项。number 为原文数字。 */
    data class Ordered(val number: String, val text: String, val depth: Int) : MdBlock
    /** 引用行。 */
    data class Quote(val text: String) : MdBlock
    /** 围栏代码块。language 可为空。 */
    data class CodeBlock(val language: String, val code: String) : MdBlock
    /** 分隔线。 */
    data object Divider : MdBlock

    /**
     * 表格：首行为表头，第二行为对齐分隔行（| --- | :---: |），其后为数据行。
     * 单元格保留行内 Markdown 片段标记，交由 UI 解析。
     */
    data class Table(
        val header: List<String>,
        val rows: List<List<String>>,
        val alignments: List<Align>,
    ) : MdBlock {
        enum class Align { LEFT, CENTER, RIGHT }
    }

    /** 普通段落（可能多行，行内保留富文本标记待 UI 解析）。 */
    data class Paragraph(val lines: List<String>) : MdBlock
}

/** 行内片段：富文本渲染用。 */
sealed interface MdSpan {
    data class Text(val text: String) : MdSpan
    data class Bold(val text: String) : MdSpan
    data class Italic(val text: String) : MdSpan
    data class Strikethrough(val text: String) : MdSpan
    data class Code(val text: String) : MdSpan
    data class Link(val text: String, val url: String) : MdSpan
}

object MarkdownParser {

    /** 把整段文本解析成块列表。 */
    fun parse(input: String): List<MdBlock> {
        if (input.isEmpty()) return emptyList()
        val lines = input.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val out = mutableListOf<MdBlock>()
        var paragraph = mutableListOf<String>()

        fun flushParagraph() {
            if (paragraph.isNotEmpty()) {
                out += MdBlock.Paragraph(paragraph.toList())
                paragraph = mutableListOf()
            }
        }

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trimEnd()

            when {
                // 围栏代码块 ```lang ... ```
                isFenceOpen(trimmed) -> {
                    flushParagraph()
                    val lang = trimmed.trimStart().removePrefix("```").trim()
                    val code = mutableListOf<String>()
                    i++
                    while (i < lines.size && !isFenceClose(lines[i].trimEnd())) {
                        code += lines[i]
                        i++
                    }
                    if (i < lines.size) i++ // 跳过闭合 ```
                    out += MdBlock.CodeBlock(lang, code.joinToString("\n"))
                    continue
                }

                // 表格：当前行含 | 且下一行是对齐分隔行。必须在 Divider/list 之前判断。
                isTableHeader(lines, i) -> {
                    flushParagraph()
                    val header = splitRow(trimmed)
                    val alignments = splitRow(lines[i + 1]).map { alignmentOf(it) }
                    i += 2 // 跳过表头 + 分隔行
                    val rows = mutableListOf<List<String>>()
                    while (i < lines.size) {
                        val row = lines[i].trimEnd()
                        if (row.isBlank() || !row.contains('|')) break
                        val cells = splitRow(row)
                        if (cells.isEmpty()) break
                        rows += cells
                        i++
                    }
                    out += MdBlock.Table(header, rows, alignments)
                    continue
                }

                // 分隔线：--- / *** / ___
                isDivider(trimmed) -> {
                    flushParagraph()
                    out += MdBlock.Divider
                }

                // 标题：# .. ######
                headingOf(trimmed) != null -> {
                    flushParagraph()
                    out += headingOf(trimmed)!!
                }

                // 引用：> text
                quoteOf(trimmed) != null -> {
                    flushParagraph()
                    out += MdBlock.Quote(quoteOf(trimmed)!!)
                }

                // 无序列表：- / * / + 开头（含任务列表 - [x] / - [ ]）
                bulletOf(line) != null -> {
                    flushParagraph()
                    out += bulletOf(line)!!
                }

                // 有序列表：1. / 2) 开头
                orderedOf(line) != null -> {
                    flushParagraph()
                    out += orderedOf(line)!!
                }

                else -> paragraph += line
            }
            i++
        }
        flushParagraph()
        return out
    }

    /**
     * 把一行（段落内）拆成行内片段：粗体、斜体、删除线、代码、链接。
     * 宽松：未闭合的标记当普通文本。优先级：代码 > 粗体 > 删除线 > 链接 > 斜体。
     */
    fun parseInline(text: String): List<MdSpan> {
        if (text.isEmpty()) return listOf(MdSpan.Text(text))
        val out = mutableListOf<MdSpan>()
        val plain = StringBuilder()
        var i = 0
        while (i < text.length) {
            when {
                // 行内代码 `code`（优先，避免内部 ** 被当粗体）
                text[i] == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i + 1) {
                        flushPlain(out, plain)
                        out += MdSpan.Code(text.substring(i + 1, end))
                        i = end + 1
                    } else {
                        plain.append('`')
                        i++
                    }
                }
                // 粗体 **text**
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end > i + 2) {
                        flushPlain(out, plain)
                        out += MdSpan.Bold(text.substring(i + 2, end))
                        i = end + 2
                    } else {
                        plain.append("**")
                        i += 2
                    }
                }
                // 删除线 ~~text~~
                text.startsWith("~~", i) -> {
                    val end = text.indexOf("~~", i + 2)
                    if (end > i + 2) {
                        flushPlain(out, plain)
                        out += MdSpan.Strikethrough(text.substring(i + 2, end))
                        i = end + 2
                    } else {
                        plain.append("~~")
                        i += 2
                    }
                }
                // 链接 [text](url)
                text[i] == '[' -> {
                    val closeLabel = text.indexOf(']', i + 1)
                    if (closeLabel > i + 1 && closeLabel + 1 < text.length && text[closeLabel + 1] == '(') {
                        val closeUrl = text.indexOf(')', closeLabel + 2)
                        if (closeUrl > closeLabel + 2) {
                            flushPlain(out, plain)
                            out += MdSpan.Link(
                                text.substring(i + 1, closeLabel),
                                text.substring(closeLabel + 2, closeUrl),
                            )
                            i = closeUrl + 1
                        } else {
                            plain.append('[')
                            i++
                        }
                    } else {
                        plain.append('[')
                        i++
                    }
                }
                // 斜体 *text* / _text_（单字符，注意粗体 ** 已在上面处理）
                text[i] == '*' || text[i] == '_' -> {
                    val marker = text[i]
                    val end = text.indexOf(marker, i + 1)
                    if (end > i + 1) {
                        flushPlain(out, plain)
                        out += MdSpan.Italic(text.substring(i + 1, end))
                        i = end + 1
                    } else {
                        plain.append(marker)
                        i++
                    }
                }
                else -> {
                    plain.append(text[i])
                    i++
                }
            }
        }
        flushPlain(out, plain)
        return out
    }

    private fun flushPlain(out: MutableList<MdSpan>, plain: StringBuilder) {
        if (plain.isNotEmpty()) {
            out += MdSpan.Text(plain.toString())
            plain.clear()
        }
    }

    private fun isFenceOpen(line: String): Boolean = line.trimStart().startsWith("```")

    private fun isFenceClose(line: String): Boolean = line.trimStart().let {
        it == "```" || it.startsWith("```") && it.removePrefix("```").isBlank()
    }

    private fun isDivider(line: String): Boolean {
        val t = line.trim().filter { it != ' ' }
        if (t.length < 3) return false
        return t.all { it == '-' } || t.all { it == '*' } || t.all { it == '_' }
    }

    // ===== 表格 =====

    /** 当前行是否为表格表头：自身含 |，且下一行是分隔行。 */
    private fun isTableHeader(lines: List<String>, index: Int): Boolean {
        if (index + 1 >= lines.size) return false
        val header = lines[index]
        if (!header.contains('|')) return false
        if (splitRow(header).size < 1) return false
        return isTableDelimiter(lines[index + 1])
    }

    /** 分隔行：| --- | :---: | ---: |，每格由 - 和 : 组成且至少含一个 -。 */
    private fun isTableDelimiter(line: String): Boolean {
        val t = line.trim()
        if (!t.contains('|')) return false
        val cells = splitRow(t)
        if (cells.isEmpty()) return false
        return cells.all { c ->
            val v = c.trim()
            v.isNotEmpty() && v.all { it == '-' || it == ':' } && v.contains('-')
        }
    }

    /** 拆分一行的单元格，去掉行首/行尾的 |，中间按 | 切分并 trim。 */
    private fun splitRow(line: String): List<String> {
        var s = line.trim()
        if (s.startsWith("|")) s = s.substring(1)
        if (s.endsWith("|")) s = s.substring(0, s.length - 1)
        return s.split('|').map { it.trim() }
    }

    private fun alignmentOf(cell: String): MdBlock.Table.Align {
        val v = cell.trim()
        val left = v.startsWith(":")
        val right = v.endsWith(":")
        return when {
            left && right -> MdBlock.Table.Align.CENTER
            right -> MdBlock.Table.Align.RIGHT
            else -> MdBlock.Table.Align.LEFT
        }
    }

    private fun headingOf(line: String): MdBlock.Heading? {
        val t = line.trimStart()
        val hashes = t.takeWhile { it == '#' }
        if (hashes.isEmpty() || hashes.length > 6) return null
        // # 后必须是空格，避免把 #hashtag 误判为标题
        if (t.length <= hashes.length || t[hashes.length] != ' ') return null
        return MdBlock.Heading(hashes.length, t.substring(hashes.length).trim())
    }

    private fun quoteOf(line: String): String? {
        val t = line.trimStart()
        if (!t.startsWith(">")) return null
        return t.removePrefix(">").trimStart()
    }

    /** 每 2 个前导空格或 1 个 tab 算一层缩进。 */
    private fun indentDepth(line: String): Int {
        var depth = 0
        var i = 0
        while (i < line.length) {
            when (line[i]) {
                ' ' -> {
                    if (i + 1 < line.length && line[i + 1] == ' ') { depth++; i += 2 } else break
                }
                '\t' -> { depth++; i++ }
                else -> break
            }
        }
        return depth
    }

    private fun bulletOf(line: String): MdBlock.Bullet? {
        val depth = indentDepth(line)
        val t = line.substring(depth * 2) // 近似：tab 已折算，超出部分由 trimStart 兜底
            .let { if (it.isEmpty()) line.trimStart() else it }
            .trimStart()
        if (t.isEmpty()) return null
        val first = t[0]
        if (first != '-' && first != '*' && first != '+') return null
        if (t.length < 2 || t[1] != ' ') return null
        // 任务列表：- [x] / - [ ] → 用 ☑ / ☐ 标记区分
        var body = t.substring(2).trim()
        if (body.startsWith("[") && body.length >= 3 && body[2] == ']') {
            val mark = body[1]
            if (mark == 'x' || mark == 'X' || mark == ' ') {
                body = (if (mark == ' ') "☐ " else "☑ ") + body.substring(3).trim()
            }
        }
        return MdBlock.Bullet(body, depth)
    }

    private fun orderedOf(line: String): MdBlock.Ordered? {
        val depth = indentDepth(line)
        val t = line.trimStart()
        val digits = t.takeWhile { it.isDigit() }
        if (digits.isEmpty() || digits.length > 3) return null
        val rest = t.substring(digits.length)
        if (rest.length < 2 || (rest[0] != '.' && rest[0] != ')') || rest[1] != ' ') return null
        return MdBlock.Ordered(digits, rest.substring(2).trim(), depth)
    }
}
