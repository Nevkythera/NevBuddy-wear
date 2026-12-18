package com.Nevkythera.NevBuddyWear.presentation

import com.Nevkythera.NevBuddyWear.data.ChatMessage
import com.Nevkythera.NevBuddyWear.data.ChatRole
import com.Nevkythera.NevBuddyWear.data.thoughtTextOfTurn
import com.Nevkythera.NevBuddyWear.vm.Overlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 思考过程独立详情页：路由编解码往返 + 实时思考文本投影。 */
class ThoughtDetailTest {

    private fun argOf(route: String): String = route.substringAfter('/')

    @Test
    fun `thought detail route round trip live`() {
        val route = NevBuddyRoutes.navRoute(Overlay.ThoughtDetail("conv-77", true, 3))
        assertTrue(route.startsWith("thought_detail/"))
        val (taskId, live, turn) = NevBuddyRoutes.decodeThoughtArg(argOf(route))
        assertEquals("conv-77", taskId)
        assertEquals(true, live)
        assertEquals(3, turn)
    }

    @Test
    fun `thought detail route round trip history`() {
        val route = NevBuddyRoutes.navRoute(Overlay.ThoughtDetail("task-中文", false, -1))
        val (taskId, live, turn) = NevBuddyRoutes.decodeThoughtArg(argOf(route))
        assertEquals("task-中文", taskId)
        assertEquals(false, live)
        assertEquals(-1, turn)
    }

    @Test
    fun `thoughtTextOfTurn latest turn merges only its own thoughts`() {
        val history = listOf(
            ChatMessage(ChatRole.USER, "Q1"),
            ChatMessage(ChatRole.THOUGHT, "旧思考 A"),
            ChatMessage(ChatRole.ASSISTANT, "A1"),
            ChatMessage(ChatRole.USER, "Q2"),
            ChatMessage(ChatRole.THOUGHT, "新思考 1"),
            ChatMessage(ChatRole.THOUGHT, "新思考 2"),
            ChatMessage(ChatRole.ASSISTANT, "A2"),
        )
        // turn=-1 取最新一轮（USER Q2 之后）的两段思考，且不含旧轮。
        assertEquals("新思考 1\n新思考 2", thoughtTextOfTurn(history))
    }

    @Test
    fun `thoughtTextOfTurn grows with history`() {
        val base = listOf(
            ChatMessage(ChatRole.USER, "Q"),
            ChatMessage(ChatRole.THOUGHT, "第一段"),
        )
        assertEquals("第一段", thoughtTextOfTurn(base))
        // 模拟流式写入下一段思考：投影随之变长。
        val grown = base + ChatMessage(ChatRole.THOUGHT, "第二段")
        assertEquals("第一段\n第二段", thoughtTextOfTurn(grown))
    }

    @Test
    fun `thoughtTextOfTurn specific turn`() {
        val history = listOf(
            ChatMessage(ChatRole.USER, "Q1"),
            ChatMessage(ChatRole.THOUGHT, "T0"),
            ChatMessage(ChatRole.USER, "Q2"),
            ChatMessage(ChatRole.THOUGHT, "T1"),
        )
        assertEquals("T0", thoughtTextOfTurn(history, 0))
        assertEquals("T1", thoughtTextOfTurn(history, 1))
    }

    @Test
    fun `thoughtTextOfTurn skips blank thoughts`() {
        val history = listOf(
            ChatMessage(ChatRole.USER, "Q"),
            ChatMessage(ChatRole.THOUGHT, "   "),
            ChatMessage(ChatRole.THOUGHT, "有效"),
        )
        assertEquals("有效", thoughtTextOfTurn(history))
    }
}
