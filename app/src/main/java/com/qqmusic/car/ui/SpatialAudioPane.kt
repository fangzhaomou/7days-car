package com.qqmusic.car.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.AudioFormat
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qqmusic.car.R
import com.qqmusic.car.player.PlaybackUiState
import com.qqmusic.car.spatial.EqConfig
import com.qqmusic.car.spatial.EqLiveBadgeState
import com.qqmusic.car.spatial.SongGenreInfo
import com.qqmusic.car.spatial.ResolvedSpatialDecision
import com.qqmusic.car.spatial.SafNativeEngine
import com.qqmusic.car.spatial.SpatialCapabilityReport
import com.qqmusic.car.spatial.SpatialConfig
import com.qqmusic.car.spatial.SpatialEngineType
import com.qqmusic.car.spatial.SpatialLayout
import com.qqmusic.car.spatial.SpatialProfile
import com.qqmusic.car.spatial.SpatialRouteRule
import com.qqmusic.car.spatial.SpatialRoutingMode
import com.qqmusic.car.spatial.SpatialSchemeMode
import com.qqmusic.car.spatial.SpatialSourceCategory
import com.qqmusic.car.spatial.TrackVolumeBalanceState
import com.qqmusic.car.spatial.SpatialSpeaker
import com.qqmusic.car.spatial.VehicleProfileRegistry
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class SpatialSubTab(val label: String, val icon: ImageVector) {
    ROUTING("信号路由", Icons.AutoMirrored.Rounded.AltRoute),
    TUNING("声场调校", Icons.Rounded.Tune),
    EQUALIZER("均衡器", Icons.Rounded.Equalizer),
    CABIN("座舱点测", Icons.Rounded.SurroundSound),
}

/**
 * 极简黑曜石玻璃色板（全屏控制台与播放器快捷弹窗同源复用）：
 * - 以通透中性石墨层替代蓝灰死底与盒中盒，自然透出底层封面动态氛围；
 * - 选中主控件统一采用纯净高对比纯白 / 柔亮玻璃态，语义色极度克制仅作状态活点与微弱提示。
 */
internal object SpatialPalette {
    val SurfacePanel: Color
        @Composable @ReadOnlyComposable get() = currentAppThemeSpec.spatialPanel
    val SurfaceElevated: Color
        @Composable @ReadOnlyComposable get() = currentAppThemeSpec.spatialElevated
    val SurfaceNode: Color
        @Composable @ReadOnlyComposable get() = currentAppThemeSpec.spatialNode
    val SurfaceSegmentBg: Color
        @Composable @ReadOnlyComposable get() = currentAppThemeSpec.spatialSegmentBg
    val SurfaceSegmentActive: Color
        @Composable @ReadOnlyComposable get() = if (currentAppThemeSpec.isLight) Color(0x160F172A) else Color(0x20FFFFFF)
    val ActiveSolidBg: Color
        @Composable @ReadOnlyComposable get() = if (currentAppThemeSpec.isLight) Color(0xFF111827) else Color(0xFFF3F4F6)
    val ActiveSolidFg: Color
        @Composable @ReadOnlyComposable get() = if (currentAppThemeSpec.isLight) Color.White else Color(0xFF0A0C10)
    val Hairline: Color
        @Composable @ReadOnlyComposable get() = currentAppThemeSpec.spatialHairline
    val TrackInactive: Color
        @Composable @ReadOnlyComposable get() = if (currentAppThemeSpec.isLight) Color(0x200F172A) else Color(0x24FFFFFF)
    val Emerald: Color get() = CarColors.AccentGreen
    val Amber: Color get() = CarColors.VipGold
    val AmberText: Color get() = if (CarColors.isLightPalette) Color(0xFF92400E) else Color(0xFFFCD34D)
    val AmberSoftText: Color get() = if (CarColors.isLightPalette) Color(0xFFB45309) else Color(0xFFFDE68A)
    val AmberSelectedBg: Color get() = if (CarColors.isLightPalette) Color(0xFFFEF3C7) else Amber.copy(alpha = 0.22f)
    val Sky: Color get() = CarColors.AccentSky
    val Violet: Color get() = CarColors.AccentViolet
    val BypassSlate: Color get() = if (CarColors.isLightPalette) Color(0xFF64748B) else Color(0xFF94A3B8)
}

/**
 * 旗舰极简座舱全景声控制台（方案 B 全端响应式 × 真实透视 SUV 座舱三页复用）：
 * - 轻薄大标题顶栏 + 纯白高对比三段分段导航（信号路由 / 声场调校 / 座舱点测）+ 车型总线快速入口；
 * - 信号路由：顶部 7 大音源专属图标卡（含杜比双 D / Hi-Res 黑金标 / 钻石标，全屏/2/3/半屏/手机四档自适应）
 *   + 一体化调配台 + 实时透视 SUV 座舱声道舞台（实时响应 2.0 ~ 7.1.4 声道光球与曲目总线状态）；
 * - 声场调校：左 44% 双引擎胶囊音量对齐 + 透视座舱声场焦点图，右 56% 单层四维胶囊滑块调音台；
 * - 座舱点测：左 52% 透视 SUV 车舱点测图 + 右 48% 发丝规格表与可折叠总线端点清单；
 * - 严守 0 永动动画（零 InfiniteTransition）与统一 CarScaledAlertDialog。
 */
@Composable
fun SpatialAudioPane(
    config: SpatialConfig,
    eqConfig: EqConfig,
    isEqBypassAudition: Boolean,
    activeEqSampleRateHz: Int,
    activeSongGenre: SongGenreInfo?,
    activeVolumeBalance: TrackVolumeBalanceState = TrackVolumeBalanceState(),
    capability: SpatialCapabilityReport,
    playback: PlaybackUiState,
    ui: CarUiState,
    onUpdateConfig: ((SpatialConfig) -> SpatialConfig) -> Unit,
    onResetConfig: () -> Unit,
    onSetBypassAudition: (Boolean) -> Unit,
    onUpdateEqConfig: ((EqConfig) -> EqConfig) -> Unit,
    onFlushEqConfig: () -> Unit,
    onResetEqConfig: () -> Unit,
    onSetEqBypassAudition: (Boolean) -> Unit,
    onRefreshProbe: () -> Unit,
    onSelectVehicle: (String) -> Unit,
    onNotifyToast: (String) -> Unit,
    onSelectTestLayout: (SpatialLayout) -> Unit,
    onTestSpeaker: (SpatialLayout, Int) -> Unit,
    onToggleSweep: (SpatialLayout) -> Unit,
) {
    var activeSubTab by remember { mutableStateOf(SpatialSubTab.ROUTING) }
    var editingCategory by remember { mutableStateOf(playback.activeSourceCategory) }
    var showVehiclePicker by remember { mutableStateOf(false) }
    var statusDetailsExpanded by remember { mutableStateOf(false) }

    val decision = playback.spatialDecision ?: config.resolve(playback.activeSourceCategory, capability)
    val latestBypassAudition by rememberUpdatedState(playback.isSpatialBypassAudition)
    val latestEqBypassAudition by rememberUpdatedState(isEqBypassAudition)

    // 离开全景声页时若仍处于「原声基准对比」或「EQ 原声对比」，自动恢复
    DisposableEffect(Unit) {
        onDispose {
            if (latestBypassAudition) onSetBypassAudition(false)
            if (latestEqBypassAudition) onSetEqBypassAudition(false)
        }
    }

    // 切离对应子页签时自动结束原声对比
    LaunchedEffect(activeSubTab) {
        if (activeSubTab != SpatialSubTab.TUNING && playback.isSpatialBypassAudition) {
            onSetBypassAudition(false)
        }
        if (activeSubTab != SpatialSubTab.EQUALIZER && isEqBypassAudition) {
            onSetEqBypassAudition(false)
        }
    }

    // 切歌导致音源类型变化时，默认跟随高亮当前播放所属音源
    LaunchedEffect(playback.currentSong?.mid) {
        if (playback.currentSong != null) {
            editingCategory = playback.activeSourceCategory
        }
    }

    val isForceMode = config.routingMode == SpatialRoutingMode.FORCE_LOCK
    val activeAccent = when {
        playback.isSpatialBypassAudition -> SpatialPalette.Amber
        decision.effectiveMode == SpatialSchemeMode.BYPASS -> SpatialPalette.BypassSlate
        isForceMode -> SpatialPalette.Amber
        else -> SpatialPalette.Emerald
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isCompactPane = maxWidth < 600.dp
        val hPad = if (isCompactPane) 12.dp else 26.dp
        val topPad = if (isCompactPane) 4.dp else 12.dp

        val eqLiveBadge = remember(eqConfig, activeSongGenre, isEqBypassAudition) {
            eqConfig.buildLiveBadge(activeSongGenre, isEqBypassAudition)
        }
        val liveStatusHeader: @Composable () -> Unit = {
            LiveAcousticStatusBar(
                compact = isCompactPane,
                expanded = statusDetailsExpanded,
                onToggleExpand = { statusDetailsExpanded = !statusDetailsExpanded },
                config = config,
                eqBadge = eqLiveBadge,
                capability = capability,
                playback = playback,
                decision = decision,
                accent = activeAccent,
                onClickVehicleBus = { showVehiclePicker = true },
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = hPad, end = hPad, top = topPad),
        ) {
            // 1. 轻薄固定顶栏（Apple 大标题 + 纯白高对比四段导航 + 车型/刷新轻图标）
            SpatialHeaderBar(
                activeSubTab = activeSubTab,
                decision = decision,
                isBypassAudition = playback.isSpatialBypassAudition,
                eqActiveDotColor = when {
                    isEqBypassAudition -> SpatialPalette.Amber
                    eqConfig.enabled -> SpatialPalette.Emerald
                    eqConfig.loudnessEnabled -> SpatialPalette.Amber
                    eqConfig.volumeBalanceEnabled -> SpatialPalette.Sky
                    else -> null
                },
                capability = capability,
                onSelectSubTab = { activeSubTab = it },
                onOpenVehiclePicker = { showVehiclePicker = true },
                onRefreshProbe = {
                    onRefreshProbe()
                    onNotifyToast("已重新扫描车机音频总线与多声道能力")
                },
            )

            Spacer(Modifier.height(if (isCompactPane) 8.dp else 10.dp))

            if (playback.spatialNotice.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SpatialPalette.Amber.copy(alpha = 0.10f))
                        .border(0.75.dp, SpatialPalette.Amber.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = SpatialPalette.Amber,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = playback.spatialNotice,
                        color = SpatialPalette.AmberSoftText,
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }

            // 2. 三大专业工作台（状态条随正文滚动，充分释放主视野）
            AnimatedContent(
                targetState = activeSubTab,
                transitionSpec = { fadeIn(CarMotion.enterTween(160)) togetherWith fadeOut(CarMotion.exitTween(110)) },
                label = "spatialSubTabContent",
                modifier = Modifier.weight(1f),
            ) { tab ->
                when (tab) {
                    SpatialSubTab.ROUTING -> RoutingConsoleView(
                        config = config,
                        capability = capability,
                        playback = playback,
                        editingCategory = editingCategory,
                        onSelectEditingCategory = { editingCategory = it },
                        onUpdateConfig = onUpdateConfig,
                        onOpenVehiclePicker = { showVehiclePicker = true },
                        onNotifyToast = onNotifyToast,
                    )

                    SpatialSubTab.TUNING -> SoundTuningView(
                        config = config,
                        capability = capability,
                        playback = playback,
                        decision = decision,
                        onUpdateConfig = onUpdateConfig,
                        onResetConfig = onResetConfig,
                        onSetBypassAudition = onSetBypassAudition,
                        onNotifyToast = onNotifyToast,
                        statusHeader = liveStatusHeader,
                    )

                    SpatialSubTab.EQUALIZER -> EqualizerConsoleView(
                        config = eqConfig,
                        isBypassAudition = isEqBypassAudition,
                        activeSampleRateHz = activeEqSampleRateHz,
                        activeSongGenre = activeSongGenre,
                        activeVolumeBalance = activeVolumeBalance,
                        currentSongTitle = playback.currentSong?.title.orEmpty(),
                        compactMode = isCompactPane,
                        inQuickSheet = false,
                        onUpdateConfig = onUpdateEqConfig,
                        onFlushConfig = onFlushEqConfig,
                        onResetConfig = onResetEqConfig,
                        onSetBypassAudition = onSetEqBypassAudition,
                        onNotifyToast = onNotifyToast,
                        statusHeader = liveStatusHeader,
                    )

                    SpatialSubTab.CABIN -> CabinSpeakerTestView(
                        capability = capability,
                        playback = playback,
                        ui = ui,
                        onRefreshProbe = {
                            onRefreshProbe()
                            onNotifyToast("已刷新车机硬件总线探测")
                        },
                        onOpenVehiclePicker = { showVehiclePicker = true },
                        onNotifyToast = onNotifyToast,
                        onSelectTestLayout = onSelectTestLayout,
                        onTestSpeaker = onTestSpeaker,
                        onToggleSweep = onToggleSweep,
                        statusHeader = liveStatusHeader,
                    )
                }
            }
        }
    }

    if (showVehiclePicker) {
        VehicleProfilePickerDialog(
            currentSelectedId = config.selectedVehicleId,
            detectedVehicleId = capability.detectedVehicleId,
            onSelect = { id ->
                showVehiclePicker = false
                onSelectVehicle(id)
            },
            onDismiss = { showVehiclePicker = false },
        )
    }
}

/* ==================== 极简页眉与三段分段导航 ==================== */

@Composable
private fun SpatialHeaderBar(
    activeSubTab: SpatialSubTab,
    decision: ResolvedSpatialDecision,
    isBypassAudition: Boolean,
    eqActiveDotColor: Color?,
    capability: SpatialCapabilityReport,
    onSelectSubTab: (SpatialSubTab) -> Unit,
    onOpenVehiclePicker: () -> Unit,
    onRefreshProbe: () -> Unit,
) {
    val dotColor = when {
        isBypassAudition -> SpatialPalette.Amber
        decision.effectiveMode == SpatialSchemeMode.BYPASS -> SpatialPalette.BypassSlate
        decision.routingMode == SpatialRoutingMode.FORCE_LOCK -> SpatialPalette.Amber
        else -> SpatialPalette.Emerald
    }
    val routeBadge = decision.playerRouteShortText(isBypassAudition)

    val tabsSegment: @Composable (Modifier) -> Unit = { mod ->
        Surface(
            modifier = mod,
            shape = RoundedCornerShape(12.dp),
            color = SpatialPalette.SurfaceSegmentBg,
            border = BorderStroke(0.75.dp, SpatialPalette.Hairline),
        ) {
            Row(
                modifier = Modifier.padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                SpatialSubTab.entries.forEach { tab ->
                    val selected = activeSubTab == tab
                    val bg by animateColorAsState(
                        targetValue = if (selected) SpatialPalette.ActiveSolidBg else Color.Transparent,
                        animationSpec = CarMotion.enterTween(160),
                        label = "subTabBg",
                    )
                    val fg by animateColorAsState(
                        targetValue = if (selected) SpatialPalette.ActiveSolidFg else CarColors.TextSecondary,
                        animationSpec = CarMotion.enterTween(160),
                        label = "subTabFg",
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f, fill = mod != Modifier)
                            .clip(RoundedCornerShape(9.dp))
                            .background(bg)
                            .tactileClickable(pressedScale = 0.96f, haptic = true) { onSelectSubTab(tab) }
                            .padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = null,
                            tint = fg,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = tab.label,
                            color = fg,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                        if (tab == SpatialSubTab.EQUALIZER && eqActiveDotColor != null) {
                            Box(
                                modifier = Modifier
                                    .size(5.5.dp)
                                    .clip(CircleShape)
                                    .background(eqActiveDotColor),
                            )
                        }
                    }
                }
            }
        }
    }

    val routePill: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(CarColors.GlassFill)
                .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(999.dp))
                .padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = routeBadge,
                style = CarType.TabularSmall.copy(
                    color = CarColors.TextPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                maxLines = 1,
            )
        }
    }

    val busShortLabel = remember(capability.preferredSpatialBusAddress, capability.effectiveVehicle.title) {
        val rawBus = capability.preferredSpatialBusAddress
        val shortBus = if (rawBus.startsWith("bus")) rawBus.substringBefore("_") else rawBus.ifBlank { capability.maxDiscreteLayout.shortLabel }
        "${capability.effectiveVehicle.title} · $shortBus"
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val compactHeader = maxWidth < 820.dp
        val centerTabsHeader = maxWidth >= 1080.dp
        val showVehicleChipInHeader = maxWidth >= 980.dp
        if (compactHeader) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    routePill()
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        HeaderIconButton(
                            icon = Icons.Rounded.DirectionsCar,
                            contentDescription = "车型配置",
                            onClick = onOpenVehiclePicker,
                        )
                        HeaderIconButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "刷新硬件探测",
                            onClick = onRefreshProbe,
                        )
                    }
                }
                tabsSegment(Modifier.fillMaxWidth())
            }
        } else if (centerTabsHeader) {
            Box(
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(modifier = Modifier.align(Alignment.CenterStart)) {
                    routePill()
                }

                Box(modifier = Modifier.align(Alignment.Center)) {
                    tabsSegment(Modifier)
                }

                Row(
                    modifier = Modifier.align(Alignment.CenterEnd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CarColors.GlassFill)
                            .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(10.dp))
                            .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onOpenVehiclePicker)
                            .padding(horizontal = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = busShortLabel,
                            color = CarColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = "切换车型",
                            tint = CarColors.TextMuted,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    HeaderIconButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "刷新硬件探测",
                        onClick = onRefreshProbe,
                    )
                }
            }
        } else {
            // 740..959dp（2/3 分屏）：流式左-中-右排列，严格零碰撞
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                routePill()

                tabsSegment(Modifier)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (showVehicleChipInHeader) {
                        Row(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CarColors.GlassFill)
                                .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(10.dp))
                                .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onOpenVehiclePicker)
                                .padding(horizontal = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = busShortLabel,
                                color = CarColors.TextSecondary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                            Icon(
                                imageVector = Icons.Rounded.ExpandMore,
                                contentDescription = "切换车型",
                                tint = CarColors.TextMuted,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    } else {
                        HeaderIconButton(
                            icon = Icons.Rounded.DirectionsCar,
                            contentDescription = "车型配置",
                            onClick = onOpenVehiclePicker,
                        )
                    }
                    HeaderIconButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "刷新硬件探测",
                        onClick = onRefreshProbe,
                    )
                }
            }
        }
    }
}

@Composable
private fun HeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(CarColors.GlassFill)
            .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(10.dp))
            .tactileClickable(pressedScale = 0.92f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = CarColors.TextSecondary,
            modifier = Modifier.size(17.dp),
        )
    }
}

