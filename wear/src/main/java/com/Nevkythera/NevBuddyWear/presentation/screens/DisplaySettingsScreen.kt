package com.Nevkythera.NevBuddyWear.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Slider as M3Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.CardDefaults
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScalingLazyColumn
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareTimeText
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.SwitchButtonDefaults
import androidx.wear.compose.material3.Text
import com.Nevkythera.NevBuddyWear.data.CloudSettings
import com.Nevkythera.NevBuddyWear.presentation.LocalStrings
import com.Nevkythera.NevBuddyWear.presentation.SettingRow
import com.Nevkythera.NevBuddyWear.presentation.components.LocalSquareShape
import com.Nevkythera.NevBuddyWear.presentation.components.ShapeAwareScrollIndicator
import com.Nevkythera.NevBuddyWear.presentation.components.SquareEdgeButton
import com.Nevkythera.NevBuddyWear.presentation.plus
import com.Nevkythera.NevBuddyWear.presentation.theme.DialogScaledDensity
import com.Nevkythera.NevBuddyWear.presentation.theme.NevBuddyM3Theme
import com.Nevkythera.NevBuddyWear.vm.AppViewModel

/**
 * 显示与缩放页：从「应用设置」页拆出的二级页面，承载语言与显示大小调节。
 *
 * - 语言：入口行，点击弹出选项对话框（zh / en）。
 * - 显示大小调节：卡片内上方标题 + 当前数值，下方标准 M3 离散滑块
 *   （范围 0.5~1.5、步进 0.1）。拖动时只更新本地预览值，松手（onValueChangeFinished）
 *   才写回全局 displayScale，避免边滑动边重组整棵界面导致抖动。
 *   复刻 Neva DisplaySettingsScreen 的实现。
 */
@Composable
fun DisplaySettingsScreen(
    actions: AppViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by actions.ui.collectAsState()
    val s = LocalStrings.current
    val listState = rememberScalingLazyListState()
    var languageDialog by remember { mutableStateOf(false) }
    // 屏幕类型 chooser 显隐：选中后立即写回持久化并关闭（完整复刻 Neva）。
    var shapeChooserVisible by remember { mutableStateOf(false) }
    // 是否方屏：决定「滚动容器平铺」开关是否显示。必须在 composable 作用域取值，
    // 不能在 ScalingLazyColumn 的 content lambda（ScalingLazyListScope，非 composable）里读 CompositionLocal。
    val isSquare = LocalSquareShape.current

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
                    Text(s.displayZoom)
                }
            }

            // 【暂时性·语言选项已禁用】产品要求当前阶段强制中文：入口保留、值恒为「中文」，
            // 但点击不再弹出切换对话框。英文文案与对话框逻辑全部保留，未来恢复多语言时
            // 把 onClick 改回 { languageDialog = true } 并把 CloudSettings.FORCE_CHINESE 置 false 即可。
            item {
                SettingRow(
                    s.language,
                    { /* 暂时禁用：强制中文，语言切换不可用 */ },
                    icon = Icons.Rounded.Language,
                    value = if (state.language == CloudSettings.LANG_EN) s.langEn else s.langZh
                )
            }

            // 显示大小调节卡片：标题 + 数值 + M3 离散滑块
            item {
                Card(onClick = { /* 滑块自行处理交互 */ }, modifier = Modifier.fillMaxWidth()) {
                    var sliderValue by remember(state.displayScale) {
                        mutableFloatStateOf(state.displayScale)
                    }
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(s.displaySize, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "%.2f".format(sliderValue),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        NevBuddyM3Theme {
                            M3Slider(
                                value = sliderValue,
                                onValueChange = { sliderValue = it },
                                onValueChangeFinished = { actions.setDisplayScale(sliderValue) },
                                valueRange = CloudSettings.DISPLAY_SCALE_MIN..CloudSettings.DISPLAY_SCALE_MAX,
                                steps = CloudSettings.DISPLAY_SCALE_STEPS,
                            )
                        }
                    }
                }
            }

            // 屏幕类型入口：图标 + 文字 + 当前值，点击弹出三选项 chooser（完整复刻 Neva 屏幕形状）。
            item {
                SettingRow(
                    "屏幕类型",
                    { shapeChooserVisible = true },
                    icon = Icons.Rounded.Watch,
                    value = screenShapeName(state.screenShape),
                )
            }

            // 滚动容器平铺开关（对齐 Neva）：仅方屏时显示，默认开启。
            // 开启后方屏列表卡片不做缩放/淡出；圆屏恒不生效（卡片走官方缩放）。
            if (isSquare) {
                item {
                    SwitchButton(
                        checked = state.flatList,
                        onCheckedChange = actions::setFlatList,
                        label = { Text(s.flatList, maxLines = 2) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = SwitchButtonDefaults.switchButtonColors(
                            checkedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            checkedContentColor = MaterialTheme.colorScheme.onSurface,
                            checkedSecondaryContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }
        }
    }

    if (languageDialog) {
        AlertDialog(
            visible = true,
            onDismissRequest = { languageDialog = false },
            title = { DialogScaledDensity { Text(s.language, textAlign = TextAlign.Center) } },
            content = {
                item {
                    DialogScaledDensity {
                        RadioButton(
                            selected = state.language == CloudSettings.LANG_ZH,
                            onSelect = { actions.setLanguage(CloudSettings.LANG_ZH); languageDialog = false },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(s.langZh, maxLines = 2) },
                        )
                    }
                }
                item {
                    DialogScaledDensity {
                        RadioButton(
                            selected = state.language == CloudSettings.LANG_EN,
                            onSelect = { actions.setLanguage(CloudSettings.LANG_EN); languageDialog = false },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(s.langEn, maxLines = 2) },
                        )
                    }
                }
            },
        )
    }

    // ===== 屏幕类型 chooser dialog：三个可点击选项，选中项 primary 高亮 + 对勾（完整复刻 Neva）=====
    if (shapeChooserVisible) {
        AlertDialog(
            visible = true,
            onDismissRequest = { shapeChooserVisible = false },
            title = { DialogScaledDensity { Text("屏幕类型", textAlign = TextAlign.Center) } },
            content = {
                items(SHAPE_OPTIONS) { option ->
                    DialogScaledDensity {
                        val selected = state.screenShape == option.first
                        Card(
                            onClick = {
                                actions.setScreenShape(option.first)
                                shapeChooserVisible = false
                            },
                            colors = CardDefaults.cardColors(
                                containerColor = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceContainer,
                                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    option.second,
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f),
                                )
                                if (selected) Icon(Icons.Rounded.Check, contentDescription = null)
                            }
                        }
                    }
                }
            },
        )
    }
}

/** 屏幕类型取值 → 显示文案，索引与 CloudSettings.SCREEN_SHAPE_* 对应。 */
private fun screenShapeName(shape: Int): String = when (shape) {
    CloudSettings.SCREEN_SHAPE_ROUND -> "圆屏"
    CloudSettings.SCREEN_SHAPE_SQUARE -> "方屏"
    else -> "跟随系统"
}

/** 屏幕类型选项：first 与 CloudSettings.SCREEN_SHAPE_* 对应。 */
private val SHAPE_OPTIONS = listOf(
    CloudSettings.SCREEN_SHAPE_FOLLOW to "跟随系统",
    CloudSettings.SCREEN_SHAPE_ROUND to "圆屏",
    CloudSettings.SCREEN_SHAPE_SQUARE to "方屏",
)
