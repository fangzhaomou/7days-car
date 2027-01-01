package com.qqmusic.car.carplay

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.view.Surface
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import com.qqmusic.car.CarMusicApp
import com.qqmusic.car.carplay.audio.AudioStats
import com.qqmusic.car.carplay.audio.CarPlayAudioStreamManager
import com.qqmusic.car.carplay.audio.CarPlayNowPlayingDelta
import com.qqmusic.car.carplay.audio.CarPlayNowPlayingState
import com.qqmusic.car.carplay.audio.CarPlayPlaybackStatus
import com.qqmusic.car.carplay.audio.MusicCoexistPolicy
import com.qqmusic.car.carplay.audio.NaviAudioRoute
import com.qqmusic.car.carplay.audio.pickCarPlayFallbackCoverUrl
import com.qqmusic.car.carplay.crypto.CarPlayCrypto
import com.qqmusic.car.carplay.crypto.PairingPeerStore
import com.qqmusic.car.carplay.hid.CarPlayHidTouch
import com.qqmusic.car.carplay.hid.CarPlayMediaKey
import com.qqmusic.car.carplay.iap2.BondedPhone
import com.qqmusic.car.carplay.iap2.CarPlayIap2OverWifiSession
import com.qqmusic.car.carplay.iap2.Iap2BluetoothEngine
import com.qqmusic.car.carplay.iap2.Iap2Stage
import com.qqmusic.car.carplay.mfi.MfiCoprocessor
import com.qqmusic.car.carplay.mfi.MfiProbeInfo
import com.qqmusic.car.carplay.navi.CarPlayHudSnapshot
import com.qqmusic.car.carplay.navi.CarPlayLaneGuidanceUpdate
import com.qqmusic.car.carplay.navi.CarPlayManeuverUpdate
import com.qqmusic.car.carplay.navi.CarPlayNavigationStateAssembler
import com.qqmusic.car.carplay.navi.CarPlayRouteGuidanceUpdate
import com.qqmusic.car.carplay.navi.CarPlayTbtMapper
import com.qqmusic.car.carplay.navi.ClusterDisplayInfo
import com.qqmusic.car.carplay.navi.ClusterDisplayTarget
import com.qqmusic.car.carplay.navi.ClusterMapUrlMode
import com.qqmusic.car.carplay.navi.HudNaviCardStyle
import com.qqmusic.car.carplay.navi.LynkClusterMapController
import com.qqmusic.car.carplay.navi.LynkHudBridgeClient
import com.qqmusic.car.carplay.navi.SerialConflatedWorker
import com.qqmusic.car.carplay.rtsp.CarPlayInfoBuilder
import com.qqmusic.car.carplay.rtsp.CarPlayRtspServer
import com.qqmusic.car.carplay.rtsp.DisplayPreset
import com.qqmusic.car.carplay.rtsp.RtspHitSummary
import com.qqmusic.car.carplay.rtsp.RtspSessionState
import com.qqmusic.car.carplay.shell.CarPlayShellHelper
import com.qqmusic.car.carplay.video.CarPlayVideoDecoder
import com.qqmusic.car.carplay.video.VideoStats
import com.qqmusic.car.carplay.wifi.CarPlayMdnsAdvertiser
import com.qqmusic.car.carplay.wifi.SoftApController
import com.qqmusic.car.carplay.wifi.SoftApInfo
import com.qqmusic.car.player.CarMusicService
import com.qqmusic.car.spatial.EqConfig
import com.qqmusic.car.spatial.SpatialConfig
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

enum class EmbeddedCarPlayConnectionStage(val title: String, val subtitle: String, val stepIndex: Int) {
    NOT_CONFIGURED("尚未完成 CarPlay 配置", "请先前往设置关闭原生 CarPlay 并开启无线接收端", 0),
    DISCONNECTED("已断开 CarPlay 连接", "已停止当前连接并暂停自动回连，可随时重新连接或切换设备", 0),
    IDLE("无线 CarPlay 待命", "点击「重新连接」或「切换设备」即可开始连接", 0),
    PREPARING("正在初始化无线通道…", "正在校验板载 MFi 3.0 并拉起 5GHz 专用热点", 1),
    SWITCHING("正在切换连接设备…", "已断开原设备，正在呼叫目标 iPhone 建立无线连接", 2),
    WAITING_PHONE("正在等待 iPhone 连接", "请保持 iPhone 蓝牙与 Wi-Fi 开启，靠近即可自动接入", 2),
    HANDSHAKING("正在与 iPhone 建立安全连接…", "已完成蓝牙寻机，正在进行 MFi 3.0 与加密握手", 3),
    CONNECTED("CarPlay 已连接", "画面与头枕导航音频通道已就绪", 4),
    ERROR("无线通道启动受阻", "请检查蓝牙状态、系统权限或前往设置重新检测", 1),
}

@Immutable
data class EmbeddedCarPlayReadiness(
    val isReady: Boolean = false,
    val mfiReady: Boolean = false,
    val oemConflictCleared: Boolean = false,
    val masterSwitchEnabled: Boolean = false,
    val missingReasons: List<String> = emptyList(),
)

/**
 * 纯函数：根据配置总开关、原生 CarPlay 状态与板载 MFi 3.0 硬件探针判定是否「配置通过」。
 * 仅当配置通过时，车机桌面地图区才启用内嵌无线 CarPlay 切换与自动守候。
 */
fun evaluateEmbeddedCarPlayReadiness(
    masterEnabled: Boolean,
    mfiReady: Boolean,
    oemCarPlayInstalled: Boolean,
    oemCarPlayEnabled: Boolean?,
): EmbeddedCarPlayReadiness {
    val oemCleared = !oemCarPlayInstalled || oemCarPlayEnabled == false
    val missing = buildList {
        if (!mfiReady) add("未检测到领克主板正版 MFi 3.0 芯片")
        if (!oemCleared) add("需先关闭领克原生 CarPlay (com.ecarx.carplay)")
        if (!masterEnabled) add("需开启「启用内嵌无线 CarPlay」总开关")
    }
    return EmbeddedCarPlayReadiness(
        isReady = masterEnabled && mfiReady && oemCleared,
        mfiReady = mfiReady,
        oemConflictCleared = oemCleared,
        masterSwitchEnabled = masterEnabled,
        missingReasons = missing,
    )
}

@Immutable
data class EmbeddedCarPlayUiState(
    val config: EmbeddedCarPlayConfig = EmbeddedCarPlayConfig(),
    val configLoaded: Boolean = false,
    val userId: Int = 11,
    val environmentProbed: Boolean = false,
    val mfiInfo: MfiProbeInfo? = null,
    val mfiReady: Boolean = false,
    val oemCarPlayInstalled: Boolean = false,
    val oemCarPlayEnabled: Boolean? = null,
    val oemCarPlayRunning: Boolean = false,
    val micPermissionGranted: Boolean = false,
    val btEnabled: Boolean = false,
    val bondedPhones: List<BondedPhone> = emptyList(),
    val serviceRunning: Boolean = false,
    val softApInfo: SoftApInfo? = null,
    val mdnsActive: Boolean = false,
    val iap2Stage: Iap2Stage = Iap2Stage.IDLE,
    val rtspHits: RtspHitSummary = RtspHitSummary(),
    val rtspSession: RtspSessionState = RtspSessionState(),
    val videoStats: VideoStats = VideoStats(),
    val audioStats: AudioStats = AudioStats(),
    val connectedDeviceMac: String = "",
    val connectedDeviceName: String = "",
    val switchingToDeviceName: String = "",
    val userDisconnected: Boolean = false,
    val lastError: String = "",
    val actionFeedback: String = "",
    val busy: Boolean = false,
    val hudBridgeReady: Boolean = false,
    val hudNaviSummary: String = "",
    val hudPushStatusText: String = "",
    val clusterVideoStats: VideoStats = VideoStats(),
    val clusterDisplayList: List<ClusterDisplayInfo> = emptyList(),
    val clusterMapActive: Boolean = false,
    val clusterMapStatus: String = "",
    val logs: List<String> = emptyList(),
) {
    val readiness: EmbeddedCarPlayReadiness
        get() = evaluateEmbeddedCarPlayReadiness(
            masterEnabled = config.enabled,
            mfiReady = mfiReady,
            oemCarPlayInstalled = oemCarPlayInstalled,
            oemCarPlayEnabled = oemCarPlayEnabled,
        )

    /** 严格定义：配置通过后，地图区才开放内嵌无线 CarPlay 能力。 */
    val isConfiguredReady: Boolean
        get() = readiness.isReady

    /** 三态判定：仅当配置已加载完成，且（总开关关闭或硬件环境探测已结束）时，才明确得出最终可用/不可用结论。 */
    val isReadinessDetermined: Boolean
        get() = configLoaded && (!config.enabled || environmentProbed)

    /** 严格定义：确认 CarPlay 真正连接成功（加密控制面在线且视频流 110 已建好或已出帧）。 */
    val isCarPlayConnected: Boolean
        get() = serviceRunning && rtspSession.controlConnected &&
            (rtspSession.videoStreamReady || videoStats.totalFrames > 0L)

    val connectionStage: EmbeddedCarPlayConnectionStage
        get() = when {
            !isConfiguredReady -> EmbeddedCarPlayConnectionStage.NOT_CONFIGURED
            isCarPlayConnected -> EmbeddedCarPlayConnectionStage.CONNECTED
            lastError.isNotBlank() && !serviceRunning -> EmbeddedCarPlayConnectionStage.ERROR
            userDisconnected && !serviceRunning -> EmbeddedCarPlayConnectionStage.DISCONNECTED
            !serviceRunning -> EmbeddedCarPlayConnectionStage.IDLE
            softApInfo == null -> EmbeddedCarPlayConnectionStage.PREPARING
            rtspSession.controlConnected ||
                iap2Stage == Iap2Stage.DETECT_SYN ||
                iap2Stage == Iap2Stage.IDENTIFIED ||
                iap2Stage == Iap2Stage.MFI_AUTHED ||
                iap2Stage == Iap2Stage.WIFI_HANDOFF_SENT -> EmbeddedCarPlayConnectionStage.HANDSHAKING
            switchingToDeviceName.isNotBlank() -> EmbeddedCarPlayConnectionStage.SWITCHING
            else -> EmbeddedCarPlayConnectionStage.WAITING_PHONE
        }
}

/**
 * 全局内嵌无线 CarPlay 运行时中枢单例：
 * - 零侵入设计：总开关关闭时绝不启动任何后台线程、热点或蓝牙监听；
 * - 统一管理板载 MFi 3.0 校验、领克原生 CarPlay (`com.ecarx.carplay`) 可逆启停、
 *   5GHz SoftAP + mDNS + Bluetooth iAP2 + RTSP 7000 + MediaCodec 硬解 + USB HID 触控
 *   + 头枕导航音频 (`bus1`) + CarPlay 媒体开源 SAF 7.1.2 全景声 (`bus3`)。
 */
object EmbeddedCarPlayManager {
    private const val TAG = "EmbeddedCarPlay"
    private const val RTSP_PORT = 7000
    private const val CRYPTO_PREFS = "qqmusic_car_embedded_carplay_crypto"
    private const val KEY_PI = "pairing_uuid"
    private const val KEY_ED25519_SEED = "ed25519_seed"
    private const val KEY_PEER_PREFIX = "peer_pk_"
    private const val MAX_CACHED_ARTWORKS = 4

