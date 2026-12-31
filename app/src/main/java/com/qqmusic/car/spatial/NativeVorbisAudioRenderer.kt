package com.qqmusic.car.spatial

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.CryptoConfig
import androidx.media3.decoder.DecoderException
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.SimpleDecoder
import androidx.media3.decoder.SimpleDecoderOutputBuffer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DecoderAudioRenderer
import java.nio.ByteBuffer

class NativeVorbisDecoderException(message: String, cause: Throwable? = null) :
    DecoderException(message, cause)

/**
 * 原生 Xiph libvorbis 多声道解码器（支持 1..255 声道，完整解码 QQ 音乐 Q003 12 声道 7.1.4 Ogg Vorbis）。
 */
@OptIn(UnstableApi::class)
class NativeVorbisDecoder(
    initializationData: List<ByteArray>,
    maxOutputChannels: Int,
    targetLayoutCode: Int = 0,
) : SimpleDecoder<DecoderInputBuffer, SimpleDecoderOutputBuffer, NativeVorbisDecoderException>(
    Array(NUM_INPUT_BUFFERS) { DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT) },
    Array(NUM_OUTPUT_BUFFERS) { SimpleDecoderOutputBuffer { /* replaced in createOutputBuffer */ } },
) {
    private var nativeHandle: Long = 0L
    val sampleRate: Int
    val sourceChannels: Int
    val outputChannels: Int

    init {
        if (!SafNativeEngine.isAvailable) {
            throw NativeVorbisDecoderException("Native library libqqcar_saf.so unavailable")
        }
        if (initializationData.size < 2) {
            throw NativeVorbisDecoderException("Vorbis initializationData missing id/setup headers (${initializationData.size})")
        }
        nativeHandle = nativeInit(initializationData[0], initializationData[1], maxOutputChannels, targetLayoutCode)
        if (nativeHandle == 0L) {
            throw NativeVorbisDecoderException("Xiph libvorbis header init failed")
        }
        sampleRate = nativeGetSampleRate(nativeHandle)
        sourceChannels = nativeGetSourceChannels(nativeHandle)
        outputChannels = nativeGetOutputChannels(nativeHandle)
        setInitialInputBufferSize(INITIAL_INPUT_BUFFER_SIZE)
    }

    override fun getName(): String = "QqCarNativeVorbis($sourceChannels->${outputChannels}ch)"

    override fun createInputBuffer(): DecoderInputBuffer =
        DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT)

    override fun createOutputBuffer(): SimpleDecoderOutputBuffer =
        SimpleDecoderOutputBuffer(::releaseOutputBuffer)

    override fun createUnexpectedDecodeException(error: Throwable): NativeVorbisDecoderException =
        NativeVorbisDecoderException("Unexpected Vorbis decode error", error)

    override fun decode(
        inputBuffer: DecoderInputBuffer,
        outputBuffer: SimpleDecoderOutputBuffer,
        reset: Boolean,
    ): NativeVorbisDecoderException? {
        if (reset && nativeHandle != 0L) {
            nativeReset(nativeHandle)
        }
        val inData = inputBuffer.data ?: return null
        val inPos = inData.position()
        val inLen = inData.remaining()
        if (inLen <= 0) {
            outputBuffer.init(inputBuffer.timeUs, 0)
            outputBuffer.shouldBeSkipped = true
            return null
        }

        // 单帧 Vorbis 最大 8192 采样 × outputChannels × 2 字节
        val outCap = MAX_FRAMES_PER_PACKET * outputChannels * 2
        val outBuf = outputBuffer.init(inputBuffer.timeUs, outCap)
        val writtenBytes = nativeDecodePacket(
            handle = nativeHandle,
            inputBuffer = inData,
            inputPos = inPos,
            inputLen = inLen,
            outputBuffer = outBuf,
            outputCapacityBytes = outCap,
        )
        if (writtenBytes < 0) {
            return NativeVorbisDecoderException("Native Vorbis decode error: $writtenBytes")
        }
        if (writtenBytes == 0) {
            outputBuffer.shouldBeSkipped = true
        } else {
            outBuf.position(0)
            outBuf.limit(writtenBytes)
        }
        return null
    }

    override fun release() {
        super.release()
        val h = nativeHandle
        if (h != 0L) {
            nativeHandle = 0L
            nativeRelease(h)
        }
    }

    companion object {
        private const val NUM_INPUT_BUFFERS = 16
        private const val NUM_OUTPUT_BUFFERS = 16
        private const val INITIAL_INPUT_BUFFER_SIZE = 16 * 1024
        private const val MAX_FRAMES_PER_PACKET = 8192

        @JvmStatic
        private external fun nativeInit(
            idHeader: ByteArray,
            setupHeader: ByteArray,
            maxOutputChannels: Int,
            targetLayoutCode: Int,
        ): Long

        @JvmStatic
        private external fun nativeGetSampleRate(handle: Long): Int

        @JvmStatic
        private external fun nativeGetSourceChannels(handle: Long): Int

        @JvmStatic
        private external fun nativeGetOutputChannels(handle: Long): Int

        @JvmStatic
        private external fun nativeReset(handle: Long)

        @JvmStatic
        private external fun nativeRelease(handle: Long)

        @JvmStatic
        private external fun nativeDecodePacket(
            handle: Long,
            inputBuffer: ByteBuffer,
            inputPos: Int,
            inputLen: Int,
            outputBuffer: ByteBuffer,
            outputCapacityBytes: Int,
        ): Int
    }
}

