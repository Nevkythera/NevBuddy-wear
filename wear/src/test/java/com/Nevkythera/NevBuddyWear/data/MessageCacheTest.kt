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
}
