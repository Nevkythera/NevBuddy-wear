package com.Nevkythera.NevBuddyWear.presentation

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

    // 项目详情中枢页 + 四个子页，共用同一参数 {arg}（编码 id|name）。
    const val PROJECT_DETAIL = "project_detail/{arg}"
    const val PROJECT_ACTIVITY = "project_activity/{arg}"
    const val PROJECT_TASKS = "project_tasks/{arg}"
    const val PROJECT_AUTOMATIONS = "project_automations/{arg}"
    const val PROJECT_PLAN = "project_plan/{arg}"
    const val PROJECT_DRIVE = "project_drive/{arg}"
    // 重命名页，参数编码 id\n旧名称，复用 projectArgs。
    const val RENAME_SESSION = "rename_session/{arg}"
    const val RENAME_PROJECT = "rename_project/{arg}"
    const val ARG_PROJECT = "arg"

    // 思考过程独立详情页，参数编码 taskId\nlive\nturn。
    const val THOUGHT_DETAIL = "thought_detail/{arg}"
    const val ARG_THOUGHT = "arg"

    // 全过程独立详情页，参数编码 turn\nordinal\ntaskId（taskId 放最后保留分隔符）。
    const val STEPS_DETAIL = "steps_detail/{arg}"
    const val ARG_STEPS = "arg"

    /** 带参页的 navArgument 声明（建图用）。 */
    val taskDetailArgs = listOf(navArgument(ARG_TASK_ID) { type = NavType.StringType })
    val composeArgs = listOf(navArgument(ARG_COMPOSE_TASK_ID) { type = NavType.StringType })
    val projectArgs = listOf(navArgument(ARG_PROJECT) { type = NavType.StringType })
    val thoughtArgs = listOf(navArgument(ARG_THOUGHT) { type = NavType.StringType })
    val stepsArgs = listOf(navArgument(ARG_STEPS) { type = NavType.StringType })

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
        is Overlay.ProjectDetail -> "project_detail/${encodeProject(overlay.projectId, overlay.projectName)}"
        is Overlay.ProjectActivity -> "project_activity/${encodeProject(overlay.projectId, overlay.projectName)}"
        is Overlay.ProjectTasks -> "project_tasks/${encodeProject(overlay.projectId, overlay.projectName)}"
        is Overlay.ProjectAutomations -> "project_automations/${encodeProject(overlay.projectId, overlay.projectName)}"
        is Overlay.ProjectPlan -> "project_plan/${encodeProject(overlay.projectId, overlay.projectName)}"
        is Overlay.ProjectDrive -> "project_drive/${encodeProject(overlay.projectId, overlay.projectName)}"
        is Overlay.RenameSession -> "rename_session/${encodeProject(overlay.id, overlay.oldTitle)}"
        is Overlay.RenameProject -> "rename_project/${encodeProject(overlay.projectId, overlay.oldName)}"
        is Overlay.ThoughtDetail -> "thought_detail/${encodeThought(overlay.taskId, overlay.live, overlay.turn)}"
        is Overlay.StepsDetail -> "steps_detail/${encodeSteps(overlay.taskId, overlay.turn, overlay.ordinal)}"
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
        PROJECT_DETAIL -> entry.arguments?.getString(ARG_PROJECT)?.let { decodeProject(it) }
            ?.let { (id, name) -> Overlay.ProjectDetail(id, name) }
        PROJECT_ACTIVITY -> entry.arguments?.getString(ARG_PROJECT)?.let { decodeProject(it) }
            ?.let { (id, name) -> Overlay.ProjectActivity(id, name) }
        PROJECT_TASKS -> entry.arguments?.getString(ARG_PROJECT)?.let { decodeProject(it) }
            ?.let { (id, name) -> Overlay.ProjectTasks(id, name) }
        PROJECT_AUTOMATIONS -> entry.arguments?.getString(ARG_PROJECT)?.let { decodeProject(it) }
            ?.let { (id, name) -> Overlay.ProjectAutomations(id, name) }
        PROJECT_PLAN -> entry.arguments?.getString(ARG_PROJECT)?.let { decodeProject(it) }
            ?.let { (id, name) -> Overlay.ProjectPlan(id, name) }
        PROJECT_DRIVE -> entry.arguments?.getString(ARG_PROJECT)?.let { decodeProject(it) }
            ?.let { (id, name) -> Overlay.ProjectDrive(id, name) }
        RENAME_SESSION -> entry.arguments?.getString(ARG_PROJECT)?.let { decodeProject(it) }
            ?.let { (id, name) -> Overlay.RenameSession(id, name) }
        RENAME_PROJECT -> entry.arguments?.getString(ARG_PROJECT)?.let { decodeProject(it) }
            ?.let { (id, name) -> Overlay.RenameProject(id, name) }
        THOUGHT_DETAIL -> entry.arguments?.getString(ARG_THOUGHT)?.let { decodeThought(it) }
            ?.let { (taskId, live, turn) -> Overlay.ThoughtDetail(taskId, live, turn) }
        STEPS_DETAIL -> entry.arguments?.getString(ARG_STEPS)?.let { decodeSteps(it) }
            ?.let { (taskId, turn, ordinal) -> Overlay.StepsDetail(taskId, turn, ordinal) }
        CLOUD_MODULE -> null // 由 NavRenderHost 的当前 CloudModule 兜底
        else -> null
    }

    private const val NULL_ARG = "__null__"

    /** 导航参数解码：composable 目的地拿到真实参数渲染时用。 */
    fun decodeTaskId(encoded: String): String = decode(encoded)

    /** 导航参数解码：compose 页 taskId（空占位还原为 null）。 */
    fun decodeComposeTaskId(encoded: String): String? = decode(encoded).let { if (it == NULL_ARG) null else it }

    /** 项目页参数解码：返回 (projectId, projectName)。 */
    fun decodeProjectArg(encoded: String): Pair<String, String> = decodeProject(encoded)

    /** 思考详情页参数解码：返回 (taskId, live, turn)。 */
    fun decodeThoughtArg(encoded: String): Triple<String, Boolean, Int> = decodeThought(encoded)

    /** 全过程页参数解码：返回 (taskId, turn, ordinal)。 */
    fun decodeStepsArg(encoded: String): Triple<String, Int, Int> = decodeSteps(encoded)

    // taskId 放最后一段，避免其内含分隔符时被截断（split limit=3 保留尾部）。
    private fun encodeThought(taskId: String, live: Boolean, turn: Int): String =
        encode("$live\n$turn\n$taskId")

    private fun decodeThought(encoded: String): Triple<String, Boolean, Int> {
        val raw = decode(encoded)
        val parts = raw.split('\n', limit = 3)
        val live = parts.getOrNull(0)?.toBooleanStrictOrNull() ?: false
        val turn = parts.getOrNull(1)?.toIntOrNull() ?: -1
        val taskId = parts.getOrNull(2).orEmpty()
        return Triple(taskId, live, turn)
    }

    // 全过程页：taskId 放最后（split limit=3 保留尾部，避免中文/特殊字符 taskId 被截断）。
    private fun encodeSteps(taskId: String, turn: Int, ordinal: Int): String =
        encode("$turn\n$ordinal\n$taskId")

    private fun decodeSteps(encoded: String): Triple<String, Int, Int> {
        val raw = decode(encoded)
        val parts = raw.split('\n', limit = 3)
        val turn = parts.getOrNull(0)?.toIntOrNull() ?: 0
        val ordinal = parts.getOrNull(1)?.toIntOrNull() ?: 0
        val taskId = parts.getOrNull(2).orEmpty()
        return Triple(taskId, turn, ordinal)
    }

    private fun encodeProject(id: String, name: String): String = encode("$id\n$name")

    private fun decodeProject(encoded: String): Pair<String, String> {
        val raw = decode(encoded)
        val idx = raw.indexOf('\n')
        return if (idx < 0) raw to "" else raw.substring(0, idx) to raw.substring(idx + 1)
    }

    // 用 JDK Base64（URL_SAFE + NO_WRAP + 保留 padding），与 android.util.Base64 的
    // URL_SAFE or NO_WRAP 行为一致，且能在纯 JVM 单测中运行（android.util.Base64 在单测里是 stub）。
    private fun encode(value: String): String =
        java.util.Base64.getUrlEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))

    private fun decode(encoded: String): String =
        String(java.util.Base64.getUrlDecoder().decode(encoded), Charsets.UTF_8)
}
