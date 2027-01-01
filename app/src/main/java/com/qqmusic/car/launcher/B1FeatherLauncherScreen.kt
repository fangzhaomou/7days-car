package com.qqmusic.car.launcher

import android.content.Context
import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SpaceDashboard
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription as semanticsContentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qqmusic.car.R
import com.qqmusic.car.carplay.EmbeddedCarPlayManager
import com.qqmusic.car.carplay.audio.NaviAudioRoute
import com.qqmusic.car.carplay.ui.EmbeddedCarPlayConnectedCornerChip
import com.qqmusic.car.carplay.ui.EmbeddedCarPlayDeviceControlPanel
import com.qqmusic.car.carplay.ui.EmbeddedCarPlayFloatingControlBar
import com.qqmusic.car.carplay.ui.EmbeddedCarPlayReadyBanner
import com.qqmusic.car.carplay.ui.EmbeddedCarPlaySettingsNav
import com.qqmusic.car.carplay.ui.EmbeddedCarPlayVideoCanvas
import com.qqmusic.car.carplay.ui.EmbeddedCarPlayWaitingStage
import com.qqmusic.car.data.SessionState
import com.qqmusic.car.navi.ActivityViewHostHandle
import com.qqmusic.car.navi.CarPlayConnectionMonitor
import com.qqmusic.car.navi.CarPlayConnectionState
import com.qqmusic.car.navi.FlymeNaviBridge
import com.qqmusic.car.navi.RootMapSession
import com.qqmusic.car.ui.AppColorMode
import com.qqmusic.car.ui.AppVisualTheme
import com.qqmusic.car.ui.CarColors
import com.qqmusic.car.ui.CarCoverImage
import com.qqmusic.car.ui.CarMotion
import com.qqmusic.car.ui.CarMusicRoot
import com.qqmusic.car.ui.CarMusicViewModel
import com.qqmusic.car.ui.CarPerfFloatingOverlay
import com.qqmusic.car.ui.CarTab
import com.qqmusic.car.ui.DesktopFixedDarkColor
import com.qqmusic.car.ui.DesktopFixedLightColor
import com.qqmusic.car.ui.HomeLayoutMode
import com.qqmusic.car.ui.LiveAudioBars
import com.qqmusic.car.ui.LocalAppThemeSpec
import com.qqmusic.car.ui.LocalEdgeToEdgeSheetInsets
import com.qqmusic.car.ui.LocalSheetDismissThresholdPct
import com.qqmusic.car.ui.LocalStageBackgroundOverride
import com.qqmusic.car.ui.LocalSuppressInnerBackHandler
import com.qqmusic.car.ui.SheetPullDismissConfig
import com.qqmusic.car.ui.StageBackgroundOverride
import com.qqmusic.car.ui.LocalCarAdaptiveDensity
import com.qqmusic.car.ui.NavRailIconItem
import com.qqmusic.car.ui.appThemeSpecFor
import com.qqmusic.car.ui.buildPerfAudioSummary
import com.qqmusic.car.ui.findActivityWindow
import com.qqmusic.car.ui.tactileClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 车机桌面自适应窗口档位：
 * - [LARGE_WIDE]：大屏横屏（如 2560×1600）→ 左右三栏模式（36.5% 音乐 / 63.5% 地图或 CarPlay）；
 * - [MEDIUM_HORIZONTAL]：2/3 横偏方中屏（如 1700×1600）→ 左右三栏模式（40.5% 音乐 / 59.5% 地图或 CarPlay）；
 * - [MEDIUM_VERTICAL] / [COMPACT_SMALL]：竖分屏中屏（如 Pad 1/2 屏 1268×1600）与小屏（1/3 竖窗 / 手机竖屏）→
 *   **绝不切上下分屏**！底层地图始终 100% 全屏铺满，自动隐藏左侧音乐大栏与竖向侧边栏，
 *   改为「顶部悬浮极简音乐导航条（点任一入口以浮层打开对应页）+ 地图上方固定紧凑音频卡片」。
 */
internal enum class LauncherWindowTier {
    LARGE_WIDE,
    MEDIUM_HORIZONTAL,
    MEDIUM_VERTICAL,
    COMPACT_SMALL,
}

internal data class LauncherSplitGeometry(
    val tier: LauncherWindowTier,
    /** true = 竖中屏/小屏自动隐藏三栏与侧边栏，改用 100% 全屏地图 + 顶部极简导航条 + 悬浮音频卡片。 */
    val useCompactTopNavAndCard: Boolean,
    /** 左右三栏模式下左侧（侧栏+音乐）宽度占比。 */
    val musicPaneFraction: Float,
    /** 左右三栏模式下侧边栏逻辑宽度（dp）。 */
    val railWidthDp: Float,
    /** 弹出完整播放器浮层是否从底部宽幅弹出。 */
    val floatingSheetFromBottom: Boolean,
)

internal fun resolveLauncherWindowGeometry(
    widthPx: Int,
    heightPx: Int,
    nativeDensity: Float,
): LauncherSplitGeometry {
    val safeW = widthPx.coerceAtLeast(1)
    val safeH = heightPx.coerceAtLeast(1)
    val aspect = safeW.toFloat() / safeH.toFloat()
    val widthDp = safeW / nativeDensity.coerceAtLeast(1f)

    fun canHostThreeColumn(designW: Float, designH: Float, musicFraction: Float, railWidthDp: Float): Boolean {
        if (safeH < 320) return false
        val scaled = minOf(safeW / designW, safeH / designH).coerceIn(0.85f, 4.0f)
        val railPx = (railWidthDp * scaled).roundToInt().coerceAtLeast(48)
        val bounds = resolveThreeColumnPixelBounds(
            totalWidthPx = safeW,
            musicPaneFraction = musicFraction,
            railWidthPx = railPx,
            arrangement = LauncherSplitArrangement.MUSIC_LEFT_MAP_RIGHT,
        )
        // TaskOrganizer 与虚拟屏均要求有效地图槽位宽高 >= 320px，避免极窄三栏窗口导致地图永久无法启动
        return bounds.mapWidthPx >= 320 && bounds.musicWidthPx >= 200
    }

    return when {
        // 大屏横屏（领克 08 / Redmi Pad Pro 全屏横屏 2560×1600）
        aspect >= 1.22f && widthDp >= 720f && canHostThreeColumn(1280f, 720f, 0.365f, 56f) -> LauncherSplitGeometry(
            tier = LauncherWindowTier.LARGE_WIDE,
            useCompactTopNavAndCard = false,
            musicPaneFraction = 0.365f,
            railWidthDp = 56f,
            floatingSheetFromBottom = false,
        )
        // 横偏方中屏（如车机 2/3 分屏 1700×1600）
        aspect >= 0.95f && widthDp >= 520f && canHostThreeColumn(960f, 720f, 0.405f, 52f) -> LauncherSplitGeometry(
            tier = LauncherWindowTier.MEDIUM_HORIZONTAL,
            useCompactTopNavAndCard = false,
            musicPaneFraction = 0.405f,
            railWidthDp = 52f,
            floatingSheetFromBottom = false,
        )
        // 竖偏方中屏（如 Pad 1/2 分屏 1268×1600）或地图槽位不足 320px 的窄横窗：全屏地图 + 顶部极简导航条 + 悬浮音频卡片
        widthDp >= 500f || aspect >= 0.72f -> LauncherSplitGeometry(
            tier = LauncherWindowTier.MEDIUM_VERTICAL,
            useCompactTopNavAndCard = true,
            musicPaneFraction = 0.40f,
            railWidthDp = 52f,
            floatingSheetFromBottom = true,
        )
        // 1/3 小屏 / 手机竖屏：全屏地图 + 顶部极简导航条 + 悬浮音频卡片
        else -> LauncherSplitGeometry(
            tier = LauncherWindowTier.COMPACT_SMALL,
            useCompactTopNavAndCard = true,
            musicPaneFraction = 0.44f,
            railWidthDp = 48f,
            floatingSheetFromBottom = true,
        )
    }
}

internal data class LauncherThreeColumnBounds(
    val railWidthPx: Int,
    val musicStartPx: Int,
    val musicWidthPx: Int,
    val mapStartPx: Int,
    val mapWidthPx: Int,
)

/**
 * 计算三栏融合桌面像素级横向坐标：
 * - 最左侧窄应用切换栏（[railWidthPx]）始终固定贴主驾左侧不动；
 * - 地图 / 无线 CarPlay 宽度在左右互换前后恒定不变，确保 CarPlay 投屏比例与原车高德窗口零变形平滑平移；
 * - 音乐区域与地图/CarPlay 区域按 [arrangement] 精确对调，严丝合缝铺满整屏。
 */
internal fun resolveThreeColumnPixelBounds(
    totalWidthPx: Int,
    musicPaneFraction: Float,
    railWidthPx: Int,
    arrangement: LauncherSplitArrangement,
): LauncherThreeColumnBounds {
    val safeTotal = totalWidthPx.coerceAtLeast(1)
    val safeRail = railWidthPx.coerceIn(0, (safeTotal / 4).coerceAtLeast(1))
    val combinedLeftPx = (safeTotal * musicPaneFraction).roundToInt().coerceAtLeast(safeRail + 200)
    val mapWidthPx = (safeTotal - combinedLeftPx).coerceAtLeast(1)
    val musicWidthPx = (safeTotal - safeRail - mapWidthPx).coerceAtLeast(1)
    return when (arrangement) {
        LauncherSplitArrangement.MUSIC_LEFT_MAP_RIGHT -> LauncherThreeColumnBounds(
            railWidthPx = safeRail,
            musicStartPx = safeRail,
            musicWidthPx = musicWidthPx,
            mapStartPx = safeRail + musicWidthPx,
            mapWidthPx = mapWidthPx,
        )
        LauncherSplitArrangement.MAP_LEFT_MUSIC_RIGHT -> LauncherThreeColumnBounds(
            railWidthPx = safeRail,
            musicStartPx = safeRail + mapWidthPx,
            musicWidthPx = musicWidthPx,
            mapStartPx = safeRail,
            mapWidthPx = mapWidthPx,
        )
    }
}

/**
 * 桌面外壳窄状态切片：仅订阅桌面壳真正用到的低频字段，
 * 隔离 CarUiState 其余 100+ 字段（搜索、广场、评论、弹窗、加载态等），避免无关变化引发整棵桌面树重组。
 */
@Immutable
private data class LauncherChromeUiSlice(
    val appVisualTheme: AppVisualTheme,
    val appColorMode: AppColorMode,
    val favoriteSongMids: Set<String>,
    val activeTab: CarTab,
    val homeLayoutMode: HomeLayoutMode,
    val sodaDrawerExpanded: Boolean,
    val fullScreenLyricMode: Boolean,
    val hasUpdateBadge: Boolean,
    val showPerfOverlay: Boolean,
    val perfOverlayMini: Boolean,
    val perfOverlayResetNonce: Int,
    val sheetDismissThresholdPct: Int,
    val hasActiveBusinessOverlay: Boolean,
)

/**
 * 桌面外壳对内嵌无线 CarPlay 的极窄低频切片：
 * 彻底隔离视频 fps/totalFrames、导航日志追加、HUD 文本刷新等高频变化，杜绝导航期间触发整棵桌面树重组。
 */
@Immutable
private data class LauncherCarPlayChromeSlice(
    val configEnabled: Boolean = false,
    val autoConnectOnLauncherStart: Boolean = true,
    val environmentProbed: Boolean = false,
    val isConfiguredReady: Boolean = false,
    val isReadinessDetermined: Boolean = false,
    val isCarPlayConnected: Boolean = false,
    val connectedDeviceName: String = "",
    val headrestNaviActive: Boolean = false,
)

/**
 * 车机桌面三栏主画布（全尺寸适配 + 暗/亮双色风格）：
 * - 大屏与横中屏：统一采用 **一体化左右三栏模式**（最左侧导航栏含音乐入口与原生地图 / CarPlay 一键切换）；
 * - 竖中屏与小屏（极窄分屏兜底）：底层真实地图全屏显示，改用 **顶部紧凑音乐导航条 + 底部悬浮音频卡片**。
 */
private enum class LauncherFloatingSheetMode {
    PLAYER,
    EXPLORE_TAB,
}

