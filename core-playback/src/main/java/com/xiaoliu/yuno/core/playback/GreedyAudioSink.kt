package com.xiaoliu.yuno.core.playback

import androidx.media3.common.AudioAttributes
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioSink
import java.nio.ByteBuffer

/**
 * 「不等实时」的音频落盘 sink（3.8.2-r）。
 *
 * 3.8.0/3.8.1 走的是伪装播放：ExoPlayer 按播放时钟喂数据，12 倍速也只是把时钟拨快，
 * 还得过一遍真实 AudioTrack，设备一限速就退化成 1~2 倍速，65 首歌要跑半小时。
 *
 * 这里直接顶掉 [AudioSink]：不接任何音频输出，PCM 来了立刻写盘并返回「已消费」，
 * 播放位置按写进去的音频时长往前跳 —— 解码器多快就多快，与实时播放彻底脱钩。
 * 解密、CENC 解析、清单重写全部沿用已经在真机跑通的播放链路。
 *
 * 关键约束（media3 1.11.1 字节码实证）：
 *  - [supportsFormat] 收到**编码格式**（AAC）时必须返回 false，否则
 *    `MediaCodecAudioRenderer.shouldUseBypass` 会绕过解码器把 AAC 原始字节喂进来；
 *  - 收到 16bit PCM 时必须返回 true，否则渲染器直接判 FORMAT_UNSUPPORTED；
 *  - [getFormatSupport] 对 float PCM 不能返回 SINK_FORMAT_SUPPORTED_DIRECTLY，
 *    否则 `getMediaFormat` 会要求解码器输出 float（我们只要 16bit）；
 *  - 必须回调 [AudioSink.Listener.onPositionAdvancing]，否则渲染器认为位置没在推进，
 *    每次 render 都退回 10ms 保守节奏。
 */
@UnstableApi
internal class GreedyAudioSink(private val sink: WavSink) : AudioSink {

    private var listener: AudioSink.Listener? = null
    private var sampleRate = 44100
    private var channelCount = 2
    private var pcmEncoding = C.ENCODING_PCM_16BIT
    private var playbackParameters = PlaybackParameters.DEFAULT
    private var audioAttributes = AudioAttributes.DEFAULT
    private var skipSilenceEnabled = false

    private var ended = false
    private var positionUs = 0L
    private var reportedAdvancing = false

    override fun setListener(listener: AudioSink.Listener) {
        this.listener = listener
    }

    override fun supportsFormat(format: Format): Boolean =
        getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun getFormatSupport(format: Format): Int = when {
        format.pcmEncoding == C.ENCODING_PCM_16BIT -> AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
        Util.isEncodingLinearPcm(format.pcmEncoding) ->
            AudioSink.SINK_FORMAT_SUPPORTED_WITH_TRANSCODING
        else -> AudioSink.SINK_FORMAT_UNSUPPORTED
    }

    override fun configure(config: AudioSink.AudioSinkConfig) {
        val format = config.format
        if (format.sampleRate > 0) sampleRate = format.sampleRate
        if (format.channelCount > 0) channelCount = format.channelCount
        pcmEncoding = if (Util.isEncodingLinearPcm(format.pcmEncoding)) {
            format.pcmEncoding
        } else {
            C.ENCODING_PCM_16BIT
        }
        sink.flush(sampleRate, channelCount, pcmEncoding)
        ended = false
    }

    override fun play() = Unit

    override fun pause() = Unit

    /** 不重置位置：我们要的是把整首歌的 PCM 一路追加下去。 */
    override fun handleDiscontinuity() = Unit

    override fun handleBuffer(
        buffer: ByteBuffer,
        bufferPresentationTimeUs: Long,
        encodedAccessUnitCount: Int
    ): Boolean {
        val bytes = buffer.remaining()
        if (bytes <= 0) return true
        sink.handleBuffer(buffer)
        val frameSize = Util.getPcmFrameSize(pcmEncoding, channelCount).coerceAtLeast(1)
        val frames = bytes / frameSize
        if (frames > 0 && sampleRate > 0) {
            positionUs += frames * 1_000_000L / sampleRate
        }
        if (!reportedAdvancing) {
            reportedAdvancing = true
            listener?.onPositionAdvancing(positionUs)
        }
        return true
    }

    override fun playToEndOfStream() {
        ended = true
    }

    override fun isEnded(): Boolean = ended

    /** 恒为 true：数据来了就落盘，渲染器不需要等我们「播完」。 */
    override fun hasPendingData(): Boolean = true

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        this.playbackParameters = playbackParameters
    }

    override fun getPlaybackParameters(): PlaybackParameters = playbackParameters

    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) {
        this.skipSilenceEnabled = skipSilenceEnabled
    }

    override fun getSkipSilenceEnabled(): Boolean = skipSilenceEnabled

    override fun setAudioAttributes(audioAttributes: AudioAttributes) {
        this.audioAttributes = audioAttributes
    }

    override fun getAudioAttributes(): AudioAttributes = audioAttributes

    override fun setAudioSessionId(audioSessionId: Int) = Unit

    override fun setAuxEffectInfo(auxEffectInfo: AuxEffectInfo) = Unit

    /** 没有真实缓冲；0 会让渲染器走 10ms 的最小轮询节奏。 */
    override fun getAudioTrackBufferSizeUs(): Long = 0L

    /** 媒体时钟：写进去多少音频，位置就前进多少 —— 渲染器据此认为「播得动」。 */
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long = positionUs

    override fun enableTunnelingV21() = Unit

    override fun disableTunneling() = Unit

    override fun setVolume(volume: Float) = Unit

    override fun flush() {
        ended = false
    }

    override fun reset() {
        ended = false
        reportedAdvancing = false
    }
}
