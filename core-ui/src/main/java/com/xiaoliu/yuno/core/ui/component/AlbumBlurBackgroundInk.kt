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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

// ======================= 【泼墨路线·水墨质感】 =======================
// 封面取 5 色 → 每色一团「水墨」：
//   外围淡晕 + 多层浓墨核心（不规则轮廓）+ 辐射飞线 + 飞溅颗粒 + 向下滴痕
// 切歌时错峰「泼」出（easeOutBack 轻微过冲），泼完整体慢漂流动。
// 全部确定性随机（固定种子），形态稳定不闪；纯 Canvas，无 blur/位图；15fps。

private const val INK_FRAME_NS = 66_000_000L          // 15fps
private const val SPLASH_STAGGER = 0.12f              // 每色错峰
private const val SPLASH_DURATION = 0.9f              // 单墨泼出时长

/** 封面取 5 色：面积加权色块优先，不足用角色色补齐。 */
private fun inkColors(palette: ArtworkPalette): List<Color> {
    val candidates = palette.flowingSwatches().map { it.color } +
        listOf(palette.vibrant, palette.light, palette.muted, palette.dark, palette.dominant)
    val out = ArrayList<Color>(5)
    candidates.forEach { c ->
        if (out.size < 5 && out.none { it.toArgb() == c.toArgb() }) out += c
    }
    while (out.size < 5) out += palette.dominant
    return out
}

@Composable
fun AlbumBlurBackgroundInkImpl(
    artworkUrl: String?,
    palette: ArtworkPalette,
    modifier: Modifier = Modifier,
    scrimAlpha: Float = 0.26f,
    animated: Boolean = true
) {
    val colors = remember(palette) { inkColors(palette) }

    // 泼墨/流动共用时钟（15fps）；冻结相位可续跑
    val flowSeconds = remember { mutableFloatStateOf(2.75f) }
    LaunchedEffect(animated) {
        if (!animated) return@LaunchedEffect
        var startNs = 0L
        var lastTickNs = 0L
        while (true) {
            withFrameNanos { now ->
                if (startNs == 0L) {
                    startNs = now - (flowSeconds.floatValue * 1_000_000_000L).toLong()
                }
                if (lastTickNs == 0L || now - lastTickNs >= INK_FRAME_NS) {
                    lastTickNs = now
                    flowSeconds.floatValue = (now - startNs) / 1_000_000_000f
                }
            }
        }
    }

    Box(modifier.clipToBounds()) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val t = flowSeconds.value
            val short = minOf(w, h)

            // 深色底
            drawRect(palette.dark.inkBlend(Color.Black, 0.35f))

            colors.forEachIndexed { i, color ->
                val seed = (i * 7919 + 104729).toLong()

                // 泼墨进度：错峰，easeOutBack（轻微过冲更像"泼"）
                val splash = ((t - i * SPLASH_STAGGER) / SPLASH_DURATION).coerceIn(0f, 1f)
                if (splash <= 0f) return@forEachIndexed
                val c1 = 1.70158f
                val c3 = c1 + 1f
                val ease = 1f + c3 * (splash - 1f).pow(3) + c1 * (splash - 1f).pow(2)

                // 墨团中心：黄金角分布 + 慢漂（泼完后整体流动）
                val ang = i * 2.399963f
                val baseDist = short * (0.20f + 0.10f * inkTri(i * 0.71f))
                val driftT = t / (6f + i * 0.8f)
                val driftX = w * 0.09f * inkTri(driftT + i * 0.31f)
                val driftY = h * 0.07f * inkTri(driftT * 1.3f + i * 0.53f + 0.4f)
                val cx = w * 0.5f + baseDist * cos(ang) + driftX
                val cy = h * 0.5f + baseDist * sin(ang) + driftY
                val radius = short * (0.24f + 0.09f * inkTri(i * 0.37f)) *
                    (0.85f + 0.15f * inkTri(t / 11f + i * 0.37f))

                drawInkCluster(
                    color = color,
                    center = Offset(cx, cy),
                    radius = radius,
                    alpha = 0.9f,
                    seed = seed,
                    spread = ease
                )
            }

            // 底部线性压暗：给控制栏留阅读深度
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        palette.dark.inkBlend(Color.Black, 0.45f).copy(alpha = 0.55f)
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

/**
 * 一团水墨。确定性随机：同一 seed 每帧形态一致，只有整体位置/尺寸在流动。
 * spread = 泼墨展开进度（0.2→1.0），所有几何尺寸随它增长。
 */
private fun DrawScope.drawInkCluster(
    color: Color,
    center: Offset,
    radius: Float,
    alpha: Float,
    seed: Long,
    spread: Float
) {
    if (spread <= 0.05f) return
    val rnd = Random(seed)

    // 1) 外围淡晕：大半径极低 alpha，模拟纸上洇开的墨气
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                color.copy(alpha = alpha * 0.10f),
                color.copy(alpha = alpha * 0.04f),
                Color.Transparent
            ),
            center = center,
            radius = radius * 1.9f * spread
        ),
        radius = radius * 1.9f * spread,
        center = center
    )

    // 2) 主墨团：抖动顶点的多边形（不是圆），径向渐变填充，浓心淡边
    drawSplatPolygon(color, center, radius * spread, alpha, rnd)

    // 3) 卫星溅点：主墨旁 2~3 个小墨团，各自独立不规则形
    repeat(3) { s ->
        val a = rnd.nextFloat() * 2f * PI.toFloat()
        val d = radius * (1.05f + 0.55f * rnd.nextFloat())
        val sc = center + Offset(cos(a) * d, sin(a) * d)
        val sr = radius * (0.16f + 0.16f * rnd.nextFloat())
        drawSplatPolygon(color, sc, sr * spread, alpha * (0.45f + 0.3f * rnd.nextFloat()), rnd)
    }

    // 4) 辐射飞线：从墨团边缘向外甩出的细线，末端渐细
    repeat(16) {
        val a = rnd.nextFloat() * 2f * PI.toFloat()
        val startDist = radius * (0.30f + 0.15f * rnd.nextFloat()) * spread
        val len = radius * (0.40f + 0.9f * rnd.nextFloat()) * spread
        val start = center + Offset(cos(a) * startDist, sin(a) * startDist)
        val end = start + Offset(cos(a) * len, sin(a) * len)
        val wdt = 1.2f + rnd.nextFloat() * 2.0f
        val lineAlpha = alpha * (0.25f + 0.28f * rnd.nextFloat())
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(color.copy(alpha = lineAlpha), Color.Transparent),
                start = start,
                end = end
            ),
            start = start,
            end = end,
            strokeWidth = wdt,
            cap = StrokeCap.Round
        )
    }

    // 5) 飞溅颗粒：墨团周围的散点，大小不一
    repeat(48) {
        val a = rnd.nextFloat() * 2f * PI.toFloat()
        val dist = radius * (0.40f + 1.30f * rnd.nextFloat()) * spread
        val dotR = radius * (0.008f + 0.030f * rnd.nextFloat())
        val p = center + Offset(cos(a) * dist, sin(a) * dist)
        drawCircle(
            color = color.copy(alpha = alpha * (0.22f + 0.5f * rnd.nextFloat())),
            radius = dotR,
            center = p
        )
    }

    // 6) 滴痕：从墨团底部向下流淌的细线（重力感）
    repeat(3) {
        val x = center.x + (rnd.nextFloat() - 0.5f) * radius * 1.1f
        val y0 = center.y + radius * (0.32f + 0.15f * rnd.nextFloat()) * spread
        val len = radius * (0.22f + 0.7f * rnd.nextFloat()) * spread
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(
                    color.copy(alpha = alpha * 0.46f),
                    color.copy(alpha = alpha * 0.10f)
                ),
                start = Offset(x, y0),
                end = Offset(x, y0 + len)
            ),
            start = Offset(x, y0),
            end = Offset(x, y0 + len),
            strokeWidth = 1.8f + rnd.nextFloat() * 2.4f,
            cap = StrokeCap.Round
        )
    }
}

