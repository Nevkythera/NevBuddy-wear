package com.Nevkythera.NevBuddyWear.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
 * 表格：手表屏幕窄，用横向可滚动的行列网格渲染，遇到宽表可左右滑动查看。
 * 表头用主色强调并加粗，数据行斑马纹交替底色，列按对齐标记排布。
 */
@Composable
private fun MarkdownTable(block: MdBlock.Table) {
    if (block.header.isEmpty()) return
    val scroll = rememberScrollState()
    val columnCount = block.header.size
    val cellPadding = 6.dp
    val outline = MaterialTheme.colorScheme.outlineVariant
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(8.dp))
            .padding(4.dp)
            .horizontalScroll(scroll),
    ) {
        // 表头
        TableRow(
            cells = block.header,
            alignments = block.alignments,
            columnCount = columnCount,
            header = true,
            cellPadding = cellPadding,
        )
        Spacer(Modifier.height(1.dp).fillMaxWidth().background(outline))
        // 数据行（斑马纹）
        block.rows.forEachIndexed { rowIndex, cells ->
            TableRow(
                cells = cells,
                alignments = block.alignments,
                columnCount = columnCount,
                header = false,
                shaded = rowIndex % 2 == 1,
                cellPadding = cellPadding,
            )
        }
    }
}

@Composable
private fun TableRow(
    cells: List<String>,
    alignments: List<MdBlock.Table.Align>,
    columnCount: Int,
    header: Boolean,
    cellPadding: androidx.compose.ui.unit.Dp,
    shaded: Boolean = false,
) {
    Row(
        modifier = Modifier
            .let {
                if (shaded) it.background(MaterialTheme.colorScheme.surfaceContainer)
                else it
            }
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (col in 0 until columnCount) {
            val cell = cells.getOrNull(col).orEmpty()
            val align = alignments.getOrNull(col) ?: MdBlock.Table.Align.LEFT
            val hAlign = when (align) {
                MdBlock.Table.Align.LEFT -> Alignment.Start
                MdBlock.Table.Align.CENTER -> Alignment.CenterHorizontally
                MdBlock.Table.Align.RIGHT -> Alignment.End
            }
            BoxWithAlignment(
                modifier = Modifier
                    .widthIn(min = 44.dp)
                    .weight(1f, fill = false)
                    .padding(horizontal = cellPadding),
                alignment = hAlign,
            ) {
                Text(
                    inlineText(cell),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = if (header) FontWeight.Bold else FontWeight.Normal,
                        color = if (header) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                    ),
                    maxLines = 4,
                )
            }
        }
    }
}

/** 按水平对齐方式把内容放进一个最小宽度的盒子。 */
@Composable
private fun BoxWithAlignment(
    modifier: Modifier = Modifier,
    alignment: Alignment.Horizontal,
    content: @Composable () -> Unit,
) {
    androidx.compose.foundation.layout.Box(modifier, contentAlignment = when (alignment) {
        Alignment.Start -> Alignment.CenterStart
        Alignment.End -> Alignment.CenterEnd
        else -> Alignment.Center
    }) { content() }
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
