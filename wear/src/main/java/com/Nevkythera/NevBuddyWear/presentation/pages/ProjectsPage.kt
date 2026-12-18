package com.Nevkythera.NevBuddyWear.presentation.pages

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScalingLazyColumn
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScrollIndicator
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareTimeText
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TitleCard
import com.Nevkythera.NevBuddyWear.data.Project
import com.Nevkythera.NevBuddyWear.presentation.EmptyHint
import com.Nevkythera.NevBuddyWear.presentation.LocalStrings
import com.Nevkythera.NevBuddyWear.presentation.plus
import com.Nevkythera.NevBuddyWear.presentation.rememberClickHaptic
import com.Nevkythera.NevBuddyWear.vm.AppViewModel
import androidx.compose.runtime.collectAsState

/**
 * 第 2 页：云端项目（BETA）。进入即拉取项目列表；点卡片打开输入框，在此项目下发起任务；
 * 长按删除项目。顶部「添加」新建云端项目，「刷新」重新拉取。
 */
@Composable
fun ProjectsPage(
    actions: AppViewModel,
    modifier: Modifier = Modifier
) {
    val state by actions.ui.collectAsState()
    val s = LocalStrings.current
    val listState = rememberScalingLazyListState()
    val haptic = rememberClickHaptic()
    var deleting by remember { mutableStateOf<Project?>(null) }

    // 首次进入该页时拉取云端项目。
    LaunchedEffect(Unit) { actions.loadProjects() }

    ScreenScaffold(
        scrollState = listState,
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
        timeText = { ShapeAwareTimeText() },
        scrollIndicator = { ShapeAwareScrollIndicator(listState) },
    ) { padding ->
    ShapeAwareScalingLazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = padding + PaddingValues(horizontal = 12.dp)
    ) {
        item {
            ListHeader(modifier = Modifier.fillMaxWidth()) {
                Text(s.tabProjects)
            }
        }
        item {
            Button(
                onClick = { haptic(); actions.openAddProject() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Text(s.addProjectButton, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
            }
        }
        when {
            state.projectsLoading && state.projects.isEmpty() -> {
                item {
                    Card(
                        onClick = {},
                        enabled = false,
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        ),
                        content = { Text(s.projectsLoadingHint, style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }
            state.projects.isEmpty() -> {
                item {
                    EmptyHint(
                        text = if (state.loggedIn) s.emptyProjectsCloud else s.projectsLoginHint,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    Button(
                        onClick = { haptic(); actions.loadProjects() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize)
                        )
                        Text(s.refreshProjects, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
            else -> {
                items(state.projects, key = { it.id }) { project ->
                    ProjectCard(
                        project = project,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { haptic(); actions.openProject(project.id) },
                        onDelete = { deleting = project }
                    )
                }
            }
        }
    }
    }

    deleting?.let { project ->
        AlertDialog(
            visible = true,
            onDismissRequest = { deleting = null },
            confirmButton = {
                AlertDialogDefaultsConfirmButton(onClick = {
                    actions.deleteProject(project.id)
                    deleting = null
                })
            },
            title = { Text(s.confirmDeleteProject) },
            text = { Text(project.name) }
        )
    }
}

/** 复用统一的确认按钮样式，避免依赖 AlertDialogDefaults 的可见性差异。 */
@Composable
private fun AlertDialogDefaultsConfirmButton(onClick: () -> Unit) {
    androidx.wear.compose.material3.AlertDialogDefaults.ConfirmButton(onClick = onClick)
}

/** 云端项目卡片：名称 + 指令/成员数；点按在此项目下发任务，长按删除。 */
@Composable
private fun ProjectCard(
    project: Project,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val s = LocalStrings.current
    TitleCard(
        onClick = onClick,
        onLongClick = onDelete,
        onLongClickLabel = s.deleteProject,
        title = {
            Text(project.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        content = {
            val subtitle = project.instruction.ifBlank {
                if (project.memberCount > 0) "${s.projectMembersLabel}${project.memberCount}" else s.projectCloudTag
            }
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    )
}
