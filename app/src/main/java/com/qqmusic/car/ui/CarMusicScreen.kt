package com.qqmusic.car.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.Window
import android.view.WindowInsets as AndroidWindowInsets
import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.qqmusic.car.R
import com.qqmusic.car.data.AlbumSummary
import com.qqmusic.car.data.AudioQuality
import com.qqmusic.car.data.DiagnosticItem
import com.qqmusic.car.data.DiagnosticStatus
import com.qqmusic.car.data.FormatUtils
import com.qqmusic.car.data.LyricLine
import com.qqmusic.car.data.PlaylistSummary
import com.qqmusic.car.data.QqMusicRepository
import com.qqmusic.car.data.QrLoginType
import com.qqmusic.car.data.SessionState
import com.qqmusic.car.data.Song
import com.qqmusic.car.player.PlaybackUiState
import com.qqmusic.car.player.RepeatMode
import com.qqmusic.car.spatial.SpatialLayout
import com.qqmusic.car.spatial.SpatialRoutingMode
import com.qqmusic.car.spatial.SpatialSchemeMode
import com.qqmusic.car.ui.components.CarCenteredLoading
import com.qqmusic.car.ui.components.CarCenteredMessage
import com.qqmusic.car.ui.components.LocalPlaybackVisualActive
import com.qqmusic.car.ui.components.SongQualityBadge
import com.qqmusic.car.ui.components.SongVipBadge
import com.qqmusic.car.ui.components.passthroughVerticalNestedScroll

private class StableSizeHolder(
    var widthPx: Float = 0f,
    var heightPx: Float = 0f,
)

private class PlaybackSnapshotHolder(
    var snapshot: PlaybackUiState,
)

private class TabFrozenHolder(
    var ui: CarUiState,
    var session: SessionState,
    var playback: PlaybackUiState,
)

/**
 * 根壳层极简领域状态切片（仅 20 个低频导航/外观/弹窗开关字段）：
 * 彻底隔断推荐流、歌单广场、搜索输入、榜单、缓存统计、热评、扫码状态等 120+ 高频业务字段变更向
 * `CarMusicRoot`、`BoxWithConstraints` 根级 Subcomposition、`LeftNavRail` 与 `AppleFloatingPlayerBar` 扩散重组！
 */
@Immutable
private data class RootShellSlice(
    val activeTab: CarTab,
    val homeLayoutMode: HomeLayoutMode,
    val appVisualTheme: AppVisualTheme,
    val appColorMode: AppColorMode,
    val nowPlayingTheme: NowPlayingTheme,
    val fullScreenLyricMode: Boolean,
    val sodaDrawerExpanded: Boolean,
    val showQueuePanel: Boolean,
    val showLoginDialog: Boolean,
    val showUpdateDialog: Boolean,
    val showQualityPicker: Boolean,
    val showCreatePlaylistDialog: Boolean,
    val isMutatingPlaylist: Boolean,
    val hasAddToPlaylistTarget: Boolean,
    val showPerfOverlay: Boolean,
    val perfOverlayMini: Boolean,
    val perfOverlayResetNonce: Int,
    val sheetDismissThresholdPct: Int,
    val hasUpdateBadge: Boolean,
    val activeBottomSheets: List<BottomSheetKind>,
)

private fun CarUiState.toRootShellSlice(): RootShellSlice = RootShellSlice(
    activeTab = activeTab,
    homeLayoutMode = homeLayoutMode,
    appVisualTheme = appVisualTheme,
    appColorMode = appColorMode,
    nowPlayingTheme = nowPlayingTheme,
    fullScreenLyricMode = fullScreenLyricMode,
    sodaDrawerExpanded = sodaDrawerExpanded,
    showQueuePanel = showQueuePanel,
    showLoginDialog = showLoginDialog,
    showUpdateDialog = showUpdateDialog,
    showQualityPicker = showQualityPicker,
    showCreatePlaylistDialog = showCreatePlaylistDialog,
    isMutatingPlaylist = isMutatingPlaylist,
    hasAddToPlaylistTarget = addToPlaylistTargetSong != null,
    showPerfOverlay = showPerfOverlay,
    perfOverlayMini = perfOverlayMini,
    perfOverlayResetNonce = perfOverlayResetNonce,
    sheetDismissThresholdPct = sheetDismissThresholdPct,
    hasUpdateBadge = availableUpdate != null,
    activeBottomSheets = if (bottomSheetOrder.isEmpty()) {
        emptyList()
    } else {
        bottomSheetOrder.filter { kind ->
            when (kind) {
                BottomSheetKind.ARTIST -> showArtistDialog
                BottomSheetKind.ALBUM -> showAlbumDialog && albumDialogTarget != null
                BottomSheetKind.PLAYLIST -> browsingPlaylist != null
                BottomSheetKind.DISCOVER_DETAIL -> discoverSection != DiscoverSection.HOME
                BottomSheetKind.SPATIAL -> showSpatialQuickDialog
                BottomSheetKind.COMMENTS -> showCommentsSheet
                BottomSheetKind.SIMILAR -> showSimilarSheet
            }
        }
    },
)

