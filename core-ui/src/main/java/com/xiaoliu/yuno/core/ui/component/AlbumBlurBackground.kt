package com.xiaoliu.yuno.core.ui.component

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.BlurMaskFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.produceState
import coil3.request.ImageRequest
import coil3.size.Scale
import coil3.imageLoader
import coil3.toBitmap

// ======================= 【A/B 分发】 =======================
// USE_INK_FLOW = true  → 泼墨路线（默认）：封面取 5 色 → 不规则墨团 + 卫星墨点
//                        错峰渐显（泼墨）→ 慢速漂移流动；15fps，纯径向渐变。
// USE_CACHED_FLOW = true → 位图缓存路线（实验保留，观感不达标暂不启用）
// 两者都 false → 回退到 3.6.0 的三团径向渐变实现
//               （AlbumBlurBackgroundGradientImpl，原样保留）。
// 三个实现签名一致，FullPlayerScreen 无需改动；回退 = 改常量重出包。
private const val USE_INK_FLOW = true
private const val USE_CACHED_FLOW = false

const val ARTWORK_FLOW_SIZE = 100

/**
 * 歌词页专用：专辑主题色「颜料流动」背景。
 *
 * @param artworkUrl 封面地址；null 或加载失败时回退到纯 palette 渐变实现
 * @param palette   封面色板
 * @param animated  显隐开关：暂停且控件隐藏时冻结，不空转
 */
@Composable
fun AlbumBlurBackground(
    artworkUrl: String?,
    palette: ArtworkPalette,
    modifier: Modifier = Modifier,
    scrimAlpha: Float = 0.26f,
    animated: Boolean = true,
    style: BackgroundStyle? = null
) {
    // 设置里二选一：泼洒（水墨）/ 流动（渐变路线）；编译期常量保留用于紧急回退
    val effectiveStyle = style ?: BackgroundStylePref.style
    when {
        USE_INK_FLOW && effectiveStyle == BackgroundStyle.INK ->
            AlbumBlurBackgroundInkImpl(artworkUrl, palette, modifier, scrimAlpha, animated)
        USE_CACHED_FLOW ->
            AlbumBlurBackgroundCached(artworkUrl, palette, modifier, scrimAlpha, animated)
        else ->
            AlbumBlurBackgroundGradientImpl(artworkUrl, palette, modifier, scrimAlpha, animated)
    }
}

// ======================= 【新方案：缓存位图流动】 =======================

/**
 * 切歌时一次性处理封面：
 *   Coil 以 100×100 解码 → 边缘羽化（径向渐变 DST_IN 去方块）→ BlurMaskFilter 柔和模糊。
 * 之后播放期不再碰像素，只做 transform。
 */
@Composable
private fun rememberProcessedArtwork(url: String?): androidx.compose.ui.graphics.ImageBitmap? {
    val context = LocalContext.current
    val bitmap = produceState<Bitmap?>(initialValue = null, url) {
        // 空地址/空白直接跳过，不发请求
        if (url.isNullOrBlank()) return@produceState
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(ARTWORK_FLOW_SIZE, ARTWORK_FLOW_SIZE)
            .scale(Scale.FILL)
            .build()
        // execute 是同步阻塞加载，必须离开主线程，否则封面一慢就 ANR 闪退
        value = runCatching {
            withContext(Dispatchers.IO) {
                val raw = context.imageLoader.execute(request).image
                raw?.toBitmap()?.let { processArtwork(it) }
            }
        }.getOrNull()
    }.value
    return bitmap?.asImageBitmap()
}

/** 降采样 + 羽化 + 一次模糊，返回可缓存的柔化位图。 */
private fun processArtwork(src: Bitmap): Bitmap? {
    val size = ARTWORK_FLOW_SIZE

    // Coil 3 默认解码成硬件位图（HARDWARE），软件 Canvas 画不了 ——
    // 崩溃点 "Software rendering doesn't support hardware bitmaps" 就是这里，
    // 先复制成软件副本再处理。
    val softwareSrc = if (src.config == Bitmap.Config.HARDWARE) {
        src.copy(Bitmap.Config.ARGB_8888, false)
    } else {
        src
    }
    if (softwareSrc.width <= 0 || softwareSrc.height <= 0) return null

    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)

    // 1) 画原始封面（Coil 已按 100×100 解码，这里显式缩放到目标尺寸，不依赖自然尺寸）
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    canvas.drawBitmap(
        softwareSrc,
        android.graphics.Rect(0, 0, softwareSrc.width, softwareSrc.height),
        android.graphics.Rect(0, 0, size, size),
        paint
    )

    // 2) 羽化：径向渐变 DST_IN，中心不透明 → 边缘透明，去掉方块硬边
    val feather = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
        shader = RadialGradient(
            size / 2f, size / 2f, size * 0.72f,
            intArrayOf(-1, 0),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), feather)

    // 3) 一次柔和模糊（100×100 上 MaskFilter 是微秒级），柔边"颜料"质感
    val blur = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        maskFilter = BlurMaskFilter(size * 0.09f, BlurMaskFilter.Blur.NORMAL)
    }
    canvas.drawBitmap(out, 0f, 0f, blur)
    return out
}

