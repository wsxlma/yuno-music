package com.xiaoliu.yuno.core.playback

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCrypto
import android.media.MediaDrm
import android.media.MediaFormat
import android.media.NotProvisionedException
import android.os.Build
import android.util.Base64
import androidx.media3.common.C
import com.xiaoliu.yuno.core.network.YunoLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.HashMap

/**
 * 离线解密：把已经下载好的加密 fMP4 分片直接解成明文 WAV（3.8.3-r）。
 *
 * 完全不碰播放器：自己解析 init 段（mp4a/esds/sinf/schm/tenc）和每个分片的
 * moof/traf/tfhd/trun/senc，拿到每样本的偏移与 IV/子样本信息，再用
 * MediaDrm + MediaCrypto + MediaCodec 直接解码。解码器多快就多快，没有播放时钟。
 *
 * 授权只请求一次（每首歌一份 license），解完就是明文，之后播放不再需要任何授权。
 * 任何一步对不上都返回 false，由调用方退回旧路径（加密缓存仍可播）。
 */
object OfflineDecryptor {

    private const val TAG = "Decrypt"
    private const val TIMEOUT_US = 10_000L

    /** 与 media3 HLS 解析器保持一致：Widevine 的 key request 用这个 mimeType */
    private const val KEY_REQUEST_MIME = "video/mp4"

    private class Track(
        val sampleRate: Int,
        val channelCount: Int,
        val asc: ByteArray,
        val scheme: String,
        val kid: ByteArray,
        val perSampleIvSize: Int,
        val constantIv: ByteArray?,
        val cryptBlocks: Int,
        val skipBlocks: Int,
        val trackId: Long
    )

    private class Sample(
        val data: ByteArray,
        val iv: ByteArray,
        val clearBytes: IntArray,
        val encryptedBytes: IntArray,
        val durationUs: Long
    )

    private class Plan(
        val initName: String,
        val initDataUri: String,
        val kid: ByteArray,
        val segments: List<String>
    )

    private class Box(val type: String, val start: Int, val header: Int, val size: Int) {
        val payload: Int get() = start + header
        val end: Int get() = start + size
    }

    // ---------------- 入口 ----------------

    /**
     * @param dir 缓存目录（manifest.m3u8 + init 段 + 各分片）
     * @param manifestText 本地清单文本
     * @param adamId 曲目 id（license 请求要带）
     * @param out 目标 WAV
     * @param expectedSeconds 清单总时长；给了就核对落盘完整性
     */
    suspend fun decryptToWav(
        dir: File,
        manifestText: String,
        adamId: String,
        out: File,
        expectedSeconds: Double? = null
    ): Boolean = withContext(Dispatchers.IO) {
        var drm: MediaDrm? = null
        try {
            val plan = parseManifest(manifestText)
                ?: return@withContext fail("清单里没有可用的 KEY / EXT-X-MAP / 分片")
            val initFile = File(dir, plan.initName)
            if (!initFile.exists()) return@withContext fail("init 段缺失：${plan.initName}")
            val track = parseInit(initFile.readBytes())
                ?: return@withContext fail("init 段解析失败")
            val kid = if (track.kid.any { it.toInt() != 0 }) track.kid else plan.kid

            // 1) 取一份 license（只此一次）
            drm = MediaDrm(C.WIDEVINE_UUID)
            val session = openSession(drm)
            val pssh = WidevinePssh.build(kid)
            val keyRequest = try {
                drm.getKeyRequest(session, pssh, KEY_REQUEST_MIME, MediaDrm.KEY_TYPE_STREAMING, HashMap())
            } catch (e: NotProvisionedException) {
                provision(drm)
                drm.getKeyRequest(session, pssh, KEY_REQUEST_MIME, MediaDrm.KEY_TYPE_STREAMING, HashMap())
            }
            val license = AppleWidevine.acquireLicense(keyRequest.data, plan.initDataUri, adamId)
            drm.provideKeyResponse(session, license)
            // MediaDrm.getMediaCrypto(byte[]) 不在公开 SDK 里，只能用 MediaCrypto(uuid, sessionId)
            val crypto = try {
                MediaCrypto(C.WIDEVINE_UUID, session)
            } catch (e: Exception) {
                return@withContext fail("拿不到 MediaCrypto：${e::class.simpleName} ${e.message}")
            }

            // 2) 逐分片解析样本
            val samples = ArrayList<Sample>()
            for (name in plan.segments) {
                val file = File(dir, name)
                if (!file.exists()) return@withContext fail("分片缺失：$name")
                samples += parseSegment(file.readBytes(), track)
            }
            if (samples.isEmpty()) return@withContext fail("没解析出任何样本")
            YunoLog.d(
                TAG,
                "parsed ${samples.size} samples scheme=${track.scheme} " +
                    "${track.sampleRate}Hz ${track.channelCount}ch iv=${track.perSampleIvSize}"
            )

            // 3) 解码落盘
            val sink = WavSink(out)
            sink.flush(track.sampleRate, track.channelCount, C.ENCODING_PCM_16BIT)
            if (!decode(samples, track, kid, crypto, sink)) {
                sink.abort()
                return@withContext fail("解码未跑完")
            }
            val seconds = sink.finish()
            if (seconds < 0) return@withContext false
            if (expectedSeconds != null && expectedSeconds > 0 && seconds / expectedSeconds < 0.97) {
                YunoLog.e(
                    TAG,
                    "落盘 ${"%.1f".format(seconds)}s < 清单 ${"%.1f".format(expectedSeconds)}s"
                )
                runCatching { out.delete() }
                return@withContext false
            }
            YunoLog.d(TAG, "decrypt ok ${samples.size} samples ${"%.1f".format(seconds)}s")
            true
        } catch (e: Exception) {
            YunoLog.e(TAG, "decrypt failed: ${e::class.simpleName} ${e.message}")
            runCatching { out.delete() }
            false
        } finally {
            runCatching { drm?.release() }
        }
    }

