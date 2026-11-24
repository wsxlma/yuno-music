package com.xiaoliu.yuno.core.model

/**
 * 播放时钟：一次采样给出位置、系统时钟、速率和播放状态。
 *
 * 高频画面由它按帧推算，轮询只负责重新校准。这样歌词不会等到下一次
 * positionMs 采样才前进，也不用补间动画去追一个已经过时的位置。
 */
data class PlaybackClock(
    val anchorPositionMs: Long = 0L,
    val anchorElapsedMs: Long = 0L,
    val speed: Float = 1f,
    val playing: Boolean = false,
    val durationMs: Long = 0L,
) {
    fun positionAt(nowElapsedMs: Long): Long {
        if (!playing) return anchorPositionMs.coerceInDuration()
        val elapsed = (nowElapsedMs - anchorElapsedMs).coerceAtLeast(0L)
        val position = anchorPositionMs + (elapsed * speed.toDouble()).toLong()
        return position.coerceInDuration()
    }

    private fun Long.coerceInDuration(): Long =
        if (durationMs > 0L) coerceIn(0L, durationMs) else coerceAtLeast(0L)
}
