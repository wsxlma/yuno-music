package com.xiaoliu.yuno.core.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.math.abs
import kotlin.math.min
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.DrawScope

// ======================= 【Apple Music 风格·仅歌词页使用】 =======================
// 旧版是每帧画三团径向渐变再挂 48dp 全屏 blur。耗电大头是那个全屏离屏模糊，
// 不是渐变本身；3.5.7 改成缓存位图后确实省了，但位图无法复刻三团各自沿不同
// 路线漂移的观感——用户看到的只是整张图在平移。
//
// 3.5.10-r：恢复原来的三条独立漂移路线，同时砍掉模糊和刷新频率：
//   · 三团仍是 5.5 / 7.0 / 8.5 秒的独立往返路径；
//   · 背景状态只按 15fps 更新（慢速色团足够），不跟 120Hz 屏幕逐帧；
//     3.6.8 起从 30fps 再砍半：色团 5.5~8.5s 才走一个来回，15fps 与 30fps 肉眼无差；
//   · 不挂 Modifier.blur —— 径向渐变本身就是柔边，省掉全屏离屏高斯；
//   · 暂停且控件隐藏时冻结，不空转。
// 这比旧版少一个全屏 RenderEffect，也少一半以上的背景更新次数。

private const val FLOW_FRAME_NS = 66_000_000L

/**
 * 歌词页专用：专辑主题色「颜料流动」背景。
 *
 * @param artworkUrl 保留参数（调用方无需改），本实现纯 palette 着色不再加载封面
 * @param palette   封面色板（vibrant / light / dominant 作三团颜料）
 * @param animated  显隐开关：大图沉浸模式/暂停且控件隐藏时冻结
 */
@Composable
fun AlbumBlurBackgroundGradientImpl(
    artworkUrl: String?,
    palette: ArtworkPalette,
    modifier: Modifier = Modifier,
    scrimAlpha: Float = 0.26f,
    animated: Boolean = true
) {
    // 秒数；用独立的低频时钟推进，不依赖 display refresh。
    val flowSeconds = remember { mutableFloatStateOf(2.75f) }

    LaunchedEffect(animated) {
        if (!animated) return@LaunchedEffect
        var startNs = 0L
        var lastTickNs = 0L
        while (true) {
            withFrameNanos { now ->
                // 从冻结时的相位继续，不跳回 0。
                if (startNs == 0L) {
                    startNs = now - (flowSeconds.floatValue * 1_000_000_000L).toLong()
                }
                if (lastTickNs == 0L || now - lastTickNs >= FLOW_FRAME_NS) {
                    lastTickNs = now
                    flowSeconds.floatValue = (now - startNs) / 1_000_000_000f
                }
            }
        }
    }

    // 5 色独立路线（周期 5.5~9.5s），色相差去重，避免两团近似色
    val flowColors = remember(palette) { flowPalette5(palette) }

    Box(modifier.clipToBounds()) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val t = flowSeconds.value
            // 5 色独立路线（周期 5.5~9.5s），色相差去重，避免两团近似色
            val phases = floatArrayOf(0f, 1.7f, 3.4f, 5.1f, 6.8f)
            val periods = floatArrayOf(4.5f, 5.5f, 6.5f, 7.5f, 8.5f)
            val axesX = floatArrayOf(0.58f, -0.52f, 0.50f, -0.42f, 0.40f)
            val axesY = floatArrayOf(0.36f, 0.46f, 0.28f, -0.32f, 0.42f)
            val baseX = floatArrayOf(0.18f, 0.86f, 0.66f, 0.30f, 0.74f)
            val baseY = floatArrayOf(0.24f, 0.14f, 0.68f, 0.40f, 0.20f)
            val radii = floatArrayOf(0.95f, 0.80f, 1.05f, 0.72f, 0.88f)
            val alphas = floatArrayOf(0.95f, 0.85f, 0.92f, 0.80f, 0.88f)

            // 深色底
            drawRect(palette.dark.blend(Color.Black, 0.35f))

            flowColors.forEachIndexed { i, color ->
                val phase = phases[i]
                val aX = triangle(t / periods[i] + phase)
                val aY = triangle(t / (periods[i] * 1.3f) + phase + 0.7f)
                blob(
                    color = glow(color),
                    center = Offset(w * (baseX[i] + axesX[i] * aX), h * (baseY[i] + axesY[i] * aY)),
                    radius = w * radii[i],
                    alpha = alphas[i]
                )
            }
            // 亮色高光：最亮两团再叠一轮更亮的核心，提亮画面
            blob(
                color = flowColors[1].boostSaturation(saturationFactor = 1.8f, valueFactor = 1.25f),
                center = Offset(w * (baseX[1] + axesX[1] * triangle(t / periods[1] + phases[1])),
                                h * (baseY[1] + axesY[1] * triangle(t / (periods[1] * 1.3f) + phases[1] + 0.7f))),
                radius = w * 0.42f,
                alpha = 0.55f
            )
            blob(
                color = flowColors[0].boostSaturation(saturationFactor = 1.8f, valueFactor = 1.25f),
                center = Offset(w * (baseX[0] + axesX[0] * triangle(t / periods[0] + phases[0])),
                                h * (baseY[0] + axesY[0] * triangle(t / (periods[0] * 1.3f) + phases[0] + 0.7f))),
                radius = w * 0.50f,
                alpha = 0.45f
            )

            // 底部线性压暗：给控制栏留阅读深度
            drawRect(
                Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        palette.dark.blend(Color.Black, 0.45f).copy(alpha = 0.85f)
                    ),
                    startY = h * 0.55f
                )
            )
        }

        // 压暗遮罩（保证歌词可读）
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
        )

        // 极轻噪点
        NoiseOverlay(Modifier.fillMaxSize(), intensity = 0.30f)
    }
}

