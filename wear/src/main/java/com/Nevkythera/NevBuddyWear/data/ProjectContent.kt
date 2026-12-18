package com.Nevkythera.NevBuddyWear.data

import org.json.JSONObject

/**
 * 项目内部内容的数据模型（动态 / 任务 / 自动化）。
 *
 * 这些接口来自 web 控制台前端 bundle（`/console/as/projects/...`、`/console/as/conversations`、
 * `/v2/as/scheduler/tasks`），都是 Beta 能力，字段名可能随服务端调整。这里像 web 端归一化函数
 * 一样，读取时对 camelCase / snake_case 做宽容兼容，并保留原始摘要，方便真机校准。
 */

/** 项目动态（活动流）：谁在什么时候做了什么。 */
data class ProjectActivity(
    val id: String,
    /** 活动分类：如 task / automation / member / project。 */
    val category: String = "",
    /** 行为类型：如 create / complete / update / join。 */
    val action: String = "",
    /** 活动描述文本（服务端可能直接给 summary/text/message）。 */
    val summary: String = "",
    /** 发起人显示名。 */
    val actorName: String = "",
    val createdAt: String = "",
) {
    companion object {
        fun fromJson(o: JSONObject): ProjectActivity {
            // 显示文本字段必须用 firstText（跳过数字枚举/id），否则会把 type:2、timestamp 等
            // 数字原样显示成「数字」。
            //
            // 关键：web 端活动流并不是 summary/text 这种直白字段，而是「字段变更」模型：
            //   { id, field, oldValue, newValue, actor:{id,name,displayName}, source, createdAt }
            // field 取值如 status/title/created/due_date/description/priority/tags/assignee，
            // 描述内容在 newValue（配合 oldValue）。web 端用 bKc(field) 映射成 type 再走 i18n。
            // 这里同时兼容两套 schema：直白文本字段（summary/text/...）优先，缺失时回退到
            // field/newValue 模型，保证真机上活动项不再「解析为空 / 只显示数字」。
            val actor = o.optJSONObject("actor") ?: o.optJSONObject("user")
            val actorName = firstText(actor, "name", "displayName", "display_name", "nickname", "username")

            // field 是变更模型的核心字段，可作为 category 与 action 的兜底来源。
            val field = firstText(o, "field", "category", "categoryType", "targetType", "target_type")
            val action = firstText(o, "action", "actionType", "action_type")
                .ifBlank { fieldAction(field) }

            // 描述：先取直白文本字段；没有则用变更模型（有 oldValue 时拼「旧 → 新」，否则用 newValue）；
            // 再没有用嵌套 detail/content。
            val summary = firstText(o, "summary", "text", "message", "title", "description", "content", "contentText")
                .ifBlank { changeSummary(field, o) }
                .ifBlank { firstText(o, "newValue", "new_value", "detail", "value") }
                .ifBlank { firstText(o.optJSONObject("detail"), "text", "message", "content", "name") }

            return ProjectActivity(
                id = firstText(o, "id", "activityId", "activity_id", "eventId", "event_id"),
                category = firstText(o, "category", "categoryType", "targetType", "target_type").ifBlank { field },
                action = action,
                summary = summary,
                actorName = actorName.ifBlank { firstText(o, "actorName", "actor_name", "userName", "user_name") },
                createdAt = firstText(o, "createdAt", "created_at", "time"),
            )
        }

        /** 把 web 端 field（status/title/created/...）映射成可读动作名。 */
        private fun fieldAction(field: String): String = when (field.lowercase()) {
            "created", "create" -> "创建"
            "status", "status_changed" -> "状态更新"
            "title", "title_changed" -> "标题更新"
            "description", "description_changed" -> "描述更新"
            "due_date", "due_date_changed" -> "截止时间更新"
            "start_date", "start_date_changed" -> "开始时间更新"
            "priority", "priority_changed" -> "优先级更新"
            "tags", "tags_changed" -> "标签更新"
            "assignee", "assignee_added" -> "添加成员"
            "assignee_removed" -> "移除成员"
            "comment" -> "评论"
            else -> field
        }

        /** field=newValue 变更模型下，仅有 oldValue 时拼一句「动作: 旧 → 新」描述。 */
        private fun changeSummary(field: String, o: JSONObject): String {
            val nv = firstText(o, "newValue", "new_value")
            val ov = firstText(o, "oldValue", "old_value")
            if (nv.isBlank() || ov.isBlank() || ov == nv) return ""
            val verb = fieldAction(field)
            return if (verb.isNotBlank() && verb != field) "$verb: $ov → $nv" else "$ov → $nv"
        }
    }
}

