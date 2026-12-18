@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.Nevkythera.NevBuddyWear.presentation.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.toPath
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.star
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 空心圆环形变加载指示器 —— 外观与动画完整照搬「微思应用商店 3.7.2-CE」APK。
 *
 * ## APK 反编译还原的动画规格（pr1 / hy / nr1 / en1 / zm0）
 * 四个 `rememberInfiniteTransition().animateFloat` 动画：
 * - **Rotation**：`animateFloat(0→360, tween(2000ms, LinearEasing), Restart)` —— 整体匀速旋转，2000ms/圈。
 * - **MorphProgress**：`keyframes(8000ms)`，4 步×2000ms；每步前 500ms 用 `CubicBezier(0.4,0,0.2,1)`
 *   形变到下一形状、后 1500ms 停留。
 * - **HeadProgress**：`keyframes(2000ms)`：`0@0 (easing 0.4,0,0.2,1)` → `1@2000`，弧头。
 * - **TailProgress**：`keyframes(2000ms)`：`0@0 → 0@500 → 1@2000`，弧尾延迟 500ms。
 *
 * ## 绘制（pr1.ii + hy.ll）
 * - Head/Tail 进度各自映射成角度 `progress*360 - 90`，再用 `hy.ll`（361 点几何角度采样）
 *   换成路径距离 `headDist`/`tailDist`。
 * - 高亮弧从 `tailDist` 正向画到 `headDist`，最小弧长 15%（0.15625×total）。
 * - **关键**：弧头/弧尾都在朝同一方向推进（Tail 只是滞后 500ms），故伸缩时不会反向位移；
 *   这区别于早期「弧头钉死起点 + 只改弧长」的写法（那个才会反方向抽动）。
 * - 用官方 DashPathEffect 沿闭合路径裁切（phase=-tailDist），形变帧上绝不产生横跨形状的乱线。
 *
 * @param diameter 直径；默认 48.dp（对齐 APK / Wear M3 标准），全应用统一用此值
 * @param strokeWidth 描边宽度；null（默认）时按直径 8% 计算（描边随直径等比加粗）
 */
