package com.Nevkythera.NevBuddyWear.presentation

import com.Nevkythera.NevBuddyWear.data.ChatMessage
import com.Nevkythera.NevBuddyWear.data.ChatRole
import com.Nevkythera.NevBuddyWear.data.FoldMode
import com.Nevkythera.NevBuddyWear.data.stepsOfTurn
import com.Nevkythera.NevBuddyWear.vm.Overlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 全过程独立详情页：路由编解码往返 + 完整步骤投影。 */
class StepsDetailTest {

    private fun argOf(route: String): String = route.substringAfter('/')

    @Test
    fun `steps detail route round trip`() {
        val route = NevBuddyRoutes.navRoute(Overlay.StepsDetail("conv-88", 2, 1))
        assertTrue(route.startsWith("steps_detail/"))
        val (taskId, turn, ordinal) = NevBuddyRoutes.decodeStepsArg(argOf(route))
        assertEquals("conv-88", taskId)
        assertEquals(2, turn)
        assertEquals(1, ordinal)
    }

    @Test
    fun `steps detail route round trip chinese id and zero ordinal`() {
        val route = NevBuddyRoutes.navRoute(Overlay.StepsDetail("会话-中文-项目", 0, 0))
        val (taskId, turn, ordinal) = NevBuddyRoutes.decodeStepsArg(argOf(route))
        assertEquals("会话-中文-项目", taskId)
        assertEquals(0, turn)
        assertEquals(0, ordinal)
    }

    @Test
    fun `stepsOfTurn returns whole-turn steps excluding user and final answer`() {
        val history = listOf(
            ChatMessage(ChatRole.USER, "问题1"),
            ChatMessage(ChatRole.THOUGHT, "思考1"),
            ChatMessage(ChatRole.TOOL, "工具1\n✓"),
            ChatMessage(ChatRole.ASSISTANT, "最终回答1"),
        )
        val steps = stepsOfTurn(history, FoldMode.WHOLE, turn = 0)
        // 整轮折叠：思考 + 工具（不含 USER 提问与最终回答）。
        assertEquals(listOf("思考1", "工具1\n✓"), steps.map { it.text })
    }

    @Test
    fun `stepsOfTurn returns all steps beyond page size`() {
        // 超过 STEPS_PAGE_SIZE(24) 时，全过程页仍返回全部步骤（不受会话内分页裁剪）。
        val history = mutableListOf(ChatMessage(ChatRole.USER, "问题"))
        repeat(30) { history += ChatMessage(ChatRole.TOOL, "工具$it\n✓") }
        history += ChatMessage(ChatRole.ASSISTANT, "回答")
        val steps = stepsOfTurn(history, FoldMode.WHOLE, turn = 0)
        assertEquals(30, steps.size)
        assertEquals("工具0\n✓", steps.first().text)
        assertEquals("工具29\n✓", steps.last().text)
    }

    @Test
    fun `stepsOfTurn missing group returns empty`() {
        val history = listOf(ChatMessage(ChatRole.USER, "问题"), ChatMessage(ChatRole.ASSISTANT, "回答"))
        // 该轮没有中间步骤（只有问答），取不到折叠组 → 空列表。
        assertTrue(stepsOfTurn(history, FoldMode.WHOLE, turn = 0).isEmpty())
        // 越界轮号也返回空。
        assertTrue(stepsOfTurn(history, FoldMode.WHOLE, turn = 99).isEmpty())
    }
}
