package com.xiaoliu.yuno.core.network.api

import com.xiaoliu.yuno.core.network.AudioQuality
import com.xiaoliu.yuno.core.network.DolbyCapability
import com.xiaoliu.yuno.core.network.Quality
import com.xiaoliu.yuno.core.network.Http
import com.xiaoliu.yuno.core.network.YunoLog
import com.xiaoliu.yuno.core.network.auth.AuthStore
import com.xiaoliu.yuno.core.network.auth.DevTokenProvider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * 播放 lease（webPlayback）—— 全曲流的唯一入口。
 *
 * 端点（调研确证）：POST play.itunes.apple.com/WebObjects/MZPlay.woa/wa/webPlayback
 *   body: {"salableAdamId": "<catalog songId>", "language": "en-US"}
 *   头部：Bearer dev token + Media-User-Token + Origin
 *   响应：songList[0].assets[].URL = 标准 HLS m3u8（AAC 256 的 flavor = "28:ctrp256"）
 *
 * ⚠️ 重要：该 HLS 流是 Widevine 加密的（全曲保护）。ExoPlayer 直接播会在解密环节
 * 失败 —— 上层（PlaybackController）监听 onPlayerError 自动降级到 30 秒 preview。
 * 全曲解锁需要自接 DrmSessionManager + acquireWebPlaybackLicense（见 README「全曲与降级」）。
 *
 * 错误码（遇到直接返回 null 让上层降级）：
 *   3077 track not found / 3076 content unavailable（storefront 不对）
 *   2002 credentials expired（重新登录）
 */