@Composable
fun MorphingRingIndicator(
    modifier: Modifier = Modifier,
    color: Color,
    diameter: Dp = 48.dp,
    strokeWidth: Dp? = null,
    /** 动画速度倍率：1f 为正常；<1f 慢放（调试/展示用）。默认 1f 不影响生产调用。 */
    speed: Float = 1f,
) {
    val effectiveStroke = strokeWidth ?: (diameter * 0.08f)
    val safeSpeed = speed.coerceIn(0.1f, 10f)
    val rotationMs = (ROTATION_DURATION_MS / safeSpeed).toInt().coerceAtLeast(16)
    val morphStepMs = (MORPH_STEP_MS / safeSpeed).toInt().coerceAtLeast(4)
    val morphMs = morphStepMs * MORPH_STEPS
    val morphDeformMs = (morphStepMs * 0.25f).toInt().coerceAtLeast(1).coerceAtMost(morphStepMs)
    val headTailMs = (HEAD_TAIL_DURATION_MS / safeSpeed).toInt().coerceAtLeast(16)
    val tailDelayMs = (TAIL_DELAY_MS / safeSpeed).toInt().coerceIn(1, headTailMs - 1)

    // 4 形状序列（对齐 APK）：12 顶点圆、4/8/5 角星（innerRadius 0.4/0.6/0.7），normalized 保证尺寸一致。
    val shapes = remember {
        listOf(
            RoundedPolygon.circle(numVertices = 12),
            RoundedPolygon.star(
                numVerticesPerRadius = 4,
                innerRadius = 0.4f,
                rounding = CornerRounding(0.4f),
            ),
            RoundedPolygon.star(
                numVerticesPerRadius = 8,
                innerRadius = 0.6f,
                rounding = CornerRounding(0.15f),
            ),
            RoundedPolygon.star(
                numVerticesPerRadius = 5,
                innerRadius = 0.7f,
                rounding = CornerRounding(0.2f),
            ),
        ).map { it.normalized() }
    }
    // 首尾相接成环：circle→star4→star8→star5→circle
    val morphSequence = remember(shapes) {
        buildList {
            for (i in shapes.indices) {
                add(Morph(shapes[i], shapes[(i + 1) % shapes.size]))
            }
        }
    }

    // ===== 四个动画全部照搬微思 APK（en1 case 14/15/16 + hy.java line 2686-2702）=====
    val infiniteTransition = rememberInfiniteTransition()

    // 1) Rotation：tween(2000ms, LinearEasing) 0→360，整体匀速旋转（用户要求）。
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(rotationMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
    )

    // 2) MorphProgress：keyframes 8000ms，4 步×2000ms。
    //    每步 i：i*2000→i/4；(i*2000+500)→(i+1)/4 用 CubicBezier(0.4,0,0.2,1)；(i+1)*2000→(i+1)/4。
    val morphProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = morphMs
                for (i in 0 until MORPH_STEPS) {
                    val stepStart = i * morphStepMs
                    val stepEnd = (i + 1) * morphStepMs
                    val target = (i + 1) / MORPH_STEPS.toFloat()
                    if (i == 0) 0f at stepStart
                    target at (stepStart + morphDeformMs) using MORPH_EASING
                    target at stepEnd
                }
            },
            repeatMode = RepeatMode.Restart,
        ),
    )

    // 3) HeadProgress：keyframes 2000ms，0@0（easing）→1@2000。弧头，全程正向推进。
    val headProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = headTailMs
                0f at 0 using MORPH_EASING
                1f at headTailMs
            },
            repeatMode = RepeatMode.Restart,
        ),
    )

    // 4) TailProgress：keyframes 2000ms，0@0 →0@500 →1@2000。弧尾延迟 500ms，
    //    因此弧长 = headDist-tailDist 稳定在约 15%，伸缩来自循环切换而非反向抽动。
    val tailProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = headTailMs
                0f at 0 using MORPH_EASING
                0f at tailDelayMs using MORPH_EASING
                1f at headTailMs
            },
            repeatMode = RepeatMode.Restart,
        ),
    )

    Canvas(modifier = modifier.size(diameter)) {
        // 形变：morphProgress(0..1) × 形状数 → 当前 Morph 序号 + 段内进度（对应 pr1.ii line 42-50）。
        val scaled = morphProgress * morphSequence.size
        val index = scaled.toInt().coerceIn(0, morphSequence.size - 1)
        val frac = (scaled - index).coerceIn(0f, 1f)
        val path = Path()
        morphSequence[index].toPath(progress = frac, path = path, startAngle = 0)
        // 测量后二次缩放：无论 toPath 输出多大，都精确落进画布的 82%，绝不裁切。
        processPath(path, size, fill = 0.82f)

        val stroke = Stroke(width = effectiveStroke.toPx(), cap = StrokeCap.Round)

        // 形状自带 -90° + 整体匀速旋转；高亮弧位移由 Head/Tail 双进度独立承担。
        rotate(BASE_ROTATION + rotation) {
            // 底层：完整空心轮廓（alpha=0.5），对应 APK track。
            drawPath(path = path, color = color.copy(alpha = 0.5f), style = stroke)

            val pm = PathMeasure().apply { setPath(path, false) }
            val total = pm.length
            if (total > 0f) {
                val c = size.center
                // Head/Tail 进度 → 几何角度（APK: progress*360-90）→ 路径距离（hy.ll 361 点采样）。
                val tailDist = distanceAtAngle(pm, total, c.x, c.y, tailProgress * 360f - 90f)
                val headDist = distanceAtAngle(pm, total, c.x, c.y, headProgress * 360f - 90f)
                // 弧长 = headDist 相对 tailDist 的正向距离（wrap）；不足 15% 时把 tail 回退保证最短可见。
                var arc = (headDist - tailDist + total) % total
                var start = tailDist
                val minArc = MIN_ARC_RATIO * total
                if (arc < minArc) {
                    arc = minArc
                    start = (headDist - minArc + total) % total
                }
                // DashPathEffect 沿闭合路径从 start 画 arc 长，phase=-start 使首段 on 从 tailDist 开始。
                // Skia 自动裁切+环绕，形变帧上绝不产生 getSegment 那种横跨形状的乱线。
                val highlightStroke = Stroke(
                    width = effectiveStroke.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(arc, total - arc), -start),
                )
                drawPath(path = path, color = color, style = highlightStroke)
            }
        }
    }
}

