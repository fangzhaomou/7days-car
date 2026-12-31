package com.qqmusic.car.navi

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.hardware.usb.UsbManager
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.qqmusic.car.cache.AppMemoryCacheRegistry
import java.util.concurrent.TimeUnit

@Immutable
data class CarPlayAppCandidate(
    val packageName: String,
    val activityName: String,
    val label: String,
    val isRecommended: Boolean,
    val isSystemApp: Boolean = false,
    val hasLauncherIcon: Boolean = true,
)

@Immutable
data class CarPlayConnectionState(
    val isConnected: Boolean = false,
    val reason: String = "未检测到 CarPlay 连接",
    val targetPackage: String = "",
    val targetLabel: String = "CarPlay",
    val isTargetInstalled: Boolean = false,
    val checkedAtMs: Long = 0L,
)

/**
 * 车机自带 CarPlay 应用候选探测与连接状态监测器：
 * - 支持自动扫描常见自带 CarPlay / 手车互联应用，以及列出本机全部应用供用户手动指定；
 * - 支持 USB Apple 配件检测 + 车机系统属性（`getprop`）+ Root 轻量前台服务/通知检测，
 *   全部归拢为可单测的纯判定函数 [evaluateCarPlayProbeSignals]，退后台自动停止轮询零耗电。
 */
object CarPlayConnectionMonitor {
    private const val APPLE_USB_VENDOR_ID = 0x05AC

    private val appIconCache: LruCache<String, ImageBitmap> = LruCache<String, ImageBitmap>(96).also { cache ->
        AppMemoryCacheRegistry.register(
            name = "carplay_picker_app_icons",
            isImageCache = true,
            trimToFraction = { frac -> cache.trimToSize((cache.size() * frac).toInt().coerceAtLeast(12)) },
            clearAll = { cache.evictAll() },
        )
    }

    fun peekCachedAppIcon(packageName: String): ImageBitmap? =
        packageName.takeIf { it.isNotBlank() }?.let { appIconCache.get(it) }