class ApplePlaybackApi(
    private val auth: AuthStore,
    private val tokenProvider: DevTokenProvider
) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun fetchStreamUrl(
        songId: String,
        allowAtmos: Boolean = AudioQuality.dolbyAtmosEnabled,
        quality: Quality = AudioQuality.quality
    ): String? = runCatching {
        val devToken = tokenProvider.developerToken() ?: return@runCatching null
        val userToken = auth.cached.mediaUserToken.takeIf { it.isNotBlank() }
            ?: return@runCatching null

        val body = buildJsonObject {
            put("salableAdamId", songId)
            put("language", "en-US")
        }.toString()

        val resp = Http.postJson(
            "https://play.itunes.apple.com/WebObjects/MZPlay.woa/wa/webPlayback",
            body,
            mapOf(
                "Authorization" to "Bearer $devToken",
                "Media-User-Token" to userToken,
                "Origin" to "https://music.apple.com"
            )
        )

        val root = json.parseToJsonElement(resp) as? JsonObject ?: return@runCatching null
        val song = (root["songList"] as? JsonArray)?.firstOrNull() as? JsonObject
            ?: return@runCatching null
        val assets = (song["assets"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            ?: return@runCatching null

        // 资产按优先级排序：AAC 256 优先，其余按码率降序
        val candidates = assets
            .mapNotNull { a ->
                val url = (a["URL"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val flavor = (a["flavor"] as? JsonPrimitive)?.contentOrNull
                Triple(flavor, url, flavorRank(flavor, allowAtmos, quality))
            }
            .sortedBy { it.third }

        if (candidates.isEmpty()) {
            YunoLog.e("Lease", "songId=$songId: no asset URL")
            return@runCatching null
        }

        YunoLog.d(
            "Lease",
            "songId=$songId assets=${assets.size} flavors=${candidates.map { it.first }}"
        )

        // ★ manifest 嗅探（2026-10-19 真机 error 定位）：
        // ExoPlayer 报 PARSING_MANIFEST_MALFORMED —— 探明各 flavor 的流到底是什么：
        //   以 #EXTM3U 开头 = 标准 HLS（同时记录头部样本，加密方式就在 #EXT-X-KEY 行里）；
        //   否则把内容样本写进日志（诊断证据）
        val probeReport = StringBuilder()
        var picked: String? = null
        for ((flavor, url, _) in candidates.take(4)) {
            val head = runCatching { Http.get(url, PROBE_HEADERS) }.getOrNull()
            val isHls = head?.trimStart()?.startsWith("#EXTM3U") == true
            probeReport
                .append(flavor).append('=')
                .append(
                    when {
                        head == null -> "ERR"
                        !isHls -> "NOT_HLS[${head.take(80).replace('\n', ' ')}]"
                        !isWidevinePlayable(head) ->
                            "FAIRPLAY_SKIP[${keyLineOf(head)?.take(140) ?: ""}]"
                        else -> "HLS(${head.length}B) sample[${head.take(400).replace("\n", "\\n")}]"
                    }
                )
                .append(" | ")
            if (isHls && isWidevinePlayable(head!!)) {
                picked = url
                break
            }
        }
        YunoLog.d("Lease", "songId=$songId probes: $probeReport")

        if (picked == null) {
            // 所有 flavor 都不是标准 HLS → 交给上层降级 preview（日志里已有样本证据）
            return@runCatching null
        }
        picked
    }.getOrElse { e ->
        YunoLog.e("Lease", "songId=$songId failed: ${e.message}")
        null
    }

    /**
     * flavor 排序 —— **数字越小越优先**。
     *
     * 2.0.0 Beta6 改用苹果官方口径（无损 / 高解析度无损 / 杜比全景声）：
     *   1. 开了杜比全景声**且设备能解 E-AC3/AC-4** → 空间音频流排最前（-1）
     *   2. 高解析度无损（192kHz）优先于无损（48kHz）
     *   3. 都没有 → AAC 256 兜底
     *
     * Apple 返回的 flavor 代号是自定义字符串（如 `28:ctrp256`、`30:cbcp256`），
     * 这里按**关键词**匹配而不是硬编码全串 —— 换版本也不会整个失效。
     */
    private fun flavorRank(flavor: String?, allowAtmos: Boolean, quality: Quality): Int {
        if (flavor == null) return 99
        val f = flavor.lowercase()

        val isAtmos = DolbyCapability.isAtmosFlavor(f)
        // Atmos 必须先于普通 AAC 全曲资产；否则 28:ctrp256 的固定优先级
        // 会让 Atmos 候选永远选不到。
        if (allowAtmos && isAtmos && DolbyCapability.deviceDecodesAtmos()) return -1

        // ★ 这两条是**真机验证过能播**的资产，必须钉在最前（3.7.5-r 回归修复）：
        //    28:ctrp256 → 清单是 ISO-23001-7 + data: key，能重写成 Widevine（全曲）
        //    30:cbcp256 → 次选
        // 3.7.4-r 把它们和「关键词 256」打成同分，Apple 当天返回顺序是 30 在前，
        // 于是选中 FairPlay（skd://）资产 → 真机完全无声（12-06 06:04 日志）。
        when (flavor) {
            "28:ctrp256" -> return 0
            "30:cbcp256" -> return 1
        }

        // 音质档位参与排序：无损/高解析资产优先于其余 AAC。
        // 注：Apple webPlayback 目前对普通订阅只返回 AAC 系资产（实测 flavors
        // 全是 ctrp/cbcp/ibhp 的 256/64），没有 alac 时自然落回 AAC 256。
        val wantHiRes = quality == Quality.HI_RES_LOSSLESS
        val isHiRes = f.contains("192") || f.contains("hires")
        val isLossless = f.contains("alac") || f.contains("lossless")
        val isAac256 = f.endsWith("256")
        val isAac64 = f.endsWith("64")

        return when {
            isHiRes && wantHiRes -> 2
            isLossless -> 3
            isHiRes -> 4
            isAac256 -> 5
            isAac64 -> 7
            else -> 50
        }
    }

    private companion object {
        /** 与播放器一致的浏览器身份（探针必须同身份，否则被 Apple 拒） */
        val PROBE_HEADERS = mapOf(
            "User-Agent" to
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36",
            "Origin" to "https://music.apple.com",
            "Referer" to "https://music.apple.com/"
        )
    }
}

/** 清单里的 `#EXT-X-KEY` 行（没有则返回 null）。 */
fun keyLineOf(manifest: String): String? =
    manifest.lineSequence().firstOrNull { it.trimStart().startsWith("#EXT-X-KEY") }

/**
 * 清单是否走 Widevine 路线（3.7.5-r 回归修复）。
 *
 * 只有 `METHOD=ISO-23001-7` + `data:` key ID 的清单能被 StreamRewriterDataSource
 * 重写成 SAMPLE-AES-CENC 并交给 Widevine 解密。
 * `skd://` + `METHOD=SAMPLE-AES` 是 FairPlay：Media3 解不了，播放端表现为**完全无声**，
 * 下载端会拿 skd:// 当普通地址去请求而全部失败。
 *
 * 没有 `#EXT-X-KEY` 行 = 未加密流（preview 等），视为可播。
 */
fun isWidevinePlayable(manifest: String): Boolean {
    val key = keyLineOf(manifest) ?: return true
    if (!key.contains("METHOD=ISO-23001-7")) return false
    if (key.contains("skd://")) return false
    return key.contains("URI=\"data:")
}
