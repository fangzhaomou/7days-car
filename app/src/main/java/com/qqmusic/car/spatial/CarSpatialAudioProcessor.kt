package com.qqmusic.car.spatial

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * 空间音频处理器原子路由快照：将 `config`/`activeDecision`/`effectiveEngineConfig`/`activeTargetLayout`/`activeTransportLayout`
 * 打包为单一不可变对象通过单个 `@Volatile` 引用发布，彻底消除音频线程读到半新半旧路由态的并发撕裂。
 */
private data class SpatialRoutingSnapshot(
    val config: SpatialConfig,
    val activeDecision: ResolvedSpatialDecision,
    val effectiveEngineConfig: SpatialConfig,
    val activeTargetLayout: SpatialLayout,
    val activeTransportLayout: SpatialLayout,
)

/**
 * Media3 ExoPlayer 音源分流 + 双引擎空间音频处理器（纯 Kotlin STFT ↔ 开源 SAF NDK 无缝 A/B 切换）：
 * - 按 ResolvedSpatialDecision 执行智能分流或全局强制锁定；
 * - 兼容 16-bit / 24-bit / 32-bit / Float PCM（支持臻品母带 24-bit/192kHz 高解析 FLAC）；
 * - 原生多声道片源（>2ch，如 Q001 5.1 FLAC / Q003 7.1.4 OGG）：
 *   - 命中「原生多声道直通 / 原声直通」时直接透传直出，不做二次上混；
 *   - 命中「强制/分流 SAF 或 STFT」时，自动按 ITU-R BS.775 权重下混为 2.0 浮点立体声再送入所选引擎重算，
 *     便于车机端对比「原生多声道 vs SAF 上混 vs STFT 上混」；
 * - 同声道布局下切换引擎（SAF ↔ STFT）、声学预设与 4 项滑块均支持播放中**零中断实时热切换**。
 */