    /** 在 IO 线程异步解码本机应用图标为轻量 96×96 ImageBitmap 并缓存在 LRU 池中。 */
    fun loadAppIconBitmap(context: Context, packageName: String, sizePx: Int = 96): ImageBitmap? {
        val pkg = packageName.trim()
        if (pkg.isBlank()) return null
        appIconCache.get(pkg)?.let { return it }
        return runCatching {
            val drawable = context.packageManager.getApplicationIcon(pkg)
            val safeSize = sizePx.coerceIn(48, 128)
            val bmp = Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, safeSize, safeSize)
            drawable.draw(canvas)
            val img = bmp.asImageBitmap()
            appIconCache.put(pkg, img)
            img
        }.getOrNull()
    }

    private val RECOMMENDED_PKG_KEYWORDS = listOf(
        "carplay",
        "carlink",
        "flymelink",
        "autokit",
        "phonemirror",
        "zlink",
        "tlink",
        "speedplay",
        "iccoa",
        "hicar",
        "carlife",
        "applecar",
        "ecarx.carplay",
        "ecarx.link",
        "meizu.link",
    )

    private val CARPLAY_SYSTEM_PROP_KEYS = listOf(
        "sys.carplay.connected",
        "sys.carplay.state",
        "sys.carplay.status",
        "persist.sys.carplay.connected",
        "persist.sys.carplay.state",
        "sys.flyme.carplay.connected",
        "sys.flyme.carplay.state",
        "sys.ecarx.carplay.connected",
        "sys.ecarx.carplay.state",
        "vendor.carplay.connected",
        "vendor.carplay.state",
    )

    internal data class ProbeSignals(
        val usbAppleAttached: Boolean = false,
        val matchedSystemProp: String = "",
        val serviceDumpText: String = "",
        val notificationDumpText: String = "",
    )

    private val OVERLAY_ONLY_CARPLAY_PACKAGES = setOf(
        "com.ecarx.carplay",
    )

    internal fun isLikelyCarPlayPackage(packageName: String, appLabel: String = ""): Boolean {
        val pkgLower = packageName.lowercase()
        val labelLower = appLabel.lowercase()
        if (labelLower.contains("carplay") || labelLower.contains("carlink")) return true
        return RECOMMENDED_PKG_KEYWORDS.any { kw -> pkgLower.contains(kw) }
    }

    /**
     * 判断是否为车机系统级全屏悬浮窗型 CarPlay（如领克 08 `com.ecarx.carplay`）：
     * 其入口 `SplashActivity` 150ms 自销毁，真实画面由 `CarPlayIntegrationService` 在主屏 `Display #0`
     * 直接创建全屏 `TYPE_APPLICATION_OVERLAY` 悬浮窗渲染，无法放入任何分屏或虚拟屏容器，
     * 切换时应先隐身底层分屏地图再直接拉起原厂悬浮窗，退出 CarPlay 后无缝恢复桌面。
     */
    fun isFullScreenOverlayCarPlayPackage(packageName: String): Boolean =
        packageName.trim().lowercase() in OVERLAY_ONLY_CARPLAY_PACKAGES

    /** 直接拉起全屏悬浮窗型 CarPlay（不破坏底层桌面壳或地图会话）。 */
    fun launchOverlayCarPlay(context: Context, target: EmbeddedMapTarget): Boolean = runCatching {
        val intent = Intent().apply {
            if (target.activityName.isNotBlank()) {
                component = android.content.ComponentName(target.packageName, target.activityName)
            } else {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                `package` = target.packageName
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    /**
     * 纯判定函数：综合 USB、车机系统属性、CarPlay 前台服务与通知文本判断 CarPlay 是否已连接。
     * 返回 `(isConnected, humanReadableReason)`。
     */
    internal fun evaluateCarPlayProbeSignals(
        signals: ProbeSignals,
        targetPackage: String,
    ): Pair<Boolean, String> {
        if (signals.usbAppleAttached) {
            return true to "检测到 Apple USB 设备已接入"
        }

        if (signals.matchedSystemProp.isNotBlank()) {
            return true to "车机系统上报已连接（${signals.matchedSystemProp}）"
        }

        val notifLower = signals.notificationDumpText.lowercase()
        if (notifLower.isNotBlank()) {
            val hasDisconnectCue = notifLower.contains("未连接") ||
                notifLower.contains("已断开") ||
                notifLower.contains("disconnected") ||
                notifLower.contains("waiting")
            val hasConnectCue = notifLower.contains("已连接") ||
                notifLower.contains("正在投屏") ||
                notifLower.contains("投屏中") ||
                notifLower.contains("carplay connected") ||
                notifLower.contains("carplay active")
            if (hasConnectCue && !hasDisconnectCue) {
                return true to "系统通知显示 CarPlay 已连接"
            }
        }

        val svcLower = signals.serviceDumpText.lowercase()
        if (svcLower.isNotBlank() && targetPackage.isNotBlank()) {
            val hasFgService = svcLower.contains("isforeground=true")
            val hasSessionCue = svcLower.contains("carplay") &&
                (svcLower.contains("connected") || svcLower.contains("session") || svcLower.contains("projection")) &&
                !svcLower.contains("disconnected")
            if (hasFgService || hasSessionCue) {
                return true to "CarPlay 投屏前台服务运行中"
            }
        }

        return false to "等待 CarPlay 连接…"
    }

    /** 根据用户手动指定的自带 CarPlay 包名（及可选入口 Activity）构造可嵌入的虚拟屏目标。 */
    fun resolveCarPlayTarget(
        context: Context,
        packageName: String,
        customActivityName: String = "",
        customLabel: String = "",
    ): EmbeddedMapTarget? {
        val pkg = packageName.trim()
        if (pkg.isBlank()) return null
        val pm = context.packageManager
        val appInfo = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return null
        val resolvedLabel = customLabel.trim().ifBlank {
            runCatching { pm.getApplicationLabel(appInfo)?.toString().orEmpty() }.getOrDefault("")
                .ifBlank { "CarPlay" }
        }
        val explicitAct = customActivityName.trim()
        if (explicitAct.isNotBlank()) {
            return EmbeddedMapTarget(
                packageName = pkg,
                activityName = explicitAct,
                displayLabel = resolvedLabel,
                isFlymeCarMap = false,
                isCarPlay = true,
            )
        }
        RootMapSession.resolvePackageLauncherTarget(context, pkg, resolvedLabel)?.let { base ->
            return base.copy(isCarPlay = true)
        }
        // 兼容无 LAUNCHER 图标但含导出主 Activity 的车机自带系统 CarPlay 包
        val exportedActivity = runCatching {
            val pkgInfo = pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
            pkgInfo.activities
                ?.firstOrNull { act ->
                    act.exported && act.enabled && !act.name.contains("Permission", ignoreCase = true)
                }?.name.orEmpty()
        }.getOrDefault("")
        return EmbeddedMapTarget(
            packageName = pkg,
            activityName = exportedActivity,
            displayLabel = resolvedLabel,
            isFlymeCarMap = false,
            isCarPlay = true,
        )
    }

    /**
     * 扫描本机已装应用供用户直观挑选：
     * - 默认（`includeAllSystemApps = false`）仅收录有桌面图标的常规应用 + 命中 CarPlay/车联关键字的隐藏系统包，干净直观；
     * - 开启 `includeAllSystemApps = true` 时额外显示其余具备导出页面的系统组件，兼容部分 OEM 隐藏 CarPlay。
     */
    fun loadInstalledAppsForCarPlayPicker(
        context: Context,
        includeAllSystemApps: Boolean = false,
    ): List<CarPlayAppCandidate> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val launcherActivityByPkg = LinkedHashMap<String, String>()

        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        runCatching { pm.queryIntentActivities(launcherIntent, 0) }.getOrDefault(emptyList()).forEach { ri ->
            val ai = ri.activityInfo ?: return@forEach
            if (ai.packageName != selfPkg && ai.packageName !in launcherActivityByPkg) {
                launcherActivityByPkg[ai.packageName] = ai.name
            }
        }

        val installed = runCatching { pm.getInstalledApplications(0) }.getOrDefault(emptyList())
        val out = ArrayList<CarPlayAppCandidate>(installed.size)
        for (app in installed) {
            val pkg = app.packageName
            if (pkg == selfPkg) continue
            val isSys = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val label = runCatching { pm.getApplicationLabel(app)?.toString().orEmpty() }.getOrDefault("").ifBlank { pkg }
            val recommended = isLikelyCarPlayPackage(pkg, label)
            val launcherAct = launcherActivityByPkg[pkg].orEmpty()
            val hasIcon = launcherAct.isNotBlank()
            if (!hasIcon && !recommended && !includeAllSystemApps) continue
            out += CarPlayAppCandidate(
                packageName = pkg,
                activityName = launcherAct,
                label = label,
                isRecommended = recommended,
                isSystemApp = isSys,
                hasLauncherIcon = hasIcon,
            )
        }
        return out.sortedWith(
            compareByDescending<CarPlayAppCandidate> { it.isRecommended }
                .thenByDescending { it.hasLauncherIcon }
                .thenBy { it.isSystemApp }
                .thenBy { it.label.lowercase() },
        )
    }

    /** 执行一次低耗实时探测（在 IO 线程调用）。 */
    fun probeConnectionSync(
        context: Context,
        carPlayPackage: String,
        carPlayLabel: String,
        hasRoot: Boolean,
    ): CarPlayConnectionState {
        val pkg = carPlayPackage.trim()
        val now = System.currentTimeMillis()
        val label = carPlayLabel.trim().ifBlank { "CarPlay" }
        val installed = pkg.isNotBlank() && runCatching {
            context.packageManager.getApplicationInfo(pkg, 0)
            true
        }.getOrDefault(false)

        if (pkg.isBlank()) {
            return CarPlayConnectionState(
                isConnected = false,
                reason = "未指定 CarPlay 应用",
                targetPackage = "",
                targetLabel = label,
                isTargetInstalled = false,
                checkedAtMs = now,
            )
        }
        if (!installed) {
            return CarPlayConnectionState(
                isConnected = false,
                reason = "本机未安装 $pkg",
                targetPackage = pkg,
                targetLabel = label,
                isTargetInstalled = false,
                checkedAtMs = now,
            )
        }

        val usbApple = checkUsbAppleAttached(context)
        val matchedProp = checkCarPlaySystemProperties()
        var svcDump = ""
        var notifDump = ""

        if (!usbApple && matchedProp.isBlank() && hasRoot) {
            svcDump = runRootQuickCmd(context, "dumpsys activity services '$pkg' 2>/dev/null | grep -iE 'isForeground=true|carplay|connected|projection|session' | head -n 12")
            if (svcDump.isBlank()) {
                notifDump = runRootQuickCmd(context, "dumpsys notification --noredact 2>/dev/null | grep -iE '$pkg|carplay' -A 3 | head -n 16")
            }
        }

        val (connected, reason) = evaluateCarPlayProbeSignals(
            signals = ProbeSignals(
                usbAppleAttached = usbApple,
                matchedSystemProp = matchedProp,
                serviceDumpText = svcDump,
                notificationDumpText = notifDump,
            ),
            targetPackage = pkg,
        )

        return CarPlayConnectionState(
            isConnected = connected,
            reason = reason,
            targetPackage = pkg,
            targetLabel = label,
            isTargetInstalled = true,
            checkedAtMs = now,
        )
    }

    private fun checkUsbAppleAttached(context: Context): Boolean = runCatching {
        val usb = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return false
        val hasAppleDevice = usb.deviceList.values.any { dev ->
            dev.vendorId == APPLE_USB_VENDOR_ID ||
                dev.manufacturerName?.contains("Apple", ignoreCase = true) == true
        }
        if (hasAppleDevice) return true
        val hasCarPlayAccessory = usb.accessoryList?.any { acc ->
            acc.manufacturer.contains("Apple", ignoreCase = true) ||
                acc.model.contains("CarPlay", ignoreCase = true) ||
                acc.description?.contains("CarPlay", ignoreCase = true) == true
        } == true
        hasCarPlayAccessory
    }.getOrDefault(false)

    private fun checkCarPlaySystemProperties(): String {
        val getMethod = runCatching {
            Class.forName("android.os.SystemProperties")
                .getMethod("get", String::class.java, String::class.java)
        }.getOrNull() ?: return ""
        for (key in CARPLAY_SYSTEM_PROP_KEYS) {
            val v = runCatching { (getMethod.invoke(null, key, "") as? String).orEmpty().trim() }.getOrDefault("")
            if (v.isBlank()) continue
            val lower = v.lowercase()
            if (lower == "1" || lower == "true" || lower == "connected" || lower == "active" || lower == "running") {
                return "$key=$v"
            }
        }
        return ""
    }

    private fun runRootQuickCmd(context: Context, cmd: String): String =
        PrivilegedShellBridge.runQuickCommand(
            context = context,
            command = cmd,
            timeoutMs = 1_500L,
        )
}
