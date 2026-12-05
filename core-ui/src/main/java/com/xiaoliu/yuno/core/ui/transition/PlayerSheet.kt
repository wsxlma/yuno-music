package com.xiaoliu.yuno.core.ui.transition

import androidx.compose.ui.geometry.Rect

/**
 * 迷你胶囊 → 播放页的展开几何（纯函数，可单测）。
 *
 * 约定：[p] = **1 是收起**（窗口正好是迷你胶囊），[p] = 0 才是全屏。
 * 3.0.8-r 就是把这个方向写反了 —— 展开时窗口越缩越小、页面一路往下退，
 * 最后整页消失。这里用测试钉死两个端点。
 */
object PlayerSheet {

    /** 裁剪窗（宿主坐标）：从全屏（p=0）线性收到胶囊（p=1）。 */
    fun window(capsule: Rect, p: Float, width: Float, height: Float): Rect {
        val t = p.coerceIn(0f, 1f)
        return Rect(
            capsule.left * t,
            capsule.top * t,
            width + (capsule.right - width) * t,
            height + (capsule.bottom - height) * t
        )
    }

    /** 等比缩放：全屏 1，收起时 = 胶囊宽 / 屏宽。 */
    fun scale(capsuleWidth: Float, pageWidth: Float, p: Float): Float {
        val s0 = (capsuleWidth / pageWidth).coerceIn(0.2f, 1f)
        return 1f + (s0 - 1f) * p.coerceIn(0f, 1f)
    }

    /** 内容平移：收起时把页面左上角对到胶囊左上角。 */
    fun offset(capsule: Rect, p: Float): Pair<Float, Float> {
        val t = p.coerceIn(0f, 1f)
        return capsule.left * t to capsule.top * t
    }

    /**
     * 播放页窗口的圆角在上拉过程中保持不变。
     *
     * 不能用窗口 top 作为圆角：上拉后段 top 会趋近 0，外层/内层 clip
     * 就会在最后几帧突然变成直角，表现为顶部像被裁掉一刀。
     */
    fun corner(capsuleCorner: Float, p: Float): Float = capsuleCorner.coerceAtLeast(0f)
}
