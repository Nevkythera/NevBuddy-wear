package com.Nevkythera.NevBuddyWear.data

/**
 * 中间步骤的折叠方式（移植自 CloudBuddy FoldMode）。
 *
 * - [WHOLE]：整轮折叠。一轮里除最终回答外的一切（思考、工具调用、过程叙述）
 *   合成一个组，插在这轮开头。回答少而步骤多的任务看这个最清爽。
 * - [BODY]：只折思考与工具。正文（包括任务过程中陆续输出的段落）始终可见，
 *   它们之间的思考与工具调用各自变成一行折叠条。
 */
enum class FoldMode(val key: String) {
    WHOLE("whole"),
    BODY("body");

    companion object {
        const val DEFAULT = "whole"

        fun of(raw: String?): FoldMode = when (raw) {
            BODY.key -> BODY
            else -> WHOLE
        }
    }
}

/**
 * 对话投影项（移植自 CloudBuddy ChatItem）。
 *
 * 用户提问和正文可见；中间的思考、工具调用收进 [Steps]，默认折叠成一行摘要。
 * 字段不可变，给 Compose 一个稳定参数类型，未变的项能跳过重组。
 */
sealed interface ChatItem {
    val key: String

    data class Single(
        val message: ChatMessage,
        /**
         * 稳定 key：由投影期的「轮号 + 轮内序号」生成。
         * NevBuddy 的消息没有 id/turn 字段，不能像 CloudBuddy 那样用 message.id，
         * 故在投影阶段算好带进来（流式追加只改最后一条的文本，序号不变，key 稳定）。
         */
        val itemKey: String,
        /** 这一轮的最终回答（[FoldMode.BODY] 下即该轮最后一段正文）。 */
        val finalAnswer: Boolean = false,
    ) : ChatItem {
        override val key: String get() = itemKey
    }

    data class Steps(
        val turn: Int,
        val steps: List<ChatMessage>,
        /** 同轮第几个折叠条。整轮折叠恒为 0；只折过程时依次递增。 */
        val ordinal: Int = 0
    ) : ChatItem {
        override val key: String = if (ordinal == 0) "steps:$turn" else "steps:$turn:$ordinal"
    }

    /**
     * 从折叠组领出的「最新一轮实时思考」：整轮折叠且开启实时思考开关时，
     * 把最新一轮正在产出的 THOUGHT 文本合并到这里，作为会话底部的独立卡片展示，
     * 同时这些 THOUGHT 不再进入该轮的 [Steps]，避免重复。
     */
    data class LiveThought(
        val turn: Int,
        val text: String,
    ) : ChatItem {
        override val key: String = "live-thought:$turn"
    }
}

/**
 * 投影期元数据：轮号（[turn]）与轮内序号（[seq]）。
 *
 * NevBuddy 的 [ChatMessage] 只有 role + text，没有 CloudBuddy 那样的 turn/id 字段。
 * 这里以「USER 为锚点推导轮次」补齐，不改数据模型：
 * - 遇到 USER → 轮号 +1，USER 自身是该轮第 0 条；
 * - 首个 USER 之前的内容归轮 0；
 * - [seq] 在轮内递增，作为稳定 key 的一部分。
 */
private data class TaggedMessage(
    val message: ChatMessage,
    val turn: Int,
    val seq: Int
)

/**
 * 把消息列表投影成渲染项（移植并适配自 CloudBuddy projectTimeline）。
 *
 * [FoldMode.WHOLE]（整轮折叠）：
 * 1. 用户消息永远是独立项；
 * 2. 同一轮里最后一条非空助手消息是最终回答，独立显示；
 * 3. 该轮其余消息合成一个 Steps，插在这轮第一条过程消息的位置；
 * 4. 还没有最终回答的轮次（正在执行）整轮都是步骤，摘要行显示进度。
 *
 * [FoldMode.BODY]（只折思考与工具）：
 * 5. 一轮里连续的思考 / 工具调用合成一个 Steps；
 * 6. 助手正文一律独立显示，包括任务过程中陆续输出的段落。
 */
