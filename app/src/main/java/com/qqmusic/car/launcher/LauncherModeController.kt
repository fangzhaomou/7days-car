package com.qqmusic.car.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.compose.runtime.Immutable
import com.qqmusic.car.data.AppUpdater
import com.qqmusic.car.navi.ActivityViewCapability
import com.qqmusic.car.navi.ActivityViewHostHandle
import com.qqmusic.car.navi.EmbeddedMapTarget
import com.qqmusic.car.navi.FlymeMapConstants
import com.qqmusic.car.navi.FlymeNaviBridge
import com.qqmusic.car.navi.MapServiceProbeResult
import com.qqmusic.car.navi.RootMapSession

enum class LauncherDesktopMode(val storageValue: String, val label: String) {
    THREE_COLUMN("three_column", "三栏模式");

    companion object {
        // 兼容旧版 "map_mini_card" 等历史存档：桌面已统一收敛为三栏模式
        fun fromStorage(@Suppress("UNUSED_PARAMETER") raw: String?): LauncherDesktopMode = THREE_COLUMN
    }
}

enum class MiniAudioCardViewMode(val storageValue: String, val label: String) {
    ALBUM("album", "专辑模式"),
    LYRICS("lyrics", "歌词模式");

    companion object {
        fun fromStorage(raw: String?): MiniAudioCardViewMode =
            entries.firstOrNull { it.storageValue == raw } ?: ALBUM
    }
}

enum class MiniAudioCardDockPosition(val storageValue: String, val label: String) {
    BOTTOM_AVOID_BAR("bottom_avoid", "左下避让底栏"),
    CENTER_LEFT("center_left", "左侧居中"),
    TOP_LEFT("top_left", "左上角");

    companion object {
        fun fromStorage(raw: String?): MiniAudioCardDockPosition =
            entries.firstOrNull { it.storageValue == raw } ?: BOTTOM_AVOID_BAR
    }
}

enum class LauncherColorStyle(val storageValue: String, val label: String) {
    FIXED_SOLID("fixed_solid", "固定纯色"),
    ORIGINAL_MUSIC("original_music", "原音乐背景");

    companion object {
        fun fromStorage(raw: String?): LauncherColorStyle = when (raw) {
            ORIGINAL_MUSIC.storageValue -> ORIGINAL_MUSIC
            // 兼容旧版独立 "dark" / "light" 存档：亮暗外观统一遵循全局 AppColorMode，桌面仅控制纯色底或原音乐动态背景
            FIXED_SOLID.storageValue, "dark", "light", null -> FIXED_SOLID
            else -> FIXED_SOLID
        }
    }
}

enum class LauncherMapSource(val storageValue: String, val label: String) {
    NATIVE_MAP("native_map", "自带地图（默认）"),
    CARPLAY("carplay", "自带 CarPlay");

    companion object {
        fun fromStorage(raw: String?): LauncherMapSource =
            entries.firstOrNull { it.storageValue == raw } ?: NATIVE_MAP
    }
}

enum class LauncherSplitArrangement(val storageValue: String, val label: String) {
    MUSIC_LEFT_MAP_RIGHT("music_left_map_right", "左音乐 · 右地图/CarPlay"),
    MAP_LEFT_MUSIC_RIGHT("map_left_music_right", "左地图/CarPlay · 右音乐");

    fun toggled(): LauncherSplitArrangement = when (this) {
        MUSIC_LEFT_MAP_RIGHT -> MAP_LEFT_MUSIC_RIGHT
        MAP_LEFT_MUSIC_RIGHT -> MUSIC_LEFT_MAP_RIGHT
    }

    companion object {
        fun fromStorage(raw: String?): LauncherSplitArrangement =
            entries.firstOrNull { it.storageValue == raw } ?: MUSIC_LEFT_MAP_RIGHT
    }
}

