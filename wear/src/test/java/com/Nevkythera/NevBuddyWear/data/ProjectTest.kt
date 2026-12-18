package com.Nevkythera.NevBuddyWear.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** 云端项目字段解析：服务端 camelCase / snake_case 两种写法都要认。 */
class ProjectTest {

    @Test fun `camelCase fields are parsed`() {
        val p = Project.fromJson(JSONObject()
            .put("projectId", "p1")
            .put("name", "团队知识库")
            .put("instruction", "用中文回答")
            .put("memberCount", 5)
            .put("memberCapacityMax", 20)
            .put("ownerName", "Nev")
            .put("role", "admin")
            .put("pinned", true))
        assertEquals("p1", p.id)
        assertEquals("团队知识库", p.name)
        assertEquals("用中文回答", p.instruction)
        assertEquals(5, p.memberCount)
        assertEquals(20, p.memberCapacityMax)
        assertEquals("Nev", p.ownerName)
        assertEquals("admin", p.role)
        assertEquals(true, p.pinned)
    }

    @Test fun `snake_case fields and instructions alias are parsed`() {
        val p = Project.fromJson(JSONObject()
            .put("project_id", "p2")
            .put("projectName", "市场调研")
            .put("instructions", "字段一律标注来源")
            .put("member_count", 3)
            .put("owner_name", "Alice"))
        assertEquals("p2", p.id)
        assertEquals("市场调研", p.name)
        assertEquals("字段一律标注来源", p.instruction)
        assertEquals(3, p.memberCount)
        assertEquals("Alice", p.ownerName)
    }

    @Test fun `description is used as instruction fallback`() {
        val p = Project.fromJson(JSONObject()
            .put("id", "p3")
            .put("name", "项目交付")
            .put("description", "按模板输出"))
        assertEquals("按模板输出", p.instruction)
    }

    @Test fun `numeric strings are accepted for counts`() {
        val p = Project.fromJson(JSONObject()
            .put("projectId", "p4")
            .put("name", "Bug 跟踪")
            .put("memberCount", "8"))
        assertEquals(8, p.memberCount)
    }

    @Test fun `project list json array shape`() {
        val arr = JSONArray()
            .put(JSONObject().put("projectId", "a").put("name", "A"))
            .put(JSONObject().put("project_id", "b").put("name", "B"))
        val ids = (0 until arr.length()).map { Project.fromJson(arr.getJSONObject(it)).id }
        assertEquals(listOf("a", "b"), ids)
    }
}
