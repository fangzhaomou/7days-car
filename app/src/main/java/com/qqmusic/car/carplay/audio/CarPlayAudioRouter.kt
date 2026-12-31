package com.qqmusic.car.carplay.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build

/**
 * 领克 08 (SE1000 DX11) 实车验证的 CarPlay 导航/提示音输出总线路由预设：
 * - `bus0_media_out`：主车厢立体声媒体总线；
 * - `bus1_system_sound_out`：导航 (`USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`)、通话、语音专属总线（直推主驾头枕音响）；
 * - `bus2_system_sound_out`：通知与原厂 `cp_alternate` 独立不压低提示总线；
 * - `bus3_system_sound_out`：10 声道 7.1.2 全景声专属总线（供 CarPlay 媒体音频走 SAF 7.1.2）。
 */
enum class NaviAudioRoute(
    val storageValue: String,
    val shortLabel: String,
    val description: String,
    val targetBusAddress: String,
    val audioUsage: Int,
    val contentType: Int,
) {
    HEADREST_NAVI_BUS1(
        storageValue = "headrest_bus1",
        shortLabel = "头枕导航 (bus1)",
        description = "直推领克主驾头枕导航通道 (bus1_system_sound_out)，与音乐完全分轨",
        targetBusAddress = "bus1_system_sound_out",
        audioUsage = AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
        contentType = AudioAttributes.CONTENT_TYPE_SPEECH,
    ),
    ALT_MIX_BUS2(
        storageValue = "alt_bus2",
        shortLabel = "独立混音 (bus2)",
        description = "原厂 cp_alternate 独立提示总线 (bus2_system_sound_out)",
        targetBusAddress = "bus2_system_sound_out",
        audioUsage = AudioAttributes.USAGE_NOTIFICATION,
        contentType = AudioAttributes.CONTENT_TYPE_SPEECH,
    ),
    MEDIA_MIX_BUS0(
        storageValue = "media_bus0",
        shortLabel = "媒体混音 (bus0)",
        description = "主车厢媒体混音兜底 (bus0_media_out)",
        targetBusAddress = "bus0_media_out",
        audioUsage = AudioAttributes.USAGE_MEDIA,
        contentType = AudioAttributes.CONTENT_TYPE_SPEECH,
    );

    companion object {
        fun fromStorage(raw: String?): NaviAudioRoute =
            entries.firstOrNull { it.storageValue == raw || it.name == raw } ?: HEADREST_NAVI_BUS1
    }
}

/**
 * CarPlay 导航播报与车机 QQ 音乐的共存焦点策略。
 */
enum class MusicCoexistPolicy(
    val storageValue: String,
    val shortLabel: String,
    val description: String,
) {
    PURE_MIX_NO_DUCK(
        storageValue = "pure_mix",
        shortLabel = "零打断纯混音",
        description = "不抢媒体焦点、不压低车机音乐，导航独立总线直推头枕",
    ),
    NAVI_TRANSIENT_DUCK(
        storageValue = "transient_duck",
        shortLabel = "导航轻压低",
        description = "申请临时导航 MAY_DUCK 焦点确保唤醒头枕，不暂停车机音乐",
    );

    companion object {
        fun fromStorage(raw: String?): MusicCoexistPolicy =
            entries.firstOrNull { it.storageValue == raw || it.name == raw } ?: PURE_MIX_NO_DUCK
    }
}