@Immutable
data class LauncherProbeReport(
    val checkedAtMs: Long = 0L,
    val androidRelease: String = "",
    val sdkInt: Int = 0,
    val userId: Int = 0,
    val homeComponentEnabled: Boolean = false,
    val currentDefaultHome: String = "",
    val aliveDesktopPreference: Int = -1,
    val evccInstalled: Boolean = false,
    val flymeLauncherInstalled: Boolean = false,
    val activityViewCapability: ActivityViewCapability? = null,
    val mapServiceProbe: MapServiceProbeResult? = null,
    val rootGranted: Boolean = false,
    val embeddedMapTarget: EmbeddedMapTarget? = null,
    val localAdbReachable: Boolean = false,
    val localAdbSummary: String = "",
    val rootMountSummary: String = "",
) {
    fun toPlainTextReport(): String = buildString {
        appendLine("==== 七天 车机桌面模式（实验性）实车探针报告 ====")
        appendLine("系统：Android $androidRelease (API $sdkInt) | 当前用户：User $userId")
        appendLine("默认桌面：$currentDefaultHome")
        appendLine("HOME 入口组件启用：$homeComponentEnabled | alive_desktop_preference=$aliveDesktopPreference")
        appendLine("Root (su) 授权：$rootGranted | 可嵌入真地图目标：${embeddedMapTarget?.let { "${it.displayLabel} (${it.packageName})" } ?: "未检测到"}")
        appendLine("依赖包：Flyme原桌面=$flymeLauncherInstalled | EVCC=$evccInstalled | 原车地图=${mapServiceProbe?.mapInstalled == true}")
        activityViewCapability?.let { cap ->
            appendLine("特权状态：system=${cap.isSystemApp}, privileged=${cap.isPrivilegedApp}, ActivityView类=${cap.classAvailable}")
            appendLine("核心权限：EMBEDDING=${cap.hasActivityEmbedding}, INJECT=${cap.hasInjectEvents}, SYS_WIN=${cap.hasInternalSystemWindow}")
            appendLine("嵌入判定：${cap.summaryReason}")
        }
        mapServiceProbe?.let { mp ->
            appendLine("NaviWidgetService：${mp.widgetDetail}")
            appendLine("FlymeMapService：${mp.mapServiceDetail}")
        }
        appendLine("本机回环 ADB(127.0.0.1:5555)：${if (localAdbReachable) "已连通" else "未连通"} | $localAdbSummary")
        if (rootMountSummary.isNotBlank()) {
            appendLine("系统分区/Root 只读探测：")
            appendLine(rootMountSummary)
        }
    }.trim()
}

/**
 * 车机桌面模式（实验性）控制器：
 * - 管理 `CarLauncherActivity`（`CATEGORY_HOME`）启停（默认关闭，普通安装零影响）；
 * - 提供「立即预览方案 B1」「一键探测车机环境」「本机 ADB 设默认桌面 / 一键还原 Flyme 原桌面」。
 */
object LauncherModeController {
    private const val PREFS_NAME = "qqmusic_car_launcher_exp"
    private const val KEY_DESKTOP_MODE = "desktop_layout_mode"
    private const val KEY_AUDIO_CARD_WIDTH_PCT = "mini_audio_card_width_pct"
    private const val KEY_AUDIO_CARD_VIEW_MODE = "mini_audio_card_view_mode"
    private const val KEY_AUDIO_CARD_DOCK_POS = "mini_audio_card_dock_pos"
    private const val KEY_COLOR_STYLE = "launcher_color_style"
    private const val KEY_MAP_SOURCE = "launcher_preferred_map_source"
    private const val KEY_SPLIT_ARRANGEMENT = "launcher_split_arrangement"
    private const val KEY_CARPLAY_PACKAGE = "launcher_carplay_package"
    private const val KEY_CARPLAY_ACTIVITY = "launcher_carplay_activity"
    private const val KEY_CARPLAY_LABEL = "launcher_carplay_label"
    private const val KEY_HIDE_BOTTOM_NAV_BAR = "launcher_hide_bottom_nav_bar"

