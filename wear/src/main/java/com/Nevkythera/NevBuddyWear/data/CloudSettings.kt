package com.Nevkythera.NevBuddyWear.data

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

/**
 * 云端登录态与本机偏好。手表独立运行，状态保存在本机（[Context.MODE_PRIVATE]）。
 *
 * 登录凭据（网关 `session` + Keycloak SSO 等一整套 cookie）由原生登录 [NativeLogin]
 * 收进 [cookies]，后续请求按路径手动下发 `Cookie` 头，不依赖 WebView / 系统 CookieManager。
 */
class CloudSettings(context: Context, val profileId: String = AccountStore.activeId(context)) {

    private val appContext = context.applicationContext

    /**
     * 账户级存储：登录凭据与账号数据，仍按账号隔离。账号管理页需要多账号共存，
     * cookie / 登录态 / 账号提示 / 置顶与停止会话等必须各自独立，切换账号互不干扰。
     */
    private val prefs = appContext
        .getSharedPreferences(if (profileId == "legacy") "nevbuddy" else "nevbuddy_account_$profileId", Context.MODE_PRIVATE)

    /**
     * 应用偏好：全局统一一份，所有账号共用。
     *
     * 应用设置页没有任何按账号区分的选项，主题、缩放、折叠、通知等偏好不该随账号变化，
     * 切换账号后应保持一致。首次使用时把旧版按账号存放的偏好一次性迁移进来，
     * 避免老用户升级后设置丢失；迁移只搬应用偏好键，账号凭据不受影响。
     */
    private val globalPrefs = appContext.getSharedPreferences(GLOBAL_PREFS_NAME, Context.MODE_PRIVATE)

    init {
        migrateGlobalPrefsIfNeeded()
    }

    /** 一次性迁移：active 账号的旧偏好优先，legacy 存储兜底；只搬迁应用偏好键。 */
    private fun migrateGlobalPrefsIfNeeded() {
        if (globalPrefs.getBoolean(KEY_PREFS_MIGRATED, false)) return
        val sources = if (profileId == "legacy") {
            listOf(prefs)
        } else {
            listOf(prefs, appContext.getSharedPreferences("nevbuddy", Context.MODE_PRIVATE))
        }
        val editor = globalPrefs.edit()
        val migrated = mutableSetOf<String>()
        for (src in sources) {
            PREF_BOOL_KEYS.forEach { key ->
                if (key !in migrated && src.contains(key)) {
                    editor.putBoolean(key, src.getBoolean(key, false)); migrated += key
                }
            }
            PREF_FLOAT_KEYS.forEach { key ->
                if (key !in migrated && src.contains(key)) {
                    editor.putFloat(key, src.getFloat(key, 0f)); migrated += key
                }
            }
            PREF_INT_KEYS.forEach { key ->
                if (key !in migrated && src.contains(key)) {
                    editor.putInt(key, src.getInt(key, 0)); migrated += key
                }
            }
            PREF_STRING_KEYS.forEach { key ->
                if (key !in migrated && src.contains(key)) {
                    src.getString(key, null)?.let { editor.putString(key, it) }
                    migrated += key
                }
            }
        }
        editor.putBoolean(KEY_PREFS_MIGRATED, true).apply()
    }

    /** 浏览器式 cookie 罐：登录与云端接口共用，登录后长期存续。 */
    val cookies = CookieStore(context, if (profileId == "legacy") "nevbuddy" else "nevbuddy_account_$profileId")

    /**
     * 云端会话消息的本地磁盘缓存（按账号隔离）。
     * 打开任务时先秒显这份缓存，再后台增量补云端新内容；写盘失败静默，缓存坏了不该影响对话。
     */
    internal val messageCache = MessageCache(File(context.applicationContext.filesDir, "cloud_cache_$profileId"))

    /** 云端消息缓存开关（默认开；关掉后不秒显也不落盘）。 */
    var cloudMessageCacheEnabled: Boolean
        get() = globalPrefs.getBoolean(KEY_CLOUD_CACHE_ENABLED, true)
        set(value) = globalPrefs.edit().putBoolean(KEY_CLOUD_CACHE_ENABLED, value).apply()

    /** WorkBuddy 云上模式站点；登录页与 console 接口同在此域下。 */
    var baseUrl: String
        get() = prefs.getString(KEY_BASE_URL, DEFAULT_BASE_URL).orEmpty()
        set(value) = prefs.edit().putString(KEY_BASE_URL, value.trim()).apply()

