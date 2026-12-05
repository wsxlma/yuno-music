package com.xiaoliu.yuno.data.playback

import com.xiaoliu.yuno.core.model.Track
import com.xiaoliu.yuno.core.network.AudioQuality
import com.xiaoliu.yuno.core.network.YunoLog
import com.xiaoliu.yuno.core.network.api.AppleMusicApi
import com.xiaoliu.yuno.core.network.api.ApplePlaybackApi
import com.xiaoliu.yuno.core.playback.StreamResolver
import com.xiaoliu.yuno.data.cache.SongCache

/**
 * Apple 流解析器 —— StreamResolver 的生产实现。
 *
 * 先尝试全曲 Atmos/普通候选；Atmos 播放失败后由控制器请求普通全曲，
 * 只有普通全曲也失败才降级到 30 秒试听。
 */
class AppleStreamResolver(
    private val playbackApi: ApplePlaybackApi,
    private val catalogApi: AppleMusicApi
) : StreamResolver {

    override suspend fun resolve(track: Track): Track? {
        if (track.streamUrl.isNotBlank()) return track
        // 已缓存且已解密：明文 WAV 优先，不需要任何授权（可真离线）
        SongCache.localAudio(track.id)?.let { wav ->
            YunoLog.d("Resolver", "local clear audio hit: ${track.title} (${track.id})")
            return track.copy(streamUrl = android.net.Uri.fromFile(wav).toString())
        }
        // 已缓存（仍是加密分片）：本地清单优先，音频不再从 Apple 重复拉取（授权仍走 Widevine）
        SongCache.localManifest(track.id)?.let { manifest ->
            YunoLog.d("Resolver", "local cache hit: ${track.title} (${track.id})")
            return track.copy(streamUrl = android.net.Uri.fromFile(manifest).toString())
        }
        // 杜比开关必须真正接线：关掉时不再优先 Atmos 资产
        return resolveFull(track, allowAtmos = AudioQuality.dolbyAtmosEnabled) ?: resolveFallback(track)
    }

    /** Atmos 失败后的第二条全曲路径；只有它也失败才降到 30 秒试听。 */
    override suspend fun resolveNonAtmosFull(track: Track): Track? =
        resolveFull(track, allowAtmos = false)

    private suspend fun resolveFull(track: Track, allowAtmos: Boolean): Track? {
        runCatching { playbackApi.fetchStreamUrl(track.id, allowAtmos) }.getOrNull()
            ?.let {
                YunoLog.d("Resolver", "full-track lease OK (atmos=$allowAtmos): ${track.title} (${track.id})")
                return track.copy(streamUrl = it)
            }
        return null
    }

    override suspend fun resolveFallback(track: Track): Track? {
        val preview = runCatching { catalogApi.songPreviewUrl(track.id) }.getOrNull()
            ?: return null
        YunoLog.d("Resolver", "fallback preview: ${track.title}")
        return track.copy(streamUrl = preview)
    }
}
