package com.Nevkythera.NevBuddyWear.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * 云端任务数据源：手表脱离手机，直接调用 WorkBuddy「云上模式」。
 * 对话内容通过 ACP 实时更新；REST 轮询用于同步列表和恢复连接后的状态。
 */
class CloudTaskRepository(private val settings: CloudSettings) : TaskRepository {

    private val client = WorkBuddyCloudClient(settings)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pollers = ConcurrentHashMap<String, Job>()
    private val refreshing = java.util.concurrent.atomic.AtomicBoolean(false)

    /** 增量同步并发闸门：进入会话触发，一次只允许一条 syncIncrementalHistory 在跑。 */
    private val incrementalSyncing = java.util.concurrent.atomic.AtomicBoolean(false)

    /** 全量同步并发闸门：手动「同步对话」触发，一次只允许一条 syncFullHistory 在跑。 */
    private val fullSyncing = java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile
    private var lastRefreshAt = 0L

    /**
     * 历史回放进度（对齐 CloudBuddy publishReplayProgress）：由 ViewModel 绑定，
     * 只在当前打开的会话上更新「已收到 N 条」。
     */
    @Volatile
    var onHistoryProgress: ((String, Int, Int) -> Unit)? = null

    /** 回放达到用户设置轮数的提前发布回调（携带部分快照），供 VM 提前显示并熄灭动画。 */
    var onEarlyPublish: ((String, List<ChatMessage>) -> Unit)? = null

    /** 回放完成 / 云端连接就绪回调（闸门首次关闭），供 VM 与「轮数达标」做与门后熄灭遮罩。 */
    var onReplayComplete: ((String) -> Unit)? = null

    private val foregroundFlow = MutableStateFlow(true)

    private val sessions = ConcurrentHashMap<String, WorkBuddyCloudClient.Session>()

    private val serverModels = ConcurrentHashMap<String, String>()
    private val handledAsks = ConcurrentHashMap<String, AskQuestion>()

    private val stoppedIds = ConcurrentHashMap.newKeySet<String>().apply { addAll(settings.stoppedSessions) }

    private val _tasks = MutableStateFlow<List<Task>>(emptyList())
    override val tasks: StateFlow<List<Task>> = _tasks.asStateFlow()

    private val _connected = MutableStateFlow(false)
    override val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _cloudError = MutableStateFlow<String?>(null)
    override val cloudError: StateFlow<String?> = _cloudError.asStateFlow()

    private val _sessionExpired = MutableStateFlow(false)
    override val sessionExpired: StateFlow<Boolean> = _sessionExpired.asStateFlow()

    private val _modelError = MutableStateFlow<String?>(null)
    override val modelError: StateFlow<String?> = _modelError.asStateFlow()

    override fun clearModelError() {
        _modelError.value = null
    }

    init {
        client.onReplayProgress = { id, count, turns -> onHistoryProgress?.invoke(id, count, turns) }
        client.onReplayComplete = { id -> onReplayComplete?.invoke(id) }
        client.onEarlyPublish = { id, snap ->
            // 提前发布的快照只是回放中的部分态，只用于通知 VM 提前显示并熄灭动画，
            // 不写回真相源——否则这 2 轮的部分态会被 handleTasks 推到界面、覆盖更丰富的本地缓存。
            // 真相源由全量完成后的 onStreamChanged 用完整态更新。
            onEarlyPublish?.invoke(id, snap.messages)
        }
        client.onStreamChanged = { id, snapshot ->
            // 回归官方逻辑：snapshot 是 reducer 的「当前完整态」，整份替换 task.messages。
            // 不再做真相源按轮截断——渲染窗口由 TaskDetailScreen 按 historyTurns 裁剪，
            // 真相源保留官方全量语义，避免截断与全量回放互相打架导致「缺轮/重复拉」。
            var finalMessages: List<ChatMessage>? = null
            var terminal = false
            updateTask(id) { task ->
                val status = TaskStates.reconcile(
                    remote = null,
                    stream = snapshot.status,
                    streamAsk = snapshot.ask != null,
                    stopped = id in stoppedIds,
                ) ?: task.status
                if (status in setOf(TaskStatus.DONE, TaskStatus.FAILED, TaskStatus.STOPPED) &&
                    snapshot.messages.isNotEmpty()
                ) {
                    terminal = true
                    finalMessages = snapshot.messages
                }
                task.copy(
                    messages = snapshot.messages,
                    status = status,
                    ask = if (status == TaskStatus.BLOCKED) snapshot.ask ?: task.ask else null,
                    error = snapshot.error ?: task.error?.takeIf { status == TaskStatus.FAILED },
                    unread = task.unread || (status != task.status && status == TaskStatus.DONE),
                    result = mergeResult(task.result, snapshot.files)
                )
            }
            // 任务终结时的快照是稳定终态，写缓存供下次秒显；执行中的中间态不写，避免污染。
            if (terminal) finalMessages?.let { cacheCloudMessages(id, it) }
        }
        scope.launch { refreshSessions() }
        scope.launch { healthLoop() }
    }

