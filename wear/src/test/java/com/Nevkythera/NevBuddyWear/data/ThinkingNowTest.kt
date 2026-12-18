package com.Nevkythera.NevBuddyWear.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 校验「思考中」判定：只在当前轮最后产出是深度思考分片时为真。 */
class ThinkingNowTest {

    private fun user(t: String) = ChatMessage(ChatRole.USER, t)
    private fun thought(t: String) = ChatMessage(ChatRole.THOUGHT, t)
    private fun tool(t: String) = ChatMessage(ChatRole.TOOL, t)
    private fun assistant(t: String) = ChatMessage(ChatRole.ASSISTANT, t)

    @Test
    fun `当前轮最后是思考分片 且 WORKING 则显示`() {
        val history = listOf(user("问题"), thought("正在分析…"))
        assertTrue(isThinkingNow(history, working = true))
    }

    @Test
    fun `多轮里只看当前轮 历史思考不算`() {
        // 上一轮以正文结束，当前轮又进入思考 → 显示。
        val history = listOf(
            user("上一问"), thought("旧思考"), assistant("旧回答"),
            user("新问题"), thought("新思考"),
        )
        assertTrue(isThinkingNow(history, working = true))
    }

    @Test
    fun `调用工具时不显示`() {
        val history = listOf(
            user("问题"), thought("先想想"), tool("call\ntool-1\n…"),
        )
        assertFalse(isThinkingNow(history, working = true))
    }

    @Test
    fun `工具完成后回到思考则显示`() {
        val history = listOf(
            user("问题"), tool("call\ntool-1\n✓"), thought("基于结果继续想"),
        )
        assertTrue(isThinkingNow(history, working = true))
    }

    @Test
    fun `开始输出正文总结时不显示`() {
        val history = listOf(
            user("问题"), thought("思考完毕"), assistant("这是最终回答的开头"),
        )
        assertFalse(isThinkingNow(history, working = true))
    }

    @Test
    fun `任务非执行中不显示`() {
        val history = listOf(user("问题"), thought("思考"))
        assertFalse(isThinkingNow(history, working = false))
    }

    @Test
    fun `当前轮还没产出思考时不显示`() {
        // 刚发完问题，还没有任何思考/正文分片。
        assertFalse(isThinkingNow(listOf(user("问题")), working = true))
        assertFalse(isThinkingNow(emptyList(), working = true))
    }

    @Test
    fun `空白思考分片不参与判定`() {
        // 最后一条是空白 THOUGHT（流式刚起头），取上一条非空仍是 THOUGHT → 显示。
        val history = listOf(user("问题"), thought("有效思考"), thought(""))
        assertTrue(isThinkingNow(history, working = true))
        // 若当前轮只有空白思考，则不算。
        assertFalse(isThinkingNow(listOf(user("问题"), thought("")), working = true))
    }
}
