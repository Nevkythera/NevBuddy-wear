package com.Nevkythera.NevBuddyWear.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader

/** SSE frames may contain several data lines, comments, and empty keepalive frames. */
internal fun readSse(reader: BufferedReader, receive: (String) -> Unit) {
    val data = StringBuilder()
    fun flush() {
        if (data.isNotEmpty()) {
            receive(data.toString())
            data.setLength(0)
        }
    }
    while (true) {
        val line = reader.readLine() ?: break
        if (line.isEmpty()) flush()
        else if (line.startsWith("data:")) {
            if (data.isNotEmpty()) data.append('\n')
            data.append(line.substring(5).removePrefix(" "))
        }
    }
    flush()
}

internal data class AcpSnapshot(
    val messages: List<ChatMessage>,
    val files: List<Artifact>,
    val status: TaskStatus? = null,
    val error: String? = null,
    val ask: AskQuestion? = null
)

/**
 * A reducer shared by history replay and the live stream; never exposes mutable buffers.
 *
 * 【OOM 防护】messages 是滑动窗口：最多保留 [MAX_RETAINED_TURNS] 轮（按 USER 锚点计）。
 * 长会话全量回放 + 长工具输出会让无上限累积的列表在每次 snapshot() 整份复制时
 * （ArrayList.addAll → Arrays.copyOf 分配上百 MB）触发 OOM。这里在写入端就把列表
 * 限制在窗口内，且窗口与用户的 historyTurns（纯渲染设置）解耦——它是内存安全硬上限。
 * 裁剪按「整轮」进行，绝不切断正在输出的一轮，并同步重映射 toolIndices。
 */
internal class AcpEvents(private val sessionId: String, private val conversationId: String = sessionId) {
    companion object {
        /**
         * 内存里最多保留的对话轮数（一轮 = 一条 USER 锚点）。超出即丢弃最早的整轮。
         * 取 80 是安全上限：用户渲染窗口（2/5/10/15）与「全部」在绝大多数真实会话（<80 轮）
         * 下完全不受影响；只有病态长会话（上百轮 + 长工具输出）才触发裁剪，从而杜绝 OOM。
         */
        const val MAX_RETAINED_TURNS = 80
    }
    /**
     * 宽松会话过滤：JSONL 历史快照里的帧带的是 ACP sessionId，播种阶段尚未绑定连接、
     * 无从得知该 id，故对播种 reducer 关闭 sessionId 归属检查（文件本身就是该会话的）。
     * 仅 [seedFromJsonl] 期间为 true，实时流的 reducer 恒为 false。
     */
    @Volatile private var lenientSession = false

    private val messages = mutableListOf<ChatMessage>()
    private val files = linkedMapOf<String, Artifact>()
    private var status: TaskStatus? = null
    private var error: String? = null
    private var ask: AskQuestion? = null
    private val resolvedAsks = mutableSetOf<String>()
    private val answeredRpcIds = mutableSetOf<Any>()
    private var boundary = true
    private var expectedUserEcho: String? = null
    private val toolIndices = mutableMapOf<String, Int>()
    /**
     * 当前轮已收到的积分消耗，按 requestId 去重（同一请求的 usage 通知会多次到达、取最新值）。
     * 新 USER 锚点出现时清空，结算到该轮最后一条 ASSISTANT 消息。
     */
    private val turnCredits = mutableMapOf<String, Double>()
    /** 当前轮是否已收到任务完成信号；完成后到达的 credit 帧也要立即结算。 */
    private var turnFinished = false
    /** 累计收到/归约的消息与轮数（单调递增，不受窗口裁剪影响）——供回放进度显示。 */
    private var totalMessageCount = 0
    private var totalTurnCount = 0

    @Synchronized fun snapshot(): AcpSnapshot {
        // 发布快照前先做窗口裁剪：保证每次 toList() 复制的都是有上限的列表，
        // 从根源上消除长会话流式输出时 ArrayList.addAll 分配上百 MB 的 OOM。
        trimToWindow()
        return AcpSnapshot(messages.toList(), files.values.toList(), status, error, ask)
    }