/**
 * Media3 自定义音频渲染器：优先接管所有 Ogg Vorbis 音轨（特别是 12 声道 7.1.4 Q003），
 * 绕过 Android 系统 c2.android.vorbis.decoder 的 8 声道上限与时间戳错乱缺陷。
 */
@OptIn(UnstableApi::class)
class NativeVorbisAudioRenderer(
    eventHandler: Handler?,
    eventListener: AudioRendererEventListener?,
    audioSink: AudioSink,
    private val maxOutputChannelsProvider: () -> Int,
    private val targetLayoutCodeProvider: () -> Int = { 0 },
    private val onDecodedStreamInfo: (sourceChannels: Int, outputChannels: Int, sampleRate: Int) -> Unit,
) : DecoderAudioRenderer<NativeVorbisDecoder>(eventHandler, eventListener, audioSink) {

    override fun getName(): String = "QqCarNativeVorbisRenderer"

    override fun supportsFormatInternal(format: Format): Int {
        if (!SafNativeEngine.isAvailable) return C.FORMAT_UNSUPPORTED_TYPE
        if (format.sampleMimeType != MimeTypes.AUDIO_VORBIS) return C.FORMAT_UNSUPPORTED_TYPE
        if (format.cryptoType != C.CRYPTO_TYPE_NONE) return C.FORMAT_UNSUPPORTED_DRM
        if (format.initializationData.size < 2) return C.FORMAT_UNSUPPORTED_SUBTYPE
        val outCh = resolveTargetChannels(format.channelCount, maxOutputChannelsProvider())
        val pcmFormat = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setChannelCount(outCh)
            .setSampleRate(format.sampleRate.takeIf { it > 0 } ?: 44100)
            .setPcmEncoding(C.ENCODING_PCM_16BIT)
            .build()
        return if (sinkSupportsFormat(pcmFormat)) C.FORMAT_HANDLED else C.FORMAT_UNSUPPORTED_SUBTYPE
    }

    override fun createDecoder(format: Format, cryptoConfig: CryptoConfig?): NativeVorbisDecoder {
        val dec = NativeVorbisDecoder(
            initializationData = format.initializationData,
            maxOutputChannels = maxOutputChannelsProvider(),
            targetLayoutCode = targetLayoutCodeProvider(),
        )
        onDecodedStreamInfo(dec.sourceChannels, dec.outputChannels, dec.sampleRate)
        return dec
    }

    override fun getOutputFormat(decoder: NativeVorbisDecoder): Format {
        return Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setChannelCount(decoder.outputChannels)
            .setSampleRate(decoder.sampleRate)
            .setPcmEncoding(C.ENCODING_PCM_16BIT)
            .build()
    }

    private fun resolveTargetChannels(srcCh: Int, maxOutCh: Int): Int {
        if (srcCh <= 2) return srcCh.coerceAtLeast(1)
        return when {
            maxOutCh >= 12 && srcCh >= 12 -> 12
            maxOutCh >= 10 && srcCh >= 10 -> 10
            maxOutCh >= 8 && srcCh >= 8 -> 8
            maxOutCh >= 6 && srcCh >= 6 -> 6
            else -> 2
        }
    }
}