    override suspend fun dispatch(
        prompt: String,
        env: ExecEnv,
        attachments: List<Artifact>,
        projectId: String?
    ): String = withContext(Dispatchers.IO) {
            val model = currentModel()
            val conversation = client.createConversation(prompt, model, projectId)
            val session = conversation.session ?: client.fetchSession(conversation.id)
            sessions[conversation.id] = session
            val task = Task(
                id = conversation.id,
                title = conversation.title ?: prompt,
                status = TaskStatus.WORKING,
                env = env,
                doneSteps = 0,
                totalSteps = 0
            )
            _tasks.update { listOf(task) + it }
            startPolling(conversation.id)
            // create 里的 prompt 只用来生成会话标题，首轮指令必须通过 ACP session/prompt 下发。
            deliver(conversation.id) {
                applyModel(conversation.id, session)
                client.sendPrompt(session, prompt, attachments)
            }
            conversation.id
        }

    override suspend fun reply(id: String, prompt: String, attachments: List<Artifact>) = withContext(Dispatchers.IO) {
        handledAsks.remove(id)
        setStopped(id, false)
        // B 链路：会话正在执行时，用 session/steer 把新消息注入「当前这一轮」，
        // 不打断工具、不开新轮、不取消任务——对齐官方「执行中立即发送」。
        // 服务端不支持 / steer:false / 超时都软降级回普通 session/prompt。
        val owner = client.runningOwnerRequest(id)
        if (owner != null) {
            val session = runCatching { sessionOf(id) }.getOrNull()
            if (session != null) {
                val ack = runCatching { client.steerTurn(session, prompt, attachments, owner) }.getOrNull()
                if (ack?.steered == true) {
                    FlowLogger.i("steer", "conv=$id 运行中消息已注入当前轮（owner=${ack.ownerRequestId ?: owner}），不打断、不开新轮")
                    // 注入成功：本轮仍由原 prompt 的 endTurn 收尾，不 beginTurn、不重置状态。
                    return@withContext
                }
            }
            FlowLogger.w("steer", "conv=$id steer 未受理，回退普通投递（会开新轮）")
        }
        updateTask(id) { it.copy(status = TaskStatus.WORKING, error = null, ask = null) }
        startPolling(id)
        deliver(id) {
            val session = sessionOf(id)
            applyModel(id, session)
            client.sendPrompt(session, prompt, attachments)
        }
    }

    override suspend fun answerAsk(id: String, ask: AskQuestion, picks: Map<String, AskPick>?) = withContext(Dispatchers.IO) {
        check(_tasks.value.firstOrNull { it.id == id }?.ask == ask) { "这条提问已更新" }
        client.resolveInterruption(sessionOf(id), ask, picks)
        handledAsks[id] = ask
        val stopped = picks == null && ask.rpcId == null
        if (stopped) setStopped(id, true)
        updateTask(id) { task ->
            if (task.ask == ask) task.copy(
                status = if (stopped) TaskStatus.STOPPED else TaskStatus.WORKING,
                ask = null, unread = false, error = null
            )
            else if (stopped && task.status == TaskStatus.WORKING) task.copy(status = TaskStatus.STOPPED)
            else task
        }
        startPolling(id)
    }

    override suspend fun uploadAttachment(name: String, mimeType: String, bytes: ByteArray): Artifact =
        withContext(Dispatchers.IO) { client.uploadFile(name, mimeType, bytes) }

    override suspend fun downloadArtifact(artifact: Artifact, conversationId: String?): ByteArray =
        withContext(Dispatchers.IO) { client.downloadArtifact(artifact, conversationId) }

    // 回归官方：loadHistory 直接返回 client.loadHistory(id)（复用存活连接的 reducer 快照），
    // 不再重建连接、不再按轮增量合并。缓存仅用于进入会话秒显，顺手回写、不影响同步语义。
    override suspend fun loadHistory(id: String): List<ChatMessage> = withContext(Dispatchers.IO) {
        val history = client.loadHistory(id)
        if (history.isNotEmpty()) cacheCloudMessages(id, history)
        history
    }

    /**
     * 强制重建连接、重新回放历史（重开已缓存会话的自动同步用）。
     *
     * [loadHistory] 在连接还 alive 时直接复用旧 reducer 快照，会话离开期间云端新产生的
     * 消息进不到那份快照；这里先关掉旧连接再 [client.reloadHistory] 重建，拿到的才是最新。
     */
    override suspend fun reloadHistory(id: String): List<ChatMessage> = withContext(Dispatchers.IO) {
        val snap = client.reloadHistory(id)
        if (snap.messages.isNotEmpty()) cacheCloudMessages(id, snap.messages)
        snap.messages
    }

    /**
     * 把合并后的消息写回仓库真相源。ViewModel 的 handleTasks 用 task.messages 覆盖
     * _ui.history，所以历史同步必须先写这里，否则会被下一次 tasks emit 冲掉。
     */
    override fun commitHistory(id: String, messages: List<ChatMessage>) {
        if (messages.isEmpty()) return
        // 加载后按用户设置轮数截断真相源：内存里只留最近 N 轮，避免长会话 OOM，
        // 界面也自然只显示 N 轮（渲染层裁剪作为双保险保留）。
        val trimmed = trimRecentTurns(messages, settings.historyTurns)
        updateTask(id) { it.copy(messages = trimmed) }
        cacheCloudMessages(id, trimmed)
    }

