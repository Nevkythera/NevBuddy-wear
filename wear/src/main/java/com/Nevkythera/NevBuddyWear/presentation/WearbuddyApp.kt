package com.Nevkythera.NevBuddyWear.presentation

import android.os.Build
import androidx.activity.compose.BackHandler
import com.Nevkythera.NevBuddyWear.data.UpdateChannel
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.navigation.NavType
import androidx.navigation.createGraph
import androidx.navigation.navArgument
import androidx.wear.compose.foundation.LocalScreenIsActive
import androidx.compose.runtime.rememberCoroutineScope
import androidx.wear.compose.foundation.SwipeToDismissBoxState
import androidx.wear.compose.foundation.SwipeToDismissValue
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.currentBackStackEntryAsState
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import androidx.wear.compose.navigation.rememberSwipeDismissableNavHostState
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import com.Nevkythera.NevBuddyWear.presentation.pages.ProjectsPage
import com.Nevkythera.NevBuddyWear.presentation.pages.SettingsPage
import com.Nevkythera.NevBuddyWear.presentation.pages.TasksPage
import com.Nevkythera.NevBuddyWear.presentation.screens.AboutScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.AddProjectScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.AppSettingsScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.AgentsScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.ArtifactsScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.CheckinScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.ConversationSettingsScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.CloudToolsScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.CloudToolScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.ComposeScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.DisplaySettingsScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.GrowthPlanScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.LoginScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.ModelPickerScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.NewChatScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.SessionsScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.StorageScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.TaskDetailScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.ThoughtDetailScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.StepsDetailScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.WorkspaceScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.AccountsScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.ProjectDetailScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.ProjectActivityScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.ProjectTasksScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.ProjectAutomationsScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.ProjectPlanScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.ProjectDriveScreen
import com.Nevkythera.NevBuddyWear.presentation.screens.RenameScreen
import com.Nevkythera.NevBuddyWear.presentation.theme.NevBuddyTheme
import com.Nevkythera.NevBuddyWear.vm.AppViewModel
import com.Nevkythera.NevBuddyWear.vm.CloudModule
import com.Nevkythera.NevBuddyWear.vm.Overlay
import com.Nevkythera.NevBuddyWear.vm.UpdateViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 应用根容器：单 Activity，导航完全交给官方 Wear Navigation（照搬 Neva 最新写法）。
 *
 * - 路由栈：rememberSwipeDismissableNavController + SwipeDismissableNavHost + createGraph；
 *   每个 Overlay 对应一个 composable 目的地，参数经 [NevBuddyRoutes] 互转。
 * - 进入动画与右划返回：完全由官方 Host 提供（API≤35 走 BasicSwipeToDismissBox 跟手动画，
 *   API≥36 走平台 predictive back），不再自绘。
 * - 系统返回退出动画：API≤35 官方对系统返回键是硬切，这里在 Host 之后注册更高优先级的
 *   BackHandler，先垫一层「上一页预览」，再让前景 Host 播放「缩小+淡出+右移」退出动画，
 *   动画结束再 popBackStack；并等待 NavHost 真正重组到上一页后再复位前景，避免旧页闪烁。
 * - 三分页（任务/项目/我的）作为 HOME 目的地，Pager 状态放在图外保持稳定。
 * - ViewModel 的 Overlay 仍是业务真相源（30+ 业务逻辑依赖它），通过一个同步层把它的变化
 *   映射为 navController 的 navigate/popBackStack，不改动任何业务代码。
 */
@Composable
fun NevBuddyApp(viewModel: AppViewModel, updateModel: UpdateViewModel? = null) {
    val ui = viewModel.ui

    val overlay by rememberStateOf(ui) { it.overlay }
    val themeColor by rememberStateOf(ui) { it.themeColor }
    val language by rememberStateOf(ui) { it.language }
    val displayScale by rememberStateOf(ui) { it.displayScale }
    val disableSwipeBack by rememberStateOf(ui) { it.disableSwipeBack }
    val hapticsEnabled by rememberStateOf(ui) { it.hapticsEnabled }
    val toast by rememberStateOf(ui) { it.toast }

    CompositionLocalProvider(
        LocalStrings provides stringsOf(language),
        LocalHapticsEnabled provides hapticsEnabled
    ) {
        NevBuddyTheme(themeColor = themeColor, displayScale = displayScale) {
            AppScaffold {
                NevBuddyNav(
                    viewModel = viewModel,
                    updateModel = updateModel,
                    overlay = overlay,
                    disableSwipeBack = disableSwipeBack,
                    toast = toast,
                    language = language,
                )
            }
        }
    }
}

