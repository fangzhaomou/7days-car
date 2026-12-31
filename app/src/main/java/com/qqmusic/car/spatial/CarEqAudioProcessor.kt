package com.qqmusic.car.spatial

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder

private data class EqRuntimeSnapshot(
    val config: EqConfig,
    val bypassAudition: Boolean,
    val trackGainDb: Float = 0f,
)

/**
 * Media3 ExoPlayer 专业多段 EQ + ISO 226 参考等响度处理器：
 * - 严格遵守 Media3 `BaseAudioProcessor` 延迟配置契约（解决 P1-02）：
 *   `onConfigure()` 仅校验并返回待生效格式，绝不提前替换或 reset 正在消费旧数据的活跃引擎；
 *   新引擎的切换与延迟线清零统一在 `onFlush()` 完成；
 * - 插入于 `preSpatial48kResampler` 之后、`spatialProcessor` 之前；
 * - 配合 `EqAwareAudioSink` 覆盖 Media3 `shouldUseFloatOutput == true` 跳过 `audioProcessorChain` 的高解析直通路径（解决 P1-01），
 *   并通过 `frontEqTakeover` 互斥标记确保任何一条流绝对只经过一次 EQ。
 */
@OptIn(UnstableApi::class)
class CarEqAudioProcessor(
    private val onActiveSampleRateChanged: (Int) -> Unit = {},
) : BaseAudioProcessor() {

    @Volatile
    private var snapshot = EqRuntimeSnapshot(
        config = EqConfig(),
        bypassAudition = false,
    )

    /** 由 EqAwareAudioSink 在高解析 Float 直通模式下置位，保证即使极端路径同时触发也绝不二次叠加 EQ。 */
    @Volatile
    internal var frontEqTakeover: Boolean = false

    private data class EngineKey(val sampleRate: Int, val channels: Int)

    private val cacheLock = Any()
    private val engineCache = object : LinkedHashMap<EngineKey, EqNativeEngine>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<EngineKey, EqNativeEngine>?): Boolean {
            if (size > MAX_CACHED_ENGINES) {
                eldest?.value?.release()
                return true
            }
            return false
        }
    }

    private var activePcmFormat: StftSpatialEngine.InputPcmFormat? = null
    private var activeEngine: EqNativeEngine? = null

    @Volatile
    var activeSampleRateHz: Int = EqResponseMath.DEFAULT_REF_SAMPLE_RATE
        private set

    @Volatile
    var lastEffectivePreampDb: Float = 0f
        private set

    fun updateConfig(
        config: EqConfig,
        bypassAudition: Boolean = snapshot.bypassAudition,
        trackGainDb: Float = snapshot.trackGainDb,
    ) {
        val safeTrackGain = if (trackGainDb.isFinite()) trackGainDb.coerceIn(-24f, 12f) else 0f
        val cur = snapshot
        if (cur.config == config &&
            cur.bypassAudition == bypassAudition &&
            kotlin.math.abs(cur.trackGainDb - safeTrackGain) < 1e-4f
        ) return
        snapshot = EqRuntimeSnapshot(
            config = config,
            bypassAudition = bypassAudition,
            trackGainDb = safeTrackGain,
        )
    }

    fun setBypassAudition(enabled: Boolean) {
        val cur = snapshot
        if (cur.bypassAudition == enabled) return
        snapshot = cur.copy(bypassAudition = enabled)
    }

    internal fun currentConfig(): EqConfig = snapshot.config
    internal fun currentBypassAudition(): Boolean = snapshot.bypassAudition
    internal fun currentTrackGainDb(): Float = snapshot.trackGainDb

    internal fun reportRuntimeTelemetry(sampleRateHz: Int, effectivePreampDb: Float) {
        if (sampleRateHz in 8000..384_000 && activeSampleRateHz != sampleRateHz) {
            activeSampleRateHz = sampleRateHz
            onActiveSampleRateChanged(sampleRateHz)
        }
        lastEffectivePreampDb = effectivePreampDb
    }

    /** 仅验证格式支持并返回目标格式，绝不提前篡改正在处理旧数据的 `activeEngine`（严格遵循 Media3 延迟契约）。 */
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val pcmFmt = toInputPcmFormat(inputAudioFormat.encoding)
        if (pcmFmt == null ||
            inputAudioFormat.sampleRate !in 8000..384_000 ||
            inputAudioFormat.channelCount !in 1..12 ||
            !EqNativeEngine.isAvailable
        ) {
            return AudioFormat.NOT_SET
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val outBuf = replaceOutputBuffer(remaining)
        outBuf.put(inputBuffer)
        outBuf.flip()

        if (frontEqTakeover) return
        val eng = activeEngine
        val pcmFmt = activePcmFormat
        if (eng == null || pcmFmt == null) return

        val snap = snapshot
        eng.syncAndProcessDirectInPlace(
            config = snap.config,
            bypassAudition = snap.bypassAudition,
            directBuffer = outBuf,
            position = 0,
            lengthBytes = remaining,
            format = pcmFmt,
            trackGainDb = snap.trackGainDb,
        )
        lastEffectivePreampDb = eng.effectivePreampDb
    }

    /** 此时 `BaseAudioProcessor` 已正式将 `pendingInputAudioFormat` 提交为 `inputAudioFormat`，安全切换引擎并清延迟线。 */
    override fun onFlush() {
        val fmt = inputAudioFormat
        val pcmFmt = toInputPcmFormat(fmt.encoding)
        if (pcmFmt == null || fmt.sampleRate !in 8000..384_000 || fmt.channelCount !in 1..12 || !EqNativeEngine.isAvailable) {
            activePcmFormat = null
            activeEngine = null
            return
        }
        val eng = acquireEngine(fmt.sampleRate, fmt.channelCount)
        activePcmFormat = pcmFmt
        activeEngine = eng
        if (eng != null) {
            val snap = snapshot
            eng.syncConfig(snap.config, snap.bypassAudition, snap.trackGainDb)
            eng.reset()
            if (!frontEqTakeover) {
                reportRuntimeTelemetry(fmt.sampleRate, eng.effectivePreampDb)
            }
        }
    }

    override fun onReset() {
        activeEngine?.reset()
        activeEngine = null
        activePcmFormat = null
    }

    /** 仅在播放器彻底销毁时释放所有缓存的原生 EQ 引擎句柄。 */
    fun releaseAllCachedEngines() {
        synchronized(cacheLock) {
            activeEngine = null
            engineCache.values.forEach { it.release() }
            engineCache.clear()
        }
    }

    internal fun acquireEngine(sampleRate: Int, channels: Int): EqNativeEngine? {
        val key = EngineKey(sampleRate, channels)
        synchronized(cacheLock) {
            engineCache[key]?.let { cached -> return cached }
            val created = EqNativeEngine.createOrNull(sampleRate, channels) ?: return null
            engineCache[key] = created
            return created
        }
    }

    internal fun toInputPcmFormat(encoding: Int): StftSpatialEngine.InputPcmFormat? = when (encoding) {
        C.ENCODING_PCM_16BIT -> StftSpatialEngine.InputPcmFormat.PCM_16
        C.ENCODING_PCM_24BIT -> StftSpatialEngine.InputPcmFormat.PCM_24
        C.ENCODING_PCM_32BIT -> StftSpatialEngine.InputPcmFormat.PCM_32
        C.ENCODING_PCM_FLOAT -> StftSpatialEngine.InputPcmFormat.PCM_FLOAT
        else -> null
    }

    companion object {
        private const val MAX_CACHED_ENGINES = 4
    }
}

