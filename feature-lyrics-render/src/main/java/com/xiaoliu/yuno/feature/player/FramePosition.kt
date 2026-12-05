package com.xiaoliu.yuno.feature.player

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import com.xiaoliu.yuno.core.model.PlaybackClock
import kotlinx.coroutines.flow.collectLatest

/**
 * 按显示帧推算播放位置。
 *
 * 调用方只传 State 对象，不要在组合期读取返回值；必须在 Canvas、
 * drawWithContent 或 graphicsLayer 回调里读取，让进度只触发重绘。
 * 暂停时帧循环退出，不消耗电量。
 */
@Composable
fun rememberFramePosition(clock: State<PlaybackClock>): State<Long> {
    val position = remember {
        mutableLongStateOf(clock.value.positionAt(SystemClock.elapsedRealtime()))
    }
    // 播放中 Media3 的 200ms 校准点可能比上一帧推算值略小。
    // 如果直接回写，空档边界会在“刚结束”和“还没结束”之间抖动，
    // 等待球就会退场后瞬间回来。正常播放只允许位置前进；真正的 seek/切歌才允许跳变。
    val lastAnchorPosition = remember { mutableLongStateOf(clock.value.anchorPositionMs) }
    val lastAnchorElapsed = remember { mutableLongStateOf(clock.value.anchorElapsedMs) }
    LaunchedEffect(clock) {
        snapshotFlow { clock.value }.collectLatest { current ->
            val anchorJumped =
                kotlin.math.abs(current.anchorPositionMs - lastAnchorPosition.longValue) > 500L ||
                    kotlin.math.abs(current.anchorElapsedMs - lastAnchorElapsed.longValue) > 1_500L
            lastAnchorPosition.longValue = current.anchorPositionMs
            lastAnchorElapsed.longValue = current.anchorElapsedMs
            if (!current.playing) {
                position.longValue = current.positionAt(SystemClock.elapsedRealtime())
                return@collectLatest
            }
            var lastUpdateNs = 0L
            while (true) {
                withFrameNanos { frameNs ->
                    // 120Hz 屏上每两帧才推一次位置，约 60fps；90/60Hz 屏保持原刷新。
                    // 逐字歌词的观感在 60fps 已经足够，换来的是当前行重绘和
                    // hazeSource 失效次数直接减半。
                    if (lastUpdateNs != 0L && frameNs - lastUpdateNs < 10_000_000L) {
                        return@withFrameNanos
                    }
                    val wallDeltaMs = if (lastUpdateNs == 0L) 0L
                    else ((frameNs - lastUpdateNs) / 1_000_000L).coerceAtLeast(0L)
                    lastUpdateNs = frameNs
                    val next = current.positionAt(SystemClock.elapsedRealtime())
                    // 校准锚点暂时落后时，仍按墙钟继续前进，避免等待球高度卡住；
                    // anchorJumped 表示真正的 seek/切歌，允许直接跳变。
                    val smoothNext = position.longValue +
                        (wallDeltaMs * current.speed).toLong()
                    position.longValue = if (anchorJumped) {
                        next
                    } else {
                        maxOf(next, smoothNext)
                    }
                }
            }
        }
    }
    return position
}
