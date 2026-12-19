package com.Nevkythera.NevBuddyWear.presentation.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.compose.ui.focus.FocusRequester
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onPreRotaryScrollEvent
import kotlinx.coroutines.launch
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.HorizontalPageIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.PageIndicatorDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TitleCard
import com.Nevkythera.NevBuddyWear.data.ChatItem
import com.Nevkythera.NevBuddyWear.data.FoldMode
import com.Nevkythera.NevBuddyWear.data.TaskStatus
import com.Nevkythera.NevBuddyWear.data.projectTimeline
import com.Nevkythera.NevBuddyWear.data.countTimelineTurns
import com.Nevkythera.NevBuddyWear.data.isThinkingNow
import com.Nevkythera.NevBuddyWear.presentation.StepsGroup
import com.Nevkythera.NevBuddyWear.presentation.components.ChatItemSurface
import com.Nevkythera.NevBuddyWear.presentation.components.MorphingRingIndicator
import com.Nevkythera.NevBuddyWear.presentation.components.chatItemTransformationEnabled
import com.Nevkythera.NevBuddyWear.presentation.components.rememberChatTransformationSpec
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScrollIndicator
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareTimeText
import com.Nevkythera.NevBuddyWear.presentation.components.nevaShimmer
import com.Nevkythera.NevBuddyWear.presentation.InputBar
import com.Nevkythera.NevBuddyWear.presentation.LiveThoughtCard
import com.Nevkythera.NevBuddyWear.presentation.LocalStrings
import com.Nevkythera.NevBuddyWear.presentation.MessageBubble
import com.Nevkythera.NevBuddyWear.presentation.bottomAtLeast
import com.Nevkythera.NevBuddyWear.presentation.rememberClickHaptic
import com.Nevkythera.NevBuddyWear.presentation.statusLabelOf
import com.Nevkythera.NevBuddyWear.vm.AppViewModel
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

/** 输入条高度（两个 58.dp 宽 × 48.dp 高的圆角按钮） */
private val InputBarHeight = 48.dp
/**
 * 输入条距屏幕底缘：上移给最底部的分页指示器让位，二者垂直错开不重叠。
 */
private val ChatControlsBottomInset = 40.dp
/**
 * 分页指示器贴屏幕底缘正中（M3 标准位置），位于输入条下方，
 * 不再悬在输入条上方。
 */
private val PagerIndicatorBottomInset = 10.dp
/** 控制页内容底部留白 */
private val ChatBottomInset = ChatControlsBottomInset + 58.dp
/**
 * 会话页列表底部留白：必须盖过输入条顶部（40 + 48 = 88dp）+ 余量，
 * 否则滚到末尾时最后一条消息会被输入条遮挡。控制页无末尾锚点定位需求，仍用 ChatBottomInset。
 */
private val ChatConversationBottomInset = ChatControlsBottomInset + InputBarHeight + 16.dp
private const val LATEST_MESSAGE = "latest-message"
private const val ASK_CARD = "ask"
private const val TASK_DETAIL_PAGE_COUNT = 2

/**
 * 任务详情（覆盖页）：横向分页——第 0 页「会话」（消息流 + 全屏异步加载态），
 * 第 1 页「控制」（对话标题 / 同步会话 / 产物 / 工作区 / 停止等大卡片）。
 * 底部输入条与分页条固定在分页容器之上，加载覆盖层不遮挡这两个前端按钮。
 */
@Composable
fun TaskDetailScreen(
    actions: AppViewModel,
    modifier: Modifier = Modifier
) {
    val state by actions.ui.collectAsState()
    TaskDetailContent(state, actions, modifier)
}

@Composable
internal fun TaskDetailContent(state: com.Nevkythera.NevBuddyWear.vm.UiState, actions: AppViewModel, modifier: Modifier = Modifier) {
    val task = state.activeTask ?: return
    key(task.id) { TaskConversation(state, task, actions, modifier) }
}

/**
 * 会话详情的分页宿主：默认第 0 页（会话）。两页各自持有独立的 LazyListState，
 * 避免 HorizontalPager 预组合相邻页时共用滚动状态导致串位。
 * 绘制顺序（后者在上）：分页内容 → 全屏加载层 → 分页条 → 输入条，
 * 因此加载动画覆盖内容区但不会盖掉底部前端按钮。
 */