    /**
     * 滑动窗口裁剪：保留最近 [MAX_RETAINED_TURNS] 轮，丢弃更早的整轮。
     *
     * 必须在持有 this 锁时调用。裁剪点取某一轮的 USER 锚点索引：从后往前数到第
     * (MAX_RETAINED_TURNS+1) 个 USER，其索引即为丢弃起点——这样绝不切断任何一轮。
     * 若窗口内不足 (MAX+1) 轮则不动。丢弃后同步把所有 toolIndices 减去偏移，
     * 落在被丢弃区间的工具条目直接移除（那些轮的产物仍在 files 里，仅进度条目失效）。
     *
     * @return 实际丢弃的消息条数（0 表示未触发）。
     */
    private fun trimToWindow(): Int {
        if (MAX_RETAINED_TURNS <= 0) return 0
        // 从后往前数 USER 锚点，第 MAX 个就是「要保留的最早一轮」的起点，
        // 丢弃它之前的整轮。不足 MAX 轮时 userSeen 到不了 MAX，不动。
        var userSeen = 0
        var keepFrom = -1
        for (i in messages.indices.reversed()) {
            if (messages[i].role == ChatRole.USER) {
                userSeen++
                if (userSeen == MAX_RETAINED_TURNS) { keepFrom = i; break }
            }
        }
        if (keepFrom <= 0) return 0
        repeat(keepFrom) { messages.removeAt(0) }
        // 重映射工具进度索引。
        val it = toolIndices.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            val shifted = e.value - keepFrom
            if (shifted < 0) it.remove() else e.setValue(shifted)
        }
        // ask 若引用了被丢弃的轮，其 messageIndex 由 UI 侧在回答时按当前列表重算，
        // 这里只需保证列表本身是一整轮的边界。
        return keepFrom
    }

    /**
     * 回放已收到的消息条数（对齐 CloudBuddy reducer.messageCount 的「已收到 N 条」语义）。
     * 单调递增的累计值，不受滑动窗口裁剪影响——否则进度条会在裁剪后倒退/停滞。
     */
    @Synchronized fun messageCount(): Int = totalMessageCount

    /** 已收到的对话轮数（一轮 = 一条 USER 提问锚点），用于加载动画的「已同步 X / Y 轮」。 */
    @Synchronized fun turnCount(): Int = totalTurnCount

    /**
     * 用 CA2 JSONL 历史快照「播种」reducer：逐帧按回放语义归约，只累积消息与产物，
     * 不触发任何 status/ask 变更（replaying=true 故 ACP 里的状态事件被过滤）。
     *
     * 这是官方「直下历史 + session/resume 绑定活会话」的核心：历史从 JSONL 秒级拿到，
     * ACP 连接只负责后续实时流，不再走 session/load 从头回放。
     *
     * @return 归约出的消息条数。
     */
    @Synchronized fun seedFromJsonl(frames: List<JSONObject>): Int {
        lenientSession = true
        try {
            for (frame in frames) accept(frame, replaying = true)
        } finally {
            lenientSession = false
        }
        return messages.size
    }

    /** 清空播种的历史：resume 失败回退 session/load 前调用，避免两份历史重复。 */
    @Synchronized fun reset() {
        messages.clear()
        files.clear()
        status = null
        error = null
        ask = null
        resolvedAsks.clear()
        answeredRpcIds.clear()
        toolIndices.clear()
        turnCredits.clear()
        turnFinished = false
        boundary = true
        expectedUserEcho = null
        totalMessageCount = 0
        totalTurnCount = 0
    }

    /** 把数字型 JSON 值安全转成 Double。 */
    private fun num(value: Any?): Double? = when (value) {
        is Number -> value.toDouble().takeIf { it.isFinite() }
        is String -> value.toDoubleOrNull()?.takeIf { it.isFinite() }
        else -> null
    }

    /**
     * 从一条 ACP 更新的 _meta 中提取本请求的积分消耗，语义严格对齐官方 web 前端：
     *  1. usageScope == "session_total" 是会话级累计帧，直接丢弃——它包含整个会话的消耗，
     *     若算进当前轮，免费小任务就会显示会话里最贵的一次消耗（已复现的 bug）。
     *  2. requestId 优先取嵌套 _meta["codebuddy.ai"].requestId，兼容扁平 key / messageId；
     *     轮次隔离由 beginTurn/回放 USER 锚点保证，requestId 仅用于轮内多请求去重。
     *  3. snapshotCredit：_meta["codebuddy.ai/requestCredits"][requestId] 精确匹配 → 覆盖
     *     （同一请求多次通知取最新值）；官方在匹配不到时直接放弃，绝不会退而取 map 里的
     *     最大值——那同样会把历史最贵的一次消耗串到本轮。
     *  4. deltaCredit：update.cost.amount，仅当 currency 为空或 "credit" 时按增量累加；
     *     "CNY" 等非 credit 币种是金额而非积分，必须忽略。
     * 限免时 credit 为 0 是有效值，必须记录以显示「已消耗 0.00」，仅拒绝负数。
     */
    private fun collectCredit(update: JSONObject, meta: JSONObject?, replaying: Boolean) {
        if (meta == null) return
        if (update.optString("usageScope").equals("session_total", ignoreCase = true)) return

        val cb = meta.optJSONObject("codebuddy.ai")
        val requestId = cb?.optString("requestId")?.takeIf { it.isNotBlank() }
            ?: meta.optString("codebuddy.ai/requestId").takeIf { it.isNotBlank() }
            ?: cb?.optString("messageId")?.takeIf { it.isNotBlank() }
            ?: meta.optString("codebuddy.ai/messageId").takeIf { it.isNotBlank() }
            ?: update.optString("requestId").takeIf { it.isNotBlank() }
            ?: "turn" // 轮次隔离由 beginTurn/回放 USER 锚点保证；此处仅作轮内去重键

        var recorded = false
        // 3) snapshotCredit：只按 requestId 精确匹配，匹配不到就放弃（不取 max、不猜）。
        val creditsMap = meta.optJSONObject("codebuddy.ai/requestCredits") ?: cb?.optJSONObject("requestCredits")
        val snapshot = creditsMap?.opt(requestId)?.let(::num)
        if (snapshot != null && snapshot >= 0.0) {
            turnCredits[requestId] = snapshot
            recorded = true
        } else {
            // 4) deltaCredit：cost.amount 仅接受 credit 币种，按增量累加。
            val cost = update.optJSONObject("cost")
            val currency = cost?.optString("currency").orEmpty()
            if (cost != null && (currency.isBlank() || currency.equals("credit", ignoreCase = true))) {
                val delta = num(cost.opt("amount"))
                if (delta != null && delta >= 0.0) {
                    turnCredits[requestId] = (turnCredits[requestId] ?: 0.0) + delta
                    recorded = true
                }
            }
        }
        if (!recorded) return
        // 实时流进行中只累加，等任务完成信号（finishTurn / 终态）再结算，避免边输出边显示。
        // 回放帧都是已完成的历史（turnFinished 视为 true），即时结算不会「提前显示」；
        // 若 credit 帧晚于完成信号到达，也要立即补结算，否则最终消耗会丢失。
        if (replaying || turnFinished) settleCredits()
    }

    /** 把当前轮累计消耗写到该轮最后一条 ASSISTANT 消息（重复调用幂等）。 */
    private fun settleCredits() {
        if (turnCredits.isEmpty()) return
        val total = turnCredits.values.sum()
        // 限免时 total 可能为 0，仍要写入消息（UI 以 credits != null 判断是否显示）。
        val index = messages.indexOfLast { it.role == ChatRole.ASSISTANT }
        if (index >= 0 && messages[index].credits != total) {
            messages[index] = messages[index].copy(credits = total)
        }
    }

    /** 新的一轮开始：先结算上一轮，再清空累计与完成标记。 */
    private fun beginNewTurnCredits() {
        settleCredits()
        turnCredits.clear()
        turnFinished = false
    }

    /** 任务完成信号：标记本轮已结束并立即结算当前累计的消耗。 */
    private fun markTurnFinished() {
        turnFinished = true
        settleCredits()
    }

    @Synchronized fun beginTurn(text: String) {
        beginNewTurnCredits()
        status = TaskStatus.WORKING
        error = null
        ask = null
        resolvedAsks.clear()
        answeredRpcIds.clear()
        messages += ChatMessage(ChatRole.USER, text)
        totalMessageCount++
        totalTurnCount++
        expectedUserEcho = text
        boundary = true
        trimToWindow()
    }

    @Synchronized fun finishTurn(result: JSONObject?, failure: JSONObject? = null) {
        markTurnFinished()
        if (failure != null) {
            status = TaskStatus.FAILED
            error = failure.optString("message").ifBlank { "云端执行失败" }
        } else if (result?.has("stopReason") == true) {
            if (result.optString("stopReason") == "end_turn" &&
                status in setOf(TaskStatus.FAILED, TaskStatus.STOPPED)) return
            status = when (result.optString("stopReason")) {
                "cancelled", "canceled" -> TaskStatus.STOPPED
                "refusal" -> TaskStatus.FAILED
                else -> TaskStatus.DONE
            }
        }
        if (status in setOf(TaskStatus.DONE, TaskStatus.FAILED, TaskStatus.STOPPED)) ask = null
        boundary = true
    }

    @Synchronized fun showAsk(question: AskQuestion): Boolean {
        if (question.requestId in resolvedAsks || question.rpcId in answeredRpcIds) return false
        if (ask?.rpcId != null && question.rpcId == null) return false
        ask = question
        status = TaskStatus.BLOCKED
        boundary = true
        return true
    }

    @Synchronized fun resolveAsk(question: AskQuestion, answer: String, messageIndex: Int = messages.size) {
        question.requestId?.let(resolvedAsks::add)
        question.rpcId?.let(answeredRpcIds::add)
        if (ask == question) ask = null
        if (ask == null && status == TaskStatus.BLOCKED) status = TaskStatus.WORKING
        if (answer.isNotBlank()) {
            val index = messageIndex.coerceAtMost(messages.size)
            if (index == messages.size) boundary = true
            messages.add(index, ChatMessage(ChatRole.USER, answer))
            totalMessageCount++
            toolIndices.replaceAll { _, position -> if (position >= index) position + 1 else position }
            trimToWindow()
        }
    }

    private fun updateStatus(next: TaskStatus?) {
        when (next) {
            TaskStatus.DONE, TaskStatus.FAILED, TaskStatus.STOPPED -> {
                ask = null
                status = next
                // 任务进入终态即结算本轮消耗：完成信号可能由 session_info_update / state_update
                // 传来而非 prompt RPC 响应，这里兜底保证「任务完成才显示」且不漏结算。
                markTurnFinished()
            }
            null -> Unit
            else -> if (ask == null) status = next
        }
    }

    @Synchronized fun accept(root: JSONObject, replaying: Boolean): Boolean {
        var method = root.optString("method")
        var params = root.optJSONObject("params") ?: return false
        if (method == "extNotification") {
            method = params.optString("method")
            params = params.optJSONObject("params") ?: return false
        }
        val target = params.optString("sessionId")
        if (!lenientSession && target.isNotBlank() && target != sessionId && target != conversationId) return false
        if (method == "session/endTurn") {
            if (!replaying) finishTurn(JSONObject().put("stopReason", params.optString("stopReason").ifBlank { "end_turn" }))
            return true
        }
        if (method == ACP_QUESTION) return !replaying && parseAsk(params)?.let(::showAsk) == true
        if (method == "_codebuddy.ai/artifact") {
            val artifact = params.optJSONObject("artifact") ?: return false
            val uri = artifact.optString("uri")
            if (uri.isBlank()) return false
            if (params.optString("event") == "deleted") files.remove(uri)
            else files[uri] = artifactOf(artifact, uri).let {
                it.copy(downloadUrl = it.downloadUrl ?: params.optString("url").takeIf { url -> url.isNotBlank() })
            }
            return true
        }
        if (method != "session/update" && method != "sessionUpdate") return false
        val update = params.optJSONObject("update") ?: return false
        val kind = update.optString("sessionUpdate")
        val meta = update.optJSONObject("_meta")
        val cb = meta?.optJSONObject("codebuddy.ai")
        val history = replaying || meta?.optString("codebuddy.ai/mode") == "history" ||
            cb?.optString("mode") == "history"
        if (meta?.optBoolean("codebuddy.ai/isSubAgent") == true || cb?.optBoolean("isSubAgent") == true) return false
        // 采集本帧携带的积分消耗（usage_update / *_message_chunk 的 _meta 都可能带）。
        collectCredit(update, meta, replaying)
        val role = when (kind) {
            "user_message_chunk" -> ChatRole.USER
            "agent_message_chunk", "assistant_message_chunk" -> ChatRole.ASSISTANT
            "agent_thought_chunk" -> ChatRole.THOUGHT
            else -> null
        }
        if (role != null) {
            val content = update.opt("content")
            collectLinks(content)
            val text = textOf(content, hidePromptContext = role == ChatRole.USER)
            if (role == ChatRole.USER && expectedUserEcho != null) {
                val remaining = expectedUserEcho!!
                if (remaining.startsWith(text)) {
                    expectedUserEcho = remaining.removePrefix(text).takeIf { it.isNotEmpty() }
                    return true
                }
                expectedUserEcho = null
            }
            // Whitespace-only chunks are significant between words.
            if (text.isNotEmpty()) {
                val last = messages.lastOrNull()
                if (!boundary && last?.role == role) {
                    messages[messages.lastIndex] = last.copy(text = last.text + text)
                } else {
                    // 回放路径没有 beginTurn：遇到新的 USER 锚点时在这里结算上一轮并清空。
                    if (role == ChatRole.USER) beginNewTurnCredits()
                    messages += ChatMessage(role, text)
                    totalMessageCount++
                    if (role == ChatRole.USER) totalTurnCount++
                    // 新消息追加后才可能越过窗口上限（同轮 text 追加不增加轮数，无需裁剪）。
                    trimToWindow()
                }
                // 回放里 credit 帧可能早于助手文本到达，文本落地后再结算一次（幂等）。
                // 实时流不做这一步：消耗只在 finishTurn（任务完成）时结算，避免边输出边显示。
                if (role == ChatRole.ASSISTANT && replaying) settleCredits()
                boundary = false
            }
            return true
        }
        // 用量通知已被 collectCredit 消费：标记为已处理，避免上层当作无关帧。
        if (kind == "usage_update") return true
        if (kind == "session_info_update") {
            val state = meta?.optString("codebuddy.ai/status")?.takeIf { it.isNotBlank() }
                ?: cb?.optString("status")
            if (!history && meta?.optBoolean("codebuddy.ai/isSnapshot") != true && cb?.optBoolean("isSnapshot") != true) {
                updateStatus(state?.let(TaskStates::parse))
            }
            if (state == "completed") boundary = true
            return true
        }
        if (kind == "state_update") {
            if (!history) updateStatus(TaskStates.parse(update.optString("currentState")))
            boundary = true
            return true
        }
        // File links may also arrive in completed tool output, before the final answer.
        if (kind == "tool_call" || kind == "tool_call_update") {
            collectLinks(update.opt("content"))
            val id = update.optString("toolCallId")
            val title = update.optString("title").ifBlank { update.optString("toolName") }
            val toolStatus = update.optString("status")
            val toolName = update.optString("toolName").ifBlank { update.optString("name") }.ifBlank { title }
            val finished = toolStatus in setOf("completed", "failed", "executed", "cancelled", "canceled")
            if (!history && toolName.filter(Char::isLetterOrDigit).equals("AskUserQuestion", ignoreCase = true) && !finished) {
                val input = update.optJSONObject("rawInput") ?: update.optJSONObject("args")
                val question = input?.let { parseAsk(it) }
                if (question != null) return showAsk(question.copy(requestId = id.ifBlank { question.requestId }))
            }
            if (!history && finished && id.isNotBlank() && ask?.requestId == id) {
                ask?.let { resolveAsk(it, "") }
            }
            val index = toolIndices[id]
            val previous = index?.let { messages[it].text.substringBefore('\n') }
            if (title.isNotBlank() || previous != null) {
                val label = title.ifBlank { previous.orEmpty() }
                val indicator = when (toolStatus) {
                    "completed" -> "✓"
                    "failed" -> "✕"
                    "pending", "in_progress" -> "…"
                    else -> ""
                }
                val message = ChatMessage(ChatRole.TOOL, label + if (indicator.isBlank()) "" else "\n$indicator")
                if (index != null) messages[index] = message
                else {
                    if (id.isNotBlank()) toolIndices[id] = messages.size
                    messages += message
                    totalMessageCount++
                    trimToWindow()
                }
                boundary = true
            }
            return true
        }
        return false
    }

    private fun collectLinks(node: Any?) {
        when (node) {
            is JSONObject -> {
                val uri = node.optString("uri")
                if (node.optString("type") == "resource_link" && (uri.startsWith("agent://") || uri.startsWith("file:///workspace/") || uri.startsWith("file:///root/"))) {
                    files[uri] = artifactOf(node, uri)
                }
                node.keys().forEach { collectLinks(node.opt(it)) }
            }
            is JSONArray -> (0 until node.length()).forEach { collectLinks(node.opt(it)) }
            is String -> Regex("""agent://(?:files/)?[^\s"'\\()\[\]{}<>]+""").findAll(node).forEach {
                val uri = ArtifactKeys.trimTail(it.value)
                if (uri !in files) files[uri] = Artifact(uri.substringAfterLast('/'), uri)
            }
        }
    }

    private fun artifactOf(o: JSONObject, uri: String) = Artifact(
        name = sequenceOf(o.optString("title"), o.optString("name"), uri.substringAfterLast('/'))
            .firstOrNull { it.isNotBlank() } ?: "产物文件",
        uri = uri,
        mimeType = o.optString("mimeType").ifBlank { o.optString("mime_type") }.takeIf { it.isNotBlank() },
        downloadUrl = o.optString("url").ifBlank { o.optString("download_url") }.takeIf { it.isNotBlank() }
    )

    private fun textOf(node: Any?, hidePromptContext: Boolean): String = when (node) {
        is String -> node
        is JSONObject -> when {
            hidePromptContext && node.optJSONObject("_meta")?.has("codebuddy.ai/hiddenPromptContext") == true -> ""
            node.optString("type") in setOf("image", "resource_link", "resource") -> ""
            node.has("text") -> node.optString("text")
            else -> textOf(node.opt("content"), hidePromptContext)
        }
        is JSONArray -> (0 until node.length()).joinToString("") { textOf(node.opt(it), hidePromptContext) }
        else -> ""
    }
}
