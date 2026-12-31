package com.qqmusic.car.carplay.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import com.qqmusic.car.CarMusicApp
import com.qqmusic.car.spatial.EqConfig
import com.qqmusic.car.spatial.EqNativeEngine
import com.qqmusic.car.spatial.SafNativeEngine
import com.qqmusic.car.spatial.SpatialConfig
import com.qqmusic.car.spatial.SpatialDeviceProbe
import com.qqmusic.car.spatial.SpatialLayout
import com.qqmusic.car.spatial.StftSpatialEngine
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * CarPlay 媒体音频（type=100 audioType=media/default）专属开源 SAF 7.1.2 全景声渲染管线：
 * 1. 自动将 CarPlay 立体声 PCM16（常见 44.1kHz 或 48kHz）重采样至车机多声道总线原生 48kHz；
 * 2. 实时调用主工程现有开源 `SafNativeEngine`（`libqqcar_saf.so`）+ 用户在空间音频页配置的
 *    `SpatialConfig`（影院/演播室/主驾优先 + 人声/环绕/天空/低音炮/增益滑块）上混为离散 7.1.2 (10ch)；
 * 3. 直通绑定车机专属多声道总线（领克 08 实测 `bus3_system_sound_out`，掩码 `0x3018FC`）；
 * 4. 导航播报 (type=101)、通话与 Siri 始终不经过本通道，保持独立低延迟主驾头枕输出！
 */
