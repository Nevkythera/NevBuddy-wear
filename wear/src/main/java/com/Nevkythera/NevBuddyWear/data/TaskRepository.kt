package com.Nevkythera.NevBuddyWear.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 没有模型错误的数据源共用的空流。 */
private val NEVER_ERROR: StateFlow<String?> = MutableStateFlow<String?>(null).asStateFlow()

/**
 * 任务数据源。手表脱离手机独立对接 WorkBuddy 云端（[CloudTaskRepository]）。
 * 未登录时使用 [OfflineTaskRepository]：空列表、所有操作提示先登录。
 */
interface TaskRepository {
    val tasks: StateFlow<List<Task>>
    val connected: StateFlow<Boolean>

    /** 云端最近一次失败原因；null 表示正常。 */
    val cloudError: StateFlow<String?>

    /** 云端已判定登录态失效且静默续期也没能恢复。 */
    val sessionExpired: StateFlow<Boolean>

    /** 模型设置失败原因（例如账号没开通所选模型）；null 表示正常。 */
    val modelError: StateFlow<String?> get() = NEVER_ERROR

    fun clearModelError() {}

    suspend fun dispatch(
        prompt: String,
        env: ExecEnv,
        attachments: List<Artifact> = emptyList(),
        projectId: String? = null
    ): String

    suspend fun reply(id: String, prompt: String, attachments: List<Artifact> = emptyList())

    fun stop(id: String)

    suspend fun retry(id: String)

    suspend fun answerAsk(id: String, ask: AskQuestion, picks: Map<String, AskPick>?)

    suspend fun uploadAttachment(name: String, mimeType: String, bytes: ByteArray): Artifact

    suspend fun downloadArtifact(artifact: Artifact, conversationId: String? = null): ByteArray

    suspend fun loadHistory(id: String): List<ChatMessage> = emptyList()

    /**
     * 强制刷新历史：重建连接、重新回放，确保拿到云端最新消息。
     *
     * 与 [loadHistory] 的区别：后者在连接还 alive 时直接返回连接里的旧 reducer 快照，
     * 会话在后台/别处产生的新消息进不到这份快照；重开已缓存会话必须走这里才能自动同步。
     */
    suspend fun reloadHistory(id: String): List<ChatMessage> = loadHistory(id)

    /**
     * 把合并后的消息写回仓库真相源（task.messages + 磁盘缓存）。
     *
     * ViewModel 侧 handleTasks 会用 task.messages 覆盖 _ui.history，因此任何历史同步
     * 在更新 UI 之前都必须先写回这里，否则新一轮 tasks emit 会把同步结果冲掉。
     */
    fun commitHistory(id: String, messages: List<ChatMessage>) {}

    /** 打开任务时读本地缓存秒显；无缓存返回空。 */
    fun cachedMessages(id: String): List<ChatMessage> = emptyList()

    /**
     * 增量同步（进入会话自动触发）：复用现有 ACP 连接拿快照，按「轮」把本地缺失的
     * 部分补进来。不重建连接、不打断正在执行的实时流；执行中的会话同样会同步
     * （含正在输出的那一轮）。回调在主线程给出合并后的消息与新增条数。
     */
    suspend fun syncIncrementalHistory(
        id: String,
        local: List<ChatMessage>,
        onSync: (List<ChatMessage>, Int) -> Unit
    ): Int = 0

    /**
     * 全量同步（手动「同步对话」触发）：重建连接、完整回放历史，整份替换本地消息
     * 与磁盘缓存。回调在主线程给出回放后的完整消息。返回是否成功。
     */
    suspend fun syncFullHistory(
        id: String,
        onSync: (List<ChatMessage>) -> Unit
    ): Boolean = false

    /**
     * 刷新单条会话的权威执行状态（status/ask/result）。走会话详情接口、不重建 ACP 连接，
     * 用于详情页自动 watcher 也能拉到「执行中/待应答」等状态。返回是否成功。
     */
    suspend fun refreshConversationState(id: String): Boolean = false

    /** 列出沙箱工作区某个目录下的文件与子目录；未登录返回空。 */
    suspend fun listWorkspaceDir(id: String, path: String): List<SandboxEntry> = emptyList()

    suspend fun listModels(): List<RemoteModel> = emptyList()

    suspend fun remoteModel(id: String): String? = null

    suspend fun archiveTask(id: String) {}

    suspend fun deleteTask(id: String) {}

