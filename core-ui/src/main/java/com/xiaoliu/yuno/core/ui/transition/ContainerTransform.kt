package com.xiaoliu.yuno.core.ui.transition

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.max

/**
 * 一镜到底（3.0.5-r）：像桌面图标打开 App。
 *
 * 旧版把整张详情页等比缩到卡片宽 → 起点是一张「迷你整页」（标题、按钮、歌单全在，比卡片高得多），
 * 看起来像凭空出现一页再放大；返回时也是缩回迷你页再淡出。现在：
 *  * 外框就是卡片：裁剪窗从卡片矩形插值到全屏，窗外什么都不画；全程不透明，不淡入淡出。
 *  * 第一帧 = 卡片上那张封面：页面按「封面刚好铺满卡片」缩放（Crop，非方卡居中裁）。
 *  * 两段：进度 0→[COVER_END] 只有封面带着框长到满宽；[REVEAL_START]→1 窗口下沿往下拉开，
 *    标题 / 按钮 / 歌单露出来，浮在封面上的返回键和顶部压暗同时淡入。
 *  * 返回沿同一条进度倒放：先收控件，再缩封面，最后严丝合缝落回卡片。
 *
 * 约定：详情页顶部是「满宽 1:1 封面、从页面 y=0 开始」（专辑 / 歌单 / 集合页同一版式）。
 */
object ContainerTransform {
    const val COVER_END = 0.6f
    const val REVEAL_START = 0.45f

    fun coverPhase(p: Float): Float = (p / COVER_END).coerceIn(0f, 1f)

    fun revealPhase(p: Float): Float = ((p - REVEAL_START) / (1f - REVEAL_START)).coerceIn(0f, 1f)

    /** 页面缩放起点：封面（边长 = 页宽）刚好以 Crop 方式铺满卡片。 */
    fun startScale(card: Rect, pageWidth: Float): Float =
        (max(card.width, card.height) / pageWidth).coerceIn(0.05f, 1f)

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** 裁剪窗（页面外层坐标）。 */
    fun window(card: Rect, w: Float, h: Float, p: Float): Rect {
        val c = coverPhase(p)
        val r = revealPhase(p)
        val coverBottom = lerp(card.bottom, w, c)
        return Rect(
            lerp(card.left, 0f, c),
            lerp(card.top, 0f, c),
            lerp(card.right, w, c),
            lerp(coverBottom, h, r)
        )
    }
}

/** 详情页里「封面之外」的东西读这个进度：0 = 只剩封面，1 = 全部就位。 */
val LocalDetailReveal = staticCompositionLocalOf<() -> Float> { { 1f } }

/** 跟着 [LocalDetailReveal] 淡入并轻微上移（绘制阶段读，不重组）。 */
fun Modifier.detailReveal(): Modifier = composed {
    val reveal = LocalDetailReveal.current
    graphicsLayer {
        val v = reveal().coerceIn(0f, 1f)
        alpha = v
        translationY = (1f - v) * 24.dp.toPx()
    }
}

private class WindowShape(private val rect: Rect, private val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(rect, CornerRadius(corner, corner)))
}

/**
 * 详情页的容器变换宿主。[origin] = 被点卡片在本宿主坐标里的矩形；null 时退化为轻微侧滑 + 渐显。
 * [backShrink] 是预测性返回拖动进度（0..1），整体再缩一点、圆角长出来。
 */
@Composable
fun ContainerTransformBox(
    origin: Rect?,
    progress: () -> Float,
    modifier: Modifier = Modifier,
    backShrink: () -> Float = { 0f },
    cardCorner: Dp = 24.dp,
    content: @Composable () -> Unit
) {
    val cornerPx = with(LocalDensity.current) { cardCorner.toPx() }
    val reveal = remember(origin) {
        if (origin == null) ({ 1f }) else ({ ContainerTransform.revealPhase(progress()) })
    }
    CompositionLocalProvider(LocalDetailReveal provides reveal) {
        Box(
            modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = progress()
                    val back = backShrink().coerceIn(0f, 1f)
                    val o = origin
                    if (o == null || size.width <= 0f) {
                        alpha = p.coerceIn(0f, 1f)
                        translationX = (1f - p) * 64.dp.toPx()
                        val s = (0.96f + 0.04f * p) * (1f - 0.1f * back)
                        scaleX = s
                        scaleY = s
                        return@graphicsLayer
                    }
                    val win = ContainerTransform.window(o, size.width, size.height, p)
                    val corner = cornerPx * (1f - ContainerTransform.coverPhase(p)) + cornerPx * back
                    shape = WindowShape(win, corner)
                    clip = true
                    val s = 1f - 0.1f * back
                    scaleX = s
                    scaleY = s
                }
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val o = origin ?: return@graphicsLayer
                        if (size.width <= 0f) return@graphicsLayer
                        val c = ContainerTransform.coverPhase(progress())
                        val w = size.width
                        val s0 = ContainerTransform.startScale(o, w)
                        val sc = s0 + (1f - s0) * c
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = sc
                        scaleY = sc
                        // 起点：封面中心对准卡片中心（Crop 居中裁）；终点：左上角 (0,0)
                        translationX = (o.center.x - s0 * w / 2f) * (1f - c)
                        translationY = (o.center.y - s0 * w / 2f) * (1f - c)
                    }
            ) { content() }
        }
    }
}
