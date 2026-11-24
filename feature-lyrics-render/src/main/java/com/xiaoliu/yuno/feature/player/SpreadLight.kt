package com.xiaoliu.yuno.feature.player

/**
 * 逐字蔓延光的几何契约。
 *
 * 光的头是一个带羽化宽度的软边，而不是裁剪出来的一条硬线：
 * 头部左侧全亮，越过头部后在一个字宽的 [FEATHER] 比例内渐暗到透明。
 * 字还没唱完时，右半边自然保留暗底；唱完后整字锁定为亮色。
 */
internal object SpreadLight {
    /** 过渡带宽度，按字宽的比例。0.62 接近参考截图里「谅」的左右明暗跨度。 */
    const val FEATHER = 0.62f

    /** 光头位置（字宽比例）。羽化带整体随进度推进。 */
    fun headAt(progress: Float): Float = (progress.coerceIn(0f, 1f) * (1f + FEATHER))

    /** 过渡带起点（字宽比例）。 */
    fun tailAt(progress: Float): Float = (headAt(progress) - FEATHER).coerceAtLeast(0f)

    /** 横向位置 [x]（0..1 字宽）当前的亮层不透明度。 */
    fun alphaAt(progress: Float, x: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0f) return 0f
        if (p >= 1f) return 1f
        val head = headAt(p)
        val tail = tailAt(p)
        return when {
            x <= tail -> 1f
            x >= head -> 0f
            else -> ((head - x) / FEATHER).coerceIn(0f, 1f)
        }
    }
}