package com.xiaoliu.yuno.core.ui.transition

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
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
                // 3.1.1-r 真机钦定的节奏（像 App 图标打开）：
                //   ① 起步只有封面；
                //   ② 封面往上飞的同时，下面像卷轴一样连续展开（不是等封面到顶才开始）；
                //   ③ 封面顶到顶、铺满的那一刻，卷轴**还没展开完**；
                //   ④ 剩下的再慢慢铺满。
                // 所以 unroll 从 0 就起跑、整段 0→1，而 cover 在 0.72 就结束了。
                unroll = UnrollEase.transform(seg(t, 0f, 1f)),
                reveal = FastOutSlowInEasing.transform(seg(t, 0.30f, 1f))
            )
        } else {
            val u = 1f - t
            Phases(
                cover = 1f - CoverEase.transform(seg(u, 0.18f, 1f)),
                unroll = 1f - UnrollEase.transform(seg(u, 0f, 0.45f)),
                // 收回时浮层/拼贴额外内容要一直跟着飞行层，直到源卡真正接管。
                // 旧版前 40% 就撤掉，最近七天卡会先从七圆跳成三圆，再在末帧交接。
                // 与 CoverHandoff 的最后 12% 交接保持同一时间轴。
                reveal = 1f - RetractEase.transform(seg(u, 0.88f, 1f))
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
    fun window(card: Rect, w: Float, h: Float, coverHeight: Float, ph: Phases): Rect {
        val c = ph.cover
        val s0 = startScale(card, w)
        val sc = s0 + (1f - s0) * c
        // ⚠️ 与内层 content 的 translationY 必须用**同一个封面真实高度**。
        // 旧版这里用屏宽 w，内层却用 coverH，竖版封面时窗口下沿和实际内容底边对不上，
        // 返回落地那一下就会跳 3~4px。
        val coverH = if (coverHeight > 0f) coverHeight else w
        val ty = (card.center.y - s0 * coverH / 2f) * (1f - c)
        val pageBottom = ty + sc * h
        // 封面底边：用**封面真实高度**（竖版封面比屏宽高），未知时退回屏宽
        val coverBottom = lerp(card.bottom, coverH, c)
        // 前半程窗口就停在封面底边（只见封面），最后一段才往屏幕底展开。
        // ⚠️ 铺满时必须等于 h：3.0.8-r 停在封面底边 → 整页被裁只剩封面。
        val bottom = lerp(coverBottom, h, ph.unroll)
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

/** 是否正在收起：详情页据此把列表滚回顶部，让缩回的窗口里始终是封面（而不是列表）。 */
val LocalDetailClosing = staticCompositionLocalOf<() -> Boolean> { { false } }

/** 跟着 [LocalDetailReveal] 淡入并轻微上移（绘制阶段读，不重组）。 */
fun Modifier.detailReveal(hideOnClosing: Boolean = false): Modifier = composed {
    val reveal = LocalDetailReveal.current
    val closing = LocalDetailClosing.current
    graphicsLayer {
        val v = reveal().coerceIn(0f, 1f)
        // 返回按钮不是页面内容的一部分：关闭首帧就消失，避免它跟着
        // 整页 reveal 慢慢下滑，和飞行封面/渐变形成两套时间轴。
        if (hideOnClosing && closing()) {
            alpha = 0f
            translationY = 0f
        } else {
            alpha = v
            translationY = (1f - v) * 24.dp.toPx()
        }
    }
}

/**
 * 详情页封面的真实高度（页面坐标 px）。各页封面通过 [reportCoverHeight] 上报，
 * 容器变换据此决定"前半程只露封面"时下沿停在哪。
 */
class CoverHeightHolder {
    var px by mutableFloatStateOf(0f)
}

val LocalDetailCoverHeight = staticCompositionLocalOf { CoverHeightHolder() }

/** 挂在封面那张图上：把自己的高度告诉容器变换。 */
fun Modifier.reportCoverHeight(): Modifier = composed {
    val holder = LocalDetailCoverHeight.current
    onSizeChanged { holder.px = it.height.toFloat() }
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
    /** 返回末段飞行层透明度；默认 1。源卡和详情页卡面样式差得远时用来做交接带。 */
    closingAlpha: () -> Float = { 1f },
    content: @Composable () -> Unit
) {
    val cornerPx = with(LocalDensity.current) { cardCorner.toPx() }
    val reveal = remember(origin) {
        if (origin == null) ({ 1f }) else ({ ContainerTransform.phases(progress(), closing()).reveal })
    }
    val backdrop = remember(origin) {
        if (origin == null) ({ 1f }) else ({ ContainerTransform.phases(progress(), closing()).cover })
    }
    val coverHolder = remember { CoverHeightHolder() }
    CompositionLocalProvider(
        LocalDetailReveal provides reveal,
        LocalDetailBackdrop provides backdrop,
        LocalDetailCoverHeight provides coverHolder,
        LocalDetailClosing provides closing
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
                    val win = ContainerTransform.window(o, size.width, size.height, coverHolder.px, ph)
                    val corner = ContainerTransform.cornerAt(ph.cover, cornerPx) + cornerPx * back
                    shape = WindowShape(win, corner)
                    clip = true
                    // 3.2.0-r：淡出**只看 p**，绝不看 closing。
                    //   3.1.4-r 用 closing() 判断：动画播完把 detailClosing 置回 false，
                    //   而退栈的详情页还会再被组合几百毫秒 → alpha 跳回 1 →
                    //   "一下有渐变、一下没有、抽好几下"。现在 p 单调，不可能反复。
                    // 返回全程保持不透明，直到详情宿主真正离开组合。
                    // p=0 时飞行层已与源卡重合；若此帧先把 alpha 置 0，NavHost
                    // 的退栈占时动画会露出一帧黑底。源卡交接由 CoverHandoff 统一完成。
                    // 打开仍保留前 12% 淡入，避免起飞第一帧闪出主页背景。
                    alpha = if (closing()) {
                        closingAlpha().coerceIn(0f, 1f)
                    } else {
                        (p / 0.12f).coerceIn(0f, 1f)
                    }
                    // 3.3.3-r：飞行中不挂阴影。动态 R 角窗口每帧都在变，
                    // 阴影会让这一层反复离屏重绘，是一镜到底掉帧的来源之一。
                    shadowElevation = 0f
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
                        // ⚠️ 竖向必须用**封面真实高度**：竖版封面比屏宽高，
                        //    按屏宽算会让起点偏上 → 返回落地时"下半截裁切"突然变成"上半截裁切"。
                        val coverH = if (coverHolder.px > 0f) coverHolder.px else w
                        translationX = (o.center.x - s0 * w / 2f) * (1f - c)
                        translationY = (o.center.y - s0 * coverH / 2f) * (1f - c)
                    }
            ) { content() }
        }
    }
}