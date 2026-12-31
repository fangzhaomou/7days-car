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

class NativeFlacDecoderException(message: String, cause: Throwable? = null) :
    DecoderException(message, cause)

/**
 * 进程内原生 ARM64 NEON FLAC 帧级无损解码器（dr_flac + DirectByteBuffer 零拷贝）：
 * - 彻底绕过 Android 跨进程 Codec2 软解（c2.android.flac.decoder in media.swcodec），
 *   消除 192kHz/24bit 臻品母带每秒 1.5MB PCM 的 Binder/Ashmem 跨进程搬运与调度开销；
 * - 16-bit 源直接输出 PCM_16BIT，24-bit/32-bit Hi-Res 与臻品母带无损左对齐直出 PCM_32BIT（或自动回退 PCM_24BIT/PCM_16BIT）；
 * - 若遇到非常规封装头自动交由 MediaCodecAudioRenderer 兜底，保证 0 兼容性回退。
 */
@OptIn(UnstableApi::class)
class NativeFlacDecoder(
    initializationData: List<ByteArray>,
    val pcmEncoding: Int,
) : SimpleDecoder<DecoderInputBuffer, SimpleDecoderOutputBuffer, NativeFlacDecoderException>(
    Array(NUM_INPUT_BUFFERS) { DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT) },
    Array(NUM_OUTPUT_BUFFERS) { SimpleDecoderOutputBuffer { /* replaced in createOutputBuffer */ } },
) {
    private var nativeHandle: Long = 0L
    val sampleRate: Int
    val channels: Int
    val bitsPerSample: Int
    val maxBlockSize: Int

    private val outputMode: Int = when (pcmEncoding) {
        C.ENCODING_PCM_16BIT -> MODE_PCM_16
        C.ENCODING_PCM_24BIT -> MODE_PCM_24
        else -> MODE_PCM_32
    }
    private val bytesPerSample: Int = when (outputMode) {
        MODE_PCM_16 -> 2
        MODE_PCM_24 -> 3
        else -> 4
    }

    init {
        if (!SafNativeEngine.isAvailable) {
            throw NativeFlacDecoderException("Native library libqqcar_saf.so unavailable")
        }
        val header = initializationData.firstOrNull()
            ?: throw NativeFlacDecoderException("FLAC initializationData missing STREAMINFO header")
        nativeHandle = nativeInit(header)
        if (nativeHandle == 0L) {
            throw NativeFlacDecoderException("dr_flac STREAMINFO init failed (len=${header.size})")
        }
        sampleRate = nativeGetSampleRate(nativeHandle)
        channels = nativeGetChannels(nativeHandle)
        bitsPerSample = nativeGetBitsPerSample(nativeHandle)
        maxBlockSize = nativeGetMaxBlockSize(nativeHandle).coerceIn(4096, 65535)
        setInitialInputBufferSize(INITIAL_INPUT_BUFFER_SIZE)
    }

    override fun getName(): String = "QqCarNativeFlac(${bitsPerSample}bit/${sampleRate}Hz/${channels}ch)"

    override fun createInputBuffer(): DecoderInputBuffer =
        DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT)

    override fun createOutputBuffer(): SimpleDecoderOutputBuffer =
        SimpleDecoderOutputBuffer(::releaseOutputBuffer)

    override fun createUnexpectedDecodeException(error: Throwable): NativeFlacDecoderException =
        NativeFlacDecoderException("Unexpected native FLAC decode error", error)

    override fun decode(
        inputBuffer: DecoderInputBuffer,
        outputBuffer: SimpleDecoderOutputBuffer,
        reset: Boolean,
    ): NativeFlacDecoderException? {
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

        // 单帧最大 PCM 字节预算（常规 4096~16384 帧，遇超长块时一次性扩展至 65535 帧重试）
        var frameCap = maxBlockSize.coerceAtLeast(8192)
        var outCap = frameCap * channels * bytesPerSample
        var outBuf = outputBuffer.init(inputBuffer.timeUs, outCap)
        var writtenBytes = nativeDecodeFrame(
            handle = nativeHandle,
            inputBuffer = inData,
            inputPos = inPos,
            inputLen = inLen,
            outputBuffer = outBuf,
            outputCapacityBytes = outCap,
            outputMode = outputMode,
        )
        if (writtenBytes == -2 && frameCap < 65535) {
            frameCap = 65535
            outCap = frameCap * channels * bytesPerSample
            outBuf = outputBuffer.init(inputBuffer.timeUs, outCap)
            writtenBytes = nativeDecodeFrame(
                handle = nativeHandle,
                inputBuffer = inData,
                inputPos = inPos,
                inputLen = inLen,
                outputBuffer = outBuf,
                outputCapacityBytes = outCap,
                outputMode = outputMode,
            )
        }
        if (writtenBytes < 0) {
            return NativeFlacDecoderException("Native FLAC decode error: $writtenBytes")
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
        private const val NUM_INPUT_BUFFERS = 12
        private const val NUM_OUTPUT_BUFFERS = 12
        private const val INITIAL_INPUT_BUFFER_SIZE = 32 * 1024
        private const val MODE_PCM_16 = 0
        private const val MODE_PCM_32 = 1
        private const val MODE_PCM_24 = 2

        /** 校验 Media3 FlacExtractor 提供的 STREAMINFO 头是否可由进程内原生解码器接管。 */
        internal fun parseStreamInfoBitsAndSupport(initData: List<ByteArray>): StreamInfoHeader? {
            val raw = initData.firstOrNull() ?: return null
            val offset = when {
                raw.size >= 42 &&
                    raw[0] == 'f'.code.toByte() &&
                    raw[1] == 'L'.code.toByte() &&
                    raw[2] == 'a'.code.toByte() &&
                    raw[3] == 'C'.code.toByte() &&
                    (raw[4].toInt() and 0x7F) == 0 -> 8
                raw.size == 34 -> 0
                else -> return null
            }
            if (raw.size < offset + 34) return null
            // STREAMINFO 布局：
            // [10..12] sampleRate (20 bit) | channels-1 (3 bit) | bps-1 (5 bit) | totalSamples高4bit
            val b10 = raw[offset + 10].toInt() and 0xFF
            val b11 = raw[offset + 11].toInt() and 0xFF
            val b12 = raw[offset + 12].toInt() and 0xFF
            val b13 = raw[offset + 13].toInt() and 0xFF
            val sampleRate = (b10 shl 12) or (b11 shl 4) or (b12 ushr 4)
            val channels = ((b12 ushr 1) and 0x07) + 1
            val bitsPerSample = (((b12 and 0x01) shl 4) or (b13 ushr 4)) + 1
            if (sampleRate <= 0 || channels !in 1..8 || bitsPerSample !in 8..32) return null
            return StreamInfoHeader(
                sampleRate = sampleRate,
                channels = channels,
                bitsPerSample = bitsPerSample,
            )
        }

        internal data class StreamInfoHeader(
            val sampleRate: Int,
            val channels: Int,
            val bitsPerSample: Int,
        )

        @JvmStatic
        private external fun nativeInit(header: ByteArray): Long

        @JvmStatic
        private external fun nativeGetSampleRate(handle: Long): Int

        @JvmStatic
        private external fun nativeGetChannels(handle: Long): Int

        @JvmStatic
        private external fun nativeGetBitsPerSample(handle: Long): Int

        @JvmStatic
        private external fun nativeGetMaxBlockSize(handle: Long): Int

        @JvmStatic
        private external fun nativeReset(handle: Long)

        @JvmStatic
        private external fun nativeRelease(handle: Long)

        @JvmStatic
        private external fun nativeDecodeFrame(
            handle: Long,
            inputBuffer: ByteBuffer,
            inputPos: Int,
            inputLen: Int,
            outputBuffer: ByteBuffer,
            outputCapacityBytes: Int,
            outputMode: Int,
        ): Int
    }
}