    private val coroutineErrorHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Uncaught coroutine exception in EmbeddedCarPlayManager", throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + coroutineErrorHandler)
    private val mainHandler = Handler(Looper.getMainLooper())
    /** 线程安全的日期格式化器（修复原共享 SimpleDateFormat 多线程并发崩毁问题）。 */
    private val timeFmtLocal = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
    }

    private val _state = MutableStateFlow(EmbeddedCarPlayUiState())
    val state: StateFlow<EmbeddedCarPlayUiState> = _state.asStateFlow()

    private val _nowPlaying = MutableStateFlow(CarPlayNowPlayingState())
    /** 无线 CarPlay 当前播放歌曲元数据、进度锚点、高清封面与音源接管态。 */
    val nowPlaying: StateFlow<CarPlayNowPlayingState> = _nowPlaying.asStateFlow()

    private val _hudNavi = MutableStateFlow(CarPlayHudSnapshot())
    /** 无线 CarPlay 导航指引快照（同步推送至领克 08 AR-HUD 与 12.3" 液晶仪表）。 */
    val hudNavi: StateFlow<CarPlayHudSnapshot> = _hudNavi.asStateFlow()

    private val naviAssembler = CarPlayNavigationStateAssembler()
    private sealed interface PendingHudWork {
        data class Push(
            val snapshot: CarPlayHudSnapshot,
            val summary: String,
            val pushEpoch: Long,
            val cancelEpoch: Long,
        ) : PendingHudWork

        data class Clear(
            val reason: String,
        ) : PendingHudWork
    }

    @Volatile
    private var hudBridge: LynkHudBridgeClient? = null
    @Volatile
    private var hudDemoJob: Job? = null
    @Volatile
    private var hudHeartbeatJob: Job? = null
    @Volatile
    private var clusterMapDemoJob: Job? = null
    @Volatile
    private var clusterKeyFrameGuardJob: Job? = null
    @Volatile
    private var lastHudLogKey: String = ""
    @Volatile
    private var lastHudRgLaneLogKey: String = ""
    private val hudDesiredEpoch = AtomicLong(0L)
    private val hudSessionCancelEpoch = AtomicLong(0L)
    private val activeRtspSessionId = AtomicLong(0L)
    private val clusterDesiredEpoch = AtomicLong(0L)
    private val clusterVhalEnabledForStream = AtomicBoolean(false)
    private val clusterSurfaceLock = Any()
    private var currentClusterSurface: Surface? = null

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val hudPushScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1) + coroutineErrorHandler)

    private val hudWorkWorker = SerialConflatedWorker<PendingHudWork>(hudPushScope) { work ->
        executeHudWork(work)
    }

    private data class CachedCarPlayArtwork(
        val fileUri: String,
        val bytes: ByteArray,
        val revision: Long,
    )

    private val latestArtworkBytesRef = AtomicReference<ByteArray?>(null)
    private val artworkRevisionSeq = AtomicLong(0L)
    private val artworkCacheLock = Any()
    private val recentArtworksByTransferId = LinkedHashMap<Int, CachedCarPlayArtwork>()
    private val sourceYieldCooldownUntilMs = AtomicLong(0L)
    private val iap2StartRequested = AtomicBoolean(false)
    private val btAudioAvoidedForSession = AtomicBoolean(false)
    @Volatile
    private var iap2StartRetryJob: Job? = null
    @Volatile
    private var fallbackArtworkJob: Job? = null
    @Volatile
    private var fallbackArtworkLookupKey: String = ""

    /** 供系统 MediaSession 零磁盘 I/O 读取最新 CarPlay 高清专辑封面字节。 */
    fun latestArtworkBytes(): ByteArray? = latestArtworkBytesRef.get()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val iap2WifiScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1) + coroutineErrorHandler)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val mediaKeyScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1) + coroutineErrorHandler)

    @Volatile
    private var contextAttached = false

    @Volatile
    private var stackInitialized = false

    private val stackBusyFlag = AtomicBoolean(false)
    private val stackInitLock = Any()

    private lateinit var appContext: Context
    private lateinit var pairingUuid: String
    private lateinit var ed25519Seed32: ByteArray
    private lateinit var softAp: SoftApController
    private lateinit var mdns: CarPlayMdnsAdvertiser
    private lateinit var videoDecoder: CarPlayVideoDecoder
    private lateinit var clusterVideoDecoder: CarPlayVideoDecoder
    private lateinit var clusterMapController: LynkClusterMapController
    private lateinit var audioManager: CarPlayAudioStreamManager
    private lateinit var iap2: Iap2BluetoothEngine
    private lateinit var iap2WifiSession: CarPlayIap2OverWifiSession
    private lateinit var rtsp: CarPlayRtspServer

    @Volatile
    private var nightModeForCarPlay: Boolean = true

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val surfaceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1) + coroutineErrorHandler)
    private val surfaceLock = Any()

    @Volatile
    private var currentSurface: Surface? = null

    private val softApLock = Any()

    /**
     * 极轻冷启注册（主线程 0 磁盘 I/O、0 BouncyCastle 加载、0 NsdManager/AudioManager IPC）：
     * - 仅异步读取配置；若未开启 CarPlay（默认关闭），全生命周期零子系统对象与线程创建；
     * - 仅当配置已开启或用户主动进入 CarPlay 设置/操作时，在后台按需懒初始化完整无线协议栈。
     */
    fun init(context: Context) {
        if (contextAttached) return
        synchronized(this) {
            if (contextAttached) return
            appContext = context.applicationContext
            contextAttached = true
        }
        scope.launch {
            val savedConfig = EmbeddedCarPlayPrefs.load(appContext)
            // 冷启同步根据当前应用色彩偏好与系统日夜模式初始化 nightModeForCarPlay，避免早于首帧握手时误报夜间模式
            nightModeForCarPlay = resolveInitialNightMode(appContext)
            _state.update {
                it.copy(
                    config = savedConfig,
                    configLoaded = true,
                    userId = CarPlayShellHelper.currentUserId(),
                    micPermissionGranted = hasMicPermission(),
                )
            }
            if (savedConfig.enabled) {
                ensureStackInitialized()
                refreshEnvironment(probeMfi = true)
            }
        }
    }

    /** 懒初始化 CarPlay 完整协议栈（应在 IO 线程按需触发，未开启 CarPlay 时绝不执行）。 */
    private fun ensureStackInitialized(): Boolean {
        if (stackInitialized) return true
        if (!contextAttached) return false
        synchronized(stackInitLock) {
            if (stackInitialized) return true
            val cryptoPrefs = appContext.getSharedPreferences(CRYPTO_PREFS, Context.MODE_PRIVATE)
            pairingUuid = cryptoPrefs.getString(KEY_PI, null) ?: UUID.randomUUID().toString().also {
                cryptoPrefs.edit().putString(KEY_PI, it).apply()
            }
            ed25519Seed32 = run {
                val saved = cryptoPrefs.getString(KEY_ED25519_SEED, null)
                if (saved != null) {
                    Base64.decode(saved, Base64.NO_WRAP)
                } else {
                    CarPlayCrypto.generateEd25519Seed().also { seed ->
                        cryptoPrefs.edit().putString(KEY_ED25519_SEED, Base64.encodeToString(seed, Base64.NO_WRAP)).apply()
                    }
                }
            }
            val peerStore = object : PairingPeerStore {
                override fun savePeerPublicKey(peerId: String, ed25519Pub32: ByteArray) {
                    cryptoPrefs.edit()
                        .putString("$KEY_PEER_PREFIX$peerId", Base64.encodeToString(ed25519Pub32, Base64.NO_WRAP))
                        .apply()
                }

                override fun getPeerPublicKey(peerId: String): ByteArray? {
                    val encoded = cryptoPrefs.getString("$KEY_PEER_PREFIX$peerId", null) ?: return null
                    return runCatching { Base64.decode(encoded, Base64.NO_WRAP) }.getOrNull()
                }
            }

            softAp = SoftApController(appContext, ::appendLog)
            mdns = CarPlayMdnsAdvertiser(appContext, ::appendLog)
            videoDecoder = CarPlayVideoDecoder(
                log = ::appendLog,
                onStats = { stats -> _state.update { it.copy(videoStats = stats) } },
                onRequestKeyFrame = { sendForceKeyFrame() },
            )
            clusterVideoDecoder = CarPlayVideoDecoder(
                log = ::appendLog,
                onStats = { stats ->
                    _state.update { it.copy(clusterVideoStats = stats) }
                    // 仅当第二路硬解器真正解出首帧并渲染到仪表 Surface 时，才向领克 VHAL 申请切入仪表地图图层，杜绝黑屏占位！
                    if (stats.totalFrames > 0L &&
                        _state.value.config.experimentalClusterMapEnabled &&
                        _state.value.rtspSession.altVideoStreamReady &&
                        _state.value.clusterMapActive &&
                        clusterVhalEnabledForStream.compareAndSet(false, true)
                    ) {
                        val epoch = clusterDesiredEpoch.get()
                        hudPushScope.launch {
                            val bridge = hudBridge ?: if (contextAttached) {
                                LynkHudBridgeClient(context = appContext, log = ::appendLog).also { hudBridge = it }
                            } else {
                                clusterVhalEnabledForStream.set(false)
                                return@launch
                            }
                            val (ok, detail) = bridge.setClusterScreenShare(
                                enable = true,
                                reason = "alt_first_frame_rendered",
                                stillValid = {
                                    clusterDesiredEpoch.get() == epoch &&
                                        _state.value.config.experimentalClusterMapEnabled &&
                                        _state.value.rtspSession.altVideoStreamReady &&
                                        _state.value.clusterMapActive
                                },
                            )
                            if (!ok) {
                                clusterVhalEnabledForStream.set(false)
                                appendLog("[ClusterMap] ⚠️ 仪表首帧已出画但 VHAL 投屏切换未成功：$detail")
                            }
                        }
                    }
                },
                onRequestKeyFrame = { sendAltScreenForceKeyFrame() },
                logPrefix = "[ClusterVideo]",
                threadNamePrefix = "carplay-cluster-video",
                initialWidth = CarPlayInfoBuilder.ALT_DISPLAY_WIDTH_PX,
                initialHeight = CarPlayInfoBuilder.ALT_DISPLAY_HEIGHT_PX,
            )
            clusterMapController = LynkClusterMapController(
                context = appContext,
                log = ::appendLog,
                onSurfaceAvailable = { surf, _ ->
                    synchronized(clusterSurfaceLock) {
                        currentClusterSurface = surf
                    }
                    surfaceScope.launch {
                        if (!stackInitialized) return@launch
                        val stillCurrent = synchronized(clusterSurfaceLock) { currentClusterSurface === surf }
                        if (!stillCurrent) return@launch
                        clusterVideoDecoder.setSurface(surf)
                        if (rtsp.eventChannel.isConnected && _state.value.rtspSession.altVideoStreamReady) {
                            rtsp.eventChannel.sendForceKeyFrame(CarPlayInfoBuilder.ALT_DISPLAY_UUID)
                        }
                    }
                },
                onSurfaceDestroyed = { surf ->
                    val shouldUnbind = synchronized(clusterSurfaceLock) {
                        if (currentClusterSurface === surf) {
                            currentClusterSurface = null
                            true
                        } else {
                            false
                        }
                    }
                    if (!shouldUnbind) return@LynkClusterMapController
                    surfaceScope.launch {
                        if (!stackInitialized) return@launch
                        val stillCleared = synchronized(clusterSurfaceLock) { currentClusterSurface == null }
                        if (stillCleared) {
                            clusterVideoDecoder.setSurface(null)
                        }
                    }
                },
                onStatusChanged = { active, status ->
                    _state.update { it.copy(clusterMapActive = active, clusterMapStatus = status) }
                },
                onDisplayLost = { removedId ->
                    deactivateClusterMap(reason = "display_removed_$removedId", sendStopUi = true)
                },
            )
            audioManager = CarPlayAudioStreamManager(
                context = appContext,
                configProvider = { _state.value.config.toAudioRoutingConfig() },
                spatialConfigProvider = {
                    (appContext as? CarMusicApp)?.sessionStore?.current?.spatialConfig ?: SpatialConfig()
                },
                eqConfigProvider = {
                    (appContext as? CarMusicApp)?.sessionStore?.currentEqConfig ?: EqConfig()
                },
                eqBypassProvider = {
                    (appContext as? CarMusicApp)?.playbackEngine?.eqBypassAuditionState?.value ?: false
                },
                onActiveMediaSampleRateChanged = { sr ->
                    (appContext as? CarMusicApp)?.playbackEngine?.reportExternalEqSampleRate(sr)
                },
                onCarPlayMediaTakeover = {
                    val releasedRef = AtomicBoolean(false)
                    val latch = CountDownLatch(1)
                    val posted = mainHandler.post {
                        try {
                            val engine = (appContext as? CarMusicApp)?.playbackEngine
                            val res = engine?.suspendForExternalMediaTakeover()
                            if (res != null) {
                                releasedRef.set(res.releasedActivePipeline)
                                when {
                                    res.wasPlaying -> appendLog("[Audio] CarPlay 媒体音频接管播放，已自动暂停 QQ 音乐并释放独占总线")
                                    res.releasedActivePipeline -> appendLog("[Audio] CarPlay 媒体接管前已释放 QQ 音乐暂停态占用的独占总线")
                                }
                            }
                        } catch (t: Throwable) {
                            appendLog("[Audio] ⚠️ 暂停 QQ 音乐释放总线异常: ${t.message}")
                        } finally {
                            latch.countDown()
                        }
                    }
                    if (posted && Looper.myLooper() != Looper.getMainLooper()) {
                        runCatching { latch.await(180L, TimeUnit.MILLISECONDS) }
                    }
                    releasedRef.get()
                },
                onCarPlayMediaFocusLost = {
                    if (stackInitialized && rtsp.eventChannel.isConnected) {
                        scope.launch {
                            rtsp.eventChannel.sendYieldMainAudioToHeadUnit("ExternalAudioFocusLoss")
                        }
                    }
                },
                onCarPlayMediaStreamActiveChanged = { streamActive ->
                    handleCarPlayAudioStreamActiveChanged(streamActive)
                },
                log = ::appendLog,
                onStats = { stats -> _state.update { it.copy(audioStats = stats) } },
            )
            iap2WifiSession = CarPlayIap2OverWifiSession(
                accessoryNameProvider = { "领克 08" },
                btMacProvider = { if (::iap2.isInitialized) iap2.localBtAddress() else "00:00:00:00:00:00" },
                sendRaw = { bytes, tag, quiet ->
                    if (stackInitialized && rtsp.eventChannel.isConnected) {
                        rtsp.eventChannel.sendIapMessage(bytes, tag = tag, quiet = quiet)
                    }
                },
                onNowPlayingDelta = { delta ->
                    handleIncomingNowPlayingDelta(delta)
                },
                onArtworkReceived = { transferId, imageBytes ->
                    handleIncomingArtworkBytes(transferId, imageBytes)
                },
                onSessionReadyChanged = { ready ->
                    _nowPlaying.update { cur -> cur.copy(iap2Active = ready) }
                },
                enableRouteGuidanceProvider = { _state.value.config.syncNaviToHud },
                canSendProvider = { stackInitialized && rtsp.eventChannel.isConnected },
                onRouteGuidanceUpdate = { rg ->
                    handleIncomingRouteGuidanceUpdate(rg)
                },
                onRouteGuidanceManeuverUpdate = { maneuver ->
                    handleIncomingRouteGuidanceManeuver(maneuver)
                },
                onLaneGuidanceUpdate = { lane ->
                    handleIncomingLaneGuidance(lane)
                },
                onRouteGuidanceSessionReset = { reason ->
                    clearHudNavigationState(reason)
                },
                log = ::appendLog,
            )
            if (hudBridge == null) {
                hudBridge = LynkHudBridgeClient(context = appContext, log = ::appendLog)
            }
            iap2 = Iap2BluetoothEngine(
                context = appContext,
                pairingUuid = pairingUuid,
                rtspPort = RTSP_PORT,
                wifiInfoProvider = { ensureSoftApAliveForHandoff("收到 iPhone 0x4300 无线建连请求") },
                log = ::appendLog,
                onStageChange = { stage -> _state.update { it.copy(iap2Stage = stage) } },
                onRemoteDeviceChanged = { mac, name ->
                    _state.update { cur ->
                        cur.copy(
                            connectedDeviceMac = mac.ifBlank { cur.connectedDeviceMac },
                            connectedDeviceName = name.ifBlank { cur.connectedDeviceName },
                        )
                    }
                },
                onPhoneNearby = {
                    scope.launch {
                        if (_state.value.serviceRunning && !softAp.isHotspotAlive()) {
                            ensureSoftApAliveForHandoff("检测到 iPhone 蓝牙靠近预热")
                        }
                    }
                },
                onBluetoothReady = {
                    scope.launch {
                        val btOn = iap2.isBluetoothOn()
                        val phones = iap2.listBondedDevices()
                        _state.update { it.copy(btEnabled = btOn, bondedPhones = phones) }
                    }
                },
            )
            rtsp = CarPlayRtspServer(
                port = RTSP_PORT,
                pairingUuid = pairingUuid,
                accessoryEd25519Seed32 = ed25519Seed32,
                peerStore = peerStore,
                deviceMacProvider = { _state.value.softApInfo?.bssid ?: "02:00:00:00:00:01" },
                bluetoothMacProvider = { iap2.localBtAddress() },
                displayPresetProvider = { _state.value.config.displayPreset },
                nightModeProvider = { nightModeForCarPlay },
                altScreenEnabledProvider = { _state.value.config.experimentalClusterMapEnabled },
                altScreenInitialUrlProvider = { _state.value.config.experimentalClusterUrlMode.initialUrl },
                audioConfigProvider = { _state.value.config.toAudioRoutingConfig() },
                videoDecoder = videoDecoder,
                altVideoDecoder = clusterVideoDecoder,
                audioManager = audioManager,
                log = ::appendLog,
                onHitUpdate = { hits -> _state.update { it.copy(rtspHits = hits) } },
                onSessionStateChanged = { session ->
                    iap2.setCarPlayWifiConnected(session.controlConnected || session.videoStreamReady)
                    _state.update { cur ->
                        cur.copy(
                            rtspSession = session,
                            videoStats = if (!session.controlConnected) VideoStats() else cur.videoStats,
                            clusterVideoStats = if (!session.controlConnected || !session.altVideoStreamReady) {
                                VideoStats()
                            } else {
                                cur.clusterVideoStats
                            },
                            switchingToDeviceName = if (session.videoStreamReady) "" else cur.switchingToDeviceName,
                        )
                    }
                    if (session.videoStreamReady) {
                        if (btAudioAvoidedForSession.compareAndSet(false, true)) {
                            val activeMac = _state.value.connectedDeviceMac
                            scope.launch {
                                if (stackInitialized) {
                                    iap2.disconnectAudioProfilesForCarPlay(activeMac.ifBlank { null })
                                }
                            }
                        }
                        surfaceScope.launch {
                            if (!stackInitialized) return@launch
                            rtsp.eventChannel.syncDayNightAppearance(
                                nightMode = nightModeForCarPlay,
                                includeAltScreen = _state.value.config.experimentalClusterMapEnabled,
                            )
                            val liveSurface = synchronized(surfaceLock) { currentSurface }
                            if (liveSurface != null) {
                                videoDecoder.setSurface(liveSurface)
                                rtsp.eventChannel.sendForceKeyFrame()
                            }
                        }
                    }
                    if (session.controlConnected) {
                        _nowPlaying.update { cur -> cur.copy(connected = true) }
                    } else {
                        btAudioAvoidedForSession.set(false)
                        resetNowPlayingOnDisconnect()
                    }
                },
                onAltVideoStreamStateChanged = { active ->
                    handleAltVideoStreamStateChanged(active)
                },
                onAltVideoDataDisconnected = { reason ->
                    handleAltVideoDataDisconnected(reason)
                },
                onEventChannelConnected = {
                    // 仅当 RECORD 已到达且事件通道较晚连入时补拉起（不强重置已开始的握手），并同步导航订阅态
                    if (iap2StartRequested.get()) {
                        scheduleIap2OverWifiStart(forceRestart = false)
                    }
                    iap2WifiScope.launch {
                        if (stackInitialized && rtsp.eventChannel.isConnected) {
                            iap2WifiSession.syncRouteGuidanceSubscriptionIfReady()
                        }
                    }
                },
                onSessionRecordStarted = { sessionId ->
                    activeRtspSessionId.set(sessionId)
                    iap2StartRequested.set(true)
                    // 每次新会话 RECORD 均强制重置 iAP2-over-Wi-Fi 状态机，防止重叠重连时残留旧会话 detectDone 与导航状态
                    scheduleIap2OverWifiStart(forceRestart = true)
                },
                onIncomingIapMessage = { sessionId, iapBytes ->
                    iap2WifiScope.launch {
                        if (!stackInitialized) return@launch
                        val currentOwner = activeRtspSessionId.get()
                        if (currentOwner != 0L && currentOwner != sessionId) {
                            return@launch
                        }
                        iap2WifiSession.onIncomingData(iapBytes)
                    }
                },
                onDisableBluetoothRequested = { devId ->
                    btAudioAvoidedForSession.set(true)
                    val target = devId?.takeIf { it.isNotBlank() }
                        ?: _state.value.connectedDeviceMac.takeIf { it.isNotBlank() }
                    scope.launch {
                        if (stackInitialized) {
                            iap2.disconnectAudioProfilesForCarPlay(target)
                        }
                    }
                },
            )

            stackInitialized = true
            return true
        }
    }

    private fun resolveInitialNightMode(context: Context): Boolean {
        val prefs = context.getSharedPreferences("qqmusic_car_ui_prefs", Context.MODE_PRIVATE)
        val rawColorMode = prefs.getString("app_color_mode", null)
        val rawVisualTheme = prefs.getString("app_visual_theme", null)
        val colorMode = when {
            rawColorMode != null -> com.qqmusic.car.ui.AppColorMode.fromId(rawColorMode)
            rawVisualTheme == "ceramic_light" -> com.qqmusic.car.ui.AppColorMode.LIGHT
            else -> com.qqmusic.car.ui.AppColorMode.FOLLOW_SYSTEM
        }
        val systemInDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return !colorMode.resolveIsLight(systemInDark)
    }

    fun setNightMode(night: Boolean) {
        val changed = nightModeForCarPlay != night
        nightModeForCarPlay = night
        if (changed && stackInitialized) {
            scope.launch {
                if (rtsp.eventChannel.isConnected) {
                    rtsp.eventChannel.syncDayNightAppearance(
                        nightMode = night,
                        includeAltScreen = _state.value.config.experimentalClusterMapEnabled,
                    )
                }
            }
        }
    }

    fun appendLog(msg: String) {
        Log.i(TAG, msg)
        val ts = timeFmtLocal.get()?.format(Date()).orEmpty()
        val line = "$ts  $msg"
        _state.update { cur -> cur.copy(logs = (cur.logs + line).takeLast(120)) }
    }

    fun clearLogs() {
        _state.update { it.copy(logs = emptyList()) }
    }

    /**
     * 当前是否正由本应用内嵌 CarPlay 以「零打断纯混音」策略持有导航临时焦点。
     * 供本机音乐播放器在收到 `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` 时跳过 App 内音量压低，
     * 同时仍确保车机系统将 `bus1_system_sound_out` 物理总线增益刷新回「导航音量」。
     */
    fun isOwnPureMixNaviFocusActive(): Boolean {
        return stackInitialized && audioManager.router.isOwnPureMixNaviFocusActive()
    }

    private fun hasMicPermission(): Boolean {
        if (!contextAttached) return false
        return ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }

    /** 轻量刷新麦克风录音权限状态（供权限弹窗返回或页面恢复前台时即时更新 UI）。 */
    fun refreshMicPermission() {
        if (!contextAttached) return
        val granted = hasMicPermission()
        _state.update { cur ->
            if (cur.micPermissionGranted == granted) cur else cur.copy(micPermissionGranted = granted)
        }
    }

    /**
     * 刷新 MFi 3.0 硬件探针、领克原生 CarPlay 启停状态与已配对蓝牙 iPhone 列表。
     */
    fun refreshEnvironment(probeMfi: Boolean = true, onComplete: (() -> Unit)? = null) {
        if (!contextAttached) return
        scope.launch {
            if (!ensureStackInitialized()) return@launch
            val uid = CarPlayShellHelper.currentUserId()
            val installed = CarPlayShellHelper.isOemCarPlayInstalled(appContext)
            val oemEnabled = if (installed) CarPlayShellHelper.isOemCarPlayEnabled(appContext, uid) else false
            val oemRunning = if (installed) CarPlayShellHelper.isOemCarPlayRunning(appContext) else false
            val micGranted = hasMicPermission()
            val btOn = iap2.isBluetoothOn()
            val phones = iap2.listBondedDevices()
            val mfiInfo = if (probeMfi || _state.value.mfiInfo == null) {
                MfiCoprocessor.probe()
            } else {
                _state.value.mfiInfo
            }
            val mfiReady = mfiInfo != null && mfiInfo.certLength > 0
            // 实验性仪表地图默认关闭时不主动探测外部 Display，零多余查询开销
            val clusterDisplays = if (_state.value.config.experimentalClusterMapEnabled) {
                clusterMapController.probeExternalDisplays()
            } else {
                _state.value.clusterDisplayList
            }

            _state.update { cur ->
                cur.copy(
                    userId = uid,
                    environmentProbed = true,
                    mfiInfo = mfiInfo,
                    mfiReady = mfiReady,
                    oemCarPlayInstalled = installed,
                    oemCarPlayEnabled = oemEnabled,
                    oemCarPlayRunning = oemRunning,
                    micPermissionGranted = micGranted,
                    btEnabled = btOn,
                    bondedPhones = phones,
                    clusterDisplayList = clusterDisplays,
                )
            }
            appendLog(
                "[Env] user=$uid mfi=${mfiInfo?.chipLabel ?: "未检测到"} " +
                    "oemInstalled=$installed oemEnabled=$oemEnabled btOn=$btOn phones=${phones.size}",
            )
            onComplete?.invoke()
        }
    }

    /**
     * 一键接管无线 CarPlay：
     * 1. 校验主板 MFi 3.0 硬件条件，不满足直接提示；
     * 2. 若车机安装并启用了领克原生 CarPlay，自动执行可逆 `pm disable-user` 解除冲突；
     * 3. 自动开启内嵌无线 CarPlay 总开关并刷新状态。
     */
    fun takeOverCarPlay() {
        if (!contextAttached) return
        scope.launch {
            if (!ensureStackInitialized()) return@launch
            _state.update { it.copy(busy = true, lastError = "", actionFeedback = "正在检测并一键接管无线 CarPlay…") }
            try {
                val mfiInfo = MfiCoprocessor.probe()
                val mfiReady = mfiInfo != null && mfiInfo.certLength > 0
                val uid = CarPlayShellHelper.currentUserId()
                val installed = CarPlayShellHelper.isOemCarPlayInstalled(appContext)
                var oemEnabled = if (installed) CarPlayShellHelper.isOemCarPlayEnabled(appContext, uid) else false

                if (!mfiReady) {
                    _state.update {
                        it.copy(
                            environmentProbed = true,
                            mfiInfo = mfiInfo,
                            mfiReady = false,
                            oemCarPlayInstalled = installed,
                            oemCarPlayEnabled = oemEnabled,
                            lastError = "当前设备不满足接管条件：未检测到主板正版 MFi 3.0 芯片",
                            actionFeedback = "",
                        )
                    }
                    return@launch
                }

                if (installed && oemEnabled != false) {
                    val res = CarPlayShellHelper.disableOemCarPlay(appContext)
                    oemEnabled = CarPlayShellHelper.isOemCarPlayEnabled(appContext, uid)
                    appendLog("[Takeover] 停用领克原生 CarPlay exit=${res.exitCode} -> enabled=$oemEnabled")
                    if (oemEnabled != false) {
                        _state.update {
                            it.copy(
                                environmentProbed = true,
                                mfiInfo = mfiInfo,
                                mfiReady = true,
                                oemCarPlayInstalled = installed,
                                oemCarPlayEnabled = oemEnabled,
                                lastError = "接管未完成：停用领克原生 CarPlay 失败（exit=${res.exitCode}），请确认 Root 或本机 ADB 权限",
                                actionFeedback = "",
                            )
                        }
                        return@launch
                    }
                }

                val nextCfg = _state.value.config.copy(enabled = true)
                EmbeddedCarPlayPrefs.save(appContext, nextCfg)
                val oemRunning = if (installed) CarPlayShellHelper.isOemCarPlayRunning(appContext) else false
                val btOn = iap2.isBluetoothOn()
                val phones = iap2.listBondedDevices()
                _state.update {
                    it.copy(
                        config = nextCfg,
                        userId = uid,
                        environmentProbed = true,
                        mfiInfo = mfiInfo,
                        mfiReady = true,
                        oemCarPlayInstalled = installed,
                        oemCarPlayEnabled = oemEnabled,
                        oemCarPlayRunning = oemRunning,
                        micPermissionGranted = hasMicPermission(),
                        btEnabled = btOn,
                        bondedPhones = phones,
                        lastError = "",
                        actionFeedback = "已一键接管无线 CarPlay（桌面地图区已开放切换，随时可恢复原厂）",
                    )
                }
                appendLog("[Takeover] 一键接管无线 CarPlay 完成")
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    /**
     * 一键恢复原厂 CarPlay：
     * 1. 停止内嵌无线 CarPlay 通道与热点并关闭内嵌总开关；
     * 2. 若车机安装有领克原生 CarPlay，执行 `pm enable` 完整恢复原厂。
     */
    fun restoreOemCarPlay() {
        if (!contextAttached) return
        scope.launch {
            if (!ensureStackInitialized()) return@launch
            _state.update { it.copy(busy = true, lastError = "", actionFeedback = "正在恢复原厂 CarPlay…") }
            try {
                if (_state.value.serviceRunning) {
                    stopWirelessStackLocked()
                }
                val nextCfg = _state.value.config.copy(enabled = false)
                EmbeddedCarPlayPrefs.save(appContext, nextCfg)

                val uid = CarPlayShellHelper.currentUserId()
                val installed = CarPlayShellHelper.isOemCarPlayInstalled(appContext)
                var oemEnabled = if (installed) CarPlayShellHelper.isOemCarPlayEnabled(appContext, uid) else false
                var feedback = "已关闭内嵌无线 CarPlay，恢复原厂状态"
                var errMsg = ""
                if (installed) {
                    val res = CarPlayShellHelper.enableOemCarPlay(appContext)
                    oemEnabled = CarPlayShellHelper.isOemCarPlayEnabled(appContext, uid)
                    appendLog("[Restore] 恢复领克原生 CarPlay exit=${res.exitCode} -> enabled=$oemEnabled")
                    if (oemEnabled == true) {
                        feedback = "已恢复领克原厂 CarPlay，内嵌无线接收端已关闭"
                    } else {
                        errMsg = "内嵌接收端已关闭，但恢复原厂 CarPlay 未生效（exit=${res.exitCode}），请确认 Root 或本机 ADB 权限"
                        feedback = ""
                    }
                }
                val oemRunning = if (installed) CarPlayShellHelper.isOemCarPlayRunning(appContext) else false
                _state.update {
                    it.copy(
                        config = nextCfg,
                        oemCarPlayInstalled = installed,
                        oemCarPlayEnabled = oemEnabled,
                        oemCarPlayRunning = oemRunning,
                        lastError = errMsg,
                        actionFeedback = feedback,
                    )
                }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    /**
     * 设置页独立开关：关闭或恢复领克原生 CarPlay (`com.ecarx.carplay`)。
     * 仅操作当前用户 `pm disable-user` / `pm enable`，绝不修改系统只读分区。
     */
    fun setOemCarPlayDisabled(disable: Boolean) {
        if (!contextAttached) return
        scope.launch {
            if (!ensureStackInitialized()) return@launch
            _state.update { it.copy(busy = true, actionFeedback = if (disable) "正在停用领克原生 CarPlay…" else "正在恢复领克原生 CarPlay…") }
            try {
                if (!disable && _state.value.serviceRunning) {
                    stopWirelessStackLocked()
                }
                val res = if (disable) {
                    CarPlayShellHelper.disableOemCarPlay(appContext)
                } else {
                    CarPlayShellHelper.enableOemCarPlay(appContext)
                }
                val uid = CarPlayShellHelper.currentUserId()
                val installed = CarPlayShellHelper.isOemCarPlayInstalled(appContext)
                val oemEnabled = if (installed) CarPlayShellHelper.isOemCarPlayEnabled(appContext, uid) else false
                val oemRunning = if (installed) CarPlayShellHelper.isOemCarPlayRunning(appContext) else false
                val ok = if (disable) oemEnabled == false else oemEnabled == true
                val feedback = when {
                    ok && disable -> "已关闭领克原生 CarPlay（随时可一键恢复）"
                    ok && !disable -> "已恢复领克原生 CarPlay"
                    else -> "操作未生效（exit=${res.exitCode}），请确认已授予 Root 或本机 ADB 权限"
                }
                appendLog("[OEM] ${if (disable) "停用" else "恢复"}原生 CarPlay exit=${res.exitCode} -> enabled=$oemEnabled")
                _state.update {
                    it.copy(
                        oemCarPlayInstalled = installed,
                        oemCarPlayEnabled = oemEnabled,
                        oemCarPlayRunning = oemRunning,
                        actionFeedback = feedback,
                    )
                }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    fun updateConfig(transform: (EmbeddedCarPlayConfig) -> EmbeddedCarPlayConfig) {
        if (!contextAttached) return
        val next = transform(_state.value.config)
        EmbeddedCarPlayPrefs.save(appContext, next)
        val prev = _state.value.config
        _state.update { it.copy(config = next, lastError = "") }

        if (!next.enabled && _state.value.serviceRunning) {
            stopServiceNow()
        } else if (next.enabled && !prev.enabled) {
            refreshEnvironment(probeMfi = true)
        }
    }

    fun setMasterEnabled(enabled: Boolean) {
        updateConfig { it.copy(enabled = enabled) }
        if (enabled) {
            _state.update { it.copy(actionFeedback = "已开启内嵌无线 CarPlay 总开关") }
        } else {
            _state.update { it.copy(actionFeedback = "已关闭内嵌无线 CarPlay，后台通道已停止") }
        }
    }

    fun setAutoConnect(autoConnect: Boolean) {
        updateConfig { it.copy(autoConnectOnLauncherStart = autoConnect) }
    }

    fun setShareHeadUnitInternet(share: Boolean) {
        updateConfig { it.copy(shareHeadUnitInternet = share) }
        val running = _state.value.serviceRunning
        val hint = when {
            share && running -> "已开启热点共享车机网络（断开或重启无线通道后生效）"
            share -> "已开启热点共享车机网络（下次拉起 5GHz 热点时自动共享车机 5G 流量）"
            running -> "已切换为仅本地通道（断开或重启无线通道后生效，手机将使用自身蜂窝流量）"
            else -> "已切换为仅本地通道（手机将使用自身蜂窝流量）"
        }
        appendLog("[WiFi] $hint")
        _state.update { it.copy(actionFeedback = hint) }
    }

    fun setSyncNaviToHud(enabled: Boolean) {
        updateConfig { it.copy(syncNaviToHud = enabled) }
        val hint = if (enabled) {
            "已开启 CarPlay 导航同步到 AR-HUD / 液晶仪表（免重连实时生效）"
        } else {
            "已关闭 CarPlay 导航同步到 AR-HUD / 液晶仪表"
        }
        appendLog("[HUD] $hint")
        _state.update { it.copy(actionFeedback = hint) }
        if (stackInitialized) {
            iap2WifiScope.launch {
                if (stackInitialized) {
                    iap2WifiSession.setRouteGuidanceEnabled(enabled)
                }
            }
        }
        if (!enabled) {
            clearHudNavigationState(reason = "user_disabled")
        }
    }

    /**
     * 切换领克 08 AR-HUD / 液晶仪表导航卡片模板（`naviAppType = 0` 原生完整卡片 vs `1` CarPlay 原厂样式）：
     * - 立即持久化；
     * - 若当前正处于 CarPlay 导航中，清空去重缓存并**免重连立即按新模板重推**当前指引，方便实车即时对比。
     */
    fun setHudNaviCardStyle(style: HudNaviCardStyle) {
        updateConfig { it.copy(hudNaviCardStyle = style) }
        val activeSnap = _hudNavi.value
        val hint = if (activeSnap.active && _state.value.config.syncNaviToHud) {
            "AR-HUD 卡片模板已切换为「${style.shortLabel}」，已实时重推当前导航"
        } else {
            "AR-HUD 卡片模板已切换为「${style.shortLabel}」（导航时或点「测 HUD 导航」立即生效）"
        }
        appendLog("[HUD] $hint")
        _state.update { it.copy(actionFeedback = hint) }
        hudBridge?.invalidateByteCache()
        if (activeSnap.active && _state.value.config.syncNaviToHud) {
            dispatchHudSnapshot(activeSnap)
        }
    }

    /**
     * 实验性开关（默认关闭）：12.3" 液晶仪表盘 CarPlay 实时导航地图 (`AltScreen`, streamType=111)。
     * - 关闭时若当前已挂载仪表投屏，立即通知 iPhone `stopUI`、撤掉仪表 `Presentation`、释放第二路解码器并 VHAL 归还原厂仪表；
     * - 开启时立即探测车机外部显示通道并提示重连 CarPlay 以在 `/info` 握手阶段向 iPhone 宣告第二块仪表屏。
     */
    fun setExperimentalClusterMapEnabled(enabled: Boolean) {
        updateConfig { it.copy(experimentalClusterMapEnabled = enabled) }
        if (!enabled) {
            deactivateClusterMap(reason = "user_disabled", sendStopUi = true)
            val msg = "已关闭 12.3\" 仪表盘 CarPlay 实时地图（实验），已归还原厂仪表显示"
            appendLog("[ClusterMap] $msg")
            _state.update { it.copy(actionFeedback = msg) }
            return
        }
        scope.launch {
            if (!ensureStackInitialized()) return@launch
            val displays = clusterMapController.probeExternalDisplays()
            _state.update { it.copy(clusterDisplayList = displays) }
            val dispSummary = if (displays.isEmpty()) {
                "当前未检出外部显示通道"
            } else {
                "已检出外部屏：${displays.joinToString(" / ") { it.summaryLabel }}"
            }
            val msg = if (_state.value.isCarPlayConnected) {
                "已开启 12.3\" 仪表盘实时地图（实验），需断开并重连 CarPlay 让 iPhone 识别副屏（$dispSummary）"
            } else {
                "已开启 12.3\" 仪表盘实时地图（实验），下次连接 CarPlay 自动生效（$dispSummary）"
            }
            appendLog("[ClusterMap] $msg")
            _state.update { it.copy(actionFeedback = msg) }
        }
    }

    fun setExperimentalClusterDisplayTarget(target: ClusterDisplayTarget) {
        updateConfig { it.copy(experimentalClusterDisplayTarget = target) }
        val msg = "仪表盘目标通道已切换为「${target.shortLabel}」"
        appendLog("[ClusterMap] $msg")
        _state.update { it.copy(actionFeedback = msg) }
        if (stackInitialized && _state.value.config.experimentalClusterMapEnabled && _state.value.rtspSession.altVideoStreamReady) {
            clusterMapController.showForVideoStream(target)
        }
    }

    fun setExperimentalClusterUrlMode(mode: ClusterMapUrlMode) {
        updateConfig { it.copy(experimentalClusterUrlMode = mode) }
        val msg = "仪表地图视图已设为「${mode.shortLabel}」（重新连接 CarPlay 后生效）"
        appendLog("[ClusterMap] $msg")
        _state.update { it.copy(actionFeedback = msg) }
    }

    fun refreshClusterDisplays() {
        if (!contextAttached) return
        scope.launch {
            if (!ensureStackInitialized()) return@launch
            val displays = clusterMapController.probeExternalDisplays()
            _state.update { it.copy(clusterDisplayList = displays) }
            val msg = if (displays.isEmpty()) {
                "未检出非主屏外部显示通道"
            } else {
                "已刷新外部显示通道：${displays.joinToString(" / ") { it.summaryLabel }}"
            }
            appendLog("[ClusterMap] $msg")
            _state.update { it.copy(actionFeedback = msg) }
        }
    }

    /**
     * 6 秒安全自测：不依赖 iPhone 连接，直接在目标 Display (10/11) 上挂载测试卡并下发领克 VHAL 仪表投屏握手，
     * 6 秒后（或取消时在 NonCancellable finally 中）自动撤窗并归还原厂仪表。
     */
    fun runClusterMapSelfTest() {
        if (!contextAttached) return
        if (_state.value.rtspSession.altVideoStreamReady) {
            val msg = "当前正在向 12.3\" 仪表推送实时 CarPlay 地图，已跳过测试卡避免覆盖实时导航"
            appendLog("[ClusterMap-Test] $msg")
            _state.update { it.copy(actionFeedback = msg) }
            return
        }
        clusterMapDemoJob?.cancel()
        val myEpoch = clusterDesiredEpoch.incrementAndGet()
        clusterMapDemoJob = hudPushScope.launch {
            if (!ensureStackInitialized()) return@launch
            val target = _state.value.config.experimentalClusterDisplayTarget
            val displays = clusterMapController.probeExternalDisplays()
            _state.update {
                it.copy(
                    clusterDisplayList = displays,
                    actionFeedback = "正在向 ${target.shortLabel} 发起 12.3\" 仪表投屏通道 6 秒自测…",
                )
            }

            val latch = CountDownLatch(1)
            val uiRes = AtomicReference(false to "超时")
            clusterMapController.showTestPattern(target) { ok, detail ->
                uiRes.set(ok to detail)
                latch.countDown()
            }
            runCatching { latch.await(3_000L, TimeUnit.MILLISECONDS) }
            val (winOk, winDetail) = uiRes.get()
            if (!winOk) {
                appendLog("[ClusterMap-Test] ❌ $winDetail")
                _state.update { it.copy(actionFeedback = winDetail) }
                return@launch
            }

            val bridge = hudBridge ?: LynkHudBridgeClient(context = appContext, log = ::appendLog).also {
                hudBridge = it
            }
            var vhalOk = false
            try {
                val (ok, vhalDetail) = bridge.setClusterScreenShare(
                    enable = true,
                    reason = "self_test",
                    stillValid = { clusterDesiredEpoch.get() == myEpoch && !_state.value.rtspSession.altVideoStreamReady },
                )
                vhalOk = ok
                val activeMsg = if (vhalOk) {
                    "仪表通道测试中：$winDetail + VHAL 已切入地图层（6 秒后自动归还）"
                } else {
                    "测试卡已挂载：$winDetail（VHAL 提示：$vhalDetail，6 秒后自动撤下）"
                }
                appendLog("[ClusterMap-Test] $activeMsg")
                _state.update { it.copy(actionFeedback = activeMsg) }
                delay(6_000L)
            } finally {
                withContext(NonCancellable) {
                    if (!_state.value.rtspSession.altVideoStreamReady) {
                        clusterMapController.dismiss("self_test_done")
                        val (relOk, relDetail) = bridge.setClusterScreenShare(
                            enable = false,
                            reason = "self_test_done",
                            force = vhalOk,
                        )
                        val endMsg = if (relOk) {
                            "12.3\" 仪表投屏通道自测结束，已自动撤窗并归还原厂仪表"
                        } else {
                            "仪表测试窗口已撤下（VHAL 归还提示：$relDetail）"
                        }
                        appendLog("[ClusterMap-Test] $endMsg")
                        _state.update { it.copy(actionFeedback = endMsg) }
                    } else if (stackInitialized && _state.value.config.experimentalClusterMapEnabled) {
                        // 若自测期间真实 AltScreen 已接入，撤除测试文字遮罩并切回实时画布
                        clusterMapController.showForVideoStream(_state.value.config.experimentalClusterDisplayTarget)
                    }
                }
            }
        }
    }

    private fun handleAltVideoStreamStateChanged(active: Boolean) {
        if (!stackInitialized) return
        if (!active || !_state.value.config.experimentalClusterMapEnabled) {
            deactivateClusterMap(reason = if (active) "feature_disabled" else "alt_stream_stopped", sendStopUi = false)
            return
        }
        clusterMapDemoJob?.cancel()
        clusterMapDemoJob = null
        val epoch = clusterDesiredEpoch.incrementAndGet()
        clusterVhalEnabledForStream.set(false)
        val target = _state.value.config.experimentalClusterDisplayTarget
        appendLog("[ClusterMap] 收到 CarPlay AltScreen (111) 建流，先挂载 ${target.shortLabel} 画布，待首帧出图后自动切入仪表层…")
        clusterMapController.showForVideoStream(target) { ok, _, detail ->
            if (!ok && clusterDesiredEpoch.get() == epoch) {
                appendLog("[ClusterMap] ⚠️ 仪表画布挂载失败，保持原厂仪表不变：$detail")
                deactivateClusterMap(reason = "presentation_mount_failed", sendStopUi = false)
            }
        }
        startClusterKeyFrameGuard()
    }

    private fun handleAltVideoDataDisconnected(reason: String) {
        if (!stackInitialized) return
        val wasVhalActive = clusterVhalEnabledForStream.getAndSet(false)
        _state.update { it.copy(clusterVideoStats = VideoStats()) }
        if (wasVhalActive || _state.value.clusterMapActive) {
            clusterDesiredEpoch.incrementAndGet()
            clusterMapController.dismiss("alt_data_disconnected_$reason")
            surfaceScope.launch {
                if (stackInitialized) {
                    synchronized(clusterSurfaceLock) { currentClusterSurface = null }
                    clusterVideoDecoder.setSurface(null)
                    clusterVideoDecoder.release()
                }
            }
            if (hudBridge != null) {
                hudPushScope.launch {
                    hudBridge?.setClusterScreenShare(enable = false, reason = "alt_data_disconnected_$reason")
                }
            }
        }
    }

    private fun startClusterKeyFrameGuard() {
        clusterKeyFrameGuardJob?.cancel()
        clusterKeyFrameGuardJob = scope.launch {
            // 建流初期最多补发 3 次关键帧（参考领克原厂 CpClusterManagerGuidMap 首帧护航），出帧后即停止零唤醒
            val delays = longArrayOf(300L, 1_200L, 3_000L)
            for (waitMs in delays) {
                delay(waitMs)
                if (!stackInitialized || !_state.value.config.experimentalClusterMapEnabled) return@launch
                if (!_state.value.rtspSession.altVideoStreamReady) return@launch
                if (_state.value.clusterVideoStats.totalFrames > 0L) return@launch
                if (rtsp.eventChannel.isConnected) {
                    rtsp.eventChannel.sendForceKeyFrame(CarPlayInfoBuilder.ALT_DISPLAY_UUID)
                }
            }
        }
    }

    private fun deactivateClusterMap(reason: String, sendStopUi: Boolean = false) {
        clusterDesiredEpoch.incrementAndGet()
        clusterVhalEnabledForStream.set(false)
        clusterMapDemoJob?.cancel()
        clusterMapDemoJob = null
        clusterKeyFrameGuardJob?.cancel()
        clusterKeyFrameGuardJob = null
        if (stackInitialized) {
            if (sendStopUi && rtsp.eventChannel.isConnected) {
                scope.launch {
                    if (stackInitialized && rtsp.eventChannel.isConnected) {
                        rtsp.eventChannel.sendStopUi(CarPlayInfoBuilder.ALT_DISPLAY_UUID)
                    }
                }
            }
            rtsp.forceTeardownAltVideoStream()
            clusterMapController.dismiss(reason)
            surfaceScope.launch {
                if (stackInitialized) {
                    synchronized(clusterSurfaceLock) { currentClusterSurface = null }
                    clusterVideoDecoder.setSurface(null)
                    clusterVideoDecoder.release()
                }
            }
        }
        _state.update {
            it.copy(
                rtspSession = it.rtspSession.copy(altVideoStreamReady = false),
                clusterVideoStats = VideoStats(),
                clusterMapActive = false,
                clusterMapStatus = "",
            )
        }
        if (hudBridge != null) {
            hudPushScope.launch {
                hudBridge?.setClusterScreenShare(enable = false, reason = reason)
            }
        }
    }

    fun sendAltScreenForceKeyFrame() {
        if (!stackInitialized) return
        scope.launch {
            if (rtsp.eventChannel.isConnected && _state.value.config.experimentalClusterMapEnabled) {
                rtsp.eventChannel.sendForceKeyFrame(CarPlayInfoBuilder.ALT_DISPLAY_UUID)
            }
        }
    }

    /**
     * 实车 AR-HUD / 液晶仪表冒烟自测：向领克 VHAL 推送 8 秒模拟导航（350m→250m 左转进入西湖大道 + 3 车道左转高亮 + ETA 15 分钟），
     * 8 秒后（或取消时）自动下发清空指令撤掉；真实 CarPlay 导航活跃期间禁止启动以免覆盖真实指引。
     */
    fun runHudNaviSelfTest() {
        if (!contextAttached) return
        if (_hudNavi.value.active) {
            val msg = "当前正处于 CarPlay 真实导航中，已跳过演示自测避免覆盖实车指引"
            appendLog("[HUD-Test] $msg")
            _state.update { it.copy(actionFeedback = msg) }
            return
        }
        hudDemoJob?.cancel()
        val demoEpoch = hudDesiredEpoch.incrementAndGet()
        hudDemoJob = hudPushScope.launch {
            val bridge = hudBridge ?: LynkHudBridgeClient(context = appContext, log = ::appendLog).also {
                hudBridge = it
            }
            _state.update { it.copy(actionFeedback = "正在连接领克 AR-HUD VHAL 通道并推送演示指引…") }
            val (ready, initDetail) = bridge.ensureConnected()
            _state.update { it.copy(hudBridgeReady = ready) }
            if (!ready) {
                val msg = "AR-HUD 通道未就绪：$initDetail"
                appendLog("[HUD-Test] ❌ $msg")
                _state.update { it.copy(hudPushStatusText = msg, actionFeedback = msg) }
                return@launch
            }
            if (hudDesiredEpoch.get() != demoEpoch || _hudNavi.value.active) return@launch

            val cardStyle = _state.value.config.hudNaviCardStyle
            val demoSnap = CarPlayHudSnapshot(
                active = true,
                naviStatus = 1,
                tbtArrowId = CarPlayTbtMapper.mapManeuverType(1, leftHandTraffic = false), // 102 左转
                nextTurnDistValue = 350,
                nextTurnDistUnit = 0, // m
                nextTurnMeters = 350,
                nextRoadName = "西湖大道",
                currentRoadName = "延安路",
                remainDistanceMeters = 8_600,
                remainTimeSeconds = 900,
                etaTimeString = CarPlayTbtMapper.formatNaviEtaString(900),
                laneArrows = listOf(16, 0, 3), // 左转高亮 + 直行 + 右转
                sourceName = "CarPlay HUD 自测",
                appleManeuverType = 1,
            )
            bridge.invalidateByteCache()
            var pushedDemo = false
            try {
                val (ok, pushDetail) = bridge.pushSnapshot(
                    demoSnap,
                    naviAppType = cardStyle.naviAppType,
                    stillValid = { hudDesiredEpoch.get() == demoEpoch && !_hudNavi.value.active },
                )
                if (!ok) {
                    val msg = "AR-HUD 演示推送失败：$pushDetail"
                    appendLog("[HUD-Test] ❌ $msg")
                    _state.update { it.copy(hudPushStatusText = msg, actionFeedback = msg) }
                    return@launch
                }
                pushedDemo = true
                val activeSummary = demoSnap.toBriefSummary()
                appendLog("[HUD-Test] ✅ 已点亮 AR-HUD & 仪表 [${cardStyle.shortLabel}]（8秒后自动清除）：$activeSummary")
                _state.update {
                    it.copy(
                        hudBridgeReady = true,
                        hudNaviSummary = activeSummary,
                        hudPushStatusText = "自测推送中（${cardStyle.shortLabel}）",
                        actionFeedback = "已用「${cardStyle.shortLabel}」推送演示指引（350m 左转进入西湖大道），8 秒后自动清除",
                    )
                }
                delay(2_500L)
                if (hudDesiredEpoch.get() == demoEpoch && !_hudNavi.value.active) {
                    val step2 = demoSnap.copy(
                        nextTurnDistValue = 250,
                        nextTurnMeters = 250,
                    )
                    bridge.pushSnapshot(
                        step2,
                        naviAppType = _state.value.config.hudNaviCardStyle.naviAppType,
                        stillValid = { hudDesiredEpoch.get() == demoEpoch && !_hudNavi.value.active },
                    )
                    _state.update { it.copy(hudNaviSummary = step2.toBriefSummary()) }
                }
                delay(5_500L)
            } finally {
                if (pushedDemo) {
                    withContext(NonCancellable) {
                        if (!_hudNavi.value.active) {
                            val (cleared, clearDetail) = bridge.clearNavigation(reason = "self_test_done", force = true)
                            val endMsg = if (cleared) {
                                "AR-HUD 演示自测完成，已自动清除测试指引"
                            } else {
                                "AR-HUD 演示清除异常：$clearDetail"
                            }
                            appendLog("[HUD-Test] $endMsg")
                            _state.update {
                                it.copy(
                                    hudNaviSummary = "",
                                    hudPushStatusText = "",
                                    actionFeedback = endMsg,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fun setTargetPhoneMac(mac: String) {
        updateConfig { it.copy(targetPhoneMac = mac) }
        appendLog("[BT] 目标回连 iPhone 更新为: ${mac.ifBlank { "自动匹配任意已配对 iPhone" }}")
    }

    fun setDisplayPreset(preset: DisplayPreset) {
        updateConfig { it.copy(displayPreset = preset) }
        appendLog("[Display] 投屏分辨率已切换为 ${preset.label}（下次握手生效）")
    }

    fun setNaviAudioRoute(route: NaviAudioRoute) {
        updateConfig { it.copy(naviAudioRoute = route) }
        appendLog("[Audio] 导航播报通道已切换为 ${route.shortLabel}")
    }

    fun setMusicCoexistPolicy(policy: MusicCoexistPolicy) {
        updateConfig { it.copy(musicCoexistPolicy = policy) }
        appendLog("[Audio] 车机音乐共存策略已切换为 ${policy.shortLabel}")
    }

    fun setAllowCarPlayMediaPlayback(allow: Boolean) {
        updateConfig { it.copy(allowCarPlayMediaPlayback = allow) }
        val liveCfg = _state.value.config.toAudioRoutingConfig()
        val connected = stackInitialized && rtsp.eventChannel.isConnected
        if (!allow) {
            _nowPlaying.update { cur ->
                if (cur.activeAsMusicSource) cur.deactivateMusicSource(SystemClock.elapsedRealtime()) else cur
            }
        }
        if (stackInitialized) {
            audioManager.applyRoutingConfigLive(liveCfg)
            if (connected) {
                scope.launch {
                    rtsp.eventChannel.sendChangeMainAudioMode(allowCarPlayMedia = allow)
                }
            }
        }
        val msg = if (allow) {
            if (connected) "已开启 CarPlay 媒体音乐（免重连实时生效，放歌自动暂停 QQ 音乐）"
            else "已开启 CarPlay 媒体音乐（连上 CarPlay 直接放歌即响，自动暂停 QQ 音乐）"
        } else {
            if (connected) "已关闭 CarPlay 媒体音乐（免重连实时生效，车机 QQ 音乐优先，导航仍走头枕）"
            else "已关闭 CarPlay 媒体音乐（车机 QQ 音乐优先，仅放行头枕导航/通话/Siri）"
        }
        appendLog("[Audio] $msg")
        _state.update { it.copy(actionFeedback = msg) }
    }

    /**
     * 供车机本机 QQ 音乐起播前调用：若当前 CarPlay 正在占用媒体总线（尤其是独占 7.1.2 `bus3`）
     * 或仍作为左侧活跃音源（含暂停态），立即交出音源并通知 iPhone 优雅暂停（保留 `Anytime` 权限，
     * 下次再点 CarPlay 放歌可随时拿回）。
     */
    fun yieldMediaAudioForHeadUnitPlayback(): Boolean {
        val nowRt = SystemClock.elapsedRealtime()
        sourceYieldCooldownUntilMs.set(nowRt + 1_200L)
        val wasCarPlaySource = _nowPlaying.value.activeAsMusicSource
        if (wasCarPlaySource) {
            _nowPlaying.update { it.deactivateMusicSource(nowRt) }
        }
        if (!stackInitialized) return wasCarPlaySource
        val yielded = audioManager.releaseMediaOutputsForHeadUnitPlayback(cooldownMs = 1_500L)
        if (yielded || wasCarPlaySource) {
            appendLog("[Audio] 车机 QQ 音乐接管音源，已释放 CarPlay 媒体总线并通知 iPhone 暂停")
            if (rtsp.eventChannel.isConnected) {
                scope.launch {
                    rtsp.eventChannel.sendYieldMainAudioToHeadUnit("HeadUnitMediaPlayback")
                }
            }
        }
        return yielded || wasCarPlaySource
    }

    /**
     * 用户手动点击「切回 QQ 音乐」微胶囊：立即切回左侧音乐区与系统 MediaSession 归属，并优雅暂停 CarPlay 媒体。
     */
    fun switchMusicSourceBackToHeadUnit() {
        yieldMediaAudioForHeadUnitPlayback()
    }

    /** 通过 USB HID Consumer Control (`uuid="2"`) 向 iPhone CarPlay 发送单次按下+35ms抬起媒体按键（标记不可丢弃）。 */
    fun sendCarPlayMediaKey(key: CarPlayMediaKey) {
        if (!stackInitialized || !rtsp.eventChannel.isConnected) return
        mediaKeyScope.launch {
            if (!stackInitialized || !rtsp.eventChannel.isConnected) return@launch
            rtsp.eventChannel.sendHidReport(
                hidUuid = CarPlayInfoBuilder.MEDIA_HID_UUID,
                reportBytes = CarPlayHidTouch.buildConsumerReport(key, pressed = true),
                droppable = false,
            )
            delay(35L)
            if (stackInitialized && rtsp.eventChannel.isConnected) {
                rtsp.eventChannel.sendHidReport(
                    hidUuid = CarPlayInfoBuilder.MEDIA_HID_UUID,
                    reportBytes = CarPlayHidTouch.buildConsumerReport(key, pressed = false),
                    droppable = false,
                )
            }
        }
    }

    /** 切换 CarPlay 播放/暂停（续播前先让 QQ 音乐暂停并确保 CarPlay MainAudio 未被锁定）。 */
    fun toggleCarPlayPlayPause() {
        val cur = _nowPlaying.value
        if (!cur.isPlaying) {
            prepareHeadUnitForCarPlayResume()
        }
        sendCarPlayMediaKey(CarPlayMediaKey.PLAY_PAUSE)
    }

    /** 明确播放/续播 CarPlay（用于方向盘播放键及 MediaSession.play()，暂停态下优先续播 CarPlay）。 */
    fun sendCarPlayPlay() {
        prepareHeadUnitForCarPlayResume()
        sendCarPlayMediaKey(CarPlayMediaKey.PLAY)
    }

    /** 明确暂停 CarPlay（保持 activeAsMusicSource = true，仅手动切回才切 QQ 音乐）。 */
    fun sendCarPlayPause() {
        sendCarPlayMediaKey(CarPlayMediaKey.PAUSE)
    }

    fun sendCarPlayNextTrack() {
        sendCarPlayMediaKey(CarPlayMediaKey.NEXT_TRACK)
    }

    fun sendCarPlayPreviousTrack() {
        sendCarPlayMediaKey(CarPlayMediaKey.PREV_TRACK)
    }

    /** 通过 iAP2 `0x5003 SetNowPlayingInformation` 拖动 CarPlay 当前曲目进度并乐观同步本地进度锚点。 */
    fun seekCarPlayMediaTo(positionMs: Long) {
        val snap = _nowPlaying.value
        if (!snap.canSeek) return
        val clamped = positionMs.coerceAtLeast(0L)
        val dur = snap.effectiveDurationMs
        val bounded = if (dur > 0L) clamped.coerceIn(0L, dur) else clamped
        val nowRt = SystemClock.elapsedRealtime()
        _nowPlaying.update { cur ->
            if (!cur.canSeek) cur else cur.copy(elapsedMs = bounded, elapsedAnchorRealtimeMs = nowRt)
        }
        if (!stackInitialized) return
        iap2WifiScope.launch {
            if (stackInitialized) {
                iap2WifiSession.sendSeekElapsedTime(bounded)
            }
        }
    }

    private fun prepareHeadUnitForCarPlayResume() {
        sourceYieldCooldownUntilMs.set(0L)
        if (!contextAttached) return
        mainHandler.post {
            runCatching {
                (appContext as? CarMusicApp)?.playbackEngine?.suspendForExternalMediaTakeover()
            }
        }
        if (stackInitialized && _state.value.config.allowCarPlayMediaPlayback) {
            audioManager.applyRoutingConfigLive(_state.value.config.toAudioRoutingConfig())
            if (rtsp.eventChannel.isConnected) {
                scope.launch {
                    rtsp.eventChannel.sendChangeMainAudioMode(allowCarPlayMedia = true, reason = "ResumeCarPlayMedia")
                }
            }
        }
    }

    private fun ensureMusicServiceStartedForCarPlay() {
        if (!contextAttached) return
        mainHandler.post {
            runCatching {
                appContext.startService(Intent(appContext, CarMusicService::class.java))
            }
        }
    }

    private fun handleCarPlayAudioStreamActiveChanged(streamActive: Boolean) {
        val nowRt = SystemClock.elapsedRealtime()
        val allowCarPlayMedia = _state.value.config.allowCarPlayMediaPlayback
        if (streamActive && allowCarPlayMedia) {
            // 音频流走到此处说明已通过音频层 1.5s 尾包冷却并真实开轨发声，立即解除元数据冷却确保声画光源严格同步
            sourceYieldCooldownUntilMs.set(0L)
        }
        val prevActive = _nowPlaying.value.activeAsMusicSource
        _nowPlaying.update { cur ->
            cur.onAudioStreamActiveChanged(
                active = streamActive,
                allowAutoTakeover = allowCarPlayMedia,
                nowRealtimeMs = nowRt,
            )
        }
        if (!prevActive && _nowPlaying.value.activeAsMusicSource) {
            ensureMusicServiceStartedForCarPlay()
        }
    }

    private fun handleIncomingNowPlayingDelta(delta: CarPlayNowPlayingDelta) {
        val nowRt = SystemClock.elapsedRealtime()
        val inYieldCooldown = nowRt < sourceYieldCooldownUntilMs.get()
        val allowTakeover = _state.value.config.allowCarPlayMediaPlayback && !inYieldCooldown
        var prevSnap = CarPlayNowPlayingState()
        var nextSnap = CarPlayNowPlayingState()
        var hydratedFromCache: CachedCarPlayArtwork? = null
        // 使用 StateFlow.update 原子合入，彻底消除与异步封面补图 / 音频流状态回调的写覆写竞态
        _nowPlaying.update { prev ->
            prevSnap = prev
            hydratedFromCache = null
            var next = prev.applyDelta(
                delta = delta,
                nowRealtimeMs = nowRt,
                allowAutoTakeover = allowTakeover,
            )
            if (next.artworkTransferId >= 0 && (next.artworkFileUri.isBlank() || next.artworkIsFallback)) {
                val cached = synchronized(artworkCacheLock) {
                    recentArtworksByTransferId[next.artworkTransferId]
                }
                if (cached != null) {
                    hydratedFromCache = cached
                    next = next.applyArtwork(
                        transferId = next.artworkTransferId,
                        fileUri = cached.fileUri,
                        revision = cached.revision,
                    )
                }
            }
            nextSnap = next
            next
        }
        val prev = prevSnap
        val next = nextSnap
        val hydrated = hydratedFromCache
        if (hydrated != null) {
            latestArtworkBytesRef.set(hydrated.bytes)
            fallbackArtworkJob?.cancel()
            fallbackArtworkJob = null
        } else if (prev.artworkFileUri.isNotBlank() && next.artworkFileUri.isBlank()) {
            latestArtworkBytesRef.set(null)
        }
        if (!prev.activeAsMusicSource && next.activeAsMusicSource) {
            ensureMusicServiceStartedForCarPlay()
        }
        val trackChanged = next.trackSessionSeq != prev.trackSessionSeq
        // 仅当 CarPlay 已接管左侧音乐源或正在播放时，才向在线曲库补图，避免未接管的后台媒体外泄搜索
        val shouldLookupFallbackCover = (next.activeAsMusicSource || next.isPlaying) &&
            next.artworkFileUri.isBlank() &&
            (next.coverLookupTitle.isNotBlank() || next.coverLookupAlbum.isNotBlank() || (next.isLyricTitleStream && next.coverLookupArtist.isNotBlank()))
        if (shouldLookupFallbackCover) {
            val lookupKey = "${next.trackSessionSeq}|${next.coverLookupTitle}|${next.coverLookupAlbum}|${next.coverLookupArtist}|${next.isLyricTitleStream}"
            if (trackChanged || fallbackArtworkLookupKey != lookupKey) {
                scheduleFallbackArtworkLookupIfNeeded(
                    trackSessionSeq = next.trackSessionSeq,
                    lookupKey = lookupKey,
                    title = next.coverLookupTitle,
                    albumTitle = next.coverLookupAlbum,
                    artist = next.coverLookupArtist,
                    allowArtistOnlyFallback = next.isLyricTitleStream,
                )
            }
        } else if (next.artworkFileUri.isNotBlank() && !next.artworkIsFallback) {
            fallbackArtworkJob?.cancel()
            fallbackArtworkJob = null
            fallbackArtworkLookupKey = ""
        }
        val shouldLogNowPlaying = trackChanged ||
            delta.playbackStatus != null ||
            (next.isLyricTitleStream && !prev.isLyricTitleStream) ||
            (!next.isLyricTitleStream && delta.title != null)
        if (shouldLogNowPlaying) {
            appendLog(
                "[NowPlaying] ${next.playbackStatus} · ${next.displayTitle} - ${next.displayArtist}" +
                    (if (next.albumTitle.isNotBlank()) " 《${next.albumTitle}》" else "") +
                    (if (next.appName.isNotBlank()) " [${next.appName}]" else "") +
                    " (seq=${next.trackSessionSeq}, artId=${next.artworkTransferId}, hasArt=${next.artworkFileUri.isNotBlank()}, " +
                    "dur=${next.durationMs}ms, lyricMode=${next.isLyricTitleStream}, progOk=${next.hasReliableProgress})",
            )
        }
    }

    private fun handleIncomingArtworkBytes(transferId: Int, imageBytes: ByteArray) {
        if (!contextAttached || imageBytes.isEmpty()) return
        val rev = artworkRevisionSeq.incrementAndGet()
        val fileUri = writeArtworkCacheFile(imageBytes, rev)
        if (fileUri.isBlank()) return

        // 无论 0x5001 是否已先到，先落盘并缓存最近 4 张（防 Session 2 先于 0x5001 到达被永久丢弃）
        if (transferId >= 0) {
            synchronized(artworkCacheLock) {
                recentArtworksByTransferId.remove(transferId)
                recentArtworksByTransferId[transferId] = CachedCarPlayArtwork(
                    fileUri = fileUri,
                    bytes = imageBytes,
                    revision = rev,
                )
                while (recentArtworksByTransferId.size > MAX_CACHED_ARTWORKS) {
                    val oldestKey = recentArtworksByTransferId.keys.firstOrNull() ?: break
                    recentArtworksByTransferId.remove(oldestKey)
                }
            }
        }

        var applied = false
        _nowPlaying.update { cur ->
            val next = cur.applyArtwork(transferId = transferId, fileUri = fileUri, revision = rev)
            applied = (next.artworkRevision == rev && !next.artworkIsFallback)
            next
        }
        if (applied) {
            latestArtworkBytesRef.set(imageBytes)
            fallbackArtworkJob?.cancel()
            fallbackArtworkJob = null
        } else {
            appendLog("[NowPlaying] 暂存封面 id=$transferId (${imageBytes.size / 1024}KB，等待匹配 0x5001，当前 artId=${_nowPlaying.value.artworkTransferId})")
        }
    }

    /**
     * 二级在线曲库封面兜底：给原生 iAP2 Session 2 留足 1.0s 优先窗口；
     * 绑定稳定 [trackSessionSeq]（车载歌词刷屏期间绝不因歌词翻句取消任务），
     * 按「真歌名+歌手 → 专辑名+歌手 →（歌词模式下）精准歌手」三级查询 QQ 音乐曲库补图，绝不抢占原生高清封面。
     */
    private fun scheduleFallbackArtworkLookupIfNeeded(
        trackSessionSeq: Long,
        lookupKey: String,
        title: String,
        albumTitle: String,
        artist: String,
        allowArtistOnlyFallback: Boolean,
    ) {
        if (!contextAttached) return
        val queries = linkedSetOf<String>()
        if (title.isNotBlank()) {
            queries.add(listOf(title.trim(), artist.trim()).filter { it.isNotBlank() }.joinToString(" "))
        }
        if (albumTitle.isNotBlank()) {
            queries.add(listOf(albumTitle.trim(), artist.trim()).filter { it.isNotBlank() }.joinToString(" "))
        }
        if (allowArtistOnlyFallback && artist.isNotBlank()) {
            queries.add(artist.trim())
        }
        if (queries.isEmpty()) return

        fallbackArtworkLookupKey = lookupKey
        fallbackArtworkJob?.cancel()
        fallbackArtworkJob = scope.launch {
            delay(1_000L)
            val snap = _nowPlaying.value
            if (!snap.connected || snap.artworkFileUri.isNotBlank()) return@launch
            if (snap.trackSessionSeq != trackSessionSeq) return@launch
            val repo = (appContext as? CarMusicApp)?.repository ?: return@launch

            var matchedUrl = ""
            for (q in queries) {
                if (!isActive || fallbackArtworkLookupKey != lookupKey) return@launch
                val candidates = runCatching { repo.searchSongs(q, page = 1, pageSize = 8) }.getOrNull().orEmpty()
                if (!isActive || fallbackArtworkLookupKey != lookupKey) return@launch
                val hit = pickCarPlayFallbackCoverUrl(
                    title = title,
                    artist = artist,
                    candidates = candidates,
                    albumTitle = albumTitle,
                    allowArtistOnlyFallback = allowArtistOnlyFallback && title.isBlank() && albumTitle.isBlank(),
                )
                if (hit.isNotBlank()) {
                    matchedUrl = hit
                    break
                }
            }
            if (matchedUrl.isBlank() || !isActive || fallbackArtworkLookupKey != lookupKey) return@launch

            val rev = artworkRevisionSeq.incrementAndGet()
            var applied = false
            _nowPlaying.update { cur ->
                if (!cur.connected ||
                    cur.artworkFileUri.isNotBlank() ||
                    cur.trackSessionSeq != trackSessionSeq ||
                    fallbackArtworkLookupKey != lookupKey
                ) {
                    cur
                } else {
                    val next = cur.applyFallbackArtwork(url = matchedUrl, revision = rev)
                    applied = (next.artworkRevision == rev && next.artworkIsFallback)
                    next
                }
            }
            if (applied) {
                val label = title.ifBlank { albumTitle }.ifBlank { artist }
                appendLog("[NowPlaying] 原生封面未推送，已从在线曲库补全封面: $label")
            }
        }
    }

    private fun writeArtworkCacheFile(bytes: ByteArray, revision: Long): String {
        return try {
            val dir = File(appContext.cacheDir, "carplay_artwork")
            if (!dir.exists()) dir.mkdirs()
            val tmp = File(dir, "art_$revision.tmp")
            val dst = File(dir, "art_$revision.jpg")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(dst)) {
                dst.writeBytes(bytes)
                tmp.delete()
            }
            // 删除过期封面时严格保护当前展示文件及所有在途待匹配缓存引用，绝不误删
            val protectedPaths = HashSet<String>(MAX_CACHED_ARTWORKS + 2).apply {
                add(dst.absolutePath)
                _nowPlaying.value.artworkFileUri.takeIf { it.startsWith("file://") }?.let {
                    add(it.removePrefix("file://"))
                }
                synchronized(artworkCacheLock) {
                    recentArtworksByTransferId.values.forEach { entry ->
                        if (entry.fileUri.startsWith("file://")) {
                            add(entry.fileUri.removePrefix("file://"))
                        }
                    }
                }
            }
            val existing = dir.listFiles { f -> f.isFile && f.name.startsWith("art_") && f.name.endsWith(".jpg") }
                ?.sortedByDescending { it.lastModified() }
                .orEmpty()
            for (old in existing.drop(MAX_CACHED_ARTWORKS)) {
                if (old.absolutePath !in protectedPaths) {
                    runCatching { old.delete() }
                }
            }
            "file://${dst.absolutePath}"
        } catch (t: Throwable) {
            appendLog("[NowPlaying] ⚠️ 写入封面缓存失败: ${t.message}")
            ""
        }
    }

    /**
     * 对齐领克原厂 `handleSessionStart`（`RECORD` 完成后启动 iAP2-over-Wi-Fi），
     * 并附带 3 次退避重试（1.5s / 3.5s / 6.0s），防止首包早于 iOS 隧道初始化被吞；握手完成后自动退出 0 唤醒。
     */
    private fun scheduleIap2OverWifiStart(forceRestart: Boolean) {
        iap2StartRetryJob?.cancel()
        iap2StartRetryJob = iap2WifiScope.launch {
            delay(250L)
            if (!stackInitialized || !rtsp.eventChannel.isConnected) return@launch
            iap2WifiSession.start(forceRestart = forceRestart)
            val retryDelaysMs = longArrayOf(1_500L, 2_000L, 2_500L)
            for (waitMs in retryDelaysMs) {
                delay(waitMs)
                if (!stackInitialized || !rtsp.eventChannel.isConnected) return@launch
                if (iap2WifiSession.isDetectDone) return@launch
                if (!iap2WifiSession.resendDetectMagicIfNeeded()) return@launch
            }
        }
    }

    private fun resetNowPlayingOnDisconnect() {
        activeRtspSessionId.set(0L)
        iap2StartRequested.set(false)
        iap2StartRetryJob?.cancel()
        iap2StartRetryJob = null
        fallbackArtworkJob?.cancel()
        fallbackArtworkJob = null
        fallbackArtworkLookupKey = ""
        synchronized(artworkCacheLock) {
            recentArtworksByTransferId.clear()
        }
        latestArtworkBytesRef.set(null)
        _nowPlaying.value = CarPlayNowPlayingState()
        clearHudNavigationState(reason = "carplay_disconnect")
        deactivateClusterMap(reason = "carplay_disconnect", sendStopUi = false)
        if (stackInitialized) {
            iap2WifiScope.launch {
                if (stackInitialized) {
                    iap2WifiSession.stop()
                }
            }
        }
    }

    private fun handleIncomingRouteGuidanceUpdate(update: CarPlayRouteGuidanceUpdate) {
        if (!_state.value.config.syncNaviToHud) return
        val hasLaneOrStructMeta = update.guidanceState != null ||
            update.currentManeuverIndices != null ||
            update.currentLaneGuidanceIndex != null ||
            update.laneGuidanceTotalCount != null ||
            update.laneGuidanceShownInApp != null
        if (hasLaneOrStructMeta) {
            val rgKey = "st=${update.guidanceState?.raw},man=${update.currentManeuverIndices}," +
                "laneIdx=${update.currentLaneGuidanceIndex},laneTotal=${update.laneGuidanceTotalCount}," +
                "laneShown=${update.laneGuidanceShownInApp},src=${update.sourceName}"
            if (rgKey != lastHudRgLaneLogKey) {
                lastHudRgLaneLogKey = rgKey
                appendLog("[HUD-RG] 0x5201 $rgKey")
            }
        }
        val snap = naviAssembler.onRouteGuidanceUpdate(update) ?: return
        dispatchHudSnapshot(snap)
    }

    private fun handleIncomingRouteGuidanceManeuver(maneuver: CarPlayManeuverUpdate) {
        if (!_state.value.config.syncNaviToHud) return
        val snap = naviAssembler.onManeuverUpdate(maneuver) ?: return
        dispatchHudSnapshot(snap)
    }

    private fun handleIncomingLaneGuidance(lane: CarPlayLaneGuidanceUpdate) {
        if (!_state.value.config.syncNaviToHud) return
        if (lane.lanes.isNotEmpty()) {
            // 仅记录原始 0x5204 协议载荷，不在激活前做可能失准的预映射，避免诊断日志与最终高亮 ID 矛盾
            val detail = lane.lanes.joinToString(", ") { info ->
                "#${info.index}(st=${info.status},ang=${info.angles},hi=${info.highlightAngle})"
            }
            appendLog("[HUD-Lane] 0x5204 idx=${lane.index} raw=[$detail]")
        }
        val snap = naviAssembler.onLaneGuidanceUpdate(lane) ?: return
        dispatchHudSnapshot(snap)
    }

    private fun dispatchHudSnapshot(snap: CarPlayHudSnapshot) {
        _hudNavi.value = snap
        val myEpoch = hudDesiredEpoch.incrementAndGet()
        val myCancelEpoch = hudSessionCancelEpoch.get()
        val summary = if (snap.active) snap.toBriefSummary() else ""
        val diagKey = snap.toDiagnosticLogKey()
        if (diagKey != lastHudLogKey) {
            lastHudLogKey = diagKey
            if (snap.active) {
                val clearTag = if (snap.laneClearReason.isNotBlank()) ", clear=${snap.laneClearReason}" else ""
                appendLog(
                    "[HUD] 分发 CarPlay 导航 [st=${snap.naviStatus}, manIdx=${snap.activeManeuverIndex}, " +
                        "rawMan=${snap.appleManeuverType}, tbt=${snap.tbtArrowId}, " +
                        "dist=${snap.nextTurnDistValue}/${snap.nextTurnDistUnit}, " +
                        "laneIdx=${snap.activeLaneGuidanceIndex}, lanes=${snap.laneArrows}$clearTag]",
                )
            } else {
                appendLog("[HUD] CarPlay 导航已结束，同步清除 AR-HUD 与仪表显示")
            }
        }
        _state.update { cur ->
            val nextPushText = if (snap.active) {
                cur.hudPushStatusText.takeIf { it.startsWith("已推送至车机") } ?: "正在同步：$summary"
            } else {
                ""
            }
            if (cur.hudNaviSummary == summary && cur.hudPushStatusText == nextPushText) {
                cur
            } else {
                cur.copy(
                    hudNaviSummary = summary,
                    hudPushStatusText = nextPushText,
                )
            }
        }
        if (snap.active) {
            ensureHudHeartbeatRunning()
        } else {
            stopHudHeartbeat()
        }
        // 使用单路串行 conflated 消费者提交，绝不 cancel 正在进行的桥接握手或 Binder 写入
        hudWorkWorker.submit(
            PendingHudWork.Push(
                snapshot = snap,
                summary = summary,
                pushEpoch = myEpoch,
                cancelEpoch = myCancelEpoch,
            ),
        )
    }

    private fun ensureHudHeartbeatRunning() {
        if (hudHeartbeatJob?.isActive == true) return
        hudHeartbeatJob = scope.launch {
            while (isActive) {
                delay(4_000L)
                val curSnap = _hudNavi.value
                if (!curSnap.active || !_state.value.config.syncNaviToHud) {
                    break
                }
                hudWorkWorker.submit(
                    PendingHudWork.Push(
                        snapshot = curSnap,
                        summary = curSnap.toBriefSummary(),
                        pushEpoch = hudDesiredEpoch.get(),
                        cancelEpoch = hudSessionCancelEpoch.get(),
                    ),
                )
            }
        }
    }

    private fun stopHudHeartbeat() {
        hudHeartbeatJob?.cancel()
        hudHeartbeatJob = null
    }

    private suspend fun executeHudWork(work: PendingHudWork) {
        when (work) {
            is PendingHudWork.Clear -> {
                val bridge = hudBridge ?: return
                bridge.clearNavigation(work.reason)
            }

            is PendingHudWork.Push -> {
                val bridge = hudBridge ?: if (contextAttached) {
                    LynkHudBridgeClient(context = appContext, log = ::appendLog).also { hudBridge = it }
                } else {
                    return
                }
                val naviAppType = _state.value.config.hudNaviCardStyle.naviAppType
                val (ok, detail) = if (work.snapshot.active) {
                    bridge.pushSnapshot(
                        work.snapshot,
                        naviAppType = naviAppType,
                        // 仅在会话被明确终止或用户关闭同步开关时中止写入；正常高频新帧到达不中断正在进行的首次建连握手
                        stillValid = {
                            hudSessionCancelEpoch.get() == work.cancelEpoch &&
                                _state.value.config.syncNaviToHud
                        },
                    )
                } else {
                    bridge.clearNavigation("navi_ended")
                }
                if (hudDesiredEpoch.get() != work.pushEpoch) return
                val pushText = when {
                    !work.snapshot.active -> ""
                    ok && detail.startsWith("stale") -> ""
                    ok && (detail == "OK_NO_LANE_PROP" || detail == "unchanged_no_lane_prop") ->
                        "已推送至车机（无车道属性写权限）：${work.summary}"
                    ok -> "已推送至车机：${work.summary}"
                    else -> "车机 VHAL 写入未成功：$detail"
                }
                _state.update { cur ->
                    if (cur.hudBridgeReady == bridge.isReady && cur.hudPushStatusText == pushText) {
                        cur
                    } else {
                        cur.copy(
                            hudBridgeReady = bridge.isReady,
                            hudPushStatusText = pushText,
                        )
                    }
                }
                if (!ok) {
                    appendLog("[HUD] ⚠️ VHAL 推送失败: $detail")
                }
            }
        }
    }

    private fun clearHudNavigationState(reason: String) {
        hudDesiredEpoch.incrementAndGet()
        hudSessionCancelEpoch.incrementAndGet()
        stopHudHeartbeat()
        hudDemoJob?.cancel()
        hudDemoJob = null
        val clearedSnap = naviAssembler.reset()
        _hudNavi.value = CarPlayHudSnapshot()
        lastHudLogKey = ""
        lastHudRgLaneLogKey = ""
        _state.update { it.copy(hudNaviSummary = "", hudPushStatusText = "") }
        if (clearedSnap != null || hudBridge != null) {
            hudWorkWorker.submit(PendingHudWork.Clear(reason = reason))
        }
    }

    fun setRouteCarPlayMediaToSaf712(useSaf: Boolean) {
        updateConfig { it.copy(routeCarPlayMediaToSaf712 = useSaf) }
        val liveCfg = _state.value.config.toAudioRoutingConfig()
        if (stackInitialized) {
            audioManager.applyRoutingConfigLive(liveCfg)
        }
        val msg = if (useSaf) {
            "CarPlay 媒体走开源 SAF 7.1.2 全景声已开启 (bus3，免重连实时生效)"
        } else {
            "CarPlay 媒体已切回立体声直通 (bus0，免重连实时生效)"
        }
        appendLog("[Audio] $msg")
        _state.update { it.copy(actionFeedback = msg) }
    }

    /**
     * 轻量刷新已配对蓝牙设备列表与经典蓝牙在线态（供「切换设备」弹窗实时展示）。
     */
    fun refreshBondedPhones() {
        if (!contextAttached) return
        scope.launch {
            if (!ensureStackInitialized()) return@launch
            val btOn = iap2.isBluetoothOn()
            val phones = iap2.listBondedDevices()
            _state.update { it.copy(btEnabled = btOn, bondedPhones = phones) }
        }
    }

    /**
     * 供车机桌面调用：进入桌面后若配置已通过且开启了自动连接，则静默启动无线 CarPlay 守候。
     * 若服务已处于运行态但车机休眠/超时导致热点被关闭或蓝牙线程未激活，则自动检活修复。
     * 若用户刚刚主动点了「断开连接」（`userDisconnected == true`），则尊重用户意图不再偷偷自动回连。
     */
    fun ensureAutoConnectOnLauncher() {
        if (!contextAttached) return
        val cur = _state.value
        if (!cur.config.enabled || !cur.config.autoConnectOnLauncherStart || cur.userDisconnected) return
        if (cur.busy) return

        if (cur.serviceRunning) {
            if (!cur.isCarPlayConnected && stackInitialized) {
                scope.launch {
                    if (!_state.value.serviceRunning || _state.value.isCarPlayConnected || _state.value.userDisconnected) {
                        return@launch
                    }
                    if (!rtsp.isRunning) {
                        rtsp.start()
                    }
                    if (!softAp.isHotspotAlive()) {
                        ensureSoftApAliveForHandoff("桌面恢复检活 5GHz 热点")
                    }
                    if (!iap2.isHealthyRunning() && iap2.isBluetoothOn()) {
                        appendLog("[BT] 桌面恢复检活：蓝牙已就绪但 iAP2 守候未激活，自动拉起…")
                        val target = _state.value.config.targetPhoneMac.takeIf { it.isNotBlank() }
                        iap2.start(target)
                    }
                }
            }
            return
        }

        scope.launch {
            if (!ensureStackInitialized()) return@launch
            if (!_state.value.environmentProbed) {
                probeEnvironmentSync()
            }
            val latest = _state.value
            if (latest.isConfiguredReady &&
                latest.config.autoConnectOnLauncherStart &&
                !latest.userDisconnected &&
                !latest.serviceRunning
            ) {
                startWirelessStackInternal(reason = "车机桌面自动守候")
            }
        }
    }

    fun startServiceNow() {
        if (!contextAttached) return
        _state.update { it.copy(userDisconnected = false, switchingToDeviceName = "") }
        scope.launch {
            if (!ensureStackInitialized()) return@launch
            rtsp.clearPeerCooldown()
            iap2.clearBlockedDevices()
            startWirelessStackInternal(reason = "手动启动无线 CarPlay")
        }
    }

    fun reconnectNow() {
        if (!contextAttached) return
        _state.update { it.copy(userDisconnected = false, switchingToDeviceName = "") }
        scope.launch {
            if (!ensureStackInitialized()) return@launch
            rtsp.clearPeerCooldown()
            iap2.clearBlockedDevices()
            val cur = _state.value
            if (!cur.serviceRunning) {
                startWirelessStackInternal(reason = "等待页重新连接")
            } else {
                if (!rtsp.isRunning) {
                    rtsp.start()
                }
                val apAlive = ensureSoftApAliveForHandoff("手动点击重新连接")
                if (apAlive == null) {
                    _state.update { it.copy(actionFeedback = "5GHz 无线热点未能拉起，请检查系统权限后重试") }
                }
                if (!iap2.isHealthyRunning()) {
                    val btOn = iap2.isBluetoothOn()
                    val phones = iap2.listBondedDevices()
                    _state.update { it.copy(btEnabled = btOn, bondedPhones = phones) }
                    appendLog("[BT] 检测到蓝牙守候未激活 (btOn=$btOn)，重新拉起 iAP2 守候…")
                    iap2.start(cur.config.targetPhoneMac.takeIf { it.isNotBlank() })
                } else {
                    appendLog("[BT] 主动唤醒蓝牙 iAP2 重新寻机…")
                    iap2.triggerImmediateRetry()
                }
                if (rtsp.eventChannel.isConnected) {
                    rtsp.eventChannel.sendRequestUi()
                    rtsp.eventChannel.sendForceKeyFrame()
                }
            }
        }
    }

    /**
     * 优雅断开当前 CarPlay 连接：
     * - 剔除热点 STA + 断开 RTSP/音视频/蓝牙会话 + 关闭本次无线热点，确保 iPhone 端立即干净退出 CarPlay；
     * - 置 `userDisconnected = true`，防止 2 秒后又自动重连回去；用户随时可点「重新连接」或「切换设备」再连。
     */
    fun disconnectCurrentCarPlay() {
        if (!stackInitialized) return
        scope.launch {
            _state.update { it.copy(busy = true) }
            try {
                val prevName = _state.value.connectedDeviceName.ifBlank { "当前设备" }
                appendLog("========== 用户主动断开 CarPlay ($prevName) ==========")
                softAp.disconnectAllStations()
                stopWirelessStackLocked(markUserDisconnected = true)
                _state.update {
                    it.copy(
                        actionFeedback = "已断开 $prevName 的无线 CarPlay 连接（可随时重连或切换其他设备）",
                    )
                }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    /**
     * 切换连接至指定已配对 iPhone：
     * - 更新持久化目标设备 MAC；
     * - 若当前已连接其他设备，立即断开旧设备会话、踢下旧 STA 并施加 25s 防回抢冷却，无需重启热点即可秒连新设备；
     * - 若无线通道未运行，自动拉起 5GHz 热点 + RTSP + 蓝牙向目标设备建连。
     */
    fun switchToDevice(phone: BondedPhone) {
        if (!contextAttached) return
        scope.launch {
            if (!ensureStackInitialized()) return@launch
            if (_state.value.busy) return@launch
            _state.update {
                it.copy(
                    busy = true,
                    userDisconnected = false,
                    lastError = "",
                    switchingToDeviceName = phone.name,
                    actionFeedback = "正在切换连接至 ${phone.name}…",
                )
            }
            try {
                val prevMac = _state.value.connectedDeviceMac.ifBlank { _state.value.config.targetPhoneMac }
                val isSameConnected = _state.value.isCarPlayConnected &&
                    prevMac.equals(phone.address, ignoreCase = true)

                val updatedConfig = _state.value.config.copy(targetPhoneMac = phone.address)
                EmbeddedCarPlayPrefs.save(appContext, updatedConfig)
                _state.update { it.copy(config = updatedConfig) }

                if (isSameConnected) {
                    appendLog("[Switch] 当前已连接 ${phone.name}，刷新关键帧")
                    _state.update {
                        it.copy(
                            switchingToDeviceName = "",
                            actionFeedback = "当前已连接 ${phone.name}",
                        )
                    }
                    sendForceKeyFrame()
                    return@launch
                }

                if (!_state.value.environmentProbed) {
                    probeEnvironmentSync()
                }
                val readiness = _state.value.readiness
                if (!readiness.isReady) {
                    val msg = readiness.missingReasons.firstOrNull() ?: "CarPlay 配置尚未通过"
                    _state.update {
                        it.copy(
                            switchingToDeviceName = "",
                            lastError = msg,
                            actionFeedback = msg,
                        )
                    }
                    return@launch
                }

                appendLog("========== 切换无线 CarPlay 目标设备 -> ${phone.name} (${phone.address}) ==========")
                val isDifferentPrev = prevMac.isNotBlank() && !prevMac.equals(phone.address, ignoreCase = true)

                if (_state.value.serviceRunning && _state.value.softApInfo != null) {
                    // 先确保 5GHz 热点与 RTSP 监听均处于活跃态（防止休眠/超时关停后切设备无响应）
                    if (!rtsp.isRunning) {
                        rtsp.start()
                    }
                    ensureSoftApAliveForHandoff("切换连接至 ${phone.name}")
                    // 热点与 RTSP 监听已就绪：踢旧 STA + 冷却旧 IP + 切换蓝牙目标 MAC，免重启热点秒切！
                    resetNowPlayingOnDisconnect()
                    softAp.disconnectAllStations()
                    rtsp.disconnectActiveClients(cooldownPeerIpMs = if (isDifferentPrev) 25_000L else 0L)
                    _state.update {
                        it.copy(
                            connectedDeviceMac = "",
                            connectedDeviceName = "",
                            videoStats = VideoStats(),
                            audioStats = AudioStats(),
                            rtspSession = RtspSessionState(),
                        )
                    }
                    if (!iap2.isHealthyRunning()) {
                        iap2.start(phone.address)
                    } else {
                        iap2.switchTargetDevice(
                            newTargetMac = phone.address,
                            cooldownOldMac = if (isDifferentPrev) prevMac else null,
                            cooldownMs = 25_000L,
                        )
                    }
                } else {
                    // 通道未启动：直接按新目标 MAC 启动完整无线栈
                    rtsp.clearPeerCooldown()
                    iap2.clearBlockedDevices()
                    _state.update { it.copy(busy = false) }
                    startWirelessStackInternal(reason = "切换连接至 ${phone.name}")
                    return@launch
                }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    fun stopServiceNow() {
        if (!stackInitialized) return
        scope.launch {
            _state.update { it.copy(busy = true) }
            try {
                softAp.disconnectAllStations()
                stopWirelessStackLocked(markUserDisconnected = true)
                _state.update { it.copy(actionFeedback = "无线 CarPlay 通道已停止") }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    fun playHeadrestNaviTestTone() {
        if (!contextAttached) return
        scope.launch {
            if (!ensureStackInitialized()) return@launch
            audioManager.playHeadrestNaviTestTone { resultMsg ->
                _state.update { it.copy(actionFeedback = resultMsg) }
            }
        }
    }

    fun attachVideoSurface(surface: Surface?) {
        synchronized(surfaceLock) {
            currentSurface = surface
        }
        if (!stackInitialized) return
        surfaceScope.launch {
            val stillActive = synchronized(surfaceLock) { currentSurface === surface }
            if (!stillActive) return@launch
            videoDecoder.setSurface(surface)
            if (surface != null && rtsp.eventChannel.isConnected) {
                rtsp.eventChannel.sendForceKeyFrame()
            }
        }
    }

    /**
     * 按 Surface 实例精准有序解绑画布：
     * 1. 通过单线程 [surfaceScope] 与 [surfaceLock] 保证绑定/解绑严格 FIFO 串行，绝不会旧解绑后跑反杀新画布；
     * 2. 当 [releaseSurface] 为 true 时，等待解码器完成解绑后再安全释放旧 Surface，防止释放解码器仍在使用的画布。
     */
    fun detachVideoSurface(expectedSurface: Surface?, releaseSurface: Boolean = false) {
        // 传入 null 代表调用方 holder 已清空，绝不误解绑其他画布正在使用的有效 Surface
        if (expectedSurface == null) return
        val shouldClearNow = synchronized(surfaceLock) {
            if (currentSurface !== expectedSurface) {
                false
            } else {
                currentSurface = null
                true
            }
        }
        if (!stackInitialized) {
            if (releaseSurface) runCatching { expectedSurface.release() }
            return
        }
        surfaceScope.launch {
            if (shouldClearNow) {
                val stillCleared = synchronized(surfaceLock) { currentSurface == null }
                if (stillCleared) {
                    videoDecoder.setSurface(null)
                }
            }
            if (releaseSurface) {
                runCatching { expectedSurface.release() }
            }
        }
    }

    fun sendForceKeyFrame() {
        if (!stackInitialized) return
        scope.launch {
            if (rtsp.eventChannel.isConnected) {
                rtsp.eventChannel.sendForceKeyFrame()
            }
        }
    }

    /** 向 iPhone 下发原厂 `requestUI` 指令，返回 CarPlay 主界面并刷新一帧。 */
    fun requestCarPlayHomeUi() {
        if (!stackInitialized) return
        scope.launch {
            if (rtsp.eventChannel.isConnected) {
                rtsp.eventChannel.sendRequestUi()
                rtsp.eventChannel.sendForceKeyFrame()
            }
        }
    }

    fun onVideoTouch(xPx: Float, yPx: Float, viewW: Int, viewH: Int, pressed: Boolean) {
        if (!stackInitialized || !rtsp.eventChannel.isConnected) return
        val normX = if (viewW > 0) (xPx / viewW).coerceIn(0f, 1f) else 0f
        val normY = if (viewH > 0) (yPx / viewH).coerceIn(0f, 1f) else 0f
        val report = CarPlayHidTouch.buildReport(normX, normY, pressed)
        rtsp.eventChannel.sendHidReport(CarPlayInfoBuilder.TOUCHSCREEN_HID_UUID, report)
    }

    private fun probeEnvironmentSync() {
        val uid = CarPlayShellHelper.currentUserId()
        val installed = CarPlayShellHelper.isOemCarPlayInstalled(appContext)
        val oemEnabled = if (installed) CarPlayShellHelper.isOemCarPlayEnabled(appContext, uid) else false
        val oemRunning = if (installed) CarPlayShellHelper.isOemCarPlayRunning(appContext) else false
        val btOn = iap2.isBluetoothOn()
        val phones = iap2.listBondedDevices()
        val mfiInfo = MfiCoprocessor.probe()
        val mfiReady = mfiInfo != null && mfiInfo.certLength > 0
        _state.update {
            it.copy(
                userId = uid,
                environmentProbed = true,
                mfiInfo = mfiInfo,
                mfiReady = mfiReady,
                oemCarPlayInstalled = installed,
                oemCarPlayEnabled = oemEnabled,
                oemCarPlayRunning = oemRunning,
                btEnabled = btOn,
                bondedPhones = phones,
            )
        }
    }

    /**
     * 实时校验 5GHz `wlan1` 热点是否仍在运行；若系统因休眠或超时自动关闭了 SoftAP，
     * 立即原地重新拉起 5GHz 热点并刷新 `_carplay._tcp` mDNS 广播，防止向 iPhone 下发已失效热点凭据。
     */
    private fun ensureSoftApAliveForHandoff(reason: String): SoftApInfo? {
        if (!stackInitialized) return null
        val snapshot = _state.value
        if (!snapshot.serviceRunning) {
            return snapshot.softApInfo ?: softAp.activeInfo
        }
        synchronized(softApLock) {
            val cur = _state.value
            if (!cur.serviceRunning) {
                return cur.softApInfo ?: softAp.activeInfo
            }
            val cached = cur.softApInfo ?: softAp.activeInfo
            if (cached != null && !cached.ipv6LinkLocal.isNullOrBlank() && softAp.isHotspotAlive(cached.iface)) {
                return cached
            }

            appendLog("[WiFi] ⚠️ 检测到 5GHz wlan1 热点已被系统休眠/超时关闭，正在自动重新拉起 ($reason) ...")
            val (ssid, pass) = EmbeddedCarPlayPrefs.getOrCreateApCredentials(appContext)
            val refreshed = softAp.start5GhzAp(
                ssid = ssid,
                passphrase = pass,
                preferredChannel = cur.config.apChannel,
                shareHeadUnitInternet = cur.config.shareHeadUnitInternet,
            )
            if (refreshed == null) {
                appendLog("[WiFi] ❌ 自动重拉 5GHz wlan1 热点失败 ($reason)")
                _state.update { it.copy(softApInfo = null) }
                return null
            }
            if (!rtsp.isRunning) {
                rtsp.start()
            }
            mdns.start(
                serviceName = "LynkCarPlay",
                port = RTSP_PORT,
                deviceMac = refreshed.bssid,
                pairingUuid = pairingUuid,
            )
            _state.update {
                it.copy(
                    softApInfo = refreshed,
                    mdnsActive = true,
                    lastError = "",
                )
            }
            appendLog("[WiFi] ✅ 5GHz wlan1 热点已自动恢复就绪: ssid=${refreshed.ssid} ch=${refreshed.channel}")
            return refreshed
        }
    }

    private fun startWirelessStackInternal(reason: String) {
        if (!ensureStackInitialized()) return
        if (!stackBusyFlag.compareAndSet(false, true)) return
        _state.update { it.copy(busy = true, lastError = "") }
        try {
            probeEnvironmentSync()
            val cur = _state.value
            val readiness = cur.readiness
            if (!readiness.isReady) {
                val msg = readiness.missingReasons.firstOrNull() ?: "CarPlay 配置尚未通过"
                appendLog("[Start] 阻止启动 ($reason): $msg")
                _state.update { it.copy(lastError = msg, actionFeedback = msg) }
                return
            }

            if (cur.oemCarPlayRunning) {
                CarPlayShellHelper.disableOemCarPlay(appContext)
                Thread.sleep(350)
            }

            appendLog("========== 启动内嵌无线 CarPlay ($reason, ${cur.config.displayPreset.widthPx}×${cur.config.displayPreset.heightPx}) ==========")
            _state.update { it.copy(serviceRunning = true, lastError = "") }

            val rtspOk = rtsp.start()
            if (!rtspOk) {
                val err = "RTSP:7000 控制面端口占用，启动失败"
                appendLog("[Start] ❌ $err")
                _state.update { it.copy(serviceRunning = false, lastError = err, actionFeedback = err) }
                return
            }

            val (ssid, pass) = EmbeddedCarPlayPrefs.getOrCreateApCredentials(appContext)
            val apInfo = synchronized(softApLock) {
                softAp.start5GhzAp(
                    ssid = ssid,
                    passphrase = pass,
                    preferredChannel = cur.config.apChannel,
                    shareHeadUnitInternet = cur.config.shareHeadUnitInternet,
                )
            }
            if (apInfo == null) {
                val err = "5GHz wlan1 无线热点拉起失败，请检查 Root/系统权限"
                appendLog("[Start] ❌ $err")
                rtsp.stop()
                _state.update { it.copy(serviceRunning = false, softApInfo = null, lastError = err, actionFeedback = err) }
                return
            }

            mdns.start(
                serviceName = "LynkCarPlay",
                port = RTSP_PORT,
                deviceMac = apInfo.bssid,
                pairingUuid = pairingUuid,
            )

            val netSummary = when {
                apInfo.internetShared && apInfo.reusedSystemHotspot -> "已复用车载有网热点 (${apInfo.ssid})"
                apInfo.internetShared -> "已开启车机网络共享 (${apInfo.ssid})"
                cur.config.shareHeadUnitInternet -> "仅本地通道（当前热点未获得网关）"
                else -> "仅本地通道（手机走自身流量）"
            }
            _state.update {
                it.copy(
                    softApInfo = apInfo,
                    mdnsActive = true,
                    actionFeedback = "5GHz 无线通道已就绪 · $netSummary，正在静默等待 iPhone 接入",
                )
            }

            audioManager.probeOutputBuses()
            iap2.start(cur.config.targetPhoneMac.takeIf { it.isNotBlank() })
        } finally {
            stackBusyFlag.set(false)
            _state.update { it.copy(busy = false) }
        }
    }

    private fun stopWirelessStackLocked(markUserDisconnected: Boolean = false) {
        appendLog("========== 停止内嵌无线 CarPlay 服务 ==========")
        // 先置 serviceRunning=false，阻止并发预热协程在停止过程中再次拉起 5GHz 热点
        _state.update { it.copy(serviceRunning = false, userDisconnected = markUserDisconnected) }
        resetNowPlayingOnDisconnect()
        iap2.stop()
        mdns.stop()
        rtsp.stop()
        audioManager.stopAll()
        videoDecoder.release()
        val bridgeToRelease = hudBridge
        if (bridgeToRelease != null) {
            hudPushScope.launch {
                bridgeToRelease.releaseLockedAndStop()
                _state.update { it.copy(hudBridgeReady = false, hudPushStatusText = "") }
            }
        }
        synchronized(softApLock) {
            softAp.stopAp()
        }
        _state.update {
            it.copy(
                serviceRunning = false,
                softApInfo = null,
                mdnsActive = false,
                iap2Stage = Iap2Stage.IDLE,
                rtspSession = RtspSessionState(),
                videoStats = VideoStats(),
                audioStats = AudioStats(),
                connectedDeviceMac = "",
                connectedDeviceName = "",
                switchingToDeviceName = "",
                userDisconnected = markUserDisconnected,
                lastError = "",
            )
        }
    }
}
