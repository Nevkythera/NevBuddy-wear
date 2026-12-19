package com.Nevkythera.NevBuddyWear.presentation.screens

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.Nevkythera.NevBuddyWear.data.RemoteModel
import com.Nevkythera.NevBuddyWear.presentation.LocalStrings
import com.Nevkythera.NevBuddyWear.presentation.rememberClickHaptic
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScalingLazyColumn
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScrollIndicator
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareTimeText
import com.Nevkythera.NevBuddyWear.vm.AppViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * 模型选择（覆盖页）：输入条左侧圆圈进入。
 *
 * 一页内完成三件事：选模型 → 设思考强度 → 设上下文窗口。
 * 后两项的可选项完全来自当前高亮模型联网返回的能力
 * （[RemoteModel.supportedEfforts] / [RemoteModel.supportedContextWindows]），
 * 不同模型各不相同，客户端不硬编码档位。改动即时记忆到本机并下发到活跃会话；
 * 点「完成」把选中模型应用到会话并返回。
 */
@Composable
fun ModelPickerScreen(
    actions: AppViewModel,
    modifier: Modifier = Modifier
) {
    val pickerState = remember(actions) {
        actions.ui.map {
            ModelPickerState(
                models = it.models,
                selectedModel = it.selectedModel,
                selectedThoughtLevel = it.selectedThoughtLevel,
                selectedContextWindow = it.selectedContextWindow,
                modelsLoading = it.modelsLoading,
                modelsError = it.modelsError
            )
        }.distinctUntilChanged()
    }
    val state by pickerState.collectAsState(
        initial = actions.ui.value.let {
            ModelPickerState(
                models = it.models,
                selectedModel = it.selectedModel,
                selectedThoughtLevel = it.selectedThoughtLevel,
                selectedContextWindow = it.selectedContextWindow,
                modelsLoading = it.modelsLoading,
                modelsError = it.modelsError
            )
        }
    )
    ModelPickerContent(
        state = state,
        onSelectModel = actions::selectModelInPicker,
        onThoughtLevel = actions::chooseThoughtLevel,
        onContextWindow = actions::chooseContextWindow,
        onDone = actions::finishModelPicker,
        modifier = modifier
    )
}

internal data class ModelPickerState(
    val models: List<RemoteModel>,
    val selectedModel: String,
    val selectedThoughtLevel: String?,
    val selectedContextWindow: Int?,
    val modelsLoading: Boolean,
    val modelsError: String?
)

@Composable
internal fun ModelPickerContent(
    state: ModelPickerState,
    onSelectModel: (String) -> Unit,
    onThoughtLevel: (String?) -> Unit,
    onContextWindow: (Int?) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val listState = rememberScalingLazyListState()
    val haptic = rememberClickHaptic()
    val current = state.models.firstOrNull { it.id == state.selectedModel }

    ScreenScaffold(
        timeText = { ShapeAwareTimeText() },
        scrollState = listState,
        modifier = modifier,
        scrollIndicator = { ShapeAwareScrollIndicator(listState) }
    ) { padding ->
        ShapeAwareScalingLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            // 完全照搬官方：直接用 ScreenScaffold 传入的 padding（含圆屏边缘 5.2% 与 TimeText 顶部预留）。
            contentPadding = padding
        ) {
            item(key = "header") {
                ListHeader(modifier = Modifier.fillMaxWidth()) { Text(s.modelPickerTitle) }
            }

            if (state.modelsLoading) {
                item(key = "loading") {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp))
                    }
                }
            }

            state.modelsError?.let { err ->
                item(key = "error") {
                    Text(
                        err,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                    )
                }
            }

            // ---------- 模型 ----------
            item(key = "model_header") {
                ListHeader(modifier = Modifier.fillMaxWidth()) { Text(s.modelPickerTitle) }
            }
            items(state.models, key = { "model:${it.id}" }) { model ->
                val selected = model.id == state.selectedModel
                val nameMarquee = if (listState.isScrollInProgress) Modifier else Modifier.basicMarquee()
                Button(
                    onClick = { haptic(); onSelectModel(model.id) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    colors = if (selected) ButtonDefaults.filledVariantButtonColors()
                             else ButtonDefaults.filledTonalButtonColors()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (selected) {
                            Icon(Icons.Rounded.Check, null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        }
                        Text(
                            model.name,
                            modifier = Modifier.weight(1f).then(nameMarquee),
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Clip
                        )
                        model.credits?.let { Text(it, maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }

            // ---------- 思考强度（联网能力）----------
            if (current != null && current.supportsReasoning && current.supportedEfforts.isNotEmpty()) {
                item(key = "thinking_header") {
                    ListHeader(modifier = Modifier.fillMaxWidth()) { Text(s.modelThinkingSection) }
                }
                // 「默认」选项：清除本机记忆，跟随云端默认
                item(key = "thinking_default") {
                    OptionButton(
                        label = s.modelFollowDefault,
                        selected = state.selectedThoughtLevel == null,
                        onClick = { haptic(); onThoughtLevel(null) }
                    )
                }
                current.supportedEfforts.forEach { effort ->
                    item(key = "thinking:$effort") {
                        OptionButton(
                            label = effort,
                            selected = state.selectedThoughtLevel == effort,
                            onClick = { haptic(); onThoughtLevel(effort) }
                        )
                    }
                }
                if (current.canDisableThinking) {
                    item(key = "thinking_off") {
                        OptionButton(
                            label = s.modelThinkingOff,
                            selected = state.selectedThoughtLevel == "disabled",
                            onClick = { haptic(); onThoughtLevel("disabled") }
                        )
                    }
                }
            }

            // ---------- 上下文窗口（联网能力）----------
            if (current != null && current.supportedContextWindows.isNotEmpty()) {
                item(key = "context_header") {
                    ListHeader(modifier = Modifier.fillMaxWidth()) { Text(s.modelContextSection) }
                }
                item(key = "context_default") {
                    OptionButton(
                        label = s.modelFollowDefault,
                        selected = state.selectedContextWindow == null,
                        onClick = { haptic(); onContextWindow(null) }
                    )
                }
                current.supportedContextWindows.forEach { tokens ->
                    item(key = "context:$tokens") {
                        OptionButton(
                            label = s.modelContextTokens.format(compactTokens(tokens)),
                            selected = state.selectedContextWindow == tokens,
                            onClick = { haptic(); onContextWindow(tokens) }
                        )
                    }
                }
            }

            // ---------- 完成 ----------
            item(key = "done") {
                Button(
                    onClick = { haptic(); onDone() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                ) {
                    Text(s.modelPickerDone)
                }
            }
        }
    }
}

@Composable
private fun OptionButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
        colors = if (selected) ButtonDefaults.filledVariantButtonColors()
                 else ButtonDefaults.filledTonalButtonColors()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (selected) {
                Icon(Icons.Rounded.Check, null, modifier = Modifier.size(ButtonDefaults.IconSize))
            }
            Text(label, maxLines = 1, overflow = TextOverflow.Clip)
        }
    }
}

/** 120000 → 120K，手表窄屏更省地方；不足 1000 原样显示。 */
private fun compactTokens(tokens: Int): String = when {
    tokens >= 1000 && tokens % 1000 == 0 -> "${tokens / 1000}K"
    tokens >= 1000 -> String.format(java.util.Locale.US, "%.1fK", tokens / 1000.0)
    else -> tokens.toString()
}
