package com.Nevkythera.NevBuddyWear.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.LazyListState
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.ScrollIndicatorDefaults
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.TimeTextDefaults

/**
 * 是否用「方屏样式」渲染对形状敏感的控件（顶部时间、滚动虫条、dialog 大按钮）。
 *
 * - true：直线时间、直线虫条、圆角矩形大按钮。
 * - false（默认）：保持官方圆屏现状——弧形 TimeText、弧形 ScrollIndicator、半圆 EdgeButton。
 *
 * 完整复刻 Neva 的 LocalSquareShape：官方 Wear 控件内部读 Configuration.isScreenRound()
 * （系统属性，App 无法改），故显式封装这三个控件、由本 local 决定渲染分支。
 * MainActivity 按「屏幕形状偏好 + 系统 isScreenRound」算出最终值并 provide。
 */
val LocalSquareShape = compositionLocalOf { false }

/**
 * 顶部时间：圆屏用官方弧形 [TimeText]；方屏掰直为居中的直线 Text。
 *
 * 仍用官方 TimeTextDefaults.rememberTimeSource 时间源（自动 12/24 小时制、按分钟对齐刷新），
 * 只是渲染成一条居中的直线 Text，颜色/字体沿用官方 timeTextStyle；
 * 背后垫官方 backgroundColor 圆角胶囊，保证压在列表内容之上依然清晰。
 */