/**
 * 解决 Media3 `1.8.0` `DefaultAudioSink` 在 `enableFloatOutput == true` 播放 24/32/Float 高解析 PCM 时
 * 跳过 `audioProcessorChain` 导致母带/Hi-Res 绕过 EQ 的包装 AudioSink（彻底解决 P1-01）：
 * - 常规 PCM16 或关闭 Float 输出时完全零开销直透给 `delegate`（由链内 `CarEqAudioProcessor` 处理）；
 * - 命中高解析 Float 直通（`PCM_24 / PCM_32 / PCM_FLOAT` + `floatOutputEnabled`）时，在送入 `delegate` 前
 *   于原始高解析位深域执行 64-bit Vicanek EQ，同时保留完整 24-bit/Float 硬件直出；
 * - 严格保证 `handleBuffer` 部分消费重试（返回 `false`）的幂等性：每块 PCM 只滤波一次并同步推进原始 buffer 位置。
 */
@OptIn(UnstableApi::class)
internal class EqAwareAudioSink(
    private val delegate: AudioSink,
    private val eqProcessor: CarEqAudioProcessor,
    private val floatOutputEnabled: Boolean,
) : AudioSink by delegate {

    private var frontEqActive: Boolean = false
    private var frontPcmFormat: StftSpatialEngine.InputPcmFormat? = null
    private var frontSampleRate: Int = EqResponseMath.DEFAULT_REF_SAMPLE_RATE
    private var frontEngine: EqNativeEngine? = null

    private var stagedDirectBuf: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    private var stagedSourceRef: ByteBuffer? = null
    private var stagedExpectedPos: Int = -1

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        clearStagedState()
        val pcmFmt = if (inputFormat.sampleMimeType == MimeTypes.AUDIO_RAW) {
            eqProcessor.toInputPcmFormat(inputFormat.pcmEncoding)
        } else {
            null
        }
        val isHighResPcm = inputFormat.pcmEncoding == C.ENCODING_PCM_24BIT ||
            inputFormat.pcmEncoding == C.ENCODING_PCM_32BIT ||
            inputFormat.pcmEncoding == C.ENCODING_PCM_FLOAT
        val shouldTakeoverFrontEq = floatOutputEnabled &&
            isHighResPcm &&
            pcmFmt != null &&
            inputFormat.sampleRate in 8000..384_000 &&
            inputFormat.channelCount in 1..12 &&
            EqNativeEngine.isAvailable

        frontEqActive = shouldTakeoverFrontEq
        eqProcessor.frontEqTakeover = shouldTakeoverFrontEq

        if (shouldTakeoverFrontEq) {
            frontPcmFormat = pcmFmt
            frontSampleRate = inputFormat.sampleRate
            val eng = eqProcessor.acquireEngine(inputFormat.sampleRate, inputFormat.channelCount)
            frontEngine = eng
            if (eng != null) {
                eng.syncConfig(
                    eqProcessor.currentConfig(),
                    eqProcessor.currentBypassAudition(),
                    eqProcessor.currentTrackGainDb(),
                )
                eng.reset()
                eqProcessor.reportRuntimeTelemetry(inputFormat.sampleRate, eng.effectivePreampDb)
            }
        } else {
            frontPcmFormat = null
            frontEngine = null
        }

        delegate.configure(inputFormat, specifiedBufferSize, outputChannels)
    }

    override fun handleBuffer(
        buffer: ByteBuffer,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int,
    ): Boolean {
        if (!frontEqActive) {
            return delegate.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        }
        val eng = frontEngine
        val pcmFmt = frontPcmFormat
        if (eng == null || pcmFmt == null) {
            return delegate.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        }

        val hasStagedContinuation = stagedSourceRef === buffer &&
            stagedDirectBuf.hasRemaining() &&
            buffer.position() == stagedExpectedPos

        if (!hasStagedContinuation) {
            clearStagedState()
            val remaining = buffer.remaining()
            if (remaining <= 0) {
                return delegate.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            }

            // 同步配置并在完全旁路时零拷贝直接透传原始高解析 buffer
            val cfg = eqProcessor.currentConfig()
            val bypass = eqProcessor.currentBypassAudition()
            val trackGain = eqProcessor.currentTrackGainDb()
            eng.syncConfig(cfg, bypass, trackGain)
            eqProcessor.reportRuntimeTelemetry(frontSampleRate, eng.effectivePreampDb)
            if (eng.isFullyBypassed()) {
                return delegate.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            }

            if (stagedDirectBuf.capacity() < remaining) {
                stagedDirectBuf = ByteBuffer.allocateDirect(remaining).order(ByteOrder.nativeOrder())
            } else {
                stagedDirectBuf.clear()
            }
            val origPos = buffer.position()
            stagedDirectBuf.put(buffer)
            buffer.position(origPos)
            stagedDirectBuf.flip()

            eng.syncAndProcessDirectInPlace(
                config = cfg,
                bypassAudition = bypass,
                directBuffer = stagedDirectBuf,
                position = 0,
                lengthBytes = remaining,
                format = pcmFmt,
                trackGainDb = trackGain,
            )
            eqProcessor.reportRuntimeTelemetry(frontSampleRate, eng.effectivePreampDb)
            stagedSourceRef = buffer
            stagedExpectedPos = origPos
        }

        val beforePos = stagedDirectBuf.position()
        val handled = delegate.handleBuffer(stagedDirectBuf, presentationTimeUs, encodedAccessUnitCount)
        val consumed = stagedDirectBuf.position() - beforePos
        if (consumed > 0) {
            val nextPos = (buffer.position() + consumed).coerceAtMost(buffer.limit())
            buffer.position(nextPos)
            stagedExpectedPos = nextPos
        }
        if (handled || !stagedDirectBuf.hasRemaining()) {
            clearStagedState()
        }
        return handled
    }

    override fun flush() {
        clearStagedState()
        if (frontEqActive) {
            frontEngine?.let { eng ->
                eng.syncConfig(
                    eqProcessor.currentConfig(),
                    eqProcessor.currentBypassAudition(),
                    eqProcessor.currentTrackGainDb(),
                )
                eng.reset()
                eqProcessor.reportRuntimeTelemetry(frontSampleRate, eng.effectivePreampDb)
            }
        }
        delegate.flush()
    }

    override fun reset() {
        clearStagedState()
        frontEngine?.reset()
        frontEngine = null
        frontPcmFormat = null
        frontEqActive = false
        eqProcessor.frontEqTakeover = false
        delegate.reset()
    }

    override fun release() {
        clearStagedState()
        frontEngine = null
        frontPcmFormat = null
        frontEqActive = false
        eqProcessor.frontEqTakeover = false
        delegate.release()
    }

    private fun clearStagedState() {
        stagedSourceRef = null
        stagedExpectedPos = -1
        stagedDirectBuf.clear()
        stagedDirectBuf.limit(0)
    }
}
