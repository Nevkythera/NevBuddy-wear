package com.Nevkythera.NevBuddyWear.presentation.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.Nevkythera.NevBuddyWear.presentation.FieldInput
import com.Nevkythera.NevBuddyWear.presentation.LocalStrings
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScalingLazyColumn
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScrollIndicator
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareTimeText
import com.Nevkythera.NevBuddyWear.presentation.plus
import com.Nevkythera.NevBuddyWear.presentation.rememberClickHaptic
import com.Nevkythera.NevBuddyWear.vm.AppViewModel

/**
 * 通用重命名输入页：会话与项目共用。
 * 预填旧名称，用户改好后点确认；[isProject] 决定提交到项目还是会话。
 */
@Composable
fun RenameScreen(
    actions: AppViewModel,
    isProject: Boolean,
    id: String,
    oldName: String,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val listState = rememberScalingLazyListState()
    val haptic = rememberClickHaptic()
    var name by remember(id, oldName) { mutableStateOf(oldName) }

    ScreenScaffold(
        timeText = { ShapeAwareTimeText() },
        scrollState = listState,
        modifier = modifier,
        scrollIndicator = { ShapeAwareScrollIndicator(listState) },
    ) { padding ->
        ShapeAwareScalingLazyColumn(
            state = listState,
            // 完全照搬官方：直接用 ScreenScaffold 传入的 padding（含圆屏边缘与 TimeText 预留）。
            contentPadding = padding
        ) {
            item {
                ListHeader(modifier = Modifier.fillMaxWidth()) {
                    Text(if (isProject) s.renameProjectTitle else s.renameSessionTitle)
                }
            }
            item {
                ListSubHeader(modifier = Modifier.fillMaxWidth()) {
                    Text(s.renameNameLabel)
                }
            }
            item {
                FieldInput(
                    value = name,
                    onValueChange = { name = it },
                    hint = if (isProject) s.renameProjectHint else s.renameSessionHint,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                Spacer(Modifier.height(6.dp))
            }
            item {
                Button(
                    onClick = {
                        haptic()
                        if (isProject) actions.submitRenameProject(id, name)
                        else actions.submitRenameSession(id, name)
                    },
                    enabled = name.isNotBlank() && name.trim() != oldName,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize)
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(s.renameConfirm, maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
