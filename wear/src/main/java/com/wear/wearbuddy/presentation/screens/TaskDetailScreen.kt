package com.wear.wearbuddy.presentation.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wear.wearbuddy.presentation.components.ShapeAwareScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onPreRotaryScrollEvent
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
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
import com.wear.wearbuddy.data.ChatItem
import com.wear.wearbuddy.data.TaskStatus
import com.wear.wearbuddy.data.projectTimeline
import com.wear.wearbuddy.data.countTimelineTurns
import com.wear.wearbuddy.presentation.StepsGroup
import com.wear.wearbuddy.presentation.components.MorphingRingIndicator
import com.wear.wearbuddy.presentation.components.ShapeAwareScrollIndicator
import com.wear.wearbuddy.presentation.components.ShapeAwareTimeText
import com.wear.wearbuddy.presentation.components.nevaShimmer
import com.wear.wearbuddy.presentation.components.nevaShimmerBehindContent
import com.wear.wearbuddy.presentation.InputBar
import com.wear.wearbuddy.presentation.LocalStrings
import com.wear.wearbuddy.presentation.MessageBubble
import com.wear.wearbuddy.presentation.rememberClickHaptic
import com.wear.wearbuddy.presentation.statusLabelOf
import com.wear.wearbuddy.vm.AppViewModel
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

