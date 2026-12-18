package com.Nevkythera.NevBuddyWear.data

import org.json.JSONObject

/**
 * 云端项目（WorkBuddy「项目 BETA」）。
 *
 * 项目是团队协作的顶层容器：把指令、连接器、专家、技能和资料组织起来，
 * 项目内的任务自动继承项目指令与资产。字段兼容服务端 camelCase / snake_case
 * 两种写法（前端归一化函数的做法），见 [Project.fromJson]。
 */
data class Project(
    val id: String,
    val name: String,
    /** 项目指令：项目内任务继承的全局行为规则。 */
    val instruction: String = "",
    val memberCount: Int = 0,
    val memberCapacityMax: Int = 0,
    val ownerName: String = "",
    /** 当前用户在该项目的角色：admin / member。 */
    val role: String = "",
    val pinned: Boolean = false,
) {
    companion object {
        fun fromJson(o: JSONObject): Project = Project(
            id = o.optString("projectId").ifBlank { o.optString("project_id") },
            name = o.optString("name").ifBlank { o.optString("projectName") },
            instruction = o.optString("instruction")
                .ifBlank { o.optString("instructions") }
                .ifBlank { o.optString("description") },
            memberCount = optInt(o, "memberCount", "member_count"),
            memberCapacityMax = optInt(o, "memberCapacityMax", "member_capacity_max"),
            ownerName = o.optString("ownerName").ifBlank { o.optString("owner_name") },
            role = o.optString("role"),
            pinned = o.optBoolean("pinned") || o.optBoolean("isPinned"),
        )

        private fun optInt(o: JSONObject, vararg keys: String): Int {
            for (k in keys) {
                val v = o.opt(k)
                if (v is Number) return v.toInt()
                if (v is String) v.toIntOrNull()?.let { return it }
            }
            return 0
        }
    }
}