    /**
     * 打开任务时先读本地缓存秒显（从 CloudBuddy 的 cachedHistoryFor 移植）。
     * 缓存是「已下载部分」，只在显示时取用，绝不因条数多就删文件——删了下次得整段重拉。
     */
    override fun cachedMessages(id: String): List<ChatMessage> {
        if (!settings.cloudMessageCacheEnabled) return emptyList()
        return runCatching { settings.messageCache.messages(id) }.getOrDefault(emptyList())
    }

    /** 供详情页自动 watcher 调用：只刷新权威执行状态，不拉消息、不重建连接。 */
    override suspend fun refreshConversationState(id: String): Boolean = refreshRemoteState(id)

    /**
     * 冷启动分段加载（官方 Web 端同款，替代 session/load 全量回放）：
     * 1) 先下 `{id}_last_round.jsonl`（只有最近一轮）→ 按轮合并、先推一次界面，让异步动画
     *    尽快结束、用户秒见最新内容；
     * 2) 再静默下 `{id}.jsonl`（全量历史）→ 按轮合并（本地正在输出的轮原样保留）；
     * 3) 用全量帧给 ACP 连接播种 + session/resume 绑定活会话，从此走实时流。
     *
     * 任何一步抛错都由调用方回落传统 session/load 路径，功能不退化。
     *
     * @return 新增消息条数（相对 [base]）。
     */
    private suspend fun syncFromCloudSnapshot(
        id: String,
        base: List<ChatMessage>,
        onSync: (List<ChatMessage>, Int) -> Unit
    ): Int {
        // 真机验证结论：三条快路径全部不可用——
        //   ① CA2 直下：服务端 file not found（功能未启用）；
        //   ② session/resume：initialize 响应只声明 agentCapabilities.loadSession，
        //      没有 sessionCapabilities.resume，服务端不支持；
        //   ③ 官方 Web historyMode=session-load，也不用直下。
        // 因此回归到唯一可靠的 session/load：建连+回放后取权威快照，按轮合并。
        // 缓存秒开由 ViewModel.openTask 保证（进入会话立即显示本地缓存），这里只静默补齐。
        val started = System.currentTimeMillis()
        SyncDiagnostics.log("sync", "loadHistory 调用开始 conv=$id")
        val remote = runCatching { client.loadHistory(id) }.getOrElse {
            SyncDiagnostics.log("sync", "同步失败 conv=$id ${it::class.java.simpleName}: ${it.message} cost=${System.currentTimeMillis() - started}ms")
            emptyList()
        }
        SyncDiagnostics.log("sync", "loadHistory 返回 conv=$id remote=${remote.size} cost=${System.currentTimeMillis() - started}ms")
        if (fullSyncing.get()) return 0
        val merged = mergeIncrementalMessages(base, remote)
        val added = merged.size - base.size
        commitHistory(id, merged)
        withContext(Dispatchers.Main) { onSync(merged, added) }
        SyncDiagnostics.log("sync", "同步完成 conv=$id remote=${remote.size} added=$added cost=${System.currentTimeMillis() - started}ms")
        return added
    }

    /**
     * 增量同步（进入会话自动触发）：只补本地缺失的轮次，绝不打断执行中的会话。
     *
     * 与 CloudBuddy 的关键差异（批判其缺陷后刻意不照搬）：
     * - CloudBuddy 在「执行中」直接跳过增量同步，这里不跳过——正在输出的那一轮由
     *   [mergeIncrementalMessages] 按轮一并纳入；
     * - 不重建连接：[client.loadHistory] 走 [WorkBuddyCloudClient.linkOf] 复用活连接，
     *   只有连接已僵死时才重建。绝不 close 一条正在推流的活连接——这正是「同步到一半
     *   断开然后重新同步」的根因；
     * - 不做 cacheIsFresh 快速返回：哪怕缓存看起来新，也取一次快照按轮对账，
     *   根治「重开已缓存会话不同步」。
     *
     * @return 新增的消息条数（0 表示已检查但无新内容）。
     */
    override suspend fun syncIncrementalHistory(
        id: String,
        local: List<ChatMessage>,
        onSync: (List<ChatMessage>, Int) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        if (!settings.isLoggedIn) return@withContext 0
        // 全量同步（手动「同步对话」）进行中，增量必须让路：全量正重建连接并回放，
        // 此刻 loadHistory 会拿到回放中的部分快照，写回会覆盖完整回放、清零进度。
        // 双闸门互斥，兜住 ViewModel 层历史状态判断的竞态窗口。
        if (fullSyncing.get()) return@withContext 0
        // 增量同步可能被 watcher 轮询与进入会话同时触发，同一会话只允许一条在跑。
        if (!incrementalSyncing.compareAndSet(false, true)) return@withContext 0
        try {
            // 拿闸门后再查一次：恰在全量启动瞬间拿到增量闸门的，仍要放弃这轮。
            if (fullSyncing.get()) return@withContext 0
            // 权威状态单独走会话详情接口（不重建连接），这样执行中的 WORKING/ask 也能刷新。
            refreshRemoteState(id)
            // 取快照期间全量可能已启动并重建连接，此时快照是部分回放，绝不能写回。
            if (fullSyncing.get()) return@withContext 0
            val base = local.ifEmpty { _tasks.value.firstOrNull { it.id == id }?.messages.orEmpty() }

            // 冷启动（无活连接）：走官方同款「云盘 JSONL 直下 + session/resume」分段加载，
            // 不再触发 session/load 从头回放。任一步失败都记录原因，再回落下面的传统路径。
            val hasLive = client.hasLink(id)
            SyncDiagnostics.log("sync", "增量同步 conv=$id hasLink=$hasLive local=${local.size} base=${base.size}")
            val fast = if (!hasLive) runCatching {
                SyncDiagnostics.log("sync", "冷启动快路径开始 conv=$id")
                val result = syncFromCloudSnapshot(id, base, onSync)
                SyncDiagnostics.log("sync", "冷启动快路径成功 conv=$id added=$result → 免全量回放")
                result
            }.onFailure { t ->
                SyncDiagnostics.log("sync", "降级: 快路径失败 conv=$id ${t::class.java.simpleName}: ${t.message} → 回退 session/load 全量回放")
            }.getOrNull()
            else {
                SyncDiagnostics.log("sync", "复用活连接 conv=$id（非冷启动，未走快路径）")
                null
            }
            if (fast != null) return@withContext fast

            // 传统路径：复用活连接拿快照（或冷启动快路径失败后的 session/load 回放）。
            val remote = runCatching { client.loadHistory(id) }.getOrDefault(emptyList())
            if (fullSyncing.get()) return@withContext 0
            val merged = mergeIncrementalMessages(base, remote)
            val added = merged.size - base.size

            if (added > 0 || remote.isNotEmpty()) {
                // 先写回 task.messages 真相源，否则 handleTasks 会用旧消息覆盖 _ui.history。
                commitHistory(id, merged)
            }
            withContext(Dispatchers.Main) { onSync(merged, added) }
            added
        } finally {
            incrementalSyncing.set(false)
        }
    }

