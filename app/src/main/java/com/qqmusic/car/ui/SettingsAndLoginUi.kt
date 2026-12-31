package com.qqmusic.car.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.SwipeDown
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.qqmusic.car.carplay.EmbeddedCarPlayManager
import com.qqmusic.car.carplay.ui.EmbeddedCarPlaySettingsContent
import com.qqmusic.car.carplay.ui.EmbeddedCarPlaySettingsNav
import com.qqmusic.car.data.AccountVipTier
import com.qqmusic.car.data.ApkInstallerTarget
import com.qqmusic.car.data.AppUpdater
import com.qqmusic.car.data.AudioQuality
import com.qqmusic.car.data.DiagnosticItem
import com.qqmusic.car.data.DiagnosticStatus
import com.qqmusic.car.data.QqMusicRepository
import com.qqmusic.car.data.QqSessionStore
import com.qqmusic.car.data.QrLoginType
import com.qqmusic.car.data.SessionState
import com.qqmusic.car.launcher.LauncherExperimentalSettingsContent
import com.qqmusic.car.perf.AppPerfSnapshot
import com.qqmusic.car.ui.components.CarSwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 融合式旗舰车机设置页（窄屏方案 A 分层钻取目录 × 宽屏方案 B 双栏 Master-Detail 仪表台）：
 * - **窄屏 / 桌面 1/3 压屏窗（< 700.dp）**：彻底取消万米瀑布流与截断横向胶囊，首屏仅展示「个人身份卡 + 2×2 高频快捷磁贴 + 3 组彩色方圆目录」，点入后平滑右推进入专注二级子页；
 * - **宽屏独立设置页（>= 700.dp）**：左侧固定 256.dp 导航侧栏（顶部身份卡 + 7 大类高亮项），右侧宽敞专注详情控制面板与可视化缩略切换卡。
 */
internal enum class SettingsModule(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val tintColor: Color,
) {
    PLAYBACK("播放与音质", "三档默认音质顺位与启动自动续播", Icons.Rounded.HighQuality, Color(0xFF2563EB)),
    APPEARANCE("外观与主题", "亮暗外观、材质风格、主页形态与播放页皮肤", Icons.Rounded.Palette, Color(0xFFEC4899)),
    LAUNCHER("车机桌面", "三栏分屏桌面、原车地图与外观偏好", Icons.Rounded.Dashboard, Color(0xFF0EA5E9)),
    CARPLAY("无线 CarPlay", "内嵌 CarPlay 自动连接、头枕导航与 7.1.2 分轨", Icons.Rounded.DirectionsCar, Color(0xFF16A34A)),
    PERF_STORAGE("性能与存储", "实时性能悬浮监控、磁盘占用统计与缓存清理", Icons.Rounded.Speed, Color(0xFFF59E0B)),
    ACCOUNT_VERSION("账号与版本", "QQ 音乐账号同步、会员权益与在线更新", Icons.Rounded.Info, Color(0xFF3B82F6)),
    ADVANCED("实验室与诊断", "应用权限管理与协议链路自检", Icons.Rounded.VerifiedUser, Color(0xFF8B5CF6)),
}

@Composable
internal fun SettingsPane(
    ui: CarUiState,
    session: SessionState,
    perfFlow: StateFlow<AppPerfSnapshot>,
    audioEngineSummary: String,
    onOpenLoginDialog: () -> Unit,
    onTryRefresh: () -> Unit,
    onLogout: () -> Unit,
    onSelectQualitySlot: (Int, AudioQuality) -> Unit,
    onSelectAppVisualTheme: (AppVisualTheme) -> Unit,
    onSelectAppColorMode: (AppColorMode) -> Unit,
    onSelectHomeLayoutMode: (HomeLayoutMode) -> Unit,
    onSelectNowPlayingTheme: (NowPlayingTheme) -> Unit,
    onToggleAutoPlayOnLaunch: (Boolean) -> Unit,
    onToggleVerticalSwipeTrack: (Boolean) -> Unit,
    onToggleNowPlayingLyricBlur: (Boolean) -> Unit,
    onSetSheetDismissThresholdPct: (Int) -> Unit,
    onOpenSpatial: () -> Unit,
    onRunDiagnostics: () -> Unit,
    onCheckUpdate: () -> Unit,
    onPerfSettingsVisibleChange: (Boolean) -> Unit,
    onTogglePerfOverlay: (Boolean) -> Unit,
    onSetPerfOverlayMini: (Boolean) -> Unit,
    onResetPerfOverlayPosition: () -> Unit,
    onResetPerfPeaks: () -> Unit,
    onRefreshCacheStats: () -> Unit,
    onSetAudioCacheLimitMb: (Int) -> Unit,
    onSetImageCacheLimitMb: (Int) -> Unit,
    onClearAudioCache: () -> Unit,
    onClearImageCache: () -> Unit,
    onClearUpdateCache: () -> Unit,
    onClearAllCaches: () -> Unit,
    activeNarrowModule: SettingsModule? = null,
    onOpenNarrowModule: (SettingsModule) -> Unit = {},
    isTabVisible: Boolean = true,
) {
    val context = LocalContext.current
    val spec = currentAppThemeSpec
    val inOverlayDrawer = LocalInOverlayDrawer.current
    var wideSelectedModule by remember { mutableStateOf(SettingsModule.APPEARANCE) }
    val pendingFocusCarPlay by EmbeddedCarPlaySettingsNav.pendingFocusCarPlay.collectAsState()
    val embeddedCarPlayState by EmbeddedCarPlayManager.state.collectAsState()
    var qualityDialogSlot by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(Unit) {
        onRefreshCacheStats()
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideMasterDetail = maxWidth >= 700.dp
        val activeDetailModule = if (isWideMasterDetail) wideSelectedModule else activeNarrowModule
        val showPerfSection = activeDetailModule == SettingsModule.PERF_STORAGE

        LaunchedEffect(pendingFocusCarPlay, isWideMasterDetail) {
            if (pendingFocusCarPlay) {
                wideSelectedModule = SettingsModule.CARPLAY
                if (!isWideMasterDetail) {
                    onOpenNarrowModule(SettingsModule.CARPLAY)
                }
                EmbeddedCarPlaySettingsNav.consumeFocusCarPlaySettings()
            }
        }

        DisposableEffect(showPerfSection, isTabVisible) {
            onPerfSettingsVisibleChange(isTabVisible && showPerfSection)
            onDispose { onPerfSettingsVisibleChange(false) }
        }

        val desktopSummary = "三栏模式"
        val cacheTotalText = remember(ui.cacheStats.totalDiskBytes, ui.cacheStats.isScanning) {
            val b = ui.cacheStats.totalDiskBytes
            when {
                ui.cacheStats.isScanning && b == 0L -> "统计中"
                b <= 0L -> "0 MB"
                b < 1024L * 1024L -> "%.0f KB".format(b / 1024.0)
                b < 1024L * 1024L * 1024L -> "%.1f MB".format(b / (1024.0 * 1024.0))
                else -> "%.2f GB".format(b / (1024.0 * 1024.0 * 1024.0))
            }
        }
        val primaryQualityLabel = session.qualityPriorityChain.firstOrNull()?.shortLabel ?: "HQ"
        val carPlaySummary = when {
            embeddedCarPlayState.isConfiguredReady -> "已接管"
            embeddedCarPlayState.readiness.mfiReady -> "可接管"
            else -> "不满足条件"
        }

        if (isWideMasterDetail) {
            // ─────────── 宽屏形态：方案 B 双栏 Master-Detail 仪表台 ───────────
            val railBg = if (spec.isLight) Color(0xFFF5F7FB) else Color(0xFF101623)
            val accentBlue = if (spec.isLight) Color(0xFF2563EB) else Color(0xFF60A5FA)
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .width(256.dp)
                        .fillMaxHeight()
                        .background(railBg)
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SettingsCompactProfileCard(
                        session = session,
                        versionText = "v${ui.currentVersionName}",
                        hasUpdate = ui.availableUpdate != null,
                        selected = wideSelectedModule == SettingsModule.ACCOUNT_VERSION,
                        onClick = { wideSelectedModule = SettingsModule.ACCOUNT_VERSION },
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        SettingsModule.entries.forEach { mod ->
                            val selected = wideSelectedModule == mod
                            val showDot = (mod == SettingsModule.ACCOUNT_VERSION && ui.availableUpdate != null) ||
                                (mod == SettingsModule.CARPLAY && embeddedCarPlayState.isConfiguredReady) ||
                                (mod == SettingsModule.PERF_STORAGE && ui.showPerfOverlay)
                            val rowBg = if (selected) {
                                accentBlue.copy(alpha = if (spec.isLight) 0.12f else 0.22f)
                            } else {
                                Color.Transparent
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(rowBg)
                                    .tactileClickable(pressedScale = 0.97f, haptic = true) {
                                        wideSelectedModule = mod
                                    }
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(11.dp),
                            ) {
                                Icon(
                                    imageVector = mod.icon,
                                    contentDescription = null,
                                    tint = if (selected) accentBlue else CarColors.TextSecondary,
                                    modifier = Modifier.size(19.dp),
                                )
                                Text(
                                    text = mod.title,
                                    color = if (selected) accentBlue else CarColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (showDot) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(CarColors.AccentGreen),
                                    )
                                }
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .width(0.75.dp)
                        .fillMaxHeight()
                        .background(spec.dividerFaint),
                )

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    AnimatedContent(
                        targetState = wideSelectedModule,
                        transitionSpec = {
                            fadeIn(CarMotion.enterTween(160)) togetherWith fadeOut(CarMotion.exitTween(110))
                        },
                        label = "wideSettingsDetail",
                    ) { mod ->
                        SettingsModuleDetailContent(
                            module = mod,
                            compact = false,
                            ui = ui,
                            session = session,
                            perfFlow = perfFlow,
                            audioEngineSummary = audioEngineSummary,
                            onOpenLoginDialog = onOpenLoginDialog,
                            onTryRefresh = onTryRefresh,
                            onLogout = onLogout,
                            onSelectQualitySlot = onSelectQualitySlot,
                            onSelectAppVisualTheme = onSelectAppVisualTheme,
                            onSelectAppColorMode = onSelectAppColorMode,
                            onSelectHomeLayoutMode = onSelectHomeLayoutMode,
                            onSelectNowPlayingTheme = onSelectNowPlayingTheme,
                            onToggleAutoPlayOnLaunch = onToggleAutoPlayOnLaunch,
                            onToggleVerticalSwipeTrack = onToggleVerticalSwipeTrack,
                            onToggleNowPlayingLyricBlur = onToggleNowPlayingLyricBlur,
                            onSetSheetDismissThresholdPct = onSetSheetDismissThresholdPct,
                            onRunDiagnostics = onRunDiagnostics,
                            onCheckUpdate = onCheckUpdate,
                            onTogglePerfOverlay = onTogglePerfOverlay,
                            onSetPerfOverlayMini = onSetPerfOverlayMini,
                            onResetPerfOverlayPosition = onResetPerfOverlayPosition,
                            onResetPerfPeaks = onResetPerfPeaks,
                            onRefreshCacheStats = onRefreshCacheStats,
                            onSetAudioCacheLimitMb = onSetAudioCacheLimitMb,
                            onSetImageCacheLimitMb = onSetImageCacheLimitMb,
                            onClearAudioCache = onClearAudioCache,
                            onClearImageCache = onClearImageCache,
                            onClearUpdateCache = onClearUpdateCache,
                            onClearAllCaches = onClearAllCaches,
                        )
                    }
                }
            }
        } else {
            // ─────────── 窄屏 / 1/3 压屏窗形态：方案 A 一级主目录（点入交由全站统一压屏窗栈弹出） ───────────
            val rootScroll = rememberScrollState()
            val accentBlue = if (spec.isLight) Color(0xFF2563EB) else Color(0xFF60A5FA)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rootScroll)
                    .padding(
                        start = 14.dp,
                        end = 14.dp,
                        top = 6.dp,
                        bottom = if (inOverlayDrawer) 28.dp else 118.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsCompactProfileCard(
                    session = session,
                    versionText = "v${ui.currentVersionName}",
                    hasUpdate = ui.availableUpdate != null,
                    selected = false,
                    showArrow = true,
                    onClick = {
                        if (session.isLoggedIn) {
                            onOpenNarrowModule(SettingsModule.ACCOUNT_VERSION)
                        } else {
                            onOpenLoginDialog()
                        }
                    },
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SettingsQuickTile(
                            icon = if (spec.isLight) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            iconTint = if (spec.isLight) Color(0xFFD97706) else CarColors.AccentSky,
                            label = "外观 · ${ui.appColorMode.shortLabel}",
                            highlighted = false,
                            accentColor = accentBlue,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val modes = AppColorMode.entries
                                val next = modes[(modes.indexOf(ui.appColorMode) + 1) % modes.size]
                                onSelectAppColorMode(next)
                            },
                        )
                        SettingsQuickTile(
                            icon = Icons.Rounded.HighQuality,
                            iconTint = CarColors.AccentGreen,
                            label = "音质 · $primaryQualityLabel",
                            highlighted = false,
                            accentColor = accentBlue,
                            modifier = Modifier.weight(1f),
                            onClick = { qualityDialogSlot = 0 },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SettingsQuickTile(
                            icon = Icons.Rounded.Dashboard,
                            iconTint = accentBlue,
                            label = "桌面 · $desktopSummary",
                            highlighted = false,
                            accentColor = accentBlue,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenNarrowModule(SettingsModule.LAUNCHER) },
                        )
                        SettingsQuickTile(
                            icon = Icons.Rounded.Speed,
                            iconTint = if (ui.showPerfOverlay) CarColors.AccentGreen else CarColors.TextSecondary,
                            label = if (ui.showPerfOverlay) "性能监控 · 已开" else "性能监控 · 关闭",
                            highlighted = false,
                            accentColor = accentBlue,
                            statusDotColor = if (ui.showPerfOverlay) CarColors.AccentGreen else null,
                            modifier = Modifier.weight(1f),
                            onClick = { onTogglePerfOverlay(!ui.showPerfOverlay) },
                        )
                    }
                }

                SettingsGroupSection(title = "音乐与播放") {
                    SettingsDirectoryRow(
                        icon = Icons.Rounded.HighQuality,
                        iconBg = Color(0xFF2563EB),
                        title = "播放与音质",
                        summary = "${primaryQualityLabel}优先",
                        onClick = { onOpenNarrowModule(SettingsModule.PLAYBACK) },
                    )
                    SettingsDirectoryDivider()
                    SettingsDirectoryRow(
                        icon = Icons.Rounded.Palette,
                        iconBg = Color(0xFFEC4899),
                        title = "外观与主题",
                        summary = "${ui.homeLayoutMode.title} · ${ui.nowPlayingTheme.title}",
                        onClick = { onOpenNarrowModule(SettingsModule.APPEARANCE) },
                    )
                }

                SettingsGroupSection(title = "车机与互联") {
                    SettingsDirectoryRow(
                        icon = Icons.Rounded.Dashboard,
                        iconBg = Color(0xFF0EA5E9),
                        title = "车机桌面",
                        summary = desktopSummary,
                        onClick = { onOpenNarrowModule(SettingsModule.LAUNCHER) },
                    )
                    SettingsDirectoryDivider()
                    SettingsDirectoryRow(
                        icon = Icons.Rounded.DirectionsCar,
                        iconBg = Color(0xFF16A34A),
                        title = "无线 CarPlay",
                        summary = carPlaySummary,
                        showBadgeDot = embeddedCarPlayState.isConfiguredReady,
                        onClick = { onOpenNarrowModule(SettingsModule.CARPLAY) },
                    )
                }

                SettingsGroupSection(title = "系统与高级") {
                    SettingsDirectoryRow(
                        icon = Icons.Rounded.Storage,
                        iconBg = Color(0xFF64748B),
                        title = "性能与存储",
                        summary = cacheTotalText,
                        onClick = { onOpenNarrowModule(SettingsModule.PERF_STORAGE) },
                    )
                    SettingsDirectoryDivider()
                    SettingsDirectoryRow(
                        icon = Icons.Rounded.Info,
                        iconBg = Color(0xFF0284C7),
                        title = "账号与版本",
                        summary = "v${ui.currentVersionName}",
                        showBadgeDot = ui.availableUpdate != null,
                        onClick = { onOpenNarrowModule(SettingsModule.ACCOUNT_VERSION) },
                    )
                    SettingsDirectoryDivider()
                    SettingsDirectoryRow(
                        icon = Icons.Rounded.VerifiedUser,
                        iconBg = Color(0xFF8B5CF6),
                        title = "实验室与诊断",
                        summary = "权限 · 自检",
                        onClick = { onOpenNarrowModule(SettingsModule.ADVANCED) },
                    )
                }
            }
        }
    }

    // 居中磨砂玻璃音质选择弹窗（供窄屏快捷音质磁贴使用）
    qualityDialogSlot?.let { initialSlot ->
        QualitySlotPickerDialog(
            initialSlot = initialSlot,
            session = session,
            onSelectSlotQuality = onSelectQualitySlot,
            onDismiss = { qualityDialogSlot = null },
        )
    }
}