/** 项目下的任务（会话）：标题 + 状态。点开可在会话详情里查看。 */
data class ProjectTask(
    val id: String,
    val title: String = "",
    val status: String = "",
    val model: String = "",
    val createdAt: String = "",
) {
    companion object {
        fun fromJson(o: JSONObject): ProjectTask = ProjectTask(
            id = firstStr(o, "id", "conversationId", "conversation_id", "taskId", "task_id"),
            title = firstStr(o, "name", "title", "prompt"),
            status = firstStr(o, "status", "state"),
            model = firstStr(o, "model", "modelId", "model_id"),
            createdAt = firstStr(o, "createdAt", "created_at", "updatedAt", "updated_at"),
        )
    }
}

/** 项目下的自动化任务：名称 + 调度文本 + 启用状态。 */
data class ProjectAutomation(
    val id: String,
    val name: String = "",
    /** 调度描述，如「每天 21:00」。 */
    val scheduleText: String = "",
    val enabled: Boolean = true,
    /** 状态原文：ACTIVE / PAUSED 等。 */
    val status: String = "",
) {
    companion object {
        fun fromJson(o: JSONObject): ProjectAutomation {
            val status = firstStr(o, "status", "state")
            val schedule = o.optJSONObject("schedule")
            val scheduleText = firstStr(o, "scheduleText", "schedule_text").ifBlank {
                firstStr(schedule, "text", "description", "display", "rrule", "cron")
            }
            val enabled = when {
                o.has("enabled") -> o.optBoolean("enabled")
                o.has("isEnabled") -> o.optBoolean("isEnabled")
                o.has("paused") -> !o.optBoolean("paused")
                status.equals("PAUSED", true) || status == "0" -> false
                else -> true
            }
            return ProjectAutomation(
                id = firstStr(o, "id", "automationId", "automation_id", "taskId", "task_id"),
                name = firstStr(o, "name", "title"),
                scheduleText = scheduleText,
                enabled = enabled,
                status = status,
            )
        }
    }
}

/**
 * 项目计划（待办）。来自 `POST /console/as/projects/{id}/plan/todos/graphql`
 * （query ProjectTodos，filter.projectIds=[id]，取 data.todos.nodes）。
 * 字段贴合前端归一化：status 是 {id,name,type}，type 为 CLAIM/RUNNING/PAUSED/DONE/CUSTOM。
 */
data class ProjectTodo(
    val id: String,
    val title: String = "",
    val description: String = "",
    /** 状态显示名（status.name），如「待认领」「进行中」。 */
    val statusName: String = "",
    /** 状态类型：CLAIM/RUNNING/PAUSED/DONE/CUSTOM。 */
    val statusType: String = "",
    val priority: Int? = null,
    val dueDate: String = "",
    val assigneeName: String = "",
    val createdAt: String = "",
) {
    /** 是否为完成态，供 UI 显示勾选样式。 */
    val isDone: Boolean get() = statusType.equals("DONE", true) || statusName.contains("完成")

    companion object {
        fun fromJson(o: JSONObject): ProjectTodo {
            val status = o.optJSONObject("status")
            val assignees = o.optJSONArray("assignees")
            val firstAssignee = assignees?.optJSONObject(0)
            return ProjectTodo(
                id = firstStr(o, "id"),
                title = firstStr(o, "title"),
                description = firstStr(o, "description", "summary"),
                statusName = firstStr(status, "name"),
                statusType = firstStr(status, "type").ifBlank { firstStr(o, "status") },
                priority = optIntOrNull(o, "priority"),
                dueDate = firstStr(o, "dueDate", "due_date"),
                assigneeName = firstStr(firstAssignee, "name"),
                createdAt = firstStr(o, "createdAt", "created_at"),
            )
        }
    }
}

/**
 * 项目网盘令牌。`POST /console/as/netdrive/projects/{id}/access-token` 返回，
 * 后续列目录要用 accessToken/clientId 打腾讯微盘开放 API（drive.tencent.com）。
 */
