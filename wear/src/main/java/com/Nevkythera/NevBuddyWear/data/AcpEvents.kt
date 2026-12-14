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
    val ask: AskQuestion? = null,
    /**
     * 当前运行轮的服务端归属 id（codebuddy.ai/conversationRequestId）。
     * session/steer 用它作 expectedRequestId，把新消息注入到这一轮而不是新开一轮。
     */
    val ownerRequestId: String? = null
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
    /**
     * 当前运行轮的 conversationRequestId：只取首次观察值，终态清空。
     * 与 credit 用的 requestId 不同——这个是「整轮」归属，供 session/steer 注入同一轮。
     */
    private var ownerRequestId: String? = null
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
    /**
     * 当前轮「最新一步是否执行失败」——瞬时展示态，不是历史累计。
     *
     * - 工具返回 failed → true，任务判 FAILED、折叠卡标红；
     * - 之后 agent 继续执行下个步骤（新的思考/正文分片/工具调用）→ 重置为 false，
     *   表示它已从这次失败中恢复继续工作，红色随之消失；
     * - end_turn 对话完成时统一判 DONE，不再被中间失败卡住。
     *
     * 与 error（RPC/终态错误）区分：这里只描述「步骤级」失败，可被后续进展抹平。
     */
    private var stepFailed = false
    /** 累计收到/归约的消息与轮数（单调递增，不受窗口裁剪影响）——供回放进度显示。 */
    private var totalMessageCount = 0
    private var totalTurnCount = 0

    @Synchronized fun snapshot(): AcpSnapshot {
        // 发布快照前先做窗口裁剪：保证每次 toList() 复制的都是有上限的列表，
        // 从根源上消除长会话流式输出时 ArrayList.addAll 分配上百 MB 的 OOM。
        trimToWindow()
        return AcpSnapshot(messages.toList(), files.values.toList(), status, error, ask, ownerRequestId)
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
        ownerRequestId = null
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
     * 从元数据提取 requestId，对齐官方 extractRequestId：
     * 遍历 [_meta, update._meta]，优先嵌套 codebuddy.ai.requestId，其次扁平 key。
     * 同时兼容 messageId（早期帧用 messageId 当归属键）。
     */
    private fun extractRequestId(meta: JSONObject?, update: JSONObject): String? {
        for (m in listOf(meta, update.optJSONObject("_meta"))) {
            if (m == null) continue
            val cb = m.optJSONObject("codebuddy.ai")
            cb?.optString("requestId")?.takeIf { it.isNotBlank() }?.let { return it }
            m.optString("codebuddy.ai/requestId").takeIf { it.isNotBlank() }?.let { return it }
            cb?.optString("messageId")?.takeIf { it.isNotBlank() }?.let { return it }
            m.optString("codebuddy.ai/messageId").takeIf { it.isNotBlank() }?.let { return it }
        }
        return update.optString("requestId").takeIf { it.isNotBlank() }
    }

    /**
     * 提取当前运行轮的归属 id（codebuddy.ai/conversationRequestId）。
     * 官方在根模型/工具事件的 _meta 里带它，steer 用它作 expectedRequestId 约束到同一轮。
     * 只认非空的首次观察值；扁平 key 也兜一层以兼容不同帧形状。
     */
    private fun extractOwnerRequestId(meta: JSONObject?, update: JSONObject): String? {
        for (m in listOf(meta, update.optJSONObject("_meta"))) {
            val cb = m?.optJSONObject("codebuddy.ai") ?: continue
            cb.optString("conversationRequestId").takeIf { it.isNotBlank() }?.let { return it }
            m.optString("codebuddy.ai/conversationRequestId").takeIf { it.isNotBlank() }?.let { return it }
        }
        return update.optString("conversationRequestId").takeIf { it.isNotBlank() }
    }

    /** 记录一轮的归属 id（只取首次，后续同值幂等）。 */
    private fun noteOwnerRequestId(id: String?) {
        if (id.isNullOrBlank()) return
        if (ownerRequestId == null) ownerRequestId = id
    }

    /**
     * 从一条 ACP 更新的 _meta 中提取本请求的积分消耗，语义对齐官方 web 前端，并兼容历史帧：
     *  1. usageScope == "session_total" 是会话级累计帧，直接丢弃——它包含整个会话的消耗，
     *     若算进当前轮，免费小任务就会显示会话里最贵的一次消耗（已复现的 bug）。
     *  2. requestId 由 [extractRequestId] 统一提取（嵌套优先），作为轮内归属键。
     *  3. snapshotCredit（权威、优先）：_meta["codebuddy.ai/requestCredits"][requestId] 精确匹配。
     *     官方在匹配不到时直接放弃，绝不会退而取 map 里的最大值——那会把历史最贵的一次
     *     消耗串到本轮（免费小任务误算 bug 的另一半）。
     *  4. 历史帧兼容：credit 随 assistant 消息下发在 _meta.usage.credit / rawResponse.credit。
     *     仅在没有权威 requestCredits 值时回退。session_total 帧已在第 1 步挡掉。
     *  5. deltaCredit：update.cost.amount，仅当 currency 为空或 "credit" 时按增量累加。
     *  6. 【关键】requestId 一致性校验（官方 applyUsage 的 mismatch/lfMismatch）：
     *     实时流里若本轮 assistant 已有 requestId，而 credit 帧的 requestId 与之不符，
     *     说明这是别的请求（含历史回放残留）的消耗，必须丢弃——否则免费模型会串到付费消耗。
     *     取不到 requestId 的帧不校验（兼容早期帧），靠轮次隔离兜底。
     * 限免时 credit 为 0 是有效值，必须记录以显示「已消耗 0.00」，仅拒绝负数。
     */
    private fun collectCredit(update: JSONObject, meta: JSONObject?, replaying: Boolean) {
        if (meta == null) return
        if (update.optString("usageScope").equals("session_total", ignoreCase = true)) return

        val requestId = extractRequestId(meta, update)

        // 【重要】不要在这里校验 credit 帧的 requestId 是否属于当前轮 assistant 消息。
        // 对齐官方 handleUsageUpdate：它只用 credit 帧自身的 requestId 去 requestCredits map
        // 精确取值，从不与消息级 requestId 比对。真实流里消息 chunk 的 requestId（内容级）
        // 与 usage 帧的 requestId（billing/root 级）并不是同一个 id，强制一致会把正常
        // credit 全部丢弃（曾导致「积分全部不显示」）。串位防护已由 session_total 丢弃 +
        // 精确匹配（不取 max）+ 轮次隔离（beginNewTurnCredits）保证，无需此校验。

        // 3) snapshotCredit：只按 requestId 精确匹配（不取 max、不猜）。
        val cb = meta.optJSONObject("codebuddy.ai")
        val creditsMap = meta.optJSONObject("codebuddy.ai/requestCredits") ?: cb?.optJSONObject("requestCredits")
        var amount = if (requestId != null) creditsMap?.opt(requestId)?.let(::num) else null

        // 4) 历史帧兼容：credit 随 assistant 消息下发在 _meta.usage.credit / rawResponse.credit。
        //    官方实时 handleUsageUpdate 只读 requestCredits + cost，这两个字段是早期/历史帧
        //    投影到消息对象上的用法。仅在【回放】且没有权威 requestCredits 值时回退——
        //    实时流绝不读它们，避免服务端附带的历史/累计 credit 让免费模型误显示消耗。
        if (amount == null && replaying) {
            amount = num(meta.optJSONObject("usage")?.opt("credit"))
                ?: num(cb?.optJSONObject("usage")?.opt("credit"))
                ?: num(cb?.optJSONObject("rawResponse")?.opt("credit"))
        }

        // 5) deltaCredit：cost.amount 仅接受 credit 币种，按增量累加。
        if (amount == null) {
            val cost = update.optJSONObject("cost")
            val currency = cost?.optString("currency").orEmpty()
            if (cost != null && (currency.isBlank() || currency.equals("credit", ignoreCase = true))) {
                num(cost.opt("amount"))?.let { amount = it }
            }
        }
        if (amount == null || amount < 0.0) return
        val key = requestId ?: "turn"
        turnCredits[key] = amount
        // 实时流进行中只累加，等任务完成信号（finishTurn / 终态）再结算，避免边输出边显示。
        // 回放帧都是已完成的历史（turnFinished 视为 true），即时结算不会「提前显示」；
        // 若 credit 帧晚于完成信号到达，也要立即补结算，否则最终消耗会丢失。
        if (replaying || turnFinished) settleCredits()
    }

    /**
     * 把当前轮累计消耗按 requestId 精确归属到对应 ASSISTANT 消息（对齐官方 aMi）。
     * 多请求时各自写入各自消息；同 requestId 只有一条消息持有值（幂等、不重复）。
     * 找不到 requestId 匹配时（早期帧无归属键）回退到该轮最后一条 ASSISTANT，保证仍能显示。
     */
    private fun settleCredits() {
        if (turnCredits.isEmpty()) return
        for ((requestId, amount) in turnCredits) {
            // 限免 amount=0 也要写入（UI 以 credits != null 判断是否显示）。
            if (requestId != "turn") {
                // 有归属键：优先写 requestId 精确匹配的那条。
                var exact = messages.indexOfLast {
                    it.role == ChatRole.ASSISTANT && it.requestId == requestId
                }
                if (exact < 0) {
                    // 兼容早期帧：credit 带 requestId 但助手文本 chunk 无 meta。
                    // 只在「当前轮存在一条无归属的 ASSISTANT」时补记，且仅限一条，
                    // 绝不串到已带其它 requestId 的消息（避免跨请求/跨轮误算）。
                    val lastUser = messages.indexOfLast { it.role == ChatRole.USER }
                    val unowned = messages.subList(lastUser + 1, messages.size)
                        .mapIndexed { idx, m -> idx to m }
                        .lastOrNull { (_, m) -> m.role == ChatRole.ASSISTANT && m.requestId == null }
                    if (unowned != null) {
                        exact = lastUser + 1 + unowned.first
                        messages[exact] = messages[exact].copy(requestId = requestId)
                    }
                }
                // 精确匹配不到时兜底到当前轮最后一条 ASSISTANT（对齐 d5c174a 能显示的行为）。
                // 真实流里 assistant 消息级 requestId 与 usage 帧 billing 级 requestId 常不一致，
                // 若此处直接放弃会导致「积分全部不显示」。轮次已被 beginNewTurnCredits 隔离，
                // 当前轮最后一条 ASSISTANT 就是本轮最终回答，写它不会串到别的轮。
                if (exact < 0) {
                    val lastUser = messages.indexOfLast { it.role == ChatRole.USER }
                    exact = messages.indexOfLast {
                        it.role == ChatRole.ASSISTANT
                    }.takeIf { idx -> idx >= 0 && idx > lastUser } ?: -1
                }
                if (exact >= 0 && messages[exact].credits != amount) {
                    messages[exact] = messages[exact].copy(credits = amount)
                }
            } else {
                // 无归属键（早期帧兼容）：回退到当前轮最后一条 ASSISTANT。
                val index = messages.indexOfLast { it.role == ChatRole.ASSISTANT }
                if (index >= 0 && messages[index].credits != amount) {
                    messages[index] = messages[index].copy(credits = amount)
                }
            }
        }
    }

    /** 新的一轮开始：先结算上一轮，再清空累计与完成标记。 */
    private fun beginNewTurnCredits() {
        settleCredits()
        turnCredits.clear()
        turnFinished = false
        stepFailed = false
    }

    /**
     * 工具执行失败：记录瞬时失败态并把任务判为 FAILED。
     * 注意这不是终态——后续 agent 若继续执行下个步骤，[markStepProgress] 会把它恢复。
     */
    private fun markStepFailed() {
        stepFailed = true
        if (status != TaskStatus.STOPPED) status = TaskStatus.FAILED
        boundary = true
    }

    /**
     * agent 产生了新的执行步骤（思考/正文分片/新工具调用）：从失败中恢复。
     * 清掉瞬时失败态，让折叠卡红色消失；任务回到 WORKING（除非已是终态）。
     */
    private fun markStepProgress() {
        if (!stepFailed) return
        stepFailed = false
        if (status == TaskStatus.FAILED) status = TaskStatus.WORKING
        boundary = true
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
        ownerRequestId = null
        resolvedAsks.clear()
        answeredRpcIds.clear()
        messages += ChatMessage(ChatRole.USER, text)
        totalMessageCount++
        totalTurnCount++
        expectedUserEcho = text
        boundary = true
        trimToWindow()
    }

    /**
     * session/steer 成功注入后，把用户消息落到本地 reducer，并设置 echo 抑制——
     * 服务端随后推来的 user_message_chunk 会被 [expectedUserEcho] 消化掉，不会重复显示。
     *
     * 与 [beginTurn] 的关键区别：**不重置** 状态、ask、积分累计、ownerRequestId，
     * 因为注入的是「正在执行的这一轮」，新一轮的生命周期仍由原始 prompt 的 finishTurn 收尾。
     */
    @Synchronized fun noteSteeredUserMessage(text: String) {
        if (text.isBlank()) return
        messages += ChatMessage(ChatRole.USER, text)
        totalMessageCount++
        expectedUserEcho = text
        boundary = true
        trimToWindow()
    }

    @Synchronized fun finishTurn(result: JSONObject?, failure: JSONObject? = null) {
        markTurnFinished()
        if (failure != null) {
            // RPC 级错误才是真正的终态失败。
            status = TaskStatus.FAILED
            error = failure.optString("message").ifBlank { "云端执行失败" }
        } else if (result?.has("stopReason") == true) {
            val stopReason = result.optString("stopReason")
            if (stopReason == "end_turn") {
                // 真正的终态（用户停止 / RPC error 或 refusal 造成的失败）不能被随后
                // 到达的 end_turn 覆盖；但步骤级失败（stepFailed）是瞬时展示态，
                // 对话既然正常走完就应判 DONE——这正是「对话完成时也要判定任务完成」。
                if (status == TaskStatus.STOPPED ||
                    (status == TaskStatus.FAILED && !stepFailed)) {
                    stepFailed = false
                    boundary = true
                    return
                }
            }
            status = when (stopReason) {
                "cancelled", "canceled" -> TaskStatus.STOPPED
                "refusal" -> TaskStatus.FAILED
                else -> TaskStatus.DONE
            }
        }
        // 完成信号到达即清除瞬时步骤失败态：它只描述执行过程，不该带进终态展示。
        stepFailed = false
        if (status in setOf(TaskStatus.DONE, TaskStatus.FAILED, TaskStatus.STOPPED)) {
            ask = null
            ownerRequestId = null
        }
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
                ownerRequestId = null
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
        // 记录当前运行轮归属 id（回放帧不是活跃轮，不取；已有时不覆盖，锁定首次观察值）。
        if (!history) noteOwnerRequestId(extractOwnerRequestId(meta, update))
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
                // 助手消息的归属 requestId：优先当前帧的 _meta，兼容从 usage 帧提前记录的键。
                val ownerId = if (role == ChatRole.ASSISTANT) extractRequestId(meta, update) else null
                val last = messages.lastOrNull()
                if (!boundary && last?.role == role) {
                    // 同一条消息继续追加：保留已有 requestId，仅在没有时才补记。
                    messages[messages.lastIndex] = last.copy(
                        text = last.text + text,
                        requestId = last.requestId ?: ownerId
                    )
                } else {
                    // 回放路径没有 beginTurn：遇到新的 USER 锚点时在这里结算上一轮并清空。
                    if (role == ChatRole.USER) beginNewTurnCredits()
                    messages += ChatMessage(role, text, requestId = ownerId)
                    totalMessageCount++
                    if (role == ChatRole.USER) totalTurnCount++
                    // 新消息追加后才可能越过窗口上限（同轮 text 追加不增加轮数，无需裁剪）。
                    trimToWindow()
                }
                // 回放里 credit 帧可能早于助手文本到达，文本落地后再结算一次（幂等）。
                // 实时流不做这一步：消耗只在 finishTurn（任务完成）时结算，避免边输出边显示。
                if (role == ChatRole.ASSISTANT && replaying) settleCredits()
                // agent 输出了新的思考/正文分片 = 执行下个步骤：从步骤失败中恢复，
                // 清掉 FAILED 与红色显示（用户要求「执行下个步骤时重置显示状态」）。
                if (!history && (role == ChatRole.ASSISTANT || role == ChatRole.THOUGHT)) markStepProgress()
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
                // 步骤级状态推进（实时流）：工具失败判失败；开始新的一步则从失败中恢复。
                if (!history) {
                    when (toolStatus) {
                        "failed" -> markStepFailed()
                        "pending", "in_progress" -> markStepProgress()
                        else -> Unit
                    }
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
