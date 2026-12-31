package com.qqmusic.car.player

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioTrack
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.util.Log
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.audio.DefaultAudioTrackProvider
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.qqmusic.car.cache.AppMemoryCacheRegistry
import com.qqmusic.car.carplay.EmbeddedCarPlayManager
import com.qqmusic.car.data.AudioQuality
import com.qqmusic.car.data.LrcParser
import com.qqmusic.car.data.LyricLine
import com.qqmusic.car.data.PlayUrlResult
import com.qqmusic.car.data.PlaybackSnapshot
import com.qqmusic.car.data.QqHttp
import com.qqmusic.car.data.QqMusicRepository
import com.qqmusic.car.data.QqSessionStore
import com.qqmusic.car.data.Song
import com.qqmusic.car.data.FormatUtils
import com.qqmusic.car.spatial.CarEqAudioProcessor
import com.qqmusic.car.spatial.EqGenreResolver
import com.qqmusic.car.spatial.EqLiveBadgeState
import com.qqmusic.car.spatial.SongGenreInfo
import com.qqmusic.car.spatial.CarSpatialAudioProcessor
import com.qqmusic.car.spatial.DynamicLruCacheEvictor
import com.qqmusic.car.spatial.EqAwareAudioSink
import com.qqmusic.car.spatial.EqConfig
import com.qqmusic.car.spatial.EqResponseMath
import com.qqmusic.car.spatial.Multichannel48kResamplerProcessor
import com.qqmusic.car.spatial.NativeFlacAudioRenderer
import com.qqmusic.car.spatial.NativeVorbisAudioRenderer
import com.qqmusic.car.spatial.PreSpatial48kResamplerProcessor
import com.qqmusic.car.spatial.ResolvedSpatialDecision
import com.qqmusic.car.spatial.SpatialCapabilityReport
import com.qqmusic.car.spatial.SpatialConfig
import com.qqmusic.car.spatial.SpatialDeviceProbe
import com.qqmusic.car.spatial.SpatialEngineType
import com.qqmusic.car.spatial.SpatialLayout
import com.qqmusic.car.spatial.SpatialRoutingMode
import com.qqmusic.car.spatial.SpatialSchemeMode
import com.qqmusic.car.spatial.SpatialSourceCategory
import com.qqmusic.car.spatial.TrackVolumeBalanceState
import com.qqmusic.car.spatial.TrackVolumeBalancer
import com.qqmusic.car.spatial.TrackVolumeMeta
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.random.Random

enum class RepeatMode(val label: String) {
    LIST("列表循环"),
    SINGLE("单曲循环"),
    SHUFFLE("随机播放"),
}

/**
 * 高频播放进度与当前歌词行独立状态（每 250ms 仅由进度条与歌词视图局部订阅，避免根界面整树重组）。
 */
@Immutable
data class PlaybackProgressState(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val currentLyricIndex: Int = -1,
)

@Immutable
data class PlaybackUiState(
    val queue: List<Song> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val isRadioMode: Boolean = false,
    val durationMs: Long = 0L,
    val activeQuality: AudioQuality? = null,
    val activeSourceCategory: SpatialSourceCategory = SpatialSourceCategory.STANDARD_STEREO,
    val spatialDecision: ResolvedSpatialDecision? = null,
    val audioFormatSummary: String = "",
    val isNativeMultichannelSource: Boolean = false,
    val activeSpatialEngine: SpatialEngineType = SpatialEngineType.SAF_NATIVE,
    val spatialEngineRuntimeInfo: String = "",
    val activeSpatialLayout: SpatialLayout = SpatialLayout.STEREO_SPATIAL,
    val activeOutputBusLabel: String = "",
    val spatialNotice: String = "",
    /** 仅用于声场调校页「原声基准 A/B 对比」的临时内存态（不改动持久化路由规则）。 */
    val isSpatialBypassAudition: Boolean = false,
    /** 仅用于均衡器调音台「A/B 原声对比」的临时内存态（不改动持久化 EQ/等响度配置）。 */
    val isEqBypassAudition: Boolean = false,
    /** 当前实际执行 EQ 处理的真实音频采样率（Hz，0 表示暂无活跃播放流、界面显示 48kHz 参考）。 */
    val activeEqSampleRateHz: Int = 0,
    val repeatMode: RepeatMode = RepeatMode.LIST,
    val lyrics: List<LyricLine> = emptyList(),
    val statusMessage: String = "",
    val errorMessage: String = "",
    /** 面向用户的播放轻提示（例如「已帮你替换同版本音频」），配合单调递增序号触发悬浮 Toast。 */
    val playbackNotice: String = "",
    val playbackNoticeNonce: Long = 0L,
    // 下一首三级预加载实时状态（URL + 歌词 + Media3 磁盘热缓冲）
    val upcomingIndex: Int = -1,
    val isPreloadingNext: Boolean = false,
    val preloadedNextSongMid: String = "",
    val preloadedNextSongTitle: String = "",
    val preloadedNextQualityLabel: String = "",
    val preloadedNextCachedKb: Int = 0,
    /** 当前左侧音乐区是否由无线 CarPlay 音乐接管展示（含播放中与暂停态，仅手动切回/点播 QQ 音乐/断连时退出）。 */
    val isCarPlaySource: Boolean = false,
    val carPlayAppName: String = "",
    val carPlaySourceLabel: String = "",
) {
    val currentSong: Song?
        get() = queue.getOrNull(currentIndex)
}

/**
 * 车机播放核心引擎（由 Application 持有，CarMusicService 与 UI 共享）：
 * - 管理播放队列、下一首插播、队列删改与实时/预加载 vkey 解析；
 * - 三级下一首无缝预加载（URL 取票 + 歌词 + Media3 SimpleCache 300MB 磁盘热缓冲前 6MB 音频）；
 * - 车型专属音频总线定向绑定（`exoPlayer.setPreferredAudioDevice` 锁定 `bus3_system_sound_out` / `BUS21_DOLBY`）；
 * - 配置车机音频焦点、防断连噪音、网络唤醒锁与多声道原生/SAF/STFT 管线。
 */
@OptIn(UnstableApi::class)
/**
 * 线程安全的多消费者高精度歌词计时器注册表：
 * 不同界面/组件（主播放页、桌面三栏、桌面音频卡片、亮/暗同步歌词列表）各自持独立 `consumerId` 注册与注销，
 * 只要至少有一个歌词视图处于前台活跃状态，即维持 250ms 高精度切句，彻底消除单布尔开关互踩导致歌词冻死的问题。
 */
internal class LyricPrecisionConsumerRegistry {
    private val activeConsumers = mutableSetOf<String>()

    @Volatile
    var isHighPrecision: Boolean = false
        private set

    fun setConsumer(consumerId: String, active: Boolean): Boolean {
        val nowHigh = synchronized(activeConsumers) {
            if (active) activeConsumers.add(consumerId) else activeConsumers.remove(consumerId)
            activeConsumers.isNotEmpty()
        }
        isHighPrecision = nowHigh
        return nowHigh
    }
}