@Composable
fun CarMusicRoot(
    viewModel: CarMusicViewModel,
    embeddedInLauncherLeft: Boolean = false,
    embeddedLauncherOnRight: Boolean = false,
    externalNavRailProvided: Boolean = false,
    showEmbeddedExploreMenuPill: Boolean = false,
    applyWindowInsets: Boolean = true,
    launcherLeftRailWidth: Dp = 0.dp,
    launcherRailExtraTopContent: (@Composable () -> Unit)? = null,
    overrideIsLight: Boolean? = null,
    isSuspended: Boolean = false,
    directExploreSheetOnly: Boolean = false,
    directSheetPullModifier: Modifier = Modifier,
    directSheetDragging: Boolean = false,
    onDismissDirectExploreSheet: (() -> Unit)? = null,
    hostedInBottomSheet: Boolean = false,
    hostPerfOverlay: Boolean = true,
) {
    val context = LocalContext.current
    val perfLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(context, hostPerfOverlay, perfLifecycleOwner) {
        val win = if (hostPerfOverlay) findActivityWindow(context) else null
        if (hostPerfOverlay && perfLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            viewModel.attachPerfWindow(win)
        }
        val observer = LifecycleEventObserver { _, event ->
            if (!hostPerfOverlay) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> viewModel.attachPerfWindow(win)
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> viewModel.detachPerfWindow(win)
                else -> Unit
            }
        }
        perfLifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            perfLifecycleOwner.lifecycle.removeObserver(observer)
            if (hostPerfOverlay) {
                viewModel.detachPerfWindow(win)
            }
        }
    }

    // 根壳层仅订阅极简 RootShellSlice，业务数据加载/搜索/歌单/缓存更新零触发根树与 Subcomposition 重组
    val shell by remember(viewModel) {
        viewModel.uiState.map { it.toRootShellSlice() }.distinctUntilChanged()
    }.collectAsState(initial = viewModel.uiState.value.toRootShellSlice())
    val session by viewModel.sessionState.collectAsState()
    val playback by viewModel.playbackState.collectAsState()
    val audioEngineSummary = remember(
        playback.isPlaying,
        playback.activeQuality,
        playback.spatialDecision,
        playback.isNativeMultichannelSource,
        playback.activeSpatialEngine,
    ) {
        buildPerfAudioSummary(playback)
    }
    val ambientTargetColorState = rememberCoverAmbientTargetColor(playback.currentSong?.coverUrl)
    val ambientColorState = rememberCoverAmbientColor(targetColorState = ambientTargetColorState)
    val lifecycleOwner = LocalLifecycleOwner.current
    var isLifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> isLifecycleStarted = true
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> isLifecycleStarted = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var isBaseOccludedByStage by remember { mutableStateOf(shell.fullScreenLyricMode) }
    var isBaseOccludedBySheetRoot by remember { mutableStateOf(false) }
    var rootBackdropVisibleTopPx by remember { mutableFloatStateOf(-1f) }
    val isSodaMinimalRoot = shell.homeLayoutMode == HomeLayoutMode.SODA_IMMERSIVE
    val lyricConsumerId = remember(embeddedInLauncherLeft) {
        if (embeddedInLauncherLeft) "car_music_root_launcher" else "car_music_root_main"
    }
    // 汽水主页底层播放舞台被 100% 实底探索压屏窗完全覆盖期间同步停用 250ms 高精度歌词轮询，避免后台 4Hz 主线程唤醒
    val isSodaStageVisible = isSodaMinimalRoot && !isBaseOccludedBySheetRoot
    val needsHighPrecisionLyrics = isLifecycleStarted && !isSuspended && !directExploreSheetOnly &&
        (shell.fullScreenLyricMode || isSodaStageVisible) && !shell.nowPlayingTheme.isNoLyricPure
    DisposableEffect(lyricConsumerId, needsHighPrecisionLyrics) {
        viewModel.playbackEngine.setLyricTickerHighPrecision(needsHighPrecisionLyrics, lyricConsumerId)
        onDispose {
            viewModel.playbackEngine.setLyricTickerHighPrecision(false, lyricConsumerId)
        }
    }

    val systemInDark = isSystemInDarkTheme()
    val baseIsLight = shell.appColorMode.resolveIsLight(systemInDark)
    val effectiveIsLight = overrideIsLight ?: baseIsLight
    val appThemeSpec = remember(shell.appVisualTheme, effectiveIsLight) {
        appThemeSpecFor(shell.appVisualTheme, effectiveIsLight)
    }
    LaunchedEffect(appThemeSpec.isLight) {
        CarColors.setLightPalette(appThemeSpec.isLight)
    }
    LaunchedEffect(overrideIsLight, baseIsLight) {
        if (overrideIsLight == null) {
            com.qqmusic.car.carplay.EmbeddedCarPlayManager.setNightMode(!baseIsLight)
        }
    }
    DisposableEffect(overrideIsLight, shell.appColorMode, systemInDark) {
        CarColors.setLightPalette(effectiveIsLight)
        onDispose {
            if (overrideIsLight != null) {
                CarColors.setLightPalette(baseIsLight)
            }
        }
    }

    // 外层仅避让系统栏与刘海（坚决排除 IME 软键盘！防止键盘弹起压扁画布导致 scaledDensity 骤降、字号缩水与横竖屏误判）
    val nativeDensity = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(nativeDensity).toFloat()
    val isImeVisible = imeBottomPx > 0f
    val stableSizeHolder = remember { StableSizeHolder() }

    val rootInsets = when {
        !applyWindowInsets -> WindowInsets(0, 0, 0, 0)
        embeddedInLauncherLeft && embeddedLauncherOnRight ->
            WindowInsets.systemBars.union(WindowInsets.displayCutout)
                .only(WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End)
        embeddedInLauncherLeft && externalNavRailProvided && launcherLeftRailWidth <= 0.dp ->
            WindowInsets.systemBars.union(WindowInsets.displayCutout)
                .only(WindowInsetsSides.Top + WindowInsetsSides.Bottom)
        embeddedInLauncherLeft ->
            WindowInsets.systemBars.union(WindowInsets.displayCutout)
                .only(WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.Start)
        else ->
            WindowInsets.systemBars.union(WindowInsets.displayCutout)
    }
    val rootTopInsets = rootInsets.only(WindowInsetsSides.Top)
    val rootNonTopInsets = rootInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)

    val stageBackgroundOverride = LocalStageBackgroundOverride.current
    val hideNavBar = LocalHideSystemNavigationBar.current
    val hostView = LocalView.current
    LaunchedEffect(context, hostView, appThemeSpec.isLight, isSuspended, hideNavBar) {
        if (isSuspended) return@LaunchedEffect
        val window = findActivityWindow(context)
        if (window != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
            WindowCompat.getInsetsController(window, hostView).apply {
                isAppearanceLightStatusBars = appThemeSpec.isLight
                isAppearanceLightNavigationBars = appThemeSpec.isLight
                if (hideNavBar) {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.navigationBars())
                }
            }
        }
    }
    CompositionLocalProvider(
        LocalAppThemeSpec provides appThemeSpec,
        LocalEqLiveBadgeFlow provides viewModel.eqLiveBadgeState,
        LocalCarPlaySourceStateFlow provides viewModel.carPlaySourceBadgeState,
        LocalSwitchBackToQqMusic provides remember(viewModel) { { viewModel.switchBackToQqMusic() } },
        LocalEdgeToEdgeSheetInsets provides applyWindowInsets,
        LocalEdgeToEdgeSheetHorizontalInsets provides rootInsets.only(WindowInsetsSides.Horizontal),
        LocalSheetDismissThresholdPct provides shell.sheetDismissThresholdPct,
        LocalPlaybackVisualActive provides (isLifecycleStarted && !isSuspended),
        LocalStageAmbientTargetColor provides ambientTargetColorState,
    ) {
    Box(modifier = Modifier.fillMaxSize()) {
        CarAppRootBackdropLayer(
            spec = appThemeSpec,
            targetAmbientColor = ambientTargetColorState.value,
            isOccluded = isBaseOccludedByStage,
            occludedTopVisibleHeightPx = rootBackdropVisibleTopPx,
            stageBackgroundOverride = stageBackgroundOverride,
            modifier = Modifier.fillMaxSize(),
        )
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val rawWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val rawHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)

            // 仅在软键盘真实弹出时才通过 WindowManager IPC 读取 currentWindowMetrics，冷启首帧 0 IPC 开销
            val metricUnobscuredHeightPx = remember(context, rawWidthPx, rawHeightPx, isImeVisible) {
                if (isImeVisible && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val act = findActivity(context)
                    if (act != null) {
                        val metrics = act.windowManager.currentWindowMetrics
                        val sysInsets = metrics.windowInsets.getInsetsIgnoringVisibility(
                            AndroidWindowInsets.Type.systemBars() or AndroidWindowInsets.Type.displayCutout(),
                        )
                        (metrics.bounds.height() - sysInsets.top - sysInsets.bottom).toFloat().coerceAtLeast(1f)
                    } else {
                        rawHeightPx
                    }
                } else {
                    rawHeightPx
                }
            }

            // 键盘未弹出时持续刷新稳定尺寸；键盘弹出期间同宽锁死基准高度（普通持值器，避免组合期写 MutableState 触发二次重组）
            if (!isImeVisible) {
                stableSizeHolder.widthPx = rawWidthPx
                stableSizeHolder.heightPx = maxOf(rawHeightPx, metricUnobscuredHeightPx)
            } else if (stableSizeHolder.heightPx <= 0f || kotlin.math.abs(rawWidthPx - stableSizeHolder.widthPx) >= 48f) {
                stableSizeHolder.widthPx = rawWidthPx
                stableSizeHolder.heightPx = maxOf(rawHeightPx + imeBottomPx, metricUnobscuredHeightPx)
            }

            val stableWidthPx = rawWidthPx
            val stableHeightPx = if (isImeVisible) {
                maxOf(stableSizeHolder.heightPx, metricUnobscuredHeightPx, rawHeightPx + imeBottomPx)
            } else {
                rawHeightPx
            }
            val heightPx = rawHeightPx
            val aspect = stableWidthPx / stableHeightPx
            val isWideCarScreen = aspect >= 1.25f
            val isMiniPortraitWindow = aspect < 0.82f
            val nativeSmallestDp = minOf(stableWidthPx, stableHeightPx) / nativeDensity.density.coerceAtLeast(1f)
            val isPhoneLandscape = isWideCarScreen && nativeSmallestDp < 520f

            // 四档自适应等比基准画布：
            // 车机/平板横屏 1280×720 / 手机横屏 900×460（防手机横屏字过小）/ 半屏分屏 600×680 / 手机竖屏与车机右侧1/3小窗 432×680
            val designW = when {
                isPhoneLandscape -> 900f
                isWideCarScreen -> 1280f
                isMiniPortraitWindow -> 432f
                else -> 600f
            }
            val designH = when {
                isPhoneLandscape -> 460f
                isWideCarScreen -> 720f
                else -> 680f
            }
            val scaledDensity = minOf(stableWidthPx / designW, stableHeightPx / designH).coerceIn(0.85f, 4.0f)

            val adaptiveDensity = Density(density = scaledDensity, fontScale = 1f)
            CompositionLocalProvider(
                LocalDensity provides adaptiveDensity,
                LocalCarAdaptiveDensity provides adaptiveDensity,
            ) {
                val curSong = playback.currentSong

                // 全屏「正在播放」舞台 Sheet 状态机：唯一位置真相源（从底到顶滑入、顶部下拉 1:1 跟手退场、支持中途打断）
                val stageSheetOffsetY = remember { Animatable(if (shell.fullScreenLyricMode) 0f else heightPx) }
                var isStageMounted by remember { mutableStateOf(shell.fullScreenLyricMode) }
                var dismissFlingVelocity by remember { mutableFloatStateOf(0f) }

                LaunchedEffect(heightPx) {
                    if (!shell.fullScreenLyricMode && !isStageMounted) {
                        stageSheetOffsetY.snapTo(heightPx)
                    }
                }

                LaunchedEffect(shell.fullScreenLyricMode) {
                    if (shell.fullScreenLyricMode) {
                        dismissFlingVelocity = 0f
                        if (!isStageMounted) {
                            stageSheetOffsetY.snapTo(heightPx)
                            isStageMounted = true
                        }
                        stageSheetOffsetY.animateTo(
                            targetValue = 0f,
                            animationSpec = tween(
                                durationMillis = 380,
                                easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f),
                            ),
                        )
                    } else if (isStageMounted) {
                        val remaining = ((heightPx - stageSheetOffsetY.value) / heightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val speedFactor = if (dismissFlingVelocity > 900f) 0.68f else 1f
                        val exitMs = (280f * remaining * speedFactor).roundToInt().coerceIn(85, 280)
                        dismissFlingVelocity = 0f
                        stageSheetOffsetY.animateTo(
                            targetValue = heightPx,
                            animationSpec = tween(
                                durationMillis = exitMs,
                                easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f),
                            ),
                        )
                        isStageMounted = false
                    }
                }

                val suppressInnerBack = LocalSuppressInnerBackHandler.current
                BackHandler(enabled = !isSuspended && !suppressInnerBack && !directExploreSheetOnly && shell.fullScreenLyricMode) {
                    viewModel.toggleFullScreenLyric()
                }

                // iOS 风格底部压屏窗物理进度（L1 / 窄屏队列 / 汽水小屏探索压屏窗 / 设置二级压屏窗共同驱动后方主界面 1:1 缩小圆角漏顶）
                var bottomSheetL1Progress by remember { mutableFloatStateOf(0f) }
                var bottomSheetL2Progress by remember { mutableFloatStateOf(0f) }
                var compactQueueSheetProgress by remember { mutableFloatStateOf(0f) }
                var sodaCompactSheetProgress by remember { mutableFloatStateOf(0f) }
                var activeSettingsSheetModule by remember { mutableStateOf<SettingsModule?>(null) }
                var settingsSubSheetProgress by remember { mutableFloatStateOf(0f) }
                val activeBottomSheets = shell.activeBottomSheets
                LaunchedEffect(activeBottomSheets.size) {
                    if (activeBottomSheets.isEmpty()) {
                        bottomSheetL1Progress = 0f
                        bottomSheetL2Progress = 0f
                    } else if (activeBottomSheets.size == 1) {
                        bottomSheetL2Progress = 0f
                    }
                }
                LaunchedEffect(shell.showQueuePanel, shell.fullScreenLyricMode) {
                    if (!shell.showQueuePanel || shell.fullScreenLyricMode) {
                        compactQueueSheetProgress = 0f
                    }
                }
                LaunchedEffect(shell.sodaDrawerExpanded, shell.homeLayoutMode) {
                    if (!shell.sodaDrawerExpanded || shell.homeLayoutMode != HomeLayoutMode.SODA_IMMERSIVE) {
                        sodaCompactSheetProgress = 0f
                    }
                }
                LaunchedEffect(shell.activeTab, shell.sodaDrawerExpanded, isWideCarScreen, isSuspended) {
                    if (shell.activeTab != CarTab.SETTINGS || isWideCarScreen || isSuspended ||
                        (!directExploreSheetOnly && shell.homeLayoutMode == HomeLayoutMode.SODA_IMMERSIVE && !shell.sodaDrawerExpanded)
                    ) {
                        activeSettingsSheetModule = null
                        settingsSubSheetProgress = 0f
                    }
                }
                LaunchedEffect(activeSettingsSheetModule) {
                    if (activeSettingsSheetModule == null) {
                        settingsSubSheetProgress = 0f
                    }
                }

                val isSodaMinimal = shell.homeLayoutMode == HomeLayoutMode.SODA_IMMERSIVE
                val showSodaExploreSheet = !directExploreSheetOnly && isSodaMinimal && shell.sodaDrawerExpanded

                // 底层被全屏舞台覆盖（含桌面浮层挂起）时，连同最外层根背景一起休眠
                val isBaseOccludedByFullscreen by remember(isSuspended, shell.fullScreenLyricMode) {
                    derivedStateOf {
                        isSuspended || (shell.fullScreenLyricMode && isStageMounted && stageSheetOffsetY.value <= 1f)
                    }
                }
                // 底层被 100% 实底压屏窗完全落位覆盖且无上层缩放露边时（仅顶部露 ~10dp 窄边），
                // 冻结底层播放页进度/歌词流、硬件 Scissor 裁除下方不可见像素并移出无障碍树；
                // 若存在 L2 或上层压屏窗正在下拉/缩放，则立即恢复底层背景绘制，避免两侧色带露底。
                val hasL1ScaledByUpper by remember(showSodaExploreSheet) {
                    derivedStateOf {
                        (bottomSheetL2Progress > 0.002f) ||
                            (showSodaExploreSheet && (bottomSheetL1Progress > 0.002f || compactQueueSheetProgress > 0.002f || settingsSubSheetProgress > 0.002f)) ||
                            (compactQueueSheetProgress > 0.002f && bottomSheetL1Progress > 0.002f)
                    }
                }
                val isBaseOccludedBySheet by remember(showSodaExploreSheet) {
                    derivedStateOf {
                        !isStageMounted && !hasL1ScaledByUpper && (
                            (showSodaExploreSheet && sodaCompactSheetProgress >= 0.995f) ||
                                bottomSheetL1Progress >= 0.995f ||
                                compactQueueSheetProgress >= 0.995f ||
                                (!showSodaExploreSheet && settingsSubSheetProgress >= 0.995f)
                            )
                    }
                }
                // 宿主浮层挂起时立即结束空间音频与 EQ“对比原声”临时试听，避免切回桌面继续被 BYPASS（解决 P1-17）
                LaunchedEffect(isSuspended) {
                    if (isSuspended) {
                        viewModel.setSpatialBypassAudition(false)
                        viewModel.setEqBypassAudition(false)
                    }
                }
                val isBaseFullyOccluded = isBaseOccludedByFullscreen || isBaseOccludedBySheet
                val rootTopInsetPx = rootTopInsets.getTop(adaptiveDensity).toFloat()
                val sheetExposedTopPx = with(adaptiveDensity) { rootTopInsetPx + 52.dp.toPx() }
                LaunchedEffect(isBaseOccludedByFullscreen, isBaseOccludedBySheet, sheetExposedTopPx) {
                    isBaseOccludedByStage = isBaseOccludedByFullscreen
                    isBaseOccludedBySheetRoot = isBaseOccludedBySheet
                    rootBackdropVisibleTopPx = if (isBaseOccludedBySheet && !isBaseOccludedByFullscreen) sheetExposedTopPx else -1f
                }

                val frozenPlaybackHolder = remember { PlaybackSnapshotHolder(playback) }
                if (!isBaseFullyOccluded) {
                    frozenPlaybackHolder.snapshot = playback
                }
                val basePlayback = if (isBaseFullyOccluded) frozenPlaybackHolder.snapshot else playback
                val baseCurSong = basePlayback.currentSong
                val baseCurMid = baseCurSong?.mid
                val isBaseCurLiked by remember(viewModel, baseCurMid) {
                    viewModel.uiState.map { baseCurMid != null && baseCurMid in it.favoriteSongMids }.distinctUntilChanged()
                }.collectAsState(initial = baseCurMid != null && baseCurMid in viewModel.uiState.value.favoriteSongMids)

                // 压屏窗景深缩放复用静态固定圆角常量，彻底消除 60fps 每帧新建 RoundedCornerShape 重算 2.5K Outline 裁剪
                val sheetBackdropClipShape = remember { RoundedCornerShape(22.dp) }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val p = maxOf(
                                bottomSheetL1Progress,
                                compactQueueSheetProgress,
                                sodaCompactSheetProgress,
                                if (!showSodaExploreSheet) settingsSubSheetProgress else 0f,
                            ).coerceIn(0f, 1f)
                            if (p > 0.005f && !appThemeSpec.isLight) {
                                // 暗色态压屏窗展开景深底保持沉稳深炭；压屏窗完全落位时仅绘制顶部露边避免下方整屏 Overdraw
                                val scrim = Color(0xFF06080E).copy(alpha = p)
                                if (isBaseOccludedBySheet) {
                                    drawRect(
                                        color = scrim,
                                        size = Size(size.width, sheetExposedTopPx.coerceAtMost(size.height)),
                                    )
                                } else {
                                    drawRect(color = scrim)
                                }
                            }
                        },
                ) {
                    // 底层主界面常驻保活：顶部状态栏安全区下沉至内部控件与导航内容层，
                    // 使全 8 套播放页皮肤背景、海平剧照与左侧栏全出血直通屏幕最顶边 `y = 0`（系统状态栏完全透明）
                    val baseVisualActive = LocalPlaybackVisualActive.current && !isBaseFullyOccluded
                    CompositionLocalProvider(LocalPlaybackVisualActive provides baseVisualActive) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(rootNonTopInsets)
                            .then(
                                if (isBaseFullyOccluded) Modifier.clearAndSetSemantics {} else Modifier
                            )
                            .graphicsLayer {
                                val stageFrac = if (isStageMounted) {
                                    (1f - stageSheetOffsetY.value / heightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                                val sheetFrac = if (!isStageMounted) {
                                    maxOf(
                                        bottomSheetL1Progress,
                                        compactQueueSheetProgress,
                                        sodaCompactSheetProgress,
                                        if (!showSodaExploreSheet) settingsSubSheetProgress else 0f,
                                    ).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                                if (sheetFrac > 0.002f) {
                                    transformOrigin = TransformOrigin(0.5f, 0f)
                                    scaleX = 1f - 0.062f * sheetFrac
                                    scaleY = 1f - 0.045f * sheetFrac
                                    translationY = 4.dp.toPx() * sheetFrac
                                    shape = sheetBackdropClipShape
                                    clip = true
                                } else if (stageFrac > 0.002f) {
                                    transformOrigin = TransformOrigin(0.5f, 0f)
                                    val bgScale = 1f - 0.044f * stageFrac
                                    scaleX = bgScale
                                    scaleY = bgScale
                                }
                            }
                            .drawWithContent {
                                if (isBaseOccludedByFullscreen) {
                                    // 全屏舞台 100% 覆盖底层时跳过底层全部 GPU 绘制命令
                                    return@drawWithContent
                                }
                                if (isBaseOccludedBySheet) {
                                    // 100% 实底压屏窗完全落位时，通过硬件 Scissor 仅渲染顶部露出的 ~52dp 圆角头边，
                                    // 直接剔除下方 90%+ 被遮盖区域的底层播放舞台与歌词绘制（下拉瞬间自动解除裁剪）
                                    val exposedBottomPx = rootTopInsetPx + 52.dp.toPx()
                                    clipRect(bottom = exposedBottomPx) {
                                        this@drawWithContent.drawContent()
                                    }
                                } else {
                                    drawContent()
                                }
                            },
                    ) {
                        if (directExploreSheetOnly) {
                            // 桌面迷你浮卡直达模式（如点击设置齿轮 / 歌单 / 搜索）：
                            // 单层直出探索与设置页，不渲染底层播放器也不叠双层压屏窗，拖拽顶栏或点 ✕ 一步回到桌面！
                            val hasUpperSheetOverDirect = activeSettingsSheetModule != null || activeBottomSheets.isNotEmpty() || shell.showQueuePanel
                            val directSheetDraggingState = androidx.compose.runtime.rememberUpdatedState(directSheetDragging)
                            val directPullScope = remember(directSheetPullModifier, onDismissDirectExploreSheet, hasUpperSheetOverDirect) {
                                PullDismissScope(
                                    pullHandleModifier = directSheetPullModifier,
                                    isDraggingProvider = { directSheetDraggingState.value },
                                    dismissAnimated = { onDismissDirectExploreSheet?.invoke() },
                                    isEnterSettled = true,
                                    isCoveredByUpperSheet = hasUpperSheetOverDirect,
                                )
                            }
                            SodaHomeBottomSheetContent(
                                session = session,
                                pullScope = directPullScope,
                                isCompact = !isWideCarScreen,
                                onOpenLoginDialog = viewModel::openLoginDialog,
                                navBar = {
                                    CompactTopNavBar(
                                        activeTab = shell.activeTab,
                                        session = session,
                                        hasUpdateBadge = shell.hasUpdateBadge,
                                        showAvatar = false,
                                        onSelectTab = viewModel::selectTab,
                                        onOpenLoginDialog = viewModel::openLoginDialog,
                                    )
                                },
                            ) {
                                CenterContentPaneHost(
                                    session = session,
                                    playback = playback,
                                    viewModel = viewModel,
                                    activeSettingsSheetModule = activeSettingsSheetModule,
                                    onOpenSettingsModuleSheet = { activeSettingsSheetModule = it },
                                )
                            }
                        } else if (isSodaMinimal) {
                            // 汽水极简主页模式：仅在嵌入舞台叶子内订阅 uiState
                            val virtualWidthDp = stableWidthPx / scaledDensity
                            val hasLauncherRail = launcherLeftRailWidth > 0.dp
                            val expandTopMenu = !hasLauncherRail &&
                                !showEmbeddedExploreMenuPill &&
                                isWideCarScreen &&
                                !isPhoneLandscape &&
                                virtualWidthDp >= 1060f
                            val hasUpdateBadge = if (showEmbeddedExploreMenuPill) false else shell.hasUpdateBadge
                            val hideExplorePill = !showEmbeddedExploreMenuPill && (hasLauncherRail || externalNavRailProvided)
                            val embeddedNavConfig = remember(expandTopMenu, hasUpdateBadge, hideExplorePill, viewModel) {
                                EmbeddedHomeNavConfig(
                                    expandTopMenu = expandTopMenu,
                                    hasUpdateBadge = hasUpdateBadge,
                                    hideExplorePill = hideExplorePill,
                                    onOpenTab = { tab -> viewModel.openSodaDrawer(tab) },
                                )
                            }

                            CompositionLocalProvider(
                                LocalEmbeddedHomeNavConfig provides embeddedNavConfig,
                                LocalStageTopSafeInsets provides rootTopInsets,
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    EmbeddedSodaStageHost(
                                        viewModel = viewModel,
                                        session = session,
                                        basePlayback = basePlayback,
                                        ambientColorState = ambientColorState,
                                        isLiked = isBaseCurLiked,
                                        occluded = isBaseFullyOccluded,
                                        stageHeightPx = heightPx,
                                        hostedInBottomSheet = hostedInBottomSheet,
                                        directSheetPullModifier = directSheetPullModifier,
                                        leftClearance = launcherLeftRailWidth,
                                        isWideCarScreen = isWideCarScreen,
                                    )
                                }
                            }
                        } else if (isWideCarScreen && !showEmbeddedExploreMenuPill) {
                            // YesPlayMusic × Apple Music 极简双区架构：黑曜石贴边极窄侧栏 / 雾面磨砂悬浮圆角磨砂柱 + 右侧超宽幅主舞台
                            Row(modifier = Modifier.fillMaxSize()) {
                                if (launcherLeftRailWidth <= 0.dp) {
                                    LeftNavRail(
                                        activeTab = shell.activeTab,
                                        session = session,
                                        isPlaying = basePlayback.isPlaying,
                                        hasUpdateBadge = shell.hasUpdateBadge,
                                        onSelectTab = viewModel::selectTab,
                                        onOpenLoginDialog = viewModel::openLoginDialog,
                                        contentTopInsets = if (appThemeSpec.navRailFloating) WindowInsets(0, 0, 0, 0) else rootTopInsets,
                                        modifier = if (appThemeSpec.navRailFloating) {
                                            Modifier
                                                .windowInsetsPadding(rootTopInsets)
                                                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp)
                                                .width(62.dp)
                                                .fillMaxHeight()
                                        } else {
                                            Modifier
                                                .width(68.dp)
                                                .fillMaxHeight()
                                        },
                                    )

                                    if (!appThemeSpec.navRailFloating) {
                                        Box(
                                            modifier = Modifier
                                                .width(0.75.dp)
                                                .fillMaxHeight()
                                                .background(appThemeSpec.dividerFaint),
                                        )
                                    }
                                } else {
                                    Spacer(Modifier.width(launcherLeftRailWidth))
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .windowInsetsPadding(rootTopInsets)
                                        .imePadding(),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer(),
                                    ) {
                                        CenterContentPaneHost(
                                            session = session,
                                            playback = basePlayback,
                                            viewModel = viewModel,
                                            activeSettingsSheetModule = activeSettingsSheetModule,
                                            onOpenSettingsModuleSheet = { activeSettingsSheetModule = it },
                                        )
                                    }

                                    // 车机优先积木胶囊悬浮播控岛（独立 RenderNode + 稳定方法引用，1Hz 进度零联动重绘首页）
                                    if (!isImeVisible) {
                                        val onOpenQualityStable = remember(viewModel) { { viewModel.setShowQualityPicker(true) } }
                                        val onTogglePlayStable = remember(viewModel) { { viewModel.togglePlayPause() } }
                                        val onPrevStable = remember(viewModel) { { viewModel.skipPrevious() } }
                                        val onNextStable = remember(viewModel) { { viewModel.skipNext() } }
                                        val onSeekStable = remember(viewModel) { { pos: Long -> viewModel.seekTo(pos) } }
                                        val onCycleRepeatStable = remember(viewModel) { { viewModel.playbackEngine.cycleRepeatMode() } }
                                        AppleFloatingPlayerBar(
                                            playback = basePlayback,
                                            progressFlow = viewModel.playbackProgress,
                                            progressActive = !isBaseFullyOccluded,
                                            ambientColorState = ambientColorState,
                                            preferredQuality = session.effectivePreferredQuality,
                                            isLiked = isBaseCurLiked,
                                            isCompact = false,
                                            onExpandNowPlaying = viewModel::toggleFullScreenLyric,
                                            onOpenQualityPicker = onOpenQualityStable,
                                            onOpenSpatial = viewModel::openSpatialQuickDialog,
                                            onToggleFavorite = { baseCurSong?.let(viewModel::toggleFavorite) },
                                            onTogglePlay = onTogglePlayStable,
                                            onPrev = onPrevStable,
                                            onNext = onNextStable,
                                            onSeek = onSeekStable,
                                            onCycleRepeat = onCycleRepeatStable,
                                            onToggleQueue = viewModel::toggleQueuePanel,
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .graphicsLayer()
                                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                        )
                                    }
                                }
                            }
                        } else {
                            // Flyme Auto 分屏 / 右侧竖长小窗专属自适应布局（通透顶栏 + 满幅内容 + 底部双层/紧凑播控）
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .windowInsetsPadding(rootTopInsets)
                                    .padding(start = launcherLeftRailWidth)
                                    .imePadding(),
                            ) {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    if ((!externalNavRailProvided || showEmbeddedExploreMenuPill) && launcherLeftRailWidth <= 0.dp) {
                                        if (showEmbeddedExploreMenuPill) {
                                            ClassicEmbeddedMenuTopBar(
                                                activeTab = shell.activeTab,
                                                onSelectTab = viewModel::selectTab,
                                            )
                                        } else {
                                            Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                                CompactTopNavBar(
                                                    activeTab = shell.activeTab,
                                                    session = session,
                                                    hasUpdateBadge = shell.hasUpdateBadge,
                                                    showAvatar = true,
                                                    onSelectTab = viewModel::selectTab,
                                                    onOpenLoginDialog = viewModel::openLoginDialog,
                                                )
                                            }
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth(),
                                    ) {
                                        CenterContentPaneHost(
                                            session = session,
                                            playback = basePlayback,
                                            viewModel = viewModel,
                                            activeSettingsSheetModule = activeSettingsSheetModule,
                                            onOpenSettingsModuleSheet = { activeSettingsSheetModule = it },
                                        )
                                    }
                                }

                                if (!isImeVisible) {
                                    AppleFloatingPlayerBar(
                                        playback = basePlayback,
                                        progressFlow = viewModel.playbackProgress,
                                        progressActive = !isBaseFullyOccluded,
                                        ambientColorState = ambientColorState,
                                        preferredQuality = session.effectivePreferredQuality,
                                        isLiked = isBaseCurLiked,
                                        isCompact = true,
                                        onExpandNowPlaying = viewModel::toggleFullScreenLyric,
                                        onOpenQualityPicker = { viewModel.setShowQualityPicker(true) },
                                        onOpenSpatial = viewModel::openSpatialQuickDialog,
                                        onToggleFavorite = { baseCurSong?.let(viewModel::toggleFavorite) },
                                        onTogglePlay = { viewModel.togglePlayPause() },
                                        onPrev = { viewModel.skipPrevious() },
                                        onNext = { viewModel.skipNext() },
                                        onSeek = { viewModel.seekTo(it) },
                                        onCycleRepeat = { viewModel.playbackEngine.cycleRepeatMode() },
                                        onToggleQueue = viewModel::toggleQueuePanel,
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(horizontal = 10.dp, vertical = 10.dp),
                                    )
                                }
                            }
                        }

                        // 三栏模式 · 无圆角、无边框、上敛下融一体化音乐侧边栏：
                        // 挂载在底层主界面容器内（严格位于所有压屏窗、全屏舞台与弹窗之下），常态与播放舞台浑然一体，
                        // 弹出任何设置/探索/队列/详情压屏窗或居中弹窗时，弹窗均完整浮于侧边栏之上、零层级倒挂。
                        if (launcherLeftRailWidth > 0.dp && !directExploreSheetOnly) {
                            val isSodaMode = shell.homeLayoutMode == HomeLayoutMode.SODA_IMMERSIVE
                            val highlightTab = if (isSodaMode) shell.sodaDrawerExpanded else !shell.fullScreenLyricMode
                            LeftNavRail(
                                activeTab = shell.activeTab,
                                session = session,
                                isPlaying = basePlayback.isPlaying,
                                hasUpdateBadge = shell.hasUpdateBadge,
                                highlightActiveTab = highlightTab,
                                forceFloatingCapsule = false,
                                seamlessImmersive = true,
                                onBrandClick = {
                                    if (isSodaMode && shell.sodaDrawerExpanded) {
                                        viewModel.closeSodaDrawer()
                                    } else {
                                        viewModel.selectTab(CarTab.DISCOVER)
                                    }
                                },
                                onSelectTab = { tab ->
                                    if (isSodaMode) {
                                        if (shell.sodaDrawerExpanded && shell.activeTab == tab) {
                                            viewModel.closeSodaDrawer()
                                        } else {
                                            viewModel.openSodaDrawer(tab)
                                        }
                                    } else {
                                        if (shell.fullScreenLyricMode) {
                                            viewModel.toggleFullScreenLyric()
                                        }
                                        viewModel.selectTab(tab)
                                    }
                                },
                                onOpenLoginDialog = viewModel::openLoginDialog,
                                extraTopContent = launcherRailExtraTopContent,
                                contentTopInsets = rootTopInsets,
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .fillMaxHeight()
                                    .width(launcherLeftRailWidth),
                            )
                        }
                    }
                    }

                    // 全屏舞台叠加层（景深压暗幕布 + 从底到顶滑入 & 顶部下拉 1:1 跟手返回）
                    if (isStageMounted && !directExploreSheetOnly) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val openFrac = (1f - stageSheetOffsetY.value / heightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                                    alpha = openFrac * if (appThemeSpec.isLight) 0.06f else 0.62f
                                }
                                .background(Color.Black)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {},
                                ),
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .windowInsetsPadding(rootNonTopInsets)
                                .graphicsLayer {
                                    val p = bottomSheetL1Progress.coerceIn(0f, 1f)
                                    if (p > 0.002f) {
                                        transformOrigin = TransformOrigin(0.5f, 0f)
                                        scaleX = 1f - 0.062f * p
                                        scaleY = 1f - 0.045f * p
                                        translationY = 4.dp.toPx() * p
                                        shape = sheetBackdropClipShape
                                        clip = true
                                    }
                                },
                        ) {
                            CompositionLocalProvider(LocalStageTopSafeInsets provides rootTopInsets) {
                                FullscreenStageOverlayHost(
                                    viewModel = viewModel,
                                    session = session,
                                    playback = playback,
                                    ambientColorState = ambientColorState,
                                    sheetOffsetY = stageSheetOffsetY,
                                    stageHeightPx = heightPx,
                                    isWideCarScreen = isWideCarScreen,
                                    onDismissBySwipe = { velocityY ->
                                        dismissFlingVelocity = velocityY
                                        if (shell.fullScreenLyricMode) {
                                            viewModel.toggleFullScreenLyric()
                                        }
                                    },
                                )
                            }
                        }
                    }

                    // 汽水极简模式 · 全尺寸统一无边框 100% 实底 iOS 探索压屏窗：
                    if (showSodaExploreSheet) {
                        CarStackedBottomSheetLayer(
                            stackIndex = 0,
                            isTopLayer = activeBottomSheets.isEmpty() && !shell.showQueuePanel && activeSettingsSheetModule == null,
                            isSuspended = isSuspended,
                            ambientColorState = ambientColorState,
                            nowPlayingTheme = shell.nowPlayingTheme,
                            isFromNowPlaying = false,
                            aboveProgressProvider = {
                                maxOf(bottomSheetL1Progress, compactQueueSheetProgress, settingsSubSheetProgress).coerceIn(0f, 1f)
                            },
                            onProgressChanged = { p -> sodaCompactSheetProgress = p },
                            onDismissRequest = viewModel::closeSodaDrawer,
                        ) { pullScope, isCompactSheet ->
                            SodaHomeBottomSheetContent(
                                session = session,
                                pullScope = pullScope,
                                isCompact = isCompactSheet || !isWideCarScreen,
                                onOpenLoginDialog = viewModel::openLoginDialog,
                                navBar = {
                                    CompactTopNavBar(
                                        activeTab = shell.activeTab,
                                        session = session,
                                        hasUpdateBadge = shell.hasUpdateBadge,
                                        showAvatar = false,
                                        onSelectTab = viewModel::selectTab,
                                        onOpenLoginDialog = viewModel::openLoginDialog,
                                    )
                                },
                            ) {
                                CenterContentPaneHost(
                                    session = session,
                                    playback = playback,
                                    viewModel = viewModel,
                                    activeSettingsSheetModule = activeSettingsSheetModule,
                                    onOpenSettingsModuleSheet = { activeSettingsSheetModule = it },
                                )
                            }
                        }
                    }

                    // 全站统一压屏窗栈 · 设置二级子页
                    activeSettingsSheetModule?.let { settingsMod ->
                        key(settingsMod) {
                            CarStackedBottomSheetLayer(
                                stackIndex = if (showSodaExploreSheet) 1 else 0,
                                isTopLayer = activeBottomSheets.isEmpty() && !shell.showQueuePanel,
                                isSuspended = isSuspended,
                                ambientColorState = ambientColorState,
                                nowPlayingTheme = shell.nowPlayingTheme,
                                isFromNowPlaying = false,
                                aboveProgressProvider = {
                                    maxOf(
                                        if (activeBottomSheets.isNotEmpty()) bottomSheetL1Progress else 0f,
                                        compactQueueSheetProgress,
                                    ).coerceIn(0f, 1f)
                                },
                                onProgressChanged = { p -> settingsSubSheetProgress = p },
                                onDismissRequest = { activeSettingsSheetModule = null },
                                isNestedInDirectSheet = directExploreSheetOnly,
                            ) { pullScope, _ ->
                                CarStandardBottomSheetScaffold(
                                    title = settingsMod.title,
                                    pullScope = pullScope,
                                ) {
                                    SettingsSheetDetailHost(
                                        module = settingsMod,
                                        viewModel = viewModel,
                                        session = session,
                                        audioEngineSummary = audioEngineSummary,
                                    )
                                }
                            }
                        }
                    }

                    // 首页 / 汽水极简 / 四套无歌词皮肤悬浮播放队列压屏窗（统一压屏栈层级与返回键仲裁，防止上层弹窗被抢占）
                    val showQueueOverlay = shell.showQueuePanel && (!shell.fullScreenLyricMode || shell.nowPlayingTheme.usesOverlaySheets)
                    val baseStackOffset = (if (showSodaExploreSheet) 1 else 0) + (if (activeSettingsSheetModule != null) 1 else 0)
                    QueueDrawerOverlayHost(
                        visible = showQueueOverlay,
                        viewModel = viewModel,
                        playback = playback,
                        preferredQuality = session.effectivePreferredQuality,
                        ambientColorState = ambientColorState,
                        stackIndex = baseStackOffset,
                        isTopLayer = activeBottomSheets.isEmpty(),
                        isSuspended = isSuspended,
                        aboveProgressProvider = { if (activeBottomSheets.isNotEmpty()) bottomSheetL1Progress else 0f },
                        onCompactSheetProgressChanged = { p -> compactQueueSheetProgress = p },
                    )

                    // iOS 风格多层叠加底部弹窗栈（歌手 / 专辑 / 公开歌单 / 首页合集与我的歌单 / 全景声 / 评论 / 相似歌曲）
                    val businessSheetBaseOffset = baseStackOffset + (if (showQueueOverlay) 1 else 0)
                    activeBottomSheets.forEachIndexed { idx, kind ->
                        key(kind) {
                            val isTop = idx == activeBottomSheets.lastIndex
                            val isCoveredStable = !isTop && (idx == 0 && activeBottomSheets.size > 1 && bottomSheetL2Progress >= 0.995f)
                            val onDismissKind: () -> Unit = when (kind) {
                                BottomSheetKind.ARTIST -> viewModel::dismissArtistDialog
                                BottomSheetKind.ALBUM -> viewModel::dismissAlbumDialog
                                BottomSheetKind.PLAYLIST -> viewModel::closeBrowsingPlaylist
                                BottomSheetKind.DISCOVER_DETAIL -> viewModel::dismissDiscoverDetailSheet
                                BottomSheetKind.SPATIAL -> viewModel::dismissSpatialQuickDialog
                                BottomSheetKind.COMMENTS -> viewModel::dismissCommentsSheet
                                BottomSheetKind.SIMILAR -> viewModel::dismissSimilarSheet
                            }
                            CarStackedBottomSheetLayer(
                                stackIndex = idx + businessSheetBaseOffset,
                                isTopLayer = isTop,
                                isSuspended = isSuspended,
                                ambientColorState = ambientColorState,
                                nowPlayingTheme = shell.nowPlayingTheme,
                                isFromNowPlaying = isStageMounted,
                                aboveProgressProvider = { if (idx == 0 && activeBottomSheets.size > 1) bottomSheetL2Progress else 0f },
                                onProgressChanged = { p ->
                                    if (idx == 0) bottomSheetL1Progress = p else bottomSheetL2Progress = p
                                },
                                onDismissRequest = onDismissKind,
                                isNestedInDirectSheet = directExploreSheetOnly,
                            ) { pullScope, isCompactSheet ->
                                BottomSheetKindHost(
                                    kind = kind,
                                    viewModel = viewModel,
                                    session = session,
                                    playback = playback,
                                    pullScope = pullScope,
                                    isCompactSheet = isCompactSheet,
                                    isFrozen = isSuspended || isCoveredStable,
                                )
                            }
                        }
                    }

                    // Sonner 风格非阻塞悬浮轻提示胶囊（独立订阅 toastMessage 流，置顶于所有压屏窗之上，弹/消 Toast 0 根树重组）
                    ToastOverlayHost(
                        toastFlow = viewModel.toastMessage,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = if (shell.fullScreenLyricMode) 82.dp else 90.dp),
                    )

                    // 实时性能监控悬浮窗（置顶于所有压屏窗之上；桌面模式下由 B1FeatherLauncherScreen 全屏最顶层统一托管）
                    if (hostPerfOverlay && shell.showPerfOverlay) {
                        CarPerfFloatingOverlay(
                            perfFlow = viewModel.perfState,
                            isMini = shell.perfOverlayMini,
                            audioEngineSummary = audioEngineSummary,
                            resetPositionNonce = shell.perfOverlayResetNonce,
                            onToggleMini = viewModel::togglePerfOverlayMini,
                            onResetPeaks = viewModel::resetPerfPeaks,
                            onClose = { viewModel.setPerfOverlayVisible(false) },
                        )
                    }

                    if (shell.showLoginDialog) {
                        LoginDialogHost(viewModel = viewModel, session = session)
                    }

                    if (shell.showUpdateDialog) {
                        UpdateDialogHost(viewModel = viewModel)
                    }

                    if (shell.showQualityPicker) {
                        QualityPickerDialog(
                            session = session,
                            activeQuality = playback.activeQuality,
                            currentSong = playback.currentSong,
                            onSelect = viewModel::setPreferredQuality,
                            onOpenSettings = {
                                viewModel.setShowQualityPicker(false)
                                viewModel.selectTab(CarTab.SETTINGS)
                            },
                            onDismiss = { viewModel.setShowQualityPicker(false) },
                        )
                    }

                    if (shell.showCreatePlaylistDialog) {
                        CreatePlaylistDialog(
                            isBusy = shell.isMutatingPlaylist,
                            onCreate = viewModel::createPlaylist,
                            onDismiss = viewModel::dismissCreatePlaylistDialog,
                        )
                    }

                    if (shell.hasAddToPlaylistTarget) {
                        AddToPlaylistDialogHost(viewModel = viewModel)
                    }
                }
            }
        }
    }
    }
}

