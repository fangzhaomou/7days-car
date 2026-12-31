package com.qqmusic.car.spatial

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * 车机多声道逐扬声器点测与全车轮巡测试工具（对标吉听实车点测协议）：
 * 1. 自动按目标总线真实上报的 PCM 掩码选择物理传输布局（如 26 款 BUS21_DOLBY 仅支持 7.1.4 时，5.1/7.1 自动零填充进 7.1.4 流）；
 * 2. 严格按「静音建轨 → 申请 AUDIOFOCUS_GAIN_TRANSIENT 焦点 → setPreferredDevice → play → 写静音帧等待 routedDevice 真正切上目标总线 → 开音量写测试音」执行；
 * 3. 如实回显实际路由设备（AudioTrack.routedDevice）、物理传输掩码（0x...）与编码格式，绝不伪造总线命中提示。
 */
object ChannelTestPlayer {

    private const val SAMPLE_RATE = 48_000
    private const val CHUNK_FRAMES = 480 // 10ms @ 48kHz，与吉听实车点测一致
    private const val ROUTE_WAIT_TIMEOUT_MS = 1_200L

    suspend fun playSingleChannel(
        context: Context,
        layout: SpatialLayout,
        speakerIndex: Int,
        capability: SpatialCapabilityReport,
        durationMs: Int = 950,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (layout.channelCount <= 0 || layout.channelMask == 0 || speakerIndex !in layout.speakers.indices) {
            return@withContext Result.failure(IllegalArgumentException("无效测试布局或声道"))
        }

        val speaker = layout.speakers[speakerIndex]
        val transportLayout = if (layout.isDiscreteMultichannel) {
            capability.resolveTransportLayout(layout)
        } else {
            layout
        }
        val transportSpeakerIdx = transportLayout.speakers.indexOf(speaker)
        val effectiveLayout = if (transportSpeakerIdx >= 0) transportLayout else layout
        val effectiveSpeakerIdx = if (transportSpeakerIdx >= 0) transportSpeakerIdx else speakerIndex

        val chCount = effectiveLayout.channelCount
        val totalFrames = (SAMPLE_RATE * durationMs) / 1000
        val useFloat = capability.preferredBusEncoding == AudioFormat.ENCODING_PCM_FLOAT &&
            effectiveLayout.isDiscreteMultichannel
        val encoding = if (useFloat) AudioFormat.ENCODING_PCM_FLOAT else AudioFormat.ENCODING_PCM_16BIT
        val bytesPerSample = if (useFloat) 4 else 2

        val bindTarget: AudioDeviceInfo? = if (effectiveLayout.isDiscreteMultichannel) {
            SpatialDeviceProbe.findAudioDeviceById(context, capability.preferredSpatialBusId)
        } else {
            null
        }

        val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        runCatching {
            val minBuf = runCatching {
                AudioTrack.getMinBufferSize(SAMPLE_RATE, effectiveLayout.channelMask, encoding)
            }.getOrDefault(-1)
            if (minBuf <= 0) {
                val maskHex = "0x${effectiveLayout.channelMask.toString(16)}"
                throw IllegalStateException("系统不支持 ${effectiveLayout.shortLabel}($maskHex) 通道掩码 (minBuf=$minBuf)")
            }
            val frameBytes = chCount * bytesPerSample
            val bufferBytes = maxOf(minBuf, frameBytes * CHUNK_FRAMES * 4)

            val format = AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setEncoding(encoding)
                .setChannelMask(effectiveLayout.channelMask)
                .build()
            val track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(bufferBytes)
                .build()

            if (track.state != AudioTrack.STATE_INITIALIZED) {
                track.release()
                val maskHex = "0x${effectiveLayout.channelMask.toString(16)}"
                throw IllegalStateException("AudioTrack 初始化失败（${effectiveLayout.shortLabel} $maskHex，state=${track.state}）")
            }

            var focusRequest: AudioFocusRequest? = null
            var focusGranted = false
            val routedRef = AtomicReference<AudioDeviceInfo?>(null)
            val mainHandler = Handler(Looper.getMainLooper())
            val routingListener = AudioRouting.OnRoutingChangedListener { routing ->
                runCatching { routedRef.set(routing?.routedDevice) }
            }

            try {
                // 1. 先静音再挂载路由监听与申请临时媒体音频焦点（CarAudioService 依赖焦点激活并解静音车机总线）
                track.setVolume(0.0f)
                track.addOnRoutingChangedListener(routingListener, mainHandler)

                if (audioManager != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                            .setAudioAttributes(attrs)
                            .setWillPauseWhenDucked(true)
                            .setOnAudioFocusChangeListener({ /* transient test */ }, mainHandler)
                            .build()
                        focusRequest = req
                        focusGranted = audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                    } else {
                        @Suppress("DEPRECATION")
                        focusGranted = audioManager.requestAudioFocus(
                            null,
                            AudioManager.STREAM_MUSIC,
                            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
                        ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                    }
                }

                // 2. 绑定目标专属总线并启动播放
                val prefAccepted = if (bindTarget != null) {
                    runCatching { track.setPreferredDevice(bindTarget) }.getOrDefault(false)
                } else {
                    true
                }
                track.play()

                // 3. 若指定了车机专属总线，写入少量静音帧并等待真实 routedDevice 切换完成（最多 1.2s）
                var routeMatched = bindTarget == null
                if (bindTarget != null) {
                    val waitStart = SystemClock.elapsedRealtime()
                    val silenceShorts = if (useFloat) null else ShortArray(CHUNK_FRAMES * chCount)
                    val silenceFloats = if (useFloat) FloatArray(CHUNK_FRAMES * chCount) else null
                    while (coroutineContext.isActive) {
                        val actual = runCatching { track.routedDevice }.getOrNull() ?: routedRef.get()
                        if (actual != null) {
                            routedRef.set(actual)
                            if (matchesTargetDevice(actual, bindTarget)) {
                                routeMatched = true
                                break
                            }
                        }
                        if (SystemClock.elapsedRealtime() - waitStart >= ROUTE_WAIT_TIMEOUT_MS) {
                            break
                        }
                        if (silenceFloats != null) {
                            val w = track.write(silenceFloats, 0, silenceFloats.size, AudioTrack.WRITE_BLOCKING)
                            if (w < 0) break
                        } else if (silenceShorts != null) {
                            val w = track.write(silenceShorts, 0, silenceShorts.size, AudioTrack.WRITE_BLOCKING)
                            if (w < 0) break
                        }
                    }
                }

                // 4. 恢复全音量并向单一物理扬声器声道写出测试音
                val startHead = runCatching { track.playbackHeadPosition.toLong() and 0xFFFFFFFFL }.getOrDefault(0L)
                track.setVolume(1.0f)
                var writtenFrames = 0L

                if (useFloat) {
                    val pcm = generateTestPcmFloat(chCount, effectiveSpeakerIdx, speaker.isLfe, totalFrames)
                    var offset = 0
                    val chunkSamples = CHUNK_FRAMES * chCount
                    while (offset < pcm.size && coroutineContext.isActive) {
                        val count = minOf(chunkSamples, pcm.size - offset)
                        val written = track.write(pcm, offset, count, AudioTrack.WRITE_BLOCKING)
                        if (written < 0) throw IllegalStateException("AudioTrack 写入失败 ($written)")
                        offset += written
                        writtenFrames += (written / chCount)
                    }
                    if (coroutineContext.isActive) {
                        val tail = FloatArray(CHUNK_FRAMES * 4 * chCount)
                        val tw = track.write(tail, 0, tail.size, AudioTrack.WRITE_BLOCKING)
                        if (tw > 0) writtenFrames += (tw / chCount)
                    }
                } else {
                    val pcm = generateTestPcm16(chCount, effectiveSpeakerIdx, speaker.isLfe, totalFrames)
                    var offset = 0
                    val chunkSamples = CHUNK_FRAMES * chCount
                    while (offset < pcm.size && coroutineContext.isActive) {
                        val count = minOf(chunkSamples, pcm.size - offset)
                        val written = track.write(pcm, offset, count, AudioTrack.WRITE_BLOCKING)
                        if (written < 0) throw IllegalStateException("AudioTrack 写入失败 ($written)")
                        offset += written
                        writtenFrames += (written / chCount)
                    }
                    if (coroutineContext.isActive) {
                        val tail = ShortArray(CHUNK_FRAMES * 4 * chCount)
                        val tw = track.write(tail, 0, tail.size, AudioTrack.WRITE_BLOCKING)
                        if (tw > 0) writtenFrames += (tw / chCount)
                    }
                }

                // 5. 等待硬件缓冲播完有效测试音再平滑静音释放
                val drainDeadline = SystemClock.elapsedRealtime() + 650L
                while (coroutineContext.isActive && SystemClock.elapsedRealtime() < drainDeadline) {
                    val curHead = runCatching { track.playbackHeadPosition.toLong() and 0xFFFFFFFFL }.getOrDefault(startHead)
                    if (curHead - startHead >= totalFrames) break
                    Thread.sleep(10L)
                }

                val actualDevice = runCatching { track.routedDevice }.getOrNull() ?: routedRef.get()
                val actualAddr = deviceReadableLabel(actualDevice)
                val targetAddr = deviceReadableLabel(bindTarget)
                val maskHex = "0x${effectiveLayout.channelMask.toString(16)}"
                val encTag = if (useFloat) "FLOAT" else "PCM16"
                val layoutTag = if (effectiveLayout == layout) {
                    "${effectiveLayout.shortLabel}($maskHex/$encTag)"
                } else {
                    "${layout.shortLabel}→${effectiveLayout.shortLabel}($maskHex/$encTag)"
                }

                when {
                    bindTarget != null && routeMatched ->
                        "已向 $layoutTag · ${speaker.label}(${speaker.code}) 独立输出 · 实测路由[$actualAddr]"
                    bindTarget != null -> {
                        val extra = buildString {
                            if (!prefAccepted) append("setPreferredDevice被拒/")
                            if (!focusGranted) append("未获音频焦点/")
                        }
                        "⚠ ${speaker.label}(${speaker.code}) 未切上目标总线[$targetAddr]（实际路由[$actualAddr] · ${extra}$layoutTag）"
                    }
                    actualAddr.isNotBlank() ->
                        "已向 $layoutTag · ${speaker.label}(${speaker.code}) 独立输出 · 路由[$actualAddr]"
                    else ->
                        "已向 $layoutTag · ${speaker.label}(${speaker.code}) 独立输出测试音"
                }
            } finally {
                runCatching { track.setVolume(0.0f) }
                runCatching { track.pause() }
                runCatching { track.flush() }
                runCatching { track.stop() }
                runCatching { track.removeOnRoutingChangedListener(routingListener) }
                if (audioManager != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        focusRequest?.let { req -> runCatching { audioManager.abandonAudioFocusRequest(req) } }
                    } else {
                        @Suppress("DEPRECATION")
                        runCatching { audioManager.abandonAudioFocus(null) }
                    }
                }
                runCatching { track.release() }
            }
        }
    }

    private fun matchesTargetDevice(actual: AudioDeviceInfo, target: AudioDeviceInfo): Boolean {
        if (actual.id == target.id && actual.type == target.type) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return actual.address == target.address
            }
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            actual.type == target.type &&
            !target.address.isNullOrBlank() &&
            actual.address.equals(target.address, ignoreCase = true)
        ) {
            return true
        }
        return false
    }

    private fun deviceReadableLabel(dev: AudioDeviceInfo?): String {
        if (dev == null) return "未回报"
        val addr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) dev.address.orEmpty() else ""
        return if (addr.isNotBlank()) addr else "${dev.productName}(type=${dev.type})"
    }

    /** 生成清晰温润、车载环境下也易辨识的单声道测试波形（范围 [-0.88, +0.88]）。 */
    private fun generateMonoWaveform(isLfe: Boolean, totalFrames: Int): FloatArray {
        val mono = FloatArray(totalFrames)
        val fadeSamples = (SAMPLE_RATE * 0.035).toInt().coerceAtLeast(1)
        // Paul Kellet 近似粉红噪声滤波器状态
        var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
        val rng = Random(42)

        for (i in 0 until totalFrames) {
            val env = when {
                i < fadeSamples -> i.toDouble() / fadeSamples
                i > totalFrames - fadeSamples -> (totalFrames - i).toDouble() / fadeSamples
                else -> 1.0
            }

            val sample = if (isLfe) {
                // 低音炮：55 Hz + 75 Hz 饱满低频脉冲
                val t = i.toDouble() / SAMPLE_RATE
                val pulse = 0.55 + 0.45 * sin(2.0 * PI * 3.0 * t)
                (0.58 * sin(2.0 * PI * 55.0 * t) + 0.36 * sin(2.0 * PI * 75.0 * t)) * pulse * env * 0.80
            } else {
                // 全频/顶置喇叭：清晰带限粉红噪声 + 悦耳双音提示音（523 Hz -> 659 Hz）
                val white = rng.nextDouble(-1.0, 1.0)
                b0 = 0.99886 * b0 + white * 0.0555179
                b1 = 0.99332 * b1 + white * 0.0750759
                b2 = 0.96900 * b2 + white * 0.1538520
                b3 = 0.86650 * b3 + white * 0.3104856
                b4 = 0.55000 * b4 + white * 0.5329522
                b5 = -0.7616 * b5 - white * 0.0168980
                val pink = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362) * 0.15
                b6 = white * 0.115926

                val t = i.toDouble() / SAMPLE_RATE
                val chime = when {
                    t < 0.18 -> 0.38 * sin(2.0 * PI * 523.25 * t) * (1.0 - t / 0.18)
                    t < 0.38 -> {
                        val dt = t - 0.18
                        0.36 * sin(2.0 * PI * 659.25 * dt) * (1.0 - dt / 0.20)
                    }
                    else -> 0.0
                }
                (pink + chime) * env
            }

            mono[i] = sample.coerceIn(-0.88, 0.88).toFloat()
        }
        return mono
    }

    private fun generateTestPcm16(
        channelCount: Int,
        targetChannel: Int,
        isLfe: Boolean,
        totalFrames: Int,
    ): ShortArray {
        val mono = generateMonoWaveform(isLfe, totalFrames)
        val out = ShortArray(totalFrames * channelCount)
        for (i in 0 until totalFrames) {
            out[i * channelCount + targetChannel] = (mono[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    private fun generateTestPcmFloat(
        channelCount: Int,
        targetChannel: Int,
        isLfe: Boolean,
        totalFrames: Int,
    ): FloatArray {
        val mono = generateMonoWaveform(isLfe, totalFrames)
        val out = FloatArray(totalFrames * channelCount)
        for (i in 0 until totalFrames) {
            out[i * channelCount + targetChannel] = mono[i]
        }
        return out
    }
}