data class DriveToken(
    val accessToken: String = "",
    val clientId: String = "",
    val baseUrl: String = "",
    /** 项目网盘根目录 fileID：取自 resources[0]（非 "*" 时）。 */
    val rootFolderId: String = "",
    val dirName: String = "",
    val spaceId: String = "",
    val openId: String = "",
) {
    val ok: Boolean get() = accessToken.isNotBlank() && clientId.isNotBlank()

    companion object {
        fun fromJson(o: JSONObject): DriveToken {
            val token = o.optString("accessToken").ifBlank { o.optString("access_token") }
            var clientId = o.optString("clientId").ifBlank { o.optString("client_id") }
            // clientId 缺失时从 JWT payload 解 clt。
            if (clientId.isBlank() && token.contains(".")) {
                runCatching {
                    val payload = token.split(".").getOrNull(1) ?: return@runCatching
                    val padded = payload.replace("-", "+").replace("_", "/").let {
                        it + "=".repeat((4 - it.length % 4) % 4)
                    }
                    val decoded = String(java.util.Base64.getDecoder().decode(padded), Charsets.UTF_8)
                    clientId = JSONObject(decoded).optString("clt")
                }
            }
            val resources = o.optJSONArray("resources")
            val root = if (resources != null && resources.length() > 0) {
                resources.optString(0).takeIf { it.isNotBlank() && it != "*" }.orEmpty()
            } else ""
            return DriveToken(
                accessToken = token,
                clientId = clientId,
                baseUrl = o.optString("baseUrl").ifBlank { o.optString("base_url") },
                rootFolderId = root,
                dirName = o.optString("dirName"),
                spaceId = o.optString("spaceId"),
                openId = o.optString("userId").ifBlank { o.optString("openId") },
            )
        }
    }
}

/** 网盘目录条目（文件 / 文件夹）。来自 `POST /api/v6/open/tdrive/dir/list` 的 entries。 */
data class DriveEntry(
    val id: String,
    val parentId: String = "",
    val name: String = "",
    /** 是否为文件夹。tdrive kind==1 是文件夹。 */
    val isDir: Boolean = false,
    val size: Long = 0,
    val ext: String = "",
    val modifyTime: Long = 0,
) {
    /** 文件类型标记，供 UI 选图标：dir / doc / sheet / slide / pdf / image / other。 */
    val kind: String get() = when {
        isDir -> "dir"
        else -> when (ext.lowercase()) {
            "doc", "docx", "txt", "md" -> "doc"
            "xls", "xlsx", "csv" -> "sheet"
            "ppt", "pptx" -> "slide"
            "pdf" -> "pdf"
            "png", "jpg", "jpeg", "gif", "webp", "bmp" -> "image"
            else -> "other"
        }
    }

    companion object {
        fun fromJson(o: JSONObject): DriveEntry = DriveEntry(
            id = firstStr(o, "file_id", "fileId", "fileID"),
            parentId = firstStr(o, "parent_id", "parentId", "parentID"),
            name = firstText(o, "name", "file_name", "fileName"),
            isDir = run {
                val k = o.opt("kind")
                when {
                    k is Number -> k.toInt() == 1
                    k is String -> k == "1" || k.equals("folder", true) || k.equals("dir", true)
                    else -> false
                }
            },
            size = run {
                val v = o.opt("size")
                when (v) {
                    is Number -> v.toLong()
                    is String -> v.toLongOrNull() ?: 0
                    else -> 0
                }
            },
            ext = firstStr(o, "ext", "extension"),
            modifyTime = run {
                val v = o.opt("modify_time") ?: o.opt("modifyTime")
                when (v) {
                    is Number -> v.toLong()
                    is String -> v.toLongOrNull() ?: 0
                    else -> 0
                }
            },
        )
    }
}

private fun optIntOrNull(o: JSONObject, key: String): Int? {
    val v = o.opt(key)
    if (v is Number) return v.toInt()
    if (v is String) return v.toIntOrNull()
    return null
}

/** 依次尝试多个 key，返回第一个非空字符串。数字会被转成字符串（适合 id/status 等）。 */
private fun firstStr(o: JSONObject?, vararg keys: String): String {
    if (o == null) return ""
    for (k in keys) {
        val v = o.opt(k)
        if (v is String && v.isNotBlank()) return v
        if (v is Number) return v.toString()
    }
    return ""
}

/**
 * 取第一个「显示友好」的文本：跳过数字类型与纯数字字符串，避免把 type:2 / timestamp
 * / 数字 id 当成描述显示出来。适合标题、描述、人名等要展示给用户的字段。
 */
private fun firstText(o: JSONObject?, vararg keys: String): String {
    if (o == null) return ""
    for (k in keys) {
        val v = o.opt(k)
        if (v is String && v.isNotBlank() && !v.all { it.isDigit() }) return v
    }
    return ""
}
