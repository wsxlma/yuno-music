package com.xiaoliu.yuno.core.network

import android.content.Context
import android.content.SharedPreferences

/**
 * 歌曲缓存偏好（用户钦定 2026-12-06）。
 *
 * - 缓存音质：下载时请求的资产档位（Apple 接口无对应资产时自然回落 AAC 256）
 * - 实验项：尝试复用官方 Apple Music 已缓存文件（Android 11+ 跨应用目录受限，
 *   且官方缓存是加密的，实际可用性视设备而定，默认关闭）
 */
object CachePref {

    enum class CacheQuality(val id: String, val label: String) {
        STANDARD("standard", "标准"),
        HI_RES("hires", "高解析优先");

        companion object {
            val DEFAULT = STANDARD
            fun fromId(id: String?): CacheQuality = entries.firstOrNull { it.id == id } ?: DEFAULT
        }
    }

    private const val PREFS_NAME = "yuno_settings"
    private const val KEY_CACHE_QUALITY = "cache_quality"
    private const val KEY_REUSE_OFFICIAL = "cache_reuse_official"

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    var quality: CacheQuality = CacheQuality.DEFAULT
        private set

    @Volatile
    var reuseOfficialCache: Boolean = false
        private set

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            quality = CacheQuality.fromId(prefs?.getString(KEY_CACHE_QUALITY, null))
            reuseOfficialCache = prefs?.getBoolean(KEY_REUSE_OFFICIAL, false) ?: false
        }
    }

    fun setQuality(next: CacheQuality) {
        quality = next
        prefs?.edit()?.putString(KEY_CACHE_QUALITY, next.id)?.apply()
    }

    fun setReuseOfficialCache(enabled: Boolean) {
        reuseOfficialCache = enabled
        prefs?.edit()?.putBoolean(KEY_REUSE_OFFICIAL, enabled)?.apply()
    }

    /** 缓存音质映射到播放音质档位（下载时传给 webPlayback flavor 排序）。 */
    fun toAudioQuality(): Quality =
        if (quality == CacheQuality.HI_RES) Quality.HI_RES_LOSSLESS
        else Quality.LOSSLESS
}