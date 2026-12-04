package com.Nevkythera.NevBuddyWear.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyColumnDefaults
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.ScalingLazyListState

/**
 * 滚动容器是否「平铺」（列表项不做上下缩放 / 边缘淡出）。
 *
 * 由 MainActivity 按 `squareShape && flatListSetting` 计算后 provide（对齐 Neva）：
 * - 圆屏：恒 false → 官方 ScalingLazyColumn 缩放（近大远小，锚点为视口中心）。
 * - 方屏 + 「滚动容器平铺」开关开启：true → 传无缩放 scalingParams（平铺）。
 *
 * 平铺改为容器级 [ScalingLazyColumn] 的 [ScalingLazyColumnDefaults.scalingParams] 统一控制，
 * 不再依赖每张卡片传 transformation——彻底根除「关了平铺仍有卡片不缩放」的牛皮癣。
 */
val LocalFlatList = compositionLocalOf { false }

/**
 * 形状 / 平铺感知的 [ScalingLazyColumn]（完全照搬 Neva）。
 *
 * 所有页面的主列表统一走这里：缩放由容器按视口中心统一计算（展开卡片在边缘不会位移），
 * 仅按 [LocalFlatList] 决定 `scalingParams`——平铺开启时用无缩放参数，否则用官方默认（缩放）。
 *
 * 参数默认值与官方 ScalingLazyColumn 一致，调用方可按需覆盖。
 */
@Composable
fun ShapeAwareScalingLazyColumn(
    state: ScalingLazyListState,
    modifier: Modifier = Modifier,
    horizontalAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(4.dp, Alignment.Top),
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp),
    content: ScalingLazyListScope.() -> Unit,
) {
    ScalingLazyColumn(
        state = state,
        modifier = modifier,
        horizontalAlignment = horizontalAlignment,
        verticalArrangement = verticalArrangement,
        contentPadding = contentPadding,
        scalingParams = if (LocalFlatList.current) FLAT_SCALING_PARAMS else ScalingLazyColumnDefaults.scalingParams(),
        content = content,
    )
}

/**
 * 无缩放参数：边缘缩放/透明度都提到 1f，列表项从上到下等大、等不透明，
 * 即「平铺」——不再有靠近中心放大、靠近边缘缩小/淡出的效果。
 * 元素高度相关参数（min/maxElementHeight）保留官方默认，避免 0 跨度引入除零。
 */
private val FLAT_SCALING_PARAMS = ScalingLazyColumnDefaults.scalingParams(
    edgeScale = 1f,
    edgeAlpha = 1f,
)