@Composable
internal fun B1FeatherLauncherScreen(
    viewModel: CarMusicViewModel,
    isPreviewMode: Boolean,
    homeResetNonce: Int,
    onExitPreview: () -> Unit,
    isActivityVisible: Boolean = true,
    hasActiveGlobalModal: Boolean = false,
    touchInteractionNonceFlow: StateFlow<Int> = remember { MutableStateFlow(0) },
    launcherTaskId: Int = -1,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(context, lifecycleOwner) {
        val win = findActivityWindow(context)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            viewModel.attachPerfWindow(win)
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> viewModel.attachPerfWindow(win)
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> viewModel.detachPerfWindow(win)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.detachPerfWindow(win)
        }
    }
    val initialUi = remember(viewModel) {
        val snap = viewModel.uiState.value
        LauncherChromeUiSlice(
            appVisualTheme = snap.appVisualTheme,
            appColorMode = snap.appColorMode,
            favoriteSongMids = snap.favoriteSongMids,
            activeTab = snap.activeTab,
            homeLayoutMode = snap.homeLayoutMode,
            sodaDrawerExpanded = snap.sodaDrawerExpanded,
            fullScreenLyricMode = snap.fullScreenLyricMode,
            hasUpdateBadge = snap.availableUpdate != null,
            showPerfOverlay = snap.showPerfOverlay,
            perfOverlayMini = snap.perfOverlayMini,
            perfOverlayResetNonce = snap.perfOverlayResetNonce,
            sheetDismissThresholdPct = snap.sheetDismissThresholdPct,
            hasActiveBusinessOverlay = snap.bottomSheetOrder.isNotEmpty() || snap.showQueuePanel,
        )
    }
    val ui by remember(viewModel) {
        viewModel.uiState
            .map { s ->
                LauncherChromeUiSlice(
                    appVisualTheme = s.appVisualTheme,
                    appColorMode = s.appColorMode,
                    favoriteSongMids = s.favoriteSongMids,
                    activeTab = s.activeTab,
                    homeLayoutMode = s.homeLayoutMode,
                    sodaDrawerExpanded = s.sodaDrawerExpanded,
                    fullScreenLyricMode = s.fullScreenLyricMode,
                    hasUpdateBadge = s.availableUpdate != null,
                    showPerfOverlay = s.showPerfOverlay,
                    perfOverlayMini = s.perfOverlayMini,
                    perfOverlayResetNonce = s.perfOverlayResetNonce,
                    sheetDismissThresholdPct = s.sheetDismissThresholdPct,
                    hasActiveBusinessOverlay = s.bottomSheetOrder.isNotEmpty() || s.showQueuePanel,
                )
            }
            .distinctUntilChanged()
    }.collectAsState(initial = initialUi)
    val session by viewModel.sessionState.collectAsState()
    val playback by viewModel.playbackState.collectAsState()

    val capability = remember(context) { ActivityViewHostHandle.probeCapability(context) }
    val nativeMapTarget = remember(context) { RootMapSession.resolveBestMapTarget(context) }
    var rootProbeNonce by remember { mutableIntStateOf(0) }
    var rootGranted by remember { mutableStateOf<Boolean?>(null) }

    LaunchedEffect(rootProbeNonce) {
        rootGranted = null
        rootGranted = withContext(Dispatchers.IO) {
            RootMapSession.isRootGrantedSync(context = context, forceRefresh = true)
        }
    }

    val naviBridge = remember(context) { FlymeNaviBridge(context) }
    val naviState by naviBridge.state.collectAsState()

    DisposableEffect(naviBridge) {
        naviBridge.start()
        onDispose { naviBridge.stop() }
    }

    val mapController = remember { EmbeddedMapHostController() }
    var mapHostState by remember { mutableStateOf(EmbeddedMapHostState()) }

    // 实时同步持久化桌面配置（宽屏/横中屏固定三栏模式；小卡片配置仅作极窄竖屏兜底）
    var cardWidthPercent by remember { mutableIntStateOf(LauncherModeController.getAudioCardWidthPercent(context)) }
    var cardViewMode by remember { mutableStateOf(LauncherModeController.getAudioCardViewMode(context)) }
    var cardDockPosition by remember { mutableStateOf(LauncherModeController.getAudioCardDockPosition(context)) }
    var colorStyle by remember { mutableStateOf(LauncherModeController.getColorStyle(context)) }
    var splitArrangement by remember { mutableStateOf(LauncherModeController.getSplitArrangement(context)) }
    var preferredMapSource by remember { mutableStateOf(LauncherModeController.getPreferredMapSource(context)) }
    var carPlayPackage by remember { mutableStateOf(LauncherModeController.getCarPlayPackageName(context)) }
    var carPlayActivity by remember { mutableStateOf(LauncherModeController.getCarPlayActivityName(context)) }
    var carPlayLabel by remember { mutableStateOf(LauncherModeController.getCarPlayDisplayLabel(context)) }
    var activeMapSource by remember { mutableStateOf(preferredMapSource) }
    var manualForceOpenCarPlay by remember { mutableStateOf(false) }
    var carPlayProbeNonce by remember { mutableIntStateOf(0) }
    var carPlayConnState by remember { mutableStateOf(CarPlayConnectionState()) }
    var carPlayConnectedEpoch by remember { mutableIntStateOf(0) }
    var dismissedBannerEpoch by remember { mutableIntStateOf(0) }
    var isFloatingMusicSheetOpen by remember { mutableStateOf(false) }
    var floatingSheetMode by remember { mutableStateOf(LauncherFloatingSheetMode.PLAYER) }

    // 内嵌无线 CarPlay 窄切片状态（仅订阅配置就绪、连接态与设备名等低频字段，隔离日志与视频帧率高频刷新）
    val initialCarPlayChrome = remember {
        val st = EmbeddedCarPlayManager.state.value
        LauncherCarPlayChromeSlice(
            configEnabled = st.config.enabled,
            autoConnectOnLauncherStart = st.config.autoConnectOnLauncherStart,
            environmentProbed = st.environmentProbed,
            isConfiguredReady = st.isConfiguredReady,
            isReadinessDetermined = st.isReadinessDetermined,
            isCarPlayConnected = st.isCarPlayConnected,
            connectedDeviceName = st.connectedDeviceName,
            headrestNaviActive = st.config.naviAudioRoute == NaviAudioRoute.HEADREST_NAVI_BUS1,
        )
    }
    val carPlayChrome by remember {
        EmbeddedCarPlayManager.state
            .map { st ->
                LauncherCarPlayChromeSlice(
                    configEnabled = st.config.enabled,
                    autoConnectOnLauncherStart = st.config.autoConnectOnLauncherStart,
                    environmentProbed = st.environmentProbed,
                    isConfiguredReady = st.isConfiguredReady,
                    isReadinessDetermined = st.isReadinessDetermined,
                    isCarPlayConnected = st.isCarPlayConnected,
                    connectedDeviceName = st.connectedDeviceName,
                    headrestNaviActive = st.config.naviAudioRoute == NaviAudioRoute.HEADREST_NAVI_BUS1,
                )
            }
            .distinctUntilChanged()
    }.collectAsState(initial = initialCarPlayChrome)
    val useEmbeddedCarPlay = carPlayChrome.isConfiguredReady
    var prevEmbeddedConnected by remember { mutableStateOf(false) }
    var showCarPlayDevicePanel by remember { mutableStateOf(false) }

    LaunchedEffect(activeMapSource, useEmbeddedCarPlay) {
        if (!useEmbeddedCarPlay || activeMapSource != LauncherMapSource.CARPLAY) {
            showCarPlayDevicePanel = false
        }
    }

    // 配置通过且开启自动连接时，进入车机桌面静默拉起 5GHz 无线通道与蓝牙 iAP2 自动守候
    LaunchedEffect(
        isActivityVisible,
        carPlayChrome.configEnabled,
        carPlayChrome.autoConnectOnLauncherStart,
        carPlayChrome.isConfiguredReady,
    ) {
        if (isActivityVisible && carPlayChrome.configEnabled) {
            if (!carPlayChrome.environmentProbed) {
                EmbeddedCarPlayManager.refreshEnvironment(probeMfi = true)
            }
            if (carPlayChrome.isConfiguredReady && carPlayChrome.autoConnectOnLauncherStart) {
                EmbeddedCarPlayManager.ensureAutoConnectOnLauncher()
            }
        }
    }

    // 监听内嵌无线 CarPlay 真实连接态跳变（仅确认视频/控制面真正连上才递增 epoch 触发提醒！）
    LaunchedEffect(useEmbeddedCarPlay, carPlayChrome.isCarPlayConnected) {
        val nowConnected = useEmbeddedCarPlay && carPlayChrome.isCarPlayConnected
        if (nowConnected && !prevEmbeddedConnected) {
            carPlayConnectedEpoch += 1
        }
        prevEmbeddedConnected = nowConnected
    }

    // 仅在配置加载与环境探测明确判定「不可用」且未解析出任何可用旧外部应用后，才安全回退自带地图（冷启动探测期保留用户首选 CarPlay）
    val carPlayTarget = remember(context, carPlayPackage, carPlayActivity, carPlayLabel) {
        CarPlayConnectionMonitor.resolveCarPlayTarget(
            context = context,
            packageName = carPlayPackage,
            customActivityName = carPlayActivity,
            customLabel = carPlayLabel,
        )
    }

    LaunchedEffect(
        carPlayChrome.isReadinessDetermined,
        useEmbeddedCarPlay,
        carPlayTarget,
        activeMapSource,
    ) {
        if (carPlayChrome.isReadinessDetermined &&
            !useEmbeddedCarPlay &&
            carPlayTarget == null &&
            activeMapSource == LauncherMapSource.CARPLAY
        ) {
            activeMapSource = LauncherMapSource.NATIVE_MAP
        }
    }

    fun openFloatingPlayerSheet() {
        showCarPlayDevicePanel = false
        floatingSheetMode = LauncherFloatingSheetMode.PLAYER
        if (ui.homeLayoutMode == HomeLayoutMode.SODA_IMMERSIVE) {
            viewModel.closeSodaDrawer()
        }
        isFloatingMusicSheetOpen = true
    }

    fun openFloatingExploreTabSheet(tab: CarTab) {
        showCarPlayDevicePanel = false
        floatingSheetMode = LauncherFloatingSheetMode.EXPLORE_TAB
        if (ui.fullScreenLyricMode) {
            viewModel.toggleFullScreenLyric()
        }
        if (ui.homeLayoutMode == HomeLayoutMode.SODA_IMMERSIVE) {
            viewModel.closeSodaDrawer()
        }
        viewModel.selectTab(tab)
        isFloatingMusicSheetOpen = true
    }

    fun openFloatingLoginSheet() {
        showCarPlayDevicePanel = false
        if (!isFloatingMusicSheetOpen) {
            floatingSheetMode = LauncherFloatingSheetMode.EXPLORE_TAB
        }
        viewModel.openLoginDialog()
        isFloatingMusicSheetOpen = true
    }

    DisposableEffect(context) {
        val prefs = context.getSharedPreferences("qqmusic_car_launcher_exp", Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            cardWidthPercent = LauncherModeController.getAudioCardWidthPercent(context)
            cardViewMode = LauncherModeController.getAudioCardViewMode(context)
            cardDockPosition = LauncherModeController.getAudioCardDockPosition(context)
            colorStyle = LauncherModeController.getColorStyle(context)
            splitArrangement = LauncherModeController.getSplitArrangement(context)
            val newPrefSource = LauncherModeController.getPreferredMapSource(context)
            val newCpPkg = LauncherModeController.getCarPlayPackageName(context)
            val newCpAct = LauncherModeController.getCarPlayActivityName(context)
            val newCpLabel = LauncherModeController.getCarPlayDisplayLabel(context)
            if (key == "launcher_preferred_map_source" || newPrefSource != preferredMapSource) {
                preferredMapSource = newPrefSource
                activeMapSource = newPrefSource
                if (newPrefSource == LauncherMapSource.NATIVE_MAP) {
                    manualForceOpenCarPlay = false
                }
            }
            if (newCpPkg != carPlayPackage || newCpAct != carPlayActivity || newCpLabel != carPlayLabel) {
                carPlayPackage = newCpPkg
                carPlayActivity = newCpAct
                carPlayLabel = newCpLabel
                manualForceOpenCarPlay = false
                carPlayProbeNonce += 1
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    // 仅当桌面处于前台、未启用内嵌无线 CarPlay 且用户手动指定了旧版外部 CarPlay 包时才走外部包低频轮询兜底
    LaunchedEffect(isActivityVisible, useEmbeddedCarPlay, carPlayPackage, carPlayLabel, rootGranted, carPlayProbeNonce) {
        if (!isActivityVisible) return@LaunchedEffect
        if (useEmbeddedCarPlay || carPlayPackage.isBlank()) {
            carPlayConnState = CarPlayConnectionState(
                isConnected = false,
                reason = if (useEmbeddedCarPlay) "已启用内嵌无线 CarPlay" else "尚未在设置中配置 CarPlay",
                targetPackage = "",
                targetLabel = carPlayLabel,
                isTargetInstalled = false,
            )
            return@LaunchedEffect
        }
        var wasConnected = carPlayConnState.isConnected
        while (isActive) {
            val probed = withContext(Dispatchers.IO) {
                CarPlayConnectionMonitor.probeConnectionSync(
                    context = context,
                    carPlayPackage = carPlayPackage,
                    carPlayLabel = carPlayLabel,
                    hasRoot = rootGranted == true,
                )
            }
            carPlayConnState = probed
            if (probed.isConnected && !wasConnected) {
                carPlayConnectedEpoch += 1
            }
            if (!probed.isConnected && wasConnected) {
                manualForceOpenCarPlay = false
            }
            wasConnected = probed.isConnected
            delay(10_000L)
        }
    }

    val isOverlayOnlyCarPlay = !useEmbeddedCarPlay && carPlayTarget != null &&
        CarPlayConnectionMonitor.isFullScreenOverlayCarPlayPackage(carPlayTarget.packageName)

    // 统一派生 CarPlay 展示状态：
    // 1. 内嵌无线 CarPlay（配置通过）：首选非 CarPlay 时必须确认真正连接后再提醒；首选 CarPlay 时未连接展示高质感等待连接页；
    // 2. 未配置通过时：无旧外部包则 100% 纯净地图，零开关、零弹窗。
    val isShowingEmbeddedCarPlay = useEmbeddedCarPlay &&
        activeMapSource == LauncherMapSource.CARPLAY &&
        carPlayChrome.isCarPlayConnected
    val showEmbeddedCarPlayWaiting = useEmbeddedCarPlay &&
        activeMapSource == LauncherMapSource.CARPLAY &&
        !carPlayChrome.isCarPlayConnected

    val isLegacyCarPlayReady = !useEmbeddedCarPlay && carPlayTarget != null &&
        (carPlayConnState.isConnected || manualForceOpenCarPlay)
    val showLegacyCarPlayWaiting = !useEmbeddedCarPlay &&
        carPlayTarget != null &&
        activeMapSource == LauncherMapSource.CARPLAY &&
        !isLegacyCarPlayReady
    val isShowingLegacyCarPlay = !useEmbeddedCarPlay &&
        activeMapSource == LauncherMapSource.CARPLAY &&
        isLegacyCarPlayReady &&
        !isOverlayOnlyCarPlay

    val showCarPlayWaitingOverlay = showEmbeddedCarPlayWaiting || showLegacyCarPlayWaiting
    val isShowingCarPlay = isShowingEmbeddedCarPlay || isShowingLegacyCarPlay
    // 严格按实际展示来源决定侧栏高亮：全屏悬浮型外部 CarPlay 未实际拉起前，底屏展示原生地图，不误高亮 CarPlay 图标
    val isCarPlayVisuallySelected = isShowingCarPlay || showCarPlayWaitingOverlay
    val isNativeMapVisuallySelected = !isCarPlayVisuallySelected && nativeMapTarget != null

    val isEffectiveCarPlayConnected = if (useEmbeddedCarPlay) {
        carPlayChrome.isCarPlayConnected
    } else {
        carPlayTarget != null && carPlayConnState.isConnected
    }
    val showCarPlayConnectedBanner = !isCarPlayVisuallySelected &&
        isEffectiveCarPlayConnected &&
        carPlayConnectedEpoch > dismissedBannerEpoch
    val showCarPlayConnectedCornerChip = useEmbeddedCarPlay &&
        !isCarPlayVisuallySelected &&
        isEffectiveCarPlayConnected &&
        carPlayConnectedEpoch <= dismissedBannerEpoch

    // 底层虚拟屏严格按当前模式解析目标（原生地图态仅使用 nativeMapTarget，避免无原生地图时误切入旧外部 CarPlay）
    val activeEmbeddedTarget = when {
        isShowingLegacyCarPlay -> carPlayTarget
        else -> nativeMapTarget
    }

    fun triggerCarPlaySwitch() {
        if (useEmbeddedCarPlay) {
            activeMapSource = LauncherMapSource.CARPLAY
            dismissedBannerEpoch = carPlayConnectedEpoch
            return
        }
        val target = carPlayTarget ?: return
        if (isOverlayOnlyCarPlay) {
            mapController.parkSplitMap()
            val launched = CarPlayConnectionMonitor.launchOverlayCarPlay(context, target)
            if (launched) {
                dismissedBannerEpoch = carPlayConnectedEpoch
            } else {
                // 启动外部悬浮 CarPlay 失败时立即恢复原生地图，避免右侧持续黑屏挂起
                mapController.resumeSplitMap()
            }
        } else {
            activeMapSource = LauncherMapSource.CARPLAY
        }
    }

    // 浮层收起时，统一清理浮层内残留的业务压屏窗、队列与空间对比试听，避免隐藏子节点继续拦截返回键
    LaunchedEffect(isFloatingMusicSheetOpen) {
        if (!isFloatingMusicSheetOpen) {
            viewModel.clearOverlaySheetsForHostCollapse()
        }
    }

    LaunchedEffect(homeResetNonce) {
        if (homeResetNonce > 0) {
            when {
                showCarPlayDevicePanel -> showCarPlayDevicePanel = false
                isFloatingMusicSheetOpen -> {
                    isFloatingMusicSheetOpen = false
                    viewModel.clearOverlaySheetsForHostCollapse()
                }
                else -> naviBridge.notifyClickHome(mapHostState.virtualDisplayId.coerceAtLeast(0))
            }
        }
    }

    BackHandler(enabled = isFloatingMusicSheetOpen || isPreviewMode) {
        when {
            isFloatingMusicSheetOpen -> isFloatingMusicSheetOpen = false
            isPreviewMode -> onExitPreview()
        }
    }

    val systemInDark = isSystemInDarkTheme()
    val isLightDesktop = ui.appColorMode.resolveIsLight(systemInDark)
    val stageBackgroundOverride = when (colorStyle) {
        LauncherColorStyle.FIXED_SOLID -> if (isLightDesktop) {
            StageBackgroundOverride.FIXED_LIGHT
        } else {
            StageBackgroundOverride.FIXED_DARK
        }
        LauncherColorStyle.ORIGINAL_MUSIC -> StageBackgroundOverride.NONE
    }
    val appThemeSpec = remember(ui.appVisualTheme, isLightDesktop) {
        appThemeSpecFor(ui.appVisualTheme, isLightDesktop)
    }
    val curSong = playback.currentSong
    val isCurLiked = curSong != null && curSong.mid in ui.favoriteSongMids

    LaunchedEffect(isLightDesktop) {
        CarColors.setLightPalette(isLightDesktop)
        EmbeddedCarPlayManager.setNightMode(!isLightDesktop)
    }

    val hostView = LocalView.current
    LaunchedEffect(context, hostView, isLightDesktop) {
        val window = (context as? android.app.Activity)?.window
        if (window != null) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
            WindowCompat.getInsetsController(window, hostView).apply {
                isAppearanceLightStatusBars = isLightDesktop
                isAppearanceLightNavigationBars = isLightDesktop
            }
        }
    }

    val desktopUnifiedBg = when (stageBackgroundOverride) {
        StageBackgroundOverride.FIXED_DARK -> DesktopFixedDarkColor
        StageBackgroundOverride.FIXED_LIGHT -> DesktopFixedLightColor
        StageBackgroundOverride.NONE -> appThemeSpec.backdropBase
    }

    CompositionLocalProvider(
        LocalAppThemeSpec provides appThemeSpec,
        LocalStageBackgroundOverride provides stageBackgroundOverride,
        LocalSheetDismissThresholdPct provides ui.sheetDismissThresholdPct,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(desktopUnifiedBg),
        ) {
            val totalWidthPx = constraints.maxWidth.coerceAtLeast(1)
            val totalHeightPx = constraints.maxHeight.coerceAtLeast(1)
            val nativeDensity = LocalDensity.current
            val layoutDirection = LocalLayoutDirection.current
            val startSafeInsetPx = WindowInsets.systemBars
                .union(WindowInsets.displayCutout)
                .getLeft(nativeDensity, layoutDirection)
                .coerceAtLeast(0)

            val splitGeo = remember(totalWidthPx, totalHeightPx, nativeDensity.density) {
                resolveLauncherWindowGeometry(totalWidthPx, totalHeightPx, nativeDensity.density)
            }

            val rawW = totalWidthPx.toFloat()
            val rawH = totalHeightPx.toFloat()
            val designW = when (splitGeo.tier) {
                LauncherWindowTier.LARGE_WIDE -> 1280f
                LauncherWindowTier.MEDIUM_HORIZONTAL -> 960f
                LauncherWindowTier.MEDIUM_VERTICAL -> 600f
                LauncherWindowTier.COMPACT_SMALL -> 432f
            }
            val designH = when (splitGeo.tier) {
                LauncherWindowTier.LARGE_WIDE -> 720f
                LauncherWindowTier.MEDIUM_HORIZONTAL -> 720f
                LauncherWindowTier.MEDIUM_VERTICAL -> 680f
                LauncherWindowTier.COMPACT_SMALL -> 680f
            }
            val scaledDensity = minOf(rawW / designW, rawH / designH).coerceIn(0.85f, 4.0f)
            val adaptiveDensity = Density(density = scaledDensity, fontScale = 1f)
            val chromeWidthDp = (rawW / scaledDensity).dp

            // 大屏与横中屏恒定使用三栏模式；仅竖中屏与极窄小屏保留紧凑浮层兜底
            val isCompactOverlay = splitGeo.useCompactTopNavAndCard
            val showThreeColumn = !isCompactOverlay

            val threeColBounds = remember(
                totalWidthPx,
                showThreeColumn,
                splitGeo,
                scaledDensity,
                splitArrangement,
                startSafeInsetPx,
            ) {
                if (showThreeColumn) {
                    // 左侧系统安全区/刘海外扩加到应用栏总宽，确保 56dp/52dp 图标内容区不被系统保留区压窄
                    val baseRailPx = (splitGeo.railWidthDp * scaledDensity).roundToInt().coerceAtLeast(48)
                    val railPx = baseRailPx + startSafeInsetPx
                    resolveThreeColumnPixelBounds(
                        totalWidthPx = totalWidthPx,
                        musicPaneFraction = splitGeo.musicPaneFraction,
                        railWidthPx = railPx,
                        arrangement = splitArrangement,
                    )
                } else {
                    LauncherThreeColumnBounds(
                        railWidthPx = 0,
                        musicStartPx = 0,
                        musicWidthPx = 0,
                        mapStartPx = 0,
                        mapWidthPx = totalWidthPx,
                    )
                }
            }
            val railWidthPx = threeColBounds.railWidthPx
            val musicStartPx = threeColBounds.musicStartPx
            val musicWidthPx = threeColBounds.musicWidthPx
            val mapStartPx = threeColBounds.mapStartPx
            val mapWidthPx = threeColBounds.mapWidthPx
            val mapWidthNativeDp = with(nativeDensity) { mapWidthPx.toDp() }
            val isMapOnLeft = splitArrangement == LauncherSplitArrangement.MAP_LEFT_MUSIC_RIGHT

            // 统一压屏窗底部整屏滑升/滑落状态
            val allowFloatingMusicSheet = !showThreeColumn
            val sheetCoroutineScope = rememberCoroutineScope()
            val sheetOffsetY = remember { Animatable(totalHeightPx.toFloat()) }
            var isSheetDragging by remember { mutableStateOf(false) }
            var sheetDismissFast by remember { mutableStateOf(false) }
            var hasMountedFloatingSheet by remember { mutableStateOf(false) }
            val sheetOpenFracState = remember(totalHeightPx, allowFloatingMusicSheet) {
                derivedStateOf {
                    if (!allowFloatingMusicSheet || !hasMountedFloatingSheet) {
                        0f
                    } else {
                        (1f - (sheetOffsetY.value / totalHeightPx.toFloat().coerceAtLeast(1f))).coerceIn(0f, 1f)
                    }
                }
            }
            val isSheetVisibleNow by remember(totalHeightPx, allowFloatingMusicSheet) {
                derivedStateOf {
                    allowFloatingMusicSheet &&
                        hasMountedFloatingSheet &&
                        (isFloatingMusicSheetOpen || sheetOffsetY.value < totalHeightPx.toFloat() - 1f)
                }
            }

            LaunchedEffect(isFloatingMusicSheetOpen, allowFloatingMusicSheet, totalHeightPx) {
                val closedY = totalHeightPx.toFloat()
                if (!allowFloatingMusicSheet) {
                    if (isFloatingMusicSheetOpen) {
                        isFloatingMusicSheetOpen = false
                    }
                    hasMountedFloatingSheet = false
                    isSheetDragging = false
                    sheetDismissFast = false
                    sheetOffsetY.snapTo(closedY)
                    viewModel.clearOverlaySheetsForHostCollapse()
                } else if (isFloatingMusicSheetOpen) {
                    val wasClosed = !hasMountedFloatingSheet || sheetOffsetY.value >= closedY - 2f
                    hasMountedFloatingSheet = true
                    isSheetDragging = false
                    sheetDismissFast = false
                    if (wasClosed) {
                        sheetOffsetY.snapTo(closedY)
                    }
                    sheetOffsetY.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 250, easing = CarMotion.EaseOut),
                    )
                } else if (hasMountedFloatingSheet) {
                    isSheetDragging = false
                    val duration = if (sheetDismissFast) 165 else 220
                    sheetDismissFast = false
                    sheetOffsetY.animateTo(
                        targetValue = closedY,
                        animationSpec = tween(durationMillis = duration, easing = CarMotion.EaseOut),
                    )
                } else {
                    sheetOffsetY.snapTo(closedY)
                }
            }

            // 1. 底层真实地图宿主与 CarPlay 局部热切叠层（同一虚拟屏内热切，绝不重绘整个桌面壳子！）
            // 三栏模式下浮层严格对齐在左侧 leftCombinedWidthPx 区域内，完全不压右侧高德地图，
            // 仅在非三栏全屏地图模式下弹出浮层时才挂起分屏地图，避免三栏打开设置把右侧高德藏黑。
            val openEmbeddedCarPlaySettings = {
                EmbeddedCarPlaySettingsNav.requestFocusCarPlaySettings()
                viewModel.clearOverlaySheetsForHostCollapse()
                viewModel.dismissLoginDialog()
                if (showThreeColumn) {
                    if (ui.homeLayoutMode == HomeLayoutMode.SODA_IMMERSIVE) {
                        viewModel.openSodaDrawer(CarTab.SETTINGS)
                    } else {
                        if (ui.fullScreenLyricMode) {
                            viewModel.toggleFullScreenLyric()
                        }
                        viewModel.selectTab(CarTab.SETTINGS)
                    }
                } else {
                    openFloatingExploreTabSheet(CarTab.SETTINGS)
                }
            }
            val floatingSheetCoversMap = isFloatingMusicSheetOpen && !showThreeColumn
            val shouldParkSplitMap = !isActivityVisible ||
                hasActiveGlobalModal ||
                showCarPlayWaitingOverlay ||
                isShowingCarPlay ||
                floatingSheetCoversMap

            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(mapWidthNativeDp)
                    .offset { IntOffset(mapStartPx, 0) },
            ) {
                EmbeddedMapHostView(
                    capability = capability,
                    rootGranted = rootGranted,
                    embeddedTarget = activeEmbeddedTarget,
                    controller = mapController,
                    onRetryProbeRoot = { rootProbeNonce += 1 },
                    onStateChanged = { st -> mapHostState = st },
                    preferTaskOrganizerSplit = showThreeColumn,
                    launcherTaskId = launcherTaskId,
                    isSplitHostParked = shouldParkSplitMap,
                    touchInteractionNonceFlow = touchInteractionNonceFlow,
                    naviState = naviState,
                    onRefreshCarLocation = { naviBridge.refreshCarLocation() },
                    onTargetSwitchFailed = { failedTarget, _ ->
                        if (failedTarget.isCarPlay) {
                            activeMapSource = LauncherMapSource.NATIVE_MAP
                            manualForceOpenCarPlay = false
                        }
                        viewModel.showToast("切换${failedTarget.displayLabel}失败，请重试")
                    },
                    modifier = Modifier.fillMaxSize(),
                )

                // 1.0 内嵌无线 CarPlay 原生硬解视频画布（按实际接触的物理屏幕边分配安全区，确保四边无遮挡）
                AnimatedVisibility(
                    visible = isShowingEmbeddedCarPlay,
                    enter = fadeIn(tween(220)),
                    exit = fadeOut(tween(180)),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    // 按自适应密度比例换算圆角与呼吸边距，确保领克 08 (160dpi) 与 2.5K 平板 (320dpi) 圆角视觉完全等比统一；
                    // 浅色桌面下将 CarPlay 外圈与底部系统栏下方统一渲染为纯净白色，与 Apple 连续曲率四角遮罩零色差无缝融合。
                    val carPlayScale = scaledDensity / nativeDensity.density
                    val carPlayBackdropColor = if (isLightDesktop) Color.White else desktopUnifiedBg
                    val carPlayInsetSides = when {
                        !showThreeColumn -> WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                        !isMapOnLeft -> WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End
                        else -> WindowInsetsSides.Top + WindowInsetsSides.Bottom
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(carPlayBackdropColor)
                            .windowInsetsPadding(
                                WindowInsets.systemBars
                                    .union(WindowInsets.displayCutout)
                                    .only(carPlayInsetSides),
                            )
                            .padding(
                                start = ((if (showThreeColumn) 6f else 4f) * carPlayScale).dp,
                                end = ((if (showThreeColumn) 6f else 4f) * carPlayScale).dp,
                                top = (2f * carPlayScale).dp,
                                bottom = (5f * carPlayScale).dp,
                            ),
                    ) {
                        EmbeddedCarPlayVideoCanvas(
                            isLight = isLightDesktop,
                            // 实车微距套准对齐 iOS 26 CarPlay 连续曲率圆角（Squircle）与底部 Dock 胶囊转角
                            cornerRadius = (34f * carPlayScale).dp,
                            backdropColor = carPlayBackdropColor,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                // 地图视口内叠加层（使用自适应密度，不干扰外层与左侧音乐壳子）
                CompositionLocalProvider(
                    LocalDensity provides adaptiveDensity,
                    LocalCarAdaptiveDensity provides adaptiveDensity,
                ) {
                    val mapOverlayTopExtra = if (isCompactOverlay) 54.dp else 12.dp

                    // 1a. 首选无线 CarPlay 且尚未连接时：全幅高质感「等待 CarPlay 连接」页面（叶子独立订阅完整 CarPlay 状态）
                    AnimatedVisibility(
                        visible = showEmbeddedCarPlayWaiting,
                        enter = fadeIn(tween(220)),
                        exit = fadeOut(tween(180)),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        EmbeddedCarPlayWaitingStageHost(
                            isLight = isLightDesktop,
                            hasNativeMap = nativeMapTarget != null,
                            nativeMapLabel = nativeMapTarget?.displayLabel ?: "自带地图",
                            onSwitchToNativeMap = {
                                showCarPlayDevicePanel = false
                                activeMapSource = LauncherMapSource.NATIVE_MAP
                            },
                            onReconnect = {
                                EmbeddedCarPlayManager.reconnectNow()
                            },
                            onOpenDeviceSwitcher = {
                                EmbeddedCarPlayManager.refreshBondedPhones()
                                showCarPlayDevicePanel = true
                            },
                            onOpenCarPlaySettings = openEmbeddedCarPlaySettings,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    // 1a-legacy. 旧版外部 CarPlay APK 等待兜底
                    AnimatedVisibility(
                        visible = showLegacyCarPlayWaiting,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(160)),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        CarPlayWaitingOverlay(
                            isLight = isLightDesktop,
                            carPlayLabel = carPlayLabel,
                            carPlayPackage = carPlayPackage,
                            connectionState = carPlayConnState,
                            hasNativeMap = nativeMapTarget != null,
                            nativeMapLabel = nativeMapTarget?.displayLabel ?: "自带地图",
                            canDirectLaunch = carPlayTarget != null,
                            onSwitchToNativeMap = {
                                activeMapSource = LauncherMapSource.NATIVE_MAP
                                manualForceOpenCarPlay = false
                            },
                            onDirectOpenCarPlay = {
                                if (carPlayTarget != null) {
                                    if (isOverlayOnlyCarPlay) {
                                        activeMapSource = LauncherMapSource.NATIVE_MAP
                                        triggerCarPlaySwitch()
                                    } else {
                                        manualForceOpenCarPlay = true
                                    }
                                }
                            },
                            onRetryDetect = { carPlayProbeNonce += 1 },
                        )
                    }

                    // 1b. 首选不是 CarPlay 且**确认 CarPlay 已连接**后才弹出的高质感切入提醒卡片
                    // （TaskOrganizer 模式下改放左侧栏顶部，避免被主屏高德系统窗口压住）
                    AnimatedVisibility(
                        visible = showCarPlayConnectedBanner &&
                            !isFloatingMusicSheetOpen &&
                            mapHostState.renderMode != MapHostRenderMode.TASK_ORGANIZER_LIVE,
                        enter = fadeIn(tween(220)) + slideInVertically(tween(260)) { -it / 2 },
                        exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { -it / 2 },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                            .padding(top = mapOverlayTopExtra, start = 14.dp, end = 14.dp),
                    ) {
                        EmbeddedCarPlayReadyBanner(
                            isLight = isLightDesktop,
                            deviceName = if (useEmbeddedCarPlay) carPlayChrome.connectedDeviceName else carPlayLabel,
                            headrestNaviActive = useEmbeddedCarPlay && carPlayChrome.headrestNaviActive,
                            onSwitchToCarPlay = { triggerCarPlaySwitch() },
                            onDismiss = {
                                dismissedBannerEpoch = carPlayConnectedEpoch
                            },
                        )
                    }

                    // 1b-corner. 仅极窄非三栏兜底态（无左侧栏）下，CarPlay 已连接且用户在看自带地图时保留顶部切回微标
                    AnimatedVisibility(
                        visible = !showThreeColumn &&
                            showCarPlayConnectedCornerChip &&
                            !isFloatingMusicSheetOpen &&
                            mapHostState.renderMode != MapHostRenderMode.TASK_ORGANIZER_LIVE,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(140)),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                            .padding(top = mapOverlayTopExtra, start = 14.dp, end = 14.dp),
                    ) {
                        EmbeddedCarPlayConnectedCornerChip(
                            isLight = isLightDesktop,
                            onSwitchToCarPlay = { triggerCarPlaySwitch() },
                        )
                    }

                    // 1c. 仅极窄非三栏兜底态（无左侧栏）下保留顶部双槽微胶囊；三栏模式已统一移至最左侧导航栏，右侧画面 100% 零遮挡
                    AnimatedVisibility(
                        visible = !showThreeColumn &&
                            isShowingCarPlay &&
                            (nativeMapTarget != null || useEmbeddedCarPlay) &&
                            !isFloatingMusicSheetOpen,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(140)),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                            .padding(top = mapOverlayTopExtra, start = 14.dp, end = 14.dp),
                    ) {
                        EmbeddedCarPlayFloatingControlBar(
                            isLight = isLightDesktop,
                            nativeMapLabel = nativeMapTarget?.displayLabel ?: "地图",
                            showNativeMapButton = nativeMapTarget != null,
                            showDeviceControlButton = useEmbeddedCarPlay,
                            devicePanelOpen = showCarPlayDevicePanel,
                            onSwitchBackToMap = {
                                showCarPlayDevicePanel = false
                                activeMapSource = LauncherMapSource.NATIVE_MAP
                                manualForceOpenCarPlay = false
                                dismissedBannerEpoch = carPlayConnectedEpoch
                            },
                            onToggleDevicePanel = {
                                val next = !showCarPlayDevicePanel
                                if (next) EmbeddedCarPlayManager.refreshBondedPhones()
                                showCarPlayDevicePanel = next
                            },
                        )
                    }

                    // 1d. CarPlay 设备切换与断开连接弹卡（点击外部轻暗幕立即收起）
                    AnimatedVisibility(
                        visible = useEmbeddedCarPlay &&
                            showCarPlayDevicePanel &&
                            activeMapSource == LauncherMapSource.CARPLAY &&
                            !isFloatingMusicSheetOpen,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(150)),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = if (isLightDesktop) 0.22f else 0.42f))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { showCarPlayDevicePanel = false },
                                ),
                        ) {
                            EmbeddedCarPlayDeviceControlPanelHost(
                                isLight = isLightDesktop,
                                onDisconnectCurrent = {
                                    showCarPlayDevicePanel = false
                                    EmbeddedCarPlayManager.disconnectCurrentCarPlay()
                                    // 若首选并非 CarPlay，断开后顺手退回自带地图；若首选是 CarPlay，则留在「已断开」等待页
                                    if (preferredMapSource != LauncherMapSource.CARPLAY && nativeMapTarget != null) {
                                        activeMapSource = LauncherMapSource.NATIVE_MAP
                                    }
                                },
                                onSwitchToPhone = { phone ->
                                    showCarPlayDevicePanel = false
                                    EmbeddedCarPlayManager.switchToDevice(phone)
                                },
                                onRefreshPhones = { EmbeddedCarPlayManager.refreshBondedPhones() },
                                onReconnect = {
                                    showCarPlayDevicePanel = false
                                    EmbeddedCarPlayManager.reconnectNow()
                                },
                                onRequestCarPlayHome = {
                                    showCarPlayDevicePanel = false
                                    EmbeddedCarPlayManager.requestCarPlayHomeUi()
                                },
                                onOpenSettings = {
                                    showCarPlayDevicePanel = false
                                    openEmbeddedCarPlaySettings()
                                },
                                onDismiss = { showCarPlayDevicePanel = false },
                                modifier = Modifier
                                    .align(if (isShowingEmbeddedCarPlay) Alignment.TopCenter else Alignment.Center)
                                    .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                                    .padding(
                                        top = when {
                                            isShowingEmbeddedCarPlay && showThreeColumn -> 16.dp
                                            isShowingEmbeddedCarPlay -> mapOverlayTopExtra + 44.dp
                                            else -> 20.dp
                                        },
                                        end = 20.dp,
                                        start = 20.dp,
                                        bottom = 20.dp,
                                    ),
                            )
                        }
                    }
                }
            }

            // 2. 大屏/横中屏（一体化三栏模式：最左侧固定全局应用切换栏 + 可左右互换的音乐舞台与地图/CarPlay 主视窗）
            if (showThreeColumn) {
                val railWidthNativeDp = with(nativeDensity) { railWidthPx.toDp() }
                val musicWidthNativeDp = with(nativeDensity) { musicWidthPx.toDp() }

                // 2a. 融合音乐舞台（随 splitArrangement 位于中左或最右侧；左上角统一展示精简「≡ 菜单」胶囊）
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(musicWidthNativeDp)
                        .offset { IntOffset(musicStartPx, 0) }
                        .clipToBounds()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                ) {
                    CompositionLocalProvider(
                        LocalSuppressInnerBackHandler provides showCarPlayDevicePanel,
                    ) {
                        CarMusicRoot(
                            viewModel = viewModel,
                            embeddedInLauncherLeft = true,
                            embeddedLauncherOnRight = isMapOnLeft,
                            externalNavRailProvided = true,
                            showEmbeddedExploreMenuPill = true,
                            applyWindowInsets = true,
                            launcherLeftRailWidth = 0.dp,
                            hostPerfOverlay = false,
                        )
                    }

                    // 主屏 TaskOrganizer 模式下将首次确认连接后的 CarPlay 提示置于音乐区顶栏下方独立槽位（避让左上「≡ 菜单」与皮肤按钮）
                    CompositionLocalProvider(
                        LocalDensity provides adaptiveDensity,
                        LocalCarAdaptiveDensity provides adaptiveDensity,
                    ) {
                        AnimatedVisibility(
                            visible = showCarPlayConnectedBanner &&
                                mapHostState.renderMode == MapHostRenderMode.TASK_ORGANIZER_LIVE,
                            enter = fadeIn(tween(220)) + slideInVertically(tween(260)) { -it / 2 },
                            exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { -it / 2 },
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .windowInsetsPadding(
                                    WindowInsets.systemBars
                                        .union(WindowInsets.displayCutout)
                                        .only(
                                            if (isMapOnLeft) {
                                                WindowInsetsSides.Top + WindowInsetsSides.End
                                            } else {
                                                WindowInsetsSides.Top
                                            },
                                        ),
                                )
                                .padding(top = 52.dp, start = 10.dp, end = 10.dp),
                        ) {
                            EmbeddedCarPlayReadyBanner(
                                isLight = isLightDesktop,
                                deviceName = if (useEmbeddedCarPlay) carPlayChrome.connectedDeviceName else carPlayLabel,
                                headrestNaviActive = useEmbeddedCarPlay && carPlayChrome.headrestNaviActive,
                                onSwitchToCarPlay = { triggerCarPlaySwitch() },
                                onDismiss = {
                                    dismissedBannerEpoch = carPlayConnectedEpoch
                                },
                            )
                        }
                    }
                }

                // 2b. 最左侧 56dp 固定应用切换栏（贴主驾左手边不动：应用图标 + 左右换位 + 底部设置与账号）
                val isSodaMode = ui.homeLayoutMode == HomeLayoutMode.SODA_IMMERSIVE
                val isSettingsActive = if (isSodaMode) {
                    ui.sodaDrawerExpanded && ui.activeTab == CarTab.SETTINGS
                } else {
                    !ui.fullScreenLyricMode && ui.activeTab == CarTab.SETTINGS
                }
                val isMusicExploreActive = if (isSodaMode) {
                    ui.sodaDrawerExpanded && ui.activeTab != CarTab.SETTINGS
                } else {
                    !ui.fullScreenLyricMode && ui.activeTab != CarTab.SETTINGS
                }
                val railBackgroundColor = when (stageBackgroundOverride) {
                    StageBackgroundOverride.FIXED_DARK -> DesktopFixedDarkColor
                    StageBackgroundOverride.FIXED_LIGHT -> DesktopFixedLightColor
                    StageBackgroundOverride.NONE -> if (isLightDesktop) Color(0xF0FFFFFF) else Color(0xCC0A0D12)
                }
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(railWidthNativeDp)
                        .background(railBackgroundColor)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                ) {
                    CompositionLocalProvider(
                        LocalDensity provides adaptiveDensity,
                        LocalCarAdaptiveDensity provides adaptiveDensity,
                    ) {
                        LauncherAppDockRail(
                            isLight = isLightDesktop,
                            isCompactRail = splitGeo.tier != LauncherWindowTier.LARGE_WIDE,
                            isPreviewMode = isPreviewMode,
                            canSwitchCarPlay = useEmbeddedCarPlay || carPlayTarget != null,
                            isCarPlaySelected = isCarPlayVisuallySelected,
                            isCarPlayConnected = isEffectiveCarPlayConnected,
                            hasNativeMap = nativeMapTarget != null,
                            nativeMapLabel = nativeMapTarget?.displayLabel ?: "原车地图",
                            isNativeMapSelected = isNativeMapVisuallySelected,
                            // 仅七天本地播放时亮起播放提示环，避免 CarPlay 音源播放时误标七天图标
                            isMusicPlaying = playback.isPlaying && !playback.isCarPlaySource,
                            isMusicExploreActive = isMusicExploreActive,
                            isSwappedLayout = isMapOnLeft,
                            isSettingsSelected = isSettingsActive,
                            hasUpdateBadge = ui.hasUpdateBadge,
                            session = session,
                            onClickCarPlay = {
                                if (isCarPlayVisuallySelected && useEmbeddedCarPlay) {
                                    val next = !showCarPlayDevicePanel
                                    if (next) EmbeddedCarPlayManager.refreshBondedPhones()
                                    showCarPlayDevicePanel = next
                                } else {
                                    showCarPlayDevicePanel = false
                                    triggerCarPlaySwitch()
                                }
                            },
                            onClickNativeMap = {
                                showCarPlayDevicePanel = false
                                activeMapSource = LauncherMapSource.NATIVE_MAP
                                manualForceOpenCarPlay = false
                                dismissedBannerEpoch = carPlayConnectedEpoch
                            },
                            onClickMusicApp = {
                                showCarPlayDevicePanel = false
                                val hadOverlay = ui.hasActiveBusinessOverlay
                                viewModel.clearOverlaySheetsForHostCollapse()
                                viewModel.dismissLoginDialog()
                                if (isSodaMode) {
                                    if (ui.sodaDrawerExpanded && !hadOverlay) {
                                        viewModel.closeSodaDrawer()
                                    } else if (!ui.sodaDrawerExpanded) {
                                        viewModel.openSodaDrawer(CarTab.DISCOVER)
                                    } else if (ui.activeTab == CarTab.SETTINGS) {
                                        viewModel.selectTab(CarTab.DISCOVER)
                                    }
                                } else {
                                    if (ui.fullScreenLyricMode) {
                                        viewModel.toggleFullScreenLyric()
                                    }
                                    viewModel.selectTab(CarTab.DISCOVER)
                                }
                            },
                            onClickNativeDesktop = {
                                showCarPlayDevicePanel = false
                                if (isPreviewMode) {
                                    onExitPreview()
                                } else if (!LauncherModeController.launchOriginalFlymeLauncher(context)) {
                                    viewModel.showToast("未检测到 Flyme 原车桌面，已保留当前桌面")
                                }
                            },
                            onToggleSplitArrangement = {
                                showCarPlayDevicePanel = false
                                val next = splitArrangement.toggled()
                                splitArrangement = next
                                LauncherModeController.setSplitArrangement(context, next)
                            },
                            onClickSettings = {
                                showCarPlayDevicePanel = false
                                val hadOverlay = ui.hasActiveBusinessOverlay
                                viewModel.clearOverlaySheetsForHostCollapse()
                                viewModel.dismissLoginDialog()
                                if (isSodaMode) {
                                    if (ui.sodaDrawerExpanded && ui.activeTab == CarTab.SETTINGS && !hadOverlay) {
                                        viewModel.closeSodaDrawer()
                                    } else {
                                        viewModel.openSodaDrawer(CarTab.SETTINGS)
                                    }
                                } else {
                                    if (ui.fullScreenLyricMode) {
                                        viewModel.toggleFullScreenLyric()
                                    }
                                    viewModel.selectTab(CarTab.SETTINGS)
                                }
                            },
                            onClickLogin = {
                                showCarPlayDevicePanel = false
                                viewModel.openLoginDialog()
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            // 3. 竖中屏/极窄小屏兜底态（100% 全屏地图 + 顶部紧凑导航条 + 固定悬浮音频卡片）
            if (!showThreeColumn) {
                CompositionLocalProvider(
                    LocalDensity provides adaptiveDensity,
                    LocalCarAdaptiveDensity provides adaptiveDensity,
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        MapFallbackOverlay(
                            capability = capability,
                            naviState = naviState,
                            isRealMapMode = mapHostState.isRealMapMode,
                            onOpenBestMapApp = { launchBestAvailableMapApp(context) },
                            onQuickNaviAction = { pageType ->
                                if (!naviBridge.openMapPage(pageType)) {
                                    launchBestAvailableMapApp(context)
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
                        )

                        // 中/小屏专属：顶部悬浮极简音乐导航条（打开音乐浮层或 CarPlay 设备弹卡时自动隐藏避免遮挡）
                        if (isCompactOverlay) {
                            AnimatedVisibility(
                                visible = !isFloatingMusicSheetOpen && !showCarPlayDevicePanel,
                                enter = fadeIn(tween(160)),
                                exit = fadeOut(tween(120)),
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                LauncherCompactTopNavBar(
                                    activeTab = ui.activeTab,
                                    session = session,
                                    isPlaying = playback.isPlaying,
                                    isLight = isLightDesktop,
                                    onBrandClick = { openFloatingPlayerSheet() },
                                    onSelectTab = { tab -> openFloatingExploreTabSheet(tab) },
                                    onOpenLogin = { openFloatingLoginSheet() },
                                )
                            }
                        }

                        // 固定悬浮在极窄兜底地图上方的紧凑音频卡片（避让顶部导航条与底栏）
                        val effectiveDockPos = if (cardDockPosition == MiniAudioCardDockPosition.TOP_LEFT) {
                            MiniAudioCardDockPosition.BOTTOM_AVOID_BAR
                        } else {
                            cardDockPosition
                        }
                        val dockAlignment = when (effectiveDockPos) {
                            MiniAudioCardDockPosition.BOTTOM_AVOID_BAR -> Alignment.BottomStart
                            MiniAudioCardDockPosition.CENTER_LEFT -> Alignment.CenterStart
                            MiniAudioCardDockPosition.TOP_LEFT -> Alignment.TopStart
                        }
                        val edgePad = if (splitGeo.tier == LauncherWindowTier.COMPACT_SMALL) 10.dp else 14.dp
                        val bottomAvoidPad = if (splitGeo.tier == LauncherWindowTier.COMPACT_SMALL) 74.dp else 78.dp
                        val dockPadding = when (effectiveDockPos) {
                            MiniAudioCardDockPosition.BOTTOM_AVOID_BAR -> Modifier.padding(start = edgePad, bottom = bottomAvoidPad)
                            MiniAudioCardDockPosition.CENTER_LEFT -> Modifier.padding(start = edgePad)
                            MiniAudioCardDockPosition.TOP_LEFT -> Modifier.padding(start = edgePad, top = edgePad)
                        }

                        AnimatedVisibility(
                            visible = !isFloatingMusicSheetOpen && !showCarPlayDevicePanel,
                            enter = fadeIn(tween(160)),
                            exit = fadeOut(tween(130)),
                            modifier = Modifier
                                .align(dockAlignment)
                                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                                .then(dockPadding),
                        ) {
                            val clampedPct = LauncherModeController.clampAudioCardWidthPercent(cardWidthPercent)
                            val cardWidthDp = if (splitGeo.tier == LauncherWindowTier.MEDIUM_VERTICAL) {
                                (chromeWidthDp * ((clampedPct + 22) / 100f)).coerceIn(260.dp, (chromeWidthDp - 28.dp).coerceAtLeast(260.dp))
                            } else {
                                (chromeWidthDp - 20.dp).coerceIn(240.dp, 380.dp)
                            }
                            LauncherAudioCard(
                                playback = playback,
                                progressFlow = viewModel.playbackProgress,
                                lyricIndexFlow = viewModel.playbackLyricIndex,
                                isLiked = isCurLiked,
                                isLight = isLightDesktop,
                                cardWidth = cardWidthDp,
                                viewMode = cardViewMode,
                                showThreeColumnSwitch = false,
                                onToggleViewMode = {
                                    val next = if (cardViewMode == MiniAudioCardViewMode.ALBUM) {
                                        MiniAudioCardViewMode.LYRICS
                                    } else {
                                        MiniAudioCardViewMode.ALBUM
                                    }
                                    cardViewMode = next
                                    LauncherModeController.setAudioCardViewMode(context, next)
                                },
                                onSwitchToThreeColumn = {},
                                onOpenFloatingPlayer = { openFloatingPlayerSheet() },
                                onToggleFavorite = { curSong?.let(viewModel::toggleFavorite) },
                                onPrev = { viewModel.skipPrevious() },
                                onTogglePlay = { viewModel.togglePlayPause() },
                                onNext = { viewModel.skipNext() },
                                onSeek = { ms -> viewModel.seekTo(ms) },
                                onRequireHighPrecisionLyrics = { enable ->
                                    viewModel.playbackEngine.setLyricTickerHighPrecision(enable, "launcher_audio_card")
                                },
                                onSwitchBackToQqMusic = { viewModel.switchBackToQqMusic() },
                            )
                        }
                    }
                }
            }

            // 4. 底部丝滑推升压屏窗（仅竖中屏/极窄小屏兜底态呼出）：
            // - 全流程由 `sheetOffsetY` 驱动真正的从底边整屏滑升/滑落动效 + 1:1 跟手下拉关闭。
            if (allowFloatingMusicSheet) {
                val maxUpRubberPx = with(nativeDensity) { 14.dp.toPx() }
                val latestDismissPct by rememberUpdatedState(ui.sheetDismissThresholdPct)
                val dismissFlingVelPx = SheetPullDismissConfig.flingVelocityThresholdPx(nativeDensity, ui.sheetDismissThresholdPct)

                val dismissFloatingSheet: () -> Unit = {
                    isSheetDragging = false
                    sheetDismissFast = false
                    isFloatingMusicSheetOpen = false
                }

                val settleSheetDrag: (Float) -> Unit = { velocityY ->
                    isSheetDragging = false
                    val curY = sheetOffsetY.value
                    val pct = latestDismissPct
                    val shouldClose = SheetPullDismissConfig.shouldDismiss(
                        offsetPx = curY,
                        velocityYPxPerSec = velocityY,
                        viewportHeightPx = totalHeightPx.toFloat(),
                        density = nativeDensity,
                        pct = pct,
                    )
                    if (shouldClose) {
                        val flingThreshold = SheetPullDismissConfig.flingVelocityThresholdPx(nativeDensity, pct)
                        sheetDismissFast = velocityY > flingThreshold * 1.25f
                        isFloatingMusicSheetOpen = false
                    } else if (curY != 0f) {
                        sheetCoroutineScope.launch {
                            sheetOffsetY.animateTo(
                                targetValue = 0f,
                                animationSpec = CarMotion.snappySpring(),
                            )
                        }
                    }
                }

                val sheetDragHandleModifier = Modifier.pointerInput(totalHeightPx, ui.sheetDismissThresholdPct) {
                    val velocityTracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = {
                            if (!isFloatingMusicSheetOpen) return@detectVerticalDragGestures
                            isSheetDragging = true
                            velocityTracker.resetTracking()
                        },
                        onVerticalDrag = { change, dragAmount ->
                            if (!isFloatingMusicSheetOpen) return@detectVerticalDragGestures
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val nextRaw = sheetOffsetY.value + dragAmount
                            val clamped = if (nextRaw < 0f) {
                                (nextRaw * 0.18f).coerceAtLeast(-maxUpRubberPx)
                            } else {
                                nextRaw
                            }
                            sheetCoroutineScope.launch {
                                sheetOffsetY.snapTo(clamped)
                            }
                        },
                        onDragEnd = {
                            if (isSheetDragging) {
                                settleSheetDrag(velocityTracker.calculateVelocity().y)
                            }
                        },
                        onDragCancel = {
                            if (isSheetDragging) {
                                settleSheetDrag(0f)
                            }
                        },
                    )
                }

                // 播放器压屏窗内容舞台专用 1:1 竖直下拉关闭修饰符：
                // 仅当明确竖直下拉（totalDy > touchSlop 且以垂直为主）时接管并实时拖动外层压屏窗，
                // 横向滑动（3D 封面墙 / 进度条）与轻点按钮 100% 无损放行，彻底替代下拉切上一首。
                val sheetStagePullDownModifier = Modifier.pointerInput(totalHeightPx, ui.sheetDismissThresholdPct) {
                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        if (!isFloatingMusicSheetOpen) return@awaitEachGesture
                        val startAbsX = down.position.x
                        val startAbsY = down.position.y + sheetOffsetY.value
                        var lastAbsY = startAbsY
                        val velocityTracker = VelocityTracker()
                        velocityTracker.addPosition(down.uptimeMillis, Offset(startAbsX, startAbsY))
                        var draggingDown = false

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val curAbsX = change.position.x
                            val curAbsY = change.position.y + sheetOffsetY.value

                            if (!change.pressed) {
                                if (draggingDown) {
                                    change.consume()
                                    settleSheetDrag(velocityTracker.calculateVelocity().y)
                                }
                                break
                            }

                            val totalDx = curAbsX - startAbsX
                            val totalDy = curAbsY - startAbsY

                            if (!draggingDown) {
                                if (totalDy > touchSlop && totalDy > abs(totalDx) * 1.15f) {
                                    draggingDown = true
                                    isSheetDragging = true
                                    sheetCoroutineScope.launch { sheetOffsetY.stop() }
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, Offset(curAbsX, curAbsY))
                                    val deltaY = curAbsY - lastAbsY
                                    lastAbsY = curAbsY
                                    val next = (sheetOffsetY.value + deltaY).coerceIn(0f, totalHeightPx.toFloat())
                                    sheetCoroutineScope.launch { sheetOffsetY.snapTo(next) }
                                } else if (abs(totalDx) > touchSlop * 1.3f && abs(totalDx) > abs(totalDy)) {
                                    break
                                }
                            } else {
                                val deltaY = curAbsY - lastAbsY
                                lastAbsY = curAbsY
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, Offset(curAbsX, curAbsY))
                                val current = sheetOffsetY.value
                                val next = if (current + deltaY >= 0f) {
                                    (current + deltaY).coerceAtMost(totalHeightPx.toFloat())
                                } else {
                                    (current + deltaY * 0.16f).coerceAtLeast(-maxUpRubberPx)
                                }
                                sheetCoroutineScope.launch { sheetOffsetY.snapTo(next) }
                            }
                        }
                    }
                }

                val sheetNestedScrollConnection = remember(totalHeightPx, ui.sheetDismissThresholdPct, dismissFlingVelPx) {
                    object : NestedScrollConnection {
                        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                            if (!isFloatingMusicSheetOpen || source != NestedScrollSource.UserInput) return Offset.Zero
                            if (available.y < 0f && sheetOffsetY.value > 0.5f) {
                                val next = (sheetOffsetY.value + available.y).coerceAtLeast(0f)
                                val consumedY = next - sheetOffsetY.value
                                if (next <= 0.5f && isSheetDragging) {
                                    isSheetDragging = false
                                }
                                sheetCoroutineScope.launch { sheetOffsetY.snapTo(next) }
                                return Offset(0f, consumedY)
                            }
                            return Offset.Zero
                        }

                        override fun onPostScroll(
                            consumed: Offset,
                            available: Offset,
                            source: NestedScrollSource,
                        ): Offset {
                            if (!isFloatingMusicSheetOpen || source != NestedScrollSource.UserInput) return Offset.Zero
                            if (available.y > 0f) {
                                isSheetDragging = true
                                val next = (sheetOffsetY.value + available.y).coerceAtLeast(0f)
                                sheetCoroutineScope.launch { sheetOffsetY.snapTo(next) }
                                return Offset(0f, available.y)
                            }
                            return Offset.Zero
                        }

                        override suspend fun onPreFling(available: Velocity): Velocity {
                            if (!isFloatingMusicSheetOpen) return Velocity.Zero
                            if (sheetOffsetY.value > 0.5f) {
                                settleSheetDrag(available.y)
                                return available
                            }
                            if (isSheetDragging) {
                                isSheetDragging = false
                            }
                            return Velocity.Zero
                        }
                    }
                }

                if (isSheetVisibleNow) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = sheetOpenFracState.value
                            }
                            .background(
                                Color.Black.copy(
                                    alpha = if (isLightDesktop) 0.16f else 0.28f,
                                ),
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = dismissFloatingSheet,
                            ),
                    )
                }

                if (hasMountedFloatingSheet) {
                    val isDirectExplore = floatingSheetMode == LauncherFloatingSheetMode.EXPLORE_TAB
                    // 1) 模式 1 全屏地图大屏：停靠左侧 36.5%/44% 满高独立圆角玻璃浮层；
                    // 2) 竖中屏/小屏：满幅悬浮在 100% 全屏地图之上（四周留 8dp 呼吸边），底层地图零重绘。
                    val sheetModifier = if (splitGeo.floatingSheetFromBottom) {
                        Modifier
                            .align(Alignment.Center)
                            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                            .padding(horizontal = 8.dp, vertical = 10.dp)
                            .fillMaxSize()
                    } else {
                        val sheetFrac = if (splitGeo.tier == LauncherWindowTier.LARGE_WIDE) 0.365f else 0.44f
                        val sheetWidthPx = (totalWidthPx * sheetFrac).roundToInt().coerceAtLeast(320)
                        val sheetWidthNativeDp = with(nativeDensity) { sheetWidthPx.toDp() }
                        Modifier
                            .align(Alignment.CenterStart)
                            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                            .padding(start = 16.dp, top = 10.dp, bottom = 16.dp)
                            .fillMaxHeight()
                            .width(sheetWidthNativeDp)
                    }
                    val sheetShape = if (splitGeo.floatingSheetFromBottom) {
                        RoundedCornerShape(22.dp)
                    } else {
                        RoundedCornerShape(24.dp)
                    }
                    val sheetBorder = BorderStroke(
                        1.dp,
                        if (isLightDesktop) Color(0x1C0F172A) else Color.White.copy(alpha = 0.16f),
                    )

                    Surface(
                        shape = sheetShape,
                        color = desktopUnifiedBg,
                        border = sheetBorder,
                        shadowElevation = 0.dp,
                        modifier = sheetModifier
                            .graphicsLayer {
                                translationY = if (!isSheetVisibleNow) {
                                    totalHeightPx.toFloat() + 120f
                                } else {
                                    sheetOffsetY.value
                                }
                            }
                            .nestedScroll(sheetNestedScrollConnection)
                            .then(
                                if (isFloatingMusicSheetOpen) {
                                    Modifier.pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                awaitPointerEvent(PointerEventPass.Final)
                                            }
                                        }
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // 仅在「完整音乐播放器浮层」模式下展示外层拖拽把手条；
                            // 进入设置/歌单/搜索等 EXPLORE_TAB 模式时单层直出 SodaHomeBottomSheetContent，
                            // 彻底消除双层白条、双 ✕ 与底层音乐套娃！
                            if (!isDirectExplore) {
                                CompositionLocalProvider(
                                    LocalDensity provides adaptiveDensity,
                                    LocalCarAdaptiveDensity provides adaptiveDensity,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(34.dp)
                                            .then(sheetDragHandleModifier)
                                            .padding(horizontal = 12.dp)
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                onClick = dismissFloatingSheet,
                                            ),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.Center)
                                                .width(if (isSheetDragging) 50.dp else 38.dp)
                                                .height(4.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isLightDesktop) {
                                                        Color(if (isSheetDragging) 0x480F172A else 0x280F172A)
                                                    } else {
                                                        Color.White.copy(alpha = if (isSheetDragging) 0.42f else 0.24f)
                                                    },
                                                ),
                                        )
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.CenterEnd)
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(if (isLightDesktop) Color(0x140F172A) else Color.White.copy(alpha = 0.12f))
                                                .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = dismissFloatingSheet),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "收起浮层",
                                                tint = if (isLightDesktop) Color(0xFF111827) else Color(0xFFE6EEF9),
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                CarMusicRoot(
                                    viewModel = viewModel,
                                    embeddedInLauncherLeft = !splitGeo.floatingSheetFromBottom,
                                    externalNavRailProvided = false,
                                    applyWindowInsets = false,
                                    isSuspended = !isFloatingMusicSheetOpen,
                                    directExploreSheetOnly = isDirectExplore,
                                    directSheetPullModifier = if (isDirectExplore) sheetDragHandleModifier else sheetStagePullDownModifier,
                                    directSheetDragging = isSheetDragging,
                                    onDismissDirectExploreSheet = dismissFloatingSheet,
                                    hostedInBottomSheet = true,
                                    hostPerfOverlay = false,
                                )
                            }
                        }
                    }
                }
            }

            // 5. 全局最高层级实时性能监控悬浮层（独立于音乐页 / 地图页 / 压屏窗，跨全桌面常驻置顶且支持整屏自由拖拽）
            if (ui.showPerfOverlay) {
                val perfAudioSummary = remember(
                    playback.isPlaying,
                    playback.activeQuality,
                    playback.spatialDecision,
                    playback.isNativeMultichannelSource,
                    playback.activeSpatialEngine,
                ) {
                    buildPerfAudioSummary(playback)
                }
                // 默认停靠当前音乐区安全位（随左右换位自动迁至音乐区并限制默认宽度不越界到地图区，防止被高德系统窗口遮挡）
                val perfMarginPx = with(adaptiveDensity) { 10.dp.toPx() }
                val perfAnchorLeftPx = if (showThreeColumn) musicStartPx.toFloat() + perfMarginPx else -1f
                val perfMaxWidthPx = if (showThreeColumn) {
                    (musicWidthPx.toFloat() - perfMarginPx * 2f).coerceAtLeast(240f)
                } else {
                    -1f
                }
                CompositionLocalProvider(
                    LocalDensity provides adaptiveDensity,
                    LocalCarAdaptiveDensity provides adaptiveDensity,
                    LocalEdgeToEdgeSheetInsets provides true,
                ) {
                    CarPerfFloatingOverlay(
                        perfFlow = viewModel.perfState,
                        isMini = ui.perfOverlayMini,
                        audioEngineSummary = perfAudioSummary,
                        resetPositionNonce = ui.perfOverlayResetNonce,
                        onToggleMini = viewModel::togglePerfOverlayMini,
                        onResetPeaks = viewModel::resetPerfPeaks,
                        onClose = { viewModel.setPerfOverlayVisible(false) },
                        defaultLeftAnchorPx = perfAnchorLeftPx,
                        defaultMaxWidthPx = perfMaxWidthPx,
                    )
                }
            }

            // 最高优先级返回键仲裁：注册于所有 CarMusicRoot 与压屏窗之后，确保 CarPlay 设备面板展示时返回键 100% 优先收起该面板
            BackHandler(enabled = showCarPlayDevicePanel) {
                showCarPlayDevicePanel = false
            }
        }
    }
}