class CarPlaybackEngine(
    private val context: Context,
    private val repository: QqMusicRepository,
    private val sessionStore: QqSessionStore,
) {
    private val scopeExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Uncaught coroutine exception in CarPlaybackEngine", throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + scopeExceptionHandler)

    private data class PreloadedTrack(
        val songMid: String,
        val requestedQualityChain: List<AudioQuality>,
        val playInfo: PlayUrlResult,
        val lyrics: List<LyricLine>,
        val resolvedAtMs: Long,
        val cachedBytes: Long = 0L,
        val audioWarmed: Boolean = false,
    ) {
        fun isFresh(nowMs: Long = System.currentTimeMillis()): Boolean =
            (nowMs - resolvedAtMs) < PRELOAD_TTL_MS
    }

    private val _spatialCapability = MutableStateFlow(
        SpatialDeviceProbe.quickPlaceholder(sessionStore.current.spatialConfig.selectedVehicleId)
    )
    val spatialCapability: StateFlow<SpatialCapabilityReport> = _spatialCapability.asStateFlow()

    @Volatile
    private var initialProbeCompleted = false
    private var initialProbeJob: Job? = null

    @Volatile
    private var currentSourceCategory: SpatialSourceCategory = SpatialSourceCategory.STANDARD_STEREO

    @Volatile
    private var auditionBypassReference: Boolean = false

    @Volatile
    private var eqBypassAuditionReference: Boolean = false

    private val _eqBypassAuditionState = MutableStateFlow(false)
    /** 独立暴露给 EQ 控制台的实时 A/B 状态流（不被汽水极简模式底层冻结影响，解决 P1-16）。 */
    val eqBypassAuditionState: StateFlow<Boolean> = _eqBypassAuditionState.asStateFlow()

    private val _activeEqSampleRateHz = MutableStateFlow(0)
    /** 当前正在播放并执行 EQ 的真实采样率（Hz，0=无活跃流），驱动频响图精确同步采样率（解决 P1-05）。 */
    val activeEqSampleRateHz: StateFlow<Int> = _activeEqSampleRateHz.asStateFlow()

    private val _activeSongGenre = MutableStateFlow<SongGenreInfo?>(null)
    /** 当前播放歌曲的官方流派识别结果（独立状态流，驱动智能曲风 EQ 无损匹配与 UI 展示）。 */
    val activeSongGenre: StateFlow<SongGenreInfo?> = _activeSongGenre.asStateFlow()

    private val _eqLiveBadgeState = MutableStateFlow(
        sessionStore.currentEqConfig.buildLiveBadge(genre = null, isBypassAudition = false),
    )
    /** 播放页与顶栏「母带」旁局部订阅的轻量曲风 + 实际生效 EQ 微标流（0 全局重组）。 */
    val eqLiveBadgeState: StateFlow<EqLiveBadgeState> = _eqLiveBadgeState.asStateFlow()

    private val _activeVolumeBalance = MutableStateFlow(
        TrackVolumeBalancer.compute(
            enabled = sessionStore.currentEqConfig.volumeBalanceEnabled,
            targetLufs = sessionStore.currentEqConfig.volumeBalanceTargetLufs,
            meta = null,
            hasCurrentTrack = false,
            isMultichannelSource = false,
        ),
    )
    /** 当前播放曲目的固定音量均衡实时状态流（默认关闭，仅调音台局部订阅，0 全局重组）。 */
    val activeVolumeBalance: StateFlow<TrackVolumeBalanceState> = _activeVolumeBalance.asStateFlow()

    /** 已补查的曲目官方响度缓存（内存 LRU 256 槽，避免重复请求单曲详情）。 */
    private val trackVolumeMetaCache = object : LruCache<String, TrackVolumeMeta>(256) {}
    @Volatile
    private var activeVolumeSourceSong: Song? = null
    @Volatile
    private var activeTrackVolumeMeta: TrackVolumeMeta? = null
    @Volatile
    private var activeTrackIsMultichannelSource: Boolean = false
    private var volumeMetaFetchJob: Job? = null

    private val eqProcessor = CarEqAudioProcessor(
        onActiveSampleRateChanged = { sr ->
            _activeEqSampleRateHz.value = sr
            _state.update { if (it.activeEqSampleRateHz == sr) it else it.copy(activeEqSampleRateHz = sr) }
        },
    ).apply {
        updateConfig(sessionStore.currentEqConfig, bypassAudition = false)
    }

    private var lastProbedManualVehicleId: String = sessionStore.current.spatialConfig.selectedVehicleId

    private val spatialProcessor = CarSpatialAudioProcessor().apply {
        val initialCfg = sessionStore.current.spatialConfig
        val initialCap = _spatialCapability.value
        val initialDecision = initialCfg.resolve(currentSourceCategory, initialCap)
        val initialTransport = initialCap.resolveTransportLayout(initialDecision.resolvedLayout)
        updateRuntimeDecision(
            newConfig = initialCfg,
            decision = initialDecision,
            transportLayout = initialTransport,
            vorbisTargetChannels = initialDecision.vorbisMaxOutputChannels(initialCap),
            isVorbisActive = false,
        )
    }

    /**
     * 前置 2 声道 48 kHz 降采样处理器（仅在「离散多声道 >=6ch + SAF/STFT 上混」时激活）：
     * - 192kHz/96kHz 臻品母带先在 32-bit Float 域以 23-tap 线性相位抗混叠 FIR 抽取至 48kHz 再进 SAF 133 带，
     *   相比先跑 192kHz 513 带 × 10ch 再降采样回 48kHz，算力直降 4~5 倍且保留 24-bit 全动态范围；
     * - 2.0 立体声原声直通 / 2.0 空间增强 / 原生多声道直通 100% 旁路零介入。
     */
    private val preSpatial48kResampler = PreSpatial48kResamplerProcessor(spatialProcessor)

    /** 兜底后置多声道 48 kHz 重采样处理器（供原生 44.1kHz 多声道直通等未经过前置处理器的 >=6ch 场景适配 48kHz 总线）。 */
    private val multichannel48kResampler = Multichannel48kResamplerProcessor()

    /** 记录待绑定至 ExoPlayer / AudioTrack 的车机专属多声道总线，根治首次起播 exoInitialized==false 漏绑问题。 */
    @Volatile
    private var pendingPreferredAudioDevice: AudioDeviceInfo? = null

    private val _state = MutableStateFlow(
        PlaybackUiState(
            activeSourceCategory = currentSourceCategory,
            spatialDecision = spatialProcessor.activeDecision,
            activeSpatialEngine = spatialProcessor.activeEngineType,
            spatialEngineRuntimeInfo = spatialProcessor.activeEngineRuntimeInfo,
            activeSpatialLayout = spatialProcessor.activeTargetLayout,
        )
    )
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    init {
        // 必须位于 _state 与 eqProcessor 全部初始化之后，避免 Main.immediate 同步 collect 触发构造期 NPE
        scope.launch {
            sessionStore.eqConfigState.collect { cfg ->
                val curSong = _state.value.currentSong
                if (curSong != null && _activeSongGenre.value?.songMid != curSong.mid) {
                    _activeSongGenre.value = EqGenreResolver.fromGenreCode(curSong.mid, curSong.genreCode)
                }
                syncEffectiveEq(baseConfig = cfg)
            }
        }
    }

    private val _progressState = MutableStateFlow(PlaybackProgressState())
    val progressState: StateFlow<PlaybackProgressState> = _progressState.asStateFlow()

    /** 独立歌词高亮行索引流（保持 250ms 切句精度，但仅在真正切句时发射，避免 1Hz/4Hz 进度推进引发歌词列表重绘）。 */
    private val _lyricIndexState = MutableStateFlow(-1)
    val lyricIndexState: StateFlow<Int> = _lyricIndexState.asStateFlow()

    private var playJob: Job? = null
    private var lyricJob: Job? = null
    private var replacedLyricJob: Job? = null
    private var tickerJob: Job? = null
    private var radioAppendJob: Job? = null
    private var radioAdvanceJob: Job? = null
    private var preloadJob: Job? = null
    private val activePreloadWriter = AtomicReference<CacheWriter?>(null)
    private val preloadGeneration = AtomicLong(0L)
    private val radioSessionGen = AtomicLong(0L)
    private var snapshotJob: Job? = null
    private var vehicleProbeJob: Job? = null
    private var lastSnapshotSavedAtMs: Long = 0L
    private var pendingResumePositionMs: Long = 0L
    private var radioFetcher: (suspend (seedSongs: List<Song>, excludeMids: Set<String>) -> List<Song>)? = null
    private var defaultRadioFetcher: (suspend (seedSongs: List<Song>, excludeMids: Set<String>) -> List<Song>)? = null
    @Volatile
    private var exoInitialized = false

    val isExoInitialized: Boolean
        get() = exoInitialized

    /** 下一首预加载内存表（内存换 CPU：32 槽热缓存，来回切歌 0ms 零重复取票）。 */
    private val preloadCache = ConcurrentHashMap<String, PreloadedTrack>()
    /** 歌词内存 LRU 缓存（256 首，接入统一内存缓存注册表，切歌回听零重复网络/IO 与零 LRC 重解析）。 */
    private val lyricMemoryCache = object : LruCache<String, List<LyricLine>>(256) {}
    private var plannedNextIndex: Int = -1
    @Volatile
    private var userInteractedWithQueue = false

    private val lyricPrecisionRegistry = LyricPrecisionConsumerRegistry()

    @Volatile
    private var lyricTickerHighPrecision = false

    private data class ActivePipelineRoute(
        val spatialEngineOn: Boolean,
        val resolvedLayout: SpatialLayout,
        val transportLayout: SpatialLayout,
        val preferHighBitDepthFlac: Boolean,
        val vorbisTargetChannels: Int,
    )

    @Volatile
    private var sinkFloatOutputEnabled: Boolean = false

    @Volatile
    private var activePipelineRoute: ActivePipelineRoute? = null

    @Volatile
    private var nativeVorbisStreamSummary: String = ""

    @Volatile
    private var nativeVorbisMultichannelSource: Boolean = false

    private val audioFocusManager by lazy {
        CarAudioFocusManager(
            context = context,
            scope = scope,
            isPlayerPlaying = { exoInitialized && (exoPlayer.isPlaying || exoPlayer.playWhenReady) },
            getPlayerVolume = { if (exoInitialized) exoPlayer.volume else 1f },
            setPlayerVolume = { vol -> if (exoInitialized) exoPlayer.volume = vol },
            pausePlayerForFocusLoss = { if (exoInitialized) exoPlayer.pause() },
            resumePlayerAfterTransientLoss = { if (exoInitialized) exoPlayer.play() },
            shouldSuppressDuck = { EmbeddedCarPlayManager.isOwnPureMixNaviFocusActive() },
        )
    }

    init {
        AppMemoryCacheRegistry.register(
            name = "playback_lyric_and_preload",
            isImageCache = false,
            trimToFraction = { frac ->
                lyricMemoryCache.trimToSize((lyricMemoryCache.size() * frac).toInt().coerceAtLeast(8))
                trackVolumeMetaCache.trimToSize((trackVolumeMetaCache.size() * frac).toInt().coerceAtLeast(16))
                if (frac <= 0.25f && preloadCache.size > 8) {
                    val oldest = preloadCache.entries.sortedBy { it.value.resolvedAtMs }.take(preloadCache.size - 8)
                    oldest.forEach { preloadCache.remove(it.key) }
                }
            },
            clearAll = {
                lyricMemoryCache.evictAll()
                trackVolumeMetaCache.evictAll()
                preloadCache.clear()
            },
        )
        // 1. 主线程 <0.3ms 仅恢复 1 首当前曲目快显头，完整 120 首队列放后台 IO 异步加载
        runCatching { restoreQuickHeadSync() }
        scope.launch {
            restoreFullPlaybackSnapshotAsync()
        }
        // 2. 将耗时的 AudioManager + 多声道 AudioTrack 硬件探测彻底移出 Application.onCreate 主线程
        initialProbeJob = scope.launch {
            val vehicleId = sessionStore.current.spatialConfig.selectedVehicleId
            val fresh = withContext(Dispatchers.IO) {
                runCatching { SpatialDeviceProbe.probe(context, vehicleId) }.getOrNull()
            }
            if (fresh != null) {
                lastProbedManualVehicleId = vehicleId
                _spatialCapability.value = fresh
                applySpatialConfig(sessionStore.current.spatialConfig, allowReload = false)
            }
            initialProbeCompleted = true
        }
    }

    /**
     * 通知播放引擎某个界面消费端是否正在展示滚动歌词（按 [consumerId] 独立计数，避免多端互踩）：
     * - 至少有一个消费端活跃时立即切入 250ms 高精度切句，并在播放中立刻唤醒 ticker 刷新当前句；
     * - 全部消费端注销后回落至 1000ms 低耗心跳（仍持续更新歌词索引，杜绝切回歌词后静止不动）。
     */
    fun setLyricTickerHighPrecision(enabled: Boolean, consumerId: String = "default") {
        val wasHigh = lyricTickerHighPrecision
        val nowHigh = lyricPrecisionRegistry.setConsumer(consumerId, enabled)
        lyricTickerHighPrecision = nowHigh
        if (enabled && _state.value.isPlaying) {
            val pos = if (exoInitialized) exoPlayer.currentPosition.coerceAtLeast(0L) else _progressState.value.positionMs
            updatePositionAndLyric(pos, forceEmitProgress = false)
            // 由低频(1000ms)切入高频(250ms)时立即重启 ticker，打断剩余长休眠，零延迟跟唱
            if (!wasHigh && nowHigh) {
                startPositionTicker()
            }
        }
    }

    private fun fetchLyricWithCache(songMid: String): List<LyricLine> {
        lyricMemoryCache.get(songMid)?.let { return it }
        val parsed = runCatching { repository.getLyric(songMid) }.getOrDefault(emptyList())
        if (parsed.isNotEmpty()) {
            lyricMemoryCache.put(songMid, parsed)
        }
        return parsed
    }

    /** 主线程极速首帧恢复：仅读取单曲摘要（<0.3ms），冷启首帧零闪烁。 */
    private fun restoreQuickHeadSync() {
        val head = sessionStore.loadQuickPlaybackHead() ?: return
        val song = head.queue.firstOrNull() ?: return
        val restoredRepeat = RepeatMode.entries.firstOrNull { it.name == head.repeatModeName } ?: RepeatMode.LIST
        val durMs = song.durationSec * 1000L
        val safePos = head.positionMs.coerceIn(0L, durMs.takeIf { it > 0L } ?: Long.MAX_VALUE)
        pendingResumePositionMs = safePos
        _state.update {
            it.copy(
                queue = head.queue,
                currentIndex = 0,
                repeatMode = restoredRepeat,
                isRadioMode = head.isRadioMode,
                durationMs = durMs,
                statusMessage = "已恢复上次进度 · 轻触继续播放",
            )
        }
        _progressState.value = PlaybackProgressState(
            positionMs = safePos,
            durationMs = durMs,
            currentLyricIndex = -1,
        )
        _lyricIndexState.value = -1
        refreshSongGenreFor(song)
        updateTrackVolumeContext(
            effectiveSong = song,
            isMultichannelSource = false,
            allowAsyncLookup = false,
        )
    }

    /** 后台 IO 线程异步恢复完整 120 首历史队列（若用户在恢复完成前已手动切歌，自动放弃覆盖）。 */
    private suspend fun restoreFullPlaybackSnapshotAsync() {
        val snap = withContext(Dispatchers.IO) {
            runCatching { sessionStore.loadPlaybackSnapshot() }.getOrNull()
        } ?: return
        if (userInteractedWithQueue) return
        val song = snap.queue.getOrNull(snap.currentIndex) ?: return
        val restoredRepeat = RepeatMode.entries.firstOrNull { it.name == snap.repeatModeName } ?: RepeatMode.LIST
        val durMs = song.durationSec * 1000L
        val curPos = if (exoInitialized && exoPlayer.currentMediaItem != null) {
            exoPlayer.currentPosition.coerceAtLeast(0L)
        } else {
            snap.positionMs.coerceIn(0L, durMs.takeIf { it > 0L } ?: Long.MAX_VALUE)
        }
        if (!exoInitialized || exoPlayer.currentMediaItem == null) {
            pendingResumePositionMs = curPos
        }
        _state.update { cur ->
            if (userInteractedWithQueue) {
                cur
            } else {
                cur.copy(
                    queue = snap.queue,
                    currentIndex = snap.currentIndex,
                    repeatMode = restoredRepeat,
                    isRadioMode = snap.isRadioMode,
                    durationMs = cur.durationMs.takeIf { it > 0L } ?: durMs,
                    statusMessage = cur.statusMessage.ifBlank { "已恢复上次进度 · 轻触继续播放" },
                )
            }
        }
        if (_progressState.value.durationMs <= 0L) {
            _progressState.value = PlaybackProgressState(
                positionMs = curPos,
                durationMs = durMs,
                currentLyricIndex = -1,
            )
        }
        recomputeUpcomingIndex(forcePick = true)
        if (_state.value.lyrics.isEmpty() && _state.value.currentSong?.mid == song.mid) {
            lyricJob?.cancel()
            lyricJob = scope.launch {
                val lines = withContext(Dispatchers.IO) { fetchLyricWithCache(song.mid) }
                if (_state.value.currentSong?.mid == song.mid && lines.isNotEmpty()) {
                    val matchedIdx = LrcParser.findActiveLineIndex(lines, _progressState.value.positionMs)
                    _state.update { it.copy(lyrics = lines) }
                    _lyricIndexState.value = matchedIdx
                    _progressState.update { cur -> cur.copy(currentLyricIndex = matchedIdx) }
                }
            }
        }
    }

    /** 立即把当前播放队列与精确进度 positionMs 落盘（供退后台 / 熄火 / 划掉任务时防丢断点）。 */
    fun flushPlaybackSnapshot(sync: Boolean = false) {
        val s = _state.value
        if (s.queue.isEmpty() && !userInteractedWithQueue) return
        val pos = if (exoInitialized && exoPlayer.currentMediaItem != null) {
            exoPlayer.currentPosition.coerceAtLeast(0L)
        } else {
            _progressState.value.positionMs.coerceAtLeast(0L)
        }
        val snap = PlaybackSnapshot(
            queue = s.queue,
            currentIndex = s.currentIndex,
            positionMs = pos,
            repeatModeName = s.repeatMode.name,
            isRadioMode = s.isRadioMode,
        )
        lastSnapshotSavedAtMs = System.currentTimeMillis()
        snapshotJob?.cancel()
        if (sync) {
            sessionStore.savePlaybackSnapshot(snap, sync = true)
        } else {
            sessionStore.savePlaybackSnapshot(snap, sync = false)
        }
    }

    private fun persistSnapshotAsync(force: Boolean = false, debounceMs: Long = 0L) {
        val now = System.currentTimeMillis()
        if (!force && (now - lastSnapshotSavedAtMs) < SNAPSHOT_AUTO_SAVE_INTERVAL_MS) return
        lastSnapshotSavedAtMs = now
        val s = _state.value
        val pos = if (exoInitialized && exoPlayer.currentMediaItem != null) {
            exoPlayer.currentPosition.coerceAtLeast(0L)
        } else {
            _progressState.value.positionMs
        }
        val snap = PlaybackSnapshot(
            queue = s.queue,
            currentIndex = s.currentIndex,
            positionMs = pos,
            repeatModeName = s.repeatMode.name,
            isRadioMode = s.isRadioMode,
        )
        snapshotJob?.cancel()
        if (debounceMs <= 0L) {
            // 无防抖时直接提交至 QqSessionStore 单调版本号有序队列，消除双层异步乱序
            sessionStore.savePlaybackSnapshot(snap, sync = false)
        } else {
            snapshotJob = scope.launch {
                delay(debounceMs)
                sessionStore.savePlaybackSnapshot(snap, sync = false)
            }
        }
    }

    private val upstreamHttpFactory: DefaultHttpDataSource.Factory by lazy {
        DefaultHttpDataSource.Factory()
            .setUserAgent(QqHttp.WEB_UA)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(mapOf("Referer" to "https://y.qq.com/"))
    }

    @Volatile
    private var audioCacheInitialized = false

    @Volatile
    private var audioCacheDbProvider: StandaloneDatabaseProvider? = null

    private val audioCacheEvictor by lazy {
        DynamicLruCacheEvictor(sessionStore.current.audioCacheLimitMb.toLong() * 1024L * 1024L)
    }

    /** 可动态调上限的 LRU 磁盘音频缓存（默认 300 MB，供当前播放与下一首预热共享，按 songMid + quality 作为 cacheKey）。 */
    private val audioSimpleCache: SimpleCache? by lazy {
        audioCacheInitialized = true
        runCatching {
            val dir = File(context.cacheDir, AUDIO_CACHE_DIR_NAME)
            if (!dir.exists()) dir.mkdirs()
            val dbProvider = StandaloneDatabaseProvider(context)
            audioCacheDbProvider = dbProvider
            SimpleCache(
                dir,
                audioCacheEvictor,
                dbProvider,
            )
        }.getOrNull()
    }

    /** 运行时调整音频磁盘缓存上限（调低时无需重启，立即按 LRU 淘汰最久未播音频释放空间）。 */
    fun updateAudioCacheLimitMb(limitMb: Int) {
        val targetBytes = limitMb.coerceIn(100, 2048).toLong() * 1024L * 1024L
        audioCacheEvictor.setMaxBytes(targetBytes)
        if (audioCacheInitialized) {
            val cache = audioSimpleCache ?: return
            runCatching { audioCacheEvictor.evictNow(cache) }
        }
    }

    /** 立即打断当前正在阻塞下载的预加载 CacheWriter 并取消协程，确保旧任务无法继续写回缓存。 */
    private fun cancelActivePreload(): Job? {
        preloadGeneration.incrementAndGet()
        activePreloadWriter.getAndSet(null)?.let { writer ->
            runCatching { writer.cancel() }
        }
        val prevJob = preloadJob
        preloadJob = null
        prevJob?.cancel()
        return prevJob
    }

    /** 挂起安全清空音频缓存：先打断并等待在途预加载下载彻底退出，再清磁盘与内存缓存，杜绝清后回写。 */
    suspend fun clearAudioCacheSuspending(): Long {
        val prevJob = cancelActivePreload()
        if (prevJob != null) {
            withTimeoutOrNull(2_000L) {
                runCatching { prevJob.join() }
            }
        }
        return clearAudioCache()
    }

    /** 安全清空音频磁盘与预加载内存缓存（不中断当前正在播放曲目、不破坏 SimpleCache 索引）。 */
    fun clearAudioCache(): Long {
        cancelActivePreload()
        preloadCache.clear()
        val dir = File(context.cacheDir, AUDIO_CACHE_DIR_NAME)
        val beforeBytes = FormatUtils.computeDirectoryBytes(dir)
        if (audioCacheInitialized) {
            val cache = audioSimpleCache
            if (cache != null) {
                val keys = runCatching { cache.keys.toList() }.getOrDefault(emptyList())
                for (key in keys) {
                    runCatching { cache.removeResource(key) }
                }
            }
        } else if (dir.exists()) {
            runCatching {
                dir.listFiles()?.forEach { child -> child.deleteRecursively() }
            }
        }
        _state.update {
            it.copy(
                isPreloadingNext = false,
                preloadedNextSongMid = "",
                preloadedNextSongTitle = "",
                preloadedNextQualityLabel = "",
                preloadedNextCachedKb = 0,
            )
        }
        val afterBytes = FormatUtils.computeDirectoryBytes(dir)
        return (beforeBytes - afterBytes).coerceAtLeast(0L)
    }

    fun getAudioCacheSizeBytes(): Long {
        val dir = File(context.cacheDir, AUDIO_CACHE_DIR_NAME)
        val diskBytes = FormatUtils.computeDirectoryBytes(dir)
        if (diskBytes > 0L) return diskBytes
        return if (audioCacheInitialized) {
            runCatching { audioSimpleCache?.cacheSpace ?: 0L }.getOrDefault(0L)
        } else {
            0L
        }
    }

    private val mediaDataSourceFactory: CacheDataSource.Factory? by lazy {
        val cache = audioSimpleCache ?: return@lazy null
        CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstreamHttpFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    val exoPlayer: ExoPlayer by lazy {
        exoInitialized = true
        val dsFactory = mediaDataSourceFactory ?: upstreamHttpFactory

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                audioSink: AudioSink,
                eventHandler: Handler,
                eventListener: AudioRendererEventListener,
                out: ArrayList<Renderer>,
            ) {
                // 优先注册原生 Xiph libvorbis 多声道解码器：支持 Q003 12 声道 7.1.4 Ogg Vorbis
                out.add(
                    NativeVorbisAudioRenderer(
                        eventHandler = eventHandler,
                        eventListener = eventListener,
                        audioSink = audioSink,
                        maxOutputChannelsProvider = {
                            val cap = _spatialCapability.value
                            spatialProcessor.activeDecision.vorbisMaxOutputChannels(cap)
                        },
                        targetLayoutCodeProvider = {
                            val transport = spatialProcessor.activeTransportLayout
                            if (transport.isDiscreteMultichannel) {
                                transport.layoutCode
                            } else {
                                val cap = _spatialCapability.value
                                val decision = spatialProcessor.activeDecision
                                val desired = if (decision.resolvedLayout.isDiscreteMultichannel) {
                                    decision.resolvedLayout
                                } else {
                                    cap.maxDiscreteLayout
                                }
                                cap.resolveTransportLayout(desired).layoutCode
                            }
                        },
                        onDecodedStreamInfo = { srcCh, outCh, sr ->
                            spatialProcessor.recordActiveVorbisOutputChannels(outCh)
                            val decision = spatialProcessor.activeDecision
                            val srStr = if (sr % 1000 == 0) "${sr / 1000}kHz" else "%.1fkHz".format(sr / 1000f)
                            nativeVorbisStreamSummary = when {
                                srcCh > 2 && decision.isForcedDownmixReupmix ->
                                    "Xiph Vorbis ${srcCh}ch→2ch重算 · 16bit/$srStr"
                                srcCh > outCh ->
                                    "Xiph Vorbis ${srcCh}ch→${outCh}ch · 16bit/$srStr"
                                else ->
                                    "Xiph Vorbis 原生 ${srcCh}ch · 16bit/$srStr"
                            }
                            nativeVorbisMultichannelSource = srcCh > 2
                        },
                    )
                )
                // 优先注册进程内原生 ARM64 NEON FLAC 解码器（dr_flac）：彻底消除 192kHz/24bit 母带 FLAC 跨进程 Codec2 IPC 拷贝与高 CPU 占用
                out.add(
                    NativeFlacAudioRenderer(
                        eventHandler = eventHandler,
                        eventListener = eventListener,
                        audioSink = audioSink,
                        preferHighBitDepthProvider = {
                            // 仅当 AudioSink 构造时已启用 Float 输出、总线支持 Float 且当前未启用空间引擎时，
                            // 才由 dr_flac 输出 PCM_32BIT 走 Float 直通总线；保证与 DefaultAudioSink 生命周期口径严格一致。
                            val preferFloatBus = _spatialCapability.value.preferredBusEncoding == android.media.AudioFormat.ENCODING_PCM_FLOAT
                            val spatialEngineOn = spatialProcessor.activeDecision.effectiveMode.isSpatialEngine
                            sinkFloatOutputEnabled && preferFloatBus && !spatialEngineOn
                        },
                    )
                )
                super.buildAudioRenderers(
                    context,
                    extensionRendererMode,
                    mediaCodecSelector,
                    enableDecoderFallback,
                    audioSink,
                    eventHandler,
                    eventListener,
                    out,
                )
            }

            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                val deviceCaps = AudioCapabilities.getCapabilities(context, audioAttributes, null)
                val encodings = linkedSetOf(
                    C.ENCODING_PCM_16BIT,
                    C.ENCODING_PCM_24BIT,
                    C.ENCODING_PCM_32BIT,
                    C.ENCODING_PCM_FLOAT,
                )
                listOf(
                    C.ENCODING_AC3,
                    C.ENCODING_E_AC3,
                    C.ENCODING_E_AC3_JOC,
                    C.ENCODING_DOLBY_TRUEHD,
                ).forEach { enc ->
                    if (deviceCaps.supportsEncoding(enc)) encodings += enc
                }
                val multichannelCaps = AudioCapabilities(
                    encodings.toIntArray(),
                    maxOf(12, deviceCaps.maxChannelCount),
                )
                val preferFloatOut = _spatialCapability.value.preferredBusEncoding == android.media.AudioFormat.ENCODING_PCM_FLOAT
                sinkFloatOutputEnabled = preferFloatOut
                val defaultTrackProvider = DefaultAudioTrackProvider()
                val carTrackProvider = object : DefaultAudioSink.AudioTrackProvider {
                    override fun getAudioTrackChannelConfig(channelCount: Int): Int {
                        // 绕过 Media3 Util.getAudioTrackChannelConfig(10) 在 API < 32 退回 7.1(0x18FC) 且永不返回 7.1.2(0x3018FC) 的限制
                        val liveLayout = spatialProcessor.actualOutputLayout
                        if (liveLayout.channelCount == channelCount && liveLayout.channelMask != 0) {
                            return liveLayout.channelMask
                        }
                        val transportLayout = spatialProcessor.activeTransportLayout
                        if (transportLayout.channelCount == channelCount && transportLayout.channelMask != 0) {
                            return transportLayout.channelMask
                        }
                        return when (channelCount) {
                            12 -> SpatialLayout.SURROUND_7_1_4.channelMask // 0xB58FC
                            10 -> {
                                val masks = _spatialCapability.value.preferredBusReportedMasks
                                if (SpatialLayout.SURROUND_7_1_2.channelMask in masks ||
                                    _spatialCapability.value.maxDiscreteLayout == SpatialLayout.SURROUND_7_1_2
                                ) {
                                    SpatialLayout.SURROUND_7_1_2.channelMask // 0x3018FC (TSL/TSR)
                                } else {
                                    SpatialLayout.SURROUND_5_1_4.channelMask // 0xB40FC
                                }
                            }
                            8 -> {
                                if (spatialProcessor.activeTargetLayout == SpatialLayout.SURROUND_5_1_2) {
                                    SpatialLayout.SURROUND_5_1_2.channelMask // 0x3000FC (5.1 + TSL/TSR)
                                } else {
                                    Util.getAudioTrackChannelConfig(channelCount)
                                }
                            }
                            else -> Util.getAudioTrackChannelConfig(channelCount)
                        }
                    }

                    override fun getAudioTrack(
                        audioTrackConfig: AudioSink.AudioTrackConfig,
                        audioAttributes: AudioAttributes,
                        audioSessionId: Int,
                        context: Context?,
                    ): AudioTrack {
                        val track = defaultTrackProvider.getAudioTrack(
                            audioTrackConfig,
                            audioAttributes,
                            audioSessionId,
                            context,
                        )
                        // 同步在建轨瞬间绑定车机专属全景声总线，避免首次起播异步漏绑；
                        // 若系统 AudioPolicy（如领克 08 按 10ch 掩码）已原生命中目标总线，跳过重复 setPreferredDevice 以减少切歌首帧 restoreTrack_l。
                        val targetBus = pendingPreferredAudioDevice
                        if (targetBus != null && Integer.bitCount(audioTrackConfig.channelConfig and 0x0FFFFFFC) > 2) {
                            val alreadyRoutedToTarget = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                runCatching { track.routedDevice }.getOrNull()?.let { routed ->
                                    routed.id == targetBus.id || (
                                        !routed.address.isNullOrBlank() &&
                                            routed.address.equals(targetBus.address, ignoreCase = true)
                                        )
                                } ?: false
                            } else {
                                false
                            }
                            if (!alreadyRoutedToTarget) {
                                runCatching { track.setPreferredDevice(targetBus) }
                            }
                        }
                        return track
                    }
                }
                // 内存换 CPU 黄金大缓冲：600ms~1200ms (3x) PCM 音频轨缓冲，降低音频轨写唤醒频率约 30% 并增强抗车机高负载断音能力
                val audioTrackBufferSizeProvider = DefaultAudioTrackBufferSizeProvider.Builder()
                    .setMinPcmBufferDurationUs(600_000)
                    .setMaxPcmBufferDurationUs(1_200_000)
                    .setPcmBufferMultiplicationFactor(3)
                    .build()
                val baseSink = DefaultAudioSink.Builder(context)
                    .setAudioCapabilities(multichannelCaps)
                    .setAudioProcessors(arrayOf(preSpatial48kResampler, eqProcessor, spatialProcessor, multichannel48kResampler))
                    .setAudioTrackProvider(carTrackProvider)
                    .setAudioTrackBufferSizeProvider(audioTrackBufferSizeProvider)
                    .setEnableFloatOutput(preferFloatOut)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
                return EqAwareAudioSink(
                    delegate = baseSink,
                    eqProcessor = eqProcessor,
                    floatOutputEnabled = preferFloatOut,
                )
            }
        }

        // 大内存预缓冲控制：保持 1.2s 秒响起播不变，稳态预缓冲扩至 30s~60s / 16MB，大幅拉长高解析 FLAC 网络+解复用线程批量休眠间隔、削平 CPU 尖峰
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 30_000,
                /* maxBufferMs = */ 60_000,
                /* bufferForPlaybackMs = */ 1_200,
                /* bufferForPlaybackAfterRebufferMs = */ 2_200,
            )
            .setPrioritizeTimeOverSizeThresholds(false)
            .setTargetBufferBytes(16 * 1024 * 1024)
            .build()

        ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dsFactory))
            .setLoadControl(loadControl)
            // 由 CarAudioFocusManager 接管焦点与 550ms 余弦平滑 Ducking 恢复，消除提示音结束后 20%->100% 瞬间炸响
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ false)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
            .apply {
                addListener(playerListener)
                pendingPreferredAudioDevice?.let { dev ->
                    runCatching { setPreferredAudioDevice(dev) }
                }
            }
    }

    /** 异步刷新本机声场硬件探测（杜绝在主线程同步构建多声道 AudioTrack 造成卡顿）。 */
    fun refreshSpatialCapabilityAsync(
        manualVehicleId: String = sessionStore.current.spatialConfig.selectedVehicleId,
        onComplete: ((SpatialCapabilityReport) -> Unit)? = null,
    ) {
        vehicleProbeJob?.cancel()
        vehicleProbeJob = scope.launch {
            val fresh = withContext(Dispatchers.IO) {
                runCatching { SpatialDeviceProbe.probe(context, manualVehicleId) }.getOrNull()
            } ?: return@launch
            lastProbedManualVehicleId = manualVehicleId
            _spatialCapability.value = fresh
            applySpatialConfig(sessionStore.current.spatialConfig, allowReload = true)
            onComplete?.invoke(fresh)
        }
    }

    /** 将车机专属全景声总线（bus3_system_sound_out / BUS21_DOLBY）应用到 ExoPlayer，立体声归还默认媒体总线。 */
    private fun applyPreferredAudioBus(decision: ResolvedSpatialDecision, cap: SpatialCapabilityReport): String {
        val needsDedicatedBus = decision.resolvedLayout.isDiscreteMultichannel ||
            (currentSourceCategory.isNativeMultichannel &&
                (decision.effectiveMode == SpatialSchemeMode.NATIVE_PASSTHROUGH ||
                    decision.effectiveMode == SpatialSchemeMode.BYPASS) &&
                cap.maxDiscreteLayout.isDiscreteMultichannel)

        val targetDevice = if (needsDedicatedBus) {
            SpatialDeviceProbe.findAudioDeviceById(context, cap.preferredSpatialBusId)
        } else {
            null
        }
        pendingPreferredAudioDevice = targetDevice
        if (exoInitialized) {
            runCatching { exoPlayer.setPreferredAudioDevice(targetDevice) }
        }
        return when {
            targetDevice != null && cap.preferredSpatialBusAddress.isNotBlank() ->
                "专属总线[${cap.preferredSpatialBusAddress}]"
            needsDedicatedBus ->
                "多声道默认输出"
            else ->
                "默认媒体总线"
        }
    }

    /** 临时切换「原声直通基准 A/B 对比」（纯内存态，不修改持久化的空间音频路由配置）。 */
    fun setSpatialBypassAudition(enabled: Boolean) {
        if (auditionBypassReference == enabled) return
        auditionBypassReference = enabled
        applySpatialConfig(sessionStore.current.spatialConfig)
    }

    /** 供 CarPlay 媒体音频上报当前活跃采样率（0 表示停止，自动回归 QQ 音乐采样率）。 */
    fun reportExternalEqSampleRate(sampleRateHz: Int) {
        val next = if (sampleRateHz in 8000..384_000) {
            sampleRateHz
        } else if (exoInitialized && _state.value.isPlaying) {
            eqProcessor.activeSampleRateHz
        } else {
            0
        }
        if (_activeEqSampleRateHz.value != next) {
            _activeEqSampleRateHz.value = next
            _state.update { it.copy(activeEqSampleRateHz = next) }
        }
    }

    /** 结合当前歌曲流派与官方曲目响度元数据无损解析实际生效的 EQ + 固定音量均衡配置并热下发到 C11 引擎（0 爆音）。 */
    private fun syncEffectiveEq(
        baseConfig: EqConfig = sessionStore.currentEqConfig,
        genre: SongGenreInfo? = _activeSongGenre.value,
    ) {
        val resolved = baseConfig.resolveForGenre(genre)
        val curSong = activeVolumeSourceSong ?: _state.value.currentSong
        val effectiveMeta = activeTrackVolumeMeta
            ?: resolveKnownVolumeMeta(curSong)
        if (effectiveMeta != null && activeTrackVolumeMeta == null) {
            activeTrackVolumeMeta = effectiveMeta
        }
        val balanceState = TrackVolumeBalancer.compute(
            enabled = baseConfig.volumeBalanceEnabled,
            targetLufs = baseConfig.volumeBalanceTargetLufs,
            meta = effectiveMeta,
            hasCurrentTrack = curSong != null && !curSong.isCarPlayVirtual,
            isMultichannelSource = activeTrackIsMultichannelSource,
        )
        _activeVolumeBalance.value = balanceState
        eqProcessor.updateConfig(
            config = resolved.effectiveConfig,
            bypassAudition = eqBypassAuditionReference,
            trackGainDb = balanceState.appliedGainDb,
        )
        _eqLiveBadgeState.value = baseConfig.buildLiveBadge(genre = genre, isBypassAudition = eqBypassAuditionReference)
        if (baseConfig.volumeBalanceEnabled && effectiveMeta == null && curSong != null && !curSong.isCarPlayVirtual) {
            maybeFetchMissingVolumeMetaAsync(curSong)
        } else if (!baseConfig.volumeBalanceEnabled) {
            volumeMetaFetchJob?.cancel()
            volumeMetaFetchJob = null
        }
    }

    private fun resolveKnownVolumeMeta(song: Song?): TrackVolumeMeta? {
        if (song == null || song.isCarPlayVirtual) return null
        TrackVolumeMeta.fromSong(song)?.let { return it }
        return trackVolumeMetaCache.get(song.mid)
    }

    /** 更新当前实际播放曲目的响度元数据与声道属性（仅在用户开启音量均衡且老缓存缺失标签时才静默补查）。 */
    private fun updateTrackVolumeContext(
        effectiveSong: Song?,
        fallbackSong: Song? = null,
        isMultichannelSource: Boolean,
        allowAsyncLookup: Boolean = true,
    ) {
        volumeMetaFetchJob?.cancel()
        volumeMetaFetchJob = null
        activeVolumeSourceSong = effectiveSong ?: fallbackSong
        activeTrackIsMultichannelSource = isMultichannelSource
        val meta = resolveKnownVolumeMeta(effectiveSong)
            ?: resolveKnownVolumeMeta(fallbackSong)
        activeTrackVolumeMeta = meta
        if (meta != null) {
            effectiveSong?.mid?.takeIf { it.isNotBlank() }?.let { trackVolumeMetaCache.put(it, meta) }
        }
        syncEffectiveEq()
        if (allowAsyncLookup &&
            sessionStore.currentEqConfig.volumeBalanceEnabled &&
            meta == null &&
            effectiveSong != null &&
            !effectiveSong.isCarPlayVirtual
        ) {
            maybeFetchMissingVolumeMetaAsync(effectiveSong)
        }
    }

    private fun maybeFetchMissingVolumeMetaAsync(song: Song) {
        if (song.mid.isBlank() || song.isCarPlayVirtual) return
        if (trackVolumeMetaCache.get(song.mid) != null) return
        if (volumeMetaFetchJob?.isActive == true && activeVolumeSourceSong?.mid == song.mid) return
        volumeMetaFetchJob?.cancel()
        volumeMetaFetchJob = scope.launch {
            val fetched = withContext(Dispatchers.IO) {
                runCatching { repository.fetchTrackByMid(song.mid, song.songType) }.getOrNull()
            } ?: return@launch
            val meta = TrackVolumeMeta.fromSong(fetched) ?: return@launch
            trackVolumeMetaCache.put(song.mid, meta)
            if (activeVolumeSourceSong?.mid == song.mid || _state.value.currentSong?.mid == song.mid) {
                activeTrackVolumeMeta = meta
                syncEffectiveEq()
            }
        }
    }

    /** 实时热更新专业 EQ / PEQ / ISO 226 等响度 / 曲目音量均衡配置（0 中断、双银行 LTI 交叉淡化 0 爆音）。 */
    fun applyEqConfig(config: EqConfig) {
        syncEffectiveEq(baseConfig = config)
    }

    /** 0ms 本地解析歌曲列表自带的 `genreCode`（零额外网络请求、零风控风险、离线缓存同样可用）。 */
    private fun refreshSongGenreFor(song: Song?, fallbackGenreCode: Int = 0) {
        if (song == null) {
            if (_activeSongGenre.value != null) {
                _activeSongGenre.value = null
                syncEffectiveEq(genre = null)
            }
            return
        }
        val code = if (song.genreCode > 0) song.genreCode else fallbackGenreCode
        val resolved = EqGenreResolver.fromGenreCode(song.mid, code)
        if (_activeSongGenre.value != resolved) {
            _activeSongGenre.value = resolved
            syncEffectiveEq(genre = resolved)
        }
    }

    /** 临时切换均衡器「A/B 原声对比」（纯内存态，不改动持久化的 EQ 与等响度配置）。 */
    fun setEqBypassAudition(enabled: Boolean) {
        if (eqBypassAuditionReference == enabled) return
        eqBypassAuditionReference = enabled
        eqProcessor.setBypassAudition(enabled)
        _eqBypassAuditionState.value = enabled
        _eqLiveBadgeState.value = sessionStore.currentEqConfig.buildLiveBadge(
            genre = _activeSongGenre.value,
            isBypassAudition = enabled,
        )
        _state.update { it.copy(isEqBypassAudition = enabled) }
    }

    /** 供 Activity/Launcher/Service 退出路径冲刷防抖中的 EQ 参数。 */
    fun flushEqConfig(sync: Boolean = false) {
        sessionStore.flushEqConfig(sync = sync)
    }

    /** 应用新的空间音频分流 / 强制配置：同布局引擎切换与滑块/预设零中断热更新；声道数或直通边界变化时保进度无缝重配。 */
    fun applySpatialConfig(
        config: SpatialConfig,
        allowReload: Boolean = true,
        emitState: Boolean = true,
    ): Pair<ResolvedSpatialDecision, String> {
        if (config.selectedVehicleId != lastProbedManualVehicleId) {
            val targetVehicleId = config.selectedVehicleId
            lastProbedManualVehicleId = targetVehicleId
            // 立即以快速占位能力更新 UI，把耗时的多声道 AudioTrack 探测放到后台 IO 线程
            _spatialCapability.value = SpatialDeviceProbe.quickPlaceholder(targetVehicleId)
            vehicleProbeJob?.cancel()
            vehicleProbeJob = scope.launch {
                val fresh = withContext(Dispatchers.IO) {
                    runCatching { SpatialDeviceProbe.probe(context, targetVehicleId) }.getOrNull()
                }
                if (sessionStore.current.spatialConfig.selectedVehicleId == targetVehicleId) {
                    _spatialCapability.value = fresh ?: SpatialDeviceProbe.quickPlaceholder(targetVehicleId).copy(
                        vehicleHint = "车型声道能力探测异常，已按立体声兜底运行",
                        isProbeCompleted = true,
                    )
                    applySpatialConfig(sessionStore.current.spatialConfig, allowReload = allowReload)
                }
            }
        }
        val cap = _spatialCapability.value
        val effectiveConfig = if (auditionBypassReference) {
            config.copy(
                routingMode = SpatialRoutingMode.FORCE_LOCK,
                forceRule = config.forceRule.copy(mode = SpatialSchemeMode.BYPASS),
            )
        } else {
            config
        }
        val decision = effectiveConfig.resolve(currentSourceCategory, cap)
        val vorbisTargetCh = decision.vorbisMaxOutputChannels(cap)
        val transportLayout = when {
            decision.resolvedLayout.isDiscreteMultichannel ->
                cap.resolveTransportLayout(decision.resolvedLayout)
            currentSourceCategory.isNativeMultichannel &&
                decision.effectiveMode != SpatialSchemeMode.BYPASS &&
                cap.maxDiscreteLayout.isDiscreteMultichannel ->
                cap.resolveTransportLayout(cap.maxDiscreteLayout)
            else -> decision.resolvedLayout
        }
        val processorNeedsReload = spatialProcessor.updateRuntimeDecision(
            newConfig = config,
            decision = decision,
            transportLayout = transportLayout,
            vorbisTargetChannels = vorbisTargetCh,
            isVorbisActive = nativeVorbisMultichannelSource,
        )
        val wantHighBitDepthFlac = sinkFloatOutputEnabled &&
            (cap.preferredBusEncoding == android.media.AudioFormat.ENCODING_PCM_FLOAT) &&
            !decision.effectiveMode.isSpatialEngine
        val newPipelineRoute = ActivePipelineRoute(
            spatialEngineOn = decision.effectiveMode.isSpatialEngine,
            resolvedLayout = decision.resolvedLayout,
            transportLayout = transportLayout,
            preferHighBitDepthFlac = wantHighBitDepthFlac,
            vorbisTargetChannels = vorbisTargetCh,
        )
        val prevRoute = activePipelineRoute
        val pipelineBoundaryChanged = prevRoute != null && (
            prevRoute.spatialEngineOn != newPipelineRoute.spatialEngineOn ||
                (newPipelineRoute.spatialEngineOn && prevRoute.resolvedLayout != newPipelineRoute.resolvedLayout) ||
                prevRoute.transportLayout != newPipelineRoute.transportLayout ||
                prevRoute.preferHighBitDepthFlac != newPipelineRoute.preferHighBitDepthFlac ||
                (nativeVorbisMultichannelSource && prevRoute.vorbisTargetChannels != newPipelineRoute.vorbisTargetChannels)
            )
        val needsReload = processorNeedsReload || pipelineBoundaryChanged
        val busLabel = applyPreferredAudioBus(decision, cap)
        if (emitState) {
            _state.update {
                it.copy(
                    activeSourceCategory = currentSourceCategory,
                    spatialDecision = decision,
                    activeSpatialEngine = spatialProcessor.activeEngineType,
                    spatialEngineRuntimeInfo = spatialProcessor.activeEngineRuntimeInfo,
                    activeSpatialLayout = decision.resolvedLayout,
                    activeOutputBusLabel = busLabel,
                    isNativeMultichannelSource = (spatialProcessor.isNativeMultichannelPassthrough ||
                        (nativeVorbisMultichannelSource && !decision.effectiveMode.isSpatialEngine)),
                    spatialNotice = if (allowReload) "" else it.spatialNotice,
                    isSpatialBypassAudition = auditionBypassReference,
                )
            }
        }
        if (allowReload && needsReload && exoInitialized && exoPlayer.currentMediaItem != null) {
            val savedPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val wasPlaying = exoPlayer.isPlaying || exoPlayer.playWhenReady
            val curItem = exoPlayer.currentMediaItem ?: return decision to busLabel
            activePipelineRoute = newPipelineRoute
            exoPlayer.stop()
            exoPlayer.setMediaItem(curItem, savedPos)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = wasPlaying
        } else if (!allowReload || !exoInitialized || exoPlayer.currentMediaItem == null) {
            activePipelineRoute = newPipelineRoute
        }
        return decision to busLabel
    }

    private val playerListener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady) {
                if (!audioFocusManager.ensureFocusForPlay()) {
                    exoPlayer.pause()
                }
            } else {
                audioFocusManager.onUserPaused()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                startPositionTicker()
            } else {
                tickerJob?.cancel()
                persistSnapshotAsync(force = true)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val hasAudioGroup = tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO }
            val hasSelectedAudio = tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
            if (hasAudioGroup && !hasSelectedAudio) {
                val curActiveQ = _state.value.activeQuality
                if (curActiveQ != null && curActiveQ.isSvip) {
                    val savedPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val fallbackChain = nextFallbackChainAfter(curActiveQ)
                    val nextTarget = fallbackChain.firstOrNull() ?: AudioQuality.FLAC
                    _state.update {
                        it.copy(
                            spatialNotice = "本机无 ${curActiveQ.label} 解码器，已按顺位切至 ${nextTarget.label} 续播",
                            errorMessage = "",
                        )
                    }
                    loadAndPlayCurrent(
                        overrideQualityChain = fallbackChain,
                        startPositionMs = savedPos,
                        autoPlay = true,
                    )
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    _state.update { it.copy(isLoading = true) }
                }
                Player.STATE_READY -> {
                    val dur = exoPlayer.duration.takeIf { it > 0L }
                        ?: (_state.value.currentSong?.durationSec?.toLong()?.times(1000L) ?: 0L)
                    val decision = spatialProcessor.activeDecision
                    val fmtSummary = nativeVorbisStreamSummary.ifBlank { spatialProcessor.lastInputFormatSummary }
                    val isNativeMch = spatialProcessor.isNativeMultichannelPassthrough ||
                        (nativeVorbisMultichannelSource && !decision.effectiveMode.isSpatialEngine)
                    _state.update {
                        it.copy(
                            isLoading = false,
                            durationMs = dur,
                            spatialDecision = decision,
                            audioFormatSummary = fmtSummary,
                            isNativeMultichannelSource = isNativeMch,
                            activeSpatialEngine = spatialProcessor.activeEngineType,
                            spatialEngineRuntimeInfo = spatialProcessor.activeEngineRuntimeInfo,
                            errorMessage = "",
                        )
                    }
                    _progressState.update { cur ->
                        cur.copy(durationMs = dur)
                    }
                    // 当前曲目进入就绪后，延后 5s 待解码与切歌转场完全平稳再在后台启动下一首 2MB 轻预热
                    scheduleNextTrackPreload(delayMs = 5_000L)
                }
                Player.STATE_ENDED -> {
                    _state.update { it.copy(isPlaying = false, isLoading = false) }
                    onTrackCompleted()
                }
                Player.STATE_IDLE -> {
                    _state.update { it.copy(isLoading = false) }
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val failedDiscrete = spatialProcessor.activeTargetLayout.isDiscreteMultichannel &&
                (error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED)
            if (failedDiscrete) {
                val failedName = spatialProcessor.activeTargetLayout.shortLabel
                val curCfg = sessionStore.current.spatialConfig
                val fallbackCfg = if (curCfg.routingMode == SpatialRoutingMode.FORCE_LOCK) {
                    curCfg.copy(forceRule = curCfg.forceRule.copy(layout = SpatialLayout.STEREO_SPATIAL))
                } else {
                    curCfg.updateRuleFor(currentSourceCategory) { it.copy(layout = SpatialLayout.STEREO_SPATIAL) }
                }
                sessionStore.saveSpatialConfig(fallbackCfg)
                applySpatialConfig(fallbackCfg, allowReload = false)
                val savedPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val curItem = exoPlayer.currentMediaItem
                _state.update {
                    it.copy(
                        activeSpatialLayout = SpatialLayout.STEREO_SPATIAL,
                        spatialNotice = "当前设备不支持 $failedName PCM 直出，已自动回落至 2.0 空间增强",
                        errorMessage = "",
                    )
                }
                if (curItem != null) {
                    exoPlayer.stop()
                    exoPlayer.setMediaItem(curItem, savedPos)
                    exoPlayer.prepare()
                    exoPlayer.play()
                }
                return
            }

            // 若预加载缓存 URL 恰好失效，立即清掉该缓存并按实时取票重试一次
            val curSong = _state.value.currentSong
            if (curSong != null && preloadCache.remove(curSong.mid) != null) {
                loadAndPlayCurrent(startPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L), autoPlay = true)
                return
            }

            val isNetworkIoError = error.errorCode in 2000..2999
            val curActiveQ = _state.value.activeQuality
            if (!isNetworkIoError && curActiveQ != null && curActiveQ.isSvip) {
                val savedPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val fallbackChain = nextFallbackChainAfter(curActiveQ)
                val nextTarget = fallbackChain.firstOrNull() ?: AudioQuality.FLAC
                _state.update {
                    it.copy(
                        spatialNotice = "本机暂不支持 ${curActiveQ.label} 解码 (${error.errorCodeName})，已按顺位切至 ${nextTarget.label} 续播",
                        errorMessage = "",
                    )
                }
                loadAndPlayCurrent(
                    overrideQualityChain = fallbackChain,
                    startPositionMs = savedPos,
                    autoPlay = true,
                )
                return
            }

            _state.update {
                it.copy(
                    isPlaying = false,
                    isLoading = false,
                    errorMessage = if (isNetworkIoError) {
                        "音频流网络连接中断 (${error.errorCodeName})，请检查车机网络后点击重试"
                    } else {
                        "播放器异常 (${error.errorCodeName})：${error.localizedMessage ?: "无法播放该音源"}"
                    },
                )
            }
        }
    }

    // ---- 队列控制与插播 / 移除 ---------------------------------------------------

    /** 注册默认无限电台续拉器，保障冷启断点恢复私人漫游后仍可无缝续播。 */
    fun setDefaultRadioFetcher(
        fetcher: suspend (seedSongs: List<Song>, excludeMids: Set<String>) -> List<Song>,
    ) {
        defaultRadioFetcher = fetcher
        if (_state.value.isRadioMode) {
            if (radioFetcher == null) radioFetcher = fetcher
            maybePrefetchRadio()
        }
    }

    fun playQueue(songs: List<Song>, startIndex: Int, shuffle: Boolean = false) {
        if (songs.isEmpty() || startIndex !in songs.indices) return
        userInteractedWithQueue = true
        ensureServiceStarted()
        radioSessionGen.incrementAndGet()
        radioFetcher = null
        radioAppendJob?.cancel()
        radioAdvanceJob?.cancel()
        pendingResumePositionMs = 0L
        val targetMode = if (shuffle) RepeatMode.SHUFFLE else _state.value.repeatMode
        val actualStart = if (shuffle && startIndex == 0 && songs.size > 1) {
            Random.nextInt(songs.size)
        } else {
            startIndex
        }
        val startDur = songs[actualStart].durationSec * 1000L
        val targetChain = sessionStore.current.qualityPriorityChain
        val initialPreloaded = preloadCache[songs[actualStart].mid]?.takeIf {
            it.requestedQualityChain == targetChain && it.isFresh()
        }
        val nextUpcoming = computeUpcomingMeta(songs, actualStart, targetMode, isRadioMode = false, forcePick = true)
        _state.update {
            it.copy(
                queue = songs,
                currentIndex = actualStart,
                repeatMode = targetMode,
                isRadioMode = false,
                durationMs = startDur,
                lyrics = initialPreloaded?.lyrics ?: emptyList(),
                errorMessage = "",
                upcomingIndex = nextUpcoming.upcomingIndex,
                isPreloadingNext = if (nextUpcoming.upcomingIndex < 0) false else it.isPreloadingNext,
                preloadedNextSongMid = nextUpcoming.mid,
                preloadedNextSongTitle = nextUpcoming.title,
                preloadedNextQualityLabel = nextUpcoming.qualityLabel,
                preloadedNextCachedKb = nextUpcoming.cachedKb,
            )
        }
        _progressState.value = PlaybackProgressState(positionMs = 0L, durationMs = startDur, currentLyricIndex = -1)
        _lyricIndexState.value = -1
        persistSnapshotAsync(force = true, debounceMs = 3_000L)
        loadAndPlayCurrent()
    }

    /** 启动「私人漫游 / 猜你喜欢」无限电台模式：顺序畅播，接近队尾自动多源续拉新曲并无缝追加。 */
    fun playRadioQueue(
        songs: List<Song>,
        startIndex: Int = 0,
        onFetchMore: (suspend (seedSongs: List<Song>, excludeMids: Set<String>) -> List<Song>)? = null,
    ) {
        if (songs.isEmpty() || startIndex !in songs.indices) return
        userInteractedWithQueue = true
        ensureServiceStarted()
        radioSessionGen.incrementAndGet()
        radioFetcher = onFetchMore ?: defaultRadioFetcher
        radioAppendJob?.cancel()
        radioAdvanceJob?.cancel()
        pendingResumePositionMs = 0L
        val startDur = songs[startIndex].durationSec * 1000L
        val targetChain = sessionStore.current.qualityPriorityChain
        val initialPreloaded = preloadCache[songs[startIndex].mid]?.takeIf {
            it.requestedQualityChain == targetChain && it.isFresh()
        }
        val nextUpcoming = computeUpcomingMeta(songs, startIndex, RepeatMode.LIST, isRadioMode = true, forcePick = true)
        _state.update {
            it.copy(
                queue = songs,
                currentIndex = startIndex,
                repeatMode = RepeatMode.LIST,
                isRadioMode = true,
                durationMs = startDur,
                lyrics = initialPreloaded?.lyrics ?: emptyList(),
                errorMessage = "",
                upcomingIndex = nextUpcoming.upcomingIndex,
                isPreloadingNext = if (nextUpcoming.upcomingIndex < 0) false else it.isPreloadingNext,
                preloadedNextSongMid = nextUpcoming.mid,
                preloadedNextSongTitle = nextUpcoming.title,
                preloadedNextQualityLabel = nextUpcoming.qualityLabel,
                preloadedNextCachedKb = nextUpcoming.cachedKb,
            )
        }
        _progressState.value = PlaybackProgressState(positionMs = 0L, durationMs = startDur, currentLyricIndex = -1)
        _lyricIndexState.value = -1
        persistSnapshotAsync(force = true, debounceMs = 3_000L)
        loadAndPlayCurrent()
        maybePrefetchRadio(force = songs.size < 10)
    }

    fun playIndex(index: Int) {
        val cur = _state.value
        val q = cur.queue
        if (index !in q.indices) return
        userInteractedWithQueue = true
        ensureServiceStarted()
        radioAdvanceJob?.cancel()
        pendingResumePositionMs = 0L

        // 私人漫游模式下前进超过滑动窗口阈值时，自动裁剪队头过老历史曲目（保留当前曲前 12 首可回退），防止无限增肥卡顿
        val (effectiveQueue, dropCount) = if (cur.isRadioMode) {
            trimRadioQueueWindow(q, index)
        } else {
            q to 0
        }
        val effectiveIndex = index - dropCount
        val song = effectiveQueue[effectiveIndex]
        val startDur = song.durationSec * 1000L
        val targetChain = sessionStore.current.qualityPriorityChain
        val initialPreloaded = preloadCache[song.mid]?.takeIf {
            it.requestedQualityChain == targetChain && it.isFresh()
        }
        val nextUpcoming = computeUpcomingMeta(
            queue = effectiveQueue,
            currentIndex = effectiveIndex,
            repeatMode = cur.repeatMode,
            isRadioMode = cur.isRadioMode,
            forcePick = true,
        )
        _state.update {
            it.copy(
                queue = effectiveQueue,
                currentIndex = effectiveIndex,
                durationMs = startDur,
                lyrics = initialPreloaded?.lyrics ?: emptyList(),
                errorMessage = "",
                upcomingIndex = nextUpcoming.upcomingIndex,
                isPreloadingNext = if (nextUpcoming.upcomingIndex < 0) false else it.isPreloadingNext,
                preloadedNextSongMid = nextUpcoming.mid,
                preloadedNextSongTitle = nextUpcoming.title,
                preloadedNextQualityLabel = nextUpcoming.qualityLabel,
                preloadedNextCachedKb = nextUpcoming.cachedKb,
            )
        }
        _progressState.value = PlaybackProgressState(positionMs = 0L, durationMs = startDur, currentLyricIndex = -1)
        _lyricIndexState.value = -1
        persistSnapshotAsync(force = true, debounceMs = 3_000L)
        loadAndPlayCurrent()
        maybePrefetchRadio()
    }

    /** 私人漫游滑动窗口裁剪：仅保留当前播放位置之前的最近 RADIO_MAX_HISTORY_BEHIND 首历史，长听数小时队列始终轻量不卡。 */
    private fun trimRadioQueueWindow(queue: List<Song>, currentIndex: Int): Pair<List<Song>, Int> {
        if (currentIndex <= RADIO_TRIM_TRIGGER_BEHIND) return queue to 0
        val dropCount = (currentIndex - RADIO_MAX_HISTORY_BEHIND).coerceAtLeast(0)
        if (dropCount <= 0 || dropCount >= queue.size) return queue to 0
        return queue.subList(dropCount, queue.size).toList() to dropCount
    }

    /** 将指定歌曲插入到「下一首播放」，并立即触发预加载热身。 */
    fun enqueuePlayNext(song: Song): String {
        val s = _state.value
        if (s.queue.isEmpty() || s.currentIndex !in s.queue.indices) {
            playQueue(listOf(song), 0)
            return "已开始播放：${song.title}"
        }
        val curSong = s.queue[s.currentIndex]
        if (curSong.mid == song.mid) {
            return "当前正在播放：${song.title}"
        }
        val mutable = ArrayList<Song>(s.queue.size + 1)
        var adjustedCurrentIdx = s.currentIndex
        s.queue.forEachIndexed { idx, item ->
            if (item.mid == song.mid) {
                if (idx < s.currentIndex) adjustedCurrentIdx--
            } else {
                mutable += item
            }
        }
        val insertPos = (adjustedCurrentIdx + 1).coerceIn(0, mutable.size)
        mutable.add(insertPos, song)
        plannedNextIndex = insertPos
        _state.update {
            it.copy(
                queue = mutable,
                currentIndex = adjustedCurrentIdx,
                upcomingIndex = insertPos,
            )
        }
        persistSnapshotAsync(force = true)
        scheduleNextTrackPreload(delayMs = 200L)
        return "已设为下一首播放：${song.title}"
    }

    /** 从当前播放队列移除指定索引曲目。 */
    fun removeFromQueue(index: Int) {
        val s = _state.value
        if (index !in s.queue.indices) return
        val mutable = s.queue.toMutableList()
        mutable.removeAt(index)
        if (mutable.isEmpty()) {
            userInteractedWithQueue = true
            radioSessionGen.incrementAndGet()
            radioFetcher = null
            radioAppendJob?.cancel()
            radioAdvanceJob?.cancel()
            cancelActivePreload()
            playJob?.cancel()
            if (exoInitialized) {
                exoPlayer.stop()
                audioFocusManager.abandonFocus()
            }
            updateTrackVolumeContext(effectiveSong = null, isMultichannelSource = false, allowAsyncLookup = false)
            plannedNextIndex = -1
            pendingResumePositionMs = 0L
            _state.update {
                it.copy(
                    queue = emptyList(),
                    currentIndex = -1,
                    upcomingIndex = -1,
                    isRadioMode = false,
                    isPlaying = false,
                    isLoading = false,
                    lyrics = emptyList(),
                    preloadedNextSongMid = "",
                    preloadedNextSongTitle = "",
                    preloadedNextQualityLabel = "",
                    preloadedNextCachedKb = 0,
                    isPreloadingNext = false,
                )
            }
            _progressState.value = PlaybackProgressState()
            persistSnapshotAsync(force = true)
            return
        }

        val removedCurrent = index == s.currentIndex
        val newCurrent = when {
            index < s.currentIndex -> s.currentIndex - 1
            removedCurrent -> index.coerceAtMost(mutable.lastIndex)
            else -> s.currentIndex
        }
        _state.update {
            it.copy(
                queue = mutable,
                currentIndex = newCurrent,
            )
        }
        recomputeUpcomingIndex(forcePick = true)
        persistSnapshotAsync(force = true)
        if (removedCurrent) {
            loadAndPlayCurrent()
        } else {
            scheduleNextTrackPreload(delayMs = 400L)
        }
    }

    private suspend fun fetchAndAppendRadioTracksNow(): Int {
        val gen = radioSessionGen.get()
        val s = _state.value
        val fetcher = radioFetcher ?: defaultRadioFetcher ?: return 0
        if (!s.isRadioMode || s.queue.isEmpty()) return 0

        val curSong = s.queue.getOrNull(s.currentIndex)
        val tailSeeds = buildList {
            if (curSong != null) add(curSong)
            s.queue.takeLast(10).asReversed().forEach { item ->
                if (none { it.mid == item.mid }) add(item)
            }
        }
        val excludeMids = s.queue.mapTo(HashSet(s.queue.size * 2)) { it.mid }

        val fresh = withContext(Dispatchers.IO) {
            runCatching { fetcher(tailSeeds, excludeMids) }.getOrDefault(emptyList())
        }
        if (fresh.isEmpty() || radioSessionGen.get() != gen || !_state.value.isRadioMode || _state.value.queue.isEmpty()) {
            return 0
        }

        var addedCount = 0
        var needRecomputeNext = false
        _state.update { cur ->
            val existingMids = cur.queue.mapTo(HashSet(cur.queue.size * 2)) { it.mid }
            val unique = ArrayList<Song>(fresh.size)
            for (song in fresh) {
                if (existingMids.add(song.mid)) {
                    unique += song
                }
            }
            if (unique.isEmpty()) {
                cur
            } else {
                addedCount = unique.size
                val merged = cur.queue + unique
                val (trimmedQueue, dropCount) = trimRadioQueueWindow(merged, cur.currentIndex)
                val adjustedCurIdx = (cur.currentIndex - dropCount).coerceIn(0, trimmedQueue.lastIndex)
                if (dropCount > 0 && plannedNextIndex >= 0) {
                    plannedNextIndex = if (plannedNextIndex >= dropCount) plannedNextIndex - dropCount else -1
                }
                // 若此前处于队尾（plannedNextIndex == -1 或绕回旧歌 <= adjustedCurIdx），新歌入队后立即重新指向新歌
                if (plannedNextIndex !in trimmedQueue.indices || plannedNextIndex <= adjustedCurIdx) {
                    needRecomputeNext = true
                }
                cur.copy(
                    queue = trimmedQueue,
                    currentIndex = adjustedCurIdx,
                )
            }
        }

        if (addedCount > 0) {
            recomputeUpcomingIndex(forcePick = needRecomputeNext)
            persistSnapshotAsync(force = true, debounceMs = 1_500L)
            if (needRecomputeNext) {
                scheduleNextTrackPreload(delayMs = 500L)
            }
        }
        return addedCount
    }

    private fun maybePrefetchRadio(force: Boolean = false) {
        val s = _state.value
        if (radioFetcher == null && defaultRadioFetcher == null) return
        if (!s.isRadioMode || s.queue.isEmpty()) return
        val remaining = s.queue.lastIndex - s.currentIndex
        if (!force && remaining > 5) return
        if (radioAppendJob?.isActive == true) return

        radioAppendJob = scope.launch {
            fetchAndAppendRadioTracksNow()
        }
    }

    fun togglePlayPause() {
        val cur = _state.value.currentSong ?: return
        ensureServiceStarted()
        if (exoPlayer.playbackState == Player.STATE_IDLE || exoPlayer.currentMediaItem == null) {
            EmbeddedCarPlayManager.yieldMediaAudioForHeadUnitPlayback()
            val resumeMs = pendingResumePositionMs
            pendingResumePositionMs = 0L
            loadAndPlayCurrent(startPositionMs = resumeMs, autoPlay = true)
            return
        }
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            EmbeddedCarPlayManager.yieldMediaAudioForHeadUnitPlayback()
            if (exoPlayer.playbackState == Player.STATE_ENDED) {
                exoPlayer.seekTo(0L)
            }
            if (audioFocusManager.ensureFocusForPlay()) {
                exoPlayer.play()
            }
        }
        if (cur.mid.isBlank()) return
    }

    fun play() {
        if (_state.value.currentSong == null) return
        ensureServiceStarted()
        EmbeddedCarPlayManager.yieldMediaAudioForHeadUnitPlayback()
        if (exoPlayer.playbackState == Player.STATE_IDLE || exoPlayer.currentMediaItem == null) {
            val resumeMs = pendingResumePositionMs
            pendingResumePositionMs = 0L
            loadAndPlayCurrent(startPositionMs = resumeMs, autoPlay = true)
        } else {
            if (audioFocusManager.ensureFocusForPlay()) {
                exoPlayer.play()
            }
        }
    }

    fun pause() {
        if (!exoInitialized) return
        exoPlayer.pause()
        persistSnapshotAsync(force = true)
    }

    data class ExternalMediaTakeoverResult(
        val wasPlaying: Boolean,
        val releasedActivePipeline: Boolean,
    )

    /**
     * 供无线 CarPlay 媒体音频接管时调用：不仅暂停播放，更同步 `stop()` 彻底释放 Media3
     * 占用的领克专属 10 声道 `bus3_system_sound_out` AudioTrack 与音频焦点（含已暂停但仍占轨的 STATE_READY），
     * 同时保留精确断点位置，用户切回点击 QQ 音乐播放即可无缝续播。
     */
    fun suspendForExternalMediaTakeover(): ExternalMediaTakeoverResult {
        if (!exoInitialized) return ExternalMediaTakeoverResult(wasPlaying = false, releasedActivePipeline = false)
        val wasPlaying = exoPlayer.isPlaying || _state.value.isPlaying
        val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            .takeIf { it > 0L }
            ?: _progressState.value.positionMs.coerceAtLeast(0L)
        if (curPos > 0L) {
            pendingResumePositionMs = curPos
        }
        tickerJob?.cancel()
        exoPlayer.pause()
        val hadActivePipeline = exoPlayer.playbackState != Player.STATE_IDLE
        if (hadActivePipeline) {
            exoPlayer.stop()
        }
        audioFocusManager.abandonFocus()
        if (_state.value.isPlaying || _state.value.isLoading) {
            _state.update { it.copy(isPlaying = false, isLoading = false) }
        }
        persistSnapshotAsync(force = true)
        return ExternalMediaTakeoverResult(
            wasPlaying = wasPlaying,
            releasedActivePipeline = hadActivePipeline,
        )
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        if (exoInitialized && exoPlayer.currentMediaItem != null) {
            exoPlayer.seekTo(clamped)
        } else {
            pendingResumePositionMs = clamped
        }
        updatePositionAndLyric(clamped, forceEmitProgress = true)
        persistSnapshotAsync(force = true, debounceMs = 1_000L)
    }

    fun skipNext() {
        val s = _state.value
        if (s.queue.isEmpty()) return

        // 私人漫游电台模式下（非单曲循环）：永远向队尾新歌顺延，绝不播完 5 首又绕回第 1 首
        if (s.isRadioMode && s.repeatMode != RepeatMode.SINGLE) {
            val forwardPlanned = plannedNextIndex.takeIf { it in s.queue.indices && it > s.currentIndex }
            val nextIdx = forwardPlanned ?: (s.currentIndex + 1).takeIf { it in s.queue.indices }
            if (nextIdx != null) {
                playIndex(nextIdx)
                return
            }

            // 已抵达当前队尾：挂起等待正在进行的续拉或立即同步拉新歌，再按当前歌 mid 精准续播（免疫滑动窗口裁剪下标变化）
            if (radioAdvanceJob?.isActive == true) return
            val anchorMid = s.currentSong?.mid
            radioAdvanceJob = scope.launch {
                _state.update { it.copy(isLoading = true, statusMessage = "正在续拉下一批私人漫游歌曲…") }
                val running = radioAppendJob
                if (running != null && running.isActive) {
                    runCatching { running.join() }
                }
                val midIdxBefore = _state.value.let { st ->
                    anchorMid?.let { m -> st.queue.indexOfFirst { it.mid == m } }
                        ?.takeIf { it >= 0 } ?: st.currentIndex
                }
                if (_state.value.isRadioMode && _state.value.queue.lastIndex <= midIdxBefore) {
                    fetchAndAppendRadioTracksNow()
                }
                val after = _state.value
                if (!after.isRadioMode) return@launch
                val latestAnchorIdx = anchorMid?.let { m -> after.queue.indexOfFirst { it.mid == m } }
                    ?.takeIf { it >= 0 } ?: after.currentIndex
                val freshIdx = (latestAnchorIdx + 1).takeIf { it in after.queue.indices }
                if (freshIdx != null) {
                    playIndex(freshIdx)
                } else {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = "暂未能拉取更多漫游歌曲，请检查网络后重试下一首",
                        )
                    }
                }
            }
            return
        }

        val nextIdx = if (plannedNextIndex in s.queue.indices && (s.queue.size == 1 || plannedNextIndex != s.currentIndex)) {
            plannedNextIndex
        } else {
            computeNextIndex(s.queue, s.currentIndex, s.repeatMode, s.isRadioMode)
        }
        if (nextIdx in s.queue.indices) {
            playIndex(nextIdx)
        }
    }

    fun skipPrevious() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        if (exoInitialized && exoPlayer.currentPosition > 4_000L) {
            seekTo(0L)
            return
        }
        val prevIdx = if (s.currentIndex <= 0) s.queue.lastIndex else s.currentIndex - 1
        playIndex(prevIdx)
    }

    fun cycleRepeatMode() {
        _state.update {
            val next = when (it.repeatMode) {
                RepeatMode.LIST -> RepeatMode.SINGLE
                RepeatMode.SINGLE -> RepeatMode.SHUFFLE
                RepeatMode.SHUFFLE -> RepeatMode.LIST
            }
            it.copy(repeatMode = next)
        }
        recomputeUpcomingIndex(forcePick = true)
        persistSnapshotAsync(force = true)
        scheduleNextTrackPreload(delayMs = 500L)
    }

    /** 直接切换到指定循环模式（支持积木播控岛独立随机键与循环键）。 */
    fun setRepeatMode(mode: RepeatMode) {
        if (_state.value.repeatMode == mode) return
        _state.update { it.copy(repeatMode = mode) }
        recomputeUpcomingIndex(forcePick = true)
        persistSnapshotAsync(force = true)
        scheduleNextTrackPreload(delayMs = 500L)
    }

    fun hasQueue(): Boolean = _state.value.queue.isNotEmpty()

    private fun onTrackCompleted() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        if (s.repeatMode == RepeatMode.SINGLE) {
            exoPlayer.seekTo(0L)
            exoPlayer.play()
        } else {
            skipNext()
        }
    }

    /** 切换音质顺位后，清空旧音质预加载缓存并保留当前曲目进度热切音源。 */
    fun reloadCurrentTrackForQualityChange() {
        clearPreloadCacheState()
        if (_state.value.currentSong == null) return
        val savedPos = if (exoInitialized) exoPlayer.currentPosition.coerceAtLeast(0L) else 0L
        val wasPlaying = if (exoInitialized) (exoPlayer.isPlaying || exoPlayer.playWhenReady) else true
        loadAndPlayCurrent(
            overrideQualityChain = null,
            startPositionMs = savedPos,
            autoPlay = wasPlaying,
        )
    }

    /** 仅更新次选/第三顺位且当前曲目已命中首选时，无打断清空旧预加载并按新顺位重排下一首预热。 */
    fun invalidatePreloadCacheForQualityChange() {
        clearPreloadCacheState()
        if (_state.value.currentSong != null) {
            scheduleNextTrackPreload(delayMs = 400L)
        }
    }

    private fun clearPreloadCacheState() {
        cancelActivePreload()
        preloadCache.clear()
        _state.update {
            it.copy(
                isPreloadingNext = false,
                preloadedNextSongMid = "",
                preloadedNextSongTitle = "",
                preloadedNextQualityLabel = "",
                preloadedNextCachedKb = 0,
            )
        }
    }

    /** 当前高阶音质在解码阶段失败时，按用户三档回落链路取紧随其后的下一段安全音质链。 */
    private fun nextFallbackChainAfter(failedQuality: AudioQuality): List<AudioQuality> {
        val full = AudioQuality.buildFallbackChain(
            priorityChain = sessionStore.current.qualityPriorityChain,
            includeDolby = QqMusicRepository.deviceSupportsDolbyEac3(),
        )
        val idx = full.indexOf(failedQuality)
        val remaining = if (idx >= 0 && idx + 1 < full.size) {
            full.subList(idx + 1, full.size)
        } else {
            emptyList()
        }
        return remaining.ifEmpty { listOf(AudioQuality.FLAC, AudioQuality.HQ_320, AudioQuality.STANDARD_128) }
    }

    // ---- 三级下一首预加载引擎（URL 取票 + 歌词 + Media3 磁盘热缓存前 6 MB） ----

    private fun computeNextIndex(
        queue: List<Song>,
        curIdx: Int,
        mode: RepeatMode,
        isRadioMode: Boolean = false,
    ): Int {
        if (queue.isEmpty()) return -1
        if (isRadioMode && mode != RepeatMode.SINGLE) {
            val next = curIdx + 1
            return if (next in queue.indices) next else -1
        }
        if (queue.size == 1) return 0
        return when (mode) {
            RepeatMode.SINGLE -> curIdx
            RepeatMode.SHUFFLE -> {
                var pick = Random.nextInt(queue.size)
                if (pick == curIdx) pick = (pick + 1) % queue.size
                pick
            }
            RepeatMode.LIST -> (curIdx + 1) % queue.size
        }
    }

    private data class UpcomingMeta(
        val upcomingIndex: Int = -1,
        val mid: String = "",
        val title: String = "",
        val qualityLabel: String = "",
        val cachedKb: Int = 0,
    )

    private fun computeUpcomingMeta(
        queue: List<Song>,
        currentIndex: Int,
        repeatMode: RepeatMode,
        isRadioMode: Boolean,
        forcePick: Boolean,
    ): UpcomingMeta {
        if (queue.size <= 1 || repeatMode == RepeatMode.SINGLE) {
            plannedNextIndex = -1
            return UpcomingMeta()
        }
        val invalidForRadio = isRadioMode && (plannedNextIndex !in queue.indices || plannedNextIndex <= currentIndex)
        if (forcePick || invalidForRadio || plannedNextIndex !in queue.indices || plannedNextIndex == currentIndex) {
            plannedNextIndex = computeNextIndex(queue, currentIndex, repeatMode, isRadioMode)
        }
        if (plannedNextIndex !in queue.indices) {
            return UpcomingMeta()
        }
        val upSong = queue.getOrNull(plannedNextIndex)
        val cached = upSong?.let { preloadCache[it.mid] }
        val targetChain = sessionStore.current.qualityPriorityChain
        val validCached = cached?.takeIf { it.requestedQualityChain == targetChain && it.isFresh() }
        return UpcomingMeta(
            upcomingIndex = plannedNextIndex,
            mid = validCached?.songMid.orEmpty(),
            title = if (validCached != null) upSong?.title.orEmpty() else "",
            qualityLabel = validCached?.playInfo?.quality?.shortLabel.orEmpty(),
            cachedKb = ((validCached?.cachedBytes ?: 0L) / 1024L).toInt(),
        )
    }

    private fun recomputeUpcomingIndex(forcePick: Boolean) {
        val s = _state.value
        val meta = computeUpcomingMeta(s.queue, s.currentIndex, s.repeatMode, s.isRadioMode, forcePick)
        _state.update {
            it.copy(
                upcomingIndex = meta.upcomingIndex,
                isPreloadingNext = if (meta.upcomingIndex < 0) false else it.isPreloadingNext,
                preloadedNextSongMid = meta.mid,
                preloadedNextSongTitle = meta.title,
                preloadedNextQualityLabel = meta.qualityLabel,
                preloadedNextCachedKb = meta.cachedKb,
            )
        }
    }

    private fun scheduleNextTrackPreload(delayMs: Long = 5_000L) {
        cancelActivePreload()
        val gen = preloadGeneration.get()
        val s = _state.value
        if (s.queue.size <= 1 || s.repeatMode == RepeatMode.SINGLE) return
        if (plannedNextIndex !in s.queue.indices || plannedNextIndex == s.currentIndex) {
            recomputeUpcomingIndex(forcePick = true)
        }
        val nextIdx = plannedNextIndex
        val nextSong = s.queue.getOrNull(nextIdx) ?: return
        val targetChain = sessionStore.current.qualityPriorityChain

        // 若内存与磁盘均已热身完毕，直接同步 UI 状态
        val existing = preloadCache[nextSong.mid]
        if (existing != null && existing.requestedQualityChain == targetChain && existing.isFresh() && existing.audioWarmed) {
            _state.update {
                it.copy(
                    upcomingIndex = nextIdx,
                    isPreloadingNext = false,
                    preloadedNextSongMid = nextSong.mid,
                    preloadedNextSongTitle = nextSong.title,
                    preloadedNextQualityLabel = existing.playInfo.quality.shortLabel,
                    preloadedNextCachedKb = (existing.cachedBytes / 1024L).toInt(),
                )
            }
            return
        }

        preloadJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            // 二次确认仍指向同一下一首
            if (_state.value.queue.getOrNull(plannedNextIndex)?.mid != nextSong.mid) return@launch
            _state.update { it.copy(isPreloadingNext = true, upcomingIndex = nextIdx) }

            val entry = withContext(Dispatchers.IO) {
                try {
                    // 使用 supervisorScope + 子协程独立捕获，杜绝弱网超时等异常绕过 try/catch 击穿父 scope 导致闪退重启
                    supervisorScope {
                        // 1+2 级：并行解析下一首播放地址与歌词
                        val urlDeferred = async {
                            if (existing != null && existing.requestedQualityChain == targetChain && existing.isFresh()) {
                                Result.success(existing.playInfo)
                            } else {
                                try {
                                    repository.resolvePlayUrl(nextSong, qualityPriorityChain = targetChain)
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (t: Throwable) {
                                    Result.failure(t)
                                }
                            }
                        }
                        val lyricDeferred = async {
                            if (existing != null && existing.lyrics.isNotEmpty()) {
                                existing.lyrics
                            } else {
                                try {
                                    fetchLyricWithCache(nextSong.mid)
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (_: Throwable) {
                                    emptyList()
                                }
                            }
                        }
                        val playInfo = urlDeferred.await().getOrNull()
                        if (playInfo == null) {
                            lyricDeferred.cancel()
                            return@supervisorScope null
                        }
                        var lyrics = lyricDeferred.await()
                        val replaced = playInfo.replacedSong
                        if (replaced != null && replaced.mid != nextSong.mid) {
                            val durationDiff = if (nextSong.durationSec > 0 && replaced.durationSec > 0) {
                                abs(replaced.durationSec - nextSong.durationSec)
                            } else {
                                0
                            }
                            if (lyrics.isEmpty() || durationDiff > 3) {
                                val replacedLyrics = fetchLyricWithCache(replaced.mid)
                                if (replacedLyrics.isNotEmpty()) {
                                    lyrics = replacedLyrics
                                }
                            }
                        }

                        if (preloadGeneration.get() != gen || !isActive) return@supervisorScope null
                        // 先把 1+2 级写入内存表，哪怕用户此刻立刻点下一首也能 0ms 免取票
                        val partial = PreloadedTrack(
                            songMid = nextSong.mid,
                            requestedQualityChain = targetChain,
                            playInfo = playInfo,
                            lyrics = lyrics,
                            resolvedAtMs = System.currentTimeMillis(),
                            cachedBytes = existing?.cachedBytes ?: 0L,
                            audioWarmed = false,
                        )
                        preloadCache[nextSong.mid] = partial

                        // 3 级：通过 Media3 CacheWriter 预热音频流进 SimpleCache（按实际可播 mid 建缓存键）
                        val cacheKey = buildCacheKey(replaced?.mid ?: nextSong.mid, playInfo.quality)
                        var warmedBytes = warmAudioIntoCache(playInfo.url, cacheKey, gen)
                        if (preloadGeneration.get() != gen || !isActive) return@supervisorScope null
                        if (warmedBytes <= 0L) {
                            warmedBytes = queryCachedBytes(cacheKey)
                        }

                        val completed = partial.copy(
                            cachedBytes = warmedBytes,
                            audioWarmed = warmedBytes > 0L,
                        )
                        if (preloadGeneration.get() != gen || !isActive) return@supervisorScope null
                        preloadCache[nextSong.mid] = completed
                        trimPreloadCache()
                        completed
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.w(TAG, "Next track preload failed for ${nextSong.mid}: ${t.message}")
                    null
                }
            }

            if (_state.value.queue.getOrNull(plannedNextIndex)?.mid == nextSong.mid) {
                if (entry != null) {
                    _state.update {
                        it.copy(
                            isPreloadingNext = false,
                            preloadedNextSongMid = nextSong.mid,
                            preloadedNextSongTitle = nextSong.title,
                            preloadedNextQualityLabel = entry.playInfo.quality.shortLabel,
                            preloadedNextCachedKb = (entry.cachedBytes / 1024L).toInt(),
                        )
                    }
                } else {
                    _state.update { it.copy(isPreloadingNext = false) }
                }
            }
        }
    }

    private suspend fun warmAudioIntoCache(url: String, cacheKey: String, expectedGen: Long): Long {
        if (preloadGeneration.get() != expectedGen) return 0L
        val dsFactory = mediaDataSourceFactory ?: return 0L
        val already = queryCachedBytes(cacheKey)
        if (already >= PRELOAD_AUDIO_BYTES) return already

        var downloaded = already
        val dataSpec = DataSpec.Builder()
            .setUri(Uri.parse(url))
            .setPosition(0L)
            .setLength(PRELOAD_AUDIO_BYTES)
            .setKey(cacheKey)
            .build()
        val cacheDataSource = dsFactory.createDataSourceForDownloading()
        val writer = CacheWriter(
            cacheDataSource,
            dataSpec,
            ByteArray(32 * 1024),
        ) { _, bytesCached, _ ->
            downloaded = bytesCached
        }
        activePreloadWriter.set(writer)
        if (preloadGeneration.get() != expectedGen || !kotlinx.coroutines.currentCoroutineContext().isActive) {
            activePreloadWriter.compareAndSet(writer, null)
            runCatching { writer.cancel() }
            return 0L
        }
        try {
            writer.cache()
        } catch (ce: CancellationException) {
            runCatching { writer.cancel() }
            throw ce
        } catch (_: Throwable) {
            // 部分音轨总大小小于 2MB 或被主动取消时正常收敛
        } finally {
            activePreloadWriter.compareAndSet(writer, null)
        }
        if (preloadGeneration.get() != expectedGen || !kotlinx.coroutines.currentCoroutineContext().isActive) {
            return 0L
        }
        return maxOf(downloaded, queryCachedBytes(cacheKey))
    }

    private fun queryCachedBytes(cacheKey: String): Long {
        val cache = audioSimpleCache ?: return 0L
        return runCatching {
            cache.getCachedBytes(cacheKey, 0L, PRELOAD_AUDIO_BYTES)
        }.getOrDefault(0L)
    }

    private fun buildCacheKey(songMid: String, quality: AudioQuality): String =
        "${songMid}_${quality.prefix}"

    private fun trimPreloadCache() {
        val now = System.currentTimeMillis()
        preloadCache.entries.removeIf { !it.value.isFresh(now) }
        if (preloadCache.size > MAX_PRELOAD_CACHE_ENTRIES) {
            val oldest = preloadCache.entries.sortedBy { it.value.resolvedAtMs }
                .take(preloadCache.size - MAX_PRELOAD_CACHE_ENTRIES)
            oldest.forEach { preloadCache.remove(it.key) }
        }
    }

    // ---- 核心曲目加载与播放 ----------------------------------------------------

    private fun loadAndPlayCurrent(
        overrideQualityChain: List<AudioQuality>? = null,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = true,
    ) {
        val song = _state.value.currentSong ?: return
        playJob?.cancel()
        cancelActivePreload()
        replacedLyricJob?.cancel()
        refreshSongGenreFor(song)

        val targetChain = overrideQualityChain?.takeIf { it.isNotEmpty() }
            ?: sessionStore.current.qualityPriorityChain
        val primaryQuality = targetChain.first()
        val preloaded = preloadCache[song.mid]?.takeIf {
            overrideQualityChain == null && it.requestedQualityChain == targetChain && it.isFresh()
        }

        if (startPositionMs <= 0L || _state.value.lyrics.isEmpty()) {
            lyricJob?.cancel()
            val cachedLines = preloaded?.lyrics?.takeIf { it.isNotEmpty() } ?: lyricMemoryCache.get(song.mid)
            if (cachedLines != null && cachedLines.isNotEmpty()) {
                val matchedIdx = LrcParser.findActiveLineIndex(cachedLines, _progressState.value.positionMs)
                if (_state.value.lyrics !== cachedLines) {
                    _state.update { it.copy(lyrics = cachedLines) }
                }
                if (_lyricIndexState.value != matchedIdx) {
                    _lyricIndexState.value = matchedIdx
                    _progressState.update { cur -> cur.copy(currentLyricIndex = matchedIdx) }
                }
            } else {
                lyricJob = scope.launch {
                    val lines = withContext(Dispatchers.IO) { fetchLyricWithCache(song.mid) }
                    if (_state.value.currentSong?.mid == song.mid) {
                        val matchedIdx = LrcParser.findActiveLineIndex(lines, _progressState.value.positionMs)
                        _state.update { it.copy(lyrics = lines) }
                        _lyricIndexState.value = matchedIdx
                        _progressState.update { cur -> cur.copy(currentLyricIndex = matchedIdx) }
                    }
                }
            }
        }

        playJob = scope.launch {
            // 确保首次起播前后台硬件探测与车机多声道总线匹配已就绪（冷启后通常 <80ms 已完成）
            if (!initialProbeCompleted) {
                runCatching { initialProbeJob?.join() }
            }
            nativeVorbisStreamSummary = ""
            nativeVorbisMultichannelSource = false

            val result: Result<PlayUrlResult> = if (preloaded != null) {
                // 预加载命中时不额外提前发射一次中间态，直接合并至下方 onSuccess 原子更新，减少切歌重组
                Result.success(preloaded.playInfo)
            } else {
                _state.update {
                    it.copy(
                        isLoading = true,
                        activeQuality = null,
                        audioFormatSummary = "",
                        isNativeMultichannelSource = false,
                        spatialNotice = if (overrideQualityChain != null) it.spatialNotice else "",
                        statusMessage = "正在按 ${targetChain.distinct().joinToString("›") { q -> q.shortLabel }} 解析：${song.title}",
                        errorMessage = "",
                    )
                }
                withContext(Dispatchers.IO) {
                    try {
                        repository.resolvePlayUrl(song, qualityPriorityChain = targetChain)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        Result.failure(t)
                    }
                }
            }
            if (_state.value.currentSong?.mid != song.mid) return@launch

            result.onSuccess { playInfo ->
                val metadata = MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(song.artists)
                    .setAlbumTitle(song.albumName)
                    .apply {
                        if (song.coverUrl.isNotBlank()) {
                            setArtworkUri(Uri.parse(song.coverUrl))
                        }
                    }
                    .build()

                val replaced = playInfo.replacedSong
                val cacheKey = buildCacheKey(replaced?.mid ?: song.mid, playInfo.quality)
                val item = MediaItem.Builder()
                    .setMediaId(song.mediaId)
                    .setUri(playInfo.url)
                    .setCustomCacheKey(cacheKey)
                    .setMediaMetadata(metadata)
                    .build()

                val slotHit = targetChain.indexOf(playInfo.quality)
                val statusText = buildString {
                    if (replaced != null) append("已替换同版本 · ")
                    if (preloaded != null) append("预加载命中 · ")
                    append(playInfo.quality.label)
                    when (slotHit) {
                        0 -> Unit
                        1 -> append("（次选命中）")
                        2 -> append("（第三顺位命中）")
                        else -> append("（由 ${primaryQuality.shortLabel} 向下回落）")
                    }
                    append(" · ")
                    append(playInfo.fileName)
                }

                // 在 prepare 之前按实际解析到的音质档位完成路由决策与车机专属总线绑定，并合并为单次 UI 状态更新
                currentSourceCategory = playInfo.quality.toSpatialSourceCategory()
                val (decision, busLabel) = applySpatialConfig(
                    config = sessionStore.current.spatialConfig,
                    allowReload = false,
                    emitState = false,
                )

                // 在 setMediaItem / prepare / play 之前同步完成流派 EQ 与曲目级固定响度，杜绝开播半秒后突然跳音
                if (replaced != null && song.genreCode <= 0 && replaced.genreCode > 0) {
                    refreshSongGenreFor(song, fallbackGenreCode = replaced.genreCode)
                }
                updateTrackVolumeContext(
                    effectiveSong = replaced ?: song,
                    fallbackSong = song,
                    isMultichannelSource = playInfo.quality.isMultichannelSource,
                    allowAsyncLookup = true,
                )

                val shouldNotifyReplacement = playInfo.replaceNotice.isNotBlank() &&
                    !(overrideQualityChain != null && startPositionMs > 0L)

                _state.update {
                    it.copy(
                        isLoading = if (preloaded != null) !preloaded.audioWarmed else true,
                        activeQuality = playInfo.quality,
                        activeSourceCategory = currentSourceCategory,
                        spatialDecision = decision,
                        activeSpatialEngine = spatialProcessor.activeEngineType,
                        spatialEngineRuntimeInfo = spatialProcessor.activeEngineRuntimeInfo,
                        activeSpatialLayout = decision.resolvedLayout,
                        activeOutputBusLabel = busLabel,
                        audioFormatSummary = "",
                        isNativeMultichannelSource = (spatialProcessor.isNativeMultichannelPassthrough ||
                            (nativeVorbisMultichannelSource && !decision.effectiveMode.isSpatialEngine)),
                        spatialNotice = playInfo.note.ifBlank { if (preloaded != null) "" else it.spatialNotice },
                        statusMessage = statusText,
                        errorMessage = "",
                        playbackNotice = if (shouldNotifyReplacement) playInfo.replaceNotice else it.playbackNotice,
                        playbackNoticeNonce = if (shouldNotifyReplacement) it.playbackNoticeNonce + 1L else it.playbackNoticeNonce,
                    )
                }
                val canAutoPlay = if (autoPlay) {
                    EmbeddedCarPlayManager.yieldMediaAudioForHeadUnitPlayback()
                    audioFocusManager.ensureFocusForPlay()
                } else {
                    false
                }
                exoPlayer.setMediaItem(item, startPositionMs.coerceAtLeast(0L))
                exoPlayer.prepare()
                exoPlayer.playWhenReady = canAutoPlay
                // 同版本替换后若原曲缺歌词或时长差 > 3 秒，按新 songMid 补齐/对齐歌词时间轴
                if (replaced != null && replaced.mid != song.mid && preloaded == null) {
                    val durationDiff = if (song.durationSec > 0 && replaced.durationSec > 0) {
                        abs(replaced.durationSec - song.durationSec)
                    } else {
                        0
                    }
                    replacedLyricJob?.cancel()
                    replacedLyricJob = scope.launch {
                        lyricJob?.join()
                        if (_state.value.currentSong?.mid != song.mid) return@launch
                        if (_state.value.lyrics.isEmpty() || durationDiff > 3) {
                            val replacedLines = withContext(Dispatchers.IO) { fetchLyricWithCache(replaced.mid) }
                            if (replacedLines.isNotEmpty() && _state.value.currentSong?.mid == song.mid) {
                                val matchedIdx = LrcParser.findActiveLineIndex(replacedLines, _progressState.value.positionMs)
                                _state.update { it.copy(lyrics = replacedLines) }
                                _lyricIndexState.value = matchedIdx
                                _progressState.update { cur ->
                                    cur.copy(currentLyricIndex = matchedIdx)
                                }
                            }
                        }
                    }
                }
            }.onFailure { err ->
                if (exoInitialized) {
                    exoPlayer.stop()
                    audioFocusManager.abandonFocus()
                }
                _state.update {
                    it.copy(
                        isPlaying = false,
                        isLoading = false,
                        statusMessage = "",
                        errorMessage = err.message ?: "无法获取播放地址",
                    )
                }
            }
        }
    }

    private fun startPositionTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                updatePositionAndLyric(pos)
                persistSnapshotAsync(force = false)
                // 自适应降频：仅在带歌词播放页前台展示时走 250ms 毫秒级切句；
                // 首页/设置/全景声/无歌词皮肤精准对齐到下一整秒边界（~1000ms），主线程唤醒直降 75%！
                val hasLyrics = _state.value.lyrics.isNotEmpty()
                val sleepMs = if (lyricTickerHighPrecision && hasLyrics) {
                    250L
                } else {
                    val toNextSec = 1000L - (pos % 1000L) + 25L
                    toNextSec.coerceIn(240L, 1040L)
                }
                delay(sleepMs)
            }
        }
    }

    private fun updatePositionAndLyric(posMs: Long, forceEmitProgress: Boolean = false) {
        val curState = _state.value
        val dur = if (exoInitialized) {
            exoPlayer.duration.takeIf { it > 0L } ?: curState.durationMs
        } else {
            curState.durationMs
        }
        // 每次心跳均执行轻量二分查表（<1μs 零分配），无论当前处于 250ms 还是 1000ms 周期，
        // 歌词索引都严格跟随播放进度实时推进，绝不会因竞态或降频出现“切到歌词视图一动不动”。
        val hasLyrics = curState.lyrics.isNotEmpty()
        val idx = if (hasLyrics) {
            LrcParser.findActiveLineIndex(curState.lyrics, posMs)
        } else {
            -1
        }

        if (_lyricIndexState.value != idx) {
            _lyricIndexState.value = idx
        }

        val prevProg = _progressState.value
        val secChanged = (prevProg.positionMs / 1000L) != (posMs / 1000L)
        if (forceEmitProgress || secChanged || prevProg.durationMs != dur) {
            _progressState.value = PlaybackProgressState(
                positionMs = posMs,
                durationMs = dur,
                currentLyricIndex = idx,
            )
        }

        val decision = spatialProcessor.activeDecision
        val liveSummary = nativeVorbisStreamSummary.ifBlank { spatialProcessor.lastInputFormatSummary }
            .ifBlank { curState.audioFormatSummary }
        val liveNativeMch = spatialProcessor.isNativeMultichannelPassthrough ||
            (nativeVorbisMultichannelSource && !decision.effectiveMode.isSpatialEngine)
        val liveEngType = spatialProcessor.activeEngineType
        val liveEngInfo = spatialProcessor.activeEngineRuntimeInfo.ifBlank { curState.spatialEngineRuntimeInfo }

        if (curState.durationMs != dur ||
            curState.spatialDecision != decision ||
            curState.audioFormatSummary != liveSummary ||
            curState.isNativeMultichannelSource != liveNativeMch ||
            curState.activeSpatialEngine != liveEngType ||
            curState.spatialEngineRuntimeInfo != liveEngInfo
        ) {
            _state.update { cur ->
                cur.copy(
                    durationMs = dur,
                    spatialDecision = decision,
                    audioFormatSummary = liveSummary,
                    isNativeMultichannelSource = liveNativeMch,
                    activeSpatialEngine = liveEngType,
                    spatialEngineRuntimeInfo = liveEngInfo,
                )
            }
        }
    }

    /** 释放播放器、原生 SAF 句柄与磁盘缓存资源（用于测试与进程彻底销毁清理）。 */
    fun release() {
        flushPlaybackSnapshot(sync = true)
        sessionStore.flushEqConfig(sync = true)
        tickerJob?.cancel()
        playJob?.cancel()
        lyricJob?.cancel()
        replacedLyricJob?.cancel()
        cancelActivePreload()
        radioAppendJob?.cancel()
        radioAdvanceJob?.cancel()
        snapshotJob?.cancel()
        initialProbeJob?.cancel()
        vehicleProbeJob?.cancel()
        volumeMetaFetchJob?.cancel()
        if (exoInitialized) {
            runCatching { audioFocusManager.release() }
            runCatching { exoPlayer.release() }
        }
        spatialProcessor.releaseAllCachedEngines()
        eqProcessor.releaseAllCachedEngines()
        if (audioCacheInitialized) {
            runCatching { audioSimpleCache?.release() }
        }
        runCatching { audioCacheDbProvider?.close() }
        audioCacheDbProvider = null
        preloadCache.clear()
        lyricMemoryCache.evictAll()
        trackVolumeMetaCache.evictAll()
        scope.cancel()
    }

    private fun ensureServiceStarted() {
        runCatching {
            val intent = Intent(context, CarMusicService::class.java)
            context.startService(intent)
        }
    }

    companion object {
        private const val TAG = "CarPlaybackEngine"
        private const val AUDIO_CACHE_DIR_NAME = "audio_stream_cache"
        private const val PRELOAD_AUDIO_BYTES = 2L * 1024L * 1024L
        private const val PRELOAD_TTL_MS = 15L * 60L * 1000L
        private const val MAX_PRELOAD_CACHE_ENTRIES = 32
        private const val SNAPSHOT_AUTO_SAVE_INTERVAL_MS = 12_000L
        private const val RADIO_MAX_HISTORY_BEHIND = 12
        private const val RADIO_TRIM_TRIGGER_BEHIND = 18
    }
}