    /**
     * 全量同步（手动「同步对话」）：重建连接、完整回放、整份替换本地消息与缓存。
     *
     * 与增量同步的区别：这里**刻意**重建连接并清空缓存——用户主动要求「对齐云端最新」，
     * 需要丢弃本地可能残留的幽灵消息（云端已删、或旧回放的部分快照）。
     */
    override suspend fun syncFullHistory(
        id: String,
        onSync: (List<ChatMessage>) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (!settings.isLoggedIn) return@withContext false
        if (!fullSyncing.compareAndSet(false, true)) return@withContext false
        try {
            // 等已在跑的增量同步收尾（本地快照操作，很快）。否则它可能在这期间 commitHistory
            // 部分快照，随后被 handleTasks 覆盖到刚回放完成的 history 上。
            withTimeoutOrNull(1_000L) {
                while (incrementalSyncing.get()) kotlinx.coroutines.delay(20)
            }
            // 状态先取：reloadHistory 会关掉旧连接，之后 liveSnapshot 拿不到实时 ask。
            refreshRemoteState(id)
            // 清缓存：全量要以云端完整回放为准，不让累积缓存的旧内容残留。
            if (settings.cloudMessageCacheEnabled) settings.messageCache.clear(id)
            val snap = client.reloadHistory(id)
            // 只保留用户设置轮数：服务端仍全量回放（协议限制），但真相源立刻截断，
            // 内存与界面都只留最近 N 轮——根治长会话合并时的 OOM 与「显示几十轮」。
            val full = trimRecentTurns(snap.messages, settings.historyTurns)
            updateTask(id) { it.copy(messages = full) }
            if (full.isNotEmpty()) cacheCloudMessages(id, full)
            withContext(Dispatchers.Main) { onSync(full) }
            true
        } finally {
            fullSyncing.set(false)
        }
    }

    /**
     * 刷新单条会话的「权威执行状态」（status / ask / error / result / title / unread）。
     *
     * 为什么单独走 [WorkBuddyCloudClient.getConversation] 而不是复用 reloadHistory 的快照：
     * 重建连接回放历史期间 replaying=true，[AcpEvents.accept] 里所有状态事件
     * （session_info_update / state_update / endTurn / ask）都被 history/replaying 守卫过滤，
     * 回放快照里的 status/ask 恒为 null——这就是增量拉取「拉不到执行中状态」的根因。
     * 会话详情接口返回服务端权威状态，且与 [startPolling] 的落库语义完全一致。
     *
     * 本方法不重建 ACP 连接，不会打断正在流式输出的内容；失败静默（保留现状）。
     *
     * @return 是否成功取到并落库了远端状态。
     */
    private suspend fun refreshRemoteState(id: String): Boolean {
        if (!settings.isLoggedIn) return false
        val remote = withContext(Dispatchers.IO) {
            runCatching { client.getConversation(id) }.getOrNull()
        } ?: return false
        val stream = client.liveSnapshot(id)
        val remoteStatus = remote.status.toTaskStatusOrNull()
        val reconciled = reconciledStatus(id, remoteStatus, stream, remote.ask)
        if (reconciled == TaskStatus.WORKING) remote.session?.let { sessions[id] = it }
        updateTask(id) { t ->
            val status = reconciled?.takeUnless {
                t.status == TaskStatus.STOPPED && it == TaskStatus.WORKING
            } ?: t.status
            t.copy(
                status = status,
                title = remote.title ?: t.title,
                error = if (status == TaskStatus.FAILED) (t.error ?: "云端执行失败") else t.error,
                unread = status == TaskStatus.DONE || status == TaskStatus.FAILED ||
                    (status == TaskStatus.BLOCKED && t.ask == null),
                ask = if (status == TaskStatus.BLOCKED) (stream?.ask ?: remote.ask ?: t.ask) else null,
                result = if (status == TaskStatus.DONE) cloudResult(remote, t.result)
                    else mergeResult(t.result, remote.artifacts)
            )
        }
        return true
    }

