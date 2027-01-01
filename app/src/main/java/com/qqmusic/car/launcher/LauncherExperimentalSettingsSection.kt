package com.qqmusic.car.launcher

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.ViewCarousel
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qqmusic.car.carplay.EmbeddedCarPlayManager
import com.qqmusic.car.carplay.ui.EmbeddedCarPlaySettingsNav
import com.qqmusic.car.navi.CarPlayAppCandidate
import com.qqmusic.car.navi.CarPlayConnectionMonitor
import com.qqmusic.car.navi.RootMapSession
import com.qqmusic.car.ui.CarColors
import com.qqmusic.car.ui.CarStandardCenterModal
import com.qqmusic.car.ui.SettingsGroupSection
import com.qqmusic.car.ui.SettingsSwitchRow
import com.qqmusic.car.ui.SettingsVisualCheckBadge
import com.qqmusic.car.ui.carModalSolidPalette
import com.qqmusic.car.ui.currentAppThemeSpec
import com.qqmusic.car.ui.tactileClickable
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设置页「车机桌面模式（实验性 · 方案 B1）」专属控制面板：
 * - 醒目标注实验性状态，默认关闭系统 HOME 入口；
 * - 支持免切换默认桌面直接「立即预览方案 B1」；
 * - 内置阶段 0 实车探针（一键检测 Android 11 / User 11 / priv-app 特权 / 原车地图双 AIDL / 本机 ADB）；
 * - 支持通过本机回环 ADB 一键设为默认桌面与一键安全还原 Flyme 原生桌面。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LauncherExperimentalSettingsContent(
    compact: Boolean = false,
) {
    val context = LocalContext.current
    val spec = currentAppThemeSpec
    val scope = rememberCoroutineScope()
    val accentBlue = if (spec.isLight) Color(0xFF2563EB) else Color(0xFF60A5FA)

    var homeEnabled by remember { mutableStateOf(LauncherModeController.isHomeComponentEnabled(context)) }
    var colorStyle by remember { mutableStateOf(LauncherModeController.getColorStyle(context)) }
    var splitArrangement by remember { mutableStateOf(LauncherModeController.getSplitArrangement(context)) }
    var preferredMapSource by remember { mutableStateOf(LauncherModeController.getPreferredMapSource(context)) }
    var carPlayPackage by remember { mutableStateOf(LauncherModeController.getCarPlayPackageName(context)) }
    var carPlayLabel by remember { mutableStateOf(LauncherModeController.getCarPlayDisplayLabel(context)) }
    var showCarPlayPicker by remember { mutableStateOf(false) }
    var hideBottomNavBar by remember { mutableStateOf(LauncherModeController.isHideBottomNavBar(context)) }
    var isProbing by remember { mutableStateOf(false) }
    var isSwitchingHome by remember { mutableStateOf(false) }
    var probeReport by remember { mutableStateOf<LauncherProbeReport?>(null) }
    var actionFeedback by remember { mutableStateOf("") }

    DisposableEffect(context) {
        val prefs = context.getSharedPreferences("qqmusic_car_launcher_exp", Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            splitArrangement = LauncherModeController.getSplitArrangement(context)
            colorStyle = LauncherModeController.getColorStyle(context)
            preferredMapSource = LauncherModeController.getPreferredMapSource(context)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    val currentModeSummary = "三栏分屏 · 音乐与地图同屏"
    val innerPad = if (compact) 12.dp else 16.dp

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 18.dp),
    ) {
        // 1. 顶部快捷状态横幅与「立即预览」主入口
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = spec.cardSurface,
            border = BorderStroke(0.85.dp, spec.borderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = innerPad, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accentBlue.copy(alpha = if (spec.isLight) 0.12f else 0.20f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Dashboard,
                        contentDescription = null,
                        tint = accentBlue,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(
                            text = currentModeSummary,
                            color = CarColors.TextPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (homeEnabled) {
                            Text(
                                text = "已启用 HOME",
                                color = CarColors.AccentGreen,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(CarColors.AccentGreen.copy(alpha = 0.15f))
                                    .padding(horizontal = 6.dp, vertical = 1.5.dp),
                            )
                        }
                    }
                    Text(
                        text = "无需设默认桌面，随时点击右侧体验车机分屏桌面",
                        color = CarColors.TextMuted,
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = accentBlue,
                    modifier = Modifier
                        .height(38.dp)
                        .tactileClickable(pressedScale = 0.95f, haptic = true) {
                            val ok = LauncherModeController.openLauncherPreview(context)
                            if (!ok) actionFeedback = "打开预览失败"
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "立即预览",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        // 2. 注册为系统桌面与车机环境接管（前置直出，不折叠）
        SettingsGroupSection(title = "系统桌面与车机环境") {
            SettingsSwitchRow(
                icon = Icons.Rounded.Home,
                iconColor = CarColors.AccentGreen,
                title = "注册为系统桌面（HOME 入口）",
                subtitle = "默认关闭；开启后可配合下方 ADB 一键设为默认车机桌面",
                checked = homeEnabled,
                compact = compact,
                onCheckedChange = { checked ->
                    if (LauncherModeController.setHomeComponentEnabled(context, checked)) {
                        homeEnabled = checked
                        actionFeedback = if (checked) {
                            "已启用 CarLauncherActivity（HOME 候选）"
                        } else {
                            "已关闭 HOME 入口组件"
                        }
                    }
                },
            )
            HorizontalDivider(
                color = spec.dividerFaint,
                thickness = 0.75.dp,
                modifier = Modifier.padding(horizontal = innerPad),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(innerPad),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LauncherActionChip(
                        icon = Icons.Rounded.Search,
                        label = if (isProbing) "探测中…" else "探测车机环境",
                        busy = isProbing,
                        onClick = {
                            if (isProbing) return@LauncherActionChip
                            isProbing = true
                            actionFeedback = "正在探测 Android 11 特权、原车地图双 AIDL 与本机 ADB…"
                            scope.launch {
                                val rep = withContext(Dispatchers.IO) {
                                    LauncherModeController.runEnvironmentProbe(context)
                                }
                                probeReport = rep
                                homeEnabled = rep.homeComponentEnabled
                                isProbing = false
                                actionFeedback = "环境探测完成（User ${rep.userId}）"
                            }
                        },
                    )
                    LauncherActionChip(
                        icon = Icons.Rounded.Terminal,
                        label = if (isSwitchingHome) "切换中…" else "ADB 设默认桌面",
                        busy = isSwitchingHome,
                        onClick = {
                            if (isSwitchingHome) return@LauncherActionChip
                            isSwitchingHome = true
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    LauncherModeController.switchDefaultHomeViaLocalAdb(context, toQqMusic = true)
                                }
                                isSwitchingHome = false
                                homeEnabled = LauncherModeController.isHomeComponentEnabled(context)
                                actionFeedback = res.fold(
                                    onSuccess = { it },
                                    onFailure = { "ADB 切换失败：${it.message}" },
                                )
                            }
                        },
                    )
                    LauncherActionChip(
                        icon = Icons.Rounded.Home,
                        label = "还原 Flyme 原桌面",
                        highlight = true,
                        onClick = {
                            if (isSwitchingHome) return@LauncherActionChip
                            isSwitchingHome = true
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    LauncherModeController.switchDefaultHomeViaLocalAdb(context, toQqMusic = false)
                                }
                                isSwitchingHome = false
                                homeEnabled = LauncherModeController.isHomeComponentEnabled(context)
                                actionFeedback = res.fold(
                                    onSuccess = { it },
                                    onFailure = {
                                        LauncherModeController.setHomeComponentEnabled(context, false)
                                        "已关闭本应用 HOME 入口（本机 ADB 未连通，可手动跳回原桌面）"
                                    },
                                )
                            }
                        },
                    )
                    LauncherActionChip(
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        label = "打开原厂桌面",
                        onClick = {
                            val ok = LauncherModeController.launchOriginalFlymeLauncher(context)
                            actionFeedback = if (ok) "已拉起 Flyme 原生桌面" else "当前设备未安装 Flyme 原生桌面"
                        },
                    )
                }

                probeReport?.let { rep ->
                    Surface(
                        shape = RoundedCornerShape(13.dp),
                        color = spec.glassFill,
                        border = BorderStroke(0.75.dp, spec.borderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "实车环境探针结果（User ${rep.userId}）",
                                    color = CarColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(spec.cardSolid)
                                        .border(0.75.dp, spec.borderSubtle, RoundedCornerShape(8.dp))
                                        .tactileClickable(pressedScale = 0.94f, haptic = true) {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            cm?.setPrimaryClip(ClipData.newPlainText("qqmusic_launcher_probe", rep.toPlainTextReport()))
                                            actionFeedback = "已复制完整探针报告到剪贴板"
                                        }
                                        .padding(horizontal = 9.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, null, tint = CarColors.TextSecondary, modifier = Modifier.size(13.dp))
                                    Text("复制", color = CarColors.TextSecondary, fontSize = 11.sp)
                                }
                            }
                            val privProbe = RootMapSession.latestPrivilegedProbe()
                            ProbeStatusLine(
                                ok = rep.rootGranted,
                                label = "Root / 本机 ADB",
                                value = if (rep.rootGranted) {
                                    "已就绪（${privProbe.route.label}${if (privProbe.uid >= 0) " · uid=${privProbe.uid}" else ""}）"
                                } else {
                                    "未就绪（需 Root 或本机 ADB 127.0.0.1:5555）"
                                },
                            )
                            ProbeStatusLine(
                                ok = rep.embeddedMapTarget != null,
                                label = "可嵌入地图目标",
                                value = rep.embeddedMapTarget?.let { "${it.displayLabel}（${it.packageName}）" } ?: "未检测到高德地图",
                            )
                            ProbeStatusLine(
                                ok = rep.activityViewCapability?.isAndroid11 == true,
                                label = "系统版本",
                                value = "Android ${rep.androidRelease} (API ${rep.sdkInt}) | 默认桌面：${rep.currentDefaultHome}",
                            )
                            ProbeStatusLine(
                                ok = rep.activityViewCapability?.canEmbedLiveMap == true,
                                label = "ActivityView",
                                value = rep.activityViewCapability?.summaryReason.orEmpty(),
                            )
                            ProbeStatusLine(
                                ok = rep.mapServiceProbe?.widgetReachable == true,
                                label = "NaviWidgetService",
                                value = rep.mapServiceProbe?.widgetDetail ?: "未检测",
                            )
                            ProbeStatusLine(
                                ok = rep.mapServiceProbe?.mapServiceReachable == true,
                                label = "FlymeMapService",
                                value = rep.mapServiceProbe?.mapServiceDetail ?: "未检测",
                            )
                            ProbeStatusLine(
                                ok = rep.localAdbReachable,
                                label = "本机回环 ADB",
                                value = rep.localAdbSummary,
                            )
                            if (rep.rootMountSummary.isNotBlank()) {
                                Text(
                                    text = rep.rootMountSummary,
                                    color = CarColors.TextMuted,
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (spec.isLight) Color(0x0E0F172A) else Color(0x66090D16))
                                        .padding(9.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. 音乐视图背景风格 + 系统导航栏
        SettingsGroupSection(title = "桌面外观与导航栏") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(innerPad),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "音乐视图背景风格",
                        color = CarColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "亮暗跟随全局外观，固定纯色更贴合高德地图色系",
                        color = CarColors.TextMuted,
                        fontSize = 11.5.sp,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LauncherColorStyle.entries.forEach { st ->
                        LauncherColorStyleVisualCard(
                            style = st,
                            selected = colorStyle == st,
                            accentColor = accentBlue,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                colorStyle = st
                                LauncherModeController.setColorStyle(context, st)
                            },
                        )
                    }
                }
            }

            HorizontalDivider(
                color = spec.dividerFaint,
                thickness = 0.75.dp,
                modifier = Modifier.padding(horizontal = innerPad),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(innerPad),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "三栏左右位置",
                        color = CarColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "最左侧应用切换栏与设置始终贴主驾，也可直接点左栏 ⇄ 一键互换",
                        color = CarColors.TextMuted,
                        fontSize = 11.5.sp,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LauncherSplitArrangement.entries.forEach { arr ->
                        LauncherSplitArrangementVisualCard(
                            arrangement = arr,
                            selected = splitArrangement == arr,
                            accentColor = accentBlue,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                splitArrangement = arr
                                LauncherModeController.setSplitArrangement(context, arr)
                            },
                        )
                    }
                }
            }

            HorizontalDivider(
                color = spec.dividerFaint,
                thickness = 0.75.dp,
                modifier = Modifier.padding(horizontal = innerPad),
            )

            SettingsSwitchRow(
                icon = Icons.Rounded.Fullscreen,
                iconColor = CarColors.TextSecondary,
                title = "隐藏底部系统导航栏",
                subtitle = "默认关闭，保留车机原厂底部状态栏与 Dock；开启后边缘上滑临时呼出",
                checked = hideBottomNavBar,
                compact = compact,
                onCheckedChange = { checked ->
                    hideBottomNavBar = checked
                    LauncherModeController.setHideBottomNavBar(context, checked)
                },
            )
        }

        // 4. 地图源与无线 CarPlay 联动（窄切片订阅，避免视频统计与导航日志触发设置页高频重组）
        val embeddedCpSummary by remember {
            EmbeddedCarPlayManager.state
                .map { Triple(it.isConfiguredReady, it.readiness.mfiReady, it.connectionStage.title) }
                .distinctUntilChanged()
        }.collectAsState(
            initial = Triple(
                EmbeddedCarPlayManager.state.value.isConfiguredReady,
                EmbeddedCarPlayManager.state.value.readiness.mfiReady,
                EmbeddedCarPlayManager.state.value.connectionStage.title,
            ),
        )
        val embeddedCpReady = embeddedCpSummary.first
        val embeddedCpCanTakeover = embeddedCpSummary.second && !embeddedCpReady
        val embeddedCpStageTitle = embeddedCpSummary.third
        SettingsGroupSection(title = "地图源与无线 CarPlay") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(innerPad),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        text = "桌面首选地图源",
                        color = CarColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LauncherMapSource.entries.forEach { src ->
                            val selected = preferredMapSource == src
                            val label = if (src == LauncherMapSource.CARPLAY) "无线 CarPlay" else "原车高德地图"
                            val sub = if (src == LauncherMapSource.CARPLAY) "等待连接 · 一键切回地图" else "默认首选 · 联机提醒切换"
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) accentBlue.copy(alpha = if (spec.isLight) 0.10f else 0.18f) else spec.glassFill,
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 0.85.dp,
                                    color = if (selected) accentBlue else spec.borderSubtle,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .tactileClickable(pressedScale = 0.97f, haptic = true) {
                                        if (src == LauncherMapSource.CARPLAY && !embeddedCpReady && carPlayPackage.isBlank()) {
                                            actionFeedback = if (embeddedCpCanTakeover) {
                                                "条件已满足，请前往「无线 CarPlay」点击一键接管"
                                            } else {
                                                "当前设备不满足无线 CarPlay 接管条件"
                                            }
                                            EmbeddedCarPlaySettingsNav.requestFocusCarPlaySettings()
                                        } else {
                                            preferredMapSource = src
                                            LauncherModeController.setPreferredMapSource(context, src)
                                        }
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = if (src == LauncherMapSource.CARPLAY) Icons.Rounded.DirectionsCar else Icons.Rounded.Map,
                                        contentDescription = null,
                                        tint = if (selected) accentBlue else CarColors.TextSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                        Text(
                                            text = label,
                                            color = if (selected) accentBlue else CarColors.TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                        )
                                        Text(
                                            text = sub,
                                            color = CarColors.TextMuted,
                                            fontSize = 10.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                val statusTint = when {
                    embeddedCpReady -> CarColors.AccentGreen
                    embeddedCpCanTakeover -> accentBlue
                    else -> CarColors.TextMuted
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(13.dp))
                        .background(
                            when {
                                embeddedCpReady -> CarColors.AccentGreen.copy(alpha = 0.10f)
                                embeddedCpCanTakeover -> accentBlue.copy(alpha = if (spec.isLight) 0.08f else 0.15f)
                                else -> spec.glassFill
                            }
                        )
                        .border(
                            0.75.dp,
                            when {
                                embeddedCpReady -> CarColors.AccentGreen.copy(alpha = 0.35f)
                                embeddedCpCanTakeover -> accentBlue.copy(alpha = 0.38f)
                                else -> spec.borderSubtle
                            },
                            RoundedCornerShape(13.dp),
                        )
                        .tactileClickable(pressedScale = 0.99f, haptic = true) {
                            EmbeddedCarPlaySettingsNav.requestFocusCarPlaySettings()
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(statusTint.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (embeddedCpReady) Icons.Rounded.CheckCircle else Icons.Rounded.DirectionsCar,
                            contentDescription = null,
                            tint = statusTint,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.5.dp)) {
                        Text(
                            text = when {
                                embeddedCpReady -> "已接管无线 CarPlay"
                                embeddedCpCanTakeover -> "满足条件 · 可一键接管无线 CarPlay"
                                else -> "不满足无线 CarPlay 接管条件"
                            },
                            color = CarColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        Text(
                            text = when {
                                embeddedCpReady -> "$embeddedCpStageTitle · 可随时恢复原厂"
                                embeddedCpCanTakeover -> "已检出板载 MFi 3.0 芯片，前往点击一键接管"
                                else -> "未检测到车机主板正版 MFi 3.0 硬件芯片"
                            },
                            color = CarColors.TextMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    LauncherActionChip(
                        icon = Icons.Rounded.DirectionsCar,
                        label = when {
                            embeddedCpReady -> "管理 / 恢复"
                            embeddedCpCanTakeover -> "去接管"
                            else -> "查看检测"
                        },
                        onClick = { EmbeddedCarPlaySettingsNav.requestFocusCarPlaySettings() },
                    )
                }

                if (carPlayPackage.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(spec.glassFill)
                            .border(0.75.dp, spec.borderSubtle, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        InstalledAppIconBox(
                            packageName = carPlayPackage,
                            size = 28.dp,
                            cornerRadius = 8.dp,
                        )
                        Text(
                            text = "旧版外部 CarPlay 兼容：$carPlayLabel",
                            color = CarColors.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        LauncherActionChip(
                            icon = Icons.Rounded.Close,
                            label = "清除",
                            onClick = {
                                LauncherModeController.clearCarPlayTarget(context)
                                carPlayPackage = ""
                                carPlayLabel = "CarPlay"
                                preferredMapSource = LauncherMapSource.NATIVE_MAP
                                actionFeedback = "已清除旧版外部 CarPlay 应用配置"
                            },
                        )
                    }
                }
            }
        }

        if (actionFeedback.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = accentBlue.copy(alpha = if (spec.isLight) 0.08f else 0.16f),
                border = BorderStroke(0.75.dp, accentBlue.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = actionFeedback,
                    color = CarColors.TextPrimary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                )
            }
        }

        if (showCarPlayPicker) {
            CarPlayAppPickerModal(
                currentPackage = carPlayPackage,
                onSelect = { pkg, act, label ->
                    LauncherModeController.setCarPlayTarget(context, pkg, act, label)
                    carPlayPackage = pkg
                    carPlayLabel = label
                    showCarPlayPicker = false
                    actionFeedback = "已指定自带 CarPlay：$label ($pkg)"
                },
                onDismiss = { showCarPlayPicker = false },
            )
        }
    }
}

