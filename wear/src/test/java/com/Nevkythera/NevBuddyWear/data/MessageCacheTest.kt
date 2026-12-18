package com.Nevkythera.NevBuddyWear.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MessageCacheTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun dir() = File(temp.root, "cache").also { if (!it.isDirectory) it.mkdirs() }

    private fun cache() = MessageCache(dir())

    private fun msg(role: ChatRole, text: String) = ChatMessage(role, text)

    @Test
    fun `写入后能原样读出`() {
        val c = cache()
        val rows = listOf(msg(ChatRole.USER, "你好"), msg(ChatRole.ASSISTANT, "在的"))
        c.replace("conv-1", rows)
        c.flush()
        assertEquals(rows, c.messages("conv-1"))
    }

    @Test
    fun `部分快照不回退缓存`() {
        val c = cache()
        val full = listOf(
            msg(ChatRole.USER, "一"), msg(ChatRole.ASSISTANT, "答一"),
            msg(ChatRole.USER, "二"), msg(ChatRole.ASSISTANT, "答二")
        )
        c.replace("conv-1", full)
        // 回放只拿到前两条（子集），缓存必须保持完整的 4 条。
        c.replace("conv-1", full.take(2))
        assertEquals(full, c.messages("conv-1"))
    }

    @Test
    fun `新增消息时累积追加`() {
        val c = cache()
        val base = listOf(msg(ChatRole.USER, "你好"), msg(ChatRole.ASSISTANT, "在的"))
        c.replace("conv-1", base)
        c.replace("conv-1", base + msg(ChatRole.ASSISTANT, "补充"))
        assertEquals(3, c.messages("conv-1").size)
    }

    @Test
    fun `credits 和 requestId 持久化往返不丢失`() {
        // 回归：旧实现只存 role|text，秒开时早期轮次积分全丢，只剩最新一轮经实时流补回。
        val c = cache()
        val rows = listOf(
            msg(ChatRole.USER, "早期问题"),
            ChatMessage(ChatRole.ASSISTANT, "早期回答", credits = 3.5, requestId = "old-req"),
            msg(ChatRole.USER, "最近问题"),
            ChatMessage(ChatRole.ASSISTANT, "最近回答", credits = 0.0, requestId = "new-req")
        )
        c.replace("conv-1", rows)
        c.flush()
        // 新实例从磁盘读回：credits 与 requestId 必须都在。
        val reloaded = MessageCache(dir()).messages("conv-1")
        assertEquals(rows, reloaded)
        assertEquals(3.5, reloaded[1].credits!!, 0.0001)
        assertEquals("old-req", reloaded[1].requestId)
        assertEquals(0.0, reloaded[3].credits!!, 0.0001)
    }

    @Test
    fun `无 credits 的快照不抹掉缓存里历史轮积分`() {
        // 回归「只有最近一轮显示积分」：云端快照只有最近一轮带 credits，
        // 覆盖写入缓存时，历史轮已结算的 credits 必须按正文指纹回填保住。
        val c = cache()
        val full = listOf(
            msg(ChatRole.USER, "问题一"),
            ChatMessage(ChatRole.ASSISTANT, "回答一", credits = 3.5, requestId = "r1"),
            msg(ChatRole.USER, "问题二"),
            ChatMessage(ChatRole.ASSISTANT, "回答二", credits = 2.0, requestId = "r2"),
        )
        c.replace("conv-1", full)
        // 新快照正文相同，仅最近一轮带 credits（历史轮被服务端省略）。
        val fresh = listOf(
            msg(ChatRole.USER, "问题一"),
            msg(ChatRole.ASSISTANT, "回答一"),
            msg(ChatRole.USER, "问题二"),
            ChatMessage(ChatRole.ASSISTANT, "回答二", credits = 2.0, requestId = "r2"),
        )
        c.replace("conv-1", fresh)
        val out = c.messages("conv-1")
        assertEquals(3.5, out[1].credits!!, 0.0001)
        assertEquals(2.0, out[3].credits!!, 0.0001)
    }

    @Test
    fun `版本戳持久化往返`() {
        val c = cache()
        c.replace("conv-1", listOf(msg(ChatRole.USER, "你好")))
        c.setStamp("conv-1", 12345L)
        c.flush()
        // 新实例从磁盘读回版本戳。
        val reloaded = MessageCache(dir())
        assertEquals(12345L, reloaded.stamp("conv-1"))
    }

    @Test
    fun `clear 后为空`() {
        val c = cache()
        c.replace("conv-1", listOf(msg(ChatRole.USER, "你好")))
        c.clear("conv-1")
        assertTrue(c.messages("conv-1").isEmpty())
    }

    @Test
    fun `pending 发送状态不持久化，重启后视为已发送`() {
        val c = cache()
        // 乐观插入的用户消息带 pending=true（发送中）。
        c.replace("conv-1", listOf(ChatMessage(ChatRole.USER, "正在发送", pending = true)))
        c.flush()
        // 新实例从磁盘读回：pending 不落盘，默认 false（已发送），重启后不会卡在「发送中」。
        val reloaded = MessageCache(dir())
        val rows = reloaded.messages("conv-1")
        assertEquals(1, rows.size)
        assertTrue(!rows[0].pending)
    }
}
