package com.Nevkythera.NevBuddyWear.presentation.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TitleCard
import com.Nevkythera.NevBuddyWear.data.DriveEntry
import com.Nevkythera.NevBuddyWear.data.ProjectActivity
import com.Nevkythera.NevBuddyWear.data.ProjectAutomation
import com.Nevkythera.NevBuddyWear.data.ProjectTask
import com.Nevkythera.NevBuddyWear.data.ProjectTodo
import com.Nevkythera.NevBuddyWear.presentation.EmptyHint
import com.Nevkythera.NevBuddyWear.presentation.LocalStrings
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScalingLazyColumn
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScrollIndicator
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareTimeText
import com.Nevkythera.NevBuddyWear.presentation.plus
import com.Nevkythera.NevBuddyWear.presentation.rememberClickHaptic
import com.Nevkythera.NevBuddyWear.presentation.rememberCopyText
import com.Nevkythera.NevBuddyWear.vm.AppViewModel
import androidx.compose.runtime.collectAsState

/**
 * 项目详情中枢页：显示项目名 + 四个入口（动态/任务/自动化/网盘），以及「在此项目下发任务」。
 */
@Composable
fun ProjectDetailScreen(
    actions: AppViewModel,
    projectId: String,
    projectName: String,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val listState = rememberScalingLazyListState()
    val haptic = rememberClickHaptic()

    ScreenScaffold(
        scrollState = listState,
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
        timeText = { ShapeAwareTimeText() },
        scrollIndicator = { ShapeAwareScrollIndicator(listState) },
    ) { padding ->
        ShapeAwareScalingLazyColumn(
            state = listState,
            contentPadding = padding + PaddingValues(horizontal = 12.dp)
        ) {
            item {
                ListHeader(modifier = Modifier.fillMaxWidth()) {
                    Text(projectName.ifBlank { s.projectDetailTitle }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            // 在此项目下发任务
            item {
                Button(
                    onClick = { haptic(); actions.startProjectTask(projectId, projectName) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(s.projectSendHint, maxLines = 1)
                }
            }
            item {
                ListSubHeader(modifier = Modifier.fillMaxWidth()) { Text(s.projectDetailTitle) }
            }
            item {
                EntryCard(label = s.projectEntryActivity, hint = s.projectActivityHint, onClick = {
                    haptic(); actions.openProjectActivity(projectId, projectName)
                })
            }
            item {
                EntryCard(label = s.projectEntryTasks, hint = s.projectTasksHint, onClick = {
                    haptic(); actions.openProjectTasks(projectId, projectName)
                })
            }
            item {
                EntryCard(label = s.projectEntryAutomations, hint = s.projectAutomationsHint, onClick = {
                    haptic(); actions.openProjectAutomations(projectId, projectName)
                })
            }
            item {
                EntryCard(label = s.projectEntryPlan, hint = s.projectPlanHint, onClick = {
                    haptic(); actions.openProjectPlan(projectId, projectName)
                })
            }
            item {
                EntryCard(label = s.projectEntryDrive, hint = s.projectDriveHint, onClick = {
                    haptic(); actions.openProjectDrive(projectId, projectName)
                })
            }
            item {
                EntryCard(label = s.renameProjectTitle, hint = s.renameProjectHint, onClick = {
                    haptic(); actions.openRenameProject(projectId, projectName)
                })
            }
        }
    }
}

@Composable
private fun EntryCard(label: String, hint: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TitleCard(
        onClick = onClick,
        title = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        content = {
            Text(hint, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    )
}

/** 通用列表脚手架，减少四个子页的重复。 */
@Composable
private fun ProjectListScaffold(
    header: String,
    loading: Boolean,
    emptyText: String,
    modifier: Modifier = Modifier,
    content: androidx.wear.compose.foundation.lazy.ScalingLazyListScope.() -> Unit
) {
    val s = LocalStrings.current
    val listState = rememberScalingLazyListState()
    ScreenScaffold(
        scrollState = listState,
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
        timeText = { ShapeAwareTimeText() },
        scrollIndicator = { ShapeAwareScrollIndicator(listState) },
    ) { padding ->
        ShapeAwareScalingLazyColumn(
            state = listState,
            contentPadding = padding + PaddingValues(horizontal = 12.dp)
        ) {
            item { ListHeader(modifier = Modifier.fillMaxWidth()) { Text(header, maxLines = 2, overflow = TextOverflow.Ellipsis) } }
            when {
                loading -> item {
                    TitleCard(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        title = { Text(s.projectLoadingContent, style = MaterialTheme.typography.titleSmall) })
                }
                else -> content()
            }
        }
    }
}

/** 项目动态子页。 */
@Composable
fun ProjectActivityScreen(
    actions: AppViewModel,
    projectId: String,
    projectName: String,
    modifier: Modifier = Modifier
) {
    val state by actions.ui.collectAsState()
    val s = LocalStrings.current
    LaunchedEffect(projectId) { actions.loadProjectActivities(projectId) }
    ProjectListScaffold(
        header = s.projectEntryActivity,
        loading = state.projectActivitiesLoading,
        emptyText = s.projectEmptyActivity,
        modifier = modifier,
    ) {
        if (state.projectActivities.isEmpty()) {
            item { EmptyHint(text = s.projectEmptyActivity, modifier = Modifier.fillMaxWidth()) }
        } else {
            // key 必须含 index：活动 id/createdAt 常是数字，firstText 会跳过导致多条同为空串，
            // 纯 id+createdAt 作 key 会重复并触发 Compose「Key was already used」崩溃闪退。
            itemsIndexed(
                state.projectActivities,
                key = { index, a -> a.id + a.createdAt + a.summary + "#" + index }
            ) { _, a ->
                ActivityCard(a, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun ActivityCard(a: ProjectActivity, modifier: Modifier = Modifier) {
    val copy = rememberCopyText()
    val headline = buildString {
        if (a.actorName.isNotBlank()) append(a.actorName)
        if (a.action.isNotBlank()) {
            if (isNotEmpty()) append(" · ")
            append(a.action)
        }
    }.ifBlank { a.category.ifBlank { sUnknown } }
    val fullText = buildString {
        append(headline)
        if (a.summary.isNotBlank()) { append(" - ").append(a.summary) }
        if (a.createdAt.isNotBlank()) { append(" (").append(a.createdAt).append(")") }
    }
    TitleCard(
        onClick = { copy(fullText) },
        modifier = modifier.fillMaxWidth().heightIn(min = 76.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        title = { Text(headline, style = MaterialTheme.typography.titleSmall,
            maxLines = 2, overflow = TextOverflow.Ellipsis) },
        content = {
            val detail = buildString {
                if (a.summary.isNotBlank()) append(a.summary)
                if (a.createdAt.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append(a.createdAt)
                }
            }
            if (detail.isNotBlank()) {
                Text(detail, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3,
                    overflow = TextOverflow.Ellipsis)
            } else {
                Text(sUnknown, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

/** 项目任务列表子页。 */
@Composable
fun ProjectTasksScreen(
    actions: AppViewModel,
    projectId: String,
    projectName: String,
    modifier: Modifier = Modifier
) {
    val state by actions.ui.collectAsState()
    val s = LocalStrings.current
    val haptic = rememberClickHaptic()
    LaunchedEffect(projectId) { actions.loadProjectTasks(projectId) }
    ProjectListScaffold(
        header = s.projectEntryTasks,
        loading = state.projectTasksLoading,
        emptyText = s.projectEmptyTasks,
        modifier = modifier,
    ) {
        if (state.projectTasks.isEmpty()) {
            item { EmptyHint(text = s.projectEmptyTasks, modifier = Modifier.fillMaxWidth()) }
        } else {
            itemsIndexed(state.projectTasks, key = { index, t -> t.id + "#" + index }) { _, t ->
                // 与首页 TaskCard 同款写法（FilledTonalButton + 14.dp 内容边距），
                // 保证左右边距、高度与首页卡片完全一致。
                androidx.wear.compose.material3.FilledTonalButton(
                    onClick = {
                        haptic()
                        actions.openProjectConversation(t.id, projectId, projectName)
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    val detail = buildString {
                        if (t.status.isNotBlank()) append(t.status)
                        if (t.model.isNotBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append(t.model)
                        }
                    }
                    Text(t.title.ifBlank { t.id }, style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    if (detail.isNotBlank()) {
                        androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
                        Text(detail, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** 项目自动化子页。 */
@Composable
fun ProjectAutomationsScreen(
    actions: AppViewModel,
    projectId: String,
    projectName: String,
    modifier: Modifier = Modifier
) {
    val state by actions.ui.collectAsState()
    val s = LocalStrings.current
    LaunchedEffect(projectId) { actions.loadProjectAutomations(projectId) }
    ProjectListScaffold(
        header = s.projectEntryAutomations,
        loading = state.projectAutomationsLoading,
        emptyText = s.projectEmptyAutomations,
        modifier = modifier,
    ) {
        if (state.projectAutomations.isEmpty()) {
            item { EmptyHint(text = s.projectEmptyAutomations, modifier = Modifier.fillMaxWidth()) }
        } else {
            itemsIndexed(state.projectAutomations, key = { index, a -> a.id + "#" + index }) { _, a ->
                AutomationCard(a, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun AutomationCard(a: ProjectAutomation, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    TitleCard(
        onClick = {}, enabled = false,
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        title = { Text(a.name.ifBlank { a.id }, style = MaterialTheme.typography.titleSmall,
            maxLines = 2, overflow = TextOverflow.Ellipsis) },
        content = {
            val statusLabel = if (a.enabled) s.projectAutomationEnabled else s.projectAutomationPaused
            val detail = buildString {
                if (a.scheduleText.isNotBlank()) append(a.scheduleText)
                if (statusLabel.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append(statusLabel)
                }
            }
            if (detail.isNotBlank()) {
                Text(detail, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    )
}

/** 项目计划（待办）子页。 */
@Composable
fun ProjectPlanScreen(
    actions: AppViewModel,
    projectId: String,
    projectName: String,
    modifier: Modifier = Modifier
) {
    val state by actions.ui.collectAsState()
    val s = LocalStrings.current
    LaunchedEffect(projectId) { actions.loadProjectTodos(projectId) }
    ProjectListScaffold(
        header = s.projectEntryPlan,
        loading = state.projectTodosLoading,
        emptyText = s.projectEmptyPlan,
        modifier = modifier,
    ) {
        if (state.projectTodos.isEmpty()) {
            item { EmptyHint(text = s.projectEmptyPlan, modifier = Modifier.fillMaxWidth()) }
        } else {
            itemsIndexed(state.projectTodos, key = { index, todo -> todo.id + "#" + index }) { _, todo ->
                TodoCard(todo, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun TodoCard(todo: ProjectTodo, modifier: Modifier = Modifier) {
    TitleCard(
        onClick = {}, enabled = false,
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        title = {
            Text(
                (if (todo.isDone) "✓ " else "○ ") + todo.title.ifBlank { todo.id },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (todo.isDone) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface
            )
        },
        content = {
            val meta = buildString {
                if (todo.statusName.isNotBlank()) append(todo.statusName)
                if (todo.assigneeName.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append(todo.assigneeName)
                }
                if (todo.dueDate.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append(todo.dueDate)
                }
            }
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    )
}

/** 项目网盘子页：浏览项目网盘目录，文件夹可进入，文件点击复制名称。 */
@Composable
fun ProjectDriveScreen(
    actions: AppViewModel,
    projectId: String,
    projectName: String,
    modifier: Modifier = Modifier
) {
    val state by actions.ui.collectAsState()
    val s = LocalStrings.current
    val haptic = rememberClickHaptic()
    val copy = rememberCopyText()
    LaunchedEffect(projectId) { actions.loadProjectDrive(projectId) }
    val listState = rememberScalingLazyListState()
    ScreenScaffold(
        scrollState = listState,
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
        timeText = { ShapeAwareTimeText() },
        scrollIndicator = { ShapeAwareScrollIndicator(listState) },
    ) { padding ->
        ShapeAwareScalingLazyColumn(
            state = listState,
            contentPadding = padding + PaddingValues(horizontal = 12.dp)
        ) {
            item {
                ListHeader(modifier = Modifier.fillMaxWidth()) {
                    Text(state.driveCurrentName.ifBlank { s.projectEntryDrive }, maxLines = 1)
                }
            }
            // 非根目录提供「返回上级」。
            if (state.driveDirStack.isNotEmpty()) {
                item {
                    Button(
                        onClick = { haptic(); actions.driveGoUp() },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(s.projectDriveUp, maxLines = 1) }
                }
            }
            when {
                state.projectDriveLoading -> item {
                    ListHeader(modifier = Modifier.fillMaxWidth()) { Text(s.projectLoadingContent, maxLines = 1) }
                }
                !state.projectDriveConnected -> item {
                    TitleCard(
                        onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        title = { Text(s.projectDriveNotConnected, style = MaterialTheme.typography.titleSmall) },
                        content = {
                            Text(s.projectDriveEmpty, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 4, overflow = TextOverflow.Ellipsis)
                        }
                    )
                }
                state.driveEntries.isEmpty() -> item {
                    EmptyHint(text = s.projectDriveEmptyDir, modifier = Modifier.fillMaxWidth())
                }
                else -> itemsIndexed(
                    state.driveEntries,
                    key = { index, e -> e.id + "#" + index },
                ) { _, e ->
                    val marker = if (e.isDir) "▸ " else "· "
                    val detail = buildString {
                        if (!e.isDir && e.size > 0) append(formatSize(e.size))
                    }
                    TitleCard(
                        onClick = {
                            haptic()
                            if (e.isDir) actions.openDriveDir(e) else copy(e.name)
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        title = {
                            Text(marker + e.name.ifBlank { e.id }, style = MaterialTheme.typography.titleSmall,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        },
                        content = {
                            if (detail.isNotBlank())
                                Text(detail, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                        }
                    )
                }
            }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 * 1024 -> "%.1f GB".format(bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
    bytes >= 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

private const val sUnknown = "—"
