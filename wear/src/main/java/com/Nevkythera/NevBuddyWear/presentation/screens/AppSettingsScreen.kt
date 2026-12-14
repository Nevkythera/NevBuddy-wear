package com.Nevkythera.NevBuddyWear.presentation.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScalingLazyColumn
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareTimeText
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.SwitchButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.Nevkythera.NevBuddyWear.data.CloudSettings
import com.Nevkythera.NevBuddyWear.presentation.LocalStrings
import com.Nevkythera.NevBuddyWear.presentation.rememberCopyText
import com.Nevkythera.NevBuddyWear.presentation.SettingRow
import com.Nevkythera.NevBuddyWear.presentation.TaskNotifications
import com.Nevkythera.NevBuddyWear.presentation.plus
import com.Nevkythera.NevBuddyWear.presentation.theme.colorSchemeOf
import com.Nevkythera.NevBuddyWear.vm.AppViewModel

/**
 * 应用设置（覆盖页）：主题、显示与缩放入口、禁用手势返回、任务完成通知、存储空间。
 * 语言与显示大小已移入「显示与缩放」页。从「我的」页的入口卡片进入。
 */
@Composable
fun AppSettingsScreen(
    actions: AppViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by actions.ui.collectAsState()
    val s = LocalStrings.current
    val listState = rememberScalingLazyListState()
    val context = LocalContext.current
    val copy = rememberCopyText()
    val notifications = remember(context) { TaskNotifications(context) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    var dialog by remember { mutableStateOf<String?>(null) }

    ScreenScaffold(
        timeText = { ShapeAwareTimeText() },
        scrollState = listState,
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
        scrollIndicator = { com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScrollIndicator(listState) },
        edgeButton = {
            com.Nevkythera.NevBuddyWear.presentation.components.SquareEdgeButton(onClick = onBack) {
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
            contentPadding = padding + PaddingValues(horizontal = 12.dp)
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(s.appSettings)
                }
            }
            item {
                SettingRow(
                    s.theme,
                    { dialog = "theme" },
                    icon = Icons.Rounded.Palette,
                    value = themeName(state.themeColor)
                )
            }
            item {
                SettingRow(
                    s.displayZoom,
                    { actions.openDisplaySettings() },
                    icon = Icons.Rounded.Visibility
                )
            }
            item {
                SettingRow(
                    s.conversationFlow,
                    { actions.openConversationSettings() },
                    icon = Icons.Rounded.Forum
                )
            }
            item {
                SwitchButton(
                    checked = state.disableSwipeBack,
                    onCheckedChange = actions::setDisableSwipeBack,
                    label = { Text(s.disableSwipeBack) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = SwitchButtonDefaults.switchButtonColors(
                        checkedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        checkedContentColor = MaterialTheme.colorScheme.onSurface,
                        checkedSecondaryContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
            item {
                SettingRow(
                    s.taskCompleteNotifications,
                    {
                        notifications.createChannel(state.language)
                        if (notifications.shouldRequestPermission()) {
                            notifications.markRequested()
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else notifications.openSettings()
                    },
                    icon = Icons.Rounded.Notifications
                )
            }
            item {
                SettingRow(s.storageSetting, { actions.openStorage() }, icon = Icons.Rounded.Storage)
            }
            item {
                SettingRow(
                    "日志抓取",
                    { dialog = "flowlog" },
                    icon = Icons.Rounded.Visibility,
                    value = flowLogLevelName(state.flowLogLevel)
                )
            }
            item {
                androidx.wear.compose.material3.FilledTonalButton(
                    onClick = { actions.exportFlowLogs() },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("导出日志(zip)", style = MaterialTheme.typography.labelSmall)
                }
            }
            item {
                androidx.wear.compose.material3.FilledTonalButton(
                    onClick = { copy(actions.readFlowLogsText() ?: "尚无对话流日志") },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("复制日志文本", style = MaterialTheme.typography.labelSmall)
                }
            }
            item {
                androidx.wear.compose.material3.FilledTonalButton(
                    onClick = { actions.clearFlowLogs() },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("清空日志", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }

    when (dialog) {
        "theme" -> OptionDialog(
            title = s.theme,
            options = listOf(
                s.themeBlue to CloudSettings.THEME_BLUE,
                s.themeGreen to CloudSettings.THEME_GREEN,
                s.themePurple to CloudSettings.THEME_PURPLE,
                s.themeAmber to CloudSettings.THEME_AMBER
            ),
            current = state.themeColor,
            showColors = true,
            onPick = {
                actions.setThemeColor(it)
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        "flowlog" -> OptionDialog(
            title = "日志抓取等级",
            options = listOf(
                "关闭" to "0",
                "仅警告和错误" to "1",
                "全部输出" to "2"
            ),
            current = state.flowLogLevel.toString(),
            showColors = false,
            onPick = {
                actions.setFlowLogLevel(it.toIntOrNull() ?: 0)
                dialog = null
            },
            onDismiss = { dialog = null }
        )

    }
}

/** 日志抓取等级的展示文案。 */
private fun flowLogLevelName(level: Int): String = when (level) {
    1 -> "仅警告/错误"
    2 -> "全部输出"
    else -> "关闭"
}

@Composable
private fun themeName(color: String): String {
    val s = LocalStrings.current
    return when (color) {
        CloudSettings.THEME_GREEN -> s.themeGreen
        CloudSettings.THEME_PURPLE -> s.themePurple
        CloudSettings.THEME_AMBER -> s.themeAmber
        else -> s.themeBlue
    }
}

/** 选项对话框（主题）。 */
@Composable
private fun OptionDialog(
    title: String,
    options: List<Pair<String, String>>,
    current: String,
    showColors: Boolean = false,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = { Text(title, textAlign = TextAlign.Center) },
        content = {
            items(options, key = { it.second }) { (label, value) ->
                RadioButton(
                    selected = value == current,
                    onSelect = { onPick(value) },
                    modifier = Modifier.fillMaxWidth(),
                    icon = if (showColors) {
                        { Box(Modifier.size(22.dp).clip(CircleShape).background(colorSchemeOf(value).primary)) }
                    } else null,
                    label = { Text(label, maxLines = 2) }
                )
            }
        }
    )
}