/**
 * 设置子模块统一详情内容（供宽屏方案 B 右侧控制面板与窄屏全站统一 [CarStackedBottomSheetLayer] 二级压屏窗共用）。
 */
@Composable
internal fun SettingsModuleDetailContent(
    module: SettingsModule,
    compact: Boolean,
    ui: CarUiState,
    session: SessionState,
    perfFlow: StateFlow<AppPerfSnapshot>,
    audioEngineSummary: String,
    onOpenLoginDialog: () -> Unit,
    onTryRefresh: () -> Unit,
    onLogout: () -> Unit,
    onSelectQualitySlot: (Int, AudioQuality) -> Unit,
    onSelectAppVisualTheme: (AppVisualTheme) -> Unit,
    onSelectAppColorMode: (AppColorMode) -> Unit,
    onSelectHomeLayoutMode: (HomeLayoutMode) -> Unit,
    onSelectNowPlayingTheme: (NowPlayingTheme) -> Unit,
    onToggleAutoPlayOnLaunch: (Boolean) -> Unit,
    onToggleVerticalSwipeTrack: (Boolean) -> Unit,
    onToggleNowPlayingLyricBlur: (Boolean) -> Unit,
    onSetSheetDismissThresholdPct: (Int) -> Unit,
    onRunDiagnostics: () -> Unit,
    onCheckUpdate: () -> Unit,
    onTogglePerfOverlay: (Boolean) -> Unit,
    onSetPerfOverlayMini: (Boolean) -> Unit,
    onResetPerfOverlayPosition: () -> Unit,
    onResetPerfPeaks: () -> Unit,
    onRefreshCacheStats: () -> Unit,
    onSetAudioCacheLimitMb: (Int) -> Unit,
    onSetImageCacheLimitMb: (Int) -> Unit,
    onClearAudioCache: () -> Unit,
    onClearImageCache: () -> Unit,
    onClearUpdateCache: () -> Unit,
    onClearAllCaches: () -> Unit,
) {
    val spec = currentAppThemeSpec
    val inOverlayDrawer = LocalInOverlayDrawer.current
    var qualityDialogSlot by remember { mutableStateOf<Int?>(null) }
    val hPad = if (compact) 14.dp else 28.dp
    val scroll = rememberScrollState()
    LaunchedEffect(module) { scroll.scrollTo(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(
                start = hPad,
                end = hPad,
                top = if (compact) 10.dp else 14.dp,
                bottom = if (inOverlayDrawer || compact) 32.dp else 96.dp,
            ),
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 860.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 16.dp),
        ) {
            when (module) {
                SettingsModule.ACCOUNT_VERSION -> {
                    SettingsGroupSection(title = "账号与同步") {
                        SettingsAccountCardBody(
                            ui = ui,
                            session = session,
                            isCompact = compact,
                            onTryRefresh = onTryRefresh,
                            onOpenLoginDialog = onOpenLoginDialog,
                            onLogout = onLogout,
                        )
                    }
                    SettingsGroupSection(title = "版本与在线更新") {
                        SettingsVersionCardBody(
                            ui = ui,
                            session = session,
                            isCompact = compact,
                            onCheckUpdate = onCheckUpdate,
                        )
                    }
                }

                SettingsModule.PLAYBACK -> {
                    SettingsGroupSection(title = "默认播放音质与续播") {
                        SettingsPlaybackSectionBody(
                            ui = ui,
                            session = session,
                            isCompact = compact,
                            onOpenQualitySlot = { qualityDialogSlot = it },
                            onToggleAutoPlayOnLaunch = onToggleAutoPlayOnLaunch,
                        )
                    }
                }

                SettingsModule.APPEARANCE -> {
                    SettingsGroupSection(title = "亮暗外观") {
                        SettingsColorModeVisualRow(
                            currentMode = ui.appColorMode,
                            compact = compact,
                            onSelect = onSelectAppColorMode,
                        )
                    }
                    SettingsGroupSection(title = "界面材质风格") {
                        SettingsVisualThemeVisualRow(
                            currentTheme = ui.appVisualTheme,
                            isLight = spec.isLight,
                            compact = compact,
                            onSelect = onSelectAppVisualTheme,
                        )
                    }
                    SettingsGroupSection(title = "主页形态（点击即刻切换）") {
                        SettingsHomeLayoutModeVisualRow(
                            currentMode = ui.homeLayoutMode,
                            compact = compact,
                            onSelect = onSelectHomeLayoutMode,
                        )
                    }
                    SettingsGroupSection(title = "播放页皮肤（全部 8 套可视化直选）") {
                        SettingsNowPlayingThemeVisualGrid(
                            currentTheme = ui.nowPlayingTheme,
                            lyricBlurEnabled = ui.nowPlayingLyricBlur,
                            compact = compact,
                            onSelect = onSelectNowPlayingTheme,
                            onToggleLyricBlur = onToggleNowPlayingLyricBlur,
                        )
                    }
                    SettingsGroupSection(title = "交互手势与压屏窗防误触") {
                        SettingsSheetDismissThresholdBlock(
                            thresholdPct = ui.sheetDismissThresholdPct,
                            compact = compact,
                            onChangePct = onSetSheetDismissThresholdPct,
                        )
                        HorizontalDivider(
                            color = spec.dividerFaint,
                            thickness = 0.75.dp,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        SettingsSwitchRow(
                            icon = Icons.Rounded.SwapVert,
                            iconColor = CarColors.AccentGreen,
                            title = "播放器主页上下滑切歌",
                            subtitle = "仅独立常驻播放器主页生效，压屏窗自动禁用并改为下拉关闭",
                            checked = ui.verticalSwipeTrackEnabled,
                            compact = compact,
                            onCheckedChange = onToggleVerticalSwipeTrack,
                        )
                    }
                }

                SettingsModule.LAUNCHER -> {
                    LauncherExperimentalSettingsContent(compact = compact)
                }

                SettingsModule.CARPLAY -> {
                    SettingsGroupSection(title = "无线 CarPlay（内嵌 · 头枕导航 & 7.1.2）") {
                        EmbeddedCarPlaySettingsContent()
                    }
                }

                SettingsModule.PERF_STORAGE -> {
                    SettingsGroupSection(title = "性能监控与实时看板") {
                        SettingsPerfDashboardSection(
                            perfFlow = perfFlow,
                            overlayEnabled = ui.showPerfOverlay,
                            overlayMini = ui.perfOverlayMini,
                            audioEngineSummary = audioEngineSummary,
                            onToggleOverlay = onTogglePerfOverlay,
                            onSetMini = onSetPerfOverlayMini,
                            onResetPosition = onResetPerfOverlayPosition,
                            onResetPeaks = onResetPerfPeaks,
                        )
                    }
                    SettingsGroupSection(title = "存储与缓存管理") {
                        SettingsStorageCacheSection(
                            stats = ui.cacheStats,
                            audioLimitMb = session.audioCacheLimitMb,
                            imageLimitMb = session.imageCacheLimitMb,
                            isCompact = compact,
                            onRefresh = onRefreshCacheStats,
                            onSetAudioLimitMb = onSetAudioCacheLimitMb,
                            onSetImageLimitMb = onSetImageCacheLimitMb,
                            onClearAudio = onClearAudioCache,
                            onClearImage = onClearImageCache,
                            onClearUpdates = onClearUpdateCache,
                            onClearAll = onClearAllCaches,
                        )
                    }
                }

                SettingsModule.ADVANCED -> {
                    SettingsGroupSection(title = "应用权限管理（通知 / 蓝牙 / 麦克风 / 安装）") {
                        AppPermissionsSettingsCardBody(compact = compact)
                    }
                    SettingsGroupSection(title = "连接与协议链路自检") {
                        SettingsDiagnosticsCardBody(
                            ui = ui,
                            onRunDiagnostics = onRunDiagnostics,
                        )
                    }
                }
            }
        }
    }

    qualityDialogSlot?.let { initialSlot ->
        QualitySlotPickerDialog(
            initialSlot = initialSlot,
            session = session,
            onSelectSlotQuality = onSelectQualitySlot,
            onDismiss = { qualityDialogSlot = null },
        )
    }
}

// ───────────────────────────── 设置页模块化精致子组件（方案 A + B） ─────────────────────────────