@OptIn(UnstableApi::class)
class CarSpatialAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var routingSnapshot: SpatialRoutingSnapshot = SpatialRoutingSnapshot(
        config = SpatialConfig(),
        activeDecision = ResolvedSpatialDecision(
            routingMode = SpatialRoutingMode.SMART_SPLIT,
            sourceCategory = SpatialSourceCategory.STANDARD_STEREO,
            selectedRule = SpatialConfig().standardStereoRule,
            effectiveMode = SpatialSchemeMode.BYPASS,
            resolvedLayout = SpatialLayout.OFF,
            effectiveProfile = SpatialProfile.STUDIO,
            isForcedDownmixReupmix = false,
        ),
        effectiveEngineConfig = SpatialConfig(),
        activeTargetLayout = SpatialLayout.OFF,
        activeTransportLayout = SpatialLayout.OFF,
    )

    val config: SpatialConfig
        get() = routingSnapshot.config

    val activeDecision: ResolvedSpatialDecision
        get() = routingSnapshot.activeDecision

    val activeTargetLayout: SpatialLayout
        get() = routingSnapshot.activeTargetLayout

    /** 实际送往车机 AudioSink/AudioTrack 的物理传输布局（用于 AudioTrackProvider 精确下发掩码）。 */
    val activeTransportLayout: SpatialLayout
        get() = routingSnapshot.activeTransportLayout

    @Volatile
    var actualOutputLayout: SpatialLayout = SpatialLayout.OFF
        private set

    @Volatile
    var lastInputFormatSummary: String = ""
        private set

    /** 上游前置 48 kHz 重采样器透传的原始母带格式摘要（非空时优先展示原始采样率与前置转换状态）。 */
    @Volatile
    var upstreamResampleSummary: String = ""

    @Volatile
    var isNativeMultichannelPassthrough: Boolean = false
        private set

    @Volatile
    var activeEngineType: SpatialEngineType = SpatialEngineType.SAF_NATIVE
        private set

    @Volatile
    var activeEngineRuntimeInfo: String = ""
        private set

    private data class EngineCacheKey(
        val sampleRate: Int,
        val targetLayout: SpatialLayout,
    )

    private val engineCacheLock = Any()

    /** 2 槽 LRU 引擎复用缓存：切歌同采样率+同布局 0ms 零重建（仅 reset 延迟线），淘汰时即时释放原生内存。 */
    private val safEngineCache = object : LinkedHashMap<EngineCacheKey, SafNativeEngine>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<EngineCacheKey, SafNativeEngine>?): Boolean {
            if (size > MAX_CACHED_ENGINES) {
                eldest?.value?.release()
                return true
            }
            return false
        }
    }

    private val kotlinEngineCache = object : LinkedHashMap<EngineCacheKey, StftSpatialEngine>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<EngineCacheKey, StftSpatialEngine>?): Boolean {
            if (size > MAX_CACHED_ENGINES) {
                eldest?.value?.reset()
                return true
            }
            return false
        }
    }

    private var kotlinEngine: StftSpatialEngine? = null
    private var safEngine: SafNativeEngine? = null
    private var lastDispatchedEngine: SpatialEngineType? = null
    private var hasProcessedEngineInput: Boolean = false
    private var engineSwitchFadeRemaining: Int = 0
    private var engineSwitchFadeTotal: Int = 0
    private var inputPcmFormat: StftSpatialEngine.InputPcmFormat = StftSpatialEngine.InputPcmFormat.PCM_16
    private var configuredSampleRate: Int = 48_000

    @Volatile
    private var isConfigured: Boolean = false

    @Volatile
    private var configuredIsEngine: Boolean = false

    @Volatile
    private var configuredLayout: SpatialLayout = SpatialLayout.OFF

    @Volatile
    private var configuredTransportLayout: SpatialLayout = SpatialLayout.OFF

    @Volatile
    private var configuredVorbisChannels: Int = 0

    private var downmixMultichannelInputToStereo: Boolean = false
    private var downmixScratchBuf: ByteBuffer? = null
    private val frameSampleScratch = FloatArray(16)
    private val engineRepackFrameShorts = ShortArray(16)
    private var repackMapToSource: IntArray? = null
    private var repackSourceChannels: Int = 0
    private var engineScratchBuf: ByteBuffer? = null
    private var engineRepackMap: IntArray? = null
    private var engineRawChannels: Int = 0

    /**
     * 更新最新路由决策与调校参数。
     * @return true 表示必须保进度重配 ExoPlayer AudioSink/Decoder；false 表示当前播放中可零中断实时热生效。
     */
    fun updateRuntimeDecision(
        newConfig: SpatialConfig,
        decision: ResolvedSpatialDecision,
        transportLayout: SpatialLayout,
        vorbisTargetChannels: Int,
        isVorbisActive: Boolean,
    ): Boolean {
        val newIsEngine = decision.effectiveMode.isSpatialEngine
        val modeBoundaryChanged = isConfigured && (newIsEngine != configuredIsEngine)
        val layoutChanged = isConfigured && newIsEngine && (decision.resolvedLayout != configuredLayout)
        val transportChanged = isConfigured && (transportLayout != configuredTransportLayout)
        val vorbisChChanged = isConfigured && isVorbisActive &&
            configuredVorbisChannels > 0 && (vorbisTargetChannels != configuredVorbisChannels)

        routingSnapshot = SpatialRoutingSnapshot(
            config = newConfig,
            activeDecision = decision,
            effectiveEngineConfig = newConfig.copy(profile = decision.effectiveProfile),
            activeTargetLayout = decision.resolvedLayout,
            activeTransportLayout = transportLayout,
        )
        activeEngineType = decision.activeEngineType
        updateRuntimeInfo(decision)

        return modeBoundaryChanged || layoutChanged || transportChanged || vorbisChChanged
    }

    fun recordActiveVorbisOutputChannels(outChannels: Int) {
        configuredVorbisChannels = outChannels
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val snap = routingSnapshot
        val decision = snap.activeDecision
        val target = snap.activeTargetLayout
        val transport = snap.activeTransportLayout
        isConfigured = true
        configuredLayout = target
        configuredTransportLayout = transport
        repackMapToSource = null
        repackSourceChannels = 0
        engineRepackMap = null
        engineRawChannels = 0

        val bitLabel = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> "16bit"
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> "24bit"
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> "32bit"
            C.ENCODING_PCM_FLOAT -> "Float"
            else -> "PCM"
        }
        val srKhz = if (inputAudioFormat.sampleRate % 1000 == 0) {
            "${inputAudioFormat.sampleRate / 1000}kHz"
        } else {
            "%.1fkHz".format(inputAudioFormat.sampleRate / 1000f)
        }

        // 1. 路由决策为「原生多声道直通」或「关闭原声直通」：零损耗直出，不执行二次上混（保留引擎 LRU 缓存，切回时 0ms 复用）
        if (!decision.effectiveMode.isSpatialEngine || target == SpatialLayout.OFF || target.channelCount <= 0) {
            detachActiveEngines()
            configuredIsEngine = false
            downmixMultichannelInputToStereo = false
            isNativeMultichannelPassthrough = inputAudioFormat.channelCount > 2
            lastInputFormatSummary = if (inputAudioFormat.channelCount > 2) {
                "原生 ${inputAudioFormat.channelCount}ch · $bitLabel/$srKhz"
            } else {
                "$bitLabel/$srKhz · ${inputAudioFormat.channelCount}ch"
            }

            if (inputAudioFormat.channelCount > 2) {
                val srcLayout = inferNativeLayout(inputAudioFormat.channelCount, target, transport)
                val outLayout = if (transport.isDiscreteMultichannel &&
                    transport.channelCount >= srcLayout.channelCount &&
                    transport.speakers.containsAll(srcLayout.speakers)
                ) {
                    transport
                } else {
                    srcLayout
                }
                actualOutputLayout = outLayout
                val needRepack = outLayout != srcLayout
                val needPcm16ForBus = inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
                    (inputAudioFormat.encoding == C.ENCODING_PCM_24BIT ||
                        inputAudioFormat.encoding == C.ENCODING_PCM_32BIT ||
                        inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT)
                if (needRepack || needPcm16ForBus) {
                    val pcmFmt = toInputPcmFormat(inputAudioFormat.encoding)
                    if (pcmFmt != null) {
                        inputPcmFormat = pcmFmt
                        repackSourceChannels = inputAudioFormat.channelCount
                        repackMapToSource = IntArray(outLayout.channelCount) { outIdx ->
                            srcLayout.speakers.indexOf(outLayout.speakers[outIdx])
                        }
                        activeEngineRuntimeInfo = if (needRepack) {
                            "原生 ${srcLayout.shortLabel}→${outLayout.shortLabel} 总线封装直通（未二次上混）"
                        } else {
                            "原生 ${outLayout.shortLabel} PCM16 规整直通（适配车机 48kHz 总线）"
                        }
                        return AudioFormat(
                            inputAudioFormat.sampleRate,
                            outLayout.channelCount,
                            C.ENCODING_PCM_16BIT,
                        )
                    }
                }
                activeEngineRuntimeInfo = "原生 ${outLayout.shortLabel}(${inputAudioFormat.channelCount}ch) 直通透传（未二次上混）"
                return AudioFormat.NOT_SET
            }

            actualOutputLayout = SpatialLayout.OFF
            activeEngineRuntimeInfo = when {
                decision.effectiveMode == SpatialSchemeMode.BYPASS ->
                    "原声直通（已关闭空间 DSP）"
                else ->
                    "立体声原声直通（不二次上混）"
            }
            return AudioFormat.NOT_SET
        }

        val pcmFmt = toInputPcmFormat(inputAudioFormat.encoding) ?: run {
            detachActiveEngines()
            configuredIsEngine = false
            downmixMultichannelInputToStereo = false
            actualOutputLayout = SpatialLayout.OFF
            return AudioFormat.NOT_SET
        }
        inputPcmFormat = pcmFmt

        // 2. 路由决策明确要求进入 SAF / STFT：若输入是原生多声道（如 Q001 6ch FLAC），先按 ITU 权重下混为 2.0 再重算
        val needDownmix = inputAudioFormat.channelCount > 2
        downmixMultichannelInputToStereo = needDownmix
        isNativeMultichannelPassthrough = false
        val preSummary = upstreamResampleSummary
        lastInputFormatSummary = when {
            needDownmix -> "原生 ${inputAudioFormat.channelCount}ch→2ch重算 · $bitLabel/$srKhz"
            preSummary.isNotBlank() -> preSummary
            else -> "$bitLabel/$srKhz · ${inputAudioFormat.channelCount}ch"
        }

        // 同采样率 + 同布局优先命中 2 槽 LRU 复用（仅清延迟线 <0.1ms），彻底消除切歌重跑 3D 凸包/VBAP/afSTFT 的 CPU 尖峰
        detachActiveEngines()
        configuredSampleRate = inputAudioFormat.sampleRate
        if (decision.effectiveMode == SpatialSchemeMode.SAF_NATIVE) {
            safEngine = acquireSafEngine(
                sampleRate = configuredSampleRate,
                targetLayout = target,
            )
            if (safEngine == null) {
                kotlinEngine = acquireKotlinEngine(
                    sampleRate = configuredSampleRate,
                    targetLayout = target,
                )
            }
        } else {
            kotlinEngine = acquireKotlinEngine(
                sampleRate = configuredSampleRate,
                targetLayout = target,
            )
        }
        lastDispatchedEngine = null
        hasProcessedEngineInput = false
        engineSwitchFadeRemaining = 0
        engineSwitchFadeTotal = 0
        configuredIsEngine = true

        val effectiveEng = if (decision.effectiveMode == SpatialSchemeMode.SAF_NATIVE && safEngine != null) {
            SpatialEngineType.SAF_NATIVE
        } else {
            SpatialEngineType.STFT_KOTLIN
        }
        activeEngineType = effectiveEng
        updateRuntimeInfo(decision)

        // 若目标总线要求更高超集传输布局（如 26 款 BUS21_DOLBY 仅上报 7.1.4，用户选 5.1/7.1），零填充封装后送出
        val outLayout = if (target.isDiscreteMultichannel &&
            transport.isDiscreteMultichannel &&
            transport != target &&
            transport.speakers.containsAll(target.speakers)
        ) {
            engineRawChannels = target.channelCount
            engineRepackMap = IntArray(transport.channelCount) { outIdx ->
                target.speakers.indexOf(transport.speakers[outIdx])
            }
            transport
        } else {
            target
        }
        actualOutputLayout = outLayout

        return AudioFormat(
            inputAudioFormat.sampleRate,
            outLayout.channelCount,
            C.ENCODING_PCM_16BIT,
        )
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return

        // 分支 A：原生多声道直通的总线零填充封装 / PCM16 规整（不经过 SAF/STFT）
        val nativeMap = repackMapToSource
        if (!configuredIsEngine && nativeMap != null && repackSourceChannels > 0) {
            val bytesPerInFrame = repackSourceChannels * inputPcmFormat.bytesPerSample
            val inFrames = inputBuffer.remaining() / bytesPerInFrame
            if (inFrames <= 0) return
            val outCh = nativeMap.size
            val outBuf = replaceOutputBuffer(inFrames * outCh * 2)
            val chLimit = repackSourceChannels.coerceAtMost(frameSampleScratch.size)
            for (f in 0 until inFrames) {
                for (c in 0 until chLimit) {
                    frameSampleScratch[c] = readSampleNormalized(inputBuffer, inputPcmFormat)
                }
                if (repackSourceChannels > chLimit) {
                    inputBuffer.position(inputBuffer.position() + (repackSourceChannels - chLimit) * inputPcmFormat.bytesPerSample)
                }
                for (o in 0 until outCh) {
                    val srcIdx = nativeMap[o]
                    val sample = if (srcIdx in 0 until chLimit) frameSampleScratch[srcIdx] else 0f
                    val pcm16 = (sample.coerceIn(-1f, 1f) * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                    outBuf.putShort(pcm16)
                }
            }
            outBuf.flip()
            return
        }

        val snap = routingSnapshot
        val decision = snap.activeDecision
        val engCfg = snap.effectiveEngineConfig
        val wantSaf = decision.effectiveMode == SpatialSchemeMode.SAF_NATIVE
        if (wantSaf && safEngine == null && configuredLayout.channelCount > 0) {
            safEngine = acquireSafEngine(
                sampleRate = configuredSampleRate,
                targetLayout = configuredLayout,
            )
        }
        val useSaf = wantSaf && safEngine != null
        if (!useSaf && kotlinEngine == null && configuredLayout.channelCount > 0) {
            kotlinEngine = acquireKotlinEngine(
                sampleRate = configuredSampleRate,
                targetLayout = configuredLayout,
            )
        }
        val targetEngType = if (useSaf) SpatialEngineType.SAF_NATIVE else SpatialEngineType.STFT_KOTLIN

        // 若刚完成 A/B 引擎切换，重置新引擎历史缓冲并应用 ~12ms 短时平滑淡入，防止切换瞬间延时/相位跳变爆音
        if (lastDispatchedEngine != null && lastDispatchedEngine != targetEngType) {
            if (useSaf) safEngine?.reset() else kotlinEngine?.reset()
            val fadeFrames = (configuredSampleRate / 80).coerceIn(256, 2048)
            engineSwitchFadeTotal = fadeFrames
            engineSwitchFadeRemaining = fadeFrames
            activeEngineType = targetEngType
            updateRuntimeInfo(decision)
        }
        lastDispatchedEngine = targetEngType
        hasProcessedEngineInput = true

        val inChannels = inputAudioFormat.channelCount
        val bytesPerInFrame = inChannels * inputPcmFormat.bytesPerSample
        val inFrames = inputBuffer.remaining() / bytesPerInFrame
        if (inFrames <= 0) return

        val feedBuf: ByteBuffer
        val feedChannels: Int
        val feedFormat: StftSpatialEngine.InputPcmFormat
        if (downmixMultichannelInputToStereo && inChannels > 2) {
            feedBuf = downmixMultichannelToStereoFloat(inputBuffer, inChannels, inputPcmFormat, inFrames)
            feedChannels = 2
            feedFormat = StftSpatialEngine.InputPcmFormat.PCM_FLOAT
        } else {
            feedBuf = inputBuffer
            feedChannels = inChannels
            feedFormat = inputPcmFormat
        }

        // SAF 192kHz 下每块 1024 帧、48kHz 每块 512 帧，按 1024 帧余量分配输出缓冲
        val maxOutFrames = inFrames + 1024
        val engMap = engineRepackMap
        if (engMap != null && engineRawChannels > 0) {
            val rawBytesNeeded = maxOutFrames * engineRawChannels * 2
            var scratch = engineScratchBuf
            if (scratch == null || scratch.capacity() < rawBytesNeeded) {
                scratch = ByteBuffer.allocateDirect(rawBytesNeeded).order(ByteOrder.nativeOrder())
                engineScratchBuf = scratch
            }
            scratch.clear()
            if (useSaf) {
                safEngine?.processPcm(feedBuf, feedChannels, feedFormat, engCfg, scratch)
            } else {
                kotlinEngine?.processPcm(feedBuf, feedChannels, feedFormat, engCfg, scratch)
            }
            scratch.flip()
            val producedFrames = scratch.remaining() / (engineRawChannels * 2)
            val outCh = engMap.size
            val outBuf = replaceOutputBuffer(producedFrames * outCh * 2)
            val rawCh = engineRawChannels.coerceAtMost(engineRepackFrameShorts.size)
            val frameShorts = engineRepackFrameShorts
            for (f in 0 until producedFrames) {
                for (c in 0 until rawCh) {
                    frameShorts[c] = scratch.short
                }
                if (engineRawChannels > rawCh) {
                    scratch.position(scratch.position() + (engineRawChannels - rawCh) * 2)
                }
                for (o in 0 until outCh) {
                    val sIdx = engMap[o]
                    outBuf.putShort(if (sIdx in 0 until rawCh) frameShorts[sIdx] else 0)
                }
            }
            outBuf.flip()
            applyEngineSwitchFadeIfNeeded(outBuf, outCh)
            return
        }

        val outBytes = maxOutFrames * outputAudioFormat.channelCount * 2
        val outBuf = replaceOutputBuffer(outBytes)

        if (useSaf) {
            safEngine?.processPcm(
                input = feedBuf,
                inputChannels = feedChannels,
                inputFormat = feedFormat,
                config = engCfg,
                output = outBuf,
            )
        } else {
            kotlinEngine?.processPcm(
                input = feedBuf,
                inputChannels = feedChannels,
                inputFormat = feedFormat,
                config = engCfg,
                output = outBuf,
            )
        }
        outBuf.flip()
        applyEngineSwitchFadeIfNeeded(outBuf, outputAudioFormat.channelCount)
    }

    /** 同布局下 SAF ↔ STFT 热切换后对新引擎起始 ~12ms 做线性淡入包络，平滑消除延时跳变与咔哒声。 */
    private fun applyEngineSwitchFadeIfNeeded(buf: ByteBuffer, channels: Int) {
        val rem = engineSwitchFadeRemaining
        if (rem <= 0 || channels <= 0 || !buf.hasRemaining()) return
        val total = engineSwitchFadeTotal.coerceAtLeast(1)
        val totalFrames = buf.remaining() / (channels * 2)
        if (totalFrames <= 0) return
        val fadeFrames = minOf(rem, totalFrames)
        var doneFrames = total - rem
        val startPos = buf.position()
        for (f in 0 until fadeFrames) {
            val gain = (doneFrames + 1).toFloat() / total.toFloat()
            val frameOff = startPos + f * channels * 2
            for (c in 0 until channels) {
                val off = frameOff + c * 2
                val s = buf.getShort(off).toInt()
                val scaled = (s * gain).toInt().coerceIn(-32768, 32767).toShort()
                buf.putShort(off, scaled)
            }
            doneFrames++
        }
        engineSwitchFadeRemaining = (rem - fadeFrames).coerceAtLeast(0)
    }

    /**
     * 正常曲目结束（EOS）时排空 SAF / STFT 内部未满块余量与算法延时（约 5.3~42.6ms），
     * 避免歌曲结尾鼓点、短促人声或连轨现场被截断；Seek/主动停止走 onFlush() 不触发本路径。
     */
    override fun onQueueEndOfStream() {
        if (!configuredIsEngine || !hasProcessedEngineInput) return
        hasProcessedEngineInput = false
        val snap = routingSnapshot
        val engCfg = snap.effectiveEngineConfig
        val useSaf = lastDispatchedEngine == SpatialEngineType.SAF_NATIVE && safEngine != null
        val saf = if (useSaf) safEngine else null
        val stft = if (!useSaf) kotlinEngine else null
        if (saf == null && stft == null) return

        val drainMaxFrames = if (saf != null) {
            saf.algorithmDelayFrames + saf.blockFrameSize * 2
        } else {
            512 + 256
        }
        val engMap = engineRepackMap
        if (engMap != null && engineRawChannels > 0) {
            val rawBytesNeeded = drainMaxFrames * engineRawChannels * 2
            var scratch = engineScratchBuf
            if (scratch == null || scratch.capacity() < rawBytesNeeded) {
                scratch = ByteBuffer.allocateDirect(rawBytesNeeded).order(ByteOrder.nativeOrder())
                engineScratchBuf = scratch
            }
            scratch.clear()
            if (saf != null) {
                saf.drain(engCfg, scratch)
            } else {
                stft?.drain(engCfg, scratch)
            }
            scratch.flip()
            val producedFrames = scratch.remaining() / (engineRawChannels * 2)
            if (producedFrames <= 0) return
            val outCh = engMap.size
            val outBuf = replaceOutputBuffer(producedFrames * outCh * 2)
            val rawCh = engineRawChannels.coerceAtMost(engineRepackFrameShorts.size)
            val frameShorts = engineRepackFrameShorts
            for (f in 0 until producedFrames) {
                for (c in 0 until rawCh) {
                    frameShorts[c] = scratch.short
                }
                if (engineRawChannels > rawCh) {
                    scratch.position(scratch.position() + (engineRawChannels - rawCh) * 2)
                }
                for (o in 0 until outCh) {
                    val sIdx = engMap[o]
                    outBuf.putShort(if (sIdx in 0 until rawCh) frameShorts[sIdx] else 0)
                }
            }
            outBuf.flip()
            return
        }

        val outCh = outputAudioFormat.channelCount.coerceAtLeast(2)
        val outBuf = replaceOutputBuffer(drainMaxFrames * outCh * 2)
        if (saf != null) {
            saf.drain(engCfg, outBuf)
        } else {
            stft?.drain(engCfg, outBuf)
        }
        outBuf.flip()
    }

    private fun toInputPcmFormat(encoding: Int): StftSpatialEngine.InputPcmFormat? = when (encoding) {
        C.ENCODING_PCM_16BIT -> StftSpatialEngine.InputPcmFormat.PCM_16
        C.ENCODING_PCM_24BIT -> StftSpatialEngine.InputPcmFormat.PCM_24
        C.ENCODING_PCM_32BIT -> StftSpatialEngine.InputPcmFormat.PCM_32
        C.ENCODING_PCM_FLOAT -> StftSpatialEngine.InputPcmFormat.PCM_FLOAT
        else -> null
    }

    private fun inferNativeLayout(
        inputChannels: Int,
        target: SpatialLayout,
        transport: SpatialLayout,
    ): SpatialLayout = when (inputChannels) {
        12 -> SpatialLayout.SURROUND_7_1_4
        10 -> if (target == SpatialLayout.SURROUND_7_1_2 || transport == SpatialLayout.SURROUND_7_1_2) {
            SpatialLayout.SURROUND_7_1_2
        } else {
            SpatialLayout.SURROUND_5_1_4
        }
        8 -> if (target == SpatialLayout.SURROUND_5_1_2 || transport == SpatialLayout.SURROUND_5_1_2) {
            SpatialLayout.SURROUND_5_1_2
        } else {
            SpatialLayout.SURROUND_7_1
        }
        6 -> SpatialLayout.SURROUND_5_1
        else -> SpatialLayout.STEREO_SPATIAL
    }

    /**
     * 将原生多声道（ITU 5.1 / 7.1 / 5.1.4 / 7.1.4）按标准权重下混为 2.0 浮点立体声，供强制 SAF/STFT 重算。
     */
    private fun downmixMultichannelToStereoFloat(
        input: ByteBuffer,
        inChannels: Int,
        format: StftSpatialEngine.InputPcmFormat,
        frames: Int,
    ): ByteBuffer {
        val neededBytes = frames * 2 * 4
        var scratch = downmixScratchBuf
        if (scratch == null || scratch.capacity() < neededBytes) {
            scratch = ByteBuffer.allocateDirect(neededBytes).order(ByteOrder.nativeOrder())
            downmixScratchBuf = scratch
        }
        scratch.clear()
        val chCount = inChannels.coerceAtMost(frameSampleScratch.size)

        for (f in 0 until frames) {
            for (c in 0 until chCount) {
                frameSampleScratch[c] = readSampleNormalized(input, format)
            }
            if (inChannels > chCount) {
                input.position(input.position() + (inChannels - chCount) * format.bytesPerSample)
            }
            val fl = frameSampleScratch[0]
            val fr = frameSampleScratch[1]
            val fc = if (chCount > 2) frameSampleScratch[2] else 0f
            val lfe = if (chCount > 3) frameSampleScratch[3] else 0f

            val l: Float
            val r: Float
            when {
                chCount >= 12 -> {
                    // ITU 7.1.4: FL, FR, FC, LFE, BL, BR, SL, SR, TFL, TFR, TBL, TBR
                    l = (fl + 0.7071f * fc + 0.55f * frameSampleScratch[4] + 0.55f * frameSampleScratch[6] +
                        0.50f * frameSampleScratch[8] + 0.35f * frameSampleScratch[10] + 0.22f * lfe) * 0.55f
                    r = (fr + 0.7071f * fc + 0.55f * frameSampleScratch[5] + 0.55f * frameSampleScratch[7] +
                        0.50f * frameSampleScratch[9] + 0.35f * frameSampleScratch[11] + 0.22f * lfe) * 0.55f
                }
                chCount >= 10 -> {
                    // ITU 5.1.4: FL, FR, FC, LFE, BL, BR, TFL, TFR, TBL, TBR
                    l = (fl + 0.7071f * fc + 0.60f * frameSampleScratch[4] +
                        0.50f * frameSampleScratch[6] + 0.35f * frameSampleScratch[8] + 0.22f * lfe) * 0.58f
                    r = (fr + 0.7071f * fc + 0.60f * frameSampleScratch[5] +
                        0.50f * frameSampleScratch[7] + 0.35f * frameSampleScratch[9] + 0.22f * lfe) * 0.58f
                }
                chCount >= 8 -> {
                    // ITU 7.1: FL, FR, FC, LFE, BL, BR, SL, SR
                    l = (fl + 0.7071f * fc + 0.60f * frameSampleScratch[4] + 0.60f * frameSampleScratch[6] + 0.25f * lfe) * 0.62f
                    r = (fr + 0.7071f * fc + 0.60f * frameSampleScratch[5] + 0.60f * frameSampleScratch[7] + 0.25f * lfe) * 0.62f
                }
                chCount >= 6 -> {
                    // ITU 5.1: FL, FR, FC, LFE, BL, BR
                    l = (fl + 0.7071f * fc + 0.7071f * frameSampleScratch[4] + 0.25f * lfe) * 0.68f
                    r = (fr + 0.7071f * fc + 0.7071f * frameSampleScratch[5] + 0.25f * lfe) * 0.68f
                }
                else -> {
                    l = (fl + 0.7071f * fc) * 0.75f
                    r = (fr + 0.7071f * fc) * 0.75f
                }
            }
            scratch.putFloat(softLimitDownmix(l))
            scratch.putFloat(softLimitDownmix(r))
        }
        scratch.flip()
        return scratch
    }

    /** C1 连续快速 Padé 软拐点限幅：|x| <= 0.88 完全线性零染色，平滑过渡至 0.995（零双精度 `tanh`）。 */
    private fun softLimitDownmix(x: Float): Float {
        val thresh = 0.88f
        val headroom = 0.115f
        val ax = abs(x)
        if (ax <= thresh) return x
        val u = (ax - thresh) * (1f / headroom)
        val th = if (u >= 3f) {
            1f
        } else {
            val u2 = u * u
            u * (27f + u2) / (27f + 9f * u2)
        }
        val y = thresh + headroom * th
        return if (x >= 0f) y else -y
    }

    private fun readSampleNormalized(buf: ByteBuffer, format: StftSpatialEngine.InputPcmFormat): Float {
        return when (format) {
            StftSpatialEngine.InputPcmFormat.PCM_16 -> buf.short.toFloat() * (1f / 32768f)
            StftSpatialEngine.InputPcmFormat.PCM_24 -> {
                val b0 = buf.get().toInt() and 0xFF
                val b1 = buf.get().toInt() and 0xFF
                val b2 = buf.get().toInt()
                val sample24 = (b2 shl 16) or (b1 shl 8) or b0
                sample24.toFloat() * (1f / 8388608f)
            }
            StftSpatialEngine.InputPcmFormat.PCM_32 -> buf.int.toFloat() * (1f / 2147483648f)
            StftSpatialEngine.InputPcmFormat.PCM_FLOAT -> buf.float.coerceIn(-1f, 1f)
        }
    }

    override fun onFlush() {
        hasProcessedEngineInput = false
        engineSwitchFadeRemaining = 0
        kotlinEngine?.reset()
        safEngine?.reset()
    }

    override fun onReset() {
        // 仅解绑并重置当前活跃实例，保留 LRU 缓存，避免切歌/重建 AudioTrack 时重复重建 SAF C11 引擎
        detachActiveEngines()
        hasProcessedEngineInput = false
        engineSwitchFadeRemaining = 0
        engineSwitchFadeTotal = 0
        upstreamResampleSummary = ""
        isConfigured = false
        configuredIsEngine = false
        configuredLayout = SpatialLayout.OFF
        configuredTransportLayout = SpatialLayout.OFF
        actualOutputLayout = SpatialLayout.OFF
        configuredVorbisChannels = 0
        downmixMultichannelInputToStereo = false
        isNativeMultichannelPassthrough = false
        repackMapToSource = null
        repackSourceChannels = 0
        engineRepackMap = null
        engineRawChannels = 0
        lastDispatchedEngine = null
    }

    private fun acquireSafEngine(sampleRate: Int, targetLayout: SpatialLayout): SafNativeEngine? {
        val key = EngineCacheKey(sampleRate, targetLayout)
        synchronized(engineCacheLock) {
            safEngineCache[key]?.let { cached ->
                cached.reset()
                return cached
            }
            val created = SafNativeEngine.createOrNull(
                sampleRate = sampleRate,
                targetLayout = targetLayout,
            ) ?: return null
            safEngineCache[key] = created
            return created
        }
    }

    private fun acquireKotlinEngine(sampleRate: Int, targetLayout: SpatialLayout): StftSpatialEngine {
        val key = EngineCacheKey(sampleRate, targetLayout)
        synchronized(engineCacheLock) {
            kotlinEngineCache[key]?.let { cached ->
                cached.reset()
                return cached
            }
            val created = StftSpatialEngine(
                sampleRate = sampleRate,
                targetLayout = targetLayout,
            )
            kotlinEngineCache[key] = created
            return created
        }
    }

    private fun detachActiveEngines() {
        kotlinEngine?.reset()
        kotlinEngine = null
        safEngine?.reset()
        safEngine = null
    }

    /** 仅在播放器彻底销毁时释放全部缓存原生句柄。 */
    fun releaseAllCachedEngines() {
        synchronized(engineCacheLock) {
            kotlinEngine = null
            safEngine = null
            safEngineCache.values.forEach { it.release() }
            safEngineCache.clear()
            kotlinEngineCache.values.forEach { it.reset() }
            kotlinEngineCache.clear()
        }
    }

    companion object {
        /** 4 槽 LRU 引擎复用池：覆盖最常用采样率 × 布局组合，超出容量时自动按 LRU 淘汰并释放原生句柄。 */
        private const val MAX_CACHED_ENGINES = 4
    }

    private fun updateRuntimeInfo(decision: ResolvedSpatialDecision) {
        val reupmixPrefix = if (decision.isForcedDownmixReupmix) "多声道下混重算 · " else ""
        activeEngineRuntimeInfo = when (decision.effectiveMode) {
            SpatialSchemeMode.BYPASS -> "原声直通（已关闭空间 DSP）"
            SpatialSchemeMode.NATIVE_PASSTHROUGH -> {
                if (isNativeMultichannelPassthrough || decision.sourceCategory == SpatialSourceCategory.NATIVE_MULTICHANNEL) {
                    "原生多声道直通透传（不二次上混）"
                } else {
                    "立体声原声直通（不二次上混）"
                }
            }
            SpatialSchemeMode.SAF_NATIVE -> {
                val info = safEngine?.engineInfo
                    ?: if (SafNativeEngine.isAvailable) "SAF afSTFT(133 bands) + LatticeDecor + 3D-VBAP" else "SAF 加载失败：${SafNativeEngine.loadError}"
                "$reupmixPrefix$info"
            }
            SpatialSchemeMode.STFT_KOTLIN ->
                "${reupmixPrefix}Kotlin STFT(512-pt Hann) + Polar/ICC + EarlyRefl"
        }
    }
}