    /** 是否已完成登录。 */
    var loggedIn: Boolean
        get() = prefs.getBoolean(KEY_LOGGED_IN, false)
        set(value) = prefs.edit().putBoolean(KEY_LOGGED_IN, value).apply()

    /** 登录账号提示（手机号），仅用于界面展示。 */
    var accountHint: String
        get() = prefs.getString(KEY_ACCOUNT, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_ACCOUNT, value.trim()).apply()

    /** 登录时云端返回的昵称；界面资料卡展示用。 */
    var nickname: String
        get() = prefs.getString(KEY_NICKNAME, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_NICKNAME, value.trim()).apply()

    /** 已登录且本机确实还留着凭据，才算真正可用。 */
    val isLoggedIn: Boolean get() = loggedIn && cookies.hasAny()

    /** 置顶按站点和账号隔离，仅保存在手表上。 */
    var pinnedSessions: Set<String>
        get() = prefs.getStringSet("session_pins:${baseUrl}:${accountHint}", emptySet()).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("session_pins:${baseUrl}:${accountHint}", value).apply()

    /** Keep explicit stops across process restarts, scoped to the current account and site. */
    var stoppedSessions: Set<String>
        get() = prefs.getStringSet("session_stops:${baseUrl}:${accountHint}", emptySet()).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("session_stops:${baseUrl}:${accountHint}", value.toSet()).apply()

    var hasDraftChat: Boolean
        get() = prefs.getBoolean("empty_chat:${baseUrl}:${accountHint}", false)
        set(value) = prefs.edit().putBoolean("empty_chat:${baseUrl}:${accountHint}", value).apply()

    /** 当前选用的模型 ID（空表示用云端默认）。 */
    var selectedModel: String
        get() = globalPrefs.getString(KEY_MODEL, "").orEmpty()
        set(value) = globalPrefs.edit().putString(KEY_MODEL, value.trim()).apply()

    // ===== 模型级「思考强度 / 上下文窗口」偏好（按模型分别记忆，全局共享一份）=====
    // 可选项完全来自云端模型能力（supportedEfforts / supportedContextWindows），
    // 这里只存用户为某个模型选中的值；null / 不存在的键表示「跟随该模型默认」，
    // 此时不主动下发 set_config_option，交由云端默认生效。

    /** 读取某模型的思考强度选择；null 表示跟随默认。 */
    fun thoughtLevelFor(modelId: String): String? =
        readModelConfig(KEY_MODEL_THOUGHT_LEVELS).optString(modelId).takeIf { it.isNotBlank() }

    /** 记住某模型的思考强度；null 或空串表示清除该模型的选择（跟随默认）。 */
    fun setThoughtLevel(modelId: String, level: String?) {
        val obj = readModelConfig(KEY_MODEL_THOUGHT_LEVELS)
        if (level.isNullOrBlank()) obj.remove(modelId) else obj.put(modelId, level)
        writeModelConfig(KEY_MODEL_THOUGHT_LEVELS, obj)
    }

    /** 读取某模型的上下文窗口 token 数；null 表示跟随默认。 */
    fun contextWindowFor(modelId: String): Int? =
        readModelConfig(KEY_MODEL_CONTEXT_WINDOWS).opt(modelId)?.toString()?.toIntOrNull()

    /** 记住某模型的上下文窗口；null 表示清除（跟随默认）。 */
    fun setContextWindow(modelId: String, tokens: Int?) {
        val obj = readModelConfig(KEY_MODEL_CONTEXT_WINDOWS)
        if (tokens == null || tokens <= 0) obj.remove(modelId) else obj.put(modelId, tokens)
        writeModelConfig(KEY_MODEL_CONTEXT_WINDOWS, obj)
    }

    private fun readModelConfig(key: String): JSONObject =
        runCatching { JSONObject(globalPrefs.getString(key, "{}").orEmpty()) }.getOrDefault(JSONObject())

    private fun writeModelConfig(key: String, obj: JSONObject) =
        globalPrefs.edit().putString(key, obj.toString()).apply()

    /** 账号所属企业 ID；个人账号为 "personal"。用于模型列表接口。 */
    var enterpriseId: String
        get() = prefs.getString(KEY_ENTERPRISE, ENTERPRISE_PERSONAL).orEmpty().ifBlank { ENTERPRISE_PERSONAL }
        set(value) = prefs.edit().putString(KEY_ENTERPRISE, value.trim()).apply()

