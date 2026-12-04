package com.Nevkythera.NevBuddyWear.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape

/**
 * 全局微光时钟：照搬官方 Wear M3 `placeholderShimmer` 的两点关键行为——
 * 1) 时长：800ms 扫光 + 2000ms 静止间隔（官方 `PLACEHOLDER_SHIMMER_DURATION_MS` /
 *    `PLACEHOLDER_SHIMMER_GAP_BETWEEN_ANIMATION_LOOPS_MS`，反编译 1.8.0-alpha04 确认同值）；
 * 2) 同步：官方用全局单例 `PlaceholderAnimationHelper` + `AnimationCoordinator` 让所有占位块
 *    共享同一帧时钟。这里用全局单例 [NevaShimmerClock] 的 frameMs，由 [NevaShimmerHost] 在
 *    setContent 顶层每帧写入；所有 nevaShimmer 在 draw 阶段读它——整屏一起闪、一起停，
 *    不会各卡片此起彼伏（也顺带满足「一个界面看起来只闪一次」）。
 *
 * dialog 是独立 window / 独立 composition，但仍读同一个 Kotlin 单例，故 dialog 内的微光同样同步。
 */
object NevaShimmerClock {
    const val SWEEP_MS = 800L
    const val GAP_MS = 2000L
    const val PERIOD_MS = SWEEP_MS + GAP_MS

    /** 全局共享的帧时间（单调时钟，ms）；由 [NevaShimmerHost] 唯一驱动写入。 */
    val frameMs = mutableLongStateOf(0L)

    /**
     * 当前扫光进度：
     * - -1f = 静止间隔（不画亮带）；
     * - 0f..1f = 800ms 扫光进度，线性。
     *
     * 用 `frameMs % PERIOD` 取相位，所有实例同一帧读到同一个值 → 完全同步。
     */
    fun progress(): Float {
        val phase = frameMs.longValue % PERIOD_MS
        return if (phase < SWEEP_MS) phase.toFloat() / SWEEP_MS else -1f
    }
}

/**
 * 全局唯一的微光帧时钟驱动，挂在 MainActivity 的 setContent 顶层。
 * 对应官方 `AnimationCoordinator`：一个全局帧循环持续推进 [NevaShimmerClock.frameMs]，
 * 自身不发射 UI，只让所有 [Modifier.nevaShimmer] 在 draw 阶段读到同一时钟。
 */
@Composable
fun NevaShimmerHost() {
    LaunchedEffect(Unit) {
        while (true) {
            withFrameMillis { now -> NevaShimmerClock.frameMs.longValue = now }
        }
    }
}

/**
 * Neva 微光扫光：一条柔和的斜向亮带，按官方节奏（800ms 扫光 + 2000ms 静止间隔）在全局
 * 同步时钟下扫过占位区域——整个界面所有微光条同一时刻一起闪、一起停。
 *
 * 用法：先铺一层 `PlaceholderDefaults.color` 底色（作为内容），再链式调用本 modifier；
 * 亮带画在内容之上并按 [shape] 裁剪。静止间隔内只留底色、不画亮带。淡入/淡出由外层
 * `.alpha()` 控制，与本组件无关。
 */
@Composable
fun Modifier.nevaShimmer(shape: Shape): Modifier {
    val highlight = Color.White.copy(alpha = SHIMMER_HIGHLIGHT_ALPHA)
    val transparent = Color.White.copy(alpha = 0f)
    return this
        .clip(shape)
        .drawWithContent {
            drawContent()
            // 在 draw 阶段读全局时钟：state 变化只触发重绘，不触发调用方重组，开销更低。
            val progress = NevaShimmerClock.progress()
            if (progress < 0f) return@drawWithContent // 2000ms 静止间隔：不画亮带
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@drawWithContent
            // 亮带中心从 -w 匀速扫到 2w；两端都在可视区外，循环 restart 时跳变不可见。
            val centerX = -w + (w * 3f) * progress
            val halfBand = w * SHIMMER_BAND_HALF_RATIO
            val brush = Brush.linearGradient(
                colors = listOf(transparent, highlight, transparent),
                start = Offset(centerX - halfBand, 0f),
                end = Offset(centerX + halfBand, h),
            )
            drawRect(brush = brush)
        }
}

/**
 * 执行中卡片的微光扫光：与 [nevaShimmer] 共用全局时钟与节奏（800ms 扫光 + 2000ms 静止），
 * 但两处关键差异专为核心对话流卡片设计：
 * 1) **层级在内容之下**：先画扫光带、再 drawContent()，文字/图标始终压在亮带之上，
 *    扫光只从内容背后掠过，不遮挡任何信息；
 * 2) **不铺灰色高亮底色**：只叠一层极淡的白色亮带，卡片沿用自身 containerColor，
 *    不会出现 placeholder 那种灰块。
 *
 * 用于「正在 XXX」「N 个步骤」等正在执行中的卡片。淡入/淡出由外层 .alpha() 控制。
 */
@Composable
fun Modifier.nevaShimmerBehindContent(shape: Shape): Modifier {
    val highlight = Color.White.copy(alpha = SHIMMER_HIGHLIGHT_ALPHA)
    val transparent = Color.White.copy(alpha = 0f)
    return this
        .clip(shape)
        .drawWithContent {
            // 在 draw 阶段读全局时钟：state 变化只触发重绘，不触发调用方重组。
            val progress = NevaShimmerClock.progress()
            if (progress >= 0f) {
                val w = size.width
                val h = size.height
                if (w > 0f && h > 0f) {
                    val centerX = -w + (w * 3f) * progress
                    val halfBand = w * SHIMMER_BAND_HALF_RATIO
                    val brush = Brush.linearGradient(
                        colors = listOf(transparent, highlight, transparent),
                        start = Offset(centerX - halfBand, 0f),
                        end = Offset(centerX + halfBand, h),
                    )
                    // 亮带先画：内容后画，天然位于内容层级之下。
                    drawRect(brush = brush)
                }
            }
            drawContent()
        }
}

private const val SHIMMER_HIGHLIGHT_ALPHA = 0.16f
private const val SHIMMER_BAND_HALF_RATIO = 0.45f
