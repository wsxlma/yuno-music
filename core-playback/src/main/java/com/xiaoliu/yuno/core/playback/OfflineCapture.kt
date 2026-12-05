package com.xiaoliu.yuno.core.playback

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import com.xiaoliu.yuno.core.network.YunoLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume

/**
 * 伪装播放一次，把解出来的 PCM 落成明文 WAV（3.8.0-r）。
 *
 * 为什么不用 MediaExtractor + MediaCrypto：SDK 里没有给 extractor 设 crypto 的入口，
 * CENC 每样本的加密信息只有 Media3 的解析器拿得到。所以直接复用已经在真机跑通的
 * 播放链路（清单重写 + Widevine 授权 + CENC 解析），在音频管线上挂一个 Tee 旁路。
 *
 * 产物是**明文** WAV：之后播放不需要再请求证书，可真离线。
 *
 * 速度（3.8.1-r）：默认 12 倍速伪装播放。倍数速只影响「多久播完」，旁路拿到的仍是
 * 完整解码 PCM；播完会按清单时长核对，缺尾巴就自动退回 1 倍速重录一遍。
 * 全程静音（volume = 0）。
 */
@UnstableApi
object OfflineCapture {

    private const val TAG = "Capture"

    /** 默认伪装播放倍速（小刘钦定 12 倍） */
    const val DEFAULT_SPEED = 12f

    /**
     * @param manifestUri 本地加密清单（file://…/manifest.m3u8）
     * @param adamId 曲目 id（license 请求要带；清单是本地文件时重写层取不到）
     * @param expectedSeconds 清单总时长；给了就核对落盘完整性
     */
    suspend fun captureToWav(
        context: Context,
        manifestUri: String,
        adamId: String,
        out: File,
        expectedSeconds: Double? = null,
        speed: Float = DEFAULT_SPEED
    ): Boolean {
        val fast = runCapture(context, manifestUri, adamId, out, speed)
        if (fast >= 0 && isComplete(fast, expectedSeconds)) return true
        if (speed == 1f) return false
        YunoLog.e(TAG, "capture incomplete at ${speed}x ($fast s), retry at 1x")
        val slow = runCapture(context, manifestUri, adamId, out, 1f)
        return slow >= 0 && isComplete(slow, expectedSeconds)
    }

    /**
     * 3.8.2-r 首选路径：下载完直接本地解码，不伪装实时播放。
     *
     * 走 [GreedyAudioSink]——不接音频输出，PCM 来了立刻落盘，解码器多快就多快。
     * 解密/CENC 解析/清单重写仍复用播放链路；失败或落盘不完整时退回伪装播放兜底。
     */
    suspend fun decodeToWav(
        context: Context,
        manifestUri: String,
        adamId: String,
        out: File,
        expectedSeconds: Double? = null
    ): Boolean {
        val decoded = runDecode(context, manifestUri, adamId, out)
        if (decoded >= 0 && isComplete(decoded, expectedSeconds)) {
            YunoLog.d(TAG, "decode ok ${"%.1f".format(decoded)}s")
            return true
        }
        YunoLog.e(TAG, "decode unusable (${"%.1f".format(decoded)}s), fallback to fake playback")
        return captureToWav(context, manifestUri, adamId, out, expectedSeconds)
    }

    /** 跑一遍本地解码；返回落盘秒数，失败返回 -1 */
    private suspend fun runDecode(
        context: Context,
        manifestUri: String,
        adamId: String,
        out: File
    ): Double = withContext(Dispatchers.Main) {
        WidevineContext.update(adamId, "")
        val sink = WavSink(out)
        val player = ExoPlayer.Builder(context)
            .setRenderersFactory(FastDecodeRenderersFactory(context, sink))
            .setMediaSourceFactory(PlaybackMediaSources.mediaSourceFactory(context))
            .build()
        player.setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus = */ false)
        player.playbackParameters = PlaybackParameters(1f)
        val ok = try {
            suspendCancellableCoroutine { cont ->
                val listener = object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED && cont.isActive) cont.resume(true)
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        YunoLog.e(TAG, "decode playback error: ${error.errorCodeName} ${error.message}")
                        if (cont.isActive) cont.resume(false)
                    }
                }
                player.addListener(listener)
                cont.invokeOnCancellation { player.removeListener(listener) }
                player.setMediaItem(MediaItem.fromUri(manifestUri))
                player.prepare()
                player.playWhenReady = true
            }
        } catch (e: Exception) {
            YunoLog.e(TAG, "decode failed: ${e.message}")
            false
        } finally {
            runCatching { player.release() }
        }
        if (!ok) {
            sink.abort()
            return@withContext -1.0
        }
        sink.finish()
    }

    /** 完整度判定：允许 3% 误差（尾部静音 / 编码器 padding） */
    private fun isComplete(captured: Double, expected: Double?): Boolean {
        if (expected == null || expected <= 0) return captured > 0
        val ratio = captured / expected
        if (ratio < 0.97) {
            YunoLog.e(TAG, "captured ${"%.1f".format(captured)}s < expected ${"%.1f".format(expected)}s")
            return false
        }
        return true
    }

    /** 跑一遍伪装播放；返回落盘秒数，失败返回 -1 */
    private suspend fun runCapture(
        context: Context,
        manifestUri: String,
        adamId: String,
        out: File,
        speed: Float
    ): Double = withContext(Dispatchers.Main) {
        // 本地清单文件名里没有 mzaf_A<id>，先把 adamId 塞进上下文，重写层会补 initData
        WidevineContext.update(adamId, "")
        val sink = WavSink(out)
        val player = ExoPlayer.Builder(context)
            .setRenderersFactory(WavCaptureRenderersFactory(context, sink))
            .setMediaSourceFactory(PlaybackMediaSources.mediaSourceFactory(context))
            .build()
        player.volume = 0f
        player.setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus = */ false)
        player.playbackParameters = PlaybackParameters(speed)
        val ok = try {
            suspendCancellableCoroutine { cont ->
                val listener = object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED && cont.isActive) cont.resume(true)
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        YunoLog.e(TAG, "capture playback error: ${error.errorCodeName} ${error.message}")
                        if (cont.isActive) cont.resume(false)
                    }
                }
                player.addListener(listener)
                cont.invokeOnCancellation { player.removeListener(listener) }
                player.setMediaItem(MediaItem.fromUri(manifestUri))
                player.prepare()
                player.playWhenReady = true
            }
        } catch (e: Exception) {
            YunoLog.e(TAG, "capture failed: ${e.message}")
            false
        } finally {
            runCatching { player.release() }
        }
        if (!ok) {
            sink.abort()
            return@withContext -1.0
        }
        sink.finish()
    }
}