    /** 息屏时是否停止轮询（极致省流）。 */
    var extremeSaver: Boolean
        get() = globalPrefs.getBoolean(KEY_EXTREME_SAVER, false)
        set(value) = globalPrefs.edit().putBoolean(KEY_EXTREME_SAVER, value).apply()

    /** 主题色（blue / green / purple / amber）。 */
    var themeColor: String
        get() = globalPrefs.getString(KEY_THEME_COLOR, THEME_BLUE).orEmpty().ifBlank { THEME_BLUE }
        set(value) = globalPrefs.edit().putString(KEY_THEME_COLOR, value).apply()

    /**
     * 界面语言（zh / en）。
     *
     * 【暂时性·强制中文】当前阶段产品要求全部强制中文：读取恒返回 [LANG_ZH]，
     * 但保留原有存储/切换/英文文案的全部代码，未来恢复多语言时只需把 [FORCE_CHINESE]
     * 改为 false（或删除该判断）即可，无需重写任何代码。
     * 注意不能在 stringsOf() 里改：那里用 stringsOf(LANG_EN) 做「当前是否英文」的身份判断，
     * 强制返回中文会让该判断反转；故在数据源头统一强制。
     */
    var language: String
        get() = if (FORCE_CHINESE) LANG_ZH
                else globalPrefs.getString(KEY_LANGUAGE, LANG_ZH).orEmpty().ifBlank { LANG_ZH }
        set(value) = globalPrefs.edit().putString(KEY_LANGUAGE, value).apply()

    /**
     * 应用显示大小系数（0.5~1.5，默认 1.0）：等比缩放 Density.density，dp 与 sp 一起放大，
     * 图标/按钮/间距/文字都跟随。复刻 Neva 的实现，替换原「字体大小」三档设置。
     */
    var displayScale: Float
        get() = globalPrefs.getFloat(KEY_DISPLAY_SCALE, DEFAULT_DISPLAY_SCALE)
        set(value) = globalPrefs.edit().putFloat(KEY_DISPLAY_SCALE, value).apply()

    /** 是否禁用应用内右划返回（默认关，保留右划）。开启后只能由系统返回键控制。 */
    var disableSwipeBack: Boolean
        get() = globalPrefs.getBoolean(KEY_DISABLE_SWIPE_BACK, DEFAULT_DISABLE_SWIPE_BACK)
        set(value) = globalPrefs.edit().putBoolean(KEY_DISABLE_SWIPE_BACK, value).apply()

    /**
     * 屏幕形状偏好：0=跟随系统，1=圆屏，2=方屏，默认 0（跟随系统）。
     *
     * 复刻 Neva 的 SettingsStore.screenShape。设备真实形状由系统 Configuration 报告，
     * App 无法改；这里只保存用户选择，由 MainActivity 配合系统 isScreenRound 算出最终
     * 形状，并通过 LocalSquareShape 控制那几个对形状敏感的控件（顶部时间/滚动虫条/大按钮）。
     */
    var screenShape: Int
        get() = globalPrefs.getInt(KEY_SCREEN_SHAPE, SCREEN_SHAPE_FOLLOW)
        set(value) = globalPrefs.edit().putInt(KEY_SCREEN_SHAPE, value).apply()

    /** 朗读设置：任务完成后朗读结果。 */
    var ttsEnabled: Boolean
        get() = globalPrefs.getBoolean(KEY_TTS, false)
        set(value) = globalPrefs.edit().putBoolean(KEY_TTS, value).apply()

    /** 触感反馈。 */
    var hapticsEnabled: Boolean
        get() = globalPrefs.getBoolean(KEY_HAPTICS, true)
        set(value) = globalPrefs.edit().putBoolean(KEY_HAPTICS, value).apply()

    /**
     * 对话流日志抓取等级（全局统一）：0=关闭，1=仅警告和错误，2=全部输出。
     * 偏好读写与抓取器状态统一由 [FlowLogger] 管理，避免两处键值漂移。
     */
    var flowLogLevel: Int
        get() = FlowLogger.currentLevel()
        set(value) = FlowLogger.setLevel(value)

    // ===== 对话流折叠（全局生效，移植自 CloudBuddy 三套折叠逻辑）=====

