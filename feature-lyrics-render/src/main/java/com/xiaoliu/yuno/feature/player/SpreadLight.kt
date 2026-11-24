package com.xiaoliu.yuno.feature.player

/**
 * 逐字蔓延光的几何契约。
 *
 * 光的头是一个带羽化宽度的软边，而不是裁剪出来的一条硬线：
 * 头部左侧全亮，越过头部后在一个字宽的 [FEATHER] 比例内渐暗到透明。
 * 字还没唱完时，右半边自然保留暗底；唱完后整字锁定为亮色。
 *
 * **绘制和测试必须走同一套数**（3.0.0-r 审计 #2/#3）：
 *  * 渐变坐标是**字自己的局部坐标**（`drawText(topLeft = at)` 已经平移过），
 *    不能再写 `cell.left`，否则除了行首字，其余字整字一起亮。
 *  * 起止点不做 `coerceIn(0,1)`：光头越过字宽的部分交给 TileMode.Clamp，
 *    否则 p≈0.9 时右边缘画成 0、测试却算出 0.74，到 p=1 会跳一下。
 */
internal object SpreadLight {
    /** 过渡带宽度，按字宽的比例。0.62 接近参考截图里「谅」的左右明暗跨度。 */
    const val FEATHER = 0.62f

    /** 光头位置（字宽比例）。羽化带整体随进度推进，p=1 时整条带已越过字右缘。 */
    fun headAt(progress: Float): Float = progress.coerceIn(0f, 1f) * (1f + FEATHER)

    /** 过渡带起点（字宽比例，可以为负：光刚进字时左缘还在羽化带里）。 */
    fun tailAt(progress: Float): Float = headAt(progress) - FEATHER

    /**
     * 亮层渐变在字局部坐标里的起止 x（像素）。
     * 起点全亮、终点全透明，两侧越界由 Clamp 延伸。
     */
    fun gradientSpan(progress: Float, widthPx: Float): Pair<Float, Float> =
        tailAt(progress) * widthPx to headAt(progress) * widthPx

    /** 横向位置 [x]（0..1 字宽）当前的亮层不透明度 —— 与 [gradientSpan] 画出来的完全一致。 */
    fun alphaAt(progress: Float, x: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0f) return 0f
        if (p >= 1f) return 1f
        val (start, end) = gradientSpan(p, 1f)
        return ((end - x) / (end - start)).coerceIn(0f, 1f)
    }
}
