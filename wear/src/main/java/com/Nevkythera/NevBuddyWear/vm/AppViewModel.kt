package com.Nevkythera.NevBuddyWear.vm

import android.app.Application
import android.content.Context
import android.net.Uri
import android.speech.tts.TextToSpeech
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.Nevkythera.NevBuddyWear.data.ChatMessage
import com.Nevkythera.NevBuddyWear.data.ChatRole
import com.Nevkythera.NevBuddyWear.data.Artifact
import com.Nevkythera.NevBuddyWear.data.AskPick
import com.Nevkythera.NevBuddyWear.data.AskQuestion
import com.Nevkythera.NevBuddyWear.data.CheckinInfo
import com.Nevkythera.NevBuddyWear.data.CloudSettings
import com.Nevkythera.NevBuddyWear.data.CloudCommand
import com.Nevkythera.NevBuddyWear.data.CloudDestination
import com.Nevkythera.NevBuddyWear.data.CloudEntry
import com.Nevkythera.NevBuddyWear.data.CloudTool
import com.Nevkythera.NevBuddyWear.data.GrowthTask
import com.Nevkythera.NevBuddyWear.data.loadCloudPage
import com.Nevkythera.NevBuddyWear.data.runCloudCommand
import com.Nevkythera.NevBuddyWear.data.CloudTaskRepository
import com.Nevkythera.NevBuddyWear.data.ExecEnv
import com.Nevkythera.NevBuddyWear.data.FoldMode
import com.Nevkythera.NevBuddyWear.data.FlowLogger
import com.Nevkythera.NevBuddyWear.data.NativeLogin
import com.Nevkythera.NevBuddyWear.data.OfflineTaskRepository
import com.Nevkythera.NevBuddyWear.data.Project
import com.Nevkythera.NevBuddyWear.data.ProjectStore
import com.Nevkythera.NevBuddyWear.data.RemoteAgent
import com.Nevkythera.NevBuddyWear.data.RemoteModel
import com.Nevkythera.NevBuddyWear.data.SandboxEntry
import com.Nevkythera.NevBuddyWear.data.SessionExpiredException
import com.Nevkythera.NevBuddyWear.data.Task
import com.Nevkythera.NevBuddyWear.data.TaskRepository
import com.Nevkythera.NevBuddyWear.data.TaskStatus
import com.Nevkythera.NevBuddyWear.data.UsageSnapshot
import com.Nevkythera.NevBuddyWear.data.WorkBuddyCloudClient
import com.Nevkythera.NevBuddyWear.presentation.TaskNotifications
import com.Nevkythera.NevBuddyWear.presentation.stringsOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.Locale
import java.io.File
import java.security.MessageDigest

fun artifactPreviewKey(taskId: String?, uri: String) = "${taskId.orEmpty()}|$uri"

data class ArtifactPreview(val loading: Boolean = true, val text: String? = null,
    val localPath: String? = null, val error: String? = null, val publicUri: String? = null)

/** 输入页里待发送的附件（图片 / 文件），发送时才读取字节并上传云端。 */
data class PendingAttachment(val name: String, val uri: String, val mimeType: String)

/** 工作区目录浏览状态：当前路径 + 目录条目。 */
data class WorkspaceState(
    val taskId: String,
    val path: String = "/workspace",
    val entries: List<SandboxEntry> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    /** 逐层记录进入的子目录，返回上一级时使用。 */
    val stack: List<String> = emptyList()
)

/** 覆盖在三分页之上的子页面（进入新页面，不参与左右翻页）。 */
sealed interface Overlay {
    data object NewChat : Overlay
    data class TaskDetail(val id: String) : Overlay
    data class Compose(val taskId: String?) : Overlay
    data object AddProject : Overlay
    data object ModelPicker : Overlay
    data object Login : Overlay
    data object Accounts : Overlay
    data object About : Overlay
    data object AppSettings : Overlay
    data object DisplaySettings : Overlay
    data object ConversationSettings : Overlay
    data object Storage : Overlay
    data object Artifacts : Overlay
    data object Sessions : Overlay
    data object Agents : Overlay
    data object Checkin : Overlay
    data object GrowthPlan : Overlay
    data object CloudTools : Overlay
    data object Workspace : Overlay
}

internal data class CloudModule(
    val destination: CloudDestination,
    val returnTo: Overlay,
    val entry: CloudEntry? = null
) : Overlay

/** 原生登录（手机号 + 短信验证码）表单状态。 */
data class LoginForm(
    val phone: String = "",
    val code: String = "",
    val sending: Boolean = false,
    val countdown: Int = 0,
    val submitting: Boolean = false,
    val error: String? = null
)

