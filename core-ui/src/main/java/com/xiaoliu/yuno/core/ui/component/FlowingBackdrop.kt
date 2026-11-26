package com.xiaoliu.yuno.core.ui.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * 流动取色底（3.3.8-r，抽自主页「最近七天最常听」）。
 *
 * 每张封面各出一团代表色，径向渐变缓慢漂移，不做平均、不挂高斯模糊：
 * 三团时与旧实现逐帧一致；五团时按同样的圆周相位均分。
 *
 * @param darken 顶部再压一层薄黑，保证白字/玻璃上的文字可读
 * @param maxColors 最多取几团（歌单底部三行用 5 首）
 */
@Composable
fun FlowingArtworkBackdrop(
    palette: ArtworkPalette,
    modifier: Modifier = Modifier,
    darken: Float = 0.18f,
    maxColors: Int = 5
) {
    val colors = remember(palette, maxColors) {
        val list = palette.swatches.take(maxColors).map { it.color.boostSaturation(1.25f, 1.05f) }
        if (list.size >= 3) list else list + List(3 - list.size) { palette.dominant }
    }
    val transition = rememberInfiniteTransition(label = "flowingBackdrop")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(7000, easing = LinearEasing), RepeatMode.Reverse),
        label = "flowingBackdropT"
    )
    Canvas(modifier) {
        drawRect(Color.Black)
        val w = size.width
        val h = size.height
        val twoPi = (2.0 * Math.PI).toFloat()
        // 旧实现 3 团时半径步进是 0.10；这里按“总步进 0.20”均分，3 团仍是 0.10。
        val radiusStep = 0.20f / (colors.size - 1).coerceAtLeast(1)
        val phaseStep = twoPi / colors.size
        colors.forEachIndexed { i, c ->
            val phase = i * phaseStep
            val cx = w * (0.32f + 0.30f * sin(twoPi * t + phase).toFloat())
            val cy = h * (0.50f + 0.42f * cos(twoPi * (t * 0.73f) + phase * 1.3f).toFloat())
            val r = max(w, h) * (0.62f + radiusStep * i)
            drawCircle(
                brush = Brush.radialGradient(
                    0f to c.copy(alpha = 0.92f),
                    0.45f to c.copy(alpha = 0.55f),
                    1f to Color.Transparent,
                    center = Offset(cx, cy),
                    radius = r
                ),
                radius = r,
                center = Offset(cx, cy)
            )
        }
        if (darken > 0f) drawRect(Color.Black.copy(alpha = darken))
    }
}