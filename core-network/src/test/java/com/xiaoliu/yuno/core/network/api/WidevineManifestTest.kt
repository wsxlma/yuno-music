package com.xiaoliu.yuno.core.network.api

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 3.7.5-r 回归防线：只有 Widevine 路线的清单能被播放/缓存链路接受。
 *
 * 真机事故（3.7.4-r，2026-12-06）：flavor 排序把 28:ctrp256 与 30:cbcp256 打成同分，
 * Apple 当天把 30:cbcp256 排在前面，于是选中 FairPlay（skd:// + SAMPLE-AES）资产 →
 * 播放完全无声、整张歌单缓存 65/65 失败。
 */
class WidevineManifestTest {

    private val cenc = """
        #EXTM3U
        #EXT-X-TARGETDURATION:10
        #EXT-X-VERSION:7
        #EXT-X-KEY:METHOD=ISO-23001-7,URI="data:;base64,AAAAACgXzr4AHaV8TMhKiA=="
        #EXT-X-MAP:URI="mzaf_A672648894.rmhq.aac.wa.mp4",BYTERANGE="1006@0"
        #EXTINF:9.98458,
        #EXT-X-BYTERANGE:384477@1006
        mzaf_A672648894.rmhq.aac.wa.mp4
    """.trimIndent()

    private val fairplay = """
        #EXTM3U
        #EXT-X-TARGETDURATION:10
        #EXT-X-VERSION:7
        #EXT-X-KEY:METHOD=SAMPLE-AES,URI="skd://itunes.apple.com/afs_151338480_31_a_/v4/81/70",KEYFORMAT="com.apple.streamingkeydelivery",KEYFORMATVERSIONS="1"
        #EXT-X-MAP:URI="mzaf_A151338480.cmhq.aac.wa.mp4",BYTERANGE="974@0"
        #EXTINF:9.9845,
    """.trimIndent()

    private val clear = """
        #EXTM3U
        #EXT-X-TARGETDURATION:10
        #EXTINF:9.9,
        preview.m4a
    """.trimIndent()

    @Test
    fun `ISO-23001-7 + data key 可播`() {
        assertTrue(isWidevinePlayable(cenc))
    }

    @Test
    fun `skd FairPlay 不可播`() {
        assertFalse(isWidevinePlayable(fairplay))
    }

    @Test
    fun `未加密清单可播`() {
        assertTrue(isWidevinePlayable(clear))
    }

    @Test
    fun `SAMPLE-AES 非 ISO 不可播`() {
        val sample = cenc.replace("METHOD=ISO-23001-7", "METHOD=SAMPLE-AES")
        assertFalse(isWidevinePlayable(sample))
    }

    @Test
    fun `keyLineOf 取到 KEY 行`() {
        assertTrue(keyLineOf(cenc)!!.contains("ISO-23001-7"))
        assertTrue(keyLineOf(fairplay)!!.contains("skd://"))
        assertTrue(keyLineOf(clear) == null)
    }
}
