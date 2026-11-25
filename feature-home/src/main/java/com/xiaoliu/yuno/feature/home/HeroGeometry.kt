package com.xiaoliu.yuno.feature.home

import androidx.compose.ui.geometry.Rect
import kotlin.math.max

/**
 * 一镜到底（卡片 ↔ 集合页）的几何契约。纯计算，JVM 单测直接测。
 *
 *  * 进度 0：共享封面与来源卡片完全重合；进度 1：与集合页顶部大图完全重合。
 *  * 预测性返回拖动时，页面绕中心缩小并右移，封面终点跟着同一个变换走，
 *    所以拖到一半松手 → 封面从「缩小后的大图」位置飞回卡片，不会先跳回原位。
 */
internal object HeroGeometry {

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    fun lerpRect(from: Rect, to: Rect, t: Float): Rect = Rect(
        lerp(from.left, to.left, t),
        lerp(from.top, to.top, t),
        lerp(from.right, to.right, t),
        lerp(from.bottom, to.bottom, t)
    )

    /** 页面绕容器中心缩放 [scale] 倍、再右移 [shiftPx] 之后，[rect] 落到的位置。 */
    fun underBack(
        rect: Rect,
        containerWidth: Float,
        containerHeight: Float,
        back: Float,
        backScale: Float,
        shiftPx: Float
    ): Rect {
        if (back <= 0f) return rect
        val s = 1f - backScale * back
        val cx = containerWidth / 2f
        val cy = containerHeight / 2f
        val tx = shiftPx * back
        return Rect(
            cx + (rect.left - cx) * s + tx,
            cy + (rect.top - cy) * s,
            cx + (rect.right - cx) * s + tx,
            cy + (rect.bottom - cy) * s
        )
    }

    /**
     * 集合页背景/内容的透明度：封面先飞一小段再开始显影，
     * 到 2/3 行程时已经完全不透明。弹簧过冲时不超过 1。
     */
    fun pageAlpha(hero: Float): Float = ((hero - 0.12f) / 0.55f).coerceIn(0f, 1f)

    /** 把 [imageW]×[imageH] 的图等比缩放到刚好铺满 [boxW]×[boxH]（等效 ContentScale.Crop）。 */
    fun cropScale(boxW: Float, boxH: Float, imageW: Float, imageH: Float): Float {
        if (imageW <= 0f || imageH <= 0f) return 1f
        return max(boxW / imageW, boxH / imageH)
    }
}
