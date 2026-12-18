package com.Nevkythera.NevBuddyWear.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.rotary.onPreRotaryScrollEvent
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.Nevkythera.NevBuddyWear.data.TaskStatus
import com.Nevkythera.NevBuddyWear.data.thoughtTextOfTurn
import com.Nevkythera.NevBuddyWear.presentation.ChatShapes
import com.Nevkythera.NevBuddyWear.presentation.LocalStrings
import com.Nevkythera.NevBuddyWear.presentation.plus
import com.Nevkythera.NevBuddyWear.presentation.rememberClickHaptic
import com.Nevkythera.NevBuddyWear.presentation.rememberCopyText
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScalingLazyColumn
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScrollIndicator
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareTimeText
import com.Nevkythera.NevBuddyWear.vm.AppViewModel
import com.Nevkythera.NevBuddyWear.vm.Overlay
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 思考过程独立详情页。
 *
 * 与会话流里「点思考卡片原地展开」不同，这里整页承载一段思考的全文：
 * - 历史分片（live=false）：显示进入时的文本快照，静态全文；
 * - 正在思考（live=true）：跟随 [AppViewModel.ui] 的 history 实时投影最新一轮思考，
 *   文本持续增长（逐字渐显），并在用户跟随底部时自动滚动到末尾；提供 FAB 一键回底。
 *
 * 进入本页时 activeTaskId 仍归属该会话（见 UiState.activeTaskId），history watcher 不停，
 * 故实时思考会继续写入 history，本页随之动态输出。
 */
@Composable
fun ThoughtDetailScreen(
    actions: AppViewModel,
    modifier: Modifier = Modifier
) {
    val state by actions.ui.collectAsState()
    val detail = state.overlay as? Overlay.ThoughtDetail ?: return
    val s = LocalStrings.current
    val copy = rememberCopyText()
    val haptic = rememberClickHaptic()
    val scope = rememberCoroutineScope()

    // 正文：实时思考从 history 投影（turn=-1 即最新一轮）；历史分片用进入时的快照。
    val projected = remember(state.history, detail.turn) {
        if (detail.live) thoughtTextOfTurn(state.history, detail.turn) else ""
    }
    val text = if (detail.live && projected.isNotBlank()) projected else state.thoughtDetailText

    // 该轮是否仍在产出：只有「正在思考」且会话仍 WORKING 时标题显示转圈。
    val streaming = detail.live && state.activeTask?.status == TaskStatus.WORKING

    val listState = rememberScalingLazyListState()
    val rotaryFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { rotaryFocus.requestFocus() }

    // 逐字渐显：head 为「已推进到的字符数」，帧数固定、时长与字数解耦，避免长文本逐帧重排。
    // 只对末尾 fadeWindow 个字符带阶梯 alpha，其余整段 append，Span 数量恒定。
    val fadeWindow = 4
    var head by remember { mutableIntStateOf(0) }
    LaunchedEffect(text) {
        val target = text.length + fadeWindow
        if (target < head) {
            head = target
            return@LaunchedEffect
        }
        val frames = 8
        while (head < target) {
            val step = maxOf(1, (target - head + frames - 1) / frames)
            head = minOf(target, head + step)
            delay(40)
        }
    }

    // 跟随/回底：正文共 2 个 item（header=0, body=1），末尾锚点即 body。
    var followBottom by remember { mutableStateOf(true) }
    val atBottom by remember(listState) { derivedStateOf { !listState.canScrollForward } }
    val latestVisible by rememberUpdatedState(atBottom)

    suspend fun scrollToBottom(animate: Boolean) {
        if (animate) listState.animateScrollToItem(1) else listState.scrollToItem(1)
    }

    // 实时文本增长时自动跟随底部（仅在跟随模式）；进入页面也先定位到底部看最新思考。
    LaunchedEffect(text, detail.live) {
        if (detail.live && followBottom) scrollToBottom(false)
    }
    LaunchedEffect(detail) {
        if (text.isNotBlank()) scrollToBottom(false)
    }

    val scrollTracker = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) followBottom = false
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && consumed.y != 0f) followBottom = latestVisible
                return Offset.Zero
            }
        }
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
                .onPreRotaryScrollEvent {
                    followBottom = false
                    false
                }
                .rotaryScrollable(RotaryScrollableDefaults.behavior(listState), rotaryFocus),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            // top 用 ScreenScaffold 传入的 padding（含 TimeText 预留），bottom 留给回底 FAB。
            contentPadding = padding + PaddingValues(start = 12.dp, end = 12.dp, bottom = 46.dp)
        ) {
            item(key = "thought-header") {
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
                        if (detail.live) s.liveThoughtTitle else s.thoughtLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    if (streaming) {
                        CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    FilledTonalIconButton(
                        onClick = { haptic(); copy(text) },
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
            item(key = "thought-body") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            MaterialTheme.colorScheme.surfaceContainer,
                            ChatShapes.card
                        )
                        .padding(12.dp)
                ) {
                    // 逐字渐显：仅末尾 fadeWindow 字符带 alpha，其余整段 append。
                    val baseColor = MaterialTheme.colorScheme.onSurface
                    val shown = head.coerceIn(0, text.length)
                    val fadeStart = (head - fadeWindow).coerceAtLeast(0).coerceAtMost(shown)
                    val fadeText = buildAnnotatedString {
                        if (fadeStart > 0) append(text.substring(0, fadeStart))
                        for (i in fadeStart until shown) {
                            val alpha = ((head - i).toFloat() / fadeWindow.toFloat()).coerceIn(0f, 1f)
                            if (alpha >= 1f) {
                                append(text[i])
                            } else {
                                withStyle(SpanStyle(color = baseColor.copy(alpha = alpha))) {
                                    append(text[i])
                                }
                            }
                        }
                    }
                    Text(
                        fadeText,
                        style = MaterialTheme.typography.bodySmall,
                        color = baseColor
                    )
                }
            }
        }

        // FAB：未停在底部时显示，点击恢复跟随并平滑回到底部。实时思考长文本尤其需要。
        if (!atBottom) {
            FilledTonalIconButton(
                onClick = {
                    haptic()
                    followBottom = true
                    scope.launch { scrollToBottom(true) }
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
