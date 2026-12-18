package com.Nevkythera.NevBuddyWear.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.clip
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.rotary.onPreRotaryScrollEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.Nevkythera.NevBuddyWear.data.ChatMessage
import com.Nevkythera.NevBuddyWear.data.ChatRole
import com.Nevkythera.NevBuddyWear.data.stepsOfTurn
import com.Nevkythera.NevBuddyWear.presentation.ChatShapes
import com.Nevkythera.NevBuddyWear.presentation.LocalStrings
import com.Nevkythera.NevBuddyWear.presentation.plus
import com.Nevkythera.NevBuddyWear.presentation.components.MarkdownText
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScalingLazyColumn
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScrollIndicator
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareTimeText
import com.Nevkythera.NevBuddyWear.presentation.rememberClickHaptic
import com.Nevkythera.NevBuddyWear.presentation.rememberCopyText
import com.Nevkythera.NevBuddyWear.vm.AppViewModel
import com.Nevkythera.NevBuddyWear.vm.Overlay
import kotlinx.coroutines.launch

/**
 * 全过程独立详情页。
 *
 * 从会话折叠组的「展开更早的 N 个步骤」进入，整页铺开该轮该组的完整步骤：
 * - 思考分片显示全文（不同于会话流里的收起入口）；
 * - 工具调用、过程叙述按角色渲染，长按可复制；
 * - 不受会话显示窗口（historyTurns）与实时思考领出的影响——用 stepsOfTurn 从真相源投影。
 *
 * 该轮已执行完，内容为静态快照；文本很长时提供 FAB 一键回底（表冠/触摸滚动到位后自动隐藏）。
 */
@Composable
fun StepsDetailScreen(
    actions: AppViewModel,
    modifier: Modifier = Modifier
) {
    val state by actions.ui.collectAsState()
    val detail = state.overlay as? Overlay.StepsDetail ?: return
    val s = LocalStrings.current
    val copy = rememberCopyText()
    val haptic = rememberClickHaptic()
    val scope = rememberCoroutineScope()

    // 从真相源投影该轮该组的完整步骤（recentTurns=0 / liveThought=false）。
    val steps = remember(state.history, state.foldMode, detail.turn, detail.ordinal) {
        stepsOfTurn(state.history, state.foldMode, detail.turn, detail.ordinal)
    }

    val listState = rememberScalingLazyListState()
    val rotaryFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { rotaryFocus.requestFocus() }

    // 回底 FAB：内容共 (1 header + N 步骤) 项，末尾锚点为 steps.size。
    val atBottom by remember(listState) { derivedStateOf { !listState.canScrollForward } }
    var followBottom by remember { mutableStateOf(true) }
    val scrollTracker = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) followBottom = false
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && consumed.y != 0f) followBottom = atBottom
                return Offset.Zero
            }
        }
    }
    suspend fun scrollToBottom() {
        val last = steps.size.coerceAtLeast(1)
        listState.animateScrollToItem(last)
    }

    ScreenScaffold(
        scrollState = listState,
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
        scrollIndicator = { ShapeAwareScrollIndicator(listState) },
        timeText = { ShapeAwareTimeText() }
    ) { padding ->
        ShapeAwareScalingLazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollTracker)
                .onPreRotaryScrollEvent { followBottom = false; false }
                .rotaryScrollable(RotaryScrollableDefaults.behavior(listState), rotaryFocus),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            // top 用 ScreenScaffold 传入的 padding（含 TimeText 预留），bottom 留给回底 FAB。
            contentPadding = padding + PaddingValues(start = 12.dp, end = 12.dp, bottom = 46.dp)
        ) {
            item(key = "steps-header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Psychology,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        s.stepsDetailTitle + " · ${steps.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalIconButton(
                        onClick = { haptic(); copy(steps.joinToString("\n") { it.text }) },
                        modifier = Modifier.size(30.dp),
                        shapes = IconButtonDefaults.shapes(
                            androidx.compose.foundation.shape.RoundedCornerShape(50)
                        )
                    ) {
                        Icon(
                            Icons.Rounded.ContentCopy,
                            contentDescription = s.copyTextLabel,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
            if (steps.isEmpty()) {
                item(key = "steps-empty") {
                    Text(
                        s.stepsDetailEmpty,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                itemsIndexed(steps, key = { index, _ -> "step:$index" }) { index, step ->
                    FullStepRow(index + 1, step, copy)
                }
            }
        }

        // 未停在底部时显示 FAB，点击恢复跟随并平滑回到底部。
        if (!atBottom && steps.isNotEmpty()) {
            FilledTonalIconButton(
                onClick = {
                    haptic()
                    followBottom = true
                    scope.launch { scrollToBottom() }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp)
                    .size(38.dp),
            ) {
                Icon(
                    Icons.Rounded.KeyboardArrowDown,
                    contentDescription = s.backToBottom,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/** 单个步骤的全文卡片：按角色选图标与正文渲染，长按复制全文。 */
@Composable
private fun FullStepRow(
    index: Int,
    step: ChatMessage,
    copy: (String) -> Unit
) {
    val s = LocalStrings.current
    val (icon, title) = when (step.role) {
        ChatRole.THOUGHT -> Icons.Rounded.Psychology to s.thoughtLabel
        ChatRole.TOOL -> Icons.Rounded.Build to "Tool"
        ChatRole.ASSISTANT -> Icons.Rounded.Chat to "Note"
        else -> Icons.Rounded.Chat to ""
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ChatShapes.card)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = s.copyTextLabel,
                onClick = { copy(step.text) },
                onLongClick = { copy(step.text) },
                onLongClickLabel = s.copyTextLabel
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (title.isEmpty()) "#$index" else "#$index  $title",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(4.dp))
        when (step.role) {
            ChatRole.ASSISTANT -> MarkdownText(step.text.trim())
            ChatRole.TOOL -> {
                val lines = step.text.split('\n', limit = 2)
                Text(
                    lines.firstOrNull().orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                lines.getOrNull(1)?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            else -> Text(
                step.text.trim(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
