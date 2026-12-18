package com.Nevkythera.NevBuddyWear.presentation.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScalingLazyColumn
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareTimeText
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
import com.Nevkythera.NevBuddyWear.presentation.plus
import com.Nevkythera.NevBuddyWear.presentation.rememberClickHaptic
import com.Nevkythera.NevBuddyWear.vm.AppViewModel
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged

/** 模型选择（覆盖页）：输入条左侧圆圈进入。当前选中高亮，选择后返回。 */
@Composable
fun ModelPickerScreen(
    actions: AppViewModel,
    modifier: Modifier = Modifier
) {
    val pickerState = remember(actions) {
        actions.ui.map { ModelPickerState(it.models, it.selectedModel, it.modelsLoading, it.modelsError) }
            .distinctUntilChanged()
    }
    val state by pickerState.collectAsState(initial = actions.ui.value.let {
        ModelPickerState(it.models, it.selectedModel, it.modelsLoading, it.modelsError)
    })
    ModelPickerContent(state, actions::chooseModel, modifier)
}

internal data class ModelPickerState(
    val models: List<RemoteModel>,
    val selectedModel: String,
    val modelsLoading: Boolean,
    val modelsError: String?
)

@Composable
internal fun ModelPickerContent(
    state: ModelPickerState,
    onChoose: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val listState = rememberScalingLazyListState()
    val haptic = rememberClickHaptic()

    ScreenScaffold(timeText = { ShapeAwareTimeText() }, scrollState = listState, modifier = modifier, contentPadding = PaddingValues(0.dp),
        scrollIndicator = { com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScrollIndicator(listState) }) { padding ->
        ShapeAwareScalingLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            // 用 ScreenScaffold 传入的 padding：top 含 TimeText 预留，避免内容顶到时间文字。
            contentPadding = padding + PaddingValues(horizontal = 12.dp)
        ) {
            item(key = "header") {
                ListHeader(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(s.modelPickerTitle)
                }
            }

            if (state.modelsLoading) {
                item(key = "loading") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                    )
                }
            }

            items(state.models, key = { "model:${it.id}" }) { model ->
                val selected = model.id == state.selectedModel
                // Keep the text animation idle during a drag or fling.
                val nameMarquee = if (listState.isScrollInProgress) Modifier else Modifier.basicMarquee()
                Button(
                    onClick = {
                        haptic()
                        onChoose(model.id)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                    colors = if (selected) {
                        ButtonDefaults.filledVariantButtonColors()
                    } else {
                        ButtonDefaults.filledTonalButtonColors()
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (selected) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.IconSize)
                            )
                        }
                        Text(
                            model.name,
                            modifier = Modifier.weight(1f).then(nameMarquee),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip
                        )
                        model.credits?.let { credits ->
                            Text(credits, maxLines = 1, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}
