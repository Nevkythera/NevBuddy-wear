package com.Nevkythera.NevBuddyWear.presentation.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.*
import androidx.wear.compose.material3.*
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScalingLazyColumn
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareTimeText
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScrollIndicator
import com.Nevkythera.NevBuddyWear.presentation.components.SquareEdgeButton
import com.Nevkythera.NevBuddyWear.presentation.plus
import com.Nevkythera.NevBuddyWear.vm.AppViewModel

@Composable
fun AccountsScreen(actions: AppViewModel, modifier: Modifier = Modifier) {
    val state by actions.ui.collectAsState()
    val listState = rememberScalingLazyListState()
    val accounts = actions.savedAccounts()
    val zh = state.language == "zh"
    ScreenScaffold(timeText = { ShapeAwareTimeText() }, scrollState = listState, modifier = modifier,
        scrollIndicator = { ShapeAwareScrollIndicator(listState) },
        edgeButton = {
            SquareEdgeButton(onClick = actions::addAccount) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(if (zh) "添加账号" else "Add account")
            }
        }) { padding ->
        ShapeAwareScalingLazyColumn(state = listState, modifier = Modifier.fillMaxSize(),
            // 完全照搬官方：直接用 ScreenScaffold 传入的 padding（含圆屏边缘与 TimeText 预留）。
            contentPadding = padding) {
            item { ListHeader { Text(if (zh) "账号管理" else "Accounts") } }
            items(accounts, key = { it.profileId }) { account ->
                val selected = account.profileId == com.Nevkythera.NevBuddyWear.data.AccountStore.activeId(androidx.compose.ui.platform.LocalContext.current)
                Button(onClick = { actions.switchAccount(account.profileId) },
                    colors = if (selected) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(account.nickname.ifBlank { if (zh) "WorkBuddy 用户" else "WorkBuddy user" }) },
                    secondaryLabel = {
                        val phone = account.accountHint.let { if (it.length >= 7) it.take(3) + "****" + it.takeLast(4) else it }
                        Text(phone + if (selected) { if (zh) " · 当前账号" else " · Current" }
                            else if (!account.isLoggedIn) { if (zh) " · 需登录" else " · Sign in" } else "")
                    })
            }
            if (accounts.isEmpty()) item { Text(if (zh) "添加账号后可在此切换" else "Add accounts to switch here") }
        }
    }
}
