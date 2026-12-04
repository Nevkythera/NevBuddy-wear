package com.Nevkythera.NevBuddyWear.presentation

import android.util.Base64
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.Nevkythera.NevBuddyWear.vm.CloudModule
import com.Nevkythera.NevBuddyWear.vm.Overlay

/**
 * 强类型页面（[Overlay]，沿用 NevBuddy 的业务描述）↔ 官方 Wear Navigation 字符串路由的桥接。
 *
 * 完全照搬 Neva 的 NevaRoutes 写法：
 * - 无参页用字符串常量；带参页用 `{占位符}` 模板 + [navArgument]，导航时用 `xxx(...)` 拼真实值；
 * - 参数里的中文/斜杠等特殊字符用 Base64(URL_SAFE) 编码后再放进路径，避免破坏路由分段；
 * - [CloudModule] 携带复杂对象（CloudDestination/CloudEntry），无法序列化进路由，
 *   其 route 用固定值，真实参数由稳定的 NavRenderHost 在渲染时实时提供。
 */
object NevBuddyRoutes {
    const val HOME = "home"
    const val NEW_CHAT = "new_chat"
    const val ADD_PROJECT = "add_project"
    const val MODEL_PICKER = "model_picker"
    const val LOGIN = "login"
    const val ACCOUNTS = "accounts"
    const val ABOUT = "about"
    const val APP_SETTINGS = "app_settings"
    const val DISPLAY_SETTINGS = "display_settings"
    const val CONVERSATION_SETTINGS = "conversation_settings"
    const val STORAGE = "storage"
    const val ARTIFACTS = "artifacts"
    const val SESSIONS = "sessions"
    const val AGENTS = "agents"
    const val CHECKIN = "checkin"
    const val GROWTH_PLAN = "growth_plan"
    const val CLOUD_TOOLS = "cloud_tools"
    const val WORKSPACE = "workspace"

    const val TASK_DETAIL = "task_detail/{id}"
    const val ARG_TASK_ID = "id"
    const val COMPOSE = "compose/{taskId}"
    const val ARG_COMPOSE_TASK_ID = "taskId"
    const val CLOUD_MODULE = "cloud_module"

    /** 带参页的 navArgument 声明（建图用）。 */
    val taskDetailArgs = listOf(navArgument(ARG_TASK_ID) { type = NavType.StringType })
    val composeArgs = listOf(navArgument(ARG_COMPOSE_TASK_ID) { type = NavType.StringType })

    /** Overlay → `navController.navigate(...)` 的目标字符串。 */
    fun navRoute(overlay: Overlay): String = when (overlay) {
        Overlay.NewChat -> NEW_CHAT
        is Overlay.TaskDetail -> "task_detail/${encode(overlay.id)}"
        is Overlay.Compose -> "compose/${encode(overlay.taskId ?: NULL_ARG)}"
        Overlay.AddProject -> ADD_PROJECT
        Overlay.ModelPicker -> MODEL_PICKER
        Overlay.Login -> LOGIN
        Overlay.Accounts -> ACCOUNTS
        Overlay.About -> ABOUT
        Overlay.AppSettings -> APP_SETTINGS
        Overlay.DisplaySettings -> DISPLAY_SETTINGS
        Overlay.ConversationSettings -> CONVERSATION_SETTINGS
        Overlay.Storage -> STORAGE
        Overlay.Artifacts -> ARTIFACTS
        Overlay.Sessions -> SESSIONS
        Overlay.Agents -> AGENTS
        Overlay.Checkin -> CHECKIN
        Overlay.GrowthPlan -> GROWTH_PLAN
        Overlay.CloudTools -> CLOUD_TOOLS
        Overlay.Workspace -> WORKSPACE
        is CloudModule -> CLOUD_MODULE
    }

    /**
     * 路由模板 key（不含真实参数），用于把 NavBackStackEntry.destination.route 反查回页面类型。
     * 带参页的 destination.route 就是 `{...}` 模板本身。
     */
    fun isHome(route: String?): Boolean = route == HOME

    /** 快照上一页：从 NavBackStackEntry 还原弱类型 Overlay（复杂页返回 null，由 holder 兜底）。 */
    fun fromEntry(entry: NavBackStackEntry): Overlay? = when (entry.destination.route) {
        HOME -> null
        NEW_CHAT -> Overlay.NewChat
        TASK_DETAIL -> entry.arguments?.getString(ARG_TASK_ID)?.let { decode(it) }?.let(Overlay::TaskDetail)
        COMPOSE -> entry.arguments?.getString(ARG_COMPOSE_TASK_ID)?.let { decode(it) }
            ?.let { if (it == NULL_ARG) null else it }?.let(Overlay::Compose)
        ADD_PROJECT -> Overlay.AddProject
        MODEL_PICKER -> Overlay.ModelPicker
        LOGIN -> Overlay.Login
        ACCOUNTS -> Overlay.Accounts
        ABOUT -> Overlay.About
        APP_SETTINGS -> Overlay.AppSettings
        DISPLAY_SETTINGS -> Overlay.DisplaySettings
        CONVERSATION_SETTINGS -> Overlay.ConversationSettings
        STORAGE -> Overlay.Storage
        ARTIFACTS -> Overlay.Artifacts
        SESSIONS -> Overlay.Sessions
        AGENTS -> Overlay.Agents
        CHECKIN -> Overlay.Checkin
        GROWTH_PLAN -> Overlay.GrowthPlan
        CLOUD_TOOLS -> Overlay.CloudTools
        WORKSPACE -> Overlay.Workspace
        CLOUD_MODULE -> null // 由 NavRenderHost 的当前 CloudModule 兜底
        else -> null
    }

    private const val NULL_ARG = "__null__"

    /** 导航参数解码：composable 目的地拿到真实参数渲染时用。 */
    fun decodeTaskId(encoded: String): String = decode(encoded)

    /** 导航参数解码：compose 页 taskId（空占位还原为 null）。 */
    fun decodeComposeTaskId(encoded: String): String? = decode(encoded).let { if (it == NULL_ARG) null else it }

    private fun encode(value: String): String =
        Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP)

    private fun decode(encoded: String): String =
        String(Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8)
}