fun projectTimeline(
    messages: List<ChatMessage>,
    mode: FoldMode = FoldMode.WHOLE,
    recentTurns: Int = 0,
    /**
     * 是否把最新一轮的实时思考领出到 [ChatItem.LiveThought]。
     * 仅整轮折叠 + 用户开启「显示实时思考过程」+ 会话执行中时才传 true。
     */
    liveThought: Boolean = false,
    /**
     * 最新一轮正在思考、尚无正文时，追加一张空的「最终回答卡」作为右下角形变环指示器载体。
     * 它与正文落地后的最终回答卡共用稳定 key（msg:{turn}:final），因此正文到位时
     * 是同一张卡的内容替换，而非卡片切换——由卡片自身的状态驱动显隐，不额外挂卡。
     */
    thinking: Boolean = false,
): List<ChatItem> {
    if (messages.isEmpty()) return emptyList()
    // 空白助手消息（流式刚起头的那一帧、或云端补的空分片）不占位，也不进步骤组。
    val visible = messages.filterNot { it.role == ChatRole.ASSISTANT && it.text.isBlank() }
    if (visible.isEmpty()) return emptyList()

    // 以 USER 为锚点推导轮次，生成带轮号/轮内序号的临时列表。
    val tagged = mutableListOf<TaggedMessage>()
    var turn = 0
    var seq = 0
    var seenUser = false
    for (m in visible) {
        if (m.role == ChatRole.USER && seenUser) {
            turn++
            seq = 0
        }
        if (m.role == ChatRole.USER) seenUser = true
        tagged += TaggedMessage(m, turn, seq)
        seq++
    }

    val grouped = tagged.groupBy { it.turn }
    // 显示窗口：只投影最近 recentTurns 轮（0=全部）。裁剪只作用于界面，
    // 不动 state.history 真相源，也不影响缓存/回放——更早的点「显示更早」再展开。
    val selected = if (recentTurns > 0 && grouped.size > recentTurns) {
        grouped.toList().takeLast(recentTurns)
    } else {
        grouped.toList()
    }
    // 实时思考领出：仅整轮折叠时，把「最新一轮」的 THOUGHT 合并成一条 LiveThought 放到末尾，
    // 并从该轮投影输入里剔除这些 THOUGHT，避免折叠组里重复出现。领出只作用于投影，不改真相源。
    val liveTurn = if (liveThought && mode == FoldMode.WHOLE) selected.lastOrNull()?.first else null
    val liveThoughtText = if (liveTurn != null) {
        selected.last().second
            .filter { it.message.role == ChatRole.THOUGHT && it.message.text.isNotBlank() }
            .joinToString("\n") { it.message.text.trim() }
    } else ""

    val items = mutableListOf<ChatItem>()
    for ((turn, turnMessages) in selected) {
        // 最新一轮的 THOUGHT 已被领出，投影时不再放进折叠组。
        val effective = if (turn == liveTurn) {
            turnMessages.filter { it.message.role != ChatRole.THOUGHT }
        } else turnMessages
        when (mode) {
            FoldMode.WHOLE -> projectWholeTurn(effective, items)
            FoldMode.BODY -> projectBodyPreservingTurn(effective, items)
        }
    }
    if (liveThoughtText.isNotBlank()) {
        items += ChatItem.LiveThought(liveTurn!!, liveThoughtText)
    }
    // 思考中占位空回答卡：最新一轮还没有正文时，也要让「最终回答卡」显现出来承载右下角形变环。
    // 用与正文落地后相同的轮级 key，保证是同一张卡的显隐/内容切换，而不是额外挂一张卡。
    if (thinking) {
        val lastTurn = selected.lastOrNull()?.first
        val hasFinalAnswer = items.any { it is ChatItem.Single && it.finalAnswer && it.key == "msg:$lastTurn:final" }
        if (lastTurn != null && !hasFinalAnswer) {
            items += ChatItem.Single(ChatMessage(ChatRole.ASSISTANT, ""), "msg:$lastTurn:final", finalAnswer = true)
        }
    }
    return items
}