/** 桌面背景风格可视化双选卡（固定纯色适配地图 vs 原音乐封面动态氛围）。 */
@Composable
private fun LauncherColorStyleVisualCard(
    style: LauncherColorStyle,
    selected: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val spec = currentAppThemeSpec
    val isLight = spec.isLight
    val isSolid = style == LauncherColorStyle.FIXED_SOLID
    Surface(
        shape = RoundedCornerShape(13.dp),
        color = if (selected) accentColor.copy(alpha = if (isLight) 0.08f else 0.16f) else spec.glassFill,
        border = BorderStroke(
            width = if (selected) 1.6.dp else 0.85.dp,
            color = if (selected) accentColor else spec.borderSubtle,
        ),
        modifier = modifier.tactileClickable(pressedScale = 0.97f, haptic = true, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(
                        when {
                            isSolid && isLight -> Brush.linearGradient(listOf(Color(0xFFFFFFFF), Color(0xFFF3F6FA)))
                            isSolid && !isLight -> Brush.linearGradient(listOf(Color(0xFF151923), Color(0xFF0E1118)))
                            isLight -> Brush.linearGradient(listOf(Color(0xFFEDE9FE), Color(0xFFDBEAFE), Color(0xFFFCE7F3)))
                            else -> Brush.linearGradient(listOf(Color(0xFF4C1D95), Color(0xFF1E3A8A), Color(0xFF111827)))
                        }
                    )
                    .border(0.75.dp, spec.borderSubtle, RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isSolid) Icons.Rounded.Layers else Icons.Rounded.ViewCarousel,
                    contentDescription = null,
                    tint = if (selected) accentColor else CarColors.TextSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.5.dp)) {
                Text(
                    text = style.label,
                    color = if (selected) accentColor else CarColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    text = if (isSolid) "贴合地图色系" else "随封面流光变色",
                    color = CarColors.TextMuted,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                )
            }
            if (selected) {
                SettingsVisualCheckBadge(tint = accentColor)
            }
        }
    }
}

