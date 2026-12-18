package com.Nevkythera.NevBuddyWear.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberOverscrollEffect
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
import androidx.wear.compose.foundation.LocalReduceMotion
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.ScrollIndicatorDefaults
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.TimeTextDefaults
import kotlin.math.absoluteValue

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
 * 同上，TransformingLazyColumn 版本（会话页使用）。
 * 方屏掰直虫条沿用官方 TransformingLazyColumnStateAdapter 的小数索引算法，
 * 保证 position/size 与官方圆屏 ScrollIndicator 完全同相。
 */
@Composable
fun ShapeAwareScrollIndicator(state: androidx.wear.compose.foundation.lazy.TransformingLazyColumnState) {
    if (LocalSquareShape.current) {
        Box(Modifier.fillMaxSize()) { StraightTransformingScrollIndicator(state) }
    } else {
        ScrollIndicator(state)
    }
}

/** 方屏直线虫条：TransformingLazyColumn 版本（算法照搬官方 adapter，画法复用 DrawStraightIndicator）。 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun BoxScope.StraightTransformingScrollIndicator(
    state: androidx.wear.compose.foundation.lazy.TransformingLazyColumnState,
) {
    val colors = ScrollIndicatorDefaults.colors()
    val overscrollEffect = rememberOverscrollEffect()
    val reduceMotion = LocalReduceMotion.current

    // 小数首/末可见项索引：照搬官方 TransformingLazyColumnStateAdapter（line 930-970）。
    fun decimalFirstIndex(info: androidx.wear.compose.foundation.lazy.TransformingLazyColumnLayoutInfo): Float =
        info.visibleItems.firstOrNull()?.let { first ->
            val isFirst = first.index == 0
            val extra = if (isFirst) info.beforeContentPadding else 0
            val size = (first.offset - extra).coerceAtMost(0).toFloat()
            val fraction = size / (first.transformedHeight + extra).coerceAtLeast(1).toFloat()
            first.index.toFloat() - fraction
        } ?: 0f

    fun decimalLastIndex(info: androidx.wear.compose.foundation.lazy.TransformingLazyColumnLayoutInfo): Float =
        info.visibleItems.lastOrNull()?.let { last ->
            val isLast = last.index == info.totalItemsCount - 1
            val extra = if (isLast) info.afterContentPadding else 0
            val size = (info.viewportSize.height - last.offset).coerceIn(0, last.transformedHeight + extra)
            val fraction = size.toFloat() / (last.transformedHeight + extra).coerceAtLeast(1).toFloat()
            last.index.toFloat() + fraction
        } ?: 0f

    val fractionCache = remember { FractionCache() }
    fun sizeFraction(info: androidx.wear.compose.foundation.lazy.TransformingLazyColumnLayoutInfo): Float {
        if (info.visibleItems.isEmpty()) return 0f
        if (fractionCache.previousItemsCount != info.totalItemsCount) {
            fractionCache.previousItemsCount = info.totalItemsCount
            fractionCache.sizeFraction = ((decimalLastIndex(info) - decimalFirstIndex(info)) /
                info.totalItemsCount.toFloat().coerceAtLeast(1f))
                .coerceIn(MIN_SIZE_FRACTION, MAX_SIZE_FRACTION)
        }
        return fractionCache.sizeFraction
    }

    fun applyOverscroll(size: Float): Float {
        val fraction = readOverscrollFraction(overscrollEffect)
        if (fraction == 0f || reduceMotion) return size
        val atEdge = (fraction < 0f && !state.canScrollForward) ||
            (fraction > 0f && !state.canScrollBackward)
        return if (atEdge) {
            (size - OVERSCROLL_SHRINK_FRACTION *
                OVERSCROLL_EASING.transform(fraction.absoluteValue.coerceAtMost(1f)))
                .coerceIn(0f, 1f)
        } else size
    }

    val positionAnim = remember { Animatable(0f) }
    val sizeAnim = remember { Animatable(0f) }
    LaunchedEffect(state) {
        var skipFirst = true
        snapshotFlow {
            val info = state.layoutInfo
            val first = decimalFirstIndex(info)
            val distanceFromEnd = info.totalItemsCount - decimalLastIndex(info)
            val position = if (first + distanceFromEnd == 0f) 0f
                else (first / (first + distanceFromEnd)).coerceIn(0f, 1f)
            Pair(position, applyOverscroll(sizeFraction(info)))
        }.collectLatest { (pos, size) ->
            if (skipFirst) {
                positionAnim.snapTo(pos); sizeAnim.snapTo(size); skipFirst = false
            } else {
                launch { positionAnim.animateTo(pos, animationSpec = ScrollIndicatorDefaults.PositionAnimationSpec) }
                launch { sizeAnim.animateTo(size, animationSpec = ScrollIndicatorDefaults.PositionAnimationSpec) }
            }
        }
    }
    DrawStraightIndicator(colors, positionAnim.value, sizeAnim.value)
}

/**
 * 方屏直线虫条（官方 M3E 掰直，动画/fraction 完全照搬官方 [ScrollIndicator] / Neva 最新实现）。
 *
 * 关键 bug 修复：旧版用「离散首项 index / total」算 position，划到底时 first 最大只到
 * total-可见项数，position < 1，高亮段永远到不了底部 = 位移错位。正解是用**连续小数索引**
 * （首/末项按 offset 与视口边缘算比例），positionFraction = first / (first + 距末项距离)，
 * 划到底时距末项距离→0 → position→1，高亮段精确贴合轨道底部。
 * - sizeFraction 只在 totalItemsCount 变化时重算（缓存），避免可见项数波动导致虫条抽搐；
 * - 过冲压缩：滑到边界继续拖动时缩短虫条（反射读 internal overscrollFraction）。
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun BoxScope.StraightScalingScrollIndicator(state: ScalingLazyListState) {
    val colors = ScrollIndicatorDefaults.colors()
    val overscrollEffect = rememberOverscrollEffect()
    val reduceMotion = LocalReduceMotion.current

    // 十进制首/末可见项索引：取值为 [n, n+1]，用 offset/size 与视口边缘算比例，连续无跳变。
    fun decimalFirstIndex(info: androidx.wear.compose.foundation.lazy.ScalingLazyListLayoutInfo): Float {
        val items = info.visibleItemsInfo
        if (items.isEmpty()) return 0f
        val first = items.first()
        val isFirst = first.index == 0
        val beforePadding = if (isFirst) info.beforeContentPadding + info.beforeAutoCenteringPadding else 0
        // 默认 anchorType=ItemCenter：offset 是 item 中心相对视口中心，起点 = offset - size/2。
        val firstStart = first.offset - first.size / 2f - beforePadding
        val viewportStart = -(info.viewportSize.height / 2f)
        val invisible = ((viewportStart - firstStart) / (first.size + beforePadding).coerceAtLeast(1))
            .coerceAtLeast(0f)
        return first.index.toFloat() + invisible
    }

    fun decimalLastIndex(info: androidx.wear.compose.foundation.lazy.ScalingLazyListLayoutInfo): Float {
        val items = info.visibleItemsInfo
        if (items.isEmpty()) return 0f
        val last = items.last()
        val isLast = last.index == info.totalItemsCount - 1
        val afterPadding = if (isLast) info.afterContentPadding + info.afterAutoCenteringPadding else 0
        // 末项终点 = offset + size/2（ItemCenter）。
        val lastEnd = last.offset + last.size / 2f + afterPadding
        val viewportEnd = info.viewportSize.height / 2f
        val fraction = (1f - (lastEnd - viewportEnd) / last.size.coerceAtLeast(1)).coerceAtMost(1f)
        return last.index.toFloat() + fraction
    }

    // sizeFraction 只在总数变化时重算（官方缓存语义，不随可见项数波动）。
    // 用普通对象缓存（而非 Compose State），避免 snapshotFlow 内写 State 触发重组。
    val fractionCache = remember { FractionCache() }
    fun sizeFraction(info: androidx.wear.compose.foundation.lazy.ScalingLazyListLayoutInfo): Float {
        if (info.visibleItemsInfo.isEmpty()) return 0f
        if (fractionCache.previousItemsCount != info.totalItemsCount) {
            fractionCache.previousItemsCount = info.totalItemsCount
            fractionCache.sizeFraction = ((decimalLastIndex(info) - decimalFirstIndex(info)) /
                info.totalItemsCount.toFloat().coerceAtLeast(1f))
                .coerceIn(MIN_SIZE_FRACTION, MAX_SIZE_FRACTION)
        }
        return fractionCache.sizeFraction
    }

    // 官方 applyOverscrollIfRequired：滑到边界仍继续拖动时压缩虫条长度。
    fun applyOverscroll(size: Float): Float {
        val fraction = readOverscrollFraction(overscrollEffect)
        if (fraction == 0f || reduceMotion) return size
        val atEdge = (fraction < 0f && !state.canScrollForward) ||
            (fraction > 0f && !state.canScrollBackward)
        return if (atEdge) {
            (size - OVERSCROLL_SHRINK_FRACTION *
                OVERSCROLL_EASING.transform(fraction.absoluteValue.coerceAtMost(1f)))
                .coerceIn(0f, 1f)
        } else size
    }

    val positionAnim = remember { Animatable(0f) }
    val sizeAnim = remember { Animatable(0f) }
    LaunchedEffect(state) {
        var skipFirst = true
        snapshotFlow {
            val info = state.layoutInfo
            val first = decimalFirstIndex(info)
            val distanceFromEnd = info.totalItemsCount - decimalLastIndex(info)
            val position = if (first + distanceFromEnd == 0f) 0f
                else (first / (first + distanceFromEnd)).coerceIn(0f, 1f)
            Pair(position, applyOverscroll(sizeFraction(info)))
        }.collectLatest { (pos, size) ->
            if (skipFirst) {
                positionAnim.snapTo(pos); sizeAnim.snapTo(size); skipFirst = false
            } else {
                launch { positionAnim.animateTo(pos, animationSpec = ScrollIndicatorDefaults.PositionAnimationSpec) }
                launch { sizeAnim.animateTo(size, animationSpec = ScrollIndicatorDefaults.PositionAnimationSpec) }
            }
        }
    }
    DrawStraightIndicator(colors, positionAnim.value, sizeAnim.value)
}

/** 方屏直线虫条：普通 LazyList 版本（连续小数索引，与 Scaling 版同构）。 */
@Composable
private fun BoxScope.StraightLazyScrollIndicator(state: LazyListState) {
    val colors = ScrollIndicatorDefaults.colors()
    val overscrollEffect = rememberOverscrollEffect()
    val reduceMotion = LocalReduceMotion.current
    val fractionCache = remember { FractionCache() }

    // LazyList 的 offset 是相对视口顶部（ItemStart 锚定），与 Scaling 的 ItemCenter 不同。
    fun decimalFirstIndex(info: androidx.compose.foundation.lazy.LazyListLayoutInfo): Float {
        val items = info.visibleItemsInfo
        if (items.isEmpty()) return 0f
        val first = items.first()
        val invisible = ((info.beforeContentPadding - first.offset).toFloat() /
            first.size.coerceAtLeast(1)).coerceAtLeast(0f)
        return first.index.toFloat() + invisible
    }

    fun decimalLastIndex(info: androidx.compose.foundation.lazy.LazyListLayoutInfo): Float {
        val items = info.visibleItemsInfo
        if (items.isEmpty()) return 0f
        val last = items.last()
        val viewportEnd = info.viewportSize.height - info.afterContentPadding
        val fraction = (1f - ((last.offset + last.size) - viewportEnd).toFloat() /
            last.size.coerceAtLeast(1)).coerceAtMost(1f)
        return last.index.toFloat() + fraction
    }

    fun sizeFraction(info: androidx.compose.foundation.lazy.LazyListLayoutInfo): Float {
        if (info.visibleItemsInfo.isEmpty()) return 0f
        if (fractionCache.previousItemsCount != info.totalItemsCount) {
            fractionCache.previousItemsCount = info.totalItemsCount
            fractionCache.sizeFraction = ((decimalLastIndex(info) - decimalFirstIndex(info)) /
                info.totalItemsCount.toFloat().coerceAtLeast(1f))
                .coerceIn(MIN_SIZE_FRACTION, MAX_SIZE_FRACTION)
        }
        return fractionCache.sizeFraction
    }

    fun applyOverscroll(size: Float): Float {
        val fraction = readOverscrollFraction(overscrollEffect)
        if (fraction == 0f || reduceMotion) return size
        val atEdge = (fraction < 0f && !state.canScrollForward) ||
            (fraction > 0f && !state.canScrollBackward)
        return if (atEdge) {
            (size - OVERSCROLL_SHRINK_FRACTION *
                OVERSCROLL_EASING.transform(fraction.absoluteValue.coerceAtMost(1f)))
                .coerceIn(0f, 1f)
        } else size
    }

    val positionAnim = remember { Animatable(0f) }
    val sizeAnim = remember { Animatable(0f) }
    LaunchedEffect(state) {
        var skipFirst = true
        snapshotFlow {
            val info = state.layoutInfo
            val first = decimalFirstIndex(info)
            val distanceFromEnd = info.totalItemsCount - decimalLastIndex(info)
            val position = if (first + distanceFromEnd == 0f) 0f
                else (first / (first + distanceFromEnd)).coerceIn(0f, 1f)
            Pair(position, applyOverscroll(sizeFraction(info)))
        }.collectLatest { (pos, size) ->
            if (skipFirst) {
                positionAnim.snapTo(pos); sizeAnim.snapTo(size); skipFirst = false
            } else {
                launch { positionAnim.animateTo(pos, animationSpec = ScrollIndicatorDefaults.PositionAnimationSpec) }
                launch { sizeAnim.animateTo(size, animationSpec = ScrollIndicatorDefaults.PositionAnimationSpec) }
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

/**
 * 反射读取官方 material3 internal 类 `OffsetOverscrollEffect.overscrollFraction`。
 * Kotlin 侧 internal 不可跨包访问，但 JVM 层是 public final class + public getter，
 * 故用 Java 反射读取，行为与官方源码一致；任何异常安全降级为 0f（无过冲压缩）。
 * 需配合 proguard-rules.pro 的 keep（见 Neva 同名规则）。
 */
private fun readOverscrollFraction(effect: Any?): Float {
    if (effect == null) return 0f
    return try {
        val method = effect.javaClass.getMethod("getOverscrollFraction")
        method.isAccessible = true
        (method.invoke(effect) as? Number)?.toFloat() ?: 0f
    } catch (_: Throwable) {
        0f
    }
}

// 官方 ScrollIndicatorDefaults internal 常量同值（照搬 Neva）：
// indicatorHeight=50.dp、gapHeight=3.dp、min/maxSizeFraction=0.3/0.7、overscrollShrinkSizeFraction=0.1。
private val INDICATOR_HEIGHT = 50.dp
private val GAP_HEIGHT = 3.dp
private const val MIN_SIZE_FRACTION = 0.3f
private const val MAX_SIZE_FRACTION = 0.7f
private const val OVERSCROLL_SHRINK_FRACTION = 0.1f
/** 官方 OverscrollEasing = CubicBezierEasing(0f, 0f, 0.3f, 1f)（源码 line 1222）。 */
private val OVERSCROLL_EASING: androidx.compose.animation.core.Easing =
    androidx.compose.animation.core.CubicBezierEasing(0f, 0f, 0.3f, 1f)

/** sizeFraction 缓存：普通字段，只在总数变化时重算，避免每次重组波动导致虫条抽搐。 */
private class FractionCache {
    var sizeFraction: Float = 0f
    var previousItemsCount: Int = 0
}
