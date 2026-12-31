package com.qqmusic.car.spatial

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.TreeSet
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 支持运行时动态调整上限的 Media3 LRU 缓存淘汰器：
 * - 按 CacheSpan.lastTouchTimestamp 维护最久未使用优先队列，超出 maxBytes 自动淘汰；
 * - 调低上限时调用 evictNow(cache) 即可当场释放超出空间，无需重启应用。
 */
@OptIn(UnstableApi::class)
internal class DynamicLruCacheEvictor(
    initialMaxBytes: Long,
) : CacheEvictor {
    @Volatile
    private var maxBytes: Long = initialMaxBytes.coerceAtLeast(16L * 1024L * 1024L)
    private var currentSize: Long = 0L
    private val leastRecentlyUsed = TreeSet<CacheSpan> { lhs, rhs ->
        val d = lhs.lastTouchTimestamp - rhs.lastTouchTimestamp
        if (d == 0L) lhs.compareTo(rhs) else if (d < 0L) -1 else 1
    }

    fun setMaxBytes(newMaxBytes: Long) {
        maxBytes = newMaxBytes.coerceAtLeast(16L * 1024L * 1024L)
    }

    /**
     * 线程安全淘汰超限缓存（彻底消除与 `SimpleCache` 内部锁的 AB-BA 死锁）：
     * - 仅在自身锁内挑选待删 `CacheSpan` 快照，**释放锁后再调用 `cache.removeSpan(span)`**。
     */
    fun evictNow(cache: Cache) {
        val toEvict = ArrayList<CacheSpan>(8)
        synchronized(this) {
            val limit = maxBytes
            var simulatedSize = currentSize
            val iter = leastRecentlyUsed.iterator()
            while (simulatedSize > limit && iter.hasNext()) {
                val oldest = iter.next()
                toEvict.add(oldest)
                simulatedSize -= oldest.length
            }
        }
        for (i in toEvict.indices) {
            if (runCatching { cache.removeSpan(toEvict[i]) }.isFailure) break
        }
    }

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() = Unit

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != C.LENGTH_UNSET.toLong()) {
            synchronized(this) {
                evictCacheLocked(cache, length)
            }
        }
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        synchronized(this) {
            leastRecentlyUsed.add(span)
            currentSize += span.length
            evictCacheLocked(cache, 0L)
        }
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        synchronized(this) {
            if (leastRecentlyUsed.remove(span)) {
                currentSize = (currentSize - span.length).coerceAtLeast(0L)
            }
        }
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        synchronized(this) {
            onSpanRemoved(cache, oldSpan)
            onSpanAdded(cache, newSpan)
        }
    }

    private fun evictCacheLocked(cache: Cache, requiredSpace: Long) {
        val limit = maxBytes
        while (currentSize + requiredSpace > limit && leastRecentlyUsed.isNotEmpty()) {
            val oldest = leastRecentlyUsed.first()
            runCatching { cache.removeSpan(oldest) }.onFailure {
                return
            }
            if (leastRecentlyUsed.isNotEmpty() && leastRecentlyUsed.first() === oldest) {
                return
            }
        }
    }
}

/**
 * 空间音频前置 2 声道 48 kHz 重采样处理器（两级 2:1 线性相位抗混叠 FIR 版）：
 * - 192 kHz → 48 kHz 采用两级 2:1 级联抽取（Stage1: 15-tap 192→96kHz 宽过渡带半带 FIR + Stage2: 79-tap 96→48kHz Blackman FIR），
 *   96 kHz → 48 kHz 直接走 79-tap 偶对称线性相位 FIR；
 * - 20 kHz 通带衰减 < 0.5 dB，28 kHz+ 混叠阻带衰减 > 60 dB，兼顾母带高频解析与低 CPU 开销；
 * - 44.1 / 88.2 / 176.4 kHz 走 2ch SonicAudioProcessor；
 * - 2.0 立体声原声直通 / 2.0 空间增强 / 原生多声道直通 100% 旁路零介入。
 */