    /**
     * 把消息快照写进本地缓存（供下次秒显）。
     * 累积「只增不减 + 内容去重」由 [MessageCache.replace] 保证，失败静默。
     */
    private fun cacheCloudMessages(id: String, messages: List<ChatMessage>) {
        if (!settings.cloudMessageCacheEnabled) return
        if (messages.isEmpty()) return
        runCatching {
            settings.messageCache.replace(id, messages)
            settings.messageCache.setStamp(id, System.currentTimeMillis())
        }
    }

    override suspend fun listWorkspaceDir(id: String, path: String): List<SandboxEntry> =
        withContext(Dispatchers.IO) {
            fun list(session: WorkBuddyCloudClient.Session): List<SandboxEntry> {
                val endpoint = session.dataEndpoint?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("会话缺少沙箱文件服务地址")
                return SandboxFiles.listDir(endpoint, session.token, path)
            }
            fun refresh() = client.fetchSession(id).also { sessions[id] = it }

            val cached = sessionOf(id)
            if (cached.dataEndpoint.isNullOrBlank()) return@withContext list(refresh())
            try {
                list(cached)
            } catch (e: SandboxFiles.ListFailure) {
                if (e.status !in setOf(401, 403, 404)) throw e
                val renewed = refresh()
                if (renewed.dataEndpoint == cached.dataEndpoint && renewed.token == cached.token) throw e
                list(renewed)
            }
        }

    override suspend fun listModels(): List<RemoteModel> =
        withContext(Dispatchers.IO) { client.listModels(settings.enterpriseId) }

    override suspend fun remoteModel(id: String): String? =
        withContext(Dispatchers.IO) { runCatching { client.getConversation(id)?.model }.getOrNull() }

    suspend fun searchSessions(title: String): List<String> = withContext(Dispatchers.IO) {
        val matches = client.listConversations(size = 50, title = title)
        _tasks.update { current ->
            val known = current.mapTo(mutableSetOf()) { it.id }
            current + matches.filter { known.add(it.id) }.map { it.toTask(ExecEnv.CLOUD) }
        }
        matches.map { it.id }
    }

    internal suspend fun ensureConversation(id: String): Boolean = withContext(Dispatchers.IO) {
        if (_tasks.value.any { it.id == id }) return@withContext true
        val task = client.getConversation(id)?.toTask(ExecEnv.CLOUD) ?: return@withContext false
        _tasks.update { list -> if (list.any { it.id == id }) list else list + task }
        true
    }

    override suspend fun renameSession(id: String, title: String) = withContext(Dispatchers.IO) {
        client.renameConversation(id, title)
        updateTask(id) { it.copy(title = title) }
    }

    override suspend fun archiveTask(id: String) = withContext(Dispatchers.IO) {
        client.archiveConversation(id)
        forget(id)
    }

    override suspend fun deleteTask(id: String) = withContext(Dispatchers.IO) {
        client.deleteConversation(id)
        forget(id)
    }

    override suspend fun listAgents(): List<RemoteAgent> =
        withContext(Dispatchers.IO) { client.listAgents() }

    override suspend fun checkinStatus(): CheckinInfo =
        withContext(Dispatchers.IO) { client.checkinStatus() }

    override suspend fun claimCheckin(): CheckinInfo =
        withContext(Dispatchers.IO) { client.claimCheckin() }

    private fun forget(id: String) {
        pollers.remove(id)?.cancel()
        sessions.remove(id)
        setStopped(id, false)
        _tasks.update { list -> list.filterNot { it.id == id } }
    }

    override fun applyModelNow(id: String) {
        scope.launch { runCatching { applyModel(id, sessionOf(id)) } }
    }

    override fun applyModelConfigNow(id: String) {
        scope.launch { runCatching { applyModelConfig(id, sessionOf(id)) } }
    }

    /**
     * 把当前模型在本机记忆的思考强度 / 上下文窗口下发到会话连接。
     * 只下发用户显式选过的项（null=跟随云端默认，此时不碰 set_config_option）。
     * 每项单独 runCatching：老连接不支持某个 configId 时不影响另一项与发消息。
     */
    private fun applyModelConfig(id: String, session: WorkBuddyCloudClient.Session) {
        val model = currentModel()
        settings.thoughtLevelFor(model)?.let { level ->
            runCatching { client.setConfigOption(session, "thought_level", level) }
                .onFailure { FlowLogger.w("acp", "下发 thought_level 失败 conv=$id: ${it.message}") }
        }
        settings.contextWindowFor(model)?.let { tokens ->
            runCatching { client.setConfigOption(session, "context_window", tokens.toString()) }
                .onFailure { FlowLogger.w("acp", "下发 context_window 失败 conv=$id: ${it.message}") }
        }
    }

