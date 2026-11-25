package com.xiaoliu.yuno.feature.player

import kotlin.math.PI
import kotlin.math.cos

/**
 * 等待球的时间契约（3.0.7-r，对照 Apple Music）。纯函数，不碰 Compose，可单测。
 *
 * 真机反馈：旧版用墙钟 Animatable + 3 秒保底时长，有的歌前奏快完了第一颗还没亮，
 * 有的歌刚开头三颗就全亮了；拖进度条也不重算。现在**只看播放位置**：
 *   空档时长 D 均分四段 —— 第 1/2/3 段分别把第 1/2/3 颗点亮，第 4 段三颗一起呼吸。
 * 暂停就停住，拖进度条直接跳到对应状态。
 */
internal object WaitingDots {
    /** 未亮时的底亮度（看得见三个位置，但明显是暗的） */
    const val DIM = 0.22f
    /** 进场：空档开始后这么久里整行长出来 */
    const val ENTER_MS = 300L
    /** 退场：第一句开唱前这么久里整行收起；开唱那一刻 presence = 0 */
    const val EXIT_MS = 300L
    /** 呼吸：三颗一起在 1.0 ↔ [BREATH_SCALE] 之间缩放，周期 [BREATH_PERIOD_MS] */
    const val BREATH_SCALE = 1.15f
    const val BREATH_PERIOD_MS = 1_600L

    private fun smooth(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /** 第 i 颗（0..2）的点亮进度 0..1：第 i 段内 smoothstep 0→1，之后保持 */
    fun level(i: Int, pos: Long, start: Long, end: Long): Float {
        val q = (pos - start).toFloat() / (end - start).coerceAtLeast(1L) * 4f
        return smooth(q - i)
    }

    /** 第 i 颗的不透明度：[DIM] → 1 */
    fun alpha(i: Int, pos: Long, start: Long, end: Long): Float =
        DIM + (1f - DIM) * level(i, pos, start, end)

    /** 整行在场程度 0..1（行高、透明度都乘它）：进场长出、开唱前收起 */
    fun presence(pos: Long, start: Long, end: Long): Float {
        val enter = (pos - start).toFloat() / ENTER_MS
        val exit = (end - pos).toFloat() / EXIT_MS
        return smooth(minOf(enter, exit))
    }

    /** 呼吸缩放：三颗共用；位置驱动，暂停时一起停 */
    fun breath(pos: Long, start: Long): Float {
        val t = ((pos - start).coerceAtLeast(0L) % BREATH_PERIOD_MS).toFloat() / BREATH_PERIOD_MS
        val wave = (1f - cos(2f * PI.toFloat() * t)) / 2f      // 0 → 1 → 0
        return 1f + (BREATH_SCALE - 1f) * wave
    }
}

/**
 * 换句弹簧（3.0.7-r）：「上面有东西把整列歌词扯了一下，下面的行带惯性」。
 *
 * 换句那一帧列表直接跳到位，每一行先补回跳动距离（视觉上还在原地），
 * 再按欠阻尼弹簧回到 0。目标行以下每多一行晚 [STAGGER_MS] 起步、刚度逐级降低，
 * 于是越往下越慢、越拖，整列像被拉了一下。
 */
internal object LineMotion {
    const val DAMPING = 0.72f
    const val STIFFNESS = 280f
    const val STAGGER_MS = 45L
    /** 每往下一行刚度乘这个系数 */
    const val STIFFNESS_DECAY = 0.90f
    /** 超过这么多行就不再加延迟/降刚度 */
    const val MAX_STEPS = 7
    /** 换句后亮起的延迟：先到位再亮（照 Apple 录屏的顺序） */
    const val LIGHT_DELAY_MS = 80
    /** 一次弹动的有效时长，超过就当作已静止 */
    const val SETTLE_MS = 1_600L

    /** 行相对目标行的步数（目标行及以上 = 0） */
    fun steps(row: Int, target: Int): Int = (row - target).coerceIn(0, MAX_STEPS)

    fun delayMs(row: Int, target: Int): Long = steps(row, target) * STAGGER_MS

    fun stiffness(row: Int, target: Int): Float {
        var k = STIFFNESS
        repeat(steps(row, target)) { k *= STIFFNESS_DECAY }
        return k
    }

    /**
     * 剩余位移比例：1 = 还在跳之前的位置，0 = 已到位。
     * 欠阻尼弹簧解析解（单位质量，初速 0）。
     */
    fun remaining(elapsedMs: Long, row: Int, target: Int): Float {
        val t = (elapsedMs - delayMs(row, target)).toFloat() / 1000f
        if (t <= 0f) return 1f
        if (elapsedMs >= SETTLE_MS + delayMs(row, target)) return 0f
        val w0 = kotlin.math.sqrt(stiffness(row, target))
        val z = DAMPING
        val wd = w0 * kotlin.math.sqrt(1f - z * z)
        val decay = kotlin.math.exp(-z * w0 * t)
        return decay * (kotlin.math.cos(wd * t) + (z * w0 / wd) * kotlin.math.sin(wd * t))
    }
}