/**
 * 取某一轮某个折叠组的完整步骤（全过程），供「展开更早的 N 个步骤」独立页展示。
 *
 * 直接复用 [projectTimeline] 的投影逻辑，保证与会话里点开的那个折叠组内容一致：
 * - [turn] / [ordinal] 定位到具体的 [ChatItem.Steps]（WHOLE 模式 ordinal 恒 0，BODY 模式同轮可能多组）；
 * - 用 recentTurns=0（全部）与 liveThought=false（思考不领出）投影，拿到的 steps 是该组的完整列表，
 *   不受会话页「显示窗口」裁剪或实时思考领出的影响。
 *
 * 找不到对应组（例如 history 已变化）返回空列表，页面据此显示空态。
 */
fun stepsOfTurn(
    messages: List<ChatMessage>,
    mode: FoldMode = FoldMode.WHOLE,
    turn: Int,
    ordinal: Int = 0,
): List<ChatMessage> =
    projectTimeline(messages, mode, recentTurns = 0, liveThought = false)
        .filterIsInstance<ChatItem.Steps>()
        .firstOrNull { it.turn == turn && it.ordinal == ordinal }
        ?.steps ?: emptyList()

/**
 * 按「用户提问」计轮，只保留最近 [limit] 轮（连同每轮的中间消息）。
 *
 * 与 CloudBuddy 的 trimRecentTurns 同语义。用于**加载后截断真相源**：
 * 全量 session/load 回放会把整段历史（含超长工具输出）塞进内存，长会话在合并时
 * 一次 ArrayList 扩容就能申请上百 MB，触发 OOM；截断后内存里只留最近 N 轮，
 * 界面也自然只显示 N 轮，无需再靠渲染层裁剪。
 *
 * limit <= 0 表示全部保留。头部对齐到某轮 USER 提问，不把一轮从中间劈开。
 */
fun trimRecentTurns(messages: List<ChatMessage>, limit: Int): List<ChatMessage> {
    if (limit <= 0 || messages.isEmpty()) return messages
    var turns = 0
    for (i in messages.indices.reversed()) {
        if (messages[i].role == ChatRole.USER) {
            turns++
            if (turns >= limit) return messages.drop(i)
        }
    }
    return messages
}

/**
 * 取指定轮内的全部思考文本（合并为一整段），供「思考过程」独立详情页动态输出。
 *
 * 轮号推导与 [projectTimeline] 一致（USER 为锚点）。[turn] < 0 表示最新一轮——
 * 会话里的「正在思考」入口就用它跟随当前轮增长：history 每写入一段思考，详情页
 * 重新投影即拿到更长的文本，实现流式输出。
 */
fun thoughtTextOfTurn(messages: List<ChatMessage>, turn: Int = -1): String {
    if (messages.isEmpty()) return ""
    val tagged = mutableListOf<Pair<Int, ChatMessage>>()
    var t = 0
    var seenUser = false
    for (m in messages) {
        if (m.role == ChatRole.USER) {
            if (seenUser) t++
            seenUser = true
        }
        tagged += t to m
    }
    val target = if (turn >= 0) turn else tagged.last().first
    return tagged
        .filter { it.first == target && it.second.role == ChatRole.THOUGHT && it.second.text.isNotBlank() }
        .joinToString("\n") { it.second.text.trim() }
}

/**
 * 当前是否处于「思考中」阶段——供助手总结卡片（带积分的最终回答卡）右下角的形变环指示器判定。
 *
 * 口径：任务在执行，且当前轮（最后一个 USER 提问之后）最后一条非空消息是深度思考分片
 * （[ChatRole.THOUGHT]）。一旦 agent 转入工具调用（TOOL）或正文输出（ASSISTANT 总结），
 * 即返回 false——指示器「只在思考时显示，调用工具或其他都不显示」。
 * 纯思考分片尚未产出（当前轮还是 USER）时也返回 false。
 */
