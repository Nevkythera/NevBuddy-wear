package com.Nevkythera.NevBuddyWear.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 项目内部内容（动态/任务/自动化）字段解析：camelCase / snake_case 都要认。 */
class ProjectContentTest {

    @Test fun `activity camelCase fields`() {
        val a = ProjectActivity.fromJson(JSONObject()
            .put("id", "act1")
            .put("category", "task")
            .put("action", "create")
            .put("summary", "创建了任务 A")
            .put("actor", JSONObject().put("name", "Alice"))
            .put("createdAt", "2026-12-18T10:00:00Z"))
        assertEquals("act1", a.id)
        assertEquals("task", a.category)
        assertEquals("create", a.action)
        assertEquals("创建了任务 A", a.summary)
        assertEquals("Alice", a.actorName)
        assertEquals("2026-12-18T10:00:00Z", a.createdAt)
    }

    @Test fun `activity snake_case and nested user actor`() {
        val a = ProjectActivity.fromJson(JSONObject()
            .put("activity_id", "act2")
            .put("text", "加入了项目")
            .put("user", JSONObject().put("display_name", "Bob"))
            .put("created_at", "2026-12-18 10:00"))
        assertEquals("act2", a.id)
        assertEquals("加入了项目", a.summary)
        assertEquals("Bob", a.actorName)
        assertEquals("2026-12-18 10:00", a.createdAt)
    }

    @Test fun `activity field-newValue change schema`() {
        // web 端活动流真实 schema：field + newValue/oldValue + 嵌套 actor，而非 summary/text。
        val a = ProjectActivity.fromJson(JSONObject()
            .put("id", "act3")
            .put("field", "status")
            .put("newValue", "DONE")
            .put("oldValue", "RUNNING")
            .put("actor", JSONObject().put("name", "Carol").put("id", "u1"))
            .put("createdAt", "2026-12-18T11:00:00Z"))
        assertEquals("act3", a.id)
        assertEquals("status", a.category)
        assertEquals("状态更新", a.action)
        assertTrue(a.summary.contains("DONE"))
        assertTrue(a.summary.contains("RUNNING"))
        assertEquals("Carol", a.actorName)
    }

    @Test fun `activity field-created maps action and uses newValue as summary`() {
        val a = ProjectActivity.fromJson(JSONObject()
            .put("id", "act4")
            .put("field", "created")
            .put("newValue", "新建了任务「发布」")
            .put("actor", JSONObject().put("displayName", "Dave")))
        assertEquals("创建", a.action)
        assertEquals("新建了任务「发布」", a.summary)
        assertEquals("Dave", a.actorName)
    }

    @Test fun `activity skips numeric enums and ids in display fields`() {
        // 服务端活动项里 type/category 常是数字枚举，id 也可能是纯数字——不能显示成「数字」。
        val a = ProjectActivity.fromJson(JSONObject()
            .put("id", 12345)
            .put("type", 2)
            .put("category", 1)
            .put("summary", 99999)
            .put("actor", JSONObject().put("name", 42))
            .put("actorName", "张三"))
        assertEquals("", a.action)          // 数字 type 被跳过（且不再读 type）
        assertEquals("", a.summary)         // 数字 summary 被跳过
        assertEquals("张三", a.actorName)    // 数字 name 跳过，回退到非数字 actorName
    }

    @Test fun `task fields alias`() {
        val t = ProjectTask.fromJson(JSONObject()
            .put("conversationId", "c1")
            .put("name", "撰写周报")
            .put("status", "WORKING")
            .put("model", "claude"))
        assertEquals("c1", t.id)
        assertEquals("撰写周报", t.title)
        assertEquals("WORKING", t.status)
        assertEquals("claude", t.model)
    }

    @Test fun `task snake_case id`() {
        val t = ProjectTask.fromJson(JSONObject()
            .put("task_id", "t2")
            .put("title", "调研")
            .put("state", "DONE"))
        assertEquals("t2", t.id)
        assertEquals("调研", t.title)
        assertEquals("DONE", t.status)
    }