// ---- 根壳层独立领域叶子订阅宿主（彻底隔离 148 字段 uiState，零顶层联动重组） ----

@Immutable
private data class CenterRouteSlice(
    val activeTab: CarTab,
)

private fun CarUiState.toCenterRouteSlice(): CenterRouteSlice = CenterRouteSlice(
    activeTab = activeTab,
)

@Composable
private fun CenterContentPaneHost(
    session: SessionState,
    playback: PlaybackUiState,
    viewModel: CarMusicViewModel,
    activeSettingsSheetModule: SettingsModule? = null,
    onOpenSettingsModuleSheet: (SettingsModule) -> Unit = {},
) {
    // 路由壳仅订阅 CenterRouteSlice：具体每个保活 Tab 仅在可见时订阅自身 uiState，隐藏期 0 参数比对与 0 重组！
    val route by remember(viewModel) {
        viewModel.uiState.map { it.toCenterRouteSlice() }.distinctUntilChanged()
    }.collectAsState(initial = viewModel.uiState.value.toCenterRouteSlice())
    CenterContentPane(
        route = route,
        session = session,
        playback = playback,
        viewModel = viewModel,
        activeSettingsSheetModule = activeSettingsSheetModule,
        onOpenSettingsModuleSheet = onOpenSettingsModuleSheet,
    )
}

@Composable
private fun EmbeddedSodaStageHost(
    viewModel: CarMusicViewModel,
    session: SessionState,
    basePlayback: PlaybackUiState,
    ambientColorState: State<Color>,
    isLiked: Boolean,
    occluded: Boolean,
    stageHeightPx: Float,
    hostedInBottomSheet: Boolean,
    directSheetPullModifier: Modifier,
    leftClearance: Dp,
    isWideCarScreen: Boolean,
) {
    // 被压屏窗完全覆盖期间直接断开 148 字段 uiState 订阅并冻结快照，避免滑首页或切歌时底层舞台无效重组
    val liveUi = if (!occluded) viewModel.uiState.collectAsState().value else remember { viewModel.uiState.value }
    val frozenUi = remember { mutableStateOf(liveUi) }
    if (!occluded) frozenUi.value = liveUi
    val ui = frozenUi.value
    val embeddedOffsetY = remember { Animatable(0f) }
    val baseCurSong = basePlayback.currentSong
    val quickStartAction: () -> Unit = {
        if (ui.guessSongs.isNotEmpty() || ui.forYouSongs.isNotEmpty()) {
            viewModel.playGuessRadio(0)
        } else if (ui.daily30Songs.isNotEmpty()) {
            viewModel.playFromList(ui.daily30Songs, 0)
        } else if (ui.chartSongs.isNotEmpty()) {
            viewModel.playFromList(ui.chartSongs, 0)
        } else {
            viewModel.openSodaDrawer(CarTab.DISCOVER)
        }
    }
    AppleNowPlayingStage(
        ui = ui,
        playback = basePlayback,
        progressFlow = viewModel.playbackProgress,
        lyricIndexFlow = viewModel.playbackLyricIndex,
        ambientColorState = ambientColorState,
        preferredQuality = session.effectivePreferredQuality,
        nowPlayingTheme = ui.nowPlayingTheme,
        displayMode = ui.nowPlayingDisplayMode,
        lyricBlurEnabled = ui.nowPlayingLyricBlur,
        isLiked = isLiked,
        favoriteSongMids = ui.favoriteSongMids,
        sheetOffsetY = embeddedOffsetY,
        stageHeightPx = stageHeightPx,
        onClose = {},
        onDismissBySwipe = {},
        onSelectTheme = viewModel::setNowPlayingTheme,
        onSelectDisplayMode = viewModel::setNowPlayingDisplayMode,
        onToggleLyricBlur = viewModel::setNowPlayingLyricBlur,
        onOpenQualityPicker = { viewModel.setShowQualityPicker(true) },
        onOpenSpatial = viewModel::openSpatialQuickDialog,
        onOpenAlbum = { baseCurSong?.let(viewModel::openAlbumDialogFromSong) },
        onOpenArtist = viewModel::openArtistDialog,
        onToggleFavorite = { baseCurSong?.let(viewModel::toggleFavorite) },
        onAddToPlaylist = { baseCurSong?.let(viewModel::openAddToPlaylistPicker) },
        onToggleSongFavorite = viewModel::toggleFavorite,
        onAddSongToPlaylist = viewModel::openAddToPlaylistPicker,
        onRemoveQueueAt = viewModel::removeFromQueue,
        onSelectQueueIndex = viewModel::selectStageQueueIndex,
        onLoadSimilarSongs = viewModel::loadSimilarSongsFor,
        onLoadComments = viewModel::loadCommentsFor,
        onPlaySimilarSong = { idx -> viewModel.playFromList(ui.similarSongs, idx) },
        onTogglePlay = { viewModel.togglePlayPause() },
        onNext = { viewModel.skipNext() },
        onPrev = { viewModel.skipPrevious() },
        onSeek = { viewModel.seekTo(it) },
        onCycleRepeat = { viewModel.playbackEngine.cycleRepeatMode() },
        isEmbeddedHome = true,
        disableVerticalSwipeTrack = hostedInBottomSheet,
        externalPullDownDismissModifier = if (hostedInBottomSheet) directSheetPullModifier else null,
        leftRailClearance = leftClearance,
        isWideHostScreen = isWideCarScreen,
        isDrawerOpen = ui.sodaDrawerExpanded,
        onOpenHomeDrawer = { viewModel.openSodaDrawer(CarTab.DISCOVER) },
        onOpenCommentsSheet = viewModel::openCommentsSheet,
        onOpenSimilarSheet = viewModel::openSimilarSheet,
        onOpenQueueSheet = viewModel::toggleQueuePanel,
        onQuickStartRadio = quickStartAction,
    )
}

@Composable
private fun FullscreenStageOverlayHost(
    viewModel: CarMusicViewModel,
    session: SessionState,
    playback: PlaybackUiState,
    ambientColorState: State<Color>,
    sheetOffsetY: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    stageHeightPx: Float,
    isWideCarScreen: Boolean,
    onDismissBySwipe: (Float) -> Unit,
) {
    val ui by viewModel.uiState.collectAsState()
    val curSong = playback.currentSong
    val isCurLiked = curSong != null && curSong.mid in ui.favoriteSongMids
    AppleNowPlayingStage(
        ui = ui,
        playback = playback,
        progressFlow = viewModel.playbackProgress,
        lyricIndexFlow = viewModel.playbackLyricIndex,
        ambientColorState = ambientColorState,
        preferredQuality = session.effectivePreferredQuality,
        nowPlayingTheme = ui.nowPlayingTheme,
        displayMode = ui.nowPlayingDisplayMode,
        lyricBlurEnabled = ui.nowPlayingLyricBlur,
        isLiked = isCurLiked,
        favoriteSongMids = ui.favoriteSongMids,
        sheetOffsetY = sheetOffsetY,
        stageHeightPx = stageHeightPx,
        onClose = viewModel::toggleFullScreenLyric,
        onDismissBySwipe = onDismissBySwipe,
        onSelectTheme = viewModel::setNowPlayingTheme,
        onSelectDisplayMode = viewModel::setNowPlayingDisplayMode,
        onToggleLyricBlur = viewModel::setNowPlayingLyricBlur,
        onOpenQualityPicker = { viewModel.setShowQualityPicker(true) },
        onOpenSpatial = viewModel::openSpatialQuickDialog,
        onOpenAlbum = { curSong?.let(viewModel::openAlbumDialogFromSong) },
        onOpenArtist = viewModel::openArtistDialog,
        onToggleFavorite = { curSong?.let(viewModel::toggleFavorite) },
        onAddToPlaylist = { curSong?.let(viewModel::openAddToPlaylistPicker) },
        onToggleSongFavorite = viewModel::toggleFavorite,
        onAddSongToPlaylist = viewModel::openAddToPlaylistPicker,
        onRemoveQueueAt = viewModel::removeFromQueue,
        onSelectQueueIndex = viewModel::selectStageQueueIndex,
        onLoadSimilarSongs = viewModel::loadSimilarSongsFor,
        onLoadComments = viewModel::loadCommentsFor,
        onPlaySimilarSong = { idx -> viewModel.playFromList(ui.similarSongs, idx) },
        onTogglePlay = { viewModel.togglePlayPause() },
        onNext = { viewModel.skipNext() },
        onPrev = { viewModel.skipPrevious() },
        onSeek = { viewModel.seekTo(it) },
        onCycleRepeat = { viewModel.playbackEngine.cycleRepeatMode() },
        leftRailClearance = 0.dp,
        isWideHostScreen = isWideCarScreen,
        onOpenHomeDrawer = {
            if (ui.fullScreenLyricMode) {
                viewModel.toggleFullScreenLyric()
            }
            viewModel.selectTab(CarTab.DISCOVER)
        },
        onOpenCommentsSheet = viewModel::openCommentsSheet,
        onOpenSimilarSheet = viewModel::openSimilarSheet,
        onOpenQueueSheet = viewModel::toggleQueuePanel,
        onQuickStartRadio = {
            if (ui.guessSongs.isNotEmpty() || ui.forYouSongs.isNotEmpty()) {
                viewModel.playGuessRadio(0)
            } else if (ui.daily30Songs.isNotEmpty()) {
                viewModel.playFromList(ui.daily30Songs, 0)
            }
        },
    )
}

@Composable
private fun SettingsSheetDetailHost(
    module: SettingsModule,
    viewModel: CarMusicViewModel,
    session: SessionState,
    audioEngineSummary: String,
) {
    val ui by viewModel.uiState.collectAsState()
    SettingsModuleDetailContent(
        module = module,
        compact = true,
        ui = ui,
        session = session,
        perfFlow = viewModel.perfState,
        audioEngineSummary = audioEngineSummary,
        onOpenLoginDialog = viewModel::openLoginDialog,
        onTryRefresh = viewModel::tryRefreshSession,
        onLogout = viewModel::logout,
        onSelectQualitySlot = { slot, q -> viewModel.setQualitySlot(slot, q) },
        onSelectAppVisualTheme = viewModel::setAppVisualTheme,
        onSelectAppColorMode = viewModel::setAppColorMode,
        onSelectHomeLayoutMode = viewModel::setHomeLayoutMode,
        onSelectNowPlayingTheme = viewModel::setNowPlayingTheme,
        onToggleAutoPlayOnLaunch = viewModel::setAutoPlayOnLaunch,
        onToggleVerticalSwipeTrack = viewModel::setVerticalSwipeTrackEnabled,
        onToggleNowPlayingLyricBlur = viewModel::setNowPlayingLyricBlur,
        onSetSheetDismissThresholdPct = viewModel::setSheetDismissThresholdPct,
        onRunDiagnostics = viewModel::runDiagnostics,
        onCheckUpdate = viewModel::openUpdateDialog,
        onTogglePerfOverlay = viewModel::setPerfOverlayVisible,
        onSetPerfOverlayMini = viewModel::setPerfOverlayMini,
        onResetPerfOverlayPosition = viewModel::resetPerfOverlayPosition,
        onResetPerfPeaks = viewModel::resetPerfPeaks,
        onRefreshCacheStats = viewModel::refreshStorageCacheStats,
        onSetAudioCacheLimitMb = viewModel::setAudioCacheLimitMb,
        onSetImageCacheLimitMb = viewModel::setImageCacheLimitMb,
        onClearAudioCache = viewModel::clearAudioCache,
        onClearImageCache = viewModel::clearImageCache,
        onClearUpdateCache = viewModel::clearUpdateAndTempCache,
        onClearAllCaches = viewModel::clearAllCaches,
    )
}