/**
 * 复刻 APK `hy.ll`：扫描 0..360 共 361 个采样点，每点用 Compose `getPosition` 取路径坐标、
 * 算相对中心的单位方向，与目标角度的 (cos,sin) 比对，返回匹配最好的路径距离。
 * 注：Compose PathMeasure 没有 framework 的 getPosTan，只有 getPosition(distance): Offset。
 */
private fun distanceAtAngle(
    pm: PathMeasure,
    total: Float,
    cx: Float,
    cy: Float,
    angleDeg: Float,
): Float {
    val rad = Math.toRadians(angleDeg.toDouble())
    val targetCos = Math.cos(rad).toFloat()
    val targetSin = Math.sin(rad).toFloat()
    var bestDist = 0f
    var bestScore = Float.MAX_VALUE
    for (i in 0..360) {
        val d = i / 360f * total
        // Compose PathMeasure 没有 getPosTan（那是 Android framework 的），只有 getPosition(distance): Offset。
        val pos = pm.getPosition(d)
        val dx = pos.x - cx
        val dy = pos.y - cy
        val len = max(sqrt(dx * dx + dy * dy), 1f)
        val ux = dx / len
        val uy = dy / len
        val score = (ux - targetCos) * (ux - targetCos) + (uy - targetSin) * (uy - targetSin)
        if (score < bestScore) {
            bestScore = score
            bestDist = d
        }
    }
    return bestDist
}

/** APK 对每个形状 postRotate(-90°)，统一叠加到绘制旋转。 */
private const val BASE_ROTATION = -90f

// ===== 微思 APK 动画数值（反编译 en1/zm0/hy，勿回退成官方 CircularProgressIndicator 参数）=====
/** Rotation：2000ms 转一圈（tween 线性）。 */
private const val ROTATION_DURATION_MS = 2000
/** MorphProgress：8000ms = 4 步 × 2000ms。 */
private const val MORPH_DURATION_MS = 8000
private const val MORPH_STEPS = 4
private const val MORPH_STEP_MS = 2000
/** 每步前 500ms 形变、后 1500ms 停留。 */
private const val MORPH_DEFORM_MS = 500
/** Head/Tail 进度周期 2000ms，Tail 延迟 500ms。 */
private const val HEAD_TAIL_DURATION_MS = 2000
private const val TAIL_DELAY_MS = 500
/** 高亮弧最小占比 0.15625（APK 的 15%）。 */
private const val MIN_ARC_RATIO = 0.15625f
/** APK zm0.i = CubicBezierEasing(0.4, 0, 0.2, 1)。 */
private val MORPH_EASING = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

/**
 * 按「当前路径实际包围盒」缩放到画布的 [fill] 比例并居中。
 * 不用固定 scaleFactor——那样 circle/star（半径 1）会超出画布被裁切；
 * 这里先测量再缩放，任何 toPath 输出都能精确落进画布。
 */
private fun processPath(path: Path, size: Size, fill: Float) {
    val bounds = path.getBounds()
    val span = max(bounds.width, bounds.height)
    if (span > 0f) {
        val s = (size.minDimension * fill) / span
        val matrix = Matrix()
        matrix.reset()
        matrix.scale(x = s, y = s)
        path.transform(matrix)
    }
    path.translate(size.center - path.getBounds().center)
}
