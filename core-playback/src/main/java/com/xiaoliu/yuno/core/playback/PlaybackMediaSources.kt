package com.xiaoliu.yuno.core.playback

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.xiaoliu.yuno.core.network.Http

/**
 * 播放媒体源工厂 —— 播放服务与「伪装播放解密转存」共用同一套装配。
 *
 * Apple 的 HLS 节点会校验来源：Origin / Referer / UA 都要装成网页播放器。
 * 外层包 [StreamRewriterDataSource]：把 cbcs 清单重写成 Media3 能解的形式
 * （全曲解锁的关键一环），其余数据原样透传。
 * DefaultDataSource 提供 file:// 支持：缓存歌曲播放的是本地清单。
 */
@UnstableApi
object PlaybackMediaSources {

    const val WEB_PLAYER_UA =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    fun dataSourceFactory(context: Context): DataSource.Factory {
        val defaultHeaders = mapOf(
            "User-Agent" to WEB_PLAYER_UA,
            "Origin" to "https://music.apple.com",
            "Referer" to "https://music.apple.com/"
        )
        val base = OkHttpDataSource.Factory(Http.client)
            .setDefaultRequestProperties(defaultHeaders)
        val default = DefaultDataSource.Factory(context, base)
        return DataSource.Factory { StreamRewriterDataSource(default.createDataSource()) }
    }

    /** Widevine DRM 会话挂在媒体源工厂上（Media3 1.11 的 ExoPlayer.Builder 没有 DRM 入口）。 */
    fun mediaSourceFactory(context: Context): DefaultMediaSourceFactory {
        val factory = DefaultMediaSourceFactory(dataSourceFactory(context))
        val drm = AppleWidevine.drmSessionManager(context)
        factory.setDrmSessionManagerProvider { drm }
        return factory
    }
}
