package com.Nevkythera.NevBuddyWear.data

import org.json.JSONObject

/** Execution status takes precedence over the sandbox's session/lifecycle status. */
internal object TaskStates {
    fun parse(value: String): TaskStatus? = when (value.uppercase()) {
        "RUNNING", "PENDING", "IN_PROGRESS", "PROCESSING", "WORKING", "BUSY", "GENERATING",
        "ACTIVE", "QUEUED", "STARTED", "PLANNING", "THINKING", "EXECUTING" -> TaskStatus.WORKING
        "COMPLETED", "COMPLETE", "SUCCESS", "DONE", "FINISHED", "IDLE", "ARCHIVED" -> TaskStatus.DONE
        "WAITING_USER_INPUT", "WAITING_INPUT", "REQUIRES_ACTION", "PAUSED", "BLOCKED",
        "WAITING_FOR_USER", "WAITING_FOR_PERMISSION" -> TaskStatus.BLOCKED
        "CANCELLED", "CANCELED", "STOPPED", "ABORTED", "TERMINATED" -> TaskStatus.STOPPED
        "EXPIRED", "FAILED", "ERROR" -> TaskStatus.FAILED
        else -> null
    }

    fun remoteStatus(o: JSONObject): String {
        val session = o.optJSONObject("session")
        return sequenceOf(
            o.optJSONObject("status")?.opt("status"), o.opt("status"),
            session?.opt("status"), session?.opt("state"),
            o.opt("sessionStatus"), session?.opt("sessionStatus"), o.opt("lifecycle")
        ).filterIsInstance<String>().firstOrNull { parse(it) != null }.orEmpty().uppercase()
    }

    fun resolve(remote: TaskStatus?, stream: TaskStatus?, stopped: Boolean = false): TaskStatus? = when {
        stopped -> TaskStatus.STOPPED
        stream in terminal -> stream
        remote in terminal -> remote
        remote == TaskStatus.BLOCKED -> remote
        else -> stream ?: remote
    }

    /**
     * 状态合成的单一入口：任务状态与"连接/提问"事实在这里一次算清，三条路径共用。
     *
     * 统一了此前散落的两套规则（[resolve] 的优先级 + repo.reconciledStatus 的
     * ask/stopped/handledAsk 特判），消除"实时流 / REST 轮询 / 列表合并"各自合成、
     * 互相覆盖的隐患。纯函数、无副作用、可直接单测。
     *
     * @param remote     REST 轮询/列表返回的执行状态（可能滞后）。
     * @param stream     SSE reducer 的当前状态（最新真相）。
     * @param streamAsk         实时流里是否有活跃提问卡片——非空即 BLOCKED。
     * @param blockedButHandled  REST 报 BLOCKED 但本地已处理同一提问（调用方按 requestId 判定）——
     *                           视为"已答复、云端尚未刷新"，按 WORKING 继续。
     * @param stopped           本地显式停止锁，优先级最高。
     */
    fun reconcile(
        remote: TaskStatus?,
        stream: TaskStatus?,
        streamAsk: Boolean = false,
        blockedButHandled: Boolean = false,
        stopped: Boolean = false,
    ): TaskStatus? {
        if (stopped) return TaskStatus.STOPPED
        if (streamAsk) return TaskStatus.BLOCKED
        val r = if (remote == TaskStatus.BLOCKED && blockedButHandled) TaskStatus.WORKING else remote
        return resolve(r, stream)
    }

    private val terminal = setOf(TaskStatus.DONE, TaskStatus.FAILED, TaskStatus.STOPPED)
}
