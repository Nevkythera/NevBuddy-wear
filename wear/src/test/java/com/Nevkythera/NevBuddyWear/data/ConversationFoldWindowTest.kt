package com.Nevkythera.NevBuddyWear.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 渲染窗口（一次渲染多少轮）回归测试。
 *
 * 轮次以 USER 为锚点推导：第 1 个 USER 归轮 0，第 2 个 USER 归轮 1……共 n 轮。
 * 两层裁切：
 * - [projectTimeline] 的 recentTurns 裁界面显示（双保险）；
 * - [trimRecentTurns] 在加载后截断真相源（省内存、防 OOM、界面也只剩 N 轮）。
 */
class ConversationFoldWindowTest {

    private fun msg(role: ChatRole, text: String) = ChatMessage(role, text)

    /** 构造 n 轮，每轮 = 一个 USER 提问 + 一个 ASSISTANT 回答。 */
    private fun turns(n: Int): List<ChatMessage> = buildList {
        for (i in 1..n) {
            add(msg(ChatRole.USER, "问题$i"))
            add(msg(ChatRole.ASSISTANT, "回答$i"))
        }
    }

    // ---------- countTimelineTurns ----------

    @Test
    fun `空列表零轮`() {
        assertEquals(0, countTimelineTurns(emptyList()))
    }

    @Test
    fun `没有用户消息零轮`() {
        assertEquals(0, countTimelineTurns(listOf(msg(ChatRole.ASSISTANT, "开场白"))))
    }

    @Test
    fun `轮数等于用户消息数`() {
        assertEquals(1, countTimelineTurns(turns(1)))
        assertEquals(3, countTimelineTurns(turns(3)))
        assertEquals(10, countTimelineTurns(turns(10)))
    }

    @Test
    fun `首个用户消息之前的内容不额外计轮`() {
        val messages = listOf(msg(ChatRole.ASSISTANT, "系统开场")) + turns(3)
        assertEquals(3, countTimelineTurns(messages))
    }

    // ---------- projectTimeline 的 recentTurns 窗口 ----------

    @Test
    fun `窗口为零返回全部轮`() {
        val items = projectTimeline(turns(5), FoldMode.WHOLE, recentTurns = 0)
        val singles = items.filterIsInstance<ChatItem.Single>()
        assertEquals(10, singles.size)
        assertEquals("问题1", singles.first().message.text)
        assertEquals("回答5", singles.last().message.text)
    }

    @Test
    fun `窗口为二只投影最近两轮`() {
        val items = projectTimeline(turns(5), FoldMode.WHOLE, recentTurns = 2)
        val singles = items.filterIsInstance<ChatItem.Single>()
        assertEquals(4, singles.size)
        assertEquals(
            listOf("问题4", "回答4", "问题5", "回答5"),
            singles.map { it.message.text }
        )
    }

    @Test
    fun `窗口大于总轮数时返回全部`() {
        val items = projectTimeline(turns(3), FoldMode.WHOLE, recentTurns = 15)
        assertEquals(6, items.filterIsInstance<ChatItem.Single>().size)
    }

    @Test
    fun `窗口等于总轮数时返回全部`() {
        val items = projectTimeline(turns(3), FoldMode.WHOLE, recentTurns = 3)
        assertEquals(6, items.filterIsInstance<ChatItem.Single>().size)
    }

    @Test
    fun `截断后更早轮的文本不出现在窗口内`() {
        val items = projectTimeline(turns(5), FoldMode.WHOLE, recentTurns = 2)
        val texts = items.filterIsInstance<ChatItem.Single>().map { it.message.text }
        assertTrue(texts.none { it.contains("问题1") || it.contains("问题2") || it.contains("问题3") })
    }

    @Test
    fun `窗口对BODY折叠模式同样生效`() {
        // BODY 模式下每轮也是 USER + ASSISTANT 两条 Single（无思考/工具）。
        val items = projectTimeline(turns(5), FoldMode.BODY, recentTurns = 2)
        val singles = items.filterIsInstance<ChatItem.Single>()
        assertEquals(4, singles.size)
        assertEquals("问题4", singles.first().message.text)
    }

    @Test
    fun `显示更早判断依据 总轮数大于当前窗口`() {
        // 对应 TaskDetailScreen 里 hasEarlier = totalTurns > effectiveTurns。
        val total = countTimelineTurns(turns(5))
        val effective = 2
        assertTrue(total > effective)
    }

    // ---------- trimRecentTurns（加载后截断真相源，防 OOM） ----------

    @Test
    fun `截断只保留最近两轮且头部对齐USER`() {
        val trimmed = trimRecentTurns(turns(5), 2)
        assertEquals(
            listOf("问题4", "回答4", "问题5", "回答5"),
            trimmed.map { it.text }
        )
        assertEquals(2, countTimelineTurns(trimmed))
    }

    @Test
    fun `截断一轮内部不劈开步骤组`() {
        val messages = turns(3).toMutableList().apply {
            // 第 3 轮插一个工具步骤，截断到 1 轮时应连同整轮一起保留
            add(msg(ChatRole.TOOL, "写文件\n✓"))
        }
        val trimmed = trimRecentTurns(messages, 1)
        assertEquals(listOf("问题3", "回答3", "写文件\n✓"), trimmed.map { it.text })
    }

    @Test
    fun `limit为零或负数保留全部`() {
        val all = turns(10)
        assertEquals(all, trimRecentTurns(all, 0))
        assertEquals(all, trimRecentTurns(all, -1))
    }

    @Test
    fun `轮数不足limit时原样返回`() {
        val three = turns(3)
        assertEquals(three, trimRecentTurns(three, 10))
    }

    @Test
    fun `超长历史含大文本截断后只留尾部`() {
        // 模拟 OOM 场景：40 轮、每轮带超长工具输出。截断到 2 轮后规模骤降。
        val huge = buildList {
            for (i in 1..40) {
                add(msg(ChatRole.USER, "问题$i"))
                add(msg(ChatRole.TOOL, "Write /workspace/big\n" + "x".repeat(10_000)))
                add(msg(ChatRole.ASSISTANT, "回答$i"))
            }
        }
        val trimmed = trimRecentTurns(huge, 2)
        assertEquals(6, trimmed.size)
        assertEquals("问题39", trimmed.first().text)
        assertTrue(trimmed.sumOf { it.text.length } < huge.sumOf { it.text.length } / 10)
    }

    // ---------- stepsFacts 失败态：只看最新一步，执行下个步骤即重置 ----------

    @Test
    fun `工具失败置红但后续步骤重置`() {
        val failed = listOf(msg(ChatRole.TOOL, "run\n✕"))
        assertTrue(stepsFailed(failed))

        // 失败后又执行了思考/正文 → 从失败恢复，红色消失
        assertFalse(stepsFailed(failed + msg(ChatRole.THOUGHT, "换个思路")))
        assertFalse(stepsFailed(failed + msg(ChatRole.ASSISTANT, "改用别的方法")))
        assertFalse(stepsFailed(failed + msg(ChatRole.TOOL, "run2\n…")))
        assertFalse(stepsFailed(failed + msg(ChatRole.TOOL, "run2\n✓")))
    }

    @Test
    fun `最后一个步骤才决定失败态`() {
        // 先失败后成功 → 不红；先成功后失败 → 红
        assertFalse(stepsFailed(listOf(msg(ChatRole.TOOL, "a\n✕"), msg(ChatRole.TOOL, "b\n✓"))))
        assertTrue(stepsFailed(listOf(msg(ChatRole.TOOL, "a\n✓"), msg(ChatRole.TOOL, "b\n✕"))))
    }
}