@Composable
private fun LauncherSplitArrangementVisualCard(
    arrangement: LauncherSplitArrangement,
    selected: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val spec = currentAppThemeSpec
    val isLight = spec.isLight
    val mapOnLeft = arrangement == LauncherSplitArrangement.MAP_LEFT_MUSIC_RIGHT
    val railColor = if (isLight) Color(0xFF334155) else Color(0xFF475569)
    val musicColor = if (isLight) Color(0xFFCBD5E1) else Color(0xFF2B3445)
    val mapColor = if (selected) accentColor.copy(alpha = if (isLight) 0.78f else 0.85f) else accentColor.copy(alpha = 0.42f)

    Surface(
        shape = RoundedCornerShape(13.dp),
        color = if (selected) accentColor.copy(alpha = if (isLight) 0.08f else 0.16f) else spec.glassFill,
        border = BorderStroke(
            width = if (selected) 1.6.dp else 0.85.dp,
            color = if (selected) accentColor else spec.borderSubtle,
        ),
        modifier = modifier.tactileClickable(pressedScale = 0.97f, haptic = true, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            // 迷你三栏结构示意图：最左窄栏常驻，地图与音乐按所选排列左右对调
            Row(
                modifier = Modifier
                    .width(42.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (isLight) Color(0xFFF1F5F9) else Color(0xFF0E131D))
                    .border(0.75.dp, spec.borderSubtle, RoundedCornerShape(7.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(railColor),
                )
                if (mapOnLeft) {
                    Box(
                        modifier = Modifier
                            .weight(0.635f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(3.dp))
                            .background(mapColor),
                    )
                    Box(
                        modifier = Modifier
                            .weight(0.365f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(3.dp))
                            .background(musicColor),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .weight(0.365f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(3.dp))
                            .background(musicColor),
                    )
                    Box(
                        modifier = Modifier
                            .weight(0.635f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(3.dp))
                            .background(mapColor),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.5.dp)) {
                Text(
                    text = if (mapOnLeft) "左导航 · 右音乐" else "左音乐 · 右导航",
                    color = if (selected) accentColor else CarColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    text = if (mapOnLeft) "地图/CarPlay 贴主驾" else "传统默认三栏排布",
                    color = CarColors.TextMuted,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (selected) {
                SettingsVisualCheckBadge(tint = accentColor)
            }
        }
    }
}

@Composable
private fun LauncherActionChip(
    icon: ImageVector,
    label: String,
    busy: Boolean = false,
    highlight: Boolean = false,
    onClick: () -> Unit,
) {
    val spec = currentAppThemeSpec
    val highlightFg = if (spec.isLight) Color(0xFFB45309) else Color(0xFFF5C16C)
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = if (highlight) Color(0x28F5B041) else spec.glassFill,
        border = BorderStroke(0.85.dp, if (highlight) Color(0x66F5B041) else spec.borderSubtle),
        modifier = Modifier
            .height(36.dp)
            .tactileClickable(enabled = !busy, pressedScale = 0.95f, haptic = true, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = CarColors.AccentGreen,
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (highlight) highlightFg else CarColors.TextPrimary,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = label,
                color = if (highlight) highlightFg else CarColors.TextPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun ProbeStatusLine(
    ok: Boolean,
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = if (ok) Color(0xFF3AD97E) else Color(0xFFF5B041),
            modifier = Modifier
                .padding(top = 2.dp)
                .size(14.dp),
        )
        Text(
            text = "$label：",
            color = CarColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = value,
            color = CarColors.TextPrimary,
            fontSize = 12.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 异步加载并缓存本机已安装应用真实图标（零主线程卡顿，未就绪时优雅回退默认应用图标）。 */
@Composable
private fun InstalledAppIconBox(
    packageName: String,
    size: Dp,
    cornerRadius: Dp = 12.dp,
) {
    val context = LocalContext.current
    val spec = currentAppThemeSpec
    var iconBmp by remember(packageName) {
        mutableStateOf<ImageBitmap?>(CarPlayConnectionMonitor.peekCachedAppIcon(packageName))
    }
    LaunchedEffect(packageName) {
        if (iconBmp == null && packageName.isNotBlank()) {
            iconBmp = withContext(Dispatchers.IO) {
                CarPlayConnectionMonitor.loadAppIconBitmap(context, packageName)
            }
        }
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(spec.glassFillStrong),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = iconBmp
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Apps,
                contentDescription = null,
                tint = CarColors.TextMuted,
                modifier = Modifier.size(size * 0.52f),
            )
        }
    }
}

@Composable
private fun CarPlayAppPickerModal(
    currentPackage: String,
    onSelect: (packageName: String, activityName: String, label: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val spec = currentAppThemeSpec
    val palette = remember(spec) { carModalSolidPalette(spec) }

    var searchQuery by remember { mutableStateOf("") }
    var includeSystemApps by remember { mutableStateOf(false) }
    var showManualInput by remember { mutableStateOf(false) }
    var manualPkg by remember { mutableStateOf(currentPackage) }
    var candidates by remember { mutableStateOf<List<CarPlayAppCandidate>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(includeSystemApps) {
        loading = true
        candidates = withContext(Dispatchers.IO) {
            CarPlayConnectionMonitor.loadInstalledAppsForCarPlayPicker(
                context = context,
                includeAllSystemApps = includeSystemApps,
            )
        }
        loading = false
    }

    val filtered = remember(candidates, searchQuery, currentPackage) {
        val q = searchQuery.trim().lowercase()
        val base = if (q.isEmpty()) {
            candidates
        } else {
            candidates.filter {
                it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }
        // 已选中的应用自动排最前，其次为推荐的 CarPlay/车联应用
        base.sortedWith(
            compareByDescending<CarPlayAppCandidate> { it.packageName == currentPackage }
                .thenByDescending { it.isRecommended },
        )
    }

    CarStandardCenterModal(
        title = "选择车机自带 CarPlay 应用",
        subtitle = "直接点击应用图标即可选定；检测到 CarPlay 连接后将在桌面地图页提醒一键切换",
        onDismissRequest = onDismiss,
        maxWidth = 720.dp,
        compactMaxWidth = 460.dp,
        maxHeight = 600.dp,
        useInWindowOverlay = false,
        scrollableBody = false,
    ) { dismissAnimated, _ ->
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 顶部单行：简洁搜索框 + 显示系统应用筛选胶囊
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(palette.itemBg)
                        .border(0.75.dp, palette.border, RoundedCornerShape(11.dp))
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = CarColors.TextMuted, modifier = Modifier.size(16.dp))
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (searchQuery.isBlank()) {
                                Text("搜索应用名称，如 CarPlay / 互联…", color = CarColors.TextMuted, fontSize = 12.5.sp, maxLines = 1)
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(color = CarColors.TextPrimary, fontSize = 13.sp),
                                cursorBrush = SolidColor(CarColors.AccentGreen),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (searchQuery.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(palette.controlBg)
                                    .tactileClickable(pressedScale = 0.90f, haptic = false) { searchQuery = "" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "清空搜索", tint = CarColors.TextSecondary, modifier = Modifier.size(13.dp))
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .height(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (includeSystemApps) CarColors.AccentGreen.copy(alpha = 0.18f) else palette.itemBg)
                        .border(
                            0.75.dp,
                            if (includeSystemApps) CarColors.AccentGreen.copy(alpha = 0.6f) else palette.border,
                            RoundedCornerShape(11.dp),
                        )
                        .tactileClickable(pressedScale = 0.95f, haptic = true) {
                            includeSystemApps = !includeSystemApps
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (includeSystemApps) "已含系统应用" else "含系统应用",
                        color = if (includeSystemApps) CarColors.AccentGreen else CarColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (includeSystemApps) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }

            // 主体：真实应用图标网格（一目了然，点一下即选定）
            if (loading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(color = CarColors.AccentGreen, strokeWidth = 2.4.dp, modifier = Modifier.size(26.dp))
                        Text("正在读取已安装应用…", color = CarColors.TextMuted, fontSize = 12.sp)
                    }
                }
            } else if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "未找到匹配的应用，可开启「含系统应用」或点击下方手动输入包名",
                        color = CarColors.TextMuted,
                        fontSize = 12.5.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 104.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 240.dp, max = 350.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(filtered, key = { it.packageName }) { item ->
                        val isSelected = item.packageName == currentPackage
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isSelected) CarColors.AccentGreen.copy(alpha = 0.16f) else palette.itemBg,
                                )
                                .border(
                                    width = if (isSelected) 1.4.dp else 0.75.dp,
                                    color = if (isSelected) CarColors.AccentGreen else palette.border,
                                    shape = RoundedCornerShape(14.dp),
                                )
                                .tactileClickable(pressedScale = 0.95f, haptic = true) {
                                    onSelect(item.packageName, item.activityName, item.label)
                                    dismissAnimated()
                                }
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Box {
                                    InstalledAppIconBox(
                                        packageName = item.packageName,
                                        size = 48.dp,
                                        cornerRadius = 13.dp,
                                    )
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = "已选",
                                            tint = CarColors.AccentGreen,
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .size(18.dp)
                                                .clip(CircleShape)
                                                .background(palette.bg),
                                        )
                                    }
                                }
                                Text(
                                    text = item.label,
                                    color = if (isSelected) CarColors.AccentGreen else CarColors.TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected || item.isRecommended) FontWeight.SemiBold else FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    lineHeight = 15.sp,
                                )
                            }
                            if (item.isRecommended && !isSelected) {
                                Text(
                                    text = "推荐",
                                    color = CarColors.AccentGreen,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(CarColors.AccentGreen.copy(alpha = 0.16f))
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                }
            }

            // 底部极克制折叠备用入口：普通用户完全无感，特殊隐藏系统 CarPlay 可展开手输包名
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .tactileClickable(pressedScale = 0.97f, haptic = false) {
                            showManualInput = !showManualInput
                        }
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (showManualInput) "收起手动输入包名" else "找不到隐藏系统组件？手动输入包名 ›",
                        color = CarColors.TextMuted,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }

                if (showManualInput) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.itemBg)
                                .border(0.75.dp, palette.border, RoundedCornerShape(10.dp))
                                .padding(horizontal = 11.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (manualPkg.isBlank()) {
                                Text("例如 com.ecarx.carplay", color = CarColors.TextMuted, fontSize = 12.sp, maxLines = 1)
                            }
                            BasicTextField(
                                value = manualPkg,
                                onValueChange = { manualPkg = it },
                                singleLine = true,
                                textStyle = TextStyle(color = CarColors.TextPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                                cursorBrush = SolidColor(CarColors.AccentGreen),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (manualPkg.isNotBlank()) CarColors.AccentGreen else palette.controlBg,
                            modifier = Modifier
                                .height(36.dp)
                                .tactileClickable(enabled = manualPkg.isNotBlank(), pressedScale = 0.95f, haptic = true) {
                                    val trimmed = manualPkg.trim()
                                    if (trimmed.isNotBlank()) {
                                        val matched = candidates.firstOrNull { it.packageName == trimmed }
                                        onSelect(trimmed, matched?.activityName.orEmpty(), matched?.label ?: "CarPlay")
                                        dismissAnimated()
                                    }
                                },
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "确定",
                                    color = if (manualPkg.isNotBlank()) Color(0xFF042211) else CarColors.TextMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
