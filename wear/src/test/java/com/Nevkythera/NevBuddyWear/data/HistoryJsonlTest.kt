package com.Nevkythera.NevBuddyWear.data

import org.junit.Assert.*
import org.junit.Test

class HistoryJsonlTest {
    private fun chunk(method: String, sessionUpdate: String, text: String) =
        """{"message":{"jsonrpc":"2.0","method":"$method","params":{"sessionId":"acp-1","update":{"sessionUpdate":"$sessionUpdate","content":{"type":"text","text":"$text"}}}}}"""

    @Test fun `parses message-wrapped frames and plain frames, skips bad lines`() {
        val plain = """
            {"jsonrpc":"2.0","method":"session/update","params":{"sessionId":"acp-1","update":{"sessionUpdate":"user_message_chunk","content":{"type":"text","text":"你好"}}}}
        """.trimIndent()
        val jsonl = listOf(
            chunk("session/update", "user_message_chunk", "问题一"),
            "not json at all",
            plain,
            "", // 空行忽略
            """{"message":{"method":"session/prompt","params":{}}}""", // 无 sessionId，method 有效保留
        ).joinToString("\n")

        val parsed = parseHistoryJsonl(jsonl)
        assertEquals(3, parsed.frames.size)
        assertEquals(1, parsed.malformed)
    }

    @Test fun `all-malformed nonblank text yields empty frames`() {
        val parsed = parseHistoryJsonl("garbage\n{broken")
        assertTrue(parsed.isEmpty)
        assertEquals(2, parsed.malformed)
    }

    @Test fun `seedFromJsonl reduces chunks into messages and ignores session id`() {
        val jsonl = listOf(
            chunk("session/update", "user_message_chunk", "写个应用"),
            chunk("session/update", "agent_message_chunk", "好的，"),
            chunk("session/update", "agent_message_chunk", "开始。"),
        ).joinToString("\n")
        val frames = parseHistoryJsonl(jsonl).frames

        // reducer 用与帧里不同的 sessionId 构造：播种必须放宽归属检查仍能归约。
        val reducer = AcpEvents("different-session", "different-conv")
        val count = reducer.seedFromJsonl(frames)

        val snap = reducer.snapshot()
        // 3 个分片：USER + 两个连续 ASSISTANT 合并成一条 → 2 条消息。
        assertEquals(2, count)
        assertEquals(2, snap.messages.size)
        assertEquals(ChatRole.USER, snap.messages[0].role)
        assertEquals("写个应用", snap.messages[0].text)
        assertEquals(ChatRole.ASSISTANT, snap.messages[1].role)
        // 连续同角色分片合并成一条。
        assertEquals("好的，开始。", snap.messages[1].text)
        assertEquals(1, reducer.turnCount())

        // 播种结束后严格过滤恢复：别的会话帧不再被接受。
        val other = chunk("session/update", "user_message_chunk", "别的会话")
        val frames2 = parseHistoryJsonl(other).frames
        reducer.accept(frames2[0], replaying = true)
        assertEquals(2, reducer.snapshot().messages.size)
    }

    @Test fun `reset clears seeded history`() {
        val jsonl = chunk("session/update", "user_message_chunk", "一轮")
        val reducer = AcpEvents("s", "c")
        reducer.seedFromJsonl(parseHistoryJsonl(jsonl).frames)
        assertEquals(1, reducer.snapshot().messages.size)
        reducer.reset()
        assertTrue(reducer.snapshot().messages.isEmpty())
        assertEquals(0, reducer.turnCount())
    }
}