/** 叶子节点：仅等待页显示时才订阅完整 EmbeddedCarPlayUiState，避免主桌面壳层高频重组。 */
@Composable
private fun EmbeddedCarPlayWaitingStageHost(
    isLight: Boolean,
    hasNativeMap: Boolean,
    nativeMapLabel: String,
    onSwitchToNativeMap: () -> Unit,
    onReconnect: () -> Unit,
    onOpenDeviceSwitcher: () -> Unit,
    onOpenCarPlaySettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by EmbeddedCarPlayManager.state.collectAsState()
    EmbeddedCarPlayWaitingStage(
        isLight = isLight,
        state = state,
        hasNativeMap = hasNativeMap,
        nativeMapLabel = nativeMapLabel,
        onSwitchToNativeMap = onSwitchToNativeMap,
        onReconnect = onReconnect,
        onOpenDeviceSwitcher = onOpenDeviceSwitcher,
        onOpenCarPlaySettings = onOpenCarPlaySettings,
        modifier = modifier,
    )
}

/** 叶子节点：仅设备控制弹卡打开时才订阅完整 EmbeddedCarPlayUiState。 */
@Composable
private fun EmbeddedCarPlayDeviceControlPanelHost(
    isLight: Boolean,
    onDisconnectCurrent: () -> Unit,
    onSwitchToPhone: (com.qqmusic.car.carplay.iap2.BondedPhone) -> Unit,
    onRefreshPhones: () -> Unit,
    onReconnect: () -> Unit,
    onRequestCarPlayHome: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by EmbeddedCarPlayManager.state.collectAsState()
    EmbeddedCarPlayDeviceControlPanel(
        isLight = isLight,
        state = state,
        onDisconnectCurrent = onDisconnectCurrent,
        onSwitchToPhone = onSwitchToPhone,
        onRefreshPhones = onRefreshPhones,
        onReconnect = onReconnect,
        onRequestCarPlayHome = onRequestCarPlayHome,
        onOpenSettings = onOpenSettings,
        onDismiss = onDismiss,
        modifier = modifier,
    )
}