@Composable
private fun NevBuddyNav(
    viewModel: AppViewModel,
    updateModel: UpdateViewModel?,
    overlay: Overlay?,
    disableSwipeBack: Boolean,
    toast: String?,
    language: String,
) {
    // 官方 Wear 导航控制器 + 返回栈
    val navController = rememberSwipeDismissableNavController()
    val currentEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentEntry?.destination?.route
    val canGoBack = !NevBuddyRoutes.isHome(currentRoute)

    // 三分页 Pager 状态放在导航图之外保持稳定，返回时总能落回离开前的页。
    val pagerState = rememberPagerState(initialPage = 0) { 3 }
    val scope = rememberCoroutineScope()

    // ===== 应用打开动画：主界面 FadeThrough 淡入放大（照搬 Neva 启动过渡）=====
    var contentReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { contentReady = true }
    val contentAlpha by animateFloatAsState(
        targetValue = if (contentReady) 1f else 0f,
        animationSpec = tween(durationMillis = LAUNCH_DURATION_MS, easing = FastOutSlowInEasing),
        label = "contentFadeIn",
    )

    // ===== 系统返回「基本退出动画」（照搬 Neva 03 最新方案：官方 dismiss 分支）=====
    // 官方 BasicSwipeToDismissBoxNavHost 对系统返回键是 BackHandler→popBackStack() 硬切，
    // 不像右划那样把上一页渲染到 background 槽位。旧版自绘「缩小淡出 + 手动垫背景层」无法根治
    // 黑屏/闪烁。正解：自己持有 SwipeToDismissBoxState 传给 Host，系统返回时反射调用其内部
    // swipeableState.animateTo(Dismissed)，播放与右划完全一致的跟手退出动画，背景显示真实上一页。
    // 退出动画时长：官方默认 200ms，改为 300ms。
    val swipeState = rememberSwipeToDismissBoxState(
        animationSpec = tween(durationMillis = BASIC_EXIT_DURATION_MS, easing = LinearOutSlowInEasing),
    )
    val navHostState = rememberSwipeDismissableNavHostState(swipeState)
    // API≥36 官方用平台 predictive back 自带动画，不拦截；API≤35 才拦截系统返回。
    val interceptSystemBack = Build.VERSION.SDK_INT <= Build.VERSION_CODES.VANILLA_ICE_CREAM
    // 官方 background 槽位绘制条件：userSwipeEnabled && isSwiping。禁用手势返回时其为 false，
    // 程序化 dismiss 看不到上一页。故系统返回动画期间临时强制 userSwipeEnabled=true
    // （只影响背景与 swipeable 的 enabled，不改「禁手势」语义——手势仍由 disableSwipeBack 决定）。
    var systemBackAnimating by remember { mutableStateOf(false) }

    // ===== 返回动画进行中（右划 settle / 系统返回程序化 dismiss）=====
    // 关键 bug（照搬 Neva 52b2c26 主修复）：dismiss 动画播放期间，前景页虽在平移淡出，
    // 但仍可被点击。用户若点到退场页的按钮触发 navigate/pop，就会与官方 dismiss 结束时的
    // onDismissed→popBackStack 竞态——轻则返回栈错乱、背景不再绘制导致界面全黑，
    // 重则 SaveableStateHolder/entry 状态不一致而崩溃。故动画期间冻结一切导航操作，
    // 并用透明指针拦截层吞掉触摸。
    // isAnimationRunning 读的是 swipeable 内部 MutableState（animationTarget），
    // 动画起止都会触发重组；systemBackAnimating 覆盖反射启动前的置位窗口。
    val dismissAnimating = swipeState.isAnimationRunning || systemBackAnimating

    // 用强类型 Overlay 维护导航历史（null=HOME）。Overlay 的 data class/object 相等性可靠，
    // 避免 NavController.backQueue 私有、以及带参 route 模板匹配的麻烦。
    val overlayHistory = remember { mutableStateListOf<Overlay?>(null) }

    /**
     * 把导航栈同步到给定 Overlay（业务真相源 ViewModel.overlay 的投影）。
     * - 目标在历史中且不是栈顶（业务/系统回退）：逐层 popBackStack() 到该页；
     * - 目标是栈顶或不存在（前进/新页）：navigate 入栈。
     */
    fun syncNavStack(targetOverlay: Overlay?) {
        val top = overlayHistory.lastOrNull()
        if (targetOverlay == top) return
        val index = overlayHistory.indexOf(targetOverlay)
        if (index in 0 until overlayHistory.lastIndex) {
            // 回退：弹出目标之上的所有页。
            repeat(overlayHistory.lastIndex - index) { navController.popBackStack() }
            while (overlayHistory.lastIndex > index) overlayHistory.removeAt(overlayHistory.lastIndex)
        } else {
            // 前进：入栈。
            val route = targetOverlay?.let { NevBuddyRoutes.navRoute(it) } ?: NevBuddyRoutes.HOME
            navController.navigate(route)
            overlayHistory.add(targetOverlay)
        }
    }

    /**
     * 只置位，不直接启动动画（照搬 Neva 03 时序修复）。
     * 旧写法置位后立刻 launch animateTo：Compose 重组异步，动画首帧 userSwipeEnabled 仍是
     * 旧值 false（禁用手势时）→ 背景不绘制、且 enabled 切换会打断 animateTo = 动画丢失/闪烁。
     * 现在动画改由下方 LaunchedEffect 在重组提交后启动。
     */
    fun animateExitThenPop() {
        // dismissAnimating 兼作"动画中"标志：动画期间（含右划 settle）忽略一切返回操作，
        // 避免二次 dismiss / navigate 与官方 onDismissed 竞态。
        if (!canGoBack || dismissAnimating) return
        systemBackAnimating = true
    }

    LaunchedEffect(systemBackAnimating) {
        if (!systemBackAnimating) return@LaunchedEffect
        // 反射调用官方 dismiss 动画（与右划同一分支，背景是真实上一页 entry）。
        val dismissed = triggerOfficialDismiss(swipeState)
        if (!dismissed && systemBackAnimating) {
            // 反射失败 / 动画未到 Dismissed：官方不会 pop，手动收敛业务栈，避免卡死。
            viewModel.closeOverlay()
            syncNavStack(viewModel.ui.value.overlay)
            systemBackAnimating = false
        }
        // 正常 dismiss 时 pop 由官方 onDismissed 处理；业务清理（closeOverlay）由下方
        // 同步层 B 的 currentEntry 监听完成；动画标志复位交给下方 currentEntry effect。
    }

    // ===== 同步层 A：ViewModel.overlay（业务真相源）→ NavController 导航栈 =====
    // 只在「非退出动画」时同步前进/业务性跳转；系统返回导致的出栈由官方 dismiss + 同步层 B 处理。
    // 用 dismissAnimating（含右划 settle）做冻结与 key：动画期间退场页按钮若被点到触发 overlay
    // 变化，不入栈，避免与官方 onDismissed→popBackStack 竞态；动画结束 key 翻转后重新同步，
    // 关键跳转（登录/登出/token 失效）不会丢，只是延后到动画结束。
    LaunchedEffect(overlay, dismissAnimating) {
        if (dismissAnimating) return@LaunchedEffect
        syncNavStack(overlay)
    }

    // ===== 同步层 B：官方返回（右划 / 系统 dismiss）→ ViewModel.overlay（业务同步）=====
    // 官方 Host 的返回（手势右划、或系统返回触发的官方 dismiss）都会 popBackStack；这里监听
    // currentEntry，当导航栈回退到 overlayHistory 中更早的一页时，同步 closeOverlay 做业务清理，
    // 并裁剪历史，避免 activeTaskId/historyWatcher 等状态停留在已弹出的页面。
    // 同时：系统返回动画的标志在这里复位——currentEntry 变化即意味着 dismiss 的 pop 已完成，
    // 此刻复位不会过早掉回 userSwipeEnabled=false（那会造成背景闪烁）。
    LaunchedEffect(currentEntry) {
        val entry = currentEntry ?: return@LaunchedEffect
        if (systemBackAnimating) systemBackAnimating = false
        // CloudModule 无法从 entry 反推参数，视为栈顶不动（返回它时由下一次 entry 变化处理）。
        if (entry.destination.route == NevBuddyRoutes.CLOUD_MODULE) return@LaunchedEffect
        val actual = NevBuddyRoutes.fromEntry(entry)
        val historyTop = overlayHistory.lastOrNull()
        if (actual == historyTop) return@LaunchedEffect
        val idx = overlayHistory.indexOf(actual)
        if (idx in 0 until overlayHistory.lastIndex) {
            repeat(overlayHistory.lastIndex - idx) { viewModel.closeOverlay() }
            while (overlayHistory.lastIndex > idx) overlayHistory.removeAt(overlayHistory.lastIndex)
        }
    }

    // ===== 页面内渲染宿主：@Stable holder，参数每帧写入，content lambda 读实时 State =====
    val renderHost = remember(viewModel, updateModel) { NavRenderHost(viewModel, updateModel) }
    renderHost.update(
        viewModel = viewModel,
        updateModel = updateModel,
        pagerState = pagerState,
        onBack = { animateExitThenPop() },
        onPop = { viewModel.closeOverlay() },
    )

    val navGraph = remember(navController) {
        navController.createGraph(startDestination = NevBuddyRoutes.HOME) {
            composable(NevBuddyRoutes.HOME) { renderHost.renderHome() }
            composable(NevBuddyRoutes.NEW_CHAT) { renderHost.render(Overlay.NewChat) }
            composable(
                NevBuddyRoutes.TASK_DETAIL,
                arguments = listOf(navArgument(NevBuddyRoutes.ARG_TASK_ID) { type = NavType.StringType }),
            ) { entry ->
                entry.arguments?.getString(NevBuddyRoutes.ARG_TASK_ID)
                    ?.let { renderHost.render(Overlay.TaskDetail(NevBuddyRoutes.decodeTaskId(it))) }
            }
            composable(
                NevBuddyRoutes.COMPOSE,
                arguments = listOf(navArgument(NevBuddyRoutes.ARG_COMPOSE_TASK_ID) { type = NavType.StringType }),
            ) { entry ->
                entry.arguments?.getString(NevBuddyRoutes.ARG_COMPOSE_TASK_ID)
                    ?.let { renderHost.render(Overlay.Compose(NevBuddyRoutes.decodeComposeTaskId(it))) }
            }
            composable(NevBuddyRoutes.ADD_PROJECT) { renderHost.render(Overlay.AddProject) }
            composable(NevBuddyRoutes.MODEL_PICKER) { renderHost.render(Overlay.ModelPicker) }
            composable(NevBuddyRoutes.LOGIN) { renderHost.render(Overlay.Login) }
            composable(NevBuddyRoutes.ACCOUNTS) { renderHost.render(Overlay.Accounts) }
            composable(NevBuddyRoutes.ABOUT) { renderHost.render(Overlay.About) }
            composable(NevBuddyRoutes.APP_SETTINGS) { renderHost.render(Overlay.AppSettings) }
            composable(NevBuddyRoutes.DISPLAY_SETTINGS) { renderHost.render(Overlay.DisplaySettings) }
            composable(NevBuddyRoutes.CONVERSATION_SETTINGS) { renderHost.render(Overlay.ConversationSettings) }
            composable(NevBuddyRoutes.STORAGE) { renderHost.render(Overlay.Storage) }
            composable(NevBuddyRoutes.ARTIFACTS) { renderHost.render(Overlay.Artifacts) }
            composable(NevBuddyRoutes.SESSIONS) { renderHost.render(Overlay.Sessions) }
            composable(NevBuddyRoutes.AGENTS) { renderHost.render(Overlay.Agents) }
            composable(NevBuddyRoutes.CHECKIN) { renderHost.render(Overlay.Checkin) }
            composable(NevBuddyRoutes.GROWTH_PLAN) { renderHost.render(Overlay.GrowthPlan) }
            composable(NevBuddyRoutes.CLOUD_TOOLS) { renderHost.render(Overlay.CloudTools) }
            composable(NevBuddyRoutes.WORKSPACE) { renderHost.render(Overlay.Workspace) }
            composable(
                NevBuddyRoutes.PROJECT_DETAIL,
                arguments = NevBuddyRoutes.projectArgs,
            ) { entry ->
                entry.arguments?.getString(NevBuddyRoutes.ARG_PROJECT)
                    ?.let { NevBuddyRoutes.decodeProjectArg(it) }
                    ?.let { (id, name) -> renderHost.render(Overlay.ProjectDetail(id, name)) }
            }
            composable(
                NevBuddyRoutes.PROJECT_ACTIVITY,
                arguments = NevBuddyRoutes.projectArgs,
            ) { entry ->
                entry.arguments?.getString(NevBuddyRoutes.ARG_PROJECT)
                    ?.let { NevBuddyRoutes.decodeProjectArg(it) }
                    ?.let { (id, name) -> renderHost.render(Overlay.ProjectActivity(id, name)) }
            }
            composable(
                NevBuddyRoutes.PROJECT_TASKS,
                arguments = NevBuddyRoutes.projectArgs,
            ) { entry ->
                entry.arguments?.getString(NevBuddyRoutes.ARG_PROJECT)
                    ?.let { NevBuddyRoutes.decodeProjectArg(it) }
                    ?.let { (id, name) -> renderHost.render(Overlay.ProjectTasks(id, name)) }
            }
            composable(
                NevBuddyRoutes.PROJECT_AUTOMATIONS,
                arguments = NevBuddyRoutes.projectArgs,
            ) { entry ->
                entry.arguments?.getString(NevBuddyRoutes.ARG_PROJECT)
                    ?.let { NevBuddyRoutes.decodeProjectArg(it) }
                    ?.let { (id, name) -> renderHost.render(Overlay.ProjectAutomations(id, name)) }
            }
            composable(
                NevBuddyRoutes.PROJECT_PLAN,
                arguments = NevBuddyRoutes.projectArgs,
            ) { entry ->
                entry.arguments?.getString(NevBuddyRoutes.ARG_PROJECT)
                    ?.let { NevBuddyRoutes.decodeProjectArg(it) }
                    ?.let { (id, name) -> renderHost.render(Overlay.ProjectPlan(id, name)) }
            }
            composable(
                NevBuddyRoutes.PROJECT_DRIVE,
                arguments = NevBuddyRoutes.projectArgs,
            ) { entry ->
                entry.arguments?.getString(NevBuddyRoutes.ARG_PROJECT)
                    ?.let { NevBuddyRoutes.decodeProjectArg(it) }
                    ?.let { (id, name) -> renderHost.render(Overlay.ProjectDrive(id, name)) }
            }
            composable(
                NevBuddyRoutes.RENAME_SESSION,
                arguments = NevBuddyRoutes.projectArgs,
            ) { entry ->
                entry.arguments?.getString(NevBuddyRoutes.ARG_PROJECT)
                    ?.let { NevBuddyRoutes.decodeProjectArg(it) }
                    ?.let { (id, name) -> renderHost.render(Overlay.RenameSession(id, name)) }
            }
            composable(
                NevBuddyRoutes.RENAME_PROJECT,
                arguments = NevBuddyRoutes.projectArgs,
            ) { entry ->
                entry.arguments?.getString(NevBuddyRoutes.ARG_PROJECT)
                    ?.let { NevBuddyRoutes.decodeProjectArg(it) }
                    ?.let { (id, name) -> renderHost.render(Overlay.RenameProject(id, name)) }
            }
            composable(
                NevBuddyRoutes.THOUGHT_DETAIL,
                arguments = NevBuddyRoutes.thoughtArgs,
            ) { entry ->
                entry.arguments?.getString(NevBuddyRoutes.ARG_THOUGHT)
                    ?.let { NevBuddyRoutes.decodeThoughtArg(it) }
                    ?.let { (taskId, live, turn) -> renderHost.render(Overlay.ThoughtDetail(taskId, live, turn)) }
            }
            composable(
                NevBuddyRoutes.STEPS_DETAIL,
                arguments = NevBuddyRoutes.stepsArgs,
            ) { entry ->
                entry.arguments?.getString(NevBuddyRoutes.ARG_STEPS)
                    ?.let { NevBuddyRoutes.decodeStepsArg(it) }
                    ?.let { (taskId, turn, ordinal) -> renderHost.render(Overlay.StepsDetail(taskId, turn, ordinal)) }
            }
            composable(NevBuddyRoutes.CLOUD_MODULE) { renderHost.renderCurrentCloudModule() }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 主界面：应用打开时 FadeThrough 淡入放大；页间/返回动画由官方 Host 提供。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = contentAlpha
                    val scale = FADE_THROUGH_INITIAL_SCALE + (1f - FADE_THROUGH_INITIAL_SCALE) * contentAlpha
                    scaleX = scale
                    scaleY = scale
                },
        ) {
            // 官方 Wear 导航 Host：进入 / 右划返回动画全由官方提供。
            // 关键：传入自己持有的 swipeState（navHostState 包装）——系统返回键才能通过它
            // 程序化触发官方 dismiss 动画（与右划同一分支，背景是真实上一页 entry）。
            // 不再自绘背景层 / graphicsLayer——那是「背景变黑 / 闪烁」的根源，已全部删除。
            SwipeDismissableNavHost(
                navController = navController,
                graph = navGraph,
                state = navHostState,
                modifier = Modifier,
                // 禁用手势返回开关开启后关闭右划手势；但系统返回动画期间强制开启，
                // 以便官方 background 槽位绘制真实上一页（否则禁用手势时返回仍黑屏）。
                // 照搬 Neva 最新：就绪前（contentReady=false）禁用手势与返回，避免启动过渡期误触发。
                userSwipeEnabled = contentReady && (!disableSwipeBack || systemBackAnimating),
            )

            // 系统返回拦截必须注册在 Host 之后（优先级更高）。
            // 主页翻页优先：停在子页时走退出动画；主页内先退到上一页，任务页才交给系统退出应用。
            // 照搬 Neva 最新：就绪后才响应系统返回。
            if (interceptSystemBack) {
                BackHandler(enabled = contentReady && canGoBack) { animateExitThenPop() }
            }
            BackHandler(enabled = !canGoBack && pagerState.currentPage > 0) {
                scope.launch {
                    pagerState.animateScrollToPage(pagerState.currentPage - 1)
                }
            }

            // ===== 返回动画期间的透明指针拦截层（照搬 Neva 52b2c26 主修复）=====
            // 只在 dismiss 动画期间挂载，绘制在 NavHost 之上（组合树更靠后）。在 Initial
            // pass 抢先消费所有按下/移动/抬起，阻止点击穿透到正在平移淡出的退场页——
            // 那会触发退场页按钮的 navigate/pop，与官方 onDismissed→popBackStack 竞态，
            // 造成界面全黑甚至崩溃。
            // 不会阻挡右划手势本身：静止/跟手阶段 isAnimationRunning=false 时不挂载；
            // 只有 settle 动画（手指已松开）或系统返回程序化 dismiss 时才存在，此时动画
            // 由 animateTo 驱动、不再依赖指针事件，消费触摸不影响动画完成。
            if (dismissAnimating) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                // Initial pass 从上层往下层分发，这里最先拿到 down；
                                // 立即 consume，使下层退场页在 Main pass 看到的 down
                                // 已消费，clickable 因 requireUnconsumed 不成立而不响应。
                                val down = awaitFirstDown(
                                    requireUnconsumed = false,
                                    pass = PointerEventPass.Initial,
                                )
                                down.consume()
                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    event.changes.forEach { it.consume() }
                                } while (event.changes.any { it.pressed })
                            }
                        },
                )
            }
        }

        // Toast / 更新弹窗置于根层，不受导航与退出动画影响。
        if (updateModel != null) com.Nevkythera.NevBuddyWear.presentation.screens.UpdateDialog(updateModel)
        androidx.wear.compose.material3.AlertDialog(
            visible = toast != null,
            onDismissRequest = viewModel::clearToast,
            title = { Text(if (language == "zh") "提示" else "Notice") },
            text = { Text(toast.orEmpty()) },
            confirmButton = {
                androidx.wear.compose.material3.AlertDialogDefaults.ConfirmButton(onClick = viewModel::clearToast)
            }
        )
    }
}

