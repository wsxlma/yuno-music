package com.xiaoliu.yuno.core.playback

import java.io.ByteArrayOutputStream

/**
 * Widevine pssh box 构造（不依赖 media3，播放链路与缓存解密共用）。
 *
 * Apple 的 license 服务器校验的是
 *   pssh{ systemId=Widevine, data=WidevineCencHeader{ AESCTR + KID } }
 * 裸 16 字节 key ID 直接包 pssh 会被 errorCode -42585 拒。
 */
object WidevinePssh {

    /** Widevine 的标准 scheme UUID */
    const val WIDEVINE_UUID_STRING = "edef8ba9-79d6-4ace-a3c8-27dcd51d21ed"

    /** Widevine systemId 的 16 字节形式（进 pssh box 用） */
    private val WIDEVINE_UUID_BYTES = byteArrayOf(
        0xED.toByte(), 0xEF.toByte(), 0x8B.toByte(), 0xA9.toByte(),
        0x79.toByte(), 0xD6.toByte(), 0x4A.toByte(), 0xCE.toByte(),
        0xA3.toByte(), 0xC8.toByte(), 0x27.toByte(), 0xDC.toByte(),
        0xD5.toByte(), 0x1D.toByte(), 0x21.toByte(), 0xED.toByte()
    )

    /**
     * data：WidevineCencHeader protobuf ——
     *   08 01                 = field1 algorithm = 1 (AESCTR)
     *   12 10 <16B key ID>    = field2 key_ids = [KID]
     * （content_id/provider/policy 为空字符串，protobuf 省略零值）
     */
    fun build(kid: ByteArray): ByteArray {
        val header = ByteArray(2 + 2 + kid.size)
        header[0] = 0x08
        header[1] = 0x01
        header[2] = 0x12
        header[3] = kid.size.toByte()
        System.arraycopy(kid, 0, header, 4, kid.size)

        val out = ByteArrayOutputStream()
        fun writeInt(v: Int) {
            out.write((v ushr 24) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write(v and 0xFF)
        }
        writeInt(32 + header.size)
        out.write("pssh".toByteArray(Charsets.US_ASCII))
        writeInt(0)                    // version 0 + flags 0
        out.write(WIDEVINE_UUID_BYTES) // systemId
        writeInt(header.size)
        out.write(header)
        return out.toByteArray()
    }
}