@Composable
private fun QueueDrawerOverlayHost(
    visible: Boolean,
    viewModel: CarMusicViewModel,
    playback: PlaybackUiState,
    preferredQuality: AudioQuality,
    ambientColorState: State<Color>,
    stackIndex: Int,
    isTopLayer: Boolean,
    isSuspended: Boolean,
    aboveProgressProvider: () -> Float,
    onCompactSheetProgressChanged: (Float) -> Unit,
) {
    if (!visible) {
        LaunchedEffect(Unit) { onCompactSheetProgressChanged(0f) }
        return
    }
    val favoriteMids by remember(viewModel) {
        viewModel.uiState.map { it.favoriteSongMids }.distinctUntilChanged()
    }.collectAsState(initial = viewModel.uiState.value.favoriteSongMids)
    // CarPlay 接管时在队列抽屉中仍展示车机 QQ 音乐真实队列，点击任意一首即可无缝切回 QQ 音乐播放
    val queuePlayback = if (playback.isCarPlaySource) {
        viewModel.playbackEngine.state.collectAsState().value
    } else {
        playback
    }
    AppleQueueDrawerOverlay(
        visible = true,
        playback = queuePlayback,
        preferredQuality = preferredQuality,
        favoriteSongMids = favoriteMids,
        ambientColorState = ambientColorState,
        stackIndex = stackIndex,
        isTopLayer = isTopLayer,
        isSuspended = isSuspended,
        aboveProgressProvider = aboveProgressProvider,
        onTogglePlay = { viewModel.togglePlayPause() },
        onCycleRepeat = { viewModel.playbackEngine.cycleRepeatMode() },
        onToggleFavorite = viewModel::toggleFavorite,
        onAddToPlaylist = viewModel::openAddToPlaylistPicker,
        onRemoveAt = viewModel::removeFromQueue,
        onSelectIndex = { viewModel.playbackEngine.playIndex(it) },
        onOpenQualityPicker = { viewModel.setShowQualityPicker(true) },
        onOpenSpatial = viewModel::openSpatialQuickDialog,
        onCompactSheetProgressChanged = onCompactSheetProgressChanged,
        onDismiss = viewModel::toggleQueuePanel,
    )
}

@Composable
private fun BottomSheetKindHost(
    kind: BottomSheetKind,
    viewModel: CarMusicViewModel,
    session: SessionState,
    playback: PlaybackUiState,
    pullScope: PullDismissScope,
    isCompactSheet: Boolean,
    isFrozen: Boolean = false,
) {
    when (kind) {
        BottomSheetKind.SPATIAL -> {
            val liveCap = if (!isFrozen) viewModel.spatialCapability.collectAsState().value else remember { viewModel.spatialCapability.value }
            val frozenCap = remember { mutableStateOf(liveCap) }
            if (!isFrozen) frozenCap.value = liveCap
            val liveEqCfg = if (!isFrozen) viewModel.eqConfig.collectAsState().value else remember { viewModel.eqConfig.value }
            val liveEqBypass = if (!isFrozen) viewModel.isEqBypassAudition.collectAsState().value else remember { viewModel.isEqBypassAudition.value }
            val liveEqSr = if (!isFrozen) viewModel.activeEqSampleRateHz.collectAsState().value else remember { viewModel.activeEqSampleRateHz.value }
            val liveSongGenre = if (!isFrozen) viewModel.activeSongGenre.collectAsState().value else remember { viewModel.activeSongGenre.value }
            val liveVolumeBalance = if (!isFrozen) viewModel.activeVolumeBalance.collectAsState().value else remember { viewModel.activeVolumeBalance.value }
            SpatialQuickSheetContent(
                config = session.spatialConfig,
                eqConfig = liveEqCfg,
                isEqBypassAudition = liveEqBypass,
                activeEqSampleRateHz = liveEqSr,
                activeSongGenre = liveSongGenre,
                activeVolumeBalance = liveVolumeBalance,
                capability = frozenCap.value,
                playback = playback,
                pullScope = pullScope,
                isCompact = isCompactSheet,
                onUpdateConfig = viewModel::updateSpatialConfig,
                onResetConfig = viewModel::resetSpatialConfig,
                onSetBypassAudition = viewModel::setSpatialBypassAudition,
                onUpdateEqConfig = { transform -> viewModel.updateEqConfig(immediate = false, transform = transform) },
                onFlushEqConfig = viewModel::flushEqConfigNow,
                onResetEqConfig = viewModel::resetEqConfig,
                onSetEqBypassAudition = viewModel::setEqBypassAudition,
                onOpenFullConsole = viewModel::openFullSpatialFromQuickDialog,
                onNotifyToast = viewModel::notifyToast,
            )
        }
        else -> {
            val liveUi = if (!isFrozen) viewModel.uiState.collectAsState().value else remember { viewModel.uiState.value }
            val frozenUi = remember { mutableStateOf(liveUi) }
            if (!isFrozen) frozenUi.value = liveUi
            val ui = frozenUi.value
            when (kind) {
                BottomSheetKind.ARTIST -> ArtistQuickSheetContent(
                    ui = ui,
                    currentSongMid = playback.currentSong?.mid,
                    currentCoverUrl = playback.currentSong?.coverUrl.orEmpty(),
                    isPlaying = playback.isPlaying,
                    pullScope = pullScope,
                    isCompact = isCompactSheet,
                    onSelectCandidate = viewModel::selectArtistDialogCandidate,
                    onSelectMode = viewModel::selectArtistDialogMode,
                    onRefresh = viewModel::refreshArtistDialog,
                    onOpenFullSearch = viewModel::openFullSearchForArtist,
                    onPlaySong = { songIdx -> viewModel.playFromList(ui.artistDialogSongs, songIdx) },
                    onPlayAllSongs = { viewModel.playFromList(ui.artistDialogSongs, 0) },
                    onToggleFavorite = viewModel::toggleFavorite,
                    onPlayNext = viewModel::enqueuePlayNext,
                    onAddToPlaylist = viewModel::openAddToPlaylistPicker,
                    onOpenAlbum = viewModel::openAlbumFromArtistDialog,
                    onOpenPlaylist = viewModel::openPlaylistFromArtistDialog,
                )
                BottomSheetKind.ALBUM -> {
                    val albumDialogTarget = ui.albumDialogTarget
                    if (albumDialogTarget != null) {
                        val isAlbumCollected = ui.collectedAlbums.any { it.mid == albumDialogTarget.mid } || albumDialogTarget.isCollected
                        AlbumQuickSheetContent(
                            album = albumDialogTarget,
                            songs = ui.albumDialogSongs,
                            isLoading = ui.isLoadingAlbumDialog,
                            error = ui.albumDialogError,
                            isCollected = isAlbumCollected,
                            isMutating = ui.isMutatingAlbum,
                            currentSongMid = playback.currentSong?.mid,
                            isPlaying = playback.isPlaying,
                            favoriteSongMids = ui.favoriteSongMids,
                            pullScope = pullScope,
                            isCompact = isCompactSheet,
                            onRefresh = viewModel::refreshAlbumDialog,
                            onPlayAll = { viewModel.playFromList(ui.albumDialogSongs, 0) },
                            onShuffleAll = { viewModel.playShuffledFromList(ui.albumDialogSongs) },
                            onToggleCollect = { viewModel.toggleCollectAlbum(albumDialogTarget) },
                            onPlaySong = { songIdx -> viewModel.playFromList(ui.albumDialogSongs, songIdx) },
                            onToggleFavorite = viewModel::toggleFavorite,
                            onPlayNext = viewModel::enqueuePlayNext,
                            onAddToPlaylist = viewModel::openAddToPlaylistPicker,
                            onOpenArtist = viewModel::openArtistFromAlbumDialog,
                        )
                    }
                }
                BottomSheetKind.PLAYLIST -> {
                    val browsingPl = ui.browsingPlaylist
                    if (browsingPl != null) {
                        val isCollected = ui.playlists.any { it.id == browsingPl.id && it.isCollected }
                        PublicPlaylistSheetContent(
                            playlist = browsingPl,
                            songs = ui.browsingPlaylistSongs,
                            isLoading = ui.isLoadingBrowsingPlaylist,
                            error = ui.browsingPlaylistError,
                            isCollected = isCollected,
                            isMutating = ui.isMutatingPlaylist,
                            currentSongMid = playback.currentSong?.mid,
                            isPlaying = playback.isPlaying,
                            favoriteSongMids = ui.favoriteSongMids,
                            pullScope = pullScope,
                            onPlayAll = { viewModel.playFromList(ui.browsingPlaylistSongs, 0) },
                            onShuffleAll = { viewModel.playShuffledFromList(ui.browsingPlaylistSongs) },
                            onToggleCollect = { viewModel.toggleCollectPlaylist(browsingPl) },
                            onPlaySong = { songIdx -> viewModel.playFromList(ui.browsingPlaylistSongs, songIdx) },
                            onToggleFavorite = viewModel::toggleFavorite,
                            onPlayNext = viewModel::enqueuePlayNext,
                            onAddToPlaylist = viewModel::openAddToPlaylistPicker,
                        )
                    }
                }
                BottomSheetKind.DISCOVER_DETAIL -> {
                    val onRefreshMyPlaylistsStable = remember(viewModel) {
                        {
                            viewModel.loadMyPlaylists()
                            viewModel.loadCollectedAlbums()
                        }
                    }
                    val onRefreshAllStable = remember(viewModel) {
                        {
                            viewModel.loadRecommendations()
                            viewModel.loadPlaylistSquare(0, forceRefresh = true)
                            viewModel.loadNewAlbums(1, forceRefresh = true)
                        }
                    }
                    val onRefreshGuessStable = remember(viewModel) { { viewModel.loadGuessYouLike(reset = false) } }
                    val onPlaySongsStable = remember(viewModel) { { list: List<Song>, songIdx: Int -> viewModel.playFromList(list, songIdx) } }
                    AppleDiscoverDetailSheetContent(
                        ui = ui,
                        isLoggedIn = session.isLoggedIn,
                        currentSong = playback.currentSong,
                        isPlaying = playback.isPlaying,
                        pullScope = pullScope,
                        onSelectSection = viewModel::selectDiscoverSection,
                        onSelectChart = viewModel::loadChart,
                        onOpenAlbum = viewModel::openAlbum,
                        onOpenMyPlaylistDetail = viewModel::openMyPlaylistDetail,
                        onSelectLibraryFilter = viewModel::setLibraryFilter,
                        onLibrarySearchChange = viewModel::updateLibrarySearchQuery,
                        onCreatePlaylist = viewModel::openCreatePlaylistDialog,
                        onDeletePlaylist = viewModel::deletePlaylist,
                        onUncollectPlaylist = viewModel::toggleCollectPlaylist,
                        onRemoveFromPlaylist = viewModel::removeSongFromPlaylist,
                        onRefreshMyPlaylists = onRefreshMyPlaylistsStable,
                        onRefreshAll = onRefreshAllStable,
                        onRefreshGuess = onRefreshGuessStable,
                        onRefreshForYou = viewModel::refreshForYou,
                        onOpenLoginDialog = viewModel::openLoginDialog,
                        onPlaySongs = onPlaySongsStable,
                        onShuffleSongs = viewModel::playShuffledFromList,
                        onPlayGuessRadio = viewModel::playGuessRadio,
                        onToggleFavorite = viewModel::toggleFavorite,
                        onPlayNext = viewModel::enqueuePlayNext,
                        onAddToPlaylist = viewModel::openAddToPlaylistPicker,
                    )
                }
                BottomSheetKind.COMMENTS -> {
                    val curSong = playback.currentSong
                    val curMid = curSong?.mid
                    LaunchedEffect(curMid) {
                        if (curSong != null) {
                            viewModel.loadCommentsFor(curSong)
                        }
                    }
                    val aligned = curMid != null && ui.commentsForMid == curMid
                    SodaCommentsSheetContent(
                        songTitle = curSong?.title.orEmpty(),
                        comments = if (aligned) ui.songComments else emptyList(),
                        isLoading = if (aligned) ui.isLoadingComments else curSong != null,
                        error = if (aligned) ui.commentsError else "",
                        pullScope = pullScope,
                        isCompact = isCompactSheet,
                        onRefresh = { curSong?.let { viewModel.loadCommentsFor(it, force = true) } },
                    )
                }
                BottomSheetKind.SIMILAR -> {
                    val curSong = playback.currentSong
                    val curMid = curSong?.mid
                    LaunchedEffect(curMid) {
                        if (curSong != null) {
                            viewModel.loadSimilarSongsFor(curSong)
                        }
                    }
                    val aligned = curMid != null && ui.similarSongsForMid == curMid
                    val alignedSongs = if (aligned) ui.similarSongs else emptyList()
                    SodaSimilarSheetContent(
                        songTitle = curSong?.title.orEmpty(),
                        songs = alignedSongs,
                        isLoading = if (aligned) ui.isLoadingSimilarSongs else curSong != null,
                        error = if (aligned) ui.similarSongsError else "",
                        currentSongMid = curMid,
                        isPlaying = playback.isPlaying,
                        favoriteSongMids = ui.favoriteSongMids,
                        pullScope = pullScope,
                        isCompact = isCompactSheet,
                        onRefresh = { curSong?.let { viewModel.loadSimilarSongsFor(it, force = true) } },
                        onPlaySong = { songIdx -> viewModel.playFromList(alignedSongs, songIdx) },
                        onToggleFavorite = viewModel::toggleFavorite,
                        onAddToPlaylist = viewModel::openAddToPlaylistPicker,
                    )
                }
                BottomSheetKind.SPATIAL -> Unit
            }
        }
    }
}

@Composable
private fun LoginDialogHost(
    viewModel: CarMusicViewModel,
    session: SessionState,
) {
    val ui by viewModel.uiState.collectAsState()
    AppleLoginDialog(
        ui = ui,
        session = session,
        onSelectQrType = viewModel::selectQrLoginType,
        onRefreshQr = { viewModel.startQrLogin() },
        onLogout = viewModel::logout,
        onDismiss = viewModel::dismissLoginDialog,
    )
}

@Composable
private fun UpdateDialogHost(viewModel: CarMusicViewModel) {
    val ui by viewModel.uiState.collectAsState()
    AppUpdateDialog(
        ui = ui,
        otaProgressFlow = viewModel.otaProgress,
        onStartDownload = viewModel::startUpdateDownload,
        onInstallViaAdb = viewModel::installUpdateViaAdb,
        onInstallViaTarget = viewModel::installUpdateViaTarget,
        onSaveToDownloads = { viewModel.saveUpdateToDownloads(silent = false) },
        onDismiss = viewModel::dismissUpdateDialog,
    )
}

@Composable
private fun AddToPlaylistDialogHost(viewModel: CarMusicViewModel) {
    val ui by viewModel.uiState.collectAsState()
    val targetSong = ui.addToPlaylistTargetSong ?: return
    val editablePlaylists = remember(ui.playlists) {
        ui.playlists.filter { it.isFavorite || it.isOwnCreated }
    }
    AddToPlaylistDialog(
        song = targetSong,
        playlists = editablePlaylists,
        isBusy = ui.isMutatingPlaylist,
        onSelectPlaylist = { pl -> viewModel.addSongToPlaylist(pl, targetSong) },
        onCreateNew = {
            viewModel.dismissAddToPlaylistPicker()
            viewModel.openCreatePlaylistDialog()
        },
        onDismiss = viewModel::dismissAddToPlaylistPicker,
    )
}

// ---- YesPlayMusic 极窄纯图标左侧导航栏（黑曜石贴边 / 雾面磨砂悬浮圆角胶囊柱） ----

@Composable
internal fun LeftNavRail(
    activeTab: CarTab,
    session: SessionState,
    isPlaying: Boolean,
    hasUpdateBadge: Boolean = false,
    highlightActiveTab: Boolean = true,
    forceFloatingCapsule: Boolean = false,
    seamlessImmersive: Boolean = false,
    onBrandClick: (() -> Unit)? = null,
    extraTopContent: (@Composable () -> Unit)? = null,
    contentTopInsets: WindowInsets = WindowInsets(0, 0, 0, 0),
    onSelectTab: (CarTab) -> Unit,
    onOpenLoginDialog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spec = currentAppThemeSpec
    val stageBgOverride = LocalStageBackgroundOverride.current
    val isFloating = !seamlessImmersive && (spec.navRailFloating || forceFloatingCapsule)
    val railShape = RoundedCornerShape(if (isFloating) 22.dp else 0.dp)
    val railBgBrush = remember(spec, forceFloatingCapsule, seamlessImmersive, stageBgOverride) {
        when {
            // 桌面固定纯色下：侧栏完全透明直透同一纯色底板，顶部与状态栏 Header 零色差断层
            seamlessImmersive && stageBgOverride != StageBackgroundOverride.NONE -> Brush.verticalGradient(
                listOf(Color.Transparent, Color.Transparent),
            )
            // 桌面「原音乐背景」下：上半部分柔雾微敛确保图标锐利清晰，下半部分彻底透明融入封面动态背景
            seamlessImmersive && spec.isLight -> Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to Color(0xFFFFFFFF).copy(alpha = 0.86f),
                    0.34f to Color(0xFFFFFFFF).copy(alpha = 0.44f),
                    0.54f to Color(0xFFFFFFFF).copy(alpha = 0.12f),
                    0.72f to Color.Transparent,
                    1.00f to Color.Transparent,
                ),
            )
            seamlessImmersive -> Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to DesktopFixedDarkColor.copy(alpha = 0.56f),
                    0.34f to DesktopFixedDarkColor.copy(alpha = 0.28f),
                    0.54f to DesktopFixedDarkColor.copy(alpha = 0.08f),
                    0.72f to Color.Transparent,
                    1.00f to Color.Transparent,
                ),
            )
            forceFloatingCapsule && spec.isLight ->
                Brush.verticalGradient(listOf(Color(0xE8FFFFFF), Color(0xDCF1F4F9)))
            forceFloatingCapsule && !spec.isFrosted ->
                Brush.verticalGradient(listOf(Color(0xB8141720), Color(0xB80C0E14)))
            forceFloatingCapsule ->
                Brush.verticalGradient(listOf(Color(0xB8272C38), Color(0xB01C202A)))
            else ->
                Brush.verticalGradient(listOf(spec.navRailBgTop, spec.navRailBgBottom))
        }
    }
    val railBorder = if (forceFloatingCapsule) {
        Color.White.copy(alpha = if (spec.isFrosted) 0.10f else 0.12f)
    } else {
        spec.navRailBorder
    }

    BoxWithConstraints(
        modifier = modifier
            .then(if (isFloating) Modifier.clip(railShape) else Modifier)
            .background(railBgBrush)
            .then(if (!seamlessImmersive) Modifier.frostedSatinSheen(spec, topAlpha = 0.055f) else Modifier)
            .then(
                if (isFloating) {
                    Modifier.border(0.75.dp, railBorder, railShape)
                } else {
                    Modifier
                }
            ),
    ) {
        val compactThreshold = if (extraTopContent != null) 580.dp else 520.dp
        val compactHeight = maxHeight < compactThreshold
        val brandSize = if (compactHeight) 32.dp else 38.dp
        val navItemSize = if (compactHeight) 36.dp else 44.dp
        val navIconSize = if (compactHeight) 19.dp else 22.dp
        val topGroupSpacing = if (compactHeight) 5.dp else 12.dp
        val bottomGroupSpacing = if (compactHeight) 6.dp else 14.dp
        val vPadding = when {
            compactHeight -> 8.dp
            isFloating -> 14.dp
            else -> 18.dp
        }
        val avatarOuterSize = if (compactHeight) 34.dp else 40.dp
        val avatarInnerSize = if (compactHeight) 30.dp else 36.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(contentTopInsets)
                .padding(vertical = vPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // 顶部品牌方标 + 主导航 + 桌面右侧地图/CarPlay 切换组（极矮横屏下自动平滑滚动，确保底部设置与头像永不被挤压）
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(topGroupSpacing),
            ) {
                val brandShape = RoundedCornerShape(if (compactHeight) 9.dp else 11.dp)
                Box(
                    modifier = Modifier
                        .size(brandSize)
                        .clip(brandShape)
                        .background(Color(0xFF2563EB))
                        .border(
                            width = if (isPlaying) 1.25.dp else 0.5.dp,
                            color = if (isPlaying) Color.White.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.08f),
                            shape = brandShape,
                        )
                        .tactileClickable(pressedScale = 0.92f, haptic = true) {
                            onBrandClick?.invoke() ?: onSelectTab(CarTab.DISCOVER)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_app_brand_logo),
                        contentDescription = "七天",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                Spacer(Modifier.height(if (compactHeight) 2.dp else 10.dp))

                NavRailIconItem(
                    label = CarTab.DISCOVER.title,
                    icon = Icons.Rounded.Home,
                    selected = highlightActiveTab && activeTab == CarTab.DISCOVER,
                    itemSize = navItemSize,
                    iconSize = navIconSize,
                    onClick = { onSelectTab(CarTab.DISCOVER) },
                )
                NavRailIconItem(
                    label = CarTab.SQUARE.title,
                    icon = Icons.Rounded.GridView,
                    selected = highlightActiveTab && activeTab == CarTab.SQUARE,
                    itemSize = navItemSize,
                    iconSize = navIconSize,
                    onClick = { onSelectTab(CarTab.SQUARE) },
                )
                NavRailIconItem(
                    label = CarTab.SPATIAL.title,
                    icon = Icons.Rounded.SurroundSound,
                    selected = highlightActiveTab && activeTab == CarTab.SPATIAL,
                    itemSize = navItemSize,
                    iconSize = navIconSize,
                    onClick = { onSelectTab(CarTab.SPATIAL) },
                )
                NavRailIconItem(
                    label = CarTab.SEARCH.title,
                    icon = Icons.Rounded.Search,
                    selected = highlightActiveTab && activeTab == CarTab.SEARCH,
                    itemSize = navItemSize,
                    iconSize = navIconSize,
                    onClick = { onSelectTab(CarTab.SEARCH) },
                )
                extraTopContent?.invoke()
            }

            // 底部贴边区：设置图标 + 圆形头像（带在线角标，点击弹独立居中登录窗）
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(bottomGroupSpacing),
            ) {
                NavRailIconItem(
                    label = CarTab.SETTINGS.title,
                    icon = Icons.Rounded.Settings,
                    selected = highlightActiveTab && activeTab == CarTab.SETTINGS,
                    showBadgeDot = hasUpdateBadge,
                    itemSize = navItemSize,
                    iconSize = navIconSize,
                    onClick = { onSelectTab(CarTab.SETTINGS) },
                )

                Box(
                    modifier = Modifier
                        .size(avatarOuterSize)
                        .tactileClickable(pressedScale = 0.92f, haptic = true, onClick = onOpenLoginDialog),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(avatarInnerSize)
                            .clip(CircleShape)
                            .background(if (session.isLoggedIn) CarColors.AccentGreenSoft else spec.glassFillStrong)
                            .border(
                                1.dp,
                                if (session.isLoggedIn) Color.White.copy(alpha = 0.22f) else spec.borderSubtle,
                                CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (session.avatarUrl.isNotBlank()) {
                            CarCoverImage(
                                url = session.avatarUrl,
                                decodeSizeDp = avatarInnerSize,
                                contentDescription = if (session.isLoggedIn) session.nickname.ifBlank { "账号管理" } else "登录",
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = "登录",
                                tint = if (session.isLoggedIn) CarColors.AccentGreen else CarColors.TextMuted,
                                modifier = Modifier.size(if (compactHeight) 16.dp else 19.dp),
                            )
                        }
                    }
                    // 右下角状态小圆点（翡翠已登录 / 沉静灰未登录）
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(if (compactHeight) 10.dp else 12.dp)
                            .clip(CircleShape)
                            .background(spec.navRailStatusCutout)
                            .padding(2.dp)
                            .clip(CircleShape)
                            .background(if (session.isLoggedIn) CarColors.AccentGreen else CarColors.TextMuted),
                    )
                }
            }
        }
    }
}

