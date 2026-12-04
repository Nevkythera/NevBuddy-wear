package com.Nevkythera.NevBuddyWear.data

import org.json.JSONObject

/**
 * 云盘历史快照（CA2 JSONL）解析——对齐 WorkBuddy 官方 Web 端 `main-*.js` 的
 * `CloudConversationHistorySource.downloadSnapshot()` / `l5i()`：
 *
 * - 文件是一行一个 JSON 对象的 JSONL；
 * - 每行形如 `{"message": <ACP 帧>}`，也可能直接就是一个 ACP 帧；
 * - ACP 帧是标准的 `session/update` / `session/endTurn` 等 JSON-RPC 通知，
 *   可被 [AcpEvents] reducer 直接归约成 [ChatMessage]。
 *
 * 之所以能复用同一个 reducer：官方把 JSONL 的每一行都当作 `replayingHistory` 的
 * ACP 事件喂进同一个投影器（`y5i()` 里 `I_e(S,{replayingHistory:true})`），
 * 与本应用的 [AcpEvents.accept] 语义一致。
 */
internal data class HistoryJsonl(
    val frames: List<JSONObject>,
    /** 解析失败被跳过的行数（整份为空但文件非空时视为损坏）。 */
    val malformed: Int,
) {
    val isEmpty: Boolean get() = frames.isEmpty()
}

/**
 * 解析 CA2 下载的历史 JSONL 文本。
 *
 * 容错与官方一致：单行解析失败只计数跳过，不因一条坏行毁掉整份历史；
 * 只有「文本非空但一条有效帧都没有」才视为损坏（交由调用方回退 session/load）。
 */
internal fun parseHistoryJsonl(jsonl: String): HistoryJsonl {
    val frames = mutableListOf<JSONObject>()
    var malformed = 0
    for (rawLine in jsonl.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue
        val frame = runCatching {
            val obj = JSONObject(line)
            // 官方：a.message && typeof a.message == "object" ? a.message : a
            val msg = obj.optJSONObject("message") ?: obj
            // 有效帧必须有 method；无 method 的（如纯 result 回包）不进历史。
            if (msg.optString("method").isBlank()) null else msg
        }.getOrNull()
        if (frame != null) frames += frame else malformed++
    }
    return HistoryJsonl(frames, malformed)
}