class CarPlaySpatialMediaSink private constructor(
    @Volatile private var inputSampleRate: Int,
    private val targetLayout: SpatialLayout,
    private val useFloatOutput: Boolean,
    private val targetBusDevice: AudioDeviceInfo?,
    private val track: AudioTrack,
    private val safEngine: SafNativeEngine,
    private val eqEngine: EqNativeEngine?,
    private val spatialConfigProvider: () -> SpatialConfig,
    private val eqConfigProvider: () -> EqConfig,
    private val eqBypassProvider: () -> Boolean,
    private val log: (String) -> Unit,
    val routeDescription: String,
) {
    private val pipelineLock = Any()
    @Volatile
    private var released = false
    @Volatile
    private var routeFailed = false
    private var startedPlayback = false

    // 44.1k -> 48k 流式线性插值重采样状态（低延迟、零咔哒声，由 pipelineLock 保护）
    private var resamplePhase = 0.0
    private var prevL = 0f
    private var prevR = 0f
    private var hasPrevSample = false

    private var inDirectBuf = ByteBuffer.allocateDirect(32 * 1024).order(ByteOrder.LITTLE_ENDIAN)
    private var outDirectBuf = ByteBuffer.allocateDirect(128 * 1024).order(ByteOrder.LITTLE_ENDIAN)
    private var writePcmScratch = ByteArray(0)
    private var floatScratch = FloatArray(0)
    private var resampleLeftScratch = FloatArray(0)
    private var resampleRightScratch = FloatArray(0)
    private var resampleOutScratch = ByteArray(0)

    fun updateInputSampleRate(newSampleRate: Int) {
        if (newSampleRate !in 8000..192_000 || newSampleRate == inputSampleRate) return
        synchronized(pipelineLock) {
            if (newSampleRate == inputSampleRate) return
            log("[AudioSAF] 同步 CarPlay 媒体输入采样率: ${inputSampleRate}Hz -> ${newSampleRate}Hz")
            inputSampleRate = newSampleRate
            resamplePhase = 0.0
            hasPrevSample = false
        }
    }

    /**
     * 处理并写入一帧 2 声道立体声 PCM16（调用方若为单声道需先展开为双声道 L=R）。
     * @param lengthBytes 有效字节数（支持传入复用的 scratch 数组实现零分配）。
     * @return `true` 表示播放链路健康；`false` 表示多声道总线未切上或写入失败，调用方应立即熔断回落立体声 `bus0_media_out`。
     */
    fun writeStereoPcm16(pcmBytes: ByteArray, lengthBytes: Int = pcmBytes.size): Boolean {
        val validBytes = lengthBytes.coerceIn(0, pcmBytes.size)
        if (validBytes <= 0 || released) return !routeFailed
        if (routeFailed) return false
        if (!ensureStarted()) return false

        var outFloatCount = 0
        var outPcmBytes = 0
        synchronized(pipelineLock) {
            if (released || routeFailed) return false
            val stereo48kLen = resampleToStereo48kIntoDirect(pcmBytes, validBytes)
            if (stereo48kLen <= 0) return true

            // 同步联动全局专业 EQ / ISO 226 等响度补偿（在进入 SAF 空间上混前于 48kHz 立体声域原位单锁处理，0 额外分配）
            eqEngine?.let { eq ->
                val rawEqCfg = eqConfigProvider()
                val effectiveBypass = eqBypassProvider() || !rawEqCfg.applyToCarPlayMedia
                eq.syncAndProcessDirectInPlace(
                    config = rawEqCfg,
                    bypassAudition = effectiveBypass,
                    directBuffer = inDirectBuf,
                    position = 0,
                    lengthBytes = stereo48kLen,
                    format = StftSpatialEngine.InputPcmFormat.PCM_16,
                )
            }

            val inFrames = stereo48kLen / 4
            val outCh = targetLayout.channelCount
            val neededOutBytes = ((inFrames + 1024) * outCh * 2).coerceAtLeast(32 * 1024)
            if (outDirectBuf.capacity() < neededOutBytes) {
                outDirectBuf = ByteBuffer.allocateDirect(neededOutBytes * 2).order(ByteOrder.LITTLE_ENDIAN)
            }
            outDirectBuf.clear()

            val cfg = spatialConfigProvider()
            val outBytes = safEngine.processPcm(
                input = inDirectBuf,
                inputChannels = 2,
                inputFormat = StftSpatialEngine.InputPcmFormat.PCM_16,
                config = cfg,
                output = outDirectBuf,
            )
            if (outBytes <= 0) return true

            outDirectBuf.flip()
            if (useFloatOutput) {
                val totalSamples = outBytes / 2
                if (floatScratch.size < totalSamples) {
                    floatScratch = FloatArray(totalSamples)
                }
                val sb = outDirectBuf.asShortBuffer()
                val inv16 = 1f / 32768f
                for (i in 0 until totalSamples) {
                    floatScratch[i] = sb.get(i).toFloat() * inv16
                }
                outFloatCount = totalSamples
            } else {
                if (writePcmScratch.size < outBytes) {
                    writePcmScratch = ByteArray(outBytes)
                }
                outDirectBuf.get(writePcmScratch, 0, outBytes)
                outPcmBytes = outBytes
            }
        }

        if (released) return false
        val written = runCatching {
            if (useFloatOutput && outFloatCount > 0) {
                track.write(floatScratch, 0, outFloatCount, AudioTrack.WRITE_BLOCKING)
            } else if (outPcmBytes > 0) {
                track.write(writePcmScratch, 0, outPcmBytes, AudioTrack.WRITE_BLOCKING)
            } else {
                0
            }
        }.getOrElse {
            if (released) return true
            -1
        }
        if (written < 0) {
            if (released) return true
            routeFailed = true
            log("[AudioSAF] ⚠️ 多声道 AudioTrack 写入异常 (err=$written)，触发熔断回落立体声")
            return false
        }
        return true
    }

    fun flush() {
        // 先暂停并清空 AudioTrack 以唤醒可能阻塞在 WRITE_BLOCKING 的音频线程，避免持锁死锁
        runCatching { track.pause() }
        runCatching { track.flush() }
        synchronized(pipelineLock) {
            if (released) return
            runCatching { safEngine.reset() }
            runCatching { eqEngine?.reset() }
            resamplePhase = 0.0
            prevL = 0f
            prevR = 0f
            hasPrevSample = false
        }
        if (startedPlayback && !released) {
            runCatching { track.play() }
        }
    }

    fun release() {
        if (released) return
        released = true
        runCatching { track.setVolume(0f) }
        runCatching { track.pause() }
        runCatching { track.flush() }
        runCatching { track.stop() }
        synchronized(pipelineLock) {
            runCatching { safEngine.release() }
            runCatching { eqEngine?.release() }
        }
        runCatching { track.release() }
    }

    private fun ensureStarted(): Boolean {
        if (startedPlayback) return !routeFailed
        if (released) return false
        startedPlayback = true
        runCatching { track.setVolume(0f) }
        if (targetBusDevice != null) {
            runCatching { track.setPreferredDevice(targetBusDevice) }
        }
        val playOk = runCatching { track.play() }.isSuccess
        if (!playOk) {
            routeFailed = true
            log("[AudioSAF] ⚠️ 多声道 AudioTrack.play() 失败，触发熔断回落立体声")
            return false
        }

        // 严格对齐领克实车多声道总线握手规程：短写静音帧待 routedDevice 切上 bus3 再开音量；
        // 若 450ms 后系统明确把 10ch 轨路由到非目标总线或写入报错，立即熔断回落 2ch bus0_media_out 防静音！
        var routedDevice: AudioDeviceInfo? = null
        var matchedTargetBus = targetBusDevice == null
        if (targetBusDevice != null) {
            val ch = targetLayout.channelCount
            val deadline = SystemClock.elapsedRealtime() + 450L
            val silenceShort = if (!useFloatOutput) ShortArray(480 * ch) else null
            val silenceFloat = if (useFloatOutput) FloatArray(480 * ch) else null
            while (SystemClock.elapsedRealtime() < deadline) {
                routedDevice = runCatching { track.routedDevice }.getOrNull()
                if (routedDevice != null && matchesDevice(routedDevice, targetBusDevice)) {
                    matchedTargetBus = true
                    break
                }
                val wr = if (silenceFloat != null) {
                    track.write(silenceFloat, 0, silenceFloat.size, AudioTrack.WRITE_BLOCKING)
                } else if (silenceShort != null) {
                    track.write(silenceShort, 0, silenceShort.size, AudioTrack.WRITE_BLOCKING)
                } else {
                    0
                }
                if (wr < 0) {
                    routeFailed = true
                    log("[AudioSAF] ⚠️ 多声道握手静音写入失败 (err=$wr)，触发熔断回落立体声")
                    return false
                }
            }
            if (!matchedTargetBus) {
                routedDevice = runCatching { track.routedDevice }.getOrNull()
                if (routedDevice != null && matchesDevice(routedDevice, targetBusDevice)) {
                    matchedTargetBus = true
                }
            }
        }

        val actual = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val rd = routedDevice ?: runCatching { track.routedDevice }.getOrNull()
            rd?.let { d -> "${d.address.ifBlank { d.productName }}(id=${d.id})" } ?: "default"
        } else {
            "default"
        }
        if (targetBusDevice != null && !matchedTargetBus) {
            val expected = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                targetBusDevice.address.ifBlank { "id=${targetBusDevice.id}" }
            } else {
                "id=${targetBusDevice.id}"
            }
            routeFailed = true
            log("[AudioSAF] ⚠️ 未能切上多声道总线 [$expected] (实测=$actual)，自动熔断回落立体声 bus0_media_out")
            return false
        }
        runCatching { track.setVolume(1.0f) }
        log("[AudioSAF] 🔊 CarPlay 媒体 SAF ${targetLayout.shortLabel} 开播 -> 实测路由=$actual")
        return true
    }

    private fun ensureInDirectCapacity(bytes: Int) {
        if (inDirectBuf.capacity() < bytes) {
            inDirectBuf = ByteBuffer.allocateDirect(bytes * 2).order(ByteOrder.LITTLE_ENDIAN)
        }
    }

    /** 将 2 声道立体声 PCM16 输入重采样至 48kHz 立体声并直接写入 [inDirectBuf]（就绪可读取），复用全部 scratch 零每包数组分配。 */
    private fun resampleToStereo48kIntoDirect(pcmBytes: ByteArray, lengthBytes: Int): Int {
        val inFrames = lengthBytes / 4
        if (inFrames <= 0) return 0

        // 已经是 48kHz 立体声：直接批量写入 DirectByteBuffer，0 临时数组分配
        if (inputSampleRate == TARGET_SAMPLE_RATE) {
            val validLen = inFrames * 4
            ensureInDirectCapacity(validLen)
            inDirectBuf.clear()
            inDirectBuf.put(pcmBytes, 0, validLen)
            inDirectBuf.flip()
            return validLen
        }

        if (resampleLeftScratch.size < inFrames) {
            resampleLeftScratch = FloatArray(inFrames)
            resampleRightScratch = FloatArray(inFrames)
        }
        val left = resampleLeftScratch
        val right = resampleRightScratch
        var offset = 0
        for (i in 0 until inFrames) {
            val l = ((pcmBytes[offset].toInt() and 0xFF) or (pcmBytes[offset + 1].toInt() shl 8)).toShort().toFloat()
            val r = ((pcmBytes[offset + 2].toInt() and 0xFF) or (pcmBytes[offset + 3].toInt() shl 8)).toShort().toFloat()
            left[i] = l
            right[i] = r
            offset += 4
        }

        val step = inputSampleRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()
        val estOutBytes = (((inFrames / step) + 4).toInt().coerceAtLeast(16)) * 4
        if (resampleOutScratch.size < estOutBytes) {
            resampleOutScratch = ByteArray(estOutBytes)
        }
        val out = resampleOutScratch
        var outFrames = 0
        var pos = resamplePhase

        while (pos < inFrames.toDouble()) {
            val idx = kotlin.math.floor(pos).toInt()
            val frac = (pos - idx).toFloat()
            val s0L = if (idx < 0) (if (hasPrevSample) prevL else left[0]) else left[idx]
            val s0R = if (idx < 0) (if (hasPrevSample) prevR else right[0]) else right[idx]
            val nextIdx = (idx + 1).coerceAtMost(inFrames - 1)
            val s1L = left[nextIdx]
            val s1R = right[nextIdx]

            val lv = (s0L + (s1L - s0L) * frac).toInt().coerceIn(-32768, 32767)
            val rv = (s0R + (s1R - s0R) * frac).toInt().coerceIn(-32768, 32767)
            val o = outFrames * 4
            if (o + 4 > out.size) break
            out[o] = (lv and 0xFF).toByte()
            out[o + 1] = ((lv ushr 8) and 0xFF).toByte()
            out[o + 2] = (rv and 0xFF).toByte()
            out[o + 3] = ((rv ushr 8) and 0xFF).toByte()
            outFrames++
            pos += step
        }

        resamplePhase = pos - inFrames.toDouble()
        prevL = left[inFrames - 1]
        prevR = right[inFrames - 1]
        hasPrevSample = true

        val validLen = outFrames * 4
        if (validLen <= 0) return 0
        ensureInDirectCapacity(validLen)
        inDirectBuf.clear()
        inDirectBuf.put(out, 0, validLen)
        inDirectBuf.flip()
        return validLen
    }

    private fun matchesDevice(actual: AudioDeviceInfo, target: AudioDeviceInfo): Boolean {
        if (actual.id == target.id) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val a = actual.address.orEmpty()
            val b = target.address.orEmpty()
            if (a.isNotBlank() && a.equals(b, ignoreCase = true)) return true
        }
        return false
    }

    companion object {
        private const val TARGET_SAMPLE_RATE = 48_000

        /**
         * 探测车机专属多声道总线并创建开源 SAF 7.1.2/多声道媒体渲染管线；
         * 非多声道设备或原生 SAF 不可用时安全返回 null，调用方无缝回落立体声。
         */
        fun createOrNull(
            context: Context,
            inputSampleRate: Int,
            spatialConfigProvider: () -> SpatialConfig,
            eqConfigProvider: () -> EqConfig = { EqConfig() },
            eqBypassProvider: () -> Boolean = { false },
            log: (String) -> Unit,
        ): CarPlaySpatialMediaSink? {
            if (!SafNativeEngine.isAvailable) {
                log("[AudioSAF] libqqcar_saf.so 不可用，CarPlay 媒体回落立体声")
                return null
            }
            val spatialCfg = spatialConfigProvider()
            // 优先复用 Application 播放引擎已完成探测的声场能力缓存，避免重复建轨探测
            val cachedReport = (context.applicationContext as? CarMusicApp)
                ?.playbackEngine
                ?.spatialCapability
                ?.value
                ?.takeIf { (it.preferredSpatialBusId ?: -1) > 0 || it.supportedLayouts.size > 1 }
            val report = cachedReport ?: runCatching {
                SpatialDeviceProbe.probe(context, manualVehicleId = spatialCfg.selectedVehicleId)
            }.getOrNull() ?: return null

            val desiredLayout = when {
                report.supportedLayouts.contains(SpatialLayout.SURROUND_7_1_2) -> SpatialLayout.SURROUND_7_1_2
                report.maxDiscreteLayout.isDiscreteMultichannel -> report.maxDiscreteLayout
                else -> SpatialLayout.OFF
            }
            if (!desiredLayout.isDiscreteMultichannel) {
                log("[AudioSAF] 当前设备未检测到多声道座舱总线，CarPlay 媒体回落立体声")
                return null
            }

            val transportLayout = report.resolveTransportLayout(desiredLayout)
            if (!transportLayout.isDiscreteMultichannel || transportLayout.channelMask == 0) {
                return null
            }

            val useFloat = report.preferredBusEncoding == AudioFormat.ENCODING_PCM_FLOAT
            val encoding = if (useFloat) AudioFormat.ENCODING_PCM_FLOAT else AudioFormat.ENCODING_PCM_16BIT
            val bytesPerSample = if (useFloat) 4 else 2
            val minBuf = runCatching {
                AudioTrack.getMinBufferSize(TARGET_SAMPLE_RATE, transportLayout.channelMask, encoding)
            }.getOrDefault(-1)
            if (minBuf <= 0) {
                log("[AudioSAF] 系统不支持 ${transportLayout.shortLabel} 通道掩码，回落立体声")
                return null
            }

            val safEngine = SafNativeEngine.createOrNull(TARGET_SAMPLE_RATE, transportLayout)
            if (safEngine == null) {
                log("[AudioSAF] SafNativeEngine 创建失败，回落立体声")
                return null
            }

            val busDevice = SpatialDeviceProbe.findAudioDeviceById(context, report.preferredSpatialBusId)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(TARGET_SAMPLE_RATE)
                .setEncoding(encoding)
                .setChannelMask(transportLayout.channelMask)
                .build()
            val frameBytes = transportLayout.channelCount * bytesPerSample
            val bufBytes = maxOf(minBuf * 2, frameBytes * 480 * 8)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(bufBytes)
                    .build()
            }.getOrNull()

            if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
                runCatching { track?.release() }
                safEngine.release()
                log("[AudioSAF] 7.1.2 AudioTrack 初始化失败，回落立体声")
                return null
            }
            // 严格遵守领克 08 建轨铁律：在创建 AudioTrack 瞬间立即定向绑定专属 bus3_system_sound_out
            if (busDevice != null) {
                val bindOk = runCatching { track.setPreferredDevice(busDevice) }.getOrDefault(false)
                log("[AudioSAF] 建轨即时绑定多声道总线 id=${busDevice.id} bind=$bindOk")
            }

            val busAddr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                busDevice?.address?.takeIf { it.isNotBlank() } ?: report.preferredSpatialBusAddress.ifBlank { "spatial-bus" }
            } else {
                "spatial-bus"
            }
            val desc = "SAF ${transportLayout.shortLabel} -> $busAddr (${if (useFloat) "FLOAT" else "PCM16"})"
            log("[AudioSAF] ✅ 已为 CarPlay 媒体建立开源全景声管线: ${inputSampleRate}Hz 2ch -> $desc")

            val eqEngine = EqNativeEngine.createOrNull(TARGET_SAMPLE_RATE, 2)
            return CarPlaySpatialMediaSink(
                inputSampleRate = inputSampleRate,
                targetLayout = transportLayout,
                useFloatOutput = useFloat,
                targetBusDevice = busDevice,
                track = track,
                safEngine = safEngine,
                eqEngine = eqEngine,
                spatialConfigProvider = spatialConfigProvider,
                eqConfigProvider = eqConfigProvider,
                eqBypassProvider = eqBypassProvider,
                log = log,
                routeDescription = desc,
            )
        }
    }
}
