package com.Nevkythera.NevBuddyWear.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScalingLazyColumn
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareTimeText
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.SwitchButtonDefaults
import androidx.wear.compose.material3.Text
import com.Nevkythera.NevBuddyWear.data.FoldMode
import com.Nevkythera.NevBuddyWear.presentation.LocalStrings
import com.Nevkythera.NevBuddyWear.presentation.SettingRow
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScrollIndicator
import com.Nevkythera.NevBuddyWear.presentation.components.SquareEdgeButton
import com.Nevkythera.NevBuddyWear.presentation.plus
import com.Nevkythera.NevBuddyWear.presentation.theme.DialogScaledDensity
import com.Nevkythera.NevBuddyWear.vm.AppViewModel

/**
 * 对话流设置（应用设置下的二级页）：三套折叠逻辑的全局开关，移植自 CloudBuddy。
 *
 * - 折叠方式：整轮折叠（WHOLE）/ 只折思考与工具（BODY）；
 * - 折叠中间步骤：全局开关，决定折叠组默认是否展开；
 * - 展开思考过程：思考分片默认展开还是折叠；
 * - 显示实时思考过程（仅整轮折叠时显示）：把最新一轮深度思考领出到会话底部卡片。
 * 全部全局生效，写入本机偏好并即时应用到所有会话。
 */
@Composable
fun ConversationSettingsScreen(
    actions: AppViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by actions.ui.collectAsState()
    val s = LocalStrings.current
    val listState = rememberScalingLazyListState()
    var foldDialog by remember { mutableStateOf(false) }
    var turnsDialog by remember { mutableStateOf(false) }

    ScreenScaffold(
        timeText = { ShapeAwareTimeText() },
        scrollState = listState,
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
        scrollIndicator = { ShapeAwareScrollIndicator(listState) },
        edgeButton = {
            SquareEdgeButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(s.back, maxLines = 1)
            }
        }
    ) { padding ->
        ShapeAwareScalingLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = padding + PaddingValues(start = 12.dp, end = 12.dp, top = 26.dp, bottom = 40.dp)
        ) {
            item {
                ListHeader(modifier = Modifier.fillMaxWidth()) {
                    Text(s.conversationFlow)
                }
            }

            // 1. 折叠方式：整轮折叠 / 只折思考与工具
            item {
                SettingRow(
                    s.foldMode,
                    { foldDialog = true },
                    icon = Icons.Rounded.Forum,
                    value = foldModeName(state.foldMode)
                )
            }

            // 2. 折叠中间步骤
            item {
                SwitchButton(
                    checked = state.collapseSteps,
                    onCheckedChange = actions::setCollapseSteps,
                    label = { Text(s.collapseSteps, maxLines = 2) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = SwitchButtonDefaults.switchButtonColors(
                        checkedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        checkedContentColor = MaterialTheme.colorScheme.onSurface,
                        checkedSecondaryContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }

            // 3. 展开思考过程
            item {
                SwitchButton(
                    checked = state.showThoughts,
                    onCheckedChange = actions::setShowThoughts,
                    label = { Text(s.showThoughts, maxLines = 2) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = SwitchButtonDefaults.switchButtonColors(
                        checkedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        checkedContentColor = MaterialTheme.colorScheme.onSurface,
                        checkedSecondaryContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }

            // 4. 显示实时思考过程（仅整轮折叠生效）：把最新一轮深度思考领出到底部卡片
            if (state.foldMode == FoldMode.WHOLE) {
                item {
                    SwitchButton(
                        checked = state.liveThought,
                        onCheckedChange = actions::setLiveThought,
                        label = { Text(s.liveThought, maxLines = 2) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = SwitchButtonDefaults.switchButtonColors(
                            checkedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            checkedContentColor = MaterialTheme.colorScheme.onSurface,
                            checkedSecondaryContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }

            // 5. 一次渲染多少轮（只裁显示窗口，更早的点会话内「显示更早」再展开）
            item {
                SettingRow(
                    s.historyTurns,
                    { turnsDialog = true },
                    icon = Icons.Rounded.Forum,
                    value = if (state.historyTurns <= 0) s.historyTurnsAll else "${state.historyTurns} 轮"
                )
            }
        }
    }

    if (foldDialog) {
        AlertDialog(
            visible = true,
            onDismissRequest = { foldDialog = false },
            title = { DialogScaledDensity { Text(s.foldMode, textAlign = TextAlign.Center) } },
            content = {
                item {
                    DialogScaledDensity {
                        RadioButton(
                            selected = state.foldMode == FoldMode.WHOLE,
                            onSelect = { actions.setFoldMode(FoldMode.WHOLE); foldDialog = false },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(s.foldWhole, maxLines = 2) },
                        )
                    }
                }
                item {
                    DialogScaledDensity {
                        RadioButton(
                            selected = state.foldMode == FoldMode.BODY,
                            onSelect = { actions.setFoldMode(FoldMode.BODY); foldDialog = false },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(s.foldBody, maxLines = 2) },
                        )
                    }
                }
            },
        )
    }

    if (turnsDialog) {
        AlertDialog(
            visible = true,
            onDismissRequest = { turnsDialog = false },
            title = { DialogScaledDensity { Text(s.historyTurns, textAlign = TextAlign.Center) } },
            content = {
                listOf(2, 5, 10, 15, 0).forEach { turns ->
                    item {
                        DialogScaledDensity {
                            RadioButton(
                                selected = state.historyTurns == turns,
                                onSelect = { actions.setHistoryTurns(turns); turnsDialog = false },
                                modifier = Modifier.fillMaxWidth(),
                                label = {
                                    Text(
                                        if (turns <= 0) s.historyTurnsAll else "$turns 轮",
                                        maxLines = 1
                                    )
                                },
                            )
                        }
                    }
                }
            },
        )
    }
}

/** 折叠方式 → 显示文案。 */
@Composable
private fun foldModeName(mode: FoldMode): String {
    val s = LocalStrings.current
    return when (mode) {
        FoldMode.BODY -> s.foldBody
        else -> s.foldWhole
    }
}