/**
 * 三栏融合桌面最左侧固定应用切换栏（贴主驾左手边不动）：
 * - 上方：高辨识度圆角方形应用图标（无线 CarPlay / 原车高德地图 / 七天音乐 / 领克原生桌面）；
 * - 中部：极淡短横分隔线 + 左右换位 (`⇄`) 快捷按钮（一键互换地图/CarPlay 与音乐区域）；
 * - 底部：全局设置齿轮（带更新红点）+ 用户在线头像。
 */
@Composable
private fun LauncherAppDockRail(
    isLight: Boolean,
    isCompactRail: Boolean,
    isPreviewMode: Boolean,
    canSwitchCarPlay: Boolean,
    isCarPlaySelected: Boolean,
    isCarPlayConnected: Boolean,
    hasNativeMap: Boolean,
    nativeMapLabel: String,
    isNativeMapSelected: Boolean,
    isMusicPlaying: Boolean,
    isMusicExploreActive: Boolean,
    isSwappedLayout: Boolean,
    isSettingsSelected: Boolean,
    hasUpdateBadge: Boolean,
    session: SessionState,
    onClickCarPlay: () -> Unit,
    onClickNativeMap: () -> Unit,
    onClickMusicApp: () -> Unit,
    onClickNativeDesktop: () -> Unit,
    onToggleSplitArrangement: () -> Unit,
    onClickSettings: () -> Unit,
    onClickLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val railInsets = WindowInsets.systemBars
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.Start)

    BoxWithConstraints(modifier = modifier) {
        val compactHeight = isCompactRail || maxHeight < 520.dp
        val ultraShortHeight = maxHeight < 280.dp
        val tileSize = if (compactHeight) 34.dp else 38.dp
        val tileRadius = if (compactHeight) 10.dp else 11.dp
        val iconBtnSize = if (compactHeight) 36.dp else 40.dp
        val iconSize = if (compactHeight) 19.dp else 21.dp
        val topSpacing = if (compactHeight) 8.dp else 11.dp
        val bottomSpacing = if (compactHeight) 8.dp else 12.dp
        val vPadding = if (compactHeight) 8.dp else 12.dp
        val avatarOuterSize = if (compactHeight) 34.dp else 38.dp
        val avatarInnerSize = if (compactHeight) 30.dp else 34.dp
        val cutoutColor = if (isLight) DesktopFixedLightColor else DesktopFixedDarkColor
        val dividerColor = if (isLight) Color(0x1F0F172A) else Color.White.copy(alpha = 0.14f)
        val activeRingColor = if (isLight) Color(0xFF2563EB) else Color(0xFF93C5FD)
        // 日间纯白底使用高对比主题蓝环，避免白底白框完全隐身
        val playingHintRingColor = if (isLight) Color(0x882563EB) else Color.White.copy(alpha = 0.72f)
        val desktopActionLabel = if (isPreviewMode) "退出预览" else "原车桌面"
        val swapSemanticLabel = if (isSwappedLayout) {
            "切换左右布局，当前地图在左、音乐在右"
        } else {
            "切换左右布局，当前音乐在左、地图在右"
        }
        val accountSemanticLabel = if (session.isLoggedIn) {
            session.nickname.ifBlank { "账号管理" }
        } else {
            "登录"
        }

        val topSectionContent: @Composable () -> Unit = {
            if (canSwitchCarPlay) {
                LauncherAppDockTile(
                    contentDescription = "无线 CarPlay",
                    selected = isCarPlaySelected,
                    showOnlineDot = isCarPlayConnected,
                    tileSize = tileSize,
                    cornerRadius = tileRadius,
                    activeRingColor = activeRingColor,
                    cutoutColor = cutoutColor,
                    onClick = onClickCarPlay,
                ) {
                    CarPlayAppTileArtwork(isLight = isLight)
                }
            }

            if (hasNativeMap) {
                LauncherAppDockTile(
                    contentDescription = nativeMapLabel,
                    selected = isNativeMapSelected,
                    showOnlineDot = false,
                    tileSize = tileSize,
                    cornerRadius = tileRadius,
                    activeRingColor = activeRingColor,
                    cutoutColor = cutoutColor,
                    onClick = onClickNativeMap,
                ) {
                    AmapAppTileArtwork(isLight = isLight, cornerRadius = tileRadius)
                }
            }

            LauncherAppDockTile(
                contentDescription = "七天音乐",
                selected = isMusicExploreActive,
                showOnlineDot = false,
                tileSize = tileSize,
                cornerRadius = tileRadius,
                activeRingColor = if (isMusicPlaying && !isMusicExploreActive) {
                    playingHintRingColor
                } else {
                    activeRingColor
                },
                forceSubtleRing = isMusicPlaying && !isMusicExploreActive,
                cutoutColor = cutoutColor,
                onClick = onClickMusicApp,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF2563EB)),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_app_brand_logo),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            LauncherAppDockTile(
                contentDescription = desktopActionLabel,
                selected = false,
                showOnlineDot = false,
                tileSize = tileSize,
                cornerRadius = tileRadius,
                activeRingColor = activeRingColor,
                cutoutColor = cutoutColor,
                onClick = onClickNativeDesktop,
            ) {
                NativeDesktopTileArtwork(isLight = isLight)
            }

            HorizontalDivider(
                color = dividerColor,
                thickness = 0.75.dp,
                modifier = Modifier
                    .padding(vertical = 2.dp)
                    .width(if (compactHeight) 20.dp else 24.dp),
            )

            // 左右换位快捷按钮（左地图/CarPlay ↔ 左音乐）
            val swapShape = RoundedCornerShape(tileRadius)
            val swapBg = when {
                isSwappedLayout && isLight -> Color(0x1E2563EB)
                isSwappedLayout -> Color(0x3060A5FA)
                isLight -> Color(0x0D0F172A)
                else -> Color.White.copy(alpha = 0.08f)
            }
            val swapBorder = when {
                isSwappedLayout && isLight -> Color(0x882563EB)
                isSwappedLayout -> Color(0x9993C5FD)
                isLight -> Color(0x180F172A)
                else -> Color.White.copy(alpha = 0.14f)
            }
            val swapTint = when {
                isSwappedLayout && isLight -> Color(0xFF1D4ED8)
                isSwappedLayout -> Color(0xFFE0F2FE)
                isLight -> Color(0xFF334155)
                else -> Color.White.copy(alpha = 0.84f)
            }
            Box(
                modifier = Modifier
                    .size(tileSize)
                    .clip(swapShape)
                    .background(swapBg)
                    .border(if (isSwappedLayout) 1.25.dp else 0.75.dp, swapBorder, swapShape)
                    .semantics {
                        this.semanticsContentDescription = swapSemanticLabel
                        this.role = Role.Button
                        this.semanticsSelected = isSwappedLayout
                    }
                    .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onToggleSplitArrangement),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.SwapHoriz,
                    contentDescription = null,
                    tint = swapTint,
                    modifier = Modifier.size(iconSize),
                )
            }
        }

        val bottomSectionContent: @Composable () -> Unit = {
            NavRailIconItem(
                label = CarTab.SETTINGS.title,
                icon = Icons.Rounded.Settings,
                selected = isSettingsSelected,
                showBadgeDot = hasUpdateBadge,
                itemSize = iconBtnSize,
                iconSize = iconSize,
                onClick = onClickSettings,
            )

            Box(
                modifier = Modifier
                    .size(avatarOuterSize)
                    .semantics {
                        this.semanticsContentDescription = accountSemanticLabel
                        this.role = Role.Button
                    }
                    .tactileClickable(pressedScale = 0.92f, haptic = true, onClick = onClickLogin),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(avatarInnerSize)
                        .clip(CircleShape)
                        .background(
                            when {
                                session.isLoggedIn -> CarColors.AccentGreenSoft
                                isLight -> Color(0x140F172A)
                                else -> Color(0xFF232936)
                            },
                        )
                        .border(
                            1.dp,
                            if (session.isLoggedIn) {
                                Color.White.copy(alpha = if (isLight) 0.55f else 0.24f)
                            } else if (isLight) {
                                Color(0x1A0F172A)
                            } else {
                                Color.White.copy(alpha = 0.14f)
                            },
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (session.avatarUrl.isNotBlank()) {
                        CarCoverImage(
                            url = session.avatarUrl,
                            decodeSizeDp = avatarInnerSize,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = null,
                            tint = if (session.isLoggedIn) CarColors.AccentGreen else if (isLight) Color(0xFF64748B) else CarColors.TextMuted,
                            modifier = Modifier.size(if (compactHeight) 16.dp else 18.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(if (compactHeight) 10.dp else 11.dp)
                        .clip(CircleShape)
                        .background(cutoutColor)
                        .padding(1.75.dp)
                        .clip(CircleShape)
                        .background(if (session.isLoggedIn) CarColors.AccentGreen else CarColors.TextMuted),
                )
            }
        }

        if (ultraShortHeight) {
            // 极矮屏幕允许整条侧栏统一滚动，防止底部设置/头像挤压把上方应用区压到 0 高度
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(railInsets)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = vPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(topSpacing),
            ) {
                topSectionContent()
                Spacer(Modifier.height(4.dp))
                bottomSectionContent()
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(railInsets)
                    .padding(vertical = vPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // 上半区：高辨识度应用切换图标 + 左右换位按钮
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(topSpacing),
                ) {
                    topSectionContent()
                }

                // 底部：设置齿轮 + 账号头像（固定保留在最左侧主驾手边）
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(bottomSpacing),
                ) {
                    bottomSectionContent()
                }
            }
        }
    }
}

