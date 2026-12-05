package com.xiaoliu.yuno.core.network

import android.media.MediaCodecList
import android.media.MediaFormat

/**
 * 杜比解码能力探测 —— Dolby Atmos 流选择的闸门。
 *
 * Atmos 资产是 E-AC3（JOC）或 AC-4 编码，不是所有设备都有解码器。
 * 没有解码器硬选 Atmos 流 = ExoPlayer 必报错 → 跌进 30 秒 preview 降级，
 * 等于开了开关的人全都听不全 —— 所以排序必须发生在探测之后。
 *
 * 探测一次缓存结果（codec 列表是系统级静态信息，进程生命周期内不会变）。
 */
object DolbyCapability {

    /** Apple flavor/MIME 名称是否明确指向 Atmos codec。 */
    fun isAtmosFlavor(flavor: String?): Boolean {
        val value = flavor?.lowercase().orEmpty()
        val ac4 = Regex("(^|[^a-z0-9])(ac4|ac-4)([^a-z0-9]|$)").containsMatchIn(value)
        val eac3Atmos = Regex("(^|[^a-z0-9])(eac3|e-ac3|ec3)(-joc|-atmos)([^a-z0-9]|$)")
            .containsMatchIn(value)
        return value.contains("atmos") || value.contains("dolby") || eac3Atmos || ac4
    }

    /** 只把明确的 Atmos codec 当作 Atmos；普通 E-AC3 可能只是 5.1/立体声下混。 */
    private val ATMOS_MIMES = listOf("audio/eac3-joc", "audio/ac4")

    @Volatile
    private var cached: Boolean? = null

    @Volatile
    private var codecs: MediaCodecList? = null

    /** 设备是否能解杜比空间音频（E-AC3 JOC / AC-4 任一即可） */
    fun deviceDecodesAtmos(): Boolean {
        cached?.let { return it }
        val list = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS) }.getOrNull()
        codecs = list
        val ok = list != null && ATMOS_MIMES.any { mime -> findDecoder(mime) }
        cached = ok
        YunoLog.d("Atmos", "device decodes E-AC3/AC-4: $ok")
        return ok
    }

    private fun findDecoder(mime: String): Boolean {
        val list = codecs ?: return false
        // 有的设备只报 2 声道 eac3 解码器（立体声下行混音），6/2 任一命中都算能解
        return listOf(6, 2).any { channels ->
            runCatching {
                list.findDecoderForFormat(
                    MediaFormat.createAudioFormat(mime, 48_000, channels)
                )
            }.getOrNull() != null
        }
    }
}