package com.Nevkythera.NevBuddyWear.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 会话历史增量合并的回归测试。
 *
 * 核心不变量（按「轮」对齐，见 MessageSync.kt 的设计说明）：
 * 1. 本地消息一条都不能丢——正在输出的轮次绝不能被云端快照冲掉；
 * 2. 只补云端真正新增的轮，本地已有的轮原样；
 * 3. 同一轮取信息量更大的版本——流式补全 / 工具状态推进都不会造成重复行；
 * 4. 正在执行的会话，远端回放里正在输出的那一轮也一并同步进来。
 */
class MessageSyncTest {

    private fun msg(role: ChatRole, text: String) = ChatMessage(role, text)

    @Test
    fun `远端无新消息时原样返回本地`() {
        val local = listOf(msg(ChatRole.USER, "你好"), msg(ChatRole.ASSISTANT, "在的"))
        val remote = listOf(msg(ChatRole.USER, "你好"), msg(ChatRole.ASSISTANT, "在的"))
        assertEquals(local, mergeIncrementalMessages(local, remote))
    }

    @Test
    fun `远端追加新消息时只补新增部分`() {
        val local = listOf(msg(ChatRole.USER, "你好"), msg(ChatRole.ASSISTANT, "在的"))
        val remote = local + listOf(
            msg(ChatRole.USER, "再问一句"),
            msg(ChatRole.ASSISTANT, "好的")
        )
        val merged = mergeIncrementalMessages(local, remote)
        assertEquals(4, merged.size)
        assertEquals("你好", merged[0].text)
        assertEquals("再问一句", merged[2].text)
        assertEquals("好的", merged[3].text)
    }

    @Test
    fun `内容错位时仍能按指纹正确合并`() {
        // 本地来自旧回放，远端是重建连接后的新快照。
        val local = listOf(msg(ChatRole.USER, "第一轮"), msg(ChatRole.ASSISTANT, "回答一"))
        val remote = listOf(
            msg(ChatRole.USER, "第一轮"),
            msg(ChatRole.ASSISTANT, "回答一"),
            msg(ChatRole.ASSISTANT, "回答二")
        )
        val merged = mergeIncrementalMessages(local, remote)
        assertEquals(3, merged.size)
        assertEquals("回答二", merged[2].text)
    }

    @Test
    fun `本地为空时直接采用远端`() {
        val remote = listOf(msg(ChatRole.USER, "你好"))
        assertEquals(remote, mergeIncrementalMessages(emptyList(), remote))
    }

    @Test
    fun `远端为空时保留本地`() {
        val local = listOf(msg(ChatRole.USER, "你好"))
        assertEquals(local, mergeIncrementalMessages(local, emptyList()))
    }

    @Test
    fun `完全匹配不上时保守返回本地不整份替换`() {
        // 本地可能是一条正在输出的轮次，远端快照里没有它。绝不能用远端覆盖本地。
        val local = listOf(msg(ChatRole.ASSISTANT, "本地正在输出…"))
        val remote = listOf(msg(ChatRole.USER, "云端的历史"), msg(ChatRole.ASSISTANT, "回答"))
        assertEquals(local, mergeIncrementalMessages(local, remote))
    }

    @Test
    fun `指纹相同内容不同角色视为不同消息`() {
        val local = listOf(msg(ChatRole.USER, "同样的话"))
        val remote = listOf(
            msg(ChatRole.USER, "同样的话"),
            msg(ChatRole.ASSISTANT, "同样的话")
        )
        val merged = mergeIncrementalMessages(local, remote)
        assertEquals(2, merged.size)
        assertEquals(ChatRole.ASSISTANT, merged[1].role)
    }

    @Test
    fun `工具状态推进原地更新不重复`() {
        // 同一轮里工具从 … 推进到 ✓：应取信息量更大的远端版本，而不是把 ✓ 当新消息追加。
        val local = listOf(
            msg(ChatRole.USER, "帮我读文件"), msg(ChatRole.TOOL, "读文件\n…")
        )
        val remote = listOf(
            msg(ChatRole.USER, "帮我读文件"), msg(ChatRole.TOOL, "读文件\n…"), msg(ChatRole.TOOL, "读文件\n✓")
        )
        val merged = mergeIncrementalMessages(local, remote)
        assertEquals(3, merged.size)
        assertEquals("读文件\n…", merged[1].text)
        assertEquals("读文件\n✓", merged[2].text)
    }

    @Test
    fun `本地7轮云端10轮只补3轮`() {
        fun turns(n: Int) = (1..n).flatMap {
            listOf(msg(ChatRole.USER, "问题$it"), msg(ChatRole.ASSISTANT, "回答$it"))
        }
        val local = turns(7)
        val remote = turns(10)
        val merged = mergeIncrementalMessages(local, remote)
        assertEquals(20, merged.size)
        // 前 7 轮原样
        for (k in 0 until 14) assertEquals(local[k].text, merged[k].text)
        // 后 3 轮补齐
        assertEquals("问题8", merged[14].text)
        assertEquals("回答10", merged[19].text)
    }

    @Test
    fun `正在执行的会话远端正在输出的轮一并同步`() {
        // 本地 1 轮完整；云端在同轮之后多出一轮正在输出（文本还在增长）。
        val local = listOf(msg(ChatRole.USER, "第一轮"), msg(ChatRole.ASSISTANT, "回答一"))
        val remote = local + listOf(msg(ChatRole.USER, "第二轮"), msg(ChatRole.ASSISTANT, "正在输出…"))
        val merged = mergeIncrementalMessages(local, remote)
        assertEquals(4, merged.size)
        assertEquals("正在输出…", merged[3].text)
    }

    @Test
    fun `同一轮本地实时流更靠前时保留本地版本`() {
        // 远端回放快照是半截，本地实时流已输出到更长文本：取本地，不能被回放快照倒退。
        val local = listOf(msg(ChatRole.USER, "写首诗"), msg(ChatRole.ASSISTANT, "春眠不觉晓处处闻啼鸟"))
        val remote = listOf(msg(ChatRole.USER, "写首诗"), msg(ChatRole.ASSISTANT, "春眠不觉"))
        val merged = mergeIncrementalMessages(local, remote)
        assertEquals(2, merged.size)
        assertEquals("春眠不觉晓处处闻啼鸟", merged[1].text)
    }

    @Test
    fun `远端缺 credits 时按指纹回填保住历史轮积分`() {
        // 回归「只有最近一轮显示积分」：本地缓存里历史轮已结算 credits，
        // 远端回放快照正文相同但只有最近一轮带值。合并后历史轮积分必须保住。
        val local = listOf(
            msg(ChatRole.USER, "问题一"),
            ChatMessage(ChatRole.ASSISTANT, "回答一", credits = 3.5, requestId = "r1"),
            msg(ChatRole.USER, "问题二"),
            ChatMessage(ChatRole.ASSISTANT, "回答二", credits = 1.25, requestId = "r2"),
        )
        val remote = listOf(
            msg(ChatRole.USER, "问题一"),
            msg(ChatRole.ASSISTANT, "回答一"), // 历史轮缺 credits
            msg(ChatRole.USER, "问题二"),
            ChatMessage(ChatRole.ASSISTANT, "回答二", credits = 1.25, requestId = "r2"),
        )
        val merged = mergeIncrementalMessages(local, remote)
        val answers = merged.filter { it.role == ChatRole.ASSISTANT }
        assertEquals(2, answers.size)
        assertEquals(3.5, answers[0].credits!!, 0.0001)
        assertEquals(1.25, answers[1].credits!!, 0.0001)
    }
}
