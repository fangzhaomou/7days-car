package com.qqmusic.car.carplay.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qqmusic.car.carplay.EmbeddedCarPlayManager
import com.qqmusic.car.carplay.audio.MusicCoexistPolicy
import com.qqmusic.car.carplay.audio.NaviAudioRoute
import com.qqmusic.car.carplay.navi.ClusterDisplayTarget
import com.qqmusic.car.carplay.navi.ClusterMapUrlMode
import com.qqmusic.car.carplay.navi.HudNaviCardStyle
import com.qqmusic.car.carplay.rtsp.DisplayPreset
import com.qqmusic.car.launcher.LauncherMapSource
import com.qqmusic.car.launcher.LauncherModeController
import com.qqmusic.car.ui.CarColors
import com.qqmusic.car.ui.currentAppThemeSpec
import com.qqmusic.car.ui.tactileClickable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 轻量跨页导航信号：供车机桌面等待页或桌面设置一键跳转到「设置 -> 无线 CarPlay」分类。
 */
internal object EmbeddedCarPlaySettingsNav {
    private val _pendingFocusCarPlay = MutableStateFlow(false)
    val pendingFocusCarPlay = _pendingFocusCarPlay.asStateFlow()

    fun requestFocusCarPlaySettings() {
        _pendingFocusCarPlay.value = true
    }

    fun consumeFocusCarPlaySettings() {
        _pendingFocusCarPlay.value = false
    }
}

