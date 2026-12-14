package com.Nevkythera.NevBuddyWear.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * session/steer 的归属 id（conversationRequestId）捕获：只取活跃轮首次观察值，
 * 回放帧不取，终态/新一轮清空。这是把消息注入「同一轮」而非新开一轮的关键。
 */
class SteerOwnerTest {
    private fun chunkWithOwner(owner: String?, replaying: Boolean): JSONObject {
        val meta = JSONObject()
        if (owner != null) meta.put("codebuddy.ai", JSONObject().put("conversationRequestId", owner))
        return JSONObject().put("method", "session/update").put("params", JSONObject()
            .put("sessionId", "task").put("update", JSONObject()
                .put("sessionUpdate", "agent_message_chunk")
                .put("content", JSONObject().put("type", "text").put("text", "x"))
                .put("_meta", meta)))
    }

    @Test fun `captures first owner id from live frame and keeps it`() {
        val events = AcpEvents("task")
        events.accept(chunkWithOwner("req-A", false), false)
        assertEquals("req-A", events.snapshot().ownerRequestId)
        // 第二个不同的 id 不覆盖：锁定首次观察值。
        events.accept(chunkWithOwner("req-B", false), false)
        assertEquals("req-A", events.snapshot().ownerRequestId)
    }

    @Test fun `replay frames do not seed owner id`() {
        val events = AcpEvents("task")
        events.accept(chunkWithOwner("old-req", true), true)
        assertNull(events.snapshot().ownerRequestId)
    }

    @Test fun `terminal status clears owner id`() {
        val events = AcpEvents("task")
        events.accept(chunkWithOwner("req-A", false), false)
        assertEquals("req-A", events.snapshot().ownerRequestId)
        val done = JSONObject().put("method", "session/update").put("params", JSONObject()
            .put("sessionId", "task").put("update", JSONObject()
                .put("sessionUpdate", "session_info_update")
                .put("_meta", JSONObject().put("codebuddy.ai", JSONObject().put("status", "completed")))))
        events.accept(done, false)
        assertNull(events.snapshot().ownerRequestId)
    }

    @Test fun `new turn clears owner id so next steer targets fresh round`() {
        val events = AcpEvents("task")
        events.accept(chunkWithOwner("req-A", false), false)
        events.beginTurn("下一轮")
        assertNull(events.snapshot().ownerRequestId)
    }
}
