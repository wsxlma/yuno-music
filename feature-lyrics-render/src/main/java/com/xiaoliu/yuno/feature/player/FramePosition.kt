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
    LaunchedEffect(clock) {
        snapshotFlow { clock.value }.collectLatest { current ->
            if (!current.playing) {
                position.longValue = current.positionAt(SystemClock.elapsedRealtime())
                return@collectLatest
            }
            while (true) {
                withFrameNanos { }
                position.longValue = current.positionAt(SystemClock.elapsedRealtime())
            }
        }
    }
    return position
}