    /** 折叠方式：whole 整轮折叠 / body 只折思考与工具。 */
    var foldMode: String
        get() = globalPrefs.getString(KEY_FOLD_MODE, com.Nevkythera.NevBuddyWear.data.FoldMode.DEFAULT)
            .orEmpty().ifBlank { com.Nevkythera.NevBuddyWear.data.FoldMode.DEFAULT }
        set(value) = globalPrefs.edit().putString(KEY_FOLD_MODE, value).apply()

    /** 折叠中间步骤：只保留提问与最终回答，之后新产生的步骤也默认折叠。 */
    var collapseSteps: Boolean
        get() = globalPrefs.getBoolean(KEY_COLLAPSE_STEPS, true)
        set(value) = globalPrefs.edit().putBoolean(KEY_COLLAPSE_STEPS, value).apply()

    /** 展开思考过程：思考分片默认展开还是折叠。 */
    var showThoughts: Boolean
        get() = globalPrefs.getBoolean(KEY_SHOW_THOUGHTS, false)
        set(value) = globalPrefs.edit().putBoolean(KEY_SHOW_THOUGHTS, value).apply()

    /**
     * 显示实时思考过程（仅整轮折叠生效，默认开）：把最新一轮正在产出的深度思考文本
     * 从折叠组领出，作为会话底部的实时思考卡片展示。
     */
    var liveThought: Boolean
        get() = globalPrefs.getBoolean(KEY_LIVE_THOUGHT, true)
        set(value) = globalPrefs.edit().putBoolean(KEY_LIVE_THOUGHT, value).apply()

    /** 滚动容器平铺：默认开启，仅方屏时生效——列表卡片不做缩放/淡出。 */
    var flatList: Boolean
        get() = globalPrefs.getBoolean(KEY_FLAT_LIST, true)
        set(value) = globalPrefs.edit().putBoolean(KEY_FLAT_LIST, value).apply()

    /**
     * 一次渲染多少轮对话：只渲染最近 N 轮，更早的往上翻再加载；0 表示全部。
     * 仅控制显示窗口，不影响缓存与回放（session/load 仍全量回放）。默认 10 轮。
     */
    var historyTurns: Int
        get() = globalPrefs.getInt(KEY_HISTORY_TURNS, 10)
        set(value) = globalPrefs.edit().putInt(KEY_HISTORY_TURNS, value.coerceIn(0, 1000)).apply()

    /** 官方登录页地址（auth-v2 链路，实测能收到短信的就是这一个）。 */
    fun loginPageUrl(): String {
        val root = baseUrl.trimEnd('/').ifBlank { DEFAULT_BASE_URL }
        return root + LOGIN_PATH + "?platform=" + LOGIN_PLATFORM +
            "&state=0&redirect_uri=" + URLEncoder.encode(root + LOGIN_REDIRECT_PATH, "UTF-8")
    }

    /** 原生登录成功后落盘：cookie 已由 [CookieStore] 逐条收集。 */
    fun saveSession(account: String = "", nickname: String = "") {
        prefs.edit()
            .putBoolean(KEY_LOGGED_IN, true)
            .putString(KEY_ACCOUNT, account.trim())
            .apply()
        if (nickname.isNotBlank()) this.nickname = nickname
    }

    fun signOut() {
        cookies.clear()
        prefs.edit()
            .putBoolean(KEY_LOGGED_IN, false)
            .putString(KEY_ACCOUNT, "")
            .putString(KEY_NICKNAME, "")
            .apply()
    }

    /**
     * 登录态已被网关判定失效：清掉登录标记，只丢掉失效的网关会话，
     **保留** Keycloak SSO cookie，SSO 仍有效时重新登录不必再收一次验证码。
     */
    fun markSessionExpired() {
        cookies.dropGatewaySession()
        prefs.edit().putBoolean(KEY_LOGGED_IN, false).apply()
    }

    /**
     * 请求网关 / Keycloak 统一使用的 User-Agent。
     * 网关签发的 `session` 会跟签发时的 User-Agent 绑定，登录与业务请求必须共用这一个值。
     */
    var userAgent: String
        get() = prefs.getString(KEY_USER_AGENT, "").orEmpty().ifBlank { DEFAULT_USER_AGENT }
        private set(value) = prefs.edit().putString(KEY_USER_AGENT, value.trim()).apply()