data class AudioRoutingConfig(
    val naviRoute: NaviAudioRoute = NaviAudioRoute.HEADREST_NAVI_BUS1,
    val musicPolicy: MusicCoexistPolicy = MusicCoexistPolicy.PURE_MIX_NO_DUCK,
    /**
     * true：`/info` 声明 MainAudio (resourceID=2) 归车机所有，不打断车机音乐，
     * 促使 iPhone 导航播报走独立 AltAudio (type=101) 头枕总线；
     * false（默认）：允许 CarPlay 媒体音频放歌即响，播放时自动暂停车机 QQ 音乐。
     */
    val keepHeadUnitMainAudio: Boolean = false,
    /**
     * true（默认）：允许 CarPlay 播放 Apple Music / 第三方 App 等媒体音乐（播放时自动暂停本机 QQ 音乐）；
     * false：车机 QQ 音乐优先，忽略 CarPlay 媒体音频（仅放行导航/提示/通话/Siri）。
     */
    val allowCarPlayMediaPlayback: Boolean = true,
    /**
     * 当 `allowCarPlayMediaPlayback = true` 时，是否将 CarPlay 媒体立体声 PCM 接入主工程
     * 开源 SAF 7.1.2 引擎（`libqqcar_saf.so`）并直通 `bus3_system_sound_out`。
     * 导航播报/通话/Siri 始终绕过 7.1.2 保留在主驾头枕 `bus1`。
     */
    val routeCarPlayMediaToSaf712: Boolean = true,
)

data class OutputBusSummary(
    val id: Int,
    val address: String,
    val type: Int,
)