fun isThinkingNow(messages: List<ChatMessage>, working: Boolean): Boolean {
    if (!working || messages.isEmpty()) return false
    var seenUser = false
    var lastContent: ChatMessage? = null
    for (m in messages) {
        if (m.role == ChatRole.USER) {
            seenUser = true
            lastContent = null
            continue
        }
        if (!seenUser) continue
        if (m.text.isNotBlank()) lastContent = m
    }
    return lastContent?.role == ChatRole.THOUGHT
}

/** 当前消息列表按「用户提问」计，一共有多少轮（用于「显示更早」判断是否有更早内容）。 */
fun countTimelineTurns(messages: List<ChatMessage>): Int {
    var turns = 0
    var seenUser = false
    for (m in messages) {
        if (m.role == ChatRole.USER) {
            if (seenUser) turns++
            seenUser = true
        }
    }
    return if (seenUser) turns + 1 else 0
}

private fun singleOf(tagged: TaggedMessage, finalAnswer: Boolean = false): ChatItem.Single =
    ChatItem.Single(
        tagged.message,
        // 最终回答卡用轮级稳定 key：思考阶段的占位空卡与正文落地后的正卡共用此 key，
        // Compose 视为同一张卡，仅内容切换（空→正文），不会重建或另挂一张卡。
        if (finalAnswer) "msg:${tagged.turn}:final" else "msg:${tagged.turn}:${tagged.seq}",
        finalAnswer
    )

private fun projectWholeTurn(turnMessages: List<TaggedMessage>, items: MutableList<ChatItem>) {
    val finalIndex = turnMessages.indexOfLast { it.message.isFinalAnswer() }
    var stepsEmitted = false
    turnMessages.forEachIndexed { index, tagged ->
        val message = tagged.message
        when {
            message.role == ChatRole.USER -> items += singleOf(tagged)
            index == finalIndex -> items += singleOf(tagged, finalAnswer = true)
            stepsEmitted -> Unit
            else -> {
                val steps = turnMessages.filterIndexed { i, t ->
                    i != finalIndex && t.message.role != ChatRole.USER
                }.map { it.message }
                items += ChatItem.Steps(tagged.turn, steps)
                stepsEmitted = true
            }
        }
    }
}

private fun projectBodyPreservingTurn(turnMessages: List<TaggedMessage>, items: MutableList<ChatItem>) {
    val finalIndex = turnMessages.indexOfLast { it.message.isFinalAnswer() }
    var buffer = mutableListOf<ChatMessage>()
    var ordinal = 0
    fun flush() {
        if (buffer.isEmpty()) return
        items += ChatItem.Steps(turnMessages.first().turn, buffer.toList(), ordinal++)
        buffer = mutableListOf()
    }
    turnMessages.forEachIndexed { index, tagged ->
        val message = tagged.message
        when (message.role) {
            ChatRole.USER, ChatRole.ASSISTANT -> {
                flush()
                items += singleOf(tagged, finalAnswer = index == finalIndex)
            }
            ChatRole.THOUGHT, ChatRole.TOOL -> buffer += message
        }
    }
    flush()
}

/** 这一轮的回答是否已经落地：助手输出且正文非空。 */
private fun ChatMessage.isFinalAnswer(): Boolean =
    role == ChatRole.ASSISTANT && text.isNotBlank()

/** 折叠组展开时一次最多铺多少条明细。 */
const val STEPS_PAGE_SIZE = 24

data class StepsPage(val rows: List<ChatMessage>, val hidden: Int) {
    val hasMore: Boolean get() = hidden > 0
}