/* ==================== 唯一扁平可滚动「实时声学状态条」（替代 4 格遥测卡 + 重复链路卡） ==================== */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveAcousticStatusBar(
    compact: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    config: SpatialConfig,
    eqBadge: EqLiveBadgeState,
    capability: SpatialCapabilityReport,
    playback: PlaybackUiState,
    decision: ResolvedSpatialDecision,
    accent: Color,
    onClickVehicleBus: () -> Unit,
) {
    val song = playback.currentSong
    val effectiveLayout = if (decision.effectiveMode == SpatialSchemeMode.BYPASS) {
        SpatialLayout.OFF
    } else {
        decision.resolvedLayout
    }
    val activeSpeakers = if (effectiveLayout.speakers.isNotEmpty()) {
        effectiveLayout.speakers
    } else {
        listOf(SpatialSpeaker.FL, SpatialSpeaker.FR)
    }
    val transportLayout = if (effectiveLayout.isDiscreteMultichannel) {
        capability.resolveTransportLayout(effectiveLayout)
    } else {
        effectiveLayout
    }
    val qualityLabel = playback.activeQuality?.label ?: playback.activeSourceCategory.label
    val qualityShort = playback.activeQuality?.shortLabel ?: playback.activeSourceCategory.shortLabel
    val formatLine = playback.audioFormatSummary.ifBlank {
        if (song != null) "${playback.activeSourceCategory.label} · 解析中" else "待播放曲目"
    }
    val routeShort = decision.playerRouteShortText(playback.isSpatialBypassAudition)
    val activeOutGainDb = config.outputGainDbFor(decision.effectiveMode)
    val routeDetail = buildString {
        if (playback.isSpatialBypassAudition) {
            append("原声直通对比中")
        } else if (decision.effectiveMode.isSpatialEngine) {
            append("${decision.effectiveMode.label} · ${decision.effectiveProfile.label}")
            if (abs(activeOutGainDb) > 0.05f) append(" · %+.1f dB".format(activeOutGainDb))
        } else {
            append(decision.effectiveMode.label)
        }
        if (effectiveLayout.isDiscreteMultichannel) {
            append(" · ${activeSpeakers.size}ch")
            if (transportLayout != effectiveLayout) append(" (封装${transportLayout.shortLabel})")
        }
    }
    val busAddr = capability.preferredSpatialBusAddress.ifBlank {
        playback.activeOutputBusLabel.ifBlank { "默认媒体输出" }
    }
    val srText = formatSampleRatesShort(capability.preferredBusSampleRates)
    val encText = if (capability.preferredBusEncoding == AudioFormat.ENCODING_PCM_FLOAT) "32f" else "16bit"

    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(SpatialPalette.SurfacePanel)
            .border(0.75.dp, SpatialPalette.Hairline, shape),
    ) {
        if (compact) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .tactileClickable(pressedScale = 0.985f, haptic = true, onClick = onToggleExpand)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
                val compactSummary = buildString {
                    append(qualityShort)
                    if (eqBadge.genreShortLabel.isNotBlank()) append(" · ${eqBadge.genreShortLabel}")
                    if (eqBadge.eqShortLabel.isNotBlank()) append(" · ${eqBadge.eqShortLabel}")
                    append(" · $routeShort · ${activeSpeakers.size}ch")
                }
                Text(
                    text = compactSummary,
                    style = CarType.TabularSmall.copy(
                        color = CarColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = if (expanded) "收起" else "链路详情",
                        color = CarColors.TextMuted,
                        fontSize = 11.sp,
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = CarColors.TextMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        } else {
            // 宽屏单行旗舰声学状态条：左当前曲目与音质 | 中实时路由与声场 | 右可点车型总线与展开箭头
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 左段：曲目封面 + 名称/音质 + 采样率格式
                Row(
                    modifier = Modifier.weight(1.1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (song != null && song.coverUrl.isNotBlank()) {
                        CarCoverImage(
                            url = song.coverUrl,
                            decodeSizeDp = 36.dp,
                            contentDescription = song.title,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(8.dp)),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(CarColors.GlassFill),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = CarColors.TextMuted,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = song?.title?.ifBlank { qualityLabel } ?: qualityLabel,
                                color = CarColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Text(
                                text = qualityShort,
                                color = CarColors.TextSecondary,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(CarColors.GlassFill)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                            if (eqBadge.genreShortLabel.isNotBlank()) {
                                Text(
                                    text = eqBadge.genreShortLabel,
                                    color = SpatialPalette.Sky,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(SpatialPalette.Sky.copy(alpha = 0.13f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                            if (eqBadge.eqShortLabel.isNotBlank()) {
                                val eqChipColor = when {
                                    eqBadge.isBypassAudition -> SpatialPalette.AmberText
                                    eqBadge.isAutoGenreApplied -> SpatialPalette.Violet
                                    eqBadge.isEqActive -> SpatialPalette.Emerald
                                    else -> CarColors.TextMuted
                                }
                                val eqChipBg = when {
                                    eqBadge.isBypassAudition -> SpatialPalette.Amber.copy(alpha = 0.14f)
                                    eqBadge.isAutoGenreApplied -> SpatialPalette.Violet.copy(alpha = 0.14f)
                                    eqBadge.isEqActive -> SpatialPalette.Emerald.copy(alpha = 0.13f)
                                    else -> CarColors.GlassFill
                                }
                                Text(
                                    text = eqBadge.eqShortLabel,
                                    color = eqChipColor,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(eqChipBg)
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                        Text(
                            text = formatLine,
                            style = CarType.TabularSmall.copy(color = CarColors.TextMuted, fontSize = 11.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // 轻发丝竖向分隔
                Box(
                    modifier = Modifier
                        .width(0.75.dp)
                        .height(26.dp)
                        .background(CarColors.DividerFaint),
                )

                // 中段：实时引擎 + 声场布局
                Column(
                    modifier = Modifier.weight(1.1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(accent),
                        )
                        Text(
                            text = routeShort,
                            style = CarType.TabularSmall.copy(
                                color = CarColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            maxLines = 1,
                        )
                        Text(
                            text = if (config.routingMode == SpatialRoutingMode.FORCE_LOCK) "强制锁定" else "智能分流",
                            color = CarColors.TextMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = routeDetail,
                        style = CarType.TabularSmall.copy(color = CarColors.TextMuted, fontSize = 11.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Box(
                    modifier = Modifier
                        .width(0.75.dp)
                        .height(26.dp)
                        .background(CarColors.DividerFaint),
                )

                // 右段：物理总线入口（可点切车型）+ 展开声道阵列小按钮
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onClickVehicleBus)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = busAddr,
                                style = CarType.TabularSmall.copy(
                                    color = CarColors.TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                maxLines = 1,
                            )
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = CarColors.TextMuted,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = "$srText · $encText · ${capability.effectiveVehicle.title}",
                            style = CarType.TabularSmall.copy(color = CarColors.TextMuted, fontSize = 10.5.sp),
                            maxLines = 1,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CarColors.GlassFill)
                            .tactileClickable(pressedScale = 0.92f, haptic = true, onClick = onToggleExpand),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (expanded) "收起声道详情" else "展开声道详情",
                            tint = CarColors.TextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        // 按需展开：活跃声道阵列 + 掩码 + 运行时算法细节（平时完全隐藏，保持视野绝对纯净）
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(CarMotion.enterTween(180)) + fadeIn(CarMotion.enterTween(160)),
            exit = shrinkVertically(CarMotion.exitTween(140)) + fadeOut(CarMotion.exitTween(100)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HorizontalDivider(color = CarColors.DividerFaint, thickness = 0.75.dp)

                if (compact) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = song?.title?.ifBlank { qualityLabel } ?: qualityLabel,
                                color = CarColors.TextPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "$formatLine · $routeDetail",
                                color = CarColors.TextMuted,
                                fontSize = 10.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(CarColors.GlassFill)
                                .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onClickVehicleBus)
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = capability.effectiveVehicle.title,
                                color = CarColors.TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                            )
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = CarColors.TextMuted,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }

                val runtimeDesc = playback.spatialEngineRuntimeInfo.ifBlank {
                    when (decision.effectiveMode) {
                        SpatialSchemeMode.SAF_NATIVE -> "133 带 afSTFT · 瞬态保护 · 格型退相关 · 3D-VBAP"
                        SpatialSchemeMode.STFT_KOTLIN -> "512 点 Hann 窗极坐标/ICC · 早期反射 · 95 Hz LR4"
                        SpatialSchemeMode.NATIVE_PASSTHROUGH -> "多声道离散透传 · 立体声零染色直通"
                        SpatialSchemeMode.BYPASS -> "已关闭空间 DSP 处理器，保持原声采样率直出"
                    }
                }
                val maskInfo = if (effectiveLayout.isDiscreteMultichannel) {
                    "掩码 0x${effectiveLayout.channelMask.toString(16).uppercase()} · 总线 $busAddr ($srText/$encText)"
                } else {
                    "总线 $busAddr ($srText/$encText)"
                }

                Text(
                    text = "$runtimeDesc · $maskInfo",
                    style = CarType.TabularSmall.copy(color = CarColors.TextSecondary, fontSize = 11.sp),
                    lineHeight = 15.sp,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    activeSpeakers.forEach { sp ->
                        val dotTint = when {
                            sp.elevationDeg > 0f -> SpatialPalette.Sky
                            sp.isLfe -> SpatialPalette.Amber
                            else -> SpatialPalette.Emerald
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(CarColors.GlassFill)
                                .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(4.5.dp)
                                    .clip(CircleShape)
                                    .background(dotTint),
                            )
                            Text(
                                text = sp.code,
                                style = CarType.TabularSmall.copy(
                                    color = CarColors.TextSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

/* ==================== TAB 1: 信号路由（方案 B：顶部 7 音源图标卡 + 左调配台 + 右实时透视座舱舞台，4 档全端响应式） ==================== */

private const val CABIN_IMAGE_ASPECT = 448f / 760f

private data class CabinImageRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

private fun fitCabinImageRect(containerW: Float, containerH: Float): CabinImageRect {
    if (containerW <= 0f || containerH <= 0f) return CabinImageRect(0f, 0f, 0f, 0f)
    val containerAspect = containerW / containerH
    return if (containerAspect > CABIN_IMAGE_ASPECT) {
        val drawH = containerH
        val drawW = drawH * CABIN_IMAGE_ASPECT
        CabinImageRect((containerW - drawW) * 0.5f, 0f, drawW, drawH)
    } else {
        val drawW = containerW
        val drawH = drawW / CABIN_IMAGE_ASPECT
        CabinImageRect(0f, (containerH - drawH) * 0.5f, drawW, drawH)
    }
}

/** 真实 SUV 俯视透视座舱图 `bg_cabin_topdown.webp` 内的 14 物理扬声器归一化坐标（基于车体图像矩形）。 */
private fun cabinSpeakerGlowCoord(speaker: SpatialSpeaker): Pair<Float, Float> = when (speaker) {
    SpatialSpeaker.FL -> 0.21f to 0.28f
    SpatialSpeaker.FC -> 0.50f to 0.23f
    SpatialSpeaker.FR -> 0.79f to 0.28f
    SpatialSpeaker.TSL -> 0.35f to 0.38f
    SpatialSpeaker.TSR -> 0.65f to 0.38f
    SpatialSpeaker.TFL -> 0.35f to 0.36f
    SpatialSpeaker.TFR -> 0.65f to 0.36f
    SpatialSpeaker.SL -> 0.19f to 0.55f
    SpatialSpeaker.SR -> 0.81f to 0.55f
    SpatialSpeaker.TBL -> 0.35f to 0.67f
    SpatialSpeaker.TBR -> 0.65f to 0.67f
    SpatialSpeaker.BL -> 0.22f to 0.78f
    SpatialSpeaker.BR -> 0.78f to 0.78f
    SpatialSpeaker.LFE -> 0.50f to 0.88f
}

private fun SpatialSourceCategory.iconCardTitle(): String = when (this) {
    SpatialSourceCategory.NATIVE_MULTICHANNEL -> "臻品全景声"
    SpatialSourceCategory.DOLBY_ATMOS -> "杜比全景声"
    SpatialSourceCategory.HIRES_MASTER -> "臻品母带"
    SpatialSourceCategory.HIRES_AUDIO -> "Hi-Res"
    SpatialSourceCategory.ATMOS_STEREO -> "臻品 2.0"
    SpatialSourceCategory.LOSSLESS_FLAC -> "无损 FLAC"
    SpatialSourceCategory.STANDARD_STEREO -> "标准立体声"
}

private enum class RoutingViewportTier {
    FULLSCREEN,    // >= 980dp：7 卡 + 右固定控制块；下 56/44 左右双栏
    TWO_THIRDS,    // 700..979dp：7 卡 100% 全宽；模式/同步迁入左调配台；下 58/42 左右双栏
    HALF_SPLIT,    // 540..699dp：4×2 满格（7 音源 + 第 8 格同步全部）；下调配台 + 横向紧凑座舱卡
    COMPACT_PHONE, // < 540dp：顶部横滑 LazyRow 7 卡；首屏调配台置顶 + 下方横向紧凑座舱卡
}

@Composable
private fun RoutingConsoleView(
    config: SpatialConfig,
    capability: SpatialCapabilityReport,
    playback: PlaybackUiState,
    editingCategory: SpatialSourceCategory,
    onSelectEditingCategory: (SpatialSourceCategory) -> Unit,
    onUpdateConfig: ((SpatialConfig) -> SpatialConfig) -> Unit,
    onOpenVehiclePicker: () -> Unit,
    onNotifyToast: (String) -> Unit,
) {
    val isForceMode = config.routingMode == SpatialRoutingMode.FORCE_LOCK
    val modeAccent = if (isForceMode) SpatialPalette.Amber else SpatialPalette.Emerald
    val editingRule = if (isForceMode) config.forceRule else config.ruleFor(editingCategory)
    val pageScroll = rememberScrollState()

    val onSyncAll: () -> Unit = {
        onUpdateConfig { it.applyRuleToAllCategories(editingRule) }
        onNotifyToast("已将当前方案同步至全部 7 类音源")
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val tier = when {
            maxWidth >= 980.dp -> RoutingViewportTier.FULLSCREEN
            maxWidth >= 880.dp -> RoutingViewportTier.TWO_THIRDS
            maxWidth >= 500.dp -> RoutingViewportTier.HALF_SPLIT
            else -> RoutingViewportTier.COMPACT_PHONE
        }

        val bottomPadding = if (LocalInOverlayDrawer.current) {
            24.dp
        } else {
            when (tier) {
                RoutingViewportTier.FULLSCREEN, RoutingViewportTier.TWO_THIRDS -> 88.dp
                else -> 118.dp
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(pageScroll)
                .padding(bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(if (tier == RoutingViewportTier.COMPACT_PHONE) 10.dp else 13.dp),
        ) {
            // 1. 顶部 7 音源专属图标卡条（智能分流）/ 紧凑暖琥珀锁定横幅（强制锁定）
            when (tier) {
                RoutingViewportTier.FULLSCREEN -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!isForceMode) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SpatialSourceCategory.entries.forEach { cat ->
                                    SourceCategoryIconCard(
                                        category = cat,
                                        rule = config.ruleFor(cat),
                                        capability = capability,
                                        selected = editingCategory == cat,
                                        isLiveHit = playback.activeSourceCategory == cat,
                                        height = 90.dp,
                                        onClick = { onSelectEditingCategory(cat) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        } else {
                            ForceLockCompactBanner(
                                config = config,
                                capability = capability,
                                activeSource = playback.activeSourceCategory,
                                showSwitchBackAction = false,
                                onSwitchToSmartSplit = {
                                    onUpdateConfig { it.copy(routingMode = SpatialRoutingMode.SMART_SPLIT) }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(90.dp),
                            )
                        }

                        // 右侧固定 188dp 竖叠控制块：上 [智能分流 | 强制锁定]，下 [同步全部]
                        Column(
                            modifier = Modifier
                                .width(188.dp)
                                .height(90.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            RoutingModeSegmentSwitch(
                                isForceMode = isForceMode,
                                onSelectMode = { mode -> onUpdateConfig { it.copy(routingMode = mode) } },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                            )
                            SyncAllActionButton(
                                enabled = !isForceMode,
                                label = if (isForceMode) "全局已统一" else "同步全部",
                                onClick = onSyncAll,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                            )
                        }
                    }
                }

                RoutingViewportTier.TWO_THIRDS -> {
                    if (!isForceMode) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            SpatialSourceCategory.entries.forEach { cat ->
                                SourceCategoryIconCard(
                                    category = cat,
                                    rule = config.ruleFor(cat),
                                    capability = capability,
                                    selected = editingCategory == cat,
                                    isLiveHit = playback.activeSourceCategory == cat,
                                    height = 86.dp,
                                    onClick = { onSelectEditingCategory(cat) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    } else {
                        ForceLockCompactBanner(
                            config = config,
                            capability = capability,
                            activeSource = playback.activeSourceCategory,
                            showSwitchBackAction = true,
                            onSwitchToSmartSplit = {
                                onUpdateConfig { it.copy(routingMode = SpatialRoutingMode.SMART_SPLIT) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                RoutingViewportTier.HALF_SPLIT -> {
                    if (!isForceMode) {
                        val cats = SpatialSourceCategory.entries
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                cats.take(4).forEach { cat ->
                                    SourceCategoryIconCard(
                                        category = cat,
                                        rule = config.ruleFor(cat),
                                        capability = capability,
                                        selected = editingCategory == cat,
                                        isLiveHit = playback.activeSourceCategory == cat,
                                        height = 86.dp,
                                        onClick = { onSelectEditingCategory(cat) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                cats.drop(4).forEach { cat ->
                                    SourceCategoryIconCard(
                                        category = cat,
                                        rule = config.ruleFor(cat),
                                        capability = capability,
                                        selected = editingCategory == cat,
                                        isLiveHit = playback.activeSourceCategory == cat,
                                        height = 86.dp,
                                        onClick = { onSelectEditingCategory(cat) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                // 第 8 格正好补满 4×2 矩阵为「同步全部」动作卡
                                SyncAllGridTile(
                                    onClick = onSyncAll,
                                    height = 86.dp,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    } else {
                        ForceLockCompactBanner(
                            config = config,
                            capability = capability,
                            activeSource = playback.activeSourceCategory,
                            showSwitchBackAction = true,
                            onSwitchToSmartSplit = {
                                onUpdateConfig { it.copy(routingMode = SpatialRoutingMode.SMART_SPLIT) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                RoutingViewportTier.COMPACT_PHONE -> {
                    if (!isForceMode) {
                        val listState = rememberLazyListState()
                        val editingIdx = SpatialSourceCategory.entries.indexOf(editingCategory).coerceAtLeast(0)
                        LaunchedEffect(editingIdx) {
                            val targetIdx = (editingIdx - 1).coerceAtLeast(0)
                            listState.animateScrollToItem(targetIdx)
                        }
                        LazyRow(
                            state = listState,
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            contentPadding = PaddingValues(end = 6.dp),
                        ) {
                            items(SpatialSourceCategory.entries, key = { it.name }) { cat ->
                                SourceCategoryIconCard(
                                    category = cat,
                                    rule = config.ruleFor(cat),
                                    capability = capability,
                                    selected = editingCategory == cat,
                                    isLiveHit = playback.activeSourceCategory == cat,
                                    height = 84.dp,
                                    compactTile = true,
                                    onClick = { onSelectEditingCategory(cat) },
                                    modifier = Modifier.width(98.dp),
                                )
                            }
                        }
                    } else {
                        ForceLockCompactBanner(
                            config = config,
                            capability = capability,
                            activeSource = playback.activeSourceCategory,
                            showSwitchBackAction = true,
                            onSwitchToSmartSplit = {
                                onUpdateConfig { it.copy(routingMode = SpatialRoutingMode.SMART_SPLIT) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // 2. 下方主体工作区：全屏/2/3屏走左右双栏（左调配台 + 右竖版实时透视座舱），半屏/小窗走上调配台 + 下横向紧凑座舱
            when (tier) {
                RoutingViewportTier.FULLSCREEN, RoutingViewportTier.TWO_THIRDS -> {
                    val leftWeight = if (tier == RoutingViewportTier.FULLSCREEN) 0.56f else 0.58f
                    val rightWeight = 1f - leftWeight
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(if (tier == RoutingViewportTier.FULLSCREEN) 14.dp else 12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        RightRuleConfiguratorCard(
                            config = config,
                            capability = capability,
                            playback = playback,
                            editingCategory = editingCategory,
                            accent = modeAccent,
                            onUpdateConfig = onUpdateConfig,
                            onSyncAll = onSyncAll,
                            showModeSwitchInHeader = tier == RoutingViewportTier.TWO_THIRDS,
                            showSyncButtonInFooter = tier == RoutingViewportTier.TWO_THIRDS,
                            compactHeaderActions = false,
                            modifier = Modifier.weight(leftWeight),
                        )

                        LiveCabinSpatialStageCard(
                            config = config,
                            capability = capability,
                            playback = playback,
                            editingCategory = editingCategory,
                            editingRule = editingRule,
                            horizontalCompact = false,
                            onClickVehicleBus = onOpenVehiclePicker,
                            modifier = Modifier
                                .weight(rightWeight)
                                .height(if (tier == RoutingViewportTier.FULLSCREEN) 422.dp else 412.dp),
                        )
                    }
                }

                RoutingViewportTier.HALF_SPLIT, RoutingViewportTier.COMPACT_PHONE -> {
                    RightRuleConfiguratorCard(
                        config = config,
                        capability = capability,
                        playback = playback,
                        editingCategory = editingCategory,
                        accent = modeAccent,
                        onUpdateConfig = onUpdateConfig,
                        onSyncAll = onSyncAll,
                        showModeSwitchInHeader = true,
                        showSyncButtonInFooter = false,
                        compactHeaderActions = tier == RoutingViewportTier.COMPACT_PHONE,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    LiveCabinSpatialStageCard(
                        config = config,
                        capability = capability,
                        playback = playback,
                        editingCategory = editingCategory,
                        editingRule = editingRule,
                        horizontalCompact = true,
                        onClickVehicleBus = onOpenVehiclePicker,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/**
 * 方案 B 顶部 7 大音源专属图标卡：
 * - 选中态纯净纯白高对比实底配深墨图标与文字；未选中态暗石墨轻玻璃；
 * - 当前播放命中的音源在卡片右上角亮 7dp 翡翠绿活点；
 * - 底部展示该音源的实时策略短码（原生直通 / SAF·7.1.2 / 原声直通）。
 */
@Composable
private fun SourceCategoryIconCard(
    category: SpatialSourceCategory,
    rule: SpatialRouteRule,
    capability: SpatialCapabilityReport,
    selected: Boolean,
    isLiveHit: Boolean,
    height: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compactTile: Boolean = false,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) SpatialPalette.ActiveSolidBg else SpatialPalette.SurfaceNode,
        animationSpec = CarMotion.enterTween(160),
        label = "srcIconCardBg",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            selected -> Color.White.copy(alpha = 0.85f)
            isLiveHit -> SpatialPalette.Emerald.copy(alpha = 0.38f)
            else -> SpatialPalette.Hairline
        },
        animationSpec = CarMotion.enterTween(160),
        label = "srcIconCardBorder",
    )
    val fg = if (selected) SpatialPalette.ActiveSolidFg else CarColors.TextPrimary
    val subFg = if (selected) SpatialPalette.ActiveSolidFg.copy(alpha = 0.68f) else CarColors.TextMuted
    val ruleTag = compactRuleTag(rule, capability)

    Surface(
        modifier = modifier
            .heightIn(min = height)
            .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = bg,
        border = BorderStroke(if (selected) 1.dp else 0.75.dp, borderColor),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = height)
                .padding(horizontal = if (compactTile) 5.dp else 6.dp, vertical = 6.dp),
        ) {
            if (isLiveHit) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (selected) Color(0xFF10B981) else SpatialPalette.Emerald),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                SourceCategoryGlyph(
                    category = category,
                    tint = fg,
                    selected = selected,
                    size = if (compactTile) 21.dp else 22.dp,
                )
                Text(
                    text = category.iconCardTitle(),
                    color = fg,
                    fontSize = if (compactTile) 11.5.sp else 12.sp,
                    lineHeight = 14.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = ruleTag,
                    style = CarType.TabularSmall.copy(
                        color = subFg,
                        fontSize = if (compactTile) 9.5.sp else 10.sp,
                        lineHeight = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * 7 类音源专属矢量徽章图标：
 * - 杜比全景声自绘经典双 D 几何标；Hi-Res 自绘标志性黑金微徽章；臻品 2.0 自绘多面钻石标；
 * - 其余采用精致高辨识度声纹与音符，零位图解码成本。
 */
@Composable
private fun SourceCategoryGlyph(
    category: SpatialSourceCategory,
    tint: Color,
    selected: Boolean,
    size: Dp,
) {
    when (category) {
        SpatialSourceCategory.NATIVE_MULTICHANNEL -> {
            // 5 柱对称空间声纹
            Canvas(modifier = Modifier.size(size)) {
                val w = this.size.width
                val h = this.size.height
                val barW = w * 0.11f
                val heights = floatArrayOf(0.32f, 0.62f, 0.88f, 0.62f, 0.32f)
                val step = w / (heights.size + 1)
                heights.forEachIndexed { idx, frac ->
                    val cx = step * (idx + 1)
                    val bh = h * frac
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(cx - barW * 0.5f, (h - bh) * 0.5f),
                        size = Size(barW, bh),
                        cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f),
                    )
                }
            }
        }

        SpatialSourceCategory.DOLBY_ATMOS -> {
            // 经典双 D 背靠背几何标
            Canvas(modifier = Modifier.size(size)) {
                val w = this.size.width
                val h = this.size.height
                val top = h * 0.16f
                val bottom = h * 0.84f
                val bh = bottom - top
                val mid = w * 0.5f
                val gap = w * 0.06f
                val halfW = w * 0.38f

                // 左 D（圆弧向右）
                val leftX = mid - gap * 0.5f - halfW
                val leftPath = Path().apply {
                    moveTo(leftX, top)
                    lineTo(leftX + halfW * 0.38f, top)
                    cubicTo(
                        leftX + halfW * 1.12f, top,
                        leftX + halfW * 1.12f, bottom,
                        leftX + halfW * 0.38f, bottom,
                    )
                    lineTo(leftX, bottom)
                    close()
                }
                drawPath(leftPath, color = tint)

                // 右反 D（圆弧向左）
                val rightX = mid + gap * 0.5f + halfW
                val rightPath = Path().apply {
                    moveTo(rightX, top)
                    lineTo(rightX - halfW * 0.38f, top)
                    cubicTo(
                        rightX - halfW * 1.12f, top,
                        rightX - halfW * 1.12f, bottom,
                        rightX - halfW * 0.38f, bottom,
                    )
                    lineTo(rightX, bottom)
                    close()
                }
                drawPath(rightPath, color = tint)
            }
        }

        SpatialSourceCategory.HIRES_MASTER -> {
            // 7 柱高密度母带频谱波峰
            Canvas(modifier = Modifier.size(size)) {
                val w = this.size.width
                val h = this.size.height
                val barW = w * 0.088f
                val heights = floatArrayOf(0.24f, 0.50f, 0.72f, 0.94f, 0.66f, 0.44f, 0.28f)
                val step = w / (heights.size + 1)
                heights.forEachIndexed { idx, frac ->
                    val cx = step * (idx + 1)
                    val bh = h * frac
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(cx - barW * 0.5f, (h - bh) * 0.5f),
                        size = Size(barW, bh),
                        cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f),
                    )
                }
            }
        }

        SpatialSourceCategory.HIRES_AUDIO -> {
            // 经典 JAS 黑金 Hi-Res AUDIO 小金标（关闭 font padding 确保微小字号绝对垂直居中不裁切）
            val gold = Color(0xFFF0C330)
            val badgeShape = RoundedCornerShape(4.dp)
            val tightStyle = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
            Column(
                modifier = Modifier
                    .size(width = size + 4.dp, height = size)
                    .clip(badgeShape)
                    .background(Color(0xFF101114))
                    .border(0.9.dp, if (selected) Color(0xFFB4860B) else gold, badgeShape),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.54f)
                        .background(gold),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Hi-Res",
                        style = tightStyle,
                        color = Color(0xFF101114),
                        fontSize = 6.5.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-0.2).sp,
                        maxLines = 1,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.46f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "AUDIO",
                        style = tightStyle,
                        color = gold,
                        fontSize = 5.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.2.sp,
                        maxLines = 1,
                    )
                }
            }
        }

        SpatialSourceCategory.ATMOS_STEREO -> {
            // 精致多面切割钻石几何线框
            Canvas(modifier = Modifier.size(size)) {
                val w = this.size.width
                val h = this.size.height
                val stroke = Stroke(width = 1.45.dp.toPx(), cap = StrokeCap.Round)
                val topY = h * 0.16f
                val midY = h * 0.42f
                val botY = h * 0.86f
                val outline = Path().apply {
                    moveTo(w * 0.26f, topY)
                    lineTo(w * 0.74f, topY)
                    lineTo(w * 0.90f, midY)
                    lineTo(w * 0.50f, botY)
                    lineTo(w * 0.10f, midY)
                    close()
                }
                drawPath(outline, color = tint, style = stroke)
                drawLine(tint, Offset(w * 0.10f, midY), Offset(w * 0.90f, midY), strokeWidth = 1.15.dp.toPx())
                drawLine(tint, Offset(w * 0.34f, midY), Offset(w * 0.50f, botY), strokeWidth = 1.05.dp.toPx())
                drawLine(tint, Offset(w * 0.66f, midY), Offset(w * 0.50f, botY), strokeWidth = 1.05.dp.toPx())
                drawLine(tint, Offset(w * 0.26f, topY), Offset(w * 0.34f, midY), strokeWidth = 1.05.dp.toPx())
                drawLine(tint, Offset(w * 0.74f, topY), Offset(w * 0.66f, midY), strokeWidth = 1.05.dp.toPx())
            }
        }

        SpatialSourceCategory.LOSSLESS_FLAC -> {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(size),
            )
        }

        SpatialSourceCategory.STANDARD_STEREO -> {
            Icon(
                imageVector = Icons.Rounded.Equalizer,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(size),
            )
        }
    }
}

@Composable
private fun RoutingModeSegmentSwitch(
    isForceMode: Boolean,
    onSelectMode: (SpatialRoutingMode) -> Unit,
    modifier: Modifier = Modifier,
    compactLabels: Boolean = false,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(11.dp),
        color = SpatialPalette.SurfaceSegmentBg,
        border = BorderStroke(0.75.dp, SpatialPalette.Hairline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val smartBg by animateColorAsState(
                targetValue = if (!isForceMode) SpatialPalette.ActiveSolidBg else Color.Transparent,
                animationSpec = CarMotion.enterTween(160),
                label = "smartSegBg",
            )
            val forceBg by animateColorAsState(
                targetValue = if (isForceMode) SpatialPalette.AmberSelectedBg else Color.Transparent,
                animationSpec = CarMotion.enterTween(160),
                label = "forceSegBg",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp))
                    .background(smartBg)
                    .tactileClickable(pressedScale = 0.96f, haptic = true) {
                        onSelectMode(SpatialRoutingMode.SMART_SPLIT)
                    }
                    .padding(horizontal = if (compactLabels) 8.dp else 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (compactLabels) "分流" else "智能分流",
                    color = if (!isForceMode) SpatialPalette.ActiveSolidFg else CarColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = if (!isForceMode) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp))
                    .background(forceBg)
                    .tactileClickable(pressedScale = 0.96f, haptic = true) {
                        onSelectMode(SpatialRoutingMode.FORCE_LOCK)
                    }
                    .padding(horizontal = if (compactLabels) 8.dp else 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (compactLabels) "锁定" else "强制锁定",
                    color = if (isForceMode) SpatialPalette.AmberText else CarColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = if (isForceMode) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SyncAllActionButton(
    enabled: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (enabled) SpatialPalette.SurfaceNode else Color.Transparent)
            .border(
                0.75.dp,
                if (enabled) SpatialPalette.Hairline else Color.White.copy(alpha = 0.06f),
                RoundedCornerShape(11.dp),
            )
            .tactileClickable(enabled = enabled, pressedScale = 0.96f, haptic = true, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        Icon(
            imageVector = Icons.Rounded.Sync,
            contentDescription = null,
            tint = if (enabled) CarColors.TextPrimary else CarColors.TextMuted.copy(alpha = 0.45f),
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            color = if (enabled) CarColors.TextPrimary else CarColors.TextMuted.copy(alpha = 0.45f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun SyncAllGridTile(
    onClick: () -> Unit,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .height(height)
            .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = SpatialPalette.SurfaceElevated,
        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.16f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Icon(
                imageVector = Icons.Rounded.Sync,
                contentDescription = null,
                tint = CarColors.TextPrimary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = "同步全部",
                color = CarColors.TextPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(
                text = "应用至 7 音源",
                color = CarColors.TextMuted,
                fontSize = 9.5.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ForceLockCompactBanner(
    config: SpatialConfig,
    capability: SpatialCapabilityReport,
    activeSource: SpatialSourceCategory,
    showSwitchBackAction: Boolean,
    onSwitchToSmartSplit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val forceRule = config.forceRule
    val isReupmix = activeSource.isNativeMultichannel && forceRule.mode.isSpatialEngine
    val layoutText = when (forceRule.layout) {
        SpatialLayout.AUTO -> "自动(${capability.maxDiscreteLayout.shortLabel})"
        SpatialLayout.STEREO_SPATIAL -> "2.0"
        else -> forceRule.layout.shortLabel
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(SpatialPalette.Amber.copy(alpha = 0.09f))
            .border(0.75.dp, SpatialPalette.Amber.copy(alpha = 0.34f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(SpatialPalette.Amber.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = SpatialPalette.Amber,
                modifier = Modifier.size(17.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Text(
                    text = "全局强制锁定已接管全部 7 类音源",
                    color = SpatialPalette.AmberSoftText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "当前：${activeSource.iconCardTitle()}",
                    color = SpatialPalette.Amber,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(SpatialPalette.Amber.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 1.5.dp),
                    maxLines = 1,
                )
            }
            Text(
                text = if (isReupmix) {
                    "当前多声道曲目将先下混至 2.0 再经 ${forceRule.mode.shortLabel}·$layoutText 重算，方便与原生直通对比"
                } else {
                    "统一输出：${forceRule.mode.label} · $layoutText · 切回「智能分流」立即恢复各音源独立规则"
                },
                color = CarColors.TextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showSwitchBackAction) {
            Text(
                text = "切回分流",
                color = SpatialPalette.ActiveSolidFg,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(SpatialPalette.ActiveSolidBg)
                    .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onSwitchToSmartSplit)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                maxLines = 1,
            )
        }
    }
}

/**
 * 方案 B 实时透视座舱扬声器舞台卡（支持竖版双栏与横向紧凑单栏两种形态）：
 * - 底层加载真实透明底 SUV 俯视透视资产 `R.drawable.bg_cabin_topdown`，
 *   顶层单次 Canvas 按当前调配的声道布局实时点亮地面（青绿）/天空（冰蓝）/低音炮（暖白）光球；
 * - 0 永动动画，声道布局切换时 220ms 柔和过渡点亮/熄灭，静止零 GPU/CPU 负担；
 * - 集成专辑封面、曲目与音质、活跃声道数/掩码与可点切换车型的总线入口。
 */
@Composable
private fun LiveCabinSpatialStageCard(
    config: SpatialConfig,
    capability: SpatialCapabilityReport,
    playback: PlaybackUiState,
    editingCategory: SpatialSourceCategory,
    editingRule: SpatialRouteRule,
    horizontalCompact: Boolean,
    onClickVehicleBus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isForceMode = config.routingMode == SpatialRoutingMode.FORCE_LOCK
    val isPreviewingLive = isForceMode || editingCategory == playback.activeSourceCategory

    val previewLayout = remember(editingRule, capability.maxDiscreteLayout, editingCategory) {
        when {
            editingRule.mode == SpatialSchemeMode.BYPASS -> {
                if (editingCategory.isNativeMultichannel) capability.maxDiscreteLayout else SpatialLayout.STEREO_SPATIAL
            }
            editingRule.layout == SpatialLayout.AUTO -> capability.maxDiscreteLayout
            editingRule.layout == SpatialLayout.OFF -> SpatialLayout.STEREO_SPATIAL
            else -> editingRule.layout
        }
    }
    val activeSpeakers = remember(previewLayout) {
        if (previewLayout.speakers.isNotEmpty()) previewLayout.speakers
        else listOf(SpatialSpeaker.FL, SpatialSpeaker.FR)
    }
    val isBypassDim = editingRule.mode == SpatialSchemeMode.BYPASS

    // 为全部 14 扬声器维护平滑 0..1 亮灭过渡（仅切换布局时触发 220ms 过渡，0 永动开销）
    val speakerAlphaMap = SpatialSpeaker.entries.associateWith { sp ->
        val active = sp in activeSpeakers
        val target = when {
            !active -> 0f
            isBypassDim -> 0.58f
            else -> 1f
        }
        animateFloatAsState(
            targetValue = target,
            animationSpec = CarMotion.enterTween(220),
            label = "cabinGlow_${sp.code}",
        ).value
    }

    val song = playback.currentSong
    val qualityShort = playback.activeQuality?.shortLabel ?: playback.activeSourceCategory.shortLabel
    val maskHex = if (previewLayout.channelMask != 0) "0x${previewLayout.channelMask.toString(16).uppercase()}" else "STEREO"
    val srShort = formatSampleRatesShort(capability.preferredBusSampleRates)
    val encShort = if (capability.preferredBusEncoding == AudioFormat.ENCODING_PCM_FLOAT) "PCM_FLOAT" else "PCM_16"
    val shortBus = remember(capability.preferredSpatialBusAddress, capability.effectiveVehicle.title) {
        val rawBus = capability.preferredSpatialBusAddress
        val busTag = if (rawBus.startsWith("bus")) rawBus.substringBefore("_") else rawBus.ifBlank { capability.maxDiscreteLayout.shortLabel }
        "${capability.effectiveVehicle.title} · $busTag"
    }

    val cabinStageBox: @Composable (Modifier) -> Unit = { stageMod ->
        Box(
            modifier = stageMod,
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(id = R.drawable.bg_cabin_topdown),
                contentDescription = "座舱俯视透视图",
                contentScale = ContentScale.Fit,
                alpha = 0.90f,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .drawWithCache {
                        val rect = fitCabinImageRect(size.width, size.height)
                        if (rect.width <= 1f || rect.height <= 1f) {
                            return@drawWithCache onDrawBehind {}
                        }
                        val baseGlowR = (rect.width * 0.145f).coerceIn(13.dp.toPx(), 26.dp.toPx())
                        val coreR = (rect.width * 0.036f).coerceIn(3.4.dp.toPx(), 6.2.dp.toPx())
                        val activeDots = SpatialSpeaker.entries.mapNotNull { sp ->
                            val alpha = speakerAlphaMap[sp] ?: 0f
                            if (alpha <= 0.01f) return@mapNotNull null
                            val (nx, ny) = cabinSpeakerGlowCoord(sp)
                            val pt = Offset(rect.left + rect.width * nx, rect.top + rect.height * ny)
                            val glowTint = when {
                                sp.elevationDeg > 0f -> Color(0xFF38BDF8)
                                sp.isLfe -> Color(0xFF2DD4BF)
                                else -> Color(0xFF2EE6A6)
                            }
                            val brush = Brush.radialGradient(
                                colors = listOf(
                                    glowTint.copy(alpha = 0.56f * alpha),
                                    glowTint.copy(alpha = 0.22f * alpha),
                                    Color.Transparent,
                                ),
                                center = pt,
                                radius = baseGlowR,
                            )
                            Triple(pt, brush, glowTint to alpha)
                        }
                        onDrawBehind {
                            activeDots.forEach { (pt, brush, tintAlpha) ->
                                val (glowTint, alpha) = tintAlpha
                                drawCircle(brush = brush, radius = baseGlowR, center = pt)
                                drawCircle(color = glowTint.copy(alpha = 0.42f * alpha), radius = coreR * 1.65f, center = pt)
                                drawCircle(color = Color.White.copy(alpha = 0.96f * alpha), radius = coreR, center = pt)
                            }
                        }
                    },
            )
        }
    }

    CockpitGlassPanel(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        containerColor = SpatialPalette.SurfacePanel,
    ) {
        if (horizontalCompact) {
            // 移动端 / 半屏：横向紧凑座舱卡（左透视发光座舱 + 右曲目封面/声道/掩码/车型总线）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                cabinStageBox(
                    Modifier
                        .width(126.dp)
                        .fillMaxHeight(),
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    // 上：预览状态或正在播放封面 + 歌名
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CabinSongMiniCover(songCoverUrl = song?.coverUrl, size = 42.dp)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = buildString {
                                    append(song?.title?.ifBlank { "等待播放" } ?: "等待播放")
                                    append(" · ")
                                    append(qualityShort)
                                },
                                color = CarColors.TextPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (isBypassDim) {
                                    "${activeSpeakers.size} 声道原声直出 · $maskHex"
                                } else {
                                    "${activeSpeakers.size} 声道活跃 · $maskHex"
                                },
                                style = CarType.TabularSmall.copy(
                                    color = CarColors.TextSecondary,
                                    fontSize = 11.sp,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // 中：若是预览其他未播放音源，给一行轻量标识；否则展示采样率与声学风格
                    Text(
                        text = if (!isPreviewingLive) {
                            "实时预览「${editingCategory.iconCardTitle()}」· ${compactRuleTag(editingRule, capability)}"
                        } else {
                            "$srShort $encShort · ${if (editingRule.mode.isSpatialEngine) editingRule.profile.label else editingRule.mode.shortLabel}"
                        },
                        style = CarType.TabularSmall.copy(
                            color = if (!isPreviewingLive) SpatialPalette.Sky else CarColors.TextMuted,
                            fontSize = 10.5.sp,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    // 下：可点换车型的物理总线入口 + 图例微点
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(CarColors.GlassFill)
                                .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(8.dp))
                                .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onClickVehicleBus)
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = shortBus,
                                color = CarColors.TextPrimary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = "切换车型",
                                tint = CarColors.TextMuted,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            CompactLegendDot("地面", Color(0xFF2EE6A6))
                            CompactLegendDot("天空", Color(0xFF38BDF8))
                        }
                    }
                }
            }
        } else {
            // 全屏 / 2/3 分屏：右侧竖版透视座舱舞台（大座舱图居中 + 底部封面与声道总线状态条）
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // 顶部极轻角标（预览状态 + 地面/天空图例）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isBypassDim -> SpatialPalette.BypassSlate
                                        isForceMode -> SpatialPalette.Amber
                                        else -> SpatialPalette.Emerald
                                    },
                                ),
                        )
                        Text(
                            text = if (!isPreviewingLive) {
                                "预览 · ${editingCategory.iconCardTitle()} (${previewLayout.shortLabel})"
                            } else {
                                "实时座舱声道 · ${if (previewLayout == SpatialLayout.STEREO_SPATIAL) "2.0" else previewLayout.shortLabel}"
                            },
                            style = CarType.TabularSmall.copy(
                                color = CarColors.TextSecondary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            maxLines = 1,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        CompactLegendDot("地面", Color(0xFF2EE6A6))
                        CompactLegendDot("天空", Color(0xFF38BDF8))
                    }
                }

                // 中央大尺寸真实透视 SUV 座舱 + 柔和扬声器发光球
                cabinStageBox(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(vertical = 6.dp),
                )

                // 底部专辑封面 + 曲目·音质 + 声道掩码 + 可点总线入口
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CabinSongMiniCover(songCoverUrl = song?.coverUrl, size = 40.dp)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = buildString {
                                append(song?.title?.ifBlank { "等待播放" } ?: "等待播放")
                                append(" · ")
                                append(qualityShort)
                            },
                            color = CarColors.TextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${activeSpeakers.size} 声道活跃 · $maskHex · $srShort $encShort",
                            style = CarType.TabularSmall.copy(
                                color = CarColors.TextMuted,
                                fontSize = 11.sp,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(CarColors.GlassFill)
                            .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(8.dp))
                            .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onClickVehicleBus)
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = shortBus,
                            color = CarColors.TextSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "切换车型",
                            tint = CarColors.TextMuted,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CabinSongMiniCover(
    songCoverUrl: String?,
    size: Dp,
) {
    if (!songCoverUrl.isNullOrBlank()) {
        CarCoverImage(
            url = songCoverUrl,
            decodeSizeDp = size,
            contentDescription = null,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(9.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(9.dp))
                .background(CarColors.GlassFill)
                .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = CarColors.TextMuted,
                modifier = Modifier.size(size * 0.45f),
            )
        }
    }
}

/**
 * 紧凑 7 大音源类型网格直选器（供播放器快捷弹窗复用，保留签名 100% 兼容）。
 */
@Composable
internal fun CompactSourceCategoryGrid(
    config: SpatialConfig,
    capability: SpatialCapabilityReport,
    activeCategory: SpatialSourceCategory,
    editingCategory: SpatialSourceCategory,
    onSelect: (SpatialSourceCategory) -> Unit,
    columns: Int = 2,
    modifier: Modifier = Modifier,
) {
    // 根据实际容器宽度自适应上限列数，防止半屏 / 双栏左窄列下卡片文字被截断
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val widthCapCols = when {
            maxWidth >= 480.dp -> 4
            maxWidth >= 320.dp -> 3
            else -> 2
        }
        val effectiveCols = minOf(columns.coerceAtLeast(2), widthCapCols)
        val rows = remember(effectiveCols) { SpatialSourceCategory.entries.chunked(effectiveCols) }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            rows.forEach { rowCats ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    rowCats.forEach { cat ->
                        val sel = cat == editingCategory
                        val isLive = cat == activeCategory
                        val catRule = config.ruleFor(cat)
                        val layoutTag = compactRuleTag(catRule, capability)
                        val bg by animateColorAsState(
                            targetValue = if (sel) SpatialPalette.ActiveSolidBg else SpatialPalette.SurfaceNode,
                            animationSpec = CarMotion.enterTween(150),
                            label = "catGridBg",
                        )
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 54.dp)
                                .tactileClickable(pressedScale = 0.96f, haptic = true) { onSelect(cat) },
                            shape = RoundedCornerShape(11.dp),
                            color = bg,
                            border = BorderStroke(
                                width = 0.75.dp,
                                color = when {
                                    sel -> Color.Transparent
                                    isLive -> SpatialPalette.Emerald.copy(alpha = 0.42f)
                                    else -> SpatialPalette.Hairline
                                },
                            ),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.5.dp),
                                ) {
                                    if (isLive) {
                                        Box(
                                            modifier = Modifier
                                                .size(5.5.dp)
                                                .clip(CircleShape)
                                                .background(if (sel) Color(0xFF0E9F4E) else SpatialPalette.Emerald),
                                        )
                                    }
                                    Text(
                                        text = if (effectiveCols >= 3) cat.shortLabel else cat.label,
                                        color = if (sel) SpatialPalette.ActiveSolidFg else CarColors.TextPrimary,
                                        fontSize = 11.5.sp,
                                        lineHeight = 14.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = layoutTag,
                                    style = CarType.TabularSmall.copy(
                                        color = when {
                                            sel -> SpatialPalette.ActiveSolidFg.copy(alpha = 0.68f)
                                            isLive -> SpatialPalette.Emerald
                                            else -> CarColors.TextMuted
                                        },
                                        fontSize = 10.sp,
                                        lineHeight = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    repeat(effectiveCols - rowCats.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

private fun compactRuleTag(rule: SpatialRouteRule, capability: SpatialCapabilityReport): String = when {
    rule.mode == SpatialSchemeMode.BYPASS -> "原声直通"
    rule.mode == SpatialSchemeMode.NATIVE_PASSTHROUGH -> "原生直通"
    rule.layout == SpatialLayout.AUTO -> "${rule.mode.shortLabel}·${capability.maxDiscreteLayout.shortLabel}"
    rule.layout == SpatialLayout.STEREO_SPATIAL -> "${rule.mode.shortLabel}·2.0"
    else -> "${rule.mode.shortLabel}·${rule.layout.shortLabel}"
}

@Composable
internal fun ModeSegmentButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val isWarn = accent == SpatialPalette.Amber
    val bg by animateColorAsState(
        targetValue = when {
            selected && isWarn -> SpatialPalette.AmberSelectedBg
            selected -> SpatialPalette.ActiveSolidBg
            else -> Color.Transparent
        },
        animationSpec = CarMotion.enterTween(160),
        label = "modeSegBg",
    )
    val fg = when {
        selected && isWarn -> SpatialPalette.AmberText
        selected -> SpatialPalette.ActiveSolidFg
        else -> CarColors.TextSecondary
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .tactileClickable(pressedScale = 0.96f, haptic = true, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(13.5.dp),
        )
        Text(
            text = label,
            color = fg,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/**
 * 方案 B 一体化规则调配台（自适应 4 档视口）：
 * - 全屏档：模式切换与同步全部在顶部右栏，本卡聚焦「调配方案标题 + 处理引擎 + 4×2 全部 8 声道 + 3 声学风格」；
 * - 2/3 分屏档：顶行右侧内嵌模式切换，底行右侧内嵌「同步全部」；
 * - 移动端/1/3 小窗：顶行直接并排「[智能分流|强制锁定] + 同步全部」，把调配重心拉到首屏最易触达区域。
 */
@Composable
private fun RightRuleConfiguratorCard(
    config: SpatialConfig,
    capability: SpatialCapabilityReport,
    playback: PlaybackUiState,
    editingCategory: SpatialSourceCategory,
    accent: Color,
    onUpdateConfig: ((SpatialConfig) -> SpatialConfig) -> Unit,
    onSyncAll: () -> Unit,
    showModeSwitchInHeader: Boolean,
    showSyncButtonInFooter: Boolean,
    compactHeaderActions: Boolean,
    modifier: Modifier = Modifier,
) {
    val isForceMode = config.routingMode == SpatialRoutingMode.FORCE_LOCK
    val rule = if (isForceMode) config.forceRule else config.ruleFor(editingCategory)
    val showNativeOpt = isForceMode || editingCategory.isNativeMultichannel

    val onRuleChange: ((SpatialRouteRule) -> SpatialRouteRule) -> Unit = { transform ->
        onUpdateConfig { cfg ->
            if (isForceMode) cfg.copy(forceRule = transform(cfg.forceRule))
            else cfg.updateRuleFor(editingCategory, transform)
        }
    }

    val modes = remember(showNativeOpt) {
        buildList {
            add(SpatialSchemeMode.SAF_NATIVE)
            add(SpatialSchemeMode.STFT_KOTLIN)
            if (showNativeOpt) add(SpatialSchemeMode.NATIVE_PASSTHROUGH)
            add(SpatialSchemeMode.BYPASS)
        }
    }
    val allLayouts = remember {
        listOf(
            SpatialLayout.AUTO,
            SpatialLayout.STEREO_SPATIAL,
            SpatialLayout.SURROUND_5_1,
            SpatialLayout.SURROUND_5_1_2,
            SpatialLayout.SURROUND_5_1_4,
            SpatialLayout.SURROUND_7_1,
            SpatialLayout.SURROUND_7_1_2,
            SpatialLayout.SURROUND_7_1_4,
        )
    }
    val orderedProfiles = remember {
        listOf(SpatialProfile.STUDIO, SpatialProfile.CINEMA, SpatialProfile.DRIVER)
    }

    val exceedsHardwareCap = rule.mode != SpatialSchemeMode.BYPASS &&
        rule.layout.isDiscreteMultichannel &&
        rule.layout !in capability.supportedLayouts

    val formatShort = playback.audioFormatSummary.ifBlank {
        "${formatSampleRatesShort(capability.preferredBusSampleRates)} / ${if (capability.preferredBusEncoding == AudioFormat.ENCODING_PCM_FLOAT) "32bit Float" else "16bit"}"
    }

    CockpitGlassPanel(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        containerColor = SpatialPalette.SurfacePanel,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isTightRight = maxWidth < 430.dp
            val isUltraTight = maxWidth < 340.dp

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(if (isTightRight) 13.dp else 18.dp),
                verticalArrangement = Arrangement.spacedBy(if (isTightRight) 12.dp else 14.dp),
            ) {
                // 顶栏：移动端/1/3 小窗为 [智能分流|强制锁定] + [同步全部]；其余档位为「调配「XXX」方案」标题 + 按需右侧模式切换
                if (compactHeaderActions) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RoutingModeSegmentSwitch(
                            isForceMode = isForceMode,
                            onSelectMode = { mode -> onUpdateConfig { it.copy(routingMode = mode) } },
                            compactLabels = isUltraTight,
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp),
                        )
                        if (!isForceMode) {
                            SyncAllActionButton(
                                enabled = true,
                                label = "同步全部",
                                onClick = onSyncAll,
                                modifier = Modifier.height(36.dp),
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = if (isForceMode) {
                                    "调配全局强制方案"
                                } else {
                                    "调配「${editingCategory.iconCardTitle()}」方案"
                                },
                                color = CarColors.TextPrimary,
                                fontSize = if (isTightRight) 16.sp else 18.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.3).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (isForceMode) {
                                    "统一覆盖全部 7 类音源 · 实时作用于 $formatShort 链路"
                                } else {
                                    "实时作用于 $formatShort 链路 · ${editingCategory.examples}"
                                },
                                color = CarColors.TextMuted,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (showModeSwitchInHeader) {
                            Spacer(Modifier.width(10.dp))
                            RoutingModeSegmentSwitch(
                                isForceMode = isForceMode,
                                onSelectMode = { mode -> onUpdateConfig { it.copy(routingMode = mode) } },
                                modifier = Modifier
                                    .width(172.dp)
                                    .height(36.dp),
                            )
                        }
                    }
                }

                // 第 1 组：处理引擎
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    ConfiguratorGroupLabel(
                        title = "处理引擎",
                        trailing = if (SafNativeEngine.isAvailable) "SAF NDK 已就绪" else "STFT 软算模式",
                    )
                    val engineRows = if (isTightRight && modes.size == 4) modes.chunked(2) else listOf(modes)
                    engineRows.forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            rowItems.forEach { mode ->
                                val isSel = rule.mode == mode
                                val enabled = mode != SpatialSchemeMode.SAF_NATIVE || SafNativeEngine.isAvailable
                                val (title, sub) = when (mode) {
                                    SpatialSchemeMode.SAF_NATIVE -> "开源 SAF" to "Aalto C11"
                                    SpatialSchemeMode.STFT_KOTLIN -> "Kotlin STFT" to "512pt 软算"
                                    SpatialSchemeMode.NATIVE_PASSTHROUGH -> "原生直通" to "多声道透传"
                                    SpatialSchemeMode.BYPASS -> "关闭 DSP" to "原声直出"
                                }
                                SelectableOptionTile(
                                    title = title,
                                    subtitle = sub,
                                    selected = isSel,
                                    enabled = enabled,
                                    verifiedDot = false,
                                    accent = accent,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onRuleChange { it.copy(mode = mode) } },
                                )
                            }
                        }
                    }
                }

                // 第 2 组：输出声道布局（完整 4×2 共 8 模式含 5.1.2）
                if (rule.mode != SpatialSchemeMode.BYPASS) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        ConfiguratorGroupLabel(
                            title = "输出声道布局",
                            trailing = "绿点 = 本机总线已验证",
                        )
                        allLayouts.chunked(4).forEach { rowLayouts ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                rowLayouts.forEach { layout ->
                                    val isSel = rule.layout == layout
                                    val verified = layout != SpatialLayout.AUTO && layout in capability.supportedLayouts
                                    val (title, sub) = when (layout) {
                                        SpatialLayout.AUTO -> "自动" to capability.maxDiscreteLayout.shortLabel
                                        SpatialLayout.STEREO_SPATIAL -> "2.0" to "立体声"
                                        SpatialLayout.SURROUND_5_1 -> "5.1" to "6ch 地面"
                                        SpatialLayout.SURROUND_5_1_2 -> "5.1.2" to "8ch·2顶"
                                        SpatialLayout.SURROUND_5_1_4 -> "5.1.4" to "10ch·4顶"
                                        SpatialLayout.SURROUND_7_1 -> "7.1" to "8ch 环绕"
                                        SpatialLayout.SURROUND_7_1_2 -> "7.1.2" to "10ch·2顶"
                                        SpatialLayout.SURROUND_7_1_4 -> "7.1.4" to "12ch·4顶"
                                        SpatialLayout.OFF -> "关闭" to "直通"
                                    }
                                    SelectableOptionTile(
                                        title = title,
                                        subtitle = sub,
                                        selected = isSel,
                                        enabled = true,
                                        verifiedDot = verified,
                                        accent = accent,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onRuleChange { it.copy(layout = layout) } },
                                    )
                                }
                            }
                        }
                    }
                }

                // 第 3 组：座舱声学风格
                if (rule.mode.isSpatialEngine) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        ConfiguratorGroupLabel(
                            title = "座舱声学风格",
                            trailing = "热切换即时生效",
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            orderedProfiles.forEach { prof ->
                                val isSel = rule.profile == prof
                                val sub = when (prof) {
                                    SpatialProfile.STUDIO -> "忠实母带"
                                    SpatialProfile.CINEMA -> "穹顶环绕"
                                    SpatialProfile.DRIVER -> "主驾对齐"
                                }
                                SelectableOptionTile(
                                    title = prof.label,
                                    subtitle = sub,
                                    selected = isSel,
                                    enabled = true,
                                    verifiedDot = false,
                                    accent = accent,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onRuleChange { it.copy(profile = prof) } },
                                )
                            }
                        }
                    }
                }

                // 仅在超出硬件支持上限时展示告警，平时保持零冗余
                if (exceedsHardwareCap) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SpatialPalette.Amber.copy(alpha = 0.10f))
                            .border(0.75.dp, SpatialPalette.Amber.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 11.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Icon(
                            Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = SpatialPalette.Amber,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "本机总线实测最高 ${capability.maxDiscreteLayout.label}，选 ${rule.layout.shortLabel} 可能导致部分声道无声，建议选用带绿点布局。",
                            color = SpatialPalette.AmberSoftText,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }
                }

                // 2/3 分屏底栏显示生效简述 + 同步全部；其他档位（尤其全屏、半屏与移动端）已前置同步入口，无需冗余底栏
                if (showSyncButtonInFooter) {
                    HorizontalDivider(color = CarColors.DividerFaint, thickness = 0.75.dp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (isForceMode) {
                                "当前强制：${rule.summaryText()}"
                            } else {
                                "${editingCategory.iconCardTitle()} → ${compactRuleTag(rule, capability)}"
                            },
                            style = CarType.TabularSmall.copy(color = CarColors.TextSecondary, fontSize = 11.5.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (!isForceMode) {
                            Spacer(Modifier.width(10.dp))
                            SyncAllActionButton(
                                enabled = true,
                                label = "同步全部",
                                onClick = onSyncAll,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ConfiguratorGroupLabel(
    title: String,
    trailing: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = CarColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = trailing,
            color = CarColors.TextMuted,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 极简高对比选项瓦片（整页与快捷弹窗共用）：
 * - 选中态采用纯净柔白高对比实底配深墨黑字（强制锁定模式轻点琥珀边框），告别刺眼整块荧光涂色；
 * - 未选中态采用通透微玻璃 + 0.75dp 极细白光边。
 */
@Composable
internal fun SelectableOptionTile(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    verifiedDot: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val isAmberAccent = accent == SpatialPalette.Amber
    val bg by animateColorAsState(
        targetValue = when {
            selected -> SpatialPalette.ActiveSolidBg
            else -> SpatialPalette.SurfaceNode
        },
        animationSpec = CarMotion.enterTween(150),
        label = "optTileBg",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            selected && isAmberAccent -> SpatialPalette.Amber
            selected -> Color.Transparent
            else -> SpatialPalette.Hairline
        },
        animationSpec = CarMotion.enterTween(150),
        label = "optTileBorder",
    )

    Surface(
        modifier = modifier
            .heightIn(min = 50.dp)
            .tactileClickable(enabled = enabled, pressedScale = 0.96f, haptic = true, onClick = onClick),
        shape = RoundedCornerShape(11.dp),
        color = bg,
        border = BorderStroke(if (selected && isAmberAccent) 1.25.dp else 0.75.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .padding(horizontal = 5.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (verifiedDot) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(if (selected) Color(0xFF0E9F4E) else SpatialPalette.Emerald),
                    )
                }
                Text(
                    text = title,
                    style = CarType.TabularSmall.copy(
                        color = when {
                            !enabled -> CarColors.TextMuted.copy(alpha = 0.4f)
                            selected -> SpatialPalette.ActiveSolidFg
                            else -> CarColors.TextPrimary
                        },
                        fontSize = 12.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = subtitle,
                style = CarType.TabularSmall.copy(
                    color = when {
                        !enabled -> CarColors.TextMuted.copy(alpha = 0.35f)
                        selected -> SpatialPalette.ActiveSolidFg.copy(alpha = 0.65f)
                        else -> CarColors.TextMuted
                    },
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/* ==================== TAB 2: 声场调校（左音量对齐+极简声场示意 / 右单层发丝四轨调音台） ==================== */

@Composable
private fun SoundTuningView(
    config: SpatialConfig,
    capability: SpatialCapabilityReport,
    playback: PlaybackUiState,
    decision: ResolvedSpatialDecision,
    onUpdateConfig: ((SpatialConfig) -> SpatialConfig) -> Unit,
    onResetConfig: () -> Unit,
    onSetBypassAudition: (Boolean) -> Unit,
    onNotifyToast: (String) -> Unit,
    statusHeader: @Composable () -> Unit,
) {
    val scroll = rememberScrollState()
    val baseDecision = remember(config, playback.activeSourceCategory, capability) {
        config.resolve(playback.activeSourceCategory, capability)
    }
    val isEngineActive = decision.effectiveMode.isSpatialEngine
    val isBaseEngineActive = baseDecision.effectiveMode.isSpatialEngine
    val activeProfile = baseDecision.effectiveProfile

    val onSwitchProfile: (SpatialProfile) -> Unit = { chosen ->
        onUpdateConfig { cfg ->
            if (cfg.routingMode == SpatialRoutingMode.FORCE_LOCK) {
                cfg.copy(profile = chosen, forceRule = cfg.forceRule.copy(profile = chosen))
            } else {
                cfg.copy(profile = chosen).updateRuleFor(baseDecision.sourceCategory) { r ->
                    r.copy(profile = chosen)
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val wide = maxWidth >= 760.dp
        if (wide) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                statusHeader()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    // 左栏 44%：高频输出音量对齐置顶 + 极简降饱和座舱声场示意
                    Column(
                        modifier = Modifier.weight(0.44f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CockpitGlassPanel(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            containerColor = SpatialPalette.SurfacePanel,
                        ) {
                            Box(modifier = Modifier.padding(14.dp)) {
                                OutputGainAlignmentCard(
                                    config = config,
                                    baseDecision = baseDecision,
                                    isBaseEngineActive = isBaseEngineActive,
                                    isBypassAudition = playback.isSpatialBypassAudition,
                                    onUpdateConfig = onUpdateConfig,
                                    onSetBypassAudition = onSetBypassAudition,
                                    onNotifyToast = onNotifyToast,
                                )
                            }
                        }

                        MinimalSoundStageCard(
                            config = config,
                            decision = baseDecision,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(276.dp),
                        )
                    }

                    // 右栏 56%：单层发丝分隔旗舰调音台（3 选 1 声学风格 + 4 轨精调推子零盒中盒）
                    UnifiedSoundTuningConsoleCard(
                        config = config,
                        decision = decision,
                        baseDecision = baseDecision,
                        activeProfile = activeProfile,
                        isEngineActive = isEngineActive,
                        isBypassAudition = playback.isSpatialBypassAudition,
                        onSwitchProfile = onSwitchProfile,
                        onUpdateConfig = onUpdateConfig,
                        onResetConfig = onResetConfig,
                        modifier = Modifier.weight(0.56f),
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(bottom = 122.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                statusHeader()

                CockpitGlassPanel(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    containerColor = SpatialPalette.SurfacePanel,
                ) {
                    Box(modifier = Modifier.padding(12.dp)) {
                        OutputGainAlignmentCard(
                            config = config,
                            baseDecision = baseDecision,
                            isBaseEngineActive = isBaseEngineActive,
                            isBypassAudition = playback.isSpatialBypassAudition,
                            onUpdateConfig = onUpdateConfig,
                            onSetBypassAudition = onSetBypassAudition,
                            onNotifyToast = onNotifyToast,
                        )
                    }
                }

                UnifiedSoundTuningConsoleCard(
                    config = config,
                    decision = decision,
                    baseDecision = baseDecision,
                    activeProfile = activeProfile,
                    isEngineActive = isEngineActive,
                    isBypassAudition = playback.isSpatialBypassAudition,
                    onSwitchProfile = onSwitchProfile,
                    onUpdateConfig = onUpdateConfig,
                    onResetConfig = onResetConfig,
                    modifier = Modifier.fillMaxWidth(),
                )

                MinimalSoundStageCard(
                    config = config,
                    decision = baseDecision,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(238.dp),
                )
            }
        }
    }
}

/**
 * 降饱和光学极简座舱声场示意卡（彻底告别四色荧光靶心，采用克制单色柔光 + 纯净车体细线）。
 */
@Composable
private fun MinimalSoundStageCard(
    config: SpatialConfig,
    decision: ResolvedSpatialDecision,
    modifier: Modifier = Modifier,
) {
    val isDriverFocus = decision.effectiveProfile == SpatialProfile.DRIVER
    val vocalNorm = ((config.vocalPercent - 50f) / 100f).coerceIn(0f, 1f)
    val surroundNorm = ((config.surroundPercent - 50f) / 100f).coerceIn(0f, 1f)
    val skyNorm = ((config.skyPercent - 50f) / 100f).coerceIn(0f, 1f)
    val lfeNorm = ((config.lfeBoostDb + 6f) / 12f).coerceIn(0f, 1f)
    val focusColor = if (isDriverFocus) SpatialPalette.Amber else Color.White

    CockpitGlassPanel(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        containerColor = SpatialPalette.SurfacePanel,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "座舱声场焦点",
                        color = CarColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (isDriverFocus) "主驾微秒延时对齐已开启" else "全舱对称均衡声场分布",
                        color = CarColors.TextMuted,
                        fontSize = 11.sp,
                    )
                }
                Text(
                    text = decision.effectiveProfile.label,
                    color = if (isDriverFocus) SpatialPalette.AmberText else CarColors.TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (isDriverFocus) SpatialPalette.Amber.copy(alpha = 0.14f) else CarColors.GlassFill)
                        .padding(horizontal = 8.dp, vertical = 3.5.dp),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(id = R.drawable.bg_cabin_topdown),
                    contentDescription = "座舱声场俯视图",
                    contentScale = ContentScale.Fit,
                    alpha = 0.84f,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val rect = fitCabinImageRect(size.width, size.height)
                            if (rect.width <= 1f || rect.height <= 1f) {
                                return@drawWithCache onDrawBehind {}
                            }
                            val cx = rect.left + rect.width * 0.5f
                            val cy = rect.top + rect.height * 0.52f
                            val bodyW = rect.width
                            val bodyH = rect.height

                            val surroundRx = bodyW * (0.58f + 0.28f * surroundNorm)
                            val surroundRy = bodyH * (0.38f + 0.12f * surroundNorm)
                            val surroundBrush = Brush.radialGradient(
                                colors = listOf(
                                    focusColor.copy(alpha = 0.12f + 0.10f * surroundNorm),
                                    focusColor.copy(alpha = 0.03f),
                                    Color.Transparent,
                                ),
                                center = Offset(cx, cy),
                                radius = maxOf(surroundRx, surroundRy),
                            )
                            val surroundStroke = Stroke(
                                width = 1.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                            )
                            val skyR = bodyW * (0.20f + 0.16f * skyNorm)
                            val skyCenter = Offset(cx, rect.top + bodyH * 0.50f)
                            val skyStroke = Stroke(width = 1.15.dp.toPx())

                            val lfeCenter = Offset(cx, rect.top + bodyH * 0.88f)
                            val lfeR = bodyW * (0.12f + 0.14f * lfeNorm)
                            val lfeBrush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF2DD4BF).copy(alpha = 0.26f + 0.24f * lfeNorm),
                                    Color.Transparent,
                                ),
                                center = lfeCenter,
                                radius = lfeR,
                            )

                            val fcAnchor = Offset(cx, rect.top + bodyH * 0.23f)
                            val sweetSpot = Offset(
                                x = if (isDriverFocus) rect.left + bodyW * 0.36f else cx,
                                y = rect.top + bodyH * (if (isDriverFocus) 0.46f else 0.50f),
                            )
                            val vocalBrush = Brush.linearGradient(
                                colors = listOf(
                                    focusColor.copy(alpha = 0.65f + 0.28f * vocalNorm),
                                    focusColor.copy(alpha = 0.10f),
                                ),
                                start = fcAnchor,
                                end = sweetSpot,
                            )
                            val vocalStrokeW = (1.4f + 1.2f * vocalNorm).dp.toPx()
                            val sweetHaloR = 12.dp.toPx()
                            val sweetCoreR = 4.2.dp.toPx()
                            val driverDash = if (isDriverFocus) PathEffect.dashPathEffect(floatArrayOf(4f, 4f)) else null
                            val driverLineW = 1.1.dp.toPx()
                            val driverDotR = 2.8.dp.toPx()
                            val driverPts = if (isDriverFocus) {
                                listOf(
                                    Offset(rect.left + bodyW * 0.21f, rect.top + bodyH * 0.28f),
                                    Offset(rect.left + bodyW * 0.19f, rect.top + bodyH * 0.55f),
                                    Offset(rect.left + bodyW * 0.22f, rect.top + bodyH * 0.78f),
                                )
                            } else {
                                emptyList()
                            }

                            onDrawBehind {
                                drawOval(
                                    brush = surroundBrush,
                                    topLeft = Offset(cx - surroundRx, cy - surroundRy),
                                    size = Size(surroundRx * 2f, surroundRy * 2f),
                                )
                                drawOval(
                                    color = Color.White.copy(alpha = 0.12f + 0.14f * surroundNorm),
                                    topLeft = Offset(cx - surroundRx * 0.86f, cy - surroundRy * 0.86f),
                                    size = Size(surroundRx * 1.72f, surroundRy * 1.72f),
                                    style = surroundStroke,
                                )
                                drawCircle(
                                    color = SpatialPalette.Sky.copy(alpha = 0.22f + 0.30f * skyNorm),
                                    radius = skyR,
                                    center = skyCenter,
                                    style = skyStroke,
                                )
                                drawCircle(brush = lfeBrush, radius = lfeR, center = lfeCenter)
                                drawLine(
                                    brush = vocalBrush,
                                    start = fcAnchor,
                                    end = sweetSpot,
                                    strokeWidth = vocalStrokeW,
                                    cap = StrokeCap.Round,
                                )
                                drawCircle(color = focusColor.copy(alpha = 0.24f), radius = sweetHaloR, center = sweetSpot)
                                drawCircle(color = focusColor, radius = sweetCoreR, center = sweetSpot)
                                if (driverPts.isNotEmpty()) {
                                    driverPts.forEach { pt ->
                                        drawLine(
                                            color = SpatialPalette.Amber.copy(alpha = 0.55f),
                                            start = pt,
                                            end = sweetSpot,
                                            strokeWidth = driverLineW,
                                            pathEffect = driverDash,
                                        )
                                        drawCircle(color = SpatialPalette.Amber, radius = driverDotR, center = pt)
                                    }
                                }
                            }
                        },
                )

                if (isDriverFocus) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xB8090B10))
                            .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text("延时补偿", color = SpatialPalette.Amber, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
                        Text("FL +1.92 ms", style = CarType.TabularSmall.copy(fontSize = 9.5.sp, color = CarColors.TextSecondary))
                        Text("SL +1.55 ms", style = CarType.TabularSmall.copy(fontSize = 9.5.sp, color = CarColors.TextSecondary))
                        Text("BL +1.70 ms", style = CarType.TabularSmall.copy(fontSize = 9.5.sp, color = CarColors.TextSecondary))
                    }
                }
            }

            // 底部一行极简算法规格摘要
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "人声 ${config.vocalPercent}% · 环绕 ${config.surroundPercent}% · 天空 ${config.skyPercent}%",
                    style = CarType.TabularSmall.copy(color = CarColors.TextMuted, fontSize = 10.5.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "95 Hz LR4 · 45 ms",
                    style = CarType.TabularSmall.copy(color = CarColors.TextMuted, fontSize = 10.5.sp),
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 右栏旗舰单层发丝分隔四轨调音台（彻底消灭 4 张边框套娃卡片）。
 */
@Composable
private fun UnifiedSoundTuningConsoleCard(
    config: SpatialConfig,
    decision: ResolvedSpatialDecision,
    baseDecision: ResolvedSpatialDecision,
    activeProfile: SpatialProfile,
    isEngineActive: Boolean,
    isBypassAudition: Boolean,
    onSwitchProfile: (SpatialProfile) -> Unit,
    onUpdateConfig: ((SpatialConfig) -> SpatialConfig) -> Unit,
    onResetConfig: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val orderedProfiles = remember {
        listOf(SpatialProfile.STUDIO, SpatialProfile.CINEMA, SpatialProfile.DRIVER)
    }

    CockpitGlassPanel(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        containerColor = SpatialPalette.SurfacePanel,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 顶行：标题 + 状态 + 全部复位
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "声场精调",
                        color = CarColors.TextPrimary,
                        fontSize = 16.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.2).sp,
                    )
                    Text(
                        text = when {
                            isBypassAudition -> "原声直通对比中 · 切回 ${baseDecision.effectiveMode.shortLabel} 立即应用调音"
                            isEngineActive -> "实时作用于 ${decision.effectiveMode.label} · 45 ms 无爆音平滑过渡"
                            else -> "当前处于直通模式 · 可提前预设，开启 SAF / STFT 后生效"
                        },
                        color = if (isBypassAudition) SpatialPalette.AmberText else CarColors.TextMuted,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.width(10.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(CarColors.GlassFill)
                        .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(9.dp))
                        .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onResetConfig)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, tint = CarColors.TextSecondary, modifier = Modifier.size(14.dp))
                    Text("全部复位", color = CarColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                }
            }

            // 3 选 1 声学风格分段卡（与信号路由页视觉 100% 统一）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                orderedProfiles.forEach { profile ->
                    val selected = profile == activeProfile
                    val sub = when (profile) {
                        SpatialProfile.STUDIO -> "忠实母带"
                        SpatialProfile.CINEMA -> "穹顶环绕"
                        SpatialProfile.DRIVER -> "主驾对齐"
                    }
                    SelectableOptionTile(
                        title = profile.label,
                        subtitle = sub,
                        selected = selected,
                        enabled = true,
                        verifiedDot = false,
                        accent = if (profile == SpatialProfile.DRIVER) SpatialPalette.Amber else SpatialPalette.Emerald,
                        modifier = Modifier.weight(1f),
                        onClick = { onSwitchProfile(profile) },
                    )
                }
            }

            HorizontalDivider(color = CarColors.DividerFaint, thickness = 0.75.dp)

            // 4 轨胶囊属性滑块栈（改造自 admin-template 地图属性滑块，点击前面文字纯选中，滑轨区点拖 1:1 调节）
            var focusedTuningSlot by remember { mutableStateOf(-1) }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HairlineTuningRow(
                    title = "人声聚焦",
                    subtitle = "中置 FC 与 220 Hz–4.2 kHz 直达人声结像清晰度",
                    icon = Icons.Rounded.RecordVoiceOver,
                    valueText = "${config.vocalPercent}%",
                    value = config.vocalPercent.toFloat(),
                    defaultValue = 100f,
                    range = 50f..150f,
                    step = 5f,
                    dotStep = 10f,
                    focused = focusedTuningSlot == 0,
                    onFocus = { focusedTuningSlot = 0 },
                    minLabel = "50% 柔和",
                    midLabel = "100% 标准",
                    maxLabel = "150% 贴耳",
                    onChange = { v ->
                        val stepped = ((v / 5f).roundToInt() * 5).coerceIn(50, 150)
                        onUpdateConfig { it.copy(vocalPercent = stepped) }
                    },
                    onResetOne = { onUpdateConfig { it.copy(vocalPercent = 100) } },
                )

                HairlineTuningRow(
                    title = "声场宽度",
                    subtitle = "侧 / 后环绕漫反射包裹感与立体声自然展宽",
                    icon = Icons.Rounded.Hearing,
                    valueText = "${config.surroundPercent}%",
                    value = config.surroundPercent.toFloat(),
                    defaultValue = 100f,
                    range = 50f..150f,
                    step = 5f,
                    dotStep = 10f,
                    focused = focusedTuningSlot == 1,
                    onFocus = { focusedTuningSlot = 1 },
                    minLabel = "50% 紧凑",
                    midLabel = "100% 标准",
                    maxLabel = "150% 宽阔",
                    onChange = { v ->
                        val stepped = ((v / 5f).roundToInt() * 5).coerceIn(50, 150)
                        onUpdateConfig { it.copy(surroundPercent = stepped) }
                    },
                    onResetOne = { onUpdateConfig { it.copy(surroundPercent = 100) } },
                )

                HairlineTuningRow(
                    title = "天空空气感",
                    subtitle = "车顶天空声道（TSL/TSR · TFL~TBR）高频空间光晕",
                    icon = Icons.Rounded.AutoAwesome,
                    valueText = "${config.skyPercent}%",
                    value = config.skyPercent.toFloat(),
                    defaultValue = 100f,
                    range = 50f..150f,
                    step = 5f,
                    dotStep = 10f,
                    focused = focusedTuningSlot == 2,
                    onFocus = { focusedTuningSlot = 2 },
                    minLabel = "50% 沉稳",
                    midLabel = "100% 标准",
                    maxLabel = "150% 通透",
                    onChange = { v ->
                        val stepped = ((v / 5f).roundToInt() * 5).coerceIn(50, 150)
                        onUpdateConfig { it.copy(skyPercent = stepped) }
                    },
                    onResetOne = { onUpdateConfig { it.copy(skyPercent = 100) } },
                )

                HairlineTuningRow(
                    title = "低音下潜",
                    subtitle = "95 Hz LR4 独立 LFE 低音炮通道增益",
                    icon = Icons.Rounded.Equalizer,
                    valueText = "%+.1f dB".format(config.lfeBoostDb),
                    value = config.lfeBoostDb,
                    defaultValue = 0f,
                    range = -6f..6f,
                    step = 0.5f,
                    dotStep = 1.5f,
                    focused = focusedTuningSlot == 3,
                    onFocus = { focusedTuningSlot = 3 },
                    minLabel = "-6 dB 收敛",
                    midLabel = "0.0 dB 原声",
                    maxLabel = "+6 dB 澎湃",
                    onChange = { v ->
                        val stepped = (v * 2f).roundToInt() / 2f
                        onUpdateConfig { it.copy(lfeBoostDb = stepped.coerceIn(-6f, 6f)) }
                    },
                    onResetOne = { onUpdateConfig { it.copy(lfeBoostDb = 0f) } },
                )
            }
        }
    }
}

/**
 * 黑曜石胶囊属性滑块（移植并融合 admin-template `ParkingPropertySlider` / `EditorSliderRow` 精髓）：
 * - 恒定轨道坐标系：起止比例完全不随「归零」按钮显隐或数值变化而移动，彻底杜绝回到默认值时的坐标系震荡、闪烁与跳值；
 * - 分区智能手势：轻点左侧文字区或右侧读数区仅切换「选中态」绝不误改数值；轻点中间滑轨区即时定位；横向拖曳支持轨道内绝对跟手 + 文字区起手相对增量微调，且不抢占页面竖向滚动；
 * - 明确选中态视觉：选中时亮起纯白高对比描边 + 左侧精致纯白选中指示竖标 + 高亮粗体文字 + 柔亮填充，未选中保持沉静暗态。
 */
@Composable
internal fun CarPropertySlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    defaultValue: Float? = null,
    step: Float = 0f,
    minDelta: Float = 0f,
    dotStep: Float = 0f,
    icon: ImageVector? = null,
    liveDotColor: Color? = null,
    badgeText: String? = null,
    focused: Boolean = false,
    /** 为 true 时：未选中状态轻点滑块仅选中不改值；选中后再点击轨道区，或直接横向拖动才调整数值（防误触）。 */
    requireFocusToTap: Boolean = false,
    accent: Color = SpatialPalette.Emerald,
    height: Dp = 46.dp,
    resetLabel: String = "归零",
    onFocus: (() -> Unit)? = null,
    onDragFinished: (() -> Unit)? = null,
    onReset: (() -> Unit)? = null,
) {
    val view = LocalView.current
    val isLight = currentAppThemeSpec.isLight
    val span = (range.endInclusive - range.start).coerceAtLeast(1e-5f)
    val valueFraction = ((value - range.start) / span).coerceIn(0f, 1f)
    val defaultFraction = defaultValue?.let { ((it - range.start) / span).coerceIn(0f, 1f) }
    val isModified = defaultValue != null && abs(value - defaultValue) > 0.01f

    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var widthPx by remember { mutableFloatStateOf(0f) }
    // 记录横向拖拽起手模式：起手落在轨道区走绝对定位；起手落在文字/读数区走相对位移微调，绝不瞬间跳到极值
    var dragUseRelative by remember { mutableStateOf(false) }
    var dragAnchorFraction by remember { mutableFloatStateOf(valueFraction) }
    var dragAccumulatedDx by remember { mutableFloatStateOf(0f) }

    val latestOnChange by rememberUpdatedState(onChange)
    val latestOnFocus by rememberUpdatedState(onFocus)
    val latestOnDragFinished by rememberUpdatedState(onDragFinished)
    val latestFocused by rememberUpdatedState(focused)
    val latestRequireFocusToTap by rememberUpdatedState(requireFocusToTap)
    val latestValue by rememberUpdatedState(value)
    val latestValueFraction by rememberUpdatedState(valueFraction)
    val latestRange by rememberUpdatedState(range)
    val latestStep by rememberUpdatedState(step)

    val isInteracting = isPressed || isDragging
    val isActive = isInteracting || focused

    // 动画状态保留为 State 对象并延迟至 graphicsLayer / Canvas Draw 阶段读取，拖拽全程 0 文本子树重组
    val displayFractionState = animateFloatAsState(
        targetValue = valueFraction,
        animationSpec = if (isDragging) CarMotion.snappySpring() else CarMotion.enterTween(160),
        label = "propSliderFrac",
    )
    val containerScaleState = animateFloatAsState(
        targetValue = if (isInteracting) 1.012f else 1f,
        animationSpec = CarMotion.enterTween(140),
        label = "propSliderScale",
    )
    val thumbScaleYState = animateFloatAsState(
        targetValue = when {
            isDragging -> 1.56f
            focused -> 1.24f
            else -> 1f
        },
        animationSpec = CarMotion.enterTween(140),
        label = "propSliderThumbY",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            isLight && isInteracting -> accent.copy(alpha = 0.72f)
            isLight && focused -> accent.copy(alpha = 0.56f)
            isInteracting -> Color.White.copy(alpha = 0.64f)
            focused -> Color.White.copy(alpha = 0.50f)
            else -> SpatialPalette.Hairline
        },
        animationSpec = CarMotion.enterTween(150),
        label = "propSliderBorder",
    )
    val fillAlphaState = animateFloatAsState(
        targetValue = when {
            isLight && isInteracting -> 0.22f
            isLight && focused -> 0.17f
            isLight -> 0.12f
            isInteracting -> 0.25f
            focused -> 0.20f
            else -> 0.11f
        },
        animationSpec = CarMotion.enterTween(150),
        label = "propSliderFillAlpha",
    )
    val focusBarAlphaState = animateFloatAsState(
        targetValue = if (focused || isDragging) 1f else 0f,
        animationSpec = CarMotion.enterTween(150),
        label = "propSliderFocusBar",
    )

    val dotFractions = remember(range, dotStep) {
        if (dotStep <= 0f) {
            emptyList()
        } else {
            val count = ((range.endInclusive - range.start) / dotStep).roundToInt() + 1
            if (count in 2..25) {
                List(count) { idx -> (idx.toFloat() / (count - 1)).coerceIn(0f, 1f) }
            } else {
                emptyList()
            }
        }
    }

    val shape = RoundedCornerShape(11.dp)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val s = containerScaleState.value
                scaleX = s
                scaleY = s
            },
    ) {
        // 轨道活动区间仅取决于宽度、严格恒定（绝不随 isModified / 归零按钮显隐伸缩，从根源消灭震荡闪烁！）
        val isNarrow = maxWidth < 320.dp
        val trackStartFraction = if (isNarrow) 0.34f else 0.30f
        val trackEndFraction = if (isNarrow) 0.66f else 0.70f
        val latestStartFrac by rememberUpdatedState(trackStartFraction)
        val latestEndFrac by rememberUpdatedState(trackEndFraction)

        fun emitFraction(fracRaw: Float, fireHaptic: Boolean, useHysteresis: Boolean) {
            val frac = fracRaw.coerceIn(0f, 1f)
            val r = latestRange
            val rawVal = r.start + frac * (r.endInclusive - r.start)
            val s = latestStep
            val cur = latestValue
            if (s > 0f && useHysteresis) {
                // 触控微抖滞回死区：拖拽中仅当真实越过当前档位 ±0.62 步才跳档，手指停在边界微抖零跳值
                if (abs(rawVal - cur) < s * 0.62f) return
            }
            val quantized = if (s > 0f) {
                (r.start + ((rawVal - r.start) / s).roundToInt() * s).coerceIn(r.start, r.endInclusive)
            } else {
                rawVal.coerceIn(r.start, r.endInclusive)
            }
            val minEmitDelta = when {
                minDelta > 0f -> minDelta
                s > 0f -> s * 0.25f
                else -> 0.005f
            }
            if (abs(quantized - cur) >= minEmitDelta) {
                if (fireHaptic) {
                    runCatching { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                }
                latestOnChange(quantized)
            }
        }

        val containerBg = when {
            isLight && focused -> accent.copy(alpha = 0.06f)
            isLight -> SpatialPalette.SurfaceSegmentBg
            focused -> Color(0x660B0E16)
            else -> SpatialPalette.SurfaceSegmentBg
        }
        val fillTint = if (isLight) accent else Color.White
        val focusTint = if (isLight) accent else Color.White
        val thumbTint = if (isLight) {
            if (isActive) accent else Color(0xFF0F172A).copy(alpha = 0.52f)
        } else {
            Color.White.copy(alpha = if (isActive) 0.96f else 0.55f)
        }
        val activeTextColor = if (isLight) CarColors.TextPrimary else Color.White

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .clip(shape)
                .background(containerBg)
                .border(if (isActive) 1.15.dp else 0.75.dp, borderColor, shape)
                .onSizeChanged { widthPx = it.width.toFloat() }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            isPressed = true
                            tryAwaitRelease()
                            isPressed = false
                        },
                        onTap = { offset ->
                            val wasFocused = latestFocused
                            latestOnFocus?.invoke()
                            if (widthPx <= 1f) return@detectTapGestures
                            val padPx = 6.dp.toPx()
                            val startPx = widthPx * latestStartFrac
                            val endPx = widthPx * latestEndFrac
                            // 若开启防误触模式且此前未选中，则本次轻点仅完成「选中」，不直接跳改数值
                            val canApplyTap = !latestRequireFocusToTap || wasFocused
                            // 仅当点击落在中间滑轨区内且满足选中条件时才定位改值；否则仅触发「选中效果」
                            if (canApplyTap && offset.x in (startPx - padPx)..(endPx + padPx)) {
                                val frac = (offset.x - startPx) / (endPx - startPx).coerceAtLeast(1f)
                                emitFraction(frac, fireHaptic = true, useHysteresis = false)
                                latestOnDragFinished?.invoke()
                            } else {
                                runCatching { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                            }
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            latestOnFocus?.invoke()
                            if (widthPx <= 1f) return@detectHorizontalDragGestures
                            val padPx = 6.dp.toPx()
                            val startPx = widthPx * latestStartFrac
                            val endPx = widthPx * latestEndFrac
                            val inTrack = offset.x in (startPx - padPx)..(endPx + padPx)
                            dragUseRelative = !inTrack
                            dragAnchorFraction = latestValueFraction
                            dragAccumulatedDx = 0f
                            if (inTrack) {
                                val frac = (offset.x - startPx) / (endPx - startPx).coerceAtLeast(1f)
                                emitFraction(frac, fireHaptic = true, useHysteresis = false)
                            }
                        },
                        onDragEnd = {
                            isDragging = false
                            latestOnDragFinished?.invoke()
                        },
                        onDragCancel = {
                            isDragging = false
                            latestOnDragFinished?.invoke()
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            if (widthPx <= 1f) return@detectHorizontalDragGestures
                            val startPx = widthPx * latestStartFrac
                            val endPx = widthPx * latestEndFrac
                            val trackSpan = (endPx - startPx).coerceAtLeast(1f)
                            if (dragUseRelative) {
                                dragAccumulatedDx += dragAmount
                                emitFraction(dragAnchorFraction + dragAccumulatedDx / trackSpan, fireHaptic = true, useHysteresis = true)
                            } else {
                                val frac = (change.position.x - startPx) / trackSpan
                                emitFraction(frac, fireHaptic = true, useHysteresis = true)
                            }
                        },
                    )
                },
        ) {
            // 底层单次 Canvas：滑行填充条 + 离散刻度微点 + 竖胶囊拇指 + 左侧选中指示条
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                if (w <= 1f || h <= 1f) return@Canvas

                val startX = w * trackStartFraction
                val endX = w * trackEndFraction
                val thumbX = startX + displayFractionState.value * (endX - startX)
                val capRadius = 9.dp.toPx()
                val thumbInset = 7.dp.toPx()
                val fillRight = (thumbX + thumbInset).coerceIn(capRadius, w)

                // 1. 左侧滑动填充条（带圆润右端）
                drawRoundRect(
                    color = fillTint.copy(alpha = fillAlphaState.value),
                    topLeft = Offset(0f, 0f),
                    size = Size(fillRight, h),
                    cornerRadius = CornerRadius(capRadius, capRadius),
                )

                // 2. 选中态左侧精致指示竖标（一眼分辨当前选中的滑块/引擎）
                val curFocusBarAlpha = focusBarAlphaState.value
                if (curFocusBarAlpha > 0.01f) {
                    val barW = 3.dp.toPx()
                    val barH = h * 0.44f
                    drawRoundRect(
                        color = focusTint.copy(alpha = 0.92f * curFocusBarAlpha),
                        topLeft = Offset(3.5.dp.toPx(), (h - barH) * 0.5f),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f),
                    )
                }

                // 3. 离散刻度微点（拇指正下方淡出，已扫过微亮，未扫过极淡）
                val dotRadius = 1.4.dp.toPx()
                val hideThresholdPx = 7.dp.toPx()
                dotFractions.forEach { df ->
                    val dx = startX + df * (endX - startX)
                    val dist = abs(dx - thumbX)
                    if (dist > hideThresholdPx) {
                        val behind = dx < thumbX
                        val isDefDot = defaultFraction != null && abs(df - defaultFraction) < 0.02f
                        val dotColor = if (isLight) {
                            when {
                                isDefDot -> accent.copy(alpha = if (behind) 0.78f else 0.52f)
                                behind -> accent.copy(alpha = if (isActive) 0.58f else 0.36f)
                                else -> Color(0xFF0F172A).copy(alpha = 0.20f)
                            }
                        } else {
                            when {
                                isDefDot -> Color.White.copy(alpha = if (behind) 0.72f else 0.42f)
                                behind -> Color.White.copy(alpha = if (isActive) 0.62f else 0.34f)
                                else -> Color.White.copy(alpha = 0.16f)
                            }
                        }
                        drawCircle(
                            color = dotColor,
                            radius = if (isDefDot) 1.9.dp.toPx() else dotRadius,
                            center = Offset(dx, h * 0.5f),
                        )
                    }
                }
                if (dotFractions.isEmpty() && defaultFraction != null) {
                    val defX = startX + defaultFraction * (endX - startX)
                    if (abs(defX - thumbX) > hideThresholdPx) {
                        drawCircle(
                            color = if (isLight) accent.copy(alpha = 0.52f) else Color.White.copy(alpha = 0.42f),
                            radius = 1.9.dp.toPx(),
                            center = Offset(defX, h * 0.5f),
                        )
                    }
                }

                // 4. 嵌入式竖向细胶囊拇指（按压/拖拽纵向弹伸并点亮高对比色）
                val thumbW = 3.dp.toPx()
                val thumbH = 14.dp.toPx() * thumbScaleYState.value
                drawRoundRect(
                    color = thumbTint,
                    topLeft = Offset(thumbX - thumbW * 0.5f, (h - thumbH) * 0.5f),
                    size = Size(thumbW, thumbH),
                    cornerRadius = CornerRadius(thumbW * 0.5f, thumbW * 0.5f),
                )
            }

            // 左侧属性名称（点此区域仅选中该滑块，呈现清晰高亮选中态）
            Row(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.5.dp),
            ) {
                if (liveDotColor != null) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(liveDotColor),
                    )
                } else if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isActive) (if (isLight) accent else Color.White) else CarColors.TextMuted,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Text(
                    text = label,
                    color = if (isActive) activeTextColor else CarColors.TextSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!badgeText.isNullOrBlank() && !isNarrow) {
                    Text(
                        text = badgeText,
                        color = liveDotColor ?: accent,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background((liveDotColor ?: accent).copy(alpha = 0.16f))
                            .padding(horizontal = 5.dp, vertical = 1.5.dp),
                    )
                }
            }

            // 右侧等宽数值读数 + 独立可点「归零」（轨道右侧已恒定预留位置，显隐绝不影响滑轨坐标）
            Row(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isModified && onReset != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isLight) Color(0xFF0F172A).copy(alpha = 0.08f) else Color.White.copy(alpha = 0.12f))
                            .pointerInput(onReset) {
                                detectTapGestures(onTap = {
                                    runCatching { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                                    latestOnFocus?.invoke()
                                    onReset()
                                })
                            }
                            .padding(horizontal = 6.dp, vertical = 2.5.dp),
                    ) {
                        Text(
                            text = resetLabel,
                            color = CarColors.TextPrimary.copy(alpha = 0.85f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                Text(
                    text = valueText,
                    style = CarType.TabularSmall.copy(
                        color = when {
                            isModified -> accent
                            isActive -> activeTextColor
                            else -> CarColors.TextSecondary
                        },
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun HairlineTuningRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    valueText: String,
    value: Float,
    defaultValue: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    dotStep: Float,
    focused: Boolean,
    onFocus: () -> Unit,
    minLabel: String,
    midLabel: String,
    maxLabel: String,
    onChange: (Float) -> Unit,
    onResetOne: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        CarPropertySlider(
            label = title,
            valueText = valueText,
            value = value,
            defaultValue = defaultValue,
            range = range,
            step = step,
            dotStep = dotStep,
            icon = icon,
            focused = focused,
            accent = SpatialPalette.Emerald,
            height = 46.dp,
            onFocus = onFocus,
            onChange = onChange,
            onReset = onResetOne,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = subtitle,
                color = CarColors.TextMuted,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "$minLabel · $midLabel · $maxLabel",
                style = CarType.TabularSmall.copy(fontSize = 9.5.sp, color = CarColors.TextMuted.copy(alpha = 0.78f)),
                maxLines = 1,
            )
        }
    }
}

/**
 * 供播放器快捷弹窗复用的四维调音胶囊行（同步换装黑曜石胶囊属性滑块）。
 */
@Composable
internal fun TuningSliderCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    valueText: String,
    value: Float,
    defaultValue: Float,
    range: ClosedFloatingPointRange<Float>,
    minLabel: String,
    midLabel: String,
    maxLabel: String,
    onChange: (Float) -> Unit,
    onResetOne: () -> Unit,
    focused: Boolean = false,
    onFocus: (() -> Unit)? = null,
) {
    val span = range.endInclusive - range.start
    val inferredStep = if (span <= 20f) 0.5f else 5f
    val inferredDotStep = if (span <= 20f) 1.5f else 10f
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        CarPropertySlider(
            label = title,
            valueText = valueText,
            value = value,
            defaultValue = defaultValue,
            range = range,
            step = inferredStep,
            dotStep = inferredDotStep,
            icon = icon,
            focused = focused,
            accent = accent,
            height = 42.dp,
            onFocus = onFocus,
            onChange = onChange,
            onReset = onResetOne,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 3.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = subtitle,
                color = CarColors.TextMuted,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "$minLabel / $midLabel / $maxLabel",
                style = CarType.TabularSmall.copy(fontSize = 9.5.sp, color = CarColors.TextMuted.copy(alpha = 0.78f)),
                maxLines = 1,
            )
        }
    }
}

/**
 * 全景声输出音量对齐组件（整页与快捷弹窗共用）：
 * - 双引擎直出并排：直接展示「开源 SAF」与「Kotlin STFT」两条独立胶囊属性滑块，一眼明晰两套引擎各自独立标定；
 * - 拖动或轻点哪条滑块，即自动成为当前焦点微调对象，底部 ±0.5 dB 与 6 档快捷衰减实时联动该引擎；
 * - 顶栏常驻一键「对比原声响度」（临时真实原声 A/B 试听）与两者数值不同时的「同步一致」。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OutputGainAlignmentCard(
    config: SpatialConfig,
    baseDecision: ResolvedSpatialDecision,
    isBaseEngineActive: Boolean,
    isBypassAudition: Boolean,
    onUpdateConfig: ((SpatialConfig) -> SpatialConfig) -> Unit,
    onSetBypassAudition: (Boolean) -> Unit,
    onNotifyToast: (String) -> Unit,
) {
    val activeEngine = if (baseDecision.effectiveMode == SpatialSchemeMode.STFT_KOTLIN) {
        SpatialEngineType.STFT_KOTLIN
    } else {
        SpatialEngineType.SAF_NATIVE
    }
    var focusedEngine by remember { mutableStateOf(activeEngine) }
    LaunchedEffect(baseDecision.effectiveMode) {
        if (baseDecision.effectiveMode == SpatialSchemeMode.SAF_NATIVE) {
            focusedEngine = SpatialEngineType.SAF_NATIVE
        } else if (baseDecision.effectiveMode == SpatialSchemeMode.STFT_KOTLIN) {
            focusedEngine = SpatialEngineType.STFT_KOTLIN
        }
    }

    val isSafLive = isBaseEngineActive && !isBypassAudition && activeEngine == SpatialEngineType.SAF_NATIVE
    val isStftLive = isBaseEngineActive && !isBypassAudition && activeEngine == SpatialEngineType.STFT_KOTLIN
    val focusedGainDb = config.outputGainDbFor(focusedEngine)
    val focusedLinearPct = (10.0.pow(focusedGainDb / 20.0) * 100.0).roundToInt()
    val enginesDiffer = abs(config.safOutputGainDb - config.stftOutputGainDb) > 0.05f
    val quickPresets = remember { listOf(0f, -3f, -6f, -9f, -12f, -15f) }
    val gainRange = SpatialConfig.MIN_OUTPUT_GAIN_DB..SpatialConfig.MAX_OUTPUT_GAIN_DB

    val applyEngineGainDb: (SpatialEngineType, Float) -> Unit = { target, raw ->
        val stepped = ((raw * 2f).roundToInt() / 2f).coerceIn(
            SpatialConfig.MIN_OUTPUT_GAIN_DB,
            SpatialConfig.MAX_OUTPUT_GAIN_DB,
        )
        if (abs(stepped - config.outputGainDbFor(target)) >= 0.01f) {
            onUpdateConfig { cfg ->
                if (target == SpatialEngineType.SAF_NATIVE) {
                    cfg.copy(safOutputGainDb = stepped)
                } else {
                    cfg.copy(stftOutputGainDb = stepped)
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (isBypassAudition) SpatialPalette.Amber.copy(alpha = 0.07f) else SpatialPalette.SurfaceNode)
            .border(
                0.75.dp,
                if (isBypassAudition) SpatialPalette.Amber.copy(alpha = 0.42f) else SpatialPalette.Hairline,
                RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶行：标题说明 + 对比原声响度 + 同步一致
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val stackHeader = maxWidth < 360.dp
            val titleBlock: @Composable (Modifier) -> Unit = { mod ->
                Row(
                    modifier = mod,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = null,
                        tint = CarColors.TextSecondary,
                        modifier = Modifier.size(17.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "输出音量对齐",
                            color = CarColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        Text(
                            text = "SAF 与 STFT 独立补偿 · 点左侧名称选中，拖滑轨调响度",
                            color = CarColors.TextMuted,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            val actionButtons: @Composable () -> Unit = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isBaseEngineActive || isBypassAudition) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isBypassAudition) SpatialPalette.Amber.copy(alpha = 0.22f) else CarColors.GlassFill)
                                .border(
                                    0.75.dp,
                                    if (isBypassAudition) SpatialPalette.Amber.copy(alpha = 0.55f) else SpatialPalette.Hairline,
                                    RoundedCornerShape(8.dp),
                                )
                                .tactileClickable(pressedScale = 0.95f, haptic = true) {
                                    onSetBypassAudition(!isBypassAudition)
                                }
                                .padding(horizontal = 9.dp, vertical = 5.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.CompareArrows,
                                contentDescription = null,
                                tint = if (isBypassAudition) SpatialPalette.AmberText else CarColors.TextPrimary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = if (isBypassAudition) "正听原声 · 切回" else "对比原声",
                                color = if (isBypassAudition) SpatialPalette.AmberText else CarColors.TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }

                    // 固定占位与最小宽渲染（数值一致时柔灰禁用，绝不引起顶行折行或横跳）
                    Row(
                        modifier = Modifier
                            .widthIn(min = 76.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (enginesDiffer) CarColors.GlassFill else Color.Transparent)
                            .border(
                                0.75.dp,
                                if (enginesDiffer) SpatialPalette.Hairline else Color.White.copy(alpha = 0.06f),
                                RoundedCornerShape(8.dp),
                            )
                            .tactileClickable(enabled = enginesDiffer, pressedScale = 0.95f, haptic = true) {
                                onUpdateConfig { cfg ->
                                    cfg.copy(safOutputGainDb = focusedGainDb, stftOutputGainDb = focusedGainDb)
                                }
                                onNotifyToast("已将 %+.1f dB 同步至 SAF 与 STFT".format(focusedGainDb))
                            }
                            .padding(horizontal = 8.dp, vertical = 5.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    ) {
                        Icon(
                            Icons.Rounded.Sync,
                            contentDescription = null,
                            tint = if (enginesDiffer) CarColors.TextSecondary else CarColors.TextMuted.copy(alpha = 0.45f),
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = if (enginesDiffer) "同步一致" else "已一致",
                            color = if (enginesDiffer) CarColors.TextSecondary else CarColors.TextMuted.copy(alpha = 0.45f),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }

            if (stackHeader) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    titleBlock(Modifier.fillMaxWidth())
                    actionButtons()
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    titleBlock(Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    actionButtons()
                }
            }
        }

        // 双引擎独立胶囊滑块栈：开源 SAF + Kotlin STFT 一目了然、直拖即调
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            CarPropertySlider(
                label = "开源 SAF",
                valueText = "%+.1f dB".format(config.safOutputGainDb),
                value = config.safOutputGainDb,
                defaultValue = SpatialConfig.DEFAULT_SAF_OUTPUT_GAIN_DB,
                range = gainRange,
                step = 0.5f,
                dotStep = 3f,
                liveDotColor = if (isSafLive) SpatialPalette.Emerald else null,
                badgeText = if (isSafLive) "生效中" else null,
                focused = focusedEngine == SpatialEngineType.SAF_NATIVE,
                accent = SpatialPalette.Emerald,
                height = 46.dp,
                onFocus = { focusedEngine = SpatialEngineType.SAF_NATIVE },
                onChange = { v ->
                    focusedEngine = SpatialEngineType.SAF_NATIVE
                    applyEngineGainDb(SpatialEngineType.SAF_NATIVE, v)
                },
                onReset = {
                    focusedEngine = SpatialEngineType.SAF_NATIVE
                    applyEngineGainDb(SpatialEngineType.SAF_NATIVE, SpatialConfig.DEFAULT_SAF_OUTPUT_GAIN_DB)
                },
            )

            CarPropertySlider(
                label = "Kotlin STFT",
                valueText = "%+.1f dB".format(config.stftOutputGainDb),
                value = config.stftOutputGainDb,
                defaultValue = SpatialConfig.DEFAULT_STFT_OUTPUT_GAIN_DB,
                range = gainRange,
                step = 0.5f,
                dotStep = 3f,
                liveDotColor = if (isStftLive) SpatialPalette.Emerald else null,
                badgeText = if (isStftLive) "生效中" else null,
                focused = focusedEngine == SpatialEngineType.STFT_KOTLIN,
                accent = SpatialPalette.Emerald,
                height = 46.dp,
                onFocus = { focusedEngine = SpatialEngineType.STFT_KOTLIN },
                onChange = { v ->
                    focusedEngine = SpatialEngineType.STFT_KOTLIN
                    applyEngineGainDb(SpatialEngineType.STFT_KOTLIN, v)
                },
                onReset = {
                    focusedEngine = SpatialEngineType.STFT_KOTLIN
                    applyEngineGainDb(SpatialEngineType.STFT_KOTLIN, SpatialConfig.DEFAULT_STFT_OUTPUT_GAIN_DB)
                },
            )
        }

        // 底部精准微调区（明确标明当前焦点引擎 + ±0.5 dB 步进 + 6 档快捷衰减）
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "快捷精调 · ${if (focusedEngine == SpatialEngineType.SAF_NATIVE) "开源 SAF" else "Kotlin STFT"}（幅值 ${focusedLinearPct}%）",
                    style = CarType.TabularSmall.copy(color = CarColors.TextSecondary, fontSize = 11.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    GainStepButton(
                        icon = Icons.Rounded.Remove,
                        contentDescription = "减小 0.5 dB",
                        enabled = focusedGainDb > SpatialConfig.MIN_OUTPUT_GAIN_DB + 0.01f,
                        onClick = { applyEngineGainDb(focusedEngine, focusedGainDb - 0.5f) },
                    )
                    GainStepButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = "增大 0.5 dB",
                        enabled = focusedGainDb < SpatialConfig.MAX_OUTPUT_GAIN_DB - 0.01f,
                        onClick = { applyEngineGainDb(focusedEngine, focusedGainDb + 0.5f) },
                    )
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val cols = if (maxWidth < 380.dp) 3 else 6
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    quickPresets.chunked(cols).forEach { rowPresets ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            rowPresets.forEach { presetDb ->
                                val hit = abs(focusedGainDb - presetDb) < 0.05f
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (hit) SpatialPalette.ActiveSolidBg else SpatialPalette.SurfaceSegmentBg)
                                        .border(
                                            0.75.dp,
                                            if (hit) Color.Transparent else SpatialPalette.Hairline,
                                            RoundedCornerShape(8.dp),
                                        )
                                        .tactileClickable(pressedScale = 0.95f, haptic = true) {
                                            applyEngineGainDb(focusedEngine, presetDb)
                                        }
                                        .padding(vertical = if (cols == 3) 6.5.dp else 5.5.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (presetDb == 0f) "0 dB" else "${presetDb.toInt()} dB",
                                        style = CarType.TabularSmall.copy(
                                            color = if (hit) SpatialPalette.ActiveSolidFg else CarColors.TextSecondary,
                                            fontSize = 10.5.sp,
                                            fontWeight = if (hit) FontWeight.Bold else FontWeight.Medium,
                                        ),
                                        maxLines = 1,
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

@Composable
private fun GainStepButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(width = 34.dp, height = 26.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(SpatialPalette.SurfaceSegmentBg)
            .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(7.dp))
            .tactileClickable(enabled = enabled, pressedScale = 0.92f, haptic = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) CarColors.TextPrimary else CarColors.TextMuted.copy(alpha = 0.35f),
            modifier = Modifier.size(15.dp),
        )
    }
}

/* ==================== TAB 3: 座舱点测（精雕暗玻璃车舱图 + 发丝规格表硬件档案） ==================== */

@Composable
private fun CabinSpeakerTestView(
    capability: SpatialCapabilityReport,
    playback: PlaybackUiState,
    ui: CarUiState,
    onRefreshProbe: () -> Unit,
    onOpenVehiclePicker: () -> Unit,
    onNotifyToast: (String) -> Unit,
    onSelectTestLayout: (SpatialLayout) -> Unit,
    onTestSpeaker: (SpatialLayout, Int) -> Unit,
    onToggleSweep: (SpatialLayout) -> Unit,
    statusHeader: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scroll = rememberScrollState()
    val testLayout = ui.selectedSpeakerTestLayout

    val copyDiagnostics: () -> Unit = {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("qqmusic-car-audio-diag", capability.diagnosticReportJson))
        onNotifyToast("已复制实车音频总线诊断 JSON")
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val wide = maxWidth >= 780.dp
        if (wide) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                statusHeader()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    CabinSpeakerMapDeck(
                        testLayout = testLayout,
                        capability = capability,
                        ui = ui,
                        onSelectTestLayout = onSelectTestLayout,
                        onTestSpeaker = onTestSpeaker,
                        onToggleSweep = onToggleSweep,
                        modifier = Modifier
                            .weight(0.52f)
                            .height(472.dp),
                    )

                    VehicleHardwareDiagnosticsCard(
                        capability = capability,
                        playback = playback,
                        onOpenVehiclePicker = onOpenVehiclePicker,
                        onRefreshProbe = onRefreshProbe,
                        onCopyDiagnostics = copyDiagnostics,
                        modifier = Modifier.weight(0.48f),
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(bottom = 122.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                statusHeader()

                CabinSpeakerMapDeck(
                    testLayout = testLayout,
                    capability = capability,
                    ui = ui,
                    onSelectTestLayout = onSelectTestLayout,
                    onTestSpeaker = onTestSpeaker,
                    onToggleSweep = onToggleSweep,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(396.dp),
                )

                VehicleHardwareDiagnosticsCard(
                    capability = capability,
                    playback = playback,
                    onOpenVehiclePicker = onOpenVehiclePicker,
                    onRefreshProbe = onRefreshProbe,
                    onCopyDiagnostics = copyDiagnostics,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CabinSpeakerMapDeck(
    testLayout: SpatialLayout,
    capability: SpatialCapabilityReport,
    ui: CarUiState,
    onSelectTestLayout: (SpatialLayout) -> Unit,
    onTestSpeaker: (SpatialLayout, Int) -> Unit,
    onToggleSweep: (SpatialLayout) -> Unit,
    modifier: Modifier = Modifier,
) {
    val testLayouts = remember {
        listOf(
            SpatialLayout.STEREO_SPATIAL,
            SpatialLayout.SURROUND_5_1,
            SpatialLayout.SURROUND_5_1_2,
            SpatialLayout.SURROUND_5_1_4,
            SpatialLayout.SURROUND_7_1,
            SpatialLayout.SURROUND_7_1_2,
            SpatialLayout.SURROUND_7_1_4,
        )
    }
    val layoutSupported = testLayout in capability.supportedLayouts

    CockpitGlassPanel(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        containerColor = SpatialPalette.SurfacePanel,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            val layoutSelector: @Composable () -> Unit = {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SpatialPalette.SurfaceSegmentBg,
                    border = BorderStroke(0.75.dp, SpatialPalette.Hairline),
                ) {
                    FlowRow(
                        modifier = Modifier.padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        testLayouts.forEach { l ->
                            val sel = l == testLayout
                            val supported = l in capability.supportedLayouts
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (sel) SpatialPalette.ActiveSolidBg else Color.Transparent)
                                    .tactileClickable(pressedScale = 0.95f, haptic = true) { onSelectTestLayout(l) }
                                    .padding(horizontal = 7.5.dp, vertical = 5.5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.5.dp),
                            ) {
                                if (supported) {
                                    Box(
                                        modifier = Modifier
                                            .size(4.5.dp)
                                            .clip(CircleShape)
                                            .background(if (sel) Color(0xFF0E9F4E) else SpatialPalette.Emerald),
                                    )
                                }
                                Text(
                                    text = if (l == SpatialLayout.STEREO_SPATIAL) "2.0" else l.shortLabel,
                                    style = CarType.TabularSmall.copy(
                                        color = if (sel) SpatialPalette.ActiveSolidFg else CarColors.TextSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            val sweepButton: @Composable (Modifier) -> Unit = { btnMod ->
                val sweeping = ui.isSweepingSpeakers
                Row(
                    modifier = btnMod
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (sweeping) CarColors.StatusFail else SpatialPalette.ActiveSolidBg)
                        .tactileClickable(pressedScale = 0.95f, haptic = true) { onToggleSweep(testLayout) }
                        .padding(horizontal = 13.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                ) {
                    Icon(
                        imageVector = if (sweeping) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = if (sweeping) Color.White else SpatialPalette.ActiveSolidFg,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (sweeping) "停止轮巡" else "全车轮巡",
                        color = if (sweeping) Color.White else SpatialPalette.ActiveSolidFg,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                if (maxWidth < 500.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        layoutSelector()
                        sweepButton(Modifier.fillMaxWidth())
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(modifier = Modifier.weight(1f)) { layoutSelector() }
                        sweepButton(Modifier)
                    }
                }
            }

            // 精雕暗玻璃车舱扬声器俯视图
            CabinTopDownSpeakerMap(
                layout = testLayout,
                activeSpeaker = ui.activeTestingSpeaker,
                onTestSpeaker = { idx -> onTestSpeaker(testLayout, idx) },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )

            // 底部极简点测反馈文字
            val statusText = ui.speakerTestStatus.ifBlank {
                val maskHex = "0x${testLayout.channelMask.toString(16).uppercase()}"
                val capNote = if (layoutSupported) "本机已验证支持" else "超出本机实测上限 ${capability.maxDiscreteLayout.shortLabel}"
                "点选任意扬声器发声 · ${testLayout.label} ($maskHex · $capNote)"
            }
            val isErr = ui.speakerTestStatus.contains("失败") || ui.speakerTestStatus.contains("中断")
            val isWarn = ui.speakerTestStatus.contains("⚠") || (!layoutSupported && ui.speakerTestStatus.isBlank())
            Text(
                text = statusText,
                style = CarType.TabularSmall.copy(
                    color = when {
                        isErr -> CarColors.StatusFail
                        isWarn -> SpatialPalette.AmberText
                        ui.speakerTestStatus.isNotBlank() -> SpatialPalette.Emerald
                        else -> CarColors.TextMuted
                    },
                    fontSize = 11.5.sp,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 高定极简俯视车舱点测图：
 * - 复用真实透明底 SUV 俯视透视座舱图 `R.drawable.bg_cabin_topdown` 替代手绘车框；
 * - 扬声器节点默认采用精致磨砂暗玻璃微卡（4.5dp 语义色点标识地面/天空/低音），
 *   发声点测时节点高亮纯白并向座舱中心绘制定向声波弧线（0 永动动画）。
 */
@Composable
private fun CabinTopDownSpeakerMap(
    layout: SpatialLayout,
    activeSpeaker: SpatialSpeaker?,
    onTestSpeaker: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    fun speakerCoord(s: SpatialSpeaker): Pair<Float, Float> = when (s) {
        SpatialSpeaker.FL -> 0.14f to 0.17f
        SpatialSpeaker.FC -> 0.50f to 0.10f
        SpatialSpeaker.FR -> 0.86f to 0.17f
        SpatialSpeaker.TFL -> 0.34f to 0.36f
        SpatialSpeaker.TFR -> 0.66f to 0.36f
        SpatialSpeaker.TSL -> 0.34f to 0.45f
        SpatialSpeaker.TSR -> 0.66f to 0.45f
        SpatialSpeaker.SL -> 0.10f to 0.52f
        SpatialSpeaker.SR -> 0.90f to 0.52f
        SpatialSpeaker.TBL -> 0.34f to 0.67f
        SpatialSpeaker.TBR -> 0.66f to 0.67f
        SpatialSpeaker.BL -> 0.15f to 0.82f
        SpatialSpeaker.BR -> 0.85f to 0.82f
        SpatialSpeaker.LFE -> 0.50f to 0.85f
    }

    BoxWithConstraints(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(SpatialPalette.SurfaceSegmentBg)
            .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(14.dp)),
    ) {
        val boxW = maxWidth
        val boxH = maxHeight

        // 真实透视座舱底图（底部预留图例栏，居中自适应）
        Image(
            painter = painterResource(id = R.drawable.bg_cabin_topdown),
            contentDescription = "座舱俯视点测图",
            contentScale = ContentScale.Fit,
            alpha = 0.84f,
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 28.dp),
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.48f

            // 发声定向声波弧线（仅点测发声时绘制，静止零负载）
            if (activeSpeaker != null) {
                val (nx, ny) = speakerCoord(activeSpeaker)
                val spPt = Offset(size.width * nx, size.height * ny)
                val waveColor = when {
                    activeSpeaker.elevationDeg > 0f -> SpatialPalette.Sky
                    activeSpeaker.isLfe -> SpatialPalette.Amber
                    else -> SpatialPalette.Emerald
                }
                drawLine(
                    brush = Brush.linearGradient(
                        colors = listOf(waveColor.copy(alpha = 0.88f), waveColor.copy(alpha = 0.08f)),
                        start = spPt,
                        end = Offset(cx, cy),
                    ),
                    start = spPt,
                    end = Offset(cx, cy),
                    strokeWidth = 1.9.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                val angleDeg = Math.toDegrees(atan2(cy - spPt.y, cx - spPt.x).toDouble()).toFloat()
                val spreadDeg = Math.toDegrees(0.55).toFloat()
                val waveStroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                val waveRadii = floatArrayOf(28.dp.toPx(), 44.dp.toPx(), 60.dp.toPx())
                for (idx in waveRadii.indices) {
                    val r = waveRadii[idx]
                    val alpha = 0.58f - idx * 0.16f
                    drawArc(
                        color = waveColor.copy(alpha = alpha),
                        startAngle = angleDeg - spreadDeg,
                        sweepAngle = spreadDeg * 2f,
                        useCenter = false,
                        topLeft = Offset(spPt.x - r, spPt.y - r),
                        size = Size(r * 2f, r * 2f),
                        style = waveStroke,
                    )
                }
            }
        }

        // 底部克制图例与车头朝向
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CompactLegendDot("地面", SpatialPalette.Emerald)
                CompactLegendDot("天空", SpatialPalette.Sky)
                CompactLegendDot("低音炮", SpatialPalette.Amber)
            }
            Text("车头 ↑", color = CarColors.TextMuted, fontSize = 10.sp)
        }

        val isNarrowMap = boxW < 360.dp
        val nodeW: Dp = when {
            boxW >= 460.dp -> 74.dp
            boxW >= 360.dp -> 64.dp
            else -> 54.dp
        }
        val nodeH: Dp = if (isNarrowMap) 38.dp else 42.dp

        layout.speakers.forEachIndexed { idx, speaker ->
            val (nx, ny) = speakerCoord(speaker)
            val isActive = activeSpeaker == speaker
            val spDot = when {
                speaker.elevationDeg > 0f -> SpatialPalette.Sky
                speaker.isLfe -> SpatialPalette.Amber
                else -> SpatialPalette.Emerald
            }
            val xOff = (boxW * nx - nodeW / 2).coerceIn(4.dp, boxW - nodeW - 4.dp)
            val yOff = (boxH * ny - nodeH / 2).coerceIn(4.dp, boxH - nodeH - 24.dp)

            Surface(
                modifier = Modifier
                    .offset(x = xOff, y = yOff)
                    .size(width = nodeW, height = nodeH)
                    .tactileClickable(pressedScale = 0.92f, haptic = true) { onTestSpeaker(idx) },
                shape = RoundedCornerShape(if (isNarrowMap) 8.dp else 10.dp),
                color = if (isActive) SpatialPalette.ActiveSolidBg else Color(0xE8161922),
                border = BorderStroke(
                    width = if (isActive) 1.5.dp else 0.75.dp,
                    color = if (isActive) spDot else SpatialPalette.Hairline,
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = if (isNarrowMap) 2.dp else 4.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        if (isActive && !isNarrowMap) {
                            Icon(
                                Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = SpatialPalette.ActiveSolidFg,
                                modifier = Modifier.size(11.5.dp),
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(4.5.dp)
                                    .clip(CircleShape)
                                    .background(spDot),
                            )
                        }
                        Text(
                            text = if (isNarrowMap) speaker.code else "%02d·%s".format(idx + 1, speaker.code),
                            style = CarType.TabularSmall.copy(
                                color = if (isActive) SpatialPalette.ActiveSolidFg else CarColors.TextPrimary,
                                fontSize = if (isNarrowMap) 10.sp else 11.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = speaker.label,
                        color = if (isActive) SpatialPalette.ActiveSolidFg.copy(alpha = 0.72f) else CarColors.TextMuted,
                        fontSize = if (isNarrowMap) 8.5.sp else 9.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactLegendDot(text: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(text = text, color = CarColors.TextMuted, fontSize = 10.sp)
    }
}

/**
 * 右侧车型档案与硬件总线诊断卡（发丝分隔规格表 + 可折叠完整输出端点列表，告别厚灰盒套娃）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VehicleHardwareDiagnosticsCard(
    capability: SpatialCapabilityReport,
    playback: PlaybackUiState,
    onOpenVehiclePicker: () -> Unit,
    onRefreshProbe: () -> Unit,
    onCopyDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var endpointsExpanded by remember { mutableStateOf(false) }
    val hasBus = capability.preferredSpatialBusAddress.isNotBlank()
    val encText = if (capability.preferredBusEncoding == AudioFormat.ENCODING_PCM_FLOAT) "PCM_FLOAT" else "PCM_16"
    val srText = formatSampleRatesShort(capability.preferredBusSampleRates)
    val masksText = if (capability.preferredBusReportedMasks.isNotEmpty()) {
        capability.preferredBusReportedMasks.take(3).joinToString(" / ") { "0x${it.toString(16).uppercase()}" }
    } else {
        "按系统默认"
    }

    CockpitGlassPanel(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        containerColor = SpatialPalette.SurfacePanel,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. 车型档案头 + 轻玻璃操作组
            val identityBlock: @Composable (Modifier) -> Unit = { idMod ->
                Column(modifier = idMod, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(
                            text = capability.effectiveVehicle.title,
                            color = CarColors.TextPrimary,
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        val isManual = capability.isManualVehicleOverride
                        Text(
                            text = when {
                                isManual -> "手动指定"
                                capability.detectedVehicleId.isNotBlank() -> "指纹识别"
                                else -> "自动探测"
                            },
                            color = if (isManual) SpatialPalette.AmberText else SpatialPalette.Emerald,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background((if (isManual) SpatialPalette.Amber else SpatialPalette.Emerald).copy(alpha = 0.14f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = buildString {
                            capability.effectiveVehicle.speakerCount?.let { append("${it} 扬声器 · ") }
                            append(capability.deviceModel)
                        },
                        color = CarColors.TextMuted,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            val actionGroup: @Composable () -> Unit = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    SubtleActionChip(label = "切换车型", onClick = onOpenVehiclePicker)
                    SubtleActionChip(label = "JSON", icon = Icons.Rounded.ContentCopy, onClick = onCopyDiagnostics)
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CarColors.GlassFill)
                            .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(8.dp))
                            .tactileClickable(pressedScale = 0.92f, haptic = true, onClick = onRefreshProbe),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = CarColors.TextSecondary, modifier = Modifier.size(15.dp))
                    }
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                if (maxWidth < 430.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        identityBlock(Modifier.fillMaxWidth())
                        actionGroup()
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        identityBlock(Modifier.weight(1f))
                        Spacer(Modifier.width(10.dp))
                        actionGroup()
                    }
                }
            }

            if (capability.vehicleMismatchWarning.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SpatialPalette.Amber.copy(alpha = 0.10f))
                        .border(0.75.dp, SpatialPalette.Amber.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = SpatialPalette.Amber, modifier = Modifier.size(14.dp))
                    Text(
                        text = capability.vehicleMismatchWarning,
                        color = SpatialPalette.AmberSoftText,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                }
            }

            HorizontalDivider(color = CarColors.DividerFaint, thickness = 0.75.dp)

            // 2. 极简发丝分隔 2×3 硬件规格表（零灰盒套娃，Apple 官网规格表既视感）
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HardwareSpecPairRow(
                    leftLabel = "锁定物理总线",
                    leftValue = capability.preferredSpatialBusAddress.ifBlank {
                        playback.activeOutputBusLabel.ifBlank { "默认媒体输出" }
                    },
                    leftColor = if (hasBus) CarColors.TextPrimary else CarColors.TextSecondary,
                    rightLabel = "实测最高离散",
                    rightValue = "${capability.maxDiscreteLayout.shortLabel} (${capability.maxDiscreteLayout.channelCount.coerceAtLeast(2)}ch)",
                    rightColor = SpatialPalette.Emerald,
                )
                HorizontalDivider(color = CarColors.DividerFaint, thickness = 0.75.dp)
                HardwareSpecPairRow(
                    leftLabel = "采样率 / 位深",
                    leftValue = "$srText · $encText",
                    rightLabel = "上报声道掩码",
                    rightValue = masksText,
                )
                HorizontalDivider(color = CarColors.DividerFaint, thickness = 0.75.dp)
                HardwareSpecPairRow(
                    leftLabel = "原生引擎状态",
                    leftValue = if (SafNativeEngine.isAvailable) "SAF C11 · Vorbis 12ch" else "STFT 软算模式",
                    leftColor = if (SafNativeEngine.isAvailable) SpatialPalette.Emerald else SpatialPalette.AmberText,
                    rightLabel = "硬件指纹 / 策略",
                    rightValue = capability.hardwareFingerprintSummary.ifBlank { capability.preferredSpatialBusReason },
                )
            }

            HorizontalDivider(color = CarColors.DividerFaint, thickness = 0.75.dp)

            // 3. 本机已验证离散布局微胶囊
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("已验证可用布局", color = CarColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text(
                        text = capability.preferredSpatialBusReason,
                        style = CarType.TabularSmall.copy(color = CarColors.TextMuted, fontSize = 10.5.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    capability.supportedLayouts.forEach { layout ->
                        val isNative = layout in capability.nativeTransportLayouts || !layout.isDiscreteMultichannel
                        val dotTint = if (layout.speakers.any { it.elevationDeg > 0f }) SpatialPalette.Sky else SpatialPalette.Emerald
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(CarColors.GlassFill)
                                .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(7.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(dotTint),
                            )
                            Text(
                                text = when {
                                    layout == SpatialLayout.STEREO_SPATIAL -> "2.0 空间"
                                    isNative -> "${layout.shortLabel} 直出"
                                    else -> "${layout.shortLabel} 封装"
                                },
                                style = CarType.TabularSmall.copy(
                                    color = CarColors.TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = CarColors.DividerFaint, thickness = 0.75.dp)

            // 4. 探测结论 + 可折叠音频输出端点列表（避免日志刷屏）
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = capability.vehicleHint,
                    color = CarColors.TextSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 16.5.sp,
                )
                Text(
                    text = "Spatializer: ${capability.spatializerStatus}",
                    color = CarColors.TextMuted,
                    fontSize = 10.5.sp,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(9.dp))
                        .background(SpatialPalette.SurfaceNode)
                        .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(9.dp))
                        .tactileClickable(pressedScale = 0.985f, haptic = true) { endpointsExpanded = !endpointsExpanded }
                        .padding(horizontal = 11.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "音频输出端点列表（共 ${capability.outputDevices.size} 项）",
                        color = CarColors.TextSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Icon(
                        imageVector = if (endpointsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = CarColors.TextMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }

                AnimatedVisibility(
                    visible = endpointsExpanded,
                    enter = expandVertically(CarMotion.enterTween(180)) + fadeIn(CarMotion.enterTween(160)),
                    exit = shrinkVertically(CarMotion.exitTween(140)) + fadeOut(CarMotion.exitTween(100)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SpatialPalette.SurfaceSegmentBg)
                            .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        capability.outputDevices.forEach { line ->
                            val isMatchedBus = hasBus && line.contains(capability.preferredSpatialBusAddress, ignoreCase = true)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isMatchedBus) Color(0x16FFFFFF) else Color.Transparent)
                                    .padding(horizontal = if (isMatchedBus) 6.dp else 2.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(if (isMatchedBus) SpatialPalette.Emerald else CarColors.TextMuted.copy(alpha = 0.5f)),
                                )
                                Text(
                                    text = line,
                                    style = CarType.TabularSmall.copy(
                                        color = if (isMatchedBus) CarColors.TextPrimary else CarColors.TextMuted,
                                        fontSize = 10.5.sp,
                                        fontWeight = if (isMatchedBus) FontWeight.SemiBold else FontWeight.Normal,
                                        lineHeight = 14.5.sp,
                                    ),
                                    modifier = Modifier.weight(1f),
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
private fun SubtleActionChip(
    label: String,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(CarColors.GlassFill)
            .border(0.75.dp, SpatialPalette.Hairline, RoundedCornerShape(8.dp))
            .tactileClickable(pressedScale = 0.95f, haptic = true, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = CarColors.TextSecondary, modifier = Modifier.size(13.dp))
        }
        Text(label, color = CarColors.TextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun HardwareSpecPairRow(
    leftLabel: String,
    leftValue: String,
    rightLabel: String,
    rightValue: String,
    leftColor: Color = CarColors.TextPrimary,
    rightColor: Color = CarColors.TextPrimary,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(leftLabel, color = CarColors.TextMuted, fontSize = 10.5.sp)
            Text(
                text = leftValue,
                style = CarType.TabularSmall.copy(color = leftColor, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(rightLabel, color = CarColors.TextMuted, fontSize = 10.5.sp)
            Text(
                text = rightValue,
                style = CarType.TabularSmall.copy(color = rightColor, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/* ==================== 车型与声学配置选择弹窗（统一 CarScaledAlertDialog） ==================== */

@Composable
private fun VehicleProfilePickerDialog(
    currentSelectedId: String,
    detectedVehicleId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scroll = rememberScrollState()
    CarScaledAlertDialog(
        onDismissRequest = onDismiss,
        maxWidth = 600.dp,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("选择车机车型与声学配置", style = CarType.SectionTitle)
                Text(
                    text = if (detectedVehicleId.isNotBlank()) {
                        "已检测到硬件指纹：${VehicleProfileRegistry.findById(detectedVehicleId)?.title ?: detectedVehicleId}"
                    } else {
                        "保持自动探测或手动指定实车声学档案"
                    },
                    color = CarColors.TextMuted,
                    fontSize = 12.sp,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val autoSelected = currentSelectedId.isBlank()
                VehicleOptionRow(
                    title = "自动识别车型（推荐）",
                    subtitle = "按 Build 硬件指纹与 TYPE_BUS 自动匹配专属总线",
                    selected = autoSelected,
                    onClick = { onSelect("") },
                )

                VehicleProfileRegistry.profiles.forEach { profile ->
                    VehicleOptionRow(
                        title = profile.title,
                        subtitle = buildString {
                            profile.speakerCount?.let { append("${it}扬 · ") }
                            append("配置上限 ${profile.maxLayout?.shortLabel ?: "硬件自适应"}")
                            if (profile.platformHint.isNotBlank()) append(" · ${profile.platformHint}")
                        },
                        selected = currentSelectedId == profile.id,
                        onClick = { onSelect(profile.id) },
                    )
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
private fun VehicleOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) SpatialPalette.ActiveSolidBg else SpatialPalette.SurfaceNode,
        border = BorderStroke(0.75.dp, if (selected) Color.Transparent else SpatialPalette.Hairline),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    color = if (selected) SpatialPalette.ActiveSolidFg else CarColors.TextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    color = if (selected) SpatialPalette.ActiveSolidFg.copy(alpha = 0.65f) else CarColors.TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (selected) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "已选",
                    tint = SpatialPalette.ActiveSolidFg,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private fun formatSampleRatesShort(sampleRates: List<Int>): String {
    if (sampleRates.isEmpty()) return "48 kHz"
    val sorted = sampleRates.distinct().sorted()
    return if (sorted.size == 1) {
        val sr = sorted.first()
        if (sr % 1000 == 0) "${sr / 1000} kHz" else "%.1f kHz".format(sr / 1000f)
    } else {
        val minK = sorted.first() / 1000
        val maxK = sorted.last() / 1000
        "${minK}~${maxK} kHz"
    }
}