class CarPlayAudioRouter(
    context: Context,
    private val log: (String) -> Unit,
) {
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var activeNaviFocusRequest: AudioFocusRequest? = null
    private var activeMediaFocusRequest: AudioFocusRequest? = null
    private val focusLock = Any()

    fun listOutputBuses(): List<OutputBusSummary> {
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.type == AudioDeviceInfo.TYPE_BUS }
            .map { dev ->
                val addr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) dev.address else ""
                OutputBusSummary(id = dev.id, address = addr, type = dev.type)
            }
            .sortedBy { it.address }
    }

    fun findBusDevice(address: String): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUS && it.address == address }
    }

    fun buildAudioAttributes(
        streamType: Int,
        audioType: String,
        config: AudioRoutingConfig,
        routeAsNaviHeadrest: Boolean = false,
    ): AudioAttributes {
        val (usage, content) = when {
            routeAsNaviHeadrest || streamType == 101 || audioType.equals("alert", ignoreCase = true) -> {
                config.naviRoute.audioUsage to config.naviRoute.contentType
            }
            audioType.equals("telephony", ignoreCase = true) -> {
                AudioAttributes.USAGE_VOICE_COMMUNICATION to AudioAttributes.CONTENT_TYPE_SPEECH
            }
            audioType.equals("speechRecognition", ignoreCase = true) -> {
                AudioAttributes.USAGE_ASSISTANT to AudioAttributes.CONTENT_TYPE_SPEECH
            }
            else -> {
                AudioAttributes.USAGE_MEDIA to AudioAttributes.CONTENT_TYPE_MUSIC
            }
        }
        return AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(content)
            .build()
    }

    fun resolvePreferredBusAddress(
        streamType: Int,
        audioType: String,
        config: AudioRoutingConfig,
        routeAsNaviHeadrest: Boolean = false,
    ): String? {
        return when {
            routeAsNaviHeadrest || streamType == 101 || audioType.equals("alert", ignoreCase = true) ->
                config.naviRoute.targetBusAddress
            audioType.equals("telephony", ignoreCase = true) ||
                audioType.equals("speechRecognition", ignoreCase = true) -> "bus1_system_sound_out"
            else -> "bus0_media_out"
        }
    }

    fun createTrack(
        streamType: Int,
        audioType: String,
        sampleRate: Int,
        channels: Int,
        config: AudioRoutingConfig,
        routeAsNaviHeadrest: Boolean = false,
    ): Pair<AudioTrack, String> {
        val attrs = buildAudioAttributes(streamType, audioType, config, routeAsNaviHeadrest)
        val chMask = if (channels <= 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(chMask)
            .build()

        val minBuf = AudioTrack.getMinBufferSize(sampleRate, chMask, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(sampleRate * channels * 2 / 25)
        val bufBytes = (minBuf * 2).coerceAtLeast(sampleRate * channels * 2 / 12)

        val builder = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(bufBytes)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }
        val track = builder.build()

        val targetBusAddr = resolvePreferredBusAddress(streamType, audioType, config, routeAsNaviHeadrest)
        var boundDesc = "usage=${attrs.usage}"
        if (targetBusAddr != null) {
            val dev = findBusDevice(targetBusAddr)
            if (dev != null) {
                val routedDev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching { track.routedDevice }.getOrNull()
                } else {
                    null
                }
                val routedAddr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    routedDev?.address
                } else {
                    null
                }
                val alreadyMatched = routedDev != null && (
                    routedDev.id == dev.id ||
                        (!routedAddr.isNullOrBlank() && routedAddr.equals(targetBusAddr, ignoreCase = true))
                    )
                val needBind = !alreadyMatched && shouldBindPreferredDevice(
                    routedBusAddress = routedAddr,
                    targetBusAddress = targetBusAddr,
                    usage = attrs.usage,
                    afterPlaybackStart = false,
                    routedDeviceKnown = routedDev != null,
                )
                boundDesc = when {
                    alreadyMatched -> "$targetBusAddr(id=${dev.id},mix-verified)"
                    needBind -> {
                        val ok = runCatching { track.setPreferredDevice(dev) }.getOrDefault(false)
                        "$targetBusAddr(id=${dev.id},fallback-bind=$ok)"
                    }
                    else -> "$targetBusAddr(id=${dev.id},mix-native)"
                }
            } else {
                boundDesc = "default(usage=${attrs.usage})"
            }
        }
        return track to boundDesc
    }

    /**
     * 首次 `AudioTrack.play()` 后核验系统实际路由设备：
     * - 若领克等车机已由系统 Audio Policy Mix 正确分轨到目标总线（如 `bus1_system_sound_out`），
     *   保持 `preferredDeviceId = 0` 不做显式绑定，避免停播时触发 `invalidateStream(AUDIO_STREAM_MUSIC)` 误杀音乐；
     * - 仅当实测路由明确偏离目标总线（如其他未配置 Mix 的车型错落到 `bus0`）时，补调一次 `setPreferredDevice` 纠偏。
     * @return 人类可读的实际输出设备描述（API < 28 或设备不可用时返回 null）。
     */
    fun ensurePreferredDeviceIfMisrouted(
        track: AudioTrack,
        streamType: Int,
        audioType: String,
        config: AudioRoutingConfig,
        routeAsNaviHeadrest: Boolean = false,
    ): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        val routedDev = runCatching { track.routedDevice }.getOrNull() ?: return null
        val routedAddr = routedDev.address.orEmpty()
        val actualLabel = "${routedAddr.ifBlank { routedDev.productName }}(id=${routedDev.id})"
        val targetBusAddr = resolvePreferredBusAddress(streamType, audioType, config, routeAsNaviHeadrest)
            ?: return actualLabel
        val targetDev = findBusDevice(targetBusAddr) ?: return actualLabel
        if (routedDev.id == targetDev.id || routedAddr.equals(targetBusAddr, ignoreCase = true)) {
            return actualLabel
        }
        val attrs = buildAudioAttributes(streamType, audioType, config, routeAsNaviHeadrest)
        if (!shouldBindPreferredDevice(
                routedBusAddress = routedAddr,
                targetBusAddress = targetBusAddr,
                usage = attrs.usage,
                afterPlaybackStart = true,
                routedDeviceKnown = true,
            )
        ) {
            return actualLabel
        }
        val ok = runCatching { track.setPreferredDevice(targetDev) }.getOrDefault(false)
        log(
            "[Audio] 检测到 type=$streamType 实际路由 [$actualLabel] 偏离目标 [$targetBusAddr]，" +
                "已执行兜底绑定(id=${targetDev.id}, ok=$ok)",
        )
        val afterDev = runCatching { track.routedDevice }.getOrNull()
        return if (afterDev != null) {
            "${afterDev.address.ifBlank { afterDev.productName }}(id=${afterDev.id})"
        } else {
            "$targetBusAddr(id=${targetDev.id},fallback-bind=$ok)"
        }
    }

    /**
     * 统一申请车机媒体音频焦点（SAF 7.1.2 `bus3` 与立体声 `bus0` 共用唯一焦点，熔断回落不断链）。
     * 当外部媒体（如用户手动点击车机 QQ 音乐或系统 FM）夺走永久焦点 (`AUDIOFOCUS_LOSS`) 时触发 [onFocusLost]。
     */
    fun acquireMediaFocus(
        streamType: Int,
        audioType: String,
        config: AudioRoutingConfig,
        onFocusLost: () -> Unit = {},
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        synchronized(focusLock) {
            if (activeMediaFocusRequest != null) return true
            val attrs = buildAudioAttributes(streamType, audioType, config, routeAsNaviHeadrest = false)
            var createdReq: AudioFocusRequest? = null
            val listener = AudioManager.OnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS) {
                    val isCurrent = synchronized(focusLock) {
                        if (activeMediaFocusRequest != null && activeMediaFocusRequest === createdReq) {
                            activeMediaFocusRequest = null
                            true
                        } else {
                            false
                        }
                    }
                    if (isCurrent) {
                        log("[Audio] 外部音源接管媒体焦点 (AUDIOFOCUS_LOSS)，CarPlay 媒体主动让出总线")
                        onFocusLost()
                    }
                }
            }
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(listener)
                .build()
            createdReq = req
            val res = runCatching { audioManager.requestAudioFocus(req) }
                .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
            return if (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                activeMediaFocusRequest = req
                log("[Audio] 已申请车机媒体音频焦点 (AUDIOFOCUS_GAIN, type=$streamType)")
                true
            } else {
                log("[Audio] ⚠️ 车机媒体焦点申请返回 res=$res (type=$streamType)")
                false
            }
        }
    }

    fun onStreamActive(
        streamType: Int,
        audioType: String,
        config: AudioRoutingConfig,
        routeAsNaviHeadrest: Boolean = false,
        onMediaFocusLost: () -> Unit = {},
    ) {
        val isNavi = routeAsNaviHeadrest || streamType == 101 || audioType.equals("alert", ignoreCase = true)
        val isVoice = audioType.equals("telephony", ignoreCase = true) ||
            audioType.equals("speechRecognition", ignoreCase = true)
        if (isNavi && config.musicPolicy == MusicCoexistPolicy.PURE_MIX_NO_DUCK) {
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val isMedia = !isNavi && !isVoice
        if (isMedia) {
            // 领克 08 (Flyme Auto / EcarxAudioPolicyManager) 要求媒体总线必须持有 USAGE_MEDIA + AUDIOFOCUS_GAIN 才会开闸出声
            acquireMediaFocus(streamType, audioType, config, onMediaFocusLost)
            return
        }
        val focusGain = if (isNavi) {
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
        } else {
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
        }
        synchronized(focusLock) {
            if (activeNaviFocusRequest != null) return
            val attrs = buildAudioAttributes(streamType, audioType, config, routeAsNaviHeadrest)
            val req = AudioFocusRequest.Builder(focusGain)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener { }
                .build()
            val res = runCatching { audioManager.requestAudioFocus(req) }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
            if (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                activeNaviFocusRequest = req
                log("[Audio] 已申请临时导航/语音焦点 (gain=$focusGain)")
            }
        }
    }

    fun onMediaStreamIdle() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        synchronized(focusLock) {
            val req = activeMediaFocusRequest ?: return
            runCatching { audioManager.abandonAudioFocusRequest(req) }
            activeMediaFocusRequest = null
            log("[Audio] CarPlay 媒体停止/静默，已释放车机媒体焦点")
        }
    }

    fun onStreamIdle() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        synchronized(focusLock) {
            activeNaviFocusRequest?.let { req ->
                runCatching { audioManager.abandonAudioFocusRequest(req) }
                activeNaviFocusRequest = null
                log("[Audio] 播报结束，已释放临时焦点")
            }
        }
    }

    fun releaseAllFocus() {
        onStreamIdle()
        onMediaStreamIdle()
    }

    companion object {
        /**
         * 判断 `(usage, targetBusAddress)` 是否已被领克 / AAOS 车机系统 `Audio Policy Mix` 原生映射：
         * - `bus1_system_sound_out`：导航 (`USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`)、通话、语音助手/Siri (`USAGE_ASSISTANT`)、闹钟等；
         * - `bus2_system_sound_out`：通知 (`USAGE_NOTIFICATION`)、系统提示 (`USAGE_ASSISTANCE_SONIFICATION`)；
         * - `bus0_media_out`：主车厢立体声媒体 (`USAGE_MEDIA`)。
         */
        fun isSystemPolicyMixNativeBusRoute(usage: Int, targetBusAddress: String?): Boolean {
            if (targetBusAddress.isNullOrBlank()) return false
            return when {
                targetBusAddress.equals("bus1_system_sound_out", ignoreCase = true) -> {
                    usage == AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE ||
                        usage == AudioAttributes.USAGE_VOICE_COMMUNICATION ||
                        usage == AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING ||
                        usage == AudioAttributes.USAGE_ALARM ||
                        usage == AudioAttributes.USAGE_ASSISTANT ||
                        usage == AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY
                }
                targetBusAddress.equals("bus2_system_sound_out", ignoreCase = true) -> {
                    usage == AudioAttributes.USAGE_NOTIFICATION ||
                        usage == AudioAttributes.USAGE_ASSISTANCE_SONIFICATION
                }
                targetBusAddress.equals("bus0_media_out", ignoreCase = true) -> {
                    usage == AudioAttributes.USAGE_MEDIA
                }
                else -> false
            }
        }

        /**
         * 判定是否需要调用 `AudioTrack.setPreferredDevice(targetBus)`：
         * - 若系统已将轨道路由到目标总线（`routedBusAddress == targetBusAddress`），绝不重复绑定；
         *   在领克 08 (EcarxAudioPolicyManager) 上，对同属 `STRATEGY_MEDIA` 的导航/Siri 轨道设置显式
         *   `preferredDeviceId` 会导致该轨道每次 `stop()` 时触发 `invalidateStream(AUDIO_STREAM_MUSIC)`，
         *   误杀 `bus3` 上正在播放的 QQ 音乐 7.1.2 全景声轨造成 0.3~0.5s 断音。
         * - 建轨瞬间（`afterPlaybackStart = false`）若 `routedDevice` 尚未就绪（Android 在首次 `play()` 前常返回 null），
         *   对于已被系统 `Audio Policy Mix` 原生映射的 `(usage, targetBus)` 组合暂不强绑，
         *   交由首次 `play()` 后通过 [ensurePreferredDeviceIfMisrouted] 按实测 `routedDevice` 二次核验兜底。
         */
        fun shouldBindPreferredDevice(
            routedBusAddress: String?,
            targetBusAddress: String?,
            usage: Int,
            afterPlaybackStart: Boolean,
            routedDeviceKnown: Boolean = !routedBusAddress.isNullOrBlank(),
        ): Boolean {
            if (targetBusAddress.isNullOrBlank()) return false
            if (!routedBusAddress.isNullOrBlank()) {
                return !routedBusAddress.equals(targetBusAddress, ignoreCase = true)
            }
            return if (afterPlaybackStart) {
                routedDeviceKnown
            } else {
                !isSystemPolicyMixNativeBusRoute(usage, targetBusAddress)
            }
        }
    }
}