@Composable
private fun AlbumBlurBackgroundCached(
    artworkUrl: String?,
    palette: ArtworkPalette,
    modifier: Modifier = Modifier,
    scrimAlpha: Float = 0.26f,
    animated: Boolean = true
) {
    val processed = rememberProcessedArtwork(artworkUrl)

    // 封面缺失/加载失败 → 纯 palette 渐变兜底，观感不回退到旧版黑底
    if (processed == null) {
        AlbumBlurBackgroundGradientImpl(artworkUrl, palette, modifier, scrimAlpha, animated)
        return
    }

    // 切歌交叉淡入：旧位图淡出、新位图淡入，避免突变
    var previous by remember { mutableStateOf(processed) }
    var fade = 1f
    LaunchedEffect(processed) {
        if (processed != previous) {
            previous = processed
            fade = 0f
            var lastNs = 0L
            while (fade < 1f) {
                withFrameNanos { now ->
                    if (lastNs == 0L || now - lastNs >= 33_000_000L) {
                        lastNs = now
                        fade = (fade + 0.08f).coerceAtMost(1f)
                    }
                }
            }
        }
    }

    // 低频时钟（30fps），冻结相位可续跑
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
                if (lastTickNs == 0L || now - lastTickNs >= 33_000_000L) {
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

            // 深色底
            drawRect(palette.dark.blend(Color.Black, 0.35f))

            // 位图层：预放大 1.28 倍居中，rotate ±3.2° / scale 呼吸 1.0↔1.07
            // —— 对角线仍覆盖全屏，旋转不露底
            val s1 = triangle(t / 20f)
            val s2 = triangle(t / 16f + 0.37f)
            val coverScale = 1.28f
            val bmpW = w * coverScale
            val bmpH = h * coverScale
            val rot = 3.2f * triangle(t / 24f)
            val breathe = 1f + 0.07f * s2

            rotate(rot, pivot = center) {
                scale(breathe, breathe, pivot = center) {
                    drawImage(
                        image = previous,
                        topLeft = center - Offset(bmpW / 2f, bmpH / 2f),
                        alpha = 1f - fade
                    )
                    drawImage(
                        image = processed,
                        topLeft = center - Offset(bmpW / 2f, bmpH / 2f),
                        alpha = fade
                    )
                }
            }

            // 颜料罩层：两团 palette 渐变反向慢漂，盖在封面之上补"流动路线"
            val a1 = triangle(t / 8f)
            val a2 = triangle(t / 10f + 0.5f)
            blob(
                color = glow(palette.vibrant),
                center = Offset(w * (0.30f + 0.30f * a1), h * (0.20f + 0.24f * a2)),
                radius = w * 0.75f,
                alpha = 0.65f * (0.6f + 0.4f * s1)
            )
            blob(
                color = glow(palette.dominant),
                center = Offset(w * (0.72f - 0.26f * a2), h * (0.62f + 0.18f * a1)),
                radius = w * 0.85f,
                alpha = 0.55f
            )

            // 底部线性压暗：给控制栏留阅读深度
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        palette.dark.blend(Color.Black, 0.45f).copy(alpha = 0.55f)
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

/** 0→1→0 的三角波；对应 RepeatMode.Reverse。 */
private fun triangle(x: Float): Float {
    val m = x % 2f
    return if (m <= 1f) m else 2f - m
}

/** 高饱和提纯 = 颜料质感（"没加水的颜料"） */
private fun glow(c: Color): Color = c.boostSaturation(saturationFactor = 1.5f, valueFactor = 1.05f)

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