/**
 * 设置页独立「无线 CarPlay」配置分区：
 * 1. 配置通过总览清单（MFi 3.0 芯片 + 关闭领克原生 CarPlay + 开启总开关）；
 * 2. 领克原生 CarPlay (`com.ecarx.carplay`) 独立关闭/恢复开关（可逆 `pm disable-user`）；
 * 3. 自动连接与地图区首选（首选自带地图连接后提醒 vs 首选 CarPlay 等待连接页）、目标 iPhone 选择；
 * 4. 头枕导航音频 (`bus1`) + 车机音乐共存策略 + CarPlay 媒体音乐开源 SAF 7.1.2 全景声 (`bus3`) 分轨。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EmbeddedCarPlaySettingsContent() {
    val context = LocalContext.current
    val spec = currentAppThemeSpec
    val state by EmbeddedCarPlayManager.state.collectAsState()
    val readiness = state.readiness

    var preferredMapSource by remember { mutableStateOf(LauncherModeController.getPreferredMapSource(context)) }
    var localHint by remember { mutableStateOf("") }
    var logsExpanded by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        EmbeddedCarPlayManager.refreshMicPermission()
        localHint = if (granted) {
            "麦克风权限已授予，CarPlay 电话、微信语音与 Siri 上行已就绪"
        } else {
            "系统未授予麦克风权限；若不再弹出授权框，请点击「系统权限页」手动开启麦克风"
        }
    }

    LaunchedEffect(Unit) {
        EmbeddedCarPlayManager.refreshEnvironment(probeMfi = true)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                EmbeddedCarPlayManager.refreshMicPermission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 同步车机桌面地图源变化
    LaunchedEffect(context) {
        preferredMapSource = LauncherModeController.getPreferredMapSource(context)
    }

    val accentGreen = CarColors.AccentGreen
    val accentAmber = Color(0xFFF59E0B)
    val accentBlue = if (spec.isLight) Color(0xFF2563EB) else Color(0xFF60A5FA)
    val isTakenOver = readiness.isReady
    val canOneClickTakeover = readiness.mfiReady && !isTakenOver
    val isUnsupported = !readiness.mfiReady

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. 顶部三态接管主控卡（不满足条件 / 满足条件一键接管 / 已接管一键恢复原厂）
        val heroBg = when {
            isTakenOver -> accentGreen.copy(alpha = if (spec.isLight) 0.11f else 0.14f)
            canOneClickTakeover -> accentBlue.copy(alpha = if (spec.isLight) 0.09f else 0.16f)
            else -> spec.glassFill
        }
        val heroBorder = when {
            isTakenOver -> accentGreen.copy(alpha = 0.44f)
            canOneClickTakeover -> accentBlue.copy(alpha = 0.45f)
            else -> spec.borderSubtle
        }
        val heroTint = when {
            isTakenOver -> accentGreen
            canOneClickTakeover -> accentBlue
            else -> accentAmber
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = heroBg,
            border = BorderStroke(1.dp, heroBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(heroTint.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = when {
                                isTakenOver -> Icons.Rounded.CheckCircle
                                canOneClickTakeover -> Icons.Rounded.DirectionsCar
                                else -> Icons.Rounded.WarningAmber
                            },
                            contentDescription = null,
                            tint = heroTint,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = when {
                                isTakenOver && state.isCarPlayConnected -> {
                                    val dev = state.connectedDeviceName.ifBlank { "iPhone" }
                                    "已接管无线 CarPlay · 已连接 $dev"
                                }
                                isTakenOver -> "已接管无线 CarPlay"
                                canOneClickTakeover -> "满足接管条件 · 可一键接管无线 CarPlay"
                                else -> "当前设备不满足无线 CarPlay 接管条件"
                            },
                            color = CarColors.TextPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = when {
                                isTakenOver -> {
                                    val apTag = state.softApInfo?.let { ap ->
                                        val netLabel = when {
                                            ap.internetShared && ap.reusedSystemHotspot -> "复用车载有网热点"
                                            ap.internetShared -> "共享车机网络"
                                            else -> "仅本地通道"
                                        }
                                        val gw = ap.ipv4?.let { " ($it)" }.orEmpty()
                                        "5GHz Ch${ap.channel} · ${ap.ssid} · $netLabel$gw"
                                    } ?: "桌面地图区已开放切换"
                                    "${state.connectionStage.title} · $apTag"
                                }
                                canOneClickTakeover ->
                                    "已检出主板正版 MFi 3.0 芯片；点击下方一键停用原厂冲突并启用内嵌无线 CarPlay，随时可恢复原厂"
                                else ->
                                    "未检测到领克主板正版 MFi 3.0 认证芯片，无法接管原厂无线 CarPlay"
                            },
                            color = CarColors.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // 硬件与接管状态微标
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ReadinessCheckChip(
                        icon = Icons.Rounded.Memory,
                        label = if (readiness.mfiReady) {
                            "MFi 3.0 就绪 (${state.mfiInfo?.certLength ?: 0}B)"
                        } else {
                            "MFi 3.0 未检出"
                        },
                        ok = readiness.mfiReady,
                    )
                    ReadinessCheckChip(
                        icon = Icons.Rounded.PowerSettingsNew,
                        label = when {
                            !state.oemCarPlayInstalled -> "无原厂 CarPlay 冲突"
                            state.oemCarPlayEnabled == false -> "原生 CarPlay 已停用"
                            state.oemCarPlayEnabled == true -> "原生 CarPlay 运行中"
                            else -> "原生 CarPlay 状态待检测"
                        },
                        ok = readiness.oemConflictCleared,
                    )
                    ReadinessCheckChip(
                        icon = Icons.Rounded.Wifi,
                        label = if (isTakenOver) "内嵌无线接管中" else if (canOneClickTakeover) "待一键接管" else "不可接管",
                        ok = isTakenOver,
                    )
                    ReadinessCheckChip(
                        icon = if (state.micPermissionGranted) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                        label = if (state.micPermissionGranted) "麦克风已授权" else "麦克风未授权",
                        ok = state.micPermissionGranted,
                    )
                }

                if (!state.micPermissionGranted) {
                    Surface(
                        shape = RoundedCornerShape(11.dp),
                        color = Color(0x1FF59E0B),
                        border = BorderStroke(0.8.dp, Color(0x55F59E0B)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MicOff,
                                contentDescription = null,
                                tint = accentAmber,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "CarPlay 打电话、微信语音与 Siri 需要车机麦克风权限，未授权时对方听不到声音",
                                color = CarColors.TextPrimary,
                                fontSize = 11.5.sp,
                                lineHeight = 15.5.sp,
                                modifier = Modifier.weight(1f),
                            )
                            CarPlaySmallActionButton(
                                icon = Icons.Rounded.Mic,
                                label = "授权麦克风",
                                highlight = true,
                                onClick = {
                                    localHint = ""
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                            )
                            CarPlaySmallActionButton(
                                icon = Icons.Rounded.PlayArrow,
                                label = "系统权限页",
                                onClick = {
                                    runCatching {
                                        val intent = Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.parse("package:${context.packageName}"),
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        context.startActivity(intent)
                                    }
                                },
                            )
                        }
                    }
                }

                // 三态主动作条：满足条件 -> 一键接管；已接管 -> 恢复原厂；不满足 -> 仅重新检测
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when {
                        canOneClickTakeover -> {
                            Surface(
                                shape = RoundedCornerShape(11.dp),
                                color = accentBlue,
                                modifier = Modifier
                                    .height(38.dp)
                                    .tactileClickable(enabled = !state.busy, pressedScale = 0.96f, haptic = true) {
                                        localHint = ""
                                        EmbeddedCarPlayManager.takeOverCarPlay()
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (state.busy) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.White)
                                    } else {
                                        Icon(Icons.Rounded.DirectionsCar, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                    Text(
                                        text = if (state.busy) "接管中…" else "一键接管 CarPlay",
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }

                        isTakenOver -> {
                            Surface(
                                shape = RoundedCornerShape(11.dp),
                                color = Color(0x22F59E0B),
                                border = BorderStroke(1.dp, Color(0x66F59E0B)),
                                modifier = Modifier
                                    .height(38.dp)
                                    .tactileClickable(enabled = !state.busy, pressedScale = 0.96f, haptic = true) {
                                        localHint = ""
                                        EmbeddedCarPlayManager.restoreOemCarPlay()
                                        if (preferredMapSource == LauncherMapSource.CARPLAY) {
                                            preferredMapSource = LauncherMapSource.NATIVE_MAP
                                            LauncherModeController.setPreferredMapSource(context, LauncherMapSource.NATIVE_MAP)
                                        }
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 15.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    val restoreFg = if (spec.isLight) Color(0xFFB45309) else Color(0xFFFCD34D)
                                    if (state.busy) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = restoreFg)
                                    } else {
                                        Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, tint = restoreFg, modifier = Modifier.size(16.dp))
                                    }
                                    Text(
                                        text = if (state.busy) "恢复中…" else "恢复原厂 CarPlay",
                                        color = restoreFg,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }

                    CarPlaySmallActionButton(
                        icon = Icons.Rounded.Refresh,
                        label = if (isUnsupported) "重新检测条件" else "刷新状态",
                        busy = state.busy,
                        onClick = {
                            localHint = ""
                            EmbeddedCarPlayManager.refreshEnvironment(probeMfi = true)
                        },
                    )
                }
            }
        }

        HorizontalDivider(color = spec.dividerFaint, thickness = 0.6.dp)

        // 3. 自动连接与地图区首选
        CarPlaySectionHeader(title = "自动连接与地图区体验")

        CarPlaySwitchRow(
            icon = Icons.Rounded.Bluetooth,
            iconTint = accentBlue,
            title = "进入桌面自动连接 CarPlay",
            subtitle = "配置通过后，进入车机桌面自动拉起 5GHz 无线通道并静默守候蓝牙 iAP2，iPhone 上车靠近自动握手",
            checked = state.config.autoConnectOnLauncherStart,
            enabled = !state.busy,
            onCheckedChange = { EmbeddedCarPlayManager.setAutoConnect(it) },
        )

        CarPlaySwitchRow(
            icon = Icons.Rounded.Wifi,
            iconTint = if (state.config.shareHeadUnitInternet) accentGreen else CarColors.TextMuted,
            title = "热点共享车机网络（车载有网热点）",
            subtitle = if (state.config.shareHeadUnitInternet) {
                "已开启（推荐）：优先零打断复用或拉起系统 5GHz 有网热点（带 DHCP 与 NAT 共享车机 5G 流量），手机连 CarPlay 同时可走车机流量"
            } else {
                "已关闭：仅建立纯本地 5GHz CarPlay 投屏通道，不共享车机移动网络，手机继续使用自身蜂窝数据"
            },
            checked = state.config.shareHeadUnitInternet,
            enabled = !state.busy,
            onCheckedChange = { EmbeddedCarPlayManager.setShareHeadUnitInternet(it) },
        )

        CarPlaySwitchRow(
            icon = Icons.Rounded.Navigation,
            iconTint = if (state.config.syncNaviToHud) accentGreen else CarColors.TextMuted,
            title = "CarPlay 导航同步到 AR-HUD 与液晶仪表",
            subtitle = when {
                !state.config.syncNaviToHud ->
                    "已关闭：CarPlay 导航仅在中控屏显示，不向 AR-HUD 与液晶仪表推送转向指引"
                state.hudPushStatusText.isNotBlank() ->
                    state.hudPushStatusText
                state.hudNaviSummary.isNotBlank() ->
                    "已接收手机指引（等待车机 VHAL）：${state.hudNaviSummary}"
                else ->
                    "已开启（推荐）：实时同步苹果地图、高德、百度等 CarPlay 导航的转向箭头、距离、路名、到达时间与车道线至领克 AR-HUD 与仪表盘"
            },
            checked = state.config.syncNaviToHud,
            enabled = !state.busy,
            onCheckedChange = { EmbeddedCarPlayManager.setSyncNaviToHud(it) },
        )

        AnimatedVisibility(visible = state.config.syncNaviToHud) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 46.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "AR-HUD / 仪表导航卡片模板",
                    color = CarColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "${state.config.hudNaviCardStyle.description}（切换免重连实时生效，可点下方「测 HUD 导航」直接对比）",
                    color = CarColors.TextMuted,
                    fontSize = 11.5.sp,
                    lineHeight = 15.5.sp,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HudNaviCardStyle.entries.forEach { style ->
                        CarPlayOptionChip(
                            label = style.shortLabel,
                            selected = state.config.hudNaviCardStyle == style,
                            onClick = { EmbeddedCarPlayManager.setHudNaviCardStyle(style) },
                        )
                    }
                }
            }
        }

        // 桌面地图区首选模式（自带地图 vs 无线 CarPlay）
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "桌面地图区首选视图",
                color = CarColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = if (preferredMapSource == LauncherMapSource.CARPLAY) {
                    "当前首选「无线 CarPlay」：进入桌面地图区将呈现高质感等待连接页，连上后自动进入画面，随时可一键切自带地图"
                } else {
                    "当前首选「自带地图」：未连接时地图完全纯净无打扰，确认 CarPlay 真正连接成功后才弹出精致切入提醒"
                },
                color = CarColors.TextMuted,
                fontSize = 11.5.sp,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CarPlayOptionChip(
                    label = "自带地图（连接后提醒）",
                    selected = preferredMapSource == LauncherMapSource.NATIVE_MAP,
                    onClick = {
                        preferredMapSource = LauncherMapSource.NATIVE_MAP
                        LauncherModeController.setPreferredMapSource(context, LauncherMapSource.NATIVE_MAP)
                        localHint = "已设为首选自带地图（确认 CarPlay 连接后才弹窗提醒切换）"
                    },
                )
                CarPlayOptionChip(
                    label = "无线 CarPlay（等待连接页）",
                    selected = preferredMapSource == LauncherMapSource.CARPLAY,
                    enabled = readiness.isReady,
                    onClick = {
                        if (!readiness.isReady) {
                            localHint = if (canOneClickTakeover) {
                                "请先点击上方「一键接管 CarPlay」后再切换首选视图"
                            } else {
                                "当前设备不满足无线 CarPlay 接管条件"
                            }
                        } else {
                            preferredMapSource = LauncherMapSource.CARPLAY
                            LauncherModeController.setPreferredMapSource(context, LauncherMapSource.CARPLAY)
                            localHint = "已设为首选无线 CarPlay（进入桌面地图区将展示等待连接页）"
                        }
                    },
                )
            }
        }

        // 投屏分辨率预设
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "投屏原生分辨率",
                color = CarColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DisplayPreset.entries.forEach { preset ->
                    CarPlayOptionChip(
                        label = preset.label,
                        selected = state.config.displayPreset == preset,
                        onClick = { EmbeddedCarPlayManager.setDisplayPreset(preset) },
                    )
                }
            }
        }

        // 已配对 iPhone 设备管理与切换：支持一键断开当前设备、一键无缝切换另一台 iPhone
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "已配对 iPhone 设备管理与切换",
                        color = CarColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = if (state.btEnabled) {
                            "蓝牙已开启 · 发现 ${state.bondedPhones.size} 台已配对设备，支持随时断开或一键切换至另一台 iPhone"
                        } else {
                            "请先打开车机蓝牙并完成 iPhone 蓝牙配对"
                        },
                        color = CarColors.TextMuted,
                        fontSize = 11.5.sp,
                    )
                }
                CarPlaySmallActionButton(
                    icon = Icons.Rounded.Refresh,
                    label = "刷新设备",
                    onClick = { EmbeddedCarPlayManager.refreshBondedPhones() },
                )
            }

            CarPlayOptionChip(
                label = "默认自动匹配首个已配对 iPhone",
                selected = state.config.targetPhoneMac.isBlank(),
                onClick = { EmbeddedCarPlayManager.setTargetPhoneMac("") },
            )

            if (state.bondedPhones.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.bondedPhones.forEach { phone ->
                        val isThisConnected = state.isCarPlayConnected &&
                            (
                                state.connectedDeviceMac.equals(phone.address, ignoreCase = true) ||
                                    (state.connectedDeviceMac.isBlank() &&
                                        state.connectedDeviceName.equals(phone.name, ignoreCase = true))
                                )
                        val isThisSwitching = state.switchingToDeviceName.equals(phone.name, ignoreCase = true)
                        val isDefaultTarget = state.config.targetPhoneMac.equals(phone.address, ignoreCase = true)

                        Surface(
                            shape = RoundedCornerShape(13.dp),
                            color = if (isThisConnected) {
                                accentGreen.copy(alpha = if (spec.isLight) 0.11f else 0.14f)
                            } else {
                                spec.glassFill
                            },
                            border = BorderStroke(
                                0.85.dp,
                                if (isThisConnected) accentGreen.copy(alpha = 0.45f)
                                else if (isDefaultTarget) accentBlue.copy(alpha = 0.35f)
                                else spec.borderSubtle,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (isThisConnected) accentGreen.copy(alpha = 0.20f)
                                            else spec.glassFillStrong,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PhoneIphone,
                                        contentDescription = null,
                                        tint = if (isThisConnected) accentGreen else CarColors.TextSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = phone.name,
                                        color = CarColors.TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val statusParts = buildList {
                                        if (isThisConnected) add("CarPlay 已连接")
                                        else if (isThisSwitching) add("正在切换连接…")
                                        if (phone.isAclConnected) add("蓝牙在线")
                                        if (phone.hasIap2Uuid) add("支持 iAP2")
                                        if (isDefaultTarget && !isThisConnected) add("默认首选")
                                    }
                                    Text(
                                        text = statusParts.joinToString(" · ").ifBlank { phone.address },
                                        color = if (isThisConnected) accentGreen else CarColors.TextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                if (isThisConnected) {
                                    CarPlayDangerActionButton(
                                        icon = Icons.Rounded.LinkOff,
                                        label = "断开连接",
                                        busy = state.busy,
                                        onClick = { EmbeddedCarPlayManager.disconnectCurrentCarPlay() },
                                    )
                                } else if (readiness.isReady) {
                                    CarPlaySmallActionButton(
                                        icon = if (state.isCarPlayConnected) Icons.Rounded.SwapHoriz else Icons.Rounded.PlayArrow,
                                        label = when {
                                            isThisSwitching -> "切换中…"
                                            state.isCarPlayConnected -> "切换连接"
                                            else -> "连接此设备"
                                        },
                                        highlight = phone.isAclConnected && !state.isCarPlayConnected,
                                        busy = isThisSwitching && state.busy,
                                        enabled = !state.busy,
                                        onClick = { EmbeddedCarPlayManager.switchToDevice(phone) },
                                    )
                                } else {
                                    CarPlayOptionChip(
                                        label = if (isDefaultTarget) "已设首选" else "设为首选",
                                        selected = isDefaultTarget,
                                        onClick = { EmbeddedCarPlayManager.setTargetPhoneMac(phone.address) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 运行控制条（启动 / 重连 / 断开连接 / 头枕自测）
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!state.serviceRunning) {
                CarPlaySmallActionButton(
                    icon = Icons.Rounded.PlayArrow,
                    label = if (state.busy) "启动中…" else if (state.userDisconnected) "重新连接 CarPlay" else "立即启动无线守候",
                    highlight = readiness.isReady,
                    busy = state.busy,
                    enabled = readiness.isReady && !state.busy,
                    onClick = { EmbeddedCarPlayManager.startServiceNow() },
                )
            } else {
                if (state.isCarPlayConnected) {
                    CarPlayDangerActionButton(
                        icon = Icons.Rounded.LinkOff,
                        label = "断开当前连接",
                        busy = state.busy,
                        onClick = { EmbeddedCarPlayManager.disconnectCurrentCarPlay() },
                    )
                } else {
                    CarPlaySmallActionButton(
                        icon = Icons.Rounded.Refresh,
                        label = "立即重连寻机",
                        busy = state.busy,
                        onClick = { EmbeddedCarPlayManager.reconnectNow() },
                    )
                    CarPlaySmallActionButton(
                        icon = Icons.Rounded.Stop,
                        label = "停止无线通道",
                        busy = state.busy,
                        onClick = { EmbeddedCarPlayManager.stopServiceNow() },
                    )
                }
            }
            CarPlaySmallActionButton(
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                label = "测头枕导航音",
                onClick = { EmbeddedCarPlayManager.playHeadrestNaviTestTone() },
            )
            CarPlaySmallActionButton(
                icon = Icons.Rounded.Navigation,
                label = "测 HUD 导航",
                onClick = { EmbeddedCarPlayManager.runHudNaviSelfTest() },
            )
        }

        HorizontalDivider(color = spec.dividerFaint, thickness = 0.6.dp)

        // 4. 头枕导航音频与开源 SAF 7.1.2 媒体分轨
        CarPlaySectionHeader(title = "头枕导航与开源 SAF 7.1.2 音频分轨")

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "CarPlay 导航播报输出通道",
                color = CarColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = state.config.naviAudioRoute.description,
                color = CarColors.TextMuted,
                fontSize = 11.5.sp,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NaviAudioRoute.entries.forEach { route ->
                    CarPlayOptionChip(
                        label = route.shortLabel,
                        icon = Icons.Rounded.Headphones,
                        selected = state.config.naviAudioRoute == route,
                        onClick = { EmbeddedCarPlayManager.setNaviAudioRoute(route) },
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "车机音乐共存策略",
                color = CarColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = state.config.musicCoexistPolicy.description,
                color = CarColors.TextMuted,
                fontSize = 11.5.sp,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MusicCoexistPolicy.entries.forEach { policy ->
                    CarPlayOptionChip(
                        label = policy.shortLabel,
                        selected = state.config.musicCoexistPolicy == policy,
                        onClick = { EmbeddedCarPlayManager.setMusicCoexistPolicy(policy) },
                    )
                }
            }
        }

        CarPlaySwitchRow(
            icon = Icons.Rounded.GraphicEq,
            iconTint = accentBlue,
            title = "允许 CarPlay 播放媒体音乐",
            subtitle = if (state.config.allowCarPlayMediaPlayback) {
                "默认开启：连上 CarPlay 直接放歌即响并自动暂停本机 QQ 音乐，切换免重连实时生效"
            } else {
                "已关闭：保持 QQ 音乐独享座舱声音，CarPlay 仅通过主驾头枕播报导航、通话与 Siri（切换免重连实时生效）"
            },
            checked = state.config.allowCarPlayMediaPlayback,
            onCheckedChange = { EmbeddedCarPlayManager.setAllowCarPlayMediaPlayback(it) },
        )

        CarPlaySwitchRow(
            icon = Icons.Rounded.SurroundSound,
            iconTint = if (state.config.allowCarPlayMediaPlayback && state.config.routeCarPlayMediaToSaf712) {
                accentGreen
            } else {
                CarColors.TextMuted
            },
            title = "CarPlay 媒体音乐走开源 SAF 7.1.2 全景声",
            subtitle = "将 CarPlay 立体声媒体流自动重采样至 48kHz 并接入当前 SAF 7.1.2 空间音频预设直通 bus3_system_sound_out；导航播报与通话始终独立保留在主驾头枕 bus1",
            checked = state.config.routeCarPlayMediaToSaf712,
            enabled = state.config.allowCarPlayMediaPlayback,
            onCheckedChange = { EmbeddedCarPlayManager.setRouteCarPlayMediaToSaf712(it) },
        )

        HorizontalDivider(color = spec.dividerFaint, thickness = 0.6.dp)

        // 4.5 实验性功能（默认关闭）：12.3" 液晶仪表盘 CarPlay 实时导航地图（AltScreen）
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CarPlaySectionHeader(title = "实验性功能")
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = accentAmber.copy(alpha = if (spec.isLight) 0.14f else 0.18f),
                border = BorderStroke(0.75.dp, accentAmber.copy(alpha = 0.45f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Science,
                        contentDescription = null,
                        tint = accentAmber,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "默认关闭 · 实车体验",
                        color = if (spec.isLight) Color(0xFFB45309) else Color(0xFFFCD34D),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (state.config.experimentalClusterMapEnabled) {
                accentAmber.copy(alpha = if (spec.isLight) 0.08f else 0.10f)
            } else {
                spec.glassFill
            },
            border = BorderStroke(
                0.85.dp,
                if (state.config.experimentalClusterMapEnabled) accentAmber.copy(alpha = 0.42f) else spec.borderSubtle,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CarPlaySwitchRow(
                    icon = Icons.Rounded.Map,
                    iconTint = if (state.config.experimentalClusterMapEnabled) accentAmber else CarColors.TextMuted,
                    title = "12.3\" 仪表盘 CarPlay 实时导航地图",
                    subtitle = when {
                        !state.config.experimentalClusterMapEnabled ->
                            "默认关闭：仅向中控主屏输出 CarPlay 画面，零额外硬解与外部屏开销；开启后重连 CarPlay 即向 iPhone 宣告第二块 1920×720 仪表副屏 (AltScreen)"
                        state.clusterVideoStats.active ->
                            "仪表实时地图推流中：${state.clusterVideoStats.width}×${state.clusterVideoStats.height} ${state.clusterVideoStats.fps}fps (${state.clusterVideoStats.codec})"
                        state.clusterMapStatus.isNotBlank() ->
                            state.clusterMapStatus
                        else ->
                            "已开启（实验）：连接 CarPlay 并使用支持仪表地图的导航（如苹果地图/高德）时，自动将 1920×720 实时地图投屏到 12.3\" 液晶仪表；断开或关闭开关自动归还原厂仪表"
                    },
                    checked = state.config.experimentalClusterMapEnabled,
                    enabled = !state.busy,
                    onCheckedChange = { EmbeddedCarPlayManager.setExperimentalClusterMapEnabled(it) },
                )

                AnimatedVisibility(visible = state.config.experimentalClusterMapEnabled) {
                    val lifecycleOwner = LocalLifecycleOwner.current
                    var canOverlay by remember {
                        mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context))
                    }
                    DisposableEffect(lifecycleOwner, context) {
                        val obs = LifecycleEventObserver { _, event ->
                            if (event == Lifecycle.Event.ON_RESUME) {
                                canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(obs)
                        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        HorizontalDivider(color = spec.dividerFaint, thickness = 0.6.dp)

                        if (!canOverlay) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0x22EF4444),
                                border = BorderStroke(0.75.dp, Color(0x66EF4444)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.WarningAmber,
                                        contentDescription = null,
                                        tint = Color(0xFFEF4444),
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "需先授予悬浮窗权限（SYSTEM_ALERT_WINDOW），方可向外部仪表通道挂载画布",
                                        color = CarColors.TextPrimary,
                                        fontSize = 11.5.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    CarPlaySmallActionButton(
                                        icon = Icons.Rounded.PlayArrow,
                                        label = "去授权",
                                        highlight = true,
                                        onClick = {
                                            runCatching {
                                                val intent = Intent(
                                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                    Uri.parse("package:${context.packageName}"),
                                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                context.startActivity(intent)
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        val detectedSummary = if (state.clusterDisplayList.isEmpty()) {
                            "未检出外部 Display（车机上通常为 Display 10 / 11 · 1920×720）"
                        } else {
                            "已检出外部屏：${state.clusterDisplayList.joinToString(" · ") { it.summaryLabel }}"
                        }
                        Text(
                            text = detectedSummary,
                            color = CarColors.TextSecondary,
                            fontSize = 11.5.sp,
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "目标仪表显示通道",
                                color = CarColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ClusterDisplayTarget.entries.forEach { target ->
                                    CarPlayOptionChip(
                                        label = target.shortLabel,
                                        selected = state.config.experimentalClusterDisplayTarget == target,
                                        onClick = { EmbeddedCarPlayManager.setExperimentalClusterDisplayTarget(target) },
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "仪表地图画面模式",
                                color = CarColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = state.config.experimentalClusterUrlMode.description,
                                color = CarColors.TextMuted,
                                fontSize = 11.5.sp,
                                lineHeight = 15.5.sp,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ClusterMapUrlMode.entries.forEach { mode ->
                                    CarPlayOptionChip(
                                        label = mode.shortLabel,
                                        selected = state.config.experimentalClusterUrlMode == mode,
                                        onClick = { EmbeddedCarPlayManager.setExperimentalClusterUrlMode(mode) },
                                    )
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CarPlaySmallActionButton(
                                icon = Icons.Rounded.Map,
                                label = "测仪表通道 (6秒)",
                                enabled = canOverlay && !state.rtspSession.altVideoStreamReady,
                                onClick = { EmbeddedCarPlayManager.runClusterMapSelfTest() },
                            )
                            CarPlaySmallActionButton(
                                icon = Icons.Rounded.Refresh,
                                label = "刷新外部屏",
                                onClick = { EmbeddedCarPlayManager.refreshClusterDisplays() },
                            )
                        }
                    }
                }
            }
        }

        // 反馈条
        val feedback = localHint.ifBlank { state.lastError.ifBlank { state.actionFeedback } }
        if (feedback.isNotBlank()) {
            val isErr = state.lastError.isNotBlank() && feedback == state.lastError
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isErr) Color(0x22EF4444) else spec.glassFillStrong,
                border = BorderStroke(0.75.dp, if (isErr) Color(0x66EF4444) else spec.borderSubtle),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (isErr) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = if (isErr) Color(0xFFEF4444) else accentGreen,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = feedback,
                        color = CarColors.TextPrimary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                    )
                }
            }
        }

        // 5. 折叠式运行诊断日志
        Surface(
            shape = RoundedCornerShape(13.dp),
            color = spec.glassFill,
            border = BorderStroke(0.75.dp, spec.borderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tactileClickable(pressedScale = 0.99f, haptic = true) { logsExpanded = !logsExpanded }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = null,
                        tint = CarColors.TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "链路诊断状态与日志 (${state.logs.size})",
                        color = CarColors.TextPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = when {
                            state.audioStats.micStatus != "待命" -> state.audioStats.micStatus
                            state.videoStats.active -> "${state.videoStats.width}×${state.videoStats.height} ${state.videoStats.fps}fps"
                            else -> state.audioStats.routedBus.takeIf { it != "-" } ?: state.iap2Stage.label
                        },
                        color = CarColors.TextMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = if (logsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = CarColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }

                AnimatedVisibility(visible = logsExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HorizontalDivider(color = spec.dividerFaint, thickness = 0.6.dp)
                        val logText = remember(state.logs) {
                            if (state.logs.isEmpty()) "暂无运行日志"
                            else state.logs.takeLast(40).joinToString("\n")
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 72.dp, max = 180.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (spec.isLight) Color(0x0D0F172A) else Color(0x4D000000))
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp),
                        ) {
                            Text(
                                text = logText,
                                color = CarColors.TextSecondary,
                                fontSize = 10.5.sp,
                                lineHeight = 14.5.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Text(
                                text = "清空日志",
                                color = CarColors.TextMuted,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .tactileClickable(pressedScale = 0.94f) { EmbeddedCarPlayManager.clearLogs() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CarPlaySectionHeader(title: String) {
    Text(
        text = title,
        color = CarColors.TextMuted,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp,
    )
}

@Composable
private fun ReadinessCheckChip(
    icon: ImageVector,
    label: String,
    ok: Boolean,
) {
    val spec = currentAppThemeSpec
    val tint = if (ok) CarColors.AccentGreen else Color(0xFFF59E0B)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (ok) tint.copy(alpha = 0.14f) else spec.glassFillStrong)
            .border(0.75.dp, if (ok) tint.copy(alpha = 0.36f) else spec.borderSubtle, RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = label,
            color = if (ok) CarColors.TextPrimary else CarColors.TextSecondary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun CarPlaySwitchRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val spec = currentAppThemeSpec
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconTint.copy(alpha = if (enabled) 0.14f else 0.07f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) iconTint else CarColors.TextMuted,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = if (enabled) CarColors.TextPrimary else CarColors.TextMuted,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                color = CarColors.TextMuted,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = CarColors.AccentGreen,
                uncheckedThumbColor = CarColors.TextSecondary,
                uncheckedTrackColor = spec.segmentTrackBg,
                uncheckedBorderColor = spec.borderSubtle,
            ),
        )
    }
}

@Composable
private fun CarPlayOptionChip(
    label: String,
    selected: Boolean,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val spec = currentAppThemeSpec
    val bg = when {
        selected -> CarColors.AccentGreen.copy(alpha = if (spec.isLight) 0.16f else 0.22f)
        !enabled -> spec.glassFill.copy(alpha = 0.5f)
        else -> spec.glassFill
    }
    val border = when {
        selected -> CarColors.AccentGreen.copy(alpha = 0.65f)
        else -> spec.borderSubtle
    }
    val fg = when {
        selected -> CarColors.TextPrimary
        !enabled -> CarColors.TextMuted
        else -> CarColors.TextSecondary
    }
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = bg,
        border = BorderStroke(0.85.dp, border),
        modifier = Modifier
            .height(34.dp)
            .tactileClickable(enabled = enabled, pressedScale = 0.95f, haptic = true, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) CarColors.AccentGreen else fg,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = label,
                color = fg,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CarPlaySmallActionButton(
    icon: ImageVector,
    label: String,
    highlight: Boolean = false,
    busy: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val spec = currentAppThemeSpec
    val bg = when {
        highlight && enabled -> CarColors.AccentGreen
        !enabled -> spec.glassFill.copy(alpha = 0.5f)
        else -> spec.glassFillStrong
    }
    val fg = when {
        highlight && enabled -> Color(0xFF042211)
        !enabled -> CarColors.TextMuted
        else -> CarColors.TextPrimary
    }
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = bg,
        border = if (highlight && enabled) null else BorderStroke(0.85.dp, spec.borderSubtle),
        modifier = Modifier
            .height(34.dp)
            .tactileClickable(enabled = enabled && !busy, pressedScale = 0.95f, haptic = true, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(13.dp),
                    strokeWidth = 1.8.dp,
                    color = fg,
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = label,
                color = fg,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CarPlayDangerActionButton(
    icon: ImageVector,
    label: String,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    val dangerRed = Color(0xFFEF4444)
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = dangerRed.copy(alpha = 0.14f),
        border = BorderStroke(0.85.dp, dangerRed.copy(alpha = 0.42f)),
        modifier = Modifier
            .height(34.dp)
            .tactileClickable(enabled = !busy, pressedScale = 0.95f, haptic = true, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(13.dp),
                    strokeWidth = 1.8.dp,
                    color = dangerRed,
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = dangerRed,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = label,
                color = dangerRed,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}
