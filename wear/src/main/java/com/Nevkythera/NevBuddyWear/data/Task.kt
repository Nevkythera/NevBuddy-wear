package com.Nevkythera.NevBuddyWear.data

/** 任务在腕上的状态（由云端会话状态派生）。 */
enum class TaskStatus { WORKING, BLOCKED, DONE, FAILED, STOPPED }

/** 执行环境：云端沙箱。 */
enum class ExecEnv { CLOUD }

/** 云端产物文件引用。 */
data class Artifact(
    val name: String,
    val uri: String,
    val mimeType: String? = null,
    val localPath: String? = null,
    val downloadUrl: String? = null
)

data class TaskResult(
    val points: List<String>,
    val files: List<Artifact> = emptyList()
)

data class Task(
    val id: String,
    val title: String,
    val status: TaskStatus,
    val env: ExecEnv,
    val doneSteps: Int,
    val totalSteps: Int,
    val result: TaskResult? = null,
    val error: String? = null,
    val unread: Boolean = false,
    /** 云端等待用户补充信息时的问题；非空即表示该任务被 askuser 阻塞。 */
    val ask: AskQuestion? = null,
    val messages: List<ChatMessage> = emptyList()
)

/** 会话里的一条消息。THOUGHT 为模型的思考过程分片。 */
enum class ChatRole { USER, ASSISTANT, THOUGHT, TOOL }

data class ChatMessage(
    val role: ChatRole,
    val text: String,
    /** 本轮助手输出消耗的积分（来自 ACP usage 通知）；仅 ASSISTANT 消息有值。 */
    val credits: Double? = null,
    /**
     * 该助手消息对应的 ACP 请求 id（来自 chunk 的 _meta.codebuddy.ai.requestId）。
     * 积分帧按 requestId 精确归属到对应消息（对齐官方 applyUsage），避免多轮/多请求串位。
     * 用户/思考/工具消息为 null。
     */
    val requestId: String? = null,
    /**
     * 用户消息投递状态：本地乐观插入、云端 reducer 尚未确认时为 true（气泡右下角显示发送中圆环）；
     * watcher 落地后被云端正式消息（默认 false）替换，自动切为「已发送 ✓」。
     * 不持久化到磁盘（重启后一律视为已发送），仅 ASSISTANT/THOUGHT/TOOL 不适用。
     */
    val pending: Boolean = false
)

/**
 * 云端可选模型。
 *
 * 除模型名/credits 外，模型列表接口还返回了两个维度能力（联网获取、按模型不同）：
 * - 思考强度：`supportsReasoning` / `supportedEfforts` / `defaultEffort` / `canDisableThinking`
 * - 上下文窗口：`supportedContextWindows` / `defaultContextWindow` / `maxInputTokens`
 *
 * 这两个维度的可选项完全由云端给定，客户端不硬编码档位，也不假设所有模型都支持。
 */
data class RemoteModel(
    val id: String,
    val name: String,
    val isDefault: Boolean = false,
    val description: String? = null,
    val credits: String? = null,
    val supportsReasoning: Boolean = false,
    val onlyReasoning: Boolean = false,
    /** 是否允许关闭思考；false 表示该模型必须思考（onlyReasoning 通常也为 true）。 */
    val canDisableThinking: Boolean = true,
    /** 该模型默认思考强度（联网值，如 high / medium）。 */
    val defaultEffort: String? = null,
    /** 该模型支持的思考强度档位（联网值，如 minimal/low/medium/high/xhigh/max）。 */
    val supportedEfforts: List<String> = emptyList(),
    /** 该模型支持的上下文窗口 token 数（联网值）。 */
    val supportedContextWindows: List<Int> = emptyList(),
    /** 该模型默认上下文窗口 token 数。 */
    val defaultContextWindow: Int? = null,
    /** 该模型最大输入 token 数（用于约束窗口上限）。 */
    val maxInputTokens: Int? = null
)

/** 账号已获授权的云端 Agent（只读总览）。 */
data class RemoteAgent(
    val id: String,
    val name: String,
    val description: String? = null,
    val enabled: Boolean = true
)

/** 每日签到状态。 */
data class CheckinInfo(
    val active: Boolean = true,
    val todayCheckedIn: Boolean = false,
    val streakDays: Int = 0,
    val dailyCredit: Int = 0,
    val todayCredit: Int = 0
)