@Composable
private fun LauncherAppDockTile(
    contentDescription: String,
    selected: Boolean,
    showOnlineDot: Boolean,
    tileSize: androidx.compose.ui.unit.Dp,
    cornerRadius: androidx.compose.ui.unit.Dp,
    activeRingColor: Color,
    cutoutColor: Color,
    forceSubtleRing: Boolean = false,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val tileShape = RoundedCornerShape(cornerRadius)
    val outerSize = tileSize + 6.dp
    val outerShape = RoundedCornerShape(cornerRadius + 3.dp)
    Box(
        modifier = Modifier
            .size(outerSize)
            .semantics {
                this.semanticsContentDescription = contentDescription
                this.role = Role.Button
                this.semanticsSelected = selected
            }
            .tactileClickable(pressedScale = 0.91f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    when {
                        selected -> Modifier.border(1.75.dp, activeRingColor, outerShape)
                        forceSubtleRing -> Modifier.border(1.dp, activeRingColor, outerShape)
                        else -> Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(tileSize)
                    .clip(tileShape),
                contentAlignment = Alignment.Center,
            ) {
                content()
            }
        }
        if (showOnlineDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(cutoutColor)
                    .padding(1.75.dp)
                    .clip(CircleShape)
                    .background(CarColors.AccentGreen),
            )
        }
    }
}

