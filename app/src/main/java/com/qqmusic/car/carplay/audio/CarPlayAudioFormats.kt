package com.qqmusic.car.carplay.audio

import android.media.AudioFormat
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class CarPlayAudioCodec {
    PCM_16_LE,
    PCM_24_LE,
    AAC_LC,
    AAC_ELD,
    OPUS,
}

data class CarPlayAudioStreamSpec(
    val formatMask: Long,
    val codec: CarPlayAudioCodec,
    val sampleRate: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val label: String,
) {
    val channelOutMask: Int
        get() = if (channels <= 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO

    val channelInMask: Int
        get() = if (channels <= 1) AudioFormat.CHANNEL_IN_MONO else AudioFormat.CHANNEL_IN_STEREO

    val bytesPerFramePcm16: Int
        get() = channels.coerceIn(1, 2) * 2
}

/**
 * Apple CarPlay `audioFormat` bitmask definitions.
 */
object CarPlayAudioFormats {
    const val PCM_8K_16B_MONO = 0x00000004L
    const val PCM_8K_16B_STEREO = 0x00000008L
    const val PCM_16K_16B_MONO = 0x00000010L
    const val PCM_16K_16B_STEREO = 0x00000020L
    const val PCM_24K_16B_MONO = 0x00000040L
    const val PCM_24K_16B_STEREO = 0x00000080L
    const val PCM_32K_16B_MONO = 0x00000100L
    const val PCM_32K_16B_STEREO = 0x00000200L
    const val PCM_44K_16B_MONO = 0x00000400L
    const val PCM_44K_16B_STEREO = 0x00000800L
    const val PCM_44K_24B_MONO = 0x00001000L
    const val PCM_44K_24B_STEREO = 0x00002000L
    const val PCM_48K_16B_MONO = 0x00004000L
    const val PCM_48K_16B_STEREO = 0x00008000L
    const val PCM_48K_24B_MONO = 0x00010000L
    const val PCM_48K_24B_STEREO = 0x00020000L

    const val AAC_LC_44K_STEREO = 0x00400000L
    const val AAC_LC_48K_STEREO = 0x00800000L
    const val AAC_ELD_44K_STEREO = 0x01000000L
    const val AAC_ELD_48K_STEREO = 0x02000000L
    const val AAC_ELD_16K_MONO = 0x04000000L
    const val AAC_ELD_24K_MONO = 0x08000000L
    const val OPUS_16K_MONO = 0x10000000L
    const val OPUS_24K_MONO = 0x20000000L
    const val OPUS_48K_MONO = 0x40000000L
    const val AAC_ELD_44K_MONO = 0x80000000L
    const val AAC_ELD_48K_MONO = 0x00000001_00000000L
    const val AAC_ELD_32K_MONO = 0x00000800_00000000L

    /** 8k / 16k / 24k 16-bit mono PCM for telephony & Siri voice I/O. */
    const val MASK_VOICE_PCM_16 = PCM_8K_16B_MONO or PCM_16K_16B_MONO or PCM_24K_16B_MONO // 0x54

    /** 44.1k / 48k 16-bit mono & stereo PCM for low-latency AltAudio navigation & media playback. */
    const val MASK_MEDIA_AND_NAVI_PCM_16 =
        PCM_44K_16B_MONO or PCM_44K_16B_STEREO or PCM_48K_16B_MONO or PCM_48K_16B_STEREO // 0xCC00

    /** Compatibility output mask covering standard 16-bit PCM rates. */
    const val MASK_COMPAT_PCM_16 = MASK_VOICE_PCM_16 or PCM_32K_16B_MONO or MASK_MEDIA_AND_NAVI_PCM_16

    /**
     * 无线 CarPlay 导航播报 (AltAudio type=101) 与提示音 (MainAudio alert) 输出格式：
     * 声明 OPUS 48kHz Mono (0x40000000)，同时保留 44.1k/48k PCM 兼容降级。
     */
    const val MASK_WIRELESS_NAVI_ALT_OUT = OPUS_48K_MONO or MASK_MEDIA_AND_NAVI_PCM_16 // 0x4000CC00

    /** 无线 CarPlay 媒体音频 (media)：AAC-LC 48k/44.1k Stereo + PCM 48k/44.1k Stereo。 */
    const val MASK_WIRELESS_MEDIA_OUT =
        AAC_LC_48K_STEREO or AAC_LC_44K_STEREO or PCM_48K_16B_STEREO or PCM_44K_16B_STEREO // 0x00C08800

    /** 无线 CarPlay MainAudio default 双向 I/O：对齐原厂 OPUS 16k/24k + PCM 16k/24k (0x30000050)。 */
    const val MASK_WIRELESS_DEFAULT_IO =
        OPUS_16K_MONO or OPUS_24K_MONO or PCM_16K_16B_MONO or PCM_24K_16B_MONO // 0x30000050

    /** 无线 CarPlay MainAudio default 下行：覆盖 16k/24k/48k OPUS 与常用 PCM。 */
    const val MASK_WIRELESS_DEFAULT_OUT =
        MASK_WIRELESS_DEFAULT_IO or OPUS_48K_MONO or MASK_MEDIA_AND_NAVI_PCM_16 // 0x7000CC50

    /** 无线 CarPlay 通话 (telephony) 双向 I/O：对齐原厂 OPUS 16k/24k/48k + PCM 8k/16k/24k/32k (0x70000154)。 */
    const val MASK_WIRELESS_TELEPHONY_IO =
        OPUS_16K_MONO or OPUS_24K_MONO or OPUS_48K_MONO or MASK_VOICE_PCM_16 or PCM_32K_16B_MONO // 0x70000154

    /** 无线 CarPlay Siri 语音识别 (speechRecognition) 双向 I/O：对齐原厂 OPUS 24k + PCM 24k (0x20000040)。 */
    const val MASK_WIRELESS_SPEECH_IO = OPUS_24K_MONO or PCM_24K_16B_MONO // 0x20000040

    fun parse(formatMask: Long): CarPlayAudioStreamSpec {
        return when (formatMask) {
            PCM_8K_16B_MONO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_16_LE, 8000, 1, 16, "PCM/8k/16b/1ch")
            PCM_8K_16B_STEREO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_16_LE, 8000, 2, 16, "PCM/8k/16b/2ch")
            PCM_16K_16B_MONO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_16_LE, 16000, 1, 16, "PCM/16k/16b/1ch")
            PCM_16K_16B_STEREO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_16_LE, 16000, 2, 16, "PCM/16k/16b/2ch")
            PCM_24K_16B_MONO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_16_LE, 24000, 1, 16, "PCM/24k/16b/1ch")
            PCM_24K_16B_STEREO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_16_LE, 24000, 2, 16, "PCM/24k/16b/2ch")
            PCM_32K_16B_MONO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_16_LE, 32000, 1, 16, "PCM/32k/16b/1ch")
            PCM_32K_16B_STEREO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_16_LE, 32000, 2, 16, "PCM/32k/16b/2ch")
            PCM_44K_16B_MONO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_16_LE, 44100, 1, 16, "PCM/44.1k/16b/1ch")
            PCM_44K_16B_STEREO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_16_LE, 44100, 2, 16, "PCM/44.1k/16b/2ch")
            PCM_44K_24B_MONO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_24_LE, 44100, 1, 24, "PCM/44.1k/24b/1ch")
            PCM_44K_24B_STEREO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_24_LE, 44100, 2, 24, "PCM/44.1k/24b/2ch")
            PCM_48K_16B_MONO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_16_LE, 48000, 1, 16, "PCM/48k/16b/1ch")
            PCM_48K_16B_STEREO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_16_LE, 48000, 2, 16, "PCM/48k/16b/2ch")
            PCM_48K_24B_MONO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_24_LE, 48000, 1, 24, "PCM/48k/24b/1ch")
            PCM_48K_24B_STEREO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_24_LE, 48000, 2, 24, "PCM/48k/24b/2ch")
            AAC_LC_44K_STEREO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.AAC_LC, 44100, 2, 16, "AAC-LC/44.1k/2ch")
            AAC_LC_48K_STEREO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.AAC_LC, 48000, 2, 16, "AAC-LC/48k/2ch")
            AAC_ELD_44K_STEREO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.AAC_ELD, 44100, 2, 16, "AAC-ELD/44.1k/2ch")
            AAC_ELD_48K_STEREO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.AAC_ELD, 48000, 2, 16, "AAC-ELD/48k/2ch")
            AAC_ELD_16K_MONO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.AAC_ELD, 16000, 1, 16, "AAC-ELD/16k/1ch")
            AAC_ELD_24K_MONO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.AAC_ELD, 24000, 1, 16, "AAC-ELD/24k/1ch")
            AAC_ELD_32K_MONO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.AAC_ELD, 32000, 1, 16, "AAC-ELD/32k/1ch")
            AAC_ELD_44K_MONO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.AAC_ELD, 44100, 1, 16, "AAC-ELD/44.1k/1ch")
            AAC_ELD_48K_MONO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.AAC_ELD, 48000, 1, 16, "AAC-ELD/48k/1ch")
            OPUS_16K_MONO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.OPUS, 16000, 1, 16, "OPUS/16k/1ch")
            OPUS_24K_MONO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.OPUS, 24000, 1, 16, "OPUS/24k/1ch")
            OPUS_48K_MONO -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.OPUS, 48000, 1, 16, "OPUS/48k/1ch")
            else -> CarPlayAudioStreamSpec(formatMask, CarPlayAudioCodec.PCM_16_LE, 48000, 2, 16, "PCM-fallback/48k/2ch(0x${formatMask.toString(16)})")
        }
    }

    /**
     * 构造 RFC 7845 标准 19 字节 `OpusHead` (`csd-0`) 供 Android MediaCodec `audio/opus` 解码裸 Opus RTP 帧。
     */
    fun buildOpusHead(sampleRate: Int, channels: Int, preSkip: Int = 0): ByteArray {
        val ch = channels.coerceIn(1, 2)
        val out = ByteArray(19)
        "OpusHead".toByteArray(Charsets.US_ASCII).copyInto(out, 0)
        out[8] = 1 // version
        out[9] = ch.toByte()
        out[10] = (preSkip and 0xFF).toByte()
        out[11] = ((preSkip ushr 8) and 0xFF).toByte()
        out[12] = (sampleRate and 0xFF).toByte()
        out[13] = ((sampleRate ushr 8) and 0xFF).toByte()
        out[14] = ((sampleRate ushr 16) and 0xFF).toByte()
        out[15] = ((sampleRate ushr 24) and 0xFF).toByte()
        // outputGain = 0 (bytes 16..17), channelMappingFamily = 0 (byte 18)
        return out
    }

    /**
     * 构造 AAC-LC (2B) 或 CarPlay AAC-ELD 480-sample (4B) `AudioSpecificConfig` (`csd-0`)
     * （ISO/IEC 14496-3 AudioObjectType 39，例如 48k/1ch = `F8 E6 30 00`, 24k/1ch = `F8 EC 30 00`, 16k/1ch = `F8 F0 30 00`）。
     */
    fun buildAacAudioSpecificConfig(isEld: Boolean, sampleRate: Int, channels: Int): ByteArray {
        val freqIdx = when (sampleRate) {
            96000 -> 0; 88200 -> 1; 64000 -> 2; 48000 -> 3; 44100 -> 4; 32000 -> 5
            24000 -> 6; 22050 -> 7; 16000 -> 8; 12000 -> 9; 11025 -> 10; 8000 -> 11
            else -> 3
        }
        val ch = channels.coerceIn(1, 2)
        return if (!isEld) {
            val objectType = 2 // AAC-LC
            val b0 = ((objectType shl 3) or (freqIdx ushr 1)).toByte()
            val b1 = (((freqIdx and 0x01) shl 7) or (ch shl 3)).toByte()
            byteArrayOf(b0, b1)
        } else {
            // 5b escape(31) + 6b ext(7 -> AOT 39) + 4b freqIdx + 4b ch + 1b frameLengthFlag(1=480) + 4b flags(0) + 8b zero pad
            val bits24 = (31 shl 19) or (7 shl 13) or (freqIdx shl 9) or (ch shl 5) or (1 shl 4)
            byteArrayOf(
                ((bits24 ushr 16) and 0xFF).toByte(),
                ((bits24 ushr 8) and 0xFF).toByte(),
                (bits24 and 0xFF).toByte(),
                0x00,
            )
        }
    }

    /**
     * 当 `SETUP` 未显式提供 `audioFormat` 位掩码（旧版 iOS 仅传 `ct` / `sr` / `ch`）时，
     * 按 Apple CarPlay CompressionType (`1=PCM`, `4=AAC-LC`, `8=AAC-ELD`, `32=OPUS`) 精确推导格式位掩码。
     */
    fun resolveFormatMask(
        explicitFormatMask: Long?,
        compressionType: Int?,
        sampleRate: Int? = null,
        channels: Int? = null,
    ): Long {
        if (explicitFormatMask != null && explicitFormatMask != 0L) return explicitFormatMask
        val sr = sampleRate ?: 48_000
        val ch = channels ?: 2
        return when (compressionType) {
            32 -> when {
                sr <= 16_000 -> OPUS_16K_MONO
                sr <= 24_000 -> OPUS_24K_MONO
                else -> OPUS_48K_MONO
            }
            8 -> when {
                sr <= 16_000 -> AAC_ELD_16K_MONO
                sr <= 24_000 -> AAC_ELD_24K_MONO
                sr <= 32_000 -> AAC_ELD_32K_MONO
                sr <= 44_100 -> if (ch <= 1) AAC_ELD_44K_MONO else AAC_ELD_44K_STEREO
                else -> if (ch <= 1) AAC_ELD_48K_MONO else AAC_ELD_48K_STEREO
            }
            4 -> if (sr <= 44_100) AAC_LC_44K_STEREO else AAC_LC_48K_STEREO
            1 -> when {
                sr <= 8_000 -> if (ch <= 1) PCM_8K_16B_MONO else PCM_8K_16B_STEREO
                sr <= 16_000 -> if (ch <= 1) PCM_16K_16B_MONO else PCM_16K_16B_STEREO
                sr <= 24_000 -> if (ch <= 1) PCM_24K_16B_MONO else PCM_24K_16B_STEREO
                sr <= 32_000 -> if (ch <= 1) PCM_32K_16B_MONO else PCM_32K_16B_STEREO
                sr <= 44_100 -> if (ch <= 1) PCM_44K_16B_MONO else PCM_44K_16B_STEREO
                else -> if (ch <= 1) PCM_48K_16B_MONO else PCM_48K_16B_STEREO
            }
            else -> PCM_48K_16B_STEREO
        }
    }

    /**
     * 将单声道 16-bit LE PCM 零分配复制展开为对称双声道 (L = R)，
     * 精确匹配领克 08 `mixport_bus1_system_sound_out` (`48000 Hz / AUDIO_CHANNEL_OUT_STEREO`) 硬件格式。
     */
    fun expandMonoPcm16ToStereo(
        monoBytes: ByteArray,
        lengthBytes: Int = monoBytes.size,
        scratch: ByteArray = ByteArray(0),
    ): Pair<ByteArray, Int> {
        val alignedLen = lengthBytes and 0x7FFFFFFE
        val outLen = alignedLen * 2
        val dst = if (scratch.size >= outLen) scratch else ByteArray(outLen)
        var s = 0
        var d = 0
        while (s < alignedLen) {
            val lo = monoBytes[s]
            val hi = monoBytes[s + 1]
            dst[d] = lo
            dst[d + 1] = hi
            dst[d + 2] = lo
            dst[d + 3] = hi
            s += 2
            d += 4
        }
        return dst to outLen
    }

    /**
     * 判定 CarPlay 音频流线上未压缩 PCM16 是否采用 RFC 3551 L16 网络大端字节序：
     * CarPlay 协议对 `type=100/101/102` 线性 16-bit PCM 均以 Big-Endian 传输，
     * 上行发送前需由小端转为大端，下行收到后需由大端转为 Android 原生小端。
     */
    fun shouldSwapWirePcm16Endian(codec: CarPlayAudioCodec): Boolean =
        codec == CarPlayAudioCodec.PCM_16_LE

    /**
     * 16-bit PCM 字节序交换（Big-Endian <-> Little-Endian）。
     */
    fun swapPcm16Endian(
        srcBytes: ByteArray,
        lengthBytes: Int = srcBytes.size,
        scratch: ByteArray = ByteArray(0),
    ): Pair<ByteArray, Int> {
        val alignedLen = lengthBytes and 0x7FFFFFFE
        val dst = if (scratch.size >= alignedLen) scratch else ByteArray(alignedLen)
        var i = 0
        while (i < alignedLen) {
            val b0 = srcBytes[i]
            val b1 = srcBytes[i + 1]
            dst[i] = b1
            dst[i + 1] = b0
            i += 2
        }
        return dst to alignedLen
    }

    /**
     * 单声道 16-bit Little-Endian PCM 线性重采样：
     * 当车机硬件麦克风不支持协商采样率（例如领克 08 不支持 32kHz 采集）时，
     * 以 48kHz 采集并平滑重采样至目标帧样本数 [dstSampleCount]（精确对齐 20ms 整帧）。
     */
    fun resampleMonoPcm16(
        srcBytes: ByteArray,
        srcLengthBytes: Int = srcBytes.size,
        srcRate: Int,
        dstRate: Int,
        dstSampleCount: Int = 0,
        scratch: ByteArray = ByteArray(0),
    ): Pair<ByteArray, Int> {
        val srcSamples = (srcLengthBytes and 0x7FFFFFFE) / 2
        if (srcSamples <= 0 || srcRate <= 0 || dstRate <= 0) return scratch to 0
        val outSamples = if (dstSampleCount > 0) {
            dstSampleCount
        } else {
            ((srcSamples.toLong() * dstRate.toLong() + srcRate / 2L) / srcRate.toLong()).toInt().coerceAtLeast(1)
        }
        val outLen = outSamples * 2
        val dst = if (scratch.size >= outLen) scratch else ByteArray(outLen)
        if (srcRate == dstRate && srcSamples == outSamples) {
            System.arraycopy(srcBytes, 0, dst, 0, outLen)
            return dst to outLen
        }
        val step = srcSamples.toDouble() / outSamples.toDouble()
        val lastIdx = srcSamples - 1
        var d = 0
        for (i in 0 until outSamples) {
            val pos = i * step
            val idx0 = pos.toInt().coerceIn(0, lastIdx)
            val idx1 = (idx0 + 1).coerceAtMost(lastIdx)
            val frac = pos - idx0
            val o0 = idx0 * 2
            val o1 = idx1 * 2
            val s0 = (srcBytes[o0].toInt() and 0xFF) or (srcBytes[o0 + 1].toInt() shl 8)
            val s1 = (srcBytes[o1].toInt() and 0xFF) or (srcBytes[o1 + 1].toInt() shl 8)
            val interp = (s0 + (s1 - s0) * frac).roundToInt().coerceIn(-32768, 32767)
            dst[d++] = (interp and 0xFF).toByte()
            dst[d++] = ((interp ushr 8) and 0xFF).toByte()
        }
        return dst to outLen
    }

    /**
     * 计算 16-bit Little-Endian PCM 帧的 RMS 电平（dBFS，纯静音返回 -96.0）。
     */
    fun computePcm16RmsDbfs(pcm16Le: ByteArray, lengthBytes: Int = pcm16Le.size): Double {
        val alignedLen = lengthBytes and 0x7FFFFFFE
        val sampleCount = alignedLen / 2
        if (sampleCount <= 0) return -96.0
        var sumSq = 0.0
        var i = 0
        while (i < alignedLen) {
            val sample = (pcm16Le[i].toInt() and 0xFF) or (pcm16Le[i + 1].toInt() shl 8)
            val norm = sample / 32768.0
            sumSq += norm * norm
            i += 2
        }
        val rms = sqrt(sumSq / sampleCount)
        return if (rms <= 1e-5) -96.0 else (20.0 * log10(rms)).coerceIn(-96.0, 0.0)
    }

    /** Down-converts packed 24-bit signed little-endian PCM to 16-bit signed little-endian PCM. */
    fun convertPcm24LeToPcm16Le(pcm24: ByteArray): ByteArray {
        val sampleCount = pcm24.size / 3
        val out = ByteArray(sampleCount * 2)
        var s = 0
        var d = 0
        while (s + 2 < pcm24.size) {
            // Drop least-significant byte pcm24[s], keep upper 16 bits [s+1, s+2]
            out[d++] = pcm24[s + 1]
            out[d++] = pcm24[s + 2]
            s += 3
        }
        return out
    }
}