    companion object {
        /** 应用偏好全局存储文件名：所有账号共用同一份，不随账号隔离。 */
        private const val GLOBAL_PREFS_NAME = "nevbuddy_prefs"

        /** 迁移完成标记，避免每次构造重复搬迁。 */
        private const val KEY_PREFS_MIGRATED = "global_prefs_migrated"

        /** 需要从旧账号存储迁移到全局的应用偏好键（按类型分组）。 */
        private val PREF_BOOL_KEYS = listOf(
            KEY_CLOUD_CACHE_ENABLED, KEY_EXTREME_SAVER, KEY_DISABLE_SWIPE_BACK,
            KEY_TTS, KEY_HAPTICS, KEY_COLLAPSE_STEPS, KEY_SHOW_THOUGHTS,
            KEY_LIVE_THOUGHT, KEY_FLAT_LIST
        )
        private val PREF_FLOAT_KEYS = listOf(KEY_DISPLAY_SCALE)
        private val PREF_INT_KEYS = listOf(KEY_SCREEN_SHAPE, KEY_HISTORY_TURNS)
        private val PREF_STRING_KEYS = listOf(
            KEY_MODEL, KEY_THEME_COLOR, KEY_LANGUAGE, KEY_FOLD_MODE
        )

        /** console 接口与登录页所在域。 */
        const val DEFAULT_BASE_URL = "https://www.workbuddy.cn"

        /** 官方登录页路径。 */
        const val LOGIN_PATH = "/login/"

        /** 官方登录页的 `platform` 查询参数（能收到短信的官方地址用的就是 `agents`）。 */
        const val LOGIN_PLATFORM = "agents"

        /** 登录完成后回跳的地址。 */
        const val LOGIN_REDIRECT_PATH = "/app"

        /** 没有网页登录 UA 时使用的兜底 UA。 */
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7 Build/TQ3A.230805.001) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        /** 个人账号的企业 ID（模型列表接口的兜底取值，与 web 端一致）。 */
        const val ENTERPRISE_PERSONAL = "personal"

        const val THEME_BLUE = "blue"
        const val THEME_GREEN = "green"
        const val THEME_PURPLE = "purple"
        const val THEME_AMBER = "amber"

        const val LANG_ZH = "zh"
        const val LANG_EN = "en"

        /**
         * 【暂时性】强制中文开关：true=忽略用户语言选择、界面恒为中文。
         * 未来恢复多语言时改为 false 即可，语言切换与英文文案代码均已保留。
         */
        const val FORCE_CHINESE = true

        /** 显示大小范围与步进，与 Neva 一致：0.5~1.5，步进 0.1。 */
        const val DISPLAY_SCALE_MIN = 0.5f
        const val DISPLAY_SCALE_MAX = 1.5f
        const val DISPLAY_SCALE_STEPS = 9

        /** 屏幕形状偏好取值，与 Neva SettingsStore.screenShape 对应。 */
        const val SCREEN_SHAPE_FOLLOW = 0
        const val SCREEN_SHAPE_ROUND = 1
        const val SCREEN_SHAPE_SQUARE = 2

        private const val KEY_BASE_URL = "base_url"
        private const val KEY_LOGGED_IN = "logged_in"
        private const val KEY_ACCOUNT = "account_hint"
        private const val KEY_NICKNAME = "nickname"
        private const val KEY_USER_AGENT = "user_agent"
        private const val KEY_MODEL = "selected_model"
        private const val KEY_MODEL_THOUGHT_LEVELS = "model_thought_levels"
        private const val KEY_MODEL_CONTEXT_WINDOWS = "model_context_windows"
        private const val KEY_ENTERPRISE = "enterprise_id"
        private const val KEY_EXTREME_SAVER = "extreme_saver"
        private const val KEY_THEME_COLOR = "theme_color"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_DISPLAY_SCALE = "display_scale"
        private const val KEY_DISABLE_SWIPE_BACK = "disable_swipe_back"
        private const val KEY_SCREEN_SHAPE = "screen_shape"
        private const val KEY_TTS = "tts_enabled"
        private const val KEY_HAPTICS = "haptics_enabled"
        private const val KEY_FOLD_MODE = "fold_mode"
        private const val KEY_COLLAPSE_STEPS = "collapse_steps"
        private const val KEY_SHOW_THOUGHTS = "show_thoughts"
        private const val KEY_LIVE_THOUGHT = "live_thought"
        private const val KEY_FLAT_LIST = "flat_list"
        private const val KEY_HISTORY_TURNS = "history_turns"
        private const val KEY_CLOUD_CACHE_ENABLED = "cloud_cache_enabled"
        private const val DEFAULT_DISPLAY_SCALE = 1f
        private const val DEFAULT_DISABLE_SWIPE_BACK = false
    }
}