    private fun fail(reason: String): Boolean {
        YunoLog.e(TAG, reason)
        return false
    }

    // ---------------- DRM ----------------

    private fun openSession(drm: MediaDrm): ByteArray = try {
        drm.openSession()
    } catch (e: NotProvisionedException) {
        provisionBlocking(drm)
        drm.openSession()
    }

    private suspend fun provision(drm: MediaDrm) {
        val request = drm.provisionRequest
        val response = AppleWidevine.provision(request.data, request.defaultUrl)
        drm.provideProvisionResponse(response)
    }

    private fun provisionBlocking(drm: MediaDrm) {
        val request = drm.provisionRequest
        val response = kotlinx.coroutines.runBlocking {
            AppleWidevine.provision(request.data, request.defaultUrl)
        }
        drm.provideProvisionResponse(response)
    }

    // ---------------- 解码 ----------------

    private fun decode(
        samples: List<Sample>,
        track: Track,
        kid: ByteArray,
        crypto: MediaCrypto,
        sink: WavSink
    ): Boolean {
        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            track.sampleRate,
            track.channelCount
        )
        format.setByteBuffer("csd-0", ByteBuffer.wrap(track.asc))
        if (Build.VERSION.SDK_INT >= 24) {
            format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        }
        val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, crypto, 0)
        codec.start()

        val mode = when (track.scheme) {
            "cbcs", "cbc1" -> MediaCodec.CRYPTO_MODE_AES_CBC
            else -> MediaCodec.CRYPTO_MODE_AES_CTR
        }
        val info = MediaCodec.BufferInfo()
        var next = 0
        var ptsUs = 0L
        var inputDone = false
        var outputDone = false
        var idle = 0
        try {
            while (!outputDone) {
                var progressed = false

                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        progressed = true
                        if (next < samples.size) {
                            val sample = samples[next++]
                            val buffer = codec.getInputBuffer(inIndex) ?: continue
                            buffer.clear()
                            buffer.put(sample.data)
                            val cryptoInfo = MediaCodec.CryptoInfo()
                            val clear = if (sample.clearBytes.isEmpty()) {
                                intArrayOf(0)
                            } else {
                                sample.clearBytes
                            }
                            val encrypted = if (sample.encryptedBytes.isEmpty()) {
                                intArrayOf(sample.data.size)
                            } else {
                                sample.encryptedBytes
                            }
                            // API 37 的公开签名是 6 参：mode 必须直接传进 set()
                            cryptoInfo.set(
                                clear.size,
                                clear,
                                encrypted,
                                kid,
                                sample.iv,
                                mode
                            )
                            if (track.scheme == "cbcs" && Build.VERSION.SDK_INT >= 24) {
                                cryptoInfo.setPattern(
                                    MediaCodec.CryptoInfo.Pattern(
                                        track.cryptBlocks,
                                        track.skipBlocks
                                    )
                                )
                            }
                            codec.queueSecureInputBuffer(inIndex, 0, cryptoInfo, ptsUs, 0)
                            ptsUs += sample.durationUs
                        } else {
                            codec.queueInputBuffer(
                                inIndex,
                                0,
                                0,
                                ptsUs,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        }
                    }
                }

                when (val outIndex = codec.dequeueOutputBuffer(info, TIMEOUT_US)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        progressed = true
                        val outFormat = codec.outputFormat
                        val sampleRate = runCatching {
                            outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }.getOrDefault(track.sampleRate)
                        val channels = runCatching {
                            outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }.getOrDefault(track.channelCount)
                        sink.flush(sampleRate, channels, C.ENCODING_PCM_16BIT)
                    }

                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit

                    else -> if (outIndex >= 0) {
                        progressed = true
                        val buffer = codec.getOutputBuffer(outIndex)
                        if (buffer != null && info.size > 0) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            sink.handleBuffer(buffer)
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }

                if (progressed) {
                    idle = 0
                } else if (++idle > 500) {
                    YunoLog.e(TAG, "解码器卡住（连续 500 次无进展）")
                    return false
                }
            }
            return true
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
    }

    // ---------------- 清单 ----------------

    private fun parseManifest(text: String): Plan? {
        val lines = text.lines().map { it.trim() }
        val keyLine = lines.firstOrNull { it.startsWith("#EXT-X-KEY") } ?: return null
        val uri = Regex("URI=\"([^\"]+)\"").find(keyLine)?.groupValues?.get(1) ?: return null
        if (!uri.startsWith("data:")) return null
        val kid = runCatching {
            Base64.decode(uri.substringAfter("base64,", ""), Base64.DEFAULT)
        }.getOrNull() ?: return null
        if (kid.isEmpty()) return null
        val initName = lines.firstOrNull { it.startsWith("#EXT-X-MAP") }
            ?.let { Regex("URI=\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
            ?: return null
        val segments = lines.filter { it.isNotEmpty() && !it.startsWith("#") }
        if (segments.isEmpty()) return null
        return Plan(initName, uri, kid, segments)
    }

    // ---------------- init 段 ----------------

    private fun parseInit(data: ByteArray): Track? {
        val moov = boxes(data, 0, data.size).firstOrNull { it.type == "moov" } ?: return null
        val trak = boxes(data, moov.payload, moov.end).firstOrNull { it.type == "trak" } ?: return null
        val trakChildren = boxes(data, trak.payload, trak.end)

        var trackId = -1L
        trakChildren.firstOrNull { it.type == "tkhd" }?.let { tkhd ->
            val version = u8(data, tkhd.payload)
            val offset = tkhd.payload + 4 + if (version == 1) 16 else 8
            trackId = u32(data, offset)
        }

        val mdia = trakChildren.firstOrNull { it.type == "mdia" } ?: return null
        val minf = boxes(data, mdia.payload, mdia.end).firstOrNull { it.type == "minf" } ?: return null
        val stbl = boxes(data, minf.payload, minf.end).firstOrNull { it.type == "stbl" } ?: return null
        val stsd = boxes(data, stbl.payload, stbl.end).firstOrNull { it.type == "stsd" } ?: return null
        // stsd：version/flags(4) + entry_count(4) 之后才是 sample entry
        val entry = boxes(data, stsd.payload + 8, stsd.end)
            .firstOrNull { it.type == "mp4a" || it.type == "enca" } ?: return null

        // AudioSampleEntry：6 保留 + 2 dref + 8(version/revision/vendor) 之后是声道数与采样率
        val channelCount = u16(data, entry.payload + 16)
        val sampleRate = (u32(data, entry.payload + 24) ushr 16).toInt()
        val children = boxes(data, entry.payload + 28, entry.end)
        val asc = children.firstOrNull { it.type == "esds" }?.let { parseAsc(data, it) } ?: return null

        var scheme = "cenc"
        var kid = ByteArray(16)
        var perSampleIvSize = 8
        var constantIv: ByteArray? = null
        var cryptBlocks = 0
        var skipBlocks = 0

        val sinf = children.firstOrNull { it.type == "sinf" }
        if (sinf != null) {
            val sinfChildren = boxes(data, sinf.payload, sinf.end)
            sinfChildren.firstOrNull { it.type == "schm" }?.let {
                scheme = str(data, it.payload + 4)
            }
            val schi = sinfChildren.firstOrNull { it.type == "schi" }
            val tenc = schi?.let { container ->
                boxes(data, container.payload, container.end).firstOrNull { it.type == "tenc" }
            }
            if (tenc != null) {
                val version = u8(data, tenc.payload)
                var p = tenc.payload + 4
                val pattern = u8(data, p)
                p += 1
                if (version >= 1) {
                    cryptBlocks = (pattern shr 4) and 0xF
                    skipBlocks = pattern and 0xF
                }
                val isProtected = u8(data, p)
                p += 1
                perSampleIvSize = u8(data, p)
                p += 1
                kid = data.copyOfRange(p, p + 16)
                p += 16
                if (isProtected == 1 && perSampleIvSize == 0) {
                    val size = u8(data, p)
                    p += 1
                    constantIv = data.copyOfRange(p, p + size)
                }
            }
        }
        if (sampleRate <= 0 || channelCount <= 0) return null
        return Track(
            sampleRate = sampleRate,
            channelCount = channelCount,
            asc = asc,
            scheme = scheme,
            kid = kid,
            perSampleIvSize = perSampleIvSize,
            constantIv = constantIv,
            cryptBlocks = cryptBlocks,
            skipBlocks = skipBlocks,
            trackId = trackId
        )
    }

    /** esds → DecoderConfigDescriptor(0x04) → DecoderSpecificInfo(0x05) = AudioSpecificConfig */
    private fun parseAsc(data: ByteArray, esds: Box): ByteArray? {
        var p = esds.payload + 4
        if (u8(data, p) != 0x03) return null
        p = readDescriptorLength(data, p + 1).second
        p += 3 // ES_ID(2) + flags(1)
        if (u8(data, p) != 0x04) return null
        p = readDescriptorLength(data, p + 1).second
        p += 13 // objectType + streamType/bufferSize(3) + maxBitrate(4) + avgBitrate(4)
        if (u8(data, p) != 0x05) return null
        val (length, start) = readDescriptorLength(data, p + 1)
        if (length <= 0 || start + length > data.size) return null
        return data.copyOfRange(start, start + length)
    }

    // ---------------- 媒体分片 ----------------

    private fun parseSegment(data: ByteArray, track: Track): List<Sample> {
        val out = ArrayList<Sample>()
        for (moof in boxes(data, 0, data.size).filter { it.type == "moof" }) {
            for (traf in boxes(data, moof.payload, moof.end).filter { it.type == "traf" }) {
                val children = boxes(data, traf.payload, traf.end)
                val tfhd = children.firstOrNull { it.type == "tfhd" } ?: continue
                val flags = (u32(data, tfhd.payload) and 0xFFFFFF).toInt()
                var p = tfhd.payload + 4
                val trackId = u32(data, p)
                p += 4
                if (track.trackId > 0 && trackId != track.trackId) continue

                var baseDataOffset = -1L
                if (flags and 0x1 != 0) {
                    baseDataOffset = u64(data, p)
                    p += 8
                }
                if (flags and 0x2 != 0) p += 4
                var defaultDuration = 0L
                var defaultSize = 0L
                if (flags and 0x8 != 0) {
                    defaultDuration = u32(data, p)
                    p += 4
                }
                if (flags and 0x10 != 0) {
                    defaultSize = u32(data, p)
                    p += 4
                }
                if (flags and 0x20 != 0) p += 4

                // senc：每样本 IV（+ 可选子样本）
                val ivs = ArrayList<ByteArray>()
                val clears = ArrayList<IntArray>()
                val encrypts = ArrayList<IntArray>()
                children.firstOrNull { it.type == "senc" }?.let { senc ->
                    val sencFlags = (u32(data, senc.payload) and 0xFFFFFF).toInt()
                    var q = senc.payload + 4
                    val count = u32(data, q).toInt()
                    q += 4
                    repeat(count) {
                        if (track.perSampleIvSize > 0) {
                            ivs.add(data.copyOfRange(q, q + track.perSampleIvSize))
                            q += track.perSampleIvSize
                        } else {
                            ivs.add(ByteArray(0))
                        }
                        if (sencFlags and 0x2 != 0) {
                            val subSamples = u16(data, q)
                            q += 2
                            val clear = IntArray(subSamples)
                            val encrypted = IntArray(subSamples)
                            for (i in 0 until subSamples) {
                                clear[i] = u16(data, q)
                                q += 2
                                encrypted[i] = u32(data, q).toInt()
                                q += 4
                            }
                            clears.add(clear)
                            encrypts.add(encrypted)
                        } else {
                            clears.add(IntArray(0))
                            encrypts.add(IntArray(0))
                        }
                    }
                }

                var offset = if (baseDataOffset >= 0) baseDataOffset else moof.start.toLong()
                var index = 0
                for (trun in children.filter { it.type == "trun" }) {
                    val trunFlags = (u32(data, trun.payload) and 0xFFFFFF).toInt()
                    var q = trun.payload + 4
                    val count = u32(data, q).toInt()
                    q += 4
                    if (trunFlags and 0x1 != 0) {
                        val base = if (baseDataOffset >= 0) baseDataOffset else moof.start.toLong()
                        offset = base + u32(data, q).toInt()
                        q += 4
                    }
                    if (trunFlags and 0x4 != 0) q += 4
                    repeat(count) {
                        var duration = defaultDuration
                        var size = defaultSize
                        if (trunFlags and 0x100 != 0) {
                            duration = u32(data, q)
                            q += 4
                        }
                        if (trunFlags and 0x200 != 0) {
                            size = u32(data, q)
                            q += 4
                        }
                        if (trunFlags and 0x400 != 0) q += 4
                        if (trunFlags and 0x800 != 0) q += 4

                        val length = size.toInt()
                        if (length <= 0 || offset < 0 || offset + length > data.size) {
                            YunoLog.e(TAG, "样本越界 offset=$offset size=$length file=${data.size}")
                            return out
                        }
                        val iv = when {
                            index < ivs.size && ivs[index].isNotEmpty() -> ivs[index]
                            track.constantIv != null -> track.constantIv
                            else -> ByteArray(16)
                        }
                        val durationUs = if (duration > 0 && track.sampleRate > 0) {
                            duration * 1_000_000L / track.sampleRate
                        } else if (track.sampleRate > 0) {
                            1024L * 1_000_000L / track.sampleRate
                        } else {
                            0L
                        }
                        out.add(
                            Sample(
                                data = data.copyOfRange(offset.toInt(), offset.toInt() + length),
                                iv = iv,
                                clearBytes = if (index < clears.size) clears[index] else IntArray(0),
                                encryptedBytes = if (index < encrypts.size) {
                                    encrypts[index]
                                } else {
                                    IntArray(0)
                                },
                                durationUs = durationUs
                            )
                        )
                        offset += length
                        index++
                    }
                }
            }
        }
        return out
    }

    // ---------------- 二进制小工具 ----------------

    private fun boxes(data: ByteArray, from: Int, to: Int): List<Box> {
        val out = ArrayList<Box>()
        var p = from
        while (p + 8 <= to) {
            var size = u32(data, p).toInt()
            val type = str(data, p + 4)
            var header = 8
            if (size == 1) {
                size = u64(data, p + 8).toInt()
                header = 16
            } else if (size == 0) {
                size = to - p
            }
            if (size < header || p + size > to) break
            out.add(Box(type, p, header, size))
            p += size
        }
        return out
    }

    /** MPEG-4 描述符长度：1~4 字节，最高位为续位标志。返回 (长度, 下一个位置) */
    private fun readDescriptorLength(data: ByteArray, start: Int): Pair<Int, Int> {
        var p = start
        var length = 0
        repeat(4) {
            if (p >= data.size) return length to p
            val b = u8(data, p)
            p += 1
            length = (length shl 7) or (b and 0x7F)
            if (b and 0x80 == 0) return length to p
        }
        return length to p
    }

    private fun u8(data: ByteArray, offset: Int): Int = data[offset].toInt() and 0xFF

    private fun u16(data: ByteArray, offset: Int): Int =
        (u8(data, offset) shl 8) or u8(data, offset + 1)

    private fun u32(data: ByteArray, offset: Int): Long =
        (u8(data, offset).toLong() shl 24) or
            (u8(data, offset + 1).toLong() shl 16) or
            (u8(data, offset + 2).toLong() shl 8) or
            u8(data, offset + 3).toLong()

    private fun u64(data: ByteArray, offset: Int): Long =
        (u32(data, offset) shl 32) or u32(data, offset + 4)

    private fun str(data: ByteArray, offset: Int): String =
        String(data, offset, 4, Charsets.US_ASCII)
}
