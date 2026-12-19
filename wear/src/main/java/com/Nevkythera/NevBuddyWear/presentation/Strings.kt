package com.Nevkythera.NevBuddyWear.presentation

import androidx.compose.runtime.staticCompositionLocalOf

/** 界面文案（中文 / English）。 */
interface LocalizedStrings {
    val copyTextLabel: String
    val copiedText: String
    /** 助手输出卡片右下角的本轮积分消耗前缀，后接精确到两位小数的点数与星空图标。 */
    val creditsUsed: String
    val operationDetail: String
    val previewHtml: String
    val appName: String
    // 三页
    val tabTasks: String
    val tabProjects: String
    val tabSettings: String
    // 任务页
    val inputHint: String
    val newChat: String
    val connectFirst: String
    val startChat: String
    val emptyChatHint: String
    val jumpToLatest: String
    val taskCompleteNotifications: String
    val taskCompleted: String
    val historyUnavailable: String
    val syncHistory: String
    val syncedNoNew: String
    /** 第二页「同步会话」二次确认弹窗标题：重新连接云端会话并完整回放。 */
    val confirmReconnectSession: String
    /** 重新连接确认弹窗的副标题/说明。 */
    val confirmReconnectHint: String
    val emptyTasks: String
    val notLoggedInHint: String
    val loginNow: String
    val statusThinking: String
    val statusExecuting: String
    val statusWaitingInput: String
    val statusDone: String
    val statusFailed: String
    val statusStopped: String
    val send: String
    val stop: String
    val retry: String
    val modelPickerTitle: String
    val modelCloudDefault: String
    val modelThinkingSection: String
    val modelContextSection: String
    val modelThinkingOff: String
    val modelFollowDefault: String
    val modelContextTokens: String
    val modelPickerDone: String
    val artifacts: String
    val artifactsTitle: String
    val artifactsEmpty: String
    val artifactTapToView: String
    val artifactTapToRetry: String
    val artifactSaved: String
    val askPrompt: String
    val askPermission: String
    val askConfirm: String
    val askOther: String
    val askAnswerHint: String
    val askAllowOnce: String
    val askAllowAlways: String
    val askRejectOnce: String
    val askRejectAlways: String
    val thoughtLabel: String
    val expandThought: String
    val collapseThought: String
    val openThoughtDetail: String
    // 云端产物 / 工作区
    val cloudArtifacts: String
    val browseWorkspace: String
    val workspaceTitle: String
    val workspaceEmpty: String
    val workspaceLoadFailed: String
    val workspaceParent: String
    val workspaceUpLevel: String
    // 输入页（发消息）
    val composeTitle: String
    val messageLabel: String
    val messageHint: String
    val chooseFile: String
    val voiceInput: String
    val imageLabel: String
    val paste: String
    val newline: String
    val listenFailed: String
    val micUnavailable: String
    // 云端项目（BETA）
    val addProjectTitle: String
    val addProjectButton: String
    val projectName: String
    /** 项目指令（项目内任务继承的全局规则）。 */
    val projectInstruction: String
    val projectInstructionHint: String
    val createProject: String
    val deleteProject: String
    val confirmDeleteProject: String
    val emptyProjectsCloud: String
    val projectsLoginHint: String
    val projectsLoadingHint: String
    val refreshProjects: String
    val projectMembersLabel: String
    val projectCloudTag: String
    val projectSendHint: String
    // 项目详情与子页（BETA）
    val projectDetailTitle: String
    val projectEntryActivity: String
    val projectEntryTasks: String
    val projectEntryAutomations: String
    val projectEntryPlan: String
    val projectEntryDrive: String
    val projectActivityHint: String
    val projectTasksHint: String
    val projectAutomationsHint: String
    val projectPlanHint: String
    val projectDriveHint: String
    val projectDriveConnected: String
    val projectDriveNotConnected: String
    val projectDriveEmpty: String
    val projectDriveUp: String
    val projectDriveEmptyDir: String
    val projectEmptyActivity: String
    val projectEmptyTasks: String
    val projectEmptyAutomations: String
    val projectEmptyPlan: String
    val projectLoadingContent: String
    val projectAutomationEnabled: String
    val projectAutomationPaused: String
    // 重命名
    val renameSessionTitle: String
    val renameProjectTitle: String
    val renameNameLabel: String
    val renameConfirm: String
    val renameSessionHint: String
    val renameProjectHint: String
    // 设置页
    val profileTitle: String
    val loginTitle: String
    val loginSubtitle: String
    val phonePlaceholder: String
    val codePlaceholder: String
    val getCode: String
    val submitLogin: String
    val logout: String
    val planTitle: String
    val planUnknown: String
    val pointsTitle: String
    val pointsLeft: String
    val todayRequests: String
    val signInToView: String
    val appSettings: String
    val displayZoom: String
    val displaySize: String
    val disableSwipeBack: String
    // 对话流折叠（三套折叠逻辑的设置入口）
    val conversationFlow: String
    val foldMode: String
    val foldWhole: String
    val foldBody: String
    val collapseSteps: String
    val showThoughts: String
    val liveThought: String
    val liveThoughtTitle: String
    val backToBottom: String
    val flatList: String
    val historyTurns: String
    val historyTurnsAll: String
    val showEarlier: String
    /** 折叠组内「展开更早的 N 个步骤」入口文本，%1$d 填数量。 */
    val expandMoreSteps: String
    /** 全过程独立页标题。 */
    val stepsDetailTitle: String
    /** 全过程页空态。 */
    val stepsDetailEmpty: String
    val theme: String
    val language: String
    val fontSize: String
    val ttsSetting: String
    val hapticsSetting: String
    val storageSetting: String
    // 会话管理 / Agent / 签到
    val sessionsTitle: String
    val sessionsEmpty: String
    val sessionsHint: String
    val archiveSession: String
    val deleteSession: String
    val confirmDeleteSession: String
    val agentsTitle: String
    val agentsEmpty: String
    val agentEnabled: String
    val agentDisabled: String
    val checkinTitle: String
    val checkinTodayDone: String
    val checkinTodayTodo: String
    val checkinStreak: String
    val checkinDaily: String
    val checkinClaim: String
    val checkinInactive: String
    val days: String
    val themeBlue: String
    val themeGreen: String
    val themePurple: String
    val themeAmber: String
    val langZh: String
    val langEn: String
    val fontSmall: String
    val fontStandard: String
    val fontLarge: String
    val memoryBank: String
    val growthPlan: String
    val cloudTools: String
    val growthLevel: String
    val growthEnergy: String
    val growthProgress: String
    val growthNoTasks: String
    val growthLoadFailed: String
    val growthOpenWebsite: String
    val growthBrowserUnavailable: String
    val growthLocked: String
    val growthUnstarted: String
    val growthInProgress: String
    val growthCompleted: String
    val growthClaimed: String
    val notSupported: String
    val checkUpdate: String
    val checkPrerelease: String
    // 关于
    val aboutApp: String
    val appIntroTitle: String
    val appIntro: String
    val appLicense: String
    val sourceRepository: String
    val developerList: String
    val developerRole: String
    val developerNote: String
    // 存储
    val storageTitle: String
    val storageCache: String
    val storageData: String
    val clearCache: String
    val cacheCleared: String
    // 通用
    val back: String
    val cancel: String
    val loading: String
    val networkOffline: String
}

