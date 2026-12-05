package com.xiaoliu.yuno.core.ui.transition

import androidx.compose.ui.geometry.Rect

/**
 * Now Playing 内部的小封面 ↔ 大封面的共享几何。
 *
 * 只负责几何，不持有图片和动画状态；调用方可以让同一张资源的飞行层
 * 在任意中间进度反向，避免两份 AsyncImage 交叉淡入造成闪烁。
 */
object ArtworkMorph {
    data class Frame(val rect: Rect, val cornerPx: Float)

    fun frame(from: Rect, to: Rect, fromCornerPx: Float, toCornerPx: Float, progress: Float): Frame {
        val t = progress.coerceIn(0f, 1f)
        return Frame(
            rect = Rect(
                lerp(from.left, to.left, t),
                lerp(from.top, to.top, t),
                lerp(from.right, to.right, t),
                lerp(from.bottom, to.bottom, t)
            ),
            cornerPx = lerp(fromCornerPx, toCornerPx, t)
        )
    }

    private fun lerp(from: Float, to: Float, progress: Float): Float =
        from + (to - from) * progress
}
