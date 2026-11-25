package com.xiaoliu.yuno.core.ui.transition

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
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
 * 一镜到底（3.0.6-r）：像桌面图标打开 App。
 *
 * 3.0.5-r 真机反馈：太快、太廉价；封面先到顶、再像卷轴往下展开，两段接力很生硬。
 * 现在宿主用**线性时间**驱动 0→1，每一层在自己的时间区间里套自己的曲线，彼此重叠：
 *
 *  打开（620ms）
 *   * 封面外框（左/上/右/封面底边）：时间 0 → 0.70，(0.3, 0, 0, 1) —— 起步柔、落点稳。
 *   * 窗口下沿展开：时间 **0.10** → 0.95 —— 封面刚起飞就开始往下拉，飞到一半已展开约三成。
 *     下沿 = lerp(封面当前底边, 屏幕底, 展开)，始终跟在正在飞的封面下面，不脱节、不露空白。
 *   * 返回键 / 顶部压暗 / 封面底部渐隐：时间 0.35 → 1 —— 起飞那一帧是一张干净的卡片。
 *
 *  返回（560ms，同样重叠倒放）
 *   * 下沿先收（0 → 0.75），返回键 / 压暗 / 渐隐先干脆收掉（0 → 0.45）；
 *   * 封面晚一点开始缩（0.15 → 1），收尾减速落回卡片；落地那一帧窗口 = 卡片矩形，像素一致。
 *
 * 约定：详情页顶部是「满宽 1:1 封面、从页面 y=0 开始」（专辑 / 歌单 / 集合页同一版式）。
 */
object ContainerTransform {
    private val CoverEase = CubicBezierEasing(0.3f, 0f, 0f, 1f)
    private val UnrollEase = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
    private val RetractEase = CubicBezierEasing(0.4f, 0f, 1f, 1f)

    /** cover：外框从卡片到满宽；unroll：下沿展开；reveal：浮在封面上的东西 + 封面底部渐隐。 */
    data class Phases(val cover: Float, val unroll: Float, val reveal: Float)

    private fun seg(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)

    fun phases(p: Float, closing: Boolean): Phases {
        val t = p.coerceIn(0f, 1f)
        return if (!closing) {
            Phases(
                cover = CoverEase.transform(seg(t, 0f, 0.70f)),
                unroll = UnrollEase.transform(seg(t, 0.10f, 0.95f)),
                reveal = FastOutSlowInEasing.transform(seg(t, 0.35f, 1f))
            )
        } else {
            val u = 1f - t
            Phases(
                cover = 1f - CoverEase.transform(seg(u, 0.15f, 1f)),
                unroll = 1f - UnrollEase.transform(seg(u, 0f, 0.75f)),
                reveal = 1f - RetractEase.transform(seg(u, 0f, 0.45f))
            )
        }
    }

    /** 页面缩放起点：封面（边长 = 页宽）刚好以 Crop 方式铺满卡片。 */
    fun startScale(card: Rect, pageWidth: Float): Float =
        (max(card.width, card.height) / pageWidth).coerceIn(0.05f, 1f)

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** 裁剪窗（宿主坐标）。下沿不超出当前缩放后的页面底边，也不高于封面底边。 */
    fun window(card: Rect, w: Float, h: Float, ph: Phases): Rect {
        val c = ph.cover
        val s0 = startScale(card, w)
        val sc = s0 + (1f - s0) * c
        val ty = (card.center.y - s0 * w / 2f) * (1f - c)
        val pageBottom = ty + sc * h
        val coverBottom = lerp(card.bottom, w, c)
        val bottom = minOf(lerp(coverBottom, h, ph.unroll), pageBottom).coerceAtLeast(coverBottom)
        return Rect(lerp(card.left, 0f, c), lerp(card.top, 0f, c), lerp(card.right, w, c), bottom)
    }
}

/** 详情页里「浮在封面上」的东西读这个进度：0 = 只剩干净的封面，1 = 全部就位。 */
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
 * [progress] 必须是**线性时间**（各层曲线在 [ContainerTransform.phases] 里套）；
 * [closing] 区分打开 / 返回两套时间轴；[backShrink] 是预测性返回拖动进度（0..1）。
 */
@Composable
fun ContainerTransformBox(
    origin: Rect?,
    progress: () -> Float,
    modifier: Modifier = Modifier,
    closing: () -> Boolean = { false },
    backShrink: () -> Float = { 0f },
    cardCorner: Dp = 24.dp,
    content: @Composable () -> Unit
) {
    val cornerPx = with(LocalDensity.current) { cardCorner.toPx() }
    val reveal = remember(origin) {
        if (origin == null) ({ 1f }) else ({ ContainerTransform.phases(progress(), closing()).reveal })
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
                    val ph = ContainerTransform.phases(p, closing())
                    val win = ContainerTransform.window(o, size.width, size.height, ph)
                    val corner = cornerPx * (1f - ph.cover) + cornerPx * back
                    shape = WindowShape(win, corner)
                    clip = true
                    // 飞行时给一点浮起感，落地时收回 0（与卡片一致）
                    shadowElevation = 12.dp.toPx() * (1f - ph.cover) * ph.cover * 4f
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
                        val c = ContainerTransform.phases(progress(), closing()).cover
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