/**
 * 官方导航图的稳定渲染宿主：图只构建一次，各目的地的 content lambda 只捕获这个 @Stable holder。
 * 每次重组把最新状态/回调写进 holder 的 mutableState，content lambda 读取时建立订阅，
 * 从而既能拿到实时值，又不会让导航图 builder 捕获不稳定对象导致返回栈被清空。
 */
@Stable
private class NavRenderHost(
    viewModel: AppViewModel,
    updateModel: UpdateViewModel?,
) {
    var viewModel: AppViewModel by mutableStateOf(viewModel)
    var updateModel: UpdateViewModel? by mutableStateOf(updateModel)
    var pagerState: androidx.wear.compose.foundation.pager.PagerState? by mutableStateOf(null)
    var onBack: () -> Unit by mutableStateOf({})
    var onPop: () -> Unit by mutableStateOf({})

    fun update(
        viewModel: AppViewModel,
        updateModel: UpdateViewModel?,
        pagerState: androidx.wear.compose.foundation.pager.PagerState,
        onBack: () -> Unit,
        onPop: () -> Unit,
    ) {
        this.viewModel = viewModel
        this.updateModel = updateModel
        this.pagerState = pagerState
        this.onBack = onBack
        this.onPop = onPop
    }

    /** 主页：三分页（任务 / 项目 / 我的）。 */
    @Composable
    fun renderHome() {
        val pager = pagerState ?: return
        CompositionLocalProvider(LocalScreenIsActive provides true) {
            HorizontalPagerScaffold(pagerState = pager) {
                HorizontalPager(state = pager) { page ->
                    when (page) {
                        0 -> TasksPage(actions = viewModel)
                        1 -> ProjectsPage(actions = viewModel)
                        else -> SettingsPage(
                            actions = viewModel,
                            onCheckUpdate = { updateModel?.check(true, UpdateChannel.STABLE) },
                            onCheckPrerelease = { updateModel?.check(true, UpdateChannel.PRERELEASE) },
                        )
                    }
                }
            }
        }
    }

    /** CloudModule 目的地：从 ViewModel 当前 overlay 取真实参数渲染。 */
    @Composable
    fun renderCurrentCloudModule() {
        val module = viewModel.ui.value.overlay as? CloudModule ?: return
        render(module, interactive = true)
    }

    /** 单个目的地渲染入口。 */
    @Composable
    fun render(overlay: Overlay, interactive: Boolean = true) {
        val noOp: () -> Unit = {}
        val back = if (interactive) onBack else noOp
        CompositionLocalProvider(LocalScreenIsActive provides interactive) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                when (overlay) {
                    Overlay.NewChat -> NewChatScreen(viewModel)
                    is Overlay.TaskDetail -> TaskDetailScreen(viewModel)
                    is Overlay.Compose -> ComposeScreen(viewModel, overlay.taskId)
                    Overlay.AddProject -> AddProjectScreen(viewModel)
                    Overlay.ModelPicker -> ModelPickerScreen(viewModel)
                    Overlay.Login -> LoginScreen(viewModel)
                    Overlay.Accounts -> AccountsScreen(viewModel)
                    Overlay.About -> AboutScreen(onBack = back)
                    Overlay.AppSettings -> AppSettingsScreen(actions = viewModel, onBack = back)
                    Overlay.DisplaySettings -> DisplaySettingsScreen(actions = viewModel, onBack = back)
                    Overlay.ConversationSettings -> ConversationSettingsScreen(actions = viewModel, onBack = back)
                    Overlay.Storage -> StorageScreen()
                    Overlay.Artifacts -> ArtifactsScreen(viewModel)
                    Overlay.Sessions -> SessionsScreen(viewModel)
                    Overlay.Agents -> AgentsScreen(viewModel)
                    Overlay.Checkin -> CheckinScreen(viewModel)
                    Overlay.GrowthPlan -> GrowthPlanScreen(viewModel)
                    Overlay.CloudTools -> CloudToolsScreen(viewModel)
                    Overlay.Workspace -> WorkspaceScreen(viewModel)
                    is Overlay.ProjectDetail -> ProjectDetailScreen(viewModel, overlay.projectId, overlay.projectName)
                    is Overlay.ProjectActivity -> ProjectActivityScreen(viewModel, overlay.projectId, overlay.projectName)
                    is Overlay.ProjectTasks -> ProjectTasksScreen(viewModel, overlay.projectId, overlay.projectName)
                    is Overlay.ProjectAutomations -> ProjectAutomationsScreen(viewModel, overlay.projectId, overlay.projectName)
                    is Overlay.ProjectPlan -> ProjectPlanScreen(viewModel, overlay.projectId, overlay.projectName)
                    is Overlay.ProjectDrive -> ProjectDriveScreen(viewModel, overlay.projectId, overlay.projectName)
                    is Overlay.RenameSession -> RenameScreen(viewModel, isProject = false, id = overlay.id, oldName = overlay.oldTitle)
                    is Overlay.RenameProject -> RenameScreen(viewModel, isProject = true, id = overlay.projectId, oldName = overlay.oldName)
                    is Overlay.ThoughtDetail -> ThoughtDetailScreen(viewModel)
                    is Overlay.StepsDetail -> StepsDetailScreen(viewModel)
                    is CloudModule -> CloudToolScreen(overlay.destination, viewModel, selected = overlay.entry)
                }
            }
        }
    }
}