    @Test fun `automation active with schedule text`() {
        val a = ProjectAutomation.fromJson(JSONObject()
            .put("automationId", "a1")
            .put("name", "每日站会")
            .put("scheduleText", "每天 09:00")
            .put("status", "ACTIVE"))
        assertEquals("a1", a.id)
        assertEquals("每日站会", a.name)
        assertEquals("每天 09:00", a.scheduleText)
        assertTrue(a.enabled)
    }

    @Test fun `automation paused by status`() {
        val a = ProjectAutomation.fromJson(JSONObject()
            .put("id", "a2")
            .put("name", "周报汇总")
            .put("status", "PAUSED"))
        assertFalse(a.enabled)
    }

    @Test fun `automation paused flag and nested schedule`() {
        val a = ProjectAutomation.fromJson(JSONObject()
            .put("automation_id", "a3")
            .put("title", "备份")
            .put("paused", true)
            .put("schedule", JSONObject().put("cron", "0 21 * * *")))
        assertEquals("a3", a.id)
        assertEquals("备份", a.name)
        assertEquals("0 21 * * *", a.scheduleText)
        assertFalse(a.enabled)
    }

    @Test fun `todo graphql node with status object`() {
        val t = ProjectTodo.fromJson(JSONObject()
            .put("id", "todo1")
            .put("title", "完成登录页")
            .put("description", "含验证码")
            .put("priority", 1)
            .put("dueDate", "2026-12-20")
            .put("status", JSONObject().put("id", "s1").put("name", "进行中").put("type", "RUNNING"))
            .put("assignees", org.json.JSONArray().put(JSONObject().put("id", "u1").put("name", "Alice"))))
        assertEquals("todo1", t.id)
        assertEquals("完成登录页", t.title)
        assertEquals("进行中", t.statusName)
        assertEquals("RUNNING", t.statusType)
        assertEquals(1, t.priority)
        assertEquals("2026-12-20", t.dueDate)
        assertEquals("Alice", t.assigneeName)
        assertFalse(t.isDone)
    }

    @Test fun `todo done state and summary fallback`() {
        val t = ProjectTodo.fromJson(JSONObject()
            .put("id", "todo2")
            .put("title", "发版")
            .put("summary", "已上线")
            .put("status", JSONObject().put("type", "DONE").put("name", "已完成")))
        assertEquals("已上线", t.description)
        assertEquals("DONE", t.statusType)
        assertTrue(t.isDone)
    }

    @Test fun `drive token parses root folder from resources`() {
        val t = DriveToken.fromJson(JSONObject()
            .put("accessToken", "hdr.eyJjbHQiOiJjbGllbnQtMTIifQ.sig")
            .put("baseUrl", "https://drive.tencent.com")
            .put("dirName", "项目资料")
            .put("resources", org.json.JSONArray().put("root-folder-id")))
        assertTrue(t.ok)
        assertEquals("client-12", t.clientId) // clientId 缺失时从 JWT payload 解 clt
        assertEquals("root-folder-id", t.rootFolderId)
        assertEquals("https://drive.tencent.com", t.baseUrl)
        assertEquals("项目资料", t.dirName)
    }

    @Test fun `drive token ignores wildcard resource`() {
        val t = DriveToken.fromJson(JSONObject()
            .put("accessToken", "a.b.c")
            .put("clientId", "cid")
            .put("resources", org.json.JSONArray().put("*")))
        assertEquals("", t.rootFolderId)
        assertTrue(t.ok)
    }

    @Test fun `drive entry folder and file parsing`() {
        val folder = DriveEntry.fromJson(JSONObject()
            .put("file_id", "f1").put("name", "文档").put("kind", 1))
        assertTrue(folder.isDir)
        assertEquals("dir", folder.kind)
        assertEquals("文档", folder.name)

        val file = DriveEntry.fromJson(JSONObject()
            .put("file_id", "f2").put("name", "报告").put("kind", 2)
            .put("ext", "pdf").put("size", 2048))
        assertFalse(file.isDir)
        assertEquals("pdf", file.kind)
        assertEquals(2048L, file.size)
    }
}
