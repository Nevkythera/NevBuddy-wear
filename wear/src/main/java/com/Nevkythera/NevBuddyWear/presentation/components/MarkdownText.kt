package com.Nevkythera.NevBuddyWear.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.Nevkythera.NevBuddyWear.data.MarkdownParser
import com.Nevkythera.NevBuddyWear.data.MdBlock
import com.Nevkythera.NevBuddyWear.data.MdSpan

/**
 * 把 Markdown 文本渲染成 Wear Material 3 控件：
 * 标题 / 列表 / 引用 / 代码块 / 分隔线 / 表格 / 段落。
 * 宽松解析：无法识别的内容按普通段落原样显示。
 * 行内支持 **粗体** / *斜体* / ~~删除线~~ / `代码` / [链接](url)。
 *
 * @param compact 紧凑模式（手表屏幕小）：缩小标题字号与间距。
 */
@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    compact: Boolean = true,
) {
    val blocks = androidx.compose.runtime.remember(text) { MarkdownParser.parse(text) }
    Column(modifier = modifier) {
        blocks.forEachIndexed { index, block ->
            MarkdownBlock(block, compact = compact)
            if (index < blocks.lastIndex) Spacer(Modifier.height(if (compact) 3.dp else 6.dp))
        }
    }
}

@Composable
private fun MarkdownBlock(block: MdBlock, compact: Boolean) {
    when (block) {
        is MdBlock.Heading -> {
            val (size, weight) = when (block.level) {
                1 -> (if (compact) 17.sp else 22.sp) to FontWeight.Bold
                2 -> (if (compact) 15.sp else 19.sp) to FontWeight.Bold
                3 -> (if (compact) 14.sp else 17.sp) to FontWeight.SemiBold
                else -> (if (compact) 13.sp else 15.sp) to FontWeight.SemiBold
            }
            Text(
                inlineText(block.text),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = size, fontWeight = weight,
                    color = MaterialTheme.colorScheme.primary),
            )
        }

        is MdBlock.Bullet -> ListRow(
            marker = "•",
            depth = block.depth,
            content = inlineText(block.text),
        )

        is MdBlock.Ordered -> ListRow(
            marker = "${block.number}.",
            depth = block.depth,
            content = inlineText(block.text),
        )

        is MdBlock.Quote -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                        RoundedCornerShape(6.dp),
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    "│",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold,
                    ),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    inlineText(block.text),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }

        is MdBlock.CodeBlock -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                        RoundedCornerShape(8.dp),
                    )
                    .padding(8.dp),
            ) {
                if (block.language.isNotBlank()) {
                    Text(
                        block.language,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 10.sp,
                        ),
                    )
                    Spacer(Modifier.height(2.dp))
                }
                Text(
                    block.code,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                    ),
                )
            }
        }

        is MdBlock.Table -> MarkdownTable(block)

        MdBlock.Divider -> {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
        }

        is MdBlock.Paragraph -> {
            // 多行段落：逐行渲染，行内富文本；空行留一点间距。
            block.lines.forEach { line ->
                if (line.isBlank()) {
                    Spacer(Modifier.height(2.dp))
                } else {
                    Text(
                        inlineText(line),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

/**
 * 表格：列宽按内容自适应，带边框的真正的格子，整张表放进横向滚动容器。
 *
 * 格式对齐主流 Markdown 表格观感：
 * - **列宽自适应**：逐列扫描表头与所有数据行，取最长文本的估算宽度作为该列宽度，
 *   短列不再浪费空间、长列也不会挤成一团；不再一刀切固定列宽。
 * - **内容完整**：去掉 maxLines 截断，单元格文本可完整换行；手表屏窄，宁可横向滚动
 *   也不吞字。字号从 10.sp 提到 11.sp，正文更易读。
 * - **不裁剪滚动内容**：圆角背景只作用于外层容器，不用 clip 包住滚动网格——否则
 *   横向滑到边缘的单元格会被圆角切掉一块，造成「显示不全」。
 * - **同行等高**：每行用 IntrinsicSize.Min + fillMaxHeight，单元格背景/边框上下对齐。
 * - 表头主色强调加粗，数据行斑马纹交替，列按 :--- / :---: / ---: 对齐标记排布。
 */
@Composable
private fun MarkdownTable(block: MdBlock.Table) {
    if (block.header.isEmpty()) return
    val scroll = rememberScrollState()
    val columnCount = block.header.size
    val cellPadding = 6.dp
    val borderColor = MaterialTheme.colorScheme.outlineVariant
    // 列宽只依赖表格内容，remember 避免每次重组重算。
    val widths = remember(block) { estimateColumnWidths(block) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(8.dp))
            .padding(4.dp),
    ) {
        Row(modifier = Modifier.horizontalScroll(scroll)) {
            Column {
                TableRow(
                    cells = block.header,
                    alignments = block.alignments,
                    columnCount = columnCount,
                    widths = widths,
                    cellPadding = cellPadding,
                    borderColor = borderColor,
                    header = true,
                )
                block.rows.forEachIndexed { rowIndex, cells ->
                    TableRow(
                        cells = cells,
                        alignments = block.alignments,
                        columnCount = columnCount,
                        widths = widths,
                        cellPadding = cellPadding,
                        borderColor = borderColor,
                        header = false,
                        shaded = rowIndex % 2 == 1,
                    )
                }
            }
        }
    }
}

/**
 * 逐列估算宽度：取该列表头 + 所有数据行里「最长文本」的近似显示宽度。
 *
 * 手表上中英文混排，用一个粗略但保守的字符宽度估算：ASCII 按 6.dp、CJK 按 11.dp，
 * 再额外留一点余量给行内粗体/代码标记。上下限 [56.dp, 220.dp]：太窄挤字、太宽
 * 一张表几乎全是空白横向滚不完。宽度算出来后整列固定，保证左右行对齐。
 */
private fun estimateColumnWidths(block: MdBlock.Table): List<Dp> {
    val columnCount = block.header.size
    return (0 until columnCount).map { col ->
        var widest = block.header.getOrNull(col).orEmpty()
        for (row in block.rows) {
            val cell = row.getOrNull(col).orEmpty()
            if (displayWidth(cell) > displayWidth(widest)) widest = cell
        }
        val measured = displayWidth(widest) + 12.dp // padding + 边框余量
        measured.coerceIn(56.dp, 220.dp)
    }
}

/** 粗略估算一段文本的显示宽度（dp）：ASCII 窄、CJK 宽，行内标记符号本身不占位。 */
private fun displayWidth(raw: String): Dp {
    var dp = 0.dp
    for (ch in raw) {
        if (ch == '*' || ch == '`' || ch == '~') continue
        dp += if (ch.code > 0x7f) 11.dp else 6.dp
    }
    return dp
}

@Composable
private fun TableRow(
    cells: List<String>,
    alignments: List<MdBlock.Table.Align>,
    columnCount: Int,
    widths: List<Dp>,
    cellPadding: Dp,
    borderColor: androidx.compose.ui.graphics.Color,
    header: Boolean,
    shaded: Boolean = false,
) {
    // IntrinsicSize.Min 让同行各单元格高度一致（由内容最多的一格决定），背景/边框上下对齐。
    Row(modifier = Modifier.height(IntrinsicSize.Min)) {
        for (col in 0 until columnCount) {
            val cell = cells.getOrNull(col).orEmpty()
            val align = alignments.getOrNull(col) ?: MdBlock.Table.Align.LEFT
            val contentAlignment = when (align) {
                MdBlock.Table.Align.LEFT -> Alignment.CenterStart
                MdBlock.Table.Align.CENTER -> Alignment.Center
                MdBlock.Table.Align.RIGHT -> Alignment.CenterEnd
            }
            // 表头用主色淡底 + 主色粗字；数据行斑马纹用 surfaceContainer 交替。
            val cellBg = when {
                header -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                shaded -> MaterialTheme.colorScheme.surfaceContainer
                else -> null
            }
            Box(
                modifier = Modifier
                    .width(widths.getOrNull(col) ?: 72.dp)
                    .fillMaxHeight()
                    .border(0.5.dp, borderColor)
                    .let { if (cellBg != null) it.background(cellBg) else it }
                    .padding(cellPadding),
                contentAlignment = contentAlignment,
            ) {
                Text(
                    inlineText(cell),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        fontWeight = if (header) FontWeight.Bold else FontWeight.Normal,
                        color = if (header) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                    ),
                    // 不设 maxLines：宁可换行完整显示，也不吞掉内容。
                )
            }
        }
    }
}

@Composable
private fun ListRow(marker: String, depth: Int, content: AnnotatedString) {
    Row(modifier = Modifier.fillMaxWidth().padding(start = (depth * 8).dp.coerceAtMost(32.dp))) {
        Text(
            marker,
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold,
            ),
        )
        Spacer(Modifier.width(5.dp))
        Text(content, style = MaterialTheme.typography.bodySmall)
    }
}

/** 把行内片段拼成带样式的 AnnotatedString。 */
@Composable
private fun inlineText(text: String): AnnotatedString {
    val spans = MarkdownParser.parseInline(text)
    return buildAnnotatedString {
        spans.forEach { span ->
            when (span) {
                is MdSpan.Text -> append(span.text)
                is MdSpan.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(span.text) }
                is MdSpan.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(span.text) }
                is MdSpan.Strikethrough -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(span.text) }
                is MdSpan.Code -> withStyle(SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 11.sp,
                )) { append(span.text) }
                is MdSpan.Link -> withStyle(SpanStyle(
                    color = MaterialTheme.colorScheme.primary,
                    textDecoration = TextDecoration.Underline,
                )) { append(span.text) }
            }
        }
    }
}
