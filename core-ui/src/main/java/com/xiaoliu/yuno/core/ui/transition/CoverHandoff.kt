package com.xiaoliu.yuno.core.ui.transition

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import coil3.compose.AsyncImage
import kotlin.math.roundToInt

/**
 * 一镜到底（卡片 → 详情页）的封面交接（3.0.2-r）。
 *
 * 卡片被点下时把封面在根坐标里的矩形 [offer] 出来；导航宿主在打开详情页时 [take]。
 * 用 CompositionLocal 注入，feature 模块之间互不依赖（依赖倒置 + 单向依赖）。
 * 交接只在点击后很短时间内有效，过期或 key 不对就退化为普通转场。
 */
class CoverHandoff {
    data class Offer(
        /** 具体是哪一张卡（同一张专辑可能出现多次，用格子 key 区分） */
        val key: String,
        /** 导航用的匹配 key（专辑/歌单 id） */
        val matchKey: String,
        val rect: Rect,
        val url: String,
        val atMs: Long,
        /** 源卡自己的圆角；不传则宿主按 24dp 处理 */
        val cornerPx: Float = 0f,
        /** 返回末段让飞行层淡出、源卡淡入，给不同卡面样式一个交接带 */
        val returnFade: Boolean = false
    )

    private var pending: Offer? = null

    /**
     * 3.0.6-r：正在一镜到底的卡片 key。起飞时设上、落回卡片那一帧清掉；
     * 卡片读到自己的 key 就 alpha = 0 —— 返回时不再「飞回来的图和原图叠在一起再卡一下」。
     */
    var hiddenKey by mutableStateOf<String?>(null)

    /**
     * 关闭最后 12% 的源卡渐显进度：0 = 完全隐藏，1 = 完全是源卡。
     * 飞行层在 p→0 时 alpha 同步降到 0，二者交叉，避免封面位置出现一帧黑底/边框突现。
     */
    var reveal by mutableFloatStateOf(0f)

    fun offer(
        key: String,
        rect: Rect,
        url: String,
        cornerPx: Float = 0f,
        returnFade: Boolean = false,
        /** 默认和 key 相同；墙上的格子用独立 key 隐藏，但详情仍按专辑/歌单 id 匹配 */
        matchKey: String = key
    ) {
        if (rect.width < 2f || rect.height < 2f || url.isBlank()) return
        pending = Offer(
            key = key,
            matchKey = matchKey,
            rect = rect,
            url = url,
            atMs = System.currentTimeMillis(),
            cornerPx = cornerPx,
            returnFade = returnFade
        )
    }

    fun take(key: String): Offer? {
        val o = pending ?: return null
        pending = null
        if (o.matchKey != key) return null
        if (System.currentTimeMillis() - o.atMs > VALID_MS) return null
        return o
    }

    private companion object {
        const val VALID_MS = 800L
    }
}

/** null = 当前宿主不支持一镜到底，卡片照常点击。 */
val LocalCoverHandoff = staticCompositionLocalOf<CoverHandoff?> { null }

/**
 * 飞行中的方形封面。
 *
 * 图片按终点边长 [imagePx] 只测量、解码一次；飞行中只改外框位置、尺寸和圆角，
 * 内部图片用 graphicsLayer 等比缩放 —— Coil 不会每帧重新请求，也不触发重组。
 */
@Composable
fun FlyingSquareCover(
    url: String,
    imagePx: Int,
    rect: () -> Rect,
    cornerPx: () -> Float,
    alpha: () -> Float,
    modifier: Modifier = Modifier
) {
    val side = imagePx.coerceAtLeast(1)
    Box(
        modifier
            .layout { measurable, _ ->
                val r = rect()
                val w = r.width.roundToInt().coerceAtLeast(1)
                val h = r.height.roundToInt().coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixed(w, h))
                layout(w, h) { placeable.place(r.left.roundToInt(), r.top.roundToInt()) }
            }
            .graphicsLayer {
                this.alpha = alpha()
                shape = RoundedCornerShape(cornerPx().coerceAtLeast(0f))
                clip = true
            }
    ) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .layout { measurable, constraints ->
                    // 图片自身固定 side×side，外框尺寸由父级决定；超出部分由外层 clip 裁掉
                    val placeable = measurable.measure(Constraints.fixed(side, side))
                    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, 0) }
                }
                .graphicsLayer {
                    val r = rect()
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = r.width / side
                    scaleY = r.height / side
                }
        )
    }
}
