package com.Nevkythera.NevBuddyWear.data

/**
 * 会话历史增量合并。
 *
 * ## 为什么不照搬 CloudBuddy 的逐条指纹合并
 *
 * CloudBuddy 用「整条消息的文本」当指纹、再做集合差集，有三个致命缺陷：
 * 1. 正在流式输出的消息文本逐帧增长，「半截」和「完整」的指纹不同 → 同一条被当成新增，
 *    结果同一轮里出现两遍（一遍半截、一遍完整）；
 * 2. 它用「本地首条指纹在远端的位置」定位窗口，一旦本地缓存被裁剪/工具状态推进
 *    导致首条对不上，就直接 `return local` —— 整个增量同步凭空失效；
 * 3. 工具状态从 `…` 推进到 `✓` 文本变了，被当成新消息追加，同一工具调用出现两行。
 *
 * ## 本实现按「轮」对齐
 *
 * 一轮 = 一条 USER 提问 + 其后所有过程/回答消息（首个 USER 之前的内容算前导轮）。
 * 历史是纯追加的，所以本地轮序列是远端轮序列的一个「保序子序列」：用每轮的锚点
 * （USER 提问文本）配对，远端多出的轮追加、本地多出的轮保留（正在输出/刚发出的），
 * 双方都有的轮取「信息量更大」的一版——于是：
 * - 本地 7 轮、云端 10 轮 → 只补后 3 轮，前 7 轮原样；
 * - 某轮正在输出：远端回放已完整就取远端，本地实时流更靠前就取本地，绝不重复；
 * - 工具 `…→✓` 同一轮内被「信息量更大的远端版」整体替换，不会追加成新行。
 *
 * 只有当一轮锚点都对不上（不同会话/账号切换）时才保守返回 local，绝不整份替换。
 */

/**
 * 单条消息的内容指纹——仅供磁盘缓存判等/去重使用（不参与历史合并对齐）。
 * 历史合并按「轮」进行，见下方 mergeIncrementalMessages。
 */
fun messageFingerprint(m: ChatMessage): String = "${m.role}|${m.text}"

/**
 * 把 [from] 里已结算的 credits/requestId 回填到 [into] 中 credits 为空的同指纹消息。
 *
 * credits 是附加元数据，不属于正文：缓存/回放快照用 role|text 判等取舍时，若某一版
 * 恰好没带 credits（旧快照、只有最近一轮经实时流结算），整版替换会把历史轮已结算的
 * 积分抹掉，于是出现「只有最近一轮显示积分」。按正文指纹回填可让积分永不丢失，
 * 又不改变轮次对齐/正文取舍逻辑。只填空位，不覆盖已结算值。
 */
internal fun carryCreditsOver(from: List<ChatMessage>, into: MutableList<ChatMessage>) {
    if (from.isEmpty()) return
    val donors = HashMap<String, ChatMessage>()
    for (m in from) {
        if (m.role == ChatRole.ASSISTANT && m.credits != null) {
            donors[messageFingerprint(m)] = m
        }
    }
    if (donors.isEmpty()) return
    for (i in into.indices) {
        val m = into[i]
        if (m.role == ChatRole.ASSISTANT && m.credits == null) {
            donors[messageFingerprint(m)]?.let { d ->
                into[i] = m.copy(credits = d.credits, requestId = m.requestId ?: d.requestId)
            }
        }
    }
}

/** 轮的锚点：该轮首条 USER 的文本；前导轮用一个不可能与真实文本冲突的哨兵值。 */
private fun turnAnchor(turn: List<ChatMessage>): String =
    turn.firstOrNull()?.takeIf { it.role == ChatRole.USER }?.text ?: "\u0000pre"

/** 把消息按 USER 切成轮；首个 USER 之前的内容归入前导轮。 */
private fun splitTurns(messages: List<ChatMessage>): List<List<ChatMessage>> {
    if (messages.isEmpty()) return emptyList()
    val turns = mutableListOf<MutableList<ChatMessage>>()
    var current: MutableList<ChatMessage>? = null
    for (m in messages) {
        if (m.role == ChatRole.USER || current == null) {
            current = mutableListOf()
            turns.add(current)
        }
        current.add(m)
    }
    return turns
}

/**
 * 一轮的信息量：消息条数为主、正文长度为辅。
 * 用它决定「同一轮双方都有时取哪一版」——正在输出被补全、工具状态推进都靠它。
 * 附加项：带积分的助手消息数——同样完整时优先保留有积分的一版，避免本地缓存
 * 里已结算的 credits 被无积分的远端回放版覆盖（否则「早些时候的消息积分丢失」）。
 */
private fun turnScore(turn: List<ChatMessage>): Int =
    turn.size * 1_000_000 + turn.sumOf { it.text.length } +
        turn.count { it.role == ChatRole.ASSISTANT && it.credits != null } * 100_000

/**
 * 增量合并：以远端为基底补轮，本地独有/更完整的轮保留。
 *
 * @param local  本地当前消息（可能含正在输出的轮）
 * @param remote 远端回放快照（权威历史）
 */
fun mergeIncrementalMessages(
    local: List<ChatMessage>,
    remote: List<ChatMessage>
): List<ChatMessage> {
    if (local.isEmpty()) return remote
    if (remote.isEmpty()) return local
    val lt = splitTurns(local)
    val rt = splitTurns(remote)
    if (lt.isEmpty()) return remote
    if (rt.isEmpty()) return local

    val localAnchors = lt.map(::turnAnchor)
    val remoteAnchors = rt.map(::turnAnchor)
    // 一轮锚点都对不上：不同会话/账号切换，保守不动，绝不整份替换。
    if (localAnchors.none { it in remoteAnchors }) return local

    val out = mutableListOf<ChatMessage>()
    var i = 0 // local 轮游标
    for (j in rt.indices) {
        val rTurn = rt[j]
        // 在 local 剩余轮里找同锚点的轮（保序，从游标往后找第一个）。
        var matchAt = -1
        for (k in i until lt.size) {
            if (localAnchors[k] == remoteAnchors[j]) { matchAt = k; break }
        }
        if (matchAt >= 0) {
            // local[i..matchAt) 是本地特有轮（正在输出/刚发出的），先原样补回。
            for (k in i until matchAt) out += lt[k]
            // 同一轮：信息量大的一版胜出（远端补全 or 本地实时流更靠前）。
            val r = rTurn.toMutableList()
            val l = lt[matchAt]
            // 积分是附加元数据：胜出版可能缺 credits（远端回放只有最近一轮带值），
            // 从败者版按正文指纹回填，避免历史轮积分被整版替换抹掉。
            if (turnScore(r) >= turnScore(l)) {
                carryCreditsOver(l, r)
                out += r
            } else {
                val winner = l.toMutableList()
                carryCreditsOver(r, winner)
                out += winner
            }
            i = matchAt + 1
        } else {
            // 远端这一轮本地没有：云端新增（含正在执行的那一轮），一并同步进来。
            out += rTurn
        }
    }
    // local 剩余轮：本地特有、远端快照里还没有（正在输出/刚发出），保留在尾部。
    while (i < lt.size) out += lt[i]
    return out
}
