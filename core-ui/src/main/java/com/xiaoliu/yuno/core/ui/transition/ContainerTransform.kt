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
 * 一镜到底（3.0.8-r）：像桌面图标打开 App。
 *
 * 3.0.7-r 真机仍嫌生硬，逐条对症：
 *  * **没有圆角**：旧版 R 角跟着 cover 线性衰减，飞到 70% 就已经是方的。
 *    现在 R 角**整段都保持卡片圆角**，只在最后 12% 收平（[cornerAt]）。
 *  * **铺满之前渐变不显示**：旧版下沿要先越过「当前封面底边」才露出下面的东西，
 *    前半程窗口就只是一张方的封面。现在窗口下沿从第一帧就带一段**提前量**
 *    （[BOTTOM_LEAD]），封面底下那圈主题渐变始终露在窗口里，封面像"泡"在渐变色里。
 *  * **刚点会卡一下**：卡顿来自详情页首帧就画一张全屏 40dp 高斯模糊。
 *    现在宿主通过 [LocalDetailBackdrop] 把 cover 进度透给详情页，
 *    模糊只在窗口足够大时才挂上（见各页 CollectionHero），起飞那一帧是纯色。
 *  * **不能打断**：进度是 [androidx.compose.animation.core.Animatable]，
 *    打开途中返回会从当前值直接反向，不重头播。
 *
 * 时间轴（宿主用线性时间驱动 0→1，每层在自己的区间里套自己的曲线）：
 *  打开：封面外框 0→0.72；下沿 0.02→0.95；浮层 0.22→1
 *  返回：下沿 0→0.70；浮层 0→0.40；封面 0.18→1
 */
object ContainerTransform {
    private val CoverEase = CubicBezierEasing(0.3f, 0f, 0f, 1f)
    private val UnrollEase = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
    private val RetractEase = CubicBezierEasing(0.4f, 0f, 1f, 1f)

    /** 窗口下沿永远比封面底边多出的距离（占屏高比例）——让主题渐变一直露在窗口里 */
    private const val BOTTOM_LEAD = 0.16f

    /** cover：外框从卡片到满宽；unroll：下沿展开；reveal：浮在封面上的东西 + 封面底部渐隐。 */
    data class Phases(val cover: Float, val unroll: Float, val reveal: Float)

    private fun seg(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)

    fun phases(p: Float, closing: Boolean): Phases {
        val t = p.coerceIn(0f, 1f)
        return if (!closing) {
            Phases(
                cover = CoverEase.transform(seg(t, 0f, 0.72f)),
                unroll = UnrollEase.transform(seg(t, 0.02f, 0.95f)),
                reveal = FastOutSlowInEasing.transform(seg(t, 0.22f, 1f))
            )
        } else {
            val u = 1f - t
            Phases(
                cover = 1f - CoverEase.transform(seg(u, 0.18f, 1f)),
                unroll = 1f - UnrollEase.transform(seg(u, 0f, 0.70f)),
                reveal = 1f - RetractEase.transform(seg(u, 0f, 0.40f))
            )
        }
    }

    /**
     * 卡片圆角：**全程都是卡片圆角**，铺满之后也不收平（3.0.9-r 真机点名要的）。
     * 旧版飞一半就变直角、3.0.8-r 最后 12% 收平，都不对。
     */
    fun cornerAt(cover: Float, cardCorner: Float): Float = cardCorner

    /** 页面缩放起点：封面（边长 = 页宽）刚好以 Crop 方式铺满卡片。 */
    fun startScale(card: Rect, pageWidth: Float): Float =
        (max(card.width, card.height) / pageWidth).coerceIn(0.05f, 1f)

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    /**
     * 裁剪窗（宿主坐标）。
     *
     * 下沿 = 当前封面底边 + 一段提前量（随展开收成 0），并夹在「当前缩放后的页面底边」
     * 以内 —— 所以窗口里永远有内容，不会露出黑底；封面下方那圈渐变也一直在。
     */
    fun window(card: Rect, w: Float, h: Float, ph: Phases): Rect {
        val c = ph.cover
        val s0 = startScale(card, w)
        val sc = s0 + (1f - s0) * c
        val ty = (card.center.y - s0 * w / 2f) * (1f - c)
        val pageBottom = ty + sc * h
        val coverBottom = lerp(card.bottom, w, c)
        // ⚠️ 3.0.8-r 的 bug：下沿只在「封面底边 + 提前量」里算，铺满时仍是封面底边（= 屏宽），
        //    整页被裁到只剩封面 → 点开一片黑。必须往**屏幕底**插值，unroll = 1 时就是全屏。
        val lead = minOf(coverBottom + (h * BOTTOM_LEAD) * (1f - c), pageBottom)
        val bottom = lerp(lead, h, ph.unroll)
            .coerceAtMost(maxOf(pageBottom, coverBottom))
            .coerceAtLeast(coverBottom)
        return Rect(lerp(card.left, 0f, c), lerp(card.top, 0f, c), lerp(card.right, w, c), bottom)
    }
}

/** 详情页里「浮在封面上」的东西读这个进度：0 = 只剩干净的封面，1 = 全部就位。 */
val LocalDetailReveal = staticCompositionLocalOf<() -> Float> { { 1f } }

/**
 * 封面铺开的进度（= [ContainerTransform.Phases.cover]）。详情页用它决定
 * **什么时候才挂高斯模糊**：起飞那一帧就画全屏 40dp 模糊是"点下去卡一下"的主因。
 */
val LocalDetailBackdrop = staticCompositionLocalOf<() -> Float> { { 1f } }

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

/** 宿主坐标里的一扇圆角窗（播放页 sheet 与详情页共用同一套形状）。 */
fun windowShape(rect: Rect, cornerPx: Float): Shape = WindowShape(rect, cornerPx)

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
    val backdrop = remember(origin) {
        if (origin == null) ({ 1f }) else ({ ContainerTransform.phases(progress(), closing()).cover })
    }
    CompositionLocalProvider(
        LocalDetailReveal provides reveal,
        LocalDetailBackdrop provides backdrop
    ) {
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
                    val corner = ContainerTransform.cornerAt(ph.cover, cornerPx) + cornerPx * back
                    shape = WindowShape(win, corner)
                    clip = true
                    // 飞行时给一点浮起感，落地时收回 0（与卡片一致）
                    shadowElevation = 10.dp.toPx() * (1f - ph.cover) * ph.cover * 4f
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