/** 无线 CarPlay 精致圆角应用图标（经典炭黑底 + 白色 C 弧与居中播放三角徽标；drawWithCache 缓存路径与描边）。 */
@Composable
private fun CarPlayAppTileArtwork(isLight: Boolean) {
    val bgBrush = remember(isLight) {
        Brush.linearGradient(
            colors = if (isLight) {
                listOf(Color(0xFF1F2937), Color(0xFF0F172A))
            } else {
                listOf(Color(0xFF232A38), Color(0xFF111622))
            },
        )
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
            .drawWithCache {
                val w = size.width
                val h = size.height
                val cx = w * 0.5f
                val cy = h * 0.5f
                val radius = minOf(w, h) * 0.31f
                val stroke = Stroke(width = minOf(w, h) * 0.072f, cap = StrokeCap.Round)
                val arcTopLeft = Offset(cx - radius, cy - radius)
                val arcSize = Size(radius * 2f, radius * 2f)
                val triR = radius * 0.48f
                val triPath = Path().apply {
                    moveTo(cx - triR * 0.55f, cy - triR * 0.85f)
                    lineTo(cx + triR * 0.95f, cy)
                    lineTo(cx - triR * 0.55f, cy + triR * 0.85f)
                    close()
                }
                val arcColor = Color.White.copy(alpha = 0.94f)
                onDrawBehind {
                    drawArc(
                        color = arcColor,
                        startAngle = 38f,
                        sweepAngle = 284f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = stroke,
                    )
                    drawPath(path = triPath, color = Color.White)
                }
            },
    )
}