@Composable
internal fun NavRailIconItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    showBadgeDot: Boolean = false,
    itemSize: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    onClick: () -> Unit,
) {
    val spec = currentAppThemeSpec
    val bgState = animateColorAsState(
        targetValue = if (selected) spec.navRailItemSelectedBg else Color.Transparent,
        animationSpec = CarMotion.enterTween(160),
        label = "navIconBg",
    )
    val iconColor by animateColorAsState(
        targetValue = when {
            spec.isLight && selected -> Color(0xFF0F172A)
            spec.isLight -> Color(0xFF5B677B)
            selected -> Color.White
            spec.isFrosted -> Color(0xFFB4BCC8)
            else -> CarColors.TextMuted
        },
        animationSpec = CarMotion.enterTween(160),
        label = "navIconTint",
    )
    val dotAlphaState = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = CarMotion.enterTween(160),
        label = "navIconDot",
    )
    val itemShape = if (spec.isFrosted) CircleShape else RoundedCornerShape(12.dp)

    Box(
        modifier = Modifier
            .size(itemSize)
            .clip(itemShape)
            .drawBehind { drawRect(bgState.value) }
            .tactileClickable(pressedScale = 0.92f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (!spec.isFrosted) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 2.dp)
                    .width(2.5.dp)
                    .height(16.dp)
                    .graphicsLayer { alpha = dotAlphaState.value }
                    .clip(CircleShape)
                    .background(CarColors.AccentGreen),
            )
        }
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = iconColor,
            modifier = Modifier.size(iconSize),
        )
        if (showBadgeDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(CarColors.AccentGreen),
            )
        }
    }
}

// ---- 中央内容路由 ------------------------------------------------------------

@Composable
private fun CenterContentPane(
    route: CenterRouteSlice,
    session: SessionState,
    playback: PlaybackUiState,
    viewModel: CarMusicViewModel,
    activeSettingsSheetModule: SettingsModule? = null,
    onOpenSettingsModuleSheet: (SettingsModule) -> Unit = {},
) {
    val isDiscoverVisible = route.activeTab == CarTab.DISCOVER
    val isSquareVisible = route.activeTab == CarTab.SQUARE
    val isSearchVisible = route.activeTab == CarTab.SEARCH
    val isSpatialVisible = route.activeTab == CarTab.SPATIAL
    val isSettingsVisible = route.activeTab == CarTab.SETTINGS

    // 全 5 主 Tab 内存 + GPU RenderNode 保活 + 独立叶子宿主架构：
    // - 懒挂载（冷启仅挂当前 Tab），首次切入后常驻节点树与 GPU 合成层；
    // - 隐藏期不仅视觉移出屏幕，而且各独立叶子宿主直接断开 uiState 流动（0 函数进入、0 参数比对、0 后台重组 CPU）；
    // - 接入 AppMemoryCacheRegistry 在系统紧急低内存时自动释放隐藏 Tab。
    var hasMountedDiscover by remember { mutableStateOf(isDiscoverVisible) }
    var hasMountedSquare by remember { mutableStateOf(isSquareVisible) }
    var hasMountedSearch by remember { mutableStateOf(isSearchVisible) }
    var hasMountedSpatial by remember { mutableStateOf(isSpatialVisible) }
    var hasMountedSettings by remember { mutableStateOf(isSettingsVisible) }

    LaunchedEffect(isDiscoverVisible, isSquareVisible, isSearchVisible, isSpatialVisible, isSettingsVisible) {
        if (isDiscoverVisible && !hasMountedDiscover) hasMountedDiscover = true
        if (isSquareVisible && !hasMountedSquare) hasMountedSquare = true
        if (isSearchVisible && !hasMountedSearch) hasMountedSearch = true
        if (isSpatialVisible && !hasMountedSpatial) hasMountedSpatial = true
        if (isSettingsVisible && !hasMountedSettings) hasMountedSettings = true
    }

    val currentActiveTabRef = remember { mutableStateOf(route.activeTab) }
    currentActiveTabRef.value = route.activeTab
    DisposableEffect(Unit) {
        val unregister = com.qqmusic.car.cache.AppMemoryCacheRegistry.register(
            name = "kept_alive_main_tabs",
            isImageCache = false,
            uniquePerRegistration = true,
            trimToFraction = { frac ->
                if (frac <= 0.25f) {
                    val keep = currentActiveTabRef.value
                    if (keep != CarTab.SQUARE) hasMountedSquare = false
                    if (keep != CarTab.SEARCH) hasMountedSearch = false
                    if (keep != CarTab.SPATIAL) hasMountedSpatial = false
                    if (keep != CarTab.SETTINGS) hasMountedSettings = false
                }
            },
            clearAll = {
                val keep = currentActiveTabRef.value
                if (keep != CarTab.DISCOVER) hasMountedDiscover = false
                if (keep != CarTab.SQUARE) hasMountedSquare = false
                if (keep != CarTab.SEARCH) hasMountedSearch = false
                if (keep != CarTab.SPATIAL) hasMountedSpatial = false
                if (keep != CarTab.SETTINGS) hasMountedSettings = false
            },
        )
        onDispose { unregister() }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (hasMountedDiscover) {
            DiscoverTabKeepAliveHost(
                visible = isDiscoverVisible,
                viewModel = viewModel,
                session = session,
                playback = playback,
            )
        }
        if (hasMountedSquare) {
            SquareTabKeepAliveHost(
                visible = isSquareVisible,
                viewModel = viewModel,
            )
        }
        if (hasMountedSearch) {
            SearchTabKeepAliveHost(
                visible = isSearchVisible,
                viewModel = viewModel,
                playback = playback,
            )
        }
        if (hasMountedSpatial) {
            SpatialTabKeepAliveHost(
                visible = isSpatialVisible,
                viewModel = viewModel,
                session = session,
                playback = playback,
            )
        }
        if (hasMountedSettings) {
            SettingsTabKeepAliveHost(
                visible = isSettingsVisible,
                viewModel = viewModel,
                session = session,
                playback = playback,
                activeSettingsSheetModule = activeSettingsSheetModule,
                onOpenSettingsModuleSheet = onOpenSettingsModuleSheet,
            )
        }
    }
}

/**
 * 首页专属状态等值比较器（仅比对 AppleHomePane 实际读取的 38 个字段）：
 * 彻底隔断搜索、歌单广场、热评、相似歌曲、专辑/歌单详情、扫码轮询、缓存扫描、OTA、弹窗等
 * 110+ 个非首页字段变更引起的首页树无效重组与参数扫描。
 */
private fun isDiscoverUiStateEquivalent(old: CarUiState, new: CarUiState): Boolean =
    old.discoverSection == new.discoverSection &&
        old.daily30Songs === new.daily30Songs &&
        old.daily30Title == new.daily30Title &&
        old.daily30CoverUrl == new.daily30CoverUrl &&
        old.isLoadingDaily30 == new.isLoadingDaily30 &&
        old.daily30Error == new.daily30Error &&
        old.forYouSongs === new.forYouSongs &&
        old.forYouTitle == new.forYouTitle &&
        old.isLoadingForYou == new.isLoadingForYou &&
        old.forYouError == new.forYouError &&
        old.guessSongs === new.guessSongs &&
        old.isLoadingGuess == new.isLoadingGuess &&
        old.guessError == new.guessError &&
        old.entryCards === new.entryCards &&
        old.selectedEntryCard == new.selectedEntryCard &&
        old.entryCardSongs === new.entryCardSongs &&
        old.isLoadingEntryCard == new.isLoadingEntryCard &&
        old.entryCardError == new.entryCardError &&
        old.homeFeaturedPlaylists === new.homeFeaturedPlaylists &&
        old.squarePlaylists === new.squarePlaylists &&
        old.isLoadingSquare == new.isLoadingSquare &&
        old.homeNewAlbums === new.homeNewAlbums &&
        old.charts === new.charts &&
        old.selectedChartId == new.selectedChartId &&
        old.chartSongs === new.chartSongs &&
        old.isLoadingChart == new.isLoadingChart &&
        old.chartError == new.chartError &&
        old.playlists === new.playlists &&
        old.isLoadingPlaylists == new.isLoadingPlaylists &&
        old.selectedPlaylistId == new.selectedPlaylistId &&
        old.playlistSongs === new.playlistSongs &&
        old.isLoadingPlaylistSongs == new.isLoadingPlaylistSongs &&
        old.collectedAlbums === new.collectedAlbums &&
        old.isLoadingCollectedAlbums == new.isLoadingCollectedAlbums &&
        old.favoriteSongMids === new.favoriteSongMids &&
        old.libraryFilter == new.libraryFilter &&
        old.librarySearchQuery == new.librarySearchQuery &&
        old.libraryError == new.libraryError

@Composable
private fun DiscoverTabKeepAliveHost(
    visible: Boolean,
    viewModel: CarMusicViewModel,
    session: SessionState,
    playback: PlaybackUiState,
) {
    val homeUiFlow = remember(viewModel) {
        viewModel.uiState.distinctUntilChanged(::isDiscoverUiStateEquivalent)
    }
    val ui = if (visible) {
        homeUiFlow.collectAsState(initial = viewModel.uiState.value).value
    } else {
        remember { viewModel.uiState.value }
    }
    val frozen = remember { TabFrozenHolder(ui, session, playback) }
    if (visible) {
        frozen.ui = ui; frozen.session = session; frozen.playback = playback
    }
    val homeUi = frozen.ui
    val homeSession = frozen.session
    val homePlayback = frozen.playback

    val onOpenSquareTabStable = remember(viewModel) { { viewModel.selectTab(CarTab.SQUARE) } }
    val onRefreshAllStable = remember(viewModel) {
        {
            viewModel.loadRecommendations()
            viewModel.loadPlaylistSquare(0, forceRefresh = true)
            viewModel.loadNewAlbums(1, forceRefresh = true)
        }
    }
    val onPlaySongsStable = remember(viewModel) { { list: List<Song>, idx: Int -> viewModel.playFromList(list, idx) } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (!visible) Modifier.clearAndSetSemantics {} else Modifier)
            .graphicsLayer {
                alpha = if (visible) 1f else 0f
                translationX = if (visible) 0f else 100_000f
            },
    ) {
        AppleHomePane(
            ui = homeUi,
            isLoggedIn = homeSession.isLoggedIn,
            nickname = homeSession.nickname,
            currentSong = homePlayback.currentSong,
            isRadioMode = homePlayback.isRadioMode,
            isPlaying = homePlayback.isPlaying,
            onSelectSection = viewModel::selectDiscoverSection,
            onSelectChart = viewModel::loadChart,
            onOpenSquareTab = onOpenSquareTabStable,
            onOpenNewAlbumSquare = viewModel::openNewAlbumSquare,
            onOpenPublicPlaylist = viewModel::openPublicPlaylist,
            onOpenAlbum = viewModel::openAlbum,
            onOpenCollectedAlbumsLibrary = viewModel::openMyCollectedAlbumsLibrary,
            onOpenMyPlaylistDetail = viewModel::openMyPlaylistDetail,
            onCreatePlaylist = viewModel::openCreatePlaylistDialog,
            onRefreshAll = onRefreshAllStable,
            onRefreshForYou = viewModel::refreshForYou,
            onOpenEntryCard = viewModel::openRecommendEntryCard,
            onOpenLoginDialog = viewModel::openLoginDialog,
            onPlaySongs = onPlaySongsStable,
            onTogglePlayPause = viewModel.playbackEngine::togglePlayPause,
            onPlayGuessRadio = viewModel::playGuessRadio,
            onToggleFavorite = viewModel::toggleFavorite,
        )
    }
}

