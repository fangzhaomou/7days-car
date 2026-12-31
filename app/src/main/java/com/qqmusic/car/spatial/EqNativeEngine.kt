package com.qqmusic.car.spatial

import java.nio.ByteBuffer
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * 原生 C11 Vicanek Matched Biquad + 双银行交叉淡化 EQ 与 ISO 226 参考等响度引擎封装（复用 `libqqcar_saf.so`）：
 * - 64-bit double TDF-II 级联，双滤波状态银行独立延迟线交叉淡化，0 瞬态爆音；
 * - 音频热路径零临时 List/EqBand 对象分配（直接填充预分配基本类型数组，解决 P2-14）；
 * - 全部可变操作通过单一 `ReentrantLock` 严格互斥。
 */
class EqNativeEngine private constructor(
    @Volatile private var handle: Long,
    val sampleRate: Int,
    val channels: Int,
) {
    private val nativeLock = ReentrantLock()
    private val enabledArr = IntArray(EqConfig.MAX_BANDS)
    private val typeArr = IntArray(EqConfig.MAX_BANDS)
    private val freqArr = FloatArray(EqConfig.MAX_BANDS)
    private val gainArr = FloatArray(EqConfig.MAX_BANDS)
    private val qArr = FloatArray(EqConfig.MAX_BANDS)

    private var lastAppliedConfig: EqConfig? = null
    private var lastAppliedBypassAudition: Boolean = false
    private var lastAppliedTrackGainDb: Float = Float.NaN
    private var cachedFullyBypassed: Boolean = true
    private var cachedEffectivePreampDb: Float = 0f
    private var cachedAutoCompDb: Float = 0f

    val effectivePreampDb: Float
        get() = cachedEffectivePreampDb

    val autoCompDb: Float
        get() = cachedAutoCompDb

    fun syncConfig(config: EqConfig, bypassAudition: Boolean = false, trackGainDb: Float = 0f) {
        nativeLock.withLock {
            syncConfigLocked(config, bypassAudition, trackGainDb)
        }
    }

    /** 音频热路径单锁合体调用：同步配置 + 旁路快判 + 原位 DirectByteBuffer 处理。 */
    fun syncAndProcessDirectInPlace(
        config: EqConfig,
        bypassAudition: Boolean,
        directBuffer: ByteBuffer,
        position: Int,
        lengthBytes: Int,
        format: StftSpatialEngine.InputPcmFormat,
        trackGainDb: Float = 0f,
    ): Int = nativeLock.withLock {
        val h = handle
        if (h == 0L || lengthBytes <= 0) return@withLock 0
        syncConfigLocked(config, bypassAudition, trackGainDb)
        if (cachedFullyBypassed) return@withLock 0
        val processed = nativeProcessDirectInPlace(
            handle = h,
            directBuffer = directBuffer,
            pos = position,
            len = lengthBytes,
            pcmFormat = formatCode(format),
        )
        cachedFullyBypassed = nativeIsFullyBypassed(h)
        processed
    }

    /** 立体声 CarPlay 音频热路径单锁合体调用：同步配置 + 旁路判定，仅需滤波时拷贝并原位处理。 */
    fun syncAndProcessCopyIfActive(
        config: EqConfig,
        bypassAudition: Boolean,
        srcBytes: ByteArray,
        dstScratch: ByteArray,
        lengthBytes: Int,
        format: StftSpatialEngine.InputPcmFormat = StftSpatialEngine.InputPcmFormat.PCM_16,
        trackGainDb: Float = 0f,
    ): Boolean = nativeLock.withLock {
        val h = handle
        if (h == 0L || lengthBytes <= 0) return@withLock false
        syncConfigLocked(config, bypassAudition, trackGainDb)
        if (cachedFullyBypassed) return@withLock false
        System.arraycopy(srcBytes, 0, dstScratch, 0, lengthBytes)
        nativeProcessByteArrayInPlace(
            handle = h,
            pcmArray = dstScratch,
            offset = 0,
            len = lengthBytes,
            pcmFormat = formatCode(format),
        )
        cachedFullyBypassed = nativeIsFullyBypassed(h)
        true
    }

    /** 零分配遍历填充 JNI 基本类型数组（避免在音频线程创建 EqBand / List 对象）。 */
    private fun syncConfigLocked(config: EqConfig, bypassAudition: Boolean, trackGainDb: Float) {
        val h = handle
        if (h == 0L) return
        val safeTrackGain = if (!bypassAudition && trackGainDb.isFinite()) {
            trackGainDb.coerceIn(-24f, 12f)
        } else {
            0f
        }
        val sameTrackGain = kotlin.math.abs(lastAppliedTrackGainDb - safeTrackGain) < 1e-4f
        if (lastAppliedConfig === config && lastAppliedBypassAudition == bypassAudition && sameTrackGain) return
        if (lastAppliedConfig == config && lastAppliedBypassAudition == bypassAudition && sameTrackGain) {
            lastAppliedConfig = config
            return
        }
        lastAppliedConfig = config
        lastAppliedBypassAudition = bypassAudition
        lastAppliedTrackGainDb = safeTrackGain

        val effectiveEqOn = !bypassAudition && config.enabled
        val effectiveLoudnessOn = !bypassAudition && config.loudnessEnabled && config.loudnessStrengthPercent > 0
        var count = 0
        if (effectiveEqOn) {
            if (config.mode == EqMode.GRAPHIC_10) {
                val geq = config.geqGainsDb
                val freqs = EqConfig.ISO_10_FREQS_HZ
                count = freqs.size
                for (i in 0 until count) {
                    enabledArr[i] = 1
                    typeArr[i] = EqFilterType.PEAK.code
                    freqArr[i] = freqs[i]
                    gainArr[i] = (if (i < geq.size) geq[i] else 0f)
                        .coerceIn(EqBand.GEQ_MIN_GAIN_DB, EqBand.GEQ_MAX_GAIN_DB)
                    qArr[i] = EqConfig.GEQ_STANDARD_Q
                }
            } else {
                val peq = config.peqBands
                count = peq.size.coerceAtMost(EqConfig.MAX_BANDS)
                for (i in 0 until count) {
                    val b = peq[i]
                    enabledArr[i] = if (b.enabled) 1 else 0
                    typeArr[i] = b.filterType.code
                    freqArr[i] = b.freqHz.coerceIn(EqBand.MIN_FREQ_HZ, EqBand.MAX_FREQ_HZ)
                    gainArr[i] = if (b.filterType.usesGain) {
                        b.gainDb.coerceIn(EqBand.MIN_GAIN_DB, EqBand.MAX_GAIN_DB)
                    } else {
                        0f
                    }
                    qArr[i] = b.q.coerceIn(EqBand.MIN_Q, EqBand.MAX_Q)
                }
            }
        }

        nativeConfigure(
            handle = h,
            eqEnabled = effectiveEqOn,
            preampDb = config.preampDb,
            autoPreamp = config.autoPreamp,
            loudnessEnabled = effectiveLoudnessOn,
            loudnessStrength = (config.loudnessStrengthPercent / 100f).coerceIn(0f, 1f),
            trackGainDb = safeTrackGain,
            bandCount = count,
            bandEnabledArr = enabledArr,
            bandTypeArr = typeArr,
            bandFreqArr = freqArr,
            bandGainArr = gainArr,
            bandQArr = qArr,
        )
        cachedFullyBypassed = nativeIsFullyBypassed(h)
        cachedEffectivePreampDb = nativeGetEffectivePreampDb(h)
        cachedAutoCompDb = nativeGetAutoCompDb(h)
    }

    fun isFullyBypassed(): Boolean = nativeLock.withLock {
        val h = handle
        if (h == 0L) return@withLock true
        cachedFullyBypassed = nativeIsFullyBypassed(h)
        cachedFullyBypassed
    }

    fun reset() {
        nativeLock.withLock {
            val h = handle
            if (h != 0L) {
                nativeReset(h)
                cachedFullyBypassed = nativeIsFullyBypassed(h)
            }
        }
    }

    fun release() {
        nativeLock.withLock {
            val h = handle
            if (h != 0L) {
                handle = 0L
                cachedFullyBypassed = true
                lastAppliedConfig = null
                lastAppliedTrackGainDb = Float.NaN
                nativeDestroy(h)
            }
        }
    }

    private fun formatCode(format: StftSpatialEngine.InputPcmFormat): Int = when (format) {
        StftSpatialEngine.InputPcmFormat.PCM_16 -> 0
        StftSpatialEngine.InputPcmFormat.PCM_24 -> 1
        StftSpatialEngine.InputPcmFormat.PCM_32 -> 2
        StftSpatialEngine.InputPcmFormat.PCM_FLOAT -> 3
    }

    companion object {
        val isAvailable: Boolean
            get() = SafNativeEngine.isAvailable

        fun createOrNull(sampleRate: Int, channels: Int): EqNativeEngine? {
            if (!isAvailable || sampleRate !in 8000..384_000 || channels !in 1..12) return null
            val h = runCatching { nativeCreate(sampleRate, channels) }.getOrDefault(0L)
            return if (h != 0L) EqNativeEngine(h, sampleRate, channels) else null
        }

        @JvmStatic
        private external fun nativeCreate(sampleRate: Int, channels: Int): Long

        @JvmStatic
        private external fun nativeReset(handle: Long)

        @JvmStatic
        private external fun nativeDestroy(handle: Long)

        @JvmStatic
        private external fun nativeConfigure(
            handle: Long,
            eqEnabled: Boolean,
            preampDb: Float,
            autoPreamp: Boolean,
            loudnessEnabled: Boolean,
            loudnessStrength: Float,
            trackGainDb: Float,
            bandCount: Int,
            bandEnabledArr: IntArray,
            bandTypeArr: IntArray,
            bandFreqArr: FloatArray,
            bandGainArr: FloatArray,
            bandQArr: FloatArray,
        )

        @JvmStatic
        private external fun nativeIsFullyBypassed(handle: Long): Boolean

        @JvmStatic
        private external fun nativeGetEffectivePreampDb(handle: Long): Float

        @JvmStatic
        private external fun nativeGetAutoCompDb(handle: Long): Float

        @JvmStatic
        private external fun nativeProcessDirectInPlace(
            handle: Long,
            directBuffer: ByteBuffer,
            pos: Int,
            len: Int,
            pcmFormat: Int,
        ): Int

        @JvmStatic
        private external fun nativeProcessByteArrayInPlace(
            handle: Long,
            pcmArray: ByteArray,
            offset: Int,
            len: Int,
            pcmFormat: Int,
        ): Int
    }
}