private val ChatControlsBottomInset = 22.dp
private val ChatTopInset = 26.dp
private val ChatBottomInset = ChatControlsBottomInset + 58.dp
/** 分页条落在输入条上方（输入条约 48.dp 高 + 22.dp 底距） */
private val PagerIndicatorBottomInset = ChatControlsBottomInset + 54.dp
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
internal fun TaskDetailContent(state: com.wear.wearbuddy.vm.UiState, actions: AppViewModel, modifier: Modifier = Modifier) {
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
    state: com.wear.wearbuddy.vm.UiState,
    task: com.wear.wearbuddy.data.Task,
    actions: AppViewModel,
    modifier: Modifier
) {
    val pagerState = rememberPagerState(initialPage = 0) { TASK_DETAIL_PAGE_COUNT }
    val conversationListState = rememberScalingLazyListState()
    val controlListState = rememberScalingLazyListState()
    val conversationRotaryFocus = remember { FocusRequester() }
    val controlRotaryFocus = remember { FocusRequester() }

    // 表冠焦点跟随当前页：只让可见页接管 rotary 滚动。
    LaunchedEffect(pagerState.currentPage) {
        when (pagerState.currentPage) {
            0 -> conversationRotaryFocus.requestFocus()
            1 -> controlRotaryFocus.requestFocus()
        }
    }

    Box(modifier.fillMaxSize()) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
            when (page) {
                0 -> ConversationPage(
                    state = state,
                    task = task,
                    actions = actions,
                    listState = conversationListState,
                    rotaryFocus = conversationRotaryFocus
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

        // 官方 M3 分页条：随当前页高亮，圆/方屏通用。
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
    state: com.wear.wearbuddy.vm.UiState,
    task: com.wear.wearbuddy.data.Task,
    actions: AppViewModel,
    listState: ScalingLazyListState,
    rotaryFocus: FocusRequester,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val ask = task.ask?.takeIf { task.status == TaskStatus.BLOCKED }
    val loadingEmptyHistory = state.historyLoading && state.history.isEmpty()
    val waitingForFirstMessage = state.history.isEmpty() && task.status == TaskStatus.WORKING
    val showPendingReply = state.historyBusy && !loadingEmptyHistory && !waitingForFirstMessage
    // 对话流折叠：把消息投影成渲染项（整轮折叠 / 只折思考与工具），全局设置生效。
    // 渲染窗口：默认只渲染最近 historyTurns 轮，更早的点「显示更早」逐次展开 extraTurns。
    var extraTurns by remember(state.activeTaskId) { mutableIntStateOf(0) }
    val effectiveTurns = if (state.historyTurns <= 0) 0 else state.historyTurns + extraTurns
    val totalTurns = remember(state.history) { countTimelineTurns(state.history) }
    val hasEarlier = effectiveTurns > 0 && totalTurns > effectiveTurns
    val timeline = remember(state.history, state.foldMode, effectiveTurns) {
        projectTimeline(state.history, state.foldMode, recentTurns = effectiveTurns)
    }
    // 渲染窗口诊断：定位「设了 2 轮却显示几十轮」。record 到同步诊断日志，随会话切换/窗口变化刷新。
    androidx.compose.runtime.LaunchedEffect(state.activeTaskId, state.historyTurns, extraTurns, effectiveTurns, totalTurns, timeline.size) {
        com.wear.wearbuddy.data.SyncDiagnostics.log(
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
    // 会话页内 LATEST_MESSAGE 之前的 item 数（header/sync/error/actions/artifacts/workspace 已移至第 1 页）。
    // 折叠后条目数以 timeline 为准（投影会把一轮里的多个步骤收成一个）。
    val conversationEndIndex =
        (if (loadingEmptyHistory || waitingForFirstMessage) 1 else timeline.size) +
            (if (showPendingReply) 1 else 0) +
            (if (hasEarlier) 1 else 0) // 「显示更早」入口占一个 item
    val latestKey = if (ask == null) LATEST_MESSAGE else ASK_CARD
    val reserve = with(LocalDensity.current) { (ChatTopInset + ChatBottomInset).roundToPx() }
    val tolerance = with(LocalDensity.current) { 18.dp.roundToPx() }
    val atLatest by remember(listState, latestKey, reserve, tolerance) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val row = layout.visibleItemsInfo.firstOrNull { it.key == latestKey }
            val target = (layout.viewportSize.height - reserve).coerceAtLeast(0)
            row != null && when {
                latestKey == ASK_CARD -> row.offset in -tolerance..tolerance
                !listState.canScrollBackward -> row.offset <= target + tolerance
                else -> row.offset in (target - tolerance)..(target + tolerance)
            }
        }
    }
    val latestVisible by rememberUpdatedState(atLatest)
    var followLatest by remember { mutableStateOf(true) }
    var rotaryScrolling by remember { mutableStateOf(false) }
    val scrollTracker = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) followLatest = false
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && consumed.y != 0f) followLatest = latestVisible
                return Offset.Zero
            }
        }
    }
    suspend fun scrollToLatest() {
        val height = snapshotFlow { listState.layoutInfo.viewportSize.height }.first { it > 0 }
        val offset = if (ask != null) 0 else -(height - reserve).coerceAtLeast(0)
        listState.scrollToItem(conversationEndIndex, offset)
    }
    val hasConversation = state.history.isNotEmpty() || ask != null
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling && rotaryScrolling) {
                rotaryScrolling = false
                followLatest = latestVisible
            }
        }
    }
    LaunchedEffect(conversationEndIndex, state.history.lastOrNull(), ask, reserve, state.foldMode, state.collapseSteps) {
        if (hasConversation && followLatest) scrollToLatest()
    }

    ScreenScaffold(
        scrollState = listState,
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
        scrollIndicator = { ShapeAwareScrollIndicator(listState) },
        timeText = { ShapeAwareTimeText() }
    ) {
        ShapeAwareScalingLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().nestedScroll(scrollTracker)
                .onPreRotaryScrollEvent {
                    rotaryScrolling = true
                    followLatest = false
                    false
                }
                .rotaryScrollable(RotaryScrollableDefaults.behavior(listState), rotaryFocus),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = ChatTopInset,
                bottom = ChatBottomInset
            )
        ) {
            // 对话消息（加载态由外层全屏覆盖层呈现，这里只留一个占位以维持索引）
            if (loadingEmptyHistory) {
                item(key = "loading-placeholder") { Spacer(Modifier.height(1.dp)) }
            } else if (waitingForFirstMessage) {
                // 正在执行中（等待首条消息）：卡片铺 Neva 微光，亮带在内容之下、不铺灰底。
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .nevaShimmerBehindContent(RoundedCornerShape(16.dp))
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            s.statusThinking + "…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            } else {
                // 渲染窗口之外的更早历史：点一次再多展开一页（每次 +historyTurns 轮）。
                if (hasEarlier) {
                    item(key = "show-earlier") {
                        FilledTonalButton(
                            onClick = { extraTurns += state.historyTurns.coerceAtLeast(1) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(s.showEarlier, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
                items(timeline, key = { it.key }) { item ->
                    when (item) {
                        is ChatItem.Single -> MessageBubble(
                            item.message,
                            showThoughts = state.showThoughts,
                        )
                        is ChatItem.Steps -> {
                            val expanded = state.stepsExpanded[item.key] ?: !state.collapseSteps
                            StepsGroup(
                                steps = item.steps,
                                expanded = expanded,
                                showThoughts = state.showThoughts,
                                groupKey = item.key,
                                executing = item.key == activeStepsKey,
                                onToggle = { actions.toggleSteps(item.key, !expanded) }
                            )
                        }
                    }
                }
                // 追问等待云端回复：正在执行中的卡片，铺 Neva 微光（亮带在内容之下）。
                if (showPendingReply) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .nevaShimmerBehindContent(RoundedCornerShape(16.dp))
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    s.statusThinking,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            if (ask != null) {
                item(key = ASK_CARD) {
                    AskCard(ask, state.busy) { picks -> actions.answerAsk(ask, picks) }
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
    state: com.wear.wearbuddy.vm.UiState,
    task: com.wear.wearbuddy.data.Task,
    actions: AppViewModel,
    listState: ScalingLazyListState,
    rotaryFocus: FocusRequester,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val haptic = rememberClickHaptic()
    val copy = com.wear.wearbuddy.presentation.rememberCopyText()
    var artifactsExpanded by rememberSaveable { mutableStateOf(false) }

    ScreenScaffold(
        scrollState = listState,
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
        scrollIndicator = { ShapeAwareScrollIndicator(listState) },
        timeText = { ShapeAwareTimeText() }
    ) {
        ShapeAwareScalingLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize()
                .rotaryScrollable(RotaryScrollableDefaults.behavior(listState), rotaryFocus),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = ChatTopInset,
                bottom = ChatBottomInset
            )
        ) {
            // 1) 对话标题（含状态）
            item(key = "header") {
                TitleCard(
                    onClick = {},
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

            // 2) 错误提示（条件）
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
                        Text(err, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // 3) 同步会话：失败重试 + 增量同步（执行中隐藏，避免打断实时流）
            if (state.historySyncFailed) item(key = "history-sync") {
                FilledTonalButton(onClick = actions::retryHistory, modifier = Modifier.fillMaxWidth(),
                    label = { Text(s.historyUnavailable) }, secondaryLabel = { Text(s.retry) })
            }
            // 执行中也显示：增量拉取先走会话详情接口刷新权威状态（不重建连接、不打断输出），
            // 因此执行中同步能拉到 WORKING/ask 等最新状态，无需再隐藏。
            item(key = "sync-history") {
                FilledTonalButton(
                    onClick = actions::pullRefreshHistory,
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
                            state.artifactPreviews[com.wear.wearbuddy.vm.artifactPreviewKey(task.id, file.uri)],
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
}

/**
 * 单个会话异步加载态（照搬 Neva 的微光 + 定制变形圆环）：
 * - 300ms 淡入；不透明背景盖住会话内容区，整屏铺 nevaShimmer 微光（全局时钟同步）；
 * - 圆心是 Neva 定制变形圆环（MorphingRingIndicator，直径 22.dp 跟随原项目指示器）；
 * - 圆环下方叠 CloudBuddy 语义的「已收到 N 条」进度——API(session/load) 不下发总数，
 *   故与 CloudBuddy 一致只报已收到条数，不显示分母。
 * 该层在分页宿主的绘制顺序中位于输入条 / 分页条之下，不会遮挡前端按钮。
 */
@Composable
private fun FullScreenLoadingOverlay(
    received: Int,
    syncedTurns: Int,
    totalTurns: Int,
    modifier: Modifier = Modifier,
) {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) { alpha.animateTo(1f, animationSpec = tween(300)) }
    Box(
        modifier = modifier
            .alpha(alpha.value)
            // 全量遮罩消费全部触摸：加载期间底下 Pager 横滑 / 列表滚动不穿透。
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    }
                }
            }
            .background(MaterialTheme.colorScheme.background)
            .nevaShimmer(shape = RectangleShape),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            MorphingRingIndicator(color = MaterialTheme.colorScheme.primary, diameter = 22.dp)
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (received > 0) "已收到 $received 条" else "正在载入历史记录",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SyncTurnsLine(syncedTurns, totalTurns)
        }
    }
}

/** 「已同步 X / Y 轮」第二行：全局累计条数下方。Y=0 时只显示 X。 */
@Composable
private fun SyncTurnsLine(syncedTurns: Int, totalTurns: Int) {
    if (syncedTurns <= 0 && totalTurns <= 0) return
    val text = if (totalTurns > syncedTurns) "已同步 $syncedTurns / $totalTurns 轮"
               else "已同步 $syncedTurns 轮"
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * 增量同步半透明遮罩（与 [FullScreenLoadingOverlay] 同款异步动画）：
 * - 半透明黑色压暗（可透出下方对话内容），整屏铺 nevaShimmer 微光 + 变形圆环；
 * - 通过 pointerInput 拦截并消费所有触摸（按下 / 移动 / 抬起），阻止 Pager 横滑与列表滚动穿透；
 * - 绘制顺序在第 0 页会话之上、分页条 / 输入条之下，前端按钮仍可点。
 */
@Composable
private fun IncrementalSyncOverlay(
    received: Int,
    syncedTurns: Int,
    totalTurns: Int,
    modifier: Modifier = Modifier,
) {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) { alpha.animateTo(1f, animationSpec = tween(300)) }
    Box(
        modifier = modifier
            .alpha(alpha.value)
            // 消费全部触摸事件：遮罩激活期间底下对话不可滚动 / 不可点，且触摸不穿透。
            // 用 awaitPointerEventScope 在所有 pass 上 consume，彻底阻断 Pager/列表的命中。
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
            MorphingRingIndicator(color = MaterialTheme.colorScheme.primary, diameter = 22.dp)
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (received > 0) "已收到 $received 条" else "正在同步会话",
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

@Composable
internal fun NewChatScreen(actions: AppViewModel, modifier: Modifier = Modifier) {
    val state by actions.ui.collectAsState()
    val s = LocalStrings.current
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ListHeader { Text(s.newChat) }
                Text(s.startChat, style = MaterialTheme.typography.bodySmall)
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