/** 折叠组展开时按页取尾部：一轮长任务能攒上百步，先铺最近一页。 */
fun pageSteps(
    steps: List<ChatMessage>,
    showAll: Boolean,
    size: Int = STEPS_PAGE_SIZE
): StepsPage =
    if (showAll || size <= 0 || steps.size <= size) {
        StepsPage(steps, 0)
    } else {
        StepsPage(steps.subList(steps.size - size, steps.size), steps.size - size)
    }

/** 折叠组摘要行信息，一次遍历算完。 */
data class StepsFacts(
    val running: Boolean,
    val failed: Boolean,
    val hasThought: Boolean,
    /** 还在跑的那条工具调用：摘要行拿它显示「正在做什么」。 */
    val current: ChatMessage?,
    /** 组里还有内容在产出：这时候不该播展开动画。 */
    val busy: Boolean,
    val summary: String,
    /** 总步骤数（摘要第一行）。 */
    val total: Int,
    /** 工具调用条数（摘要第二行，驱动右侧圆环）。 */
    val tools: Int,
    /** 已完成的工具调用条数（右侧圆环进度）。 */
    val toolsDone: Int,
    /** 思考段数（摘要第二行）。 */
    val thoughts: Int,
    /** 助手过程说明段数（摘要第二行）。 */
    val notes: Int
)

/** 从 TOOL 文本第二行解析执行态：✓ 完成 / ✕ 失败 / … 运行中（与 ToolCallRow 一致）。 */
private fun ChatMessage.toolMark(): String =
    if (role == ChatRole.TOOL && text.contains('\n')) text.substringAfter('\n').trim() else ""

fun stepsFacts(steps: List<ChatMessage>): StepsFacts {
    var running = false
    var failed = false
    var hasThought = false
    var current: ChatMessage? = null
    var tools = 0
    var toolsDone = 0
    var thoughts = 0
    var notes = 0
    for (step in steps) {
        when (step.role) {
            ChatRole.TOOL -> {
                tools++
                when (step.toolMark()) {
                    // 新的一步开始执行：从之前的失败中恢复，清除红色。
                    "…" -> { running = true; current = step; failed = false }
                    // 失败标记：记录为「当前最新执行结果」。若之后没有新步骤覆盖，
                    // 它就是这轮的最终状态（红色保留）；一旦后续又产出步骤即被清除。
                    "✕" -> { failed = true; running = false; current = null }
                    "✓" -> { toolsDone++; failed = false }
                    else -> Unit
                }
            }
            // 失败之后 agent 又产出思考/过程说明，说明它已恢复继续工作 → 清除红色。
            ChatRole.THOUGHT -> { hasThought = true; thoughts++; failed = false }
            ChatRole.ASSISTANT -> { notes++; failed = false }
            else -> Unit
        }
    }
    return StepsFacts(
        running = running,
        failed = failed,
        hasThought = hasThought,
        current = current,
        busy = running,
        summary = stepsSummary(steps),
        total = steps.size,
        tools = tools,
        toolsDone = toolsDone,
        thoughts = thoughts,
        notes = notes
    )
}

/** 摘要行文案，例如「5 个步骤 · 3 次工具调用 · 2 段思考」。 */
fun stepsSummary(steps: List<ChatMessage>): String {
    if (steps.isEmpty()) return "过程"
    val tools = steps.count { it.role == ChatRole.TOOL }
    val thoughts = steps.count { it.role == ChatRole.THOUGHT }
    val notes = steps.count { it.role == ChatRole.ASSISTANT }
    val parts = buildList {
        add("${steps.size} 个步骤")
        if (tools > 0) add("$tools 次工具调用")
        if (thoughts > 0) add("$thoughts 段思考")
        if (notes > 0) add("$notes 段过程说明")
    }
    return parts.joinToString(" · ")
}

fun stepsRunning(steps: List<ChatMessage>): Boolean = stepsFacts(steps).running
fun stepsFailed(steps: List<ChatMessage>): Boolean = stepsFacts(steps).failed