/**
 * 一团不规则墨迹：绕中心生成 12~16 个抖动顶点的闭合多边形，
 * 径向渐变填充（中心浓、边缘淡）——观感是泼出的墨团，不是几何圆。
 */
private fun DrawScope.drawSplatPolygon(
    color: Color,
    center: Offset,
    radius: Float,
    alpha: Float,
    rnd: Random
) {
    // 16~22 个顶点，半径起伏 0.40~1.15，角度额外抖动 —— 轮廓彻底不规则
    val n = 16 + rnd.nextInt(7)
    val path = Path()
    var first = true
    repeat(n) { i ->
        val a = i * 2f * PI.toFloat() / n + (rnd.nextFloat() - 0.5f) * 0.9f
        val r = radius * (0.40f + 0.75f * rnd.nextFloat())
        val p = center + Offset(cos(a) * r, sin(a) * r)
        if (first) { path.moveTo(p.x, p.y); first = false } else path.lineTo(p.x, p.y)
    }
    path.close()

    // 长短变形：整团随机旋转 + 纵向拉伸/压缩，墨团不再是正圆观感
    val rot = rnd.nextFloat() * 2f * PI.toFloat()
    val stretchY = 0.7f + 0.6f * rnd.nextFloat()
    rotate(rot, pivot = center) {
        scale(1f, stretchY, pivot = center) {
            drawPath(
                path = path,
                brush = Brush.radialGradient(
                    colors = listOf(
                        color.copy(alpha = alpha),
                        color.copy(alpha = alpha * 0.55f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius * 1.15f
                )
            )
        }
    }
}

/** 0→1→0 的三角波；对应 RepeatMode.Reverse。 */
private fun inkTri(x: Float): Float {
    val m = x % 2f
    return if (m <= 1f) m else 2f - m
}

/** 简单颜色混合 */
private fun Color.inkBlend(other: Color, t: Float): Color = Color(
    red = red + (other.red - red) * t,
    green = green + (other.green - green) * t,
    blue = blue + (other.blue - blue) * t,
    alpha = alpha + (other.alpha - alpha) * t
)
