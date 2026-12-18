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

/** 云端可选模型。 */
data class RemoteModel(
    val id: String,
    val name: String,
    val isDefault: Boolean = false,
    val description: String? = null,
    val credits: String? = null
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
