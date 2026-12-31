package com.qqmusic.car.navi

import androidx.compose.ui.unit.dp
import com.qqmusic.car.launcher.EmbeddedMapHostState
import com.qqmusic.car.launcher.LauncherColorStyle
import com.qqmusic.car.launcher.LauncherDesktopMode
import com.qqmusic.car.launcher.LauncherMapSource
import com.qqmusic.car.launcher.LauncherModeController
import com.qqmusic.car.launcher.LauncherWindowTier
import com.qqmusic.car.launcher.MapHostRenderMode
import com.qqmusic.car.launcher.MiniAudioCardDockPosition
import com.qqmusic.car.launcher.MiniAudioCardViewMode
import com.qqmusic.car.launcher.resolveLauncherWindowGeometry
import com.qqmusic.car.player.LyricPrecisionConsumerRegistry
import com.qqmusic.car.ui.AppColorMode
import com.qqmusic.car.ui.AppVisualTheme
import com.qqmusic.car.ui.appThemeSpecFor
import com.qqmusic.car.ui.resolveCoverDecodeBucketPx
import com.qqmusic.car.ui.resolveCoverFlowLayoutMetrics
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlymeNaviContractTest {
    @Test
    fun maneuverIdMapsToExpectedTurnHints() {
        assertEquals(NaviTurnHint.LEFT, NaviTurnHint.fromManeuverId(2L))
        assertEquals(NaviTurnHint.RIGHT, NaviTurnHint.fromManeuverId(3L))
        assertEquals(NaviTurnHint.SLIGHT_LEFT, NaviTurnHint.fromManeuverId(4L))
        assertEquals(NaviTurnHint.SLIGHT_RIGHT, NaviTurnHint.fromManeuverId(5L))
        assertEquals(NaviTurnHint.UTURN, NaviTurnHint.fromManeuverId(8L))
        assertEquals(NaviTurnHint.ROUNDABOUT, NaviTurnHint.fromManeuverId(11L))
        assertEquals(NaviTurnHint.DESTINATION, NaviTurnHint.fromManeuverId(15L))
        assertEquals(NaviTurnHint.STRAIGHT, NaviTurnHint.fromManeuverId(999L))
    }

    @Test
    fun naviLiveStateFormatsDistanceAndEtaCleanly() {
        val state = NaviLiveState(
            isGuiding = true,
            roadName = "世纪大道",
            distanceText = "320",
            distanceUnit = "米",
            remainDistance = "11.4公里",
            remainTime = "18分钟",
            arrivalTime = "14:39",
        )
        assertTrue(state.hasActiveTbt)
        assertEquals("320 米", state.formattedDistance)
        assertEquals("剩余 11.4公里 · 18分钟 · 14:39 到达", state.formattedEtaSummary)
    }

    @Test
    fun activityViewCapabilityGatesLiveEmbeddingStrictly() {
        val unprivileged = ActivityViewCapability(
            sdkInt = 30,
            isAndroid11 = true,
            classAvailable = true,
            isSystemApp = false,
            isPrivilegedApp = false,
            hasActivityEmbedding = false,
            hasInjectEvents = false,
            hasInternalSystemWindow = false,
            mapInstalled = true,
        )
        assertFalse(unprivileged.canEmbedLiveMap)
        assertTrue(unprivileged.summaryReason.contains("ACTIVITY_EMBEDDING"))

        val privileged = unprivileged.copy(
            isSystemApp = true,
            isPrivilegedApp = true,
            hasActivityEmbedding = true,
            hasInjectEvents = true,
            hasInternalSystemWindow = true,
        )
        assertTrue(privileged.canEmbedLiveMap)
    }

    @Test
    fun rootMapCoordinateMappingRemapsAndClampsAccurately() {
        // 1:1 映射
        assertEquals(120f, RootMapSession.mapCoordinate(120f, 1690, 1690), 0.01f)
        // 缩放映射：View 宽 845 -> 虚拟屏宽 1690
        assertEquals(400f, RootMapSession.mapCoordinate(200f, 845, 1690), 0.01f)
        // 越界钳位到 [0, vdSpan - 1]
        assertEquals(0f, RootMapSession.mapCoordinate(-35f, 1690, 1690), 0.01f)
        assertEquals(1689f, RootMapSession.mapCoordinate(2200f, 1690, 1690), 0.01f)
    }

    @Test
    fun rootMapIpcTransactionCodesAreDistinct() {
        val codes = listOf(
            RootMapIpcContract.TX_ATTACH_SURFACE,
            RootMapIpcContract.TX_RESIZE,
            RootMapIpcContract.TX_LAUNCH_TARGET,
            RootMapIpcContract.TX_INJECT_MOTION,
            RootMapIpcContract.TX_SEND_BACK,
            RootMapIpcContract.TX_GET_DISPLAY_ID,
            RootMapIpcContract.TX_RELEASE,
        )
        assertEquals(codes.size, codes.toSet().size)
    }

    @Test
    fun embeddedMapHostStateFlagsReflectRenderModeAccurately() {
        val unavailable = EmbeddedMapHostState(
            renderMode = MapHostRenderMode.UNAVAILABLE,
            virtualDisplayId = -1,
        )
        assertFalse(unavailable.isRealMapMode)
        assertFalse(unavailable.isLiveMapActive)

        val rootConnecting = EmbeddedMapHostState(
            renderMode = MapHostRenderMode.ROOT_VIRTUAL_DISPLAY_LIVE,
            virtualDisplayId = -1,
            targetLabel = "高德地图",
            isConnecting = true,
        )
        assertTrue(rootConnecting.isRealMapMode)
        assertFalse(rootConnecting.isLiveMapActive)

        val rootReady = rootConnecting.copy(virtualDisplayId = 7, isConnecting = false)
        assertTrue(rootReady.isRealMapMode)
        assertTrue(rootReady.isLiveMapActive)
    }

    @Test
    fun launcherThreeColumnModeAndAudioCardConfigClampCleanly() {
        assertEquals(LauncherDesktopMode.THREE_COLUMN, LauncherDesktopMode.fromStorage(null))
        assertEquals(LauncherDesktopMode.THREE_COLUMN, LauncherDesktopMode.fromStorage("three_column"))
        assertEquals(LauncherDesktopMode.THREE_COLUMN, LauncherDesktopMode.fromStorage("map_mini_card"))
        assertEquals(MiniAudioCardViewMode.ALBUM, MiniAudioCardViewMode.fromStorage(null))
        assertEquals(MiniAudioCardViewMode.LYRICS, MiniAudioCardViewMode.fromStorage("lyrics"))
        assertEquals(MiniAudioCardDockPosition.BOTTOM_AVOID_BAR, MiniAudioCardDockPosition.fromStorage(null))
        assertEquals(MiniAudioCardDockPosition.CENTER_LEFT, MiniAudioCardDockPosition.fromStorage("center_left"))
        assertEquals(LauncherColorStyle.FIXED_SOLID, LauncherColorStyle.fromStorage(null))
        assertEquals(LauncherColorStyle.FIXED_SOLID, LauncherColorStyle.fromStorage("fixed_solid"))
        assertEquals(LauncherColorStyle.FIXED_SOLID, LauncherColorStyle.fromStorage("dark"))
        assertEquals(LauncherColorStyle.FIXED_SOLID, LauncherColorStyle.fromStorage("light"))
        assertEquals(LauncherColorStyle.ORIGINAL_MUSIC, LauncherColorStyle.fromStorage("original_music"))
        assertEquals(LauncherMapSource.NATIVE_MAP, LauncherMapSource.fromStorage(null))
        assertEquals(LauncherMapSource.NATIVE_MAP, LauncherMapSource.fromStorage("native_map"))
        assertEquals(LauncherMapSource.CARPLAY, LauncherMapSource.fromStorage("carplay"))

        // 独立亮暗模式（AppColorMode）默认跟随系统，正交作用于 2 套材质主题（经典纯色 / 丝滑雾面磨砂）
        assertEquals(AppColorMode.FOLLOW_SYSTEM, AppColorMode.fromId(null))
        assertEquals(AppColorMode.DARK, AppColorMode.fromId("dark"))
        assertEquals(AppColorMode.LIGHT, AppColorMode.fromId("light"))
        assertEquals(AppColorMode.FOLLOW_SYSTEM, AppColorMode.fromId("system"))
        assertFalse(AppColorMode.DARK.resolveIsLight(systemInDarkTheme = false))
        assertTrue(AppColorMode.LIGHT.resolveIsLight(systemInDarkTheme = true))
        assertTrue(AppColorMode.FOLLOW_SYSTEM.resolveIsLight(systemInDarkTheme = false))
        assertFalse(AppColorMode.FOLLOW_SYSTEM.resolveIsLight(systemInDarkTheme = true))
        assertEquals(2, AppVisualTheme.entries.size)
        assertEquals(AppVisualTheme.SILKY_FROSTED_DARK, AppVisualTheme.fromId("ceramic_light"))

        val obsidianDark = appThemeSpecFor(AppVisualTheme.OBSIDIAN_DARK, isLight = false)
        val obsidianLight = appThemeSpecFor(AppVisualTheme.OBSIDIAN_DARK, isLight = true)
        val frostedDark = appThemeSpecFor(AppVisualTheme.SILKY_FROSTED_DARK, isLight = false)
        val frostedLight = appThemeSpecFor(AppVisualTheme.SILKY_FROSTED_DARK, isLight = true)
        assertFalse(obsidianDark.isLight)
        assertFalse(obsidianDark.isFrosted)
        assertFalse(obsidianDark.navRailFloating)
        assertTrue(obsidianLight.isLight)
        assertFalse(obsidianLight.isFrosted)
        assertFalse(obsidianLight.navRailFloating)
        assertFalse(frostedDark.isLight)
        assertTrue(frostedDark.isFrosted)
        assertTrue(frostedDark.navRailFloating)
        assertTrue(frostedLight.isLight)
        assertTrue(frostedLight.isFrosted)
        assertTrue(frostedLight.navRailFloating)

        assertEquals(LauncherModeController.MIN_AUDIO_CARD_WIDTH_PCT, LauncherModeController.clampAudioCardWidthPercent(10))
        assertEquals(28, LauncherModeController.clampAudioCardWidthPercent(28))
        assertEquals(LauncherModeController.MAX_AUDIO_CARD_WIDTH_PCT, LauncherModeController.clampAudioCardWidthPercent(80))
    }

    @Test
    fun launcherWindowGeometryAdaptsLargeMediumAndSmallScreens() {
        // 1. 领克 08 / Redmi Pad Pro 全屏横屏 (2560x1600 @ 320dpi) -> 大屏左右三栏
        val large = resolveLauncherWindowGeometry(2560, 1600, 2.0f)
        assertEquals(LauncherWindowTier.LARGE_WIDE, large.tier)
        assertFalse(large.useCompactTopNavAndCard)
        assertFalse(large.floatingSheetFromBottom)

        // 2. 车机 2/3 横偏方中屏 (1700x1600 @ 160dpi) -> 横中屏 40.5%/59.5% 左右三栏
        val medHoriz = resolveLauncherWindowGeometry(1700, 1600, 1.0f)
        assertEquals(LauncherWindowTier.MEDIUM_HORIZONTAL, medHoriz.tier)
        assertFalse(medHoriz.useCompactTopNavAndCard)
        assertTrue(medHoriz.musicPaneFraction > large.musicPaneFraction)

        // 3. Redmi Pad Pro 1/2 竖分屏中屏 (1268x1600 @ 320dpi) -> 全屏地图 + 顶部导航条 + 悬浮音乐卡片（不切上下布局）
        val medVert = resolveLauncherWindowGeometry(1268, 1600, 2.0f)
        assertEquals(LauncherWindowTier.MEDIUM_VERTICAL, medVert.tier)
        assertTrue(medVert.useCompactTopNavAndCard)
        assertTrue(medVert.floatingSheetFromBottom)

        // 4. 1/3 小屏 / 手机竖屏 (850x1600 @ 320dpi & 1080x2400 @ 440dpi) -> 全屏地图 + 顶部导航条 + 悬浮音乐卡片
        val smallSplit = resolveLauncherWindowGeometry(850, 1600, 2.0f)
        assertEquals(LauncherWindowTier.COMPACT_SMALL, smallSplit.tier)
        assertTrue(smallSplit.useCompactTopNavAndCard)
        assertTrue(smallSplit.floatingSheetFromBottom)

        val phonePortrait = resolveLauncherWindowGeometry(1080, 2400, 2.75f)
        assertEquals(LauncherWindowTier.COMPACT_SMALL, phonePortrait.tier)
        assertTrue(phonePortrait.useCompactTopNavAndCard)
    }

    @Test
    fun carPlayConnectionProbeEvaluatesMultiSignalsAccurately() {
        // 1. 常见自带 CarPlay / 手车互联候选自动识别
        assertTrue(CarPlayConnectionMonitor.isLikelyCarPlayPackage("com.ecarx.carplay", "CarPlay"))
        assertTrue(CarPlayConnectionMonitor.isLikelyCarPlayPackage("com.flyme.auto.carlink", "手车互联"))
        assertTrue(CarPlayConnectionMonitor.isLikelyCarPlayPackage("com.vendor.unknown", "Apple CarPlay"))
        assertFalse(CarPlayConnectionMonitor.isLikelyCarPlayPackage("com.autonavi.minimap", "高德地图"))

        // 2. USB Apple 配件直连信号
        val usbRes = CarPlayConnectionMonitor.evaluateCarPlayProbeSignals(
            CarPlayConnectionMonitor.ProbeSignals(usbAppleAttached = true),
            targetPackage = "com.ecarx.carplay",
        )
        assertTrue(usbRes.first)
        assertTrue(usbRes.second.contains("USB"))

        // 3. 车机系统属性信号
        val propRes = CarPlayConnectionMonitor.evaluateCarPlayProbeSignals(
            CarPlayConnectionMonitor.ProbeSignals(matchedSystemProp = "sys.carplay.connected=1"),
            targetPackage = "com.ecarx.carplay",
        )
        assertTrue(propRes.first)
        assertTrue(propRes.second.contains("sys.carplay.connected=1"))

        // 4. 通知栏连接/断开文本区分
        val notifConnected = CarPlayConnectionMonitor.evaluateCarPlayProbeSignals(
            CarPlayConnectionMonitor.ProbeSignals(notificationDumpText = "CarPlay 已连接 · 正在投屏"),
            targetPackage = "com.ecarx.carplay",
        )
        assertTrue(notifConnected.first)

        val notifDisconnected = CarPlayConnectionMonitor.evaluateCarPlayProbeSignals(
            CarPlayConnectionMonitor.ProbeSignals(notificationDumpText = "CarPlay 未连接 · 已断开"),
            targetPackage = "com.ecarx.carplay",
        )
        assertFalse(notifDisconnected.first)

        // 5. 前台投屏服务活跃 vs 无信号等待态
        val fgSvc = CarPlayConnectionMonitor.evaluateCarPlayProbeSignals(
            CarPlayConnectionMonitor.ProbeSignals(serviceDumpText = "ServiceRecord{... isForeground=true ...}"),
            targetPackage = "com.ecarx.carplay",
        )
        assertTrue(fgSvc.first)

        val waiting = CarPlayConnectionMonitor.evaluateCarPlayProbeSignals(
            CarPlayConnectionMonitor.ProbeSignals(),
            targetPackage = "com.ecarx.carplay",
        )
        assertFalse(waiting.first)
        assertTrue(waiting.second.contains("等待"))
    }

    @Test
    fun lyricPrecisionConsumerRegistryIsolatesMultipleViews() {
        val reg = LyricPrecisionConsumerRegistry()
        assertFalse(reg.isHighPrecision)

        // 桌面音频卡片切入歌词模式开启高精度
        assertTrue(reg.setConsumer("launcher_audio_card", true))
        assertTrue(reg.isHighPrecision)

        // 后台主页面/三栏嵌入页在无歌词皮肤或设置页上报 false，绝不拍死音频卡片的高精度跟唱
        assertTrue(reg.setConsumer("car_music_root_main", false))
        assertTrue(reg.setConsumer("car_music_root_launcher", false))
        assertTrue(reg.isHighPrecision)

        // 亮色歌词列表同时挂载，音频卡片随后收起注销，仍保持高精度
        assertTrue(reg.setConsumer("light_synced_lyrics", true))
        assertTrue(reg.setConsumer("launcher_audio_card", false))
        assertTrue(reg.isHighPrecision)

        // 全部歌词视图卸载后才回落至低频省电心跳
        assertFalse(reg.setConsumer("light_synced_lyrics", false))
        assertFalse(reg.isHighPrecision)
    }

    @Test
    fun coverDecodeBucketQuantizesIntoThreeSharedTiers() {
        // 小缩略图（音频卡片小标/列表行/播控岛）统一归入 128px 共享缓存档
        assertEquals(128, resolveCoverDecodeBucketPx(28.dp, 2.0f))
        assertEquals(128, resolveCoverDecodeBucketPx(56.dp, 2.0f))
        assertEquals(128, resolveCoverDecodeBucketPx(72.dp, 2.0f))

        // 首页卡片 / 歌单广场中尺寸统一归入 320px 共享缓存档
        assertEquals(320, resolveCoverDecodeBucketPx(120.dp, 2.0f))
        assertEquals(320, resolveCoverDecodeBucketPx(160.dp, 2.0f))
        assertEquals(320, resolveCoverDecodeBucketPx(190.dp, 2.0f))

        // 大舞台高清封面统一归入 512px 档，且受 maxDecodePx 上限约束
        assertEquals(512, resolveCoverDecodeBucketPx(260.dp, 2.0f))
        assertEquals(384, resolveCoverDecodeBucketPx(260.dp, 2.0f, maxDecodePx = 384))
    }

    @Test
    fun coverFlowLayoutMetricsStayStrictlyInsideBounds() {
        val cases = listOf(
            Triple(310f, 300f, false),   // 桌面三栏左侧窄音乐区
            Triple(420f, 360f, false),   // 桌面浮层/中屏竖栏
            Triple(680f, 380f, true),    // 中宽屏横舞台
            Triple(1120f, 420f, true),   // 2.5K 全屏宽舞台
        )
        for ((w, h, wide) in cases) {
            val m = resolveCoverFlowLayoutMetrics(w, h, wide)
            val k = m.sideCount.toFloat()
            val outerCenterX = m.stepDp * k.pow(0.85f) * (1f + 0.14f * minOf(k, 1f))
            val outerScale = (1f - k * 0.132f).coerceIn(0.54f, 1f)
            val outerHalfW = m.centerCardDp * outerScale * cos((k * 31f).coerceAtMost(55f) * (PI / 180.0)).toFloat() * 0.5f
            val totalReach = outerCenterX + outerHalfW
            assertTrue("CoverFlow reach=$totalReach exceeded halfWidth=${w * 0.5f} for ${w}x${h}", totalReach <= w * 0.5f + 0.5f)
        }
    }

    @Test
    fun privilegedShellBridgeSupportsAospSuGnuSuAndLocalAdb() {
        // 1. AOSP 车机语法（su <uid> /system/bin/sh -c）与 Magisk/KernelSU 语法（su [<uid>] -c）参数精确校验
        assertEquals(1000, PrivilegedShellBridge.preferredHostUid(sdkInt = 30))
        assertEquals(0, PrivilegedShellBridge.preferredHostUid(sdkInt = 31))
        assertEquals(
            listOf("/system/xbin/su", "0", "/system/bin/sh", "-c", "id"),
            PrivilegedShellBridge.buildSuArgv("/system/xbin/su", PrivilegedRoute.SU_AOSP, "id"),
        )
        assertEquals(
            listOf("/system/xbin/su", "1000", "/system/bin/sh", "-c", "id"),
            PrivilegedShellBridge.buildSuArgv("/system/xbin/su", PrivilegedRoute.SU_AOSP, "id", targetUid = 1000),
        )
        assertEquals(
            listOf("su", "-c", "id"),
            PrivilegedShellBridge.buildSuArgv("su", PrivilegedRoute.SU_GNU, "id"),
        )
        assertEquals(
            listOf("su", "1000", "-c", "id"),
            PrivilegedShellBridge.buildSuArgv("su", PrivilegedRoute.SU_GNU, "id", targetUid = 1000),
        )
        assertEquals(PrivilegedRoute.LOCAL_ADB, PrivilegedRoute.fromStorage("adb"))
        assertEquals(PrivilegedRoute.SU_AOSP, PrivilegedRoute.fromStorage("su_aosp"))
        assertEquals(PrivilegedRoute.SU_GNU, PrivilegedRoute.fromStorage("su_gnu"))
        assertEquals(PrivilegedRoute.NONE, PrivilegedRoute.fromStorage(null))

        // 2. 本机回环 ADB (127.0.0.1:5555) 身份探测输出解析（覆盖 adbd root / shell+su0 / 纯 shell / 异常）
        assertEquals(true to 0, PrivilegedShellBridge.parseAdbProbeOutput("OK_UID=0"))
        assertEquals(true to 0, PrivilegedShellBridge.parseAdbProbeOutput("OK_UID=0_VIA_XBIN_SU0"))
        assertEquals(true to 2000, PrivilegedShellBridge.parseAdbProbeOutput("OK_UID=2000"))
        assertEquals(false to -1, PrivilegedShellBridge.parseAdbProbeOutput("BAD_UID=10319"))
        assertEquals(false to -1, PrivilegedShellBridge.parseAdbProbeOutput(""))

        // 3. ADB 后台常驻启动脚本包含防 SIGHUP、日志不可写回落 /dev/null、目标 UID 提权/降权、env 无 -c 位置参数与单引号转义
        val launchCmd = PrivilegedShellBridge.buildAdbBackgroundLaunchCommand(
            apkPath = "/data/app/a'b/base.apk",
            appProcessBin = "/system/bin/app_process64",
            mainClassName = "com.qqmusic.car.navi.RootDisplayHostMain",
            authority = "com.qqmusic.car.rootmap",
            token = "tok123",
            userId = 11,
            targetUid = 1000,
        )
        assertTrue(launchCmd.contains("trap '' HUP"))
        assertTrue(launchCmd.contains("setsid"))
        assertTrue(launchCmd.contains("nohup"))
        assertTrue(launchCmd.contains("qq_log=/dev/null"))
        assertTrue(launchCmd.contains("/system/xbin/su 1000"))
        assertTrue(launchCmd.contains("/system/bin/env"))
        assertTrue(launchCmd.contains("QQMAP_STARTED"))
        assertTrue(launchCmd.contains("'\\''"))
        assertTrue(launchCmd.contains(" 11 </dev/null"))
    }

    @Test
    fun taskOrganizerSplitRoutingAndProjectionContractAreExact() {
        // 1. 事务码全部唯一无冲突
        val codes = listOf(
            CarTaskSplitIpcContract.TX_CONFIGURE_AND_ATTACH,
            CarTaskSplitIpcContract.TX_UPDATE_BOUNDS,
            CarTaskSplitIpcContract.TX_PARK,
            CarTaskSplitIpcContract.TX_RESUME,
            CarTaskSplitIpcContract.TX_RESTORE_STATUS_BAR,
            CarTaskSplitIpcContract.TX_RELAUNCH_MAP,
            CarTaskSplitIpcContract.TX_GET_STATE,
            CarTaskSplitIpcContract.TX_RELEASE,
        )
        assertEquals(codes.size, codes.toSet().size)

        // 2. 启用门控：仅 Android 11 (SDK 30) + 领克原车地图 + 三栏模式 + 特权就绪启用；绝不误伤平板/其他地图/模式 1
        val flymeMap = EmbeddedMapTarget(
            packageName = FlymeMapConstants.MAP_PACKAGE,
            activityName = FlymeMapConstants.MAP_MAIN_ACTIVITY,
            displayLabel = "领克原车地图",
            isFlymeCarMap = true,
        )
        val amapTablet = EmbeddedMapTarget(
            packageName = "com.autonavi.minimap",
            activityName = "com.autonavi.map.activity.SplashActivity",
            displayLabel = "高德地图",
            isFlymeCarMap = false,
        )
        assertTrue(
            CarTaskSplitGeometry.shouldUseTaskOrganizerSplit(
                sdkInt = 30,
                rootGranted = true,
                target = flymeMap,
                showThreeColumn = true,
                taskSplitUnavailable = false,
            ),
        )
        assertFalse(
            CarTaskSplitGeometry.shouldUseTaskOrganizerSplit(
                sdkInt = 34, // 平板 Android 14
                rootGranted = true,
                target = flymeMap,
                showThreeColumn = true,
            ),
        )
        assertFalse(
            CarTaskSplitGeometry.shouldUseTaskOrganizerSplit(
                sdkInt = 30,
                rootGranted = true,
                target = amapTablet,
                showThreeColumn = true,
            ),
        )
        assertFalse(
            CarTaskSplitGeometry.shouldUseTaskOrganizerSplit(
                sdkInt = 30,
                rootGranted = true,
                target = flymeMap,
                showThreeColumn = false, // 模式 1 全屏地图 + 浮卡
            ),
        )
        assertFalse(
            CarTaskSplitGeometry.shouldUseTaskOrganizerSplit(
                sdkInt = 30,
                rootGranted = true,
                target = flymeMap,
                showThreeColumn = true,
                taskSplitUnavailable = true, // 降级标志触发自动回落 VirtualDisplay
            ),
        )

        // 3. 领克 08 三栏右侧区域通底 [934, 0, 2560, 1600] 精准 1:1 像素对齐投影验证（消除原车高德二次避让留出的 160px 空白）
        val threeCol = CarTaskSplitGeometry.computeFlymeMapProjection(
            paneLeft = 934,
            paneTop = 0,
            paneRight = 2560,
            paneBottom = 1600,
            cornerRadiusPx = 0,
        )
        assertFalse(threeCol.isCompact)
        assertEquals(1626, threeCol.renderWidth)
        assertEquals(1600, threeCol.renderHeight)
        assertEquals(1.0f, threeCol.scale, 0.001f)
        assertEquals(934f, threeCol.posX, 0.01f)
        assertEquals(0f, threeCol.posY, 0.01f)
        assertEquals(2537, threeCol.screenWidthDp)
        assertEquals(1600, threeCol.screenHeightDp)
        assertEquals(0, threeCol.smallestScreenWidthDp)

        // 4. 窄分屏紧凑态验证
        val compact = CarTaskSplitGeometry.computeFlymeMapProjection(
            paneLeft = 1600,
            paneTop = 0,
            paneRight = 2560,
            paneBottom = 1440,
            cornerRadiusPx = 16,
        )
        assertTrue(compact.isCompact)
        assertEquals(1750, compact.screenWidthDp)
        assertEquals(1000, compact.smallestScreenWidthDp)
        assertTrue(compact.scale in 0.5f..1.0f)

        // 5. EmbeddedMapHostState 主屏分屏状态与全屏悬浮窗 CarPlay 识别
        val splitConnecting = EmbeddedMapHostState(
            renderMode = MapHostRenderMode.TASK_ORGANIZER_LIVE,
            virtualDisplayId = -1,
            targetLabel = "领克原车地图",
            isConnecting = true,
        )
        assertTrue(splitConnecting.isRealMapMode)
        assertFalse(splitConnecting.isLiveMapActive)
        val splitLive = splitConnecting.copy(virtualDisplayId = 0, isConnecting = false)
        assertTrue(splitLive.isRealMapMode)
        assertTrue(splitLive.isLiveMapActive)

        assertTrue(CarPlayConnectionMonitor.isFullScreenOverlayCarPlayPackage("com.ecarx.carplay"))
        assertFalse(CarPlayConnectionMonitor.isFullScreenOverlayCarPlayPackage("cn.manstep.phonemirrorBox"))
    }
}
