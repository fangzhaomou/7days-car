package com.qqmusic.car.ui

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.view.Window
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import com.qqmusic.car.BuildConfig
import com.qqmusic.car.CarMusicApp
import com.qqmusic.car.cache.AppMemoryCacheRegistry
import com.qqmusic.car.carplay.EmbeddedCarPlayManager
import com.qqmusic.car.carplay.EmbeddedCarPlayUiState
import com.qqmusic.car.carplay.audio.CarPlayNowPlayingState
import com.qqmusic.car.data.CachedHomeFeed
import com.qqmusic.car.data.FormatUtils
import java.io.File
import com.qqmusic.car.perf.AppPerfSnapshot
import com.qqmusic.car.data.AlbumArea
import com.qqmusic.car.data.AlbumSummary
import com.qqmusic.car.data.ApkInstallerTarget
import com.qqmusic.car.data.AppUpdater
import com.qqmusic.car.data.AudioQuality
import com.qqmusic.car.data.ChartInfo
import com.qqmusic.car.data.DiagnosticItem
import com.qqmusic.car.data.LyricLine
import com.qqmusic.car.data.PlaylistCategory
import com.qqmusic.car.data.PlaylistSummary
import com.qqmusic.car.data.QrLoginType
import com.qqmusic.car.data.QrPollResult
import com.qqmusic.car.data.QqMusicAppLogin
import com.qqmusic.car.data.QqSessionStore
import com.qqmusic.car.data.QqWeChatLogin
import com.qqmusic.car.data.QqWebLogin
import com.qqmusic.car.data.RecommendEntryCard
import com.qqmusic.car.data.ReleaseManifest
import com.qqmusic.car.data.ReleasePatchEntry
import com.qqmusic.car.data.SessionState
import com.qqmusic.car.data.Song
import com.qqmusic.car.data.SongComment
import com.qqmusic.car.player.PlaybackProgressState
import com.qqmusic.car.player.PlaybackUiState
import com.qqmusic.car.spatial.ChannelTestPlayer
import com.qqmusic.car.spatial.EqConfig
import com.qqmusic.car.spatial.EqLiveBadgeState
import com.qqmusic.car.spatial.SongGenreInfo
import com.qqmusic.car.spatial.SpatialCapabilityReport
import com.qqmusic.car.spatial.SpatialConfig
import com.qqmusic.car.spatial.SpatialDeviceProbe
import com.qqmusic.car.spatial.SpatialLayout
import com.qqmusic.car.spatial.SpatialSpeaker
import com.qqmusic.car.spatial.TrackVolumeBalanceState
import com.qqmusic.car.spatial.VehicleProfileRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class StorageCacheStats(
    val audioBytes: Long = 0L,
    val audioLimitBytes: Long = QqSessionStore.DEFAULT_AUDIO_CACHE_LIMIT_MB.toLong() * 1024L * 1024L,
    val imageDiskBytes: Long = 0L,
    val imageLimitBytes: Long = QqSessionStore.DEFAULT_IMAGE_CACHE_LIMIT_MB.toLong() * 1024L * 1024L,
    val imageMemBytes: Long = 0L,
    val updateBytes: Long = 0L,
    val otherCacheBytes: Long = 0L,
    val isScanning: Boolean = false,
    val isClearing: Boolean = false,
) {
    val totalDiskBytes: Long
        get() = audioBytes + imageDiskBytes + updateBytes + otherCacheBytes
}

enum class CarTab(val title: String) {
    DISCOVER("主页"),
    SQUARE("歌单广场"),
    SEARCH("搜索"),
    SPATIAL("全景声"),
    SETTINGS("设置"),
}

enum class DiscoverSection(val title: String) {
    HOME("主页"),
    DAILY_30("每日30首"),
    GUESS_RADIO("猜你喜欢"),
    FOR_YOU("为你推荐"),
    CHARTS("热门榜单"),
    ENTRY_CARD("推荐专题"),
    MY_LIBRARY("我的歌单"),
    MY_PLAYLIST_DETAIL("歌单详情"),
}

enum class LibraryFilter(val title: String) {
    ALL("全部歌单"),
    CREATED("我创建的"),
    COLLECTED("收藏歌单"),
    ALBUMS("收藏专辑"),
}

enum class SquareSubMode(val title: String) {
    PLAYLISTS("精选歌单"),
    ALBUMS("新碟首发"),
}

enum class SearchMode(val title: String) {
    SONGS("单曲"),
    ALBUMS("专辑"),
    PLAYLISTS("歌单"),
}

@Immutable
enum class BottomSheetKind {
    ARTIST,
    ALBUM,
    PLAYLIST,
    DISCOVER_DETAIL,
    SPATIAL,
    COMMENTS,
    SIMILAR,
}

/**
 * 不可变字节数组包装器：避免 `CarUiState` 直接持有 `ByteArray?` 导致 Compose 编译器将整个 140+ 字段的
 * `CarUiState` 降级为 Unstable（无法跳过重组）。
 */
@Immutable
class ImmutableByteArray(val bytes: ByteArray) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is ImmutableByteArray && bytes.contentEquals(other.bytes))

    override fun hashCode(): Int = bytes.contentHashCode()
}

/** 高频 OTA 下载进度独立状态流（每 120ms 仅更新弹窗进度条，绝不触发主界面整树重组）。 */
@Immutable
data class OtaDownloadProgressState(
    val progress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val transferStage: String = "",
)

@Immutable
data class CarUiState(
    val activeTab: CarTab = CarTab.DISCOVER,
    // Discover & Personalized Recommendations
    val discoverSection: DiscoverSection = DiscoverSection.HOME,
    val daily30Title: String = "每日30首",
    val daily30CoverUrl: String = "",
    val daily30PlaylistId: String = "",
    val daily30Songs: List<Song> = emptyList(),
    val isLoadingDaily30: Boolean = false,
    val daily30Error: String = "",
    val guessSongs: List<Song> = emptyList(),
    val isLoadingGuess: Boolean = false,
    val guessError: String = "",
    val forYouTitle: String = "为你推荐",
    val forYouModuleId: String = "minister@5@liked_songs",
    val forYouShelfId: String = "207",
    val forYouSongs: List<Song> = emptyList(),
    val isLoadingForYou: Boolean = false,
    val forYouError: String = "",
    val entryCards: List<RecommendEntryCard> = emptyList(),
    val selectedEntryCard: RecommendEntryCard? = null,
    val entryCardSongs: List<Song> = emptyList(),
    val isLoadingEntryCard: Boolean = false,
    val entryCardError: String = "",
    // Charts
    val charts: List<ChartInfo> = emptyList(),
    val selectedChartId: Int = 26,
    val chartSongs: List<Song> = emptyList(),
    val isLoadingChart: Boolean = false,
    val chartError: String = "",
    // Playlist Square, New Albums & Detail Overlays
    val squareSubMode: SquareSubMode = SquareSubMode.PLAYLISTS,
    val playlistCategories: List<PlaylistCategory> = emptyList(),
    val selectedPlaylistCategoryId: Int = 0,
    val homeFeaturedPlaylists: List<PlaylistSummary> = emptyList(),
    val squarePlaylists: List<PlaylistSummary> = emptyList(),
    val isLoadingSquare: Boolean = false,
    val squareError: String = "",
    val albumAreas: List<AlbumArea> = emptyList(),
    val selectedAlbumAreaId: Int = 1,
    val homeNewAlbums: List<AlbumSummary> = emptyList(),
    val squareAlbums: List<AlbumSummary> = emptyList(),
    val isLoadingSquareAlbums: Boolean = false,
    val squareAlbumsError: String = "",
    val browsingPlaylist: PlaylistSummary? = null,
    val browsingPlaylistSongs: List<Song> = emptyList(),
    val isLoadingBrowsingPlaylist: Boolean = false,
    val browsingPlaylistError: String = "",
    // Library
    val libraryFilter: LibraryFilter = LibraryFilter.ALL,
    val librarySearchQuery: String = "",
    val playlists: List<PlaylistSummary> = emptyList(),
    val selectedPlaylistId: String = "",
    val playlistSongs: List<Song> = emptyList(),
    val isLoadingPlaylists: Boolean = false,
    val isLoadingPlaylistSongs: Boolean = false,
    val libraryError: String = "",
    val collectedAlbums: List<AlbumSummary> = emptyList(),
    val isLoadingCollectedAlbums: Boolean = false,
    val isMutatingAlbum: Boolean = false,
    // Playlist CRUD & Picker Dialogs
    val addToPlaylistTargetSong: Song? = null,
    val showCreatePlaylistDialog: Boolean = false,
    val isMutatingPlaylist: Boolean = false,
    // Favorite ("我喜欢") two-way sync
    val favoritePlaylistId: String = "",
    val favoriteSongMids: Set<String> = emptySet(),
    val favoriteBusyMids: Set<String> = emptySet(),
    // Search
    val searchMode: SearchMode = SearchMode.SONGS,
    val searchQuery: String = "",
    val suggestions: List<String> = emptyList(),
    val searchResults: List<Song> = emptyList(),
    val searchAlbumResults: List<AlbumSummary> = emptyList(),
    val searchPlaylistResults: List<PlaylistSummary> = emptyList(),
    val isSearching: Boolean = false,
    val searchError: String = "",
    // QR Login
    val qrLoginType: QrLoginType = QrLoginType.QQ_MUSIC_APP,
    val qrPngData: ImmutableByteArray? = null,
    val qrStatus: String = "点击下方按钮获取扫码二维码",
    val isQrLoading: Boolean = false,
    val isQrPolling: Boolean = false,
    val refreshFeedback: String = "",
    // Diagnostics
    val diagnostics: List<DiagnosticItem> = emptyList(),
    val isRunningDiagnostics: Boolean = false,
    // Storage & Cache
    val cacheStats: StorageCacheStats = StorageCacheStats(),
    // Spatial Audio Speaker Test
    val selectedSpeakerTestLayout: SpatialLayout = SpatialLayout.STEREO_SPATIAL,
    val activeTestingSpeaker: SpatialSpeaker? = null,
    val isSweepingSpeakers: Boolean = false,
    val speakerTestStatus: String = "",
    // Player presentation overlays & Now Playing tabs (similar songs / comments)
    val fullScreenLyricMode: Boolean = false,
    val showQueuePanel: Boolean = false,
    val showQualityPicker: Boolean = false,
    val showSpatialQuickDialog: Boolean = false,
    val showCommentsSheet: Boolean = false,
    val showSimilarSheet: Boolean = false,
    val showLoginDialog: Boolean = false,
    val similarSongsForMid: String = "",
    val similarSongs: List<Song> = emptyList(),
    val isLoadingSimilarSongs: Boolean = false,
    val similarSongsError: String = "",
    val commentsForMid: String = "",
    val songComments: List<SongComment> = emptyList(),
    val isLoadingComments: Boolean = false,
    val commentsError: String = "",
    // Online OTA Update (Resource Center)
    val currentVersionName: String = BuildConfig.VERSION_NAME,
    val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    val isCheckingUpdate: Boolean = false,
    val availableUpdate: ReleaseManifest? = null,
    val matchedUpdatePatch: ReleasePatchEntry? = null,
    val showUpdateDialog: Boolean = false,
    val isDownloadingUpdate: Boolean = false,
    val isInstallingUpdate: Boolean = false,
    val isSavingUpdateToDownload: Boolean = false,
    val updateDownloadedApkPath: String = "",
    val updateSavedDownloadLabel: String = "",
    val updateInstallerTargets: List<ApkInstallerTarget> = emptyList(),
    val updateFeedback: String = "",
    // Real-time Performance Dashboard Overlay & Now Playing Theme
    val showPerfOverlay: Boolean = false,
    val perfOverlayMini: Boolean = false,
    val perfOverlayResetNonce: Int = 0,
    val nowPlayingTheme: NowPlayingTheme = NowPlayingTheme.CLASSIC_STAGE,
    val appVisualTheme: AppVisualTheme = AppVisualTheme.OBSIDIAN_DARK,
    val appColorMode: AppColorMode = AppColorMode.FOLLOW_SYSTEM,
    val homeLayoutMode: HomeLayoutMode = HomeLayoutMode.CLASSIC_HOME,
    val autoPlayOnLaunch: Boolean = true,
    val verticalSwipeTrackEnabled: Boolean = true,
    val sodaDrawerExpanded: Boolean = false,
    val nowPlayingDisplayMode: NowPlayingDisplayMode = NowPlayingDisplayMode.ALBUM,
    val nowPlayingLyricBlur: Boolean = false,
    val sheetDismissThresholdPct: Int = SheetPullDismissConfig.DEFAULT_PCT,
    // Artist Quick-Search Dialog (点击歌手名弹出同歌手歌曲 / 专辑 / 歌单)
    val showArtistDialog: Boolean = false,
    val artistDialogCandidates: List<String> = emptyList(),
    val artistDialogSelected: String = "",
    val artistDialogMode: SearchMode = SearchMode.SONGS,
    val artistDialogSongs: List<Song> = emptyList(),
    val artistDialogAlbums: List<AlbumSummary> = emptyList(),
    val artistDialogPlaylists: List<PlaylistSummary> = emptyList(),
    val isLoadingArtistDialog: Boolean = false,
    val artistDialogError: String = "",
    // Quick Album Dialog (opened in-place from Now Playing without dismissing player)
    val showAlbumDialog: Boolean = false,
    val albumDialogTarget: AlbumSummary? = null,
    val albumDialogSongs: List<Song> = emptyList(),
    val isLoadingAlbumDialog: Boolean = false,
    val albumDialogError: String = "",
    // iOS 风格底部叠层弹窗栈顺序（底 -> 顶，最多 2 层真实叠加）
    val bottomSheetOrder: List<BottomSheetKind> = emptyList(),
)

class CarMusicViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as CarMusicApp
    private val sessionStore = app.sessionStore
    private val repository = app.repository
    private val homeFeedCache = app.homeFeedCache
    private val radioCoordinator = app.radioCoordinator
    val playbackEngine = app.playbackEngine
    private val uiPrefs = app.getSharedPreferences("qqmusic_car_ui_prefs", Context.MODE_PRIVATE)
    private val perfMonitor = app.perfMonitor

    val sessionState: StateFlow<SessionState> = sessionStore.state
    /** 独立 EQ 状态流：120Hz 拖频响曲线仅驱动 EQ 控制台局部重组，0 牵连主界面/Launcher（解决 P2-13）。 */
    val eqConfig: StateFlow<EqConfig> = sessionStore.eqConfigState
    val isEqBypassAudition: StateFlow<Boolean> = playbackEngine.eqBypassAuditionState
    val activeEqSampleRateHz: StateFlow<Int> = playbackEngine.activeEqSampleRateHz
    val activeSongGenre: StateFlow<SongGenreInfo?> = playbackEngine.activeSongGenre
    val activeVolumeBalance: StateFlow<TrackVolumeBalanceState> = playbackEngine.activeVolumeBalance
    /** 统一 EQ 微标流：CarPlay 音源时屏蔽上一首 QQ 音乐旧曲风与曲目均衡并精准反映 `applyToCarPlayMedia` 生效态。 */
    val eqLiveBadgeState: StateFlow<EqLiveBadgeState> = combine(
        playbackEngine.eqLiveBadgeState,
        EmbeddedCarPlayManager.nowPlaying,
        sessionStore.eqConfigState,
        playbackEngine.eqBypassAuditionState,
    ) { qqBadge, cpNowPlaying, eqCfg, bypass ->
        if (!cpNowPlaying.activeAsMusicSource) {
            qqBadge
        } else if (!eqCfg.applyToCarPlayMedia) {
            EqLiveBadgeState(
                genreShortLabel = "",
                eqShortLabel = if (eqCfg.enabled || eqCfg.loudnessEnabled) "EQ·未作用于CP" else "EQ·原声",
                isAutoGenreApplied = false,
                isEqActive = false,
                isBypassAudition = false,
            )
        } else {
            eqCfg.copy(volumeBalanceEnabled = false).buildLiveBadge(genre = null, isBypassAudition = bypass)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = playbackEngine.eqLiveBadgeState.value,
    )

    /** 局部订阅给全端 8 套播放页微胶囊与空歌词态的无线 CarPlay 音源状态流。 */
    internal val carPlaySourceBadgeState: StateFlow<CarPlaySourceBadgeState> = EmbeddedCarPlayManager.nowPlaying
        .map { np ->
            CarPlaySourceBadgeState(
                active = np.activeAsMusicSource,
                sourceLabel = np.sourceLabel,
                appName = np.appName,
                isPlaying = np.isPlaying,
            )
        }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = CarPlaySourceBadgeState(
                active = EmbeddedCarPlayManager.nowPlaying.value.activeAsMusicSource,
                sourceLabel = EmbeddedCarPlayManager.nowPlaying.value.sourceLabel,
                appName = EmbeddedCarPlayManager.nowPlaying.value.appName,
                isPlaying = EmbeddedCarPlayManager.nowPlaying.value.isPlaying,
            ),
        )

    /** 统一双音源播放状态：CarPlay 接管时（含暂停态）自动投影虚拟 Song 与封面至全部 8 套皮肤与桌面小卡片。 */
    val playbackState: StateFlow<PlaybackUiState> = combine(
        playbackEngine.state,
        EmbeddedCarPlayManager.nowPlaying,
        EmbeddedCarPlayManager.state,
    ) { qqState, cpNowPlaying, cpUi ->
        projectUnifiedPlaybackState(qqState, cpNowPlaying, cpUi)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = projectUnifiedPlaybackState(
            playbackEngine.state.value,
            EmbeddedCarPlayManager.nowPlaying.value,
            EmbeddedCarPlayManager.state.value,
        ),
    )

    private val _unifiedPlaybackProgress = MutableStateFlow(playbackEngine.progressState.value)
    /** 统一双音源播放进度流：CarPlay 播放中每 250ms 平滑推进，暂停态 0Hz 零唤醒，切回 QQ 音乐即时还原。 */
    val playbackProgress: StateFlow<PlaybackProgressState> = _unifiedPlaybackProgress.asStateFlow()

    val playbackLyricIndex: StateFlow<Int> = combine(
        playbackEngine.lyricIndexState,
        EmbeddedCarPlayManager.nowPlaying,
    ) { qqLyricIdx, cpNowPlaying ->
        if (cpNowPlaying.activeAsMusicSource) {
            if (cpNowPlaying.liveLyricLine.isNotBlank()) 0 else -1
        } else {
            qqLyricIdx
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = if (EmbeddedCarPlayManager.nowPlaying.value.activeAsMusicSource) {
            if (EmbeddedCarPlayManager.nowPlaying.value.liveLyricLine.isNotBlank()) 0 else -1
        } else {
            playbackEngine.lyricIndexState.value
        },
    )

    val spatialCapability: StateFlow<SpatialCapabilityReport> = playbackEngine.spatialCapability
    val perfState: StateFlow<AppPerfSnapshot> = perfMonitor.state

    private fun projectUnifiedPlaybackState(
        qqState: PlaybackUiState,
        cpNowPlaying: CarPlayNowPlayingState,
        cpUi: EmbeddedCarPlayUiState,
    ): PlaybackUiState {
        if (!cpNowPlaying.activeAsMusicSource) return qqState
        val virtualSong = cpNowPlaying.toVirtualSong()
        val safActive = cpUi.audioStats.spatialMediaActive || cpUi.config.routeCarPlayMediaToSaf712
        val formatHint = if (safActive) "CarPlay · SAF 7.1.2 全景声" else "CarPlay · 立体声"
        val carPlayLyrics = if (cpNowPlaying.liveLyricLine.isNotBlank()) {
            listOf(LyricLine(timeMs = 0L, text = cpNowPlaying.liveLyricLine))
        } else {
            emptyList()
        }
        return qqState.copy(
            queue = listOf(virtualSong),
            currentIndex = 0,
            isPlaying = cpNowPlaying.isPlaying,
            isLoading = false,
            isRadioMode = false,
            durationMs = cpNowPlaying.effectiveDurationMs,
            activeQuality = null,
            audioFormatSummary = formatHint,
            activeOutputBusLabel = cpUi.audioStats.routedBus.ifBlank { qqState.activeOutputBusLabel },
            lyrics = carPlayLyrics,
            statusMessage = "",
            errorMessage = "",
            isCarPlaySource = true,
            carPlayAppName = cpNowPlaying.appName,
            carPlaySourceLabel = cpNowPlaying.sourceLabel,
        )
    }

    /** 统一播控入口：CarPlay 活跃音源期间（含暂停态）优先控制/续播 CarPlay，否则控制车机 QQ 音乐。 */
    fun togglePlayPause() {
        if (EmbeddedCarPlayManager.nowPlaying.value.activeAsMusicSource) {
            EmbeddedCarPlayManager.toggleCarPlayPlayPause()
        } else {
            playbackEngine.togglePlayPause()
        }
    }

    fun skipNext() {
        if (EmbeddedCarPlayManager.nowPlaying.value.activeAsMusicSource) {
            EmbeddedCarPlayManager.sendCarPlayNextTrack()
        } else {
            playbackEngine.skipNext()
        }
    }

    fun skipPrevious() {
        if (EmbeddedCarPlayManager.nowPlaying.value.activeAsMusicSource) {
            EmbeddedCarPlayManager.sendCarPlayPreviousTrack()
        } else {
            playbackEngine.skipPrevious()
        }
    }

    fun seekTo(positionMs: Long) {
        val cp = EmbeddedCarPlayManager.nowPlaying.value
        if (cp.activeAsMusicSource) {
            if (cp.canSeek) {
                EmbeddedCarPlayManager.seekCarPlayMediaTo(positionMs)
            }
        } else {
            playbackEngine.seekTo(positionMs)
        }
    }

    /** 用户手动点击「切回 QQ 音乐」：恢复左侧音乐区与系统 MediaSession 归属并暂停 CarPlay 媒体。 */
    fun switchBackToQqMusic(autoPlay: Boolean = false) {
        EmbeddedCarPlayManager.switchMusicSourceBackToHeadUnit()
        if (autoPlay && playbackEngine.state.value.currentSong != null) {
            playbackEngine.play()
        }
        showFavoriteToast("已切回 QQ 音乐")
    }

    /** 独立悬浮 Toast 状态流（隔离至叶子节点订阅，弹/消 Toast 绝不触发 CarMusicRoot 整树重组）。 */
    private val _toastMessage = MutableStateFlow("")
    val toastMessage: StateFlow<String> = _toastMessage.asStateFlow()

    /** 高频 OTA 下载进度独立流（仅更新弹窗进度条订阅，避免每 120ms 冲刷整个 UI 树）。 */
    private val _otaProgress = MutableStateFlow(OtaDownloadProgressState())
    val otaProgress: StateFlow<OtaDownloadProgressState> = _otaProgress.asStateFlow()

    private val initialPerfOverlay = uiPrefs.getBoolean("perf_overlay_enabled", false)
    private val initialPerfMini = uiPrefs.getBoolean("perf_overlay_mini", false)
    private val initialClassicNowPlayingTheme = NowPlayingTheme.fromId(uiPrefs.getString("now_playing_theme", null))
    private val initialSodaNowPlayingTheme = uiPrefs.getString("soda_now_playing_theme", null)
        ?.let(NowPlayingTheme::fromId)
        ?: NowPlayingTheme.SODA_CLEAN
    private val rawSavedVisualThemeId = uiPrefs.getString("app_visual_theme", null)
    private val rawSavedColorModeId = uiPrefs.getString("app_color_mode", null)
    private val rawSavedHomeLayoutModeId = uiPrefs.getString("home_layout_mode", null)
    // 兼容旧版将「汽水极简」存于 app_visual_theme="soda_minimal" 的历史偏好，自动平滑拆分为材质 + 主页模式
    private val initialHomeLayoutMode = when {
        rawSavedHomeLayoutModeId != null -> HomeLayoutMode.fromId(rawSavedHomeLayoutModeId)
        rawSavedVisualThemeId == "soda_minimal" -> HomeLayoutMode.SODA_IMMERSIVE
        else -> HomeLayoutMode.CLASSIC_HOME
    }
    private val initialNowPlayingTheme = if (initialHomeLayoutMode == HomeLayoutMode.SODA_IMMERSIVE) {
        initialSodaNowPlayingTheme
    } else {
        initialClassicNowPlayingTheme
    }
    private val initialAppVisualTheme = if (rawSavedVisualThemeId == "soda_minimal") {
        AppVisualTheme.SILKY_FROSTED_DARK
    } else {
        AppVisualTheme.fromId(rawSavedVisualThemeId)
    }
    // 兼容旧版将亮色存于 app_visual_theme="ceramic_light" 的偏好，自动迁移至独立 app_color_mode="light"；默认跟随系统
    private val initialAppColorMode = when {
        rawSavedColorModeId != null -> AppColorMode.fromId(rawSavedColorModeId)
        rawSavedVisualThemeId == "ceramic_light" -> AppColorMode.LIGHT
        else -> AppColorMode.FOLLOW_SYSTEM
    }
    private val initialAutoPlayOnLaunch = uiPrefs.getBoolean("auto_play_on_launch", true)
    private val initialVerticalSwipeTrackEnabled = uiPrefs.getBoolean("player_home_vertical_swipe_track", true)
    private val initialNowPlayingDisplayMode = NowPlayingDisplayMode.fromId(uiPrefs.getString("now_playing_display_mode", null))
    private val initialNowPlayingLyricBlur = uiPrefs.getBoolean("now_playing_lyric_blur", false)
    private val initialSheetDismissThresholdPct = SheetPullDismissConfig.clampPct(
        uiPrefs.getInt(SheetPullDismissConfig.PREF_KEY, SheetPullDismissConfig.DEFAULT_PCT)
    )

    private val _uiState = MutableStateFlow(
        CarUiState(
            charts = repository.defaultCharts,
            playlistCategories = repository.defaultPlaylistCategories,
            albumAreas = repository.defaultAlbumAreas,
            selectedSpeakerTestLayout = playbackEngine.spatialCapability.value.maxDiscreteLayout,
            currentVersionName = BuildConfig.VERSION_NAME,
            currentVersionCode = BuildConfig.VERSION_CODE,
            showPerfOverlay = initialPerfOverlay,
            perfOverlayMini = initialPerfMini,
            nowPlayingTheme = initialNowPlayingTheme,
            appVisualTheme = initialAppVisualTheme,
            appColorMode = initialAppColorMode,
            homeLayoutMode = initialHomeLayoutMode,
            autoPlayOnLaunch = initialAutoPlayOnLaunch,
            verticalSwipeTrackEnabled = initialVerticalSwipeTrackEnabled,
            nowPlayingDisplayMode = initialNowPlayingDisplayMode,
            nowPlayingLyricBlur = initialNowPlayingLyricBlur,
            sheetDismissThresholdPct = initialSheetDismissThresholdPct,
        )
    )
    val uiState: StateFlow<CarUiState> = _uiState.asStateFlow()

    /** 跨 Activity（MainActivity ↔ CarLauncherActivity）实时同步外观、材质、皮肤与性能浮窗偏好。 */
    private val uiPrefsListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        when (key) {
            "app_color_mode" -> {
                val next = AppColorMode.fromId(prefs.getString("app_color_mode", null))
                if (_uiState.value.appColorMode != next) {
                    _uiState.update { it.copy(appColorMode = next) }
                }
            }
            "app_visual_theme" -> {
                val next = AppVisualTheme.fromId(prefs.getString("app_visual_theme", null))
                if (_uiState.value.appVisualTheme != next) {
                    _uiState.update { it.copy(appVisualTheme = next) }
                }
            }
            "home_layout_mode" -> {
                val nextMode = HomeLayoutMode.fromId(prefs.getString("home_layout_mode", null))
                val nextSkin = if (nextMode == HomeLayoutMode.SODA_IMMERSIVE) {
                    prefs.getString("soda_now_playing_theme", null)
                        ?.let(NowPlayingTheme::fromId)
                        ?: NowPlayingTheme.SODA_CLEAN
                } else {
                    NowPlayingTheme.fromId(prefs.getString("now_playing_theme", null))
                }
                val cur = _uiState.value
                if (cur.homeLayoutMode != nextMode || cur.nowPlayingTheme != nextSkin) {
                    _uiState.update {
                        it.copy(
                            homeLayoutMode = nextMode,
                            nowPlayingTheme = nextSkin,
                            fullScreenLyricMode = if (nextMode == HomeLayoutMode.SODA_IMMERSIVE) false else it.fullScreenLyricMode,
                        )
                    }
                }
            }
            "now_playing_theme" -> {
                if (_uiState.value.homeLayoutMode != HomeLayoutMode.SODA_IMMERSIVE) {
                    val next = NowPlayingTheme.fromId(prefs.getString("now_playing_theme", null))
                    if (_uiState.value.nowPlayingTheme != next) {
                        _uiState.update { it.copy(nowPlayingTheme = next) }
                    }
                }
            }
            "soda_now_playing_theme" -> {
                if (_uiState.value.homeLayoutMode == HomeLayoutMode.SODA_IMMERSIVE) {
                    val next = prefs.getString("soda_now_playing_theme", null)
                        ?.let(NowPlayingTheme::fromId)
                        ?: NowPlayingTheme.SODA_CLEAN
                    if (_uiState.value.nowPlayingTheme != next) {
                        _uiState.update { it.copy(nowPlayingTheme = next) }
                    }
                }
            }
            "now_playing_display_mode" -> {
                val next = NowPlayingDisplayMode.fromId(prefs.getString("now_playing_display_mode", null))
                if (_uiState.value.nowPlayingDisplayMode != next) {
                    _uiState.update { it.copy(nowPlayingDisplayMode = next) }
                }
            }
            "now_playing_lyric_blur" -> {
                val next = prefs.getBoolean("now_playing_lyric_blur", false)
                if (_uiState.value.nowPlayingLyricBlur != next) {
                    _uiState.update { it.copy(nowPlayingLyricBlur = next) }
                }
            }
            SheetPullDismissConfig.PREF_KEY -> {
                val next = SheetPullDismissConfig.clampPct(
                    prefs.getInt(SheetPullDismissConfig.PREF_KEY, SheetPullDismissConfig.DEFAULT_PCT)
                )
                if (_uiState.value.sheetDismissThresholdPct != next) {
                    _uiState.update { it.copy(sheetDismissThresholdPct = next) }
                }
            }
            "player_home_vertical_swipe_track" -> {
                val next = prefs.getBoolean("player_home_vertical_swipe_track", true)
                if (_uiState.value.verticalSwipeTrackEnabled != next) {
                    _uiState.update { it.copy(verticalSwipeTrackEnabled = next) }
                }
            }
            "auto_play_on_launch" -> {
                val next = prefs.getBoolean("auto_play_on_launch", true)
                if (_uiState.value.autoPlayOnLaunch != next) {
                    _uiState.update { it.copy(autoPlayOnLaunch = next) }
                }
            }
            "perf_overlay_enabled" -> {
                val next = prefs.getBoolean("perf_overlay_enabled", false)
                if (_uiState.value.showPerfOverlay != next) {
                    perfMonitor.setOverlayVisible(next)
                    _uiState.update { it.copy(showPerfOverlay = next) }
                }
            }
            "perf_overlay_mini" -> {
                val next = prefs.getBoolean("perf_overlay_mini", false)
                if (_uiState.value.perfOverlayMini != next) {
                    perfMonitor.setOverlayMini(next)
                    _uiState.update { it.copy(perfOverlayMini = next) }
                }
            }
        }
    }

    init {
        uiPrefs.registerOnSharedPreferenceChangeListener(uiPrefsListener)
        if (rawSavedVisualThemeId == "soda_minimal" && rawSavedHomeLayoutModeId == null) {
            uiPrefs.edit()
                .putString("app_visual_theme", initialAppVisualTheme.id)
                .putString("home_layout_mode", initialHomeLayoutMode.id)
                .apply()
        } else if (rawSavedVisualThemeId == "ceramic_light" && rawSavedColorModeId == null) {
            uiPrefs.edit()
                .putString("app_visual_theme", initialAppVisualTheme.id)
                .putString("app_color_mode", initialAppColorMode.id)
                .apply()
        }
        perfMonitor.setOverlayMini(initialPerfMini)
        if (initialPerfOverlay) {
            perfMonitor.setOverlayVisible(true)
        }
        // 统一进度流协调：非 CarPlay 活跃时零损耗透传 QQ 音乐进度；CarPlay 播放中每 250ms 校准推进、暂停态 0Hz 零唤醒
        viewModelScope.launch {
            playbackEngine.progressState.collect { qqProg ->
                if (!EmbeddedCarPlayManager.nowPlaying.value.activeAsMusicSource) {
                    _unifiedPlaybackProgress.value = qqProg
                }
            }
        }
        viewModelScope.launch {
            EmbeddedCarPlayManager.nowPlaying.collectLatest { cp ->
                if (!cp.activeAsMusicSource) {
                    _unifiedPlaybackProgress.value = playbackEngine.progressState.value
                    return@collectLatest
                }
                val lyricIdx = if (cp.liveLyricLine.isNotBlank()) 0 else -1
                _unifiedPlaybackProgress.value = PlaybackProgressState(
                    positionMs = cp.currentPositionMs(SystemClock.elapsedRealtime()),
                    durationMs = cp.effectiveDurationMs,
                    currentLyricIndex = lyricIdx,
                )
                if (!cp.isPlaying || !cp.hasReliableProgress) return@collectLatest
                while (isActive) {
                    delay(250L)
                    _unifiedPlaybackProgress.value = PlaybackProgressState(
                        positionMs = cp.currentPositionMs(SystemClock.elapsedRealtime()),
                        durationMs = cp.effectiveDurationMs,
                        currentLyricIndex = lyricIdx,
                    )
                }
            }
        }
    }

    private var qrJob: Job? = null
    private var refreshSessionJob: Job? = null
    private var smartboxJob: Job? = null
    private var searchJob: Job? = null
    private var recommendJob: Job? = null
    private var guessJob: Job? = null
    private var forYouJob: Job? = null
    private var entryCardJob: Job? = null
    private var chartJob: Job? = null
    private var myPlaylistsJob: Job? = null
    private var collectedAlbumsJob: Job? = null
    private var syncFavoritesJob: Job? = null
    private var speakerTestJob: Job? = null
    private var favoriteToastJob: Job? = null
    private var librarySongsJob: Job? = null
    private var publicPlaylistJob: Job? = null
    private var squareJob: Job? = null
    private var newAlbumsJob: Job? = null
    private var similarSongsJob: Job? = null
    private var commentsJob: Job? = null
    private var artistDialogJob: Job? = null
    private var albumDialogJob: Job? = null
    private var artistLoadedSongsFor: String = ""
    private var artistLoadedAlbumsFor: String = ""
    private var artistLoadedPlaylistsFor: String = ""
    private var updateCheckJob: Job? = null
    private var updateDownloadJob: Job? = null
    private var updateInstallJob: Job? = null
    private var updateSaveDownloadJob: Job? = null
    private var handledLaunchAutoPlay = false
    private var pendingVehicleProbeId: String? = null
    private var homeCachePersistJob: Job? = null

    init {
        // 订阅 Application 级无泄漏电台协调器的新批次输出，同步更新猜你喜欢货架（零强引用泄漏）
        viewModelScope.launch {
            radioCoordinator.latestRadioBatch.collect { batch ->
                if (batch.isNotEmpty()) {
                    _uiState.update { cur ->
                        val exist = cur.guessSongs.mapTo(HashSet(cur.guessSongs.size * 2)) { it.mid }
                        val merged = (cur.guessSongs + batch.filter { it.mid !in exist }).takeLast(60)
                        cur.copy(guessSongs = merged)
                    }
                }
            }
        }

        // 1. SWR 首页本地秒开（<3ms 零前置 IPC 直读独立 JSON，冷启首帧光速出内容）
        viewModelScope.launch {
            val cached = withContext(Dispatchers.IO) {
                homeFeedCache.load()
            }
            if (cached != null) {
                _uiState.update { cur ->
                    cur.copy(
                        daily30Title = cur.daily30Title.ifBlank { cached.daily30Title }.let {
                            if (cur.daily30Songs.isEmpty()) cached.daily30Title else it
                        },
                        daily30CoverUrl = cur.daily30CoverUrl.ifBlank { cached.daily30CoverUrl },
                        daily30PlaylistId = cur.daily30PlaylistId.ifBlank { cached.daily30PlaylistId },
                        daily30Songs = cur.daily30Songs.ifEmpty { cached.daily30Songs },
                        guessSongs = cur.guessSongs.ifEmpty { cached.guessSongs },
                        forYouTitle = if (cur.forYouSongs.isEmpty()) cached.forYouTitle else cur.forYouTitle,
                        forYouSongs = cur.forYouSongs.ifEmpty { cached.forYouSongs },
                        entryCards = cur.entryCards.ifEmpty { cached.entryCards },
                        homeFeaturedPlaylists = cur.homeFeaturedPlaylists.ifEmpty { cached.featuredPlaylists },
                    )
                }
                radioCoordinator.updateFallbackPools(
                    forYou = cached.forYouSongs,
                    daily30 = cached.daily30Songs,
                )
            }

            // 2. 等待加密凭据库后台预热完成后，先避让冷启首帧绘制黄金窗口再错峰刷新，零主线程与网络争抢
            sessionStore.awaitEncryptedReady()
            val isPlayerHome = _uiState.value.homeLayoutMode == HomeLayoutMode.SODA_IMMERSIVE
            delay(if (isPlayerHome) 1_800L else 220L)
            loadRecommendations()
            loadPlaylistSquare(0)
            delay(if (isPlayerHome) 1_200L else 700L)
            loadNewAlbums(1)
            loadChart(26)
            if (sessionStore.current.isLoggedIn) {
                loadMyPlaylists()
                loadCollectedAlbums()
            }
            // 低优先级后台预热杜比解码器探测（MediaCodecList IPC 延后至冷启完全稳定后执行）
            delay(500L)
            withContext(Dispatchers.Default) {
                com.qqmusic.car.data.QqMusicRepository.deviceSupportsDolbyEac3()
            }
        }

        // 启动自动播放（默认开启）：有断点直接从上次记住的精准秒数续播；全新无队列则拉取到首批曲目后自动开播
        if (initialAutoPlayOnLaunch) {
            scheduleLaunchAutoPlay()
        }
        // 启动后礼貌延迟 4.5 秒静默检查在线更新（直接使用 BuildConfig，0 PackageManager IPC）
        viewModelScope.launch {
            delay(4_500L)
            checkForUpdate(silent = true)
        }
        // 监听播放引擎的轻提示事件（例如「已帮你替换同版本音频」），通过悬浮胶囊轻提示展示
        viewModelScope.launch {
            playbackEngine.state
                .map { it.playbackNoticeNonce to it.playbackNotice }
                .distinctUntilChanged()
                .collect { (nonce, notice) ->
                    if (nonce > 0L && notice.isNotBlank()) {
                        showFavoriteToast(notice, durationMs = 3400L)
                    }
                }
        }
        // 后台硬件能力探测完成后同步更新声道点测默认布局与切换车型后的真实探测状态
        viewModelScope.launch {
            playbackEngine.spatialCapability.collect { cap ->
                if (!cap.isProbeCompleted) return@collect
                val pendingId = pendingVehicleProbeId
                if (pendingId != null && (cap.effectiveVehicle.id == pendingId || pendingId.isBlank())) {
                    pendingVehicleProbeId = null
                    val selectedId = sessionStore.current.spatialConfig.selectedVehicleId
                    val isLynkTarget = SpatialConfig.isLynkDevice(selectedVehicleId = selectedId)
                    val suffix = if (isLynkTarget) " · 已套用 SAF 7.1.2 原声还原" else ""
                    _uiState.update { cur ->
                        cur.copy(
                            selectedSpeakerTestLayout = cap.maxDiscreteLayout,
                            speakerTestStatus = "已切换车型：${cap.effectiveVehicle.title} · 最高 ${cap.maxDiscreteLayout.shortLabel}$suffix",
                        )
                    }
                } else if (cap.maxDiscreteLayout.isDiscreteMultichannel) {
                    _uiState.update { cur ->
                        if (cur.selectedSpeakerTestLayout == SpatialLayout.STEREO_SPATIAL) {
                            cur.copy(selectedSpeakerTestLayout = cap.maxDiscreteLayout)
                        } else {
                            cur
                        }
                    }
                }
            }
        }
    }

    private fun schedulePersistHomeFeedCache() {
        homeCachePersistJob?.cancel()
        homeCachePersistJob = viewModelScope.launch(Dispatchers.IO) {
            delay(800L)
            val s = _uiState.value
            homeFeedCache.save(
                CachedHomeFeed(
                    daily30Title = s.daily30Title,
                    daily30CoverUrl = s.daily30CoverUrl,
                    daily30PlaylistId = s.daily30PlaylistId,
                    daily30Songs = s.daily30Songs,
                    guessSongs = s.guessSongs,
                    forYouTitle = s.forYouTitle,
                    forYouSongs = s.forYouSongs,
                    entryCards = s.entryCards,
                    featuredPlaylists = s.homeFeaturedPlaylists,
                )
            )
        }
    }

    fun selectTab(tab: CarTab) {
        publicPlaylistJob?.cancel()
        albumDialogJob?.cancel()
        entryCardJob?.cancel()
        _uiState.update { cur ->
            val nextOrder = cur.bottomSheetOrder.filterNot {
                it == BottomSheetKind.PLAYLIST ||
                    it == BottomSheetKind.DISCOVER_DETAIL ||
                    it == BottomSheetKind.ALBUM
            }
            cur.copy(
                activeTab = tab,
                fullScreenLyricMode = false,
                showQueuePanel = false,
                sodaDrawerExpanded = if (cur.homeLayoutMode == HomeLayoutMode.SODA_IMMERSIVE) true else cur.sodaDrawerExpanded,
                browsingPlaylist = null,
                showAlbumDialog = false,
                isLoadingAlbumDialog = false,
                discoverSection = DiscoverSection.HOME,
                bottomSheetOrder = nextOrder,
            )
        }
        when (tab) {
            CarTab.DISCOVER -> {
                if (_uiState.value.homeFeaturedPlaylists.isEmpty() && !_uiState.value.isLoadingSquare) {
                    loadPlaylistSquare(0)
                }
                if (_uiState.value.homeNewAlbums.isEmpty() && !_uiState.value.isLoadingSquareAlbums) {
                    loadNewAlbums(1)
                }
                if (_uiState.value.chartSongs.isEmpty() && !_uiState.value.isLoadingChart) {
                    loadChart(_uiState.value.selectedChartId)
                }
            }
            CarTab.SQUARE -> {
                if (_uiState.value.squareSubMode == SquareSubMode.ALBUMS) {
                    if (_uiState.value.squareAlbums.isEmpty() && !_uiState.value.isLoadingSquareAlbums) {
                        loadNewAlbums(_uiState.value.selectedAlbumAreaId)
                    }
                } else {
                    if (_uiState.value.squarePlaylists.isEmpty() && !_uiState.value.isLoadingSquare) {
                        loadPlaylistSquare(_uiState.value.selectedPlaylistCategoryId)
                    }
                }
            }
            CarTab.SEARCH, CarTab.SPATIAL, CarTab.SETTINGS -> Unit
        }
    }

    fun selectSquareSubMode(mode: SquareSubMode) {
        _uiState.update { it.copy(squareSubMode = mode, browsingPlaylist = null) }
        if (mode == SquareSubMode.ALBUMS) {
            if (_uiState.value.squareAlbums.isEmpty() && !_uiState.value.isLoadingSquareAlbums) {
                loadNewAlbums(_uiState.value.selectedAlbumAreaId)
            }
        } else {
            if (_uiState.value.squarePlaylists.isEmpty() && !_uiState.value.isLoadingSquare) {
                loadPlaylistSquare(_uiState.value.selectedPlaylistCategoryId)
            }
        }
    }

    fun openNewAlbumSquare() {
        publicPlaylistJob?.cancel()
        albumDialogJob?.cancel()
        entryCardJob?.cancel()
        _uiState.update { cur ->
            cur.copy(
                activeTab = CarTab.SQUARE,
                squareSubMode = SquareSubMode.ALBUMS,
                fullScreenLyricMode = false,
                showQueuePanel = false,
                browsingPlaylist = null,
                showAlbumDialog = false,
                discoverSection = DiscoverSection.HOME,
                bottomSheetOrder = cur.bottomSheetOrder.filterNot {
                    it == BottomSheetKind.PLAYLIST ||
                        it == BottomSheetKind.DISCOVER_DETAIL ||
                        it == BottomSheetKind.ALBUM
                },
            )
        }
        if (_uiState.value.squareAlbums.isEmpty() && !_uiState.value.isLoadingSquareAlbums) {
            loadNewAlbums(_uiState.value.selectedAlbumAreaId)
        }
    }

    fun openMyCollectedAlbumsLibrary() {
        _uiState.update { cur ->
            val nextOrder = pushBottomSheetOrder(cur.bottomSheetOrder, BottomSheetKind.DISCOVER_DETAIL, stackOnCurrent = false)
            syncBottomSheetFlags(cur, nextOrder).copy(
                discoverSection = DiscoverSection.MY_LIBRARY,
                libraryFilter = LibraryFilter.ALBUMS,
            )
        }
        if (sessionStore.current.isLoggedIn && _uiState.value.collectedAlbums.isEmpty() && !_uiState.value.isLoadingCollectedAlbums) {
            loadCollectedAlbums()
        }
    }

    fun openLoginDialog() {
        _uiState.update { it.copy(showLoginDialog = true) }
        val cur = _uiState.value
        if (cur.qrPngData == null || (!cur.isQrPolling && !cur.isQrLoading)) {
            startQrLogin()
        }
    }

    fun dismissLoginDialog() {
        stopQrPolling()
        _uiState.update {
            it.copy(
                showLoginDialog = false,
                qrPngData = null,
                isQrLoading = false,
                isQrPolling = false,
            )
        }
    }

    fun showToast(message: String, durationMs: Long = 2400L) {
        showFavoriteToast(message, durationMs)
    }

    fun openMyPlaylistDetail(disstid: String) {
        _uiState.update { cur ->
            val nextOrder = pushBottomSheetOrder(cur.bottomSheetOrder, BottomSheetKind.DISCOVER_DETAIL, stackOnCurrent = false)
            syncBottomSheetFlags(cur, nextOrder).copy(
                discoverSection = DiscoverSection.MY_PLAYLIST_DETAIL,
            )
        }
        loadPlaylistSongs(disstid)
    }

    fun dismissDiscoverDetailSheet() {
        entryCardJob?.cancel()
        _uiState.update { cur ->
            cur.copy(
                discoverSection = DiscoverSection.HOME,
                isLoadingEntryCard = false,
                bottomSheetOrder = cur.bottomSheetOrder.filterNot { it == BottomSheetKind.DISCOVER_DETAIL },
            )
        }
    }

    // ---- Personalized Recommendations: 每日30首 / 猜你喜欢 / 为你推荐 -----------

    fun selectDiscoverSection(section: DiscoverSection) {
        if (section == DiscoverSection.HOME) {
            dismissDiscoverDetailSheet()
            if (_uiState.value.homeFeaturedPlaylists.isEmpty() && !_uiState.value.isLoadingSquare) {
                loadPlaylistSquare(0)
            }
            if (_uiState.value.homeNewAlbums.isEmpty() && !_uiState.value.isLoadingSquareAlbums) {
                loadNewAlbums(1)
            }
            return
        }
        _uiState.update { cur ->
            val nextOrder = pushBottomSheetOrder(cur.bottomSheetOrder, BottomSheetKind.DISCOVER_DETAIL, stackOnCurrent = false)
            syncBottomSheetFlags(cur, nextOrder).copy(
                discoverSection = section,
            )
        }
        when (section) {
            DiscoverSection.HOME -> Unit
            DiscoverSection.DAILY_30 -> {
                if (_uiState.value.daily30Songs.isEmpty() && !_uiState.value.isLoadingDaily30) {
                    loadRecommendations()
                }
            }
            DiscoverSection.GUESS_RADIO -> {
                if (_uiState.value.guessSongs.isEmpty() && !_uiState.value.isLoadingGuess) {
                    loadGuessYouLike(reset = false)
                }
            }
            DiscoverSection.FOR_YOU -> {
                if (_uiState.value.forYouSongs.isEmpty() && !_uiState.value.isLoadingForYou) {
                    loadRecommendations()
                }
            }
            DiscoverSection.CHARTS -> {
                if (_uiState.value.chartSongs.isEmpty() && !_uiState.value.isLoadingChart) {
                    loadChart(_uiState.value.selectedChartId)
                }
            }
            DiscoverSection.MY_LIBRARY -> {
                if (sessionStore.current.isLoggedIn) {
                    if (_uiState.value.playlists.isEmpty() && !_uiState.value.isLoadingPlaylists) {
                        loadMyPlaylists()
                    }
                    if (_uiState.value.collectedAlbums.isEmpty() && !_uiState.value.isLoadingCollectedAlbums) {
                        loadCollectedAlbums()
                    }
                }
            }
            DiscoverSection.ENTRY_CARD, DiscoverSection.MY_PLAYLIST_DETAIL -> Unit
        }
    }

    fun loadRecommendations() {
        recommendJob?.cancel()
        val loggedIn = sessionStore.current.isLoggedIn
        val reqSessionVer = sessionStore.currentSessionMutationVersion
        _uiState.update {
            it.copy(
                isLoadingDaily30 = loggedIn,
                isLoadingForYou = true,
                daily30Error = "",
                forYouError = "",
            )
        }

        // 1. 拉取首页 Feed（拿每日30首入口 ID + 快捷专题卡 + 为你推荐 36 首）
        recommendJob = viewModelScope.launch {
            val bundleRes = withContext(Dispatchers.IO) {
                runCatching { repository.getHomeRecommendBundle() }
            }
            if (!isActive) return@launch
            bundleRes.onSuccess { bundle ->
                val sameSession = sessionStore.currentSessionMutationVersion == reqSessionVer
                radioCoordinator.recordForYouSongs(bundle.forYouSongs)
                radioCoordinator.updateFallbackPools(
                    forYou = bundle.forYouSongs,
                    moduleId = bundle.forYouModuleId,
                    shelfId = bundle.forYouShelfId,
                )
                _uiState.update {
                    it.copy(
                        daily30Title = if (sameSession) bundle.daily30Title else it.daily30Title,
                        daily30CoverUrl = if (sameSession) bundle.daily30CoverUrl else it.daily30CoverUrl,
                        daily30PlaylistId = if (sameSession) bundle.daily30PlaylistId else "",
                        entryCards = bundle.entryCards,
                        forYouTitle = bundle.forYouTitle,
                        forYouModuleId = bundle.forYouModuleId,
                        forYouShelfId = bundle.forYouShelfId,
                        forYouSongs = bundle.forYouSongs,
                        isLoadingForYou = false,
                        forYouError = if (bundle.forYouSongs.isEmpty()) "暂未获取到推荐曲目" else "",
                    )
                }
                if (sameSession) schedulePersistHomeFeedCache()

                if (loggedIn && sameSession && sessionStore.current.isLoggedIn) {
                    val dailyRes = withContext(Dispatchers.IO) {
                        runCatching { repository.getDaily30Songs(bundle.daily30PlaylistId) }
                    }
                    if (!isActive || sessionStore.currentSessionMutationVersion != reqSessionVer || !sessionStore.current.isLoggedIn) {
                        return@launch
                    }
                    dailyRes.onSuccess { songs ->
                        radioCoordinator.updateFallbackPools(daily30 = songs)
                        _uiState.update {
                            it.copy(
                                daily30Songs = songs,
                                isLoadingDaily30 = false,
                                daily30Error = if (songs.isEmpty()) "暂未获取到今日每日30首，可点击刷新重试" else "",
                            )
                        }
                        if (songs.isNotEmpty()) schedulePersistHomeFeedCache()
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(
                                isLoadingDaily30 = false,
                                daily30Error = "加载每日30首失败：${err.message}",
                            )
                        }
                    }
                } else {
                    _uiState.update { it.copy(isLoadingDaily30 = false) }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingDaily30 = false,
                        isLoadingForYou = false,
                        daily30Error = if (loggedIn && sessionStore.current.isLoggedIn) "拉取推荐首页失败：${err.message}" else "",
                        forYouError = "加载为你推荐失败：${err.message}",
                    )
                }
            }
        }

        // 2. 登录后并行拉取「猜你喜欢」电台首批歌曲
        if (loggedIn) {
            loadGuessYouLike(reset = true)
        }
    }

    fun loadGuessYouLike(reset: Boolean = false) {
        guessJob?.cancel()
        if (!sessionStore.current.isLoggedIn) {
            _uiState.update {
                it.copy(
                    guessSongs = emptyList(),
                    isLoadingGuess = false,
                    guessError = "",
                )
            }
            return
        }
        val reqSessionVer = sessionStore.currentSessionMutationVersion
        if (reset) {
            radioCoordinator.recordGuessSongs(emptyList(), resetOffset = true)
        }
        _uiState.update { it.copy(isLoadingGuess = true, guessError = "") }
        guessJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val baseSeeds = _uiState.value.guessSongs.ifEmpty { _uiState.value.forYouSongs }
                    val existing = if (reset) emptySet() else _uiState.value.guessSongs.mapTo(HashSet()) { it.mid }
                    radioCoordinator.fetchFreshRadioBatch(
                        seedSongs = baseSeeds,
                        excludeMids = existing,
                        minDesired = 12,
                    )
                }
            }
            if (!isActive || sessionStore.currentSessionMutationVersion != reqSessionVer || !sessionStore.current.isLoggedIn) {
                return@launch
            }
            res.onSuccess { list ->
                _uiState.update {
                    it.copy(
                        guessSongs = list,
                        isLoadingGuess = false,
                        guessError = if (list.isEmpty()) "猜你喜欢暂未返回曲目，可点换一批重试" else "",
                    )
                }
                if (list.isNotEmpty()) schedulePersistHomeFeedCache()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoadingGuess = false, guessError = "加载猜你喜欢失败：${err.message}")
                }
            }
        }
    }

    fun refreshForYou() {
        forYouJob?.cancel()
        _uiState.update { it.copy(isLoadingForYou = true, forYouError = "") }
        forYouJob = viewModelScope.launch {
            val cur = _uiState.value
            val seenSnap = radioCoordinator.snapshotSeenForYouIds()
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    repository.refreshForYouSongs(
                        moduleId = cur.forYouModuleId,
                        shelfId = cur.forYouShelfId,
                        seenSongIds = seenSnap,
                    )
                }
            }
            if (!isActive) return@launch
            res.onSuccess { list ->
                radioCoordinator.recordForYouSongs(list)
                radioCoordinator.updateFallbackPools(forYou = list)
                _uiState.update {
                    it.copy(
                        forYouSongs = list,
                        isLoadingForYou = false,
                        forYouError = if (list.isEmpty()) "换一批暂未返回新曲目" else "",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoadingForYou = false, forYouError = "刷新为你推荐失败：${err.message}")
                }
            }
        }
    }

    fun openRecommendEntryCard(card: RecommendEntryCard) {
        entryCardJob?.cancel()
        _uiState.update { cur ->
            val switching = cur.selectedEntryCard?.id != card.id
            val nextOrder = pushBottomSheetOrder(cur.bottomSheetOrder, BottomSheetKind.DISCOVER_DETAIL, stackOnCurrent = false)
            syncBottomSheetFlags(cur, nextOrder).copy(
                discoverSection = DiscoverSection.ENTRY_CARD,
                selectedEntryCard = card,
                entryCardSongs = if (switching) emptyList() else cur.entryCardSongs,
                isLoadingEntryCard = true,
                entryCardError = "",
            )
        }
        entryCardJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { repository.getPlaylistSongs(card.id) }
            }
            if (!isActive || _uiState.value.selectedEntryCard?.id != card.id) return@launch
            res.onSuccess { songs ->
                _uiState.update {
                    it.copy(
                        entryCardSongs = songs,
                        isLoadingEntryCard = false,
                        entryCardError = if (songs.isEmpty()) "该推荐专题暂无曲目" else "",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoadingEntryCard = false, entryCardError = "加载专题失败：${err.message}")
                }
            }
        }
    }

    /**
     * 启动或控制「私人漫游 / 猜你喜欢」无限电台播放：
     * - `startIndex == -1`：主页主按钮点击，若已在漫游中则切换播放/暂停，否则从第 0 首开启无限漫游；
     * - `startIndex == -2`：主页快进按钮点击，若已在漫游中则无缝切下一首，否则直接开启漫游；
     * - `startIndex >= 0`：从指定下标开启无限漫游。
     */
    fun playGuessRadio(startIndex: Int = 0) {
        val pb = playbackEngine.state.value
        val wasCarPlay = EmbeddedCarPlayManager.nowPlaying.value.activeAsMusicSource
        if (startIndex == -1 && pb.isRadioMode && pb.queue.isNotEmpty()) {
            if (wasCarPlay) {
                playbackEngine.play()
            } else {
                playbackEngine.togglePlayPause()
            }
            return
        }
        if (startIndex == -2 && pb.isRadioMode && pb.queue.isNotEmpty()) {
            playbackEngine.skipNext()
            return
        }

        val songs = _uiState.value.guessSongs.ifEmpty { _uiState.value.forYouSongs }
        if (songs.isEmpty()) {
            loadGuessYouLike(reset = false)
            return
        }
        val targetIdx = when (startIndex) {
            -1 -> 0
            -2 -> if (songs.size > 1) 1 else 0
            else -> startIndex.coerceIn(0, songs.lastIndex)
        }
        radioCoordinator.recordGuessSongs(songs)
        // onFetchMore 留空自动委托给 Application 级 radioCoordinator，零 ViewModel 强引用泄漏
        playbackEngine.playRadioQueue(songs, targetIdx, onFetchMore = null)
    }

    // ---- Playlist Square & Public Playlist Detail ------------------------------

    fun loadPlaylistSquare(
        categoryId: Int = _uiState.value.selectedPlaylistCategoryId,
        forceRefresh: Boolean = false,
    ) {
        squareJob?.cancel()
        _uiState.update {
            it.copy(
                selectedPlaylistCategoryId = categoryId,
                isLoadingSquare = true,
                squareError = "",
            )
        }
        squareJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    repository.getRecommendedPlaylists(
                        categoryId = categoryId,
                        page = 1,
                        size = 24,
                        forceRefresh = forceRefresh,
                    )
                }
            }
            if (!isActive) return@launch
            res.onSuccess { list ->
                _uiState.update { cur ->
                    val nextFeatured = if ((categoryId == 0 || cur.homeFeaturedPlaylists.isEmpty()) && list.isNotEmpty()) {
                        list
                    } else {
                        cur.homeFeaturedPlaylists
                    }
                    cur.copy(
                        homeFeaturedPlaylists = nextFeatured,
                        squarePlaylists = list,
                        isLoadingSquare = false,
                        squareError = if (list.isEmpty()) "该分类暂无推荐歌单，可换个分类重试" else "",
                    )
                }
                if (categoryId == 0 && list.isNotEmpty()) schedulePersistHomeFeedCache()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingSquare = false,
                        squareError = "加载歌单广场失败：${err.message}",
                    )
                }
            }
        }
    }

    fun openPublicPlaylist(
        playlist: PlaylistSummary,
        stackOnCurrent: Boolean = false,
    ) {
        publicPlaylistJob?.cancel()
        _uiState.update { cur ->
            val shouldStack = stackOnCurrent && cur.bottomSheetOrder.isNotEmpty()
            val nextOrder = pushBottomSheetOrder(cur.bottomSheetOrder, BottomSheetKind.PLAYLIST, shouldStack)
            syncBottomSheetFlags(cur, nextOrder).copy(
                browsingPlaylist = playlist,
                browsingPlaylistSongs = emptyList(),
                isLoadingBrowsingPlaylist = true,
                browsingPlaylistError = "",
            )
        }
        publicPlaylistJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    repository.getPlaylistSongs(
                        disstid = playlist.id,
                        onProgress = { partial ->
                            _uiState.update { cur ->
                                if (cur.browsingPlaylist?.id == playlist.id) {
                                    cur.copy(
                                        browsingPlaylistSongs = partial,
                                        isLoadingBrowsingPlaylist = false,
                                        browsingPlaylistError = "",
                                    )
                                } else cur
                            }
                        },
                        isCancelled = { !isActive },
                    )
                }
            }
            if (!isActive) return@launch
            res.onSuccess { songs ->
                _uiState.update { cur ->
                    if (cur.browsingPlaylist?.id != playlist.id) return@update cur
                    cur.copy(
                        browsingPlaylistSongs = songs,
                        isLoadingBrowsingPlaylist = false,
                        browsingPlaylistError = if (songs.isEmpty()) "该歌单暂无可播放曲目" else "",
                    )
                }
            }.onFailure { err ->
                _uiState.update { cur ->
                    if (cur.browsingPlaylist?.id != playlist.id) return@update cur
                    cur.copy(
                        isLoadingBrowsingPlaylist = false,
                        browsingPlaylistError = "加载歌单详情失败：${err.message}",
                    )
                }
            }
        }
    }

    fun closeBrowsingPlaylist() {
        publicPlaylistJob?.cancel()
        _uiState.update { cur ->
            cur.copy(
                browsingPlaylist = null,
                isLoadingBrowsingPlaylist = false,
                bottomSheetOrder = cur.bottomSheetOrder.filterNot { it == BottomSheetKind.PLAYLIST },
            )
        }
    }

    // ---- Albums: 新碟首发 / 专辑详情 / 我的收藏专辑 -----------------------------

    fun loadNewAlbums(
        areaId: Int = _uiState.value.selectedAlbumAreaId,
        forceRefresh: Boolean = false,
    ) {
        newAlbumsJob?.cancel()
        _uiState.update {
            it.copy(
                selectedAlbumAreaId = areaId,
                isLoadingSquareAlbums = true,
                squareAlbumsError = "",
            )
        }
        newAlbumsJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    repository.getNewAlbums(
                        areaId = areaId,
                        page = 1,
                        pageSize = 24,
                        forceRefresh = forceRefresh,
                    )
                }
            }
            if (!isActive) return@launch
            res.onSuccess { list ->
                _uiState.update { cur ->
                    cur.copy(
                        squareAlbums = list,
                        homeNewAlbums = if (areaId == 1 && list.isNotEmpty()) list else cur.homeNewAlbums.ifEmpty { list },
                        isLoadingSquareAlbums = false,
                        squareAlbumsError = if (list.isEmpty()) "该地区暂无新碟，可切换其他地区重试" else "",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingSquareAlbums = false,
                        squareAlbumsError = "加载新碟首发失败：${err.message}",
                    )
                }
            }
        }
    }

    fun loadCollectedAlbums() {
        collectedAlbumsJob?.cancel()
        if (!sessionStore.current.isLoggedIn) {
            _uiState.update { it.copy(collectedAlbums = emptyList(), isLoadingCollectedAlbums = false) }
            return
        }
        val reqSessionVer = sessionStore.currentSessionMutationVersion
        _uiState.update { it.copy(isLoadingCollectedAlbums = true) }
        collectedAlbumsJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { repository.getCollectedAlbums() } }
            if (!isActive || sessionStore.currentSessionMutationVersion != reqSessionVer || !sessionStore.current.isLoggedIn) {
                return@launch
            }
            res.onSuccess { list ->
                _uiState.update { it.copy(collectedAlbums = list, isLoadingCollectedAlbums = false) }
            }.onFailure {
                _uiState.update { it.copy(isLoadingCollectedAlbums = false) }
            }
        }
    }

    fun openAlbum(album: AlbumSummary) {
        // 全站专辑统一以 iOS 压屏窗展示（若当前已在「我的资料库 / 歌手」等压屏窗内，则自动原地叠起为 L2 压屏窗）
        val hasExistingSheet = _uiState.value.bottomSheetOrder.any { it != BottomSheetKind.ALBUM }
        openAlbumDialog(album, stackOnCurrent = hasExistingSheet)
    }

    private fun pushBottomSheetOrder(
        current: List<BottomSheetKind>,
        kind: BottomSheetKind,
        stackOnCurrent: Boolean,
    ): List<BottomSheetKind> {
        if (!stackOnCurrent) return listOf(kind)
        return (current.filterNot { it == kind } + kind).takeLast(2)
    }

    private fun syncBottomSheetFlags(
        state: CarUiState,
        nextOrder: List<BottomSheetKind>,
    ): CarUiState = state.copy(
        showArtistDialog = BottomSheetKind.ARTIST in nextOrder && state.showArtistDialog,
        showAlbumDialog = BottomSheetKind.ALBUM in nextOrder && state.showAlbumDialog,
        browsingPlaylist = if (BottomSheetKind.PLAYLIST in nextOrder) state.browsingPlaylist else null,
        isLoadingBrowsingPlaylist = BottomSheetKind.PLAYLIST in nextOrder && state.isLoadingBrowsingPlaylist,
        discoverSection = if (BottomSheetKind.DISCOVER_DETAIL in nextOrder) state.discoverSection else DiscoverSection.HOME,
        showSpatialQuickDialog = BottomSheetKind.SPATIAL in nextOrder && state.showSpatialQuickDialog,
        showCommentsSheet = BottomSheetKind.COMMENTS in nextOrder && state.showCommentsSheet,
        showSimilarSheet = BottomSheetKind.SIMILAR in nextOrder && state.showSimilarSheet,
        bottomSheetOrder = nextOrder,
    )

    private fun clearAllBottomSheets(state: CarUiState): CarUiState = state.copy(
        showQueuePanel = false,
        showArtistDialog = false,
        isLoadingArtistDialog = false,
        showAlbumDialog = false,
        isLoadingAlbumDialog = false,
        browsingPlaylist = null,
        isLoadingBrowsingPlaylist = false,
        discoverSection = DiscoverSection.HOME,
        showSpatialQuickDialog = false,
        showCommentsSheet = false,
        showSimilarSheet = false,
        bottomSheetOrder = emptyList(),
    )

    fun openAlbumDialog(
        album: AlbumSummary,
        forceReload: Boolean = false,
        stackOnCurrent: Boolean = false,
    ) {
        if (album.mid.isBlank()) {
            showFavoriteToast("该歌曲未关联有效专辑信息")
            return
        }
        val cur = _uiState.value
        val isCollected = cur.collectedAlbums.any { it.mid == album.mid } || album.isCollected
        val sameAlbumLoaded = !forceReload && cur.albumDialogTarget?.mid == album.mid && cur.albumDialogSongs.isNotEmpty()
        val seedAlbum = if (sameAlbumLoaded) {
            cur.albumDialogTarget!!.copy(isCollected = isCollected)
        } else {
            album.copy(isCollected = isCollected)
        }
        albumDialogJob?.cancel()
        _uiState.update { state ->
            val nextOrder = pushBottomSheetOrder(state.bottomSheetOrder, BottomSheetKind.ALBUM, stackOnCurrent)
            syncBottomSheetFlags(state, nextOrder).copy(
                showAlbumDialog = true,
                albumDialogTarget = seedAlbum,
                albumDialogSongs = if (sameAlbumLoaded) state.albumDialogSongs else emptyList(),
                isLoadingAlbumDialog = !sameAlbumLoaded,
                albumDialogError = "",
            )
        }
        if (sameAlbumLoaded) return

        albumDialogJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    repository.getAlbumDetail(
                        albumMid = seedAlbum.mid,
                        fallbackHint = seedAlbum,
                        forceRefresh = forceReload,
                    )
                }
            }
            if (!isActive) return@launch
            res.onSuccess { detail ->
                _uiState.update { state ->
                    if (state.albumDialogTarget?.mid != seedAlbum.mid) return@update state
                    val collectedNow = state.collectedAlbums.any { it.mid == seedAlbum.mid } || detail.album.isCollected
                    state.copy(
                        albumDialogTarget = detail.album.copy(isCollected = collectedNow),
                        albumDialogSongs = detail.songs,
                        isLoadingAlbumDialog = false,
                        albumDialogError = if (detail.songs.isEmpty()) "该专辑暂无可播放曲目" else "",
                    )
                }
            }.onFailure { err ->
                _uiState.update { state ->
                    if (state.albumDialogTarget?.mid != seedAlbum.mid) return@update state
                    state.copy(
                        isLoadingAlbumDialog = false,
                        albumDialogError = "加载专辑详情失败：${err.message}",
                    )
                }
            }
        }
    }

    fun openAlbumDialogFromSong(song: Song) {
        if (song.isCarPlayVirtual) {
            showFavoriteToast("当前正由 ${EmbeddedCarPlayManager.nowPlaying.value.sourceLabel} 播放")
            return
        }
        if (song.albumMid.isBlank()) {
            showFavoriteToast("当前歌曲未包含专辑编号")
            return
        }
        openAlbumDialog(
            AlbumSummary(
                mid = song.albumMid,
                title = song.albumName.ifBlank { song.title },
                artists = song.artists,
                coverUrl = song.coverUrl,
            )
        )
    }

    fun refreshAlbumDialog() {
        val target = _uiState.value.albumDialogTarget ?: return
        openAlbumDialog(
            target,
            forceReload = true,
            stackOnCurrent = _uiState.value.bottomSheetOrder.size > 1,
        )
    }

    fun dismissAlbumDialog() {
        albumDialogJob?.cancel()
        _uiState.update {
            it.copy(
                showAlbumDialog = false,
                isLoadingAlbumDialog = false,
                bottomSheetOrder = it.bottomSheetOrder.filterNot { kind -> kind == BottomSheetKind.ALBUM },
            )
        }
    }

    fun openArtistFromAlbumDialog(artists: String) {
        val cur = _uiState.value
        val primary = parseArtistCandidates(artists).firstOrNull().orEmpty()
        // 若底下 L1 本来就是同一位歌手，直接关闭顶层专辑 Sheet 退回底下歌手 Sheet，避免重复压栈
        if (cur.bottomSheetOrder.firstOrNull() == BottomSheetKind.ARTIST &&
            cur.showArtistDialog &&
            primary.isNotBlank() &&
            cur.artistDialogSelected == primary
        ) {
            dismissAlbumDialog()
            return
        }
        openArtistDialog(artists, stackOnCurrent = true)
    }

    fun toggleCollectAlbum(album: AlbumSummary) {
        if (!sessionStore.current.isLoggedIn) {
            showFavoriteToast("请先登录后再收藏专辑")
            openLoginDialog()
            return
        }
        if (_uiState.value.isMutatingAlbum) return
        val currentlyCollected = _uiState.value.collectedAlbums.any { it.mid == album.mid }
        val targetCollect = !currentlyCollected
        _uiState.update { it.copy(isMutatingAlbum = true) }
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                repository.setAlbumCollected(albumMid = album.mid, albumId = album.id, collect = targetCollect)
            }
            res.onSuccess {
                _uiState.update { cur ->
                    val updatedList = if (targetCollect) {
                        val entry = album.copy(isCollected = true)
                        listOf(entry) + cur.collectedAlbums.filterNot { it.mid == album.mid }
                    } else {
                        cur.collectedAlbums.filterNot { it.mid == album.mid }
                    }
                    cur.copy(
                        collectedAlbums = updatedList,
                        albumDialogTarget = cur.albumDialogTarget?.let { a ->
                            if (a.mid == album.mid) a.copy(isCollected = targetCollect) else a
                        },
                        isMutatingAlbum = false,
                    )
                }
                showFavoriteToast(if (targetCollect) "已收藏专辑：${album.title}" else "已取消收藏：${album.title}")
            }.onFailure { err ->
                _uiState.update { it.copy(isMutatingAlbum = false) }
                showFavoriteToast("专辑收藏同步失败：${err.message}", durationMs = 3600L)
            }
        }
    }

    // ---- Discover Charts -------------------------------------------------------

    fun loadChart(topId: Int, forceRefresh: Boolean = false) {
        chartJob?.cancel()
        _uiState.update { cur ->
            val switching = cur.selectedChartId != topId
            cur.copy(
                selectedChartId = topId,
                chartSongs = if (switching) emptyList() else cur.chartSongs,
                isLoadingChart = true,
                chartError = "",
            )
        }
        chartJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { repository.getChartSongs(topId, forceRefresh = forceRefresh) }
            }
            if (!isActive || _uiState.value.selectedChartId != topId) return@launch
            res.onSuccess { songs ->
                radioCoordinator.updateFallbackPools(charts = songs)
                _uiState.update {
                    it.copy(
                        chartSongs = songs,
                        isLoadingChart = false,
                        chartError = if (songs.isEmpty()) "榜单暂无数据" else "",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoadingChart = false, chartError = "加载榜单失败：${err.message}")
                }
            }
        }
    }

    // ---- My Playlists & Playlist Management ------------------------------------

    fun setLibraryFilter(filter: LibraryFilter) {
        if (filter == LibraryFilter.ALBUMS) {
            _uiState.update { it.copy(libraryFilter = filter, librarySearchQuery = "") }
            if (sessionStore.current.isLoggedIn && _uiState.value.collectedAlbums.isEmpty() && !_uiState.value.isLoadingCollectedAlbums) {
                loadCollectedAlbums()
            }
            return
        }
        var targetToLoad = ""
        _uiState.update { cur ->
            val filtered = filterPlaylists(cur.playlists, filter)
            val keepSelected = cur.selectedPlaylistId.takeIf { id -> filtered.any { it.id == id } }
                ?: filtered.firstOrNull()?.id.orEmpty()
            targetToLoad = if (keepSelected.isNotBlank() && keepSelected != cur.selectedPlaylistId) keepSelected else ""
            cur.copy(libraryFilter = filter, librarySearchQuery = "")
        }
        if (targetToLoad.isNotBlank()) {
            loadPlaylistSongs(targetToLoad)
        }
    }

    fun updateLibrarySearchQuery(query: String) {
        _uiState.update { it.copy(librarySearchQuery = query) }
    }

    private fun filterPlaylists(list: List<PlaylistSummary>, filter: LibraryFilter): List<PlaylistSummary> =
        when (filter) {
            LibraryFilter.ALL -> list
            LibraryFilter.CREATED -> list.filter { !it.isCollected }
            LibraryFilter.COLLECTED -> list.filter { it.isCollected }
            LibraryFilter.ALBUMS -> emptyList()
        }

    fun openCreatePlaylistDialog() {
        if (!sessionStore.current.isLoggedIn) {
            showFavoriteToast("请先登录后再新建歌单")
            openLoginDialog()
            return
        }
        _uiState.update { it.copy(showCreatePlaylistDialog = true) }
    }

    fun dismissCreatePlaylistDialog() {
        _uiState.update { it.copy(showCreatePlaylistDialog = false) }
    }

    fun createPlaylist(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) {
            showFavoriteToast("请输入歌单名称")
            return
        }
        _uiState.update { it.copy(isMutatingPlaylist = true) }
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { repository.createPlaylist(clean) }
            res.onSuccess { created ->
                _uiState.update { it.copy(showCreatePlaylistDialog = false, isMutatingPlaylist = false) }
                showFavoriteToast("已创建歌单：${created.title}")
                loadMyPlaylists()
            }.onFailure { err ->
                _uiState.update { it.copy(isMutatingPlaylist = false) }
                showFavoriteToast("创建歌单失败：${err.message}", durationMs = 3600L)
            }
        }
    }

    fun deletePlaylist(playlist: PlaylistSummary) {
        if (!playlist.isOwnCreated) return
        _uiState.update { it.copy(isMutatingPlaylist = true) }
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { repository.deletePlaylist(playlist) }
            res.onSuccess {
                _uiState.update { cur ->
                    val remaining = cur.playlists.filterNot { it.id == playlist.id }
                    val nextId = if (cur.selectedPlaylistId == playlist.id) {
                        remaining.firstOrNull()?.id.orEmpty()
                    } else {
                        cur.selectedPlaylistId
                    }
                    val wasDeletingCurrent = cur.selectedPlaylistId == playlist.id
                    cur.copy(
                        playlists = remaining,
                        selectedPlaylistId = nextId,
                        playlistSongs = if (wasDeletingCurrent) emptyList() else cur.playlistSongs,
                        discoverSection = if (wasDeletingCurrent && cur.discoverSection == DiscoverSection.MY_PLAYLIST_DETAIL) {
                            DiscoverSection.MY_LIBRARY
                        } else {
                            cur.discoverSection
                        },
                        isMutatingPlaylist = false,
                    )
                }
                showFavoriteToast("已删除歌单：${playlist.title}")
                val nextId = _uiState.value.selectedPlaylistId
                if (nextId.isNotBlank()) loadPlaylistSongs(nextId)
            }.onFailure { err ->
                _uiState.update { it.copy(isMutatingPlaylist = false) }
                showFavoriteToast("删除失败：${err.message}", durationMs = 3600L)
            }
        }
    }

    fun openAddToPlaylistPicker(song: Song) {
        if (song.isCarPlayVirtual) {
            showFavoriteToast("CarPlay 音源暂不支持添加到 QQ 音乐歌单")
            return
        }
        if (!sessionStore.current.isLoggedIn) {
            showFavoriteToast("请先登录后再收藏到歌单")
            openLoginDialog()
            return
        }
        if (_uiState.value.playlists.isEmpty() && !_uiState.value.isLoadingPlaylists) {
            loadMyPlaylists()
        }
        _uiState.update { it.copy(addToPlaylistTargetSong = song) }
    }

    fun dismissAddToPlaylistPicker() {
        _uiState.update { it.copy(addToPlaylistTargetSong = null) }
    }

    fun addSongToPlaylist(playlist: PlaylistSummary, song: Song) {
        if (playlist.isFavorite) {
            dismissAddToPlaylistPicker()
            if (song.mid !in _uiState.value.favoriteSongMids) {
                toggleFavorite(song)
            } else {
                showFavoriteToast("《${song.title}》已在「我喜欢」中")
            }
            return
        }
        _uiState.update { it.copy(isMutatingPlaylist = true) }
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                repository.modifyPlaylistSong(playlist = playlist, song = song, add = true)
            }
            res.onSuccess {
                _uiState.update { st ->
                    val updatedPls = st.playlists.map { pl ->
                        if (pl.id == playlist.id) pl.copy(songCount = pl.songCount + 1) else pl
                    }
                    val updatedSongs = if (st.selectedPlaylistId == playlist.id) {
                        if (st.playlistSongs.any { it.mid == song.mid }) st.playlistSongs else listOf(song) + st.playlistSongs
                    } else {
                        st.playlistSongs
                    }
                    st.copy(
                        playlists = updatedPls,
                        playlistSongs = updatedSongs,
                        addToPlaylistTargetSong = null,
                        isMutatingPlaylist = false,
                    )
                }
                showFavoriteToast("已添加到「${playlist.title}」")
            }.onFailure { err ->
                _uiState.update { it.copy(isMutatingPlaylist = false) }
                showFavoriteToast("添加失败：${err.message}", durationMs = 3600L)
            }
        }
    }

    fun removeSongFromPlaylist(playlist: PlaylistSummary, song: Song) {
        if (playlist.isFavorite) {
            toggleFavorite(song)
            return
        }
        if (!playlist.isOwnCreated) return
        _uiState.update { it.copy(isMutatingPlaylist = true) }
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                repository.modifyPlaylistSong(playlist = playlist, song = song, add = false)
            }
            res.onSuccess {
                _uiState.update { st ->
                    val updatedPls = st.playlists.map { pl ->
                        if (pl.id == playlist.id) pl.copy(songCount = (pl.songCount - 1).coerceAtLeast(0)) else pl
                    }
                    val updatedSongs = if (st.selectedPlaylistId == playlist.id) {
                        st.playlistSongs.filterNot { it.mid == song.mid }
                    } else {
                        st.playlistSongs
                    }
                    st.copy(
                        playlists = updatedPls,
                        playlistSongs = updatedSongs,
                        isMutatingPlaylist = false,
                    )
                }
                showFavoriteToast("已从「${playlist.title}」移除：${song.title}")
            }.onFailure { err ->
                _uiState.update { it.copy(isMutatingPlaylist = false) }
                showFavoriteToast("移除失败：${err.message}", durationMs = 3600L)
            }
        }
    }

    fun toggleCollectPlaylist(playlist: PlaylistSummary) {
        if (!sessionStore.current.isLoggedIn) {
            showFavoriteToast("请先登录后再收藏歌单")
            openLoginDialog()
            return
        }
        val alreadyCollected = _uiState.value.playlists.any { it.id == playlist.id && it.isCollected }
        val targetCollect = !alreadyCollected
        _uiState.update { it.copy(isMutatingPlaylist = true) }
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                repository.setPlaylistCollected(playlist.id, collect = targetCollect)
            }
            res.onSuccess {
                val viewingRemoved = !targetCollect &&
                    _uiState.value.discoverSection == DiscoverSection.MY_PLAYLIST_DETAIL &&
                    _uiState.value.selectedPlaylistId == playlist.id
                if (viewingRemoved) {
                    librarySongsJob?.cancel()
                }
                _uiState.update { st ->
                    val updated = if (targetCollect) {
                        if (st.playlists.any { it.id == playlist.id }) st.playlists
                        else st.playlists + playlist.copy(isCollected = true, isOwnCreated = false)
                    } else {
                        st.playlists.filterNot { it.id == playlist.id && it.isCollected }
                    }
                    val leavingDetail = !targetCollect &&
                        st.discoverSection == DiscoverSection.MY_PLAYLIST_DETAIL &&
                        st.selectedPlaylistId == playlist.id
                    st.copy(
                        playlists = updated,
                        selectedPlaylistId = if (leavingDetail) "" else st.selectedPlaylistId,
                        playlistSongs = if (leavingDetail) emptyList() else st.playlistSongs,
                        isLoadingPlaylistSongs = if (leavingDetail) false else st.isLoadingPlaylistSongs,
                        discoverSection = if (leavingDetail) DiscoverSection.MY_LIBRARY else st.discoverSection,
                        isMutatingPlaylist = false,
                    )
                }
                showFavoriteToast(
                    if (targetCollect) "已收藏歌单：${playlist.title}" else "已取消收藏：${playlist.title}"
                )
            }.onFailure { err ->
                _uiState.update { it.copy(isMutatingPlaylist = false) }
                showFavoriteToast("歌单收藏操作失败：${err.message}", durationMs = 3600L)
            }
        }
    }

    fun loadMyPlaylists() {
        myPlaylistsJob?.cancel()
        if (!sessionStore.current.isLoggedIn) {
            _uiState.update { it.copy(playlists = emptyList(), playlistSongs = emptyList()) }
            return
        }
        val reqSessionVer = sessionStore.currentSessionMutationVersion
        _uiState.update { it.copy(isLoadingPlaylists = true, libraryError = "") }
        myPlaylistsJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { repository.getMyPlaylists() } }
            if (!isActive || sessionStore.currentSessionMutationVersion != reqSessionVer || !sessionStore.current.isLoggedIn) {
                return@launch
            }
            res.onSuccess { pls ->
                val favPl = pls.firstOrNull { it.isFavorite }
                val keepId = _uiState.value.selectedPlaylistId
                    .takeIf { id -> pls.any { it.id == id } }
                    ?: pls.firstOrNull()?.id.orEmpty()
                _uiState.update {
                    it.copy(
                        playlists = pls,
                        favoritePlaylistId = favPl?.id.orEmpty(),
                        isLoadingPlaylists = false,
                        libraryError = if (pls.isEmpty()) "未获取到个人歌单，请检查登录会话" else "",
                    )
                }
                if (keepId.isNotBlank()) {
                    loadPlaylistSongs(keepId)
                }
                // 若当前选中的不是「我喜欢」，也异步拉取「我喜欢」全量曲目 MID，用于全局点亮红心状态
                if (favPl != null && favPl.id != keepId) {
                    syncFavoriteSongIds(favPl.id)
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoadingPlaylists = false, libraryError = "拉取歌单失败：${err.message}")
                }
            }
        }
    }

    fun loadPlaylistSongs(disstid: String) {
        librarySongsJob?.cancel()
        _uiState.update {
            it.copy(
                selectedPlaylistId = disstid,
                librarySearchQuery = "",
                playlistSongs = emptyList(),
                isLoadingPlaylistSongs = true,
                libraryError = "",
            )
        }
        librarySongsJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    repository.getPlaylistSongs(
                        disstid = disstid,
                        onProgress = { partial ->
                            _uiState.update { cur ->
                                if (cur.selectedPlaylistId != disstid) return@update cur
                                val updatedFavs = if (disstid == cur.favoritePlaylistId && partial.isNotEmpty()) {
                                    LinkedHashSet(cur.favoriteSongMids).apply { partial.forEach { add(it.mid) } }
                                } else {
                                    cur.favoriteSongMids
                                }
                                cur.copy(
                                    playlistSongs = partial,
                                    favoriteSongMids = updatedFavs,
                                    isLoadingPlaylistSongs = false,
                                    libraryError = "",
                                )
                            }
                        },
                        isCancelled = { !isActive },
                    )
                }
            }
            if (!isActive) return@launch
            res.onSuccess { songs ->
                _uiState.update { cur ->
                    if (cur.selectedPlaylistId != disstid) return@update cur
                    val updatedFavs = if (disstid == cur.favoritePlaylistId && songs.isNotEmpty()) {
                        songs.mapTo(LinkedHashSet()) { it.mid }
                    } else {
                        cur.favoriteSongMids
                    }
                    cur.copy(
                        playlistSongs = songs,
                        favoriteSongMids = updatedFavs,
                        isLoadingPlaylistSongs = false,
                        libraryError = if (songs.isEmpty()) "该歌单暂无歌曲或无权读取" else "",
                    )
                }
            }.onFailure { err ->
                _uiState.update { cur ->
                    if (cur.selectedPlaylistId != disstid) return@update cur
                    cur.copy(isLoadingPlaylistSongs = false, libraryError = "加载歌单歌曲失败：${err.message}")
                }
            }
        }
    }

    private fun syncFavoriteSongIds(favPlaylistId: String) {
        if (favPlaylistId.isBlank()) return
        syncFavoritesJob?.cancel()
        syncFavoritesJob = viewModelScope.launch {
            val songs = withContext(Dispatchers.IO) {
                runCatching { repository.getPlaylistSongs(favPlaylistId) }.getOrDefault(emptyList())
            }
            if (!isActive) return@launch
            if (songs.isNotEmpty()) {
                _uiState.update {
                    it.copy(favoriteSongMids = songs.mapTo(LinkedHashSet()) { s -> s.mid })
                }
            }
        }
    }

    /** 收藏 / 取消收藏至 QQ 音乐「我喜欢」（双向同步 dirId=201，乐观更新 + 失败回滚）。 */
    fun toggleFavorite(song: Song) {
        if (song.isCarPlayVirtual) {
            showFavoriteToast("CarPlay 音源暂不支持收藏到 QQ 音乐")
            return
        }
        if (!sessionStore.current.isLoggedIn) {
            showFavoriteToast("请先登录后再收藏到「我喜欢」")
            openLoginDialog()
            return
        }
        val curState = _uiState.value
        if (song.mid in curState.favoriteBusyMids) return

        val wasLiked = song.mid in curState.favoriteSongMids
        val targetLiked = !wasLiked
        val optimisticSet = LinkedHashSet(curState.favoriteSongMids).apply {
            if (targetLiked) add(song.mid) else remove(song.mid)
        }
        _uiState.update {
            it.copy(
                favoriteSongMids = optimisticSet,
                favoriteBusyMids = it.favoriteBusyMids + song.mid,
            )
        }

        val favTid = curState.favoritePlaylistId.toLongOrNull() ?: 0L
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                repository.setSongFavorite(song = song, favorite = targetLiked, favoriteTid = favTid)
            }
            res.onSuccess {
                _uiState.update { st ->
                    val updatedPlaylists = st.playlists.map { pl ->
                        if (pl.isFavorite || pl.id == st.favoritePlaylistId) {
                            pl.copy(songCount = (pl.songCount + if (targetLiked) 1 else -1).coerceAtLeast(0))
                        } else {
                            pl
                        }
                    }
                    val updatedPlaylistSongs = if (st.selectedPlaylistId == st.favoritePlaylistId && st.favoritePlaylistId.isNotBlank()) {
                        if (targetLiked) {
                            if (st.playlistSongs.any { it.mid == song.mid }) st.playlistSongs else listOf(song) + st.playlistSongs
                        } else {
                            st.playlistSongs.filterNot { it.mid == song.mid }
                        }
                    } else {
                        st.playlistSongs
                    }
                    st.copy(
                        playlists = updatedPlaylists,
                        playlistSongs = updatedPlaylistSongs,
                        favoriteBusyMids = st.favoriteBusyMids - song.mid,
                    )
                }
                showFavoriteToast(
                    if (targetLiked) "已喜欢：${song.title}" else "已取消喜欢：${song.title}"
                )
            }.onFailure { err ->
                _uiState.update { st ->
                    val reverted = LinkedHashSet(st.favoriteSongMids).apply {
                        if (wasLiked) add(song.mid) else remove(song.mid)
                    }
                    st.copy(
                        favoriteSongMids = reverted,
                        favoriteBusyMids = st.favoriteBusyMids - song.mid,
                    )
                }
                showFavoriteToast("喜欢同步失败：${err.message}", durationMs = 3600L)
            }
        }
    }

    private fun showFavoriteToast(message: String, durationMs: Long = 2400L) {
        favoriteToastJob?.cancel()
        _toastMessage.value = message
        favoriteToastJob = viewModelScope.launch {
            delay(durationMs)
            if (_toastMessage.value == message) {
                _toastMessage.value = ""
            }
        }
    }

    // ---- Search ----------------------------------------------------------------

    fun selectSearchMode(mode: SearchMode) {
        val changed = _uiState.value.searchMode != mode
        _uiState.update { it.copy(searchMode = mode, browsingPlaylist = null) }
        if (changed && _uiState.value.searchQuery.trim().isNotEmpty()) {
            submitSearch(_uiState.value.searchQuery)
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        smartboxJob?.cancel()
        if (query.trim().isEmpty()) {
            _uiState.update { it.copy(suggestions = emptyList()) }
            return
        }
        smartboxJob = viewModelScope.launch {
            delay(280L)
            val sugs = withContext(Dispatchers.IO) {
                runCatching { repository.smartbox(query) }.getOrDefault(emptyList())
            }
            _uiState.update { it.copy(suggestions = sugs) }
        }
    }

    fun submitSearch(overrideQuery: String? = null) {
        val q = (overrideQuery ?: _uiState.value.searchQuery).trim()
        if (q.isEmpty()) return
        smartboxJob?.cancel()
        searchJob?.cancel()
        val mode = _uiState.value.searchMode
        _uiState.update {
            it.copy(
                searchQuery = q,
                suggestions = emptyList(),
                isSearching = true,
                searchError = "",
                browsingPlaylist = null,
            )
        }
        searchJob = viewModelScope.launch {
            when (mode) {
                SearchMode.PLAYLISTS -> {
                    val res = withContext(Dispatchers.IO) { runCatching { repository.searchPlaylists(q) } }
                    if (!isActive) return@launch
                    res.onSuccess { list ->
                        _uiState.update {
                            it.copy(
                                searchPlaylistResults = list,
                                isSearching = false,
                                searchError = if (list.isEmpty()) "未搜到相关歌单" else "",
                            )
                        }
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(isSearching = false, searchError = "搜索歌单失败：${err.message}")
                        }
                    }
                }
                SearchMode.ALBUMS -> {
                    val res = withContext(Dispatchers.IO) { runCatching { repository.searchAlbums(q) } }
                    if (!isActive) return@launch
                    res.onSuccess { list ->
                        _uiState.update {
                            it.copy(
                                searchAlbumResults = list,
                                isSearching = false,
                                searchError = if (list.isEmpty()) "未搜到相关专辑" else "",
                            )
                        }
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(isSearching = false, searchError = "搜索专辑失败：${err.message}")
                        }
                    }
                }
                SearchMode.SONGS -> {
                    val res = withContext(Dispatchers.IO) { runCatching { repository.searchSongs(q) } }
                    if (!isActive) return@launch
                    res.onSuccess { list ->
                        _uiState.update {
                            it.copy(
                                searchResults = list,
                                isSearching = false,
                                searchError = if (list.isEmpty()) "未搜到相关歌曲" else "",
                            )
                        }
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(isSearching = false, searchError = "搜索失败：${err.message}")
                        }
                    }
                }
            }
        }
    }

    // ---- Artist Quick-Search Dialog (点击歌手名直达同歌手歌曲 / 专辑 / 歌单) -----

    fun openArtistDialog(rawArtists: String, stackOnCurrent: Boolean = false) {
        if (rawArtists.equals("iPhone CarPlay", ignoreCase = true)) {
            showFavoriteToast("当前正由 CarPlay 播放，暂无可搜索的歌手名")
            return
        }
        val candidates = parseArtistCandidates(rawArtists)
        val primary = candidates.firstOrNull().orEmpty()
        if (primary.isBlank()) {
            showFavoriteToast("暂无可用的歌手信息")
            return
        }
        val sameArtist = primary == _uiState.value.artistDialogSelected
        if (!sameArtist) {
            artistLoadedSongsFor = ""
            artistLoadedAlbumsFor = ""
            artistLoadedPlaylistsFor = ""
        }
        _uiState.update { cur ->
            val nextOrder = pushBottomSheetOrder(cur.bottomSheetOrder, BottomSheetKind.ARTIST, stackOnCurrent)
            syncBottomSheetFlags(cur, nextOrder).copy(
                showArtistDialog = true,
                artistDialogCandidates = candidates,
                artistDialogSelected = primary,
                artistDialogMode = SearchMode.SONGS,
                artistDialogSongs = if (sameArtist) cur.artistDialogSongs else emptyList(),
                artistDialogAlbums = if (sameArtist) cur.artistDialogAlbums else emptyList(),
                artistDialogPlaylists = if (sameArtist) cur.artistDialogPlaylists else emptyList(),
                artistDialogError = "",
            )
        }
        loadArtistDialogData(artist = primary, mode = SearchMode.SONGS, force = !sameArtist)
    }

    fun selectArtistDialogCandidate(artist: String) {
        val clean = artist.trim()
        if (clean.isBlank() || clean == _uiState.value.artistDialogSelected) return
        artistLoadedSongsFor = ""
        artistLoadedAlbumsFor = ""
        artistLoadedPlaylistsFor = ""
        val mode = _uiState.value.artistDialogMode
        _uiState.update {
            it.copy(
                artistDialogSelected = clean,
                artistDialogSongs = emptyList(),
                artistDialogAlbums = emptyList(),
                artistDialogPlaylists = emptyList(),
                artistDialogError = "",
            )
        }
        loadArtistDialogData(artist = clean, mode = mode, force = true)
    }

    fun selectArtistDialogMode(mode: SearchMode) {
        val artist = _uiState.value.artistDialogSelected
        if (artist.isBlank()) return
        _uiState.update { it.copy(artistDialogMode = mode, artistDialogError = "") }
        loadArtistDialogData(artist = artist, mode = mode, force = false)
    }

    fun refreshArtistDialog() {
        val cur = _uiState.value
        if (cur.artistDialogSelected.isBlank()) return
        loadArtistDialogData(artist = cur.artistDialogSelected, mode = cur.artistDialogMode, force = true)
    }

    fun dismissArtistDialog() {
        artistDialogJob?.cancel()
        _uiState.update {
            it.copy(
                showArtistDialog = false,
                isLoadingArtistDialog = false,
                bottomSheetOrder = it.bottomSheetOrder.filterNot { kind -> kind == BottomSheetKind.ARTIST },
            )
        }
    }

    fun openAlbumFromArtistDialog(album: AlbumSummary) {
        // 保留歌手弹窗作为底层 L1，原地叠起第二层专辑底部弹窗（iOS 多层叠放）
        openAlbumDialog(album, stackOnCurrent = true)
    }

    fun openPlaylistFromArtistDialog(playlist: PlaylistSummary) {
        // 保留歌手弹窗作为底层 L1，原地叠起第二层歌单压屏窗（iOS 多层叠放，下滑退回歌手页）
        openPublicPlaylist(playlist, stackOnCurrent = true)
    }

    fun openFullSearchForArtist(artist: String) {
        val clean = artist.trim()
        if (clean.isBlank()) return
        val mode = _uiState.value.artistDialogMode
        artistDialogJob?.cancel()
        albumDialogJob?.cancel()
        _uiState.update {
            clearAllBottomSheets(it).copy(
                activeTab = CarTab.SEARCH,
                fullScreenLyricMode = false,
                sodaDrawerExpanded = if (it.homeLayoutMode == HomeLayoutMode.SODA_IMMERSIVE) true else it.sodaDrawerExpanded,
                browsingPlaylist = null,
                searchMode = mode,
                searchQuery = clean,
            )
        }
        submitSearch(clean)
    }

    private fun loadArtistDialogData(artist: String, mode: SearchMode, force: Boolean) {
        val alreadyLoaded = when (mode) {
            SearchMode.SONGS -> !force && artistLoadedSongsFor == artist && _uiState.value.artistDialogSongs.isNotEmpty()
            SearchMode.ALBUMS -> !force && artistLoadedAlbumsFor == artist && _uiState.value.artistDialogAlbums.isNotEmpty()
            SearchMode.PLAYLISTS -> !force && artistLoadedPlaylistsFor == artist && _uiState.value.artistDialogPlaylists.isNotEmpty()
        }
        if (alreadyLoaded) {
            _uiState.update { it.copy(isLoadingArtistDialog = false, artistDialogError = "") }
            return
        }
        artistDialogJob?.cancel()
        _uiState.update { it.copy(isLoadingArtistDialog = true, artistDialogError = "") }
        artistDialogJob = viewModelScope.launch {
            when (mode) {
                SearchMode.SONGS -> {
                    val res = withContext(Dispatchers.IO) { runCatching { repository.searchSongs(artist, pageSize = 30) } }
                    if (!isActive || _uiState.value.artistDialogSelected != artist) return@launch
                    res.onSuccess { list ->
                        artistLoadedSongsFor = artist
                        _uiState.update {
                            it.copy(
                                artistDialogSongs = list,
                                isLoadingArtistDialog = false,
                                artistDialogError = if (list.isEmpty()) "未找到「$artist」相关歌曲" else "",
                            )
                        }
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(
                                isLoadingArtistDialog = false,
                                artistDialogError = "搜索歌曲失败：${err.message}",
                            )
                        }
                    }
                }
                SearchMode.ALBUMS -> {
                    val res = withContext(Dispatchers.IO) { runCatching { repository.searchAlbums(artist, pageSize = 24) } }
                    if (!isActive || _uiState.value.artistDialogSelected != artist) return@launch
                    res.onSuccess { list ->
                        artistLoadedAlbumsFor = artist
                        _uiState.update {
                            it.copy(
                                artistDialogAlbums = list,
                                isLoadingArtistDialog = false,
                                artistDialogError = if (list.isEmpty()) "未找到「$artist」相关专辑" else "",
                            )
                        }
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(
                                isLoadingArtistDialog = false,
                                artistDialogError = "搜索专辑失败：${err.message}",
                            )
                        }
                    }
                }
                SearchMode.PLAYLISTS -> {
                    val res = withContext(Dispatchers.IO) { runCatching { repository.searchPlaylists(artist, pageSize = 24) } }
                    if (!isActive || _uiState.value.artistDialogSelected != artist) return@launch
                    res.onSuccess { list ->
                        artistLoadedPlaylistsFor = artist
                        _uiState.update {
                            it.copy(
                                artistDialogPlaylists = list,
                                isLoadingArtistDialog = false,
                                artistDialogError = if (list.isEmpty()) "未找到「$artist」相关歌单" else "",
                            )
                        }
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(
                                isLoadingArtistDialog = false,
                                artistDialogError = "搜索歌单失败：${err.message}",
                            )
                        }
                    }
                }
            }
        }
    }

    private fun parseArtistCandidates(raw: String): List<String> = FormatUtils.splitArtistCandidates(raw)

    // ---- Auth: QR Login + Cookie Import + Refresh ------------------------------

    fun selectQrLoginType(type: QrLoginType) {
        if (_uiState.value.qrLoginType == type && _uiState.value.qrPngData != null && _uiState.value.isQrPolling) {
            return
        }
        _uiState.update { it.copy(qrLoginType = type, qrPngData = null) }
        startQrLogin(type)
    }

    fun startQrLogin(type: QrLoginType = _uiState.value.qrLoginType) {
        stopQrPolling()
        val guid = sessionStore.current.guid
        qrJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    qrLoginType = type,
                    isQrLoading = true,
                    isQrPolling = false,
                    qrStatus = "正在获取「${type.label}」扫码二维码…",
                )
            }

            when (type) {
                QrLoginType.QQ_MUSIC_APP -> runQqMusicAppQrFlow(guid)
                QrLoginType.QQ -> runQqWebQrFlow(guid)
                QrLoginType.WECHAT -> runWeChatQrFlow(guid)
            }
        }
    }

    private suspend fun runQqMusicAppQrFlow(guid: String) {
        val ticket = withContext(Dispatchers.IO) {
            runCatching { QqMusicAppLogin.createQrCode(guid) }
        }.getOrElse { err ->
            _uiState.update {
                it.copy(isQrLoading = false, qrStatus = "获取 QQ 音乐二维码失败：${err.message}")
            }
            return
        }

        _uiState.update {
            it.copy(
                qrPngData = ImmutableByteArray(ticket.pngBytes),
                isQrLoading = false,
                isQrPolling = true,
                qrStatus = "正在连接实时推送通道，请准备用「QQ 音乐」App 扫一扫…",
            )
        }

        QqMusicAppLogin.observeQrStatus(ticket, guid).collect { event ->
            when (event) {
                is QrPollResult.Waiting -> {
                    _uiState.update {
                        it.copy(qrStatus = "实时通道已就绪，请用手机「QQ 音乐」App 扫一扫确认登录")
                    }
                }
                is QrPollResult.Scanned -> {
                    _uiState.update { it.copy(qrStatus = event.message) }
                }
                is QrPollResult.Expired -> {
                    _uiState.update { it.copy(isQrPolling = false, qrStatus = event.message) }
                }
                is QrPollResult.Refused -> {
                    _uiState.update { it.copy(isQrPolling = false, qrStatus = event.message) }
                }
                is QrPollResult.Error -> {
                    _uiState.update { it.copy(isQrPolling = false, qrStatus = event.message) }
                }
                is QrPollResult.Success -> {
                    handleQrLoginSuccess(event)
                }
            }
        }
    }

    private suspend fun runQqWebQrFlow(guid: String) {
        val ticket = withContext(Dispatchers.IO) {
            runCatching { QqWebLogin.startQrSession() }
        }.getOrElse { err ->
            _uiState.update {
                it.copy(isQrLoading = false, qrStatus = "获取手机 QQ 二维码失败：${err.message}")
            }
            return
        }

        _uiState.update {
            it.copy(
                qrPngData = ImmutableByteArray(ticket.pngBytes),
                isQrLoading = false,
                isQrPolling = true,
                qrStatus = "请打开手机 QQ 扫码并确认授权",
            )
        }

        while (kotlinx.coroutines.currentCoroutineContext().isActive) {
            delay(2000L)
            val poll = withContext(Dispatchers.IO) {
                runCatching { QqWebLogin.pollAndExchange(ticket, guid) }
                    .getOrElse { QrPollResult.Error(it.message ?: "轮询失败") }
            }
            if (handlePollStep(poll)) break
        }
    }

    private suspend fun runWeChatQrFlow(guid: String) {
        val ticket = withContext(Dispatchers.IO) {
            runCatching { QqWeChatLogin.startQrSession() }
        }.getOrElse { err ->
            _uiState.update {
                it.copy(isQrLoading = false, qrStatus = "获取微信二维码失败：${err.message}")
            }
            return
        }

        _uiState.update {
            it.copy(
                qrPngData = ImmutableByteArray(ticket.pngBytes),
                isQrLoading = false,
                isQrPolling = true,
                qrStatus = "请打开手机微信扫码并确认授权",
            )
        }

        while (kotlinx.coroutines.currentCoroutineContext().isActive) {
            val poll = withContext(Dispatchers.IO) {
                runCatching { QqWeChatLogin.pollAndExchange(ticket, guid) }
                    .getOrElse { QrPollResult.Error(it.message ?: "微信轮询失败") }
            }
            if (handlePollStep(poll)) break
            delay(400L)
        }
    }

    private fun handlePollStep(poll: QrPollResult): Boolean {
        return when (poll) {
            is QrPollResult.Waiting -> false
            is QrPollResult.Scanned -> {
                _uiState.update { it.copy(qrStatus = poll.message) }
                false
            }
            is QrPollResult.Expired -> {
                _uiState.update { it.copy(isQrPolling = false, qrStatus = poll.message) }
                true
            }
            is QrPollResult.Refused -> {
                _uiState.update { it.copy(isQrPolling = false, qrStatus = poll.message) }
                true
            }
            is QrPollResult.Error -> {
                _uiState.update { it.copy(isQrPolling = false, qrStatus = poll.message) }
                true
            }
            is QrPollResult.Success -> {
                handleQrLoginSuccess(poll)
                true
            }
        }
    }

    private fun handleQrLoginSuccess(poll: QrPollResult.Success) {
        sessionStore.saveSession(
            uin = poll.uin,
            qmKeyst = poll.qmKeyst,
            cookies = poll.cookies,
            nickname = poll.nickname,
            avatarUrl = poll.avatarUrl,
            refreshKey = poll.refreshKey,
            refreshToken = poll.refreshToken,
            source = poll.loginSource,
        )
        val displayName = poll.nickname.ifBlank { poll.uin }
        _uiState.update {
            it.copy(
                isQrPolling = false,
                showLoginDialog = false,
                qrStatus = "登录成功：$displayName",
            )
        }
        showFavoriteToast("已登录：$displayName")
        loadRecommendations()
        loadMyPlaylists()
        loadCollectedAlbums()
    }

    fun stopQrPolling() {
        qrJob?.cancel()
        qrJob = null
        _uiState.update { it.copy(isQrPolling = false, isQrLoading = false) }
    }

    fun tryRefreshSession() {
        refreshSessionJob?.cancel()
        val expectedVer = sessionStore.currentSessionMutationVersion
        val snapshot = sessionStore.current
        if (!snapshot.isLoggedIn) {
            _uiState.update { it.copy(refreshFeedback = "当前未登录，请先扫码登录") }
            return
        }
        _uiState.update { it.copy(refreshFeedback = "正在尝试静默续期…") }
        refreshSessionJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                QqWebLogin.tryRefreshSession(snapshot)
            }
            if (!isActive || sessionStore.currentSessionMutationVersion != expectedVer) return@launch
            res.onSuccess { updated ->
                val committed = sessionStore.saveSessionIfVersionMatches(
                    expectedVersion = expectedVer,
                    uin = updated.uin,
                    qmKeyst = updated.qmKeyst,
                    cookies = updated.cookies,
                    nickname = updated.nickname,
                    avatarUrl = updated.avatarUrl,
                    refreshKey = updated.refreshKey,
                    refreshToken = updated.refreshToken,
                    source = updated.loginSource.ifBlank { "refresh" },
                )
                if (!committed) return@launch
                val postCommitVer = sessionStore.currentSessionMutationVersion
                val vipInfo = withContext(Dispatchers.IO) {
                    runCatching { repository.refreshAccountVipTier() }.getOrNull()
                }
                if (!isActive || sessionStore.currentSessionMutationVersion != postCommitVer) return@launch
                val vipSuffix = vipInfo?.first?.badgeLabel?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                _uiState.update { it.copy(refreshFeedback = "静默续期成功，已更新 qm_keyst$vipSuffix") }
            }.onFailure { err ->
                if (sessionStore.currentSessionMutationVersion == expectedVer) {
                    _uiState.update { it.copy(refreshFeedback = "续期未生效：${err.message}") }
                }
            }
        }
    }

    fun logout() {
        stopQrPolling()
        refreshSessionJob?.cancel()
        refreshSessionJob = null
        recommendJob?.cancel()
        guessJob?.cancel()
        forYouJob?.cancel()
        myPlaylistsJob?.cancel()
        collectedAlbumsJob?.cancel()
        syncFavoritesJob?.cancel()
        librarySongsJob?.cancel()
        homeCachePersistJob?.cancel()
        sessionStore.clearSession()
        repository.clearReplacementCache()
        homeFeedCache.clear()
        radioCoordinator.clearAllHistory()
        _toastMessage.value = ""
        _uiState.update {
            it.copy(
                daily30Songs = emptyList(),
                daily30PlaylistId = "",
                isLoadingDaily30 = false,
                daily30Error = "",
                guessSongs = emptyList(),
                isLoadingGuess = false,
                guessError = "",
                playlists = emptyList(),
                selectedPlaylistId = "",
                playlistSongs = emptyList(),
                isLoadingPlaylists = false,
                isLoadingPlaylistSongs = false,
                libraryError = "",
                collectedAlbums = emptyList(),
                isLoadingCollectedAlbums = false,
                favoritePlaylistId = "",
                favoriteSongMids = emptySet(),
                favoriteBusyMids = emptySet(),
                discoverSection = DiscoverSection.HOME,
                bottomSheetOrder = it.bottomSheetOrder.filterNot { kind -> kind == BottomSheetKind.DISCOVER_DETAIL },
                qrPngData = null,
                qrStatus = "已退出登录，可重新扫码",
                refreshFeedback = "",
            )
        }
    }

    fun setPreferredQuality(quality: AudioQuality) {
        setQualitySlot(0, quality, fromQuickPicker = true)
    }

    fun setQualitySlot(slot: Int, quality: AudioQuality, fromQuickPicker: Boolean = false) {
        val before = sessionStore.current
        val idx = slot.coerceIn(0, 2)
        val beforeChain = before.qualityPriorityChain
        sessionStore.setQualitySlot(idx, quality)
        val after = sessionStore.current
        val afterChain = after.qualityPriorityChain
        if (fromQuickPicker) {
            _uiState.update { it.copy(showQualityPicker = false) }
        }
        if (beforeChain == afterChain) return

        val slotTitle = when (idx) {
            0 -> "首选音质"
            1 -> "次选音质"
            else -> "第三顺位音质"
        }
        showFavoriteToast("$slotTitle 已设为 ${quality.label}")

        val curActiveQ = playbackState.value.activeQuality
        val primaryChanged = before.effectivePreferredQuality != after.effectivePreferredQuality
        val shouldReloadCurrent = playbackState.value.currentSong != null &&
            (primaryChanged || curActiveQ != after.effectivePreferredQuality)
        if (shouldReloadCurrent) {
            playbackEngine.reloadCurrentTrackForQualityChange()
        } else {
            playbackEngine.invalidatePreloadCacheForQualityChange()
        }
    }

    fun setShowQualityPicker(show: Boolean) {
        if (show && playbackState.value.isCarPlaySource) {
            showFavoriteToast("当前由 CarPlay 播放，音质由 iPhone 端控制")
            return
        }
        _uiState.update { it.copy(showQualityPicker = show) }
    }

    fun openSpatialQuickDialog() {
        _uiState.update { cur ->
            val stackOnCurrent = cur.bottomSheetOrder.isNotEmpty()
            val nextOrder = pushBottomSheetOrder(cur.bottomSheetOrder, BottomSheetKind.SPATIAL, stackOnCurrent)
            syncBottomSheetFlags(cur, nextOrder).copy(
                showSpatialQuickDialog = true,
            )
        }
    }

    fun dismissSpatialQuickDialog() {
        playbackEngine.setSpatialBypassAudition(false)
        playbackEngine.setEqBypassAudition(false)
        _uiState.update {
            it.copy(
                showSpatialQuickDialog = false,
                bottomSheetOrder = it.bottomSheetOrder.filterNot { kind -> kind == BottomSheetKind.SPATIAL },
            )
        }
    }

    fun openFullSpatialFromQuickDialog() {
        playbackEngine.setSpatialBypassAudition(false)
        playbackEngine.setEqBypassAudition(false)
        artistDialogJob?.cancel()
        albumDialogJob?.cancel()
        _uiState.update { clearAllBottomSheets(it) }
        selectTab(CarTab.SPATIAL)
    }

    fun openCommentsSheet() {
        if (playbackState.value.isCarPlaySource) {
            showFavoriteToast("CarPlay 音源暂不支持查看 QQ 音乐评论")
            return
        }
        val song = playbackEngine.state.value.currentSong ?: return
        loadCommentsFor(song)
        _uiState.update { cur ->
            val stackOnCurrent = cur.bottomSheetOrder.isNotEmpty()
            val nextOrder = pushBottomSheetOrder(cur.bottomSheetOrder, BottomSheetKind.COMMENTS, stackOnCurrent)
            syncBottomSheetFlags(cur, nextOrder).copy(
                showCommentsSheet = true,
            )
        }
    }

    fun dismissCommentsSheet() {
        _uiState.update {
            it.copy(
                showCommentsSheet = false,
                bottomSheetOrder = it.bottomSheetOrder.filterNot { kind -> kind == BottomSheetKind.COMMENTS },
            )
        }
    }

    fun openSimilarSheet() {
        if (playbackState.value.isCarPlaySource) {
            showFavoriteToast("CarPlay 音源暂不支持推荐相似歌曲")
            return
        }
        val song = playbackEngine.state.value.currentSong ?: return
        loadSimilarSongsFor(song)
        _uiState.update { cur ->
            val stackOnCurrent = cur.bottomSheetOrder.isNotEmpty()
            val nextOrder = pushBottomSheetOrder(cur.bottomSheetOrder, BottomSheetKind.SIMILAR, stackOnCurrent)
            syncBottomSheetFlags(cur, nextOrder).copy(
                showSimilarSheet = true,
            )
        }
    }

    fun dismissSimilarSheet() {
        _uiState.update {
            it.copy(
                showSimilarSheet = false,
                bottomSheetOrder = it.bottomSheetOrder.filterNot { kind -> kind == BottomSheetKind.SIMILAR },
            )
        }
    }

    // ---- Spatial Audio Engine & Cabin Speaker Test -----------------------------

    fun updateSpatialConfig(transform: (SpatialConfig) -> SpatialConfig) {
        val updated = transform(sessionStore.current.spatialConfig)
        sessionStore.saveSpatialConfig(updated)
        playbackEngine.applySpatialConfig(updated)
    }

    fun resetSpatialConfig() {
        val selectedVehicleId = sessionStore.current.spatialConfig.selectedVehicleId
        val defaults = SpatialConfig.defaultForDevice(selectedVehicleId = selectedVehicleId)
        sessionStore.saveSpatialConfig(defaults)
        playbackEngine.setSpatialBypassAudition(false)
        playbackEngine.applySpatialConfig(defaults)
    }

    fun setSpatialBypassAudition(enabled: Boolean) {
        playbackEngine.setSpatialBypassAudition(enabled)
    }

    fun updateEqConfig(immediate: Boolean = false, transform: (EqConfig) -> EqConfig) {
        val cur = sessionStore.currentEqConfig
        val updated = transform(cur)
        if (updated == cur && !immediate) return
        // 当主 EQ、独立等响度与曲目音量均衡均被关闭时，自动结束原声对比态避免按钮进入不可切回状态（解决 P1-18）
        if (!updated.enabled && !updated.loudnessEnabled && !updated.volumeBalanceEnabled && playbackEngine.eqBypassAuditionState.value) {
            playbackEngine.setEqBypassAudition(false)
        }
        // 单一落盘+通知入口：playbackEngine 已直接收集 eqConfigState，消除重复下发（解决 P2-13）
        sessionStore.saveEqConfig(updated, immediate = immediate)
    }

    fun flushEqConfigNow() {
        sessionStore.flushEqConfig(sync = false)
    }

    fun resetEqConfig() {
        val cur = sessionStore.currentEqConfig
        // 仅重置当前模式（GEQ 或 PEQ），完整保留另一模式曲线、独立等响度与自定义预设（解决 P1-15）
        val reset = cur.resetCurrentMode()
        sessionStore.saveEqConfig(reset, immediate = true)
        playbackEngine.setEqBypassAudition(false)
    }

    fun setEqBypassAudition(enabled: Boolean) {
        playbackEngine.setEqBypassAudition(enabled)
    }

    fun selectVehicleProfile(vehicleId: String) {
        val isLynkTarget = SpatialConfig.isLynkDevice(selectedVehicleId = vehicleId)
        val effectiveExpectedId = vehicleId.ifBlank { VehicleProfileRegistry.detectVehicleId().ifBlank { "other" } }
        pendingVehicleProbeId = effectiveExpectedId
        updateSpatialConfig { cur ->
            if (isLynkTarget) {
                SpatialConfig.defaultForLynk(selectedVehicleId = vehicleId).copy(
                    safOutputGainDb = cur.safOutputGainDb,
                    stftOutputGainDb = cur.stftOutputGainDb,
                )
            } else {
                cur.copy(selectedVehicleId = vehicleId)
            }
        }
        val cap = playbackEngine.spatialCapability.value
        val suffix = if (isLynkTarget) " · 已套用 SAF 7.1.2 原声还原" else ""
        if (cap.isProbeCompleted) {
            pendingVehicleProbeId = null
            _uiState.update {
                it.copy(
                    selectedSpeakerTestLayout = cap.maxDiscreteLayout,
                    speakerTestStatus = "已切换车型：${cap.effectiveVehicle.title} · 最高 ${cap.maxDiscreteLayout.shortLabel}$suffix",
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    speakerTestStatus = "正在探测「${cap.effectiveVehicle.title}」座舱声道能力…",
                )
            }
        }
        if (isLynkTarget) {
            showFavoriteToast("已切换 ${cap.effectiveVehicle.title} · 自动套用 SAF 7.1.2 原声还原")
        }
    }

    fun refreshSpatialCapability() {
        _uiState.update { it.copy(speakerTestStatus = "正在后台探测车机多声道硬件能力…") }
        playbackEngine.refreshSpatialCapabilityAsync { cap ->
            _uiState.update {
                it.copy(
                    selectedSpeakerTestLayout = cap.maxDiscreteLayout,
                    speakerTestStatus = "探测完成：${cap.effectiveVehicle.title} · 最高 ${cap.maxDiscreteLayout.label}",
                )
            }
        }
    }

    fun selectSpeakerTestLayout(layout: SpatialLayout) {
        stopSpeakerTest()
        _uiState.update { it.copy(selectedSpeakerTestLayout = layout, speakerTestStatus = "") }
    }

    fun testSingleSpeaker(layout: SpatialLayout, speakerIndex: Int) {
        stopSpeakerTest()
        val wasPlaying = playbackState.value.isPlaying
        if (wasPlaying) {
            playbackEngine.pause()
        }
        val speaker = layout.speakers.getOrNull(speakerIndex) ?: return
        val cap = spatialCapability.value
        speakerTestJob = viewModelScope.launch {
            if (wasPlaying) delay(80L)
            _uiState.update {
                it.copy(
                    activeTestingSpeaker = speaker,
                    isSweepingSpeakers = false,
                    speakerTestStatus = "正在测试：${layout.shortLabel} · ${speaker.label}(${speaker.code})…",
                )
            }
            val res = ChannelTestPlayer.playSingleChannel(
                context = app,
                layout = layout,
                speakerIndex = speakerIndex,
                capability = cap,
            )
            _uiState.update {
                it.copy(
                    activeTestingSpeaker = null,
                    speakerTestStatus = res.fold(
                        onSuccess = { msg -> msg },
                        onFailure = { err -> "测试失败：${err.message}" },
                    ),
                )
            }
        }
    }

    fun toggleCabinSweep(layout: SpatialLayout) {
        if (_uiState.value.isSweepingSpeakers) {
            stopSpeakerTest()
            _uiState.update { it.copy(speakerTestStatus = "已停止全车扬声器轮巡") }
            return
        }
        stopSpeakerTest()
        val wasPlaying = playbackState.value.isPlaying
        if (wasPlaying) {
            playbackEngine.pause()
        }
        val cap = spatialCapability.value
        speakerTestJob = viewModelScope.launch {
            if (wasPlaying) delay(80L)
            _uiState.update {
                it.copy(
                    isSweepingSpeakers = true,
                    speakerTestStatus = "开始 ${layout.label} 全车扬声器逐声道轮巡…",
                )
            }
            var hadError = false
            var lastMsg = ""
            for (idx in layout.speakers.indices) {
                val sp = layout.speakers[idx]
                _uiState.update {
                    it.copy(
                        activeTestingSpeaker = sp,
                        speakerTestStatus = "轮巡 (${idx + 1}/${layout.speakers.size})：${sp.label} (${sp.code})",
                    )
                }
                val res = ChannelTestPlayer.playSingleChannel(
                    context = app,
                    layout = layout,
                    speakerIndex = idx,
                    capability = cap,
                    durationMs = 820,
                )
                if (res.isFailure) {
                    hadError = true
                    _uiState.update {
                        it.copy(
                            isSweepingSpeakers = false,
                            activeTestingSpeaker = null,
                            speakerTestStatus = "轮巡中断：${res.exceptionOrNull()?.message}",
                        )
                    }
                    break
                }
                lastMsg = res.getOrDefault("")
                delay(140L)
            }
            if (!hadError) {
                val routeWarning = if (lastMsg.startsWith("⚠")) " · $lastMsg" else ""
                _uiState.update {
                    it.copy(
                        isSweepingSpeakers = false,
                        activeTestingSpeaker = null,
                        speakerTestStatus = "${layout.label} 全车 ${layout.speakers.size} 声道轮巡测试完成$routeWarning",
                    )
                }
            }
        }
    }

    private fun stopSpeakerTest() {
        speakerTestJob?.cancel()
        speakerTestJob = null
        _uiState.update { it.copy(activeTestingSpeaker = null, isSweepingSpeakers = false) }
    }

    // ---- Protocol Diagnostics --------------------------------------------------

    fun runDiagnostics() {
        if (_uiState.value.isRunningDiagnostics) return
        _uiState.update { it.copy(isRunningDiagnostics = true) }
        viewModelScope.launch {
            val report = withContext(Dispatchers.IO) { repository.runDiagnostics() }
            _uiState.update { it.copy(diagnostics = report, isRunningDiagnostics = false) }
        }
    }

    // ---- Playback Controls & UI Overlays ---------------------------------------

    fun playFromList(songs: List<Song>, index: Int) {
        playbackEngine.playQueue(songs, index, shuffle = false)
    }

    fun playShuffledFromList(songs: List<Song>) {
        if (songs.isEmpty()) return
        playbackEngine.playQueue(songs, 0, shuffle = true)
        showFavoriteToast("已随机播放共 ${songs.size} 首")
    }

    fun enqueuePlayNext(song: Song) {
        val msg = playbackEngine.enqueuePlayNext(song)
        showFavoriteToast(msg)
    }

    fun removeFromQueue(index: Int) {
        if (playbackState.value.isCarPlaySource && !_uiState.value.showQueuePanel) {
            showFavoriteToast("CarPlay 队列由 iPhone 端管理")
            return
        }
        playbackEngine.removeFromQueue(index)
    }

    fun selectStageQueueIndex(index: Int) {
        if (playbackState.value.isCarPlaySource) {
            showFavoriteToast("当前由 CarPlay 播放，点击「切回 QQ 音乐」可恢复本地歌单")
            return
        }
        playbackEngine.playIndex(index)
    }

    fun notifyToast(message: String) {
        showFavoriteToast(message)
    }

    fun toggleFullScreenLyric() {
        _uiState.update { it.copy(fullScreenLyricMode = !it.fullScreenLyricMode, showQueuePanel = false) }
    }

    fun toggleQueuePanel() {
        _uiState.update { it.copy(showQueuePanel = !it.showQueuePanel, fullScreenLyricMode = false) }
    }

    /** 按需加载当前曲目的相似推荐曲目（全屏「相似歌曲」Tab 专用，同曲不重复请求）。 */
    fun loadSimilarSongsFor(song: Song, force: Boolean = false) {
        if (song.isCarPlayVirtual) {
            _uiState.update {
                it.copy(
                    similarSongsForMid = song.mid,
                    similarSongs = emptyList(),
                    isLoadingSimilarSongs = false,
                    similarSongsError = "CarPlay 音源暂不支持 QQ 音乐相似推荐",
                )
            }
            return
        }
        val cur = _uiState.value
        if (!force && cur.similarSongsForMid == song.mid && (cur.similarSongs.isNotEmpty() || cur.isLoadingSimilarSongs)) {
            return
        }
        similarSongsJob?.cancel()
        _uiState.update {
            it.copy(
                similarSongsForMid = song.mid,
                similarSongs = if (cur.similarSongsForMid == song.mid) cur.similarSongs else emptyList(),
                isLoadingSimilarSongs = true,
                similarSongsError = "",
            )
        }
        similarSongsJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { repository.getSimilarSongs(song, amount = 20) } }
            if (!isActive || _uiState.value.similarSongsForMid != song.mid) return@launch
            res.onSuccess { list ->
                _uiState.update {
                    it.copy(
                        similarSongs = list,
                        isLoadingSimilarSongs = false,
                        similarSongsError = if (list.isEmpty()) "暂未找到相似歌曲" else "",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingSimilarSongs = false,
                        similarSongsError = "加载相似歌曲失败：${err.message}",
                    )
                }
            }
        }
    }

    /** 按需加载当前曲目的热门评论（全屏「评论」Tab 专用，同曲不重复请求）。 */
    fun loadCommentsFor(song: Song, force: Boolean = false) {
        if (song.isCarPlayVirtual) {
            _uiState.update {
                it.copy(
                    commentsForMid = song.mid,
                    songComments = emptyList(),
                    isLoadingComments = false,
                    commentsError = "CarPlay 音源暂不支持查看 QQ 音乐热评",
                )
            }
            return
        }
        val cur = _uiState.value
        if (!force && cur.commentsForMid == song.mid && (cur.songComments.isNotEmpty() || cur.isLoadingComments)) {
            return
        }
        commentsJob?.cancel()
        _uiState.update {
            it.copy(
                commentsForMid = song.mid,
                songComments = if (cur.commentsForMid == song.mid) cur.songComments else emptyList(),
                isLoadingComments = true,
                commentsError = "",
            )
        }
        commentsJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { repository.getSongComments(song, pageSize = 25) } }
            if (!isActive || _uiState.value.commentsForMid != song.mid) return@launch
            res.onSuccess { list ->
                _uiState.update {
                    it.copy(
                        songComments = list,
                        isLoadingComments = false,
                        commentsError = if (list.isEmpty()) "暂无精彩热评" else "",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingComments = false,
                        commentsError = "加载评论失败：${err.message}",
                    )
                }
            }
        }
    }

    // ---- Online OTA Update (Cloudflare R2 + Preferred Edge Gateway) ------------

    fun checkForUpdate(silent: Boolean = false) {
        if (_uiState.value.isCheckingUpdate || _uiState.value.isDownloadingUpdate) return
        updateCheckJob?.cancel()
        _uiState.update {
            it.copy(
                isCheckingUpdate = true,
                updateFeedback = if (silent) it.updateFeedback else "正在检查最新版本…",
            )
        }
        updateCheckJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { AppUpdater.fetchLatestManifest() }
            res.onSuccess { manifest ->
                val hasNew = manifest.versionCode > BuildConfig.VERSION_CODE
                if (hasNew) {
                    val matchedPatch = withContext(Dispatchers.IO) {
                        AppUpdater.findMatchingPatch(app, manifest)
                    }
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            availableUpdate = manifest,
                            matchedUpdatePatch = matchedPatch,
                            showUpdateDialog = !silent,
                            updateFeedback = "发现新版本 v${manifest.versionName.removePrefix("v")}",
                        )
                    }
                    if (!silent) {
                        showFavoriteToast("发现新版本 v${manifest.versionName.removePrefix("v")}")
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            availableUpdate = null,
                            matchedUpdatePatch = null,
                            updateFeedback = if (silent) "" else "当前已是最新版本 v${BuildConfig.VERSION_NAME}",
                        )
                    }
                    if (!silent) {
                        showFavoriteToast("当前已是最新版本 v${BuildConfig.VERSION_NAME}")
                    }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCheckingUpdate = false,
                        updateFeedback = if (silent) "" else "检查更新失败：${err.message}",
                    )
                }
                if (!silent) {
                    showFavoriteToast("检查更新失败：${err.message}", durationMs = 3400L)
                }
            }
        }
    }

    fun openUpdateDialog() {
        if (_uiState.value.availableUpdate != null) {
            _uiState.update { it.copy(showUpdateDialog = true) }
        } else {
            checkForUpdate(silent = false)
        }
    }

    fun dismissUpdateDialog() {
        _uiState.update { it.copy(showUpdateDialog = false) }
    }

    fun startUpdateDownload() {
        val manifest = _uiState.value.availableUpdate ?: return
        if (_uiState.value.isDownloadingUpdate || _uiState.value.isInstallingUpdate) return
        val matchedPatch = _uiState.value.matchedUpdatePatch
        val initialTotal = matchedPatch?.patchSizeBytes?.takeIf { it > 0L } ?: manifest.sizeBytes
        updateDownloadJob?.cancel()
        val initStage = if (matchedPatch != null) "正在准备增量补丁下载…" else "正在下载安装包…"
        _otaProgress.value = OtaDownloadProgressState(
            progress = 0f,
            downloadedBytes = 0L,
            totalBytes = initialTotal,
            transferStage = initStage,
        )
        _uiState.update {
            it.copy(
                isDownloadingUpdate = true,
                isInstallingUpdate = false,
                updateDownloadedApkPath = "",
                updateSavedDownloadLabel = "",
                updateFeedback = if (matchedPatch != null) "正在准备增量更新…" else "正在下载安装包…",
            )
        }
        updateDownloadJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                AppUpdater.downloadAndVerifyApk(
                    context = app,
                    manifest = manifest,
                    onProgress = { dl, total, frac ->
                        _otaProgress.update { prev ->
                            prev.copy(
                                progress = frac.coerceIn(0f, 1f),
                                downloadedBytes = dl,
                                totalBytes = total,
                            )
                        }
                    },
                    onStatus = { stage ->
                        _otaProgress.update { prev -> prev.copy(transferStage = stage) }
                        _uiState.update { it.copy(updateFeedback = stage) }
                    },
                )
            }
            res.onSuccess { result ->
                val targets = withContext(Dispatchers.IO) {
                    AppUpdater.discoverInstallerTargets(app, result.apkFile)
                }
                val doneMsg = when {
                    result.reusedCache ->
                        "已复用本地已校验安装包，请选择下方安装方式（领克车机推荐 ADB 安装）"
                    result.usedIncrementalPatch -> {
                        val dlTxt = AppUpdater.formatByteSize(result.downloadedBytes)
                        val savedTxt = AppUpdater.formatByteSize(result.savedBytes)
                        val detail = if (savedTxt.isNotBlank()) "仅下载 $dlTxt，省 $savedTxt" else "仅下载 $dlTxt"
                        "增量合并并校验通过（$detail），请选择下方安装方式"
                    }
                    else ->
                        "下载并校验通过，请选择下方安装方式（领克车机推荐 ADB 安装）"
                }
                _otaProgress.update { it.copy(progress = 1f, transferStage = "") }
                _uiState.update {
                    it.copy(
                        isDownloadingUpdate = false,
                        updateDownloadedApkPath = result.apkFile.absolutePath,
                        updateInstallerTargets = targets,
                        updateFeedback = doneMsg,
                    )
                }
                // 参照吉听：后台静默另存一份到公共 Download 目录，不影响立即安装
                saveUpdateToDownloads(silent = true)
            }.onFailure { err ->
                _otaProgress.update { it.copy(transferStage = "") }
                _uiState.update {
                    it.copy(
                        isDownloadingUpdate = false,
                        updateFeedback = "下载失败：${err.message}",
                    )
                }
                showFavoriteToast("下载失败：${err.message}", durationMs = 3800L)
            }
        }
    }

    fun installUpdateViaAdb() {
        val path = _uiState.value.updateDownloadedApkPath
        if (path.isBlank() || _uiState.value.isInstallingUpdate) return
        updateInstallJob?.cancel()
        _uiState.update {
            it.copy(
                isInstallingUpdate = true,
                updateFeedback = "正在连接本机 ADB（127.0.0.1:5555）安装…如屏幕弹出调试授权框请允许",
            )
        }
        updateInstallJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                AppUpdater.installViaLocalAdb(app, java.io.File(path))
            }
            res.onSuccess { msg ->
                _uiState.update {
                    it.copy(
                        isInstallingUpdate = false,
                        updateFeedback = msg,
                    )
                }
                showFavoriteToast(msg, durationMs = 4000L)
            }.onFailure { err ->
                val msg = err.message ?: "ADB 安装失败，请改用其他安装方式"
                _uiState.update {
                    it.copy(
                        isInstallingUpdate = false,
                        updateFeedback = msg,
                    )
                }
                showFavoriteToast(msg, durationMs = 4500L)
            }
        }
    }

    fun installUpdateViaTarget(target: ApkInstallerTarget?) {
        val path = _uiState.value.updateDownloadedApkPath
        if (path.isBlank() || _uiState.value.isInstallingUpdate) return
        val savedName = _uiState.value.updateSavedDownloadLabel
        val res = AppUpdater.launchInstallerTarget(
            context = app,
            apkFile = java.io.File(path),
            target = target,
            savedDownloadName = savedName,
        )
        res.onSuccess { msg ->
            _uiState.update { it.copy(updateFeedback = msg) }
            showFavoriteToast(msg, durationMs = 4200L)
        }.onFailure { err ->
            val msg = "调起安装器失败：${err.message}"
            _uiState.update { it.copy(updateFeedback = msg) }
            showFavoriteToast(msg, durationMs = 4200L)
        }
    }

    fun saveUpdateToDownloads(silent: Boolean = false) {
        val path = _uiState.value.updateDownloadedApkPath
        val manifest = _uiState.value.availableUpdate ?: return
        if (path.isBlank() || _uiState.value.isSavingUpdateToDownload) return
        updateSaveDownloadJob?.cancel()
        _uiState.update { it.copy(isSavingUpdateToDownload = true) }
        updateSaveDownloadJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                AppUpdater.saveApkToPublicDownloads(app, java.io.File(path), manifest.versionName)
            }
            res.onSuccess { label ->
                _uiState.update {
                    it.copy(
                        isSavingUpdateToDownload = false,
                        updateSavedDownloadLabel = label,
                    )
                }
                if (!silent) {
                    showFavoriteToast("已保存至 $label，可前往文件管理器手动覆盖安装", durationMs = 4000L)
                }
            }.onFailure { err ->
                _uiState.update { it.copy(isSavingUpdateToDownload = false) }
                if (!silent) {
                    showFavoriteToast("保存到 Download 失败：${err.message}", durationMs = 3800L)
                }
            }
        }
    }

    // ---- 实时性能看板悬浮窗控制 -------------------------------------------------

    private var lastAttachedPerfWindow: java.lang.ref.WeakReference<Window>? = null

    fun attachPerfWindow(window: Window?) {
        if (window != null) {
            lastAttachedPerfWindow = java.lang.ref.WeakReference(window)
            perfMonitor.attachWindow(window)
        } else {
            detachPerfWindow(lastAttachedPerfWindow?.get())
        }
    }

    fun detachPerfWindow(window: Window?) {
        if (window != null && lastAttachedPerfWindow?.get() === window) {
            lastAttachedPerfWindow = null
        }
        perfMonitor.detachWindow(window)
    }

    fun setPerfSettingsVisible(visible: Boolean) {
        perfMonitor.setSettingsVisible(visible, this)
    }

    fun setPerfOverlayVisible(visible: Boolean) {
        uiPrefs.edit().putBoolean("perf_overlay_enabled", visible).apply()
        perfMonitor.setOverlayVisible(visible)
        _uiState.update { it.copy(showPerfOverlay = visible) }
    }

    fun setPerfOverlayMini(mini: Boolean) {
        uiPrefs.edit().putBoolean("perf_overlay_mini", mini).apply()
        perfMonitor.setOverlayMini(mini)
        _uiState.update { it.copy(perfOverlayMini = mini) }
    }

    fun togglePerfOverlayMini() {
        setPerfOverlayMini(!_uiState.value.perfOverlayMini)
    }

    fun resetPerfOverlayPosition() {
        _uiState.update { it.copy(perfOverlayResetNonce = it.perfOverlayResetNonce + 1) }
    }

    fun resetPerfPeaks() {
        perfMonitor.resetPeaks()
    }

    fun setNowPlayingTheme(theme: NowPlayingTheme) {
        if (_uiState.value.nowPlayingTheme == theme) return
        val prefKey = if (_uiState.value.homeLayoutMode == HomeLayoutMode.SODA_IMMERSIVE) {
            "soda_now_playing_theme"
        } else {
            "now_playing_theme"
        }
        uiPrefs.edit().putString(prefKey, theme.id).apply()
        _uiState.update { it.copy(nowPlayingTheme = theme) }
        showFavoriteToast("已切换播放页皮肤：${theme.title}", durationMs = 2000L)
    }

    fun setAppVisualTheme(theme: AppVisualTheme) {
        if (_uiState.value.appVisualTheme == theme) return
        uiPrefs.edit().putString("app_visual_theme", theme.id).apply()
        _uiState.update { it.copy(appVisualTheme = theme) }
        showFavoriteToast("已切换界面材质：${theme.title}", durationMs = 2000L)
    }

    fun setAppColorMode(mode: AppColorMode) {
        if (_uiState.value.appColorMode == mode) return
        uiPrefs.edit().putString("app_color_mode", mode.id).apply()
        _uiState.update { it.copy(appColorMode = mode) }
        showFavoriteToast("已切换外观模式：${mode.title}", durationMs = 2000L)
    }

    fun setHomeLayoutMode(mode: HomeLayoutMode) {
        if (_uiState.value.homeLayoutMode == mode) return
        uiPrefs.edit().putString("home_layout_mode", mode.id).apply()
        val restoredSkin = if (mode == HomeLayoutMode.SODA_IMMERSIVE) {
            uiPrefs.getString("soda_now_playing_theme", null)
                ?.let(NowPlayingTheme::fromId)
                ?: NowPlayingTheme.SODA_CLEAN
        } else {
            NowPlayingTheme.fromId(uiPrefs.getString("now_playing_theme", null))
        }
        _uiState.update {
            it.copy(
                homeLayoutMode = mode,
                nowPlayingTheme = restoredSkin,
                fullScreenLyricMode = if (mode == HomeLayoutMode.SODA_IMMERSIVE) false else it.fullScreenLyricMode,
                sodaDrawerExpanded = false,
            )
        }
        showFavoriteToast("已切换主页模式：${mode.title}", durationMs = 2000L)
    }

    fun setAutoPlayOnLaunch(enabled: Boolean) {
        if (_uiState.value.autoPlayOnLaunch == enabled) return
        uiPrefs.edit().putBoolean("auto_play_on_launch", enabled).apply()
        _uiState.update { it.copy(autoPlayOnLaunch = enabled) }
        showFavoriteToast(if (enabled) "已开启启动自动播放音乐" else "已关闭启动自动播放音乐", durationMs = 1800L)
    }

    fun setSheetDismissThresholdPct(pct: Int) {
        val clamped = SheetPullDismissConfig.clampPct(pct)
        if (_uiState.value.sheetDismissThresholdPct == clamped) return
        uiPrefs.edit().putInt(SheetPullDismissConfig.PREF_KEY, clamped).apply()
        _uiState.update { it.copy(sheetDismissThresholdPct = clamped) }
    }

    fun openSodaDrawer(tab: CarTab? = null) {
        if (tab != null) {
            selectTab(tab)
            _uiState.update { it.copy(sodaDrawerExpanded = true) }
        } else {
            _uiState.update { it.copy(sodaDrawerExpanded = true) }
        }
    }

    fun closeSodaDrawer() {
        _uiState.update { it.copy(sodaDrawerExpanded = false) }
    }

    /** 桌面悬浮音乐浮层收起或切三栏模式时，统一清理内部残留的业务压屏窗、队列与临时原声对比试听。 */
    fun clearOverlaySheetsForHostCollapse() {
        artistDialogJob?.cancel()
        albumDialogJob?.cancel()
        publicPlaylistJob?.cancel()
        entryCardJob?.cancel()
        playbackEngine.setSpatialBypassAudition(false)
        playbackEngine.setEqBypassAudition(false)
        _uiState.update { cur ->
            if (cur.bottomSheetOrder.isEmpty() && !cur.showQueuePanel && !cur.showQualityPicker) {
                cur
            } else {
                clearAllBottomSheets(cur).copy(showQualityPicker = false)
            }
        }
    }

    private fun scheduleLaunchAutoPlay() {
        viewModelScope.launch {
            // 错开冷启首帧 Displayed 关键渲染窗口，避免 MediaCodec/ExoPlayer 线程抢占首帧大核
            delay(450L)
            if (handledLaunchAutoPlay || !_uiState.value.autoPlayOnLaunch) return@launch
            val pb = playbackEngine.state.value
            if (pb.isPlaying || pb.isLoading) {
                handledLaunchAutoPlay = true
                return@launch
            }
            if (pb.currentSong != null) {
                handledLaunchAutoPlay = true
                playbackEngine.play()
                return@launch
            }
            // 全新安装或历史队列为空：最多等待 8 秒，拉到首批曲目后自动起播第一首
            val deadlineMs = System.currentTimeMillis() + 8_000L
            while (!handledLaunchAutoPlay && _uiState.value.autoPlayOnLaunch && System.currentTimeMillis() < deadlineMs) {
                val curPb = playbackEngine.state.value
                if (curPb.isPlaying || curPb.isLoading || curPb.currentSong != null) {
                    handledLaunchAutoPlay = true
                    if (!curPb.isPlaying && !curPb.isLoading && curPb.currentSong != null) {
                        playbackEngine.play()
                    }
                    return@launch
                }
                val s = _uiState.value
                when {
                    s.guessSongs.isNotEmpty() -> {
                        handledLaunchAutoPlay = true
                        playGuessRadio(0)
                        return@launch
                    }
                    s.daily30Songs.isNotEmpty() -> {
                        handledLaunchAutoPlay = true
                        playFromList(s.daily30Songs, 0)
                        return@launch
                    }
                    s.forYouSongs.isNotEmpty() -> {
                        handledLaunchAutoPlay = true
                        playFromList(s.forYouSongs, 0)
                        return@launch
                    }
                    s.chartSongs.isNotEmpty() -> {
                        handledLaunchAutoPlay = true
                        playFromList(s.chartSongs, 0)
                        return@launch
                    }
                }
                delay(260L)
            }
        }
    }

    fun setNowPlayingDisplayMode(mode: NowPlayingDisplayMode) {
        if (_uiState.value.nowPlayingDisplayMode == mode) return
        uiPrefs.edit().putString("now_playing_display_mode", mode.id).apply()
        _uiState.update { it.copy(nowPlayingDisplayMode = mode) }
    }

    fun setNowPlayingLyricBlur(enabled: Boolean) {
        if (_uiState.value.nowPlayingLyricBlur == enabled) return
        uiPrefs.edit().putBoolean("now_playing_lyric_blur", enabled).apply()
        _uiState.update { it.copy(nowPlayingLyricBlur = enabled) }
    }

    fun setVerticalSwipeTrackEnabled(enabled: Boolean) {
        if (_uiState.value.verticalSwipeTrackEnabled == enabled) return
        uiPrefs.edit().putBoolean("player_home_vertical_swipe_track", enabled).apply()
        _uiState.update { it.copy(verticalSwipeTrackEnabled = enabled) }
    }

    // ---- 存储与缓存统计 / 上限调整 / 安全清理 ----------------------------------

    fun refreshStorageCacheStats() {
        viewModelScope.launch {
            _uiState.update { it.copy(cacheStats = it.cacheStats.copy(isScanning = true)) }
            val stats = withContext(Dispatchers.IO) { measureStorageCacheStats() }
            _uiState.update { it.copy(cacheStats = stats) }
        }
    }

    fun setAudioCacheLimitMb(limitMb: Int) {
        val clamped = limitMb.coerceIn(100, 2048)
        if (sessionStore.current.audioCacheLimitMb == clamped) return
        sessionStore.setAudioCacheLimitMb(clamped)
        viewModelScope.launch {
            val stats = withContext(Dispatchers.IO) {
                playbackEngine.updateAudioCacheLimitMb(clamped)
                measureStorageCacheStats()
            }
            _uiState.update { it.copy(cacheStats = stats) }
            showFavoriteToast("音频缓存上限已设为 ${formatLimitLabel(clamped)}（已实时生效）")
        }
    }

    @OptIn(ExperimentalCoilApi::class)
    fun setImageCacheLimitMb(limitMb: Int) {
        val clamped = limitMb.coerceIn(60, 512)
        if (sessionStore.current.imageCacheLimitMb == clamped) return
        sessionStore.setImageCacheLimitMb(clamped)
        viewModelScope.launch {
            var pruned = false
            val stats = withContext(Dispatchers.IO) {
                val curImageDisk = computeDirSize(File(app.cacheDir, "image_disk_cache"))
                val targetBytes = clamped.toLong() * 1024L * 1024L
                if (curImageDisk > targetBytes) {
                    runCatching { app.imageLoader.diskCache?.clear() }
                    pruned = true
                }
                measureStorageCacheStats()
            }
            _uiState.update { it.copy(cacheStats = stats) }
            val msg = if (pruned) {
                "封面缓存上限已设为 ${formatLimitLabel(clamped)}，并已清理超额旧图"
            } else {
                "封面缓存上限已设为 ${formatLimitLabel(clamped)}（下次冷启按新上限约束）"
            }
            showFavoriteToast(msg)
        }
    }

    fun clearAudioCache() {
        if (_uiState.value.cacheStats.isClearing) return
        viewModelScope.launch {
            _uiState.update { it.copy(cacheStats = it.cacheStats.copy(isClearing = true)) }
            val (freed, stats) = withContext(Dispatchers.IO) {
                val f = playbackEngine.clearAudioCacheSuspending()
                f to measureStorageCacheStats()
            }
            _uiState.update { it.copy(cacheStats = stats) }
            showFavoriteToast("已清理音频缓存，释放 ${formatByteDisplay(freed)}")
        }
    }

    @OptIn(ExperimentalCoilApi::class)
    fun clearImageCache() {
        if (_uiState.value.cacheStats.isClearing) return
        viewModelScope.launch {
            _uiState.update { it.copy(cacheStats = it.cacheStats.copy(isClearing = true)) }
            val (freed, stats) = withContext(Dispatchers.IO) {
                val before = computeDirSize(File(app.cacheDir, "image_disk_cache"))
                AppMemoryCacheRegistry.clearImageCaches()
                runCatching { app.imageLoader.memoryCache?.clear() }
                runCatching { app.imageLoader.diskCache?.clear() }
                val after = computeDirSize(File(app.cacheDir, "image_disk_cache"))
                (before - after).coerceAtLeast(0L) to measureStorageCacheStats()
            }
            _uiState.update { it.copy(cacheStats = stats) }
            showFavoriteToast("已清理封面图片缓存，释放 ${formatByteDisplay(freed)}")
        }
    }

    fun clearUpdateAndTempCache() {
        if (_uiState.value.cacheStats.isClearing) return
        if (_uiState.value.isDownloadingUpdate) {
            showFavoriteToast("正在下载更新包，请稍后再清理")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(cacheStats = it.cacheStats.copy(isClearing = true)) }
            val (freed, stats) = withContext(Dispatchers.IO) {
                val f = clearUpdateAndOtherCacheFiles()
                f to measureStorageCacheStats()
            }
            _uiState.update {
                it.copy(
                    cacheStats = stats,
                    updateDownloadedApkPath = "",
                )
            }
            showFavoriteToast("已清理安装包与临时缓存，释放 ${formatByteDisplay(freed)}")
        }
    }

    @OptIn(ExperimentalCoilApi::class)
    fun clearAllCaches() {
        if (_uiState.value.cacheStats.isClearing) return
        viewModelScope.launch {
            _uiState.update { it.copy(cacheStats = it.cacheStats.copy(isClearing = true)) }
            val isDownloading = _uiState.value.isDownloadingUpdate
            val (totalFreed, stats) = withContext(Dispatchers.IO) {
                val beforeTotal = measureStorageCacheStats().totalDiskBytes
                playbackEngine.clearAudioCache()
                AppMemoryCacheRegistry.clearAll()
                homeFeedCache.clear()
                runCatching { app.imageLoader.memoryCache?.clear() }
                runCatching { app.imageLoader.diskCache?.clear() }
                if (!isDownloading) {
                    clearUpdateAndOtherCacheFiles()
                }
                repository.clearReplacementCache()
                val afterStats = measureStorageCacheStats()
                (beforeTotal - afterStats.totalDiskBytes).coerceAtLeast(0L) to afterStats
            }
            _uiState.update {
                it.copy(
                    cacheStats = stats,
                    updateDownloadedApkPath = if (!isDownloading) "" else it.updateDownloadedApkPath,
                )
            }
            showFavoriteToast("已清空应用缓存，共释放 ${formatByteDisplay(totalFreed)}（账号与设置均已保留）")
        }
    }

    private fun measureStorageCacheStats(): StorageCacheStats {
        val cacheRoot = app.cacheDir
        val audioDir = File(cacheRoot, "audio_stream_cache")
        val imageDir = File(cacheRoot, "image_disk_cache")
        val updateDir = File(cacheRoot, "apk_updates")

        val audioBytes = playbackEngine.getAudioCacheSizeBytes()
        val imageDiskBytes = computeDirSize(imageDir)
        val imageMemBytes = runCatching { app.imageLoader.memoryCache?.size?.toLong() ?: 0L }.getOrDefault(0L)
        val updateBytes = computeDirSize(updateDir)

        val knownNames = setOf(audioDir.name, imageDir.name, updateDir.name)
        var otherBytes = 0L
        cacheRoot.listFiles()?.forEach { child ->
            if (child.name !in knownNames) {
                otherBytes += computeDirSize(child)
            }
        }
        val cur = sessionStore.current
        return StorageCacheStats(
            audioBytes = audioBytes,
            audioLimitBytes = cur.audioCacheLimitMb.toLong() * 1024L * 1024L,
            imageDiskBytes = imageDiskBytes,
            imageLimitBytes = cur.imageCacheLimitMb.toLong() * 1024L * 1024L,
            imageMemBytes = imageMemBytes,
            updateBytes = updateBytes,
            otherCacheBytes = otherBytes,
            isScanning = false,
            isClearing = false,
        )
    }

    private fun clearUpdateAndOtherCacheFiles(): Long {
        val cacheRoot = app.cacheDir
        val updateDir = File(cacheRoot, "apk_updates")
        val knownProtected = setOf("audio_stream_cache", "image_disk_cache")
        var before = computeDirSize(updateDir)
        cacheRoot.listFiles()?.forEach { child ->
            if (child.name !in knownProtected && child.name != updateDir.name) {
                before += computeDirSize(child)
            }
        }
        if (updateDir.exists()) {
            runCatching { updateDir.listFiles()?.forEach { it.deleteRecursively() } }
        }
        cacheRoot.listFiles()?.forEach { child ->
            if (child.name !in knownProtected && child.name != updateDir.name) {
                runCatching { child.deleteRecursively() }
            }
        }
        var after = computeDirSize(updateDir)
        cacheRoot.listFiles()?.forEach { child ->
            if (child.name !in knownProtected && child.name != updateDir.name) {
                after += computeDirSize(child)
            }
        }
        return (before - after).coerceAtLeast(0L)
    }

    private fun computeDirSize(file: File): Long = FormatUtils.computeDirectoryBytes(file)

    private fun formatLimitLabel(limitMb: Int): String =
        if (limitMb >= 1024 && limitMb % 1024 == 0) "${limitMb / 1024} GB" else "$limitMb MB"

    private fun formatByteDisplay(bytes: Long): String = FormatUtils.formatByteSize(bytes)

    override fun onCleared() {
        uiPrefs.unregisterOnSharedPreferenceChangeListener(uiPrefsListener)
        stopQrPolling()
        stopSpeakerTest()
        // perfMonitor 为进程级单例（跨 Activity 共享），此处仅按自身身份安全解绑，绝不误杀其他前台 Activity
        detachPerfWindow(lastAttachedPerfWindow?.get())
        perfMonitor.setSettingsVisible(false, this)
        super.onCleared()
    }
}
