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
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.rememberTransformationSpec

/**
 * 滚动容器是否「平铺」（列表项不做上下缩放 / 边缘淡出）。
 *
 * 由 MainActivity 按 `squareShape && flatListSetting` 计算后 provide（对齐 Neva）：
 * - 圆屏：恒 false → 官方形变 / 缩放（近大远小，锚点为视口中心）。
 * - 方屏 + 「滚动容器平铺」开关开启：true → 无缩放 / 无形变（平铺）。
 *
 * 两种容器都读这个 local：
 * - [ShapeAwareScalingLazyColumn] 用容器级 scalingParams 控制；
 * - [chatTransformationSpec] 用 item 级 TransformationSpec 控制（TransformingLazyColumn）。
 */
val LocalFlatList = compositionLocalOf { false }

/**
 * 形状 / 平铺感知的 [ScalingLazyColumn]（完全照搬 Neva）。
 *
 * 仍被「控制页」等使用；会话页已改用官方 [androidx.wear.compose.foundation.lazy.TransformingLazyColumn]。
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

/**
 * 会话页（TransformingLazyColumn）是否给列表项套用形变。
 *
 * 与 [LocalFlatList] 反向联动：平铺开启时不套形变（列表项等大平铺），
 * 否则套用官方推荐的响应式形变（近大远小 + 边缘淡出）。调用方据此决定是否
 * 对每个 item 施加 `transformedHeight` + `SurfaceTransformation`。
 */
@Composable
fun chatItemTransformationEnabled(): Boolean = !LocalFlatList.current

/**
 * 官方推荐的响应式形变 spec：大/小屏自动选参，系统「减少动态效果」时内部自动降级为 NoOp。
 * 仅在 [chatItemTransformationEnabled] 为 true 时取用，否则无需形变。
 */
@Composable
fun rememberChatTransformationSpec(): TransformationSpec = rememberTransformationSpec()