data class UiState(
    val overlay: Overlay? = null,
    val tasks: List<Task> = emptyList(),
    val hasDraftChat: Boolean = false,
    val connected: Boolean = false,
    val cloudError: String? = null,
    val loggedIn: Boolean = false,
    val nickname: String = "",
    val avatarUrl: String = "",
    val phone: String = "",
    /** 任务页输入框草稿。 */
    val draft: String = "",
    /** 任务详情页追问草稿。 */
    val replyDraft: String = "",
    val busy: Boolean = false,
    val toast: String? = null,
    // 积分
    val usage: UsageSnapshot? = null,
    val usageLoading: Boolean = false,
    // 模型
    val models: List<RemoteModel> = emptyList(),
    val modelsLoading: Boolean = false,
    val modelsError: String? = null,
    val selectedModel: String = "",
    val cloudModel: String? = null,
    /** 模型选择页的来处：任务 ID 表示从任务详情打开，选择后回到详情。 */
    val modelPickerReturnId: String? = null,
    // 会话详情
    val history: List<ChatMessage> = emptyList(),
    val historyLoading: Boolean = false,
    /** 全量同步进行中（手动「同步对话」）：显示半透明遮罩 + 作为并发闸门。 */
    val historyRefreshing: Boolean = false,
    /** 进入会话首次增量同步进行中：独立于全量闸门，避免增量遮罩挡住全量同步、或被全量半途熄灭。 */
    val incrementalSyncing: Boolean = false,
    /** 全局累计已收到消息条数（跨 ACP 重试单调递增、不归零）：加载动画「已收到 N 条」。 */
    val historyProgress: Int = 0,
    /** 已同步对话轮数（一轮=一条 USER 锚点）：加载动画「已同步 X / Y 轮」的分子。 */
    val syncTurnsDone: Int = 0,
    /** 本轮同步需对齐的总轮数：增量可精确算出，全量回放期动态收敛。 */
    val syncTurnsTotal: Int = 0,
    val historySyncFailed: Boolean = false,
    /** 追问在途：sendReply/submitCompose 时点亮，仅表达"这条回复等待云端回执"，不是任务状态的镜像。 */
    val historyBusy: Boolean = false,
    val artifactPreviews: Map<String, ArtifactPreview> = emptyMap(),
    // 工作区目录浏览
    val workspace: WorkspaceState? = null,
    // 项目
    val projects: List<Project> = emptyList(),
    // Agent 总览 / 每日签到
    val agents: List<RemoteAgent> = emptyList(),
    val agentsLoading: Boolean = false,
    val agentsError: String? = null,
    val checkin: CheckinInfo? = null,
    val checkinLoading: Boolean = false,
    val checkinError: String? = null,
    // 偏好设置
    val themeColor: String = CloudSettings.THEME_BLUE,
    val language: String = CloudSettings.LANG_ZH,
    val displayScale: Float = 1f,
    val disableSwipeBack: Boolean = false,
    val screenShape: Int = CloudSettings.SCREEN_SHAPE_FOLLOW,
    val ttsEnabled: Boolean = false,
    val hapticsEnabled: Boolean = true,
    /** 对话流日志抓取等级：0=关闭，1=仅警告和错误，2=全部输出。 */
    val flowLogLevel: Int = 0,
    // 对话流折叠（全局生效，移植自 CloudBuddy）
    val foldMode: FoldMode = FoldMode.WHOLE,
    val collapseSteps: Boolean = true,
    val showThoughts: Boolean = false,
    /** 显示实时思考过程（仅整轮折叠生效）：把最新一轮的深度思考领出到会话底部卡片。 */
    val liveThought: Boolean = true,
    /** 滚动容器平铺：方屏时列表卡片不做缩放（圆屏恒不生效，由 MainActivity 计算）。 */
    val flatList: Boolean = true,
    /** 一次渲染多少轮对话（0=全部）：只裁显示窗口，不影响缓存与回放。 */
    val historyTurns: Int = 10,
    /** 会话级：折叠组逐条展开态（group key → 是否展开）。没记录的跟随 collapseSteps。 */
    val stepsExpanded: Map<String, Boolean> = emptyMap(),
    // 登录表单
    val login: LoginForm = LoginForm()
) {
    val activeTaskId: String? get() = (overlay as? Overlay.TaskDetail)?.id
    val activeTask: Task? get() = tasks.firstOrNull { it.id == activeTaskId }
    val modelLabel: String
        get() = selectedModel.takeIf { it.isNotBlank() }
            ?.let { id -> models.firstOrNull { it.id == id }?.name?.takeIf { it.isNotBlank() } ?: id }
            ?: WorkBuddyCloudClient.DEFAULT_MODEL

    companion object {
        /**
         * 从账号设置生成偏好字段。账号切换 / 登录重建状态时统一走这里，
         * 避免手写字段漏项导致某些偏好被重置为默认值。
         */
        fun preferencesFrom(s: CloudSettings): UiState = UiState(
            selectedModel = s.selectedModel,
            themeColor = s.themeColor,
            language = s.language,
            displayScale = s.displayScale,
            disableSwipeBack = s.disableSwipeBack,
            screenShape = s.screenShape,
            ttsEnabled = s.ttsEnabled,
            hapticsEnabled = s.hapticsEnabled,
            flowLogLevel = s.flowLogLevel,
            foldMode = FoldMode.of(s.foldMode),
            collapseSteps = s.collapseSteps,
            showThoughts = s.showThoughts,
            liveThought = s.liveThought,
            flatList = s.flatList,
            historyTurns = s.historyTurns,
        )
    }
}

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private var settings = CloudSettings(app)
    private val accountStore = com.Nevkythera.NevBuddyWear.data.AccountStore(app)
    private var loginSettings: CloudSettings? = null
    private val projectStore = ProjectStore(app)

    private val _ui = MutableStateFlow(
        UiState.preferencesFrom(settings).copy(
            loggedIn = settings.isLoggedIn,
            nickname = settings.nickname,
            phone = settings.accountHint,
            projects = projectStore.load()
        )
    )
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var repo: TaskRepository = buildRepo()

    private var foregroundNow = true
    private var prevStatus: Map<String, TaskStatus> = emptyMap()

    // 回放进度全局累计器：ACP 重试会新建 reducer 让 count 归零，这里按增量累加成单调总数。
    private val replayProgress = com.Nevkythera.NevBuddyWear.data.ReplayProgressAccumulator()
    private var progressTaskId: String? = null

    /** 一轮 = 一条 USER 消息锚点。 */
    private fun countTurns(messages: List<ChatMessage>): Int =
        messages.count { it.role == ChatRole.USER }

    private var toastJob: Job? = null
    private var countdownJob: Job? = null
    private var historyJob: Job? = null
    private var usageJob: Job? = null
    private var profileJob: Job? = null
    private var repoJobs: MutableList<Job> = mutableListOf()

    /** 本次登录流程（发码 → 提交）必须共用同一个 Keycloak 会话。 */
    private var loginFlow: NativeLogin? = null

    private val speech = SpeechManager(app)
    private val notifications = TaskNotifications(app)

    init {
        bindRepo()
        // 已登录时启动即刷新积分（版本 / 积分卡片）
        if (settings.isLoggedIn) loadUsage()
    }

    override fun onCleared() {
        speech.shutdown()
        (repo as? CloudTaskRepository)?.close()
        super.onCleared()
    }

    private fun buildRepo(): TaskRepository =
        if (settings.isLoggedIn) CloudTaskRepository(settings) else OfflineTaskRepository()

    private fun bindRepo() {
        profileJob?.cancel()
        repoJobs.forEach { it.cancel() }
        repoJobs = mutableListOf()
        _ui.update {
            it.copy(
                loggedIn = settings.isLoggedIn,
                nickname = settings.nickname,
                phone = settings.accountHint,
                avatarUrl = "",
                connected = repo.connected.value,
                cloudError = repo.cloudError.value,
                hasDraftChat = settings.isLoggedIn && settings.hasDraftChat,
                draft = "",
                replyDraft = "",
                tasks = repo.tasks.value
            )
        }
        // 历史回放进度：全局累计「已收到 N 条」+「已同步 X / Y 轮」。
        // ACP 重试会新建 reducer 让 count 归零，故按增量累加，绝不直接用 count 覆盖。
        (repo as? CloudTaskRepository)?.onHistoryProgress = { id, count, turns ->
            if (_ui.value.activeTaskId == id) {
                if (progressTaskId != id) {
                    progressTaskId = id
                    replayProgress.reset()
                }
                val received = replayProgress.accept(count)
                // 分母：全量回放期 API 无总数，用「已收轮数」与本地历史轮数的较大者动态收敛；
                // 分子就是当前已收轮数。回放完成后由同步回调给出精确总轮数（见 onSync）。
                val localTurns = countTurns(_ui.value.history)
                val total = maxOf(turns, localTurns)
                _ui.update {
                    it.copy(
                        historyProgress = received,
                        syncTurnsDone = turns,
                        syncTurnsTotal = total,
                    )
                }
            }
        }
        // 回放达到用户设置轮数的提前发布：立即显示这批消息并熄灭异步动画，
        // 不再死等 session/load 全量回放完成。后续回放由 onStreamChanged 静默补全。
        // 只在本地历史为空（冷启动无缓存）时用这批部分消息填充；已有缓存则保留缓存，
        // 避免 2 轮的部分快照覆盖掉本地已有的更丰富历史（内容倒退）。
        (repo as? CloudTaskRepository)?.onEarlyPublish = { id, partial ->
            if (_ui.value.activeTaskId == id) {
                _ui.update { state ->
                    state.copy(
                        history = if (state.history.isEmpty()) partial else state.history,
                        historyLoading = false,
                        incrementalSyncing = false,
                        historyRefreshing = false,
                        historyProgress = 0,
                        historyBusy = keepHistoryBusy(state.historyBusy, state.activeTask)
                    )
                }
            }
        }
        if (settings.isLoggedIn) {
            val account = settings.accountHint
            profileJob = viewModelScope.launch {
                val profile = withContext(Dispatchers.IO) {
                    runCatching { WorkBuddyCloudClient(settings).fetchAccountProfile() }.getOrNull()
                }
                if (profile != null && settings.isLoggedIn && settings.accountHint == account) {
                    if (profile.nickname.isNotBlank()) settings.nickname = profile.nickname
                    _ui.update { it.copy(nickname = settings.nickname, avatarUrl = profile.avatarUrl) }
                }
            }
        }
        repoJobs += viewModelScope.launch { repo.connected.collect { c -> _ui.update { it.copy(connected = c) } } }
        repoJobs += viewModelScope.launch { repo.cloudError.collect { e -> _ui.update { it.copy(cloudError = e) } } }
        repoJobs += viewModelScope.launch {
            repo.sessionExpired.collect { expired -> if (expired) onSessionExpired() }
        }
        repoJobs += viewModelScope.launch {
            repo.modelError.collect { msg ->
                if (!msg.isNullOrBlank()) {
                    showToast(msg)
                    repo.clearModelError()
                }
            }
        }
        repoJobs += viewModelScope.launch { repo.tasks.collect { list -> handleTasks(list) } }
    }

    private fun handleTasks(list: List<Task>) {
        val prev = prevStatus
        list.forEach { t ->
            val before = prev[t.id]
            if ((before == TaskStatus.WORKING || before == TaskStatus.BLOCKED) && t.status == TaskStatus.DONE) {
                notifications.show(settings.profileId, t.id, t.title, settings.language)
            }
            if (before != null && before != t.status && t.id == _ui.value.activeTaskId) {
                if (t.status == TaskStatus.DONE && _ui.value.ttsEnabled) {
                    speakTaskResult(t)
                }
            }
        }
        _ui.update { state ->
            val active = list.firstOrNull { it.id == state.activeTaskId }
            val messages = active?.messages.orEmpty()
            state.copy(tasks = list,
                history = messages.takeIf { it.isNotEmpty() } ?: state.history,
                historyLoading = state.historyLoading && messages.isEmpty(),
                historyBusy = keepHistoryBusy(state.historyBusy, active))
        }
        prevStatus = list.associate { it.id to it.status }
    }

    // ---------- 任务 ----------

    fun openNewChat() {
        if (!settings.isLoggedIn) { openLogin(); return }
        settings.hasDraftChat = true
        _ui.update { it.copy(overlay = Overlay.NewChat, hasDraftChat = true) }
    }

    fun setDraft(text: String) = _ui.update { it.copy(draft = text) }

    fun setReplyDraft(text: String) = _ui.update { it.copy(replyDraft = text) }

    /** 任务页发送：创建会话并进入详情页（自动进入「思考中」状态）。 */
    fun sendTask(text: String = _ui.value.draft) {
        val prompt = text.trim()
        if (prompt.isBlank() || _ui.value.busy) return
        _ui.update { it.copy(busy = true) }
        val fromDraft = _ui.value.overlay == Overlay.NewChat
        viewModelScope.launch {
            runCatching { repo.dispatch(prompt, ExecEnv.CLOUD) }
                .onSuccess { id ->
                    if (fromDraft) settings.hasDraftChat = false
                    _ui.update {
                        it.copy(
                            busy = false,
                            draft = "",
                            hasDraftChat = settings.hasDraftChat,
                            historySyncFailed = false,
                            history = listOf(ChatMessage(ChatRole.USER, prompt)),
                            historyLoading = false,
                            historyBusy = true,
                            overlay = Overlay.TaskDetail(id)
                        )
                    }
                    startHistoryWatcher(id)
                }
                .onFailure { e ->
                    _ui.update { it.copy(busy = false, toast = e.message ?: "下发失败") }
                    clearToastLater()
                }
        }
    }

    fun openTask(id: String) {
        _ui.update { state ->
            // 秒显优先级：内存任务消息 > 本地磁盘缓存 > 空。
            // 从 CloudBuddy 移植的缓存秒显，避免重进会话先空白、云端回放完才刷出来。
            val inMemory = state.tasks.firstOrNull { task -> task.id == id }?.messages.orEmpty()
            val initial = inMemory.ifEmpty { repo.cachedMessages(id) }
            state.copy(
                overlay = Overlay.TaskDetail(id),
                history = initial,
                historyLoading = initial.isEmpty(),
                historyRefreshing = false,
                incrementalSyncing = false,
                historyProgress = 0,
                syncTurnsDone = 0,
                syncTurnsTotal = 0,
                historySyncFailed = false,
                historyBusy = false,
                stepsExpanded = emptyMap(),
                replyDraft = "",
                cloudModel = null
            )
        }
        repo.markRead(id)
        // 进入会话首轮点亮一次异步动画，快照返回即熄灭（缓存命中走增量遮罩，空历史走全屏遮罩）。
        // 发消息后重启 watcher 走默认 showOverlay=false，不闪动画——消除「发一轮→整段重拉」的观感。
        startHistoryWatcher(id, showOverlay = true)
        refreshCloudModel(id)
    }

    internal fun openCompletedTask(profileId: String, taskId: String) {
        if (profileId != settings.profileId) switchAccount(profileId)
        if (profileId != settings.profileId) return
        if (!settings.isLoggedIn) {
            openLogin()
            return
        }
        val source = repo as? CloudTaskRepository ?: return
        viewModelScope.launch {
            val found = runCatching { source.ensureConversation(taskId) }.getOrDefault(false)
            if (source !== repo) return@launch
            if (found) {
                _ui.update { it.copy(tasks = source.tasks.value) }
                openTask(taskId)
            } else {
                showToast(stringsOf(settings.language).historyUnavailable)
            }
        }
    }

    /** 详情页追问。 */
    fun sendReply(text: String = _ui.value.replyDraft) {
        val id = _ui.value.activeTaskId ?: return
        val prompt = text.trim()
        if (prompt.isBlank()) return
        _ui.update {
            it.copy(
                replyDraft = "",
                history = it.history + ChatMessage(ChatRole.USER, prompt),
                historyBusy = true
            )
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { repo.reply(id, prompt) } }
        }
    }

    fun stopActiveTask() {
        val id = _ui.value.activeTaskId ?: return
        repo.stop(id)
        _ui.update { it.copy(toast = "已中断任务") }
        clearToastLater()
    }

    /** 打开「发消息」输入页：taskId=null 表示新建任务，否则是详情页追问。 */
    fun openCompose(taskId: String? = null) {
        _ui.update { it.copy(overlay = Overlay.Compose(taskId)) }
    }

    /** 输入页发送：先上传附件，再新建 / 追问，文字与附件一并送出。 */
    fun submitCompose(taskId: String?, text: String, attachments: List<PendingAttachment>) {
        val prompt = text.trim()
        if ((prompt.isBlank() && attachments.isEmpty()) || _ui.value.busy) return
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            val uploaded = runCatching {
                val resolver = getApplication<Application>().contentResolver
                attachments.map { att ->
                    val bytes = withContext(Dispatchers.IO) {
                        resolver.openInputStream(Uri.parse(att.uri))?.use { it.readBytes() }
                            ?: throw IllegalStateException("无法读取 ${att.name}")
                    }
                    repo.uploadAttachment(att.name, att.mimeType, bytes)
                }
            }
            uploaded
                .onSuccess { artifacts ->
                    val userText = prompt.ifBlank { "[附件]" }
                    if (taskId == null) {
                        val dispatchPrompt = prompt.ifBlank { artifacts.firstOrNull()?.name ?: "新任务" }
                        runCatching { repo.dispatch(dispatchPrompt, ExecEnv.CLOUD, artifacts) }
                            .onSuccess { id ->
                                settings.hasDraftChat = false
                                _ui.update {
                                    it.copy(
                                        busy = false,
                                        draft = "",
                                        hasDraftChat = false,
                                        historySyncFailed = false,
                                        history = listOf(ChatMessage(ChatRole.USER, userText)),
                                        historyLoading = false,
                                        historyBusy = true,
                                        overlay = Overlay.TaskDetail(id)
                                    )
                                }
                                startHistoryWatcher(id)
                            }
                            .onFailure { e ->
                                _ui.update { it.copy(busy = false, toast = e.message ?: "下发失败") }
                                clearToastLater()
                            }
                    } else {
                        _ui.update {
                            it.copy(
                                busy = false,
                                overlay = Overlay.TaskDetail(taskId),
                                replyDraft = "",
                                history = it.history + ChatMessage(ChatRole.USER, userText),
                                historyBusy = true
                            )
                        }
                        startHistoryWatcher(taskId)
                        viewModelScope.launch {
                            withContext(Dispatchers.IO) { runCatching { repo.reply(taskId, prompt, artifacts) } }
                        }
                    }
                }
                .onFailure { e ->
                    _ui.update { it.copy(busy = false, toast = e.message ?: "附件上传失败") }
                    clearToastLater()
                }
        }
    }

    fun retryActiveTask() {
        val id = _ui.value.activeTaskId ?: return
        viewModelScope.launch { runCatching { repo.retry(id) } }
    }

    fun loadArtifactPreview(artifact: Artifact, taskId: String? = _ui.value.activeTaskId) {
        val key = artifactPreviewKey(taskId, artifact.uri)
        val sourceRepo = repo
        val profileId = settings.profileId
        val previous = _ui.value.artifactPreviews[key]
        if (previous?.loading == true) return
        _ui.update { it.copy(artifactPreviews = it.artifactPreviews + (key to ArtifactPreview())) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching {
                val context = getApplication<Application>()
                // The public download may have been deleted while the in-memory preview stayed open.
                if (previous?.localPath != null && java.io.File(previous.localPath).isFile && previous.publicUri != null &&
                    runCatching { context.contentResolver.openFileDescriptor(Uri.parse(previous.publicUri), "r")
                        ?.use { true } == true }.getOrDefault(false)) return@runCatching previous
                val bytes = com.Nevkythera.NevBuddyWear.data.ArtifactDownloads.cachedBytes(context, profileId, key, artifact.name)
                    ?: sourceRepo.downloadArtifact(artifact, taskId)
                val saved = com.Nevkythera.NevBuddyWear.data.ArtifactDownloads.save(context, profileId, key, artifact.name, artifact.mimeType, bytes)
                val file = saved.previewFile
                val name = artifact.name
                if (taskId != null) sourceRepo.markDownloaded(taskId, artifact.uri, file.absolutePath)
                val extension = name.substringAfterLast('.', "").lowercase()
                val text = if (artifact.mimeType?.startsWith("text/") == true || extension in setOf(
                    "txt", "md", "csv", "tsv", "json", "xml", "html", "htm", "log", "yaml", "yml", "kt", "py", "js", "css"
                )) bytes.toString(Charsets.UTF_8) else null
                ArtifactPreview(loading = false, text = text, localPath = file.absolutePath, publicUri = saved.publicUri.toString())
            } }
            val preview = result.getOrElse { ArtifactPreview(loading = false, error = it.message ?: "文件加载失败") }
            if (settings.profileId != profileId) return@launch
            _ui.update { it.copy(artifactPreviews = it.artifactPreviews + (key to preview)) }
        }
    }

    // ---------- 工作区目录浏览 ----------

    /** 从任务详情打开工作区目录，默认从 /workspace 开始。 */
    fun openWorkspaceBrowser() {
        val id = _ui.value.activeTaskId ?: return
        _ui.update {
            it.copy(
                overlay = Overlay.Workspace,
                workspace = WorkspaceState(taskId = id, path = "/workspace", loading = true)
            )
        }
        loadWorkspaceDir("/workspace", pushStack = false)
    }

    /** 打开子目录。 */
    fun openWorkspaceChild(entry: SandboxEntry) {
        val ws = _ui.value.workspace ?: return
        val target = entry.path.trimEnd('/')
        if (target == ws.path || !target.startsWith(ws.path)) return
        loadWorkspaceDir(target, pushStack = true)
    }

    /** 返回上一级目录。 */
    fun openWorkspaceParent() {
        val ws = _ui.value.workspace ?: return
        val parent = ws.stack.lastOrNull() ?: "/workspace"
        val rest = ws.stack.dropLast(1)
        loadWorkspaceDir(parent, pushStack = false, presetStack = rest)
    }

    fun retryWorkspaceDir() {
        val ws = _ui.value.workspace ?: return
        loadWorkspaceDir(ws.path, pushStack = false, presetStack = ws.stack)
    }

    private fun loadWorkspaceDir(path: String, pushStack: Boolean, presetStack: List<String>? = null) {
        val current = _ui.value.workspace ?: return
        val stack = when {
            presetStack != null -> presetStack
            pushStack -> current.stack + current.path
            else -> current.stack
        }
        _ui.update {
            it.copy(workspace = (it.workspace ?: current).copy(
                path = path, entries = emptyList(), loading = true, error = null, stack = stack
            ))
        }
        val taskId = current.taskId
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { repo.listWorkspaceDir(taskId, path) }
            }
            _ui.update { state ->
                val ws = state.workspace
                if (ws?.taskId != taskId || ws.path != path) state
                else state.copy(workspace = ws.copy(
                    entries = result.getOrElse { emptyList() },
                    loading = false,
                    error = result.exceptionOrNull()?.let { e -> e.message ?: e.javaClass.simpleName }
                ))
            }
        }
    }

    /** 回答云端抛出的 askuser 问题。 */
    fun answerAsk(ask: AskQuestion, picks: Map<String, AskPick>?) {
        val id = _ui.value.activeTaskId ?: return
        if (_ui.value.busy || _ui.value.activeTask?.ask != ask) return
        if (picks != null && picks.values.all { it.isEmpty }) return
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            runCatching { repo.answerAsk(id, ask, picks) }
                .onSuccess { _ui.update { it.copy(busy = false) } }
                .onFailure { e ->
                    _ui.update { it.copy(busy = false, toast = e.message ?: "应答失败") }
                    clearToastLater()
                }
        }
    }

    /**
     * 详情页自动 watcher：回归官方 sync 逻辑——定期取一次仓库快照，本地优先。
     *
     * 关键：**不重建连接、不走增量双路径**。官方 [TaskRepository.loadHistory] 直接复用
     * 存活的 ACP 连接拿 reducer 当前快照（见 WorkBuddyCloudClient.loadHistory = linkOf().snapshot），
     * 正在推流的会话不会被打断，因此不会再出现「发一轮消息→整段重新拉取回放」。
     *
     * 只有「进入会话首轮」点亮一次异步动画（[incrementalSyncing]），让用户看到正在同步；
     * 后续轮询静默刷新，不打扰阅读。发消息后重启 watcher 传 showOverlay=false，不闪动画。
     */
    private fun startHistoryWatcher(id: String, showOverlay: Boolean = false) {
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            var retryDelay = HISTORY_REFRESH_INTERVAL
            var firstPass = showOverlay
            while (isActive && _ui.value.activeTaskId == id) {
                if (foregroundNow) {
                    val synced = refreshHistoryOnce(id, showOverlay = firstPass)
                    firstPass = false
                    retryDelay = if (synced) HISTORY_REFRESH_INTERVAL else (retryDelay * 2).coerceAtMost(30_000L)
                }
                delay(retryDelay)
            }
        }
    }

    fun retryHistory() {
        _ui.value.activeTaskId?.let { startHistoryWatcher(it) }
    }

    /**
     * 取一次云端快照并更新 history：完全照官方 [TaskRepository.loadHistory] 语义。
     *
     * 本地优先：activeTask.messages（实时流已写入）非空就用它，只有为空时才用云端快照——
     * 这样正在执行/刚发的消息不会被一次快照覆盖回旧内容。快照由 [TaskRepository.loadHistory]
     * 复用活连接取得，不重建、不全量重放。
     *
     * @param showOverlay 仅进入会话首轮为 true，点亮半透明异步动画；加载结束（快照返回）
     *   立即熄灭，动画与加载严格同步，不会出现「动画结束但对话流仍在加载」。
     */
    private suspend fun refreshHistoryOnce(id: String, showOverlay: Boolean = false): Boolean {
        if (!settings.isLoggedIn) return false
        val source = repo
        val withOverlay = showOverlay && _ui.value.history.isNotEmpty()
        if (withOverlay) {
            _ui.update { state ->
                if (source !== repo || state.activeTaskId != id) state
                else state.copy(incrementalSyncing = true, historyProgress = 0)
            }
        }
        val result = withContext(Dispatchers.IO) { runCatching { source.loadHistory(id) } }
        _ui.update { state ->
            if (source !== repo || state.activeTaskId != id) return@update state
            val current = state.activeTask
            state.copy(
                history = current?.messages?.takeIf { it.isNotEmpty() }
                    ?: result.getOrNull()?.takeIf { it.isNotEmpty() } ?: state.history,
                historyLoading = false,
                historySyncFailed = result.isFailure,
                incrementalSyncing = if (withOverlay) false else state.incrementalSyncing,
                historyProgress = 0,
                historyBusy = keepHistoryBusy(state.historyBusy, current)
            )
        }
        return result.isSuccess
    }

    /**
     * 手动「同步对话」：回归官方同步逻辑——取一次云端快照并对齐本地。
     *
     * 不再重建连接做完整回放（那是「发消息重新拉取 / 动画结束仍在加载」的根源）。
     * [TaskRepository.loadHistory] 复用存活连接拿 reducer 当前快照；用户主动同步时以云端
     * 快照为准整份替换（区别于 watcher 的本地优先），期间显示异步动画，快照返回即熄灭。
     */
    fun pullRefreshHistory() {
        val id = _ui.value.activeTaskId ?: return
        // 并发闸门：同步期间重复点击直接忽略。
        if (_ui.value.historyRefreshing) return
        val source = repo
        viewModelScope.launch {
            _ui.update {
                if (it.activeTaskId == id) it.copy(
                    historyRefreshing = true,
                    historyProgress = 0, syncTurnsDone = 0, syncTurnsTotal = 0,
                ) else it
            }
            try {
                val remote = withContext(Dispatchers.IO) { runCatching { source.loadHistory(id) } }
                val ok = remote.isSuccess
                val full = remote.getOrNull().orEmpty()
                _ui.update { state ->
                    if (state.activeTaskId != id) return@update state
                    state.copy(
                        history = full.takeIf { it.isNotEmpty() } ?: state.history,
                        historyLoading = false,
                        historySyncFailed = !ok,
                        syncTurnsDone = countTurns(full),
                        syncTurnsTotal = countTurns(full),
                    )
                }
                showToast(if (ok) stringsOf(settings.language).syncedNoNew
                          else stringsOf(settings.language).historyUnavailable)
            } finally {
                // 无论成功/失败/会话切换都落下遮罩，避免卡死在加载态。
                _ui.update {
                    it.copy(historyRefreshing = false, historyProgress = 0,
                        syncTurnsDone = 0, syncTurnsTotal = 0)
                }
            }
        }
    }

    private fun refreshCloudModel(id: String) {
        viewModelScope.launch {
            val model = withContext(Dispatchers.IO) {
                runCatching { repo.remoteModel(id) }.getOrNull()
            }
            _ui.update { it.copy(cloudModel = model) }
        }
    }

    // ---------- 模型 ----------

    /** 打开模型选择：记住来处，选择后回到原来的页面（任务页或任务详情）。 */
    fun openModelPicker() {
        val fromDetail = _ui.value.activeTaskId
        _ui.update {
            it.copy(
                overlay = Overlay.ModelPicker,
                modelsLoading = true,
                modelsError = null,
                modelPickerReturnId = fromDetail
            )
        }
        loadModels()
    }

    fun loadModels() {
        if (!settings.isLoggedIn) {
            _ui.update { it.copy(modelsLoading = false, modelsError = "请先登录") }
            return
        }
        _ui.update { it.copy(modelsLoading = true, modelsError = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { repo.listModels() } }
            result
                .onSuccess { list ->
                    if (list.isNotEmpty() && list.none { it.id == settings.selectedModel }) {
                        settings.selectedModel = list
                            .firstOrNull { it.id == WorkBuddyCloudClient.DEFAULT_MODEL }?.id
                            ?: list.first().id
                    }
                    _ui.update {
                        it.copy(
                            models = list,
                            modelsLoading = false,
                            selectedModel = settings.selectedModel,
                            modelsError = if (list.isEmpty()) "云端没有返回可选模型" else null
                        )
                    }
                }
                .onFailure { e ->
                    _ui.update { it.copy(modelsLoading = false, modelsError = e.message ?: "模型列表获取失败") }
                }
        }
    }

    fun chooseModel(id: String) {
        settings.selectedModel = id
        val returnId = _ui.value.modelPickerReturnId
        _ui.update {
            it.copy(
                selectedModel = id,
                overlay = returnId?.let { overlayId -> Overlay.TaskDetail(overlayId) } ?: Overlay.NewChat,
                modelPickerReturnId = null
            )
        }
        if (returnId != null) {
            repo.applyModelNow(returnId)
            refreshCloudModel(returnId)
            startHistoryWatcher(returnId)
        }
        showToast("已切换模型")
    }

    // ---------- 项目 ----------

    fun openAddProject() = _ui.update { it.copy(overlay = Overlay.AddProject) }

    fun addProject(name: String, command: String) {
        if (name.isBlank() || command.isBlank()) return
        val project = projectStore.add(name, command)
        _ui.update { it.copy(projects = projectStore.load(), overlay = null, toast = "已创建「${project.name}」") }
        clearToastLater()
    }

    fun deleteProject(id: String) {
        projectStore.remove(id)
        _ui.update { it.copy(projects = projectStore.load(), toast = "已删除项目") }
        clearToastLater()
    }

    fun runProject(id: String) {
        val project = _ui.value.projects.firstOrNull { it.id == id } ?: return
        sendTask(project.command)
    }

    // ---------- 积分 ----------

    fun loadUsage() {
        if (!settings.isLoggedIn) return
        if (_ui.value.usageLoading) return
        _ui.update { it.copy(usageLoading = true) }
        usageJob?.cancel()
        usageJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { WorkBuddyCloudClient(settings).fetchUsage() }
            }
            result
                .onSuccess { snap -> _ui.update { it.copy(usage = snap, usageLoading = false) } }
                .onFailure { e ->
                    if (e is SessionExpiredException) onSessionExpired()
                    _ui.update { it.copy(usageLoading = false, toast = e.message?.take(60) ?: "积分加载失败") }
                    clearToastLater()
                }
        }
    }

    // ---------- 登录 ----------

    fun savedAccounts() = accountStore.accounts()

    fun openAccounts() { _ui.update { it.copy(overlay = Overlay.Accounts) } }

    fun addAccount() {
        openLogin()
        loginSettings = accountStore.create()
        _ui.update { it.copy(login = LoginForm()) }
    }

    fun switchAccount(id: String) {
        val next = accountStore.accounts().firstOrNull { it.profileId == id } ?: return
        if (next.profileId == settings.profileId) {
            if (!settings.isLoggedIn) openLogin()
            return
        }
        viewModelScope.coroutineContext.cancelChildren()
        (repo as? CloudTaskRepository)?.close()
        historyJob?.cancel()
        usageJob?.cancel()
        profileJob?.cancel()
        countdownJob?.cancel()
        loginFlow = null
        loginSettings = null
        settings = next
        accountStore.activate(next)
        prevStatus = emptyMap()
        _ui.update { UiState.preferencesFrom(settings).copy(
            overlay = Overlay.Accounts, projects = projectStore.load()) }
        repo = buildRepo()
        bindRepo()
        if (settings.isLoggedIn) loadUsage() else openLogin()
    }

    fun openLogin() {
        loginSettings = null
        loginFlow = null
        countdownJob?.cancel()
        _ui.update {
            it.copy(
                overlay = Overlay.Login,
                login = LoginForm(phone = if (it.loggedIn) it.phone else "")
            )
        }
    }

    fun setLoginPhone(value: String) =
        _ui.update { it.copy(login = it.login.copy(phone = value.filter { c -> c.isDigit() }.take(11), error = null)) }

    fun setLoginCode(value: String) =
        _ui.update { it.copy(login = it.login.copy(code = value.filter { c -> c.isDigit() }.take(6), error = null)) }

    fun cancelLogin() {
        countdownJob?.cancel()
        loginFlow = null
        _ui.update { it.copy(overlay = null, login = LoginForm()) }
    }

    /** 第一步：请求短信验证码，成功后开始倒计时。 */
    fun sendLoginCode() {
        val form = _ui.value.login
        if (form.sending || form.countdown > 0) return
        if (form.phone.length != 11) {
            _ui.update { it.copy(login = form.copy(error = "请输入 11 位手机号")) }
            return
        }
        val flow = NativeLogin(loginSettings ?: settings).also { loginFlow = it }
        _ui.update { it.copy(login = form.copy(sending = true, error = null)) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { flow.sendCode(form.phone) } }
            android.util.Log.w(
                "WB-LOGIN",
                "sendCode phone=***" + form.phone.takeLast(4) +
                    " ok=" + result.isSuccess + " err=" + (result.exceptionOrNull()?.let { it.javaClass.simpleName + ": " + it.message } ?: "-")
            )
            result
                .onSuccess { seconds ->
                    if (seconds == NativeLogin.ALREADY_SIGNED_IN) {
                        countdownJob?.cancel()
                        loginFlow = null
                        _ui.update { it.copy(login = LoginForm()) }
                        applySignedIn(form.phone, "已用现有会话登录成功")
                    } else {
                        _ui.update { it.copy(login = it.login.copy(sending = false, countdown = seconds.coerceIn(1, 120))) }
                        startCountdown()
                    }
                }
                .onFailure { e ->
                    _ui.update {
                        it.copy(login = it.login.copy(sending = false, countdown = 60, error = e.message ?: "验证码发送失败"))
                    }
                    startCountdown()
                }
        }
    }

    /** 第二步：提交验证码换取会话。 */
    fun submitLogin() {
        val form = _ui.value.login
        if (form.submitting) return
        if (form.code.length < 4) {
            _ui.update { it.copy(login = form.copy(error = "请输入短信验证码")) }
            return
        }
        val flow = loginFlow
        if (flow == null) {
            _ui.update { it.copy(login = form.copy(error = "请先获取验证码")) }
            return
        }
        _ui.update { it.copy(login = form.copy(submitting = true, error = null)) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { flow.submit(form.phone, form.code) } }
            result
                .onSuccess { account ->
                    countdownJob?.cancel()
                    loginFlow = null
                    _ui.update { it.copy(login = LoginForm()) }
                    applySignedIn(account)
                }
                .onFailure { e ->
                    _ui.update { it.copy(login = it.login.copy(submitting = false, error = e.message ?: "登录失败，请重试")) }
                }
        }
    }

    fun logout() {
        viewModelScope.coroutineContext.cancelChildren()
        loginSettings = null
        loginFlow = null
        countdownJob?.cancel()
        settings.signOut()
        (repo as? CloudTaskRepository)?.close()
        repo = buildRepo()
        bindRepo()
        _ui.update {
            it.copy(
                overlay = null,
                login = LoginForm(),
                usage = null,
                projects = projectStore.load(),
                artifactPreviews = emptyMap(),
                history = emptyList(),
                toast = "已退出登录"
            )
        }
        clearToastLater()
    }

    private fun onSessionExpired() {
        settings.markSessionExpired()
        (repo as? CloudTaskRepository)?.close()
        repo = buildRepo()
        bindRepo()
        _ui.update { it.copy(overlay = null, login = LoginForm()) }
        showToast("登录已过期，请重新登录")
    }

    private suspend fun applySignedIn(account: String, toastText: String? = null) {
        loginSettings?.let { candidate ->
            val loginJob = kotlinx.coroutines.currentCoroutineContext()[Job]
            viewModelScope.coroutineContext[Job]?.children?.filter { it != loginJob }?.forEach { it.cancel() }
            historyJob?.cancel()
            usageJob?.cancel()
            profileJob?.cancel()
            // 应用偏好已全局统一（所有账号共用一份），无需在账号间复制继承，
            // 直接以当前全局偏好同步 UI，再切到新账号的凭据实例即可。
            val inherited = UiState.preferencesFrom(settings)
            _ui.update { inherited.copy(projects = projectStore.load()) }
            settings = candidate
            loginSettings = null
        }
        accountStore.activate(settings)
        (repo as? CloudTaskRepository)?.close()
        repo = buildRepo()
        bindRepo()
        _ui.update {
            it.copy(
                overlay = null,
                login = LoginForm(),
                toast = toastText ?: "登录成功，已直连 WorkBuddy 云端"
            )
        }
        clearToastLater()
        loadUsage()
    }

    private fun startCountdown() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            while (_ui.value.login.countdown > 0) {
                delay(1000)
                _ui.update { it.copy(login = it.login.copy(countdown = (it.login.countdown - 1).coerceAtLeast(0))) }
            }
        }
    }

    // ---------- 偏好设置 ----------

    fun setThemeColor(color: String) {
        settings.themeColor = color
        _ui.update { it.copy(themeColor = color) }
    }

    fun setLanguage(language: String) {
        settings.language = language
        _ui.update { it.copy(language = language) }
    }

    fun setDisplayScale(scale: Float) {
        settings.displayScale = scale
        _ui.update { it.copy(displayScale = scale) }
    }

    fun setDisableSwipeBack(enabled: Boolean) {
        settings.disableSwipeBack = enabled
        _ui.update { it.copy(disableSwipeBack = enabled) }
    }

    /** 屏幕形状（0 跟随系统 / 1 圆屏 / 2 方屏）：即时生效并持久化。 */
    fun setScreenShape(shape: Int) {
        settings.screenShape = shape
        _ui.update { it.copy(screenShape = shape) }
    }

    fun setTtsEnabled(enabled: Boolean) {
        settings.ttsEnabled = enabled
        _ui.update { it.copy(ttsEnabled = enabled) }
        if (enabled) speech.warmUp()
    }

    fun setHapticsEnabled(enabled: Boolean) {
        settings.hapticsEnabled = enabled
        _ui.update { it.copy(hapticsEnabled = enabled) }
    }

    // ---------- 对话流日志抓取（诊断服务端卡死）----------

    /** 设置抓取等级：0=关闭，1=仅警告和错误，2=全部输出。即时生效并持久化。 */
    fun setFlowLogLevel(level: Int) {
        settings.flowLogLevel = level
        _ui.update { it.copy(flowLogLevel = level) }
        showToast("日志抓取：" + FlowLogger.levelName(level))
    }

    /**
     * 导出对话流日志为 zip 到手表本地 `Android/data/<包名>/files/exports/`，
     * 用文件管理或 adb 取出。无日志时给出提示，不生成空包。
     */
    fun exportFlowLogs() {
        viewModelScope.launch {
            val file = runCatching { FlowLogger.exportZip() }.getOrNull()
            if (file != null) {
                showToast("日志已导出：${file.name}")
            } else {
                showToast("导出失败，请确认已开启日志抓取")
            }
        }
    }

    /** 读取全部日志文本，供设置页复制到剪贴板。无日志返回 null。 */
    fun readFlowLogsText(): String? = runCatching { FlowLogger.readAllText() }.getOrNull()

    /** 清空已抓取的对话流日志。 */
    fun clearFlowLogs() {
        runCatching { FlowLogger.clear() }
        showToast("日志已清空")
    }

    // ---------- 对话流折叠（全局生效）----------

    /** 切换折叠方式。两种模式的 group key 不是一套，清空逐条展开态避免串。 */
    fun setFoldMode(mode: FoldMode) {
        settings.foldMode = mode.key
        _ui.update { it.copy(foldMode = mode, stepsExpanded = emptyMap()) }
    }

    /** 折叠中间步骤：全局默认，之后新产生的步骤也默认折叠；同时清空手动记录。 */
    fun setCollapseSteps(collapsed: Boolean) {
        settings.collapseSteps = collapsed
        _ui.update { it.copy(collapseSteps = collapsed, stepsExpanded = emptyMap()) }
    }

    /** 展开思考过程：思考分片默认展开还是折叠。 */
    fun setShowThoughts(show: Boolean) {
        settings.showThoughts = show
        _ui.update { it.copy(showThoughts = show) }
    }

    /** 显示实时思考过程开关（仅整轮折叠生效）。 */
    fun setLiveThought(show: Boolean) {
        settings.liveThought = show
        _ui.update { it.copy(liveThought = show) }
    }

    /** 手动展开/收起某条折叠组：只影响当前会话的这一条。 */
    fun toggleSteps(key: String, expanded: Boolean) {
        _ui.update { it.copy(stepsExpanded = it.stepsExpanded + (key to expanded)) }
    }

    /** 滚动容器平铺开关（方屏时生效）：即时持久化。 */
    fun setFlatList(enabled: Boolean) {
        settings.flatList = enabled
        _ui.update { it.copy(flatList = enabled) }
    }

    /**
     * 一次渲染多少轮对话：纯渲染窗口设置，只影响显示，不截断真相源/缓存。
     * 同步链路回归官方全量快照，渲染层按此值裁剪最近 N 轮（见 TaskDetailScreen 的 projectTimeline）。
     */
    fun setHistoryTurns(turns: Int) {
        settings.historyTurns = turns
        _ui.update { it.copy(historyTurns = turns) }
    }

    // ---------- 导航 / 生命周期 ----------

    fun openAbout() = _ui.update { it.copy(overlay = Overlay.About) }

    fun openAppSettings() = _ui.update { it.copy(overlay = Overlay.AppSettings) }

    fun openDisplaySettings() = _ui.update { it.copy(overlay = Overlay.DisplaySettings) }

    fun openConversationSettings() = _ui.update { it.copy(overlay = Overlay.ConversationSettings) }

    fun openStorage() = _ui.update { it.copy(overlay = Overlay.Storage) }

    fun openArtifacts() {
        _ui.update { it.copy(overlay = Overlay.Artifacts) }
        viewModelScope.launch { repo.refreshSessions() }
    }

    fun openSessions() {
        _ui.update { it.copy(overlay = Overlay.Sessions) }
        viewModelScope.launch { repo.refreshSessions() }
    }

    internal suspend fun searchSessions(query: String): List<String> =
        (repo as? CloudTaskRepository)?.searchSessions(query) ?: emptyList()

    internal fun renameSession(id: String, title: String) {
        val cloud = repo as? CloudTaskRepository ?: return
        val normalized = title.trim().take(100)
        if (normalized.isBlank()) return
        mutateConversation("会话已重命名") { cloud.renameSession(id, normalized) }
    }

    internal fun pinnedSessions(): Set<String> = settings.pinnedSessions

    internal fun toggleSessionPin(id: String): Set<String> {
        val pinned = settings.pinnedSessions
        return (if (id in pinned) pinned - id else pinned + id).also { settings.pinnedSessions = it }
    }

    fun openAgents() {
        _ui.update { it.copy(overlay = Overlay.Agents) }
        loadAgents()
    }

    fun openCheckin() {
        _ui.update { it.copy(overlay = Overlay.Checkin) }
        loadCheckin()
    }

    fun openGrowthPlan() = _ui.update { it.copy(overlay = Overlay.GrowthPlan) }

    fun openCloudTools() = _ui.update { it.copy(overlay = Overlay.CloudTools) }

    private val _cloudRevisions = MutableStateFlow<Map<CloudTool, Int>>(emptyMap())
    internal val cloudRevisions = _cloudRevisions.asStateFlow()
    private val cloudWrite = Mutex()

    internal fun openCloudTool(tool: CloudTool, parent: CloudEntry? = null) = _ui.update {
        it.copy(overlay = CloudModule(CloudDestination(tool, parent), it.overlay ?: Overlay.CloudTools))
    }

    internal fun openCloudEntry(destination: CloudDestination, entry: CloudEntry) = _ui.update {
        val parent = it.overlay as? CloudModule ?: return@update it
        it.copy(overlay = CloudModule(destination, parent, entry))
    }

    internal suspend fun loadCloudTool(destination: CloudDestination, cursor: String?, query: String) =
        withContext(Dispatchers.IO) { WorkBuddyCloudClient(settings).loadCloudPage(destination, cursor, query) }

    internal suspend fun runCloudAction(tool: CloudTool, entry: CloudEntry?, command: CloudCommand) {
        viewModelScope.async {
            check(cloudWrite.tryLock())
            try {
                withContext(Dispatchers.IO) {
                    WorkBuddyCloudClient(settings).runCloudCommand(tool, entry, command)
                }
            } finally {
                // Refresh after a failure too: a timed-out response may follow a successful write.
                _cloudRevisions.update { it + (tool to ((it[tool] ?: 0) + 1)) }
                cloudWrite.unlock()
            }
        }.await()
    }

    suspend fun fetchGrowthPlan() = withContext(Dispatchers.IO) {
        WorkBuddyCloudClient(settings).fetchGrowthPlan()
    }

    internal suspend fun updateGrowthTask(task: GrowthTask) = withContext(Dispatchers.IO) {
        WorkBuddyCloudClient(settings).updateGrowthTask(task)
    }

    fun archiveTask(id: String) = mutateConversation("会话已归档") { repo.archiveTask(id) }

    fun deleteTask(id: String) = mutateConversation("会话已删除") { repo.deleteTask(id) }

    private fun mutateConversation(done: String, call: suspend () -> Unit) {
        if (_ui.value.busy) return
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            runCatching { call() }
                .onSuccess {
                    _ui.update { it.copy(busy = false, toast = done) }
                    clearToastLater()
                }
                .onFailure { e ->
                    _ui.update { it.copy(busy = false, toast = e.message ?: "操作失败") }
                    clearToastLater()
                }
        }
    }

    fun loadAgents() {
        if (_ui.value.agentsLoading) return
        _ui.update { it.copy(agentsLoading = true, agentsError = null) }
        viewModelScope.launch {
            runCatching { repo.listAgents() }
                .onSuccess { list -> _ui.update { it.copy(agentsLoading = false, agents = list) } }
                .onFailure { e ->
                    _ui.update { it.copy(agentsLoading = false, agentsError = e.message ?: "加载失败") }
                }
        }
    }

    fun loadCheckin() {
        if (_ui.value.checkinLoading || !_ui.value.loggedIn) return
        _ui.update { it.copy(checkinLoading = true, checkinError = null) }
        viewModelScope.launch {
            runCatching { repo.checkinStatus() }
                .onSuccess { info -> _ui.update { it.copy(checkinLoading = false, checkin = info) } }
                .onFailure { e ->
                    _ui.update { it.copy(checkinLoading = false, checkinError = e.message ?: "签到状态加载失败") }
                }
        }
    }

    /** 设置页展示签到状态用：已加载过就不重复请求。 */
    fun loadCheckinIfNeeded() {
        if (_ui.value.checkin != null) return
        loadCheckin()
    }

    fun claimCheckin() {
        if (_ui.value.checkinLoading || !_ui.value.loggedIn) return
        _ui.update { it.copy(checkinLoading = true, checkinError = null) }
        viewModelScope.launch {
            runCatching { repo.claimCheckin() }
                .onSuccess { info ->
                    _ui.update { it.copy(checkinLoading = false, checkin = info, toast = "签到成功") }
                    clearToastLater()
                    loadUsage()
                }
                .onFailure { e ->
                    _ui.update { it.copy(checkinLoading = false, checkinError = e.message ?: "签到失败") }
                }
        }
    }

    fun closeOverlay() {
        if (_ui.value.overlay == Overlay.Login && (_ui.value.login.sending || _ui.value.login.submitting)) return
        loginSettings = null
        historyJob?.cancel()
        val state = _ui.value
        if (state.overlay is CloudModule) {
            _ui.update { it.copy(overlay = state.overlay.returnTo) }
            return
        }
        val parent = when (val child = state.overlay) {
            Overlay.ModelPicker -> state.modelPickerReturnId?.let(Overlay::TaskDetail) ?: Overlay.NewChat
            is Overlay.Compose -> child.taskId?.let(Overlay::TaskDetail) ?: Overlay.NewChat
            Overlay.Workspace -> state.workspace?.taskId?.let(Overlay::TaskDetail) ?: Overlay.NewChat
            // 二级设置子页：从「应用设置」进入，返回时必须回到「应用设置」而不是直接跳回主页。
            // 修复「三级页返回上级直接跳到一级」的导航错误。
            Overlay.DisplaySettings, Overlay.ConversationSettings, Overlay.Storage -> Overlay.AppSettings
            else -> null
        }
        if (parent != null) {
            _ui.update {
                it.copy(
                    overlay = parent,
                    modelPickerReturnId = null,
                    workspace = if (state.overlay is Overlay.Workspace) null else it.workspace
                )
            }
            if (parent is Overlay.TaskDetail) startHistoryWatcher(parent.id)
        } else {
            _ui.update {
                it.copy(overlay = null, history = emptyList(), replyDraft = "", modelPickerReturnId = null,
                    workspace = if (state.overlay is Overlay.Workspace) null else it.workspace)
            }
        }
    }

    fun clearToast() = _ui.update { it.copy(toast = null) }

    fun setForeground(foreground: Boolean) {
        foregroundNow = foreground
        repo.setForeground(foreground)
        if (foreground) viewModelScope.launch { repo.refreshSessions() }
    }

    // ---------- 内部 ----------

    private fun speakTaskResult(task: Task) {
        val last = _ui.value.history.lastOrNull { it.role == ChatRole.ASSISTANT }?.text
        val spoken = last?.take(200) ?: "任务「${task.title}」已完成"
        speech.speak(spoken)
    }

    private fun showToast(text: String) {
        _ui.update { it.copy(toast = text) }
        clearToastLater()
    }

    private fun clearToastLater() {
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(4000)
            _ui.update { it.copy(toast = null) }
        }
    }

    companion object {
        /** 详情页打开期间回拉历史的间隔。 */
        private const val HISTORY_REFRESH_INTERVAL = 3_000L

        /**
         * 回复在途标志的唯一收敛规则：[UiState.historyBusy] 只在当前任务仍处于执行态时保留，
         * 任务一旦终结即熄灭，避免"已完成却仍显示待回复转圈"。
         * 实时流 / 轮询 / 列表三条回调路径共用此函数，杜绝各处重复表达式漂移。
         */
        fun keepHistoryBusy(historyBusy: Boolean, active: Task?): Boolean =
            historyBusy && active?.status == TaskStatus.WORKING
    }
}

/**
 * 系统级 TTS 封装：朗读任务完成结果。
 * 手表上没有引擎时静默失败，不影响任何流程。
 */
class SpeechManager(context: Context) {

    private var tts: TextToSpeech? = null
    @Volatile
    private var ready = false

    init {
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                ready = status == TextToSpeech.SUCCESS && runCatching {
                    tts?.language = Locale.CHINA
                }.isSuccess
            }
        }
    }

    fun warmUp() { /* 初始化已在 constructor 里完成 */ }

    fun speak(text: String) {
        if (!ready) return
        runCatching {
            tts?.setSpeechRate(1.0f)
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "wb-result")
        }
    }

    fun shutdown() {
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        ready = false
    }
}
