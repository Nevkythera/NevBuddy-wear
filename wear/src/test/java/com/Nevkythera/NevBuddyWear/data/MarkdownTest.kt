package com.Nevkythera.NevBuddyWear.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {

    @Test
    fun `plain text stays one paragraph`() {
        val blocks = MarkdownParser.parse("hello\nworld")
        assertEquals(1, blocks.size)
        assertEquals(listOf("hello", "world"), (blocks[0] as MdBlock.Paragraph).lines)
    }

    @Test
    fun `headings recognized with level`() {
        val blocks = MarkdownParser.parse("# H1\n## H2\n###### H6")
        assertEquals(3, blocks.size)
        assertEquals(1, (blocks[0] as MdBlock.Heading).level)
        assertEquals("H1", (blocks[0] as MdBlock.Heading).text)
        assertEquals(2, (blocks[1] as MdBlock.Heading).level)
        assertEquals(6, (blocks[2] as MdBlock.Heading).level)
    }

    @Test
    fun `hashtag without space is not heading`() {
        val blocks = MarkdownParser.parse("#hashtag")
        assertEquals(1, blocks.size)
        assertTrue(blocks[0] is MdBlock.Paragraph)
    }

    @Test
    fun `bullets and ordered lists`() {
        val blocks = MarkdownParser.parse("- one\n- two\n1. first\n2) second")
        assertEquals(4, blocks.size)
        assertEquals("one", (blocks[0] as MdBlock.Bullet).text)
        assertEquals("two", (blocks[1] as MdBlock.Bullet).text)
        assertEquals("first", (blocks[2] as MdBlock.Ordered).text)
        assertEquals("1", (blocks[2] as MdBlock.Ordered).number)
        assertEquals("second", (blocks[3] as MdBlock.Ordered).text)
    }

    @Test
    fun `quote divider and code block`() {
        val blocks = MarkdownParser.parse("> quoted\n---\n```kotlin\nval a = 1\n```")
        assertEquals(3, blocks.size)
        assertEquals("quoted", (blocks[0] as MdBlock.Quote).text)
        assertTrue(blocks[1] is MdBlock.Divider)
        val code = blocks[2] as MdBlock.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("val a = 1", code.code)
    }

    @Test
    fun `unclosed fence does not swallow following text`() {
        val blocks = MarkdownParser.parse("```\nunclosed")
        assertEquals(1, blocks.size)
        assertEquals("unclosed", (blocks[0] as MdBlock.CodeBlock).code)
    }

    @Test
    fun `inline bold and code`() {
        val spans = MarkdownParser.parseInline("a **bold** and `code` end")
        // a(Text) + bold(Bold) + " and "(Text) + code(Code) + " end"(Text) = 5 段
        assertEquals(5, spans.size)
        assertEquals("a ", (spans[0] as MdSpan.Text).text)
        assertEquals("bold", (spans[1] as MdSpan.Bold).text)
        assertEquals(" and ", (spans[2] as MdSpan.Text).text)
        assertEquals("code", (spans[3] as MdSpan.Code).text)
        assertEquals(" end", (spans[4] as MdSpan.Text).text)
    }

    @Test
    fun `unclosed bold treated as plain`() {
        val spans = MarkdownParser.parseInline("**unclosed")
        assertEquals(1, spans.size)
        assertEquals("**unclosed", (spans[0] as MdSpan.Text).text)
    }

    @Test
    fun `mixed tool text falls back to paragraphs`() {
        val blocks = MarkdownParser.parse("正在读取文件\nrandom: not a list\n仍然正常")
        // 连续普通行合并成一个段落（内含 3 行），不识别为任何特殊块。
        assertEquals(1, blocks.size)
        assertEquals(
            listOf("正在读取文件", "random: not a list", "仍然正常"),
            blocks.filterIsInstance<MdBlock.Paragraph>().flatMap { it.lines }
        )
    }
}
