package com.xiaoliu.yuno.core.playback

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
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
 * 代价：按 1x 实时播完（伪装成正常播放，也天然不会打爆 Apple 的限流）。
 * 全程静音（volume = 0）。
 */
@UnstableApi
object OfflineCapture {

    private const val TAG = "Capture"

    /**
     * @param manifestUri 本地加密清单（file://…/manifest.m3u8）
     * @param adamId 曲目 id（license 请求要带；清单是本地文件时重写层取不到）
     */
    suspend fun captureToWav(
        context: Context,
        manifestUri: String,
        adamId: String,
        out: File
    ): Boolean = withContext(Dispatchers.Main) {
        // 本地清单文件名里没有 mzaf_A<id>，先把 adamId 塞进上下文，重写层会补 initData
        WidevineContext.update(adamId, "")
        val sink = WavSink(out)
        val player = ExoPlayer.Builder(context)
            .setRenderersFactory(WavCaptureRenderersFactory(context, sink))
            .setMediaSourceFactory(PlaybackMediaSources.mediaSourceFactory(context))
            .build()
        player.volume = 0f
        player.setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus = */ false)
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
            return@withContext false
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

    /** 收尾：raw PCM + 44 字节头 = WAV */
    fun finish(): Boolean {
        runCatching { stream?.flush(); stream?.close() }
        stream = null
        if (!rawFile.exists() || rawFile.length() <= 0) {
            YunoLog.e("Capture", "no pcm captured")
            abort()
            return false
        }
        val bits = 16
        val dataSize = rawFile.length()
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
                "wav ${out.name} ${out.length() / 1024 / 1024}MB ${sampleRate}Hz ${channels}ch"
            )
            true
        }.getOrElse {
            YunoLog.e("Capture", "compose wav failed: ${it.message}")
            abort()
            false
        }
    }

    fun abort() {
        runCatching { stream?.close() }
        stream = null
        runCatching { rawFile.delete() }
        runCatching { out.delete() }
    }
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
