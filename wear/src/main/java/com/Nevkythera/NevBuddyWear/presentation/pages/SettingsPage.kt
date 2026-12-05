package com.Nevkythera.NevBuddyWear.presentation.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.wear.compose.material3.SwitchButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScalingLazyColumn
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareTimeText
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.ScreenScaffold
import com.Nevkythera.NevBuddyWear.presentation.ProfileAvatar
import com.Nevkythera.NevBuddyWear.presentation.plus
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.LinearProgressIndicator
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.Nevkythera.NevBuddyWear.presentation.LocalStrings
import com.Nevkythera.NevBuddyWear.presentation.SectionCard
import com.Nevkythera.NevBuddyWear.presentation.SettingRow
import com.Nevkythera.NevBuddyWear.presentation.formatPoints
import com.Nevkythera.NevBuddyWear.presentation.maskPhone
import com.Nevkythera.NevBuddyWear.presentation.rememberClickHaptic
import com.Nevkythera.NevBuddyWear.vm.AppViewModel
import com.Nevkythera.NevBuddyWear.vm.UiState
import androidx.compose.runtime.collectAsState

/** 第 3 页：我的（设置）。登录、资料、版本、积分、偏好设置、关于。 */
@Composable
fun SettingsPage(
    actions: AppViewModel,
    modifier: Modifier = Modifier,
    onCheckUpdate: () -> Unit = {},
    onCheckPrerelease: () -> Unit = {},
) {
    val state by actions.ui.collectAsState()
    LaunchedEffect(state.loggedIn) { if (state.loggedIn) actions.loadCheckinIfNeeded() }
    SettingsContent(state, actions, modifier, onCheckUpdate, onCheckPrerelease)
}