private object ZhStrings : LocalizedStrings {
    override val copyTextLabel = "复制文字"
    override val copiedText = "已复制"
    override val creditsUsed = "已消耗"
    override val operationDetail = "操作详情"
    override val previewHtml = "网页预览"
    override val appName = "NevBuddy"
    override val tabTasks = "会话"
    override val tabProjects = "项目"
    override val tabSettings = "我的"
    override val inputHint = "询问任何事…"
    override val emptyTasks = "还没有会话"
    override val newChat = "新对话"
    override val connectFirst = "先连接模型服务"
    override val startChat = "发送第一条消息"
    override val emptyChatHint = "点击上方新对话，开始第一段对话。"
    override val jumpToLatest = "回到最新消息"
    override val taskCompleteNotifications = "任务完成通知"
    override val taskCompleted = "任务已完成"
    override val historyUnavailable = "会话暂未同步，正在重连"
    override val syncHistory = "同步对话"
    override val syncedNoNew = "已检查，没有新消息"
    override val confirmReconnectSession = "重新连接云端会话？"
    override val confirmReconnectHint = "将断开并重连，完整回放历史消息"
    override val notLoggedInHint = "登录后即可下发云端任务"
    override val loginNow = "立即登录"
    override val statusThinking = "思考中"
    override val statusExecuting = "执行中"
    override val statusWaitingInput = "等待补充"
    override val statusDone = "已完成"
    override val statusFailed = "失败"
    override val statusStopped = "已中断"
    override val send = "发送"
    override val stop = "停止"
    override val retry = "重试"
    override val modelPickerTitle = "选择模型"
    override val modelCloudDefault = "云端默认"
    override val modelThinkingSection = "思考强度"
    override val modelContextSection = "上下文窗口"
    override val modelThinkingOff = "关闭思考"
    override val modelFollowDefault = "默认"
    override val modelContextTokens = "%s tokens"
    override val modelPickerDone = "完成"
    override val artifacts = "产物文件"
    override val artifactsTitle = "产物中心"
    override val artifactsEmpty = "还没有产物\n完成的任务会在这里出现"
    override val artifactTapToView = "点击查看或下载"
    override val artifactTapToRetry = "点按重试"
    override val artifactSaved = "已保存到手表 Download"
    override val askPrompt = "云端需要你补充信息"
    override val askPermission = "云端请求你的许可"
    override val askConfirm = "确认"
    override val askOther = "其他"
    override val askAnswerHint = "输入答案"
    override val askAllowOnce = "允许一次"
    override val askAllowAlways = "总是允许"
    override val askRejectOnce = "拒绝一次"
    override val askRejectAlways = "总是拒绝"
    override val thoughtLabel = "思考过程"
    override val expandThought = "展开思考过程"
    override val collapseThought = "收起思考过程"
    override val openThoughtDetail = "查看思考过程详情"
    override val cloudArtifacts = "云端产物"
    override val browseWorkspace = "浏览工作区"
    override val workspaceTitle = "工作区目录"
    override val workspaceEmpty = "空目录"
    override val workspaceLoadFailed = "目录读取失败"
    override val workspaceParent = "上一级"
    override val workspaceUpLevel = "已到顶层"
    override val composeTitle = "发消息"
    override val messageLabel = "消息"
    override val messageHint = "输入消息"
    override val chooseFile = "选择文件"
    override val voiceInput = "语音输入"
    override val imageLabel = "图片"
    override val paste = "粘贴"
    override val newline = "换行"
    override val listenFailed = "没听清，请重试"
    override val micUnavailable = "语音输入不可用"
    override val addProjectTitle = "新建云端项目"
    override val addProjectButton = "新建项目"
    override val projectName = "项目名称"
    override val projectInstruction = "项目指令"
    override val projectInstructionHint = "项目内任务继承的规则（可留空）"
    override val createProject = "创建项目"
    override val deleteProject = "删除"
    override val confirmDeleteProject = "删除该项目？"
    override val emptyProjectsCloud = "还没有云端项目\n点上方「新建项目」创建"
    override val projectsLoginHint = "请先登录 WorkBuddy"
    override val projectsLoadingHint = "正在加载项目…"
    override val refreshProjects = "刷新项目"
    override val projectMembersLabel = "成员 "
    override val projectCloudTag = "云端项目"
    override val projectSendHint = "在此项目下发起任务"
    override val projectDetailTitle = "项目详情"
    override val projectEntryActivity = "成员动态"
    override val projectEntryTasks = "任务列表"
    override val projectEntryAutomations = "自动化任务"
    override val projectEntryPlan = "计划"
    override val projectEntryDrive = "网盘"
    override val projectActivityHint = "最近发生的事"
    override val projectTasksHint = "项目下的任务"
    override val projectAutomationsHint = "定时与自动执行"
    override val projectPlanHint = "待办与里程碑"
    override val projectDriveHint = "项目文件资料"
    override val projectDriveConnected = "网盘已连接"
    override val projectDriveNotConnected = "网盘未连接"
    override val projectDriveEmpty = "网盘暂不可用\n请确认已连接网盘"
    override val projectDriveUp = "← 返回上级"
    override val projectDriveEmptyDir = "此文件夹为空"
    override val projectEmptyActivity = "暂无动态"
    override val projectEmptyTasks = "暂无任务\n可在项目详情里发起"
    override val projectEmptyAutomations = "暂无自动化任务"
    override val projectEmptyPlan = "暂无待办计划"
    override val projectLoadingContent = "正在加载…"
    override val projectAutomationEnabled = "运行中"
    override val projectAutomationPaused = "已暂停"
    override val renameSessionTitle = "重命名会话"
    override val renameProjectTitle = "重命名项目"
    override val renameNameLabel = "新名称"
    override val renameConfirm = "确认重命名"
    override val renameSessionHint = "修改会话标题"
    override val renameProjectHint = "修改项目名称"
    override val profileTitle = "个人资料"
    override val loginTitle = "登录 WorkBuddy"
    override val loginSubtitle = "手机号 + 短信验证码"
    override val phonePlaceholder = "手机号"
    override val codePlaceholder = "验证码"
    override val getCode = "获取验证码"
    override val submitLogin = "登录"
    override val logout = "退出登录"
    override val planTitle = "版本"
    override val planUnknown = "体验版"
    override val pointsTitle = "积分"
    override val pointsLeft = "剩余"
    override val todayRequests = "今日请求"
    override val signInToView = "登录后查看"
    override val appSettings = "应用设置"
    override val displayZoom = "显示与缩放"
    override val displaySize = "显示大小"
    override val disableSwipeBack = "禁用手势返回"
    override val conversationFlow = "对话流"
    override val foldMode = "折叠方式"
    override val foldWhole = "整轮折叠"
    override val foldBody = "只折思考与工具"
    override val collapseSteps = "折叠中间步骤"
    override val showThoughts = "展开思考过程"
    override val liveThought = "显示实时思考过程"
    override val liveThoughtTitle = "正在思考…"
    override val backToBottom = "回到底部"
    override val flatList = "滚动容器平铺"
    override val historyTurns = "一次渲染多少轮"
    override val historyTurnsAll = "全部"
    override val showEarlier = "显示更早的消息"
    override val expandMoreSteps = "展开更早的 %1\$d 个步骤"
    override val stepsDetailTitle = "全过程"
    override val stepsDetailEmpty = "暂无步骤记录"
    override val theme = "主题"
    override val language = "语言"
    override val fontSize = "字体大小"
    override val ttsSetting = "朗读设置"
    override val hapticsSetting = "触感反馈"
    override val storageSetting = "存储空间"
    override val sessionsTitle = "会话管理"
    override val sessionsEmpty = "还没有云端会话"
    override val sessionsHint = "点选会话后可归档或删除"
    override val archiveSession = "归档会话"
    override val deleteSession = "删除会话"
    override val confirmDeleteSession = "删除后不可恢复，确定删除？"
    override val agentsTitle = "云端 Agent"
    override val agentsEmpty = "没有可用的云端 Agent"
    override val agentEnabled = "已启用"
    override val agentDisabled = "已停用"
    override val checkinTitle = "每日签到"
    override val checkinTodayDone = "今日已签到"
    override val checkinTodayTodo = "今日未签到"
    override val checkinStreak = "连续签到"
    override val checkinDaily = "每日积分"
    override val checkinClaim = "立即签到"
    override val checkinInactive = "当前没有签到活动"
    override val days = "天"
    override val themeBlue = "标准蓝"
    override val themeGreen = "青绿"
    override val themePurple = "紫"
    override val themeAmber = "琥珀"
    override val langZh = "中文"
    override val langEn = "English"
    override val fontSmall = "小"
    override val fontStandard = "标准"
    override val fontLarge = "大"
    override val memoryBank = "记忆库"
    override val growthPlan = "成长计划"
    override val cloudTools = "云端工具"
    override val growthLevel = "等级"
    override val growthEnergy = "能量"
    override val growthProgress = "已完成"
    override val growthNoTasks = "暂无成长任务"
    override val growthLoadFailed = "成长计划加载失败"
    override val growthOpenWebsite = "官网成长中心"
    override val growthBrowserUnavailable = "请在手机浏览器打开 WorkBuddy 成长中心"
    override val growthLocked = "未解锁"
    override val growthUnstarted = "未领取任务"
    override val growthInProgress = "进行中"
    override val growthCompleted = "已完成"
    override val growthClaimed = "奖励已领取"
    override val notSupported = "当前功能暂未支持"
    override val checkUpdate = "检测更新"
    override val checkPrerelease = "检测预览版"
    override val aboutApp = "关于 NevBuddy"
    override val appIntroTitle = "应用介绍"
    override val appIntro =
        "NevBuddy 是一个可独立运行在 Wear OS 手表上的 WorkBuddy 客户端。登录后，你可以在手表上发起云端任务、切换模型、查看进度并继续对话。\n\n" +
            "你也可以浏览工作区、预览或下载任务生成的文件，把常用指令保存为项目，下次一键运行。"
    override val appLicense = "本项目采用 GPL-3.0 开源许可证。"
    override val sourceRepository = "项目地址"
    override val developerList = "原项目作者"
    override val developerRole = "原项目作者（Wearbuddy）"
    override val developerNote = "Oride 是上游 Wearbuddy 项目的作者，并非本软件的作者。NevBuddy 由 Nevkythera 开发维护。"
    override val storageTitle = "存储空间"
    override val storageCache = "缓存"
    override val storageData = "数据"
    override val clearCache = "清除缓存"
    override val cacheCleared = "缓存已清除"
    override val back = "返回"
    override val cancel = "取消"
    override val loading = "加载中…"
    override val networkOffline = "未连接云端"
}

