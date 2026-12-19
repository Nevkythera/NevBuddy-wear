package com.Nevkythera.NevBuddyWear.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * WorkBuddy「云上模式」客户端。端点与信封取自 web 端（workbuddy.cn/app）前端 bundle，
 * 统一信封：`{code, msg, data}`，`code == 0`（或缺省）为成功。
 *
 * 链路：
 *  1. 下达任务   POST {base}/console/as/conversations/ body `{prompt, model, plugins[]}`
 *  2. 取接入点   GET  {base}/console/as/conversations/{id}/session
 *  3. 看进度     GET  {base}/console/as/conversations/{id}（状态兜底轮询）
 *  4. 下发/追问  ACP：GET `link`（Accept: text/event-stream）取响应头 `Acp-Connection-Id`，
 *                再 POST JSON-RPC 2.0 `session/prompt`；中断用 `session/cancel`。
 */
class WorkBuddyCloudClient(private val settings: CloudSettings) {

    /** 刚上传文件的原始字节，供随后的 prompt 内联图片用（只留最近几个）。 */
    private val uploadCache = object : LinkedHashMap<String, ByteArray>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean =
            size > MAX_CACHED_UPLOADS
    }

    data class Session(
        val conversationId: String,
        val link: String,
        val token: String,
        val cwd: String?,
        val sandboxId: String? = null,
        /** 沙箱数据网关，附件要 POST 到这里的 `/files` 才能被 agent 读到。 */
        val dataEndpoint: String? = null,
        val sessionId: String = conversationId,
        /** 云盘历史快照定位用的 runtime_id（官方：会话对象的 runtime_id/runtimeId）。 */
        val runtimeId: String? = null
    )

    data class RemoteConversation(
        val id: String,
        val title: String?,
        val status: String,
        val session: Session? = null,
        val model: String? = null,
        val artifacts: List<Artifact> = emptyList(),
        val ask: AskQuestion? = null,
        /** 云盘历史文件名用的 session_id（官方：会话对象的 session_id/sessionId）。 */
        val sessionId: String? = null,
        /** 云盘历史快照 runtime_id（官方：会话对象的 runtime_id/runtimeId）。 */
        val runtimeId: String? = null,
        /** 云盘历史下载可选 project_id（官方：会话对象的 project_id/projectId）。 */
        val projectId: String? = null
    )

    // ---------- 登录态 ----------

    fun probe(): Boolean = runCatching {
        callEnvelope("GET", "/console/as/conversations/?type=cloud&page=1&size=1", null)
    }.getOrNull() != null

    data class AccountProfile(val nickname: String, val avatarUrl: String)

    /** Same account endpoint and avatar fields used by the official web client. */
    fun fetchAccountProfile(): AccountProfile? {
        val accounts = callEnvelope("GET", "/console/accounts", null)?.optJSONArray("accounts") ?: return null
        val entries = (0 until accounts.length()).mapNotNull { accounts.optJSONObject(it) }
        val account = entries.firstOrNull { it.optString("type") == "personal" }
            ?: entries.firstOrNull() ?: return null
        fun field(name: String) = account.optString(name).trim().takeUnless { it == "null" }.orEmpty()
        val avatar = field("avatarUrl").ifBlank { field("avatar_url") }
        val url = avatar.takeIf { it.isNotBlank() }?.let { URL(URL(base() + "/"), it) }
        return AccountProfile(field("nickname"), url?.takeIf { it.protocol == "https" }?.toString().orEmpty())
    }

    /** Growth Center reads the account profile, energy balance and task list separately. */
    fun fetchGrowthPlan(): GrowthPlan {
        val profile = checkNotNull(callEnvelope("GET", "/v2/activity/growth/profile", null))
        val energy = checkNotNull(callEnvelope("GET", "/activity/growth/energy", null))
        val hasBuddy = runCatching {
            toolData("GET", "/activity/growth/buddy/list").optJSONArray("buddies")?.length()?.let { it > 0 }
        }.getOrNull() == true
        val tasks = checkNotNull(
            callEnvelope("GET", "/v2/activity/growth/tasks", null)?.optJSONArray("tasks")
        )
        return GrowthPlan(
            level = profile.getInt("level"),
            levelName = profile.optString("level_name").takeUnless { it == "null" }.orEmpty(),
            completed = profile.getInt("completed"),
            total = profile.getInt("total"),
            energy = energy.getInt("balance"),
            tasks = (0 until tasks.length()).mapNotNull { index ->
                val task = tasks.optJSONObject(index) ?: return@mapNotNull null
                val title = task.optString("title").takeIf { it.isNotBlank() && it != "null" }
                    ?: return@mapNotNull null
                val progress = task.optJSONObject("progress")
                GrowthTask(
                    title = title,
                    status = task.optString("accept_status"),
                    locked = task.optBoolean("locked") ||
                        (!hasBuddy && task.optString("task_code") !in setOf("first_buddy", "RichMeow_Chat")),
                    current = progress?.optInt("current") ?: 0,
                    target = progress?.optInt("target") ?: 0,
                    energy = task.optInt("reward_energy"),
                    code = task.optString("task_code"),
                    type = task.optString("task_type"),
                    hasReward = task.optBoolean("has_reward", true)
                )
            }
        )
    }

    internal fun updateGrowthTask(task: GrowthTask) {
        when {
            task.canAccept -> toolMutation(
                "POST", "/activity/growth/tasks/accept",
                JSONObject().put("task_codes", JSONArray().put(task.code))
            )
            task.canClaim -> toolMutation("POST", "/activity/growth/tasks/${segment(task.code)}/claim")
            else -> error("This growth task is not actionable")
        }
    }

    // ---------- 项目（BETA） ----------

    /**
     * 拉取云端项目列表。端点与字段取自 web 控制台前端 bundle（`/console/as/projects`）。
     * 统一信封 data 可能是数组，也可能是 `{items:[...]}` / `{projects:[...]}`，统一兼容。
     */
    fun listProjects(): List<Project> {
        val data = callEnvelope("GET", "/console/as/projects", null) ?: return emptyList()
        val arr = when {
            data is JSONArray -> data
            data.optJSONArray("items") != null -> data.optJSONArray("items")
            data.optJSONArray("projects") != null -> data.optJSONArray("projects")
            data.optJSONArray("list") != null -> data.optJSONArray("list")
            else -> null
        } ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .map { Project.fromJson(it) }
            .filter { it.id.isNotBlank() }
    }

    /** 创建云端项目：名称必填，instruction 为项目指令（可空）。 */
    fun createProject(name: String, instruction: String = ""): Project {
        val body = JSONObject()
            .put("name", name.trim())
            .put("instruction", instruction.trim())
            .put("enableFullyMigrated", true)
        val data = callEnvelope("POST", "/console/as/projects", body)
            ?: throw IllegalStateException("创建项目失败：响应缺少 data")
        return Project.fromJson(data)
    }

    /** 删除云端项目（前端：DELETE /console/as/projects/{id}）。 */
    fun deleteProject(id: String) {
        callEnvelope("DELETE", "/console/as/projects/${enc(id)}", null)
    }

    /**
     * 重命名云端项目。端点取自 web bundle：`PATCH /console/as/projects/{id}` body `{name}`。
     * 服务端成功会回显更新后的项目对象；失败时 callEnvelope 内部已按错误信封抛出。
     */
    fun renameProject(id: String, name: String) {
        val body = JSONObject().put("name", name.trim())
        FlowLogger.i("project", "renameProject id=$id name=${name.trim()}")
        val data = callEnvelope("PATCH", "/console/as/projects/${enc(id)}", body)
        FlowLogger.i("project", "renameProject result id=$id echoed=${data?.optString("name") ?: "none"}")
    }

    /**
     * 项目动态（活动流）。端点取自 web bundle：`GET /console/as/projects/{id}/activities`
     * 参数：hide_upgrade_notice=true、cursor、limit、category、actor_ids、automation_ids。
     */
    fun listProjectActivities(projectId: String, limit: Int = 30): List<ProjectActivity> {
        val path = "/console/as/projects/${enc(projectId)}/activities?hide_upgrade_notice=true&limit=$limit"
        val data = callEnvelope("GET", path, null) ?: return emptyList()
        FlowLogger.i("project", "activities raw: ${data.toString().take(3000)}")
        val arr = asArray(data)
        if (arr == null) {
            FlowLogger.w("project", "activities: asArray failed, topKeys=${data.keys().asSequence().joinToString(",")}")
            return emptyList()
        }
        FlowLogger.i("project", "activities: arr.length=${arr.length()}")
        // 打印每条活动项的字段结构，便于真机校准真实 schema（活动描述常是 i18n/嵌套结构）。
        for (i in 0 until minOf(arr.length(), 5)) {
            val o = arr.optJSONObject(i) ?: continue
            val schema = o.keys().asSequence().joinToString(",") { k ->
                val v = o.opt(k)
                val sample = when (v) {
                    is org.json.JSONObject -> "{${v.keys().asSequence().take(8).joinToString(",")}}"
                    is org.json.JSONArray -> "[${v.length()} items]"
                    is String -> v.take(24)
                    else -> v?.toString().orEmpty().take(24)
                }
                "$k=$sample"
            }
            FlowLogger.i("project", "activity[$i] schema: ${schema.take(800)}")
        }
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .map { ProjectActivity.fromJson(it) }
            .filter { it.id.isNotBlank() || it.summary.isNotBlank() || it.actorName.isNotBlank() }
    }

    /**
     * 项目下的任务列表。
     *
     * 权威接口取自 web bundle：`GET /console/as/projects/{projectId}/conversations`
     * （前端 `HWc`/`list tasks`）。之前复用全局 [listConversations] 再按 projectId 本地过滤——
     * 但全局接口带 `conversationOrigin` 白名单（agents/workbuddy-app/...），项目任务会话的
     * origin（如 genie/teams）不在其中，第一步就被排除，导致真机上任务恒为空。
     *
     * 策略：先走项目专属接口；为空时再退回全局列表本地过滤作为兜底。同时记录原始字段
     * schema 到 FlowLogger，便于真机校准（Beta 接口字段可能调整）。
     */
    fun listProjectTasks(projectId: String): List<ProjectTask> {
        if (projectId.isBlank()) return emptyList()

        // 主路径：项目专属会话列表接口。
        val fromProject = runCatching {
            val data = callEnvelope("GET", "/console/as/projects/${enc(projectId)}/conversations", null)
                ?: return@runCatching emptyList()
            val arr = data.optJSONArray("conversations")
                ?: data.optJSONArray("items")
                ?: data.optJSONArray("tasks")
                ?: asArray(data)
            if (arr == null) {
                FlowLogger.w("project", "tasks: project endpoint no array, keys=${data.keys().asSequence().toList()}")
                return@runCatching emptyList()
            }
            FlowLogger.i("project", "tasks: project endpoint total=${arr.length()}")
            // 记录前 3 条的字段 schema，供真机校准标题/状态字段。
            for (i in 0 until minOf(3, arr.length())) {
                val o = arr.optJSONObject(i) ?: continue
                FlowLogger.i("project", "tasks item[$i] schema: ${o.keys().asSequence().map { k -> "$k=${o.opt(k)}" }.joinToString(" ")}")
            }
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .map { ProjectTask.fromJson(it) }
                .filter { it.id.isNotBlank() }
        }.getOrElse { e ->
            FlowLogger.w("project", "tasks: project endpoint failed: ${e.message}")
            emptyList()
        }
        FlowLogger.i("project", "tasks: fromProject=${fromProject.size}")
        if (fromProject.isNotEmpty()) return fromProject

        // 兜底：全局会话列表 + 本地按 projectId 过滤（旧逻辑，兼容部分账号）。
        val all = listConversations(size = 200)
        val matched = all.filter { it.projectId == projectId }
        FlowLogger.i("project", "tasks: fallback conversations total=${all.size} matched=${matched.size} ids=${matched.map { it.id }}")
        return matched.map { conv ->
            ProjectTask(
                id = conv.id,
                title = conv.title.orEmpty(),
                status = conv.status,
                model = conv.model.orEmpty(),
                createdAt = "",
            )
        }
    }

    /**
     * 项目下的自动化任务。端点取自 web bundle：`GET /v2/as/scheduler/tasks`
     * 该接口是全局列表，项目维度需客户端按 projectId 过滤；过滤字段以真机日志校准。
     */
    fun listProjectAutomations(projectId: String): List<ProjectAutomation> {
        val data = callEnvelope("GET", "/v2/as/scheduler/tasks", null) ?: return emptyList()
        FlowLogger.i("project", "automations raw: ${data.toString().take(600)}")
        val arr = asArray(data) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { o -> belongsToProject(o, projectId) }
            .map { ProjectAutomation.fromJson(it) }
            .filter { it.id.isNotBlank() }
    }

    /**
     * 项目计划（待办）。端点取自 web bundle：`POST /console/as/projects/{id}/plan/todos/graphql`
     * query ProjectTodos，filter.projectIds=[projectId]，取 data.todos.nodes。
     */
    fun listProjectTodos(projectId: String): List<ProjectTodo> {
        val query = "query ProjectTodos(\$filter: TodoFilter!, \$first: Int) {" +
            "todos(filter: \$filter, first: \$first) {" +
            "nodes { id title description summary priority dueDate createdAt " +
            "status { id name type } assignees { id name } } " +
            "totalCount pageInfo { hasNextPage endCursor } } }"
        val variables = JSONObject()
            .put("filter", JSONObject().put("projectIds", org.json.JSONArray().put(projectId)))
            .put("first", 50)
        val body = JSONObject().put("query", query).put("variables", variables)
        val data = callEnvelope("POST", "/console/as/projects/${enc(projectId)}/plan/todos/graphql", body)
            ?: return emptyList()
        FlowLogger.i("project", "todos raw: ${data.toString().take(600)}")
        val todos = data.optJSONObject("todos") ?: return emptyList()
        val arr = todos.optJSONArray("nodes") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .map { ProjectTodo.fromJson(it) }
            .filter { it.id.isNotBlank() }
    }

    /**
     * 取项目网盘访问令牌。端点取自 web bundle：
     * `POST /console/as/netdrive/projects/{id}/access-token`。
     * 返回 [DriveToken]（含 accessToken/clientId/baseUrl/根目录 resources[0]）。
     */
    fun projectDriveToken(projectId: String): DriveToken {
        val data = callEnvelope("POST", "/console/as/netdrive/projects/${enc(projectId)}/access-token", JSONObject())
            ?: return DriveToken()
        val token = DriveToken.fromJson(data)
        FlowLogger.i("project",
            "drive token ok=${token.ok} root=${token.rootFolderId} base=${token.baseUrl} dirName=${token.dirName}")
        return token
    }

    /**
     * 兼容旧调用：仅判断网盘是否可用。
     */
    fun projectDriveConnected(projectId: String): Boolean = projectDriveToken(projectId).ok

    data class DriveDirResult(val entries: List<DriveEntry>, val nextCursor: String = "")

    /**
     * 列项目网盘目录：`POST {baseUrl}/api/v6/open/tdrive/dir/list`。
     * 走独立连接（外部域 drive.tencent.com），带 Access-Token / Client-Id 头，
     * 不经过 workbuddy cookie 信封。端点与字段取自 web bundle（腾讯微盘开放 API）。
     */
    fun listDriveDir(token: DriveToken, parentId: String, cursor: String = ""): DriveDirResult {
        if (!token.ok || parentId.isBlank()) return DriveDirResult(emptyList())
        val host = token.baseUrl.ifBlank { "https://drive.tencent.com" }.trimEnd('/')
        val body = JSONObject()
            .put("parent_id", parentId)
            .put("cursor", cursor)
            .put("limit", 50)
        val headers = mapOf(
            "Access-Token" to token.accessToken,
            "Client-Id" to token.clientId,
            "Accept" to "application/json",
        )
        val raw = postExternal(host + "/api/v6/open/tdrive/dir/list", body.toString(), headers)
        val data = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (data == null) {
            FlowLogger.w("project", "drive dir/list: empty/invalid response parent=$parentId")
            return DriveDirResult(emptyList())
        }
        // 解包可能的 {code,message,data:{...}} 信封。
        val payload = data.optJSONObject("data") ?: data
        val arr = payload.optJSONArray("entries") ?: payload.optJSONArray("items") ?: org.json.JSONArray()
        val entries = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .map { DriveEntry.fromJson(it) }
            .filter { it.id.isNotBlank() }
        val next = payload.optString("next_cursor").ifBlank { payload.optString("nextCursor") }
        FlowLogger.i("project", "drive dir/list parent=$parentId entries=${entries.size} next=${next.take(12)}")
        // 打印首条 schema 便于真机校准。
        arr.optJSONObject(0)?.let { o ->
            FlowLogger.i("project", "drive entry schema: " +
                o.keys().asSequence().joinToString(",") { k -> "$k=${o.opt(k)?.toString()?.take(20)}" }.take(500))
        }
        return DriveDirResult(entries, next)
    }


    /** 带自定义 header 打外部 HTTP API（网盘 dir/list 用）。 */
    private fun postExternal(url: String, body: String, headers: Map<String, String>): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = true
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = READ_TIMEOUT
            setRequestProperty("User-Agent", settings.userAgent)
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            doOutput = true
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            if (code !in 200..299) {
                FlowLogger.w("project", "drive api HTTP $code: ${text?.take(300)}")
                return null
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    /** 统一信封 data 可能是数组本身，也可能是 {items/projects/list/data} 包装。 */
    private fun asArray(data: JSONObject): org.json.JSONArray? {
        data.optJSONArray("items")?.let { return it }
        data.optJSONArray("projects")?.let { return it }
        data.optJSONArray("list")?.let { return it }
        data.optJSONArray("data")?.let { return it }
        data.optJSONArray("tasks")?.let { return it }
        data.optJSONArray("records")?.let { return it }
        // 活动流/项目任务等接口用 activities / nodes 作数组键。
        data.optJSONArray("activities")?.let { return it }
        data.optJSONArray("nodes")?.let { return it }
        data.optJSONArray("activityList")?.let { return it }
        return null
    }

    /** 判断一条自动化是否属于给定项目（字段名以真机日志校准，先宽泛匹配）。 */
    private fun belongsToProject(o: JSONObject, projectId: String): Boolean {
        if (projectId.isBlank()) return false
        val raw = firstStringField(o, "projectId", "project_id") ?: return false
        if (raw == projectId) return true
        // 有些记录把 projectId 嵌在 _meta / metadata 里。
        val meta = o.optJSONObject("_meta") ?: o.optJSONObject("metadata") ?: return false
        return firstStringField(meta, "projectId", "project_id") == projectId
    }

    private fun firstStringField(o: JSONObject, vararg keys: String): String? {
        for (k in keys) {
            val v = o.opt(k)
            if (v is String && v.isNotBlank()) return v
        }
        return null
    }

    // ---------- 会话 ----------

    /** 下达任务：创建会话并可直接下发首轮 prompt。 */
    fun createConversation(
        prompt: String,
        model: String = DEFAULT_MODEL,
        projectId: String? = null
    ): RemoteConversation {
        val plugins = JSONArray().put(
            JSONObject().put("name", "weixinpay").put("marketplace", "codebuddy-builtin")
        )
        val body = JSONObject()
            .put("prompt", prompt.take(TITLE_LIMIT))
            .put("model", model)
            .put("plugins", plugins)
        // 项目内发起任务：服务端以 project_id 关联会话到项目（前端归一化两种拼写都认）。
        if (!projectId.isNullOrBlank()) {
            body.put("project_id", projectId)
            FlowLogger.i("project", "createConversation 指定 project_id=$projectId")
        }
        val data = callEnvelope("POST", "/console/as/conversations/", body)
            ?: throw IllegalStateException("下达任务失败：响应缺少 data")
        if (!projectId.isNullOrBlank()) {
            FlowLogger.i("project", "createConversation 回包 conv=${data.optString("id")} " +
                "project_id=${data.optString("project_id").ifBlank { data.optString("projectId") }}")
        }
        val id = data.optString("id").ifBlank { data.optString("conversationId") }
        if (id.isBlank()) throw IllegalStateException("下达任务失败：响应缺少会话 ID")
        return RemoteConversation(
            id = id,
            title = prompt.take(TITLE_LIMIT),
            status = "RUNNING",
            session = parseSession(id, data.optJSONObject("session"))
        )
    }

    /** 取会话接入点（长连接地址与用途令牌）。 */
    fun fetchSession(id: String): Session {
        val data = callEnvelope("GET", "/console/as/conversations/${enc(id)}/session", null)
            ?: throw IllegalStateException("获取会话接入点失败")
        return parseSession(id, data) ?: throw IllegalStateException("会话接入点缺少 link/token")
    }

    /** 查会话详情（轮询用）。 */
    fun getConversation(id: String): RemoteConversation? {
        val data = callEnvelope("GET", "/console/as/conversations/${enc(id)}", null) ?: return null
        val parsed = parseConversation(data, data.toString())
        // 诊断：详情接口到底有没有返回云盘历史定位字段（与 list 接口对比）。
        SyncDiagnostics.log(
            "snapshot",
            "会话详情字段 conv=$id session_id=${data.optString("session_id")} sessionId=${data.optString("sessionId")} " +
                "runtime_id=${data.optString("runtime_id")} runtimeId=${data.optString("runtimeId")} " +
                "project_id=${data.optString("project_id")} keys=${data.keys().asSequence().toList()}"
        )
        return parsed
    }

    /**
     * 从会话列表接口拿权威的 sessionId/runtimeId/projectId。
     * 官方 Web 端构造云盘历史文件名用的是 list item 的 `session_id`（经 e$e/$Ei 解析），
     * 与 console conversationId 可能不同；详情接口 `GET /conversations/{id}` 往往不带这些字段。
     */
    fun listIdentity(id: String): Triple<String?, String?, String?>? {
        val remote = runCatching { listConversations(size = 50) }.getOrNull() ?: return null
        val item = remote.firstOrNull { it.id == id } ?: return null
        SyncDiagnostics.log(
            "snapshot",
            "会话列表字段 conv=$id sessionId=${item.sessionId} runtimeId=${item.runtimeId} projectId=${item.projectId}"
        )
        return Triple(item.sessionId, item.runtimeId, item.projectId)
    }

    /** 会话列表（云上模式）。 */
    fun listConversations(size: Int = 30, title: String = ""): List<RemoteConversation> {
        val sort = try {
            URLEncoder.encode("""{"orderBy":"updatedAt","order":"desc"}""", "UTF-8")
        } catch (e: Exception) {
            "%7B%22orderBy%22%3A%22updatedAt%22%2C%22order%22%3A%22desc%22%7D"
        }
        val origins = URLEncoder.encode(CONVERSATION_ORIGINS, "UTF-8")
        val titleFilter = if (title.isBlank()) "" else "&title=${enc(title)}"
        val path = "/console/as/conversations/?type=cloud&page=1&size=$size" +
            "&conversationOrigin=$origins&sort=$sort$titleFilter"
        val data = callEnvelope("GET", path, null) ?: return emptyList()
        val array = data.optJSONArray("conversations") ?: return emptyList()
        return (0 until array.length()).mapNotNull { i -> parseConversation(array.optJSONObject(i)) }
    }

    fun renameConversation(id: String, title: String) {
        toolMutation("POST", "/console/as/conversations/${segment(id)}", JSONObject().put("title", title))
    }

    fun archiveConversation(id: String) {
        callEnvelope("POST", "/console/as/conversations/${enc(id)}/archive", null)
    }

    fun deleteConversation(id: String) {
        callEnvelope(
            "POST",
            "/console/as/conversations/${enc(id)}/delete",
            JSONObject().put("id", id)
        )
    }

    /** 已授权 Agent（对应 Web 端专家列表的 granted 接口）。 */
    fun listAgents(): List<RemoteAgent> {
        val data = callEnvelope(
            "GET",
            "/v2/user/cloudagent/agents/granted?page=1&pageSize=50&source=usable",
            null
        ) ?: return emptyList()
        val array = data.optJSONArray("items") ?: data.optJSONArray("agents") ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val role = o.optString("agentRole")
            if (role.isNotBlank() && role != "specialist") return@mapNotNull null
            val id = o.optString("agentId").ifBlank { o.optString("id") }
            if (id.isBlank() || id.startsWith("wecom_")) return@mapNotNull null
            val name = sequenceOf(
                o.optString("agentName"),
                o.optString("name"),
                o.optString("displayName"),
                id
            ).firstOrNull { it.isNotBlank() } ?: id
            RemoteAgent(
                id = id,
                name = name,
                description = sequenceOf(
                    o.optString("descriptionZh"),
                    o.optString("description"),
                    o.optString("summary")
                ).firstOrNull { it.isNotBlank() && it != "null" },
                enabled = !o.has("enabled") || o.optBoolean("enabled", true)
            )
        }
    }

    /** 每日签到状态；Web 端用 checkin-activity-status，旧接口作为兜底。 */
    fun checkinStatus(): CheckinInfo {
        val primary = runCatching {
            callEnvelope("POST", "/billing/meter/checkin-activity-status", JSONObject())
        }.getOrElse { if (it is SessionExpiredException) throw it else null }
        val data = primary
            ?: callEnvelope("POST", "/billing/meter/checkin-status", JSONObject())
            ?: return CheckinInfo()
        return data.toCheckinInfo()
    }

    /** 领取每日签到积分。 */
    fun claimCheckin(): CheckinInfo {
        val data = callEnvelope("POST", "/billing/meter/daily-checkin", JSONObject())
            ?: return CheckinInfo(todayCheckedIn = true)
        return data.toCheckinInfo().copy(todayCheckedIn = true)
    }

    private fun JSONObject.toCheckinInfo(): CheckinInfo {
        fun int(vararg keys: String): Int = keys.firstNotNullOfOrNull { key ->
            if (has(key)) optInt(key, -1).takeIf { it >= 0 } else null
        } ?: 0
        return CheckinInfo(
            active = optBoolean("active", true),
            todayCheckedIn = optBoolean("today_checked_in") || optBoolean("todayCheckedIn"),
            streakDays = int("streak_days", "streakDays"),
            dailyCredit = int("daily_credit", "dailyCredit"),
            todayCredit = int("today_credit", "todayCredit", "credit")
        )
    }

    /**
     * 可选模型列表：`GET /console/enterprises/{enterpriseId|personal}/models`。
     * `agents[name=cli].models` 这一组才是账号已开通、真正能用的。
     */
    fun listModels(enterpriseId: String? = null): List<RemoteModel> {
        val ent = enterpriseId?.trim()?.takeIf { it.isNotBlank() } ?: CloudSettings.ENTERPRISE_PERSONAL
        val data = callEnvelope("GET", "/console/enterprises/${enc(ent)}/models", null) ?: return emptyList()
        val array = data.optJSONArray("models") ?: return emptyList()
        val enabled = cliModelIds(data)
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            if (o.optBoolean("disabled")) return@mapNotNull null
            val modelId = o.optString("id").ifBlank { o.optString("model") }
            if (modelId.isBlank()) return@mapNotNull null
            if (enabled.isNotEmpty() && modelId !in enabled) return@mapNotNull null
            RemoteModel(
                id = modelId,
                name = o.optString("name").ifBlank { o.optString("displayName") }
                    .takeIf { it.isNotBlank() } ?: modelId,
                isDefault = o.optBoolean("isDefault"),
                credits = o.optString("credits").takeIf { it.isNotBlank() && it != "null" },
                description = o.optString("descriptionZh")
                    .takeIf { it.isNotBlank() } ?: o.optString("description").takeIf { it.isNotBlank() },
                supportsReasoning = o.optBoolean("supportsReasoning"),
                onlyReasoning = o.optBoolean("onlyReasoning"),
                canDisableThinking = o.optJSONObject("reasoning")
                    ?.let { if (it.has("canDisableThinking")) it.optBoolean("canDisableThinking") else true }
                    ?: true,
                defaultEffort = o.optJSONObject("reasoning")?.optString("defaultEffort")
                    ?.takeIf { it.isNotBlank() }
                    ?: o.optJSONObject("reasoning")?.optString("effort")?.takeIf { it.isNotBlank() },
                supportedEfforts = o.optJSONObject("reasoning")?.optJSONArray("supportedEfforts")
                    ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } } }
                    ?: emptyList(),
                supportedContextWindows = o.optJSONObject("contextWindow")?.optJSONArray("supportedLengths")
                    ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optIntOrNull(it) } }
                    ?: emptyList(),
                defaultContextWindow = o.optJSONObject("contextWindow")?.optIntOrNull("defaultLength"),
                maxInputTokens = o.optIntOrNull("maxInputTokens")
            )
        }
    }

    /** org.json 的 optInt 缺值返回 0，这里把非正数视为「未提供」。 */
    private fun JSONObject.optIntOrNull(key: String): Int? =
        if (has(key)) optInt(key).takeIf { it > 0 } else null

    private fun JSONArray.optIntOrNull(index: Int): Int? =
        opt(index)?.toString()?.toIntOrNull()?.takeIf { it > 0 }

    private fun cliModelIds(data: JSONObject): Set<String> {
        val agents = data.optJSONArray("agents") ?: return emptySet()
        val agent = (0 until agents.length())
            .mapNotNull { agents.optJSONObject(it) }
            .firstOrNull { it.optString("name") == "cli" }
            ?: return emptySet()
        val models = agent.optJSONArray("models") ?: return emptySet()
        return (0 until models.length())
            .map { models.optString(it) }
            .filter { it.isNotBlank() }
            .toSet()
    }

    /** History replay shares the prompt connection, so live updates cannot be stolen by a second reader. */
    fun loadHistory(id: String): List<ChatMessage> = linkOf(id).snapshot().messages

    /** 云盘直下历史快照的结果。 */
    internal data class HistorySnapshot(
        val messages: List<ChatMessage>,
        val turns: Int,
        val lastRound: Boolean,
        val bytes: Int,
        /** 原始 ACP 帧：用于给 session/resume 连接的 reducer 播种历史基线。 */
        val frames: List<JSONObject>,
    )

    /**
     * CA2 云盘直下历史（官方 Web 端同款，冷启动秒开头像）：
     * POST `/v2/as/netdrive/cloudagent-config/download` 取签名 URL，GET 下载 JSONL，
     * 每行是一个 ACP `session/update` 帧，喂给 [AcpEvents] 归约成消息。
     *
     * - [lastRound]=true → `{fileId}_last_round.jsonl`（只有最近一轮，最快，用于异步首帧）；
     * - [lastRound]=false → `{fileId}.jsonl`（全量历史，静默补齐）。
     *
     * 官方 downloadSnapshot 用 `sessionId ?? conversationId` 作文件名前缀、`runtimeId ?? sessionId`
     * 作 runtime_id；这三个 id 都可能与 console conversationId 不同。传错会直接 `file not found`
     * 而降级全量回放——冷启动慢的根因就在这里。
     *
     * 这条通道不建 ACP 连接、不触发 session/load 回放；随后用 session/resume 绑定活会话
     * 即可接上实时流。任何一步失败都抛异常，由调用方回退到传统 session/load 路径。
     */
    internal fun downloadHistorySnapshot(
        id: String,
        fileId: String,
        runtimeId: String,
        projectId: String? = null,
        lastRound: Boolean,
    ): HistorySnapshot {
        val fileName = if (lastRound) "${fileId}_last_round.jsonl" else "${fileId}.jsonl"
        val kind = if (lastRound) "last_round" else "full"
        val rid = runtimeId.ifBlank { fileId }
        SyncDiagnostics.log("snapshot", "请求开始 conv=$id kind=$kind file=$fileName fileId=$fileId runtime_id=$rid project_id=$projectId")
        val body = JSONObject()
            .put("file_name", fileName)
            .put("runtime_id", rid)
        projectId?.takeIf { it.isNotBlank() }?.let { body.put("project_id", it) }
        val root = try {
            featureResponse(
                "POST", "/v2/as/netdrive/cloudagent-config/download", body, renewOnUnauthorized = true
            )
        } catch (t: Throwable) {
            SyncDiagnostics.log("snapshot", "降级: download 接口异常 ${t::class.java.simpleName}: ${t.message}")
            throw t
        } ?: run {
            SyncDiagnostics.log("snapshot", "降级: download 接口返回空")
            throw IOException("云盘历史下载接口无响应")
        }
        // h5i() 解包：{code, data:{code, data:{download_url}}} —— 兼容嵌套一层/两层。
        val level1 = root.optJSONObject("data") ?: root
        val payload = level1.optJSONObject("data") ?: level1
        val url = payload.optString("download_url").ifBlank { payload.optString("downloadUrl") }
        if (url.isBlank()) {
            SyncDiagnostics.log(
                "snapshot",
                "降级: 响应无 download_url code=${payload.opt("code")} keys=${payload.keys().asSequence().toList()} root=${root.keys().asSequence().toList()}"
            )
            throw IOException("云盘历史下载响应缺少 download_url")
        }
        SyncDiagnostics.log("snapshot", "download_url 已获取 host=${runCatching { URL(normalizeLink(url)).host }.getOrDefault("?")}")

        val jsonl = try {
            fetchSignedText(url)
        } catch (t: Throwable) {
            SyncDiagnostics.log("snapshot", "降级: 签名URL下载失败 ${t::class.java.simpleName}: ${t.message}")
            throw t
        }
        val parsed = parseHistoryJsonl(jsonl)
        // 官方：文本非空却一条有效帧都没有 → 判为损坏，交由调用方回退。
        if (parsed.isEmpty && jsonl.isNotBlank()) {
            SyncDiagnostics.log("snapshot", "降级: JSONL 无有效帧 bytes=${jsonl.length} malformed=${parsed.malformed}")
            throw IOException("云盘历史 JSONL 无有效帧")
        }

        val reducer = AcpEvents(id, id)
        reducer.seedFromJsonl(parsed.frames)
        val snap = reducer.snapshot()
        SyncDiagnostics.log(
            "snapshot",
            "成功 kind=$kind bytes=${jsonl.length} frames=${parsed.frames.size} " +
                "malformed=${parsed.malformed} messages=${snap.messages.size} turns=${reducer.turnCount()}"
        )
        return HistorySnapshot(snap.messages, reducer.turnCount(), lastRound, jsonl.length, parsed.frames)
    }

    /** GET 签名下载 URL（无需 cookie）；走独立连接，读超时给到 [TRANSFER_TIMEOUT]。 */
    private fun fetchSignedText(url: String): String {
        val conn = (URL(normalizeLink(url)).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = TRANSFER_TIMEOUT
            setRequestProperty("User-Agent", settings.userAgent)
            setRequestProperty("Accept", "*/*")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("云盘历史下载 HTTP $code")
            return conn.inputStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: throw IOException("云盘历史下载空响应")
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 强制重建连接并重新回放历史（下拉刷新用）。
     *
     * 旧连接可能已经僵死、reducer 里没有云端新产生的消息；先关掉再建，
     * [linkOf] 会在 initialize 阶段发 session/load 并等待回放完成，返回的快照即云端最新。
     * 回放期间 replaying=true，publish() 不会推送中间态，不会打断当前界面。
     */
    internal fun reloadHistory(id: String): AcpSnapshot {
        links.remove(id)?.close()
        return linkOf(id).snapshot()
    }

    internal var onStreamChanged: ((String, AcpSnapshot) -> Unit)? = null

    /**
     * 回放达到用户设置轮数时的提前发布回调：携带当时的部分快照，供 UI 提前显示并熄灭动画。
     * 与 [onStreamChanged] 分开，避免 repo 的「整份替换 task.messages」在回放未完成时被误触发。
     */
    internal var onEarlyPublish: ((String, AcpSnapshot) -> Unit)? = null

    /**
     * 回放完成 / 云端连接就绪回调：replaying 闸门首次关闭时触发一次。
     * 与 [onEarlyPublish]（仅达轮数的部分态）区分——这是「云端已加载完历史、可接收用户消息」
     * 的权威信号，供 UI 与「轮数达标」做与门后再熄灭加载遮罩。
     */
    internal var onReplayComplete: ((String) -> Unit)? = null

    /**
     * 历史回放进度回调（对齐 CloudBuddy AcpConnection.onReplayProgress）。
     * 回放期每 [REPLAY_PROGRESS_INTERVAL_MS] 上报「已收到多少条」，不推消息内容；
     * 每 300ms 只更新一行数字，不触发消息列表重建。
     */
    internal var onReplayProgress: ((String, Int, Int) -> Unit)? = null

    /**
     * 连接状态的唯一判定入口：只有"连接对象存在且未关闭"时才返回其 reducer 快照。
     * `alive` 表示连接对象未被 close（读流线程结束 / IO 异常会 close），并不代表
     * 服务端仍在推进——那属于任务状态层（TaskStates）的职责，不在这里判断。
     */
    internal fun liveSnapshot(id: String): AcpSnapshot? = links[id]?.takeIf { it.alive }?.snapshot()

    /**
     * 当前是否有「正在执行的运行轮」可供 steer 注入：连接活着、状态 WORKING、且已捕获到
     * 服务端归属 id。三者缺一就返回 null，调用方应走普通新轮投递。
     */
    internal fun runningOwnerRequest(id: String): String? {
        val snap = liveSnapshot(id) ?: return null
        if (snap.status != TaskStatus.WORKING) return null
        if (snap.ask != null) return null // 等用户回答的轮次走 answerAsk，不 steer
        return snap.ownerRequestId
    }

    /** 一段用户消息构造出的 ACP content blocks 及其「原始文本」投影（给 _meta 对账用）。 */
    private data class ComposedBlocks(val blocks: JSONArray, val sourceBlocks: JSONArray)

    /** 把文字 + 附件统一构造成 ACP content blocks；sendPrompt 与 session/steer 共用。 */
    private fun composeBlocks(session: Session, text: String, attachments: List<Artifact>): ComposedBlocks {
        val model = settings.selectedModel.ifBlank { DEFAULT_MODEL }
        val blocks = JSONArray()
        val sourceBlocks = JSONArray()
        val sandboxPaths = mutableListOf<Pair<String, String>>()

        attachments.forEach { a ->
            val bytes = inlineBytes(a)
            val sandboxPath = bytes?.let {
                runCatching { uploadToSandbox(session, a.name, it) }.getOrNull()
            }
            val block = if (sandboxPath != null && bytes != null) {
                sandboxPaths += a.name to sandboxPath
                resourceLinkBlock(a, bytes.size, sandboxPath, model)
            } else {
                legacyContentBlock(a)
            }
            blocks.put(block)
            sourceBlocks.put(block)
        }
        if (text.isNotBlank()) {
            blocks.put(textBlock(text, model))
            sourceBlocks.put(JSONObject().put("type", "text").put("text", text))
        }
        if (sandboxPaths.isNotEmpty()) blocks.put(sandboxPathBlock(sandboxPaths, model))
        return ComposedBlocks(blocks, sourceBlocks)
    }

    /** Send on the loaded connection and consume both live updates and the final RPC result. */
    fun sendPrompt(session: Session, text: String, attachments: List<Artifact> = emptyList()) {
        val link = linkOf(session.conversationId, session)
        val loaded = link.session
        val composed = composeBlocks(loaded, text, attachments)
        val meta = JSONObject()
            .put("conversationId", session.conversationId)
            .put("model", settings.selectedModel.ifBlank { DEFAULT_MODEL })
            .put("extra", JSONObject().put("sourceContentBlocks", composed.sourceBlocks))
        val params = JSONObject()
            .put("sessionId", loaded.sessionId)
            .put("cwd", loaded.cwd.orEmpty())
            .put("mcpServers", JSONArray())
            .put("prompt", composed.blocks)
            .put("_meta", JSONObject().put("codebuddy.ai", meta))
        FlowLogger.i("send", "session/prompt conv=${session.conversationId} " +
            "len=${text.length} attachments=${attachments.size} model=${settings.selectedModel.ifBlank { DEFAULT_MODEL }} linkAlive=${link.alive}")
        link.beginTurn(text)
        link.rpc(ACP_PROMPT, params, PROMPT_READ_TIMEOUT)
    }

    /**
     * session/steer —— 把新消息注入「正在执行的这一轮」，不打断、不开新轮、不取消工具。
     * params 对齐官方 ACP 扩展：contentBlocks + 可选 expectedRequestId + clientUserMessageId。
     * 返回 [SteerAck]（steered / ownerRequestId）；null 表示没拿到可用回执，调用方应软降级到
     * 普通 session/prompt，绝不打断当前轮。超时/未知错误/-32601 全部软失败。
     */
    data class SteerAck(val steered: Boolean, val ownerRequestId: String?)

    fun steerTurn(
        session: Session,
        text: String,
        attachments: List<Artifact> = emptyList(),
        expectedRequestId: String?
    ): SteerAck? {
        val link = links[session.conversationId]?.takeIf { it.alive } ?: run {
            FlowLogger.w("steer", "conv=${session.conversationId} 无活跃连接，跳过 steer")
            return null
        }
        val loaded = link.session
        val composed = composeBlocks(loaded, text, attachments)
        val params = JSONObject().put("contentBlocks", composed.blocks)
        if (!expectedRequestId.isNullOrBlank()) params.put("expectedRequestId", expectedRequestId)
        params.put("clientUserMessageId", java.util.UUID.randomUUID().toString())
        val ack = link.rpcForResult(ACP_STEER, params, STEER_TIMEOUT)
        if (ack == null) {
            FlowLogger.w("steer", "conv=${session.conversationId} steer 无回执（超时/错误），降级普通投递")
            return null
        }
        if (ack.has("error")) {
            FlowLogger.w("steer", "conv=${session.conversationId} steer error=${ack.optJSONObject("error")?.optString("message")?.take(80)}，降级")
            return null
        }
        val result = ack.optJSONObject("result") ?: ack
        val steered = result.optBoolean("steered", false)
        val owner = result.optString("ownerRequestId").ifBlank { null }
        FlowLogger.i("steer", "conv=${session.conversationId} steered=$steered owner=$owner expected=$expectedRequestId")
        if (steered) link.noteSteeredUserMessage(text)
        return SteerAck(steered, owner)
    }

    private fun textBlock(text: String, model: String): JSONObject = JSONObject()
        .put("type", "text")
        .put("text", text)
        .put("_meta", JSONObject().put("codebuddy.ai", JSONObject().put("model", model)))

    private fun resourceLinkBlock(
        a: Artifact,
        size: Int,
        sandboxPath: String,
        model: String
    ): JSONObject {
        val meta = JSONObject()
            .put("displayAsContext", false)
            .put("displayAsPhrase", true)
            .put("icon", "file")
            .put("blockStatus", "completed")
            .put("timestamp", System.currentTimeMillis())
            .put("filename", a.name)
            .put("fileName", a.name)
            .put("originalFilename", a.name)
            .put("size", size)
            .put("displayText", a.name)
            .put("title", a.name)
            .put("attachmentTransport", "cloud")
            .put("codebuddy.ai", JSONObject().put("sandboxPath", sandboxPath).put("model", model))
        return JSONObject()
            .put("type", "resource_link")
            .put("name", a.name)
            .put("title", a.name)
            .put("uri", presignedDownloadUrl(a) ?: a.uri)
            .put("mimeType", a.mimeType ?: "application/octet-stream")
            .put("_meta", meta)
    }

    private fun sandboxPathBlock(paths: List<Pair<String, String>>, model: String): JSONObject {
        val lines = paths.joinToString("\n") { (name, path) -> "- $name: $path" }
        val text = "<attachment_sandbox_paths>\n" +
            "以下附件已存放在沙箱本地路径，请直接读写这些路径。\n" +
            "$lines\n" +
            "</attachment_sandbox_paths>"
        return hiddenPromptBlock(text, model, "attachment-sandbox-paths")
    }

    private fun hiddenPromptBlock(text: String, model: String, context: String): JSONObject =
        textBlock(text, model).apply {
            getJSONObject("_meta").put("codebuddy.ai/hiddenPromptContext", context)
        }

    private fun legacyContentBlock(a: Artifact): JSONObject {
        val mime = a.mimeType.orEmpty()
        val bytes = inlineBytes(a)
        if (bytes != null && bytes.isNotEmpty()) {
            if (mime.startsWith("image/") && bytes.size <= MAX_INLINE_IMAGE) {
                return JSONObject()
                    .put("type", "image")
                    .put("mimeType", mime)
                    .put("data", Base64.getEncoder().encodeToString(bytes))
            }
            if (bytes.size <= MAX_INLINE_IMAGE) {
                val res = JSONObject().put("uri", a.uri).put("mimeType", mime)
                if (isTextLike(mime, a.name)) {
                    res.put("text", String(bytes, Charsets.UTF_8))
                } else {
                    res.put("blob", Base64.getEncoder().encodeToString(bytes))
                }
                return JSONObject().put("type", "resource").put("resource", res)
            }
        }
        return JSONObject()
            .put("type", "resource_link")
            .put("name", a.name)
            .put("title", a.name)
            .put("uri", presignedDownloadUrl(a) ?: a.uri)
            .apply { a.mimeType?.let { put("mimeType", it) } }
    }

    private fun isTextLike(mime: String, name: String): Boolean {
        if (mime.startsWith("text/") || mime.contains("json") || mime.contains("xml")) return true
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf(
            "txt", "md", "csv", "tsv", "log", "yaml", "yml", "json", "xml", "html", "css",
            "js", "ts", "kt", "java", "py", "go", "rs", "c", "h", "cpp", "sh", "sql", "ini", "conf"
        )
    }

    private fun inlineBytes(artifact: Artifact): ByteArray? =
        uploadCache[artifact.uri] ?: runCatching { downloadArtifact(artifact) }.getOrNull()

    /** 设定本会话实际使用的大模型（只对同一条连接上跑的 agent 生效）。 */
    fun setModel(session: Session, modelId: String) {
        val link = linkOf(session.conversationId, session)
        link.rpc(
            ACP_SET_MODEL,
            JSONObject().put("sessionId", link.session.sessionId).put("modelId", modelId)
        )
    }

    /**
     * 设置会话级配置项：思考强度（thought_level）与上下文窗口（context_window）。
     *
     * 对齐官方 ACP 扩展 `session/set_config_option`，与 [setModel] 走同一条连接。
     * value 一律用字符串（官方即 `setSessionConfigOption(sessionId, configId, String(value))`）。
     * 部分老连接不支持该方法（-32601 / 超时），这里软失败：抛异常由调用方 runCatching 吞掉，
     * 不阻塞切换模型与发消息，本地偏好仍保留，下次连接建立时会再同步。
     */
    fun setConfigOption(session: Session, configId: String, value: String) {
        val link = linkOf(session.conversationId, session)
        val params = JSONObject()
            .put("sessionId", link.session.sessionId)
            .put("configId", configId)
            .put("value", value)
        FlowLogger.i("acp", "set_config_option conv=${session.conversationId} $configId=$value")
        link.rpc(ACP_SET_CONFIG_OPTION, params)
    }

    /** 中断当前执行。 */
    fun cancelTurn(session: Session) {
        val link = linkOf(session.conversationId, session)
        link.rpc(
            ACP_CANCEL,
            JSONObject().put("sessionId", link.session.sessionId),
            timeoutMs = CANCEL_TIMEOUT
        )
    }

    /** 回答 askuser 问题：走 ACP 扩展方法。 */
    internal fun resolveInterruption(session: Session, question: AskQuestion, picks: Map<String, AskPick>?) {
        val link = if (question.rpcId != null) {
            links[session.conversationId]?.takeIf { it.alive && it.snapshot().ask == question }
                ?: throw IOException("提问连接已断开，请等待会话重新同步")
        } else linkOf(session.conversationId, session)
        val answerPosition = link.snapshot().messages.size
        val answer = picks?.let(question::answerText).orEmpty()
        val requestId = question.requestId
        when {
            question.rpcId != null -> link.replyToServer(question.rpcId, "result", question.rpcOutcome(picks))
            picks == null -> cancelTurn(session)
            requestId == null -> {
                sendPrompt(session, answer)
                return
            }
            else -> link.rpc(
                ACP_RESOLVE_INTERRUPTION,
                JSONObject()
                    .put("sessionId", link.session.sessionId)
                    .put("toolCallId", requestId)
                    .put("decision", "allow")
                    .put("answers", question.answers(picks))
            )
        }
        link.recordAskAnswer(question, answer, answerPosition)
    }

    // ---------- 积分用量 ----------

    /** 拉取账号积分：资源包明细 + 今日请求次数。 */
    fun fetchUsage(): UsageSnapshot {
        val summary = runCatching {
            callEnvelope("POST", "/billing/meter/get-user-resource-summary", JSONObject())
        }.getOrNull()
        val fromSummary = summary?.let { packsOfSummary(it) }.orEmpty()
        if (fromSummary.isNotEmpty()) {
            return UsageSnapshot(packs = fromSummary, todayRequests = runCatching { todayRequests() }.getOrNull())
        }

        val accounts = mutableListOf<JSONObject>()
        runCatching {
            val data = callEnvelope(
                "POST", "/billing/meter/get-user-resource",
                JSONObject().put("PageNumber", 1).put("PageSize", USAGE_PACK_LIMIT)
            )
            accounts += accountsOf(data)
        }
        if (accounts.isEmpty()) {
            runCatching {
                val data = callEnvelope(
                    "POST", "/billing/meter/get-user-resource-paid-packages",
                    JSONObject()
                        .put("PageNumber", 1)
                        .put("PageSize", USAGE_PACK_LIMIT)
                        .put("PackageCodes", JSONArray(PAID_PACKAGE_CODES))
                        .put("Status", JSONArray(listOf(0, 3)))
                )
                accounts += accountsOf(data)
            }
        }
        if (accounts.isEmpty()) throw IllegalStateException("积分接口未返回资源包")

        val packs = accounts.distinctBy { it.toString() }.mapNotNull { o ->
            val total = numberOf(o, "Total", "total", "TotalCapacity", "Capacity", "capacity")
            val left = numberOf(o, "left", "Left", "RemainCapacity", "Remain", "Remaining", "remain", "Balance")
            if (total == null && left == null) return@mapNotNull null
            UsagePack(
                name = o.optString("PackageName").ifBlank { packageLabel(o.optString("PackageCode")) },
                total = total ?: 0.0,
                left = left ?: 0.0,
                status = o.optString("Status").takeIf { it.isNotBlank() },
                expireAt = o.optString("ExpiredTime").ifBlank { o.optString("DeductionEndTime") }
                    .takeIf { it.isNotBlank() }
            )
        }
        if (packs.isEmpty()) throw IllegalStateException("积分接口字段无法识别")

        return UsageSnapshot(packs = packs, todayRequests = runCatching { todayRequests() }.getOrNull())
    }

    private fun packsOfSummary(data: JSONObject): List<UsagePack> {
        val arr = data.optJSONArray("Packages") ?: data.optJSONArray("packages") ?: return emptyList()
        val subscription = data.optString("SubscriptionPackageName")
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val total = numberOf(o, "CycleTotalCapacity", "TotalCapacity")
            val left = numberOf(o, "CycleRemainCapacity", "RemainCapacity")
            val used = numberOf(o, "CycleUsedCapacity", "UsedCapacity")
            if (total == null && left == null) return@mapNotNull null
            val code = o.optString("PackageCode")
            UsagePack(
                name = subscription.ifBlank { packageLabel(code) },
                total = total ?: ((left ?: 0.0) + (used ?: 0.0)),
                left = left ?: ((total ?: 0.0) - (used ?: 0.0))
            )
        }
    }

    private fun packageLabel(code: String): String {
        val number = Regex("""code_(\d{3})""").find(code)?.groupValues?.get(1)
        return when (number) {
            "001" -> "免费额度"
            "002", "003", "004" -> "专业版"
            "006" -> "赠送积分"
            "039", "040" -> "试用额度"
            else -> if (number != null) "积分包 $number" else "积分包"
        }
    }

    private fun todayRequests(): Int? {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val end = fmt.format(Date())
        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
        }
        val body = JSONObject()
            .put("startTime", fmt.format(calendar.time))
            .put("endTime", end)
            .put("pageNum", 1)
            .put("pageSize", 1)
        val data = callEnvelope("POST", "/billing/meter/get-user-daily-usage", body) ?: return null
        (data.opt("total") as? Number)?.let { return it.toInt() }
        return data.optJSONArray("data")?.length() ?: data.optJSONArray("list")?.length()
    }

    private fun accountsOf(node: Any?): List<JSONObject> = when (node) {
        is JSONObject -> {
            val direct = node.optJSONArray("Accounts") ?: node.optJSONArray("accounts")
            if (direct != null) {
                (0 until direct.length()).mapNotNull { direct.optJSONObject(it) }
            } else {
                node.keys().asSequence().mapNotNull { accountsOf(node.opt(it)) }.firstOrNull().orEmpty()
            }
        }

        is JSONArray -> (0 until node.length()).asSequence()
            .mapNotNull { accountsOf(node.opt(it)) }.firstOrNull().orEmpty()

        else -> emptyList()
    }

    private fun numberOf(o: JSONObject, vararg keys: String): Double? {
        keys.forEach { key ->
            val d = when (val v = o.opt(key)) {
                is Number -> v.toDouble()
                is String -> v.toDoubleOrNull()
                else -> null
            }
            if (d != null && d.isFinite()) return d
        }
        return null
    }

    // ---------- 产物上传 / 下载 ----------

    fun uploadFile(name: String, mimeType: String, bytes: ByteArray): Artifact {
        val objectKey = "uploads/${System.currentTimeMillis()}-${randomTag()}-${safeFileName(name)}"
        val item = presign(listOf(objectKey)).firstOrNull()
            ?: throw IllegalStateException("上传失败：未取得预签名地址")
        val uploadUrl = item.optString("upload_url").ifBlank { item.optString("url") }
        if (uploadUrl.isBlank()) throw IllegalStateException("上传失败：响应缺少 upload_url")
        val conn = (URL(uploadUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = TRANSFER_TIMEOUT
            doOutput = true
            setRequestProperty("Content-Type", "application/octet-stream")
        }
        try {
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("上传失败：HTTP $code")
        } finally {
            conn.disconnect()
        }
        val artifact = Artifact(name = name, uri = "agent://files/$objectKey", mimeType = mimeType)
        if (bytes.size <= MAX_INLINE_IMAGE) uploadCache[artifact.uri] = bytes
        return artifact
    }

    private fun uploadToSandbox(session: Session, name: String, bytes: ByteArray): String? {
        val endpoint = session.dataEndpoint?.trimEnd('/')?.takeIf { it.isNotBlank() } ?: return null
        val safe = safeFileName(name)
        if (safe.isBlank()) return null
        val path = "/root/uploads/wb-watch-${System.currentTimeMillis()}/$safe"
        val boundary = "----WbWatchBoundary${System.nanoTime()}"
        val head = (
            "--$boundary\r\n" +
                "Content-Disposition: form-data; name=\"file\"; filename=\"$safe\"\r\n" +
                "Content-Type: application/octet-stream\r\n\r\n"
            ).toByteArray(Charsets.UTF_8)
        val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
        val conn = (URL("$endpoint/files?path=${enc(path)}&username=root").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = TRANSFER_TIMEOUT
            doOutput = true
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("x-access-token", session.token)
            setRequestProperty("Origin", base())
            setRequestProperty("Accept", "*/*")
        }
        return try {
            conn.outputStream.use { out ->
                out.write(head)
                out.write(bytes)
                out.write(tail)
            }
            if (conn.responseCode !in 200..299) return null
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            JSONArray(text).optJSONObject(0)?.optString("path")?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun safeFileName(name: String): String =
        name.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[\\r\\n\"]"), "_")
            .ifBlank { "attachment" }

    private fun randomTag(): String =
        java.util.UUID.randomUUID().toString().replace("-", "").take(7)

    fun downloadArtifact(artifact: Artifact, conversationId: String? = null): ByteArray {
        val path = ArtifactKeys.sandboxPath(artifact.uri)
        if (path != null) {
            require(!conversationId.isNullOrBlank()) { "读取沙箱产物需要所属会话" }
            repeat(2) { attempt ->
                val session = fetchSession(conversationId)
                val endpoint = session.dataEndpoint?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("会话缺少沙箱文件服务地址")
                try {
                    return SandboxFiles.read(endpoint, session.token, path)
                } catch (e: SandboxFiles.ReadFailure) {
                    if (attempt == 1 || e.status !in setOf(401, 403, 404)) throw e
                }
            }
            error("沙箱文件读取失败")
        }
        val urls = LinkedHashSet<String>()
        artifact.uri.takeIf { it.startsWith("https://") }?.let(urls::add)
        artifact.downloadUrl?.takeIf { it.startsWith("https://") }?.let(urls::add)
        if (urls.isEmpty()) {
            presignedDownloadUrls(artifact).forEach(urls::add)
            if (urls.isEmpty()) throw IllegalStateException("下载失败：未取得预签名地址")
        }

        var lastError = "未知错误"
        // 产物链接有时效：download_url 过期就重新预签名一次再试，不再直接报 404。
        repeat(2) { attempt ->
            for (url in urls.toList()) {
                val (code, bytes) = fetchArtifact(url)
                if (bytes != null) return bytes
                lastError = "HTTP $code"
            }
            if (attempt == 0) {
                presignedDownloadUrls(artifact).forEach { if (it !in urls) urls.add(it) }
            }
        }
        throw IllegalStateException("下载失败：$lastError")
    }

    private fun fetchArtifact(url: String): Pair<Int, ByteArray?> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = TRANSFER_TIMEOUT
        }
        return try {
            val code = conn.responseCode
            if (code in 200..299) code to conn.inputStream.use { it.readBytes() }
            else code to null
        } finally {
            conn.disconnect()
        }
    }

    private fun presignedDownloadUrl(artifact: Artifact): String? =
        presignedDownloadUrls(artifact).firstOrNull()

    /**
     * 对象键在 Web 端存在“原样 / 解码 / 重新编码”几种写法，一次把变体都签名，
     * 下载时逐个尝试，避免中文或空格文件名因为键不一致而 404。
     */
    private fun presignedDownloadUrls(artifact: Artifact): List<String> {
        val keys = ArtifactKeys.variantsOf(artifact.uri)
        if (keys.isEmpty()) return emptyList()
        return runCatching {
            presign(keys).mapNotNull { item ->
                item.optString("download_url").takeIf { it.isNotBlank() }
            }
        }.getOrDefault(emptyList())
    }

    private fun presign(paths: List<String>): List<JSONObject> {
        val body = JSONObject().put("object_keys", JSONArray(paths))
        val data = callEnvelope("POST", "/console/as/support/presigned_url", body)
            ?: throw IllegalStateException("预签名请求失败：响应缺少 data")
        val items = data.optJSONArray("items") ?: data.optJSONObject("data")?.optJSONArray("items")
        return items?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }.orEmpty()
    }

    // ---------- 内部：HTTP ----------

    private fun callEnvelope(method: String, path: String, body: JSONObject?): JSONObject? {
        val root = featureResponse(method, path, body, renewOnUnauthorized = true) ?: return null
        return root.optJSONObject("data") ?: root
    }

    internal fun featureResponse(
        method: String,
        path: String,
        body: JSONObject? = null,
        productCode: Boolean = false,
        renewOnUnauthorized: Boolean = false
    ): JSONObject? {
        val raw = request(method, base() + path, body?.toString(), json = true,
            productCode = productCode, renewOnUnauthorized = renewOnUnauthorized)
        val root = raw?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val code = root.opt("code")
        if ((code is Number && code.toLong() != 0L) || root.opt("success") == false) {
            val schedulerError = root.optJSONObject("error")?.optString("message").orEmpty()
            throw IllegalStateException(root.optString("msg").ifBlank {
                schedulerError.ifBlank { "云端返回 code=$code" }
            })
        }
        return root
    }

    private fun request(
        method: String, url: String, body: String?, json: Boolean, productCode: Boolean = false,
        renewOnUnauthorized: Boolean = true
    ): String? {
        var result = execute(method, url, body, json, productCode, renewOnUnauthorized)
        var attempt = 0
        // 登录态失效有两种表现：302 被重定向回登录页，或直接 401。
        while (renewOnUnauthorized && (result.code == HTTP_UNAUTHORIZED || result.code in 300..399) &&
            attempt < MAX_AUTH_ATTEMPTS && renewSession()
        ) {
            result = execute(method, url, body, json, productCode, renewOnUnauthorized)
            attempt++
        }
        if (result.code !in 200..299) {
            val msg = result.text?.let { runCatching { JSONObject(it) }.getOrNull() }
                ?.optString("msg")?.takeIf { it.isNotBlank() }
            if (!renewOnUnauthorized && (result.code in 300..399 || result.code == 401 || result.code == 403)) {
                throw CloudAccessException()
            }
            if (result.code == HTTP_UNAUTHORIZED || result.code in 300..399) {
                throw SessionExpiredException(msg ?: "登录已过期")
            }
            throw IllegalStateException(msg ?: "HTTP ${result.code}")
        }
        return if (result.code == 204) "{}" else result.text
    }

    private fun execute(
        method: String, url: String, body: String?, json: Boolean, productCode: Boolean,
        absorbErrorCookies: Boolean
    ): HttpResult {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = READ_TIMEOUT
            settings.cookies.header(url)?.let { setRequestProperty("Cookie", it) }
            setRequestProperty("User-Agent", settings.userAgent)
            setRequestProperty("Referer", base() + "/app")
            setRequestProperty("Accept", if (json) "application/json, text/plain, */*" else "*/*")
            setRequestProperty("Accept-Language", if (settings.language == CloudSettings.LANG_EN) "en-US" else "zh-CN")
            setRequestProperty(REQUEST_ID_HEADER, nextRequestId())
            setRequestProperty("X-Submitted-From", SUBMITTED_FROM)
            setRequestProperty("X-Client-Platform", CLIENT_PLATFORM)
            if (productCode) setRequestProperty("X-Product-Code", "workbuddy")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (absorbErrorCookies || code in 200..299) {
                settings.cookies.absorb(conn.headerFields, url)
            }
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            return HttpResult(code, text)
        } finally {
            conn.disconnect()
        }
    }

    private fun renewSession(): Boolean {
        val now = System.currentTimeMillis()
        synchronized(renewLock) {
            if (now - lastRenewAt < RENEW_THROTTLE_MS) return false
            if (now - lastRenewFailedAt < RENEW_BACKOFF_MS) return false
            lastRenewAt = now
        }
        val ok = runCatching { NativeLogin(settings).renew() }.getOrDefault(false)
        if (!ok) synchronized(renewLock) { lastRenewFailedAt = System.currentTimeMillis() }
        return ok
    }

    private class HttpResult(val code: Int, val text: String?)

    private var lastRenewAt = 0L
    private var lastRenewFailedAt = 0L

    // ---------- 内部：常驻 ACP 连接 ----------

    inner class AcpLink internal constructor(
        val session: Session,
        private val url: String,
        private val bearer: String,
        private val connectionId: String,
        private val sessionToken: String,
        private val raw: HttpURLConnection
    ) : AutoCloseable {
        private val events = AcpEvents(session.sessionId, session.conversationId)
        private val pending = java.util.concurrent.ConcurrentHashMap<Int, PendingRpc>()
        @Volatile private var replaying = true
        @Volatile private var lastReplayProgressAt = 0L
        /** 提前发布阈值已达标标志（每位会话连接只提前发布一次）。 */
        @Volatile private var earlyPublished = false
        /** 回放完成信号只发一次（replaying 可能在响应/超时多处重复关闭）。 */
        @Volatile private var replayCompleteEmitted = false

        internal fun snapshot(): AcpSnapshot = events.snapshot()

        /**
         * 关闭回放闸门并广播一次「云端就绪」：三处 replaying=false 统一走这里，
         * 保证与门所需的就绪信号只发一次、且一定在 publish 之前。
         */
        private fun closeReplayGate(tag: String) {
            replaying = false
            if (!replayCompleteEmitted) {
                replayCompleteEmitted = true
                SyncDiagnostics.log("acp", "回放就绪 conv=${session.conversationId} $tag → onReplayComplete")
                onReplayComplete?.invoke(session.conversationId)
            }
        }

        /** steer 成功后本地落一条用户消息，并抑制服务端随后的 user_message_chunk 回放（不开新轮）。 */
        internal fun noteSteeredUserMessage(text: String) {
            events.noteSteeredUserMessage(text)
            publish()
        }

        /**
         * 回放期提前发布：当已收对话轮数达到用户设置的渲染轮数（historyTurns，>0）时，
         * 绕过 replaying 闸门把当前快照推给 UI 一次，让界面尽早显示这批消息、动画得以熄灭；
         * 之后的回放继续静默累积，待 session/load 完成再按正常闸门发布完整快照。
         * 0 或负数表示禁用（等全量回放完成再发布）。
         */
        private fun maybeEarlyPublish() {
            if (!replaying || earlyPublished) return
            val threshold = settings.historyTurns
            if (threshold <= 0) return
            if (events.turnCount() < threshold) return
            earlyPublished = true
            val snap = events.snapshot()
            SyncDiagnostics.log(
                "acp",
                "提前发布 conv=${session.conversationId} turns=${events.turnCount()} " +
                    "threshold=$threshold msgs=${snap.messages.size} → 熄灭加载动画"
            )
            onEarlyPublish?.invoke(session.conversationId, snap)
        }

        /**
         * 回放期进度上报：每 [REPLAY_PROGRESS_INTERVAL_MS] 报一次「已收到 N 条」，
         * 只更新数字、不推消息内容（与 CloudBuddy publishReplayProgress 同构）。
         */
        private fun reportReplayProgress() {
            if (!replaying) return
            val now = System.currentTimeMillis()
            if (now - lastReplayProgressAt < REPLAY_PROGRESS_INTERVAL_MS) return
            lastReplayProgressAt = now
            onReplayProgress?.invoke(session.conversationId, events.messageCount(), events.turnCount())
        }

        internal fun beginTurn(text: String) {
            events.beginTurn(text)
            publish()
        }

        internal fun publish() {
            if (!replaying && alive && links[session.conversationId] === this) {
                onStreamChanged?.invoke(session.conversationId, events.snapshot())
            }
        }

        /**
         * 逐帧摘要落盘到对话流日志（仅「全部输出」档可见）。
         * 关键在记录服务端到底推了什么：每帧的 method / sessionUpdate 类型 / status / 终态标记，
         * 用来定位「agent 已完成但流不推终态」时服务端究竟缺了哪一帧。绝不打印正文，避免泄露隐私。
         */
        private fun logFrame(root: JSONObject) {
            if (FlowLogger.currentLevel() != FlowLogger.LEVEL_ALL) return
            runCatching {
                val conv = session.conversationId
                val method = root.optString("method")
                val hasId = root.has("id")
                when {
                    method.isEmpty() -> {
                        // RPC 响应：prompt 的 result/error 决定 finishTurn，是终态的关键来源。
                        val result = root.optJSONObject("result")
                        val err = root.optJSONObject("error")
                        FlowLogger.i("sse", "RESP conv=$conv id=${root.optInt("id", -1)} " +
                            "result=${result != null} err=${err?.optString("message")?.take(80).orEmpty()}")
                    }
                    method == "session/endTurn" -> {
                        val params = root.optJSONObject("params")
                        FlowLogger.w("sse", "END_TURN conv=$conv reason=${params?.optString("stopReason").orEmpty()} " +
                            "replaying=$replaying")
                    }
                    method == ACP_QUESTION || method.contains("request_permission", ignoreCase = true) ||
                        method.contains("requestPermission", ignoreCase = true) -> {
                        FlowLogger.w("sse", "ASK conv=$conv method=$method replaying=$replaying hasId=$hasId")
                    }
                    method == "session/update" || method == "sessionUpdate" -> {
                        val params = root.optJSONObject("params")
                        val update = params?.optJSONObject("update") ?: params
                        val kind = update?.optString("sessionUpdate").orEmpty()
                        val meta = update?.optJSONObject("_meta")
                        val cb = meta?.optJSONObject("codebuddy.ai")
                        val state = meta?.optString("codebuddy.ai/status").takeIf { !it.isNullOrBlank() }
                            ?: cb?.optString("status").orEmpty()
                        val snapshot = meta?.optBoolean("codebuddy.ai/isSnapshot") == true ||
                            cb?.optBoolean("isSnapshot") == true
                        val mode = meta?.optString("codebuddy.ai/mode").orEmpty().ifBlank {
                            cb?.optString("mode").orEmpty()
                        }
                        FlowLogger.i("sse", "UPDATE conv=$conv kind=$kind state=$state " +
                            "snapshot=$snapshot mode=$mode replaying=$replaying")
                    }
                    else -> FlowLogger.i("sse", "METHOD conv=$conv method=$method hasId=$hasId replaying=$replaying")
                }
            }
        }

        internal fun receive(data: String) {
            val envelope = runCatching { JSONObject(data) }.getOrNull() ?: return
            // 官方 CA2 通道把 ACP 帧包在 {message: <frame>} 里（历史 JSONL 每轮即此格式）。
            // session/resume 的 SSE 响应也可能沿用该包装：若不解包，pending[id] 永远匹配不到，
            // resume 会一直等满超时 → 被误判为「不支持」→ 降级回 session/load 全量回放。
            // 这里只在 message 内容确实是 RPC 帧（带 id/method）时解包，裸帧保持原样，绝不误伤。
            val root = envelope.optJSONObject("message")
                ?.takeIf { it.has("id") || it.has("method") }
                ?: envelope
            logFrame(root)
            val id = root.optInt("id", -1)
            if (!root.has("method")) {
                val request = pending[id] ?: return
                request.response = root
                if (request.method == ACP_PROMPT) events.finishTurn(root.optJSONObject("result"), root.optJSONObject("error"))
                if (request.method == ACP_LOAD) {
                    val hasError = root.has("error")
                    SyncDiagnostics.log(
                        "acp",
                        "session/load 响应到达 conv=${session.conversationId} hasError=$hasError " +
                            "msgs=${events.messageCount()} 旧replaying=$replaying " +
                            "err=${root.optJSONObject("error")?.optString("message")?.take(120)}"
                    )
                    // 回放闸门必须关闭，否则 publish 的 !replaying 判定会让后续 SSE 推来的
                    // 最新一轮永远上不了屏（「能拉到旧轮、缺最新轮」的根因）。
                    // 带 error 也要关——错误由 rpc 的 response 检查负责抛出，这里只管闸门。
                    closeReplayGate("session/load 响应")
                    SyncDiagnostics.log("acp", "回放闸门关闭 conv=${session.conversationId} → publish 最新快照")
                }
                publish()
                request.done.countDown()
            } else if (root.has("id")) {
                acceptServerRequest(root)
            } else if (events.accept(root, replaying)) {
                // 回放期只报「已收到 N 条」，不推中间态；publish() 内部已有 replaying 闸门。
                if (replaying) {
                    reportReplayProgress()
                    // 达到用户设置的轮数就提前发布一次，让界面先显示这批消息、动画熄灭，
                    // 而非死等全量回放完成。后续回放继续静默累积。
                    maybeEarlyPublish()
                }
                publish()
            }
            lastUsedAt = System.currentTimeMillis()
        }

        private fun acceptServerRequest(root: JSONObject) {
            val rpcId = root.opt("id") ?: return
            if (rpcId !is String && rpcId !is Number) return
            val method = root.optString("method")
            val permission = method == "session/request_permission" || method == "session/requestPermission"
            val params = root.optJSONObject("params")
            val target = params?.optString("sessionId").orEmpty()
            if (target.isNotBlank() && target != session.sessionId && target != session.conversationId) return
            val question = if (permission || method == ACP_QUESTION) {
                params?.let { parseAsk(it, rpcId, permission) }
            } else null
            if (question != null) {
                if (events.showAsk(question)) publish()
                return
            }
            // A response may arrive on the same SSE stream, so never POST from its reader.
            serverReplyExecutor.execute {
                runCatching {
                    replyToServer(rpcId, "error", JSONObject()
                        .put("code", if (permission || method == ACP_QUESTION) -32602 else -32601)
                        .put("message", if (permission || method == ACP_QUESTION) "Invalid params" else "Method not found"))
                }
            }
        }

        internal fun replyToServer(id: Any, field: String, payload: JSONObject) {
            if (!alive) throw IOException("ACP 连接已关闭")
            postPayload(
                url, bearer, connectionId, sessionToken,
                JSONObject().put("jsonrpc", "2.0").put("id", id).put(field, payload),
                READ_TIMEOUT, "server response", ::receive
            )
        }

        internal fun recordAskAnswer(question: AskQuestion, answer: String, messageIndex: Int) {
            events.resolveAsk(question, answer, messageIndex)
            publish()
        }

        /**
         * 发 initialize 并返回完整响应，供解析 capabilities。
         * 官方靠 `capabilities.sessionCapabilities.resume` 是否出现判断服务端支持 session/resume，
         * 而不是盲发一个 resume 赌响应——我们过去盲发导致 resume 从未真正走通。
         */
        private fun initializeCore(): JSONObject? {
            SyncDiagnostics.log("acp", "initialize conv=${session.conversationId} mcpServers=[] (requestMcp=false)")
            val params = JSONObject().put("protocolVersion", 1).put("clientCapabilities", JSONObject()
                .put("fs", JSONObject().put("readTextFile", false).put("writeTextFile", false)))
            val id = requestSeq.incrementAndGet()
            val request = PendingRpc("initialize")
            pending[id] = request
            return try {
                postRpc(url, bearer, connectionId, sessionToken, "initialize", params, READ_TIMEOUT, id, ::receive)
                if (!request.done.await(READ_TIMEOUT.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    SyncDiagnostics.log("acp", "initialize 超时 conv=${session.conversationId}")
                    null
                } else {
                    val resp = request.response
                    SyncDiagnostics.log("acp", "initialize 响应 conv=${session.conversationId} resp=${resp?.toString()?.take(800)}")
                    resp
                }
            } catch (t: Throwable) {
                SyncDiagnostics.log("acp", "initialize 异常 conv=${session.conversationId} ${t::class.java.simpleName}: ${t.message}")
                null
            } finally {
                pending.remove(id)
            }
        }

        /** 官方：capabilities.sessionCapabilities.resume 字段存在即视为支持 resume。 */
        private fun resumeAdvertised(resp: JSONObject?): Boolean {
            val result = resp?.optJSONObject("result") ?: resp ?: return false
            val caps = result.optJSONObject("capabilities") ?: return false
            val sc = caps.optJSONObject("sessionCapabilities")
            val advertised = sc != null && (sc.has("resume") || sc.optBoolean("resume"))
            SyncDiagnostics.log("resume", "capabilities conv=${session.conversationId} resume=$advertised sessionCapabilities=${sc?.toString()?.take(400)}")
            return advertised
        }

        internal fun initialize(session: Session) {
            initializeCore()
            loadHistory(session)
        }

        /** session/load：完整回放历史（传统路径 / resume 失败时的回退）。 */
        private fun loadHistory(session: Session) {
            // session/load 要等整段历史回放完才回响应，长会话远不止 15s。用独立的长超时，
            // 且「超时不等于失败」：超时只说明历史可能没放完，连接本身仍可用。若判成失败
            // 就会 close()+重试，长会话重试 3 次全超时 → 全量同步失败（对齐 CloudBuddy）。
            SyncDiagnostics.log("acp", "session/load 开始 conv=${session.conversationId} timeout=${LOAD_TIMEOUT} (完整回放)")
            try {
                rpc(ACP_LOAD, JSONObject().put("sessionId", session.sessionId)
                    .put("cwd", session.cwd ?: "/workspace").put("mcpServers", JSONArray()),
                    timeoutMs = LOAD_TIMEOUT, timeoutIsFailure = false)
                SyncDiagnostics.log("acp", "session/load 完成 conv=${session.conversationId}")
            } catch (t: Throwable) {
                SyncDiagnostics.log("acp", "session/load 异常 conv=${session.conversationId} ${t::class.java.simpleName}: ${t.message}")
                throw t
            }
        }

        /**
         * 快速绑定（验证版）：initialize 解析 capabilities，服务端声明支持 resume 时用
         * session/resume 接上活会话（不回放历史，服务端会推 isSnapshot 最新状态），
         * 配合本地缓存秒开即可第一时间拿到最新轮次。不声明支持或失败则回退 [loadHistory]。
         *
         * @return true 表示走的是 resume 快路径（未回放历史）；false 表示回退了 session/load。
         */
        internal fun initializeWithResume(session: Session): Boolean {
            SyncDiagnostics.log("resume", "绑定开始 conv=${session.conversationId}")
            val resp = initializeCore()
            if (!resumeAdvertised(resp)) {
                SyncDiagnostics.log("resume", "resume 未声明 conv=${session.conversationId} → 回退 session/load 完整回放")
                loadHistory(session)
                return false
            }
            if (tryResume(session)) {
                // resume 成功：打开推送闸门。服务端随后推的 isSnapshot 最新态会被 reducer 收下，
                // 经 onStreamChanged 合并到本地缓存之上——最新轮次第一时间到达。
                closeReplayGate("session/resume 成功")
                publish()
                SyncDiagnostics.log("resume", "resume 成功 conv=${session.conversationId} → 免全量回放，等最新快照")
                return true
            }
            SyncDiagnostics.log("resume", "resume 握手失败 conv=${session.conversationId} → 回退 session/load 完整回放")
            loadHistory(session)
            return false
        }

        /**
         * 软失败探测 session/resume：不支持/报错/超时都只返回 false，绝不 close 连接
         * （失败后还要在同一条连接上回退 session/load）。复用 pending/CountDownLatch 机制，
         * 但不走 [rpc] 的「失败即 close」语义。等待用短超时 [RESUME_TIMEOUT]，避免服务端
         * 静默不应答时卡满 90s 才回退——那样用户看到的就是「卡住再全量回放」的降级观感。
         */
        private fun tryResume(session: Session): Boolean {
            val params = JSONObject().put("sessionId", session.sessionId)
                .put("cwd", session.cwd ?: "/workspace").put("mcpServers", JSONArray())
            val id = requestSeq.incrementAndGet()
            val request = PendingRpc(ACP_RESUME)
            pending[id] = request
            val started = System.currentTimeMillis()
            try {
                postRpc(url, bearer, connectionId, sessionToken, ACP_RESUME, params, RESUME_TIMEOUT, id, ::receive)
                if (!request.done.await(RESUME_TIMEOUT.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    SyncDiagnostics.log("resume", "resume 超时 conv=${session.conversationId} waited=${System.currentTimeMillis() - started}ms timeout=$RESUME_TIMEOUT")
                    return false
                }
                val response = request.response ?: run {
                    SyncDiagnostics.log("resume", "resume 空响应 conv=${session.conversationId} waited=${System.currentTimeMillis() - started}ms")
                    return false
                }
                if (response.has("error")) {
                    SyncDiagnostics.log(
                        "resume",
                        "resume 返回 error conv=${session.conversationId} msg=${response.optJSONObject("error")?.optString("message")}"
                    )
                    return false
                }
                lastUsedAt = System.currentTimeMillis()
                SyncDiagnostics.log("resume", "resume 握手成功 conv=${session.conversationId} waited=${System.currentTimeMillis() - started}ms")
                return true
            } catch (t: Throwable) {
                SyncDiagnostics.log("resume", "resume 异常 conv=${session.conversationId} ${t::class.java.simpleName}: ${t.message} waited=${System.currentTimeMillis() - started}ms")
                return false
            } finally {
                pending.remove(id)
            }
        }

        @Volatile
        private var closed = false

        @Volatile
        var lastUsedAt: Long = System.currentTimeMillis()
            private set

        val alive: Boolean get() = !closed

        /**
         * @param timeoutIsFailure 超时是否判为失败并关闭连接。session/load 必须传 false——
         *   历史是边放边到的，响应晚到只说明「可能还有没放完的历史」，连接本身仍可用；
         *   把超时判失败会 close+重试，长会话重试 3 次全超时 → 全量同步失败（对齐
         *   CloudBuddy「超时不等于失败」的修复）。
         */
        fun rpc(
            method: String,
            params: JSONObject,
            timeoutMs: Int = READ_TIMEOUT,
            timeoutIsFailure: Boolean = true,
        ) {
            if (!alive) throw IOException("ACP 连接已关闭")
            if (method == ACP_CANCEL) {
                postRpc(url, bearer, connectionId, sessionToken, method, params, timeoutMs, null, ::receive)
                return
            }
            val id = requestSeq.incrementAndGet()
            val request = PendingRpc(method)
            pending[id] = request
            try {
                postRpc(url, bearer, connectionId, sessionToken, method, params, timeoutMs, id, ::receive)
                if (!request.done.await(timeoutMs.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    if (!timeoutIsFailure) {
                        // 超时但连接仍可用：不 close、不重试，已回放的部分快照作为结果。
                        // 关闭回放闸门让 publish 能推送，否则界面永久停在回放态。
                        if (method == ACP_LOAD) {
                            closeReplayGate("session/load 超时收尾")
                            SyncDiagnostics.log("acp", "session/load 超时收尾 conv=${session.conversationId} 已收 msgs=${events.messageCount()} → publish")
                            publish()
                        }
                        return
                    }
                    throw java.net.SocketTimeoutException("ACP $method 等待响应超时")
                }
                request.response?.optJSONObject("error")?.let {
                    throw IllegalStateException(it.optString("message").ifBlank { "ACP $method 失败" })
                }
                if (request.response == null) throw IOException("ACP 连接已断开")
                lastUsedAt = System.currentTimeMillis()
            } catch (failure: java.net.SocketTimeoutException) {
                // postRpc 读流时也可能先抛超时（load 的 SSE 迟迟不来），这里同样按语义分流：
                // session/load 的超时是非致命的——连接本身仍可用、历史事件还在边放边到，
                // 绝不 close()，否则 openLoadedAcpLink 会当成 recoverable 重试，长会话三次
                // 全超时 → 同步失败。只关闭回放闸门让已收到的快照能上屏。
                if (!timeoutIsFailure) {
                    if (method == ACP_LOAD) {
                        closeReplayGate("session/load 读流超时收尾")
                        SyncDiagnostics.log("acp", "session/load 读流超时收尾 conv=${session.conversationId} 已收 msgs=${events.messageCount()} → publish")
                        publish()
                    }
                    return
                }
                close()
                throw failure
            } catch (failure: IOException) {
                // The server may have accepted the prompt. Only drop this exact transport.
                close()
                throw failure
            } finally {
                pending.remove(id)
            }
        }

        /**
         * 软失败的 RPC：返回原始响应（含 result/error），超时/IO/不支持一律返回 null，
         * 绝不 close 连接。给 session/steer 这种「可选增强、失败要能原地降级」的方法用——
         * 不能像 [rpc] 那样失败就掐断当前正在跑的实时流。
         */
        fun rpcForResult(method: String, params: JSONObject, timeoutMs: Int): JSONObject? {
            if (!alive) return null
            val id = requestSeq.incrementAndGet()
            val request = PendingRpc(method)
            pending[id] = request
            try {
                postRpc(url, bearer, connectionId, sessionToken, method, params, timeoutMs, id, ::receive)
                if (!request.done.await(timeoutMs.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    FlowLogger.w("steer", "conv=$session.conversationId $method 等待回执超时 ${timeoutMs}ms（软失败，不断连）")
                    return null
                }
                return request.response
            } catch (t: Throwable) {
                FlowLogger.w("steer", "conv=$session.conversationId $method 异常 ${t::class.java.simpleName}: ${t.message?.take(80)}（软失败，不断连）")
                return null
            } finally {
                pending.remove(id)
            }
        }

        override fun close() {
            closed = true
            pending.values.forEach { it.done.countDown() }
            runCatching { raw.disconnect() }
        }
    }

    private class PendingRpc(val method: String) {
        val done = java.util.concurrent.CountDownLatch(1)
        @Volatile var response: JSONObject? = null
    }

    private val links = java.util.concurrent.ConcurrentHashMap<String, AcpLink>()
    private val serverReplyExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile private var linksClosed = false

    @Synchronized private fun linkOf(id: String, initial: Session? = null): AcpLink {
        check(!linksClosed) { "会话已关闭" }
        links[id]?.takeIf { it.alive }?.let { return it }
        val link = openLoadedAcpLink(
            sessionForAttempt = { attempt ->
                check(!linksClosed) { "会话已关闭" }
                if (attempt == 0 && initial != null) initial else fetchSession(id)
            },
            open = ::openLink,
            load = { transport, session ->
                transport.initialize(session)
                if (!transport.alive) throw IOException("ACP 连接已断开")
            }
        )
        links[id] = link
        if (linksClosed) {
            links.remove(id, link)
            link.close()
            error("会话已关闭")
        }
        link.publish()
        return link
    }

    /**
     * 冷启动建连：initialize 探测 capabilities，支持则 session/resume 直接绑定活会话
     * （不回放历史），配合本地缓存秒开；不支持则回退 session/load。
     * 已有活连接则直接复用。
     *
     * @return 是否走了 resume 快路径（true=未回放历史）。建连本身失败会抛异常由调用方兜底。
     */
    internal fun openForResume(id: String): Boolean {
        check(!linksClosed) { "会话已关闭" }
        links[id]?.takeIf { it.alive }?.let {
            SyncDiagnostics.log("resume", "openForResume conv=$id 复用已有活连接")
            return true
        }
        var viaResume = false
        val link = openLoadedAcpLink(
            sessionForAttempt = { attempt -> fetchSession(id) },
            open = ::openLink,
            load = { transport, session ->
                viaResume = transport.initializeWithResume(session)
                if (!transport.alive) throw IOException("ACP 连接已断开")
            }
        )
        links[id] = link
        if (linksClosed) {
            links.remove(id, link)
            link.close()
            error("会话已关闭")
        }
        link.publish()
        SyncDiagnostics.log("resume", "openForResume conv=$id viaResume=$viaResume messages=${link.snapshot().messages.size}")
        return viaResume
    }

    fun closeAllLinks() {
        linksClosed = true
        links.values.forEach { it.close() }
        links.clear()
        serverReplyExecutor.shutdown()
    }

    fun trimLinks(maxIdleMs: Long) {
        val now = System.currentTimeMillis()
        links.values
            .filter { !it.alive || now - it.lastUsedAt > maxIdleMs }
            .forEach { link -> if (links.remove(link.session.conversationId, link)) link.close() }
    }

    private fun openLink(session: Session): AcpLink {
        val url = normalizeLink(session.link)
        SyncDiagnostics.log(
            "acp",
            "连接建立开始 conv=${session.conversationId} host=${runCatching { URL(url).host }.getOrDefault("?")} sessionId=${session.sessionId}"
        )
        val raw = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = LINK_READ_TIMEOUT
            setRequestProperty("Authorization", "Bearer ${session.token}")
            setRequestProperty("User-Agent", settings.userAgent)
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("Origin", base())
            setRequestProperty("Cache-Control", "no-cache")
            useCaches = false
        }
        val connectionId: String
        val sessionToken: String
        try {
            val status = raw.responseCode
            if (status !in 200..299) {
                SyncDiagnostics.log("acp", "连接失败 conv=${session.conversationId} HTTP $status")
                throw AcpHttpException(status, "连接")
            }
            if (!raw.contentType.orEmpty().contains("text/event-stream", ignoreCase = true)) {
                SyncDiagnostics.log("acp", "连接失败 conv=${session.conversationId} 非事件流 contentType=${raw.contentType}")
                throw IOException("ACP 接入点未返回事件流")
            }
            connectionId = raw.getHeaderField(ACP_CONNECTION_HEADER)?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw IOException("ACP 服务未返回连接标识")
            sessionToken = raw.getHeaderField(ACP_SESSION_TOKEN_HEADER)?.trim().orEmpty()
            SyncDiagnostics.log("acp", "连接成功 conv=${session.conversationId} status=$status connId=${connectionId.take(10)}")
        } catch (t: Throwable) {
            SyncDiagnostics.log("acp", "连接异常 conv=${session.conversationId} ${t::class.java.simpleName}: ${t.message}")
            runCatching { raw.disconnect() }
            throw t
        }
        val link = AcpLink(session, url, session.token, connectionId, sessionToken, raw)
        // Decode every event on the same stream used by session/load and session/prompt.
        Thread({
            runCatching {
                BufferedReader(InputStreamReader(raw.inputStream, Charsets.UTF_8)).use { reader ->
                    readSse(reader, link::receive)
                }
            }
            link.close()
        }, "acp-link-${session.conversationId}").apply { isDaemon = true }.start()
        return link
    }

    fun hasLink(id: String): Boolean = links[id]?.alive == true

    private fun postRpc(
        url: String,
        token: String,
        connectionId: String,
        acpSessionToken: String,
        method: String,
        params: JSONObject,
        readTimeout: Int = READ_TIMEOUT,
        requestId: Int?,
        receive: (String) -> Unit
    ) {
        val payload = JSONObject()
            .put("jsonrpc", "2.0")
            .put("method", method)
            .put("params", params)
        requestId?.let { payload.put("id", it) }
        postPayload(url, token, connectionId, acpSessionToken, payload, readTimeout, method, receive)
    }

    private fun postPayload(
        url: String,
        token: String,
        connectionId: String,
        acpSessionToken: String,
        payload: JSONObject,
        readTimeout: Int,
        method: String,
        receive: (String) -> Unit
    ) {
        val post = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT
            this.readTimeout = readTimeout
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("User-Agent", settings.userAgent)
            if (acpSessionToken.isNotBlank()) setRequestProperty(ACP_SESSION_TOKEN_HEADER, acpSessionToken)
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json, text/event-stream")
            setRequestProperty(ACP_CONNECTION_HEADER, connectionId)
        }
        try {
            post.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = post.responseCode
            if (code !in 200..299) throw AcpHttpException(code, method)
            post.inputStream?.let { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
                    if (post.contentType.orEmpty().contains("text/event-stream", ignoreCase = true)) {
                        readSse(reader, receive)
                    } else {
                        val body = reader.readText()
                        if (body.isNotBlank()) receive(body)
                    }
                }
            }
        } finally {
            post.disconnect()
        }
    }

    // ---------- 内部：解析 ----------

    private fun parseSession(id: String, o: JSONObject?): Session? {
        if (o == null) return null
        val link = o.optString("link").ifBlank { o.optString("endpoint") }.ifBlank { o.optString("url") }
        val token = o.optString("token")
        if (link.isBlank() || token.isBlank()) return null
        return Session(
            conversationId = id,
            link = link,
            token = token,
            cwd = o.optString("cwd").takeIf { it.isNotBlank() },
            sandboxId = o.optString("sandboxId").takeIf { it.isNotBlank() },
            dataEndpoint = SandboxFiles.dataEndpoint(o),
            sessionId = o.optString("sessionId").ifBlank { o.optString("session_id") }.ifBlank { id },
            runtimeId = o.optString("runtimeId").ifBlank { o.optString("runtime_id") }.ifBlank { null }
        )
    }

    private fun parseConversation(o: JSONObject?, raw: String = o?.toString().orEmpty()): RemoteConversation? {
        if (o == null) return null
        val id = o.optString("id").ifBlank { o.optString("conversationId") }
        if (id.isBlank()) return null
        val session = o.optJSONObject("session")
        val status = TaskStates.remoteStatus(o)
        return RemoteConversation(
            id = id,
            title = o.optString("name").takeIf { it.isNotBlank() }
                ?: o.optString("title").takeIf { it.isNotBlank() },
            status = status,
            model = sequenceOf(
                o.optString("model"),
                o.optJSONObject("status")?.optString("model").orEmpty(),
                session?.optString("model").orEmpty()
            ).firstOrNull { it.isNotBlank() },
            session = parseSession(id, session),
            artifacts = artifactsOf(raw),
            ask = askOf(o, status),
            // 官方云盘历史定位字段在会话对象顶层；session 子对象里也兜一层。
            sessionId = o.optString("session_id").ifBlank { o.optString("sessionId") }
                .ifBlank { session?.optString("session_id").orEmpty() }.ifBlank { null },
            runtimeId = o.optString("runtime_id").ifBlank { o.optString("runtimeId") }
                .ifBlank { session?.optString("runtime_id").orEmpty() }.ifBlank { null },
            projectId = o.optString("project_id").ifBlank { o.optString("projectId") }
                .ifBlank { o.optJSONObject("manifest")?.optString("projectId").orEmpty() }.ifBlank { null }
        )
    }

    private fun artifactsOf(raw: String): List<Artifact> =
        ARTIFACT_URI.findAll(raw)
            .map { ArtifactKeys.trimTail(it.value) }
            .filter { it.length > "agent://files/".length }
            .distinct()
            .map { uri ->
                val name = ArtifactKeys.decodeSegment(uri.substringAfterLast('/')).ifBlank { "产物文件" }
                Artifact(name = name, uri = uri)
            }
            .toList()

    private fun askOf(o: JSONObject, status: String): AskQuestion? {
        findQuestions(o)?.let { questions ->
            parseAsk(JSONObject().put("questions", questions))?.let { ask ->
                return ask.copy(requestId = findInterruptionId(o))
            }
        }
        return if (status in WAITING_STATES) AskQuestion(listOf(AskItem("q-0", ""))) else null
    }

    private fun findQuestions(node: Any?): JSONArray? = when (node) {
        is JSONObject -> node.optJSONArray("questions")?.takeIf { it.length() > 0 }
            ?: node.keys().asSequence().mapNotNull { findQuestions(node.opt(it)) }.firstOrNull()
        is JSONArray -> (0 until node.length()).asSequence().mapNotNull { findQuestions(node.opt(it)) }.firstOrNull()
        else -> null
    }

    private fun findInterruptionId(node: Any?): String? = when (node) {
        is JSONObject -> {
            node.askId() ?: node.keys().asSequence().mapNotNull { findInterruptionId(node.opt(it)) }.firstOrNull()
        }
        is JSONArray -> (0 until node.length()).asSequence().mapNotNull { findInterruptionId(node.opt(it)) }.firstOrNull()
        else -> null
    }

    private fun base() = settings.baseUrl.trimEnd('/').ifBlank { CloudSettings.DEFAULT_BASE_URL }

    private fun normalizeLink(link: String) = link.replace(Regex("^http://"), "https://")

    private fun enc(raw: String) = URLEncoder.encode(raw, "UTF-8")

    private fun nextRequestId() = "wb-watch-${requestSeq.incrementAndGet()}"

    companion object {
        /** 兜底模型：账号没有显式选择时使用（官方端默认）。 */
        const val DEFAULT_MODEL = "hy4-preview"

        private val PAID_PACKAGE_CODES = listOf(
            "TCACA_code_001_PqouKr6QWV",
            "TCACA_code_002_AkiJS3ZHF5",
            "TCACA_code_006_DbXS0lrypC",
            "TCACA_code_029_6wCGEWquYy",
            "TCACA_code_030_BjSt89qTvr",
            "TCACA_code_035_ArVxJcGDsm",
            "TCACA_code_036_lupO5WgNdG",
            "TCACA_code_037_WxOD3MpI2o",
            "TCACA_code_038_OhvqZtiPKr",
            "TCACA_code_039_KRcQj7wUat",
            "TCACA_code_040_mi9rCYg46x"
        )

        private const val TITLE_LIMIT = 100
        private const val CONNECT_TIMEOUT = 8_000
        private const val READ_TIMEOUT = 15_000
        /** session/load 的专用长超时：响应要等整段历史回放完，长会话远超 15s（对齐 CloudBuddy 90s）。 */
        private const val LOAD_TIMEOUT = 90_000
        /**
         * session/resume 是「能力探测」，不能复用 LOAD_TIMEOUT——服务端不支持 resume 时
         * 既可能快速回 method-not-found，也可能静默不应答；若等满 90s 才回退，用户看到的
         * 就是卡十几秒再全量回放（疑似降级）。给一个短超时，快速判定并写诊断日志。
         */
        private const val RESUME_TIMEOUT = 12_000
        private const val PROMPT_READ_TIMEOUT = 10 * 60_000
        /** steer 只是「注入确认」，回执应当很快；短超时便于不支持时快速软降级。 */
        private const val STEER_TIMEOUT = 10_000
        private const val TRANSFER_TIMEOUT = 60_000
        private const val LINK_READ_TIMEOUT = 10 * 60_000
        private const val CANCEL_TIMEOUT = 8_000
        /** 回放进度上报间隔：只更新一行「已收到 N 条」，不触发消息列表重建。 */
        private const val REPLAY_PROGRESS_INTERVAL_MS = 300L

        private const val MAX_INLINE_IMAGE = 8 * 1024 * 1024
        private const val MAX_CACHED_UPLOADS = 4

        private const val HTTP_UNAUTHORIZED = 401
        private const val MAX_AUTH_ATTEMPTS = 2
        private const val RENEW_THROTTLE_MS = 5_000L
        private const val RENEW_BACKOFF_MS = 60_000L
        private val renewLock = Any()

        private const val ACP_CONNECTION_HEADER = "Acp-Connection-Id"
        private const val ACP_SESSION_TOKEN_HEADER = "acp-session-token"
        private const val ACP_PROMPT = "session/prompt"
        private const val ACP_CANCEL = "session/cancel"
        private const val ACP_SET_MODEL = "session/set_model"
        private const val ACP_SET_CONFIG_OPTION = "session/set_config_option"
        private const val ACP_LOAD = "session/load"
        private const val ACP_RESUME = "session/resume"
        private const val ACP_RESOLVE_INTERRUPTION = "_codebuddy.ai/resolveInterruption"
        /** 向正在执行的轮次注入消息（官方 ACP 扩展，替代「取消重发」）。 */
        private const val ACP_STEER = "session/steer"
        private const val REQUEST_ID_HEADER = "X-Request-ID"

        private val ARTIFACT_URI = Regex("""(?:agent://(?:files/)?|file:///(?:workspace|root)/)[^\s"'\\()\[\]{}<>，。；：！？、]+""")

        private val WAITING_STATES = setOf(
            "WAITING_USER_INPUT", "WAITING_INPUT", "REQUIRES_ACTION", "PAUSED", "BLOCKED"
        )
        private const val SUBMITTED_FROM = "web"
        private const val CLIENT_PLATFORM = "web"
        private const val USAGE_PACK_LIMIT = 100

        private const val CONVERSATION_ORIGINS =
            "agents,workbuddy-mp,workbuddy-app,openapi,workbuddy-deploy"


        private val requestSeq = AtomicInteger(0)
    }
}

/** 网关已不认当前登录态且静默续期失败，界面据此提示用户重新登录。 */
class SessionExpiredException(message: String) : RuntimeException(message)
