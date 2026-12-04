package com.Nevkythera.NevBuddyWear.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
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
 * 表格：每个单元格固定列宽并带边框（真正的格子），整张表放进横向滚动容器。
 *
 * 关键修复：不能在 horizontalScroll 的无界宽度里用 weight —— 那会让所有列被压到最小宽度、
 * 文本全挤在最左侧。改为固定列宽后表格有固有宽度，超出屏幕即可左右滑动查看。
 * 表头用主色强调并加粗，数据行斑马纹交替底色，列按对齐标记排布。
 */
@Composable
private fun MarkdownTable(block: MdBlock.Table) {
    if (block.header.isEmpty()) return
    val scroll = rememberScrollState()
    val columnCount = block.header.size
    // 固定列宽：比旧版 44dp 明显加宽，增大单元格文本显示范围；宽表超出屏幕即可横向滚动。
    val cellWidth = 96.dp
    val cellPadding = 8.dp
    val borderColor = MaterialTheme.colorScheme.outlineVariant

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(4.dp),
    ) {
        // 横向滚动只包住表格网格；内层 Column 采用固有宽度（由各单元格固定宽度决定），
        // 因此表格总宽可超过屏幕宽度并左右滑动。
        Row(modifier = Modifier.horizontalScroll(scroll)) {
            Column {
                // 表头
                TableRow(
                    cells = block.header,
                    alignments = block.alignments,
                    columnCount = columnCount,
                    cellWidth = cellWidth,
                    cellPadding = cellPadding,
                    borderColor = borderColor,
                    header = true,
                )
                // 数据行（斑马纹）
                block.rows.forEachIndexed { rowIndex, cells ->
                    TableRow(
                        cells = cells,
                        alignments = block.alignments,
                        columnCount = columnCount,
                        cellWidth = cellWidth,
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

@Composable
private fun TableRow(
    cells: List<String>,
    alignments: List<MdBlock.Table.Align>,
    columnCount: Int,
    cellWidth: androidx.compose.ui.unit.Dp,
    cellPadding: androidx.compose.ui.unit.Dp,
    borderColor: androidx.compose.ui.graphics.Color,
    header: Boolean,
    shaded: Boolean = false,
) {
    Row {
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
                    .width(cellWidth)
                    .border(0.5.dp, borderColor)
                    .let { if (cellBg != null) it.background(cellBg) else it }
                    .padding(cellPadding),
                contentAlignment = contentAlignment,
            ) {
                Text(
                    inlineText(cell),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = if (header) FontWeight.Bold else FontWeight.Normal,
                        color = if (header) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                    ),
                    maxLines = 6,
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