@Composable
internal fun SettingsContent(state: UiState, actions: AppViewModel, modifier: Modifier = Modifier, onCheckUpdate: () -> Unit = {}, onCheckPrerelease: () -> Unit = {}) {
    val s = LocalStrings.current
    val listState = rememberScalingLazyListState()
    val haptic = rememberClickHaptic()
    var dialog by remember { mutableStateOf<String?>(null) }

    ScreenScaffold(timeText = { ShapeAwareTimeText() }, scrollState = listState, modifier = modifier, contentPadding = PaddingValues(0.dp),
        scrollIndicator = { com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScrollIndicator(listState) }) { padding ->
        ShapeAwareScalingLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = padding + PaddingValues(start = 12.dp, end = 12.dp, top = 26.dp, bottom = 40.dp)
        ) {
            item {
                ListHeader(
                    modifier = Modifier
                        .fillMaxWidth()
                        ,
                ) {
                    Text(s.tabSettings)
                }
            }


            if (!state.loggedIn) {
                item {
                    LoginCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            ,
                        onClick = {
                            haptic()
                            actions.openLogin()
                        }
                    )
                }
            } else {
                // 资料卡：头像 + 昵称 + 手机号
                item {
                    ProfileCard(
                        onClick = actions::openAccounts,
                        state = state,
                        modifier = Modifier
                            .fillMaxWidth()
                            
                    )
                }
            item { SettingRow(if (state.language == "zh") "账号管理" else "Accounts", { actions.openAccounts() }, icon = Icons.Rounded.Person) }
                // 版本（套餐）框
                item {
                    PlanCard(
                        onClick = actions::openAccounts,
                        state = state,
                        modifier = Modifier
                            .fillMaxWidth()
                            
                    )
                }
                // 积分框
                item {
                    PointsCard(
                        state = state,
                        modifier = Modifier
                            .fillMaxWidth()
                            
                    )
                }
                // 主题、语言、字体、任务完成通知、存储空间统一收纳到「应用设置」页。
                item { SettingRow(s.appSettings, { actions.openAppSettings() }, icon = Icons.Rounded.Build) }
                item {
                    SwitchButton(
                        checked = state.ttsEnabled,
                        onCheckedChange = actions::setTtsEnabled,
                        modifier = Modifier.fillMaxWidth(),
                        icon = { Icon(Icons.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        label = { Text(s.ttsSetting) }
                    )
                }
                item {
                    SwitchButton(
                        checked = state.hapticsEnabled,
                        onCheckedChange = actions::setHapticsEnabled,
                        modifier = Modifier.fillMaxWidth(),
                        icon = { Icon(Icons.Rounded.Vibration, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        label = { Text(s.hapticsSetting) }
                    )
                }
                item { SettingRow(s.artifactsTitle, { actions.openArtifacts() }, icon = Icons.Rounded.Folder) }
                item { SettingRow(s.sessionsTitle, { actions.openSessions() }, icon = Icons.Rounded.History) }
                item { SettingRow(s.agentsTitle, { actions.openAgents() }, icon = Icons.Rounded.SmartToy) }
                item { SettingRow(s.checkinTitle, { actions.openCheckin() }, icon = Icons.Rounded.EventAvailable,
                    value = state.checkin?.takeIf { it.active }?.let { info ->
                        if (info.todayCheckedIn) s.checkinTodayDone else s.checkinTodayTodo
                    }) }
                item {
                    Button(
                        onClick = actions::openCloudTools,
                        modifier = Modifier.fillMaxWidth(),
                        colors = androidx.wear.compose.material3.ButtonDefaults.filledTonalButtonColors(),
                        icon = { Icon(Icons.Rounded.Apps, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        label = { Text(s.cloudTools) }
                    )
                }
                item {
                    PlaceholderCard(
                        title = s.memoryBank,
                        icon = Icons.Rounded.Memory,
                        modifier = Modifier
                            .fillMaxWidth()
                            ,
                        onClick = { dialog = "unsupported" }
                    )
                }
                item { SettingRow(s.growthPlan, actions::openGrowthPlan, icon = Icons.Rounded.School) }

            }
            item { SettingRow(s.checkUpdate, onCheckUpdate, icon = Icons.Rounded.SystemUpdate) }
            item { SettingRow(s.checkPrerelease, onCheckPrerelease, icon = Icons.Rounded.Science) }
            // 留出间隔，文字在圆弧按钮内上下居中；未登录也可查看关于。
            item {
                FilledTonalButton(
                    onClick = { haptic(); actions.openAbout() },
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.size(6.dp))
                    Text(s.aboutApp, maxLines = 1)
                }
            }
            if (state.loggedIn) {
                // 退出登录
                item {
                    FilledTonalButton(
                        onClick = {
                            haptic()
                            actions.logout()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            ,
                    ) {
                        Icon(
                            Icons.Rounded.Logout,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaultsIconSize),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(s.logout, maxLines = 1)
                    }
                }
            }

        }
    }

    when (dialog) {
        "unsupported" -> AlertDialog(
            visible = true,
            onDismissRequest = { dialog = null },
            confirmButton = {
                AlertDialogDefaults.ConfirmButton(onClick = { dialog = null })
            },
            title = { Text(s.notSupported) }
        )
    }
}

private val ButtonDefaultsIconSize = 20.dp

/** 未登录时的引导卡片。 */
@Composable
private fun LoginCard(
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val s = LocalStrings.current
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Text(s.loginTitle, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(2.dp))
        Text(
            s.loginSubtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Text(
            s.loginNow,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** 资料卡：可选圆形头像 + 昵称 + 手机号。 */
@Composable
private fun ProfileCard(
    onClick: () -> Unit,
    state: UiState,
    modifier: Modifier = Modifier
) {
    val initial = state.nickname.take(1).ifBlank { state.phone.takeLast(1).ifBlank { "W" } }
    Card(
        onClick = onClick,
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ProfileAvatar(account = state.phone, initial = initial, remoteUrl = state.avatarUrl)
            Column(Modifier.weight(1f)) {
                Text(
                    state.nickname.ifBlank { "WorkBuddy 用户" },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    maskPhone(state.phone),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Icon(
                Icons.Rounded.Person,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 版本（套餐）框：当前套餐 + 到期时间 + 今日请求。 */
@Composable
private fun PlanCard(
    onClick: () -> Unit,
    state: UiState,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val pack = state.usage?.packs?.firstOrNull()
    SectionCard(title = s.planTitle, modifier = modifier, onClick = onClick) {
        if (state.usageLoading && state.usage == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.size(8.dp))
                Text(s.loading, style = MaterialTheme.typography.labelSmall)
            }
        } else {
            Text(
                pack?.name ?: s.planUnknown,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            pack?.expireAt?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            state.usage?.todayRequests?.let { count ->
                Text(
                    "${s.todayRequests}: $count",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 积分框：剩余 / 总量 + 进度条。 */
@Composable
private fun PointsCard(
    state: UiState,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val usage = state.usage
    SectionCard(title = s.pointsTitle, modifier = modifier, shape = RoundedCornerShape(16.dp)) {
        when {
            usage != null -> {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        formatPoints(usage.left),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(
                        "/ ${formatPoints(usage.total)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { if (usage.total > 0) (usage.left / usage.total).toFloat() else 0f },
                    modifier = Modifier.fillMaxWidth(),
                    strokeWidth = 8.dp
                )
            }

            state.usageLoading -> Text(s.loading, style = MaterialTheme.typography.labelSmall)
            else -> Text(
                s.signInToView,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 记忆库占位入口。 */
@Composable
private fun PlaceholderCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val s = LocalStrings.current
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    s.notSupported,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