@Composable
private fun TaskConversation(
    state: com.Nevkythera.NevBuddyWear.vm.UiState,
    task: com.Nevkythera.NevBuddyWear.data.Task,
    actions: AppViewModel,
    modifier: Modifier
) {
    val pagerState = rememberPagerState(initialPage = 0) { TASK_DETAIL_PAGE_COUNT }
    // 会话页（第 0 页）用官方 TransformingLazyColumn + 内置表冠（requestFocusOnHierarchyActive），
    // 无需手动 FocusRequester / rotaryScrollable。控制页（第 1 页）仍是 ScalingLazyColumn，
    // 保留手动焦点跟随。
    val conversationListState = androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState()
    val controlListState = rememberScalingLazyListState()
    val controlRotaryFocus = remember { FocusRequester() }

    // 表冠焦点跟随当前页：会话页由 TLC 内部按 hierarchy active 自动接管；
    // 控制页沿用手动 FocusRequester，仅在其可见时请求焦点。
    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage == 1) controlRotaryFocus.requestFocus()
    }

    Box(modifier.fillMaxSize()) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
            when (page) {
                0 -> ConversationPage(
                    state = state,
                    task = task,
                    actions = actions,
                    listState = conversationListState,
                )
                1 -> ControlPage(
                    state = state,
                    task = task,
                    actions = actions,
                    listState = controlListState,
                    rotaryFocus = controlRotaryFocus
                )
            }
        }

        // 全屏异步加载态：不透明背景盖住会话内容区，在分页条 / 输入条之前绘制（被其覆盖）。
        // historyRefreshing = 手动「同步对话」进行一次云端快照对齐，必须点亮遮罩——否则用户
        // 点了同步却看不到反馈。首次空历史加载(historyLoading)也走这个全屏遮罩。
        // 遮罩由单一加载状态驱动：快照返回即熄灭，不会出现「动画结束但内容仍在变化」。
        if ((state.historyLoading && state.history.isEmpty()) || state.historyRefreshing) {
            FullScreenLoadingOverlay(
                state.historyProgress, state.syncTurnsDone, state.syncTurnsTotal,
                modifier = Modifier.fillMaxSize())
        }
        // 进入会话首轮异步态：与全屏同款微光 + 变形圆环，但半透明压暗透出对话内容，并消费触摸不穿透。
        // incrementalSyncing 仅由进入会话首轮点亮、快照返回即熄灭；与 historyRefreshing 解耦，
        // 手动同步期间不显示，避免两个遮罩叠在一起。
        if (state.incrementalSyncing && !state.history.isEmpty() && !state.historyRefreshing) {
            IncrementalSyncOverlay(
                state.historyProgress, state.syncTurnsDone, state.syncTurnsTotal,
                modifier = Modifier.fillMaxSize())
        }

        // 官方 M3 分页条：随当前页高亮，圆/方屏通用。贴屏幕底缘正中（输入条下方）。
        HorizontalPageIndicator(
            pagerState = pagerState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = PagerIndicatorBottomInset),
            selectedColor = PageIndicatorDefaults.selectedColor,
            unselectedColor = PageIndicatorDefaults.unselectedColor,
            backgroundColor = PageIndicatorDefaults.backgroundColor,
        )

        // 底部输入条：最后绘制，处于最上层，加载动画不会遮挡它。
        InputBar(
            onModelClick = actions::openModelPicker,
            onOpenInput = { actions.openCompose(task.id) },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = ChatControlsBottomInset),
            enabled = !state.busy && (task.status != TaskStatus.WORKING || state.history.isNotEmpty())
        )
    }
}