    suspend fun listAgents(): List<RemoteAgent> = emptyList()

    suspend fun checkinStatus(): CheckinInfo? = null

    suspend fun claimCheckin(): CheckinInfo? = null

    /** 重新拉取云端会话列表，用于回前台或打开会话相关页面时同步外部新建的任务。 */
    suspend fun refreshSessions() {}

    /** 云端项目（BETA）：拉取项目列表。未登录返回空。 */
    suspend fun listProjects(): List<Project> = emptyList()

    /** 云端项目：创建项目（名称 + 项目指令）。 */
    suspend fun createProject(name: String, instruction: String = ""): Project =
        throw IllegalStateException("请先登录")

    /** 云端项目：删除项目。 */
    suspend fun deleteProject(id: String) {}

    /** 会话重命名：改云端标题并更新本地任务标题。 */
    suspend fun renameSession(id: String, title: String) {}

    /** 云端项目：重命名项目。 */
    suspend fun renameProject(id: String, name: String) {}

    /** 云端项目：项目动态（活动流）。 */
    suspend fun listProjectActivities(projectId: String): List<ProjectActivity> = emptyList()

    /** 云端项目：项目下的任务列表。 */
    suspend fun listProjectTasks(projectId: String): List<ProjectTask> = emptyList()

    /** 云端项目：项目下的自动化任务。 */
    suspend fun listProjectAutomations(projectId: String): List<ProjectAutomation> = emptyList()

    /** 云端项目：项目计划（待办）。 */
    suspend fun listProjectTodos(projectId: String): List<ProjectTodo> = emptyList()

    /** 云端项目：网盘是否已连接（空壳页展示用）。 */
    suspend fun projectDriveConnected(projectId: String): Boolean = false

    /** 云端项目：取网盘访问令牌（含根目录 fileID）。 */
    suspend fun projectDriveToken(projectId: String): DriveToken = DriveToken()

    /** 云端项目：列网盘目录。 */
    suspend fun listDriveDir(token: DriveToken, parentId: String, cursor: String = ""): WorkBuddyCloudClient.DriveDirResult =
        WorkBuddyCloudClient.DriveDirResult(emptyList())

    fun applyModelNow(id: String) {}

    /**
     * 把当前模型记忆的「思考强度 / 上下文窗口」即时下发到该会话的活跃连接。
     * 切换模型时由 applyModelNow 内部一并处理；单独改这两项时由界面显式调用。
     */
    fun applyModelConfigNow(id: String) {}

    fun markDownloaded(taskId: String, uri: String, localPath: String)

    fun markRead(id: String)

    fun setForeground(foreground: Boolean) {}
}

/** 未登录时的空实现：界面引导先去设置页登录。 */
class OfflineTaskRepository : TaskRepository {
    private val emptyTasks: StateFlow<List<Task>> = MutableStateFlow(emptyList())
    private val connectedFlow: StateFlow<Boolean> = MutableStateFlow(false)
    private val errorText: StateFlow<String?> = MutableStateFlow(null)
    private val expired: StateFlow<Boolean> = MutableStateFlow(false)

    override val tasks: StateFlow<List<Task>> get() = emptyTasks
    override val connected: StateFlow<Boolean> get() = connectedFlow
    override val cloudError: StateFlow<String?> get() = errorText
    override val sessionExpired: StateFlow<Boolean> get() = expired

    override suspend fun dispatch(
        prompt: String,
        env: ExecEnv,
        attachments: List<Artifact>,
        projectId: String?
    ): String = throw IllegalStateException("请先在设置页登录 WorkBuddy")

    override suspend fun reply(id: String, prompt: String, attachments: List<Artifact>) =
        throw IllegalStateException("请先在设置页登录 WorkBuddy")

    override fun stop(id: String) {}

    override suspend fun retry(id: String) {}

    override suspend fun answerAsk(id: String, ask: AskQuestion, picks: Map<String, AskPick>?) {}

    override suspend fun uploadAttachment(
        name: String,
        mimeType: String,
        bytes: ByteArray
    ): Artifact = throw IllegalStateException("请先在设置页登录 WorkBuddy")

    override suspend fun downloadArtifact(artifact: Artifact, conversationId: String?): ByteArray =
        throw IllegalStateException("请先在设置页登录 WorkBuddy")

    override fun markDownloaded(taskId: String, uri: String, localPath: String) {}

    override fun markRead(id: String) {}
}