/** 音频管线里的 PCM 旁路：把解码结果原样写盘，最后补 WAV 头。 */
internal class WavSink(private val out: File) : TeeAudioProcessor.AudioBufferSink {

    @Volatile private var sampleRate = 44100
    @Volatile private var channels = 2
    @Volatile private var encoding = C.ENCODING_PCM_16BIT

    private val rawFile = File(out.parentFile, out.name + ".raw")
    private var stream: OutputStream? = null

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        if (sampleRateHz > 0) sampleRate = sampleRateHz
        if (channelCount > 0) channels = channelCount
        this.encoding = encoding
        // 不重开文件：seek / 格式变化时继续追加，保持时间轴连续
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        val s = stream ?: runCatching {
            rawFile.parentFile?.mkdirs()
            rawFile.outputStream().buffered().also { stream = it }
        }.getOrNull() ?: return
        val src = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        when (encoding) {
            C.ENCODING_PCM_16BIT -> {
                val bytes = ByteArray(src.remaining())
                src.get(bytes)
                s.write(bytes)
            }
            C.ENCODING_PCM_FLOAT -> {
                val floats = src.asFloatBuffer()
                val bytes = ByteArray(floats.remaining() * 2)
                var i = 0
                while (floats.hasRemaining()) {
                    val v = (floats.get().coerceIn(-1f, 1f) * 32767f).toInt()
                    bytes[i++] = (v and 0xFF).toByte()
                    bytes[i++] = ((v shr 8) and 0xFF).toByte()
                }
                s.write(bytes)
            }
            else -> {
                val bytes = ByteArray(src.remaining())
                src.get(bytes)
                s.write(bytes)
            }
        }
    }

    /** 收尾：raw PCM + 44 字节头 = WAV。返回落盘时长（秒），失败返回 -1。 */
    fun finish(): Double {
        runCatching { stream?.flush(); stream?.close() }
        stream = null
        if (!rawFile.exists() || rawFile.length() <= 0) {
            YunoLog.e("Capture", "no pcm captured")
            abort()
            return -1.0
        }
        val bits = 16
        val dataSize = rawFile.length()
        val seconds = dataSize.toDouble() / (sampleRate.toLong() * channels * bits / 8)
        val header = java.io.ByteArrayOutputStream(44)
        fun ascii(s: String) = header.write(s.toByteArray(Charsets.US_ASCII))
        fun intLE(v: Int) {
            header.write(v and 0xFF)
            header.write((v shr 8) and 0xFF)
            header.write((v shr 16) and 0xFF)
            header.write((v shr 24) and 0xFF)
        }
        fun shortLE(v: Int) {
            header.write(v and 0xFF)
            header.write((v shr 8) and 0xFF)
        }
        ascii("RIFF")
        intLE((36 + dataSize).toInt())
        ascii("WAVE")
        ascii("fmt ")
        intLE(16)
        shortLE(1)
        shortLE(channels)
        intLE(sampleRate)
        intLE(sampleRate * channels * bits / 8)
        shortLE(channels * bits / 8)
        shortLE(bits)
        ascii("data")
        intLE(dataSize.toInt())

        return runCatching {
            java.io.FileOutputStream(out, false).use { fos ->
                fos.write(header.toByteArray())
                rawFile.inputStream().use { it.copyTo(fos) }
            }
            rawFile.delete()
            YunoLog.d(
                "Capture",
                "wav ${out.name} ${out.length() / 1024 / 1024}MB " +
                    "${sampleRate}Hz ${channels}ch ${"%.1f".format(seconds)}s"
            )
            seconds
        }.getOrElse {
            YunoLog.e("Capture", "compose wav failed: ${it.message}")
            abort()
            -1.0
        }
    }

    fun abort() {
        runCatching { stream?.close() }
        stream = null
        runCatching { rawFile.delete() }
        runCatching { out.delete() }
    }
}

/** RenderersFactory：音频输出整个换成「不等实时」的落盘 sink。 */
internal class FastDecodeRenderersFactory(
    context: Context,
    private val sink: WavSink
) : DefaultRenderersFactory(context) {

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink = GreedyAudioSink(sink)
}

/** RenderersFactory：只在音频管线挂一个 Tee 旁路，其余保持原样。 */
internal class WavCaptureRenderersFactory(
    context: Context,
    private val sink: TeeAudioProcessor.AudioBufferSink
) : DefaultRenderersFactory(context) {

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink {
        return DefaultAudioSink.Builder(context)
            .setAudioProcessorChain(
                // 只挂 Tee：不带 SilenceSkipping / Sonic，保证落盘的是原样音频
                DefaultAudioSink.DefaultAudioProcessorChain(TeeAudioProcessor(sink))
            )
            .build()
    }
}