/**
 * 程序化触发官方 dismiss 动画（与右划返回同一分支）——照搬 Neva 03。
 *
 * 原理：官方 BasicSwipeToDismissBox 的 dismiss 由 SwipeToDismissBoxState 内部的
 * SwipeableV2State.animateTo(Dismissed) 驱动——播放与右划完全一致的跟手退出动画，
 * background 槽位渲染 SaveableStateHolder 保活的真实上一页；动画结束 currentValue
 * 变 Dismissed，官方 LaunchedEffect 自动 snapTo(Default) + onDismissed → popBackStack。
 *
 * 障碍：swipeableState 及其类型 SwipeableV2State 都是 Kotlin internal（跨包不可直接引用），
 * 但 JVM 字节码层是 public getter + public suspend animateTo(Object, float, Continuation)。
 * 故全程用 Java 反射 + suspendCoroutine 桥接调用 animateTo，不静态引用 internal 类型。
 * 见 proguard-rules.pro 的 keep（R8 会重命名 internal 方法，不 keep 反射必失效）。
 *
 * 【关键坑】getter 的方法名随 Wear Compose 版本变化：
 *  - 1.5.6（NevBuddy 当前用）：getSwipeableState$compose_foundation_release（带 _release）
 *  - 1.8.0-alpha04（Neva 用）：getSwipeableState$compose_foundation（裸名）
 * 照搬 Neva 的裸名在 1.5.6 上必然 NoSuchMethodException → 返回 false → 硬切兜底，
 * 这正是「Basic 退出动画没效果」的根因。这里按候选名逐个尝试，兼容两个版本。
 *
 * 返回值：动画是否成功到达 Dismissed。false 表示反射失败或动画被打断（官方不会 pop），
 * 调用方据此手动收敛业务栈兜底，避免动画标志卡死。
 * 幂等：动画进行中（state.isAnimationRunning）视为已触发，返回 true（由那次动画负责 pop）。
 */