/** 0→1→0 的三角波；对应旧版 RepeatMode.Reverse。 */
private fun triangle(x: Float): Float {
    val m = x % 2f
    return if (m <= 1f) m else 2f - m
}

/** 高饱和提纯 = 颜料质感（"没加水的颜料"） */
private fun glow(c: Color): Color = c.boostSaturation(saturationFactor = 1.5f, valueFactor = 1.05f)

/** 流动模式 5 色：面积加权色块优先，色相差 ≥25° 才收；dark 不进候选，每色抬亮度。 */
private fun flowPalette5(palette: ArtworkPalette): List<Color> {
    // 提亮：亮度低于下限的色向白插值抬亮（dark 不进候选，避免整片发深）
    fun lift(c: Color, min: Float): Color {
        val l = c.luminance()
        if (l >= min) return c
        val t = ((min - l) / (1f - l)).coerceIn(0f, 1f) * 0.65f
        return Color(
            red = c.red + (1f - c.red) * t,
            green = c.green + (1f - c.green) * t,
            blue = c.blue + (1f - c.blue) * t,
            alpha = c.alpha
        )
    }
    val candidates: List<Color> = palette.flowingSwatches().map { lift(it.color, 0.25f) } +
        listOf(
            lift(palette.vibrant, 0.30f),
            lift(palette.light, 0.40f),
            lift(palette.muted, 0.30f),
            lift(palette.dominant, 0.28f)
        )
    val out = ArrayList<Color>(5)
    fun hueOf(c: Color): Float {
        val a = FloatArray(3)
        android.graphics.Color.colorToHSV(c.toArgb(), a)
        return a[0]
    }
    fun distinctFrom(all: List<Color>, c: Color): Boolean =
        all.none { other ->
            val dh = abs(hueOf(c) - hueOf(other)) / 360f
            min(dh, 1f - dh) < 25f / 360f
        }
    candidates.forEach { c ->
        if (out.size < 5 && distinctFrom(out, c)) out += c
    }
    while (out.size < 5) out += lift(palette.dominant, 0.28f)
    return out
}

private fun DrawScope.blob(color: Color, center: Offset, radius: Float, alpha: Float) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                color.copy(alpha = alpha),
                color.copy(alpha = alpha * 0.55f),
                Color.Transparent
            ),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center
    )
}

/** 简单颜色混合 */
private fun Color.blend(other: Color, t: Float): Color = Color(
    red = red + (other.red - red) * t,
    green = green + (other.green - green) * t,
    blue = blue + (other.blue - blue) * t,
    alpha = alpha + (other.alpha - alpha) * t
)