@Composable
private fun SquareTabKeepAliveHost(
    visible: Boolean,
    viewModel: CarMusicViewModel,
) {
    val ui = if (visible) viewModel.uiState.collectAsState().value else remember { viewModel.uiState.value }
    val frozen = remember { mutableStateOf(ui) }
    if (visible) frozen.value = ui
    val squareUi = frozen.value
    val onRefreshStable = remember(viewModel) {
        {
            val cur = viewModel.uiState.value
            if (cur.squareSubMode == SquareSubMode.ALBUMS) {
                viewModel.loadNewAlbums(cur.selectedAlbumAreaId, forceRefresh = true)
            } else {
                viewModel.loadPlaylistSquare(cur.selectedPlaylistCategoryId, forceRefresh = true)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (!visible) Modifier.clearAndSetSemantics {} else Modifier)
            .graphicsLayer {
                alpha = if (visible) 1f else 0f
                translationX = if (visible) 0f else 100_000f
            },
    ) {
        ApplePlaylistSquareTabPane(
            subMode = squareUi.squareSubMode,
            categories = squareUi.playlistCategories,
            selectedCategoryId = squareUi.selectedPlaylistCategoryId,
            playlists = squareUi.squarePlaylists,
            isLoadingPlaylists = squareUi.isLoadingSquare,
            playlistsError = squareUi.squareError,
            albumAreas = squareUi.albumAreas,
            selectedAlbumAreaId = squareUi.selectedAlbumAreaId,
            albums = squareUi.squareAlbums,
            isLoadingAlbums = squareUi.isLoadingSquareAlbums,
            albumsError = squareUi.squareAlbumsError,
            onSelectSubMode = viewModel::selectSquareSubMode,
            onSelectCategory = viewModel::loadPlaylistSquare,
            onSelectAlbumArea = viewModel::loadNewAlbums,
            onRefresh = onRefreshStable,
            onOpenPlaylist = viewModel::openPublicPlaylist,
            onOpenAlbum = viewModel::openAlbum,
        )
    }
}

@Composable
private fun SearchTabKeepAliveHost(
    visible: Boolean,
    viewModel: CarMusicViewModel,
    playback: PlaybackUiState,
) {
    val ui = if (visible) viewModel.uiState.collectAsState().value else remember { viewModel.uiState.value }
    val frozenUi = remember { mutableStateOf(ui) }
    val frozenPlayback = remember { PlaybackSnapshotHolder(playback) }
    if (visible) {
        frozenUi.value = ui
        frozenPlayback.snapshot = playback
    }
    val searchUi = frozenUi.value
    val searchPlayback = frozenPlayback.snapshot
    val onPlaySongStable = remember(viewModel) { { idx: Int -> viewModel.playFromList(viewModel.uiState.value.searchResults, idx) } }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(visible) {
        if (!visible) {
            focusManager.clearFocus(force = true)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusProperties { canFocus = visible }
            .then(if (!visible) Modifier.clearAndSetSemantics {} else Modifier)
            .graphicsLayer {
                alpha = if (visible) 1f else 0f
                translationX = if (visible) 0f else 100_000f
            },
    ) {
        SearchPane(
            ui = searchUi,
            currentSongMid = searchPlayback.currentSong?.mid,
            isPlaying = searchPlayback.isPlaying,
            onSelectMode = viewModel::selectSearchMode,
            onQueryChange = viewModel::updateSearchQuery,
            onSubmit = viewModel::submitSearch,
            onPlaySong = onPlaySongStable,
            onOpenAlbum = viewModel::openAlbum,
            onOpenPlaylist = viewModel::openPublicPlaylist,
            onToggleFavorite = viewModel::toggleFavorite,
            onPlayNext = viewModel::enqueuePlayNext,
            onAddToPlaylist = viewModel::openAddToPlaylistPicker,
        )
    }
}

@Composable
private fun SpatialTabKeepAliveHost(
    visible: Boolean,
    viewModel: CarMusicViewModel,
    session: SessionState,
    playback: PlaybackUiState,
) {
    val ui = if (visible) viewModel.uiState.collectAsState().value else remember { viewModel.uiState.value }
    val capability = if (visible) viewModel.spatialCapability.collectAsState().value else remember { viewModel.spatialCapability.value }
    val frozen = remember { TabFrozenHolder(ui, session, playback) }
    val frozenCap = remember { mutableStateOf(capability) }
    if (visible) {
        frozen.ui = ui; frozen.session = session; frozen.playback = playback
        frozenCap.value = capability
    }
    // 切离空间音频保活 Tab 时自动结束「对比原声」临时试听，避免后台持续 BYPASS
    LaunchedEffect(visible) {
        if (!visible) {
            viewModel.setSpatialBypassAudition(false)
            viewModel.setEqBypassAudition(false)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (!visible) Modifier.clearAndSetSemantics {} else Modifier)
            .graphicsLayer {
                alpha = if (visible) 1f else 0f
                translationX = if (visible) 0f else 100_000f
            },
    ) {
        val liveEqCfg = if (visible) viewModel.eqConfig.collectAsState().value else remember { viewModel.eqConfig.value }
        val liveEqBypass = if (visible) viewModel.isEqBypassAudition.collectAsState().value else remember { viewModel.isEqBypassAudition.value }
        val liveEqSr = if (visible) viewModel.activeEqSampleRateHz.collectAsState().value else remember { viewModel.activeEqSampleRateHz.value }
        val liveSongGenre = if (visible) viewModel.activeSongGenre.collectAsState().value else remember { viewModel.activeSongGenre.value }
        val liveVolumeBalance = if (visible) viewModel.activeVolumeBalance.collectAsState().value else remember { viewModel.activeVolumeBalance.value }
        SpatialAudioPane(
            config = frozen.session.spatialConfig,
            eqConfig = liveEqCfg,
            isEqBypassAudition = liveEqBypass,
            activeEqSampleRateHz = liveEqSr,
            activeSongGenre = liveSongGenre,
            activeVolumeBalance = liveVolumeBalance,
            capability = frozenCap.value,
            playback = frozen.playback,
            ui = frozen.ui,
            onUpdateConfig = viewModel::updateSpatialConfig,
            onResetConfig = viewModel::resetSpatialConfig,
            onSetBypassAudition = viewModel::setSpatialBypassAudition,
            onUpdateEqConfig = { transform -> viewModel.updateEqConfig(immediate = false, transform = transform) },
            onFlushEqConfig = viewModel::flushEqConfigNow,
            onResetEqConfig = viewModel::resetEqConfig,
            onSetEqBypassAudition = viewModel::setEqBypassAudition,
            onRefreshProbe = viewModel::refreshSpatialCapability,
            onSelectVehicle = viewModel::selectVehicleProfile,
            onNotifyToast = viewModel::notifyToast,
            onSelectTestLayout = viewModel::selectSpeakerTestLayout,
            onTestSpeaker = viewModel::testSingleSpeaker,
            onToggleSweep = viewModel::toggleCabinSweep,
        )
    }
}

@Composable
private fun SettingsTabKeepAliveHost(
    visible: Boolean,
    viewModel: CarMusicViewModel,
    session: SessionState,
    playback: PlaybackUiState,
    activeSettingsSheetModule: SettingsModule?,
    onOpenSettingsModuleSheet: (SettingsModule) -> Unit,
) {
    val ui = if (visible) viewModel.uiState.collectAsState().value else remember { viewModel.uiState.value }
    val frozen = remember { TabFrozenHolder(ui, session, playback) }
    if (visible) {
        frozen.ui = ui; frozen.session = session; frozen.playback = playback
    }
    val settingsUi = frozen.ui
    val settingsSession = frozen.session
    val settingsPlayback = frozen.playback
    val onOpenSpatialStable = remember(viewModel) { { viewModel.selectTab(CarTab.SPATIAL) } }
    val onSelectQualitySlotStable = remember(viewModel) { { slot: Int, q: AudioQuality -> viewModel.setQualitySlot(slot, q) } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (!visible) Modifier.clearAndSetSemantics {} else Modifier)
            .graphicsLayer {
                alpha = if (visible) 1f else 0f
                translationX = if (visible) 0f else 100_000f
            },
    ) {
        val perfAudioSummary = remember(
            settingsPlayback.isPlaying,
            settingsPlayback.activeQuality,
            settingsPlayback.spatialDecision,
            settingsPlayback.isNativeMultichannelSource,
            settingsPlayback.activeSpatialEngine,
        ) {
            buildPerfAudioSummary(settingsPlayback)
        }
        SettingsPane(
            ui = settingsUi,
            session = settingsSession,
            perfFlow = viewModel.perfState,
            audioEngineSummary = perfAudioSummary,
            onOpenLoginDialog = viewModel::openLoginDialog,
            onTryRefresh = viewModel::tryRefreshSession,
            onLogout = viewModel::logout,
            onSelectQualitySlot = onSelectQualitySlotStable,
            onSelectAppVisualTheme = viewModel::setAppVisualTheme,
            onSelectAppColorMode = viewModel::setAppColorMode,
            onSelectHomeLayoutMode = viewModel::setHomeLayoutMode,
            onSelectNowPlayingTheme = viewModel::setNowPlayingTheme,
            onToggleAutoPlayOnLaunch = viewModel::setAutoPlayOnLaunch,
            onToggleVerticalSwipeTrack = viewModel::setVerticalSwipeTrackEnabled,
            onToggleNowPlayingLyricBlur = viewModel::setNowPlayingLyricBlur,
            onSetSheetDismissThresholdPct = viewModel::setSheetDismissThresholdPct,
            onOpenSpatial = onOpenSpatialStable,
            onRunDiagnostics = viewModel::runDiagnostics,
            onCheckUpdate = viewModel::openUpdateDialog,
            onPerfSettingsVisibleChange = viewModel::setPerfSettingsVisible,
            onTogglePerfOverlay = viewModel::setPerfOverlayVisible,
            onSetPerfOverlayMini = viewModel::setPerfOverlayMini,
            onResetPerfOverlayPosition = viewModel::resetPerfOverlayPosition,
            onResetPerfPeaks = viewModel::resetPerfPeaks,
            onRefreshCacheStats = viewModel::refreshStorageCacheStats,
            onSetAudioCacheLimitMb = viewModel::setAudioCacheLimitMb,
            onSetImageCacheLimitMb = viewModel::setImageCacheLimitMb,
            onClearAudioCache = viewModel::clearAudioCache,
            onClearImageCache = viewModel::clearImageCache,
            onClearUpdateCache = viewModel::clearUpdateAndTempCache,
            onClearAllCaches = viewModel::clearAllCaches,
            activeNarrowModule = activeSettingsSheetModule,
            onOpenNarrowModule = onOpenSettingsModuleSheet,
            isTabVisible = visible,
        )
    }
}

@Composable
internal fun NeedLoginRecommendPrompt(
    title: String,
    onGoLogin: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .passthroughVerticalNestedScroll(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = CarColors.TextMuted,
                modifier = Modifier.size(52.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(title, color = CarColors.TextSecondary, fontSize = 16.sp)
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onGoLogin,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CarColors.AccentGreen,
                    contentColor = Color(0xFF052E16),
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.height(50.dp),
            ) {
                Icon(Icons.Rounded.QrCode2, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("去扫码登录", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SearchPane(
    ui: CarUiState,
    currentSongMid: String?,
    isPlaying: Boolean,
    onSelectMode: (SearchMode) -> Unit,
    onQueryChange: (String) -> Unit,
    onSubmit: (String?) -> Unit,
    onPlaySong: (Int) -> Unit,
    onOpenAlbum: (AlbumSummary) -> Unit,
    onOpenPlaylist: (PlaylistSummary) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
) {
    val songKeywords = remember { listOf("周杰伦", "林俊杰", "陈奕迅", "邓紫棋", "毛不易", "告五人") }
    val albumKeywords = remember { listOf("周杰伦", "陶喆", "方大同", "林俊杰", "陈奕迅", "Taylor Swift") }
    val playlistKeywords = remember { listOf("车载DJ", "驾驶", "华语经典", "轻音乐", "粤语老歌", "沉浸电音") }

    val focusManager = LocalFocusManager.current
    val submitAndClearFocus: (String?) -> Unit = { q ->
        focusManager.clearFocus()
        onSubmit(q)
    }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isNarrowSearch = maxWidth < 600.dp
        val hPad = if (isNarrowSearch) 14.dp else 28.dp
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = hPad,
                    end = hPad,
                    top = if (isNarrowSearch) 4.dp else 14.dp,
                    bottom = if (isNarrowSearch) 10.dp else 18.dp,
                ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .passthroughVerticalNestedScroll(),
            ) {
            val searchSpec = currentAppThemeSpec
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = ui.searchQuery,
                    onValueChange = onQueryChange,
                    textStyle = TextStyle(color = CarColors.TextPrimary, fontSize = 15.sp),
                    placeholder = {
                        Text(
                            when (ui.searchMode) {
                                SearchMode.PLAYLISTS -> "搜车载歌单、心情或场景"
                                SearchMode.ALBUMS -> "搜专辑名或歌手完整专辑"
                                SearchMode.SONGS -> "搜歌名、歌手或专辑"
                            },
                            color = CarColors.TextMuted,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = CarColors.TextSecondary) },
                    trailingIcon = {
                        if (ui.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "清空", tint = CarColors.TextMuted)
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submitAndClearFocus(null) }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CarColors.AccentGreen,
                        unfocusedBorderColor = searchSpec.borderSubtle,
                        focusedContainerColor = searchSpec.cardSolid,
                        unfocusedContainerColor = searchSpec.cardSolid,
                        focusedTextColor = CarColors.TextPrimary,
                        unfocusedTextColor = CarColors.TextPrimary,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CarColors.AccentGreen,
                    modifier = Modifier
                        .height(52.dp)
                        .tactileClickable(pressedScale = 0.955f, haptic = true) { submitAndClearFocus(null) },
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = if (isNarrowSearch) 16.dp else 22.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("搜索", color = Color(0xFF042211), fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

        Spacer(Modifier.height(10.dp))

        val searchSegmentSpec = currentAppThemeSpec
        val searchModeSegment: @Composable (Modifier) -> Unit = { segMod ->
            Surface(
                modifier = segMod,
                shape = RoundedCornerShape(11.dp),
                color = searchSegmentSpec.segmentTrackBg,
                border = BorderStroke(0.85.dp, searchSegmentSpec.borderSubtle),
            ) {
                Row(
                    modifier = Modifier.padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    SearchMode.entries.forEach { mode ->
                        val sel = ui.searchMode == mode
                        val segBg by animateColorAsState(
                            targetValue = if (sel) searchSegmentSpec.glassFillStrong else Color.Transparent,
                            animationSpec = CarMotion.enterTween(160),
                            label = "searchModeBg",
                        )
                        Box(
                            modifier = (if (segMod != Modifier) Modifier.weight(1f) else Modifier)
                                .clip(RoundedCornerShape(8.dp))
                                .background(segBg)
                                .tactileClickable(pressedScale = 0.96f) { onSelectMode(mode) }
                                .padding(horizontal = 13.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = mode.title,
                                color = if (sel) CarColors.TextPrimary else CarColors.TextMuted,
                                fontSize = 12.5.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        val chips = when {
            ui.suggestions.isNotEmpty() && ui.searchMode != SearchMode.PLAYLISTS -> ui.suggestions
            ui.searchMode == SearchMode.PLAYLISTS -> playlistKeywords
            ui.searchMode == SearchMode.ALBUMS -> albumKeywords
            else -> songKeywords
        }

        if (isNarrowSearch) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                searchModeSegment(Modifier.fillMaxWidth())
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(chips, key = { it }, contentType = { "search_chip" }) { word ->
                        FrostedPillChip(
                            label = word,
                            selected = false,
                            onClick = { onSubmit(word) },
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                searchModeSegment(Modifier)
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(chips, key = { it }, contentType = { "search_chip" }) { word ->
                        FrostedPillChip(
                            label = word,
                            selected = false,
                            onClick = { onSubmit(word) },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
            }

        when {
            ui.isSearching -> CenteredLoading(
                when (ui.searchMode) {
                    SearchMode.PLAYLISTS -> "正在搜索歌单…"
                    SearchMode.ALBUMS -> "正在搜索专辑…"
                    SearchMode.SONGS -> "正在搜索歌曲…"
                }
            )
            ui.searchError.isNotBlank() -> CenteredMessage(ui.searchError, isError = true)
            ui.searchMode == SearchMode.PLAYLISTS -> {
                if (ui.searchPlaylistResults.isEmpty()) {
                    CenteredMessage("输入关键词或点选上方标签搜索歌单")
                } else {
                    PlaylistCardGrid(
                        playlists = ui.searchPlaylistResults,
                        onSelectPlaylist = onOpenPlaylist,
                    )
                }
            }
            ui.searchMode == SearchMode.ALBUMS -> {
                if (ui.searchAlbumResults.isEmpty()) {
                    CenteredMessage("输入专辑名或歌手名开始搜索整张专辑")
                } else {
                    AlbumCardGrid(
                        albums = ui.searchAlbumResults,
                        onSelectAlbum = onOpenAlbum,
                    )
                }
            }
            ui.searchResults.isEmpty() -> CenteredMessage("输入关键词或点选上方热门歌手开始搜索")
            else -> SongListView(
                songs = ui.searchResults,
                currentSongMid = currentSongMid,
                isPlaying = isPlaying,
                favoriteSongMids = ui.favoriteSongMids,
                showRank = false,
                onSongClick = onPlaySong,
                onToggleFavorite = onToggleFavorite,
                onPlayNext = onPlayNext,
                onAddToPlaylist = onAddToPlaylist,
                bottomPadding = if (isNarrowSearch) 120.dp else 96.dp,
            )
        }
        }
    }
}

// ---- 歌曲列表组件 ------------------------------------------------------------

@Composable
internal fun SongListView(
    songs: List<Song>,
    currentSongMid: String?,
    isPlaying: Boolean = false,
    favoriteSongMids: Set<String> = emptySet(),
    showRank: Boolean,
    onSongClick: (Int) -> Unit,
    onToggleFavorite: ((Song) -> Unit)? = null,
    onPlayNext: ((Song) -> Unit)? = null,
    onAddToPlaylist: ((Song) -> Unit)? = null,
    onRemoveSong: ((Int, Song) -> Unit)? = null,
    upcomingIndex: Int = -1,
    preloadedSongMid: String = "",
    bottomPadding: Dp = 96.dp,
) {
    val effectiveBottomPadding = if (LocalInOverlayDrawer.current) bottomPadding.coerceAtMost(24.dp) else bottomPadding
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isCompactList = maxWidth < 520.dp
        val rowHPad = if (isCompactList) 6.dp else 10.dp
        val coverSize = if (isCompactList) 42.dp else 46.dp
        val actionBtnSize = if (isCompactList) 30.dp else 34.dp
        val actionIconSize = if (isCompactList) 17.dp else 19.dp

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(bottom = effectiveBottomPadding),
        ) {
            itemsIndexed(
                items = songs,
                key = { idx, s -> "${s.mid}_$idx" },
                contentType = { _, _ -> "song_row" },
            ) { index, song ->
                val active = song.mid == currentSongMid
                val isLiked = song.mid in favoriteSongMids
                val isUpcoming = index == upcomingIndex && !active
                val isPreloaded = song.mid == preloadedSongMid && preloadedSongMid.isNotBlank() && !active
                val rowBg = if (active) CarColors.BgCardSelected else Color.Transparent
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(rowBg)
                            .then(
                                if (active) {
                                    Modifier.border(
                                        1.dp,
                                        CarColors.AccentGreen.copy(alpha = 0.34f),
                                        RoundedCornerShape(12.dp),
                                    )
                                } else if (isPreloaded) {
                                    Modifier.border(
                                        1.dp,
                                        CarColors.AccentSky.copy(alpha = 0.28f),
                                        RoundedCornerShape(12.dp),
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .tactileClickable(pressedScale = 0.988f, haptic = true) { onSongClick(index) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = rowHPad, vertical = if (isCompactList) 8.dp else 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (showRank) {
                                Text(
                                    text = "%02d".format(index + 1),
                                    style = CarType.TabularSmall,
                                    color = if (index < 3) CarColors.AccentGreen else CarColors.TextMuted,
                                    fontSize = if (isCompactList) 13.sp else 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.width(if (isCompactList) 24.dp else 30.dp),
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(coverSize)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(CarColors.BgCardSolid)
                                    .border(0.5.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(9.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (song.coverUrl.isNotBlank()) {
                                    CarCoverImage(
                                        url = song.coverUrl,
                                        decodeSizeDp = 46.dp,
                                        contentDescription = null,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(Icons.Rounded.Album, contentDescription = null, tint = CarColors.TextMuted, modifier = Modifier.size(20.dp))
                                }
                            }

                            Spacer(Modifier.width(if (isCompactList) 9.dp else 12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = song.title,
                                        color = if (active) CarColors.AccentGreen else CarColors.TextPrimary,
                                        fontSize = if (isCompactList) 14.sp else 15.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        letterSpacing = (-0.15).sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (isPreloaded || isUpcoming) {
                                        Spacer(Modifier.width(5.dp))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(
                                                    if (isPreloaded) CarColors.AccentSky.copy(alpha = 0.16f) else CarColors.AccentGreenSoft
                                                )
                                                .padding(horizontal = 4.5.dp, vertical = 1.dp),
                                        ) {
                                            Text(
                                                text = if (isPreloaded) "预载" else "下首",
                                                color = if (isPreloaded) CarColors.AccentSkyText else CarColors.AccentGreen,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                    if (song.isVip) {
                                        Spacer(Modifier.width(4.dp))
                                        SongVipBadge()
                                    }
                                    song.topQualityBadge?.let { badge ->
                                        Spacer(Modifier.width(4.dp))
                                        SongQualityBadge(badge = badge)
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = listOf(song.artists, song.albumName).filter { it.isNotBlank() }.joinToString(" · "),
                                    color = CarColors.TextSecondary,
                                    fontSize = if (isCompactList) 12.sp else 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            if (onPlayNext != null && !active) {
                                Box(
                                    modifier = Modifier
                                        .size(actionBtnSize)
                                        .clip(CircleShape)
                                        .tactileClickable(pressedScale = 0.88f, haptic = true) { onPlayNext(song) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.QueuePlayNext,
                                        contentDescription = "下一首播放",
                                        tint = CarColors.TextMuted,
                                        modifier = Modifier.size(if (isCompactList) 16.dp else 18.dp),
                                    )
                                }
                            }

                            if (onAddToPlaylist != null) {
                                Box(
                                    modifier = Modifier
                                        .size(actionBtnSize)
                                        .clip(CircleShape)
                                        .tactileClickable(pressedScale = 0.88f, haptic = true) { onAddToPlaylist(song) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                        contentDescription = "添加到歌单",
                                        tint = CarColors.TextMuted,
                                        modifier = Modifier.size(actionIconSize),
                                    )
                                }
                            }

                            if (onToggleFavorite != null) {
                                Box(
                                    modifier = Modifier
                                        .size(actionBtnSize)
                                        .clip(CircleShape)
                                        .tactileClickable(pressedScale = 0.86f, haptic = true) { onToggleFavorite(song) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        contentDescription = if (isLiked) "取消喜欢" else "喜欢",
                                        tint = if (isLiked) CarColors.AccentRose else CarColors.TextMuted,
                                        modifier = Modifier.size(actionIconSize),
                                    )
                                }
                            }

                            if (onRemoveSong != null) {
                                Box(
                                    modifier = Modifier
                                        .size(actionBtnSize)
                                        .clip(CircleShape)
                                        .tactileClickable(pressedScale = 0.88f, haptic = true) { onRemoveSong(index, song) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.RemoveCircleOutline,
                                        contentDescription = "移除",
                                        tint = CarColors.TextMuted,
                                        modifier = Modifier.size(if (isCompactList) 16.dp else 18.dp),
                                    )
                                }
                            } else if (active) {
                                Box(
                                    modifier = Modifier.width(if (isCompactList) 26.dp else 38.dp),
                                    contentAlignment = Alignment.CenterEnd,
                                ) {
                                    LiveAudioBars(
                                        isPlaying = isPlaying,
                                        color = CarColors.AccentGreen,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else if (!isCompactList && song.durationSec > 0) {
                                Text(
                                    text = formatMs(song.durationSec * 1000L),
                                    style = CarType.TabularSmall,
                                    modifier = Modifier.padding(start = 4.dp),
                                )
                            }
                        }
                    }
                    if (!active && index < songs.lastIndex) {
                        HorizontalDivider(
                            color = CarColors.DividerFaint,
                            thickness = 0.75.dp,
                            modifier = Modifier.padding(
                                start = if (showRank) (if (isCompactList) 80.dp else 98.dp) else (if (isCompactList) 57.dp else 68.dp),
                                end = rowHPad,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun QueuePanel(
    playback: PlaybackUiState,
    favoriteSongMids: Set<String>,
    onToggleFavorite: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    onRemoveAt: (Int) -> Unit,
    onSelectIndex: (Int) -> Unit,
    onClose: () -> Unit,
    showHeader: Boolean = true,
    contentPadding: Dp = 18.dp,
    bottomPadding: Dp = 24.dp,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding),
    ) {
        if (showHeader) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("当前播放队列 (${playback.queue.size})", style = CarType.SectionTitle)
                    if (playback.preloadedNextSongMid.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(CarColors.AccentSky.copy(alpha = 0.16f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "已预加载下首",
                                color = Color(0xFF7DD3FC),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(CarColors.GlassFill)
                        .border(1.dp, CarColors.BorderSubtle, CircleShape)
                        .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭队列", tint = CarColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        if (playback.queue.isEmpty()) {
            CenteredMessage("播放队列为空")
        } else {
            SongListView(
                songs = playback.queue,
                currentSongMid = playback.currentSong?.mid,
                isPlaying = playback.isPlaying,
                favoriteSongMids = favoriteSongMids,
                showRank = false,
                onSongClick = onSelectIndex,
                onToggleFavorite = onToggleFavorite,
                onAddToPlaylist = onAddToPlaylist,
                onRemoveSong = { idx, _ -> onRemoveAt(idx) },
                upcomingIndex = playback.upcomingIndex,
                preloadedSongMid = playback.preloadedNextSongMid,
                bottomPadding = bottomPadding,
            )
        }
    }
}

// ---- 经典主页桌面内嵌单胶囊菜单栏（与汽水极简主页「≡ 菜单」视觉 100% 统一） -----

@Composable
private fun ClassicEmbeddedMenuTopBar(
    activeTab: CarTab,
    onSelectTab: (CarTab) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val orderedTabs = remember {
        listOf(
            CarTab.DISCOVER,
            CarTab.SQUARE,
            CarTab.SPATIAL,
            CarTab.SEARCH,
            CarTab.SETTINGS,
        )
    }
    val isLightPill = currentAppThemeSpec.isLight
    val pillBg = if (isLightPill) Color(0xECFFFFFF) else Color.Black.copy(alpha = 0.30f)
    val pillBorder = if (isLightPill) Color(0x1C0F172A) else Color.White.copy(alpha = 0.16f)
    val pillFg = if (isLightPill) Color(0xFF111827) else Color.White.copy(alpha = 0.92f)
    val activeChipBg = if (isLightPill) Color(0x162563EB) else Color.White.copy(alpha = 0.18f)
    val activeChipFg = if (isLightPill) Color(0xFF1D4ED8) else Color.White

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = pillBg,
            border = BorderStroke(0.75.dp, pillBorder),
            modifier = Modifier
                .height(36.dp)
                .tactileClickable(pressedScale = 0.94f, haptic = true) {
                    menuExpanded = !menuExpanded
                },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (menuExpanded) Icons.Rounded.Close else Icons.Rounded.Menu,
                    contentDescription = if (menuExpanded) "收起菜单" else "展开菜单",
                    tint = pillFg,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = if (menuExpanded) "收起" else "菜单 · ${activeTab.title}",
                    color = pillFg,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }

        AnimatedVisibility(
            visible = menuExpanded,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(120)),
            modifier = Modifier.weight(1f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                orderedTabs.forEach { tab ->
                    val selected = tab == activeTab
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) activeChipBg else pillBg,
                        border = BorderStroke(0.75.dp, if (selected) activeChipFg.copy(alpha = 0.35f) else pillBorder),
                        modifier = Modifier
                            .height(34.dp)
                            .tactileClickable(pressedScale = 0.94f, haptic = true) {
                                onSelectTab(tab)
                                menuExpanded = false
                            },
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tab.title,
                                color = if (selected) activeChipFg else pillFg,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---- 分屏/窄屏顶部栏与迷你播控条 ----------------------------------------------

@Composable
private fun CompactTopNavBar(
    activeTab: CarTab,
    session: SessionState,
    hasUpdateBadge: Boolean = false,
    showAvatar: Boolean = true,
    onSelectTab: (CarTab) -> Unit,
    onOpenLoginDialog: () -> Unit,
) {
    // 顺序与横屏 LeftNavRail 完全一致，跨分屏/全屏保持零切换成本的肌肉记忆
    val orderedTabs = remember {
        listOf(
            CarTab.DISCOVER,
            CarTab.SQUARE,
            CarTab.SPATIAL,
            CarTab.SEARCH,
            CarTab.SETTINGS,
        )
    }
    val spec = currentAppThemeSpec
    val capsuleRimBrush = remember(spec) {
        Brush.verticalGradient(
            listOf(spec.compactNavBorderTop, spec.compactNavBorderBottom),
        )
    }
    val capsuleBgBrush = remember(spec) {
        Brush.verticalGradient(
            listOf(spec.compactNavBgTop, spec.compactNavBgBottom),
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val showAllLabels = maxWidth >= 490.dp

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 通透悬浮玻璃主导航胶囊：选中态温润高对比图文胶囊，窄屏未选中项纯图标留白呼吸，半屏全展示图文
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(capsuleBgBrush)
                    .frostedSatinSheen(spec, topAlpha = 0.05f)
                    .border(0.75.dp, capsuleRimBrush, RoundedCornerShape(999.dp))
                    .padding(3.5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    orderedTabs.forEach { tab ->
                        val selected = tab == activeTab
                        val bg by animateColorAsState(
                            targetValue = if (selected) spec.compactNavSelectedBg else Color.Transparent,
                            animationSpec = CarMotion.enterTween(160),
                            label = "compactNavBg",
                        )
                        val fg by animateColorAsState(
                            targetValue = if (selected) spec.compactNavSelectedFg else if (spec.isFrosted) Color(0xFFB8C0CC) else CarColors.TextSecondary,
                            animationSpec = CarMotion.enterTween(160),
                            label = "compactNavFg",
                        )
                        val tabIcon = when (tab) {
                            CarTab.DISCOVER -> Icons.Rounded.Home
                            CarTab.SQUARE -> Icons.Rounded.GridView
                            CarTab.SPATIAL -> Icons.Rounded.SurroundSound
                            CarTab.SEARCH -> Icons.Rounded.Search
                            CarTab.SETTINGS -> Icons.Rounded.Settings
                        }
                        val shortTitle = when (tab) {
                            CarTab.DISCOVER -> "主页"
                            CarTab.SQUARE -> "广场"
                            CarTab.SPATIAL -> "全景声"
                            CarTab.SEARCH -> "搜索"
                            CarTab.SETTINGS -> "设置"
                        }
                        val showLabel = showAllLabels || selected
                        val itemWeight = when {
                            showAllLabels -> 1f
                            selected -> 1.65f
                            else -> 1f
                        }

                        Box(
                            modifier = Modifier
                                .weight(itemWeight)
                                .fillMaxHeight()
                                .semantics(mergeDescendants = true) {}
                                .drawBehind {
                                    if (bg.alpha > 0.002f) {
                                        val r = size.height * 0.5f
                                        drawRoundRect(
                                            color = bg,
                                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
                                        )
                                    }
                                }
                                .tactileClickable(pressedScale = 0.94f, haptic = true) { onSelectTab(tab) }
                                .animateContentSize(animationSpec = CarMotion.enterTween(170)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = if (showLabel) 10.dp else 0.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                            ) {
                                Box {
                                    Icon(
                                        imageVector = tabIcon,
                                        contentDescription = if (showLabel) null else shortTitle,
                                        tint = fg,
                                        modifier = Modifier.size(if (showLabel) 16.5.dp else 19.dp),
                                    )
                                    if (tab == CarTab.SETTINGS && hasUpdateBadge) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(if (selected) Color(0xFF0E9F4E) else CarColors.AccentGreen),
                                        )
                                    }
                                }
                                AnimatedVisibility(
                                    visible = showLabel,
                                    enter = fadeIn(CarMotion.enterTween(150)) + expandHorizontally(CarMotion.enterTween(160)),
                                    exit = fadeOut(CarMotion.exitTween(100)) + shrinkHorizontally(CarMotion.exitTween(120)),
                                ) {
                                    Text(
                                        text = shortTitle,
                                        color = fg,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 右侧真实用户圆形头像（方案 B 压屏窗上方页眉已显示头像时可隐藏，让胶囊 100% 独占全宽）
            if (showAvatar) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = onOpenLoginDialog),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color(0x9411141C))
                        .border(0.75.dp, capsuleRimBrush, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (session.avatarUrl.isNotBlank()) {
                        CarCoverImage(
                            url = session.avatarUrl,
                            decodeSizeDp = 38.dp,
                            contentDescription = if (session.isLoggedIn) session.nickname.ifBlank { "账号管理" } else "登录",
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = if (session.isLoggedIn) "账号管理" else "登录",
                            tint = if (session.isLoggedIn) CarColors.TextPrimary else CarColors.TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(CarColors.BgDeep)
                        .padding(1.8.dp)
                        .clip(CircleShape)
                        .background(if (session.isLoggedIn) CarColors.AccentGreen else CarColors.VipGold),
                )
            }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
private fun qualitySpecSubtitle(q: AudioQuality): String = when (q) {
    AudioQuality.MASTER -> "192kHz / 24bit 母带"
    AudioQuality.HIRES -> "96kHz / 24bit 高解析"
    AudioQuality.ATMOS_71 -> "7.1.4 多声道全景"
    AudioQuality.ATMOS_51 -> "5.1 声道空间环绕"
    AudioQuality.DOLBY -> "Dolby Atmos 杜比"
    AudioQuality.ATMOS_2 -> "空间母带级立体声"
    AudioQuality.FLAC -> "CD 级无损 FLAC"
    AudioQuality.HQ_320 -> "320kbps 高品质"
    AudioQuality.STANDARD_128 -> "128kbps 标准省流"
}

/** 与全站 SongQualityBadge 严格对齐的音质语义配色（亮/暗双模式独立精调，杜绝发脏混色与低对比度）。 */
internal data class QualityTierColors(
    val accent: Color,
    val selectedCardBg: Color,
    val selectedBorder: Color,
    val selectedPillBg: Color,
    val selectedPillFg: Color,
    val badgeBg: Color,
    val badgeBorder: Color,
    val badgeFg: Color,
)

internal fun qualityTierColors(q: AudioQuality, isLight: Boolean): QualityTierColors {
    return when (q) {
        AudioQuality.MASTER -> if (isLight) {
            QualityTierColors(
                accent = Color(0xFFB45309),
                selectedCardBg = Color(0xFFFFFBF2),
                selectedBorder = Color(0xFFD97706),
                selectedPillBg = Color(0xFFC25E0A),
                selectedPillFg = Color.White,
                badgeBg = Color(0xFFFEF3C7),
                badgeBorder = Color(0x52D97706),
                badgeFg = Color(0xFF92400E),
            )
        } else {
            QualityTierColors(
                accent = Color(0xFFF59E0B),
                selectedCardBg = Color(0xFF261E12),
                selectedBorder = Color(0xFFF59E0B),
                selectedPillBg = Color(0xFFF59E0B),
                selectedPillFg = Color(0xFF1A1205),
                badgeBg = Color(0x2EF59E0B),
                badgeBorder = Color(0x66F59E0B),
                badgeFg = Color(0xFFFCD34D),
            )
        }
        AudioQuality.HIRES -> if (isLight) {
            QualityTierColors(
                accent = Color(0xFFC2410C),
                selectedCardBg = Color(0xFFFFF9F2),
                selectedBorder = Color(0xFFEA580C),
                selectedPillBg = Color(0xFFEA580C),
                selectedPillFg = Color.White,
                badgeBg = Color(0xFFFFEDD5),
                badgeBorder = Color(0x52EA580C),
                badgeFg = Color(0xFF9A3412),
            )
        } else {
            QualityTierColors(
                accent = Color(0xFFFB923C),
                selectedCardBg = Color(0xFF271B13),
                selectedBorder = Color(0xFFFB923C),
                selectedPillBg = Color(0xFFFB923C),
                selectedPillFg = Color(0xFF1F1106),
                badgeBg = Color(0x2EFB923C),
                badgeBorder = Color(0x66FB923C),
                badgeFg = Color(0xFFFDBA74),
            )
        }
        AudioQuality.ATMOS_71, AudioQuality.ATMOS_51, AudioQuality.DOLBY -> if (isLight) {
            QualityTierColors(
                accent = Color(0xFF0369A1),
                selectedCardBg = Color(0xFFF2F9FF),
                selectedBorder = Color(0xFF0284C7),
                selectedPillBg = Color(0xFF0284C7),
                selectedPillFg = Color.White,
                badgeBg = Color(0xFFE0F2FE),
                badgeBorder = Color(0x520284C7),
                badgeFg = Color(0xFF075985),
            )
        } else {
            QualityTierColors(
                accent = Color(0xFF38BDF8),
                selectedCardBg = Color(0xFF11212E),
                selectedBorder = Color(0xFF38BDF8),
                selectedPillBg = Color(0xFF38BDF8),
                selectedPillFg = Color(0xFF061B29),
                badgeBg = Color(0x2938BDF8),
                badgeBorder = Color(0x6638BDF8),
                badgeFg = Color(0xFF7DD3FC),
            )
        }
        AudioQuality.ATMOS_2 -> if (isLight) {
            QualityTierColors(
                accent = Color(0xFF6D28D9),
                selectedCardBg = Color(0xFFF8F5FF),
                selectedBorder = Color(0xFF7C3AED),
                selectedPillBg = Color(0xFF7C3AED),
                selectedPillFg = Color.White,
                badgeBg = Color(0xFFEDE9FE),
                badgeBorder = Color(0x527C3AED),
                badgeFg = Color(0xFF5B21B6),
            )
        } else {
            QualityTierColors(
                accent = Color(0xFFA78BFA),
                selectedCardBg = Color(0xFF1D182E),
                selectedBorder = Color(0xFFA78BFA),
                selectedPillBg = Color(0xFFA78BFA),
                selectedPillFg = Color(0xFF180C30),
                badgeBg = Color(0x29A78BFA),
                badgeBorder = Color(0x66A78BFA),
                badgeFg = Color(0xFFC4B5FD),
            )
        }
        AudioQuality.FLAC -> if (isLight) {
            QualityTierColors(
                accent = Color(0xFF15803D),
                selectedCardBg = Color(0xFFF1FDF5),
                selectedBorder = Color(0xFF16A34A),
                selectedPillBg = Color(0xFF16A34A),
                selectedPillFg = Color.White,
                badgeBg = Color(0xFFDCFCE7),
                badgeBorder = Color(0x5216A34A),
                badgeFg = Color(0xFF166534),
            )
        } else {
            QualityTierColors(
                accent = Color(0xFF1ED760),
                selectedCardBg = Color(0xFF11261A),
                selectedBorder = Color(0xFF1ED760),
                selectedPillBg = Color(0xFF1ED760),
                selectedPillFg = Color(0xFF042211),
                badgeBg = Color(0x291ED760),
                badgeBorder = Color(0x661ED760),
                badgeFg = Color(0xFF4ADE80),
            )
        }
        AudioQuality.HQ_320, AudioQuality.STANDARD_128 -> if (isLight) {
            QualityTierColors(
                accent = Color(0xFF15803D),
                selectedCardBg = Color(0xFFF1FDF5),
                selectedBorder = Color(0xFF16A34A),
                selectedPillBg = Color(0xFF16A34A),
                selectedPillFg = Color.White,
                badgeBg = Color(0xFFE9EEF6),
                badgeBorder = Color(0x260F172A),
                badgeFg = Color(0xFF334155),
            )
        } else {
            QualityTierColors(
                accent = Color(0xFF1ED760),
                selectedCardBg = Color(0xFF11261A),
                selectedBorder = Color(0xFF1ED760),
                selectedPillBg = Color(0xFF1ED760),
                selectedPillFg = Color(0xFF042211),
                badgeBg = Color(0x1EFFFFFF),
                badgeBorder = Color(0x33FFFFFF),
                badgeFg = Color(0xFFD4D4D8),
            )
        }
    }
}

private fun qualityTechCode(q: AudioQuality): String = when (q) {
    AudioQuality.MASTER -> "MASTER"
    AudioQuality.HIRES -> "Hi-Res"
    AudioQuality.ATMOS_71 -> "7.1.4"
    AudioQuality.ATMOS_51 -> "5.1"
    AudioQuality.DOLBY -> "Dolby"
    AudioQuality.ATMOS_2 -> "2.0"
    AudioQuality.FLAC -> "SQ"
    AudioQuality.HQ_320 -> "HQ"
    AudioQuality.STANDARD_128 -> "STD"
}

/** 统一等高 24dp 精密音响技术徽章（全部 9 档视觉重心整齐划一，亮暗双模高对比度）。 */
@Composable
private fun QualityTierBadgeIcon(
    quality: AudioQuality,
    colors: QualityTierColors,
    selected: Boolean,
    dimmed: Boolean,
) {
    val isLight = currentAppThemeSpec.isLight
    val shape = RoundedCornerShape(7.dp)
    val bg = when {
        dimmed -> if (isLight) Color(0x0E0F172A) else Color(0x14FFFFFF)
        selected -> colors.badgeBg
        else -> colors.badgeBg.copy(alpha = if (isLight) 0.78f else 0.72f)
    }
    val border = when {
        dimmed -> if (isLight) Color(0x180F172A) else Color(0x1FFFFFFF)
        selected -> colors.badgeBorder
        else -> colors.badgeBorder.copy(alpha = 0.65f)
    }
    val fg = when {
        dimmed -> CarColors.TextMuted
        else -> colors.badgeFg
    }
    Box(
        modifier = Modifier
            .height(24.dp)
            .clip(shape)
            .background(bg)
            .border(0.85.dp, border, shape)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = qualityTechCode(quality),
            color = fg,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.2.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun QualityPickerDialog(
    session: SessionState,
    activeQuality: AudioQuality?,
    currentSong: Song?,
    onSelect: (AudioQuality) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val slotTags = remember { listOf("首选", "次选", "备选") }
    val prioritySummary = remember(session.qualityPriorityChain) {
        session.qualityPriorityChain.joinToString(" › ") { it.shortLabel }
    }
    val hasDolbyCodec = remember { QqMusicRepository.deviceSupportsDolbyEac3() }
    val appThemeSpec = currentAppThemeSpec
    val isLight = appThemeSpec.isLight
    val palette = remember(appThemeSpec) { carModalSolidPalette(appThemeSpec) }
    val tiers = session.availableQualities
    val activeDotColor = remember(activeQuality, isLight) {
        if (activeQuality != null) qualityTierColors(activeQuality, isLight).accent else CarColors.AccentGreen
    }
    val vipScopeNote = when {
        session.canUseSvipQuality -> null
        !session.isLoggedIn -> "未登录 · 仅显示可用档位"
        else -> "${session.effectiveVipTier.badgeLabel} · 仅显示可用档位"
    }

    // 复用全站统一纯色固定头居中弹窗（同 Window 渲染，滚动不影响顶部 Header 与底部顺位栏）
    CarStandardCenterModal(
        title = "切换播放音质",
        onDismissRequest = onDismiss,
        maxWidth = 740.dp,
        compactMaxWidth = 456.dp,
        maxHeight = 620.dp,
        useInWindowOverlay = true,
        subtitleContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(activeDotColor),
                    )
                    Text(
                        text = if (activeQuality != null) {
                            "当前实播：${activeQuality.label} · ${qualitySpecSubtitle(activeQuality)}"
                        } else {
                            "默认顺位：$prioritySummary"
                        },
                        color = CarColors.TextSecondary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (vipScopeNote != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (isLight) Color(0x0E0F172A) else Color(0x18FFFFFF))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = vipScopeNote,
                            color = CarColors.TextMuted,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        },
        footer = { _ ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "降级顺位：$prioritySummary",
                    color = CarColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                )
                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.controlBg)
                        .border(0.85.dp, palette.border, RoundedCornerShape(999.dp))
                        .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onOpenSettings)
                        .padding(horizontal = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "自定义顺位",
                        color = CarColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = CarColors.TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        },
    ) { _, isCompactModal ->
        val isWideModal = !isCompactModal
        val columns = if (isWideModal) 3 else 2
        val rows = remember(tiers, columns) { tiers.chunked(columns) }

        // 对称精密音质矩阵卡（宽屏 3×3 / 窄屏 2 列，高对比度语义色阶 + 舒展字号，点选即刻生效）
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            rows.forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(11.dp),
                ) {
                    rowItems.forEach { q ->
                        val slotIdx = session.qualitySlotIndex(q)
                        val selected = slotIdx == 0
                        val dolbyMissing = q == AudioQuality.DOLBY && !hasDolbyCodec
                        val songHasTier = currentSong == null || !currentSong.hasFileMeta || currentSong.mayHaveQuality(q)
                        val isUnavailable = dolbyMissing || (!selected && !songHasTier)
                        val tierColors = qualityTierColors(q, isLight)

                        val statusLabel: String? = when {
                            dolbyMissing -> "无硬解"
                            slotIdx >= 0 -> slotTags[slotIdx]
                            !songHasTier -> "本曲无源"
                            q.isSvip -> "SVIP"
                            else -> null
                        }
                        val pillBg = when {
                            selected -> tierColors.selectedPillBg
                            dolbyMissing || !songHasTier -> if (isLight) Color(0x100F172A) else Color(0x14FFFFFF)
                            slotIdx > 0 -> tierColors.badgeBg
                            else -> if (isLight) Color(0x0D0F172A) else Color(0x14FFFFFF)
                        }
                        val pillFg = when {
                            selected -> tierColors.selectedPillFg
                            dolbyMissing || !songHasTier -> CarColors.TextMuted
                            slotIdx > 0 -> tierColors.badgeFg
                            else -> CarColors.TextMuted
                        }

                        val cardShape = RoundedCornerShape(16.dp)
                        val cardBgColor = when {
                            selected -> tierColors.selectedCardBg
                            isUnavailable -> if (isLight) Color(0xFFF8FAFC) else Color(0xFF191C26)
                            else -> palette.itemBg
                        }
                        val cardBorderColor = when {
                            selected -> tierColors.selectedBorder
                            slotIdx > 0 -> tierColors.selectedBorder.copy(alpha = if (isLight) 0.42f else 0.45f)
                            else -> palette.border
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(cardShape)
                                .background(cardBgColor)
                                .border(if (selected) 1.5.dp else 0.85.dp, cardBorderColor, cardShape)
                                .tactileClickable(pressedScale = 0.965f, haptic = true) {
                                    onSelect(q)
                                }
                                .padding(
                                    horizontal = if (isWideModal) 14.dp else 13.dp,
                                    vertical = if (isWideModal) 13.dp else 12.dp,
                                ),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    QualityTierBadgeIcon(
                                        quality = q,
                                        colors = tierColors,
                                        selected = selected,
                                        dimmed = isUnavailable,
                                    )
                                    if (statusLabel != null) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(pillBg)
                                                .padding(
                                                    horizontal = if (selected) 8.dp else 7.dp,
                                                    vertical = 3.dp,
                                                ),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = "已选",
                                                    tint = pillFg,
                                                    modifier = Modifier.size(12.dp),
                                                )
                                            }
                                            Text(
                                                text = statusLabel,
                                                color = pillFg,
                                                fontSize = 10.5.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = q.label,
                                        color = if (isUnavailable) CarColors.TextMuted else CarColors.TextPrimary,
                                        fontSize = if (isWideModal) 15.sp else 14.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                        letterSpacing = (-0.2).sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = qualitySpecSubtitle(q),
                                        color = when {
                                            isUnavailable -> CarColors.TextMuted.copy(alpha = 0.72f)
                                            selected -> CarColors.TextSecondary
                                            else -> CarColors.TextMuted
                                        },
                                        fontSize = if (isWideModal) 12.sp else 11.5.sp,
                                        fontWeight = FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    // 窄屏奇数项末行补齐对称空槽，避免单卡拉得过长破坏网格秩序
                    if (rowItems.size < columns) {
                        repeat(columns - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

// ---- 歌单广场网格 / 公开歌单详情页 / 歌单新建与选单弹窗 ----------------------

/** 紧凑型单行搜索框（基于 BasicTextField，杜绝 Material3 OutlinedTextField 小高度裁切文字的问题）。 */
@Composable
internal fun CompactSearchInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = CarColors.BgCard,
        border = BorderStroke(
            1.dp,
            if (value.isNotEmpty()) CarColors.AccentGreen.copy(alpha = 0.65f) else CarColors.BorderSubtle,
        ),
        modifier = modifier.height(38.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = CarColors.TextMuted,
                modifier = Modifier.size(15.dp),
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        color = CarColors.TextMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val compactFocusManager = LocalFocusManager.current
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { compactFocusManager.clearFocus() }),
                    textStyle = TextStyle(
                        color = CarColors.TextPrimary,
                        fontSize = 12.5.sp,
                    ),
                    cursorBrush = SolidColor(CarColors.AccentGreen),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (value.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .clickable { onValueChange("") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "清空",
                        tint = CarColors.TextMuted,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun PlaylistCardGrid(
    playlists: List<PlaylistSummary>,
    onSelectPlaylist: (PlaylistSummary) -> Unit,
    selectedPlaylistId: String = "",
    bottomPadding: Dp = 96.dp,
) {
    val effectiveBottomPadding = if (LocalInOverlayDrawer.current) bottomPadding.coerceAtMost(24.dp) else bottomPadding
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val columns = when {
            maxWidth >= 900.dp -> 4
            maxWidth >= 620.dp -> 3
            else -> 2
        }
        val rows = remember(playlists, columns) { playlists.chunked(columns) }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = effectiveBottomPadding),
        ) {
            items(
                count = rows.size,
                key = { rowIdx -> rows[rowIdx].firstOrNull()?.id?.let { "plrow_${rowIdx}_$it" } ?: "plrow_$rowIdx" },
                contentType = { "playlist_grid_row" },
            ) { rowIdx ->
                val chunk = rows[rowIdx]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    chunk.forEach { pl ->
                        val isSelected = selectedPlaylistId.isNotBlank() && pl.id == selectedPlaylistId
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) CarColors.BgCardSelected else CarColors.BgCard,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) CarColors.AccentGreen.copy(alpha = 0.55f) else CarColors.BorderSubtle,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(88.dp)
                                .tactileClickable(pressedScale = 0.975f, haptic = true) { onSelectPlaylist(pl) },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(CarColors.BgRail),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (pl.coverUrl.isNotBlank()) {
                                        CarCoverImage(
                                            url = pl.coverUrl,
                                            decodeSizeDp = 56.dp,
                                            contentDescription = null,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = when {
                                                pl.isFavorite -> Icons.Rounded.Favorite
                                                pl.isCollected -> Icons.Rounded.Bookmark
                                                else -> Icons.Rounded.LibraryMusic
                                            },
                                            contentDescription = null,
                                            tint = when {
                                                pl.isFavorite -> Color(0xFFF43F5E)
                                                pl.isCollected -> Color(0xFF38BDF8)
                                                else -> CarColors.AccentGreen
                                            },
                                        )
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = pl.title,
                                        color = if (isSelected) CarColors.AccentGreen else CarColors.TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        lineHeight = 17.sp,
                                    )
                                    Text(
                                        text = buildString {
                                            if (pl.isFavorite) append("红心 · ")
                                            else if (pl.isCollected) append("收藏 · ")
                                            else if (pl.isOwnCreated) append("自建 · ")
                                            if (pl.songCount > 0) append("${pl.songCount}首")
                                            if (pl.playCountText.isNotBlank()) {
                                                if (isNotEmpty()) append(" · ")
                                                append("${pl.playCountText}播")
                                            }
                                            if (isEmpty() && pl.creatorName.isNotBlank()) append(pl.creatorName)
                                        }.ifBlank { pl.subtitle },
                                        color = if (pl.isCollected) CarColors.AccentSkyText else CarColors.TextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    repeat(columns - chunk.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** 公开歌单压屏窗内容（统一顶栏拉手 + 圆形 ✕ + 下滑关闭，宽屏双栏与窄屏竖排均保留完整歌单搜索/收藏/播放能力）。 */
@Composable
private fun PublicPlaylistSheetContent(
    playlist: PlaylistSummary,
    songs: List<Song>,
    isLoading: Boolean,
    error: String,
    isCollected: Boolean,
    isMutating: Boolean,
    currentSongMid: String?,
    isPlaying: Boolean,
    favoriteSongMids: Set<String>,
    pullScope: PullDismissScope,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onToggleCollect: () -> Unit,
    onPlaySong: (Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
) {
    var filterQuery by remember(playlist.id) { mutableStateOf("") }
    val filteredSongs = remember(songs, filterQuery) {
        val q = filterQuery.trim()
        if (q.isEmpty()) songs
        else songs.filter { s ->
            s.title.contains(q, ignoreCase = true) ||
                s.artists.contains(q, ignoreCase = true) ||
                s.albumName.contains(q, ignoreCase = true)
        }
    }
    val totalMinutes = remember(songs) { (songs.sumOf { it.durationSec } / 60).coerceAtLeast(0) }
    val detailAmbientState = rememberCoverAmbientColor(playlist.coverUrl)
    val sheetSpec = currentAppThemeSpec

    CompositionLocalProvider(LocalInOverlayDrawer provides true) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val c = detailAmbientState.value
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                c.copy(alpha = if (sheetSpec.isLight) 0.14f else 0.28f),
                                c.copy(alpha = if (sheetSpec.isLight) 0.04f else 0.08f),
                                Color.Transparent,
                            )
                        )
                    )
                },
        ) {
            PullDismissGrabber(scope = pullScope)
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                val wideLayout = maxWidth >= 660.dp
                if (wideLayout) {
        // YesPlayMusic 经典左固定大封面 + 右全宽无框曲目列表双栏压屏窗
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 0.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
        ) {
            // 左侧固定大封面与主控列
            Column(
                modifier = Modifier
                    .width(276.dp)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val detailSpec = currentAppThemeSpec
                // 260dp 超大无框质感封面（支持按住封面区下拉关闭）
                Box(
                    modifier = Modifier
                        .size(260.dp)
                        .then(pullScope.pullHandleModifier)
                        .clip(RoundedCornerShape(18.dp))
                        .background(CarColors.BgCardSolid)
                        .border(1.dp, detailSpec.borderSubtle, RoundedCornerShape(18.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (playlist.coverUrl.isNotBlank()) {
                        CarCoverImage(
                            url = playlist.coverUrl,
                            decodeSizeDp = 260.dp,
                            contentDescription = playlist.title,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            Icons.Rounded.LibraryMusic,
                            contentDescription = null,
                            tint = CarColors.AccentGreen,
                            modifier = Modifier.size(56.dp),
                        )
                    }
                }

                Text(
                    text = listOfNotNull(
                        "歌单",
                        playlist.playCountText.takeIf { it.isNotBlank() }?.let { "${it}播放" },
                    ).joinToString(" · "),
                    color = CarColors.TextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )

                Text(
                    text = playlist.title,
                    color = CarColors.TextPrimary,
                    fontSize = 25.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.6).sp,
                    lineHeight = 30.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                if (playlist.creatorName.isNotBlank()) {
                    Text(
                        text = playlist.creatorName,
                        color = CarColors.TextSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.height(2.dp))

                // 纯白高对比「▶ 播放」胶囊 + 圆形随机 / 收藏操作钮（复刻图 3 左下角控制组）
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (songs.isNotEmpty()) detailSpec.heroActionBg else CarColors.GlassFill,
                        modifier = Modifier
                            .height(42.dp)
                            .tactileClickable(enabled = songs.isNotEmpty(), pressedScale = 0.95f, haptic = true, onClick = onPlayAll),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = if (songs.isNotEmpty()) detailSpec.heroActionFg else CarColors.TextMuted,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                "播放",
                                color = if (songs.isNotEmpty()) detailSpec.heroActionFg else CarColors.TextMuted,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(detailSpec.glassFill)
                            .border(0.75.dp, detailSpec.borderSubtle, CircleShape)
                            .tactileClickable(enabled = songs.isNotEmpty(), pressedScale = 0.92f, haptic = true, onClick = onShuffleAll),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Shuffle, contentDescription = "随机播放", tint = CarColors.TextPrimary, modifier = Modifier.size(19.dp))
                    }

                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(if (isCollected) CarColors.AccentSky.copy(alpha = 0.20f) else detailSpec.glassFill)
                            .border(
                                0.75.dp,
                                if (isCollected) CarColors.AccentSky.copy(alpha = 0.55f) else detailSpec.borderSubtle,
                                CircleShape,
                            )
                            .tactileClickable(enabled = !isMutating, pressedScale = 0.92f, haptic = true, onClick = onToggleCollect),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isCollected) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            contentDescription = if (isCollected) "取消收藏" else "收藏歌单",
                            tint = if (isCollected) CarColors.AccentSky else CarColors.TextPrimary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }

            // 右侧全宽曲目区（顶栏「曲目」 + 「XX 首 · XX 分钟」 + 轻量筛选）
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(pullScope.pullHandleModifier)
                        .padding(top = 4.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "曲目",
                        color = CarColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = buildString {
                            val cnt = if (songs.isNotEmpty()) songs.size else playlist.songCount
                            if (cnt > 0) append("$cnt 首")
                            if (totalMinutes > 0) {
                                if (isNotEmpty()) append(" · ")
                                append("$totalMinutes 分钟")
                            }
                        },
                        style = CarType.TabularSmall.copy(color = CarColors.TextMuted, fontSize = 12.5.sp),
                        modifier = Modifier.weight(1f),
                    )
                    CompactSearchInput(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        placeholder = "筛歌名 / 歌手",
                        modifier = Modifier.width(210.dp),
                    )
                    Box(
                        modifier = Modifier
                            .size(PlayerChromeTokens.TopControlHeight)
                            .clip(CircleShape)
                            .background(sheetSpec.glassFillStrong)
                            .border(0.75.dp, sheetSpec.borderSubtle, CircleShape)
                            .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = pullScope.dismissAnimated),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = CarColors.TextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                when {
                    isLoading -> CenteredLoading("正在加载歌单曲目…")
                    error.isNotBlank() -> CenteredMessage(error, isError = true)
                    filteredSongs.isEmpty() && filterQuery.isNotBlank() -> CenteredMessage("歌单内未匹配到「$filterQuery」")
                    else -> SongListView(
                        songs = filteredSongs,
                        currentSongMid = currentSongMid,
                        isPlaying = isPlaying,
                        favoriteSongMids = favoriteSongMids,
                        showRank = true,
                        onSongClick = { idx ->
                            val target = filteredSongs.getOrNull(idx)
                            val realIdx = if (target != null) songs.indexOfFirst { it.mid == target.mid } else idx
                            onPlaySong(if (realIdx >= 0) realIdx else idx)
                        },
                        onToggleFavorite = onToggleFavorite,
                        onPlayNext = onPlayNext,
                        onAddToPlaylist = onAddToPlaylist,
                    )
                }
            }
        }
        } else {
            // 小窗口 / 竖分屏专属上下排布：紧凑歌单头卡（整块支持下拉关闭 + 右上圆形 ✕）+ 全宽筛选与曲目列表
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val compactDetailSpec = currentAppThemeSpec
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(pullScope.pullHandleModifier),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CarColors.BgCardSolid)
                            .border(0.75.dp, compactDetailSpec.borderSubtle, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (playlist.coverUrl.isNotBlank()) {
                            CarCoverImage(
                                url = playlist.coverUrl,
                                decodeSizeDp = 64.dp,
                                contentDescription = playlist.title,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(Icons.Rounded.LibraryMusic, contentDescription = null, tint = CarColors.AccentGreen, modifier = Modifier.size(26.dp))
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = playlist.title,
                            color = CarColors.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 20.sp,
                        )
                        Text(
                            text = buildString {
                                val cnt = if (songs.isNotEmpty()) songs.size else playlist.songCount
                                if (cnt > 0) append("$cnt 首")
                                if (totalMinutes > 0) {
                                    if (isNotEmpty()) append(" · ")
                                    append("$totalMinutes 分钟")
                                }
                                if (playlist.creatorName.isNotBlank()) {
                                    if (isNotEmpty()) append(" · ")
                                    append(playlist.creatorName)
                                }
                            },
                            color = CarColors.TextMuted,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(PlayerChromeTokens.TopControlHeight)
                            .clip(CircleShape)
                            .background(compactDetailSpec.glassFillStrong)
                            .border(0.75.dp, compactDetailSpec.borderSubtle, CircleShape)
                            .tactileClickable(pressedScale = 0.90f, haptic = true, onClick = pullScope.dismissAnimated),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = CarColors.TextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (songs.isNotEmpty()) compactDetailSpec.heroActionBg else CarColors.GlassFill,
                        modifier = Modifier
                            .height(36.dp)
                            .tactileClickable(enabled = songs.isNotEmpty(), pressedScale = 0.95f, haptic = true, onClick = onPlayAll),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = if (songs.isNotEmpty()) compactDetailSpec.heroActionFg else CarColors.TextMuted,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                "播放",
                                color = if (songs.isNotEmpty()) compactDetailSpec.heroActionFg else CarColors.TextMuted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(compactDetailSpec.glassFill)
                            .border(0.75.dp, compactDetailSpec.borderSubtle, CircleShape)
                            .tactileClickable(enabled = songs.isNotEmpty(), pressedScale = 0.92f, haptic = true, onClick = onShuffleAll),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Shuffle, contentDescription = "随机播放", tint = CarColors.TextPrimary, modifier = Modifier.size(17.dp))
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (isCollected) CarColors.AccentSky.copy(alpha = 0.20f) else compactDetailSpec.glassFill)
                            .border(0.75.dp, if (isCollected) CarColors.AccentSky.copy(alpha = 0.55f) else compactDetailSpec.borderSubtle, CircleShape)
                            .tactileClickable(enabled = !isMutating, pressedScale = 0.92f, haptic = true, onClick = onToggleCollect),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isCollected) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            contentDescription = if (isCollected) "取消收藏" else "收藏歌单",
                            tint = if (isCollected) CarColors.AccentSky else CarColors.TextPrimary,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    CompactSearchInput(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        placeholder = "筛歌名 / 歌手",
                        modifier = Modifier.weight(1f),
                    )
                }

                Box(modifier = Modifier.weight(1f)) {
                    when {
                        isLoading -> CenteredLoading("正在加载歌单曲目…")
                        error.isNotBlank() -> CenteredMessage(error, isError = true)
                        filteredSongs.isEmpty() && filterQuery.isNotBlank() -> CenteredMessage("歌单内未匹配到「$filterQuery」")
                        else -> SongListView(
                            songs = filteredSongs,
                            currentSongMid = currentSongMid,
                            isPlaying = isPlaying,
                            favoriteSongMids = favoriteSongMids,
                            showRank = true,
                            onSongClick = { idx ->
                                val target = filteredSongs.getOrNull(idx)
                                val realIdx = if (target != null) songs.indexOfFirst { it.mid == target.mid } else idx
                                onPlaySong(if (realIdx >= 0) realIdx else idx)
                            },
                            onToggleFavorite = onToggleFavorite,
                            onPlayNext = onPlayNext,
                            onAddToPlaylist = onAddToPlaylist,
                            bottomPadding = 24.dp,
                        )
                    }
                }
            }
        }
        }
        }
    }
}

@Composable
private fun CreatePlaylistDialog(
    isBusy: Boolean,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val spec = currentAppThemeSpec
    var name by remember { mutableStateOf("") }
    CarScaledAlertDialog(
        onDismissRequest = onDismiss,
        maxWidth = 520.dp,
        title = { Text("新建自建歌单", style = CarType.SectionTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("创建后将同步至 QQ 音乐账号，可直接向歌单添加歌曲。", color = CarColors.TextMuted, fontSize = 12.sp)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("例如：领克 08 晚间兜风", color = CarColors.TextMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CarColors.AccentGreen,
                        unfocusedBorderColor = spec.borderSubtle,
                        focusedContainerColor = spec.cardSolid,
                        unfocusedContainerColor = spec.cardSolid,
                        focusedTextColor = CarColors.TextPrimary,
                        unfocusedTextColor = CarColors.TextPrimary,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name) },
                enabled = !isBusy && name.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CarColors.AccentGreen,
                    contentColor = Color(0xFF052E16),
                ),
            ) {
                Text(if (isBusy) "创建中…" else "创建", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = CarColors.TextSecondary)
            }
        },
    )
}

@Composable
private fun AddToPlaylistDialog(
    song: Song,
    playlists: List<PlaylistSummary>,
    isBusy: Boolean,
    onSelectPlaylist: (PlaylistSummary) -> Unit,
    onCreateNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    val spec = currentAppThemeSpec
    val scroll = rememberScrollState()
    CarScaledAlertDialog(
        onDismissRequest = onDismiss,
        maxWidth = 560.dp,
        title = {
            Column {
                Text("添加到歌单", style = CarType.SectionTitle)
                Text(
                    text = "${song.title} · ${song.artists}",
                    color = CarColors.TextMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = CarColors.AccentGreenSoft,
                    border = BorderStroke(1.dp, CarColors.AccentGreen.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !isBusy, onClick = onCreateNew),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = CarColors.AccentGreen, modifier = Modifier.size(20.dp))
                        Text("新建歌单…", color = CarColors.AccentGreen, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (playlists.isEmpty()) {
                    Text("暂未加载到可编辑歌单，请稍候或新建歌单", color = CarColors.TextMuted, fontSize = 13.sp)
                } else {
                    playlists.forEach { pl ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = spec.cardSurface,
                            border = BorderStroke(0.85.dp, spec.borderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !isBusy) { onSelectPlaylist(pl) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = if (pl.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.LibraryMusic,
                                    contentDescription = null,
                                    tint = if (pl.isFavorite) Color(0xFFF43F5E) else CarColors.AccentGreen,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pl.title, color = CarColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${pl.songCount} 首", color = CarColors.TextMuted, fontSize = 11.5.sp)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = CarColors.TextSecondary)
            }
        },
    )
}

@Composable
internal fun CenteredLoading(text: String) = CarCenteredLoading(text)

@Composable
internal fun CenteredMessage(text: String, isError: Boolean = false) = CarCenteredMessage(text, isError)

internal fun formatMs(ms: Long): String = FormatUtils.formatDurationMs(ms)

@Composable
private fun ToastOverlayHost(
    toastFlow: kotlinx.coroutines.flow.StateFlow<String>,
    modifier: Modifier = Modifier,
) {
    val message by toastFlow.collectAsState()
    SonnerFloatingToast(
        message = message,
        modifier = modifier,
    )
}

private fun findActivity(context: Context): Activity? {
    var ctx: Context? = context
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

internal fun findActivityWindow(context: Context): Window? = findActivity(context)?.window

internal fun buildPerfAudioSummary(playback: PlaybackUiState): String {
    if (playback.currentSong == null) return "待机"
    val quality = playback.activeQuality?.shortLabel ?: if (playback.isLoading) "解析中" else "待播"
    val decision = playback.spatialDecision
    val dsp = when {
        decision == null -> "原声"
        decision.effectiveMode == SpatialSchemeMode.BYPASS -> "原声直通"
        decision.effectiveMode == SpatialSchemeMode.NATIVE_PASSTHROUGH || playback.isNativeMultichannelSource ->
            "原生多声道直通"
        decision.effectiveMode == SpatialSchemeMode.SAF_NATIVE ->
            "SAF ${decision.resolvedLayout.shortLabel}"
        decision.effectiveMode == SpatialSchemeMode.STFT_KOTLIN ->
            "STFT ${decision.resolvedLayout.shortLabel}"
        else -> decision.effectiveMode.shortLabel
    }
    val playTag = if (playback.isPlaying) "播放中" else "已暂停"
    return "$quality · $dsp · $playTag"
}