private suspend fun triggerOfficialDismiss(state: SwipeToDismissBoxState): Boolean {
    if (state.isAnimationRunning) return true
    // 反射取出 internal 的 swipeableState 对象（JVM 层 public getter）。
    // 按版本兼容：先试 1.8.0 裸名，再试 1.5.6 的 _release 后缀名。
    val getterNames = arrayOf(
        "getSwipeableState\$compose_foundation",
        "getSwipeableState\$compose_foundation_release",
    )
    var swipeable: Any? = null
    var lastError: Throwable? = null
    for (name in getterNames) {
        try {
            val getter = state.javaClass.getMethod(name)
            getter.isAccessible = true
            swipeable = getter.invoke(state)
            if (swipeable != null) break
        } catch (t: Throwable) {
            lastError = t
        }
    }
    if (swipeable == null) {
        com.Nevkythera.NevBuddyWear.data.SyncDiagnostics.log(
            "exit",
            "triggerOfficialDismiss 反射 getter 失败 candidates=${getterNames.joinToString()} " +
                "last=${lastError?.let { it::class.java.simpleName + ":" + it.message }}"
        )
        return false
    }
    // 反射调用 public suspend animateTo(targetValue, velocity, Continuation)。
    // 泛型 T 被擦除为 Object，故用 Any::class.java 匹配。
    var invoked = false
    try {
        suspendCoroutine<Unit> { cont ->
            try {
                val animateTo = swipeable.javaClass.getMethod(
                    "animateTo",
                    Any::class.java,
                    Float::class.javaPrimitiveType,
                    Continuation::class.java,
                )
                animateTo.isAccessible = true
                invoked = true
                animateTo.invoke(swipeable, SwipeToDismissValue.Dismissed, 0f, cont)
            } catch (t: Throwable) {
                invoked = false
                com.Nevkythera.NevBuddyWear.data.SyncDiagnostics.log(
                    "exit",
                    "triggerOfficialDismiss animateTo 反射失败 ${t::class.java.simpleName}: ${t.message}"
                )
                cont.resume(Unit) // 反射失败则立即放行，避免永久挂起。
            }
        }
    } catch (_: Throwable) {
        // 动画被手势打断 / 状态切换时 resumeWithException，视为未成功 dismiss。
        return false
    }
    return invoked
}

/** Basic（API≤35）退出动画时长：官方默认 200ms，改为 300ms。 */
private const val BASIC_EXIT_DURATION_MS = 300
private const val LAUNCH_DURATION_MS = 500
private const val FADE_THROUGH_INITIAL_SCALE = 0.92f

/** 按选择器订阅 UiState 的单个字段，只有该字段真正变化时才重组读取处。 */
@Composable
private fun <T> rememberStateOf(
    flow: kotlinx.coroutines.flow.StateFlow<com.Nevkythera.NevBuddyWear.vm.UiState>,
    selector: (com.Nevkythera.NevBuddyWear.vm.UiState) -> T
): androidx.compose.runtime.State<T> =
    androidx.compose.runtime.remember(flow, selector) {
        flow.map(selector).distinctUntilChanged()
    }.collectAsState(initial = androidx.compose.runtime.remember(flow) { selector(flow.value) })