/**
 * Media3 自定义进程内原生 FLAC 音频渲染器：
 * 优先于系统 MediaCodecAudioRenderer 接管标准 FLAC（CD 16bit/44.1kHz、Hi-Res 24bit/96kHz、臻品母带 24bit/192kHz），
 * 消除跨进程 Codec2 软解 IPC 开销，大幅降低稳态播歌 CPU 占用。
 */
@OptIn(UnstableApi::class)
class NativeFlacAudioRenderer(
    eventHandler: Handler?,
    eventListener: AudioRendererEventListener?,
    audioSink: AudioSink,
    private val preferHighBitDepthProvider: () -> Boolean = { true },
) : DecoderAudioRenderer<NativeFlacDecoder>(eventHandler, eventListener, audioSink) {

    override fun getName(): String = "QqCarNativeFlacRenderer"

    override fun supportsFormatInternal(format: Format): Int {
        if (!SafNativeEngine.isAvailable) return C.FORMAT_UNSUPPORTED_TYPE
        if (format.sampleMimeType != MimeTypes.AUDIO_FLAC) return C.FORMAT_UNSUPPORTED_TYPE
        if (format.cryptoType != C.CRYPTO_TYPE_NONE) return C.FORMAT_UNSUPPORTED_DRM
        val info = NativeFlacDecoder.parseStreamInfoBitsAndSupport(format.initializationData)
            ?: return C.FORMAT_UNSUPPORTED_SUBTYPE
        val chosenEncoding = selectBestPcmEncoding(info)
        return if (chosenEncoding != C.ENCODING_INVALID) C.FORMAT_HANDLED else C.FORMAT_UNSUPPORTED_SUBTYPE
    }

    override fun createDecoder(format: Format, cryptoConfig: CryptoConfig?): NativeFlacDecoder {
        val info = NativeFlacDecoder.parseStreamInfoBitsAndSupport(format.initializationData)
            ?: throw NativeFlacDecoderException("Missing valid FLAC STREAMINFO")
        val encoding = selectBestPcmEncoding(info)
        if (encoding == C.ENCODING_INVALID) {
            throw NativeFlacDecoderException("AudioSink rejected PCM output for FLAC ${info.sampleRate}Hz/${info.channels}ch")
        }
        return NativeFlacDecoder(
            initializationData = format.initializationData,
            pcmEncoding = encoding,
        )
    }

    override fun getOutputFormat(decoder: NativeFlacDecoder): Format {
        return Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setChannelCount(decoder.channels)
            .setSampleRate(decoder.sampleRate)
            .setPcmEncoding(decoder.pcmEncoding)
            .build()
    }

    private fun selectBestPcmEncoding(info: NativeFlacDecoder.Companion.StreamInfoHeader): Int {
        // 仅当设备总线真实支持 Float/高解析输出或空间引擎需要 24bit 浮点精算时输出 PCM_32BIT；
        // 普通 16-bit HAL 原声直通场景直接由 C11 ARM64 NEON dr_flac 一步输出 PCM_16BIT，
        // 彻底绕过 Media3 DefaultAudioSink 在 Java 层逐样本 32->16 转换（单核 CPU 直降 ~8%~10%）。
        val useHighBitDepth = info.bitsPerSample > 16 && preferHighBitDepthProvider()
        val candidates = if (!useHighBitDepth) {
            intArrayOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_32BIT)
        } else {
            intArrayOf(C.ENCODING_PCM_32BIT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_16BIT)
        }
        for (enc in candidates) {
            val rawFormat = Format.Builder()
                .setSampleMimeType(MimeTypes.AUDIO_RAW)
                .setChannelCount(info.channels)
                .setSampleRate(info.sampleRate)
                .setPcmEncoding(enc)
                .build()
            if (sinkSupportsFormat(rawFormat)) {
                return enc
            }
        }
        return C.ENCODING_INVALID
    }
}
