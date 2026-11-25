package com.xiaoliu.yuno.feature.player

/**
 * 逐字蔓延光的几何契约（3.0.2-r 重做）。
 *
 * 真机反馈：旧版羽化带放在光头**后面**，唱到的地方只有一半亮，整字唱完才跳到全亮
 * ——「先亮一层 1，唱完突然变 10」。现在改成：
 *  * **唱到的地方立刻全亮**：字内 x ≤ 进度 p 的部分不透明度恒为 1。
 *  * 软边只放在光头**前面**一小段（[EDGE] 个字宽），越过软边就是暗底。
 *  * 软边宽度在刚进字时从 0 长出来（≤ p），不会一进字就凭空亮一块。
 *
 * 放大与亮度**解耦**（[growAt]）：短字几十毫秒就唱完，若跟着字内进度放大会「弹」一下；
 * 放大至少用 [GROW_MIN_MS] 并走 smoothstep，唱完继续长完再锁定。
 *
 * 绘制和测试走同一套数：渐变坐标是字自己的局部坐标（`drawText(topLeft = at)` 已平移），
 * 越过字宽的部分交给 TileMode.Clamp。
 */
internal object SpreadLight {
    /** 光头前方软边宽度（字宽比例）。 */
    const val EDGE = 0.18f

    /**
     * 行级亮度三档（3.0.3-r，对照 Apple Music）：
     *   唱到的字 1.0 / 当前句未唱字 [CURRENT_DIM] / 其他句 [OTHER_DIM]。
     * 旧版把整行透明度（focus 480ms 淡入）乘在亮字上 → 句首短字先灰后突然变白。
     */
    const val CURRENT_DIM = 0.40f
    const val OTHER_DIM = 0.18f

    /** 当前句提前亮起的提前量：第一个字开唱时整行已经就位。 */
    const val LEAD_MS = 250L

    /** 唱到部分的不透明度：本句是当前句时恒为 1，绝不跟着行淡入；成过去时随 focus 暗回去。 */
    fun litAlpha(isCurrent: Boolean, focus: Float): Float =
        if (isCurrent) 1f else OTHER_DIM + (1f - OTHER_DIM) * focus.coerceIn(0f, 1f)

    /** 未唱暗底的不透明度：在「其他句」与「当前句」两档之间连续过渡。 */
    fun dimAlpha(focus: Float): Float =
        OTHER_DIM + (CURRENT_DIM - OTHER_DIM) * focus.coerceIn(0f, 1f)

    /** 放大最短时长：字比它短时，放大按它走，避免一下弹大。 */
    const val GROW_MIN_MS = 320L

    /** 当前软边宽度：刚进字时 = p，之后封顶 [EDGE]。 */
    fun edgeAt(progress: Float): Float = minOf(EDGE, progress.coerceIn(0f, 1f))

    /** 亮层渐变在字局部坐标里的起止 x（像素）：起点全亮、终点全透明。 */
    fun gradientSpan(progress: Float, widthPx: Float): Pair<Float, Float> {
        val p = progress.coerceIn(0f, 1f)
        val e = edgeAt(p).coerceAtLeast(0.0001f)
        return p * widthPx to (p + e) * widthPx
    }

    /** 横向位置 [x]（0..1 字宽）当前的亮层不透明度 —— 与 [gradientSpan] 画出来的完全一致。 */
    fun alphaAt(progress: Float, x: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0f) return 0f
        if (p >= 1f) return 1f
        val (start, end) = gradientSpan(p, 1f)
        if (x <= start) return 1f
        return ((end - x) / (end - start)).coerceIn(0f, 1f)
    }

    /**
     * 放大进度 0..1（smoothstep），与亮度无关。
     * 时长 = max(字时长, [GROW_MIN_MS])，从字开始唱起计时。
     */
    fun growAt(posMs: Long, startMs: Long, endMs: Long): Float {
        if (posMs <= startMs) return 0f
        val span = maxOf(endMs - startMs, GROW_MIN_MS).toFloat()
        val t = ((posMs - startMs) / span).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
