package com.Nevkythera.NevBuddyWear.presentation.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight

/**
 * 会话列表项的「形变外壳」：按官方 TransformingLazyColumn 标准，给每个 item 施加
 * `Modifier.transformedHeight`（高度随滚动位置形变）+ `graphicsLayer`（内容/容器缩放淡出）。
 *
 * 与 ScalingLazyColumn 的容器级缩放不同，TransformingLazyColumn 的形变是**逐 item** 的，
 * 因此每个会话卡片都必须套这一层，才能拿到「近大远小 / 边缘淡出」的官方观感。
 *
 * - [enabled]=false（平铺开关开启）：不加任何形变 modifier，列表项等大平铺。
 * - [spec]：官方 [TransformationSpec]（响应式 / ReduceMotion 自动降级）。
 *
 * 用法（在 TransformingLazyColumn 的 item/items lambda 内）：
 * ```
 * items(timeline, key = { it.key }) { item ->
 *     ChatItemSurface(scope = this, spec = spec, enabled = enabled) {
 *         MessageBubble(item.message, ...)
 *     }
 * }
 * ```
 */
@Composable
fun TransformingLazyColumnItemScope.ChatItemSurface(
    spec: TransformationSpec,
    enabled: Boolean,
    content: @Composable () -> Unit,
) {
    val scope = this
    val modifier = if (enabled) {
        Modifier
            .transformedHeight(scope = scope, transformationSpec = spec)
            .graphicsLayer {
                with(scope.SurfaceTransformation(spec)) {
                    applyContentTransformation()
                    applyContainerTransformation()
                }
            }
    } else {
        Modifier
    }
    androidx.compose.foundation.layout.Box(modifier = modifier.fillMaxWidth()) {
        content()
    }
}