@Composable
fun ShapeAwareTimeText() {
    if (LocalSquareShape.current) {
        val timeSource = TimeTextDefaults.rememberTimeSource(TimeTextDefaults.timeFormat())
        val time = timeSource.currentTime()
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Text(
                text = time,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier
                    .background(
                        color = TimeTextDefaults.backgroundColor(),
                        shape = RoundedCornerShape(50),
                    )
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    } else {
        TimeText()
    }
}

/**
 * 右侧滚动虫条：圆屏用官方弧形 [ScrollIndicator]；方屏掰直为水平居中的直线竖条。
 * 用在 ScreenScaffold(scrollIndicator = { ... }) 槽位里（该槽位是 BoxScope）。
 */
@Composable
fun ShapeAwareScrollIndicator(state: ScalingLazyListState) {
    if (LocalSquareShape.current) {
        Box(Modifier.fillMaxSize()) { StraightScalingScrollIndicator(state) }
    } else {
        ScrollIndicator(state)
    }
}

/** 同上，普通 LazyList 版本（少数页面使用）。 */
@Composable
fun ShapeAwareScrollIndicator(state: LazyListState) {
    if (LocalSquareShape.current) {
        Box(Modifier.fillMaxSize()) { StraightLazyScrollIndicator(state) }
    } else {
        ScrollIndicator(state)
    }
}

/**
 * 方屏直线虫条（官方 M3E 掰直，动画/fraction 照搬官方 ScrollIndicator 语义）。
 * 这里基于通用「首项连续索引 / 总项数」计算 position/size fraction，与官方同构；
 * ScalingLazyColumn 特有 autoCentering 在 NevBuddy 未使用，故按可见项偏移估算。
 */
@Composable
private fun BoxScope.StraightScalingScrollIndicator(state: ScalingLazyListState) {
    val colors = ScrollIndicatorDefaults.colors()
    val positionAnim = remember { Animatable(0f) }
    val sizeAnim = remember { Animatable(0f) }
    LaunchedEffect(state) {
        var skipFirst = true
        snapshotFlow {
            val info = state.layoutInfo
            val items = info.visibleItemsInfo
            if (items.isEmpty()) {
                0f to 0f
            } else {
                val total = info.totalItemsCount.coerceAtLeast(1)
                val first = items.first().index.toFloat()
                val last = items.last().index.toFloat()
                val position = (first / total).coerceIn(0f, 1f)
                val size = ((last - first + 1f) / total).coerceIn(MIN_SIZE_FRACTION, MAX_SIZE_FRACTION)
                position to size
            }
        }.collectLatest { (pos, size) ->
            if (skipFirst) {
                positionAnim.snapTo(pos); sizeAnim.snapTo(size); skipFirst = false
            } else {
                launch { positionAnim.animateTo(pos, animationSpec = INDICATOR_ANIMATION) }
                launch { sizeAnim.animateTo(size, animationSpec = INDICATOR_ANIMATION) }
            }
        }
    }
    DrawStraightIndicator(colors, positionAnim.value, sizeAnim.value)
}

/** 方屏直线虫条：普通 LazyList 版本。 */
@Composable
private fun BoxScope.StraightLazyScrollIndicator(state: LazyListState) {
    val colors = ScrollIndicatorDefaults.colors()
    val positionAnim = remember { Animatable(0f) }
    val sizeAnim = remember { Animatable(0f) }
    LaunchedEffect(state) {
        var skipFirst = true
        snapshotFlow {
            val info = state.layoutInfo
            val items = info.visibleItemsInfo
            if (items.isEmpty()) {
                0f to 0f
            } else {
                val total = info.totalItemsCount.coerceAtLeast(1)
                val first = items.first().index.toFloat()
                val last = items.last().index.toFloat()
                val position = (first / total).coerceIn(0f, 1f)
                val size = ((last - first + 1f) / total).coerceIn(MIN_SIZE_FRACTION, MAX_SIZE_FRACTION)
                position to size
            }
        }.collectLatest { (pos, size) ->
            if (skipFirst) {
                positionAnim.snapTo(pos); sizeAnim.snapTo(size); skipFirst = false
            } else {
                launch { positionAnim.animateTo(pos, animationSpec = INDICATOR_ANIMATION) }
                launch { sizeAnim.animateTo(size, animationSpec = INDICATOR_ANIMATION) }
            }
        }
    }
    DrawStraightIndicator(colors, positionAnim.value, sizeAnim.value)
}

/** 真正画竖直直线虫条：居中的一条，三段（轨道/高亮/轨道），端帽圆角。 */
@Composable
private fun BoxScope.DrawStraightIndicator(
    colors: androidx.wear.compose.material3.ScrollIndicatorColors,
    position: Float,
    fraction: Float,
) {
    val indicatorWidth = if (LocalConfiguration.current.screenWidthDp >= 225) 6.dp else 5.dp
    Canvas(
        modifier = Modifier
            // 贴屏幕右侧边缘（方屏滚动虫条靠右，与官方圆屏弧形指示器位置语义一致）；
            // 留一点右边距避免与边缘/圆角相切。Canvas 内部 cx 仍按自身宽度中点计算。
            .align(Alignment.CenterEnd)
            .padding(end = 2.dp)
            .height(INDICATOR_HEIGHT + indicatorWidth)
            .width(indicatorWidth),
    ) {
        val w = indicatorWidth.toPx()
        val radius = w / 2f
        val cx = size.width / 2f
        val gapPx = w + GAP_HEIGHT.toPx()
        val drawableHeight = size.height - w
        val indicatorSize = fraction.coerceIn(0f, 1f)
        val start = position.coerceIn(0f, 1f) * (1f - indicatorSize)

        fun segment(yStart: Float, sweep: Float, color: Color) {
            if (sweep <= 0f) return
            val seg = sweep.coerceAtMost(drawableHeight - yStart)
            if (seg <= gapPx) {
                val f = (seg / gapPx).coerceIn(0f, 1f)
                drawCircle(color.copy(alpha = color.alpha * f), radius = radius * f,
                    center = Offset(cx, yStart + seg / 2f))
            } else {
                drawLine(color, Offset(cx, yStart + gapPx / 2f), Offset(cx, yStart + seg - gapPx / 2f),
                    strokeWidth = w, cap = StrokeCap.Round)
            }
        }
        val top = drawableHeight * start
        val mid = drawableHeight * indicatorSize
        val bottom = drawableHeight * (1f - indicatorSize - start)
        var y = radius
        segment(y, top, colors.trackColor); y += top
        segment(y, mid, colors.indicatorColor); y += mid
        segment(y, bottom, colors.trackColor)
    }
}

/**
 * dialog 大按钮：圆屏用官方半圆 [EdgeButton]；方屏改为普通圆角矩形 [Button]。
 * 两个控件的内容槽签名一致（RowScope），可直接透传。
 */
@Composable
fun SquareEdgeButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    if (LocalSquareShape.current) {
        Button(onClick = onClick, modifier = modifier, enabled = enabled, content = content)
    } else {
        EdgeButton(onClick = onClick, modifier = modifier, enabled = enabled, content = content)
    }
}

private val INDICATOR_HEIGHT = 50.dp
private val GAP_HEIGHT = 3.dp
private const val MIN_SIZE_FRACTION = 0.3f
private const val MAX_SIZE_FRACTION = 0.7f
/** 官方 PositionAnimationSpec 同款 easing（EasingStandard）。 */
private val INDICATOR_EASING: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val INDICATOR_ANIMATION = tween<Float>(durationMillis = 400, easing = INDICATOR_EASING)
