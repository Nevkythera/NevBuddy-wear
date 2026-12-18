package com.Nevkythera.NevBuddyWear.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 校验「最终回答卡」在思考阶段的显隐：思考中注入一张空的最终回答卡（承载呼吸环），
 * 与正文落地后的正卡共用轮级稳定 key，是同一张卡的内容切换而非另挂一张卡。
 */
class ThinkingAnswerCardTest {

    private fun user(t: String) = ChatMessage(ChatRole.USER, t)
    private fun thought(t: String) = ChatMessage(ChatRole.THOUGHT, t)
    private fun tool(t: String) = ChatMessage(ChatRole.TOOL, t)
    private fun assistant(t: String) = ChatMessage(ChatRole.ASSISTANT, t)

    @Test
    fun `思考中且当前轮无正文 注入空的最终回答卡`() {
        val history = listOf(user("问题"), thought("正在分析…"))
        val items = projectTimeline(history, FoldMode.WHOLE, thinking = true)
        // USER + Steps(思考) + 空最终回答卡
        val finalCards = items.filterIsInstance<ChatItem.Single>().filter { it.finalAnswer }
        assertEquals(1, finalCards.size)
        assertTrue(finalCards[0].message.text.isBlank())
        assertEquals(ChatRole.ASSISTANT, finalCards[0].message.role)
        assertEquals("msg:0:final", finalCards[0].key)
    }

    @Test
    fun `思考占位卡与正文落地卡共用稳定 key`() {
        val thinking = listOf(user("问题"), thought("正在分析…"))
        val answered = listOf(user("问题"), thought("正在分析…"), assistant("这是最终回答"))
        val emptyKey = projectTimeline(thinking, FoldMode.WHOLE, thinking = true)
            .filterIsInstance<ChatItem.Single>().first { it.finalAnswer }.key
        // 正文落地后 thinking=false，不再注入空卡，正卡走正常的轮级 final key。
        val answerKey = projectTimeline(answered, FoldMode.WHOLE, thinking = false)
            .filterIsInstance<ChatItem.Single>().first { it.finalAnswer }.key
        assertEquals(emptyKey, answerKey)
        assertEquals("msg:0:final", answerKey)
    }

    @Test
    fun `非思考态不注入空卡`() {
        val history = listOf(user("问题"), thought("想完了"), tool("call\n工具\n✓"))
        val items = projectTimeline(history, FoldMode.WHOLE, thinking = false)
        assertFalse(items.filterIsInstance<ChatItem.Single>().any { it.finalAnswer })
    }

    @Test
    fun `当前轮已有正文时即使 thinking 为真也不重复注入`() {
        // 防御：正文已落地（finalAnswer 卡存在），thinking=true 不再注入第二张。
        val history = listOf(user("问题"), thought("想"), assistant("答案"))
        val items = projectTimeline(history, FoldMode.WHOLE, thinking = true)
        val finalCards = items.filterIsInstance<ChatItem.Single>().filter { it.finalAnswer }
        assertEquals(1, finalCards.size)
        assertEquals("答案", finalCards[0].message.text)
    }

    @Test
    fun `多轮场景空卡落在最新一轮`() {
        val history = listOf(
            user("上一问"), thought("旧思考"), assistant("旧回答"),
            user("新问题"), thought("新思考"),
        )
        val items = projectTimeline(history, FoldMode.WHOLE, thinking = true)
        val finalCards = items.filterIsInstance<ChatItem.Single>().filter { it.finalAnswer }
        assertEquals(2, finalCards.size) // 历史正卡 + 当前轮空卡
        val pending = finalCards.last()
        assertTrue(pending.message.text.isBlank())
        assertEquals("msg:1:final", pending.key)
    }

    @Test
    fun `BODY 模式思考中同样注入空卡`() {
        val history = listOf(user("问题"), thought("正在分析…"))
        val items = projectTimeline(history, FoldMode.BODY, thinking = true)
        val finalCards = items.filterIsInstance<ChatItem.Single>().filter { it.finalAnswer }
        assertEquals(1, finalCards.size)
        assertTrue(finalCards[0].message.text.isBlank())
    }
}