@Composable
private fun SettingsCompactProfileCard(
    session: SessionState,
    versionText: String,
    hasUpdate: Boolean,
    selected: Boolean,
    showArrow: Boolean = false,
    onClick: () -> Unit,
) {
    val spec = currentAppThemeSpec
    val accentBlue = if (spec.isLight) Color(0xFF2563EB) else Color(0xFF60A5FA)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = spec.cardSolid,
        border = BorderStroke(
            width = if (selected) 1.2.dp else 0.75.dp,
            color = if (selected) accentBlue.copy(alpha = 0.65f) else spec.borderSubtle,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.985f, haptic = true, onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (session.isLoggedIn) CarColors.AccentGreenSoft else spec.glassFillStrong)
                    .border(0.8.dp, spec.borderSubtle, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (session.avatarUrl.isNotBlank()) {
                    CarCoverImage(
                        url = session.avatarUrl,
                        decodeSizeDp = 48.dp,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = if (session.isLoggedIn) CarColors.AccentGreen else CarColors.TextMuted,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (session.isLoggedIn) session.nickname.ifBlank { session.uin } else "点击登录 QQ 音乐",
                        color = CarColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (session.isLoggedIn && session.vipTier != AccountVipTier.UNKNOWN) {
                        val (tierBg, tierFg, tierText) = when (session.vipTier) {
                            AccountVipTier.SVIP -> Triple(
                                CarColors.VipGold.copy(alpha = 0.20f),
                                if (spec.isLight) Color(0xFF925E0A) else CarColors.VipGold,
                                if (session.vipLevel > 0) "SVIP Lv.${session.vipLevel}" else "SVIP",
                            )
                            AccountVipTier.VIP -> Triple(
                                CarColors.AccentGreen.copy(alpha = 0.18f),
                                CarColors.AccentGreen,
                                if (session.vipLevel > 0) "绿钻 Lv.${session.vipLevel}" else "绿钻",
                            )
                            else -> Triple(spec.glassFillStrong, CarColors.TextMuted, "普通账号")
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(tierBg)
                                .padding(horizontal = 6.dp, vertical = 1.5.dp),
                        ) {
                            Text(
                                text = tierText,
                                color = tierFg,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Text(
                    text = if (session.isLoggedIn) {
                        "已同步歌单与红心 · $versionText" + if (hasUpdate) " · 有新版本" else ""
                    } else {
                        "登录后同步每日30首与会员音质"
                    },
                    color = if (hasUpdate) CarColors.AccentGreen else CarColors.TextMuted,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showArrow) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = CarColors.TextMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun SettingsQuickTile(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    highlighted: Boolean,
    accentColor: Color,
    statusDotColor: Color? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val spec = currentAppThemeSpec
    val tileBg = if (highlighted) {
        accentColor.copy(alpha = if (spec.isLight) 0.09f else 0.18f)
    } else {
        spec.cardSolid
    }
    val tileBorder = if (highlighted) {
        BorderStroke(1.25.dp, accentColor.copy(alpha = 0.72f))
    } else {
        BorderStroke(0.75.dp, spec.borderSubtle)
    }
    Surface(
        shape = RoundedCornerShape(13.dp),
        color = tileBg,
        border = tileBorder,
        modifier = modifier
            .height(44.dp)
            .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(16.dp),
            )
            if (statusDotColor != null) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(statusDotColor),
                )
            }
            Text(
                text = label,
                color = if (highlighted) accentColor else CarColors.TextPrimary,
                fontSize = 12.5.sp,
                fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SettingsDirectoryRow(
    icon: ImageVector,
    iconBg: Color,
    title: String,
    summary: String,
    showBadgeDot: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.99f, haptic = true, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = title,
            color = CarColors.TextPrimary,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (showBadgeDot) {
                Box(
                    modifier = Modifier
                        .size(6.5.dp)
                        .clip(CircleShape)
                        .background(CarColors.AccentGreen),
                )
            }
            Text(
                text = summary,
                color = CarColors.TextMuted,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = CarColors.TextMuted.copy(alpha = 0.72f),
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

@Composable
private fun SettingsDirectoryDivider() {
    val spec = currentAppThemeSpec
    HorizontalDivider(
        color = spec.dividerFaint,
        thickness = 0.7.dp,
        modifier = Modifier.padding(start = 52.dp, end = 14.dp),
    )
}

@Composable
internal fun SettingsSwitchRow(
    icon: ImageVector,
    iconColor: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    compact: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    CarSwitchRow(
        title = title,
        subtitle = subtitle,
        checked = checked,
        onCheckedChange = onCheckedChange,
        icon = icon,
        iconColor = iconColor,
        horizontalPadding = if (compact) 14.dp else 16.dp,
        verticalPadding = 10.dp,
    )
}

/** 高辨识度紧凑亮暗三联缩略卡（宽屏为左缩略右文案横卡，窄屏为紧凑三列竖卡，绝不拉伸空框）。 */
@Composable
private fun SettingsColorModeVisualRow(
    currentMode: AppColorMode,
    compact: Boolean,
    onSelect: (AppColorMode) -> Unit,
) {
    val spec = currentAppThemeSpec
    val accentBlue = if (spec.isLight) Color(0xFF2563EB) else Color(0xFF60A5FA)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(if (compact) 12.dp else 13.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 9.dp else 10.dp),
    ) {
        AppColorMode.entries.forEach { mode ->
            val selected = currentMode == mode
            val (badgeIcon, subDesc) = when (mode) {
                AppColorMode.FOLLOW_SYSTEM -> Icons.Rounded.BrightnessAuto to "自动昼夜"
                AppColorMode.LIGHT -> Icons.Rounded.LightMode to "白天高透"
                AppColorMode.DARK -> Icons.Rounded.DarkMode to "夜间低眩"
            }

            val previewThumb: @Composable (Modifier) -> Unit = { mod ->
                Box(
                    modifier = mod
                        .clip(RoundedCornerShape(10.dp))
                        .border(
                            width = if (selected && compact) 1.8.dp else 0.9.dp,
                            color = if (selected && compact) accentBlue else spec.borderSubtle,
                            shape = RoundedCornerShape(10.dp),
                        ),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        fun drawMiniScene(left: Float, sceneW: Float, dark: Boolean) {
                            val bg = if (dark) Color(0xFF0B101B) else Color(0xFFEAF0F8)
                            val card = if (dark) Color(0xFF1D283D) else Color.White
                            val bar = if (dark) Color(0xFF33435E) else Color(0xFFB8C7DC)
                            val cover = if (dark) Color(0xFF38BDF8) else Color(0xFF2563EB)
                            drawRect(bg, Offset(left, 0f), Size(sceneW, h))
                            val padX = w * 0.08f
                            val padY = h * 0.14f
                            val cw = (sceneW - padX * 1.4f).coerceAtLeast(4f)
                            drawRoundRect(card, Offset(left + padX * 0.7f, padY), Size(cw, h * 0.48f), CornerRadius(5f, 5f))
                            // 小封面色块与标题条
                            val artS = (h * 0.28f).coerceAtMost(cw * 0.36f)
                            if (artS > 4f) {
                                drawRoundRect(cover, Offset(left + padX * 1.1f, padY + h * 0.10f), Size(artS, artS), CornerRadius(3f, 3f))
                            }
                            drawRoundRect(bar, Offset(left + padX * 0.7f, h * 0.70f), Size(cw * 0.76f, h * 0.14f), CornerRadius(4f, 4f))
                        }
                        when (mode) {
                            AppColorMode.FOLLOW_SYSTEM -> {
                                drawMiniScene(0f, w * 0.5f, dark = false)
                                drawMiniScene(w * 0.5f, w * 0.5f, dark = true)
                                drawLine(Color(0x5594A3B8), Offset(w * 0.5f, 0f), Offset(w * 0.5f, h), strokeWidth = 1.4f)
                            }
                            AppColorMode.LIGHT -> drawMiniScene(0f, w, dark = false)
                            AppColorMode.DARK -> drawMiniScene(0f, w, dark = true)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(4.dp)
                            .size(17.dp)
                            .clip(CircleShape)
                            .background(if (mode == AppColorMode.LIGHT) Color(0xEEFFFFFF) else Color(0xC80B111E)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = badgeIcon,
                            contentDescription = null,
                            tint = when (mode) {
                                AppColorMode.LIGHT -> Color(0xFFD97706)
                                AppColorMode.DARK -> Color(0xFF93C5FD)
                                AppColorMode.FOLLOW_SYSTEM -> Color(0xFF38BDF8)
                            },
                            modifier = Modifier.size(11.dp),
                        )
                    }
                    if (selected && compact) {
                        SettingsVisualCheckBadge(
                            tint = accentBlue,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp),
                        )
                    }
                }
            }

            if (compact) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .tactileClickable(pressedScale = 0.96f, haptic = true) { onSelect(mode) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    previewThumb(Modifier.fillMaxWidth().height(54.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = mode.shortLabel,
                            color = if (selected) accentBlue else CarColors.TextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        Text(
                            text = subDesc,
                            color = CarColors.TextMuted,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                        )
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(13.dp),
                    color = if (selected) accentBlue.copy(alpha = if (spec.isLight) 0.08f else 0.16f) else spec.glassFill,
                    border = BorderStroke(
                        width = if (selected) 1.7.dp else 0.85.dp,
                        color = if (selected) accentBlue else spec.borderSubtle,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .tactileClickable(pressedScale = 0.97f, haptic = true) { onSelect(mode) },
                ) {
                    Row(
                        modifier = Modifier.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        previewThumb(Modifier.width(74.dp).height(46.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = mode.shortLabel,
                                color = if (selected) accentBlue else CarColors.TextPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            Text(
                                text = subDesc,
                                color = CarColors.TextMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                            )
                        }
                        if (selected) {
                            SettingsVisualCheckBadge(tint = accentBlue)
                        }
                    }
                }
            }
        }
    }
}

/** 紧凑高辨识材质对比卡：宽屏左微缩右差异说明（132×80dp 精巧尺度），一眼看穿「贴边实底」vs「光晕悬浮磨砂」。 */
@Composable
private fun SettingsVisualThemeVisualRow(
    currentTheme: AppVisualTheme,
    isLight: Boolean,
    compact: Boolean,
    onSelect: (AppVisualTheme) -> Unit,
) {
    val spec = currentAppThemeSpec
    val accentBlue = if (spec.isLight) Color(0xFF2563EB) else Color(0xFF60A5FA)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(if (compact) 12.dp else 13.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp),
    ) {
        AppVisualTheme.entries.forEach { theme ->
            val selected = currentTheme == theme
            val isFrosted = theme == AppVisualTheme.SILKY_FROSTED_DARK
            val tags = if (isFrosted) listOf("悬浮圆角侧栏", "光晕磨砂浮卡") else listOf("贴边直角侧栏", "纯色实底卡片")
            val desc = if (isFrosted) "背景带柔和光晕，侧栏与卡片呈悬浮半透磨砂层次" else "纯净单色实底与贴边侧栏，高对比极简耐看"

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (selected) accentBlue.copy(alpha = if (spec.isLight) 0.08f else 0.16f) else spec.glassFill,
                border = BorderStroke(
                    width = if (selected) 1.8.dp else 0.85.dp,
                    color = if (selected) accentBlue else spec.borderSubtle,
                ),
                modifier = Modifier
                    .weight(1f)
                    .tactileClickable(pressedScale = 0.97f, haptic = true) { onSelect(theme) },
            ) {
                if (compact) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            AppVisualThemeSkeletonPreview(
                                theme = theme,
                                isLight = isLight,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9.8f),
                            )
                            if (selected) {
                                SettingsVisualCheckBadge(
                                    tint = accentBlue,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(5.dp),
                                )
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = theme.displayTitle(isLight),
                                color = if (selected) accentBlue else CarColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            Text(
                                text = tags.joinToString(" · "),
                                color = CarColors.TextMuted,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AppVisualThemeSkeletonPreview(
                            theme = theme,
                            isLight = isLight,
                            modifier = Modifier
                                .width(136.dp)
                                .height(84.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = theme.displayTitle(isLight),
                                    color = if (selected) accentBlue else CarColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                                if (selected) {
                                    SettingsVisualCheckBadge(tint = accentBlue)
                                }
                            }
                            Text(
                                text = desc,
                                color = CarColors.TextSecondary,
                                fontSize = 11.5.sp,
                                lineHeight = 15.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                tags.forEach { tag ->
                                    Text(
                                        text = tag,
                                        color = if (selected) accentBlue else CarColors.TextMuted,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(
                                                if (selected) accentBlue.copy(alpha = 0.13f) else spec.cardSolid,
                                            )
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 紧凑高辨识主页形态对比卡：宽屏左微缩右说明（136×84dp 精巧尺度），一眼看穿「选歌广场」vs「直入满屏播放器」。 */
@Composable
private fun SettingsHomeLayoutModeVisualRow(
    currentMode: HomeLayoutMode,
    compact: Boolean,
    onSelect: (HomeLayoutMode) -> Unit,
) {
    val spec = currentAppThemeSpec
    val accentBlue = if (spec.isLight) Color(0xFF2563EB) else Color(0xFF60A5FA)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(if (compact) 12.dp else 13.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp),
    ) {
        HomeLayoutMode.entries.forEach { mode ->
            val selected = currentMode == mode
            val isClassic = mode == HomeLayoutMode.CLASSIC_HOME
            val tags = if (isClassic) listOf("左侧导航", "歌单广场 + 底栏") else listOf("满屏封面歌词", "点左上探索")
            val desc = if (isClassic) "打开进入发现推荐与歌单广场，底部常驻迷你播控条" else "打开直入全屏沉浸听歌舞台，点顶部胶囊弹探索页"

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (selected) accentBlue.copy(alpha = if (spec.isLight) 0.08f else 0.16f) else spec.glassFill,
                border = BorderStroke(
                    width = if (selected) 1.8.dp else 0.85.dp,
                    color = if (selected) accentBlue else spec.borderSubtle,
                ),
                modifier = Modifier
                    .weight(1f)
                    .tactileClickable(pressedScale = 0.97f, haptic = true) { onSelect(mode) },
            ) {
                if (compact) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            HomeLayoutModeSkeletonPreview(
                                mode = mode,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9.8f),
                            )
                            if (selected) {
                                SettingsVisualCheckBadge(
                                    tint = accentBlue,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(5.dp),
                                )
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = mode.title,
                                color = if (selected) accentBlue else CarColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            Text(
                                text = tags.joinToString(" · "),
                                color = CarColors.TextMuted,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        HomeLayoutModeSkeletonPreview(
                            mode = mode,
                            modifier = Modifier
                                .width(136.dp)
                                .height(84.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = mode.title,
                                    color = if (selected) accentBlue else CarColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                                if (selected) {
                                    SettingsVisualCheckBadge(tint = accentBlue)
                                }
                            }
                            Text(
                                text = desc,
                                color = CarColors.TextSecondary,
                                fontSize = 11.5.sp,
                                lineHeight = 15.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                tags.forEach { tag ->
                                    Text(
                                        text = tag,
                                        color = if (selected) accentBlue else CarColors.TextMuted,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(
                                                if (selected) accentBlue.copy(alpha = 0.13f) else spec.cardSolid,
                                            )
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 直接外露的 8 套全屏播放页皮肤可视化网格（沉浸歌词 4 套 + 无歌词纯享 4 套），免弹窗一触即切。 */
@Composable
private fun SettingsNowPlayingThemeVisualGrid(
    currentTheme: NowPlayingTheme,
    lyricBlurEnabled: Boolean,
    compact: Boolean,
    onSelect: (NowPlayingTheme) -> Unit,
    onToggleLyricBlur: (Boolean) -> Unit,
) {
    val spec = currentAppThemeSpec
    val accentBlue = if (spec.isLight) Color(0xFF2563EB) else Color(0xFF60A5FA)
    val groups = remember {
        listOf(
            Triple("沉浸歌词皮肤（4 套）", "大字实时滚动歌词 · 经典主页与播放器主页通用", NowPlayingTheme.lyricThemes),
            Triple("无歌词纯享皮肤（4 套）", "无实时歌词重绘，大幅降低长途听歌 CPU 占用", NowPlayingTheme.pureNoLyricThemes),
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(if (compact) 12.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        groups.forEachIndexed { groupIdx, (groupTitle, groupSub, themes) ->
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.5.dp)) {
                        Text(
                            text = groupTitle,
                            color = CarColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = groupSub,
                            color = CarColors.TextMuted,
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (groupIdx == 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(spec.glassFill)
                                .border(0.75.dp, spec.borderSubtle, RoundedCornerShape(10.dp))
                                .tactileClickable(pressedScale = 0.96f, haptic = true) {
                                    onToggleLyricBlur(!lyricBlurEnabled)
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = if (lyricBlurEnabled) accentBlue else CarColors.TextMuted,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = if (lyricBlurEnabled) "歌词模糊 · 开" else "歌词模糊 · 关",
                                color = if (lyricBlurEnabled) accentBlue else CarColors.TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                val cols = if (compact) 2 else 4
                val rows = remember(themes, cols) { themes.chunked(cols) }
                Column(verticalArrangement = Arrangement.spacedBy(if (compact) 9.dp else 10.dp)) {
                    rows.forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(if (compact) 9.dp else 10.dp),
                        ) {
                            rowItems.forEach { theme ->
                                val selected = theme == currentTheme
                                Surface(
                                    shape = RoundedCornerShape(13.dp),
                                    color = if (selected) accentBlue.copy(alpha = if (spec.isLight) 0.08f else 0.16f) else spec.glassFill,
                                    border = BorderStroke(
                                        width = if (selected) 1.8.dp else 0.85.dp,
                                        color = if (selected) accentBlue else spec.borderSubtle,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .tactileClickable(pressedScale = 0.96f, haptic = true) { onSelect(theme) },
                                ) {
                                    Column(
                                        modifier = Modifier.padding(if (compact) 7.dp else 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Box(modifier = Modifier.fillMaxWidth()) {
                                            NowPlayingThemeSkeletonPreview(
                                                theme = theme,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(16f / 10f),
                                            )
                                            if (selected) {
                                                SettingsVisualCheckBadge(
                                                    tint = accentBlue,
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(4.dp),
                                                )
                                            }
                                        }
                                        Column(verticalArrangement = Arrangement.spacedBy(1.5.dp)) {
                                            Text(
                                                text = theme.title,
                                                color = if (selected) accentBlue else CarColors.TextPrimary,
                                                fontSize = if (compact) 12.5.sp else 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = theme.subtitle,
                                                color = CarColors.TextMuted,
                                                fontSize = 10.5.sp,
                                                lineHeight = 14.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                            repeat(cols - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            if (groupIdx == 0) {
                HorizontalDivider(color = spec.dividerFaint, thickness = 0.75.dp)
            }
        }
    }
}

/** 压屏窗下拉关闭灵敏度配置（使用全景声同款 CarPropertySlider，解决轻滑误关痛点）。 */
@Composable
private fun SettingsSheetDismissThresholdBlock(
    thresholdPct: Int,
    compact: Boolean,
    onChangePct: (Int) -> Unit,
) {
    val spec = currentAppThemeSpec
    val accentBlue = if (spec.isLight) Color(0xFF2563EB) else Color(0xFF60A5FA)
    val levelLabel = SheetPullDismissConfig.levelLabel(thresholdPct)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (compact) 14.dp else 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.SwipeDown,
                contentDescription = null,
                tint = accentBlue,
                modifier = Modifier.size(19.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "压屏窗下拉关闭距离",
                    color = CarColors.TextPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "需向下拉动超过窗高的 $thresholdPct% 才触发关闭（$levelLabel），数值越大越不易误触",
                    color = CarColors.TextMuted,
                    fontSize = 11.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        CarPropertySlider(
            label = "关闭距离",
            valueText = "$thresholdPct%",
            value = thresholdPct.toFloat(),
            range = SheetPullDismissConfig.MIN_PCT.toFloat()..SheetPullDismissConfig.MAX_PCT.toFloat(),
            defaultValue = SheetPullDismissConfig.DEFAULT_PCT.toFloat(),
            step = SheetPullDismissConfig.STEP_PCT.toFloat(),
            dotStep = SheetPullDismissConfig.STEP_PCT.toFloat(),
            badgeText = if (compact) null else levelLabel,
            accent = accentBlue,
            height = 44.dp,
            resetLabel = "默认",
            onChange = { v ->
                val snapped = ((v / SheetPullDismissConfig.STEP_PCT).roundToInt() * SheetPullDismissConfig.STEP_PCT)
                onChangePct(SheetPullDismissConfig.clampPct(snapped))
            },
            onReset = { onChangePct(SheetPullDismissConfig.DEFAULT_PCT) },
        )
    }
}

@Composable
internal fun SettingsVisualCheckBadge(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(18.dp)
            .clip(CircleShape)
            .background(tint),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Check,
            contentDescription = "已选",
            tint = Color.White,
            modifier = Modifier.size(12.dp),
        )
    }
}

@Composable
private fun SettingsAccountCardBody(
    ui: CarUiState,
    session: SessionState,
    isCompact: Boolean,
    onTryRefresh: () -> Unit,
    onOpenLoginDialog: () -> Unit,
    onLogout: () -> Unit,
) {
    val spec = currentAppThemeSpec
    val accountInfoRow: @Composable (Modifier) -> Unit = { infoMod ->
        Row(
            modifier = infoMod,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(if (isCompact) 46.dp else 52.dp)
                    .clip(CircleShape)
                    .background(if (session.isLoggedIn) CarColors.AccentGreenSoft else CarColors.GlassFillStrong)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (session.avatarUrl.isNotBlank()) {
                    CarCoverImage(
                        url = session.avatarUrl,
                        decodeSizeDp = 52.dp,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = if (session.isLoggedIn) CarColors.AccentGreen else CarColors.TextMuted,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Text(
                        text = if (session.isLoggedIn) session.nickname.ifBlank { session.uin } else "未登录 QQ 音乐账号",
                        color = CarColors.TextPrimary,
                        fontSize = if (isCompact) 15.5.sp else 16.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (session.isLoggedIn && session.vipTier != AccountVipTier.UNKNOWN) {
                        val (tierBg, tierFg, tierText) = when (session.vipTier) {
                            AccountVipTier.SVIP -> Triple(
                                CarColors.VipGold.copy(alpha = 0.18f),
                                if (spec.isLight) Color(0xFF925E0A) else CarColors.VipGold,
                                if (session.vipLevel > 0) "SVIP Lv.${session.vipLevel}" else "SVIP",
                            )
                            AccountVipTier.VIP -> Triple(
                                CarColors.AccentGreen.copy(alpha = 0.18f),
                                CarColors.AccentGreen,
                                if (session.vipLevel > 0) "绿钻 Lv.${session.vipLevel}" else "绿钻 VIP",
                            )
                            else -> Triple(spec.glassFillStrong, CarColors.TextMuted, "普通账号")
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(tierBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(tierText, color = tierFg, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
                Text(
                    text = if (session.isLoggedIn) {
                        val qualityScope = if (session.canUseSvipQuality) "高阶音质已解锁" else "常规音质可用"
                        "已同步红心与歌单 · $qualityScope · 来源 ${session.loginSource}"
                    } else {
                        "登录后同步每日 30 首、个人歌单与会员音质"
                    },
                    color = CarColors.TextMuted,
                    fontSize = 11.5.sp,
                    maxLines = if (isCompact) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (ui.refreshFeedback.isNotBlank()) {
                    Text(ui.refreshFeedback, color = CarColors.AccentGreen, fontSize = 12.sp)
                }
            }
        }
    }

    val accountActions: @Composable (Boolean) -> Unit = { fillWidth ->
        if (session.isLoggedIn) {
            Row(
                modifier = if (fillWidth) Modifier.fillMaxWidth() else Modifier,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = spec.glassFill,
                    border = BorderStroke(0.85.dp, spec.borderSubtle),
                    modifier = (if (fillWidth) Modifier.weight(1f) else Modifier)
                        .height(36.dp)
                        .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onTryRefresh),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 13.dp), contentAlignment = Alignment.Center) {
                        Text("续期", color = CarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = spec.glassFill,
                    border = BorderStroke(0.85.dp, spec.borderSubtle),
                    modifier = (if (fillWidth) Modifier.weight(1f) else Modifier)
                        .height(36.dp)
                        .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onOpenLoginDialog),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 13.dp), contentAlignment = Alignment.Center) {
                        Text("切换", color = CarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = CarColors.StatusFail.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, CarColors.StatusFail.copy(alpha = 0.35f)),
                    modifier = (if (fillWidth) Modifier.weight(1f) else Modifier)
                        .height(36.dp)
                        .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onLogout),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 13.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "退出",
                            color = if (spec.isLight) Color(0xFFDC2626) else Color(0xFFFCA5A5),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        } else {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = CarColors.AccentGreen,
                modifier = (if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                    .height(40.dp)
                    .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onOpenLoginDialog),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                ) {
                    Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = Color(0xFF042211), modifier = Modifier.size(18.dp))
                    Text("登录 QQ 音乐", color = Color(0xFF042211), fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (isCompact) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            accountInfoRow(Modifier.fillMaxWidth())
            accountActions(true)
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            accountInfoRow(Modifier.weight(1f))
            accountActions(false)
        }
    }
}

@Composable
private fun SettingsVersionCardBody(
    ui: CarUiState,
    session: SessionState,
    isCompact: Boolean,
    onCheckUpdate: () -> Unit,
) {
    val spec = currentAppThemeSpec
    val hasNew = ui.availableUpdate != null
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(if (isCompact) 14.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.Info, contentDescription = null, tint = CarColors.AccentSky, modifier = Modifier.size(19.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("七天", color = CarColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "v${ui.currentVersionName}",
                        style = CarType.TabularSmall.copy(color = CarColors.AccentGreen, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                    )
                }
                Text(
                    "Media3 + Xiph libvorbis 12ch + 开源 SAF NDK · 设备 ID ${session.guid}",
                    color = CarColors.TextMuted,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = RoundedCornerShape(11.dp),
                color = if (hasNew) CarColors.AccentGreen else spec.glassFill,
                border = if (hasNew) null else BorderStroke(0.85.dp, spec.borderSubtle),
                modifier = Modifier
                    .height(36.dp)
                    .tactileClickable(enabled = !ui.isCheckingUpdate, pressedScale = 0.95f, haptic = true, onClick = onCheckUpdate),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    when {
                        ui.isCheckingUpdate -> {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = CarColors.AccentGreen)
                            Text("检查中…", color = CarColors.TextSecondary, fontSize = 12.5.sp)
                        }
                        hasNew -> {
                            Icon(Icons.Rounded.Download, contentDescription = null, tint = Color(0xFF042211), modifier = Modifier.size(16.dp))
                            Text(
                                "更新至 v${ui.availableUpdate?.versionName?.removePrefix("v").orEmpty()}",
                                color = Color(0xFF042211),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        else -> {
                            Text("检查更新", color = CarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        if (ui.updateFeedback.isNotBlank()) {
            Text(
                text = ui.updateFeedback,
                color = if (hasNew) CarColors.AccentGreen else CarColors.TextMuted,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun SettingsPlaybackSectionBody(
    ui: CarUiState,
    session: SessionState,
    isCompact: Boolean,
    onOpenQualitySlot: (Int) -> Unit,
    onToggleAutoPlayOnLaunch: (Boolean) -> Unit,
) {
    val spec = currentAppThemeSpec
    val hasDolbyCodec by produceState(initialValue = false) {
        value = withContext(Dispatchers.Default) { QqMusicRepository.deviceSupportsDolbyEac3() }
    }
    val priorityChain = session.qualityPriorityChain
    val fullFallback = remember(priorityChain, hasDolbyCodec) {
        AudioQuality.buildFallbackChain(priorityChain, includeDolby = hasDolbyCodec)
    }
    val customDistinctCount = remember(priorityChain, hasDolbyCodec) {
        priorityChain.filter { it != AudioQuality.DOLBY || hasDolbyCodec }.distinct().size
    }
    val autoDescTail = remember(fullFallback, customDistinctCount) {
        if (customDistinctCount < fullFallback.size) fullFallback.drop(customDistinctCount) else emptyList()
    }
    val slotLabels = remember { listOf("首选", "次选", "第三顺位") }
    val slotBadges = remember { listOf("①", "②", "③") }

    Column(
        modifier = Modifier.padding(if (isCompact) 14.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.HighQuality, contentDescription = null, tint = CarColors.AccentGreen, modifier = Modifier.size(19.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("默认播放音质", color = CarColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (session.canUseSvipQuality) {
                        "点击任意顺位修改；三档未命中时按音质等级自动向下回落"
                    } else if (!session.isLoggedIn) {
                        "未登录账号，仅显示常规 3 档音质；登录超级会员后自动解锁全部 9 档"
                    } else {
                        "当前为${session.effectiveVipTier.badgeLabel}，仅显示可用 3 档音质（已自动隐藏 SVIP 专属档位）"
                    },
                    color = CarColors.TextMuted,
                    fontSize = 12.sp,
                )
            }
        }

        if (isCompact) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                priorityChain.forEachIndexed { idx, q ->
                    val dolbyMissing = q == AudioQuality.DOLBY && !hasDolbyCodec
                    val slotAccent = if (q.isSvip) CarColors.VipGold else CarColors.AccentGreen
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = spec.glassFill,
                        border = BorderStroke(0.85.dp, if (idx == 0) slotAccent.copy(alpha = 0.48f) else spec.borderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .tactileClickable(pressedScale = 0.98f, haptic = true) { onOpenQualitySlot(idx) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "${slotBadges[idx]} ${slotLabels[idx]}",
                                color = if (idx == 0) slotAccent else CarColors.TextMuted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.width(68.dp),
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(q.label, color = CarColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(qualityTechSpec(q), color = CarColors.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (dolbyMissing) {
                                Text("无硬解", color = CarColors.StatusWarn, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                            }
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = CarColors.TextMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                priorityChain.forEachIndexed { idx, q ->
                    val dolbyMissing = q == AudioQuality.DOLBY && !hasDolbyCodec
                    val slotAccent = if (q.isSvip) CarColors.VipGold else CarColors.AccentGreen
                    Surface(
                        shape = RoundedCornerShape(13.dp),
                        color = spec.glassFill,
                        border = BorderStroke(0.85.dp, if (idx == 0) slotAccent.copy(alpha = 0.48f) else spec.borderSubtle),
                        modifier = Modifier
                            .weight(1f)
                            .tactileClickable(pressedScale = 0.97f, haptic = true) { onOpenQualitySlot(idx) },
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${slotBadges[idx]} ${slotLabels[idx]}",
                                    color = if (idx == 0) slotAccent else CarColors.TextMuted,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (dolbyMissing) {
                                        Text("无硬解", color = CarColors.StatusWarn, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                                    }
                                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = CarColors.TextMuted, modifier = Modifier.size(15.dp))
                                }
                            }
                            Text(q.label, color = CarColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(qualityTechSpec(q), color = CarColors.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (idx < 2) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = CarColors.TextMuted.copy(alpha = 0.55f), modifier = Modifier.size(15.dp))
                    }
                }
            }
        }

        val tailText = if (autoDescTail.isNotEmpty()) autoDescTail.joinToString(" › ") { it.shortLabel } else "已达最低兜底档位"
        Text(
            text = "未命中时按等级向下回落：$tailText",
            color = CarColors.TextMuted,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }

    HorizontalDivider(color = spec.dividerFaint, thickness = 0.75.dp, modifier = Modifier.padding(horizontal = 16.dp))

    SettingsSwitchRow(
        icon = Icons.Rounded.PlayCircleOutline,
        iconColor = CarColors.AccentGreen,
        title = "启动时自动播放音乐",
        subtitle = "打开后自动续播上次断点，首次使用自动起播推荐曲目",
        checked = ui.autoPlayOnLaunch,
        compact = isCompact,
        onCheckedChange = onToggleAutoPlayOnLaunch,
    )
}

@Composable
private fun SettingsDiagnosticsCardBody(
    ui: CarUiState,
    onRunDiagnostics: () -> Unit,
) {
    val spec = currentAppThemeSpec
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = CarColors.TextSecondary, modifier = Modifier.size(19.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("协议与音源链路自检", color = CarColors.TextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                Text("实测搜索、榜单、歌词、SVIP 明文音质取票、本机解码器与歌单同步", color = CarColors.TextMuted, fontSize = 12.sp)
            }
            Surface(
                shape = RoundedCornerShape(11.dp),
                color = spec.glassFill,
                border = BorderStroke(0.85.dp, spec.borderSubtle),
                modifier = Modifier
                    .height(36.dp)
                    .tactileClickable(enabled = !ui.isRunningDiagnostics, pressedScale = 0.95f, haptic = true, onClick = onRunDiagnostics),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (ui.isRunningDiagnostics) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = CarColors.AccentGreen)
                        Text("检测中…", color = CarColors.TextSecondary, fontSize = 12.5.sp)
                    } else {
                        Text("开始自检", color = CarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        if (ui.diagnostics.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ui.diagnostics.forEach { item ->
                    SettingsDiagnosticRow(item)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsStorageCacheSection(
    stats: StorageCacheStats,
    audioLimitMb: Int,
    imageLimitMb: Int,
    isCompact: Boolean,
    onRefresh: () -> Unit,
    onSetAudioLimitMb: (Int) -> Unit,
    onSetImageLimitMb: (Int) -> Unit,
    onClearAudio: () -> Unit,
    onClearImage: () -> Unit,
    onClearUpdates: () -> Unit,
    onClearAll: () -> Unit,
) {
    val totalDisk = stats.totalDiskBytes
    val totalLimit = (stats.audioLimitBytes + stats.imageLimitBytes).coerceAtLeast(1L)
    val updateAndOther = stats.updateBytes + stats.otherCacheBytes
    val busy = stats.isClearing || stats.isScanning

    fun formatBytes(bytes: Long): String = when {
        bytes <= 0L -> "0 B"
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
        else -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    }

    fun formatLimitChip(mb: Int): String =
        if (mb >= 1024 && mb % 1024 == 0) "${mb / 1024} GB" else "$mb MB"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(if (isCompact) 14.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 顶部总览：实时总占用 + 刷新 + 一键清空
        val summaryInfo: @Composable (Modifier) -> Unit = { infoMod ->
            Row(
                modifier = infoMod,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Storage,
                    contentDescription = null,
                    tint = CarColors.AccentSky,
                    modifier = Modifier.size(19.dp),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "磁盘缓存占用",
                            color = CarColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (stats.isScanning && totalDisk == 0L) "统计中…" else formatBytes(totalDisk),
                            style = CarType.TabularSmall.copy(
                                color = CarColors.AccentSky,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                    }
                    Text(
                        text = "采用 LRU 空间上限保护（超出自动淘汰最久未用），清理不影响账号、收藏与声学设置",
                        color = CarColors.TextMuted,
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        val summaryActions: @Composable (Boolean) -> Unit = { fillWidth ->
            Row(
                modifier = if (fillWidth) Modifier.fillMaxWidth() else Modifier,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val btnSpec = currentAppThemeSpec
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = btnSpec.glassFill,
                    border = BorderStroke(0.85.dp, btnSpec.borderSubtle),
                    modifier = Modifier
                        .size(36.dp)
                        .tactileClickable(enabled = !busy, pressedScale = 0.92f, haptic = true, onClick = onRefresh),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (stats.isScanning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = CarColors.AccentSky,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "刷新缓存统计",
                                tint = CarColors.TextSecondary,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = if (totalDisk > 0L) CarColors.StatusFail.copy(alpha = 0.14f) else CarColors.GlassFill,
                    border = BorderStroke(
                        1.dp,
                        if (totalDisk > 0L) CarColors.StatusFail.copy(alpha = 0.34f) else CarColors.BorderSubtle,
                    ),
                    modifier = (if (fillWidth) Modifier.weight(1f) else Modifier)
                        .height(36.dp)
                        .tactileClickable(enabled = !busy, pressedScale = 0.95f, haptic = true, onClick = onClearAll),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                    ) {
                        if (stats.isClearing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(13.dp),
                                strokeWidth = 2.dp,
                                color = Color(0xFFFCA5A5),
                            )
                            Text("清理中…", color = CarColors.TextSecondary, fontSize = 12.5.sp)
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = if (totalDisk > 0L) Color(0xFFFCA5A5) else CarColors.TextMuted,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "一键清空缓存",
                                color = if (totalDisk > 0L) Color(0xFFFCA5A5) else CarColors.TextSecondary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }

        if (isCompact) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                summaryInfo(Modifier.fillMaxWidth())
                summaryActions(true)
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                summaryInfo(Modifier.weight(1f))
                summaryActions(false)
            }
        }

        // 三色分段占比条（相对总配置上限直观显示空间占用水位）
        val denom = maxOf(totalLimit, totalDisk).coerceAtLeast(1L).toFloat()
        val audioFrac = (stats.audioBytes / denom).coerceIn(0f, 1f)
        val imageFrac = (stats.imageDiskBytes / denom).coerceIn(0f, 1f - audioFrac)
        val updateFrac = (updateAndOther / denom).coerceIn(0f, 1f - audioFrac - imageFrac)
        val freeFrac = (1f - audioFrac - imageFrac - updateFrac).coerceAtLeast(0f)

        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.07f)),
            ) {
                if (audioFrac > 0.002f) {
                    Box(modifier = Modifier.weight(audioFrac).fillMaxSize().background(CarColors.AccentGreen))
                }
                if (imageFrac > 0.002f) {
                    Box(modifier = Modifier.weight(imageFrac).fillMaxSize().background(CarColors.AccentSky))
                }
                if (updateFrac > 0.002f) {
                    Box(modifier = Modifier.weight(updateFrac).fillMaxSize().background(CarColors.VipGold))
                }
                if (freeFrac > 0.002f) {
                    Box(modifier = Modifier.weight(freeFrac).fillMaxSize())
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CacheLegendDot(color = CarColors.AccentGreen, label = "音频 ${formatBytes(stats.audioBytes)}")
                CacheLegendDot(color = CarColors.AccentSky, label = "封面 ${formatBytes(stats.imageDiskBytes)}")
                CacheLegendDot(color = CarColors.VipGold, label = "安装包/临时 ${formatBytes(updateAndOther)}")
                Text(
                    text = "总上限 ${formatLimitChip(audioLimitMb + imageLimitMb)}",
                    style = CarType.TabularSmall.copy(color = CarColors.TextMuted, fontSize = 11.sp),
                )
            }
        }

        HorizontalDivider(color = CarColors.DividerFaint, thickness = 0.75.dp)

        // 分项 1：音频流缓存（含 5 档运行时动态 LRU 上限切换）
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CacheCategoryActionRow(
                title = "音频流缓存",
                usageText = "${formatBytes(stats.audioBytes)} / 上限 ${formatLimitChip(audioLimitMb)}",
                desc = "供当前曲目回播与下一首热预载共享，超出上限按最久未播自动淘汰（调低上限立即释放）",
                accentColor = CarColors.AccentGreen,
                canClear = stats.audioBytes > 0L && !busy,
                onClear = onClearAudio,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                QqSessionStore.AUDIO_CACHE_LIMIT_PRESETS_MB.forEach { preset ->
                    val selected = audioLimitMb == preset
                    CacheLimitPresetChip(
                        label = formatLimitChip(preset),
                        selected = selected,
                        accent = CarColors.AccentGreen,
                        onClick = { onSetAudioLimitMb(preset) },
                    )
                }
            }
        }

        HorizontalDivider(color = CarColors.DividerFaint, thickness = 0.75.dp)

        // 分项 2：封面与图片缓存（磁盘 LRU + 内存 GPU 纹理）
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CacheCategoryActionRow(
                title = "封面与图片缓存",
                usageText = "磁盘 ${formatBytes(stats.imageDiskBytes)} / 上限 ${formatLimitChip(imageLimitMb)} · 内存 ${formatBytes(stats.imageMemBytes)}",
                desc = "专辑封面与歌手图磁盘 LRU 缓存及 GPU 纹理内存，清理后重新浏览会自动拉取",
                accentColor = CarColors.AccentSky,
                canClear = (stats.imageDiskBytes > 0L || stats.imageMemBytes > 0L) && !busy,
                onClear = onClearImage,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                QqSessionStore.IMAGE_CACHE_LIMIT_PRESETS_MB.forEach { preset ->
                    val selected = imageLimitMb == preset
                    CacheLimitPresetChip(
                        label = formatLimitChip(preset),
                        selected = selected,
                        accent = CarColors.AccentSky,
                        onClick = { onSetImageLimitMb(preset) },
                    )
                }
            }
        }

        HorizontalDivider(color = CarColors.DividerFaint, thickness = 0.75.dp)

        // 分项 3：在线更新安装包与临时缓存
        CacheCategoryActionRow(
            title = "升级安装包与临时文件",
            usageText = if (updateAndOther > 0L) formatBytes(updateAndOther) else "已干净",
            desc = "增量合并与全量下载留存的 APK / 差分临时文件，升级完成后可安全清理",
            accentColor = CarColors.VipGold,
            canClear = updateAndOther > 0L && !busy,
            onClear = onClearUpdates,
        )
    }
}

@Composable
private fun CacheLegendDot(
    color: Color,
    label: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = CarType.TabularSmall.copy(color = CarColors.TextSecondary, fontSize = 11.sp),
        )
    }
}

@Composable
private fun CacheCategoryActionRow(
    title: String,
    usageText: String,
    desc: String,
    accentColor: Color,
    canClear: Boolean,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    color = CarColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = usageText,
                    style = CarType.TabularSmall.copy(
                        color = accentColor,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = desc,
                color = CarColors.TextMuted,
                fontSize = 11.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val rowSpec = currentAppThemeSpec
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = rowSpec.glassFill,
            border = BorderStroke(0.75.dp, rowSpec.borderSubtle),
            modifier = Modifier
                .height(32.dp)
                .tactileClickable(enabled = canClear, pressedScale = 0.94f, haptic = true, onClick = onClear),
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (canClear) "清除" else "已清空",
                    color = if (canClear) CarColors.TextPrimary else CarColors.TextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun CacheLimitPresetChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val chipSpec = currentAppThemeSpec
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) accent.copy(alpha = 0.18f) else chipSpec.glassFill,
        border = BorderStroke(
            width = 0.85.dp,
            color = if (selected) accent.copy(alpha = 0.55f) else chipSpec.borderSubtle,
        ),
        modifier = Modifier
            .height(30.dp)
            .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onClick),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = CarType.TabularSmall.copy(
                    color = if (selected) {
                        if (chipSpec.isLight) accent else Color.White
                    } else {
                        CarColors.TextSecondary
                    },
                    fontSize = 11.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
            )
        }
    }
}

private fun qualityListeningNote(q: AudioQuality): String = when (q) {
    AudioQuality.MASTER -> "最高规格 24bit/192kHz 立体声，高频细节与空气感最丰富（明文母带含 3.0/4.0 AI00 轨）"
    AudioQuality.HIRES -> "录音室原生 24bit/96kHz+ 无损，未经二次 AI 润色，追求原汁原味保真首选"
    AudioQuality.ATMOS_71 -> "原生 12 声道（7.1.4）空间混音，领克等多扬声器车机包围感最强，内置 Xiph 原生解码"
    AudioQuality.ATMOS_51 -> "原生 6 声道（5.1）无损 FLAC 环绕，车机多声道定位扎实、体积适中"
    AudioQuality.DOLBY -> "杜比全景声 E-AC3-JOC，需车机/设备具备杜比硬件解码器，无硬解设备会自动跳过"
    AudioQuality.ATMOS_2 -> "SVIP 立体声空间强化 FLAC，人声更靠前、听感饱满，部分曲目带算法调音感"
    AudioQuality.FLAC -> "标准 CD 级 16bit/44.1kHz 真无损，曲库覆盖率最高、零音染且省流量"
    AudioQuality.HQ_320 -> "高码率有损 MP3，网络较弱或节省流量时的实用兜底"
    AudioQuality.STANDARD_128 -> "基础流畅 MP3，仅作极弱网或冷门曲目最终保底"
}

@Composable
private fun QualitySlotPickerDialog(
    initialSlot: Int,
    session: SessionState,
    onSelectSlotQuality: (Int, AudioQuality) -> Unit,
    onDismiss: () -> Unit,
) {
    var activeSlot by remember(initialSlot) { mutableIntStateOf(initialSlot.coerceIn(0, 2)) }
    val hasDolbyCodec by produceState(initialValue = false) {
        value = withContext(Dispatchers.Default) { QqMusicRepository.deviceSupportsDolbyEac3() }
    }
    val slotLabels = remember { listOf("首选", "次选", "备选") }
    val slotShortNames = remember { listOf("首选", "次选", "备选") }
    val spec = currentAppThemeSpec
    val palette = remember(spec) { carModalSolidPalette(spec) }
    val visibleQualities = session.availableQualities
    val modalSubtitle = if (session.canUseSvipQuality) {
        "按音质规格从高到低排列；若选中其它顺位已用档位将自动互换"
    } else if (!session.isLoggedIn) {
        "未登录仅展示基础 3 档音质；登录超级会员后自动解锁母带、Hi-Res 与全景声"
    } else {
        "当前为${session.effectiveVipTier.badgeLabel}，已自动隐藏 6 档 SVIP 专属音质"
    }

    CarStandardCenterModal(
        title = "配置默认音质顺位",
        subtitle = modalSubtitle,
        onDismissRequest = onDismiss,
        maxWidth = 640.dp,
        maxHeight = 640.dp,
        stickySubHeader = {
            // 顶部三段顺位切换条（固定吸顶不随列表滚走）
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = spec.segmentTrackBg,
                border = BorderStroke(0.85.dp, palette.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    session.qualityPriorityChain.forEachIndexed { idx, q ->
                        val sel = activeSlot == idx
                        val bg by animateColorAsState(
                            targetValue = if (sel) palette.controlBg else Color.Transparent,
                            animationSpec = CarMotion.enterTween(160),
                            label = "slotTabBg",
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(bg)
                                .tactileClickable(pressedScale = 0.97f, haptic = true) { activeSlot = idx }
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = slotLabels[idx],
                                    color = if (sel) CarColors.AccentGreen else CarColors.TextMuted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = q.shortLabel,
                                    color = if (sel) CarColors.TextPrimary else CarColors.TextSecondary,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        footer = { dismissAnimated ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = if (session.canUseSvipQuality) {
                        "注：官方臻品母带 3.0/4.0 在明文协议下沿用 AI00 轨道或加密 .mflac，本客户端仅直连最高可用明文流。"
                    } else {
                        "当前仅展示该账号可用音质档位；切换或开通超级会员 SVIP 后自动解锁高阶母带与全景声。"
                    },
                    color = CarColors.TextMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = CarColors.AccentGreen,
                    modifier = Modifier
                        .height(36.dp)
                        .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = dismissAnimated),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = "完成",
                            color = if (spec.isLight) Color.White else Color(0xFF042211),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        },
    ) { _, _ ->
        // 当前账号可用音质滚动列表（SVIP 9 档 / 非 SVIP 3 档，滚动仅限中部）
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            visibleQualities.forEachIndexed { rankIdx, q ->
                val occupiedSlot = session.qualitySlotIndex(q)
                val isCurrentSlot = occupiedSlot == activeSlot
                val dolbyMissing = q == AudioQuality.DOLBY && !hasDolbyCodec
                val tierColors = qualityTierColors(q, spec.isLight)
                val accent = tierColors.accent

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isCurrentSlot) tierColors.selectedCardBg else palette.itemBg,
                    border = BorderStroke(
                        if (isCurrentSlot) 1.4.dp else 0.75.dp,
                        if (isCurrentSlot) tierColors.selectedBorder else palette.border,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .tactileClickable(pressedScale = 0.985f, haptic = true) {
                            onSelectSlotQuality(activeSlot, q)
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 13.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(if (isCurrentSlot) accent.copy(alpha = 0.24f) else palette.controlBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${rankIdx + 1}",
                                style = CarType.TabularSmall.copy(
                                    color = if (isCurrentSlot) accent else CarColors.TextMuted,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = q.label,
                                    color = CarColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = qualityTechSpec(q),
                                    color = CarColors.TextMuted,
                                    fontSize = 11.sp,
                                )
                                if (q.isSvip) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(CarColors.VipGold.copy(alpha = 0.16f))
                                            .padding(horizontal = 4.5.dp, vertical = 0.5.dp),
                                    ) {
                                        Text("SVIP", color = CarColors.VipGold, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                if (dolbyMissing) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(CarColors.StatusWarn.copy(alpha = 0.16f))
                                            .padding(horizontal = 4.5.dp, vertical = 0.5.dp),
                                    ) {
                                        Text("无硬解", color = CarColors.StatusWarn, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            Text(
                                text = qualityListeningNote(q),
                                color = CarColors.TextSecondary,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                            )
                        }

                        when {
                            isCurrentSlot -> {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "已选",
                                    tint = accent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            occupiedSlot >= 0 -> {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.controlBg)
                                        .padding(horizontal = 7.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        text = "现为${slotShortNames[occupiedSlot]}",
                                        color = CarColors.TextMuted,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun qualityTechSpec(q: AudioQuality): String = when (q) {
    AudioQuality.MASTER -> "AI00 · 24bit/192k FLAC"
    AudioQuality.HIRES -> "RS01 · 原生 24bit FLAC"
    AudioQuality.ATMOS_71 -> "Q003 · 7.1.4 12ch OGG"
    AudioQuality.ATMOS_51 -> "Q001 · 5.1 6ch FLAC"
    AudioQuality.DOLBY -> "D004 · 杜比 E-AC3-JOC"
    AudioQuality.ATMOS_2 -> "Q000 · SVIP 空间立体声"
    AudioQuality.FLAC -> "F000 · 16bit 无损 FLAC"
    AudioQuality.HQ_320 -> "M800 · 320kbps MP3"
    AudioQuality.STANDARD_128 -> "M500 · 128kbps MP3"
}

@Composable
internal fun SettingsGroupSection(
    title: String,
    content: @Composable () -> Unit,
) {
    val spec = currentAppThemeSpec
    val shape = RoundedCornerShape(16.dp)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            color = CarColors.TextMuted,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp,
            modifier = Modifier.padding(start = 4.dp),
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = shape,
            color = spec.cardSurface,
            border = BorderStroke(0.85.dp, spec.borderSubtle),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .frostedSatinSheen(spec, topAlpha = 0.045f),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsDiagnosticRow(item: DiagnosticItem) {
    val spec = currentAppThemeSpec
    val (icon, color) = when (item.status) {
        DiagnosticStatus.PASS -> Icons.Rounded.CheckCircle to CarColors.StatusPass
        DiagnosticStatus.WARN -> Icons.Rounded.Warning to CarColors.StatusWarn
        DiagnosticStatus.FAIL -> Icons.Rounded.Error to CarColors.StatusFail
    }
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = spec.cardSolid,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(item.name, color = CarColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    if (item.latencyMs > 0L) {
                        Text("${item.latencyMs}ms", style = CarType.TabularSmall)
                    }
                }
                Text(item.detail, color = CarColors.TextSecondary, fontSize = 12.sp)
            }
        }
    }
}

// ---- 独立居中模态「扫码登录弹窗」 --------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppleLoginDialog(
    ui: CarUiState,
    session: SessionState,
    onSelectQrType: (QrLoginType) -> Unit,
    onRefreshQr: () -> Unit,
    onLogout: () -> Unit,
    onDismiss: () -> Unit,
) {
    CarStandardCenterModal(
        title = if (session.isLoggedIn) "账号管理与切换" else "登录 QQ 音乐",
        subtitle = if (session.isLoggedIn) {
            "当前已登录：${session.nickname.ifBlank { session.uin }} · 可扫码切换其他账号"
        } else {
            "扫码安全登录，同步歌单、红心与会员音质"
        },
        onDismissRequest = onDismiss,
        maxWidth = 600.dp,
        maxHeight = 600.dp,
        useInWindowOverlay = true,
    ) { _, isCompactModal ->
        val isNarrowLogin = isCompactModal

        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // 三通道扫码选择（移动端自动换行零裁切）
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                QrLoginType.entries.forEach { mode ->
                    FrostedPillChip(
                        label = mode.label,
                        selected = ui.qrLoginType == mode,
                        onClick = { onSelectQrType(mode) },
                    )
                }
            }

            val qrBox: @Composable () -> Unit = {
                Box(
                    modifier = Modifier
                        .size(if (isNarrowLogin) 168.dp else 172.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp by produceState<ImageBitmap?>(initialValue = null, ui.qrPngData) {
                        val bytes = ui.qrPngData?.bytes
                        value = if (bytes == null || bytes.isEmpty()) {
                            null
                        } else {
                            withContext(Dispatchers.IO) {
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                            }
                        }
                    }
                    val qrBmp = bmp
                    when {
                        ui.isQrLoading -> CircularProgressIndicator(color = CarColors.AccentGreen)
                        qrBmp != null -> Image(
                            bitmap = qrBmp,
                            contentDescription = "${ui.qrLoginType.label}扫码二维码",
                            modifier = Modifier.fillMaxSize(),
                        )
                        else -> Icon(
                            Icons.Rounded.QrCode2,
                            contentDescription = null,
                            tint = Color.DarkGray,
                            modifier = Modifier.size(64.dp),
                        )
                    }
                }
            }

            val qrStatusBlock: @Composable (Modifier, Alignment.Horizontal) -> Unit = { colMod, align ->
                Column(
                    modifier = colMod,
                    horizontalAlignment = align,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = ui.qrStatus,
                        color = CarColors.TextPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 20.sp,
                    )
                    Text(
                        text = ui.qrLoginType.hint,
                        color = CarColors.TextMuted,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                    Spacer(Modifier.height(2.dp))
                    Surface(
                        shape = RoundedCornerShape(11.dp),
                        color = CarColors.GlassFill,
                        border = BorderStroke(1.dp, CarColors.BorderSubtle),
                        modifier = Modifier
                            .height(36.dp)
                            .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onRefreshQr),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = CarColors.TextSecondary, modifier = Modifier.size(16.dp))
                            Text("刷新二维码", color = CarColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            if (isNarrowLogin) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    qrBox()
                    qrStatusBlock(Modifier.fillMaxWidth(), Alignment.CenterHorizontally)
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    qrBox()
                    qrStatusBlock(Modifier.weight(1f), Alignment.Start)
                }
            }
        }

                // 若当前已登录，在弹窗底部提供简洁的退出当前账号入口
                if (session.isLoggedIn) {
                    HorizontalDivider(color = CarColors.DividerFaint, thickness = 0.75.dp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "设备固定 guid=${session.guid}",
                            color = CarColors.TextMuted,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = CarColors.StatusFail.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, CarColors.StatusFail.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .height(32.dp)
                                .tactileClickable(pressedScale = 0.95f, haptic = true) {
                                    onLogout()
                                    onRefreshQr()
                                },
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                                Text("退出当前账号", color = Color(0xFFFCA5A5), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
    }
}

// ---- 独立居中纯色实底「车机多通道在线升级弹窗」（复用 CarStandardCenterModal） ----

@Composable
internal fun AppUpdateDialog(
    ui: CarUiState,
    otaProgressFlow: StateFlow<OtaDownloadProgressState>,
    onStartDownload: () -> Unit,
    onInstallViaAdb: () -> Unit,
    onInstallViaTarget: (ApkInstallerTarget?) -> Unit,
    onSaveToDownloads: () -> Unit,
    onDismiss: () -> Unit,
) {
    val manifest = ui.availableUpdate ?: return
    val isBusy = ui.isDownloadingUpdate || ui.isInstallingUpdate
    val hasDownloaded = ui.updateDownloadedApkPath.isNotBlank() && !ui.isDownloadingUpdate
    val matchedPatch = ui.matchedUpdatePatch
    val sizeMbText = remember(manifest.sizeBytes) {
        AppUpdater.formatByteSize(manifest.sizeBytes)
    }
    val patchBadgeText = remember(matchedPatch, manifest.sizeBytes) {
        if (matchedPatch == null) {
            ""
        } else {
            val pSize = AppUpdater.formatByteSize(matchedPatch.patchSizeBytes)
            val pctSaved = if (manifest.sizeBytes > 0L && matchedPatch.patchSizeBytes > 0L) {
                (((manifest.sizeBytes - matchedPatch.patchSizeBytes) * 100L) / manifest.sizeBytes)
                    .toInt()
                    .coerceIn(1, 99)
            } else {
                0
            }
            when {
                pSize.isNotBlank() && pctSaved > 0 -> "增量更新 $pSize · 省 $pctSaved%"
                pSize.isNotBlank() -> "增量更新 $pSize"
                else -> "支持增量更新"
            }
        }
    }

    CarStandardCenterModal(
        title = "发现新版本 v${manifest.versionName.removePrefix("v")}",
        onDismissRequest = { if (!manifest.force && !isBusy) onDismiss() },
        maxWidth = 640.dp,
        maxHeight = 640.dp,
        dismissOnBackPress = !manifest.force && !isBusy,
        dismissOnClickOutside = !manifest.force && !isBusy,
        showCloseButton = !manifest.force && !isBusy,
        useInWindowOverlay = true,
        subtitleContent = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = listOfNotNull(
                        "当前 v${ui.currentVersionName}",
                        sizeMbText.takeIf { it.isNotBlank() }?.let { "全量 $it" },
                        manifest.publishedAt.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    color = CarColors.TextSecondary,
                    fontSize = 12.sp,
                )
                if (patchBadgeText.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = CarColors.AccentGreenSoft,
                        border = BorderStroke(0.75.dp, CarColors.AccentGreen.copy(alpha = 0.42f)),
                    ) {
                        Text(
                            text = patchBadgeText,
                            color = CarColors.AccentGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.5.dp),
                        )
                    }
                }
            }
        },
    ) { _, _ ->
                // 更新日志区
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CarColors.BgCardSolid,
                    border = BorderStroke(0.75.dp, CarColors.DividerFaint),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp, max = if (hasDownloaded) 136.dp else 210.dp),
                ) {
                    Text(
                        text = manifest.changelog.ifBlank { "包含体验优化与稳定性修复。" },
                        color = CarColors.TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                    )
                }

                // 下载进度 / 正在安装 / 反馈提示区（仅在下载态订阅独立高频 otaProgressFlow，零污染外层树）
                if (ui.isDownloadingUpdate) {
                    val otaProgress by otaProgressFlow.collectAsState()
                    val pct = (otaProgress.progress * 100f).toInt().coerceIn(0, 100)
                    val dlLabel = AppUpdater.formatByteSize(otaProgress.downloadedBytes).ifBlank { "0 KB" }
                    val totLabel = AppUpdater.formatByteSize(otaProgress.totalBytes)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(CarColors.GlassFillStrong),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(otaProgress.progress.coerceIn(0f, 1f))
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(CarColors.AccentGreen),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = otaProgress.transferStage.ifBlank { "正在下载并校验安装包…" },
                                color = CarColors.TextSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (totLabel.isNotBlank()) "$dlLabel / $totLabel ($pct%)" else "$pct%",
                                style = CarType.TabularSmall.copy(color = CarColors.AccentGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }
                } else if (ui.isInstallingUpdate) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = CarColors.AccentGreenSoft,
                        border = BorderStroke(1.dp, CarColors.AccentGreen.copy(alpha = 0.36f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.2.dp,
                                color = CarColors.AccentGreen,
                            )
                            Text(
                                text = ui.updateFeedback.ifBlank { "正在执行本地 ADB 覆盖安装，请稍候…" },
                                color = CarColors.TextPrimary,
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                            )
                        }
                    }
                } else if (ui.updateFeedback.isNotBlank()) {
                    Text(
                        text = ui.updateFeedback,
                        color = CarColors.TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                }

                // 下载校验完成后：展示车机多通道安装选择器（ADB 安装推荐 / EVCC 安装 / 系统安装器 / Download）
                if (hasDownloaded) {
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        // 通道 1：ADB 本地安装（领克/Flyme Auto 车机推荐）
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (ui.isInstallingUpdate) CarColors.GlassFillStrong else CarColors.AccentGreen,
                            modifier = Modifier
                                .fillMaxWidth()
                                .tactileClickable(
                                    enabled = !ui.isInstallingUpdate,
                                    pressedScale = 0.98f,
                                    haptic = true,
                                    onClick = onInstallViaAdb,
                                ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Terminal,
                                    contentDescription = null,
                                    tint = if (ui.isInstallingUpdate) CarColors.TextMuted else Color(0xFF042211),
                                    modifier = Modifier.size(21.dp),
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "ADB 安装（车机推荐）",
                                        color = if (ui.isInstallingUpdate) CarColors.TextMuted else Color(0xFF042211),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "需开启车机 ADB（127.0.0.1:5555）；首次若弹出调试授权请勾选允许",
                                        color = if (ui.isInstallingUpdate) CarColors.TextMuted else Color(0xFF073A1D),
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.sp,
                                    )
                                }
                            }
                        }

                        // 通道 2 / 3：动态发现的 EVCC 与系统安装器
                        val targets = ui.updateInstallerTargets
                        if (targets.isNotEmpty()) {
                            targets.forEach { target ->
                                val accentBorder = if (target.isEvcc) CarColors.VipGold.copy(alpha = 0.45f) else CarColors.BorderSubtle
                                val accentTint = if (target.isEvcc) CarColors.VipGold else CarColors.TextPrimary
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = CarColors.GlassFill,
                                    border = BorderStroke(1.dp, accentBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tactileClickable(
                                            enabled = !ui.isInstallingUpdate,
                                            pressedScale = 0.98f,
                                            haptic = true,
                                            onClick = { onInstallViaTarget(target) },
                                        ),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.InstallMobile,
                                            contentDescription = null,
                                            tint = accentTint,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                            Text(
                                                text = target.label,
                                                color = accentTint,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = if (target.isEvcc) {
                                                    "免未知来源开关，交由 EVCC 车机助手安装"
                                                } else {
                                                    "适合已开放系统安装器的车机设备"
                                                },
                                                color = CarColors.TextMuted,
                                                fontSize = 11.5.sp,
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = CarColors.TextMuted,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        } else {
                            // 若受限于 ROM 未枚举到组件，仍提供一次通用隐式拉起兜底
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = CarColors.GlassFill,
                                border = BorderStroke(1.dp, CarColors.BorderSubtle),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tactileClickable(
                                        enabled = !ui.isInstallingUpdate,
                                        pressedScale = 0.98f,
                                        haptic = true,
                                        onClick = { onInstallViaTarget(null) },
                                    ),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(Icons.Rounded.InstallMobile, contentDescription = null, tint = CarColors.TextPrimary, modifier = Modifier.size(20.dp))
                                    Text("尝试调用系统安装器", color = CarColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        // 通道 4：公共 Download 目录另存状态（文件管理器手动覆盖兜底）
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FolderOpen,
                                    contentDescription = null,
                                    tint = CarColors.TextMuted,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = when {
                                        ui.isSavingUpdateToDownload -> "正在另存到 Download…"
                                        ui.updateSavedDownloadLabel.isNotBlank() -> "已另存 ${ui.updateSavedDownloadLabel}（可手动覆盖）"
                                        else -> "也可保存到 Download 手动覆盖安装"
                                    },
                                    color = CarColors.TextMuted,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (!ui.isSavingUpdateToDownload && !ui.isInstallingUpdate) {
                                Surface(
                                    shape = RoundedCornerShape(9.dp),
                                    color = CarColors.GlassFill,
                                    border = BorderStroke(0.75.dp, CarColors.BorderSubtle),
                                    modifier = Modifier
                                        .height(30.dp)
                                        .tactileClickable(pressedScale = 0.94f, haptic = true, onClick = onSaveToDownloads),
                                ) {
                                    Box(modifier = Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = if (ui.updateSavedDownloadLabel.isNotBlank()) "重新保存" else "存到 Download",
                                            color = CarColors.TextSecondary,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 底部动作行
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!manifest.force && !isBusy) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CarColors.GlassFill,
                            border = BorderStroke(1.dp, CarColors.BorderSubtle),
                            modifier = Modifier
                                .height(40.dp)
                                .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onDismiss),
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                                Text(if (hasDownloaded) "关闭" else "稍后再说", color = CarColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    if (!hasDownloaded) {
                        Spacer(Modifier.width(10.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (ui.isDownloadingUpdate) CarColors.GlassFillStrong else CarColors.AccentGreen,
                            modifier = Modifier
                                .height(40.dp)
                                .tactileClickable(
                                    enabled = !ui.isDownloadingUpdate,
                                    pressedScale = 0.95f,
                                    haptic = true,
                                    onClick = onStartDownload,
                                ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    tint = if (ui.isDownloadingUpdate) CarColors.TextMuted else Color(0xFF042211),
                                    modifier = Modifier.size(17.dp),
                                )
                                val actionLabel = when {
                                    ui.isDownloadingUpdate -> "更新处理中…"
                                    matchedPatch != null -> {
                                        val sz = AppUpdater.formatByteSize(matchedPatch.patchSizeBytes)
                                        if (sz.isNotBlank()) "增量下载 ($sz)" else "增量下载更新"
                                    }
                                    else -> "下载更新包"
                                }
                                Text(
                                    text = actionLabel,
                                    color = if (ui.isDownloadingUpdate) CarColors.TextMuted else Color(0xFF042211),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
    }
}

/** 高对比矢量材质对比图：一眼区分「贴边纯实底 + 硬朗分割线」vs「弥散柔雾光晕 + 悬空圆角磨砂侧栏柱 + 半透玻璃浮卡」。 */
@Composable
private fun AppVisualThemeSkeletonPreview(
    theme: AppVisualTheme,
    isLight: Boolean,
    modifier: Modifier = Modifier,
) {
    val isFrosted = theme == AppVisualTheme.SILKY_FROSTED_DARK
    val shape = RoundedCornerShape(10.dp)
    Canvas(
        modifier = modifier
            .clip(shape)
            .border(0.85.dp, if (isLight) Color(0x280F172A) else Color.White.copy(alpha = 0.16f), shape),
    ) {
        val w = size.width
        val h = size.height
        val ink = if (isLight) Color(0xFF0F172A) else Color.White

        if (!isFrosted) {
            val bg = if (isLight) Color(0xFFFFFFFF) else Color(0xFF0A0C11)
            val railBg = if (isLight) Color(0xFFEDF1F7) else Color(0xFF141822)
            val cardBg = if (isLight) Color(0xFFF6F8FC) else Color(0xFF191E2A)
            val stroke = if (isLight) Color(0x220F172A) else Color(0x24FFFFFF)

            drawRect(bg)
            val railW = w * 0.21f
            drawRect(railBg, Offset.Zero, Size(railW, h))
            drawLine(stroke, Offset(railW, 0f), Offset(railW, h), strokeWidth = 1.6f)

            val iconCx = railW * 0.5f
            drawRoundRect(
                color = if (isLight) Color(0xFF111827) else Color(0xFFF3F4F6),
                topLeft = Offset(iconCx - w * 0.045f, h * 0.16f),
                size = Size(w * 0.09f, h * 0.14f),
                cornerRadius = CornerRadius(3f, 3f),
            )
            drawRoundRect(
                color = Color(0xFF2563EB),
                topLeft = Offset(iconCx - w * 0.055f, h * 0.38f),
                size = Size(w * 0.11f, h * 0.15f),
                cornerRadius = CornerRadius(4f, 4f),
            )
            drawCircle(ink.copy(alpha = 0.28f), radius = h * 0.04f, center = Offset(iconCx, h * 0.64f))
            drawCircle(ink.copy(alpha = 0.28f), radius = h * 0.04f, center = Offset(iconCx, h * 0.80f))

            val mainX = railW + w * 0.06f
            val mainW = w - mainX - w * 0.06f
            drawRoundRect(ink.copy(alpha = 0.78f), Offset(mainX, h * 0.11f), Size(mainW * 0.42f, h * 0.08f), CornerRadius(3f, 3f))

            val cardTop = h * 0.26f
            val cardH = h * 0.44f
            val cardW = (mainW - w * 0.04f) * 0.5f
            drawRoundRect(cardBg, Offset(mainX, cardTop), Size(cardW, cardH), CornerRadius(5f, 5f))
            drawRoundRect(stroke, Offset(mainX, cardTop), Size(cardW, cardH), CornerRadius(5f, 5f), style = Stroke(1.2f))
            drawRoundRect(Color(0xFF0EA5E9), Offset(mainX + cardW * 0.12f, cardTop + cardH * 0.18f), Size(cardW * 0.34f, cardH * 0.50f), CornerRadius(4f, 4f))
            drawRoundRect(ink.copy(alpha = 0.62f), Offset(mainX + cardW * 0.54f, cardTop + cardH * 0.28f), Size(cardW * 0.34f, cardH * 0.14f), CornerRadius(2f, 2f))
            drawRoundRect(ink.copy(alpha = 0.25f), Offset(mainX + cardW * 0.54f, cardTop + cardH * 0.52f), Size(cardW * 0.26f, cardH * 0.12f), CornerRadius(2f, 2f))

            val card2X = mainX + cardW + w * 0.04f
            drawRoundRect(cardBg, Offset(card2X, cardTop), Size(cardW, cardH), CornerRadius(5f, 5f))
            drawRoundRect(stroke, Offset(card2X, cardTop), Size(cardW, cardH), CornerRadius(5f, 5f), style = Stroke(1.2f))
            drawRoundRect(Color(0xFFF43F5E), Offset(card2X + cardW * 0.12f, cardTop + cardH * 0.18f), Size(cardW * 0.34f, cardH * 0.50f), CornerRadius(4f, 4f))
            drawRoundRect(ink.copy(alpha = 0.62f), Offset(card2X + cardW * 0.54f, cardTop + cardH * 0.28f), Size(cardW * 0.34f, cardH * 0.14f), CornerRadius(2f, 2f))
            drawRoundRect(ink.copy(alpha = 0.25f), Offset(card2X + cardW * 0.54f, cardTop + cardH * 0.52f), Size(cardW * 0.26f, cardH * 0.12f), CornerRadius(2f, 2f))

            val dockY = h * 0.78f
            val dockH = h * 0.14f
            drawRoundRect(if (isLight) Color(0xFF111827) else Color(0xFFF3F4F6), Offset(mainX, dockY), Size(mainW * 0.30f, dockH), CornerRadius(4f, 4f))
            drawRoundRect(cardBg, Offset(mainX + mainW * 0.34f, dockY), Size(mainW * 0.66f, dockH), CornerRadius(4f, 4f))
            drawRoundRect(stroke, Offset(mainX + mainW * 0.34f, dockY), Size(mainW * 0.66f, dockH), CornerRadius(4f, 4f), style = Stroke(1.2f))
        } else {
            val baseGrad = if (isLight) {
                listOf(Color(0xFFCDE2FC), Color(0xFFE5DBFC), Color(0xFFD5EAF8))
            } else {
                listOf(Color(0xFF1B3A5C), Color(0xFF282046), Color(0xFF13243B))
            }
            drawRect(Brush.linearGradient(baseGrad))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(if (isLight) Color(0xAA60A5FA) else Color(0x8838BDF8), Color.Transparent),
                    center = Offset(w * 0.78f, h * 0.22f),
                    radius = w * 0.55f,
                ),
                radius = w * 0.55f,
                center = Offset(w * 0.78f, h * 0.22f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(if (isLight) Color(0x99C084FC) else Color(0x77A855F7), Color.Transparent),
                    center = Offset(w * 0.32f, h * 0.84f),
                    radius = w * 0.52f,
                ),
                radius = w * 0.52f,
                center = Offset(w * 0.32f, h * 0.84f),
            )

            val railX = w * 0.065f
            val railY = h * 0.10f
            val railW = w * 0.155f
            val railH = h * 0.80f
            val glassPanel = if (isLight) Color(0xB8FFFFFF) else Color(0x78252C3D)
            val glassBorder = if (isLight) Color(0xCCFFFFFF) else Color(0x45FFFFFF)
            drawRoundRect(glassPanel, Offset(railX, railY), Size(railW, railH), CornerRadius(14f, 14f))
            drawRoundRect(glassBorder, Offset(railX, railY), Size(railW, railH), CornerRadius(14f, 14f), style = Stroke(1.6f))
            val iconCx = railX + railW * 0.5f
            drawCircle(Color(0xFF38BDF8).copy(alpha = 0.88f), radius = h * 0.078f, center = Offset(iconCx, railY + railH * 0.28f))
            drawCircle(ink.copy(alpha = 0.32f), radius = h * 0.042f, center = Offset(iconCx, railY + railH * 0.54f))
            drawCircle(ink.copy(alpha = 0.32f), radius = h * 0.042f, center = Offset(iconCx, railY + railH * 0.76f))

            val mainX = railX + railW + w * 0.065f
            val mainW = w - mainX - w * 0.065f
            drawRoundRect(ink.copy(alpha = 0.70f), Offset(mainX, h * 0.12f), Size(mainW * 0.42f, h * 0.075f), CornerRadius(99f, 99f))

            val cardTop = h * 0.26f
            val cardH = h * 0.44f
            val cardW = (mainW - w * 0.045f) * 0.5f
            listOf(mainX, mainX + cardW + w * 0.045f).forEachIndexed { idx, cx ->
                drawRoundRect(glassPanel, Offset(cx, cardTop), Size(cardW, cardH), CornerRadius(12f, 12f))
                drawRoundRect(glassBorder, Offset(cx, cardTop), Size(cardW, cardH), CornerRadius(12f, 12f), style = Stroke(1.5f))
                drawRoundRect(
                    Color.White.copy(alpha = if (isLight) 0.55f else 0.16f),
                    Offset(cx + 3f, cardTop + 2f),
                    Size(cardW - 6f, cardH * 0.22f),
                    CornerRadius(9f, 9f),
                )
                drawCircle(
                    color = if (idx == 0) Color(0xFF38BDF8).copy(alpha = 0.80f) else Color(0xFFA855F7).copy(alpha = 0.78f),
                    radius = cardH * 0.22f,
                    center = Offset(cx + cardW * 0.30f, cardTop + cardH * 0.54f),
                )
                drawRoundRect(ink.copy(alpha = 0.48f), Offset(cx + cardW * 0.56f, cardTop + cardH * 0.44f), Size(cardW * 0.32f, cardH * 0.14f), CornerRadius(99f, 99f))
            }

            val dockY = h * 0.77f
            val dockH = h * 0.14f
            drawRoundRect(glassPanel, Offset(mainX, dockY), Size(mainW, dockH), CornerRadius(99f, 99f))
            drawRoundRect(glassBorder, Offset(mainX, dockY), Size(mainW, dockH), CornerRadius(99f, 99f), style = Stroke(1.4f))
            drawCircle(Color(0xFF2563EB), radius = dockH * 0.34f, center = Offset(mainX + mainW * 0.14f, dockY + dockH * 0.5f))
            drawRoundRect(ink.copy(alpha = 0.45f), Offset(mainX + mainW * 0.26f, dockY + dockH * 0.36f), Size(mainW * 0.44f, dockH * 0.28f), CornerRadius(99f, 99f))
        }
    }
}

@Composable
private fun HomeLayoutModeSkeletonPreview(
    mode: HomeLayoutMode,
    modifier: Modifier = Modifier,
) {
    val previewSpec = currentAppThemeSpec
    val isLight = previewSpec.isLight
    val shape = RoundedCornerShape(10.dp)
    Canvas(
        modifier = modifier
            .clip(shape)
            .border(0.85.dp, if (isLight) Color(0x280F172A) else Color.White.copy(alpha = 0.16f), shape),
    ) {
        val w = size.width
        val h = size.height
        val ink = if (isLight) Color(0xFF0F172A) else Color.White

        if (mode == HomeLayoutMode.CLASSIC_HOME) {
            val bg = if (isLight) Color(0xFFF6F8FC) else Color(0xFF0D111A)
            val railBg = if (isLight) Color(0xFFE7EDF6) else Color(0xFF151C2A)
            val cardBg = if (isLight) Color.White else Color(0xFF1A2233)
            drawRect(bg)

            val railW = w * 0.18f
            drawRect(railBg, Offset.Zero, Size(railW, h))
            val cx = railW * 0.5f
            drawRoundRect(Color(0xFF2563EB), Offset(cx - w * 0.042f, h * 0.14f), Size(w * 0.084f, h * 0.13f), CornerRadius(4f, 4f))
            drawCircle(ink.copy(alpha = 0.30f), radius = h * 0.04f, center = Offset(cx, h * 0.39f))
            drawCircle(ink.copy(alpha = 0.30f), radius = h * 0.04f, center = Offset(cx, h * 0.56f))
            drawCircle(ink.copy(alpha = 0.30f), radius = h * 0.04f, center = Offset(cx, h * 0.73f))

            val mainX = railW + w * 0.055f
            val mainW = w - mainX - w * 0.055f
            drawRoundRect(ink.copy(alpha = 0.80f), Offset(mainX, h * 0.11f), Size(mainW * 0.38f, h * 0.075f), CornerRadius(3f, 3f))

            val gap = w * 0.032f
            val tileW = (mainW - gap * 2f) / 3f
            val tileTop = h * 0.25f
            val tileH = h * 0.36f
            val albumPalette = listOf(Color(0xFFF43F5E), Color(0xFF3B82F6), Color(0xFF10B981))
            albumPalette.forEachIndexed { idx, col ->
                val tx = mainX + idx * (tileW + gap)
                drawRoundRect(col, Offset(tx, tileTop), Size(tileW, tileH), CornerRadius(6f, 6f))
                drawCircle(Color.White.copy(alpha = 0.35f), radius = tileH * 0.22f, center = Offset(tx + tileW * 0.5f, tileTop + tileH * 0.5f))
                drawRoundRect(ink.copy(alpha = 0.55f), Offset(tx, tileTop + tileH + h * 0.045f), Size(tileW * 0.80f, h * 0.055f), CornerRadius(3f, 3f))
            }

            val dockY = h * 0.77f
            val dockH = h * 0.16f
            drawRoundRect(cardBg, Offset(mainX, dockY), Size(mainW, dockH), CornerRadius(7f, 7f))
            drawRoundRect(if (isLight) Color(0x220F172A) else Color(0x24FFFFFF), Offset(mainX, dockY), Size(mainW, dockH), CornerRadius(7f, 7f), style = Stroke(1.2f))
            drawRoundRect(Color(0xFF8B5CF6), Offset(mainX + 5f, dockY + dockH * 0.18f), Size(dockH * 0.64f, dockH * 0.64f), CornerRadius(3f, 3f))
            drawRoundRect(ink.copy(alpha = 0.65f), Offset(mainX + dockH + 4f, dockY + dockH * 0.34f), Size(mainW * 0.42f, dockH * 0.30f), CornerRadius(3f, 3f))
            drawCircle(Color(0xFF2563EB), radius = dockH * 0.30f, center = Offset(mainX + mainW - dockH * 0.55f, dockY + dockH * 0.5f))
        } else {
            val stageGrad = if (isLight) {
                listOf(Color(0xFFE6DFFD), Color(0xFFF3F6FC), Color(0xFFDDEBFD))
            } else {
                listOf(Color(0xFF2F214A), Color(0xFF141827), Color(0xFF0A0D14))
            }
            drawRect(Brush.linearGradient(stageGrad))
            drawRoundRect(ink.copy(alpha = 0.16f), Offset(w * 0.07f, h * 0.09f), Size(w * 0.20f, h * 0.08f), CornerRadius(99f, 99f))
            drawCircle(ink.copy(alpha = 0.24f), radius = h * 0.042f, center = Offset(w * 0.90f, h * 0.13f))

            val artSide = h * 0.46f
            val artX = w * 0.09f
            val artY = h * 0.24f
            drawRoundRect(
                brush = Brush.linearGradient(listOf(Color(0xFF7C3AED), Color(0xFF2563EB), Color(0xFF06B6D4))),
                topLeft = Offset(artX, artY),
                size = Size(artSide, artSide),
                cornerRadius = CornerRadius(9f, 9f),
            )
            drawCircle(Color.White.copy(alpha = 0.25f), radius = artSide * 0.24f, center = Offset(artX + artSide * 0.5f, artY + artSide * 0.5f))

            val lyrX = artX + artSide + w * 0.08f
            val lyrW = w - lyrX - w * 0.08f
            drawRoundRect(ink.copy(alpha = 0.24f), Offset(lyrX, h * 0.29f), Size(lyrW * 0.65f, h * 0.065f), CornerRadius(99f, 99f))
            drawRoundRect(ink.copy(alpha = 0.88f), Offset(lyrX, h * 0.42f), Size(lyrW * 0.95f, h * 0.10f), CornerRadius(99f, 99f))
            drawRoundRect(ink.copy(alpha = 0.24f), Offset(lyrX, h * 0.58f), Size(lyrW * 0.74f, h * 0.065f), CornerRadius(99f, 99f))

            drawRoundRect(ink.copy(alpha = 0.16f), Offset(w * 0.08f, h * 0.77f), Size(w * 0.84f, h * 0.032f), CornerRadius(99f, 99f))
            drawRoundRect(Color(0xFF2563EB), Offset(w * 0.08f, h * 0.77f), Size(w * 0.38f, h * 0.032f), CornerRadius(99f, 99f))
            drawCircle(ink.copy(alpha = 0.50f), radius = h * 0.036f, center = Offset(w * 0.40f, h * 0.89f))
            drawCircle(ink.copy(alpha = 0.92f), radius = h * 0.060f, center = Offset(w * 0.50f, h * 0.89f))
            drawCircle(ink.copy(alpha = 0.50f), radius = h * 0.036f, center = Offset(w * 0.60f, h * 0.89f))
        }
    }
}
