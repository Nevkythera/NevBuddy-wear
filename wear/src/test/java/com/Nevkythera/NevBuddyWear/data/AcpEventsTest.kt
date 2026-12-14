package com.Nevkythera.NevBuddyWear.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AcpEventsTest {
    @Test fun `questions preserve option values and use per-question answer types`() {
        val ask = parseAsk(JSONObject("""
            {"toolCallId":"tool-1","schema":{"questions":[
                {"id":"format","question":"Format?","options":[{"label":"Markdown","value":"md"}]},
                {"question":"Extras?","multiSelect":true,"options":["Summary","Details"]},
                {"question":"Anything else?"}
            ]}}
        """), rpcId = "rpc-1")!!
        val picks = mapOf(
            "format" to AskPick(listOf(ask.items.first().options.single())),
            "q-1" to AskPick(ask.items[1].options, custom = "Appendix")
        )
        assertEquals("tool-1", ask.requestId)
        assertEquals("rpc-1", ask.rpcId)
        val outcome = ask.rpcOutcome(picks).getJSONObject("outcome")
        assertEquals("submitted", outcome.getString("outcome"))
        val answers = outcome.getJSONObject("data").getJSONObject("answers")
        assertEquals("md", answers.getString("format"))
        assertEquals("""["Summary","Details","Appendix"]""", answers.getJSONArray("q-1").toString())
        assertFalse(answers.has("q-2"))
        assertEquals("cancelled", ask.rpcOutcome(null).getJSONObject("outcome").getString("outcome"))
    }

    @Test fun `permission questions can have options without question text or tool id`() {
        val ask = parseAsk(JSONObject("""
            {"options":[{"name":"Allow","kind":"allow_once","optionId":"allow-7"}]}
        """), rpcId = 27, permission = true)!!
        assertNull(ask.requestId)
        assertEquals(27, ask.rpcId)
        val picks = mapOf("q-0" to AskPick(ask.items.single().options))
        val outcome = ask.rpcOutcome(picks).getJSONObject("outcome")
        assertEquals("selected", outcome.getString("outcome"))
        assertEquals("allow-7", outcome.getString("optionId"))
    }

    @Test fun `replayed tool questions do not open a card and live duplicates cannot reopen an answered card`() {
        val event = JSONObject("""
            {"method":"session/update","params":{"update":{
                "sessionUpdate":"tool_call","toolCallId":"tool-1","toolName":"AskUserQuestion",
                "status":"pending","rawInput":{"questions":[{"question":"Format?","options":["Markdown"]}]}
            }}}
        """)
        val replay = AcpEvents("task")
        replay.accept(event, replaying = true)
        assertNull(replay.snapshot().ask)

        // 实时提问的常规生命周期不受影响。
        val live = AcpEvents("task")
        live.beginTurn("Write a report")
        assertTrue(live.accept(event, replaying = false))
        assertEquals(TaskStatus.BLOCKED, live.snapshot().status)
        val ask = live.snapshot().ask!!
        live.accept(status("running"), replaying = false)
        assertEquals(TaskStatus.BLOCKED, live.snapshot().status)
        live.resolveAsk(ask, "Markdown")
        assertEquals(ChatMessage(ChatRole.USER, "Markdown"), live.snapshot().messages.last())
        assertFalse(live.accept(event, replaying = false))
        assertNull(live.snapshot().ask)
        assertEquals(TaskStatus.WORKING, live.snapshot().status)
    }

    private fun chunk(kind: String, text: String, id: String = "task") = JSONObject()
        .put("method", "session/update")
        .put("params", JSONObject().put("sessionId", id).put("update", JSONObject()
            .put("sessionUpdate", kind).put("content", JSONObject().put("type", "text").put("text", text))))

    private fun status(state: String, nested: Boolean = false): JSONObject {
        val meta = if (nested) JSONObject().put("codebuddy.ai", JSONObject().put("status", state))
            else JSONObject().put("codebuddy.ai/status", state)
        return JSONObject().put("method", "session/update").put("params", JSONObject()
            .put("sessionId", "task").put("update", JSONObject()
                .put("sessionUpdate", "session_info_update").put("_meta", meta)))
    }

    @Test fun `replay beyond retain window keeps only latest whole turns`() {
        val events = AcpEvents("task")
        // 造 100 轮：每轮一条 USER + 一条 ASSISTANT。
        repeat(100) { i ->
            events.beginTurn("q$i")
            events.accept(chunk("agent_message_chunk", "a$i"), false)
        }
        val snap = events.snapshot()
        val userMsgs = snap.messages.filter { it.role == ChatRole.USER }
        // 上限 80 轮；完整的最后一轮 q99/a99 必在，最早的 q0 已被丢弃。
        assertEquals(AcpEvents.MAX_RETAINED_TURNS, userMsgs.size)
        assertEquals("q99", userMsgs.last().text)
        assertEquals("q20", userMsgs.first().text)
        assertTrue(snap.messages.none { it.role == ChatRole.USER && it.text == "q0" })
        // 每次 snapshot 都是被裁剪后的有界列表（最先的 USER 是 q20，说明整轮丢弃未切断）。
        assertEquals("a99", snap.messages.last().text)
    }

    @Test fun `progress counters stay monotonic across window trim`() {
        val events = AcpEvents("task")
        repeat(AcpEvents.MAX_RETAINED_TURNS + 20) { i ->
            events.beginTurn("q$i")
            events.accept(chunk("agent_message_chunk", "a$i"), false)
        }
        // 列表被裁剪到 80 轮，但累计计数仍报告完整的 100 轮 / 200 条，供进度显示。
        assertEquals(100, events.turnCount())
        assertEquals(200, events.messageCount())
        assertEquals(AcpEvents.MAX_RETAINED_TURNS, events.snapshot().messages.filter { it.role == ChatRole.USER }.size)
    }

    @Test fun `window never splits a turn and preserves long single message`() {
        val events = AcpEvents("task")
        repeat(AcpEvents.MAX_RETAINED_TURNS + 5) { i ->
            events.beginTurn("q$i")
            if (i == AcpEvents.MAX_RETAINED_TURNS + 4) {
                // 最后一轮的超长输出必须完整保留（窗口裁剪不影响正在输出的轮）。
                events.accept(chunk("agent_message_chunk", "文".repeat(5000)), false)
            } else {
                events.accept(chunk("agent_message_chunk", "a$i"), false)
            }
        }
        val snap = events.snapshot()
        assertEquals("文".repeat(5000), snap.messages.last().text)
        // 第一条必是 USER 锚点（整轮边界），不是半轮里的 ASSISTANT。
        assertEquals(ChatRole.USER, snap.messages.first().role)
    }

    @Test fun `thought and final output retain whitespace and more than 4000 characters`() {
        val events = AcpEvents("task")
        events.beginTurn("write a report")
        events.accept(chunk("agent_thought_chunk", "Checking sources"), false)
        events.accept(chunk("agent_message_chunk", "hello"), false)
        events.accept(chunk("agent_message_chunk", " "), false)
        events.accept(chunk("agent_message_chunk", "world\n" + "文".repeat(5000)), false)
        val messages = events.snapshot().messages
        assertEquals(ChatRole.THOUGHT, messages[1].role)
        assertEquals("hello world\n" + "文".repeat(5000), messages[2].text)
    }

    @Test fun `optimistic user message is not duplicated by split server echo`() {
        val events = AcpEvents("task")
        events.beginTurn("hello world")
        events.accept(chunk("user_message_chunk", "hello "), false)
        events.accept(chunk("user_message_chunk", "world"), false)
        events.accept(chunk("agent_message_chunk", "Hi"), false)
        assertEquals(listOf(ChatMessage(ChatRole.USER, "hello world"), ChatMessage(ChatRole.ASSISTANT, "Hi")), events.snapshot().messages)
    }

    @Test fun `hidden prompt context is filtered from live and replayed user messages`() {
        val text = "用 Kotlin 写个例子"
        val blocks = JSONArray()
            .put(JSONObject().put("type", "text").put("text", text))
            .put(JSONObject().put("type", "text").put("text", "<attachment_sandbox_paths>secret</attachment_sandbox_paths>")
                .put("_meta", JSONObject().put("codebuddy.ai/hiddenPromptContext", "attachment-sandbox-paths")))
        val message = chunk("user_message_chunk", text).apply {
            getJSONObject("params").getJSONObject("update").put("content", blocks)
        }

        val replay = AcpEvents("task")
        replay.accept(message, true)
        val live = AcpEvents("task")
        live.beginTurn(text)
        live.accept(message, false)

        val expected = listOf(ChatMessage(ChatRole.USER, text))
        assertEquals(expected, replay.snapshot().messages)
        assertEquals(expected, live.snapshot().messages)
    }

    @Test fun `repeated prompts on separate turns stay separate`() {
        val events = AcpEvents("task")
        repeat(2) {
            events.beginTurn("again")
            events.accept(chunk("user_message_chunk", "again"), false)
            events.accept(chunk("agent_message_chunk", "OK"), false)
            events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        }
        assertEquals(4, events.snapshot().messages.size)
    }

    @Test fun `history completion does not finish live turn`() {
        val events = AcpEvents("task")
        events.beginTurn("continue")
        events.accept(status("completed"), true)
        assertEquals(TaskStatus.WORKING, events.snapshot().status)
        events.accept(status("completed", nested = true), false)
        assertEquals(TaskStatus.DONE, events.snapshot().status)
    }

    @Test fun `prompt result completes without REST status and RPC errors fail visibly`() {
        val events = AcpEvents("task")
        events.beginTurn("question")
        events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        assertEquals(TaskStatus.DONE, events.snapshot().status)
        events.beginTurn("follow up")
        events.finishTurn(null, JSONObject().put("message", "quota exceeded"))
        assertEquals(TaskStatus.FAILED, events.snapshot().status)
        assertEquals("quota exceeded", events.snapshot().error)
        events.accept(JSONObject().put("method", "session/endTurn").put("params", JSONObject().put("sessionId", "task")), false)
        assertEquals(TaskStatus.FAILED, events.snapshot().status)
    }

    @Test fun `unrelated session updates are ignored`() {
        val events = AcpEvents("task")
        assertFalse(events.accept(chunk("agent_message_chunk", "other task", "other"), false))
        assertTrue(events.snapshot().messages.isEmpty())
    }

    private fun toolEvent(state: String, id: String = "t1") = JSONObject()
        .put("method", "session/update")
        .put("params", JSONObject().put("sessionId", "task").put("update", JSONObject()
            .put("sessionUpdate", "tool_call").put("toolCallId", id)
            .put("title", "run").put("status", state)))

    @Test fun `step failure marks failed, next step resets, end_turn completes`() {
        val events = AcpEvents("task")
        events.beginTurn("do it")
        events.accept(toolEvent("failed"), false)
        // 操作失败 → 判为执行失败
        assertEquals(TaskStatus.FAILED, events.snapshot().status)
        assertTrue(stepsFailed(events.snapshot().messages))

        // 执行下个步骤（新的正文分片）→ 重置失败态，红色消失
        events.accept(chunk("agent_message_chunk", "let me try another way"), false)
        assertEquals(TaskStatus.WORKING, events.snapshot().status)
        assertFalse(stepsFailed(events.snapshot().messages))

        // 对话完成 → 判任务完成，即便中途有过失败
        events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        assertEquals(TaskStatus.DONE, events.snapshot().status)
        assertFalse(stepsFailed(events.snapshot().messages))
    }

    @Test fun `failure without recovery then end_turn still completes`() {
        val events = AcpEvents("task")
        events.beginTurn("do it")
        events.accept(toolEvent("failed"), false)
        assertEquals(TaskStatus.FAILED, events.snapshot().status)
        // 没有后续步骤，直接 end_turn：对话完成优先判 DONE
        events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        assertEquals(TaskStatus.DONE, events.snapshot().status)
    }

    @Test fun `new tool call also resets a prior step failure`() {
        val events = AcpEvents("task")
        events.beginTurn("do it")
        events.accept(toolEvent("failed", "t1"), false)
        assertEquals(TaskStatus.FAILED, events.snapshot().status)
        events.accept(toolEvent("in_progress", "t2"), false)
        assertEquals(TaskStatus.WORKING, events.snapshot().status)
        assertFalse(stepsFailed(events.snapshot().messages))
    }

    @Test fun `ACP session ID can differ from console conversation ID`() {
        val events = AcpEvents("acp-session", "conversation")
        assertTrue(events.accept(chunk("agent_message_chunk", "answer", "acp-session"), false))
        assertTrue(events.accept(chunk("agent_message_chunk", "!", "conversation"), false))
        assertFalse(events.accept(chunk("agent_message_chunk", "unrelated", "other"), false))
        assertEquals("answer!", events.snapshot().messages.single().text)
    }

    @Test fun `endTurn and state updates finish tasks without polling`() {
        val events = AcpEvents("task")
        events.beginTurn("first")
        events.accept(JSONObject().put("method", "session/endTurn").put("params", JSONObject().put("sessionId", "task")), false)
        assertEquals(TaskStatus.DONE, events.snapshot().status)
        events.beginTurn("second")
        events.accept(JSONObject().put("method", "session/update").put("params", JSONObject()
            .put("sessionId", "task").put("update", JSONObject().put("sessionUpdate", "state_update")
                .put("currentState", "cancelled"))), false)
        assertEquals(TaskStatus.STOPPED, events.snapshot().status)
    }

    @Test fun `artifact create update and delete notifications retain metadata`() {
        val events = AcpEvents("task")
        fun artifact(event: String, name: String) = JSONObject().put("method", "extNotification")
            .put("params", JSONObject().put("method", "_codebuddy.ai/artifact").put("params", JSONObject()
                .put("sessionId", "task").put("event", event).put("artifact", JSONObject()
                    .put("uri", "agent://files/report.txt").put("title", name).put("mimeType", "text/plain"))))
        events.accept(artifact("created", "Draft"), false)
        events.accept(artifact("updated", "Report"), false)
        assertEquals(listOf(Artifact("Report", "agent://files/report.txt", "text/plain")), events.snapshot().files)
        events.accept(artifact("deleted", "Report"), false)
        assertTrue(events.snapshot().files.isEmpty())
    }

    @Test fun `tool updates revise the same progress entry and discover output links`() {
        val events = AcpEvents("task")
        fun tool(kind: String, state: String) = JSONObject().put("method", "session/update")
            .put("params", JSONObject().put("sessionId", "task").put("update", JSONObject()
                .put("sessionUpdate", kind).put("toolCallId", "tool1").put("title", "Write report")
                .put("status", state).put("content", JSONObject().put("type", "resource_link")
                    .put("name", "report.md").put("uri", "agent://files/report.md"))))
        events.accept(tool("tool_call", "in_progress"), false)
        events.accept(tool("tool_call_update", "completed"), false)
        assertEquals(1, events.snapshot().messages.size)
        assertEquals(ChatRole.TOOL, events.snapshot().messages.single().role)
        assertEquals("Write report\n✓", events.snapshot().messages.single().text)
        assertEquals("report.md", events.snapshot().files.single().name)
    }

    /** 真实 usage_update 帧：requestId 在嵌套 codebuddy.ai 里，credit 在按 requestId 索引的 requestCredits map 里。 */
    private fun usage(credit: Double, requestId: String, kind: String = "usage_update"): JSONObject {
        val meta = JSONObject()
            .put("codebuddy.ai", JSONObject().put("requestId", requestId))
            .put("codebuddy.ai/requestCredits", JSONObject().put(requestId, credit))
        return JSONObject().put("method", "session/update").put("params", JSONObject()
            .put("sessionId", "task").put("update", JSONObject()
                .put("sessionUpdate", kind).put("used", 100).put("size", 32768).put("_meta", meta)))
    }

    @Test fun `usage credits settle onto the latest assistant message on finish`() {
        val events = AcpEvents("task")
        events.beginTurn("hello")
        events.accept(chunk("agent_message_chunk", "answer"), false)
        assertTrue(events.accept(usage(1.5, "req-1"), false))
        // 同一请求重复通知（逐 token + 轮末汇总）取最新值，不应累加。
        events.accept(usage(1.75, "req-1"), false)
        // 实时流进行中不结算：必须等任务完成（finishTurn）才写入消耗。
        assertEquals(null, events.snapshot().messages.last().credits)
        events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        assertEquals(1.75, events.snapshot().messages.last().credits!!, 0.0001)
        // 另一请求独立计入，求和。
        events.beginTurn("again")
        events.accept(chunk("agent_message_chunk", "more"), false)
        events.accept(chunk("agent_message_chunk", "task").apply {
            getJSONObject("params").getJSONObject("update").put("_meta",
                JSONObject().put("codebuddy.ai", JSONObject().put("requestId", "req-2")))
        }, false)
        events.accept(usage(0.25, "req-2"), false)
        assertEquals(null, events.snapshot().messages.last().credits)
        events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        assertEquals(0.25, events.snapshot().messages.last().credits!!, 0.0001)
    }

    @Test fun `zero credit is settled on finish so free-tier usage still displays`() {
        val events = AcpEvents("task")
        events.beginTurn("hello")
        events.accept(chunk("agent_message_chunk", "answer"), false)
        events.accept(usage(0.0, "req-free"), false)
        assertEquals(null, events.snapshot().messages.last().credits)
        events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        // 限免 credit=0 也要写入，供 UI 显示「已消耗 0.00」。
        assertEquals(0.0, events.snapshot().messages.last().credits!!, 0.0001)
    }

    @Test fun `credit frame arriving after completion is still settled`() {
        val events = AcpEvents("task")
        events.beginTurn("hello")
        events.accept(chunk("agent_message_chunk", "answer"), false)
        // 完成信号先到（结算时还没有 credit，消息 credits 仍为 null）。
        events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        assertEquals(null, events.snapshot().messages.last().credits)
        // 轮末汇总 credit 帧晚到：完成标记已置，应立即补结算。
        events.accept(usage(2.0, "late-req"), false)
        assertEquals(2.0, events.snapshot().messages.last().credits!!, 0.0001)
    }

    @Test fun `credits are isolated per turn and survive replay`() {
        val events = AcpEvents("task")
        // 回放第一轮：无 beginTurn，靠 user_message_chunk 建立锚点。
        events.accept(chunk("user_message_chunk", "q1"), true)
        events.accept(chunk("agent_message_chunk", "a1"), true)
        events.accept(usage(3.0, "r1"), true)
        // 回放第二轮开始：结算上一轮后清空。
        events.accept(chunk("user_message_chunk", "q2"), true)
        events.accept(chunk("agent_message_chunk", "a2"), true)
        events.accept(usage(4.0, "r2"), true)
        val assistant = events.snapshot().messages.filter { it.role == ChatRole.ASSISTANT }
        assertEquals(2, assistant.size)
        assertEquals(3.0, assistant[0].credits!!, 0.0001)
        assertEquals(4.0, assistant[1].credits!!, 0.0001)
    }

    @Test fun `requestCredits map is recognized when usage credit is absent`() {
        val events = AcpEvents("task")
        events.beginTurn("hi")
        events.accept(chunk("agent_message_chunk", "ok"), false)
        val meta = JSONObject().put("codebuddy.ai/requestId", "m-1")
            .put("codebuddy.ai/requestCredits", JSONObject().put("m-1", 2.5))
        val frame = JSONObject().put("method", "session/update").put("params", JSONObject()
            .put("sessionId", "task").put("update", JSONObject()
                .put("sessionUpdate", "usage_update").put("_meta", meta)))
        assertTrue(events.accept(frame, false))
        assertEquals(null, events.snapshot().messages.last().credits)
        events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        assertEquals(2.5, events.snapshot().messages.last().credits!!, 0.0001)
    }

    @Test fun `session_total usage is ignored so a free turn never shows conversation-wide credits`() {
        // 官方前端明确丢弃 usageScope=session_total 的会话累计帧。旧实现不判断，
        // 把整会话最贵的一次消耗算进当前免费小任务——这是本次修复的核心 bug。
        val events = AcpEvents("task")
        events.beginTurn("free small task")
        events.accept(chunk("agent_message_chunk", "answer"), false)
        val frame = usage(88.88, "session-agg")
        frame.getJSONObject("params").getJSONObject("update").put("usageScope", "session_total")
        assertTrue(events.accept(frame, false))
        events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        assertNull(events.snapshot().messages.last().credits)
    }

    @Test fun `requestCredits never falls back to max when request id is absent`() {
        // 同一 usage_update 帧的 requestCredits map 里混着历史多笔消耗（会话级字典），
        // 但当前帧没有可匹配的 requestId——必须放弃，不能取 max 把最贵的一笔串到本轮。
        val events = AcpEvents("task")
        events.beginTurn("hi")
        events.accept(chunk("agent_message_chunk", "ok"), false)
        val meta = JSONObject().put("codebuddy.ai/requestCredits", JSONObject()
            .put("hist-1", 12.0).put("hist-2", 88.0))
        val frame = JSONObject().put("method", "session/update").put("params", JSONObject()
            .put("sessionId", "task").put("update", JSONObject()
                .put("sessionUpdate", "usage_update").put("_meta", meta)))
        assertTrue(events.accept(frame, false))
        events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        assertNull(events.snapshot().messages.last().credits)
    }

    @Test fun `requestCredits matches only the exact request id among many`() {
        // map 里有多笔消耗，只取当前 requestId 对应的那笔；0（限免）同样有效。
        val events = AcpEvents("task")
        events.beginTurn("hi")
        events.accept(chunk("agent_message_chunk", "ok"), false)
        val meta = JSONObject().put("codebuddy.ai", JSONObject().put("requestId", "cur"))
            .put("codebuddy.ai/requestCredits", JSONObject()
                .put("hist-1", 12.0).put("cur", 0.0).put("hist-2", 88.0))
        val frame = JSONObject().put("method", "session/update").put("params", JSONObject()
            .put("sessionId", "task").put("update", JSONObject()
                .put("sessionUpdate", "usage_update").put("_meta", meta)))
        assertTrue(events.accept(frame, false))
        events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        assertEquals(0.0, events.snapshot().messages.last().credits!!, 0.0001)
    }

    @Test fun `cost amount is accepted only for credit currency`() {
        // 官方 Q8r：currency 为空或 "credit" 才认作积分；"CNY" 等金额币种要忽略。
        val events = AcpEvents("task")
        events.beginTurn("hi")
        events.accept(chunk("agent_message_chunk", "ok"), false)
        fun costFrame(amount: Double, currency: String?) = JSONObject()
            .put("method", "session/update").put("params", JSONObject()
                .put("sessionId", "task").put("update", JSONObject()
                    .put("sessionUpdate", "usage_update")
                    .put("cost", JSONObject().put("amount", amount).apply {
                        if (currency != null) put("currency", currency)
                    })
                    .put("_meta", JSONObject().put("codebuddy.ai", JSONObject().put("requestId", "c")))))
        events.accept(costFrame(50.0, "CNY"), false) // 金额，忽略
        events.accept(costFrame(1.25, "credit"), false)
        events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        assertEquals(1.25, events.snapshot().messages.last().credits!!, 0.0001)
    }

    @Test fun `historic usage credit on assistant chunk is recognized during replay`() {
        // 早期历史帧：credit 随 assistant 消息下发在 _meta.usage.credit，不在 requestCredits map。
        // 这正是「早些时候的对话不显示积分」的场景——必须能解析。
        val events = AcpEvents("task")
        events.accept(chunk("user_message_chunk", "q1"), true)
        val answer = chunk("agent_message_chunk", "a1").apply {
            getJSONObject("params").getJSONObject("update").put("_meta",
                JSONObject().put("codebuddy.ai", JSONObject().put("requestId", "old-1"))
                    .put("usage", JSONObject().put("credit", 4.2)))
        }
        assertTrue(events.accept(answer, true))
        val assistant = events.snapshot().messages.last { it.role == ChatRole.ASSISTANT }
        assertEquals(4.2, assistant.credits!!, 0.0001)
    }

    @Test fun `historic rawResponse credit and extra credit are recognized during replay`() {
        val events = AcpEvents("task")
        events.accept(chunk("user_message_chunk", "q1"), true)
        val answer = chunk("agent_message_chunk", "a1").apply {
            getJSONObject("params").getJSONObject("update").put("_meta",
                JSONObject().put("codebuddy.ai", JSONObject()
                    .put("requestId", "old-2")
                    .put("rawResponse", JSONObject().put("credit", 7.5))))
        }
        assertTrue(events.accept(answer, true))
        assertEquals(7.5, events.snapshot().messages.last { it.role == ChatRole.ASSISTANT }.credits!!, 0.0001)
    }

    @Test fun `session_total frame is ignored even when it carries usage credit`() {
        // 会话累计帧即使带 usage.credit 也不能算进本轮（免费小任务误算 bug 的回归保护）。
        val events = AcpEvents("task")
        events.accept(chunk("user_message_chunk", "q1"), true)
        val frame = chunk("agent_message_chunk", "a1").apply {
            getJSONObject("params").getJSONObject("update").put("usageScope", "session_total")
                .put("_meta", JSONObject().put("usage", JSONObject().put("credit", 999.0)))
        }
        assertTrue(events.accept(frame, true))
        assertNull(events.snapshot().messages.last { it.role == ChatRole.ASSISTANT }.credits)
    }

    @Test fun `requestCredits wins over usage credit and no max fallback regression`() {
        // 权威 requestCredits 精确值优先于 usage.credit；且 map 匹配不到时不用 max 兜底。
        val events = AcpEvents("task")
        events.beginTurn("hi")
        events.accept(chunk("agent_message_chunk", "ok"), false)
        val meta = JSONObject()
            .put("codebuddy.ai", JSONObject().put("requestId", "cur"))
            .put("codebuddy.ai/requestCredits", JSONObject().put("cur", 1.0).put("expensive", 100.0))
            .put("usage", JSONObject().put("credit", 2.0))
        val frame = JSONObject().put("method", "session/update").put("params", JSONObject()
            .put("sessionId", "task").put("update", JSONObject()
                .put("sessionUpdate", "usage_update").put("_meta", meta)))
        events.accept(frame, false)
        events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        assertEquals(1.0, events.snapshot().messages.last().credits!!, 0.0001)
    }

    @Test fun `nested requestId is preferred over flat key`() {
        val events = AcpEvents("task")
        events.beginTurn("hi")
        events.accept(chunk("agent_message_chunk", "ok"), false)
        val meta = JSONObject()
            .put("codebuddy.ai", JSONObject().put("requestId", "nested"))
            .put("codebuddy.ai/requestId", "flat")
            .put("codebuddy.ai/requestCredits", JSONObject().put("nested", 3.0).put("flat", 99.0))
        val frame = JSONObject().put("method", "session/update").put("params", JSONObject()
            .put("sessionId", "task").put("update", JSONObject()
                .put("sessionUpdate", "usage_update").put("_meta", meta)))
        assertTrue(events.accept(frame, false))
        events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        assertEquals(3.0, events.snapshot().messages.last().credits!!, 0.0001)
    }

    @Test fun `credit is attributed to the assistant message with matching requestId`() {
        // 同一轮里两段助手正文被工具调用打断成两条独立消息、各有 requestId：
        // credit 必须精确落到各自那条，而不是统统写到最后一条（旧实现「只有最近一条显示」根因）。
        val events = AcpEvents("task")
        events.beginTurn("hi")
        val first = chunk("agent_message_chunk", "第一段").apply {
            getJSONObject("params").getJSONObject("update").put("_meta",
                JSONObject().put("codebuddy.ai", JSONObject().put("requestId", "req-A")))
        }
        events.accept(first, false)
        // tool_call 打断 boundary，使下一段正文成为新消息。
        events.accept(chunk("tool_call", "").apply {
            getJSONObject("params").getJSONObject("update")
                .put("toolCallId", "t1").put("title", "run")
        }, false)
        val second = chunk("agent_message_chunk", "第二段").apply {
            getJSONObject("params").getJSONObject("update").put("_meta",
                JSONObject().put("codebuddy.ai", JSONObject().put("requestId", "req-B")))
        }
        events.accept(second, false)
        events.accept(usage(2.0, "req-A"), false)
        events.accept(usage(5.0, "req-B"), false)
        events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        val assistant = events.snapshot().messages.filter { it.role == ChatRole.ASSISTANT }
        assertEquals(2, assistant.size)
        assertEquals(2.0, assistant[0].credits!!, 0.0001)
        assertEquals(5.0, assistant[1].credits!!, 0.0001)
    }

    @Test fun `live credit settles even when message level requestId differs from billing requestId`() {
        // 回归保护「积分全部不显示」：真实流里 assistant 消息 chunk 的 requestId（内容级）
        // 与 usage 帧的 requestId（billing/root 级）不是同一个 id。旧实现加了「credit 帧
        // requestId 必须在当前轮 assistant 集合里」的校验，导致正常 credit 被全部丢弃。
        // 对齐官方 handleUsageUpdate：按 credit 帧自身 requestId 取值，精确匹配不到就落到
        // 当前轮最后一条 assistant。这里两者 id 不同，credit 仍必须显示。
        val events = AcpEvents("task")
        events.beginTurn("free model")
        val answer = chunk("agent_message_chunk", "ok").apply {
            getJSONObject("params").getJSONObject("update").put("_meta",
                JSONObject().put("codebuddy.ai", JSONObject().put("requestId", "msg-level-id")))
        }
        events.accept(answer, false)
        // credit 帧用另一个 billing 级 id 携带消耗，限免 0 也要显示。
        events.accept(usage(0.0, "billing-level-id"), false)
        events.finishTurn(JSONObject().put("stopReason", "end_turn"))
        assertEquals(0.0, events.snapshot().messages.last().credits!!, 0.0001)

        // 非 0 值同样要落到当前轮 assistant，不因 id 不一致而丢失。
        val events2 = AcpEvents("task")
        events2.beginTurn("paid model")
        events2.accept(answer, false)
        events2.accept(usage(2.5, "billing-level-id"), false)
        events2.finishTurn(JSONObject().put("stopReason", "end_turn"))
        assertEquals(2.5, events2.snapshot().messages.last().credits!!, 0.0001)
    }

    @Test fun `replay attributes each turn credit to its own assistant by requestId`() {
        // 回放：两轮各有 requestId，credit 帧精确归属，即便顺序交错也不会串到最近一条。
        val events = AcpEvents("task")
        events.accept(chunk("user_message_chunk", "q1"), true)
        val a1 = chunk("agent_message_chunk", "a1").apply {
            getJSONObject("params").getJSONObject("update").put("_meta",
                JSONObject().put("codebuddy.ai", JSONObject().put("requestId", "r1")))
        }
        events.accept(a1, true)
        events.accept(usage(3.0, "r1"), true)
        events.accept(chunk("user_message_chunk", "q2"), true)
        val a2 = chunk("agent_message_chunk", "a2").apply {
            getJSONObject("params").getJSONObject("update").put("_meta",
                JSONObject().put("codebuddy.ai", JSONObject().put("requestId", "r2")))
        }
        events.accept(a2, true)
        events.accept(usage(4.0, "r2"), true)
        val assistant = events.snapshot().messages.filter { it.role == ChatRole.ASSISTANT }
        assertEquals(2, assistant.size)
        assertEquals("r1", assistant[0].requestId)
        assertEquals("r2", assistant[1].requestId)
        assertEquals(3.0, assistant[0].credits!!, 0.0001)
        assertEquals(4.0, assistant[1].credits!!, 0.0001)
    }

    @Test fun `SSE handles comments multiline data and trailing frames`() {
        val frames = mutableListOf<String>()
        val input = ": keepalive\r\n\r\nevent: message\r\ndata: {\r\ndata: \"id\":1}\r\n\r\ndata: {\"id\":2}"
        readSse(input.reader().buffered(), frames::add)
        assertEquals(listOf("{\n\"id\":1}", "{\"id\":2}"), frames)
    }
}