    const val MIN_AUDIO_CARD_WIDTH_PCT = 20
    const val MAX_AUDIO_CARD_WIDTH_PCT = 38
    const val DEFAULT_AUDIO_CARD_WIDTH_PCT = 26

    fun clampAudioCardWidthPercent(percent: Int): Int =
        percent.coerceIn(MIN_AUDIO_CARD_WIDTH_PCT, MAX_AUDIO_CARD_WIDTH_PCT)

    fun currentUserId(): Int = Process.myUid() / 100000

    fun getDesktopMode(context: Context): LauncherDesktopMode {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_DESKTOP_MODE, null)
        return LauncherDesktopMode.fromStorage(raw)
    }

    fun setDesktopMode(context: Context, mode: LauncherDesktopMode) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DESKTOP_MODE, mode.storageValue)
            .apply()
    }

    fun getAudioCardWidthPercent(context: Context): Int {
        val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_AUDIO_CARD_WIDTH_PCT, DEFAULT_AUDIO_CARD_WIDTH_PCT)
        return clampAudioCardWidthPercent(saved)
    }

    fun setAudioCardWidthPercent(context: Context, percent: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_AUDIO_CARD_WIDTH_PCT, clampAudioCardWidthPercent(percent))
            .apply()
    }

    fun getAudioCardViewMode(context: Context): MiniAudioCardViewMode {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_AUDIO_CARD_VIEW_MODE, null)
        return MiniAudioCardViewMode.fromStorage(raw)
    }

    fun setAudioCardViewMode(context: Context, mode: MiniAudioCardViewMode) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_AUDIO_CARD_VIEW_MODE, mode.storageValue)
            .apply()
    }

    fun getAudioCardDockPosition(context: Context): MiniAudioCardDockPosition {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_AUDIO_CARD_DOCK_POS, null)
        return MiniAudioCardDockPosition.fromStorage(raw)
    }

    fun setAudioCardDockPosition(context: Context, pos: MiniAudioCardDockPosition) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_AUDIO_CARD_DOCK_POS, pos.storageValue)
            .apply()
    }

    fun getColorStyle(context: Context): LauncherColorStyle {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_COLOR_STYLE, null)
        return LauncherColorStyle.fromStorage(raw)
    }

    fun setColorStyle(context: Context, style: LauncherColorStyle) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_COLOR_STYLE, style.storageValue)
            .apply()
    }

    fun getPreferredMapSource(context: Context): LauncherMapSource {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_MAP_SOURCE, null)
        return LauncherMapSource.fromStorage(raw)
    }

    fun setPreferredMapSource(context: Context, source: LauncherMapSource) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MAP_SOURCE, source.storageValue)
            .apply()
    }

    fun getSplitArrangement(context: Context): LauncherSplitArrangement {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SPLIT_ARRANGEMENT, null)
        return LauncherSplitArrangement.fromStorage(raw)
    }

    fun setSplitArrangement(context: Context, arrangement: LauncherSplitArrangement) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SPLIT_ARRANGEMENT, arrangement.storageValue)
            .apply()
    }

    fun getCarPlayPackageName(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CARPLAY_PACKAGE, null)
            .orEmpty()
            .trim()

    fun getCarPlayActivityName(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CARPLAY_ACTIVITY, null)
            .orEmpty()
            .trim()

    fun getCarPlayDisplayLabel(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CARPLAY_LABEL, null)
            .orEmpty()
            .trim()
            .ifBlank { "CarPlay" }

    fun setCarPlayTarget(
        context: Context,
        packageName: String,
        activityName: String = "",
        label: String = "CarPlay",
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CARPLAY_PACKAGE, packageName.trim())
            .putString(KEY_CARPLAY_ACTIVITY, activityName.trim())
            .putString(KEY_CARPLAY_LABEL, label.trim().ifBlank { "CarPlay" })
            .apply()
    }

    fun clearCarPlayTarget(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_CARPLAY_PACKAGE)
            .remove(KEY_CARPLAY_ACTIVITY)
            .remove(KEY_CARPLAY_LABEL)
            .putString(KEY_MAP_SOURCE, LauncherMapSource.NATIVE_MAP.storageValue)
            .apply()
    }

    fun homeComponentName(context: Context): ComponentName =
        ComponentName(context.packageName, CarLauncherActivity::class.java.name)

    fun isHomeComponentEnabled(context: Context): Boolean {
        val state = context.packageManager.getComponentEnabledSetting(homeComponentName(context))
        return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }

    fun setHomeComponentEnabled(context: Context, enabled: Boolean): Boolean = runCatching {
        val targetState = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        context.packageManager.setComponentEnabledSetting(
            homeComponentName(context),
            targetState,
            PackageManager.DONT_KILL_APP,
        )
        true
    }.getOrDefault(false)

    /** 桌面模式下是否隐藏底部系统导航栏（默认 false，保留领克车机原厂底部状态栏/Dock；平板三键用户可按需开启）。 */
    fun isHideBottomNavBar(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_HIDE_BOTTOM_NAV_BAR, false)

    fun setHideBottomNavBar(context: Context, hide: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HIDE_BOTTOM_NAV_BAR, hide)
            .apply()
    }

    /** 无需修改系统默认桌面，直接打开方案 B1 独立预览窗口体验。 */
    fun openLauncherPreview(context: Context): Boolean = runCatching {
        val intent = Intent(context, CarLauncherPreviewActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    /** 一键安全切回 Flyme Auto 原生桌面（若非领克设备则尝试系统默认 HOME）。 */
    fun launchOriginalFlymeLauncher(context: Context): Boolean {
        val flymeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            component = ComponentName(
                FlymeMapConstants.FLYME_LAUNCHER_PACKAGE,
                FlymeMapConstants.FLYME_LAUNCHER_ACTIVITY,
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        if (runCatching { context.startActivity(flymeIntent); true }.getOrDefault(false)) {
            return true
        }
        val pkgLaunch = context.packageManager.getLaunchIntentForPackage(FlymeMapConstants.FLYME_LAUNCHER_PACKAGE)
        if (pkgLaunch != null) {
            pkgLaunch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(pkgLaunch); true }.getOrDefault(false)) {
                return true
            }
        }
        return false
    }

    fun resolveCurrentDefaultHome(context: Context): String {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val ri = runCatching {
            context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrNull() ?: return "未解析"
        val ai = ri.activityInfo ?: return "未解析"
        return "${ai.packageName}/${ai.name}"
    }

    /**
     * 通过本机回环 ADB（127.0.0.1:5555）在当前活跃用户（如 User 11）切换默认桌面。
     * - `toQqMusic = true`：启用 `CarLauncherActivity` 并设为当前用户默认 HOME；
     * - `toQqMusic = false`：还原 `com.flyme.auto.launcher/.main.LauncherActivity` 并关闭本应用 HOME 入口。
     */
    fun switchDefaultHomeViaLocalAdb(context: Context, toQqMusic: Boolean): Result<String> {
        val userId = currentUserId()
        if (toQqMusic) {
            setHomeComponentEnabled(context, true)
        }
        val targetComponent = if (toQqMusic) {
            "${context.packageName}/${CarLauncherActivity::class.java.name}"
        } else {
            "${FlymeMapConstants.FLYME_LAUNCHER_PACKAGE}/${FlymeMapConstants.FLYME_LAUNCHER_ACTIVITY}"
        }
        val cmd = "cmd package set-home-activity --user $userId $targetComponent"
        return AppUpdater.runLocalAdbShell(context, cmd, timeoutMs = 6_000L).map { output ->
            if (!toQqMusic) {
                setHomeComponentEnabled(context, false)
            }
            val clean = output.trim()
            if (toQqMusic) {
                "已为 User $userId 切换默认桌面至 七天（实验性）${if (clean.isNotBlank()) "：$clean" else ""}"
            } else {
                "已为 User $userId 还原默认桌面至 Flyme 原生桌面${if (clean.isNotBlank()) "：$clean" else ""}"
            }
        }
    }

    /**
     * 阶段 0 全项只读实车环境体检（可在车机上直接一键运行并复制完整结果）。
     */
    fun runEnvironmentProbe(context: Context): LauncherProbeReport {
        val appCtx = context.applicationContext
        val pm = appCtx.packageManager
        val userId = currentUserId()
        val alivePref = runCatching {
            Settings.Secure.getInt(appCtx.contentResolver, "alive_desktop_preference", -1)
        }.getOrDefault(-1)

        val evccInstalled = runCatching {
            pm.getPackageInfo("com.kooo.evcc", 0)
            true
        }.getOrDefault(false)
        val flymeLauncherInstalled = runCatching {
            pm.getPackageInfo(FlymeMapConstants.FLYME_LAUNCHER_PACKAGE, 0)
            true
        }.getOrDefault(false)

        val avCap = ActivityViewHostHandle.probeCapability(appCtx)
        val mapProbe = FlymeNaviBridge.probeServicesSync(appCtx)
        val rootGranted = RootMapSession.isRootGrantedSync(context = appCtx, forceRefresh = true)
        val privProbe = RootMapSession.latestPrivilegedProbe()
        val embeddedTarget = RootMapSession.resolveBestMapTarget(appCtx)

        val adbProbeCmd =
            "echo ID=\$(id); echo SE=\$(getenforce 2>/dev/null); " +
                "echo VERITY=\$(getprop ro.boot.veritymode); " +
                "echo VBMETA=\$(getprop ro.boot.vbmeta.device_state); " +
                "echo ADB_ROOT=\$(getprop service.adb.root); " +
                "echo MAGISK=\$(which magisk 2>/dev/null || echo none); " +
                "mount | grep -E ' / | /system| /product|overlay' | head -n 6"
        val adbRes = AppUpdater.runLocalAdbShell(appCtx, adbProbeCmd, timeoutMs = 4_500L)

        val adbReachable = adbRes.isSuccess
        val adbRaw = adbRes.getOrNull().orEmpty()
        val adbSummary = if (adbReachable) {
            val idLine = adbRaw.lineSequence().firstOrNull { it.startsWith("ID=") }.orEmpty().removePrefix("ID=")
            val seLine = adbRaw.lineSequence().firstOrNull { it.startsWith("SE=") }.orEmpty().removePrefix("SE=")
            "id=$idLine | SELinux=$seLine | 特权路由=${privProbe.route.label}"
        } else {
            val baseErr = adbRes.exceptionOrNull()?.message ?: "未检测到本机 127.0.0.1:5555"
            "$baseErr | 特权路由=${privProbe.route.label}${if (privProbe.detail.isNotBlank()) " (${privProbe.detail})" else ""}"
        }

        return LauncherProbeReport(
            checkedAtMs = System.currentTimeMillis(),
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            userId = userId,
            homeComponentEnabled = isHomeComponentEnabled(appCtx),
            currentDefaultHome = resolveCurrentDefaultHome(appCtx),
            aliveDesktopPreference = alivePref,
            evccInstalled = evccInstalled,
            flymeLauncherInstalled = flymeLauncherInstalled,
            activityViewCapability = avCap,
            mapServiceProbe = mapProbe,
            rootGranted = rootGranted,
            embeddedMapTarget = embeddedTarget,
            localAdbReachable = adbReachable,
            localAdbSummary = adbSummary,
            rootMountSummary = adbRaw,
        )
    }
}