    override fun stop(id: String) {
        pollers.remove(id)?.cancel()
        setStopped(id, true)
        updateTask(id) { it.copy(status = TaskStatus.STOPPED, unread = false, ask = null) }
        scope.launch {
            repeat(2) { attempt ->
                if (runCatching { client.cancelTurn(sessionOf(id)) }.isSuccess) return@launch
                if (attempt == 0) {
                    sessions.remove(id)
                    delay(500)
                }
            }
        }
    }

    override suspend fun retry(id: String) = withContext(Dispatchers.IO) {
        handledAsks.remove(id)
        val prompt = _tasks.value.firstOrNull { it.id == id }?.title.orEmpty()
        setStopped(id, false)
        updateTask(id) { it.copy(status = TaskStatus.WORKING, error = null) }
        startPolling(id)
        deliver(id) {
            val session = sessionOf(id)
            applyModel(id, session)
            client.sendPrompt(session, prompt)
        }
    }

    override fun markRead(id: String) {
        updateTask(id) { it.copy(unread = false) }
    }

    override fun markDownloaded(taskId: String, uri: String, localPath: String) {
        updateTask(taskId) { t ->
            val files = t.result?.files.orEmpty().map { if (it.uri == uri) it.copy(localPath = localPath) else it }
            t.copy(result = t.result?.copy(files = files))
        }
    }

    fun close() {
        client.closeAllLinks()
        scope.cancel()
    }

    override fun setForeground(foreground: Boolean) {
        foregroundFlow.value = foreground
    }