private object EnStrings : LocalizedStrings {
    override val copyTextLabel = "Copy text"
    override val copiedText = "Copied"
    override val creditsUsed = "Used "
    override val operationDetail = "Operation detail"
    override val previewHtml = "Preview HTML"
    override val appName = "NevBuddy"
    override val tabTasks = "Chats"
    override val tabProjects = "Projects"
    override val tabSettings = "Me"
    override val inputHint = "Ask anything…"
    override val emptyTasks = "No chats yet"
    override val newChat = "New chat"
    override val connectFirst = "Connect your account first"
    override val startChat = "Send your first message"
    override val emptyChatHint = "Tap New chat above to start your first conversation."
    override val jumpToLatest = "Jump to latest message"
    override val taskCompleteNotifications = "Task completion notifications"
    override val taskCompleted = "Task completed"
    override val historyUnavailable = "Chat not synced. Reconnecting…"
    override val syncHistory = "Sync conversation"
    override val syncedNoNew = "Checked, no new messages"
    override val confirmReconnectSession = "Reconnect cloud session?"
    override val confirmReconnectHint = "Disconnect and reconnect, replaying full history"
    override val notLoggedInHint = "Sign in to dispatch cloud tasks"
    override val loginNow = "Sign in"
    override val statusThinking = "Thinking"
    override val statusExecuting = "Running"
    override val statusWaitingInput = "Waiting"
    override val statusDone = "Done"
    override val statusFailed = "Failed"
    override val statusStopped = "Stopped"
    override val send = "Send"
    override val stop = "Stop"
    override val retry = "Retry"
    override val modelPickerTitle = "Choose model"
    override val modelCloudDefault = "Cloud default"
    override val modelThinkingSection = "Thinking"
    override val modelContextSection = "Context window"
    override val modelThinkingOff = "Thinking off"
    override val modelFollowDefault = "Default"
    override val modelContextTokens = "%s tokens"
    override val modelPickerDone = "Done"
    override val artifacts = "Artifacts"
    override val artifactsTitle = "Artifact center"
    override val artifactsEmpty = "No artifacts yet\nFiles from finished tasks appear here"
    override val artifactTapToView = "Tap to view or download"
    override val artifactTapToRetry = "Tap to retry"
    override val artifactSaved = "Saved in watch Download"
    override val askPrompt = "Cloud needs more info"
    override val askPermission = "Cloud needs your permission"
    override val askConfirm = "Confirm"
    override val askOther = "Other"
    override val askAnswerHint = "Enter an answer"
    override val askAllowOnce = "Allow once"
    override val askAllowAlways = "Always allow"
    override val askRejectOnce = "Reject once"
    override val askRejectAlways = "Always reject"
    override val thoughtLabel = "Thoughts"
    override val expandThought = "Expand thoughts"
    override val collapseThought = "Collapse thoughts"
    override val openThoughtDetail = "View thought details"
    override val cloudArtifacts = "Cloud files"
    override val browseWorkspace = "Browse workspace"
    override val workspaceTitle = "Workspace"
    override val workspaceEmpty = "Empty folder"
    override val workspaceLoadFailed = "Couldn't read folder"
    override val workspaceParent = "Parent folder"
    override val workspaceUpLevel = "Top level"
    override val composeTitle = "Send message"
    override val messageLabel = "Message"
    override val messageHint = "Enter message"
    override val chooseFile = "Choose file"
    override val voiceInput = "Voice input"
    override val imageLabel = "Image"
    override val paste = "Paste"
    override val newline = "New line"
    override val listenFailed = "Didn't catch that, try again"
    override val micUnavailable = "Voice input unavailable"
    override val addProjectTitle = "New cloud project"
    override val addProjectButton = "New project"
    override val projectName = "Project name"
    override val projectInstruction = "Instruction"
    override val projectInstructionHint = "Rules inherited by tasks (optional)"
    override val createProject = "Create"
    override val deleteProject = "Delete"
    override val confirmDeleteProject = "Delete this project?"
    override val emptyProjectsCloud = "No cloud projects yet\nTap New above to create"
    override val projectsLoginHint = "Please sign in to WorkBuddy first"
    override val projectsLoadingHint = "Loading projects…"
    override val refreshProjects = "Refresh projects"
    override val projectMembersLabel = "Members "
    override val projectCloudTag = "Cloud project"
    override val projectSendHint = "Start a task in this project"
    override val projectDetailTitle = "Project"
    override val projectEntryActivity = "Activity"
    override val projectEntryTasks = "Tasks"
    override val projectEntryAutomations = "Automations"
    override val projectEntryPlan = "Plan"
    override val projectEntryDrive = "Drive"
    override val projectActivityHint = "What happened recently"
    override val projectTasksHint = "Tasks in this project"
    override val projectAutomationsHint = "Scheduled & automated"
    override val projectPlanHint = "Todos & milestones"
    override val projectDriveHint = "Project files"
    override val projectDriveConnected = "Drive connected"
    override val projectDriveNotConnected = "Drive not connected"
    override val projectDriveEmpty = "Drive unavailable\nMake sure it is connected"
    override val projectDriveUp = "← Go up"
    override val projectDriveEmptyDir = "This folder is empty"
    override val projectEmptyActivity = "No activity yet"
    override val projectEmptyTasks = "No tasks yet\nStart one from project details"
    override val projectEmptyAutomations = "No automations yet"
    override val projectEmptyPlan = "No todos yet"
    override val projectLoadingContent = "Loading…"
    override val projectAutomationEnabled = "Active"
    override val projectAutomationPaused = "Paused"
    override val renameSessionTitle = "Rename chat"
    override val renameProjectTitle = "Rename project"
    override val renameNameLabel = "New name"
    override val renameConfirm = "Confirm rename"
    override val renameSessionHint = "Edit chat title"
    override val renameProjectHint = "Edit project name"
    override val profileTitle = "Profile"
    override val loginTitle = "Sign in WorkBuddy"
    override val loginSubtitle = "Phone + SMS code"
    override val phonePlaceholder = "Phone number"
    override val codePlaceholder = "SMS code"
    override val getCode = "Get code"
    override val submitLogin = "Sign in"
    override val logout = "Sign out"
    override val planTitle = "Plan"
    override val planUnknown = "Trial"
    override val pointsTitle = "Points"
    override val pointsLeft = "Left"
    override val todayRequests = "Today"
    override val signInToView = "Sign in to view"
    override val appSettings = "App settings"
    override val displayZoom = "Display & zoom"
    override val displaySize = "Display size"
    override val disableSwipeBack = "Disable swipe back"
    override val conversationFlow = "Conversation flow"
    override val foldMode = "Fold mode"
    override val foldWhole = "Fold whole turn"
    override val foldBody = "Fold thoughts & tools"
    override val collapseSteps = "Collapse intermediate steps"
    override val showThoughts = "Expand thoughts"
    override val liveThought = "Show live thoughts"
    override val liveThoughtTitle = "Thinking…"
    override val backToBottom = "Back to bottom"
    override val flatList = "Flat scroll container"
    override val historyTurns = "Turns rendered at once"
    override val historyTurnsAll = "All"
    override val showEarlier = "Show earlier messages"
    override val expandMoreSteps = "Show %1\$d earlier steps"
    override val stepsDetailTitle = "Full process"
    override val stepsDetailEmpty = "No steps recorded"
    override val theme = "Theme"
    override val language = "Language"
    override val fontSize = "Font size"
    override val ttsSetting = "Speak results"
    override val hapticsSetting = "Haptics"
    override val storageSetting = "Storage"
    override val sessionsTitle = "Sessions"
    override val sessionsEmpty = "No cloud sessions yet"
    override val sessionsHint = "Tap a session to archive or delete"
    override val archiveSession = "Archive session"
    override val deleteSession = "Delete session"
    override val confirmDeleteSession = "This cannot be undone. Delete?"
    override val agentsTitle = "Cloud agents"
    override val agentsEmpty = "No cloud agents available"
    override val agentEnabled = "Enabled"
    override val agentDisabled = "Disabled"
    override val checkinTitle = "Daily check-in"
    override val checkinTodayDone = "Checked in today"
    override val checkinTodayTodo = "Not checked in today"
    override val checkinStreak = "Streak"
    override val checkinDaily = "Daily credits"
    override val checkinClaim = "Check in"
    override val checkinInactive = "No check-in activity"
    override val days = "days"
    override val themeBlue = "Blue"
    override val themeGreen = "Green"
    override val themePurple = "Purple"
    override val themeAmber = "Amber"
    override val langZh = "中文"
    override val langEn = "English"
    override val fontSmall = "Small"
    override val fontStandard = "Standard"
    override val fontLarge = "Large"
    override val memoryBank = "Memory bank"
    override val growthPlan = "Growth plan"
    override val cloudTools = "Cloud tools"
    override val growthLevel = "Level"
    override val growthEnergy = "Energy"
    override val growthProgress = "Completed"
    override val growthNoTasks = "No growth tasks yet"
    override val growthLoadFailed = "Couldn't load the growth plan"
    override val growthOpenWebsite = "Open Growth Center"
    override val growthBrowserUnavailable = "Open the WorkBuddy Growth Center in your phone browser"
    override val growthLocked = "Locked"
    override val growthUnstarted = "Not accepted"
    override val growthInProgress = "In progress"
    override val growthCompleted = "Completed"
    override val growthClaimed = "Reward claimed"
    override val notSupported = "Not available yet"
    override val checkUpdate = "Check for updates"
    override val checkPrerelease = "Check preview build"
    override val aboutApp = "About NevBuddy"
    override val appIntroTitle = "Introduction"
    override val appIntro =
        "NevBuddy is a standalone WorkBuddy client for Wear OS. Sign in to start cloud tasks, switch models, follow progress, and keep the conversation going from your watch.\n\n" +
            "Browse the workspace, preview or download task files, and save frequent prompts as projects you can run with one tap."
    override val appLicense = "This project is released under the GNU GPL v3 License."
    override val sourceRepository = "Source repository"
    override val developerList = "Original project author"
    override val developerRole = "Original project author (Wearbuddy)"
    override val developerNote = "Oride is the author of the upstream Wearbuddy project, not of this app. NevBuddy is developed and maintained by Nevkythera."
    override val storageTitle = "Storage"
    override val storageCache = "Cache"
    override val storageData = "Data"
    override val clearCache = "Clear cache"
    override val cacheCleared = "Cache cleared"
    override val back = "Back"
    override val cancel = "Cancel"
    override val loading = "Loading…"
    override val networkOffline = "Cloud offline"
}

val LocalStrings = staticCompositionLocalOf<LocalizedStrings> { ZhStrings }

fun stringsOf(language: String): LocalizedStrings =
    if (language == "en") EnStrings else ZhStrings
