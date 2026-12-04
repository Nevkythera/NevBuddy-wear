package com.Nevkythera.NevBuddyWear.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.Nevkythera.NevBuddyWear.data.MarkdownParser
import com.Nevkythera.NevBuddyWear.data.MdBlock
import com.Nevkythera.NevBuddyWear.data.MdSpan

/**
 * 把 Markdown 文本渲染成 Wear Material 3 控件：标题 / 列表 / 引用 / 代码块 / 分隔线 / 段落。
 * 宽松解析：无法识别的内容按普通段落原样显示。行内支持 **粗体** 与 `代码`。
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
                is MdSpan.Code -> withStyle(SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 11.sp,
                )) { append(span.text) }
            }
        }
    }
}