/** 原车高德地图精致圆角应用图标（清爽白蓝底 + 经典天蓝渐变导航箭头；drawWithCache 缓存全部路径与渐变画刷）。 */
@Composable
private fun AmapAppTileArtwork(isLight: Boolean, cornerRadius: androidx.compose.ui.unit.Dp) {
    val bgBrush = remember {
        Brush.linearGradient(colors = listOf(Color(0xFFF8FBFF), Color(0xFFE0F2FE)))
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
            .border(
                width = 0.75.dp,
                color = if (isLight) Color(0x260F172A) else Color.White.copy(alpha = 0.14f),
                shape = RoundedCornerShape(cornerRadius),
            )
            .drawWithCache {
                val w = size.width
                val h = size.height
                val roadPath = Path().apply {
                    moveTo(0f, h * 0.72f)
                    lineTo(w * 0.72f, 0f)
                    lineTo(w, 0f)
                    lineTo(w, h * 0.24f)
                    lineTo(w * 0.24f, h)
                    lineTo(0f, h)
                    close()
                }
                val arrowPath = Path().apply {
                    moveTo(w * 0.78f, h * 0.22f)
                    lineTo(w * 0.20f, h * 0.48f)
                    lineTo(w * 0.47f, h * 0.54f)
                    lineTo(w * 0.54f, h * 0.80f)
                    close()
                }
                val facetPath = Path().apply {
                    moveTo(w * 0.78f, h * 0.22f)
                    lineTo(w * 0.47f, h * 0.54f)
                    lineTo(w * 0.54f, h * 0.80f)
                    close()
                }
                val arrowBrush = Brush.linearGradient(
                    colors = listOf(Color(0xFF38BDF8), Color(0xFF2563EB)),
                    start = Offset(w * 0.2f, h * 0.2f),
                    end = Offset(w * 0.8f, h * 0.8f),
                )
                val roadColor = Color(0xFFBAE6FD).copy(alpha = 0.55f)
                val facetColor = Color(0xFF1D4ED8).copy(alpha = 0.35f)
                onDrawBehind {
                    drawPath(path = roadPath, color = roadColor)
                    drawPath(path = arrowPath, brush = arrowBrush)
                    drawPath(path = facetPath, color = facetColor)
                }
            },
    )
}