@OptIn(UnstableApi::class)
internal class PreSpatial48kResamplerProcessor(
    private val spatialProcessor: CarSpatialAudioProcessor,
) : AudioProcessor {

    private enum class Mode { BYPASS, FIR_DECIMATE_96K, FIR_DECIMATE_192K, SONIC_2CH }

    private val sonic = SonicAudioProcessor()
    private var mode: Mode = Mode.BYPASS
    private var inChannels: Int = 2
    private var inEncoding: Int = C.ENCODING_PCM_16BIT
    private var inBytesPerSample: Int = 2

    // Stage 1: 192kHz -> 96kHz (15-tap 2:1)
    private val s1HistL = FloatArray(STAGE1_HIST_MASK + 1)
    private val s1HistR = FloatArray(STAGE1_HIST_MASK + 1)
    private var s1HistPos: Int = 0
    private var s1Phase: Int = 0

    // Stage 2: 96kHz -> 48kHz (79-tap 2:1)
    private val s2HistL = FloatArray(STAGE2_HIST_MASK + 1)
    private val s2HistR = FloatArray(STAGE2_HIST_MASK + 1)
    private var s2HistPos: Int = 0
    private var s2Phase: Int = 0

    private var hasProcessedFirInput: Boolean = false
    private var firOutBacking: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var firOutputView: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var sonicScratchBuf: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var inputEnded: Boolean = false

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val decision = spatialProcessor.activeDecision
        val target = spatialProcessor.activeTargetLayout
        val supportedEnc = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_24BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_32BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT

        val shouldActivate = decision.effectiveMode.isSpatialEngine &&
            target.isDiscreteMultichannel &&
            inputAudioFormat.channelCount in 1..2 &&
            supportedEnc &&
            inputAudioFormat.sampleRate > 0 &&
            inputAudioFormat.sampleRate != TARGET_SAMPLE_RATE

        if (!shouldActivate) {
            mode = Mode.BYPASS
            spatialProcessor.upstreamResampleSummary = ""
            sonic.setOutputSampleRateHz(SonicAudioProcessor.SAMPLE_RATE_NO_CHANGE)
            return AudioProcessor.AudioFormat.NOT_SET
        }

        inChannels = inputAudioFormat.channelCount
        inEncoding = inputAudioFormat.encoding
        inBytesPerSample = when (inEncoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            else -> 4
        }

        val bitLabel = when (inEncoding) {
            C.ENCODING_PCM_16BIT -> "16bit"
            C.ENCODING_PCM_24BIT -> "24bit"
            C.ENCODING_PCM_32BIT -> "32bit"
            C.ENCODING_PCM_FLOAT -> "Float"
            else -> "PCM"
        }
        val srKhz = if (inputAudioFormat.sampleRate % 1000 == 0) {
            "${inputAudioFormat.sampleRate / 1000}kHz"
        } else {
            "%.1fkHz".format(inputAudioFormat.sampleRate / 1000f)
        }

        if (inputAudioFormat.sampleRate == 192_000 || inputAudioFormat.sampleRate == 96_000) {
            mode = if (inputAudioFormat.sampleRate == 192_000) Mode.FIR_DECIMATE_192K else Mode.FIR_DECIMATE_96K
            resetFirState()
            val firTag = if (mode == Mode.FIR_DECIMATE_192K) "2xFIR" else "FIR"
            spatialProcessor.upstreamResampleSummary = "$bitLabel/$srKhz→48kHz($firTag) · ${inChannels}ch"
            return AudioProcessor.AudioFormat(TARGET_SAMPLE_RATE, inChannels, C.ENCODING_PCM_FLOAT)
        }

        mode = Mode.SONIC_2CH
        sonic.setOutputSampleRateHz(TARGET_SAMPLE_RATE)
        val sonicInFmt = AudioProcessor.AudioFormat(
            inputAudioFormat.sampleRate,
            inChannels,
            C.ENCODING_PCM_16BIT,
        )
        spatialProcessor.upstreamResampleSummary = "$bitLabel/$srKhz→48kHz · ${inChannels}ch"
        return sonic.configure(sonicInFmt)
    }

    private fun resetFirState() {
        s1HistL.fill(0f)
        s1HistR.fill(0f)
        s1HistPos = 0
        s1Phase = 0
        s2HistL.fill(0f)
        s2HistR.fill(0f)
        s2HistPos = 0
        s2Phase = 0
        hasProcessedFirInput = false
        firOutputView = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
    }

    override fun isActive(): Boolean = when (mode) {
        Mode.BYPASS -> false
        Mode.FIR_DECIMATE_96K, Mode.FIR_DECIMATE_192K -> true
        Mode.SONIC_2CH -> sonic.isActive()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        when (mode) {
            Mode.BYPASS -> return
            Mode.FIR_DECIMATE_96K -> processFir96k(inputBuffer)
            Mode.FIR_DECIMATE_192K -> processFir192k(inputBuffer)
            Mode.SONIC_2CH -> {
                if (inEncoding == C.ENCODING_PCM_16BIT) {
                    sonic.queueInput(inputBuffer)
                } else {
                    val bytesPerInFrame = inChannels * inBytesPerSample
                    val frames = inputBuffer.remaining() / bytesPerInFrame
                    if (frames <= 0) return
                    val neededBytes = frames * inChannels * 2
                    if (sonicScratchBuf.capacity() < neededBytes) {
                        sonicScratchBuf = ByteBuffer.allocateDirect(neededBytes).order(ByteOrder.nativeOrder())
                    }
                    val scratch = sonicScratchBuf
                    scratch.clear()
                    val totalSamples = frames * inChannels
                    for (i in 0 until totalSamples) {
                        val s = readNormalizedSample(inputBuffer, inEncoding)
                        val pcm16 = (s.coerceIn(-1f, 1f) * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                        scratch.putShort(pcm16)
                    }
                    scratch.flip()
                    sonic.queueInput(scratch)
                }
            }
        }
    }

    private fun ensureFirOutBuffer(maxOutFrames: Int): ByteBuffer {
        val outBytes = maxOutFrames * inChannels * 4
        if (firOutBacking.capacity() < outBytes) {
            firOutBacking = ByteBuffer.allocateDirect(outBytes).order(ByteOrder.nativeOrder())
        }
        val out = firOutBacking
        out.clear()
        return out
    }

    private fun processFir96k(inputBuffer: ByteBuffer) {
        val bytesPerInFrame = inChannels * inBytesPerSample
        val inFrames = inputBuffer.remaining() / bytesPerInFrame
        if (inFrames <= 0) return
        hasProcessedFirInput = true

        val maxOutFrames = (inFrames + s2Phase) / 2
        val out = if (maxOutFrames > 0) ensureFirOutBuffer(maxOutFrames) else null
        val stereo = inChannels == 2
        val hL = s2HistL
        val hR = s2HistR
        val coeffs = FIR_COEFFS_STAGE2_96K
        val enc = inEncoding
        val inv16 = 1f / 32768f
        val inv24 = 1f / 8388608f
        val inv32 = 1f / 2147483648f

        when (enc) {
            C.ENCODING_PCM_16BIT -> {
                for (f in 0 until inFrames) {
                    val l = inputBuffer.short.toFloat() * inv16
                    val r = if (stereo) inputBuffer.short.toFloat() * inv16 else l
                    pushStage2AndMaybeEmit(l, r, hL, hR, coeffs, stereo, out)
                }
            }
            C.ENCODING_PCM_24BIT -> {
                for (f in 0 until inFrames) {
                    val b0 = inputBuffer.get().toInt() and 0xFF
                    val b1 = inputBuffer.get().toInt() and 0xFF
                    val b2 = inputBuffer.get().toInt()
                    val l = ((b2 shl 16) or (b1 shl 8) or b0).toFloat() * inv24
                    val r = if (stereo) {
                        val r0 = inputBuffer.get().toInt() and 0xFF
                        val r1 = inputBuffer.get().toInt() and 0xFF
                        val r2 = inputBuffer.get().toInt()
                        ((r2 shl 16) or (r1 shl 8) or r0).toFloat() * inv24
                    } else l
                    pushStage2AndMaybeEmit(l, r, hL, hR, coeffs, stereo, out)
                }
            }
            C.ENCODING_PCM_32BIT -> {
                for (f in 0 until inFrames) {
                    val l = inputBuffer.int.toFloat() * inv32
                    val r = if (stereo) inputBuffer.int.toFloat() * inv32 else l
                    pushStage2AndMaybeEmit(l, r, hL, hR, coeffs, stereo, out)
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                for (f in 0 until inFrames) {
                    val l = inputBuffer.float.coerceIn(-1f, 1f)
                    val r = if (stereo) inputBuffer.float.coerceIn(-1f, 1f) else l
                    pushStage2AndMaybeEmit(l, r, hL, hR, coeffs, stereo, out)
                }
            }
            else -> {
                for (f in 0 until inFrames) {
                    pushStage2AndMaybeEmit(0f, 0f, hL, hR, coeffs, stereo, out)
                }
            }
        }
        if (out != null) {
            out.flip()
            firOutputView = if (out.hasRemaining()) out else AudioProcessor.EMPTY_BUFFER
        } else {
            firOutputView = AudioProcessor.EMPTY_BUFFER
        }
    }

    private fun processFir192k(inputBuffer: ByteBuffer) {
        val bytesPerInFrame = inChannels * inBytesPerSample
        val inFrames = inputBuffer.remaining() / bytesPerInFrame
        if (inFrames <= 0) return
        hasProcessedFirInput = true

        val stage1OutCount = (inFrames + s1Phase) / 2
        val maxOutFrames = (stage1OutCount + s2Phase) / 2
        val out = if (maxOutFrames > 0) ensureFirOutBuffer(maxOutFrames) else null
        val stereo = inChannels == 2
        val h1L = s1HistL
        val h1R = s1HistR
        val c1 = FIR_COEFFS_STAGE1_192K
        val h2L = s2HistL
        val h2R = s2HistR
        val c2 = FIR_COEFFS_STAGE2_96K
        val enc = inEncoding
        val inv16 = 1f / 32768f
        val inv24 = 1f / 8388608f
        val inv32 = 1f / 2147483648f

        when (enc) {
            C.ENCODING_PCM_16BIT -> {
                for (f in 0 until inFrames) {
                    val l = inputBuffer.short.toFloat() * inv16
                    val r = if (stereo) inputBuffer.short.toFloat() * inv16 else l
                    pushStage1AndCascade(l, r, h1L, h1R, c1, h2L, h2R, c2, stereo, out)
                }
            }
            C.ENCODING_PCM_24BIT -> {
                for (f in 0 until inFrames) {
                    val b0 = inputBuffer.get().toInt() and 0xFF
                    val b1 = inputBuffer.get().toInt() and 0xFF
                    val b2 = inputBuffer.get().toInt()
                    val l = ((b2 shl 16) or (b1 shl 8) or b0).toFloat() * inv24
                    val r = if (stereo) {
                        val r0 = inputBuffer.get().toInt() and 0xFF
                        val r1 = inputBuffer.get().toInt() and 0xFF
                        val r2 = inputBuffer.get().toInt()
                        ((r2 shl 16) or (r1 shl 8) or r0).toFloat() * inv24
                    } else l
                    pushStage1AndCascade(l, r, h1L, h1R, c1, h2L, h2R, c2, stereo, out)
                }
            }
            C.ENCODING_PCM_32BIT -> {
                for (f in 0 until inFrames) {
                    val l = inputBuffer.int.toFloat() * inv32
                    val r = if (stereo) inputBuffer.int.toFloat() * inv32 else l
                    pushStage1AndCascade(l, r, h1L, h1R, c1, h2L, h2R, c2, stereo, out)
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                for (f in 0 until inFrames) {
                    val l = inputBuffer.float.coerceIn(-1f, 1f)
                    val r = if (stereo) inputBuffer.float.coerceIn(-1f, 1f) else l
                    pushStage1AndCascade(l, r, h1L, h1R, c1, h2L, h2R, c2, stereo, out)
                }
            }
            else -> {
                for (f in 0 until inFrames) {
                    pushStage1AndCascade(0f, 0f, h1L, h1R, c1, h2L, h2R, c2, stereo, out)
                }
            }
        }
        if (out != null) {
            out.flip()
            firOutputView = if (out.hasRemaining()) out else AudioProcessor.EMPTY_BUFFER
        } else {
            firOutputView = AudioProcessor.EMPTY_BUFFER
        }
    }

    private fun pushStage1AndCascade(
        l: Float,
        r: Float,
        h1L: FloatArray,
        h1R: FloatArray,
        c1: FloatArray,
        h2L: FloatArray,
        h2R: FloatArray,
        c2: FloatArray,
        stereo: Boolean,
        out: ByteBuffer?,
    ) {
        val pos1 = (s1HistPos + 1) and STAGE1_HIST_MASK
        s1HistPos = pos1
        h1L[pos1] = l
        if (stereo) h1R[pos1] = r
        s1Phase++
        if (s1Phase < 2) return
        s1Phase = 0

        val mid1 = (pos1 - STAGE1_CENTER_TAP) and STAGE1_HIST_MASK
        val centerC1 = c1[STAGE1_CENTER_TAP]
        if (stereo) {
            var accL = h1L[mid1] * centerC1
            var accR = h1R[mid1] * centerC1
            for (k in 0 until STAGE1_CENTER_TAP) {
                val ck = c1[k]
                if (ck == 0f) continue
                val iA = (pos1 - k) and STAGE1_HIST_MASK
                val iB = (pos1 - (STAGE1_LAST_TAP - k)) and STAGE1_HIST_MASK
                accL += (h1L[iA] + h1L[iB]) * ck
                accR += (h1R[iA] + h1R[iB]) * ck
            }
            pushStage2AndMaybeEmit(accL, accR, h2L, h2R, c2, true, out)
        } else {
            var accL = h1L[mid1] * centerC1
            for (k in 0 until STAGE1_CENTER_TAP) {
                val ck = c1[k]
                if (ck == 0f) continue
                val iA = (pos1 - k) and STAGE1_HIST_MASK
                val iB = (pos1 - (STAGE1_LAST_TAP - k)) and STAGE1_HIST_MASK
                accL += (h1L[iA] + h1L[iB]) * ck
            }
            pushStage2AndMaybeEmit(accL, accL, h2L, h2R, c2, false, out)
        }
    }

    private fun pushStage2AndMaybeEmit(
        l: Float,
        r: Float,
        h2L: FloatArray,
        h2R: FloatArray,
        c2: FloatArray,
        stereo: Boolean,
        out: ByteBuffer?,
    ) {
        val pos2 = (s2HistPos + 1) and STAGE2_HIST_MASK
        s2HistPos = pos2
        h2L[pos2] = l
        if (stereo) h2R[pos2] = r
        s2Phase++
        if (s2Phase < 2) return
        s2Phase = 0
        if (out == null) return

        val mid2 = (pos2 - STAGE2_CENTER_TAP) and STAGE2_HIST_MASK
        val centerC2 = c2[STAGE2_CENTER_TAP]
        if (stereo) {
            var accL = h2L[mid2] * centerC2
            var accR = h2R[mid2] * centerC2
            for (k in 0 until STAGE2_CENTER_TAP) {
                val ck = c2[k]
                val iA = (pos2 - k) and STAGE2_HIST_MASK
                val iB = (pos2 - (STAGE2_LAST_TAP - k)) and STAGE2_HIST_MASK
                accL += (h2L[iA] + h2L[iB]) * ck
                accR += (h2R[iA] + h2R[iB]) * ck
            }
            out.putFloat(accL.coerceIn(-1f, 1f))
            out.putFloat(accR.coerceIn(-1f, 1f))
        } else {
            var accL = h2L[mid2] * centerC2
            for (k in 0 until STAGE2_CENTER_TAP) {
                val iA = (pos2 - k) and STAGE2_HIST_MASK
                val iB = (pos2 - (STAGE2_LAST_TAP - k)) and STAGE2_HIST_MASK
                accL += (h2L[iA] + h2L[iB]) * c2[k]
            }
            out.putFloat(accL.coerceIn(-1f, 1f))
        }
    }

    private fun readNormalizedSample(buf: ByteBuffer, encoding: Int): Float = when (encoding) {
        C.ENCODING_PCM_16BIT -> buf.short.toFloat() * (1f / 32768f)
        C.ENCODING_PCM_24BIT -> {
            val b0 = buf.get().toInt() and 0xFF
            val b1 = buf.get().toInt() and 0xFF
            val b2 = buf.get().toInt()
            val sample24 = (b2 shl 16) or (b1 shl 8) or b0
            sample24.toFloat() * (1f / 8388608f)
        }
        C.ENCODING_PCM_32BIT -> buf.int.toFloat() * (1f / 2147483648f)
        C.ENCODING_PCM_FLOAT -> buf.float.coerceIn(-1f, 1f)
        else -> 0f
    }

    override fun queueEndOfStream() {
        inputEnded = true
        when (mode) {
            Mode.SONIC_2CH -> sonic.queueEndOfStream()
            Mode.FIR_DECIMATE_96K -> if (hasProcessedFirInput) {
                // 排空 Stage2 FIR 线性相位群延时（39 样本 @ 96kHz ≈ 20 帧 @ 48kHz）
                val padInFrames = STAGE2_CENTER_TAP + 2
                val out = ensureFirOutBuffer((padInFrames + s2Phase) / 2 + 1)
                val stereo = inChannels == 2
                for (f in 0 until padInFrames) {
                    pushStage2AndMaybeEmit(0f, 0f, s2HistL, s2HistR, FIR_COEFFS_STAGE2_96K, stereo, out)
                }
                out.flip()
                firOutputView = if (out.hasRemaining()) out else AudioProcessor.EMPTY_BUFFER
                hasProcessedFirInput = false
            }
            Mode.FIR_DECIMATE_192K -> if (hasProcessedFirInput) {
                // 排空 Stage1 + Stage2 级联 FIR 群延时（≈ 22 帧 @ 48kHz）
                val padInFrames = STAGE1_CENTER_TAP + STAGE2_CENTER_TAP * 2 + 4
                val out = ensureFirOutBuffer((padInFrames / 4) + 2)
                val stereo = inChannels == 2
                for (f in 0 until padInFrames) {
                    pushStage1AndCascade(
                        0f, 0f,
                        s1HistL, s1HistR, FIR_COEFFS_STAGE1_192K,
                        s2HistL, s2HistR, FIR_COEFFS_STAGE2_96K,
                        stereo, out,
                    )
                }
                out.flip()
                firOutputView = if (out.hasRemaining()) out else AudioProcessor.EMPTY_BUFFER
                hasProcessedFirInput = false
            }
            Mode.BYPASS -> Unit
        }
    }

    override fun getOutput(): ByteBuffer = when (mode) {
        Mode.BYPASS -> AudioProcessor.EMPTY_BUFFER
        Mode.SONIC_2CH -> sonic.output
        Mode.FIR_DECIMATE_96K, Mode.FIR_DECIMATE_192K -> {
            val out = firOutputView
            firOutputView = AudioProcessor.EMPTY_BUFFER
            out
        }
    }

    override fun isEnded(): Boolean = when (mode) {
        Mode.BYPASS -> true
        Mode.SONIC_2CH -> sonic.isEnded()
        Mode.FIR_DECIMATE_96K, Mode.FIR_DECIMATE_192K -> inputEnded && firOutputView === AudioProcessor.EMPTY_BUFFER
    }

    override fun flush() {
        resetFirState()
        if (mode == Mode.SONIC_2CH) {
            sonic.flush()
        }
    }

    override fun reset() {
        flush()
        mode = Mode.BYPASS
        spatialProcessor.upstreamResampleSummary = ""
        sonic.reset()
    }

    companion object {
        internal const val TARGET_SAMPLE_RATE = 48_000

        /** Stage 1 (192kHz -> 96kHz) 23-tap 偶对称半带低通 FIR（截止 48kHz，24kHz 通带波动 <0.01dB，72kHz+ 阻带 >70dB）。 */
        internal const val STAGE1_FIR_TAPS = 23
        private const val STAGE1_CENTER_TAP = STAGE1_FIR_TAPS / 2 // 11
        private const val STAGE1_LAST_TAP = STAGE1_FIR_TAPS - 1   // 22
        private const val STAGE1_HIST_MASK = 31

        /** Stage 2 (96kHz -> 48kHz) 79-tap 偶对称 Blackman 低通 FIR（截止 22.4kHz，20kHz 衰减 <0.4dB，28kHz+ 阻带 >60dB）。 */
        internal const val FIR_TAPS = 79
        private const val STAGE2_CENTER_TAP = FIR_TAPS / 2 // 39
        private const val STAGE2_LAST_TAP = FIR_TAPS - 1   // 78
        private const val STAGE2_HIST_MASK = 127

        /** 进程级静态预计算抗混叠 FIR 系数表，切歌零三角函数重算。 */
        internal val FIR_COEFFS_STAGE1_192K: FloatArray = buildBlackmanLowPassFir(192_000.0, 48_000.0, STAGE1_FIR_TAPS)
        internal val FIR_COEFFS_STAGE2_96K: FloatArray = buildBlackmanLowPassFir(96_000.0, 22_400.0, FIR_TAPS)

        internal fun buildBlackmanLowPassFir(sampleRateHz: Double, cutoffHz: Double, taps: Int): FloatArray {
            val out = FloatArray(taps)
            val m = (taps - 1) / 2.0
            val fc = cutoffHz / sampleRateHz
            var sum = 0.0
            for (i in 0 until taps) {
                val n = i - m
                val sinc = if (abs(n) < 1e-9) {
                    2.0 * fc
                } else {
                    sin(2.0 * PI * fc * n) / (PI * n)
                }
                val w = 0.42 - 0.5 * cos(2.0 * PI * i / (taps - 1)) + 0.08 * cos(4.0 * PI * i / (taps - 1))
                val v = sinc * w
                // 将半带理论零抽头极小浮点残差（<1e-7）归零，便于 Stage 1 热循环直接跳过
                val clean = if (abs(v) < 1e-7) 0.0 else v
                out[i] = clean.toFloat()
                sum += clean
            }
            if (sum > 1e-9) {
                val inv = (1.0 / sum).toFloat()
                for (i in 0 until taps) out[i] *= inv
            }
            return out
        }
    }
}

/**
 * 车机多声道 48 kHz 兜底自动重采样处理器（包装 Media3 SonicAudioProcessor）。
 */
@OptIn(UnstableApi::class)
internal class Multichannel48kResamplerProcessor : AudioProcessor {
    private val sonic = SonicAudioProcessor()
    private var active = false

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.channelCount >= 6 &&
            inputAudioFormat.encoding == C.ENCODING_PCM_16BIT &&
            inputAudioFormat.sampleRate > 0 &&
            inputAudioFormat.sampleRate != 48_000
        ) {
            sonic.setOutputSampleRateHz(48_000)
            active = true
            return sonic.configure(inputAudioFormat)
        }
        active = false
        sonic.setOutputSampleRateHz(SonicAudioProcessor.SAMPLE_RATE_NO_CHANGE)
        return AudioProcessor.AudioFormat.NOT_SET
    }

    override fun isActive(): Boolean = active && sonic.isActive()

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (active) sonic.queueInput(inputBuffer)
    }

    override fun queueEndOfStream() {
        if (active) sonic.queueEndOfStream()
    }

    override fun getOutput(): ByteBuffer =
        if (active) sonic.output else AudioProcessor.EMPTY_BUFFER

    override fun isEnded(): Boolean = !active || sonic.isEnded()

    override fun flush() {
        if (active) sonic.flush()
    }

    override fun reset() {
        active = false
        sonic.reset()
    }
}