/** 第 0 页：会话消息流（含「思考」过程）、askuser 应答、跳到最新、全屏加载占位。 */
@Composable
private fun ConversationPage(
    state: com.Nevkythera.NevBuddyWear.vm.UiState,
    task: com.Nevkythera.NevBuddyWear.data.Task,
    actions: AppViewModel,
    listState: androidx.wear.compose.foundation.lazy.TransformingLazyColumnState,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val ask = task.ask?.takeIf { task.status == TaskStatus.BLOCKED }
    val loadingEmptyHistory = state.historyLoading && state.history.isEmpty()
    val waitingForFirstMessage = state.history.isEmpty() && task.status == TaskStatus.WORKING
    // 对话流折叠：把消息投影成渲染项（整轮折叠 / 只折思考与工具），全局设置生效。
    // 渲染窗口：默认只渲染最近 historyTurns 轮，更早的点「显示更早」逐次展开 extraTurns。
    var extraTurns by remember(state.activeTaskId) { mutableIntStateOf(0) }
    val effectiveTurns = if (state.historyTurns <= 0) 0 else state.historyTurns + extraTurns
    val totalTurns = remember(state.history) { countTimelineTurns(state.history) }
    val hasEarlier = effectiveTurns > 0 && totalTurns > effectiveTurns
    // 实时思考领出：仅整轮折叠 + 开关开启 + 会话执行中才生效，把最新一轮深度思考领出到底部卡片。
    val showLiveThought = state.foldMode == FoldMode.WHOLE && state.liveThought &&
        task.status == TaskStatus.WORKING
    // 「思考中」判定：任务执行中且当前轮最后一条非空消息是深度思考分片。
    // 调工具 / 输出正文 / 轮次结束均为 false。上移到投影前，用于让「最终回答卡」在
    // 思考阶段以空壳显现（承载右下角的形变环指示器），而不是另挂一张占位卡。
    val thinkingNow = remember(state.history, task.status) {
        isThinkingNow(state.history, task.status == TaskStatus.WORKING)
    }
    val timeline = remember(state.history, state.foldMode, effectiveTurns, showLiveThought, thinkingNow) {
        projectTimeline(
            state.history, state.foldMode, recentTurns = effectiveTurns,
            liveThought = showLiveThought,
            thinking = thinkingNow,
        )
    }
    // 渲染窗口诊断：定位「设了 2 轮却显示几十轮」。record 到同步诊断日志，随会话切换/窗口变化刷新。
    androidx.compose.runtime.LaunchedEffect(state.activeTaskId, state.historyTurns, extraTurns, effectiveTurns, totalTurns, timeline.size) {
        com.Nevkythera.NevBuddyWear.data.SyncDiagnostics.log(
            "render",
            "会话页 conv=${state.activeTaskId} historyTurns=${state.historyTurns} extraTurns=$extraTurns " +
                "effectiveTurns=$effectiveTurns totalTurns=$totalTurns timeline=${timeline.size} hasEarlier=$hasEarlier"
        )
    }
    // 当前执行轮的步骤组：会话 WORKING 时 timeline 里最后一组 Steps 就是正在产出的那轮。
    // 只给它补异步加载微光；历史已完成轮不传 executing，不会跟着闪。
    val activeStepsKey = remember(timeline, task.status) {
        if (task.status == TaskStatus.WORKING) {
            timeline.lastOrNull { it is ChatItem.Steps }?.key
        } else null
    }
    // 当前执行轮的最终回答卡 key。思考阶段投影会为当前轮注入一张空的最终回答卡，
    // 正文落地后同一张卡换成正文（两者共用轮级 key：msg:{turn}:final）。
    // 执行中不显示积分（连扫光占位都不渲染）；任务完成后 key 变 null，积分随 credits 结算自然显现。
    // 用当前轮号精确匹配，避免当前轮尚无 final 卡时误取到历史轮的卡、把历史积分藏掉。
    val activeFinalAnswerKey = remember(timeline, totalTurns, task.status) {
        if (task.status == TaskStatus.WORKING && totalTurns > 0) {
            val key = "msg:${totalTurns - 1}:final"
            if (timeline.any { it.key == key }) key else null
        } else null
    }
    // 会话页内 LATEST_MESSAGE 之前的 item 数（header/sync/error/actions/artifacts/workspace 已移至第 1 页）。
    // 折叠后条目数以 timeline 为准（投影会把一轮里的多个步骤收成一个）。
    // LATEST_MESSAGE 的真实索引 = 「显示更早」入口(0/1) + timeline 项 + ASK_CARD(0/1)。
    // 旧版漏算 ASK_CARD，ask 出现时 scrollToItem 会少滚一格、定位偏移。
    val conversationEndIndex =
        (if (loadingEmptyHistory || waitingForFirstMessage) 1 else timeline.size) +
        (if (hasEarlier) 1 else 0) + // 「显示更早」入口占一个 item
        (if (ask != null) 1 else 0)  // 提问卡占一个 item
    // 迁移后会话页末项就是 LATEST_MESSAGE（停止/产物/工作区卡片已移到第 1 页），
    // 不再需要旧版「把末尾锚点顶到距底 reserve、给后面的卡片腾位置」的推算：
    // 滚到物理底部（canScrollForward == false）即视为「在最新」，与容器锚点/缩放无关。
    val atLatest by remember(listState) {
        derivedStateOf { !listState.canScrollForward }
    }
    // 自动跟随开关——关键：只降不升。
    // 进入会话时默认 true（首帧能滚到最新）；用户一旦主动滚动（触摸/fling/表冠）就永久关闭，
    // 之后只由「明确的用户意图」重新打开：点「跳到最新」、或自己发出新消息。
    // 绝不在「滚动停止」时按 canScrollForward 恢复——TransformingLazyColumn 的 item 高度随
    // 滚动形变，滚动刚停那一帧 canScrollForward 尚未稳定，误判为「已在底部」就会把跟随设回
    // true；随后 watcher 每 3 秒整份替换 history / 流式文本增长都会重启滚动 effect，把列表
    // 猛拽一下——这正是「每滚一轮位移一下」的根因。跟随关掉后，任何后台刷新都不会再动列表。
    var followLatest by remember { mutableStateOf(true) }
    val scrollTracker = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // 用户一开始滚动（触摸/fling）就关闭跟随，且不再自动恢复。
                if (available.y != 0f) followLatest = false
                return Offset.Zero
            }
        }
    }
    suspend fun scrollToLatest() {
        // 已在底部就不再滚：scrollToItem 即便目标不变也可能触发一次布局跳动，
        // 叠在形变高度上就是肉眼可见的"位移一下"。
        if (atLatest) return
        // 滚到列表末项（LATEST_MESSAGE）并贴合物理底部。底部留白由
        // contentPadding.bottom = ChatConversationBottomInset 提供，保证末条消息完整显示在
        // 输入条与分页条上方。
        listState.scrollToItem(conversationEndIndex)
    }
    val hasConversation = state.history.isNotEmpty() || ask != null
    // 仅在「跟随开启」时滚到最新。跟随关闭时，history 刷新 / 流式增长都不会触发滚动。
    // 依赖 conversationEndIndex 而非 history.lastOrNull()：后者是 data class，credits/pending
    // 字段每次 watcher 刷新都会产生新对象，导致 effect 无谓重启（虽然有关闭判定，但减少抖动）。
    LaunchedEffect(conversationEndIndex, ask != null, state.foldMode, state.collapseSteps) {
        if (hasConversation && followLatest) scrollToLatest()
    }
    // 唯一能「重新打开」跟随的自动场景：用户自己发出新消息（轮次增加）。
    // 进入会话首帧 history 从空加载也会走这里（totalTurns 0→N），此时本就跟随，无副作用。
    // 流式输出在同一轮内不增加轮次，不会误开——用户看历史时新分片到达仍保持关闭。
    var lastTurns by remember { mutableIntStateOf(totalTurns) }
    LaunchedEffect(totalTurns) {
        if (totalTurns > lastTurns) {
            followLatest = true
            scrollToLatest()
        }
        lastTurns = totalTurns
    }

    // 逐 item 形变：官方 TransformingLazyColumn 的「近大远小/边缘淡出」由每个 item 自己套
    // transformedHeight + SurfaceTransformation 实现。平铺开关开启时关闭形变。
    val itemTransformEnabled = chatItemTransformationEnabled()
    val transformSpec = rememberChatTransformationSpec()
    ScreenScaffold(
        scrollState = listState,
        modifier = modifier,
        scrollIndicator = { ShapeAwareScrollIndicator(listState) },
        timeText = { ShapeAwareTimeText() }
    ) { padding ->
        // 官方 TransformingLazyColumn：表冠由容器内置（requestFocusOnHierarchyActive），
        // 无需手动 FocusRequester / rotaryScrollable。这里仅保留 NestedScrollConnection
        // 追踪「手动上滑暂停跟随」，以及 onPreRotaryScrollEvent 感知表冠开始滚动。
        TransformingLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().nestedScroll(scrollTracker)
                .onPreRotaryScrollEvent {
                    followLatest = false // 表冠滚动即关闭跟随，不再自动恢复
                    false // 不消费，交由 TLC 内置 rotaryScrollable 处理
                },
            verticalArrangement = Arrangement.spacedBy(6.dp),
            // 完全照搬官方 padding（圆屏边缘 + TimeText 顶部预留）；底部浮层输入条/分页条
            // 用 bottomAtLeast 抬到足够高度，取「官方底部预留」与「浮层占用」较大值，不双重叠加。
            contentPadding = padding.bottomAtLeast(ChatConversationBottomInset)
        ) {
            // 对话消息（加载态由外层全屏覆盖层呈现，这里只留一个占位以维持索引）。
            // 等待首条消息阶段不再挂任何单独卡片——思考状态由最终回答卡（带积分的总结卡）
            // 内的形变环指示器承载，正文落地后同一张卡换内容，不额外出现占位卡。
            if (loadingEmptyHistory || waitingForFirstMessage) {
                item(key = "loading-placeholder") { Spacer(Modifier.height(1.dp)) }
            } else {
                // 渲染窗口之外的更早历史：点一次再多展开一页（每次 +historyTurns 轮）。
                if (hasEarlier) {
                    item(key = "show-earlier") {
                        ChatItemSurface(transformSpec, itemTransformEnabled) {
                            FilledTonalButton(
                                onClick = { extraTurns += state.historyTurns.coerceAtLeast(1) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(s.showEarlier, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }
                }
                // 思考分片点击进入独立详情页：历史分片传快照文本（live=false），
                // 实时思考传所属轮次（live=true，详情页跟随 history 动态输出）。
                val openHistoryThought: (String) -> Unit = { thoughtText ->
                    actions.openThoughtDetail(task.id, thoughtText, live = false)
                }
                items(timeline, key = { it.key }) { item ->
                    ChatItemSurface(transformSpec, itemTransformEnabled) {
                        when (item) {
                            is ChatItem.Single -> MessageBubble(
                                item.message,
                                showThoughts = state.showThoughts,
                                // 当前执行轮的最终回答不显示积分（连占位都不渲染）；执行完成后自然显现。
                                showCredits = item.finalAnswer && item.key != activeFinalAnswerKey,
                                // 思考中：只在当前轮的最终回答卡片（带积分的总结卡）右下角显示形变环；
                                // 调用工具 / 输出正文时 thinkingNow=false，历史轮也不显示。
                                thinking = thinkingNow && item.key == activeFinalAnswerKey,
                                onOpenThought = openHistoryThought,
                            )
                            is ChatItem.Steps -> {
                                val expanded = state.stepsExpanded[item.key] ?: !state.collapseSteps
                                StepsGroup(
                                    steps = item.steps,
                                    expanded = expanded,
                                    showThoughts = state.showThoughts,
                                    groupKey = item.key,
                                    executing = item.key == activeStepsKey,
                                    onToggle = { actions.toggleSteps(item.key, !expanded) },
                                    onOpenThought = openHistoryThought,
                                    // 顶部「展开更早的 N 个步骤」→ 跳全过程独立页，整页展示该组完整步骤。
                                    onOpenAll = { actions.openStepsDetail(task.id, item.turn, item.ordinal) },
                                )
                            }
                            // 从折叠组领出的最新一轮实时思考：作为 timeline 末项出现在页面最底部。
                            is ChatItem.LiveThought -> LiveThoughtCard(
                                item.text,
                                onClick = { actions.openThoughtDetail(task.id, item.text, live = true, turn = item.turn) }
                            )
                        }
                    }
                }
            }
            if (ask != null) {
                item(key = ASK_CARD) {
                    ChatItemSurface(transformSpec, itemTransformEnabled) {
                        AskCard(ask, state.busy) { picks -> actions.answerAsk(ask, picks) }
                    }
                }
            }
            item(key = LATEST_MESSAGE) { Spacer(Modifier.height(1.dp)) }
        }
        if (hasConversation && !atLatest) {
            FilledTonalIconButton(onClick = {
                followLatest = true
                scope.launch { scrollToLatest() }
            }, modifier = Modifier.align(Alignment.BottomEnd)
                .padding(end = 15.dp, bottom = ChatControlsBottomInset + 62.dp)
                .size(32.dp)) {
                Icon(Icons.Rounded.ArrowDownward, contentDescription = s.jumpToLatest, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** 第 1 页：把占用显示空间大的控制卡片集中到一个滚动容器，按标题→同步→产物→工作区→停止排序。 */
@Composable
private fun ControlPage(
    state: com.Nevkythera.NevBuddyWear.vm.UiState,
    task: com.Nevkythera.NevBuddyWear.data.Task,
    actions: AppViewModel,
    listState: ScalingLazyListState,
    rotaryFocus: FocusRequester,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val haptic = rememberClickHaptic()
    val copy = com.Nevkythera.NevBuddyWear.presentation.rememberCopyText()
    var artifactsExpanded by rememberSaveable { mutableStateOf(false) }
    // 「同步会话」二次确认：强制重连会中断当前流并重放历史，需用户显式确认。
    var confirmReconnect by remember { mutableStateOf(false) }

    ScreenScaffold(
        scrollState = listState,
        modifier = modifier,
        scrollIndicator = { ShapeAwareScrollIndicator(listState) },
        timeText = { ShapeAwareTimeText() }
    ) { padding ->
        ShapeAwareScalingLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize()
                .rotaryScrollable(RotaryScrollableDefaults.behavior(listState), rotaryFocus),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            // 完全照搬官方 padding；底部浮层用 bottomAtLeast 取较大值，避免与官方底部预留双重叠加。
            contentPadding = padding.bottomAtLeast(ChatBottomInset)
        ) {
            // 1) 对话标题（含状态）
            item(key = "header") {
                TitleCard(
                    onClick = { haptic(); actions.openRenameSession(task.id, task.title) },
                    onLongClick = { copy(task.title) },
                    onLongClickLabel = s.copyTextLabel,
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (task.status == TaskStatus.WORKING) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                when (task.status) {
                                    TaskStatus.WORKING -> s.statusThinking
                                    else -> statusLabelOf(task.status)
                                },
                                maxLines = 1
                            )
                        }
                    },
                    subtitle = {
                        Text(
                            task.title,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 2) 错误提示（条件）。僵死态用本地化文案，明确告诉用户是服务端不响应，
            //    并提供「重试 / 新建会话」的处置方向（重试按钮在下方 actions 区）。
            task.error?.let { err ->
                item(key = "error") {
                    Card(
                        onClick = {},
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    ) {
                        Text(
                            err,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            // 3) 同步会话：失败重试 + 增量同步（执行中隐藏，避免打断实时流）
            if (state.historySyncFailed) item(key = "history-sync") {
                FilledTonalButton(onClick = actions::retryHistory, modifier = Modifier.fillMaxWidth(),
                    label = { Text(s.historyUnavailable) }, secondaryLabel = { Text(s.retry) })
            }
            // 强制重连会中断当前流、完整回放历史，点击先弹二次确认。
            item(key = "sync-history") {
                FilledTonalButton(
                    onClick = { haptic(); confirmReconnect = true },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(s.syncHistory) }
                )
            }

            // 4) 产物
            val artifactFiles = task.result?.files.orEmpty()
            if (artifactFiles.isNotEmpty()) {
                item(key = "artifacts-header") {
                    FilledTonalButton(
                        onClick = {
                            haptic()
                            artifactsExpanded = !artifactsExpanded
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.cloudArtifacts + " · " + artifactFiles.size, modifier = Modifier.weight(1f))
                        Icon(if (artifactsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
                if (artifactsExpanded) {
                    items(artifactFiles, key = { "artifact:" + it.uri }) { file ->
                        ArtifactRow(actions, task.id, file,
                            state.artifactPreviews[com.Nevkythera.NevBuddyWear.vm.artifactPreviewKey(task.id, file.uri)],
                            Modifier.fillMaxWidth(),
                            )
                    }
                }
            }

            // 5) 工作区
            item(key = "browse-workspace") {
                FilledTonalButton(
                    onClick = {
                        haptic()
                        actions.openWorkspaceBrowser()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(s.browseWorkspace, maxLines = 1)
                }
            }

            // 6) 停止 / 重试
            item(key = "actions") {
                when (task.status) {
                    TaskStatus.WORKING, TaskStatus.BLOCKED -> {
                        FilledTonalButton(
                            onClick = {
                                haptic()
                                actions.stopActiveTask()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = androidx.wear.compose.material3.ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        ) {
                            Icon(
                                Icons.Rounded.Stop,
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.IconSize)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(s.stop, maxLines = 1)
                        }
                    }

                    TaskStatus.FAILED -> {
                        Button(
                            onClick = {
                                haptic()
                                actions.retryActiveTask()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(s.retry, maxLines = 1)
                        }
                    }

                    else -> Unit
                }
            }
        }
    }

    // 二次确认：强制重连云端会话（关旧连接 → session/load 完整回放）。
    if (confirmReconnect) {
        AlertDialog(
            visible = true,
            onDismissRequest = { confirmReconnect = false },
            confirmButton = {
                AlertDialogDefaults.ConfirmButton(onClick = {
                    confirmReconnect = false
                    haptic()
                    actions.pullRefreshHistory()
                })
            },
            dismissButton = {
                AlertDialogDefaults.DismissButton(onClick = { confirmReconnect = false })
            },
            title = { Text(s.confirmReconnectSession) },
            text = { Text(s.confirmReconnectHint) },
        )
    }
}

/**
 * 单个会话异步加载态（照搬 Neva 的微光 + 定制变形圆环）：
 * - 300ms 淡入；不透明背景盖住会话内容区，整屏铺 nevaShimmer 微光（全局时钟同步）；
 * - 圆心是 Neva 定制变形圆环（MorphingRingIndicator，直径 33.dp，较原项目放大 1/2、描边同比加粗）；
 * - 圆环下方叠 CloudBuddy 语义的「已收到 N 条」进度——API(session/load) 不下发总数，
 *   故与 CloudBuddy 一致只报已收到条数，不显示分母。
 * 该层在分页宿主的绘制顺序中位于输入条 / 分页条之下，不会遮挡前端按钮。
 */
/**
 * 异步加载遮罩（唯一实现）：两种触发场景（空历史全屏 / 增量同步）共用同一套半透明样式——
 * 半透明黑底压暗（透出下方内容）、整屏 nevaShimmer 微光 + 变形圆环、白色文字；
 * 通过 pointerInput 在所有 pass 上 consume，阻止 Pager 横滑与列表滚动穿透。
 *
 * @param idleText 未收到消息时的提示文案（全屏「正在载入历史记录」/ 增量「正在同步会话」）。
 */
@Composable
private fun LoadingOverlay(
    received: Int,
    syncedTurns: Int,
    totalTurns: Int,
    idleText: String,
    modifier: Modifier = Modifier,
) {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(idleText) { alpha.animateTo(1f, animationSpec = tween(300)) }
    Box(
        modifier = modifier
            .alpha(alpha.value)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    }
                }
            }
            .background(Color.Black.copy(alpha = 0.6f))
            .nevaShimmer(shape = RectangleShape),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            MorphingRingIndicator(color = MaterialTheme.colorScheme.primary, diameter = 33.dp)
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (received > 0) "已收到 $received 条" else idleText,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White
            )
            Text(
                text = if (totalTurns > syncedTurns) "已同步 $syncedTurns / $totalTurns 轮"
                       else "已同步 $syncedTurns 轮",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.8f),
            )
        }
    }
}

/** 空历史首次加载 / 手动同步：半透明遮罩，样式与 [IncrementalSyncOverlay] 一致。 */
@Composable
private fun FullScreenLoadingOverlay(
    received: Int,
    syncedTurns: Int,
    totalTurns: Int,
    modifier: Modifier = Modifier,
) = LoadingOverlay(received, syncedTurns, totalTurns, "正在载入历史记录", modifier)

/** 进入会话首轮增量同步：半透明遮罩，样式与 [FullScreenLoadingOverlay] 一致。 */
@Composable
private fun IncrementalSyncOverlay(
    received: Int,
    syncedTurns: Int,
    totalTurns: Int,
    modifier: Modifier = Modifier,
) = LoadingOverlay(received, syncedTurns, totalTurns, "正在同步会话", modifier)

@Composable
internal fun NewChatScreen(actions: AppViewModel, modifier: Modifier = Modifier) {
    val state by actions.ui.collectAsState()
    val s = LocalStrings.current
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val projectName = state.pendingProjectName
                ListHeader { Text(if (projectName.isNullOrBlank()) s.newChat else projectName) }
                Text(
                    if (projectName.isNullOrBlank()) s.startChat else s.projectSendHint,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        InputBar(
            onModelClick = actions::openModelPicker,
            onOpenInput = { actions.openCompose(null) },
            modifier = Modifier.padding(bottom = ChatControlsBottomInset),
            enabled = !state.busy
        )
    }
}