/** 领克原生桌面快捷应用图标（深靛蓝/冰蓝微渐变圆角底 + 现代双格桌面标志）。 */
@Composable
private fun NativeDesktopTileArtwork(isLight: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = if (isLight) {
                        listOf(Color(0xFF3B82F6), Color(0xFF4F46E5))
                    } else {
                        listOf(Color(0xFF2D3B5E), Color(0xFF1B2438))
                    },
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.SpaceDashboard,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.94f),
            modifier = Modifier.fillMaxSize(0.56f),
        )
    }
}

/**
 * 中/小屏专属顶部极简悬浮音乐导航条（替代被隐藏的左侧侧边栏，零挤压底层 100% 全屏高德地图）：
 * - 完整承接「品牌律动标 / 主页 / 歌单广场 / 全景声 / 搜索 / 设置 / 头像」入口；
 * - 同步适配暗色（深雾磨砂）与亮色（纯白雪瓷，与白天高德完美匹配）。
 */
@Composable
private fun LauncherCompactTopNavBar(
    activeTab: CarTab,
    session: SessionState,
    isPlaying: Boolean,
    isLight: Boolean,
    onBrandClick: () -> Unit,
    onSelectTab: (CarTab) -> Unit,
    onOpenLogin: () -> Unit,
) {
    val barBg = if (isLight) Color(0xFAFFFFFF) else Color(0xEB0B0F17)
    val barBorder = if (isLight) Color(0x180F172A) else Color.White.copy(alpha = 0.13f)
    val brandBg = if (isLight) Color(0xFF111827) else Color(0xFFF3F6FB)
    val brandFg = if (isLight) Color.White else Color(0xFF0A0D12)
    val iconColor = if (isLight) Color(0xFF334155) else Color(0xFFD5DFEE)
    val activeBg = if (isLight) Color(0x120F172A) else Color.White.copy(alpha = 0.14f)
    val activeTint = if (isLight) Color(0xFF0F172A) else Color.White

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = barBg,
        border = BorderStroke(1.dp, barBorder),
        shadowElevation = 0.dp,
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = {},
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // 品牌律动方标（高清新 Logo + 播放态微光描边，点击打开完整音乐浮层）
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF2563EB))
                    .border(
                        width = if (isPlaying) 1.25.dp else 0.5.dp,
                        color = if (isPlaying) Color.White.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.08f),
                        shape = CircleShape,
                    )
                    .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onBrandClick),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_app_brand_logo),
                    contentDescription = "七天",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            TopNavIconBtn(
                icon = Icons.Rounded.Home,
                contentDescription = CarTab.DISCOVER.title,
                selected = activeTab == CarTab.DISCOVER,
                activeBg = activeBg,
                activeTint = activeTint,
                normalTint = iconColor,
                onClick = { onSelectTab(CarTab.DISCOVER) },
            )
            TopNavIconBtn(
                icon = Icons.Rounded.GridView,
                contentDescription = CarTab.SQUARE.title,
                selected = activeTab == CarTab.SQUARE,
                activeBg = activeBg,
                activeTint = activeTint,
                normalTint = iconColor,
                onClick = { onSelectTab(CarTab.SQUARE) },
            )
            TopNavIconBtn(
                icon = Icons.Rounded.SurroundSound,
                contentDescription = CarTab.SPATIAL.title,
                selected = activeTab == CarTab.SPATIAL,
                activeBg = activeBg,
                activeTint = activeTint,
                normalTint = iconColor,
                onClick = { onSelectTab(CarTab.SPATIAL) },
            )
            TopNavIconBtn(
                icon = Icons.Rounded.Search,
                contentDescription = CarTab.SEARCH.title,
                selected = activeTab == CarTab.SEARCH,
                activeBg = activeBg,
                activeTint = activeTint,
                normalTint = iconColor,
                onClick = { onSelectTab(CarTab.SEARCH) },
            )
            TopNavIconBtn(
                icon = Icons.Rounded.Settings,
                contentDescription = CarTab.SETTINGS.title,
                selected = activeTab == CarTab.SETTINGS,
                activeBg = activeBg,
                activeTint = activeTint,
                normalTint = iconColor,
                onClick = { onSelectTab(CarTab.SETTINGS) },
            )

            // 圆形头像（带翡翠绿在线点）
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onOpenLogin),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (isLight) Color(0x140F172A) else Color.White.copy(alpha = 0.14f))
                        .border(0.8.dp, barBorder, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (session.avatarUrl.isNotBlank()) {
                        CarCoverImage(
                            url = session.avatarUrl,
                            decodeSizeDp = 32.dp,
                            contentDescription = "账号管理",
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = "登录",
                            tint = iconColor,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (isLight) Color.White else Color(0xFF101521))
                        .padding(1.5.dp)
                        .clip(CircleShape)
                        .background(if (session.isLoggedIn) CarColors.AccentGreen else Color(0xFF94A3B8)),
                )
            }
        }
    }
}

@Composable
private fun TopNavIconBtn(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    activeBg: Color,
    activeTint: Color,
    normalTint: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(if (selected) activeBg else Color.Transparent)
            .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (selected) activeTint else normalTint,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** 指定默认地图源为旧版外部 CarPlay 且尚未连接时的等待态覆盖层。 */
@Composable
private fun CarPlayWaitingOverlay(
    isLight: Boolean,
    carPlayLabel: String,
    carPlayPackage: String,
    connectionState: CarPlayConnectionState,
    hasNativeMap: Boolean,
    nativeMapLabel: String,
    canDirectLaunch: Boolean,
    onSwitchToNativeMap: () -> Unit,
    onDirectOpenCarPlay: () -> Unit,
    onRetryDetect: () -> Unit,
) {
    val bg = if (isLight) Color(0xFFF8FAFD) else Color(0xFF0B0F17)
    val cardBg = if (isLight) Color(0xFFFFFFFF) else Color(0xFF121825)
    val cardBorder = if (isLight) Color(0x180F172A) else Color.White.copy(alpha = 0.12f)
    val inkPrimary = if (isLight) Color(0xFF111827) else Color(0xFFF3F6FB)
    val inkSecondary = if (isLight) Color(0xFF526075) else Color(0xFF94A3B8)
    val primaryBtnBg = if (isLight) Color(0xFF111827) else Color(0xFFF3F6FB)
    val primaryBtnFg = if (isLight) Color.White else Color(0xFF0C121E)
    val secondaryBtnBg = if (isLight) Color(0x100F172A) else Color.White.copy(alpha = 0.09f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = cardBg,
            border = BorderStroke(1.dp, cardBorder),
            shadowElevation = 0.dp,
            modifier = Modifier.widthIn(max = 420.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(CarColors.AccentGreen.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = CarColors.AccentGreen,
                        strokeWidth = 2.4.dp,
                        modifier = Modifier.size(52.dp),
                    )
                    Icon(
                        imageVector = Icons.Rounded.DirectionsCar,
                        contentDescription = null,
                        tint = CarColors.AccentGreen,
                        modifier = Modifier.size(24.dp),
                    )
                }

                Text(
                    text = if (carPlayPackage.isBlank()) "尚未指定自带 CarPlay 应用" else "正在等待 $carPlayLabel 连接…",
                    color = inkPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )

                Text(
                    text = buildString {
                        if (carPlayPackage.isNotBlank()) {
                            append("目标应用：$carPlayPackage\n")
                        }
                        append(connectionState.reason.ifBlank { "连接 iPhone 后将自动热切显示，无需重绘桌面" })
                    },
                    color = inkSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(Modifier.height(2.dp))

                if (hasNativeMap) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = primaryBtnBg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onSwitchToNativeMap),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        ) {
                            Icon(Icons.Rounded.Map, contentDescription = null, tint = primaryBtnFg, modifier = Modifier.size(17.dp))
                            Text(
                                text = "一键切换回$nativeMapLabel",
                                color = primaryBtnFg,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (canDirectLaunch) {
                        Surface(
                            shape = RoundedCornerShape(11.dp),
                            color = secondaryBtnBg,
                            border = BorderStroke(0.75.dp, cardBorder),
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onDirectOpenCarPlay),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "直接打开 $carPlayLabel",
                                    color = inkPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(11.dp),
                        color = secondaryBtnBg,
                        border = BorderStroke(0.75.dp, cardBorder),
                        modifier = Modifier
                            .weight(if (canDirectLaunch) 0.72f else 1f)
                            .height(38.dp)
                            .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onRetryDetect),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = inkSecondary, modifier = Modifier.size(15.dp))
                            Text("重新检测", color = inkPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}