    override suspend fun refreshSessions() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (now - lastRefreshAt < REFRESH_MIN_INTERVAL) return@withContext
        if (!refreshing.compareAndSet(false, true)) return@withContext
        lastRefreshAt = now
        try {
            refreshList()
        } finally {
            refreshing.set(false)
        }
    }

    // ---------- 云端项目（BETA） ----------

    override suspend fun listProjects(): List<Project> = withContext(Dispatchers.IO) {
        runCatching { client.listProjects() }.getOrDefault(emptyList())
    }

    override suspend fun createProject(name: String, instruction: String): Project =
        withContext(Dispatchers.IO) { client.createProject(name, instruction) }

    override suspend fun deleteProject(id: String) = withContext(Dispatchers.IO) {
        client.deleteProject(id)
    }

    override suspend fun renameProject(id: String, name: String) = withContext(Dispatchers.IO) {
        client.renameProject(id, name)
    }

    override suspend fun listProjectActivities(projectId: String): List<ProjectActivity> =
        withContext(Dispatchers.IO) { runCatching { client.listProjectActivities(projectId) }.getOrDefault(emptyList()) }

    override suspend fun listProjectTasks(projectId: String): List<ProjectTask> =
        withContext(Dispatchers.IO) { runCatching { client.listProjectTasks(projectId) }.getOrDefault(emptyList()) }

    override suspend fun listProjectAutomations(projectId: String): List<ProjectAutomation> =
        withContext(Dispatchers.IO) { runCatching { client.listProjectAutomations(projectId) }.getOrDefault(emptyList()) }

    override suspend fun projectDriveConnected(projectId: String): Boolean =
        withContext(Dispatchers.IO) { runCatching { client.projectDriveConnected(projectId) }.getOrDefault(false) }

    override suspend fun projectDriveToken(projectId: String): DriveToken =
        withContext(Dispatchers.IO) { runCatching { client.projectDriveToken(projectId) }.getOrDefault(DriveToken()) }

    override suspend fun listDriveDir(
        token: DriveToken, parentId: String, cursor: String
    ): WorkBuddyCloudClient.DriveDirResult =
        withContext(Dispatchers.IO) {
            runCatching { client.listDriveDir(token, parentId, cursor) }
                .getOrDefault(WorkBuddyCloudClient.DriveDirResult(emptyList()))
        }

    override suspend fun listProjectTodos(projectId: String): List<ProjectTodo> =
        withContext(Dispatchers.IO) { runCatching { client.listProjectTodos(projectId) }.getOrDefault(emptyList()) }

    // ---------- 内部 ----------

    private fun sessionOf(id: String): WorkBuddyCloudClient.Session =
        sessions[id] ?: client.fetchSession(id).also { sessions[id] = it }

    private fun currentModel(): String =
        settings.selectedModel.ifBlank { WorkBuddyCloudClient.DEFAULT_MODEL }

    private fun applyModel(id: String, session: WorkBuddyCloudClient.Session) {
        if (!client.hasLink(id)) serverModels.remove(id)
        val model = currentModel()
        // 模型变了才下发 session/set_model；但强度/窗口是会话级配置，每次连接建立后都要同步，
        // 故放在短路之外——幂等且软失败，重复下发无副作用。
        if (serverModels[id] != model) {
            runCatching { client.setModel(session, model) }
                .onSuccess {
                    serverModels[id] = model
                    _modelError.value = null
                }
                .onFailure { e ->
                    val msg = e.message.orEmpty()
                    _modelError.value = if (msg.contains("service info not found") || msg.contains("400")) {
                        "云端不支持「$model」，请重新选择模型"
                    } else {
                        "模型设置失败：" + msg.take(60)
                    }
                }
        }
        applyModelConfig(id, session)
    }

    private fun deliver(id: String, call: () -> Unit) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) { call() }
                FlowLogger.i("send", "deliver 完成 conv=$id")
            } catch (e: java.io.IOException) {
                // A lost response does not mean the accepted task stopped on the server.
                FlowLogger.w("send", "deliver 连接中断 conv=$id ${e::class.java.simpleName}: ${e.message}")
                updateTask(id) { it.copy(error = "连接中断，正在重新同步云端进度") }
            } catch (e: Exception) {
                FlowLogger.e("send", "deliver 失败 conv=$id ${e::class.java.simpleName}: ${e.message}")
                updateTask(id) {
                    it.copy(status = TaskStatus.FAILED,
                        error = "指令下发失败：" + (e.message ?: e.javaClass.simpleName).take(60))
                }
            }
        }
    }

    private suspend fun refreshList() {
        runCatching { client.listConversations() }
            .onSuccess { remote ->
                markHealthy()
                if (remote.isNotEmpty()) {
                    _tasks.update { local -> merge(local, remote) }
                }
                _tasks.value
                    .filter { it.status == TaskStatus.WORKING && !pollers.containsKey(it.id) }
                    .forEach { startPolling(it.id) }
            }
            .onFailure { markUnhealthy(it) }
    }

    private suspend fun healthLoop() {
        while (scope.isActive) {
            if (!_connected.value) {
                foregroundFlow.first { it }
                runCatching { client.listConversations(size = 1) }
                    .onSuccess { markHealthy() }
                    .onFailure { markUnhealthy(it) }
            }
            delay(HEALTH_INTERVAL)
            client.trimLinks(LINK_IDLE_TTL)
        }
    }

    private fun markHealthy() {
        _connected.value = true
        _cloudError.value = null
    }

    private fun markUnhealthy(error: Throwable) {
        _connected.value = false
        _cloudError.value = when (error) {
            is SessionExpiredException -> {
                _sessionExpired.value = true
                "登录已过期，请重新登录"
            }
            is java.net.UnknownHostException, is java.net.ConnectException -> "网络不可用，请检查手表网络"
            is java.net.SocketTimeoutException -> "请求超时，请稍后重试"
            is javax.net.ssl.SSLException -> "网络连接不安全，请检查网络"
            else -> (error.message ?: error.javaClass.simpleName).take(80)
        }
    }

    private fun startPolling(id: String) {
        pollers.remove(id)?.cancel()
        pollers[id] = scope.launch {
            var backoff = INITIAL_POLL_INTERVAL
            while (isActive) {
                if (settings.extremeSaver) {
                    foregroundFlow.first { it }
                    val wentBackground = withTimeoutOrNull(backoff) { foregroundFlow.first { !it } }
                    if (wentBackground != null) continue
                } else {
                    delay(backoff)
                }

                val remote = runCatching { client.getConversation(id) }.getOrNull()
                if (remote == null) {
                    FlowLogger.w("poll", "conv=$id 轮询失败(返回null) backoff=$backoff")
                    backoff = (backoff * 2).coerceAtMost(maxPollInterval())
                    continue
                }
                val stream = client.liveSnapshot(id)
                val polledStatus = remote.status.toTaskStatusOrNull()
                val remoteStatus = reconciledStatus(id, polledStatus, stream, remote.ask)
                runCatching {
                    if (FlowLogger.currentLevel() == FlowLogger.LEVEL_ALL) {
                        FlowLogger.i("poll", "conv=$id remoteStatus=${remote.status} polled=$polledStatus " +
                            "streamStatus=${stream?.status} ask=${remote.ask != null || stream?.ask != null} " +
                            "remoteStatusFinal=$remoteStatus linkAlive=${client.hasLink(id)}")
                    }
                }
                if (remoteStatus == TaskStatus.WORKING) remote.session?.let { sessions[id] = it }
                updateTask(id) { t ->
                    val status = remoteStatus?.takeUnless {
                        t.status == TaskStatus.STOPPED && it == TaskStatus.WORKING
                    } ?: t.status
                    t.copy(
                        status = status,
                        title = remote.title ?: t.title,
                        error = if (status == TaskStatus.FAILED) (t.error ?: "云端执行失败") else t.error,
                        unread = status == TaskStatus.DONE || status == TaskStatus.FAILED ||
                            (status == TaskStatus.BLOCKED && t.ask == null),
                        ask = if (status == TaskStatus.BLOCKED) (stream?.ask ?: remote.ask ?: t.ask) else null,
                        result = if (status == TaskStatus.DONE) cloudResult(remote, t.result)
                            else mergeResult(t.result, remote.artifacts)
                    )
                }
                val now = _tasks.value.firstOrNull { it.id == id }?.status
                if (now == null || now.isTerminal()) return@launch
                backoff = (backoff * 2).coerceAtMost(maxPollInterval())
            }
        }
    }

    private fun cloudResult(
        remote: WorkBuddyCloudClient.RemoteConversation,
        prev: TaskResult?
    ): TaskResult {
        val downloaded = prev?.files.orEmpty()
            .mapNotNull { f -> f.localPath?.let { f.uri to it } }
            .toMap()
        val files = (prev?.files.orEmpty() + remote.artifacts).distinctBy { it.uri }.map { a ->
            downloaded[a.uri]?.let { a.copy(localPath = it) } ?: a
        }
        val points = buildList {
            add("任务已在云端完成")
            if (files.isNotEmpty()) add("已产出 ${files.size} 个文件")
        }
        return TaskResult(points = points, files = files)
    }

    private fun mergeResult(prev: TaskResult?, incoming: List<Artifact>): TaskResult? {
        if (incoming.isEmpty()) return prev
        val filesByUri = prev?.files.orEmpty().associateByTo(linkedMapOf()) { it.uri }
        incoming.forEach { file ->
            filesByUri[file.uri] = file.copy(localPath = filesByUri[file.uri]?.localPath ?: file.localPath)
        }
        val files = filesByUri.values.toList()
        return TaskResult(prev?.points.orEmpty(), files)
    }

    private fun TaskStatus.isTerminal() =
        this == TaskStatus.DONE || this == TaskStatus.FAILED || this == TaskStatus.STOPPED

    private fun maxPollInterval(): Long =
        if (settings.extremeSaver) SAVER_MAX_POLL_INTERVAL else MAX_POLL_INTERVAL

    private fun updateTask(id: String, transform: (Task) -> Task) {
        _tasks.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    /**
     * 统一的状态合成入口（委托 TaskStates.reconcile）。三条路径共用同一套优先级：
     * stopped > 流提问(BLOCKED) > 流状态 > REST 状态；"已答复的 BLOCKED"按 WORKING 处理。
     * 这里只负责把 repo 侧的 handledAsk 事实折算成布尔，不再自己复刻优先级。
     */
    private fun reconciledStatus(
        id: String,
        remoteStatus: TaskStatus?,
        stream: AcpSnapshot?,
        remoteAsk: AskQuestion?,
        stopped: Boolean = id in stoppedIds
    ): TaskStatus? {
        val handled = handledAsks[id]
        val blockedButHandled = handled != null &&
            (remoteAsk?.requestId == null || remoteAsk.requestId == handled.requestId)
        return TaskStates.reconcile(
            remote = remoteStatus,
            stream = stream?.status,
            streamAsk = stream?.ask != null,
            blockedButHandled = blockedButHandled,
            stopped = stopped,
        )
    }

    private fun merge(local: List<Task>, remote: List<WorkBuddyCloudClient.RemoteConversation>): List<Task> {
        val remoteIds = remote.map { it.id }.toSet()
        val localById = local.associateBy { it.id }
        val merged = remote.map { conversation ->
            val r = conversation.toTask(ExecEnv.CLOUD)
            val l = localById[r.id] ?: return@map r
            val remoteStatus = TaskStates.parse(conversation.status)
            val keepStopped = r.id in stoppedIds || (l.status == TaskStatus.STOPPED && remoteStatus == TaskStatus.WORKING)
            val stream = client.liveSnapshot(r.id)
            val status = reconciledStatus(r.id, remoteStatus, stream, r.ask, keepStopped)
                ?: l.status
            r.copy(
                status = status,
                ask = if (status == TaskStatus.BLOCKED) stream?.ask ?: r.ask ?: l.ask else null,
                result = r.result ?: l.result,
                messages = l.messages,
                unread = if (keepStopped) false else r.unread
            )
        }
        return merged + local.filter { it.id !in remoteIds }
    }

    private fun WorkBuddyCloudClient.RemoteConversation.toTask(env: ExecEnv): Task {
        val status = TaskStates.resolve(this.status.toTaskStatusOrNull() ?: TaskStatus.DONE, null, id in stoppedIds)!!
        return Task(
            id = id,
            title = title ?: "云端任务",
            status = status,
            env = env,
            doneSteps = 0,
            totalSteps = 0,
            error = if (status == TaskStatus.FAILED) "云端执行失败" else null,
            ask = if (status == TaskStatus.BLOCKED) ask else null,
            result = if (status == TaskStatus.DONE) cloudResult(this, null) else null
        )
    }

    private fun String.toTaskStatusOrNull(): TaskStatus? = TaskStates.parse(this)

    @Synchronized private fun setStopped(id: String, stopped: Boolean) {
        if (stopped) stoppedIds.add(id) else stoppedIds.remove(id)
        settings.stoppedSessions = stoppedIds.toSet()
    }

    private companion object {
        const val INITIAL_POLL_INTERVAL = 2_000L
        const val MAX_POLL_INTERVAL = 8_000L
        const val SAVER_MAX_POLL_INTERVAL = 30_000L
        const val HEALTH_INTERVAL = 60_000L
        const val LINK_IDLE_TTL = 15 * 60_000L
        const val REFRESH_MIN_INTERVAL = 15_000L
        /** resume 快路径等待服务端推 isSnapshot 最新态的上限（验证用，宁短勿长）。 */
        const val RESUME_SNAPSHOT_WAIT_MS = 4_000L
    }
}
